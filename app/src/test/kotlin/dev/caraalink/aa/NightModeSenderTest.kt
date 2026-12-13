package dev.caraalink.aa

import dev.caraalink.diagnostics.DiagnosticLogger
import org.junit.Assert.assertEquals
import org.junit.Test
import org.mockito.Mockito.mock

class NightModeSenderTest {

    private val logger = mock(DiagnosticLogger::class.java)
    private val channel = FakeAaChannelSender()

    private fun nightValue(body: ByteArray): Long {
        val batch = AaProtobuf.parse(body)
        val payload = batch.first { it.number == 10 }.bytes!!
        return AaProtobuf.parse(payload).first { it.number == 1 }.varint
    }

    @Test
    fun nothingIsSentBeforeTheSensorStarts() {
        var night: Boolean? = true
        val sender = NightModeSender(logger, { channel }) { night }

        sender.sendIfChanged()

        assertEquals(0, channel.specific.size)
        night = false
        sender.sendIfChanged()
        assertEquals(0, channel.specific.size)
    }

    @Test
    fun sendsOnlyOnChangeAndMarksTheValueFirst() {
        var night: Boolean? = true
        val sender = NightModeSender(logger, { channel }) { night }
        sender.started = true

        sender.sendIfChanged()
        sender.sendIfChanged()
        assertEquals(1, channel.specific.size)
        val first = channel.specific.single()
        assertEquals(AaServiceDiscovery.CHANNEL_SENSOR, first.channelId)
        assertEquals(AaFraming.MSG_SENSOR_EVENT, first.messageId)
        assertEquals(1L, nightValue(first.body))

        night = false
        sender.sendIfChanged()
        assertEquals(2, channel.specific.size)
        assertEquals(0L, nightValue(channel.specific[1].body))

        // Unknown (no location) sends nothing and does not clear the sent marker.
        night = null
        sender.sendIfChanged()
        night = false
        sender.sendIfChanged()
        assertEquals(2, channel.specific.size)
    }

    @Test
    fun resetRearmsForTheNextAttempt() {
        var night: Boolean? = true
        val sender = NightModeSender(logger, { channel }) { night }
        sender.started = true
        sender.sendIfChanged()
        assertEquals(1, channel.specific.size)

        // New AA attempt on the same probe instance: state must not leak across sessions.
        sender.reset()
        sender.sendIfChanged() // not started on the new attempt yet
        assertEquals(1, channel.specific.size)

        sender.started = true
        sender.sendIfChanged() // same value, but a new session: sent again
        assertEquals(2, channel.specific.size)
    }

    @Test
    fun missingChannelIsANoOp() {
        val sender = NightModeSender(logger, { null }) { true }
        sender.started = true
        sender.sendIfChanged() // must not throw
    }
}
