package dev.caraalink

import android.app.Activity
import android.content.ComponentName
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
        val started = runCatching {
            startForegroundService(
                Intent(this, UsbLinkForegroundService::class.java)
                    .setAction(UsbLinkForegroundService.ACTION_STANDBY_ON),
            )
        }.onFailure {
            Log.e(TAG, "startForegroundService(STANDBY_ON) refused even from trampoline", it)
        }.isSuccess
        if (!started) openAppFallback()
        finish()
    }

    private fun openAppFallback() {
        // The tile set this optimistically before launching us; undo it so
        // the tile stops claiming standby, then hand the user the guided flow.
        AppSettings.setStandbyEnabled(applicationContext, false)
        runCatching {
            TileService.requestListeningState(
                this,
                ComponentName(this, QsLinkTileService::class.java),
            )
        }.onFailure { Log.w(TAG, "tile refresh request failed", it) }
        Toast.makeText(this, R.string.qs_tile_standby_failed, Toast.LENGTH_LONG).show()
        runCatching { startActivity(qsTileOpenAppIntent(this)) }
            .onFailure { Log.e(TAG, "fallback open-app failed", it) }
    }
}
