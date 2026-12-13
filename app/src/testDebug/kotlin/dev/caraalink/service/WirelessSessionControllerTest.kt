package dev.caraalink.service

import android.os.Handler
import android.os.Looper
import dev.caraalink.connection.CarLink
import dev.caraalink.connection.ConnectionStateHolder
import dev.caraalink.diagnostics.DiagnosticLogger
import dev.caraalink.link.CarSession
import dev.caraalink.link.TransportEnd
import dev.caraalink.wireless.RememberedCar
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.mockito.Mockito.mock
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * The wireless controller extracted from the foreground service: a LAN
 * start while a cable session owns the link is ignored (foreground still
 * started, service stopped when it has no session), and the standby
 * flag resets on that ignored path.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WirelessSessionControllerTest {

    private class FakeHost : WirelessSessionController.Host {
        override var currentSession: CarSession? = null
        override var isStopping = false
        override val isStandbyMode = false
        var foregroundStarts = 0
        var wakeLocks = 0
        var wakeUnlocks = 0
        var stopSelfCalls = 0
        var notifications = 0
        val retryTexts = mutableListOf<String>()

        override fun createSession(onEnded: (String, TransportEnd) -> Unit): CarSession =
            mock(CarSession::class.java)

        override fun startForegroundWireless() {
            foregroundStarts++
        }

        override fun acquireWakeLock() {
            wakeLocks++
        }

        override fun releaseWakeLock() {
            wakeUnlocks++
        }

        override fun stopSelfCleanly() {
            stopSelfCalls++
        }

        override fun refreshNotification() {
            notifications++
        }

        override fun notifyRetryConnect(text: String) {
            retryTexts += text
        }

        override fun needsLocationForWireless(): Boolean = false

        override fun hasWirelessFineLocation(): Boolean = true
    }

    @After
    fun resetLink() {
        ConnectionStateHolder.update { it.copy(link = CarLink.NONE) }
    }

    private fun controller(host: FakeHost) = WirelessSessionController(
        RuntimeEnvironment.getApplication(),
        Handler(Looper.getMainLooper()),
        mock(DiagnosticLogger::class.java),
        host,
    )

    @Test
    fun lanStartIsIgnoredWhileCableSessionOwnsTheLink() {
        ConnectionStateHolder.update { it.copy(link = CarLink.CABLE) }
        val host = FakeHost()
        val controller = controller(host)
        controller.standbyTriggeredAttempt = true

        controller.beginWireless(RememberedCar("CarbitLink", ""), lan = true)

        assertEquals(1, host.foregroundStarts)
        assertEquals(0, host.wakeLocks)
        assertEquals(1, host.stopSelfCalls)
        assertFalse(controller.standbyTriggeredAttempt)
    }

    @Test
    fun lanStartWithExistingSessionIsIgnoredWithoutStoppingTheService() {
        ConnectionStateHolder.update { it.copy(link = CarLink.CABLE) }
        val host = FakeHost()
        host.currentSession = mock(CarSession::class.java)
        val controller = controller(host)

        controller.beginWireless(RememberedCar("CarbitLink", ""), lan = true)

        assertEquals(1, host.foregroundStarts)
        assertEquals(0, host.stopSelfCalls)
        assertTrue(host.currentSession != null)
    }
}
