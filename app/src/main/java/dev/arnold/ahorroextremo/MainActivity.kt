package dev.arnold.ahorroextremo

import android.Manifest
import android.app.AlertDialog
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.BaseAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import rikka.shizuku.Shizuku

/**
 * Unified Xiaomi Extreme Battery Saver (Ahorro de batería extremo) experience:
 * 1. Optional Xiaomi dark activation dialog ("No mostrar de nuevo")
 * 2. Xiaomi activation transition screen (circular battery ring + 4 real animated checklist steps)
 * 3. Pure #000000 AMOLED Home Screen matching Arnold's mockup:
 *    - Top bar: Exit icon (top-left) + Edit icon (top-right)
 *    - Upper card: Translucent dark MP3 Player with auto MediaStore scanner + "..." menu
 *    - Lower section: 3-column x 2-row "+ Añadir" customizable 6-app grid
 * 4. Xiaomi deactivation transition screen (red circular power icon + full restoration)
 */
class MainActivity : BaseActivity() {
    companion object {
        const val EXTRA_OPEN_TAB = "open_tab"
        const val TAB_MP3 = 2
        const val EXTRA_AUTO_ACTIVATE = "auto_activate"
        const val EXTRA_AUTO_DEACTIVATE = "auto_deactivate"

        private const val REQ_AUDIO_PERM = 201
        private const val REQ_PICK_APPS = 202
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var rootFrame: FrameLayout

    // Screens inside rootFrame
    private lateinit var homeView: LinearLayout
    private lateinit var activatingView: LinearLayout
    private lateinit var deactivatingView: LinearLayout

    // Activation transition views
    private lateinit var ringView: XiaomiRingView
    private val stepIcons = ArrayList<TextView>()
    private val stepLabels = ArrayList<TextView>()

    // AMOLED Home MP3 card views
    private lateinit var mp3Card: LinearLayout
    private lateinit var mp3TitleTv: TextView
    private lateinit var mp3ArtistTv: TextView
    private lateinit var mp3PosTv: TextView
    private lateinit var mp3DurTv: TextView
    private lateinit var mp3SeekBar: SeekBar
    private lateinit var mp3HeartBtn: ImageView
    private lateinit var mp3PlayBtn: ImageView
    private var isScrubbing = false

    // AMOLED Home 6-slot grid
    private lateinit var slotsRow1: LinearLayout
    private lateinit var slotsRow2: LinearLayout

    private var transitionRunning = false
    private var activationDialog: Dialog? = null

    private val mp3Listener: () -> Unit = {
        runOnUiThread { updateMp3Card() }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK

        rootFrame = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            fitsSystemWindows = true
        }

        homeView = buildAmoleHomeView()
        activatingView = buildActivatingView()
        deactivatingView = buildDeactivatingView()

        rootFrame.addView(homeView)
        rootFrame.addView(activatingView)
        rootFrame.addView(deactivatingView)

        setContentView(rootFrame)
        Mp3State.addListener(mp3Listener)

        handleLaunchIntent(intent, isInitial = true)
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        if (intent != null) {
            setIntent(intent)
            handleLaunchIntent(intent, isInitial = false)
        }
    }

    override fun onResume() {
        super.onResume()
        refreshAppGrid()
        if (hasAudioPermission() && Mp3State.queue.isEmpty()) {
            scanMp3LibraryAsync(silent = true)
        } else {
            updateMp3Card()
        }
    }

