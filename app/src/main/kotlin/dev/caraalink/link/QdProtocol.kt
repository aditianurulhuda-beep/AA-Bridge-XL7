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

    /** Header + ext + payload, zero-padded to a multiple of 512. totalSize excludes the padding. */
    fun frame(msgType: Int, payloadFormat: Int, payload: ByteArray, ext: ByteArray = ByteArray(0)): ByteArray {
        val total = HEADER + ext.size + payload.size
        return ByteBuffer.allocate((total + CHUNK - 1) / CHUNK * CHUNK)
            .putInt(MAGIC).putInt(total).putShort(ext.size.toShort())
            .put(msgType.toByte()).put(0).put(0).put(payloadFormat.toByte()).put(0).put(0)
            .put(ext).put(payload).array()
    }

    fun json(msgType: Int, text: String) = frame(msgType, FORMAT_JSON, text.toByteArray())

    /** Screen capture extension header: landscape (90), in-app presentation, the car's VIDEO_ARGS echoed. */
    fun videoExt(w: Int, h: Int, encodingType: Int, fps: Int, bitRate: Int, interval: Int): ByteArray =
        ByteBuffer.allocate(32).putShort(32).put(1).put(0).putInt(w).putInt(h).putShort(90).put(1)
            .put(encodingType.toByte()).putInt(fps).putInt(bitRate).putInt(interval).put(1).array()

    /** The old-format AppStatus QDLink sends once before anything else. */
    fun appStatus(sdk: Int): ByteArray = ByteBuffer.allocate(CHUNK).apply {
        put("!BIN".toByteArray()).putInt(0).putInt(512).putInt(512).putInt(64).putInt(128).putInt(128).putInt(2)
        for (i in 0 until 32) put((i + 32).toByte())
        putInt(0).putInt(1).putInt(1).putInt(sdk).putInt(2)
    }.array()

    fun nalType(au: ByteArray): Int {
        val i = if (au.size > 3 && au[2].toInt() == 1) 3 else 4
        return if (au.size > i) au[i].toInt() and 0x1F else -1
    }
}

