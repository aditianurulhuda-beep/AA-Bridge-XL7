package dev.caraalink.service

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
    fun wirelessReconnectBackoffGrowsPerAttempt() {
        assertEquals(5_000L, UsbLinkForegroundService.wirelessReconnectDelayMs(attempt = 1))
        assertEquals(10_000L, UsbLinkForegroundService.wirelessReconnectDelayMs(attempt = 2))
        assertEquals(15_000L, UsbLinkForegroundService.wirelessReconnectDelayMs(attempt = 3))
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
    fun failedAttemptAlwaysGivesUpOnXl7() {
        // No reconnect window: the XL7 closes its mirror ports after a drop,
        // so retrying would only produce a false "connected" state.
        assertEquals(
            dev.caraalink.connection.WirelessPhase.FAILED,
            UsbLinkForegroundService.phaseAfterFailedAttempt(),
        )
    }
}
