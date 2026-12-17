package dev.caraalink.service

import android.content.pm.ServiceInfo
import dev.caraalink.connection.CarLink
import dev.caraalink.connection.ConnectionPhase
import dev.caraalink.connection.ConnectionSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkPolicyTest {
    private val error = ConnectionSnapshot(phase = ConnectionPhase.ERROR)

    @Test
    fun stopsOnlyOnTheChangeIntoError() {
        assertTrue(UsbLinkForegroundService.shouldStopOnError(ConnectionPhase.STREAMING, error))
        // A leftover ERROR must not stop a new cable session's first update.
        assertFalse(UsbLinkForegroundService.shouldStopOnError(ConnectionPhase.ERROR, error.copy(link = CarLink.CABLE)))
        assertFalse(
            UsbLinkForegroundService.shouldStopOnError(
                ConnectionPhase.STREAMING,
                error.copy(link = CarLink.WIRELESS),
            ),
        )
        assertFalse(
            UsbLinkForegroundService.shouldStopOnError(
                ConnectionPhase.ATTACHED,
                ConnectionSnapshot(phase = ConnectionPhase.STREAMING),
            ),
        )
    }

    @Test
    fun stopsServiceOnlyOnNewErrorWithoutSession() {
        assertTrue(
            UsbLinkForegroundService.shouldStopService(
                ConnectionPhase.STREAMING,
                error,
                hasSession = false,
            ),
        )
        assertFalse(
            UsbLinkForegroundService.shouldStopService(
                ConnectionPhase.STREAMING,
                error,
                hasSession = true,
            ),
        )
        // Leftover ERROR must not stop a new cable session's first update.
        assertFalse(
            UsbLinkForegroundService.shouldStopService(
                ConnectionPhase.ERROR,
                error.copy(link = CarLink.CABLE),
                hasSession = false,
            ),
        )
        assertFalse(
            UsbLinkForegroundService.shouldStopService(
                ConnectionPhase.STREAMING,
                error.copy(link = CarLink.WIRELESS),
                hasSession = false,
            ),
        )
    }

    @Test
    fun helloPortsKeepLegacyFallbackOnlyWhenAsked() {
        // Fresh mDNS discovery: advertised port first, legacy 10930 as fallback.
        assertEquals(listOf(10931, 10930), UsbLinkForegroundService.helloPorts(10931, legacyFallback = true))
        assertEquals(listOf(10930), UsbLinkForegroundService.helloPorts(10930, legacyFallback = true))
        // Tier-1 cached-IP fast path: single guess at the last advertised port;
        // a miss goes straight to tier-2 mDNS instead of burning CarHello retries.
        assertEquals(listOf(10931), UsbLinkForegroundService.helloPorts(10931, legacyFallback = false))
    }

    @Test
    fun wirelessSearchWindowIsNinetySeconds() {
        assertEquals(90_000L, UsbLinkForegroundService.SEARCH_TIMEOUT_MS)
    }

    @Test
    fun sessionStartMayDeclareMicOnlyFromApi33() {
        // From API 33 the microphone (C2D) type is exempt from the
        // already-running requirement; below it, every type must be granted.
        assertFalse(UsbLinkForegroundService.sdkAllowsStartWithMic(32))
        assertTrue(UsbLinkForegroundService.sdkAllowsStartWithMic(33))
        assertTrue(UsbLinkForegroundService.sdkAllowsStartWithMic(34))
    }

    @Test
    fun foregroundTypesAlwaysIncludeConnectedDeviceOnly() {
        assertEquals(
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
            UsbLinkForegroundService.foregroundTypes(
                wireless = false, sdkInt = 34, hasFineLocation = false, withMic = false,
            ),
        )
    }

    @Test
    fun foregroundTypesAddLocationOnlyForWirelessScansUpToApi32() {
        val base = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        assertEquals(
            base or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION,
            UsbLinkForegroundService.foregroundTypes(
                wireless = true, sdkInt = 32, hasFineLocation = true, withMic = false,
            ),
        )
        // API 33+: Wi-Fi Direct scans no longer count as location access.
        assertEquals(
            base,
            UsbLinkForegroundService.foregroundTypes(
                wireless = true, sdkInt = 33, hasFineLocation = true, withMic = false,
            ),
        )
        // No permission, no location type -- and never for a cable start.
        assertEquals(
            base,
            UsbLinkForegroundService.foregroundTypes(
                wireless = true, sdkInt = 32, hasFineLocation = false, withMic = false,
            ),
        )
        assertEquals(
            base,
            UsbLinkForegroundService.foregroundTypes(
                wireless = false, sdkInt = 32, hasFineLocation = true, withMic = false,
            ),
        )
    }

    @Test
    fun foregroundTypesAddMicrophoneOnlyWhenWantedAndApi30Plus() {
        val base = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        assertEquals(
            base or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
            UsbLinkForegroundService.foregroundTypes(
                wireless = false, sdkInt = 34, hasFineLocation = false, withMic = true,
            ),
        )
        // The microphone type does not exist below Android 11; passing it throws there.
        assertEquals(
            base,
            UsbLinkForegroundService.foregroundTypes(
                wireless = false, sdkInt = 29, hasFineLocation = false, withMic = true,
            ),
        )
        // Not wanted (no active AA session): never declared, even on new APIs.
        assertEquals(
            base,
            UsbLinkForegroundService.foregroundTypes(
                wireless = true, sdkInt = 34, hasFineLocation = true, withMic = false,
            ),
        )
    }
}
