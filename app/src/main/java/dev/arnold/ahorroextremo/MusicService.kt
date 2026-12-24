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
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.widget.Toast

/** Lightweight foreground MP3 service with MediaSession, MediaStyle notification, volume actions, and LoudnessEnhancer. */
class MusicService : Service() {
    companion object {
        const val CHANNEL_ID = "mp3_playback"
        const val NOTIF_ID = 3001

        const val ACTION_PLAY_INDEX = "dev.arnold.ahorroextremo.mp3.PLAY_INDEX"
        const val ACTION_TOGGLE = "dev.arnold.ahorroextremo.mp3.TOGGLE"
        const val ACTION_PREV = "dev.arnold.ahorroextremo.mp3.PREV"
        const val ACTION_NEXT = "dev.arnold.ahorroextremo.mp3.NEXT"
        const val ACTION_VOL_DOWN = "dev.arnold.ahorroextremo.mp3.VOL_DOWN"
        const val ACTION_VOL_UP = "dev.arnold.ahorroextremo.mp3.VOL_UP"
        const val ACTION_SEEK = "dev.arnold.ahorroextremo.mp3.SEEK"
        const val ACTION_BOOST = "dev.arnold.ahorroextremo.mp3.BOOST"
        const val ACTION_STOP = "dev.arnold.ahorroextremo.mp3.STOP"

        const val EXTRA_INDEX = "index"
        const val EXTRA_POSITION = "position"
        const val EXTRA_BOOST = "boost"

        fun sendAction(context: Context, action: String, startForegroundIfNeeded: Boolean = false) {
            val i = Intent(context, MusicService::class.java).setAction(action)
            runCatching {
                if (startForegroundIfNeeded && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(i)
                } else {
                    context.startService(i)
                }
            }
        }
    }

    private var player: MediaPlayer? = null
    private var enhancer: LoudnessEnhancer? = null
    private lateinit var mediaSession: MediaSession
    private lateinit var audioManager: AudioManager
    private val main = Handler(Looper.getMainLooper())
    private var inForeground = false

