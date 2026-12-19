package biz.boskovic.opus.player

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class HomeActivityTest {
    @Test
    fun `home offers the seven applications chosen for the television`() {
        assertEquals(
            listOf(
                "biz.boskovic.opus.player",
                "com.uniqcast.uniqtv.eronet",
                "hr.a1.android.tv.xploretv",
                "com.netflix.ninja",
                "com.google.android.youtube.tv",
                "com.aspiro.tidal",
                "com.spotify.tv.android",
            ),
            HomeOrder.PRIMARY,
        )
    }

    @Test
    fun `YouTube starts the second row without reordering saved tiles`() {
        val youtube = "com.google.android.youtube.tv"
        val saved = (HomeOrder.PRIMARY - youtube + HomeOrder.CAMERAS).toMutableList()
        java.util.Collections.swap(saved, 1, 2)
        assertEquals(saved.take(4) + youtube + saved.drop(4), HomeOrder.ordered(saved))
        assertEquals(saved + youtube, HomeOrder.ordered(saved + youtube))
    }
}
