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
import android.media.AudioFocusRequest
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

/** Lightweight foreground MP3 service with MediaSession, AudioFocus, MediaStyle notification, and LoudnessEnhancer. */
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
    private var focusRequest: AudioFocusRequest? = null
    private val main = Handler(Looper.getMainLooper())
    private var inForeground = false

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                if (Mp3State.isPlaying) pausePlayback()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                runCatching { player?.setVolume(0.25f, 0.25f) }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                runCatching { player?.setVolume(1.0f, 1.0f) }
            }
        }
    }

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
                updateUiAndNotification()
            }
            ACTION_VOL_UP -> {
                audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, 0)
                updateUiAndNotification()
            }
            ACTION_SEEK -> {
                seekTo(intent.getIntExtra(EXTRA_POSITION, 0))
            }
            ACTION_BOOST -> {
                val pct = intent.getIntExtra(EXTRA_BOOST, 100).coerceIn(100, 150)
                Mp3State.boostPercent = pct
                Mp3Prefs.setBoostPercent(this, pct)
                applyBoost()
                Mp3State.notifyChanged()
            }
            ACTION_STOP -> stopPlayback()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        main.removeCallbacks(ticker)
        abandonFocus()
        releasePlayer()
        runCatching { mediaSession.isActive = false; mediaSession.release() }
        super.onDestroy()
    }

    private fun requestFocus(): Boolean {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attrs)
            .setOnAudioFocusChangeListener(focusListener)
            .build()
        focusRequest = req
        return audioManager.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun abandonFocus() {
        focusRequest?.let { runCatching { audioManager.abandonAudioFocusRequest(it) } }
        focusRequest = null
    }

    private fun ensureQueue(): Boolean {
        if (Mp3State.queue.isEmpty()) {
            Mp3State.queue = Mp3Repository.loadAll(this)
        }
        return Mp3State.queue.isNotEmpty()
    }

    private fun resumeOrStart() {
        val p = player
        if (p != null && Mp3State.index in Mp3State.queue.indices) {
            if (requestFocus()) {
                runCatching { p.start() }
                Mp3State.isPlaying = true
                startTicker()
                updateUiAndNotification()
            }
            return
        }
        if (!ensureQueue()) {
            Toast.makeText(this, "No se encontraron archivos MP3 en el celular.", Toast.LENGTH_SHORT).show()
            updateUiAndNotification()
            return
        }
        val lastUri = Mp3Prefs.lastUri(this)
        val idx = if (lastUri != null) {
            Mp3State.queue.indexOfFirst { it.uri.toString() == lastUri }.takeIf { it >= 0 } ?: 0
        } else 0
        val pos = if (lastUri != null && Mp3State.queue[idx].uri.toString() == lastUri) {
            Mp3Prefs.lastPositionMs(this)
        } else 0
        playIndex(idx, pos)
    }

    private fun playIndex(idx: Int, seekMs: Int) {
        if (!ensureQueue()) {
            Toast.makeText(this, "No se encontraron archivos MP3.", Toast.LENGTH_SHORT).show()
            return
        }
        val q = Mp3State.queue
        val safeIdx = ((idx % q.size) + q.size) % q.size
        val track = q[safeIdx]

        releasePlayer()
        if (!requestFocus()) return

        val mp = MediaPlayer()
        try {
            mp.setWakeMode(applicationContext, PowerManager.PARTIAL_WAKE_LOCK)
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            mp.setDataSource(applicationContext, track.uri)
            mp.prepare()
            if (seekMs > 0 && seekMs < mp.duration) {
                mp.seekTo(seekMs)
            }
            mp.setOnCompletionListener {
                if (Mp3Prefs.repeat(this)) {
                    playIndex(Mp3State.index, 0)
                } else {
                    playNext()
                }
            }
            mp.setOnErrorListener { _, _, _ ->
                Mp3State.isPlaying = false
                updateUiAndNotification()
                true
            }
            player = mp
            Mp3State.index = safeIdx
            Mp3State.currentTitle = track.title
            Mp3State.currentArtist = track.artist
            Mp3State.durationMs = mp.duration.coerceAtLeast(track.durationMs.toInt())
            Mp3State.positionMs = seekMs.coerceAtLeast(0)
            Mp3Prefs.setLastUri(this, track.uri.toString())
            Mp3Prefs.setLastTitle(this, track.title)
            Mp3Prefs.setLastArtist(this, track.artist)
            Mp3Prefs.setLastPositionMs(this, Mp3State.positionMs)

            applyBoost()
            mp.start()
            Mp3State.isPlaying = true
            startTicker()
            updateUiAndNotification()
        } catch (t: Throwable) {
            releasePlayer()
            Mp3State.isPlaying = false
            Toast.makeText(this, "No se pudo reproducir: " + track.title, Toast.LENGTH_SHORT).show()
            updateUiAndNotification()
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
        updateUiAndNotification()
    }

    private fun playNext() {
        if (!ensureQueue()) return
        val q = Mp3State.queue
        val nextIdx = if (Mp3Prefs.shuffle(this) && q.size > 1) {
            var r = (q.indices).random()
            if (r == Mp3State.index) r = (r + 1) % q.size
            r
        } else {
            if (Mp3State.index < 0) 0 else (Mp3State.index + 1) % q.size
        }
        playIndex(nextIdx, 0)
    }

    private fun playPrev() {
        if (!ensureQueue()) return
        val p = player
        if (p != null && runCatching { p.currentPosition }.getOrDefault(0) > 3500) {
            seekTo(0)
            return
        }
        val q = Mp3State.queue
        val prevIdx = if (Mp3State.index <= 0) q.size - 1 else Mp3State.index - 1
        playIndex(prevIdx, 0)
    }

    private fun seekTo(ms: Int) {
        val p = player ?: return
        val clamped = ms.coerceIn(0, p.duration.coerceAtLeast(0))
        runCatching { p.seekTo(clamped) }
        Mp3State.positionMs = clamped
        Mp3Prefs.setLastPositionMs(this, clamped)
        updateUiAndNotification()
    }

    private fun stopPlayback() {
        main.removeCallbacks(ticker)
        abandonFocus()
        releasePlayer()
        Mp3State.isPlaying = false
        Mp3State.notifyChanged()
        Mp3WidgetProvider.updateAll(this)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION") stopForeground(true)
            }
        }
        inForeground = false
        stopSelf()
    }

    private fun applyBoost() {
        val p = player ?: return
        val pct = Mp3State.boostPercent.coerceIn(100, 150)
        runCatching {
            if (pct <= 100) {
                enhancer?.enabled = false
            } else {
                val e = enhancer ?: LoudnessEnhancer(p.audioSessionId).also { enhancer = it }
                e.setTargetGain((pct - 100) * 18)
                e.enabled = true
            }
        }
    }

    private fun releasePlayer() {
        runCatching { enhancer?.release() }
        enhancer = null
        runCatching { player?.stop() }
        runCatching { player?.release() }
        player = null
    }

    private fun startTicker() {
        main.removeCallbacks(ticker)
        main.post(ticker)
    }

    private fun ensureForeground() {
        val notif = buildNotification()
        if (!inForeground) {
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
                } else {
                    startForeground(NOTIF_ID, notif)
                }
                inForeground = true
            }
        } else {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTIF_ID, notif)
        }
    }

    private fun updateUiAndNotification() {
        val state = PlaybackState.Builder()
            .setActions(
                PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
                    PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_SKIP_TO_NEXT or
                    PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_SEEK_TO or
                    PlaybackState.ACTION_STOP
            )
            .setState(
                if (Mp3State.isPlaying) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                Mp3State.positionMs.toLong(),
                1f
            )
            .build()
        mediaSession.setPlaybackState(state)
        ensureForeground()
        Mp3State.notifyChanged()
        Mp3WidgetProvider.updateAll(this)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val ch = NotificationChannel(CHANNEL_ID, "Reproductor MP3", NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
            }
            nm.createNotificationChannel(ch)
        }
    }

    private fun servicePendingIntent(action: String, reqCode: Int): PendingIntent {
        val i = Intent(this, MusicService::class.java).setAction(action)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            PendingIntent.getForegroundService(this, reqCode, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        } else {
            PendingIntent.getService(this, reqCode, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentIntent = PendingIntent.getActivity(
            this, 100, openIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = Mp3State.currentTitle.ifBlank { Mp3Prefs.lastTitle(this).ifBlank { "Reproductor MP3" } }
        val artist = Mp3State.currentArtist.ifBlank { Mp3Prefs.lastArtist(this).ifBlank { "Biblioteca local" } }
        val subtitle = (if (Mp3State.isPlaying) "Reproduciendo" else "En pausa") + " · " + artist

        val prevAction = Notification.Action.Builder(
            android.R.drawable.ic_media_previous, "Anterior", servicePendingIntent(ACTION_PREV, 101)
        ).build()
        val playPauseAction = Notification.Action.Builder(
            if (Mp3State.isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
            if (Mp3State.isPlaying) "Pausa" else "Play",
            servicePendingIntent(ACTION_TOGGLE, 102)
        ).build()
        val nextAction = Notification.Action.Builder(
            android.R.drawable.ic_media_next, "Siguiente", servicePendingIntent(ACTION_NEXT, 103)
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
            .setStyle(
                Notification.MediaStyle()
                    .setMediaSession(mediaSession.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
            .build()
    }
}
