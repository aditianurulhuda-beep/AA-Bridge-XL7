package dev.caraalink.aa

import dev.caraalink.diagnostics.DiagnosticLogger

/**
 * Android Auto's frame/message codec — the layer *below* the protocol and
 * *above* the socket. Everything here is taken from `opencardev/aasdk`
 * (branch `newdev`), the same public GPL source the head-unit identity in
 * `assets/aa/` came from. No guesses:
 *
 * - `src/Messenger/FrameHeader.cpp` — 2-byte header:
 *     byte 0 = channel id
 *     byte 1 = encryption | message type | frame type
 *   read back as `b1 & 0x03` (frame), `b1 & 0x04` (message),
 *   `b1 & 0x08` (encryption).
 * - `src/Messenger/FrameSize.cpp` — SHORT is `uint16` big-endian frame size;
 *   EXTENDED (FIRST frames only) adds a `uint32` big-endian *total* size.
 * - `src/Messenger/MessageId.cpp` — message id is a `uint16` big-endian.
 * - `src/Channel/Control/ControlServiceChannel.cpp::sendVersionRequest` —
 *   control message payload is message id followed by the body.
 *
 * A *message* is one or more frames sharing a channel; the payloads
 * concatenate. Only single-frame (BULK) messages are produced here, which is
 * all the version exchange needs.
 */
@Suppress("TooManyFunctions")
object AaFraming {

    // ChannelId — order matters, it is the enum's ordinal (ChannelId.hpp).
    const val CHANNEL_CONTROL = 0
    const val CHANNEL_SENSOR = 1
    const val CHANNEL_MEDIA_SINK = 2
    const val CHANNEL_MEDIA_SINK_VIDEO = 3
    const val CHANNEL_INPUT_SOURCE = 8

    // FrameType.hpp
    const val FRAME_MIDDLE = 0x00
    const val FRAME_FIRST = 0x01
    const val FRAME_LAST = 0x02
    const val FRAME_BULK = 0x03 // FIRST | LAST

    // MessageType.hpp
    const val MESSAGE_SPECIFIC = 0x00
    const val MESSAGE_CONTROL = 0x04

    // EncryptionType.hpp
    const val ENCRYPTION_PLAIN = 0x00
    const val ENCRYPTION_ENCRYPTED = 0x08

    // ControlMessageType.proto
    const val MSG_VERSION_REQUEST = 1
    const val MSG_VERSION_RESPONSE = 2
    const val MSG_ENCAPSULATED_SSL = 3
    const val MSG_AUTH_COMPLETE = 4
    const val MSG_SERVICE_DISCOVERY_REQUEST = 5
    const val MSG_SERVICE_DISCOVERY_RESPONSE = 6
    const val MSG_CHANNEL_OPEN_REQUEST = 7
    const val MSG_CHANNEL_OPEN_RESPONSE = 8
    const val MSG_PING_REQUEST = 11
    const val MSG_PING_RESPONSE = 12
    const val MSG_NAV_FOCUS_REQUEST = 13
    const val MSG_NAV_FOCUS_NOTIFICATION = 14
    const val MSG_AUDIO_FOCUS_REQUEST = 18
    const val MSG_AUDIO_FOCUS_NOTIFICATION = 19
    const val MSG_SHUTDOWN_REQUEST = 15
    const val MSG_SHUTDOWN_RESPONSE = 16

    // MediaMessageId.proto (media sink/source channels)
    const val MSG_MEDIA_DATA = 0
    // Collides numerically with MSG_VERSION_REQUEST (both 1) -- only valid on
    // a media sink/source channel, never on CONTROL. aasdk's messageHandler()
    // routes this straight to onMediaIndication(payload) with NO timestamp
    // prefix (unlike MEDIA_MESSAGE_DATA) -- it's the SPS/PPS codec config,
    // sent once before the first MEDIA_MESSAGE_DATA frame.
    const val MSG_MEDIA_CODEC_CONFIG = 1
    const val MSG_MEDIA_SETUP = 32768
    const val MSG_MEDIA_START = 32769
    const val MSG_MEDIA_STOP = 32770
    const val MSG_MEDIA_CONFIG = 32771
    const val MSG_MEDIA_VIDEO_FOCUS_REQUEST = 32775
    const val MSG_MEDIA_VIDEO_FOCUS_NOTIFICATION = 32776
    const val MSG_AV_MEDIA_ACK = 32772
    const val MSG_MEDIA_MICROPHONE_REQUEST = 32773
    // Quirk, cited from aasdk's MediaSourceService::sendMicrophoneOpenResponse():
    // the response re-sends the REQUEST id, there is no separate response id in
    // practice even though MediaMessageId.proto defines 32774.

