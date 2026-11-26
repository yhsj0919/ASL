package dev.alr.graphics

import org.junit.Assert.assertEquals
import org.junit.Test

class TextInputTest {
    @Test fun inputMethodNewlineUsesReturnKey() {
        assertEquals(0xff0d, textKeysym('\n'.code))
        assertEquals(0xff0d, textKeysym('\r'.code))
        assertEquals(0xff09, textKeysym('\t'.code))
    }

    @Test fun committedTextPreservesUnicode() {
        assertEquals('A'.code, textKeysym('A'.code))
        assertEquals(0x01004e2d, textKeysym('中'.code))
        assertEquals(0x0101f642, textKeysym(0x1f642))
    }
}
