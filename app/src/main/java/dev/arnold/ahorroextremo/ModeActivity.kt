package dev.arnold.ahorroextremo

import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView

/** Pure black screen while the mode is on: active apps, brightness, close all, exit. */
class ModeActivity : BaseActivity() {
    private lateinit var appsBox: LinearLayout
    private lateinit var busyText: TextView
    private lateinit var brightText: TextView

    private val dim = Color.rgb(150, 150, 150)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.setBackgroundColor(Color.BLACK)
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(18), dp(24), dp(18), dp(24)); setBackgroundColor(Color.BLACK) }
        setContentView(col)

        col.addView(text("Modo ahorro extremo", 20f, Color.rgb(40, 150, 90), true))

        brightText = text("", 14f, dim)
        col.addView(brightText)
        val seek = SeekBar(this).apply {
            max = 254
            progress = Prefs.brightness(this@ModeActivity) - 1
            setPadding(dp(8), dp(10), dp(8), dp(10))
        }
        updateBrightLabel(seek.progress + 1)
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                if (!fromUser) return
                updateBrightLabel(p + 1)
                window.attributes = window.attributes.apply { screenBrightness = (p + 1) / 255f }
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {
                val v = (sb?.progress ?: 0) + 1
                Prefs.setBrightness(this@ModeActivity, v)
                runWithShell("", silent = true, action = { sh -> Engine.setBrightness(applicationContext, sh, v) }, after = {
                    window.attributes = window.attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
                })
            }
        })
        col.addView(seek)

        appsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            addView(appsBox)
        }
        col.addView(scroll)

        busyText = text("", 14f, Color.rgb(200, 160, 0), true)
        col.addView(busyText)
        col.addView(button("Cerrar todo lo abierto", Color.rgb(25, 25, 25), dim, 54) { askCloseAll() })
        col.addView(button("Salir del modo", Color.rgb(25, 25, 25), Color.rgb(255, 150, 60), 60) { askExit() })
    }

    override fun onResume() {
        super.onResume()
        if (!Prefs.modeActive(this)) { finish(); return }
        loadApps()
    }

    private fun updateBrightLabel(v: Int) { brightText.text = "Brillo: " + (v * 100 / 255).coerceAtLeast(1) + "%" }

    private fun loadApps() {
        worker.execute {
            val apps = Apps.modeApps(applicationContext)
            runOnUiThread { showApps(apps) }
        }
    }

    private fun showApps(apps: List<AppItem>) {
        appsBox.removeAllViews()
        for (a in apps) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(4), dp(10), dp(4), dp(10))
                isClickable = true
                setOnClickListener {
                    val i = packageManager.getLaunchIntentForPackage(a.pkg)
                    if (i != null) runCatching { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure { toast("No se pudo abrir " + a.label) }
                    else toast(a.label + " no se puede abrir")
                }
            }
            row.addView(ImageView(this).apply { setImageDrawable(a.icon); alpha = 0.7f; layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply { rightMargin = dp(14) } })
            row.addView(TextView(this).apply { text = a.label; textSize = 18f; setTextColor(dim) })
            appsBox.addView(row)
        }
        if (apps.isEmpty()) appsBox.addView(text("No hay apps activas. Elige cuáles en la pantalla principal.", 14f, dim))
    }

    override fun onBusyChanged(isBusy: Boolean, title: String) {
        busyText.text = if (isBusy) title else ""
        busyText.visibility = if (title.isEmpty() && !isBusy) View.GONE else View.VISIBLE
    }

    private fun askCloseAll() {
        AlertDialog.Builder(this).setTitle("Cerrar todo lo abierto")
            .setMessage("¿Cierro también tus apps activas? Si cierras una app activa (por ejemplo WhatsApp), no te llegan sus avisos hasta que la vuelvas a abrir.")
            .setPositiveButton("Cerrar todo") { _, _ -> closeAll(true) }
            .setNegativeButton("Solo segundo plano") { _, _ -> closeAll(false) }
            .setNeutralButton("Cancelar", null).show()
    }

    private fun closeAll(includeActive: Boolean) {
        runWithShell("Cerrando apps…", action = { sh -> Engine.closeAll(applicationContext, sh, includeActive) }, after = { toast("Listo") })
    }

    private fun askExit() {
        AlertDialog.Builder(this).setTitle("¿Salir del modo ahorro?")
            .setMessage("Se descongelan tus apps y todos los ajustes vuelven a como estaban.")
            .setPositiveButton("Salir") { _, _ ->
                runWithShell("Saliendo del modo… no cierres la app", action = { sh -> Engine.restoreAll(applicationContext, sh) }, after = {
                    toast("Modo ahorro desactivado. Todo volvió a como estaba.")
                    startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
                    finish()
                })
            }
            .setNegativeButton("Cancelar", null).show()
    }

    @Deprecated("Back stays on the mode screen")
    override fun onBackPressed() { toast("Para salir usa \"Salir del modo\".") }
}