    // SensorMessageId.proto (sensor channel)
    const val MSG_SENSOR_REQUEST = 32769
    const val MSG_SENSOR_RESPONSE = 32770
    const val MSG_SENSOR_EVENT = 32771

    // InputMessageId.proto (input channel)
    const val MSG_INPUT_REPORT = 32769
    const val MSG_INPUT_BINDING_REQUEST = 32770
    const val MSG_INPUT_BINDING_RESPONSE = 32771

    /** include/aasdk/Version.hpp — what aasdk advertises to the gearhead. */
    const val PROTOCOL_MAJOR = 1
    const val PROTOCOL_MINOR = 6

    private const val BYTE_MASK = 0xFF
    private const val MASK_FRAME_TYPE = 0x03
    private const val MASK_MESSAGE_TYPE = 0x04
    private const val MASK_ENCRYPTION = 0x08
    private const val BYTE_BITS = 8
    private const val U16_BYTES = 2
    private const val U32_BYTES = 4
    private const val FRAME_HEADER_BYTES = 2
    private const val SIZE_FIELD_SHORT = 2
    private const val SIZE_FIELD_EXTENDED = 6
    private const val LOG_BYTES_LIMIT = 256
    private const val NAL_HEADER_MASK = 0x1F
    private const val NAL_TYPE_IDR = 5
    private const val START_CODE_LEN_3 = 3
    private const val START_CODE_LEN_4 = 4

    data class Frame(
        val channelId: Int,
        val frameType: Int,
        val messageType: Int,
        val encryption: Int,
        val frameSize: Int,
        val totalSize: Int,
        val payload: ByteArray,
    ) {
        val isFirst: Boolean get() = frameType and FRAME_FIRST != 0
        val isLast: Boolean get() = frameType and FRAME_LAST != 0
        val isPlain: Boolean get() = encryption == ENCRYPTION_PLAIN
    }

    /** Header fields for a single [frame]. */
    data class FrameHeader(
        val channelId: Int,
        val frameType: Int,
        val encryption: Int,
        val messageType: Int,
    )

    /** Encodes one frame around [payload]. */
    fun frame(
        header: FrameHeader,
        payload: ByteArray,
        totalSize: Int = payload.size,
    ): ByteArray {
        val sizeField = if (header.frameType == FRAME_FIRST) SIZE_FIELD_EXTENDED else SIZE_FIELD_SHORT
        val out = ByteArray(FRAME_HEADER_BYTES + sizeField + payload.size)
        out[0] = header.channelId.toByte()
        out[1] = (header.encryption or header.messageType or header.frameType).toByte()
        putU16(out, FRAME_HEADER_BYTES, payload.size)
        if (sizeField == SIZE_FIELD_EXTENDED) putU32(out, FRAME_HEADER_BYTES + U16_BYTES, totalSize)
        payload.copyInto(out, FRAME_HEADER_BYTES + sizeField)
        return out
    }

    /** Control-channel message: `uint16` big-endian [messageId] + [body]. */
    fun controlMessage(messageId: Int, body: ByteArray = ByteArray(0), encryption: Int = ENCRYPTION_PLAIN): ByteArray {
        val payload = ByteArray(U16_BYTES + body.size)
        putU16(payload, 0, messageId)
        body.copyInto(payload, U16_BYTES)
        return frame(FrameHeader(CHANNEL_CONTROL, FRAME_BULK, encryption, MESSAGE_SPECIFIC), payload)
    }

