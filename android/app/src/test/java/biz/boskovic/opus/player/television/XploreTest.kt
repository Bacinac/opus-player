package biz.boskovic.opus.player.television

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class XploreTest {
    @Test
    fun channelsProgrammesAndFilmsStayDistinct() {
        assertEquals("app://xploretv?id=2&assetType=CHANNEL", Xplore(Asset.CHANNEL, 2).link)
        assertEquals("app://xploretv?id=3&assetType=CHANNEL", Xplore(Asset.CHANNEL, 3).link)
        assertEquals("app://xploretv?id=4000000000&assetType=EVENT", Xplore(Asset.EVENT, 4000000000L).link)
        assertEquals("app://xploretv?id=43&assetType=VOD_ASSET", Xplore.film(Site.HOME + "movies/43")?.link)
        for (bad in listOf(0L, -1L, Long.MAX_VALUE)) {
            assertThrows(IllegalArgumentException::class.java) { Xplore(Asset.CHANNEL, bad) }
        }
    }

    @Test
    fun onlyA1FilmSelectionsCanOpenTheNativePlayer() {
        assertEquals(Site.HOME + "movies", Xplore.address("vod"))
        assertEquals(Site.HOME + "library", Xplore.address("recordings"))
        assertEquals(Site.HOME, Xplore.address("https://example.org"))
        for (url in listOf(null, "https://example.org/movies/1", Site.HOME + "recordings/5",
            Site.HOME + "movies/-1", Site.HOME + "movies/0", Site.HOME + "movies/1/2",
            Site.HOME + "movies/9007199254740992", Site.HOME + "events/2", Site.HOME + "movies/%31")) {
            assertNull(Xplore.film(url))
        }
    }
}
