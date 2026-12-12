package dev.caraalink.aa

import dev.caraalink.diagnostics.DiagnosticLogger
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.ExecutorService
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.mockito.Mockito.mock

/** Runs every task inline so assertions need no waiting. */
private class DirectExecutor : AbstractExecutorService() {
    override fun execute(command: Runnable) = command.run()
    override fun shutdown() = Unit
    override fun shutdownNow(): MutableList<Runnable> = mutableListOf()
    override fun isShutdown() = false
    override fun isTerminated() = false
    override fun awaitTermination(timeout: Long, unit: TimeUnit) = true
}

class AaTouchSenderTest {

    private val logger = mock(DiagnosticLogger::class.java)
    private val channel = FakeAaChannelSender()
    private val executor: ExecutorService = DirectExecutor()

    private fun sender(getChannel: () -> AaChannelSender? = { channel }) = AaTouchSender(logger, getChannel, executor)

    private fun sentReport(): ByteArray {
        assertEquals(1, channel.specific.size)
        val sent = channel.specific.single()
        assertEquals(AaServiceDiscovery.CHANNEL_INPUT_SOURCE, sent.channelId)
        assertEquals(AaFraming.MSG_INPUT_REPORT, sent.messageId)
        return sent.body
    }

    @Test
    fun touchReportEncodesPointersActionAndTimestamp() {
        sender().sendTouch(listOf(Triple(10, 20, 0), Triple(30, 40, 1)), actionIndex = 1, action = 2)

        val report = AaProtobuf.parse(sentReport())
        assertTrue(report.first { it.number == 1 }.varint > 0)

        val touchEvent = AaProtobuf.parse(report.first { it.number == 3 }.bytes ?: ByteArray(0))
        assertEquals(1L, touchEvent.first { it.number == 2 }.varint)
        assertEquals(2L, touchEvent.first { it.number == 3 }.varint)

        val pointers = touchEvent.filter { it.number == 1 }.map { AaProtobuf.parse(it.bytes ?: ByteArray(0)) }
        assertEquals(2, pointers.size)
        assertEquals(10L, pointers[0].first { it.number == 1 }.varint)
        assertEquals(20L, pointers[0].first { it.number == 2 }.varint)
        assertEquals(0L, pointers[0].first { it.number == 3 }.varint)
        assertEquals(30L, pointers[1].first { it.number == 1 }.varint)
        assertEquals(40L, pointers[1].first { it.number == 2 }.varint)
        assertEquals(1L, pointers[1].first { it.number == 3 }.varint)
    }

    @Test
    fun singleTouchOverloadDefaultsActionIndexAndPointerId() {
        sender().sendTouch(5, 6, action = 1)

        val touchEvent = AaProtobuf.parse(AaProtobuf.parse(sentReport()).first { it.number == 3 }.bytes ?: ByteArray(0))
        assertEquals(0L, touchEvent.first { it.number == 2 }.varint)
        assertEquals(1L, touchEvent.first { it.number == 3 }.varint)
        val pointer = AaProtobuf.parse(touchEvent.first { it.number == 1 }.bytes ?: ByteArray(0))
        assertEquals(5L, pointer.first { it.number == 1 }.varint)
        assertEquals(6L, pointer.first { it.number == 2 }.varint)
        assertEquals(0L, pointer.first { it.number == 3 }.varint)
    }

    @Test
    fun emptyPointersSendNothing() {
        sender().sendTouch(emptyList(), actionIndex = 0, action = 0)
        assertTrue(channel.specific.isEmpty())
    }

    @Test
    fun nullChannelSendsNothing() {
        sender { null }.sendTouch(1, 2, action = 1)
        sender { null }.ping()
        assertTrue(channel.specific.isEmpty())
        assertTrue(channel.control.isEmpty())
    }

    @Test
    fun pingSendsPingRequest() {
        sender().ping()

        assertEquals(1, channel.control.size)
        val sent = channel.control.single()
        assertEquals(AaFraming.MSG_PING_REQUEST, sent.messageId)
        val fields = AaProtobuf.parse(sent.body)
        assertTrue(fields.first { it.number == 1 }.varint > 0)
        assertEquals(0L, fields.first { it.number == 2 }.varint)
    }
}