    /**
     * The version request, byte for byte as aasdk builds it: message id 1,
     * then major/minor as two big-endian uint16s.
     *
     * With the defaults this is `00 03 00 06 00 01 00 01 00 06`.
     */
    fun versionRequest(
        major: Int = PROTOCOL_MAJOR,
        minor: Int = PROTOCOL_MINOR,
    ): ByteArray {
        val body = ByteArray(U16_BYTES * 2)
        putU16(body, 0, major)
        putU16(body, U16_BYTES, minor)
        return controlMessage(MSG_VERSION_REQUEST, body)
    }

    fun putU16(dst: ByteArray, offset: Int, value: Int) {
        for (i in 0 until U16_BYTES) {
            dst[offset + i] = (value ushr (BYTE_BITS * (U16_BYTES - 1 - i))).toByte()
        }
    }

    fun putU32(dst: ByteArray, offset: Int, value: Int) {
        for (i in 0 until U32_BYTES) {
            dst[offset + i] = (value ushr (BYTE_BITS * (U32_BYTES - 1 - i))).toByte()
        }
    }

    fun u16(src: ByteArray, offset: Int): Int {
        var value = 0
        for (i in 0 until U16_BYTES) {
            value = (value shl BYTE_BITS) or (src[offset + i].toInt() and BYTE_MASK)
        }
        return value
    }

    fun u32(src: ByteArray, offset: Int): Int {
        var value = 0
        for (i in 0 until U32_BYTES) {
            value = (value shl BYTE_BITS) or (src[offset + i].toInt() and BYTE_MASK)
        }
        return value
    }

    /** Message id of a control-channel payload, or null if it is too short. */
    fun controlMessageId(payload: ByteArray): Int? =
        if (payload.size >= 2) u16(payload, 0) else null

    fun channelName(id: Int): String = when (id) {
        CHANNEL_CONTROL -> "CONTROL"
        CHANNEL_SENSOR -> "SENSOR"
        CHANNEL_MEDIA_SINK -> "MEDIA_SINK"
        CHANNEL_MEDIA_SINK_VIDEO -> "MEDIA_SINK_VIDEO"
        CHANNEL_INPUT_SOURCE -> "INPUT_SOURCE"
        else -> "ch$id"
    }

    fun controlMessageName(id: Int): String =
        CONTROL_MESSAGE_NAMES[id] ?: "msg#$id"

    private val CONTROL_MESSAGE_NAMES: Map<Int, String> = mapOf(
        MSG_VERSION_REQUEST to "VERSION_REQUEST",
        MSG_VERSION_RESPONSE to "VERSION_RESPONSE",
        MSG_ENCAPSULATED_SSL to "ENCAPSULATED_SSL",
        MSG_SERVICE_DISCOVERY_REQUEST to "SERVICE_DISCOVERY_REQUEST",
        MSG_SERVICE_DISCOVERY_RESPONSE to "SERVICE_DISCOVERY_RESPONSE",
        MSG_PING_REQUEST to "PING_REQUEST",
        MSG_PING_RESPONSE to "PING_RESPONSE",
        MSG_NAV_FOCUS_REQUEST to "NAV_FOCUS_REQUEST",
        MSG_NAV_FOCUS_NOTIFICATION to "NAV_FOCUS_NOTIFICATION",
        MSG_CHANNEL_OPEN_REQUEST to "CHANNEL_OPEN_REQUEST",
        MSG_CHANNEL_OPEN_RESPONSE to "CHANNEL_OPEN_RESPONSE",
        MSG_AUDIO_FOCUS_REQUEST to "AUDIO_FOCUS_REQUEST",
        MSG_AUDIO_FOCUS_NOTIFICATION to "AUDIO_FOCUS_NOTIFICATION",
        MSG_SHUTDOWN_REQUEST to "SHUTDOWN_REQUEST",
        MSG_SHUTDOWN_RESPONSE to "SHUTDOWN_RESPONSE",
        MSG_MEDIA_DATA to "MEDIA_DATA",
        MSG_MEDIA_SETUP to "MEDIA_SETUP",
        MSG_MEDIA_START to "MEDIA_START/SENSOR_REQUEST", // same numeric id, different channel namespace
        MSG_MEDIA_STOP to "MEDIA_STOP", // also id 32770: MSG_SENSOR_RESPONSE shares it; first match wins
        MSG_MEDIA_CONFIG to "MEDIA_CONFIG",
        MSG_MEDIA_VIDEO_FOCUS_REQUEST to "MEDIA_VIDEO_FOCUS_REQUEST",
        MSG_MEDIA_VIDEO_FOCUS_NOTIFICATION to "MEDIA_VIDEO_FOCUS_NOTIFICATION",
        MSG_AV_MEDIA_ACK to "AV_MEDIA_ACK",
    )

