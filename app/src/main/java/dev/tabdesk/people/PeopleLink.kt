package dev.tabdesk.people

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.RemoteException
import android.util.Log
import com.droidacp.people.IPeopleCallback
import com.droidacp.people.IPeopleService
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

/**
 * TabDesk's link to DroidACP's people service, for the Pixel Person item (docs/people-link.md, Part 1).
 *
 * It's only bound while the home screen is started and has a Pixel Person item ([want]), and never with
 * BIND_AUTO_CREATE: TabDesk never starts DroidACP's process, it connects once DroidACP runs. Before `watch`, DroidACP's
 * certificate is checked; DroidACP checks TabDesk's in turn. Everything here runs on the main thread except the two-way
 * calls, which go to [worker].
 */
object PeopleLink {
    const val PACKAGE = "com.droidacp"
    const val ACTION = "com.droidacp.action.PEOPLE"
    private const val TAG = "TabDeskPeople"

    /** DroidACP's release key (its certificate's SHA-256). Its debug builds use a public key, so they don't count. */
    private val DROIDACP_KEY = "6e6fbe313cc8711fe35532c339e36f09fe078c7c0f07f5ca2451099fac60f381".chunked(2)
        .map { it.toInt(16).toByte() }.toByteArray()

    var reach = Reach.NOT_RUNNING; private set
    /** DroidACP's last state, while [reach] is [Reach.CONNECTED]. */
    var state: PeopleState? = null; private set

    /** Called on the main thread after any change. */
    val listeners = CopyOnWriteArrayList<() -> Unit>()

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "TabDesk people") }
    private var app: Context? = null
    private var wanted = false
    private var connection: ServiceConnection? = null
    private var service: IPeopleService? = null
    /** Counts bindings, so an answer for one that's gone is dropped. */
    private var generation = 0

    private val callback = object : IPeopleCallback.Stub() {
        override fun onChanged(json: String?) {
            val s = PeopleState.parse(json ?: return) ?: return
            val gen = generation
            main.post {
                if (gen != generation) return@post
                state = s
                // The first one can come before watch has returned: it's shown once it has.
                if (reach == Reach.CONNECTED) changed()
            }
        }
    }

    private val packages = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.data?.schemeSpecificPart != PACKAGE || !wanted) return
            // Installed, updated or removed: start again, so a newer DroidACP is found.
            unbind()
            bind()
        }
    }

    /** Bind ([on]) or unbind: the home screen is started and has a Pixel Person item, or not. Main thread only. */
    fun want(ctx: Context, on: Boolean) {
        if (on == wanted) return
        wanted = on
        val c = ctx.applicationContext
        app = c
        if (on) {
            c.registerReceiver(packages, IntentFilter().apply {
                addAction(Intent.ACTION_PACKAGE_ADDED); addAction(Intent.ACTION_PACKAGE_REPLACED)
                addAction(Intent.ACTION_PACKAGE_REMOVED); addDataScheme("package")
            }, Context.RECEIVER_NOT_EXPORTED)
            bind()
        } else {
            try { c.unregisterReceiver(packages) } catch (_: Exception) {}
            unbind()
        }
    }

    private fun bind() {
        val c = app ?: return
        generation++
        val conn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                if (connection === this) attach(IPeopleService.Stub.asInterface(binder))
            }

            // DroidACP's process died; Android connects again when it comes back.
            override fun onServiceDisconnected(name: ComponentName) {
                if (connection !== this) return
                service = null
                set(Reach.NOT_RUNNING)
            }

            // DroidACP updated or force-stopped: this binding is finished, so start again.
            override fun onBindingDied(name: ComponentName) {
                if (connection !== this) return
                unbind()
                set(Reach.NOT_RUNNING)
                if (wanted) bind()
            }

            // A DroidACP whose service gives no binder: wait for it to be updated.
            override fun onNullBinding(name: ComponentName) {
                if (connection !== this) return
                unbind()
                set(Reach.TOO_OLD)
            }
        }
        connection = conn
        val bound = try {
            c.bindService(Intent(ACTION).setPackage(PACKAGE), conn, 0)
        } catch (e: SecurityException) {
            Log.w(TAG, "bind refused", e); false
        }
        if (!bound) {
            unbind()
            set(if (installed(c)) Reach.TOO_OLD else Reach.NOT_INSTALLED)
        } else {
            // A running DroidACP answers at once; one that isn't running doesn't, until it starts.
            set(Reach.WAITING)
            val gen = generation
            main.postDelayed({ if (gen == generation && reach == Reach.WAITING) set(Reach.NOT_RUNNING) }, 1500)
        }
    }

    private fun attach(s: IPeopleService) {
        val c = app ?: return
        val gen = generation
        worker.execute {
            val r = if (!ownBuild(c)) Reach.NOT_OWN_BUILD else try {
                s.watch(callback)
                Reach.CONNECTED
            } catch (e: SecurityException) {
                Log.w(TAG, "watch refused", e); Reach.REFUSED
            } catch (e: RemoteException) {
                // Not a refusal: a cached DroidACP can be frozen. Tried again on the next start or connection.
                Log.w(TAG, "watch failed", e); Reach.NOT_RUNNING
            } catch (e: RuntimeException) {
                Log.w(TAG, "watch failed", e); Reach.REFUSED
            }
            main.post {
                if (gen != generation) return@post
                when (r) {
                    Reach.CONNECTED -> { service = s; set(Reach.CONNECTED) }
                    Reach.NOT_RUNNING -> set(Reach.NOT_RUNNING)
                    else -> { unbind(); set(r) }
                }
            }
        }
    }

    private fun unbind() {
        val c = app
        val conn = connection ?: return
        val s = service
        connection = null
        service = null
        generation++
        state = null
        // unwatch first, so DroidACP stops sending, then let the binding go.
        worker.execute {
            if (s != null) try { s.unwatch(callback) } catch (_: Exception) {}
            main.post { try { c?.unbindService(conn) } catch (_: Exception) {} }
        }
    }

    private fun set(r: Reach) {
        if (r != Reach.CONNECTED && r != Reach.WAITING) state = null
        if (r == reach && r != Reach.CONNECTED) return
        reach = r
        changed()
    }

    private fun changed() = listeners.forEach { try { it() } catch (e: Exception) { Log.w(TAG, "listener", e) } }

    private fun installed(c: Context) = try { c.packageManager.getPackageInfo(PACKAGE, 0); true }
        catch (_: PackageManager.NameNotFoundException) { false }

    /** DroidACP's own release build: its certificate, or one its signing lineage hands over to. */
    private fun ownBuild(c: Context) = try {
        c.packageManager.hasSigningCertificate(PACKAGE, DROIDACP_KEY, PackageManager.CERT_INPUT_SHA256)
    } catch (_: Exception) { false }

    /** Debug builds only (src/debug's DebugPeople, sent by adb): shows [json] as if DroidACP had sent it. */
    internal fun debugShow(r: Reach, json: String?) {
        reach = r
        state = json?.let { PeopleState.parse(it) }
        changed()
    }
}
