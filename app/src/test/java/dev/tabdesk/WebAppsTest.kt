package dev.tabdesk

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** TabDesk Web Apps' plain parts: Start's "pwa:", what counts as Chrome's web app, and the site under a name. */
class WebAppsTest {
    @Test
    fun pwaInStartGivesTheSiteAfterIt() {
        assertEquals("facebook.com", WebApps.query("pwa:facebook.com"))
        assertEquals("facebook.com", WebApps.query("PWA:  facebook.com "))
        assertEquals("", WebApps.query("pwa:"))
        assertNull(WebApps.query("web:facebook.com"))
        assertNull(WebApps.query("facebook.com"))
    }

    @Test
    fun onlyChromesOwnPackagesAreWebApps() {
        assertTrue(WebApps.isWebApk("org.chromium.webapk.a1b2c3d4e5f6"))
        assertFalse(WebApps.isWebApk("com.android.chrome"))
        assertFalse(WebApps.isWebApk("org.chromium.webapkx"))
        assertFalse(WebApps.isWebApk("com.example.org.chromium.webapk.fake"))
    }

    @Test
    fun theSiteIsTheHostWithoutWww() {
        assertEquals("facebook.com", WebApps.site("https://www.facebook.com/home?ref=pwa"))
        assertEquals("m.wikipedia.org", WebApps.site("https://m.wikipedia.org/"))
        assertEquals("example.com", WebApps.site("https://EXAMPLE.com"))
        assertNull(WebApps.site(null))
        assertNull(WebApps.site("not a url"))
        assertNull(WebApps.site("file:///sdcard/x.html"))
    }

    @Test
    fun eachWebAppSaysItsBrowser() {
        assertEquals("Chrome", WebApps.browserOf("org.chromium.webapk.a1b2c3d4e5f6")?.name)
        assertEquals("Chrome", WebApps.browserOf("com.chrome.beta")?.name)
        assertEquals("Firefox", WebApps.browserOf("org.mozilla.firefox")?.name)
        assertEquals("Firefox", WebApps.browserOf("org.mozilla.fenix")?.name)
        assertNull(WebApps.browserOf("org.mozilla.focus"))
        assertNull(WebApps.browserOf("com.example.app"))
    }

    @Test
    fun aFirefoxWebAppsShortcutIsNamedByItsAddress() {
        assertEquals("https://mastodon.social/home", WebApps.urlOfId("https://mastodon.social/home"))
        assertEquals("mastodon.social", WebApps.site(WebApps.urlOfId("https://mastodon.social/home")))
        // A plain shortcut's name is a random id, and a browser's own shortcuts have names like these.
        assertNull(WebApps.urlOfId("0f8fad5b-d9cb-469f-a165-70867728950e"))
        assertNull(WebApps.urlOfId("open_new_tab"))
        assertNull(WebApps.urlOfId("https://"))
    }

    @Test
    fun onlyWebAddressesAreOpenedInChrome() {
        assertEquals("https://facebook.com", WebApps.address(" facebook.com "))
        assertEquals("http://192.168.1.10:8080", WebApps.address("http://192.168.1.10:8080"))
        assertNull(WebApps.address("my recipes"))
        assertNull(WebApps.address(""))
        assertNull(WebApps.address("javascript:alert(1)"))
    }
}
