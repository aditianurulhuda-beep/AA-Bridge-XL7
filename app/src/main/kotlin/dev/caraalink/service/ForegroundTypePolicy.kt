package dev.caraalink.service

import android.Manifest
import android.app.Service
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import dev.caraalink.connection.ConnectionStateHolder

/**
 * Foreground-type policy (OPTIMIZATION_ANALYSIS §2.1): the microphone type
 * is declared only while an AA session is up -- never for standby, wireless
 * search, or the USB diagnostics. Written from the AA probe thread (via the
 * session callback), reconciled on the main handler.
 */
internal class ForegroundTypePolicy(
    private val service: Service,
    private val isStandby: () -> Boolean,
    private val targetName: () -> String?,
    private val log: (String) -> Unit,
) {
    @Volatile private var aaSessionActive = false
    @Volatile private var foregroundMic = false
    @Volatile private var foregroundWireless = false
    @Volatile private var foregroundStarted = false
    @Volatile private var ended = false

    fun setAaSessionActive(active: Boolean) {
        aaSessionActive = active
    }

    /** Marks the owning service as ended; a late reconcile must not call startForeground. */
    fun markEnded() {
        ended = true
    }

    /**
     * (Re)declares the foreground types for a session start: connectedDevice
     * always, location for Wi-Fi Direct (see
     * [UsbLinkForegroundService.foregroundTypes]), and the microphone type only
     * while an AA session is up ([micTypeWanted]) -- standby, wireless search
     * and the USB diagnostics never declare it. Later session flips redeclare
     * via [reconcileMic].
     */
    fun startSession(wireless: Boolean = false) {
        foregroundWireless = wireless
        // Android 13+ grants the microphone type to a session start even
        // before the FGS runs (the C2D type is exempt); on older releases
        // every type must already be granted, so keep it out until a
        // redeclare can add it for an active AA session.
        apply(
            wireless,
            withMic = UsbLinkForegroundService.sdkAllowsStartWithMic(Build.VERSION.SDK_INT),
        )
    }

    /** The microphone type matters only while an AA session is up (§2.1). */
    private fun micTypeWanted(): Boolean =
        aaSessionActive &&
            // The microphone type only exists from Android 11; on 10 it's an undeclared type and throws.
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            service.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED

    /**
     * Applies the microphone part of the type policy after an AA session flip.
     * Runs off a probe callback, so a refusal here must not take the app down:
     * the service keeps its previous types and the next session start retries.
     */
    fun reconcileMic() {
        if (!foregroundStarted || ended) return
        val wantMic = micTypeWanted()
        if (wantMic == foregroundMic) return
        runCatching { apply(foregroundWireless, withMic = wantMic) }
            .onFailure {
                Log.w(TAG, "foreground type reconcile failed -- keeping previous types", it)
                log("foreground type reconcile failed: ${it.javaClass.simpleName}")
            }
    }

    /**
     * Android 14 refuses a microphone-typed start from the background
     * (transport reconnects run there), so a refused microphone type falls
     * back to the remaining types rather than failing the session; a refusal
     * of the connectedDevice/location base still propagates to the caller
     * (see UsbLinkForegroundService.handleStart).
     */
    private fun apply(wireless: Boolean, withMic: Boolean) {
        val notification = FgsNotifications.build(
            service,
            ConnectionStateHolder.snapshot,
            isStandby(),
            targetName(),
        )
        val fineLocation = hasFineLocation()
        val base = UsbLinkForegroundService.foregroundTypes(
            wireless, Build.VERSION.SDK_INT, fineLocation, withMic = false,
        )
        if (withMic) {
            try {
                service.startForeground(
                    UsbLinkForegroundService.NOTIFICATION_ID,
                    notification,
                    UsbLinkForegroundService.foregroundTypes(
                        wireless, Build.VERSION.SDK_INT, fineLocation, withMic = true,
                    ),
                )
                foregroundMic = true
                foregroundStarted = true
                log("foreground microphone type declared (AA session active)")
                return
            } catch (e: SecurityException) {
                Log.w(TAG, "startForeground with microphone refused -- retrying without it", e)
            }
            try {
                service.startForeground(UsbLinkForegroundService.NOTIFICATION_ID, notification, base)
                foregroundMic = false
                foregroundStarted = true
                log("foreground without microphone (microphone type refused)")
                return
            } catch (e: SecurityException) {
                Log.w(TAG, "startForeground refused without the microphone type too", e)
            }
            throw SecurityException("startForeground refused")
        }
        service.startForeground(UsbLinkForegroundService.NOTIFICATION_ID, notification, base)
        foregroundMic = false
        foregroundStarted = true
        log("foreground without microphone (aaSessionActive=$aaSessionActive)")
    }

    private fun hasFineLocation() =
        service.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    private companion object {
        const val TAG = "ForegroundTypePolicy"
    }
}
