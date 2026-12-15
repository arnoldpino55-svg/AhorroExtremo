package dev.arnold.ahorroextremo

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import rikka.shizuku.Shizuku
import java.util.concurrent.Executors

/** Shared helpers: dp, simple views, and running work through Shizuku off the main thread. */
open class BaseActivity : Activity() {
    protected val worker = Executors.newSingleThreadExecutor()
    @Volatile protected var busy = false

    fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    fun text(s: String, size: Float = 16f, color: Int = Color.WHITE, bold: Boolean = false): TextView =
        TextView(this).apply {
            text = s; textSize = size; setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
            setPadding(0, dp(6), 0, dp(6))
        }

    fun button(s: String, bg: Int, fg: Int = Color.BLACK, height: Int = 56, onClick: () -> Unit): Button =
        Button(this).apply {
            text = s; isAllCaps = false; textSize = 17f; setTextColor(fg)
            typeface = Typeface.DEFAULT_BOLD
            background = GradientDrawable().apply { setColor(bg); cornerRadius = dp(14).toFloat() }
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(height)).apply { setMargins(0, dp(6), 0, dp(6)) }
            gravity = Gravity.CENTER
            setOnClickListener { onClick() }
        }

    fun alert(title: String, msg: String) {
        if (isFinishing) return
        AlertDialog.Builder(this).setTitle(title).setMessage(msg).setPositiveButton("Entendido", null).show()
    }

    fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    fun openShizuku() {
        val launch = packageManager.getLaunchIntentForPackage(ShellClient.SHIZUKU_PACKAGE)
        if (launch != null) startActivity(launch)
        else runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + ShellClient.SHIZUKU_PACKAGE))) }
            .onFailure { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=" + ShellClient.SHIZUKU_PACKAGE))) }
    }

    /** Shows why Shizuku is not usable; returns true when ready. */
    fun checkShizuku(): Boolean {
        when (ShellClient.status(this)) {
            ShellClient.Status.NOT_INSTALLED -> { alert("Falta Shizuku", "Shizuku no está instalado. Instálalo desde Play Store y vuelve.") ; return false }
            ShellClient.Status.NOT_RUNNING -> {
                AlertDialog.Builder(this).setTitle("Shizuku no está iniciado").setMessage(START_STEPS)
                    .setPositiveButton("Abrir Shizuku") { _, _ -> openShizuku() }
                    .setNegativeButton("Cerrar", null).show()
                return false
            }
            ShellClient.Status.NO_PERMISSION -> {
                runCatching { Shizuku.requestPermission(1) }
                toast("Toca \"Permitir\" para Ahorro Extremo y vuelve a tocar el botón.")
                return false
            }
            ShellClient.Status.READY -> return true
        }
    }

    open fun onBusyChanged(isBusy: Boolean, title: String) {}

    /** Runs action with a Shizuku shell on a background thread; after runs on the UI thread. */
    fun runWithShell(title: String, silent: Boolean = false, action: (Sh) -> Unit, after: () -> Unit = {}) {
        if (busy) { if (!silent) toast("Espera, todavía estoy trabajando…"); return }
        if (!checkShizuku()) return
        busy = true
        onBusyChanged(true, title)
        ShellClient.connect(this) { svc ->
            if (svc == null) {
                busy = false; onBusyChanged(false, "")
                alert("No se pudo conectar", "No pude conectarme con Shizuku. Abre Shizuku, revisa que diga \"en ejecución\" y vuelve a intentar.")
                return@connect
            }
            worker.execute {
                try { action(Sh(svc, applicationContext)) } catch (t: Throwable) { Engine.log(applicationContext, "Error: " + t) }
                runOnUiThread { busy = false; onBusyChanged(false, ""); after() }
            }
        }
    }

    companion object {
        const val START_STEPS = "Para usar Ahorro Extremo, Shizuku tiene que estar iniciado.\n\n" +
            "1. Conéctate a una red Wi-Fi.\n" +
            "2. Abre la app Shizuku.\n" +
            "3. En \"Iniciar mediante depuración inalámbrica\" toca \"Iniciar\".\n" +
            "4. Cuando diga que Shizuku está en ejecución, vuelve aquí.\n\n" +
            "Después de reiniciar el teléfono siempre hay que hacerlo de nuevo."
    }
}
