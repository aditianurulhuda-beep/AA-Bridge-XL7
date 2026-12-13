package dev.caraalink

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.util.Log
import android.widget.Toast
import dev.caraalink.connection.CarLink
import dev.caraalink.connection.ConnectionPhase
import dev.caraalink.connection.ConnectionStateHolder
import dev.caraalink.diagnostics.ConnectionMetrics
import dev.caraalink.service.UsbLinkForegroundService
import dev.caraalink.settings.AppSettings
import dev.caraalink.ui.LaunchSourceHolder
import dev.caraalink.ui.qsTilePrereqsReady
import dev.caraalink.wireless.LanNetworkMode
import dev.caraalink.wireless.LanNetworkModeDetector
import dev.aditixl7.R

private const val TAG = "QsLinkTileService"

/** What a tap on the QS tile should do, decided by [qsTileAction]. */
internal enum class QsTileAction { STOP_ALL, STANDBY_OFF, STANDBY_ON, OPEN_APP }

/**
 * The tile toggle decision: a live link stops everything, standby leaves
 * standby, otherwise enter standby when the prerequisites are ready, else
 * open the app to the guided flow. Kept pure so it can be unit tested.
 */
internal fun qsTileAction(running: Boolean, standbyEnabled: Boolean, prereqsReady: Boolean): QsTileAction =
    when {
        running -> QsTileAction.STOP_ALL
        standbyEnabled -> QsTileAction.STANDBY_OFF
        prereqsReady -> QsTileAction.STANDBY_ON
        else -> QsTileAction.OPEN_APP
    }

/** The tile renders active while the link runs or standby is on. */
internal fun qsTileIsActive(running: Boolean, standbyEnabled: Boolean): Boolean = running || standbyEnabled

/** What the tile shows for a given link snapshot: inactive, standby, searching, or connected. */
internal enum class QsTileVisual { INACTIVE, STANDBY, SEARCHING, CONNECTED }

/**
 * Pure tile rendering decision: streaming is connected, any other live link
 * (searching/connecting/reconnecting/attached) is searching, standby with
 * no live link is standby, everything else inactive.
 */
internal fun qsTileVisual(
    phase: ConnectionPhase,
    link: CarLink,
    standbyEnabled: Boolean,
): QsTileVisual = when {
    phase == ConnectionPhase.ERROR -> QsTileVisual.INACTIVE
    phase == ConnectionPhase.STREAMING && link != CarLink.NONE -> QsTileVisual.CONNECTED
    link != CarLink.NONE -> QsTileVisual.SEARCHING
    standbyEnabled -> QsTileVisual.STANDBY
    else -> QsTileVisual.INACTIVE
}

/** Subtitle string for a tile [visual] state, by link transport. Pure for testing. */
internal fun qsTileSubtitleRes(
    visual: QsTileVisual,
    link: CarLink,
    lanMode: LanNetworkMode,
): Int = when (visual) {
    QsTileVisual.INACTIVE -> R.string.qs_tile_inactive
    QsTileVisual.STANDBY -> R.string.qs_tile_standby
    QsTileVisual.SEARCHING -> R.string.qs_tile_searching
    QsTileVisual.CONNECTED -> when {
        link == CarLink.CABLE -> R.string.qs_tile_connected_usb
        lanMode == LanNetworkMode.HOTSPOT -> R.string.qs_tile_connected_hotspot
        else -> R.string.qs_tile_connected_wifi
    }
}

/**
 * Identity of the tile's OPEN_APP PendingIntent. Kept apart from the FGS /
 * retry / boot open-app identities (request codes 41-44): PendingIntent
 * equality ignores extras, so sharing one would hand back an earlier record
 * without this deep-link.
 */
internal const val QS_TILE_REQUEST_OPEN_APP = 45
internal const val QS_TILE_ACTION_OPEN_APP = "dev.caraalink.action.TILE_OPEN_APP"

/**
 * Intent for the tile's OPEN_APP action: the validated deep-link Home walks
 * before connecting. Kept pure so the crash-prone flags can be tested: the
 * tile is a Service, so a plain startActivity() without
 * FLAG_ACTIVITY_NEW_TASK throws AndroidRuntimeException.
 */
internal fun qsTileOpenAppIntent(context: Context): Intent =
    Intent(context, MainActivity::class.java)
        .setAction(QS_TILE_ACTION_OPEN_APP)
        .apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            putExtra(LaunchSourceHolder.EXTRA_SOURCE, LaunchSourceHolder.SOURCE_QS_TILE)
            putExtra(LaunchSourceHolder.EXTRA_COMMAND, LaunchSourceHolder.COMMAND_CONNECT)
        }

