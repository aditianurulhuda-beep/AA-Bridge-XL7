package dev.caraalink.link

import dev.caraalink.diagnostics.DiagnosticLogger
import dev.caraalink.diagnostics.PerfStats
import java.nio.ByteBuffer
import java.util.ArrayDeque

/**
 * The encoded-frame pipeline between [CarVideoEncoder] and the car's data
 * stream: codec-config-first framing, pull-mode queueing with a
 * starvation check, push-mode backlog/bitrate handling. Extracted from
 * CarSession; all queue state sits behind [frameLock] exactly as before.
 * The encoder and the car's redraw are reached through [callbacks] so the
 * pump stays unit-testable without a codec.
 */
@Suppress("TooManyFunctions")
class MirrorFramePump(
    private val logger: DiagnosticLogger,
    private val callbacks: Callbacks,
) {
    /** Everything the pump needs from the encoder/session owner. */
    class Callbacks(
        val scheduleDelayed: (Runnable, Long) -> Unit,
        val requestKeyFrame: () -> Unit,
        val setBitRate: (Int) -> Unit,
        val currentBitRate: () -> Int,
        val isPullMode: () -> Boolean,
        val redraw: () -> Unit,
    )

    private val frameLock = Any()
    @Volatile private var dataStream: MirrorStream? = null
    private var codecConfig: ByteArray? = null
    private var configSent = false
    private val pullQueue = ArrayDeque<ByteArray>()
    private var framesSent = 0L
    private var framesEncoded = 0L
    private var frameRequests = 0L
    private var pendingRequests = 0
    private var waitingForKey = true

    /** Counters snapshot for the watchdog's 5s stats line. */
    data class Stats(
        val requests: Long,
        val sent: Long,
        val encoded: Long,
        val queued: Int,
        val pending: Int,
    )

    fun stats(): Stats = Stats(frameRequests, framesSent, framesEncoded, pullQueue.size, pendingRequests)

    fun onDataStreamOpen(stream: MirrorStream) {
        synchronized(frameLock) {
            dataStream = stream
            configSent = false
            waitingForKey = true
            pendingRequests = 0
            pullQueue.clear()
        }
        logger.log("data stream open; encoded so far=$framesEncoded, requesting keyframe")
    }

    fun onDataStreamClosed(stream: MirrorStream) {
        synchronized(frameLock) { if (dataStream === stream) dataStream = null }
        logger.log("data stream closed; requests=$frameRequests sent=$framesSent encoded=$framesEncoded")
    }

    fun onFrameRequested(stream: MirrorStream) {
        frameRequests++
        if (frameRequests <= LOG_FIRST_REQUESTS || frameRequests % LOG_REQUEST_EVERY == 0L) {
            logger.log("frame request #$frameRequests (queued=${pullQueue.size})")
        }
        synchronized(frameLock) {
            // CarbitLink waits up to 200 ms for the encoder instead of answering "none",
            // so hold the request and answer when the next frame lands.
            val next = pullQueue.poll()
            if (next == null) {
                pendingRequests++
                scheduleStarvationCheck(stream)
                return
            }
            sendFrameLocked(stream, next)
        }
    }

    /** A new encoder configuration invalidates the cached codec config and queued frames. */
    fun resetForNewConfig() {
        synchronized(frameLock) {
            codecConfig = null
            configSent = false
            pullQueue.clear()
        }
    }

    fun clear() {
        synchronized(frameLock) { dataStream = null; pullQueue.clear() }
    }

    /**
     * If the encoder stalls, answer with an empty frame as CarbitLink does; replaying an old one
     * jumps the picture back.
     */
    private fun scheduleStarvationCheck(stream: MirrorStream) {
        val sentBefore = framesSent
        callbacks.scheduleDelayed({
            synchronized(frameLock) {
                // Anything sent since this request means the encoder is alive and the request will be answered.
                if (framesSent == sentBefore && pendingRequests > 0 && dataStream === stream) {
                    pendingRequests--
                    stream.write(MirrorDataChannel.NO_FRAME)
                    // A still screen gives the encoder nothing, so a waiting car never got a keyframe.
                    callbacks.redraw()
                }
            }
        }, ENCODER_STALL_MS)
    }

    /** Caller holds [frameLock]. Codec config always precedes the first frame. */
    private fun sendFrameLocked(stream: MirrorStream, frame: ByteArray) {
        val cfg = codecConfig
        if (!configSent && cfg != null) {
            stream.write(MirrorDataChannel.frame(cfg) + MirrorDataChannel.frame(frame))
            configSent = true
        } else {
            stream.write(MirrorDataChannel.frame(frame))
        }
        framesSent++
        if (framesSent <= LOG_FIRST_REQUESTS || framesSent % LOG_SENT_EVERY == 0L) {
            logger.log("frame sent #$framesSent (${frame.size} bytes)")
        }
    }

    /** Copies the encoder output range out: MediaCodec reuses the backing buffer. */
    private fun copyRange(buf: ByteBuffer, offset: Int, size: Int): ByteArray =
        ByteArray(size).also { b ->
            buf.duplicate().apply { position(offset); limit(offset + size) }.get(b)
        }

    fun onEncodedFrame(buf: ByteBuffer, offset: Int, size: Int, isConfig: Boolean, isKey: Boolean) {
        framesEncoded++
        if (!isConfig) PerfStats.recordMirrorFrame(size)
        if (framesEncoded <= LOG_FIRST_ENCODED) {
            logger.log("encoder output #$framesEncoded config=$isConfig key=$isKey $size bytes")
        }
        synchronized(frameLock) {
            handleEncodedFrameLocked(buf, offset, size, isConfig, isKey)
        }
    }

    /** Caller holds [frameLock]. */
    private fun handleEncodedFrameLocked(buf: ByteBuffer, offset: Int, size: Int, isConfig: Boolean, isKey: Boolean) {
        when {
            isConfig -> {
                codecConfig = copyRange(buf, offset, size)
                configSent = false
            }
            dataStream == null -> Unit
            waitingForKey && !isKey -> {
                // The car's decoder needs to start on a keyframe, and to restart on one after a dropped frame.
                PerfStats.mirrorFramesDropped++
                callbacks.requestKeyFrame()
            }
            else -> {
                if (waitingForKey) waitingForKey = false
                dataStream?.let { stream ->
                    if (callbacks.isPullMode()) {
                        handlePullFrameLocked(stream, buf, offset, size, isKey)
                    } else {
                        handlePushFrameLocked(stream, buf, offset, size, isKey)
                    }
                }
            }
        }
    }

    /** Caller holds [frameLock]. */
    private fun handlePullFrameLocked(stream: MirrorStream, buf: ByteBuffer, offset: Int, size: Int, isKey: Boolean) {
        when {
            pendingRequests > 0 -> {
                pendingRequests--
                sendFrameLocked(stream, copyRange(buf, offset, size))
            }
            pullQueue.size >= MAX_PULL_QUEUE && !isKey -> {
                // Every later P-frame references this dropped one, so hold them all until a keyframe.
                waitingForKey = true
                callbacks.requestKeyFrame()
            }
            else -> {
                if (pullQueue.size >= MAX_PULL_QUEUE) {
                    PerfStats.mirrorFramesDropped += pullQueue.size
                    pullQueue.clear()
                }
                pullQueue.add(copyRange(buf, offset, size))
            }
        }
    }

    /** Caller holds [frameLock]. */
    private fun handlePushFrameLocked(stream: MirrorStream, buf: ByteBuffer, offset: Int, size: Int, isKey: Boolean) {
        val age = stream.backlogAgeMs()
        when {
            age > MAX_PUSH_LAG_MS && !isKey -> {
                waitingForKey = true
                callbacks.requestKeyFrame()
            }
            else -> {
                if (age > MAX_PUSH_LAG_MS) stream.clearBacklog()
                // Adaptive bitrate: ease off when the link is congested, restore when clear.
                if (age > MAX_PUSH_LAG_MS / 2) {
                    callbacks.setBitRate((callbacks.currentBitRate() * BITRATE_REDUCE_FACTOR).toInt())
                } else if (callbacks.currentBitRate() > 0) {
                    callbacks.setBitRate(callbacks.currentBitRate())
                }
                sendFrameLocked(stream, copyRange(buf, offset, size))
            }
        }
    }

    private companion object {
        private const val MAX_PULL_QUEUE = 2
        private const val ENCODER_STALL_MS = 200L
        /** A frame queued longer than this means the car fell behind: skip ahead to a fresh keyframe. */
        private const val MAX_PUSH_LAG_MS = 150L
        private const val LOG_FIRST_REQUESTS = 3L
        private const val LOG_FIRST_ENCODED = 2L
        private const val LOG_REQUEST_EVERY = 100L
        private const val LOG_SENT_EVERY = 300L
        private const val BITRATE_REDUCE_FACTOR = 0.7
    }
}
