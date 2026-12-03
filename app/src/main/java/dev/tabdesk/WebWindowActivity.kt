package dev.tabdesk

import android.app.Activity
import android.app.ActivityManager
import android.content.Intent
import android.os.Bundle

/**
 * A web app in a floating window of TabDesk's own, with the page in the browser that made the app.
 *
 * A web app Chrome made starts itself in a new task, and on ZUI such a window gets no "•••" handle, so it can't be
 * dragged. TabDesk instead opens this activity floating (a task it made, which ZUI does give a handle) and at once
 * opens the page as a Custom Tab of that browser on top of it, in the same task: the browser's own page view, with
 * its cookies, so the user stays signed in. When the user closes the page (✕, or Back on its first page), this
 * activity comes back to the front and closes the window.
 *
 * The data is the page to open, [EXTRA_BROWSER] the browser's package, [EXTRA_NAME] the web app's name. One window
 * per page (documentLaunchMode intoExisting): opening the same web app again brings its window forward.
 */
class WebWindowActivity : Activity() {
    companion object {
        const val EXTRA_BROWSER = "dev.tabdesk.extra.BROWSER"
        const val EXTRA_NAME = "dev.tabdesk.extra.NAME"
        /** The web app's package, so the taskbar can give this window that app's button. */
        const val EXTRA_APP = "dev.tabdesk.extra.APP"
        private const val CT_SESSION = "android.support.customtabs.extra.SESSION"
        private const val CT_TITLE = "android.support.customtabs.extra.TITLE_VISIBILITY"
    }

    /** Whether the page has covered this activity since it opened it; coming back after that means it was closed. */
    private var covered = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        @Suppress("DEPRECATION")
        intent.getStringExtra(EXTRA_NAME)?.let { setTaskDescription(ActivityManager.TaskDescription(it)) }
        Prefs.init(this)
        intent.getStringExtra(EXTRA_APP)?.let { WebApps.windowOpened(taskId, it) }
        if (savedInstanceState == null && !openPage()) finishAndRemoveTask()
        else covered = savedInstanceState?.getBoolean("covered") ?: false
    }

    private fun openPage(): Boolean {
        val url = intent.data ?: return false
        val browser = intent.getStringExtra(EXTRA_BROWSER) ?: return false
        val tab = Intent(Intent.ACTION_VIEW, url).setPackage(browser)
            // An empty session marks it as a Custom Tab; no NEW_TASK, so it opens in this window's task.
            .putExtras(Bundle().apply { putBinder(CT_SESSION, null) })
            .putExtra(CT_TITLE, 1 /* show the page's title */)
        return try { startActivity(tab); true } catch (_: Exception) { false }
    }

    override fun onStop() {
        super.onStop()
        covered = true
    }

    override fun onResume() {
        super.onResume()
        if (covered) finishAndRemoveTask()
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putBoolean("covered", covered)
    }
}
