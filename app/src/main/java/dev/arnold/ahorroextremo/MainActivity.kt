package dev.arnold.ahorroextremo

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import rikka.shizuku.Shizuku

/** Main container with 3 bottom tabs: Ahorro (1-tap safe ON/OFF + unlock), Zzz / Apps, and MP3. */
class MainActivity : BaseActivity() {
    companion object {
        const val EXTRA_OPEN_TAB = "open_tab"
        const val TAB_AHORRO = 0
        const val TAB_ZZZ = 1
        const val TAB_MP3 = 2
    }

    private lateinit var contentFrame: FrameLayout
    private lateinit var ahorroView: View
    private lateinit var zzzTab: ZzzTab
    private lateinit var mp3Tab: Mp3Tab
    private lateinit var tabButtons: List<Button>
    private var currentTab = TAB_AHORRO

    // Ahorro tab views
    private lateinit var statusText: TextView
    private lateinit var shizukuButton: Button
    private lateinit var modeCard: LinearLayout
    private lateinit var modeBannerText: TextView
    private lateinit var modeSubText: TextView
    private lateinit var toggleModeButton: Button
    private lateinit var blackScreenButton: Button
    private lateinit var unlockGreyButton: Button
    private lateinit var strongFreezeSwitch: Switch
    private lateinit var busyText: TextView
    private lateinit var appsBox: LinearLayout
    private lateinit var countText: TextView
    private lateinit var logText: TextView
    private val switches = HashMap<String, Switch>()

    private val permissionListener = Shizuku.OnRequestPermissionResultListener { _, _ ->
        runOnUiThread { refreshAll() }
    }
    private val binderListener = Shizuku.OnBinderReceivedListener {
        runOnUiThread { refreshAll() }
    }
    private val deadListener = Shizuku.OnBinderDeadListener {
        runOnUiThread { refreshAll() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
        }

        contentFrame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }

        ahorroView = buildAhorroView()
        zzzTab = ZzzTab(this)
        mp3Tab = Mp3Tab(this)

