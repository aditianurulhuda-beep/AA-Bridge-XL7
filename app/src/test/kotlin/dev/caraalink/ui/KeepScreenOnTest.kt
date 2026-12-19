package dev.caraalink.ui

import dev.caraalink.connection.ConnectionPhase
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeepScreenOnTest {

    @Test
    fun keepsScreenOnOnlyWhileConnected() {
        assertTrue(shouldKeepScreenOn(ConnectionPhase.ATTACHED))
        assertTrue(shouldKeepScreenOn(ConnectionPhase.STREAMING))
        assertTrue(shouldKeepScreenOn(ConnectionPhase.RECONNECTING))
        assertFalse(shouldKeepScreenOn(ConnectionPhase.DISCONNECTED))
        assertFalse(shouldKeepScreenOn(ConnectionPhase.SNIFFING))
        assertFalse(shouldKeepScreenOn(ConnectionPhase.ERROR))
    }
}
