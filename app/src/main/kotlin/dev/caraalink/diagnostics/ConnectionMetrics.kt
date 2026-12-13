package dev.caraalink.diagnostics

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock

/** How a connection reached the car; the transport dimension of the metrics. */
enum class TransportKind { USB, HOTSPOT, WIFI }

/**
 * Roadmap success metrics, aggregated persistently from the transitions the
 * link service and UI already observe:
 *
 * - **Tap-to-connected** — taps recorded since the app was opened (or the
 *   last success) until STREAMING; a QS-tile/standby success counts the tile
 *   tap that armed it, a notification deep-link counts zero in-app taps.
 * - **Time to STREAMING** per transport, from attempt start to streaming.
 * - **First-attempt success rate** per transport — an internal retry
 *   (tier-2 scan, pre-stream session restart) clears the flag for that run.
 * - **Standby successes** — connections a QS-standby trigger started and
 *   that streamed without any further tap.
 *
 * All entry points are synchronized; pending-attempt state lives in the
 * same preferences file, and every fresh attempt overwrites it, so a stale
 * attempt left by a killed process can never be credited to a later run.
 * Auto-reconnects after a success are not new attempts and are not counted.
 */
object ConnectionMetrics {

    // Internal (not private) so tests pin against these names instead of
    // duplicating the literals and silently passing on a rename.
    internal const val PREFS = "connection_metrics"

    private const val KEY_PENDING_ACTIVE = "pending_active"
    private const val KEY_PENDING_KIND = "pending_kind"
    private const val KEY_PENDING_FIRST = "pending_first"
    private const val KEY_PENDING_STANDBY = "pending_standby"
    private const val KEY_PENDING_START_MS = "pending_start_elapsed_ms"
    internal const val KEY_PENDING_TAPS = "pending_taps"
    private const val KEY_STANDBY_SUCCESSES = "standby_successes"

    /** Aggregates for one [TransportKind]. */
    data class Summary(
        val kind: TransportKind,
        val attempts: Int,
        val successes: Int,
        val firstAttemptSuccesses: Int,
        val totalTimeToStreamingMs: Long,
        val totalTapsToConnected: Int,
        val tapConnects: Int,
    ) {
        /** Mean attempt-start → STREAMING time; 0 until the first success. */
        val avgTimeToStreamingMs: Long
            get() = if (successes > 0) totalTimeToStreamingMs / successes else 0L

        /** First-attempt successes as a percentage of attempts; 0 until the first attempt. */
        val firstAttemptSuccessPercent: Int
            get() = if (attempts > 0) firstAttemptSuccesses * PERCENT / attempts else 0

        /** Mean taps between app open and STREAMING; 0.0 until the first success. */
        val avgTapsToConnected: Double
            get() = if (tapConnects > 0) totalTapsToConnected.toDouble() / tapConnects else 0.0
    }

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /**
     * The app was (re)opened: tap counting for the next connection starts
     * here — unless an attempt is already pending (e.g. a QS standby search
     * under way), whose taps belong to that in-flight journey.
     */
    @Synchronized
    fun recordAppOpened(context: Context) {
        val p = prefs(context)
        if (!p.getBoolean(KEY_PENDING_ACTIVE, false)) {
            p.edit().putInt(KEY_PENDING_TAPS, 0).apply()
            return
        }
        // An attempt still pending after a process kill has no live journey
        // attached; once it is older than any real attempt can run, clear
        // it (and its taps) instead of preserving them forever.
        val startedMs = p.getLong(KEY_PENDING_START_MS, 0L)
        val ageMs = SystemClock.elapsedRealtime() - startedMs
        // Negative age = elapsed clock reset at reboot since the attempt.
        if (ageMs < 0 || ageMs > STALE_ATTEMPT_MS) {
            p.edit()
                .putBoolean(KEY_PENDING_ACTIVE, false)
                .putInt(KEY_PENDING_TAPS, 0)
                .apply()
        }
    }

    /** One user tap that starts (or retries) a connection. */
    @Synchronized
    fun recordConnectTap(context: Context) {
        val p = prefs(context)
        p.edit().putInt(KEY_PENDING_TAPS, p.getInt(KEY_PENDING_TAPS, 0) + 1).apply()
    }

