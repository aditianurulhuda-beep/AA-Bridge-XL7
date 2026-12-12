package dev.caraalink.diagnostics

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ConnectionHistoryTest {

    private val app = RuntimeEnvironment.getApplication()

    @Before
    fun reset() {
        ConnectionHistory.clear(app)
    }

    @Test
    fun recordedSessionsComeBackWithModeAndDuration() {
        ConnectionHistory.record(app, "cable", 1_000)
        ConnectionHistory.record(app, "wireless", 2_000)

        val entries = ConnectionHistory.all(app)
        assertEquals(2, entries.size)
        val byMode = entries.associate { it.mode to it.durationMs }
        assertEquals(1_000L, byMode["cable"])
        assertEquals(2_000L, byMode["wireless"])
        assertTrue(entries.all { it.timestamp > 0 })
    }

    @Test
    fun clearEmptiesTheHistory() {
        ConnectionHistory.record(app, "cable", 1_000)
        ConnectionHistory.clear(app)
        assertTrue(ConnectionHistory.all(app).isEmpty())
    }

    @Test
    fun historyIsCappedAtFiftyEntries() {
        repeat(55) { ConnectionHistory.record(app, "m$it", it.toLong()) }

        val entries = ConnectionHistory.all(app)
        assertEquals(50, entries.size)
        val modes = entries.map { it.mode }.toSet()
        assertTrue("m54" in modes)
        assertFalse("m0" in modes)
        assertFalse("m4" in modes)
    }

    @Test
    fun corruptStoredHistoryIsDiscardedAndRecordingRecovers() {
        app.getSharedPreferences("connection_history", Context.MODE_PRIVATE)
            .edit().putString("entries", "not json!!").apply()

        assertTrue(ConnectionHistory.all(app).isEmpty())
        ConnectionHistory.record(app, "cable", 5)
        val entries = ConnectionHistory.all(app)
        assertEquals(1, entries.size)
        assertEquals("cable", entries.single().mode)
    }
}
