package dev.caraalink.aa

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.MediaRecorder
import dev.caraalink.diagnostics.DiagnosticLogger
import dev.caraalink.settings.AppSettings
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

private const val GAIN_BYTE_MASK = 0xFF
private const val GAIN_HIGH_BYTE_SHIFT = 8
private const val GAIN_UNITY = 1.0f
private const val GAIN_MIN_SHORT = -32768
private const val GAIN_MAX_SHORT = 32767

/**
 * Multiplies little-endian 16-bit PCM samples in [buf] by [gain] in place and
 * clamps each sample to the signed 16-bit range. Only the first [length] bytes
 * are processed; a trailing odd byte is left untouched. Unity gain is a no-op.
 */
internal fun applyMicGain(buf: ByteArray, length: Int, gain: Float) {
    if (gain == GAIN_UNITY) return
    for (i in 0 until length - 1 step 2) {
        val sample = (buf[i + 1].toInt() shl GAIN_HIGH_BYTE_SHIFT) or (buf[i].toInt() and GAIN_BYTE_MASK)
        val gained = (sample.toFloat() * gain).toInt().coerceIn(GAIN_MIN_SHORT, GAIN_MAX_SHORT)
        buf[i] = (gained and GAIN_BYTE_MASK).toByte()
        buf[i + 1] = (gained shr GAIN_HIGH_BYTE_SHIFT).toByte()
    }
}

/**
 * Captures the phone's mic and streams it to [onChunk] as raw PCM, in the
 * 16kHz/16-bit/mono format advertised in [AaServiceDiscovery]'s mic service.
 * Matches the chunking cadence of openauto's
 * `MediaSourceService::onMediaSourceDataReady` loop (read -> send -> read).
 *
 * Routing follows Settings > Android Auto > "Mic / speaker": with
 * `BT_PREFERRED` or `PHONE_DIRECT` (default), [AudioSource.VOICE_RECOGNITION] follows
 * whatever `AudioManager` currently treats as the active communication
 * device, which is the connected BT headset/car kit's SCO mic when one is
 * present (same as any other app's call audio) and the on-device mic
 * otherwise. `DEVICE_ONLY` explicitly turns Bluetooth SCO off first so a
 * paired BT device can't be picked even if connected.
 *
 * Microphone gain is configurable via Settings > Connection > Microphone gain
 * (default 1.0x, range 0.1x–5.0x).
 */
class AaMicCapture(
    private val context: Context,
    private val onChunk: (ByteArray) -> Unit,
    private val micGain: Float = AppSettings.aaMicGain(context),
) {

    companion object {
        private const val SAMPLE_RATE = 16_000
        private const val CHUNKS_PER_SECOND = 50
        private const val BYTES_PER_SAMPLE = 2
        private const val MIN_BUFFER_CHUNKS = 4
        private const val BYTE_MASK = 0xFF
        private const val HIGH_BYTE_SHIFT = 8
        // 20ms per chunk at 16kHz/16-bit/mono.
        private const val CHUNK_BYTES = (SAMPLE_RATE / CHUNKS_PER_SECOND) * BYTES_PER_SAMPLE
    }

    private val logger = DiagnosticLogger(context, "aa-mic")
    private val running = AtomicBoolean(false)
    private var thread: Thread? = null
    private var record: AudioRecord? = null

    @SuppressLint("MissingPermission") // caller (start) is responsible for RECORD_AUDIO having been granted
    private fun createRecorder(): AudioRecord? {
        val minBuf = AudioRecord.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        return if (minBuf <= 0) {
            logger.log("getMinBufferSize failed: $minBuf")
            running.set(false)
            null
        } else {
            val rec = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                minBuf.coerceAtLeast(CHUNK_BYTES * MIN_BUFFER_CHUNKS),
            )
            if (rec.state != AudioRecord.STATE_INITIALIZED) {
                logger.log("AudioRecord init failed")
                rec.release()
                running.set(false)
                null
            } else {
                rec
            }
        }
    }

    @SuppressLint("MissingPermission") // caller is responsible for RECORD_AUDIO having been granted
    fun start() {
        if (!running.compareAndSet(false, true)) return
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (AppSettings.aaAudioRoute(context) == AppSettings.AaAudioRoute.DEVICE_ONLY) {
            runCatching { audioManager?.stopBluetoothSco() }
            runCatching { audioManager?.isBluetoothScoOn = false }
        }
        val rec = createRecorder() ?: return
        record = rec
        rec.startRecording()
        logger.log("mic capture started, gain=${micGain}x")
        thread = Thread({
            val buf = ByteArray(CHUNK_BYTES)
            var chunks = 0
            var peak = 0
            while (running.get()) {
                val n = rec.read(buf, 0, buf.size)
                if (n <= 0) continue
                // Apply microphone gain to PCM samples (little-endian 16-bit mono)
                applyMicGain(buf, n, micGain)
                for (i in 0 until n - 1 step 2) {
                    val high = buf[i + 1].toInt() shl HIGH_BYTE_SHIFT
                    peak = maxOf(peak, abs(high or (buf[i].toInt() and BYTE_MASK)))
                }
                // Once a second: a peak of 0 is Android handing us silence.
                if (++chunks % CHUNKS_PER_SECOND == 0) {
                    // stop() may release the recorder meanwhile.
                    runCatching {
                        logger.log(
                            "peak=$peak silenced=${rec.activeRecordingConfiguration?.isClientSilenced} " +
                                "device=${rec.routedDevice?.type}",
                        )
                    }
                    peak = 0
                }
                onChunk(if (n == buf.size) buf.copyOf() else buf.copyOf(n))
            }
        }, "AaMicCapture").apply { isDaemon = true; start() }
    }

    fun stop() {
        if (!running.compareAndSet(true, false)) return
        thread?.interrupt()
        thread = null
        runCatching { record?.stop() }
        runCatching { record?.release() }
        record = null
    }
}
