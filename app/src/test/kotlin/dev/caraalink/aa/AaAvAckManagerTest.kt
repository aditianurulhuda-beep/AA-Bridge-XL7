package dev.caraalink.aa

import dev.caraalink.diagnostics.DiagnosticLogger
import org.junit.Assert.assertEquals
import org.junit.Test
import org.mockito.Mockito.mock

class AaAvAckManagerTest {

    private val logger = mock(DiagnosticLogger::class.java)
    private val channel = FakeAaChannelSender()

    private fun ackFields(): List<AaProtobuf.Field> {
        assertEquals(1, channel.specific.size)
        val sent = channel.specific.single()
        assertEquals(8, sent.channelId)
        assertEquals(AaFraming.MSG_AV_MEDIA_ACK, sent.messageId)
        return AaProtobuf.parse(sent.body)
    }

    @Test
    fun ackCarriesTheRecordedSessionAndOneFrame() {
        val manager = AaAvAckManager(logger) { channel }
        manager.recordSession(8, 42)
        manager.sendAvAck(8)
        val fields = ackFields()
        assertEquals(42L, fields.first { it.number == 1 }.varint)
        assertEquals(1L, fields.first { it.number == 2 }.varint)
    }

    @Test
    fun unknownChannelAcksSessionZero() {
        val manager = AaAvAckManager(logger) { channel }
        manager.sendAvAck(8)
        val fields = ackFields()
        assertEquals(0L, fields.first { it.number == 1 }.varint)
        assertEquals(1L, fields.first { it.number == 2 }.varint)
    }

    @Test
    fun missingChannelIsANoOp() {
        val manager = AaAvAckManager(logger) { null }
        manager.recordSession(8, 42)
        manager.sendAvAck(8) // must not throw
    }
}
