package dev.arnold.ahorroextremo

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView

/** The "MP3" tab: lists MP3s, controls playback and volume. */
class Mp3Tab(private val act: BaseActivity) {
private val ctx: Context get() = act
private lateinit var root: LinearLayout
private lateinit var listBox: LinearLayout
private lateinit var nowText: TextView
private lateinit var timeText: TextView
private lateinit var playButton: Button
private lateinit var progress: SeekBar
private lateinit var volSeek: SeekBar
private lateinit var volText: TextView
private lateinit var boostSeek: SeekBar
private lateinit var boostText: TextView
private lateinit var filterEdit: EditText
private lateinit var permText: TextView
private lateinit var permButton: Button

private var allTracks: List<Track> = emptyList()
private var shownTracks: List<Track> = emptyList()
private var lastHeader = ""
private val handler = Handler(Looper.getMainLooper())
private var tick = object : Runnable {
override fun run() {
updateNow()
handler.postDelayed(this, 500)
}
}

fun build(): View {
root = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(act.dp(18), act.dp(18), act.dp(18), act.dp(30)) }

root.addView(act.text("MP3", 24f, Color.rgb(0, 229, 255), true))

permText = act.text("", 13f, Color.rgb(255, 200, 0))
root.addView(permText)
permButton = act.button("Permiso de audio", Color.rgb(0, 150, 180), Color.WHITE, 48) { askPermission() }
root.addView(permButton)

val searchRow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
filterEdit = EditText(ctx).apply {
hint = "Filtrar por nombre…"
setHintTextColor(Color.GRAY); setTextColor(Color.WHITE); textSize = 15f
layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
addTextChangedListener(object : android.text.TextWatcher {
override fun afterTextChanged(s: android.text.Editable?) { applyFilter() }
override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
})
}
searchRow.addView(filterEdit)
searchRow.addView(Button(ctx).apply {
text = "Reproducir"; textSize = 13f; isAllCaps = false; setTextColor(Color.WHITE)
background = android.graphics.drawable.GradientDrawable().apply { setColor(Color.rgb(138, 43, 226)); cornerRadius = act.dp(10).toFloat() }
setOnClickListener { playFrom(0) }
})
searchRow.addView(Button(ctx).apply {
text = "Aleatorio"; textSize = 13f; isAllCaps = false; setTextColor(Color.BLACK)
background = android.graphics.drawable.GradientDrawable().apply { setColor(Color.rgb(0, 229, 255)); cornerRadius = act.dp(10).toFloat() }
setOnClickListener { playRandom() }
})
root.addView(searchRow)

val scrollList = ScrollView(ctx).apply {
layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
}
listBox = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
scrollList.addView(listBox)
root.addView(scrollList)

// Fixed player bar
val bar = LinearLayout(ctx).apply {
orientation = LinearLayout.VERTICAL
setPadding(0, act.dp(10), 0, 0)
setBackgroundColor(Color.rgb(10, 10, 20))
}
nowText = act.text("Sin reproducción", 14f, Color.WHITE, true)
bar.addView(nowText)
progress = SeekBar(ctx).apply { max = 1000; progress = 0 }
progress.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
if (fromUser) MusicService.seekTo((PlayerState.durationMs * p) / 1000)
}
override fun onStartTrackingTouch(sb: SeekBar?) {}
override fun onStopTrackingTouch(sb: SeekBar?) {}
})
bar.addView(progress)
timeText = act.text("00:00 / 00:00", 12f, Color.LTGRAY)
bar.addView(timeText)

val controls = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
val ctl = { s: String, f: () -> Unit ->
Button(ctx).apply {
text = s; textSize = 18f; isAllCaps = false; setTextColor(Color.WHITE)
background = android.graphics.drawable.GradientDrawable().apply { setColor(Color.rgb(30, 30, 50)); cornerRadius = act.dp(12).toFloat() }
layoutParams = LinearLayout.LayoutParams(0, act.dp(52), 1f).apply { setMargins(act.dp(4), 0, act.dp(4), 0) }
setOnClickListener { f() }
}
}
controls.addView(ctl("⏮") { prev() })
playButton = Button(ctx).apply {
text = "▶"; textSize = 20f; isAllCaps = false; setTextColor(Color.rgb(138, 43, 226))
background = android.graphics.drawable.GradientDrawable().apply { setColor(Color.rgb(30, 30, 50)); cornerRadius = act.dp(12).toFloat() }
layoutParams = LinearLayout.LayoutParams(0, act.dp(52), 1f).apply { setMargins(act.dp(4), 0, act.dp(4), 0) }
setOnClickListener { togglePlay() }
}
controls.addView(playButton)
controls.addView(ctl("⏭") { next() })
bar.addView(controls)

volText = act.text("Volumen música: 0%", 12f, Color.rgb(0, 229, 255))
bar.addView(volText)
volSeek = SeekBar(ctx)
val am = ctx.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
volSeek.max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)
volSeek.progress = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
volText.text = "Volumen música: " + (volSeek.progress * 100 / volSeek.max.coerceAtLeast(1)) + "%"
volSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
if (!fromUser) return
am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, p, 0)
volText.text = "Volumen música: " + (p * 100 / sb!!.max.coerceAtLeast(1)) + "%"
PlayerState.volumePercent = p * 100 / sb.max.coerceAtLeast(1)
Mp3WidgetProvider.updateAll(ctx)
}
override fun onStartTrackingTouch(sb: SeekBar?) {}
override fun onStopTrackingTouch(sb: SeekBar?) {}
})
bar.addView(volSeek)

