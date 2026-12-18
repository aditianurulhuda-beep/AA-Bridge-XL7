package dev.caraalink.aa

import dev.caraalink.diagnostics.DiagnosticLogger
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLEngineResult

/** Sending surface the AV-ack and touch senders need; a seam so tests can use a fake. */
interface AaChannelSender {
    fun sendChannelSpecific(channelId: Int, messageId: Int, body: ByteArray)
    fun sendControlEncrypted(messageId: Int, body: ByteArray)
}

/**
 * An established AA channel over TLS: reads/writes AA frames, reassembles
 * messages, and encrypts/decrypts payloads through the [SSLEngine].
 *
 * Framing facts (aasdk, cited in full in [AaFraming]): the 2-byte frame
 * header and the frame-size field stay **plaintext**; only the payload is
 * TLS-wrapped. `MessageOutStream::compoundFrame` encrypts just the payload,
 * and `Cryptor::encrypt` appends the wrapped bytes after the already-written
 * header/size.
 */
class AaTlsChannel(
    private val engine: SSLEngine,
    private val input: DataInputStream,
    private val output: OutputStream,
    private val logger: DiagnosticLogger,
) : AaChannelSender {

    data class Message(
        val channelId: Int,
        val messageType: Int,
        val payload: ByteArray,
        val frames: Int,
    )

    private var pending = ByteArray(0)
    private val appOut = ByteBuffer.allocate(
        engine.session.applicationBufferSize.coerceAtLeast(APP_BUFFER_BYTES),
    )
    private val netOut = ByteBuffer.allocate(engine.session.packetBufferSize)

    /** Sends an ENCRYPTED control-channel message: payload is TLS-wrapped. */
    override fun sendControlEncrypted(messageId: Int, body: ByteArray) =
        sendEncrypted(AaFraming.CHANNEL_CONTROL, AaFraming.MESSAGE_SPECIFIC, messageId, body)

    /**
     * Sends an ENCRYPTED message on a *service's own* channel (not the
     * CONTROL channel) using the `MessageType::CONTROL` frame flag (0x04).
     * This is how aasdk's per-service `*Service::sendChannelOpenResponse()`
     * replies to `CHANNEL_OPEN_REQUEST` -- e.g.
     * `SensorSourceService::sendChannelOpenResponse()`: ENCRYPTED, channel =
     * the service's own id, `MessageType::CONTROL`, msg id 8.
     */
    fun sendChannelControl(channelId: Int, messageId: Int, body: ByteArray) =
        sendEncrypted(channelId, AaFraming.MESSAGE_CONTROL, messageId, body)

    /**
     * Sends an ENCRYPTED, `MessageType::SPECIFIC` message on a service's own
     * channel -- how aasdk's media/sensor services answer `MEDIA_MESSAGE_*`
     * and `SENSOR_MESSAGE_*` requests (e.g.
     * `VideoMediaSinkService::sendChannelSetupResponse()`,
     * `SensorSourceService::sendSensorStartResponse()`).
     */
    override fun sendChannelSpecific(channelId: Int, messageId: Int, body: ByteArray) =
        sendEncrypted(channelId, AaFraming.MESSAGE_SPECIFIC, messageId, body)

    @Synchronized
    private fun sendEncrypted(channelId: Int, messageType: Int, messageId: Int, body: ByteArray) {
        val plain = ByteArray(2 + body.size)
        AaFraming.putU16(plain, 0, messageId)
        body.copyInto(plain, 2)
        val cipher = wrap(plain)
        val frame = AaFraming.frame(
            channelId,
            AaFraming.FRAME_BULK,
            AaFraming.ENCRYPTION_ENCRYPTED,
            messageType,
            cipher,
        )
        // One ack per video/audio frame is dozens of lines a second; failures are still logged by the caller.
        if (messageId != AaFraming.MSG_AV_MEDIA_ACK) {
            logger.log(
                "TX ${AaFraming.controlMessageName(messageId)} on ${AaFraming.channelName(channelId)} " +
                    "encrypted plain=${plain.size}B cipher=${cipher.size}B",
            )
        }
        output.write(frame)
        output.flush()
    }

    /** Sends a PLAINTEXT control-channel message. */
    fun sendControlPlain(messageId: Int, body: ByteArray) {
        val frame = AaFraming.controlMessage(messageId, body)
        logger.log("TX ${AaFraming.controlMessageName(messageId)} plain ${frame.size}B")
        output.write(frame)
        output.flush()
    }

    /** Reads frames until one full message has been assembled and decrypted. */
    fun receiveMessage(): Message {
        var channelId = -1
        var messageType = AaFraming.MESSAGE_SPECIFIC
        var expectedTotal = -1
        var frames = 0
        val acc = ByteArrayOutputStream()

        while (true) {
            val frame = AaFraming.readFrame(input)
            frames++
            if (channelId < 0) {
                channelId = frame.channelId
                messageType = frame.messageType
            }
            if (frame.isFirst) expectedTotal = frame.totalSize

            val plain = if (frame.encryption == AaFraming.ENCRYPTION_ENCRYPTED) {
                unwrap(frame.payload)
            } else {
                frame.payload
            }
            acc.write(plain)

            // DiagnosticLogger.log() does a synchronous file open+append per
            // call. Video (and once active, mic) frames arrive dozens of
            // times a second; logging every one of them was the actual cause
            // of the throttled framerate/laggy touch, not phone performance
            // -- the receive loop couldn't keep up with disk I/O. Keep this
            // logging for every other (low-volume) channel.
            if (frame.channelId != AaServiceDiscovery.CHANNEL_MEDIA_SINK_VIDEO &&
                frame.channelId != AaServiceDiscovery.CHANNEL_MEDIA_SINK_MEDIA_AUDIO &&
                frame.channelId != AaServiceDiscovery.CHANNEL_MEDIA_SOURCE_MICROPHONE
            ) {
                logger.log(
                    "RX frame ch=${AaFraming.channelName(frame.channelId)} " +
                        "type=${AaFraming.frameTypeName(frame.frameType)} " +
                        "${if (frame.isPlain) "PLAIN" else "ENCRYPTED"} " +
                        "size=${frame.frameSize} encrypted->${plain.size}"
                )
            }

            // A message ends at its LAST frame. Do NOT compare accumulated
            // plaintext length against totalSize on encrypted frames: totalSize
            // counts ciphertext, so the plaintext is always shorter (TLS
            // overhead) and the loop would block forever waiting for bytes that
            // already arrived.
            if (frame.isLast) break
            if (frames > MAX_MESSAGE_FRAMES) error("message did not terminate after $frames frames")
        }

        return Message(channelId, messageType, acc.toByteArray(), frames)
    }

    /**
     * `SSLEngine` is not safe for concurrent `wrap`/`unwrap` from different
     * threads. [receiveMessage] (the session's own worker thread) calls
     * [unwrap] continuously; [sendTouch]-style sends can come from any
     * thread (e.g. [AaPreviewActivity]'s UI thread), so both [wrap] and
     * [unwrap] are synchronized on the same monitor to serialize them.
     */
    @Synchronized
    private fun wrap(plain: ByteArray): ByteArray {
        netOut.clear()
        val result = engine.wrap(ByteBuffer.wrap(plain), netOut)
        check(result.status != SSLEngineResult.Status.BUFFER_OVERFLOW) { "wrap overflow" }
        netOut.flip()
        val record = ByteArray(netOut.remaining())
        netOut.get(record)
        return record
    }

    /**
     * Feeds TLS record bytes in and returns whatever plaintext comes out.
     * Unconsumed input is retained in [pending] across calls — dropping it
     * deadlocks the stream (that bug cost us a live session, see roadmap).
     */
    @Synchronized
    private fun unwrap(record: ByteArray): ByteArray {
        pending += record
        val out = ByteArrayOutputStream()
        var done = false
        while (pending.isNotEmpty() && !done) {
            val step = unwrapChunk(pending, out)
            pending = step.pending
            when (step.status) {
                SSLEngineResult.Status.OK -> {
                    if (step.consumed == 0) done = true
                    else if (step.produced == 0 && pending.isEmpty()) done = true
                }
                SSLEngineResult.Status.BUFFER_UNDERFLOW -> done = true
                SSLEngineResult.Status.CLOSED -> done = true
                SSLEngineResult.Status.BUFFER_OVERFLOW -> error("unwrap overflow, need a larger app buffer")
            }
        }
        return out.toByteArray()
    }

    private data class UnwrapStep(
        val pending: ByteArray,
        val status: SSLEngineResult.Status,
        val consumed: Int,
        val produced: Int,
    )

    private fun unwrapChunk(pending: ByteArray, out: ByteArrayOutputStream): UnwrapStep {
        val buf = ByteBuffer.wrap(pending)
        appOut.clear()
        val result = engine.unwrap(buf, appOut)
        val consumed = buf.position()
        val nextPending = if (consumed > 0) pending.copyOfRange(consumed, pending.size) else pending
        appOut.flip()
        if (appOut.remaining() > 0) {
            val chunk = ByteArray(appOut.remaining())
            appOut.get(chunk)
            out.write(chunk)
        }
        return UnwrapStep(nextPending, result.status, consumed, result.bytesProduced())
    }

    private companion object {
        private const val APP_BUFFER_BYTES = 64 * 1024
        private const val MAX_MESSAGE_FRAMES = 512
    }
}
