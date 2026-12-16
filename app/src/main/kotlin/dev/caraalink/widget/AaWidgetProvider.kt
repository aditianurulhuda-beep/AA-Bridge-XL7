package dev.caraalink.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import dev.caraalink.aa.AndroidAutoServer
import dev.caraalink.connection.ConnectionStateHolder
import dev.caraalink.service.UsbLinkForegroundService
import dev.aditixl7.R

/** Widget 2×1 layar utama: kiri nyalakan/matikan AA Server, kanan sambungkan/putuskan link ke head unit. */
class AaWidgetProvider : AppWidgetProvider() {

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
        when (intent.action) {
            ACTION_CLICK_SERVER -> handleClickServer(context)
            ACTION_CLICK_CONNECT -> handleClickConnect(context)
        }
    }

    /** Tombol kiri (AA Server): buka pengaturan Android Auto agar user dapat nyalakan/matikan server. */
    private fun handleClickServer(context: Context) {
        val opened = AndroidAutoServer.openSettings(context)
        if (!opened) {
            context.startActivity(
                Intent(context, dev.caraalink.MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
        WidgetUpdater.refreshAll(context)
    }

    /**
     * Tombol kanan (Connect/Disconnect): mulai atau hentikan LAN link ke head unit.
     *
     * Hanya akan dilakukan jika [state.connectEnabled] true (AA server aktif).
     * Jika disabled, tidak ada aksi koneksi yang akan terpicu.
     */
    private fun handleClickConnect(context: Context) {
        val serverRunning = AndroidAutoServer.isRunning()
        val state = WidgetStateMapper.from(ConnectionStateHolder.snapshot, serverRunning)
        if (!state.connectEnabled || state.connectAction == null) {
            return
        }
        val intent = Intent(context, UsbLinkForegroundService::class.java).setAction(state.connectAction)
        context.startForegroundService(intent)
        WidgetUpdater.refreshAll(context)
    }

    companion object {
        private const val ACTION_CLICK_SERVER = "dev.caraalink.widget.action.CLICK_SERVER"
        private const val ACTION_CLICK_CONNECT = "dev.caraalink.widget.action.CLICK_CONNECT"

        private const val REQUEST_SERVER = 101
        private const val REQUEST_CONNECT = 102

        /** Membangun RemoteViews sesuai state terkini dan mempush ke satu instance widget. */
        fun updateAppWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
        ) {
            val views = RemoteViews(context.packageName, R.layout.widget_aa_bridge)
            val serverRunning = AndroidAutoServer.isRunning()
            val state = WidgetStateMapper.from(ConnectionStateHolder.snapshot, serverRunning)

            // --- Kiri: AA Server (selalu redirect ke pengaturan Android Auto) ---
            views.setInt(
                R.id.circle_aa_server,
                "setBackgroundResource",
                R.drawable.widget_button_circle_primary,
            )
            views.setTextViewText(
                R.id.text_aa_server,
                context.getString(R.string.widget_aa_server),
            )

            // --- Kanan: Connect / Disconnect ---
            val (connectBgRes, connectTextRes, connectEnabled) = when (state.connectPhase) {
                ConnectPhase.CONNECTED -> Triple(
                    R.drawable.widget_button_circle_primary,
                    R.string.widget_disconnect,
                    true,
                )
                ConnectPhase.SEARCHING -> Triple(
                    R.drawable.widget_button_circle_searching,
                    R.string.widget_searching,
                    true,
                )
                ConnectPhase.DISCONNECTED -> Triple(
                    R.drawable.widget_button_circle_secondary,
                    R.string.widget_connect,
                    true,
                )
                ConnectPhase.DISABLED -> Triple(
                    R.drawable.widget_button_circle_disabled,
                    R.string.widget_connect,
                    false,
                )
            }
            views.setInt(R.id.circle_connect, "setBackgroundResource", connectBgRes)
            views.setTextViewText(R.id.text_connect, context.getString(connectTextRes))

            // --- PendingIntents ---
            val serverIntent = Intent(context, AaWidgetProvider::class.java).setAction(ACTION_CLICK_SERVER)
            views.setOnClickPendingIntent(
                R.id.btn_aa_server,
                PendingIntent.getBroadcast(context, REQUEST_SERVER, serverIntent, PendingIntent.FLAG_IMMUTABLE),
            )

            // Hanya pasang PendingIntent jika tombol connect enabled (AA server aktif).
            // Saat disabled, tidak ada PendingIntent → klik tidak akan memicu apa-apa.
            if (connectEnabled && state.connectAction != null) {
                val connectIntent = Intent(context, AaWidgetProvider::class.java).setAction(ACTION_CLICK_CONNECT)
                views.setOnClickPendingIntent(
                    R.id.btn_connect,
                    PendingIntent.getBroadcast(context, REQUEST_CONNECT, connectIntent, PendingIntent.FLAG_IMMUTABLE),
                )
            }

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}