boostText = act.text("Refuerzo: 100%", 12f, Color.rgb(255, 180, 60))
bar.addView(boostText)
boostSeek = SeekBar(ctx).apply { max = 500; progress = 0 }
boostSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
if (!fromUser) return
val pct = 100 + p * 100 / 500
boostText.text = "Refuerzo: $pct%"
MusicService.setBoost(p * 750 / 500)
}
override fun onStartTrackingTouch(sb: SeekBar?) {}
override fun onStopTrackingTouch(sb: SeekBar?) {}
})
bar.addView(boostSeek)
bar.addView(act.text("Sobre 100% puede distorsionar o dañar el parlante.", 10f, Color.DKGRAY))
bar.addView(act.text("En Android moderno los widgets van en la pantalla de inicio. En la pantalla bloqueada aparecen los controles multimedia de la notificación, con Anterior, Play/Pausa, Siguiente y, al expandirla, Vol− y Vol+.", 10f, Color.DKGRAY))

root.addView(bar)
return root
}

fun onResume() {
handler.removeCallbacks(tick); handler.post(tick)
checkPermAndLoad()
}

fun onPause() { handler.removeCallbacks(tick) }

private fun askPermission() {
val perms = ArrayList<String>()
perms += Mp3Library.requiredPermission()
if (android.os.Build.VERSION.SDK_INT >= 33) perms += android.Manifest.permission.POST_NOTIFICATIONS
act.requestPermissions(perms.toTypedArray(), 101)
}

fun onRequestPermissionsResult(requestCode: Int, grantResults: IntArray) {
if (requestCode == 101) checkPermAndLoad()
}

private var askedNotif = false

/** Ask POST_NOTIFICATIONS once (Android 13+) so the lock-screen media controls can show. */
private fun askNotificationsOnce() {
if (askedNotif || android.os.Build.VERSION.SDK_INT < 33) return
askedNotif = true
if (ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED)
act.requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 102)
}

private fun checkPermAndLoad() {
if (Mp3Library.hasPermission(ctx)) {
permText.text = ""
permButton.visibility = View.GONE
askNotificationsOnce()
loadLibrary()
} else {
permText.text = "Se necesita permiso de audio para listar tus MP3. La música no se reproduce sin permiso."
permButton.visibility = View.VISIBLE
}
}

private fun loadLibrary() {
act.worker.execute {
val list = Mp3Library.load(ctx)
act.runOnUiThread {
allTracks = list
applyFilter()
}
}
}

private fun applyFilter() {
val q = filterEdit.text.toString().trim().lowercase()
shownTracks = if (q.isEmpty()) allTracks else allTracks.filter { it.title.lowercase().contains(q) }
renderList()
}

private fun renderList() {
listBox.removeAllViews(); lastHeader = ""
for ((i, t) in shownTracks.withIndex()) {
val h = Mp3Library.headerOf(t.title)
if (h != lastHeader) {
lastHeader = h
listBox.addView(TextView(ctx).apply {
text = h; textSize = 15f; setTextColor(Color.rgb(138, 43, 226)); setPadding(0, act.dp(10), 0, act.dp(2))
typeface = android.graphics.Typeface.DEFAULT_BOLD
})
}
listBox.addView(TextView(ctx).apply {
text = t.title; textSize = 15f; setTextColor(Color.WHITE)
setPadding(act.dp(4), act.dp(8), act.dp(4), act.dp(8))
isClickable = true
setOnClickListener { playFrom(i) }
})
}
if (shownTracks.isEmpty()) listBox.addView(act.text("No hay archivos MP3.", 14f, Color.GRAY))
}

private fun playFrom(i: Int) {
if (shownTracks.isEmpty()) { act.toast("No hay canciones"); return }
PlayerState.queue = shownTracks
val intent = Intent(ctx, MusicService::class.java).setAction(MusicService.ACTION_PLAY_INDEX).putExtra("index", i)
ctx.startService(intent)
}

private fun playRandom() {
if (shownTracks.isEmpty()) { act.toast("No hay canciones"); return }
PlayerState.queue = shownTracks
val i = (0 until shownTracks.size).random()
ctx.startService(Intent(ctx, MusicService::class.java).setAction(MusicService.ACTION_PLAY_INDEX).putExtra("index", i))
}

private fun togglePlay() {
if (PlayerState.current() == null) { playFrom(0); return }
ctx.startService(Intent(ctx, MusicService::class.java).setAction(if (PlayerState.playing) MusicService.ACTION_PAUSE else MusicService.ACTION_RESUME))
}

private fun next() = ctx.startService(Intent(ctx, MusicService::class.java).setAction(MusicService.ACTION_NEXT))
private fun prev() = ctx.startService(Intent(ctx, MusicService::class.java).setAction(MusicService.ACTION_PREV))

private fun updateNow() {
val t = PlayerState.current()
nowText.text = t?.title ?: "Sin reproducción"
playButton.text = if (PlayerState.playing) "⏸" else "▶"
val dur = PlayerState.durationMs
if (dur > 0) {
progress.progress = (PlayerState.positionMs * 1000 / dur).coerceIn(0, 1000)
timeText.text = fmt(PlayerState.positionMs) + " / " + fmt(dur)
} else {
progress.progress = 0; timeText.text = "00:00 / 00:00"
}
val am = ctx.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
val cur = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
if (volSeek.progress != cur) volSeek.progress = cur
val max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)
volText.text = "Volumen música: " + (cur * 100 / max.coerceAtLeast(1)) + "%"
}

private fun fmt(ms: Int): String {
val s = ms / 1000
return String.format("%02d:%02d", s / 60, s % 60)
}
}
