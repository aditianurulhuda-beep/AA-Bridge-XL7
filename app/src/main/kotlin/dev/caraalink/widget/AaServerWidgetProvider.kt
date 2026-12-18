package dev.caraalink.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import dev.aditixl7.R
import dev.caraalink.MainActivity
import dev.caraalink.aa.AndroidAutoServer

/** Widget 1×1 layar utama: tombol AA Server (buka pengaturan Android Auto). */
class AaServerWidgetProvider : AppWidgetProvider() {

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
        if (intent.action == ACTION_CLICK_SERVER) handleClickServer(context)
    }

    /** Membuka pengaturan Android Auto agar user dapat nyalakan/matikan server. */
    private fun handleClickServer(context: Context) {
        val opened = AndroidAutoServer.openSettings(context)
        if (!opened) {
            context.startActivity(
                Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
        WidgetUpdater.refreshAll(context)
    }

    companion object {
        private const val ACTION_CLICK_SERVER = "dev.caraalink.widget.action.CLICK_SERVER"
        private const val REQUEST_SERVER = 101

        /** Mempush RemoteViews widget AA Server ke satu instance. */
        fun updateAppWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int,
        ) {
            val views = RemoteViews(context.packageName, R.layout.widget_aa_server)
            val serverRunning = AndroidAutoServer.isRunning()
            val bgRes = if (serverRunning) R.drawable.widget_button_circle_primary
            else R.drawable.widget_button_circle_secondary
            views.setInt(R.id.circle_aa_server, "setBackgroundResource", bgRes)

            val serverIntent = Intent(context, AaServerWidgetProvider::class.java)
                .setAction(ACTION_CLICK_SERVER)
            views.setOnClickPendingIntent(
                R.id.btn_aa_server,
                PendingIntent.getBroadcast(context, REQUEST_SERVER, serverIntent, PendingIntent.FLAG_IMMUTABLE),
            )
            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}
