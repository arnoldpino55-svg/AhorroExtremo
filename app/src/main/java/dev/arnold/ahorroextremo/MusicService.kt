package dev.arnold.ahorroextremo

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.audiofx.LoudnessEnhancer
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log

class MusicService : Service() {
companion object {
const val ACTION_PLAY_INDEX = "dev.arnold.ahorroextremo.PLAY_INDEX"
const val ACTION_PLAY = "dev.arnold.ahorroextremo.PLAY"
const val ACTION_PAUSE = "dev.arnold.ahorroextremo.PAUSE"
const val ACTION_RESUME = "dev.arnold.ahorroextremo.RESUME"
const val ACTION_NEXT = "dev.arnold.ahorroextremo.NEXT"
const val ACTION_PREV = "dev.arnold.ahorroextremo.PREV"
const val ACTION_VOL_DOWN = "dev.arnold.ahorroextremo.VOL_DOWN"
const val ACTION_VOL_UP = "dev.arnold.ahorroextremo.VOL_UP"
const val ACTION_STOP = "dev.arnold.ahorroextremo.STOP"
private const val CHANNEL_ID = "mp3_playback"
private const val NOTIF_ID = 2001

@Volatile var player: MediaPlayer? = null
@Volatile private var enhancer: LoudnessEnhancer? = null

fun setBoost(mB: Int) {
try { enhancer?.setTargetGain(mB) } catch (_: Throwable) {}
}

fun seekTo(ms: Int) {
try { player?.seekTo(ms) } catch (_: Throwable) {}
}
}

private var session: MediaSession? = null
private var wakeLock: PowerManager.WakeLock? = null
private var audioManager: AudioManager? = null

override fun onCreate() {
super.onCreate()
audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
createChannel()
session = MediaSession(this, "AhorroExtremoMp3").apply {
setCallback(object : MediaSession.Callback() {
override fun onPlay() { resume() }
override fun onPause() { pause() }
override fun onSkipToNext() { next() }
override fun onSkipToPrevious() { prev() }
override fun onStop() { stopSelf() }
})
isActive = true
}
wakeLock = (getSystemService(Context.POWER_SERVICE) as PowerManager)
.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AhorroExtremo:mp3").apply { setReferenceCounted(false) }
}

override fun onBind(intent: Intent?): IBinder? = null

override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
when (intent?.action) {
ACTION_PLAY_INDEX -> { val i = intent.getIntExtra("index", 0); playIndex(i) }
ACTION_PLAY -> { if (PlayerState.current() != null) resume() else if (PlayerState.queue.isNotEmpty()) playIndex(0) }
ACTION_PAUSE -> pause()
ACTION_RESUME -> resume()
ACTION_NEXT -> next()
ACTION_PREV -> prev()
ACTION_VOL_DOWN -> adjustVolume(AudioManager.ADJUST_LOWER)
ACTION_VOL_UP -> adjustVolume(AudioManager.ADJUST_RAISE)
ACTION_STOP -> { pause(); stopSelf() }
}
startForegroundCompat()
return START_STICKY
}

private fun createChannel() {
val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
val ch = NotificationChannel(CHANNEL_ID, "Reproducción MP3", NotificationManager.IMPORTANCE_LOW)
ch.setShowBadge(false)
nm.createNotificationChannel(ch)
}

private fun playIndex(i: Int) {
val q = PlayerState.queue
if (i !in q.indices) return
PlayerState.index = i
val track = q[i]
try {
player?.release(); player = null
enhancer?.release(); enhancer = null
val mp = MediaPlayer()
mp.setAudioAttributes(
AudioAttributes.Builder()
.setUsage(AudioAttributes.USAGE_MEDIA)
.setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
.build()
)
mp.setDataSource(this, track.uri)
mp.setOnCompletionListener {
if (PlayerState.repeat) { playIndex(PlayerState.index) }
else next()
}
mp.setOnErrorListener { _, _, _ -> next(); true }
mp.prepare()
mp.start()
player = mp
PlayerState.playing = true
PlayerState.positionMs = 0
PlayerState.durationMs = mp.duration
wakeLock?.acquire(10 * 60 * 1000L)
try {
enhancer = LoudnessEnhancer(mp.audioSessionId).apply { setTargetGain(0) }
} catch (_: Throwable) { enhancer = null }
updateNotification()
updateSession()
Mp3WidgetProvider.updateAll(this)
} catch (t: Throwable) {
Log.e("MusicService", "playIndex", t)
PlayerState.playing = false
updateNotification()
next()
}
}

