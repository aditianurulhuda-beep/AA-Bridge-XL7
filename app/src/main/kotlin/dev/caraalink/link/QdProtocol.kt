package dev.caraalink.link

import java.nio.ByteBuffer

/** QDLink (Neusoft) wire format. Layouts: research_notes/QDLink/qdlink_protocol.md. */
object QdFrames {
    const val CHUNK = 512
    const val HEADER = 16
    const val MAGIC = 0x35413541 // "5A5A"
    const val TYPE_CMD = 0
    const val TYPE_VIDEO = 1
    const val TYPE_TOUCH = 2
    const val TYPE_APP = 13
    const val FORMAT_JSON = 1
    const val FORMAT_H264 = 2

    private const val EXT_HEADER_BYTES = 32
    private const val EXT_ROTATION_DEGREES = 90
    private const val APP_STATUS_LIMIT = 128
    private const val APP_STATUS_BLOCK = 64
    private const val MARK_COUNT = 32
    private const val MARK_START = 32
    private const val NAL_START_CODE_3 = 3
    private const val NAL_START_CODE_4 = 4

    /** Header + ext + payload, zero-padded to a multiple of 512. totalSize excludes the padding. */
    fun frame(msgType: Int, payloadFormat: Int, payload: ByteArray, ext: ByteArray = ByteArray(0)): ByteArray {
        val total = HEADER + ext.size + payload.size
        return ByteBuffer.allocate((total + CHUNK - 1) / CHUNK * CHUNK)
            .putInt(MAGIC).putInt(total).putShort(ext.size.toShort())
            .put(msgType.toByte()).put(0).put(0).put(payloadFormat.toByte()).put(0).put(0)
            .put(ext).put(payload).array()
    }

    fun json(msgType: Int, text: String) = frame(msgType, FORMAT_JSON, text.toByteArray())

    /** Parameters for [videoExt], grouped to keep the call readable. */
    data class VideoExtParams(
        val w: Int,
        val h: Int,
        val encodingType: Int,
        val fps: Int,
        val bitRate: Int,
        val interval: Int,
    )

    /** Screen capture extension header: landscape (90), in-app presentation, the car's VIDEO_ARGS echoed. */
    fun videoExt(p: VideoExtParams): ByteArray =
        ByteBuffer.allocate(EXT_HEADER_BYTES).putShort(EXT_HEADER_BYTES.toShort()).put(1).put(0)
            .putInt(p.w).putInt(p.h).putShort(EXT_ROTATION_DEGREES.toShort()).put(1)
            .put(p.encodingType.toByte()).putInt(p.fps).putInt(p.bitRate).putInt(p.interval).put(1).array()

    /** The old-format AppStatus QDLink sends once before anything else. */
    fun appStatus(sdk: Int): ByteArray = ByteBuffer.allocate(CHUNK).apply {
        put("!BIN".toByteArray()).putInt(0).putInt(CHUNK).putInt(CHUNK)
            .putInt(APP_STATUS_BLOCK).putInt(APP_STATUS_LIMIT).putInt(APP_STATUS_LIMIT).putInt(2)
        for (i in 0 until MARK_COUNT) put((i + MARK_START).toByte())
        putInt(0).putInt(1).putInt(1).putInt(sdk).putInt(2)
    }.array()

    fun nalType(au: ByteArray): Int {
        val i = if (au.size > NAL_START_CODE_3 && au[2].toInt() == 1) NAL_START_CODE_3 else NAL_START_CODE_4
        return if (au.size > i) au[i].toInt() and 0x1F else -1
    }
}

/** QDLink's older `!BIN` format: 512-byte big-endian blocks, A6A6 text in HuMsg blocks. Layouts: QDLink 1.5.0. */
@Suppress("TooManyFunctions")
object QdBin {
    const val SIZE = 512
    const val TYPE_CMD = 0
    const val TYPE_SCREEN = 1
    const val TYPE_HU = 3
    const val TYPE_TOUCH = 10
    const val TYPE_SPEECH = 12
    const val CMD_VERSION = 3
    const val CMD_LAND_MODE = 5
    const val CMD_HEARTBEAT = 10
    const val CMD_PLAY_STATUS = 12
    const val CMD_UPGRADE = 13
    const val CMD_CAPTURE_SUPPORT = 16
    const val CMD_KEY_FRAME = 17
    const val ACTION_ENCODER_ARGS = 18
    /** The SSP JSON for int 1. */
    const val INT_1 = """{"D":0,"T":"i","V":1}"""

