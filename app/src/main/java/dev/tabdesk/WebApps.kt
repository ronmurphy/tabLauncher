package dev.tabdesk

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.net.Uri
import android.os.Process

/**
 * Web apps: websites a browser made into apps or shortcuts. TabDesk Web Apps ([WebAppsActivity]) lists them, opens
 * them and removes them.
 *
 * No other app can ask a browser to make one, so TabDesk opens the site in the browser the user picks and the user
 * taps its menu there. Chrome has Google's server build a small real app (a WebAPK) that runs on Chrome and shares its
 * sign-ins; for a site that can't be an app it makes a shortcut. Firefox makes a shortcut. TabDesk's [PinActivity]
 * puts the shortcuts on the desktop, and they show up in the list with the apps.
 *
 * On ZUI a web app's own window can't be dragged, so "In a window" opens its page in a window of TabDesk's
 * ([WebWindowActivity]) with the browser's page view inside.
 */
object WebApps {
    /** In Start's search: "pwa:facebook.com" opens TabDesk Web Apps with the site filled in. */
    const val PREFIX = "pwa:"

    /** Chrome names every web app it makes org.chromium.webapk.<hash>. */
    const val WEBAPK = "org.chromium.webapk."

    /**
     * A browser that makes web apps. Adding another (Edge, Brave, Samsung Internet) is one more row in [BROWSERS], and a
     * check on the tablet that its menu words are right and its page opens in TabDesk's window.
     */
    class Browser(
        val name: String,
        /** Its packages, the release first: the first one installed is used. */
        val pkgs: List<String>,
        /** On the card under the address, after "Open in …": what to tap in the browser, then the small print. */
        val steps: String,
        val stepsMore: String,
        /** Its colour, for the tag that says which browser a web app runs in. */
        val color: Int,
    ) {
        /** This browser's package on this tablet, or null if it isn't installed. */
        fun installed(ctx: Context): String? = pkgs.firstOrNull { enabled(ctx, it) }

        /** Where to get it. */
        val store: String get() = "market://details?id=${pkgs[0]}"
    }

    val CHROME = Browser("Chrome",
        listOf("com.android.chrome", "com.chrome.beta", "com.chrome.dev", "com.chrome.canary"),
        // Chrome's menu says "Add to Home screen" in older versions and "Install and create shortcut" in newer ones.
        "Then in Chrome, tap ⋮ → Add to Home screen (or Install and create shortcut) → Install.",
        "The new app shows up here by itself, signed in with Chrome. Chrome needs a Google account on the tablet to " +
            "make an app; without one, or for some sites, it makes a shortcut instead.",
        0xFF1A73E8.toInt())

    val FIREFOX = Browser("Firefox",
        listOf("org.mozilla.firefox", "org.mozilla.firefox_beta", "org.mozilla.fenix"),
        // Firefox 160's words: "Add app to Home screen" for a site that can be an app, else "Add to Home screen".
        "Then in Firefox, tap ⋮ → Add app to Home screen (or Add to Home screen, maybe under More) → Add.",
        "It shows up here by itself, signed in with Firefox. Firefox makes a shortcut rather than an app; " +
            "it opens the site in Firefox, or in a TabDesk window.",
        0xFFE8590C.toInt())

    val BROWSERS = listOf(CHROME, FIREFOX)

    /** What Chrome writes into a web app it makes: its start address, else the part of the site it covers. */
    private const val START_URL = "org.chromium.webapk.shell_apk.startUrl"
    private const val SCOPE = "org.chromium.webapk.shell_apk.scope"
    private const val RUNTIME_HOST = "org.chromium.webapk.shell_apk.runtimeHost"

    /** The text after "pwa:", or null if [raw] doesn't start with it. */
    fun query(raw: String): String? =
        if (raw.startsWith(PREFIX, ignoreCase = true)) raw.substring(PREFIX.length).trim() else null

    fun isWebApk(pkg: String) = pkg.startsWith(WEBAPK)

    /** The browser a web app or shortcut of package [pkg] runs in, or null. */
    fun browserOf(pkg: String): Browser? = if (isWebApk(pkg)) CHROME else BROWSERS.firstOrNull { pkg in it.pkgs }

    /** The site an address is on, as people say it: "facebook.com" for "https://www.facebook.com/home". */
    fun site(url: String?): String? {
        if (url == null) return null
        return try { java.net.URI(url).host?.lowercase()?.removePrefix("www.")?.takeIf { it.isNotEmpty() } }
        catch (_: Exception) { null }
    }

