package dev.caraalink.aa

import dev.caraalink.diagnostics.DiagnosticLogger
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.nio.ByteBuffer
import java.util.concurrent.atomic.AtomicReference
import javax.net.ssl.SSLSession
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLEngineResult
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import org.mockito.Mockito.`when`
import org.mockito.Mockito.any
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify

class AaTlsHandshakeTest {

    private val logger = mock(DiagnosticLogger::class.java)

    private fun engineWithStatus(status: AtomicReference<SSLEngineResult.HandshakeStatus>): SSLEngine {
        val session = mock(SSLSession::class.java)
        `when`(session.getApplicationBufferSize()).thenReturn(4096)
        `when`(session.getPacketBufferSize()).thenReturn(4096)
        val engine = mock(SSLEngine::class.java)
        `when`(engine.session).thenReturn(session)
        `when`(engine.handshakeStatus).thenAnswer { status.get() }
        return engine
    }

    private fun handshake(
        engine: SSLEngine, input: ByteArray = ByteArray(0),
        output: ByteArrayOutputStream = ByteArrayOutputStream(),
    ) {
        AaTlsHandshake(engine, DataInputStream(ByteArrayInputStream(input)), output, logger) { true }.handshake()
    }

    @Test
    fun alreadyFinishedReturnsWithoutTouchingTheEngine() {
        val engine = engineWithStatus(AtomicReference(SSLEngineResult.HandshakeStatus.NOT_HANDSHAKING))
        handshake(engine)
        verify(engine, never()).wrap(any<ByteBuffer>(), any<ByteBuffer>())
        verify(engine, never()).unwrap(any<ByteBuffer>(), any<ByteBuffer>())
    }

    @Test
    fun needWrapSendsTheRecordAsAnEncapsulatedSslMessage() {
        val status = AtomicReference(SSLEngineResult.HandshakeStatus.NEED_WRAP)
        val engine = engineWithStatus(status)
        `when`(engine.wrap(any<ByteBuffer>(), any<ByteBuffer>())).thenAnswer { invocation ->
            val dst = invocation.getArgument(1) as ByteBuffer
            dst.put("RECORD".toByteArray(Charsets.UTF_8))
            status.set(SSLEngineResult.HandshakeStatus.FINISHED)
            SSLEngineResult(SSLEngineResult.Status.OK, SSLEngineResult.HandshakeStatus.FINISHED, 0, 6)
        }

        val output = ByteArrayOutputStream()
        handshake(engine, output = output)

        val frame = AaFraming.readFrame(DataInputStream(ByteArrayInputStream(output.toByteArray())))
        assertEquals(AaFraming.MSG_ENCAPSULATED_SSL, AaFraming.controlMessageId(frame.payload))
        assertArrayEquals("RECORD".toByteArray(Charsets.UTF_8), frame.payload.copyOfRange(2, frame.payload.size))
    }

    @Test
    fun needUnwrapSkipsNonSslFramesAndFeedsTheRecordToTheEngine() {
        val record = "HELLO-TLS".toByteArray(Charsets.UTF_8)
        val input = AaFraming.controlMessage(AaFraming.MSG_VERSION_REQUEST, byteArrayOf(9)) +
            AaFraming.controlMessage(AaFraming.MSG_ENCAPSULATED_SSL, record)

        val status = AtomicReference(SSLEngineResult.HandshakeStatus.NEED_UNWRAP)
        val engine = engineWithStatus(status)
        val consumed = AtomicReference<ByteArray?>()
        `when`(engine.unwrap(any<ByteBuffer>(), any<ByteBuffer>())).thenAnswer { invocation ->
            val src = invocation.getArgument(0) as ByteBuffer
            val bytes = ByteArray(src.remaining())
            src.duplicate().get(bytes)
            consumed.set(bytes)
            src.position(src.limit())
            status.set(SSLEngineResult.HandshakeStatus.FINISHED)
            SSLEngineResult(SSLEngineResult.Status.OK, SSLEngineResult.HandshakeStatus.FINISHED, bytes.size, 0)
        }

        handshake(engine, input = input)

        assertArrayEquals(record, consumed.get())
    }
}
