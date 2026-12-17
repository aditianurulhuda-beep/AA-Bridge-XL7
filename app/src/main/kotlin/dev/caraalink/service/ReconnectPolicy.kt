package dev.caraalink.service

/**
 * Attempt budget and backoff for one reconnect window.
 *
 * The cable and wireless paths previously kept separate counters and delay
 * formulas, which made the caps easy to drift apart (4 cable attempts vs 3
 * wireless, 2s exponential vs 5s linear). This is the single place that owns
 * both; each caller picks the [ReconnectKind] it is running.
 *
 * Delay values are deliberate, not generic:
 * - cable non-QD: 2s, 4s, 8s, 16s (capped at 4 attempts);
 * - cable QDLink: 6s, 6s, 10s, 30s, 60s, then stays at 60s. QDLink ignores a
 *   cable session within ~6s of the last one (Shams-eldin's Emgrand Auto, from
 *   QDLink's own code), so the first two waits are intentionally equal;
 * - wireless: 5s, 10s, 15s (capped at 3 attempts).
 */
internal enum class ReconnectKind {
    CABLE,
    CABLE_QD,
    WIRELESS,
}

internal class ReconnectPolicy(val kind: ReconnectKind) {
    /** Reconnect attempts started in the current window; [0] means none yet. */
    var attempts: Int = 0
        private set

    /** Budget for this kind, or null for unlimited (QDLink keeps retrying). */
    fun maxAttempts(): Int? = when (kind) {
        ReconnectKind.CABLE -> CABLE_MAX_ATTEMPTS
        ReconnectKind.CABLE_QD -> null
        ReconnectKind.WIRELESS -> WIRELESS_MAX_ATTEMPTS
    }

    /**
     * Consumes one attempt and returns its 1-based number, or null when the
     * budget is exhausted. Callers should treat null as "give up".
     */
    fun nextAttempt(): Int? {
        val max = maxAttempts()
        if (max != null && attempts >= max) return null
        attempts++
        return attempts
    }

    /** Clears the budget; called when a new connection journey starts or streaming succeeds. */
    fun reset() {
        attempts = 0
    }

    /** Delay before attempt [attempt] (1-based); values below [MIN_ATTEMPT] are treated as the first. */
    fun delayFor(attempt: Int): Long {
        val n = attempt.coerceAtLeast(MIN_ATTEMPT)
        return when (kind) {
            ReconnectKind.CABLE -> CABLE_BASE_DELAY_MS * (1L shl (n - MIN_ATTEMPT))
            ReconnectKind.CABLE_QD -> QD_DELAYS_MS[minOf(n, QD_DELAYS_MS.size) - 1]
            ReconnectKind.WIRELESS -> WIRELESS_BASE_DELAY_MS * n
        }
    }

    private companion object {
        private const val CABLE_MAX_ATTEMPTS = 4
        private const val WIRELESS_MAX_ATTEMPTS = 3
        private const val CABLE_BASE_DELAY_MS = 2_000L
        private const val WIRELESS_BASE_DELAY_MS = 5_000L
        private const val MIN_ATTEMPT = 1
        private val QD_DELAYS_MS = longArrayOf(6_000, 6_000, 10_000, 30_000, 60_000)
    }
}