    private const val OFF_TYPE = 4
    private const val OFF_FIELD_A = 8
    private const val OFF_FIELD_B = 12
    private const val OFF_FLAG = 28
    private const val OFF_BLOCK_SIZE = 64
    private const val OFF_CMD = 68
    private const val OFF_VALUE = 72
    private const val OFF_PARAM_76 = 76
    private const val BLOCK_FIXED = 64
    private const val MARK_COUNT = 32
    private const val MARK_START = 32
    private const val SPEECH_BLOCK = 16
    private const val SPEECH_RATE = 16000
    private const val UPGRADE_VERSION = 5
    private const val BYTE_MASK = 0xFF
    private const val U16_MASK = 0xFFFF
    private const val BYTE_BITS = 8
    private const val CRC_BITS = 8
    private const val CRC16_POLY = 0x1021
    private const val CRC16_TOP_BIT = 0x8000
    private const val HEX_RADIX = 16
    private const val HEX_WIDTH_BYTE = 2
    private const val HEX_WIDTH_U32 = 8
    private const val HEX_WIDTH_CRC = 4
    private const val A6A6_PREFIX = "A6A600"
    private const val A6A6_FIXED_BYTES = 14
    private const val A6A6_TRAILER_BYTES = 4
    private const val A6A6_LOGIC_START = 16
    private const val A6A6_LEN_DIGITS = 2
    private val BIN_MAGIC = "!BIN".toByteArray(Charsets.US_ASCII)

    fun isBin(b: ByteArray, off: Int = 0) =
        b.size - off >= BIN_MAGIC.size && BIN_MAGIC.indices.all { b[off + it] == BIN_MAGIC[it] }

    /** Bytes after the block: a car HuMsg carries its A6A6 text, speech its PCM. */
    fun extraLength(block: ByteArray): Int {
        val bb = ByteBuffer.wrap(block)
        return when (bb.getInt(OFF_TYPE)) {
            TYPE_HU -> if (bb.getInt(OFF_FLAG) == 1) bb.getInt(OFF_FIELD_A) - bb.getInt(OFF_FIELD_B) else 0
            TYPE_SPEECH -> bb.getInt(OFF_FIELD_A) - SIZE
            else -> 0
        }
    }

    /** A new phone block: magic, sizes, [action] and the phone's mark 0x20..0x3F. */
    fun block(type: Int, action: Int, requestSize: Int = 128, responseSize: Int = 128): ByteBuffer =
        ByteBuffer.allocate(SIZE).apply {
            put(BIN_MAGIC).putInt(type).putInt(SIZE).putInt(SIZE).putInt(BLOCK_FIXED)
                .putInt(requestSize).putInt(responseSize).putInt(action)
            for (i in 0 until MARK_COUNT) put((i + MARK_START).toByte())
        }

    /** QDLink answers a car request with its first [keep] bytes and the rest zeroed, then fills 192 on. */
    fun reply(request: ByteArray, keep: Int): ByteBuffer = ByteBuffer.wrap(request.copyOf(keep).copyOf(SIZE))

    fun upgrade(): ByteArray =
        block(TYPE_CMD, 2).putInt(OFF_CMD, CMD_UPGRADE).putInt(OFF_VALUE, UPGRADE_VERSION).array()

    fun speech(): ByteArray =
        block(TYPE_SPEECH, 0, SPEECH_BLOCK, SPEECH_BLOCK)
            .putInt(OFF_BLOCK_SIZE, 1).putInt(OFF_CMD, SPEECH_RATE).putInt(OFF_VALUE, 1)
            .putInt(OFF_PARAM_76, SPEECH_BLOCK).array()

    /** Phone HuMsg: the block, then [text] at 512 padded to 512. */
    fun huMsg(text: ByteArray): ByteArray {
        val total = SIZE + (text.size + SIZE - 1) / SIZE * SIZE
        return ByteBuffer.allocate(total)
            .put(block(TYPE_HU, 2, BLOCK_FIXED, 0).putInt(OFF_FIELD_A, total).putInt(OFF_BLOCK_SIZE, text.size).array())
            .put(text)
            .array()
    }

    /** `A6A6`, flow 00, total length, app and logic ids and each arg behind hex lengths, then CRC-16/XMODEM. */
    fun a6a6(logic: String, vararg args: String): ByteArray {
        val body = StringBuilder()
            .append(hex(APP.length, HEX_WIDTH_BYTE)).append(APP)
            .append(hex(logic.length, HEX_WIDTH_BYTE)).append(logic).append(hex(args.size, HEX_WIDTH_BYTE))
        args.forEach { body.append(hex(it.toByteArray().size, HEX_WIDTH_U32)).append(it) }
        val length = A6A6_FIXED_BYTES + body.toString().toByteArray().size + A6A6_TRAILER_BYTES
        val text = A6A6_PREFIX + hex(length, HEX_WIDTH_U32) + body
        return (text + hex(crc16(text.toByteArray()), HEX_WIDTH_CRC)).toByteArray()
    }

