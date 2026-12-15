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
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/**
 * Minimal H.264 Annex-B decoder for the AA video channel's raw NAL bytes,
 * rendering straight to a [Surface]. Standard [MediaCodec] usage (not part
 * of any reverse-engineered protocol) -- each [feed] call is one AA
 * `MEDIA_MESSAGE_DATA` frame's payload after the 8-byte timestamp is
 * stripped (see [AaSessionProbe.videoSink]). A frame containing inline
 * SPS/PPS + IDR NALs (AA's first frame) initializes the decoder without
 * needing CSD buffers, same as any Annex-B keyframe.
 *
 * Input buffers arrive through [MediaCodec.Callback.onInputBufferAvailable]
 * instead of being polled: a [feed] with no buffer free parks a continuation
 * that the callback completes, so an idle decoder costs no wake-ups. The
 * caller still blocks for at most [INPUT_TIMEOUT_MS] and drops the frame on
 * timeout, the same backpressure the old poll loop applied.
 */
class AaVideoDecoder(private val width: Int, private val height: Int) {

    /** Guards [codec], [thread], [stopping], [pendingFeeds] and [freeIndices]. */
    private val lock = Any()
    private var codec: MediaCodec? = null
    private var thread: HandlerThread? = null
    /** Feeds waiting for an input buffer, oldest first. */
    private val pendingFeeds = ArrayDeque<PendingFeed>()
    /** Input buffers handed over by the codec and not used by a feed yet. */
    private val freeIndices = ArrayDeque<Int>()
    /** True once [stop] ran; new feeds are rejected instead of piling up. */
    private var stopping = false

    @Synchronized
    fun start(surface: Surface) {
        stop()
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
        c.setCallback(callback, Handler(t.looper))
        c.configure(format, surface, null, 0)
        c.start()
        synchronized(lock) {
            codec = c
            thread = t
            stopping = false
        }
    }

    /**
     * Feeds one NAL unit to the decoder. Returns true when the frame was
     * handed to the codec, false when it was dropped -- no input buffer
     * within [INPUT_TIMEOUT_MS], decoder stopped, or a codec error. Blocking
     * keeps the queue bounded: the media sink waits here at most
     * [INPUT_TIMEOUT_MS] per frame, like it did with the old poll loop.
     */
    fun feed(timestampUs: Long, nal: ByteArray): Boolean {
        val future = CompletableFuture<Boolean>()
        val waitForCallback = synchronized(lock) {
            val c = codec
            if (c == null || stopping) {
                future.complete(false)
                false
            } else {
                dev.caraalink.diagnostics.PerfStats.recordAaFrame(nal.size)
                // A buffer may already be waiting from an earlier callback.
                // If the codec rejects it, drop the frame like the old poll
                // loop did instead of retrying with the next callback.
                val index = freeIndices.removeFirstOrNull()
                if (index != null) {
                    future.complete(queueInput(c, index, timestampUs, nal))
                    false
                } else {
                    pendingFeeds.addLast(PendingFeed(timestampUs, nal, future))
                    true
                }
            }
        }
        return if (waitForCallback) awaitFrame(future) else future.join()
    }

    /** Waits for the callback to hand this feed a buffer, dropping it on timeout. */
    private fun awaitFrame(future: CompletableFuture<Boolean>): Boolean =
        try {
            future.get(INPUT_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        } catch (_: TimeoutException) {
            // Cancel under the same lock the callback uses, so a feed that is
            // being handed a buffer right now cannot be queued after a newer
            // frame -- the callback sees isDone and skips it instead.
            synchronized(lock) { future.cancel(false) }
            dev.caraalink.diagnostics.PerfStats.aaDecoderMisses++
            false
        } catch (_: InterruptedException) {
            synchronized(lock) { future.cancel(false) }
            Thread.currentThread().interrupt()
            false
        } catch (e: ExecutionException) {
            Log.w(TAG, "feed failed", e.cause)
            false
        }

    @Synchronized
    fun stop() {
        val c: MediaCodec?
        synchronized(lock) {
            stopping = true
            while (true) {
                val pending = pendingFeeds.removeFirstOrNull() ?: break
                // Unblock a waiting feed without logging a codec error.
                pending.future.complete(false)
            }
            freeIndices.clear()
            c = codec
            codec = null
        }
        c?.let {
            runCatching { it.stop() }
            runCatching { it.release() }
        }
        val t = synchronized(lock) { thread.also { thread = null } }
        t?.quitSafely()
    }

    /** Copies [nal] into input buffer [index] and queues it. False if the codec rejected it. */
    private fun queueInput(codec: MediaCodec, index: Int, timestampUs: Long, nal: ByteArray): Boolean =
        try {
            val buffer = codec.getInputBuffer(index)
            if (buffer == null) {
                false
            } else {
                buffer.clear()
                buffer.put(nal)
                codec.queueInputBuffer(index, 0, nal.size, timestampUs, 0)
                true
            }
        } catch (e: IllegalStateException) {
            Log.w(TAG, "queueInputBuffer failed", e)
            false
        }

    private val callback = object : MediaCodec.Callback() {
        override fun onInputBufferAvailable(codec: MediaCodec, index: Int) {
            synchronized(lock) {
                if (stopping) return
                // Hand the buffer to the oldest live feed. A feed whose future
                // already completed (timed out) is skipped so its stale frame
                // is not queued late.
                var pending = pendingFeeds.removeFirstOrNull()
                while (pending != null && pending.future.isDone) {
                    pending = pendingFeeds.removeFirstOrNull()
                }
                if (pending == null) {
                    freeIndices.addLast(index)
                } else {
                    pending.future.complete(queueInput(codec, index, pending.timestampUs, pending.nal))
                }
            }
        }

        override fun onOutputBufferAvailable(codec: MediaCodec, index: Int, info: MediaCodec.BufferInfo) {
            runCatching { codec.releaseOutputBuffer(index, true) }
        }

        override fun onError(codec: MediaCodec, e: MediaCodec.CodecException) {
            Log.w(TAG, "decoder error", e)
            synchronized(lock) {
                // The codec must be released after an error: fail feeds fast
                // instead of letting each one wait out the input timeout.
                stopping = true
                while (true) {
                    val pending = pendingFeeds.removeFirstOrNull() ?: break
                    pending.future.complete(false)
                }
                freeIndices.clear()
            }
        }

        override fun onOutputFormatChanged(codec: MediaCodec, format: MediaFormat) = Unit
    }

    private data class PendingFeed(
        val timestampUs: Long,
        val nal: ByteArray,
        val future: CompletableFuture<Boolean>
    )

    private companion object {
        const val TAG = "AaVideoDecoder"
        /** Longest a [feed] blocks waiting for an input buffer (the old poll timeout). */
        const val INPUT_TIMEOUT_MS = 10L
    }
}