    /** Reads one frame from [input] and returns its parsed header + payload. */
    fun readFrame(input: java.io.DataInputStream): Frame {
        val header = ByteArray(2)
        input.readFully(header)
        val channelId = header[0].toInt() and BYTE_MASK
        val flags = header[1].toInt() and BYTE_MASK
        val frameType = flags and MASK_FRAME_TYPE
        val messageType = flags and MASK_MESSAGE_TYPE
        val encryption = flags and MASK_ENCRYPTION

        val sizeField = if (frameType == FRAME_FIRST) SIZE_FIELD_EXTENDED else SIZE_FIELD_SHORT
        val sizeBytes = ByteArray(sizeField)
        input.readFully(sizeBytes)
        val frameSize = u16(sizeBytes, 0)
        val totalSize = if (sizeField == SIZE_FIELD_EXTENDED) u32(sizeBytes, U16_BYTES) else frameSize

        val payload = ByteArray(frameSize)
        if (frameSize > 0) input.readFully(payload)
        return Frame(channelId, frameType, messageType, encryption, frameSize, totalSize, payload)
    }

    /** Logs a received frame (index + header + payload hex dump). */
    fun logFrame(logger: DiagnosticLogger, index: Int, f: Frame) {
        val enc = if (f.isPlain) "PLAIN" else "ENCRYPTED"
        val mtype = if (f.messageType == MESSAGE_CONTROL) "CONTROL" else "SPECIFIC"
        val named = if (f.channelId == CHANNEL_CONTROL && f.isPlain) {
            controlMessageId(f.payload)?.let { " ${controlMessageName(it)}" }.orEmpty()
        } else ""
        logger.log(
            "RX #$index ch=${channelName(f.channelId)}(${f.channelId}) " +
                "type=${frameTypeName(f.frameType)} $enc $mtype size=${f.frameSize}$named"
        )
        if (f.payload.isNotEmpty()) logger.logBytes("RX", f.payload, minOf(f.payload.size, LOG_BYTES_LIMIT))
    }

    /** "FIRST|LAST", "BULK", ... for logs. */
    fun frameTypeName(t: Int): String = when (t) {
        FRAME_BULK -> "BULK"
        FRAME_FIRST -> "FIRST"
        FRAME_LAST -> "LAST"
        FRAME_MIDDLE -> "MIDDLE"
        else -> "frame$t"
    }

    /** True if [nal] (one or more Annex-B NAL units) contains an IDR slice (type 5). */
    fun containsIdr(nal: ByteArray): Boolean {
        var i = 0
        while (i < nal.size - START_CODE_LEN_4) {
            val startCode = nal[i] == 0.toByte() && nal[i + 1] == 0.toByte() &&
                (
                    nal[i + 2] == 1.toByte() ||
                        (
                            nal[i + 2] == 0.toByte() && i + START_CODE_LEN_3 < nal.size &&
                                nal[i + START_CODE_LEN_3] == 1.toByte()
                            )
                    )
            if (startCode) {
                val headerAt = if (nal[i + 2] == 1.toByte()) i + START_CODE_LEN_3 else i + START_CODE_LEN_4
                if (headerAt < nal.size && (nal[headerAt].toInt() and NAL_HEADER_MASK) == NAL_TYPE_IDR) {
                    return true
                }
                i = headerAt
            } else {
                i++
            }
        }
        return false
    }
}
