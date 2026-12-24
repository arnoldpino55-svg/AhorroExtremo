package dev.arnold.ahorroextremo

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews

class Mp3WidgetProvider : AppWidgetProvider() {
companion object {
fun updateAll(c: Context) {
val mgr = AppWidgetManager.getInstance(c)
val ids = mgr.getAppWidgetIds(ComponentName(c, Mp3WidgetProvider::class.java))
for (id in ids) update(c, mgr, id)
}

private fun pi(c: Context, action: String, req: Int): PendingIntent =
PendingIntent.getForegroundService(c, req, Intent(c, MusicService::class.java).setAction(action), PendingIntent.FLAG_IMMUTABLE)

fun update(c: Context, mgr: AppWidgetManager, id: Int) {
val v = RemoteViews(c.packageName, R.layout.widget_mp3)
val t = PlayerState.current()
v.setTextViewText(R.id.widget_title, t?.title ?: "Sin reproducción")
v.setTextViewText(R.id.widget_volume, "Volumen: ${PlayerState.volumePercent}%")
v.setTextViewText(R.id.widget_play, if (PlayerState.playing) "⏸" else "▶")
v.setOnClickPendingIntent(R.id.widget_prev, pi(c, MusicService.ACTION_PREV, 11))
v.setOnClickPendingIntent(R.id.widget_play, pi(c, if (PlayerState.playing) MusicService.ACTION_PAUSE else MusicService.ACTION_RESUME, 12))
v.setOnClickPendingIntent(R.id.widget_next, pi(c, MusicService.ACTION_NEXT, 13))
v.setOnClickPendingIntent(R.id.widget_vol_down, pi(c, MusicService.ACTION_VOL_DOWN, 14))
v.setOnClickPendingIntent(R.id.widget_vol_up, pi(c, MusicService.ACTION_VOL_UP, 15))
mgr.updateAppWidget(id, v)
}
}

override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
for (id in appWidgetIds) update(context, appWidgetManager, id)
}
}
