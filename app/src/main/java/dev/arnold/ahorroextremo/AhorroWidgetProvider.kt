package dev.arnold.ahorroextremo

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.widget.RemoteViews

/** Compact Home Screen widget: 1-tap Ahorro ON/OFF + Desbloquear apps en plomo. */
class AhorroWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (id in appWidgetIds) {
            appWidgetManager.updateAppWidget(id, buildRemoteViews(context))
        }
    }

    companion object {
        fun updateAll(context: Context) {
            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(ComponentName(context, AhorroWidgetProvider::class.java))
            if (ids.isEmpty()) return
            val rv = buildRemoteViews(context)
            for (id in ids) {
                mgr.updateAppWidget(id, rv)
            }
        }

        private fun actionPendingIntent(context: Context, action: String, reqCode: Int): PendingIntent {
            val intent = Intent(context, AhorroActionService::class.java).setAction(action)
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                PendingIntent.getForegroundService(
                    context, reqCode, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            } else {
                PendingIntent.getService(
                    context, reqCode, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            }
        }

        private fun buildRemoteViews(context: Context): RemoteViews {
            val rv = RemoteViews(context.packageName, R.layout.widget_ahorro)
            val active = Prefs.modeActive(context)
            if (active) {
                rv.setTextViewText(R.id.widget_ahorro_toggle, "Ahorro ON")
                rv.setInt(R.id.widget_ahorro_toggle, "setBackgroundColor", Color.rgb(255, 152, 0))
                rv.setTextColor(R.id.widget_ahorro_toggle, Color.BLACK)
            } else {
                rv.setTextViewText(R.id.widget_ahorro_toggle, "Ahorro OFF")
                rv.setInt(R.id.widget_ahorro_toggle, "setBackgroundColor", Color.rgb(61, 220, 132))
                rv.setTextColor(R.id.widget_ahorro_toggle, Color.BLACK)
            }
            rv.setOnClickPendingIntent(
                R.id.widget_ahorro_toggle,
                actionPendingIntent(context, AhorroActionService.ACTION_TOGGLE, 301)
            )
            rv.setOnClickPendingIntent(
                R.id.widget_ahorro_unlock,
                actionPendingIntent(context, AhorroActionService.ACTION_UNLOCK_GREY, 302)
            )
            return rv
        }
    }
}
