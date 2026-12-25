package biz.boskovic.opus.player

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class TclShortcutsTest {
    @Test
    fun `only the three TCL remote pairs are claimed`() {
        assertEquals(TclButton.CHANNEL, TclButton.match(227, 4020))
        assertEquals(TclButton.MEDIA, TclButton.match(236, 4057))
        assertEquals(TclButton.PRIME, TclButton.match(752, 4099))
        assertNull(TclButton.match(227, 3))
        assertNull(TclButton.match(233, 4077))
        assertNull(TclButton.match(115, 24))
        assertNull(TclButton.match(0, 4020))
    }
}
