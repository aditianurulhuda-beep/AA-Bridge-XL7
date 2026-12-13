package dev.caraalink.link

import dev.caraalink.diagnostics.DiagnosticLogger
import dev.caraalink.diagnostics.PerfStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito.mock
import java.nio.ByteBuffer

/**
 * The frame pump extracted from CarSession: codec-config-first framing,
 * pull-mode queue/starvation, push-mode send + bitrate restore.
 */
class MirrorFramePumpTest {

    private val logger = mock(DiagnosticLogger::class.java)
    private val scheduled = mutableListOf<Pair<Runnable, Long>>()
    private val bitRates = mutableListOf<Int>()
    private var keyRequests = 0
    private var redraws = 0
    private var bitRate = 1000
    private var pull = false

    private fun newPump() = MirrorFramePump(
        logger,
        MirrorFramePump.Callbacks(
            scheduleDelayed = { runnable, delayMs -> scheduled += runnable to delayMs },
            requestKeyFrame = { keyRequests++ },
            setBitRate = { bitRates += it },
            currentBitRate = { bitRate },
            isPullMode = { pull },
            redraw = { redraws++ },
        ),
    )

    private fun encode(pump: MirrorFramePump, bytes: ByteArray, config: Boolean = false, key: Boolean = false) {
        pump.onEncodedFrame(ByteBuffer.wrap(bytes), 0, bytes.size, config, key)
    }

    @Test
    fun codecConfigPrecedesTheFirstFrame() {
        val pump = newPump()
        val stream = FakeStream()
        pump.onDataStreamOpen(stream)

        encode(pump, "cfg".toByteArray(), config = true)
        assertTrue(stream.written.isEmpty())

        encode(pump, "key".toByteArray(), key = true)
        assertEquals(1, stream.written.size)
        assertTrue(
            stream.written.single().contentEquals(
                MirrorDataChannel.frame("cfg".toByteArray()) + MirrorDataChannel.frame("key".toByteArray()),
            ),
        )
    }

    @Test
    fun nonKeyFrameBeforeFirstKeyIsDroppedAndRequestsOne() {
        val pump = newPump()
        val stream = FakeStream()
        pump.onDataStreamOpen(stream)
        val droppedBefore = PerfStats.mirrorFramesDropped

        encode(pump, "cfg".toByteArray(), config = true)
        encode(pump, "pframe".toByteArray(), key = false)

        assertTrue(stream.written.isEmpty())
        assertEquals(1, keyRequests)
        assertEquals(droppedBefore + 1, PerfStats.mirrorFramesDropped)
    }

    @Test
    fun pullModeQueuesUntilRequestedThenAnswersStarvationWithNoFrame() {
        pull = true
        val pump = newPump()
        val stream = FakeStream()
        pump.onDataStreamOpen(stream)
        encode(pump, "cfg".toByteArray(), config = true)
        encode(pump, "key".toByteArray(), key = true)
        assertTrue(stream.written.isEmpty())

        pump.onFrameRequested(stream)
        assertEquals(1, stream.written.size)

        // Queue drained: the next request pends and schedules the starvation check.
        pump.onFrameRequested(stream)
        assertEquals(1, scheduled.size)
        assertEquals(200L, scheduled.single().second)

        scheduled.single().first.run()
        assertEquals(2, stream.written.size)
        assertTrue(stream.written[1].contentEquals(MirrorDataChannel.NO_FRAME))
        assertEquals(1, redraws)
    }

    @Test
    fun pushModeSendsImmediatelyAndRestoresBitrate() {
        bitRate = 2000
        val pump = newPump()
        val stream = FakeStream()
        pump.onDataStreamOpen(stream)
        encode(pump, "cfg".toByteArray(), config = true)

        encode(pump, "key".toByteArray(), key = true)

        assertEquals(1, stream.written.size)
        assertEquals(listOf(2000), bitRates)
    }

    @Test
    fun statsSnapshotTracksRequestsSentEncodedAndQueue() {
        pull = true
        val pump = newPump()
        val stream = FakeStream()
        pump.onDataStreamOpen(stream)
        encode(pump, "cfg".toByteArray(), config = true)
        encode(pump, "key".toByteArray(), key = true)

        var stats = pump.stats()
        assertEquals(2L, stats.encoded) // config + key both pass through onEncodedFrame
        assertEquals(1, stats.queued)
        assertEquals(0L, stats.sent)

        pump.onFrameRequested(stream)
        stats = pump.stats()
        assertEquals(1L, stats.requests)
        assertEquals(1L, stats.sent)
        assertEquals(0, stats.queued)
    }

    @Test
    fun resetForNewConfigDropsQueuedFrames() {
        pull = true
        val pump = newPump()
        val stream = FakeStream()
        pump.onDataStreamOpen(stream)
        encode(pump, "cfg".toByteArray(), config = true)
        encode(pump, "key".toByteArray(), key = true)
        assertEquals(1, pump.stats().queued)

        pump.resetForNewConfig()
        assertEquals(0, pump.stats().queued)
    }

    @Test
    fun clearDetachesTheStream() {
        val pump = newPump()
        val stream = FakeStream()
        pump.onDataStreamOpen(stream)
        pump.clear()
        encode(pump, "cfg".toByteArray(), config = true)
        encode(pump, "key".toByteArray(), key = true)
        assertTrue(stream.written.isEmpty())
    }
}
