package dev.caraalink.link

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CarKeyDispatcherTest {
    @Test
    fun knownCustomCodesMapToMediaKeys() {
        assertEquals(KeyEvent.KEYCODE_MEDIA_NEXT, CarKeyDispatcher.mapKey(1045))
        assertEquals(KeyEvent.KEYCODE_MEDIA_PREVIOUS, CarKeyDispatcher.mapKey(1046))
        assertEquals(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, CarKeyDispatcher.mapKey(1047))
    }

    @Test
    fun plainAndroidKeycodesPassThrough() {
        assertEquals(KeyEvent.KEYCODE_MEDIA_NEXT, CarKeyDispatcher.mapKey(KeyEvent.KEYCODE_MEDIA_NEXT))
    }

    @Test
    fun unknownCodeReturnsNull() {
        assertNull(CarKeyDispatcher.mapKey(999999))
    }
}