package dev.caraalink.ui

import dev.caraalink.link.CarSession
import org.junit.Assert.assertEquals
import org.junit.Test

class HomePollingTest {

    @Test
    fun `server poll stays fast while the server is running`() {
        assertEquals(
            CarSession.SERVER_POLL_MS,
            serverPollIntervalMs(serverRunning = true, waitingSinceMs = 1_000L, nowMs = 1_000_000L),
        )
    }

    @Test
    fun `server poll stays fast for the first 30 s of waiting`() {
        // No wait in progress yet (waitingSince unset) is fast regardless of the clock.
        assertEquals(CarSession.SERVER_POLL_MS, serverPollIntervalMs(false, waitingSinceMs = 0L, nowMs = 999_999L))
        // Inside the grace window, whether the state is known-off or still unknown.
        assertEquals(CarSession.SERVER_POLL_MS, serverPollIntervalMs(false, waitingSinceMs = 10_000L, nowMs = 39_999L))
        assertEquals(CarSession.SERVER_POLL_MS, serverPollIntervalMs(null, waitingSinceMs = 10_000L, nowMs = 39_999L))
    }

    @Test
    fun `server poll backs off to 10 s after 30 s of waiting`() {
        assertEquals(10_000L, serverPollIntervalMs(false, waitingSinceMs = 10_000L, nowMs = 40_000L))
        assertEquals(10_000L, serverPollIntervalMs(null, waitingSinceMs = 10_000L, nowMs = 400_000L))
    }
}
