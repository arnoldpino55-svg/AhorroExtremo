package dev.arnold.ahorroextremo

import android.app.AlertDialog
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

/** Main container with 3 bottom tabs: Ahorro (existing), Zzz / Apps, and MP3. */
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

    // Existing Ahorro tab views
    private lateinit var statusText: TextView
    private lateinit var shizukuButton: Button
    private lateinit var modeBox: LinearLayout
    private lateinit var activateButton: Button
    private lateinit var restoreButton: Button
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

    // --- TAB 1: AHORRO (existing functionality preserved) ---

    private fun buildAhorroView(): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(30))
        }
        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.BLACK)
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            addView(col)
        }

        col.addView(text("Ahorro Extremo", 28f, Color.rgb(61, 220, 132), true))
        statusText = text("", 15f)
        col.addView(statusText)
        shizukuButton = button("Abrir Shizuku", Color.rgb(120, 90, 255), Color.WHITE) { openShizuku() }
        col.addView(shizukuButton)

        modeBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        modeBox.addView(text("El modo ahorro está ACTIVO.", 16f, Color.rgb(255, 200, 0), true))
        modeBox.addView(button("Volver a la pantalla del modo", Color.rgb(40, 40, 40), Color.WHITE) { openMode() })
        col.addView(modeBox)

        activateButton = button("ACTIVAR MODO", Color.rgb(61, 220, 132), Color.BLACK, 72) { activate() }
        col.addView(activateButton)
        restoreButton = button("RESTAURAR TODO", Color.rgb(255, 140, 0), Color.BLACK, 72) { confirmRestore() }
        col.addView(restoreButton)
        col.addView(
            text(
                "\"Restaurar todo\" descongela todas las apps que esta app congeló y devuelve los ajustes como estaban. Úsalo si reiniciaste el teléfono con el modo activo.",
                13f, Color.GRAY
            )
        )
        busyText = text("", 15f, Color.rgb(255, 200, 0), true)
        col.addView(busyText)

        col.addView(text("Tus apps", 20f, Color.WHITE, true).apply { setPadding(0, dp(18), 0, dp(2)) })
        col.addView(
            text(
                "Encendido = Activa (la puedes usar en el modo). Apagado = Congelada (no abre ni gasta batería). Solo aparecen apps que tú instalaste: las del sistema, Teléfono, Mensajes, Ajustes, el teclado y Shizuku nunca se congelan.",
                13f, Color.GRAY
            )
        )
        countText = text("", 14f, Color.LTGRAY)
        col.addView(countText)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val half = { b: Button ->
            b.layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f).apply {
                setMargins(dp(3), dp(4), dp(3), dp(4))
            }
            b
        }
        row.addView(half(button("Activar todas", Color.rgb(40, 40, 40), Color.WHITE) { setAll(false) }))
        row.addView(half(button("Congelar todas", Color.rgb(40, 40, 40), Color.WHITE) { setAll(true) }))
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
        col.addView(text("Ahorro Extremo es software libre (GPL-3.0). Usa Shizuku.", 12f, Color.DKGRAY))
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
                row.addView(text("Protegida", 13f, Color.rgb(61, 220, 132)))
            } else {
                val sw = Switch(this)
                sw.isChecked = a.pkg !in freeze
                sw.text = if (sw.isChecked) "Activa " else "Congelada "
                sw.setTextColor(if (sw.isChecked) Color.rgb(61, 220, 132) else Color.rgb(120, 170, 255))
                sw.setOnCheckedChangeListener { v, checked ->
                    val s = HashSet(Prefs.freeze(this))
                    if (checked) s -= a.pkg else s += a.pkg
                    Prefs.setFreeze(this, s)
                    v.text = if (checked) "Activa " else "Congelada "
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
        val frozen = switches.count { !it.value.isChecked }
        countText.text = "Activas: " + (switches.size - frozen) + "   ·   Congeladas: " + frozen
    }

    private fun refresh() {
        val st = ShellClient.status(this)
        statusText.text = when (st) {
            ShellClient.Status.NOT_INSTALLED -> "✗ Shizuku no está instalado"
            ShellClient.Status.NOT_RUNNING -> "✗ Shizuku no está iniciado. Ábrelo y toca Iniciar (Depuración inalámbrica)."
            ShellClient.Status.NO_PERMISSION -> "• Shizuku está activo: falta darle permiso a Ahorro Extremo (toca Activar modo)"
            ShellClient.Status.READY -> "✓ Shizuku listo"
        }
        statusText.setTextColor(
            if (st == ShellClient.Status.READY) Color.rgb(61, 220, 132)
            else Color.rgb(255, 120, 120)
        )
        shizukuButton.visibility = if (st == ShellClient.Status.READY) View.GONE else View.VISIBLE
        shizukuButton.text = if (st == ShellClient.Status.NOT_INSTALLED) "Instalar Shizuku" else "Abrir Shizuku"
        modeBox.visibility = if (Prefs.modeActive(this)) View.VISIBLE else View.GONE
        val pending = Prefs.everFrozen(this).size
        restoreButton.text = if (pending > 0) "RESTAURAR TODO (" + pending + " congeladas)" else "RESTAURAR TODO"
        refreshLog()
    }

    private fun refreshLog() {
        val t = Engine.readLog(this)
        logText.text = if (t.isEmpty()) "(vacío)" else t.takeLast(4000)
    }

    override fun onBusyChanged(isBusy: Boolean, title: String) {
        busyText.text = if (isBusy) title else ""
        activateButton.isEnabled = !isBusy
        restoreButton.isEnabled = !isBusy
        activateButton.alpha = if (isBusy) 0.5f else 1f
        restoreButton.alpha = if (isBusy) 0.5f else 1f
        zzzTab.onBusyChanged(isBusy, title)
        if (!isBusy) refreshAll()
    }

    private fun activate() {
        val n = Prefs.freeze(this).size
        AlertDialog.Builder(this).setTitle("¿Activar el modo ahorro?")
            .setMessage(
                "Se congelarán " + n + " apps y se apagarán Bluetooth, ubicación, NFC, animaciones, vibración y sincronización. La pantalla irá a 60 Hz y modo oscuro.\n\nLos datos móviles, el Wi-Fi y las llamadas siguen funcionando.\n\nAl tocar \"Salir del modo\" todo vuelve como estaba."
            )
            .setPositiveButton("Activar") { _, _ ->
                runWithShell(
                    "Activando el modo… no cierres la app",
                    action = { sh -> Engine.activate(applicationContext, sh) },
                    after = { openMode() }
                )
            }
            .setNegativeButton("Cancelar", null).show()
    }

    private fun confirmRestore() {
        AlertDialog.Builder(this).setTitle("¿Restaurar todo?")
            .setMessage("Se descongelan todas las apps que Ahorro Extremo congeló y los ajustes vuelven a como estaban antes de activar el modo.")
            .setPositiveButton("Restaurar") { _, _ ->
                runWithShell(
                    "Restaurando… no cierres la app",
                    action = { sh -> Engine.restoreAll(applicationContext, sh) },
                    after = { toast("Listo: todo restaurado."); loadApps() }
                )
            }
            .setNegativeButton("Cancelar", null).show()
    }

    private fun openMode() {
        if (Prefs.modeActive(this)) startActivity(Intent(this, ModeActivity::class.java))
    }
}
