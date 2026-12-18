package dev.caraalink.video

import android.hardware.display.DisplayManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CarDisplayFlagsTest {

    @Test
    fun carDisplayIsPrivatePresentationNotPublic() {
        val flags = CarDisplay.VIRTUAL_DISPLAY_FLAGS
        // Private presentation display: no PUBLIC flag so the system lock screen
        // (KeyguardDisplayManager) skips this display when the phone locks.
        // Widget-only connect only needs WidgetStarterActivity to start the
        // service; the service owns the display and keeps its Presentation
        // visible. Device-verified on Xiaomi Android 14 / MIUI + AAISL7.
        assertEquals(0, flags and DisplayManager.VIRTUAL_DISPLAY_FLAG_PUBLIC)
        assertTrue(flags and DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION != 0)
        assertTrue(flags and DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY != 0)
        assertEquals(0, flags and DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR)
    }
}
