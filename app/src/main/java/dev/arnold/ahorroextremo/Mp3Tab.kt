package dev.arnold.ahorroextremo

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.SeekBar
import android.widget.TextView

/** Tab 3: Super lightweight local MP3 player with A–Z index, volume & loudness boost. */
class Mp3Tab(private val host: MainActivity) {
    companion object {
        private const val REQ_AUDIO = 401
        private const val REQ_NOTIF = 402
    }

    val view: View

    private val audioManager = host.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val permBox: LinearLayout
    private val permMsg: TextView
    private val searchInput: EditText
    private val listView: ListView
    private val countText: TextView
    private val nowTitle: TextView
    private val timeText: TextView
    private val progressSeek: SeekBar
    private val playPauseBtn: Button
    private val shuffleBtn: Button
    private val repeatBtn: Button
    private val volText: TextView
    private val volSeek: SeekBar
    private val boostText: TextView
    private val boostSeek: SeekBar

    private var allTracks: List<Mp3Track> = emptyList()
    private var filteredTracks: List<Mp3Track> = emptyList()
    private val rows = ArrayList<Mp3Row>()
    private val adapter = Mp3Adapter()
    private var userSeeking = false
    private var loadedOnce = false
    private var askedNotifOnce = false
    private var receiverRegistered = false

    private sealed class Mp3Row {
        class Header(val letter: String) : Mp3Row()
        class Track(val track: Mp3Track, val filteredIdx: Int) : Mp3Row()
    }

    private val stateListener: () -> Unit = {
        host.runOnUiThread { syncPlayerUi() }
    }

