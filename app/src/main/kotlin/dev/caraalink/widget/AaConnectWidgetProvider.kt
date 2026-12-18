package dev.caraalink.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import dev.aditixl7.R
import dev.caraalink.aa.AndroidAutoServer
import dev.caraalink.connection.ConnectionStateHolder
import dev.caraalink.service.UsbLinkForegroundService

/** Widget 1×1 layar utama: tombol Connect/Disconnect link ke head unit. */
class AaConnectWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        for (appWidgetId in appWidgetIds) {
            updateAppWidget(context, appWidgetManager, appWidgetId)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_CLICK_CONNECT) handleClickConnect(context)
    }

    private fun handleClickConnect(context: Context) {
        val serverRunning = AndroidAutoServer.isRunning()
        val state = WidgetStateMapper.from(ConnectionStateHolder.snapshot, serverRunning)
        if (!state.connectEnabled || state.connectAction == null) {
            WidgetUpdater.refreshAll(context)
            return
        }
        val intent = Intent(context, UsbLinkForegroundService::class.java).setAction(state.connectAction)
        context.startForegroundService(intent)
        WidgetUpdater.refreshAll(context)
    }

    companion object {
        private const val ACTION_CLICK_CONNECT = "dev.caraalink.widget.action.CLICK_CONNECT"
        private const val REQUEST_CONNECT = 102

        /** Mempush RemoteViews widget Connect/Disconnect sesuai state terkini. */
        fun updateAppWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
        ) {
            val views = RemoteViews(context.packageName, R.layout.widget_aa_connect)
            val serverRunning = AndroidAutoServer.isRunning()
            val state = WidgetStateMapper.from(ConnectionStateHolder.snapshot, serverRunning)

            val (connectBgRes, connectTextRes) = when (state.connectPhase) {
                ConnectPhase.CONNECTED -> Pair(
                    R.drawable.widget_button_circle_primary,
                    R.string.widget_disconnect,
                )
                ConnectPhase.SEARCHING -> Pair(
                    R.drawable.widget_button_circle_searching,
                    R.string.widget_searching,
                )
                ConnectPhase.DISCONNECTED -> Pair(
                    R.drawable.widget_button_circle_secondary,
                    R.string.widget_connect,
                )
                ConnectPhase.DISABLED -> Pair(
                    R.drawable.widget_button_circle_disabled,
                    R.string.widget_connect,
                )
            }
            views.setInt(R.id.circle_connect, "setBackgroundResource", connectBgRes)
            views.setTextViewText(R.id.text_connect, context.getString(connectTextRes))

            // Launch WidgetStarterActivity (user-initiated trampoline) which starts
            // the service. Android 12+ refuses a background FGS start; this makes
            // it legal without keeping anything on the phone screen.
            val connectAction = state.connectAction
            if (connectAction != null && state.connectEnabled) {
                val pendingIntent = WidgetStarterActivity.makePendingIntent(context, connectAction)
                views.setOnClickPendingIntent(R.id.btn_connect, pendingIntent)
            } else {
                // Disabled: no-op pending intent (or refresh only)
                val connectIntent = Intent(context, AaConnectWidgetProvider::class.java)
                    .setAction("dev.caraalink.widget.action.CLICK_CONNECT")
                views.setOnClickPendingIntent(
                    R.id.btn_connect,
                    PendingIntent.getBroadcast(context, REQUEST_CONNECT, connectIntent, PendingIntent.FLAG_IMMUTABLE),
                )
            }

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}
