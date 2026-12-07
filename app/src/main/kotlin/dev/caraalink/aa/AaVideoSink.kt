package dev.caraalink.aa

/**
 * Holds the video sink callback plus the cached SPS/PPS codec config and last
 * IDR keyframe so a freshly-attached decoder (e.g. on AaPreviewActivity reopen)
 * can be replayed without waiting for the phone to resend them. Extracted from
 * [AaSessionProbe] to keep the probe orchestrator focused on protocol I/O.
 */
class AaVideoSink {
    @Volatile
    var videoSink: ((timestampUs: Long, nal: ByteArray) -> Unit)? = null

    @Volatile
    var cachedCodecConfig: ByteArray? = null

    @Volatile
    var cachedKeyframe: ByteArray? = null

    /** Like setting [videoSink] directly, but also replays cached SPS/PPS + last keyframe if we have them. */
    fun attachSink(sink: (timestampUs: Long, nal: ByteArray) -> Unit) {
        videoSink = sink
        cachedCodecConfig?.let { sink(0L, it) }
        cachedKeyframe?.let { sink(0L, it) }
    }
}