    override fun onDestroy() {
        Mp3State.removeListener(mp3Listener)
        activationDialog?.dismiss()
        super.onDestroy()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_PICK_APPS) {
            refreshAppGrid()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_AUDIO_PERM) {
            if (hasAudioPermission()) {
                scanMp3LibraryAsync(silent = false)
            } else {
                toast("Sin permiso de audio no se pueden buscar tus MP3.")
                updateMp3Card()
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // In Extreme Battery Saver home screen, keep user inside AMOLED home; use top-left Exit icon to leave.
        if (homeView.visibility == View.VISIBLE && Prefs.modeActive(this)) {
            return
        }
        if (transitionRunning) return
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }

    private fun handleLaunchIntent(intent: Intent, isInitial: Boolean) {
        val autoActivate = intent.getBooleanExtra(EXTRA_AUTO_ACTIVATE, false)
        val autoDeactivate = intent.getBooleanExtra(EXTRA_AUTO_DEACTIVATE, false)
        intent.removeExtra(EXTRA_AUTO_ACTIVATE)
        intent.removeExtra(EXTRA_AUTO_DEACTIVATE)

        when {
            autoDeactivate -> startDeactivationTransition()
            autoActivate -> startActivationTransition()
            Prefs.modeActive(this) -> showHomeScreen()
            Prefs.skipActivationDialog(this) -> startActivationTransition()
            isInitial -> {
                showOnly(null)
                showXiaomiActivationDialog()
            }
            else -> showHomeScreen()
        }
    }

    private fun showOnly(target: View?) {
        homeView.visibility = if (target === homeView) View.VISIBLE else View.GONE
        activatingView.visibility = if (target === activatingView) View.VISIBLE else View.GONE
        deactivatingView.visibility = if (target === deactivatingView) View.VISIBLE else View.GONE
    }

    private fun showHomeScreen() {
        showOnly(homeView)
        refreshAppGrid()
        if (hasAudioPermission()) {
            if (Mp3State.queue.isEmpty()) scanMp3LibraryAsync(silent = true)
        } else {
            requestAudioPermission()
        }
        updateMp3Card()
    }

    // ==================== 1. XIAOMI ACTIVATION DIALOG ====================

    private fun showXiaomiActivationDialog() {
        activationDialog?.dismiss()
        val d = Dialog(this)
        d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        d.setCancelable(true)
        d.setOnCancelListener { finish() }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(24), dp(24), dp(20))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#1E1E1E"))
                cornerRadius = dp(24).toFloat()
            }
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(14) }
        }
        val icon = ImageView(this).apply {
            setImageResource(R.drawable.ic_xiaomi_battery)
            layoutParams = LinearLayout.LayoutParams(dp(28), dp(28)).apply { marginEnd = dp(12) }
        }
        val title = TextView(this).apply {
            text = "Ahorro de batería extremo"
            setTextColor(Color.WHITE)
            textSize = 19f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        headerRow.addView(icon)
        headerRow.addView(title)
        card.addView(headerRow)

        val desc = TextView(this).apply {
            text = "Restringe actividades con alto consumo, limita el segundo plano de forma segura (sin dejar apps en plomo), reduce el brillo y cambia a una pantalla negra AMOLED con tus 6 apps esenciales y tu reproductor MP3."
            setTextColor(Color.parseColor("#BDBDBD"))
            textSize = 14f
            setLineSpacing(dp(3).toFloat(), 1f)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(16) }
        }
        card.addView(desc)

        val dontShowCb = CheckBox(this).apply {
            text = "No mostrar de nuevo"
            setTextColor(Color.parseColor("#D0D0D0"))
            textSize = 13.5f
            isChecked = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(20) }
        }
        card.addView(dontShowCb)

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val cancelBtn = TextView(this).apply {
            text = "Cancelar"
            setTextColor(Color.parseColor("#E0E0E0"))
            textSize = 15f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#2E2E2E"))
                cornerRadius = dp(22).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(10)
            }
            setOnClickListener {
                d.dismiss()
                finish()
            }
        }
        val okBtn = TextView(this).apply {
            text = "Aceptar"
            setTextColor(Color.WHITE)
            textSize = 15f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#2979FF"))
                cornerRadius = dp(22).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                if (dontShowCb.isChecked) {
                    Prefs.setSkipActivationDialog(this@MainActivity, true)
                }
                d.dismiss()
                startActivationTransition()
            }
        }
        btnRow.addView(cancelBtn)
        btnRow.addView(okBtn)
        card.addView(btnRow)

        d.setContentView(card)
        d.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout((resources.displayMetrics.widthPixels * 0.88).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        activationDialog = d
        d.show()
    }

    // ==================== 2. XIAOMI ACTIVATION TRANSITION ====================

    private fun buildActivatingView(): LinearLayout {
        val v = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(Color.BLACK)
            setPadding(dp(28), dp(56), dp(28), dp(36))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            visibility = View.GONE
        }

        ringView = XiaomiRingView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(220), dp(220)).apply {
                bottomMargin = dp(32)
            }
        }
        v.addView(ringView)

        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(28) }
        }
        val bolt = ImageView(this).apply {
            setImageResource(R.drawable.ic_xiaomi_bolt)
            layoutParams = LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(8) }
        }
        val heading = TextView(this).apply {
            text = "Activando el Ahorro de batería extremo..."
            setTextColor(Color.WHITE)
            textSize = 15.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        titleRow.addView(bolt)
        titleRow.addView(heading)
        v.addView(titleRow)

        val steps = listOf(
            "Restringiendo actividades con consumo de energía",
            "Restringir actividad en segundo plano",
            "Reduciendo brillo de la pantalla",
            "Cambiando al Modo oscuro"
        )
        stepIcons.clear()
        stepLabels.clear()

        val listBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        for (labelText in steps) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(4), dp(10), dp(4), dp(10))
            }
            val icon = TextView(this).apply {
                text = ""
                gravity = Gravity.CENTER
                textSize = 12f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                layoutParams = LinearLayout.LayoutParams(dp(22), dp(22)).apply { marginEnd = dp(14) }
            }
            val tv = TextView(this).apply {
                text = labelText
                setTextColor(Color.parseColor("#757575"))
                textSize = 14f
            }
            row.addView(icon)
            row.addView(tv)
            listBox.addView(row)
            stepIcons += icon
            stepLabels += tv
        }
        v.addView(listBox)
        return v
    }

    private fun estimateBatteryRemaining(): String {
        val bm = getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val pct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).coerceIn(1, 100)
        // Extreme battery saver on Galaxy S20 FE ~0.48 hours per 1% (~48h full)
        val totalMinutes = (pct * 29).coerceAtLeast(15)
        val hours = totalMinutes / 60
        val mins = totalMinutes % 60
        return "${hours} h ${mins} min"
    }

    private fun setStepState(index: Int, state: Int) {
        // state: 0 = pending, 1 = active, 2 = done (blue check)
        val icon = stepIcons.getOrNull(index) ?: return
        val label = stepLabels.getOrNull(index) ?: return
        when (state) {
            0 -> {
                icon.text = ""
                icon.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.TRANSPARENT)
                    setStroke(dp(1), Color.parseColor("#555555"))
                }
                label.setTextColor(Color.parseColor("#757575"))
            }
            1 -> {
                icon.text = "•"
                icon.setTextColor(Color.parseColor("#2979FF"))
                icon.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor("#1A2979FF"))
                    setStroke(dp(1), Color.parseColor("#2979FF"))
                }
                label.setTextColor(Color.WHITE)
            }
            2 -> {
                icon.text = "✓"
                icon.setTextColor(Color.WHITE)
                icon.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor("#2979FF"))
                }
                label.setTextColor(Color.parseColor("#E0E0E0"))
            }
        }
    }

    private fun startActivationTransition() {
        if (transitionRunning) return
        transitionRunning = true
        showOnly(activatingView)

        ringView.estimatedText = estimateBatteryRemaining()
        ringView.progress = 0.05f
        for (i in 0..3) setStepState(i, 0)

        val shizukuReady = ShellClient.status(this) == ShellClient.Status.READY
        if (shizukuReady) {
            ShellClient.connect(this, timeoutMs = 4500L) { svc ->
                runActivationSteps(svc?.let { Sh(it, applicationContext) })
            }
        } else {
            runActivationSteps(null)
        }
    }

    private fun runActivationSteps(sh: Sh?) {
        worker.execute {
            val minStepMs = 360L

            fun runStep(idx: Int, targetProgress: Float, block: () -> Unit) {
                runOnUiThread { setStepState(idx, 1) }
                val t0 = System.currentTimeMillis()
                runCatching { block() }
                val wait = (minStepMs - (System.currentTimeMillis() - t0)).coerceAtLeast(0L)
                if (wait > 0) runCatching { Thread.sleep(wait) }
                runOnUiThread {
                    setStepState(idx, 2)
                    ringView.progress = targetProgress
                }
            }

            runStep(0, 0.25f) { Engine.activateStep1PowerActivities(applicationContext, sh) }
            runStep(1, 0.55f) { Engine.activateStep2Background(applicationContext, sh) }
            runStep(2, 0.80f) {
                Engine.activateStep3Brightness(applicationContext, sh)
                runOnUiThread { applyWindowBrightness(0.14f) }
            }
            runStep(3, 1.0f) { Engine.activateStep4DarkMode(applicationContext, sh) }

            runCatching { Thread.sleep(280L) }
            runOnUiThread {
                transitionRunning = false
                showHomeScreen()
                if (sh == null) {
                    toast("Modo visual activo · Inicia Shizuku para corte profundo")
                }
            }
        }
    }

    private fun applyWindowBrightness(level: Float) {
        runCatching {
            val lp = window.attributes
            lp.screenBrightness = level
            window.attributes = lp
        }
    }

    // ==================== 3. AMOLED HOME SCREEN (MOCKUP 1:1) ====================

    private fun buildAmoleHomeView(): LinearLayout {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            visibility = View.GONE
        }

        // Top Bar: Exit icon (top-left) + Edit icon (top-right)
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(8))
        }
        val exitBtn = ImageView(this).apply {
            setImageResource(R.drawable.ic_xiaomi_exit)
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = "Salir"
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
            setOnClickListener { startDeactivationTransition() }
        }
        val topSpacer = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(0, dp(1), 1f)
        }
        val editBtn = ImageView(this).apply {
            setImageResource(R.drawable.ic_xiaomi_edit)
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = "Editar apps"
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
            setOnClickListener { openAppPicker() }
        }
        topBar.addView(exitBtn)
        topBar.addView(topSpacer)
        topBar.addView(editBtn)
        root.addView(topBar)

        // Upper Section: Dark Translucent MP3 Player Card
        mp3Card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_mp3_card)
            setPadding(dp(20), dp(18), dp(20), dp(16))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = dp(20)
                marginEnd = dp(20)
                topMargin = dp(10)
            }
        }

        // Card Top Row: Title + Artist (left) and "..." menu button (right)
        val cardHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                if (!hasAudioPermission()) {
                    requestAudioPermission()
                } else {
                    openMoreMenuSheet(initialTab = 0)
                }
            }
        }
        mp3TitleTv = TextView(this).apply {
            text = "Buscando tus MP3..."
            setTextColor(Color.WHITE)
            textSize = 18f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
        }
        mp3ArtistTv = TextView(this).apply {
            text = "Biblioteca local"
            setTextColor(Color.parseColor("#B0B0B0"))
            textSize = 13f
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(2) }
        }
        titleCol.addView(mp3TitleTv)
        titleCol.addView(mp3ArtistTv)

        val moreBtn = ImageView(this).apply {
            setImageResource(R.drawable.ic_mp3_more)
            scaleType = ImageView.ScaleType.CENTER
            contentDescription = "Menú"
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40))
            setOnClickListener { openMoreMenuSheet(initialTab = 0) }
        }
        cardHeader.addView(titleCol)
        cardHeader.addView(moreBtn)
        mp3Card.addView(cardHeader)

        // Timestamps row above SeekBar
        val timeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(18) }
        }
        mp3PosTv = TextView(this).apply {
            text = "0:00"
            setTextColor(Color.parseColor("#C8C8C8"))
            textSize = 11.5f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        mp3DurTv = TextView(this).apply {
            text = "0:00"
            setTextColor(Color.parseColor("#C8C8C8"))
            textSize = 11.5f
            gravity = Gravity.END
        }
        timeRow.addView(mp3PosTv)
        timeRow.addView(mp3DurTv)
        mp3Card.addView(timeRow)

        // Slim SeekBar
        mp3SeekBar = SeekBar(this).apply {
            progressDrawable = getDrawable(R.drawable.seekbar_mp3_progress)
            thumb = getDrawable(R.drawable.seekbar_mp3_thumb)
            splitTrack = false
            setPadding(dp(4), dp(6), dp(4), dp(6))
            max = 1000
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(2) }
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser && Mp3State.durationMs > 0) {
                        val ms = ((progress.toLong() * Mp3State.durationMs) / 1000L).toInt()
                        mp3PosTv.text = Mp3Repository.formatTime(ms)
                    }
                }
                override fun onStartTrackingTouch(sb: SeekBar?) { isScrubbing = true }
                override fun onStopTrackingTouch(sb: SeekBar?) {
                    isScrubbing = false
                    if (Mp3State.durationMs > 0) {
                        val ms = (((sb?.progress ?: 0).toLong() * Mp3State.durationMs) / 1000L).toInt()
                        val i = Intent(this@MainActivity, MusicService::class.java).apply {
                            action = MusicService.ACTION_SEEK
                            putExtra(MusicService.EXTRA_POSITION, ms)
                        }
                        this@MainActivity.startService(i)
                    }
                }
            })
        }
        mp3Card.addView(mp3SeekBar)

        // Bottom Row: 5 evenly spaced white icons (Heart, <<, Play/Pause, >>, Volume)
        val controlsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(48)
            ).apply { topMargin = dp(10) }
        }

        fun makeCtrlIcon(resId: Int, desc: String, onClick: () -> Unit): ImageView {
            return ImageView(this).apply {
                setImageResource(resId)
                scaleType = ImageView.ScaleType.CENTER
                contentDescription = desc
                layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f)
                setOnClickListener { onClick() }
            }
        }

        mp3HeartBtn = makeCtrlIcon(R.drawable.ic_mp3_heart_outline, "Favorito") {
            val cur = Mp3State.currentTrack()
            if (cur == null) {
                toast("Reproduce una canción primero")
            } else {
                val nowFav = Mp3Prefs.toggleFavorite(this, cur.uri.toString())
                updateMp3Card()
                toast(if (nowFav) "Agregada a favoritos" else "Quitada de favoritos")
            }
        }
        val prevBtn = makeCtrlIcon(R.drawable.ic_mp3_prev_double, "Anterior") {
            if (!ensureMp3Ready()) return@makeCtrlIcon
            MusicService.sendAction(this, MusicService.ACTION_PREV, startForegroundIfNeeded = true)
        }
        mp3PlayBtn = makeCtrlIcon(R.drawable.ic_mp3_play_large, "Reproducir o pausar") {
            if (!ensureMp3Ready()) return@makeCtrlIcon
            MusicService.sendAction(this, MusicService.ACTION_TOGGLE, startForegroundIfNeeded = true)
        }
        val nextBtn = makeCtrlIcon(R.drawable.ic_mp3_next_double, "Siguiente") {
            if (!ensureMp3Ready()) return@makeCtrlIcon
            MusicService.sendAction(this, MusicService.ACTION_NEXT, startForegroundIfNeeded = true)
        }
        val volBtn = makeCtrlIcon(R.drawable.ic_mp3_volume, "Volumen") {
            showVolumePopup()
        }

        controlsRow.addView(mp3HeartBtn)
        controlsRow.addView(prevBtn)
        controlsRow.addView(mp3PlayBtn)
        controlsRow.addView(nextBtn)
        controlsRow.addView(volBtn)
        mp3Card.addView(controlsRow)
        root.addView(mp3Card)

        // Middle Space: Clean generous black breathing room
        val midSpacer = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        root.addView(midSpacer)

        // Lower Section: 3-column x 2-row "+ Añadir" App Grid (6 slots)
        val gridContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), dp(34))
        }
        slotsRow1 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(22) }
        }
        slotsRow2 = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        gridContainer.addView(slotsRow1)
        gridContainer.addView(slotsRow2)
        root.addView(gridContainer)

        return root
    }

    private fun refreshAppGrid() {
        val chosen = Prefs.homeSlots(this).take(6)
        slotsRow1.removeAllViews()
        slotsRow2.removeAllViews()

        for (i in 0 until 6) {
            val pkg = chosen.getOrNull(i)
            val app = if (pkg != null) Apps.loadAppItem(this, pkg) else null
            val slotView = buildAppSlotView(app)
            if (i < 3) slotsRow1.addView(slotView) else slotsRow2.addView(slotView)
        }
    }

    private fun buildAppSlotView(app: AppItem?): LinearLayout {
        val cell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val square = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(68), dp(68))
            setBackgroundResource(R.drawable.bg_app_slot)
        }

        if (app != null) {
            val iv = ImageView(this).apply {
                layoutParams = FrameLayout.LayoutParams(dp(44), dp(44), Gravity.CENTER)
                scaleType = ImageView.ScaleType.FIT_CENTER
                app.icon?.let { setImageDrawable(it) }
            }
            square.addView(iv)
            cell.setOnClickListener {
                val launch = packageManager.getLaunchIntentForPackage(app.pkg)
                if (launch != null) {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { startActivity(launch) }.onFailure { toast("No se pudo abrir ${app.label}") }
                } else {
                    toast("No se pudo abrir ${app.label}")
                }
            }
            cell.setOnLongClickListener {
                openAppPicker()
                true
            }
        } else {
            val plus = ImageView(this).apply {
                setImageResource(R.drawable.ic_slot_plus)
                scaleType = ImageView.ScaleType.CENTER
                layoutParams = FrameLayout.LayoutParams(dp(28), dp(28), Gravity.CENTER)
            }
            square.addView(plus)
            cell.setOnClickListener { openAppPicker() }
        }

        val label = TextView(this).apply {
            text = app?.label ?: "Añadir"
            setTextColor(if (app != null) Color.WHITE else Color.parseColor("#E0E0E0"))
            textSize = 12.5f
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(8)
                marginStart = dp(4)
                marginEnd = dp(4)
            }
        }

        cell.addView(square)
        cell.addView(label)
        return cell
    }

    private fun openAppPicker() {
        startActivityForResult(Intent(this, AppPickerActivity::class.java), REQ_PICK_APPS)
    }

    // ==================== MP3 AUTO-SCANNER & CONTROLS ====================

    private fun hasAudioPermission(): Boolean {
        val perm = if (Build.VERSION.SDK_INT >= 33) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED
    }

    private fun requestAudioPermission() {
        val perm = if (Build.VERSION.SDK_INT >= 33) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        requestPermissions(arrayOf(perm), REQ_AUDIO_PERM)
    }

    private fun ensureMp3Ready(): Boolean {
        if (!hasAudioPermission()) {
            requestAudioPermission()
            return false
        }
        if (Mp3State.queue.isEmpty()) {
            scanMp3LibraryAsync(silent = false)
            return false
        }
        return true
    }

    private fun scanMp3LibraryAsync(silent: Boolean, onDone: ((Int) -> Unit)? = null) {
        if (!hasAudioPermission()) {
            updateMp3Card()
            onDone?.invoke(0)
            return
        }
        worker.execute {
            val tracks = Mp3Repository.loadAll(applicationContext)
            Mp3State.queue = tracks
            if (tracks.isNotEmpty() && Mp3State.index !in tracks.indices) {
                val lastUri = Mp3Prefs.lastUri(applicationContext)
                val idx = if (lastUri != null) {
                    tracks.indexOfFirst { it.uri.toString() == lastUri }.takeIf { it >= 0 } ?: 0
                } else 0
                Mp3State.index = idx
                Mp3State.currentTitle = tracks[idx].title
                Mp3State.currentArtist = tracks[idx].artist
                Mp3State.durationMs = tracks[idx].durationMs.toInt().coerceAtLeast(0)
                if (!Mp3State.isPlaying) {
                    Mp3State.positionMs = if (lastUri == tracks[idx].uri.toString()) Mp3Prefs.lastPositionMs(applicationContext) else 0
                }
            }
            runOnUiThread {
                updateMp3Card()
                if (!silent) {
                    toast(if (tracks.isEmpty()) "No se encontraron MP3 en el celular" else "${tracks.size} MP3 encontrados")
                }
                onDone?.invoke(tracks.size)
            }
        }
    }

    private fun updateMp3Card() {
        if (!hasAudioPermission()) {
            mp3TitleTv.text = "Permiso de audio requerido"
            mp3ArtistTv.text = "Toca para dar permiso y buscar tus MP3"
            mp3PosTv.text = "0:00"
            mp3DurTv.text = "0:00"
            mp3SeekBar.progress = 0
            mp3PlayBtn.setImageResource(R.drawable.ic_mp3_play_large)
            mp3HeartBtn.setImageResource(R.drawable.ic_mp3_heart_outline)
            return
        }

        val track = Mp3State.currentTrack()
        val title = Mp3State.currentTitle.ifBlank { track?.title ?: Mp3Prefs.lastTitle(this) }
        val artist = Mp3State.currentArtist.ifBlank { track?.artist ?: Mp3Prefs.lastArtist(this) }

        if (title.isBlank() && Mp3State.queue.isEmpty()) {
            mp3TitleTv.text = "Sin MP3 encontrados"
            mp3ArtistTv.text = "Toca ... para re-escanear tu biblioteca"
        } else {
            mp3TitleTv.text = title.ifBlank { "Reproductor MP3" }
            mp3ArtistTv.text = artist.ifBlank { "Biblioteca local" }
        }

        val dur = Mp3State.durationMs.coerceAtLeast(track?.durationMs?.toInt() ?: 0)
        val pos = Mp3State.positionMs.coerceIn(0, dur.coerceAtLeast(1))
        if (!isScrubbing) {
            mp3PosTv.text = Mp3Repository.formatTime(pos)
            mp3DurTv.text = Mp3Repository.formatTime(dur)
            mp3SeekBar.progress = if (dur > 0) ((pos.toLong() * 1000L) / dur).toInt().coerceIn(0, 1000) else 0
        }

        mp3PlayBtn.setImageResource(
            if (Mp3State.isPlaying) R.drawable.ic_mp3_pause_large else R.drawable.ic_mp3_play_large
        )
        val isFav = track != null && Mp3Prefs.isFavorite(this, track.uri.toString())
        mp3HeartBtn.setImageResource(
            if (isFav) R.drawable.ic_mp3_heart_filled else R.drawable.ic_mp3_heart_outline
        )
    }

    private fun showVolumePopup() {
        val am = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val curVol = am.getStreamVolume(AudioManager.STREAM_MUSIC)

        val d = Dialog(this)
        d.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(20), dp(22), dp(20))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#1E1E1E"))
                cornerRadius = dp(20).toFloat()
            }
        }
        val volTitle = TextView(this).apply {
            text = "Volumen multimedia (${(curVol * 100) / maxVol}%)"
            setTextColor(Color.WHITE)
            textSize = 15f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val volSeek = SeekBar(this).apply {
            max = maxVol
            progress = curVol
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10); bottomMargin = dp(16) }
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser) {
                        am.setStreamVolume(AudioManager.STREAM_MUSIC, progress, 0)
                        volTitle.text = "Volumen multimedia (${(progress * 100) / maxVol}%)"
                    }
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }

        val curBoost = Mp3Prefs.boostPercent(this)
        val boostTitle = TextView(this).apply {
            text = "Refuerzo de audio (${curBoost}%)"
            setTextColor(Color.parseColor("#CCCCCC"))
            textSize = 13.5f
        }
        val boostSeek = SeekBar(this).apply {
            max = 50
            progress = (curBoost - 100).coerceIn(0, 50)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    val pct = 100 + progress
                    boostTitle.text = "Refuerzo de audio (${pct}%)"
                    if (fromUser) {
                        val i = Intent(this@MainActivity, MusicService::class.java).apply {
                            action = MusicService.ACTION_BOOST
                            putExtra(MusicService.EXTRA_BOOST, pct)
                        }
                        startService(i)
                    }
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }

        box.addView(volTitle)
        box.addView(volSeek)
        box.addView(boostTitle)
        box.addView(boostSeek)

        d.setContentView(box)
        d.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout((resources.displayMetrics.widthPixels * 0.86).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        d.show()
    }

    // ==================== "..." BOTTOM SHEET: BIBLIOTECA MP3 & RESCATE ====================

    private fun openMoreMenuSheet(initialTab: Int) {
        val d = Dialog(this)
        d.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val sheet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(18))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#181818"))
                cornerRadii = floatArrayOf(dp(22).toFloat(), dp(22).toFloat(), dp(22).toFloat(), dp(22).toFloat(), 0f, 0f, 0f, 0f)
            }
        }

        // Tabs row: Biblioteca MP3 | Ajustes y rescate
        val tabsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(14) }
        }
        val tabLib = TextView(this).apply {
            text = "Biblioteca MP3"
            textSize = 14f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(8)
            }
        }
        val tabTools = TextView(this).apply {
            text = "Ajustes y rescate"
            textSize = 14f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        tabsRow.addView(tabLib)
        tabsRow.addView(tabTools)
        sheet.addView(tabsRow)

        val contentHolder = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                (resources.displayMetrics.heightPixels * 0.58).toInt()
            )
        }
        sheet.addView(contentHolder)

        // --- Panel 0: Biblioteca MP3 ---
        val libPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        var onlyFavorites = false
        var searchQuery = ""
        var shownTracks: List<Mp3Track> = Mp3State.queue

        val searchEt = EditText(this).apply {
            hint = "Buscar canción o artista..."
            setHintTextColor(Color.parseColor("#888888"))
            setTextColor(Color.WHITE)
            textSize = 14f
            isSingleLine = true
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#242424"))
                cornerRadius = dp(16).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }
        libPanel.addView(searchEt)

        val filterRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
        }

        fun makeChip(label: String): TextView = TextView(this).apply {
            text = label
            textSize = 12.5f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(8) }
        }

        val chipAll = makeChip("Todas (${Mp3State.queue.size})")
        val chipFav = makeChip("Favoritos ♥")
        val chipRescan = makeChip("Re-escanear").apply {
            setTextColor(Color.parseColor("#90CAF9"))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#1E2A38"))
                cornerRadius = dp(14).toFloat()
            }
        }
        filterRow.addView(chipAll)
        filterRow.addView(chipFav)
        filterRow.addView(chipRescan)
        libPanel.addView(filterRow)

        val listView = ListView(this).apply {
            divider = ColorDrawable(Color.parseColor("#262626"))
            dividerHeight = dp(1)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }
        val listAdapter = object : BaseAdapter() {
            override fun getCount(): Int = shownTracks.size
            override fun getItem(pos: Int): Any = shownTracks[pos]
            override fun getItemId(pos: Int): Long = shownTracks[pos].id

            override fun getView(pos: Int, convertView: View?, parent: ViewGroup?): View {
                val track = shownTracks[pos]
                val isCur = Mp3State.currentTrack()?.uri == track.uri
                val isFav = Mp3Prefs.isFavorite(this@MainActivity, track.uri.toString())

                val row = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(6), dp(10), dp(6), dp(10))
                }
                val col = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                val t = TextView(this@MainActivity).apply {
                    text = (if (isCur && Mp3State.isPlaying) "▶ " else "") + track.title
                    setTextColor(if (isCur) Color.parseColor("#64B5F6") else Color.WHITE)
                    textSize = 14.5f
                    typeface = Typeface.create(Typeface.DEFAULT, if (isCur) Typeface.BOLD else Typeface.NORMAL)
                    isSingleLine = true
                    ellipsize = TextUtils.TruncateAt.END
                }
                val sub = TextView(this@MainActivity).apply {
                    text = track.artist + " · " + Mp3Repository.formatTime(track.durationMs.toInt())
                    setTextColor(Color.parseColor("#9E9E9E"))
                    textSize = 12f
                    isSingleLine = true
                    ellipsize = TextUtils.TruncateAt.END
                }
                col.addView(t)
                col.addView(sub)

                val heart = ImageView(this@MainActivity).apply {
                    setImageResource(if (isFav) R.drawable.ic_mp3_heart_filled else R.drawable.ic_mp3_heart_outline)
                    layoutParams = LinearLayout.LayoutParams(dp(36), dp(36))
                    scaleType = ImageView.ScaleType.CENTER
                    setOnClickListener {
                        Mp3Prefs.toggleFavorite(this@MainActivity, track.uri.toString())
                        updateMp3Card()
                        notifyDataSetChanged()
                    }
                }
                row.addView(col)
                row.addView(heart)
                return row
            }
        }
        listView.adapter = listAdapter

        fun updateLibFilter() {
            val favs = Mp3Prefs.favorites(this)
            val q = Mp3Repository.normalize(searchQuery)
            shownTracks = Mp3State.queue.filter { tr ->
                val okFav = !onlyFavorites || tr.uri.toString() in favs
                val okQ = q.isEmpty() || Mp3Repository.normalize(tr.title).contains(q) || Mp3Repository.normalize(tr.artist).contains(q)
                okFav && okQ
            }
            chipAll.text = "Todas (${Mp3State.queue.size})"
            chipAll.setTextColor(if (!onlyFavorites) Color.WHITE else Color.parseColor("#AAAAAA"))
            chipAll.background = GradientDrawable().apply {
                setColor(if (!onlyFavorites) Color.parseColor("#2979FF") else Color.parseColor("#262626"))
                cornerRadius = dp(14).toFloat()
            }
            chipFav.setTextColor(if (onlyFavorites) Color.WHITE else Color.parseColor("#AAAAAA"))
            chipFav.background = GradientDrawable().apply {
                setColor(if (onlyFavorites) Color.parseColor("#FF4D6D") else Color.parseColor("#262626"))
                cornerRadius = dp(14).toFloat()
            }
            listAdapter.notifyDataSetChanged()
        }

        chipAll.setOnClickListener { onlyFavorites = false; updateLibFilter() }
        chipFav.setOnClickListener { onlyFavorites = true; updateLibFilter() }
        chipRescan.setOnClickListener {
            if (!hasAudioPermission()) {
                d.dismiss()
                requestAudioPermission()
            } else {
                scanMp3LibraryAsync(silent = false) { updateLibFilter() }
            }
        }
        searchEt.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                searchQuery = s?.toString()?.trim().orEmpty()
                updateLibFilter()
            }
        })
        listView.setOnItemClickListener { _, _, position, _ ->
            val track = shownTracks.getOrNull(position) ?: return@setOnItemClickListener
            val idxInQueue = Mp3State.queue.indexOfFirst { it.uri == track.uri }
            if (idxInQueue >= 0) {
                val i = Intent(this, MusicService::class.java).apply {
                    action = MusicService.ACTION_PLAY_INDEX
                    putExtra(MusicService.EXTRA_INDEX, idxInQueue)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(i) else startService(i)
                d.dismiss()
            }
        }
        libPanel.addView(listView)
        updateLibFilter()

        // --- Panel 1: Ajustes y rescate ---
        val toolsScroll = ScrollView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        val toolsPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(2), dp(4), dp(2), dp(12))
        }

        // Shizuku status badge
        val shStatus = ShellClient.status(this)
        val statusText = when (shStatus) {
            ShellClient.Status.READY -> "● Shizuku conectado y listo"
            ShellClient.Status.NO_PERMISSION -> "● Shizuku en ejecución (falta permiso)"
            ShellClient.Status.NOT_RUNNING -> "● Shizuku no iniciado"
            ShellClient.Status.NOT_INSTALLED -> "● Shizuku no instalado"
        }
        val statusColor = when (shStatus) {
            ShellClient.Status.READY -> "#3DDC84"
            ShellClient.Status.NO_PERMISSION -> "#FFB300"
            else -> "#FF5252"
        }
        val shCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#242424"))
                cornerRadius = dp(16).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }
        shCard.addView(TextView(this).apply {
            text = statusText
            setTextColor(Color.parseColor(statusColor))
            textSize = 14f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        })
        if (shStatus != ShellClient.Status.READY) {
            val shBtn = TextView(this).apply {
                text = if (shStatus == ShellClient.Status.NO_PERMISSION) "Dar permiso a Shizuku" else "Abrir Shizuku"
                setTextColor(Color.WHITE)
                textSize = 13.5f
                gravity = Gravity.CENTER
                setPadding(dp(14), dp(9), dp(14), dp(9))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#333333"))
                    cornerRadius = dp(12).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(10) }
                setOnClickListener {
                    d.dismiss()
                    if (shStatus == ShellClient.Status.NO_PERMISSION) {
                        runCatching { Shizuku.requestPermission(1) }
                    } else {
                        checkShizuku()
                    }
                }
            }
            shCard.addView(shBtn)
        }
        toolsPanel.addView(shCard)

        // Emergency rescue button: DESBLOQUEAR APPS EN PLOMO (TODAS)
        val unlockBtn = TextView(this).apply {
            text = "DESBLOQUEAR APPS EN PLOMO (TODAS)"
            setTextColor(Color.WHITE)
            textSize = 14f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#2979FF"))
                cornerRadius = dp(16).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
            setOnClickListener {
                d.dismiss()
                runUnlockAllGreyApps()
            }
        }
        toolsPanel.addView(unlockBtn)

        // Reset "No mostrar de nuevo" option
        val resetDialogBtn = TextView(this).apply {
            text = if (Prefs.skipActivationDialog(this@MainActivity)) {
                "Volver a mostrar aviso al activar"
            } else {
                "Aviso al activar: activado"
            }
            setTextColor(Color.WHITE)
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#242424"))
                cornerRadius = dp(14).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(10) }
            setOnClickListener {
                Prefs.setSkipActivationDialog(this@MainActivity, false)
                toast("El aviso volverá a mostrarse al activar")
                d.dismiss()
            }
        }
        toolsPanel.addView(resetDialogBtn)

        // View log button
        val logBtn = TextView(this).apply {
            text = "Ver registro de acciones"
            setTextColor(Color.parseColor("#BDBDBD"))
            textSize = 13.5f
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#1F1F1F"))
                cornerRadius = dp(14).toFloat()
            }
            setOnClickListener {
                d.dismiss()
                val logText = Engine.readLog(this@MainActivity).ifBlank { "Sin registros aún." }
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("Registro")
                    .setMessage(logText.takeLast(4000))
                    .setPositiveButton("Cerrar", null)
                    .setNeutralButton("Limpiar") { _, _ -> Engine.clearLog(this@MainActivity); toast("Registro limpiado") }
                    .show()
            }
        }
        toolsPanel.addView(logBtn)

        toolsScroll.addView(toolsPanel)

        contentHolder.addView(libPanel)
        contentHolder.addView(toolsScroll)

        fun selectTab(idx: Int) {
            libPanel.visibility = if (idx == 0) View.VISIBLE else View.GONE
            toolsScroll.visibility = if (idx == 1) View.VISIBLE else View.GONE
            tabLib.setTextColor(if (idx == 0) Color.WHITE else Color.parseColor("#9E9E9E"))
            tabLib.background = GradientDrawable().apply {
                setColor(if (idx == 0) Color.parseColor("#2E2E2E") else Color.TRANSPARENT)
                cornerRadius = dp(14).toFloat()
            }
            tabTools.setTextColor(if (idx == 1) Color.WHITE else Color.parseColor("#9E9E9E"))
            tabTools.background = GradientDrawable().apply {
                setColor(if (idx == 1) Color.parseColor("#2E2E2E") else Color.TRANSPARENT)
                cornerRadius = dp(14).toFloat()
            }
        }
        tabLib.setOnClickListener { selectTab(0) }
        tabTools.setOnClickListener { selectTab(1) }
        selectTab(initialTab)

        d.setContentView(sheet)
        d.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setGravity(Gravity.BOTTOM)
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        d.show()
    }

    private fun runUnlockAllGreyApps() {
        var report: UnlockReport? = null
        runWithShell(
            title = "Desbloqueando apps en plomo…",
            action = { sh -> report = Engine.unlockAllGreyApps(applicationContext, sh) },
            after = {
                val r = report
                if (r == null) {
                    toast("No se pudo completar el desbloqueo.")
                } else if (r.stillBlocked.isEmpty()) {
                    toast(if (r.unlockedCount > 0) "Listo: ${r.unlockedCount} apps desbloqueadas" else "Listo: no hay apps en plomo")
                } else {
                    alert(
                        "Resultado del desbloqueo",
                        "Desbloqueadas: ${r.unlockedCount}.\nSiguen bloqueadas: ${r.stillBlocked.joinToString()}"
                    )
                }
            }
        )
    }

    // ==================== 4. XIAOMI DEACTIVATION TRANSITION ====================

    private fun buildDeactivatingView(): LinearLayout {
        val v = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.BLACK)
            setPadding(dp(32), dp(32), dp(32), dp(32))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            visibility = View.GONE
        }

        val redCircle = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(84), dp(84)).apply { bottomMargin = dp(24) }
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#E53935"))
            }
        }
        val powerIcon = ImageView(this).apply {
            setImageResource(R.drawable.ic_xiaomi_power_off)
            scaleType = ImageView.ScaleType.CENTER
            layoutParams = FrameLayout.LayoutParams(dp(38), dp(38), Gravity.CENTER)
        }
        redCircle.addView(powerIcon)
        v.addView(redCircle)

        val msg = TextView(this).apply {
            text = "Desactivando el Ahorro de batería extremo..."
            setTextColor(Color.WHITE)
            textSize = 16f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            gravity = Gravity.CENTER
        }
        v.addView(msg)
        return v
    }

    private fun startDeactivationTransition() {
        if (transitionRunning) return
        transitionRunning = true
        showOnly(deactivatingView)

        val shizukuReady = ShellClient.status(this) == ShellClient.Status.READY
        if (shizukuReady) {
            ShellClient.connect(this, timeoutMs = 4500L) { svc ->
                finishDeactivation(svc?.let { Sh(it, applicationContext) })
            }
        } else {
            finishDeactivation(null)
        }
    }

    private fun finishDeactivation(sh: Sh?) {
        worker.execute {
            val t0 = System.currentTimeMillis()
            runCatching { Engine.restoreAll(applicationContext, sh) }
            val wait = (750L - (System.currentTimeMillis() - t0)).coerceAtLeast(0L)
            if (wait > 0) runCatching { Thread.sleep(wait) }
            runOnUiThread {
                applyWindowBrightness(-1f) // restore system brightness
                transitionRunning = false
                toast("Ahorro de batería extremo desactivado")
                finish()
            }
        }
    }
}
