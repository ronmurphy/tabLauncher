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
    fun onlyWebAddressesAreOpenedInChrome() {
        assertEquals("https://facebook.com", WebApps.address(" facebook.com "))
        assertEquals("http://192.168.1.10:8080", WebApps.address("http://192.168.1.10:8080"))
        assertNull(WebApps.address("my recipes"))
        assertNull(WebApps.address(""))
        assertNull(WebApps.address("javascript:alert(1)"))
    }
}