    private val volumeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            syncVolumeUi()
            Mp3WidgetProvider.updateAll(host)
        }
    }

    init {
        val root = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            setPadding(host.dp(14), host.dp(14), host.dp(14), host.dp(6))
        }

        root.addView(host.text("MP3", 24f, Color.rgb(138, 43, 226), true))
        root.addView(
            host.text(
                "En Android moderno los widgets van en la pantalla de inicio. En la pantalla bloqueada aparecen los controles multimedia de la notificación, con Anterior, Play/Pausa, Siguiente y, al expandirla, Vol− y Vol+.",
                11f, Color.GRAY
            )
        )

        permBox = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(24, 18, 36))
            setPadding(host.dp(12), host.dp(10), host.dp(12), host.dp(10))
            visibility = View.GONE
        }
        permMsg = host.text("Se necesita permiso de audio para listar tus archivos .mp3.", 13f, Color.WHITE)
        permBox.addView(permMsg)
        val permRow = LinearLayout(host).apply { orientation = LinearLayout.HORIZONTAL }
        permRow.addView(host.button("Dar permiso", Color.rgb(61, 220, 132), Color.BLACK, 40) {
            requestAudioPermission()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, host.dp(40), 1f).apply { rightMargin = host.dp(4) }
            textSize = 13f
        })
        permRow.addView(host.button("Ajustes", Color.rgb(50, 50, 70), Color.WHITE, 40) {
            openAppSettings()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, host.dp(40), 1f).apply { leftMargin = host.dp(4) }
            textSize = 13f
        })
        permBox.addView(permRow)
        root.addView(permBox)

        searchInput = EditText(host).apply {
            hint = "Buscar .mp3 por nombre…"
            setHintTextColor(Color.GRAY)
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.rgb(20, 22, 34))
            setPadding(host.dp(12), host.dp(8), host.dp(12), host.dp(8))
            isSingleLine = true
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, host.dp(42)
            ).apply { topMargin = host.dp(6); bottomMargin = host.dp(4) }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) { applyFilter() }
            })
        }
        root.addView(searchInput)

        val topRow = LinearLayout(host).apply { orientation = LinearLayout.HORIZONTAL }
        val halfBtn = { b: Button ->
            b.layoutParams = LinearLayout.LayoutParams(0, host.dp(40), 1f).apply {
                setMargins(host.dp(2), host.dp(2), host.dp(2), host.dp(2))
            }
            b.textSize = 13f
            b
        }
        topRow.addView(halfBtn(host.button("Reproducir", Color.rgb(138, 43, 226), Color.WHITE, 40) {
            if (filteredTracks.isNotEmpty()) playFromFiltered(0)
        }))
        topRow.addView(halfBtn(host.button("Aleatorio", Color.rgb(0, 180, 210), Color.BLACK, 40) {
            if (filteredTracks.isNotEmpty()) {
                Mp3Prefs.setShuffle(host, true)
                updateToggleColors()
                playFromFiltered(filteredTracks.indices.random())
            }
        }))
        root.addView(topRow)

        countText = host.text("0 archivos .mp3", 12f, Color.LTGRAY)
        root.addView(countText)

        listView = ListView(host).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
            dividerHeight = host.dp(1)
            adapter = this@Mp3Tab.adapter
        }
        root.addView(listView)

        // Fixed bottom player bar
        val playerBox = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(13, 14, 24))
            setPadding(host.dp(10), host.dp(8), host.dp(10), host.dp(8))
        }
        nowTitle = host.text("Sin canción seleccionada", 14f, Color.WHITE, true).apply {
            isSingleLine = true
        }
        playerBox.addView(nowTitle)

        progressSeek = SeekBar(host).apply {
            max = 1000
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    if (fromUser && Mp3State.durationMs > 0) {
                        val ms = (p.toLong() * Mp3State.durationMs / 1000L).toInt()
                        timeText.text = formatTime(ms) + " / " + formatTime(Mp3State.durationMs)
                    }
                }
                override fun onStartTrackingTouch(sb: SeekBar?) { userSeeking = true }
                override fun onStopTrackingTouch(sb: SeekBar?) {
                    userSeeking = false
                    if (Mp3State.durationMs > 0) {
                        val ms = ((sb?.progress ?: 0).toLong() * Mp3State.durationMs / 1000L).toInt()
                        val i = Intent(host, MusicService::class.java)
                            .setAction(MusicService.ACTION_SEEK)
                            .putExtra(MusicService.EXTRA_POSITION, ms)
                        runCatching { host.startService(i) }
                    }
                }
            })
        }
        playerBox.addView(progressSeek)

        timeText = host.text("0:00 / 0:00", 11f, Color.LTGRAY)
        playerBox.addView(timeText)

        val ctrlRow = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val ctrlBtn = { label: String, bg: Int, fg: Int, weight: Float, onClick: () -> Unit ->
            Button(host).apply {
                text = label
                isAllCaps = false
                textSize = 13f
                setTextColor(fg)
                setBackgroundColor(bg)
                layoutParams = LinearLayout.LayoutParams(0, host.dp(40), weight).apply {
                    setMargins(host.dp(2), host.dp(2), host.dp(2), host.dp(2))
                }
                setOnClickListener { onClick() }
            }
        }
        shuffleBtn = ctrlBtn("Aleat", Color.rgb(32, 34, 50), Color.LTGRAY, 0.8f) {
            Mp3Prefs.setShuffle(host, !Mp3Prefs.shuffle(host))
            updateToggleColors()
        }
        val prevBtn = ctrlBtn("⏮", Color.rgb(32, 34, 50), Color.WHITE, 1f) {
            ensureNotifPermissionOnce()
            MusicService.sendAction(host, MusicService.ACTION_PREV, true)
        }
        playPauseBtn = ctrlBtn("▶", Color.rgb(138, 43, 226), Color.WHITE, 1.3f) {
            ensureNotifPermissionOnce()
            MusicService.sendAction(host, MusicService.ACTION_TOGGLE, true)
        }
        val nextBtn = ctrlBtn("⏭", Color.rgb(32, 34, 50), Color.WHITE, 1f) {
            ensureNotifPermissionOnce()
            MusicService.sendAction(host, MusicService.ACTION_NEXT, true)
        }
        repeatBtn = ctrlBtn("Rep", Color.rgb(32, 34, 50), Color.LTGRAY, 0.8f) {
            Mp3Prefs.setRepeat(host, !Mp3Prefs.repeat(host))
            updateToggleColors()
        }
        ctrlRow.addView(shuffleBtn)
        ctrlRow.addView(prevBtn)
        ctrlRow.addView(playPauseBtn)
        ctrlRow.addView(nextBtn)
        ctrlRow.addView(repeatBtn)
        playerBox.addView(ctrlRow)

        volText = host.text("Volumen: 0%", 12f, Color.rgb(0, 229, 255))
        playerBox.addView(volText)
        volSeek = SeekBar(host).apply {
            max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    if (fromUser) {
                        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, p, 0)
                        syncVolumeUi()
                        Mp3WidgetProvider.updateAll(host)
                    }
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        playerBox.addView(volSeek)

        boostText = host.text("Refuerzo: ${Mp3Prefs.boostPercent(host)}%", 12f, Color.rgb(255, 190, 120))
        playerBox.addView(boostText)
        boostSeek = SeekBar(host).apply {
            max = 50
            progress = (Mp3Prefs.boostPercent(host) - 100).coerceIn(0, 50)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    if (fromUser) {
                        val pct = 100 + p
                        boostText.text = "Refuerzo: $pct%"
                        Mp3Prefs.setBoostPercent(host, pct)
                        val i = Intent(host, MusicService::class.java)
                            .setAction(MusicService.ACTION_BOOST)
                            .putExtra(MusicService.EXTRA_BOOST, pct)
                        runCatching { host.startService(i) }
                    }
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        playerBox.addView(boostSeek)
        playerBox.addView(
            host.text("Sobre 100% puede distorsionar o dañar el parlante", 10f, Color.GRAY)
        )

        root.addView(playerBox)
        view = root

        updateToggleColors()
        syncVolumeUi()
        syncPlayerUi()
    }

    fun onSelected() {
        if (!hasAudioPermission()) {
            permBox.visibility = View.VISIBLE
            requestAudioPermission()
        } else {
            permBox.visibility = View.GONE
            if (!loadedOnce) {
                loadedOnce = true
                loadTracks()
            }
        }
        syncVolumeUi()
        syncPlayerUi()
    }

    fun onResume() {
        Mp3State.addListener(stateListener)
        if (!receiverRegistered) {
            val f = IntentFilter("android.media.VOLUME_CHANGED_ACTION")
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    host.registerReceiver(volumeReceiver, f, Context.RECEIVER_NOT_EXPORTED)
                } else {
                    host.registerReceiver(volumeReceiver, f)
                }
                receiverRegistered = true
            }
        }
        syncVolumeUi()
        syncPlayerUi()
    }

    fun onPause() {
        Mp3State.removeListener(stateListener)
        if (receiverRegistered) {
            runCatching { host.unregisterReceiver(volumeReceiver) }
            receiverRegistered = false
        }
    }

    fun onDestroy() {
        onPause()
    }

    fun onPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        if (requestCode == REQ_AUDIO) {
            if (hasAudioPermission()) {
                permBox.visibility = View.GONE
                loadedOnce = true
                loadTracks()
            } else {
                permBox.visibility = View.VISIBLE
                permMsg.text = "Permiso denegado. Concédelo para ver y reproducir tus archivos .mp3."
            }
        }
    }

    private fun requiredAudioPermission(): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }

    private fun hasAudioPermission(): Boolean =
        host.checkSelfPermission(requiredAudioPermission()) == PackageManager.PERMISSION_GRANTED

    private fun requestAudioPermission() {
        host.requestPermissions(arrayOf(requiredAudioPermission()), REQ_AUDIO)
    }

    private fun ensureNotifPermissionOnce() {
        if (askedNotifOnce) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (host.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                askedNotifOnce = true
                host.requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIF)
            }
        }
    }

    private fun openAppSettings() {
        val i = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", host.packageName, null)
        }
        runCatching { host.startActivity(i) }
    }

    private fun loadTracks() {
        countText.text = "Buscando archivos .mp3…"
        host.executeOnWorker {
            val loaded = Mp3Repository.loadAll(host.applicationContext)
            host.runOnUiThread {
                allTracks = loaded
                applyFilter()
            }
        }
    }

    private fun applyFilter() {
        val q = Mp3Repository.normalize(searchInput.text?.toString() ?: "")
        filteredTracks = if (q.isEmpty()) {
            allTracks
        } else {
            allTracks.filter { it.sortKey.contains(q) }
        }
        rows.clear()
        var lastLetter = '\u0000'
        filteredTracks.forEachIndexed { idx, t ->
            if (t.section != lastLetter) {
                lastLetter = t.section
                rows += Mp3Row.Header(lastLetter.toString())
            }
            rows += Mp3Row.Track(t, idx)
        }
        countText.text = "${filteredTracks.size} archivos .mp3"
        adapter.notifyDataSetChanged()
    }

    private fun playFromFiltered(idx: Int) {
        if (idx !in filteredTracks.indices) return
        ensureNotifPermissionOnce()
        Mp3State.queue = ArrayList(filteredTracks)
        val i = Intent(host, MusicService::class.java)
            .setAction(MusicService.ACTION_PLAY_INDEX)
            .putExtra(MusicService.EXTRA_INDEX, idx)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                host.startForegroundService(i)
            } else {
                host.startService(i)
            }
        }
    }

    private fun updateToggleColors() {
        val sh = Mp3Prefs.shuffle(host)
        val rp = Mp3Prefs.repeat(host)
        shuffleBtn.setTextColor(if (sh) Color.rgb(0, 229, 255) else Color.LTGRAY)
        repeatBtn.setTextColor(if (rp) Color.rgb(61, 220, 132) else Color.LTGRAY)
    }

    private fun syncVolumeUi() {
        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val cur = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        volSeek.max = max
        volSeek.progress = cur
        volText.text = "Volumen: ${(cur * 100) / max}%"
    }

    private fun syncPlayerUi() {
        val title = Mp3State.currentTitle.ifBlank {
            Mp3Prefs.lastTitle(host).ifBlank { "Sin canción seleccionada" }
        }
        nowTitle.text = title
        playPauseBtn.text = if (Mp3State.isPlaying) "⏸" else "▶"
        if (!userSeeking) {
            val dur = Mp3State.durationMs.coerceAtLeast(0)
            val pos = Mp3State.positionMs.coerceIn(0, dur.coerceAtLeast(1))
            progressSeek.progress = if (dur > 0) ((pos.toLong() * 1000L) / dur).toInt() else 0
            timeText.text = formatTime(pos) + " / " + formatTime(dur)
        }
    }

    private fun formatTime(ms: Int): String {
        val totalSec = (ms / 1000).coerceAtLeast(0)
        val m = totalSec / 60
        val s = totalSec % 60
        return String.format("%d:%02d", m, s)
    }

    private inner class Mp3Adapter : BaseAdapter() {
        override fun getCount(): Int = rows.size
        override fun getItem(position: Int): Any = rows[position]
        override fun getItemId(position: Int): Long = position.toLong()
        override fun getViewTypeCount(): Int = 2
        override fun getItemViewType(position: Int): Int =
            if (rows[position] is Mp3Row.Header) 0 else 1

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val row = rows[position]
            if (row is Mp3Row.Header) {
                val tv = (convertView as? TextView) ?: TextView(host).apply {
                    textSize = 14f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(Color.rgb(138, 43, 226))
                    setBackgroundColor(Color.rgb(16, 17, 28))
                    setPadding(host.dp(10), host.dp(5), host.dp(10), host.dp(5))
                }
                tv.text = row.letter
                return tv
            }

            val tr = row as Mp3Row.Track
            val tv = (convertView as? TextView) ?: TextView(host).apply {
                textSize = 15f
                setPadding(host.dp(10), host.dp(11), host.dp(10), host.dp(11))
            }
            val isCurrent = Mp3State.currentTitle == tr.track.title && Mp3State.isPlaying
            tv.text = tr.track.title
            tv.setTextColor(if (isCurrent) Color.rgb(0, 229, 255) else Color.WHITE)
            tv.setOnClickListener { playFromFiltered(tr.filteredIdx) }
            return tv
        }
    }
}
