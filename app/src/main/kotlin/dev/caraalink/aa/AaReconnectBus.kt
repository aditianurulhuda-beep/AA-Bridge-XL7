package dev.caraalink.aa

/**
 * AA has no mid-session resolution/DPI renegotiation (CONFIRMED -- see
 * claude/roadmap.md's updated research notes citing mrmees/open-android-auto's
 * own protocol docs): changing resolution, orientation, frame rate or DPI
 * requires tearing the session down and reconnecting. [CarSession] sets
 * [onVideoSettingsChanged] while an AA session is active and clears it when
 * not, so [dev.caraalink.settings.SettingsActivity] can trigger an automatic
 * reconnect without either side needing a direct reference to the other
 * (there's no app-wide singleton for the active `CarSession`).
 */
object AaReconnectBus {
    @Volatile
    var onVideoSettingsChanged: (() -> Unit)? = null

    /**
     * Set while an AA session is active, like [onVideoSettingsChanged], but for
     * settings that change the advertised AA service list (currently only the
     * "keep phone music control" toggle, which omits the media playback/browser
     * services from discovery). Invoking it tears the AA session down and
     * reconnects so discovery re-runs with the new list; the mirror transport
     * to the head unit stays up. Null when no AA session is active, in which
     * case the setting simply applies at the next connection.
     */
    @Volatile
    var onAaServiceSettingsChanged: (() -> Unit)? = null
}
