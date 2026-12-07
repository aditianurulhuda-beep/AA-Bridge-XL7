package dev.caraalink.aa

import dev.caraalink.video.CarScreen
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidAutoServerTest {

    @Test
    fun closedNeverAutoOpens() {
        assertFalse(AndroidAutoServer.shouldAutoOpen(CarScreen.CLOSED, serverRunning = true))
    }

    @Test
    fun waitingOpensOnceServerRuns() {
        assertTrue(AndroidAutoServer.shouldAutoOpen(CarScreen.WAITING, serverRunning = true))
        assertFalse(AndroidAutoServer.shouldAutoOpen(CarScreen.WAITING, serverRunning = false))
    }

    @Test
    fun notRespondingOpensOnceServerRuns() {
        assertTrue(AndroidAutoServer.shouldAutoOpen(CarScreen.NOT_RESPONDING, serverRunning = true))
        assertFalse(AndroidAutoServer.shouldAutoOpen(CarScreen.NOT_RESPONDING, serverRunning = false))
    }

    @Test
    fun startingNeverAutoOpens() {
        assertFalse(AndroidAutoServer.shouldAutoOpen(CarScreen.STARTING, serverRunning = true))
        assertFalse(AndroidAutoServer.shouldAutoOpen(CarScreen.STARTING, serverRunning = false))
    }

    @Test
    fun supportNeverAutoOpens() {
        assertFalse(AndroidAutoServer.shouldAutoOpen(CarScreen.SUPPORT, serverRunning = true))
        assertFalse(AndroidAutoServer.shouldAutoOpen(CarScreen.SUPPORT, serverRunning = false))
    }

    @Test
    fun neverOpensWhenServerNotRunning() {
        assertFalse(AndroidAutoServer.shouldAutoOpen(CarScreen.WAITING, serverRunning = false))
        assertFalse(AndroidAutoServer.shouldAutoOpen(CarScreen.NOT_RESPONDING, serverRunning = false))
        assertFalse(AndroidAutoServer.shouldAutoOpen(CarScreen.CLOSED, serverRunning = false))
    }
}
