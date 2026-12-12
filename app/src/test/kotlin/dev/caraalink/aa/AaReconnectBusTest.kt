package dev.caraalink.aa

import java.util.concurrent.atomic.AtomicInteger
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class AaReconnectBusTest {

    @After
    fun clearCallback() {
        AaReconnectBus.onVideoSettingsChanged = null
    }

    @Test
    fun registeredCallbackFiresAndClearingUnregistersIt() {
        val calls = AtomicInteger(0)
        AaReconnectBus.onVideoSettingsChanged = { calls.incrementAndGet() }
        AaReconnectBus.onVideoSettingsChanged?.invoke()
        AaReconnectBus.onVideoSettingsChanged?.invoke()
        assertEquals(2, calls.get())

        AaReconnectBus.onVideoSettingsChanged = null
        AaReconnectBus.onVideoSettingsChanged?.invoke()
        assertEquals(2, calls.get())
    }
}
