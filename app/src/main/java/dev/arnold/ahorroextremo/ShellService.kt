package dev.arnold.ahorroextremo

import android.content.Context
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

/** Shizuku user service: runs in a process started by Shizuku with the shell (adb) identity. */
class ShellService() : IShellService.Stub() {
    constructor(@Suppress("UNUSED_PARAMETER") context: Context) : this()

    override fun destroy() { exitProcess(0) }

    override fun exec(command: String): String {
        return try {
            val process = ProcessBuilder("sh", "-c", command).redirectErrorStream(true).start()
            val out = StringBuilder()
            val reader = Thread {
                runCatching {
                    process.inputStream.bufferedReader().forEachLine { line ->
                        synchronized(out) { if (out.length < 60000) out.append(line).append('\n') }
                    }
                }
            }
            reader.start()
            if (!process.waitFor(25, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                return "124\ntiempo agotado"
            }
            reader.join(3000)
            process.exitValue().toString() + "\n" + synchronized(out) { out.toString() }
        } catch (t: Throwable) {
            "-1\n" + t
        }
    }
}
