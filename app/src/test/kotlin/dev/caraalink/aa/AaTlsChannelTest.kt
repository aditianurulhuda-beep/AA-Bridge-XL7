package dev.caraalink.aa

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.OutputStream
import java.nio.file.Files
import javax.net.ssl.SSLEngine
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import org.mockito.Mockito.`when`
import org.mockito.Mockito.mock

/**
 * Pure-JVM tests for [AaTlsChannel]. Uses a default [SSLEngine] and fake streams --
 * no Android required. [DiagnosticLogger] writes to a temp dir via a mocked Context.
 */
class AaTlsChannelTest {

    private val engine = javax.net.ssl.SSLContext.getDefault().createSSLEngine()
    private val tempDir = Files.createTempDirectory("aattls-channel-test")

    private fun makeContext(): android.content.Context {
        val ctx = mock(android.content.Context::class.java)
        `when`(ctx.getExternalFilesDir(null)).thenReturn(tempDir.toFile())
        return ctx
    }

    private fun makeLogger(context: android.content.Context) =
        dev.caraalink.diagnostics.DiagnosticLogger(context, "aa-tls-test")

    /** Builds a channel whose output is captured in [out]. */
    private fun makeChannel(inputBytes: ByteArray = byteArrayOf()): Pair<AaTlsChannel, ByteArrayOutputStream> {
        val out = ByteArrayOutputStream()
        val input = DataInputStream(ByteArrayInputStream(inputBytes))
        val output = object : OutputStream() {
            override fun write(b: Int) = out.write(b)
            override fun write(b: ByteArray, off: Int, len: Int) = out.write(b, off, len)
            override fun flush() = out.flush()
            override fun close() = out.close()
        }
        val ctx = makeContext()
        return AaTlsChannel(engine, input, output, makeLogger(ctx)) to out
    }

    @Test
    fun `sendControlPlain writes framed plaintext to output`() {
        val (ch, out) = makeChannel()
        ch.sendControlPlain(AaFraming.MSG_PING_REQUEST, byteArrayOf(0x01.toByte(), 0x02.toByte()))
        val frame = out.toByteArray()
        // 2-byte header: channel(0x00) + flags(CONTROL|PLAIN|SPECIFIC|BULK = 0x03)
        assertEquals(0x00, frame[0].toInt())
        assertEquals(0x03, frame[1].toInt())
        // Size = 4 (msgid 2 bytes + body 2 bytes)
        assertEquals(0x00, frame[2].toInt())
        assertEquals(0x04, frame[3].toInt())
        // Msgid = MSG_PING_REQUEST (11 = 0x0B), then body
        assertEquals(0x00, frame[4].toInt())
        assertEquals(AaFraming.MSG_PING_REQUEST.toByte(), frame[5])
        assertArrayEquals(byteArrayOf(0x01.toByte(), 0x02.toByte()), frame.copyOfRange(6, frame.size))
    }

    @Test
    fun `receiveMessage reads a single plain bulk frame`() {
        val payload = byteArrayOf(0xDE.toByte(), 0xAD.toByte(), 0xBE.toByte(), 0xEF.toByte())
        val frame = AaFraming.frame(
            AaFraming.CHANNEL_CONTROL,
            AaFraming.FRAME_BULK,
            AaFraming.ENCRYPTION_PLAIN,
            AaFraming.MESSAGE_SPECIFIC,
            payload,
        )
        val (ch, _) = makeChannel(frame)
        val msg = ch.receiveMessage()
        assertEquals(AaFraming.CHANNEL_CONTROL, msg.channelId)
        assertEquals(AaFraming.MESSAGE_SPECIFIC, msg.messageType)
        assertArrayEquals(payload, msg.payload)
        assertEquals(1, msg.frames)
    }

    @Test
    fun `receiveMessage assembles multiple frames into one message`() {
        val payload = byteArrayOf(0x01.toByte(), 0x02.toByte(), 0x03.toByte(), 0x04.toByte(), 0x05.toByte())
        val first = AaFraming.frame(
            AaFraming.CHANNEL_CONTROL,
            AaFraming.FRAME_FIRST,
            AaFraming.ENCRYPTION_PLAIN,
            AaFraming.MESSAGE_SPECIFIC,
            payload.copyOfRange(0, 2),
            totalSize = 5,
        )
        val last = AaFraming.frame(
            AaFraming.CHANNEL_CONTROL,
            AaFraming.FRAME_LAST,
            AaFraming.ENCRYPTION_PLAIN,
            AaFraming.MESSAGE_SPECIFIC,
            payload.copyOfRange(2, 5),
        )
        val (ch, _) = makeChannel(first + last)
        val msg = ch.receiveMessage()
        assertArrayEquals(payload, msg.payload)
        assertEquals(2, msg.frames)
    }

    @Test
    fun `Message data class holds all fields`() {
        val msg = AaTlsChannel.Message(1, 2, byteArrayOf(3.toByte()), 4)
        assertEquals(1, msg.channelId)
        assertEquals(2, msg.messageType)
        assertArrayEquals(byteArrayOf(3.toByte()), msg.payload)
        assertEquals(4, msg.frames)
    }
}
