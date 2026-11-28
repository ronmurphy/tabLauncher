package dev.tabdesk

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.Log
import dev.tabdesk.customize.Customize
import dev.tabdesk.helper.Adb
import dev.tabdesk.helper.AdbKey
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.UnknownHostException
import java.security.MessageDigest
import java.util.concurrent.Executors
import kotlin.concurrent.thread

/**
 * Updates from TabDesk's releases on GitHub: asks for the latest release, downloads its APK, checks it, and saves it
 * in the Download folder. With the helper set up, TabDesk installs it from there through the tablet's own wireless
 * debugging, as a computer would; otherwise the user taps it in Files. TabDesk doesn't ask to install apps itself
 * (REQUEST_INSTALL_PACKAGES): Play Protect blocks a sideloaded app that does as harmful.
 */
object Updates {
    private const val REPO = "ronmurphy/tabLauncher"
    const val RELEASES = "https://github.com/$REPO/releases"
    private const val TAG = "TabDeskUpdates"
    private const val CHANNEL = "updates"
    private const val NOTIFY_ID = 7
    private const val HOUR = 3600_000L

    class Release(val version: String, val notes: String, val apk: String, val size: Long, val sha256: String?)

    /** SAVED: in the Download folder, for the user to open in Files. */
    enum class State { IDLE, CHECKING, LATEST, AVAILABLE, DOWNLOADING, INSTALLING, SAVED, FAILED }

    var state = State.IDLE; private set
    /** The newer release the last check found. */
    var available: Release? = null; private set
    /** Why the last step didn't work. */
    var problem: String? = null; private set
    /** Percent downloaded, in steps of 10. */
    var progress = 0; private set
    /** SAVED: its name in the Download folder. */
    var savedAs: String? = null; private set
    /** Told on the main thread whenever any of the above changes. */
    var onChange: (() -> Unit)? = null

    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val busy get() = state == State.CHECKING || state == State.DOWNLOADING || state == State.INSTALLING

    private class Problem(message: String) : Exception(message)

    /** Main thread only. */
    private fun set(s: State, why: String? = null) { state = s; problem = why; onChange?.invoke() }