    /** What the user typed as an https:// address, or null if it isn't a web address. */
    fun address(typed: String): String? = typed.trim().takeIf { WebAddress.looksLike(it) }?.let { WebAddress.normalize(it) }

    private fun enabled(ctx: Context, pkg: String) =
        try { ctx.packageManager.getApplicationInfo(pkg, 0).enabled } catch (_: PackageManager.NameNotFoundException) { false }

    /** The browsers in [BROWSERS] on this tablet, the default browser first. */
    fun browsers(ctx: Context): List<Browser> {
        val mine = BROWSERS.filter { it.installed(ctx) != null }
        val def = defaultBrowser(ctx) ?: return mine
        return mine.sortedBy { if (def in it.pkgs) 0 else 1 }
    }

    /** The package of the browser web links open in, or null if none is set. */
    private fun defaultBrowser(ctx: Context): String? = try {
        ctx.packageManager.resolveActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")),
            PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName?.takeIf { it != "android" }
    } catch (_: Exception) { null }

    /** The web apps Chrome made, by name. */
    fun apps(): List<AppInfo> = Apps.all.filter { isWebApk(it.pkg) }.sortedBy { it.label.lowercase() }

    /** A web app's site, from what Chrome wrote into it; null if it doesn't say. */
    fun siteOf(ctx: Context, pkg: String): String? {
        val md = meta(ctx, pkg)
        return site(md?.getString(START_URL)) ?: site(md?.getString(SCOPE))
    }

    /** What Chrome wrote into a web app: its start address and the browser it runs on. */
    private fun meta(ctx: Context, pkg: String): android.os.Bundle? = try {
        ctx.packageManager.getApplicationInfo(pkg, PackageManager.GET_META_DATA).metaData
    } catch (_: Exception) { null }

    /**
     * Opens a web app Chrome made in a floating window of TabDesk's own ([WebWindowActivity]), which can be dragged,
     * with its page in the browser that made it. False when the app doesn't say its address or its browser isn't there.
     */
    fun openInWindow(act: TabActivity, app: AppInfo): Boolean {
        val md = meta(act, app.pkg) ?: return false
        val url = md.getString(START_URL) ?: return false
        val browser = md.getString(RUNTIME_HOST)?.takeIf { enabled(act, it) } ?: CHROME.installed(act) ?: return false
        return openWindow(act, url, browser, app.label, app.pkg)
    }

    /**
     * Opens a browser's shortcut in a floating window: in TabDesk's own when its address is known (a Firefox web app's),
     * else the shortcut itself, floating (it opens in the browser, whose window can be dragged).
     */
    fun openInWindow(act: TabActivity, s: ShortcutInfo): Boolean {
        val url = urlOf(s)
        if (url != null && enabled(act, s.`package`) &&
            openWindow(act, url, s.`package`, s.shortLabel?.toString() ?: site(url) ?: "", s.`package`)) return true
        return try { act.getSystemService(LauncherApps::class.java).startShortcut(s, null, act.floatingOptions()); true }
        catch (_: Exception) { false }
    }