        contentFrame.addView(ahorroView)
        contentFrame.addView(zzzTab.view)
        contentFrame.addView(mp3Tab.view)

        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.rgb(13, 14, 24))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(56)
            )
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }

        val btnAhorro = makeTabButton("Ahorro") { switchTab(TAB_AHORRO) }
        val btnZzz = makeTabButton("Zzz / Apps") { switchTab(TAB_ZZZ) }
        val btnMp3 = makeTabButton("MP3") { switchTab(TAB_MP3) }
        tabButtons = listOf(btnAhorro, btnZzz, btnMp3)
        tabButtons.forEach { bottomBar.addView(it) }

        root.addView(contentFrame)
        root.addView(View(this).apply {
            setBackgroundColor(Color.rgb(40, 42, 60))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(1)
            )
        })
        root.addView(bottomBar)
        setContentView(root)

        Shizuku.addBinderReceivedListenerSticky(binderListener)
        Shizuku.addBinderDeadListener(deadListener)
        Shizuku.addRequestPermissionResultListener(permissionListener)

        loadApps()
        val initialTab = intent?.getIntExtra(EXTRA_OPEN_TAB, TAB_AHORRO) ?: TAB_AHORRO
        switchTab(initialTab)
    }

    private fun makeTabButton(label: String, onClick: () -> Unit): Button =
        Button(this).apply {
            text = label
            isAllCaps = false
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setBackgroundColor(Color.TRANSPARENT)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            setOnClickListener { onClick() }
        }

    fun switchTab(index: Int) {
        currentTab = index.coerceIn(0, 2)
        ahorroView.visibility = if (currentTab == TAB_AHORRO) View.VISIBLE else View.GONE
        zzzTab.view.visibility = if (currentTab == TAB_ZZZ) View.VISIBLE else View.GONE
        mp3Tab.view.visibility = if (currentTab == TAB_MP3) View.VISIBLE else View.GONE

        tabButtons.forEachIndexed { i, b ->
            if (i == currentTab) {
                b.setTextColor(Color.rgb(61, 220, 132))
                b.setBackgroundColor(Color.rgb(24, 28, 40))
            } else {
                b.setTextColor(Color.rgb(160, 165, 180))
                b.setBackgroundColor(Color.TRANSPARENT)
            }
        }

        when (currentTab) {
            TAB_AHORRO -> refresh()
            TAB_ZZZ -> zzzTab.onSelected()
            TAB_MP3 -> mp3Tab.onSelected()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.hasExtra(EXTRA_OPEN_TAB)) {
            switchTab(intent.getIntExtra(EXTRA_OPEN_TAB, TAB_AHORRO))
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        mp3Tab.onPermissionsResult(requestCode, permissions, grantResults)
    }

    override fun onResume() {
        super.onResume()
        refreshAll()
        mp3Tab.onResume()
    }

    override fun onPause() {
        mp3Tab.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        Shizuku.removeBinderReceivedListener(binderListener)
        Shizuku.removeBinderDeadListener(deadListener)
        Shizuku.removeRequestPermissionResultListener(permissionListener)
        mp3Tab.onDestroy()
        super.onDestroy()
    }

    private fun refreshAll() {
        refresh()
        zzzTab.refreshStatus()
    }

    fun executeOnWorker(task: () -> Unit) {
        worker.execute(task)
    }

    // --- TAB 1: AHORRO ---

    private fun buildAhorroView(): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(30))
        }
        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.BLACK)
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            addView(col)
        }

        col.addView(text("Ahorro Extremo", 26f, Color.rgb(61, 220, 132), true))
        statusText = text("", 14f)
        col.addView(statusText)
        shizukuButton = button("Abrir Shizuku", Color.rgb(120, 90, 255), Color.WHITE, 46) { openShizuku() }
        col.addView(shizukuButton)

        // Top 1-tap status card
        modeCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.rgb(16, 20, 30))
            setPadding(dp(14), dp(14), dp(14), dp(14))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, dp(8), 0, dp(10)) }
        }
        modeBannerText = text("MODO NORMAL", 20f, Color.rgb(61, 220, 132), true)
        modeSubText = text("", 13f, Color.LTGRAY)
        toggleModeButton = button("ACTIVAR AHORRO", Color.rgb(61, 220, 132), Color.BLACK, 68) { toggleModeOneTap() }
        blackScreenButton = button("Pantalla negra (opcional)", Color.rgb(32, 36, 48), Color.WHITE, 46) { openMode() }

        modeCard.addView(modeBannerText)
        modeCard.addView(modeSubText)
        modeCard.addView(toggleModeButton)
        modeCard.addView(blackScreenButton)
        col.addView(modeCard)

        // Always-visible emergency unlock button
        unlockGreyButton = button("DESBLOQUEAR APPS EN PLOMO (TODAS)", Color.rgb(30, 136, 229), Color.WHITE, 60) {
            runUnlockAllGreyApps()
        }
        col.addView(unlockGreyButton)
        col.addView(
            text(
                "Devuelve a color todas tus apps pausadas o deshabilitadas aunque hayas reinstalado Ahorro Extremo. No toca apps del sistema.",
                12f, Color.GRAY
            )
        )

        busyText = text("", 15f, Color.rgb(255, 200, 0), true)
        col.addView(busyText)

        // Safe mode vs Strong mode switch
        strongFreezeSwitch = Switch(this).apply {
            text = "Modo fuerte: pausar/congelar íconos (puede dejar apps en plomo)"
            textSize = 13f
            setTextColor(Color.rgb(255, 200, 120))
            setPadding(0, dp(12), 0, dp(2))
            isChecked = Prefs.freezeAppsEnabled(this@MainActivity)
            setOnCheckedChangeListener { _, checked ->
                Prefs.setFreezeAppsEnabled(this@MainActivity, checked)
                refresh()
            }
        }
        col.addView(strongFreezeSwitch)
        col.addView(
            text(
                "Recomendado APAGADO (Modo seguro): cierra y restringe el 2° plano sin poner íconos en plomo, así puedes abrir cualquier app cuando la necesites.",
                12f, Color.GRAY
            )
        )

        col.addView(text("Tus apps", 20f, Color.WHITE, true).apply { setPadding(0, dp(16), 0, dp(2)) })
        col.addView(
            text(
                "Encendido = Activa (no se toca en Ahorro). Apagado = Ahorrar (se cierra y restringe en 2° plano). Bancos, WhatsApp, Fotos, Teléfono, Mensajes, Teclado y Shizuku están protegidas automáticamente.",
                13f, Color.GRAY
            )
        )
        countText = text("", 14f, Color.LTGRAY)
        col.addView(countText)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val half = { b: Button ->
            b.layoutParams = LinearLayout.LayoutParams(0, dp(46), 1f).apply {
                setMargins(dp(3), dp(4), dp(3), dp(4))
            }
            b
        }
        row.addView(half(button("Dejar todas activas", Color.rgb(40, 40, 40), Color.WHITE) { setAll(false) }))
        row.addView(half(button("Ahorrar en todas", Color.rgb(40, 40, 40), Color.WHITE) { setAll(true) }))
        col.addView(row)
        appsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        appsBox.addView(text("Cargando apps…", 14f, Color.GRAY))
        col.addView(appsBox)

        col.addView(text("Registro", 20f, Color.WHITE, true).apply { setPadding(0, dp(18), 0, dp(2)) })
        col.addView(button("Borrar registro", Color.rgb(40, 40, 40), Color.WHITE, 44) {
            Engine.clearLog(this)
            refreshLog()
        })
        logText = text("", 11f, Color.GRAY).apply { setTextIsSelectable(true) }
        col.addView(logText)
        col.addView(text("Ahorro Extremo v0.2-seguro (GPL-3.0). Usa Shizuku.", 12f, Color.DKGRAY))
        return scroll
    }

    private fun loadApps() {
        worker.execute {
            val apps = Apps.userApps(applicationContext, true)
            runOnUiThread { showApps(apps) }
        }
    }

    private fun showApps(apps: List<AppItem>) {
        appsBox.removeAllViews()
        switches.clear()
        val freeze = Prefs.freeze(this)
        val protected = Apps.protectedSet(this)
        for (a in apps) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(4), 0, dp(4))
            }
            row.addView(ImageView(this).apply {
                setImageDrawable(a.icon)
                layoutParams = LinearLayout.LayoutParams(dp(36), dp(36)).apply { rightMargin = dp(10) }
            })
            row.addView(TextView(this).apply {
                text = a.label
                textSize = 15f
                setTextColor(Color.WHITE)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            if (a.pkg in protected) {
                row.addView(TextView(this).apply {
                    text = "Protegida"
                    textSize = 12f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(Color.rgb(61, 220, 132))
                    setBackgroundColor(Color.rgb(20, 46, 32))
                    setPadding(dp(8), dp(4), dp(8), dp(4))
                })
            } else {
                val sw = Switch(this)
                sw.isChecked = a.pkg !in freeze
                sw.text = if (sw.isChecked) "Activa " else "Ahorro "
                sw.setTextColor(if (sw.isChecked) Color.rgb(61, 220, 132) else Color.rgb(120, 170, 255))
                sw.setOnCheckedChangeListener { v, checked ->
                    val s = HashSet(Prefs.freeze(this))
                    if (checked) s -= a.pkg else s += a.pkg
                    Prefs.setFreeze(this, s)
                    v.text = if (checked) "Activa " else "Ahorro "
                    (v as Switch).setTextColor(if (checked) Color.rgb(61, 220, 132) else Color.rgb(120, 170, 255))
                    updateCount()
                }
                switches[a.pkg] = sw
                row.addView(sw)
            }
            appsBox.addView(row)
        }
        if (apps.isEmpty()) appsBox.addView(text("No encontré apps instaladas por ti.", 14f, Color.GRAY))
        updateCount()
    }

    private fun setAll(freezeAll: Boolean) {
        switches.values.forEach { it.isChecked = !freezeAll }
    }

    private fun updateCount() {
        val selectedForSaving = switches.count { !it.value.isChecked }
        countText.text = "Activas: " + (switches.size - selectedForSaving) + "   ·   En ahorro: " + selectedForSaving
    }

    private fun refresh() {
        val st = ShellClient.status(this)
        statusText.text = when (st) {
            ShellClient.Status.NOT_INSTALLED -> "✗ Shizuku no está instalado"
            ShellClient.Status.NOT_RUNNING -> "✗ Shizuku no está iniciado. Ábrelo y toca Iniciar (Depuración inalámbrica)."
            ShellClient.Status.NO_PERMISSION -> "• Shizuku está activo: falta darle permiso a Ahorro Extremo"
            ShellClient.Status.READY -> "✓ Shizuku listo"
        }
        statusText.setTextColor(
            if (st == ShellClient.Status.READY) Color.rgb(61, 220, 132)
            else Color.rgb(255, 120, 120)
        )
        shizukuButton.visibility = if (st == ShellClient.Status.READY) View.GONE else View.VISIBLE
        shizukuButton.text = if (st == ShellClient.Status.NOT_INSTALLED) "Instalar Shizuku" else "Abrir Shizuku"

        val active = Prefs.modeActive(this)
        val strong = Prefs.freezeAppsEnabled(this)
        strongFreezeSwitch.isChecked = strong
        if (active) {
            modeCard.setBackgroundColor(Color.rgb(42, 28, 12))
            modeBannerText.text = "AHORRO ACTIVO"
            modeBannerText.setTextColor(Color.rgb(255, 175, 40))
            modeSubText.text = if (strong) {
                "Modo fuerte activo (apps congeladas). Toca abajo para restaurar todo."
            } else {
                "Modo seguro activo (sin apps en plomo). Toca abajo para volver a normal."
            }
            toggleModeButton.text = "DESACTIVAR Y RESTAURAR TODO"
            toggleModeButton.setBackgroundColor(Color.rgb(255, 152, 0))
            toggleModeButton.setTextColor(Color.BLACK)
            blackScreenButton.visibility = View.VISIBLE
        } else {
            modeCard.setBackgroundColor(Color.rgb(14, 30, 22))
            modeBannerText.text = "MODO NORMAL"
            modeBannerText.setTextColor(Color.rgb(61, 220, 132))
            modeSubText.text = if (strong) {
                "Modo fuerte activado (pausará íconos al encender Ahorro)."
            } else {
                "Modo seguro listo: ahorra batería en 1 toque sin dejar apps en plomo."
            }
            toggleModeButton.text = "ACTIVAR AHORRO"
            toggleModeButton.setBackgroundColor(Color.rgb(61, 220, 132))
            toggleModeButton.setTextColor(Color.BLACK)
            blackScreenButton.visibility = View.GONE
        }
        refreshLog()
        Engine.notifyExternalUi(this)
    }

    private fun refreshLog() {
        val t = Engine.readLog(this)
        logText.text = if (t.isEmpty()) "(vacío)" else t.takeLast(4000)
    }

    override fun onBusyChanged(isBusy: Boolean, title: String) {
        busyText.text = if (isBusy) title else ""
        listOf(toggleModeButton, unlockGreyButton, blackScreenButton).forEach {
            it.isEnabled = !isBusy
            it.alpha = if (isBusy) 0.5f else 1f
        }
        zzzTab.onBusyChanged(isBusy, title)
        if (!isBusy) refreshAll()
    }

    private fun toggleModeOneTap() {
        if (Prefs.modeActive(this)) {
            runWithShell(
                "Desactivando y restaurando todo…",
                action = { sh -> Engine.restoreAll(applicationContext, sh) },
                after = {
                    toast("Modo ahorro desactivado. Todo restaurado.")
                    loadApps()
                }
            )
        } else {
            runWithShell(
                "Activando Ahorro Extremo…",
                action = { sh -> Engine.activate(applicationContext, sh) },
                after = {
                    toast("Ahorro Extremo activado.")
                    refresh()
                }
            )
        }
    }

    fun runUnlockAllGreyApps(onDone: (() -> Unit)? = null) {
        var report: UnlockReport? = null
        runWithShell(
            "Desbloqueando todas las apps en plomo…",
            action = { sh -> report = Engine.unlockAllGreyApps(applicationContext, sh) },
            after = {
                val r = report
                loadApps()
                onDone?.invoke()
                if (r == null) {
                    toast("Proceso terminado.")
                } else if (r.stillBlocked.isEmpty()) {
                    val msg = if (r.unlockedCount > 0) {
                        "Listo: se desbloquearon ${r.unlockedCount} apps (escaneadas ${r.scannedCount}). Ninguna quedó en plomo."
                    } else {
                        "Listo: se revisaron ${r.scannedCount} apps y no quedaron apps en plomo."
                    }
                    toast(msg)
                } else {
                    alert(
                        "Resultado del desbloqueo",
                        "Desbloqueadas: " + r.unlockedCount + ".\n\nAún aparecen pausadas/deshabilitadas (" + r.stillBlocked.size + "):\n" +
                            r.stillBlocked.joinToString("\n")
                    )
                }
            }
        )
    }

    private fun openMode() {
        if (Prefs.modeActive(this)) startActivity(Intent(this, ModeActivity::class.java))
    }
}
