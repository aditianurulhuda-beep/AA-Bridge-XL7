package dev.caraalink.link

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CarScreenInfoTest {
    @Test
    fun updateStoresDimensionsAndOrientation() {
        CarScreenInfo.reset()
        CarScreenInfo.update(1920, 720)
        assertEquals(1920, CarScreenInfo.width)
        assertEquals(720, CarScreenInfo.height)
        assertEquals(false, CarScreenInfo.isPortrait)

        CarScreenInfo.update(720, 1280)
        assertTrue(CarScreenInfo.isPortrait == true)
    }

    @Test
    fun invalidDimensionsIgnored() {
        CarScreenInfo.reset()
        CarScreenInfo.update(0, 100)
        assertEquals(0, CarScreenInfo.width)
        assertNull(CarScreenInfo.isPortrait)
    }
}