/** API 34+ form of [qsTileOpenAppIntent], with its own PendingIntent identity. */
internal fun qsTileOpenAppPendingIntent(context: Context): PendingIntent =
    PendingIntent.getActivity(
        context,
        QS_TILE_REQUEST_OPEN_APP,
        qsTileOpenAppIntent(context),
        PendingIntent.FLAG_IMMUTABLE,
    )

/**
 * Identity of the tile's standby-trampoline PendingIntent (see
 * [StandbyTrampolineActivity]). Kept apart from request code 45 above:
 * PendingIntent equality ignores extras, so sharing that record would hand
 * back the OPEN_APP intent instead of the trampoline.
 */
internal const val QS_TILE_REQUEST_STANDBY_TRAMPOLINE = 46
internal const val QS_TILE_ACTION_STANDBY_TRAMPOLINE = "dev.caraalink.action.TILE_STANDBY_TRAMPOLINE"

/**
 * Intent for the standby trampoline activity. The tile service is a Service,
 * so — exactly like [qsTileOpenAppIntent] — the NEW_TASK flag is mandatory
 * for `startActivityAndCollapse` not to throw.
 */
internal fun qsStandbyTrampolineIntent(context: Context): Intent =
    Intent(context, StandbyTrampolineActivity::class.java)
        .setAction(QS_TILE_ACTION_STANDBY_TRAMPOLINE)
        .apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

/** API 34+ form of [qsStandbyTrampolineIntent], with its own PendingIntent identity. */
internal fun qsStandbyTrampolinePendingIntent(context: Context): PendingIntent =
    PendingIntent.getActivity(
        context,
        QS_TILE_REQUEST_STANDBY_TRAMPOLINE,
        qsStandbyTrampolineIntent(context),
        PendingIntent.FLAG_IMMUTABLE,
    )

/**
 * The "AA-Bridge XL7" Quick Settings tile. Tapping it toggles the link:
 * connected/searching -> stop everything; standby -> leave standby;
 * otherwise enter standby (which also tries one immediate LAN search).
 * If prerequisites are missing it opens the app to the guided flow.
 * Entering standby first tries a direct `startForegroundService`; when the
 * system refuses it from the background (the usual case, see the STANDBY_ON
 * branch below) a transparent trampoline activity retries from a visible
 * activity, and only a trampoline failure falls back to opening the app.
 */
class QsLinkTileService : TileService() {

    override fun onClick(): Unit {
        val context = applicationContext
        val running = linkLive()
        val standbyEnabled = AppSettings.standbyEnabled(context)
        // The prereqs probe only matters when the tile would otherwise fall
        // through to STANDBY_ON; skip the Bluetooth IPC for stop /
        // standby-off taps, which never consult it.
        val prereqsReady = if (running || standbyEnabled) true else prereqsReady(context)
        when (
            qsTileAction(
                running = running,
                standbyEnabled = standbyEnabled,
                prereqsReady = prereqsReady,
            )
        ) {
            QsTileAction.STOP_ALL -> {
                AppSettings.setStandbyEnabledCommitted(context, false)
                // A refused background service start must not crash the tap;
                // there is nothing else to fall back to here.
                runCatching { startService(serviceIntent(UsbLinkForegroundService.ACTION_STOP)) }
                    .onFailure { Log.e(TAG, "STOP_ALL: startService failed", it) }
            }
            QsTileAction.STANDBY_OFF -> {
                // Flip the pref synchronously so the immediate re-render
                // below does not read the stale value before the service runs.
                // Also what keeps the tile honest if the start is refused
                // (e.g. a reboot left the pref set but no service running).
                // Committed (not apply()): this is the exact write the
                // trampoline's entry guard observes, so the ON/OFF pair must
                // both be durable — see AppSettings.
                AppSettings.setStandbyEnabledCommitted(context, false)
                runCatching { startService(serviceIntent(UsbLinkForegroundService.ACTION_STANDBY_OFF)) }
                    .onFailure { Log.e(TAG, "STANDBY_OFF: startService failed", it) }
            }
            QsTileAction.STANDBY_ON -> {
                ConnectionMetrics.recordConnectTap(context)
                // Committed (not apply()): the trampoline's entry guard reads
                // this back, so it must survive a process death between the
                // tap and the trampoline launch — see AppSettings.
                AppSettings.setStandbyEnabledCommitted(context, true)
                // The direct start is only allowed while the app has a
                // visible activity: from the background, Android 12+ refuses
                // it (ForegroundServiceStartNotAllowedException, observed on
                // Android 14/MIUI where the tile tap grants no allowlist),
                // which used to leave the tap silently doing nothing. Retry
                // through the trampoline activity instead; it owns the
                // rollback + open-app fallback if it also fails, so the
                // optimistic pref set above must stay until it decides.
                // Failures inside the service after a successful start (e.g.
                // the API 31/32 location-typed FGS refusal in enableStandby)
                // remain pre-existing service behaviour.
                val started = runCatching {
                    startForegroundService(serviceIntent(UsbLinkForegroundService.ACTION_STANDBY_ON))
                }.onFailure {
                    Log.w(TAG, "STANDBY_ON: direct startForegroundService refused, using trampoline", it)
                }.isSuccess
                if (!started) openStandbyTrampoline()
            }
            QsTileAction.OPEN_APP -> openApp()
        }
        // The panel may stay open after the tap; re-render from fresh state.
        updateTileState()
    }

