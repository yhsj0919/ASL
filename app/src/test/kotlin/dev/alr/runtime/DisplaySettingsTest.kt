package dev.alr.runtime

import org.junit.Assert.assertEquals
import org.junit.Test

class DisplaySettingsTest {
    @Test fun androidLogicalDensityMapsToLinuxPointDensity() {
        assertEquals(96, DisplaySettings().dpi(160))
        assertEquals(240, DisplaySettings().dpi(400))
        assertEquals(300, DisplaySettings(125).dpi(400))
    }

    @Test(expected = IllegalArgumentException::class)
    fun invalidUserScaleIsRejected() { DisplaySettings(0) }
}
