package dev.caraalink.link

import android.view.MotionEvent
import dev.caraalink.diagnostics.DiagnosticLogger
import java.nio.ByteBuffer
import java.nio.ByteOrder

private const val U16_MASK = 0xFFFF
private const val REQ_HEADER_BYTES = 8
private const val NANOS_PER_MS = 1_000_000L

/** Head unit's CONFIG_CAPTURE request (layout in claude/roadmap.md). */
data class CaptureConfig(
    val width: Int,
    val height: Int,
    val wantFps: Int,
    val wantEncoder: Int,
    val bitRate: Int,
    val orientation: Int,
    val displayId: Int,
    val supportExtendProtocol: Int,
    /** CarbitLink sizes go down to a multiple of 16. QDLink only rounds to even. */
    val align: Int = 16,
) {
    val encodeWidth get() = width and (align - 1).inv()
    val encodeHeight get() = height and (align - 1).inv()

    companion object {
        fun parse(b: ByteArray): CaptureConfig {
            val bb = ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN)
            val w = bb.short.toInt() and U16_MASK
            val h = bb.short.toInt() and U16_MASK
            val fps = bb.int
            val enc = bb.int.let { if (it == 0) 1 else it }
            bb.int // supportCodec
            bb.short; bb.short // min/max quality
            val bitRate = bb.int
            var orientation = 0
            var displayId = 0
            var ext = 0
            if (bb.remaining() >= REQ_HEADER_BYTES) {
                bb.get(); bb.get() // capScreenMode, touchMode
                orientation = bb.get().toInt()
                displayId = bb.get().toInt()
                bb.get() // videoType
                ext = bb.get().toInt()
            }
            return CaptureConfig(w, h, fps, enc, bitRate, orientation, displayId, ext)
        }
    }
}

/**
 * What a mirror channel needs from an ADB stream -- just enough to be
 * implemented by a fake in a pure-JVM test, instead of requiring a real
 * [AdbTransport] (and the USB accessory under it). [AdbTransport.Stream] is
 * the real, production implementation; `FakeStream` in the test sources is
 * the headless one (see MirrorChannelsTest.kt).
 */
interface MirrorStream {
    val localId: Int
    val closed: Boolean
    fun write(data: ByteArray)
    /** How long the oldest queued write has waited; 0 when nothing is queued. */
    fun backlogAgeMs(): Long
    fun clearBacklog()
}

/** A write waiting in a transport queue, stamped so [MirrorStream.backlogAgeMs] can tell how stale the link is. */
class Queued(val bytes: ByteArray, val video: Boolean = true) {
    private val at = System.nanoTime()
    fun ageMs() = (System.nanoTime() - at) / NANOS_PER_MS
}

/** Callbacks from the mirror channels into [CarSession]. */
interface MirrorHost {
    fun onCaptureConfig(config: CaptureConfig)
    fun onStartVideo(): Boolean
    fun onTouch(action: Int, x: Int, y: Int)
    fun onKey(key: Int)
    fun onDataStreamOpen(stream: MirrorStream)
    fun onDataStreamClosed(stream: MirrorStream)
    fun onFrameRequested(stream: MirrorStream)
}

private fun req(type: Int, body: ByteArray?): ByteArray {
    val len = body?.size ?: 0
    return ByteBuffer.allocate(REQ_HEADER_BYTES + len).order(ByteOrder.LITTLE_ENDIAN)
        .putShort(type.toShort()).putShort(len.toShort()).putInt(0)
        .apply { if (body != null) put(body) }.array()
}

/** Splits a byte stream into 8-byte-head (`short type, short len, int token`) messages. */
private class ReqFramer {
    private var buf = ByteArray(0)
    fun feed(data: ByteArray, onMessage: (type: Int, body: ByteArray) -> Unit) {
        buf += data
        while (buf.size >= REQ_HEADER_BYTES) {
            val bb = ByteBuffer.wrap(buf, 0, REQ_HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN)
            val type = bb.getShort(0).toInt() and U16_MASK
            val len = bb.getShort(2).toInt() and U16_MASK
            if (buf.size < REQ_HEADER_BYTES + len) return
            val body = buf.copyOfRange(REQ_HEADER_BYTES, REQ_HEADER_BYTES + len)
            buf = buf.copyOfRange(REQ_HEADER_BYTES + len, buf.size)
            onMessage(type, body)
        }
    }
}

