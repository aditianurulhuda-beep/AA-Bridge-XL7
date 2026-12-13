package dev.caraalink.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ConnectionMetricsTest {

    private val app = RuntimeEnvironment.getApplication()

    @Before
    fun reset() {
        app.getSharedPreferences("connection_metrics", android.content.Context.MODE_PRIVATE)
            .edit().clear().apply()
    }

    @Test
    fun firstAttemptSuccessRecordsTapsAndTime() {
        ConnectionMetrics.recordAppOpened(app)
        ConnectionMetrics.recordConnectTap(app)
        ConnectionMetrics.recordConnectTap(app)
        ConnectionMetrics.recordAttemptStarted(app, TransportKind.HOTSPOT, viaStandby = false)

        val durationMs = ConnectionMetrics.recordStreaming(app)

        assertTrue(durationMs >= 0)
        val summary = ConnectionMetrics.summary(app, TransportKind.HOTSPOT)
        assertEquals(1, summary.attempts)
        assertEquals(1, summary.successes)
        assertEquals(1, summary.firstAttemptSuccesses)
        assertEquals(100, summary.firstAttemptSuccessPercent)
        assertEquals(2.0, summary.avgTapsToConnected, 0.0)
        assertEquals(0, ConnectionMetrics.standbySuccesses(app))

        // A duplicate streaming report for the consumed attempt is a no-op.
        assertEquals(-1L, ConnectionMetrics.recordStreaming(app))
        assertEquals(1, ConnectionMetrics.summary(app, TransportKind.HOTSPOT).successes)
    }

    @Test
    fun retryLosesFirstAttemptCreditButKeepsTheRun() {
        ConnectionMetrics.recordAppOpened(app)
        ConnectionMetrics.recordConnectTap(app)
        ConnectionMetrics.recordAttemptStarted(app, TransportKind.WIFI, viaStandby = false)
        ConnectionMetrics.recordRetryAttempt(app)

        ConnectionMetrics.recordStreaming(app)

        val summary = ConnectionMetrics.summary(app, TransportKind.WIFI)
        assertEquals(1, summary.attempts)
        assertEquals(1, summary.successes)
        assertEquals(0, summary.firstAttemptSuccesses)
        assertEquals(0, summary.firstAttemptSuccessPercent)
    }

    @Test
    fun standbyTriggeredStreamCountsAsStandbySuccess() {
        ConnectionMetrics.recordAttemptStarted(app, TransportKind.HOTSPOT, viaStandby = true)

        ConnectionMetrics.recordStreaming(app)

        assertEquals(1, ConnectionMetrics.standbySuccesses(app))
        assertEquals(1, ConnectionMetrics.summary(app, TransportKind.HOTSPOT).successes)
    }

    @Test
    fun endedAttemptDoesNotStreamLater() {
        ConnectionMetrics.recordAttemptStarted(app, TransportKind.USB, viaStandby = false)
        ConnectionMetrics.recordAttemptEnded(app)

        assertEquals(-1L, ConnectionMetrics.recordStreaming(app))

        val summary = ConnectionMetrics.summary(app, TransportKind.USB)
        assertEquals(1, summary.attempts)
        assertEquals(0, summary.successes)
    }

    @Test
    fun appOpenedResetsPendingTaps() {
        ConnectionMetrics.recordConnectTap(app)
        ConnectionMetrics.recordAppOpened(app)
        ConnectionMetrics.recordAttemptStarted(app, TransportKind.WIFI, viaStandby = false)

        ConnectionMetrics.recordStreaming(app)

        assertEquals(0.0, ConnectionMetrics.summary(app, TransportKind.WIFI).avgTapsToConnected, 0.0)
    }

    @Test
    fun appOpenedDuringAttemptPreservesItsTaps() {
        ConnectionMetrics.recordConnectTap(app)
        ConnectionMetrics.recordAttemptStarted(app, TransportKind.HOTSPOT, viaStandby = true)
        // Opening the app mid-search (e.g. to watch it) must not erase the
        // QS tap that started this journey.
        ConnectionMetrics.recordAppOpened(app)

        ConnectionMetrics.recordStreaming(app)

        assertEquals(1.0, ConnectionMetrics.summary(app, TransportKind.HOTSPOT).avgTapsToConnected, 0.0)
    }

    @Test
    fun stalePendingAttemptIsClearedOnNextAppOpen() {
        ConnectionMetrics.recordConnectTap(app)
        ConnectionMetrics.recordAttemptStarted(app, TransportKind.WIFI, viaStandby = false)
        // Process died mid-attempt; next launch long after must not preserve it.
        ShadowSystemClock.advanceBy(Duration.ofMinutes(6))
        ConnectionMetrics.recordAppOpened(app)

        assertEquals(-1L, ConnectionMetrics.recordStreaming(app))
        assertEquals(1, ConnectionMetrics.summary(app, TransportKind.WIFI).attempts)
        assertEquals(0, ConnectionMetrics.summary(app, TransportKind.WIFI).successes)

        // The pre-kill tap is gone too: a fresh journey streams with 0 taps.
        ConnectionMetrics.recordAttemptStarted(app, TransportKind.WIFI, viaStandby = false)
        ConnectionMetrics.recordStreaming(app)
        assertEquals(0.0, ConnectionMetrics.summary(app, TransportKind.WIFI).avgTapsToConnected, 0.0)
    }

    @Test
    fun retryKeepsTheOriginalAttemptClock() {
        ConnectionMetrics.recordAttemptStarted(app, TransportKind.WIFI, viaStandby = false)
        ShadowSystemClock.advanceBy(Duration.ofSeconds(5))
        ConnectionMetrics.recordRetryAttempt(app)
        ShadowSystemClock.advanceBy(Duration.ofSeconds(3))

        val durationMs = ConnectionMetrics.recordStreaming(app)

        // Whole journey (8 s), not just the post-retry segment (3 s).
        assertEquals(8_000L, durationMs)
        assertEquals(8_000L, ConnectionMetrics.summary(app, TransportKind.WIFI).avgTimeToStreamingMs)
    }
}
