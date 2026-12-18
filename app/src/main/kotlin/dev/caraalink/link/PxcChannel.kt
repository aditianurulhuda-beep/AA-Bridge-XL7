package dev.caraalink.link

import android.os.Build
import dev.caraalink.diagnostics.DiagnosticLogger
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * PXC control protocol on tcp:10922 (claude/roadmap.md "PXC + mirror
 * protocol"): 16-byte LE head `cmd, totalLen, cmd^totalLen, extra` + body.
 * The first head on a stream opens a channel and is echoed with cmd+1; later
 * requests get reply cmd+1 (except the no-reply set). Only CLIENT_INFO gets a
 * real body; everything else is acknowledged empty and logged so the next
 * live test shows what the head unit expects.
 */
class PxcChannel(
    private val logger: DiagnosticLogger,
    private val onClientInfo: (JSONObject) -> Unit,
    /** Body for the reply to a car request, or null for an empty ack. */
    private val replyBody: (cmd: Int) -> ByteArray? = { null },
) : AdbTransport.StreamHandler {

    private val buffers = HashMap<Int, ByteArray>()
    private val channelOf = HashMap<Int, Int>()

    override fun onOpen(stream: MirrorStream) {
        buffers[stream.localId] = ByteArray(0)
    }

    override fun onClose(stream: MirrorStream) {
        buffers.remove(stream.localId)
        if (channelOf.remove(stream.localId) == P2C_CHANNEL) stopHeartbeat(stream)
    }

    private var heartbeat: Thread? = null

    /**
     * Channel 0x20000 is phone-to-car (CarbitLink's PXCForCar-P2C): the phone
     * sends requests there, including the 0x70000000 keep-alive the car also
     * sends us. Without it the car drops the session ~5 s in.
     */
    private fun startHeartbeat(stream: MirrorStream) {
        heartbeat?.interrupt()
        heartbeat = Thread({
            try {
                while (!stream.closed) {
                    stream.write(head(HEARTBEAT, ByteArray(0), 0))
                    Thread.sleep(HEARTBEAT_INTERVAL_MS)
                }
            } catch (_: InterruptedException) {
            }
        }, "PxcHeartbeat").also { it.isDaemon = true; it.start() }
    }

    private fun stopHeartbeat(@Suppress("UNUSED_PARAMETER") stream: MirrorStream) {
        heartbeat?.interrupt()
        heartbeat = null
    }

    override fun onData(stream: MirrorStream, data: ByteArray) {
        var buf = (buffers[stream.localId] ?: ByteArray(0)) + data
        while (buf.size >= HEAD_BYTES) {
            val bb = ByteBuffer.wrap(buf, 0, HEAD_BYTES).order(ByteOrder.LITTLE_ENDIAN)
            val cmd = bb.getInt(OFF_CMD)
            val total = bb.getInt(OFF_TOTAL)
            if (cmd xor total != bb.getInt(OFF_CHECK) || total < HEAD_BYTES || buf.size < total) {
                if (cmd xor total != bb.getInt(OFF_CHECK) || total < HEAD_BYTES) {
                    logger.log("PXC bad head on ${stream.localId}, dropping ${buf.size} bytes")
                    buf = ByteArray(0)
                }
                break
            }
            val body = buf.copyOfRange(HEAD_BYTES, total)
            buf = buf.copyOfRange(total, buf.size)
            handle(stream, cmd, bb.getInt(OFF_EXTRA), body)
        }
        buffers[stream.localId] = buf
    }

    private fun handle(stream: MirrorStream, cmd: Int, extra: Int, body: ByteArray) {
        if (channelOf[stream.localId] == null) {
            channelOf[stream.localId] = cmd
            logger.log("PXC channel open 0x${hex(cmd)} on stream ${stream.localId}")
            stream.write(head(cmd + 1, ByteArray(0), extra))
            if (cmd == P2C_CHANNEL) {
                startHeartbeat(stream)
            }
            return
        }
        if (channelOf[stream.localId] == P2C_CHANNEL) {
            // Replies to our requests; never answer these.
            if (cmd != HEARTBEAT + 1) logger.log("PXC P2C reply 0x${hex(cmd)} len=${body.size}" + preview(body))
            return
        }
        if (cmd != HEARTBEAT && cmd != CMD_P2C_EXTRA_A && cmd != CMD_P2C_EXTRA_B) {
            logger.log("PXC C2P 0x${hex(cmd)} len=${body.size}" + preview(body))
        }
        when {
            cmd == CLIENT_INFO -> {
                runCatching { onClientInfo(JSONObject(String(body, Charsets.UTF_8))) }
                    .onFailure { logger.log("PXC CLIENT_INFO parse failed: $it") }
                stream.write(head(cmd + 1, clientInfoReply(), 0))
            }
            needsReply(cmd) -> stream.write(head(cmd + 1, replyBody(cmd) ?: ByteArray(0), 0))
        }
    }

    /** Key names from CarbitLink's CLIENT_INFO reply builder; RSA fields omitted. */
    private fun clientInfoReply(): ByteArray = JSONObject()
        .put("pxcVersion", "1.0.2")
        .put("phoneUUID", "caraalink-" + Build.MODEL.replace(' ', '_'))
        .put("phoneBrand", Build.BRAND)
        .put("phoneModel", Build.MODEL)
        .put("phoneOsVersion", Build.VERSION.SDK_INT.toString())
        .put("phoneOs", "android")
        .put("token", 0)
        .put("supportH264IFrame", true)
        .toString().toByteArray(Charsets.UTF_8)

    private fun preview(body: ByteArray): String {
        if (body.isEmpty()) return ""
        val text = String(body, Charsets.UTF_8)
        return if (isPlainPreviewText(text)) {
            " " + text.replace(Regex("\\s+"), " ").take(LOG_PREVIEW_CHARS)
        } else {
            " hex=" + body.take(HEX_PREVIEW_BYTES).joinToString("") { "%02X".format(it) }
        }
    }

    private fun hex(v: Int) = "%08X".format(v)

    companion object {
        const val CLIENT_INFO = 0x10010
        const val P2C_CHANNEL = 0x20000
        const val HEARTBEAT = 0x70000000

        private const val CMD_P2C_EXTRA_A = 0x10750
        private const val CMD_P2C_EXTRA_B = 0x10430
        private const val CMD_40010 = 0x40010
        private const val CMD_30030 = 0x30030
        private const val CMD_30020 = 0x30020
        private const val CMD_30040 = 0x30040
        private const val CMD_102B0 = 0x102B0
        private const val CMD_PREFIX_60000000 = 0x60000000
        private const val CMD_PREFIX_MASK = 0xFF000000.toInt()
        private const val HEAD_BYTES = 16
        private const val OFF_CMD = 0
        private const val OFF_TOTAL = 4
        private const val OFF_CHECK = 8
        private const val OFF_EXTRA = 12
        private const val HEARTBEAT_INTERVAL_MS = 1000L
        private const val LOG_PREVIEW_CHARS = 300
        private const val HEX_PREVIEW_BYTES = 48
        private const val PRINTABLE_FIRST = 32
        private const val PRINTABLE_LAST = 126

        /** 16-byte little-endian head `cmd, totalLen, cmd^totalLen, extra` + body. */
        internal fun head(cmd: Int, body: ByteArray, extra: Int): ByteArray {
            val total = HEAD_BYTES + body.size
            return ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(cmd).putInt(total).putInt(cmd xor total).putInt(extra).put(body).array()
        }

        internal fun needsReply(cmd: Int) = !(cmd == CMD_40010 || cmd == CMD_30030 || cmd == CMD_30020 ||
            cmd == CMD_30040 || cmd == CMD_102B0 || (cmd and CMD_PREFIX_MASK) == CMD_PREFIX_60000000)

        /** True when [text] is blank-ish ASCII the log preview can show as-is instead of hex. */
        internal fun isPlainPreviewText(text: String): Boolean =
            text.all { it == '\n' || it == '\r' || it == '\t' || it.code in PRINTABLE_FIRST..PRINTABLE_LAST }
    }
}