    /** [url] in TabDesk's window, as a Custom Tab of [browser]; [owner] is the package the taskbar shows it as. */
    private fun openWindow(act: TabActivity, url: String, browser: String, name: String, owner: String): Boolean {
        val i = Intent(act, WebWindowActivity::class.java).setData(Uri.parse(url))
            .putExtra(WebWindowActivity.EXTRA_BROWSER, browser).putExtra(WebWindowActivity.EXTRA_NAME, name)
            .putExtra(WebWindowActivity.EXTRA_APP, owner)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT)
        return try { act.startActivity(i, act.floatingOptions()); true } catch (_: Exception) { false }
    }

    /**
     * A shortcut's web address, when it can be known. Firefox names a web app's shortcut by its start address; a
     * plain shortcut's address isn't shown to other apps, so for one made from Web Apps, TabDesk keeps the site it
     * opened in the browser ([pinned]).
     */
    fun urlOf(s: ShortcutInfo): String? = urlOfId(s.id) ?: Prefs.webShortcutUrls[keyOf(s)]

    /** How long after Web Apps opens a site in a browser a shortcut from that browser is taken to be for that site. */
    private const val ADDING_MS = 30 * 60 * 1000L

    /**
     * A shortcut was just put on the desktop ([PinActivity]). If a browser made it soon after Web Apps opened a site
     * in it, and it doesn't say its own address, it's that site's: kept for opening it in TabDesk's window.
     */
    fun pinned(s: ShortcutInfo) {
        if (browserOf(s.`package`) == null || urlOfId(s.id) != null) return
        val (pkg, url, at) = Prefs.webAdding?.split('\n')?.takeIf { it.size == 3 } ?: return
        if (pkg != s.`package` || System.currentTimeMillis() - (at.toLongOrNull() ?: 0) > ADDING_MS) return
        Prefs.webShortcutUrls = Prefs.webShortcutUrls + (keyOf(s) to url)
        Prefs.webAdding = null
    }

    fun urlOfId(id: String): String? = id.takeIf { (it.startsWith("https://") || it.startsWith("http://")) && site(it) != null }

    /** Notes that TabDesk's window [taskId] shows the web app [pkg] (at most the last 20 windows are kept). */
    fun windowOpened(taskId: Int, pkg: String) {
        Prefs.webWindows = (Prefs.webWindows.filterNot { it.substringBefore(':') == "$taskId" } + "$taskId:$pkg")
            .takeLast(20).toSet()
    }

    /** The web app TabDesk's window [taskId] shows, or null. */
    fun appOfWindow(taskId: Int): String? =
        Prefs.webWindows.firstOrNull { it.substringBefore(':') == "$taskId" }?.substringAfter(':')

    /**
     * The browsers' shortcuts that TabDesk holds, on its desktop: Firefox's web apps, and the sites Chrome couldn't
     * make into apps. Not a browser's own shortcuts (New tab, Passwords), which it declares in its manifest.
     */
    fun shortcuts(ctx: Context): List<ShortcutInfo> {
        val la = ctx.getSystemService(LauncherApps::class.java)
        if (!la.hasShortcutHostPermission()) return emptyList()
        return BROWSERS.flatMap { it.pkgs }.flatMap { p ->
            try {
                la.getShortcuts(LauncherApps.ShortcutQuery().setPackage(p)
                    .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED), Process.myUserHandle()).orEmpty()
            } catch (_: Exception) { emptyList() }
        }.filterNot { it.isDeclaredInManifest }
    }

    /** One shortcut of [pkg], by [id], or null if it's gone. */
    fun shortcut(ctx: Context, pkg: String, id: String): ShortcutInfo? = try {
        ctx.getSystemService(LauncherApps::class.java).getShortcuts(LauncherApps.ShortcutQuery().setPackage(pkg)
            .setShortcutIds(listOf(id)).setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED),
            Process.myUserHandle())?.firstOrNull()
    } catch (_: Exception) { null }

    /** The key a shortcut has on the desktop and in [Prefs.floatApps]. */
    fun keyOf(s: ShortcutInfo) = "${s.`package`}/${s.id}"

    /** Opens [url] in [browser], where the user makes it a web app. False when that browser isn't installed. */
    fun openIn(act: Activity, browser: Browser, url: String): Boolean {
        val pkg = browser.installed(act) ?: return false
        return try {
            act.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage(pkg).addCategory(Intent.CATEGORY_BROWSABLE))
            Prefs.webAdding = "$pkg\n$url\n${System.currentTimeMillis()}"
            true
        } catch (_: Exception) { false }
    }

    /** Takes a browser's shortcut off TabDesk's desktop, and lets Android forget it. */
    fun removeShortcut(ctx: Context, s: ShortcutInfo) {
        val pkg = s.`package`
        val items = Prefs.loadDesktop()
        if (items.removeAll { it.type == DesktopItem.SHORTCUT && it.key == keyOf(s) }) {
            Prefs.saveDesktop(items)
            Prefs.desktopRev = Prefs.desktopRev + 1   // the home screen reloads its desktop when it comes back
        }
        val keep = items.filter { it.type == DesktopItem.SHORTCUT && it.key.startsWith("$pkg/") }.map { it.key.substringAfter('/') }
        try { ctx.getSystemService(LauncherApps::class.java).pinShortcuts(pkg, keep, Process.myUserHandle()) } catch (_: Exception) { }
        Prefs.webShortcutUrls = Prefs.webShortcutUrls - keyOf(s)
    }
}
