package biz.boskovic.opus.player.television

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SiteTest {
    @Test
    fun onlyA1HttpsMayReceiveMediaPermission() {
        val home = Site.HOME
        assertTrue(Site.protectedMedia(home + "events/42", home, true))
        assertTrue(Site.allowed("https://go.a1xploretv.hr:443/login"))
        assertFalse(Site.protectedMedia(home, home, false))
        for (url in listOf(null, "http://go.a1xploretv.hr/", "file:///test", "data:text/html,test",
            "https://go.a1xploretv.hr.example.org", "https://go.a1xploretv.hr@other.invalid",
            "https://go.a1xploretv.hr:8443/", "https://other.invalid/?url=" + home, "about:blank")) {
            assertFalse(Site.allowed(url))
            assertFalse(Site.protectedMedia(url, home, true))
            assertFalse(Site.protectedMedia(home, url, true))
        }
    }

    @Test
    fun onlyLoginUsesTabTraversal() {
        assertTrue(Site.login(Site.HOME + "login?redirect=true"))
        assertFalse(Site.login(Site.HOME + "events/42"))
        assertFalse(Site.login("https://other.invalid/login"))
    }

    @Test
    fun desktopModeKeepsEngineVersion() {
        val ua = Site.desktop("Android TV; wv Chrome/150.0.7210.8 Mobile")
        assertTrue("X11; Linux" in ua)
        assertFalse("Android" in ua)
        assertEquals("150", ua.substringAfter("Chrome/").substringBefore("."))
    }
}