    fun current(ctx: Context): String =
        try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "0" } catch (_: Exception) { "0" }

    /** Whether version [a] (like "1.0.2") is newer than [b]. */
    fun newer(a: String, b: String): Boolean {
        fun parts(v: String) = v.removePrefix("v").split('.', '-').map { it.toIntOrNull() ?: 0 }
        val x = parts(a); val y = parts(b)
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }
            if (d != 0) return d > 0
        }
        return false
    }

    // ------------------------------------------------------------ checking

    /** Asks GitHub for the latest release. [quiet] is the daily check: it only speaks up when there's a new version. */
    fun check(ctx: Context, quiet: Boolean = false) {
        if (busy) return
        val app = ctx.applicationContext
        if (!quiet) set(State.CHECKING)
        worker.execute {
            val result = runCatching { latest() }
            main.post {
                result.onSuccess { r ->
                    Prefs.updateChecked = System.currentTimeMillis()
                    available = r.takeIf { newer(it.version, current(app)) }
                    when {
                        available != null -> { set(State.AVAILABLE); if (quiet) notify(app, r) }
                        !quiet -> set(State.LATEST)
                    }
                }.onFailure { e ->
                    Log.i(TAG, "check failed: $e")
                    Prefs.updateChecked = System.currentTimeMillis() - 23 * HOUR   // the daily check tries again in an hour
                    if (!quiet) set(State.FAILED, reason(e))
                }
            }
        }
    }

    /** When TabDesk comes to the front: the daily check. */
    fun resumed(act: HomeActivity) {
        if (Prefs.autoUpdates && System.currentTimeMillis() - Prefs.updateChecked > 24 * HOUR) check(act, quiet = true)
    }

    private fun connect(url: String) = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 15_000; readTimeout = 30_000
        setRequestProperty("User-Agent", "TabDesk")   // GitHub asks for one
    }

    private fun latest(): Release {
        val c = connect("https://api.github.com/repos/$REPO/releases/latest")
        c.setRequestProperty("Accept", "application/vnd.github+json")
        try {
            when (c.responseCode) {
                200 -> {}
                403, 429 -> throw Problem("GitHub is busy. Try again in an hour")
                404 -> throw Problem("There are no releases yet")
                else -> throw Problem("GitHub answered ${c.responseCode}")
            }
            val j = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            val assets = j.getJSONArray("assets")
            val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
                .firstOrNull { it.optString("name").endsWith(".apk") } ?: throw Problem("The newest release has no APK yet")
            return Release(j.getString("tag_name").removePrefix("v"), notes(j.optString("body")),
                apk.getString("browser_download_url"), apk.optLong("size"),
                apk.optString("digest").takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:"))
        } finally { c.disconnect() }
    }

    /** Release notes as plain text: bullets kept, Markdown's marks and the install note every release ends with dropped. */
    private fun notes(md: String): String = md.replace("\r", "").lines()
        .takeWhile { !it.startsWith("**Installing or updating") }
        .joinToString("\n") { line ->
            line.replace(Regex("""^\s*[-*] """), "• ")
                .replace(Regex("""\[([^\]]+)]\([^)]*\)"""), "\$1")
                .replace("**", "").replace("`", "")
                .replace(Regex("""(^|[\s(])\*([^*\s][^*]*)\*"""), "\$1\$2")
        }.trim()

    private fun notify(ctx: Context, r: Release) {
        if (Prefs.updateNotified == r.version) return
        Prefs.updateNotified = r.version
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (!nm.areNotificationsEnabled()) return   // the Start menu shows it too
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Updates", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(ctx, 0,
            HomeActivity.customizeIntent(ctx, Customize.ABOUT),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        nm.notify(NOTIFY_ID, Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_note_tabdesk)
            .setContentTitle("TabDesk ${r.version} is available")
            .setContentText("Tap to see what’s new and update.")
            .setContentIntent(open).setAutoCancel(true)
            .build())
    }

    // ------------------------------------------------------------ updating

    /** Downloads the available release, checks it, saves it in Download, and installs it through the helper if set up. */
    fun update(act: HomeActivity) {
        val r = available ?: return
        if (busy) return
        val app = act.applicationContext
        progress = 0
        set(State.DOWNLOADING)
        worker.execute {
            try {
                val name = try { save(app, download(app, r)) } finally { File(app.cacheDir, "update").deleteRecursively() }
                Prefs.updatingTo = r.version   // before Android ends TabDesk to replace it
                if (AdbKey.load(app) != null && (Adb.canSwitch(app) || Adb.wirelessOn(app))) {
                    main.post { set(State.INSTALLING) }
                    val answer = try { installWithHelper(app, name) } catch (e: Exception) { Log.i(TAG, "not through the helper: $e"); "" }
                    if (answer.contains("Success")) return@execute   // Android ends TabDesk any moment now
                    Regex("""Failure \[([^\]]+)]""").find(answer)?.let {
                        // Files couldn't install it either.
                        Prefs.updatingTo = null
                        removeSaved(app)
                        main.post { set(State.FAILED, failure(it.groupValues[1])) }
                        return@execute
                    }
                }
                main.post { savedAs = name; set(State.SAVED) }
            } catch (e: Exception) {
                Log.w(TAG, "update failed", e)
                main.post { set(State.FAILED, reason(e)) }
            }
        }
    }

    private fun download(ctx: Context, r: Release): File {
        val dir = File(ctx.cacheDir, "update").apply { deleteRecursively(); mkdirs() }
        val f = File(dir, "TabDesk-${r.version.filter { it.isLetterOrDigit() || it in ".-" }}.apk")
        val c = connect(r.apk)
        try {
            if (c.responseCode != 200) throw Problem("The download didn’t start (GitHub answered ${c.responseCode})")
            val total = c.contentLengthLong.takeIf { it > 0 } ?: r.size
            val sha = MessageDigest.getInstance("SHA-256")
            var got = 0L
            var shown = 0
            c.inputStream.use { inp ->
                f.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = inp.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n); sha.update(buf, 0, n); got += n
                        val pct = if (total > 0) (got * 10 / total).toInt() * 10 else 0
                        if (pct != shown) { shown = pct; main.post { progress = pct; onChange?.invoke() } }
                    }
                }
            }
            if (r.sha256 != null && sha.digest().joinToString("") { "%02x".format(it) } != r.sha256.lowercase())
                throw Problem("The download was damaged. Try again")
        } finally { c.disconnect() }
        // Before handing it to Android, which itself checks it's signed with TabDesk's key: it must be TabDesk, and newer.
        val info = ctx.packageManager.getPackageArchiveInfo(f.path, 0) ?: throw Problem("The download isn’t an app. Try again")
        if (info.packageName != ctx.packageName) throw Problem("The download isn’t TabDesk")
        if (!newer(info.versionName ?: "0", current(ctx))) throw Problem("The download isn’t newer than this TabDesk")
        return f
    }

    private fun downloads() = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

    /**
     * Copies the checked [apk] into the Download folder, where the shell (for the helper) and Files can open it.
     * Returns its name there: Android adds " (1)" when another app's file has the name.
     */
    private fun save(ctx: Context, apk: File): String {
        removeSaved(ctx)
        val cr = ctx.contentResolver
        val uri = cr.insert(downloads(), ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, apk.name)
            put(MediaStore.MediaColumns.MIME_TYPE, "application/vnd.android.package-archive")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }) ?: throw Problem("It couldn’t be saved in Download")
        try {
            (cr.openOutputStream(uri) ?: throw Problem("It couldn’t be saved in Download")).use { out ->
                apk.inputStream().use { it.copyTo(out) }
            }
            cr.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
            return cr.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: apk.name
        } catch (e: Exception) {
            runCatching { cr.delete(uri, null, null) }
            throw e
        }
    }

    /** Deletes the updates TabDesk saved in Download: only its own, never one the user downloaded. */
    private fun removeSaved(ctx: Context) = runCatching {
        ctx.contentResolver.delete(downloads(),
            "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ? AND ${MediaStore.MediaColumns.OWNER_PACKAGE_NAME} = ?",
            arrayOf("TabDesk-%.apk", ctx.packageName))
    }.onFailure { Log.w(TAG, "couldn't remove the saved update", it) }

    /** `pm install`, as the shell user, as a computer's `adb install` would. Returns what it said. */
    private fun installWithHelper(ctx: Context, name: String): String {
        if (!name.matches(Regex("""[A-Za-z0-9._ ()-]+"""))) throw Problem("Unexpected name $name")
        @Suppress("DEPRECATION")
        val path = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), name).path
        Log.i(TAG, "installing $name through the helper")
        // Piped in, as `adb install` streams it: Android's package manager can't open a file in Download itself.
        return Adb.use(ctx) {
            it.shell("f='$path'; cat \"\$f\" | pm install -r -S \$(stat -c %s \"\$f\") 2>&1", timeoutMs = 120_000)
        }.trim().also { Log.i(TAG, "pm install: $it") }
    }

    /** `pm install`'s failure, in words. */
    private fun failure(code: String) = when {
        code.startsWith("INSTALL_FAILED_INSUFFICIENT_STORAGE") -> "There isn’t enough space on the tablet"
        code.startsWith("INSTALL_FAILED_UPDATE_INCOMPATIBLE") -> "It isn’t signed like this TabDesk"
        else -> "Android didn’t install it ($code)"
    }

    /** Files, at the Download folder, where the user taps the saved update. Not Android's Downloads list: from there,
     *  Android would ask TabDesk's permission to install, which it doesn't have. */
    fun openDownloadFolder(act: HomeActivity) {
        val uri = DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:${Environment.DIRECTORY_DOWNLOADS}")
        act.safeStart(Intent(Intent.ACTION_VIEW).setDataAndType(uri, DocumentsContract.Document.MIME_TYPE_DIR))
    }

    /** At TabDesk's start: after an update, say so and tidy up. */
    fun afterStart(act: HomeActivity) {
        val to = Prefs.updatingTo ?: return
        if (state == State.INSTALLING || state == State.SAVED) return   // only the screen was rebuilt
        if (newer(to, current(act))) return   // not installed yet: it may still be waiting in Download
        Prefs.updatingTo = null
        val app = act.applicationContext
        worker.execute { removeSaved(app) }
        act.getSystemService(NotificationManager::class.java).cancel(NOTIFY_ID)
        if (current(act) == to) act.toast("TabDesk updated to $to")
    }

    /** "TabDesk is updated": tapping it goes back to TabDesk, when Android showed another home screen instead. */
    internal fun notifyUpdated(ctx: Context, to: String) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Updates", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(ctx, 1, HomeActivity.homeIntent(ctx),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        nm.notify(NOTIFY_ID, Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_note_tabdesk)
            .setContentTitle("TabDesk is updated to $to")
            .setContentText("Tap to go back to TabDesk.")
            .setContentIntent(open).setAutoCancel(true)
            .build())
    }

    private fun reason(e: Throwable): String = when (e) {
        is Problem -> e.message ?: "Something went wrong"
        is UnknownHostException, is java.net.ConnectException, is java.net.SocketTimeoutException ->
            "Couldn’t reach GitHub. Is the tablet online?"
        else -> "Something went wrong (${e.javaClass.simpleName})"
    }
}

/**
 * TabDesk's new version has been installed. While TabDesk was being replaced, Android may have shown the tablet's
 * own home screen instead, and Android 12 stays there afterwards. After TabDesk's own update, this brings it back:
 * Android doesn't let TabDesk open itself from the background then, but the helper can, and otherwise a
 * notification does it with one tap.
 */
class UpdatedReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        Prefs.init(ctx)
        val to = Prefs.updatingTo ?: return   // updated some other way: the user may be busy in another app
        val app = ctx.applicationContext
        val done = goAsync()
        thread(name = "updated") {
            try {
                Thread.sleep(2000)   // Android 16 brings TabDesk back by itself
                if (HomeActivity.inFront) return@thread
                val viaHelper = (Adb.canSwitch(app) || Adb.wirelessOn(app)) && runCatching {
                    Adb.use(app) { it.shell("am start -a android.intent.action.MAIN -c android.intent.category.HOME") }
                }.isSuccess
                Log.i("TabDeskUpdates", "updated to $to; back to the front ${if (viaHelper) "through the helper" else "by a notification"}")
                if (!viaHelper) Updates.notifyUpdated(app, to)
            } finally { done.finish() }
        }
    }
}
