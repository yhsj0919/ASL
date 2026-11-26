package dev.alr.graphics

import androidx.compose.ui.unit.IntRect
import org.junit.Assert.assertEquals
import org.junit.Test

class WindowViewportTest {
    @Test fun menuStaysAtItsLinuxAnchorInsteadOfScreenCenter() {
        val viewport = WindowViewport(IntRect(0, 222, 3408, 2232), IntRect(100, 50, 3508, 2060))
        assertEquals(IntRect(20, 267, 620, 767), viewport.project(IntRect(120, 95, 720, 595)))
    }

    @Test fun floatingHostOffsetAndGuestOriginAreBothApplied() {
        val viewport = WindowViewport(IntRect(1000, 400, 2600, 1400), IntRect(300, 200, 1900, 1200))
        assertEquals(IntRect(1200, 500, 1600, 800), viewport.project(IntRect(500, 300, 900, 600)))
    }

    @Test fun smallerGuestSurfaceIsCenteredWithoutUpscaling() {
        val viewport = WindowViewport(IntRect(0, 0, 1000, 800), IntRect(100, 50, 900, 650))
        assertEquals(IntRect(120, 130, 220, 230), viewport.project(IntRect(120, 80, 220, 180)))
    }
}
