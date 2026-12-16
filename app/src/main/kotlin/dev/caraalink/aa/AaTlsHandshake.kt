package dev.caraalink.aa

import java.io.DataInputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLEngineResult
import javax.net.ssl.SSLException

/**
 * Performs Android Auto's TLS handshake over the encapsulated-SSL framing
 * (MSG_ENCAPSULATED_SSL messages). Extracted from [AaSessionProbe] to keep
 * the probe orchestrator readable; the handshake state lives entirely inside
 * [handshake] and does not leak back to the caller.
 */
class AaTlsHandshake(
    private val engine: SSLEngine,
    private val input: DataInputStream,
    private val output: OutputStream,
    private val logger: dev.caraalink.diagnostics.DiagnosticLogger,
    private val running: () -> Boolean,
) {
    fun handshake() {
        val app = ByteBuffer.allocate(engine.session.applicationBufferSize)
        val netOut = ByteBuffer.allocate(engine.session.packetBufferSize)
        val empty = ByteBuffer.allocate(0)
        var pending = ByteArray(0)

        fun send(record: ByteArray) {
            if (record.isEmpty()) return
            val message = AaFraming.controlMessage(AaFraming.MSG_ENCAPSULATED_SSL, record)
            logger.log("TX ENCAPSULATED_SSL (${record.size}B)")
            logger.logBytes("TX", record, minOf(record.size, LOG_TX_BYTES))
            output.write(message)
            output.flush()
        }

        /** Next encapsulated-SSL record body, skipping anything else. */
        fun nextRecord(): ByteArray {
            while (true) {
                val frame = AaFraming.readFrame(input)
                val id = AaFraming.controlMessageId(frame.payload)
                if (id == AaFraming.MSG_ENCAPSULATED_SSL) {
                    val record = frame.payload.copyOfRange(2, frame.payload.size)
                    logger.log("RX ENCAPSULATED_SSL (${record.size}B)")
                    return record
                }
                logger.log("skipping ${AaFraming.controlMessageName(id ?: -1)} during handshake")
                AaFraming.logFrame(logger, -1, frame)
            }
        }

        var rounds = 0
        while (running() && rounds++ < MAX_ROUNDS) {
            when (engine.handshakeStatus) {
                SSLEngineResult.HandshakeStatus.NEED_TASK -> engine.delegatedTask?.run()

                SSLEngineResult.HandshakeStatus.NEED_WRAP -> {
                    netOut.clear()
                    val result = engine.wrap(empty, netOut)
                    netOut.flip()
                    val record = ByteArray(netOut.remaining())
                    netOut.get(record)
                    logger.log("wrap ${result.status} -> ${record.size}B")
                    send(record)
                }

                SSLEngineResult.HandshakeStatus.NEED_UNWRAP -> {
                    var progressed = false
                    while (true) {
                        if (pending.isEmpty()) {
                            pending = nextRecord()
                        }
                        val buf = ByteBuffer.wrap(pending)
                        app.clear()
                        val result = engine.unwrap(buf, app)
                        val consumed = buf.position()
                        if (consumed > 0) {
                            pending = pending.copyOfRange(consumed, pending.size)
                            progressed = true
                        }
                        logger.log(
                            "unwrap ${result.status}/${result.handshakeStatus} " +
                                "consumed=$consumed produced=${result.bytesProduced()} left=${pending.size}"
                        )
                        if (result.status == SSLEngineResult.Status.BUFFER_UNDERFLOW) {
                            pending += nextRecord()
                            continue
                        }
                        if (result.status == SSLEngineResult.Status.CLOSED) {
                            throw SSLException("engine closed during handshake")
                        }
                        if (engine.handshakeStatus != SSLEngineResult.HandshakeStatus.NEED_UNWRAP) break
                        if (consumed == 0 && pending.isNotEmpty()) break
                    }
                    if (!progressed && pending.isEmpty()) {
                        throw SSLException("handshake stalled with nothing buffered")
                    }
                }

                SSLEngineResult.HandshakeStatus.FINISHED,
                SSLEngineResult.HandshakeStatus.NOT_HANDSHAKING -> return

                null -> return
            }
        }
        throw SSLException("handshake did not complete (${engine.handshakeStatus})")
    }

    private fun logFrame(index: Int, f: AaFraming.Frame) {
        val enc = if (f.isPlain) "PLAIN" else "ENCRYPTED"
        val mtype = if (f.messageType == AaFraming.MESSAGE_CONTROL) "CONTROL" else "SPECIFIC"
        val named = if (f.channelId == AaFraming.CHANNEL_CONTROL && f.isPlain) {
            AaFraming.controlMessageId(f.payload)?.let { " ${AaFraming.controlMessageName(it)}" }.orEmpty()
        } else ""
        logger.log(
            "RX #$index ch=${AaFraming.channelName(f.channelId)}(${f.channelId}) " +
                "type=${AaFraming.frameTypeName(f.frameType)} $enc $mtype size=${f.frameSize}$named"
        )
        if (f.payload.isNotEmpty()) logger.logBytes("RX", f.payload, minOf(f.payload.size, LOG_RX_BYTES))
    }

    private companion object {
        private const val LOG_TX_BYTES = 64
        private const val LOG_RX_BYTES = 256
        private const val MAX_ROUNDS = 120
    }
}
