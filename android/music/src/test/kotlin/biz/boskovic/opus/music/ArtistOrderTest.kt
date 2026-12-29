package biz.boskovic.opus.music

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class ArtistOrderTest {
    @Test
    fun `artists appear directly in Croatian order regardless of catalogue order`() {
        val names = listOf("Žar", "Tin", "Bo", "Ćuk", "Čar", "Car", "ana", "2Cellos")
        assertEquals(listOf("2Cellos", "ana", "Bo", "Car", "Čar", "Ćuk", "Tin", "Žar"),
            names.sortedWith(MusicTree.artistOrder()))
    }
}