/** QDLink's older `!BIN` format: 512-byte big-endian blocks, A6A6 text in HuMsg blocks. Layouts: QDLink 1.5.0. */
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

    fun isBin(b: ByteArray, off: Int = 0) = b.size - off >= 4 && b[off] == 0x21.toByte() &&
        b[off + 1] == 0x42.toByte() && b[off + 2] == 0x49.toByte() && b[off + 3] == 0x4E.toByte()

    /** Bytes after the block: a car HuMsg carries its A6A6 text, speech its PCM. */
    fun extraLength(block: ByteArray): Int {
        val bb = ByteBuffer.wrap(block)
        return when (bb.getInt(4)) {
            TYPE_HU -> if (bb.getInt(28) == 1) bb.getInt(8) - bb.getInt(12) else 0
            TYPE_SPEECH -> bb.getInt(8) - SIZE
            else -> 0
        }
    }

    /** A new phone block: magic, sizes, [action] and the phone's mark 0x20..0x3F. */
    fun block(type: Int, action: Int, requestSize: Int = 128, responseSize: Int = 128): ByteBuffer =
        ByteBuffer.allocate(SIZE).apply {
            put("!BIN".toByteArray()).putInt(type).putInt(SIZE).putInt(SIZE).putInt(64)
                .putInt(requestSize).putInt(responseSize).putInt(action)
            for (i in 0 until 32) put((i + 32).toByte())
        }

    /** QDLink answers a car request with its first [keep] bytes and the rest zeroed, then fills 192 on. */
    fun reply(request: ByteArray, keep: Int): ByteBuffer = ByteBuffer.wrap(request.copyOf(keep).copyOf(SIZE))

    fun upgrade(): ByteArray = block(TYPE_CMD, 2).putInt(68, CMD_UPGRADE).putInt(72, 5).array()

    fun speech(): ByteArray =
        block(TYPE_SPEECH, 0, 16, 16)
            .putInt(64, 1).putInt(68, 16000).putInt(72, 1).putInt(76, 16).array()

    /** Phone HuMsg: the block, then [text] at 512 padded to 512. */
    fun huMsg(text: ByteArray): ByteArray {
        val total = SIZE + (text.size + SIZE - 1) / SIZE * SIZE
        return ByteBuffer.allocate(total)
            .put(block(TYPE_HU, 2, 64, 0).putInt(8, total).putInt(64, text.size).array())
            .put(text)
            .array()
    }

    /** `A6A6`, flow 00, total length, app and logic ids and each arg behind hex lengths, then CRC-16/XMODEM. */
    fun a6a6(logic: String, vararg args: String): ByteArray {
        val body = StringBuilder()
            .append(hex(APP.length, 2)).append(APP)
            .append(hex(logic.length, 2)).append(logic).append(hex(args.size, 2))
        args.forEach { body.append(hex(it.toByteArray().size, 8)).append(it) }
        val text = "A6A600" + hex(14 + body.toString().toByteArray().size + 4, 8) + body
        return (text + hex(crc16(text.toByteArray()), 4)).toByteArray()
    }

    /** The logic id of an A6A6 message ("HUINFO", "BTADDRESS", "heartbeat"), or null. */
    fun logicId(p: ByteArray): String? {
        val s = String(p, Charsets.ISO_8859_1)
        if (!s.startsWith("A6A6")) return null
        return runCatching {
            val i = 16 + s.substring(14, 16).toInt(16)
            s.substring(i + 2, i + 2 + s.substring(i, i + 2).toInt(16))
        }.getOrNull()
    }

    fun crc16(b: ByteArray): Int {
        var crc = 0
        for (x in b) {
            crc = crc xor ((x.toInt() and 0xFF) shl 8)
            repeat(8) { crc = if (crc and 0x8000 != 0) (crc shl 1) xor 0x1021 else crc shl 1 }
        }
        return crc and 0xFFFF
    }

    // Locale-free: String.format can print Arabic digits.
    private fun hex(v: Int, width: Int) = v.toString(16).padStart(width, '0')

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
        while (true) {
            var start = 0
            while (start < buf.size && buf[start] == 0.toByte()) start++
            val magic = indexOfMagic(start)
            if (magic < 0) {
                if (start < buf.size) onJunk(buf.copyOfRange(start, buf.size))
                buf = ByteArray(0)
                return
            }
            if (magic > start) onJunk(buf.copyOfRange(start, magic))
            buf = buf.copyOfRange(magic, buf.size)
            if (QdBin.isBin(buf)) {
                if (buf.size < QdBin.SIZE) return
                val extra = QdBin.extraLength(buf)
                if (extra < 0 || extra > MAX_FRAME) {
                    onJunk(buf.copyOf(QdFrames.HEADER))
                    buf = buf.copyOfRange(4, buf.size)
                    continue
                }
                if (buf.size < QdBin.SIZE + extra) return
                onBin(buf.copyOf(QdBin.SIZE), buf.copyOfRange(QdBin.SIZE, QdBin.SIZE + extra))
                buf = buf.copyOfRange(QdBin.SIZE + extra, buf.size)
                continue
            }
            if (buf.size < QdFrames.HEADER) return
            val bb = ByteBuffer.wrap(buf)
            val total = bb.getInt(4)
            val ext = bb.getShort(8).toInt() and 0xFFFF
            if (total < QdFrames.HEADER + ext || total > MAX_FRAME) {
                onJunk(buf.copyOf(QdFrames.HEADER))
                buf = buf.copyOfRange(4, buf.size)
                continue
            }
            if (buf.size < total) return
            onFrame(buf[10].toInt() and 0xFF, buf[13].toInt() and 0xFF, buf.copyOfRange(QdFrames.HEADER + ext, total))
            buf = buf.copyOfRange(total, buf.size)
        }
    }

    private fun isMagicAt(i: Int): Boolean {
        val headMatches = buf[i] == 0x35.toByte() && buf[i + 1] == 0x41.toByte()
        val tailMatches = buf[i + 2] == 0x35.toByte() && buf[i + 3] == 0x41.toByte()
        return headMatches && tailMatches
    }

    private fun indexOfMagic(from: Int): Int =
        (from..buf.size - 4).firstOrNull { isMagicAt(it) || QdBin.isBin(buf, it) } ?: -1

    companion object {
        private const val MAX_FRAME = 4 * 1024 * 1024
    }
}