    /** The logic id of an A6A6 message ("HUINFO", "BTADDRESS", "heartbeat"), or null. */
    fun logicId(p: ByteArray): String? {
        val s = String(p, Charsets.ISO_8859_1)
        if (!s.startsWith("A6A6")) return null
        return runCatching {
            val logicLength = s.substring(A6A6_FIXED_BYTES, A6A6_LOGIC_START).toInt(HEX_RADIX)
            val i = A6A6_LOGIC_START + logicLength
            s.substring(i + A6A6_LEN_DIGITS, i + A6A6_LEN_DIGITS + s.substring(i, i + A6A6_LEN_DIGITS).toInt(HEX_RADIX))
        }.getOrNull()
    }

    fun crc16(b: ByteArray): Int {
        var crc = 0
        for (x in b) {
            crc = crc xor ((x.toInt() and BYTE_MASK) shl BYTE_BITS)
            repeat(CRC_BITS) {
                crc = if (crc and CRC16_TOP_BIT != 0) (crc shl 1) xor CRC16_POLY else crc shl 1
            }
        }
        return crc and U16_MASK
    }

    // Locale-free: String.format can print Arabic digits.
    private fun hex(v: Int, width: Int) = v.toString(HEX_RADIX).padStart(width, '0')

    private const val APP = "QDRIVE_ASSISTANT"
}

/**
 * Reassembles car frames from 512-byte reads: 5A5A frames and `!BIN` blocks with their payload.
 * Zeros between frames are padding, anything else before a magic is reported as junk.
 */
class QdReader(
    private val onFrame: (msgType: Int, payloadFormat: Int, payload: ByteArray) -> Unit,
    private val onBin: (block: ByteArray, extra: ByteArray) -> Unit,
    private val onJunk: (ByteArray) -> Unit,
) {
    private var buf = ByteArray(0)

    fun feed(data: ByteArray, len: Int) {
        buf += data.copyOf(len)
        var done = false
        while (!done) {
            var start = 0
            while (start < buf.size && buf[start] == 0.toByte()) start++
            val magic = indexOfMagic(start)
            if (magic < 0) {
                if (start < buf.size) onJunk(buf.copyOfRange(start, buf.size))
                buf = ByteArray(0)
                done = true
            } else {
                if (magic > start) onJunk(buf.copyOfRange(start, magic))
                buf = buf.copyOfRange(magic, buf.size)
                val consumed = if (QdBin.isBin(buf)) consumeBin() else consumeFrame()
                if (!consumed) done = true
            }
        }
    }

    private fun consumeBin(): Boolean {
        if (buf.size < QdBin.SIZE) return false
        val extra = QdBin.extraLength(buf)
        return if (extra < 0 || extra > MAX_FRAME) {
            onJunk(buf.copyOf(QdFrames.HEADER))
            buf = buf.copyOfRange(JUNK_SKIP_BYTES, buf.size)
            true
        } else if (buf.size < QdBin.SIZE + extra) {
            false
        } else {
            onBin(buf.copyOf(QdBin.SIZE), buf.copyOfRange(QdBin.SIZE, QdBin.SIZE + extra))
            buf = buf.copyOfRange(QdBin.SIZE + extra, buf.size)
            true
        }
    }

    private fun consumeFrame(): Boolean {
        if (buf.size < QdFrames.HEADER) return false
        val bb = ByteBuffer.wrap(buf)
        val total = bb.getInt(OFF_TOTAL)
        val ext = bb.getShort(OFF_EXT_SIZE).toInt() and U16_MASK
        return if (total < QdFrames.HEADER + ext || total > MAX_FRAME) {
            onJunk(buf.copyOf(QdFrames.HEADER))
            buf = buf.copyOfRange(JUNK_SKIP_BYTES, buf.size)
            true
        } else if (buf.size < total) {
            false
        } else {
            onFrame(
                buf[OFF_MSG_TYPE].toInt() and BYTE_MASK,
                buf[OFF_PAYLOAD_FORMAT].toInt() and BYTE_MASK,
                buf.copyOfRange(QdFrames.HEADER + ext, total),
            )
            buf = buf.copyOfRange(total, buf.size)
            true
        }
    }

    private fun isMagicAt(i: Int): Boolean =
        i + MAGIC_BYTES.size <= buf.size && MAGIC_BYTES.indices.all { buf[i + it] == MAGIC_BYTES[it] }

    private fun indexOfMagic(from: Int): Int =
        (from..buf.size - MAGIC_BYTES.size).firstOrNull { isMagicAt(it) || QdBin.isBin(buf, it) } ?: -1

    companion object {
        private const val MAX_FRAME = 4 * 1024 * 1024
        private const val OFF_TOTAL = 4
        private const val OFF_EXT_SIZE = 8
        private const val OFF_MSG_TYPE = 10
        private const val OFF_PAYLOAD_FORMAT = 13
        private const val BYTE_MASK = 0xFF
        private const val U16_MASK = 0xFFFF
        private const val JUNK_SKIP_BYTES = 4
        private val MAGIC_BYTES = "5A5A".toByteArray(Charsets.US_ASCII)
    }
}
