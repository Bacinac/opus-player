package biz.boskovic.opus.player.television

import java.time.Instant
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class TvListTest {
    private val base = TvList.url("https://media.example.org/lineup/list.m3u")!!
    private val list = """
        #EXTM3U
        #EXTINF:-1 tvg-id="news" catchup="default" catchup-source="https://media.example.org/replay/{utc}/{duration}" catchup-days="3",News, live
        #EXTVLCOPT:http-user-agent=unused
        live/one.m3u8
        #EXTINF:5400 group-title="Film",A film
        https://media.example.org/movie.mp4
        #EXTINF:-1 tvg-type="recording",My recording
        /recorded.ts
    """.trimIndent()
    private val channels = TvList.parse(base, list, "Local")
    private val now = Instant.parse("2026-03-07T10:00:00Z").epochSecond

    @Test
    fun resolveEntriesAndKeepDifferentKinds() {
        assertEquals(listOf("live", "vod", "recordings"), channels.map { it.kind })
        assertEquals("News, live", channels.first().name)
        assertEquals("https://media.example.org/lineup/live/one.m3u8", channels.first().address.toString())
        assertEquals("news", channels.first().guide)
        assertEquals("https://media.example.org/recorded.ts", channels.last().address.toString())
        val direct = TvList.parse(base, "#EXTM3U\n#EXT-X-TARGETDURATION:5\n#EXTINF:5,\npart.ts", "TV").single()
        assertEquals(base, direct.address)
        assertTrue(direct.hls)
    }

    @Test
    fun malformedAndUnsafeAddressesNeverReachPlayback() {
        for (invalid in listOf("file:///data/local", "data:text/html,test", "http://tv.test/", "content://private",
            "https://user:pass@tv.test/path", "javascript:alert(1)")) {
            assertNull(TvList.url(invalid))
            assertThrows(IllegalArgumentException::class.java) {
                TvList.parse(base, "#EXTM3U\n#EXTINF:-1,Unsafe\n$invalid", "TV")
            }
        }
        assertThrows(IllegalArgumentException::class.java) { TvList.parse(base, "<html/>", "TV") }
    }

    @Test
    fun guideMatchesChannelAndRespectsOffsetAndArchiveWindow() {
        val xml = """
            <tv>
              <programme start="20260307110000 +0100" stop="20260307120000 +0100" channel="news"><title>B</title></programme>
              <programme start="20260307090000 +0000" stop="20260307100000 +0000" channel="news"><title>A &amp; B</title></programme>
              <programme start="20260307090000 +0000" stop="20260307100000 +0000" channel="other"><title>Hidden</title></programme>
            </tv>
        """.trimIndent()
        val shows = TvList.guide(xml, channels, now)
        assertEquals(setOf("news"), shows.keys)
        val items = shows.getValue("news")
        assertEquals(listOf("A & B", "B"), items.map { it.title })
        assertEquals(now, items.last().start)
        val live = channels.first()
        assertEquals("https://media.example.org/replay/${now - 3600}/3600", live.archive(items.first(), now).toString())
        assertNull(live.archive(items.first(), now + 3 * 86400))
        assertNull(live.archive(items.last(), now - 1))
        assertNull(live.copy(replay = "file:///local/{utc}").archive(items.last(), now))
        assertNull(live.copy(replay = "https://media.example.org/{unknown}").archive(items.last(), now))
        assertNull(channels.last().archive(items.last(), now))
    }

    @Test
    fun expiredGuideEntriesAndUnsupportedArchiveTemplatesAreNotOffered() {
        val xml = """<tv><programme start="20260304090000 +0000" stop="20260304110000 +0000" channel="news"><title>A</title></programme></tv>"""
        assertTrue(TvList.guide(xml, channels, now).isEmpty())
        val show = Programme("A", now - 80, now + 10)
        val invalid = channels.first().copy(replay = "https://other.example.org/{unsupported}")
        assertNull(invalid.archive(show, now))
        val disabled = channels.first().copy(days = 0)
        assertNull(disabled.archive(show, now))
    }

    @Test
    fun externalXmlEntitiesRejected() {
        val text = """<!DOCTYPE tv [<!ENTITY file SYSTEM "file:///test">]><tv>&file;</tv>"""
        assertThrows(IllegalArgumentException::class.java) { TvList.guide(text, channels) }
    }
}
