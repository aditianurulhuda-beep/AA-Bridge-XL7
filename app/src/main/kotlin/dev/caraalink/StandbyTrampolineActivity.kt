package dev.caraalink

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.service.quicksettings.TileService
import android.util.Log
import android.widget.Toast
import dev.aditixl7.R
import dev.caraalink.service.UsbLinkForegroundService
import dev.caraalink.settings.AppSettings

private const val TAG = "StandbyTrampoline"

/**
 * Transparent, instantly-finishing activity the QS tile launches when its
 * direct `startForegroundService(ACTION_STANDBY_ON)` is refused because the
 * app is in the background.
 *
 * On Android 12+ (targetSdk 34) a background foreground-service start is
 * denied unless an exemption applies, and a QS tile tap grants none on
 * Android 14/MIUI: the tap reached `QsLinkTileService.onClick` yet the start
 * threw `ForegroundServiceStartNotAllowedException` (uidState CEM), so the
 * tile appeared dead. The same start succeeds from a visible activity
 * (uidState TPSL, code ACTIVITY_STARTER — verified live on device), which is
 * all this trampoline provides: it exists only to be visible for the call,
 * then finishes without showing UI. Its manifest entry keeps it out of
 * Recents, out of MainActivity's task (`taskAffinity=""`), and history-free.
 * The service also declares microphone/location types, which on API 34 must
 * be created while an activity is visible, so the retry must happen here
 * rather than from any background entry point.
 *
 * The tile has already recorded the connect tap and set `standbyEnabled`
 * before launching this activity; this class must not repeat either. If the
 * retry is still refused, it rolls the pref back itself, refreshes the tile,
 * tells the user, and opens the app to the guided QS deep-link flow instead
 * of leaving the tap silent.
 */
class StandbyTrampolineActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startStandbyAndFinish()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        startStandbyAndFinish()
    }

    private fun startStandbyAndFinish() {
        // Stale/duplicate deliveries must not override a newer toggle
        // decision: if a second tap already turned standby back off while
        // this launch was queued, the pref reads false and starting now
        // would re-arm what the user just turned off. A re-delivery to this
        // instance (onNewIntent after finish()) is likewise a no-op. Tile
        // taps and this call serialize on the app main thread, so the check
        // cannot race a tap landing between it and the service start.
        if (isFinishing || !AppSettings.standbyEnabled(applicationContext)) {
            finish()
            return
        }
        try {
            val started = runCatching {
                startStandbyService(
                    this,
                    Intent(this, UsbLinkForegroundService::class.java)
                        .setAction(UsbLinkForegroundService.ACTION_STANDBY_ON),
                )
            }.onFailure {
                Log.e(TAG, "startForegroundService(STANDBY_ON) refused even from trampoline", it)
            }.isSuccess
            if (!started) openAppFallback()
        } finally {
            finish()
        }
    }

    private fun openAppFallback() {
        // The tile set this optimistically before launching us; undo it so
        // the tile stops claiming standby, then hand the user the guided flow.
        AppSettings.setStandbyEnabledCommitted(applicationContext, false)
        runCatching {
            requestTileRefresh(
                this,
                ComponentName(this, QsLinkTileService::class.java),
            )
        }.onFailure { Log.w(TAG, "tile refresh request failed", it) }
        runCatching {
            Toast.makeText(this, R.string.qs_tile_standby_failed, Toast.LENGTH_LONG).show()
        }.onFailure { Log.w(TAG, "standby-failed toast failed", it) }
        runCatching { startActivity(qsTileOpenAppIntent(this)) }
            .onFailure { Log.e(TAG, "fallback open-app failed", it) }
    }

    companion object {
        /**
         * Indirection over `Context.startForegroundService` so unit tests can
         * force the refusal Robolectric cannot produce itself. Production
         * code never reassigns this; tests must restore it afterwards.
         */
        internal var startStandbyService: (Context, Intent) -> Unit =
            { context, intent -> context.startForegroundService(intent) }

        /**
         * Indirection over `TileService.requestListeningState` (no Robolectric
         * shadow intercepts the static call) so the refused-retry test can pin
         * that the fallback refreshes the tile. Same contract as above.
         */
        internal var requestTileRefresh: (Context, ComponentName) -> Unit =
            { context, tile -> TileService.requestListeningState(context, tile) }
    }
}
