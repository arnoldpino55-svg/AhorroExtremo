package dev.arnold.ahorroextremo

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Build
import android.widget.RemoteViews

/** Home screen widget for the lightweight MP3 player. */
class Mp3WidgetProvider : AppWidgetProvider() {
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
            val ids = mgr.getAppWidgetIds(ComponentName(context, Mp3WidgetProvider::class.java))
            if (ids.isEmpty()) return
            val rv = buildRemoteViews(context)
            for (id in ids) {
                mgr.updateAppWidget(id, rv)
            }
        }

        private fun svcPendingIntent(context: Context, action: String, reqCode: Int, foreground: Boolean): PendingIntent {
            val intent = Intent(context, MusicService::class.java).setAction(action)
            return if (foreground && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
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
            val rv = RemoteViews(context.packageName, R.layout.widget_mp3)
            val title = Mp3State.currentTitle.ifBlank {
                Mp3Prefs.lastTitle(context).ifBlank { "Sin canción" }
            }
            val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            val curVol = am.getStreamVolume(AudioManager.STREAM_MUSIC)
            val pct = (curVol * 100) / maxVol

            rv.setTextViewText(R.id.widget_title, title)
            rv.setTextViewText(R.id.widget_vol_text, "Vol $pct%")
            rv.setProgressBar(R.id.widget_vol_progress, 100, pct, false)
            rv.setImageViewResource(
                R.id.widget_play,
                if (Mp3State.isPlaying) R.drawable.ic_mp3_pause else R.drawable.ic_mp3_play
            )

            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(MainActivity.EXTRA_OPEN_TAB, MainActivity.TAB_MP3)
            }
            val openPi = PendingIntent.getActivity(
                context, 200, openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            rv.setOnClickPendingIntent(R.id.widget_title, openPi)

            rv.setOnClickPendingIntent(R.id.widget_prev, svcPendingIntent(context, MusicService.ACTION_PREV, 201, true))
            rv.setOnClickPendingIntent(R.id.widget_play, svcPendingIntent(context, MusicService.ACTION_TOGGLE, 202, true))
            rv.setOnClickPendingIntent(R.id.widget_next, svcPendingIntent(context, MusicService.ACTION_NEXT, 203, true))
            rv.setOnClickPendingIntent(R.id.widget_vol_down, svcPendingIntent(context, MusicService.ACTION_VOL_DOWN, 204, false))
            rv.setOnClickPendingIntent(R.id.widget_vol_up, svcPendingIntent(context, MusicService.ACTION_VOL_UP, 205, false))

            return rv
        }
    }
}
