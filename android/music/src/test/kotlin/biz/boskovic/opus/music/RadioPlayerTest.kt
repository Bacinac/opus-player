package biz.boskovic.opus.music

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class RadioPlayerTest {
    @Test
    fun `ICY and separate artist fields retain the station`() {
        val expected = RadioLines("One - Two", "Artist · FM")
        assertEquals(expected, radioLines("FM", " Artist - One - Two ", null, null))
        assertEquals(expected, radioLines("FM", "One - Two", "Artist", null))
        assertEquals(expected, radioLines("FM", "Artist – One - Two", "Artist", null))
    }

    @Test
    fun `announcements and empty updates do not invent an artist`() {
        assertEquals(RadioLines("News", "FM"), radioLines("FM", "News", null, "Rock"))
        assertEquals(RadioLines("FM", "Rock"), radioLines("FM", " ", null, "Rock"))
        assertEquals(RadioLines("FM", null), radioLines("FM", "fm", null, null))
        assertEquals(RadioLines("Show", "FM"), radioLines("FM", "FM - Show", null, null))
    }
}
