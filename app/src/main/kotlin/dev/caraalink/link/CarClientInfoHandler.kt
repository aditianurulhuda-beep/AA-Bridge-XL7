package dev.caraalink.link

import dev.caraalink.connection.CarDisplayNames
import dev.caraalink.connection.ConnectionPhase
import dev.caraalink.connection.ConnectionStateHolder
import dev.caraalink.diagnostics.DiagnosticLogger
import org.json.JSONObject

/**
 * Handles the head unit's CLIENT_INFO: tracks its session identity (HUID/UUID)
 * so a head unit restart marks the AA session stale, and publishes the car
 * name and attached phase to [ConnectionStateHolder].
 */
internal class CarClientInfoHandler(
    private val logger: DiagnosticLogger,
    /** The head unit's identity changed while a transport is open. */
    private val onHeadUnitRestart: () -> Unit,
) {
    /** Identity of the head unit we last completed a handshake with, used to detect a head unit restart. */
    private var lastSeenHuid: String? = null
    private var lastSeenUuid: String? = null

    fun handle(info: JSONObject, hasTransport: Boolean) {
        val huid = info.optString("HUID").ifBlank { null }
        val uuid = info.optString("uuid").ifBlank { null }

        // Detect a head unit restart: HUID or UUID changed since last handshake.
        // When the head unit loses power, it generates a fresh session identity;
        // if we still carry the old AA session state, the head unit will reject
        // it and the screen stays black. Mark the AA session stale so it gets
        // torn down and rebuilt on the next transport open.
        val isNewHeadUnit = (lastSeenHuid != null && lastSeenHuid != huid)
            || (lastSeenUuid != null && lastSeenUuid != uuid)
        if (isNewHeadUnit && hasTransport) {
            logger.log("Head unit identity changed (HUID: $lastSeenHuid -> $huid, UUID: $lastSeenUuid -> $uuid) " +
                "-- marking AA session stale for restart")
            onHeadUnitRestart()
        }

        lastSeenHuid = huid
        lastSeenUuid = uuid

        logger.log("Head unit: ${info.optString("HUName")} screenType=${info.optInt("screenType")} " +
            "mirror=${info.optBoolean("supportScreenMirroring")} touch=${info.optBoolean("supportScreenTouch")}")
        ConnectionStateHolder.update {
            val attached = if (
                it.phase == ConnectionPhase.DISCONNECTED ||
                it.phase == ConnectionPhase.ERROR
            ) ConnectionPhase.ATTACHED else it.phase
            it.copy(
                carName = CarDisplayNames.sanitizeHeadUnitName(info.optString("carBrand")),
                phase = attached,
                lastError = null,
            )
        }
    }
}
