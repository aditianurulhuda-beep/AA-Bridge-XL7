package dev.caraalink.link

/** Pure session-health rules for [QdTransport]: when to end a session the car stopped serving. */
internal object QdWatchdog {
    // Timings from Shams-eldin's Emgrand Auto, tuned on QDLink cars.
    private const val SILENT_CLOSE_MS = 15_000L
    private const val STUCK_CLOSE_MS = 10_000L
    private const val STUCK_TALKING_CLOSE_MS = 20_000L
    private const val CAR_TALKING_MS = 5_000L
    private const val HANDSHAKE_MS = 12_000L
    private const val MS_PER_SECOND = 1000L

    /** Why to end a session the car stopped serving, so the service can reopen it; null while it's healthy. */
    fun check(
        now: Long,
        startedAt: Long,
        lastReadAt: Long,
        carSpoke: Boolean,
        carInfo: Boolean,
        writeSince: Long,
    ): String? {
        val silent = now - lastReadAt
        val stuck = if (writeSince == 0L) 0L else now - writeSince
        return when {
            carSpoke && silent >= SILENT_CLOSE_MS ->
                "watchdog: no bytes from the car for ${silent / MS_PER_SECOND}s"
            stuck >= STUCK_CLOSE_MS && (silent >= CAR_TALKING_MS || stuck >= STUCK_TALKING_CLOSE_MS) ->
                "watchdog: a write has been stuck for ${stuck / MS_PER_SECOND}s"
            !carInfo && now - startedAt >= HANDSHAKE_MS ->
                "watchdog: no CAR_INFO after ${HANDSHAKE_MS / MS_PER_SECOND}s"
            else -> null
        }
    }
}
