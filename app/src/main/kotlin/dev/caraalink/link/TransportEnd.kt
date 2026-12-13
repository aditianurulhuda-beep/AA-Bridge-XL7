package dev.caraalink.link

/**
 * Why a car transport ended, carried alongside the human-readable reason
 * string. Reconnect decisions switch on this instead of matching English
 * substrings in log text -- renaming a log line must not silently change
 * reconnect behaviour. The string remains for logs.
 *
 * [fromReason] is the legacy fallback for producers that only have a
 * string (a transport read loop surfacing an OS error message); the
 * vocabulary lives here, in one place, and known sites pass their end
 * explicitly instead.
 *
 * Accepted deviation: bare OS messages from AdbTransport's read loop
 * (e.g. "Broken pipe") classify as [IO_FAILURE] here, so they are
 * service-retryable too; the old service substring check required
 * read/write-failed wording for those. Bounded by the existing
 * attempt caps, and recorded in docs/refactor-plan.md.
 */
enum class TransportEnd {
    /** The user/session owner stopped the transport on purpose. */
    USER_STOP,

    /** Read-side failure (incl. broken pipe / connection reset drops). */
    IO_FAILURE,

    /** A write failed before any broken-pipe/reset wording applied. */
    WRITE_FAILURE,

    /** The car closed its side cleanly (EOF on the mirror port). */
    CAR_CLOSED,

    /** A watchdog gave up on a session the car stopped serving. */
    WATCHDOG,

    /** Anything else (clean EOF, crash, unknown). */
    OTHER;

    /** Retryable transport failure: the service reopens/rescans for these. */
    val isIoFailure: Boolean
        get() = this == IO_FAILURE || this == WRITE_FAILURE || this == WATCHDOG

    companion object {
        fun fromReason(reason: String): TransportEnd = when {
            reason.contains("stopped by user", ignoreCase = true) -> USER_STOP
            reason.startsWith("watchdog", ignoreCase = true) -> WATCHDOG
            // IO wording outranks car-closed and write-failed: a composite
            // "car closed (read failed)" drop fired both old predicates, and
            // a "write failed: Broken pipe" reads as a power-cycle drop.
            reason.contains("read failed", ignoreCase = true) ||
                reason.contains("broken pipe", ignoreCase = true) ||
                reason.contains("connection reset", ignoreCase = true) -> IO_FAILURE
            reason.contains("car closed", ignoreCase = true) -> CAR_CLOSED
            reason.contains("write failed", ignoreCase = true) -> WRITE_FAILURE
            else -> OTHER
        }
    }
}
