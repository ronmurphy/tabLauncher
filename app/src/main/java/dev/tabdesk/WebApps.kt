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
 * Web apps: websites Chrome made into apps, and Chrome's shortcuts for sites it couldn't. TabDesk Web Apps
 * ([WebAppsActivity]) lists them, opens them and removes them.
 *
 * Only Chrome can make one. It has Google's server build a small real app (a WebAPK) that runs on Chrome and shares
 * its sign-ins, and Android gives no way for another app to ask for one, so TabDesk opens the site in Chrome and the
 * user taps Install there. A site that can't be an app becomes a shortcut, which TabDesk's [PinActivity] already puts
 * on the desktop.
 */
object WebApps {
    /** In Start's search: "pwa:facebook.com" opens TabDesk Web Apps with the site filled in. */
    const val PREFIX = "pwa:"

    /** Chrome names every web app it makes org.chromium.webapk.<hash>. */
    const val WEBAPK = "org.chromium.webapk."

    /** Chrome, then its test versions: the first one installed is the one that makes web apps. */
    val CHROMES = listOf("com.android.chrome", "com.chrome.beta", "com.chrome.dev", "com.chrome.canary")

    const val GET_CHROME = "market://details?id=com.android.chrome"

    /** What Chrome writes into a web app it makes: its start address, else the part of the site it covers. */
    private const val START_URL = "org.chromium.webapk.shell_apk.startUrl"
    private const val SCOPE = "org.chromium.webapk.shell_apk.scope"

    /** The text after "pwa:", or null if [raw] doesn't start with it. */
    fun query(raw: String): String? =
        if (raw.startsWith(PREFIX, ignoreCase = true)) raw.substring(PREFIX.length).trim() else null

    fun isWebApk(pkg: String) = pkg.startsWith(WEBAPK)

    /** The site an address is on, as people say it: "facebook.com" for "https://www.facebook.com/home". */
    fun site(url: String?): String? {
        if (url == null) return null
        return try { java.net.URI(url).host?.lowercase()?.removePrefix("www.")?.takeIf { it.isNotEmpty() } }
        catch (_: Exception) { null }
    }

    /** What the user typed as an https:// address, or null if it isn't a web address. */
    fun address(typed: String): String? = typed.trim().takeIf { WebAddress.looksLike(it) }?.let { WebAddress.normalize(it) }

    /** The installed Chrome that makes web apps, or null. */
    fun chrome(ctx: Context): String? = CHROMES.firstOrNull { p ->
        try { ctx.packageManager.getApplicationInfo(p, 0).enabled } catch (_: PackageManager.NameNotFoundException) { false }
    }

    /** The web apps Chrome made, by name. */
    fun apps(): List<AppInfo> = Apps.all.filter { isWebApk(it.pkg) }.sortedBy { it.label.lowercase() }

    /** A web app's site, from what Chrome wrote into it; null if it doesn't say. */
    fun siteOf(ctx: Context, pkg: String): String? = try {
        val md = ctx.packageManager.getApplicationInfo(pkg, PackageManager.GET_META_DATA).metaData
        site(md?.getString(START_URL)) ?: site(md?.getString(SCOPE))
    } catch (_: Exception) { null }

    /** Chrome's shortcuts that TabDesk holds, on its desktop: the sites Chrome couldn't make into apps. */
    fun shortcuts(ctx: Context): List<ShortcutInfo> {
        val la = ctx.getSystemService(LauncherApps::class.java)
        if (!la.hasShortcutHostPermission()) return emptyList()
        return CHROMES.flatMap { p ->
            try {
                la.getShortcuts(LauncherApps.ShortcutQuery().setPackage(p)
                    .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED), Process.myUserHandle()).orEmpty()
            } catch (_: Exception) { emptyList() }
        }.sortedBy { it.shortLabel?.toString()?.lowercase().orEmpty() }
    }

    /** Opens [url] in Chrome, where the user installs it. False when there's no Chrome to open it in. */
    fun openInChrome(act: Activity, url: String): Boolean {
        val pkg = chrome(act) ?: return false
        return try {
            act.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage(pkg).addCategory(Intent.CATEGORY_BROWSABLE))
            true
        } catch (_: Exception) { false }
    }

    /** Takes a Chrome shortcut off TabDesk's desktop, and lets Android forget it. */
    fun removeShortcut(ctx: Context, s: ShortcutInfo) {
        val pkg = s.`package`
        val items = Prefs.loadDesktop()
        if (items.removeAll { it.type == DesktopItem.SHORTCUT && it.key == "$pkg/${s.id}" }) {
            Prefs.saveDesktop(items)
            Prefs.desktopRev = Prefs.desktopRev + 1   // the home screen reloads its desktop when it comes back
        }
        val keep = items.filter { it.type == DesktopItem.SHORTCUT && it.key.startsWith("$pkg/") }.map { it.key.substringAfter('/') }
        try { ctx.getSystemService(LauncherApps::class.java).pinShortcuts(pkg, keep, Process.myUserHandle()) } catch (_: Exception) { }
    }
}