    /** A fresh user/QS/standby-initiated attempt starts now. */
    @Synchronized
    fun recordAttemptStarted(context: Context, kind: TransportKind, viaStandby: Boolean) {
        val p = prefs(context)
        val prefix = prefix(kind)
        p.edit()
            .putInt("${prefix}attempts", p.getInt("${prefix}attempts", 0) + 1)
            .putBoolean(KEY_PENDING_ACTIVE, true)
            .putString(KEY_PENDING_KIND, kind.name)
            .putBoolean(KEY_PENDING_FIRST, true)
            .putBoolean(KEY_PENDING_STANDBY, viaStandby)
            .putLong(KEY_PENDING_START_MS, SystemClock.elapsedRealtime())
            .apply()
    }

    /**
     * The same run retries internally (tier-2 scan, pre-stream session
     * restart): the run no longer counts as a first attempt, but the clock
     * keeps running from the original attempt start — time-to-STREAMING is
     * the whole journey, not the last retry segment. Taps and the standby
     * origin carry over.
     */
    @Synchronized
    fun recordRetryAttempt(context: Context) {
        val p = prefs(context)
        if (!p.getBoolean(KEY_PENDING_ACTIVE, false)) return
        p.edit().putBoolean(KEY_PENDING_FIRST, false).apply()
    }

    /**
     * The pending attempt streamed. Returns attempt-start → now in ms, or -1
     * when no attempt was pending (e.g. a duplicate streaming report).
     */
    @Synchronized
    fun recordStreaming(context: Context): Long {
        val p = prefs(context)
        val kind = if (!p.getBoolean(KEY_PENDING_ACTIVE, false)) {
            null
        } else {
            runCatching {
                TransportKind.valueOf(p.getString(KEY_PENDING_KIND, null).orEmpty())
            }.getOrNull()
        }
        return if (kind == null) {
            NO_PENDING_ATTEMPT_MS
        } else {
            val durationMs = (SystemClock.elapsedRealtime() -
                p.getLong(KEY_PENDING_START_MS, 0L)).coerceAtLeast(0L)
            val prefix = prefix(kind)
            val standby = p.getBoolean(KEY_PENDING_STANDBY, false)
            val editor = p.edit()
                .putInt("${prefix}successes", p.getInt("${prefix}successes", 0) + 1)
                .putLong(
                    "${prefix}total_ms",
                    p.getLong("${prefix}total_ms", 0L) + durationMs,
                )
                .putInt(
                    "${prefix}taps_sum",
                    p.getInt("${prefix}taps_sum", 0) + p.getInt(KEY_PENDING_TAPS, 0),
                )
                .putInt("${prefix}tap_connects", p.getInt("${prefix}tap_connects", 0) + 1)
                .putBoolean(KEY_PENDING_ACTIVE, false)
                .putInt(KEY_PENDING_TAPS, 0)
            if (p.getBoolean(KEY_PENDING_FIRST, false)) {
                editor.putInt(
                    "${prefix}first_successes",
                    p.getInt("${prefix}first_successes", 0) + 1,
                )
            }
            if (standby) {
                editor.putInt(KEY_STANDBY_SUCCESSES, p.getInt(KEY_STANDBY_SUCCESSES, 0) + 1)
            }
            editor.apply()
            durationMs
        }
    }

    /** The pending attempt ended without streaming (timeout, failure, Wi-Fi off). */
    @Synchronized
    fun recordAttemptEnded(context: Context) {
        prefs(context).edit().putBoolean(KEY_PENDING_ACTIVE, false).apply()
    }

    fun summary(context: Context, kind: TransportKind): Summary {
        val p = prefs(context)
        val prefix = prefix(kind)
        return Summary(
            kind = kind,
            attempts = p.getInt("${prefix}attempts", 0),
            successes = p.getInt("${prefix}successes", 0),
            firstAttemptSuccesses = p.getInt("${prefix}first_successes", 0),
            totalTimeToStreamingMs = p.getLong("${prefix}total_ms", 0L),
            totalTapsToConnected = p.getInt("${prefix}taps_sum", 0),
            tapConnects = p.getInt("${prefix}tap_connects", 0),
        )
    }

    fun standbySuccesses(context: Context): Int =
        prefs(context).getInt(KEY_STANDBY_SUCCESSES, 0)

    private fun prefix(kind: TransportKind): String = "${kind.name.lowercase()}_"

    private const val PERCENT = 100
    private const val NO_PENDING_ATTEMPT_MS = -1L

    /** Longer than any real attempt (90 s search + connect/hello) can run. */
    private const val STALE_ATTEMPT_MS = 5 * 60_000L
}