/** Mirror control channel, tcp:10921. */
class MirrorControlChannel(
    private val logger: DiagnosticLogger,
    private val host: MirrorHost,
    private val context: android.content.Context? = null,
) : AdbTransport.StreamHandler {

    private val framers = HashMap<Int, ReqFramer>()

    override fun onOpen(stream: MirrorStream) {
        framers[stream.localId] = ReqFramer()
    }

    override fun onClose(stream: MirrorStream) {
        framers.remove(stream.localId)
    }

    override fun onData(stream: MirrorStream, data: ByteArray) {
        val framer = framers.getOrPut(stream.localId) { ReqFramer() }
        framer.feed(data) { type, body -> handle(stream, type, body) }
    }

    private fun handle(stream: MirrorStream, type: Int, body: ByteArray) {
        // Protocol sniffer (Settings > Debug > "Verbose protocol logging"):
        // normally heartbeat/screen-event are too frequent to log, but when
        // the sniffer is on, log every message with a hex preview.
        val sniffing = context != null && dev.caraalink.settings.AppSettings.verboseLogging(context)
        if (type != REQ_SCREEN_EVENT && type != REQ_HEARTBEAT) {
            val preview = if (sniffing) {
                " " + dev.caraalink.diagnostics.ProtocolSniffer.hexPreview(body)
            } else {
                ""
            }
            logger.log("MIRROR ctrl 0x%04X len=%d".format(type, body.size) + preview)
        } else if (sniffing) {
            logger.log(
                "MIRROR ctrl 0x%04X len=%d [sniff] ".format(type, body.size) +
                    dev.caraalink.diagnostics.ProtocolSniffer.hexPreview(body),
            )
        }
        when (type) {
            REQ_GET_VERSION -> {
                val versionBody = ByteBuffer.allocate(REQ_HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN)
                    .putInt(PROTOCOL_VERSION).putInt(1).array()
                stream.write(req(RLY_GET_VERSION, versionBody))
            }
            REQ_HEARTBEAT -> stream.write(req(RLY_HEARTBEAT, null))
            REQ_CONFIG_CAPTURE -> {
                val cfg = CaptureConfig.parse(body)
                logger.log("CONFIG_CAPTURE $cfg")
                host.onCaptureConfig(cfg)
                val rly = ByteBuffer.allocate(
                    REQ_HEADER_BYTES + if (cfg.supportExtendProtocol != 0) 1 else 0,
                )
                    .order(ByteOrder.LITTLE_ENDIAN)
                    .putInt(H264)
                    .putShort(cfg.encodeWidth.toShort()).putShort(cfg.encodeHeight.toShort())
                if (cfg.supportExtendProtocol != 0) rly.put(cfg.supportExtendProtocol.toByte())
                stream.write(req(RLY_CONFIG_CAPTURE, rly.array()))
            }
            REQ_DATA_START -> stream.write(req(if (host.onStartVideo()) RLY_DATA_START else RLY_INIT_FAILED, null))
            REQ_SCREEN_EVENT -> {
                if (body.size < SCREEN_EVENT_MIN_BYTES) return
                val bb = ByteBuffer.wrap(body).order(ByteOrder.LITTLE_ENDIAN)
                val evType = bb.short.toInt()
                val x = bb.short.toInt()
                val y = bb.short.toInt()
                bb.short // slot
                val key = bb.short.toInt() and U16_MASK
                // Catat event tombol (evType=4) selalu, bukan hanya saat verbose logging,
                // agar kita bisa lihat apakah head unit mengirim tombol steering-wheel
                // dan kode mentahnya.
                // Event sentuhan (1-3) sengaja tidak dicatat di mode normal terlalu sering.
                if (evType == EV_KEY) logger.log("MIRROR screen-event key=$key evType=$EV_KEY")
                when (evType) {
                    1 -> host.onTouch(MotionEvent.ACTION_UP, x, y)
                    2 -> host.onTouch(MotionEvent.ACTION_DOWN, x, y)
                    EV_TOUCH_MOVE -> host.onTouch(MotionEvent.ACTION_MOVE, x, y)
                    EV_KEY -> host.onKey(key)
                }
            }
            else -> stream.write(req(RLY_UN_SUPPORT, null))
        }
    }

    companion object {
        const val REQ_CONFIG_CAPTURE = 0x10
        const val REQ_SCREEN_EVENT = 0x20
        const val REQ_GET_VERSION = 0x30
        const val REQ_HEARTBEAT = 0x40
        const val REQ_DATA_START = 0x70
        const val RLY_UN_SUPPORT = 0x7F02
        const val RLY_INIT_FAILED = 0x7F05
        const val H264 = 2
        const val KEY_HOME = 1042
        const val KEY_BACK = 1044

        private const val RLY_CONFIG_CAPTURE = 0x11
        private const val RLY_GET_VERSION = 0x31
        private const val RLY_HEARTBEAT = 0x41
        private const val RLY_DATA_START = 0x71
        private const val PROTOCOL_VERSION = 5002
        private const val SCREEN_EVENT_MIN_BYTES = 10
        private const val EV_TOUCH_MOVE = 3
        private const val EV_KEY = 4
    }
}

/** Mirror data channel, tcp:10920: the car pulls (0x72) or we push H.264 frames. */
class MirrorDataChannel(
    private val logger: DiagnosticLogger,
    private val host: MirrorHost,
) : AdbTransport.StreamHandler {

    private val framers = HashMap<Int, ReqFramer>()

    override fun onOpen(stream: MirrorStream) {
        framers[stream.localId] = ReqFramer()
        logger.log("MIRROR data stream open (local ${stream.localId})")
        host.onDataStreamOpen(stream)
    }

    override fun onClose(stream: MirrorStream) {
        framers.remove(stream.localId)
        host.onDataStreamClosed(stream)
    }

    override fun onData(stream: MirrorStream, data: ByteArray) {
        framers.getOrPut(stream.localId) { ReqFramer() }.feed(data) { type, _ ->
            if (type == REQ_DATA_NEXT) {
                host.onFrameRequested(stream)
            } else {
                stream.write(req(MirrorControlChannel.RLY_UN_SUPPORT, null))
            }
        }
    }

    companion object {
        const val REQ_DATA_NEXT = 0x72

        private const val LEN_PREFIX_BYTES = 4

        /** One frame on the wire: int32 LE length + Annex-B bytes (non-movie mode). */
        fun frame(data: ByteArray): ByteArray =
            ByteBuffer.allocate(LEN_PREFIX_BYTES + data.size).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(data.size).put(data).array()

        val NO_FRAME = ByteArray(LEN_PREFIX_BYTES)
    }
}