    private val ticker = object : Runnable {
        override fun run() {
            val p = player
            if (p != null && Mp3State.isPlaying) {
                runCatching {
                    Mp3State.positionMs = p.currentPosition
                    Mp3State.durationMs = p.duration.coerceAtLeast(0)
                    Mp3Prefs.setLastPositionMs(this@MusicService, Mp3State.positionMs)
                }
                Mp3State.notifyChanged()
                main.postDelayed(this, 500)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        Mp3State.boostPercent = Mp3Prefs.boostPercent(this)
        createNotificationChannel()
        mediaSession = MediaSession(this, "AhorroExtremoMp3").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() { resumeOrStart() }
                override fun onPause() { pausePlayback() }
                override fun onSkipToNext() { playNext() }
                override fun onSkipToPrevious() { playPrev() }
                override fun onSeekTo(pos: Long) { seekTo(pos.toInt()) }
                override fun onStop() { stopPlayback() }
            })
            isActive = true
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureForeground()
        when (intent?.action) {
            ACTION_PLAY_INDEX -> {
                val idx = intent.getIntExtra(EXTRA_INDEX, 0)
                playIndex(idx, 0)
            }
            ACTION_TOGGLE -> {
                if (Mp3State.isPlaying) pausePlayback() else resumeOrStart()
            }
            ACTION_PREV -> playPrev()
            ACTION_NEXT -> playNext()
            ACTION_VOL_DOWN -> {
                audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, 0)
                updateNotificationAndWidget()
            }
            ACTION_VOL_UP -> {
                audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, 0)
                updateNotificationAndWidget()
            }
            ACTION_SEEK -> {
                val pos = intent.getIntExtra(EXTRA_POSITION, 0)
                seekTo(pos)
            }
            ACTION_BOOST -> {
                val boost = intent.getIntExtra(EXTRA_BOOST, 100).coerceIn(100, 150)
                Mp3State.boostPercent = boost
                Mp3Prefs.setBoostPercent(this, boost)
                applyBoost()
                Mp3State.notifyChanged()
            }
            ACTION_STOP -> stopPlayback()
            else -> updateNotificationAndWidget()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        main.removeCallbacks(ticker)
        releasePlayer()
        runCatching {
            mediaSession.isActive = false
            mediaSession.release()
        }
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val ch = NotificationChannel(
                CHANNEL_ID,
                "Reproductor MP3",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            nm.createNotificationChannel(ch)
        }
    }

    private fun ensureForeground() {
        val notif = buildNotification()
        if (!inForeground) {
            inForeground = true
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
                } else {
                    startForeground(NOTIF_ID, notif)
                }
            }
        }
    }

    private fun resumeOrStart() {
        val p = player
        if (p != null) {
            runCatching {
                p.start()
                Mp3State.isPlaying = true
                updatePlaybackState()
                updateNotificationAndWidget()
                main.removeCallbacks(ticker)
                main.post(ticker)
                Mp3State.notifyChanged()
            }
            return
        }
        if (Mp3State.queue.isEmpty()) {
            val loaded = Mp3Repository.loadAll(this)
            Mp3State.queue = loaded
            val lastUri = Mp3Prefs.lastUri(this)
            val foundIdx = if (lastUri != null) loaded.indexOfFirst { it.uri.toString() == lastUri } else -1
            if (foundIdx >= 0) {
                playIndex(foundIdx, Mp3Prefs.lastPositionMs(this))
                return
            }
        }
        if (Mp3State.queue.isNotEmpty()) {
            val idx = if (Mp3State.index in Mp3State.queue.indices) Mp3State.index else 0
            playIndex(idx, 0)
        } else {
            Toast.makeText(this, "No se encontraron archivos .mp3", Toast.LENGTH_SHORT).show()
            stopPlayback()
        }
    }

    private fun pausePlayback() {
        runCatching {
            player?.let {
                if (it.isPlaying) it.pause()
                Mp3State.positionMs = it.currentPosition
                Mp3Prefs.setLastPositionMs(this, Mp3State.positionMs)
            }
        }
        Mp3State.isPlaying = false
        main.removeCallbacks(ticker)
        updatePlaybackState()
        updateNotificationAndWidget()
        Mp3State.notifyChanged()
    }

    private fun stopPlayback() {
        Mp3State.isPlaying = false
        main.removeCallbacks(ticker)
        releasePlayer()
        updatePlaybackState()
        Mp3WidgetProvider.updateAll(this)
        Mp3State.notifyChanged()
        if (inForeground) {
            inForeground = false
            stopForeground(STOP_FOREGROUND_REMOVE)
        }
        stopSelf()
    }

    private fun playNext() {
        val q = Mp3State.queue
        if (q.isEmpty()) return
        val nextIdx = if (Mp3Prefs.shuffle(this) && q.size > 1) {
            var candidate = (q.indices).random()
            if (candidate == Mp3State.index) candidate = (candidate + 1) % q.size
            candidate
        } else {
            (Mp3State.index + 1) % q.size
        }
        playIndex(nextIdx, 0)
    }

    private fun playPrev() {
        val q = Mp3State.queue
        if (q.isEmpty()) return
        val p = player
        if (p != null && runCatching { p.currentPosition }.getOrDefault(0) > 3500) {
            seekTo(0)
            return
        }
        val prevIdx = if (Mp3State.index <= 0) q.lastIndex else Mp3State.index - 1
        playIndex(prevIdx, 0)
    }

    private fun seekTo(posMs: Int) {
        val p = player ?: return
        runCatching {
            val safe = posMs.coerceIn(0, p.duration.coerceAtLeast(0))
            p.seekTo(safe)
            Mp3State.positionMs = safe
            Mp3Prefs.setLastPositionMs(this, safe)
            updatePlaybackState()
            Mp3State.notifyChanged()
        }
    }

    private fun playIndex(idx: Int, startPosMs: Int) {
        val q = Mp3State.queue
        if (idx !in q.indices) return
        val track = q[idx]
        releasePlayer()

        Mp3State.index = idx
        Mp3State.currentTitle = track.title
        Mp3Prefs.setLastUri(this, track.uri.toString())
        Mp3Prefs.setLastTitle(this, track.title)
        Mp3Prefs.setLastPositionMs(this, startPosMs)

        try {
            val mp = MediaPlayer().apply {
                setWakeMode(applicationContext, PowerManager.PARTIAL_WAKE_LOCK)
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                setDataSource(applicationContext, track.uri)
                setOnCompletionListener {
                    if (Mp3Prefs.repeat(this@MusicService)) {
                        playIndex(Mp3State.index, 0)
                    } else {
                        playNext()
                    }
                }
                setOnErrorListener { _, _, _ ->
                    Toast.makeText(
                        applicationContext,
                        "No se pudo reproducir: ${track.title}",
                        Toast.LENGTH_SHORT
                    ).show()
                    if (Mp3State.queue.size > 1) playNext() else stopPlayback()
                    true
                }
                prepare()
                if (startPosMs > 0 && startPosMs < duration) seekTo(startPosMs)
                start()
            }
            player = mp
            Mp3State.durationMs = mp.duration.coerceAtLeast(0)
            Mp3State.positionMs = mp.currentPosition.coerceAtLeast(0)
            Mp3State.isPlaying = true
            applyBoost()
            updatePlaybackState()
            updateNotificationAndWidget()
            main.removeCallbacks(ticker)
            main.post(ticker)
            Mp3State.notifyChanged()
        } catch (_: Throwable) {
            Toast.makeText(this, "Error al abrir: ${track.title}", Toast.LENGTH_SHORT).show()
            if (q.size > 1) playNext() else stopPlayback()
        }
    }

    private fun applyBoost() {
        val p = player ?: return
        runCatching {
            if (enhancer == null) {
                enhancer = LoudnessEnhancer(p.audioSessionId)
            }
            val pct = Mp3State.boostPercent.coerceIn(100, 150)
            val gainMb = (pct - 100) * 15 // 100% -> 0 mB, 150% -> 750 mB
            enhancer?.setTargetGain(gainMb)
            enhancer?.enabled = gainMb > 0
        }
    }

    private fun releasePlayer() {
        runCatching {
            enhancer?.enabled = false
            enhancer?.release()
        }
        enhancer = null
        runCatching {
            player?.stop()
        }
        runCatching {
            player?.reset()
            player?.release()
        }
        player = null
    }

    private fun updatePlaybackState() {
        val state = if (Mp3State.isPlaying) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED
        val actions = PlaybackState.ACTION_PLAY or
            PlaybackState.ACTION_PAUSE or
            PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_SKIP_TO_NEXT or
            PlaybackState.ACTION_SKIP_TO_PREVIOUS or
            PlaybackState.ACTION_SEEK_TO or
            PlaybackState.ACTION_STOP
        mediaSession.setPlaybackState(
            PlaybackState.Builder()
                .setActions(actions)
                .setState(state, Mp3State.positionMs.toLong(), if (Mp3State.isPlaying) 1f else 0f)
                .build()
        )
    }

    private fun updateNotificationAndWidget() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ID, buildNotification())
        Mp3WidgetProvider.updateAll(this)
    }

    private fun servicePendingIntent(action: String, requestCode: Int): PendingIntent {
        val i = Intent(this, MusicService::class.java).setAction(action)
        return PendingIntent.getService(
            this,
            requestCode,
            i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun buildNotification(): Notification {
        val openApp = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_OPEN_TAB, MainActivity.TAB_MP3)
        }
        val contentIntent = PendingIntent.getActivity(
            this,
            10,
            openApp,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = Mp3State.currentTitle.ifBlank { Mp3Prefs.lastTitle(this).ifBlank { "Reproductor MP3" } }
        val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        val volPct = (curVol * 100) / maxVol
        val subtitle = (if (Mp3State.isPlaying) "Reproduciendo" else "En pausa") + " · Vol $volPct%"

        val prevAction = Notification.Action.Builder(
            android.R.drawable.ic_media_previous, "Anterior",
            servicePendingIntent(ACTION_PREV, 101)
        ).build()
        val playPauseAction = Notification.Action.Builder(
            if (Mp3State.isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
            if (Mp3State.isPlaying) "Pausa" else "Play",
            servicePendingIntent(ACTION_TOGGLE, 102)
        ).build()
        val nextAction = Notification.Action.Builder(
            android.R.drawable.ic_media_next, "Siguiente",
            servicePendingIntent(ACTION_NEXT, 103)
        ).build()
        val volDownAction = Notification.Action.Builder(
            R.drawable.ic_mp3_vol_down, "Vol−",
            servicePendingIntent(ACTION_VOL_DOWN, 104)
        ).build()
        val volUpAction = Notification.Action.Builder(
            R.drawable.ic_mp3_vol_up, "Vol+",
            servicePendingIntent(ACTION_VOL_UP, 105)
        ).build()

        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setContentIntent(contentIntent)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(Mp3State.isPlaying)
            .setOnlyAlertOnce(true)
            .addAction(prevAction)
            .addAction(playPauseAction)
            .addAction(nextAction)
            .addAction(volDownAction)
            .addAction(volUpAction)
            .setStyle(
                Notification.MediaStyle()
                    .setMediaSession(mediaSession.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
            .build()
    }
}
