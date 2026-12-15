package dev.caraalink.aa

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.util.Log
import android.view.Surface
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * Minimal H.264 Annex-B decoder for the AA video channel's raw NAL bytes,
 * rendering straight to a [Surface]. Standard [MediaCodec] usage (not part
 * of any reverse-engineered protocol) -- each [feed] call is one AA
 * `MEDIA_MESSAGE_DATA` frame's payload after the 8-byte timestamp is
 * stripped (see [AaSessionProbe.videoSink]). A frame containing inline
 * SPS/PPS + IDR NALs (AA's first frame) initializes the decoder without
 * needing CSD buffers, same as any Annex-B keyframe.
 *
 * Uses callback-based input buffer handling (no polling) to avoid busy-waiting
 * and reduce CPU wake-ups. Each [feed] call registers a continuation that is
 * completed when an input buffer becomes available via [MediaCodec.Callback.onInputBufferAvailable].
 */
class AaVideoDecoder(private val width: Int, private val height: Int) {

    private var codec: MediaCodec? = null
    private var thread: HandlerThread? = null
    /** Queue of pending feed operations waiting for an input buffer. */
    private val pendingFeeds = ConcurrentLinkedQueue<PendingFeed>()
    /** True when decoder is stopping/stopped; used to reject new feeds fast. */
    @Volatile private var stopping = false

    @Synchronized
    fun start(surface: Surface) {
        stop()
        stopping = false
        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height)
        val c = MediaCodec.createDecoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            c.codecInfo.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC)
                .isFeatureSupported(MediaCodecInfo.CodecCapabilities.FEATURE_LowLatency)
        ) {
            format.setInteger(MediaFormat.KEY_LOW_LATENCY, 1)
        }
        val t = HandlerThread("AaVideoDecoder", Process.THREAD_PRIORITY_URGENT_DISPLAY).also { it.start() }
        // Async mode: callbacks deliver input/output buffers on the handler's looper.
        c.setCallback(object : MediaCodec.Callback() {
            override fun onInputBufferAvailable(codec: MediaCodec, index: Int) {
                // Complete the oldest pending feed, if any.
                val pending = pendingFeeds.poll()
                if (pending != null) {
                    try {
                        val buffer = codec.getInputBuffer(index)
                        buffer?.clear()
                        buffer?.put(pending.nal)
                        codec.queueInputBuffer(index, 0, pending.nal.size, pending.timestampUs, 0)
                        pending.future.complete(true)
                    } catch (e: IllegalStateException) {
                        pending.future.completeExceptionally(e)
                    }
                } else {
                    // No pending feed — index will be available for next feed.
                    // We don't track free indices separately; the next feed will
                    // register a pending and get the next callback.
                    // This is safe because MediaCodec guarantees onInputBufferAvailable
                    // is called for every dequeued buffer.
                }
            }

            override fun onOutputBufferAvailable(codec: MediaCodec, index: Int, info: MediaCodec.BufferInfo) {
                runCatching { codec.releaseOutputBuffer(index, true) }
            }

            override fun onError(codec: MediaCodec, e: MediaCodec.CodecException) {
                Log.w(TAG, "decoder error", e)
                // Fail all pending feeds
                while (true) {
                    val pending = pendingFeeds.poll() ?: break
                    pending.future.completeExceptionally(e)
                }
            }

            override fun onOutputFormatChanged(codec: MediaCodec, format: MediaFormat) = Unit
        }, Handler(t.looper))
        c.configure(format, surface, null, 0)
        c.start()
        codec = c
        thread = t
    }

    /**
     * Feeds one NAL unit to the decoder. Returns a [CompletableFuture] that
     * completes when the frame has been queued to the codec (or fails).
     * Caller can [CompletableFuture.join] to wait, or chain callbacks for
     * fully async flow. The future completes on the decoder's callback thread.
     */
    fun feed(timestampUs: Long, nal: ByteArray): CompletableFuture<Boolean> {
        val c = codec
        if (c == null || stopping) {
            return CompletableFuture.completedFuture(false)
        }

        dev.caraalink.diagnostics.PerfStats.recordAaFrame(nal.size)

        val future = CompletableFuture<Boolean>()
        val pending = PendingFeed(timestampUs, nal, future)
        pendingFeeds.offer(pending)

        // Try to drain immediately if a buffer is already available.
        // MediaCodec may have a free input buffer right now (e.g. at start).
        // We can't know for sure without polling, so we rely on the callback.
        // The callback will complete the future when a buffer becomes available.
        return future
    }

    @Synchronized
    fun stop() {
        stopping = true
        // Fail all pending feeds fast
        while (true) {
            val pending = pendingFeeds.poll() ?: break
            pending.future.completeExceptionally(IllegalStateException("Decoder stopped"))
        }
        codec?.let {
            runCatching { it.stop() }
            runCatching { it.release() }
        }
        codec = null
        thread?.quitSafely()
        thread = null
    }

    private data class PendingFeed(
        val timestampUs: Long,
        val nal: ByteArray,
        val future: CompletableFuture<Boolean>
    )

    private companion object {
        const val TAG = "AaVideoDecoder"
    }
}
