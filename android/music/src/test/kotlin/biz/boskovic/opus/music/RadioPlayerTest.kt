package biz.boskovic.opus.music

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class RadioPlayerTest {
    @Test
    fun `show the artist and station from OPUS without parsing the song again`() {
        assertEquals("Artist · FM", Broadcast("One - Two", "Artist", "FM", null).detail)
        assertEquals("FM", Broadcast("News", "", "FM", null).detail)
        assertEquals(null, Broadcast("FM", "", "FM", null).detail)
    }
}