private fun resume() {
try {
if (player == null) { if (PlayerState.queue.isNotEmpty()) playIndex(PlayerState.index.coerceAtLeast(0)); return }
player?.start()
PlayerState.playing = true
wakeLock?.acquire(10 * 60 * 1000L)
startForegroundCompat()
updateNotification(); updateSession(); Mp3WidgetProvider.updateAll(this)
} catch (_: Throwable) {}
}

private fun pause() {
try { player?.pause() } catch (_: Throwable) {}
PlayerState.playing = false
wakeLock?.release()
updateNotification(); updateSession(); Mp3WidgetProvider.updateAll(this)
}

private fun next() {
val q = PlayerState.queue
if (q.isEmpty()) { pause(); return }
var i = PlayerState.index + 1
if (i >= q.size) i = 0
if (PlayerState.shuffle) i = (q.indices).random()
playIndex(i)
}

private fun prev() {
val q = PlayerState.queue
if (q.isEmpty()) { pause(); return }
var i = PlayerState.index - 1
if (i < 0) i = q.size - 1
if (PlayerState.shuffle) i = (q.indices).random()
playIndex(i)
}

private fun adjustVolume(dir: Int) {
audioManager?.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, 0)
val am = audioManager ?: return
val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC)
val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
PlayerState.volumePercent = cur * 100 / max
updateNotification(); Mp3WidgetProvider.updateAll(this)
}

private fun startForegroundCompat() {
val n = buildNotification()
if (Build.VERSION.SDK_INT >= 29) {
startForeground(NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
} else {
startForeground(NOTIF_ID, n)
}
}

private fun buildNotification(): Notification {
val t = PlayerState.current()
val title = t?.title ?: "Sin reproducción"
val open = PendingIntent.getActivity(this, 0,
Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE)
val prevPi = PendingIntent.getService(this, 1, Intent(this, MusicService::class.java).setAction(ACTION_PREV), PendingIntent.FLAG_IMMUTABLE)
val playPi = PendingIntent.getService(this, 2, Intent(this, MusicService::class.java).setAction(if (PlayerState.playing) ACTION_PAUSE else ACTION_RESUME), PendingIntent.FLAG_IMMUTABLE)
val nextPi = PendingIntent.getService(this, 3, Intent(this, MusicService::class.java).setAction(ACTION_NEXT), PendingIntent.FLAG_IMMUTABLE)
val vdPi = PendingIntent.getService(this, 4, Intent(this, MusicService::class.java).setAction(ACTION_VOL_DOWN), PendingIntent.FLAG_IMMUTABLE)
val vuPi = PendingIntent.getService(this, 5, Intent(this, MusicService::class.java).setAction(ACTION_VOL_UP), PendingIntent.FLAG_IMMUTABLE)

val style = Notification.MediaStyle().setMediaSession(session?.sessionToken).setShowActionsInCompactView(0, 1, 2)
val b = Notification.Builder(this, CHANNEL_ID)
.setSmallIcon(R.drawable.ic_stat_music)
.setContentTitle(title)
.setContentText("Ahorro Extremo MP3")
.setContentIntent(open)
.setVisibility(Notification.VISIBILITY_PUBLIC)
.setOngoing(PlayerState.playing)
.setStyle(style)
.addAction(Notification.Action.Builder(android.R.drawable.ic_media_previous, "Anterior", prevPi).build())
.addAction(Notification.Action.Builder(
if (PlayerState.playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
if (PlayerState.playing) "Pausa" else "Play", playPi).build())
.addAction(Notification.Action.Builder(android.R.drawable.ic_media_next, "Siguiente", nextPi).build())
.addAction(Notification.Action.Builder(android.R.drawable.ic_lock_silent_mode_off, "Vol−", vdPi).build())
.addAction(Notification.Action.Builder(android.R.drawable.ic_lock_silent_mode, "Vol+", vuPi).build())
return b.build()
}

private fun updateNotification() {
val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
nm.notify(NOTIF_ID, buildNotification())
}

private fun updateSession() {
val st = PlaybackState.Builder()
.setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or
PlaybackState.ACTION_PLAY_PAUSE)
.setState(if (PlayerState.playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
PlayerState.positionMs.toLong(), 1f)
.build()
session?.setPlaybackState(st)
session?.setMetadata(android.media.MediaMetadata.Builder()
.putString(android.media.MediaMetadata.METADATA_KEY_TITLE, PlayerState.current()?.title ?: "")
.putLong(android.media.MediaMetadata.METADATA_KEY_DURATION, PlayerState.durationMs.toLong())
.build())
}

override fun onDestroy() {
try { player?.release() } catch (_: Throwable) {}
player = null
try { enhancer?.release() } catch (_: Throwable) {}
enhancer = null
wakeLock?.release()
session?.release()
PlayerState.playing = false
super.onDestroy()
}
}
