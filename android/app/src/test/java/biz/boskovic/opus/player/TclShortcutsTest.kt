package biz.boskovic.opus.player

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class TclShortcutsTest {
    @Test
    fun `only the three TCL remote pairs are claimed`() {
        assertEquals(TclRemote.match(227, 4020)?.label, "TCL Channel")
        assertEquals(TclRemote.match(236, 4057)?.label, "Media")
        assertEquals(TclRemote.match(752, 4099)?.label, "Prime Video")
        assertNull(TclRemote.match(227, 3))
        assertNull(TclRemote.match(233, 4077))
        assertNull(TclRemote.match(115, 24))
        assertNull(TclRemote.match(0, 4020))
    }

    @Test
    fun `protect navigation settings power typing and volume`() {
        for (code in listOf(3, 4, 19, 23, 24, 25, 26, 34, 66, 164, 176, 4077)) {
            assertEquals(false, eligible(code, 1))
        }
        assertEquals(false, eligible(0, 0))
        assertEquals(true, eligible(0, 601))
        assertEquals(true, eligible(183, 0))
    }

    @Test
    fun `tap is immediate unless disambiguation is necessary`() {
        val timers = mutableListOf<() -> Unit>()
        val fired = mutableListOf<String>()
        val tracker = PressTracker({ _, run -> timers.add(run) }) { fired.add(it.path) }
        val tap = mapOf(Press.TAP to Destination("tap"))
        val all = tap + mapOf(Press.HOLD to Destination("hold"), Press.DOUBLE to Destination("double"))
        tracker.start("a", tap)
        assertEquals(listOf("tap"), fired)
        tracker.release("a", false)
        tracker.start("b", all)
        tracker.release("b", false)
        tracker.start("b", all)
        tracker.release("b", false)
        tracker.start("c", all)
        tracker.start("d", all)
        tracker.release("d", true)
        tracker.start("e", all)
        tracker.release("e", false)
        assertEquals(listOf("tap", "double"), fired)
        timers.forEach { it() }
        tracker.release("c", false)
        assertEquals(listOf("tap", "double", "hold", "tap"), fired)
    }
}
