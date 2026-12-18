package dev.caraalink.widget

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import dev.caraalink.service.UsbLinkForegroundService

private const val TAG = "WidgetStarter"

/**
 * Transparent, instantly-finishing trampoline the home-screen widget launches.
 *
 * On Android 12+ a background foreground-service start is denied unless an
 * exemption applies. [UsbLinkForegroundService] declares the microphone and
 * location foreground-service types, which on API 34 must be created while an
 * activity is visible (uidState TPSL, reason ACTIVITY_STARTER). A widget tap is
 * user-initiated, so routing it through this Activity makes that start legal;
 * the widget used to start the service directly from its broadcast receiver,
 * which could be refused and leave the head unit dark.
 *
 * The Activity exists only for the service start and finishes immediately. It
 * must not stay alive: a transparent, focusable Activity left on top of the
 * phone would block touch input while the car session runs. The car
 * [android.app.Presentation] is owned by the foreground service's private
 * virtual display and does not need this Activity to stay in the foreground.
 *
 * The manifest entry uses `android:taskAffinity=""` so it gets its own empty
 * task instead of joining (and bringing forward) MainActivity, plus
 * noHistory/excludeFromRecents so it never shows up anywhere.
 */
class WidgetStarterActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startServiceAndFinish()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        startServiceAndFinish()
    }

    private fun startServiceAndFinish() {
        val action = intent.action
        if (action != null) {
            runCatching {
                startForegroundService(
                    Intent(this, UsbLinkForegroundService::class.java).setAction(action),
                )
            }.onFailure {
                // Normally unreachable because this Activity is visible, but do
                // not leave the tap silent if a vendor ROM still refuses it.
                Log.e(TAG, "startForegroundService($action) refused even from trampoline", it)
            }
        }
        finish()
    }

    companion object {
        /**
         * Build the widget Connect/Disconnect PendingIntent. A PendingIntent
         * rather than a broadcast so the tap is treated as user-initiated.
         */
        fun makePendingIntent(context: Context, action: String): PendingIntent {
            val intent = Intent(context, WidgetStarterActivity::class.java)
                .setAction(action)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            return PendingIntent.getActivity(
                context,
                action.hashCode(),
                intent,
                PendingIntent.FLAG_IMMUTABLE,
            )
        }
    }
}
