package dev.caraalink.settings

/**
 * Video / DPI tuning constants shared between [AppSettings] (prefs reads),
 * [dev.caraalink.video.CarDisplay] (virtual display DPI), and
 * [dev.caraalink.diagnostics.DeveloperToolsActivity] (preview DPI).
 *
 * Formula: dpi = clamp(min(width, height) / BASE_WIDTH * REFERENCE_DPI, MIN, MAX)
 * This replicates the exact formula CarDisplay already used; keeping the
 * literals in one place means a future retune touches one file, not three.
 */
object VideoConstants {
    /** Reference width the DPI formula was tuned against (720p). */
    const val BASE_WIDTH = 720f

    /** Reference DPI the formula produces at BASE_WIDTH (XL7's ~213 dpi panel). */
    const val REFERENCE_DPI = 213

    /** Clamped DPI floor. */
    const val DPI_MIN = 120

    /** Clamped DPI ceiling. */
    const val DPI_MAX = 320

    /** Default frame rate (fps) when nothing is persisted. */
    const val DEFAULT_FRAME_RATE = 30

    /** Default video bitrate (kbps) when nothing is persisted. */
    const val DEFAULT_BITRATE_KBPS = 6000

    /** Default manual DPI when auto-DPI is off. */
    const val DEFAULT_MANUAL_DPI = 160

    /** Default audio sample rate (Hz) when nothing is persisted. */
    const val DEFAULT_AUDIO_SAMPLE_RATE_HZ = 48000
}
