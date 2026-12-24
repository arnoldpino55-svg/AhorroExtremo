package dev.arnold.ahorroextremo

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import rikka.shizuku.Shizuku

/** Manages the connection to our Shizuku user service. */
object ShellClient {
    const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"

    enum class Status { NOT_INSTALLED, NOT_RUNNING, NO_PERMISSION, READY }

    private val main = Handler(Looper.getMainLooper())
    private val waiting = ArrayList<(IShellService?) -> Unit>()
    private var service: IShellService? = null
    private var args: Shizuku.UserServiceArgs? = null
    private var binding = false

    fun installed(context: Context): Boolean =
        runCatching { context.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0); true }.getOrDefault(false)

    fun status(context: Context): Status {
        val running = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        if (!running) return if (installed(context)) Status.NOT_RUNNING else Status.NOT_INSTALLED
        val granted = runCatching { !Shizuku.isPreV11() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED }.getOrDefault(false)
        return if (granted) Status.READY else Status.NO_PERMISSION
    }

    private fun finish(result: IShellService?) {
        binding = false
        val callbacks = ArrayList(waiting); waiting.clear()
        callbacks.forEach { it(result) }
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            val connected = if (binder != null && binder.pingBinder()) IShellService.Stub.asInterface(binder) else null
            service = connected
            finish(connected)
        }
        override fun onServiceDisconnected(name: ComponentName?) { service = null; binding = false }
    }

    /** Starts (or reuses) the shell service; ready gets null when Shizuku is not usable. */
    fun connect(context: Context, timeoutMs: Long = 15000L, ready: (IShellService?) -> Unit) {
        main.post {
            service?.let {
                if (runCatching { it.asBinder().pingBinder() }.getOrDefault(false)) {
                    ready(it)
                    return@post
                } else {
                    service = null
                }
            }
            if (status(context) != Status.READY) { ready(null); return@post }
            waiting += ready
            if (binding) return@post
            binding = true
            val serviceArgs = Shizuku.UserServiceArgs(ComponentName(context.packageName, ShellService::class.java.name))
                .daemon(false).processNameSuffix("shell").debuggable(false).version(2)
            args = serviceArgs
            runCatching { Shizuku.bindUserService(serviceArgs, connection) }.onFailure { finish(null) }
            main.postDelayed({ if (binding) finish(null) }, timeoutMs)
        }
    }
}