    override fun onStartListening() {
        updateTileState()
    }

    private fun serviceIntent(action: String) =
        Intent(this, UsbLinkForegroundService::class.java).setAction(action)

    /**
     * Server + Bluetooth gate the tile; the LAN itself is deliberately not
     * required here — arming standby before the hotspot is on is the point:
     * the watcher fires when the network later matches.
     *
     * Bluetooth is probed defensively: `adapter.isEnabled` throws
     * SecurityException without BLUETOOTH_CONNECT (API 31+). Reporting
     * "not ready" routes to OPEN_APP, the flow that asks for the
     * permission.
     */
    private fun prereqsReady(context: Context): Boolean =
        qsTilePrereqsReady(
            dev.caraalink.aa.AndroidAutoServer.isRunning(),
            runCatching { AppSettings.isBluetoothEnabled(context) }.getOrDefault(false),
        )

    /** A transport is live when one is attached (the tap decision's "running"). */
    private fun linkLive(): Boolean = ConnectionStateHolder.snapshot.link != CarLink.NONE

    /**
     * Launch [StandbyTrampolineActivity] to retry the STANDBY_ON foreground
     * service start from a visible activity. A launch failure rolls the
     * standby pref back here (the trampoline cannot); a trampoline that does
     * launch owns the rollback itself if its service start is still refused.
     */
    private fun openStandbyTrampoline() {
        val launched = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startActivityAndCollapse(qsStandbyTrampolinePendingIntent(this))
            } else {
                startLegacyCollapse(qsStandbyTrampolineIntent(this))
            }
        }.onFailure {
            Log.e(TAG, "STANDBY_ON: trampoline launch failed", it)
        }.isSuccess
        if (!launched) {
            // Never leave the tile claiming standby with nothing armed, and
            // never leave the tap looking dead: explain, then fall back to
            // the guided flow (same toast as the trampoline's own fallback).
            AppSettings.setStandbyEnabledCommitted(applicationContext, false)
            runCatching {
                Toast.makeText(applicationContext, R.string.qs_tile_standby_failed, Toast.LENGTH_LONG).show()
            }.onFailure { Log.w(TAG, "STANDBY_ON: standby-failed toast failed", it) }
            runCatching { openApp() }
                .onFailure { Log.e(TAG, "STANDBY_ON: fallback open-app failed", it) }
        }
    }

    private fun openApp() {
        // Same validated deep-link as the retry notification: Home walks the
        // prerequisite flow first, then connects once ready.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(qsTileOpenAppPendingIntent(this))
        } else {
            startLegacyCollapse(qsTileOpenAppIntent(this))
        }
    }

    /** API < 34 has no PendingIntent overload; lint cannot follow the guard in [openApp]. */
    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun startLegacyCollapse(intent: Intent) {
        startActivityAndCollapse(intent)
    }

    private fun updateTileState() {
        val tile = getQsTile() ?: return
        val snapshot = ConnectionStateHolder.snapshot
        val standby = AppSettings.standbyEnabled(applicationContext)
        val visual = qsTileVisual(snapshot.phase, snapshot.link, standby)
        // Deliberately not linkLive(): the render follows the visual state,
        // which differs from "a transport is attached" when phase == ERROR
        // while a link lingers.
        val running = visual == QsTileVisual.SEARCHING || visual == QsTileVisual.CONNECTED
        tile.state = if (qsTileIsActive(running, standby)) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        // Detector only matters for the connected-via-LAN subtitle.
        val lanMode = if (visual == QsTileVisual.CONNECTED && snapshot.link == CarLink.WIRELESS) {
            LanNetworkModeDetector.detect(applicationContext)
        } else {
            LanNetworkMode.NONE
        }
        tile.subtitle = getString(qsTileSubtitleRes(visual, snapshot.link, lanMode))
        tile.updateTile()
    }
}
