package dev.arnold.ahorroextremo

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.widget.Toast
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Lightweight short-lived foreground service used by the Quick Settings Tile and
 * the Home Screen Widget so ON/OFF and Unlock run reliably with Shizuku in 1 tap.
 */
class AhorroActionService : Service() {
    companion object {
        const val CHANNEL_ID = "ahorro_quick_actions"
        const val NOTIF_ID = 4001

        const val ACTION_TOGGLE = "dev.arnold.ahorroextremo.action.TOGGLE"
        const val ACTION_UNLOCK_GREY = "dev.arnold.ahorroextremo.action.UNLOCK_GREY"

        private val running = AtomicBoolean(false)

        fun start(context: Context, action: String) {
            val intent = Intent(context, AhorroActionService::class.java).setAction(action)
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }
        }
    }

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: ACTION_TOGGLE
        val title = when (action) {
            ACTION_UNLOCK_GREY -> "Desbloqueando apps en plomo…"
            else -> if (Prefs.modeActive(this)) "Desactivando Ahorro Extremo…" else "Activando Ahorro Extremo…"
        }
        startAsForeground(title)

        if (!running.compareAndSet(false, true)) {
            showToast("Ahorro Extremo ya está trabajando…")
            return START_NOT_STICKY
        }

        if (ShellClient.status(this) != ShellClient.Status.READY) {
            running.set(false)
            showToast("Abre Shizuku y concédele permiso a Ahorro Extremo.")
            openApp()
            stopSelfSafely()
            return START_NOT_STICKY
        }

        ShellClient.connect(this, timeoutMs = 8000L) { svc ->
            if (svc == null) {
                running.set(false)
                showToast("No se pudo conectar con Shizuku. Abriendo app…")
                openApp()
                stopSelfSafely()
                return@connect
            }
            worker.execute {
                val toastMsg = try {
                    val sh = Sh(svc, applicationContext)
                    when (action) {
                        ACTION_UNLOCK_GREY -> {
                            val r = Engine.unlockAllGreyApps(applicationContext, sh)
                            if (r.stillBlocked.isEmpty()) {
                                if (r.unlockedCount > 0) "Listo: ${r.unlockedCount} apps desbloqueadas."
                                else "Listo: no quedaron apps en plomo."
                            } else {
                                "Desbloqueadas: ${r.unlockedCount}. Siguen bloqueadas: ${r.stillBlocked.size}."
                            }
                        }
                        else -> {
                            if (Prefs.modeActive(applicationContext)) {
                                Engine.restoreAll(applicationContext, sh)
                                "Ahorro Extremo DESACTIVADO."
                            } else {
                                Engine.activate(applicationContext, sh)
                                "Ahorro Extremo ACTIVADO."
                            }
                        }
                    }
                } catch (t: Throwable) {
                    Engine.log(applicationContext, "Error acción rápida: " + t)
                    "Error al ejecutar acción. Abre la app para ver el registro."
                } finally {
                    running.set(false)
                    Engine.notifyExternalUi(applicationContext)
                }
                main.post {
                    showToast(toastMsg)
                    stopSelfSafely()
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running.set(false)
        worker.shutdownNow()
        super.onDestroy()
    }

    private fun startAsForeground(text: String) {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION") Notification.Builder(this)
        }
        val notif = builder
            .setContentTitle("Ahorro Extremo")
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_tile_ahorro)
            .setOngoing(true)
            .build()
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE)
            } else {
                startForeground(NOTIF_ID, notif)
            }
        }
    }

    private fun stopSelfSafely() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION") stopForeground(true)
            }
        }
        stopSelf()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val ch = NotificationChannel(
                CHANNEL_ID,
                "Acciones rápidas Ahorro Extremo",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                setShowBadge(false)
            }
            nm.createNotificationChannel(ch)
        }
    }

    private fun openApp() {
        val i = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        runCatching { startActivity(i) }
    }

    private fun showToast(msg: String) {
        main.post { Toast.makeText(applicationContext, msg, Toast.LENGTH_LONG).show() }
    }
}
