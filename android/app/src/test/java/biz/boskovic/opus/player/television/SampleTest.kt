package biz.boskovic.opus.player.television

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class SampleTest {
    private val start = Sample(1920, 1080, 1.0, 40, 4)

    @Test
    fun videoFramesAndDropsAreIndependentOfDisplayRefresh() {
        assertEquals(
            "1920x1080 fps=50.00 frames=250 dropped=2 seconds=5.00",
            Sample(1920, 1080, 6.0, 290, 6).report(start),
        )
        assertEquals(
            "1920x1080 fps=25.00 frames=125 dropped=0 seconds=5.00",
            Sample(1920, 1080, 6.0, 165, 4).report(start),
        )
    }

    @Test
    fun ignoreSeeksPlaybackChangesAndResets() {
        val end = Sample(1920, 1080, 6.0, 290, 5)
        assertNull(end.report(null))
        assertNull(end.copy(width = 1280).report(start))
        assertNull(end.copy(time = 42.0).report(start))
        assertNull(end.copy(dropped = 2).report(start))
        assertNull(end.copy(total = 0).report(start))
        assertNull(end.copy(time = Double.NaN).report(start))
        assertNull(end.copy(dropped = 500).report(start))
    }
}
