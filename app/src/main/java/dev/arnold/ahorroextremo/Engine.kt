package dev.arnold.ahorroextremo

import android.content.ContentResolver
import android.content.Context
import android.content.pm.PackageManager
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Runs shell commands through Shizuku; a failing command is logged and the caller goes on. */
class Sh(private val svc: IShellService, private val c: Context) {
    class R(val code: Int, val out: String) { val ok get() = code == 0 }

    fun run(cmd: String, quiet: Boolean = false): R {
        val raw = try { svc.exec(cmd) ?: "-1\nsin respuesta" } catch (t: Throwable) { "-1\n" + t }
        val nl = raw.indexOf('\n')
        val code = (if (nl < 0) raw else raw.substring(0, nl)).trim().toIntOrNull() ?: -1
        val out = if (nl < 0) "" else raw.substring(nl + 1).trim()
        if (!quiet || code != 0) {
            val detail = if (code != 0 || (out.isNotEmpty() && out.length < 80 && !cmd.startsWith("settings get"))) "  → " + out.replace('\n', ' ').take(160) else ""
            Engine.log(c, (if (code == 0) "✓ " else "✗ (" + code + ") ") + cmd + detail)
        }
        return R(code, out)
    }

    fun get(ns: String, key: String): String? {
        val r = run("settings get " + ns + " " + key, quiet = true)
        val v = r.out.lines().lastOrNull()?.trim().orEmpty()
        return if (r.ok && v.isNotEmpty() && v != "null") v else null
    }
}

data class UnlockReport(
    val unlockedCount: Int,
    val stillBlocked: List<String>,
    val scannedCount: Int
)

object Engine {
    class S(val ns: String, val key: String, val value: String?)

    /** Settings saved on activation and restored on exit. value null = the brightness pref. */
    val SETTINGS = listOf(
        S("system", "peak_refresh_rate", "60.0"),
        S("system", "min_refresh_rate", "60.0"),
        S("secure", "refresh_rate_mode", "0"),
        S("global", "window_animation_scale", "0"),
        S("global", "transition_animation_scale", "0"),
        S("global", "animator_duration_scale", "0"),
        S("system", "haptic_feedback_enabled", "0"),
        S("system", "screen_off_timeout", "15000"),
        S("system", "aod_mode", "0"),
        S("secure", "doze_always_on", "0"),
        S("system", "screen_brightness_mode", "0"),
        S("system", "screen_brightness", null)
    )

    private val stamp = SimpleDateFormat("dd/MM HH:mm:ss", Locale.US)

    @Synchronized fun log(c: Context, msg: String) {
        runCatching {
            val f = File(c.filesDir, "registro.txt")
            f.appendText(stamp.format(Date()) + "  " + msg + "\n")
            if (f.length() > 60000) { val t = f.readText(); f.writeText(t.substring(t.length - 30000)) }
        }
    }

    fun readLog(c: Context): String = runCatching { File(c.filesDir, "registro.txt").readText() }.getOrDefault("")
    fun clearLog(c: Context) { runCatching { File(c.filesDir, "registro.txt").delete() } }

    private fun q(v: String) = "'" + v.replace("'", "'\\''") + "'"

    private fun parsePackages(out: String): Set<String> =
        out.lines()
            .map { it.trim().removePrefix("package:") }
            .filter { Apps.validPkg(it) }
            .toSet()

    private fun listPackages(sh: Sh, flag: String): Set<String> {
        val r = sh.run("pm list packages " + flag + " --user 0", quiet = true)
        if (r.ok) return parsePackages(r.out)
        val r2 = sh.run("pm list packages " + flag, quiet = true)
        return if (r2.ok) parsePackages(r2.out) else emptySet()
    }

    private fun suspendedFromPm(c: Context): Set<String> {
        val out = HashSet<String>()
        val list = runCatching {
            c.packageManager.getInstalledApplications(PackageManager.MATCH_DISABLED_COMPONENTS)
        }.getOrDefault(emptyList())
        for (ai in list) {
            if (!Apps.isSystem(ai) && Apps.isSuspended(ai)) out += ai.packageName
        }
        return out
    }

    private fun disabledUserFromPm(c: Context): Set<String> {
        val out = HashSet<String>()
        val list = runCatching {
            c.packageManager.getInstalledApplications(PackageManager.MATCH_DISABLED_COMPONENTS)
        }.getOrDefault(emptyList())
        for (ai in list) {
            if (!Apps.isSystem(ai) && !ai.enabled) out += ai.packageName
        }
        return out
    }

    private fun nightMode(sh: Sh): String? {
        val r = sh.run("cmd uimode night", quiet = true)
        if (!r.ok) return null
        val v = r.out.substringAfter(":", "").trim().lowercase()
        return v.takeIf { it in setOf("yes", "no", "auto", "custom") }
    }

    private fun nfcState(sh: Sh): String {
        val r = sh.run("dumpsys nfc | grep -i -m 3 'mState'", quiet = true)
        val m = Regex("mState\\s*=\\s*(\\w+)", RegexOption.IGNORE_CASE).find(r.out) ?: return "?"
        return when (m.groupValues[1].lowercase()) { "on", "3", "state_on" -> "on"; "off", "1", "state_off" -> "off"; else -> "?" }
    }

    private fun locationOn(sh: Sh): Boolean {
        val r = sh.run("cmd location is-location-enabled", quiet = true)
        if (r.ok && r.out.contains("true")) return true
        if (r.ok && r.out.contains("false")) return false
        return (sh.get("secure", "location_mode") ?: "0") != "0"
    }

    private fun put(sh: Sh, s: S, v: String) = sh.run("settings put " + s.ns + " " + s.key + " " + q(v), quiet = true)

    fun notifyExternalUi(c: Context) {
        runCatching { AhorroWidgetProvider.updateAll(c) }
        runCatching { AhorroTileService.requestUpdate(c) }
    }

    /**
     * Step 1 (Xiaomi): Restringiendo actividades con consumo de energía.
     * Saves original settings, activates system low_power, turns off BT/Location/NFC/Sync,
     * and force-stops running non-protected, non-allowed user apps. NEVER uses pm suspend.
     */
    fun activateStep1PowerActivities(c: Context, sh: Sh?) {
        log(c, "=== ACTIVAR MODO XIAOMI (SEGURO: SIN PLOMO) ===")
        Prefs.setModeActive(c, true)
        if (sh == null) {
            runCatching { ContentResolver.setMasterSyncAutomatically(false) }
            return
        }
        var saved = Prefs.saved(c)
        if (!saved.optBoolean("_ok")) {
            saved = JSONObject()
            for (s in SETTINGS) saved.put(s.ns + ":" + s.key, sh.get(s.ns, s.key) ?: JSONObject.NULL)
            saved.put("low_power", sh.get("global", "low_power") ?: JSONObject.NULL)
            saved.put("bt", sh.get("global", "bluetooth_on") == "1")
            saved.put("loc", locationOn(sh))
            saved.put("locmode", sh.get("secure", "location_mode") ?: JSONObject.NULL)
            saved.put("nfc", nfcState(sh))
            saved.put("night", nightMode(sh) ?: JSONObject.NULL)
            saved.put("sync", runCatching { ContentResolver.getMasterSyncAutomatically() }.getOrDefault(false))
            saved.put("_ok", true)
            Prefs.setSaved(c, saved)
            log(c, "Valores originales guardados.")
        }

        sh.run("settings put global low_power 1", quiet = true)
        if (!sh.run("cmd bluetooth_manager disable", quiet = true).ok) sh.run("svc bluetooth disable", quiet = true)
        if (!sh.run("cmd location set-location-enabled false", quiet = true).ok) sh.run("settings put secure location_mode 0", quiet = true)
        sh.run("svc nfc disable", quiet = true)
        runCatching { ContentResolver.setMasterSyncAutomatically(false) }

        val protected = Apps.protectedSet(c)
        val userPkgs = listPackages(sh, "-3")
        val running = sh.run("ps -A -o NAME", quiet = true).out.lines()
            .map { it.trim().substringBefore(':') }
            .filter { it.contains('.') }
            .toSet()
        val toStop = running.intersect(userPkgs).filter { it !in protected && Apps.validPkg(it) }
        for (chunk in toStop.chunked(15)) {
            val args = chunk.joinToString(" ")
            sh.run("for p in " + args + "; do am force-stop \"\$p\" >/dev/null 2>&1; done", quiet = true)
        }
        sh.run("am kill-all", quiet = true)
        log(c, "Paso 1 listo: " + toStop.size + " apps en ejecución cerradas.")
    }

    /**
     * Step 2 (Xiaomi): Restringir actividad en segundo plano.
     * Uses ONLY reversible appops RUN_IN_BACKGROUND ignore + standby-bucket restricted.
     * NEVER calls pm suspend or pm disable-user so icons NEVER turn grey (plomo).
     */
    fun activateStep2Background(c: Context, sh: Sh?) {
        if (sh == null) return
        val protected = Apps.protectedSet(c)
        val userPkgs = listPackages(sh, "-3")
        val targets = userPkgs.filter { it !in protected && Apps.validPkg(it) }
        for (pkg in targets) {
            Prefs.addRestrictedByMode(c, pkg)
        }
        for (chunk in targets.chunked(20)) {
            val args = chunk.joinToString(" ")
            sh.run(
                "for p in " + args + "; do " +
                    "cmd appops set \"\$p\" RUN_IN_BACKGROUND ignore >/dev/null 2>&1; " +
                    "am set-standby-bucket \"\$p\" restricted >/dev/null 2>&1; " +
                "done",
                quiet = true
            )
        }
        log(c, "Paso 2 listo: " + targets.size + " apps restringidas en segundo plano (sin plomo).")
    }

    /**
     * Step 3 (Xiaomi): Reduciendo brillo de la pantalla (plus 60Hz, animations off, 15s timeout, AOD off).
     */
    fun activateStep3Brightness(c: Context, sh: Sh?) {
        if (sh == null) return
        val b = Prefs.brightness(c).toString()
        for (s in SETTINGS) put(sh, s, s.value ?: b)
        log(c, "Paso 3 listo: brillo reducido a " + b + " y pantalla optimizada.")
    }

    /**
     * Step 4 (Xiaomi): Cambiando al Modo oscuro.
     */
    fun activateStep4DarkMode(c: Context, sh: Sh?) {
        sh?.run("cmd uimode night yes", quiet = true)
        log(c, "Paso 4 listo: Modo oscuro AMOLED activo.")
        notifyExternalUi(c)
    }

    /** Full 4-step activation for background services (Tile/Widget). */
    fun activate(c: Context, sh: Sh) {
        activateStep1PowerActivities(c, sh)
        activateStep2Background(c, sh)
        activateStep3Brightness(c, sh)
        activateStep4DarkMode(c, sh)
    }

    fun restoreAll(c: Context, sh: Sh?) {
        log(c, "=== DESACTIVAR MODO XIAOMI Y RESTAURAR ===")
        if (sh != null) {
            val restricted = Prefs.restrictedByMode(c).filter { Apps.validPkg(it) }
            for (chunk in restricted.chunked(20)) {
                val args = chunk.joinToString(" ")
                sh.run(
                    "for p in " + args + "; do " +
                        "cmd appops set \"\$p\" RUN_IN_BACKGROUND allow >/dev/null 2>&1; " +
                        "am set-standby-bucket \"\$p\" active >/dev/null 2>&1; " +
                    "done",
                    quiet = true
                )
            }
            Prefs.clearRestrictedByMode(c)

            val saved = Prefs.saved(c)
            if (saved.optBoolean("_ok")) {
                val lp = if (saved.isNull("low_power")) "0" else saved.optString("low_power", "0")
                sh.run("settings put global low_power " + q(lp), quiet = true)

                for (s in SETTINGS) {
                    val k = s.ns + ":" + s.key
                    if (!saved.has(k) || saved.isNull(k)) {
                        sh.run("settings delete " + s.ns + " " + s.key, quiet = true)
                    } else {
                        put(sh, s, saved.optString(k))
                    }
                }
                val night = if (saved.isNull("night")) null else saved.optString("night", "")
                if (!night.isNullOrEmpty()) sh.run("cmd uimode night " + night, quiet = true)
                if (saved.optBoolean("bt")) {
                    if (!sh.run("cmd bluetooth_manager enable", quiet = true).ok) sh.run("svc bluetooth enable", quiet = true)
                }
                if (saved.optBoolean("loc")) {
                    if (!sh.run("cmd location set-location-enabled true", quiet = true).ok) {
                        val mode = if (saved.isNull("locmode")) "3" else saved.optString("locmode", "3")
                        sh.run("settings put secure location_mode " + q(mode), quiet = true)
                    }
                }
                val nfc = saved.optString("nfc", "?")
                if (nfc == "on" || nfc == "?") sh.run("svc nfc enable", quiet = true)
                if (saved.optBoolean("sync")) {
                    runCatching { ContentResolver.setMasterSyncAutomatically(true) }
                }
                Prefs.setSaved(c, null)
                log(c, "Ajustes del sistema restaurados.")
            }
        } else {
            runCatching { ContentResolver.setMasterSyncAutomatically(true) }
        }
        Prefs.setModeActive(c, false)
        log(c, "=== MODO DESACTIVADO ===")
        notifyExternalUi(c)
    }

    /**
     * Emergency rescue for any grey (suspended/disabled) user apps left from older versions.
     * Never enables disabled system apps.
     */
    fun unlockAllGreyApps(c: Context, sh: Sh): UnlockReport {
        log(c, "=== DESBLOQUEAR APPS EN PLOMO (TODAS) ===")
        val userPkgs = listPackages(sh, "-3")
        val disabledUserBefore = listPackages(sh, "-d").intersect(userPkgs)
        val suspendedBeforePm = suspendedFromPm(c)
        val disabledBeforePm = disabledUserFromPm(c)

        val everFrozen = Prefs.everFrozen(c)
        val modeRest = Prefs.restrictedByMode(c)
        val zzzSusp = ZzzPrefs.suspended(c)
        val zzzRest = ZzzPrefs.restricted(c)
        val zzzHib = ZzzPrefs.hibernated(c)

        val targets = LinkedHashSet<String>().apply {
            addAll(userPkgs)
            addAll(everFrozen)
            addAll(modeRest)
            addAll(zzzSusp)
            addAll(zzzRest)
            addAll(zzzHib)
        }.filter { Apps.validPkg(it) }.toSet()

        val knownBlocked = targets.filter {
            it in disabledUserBefore || it in disabledBeforePm || it in suspendedBeforePm ||
                it in everFrozen || it in zzzSusp
        }.toSet()

        for (pkg in knownBlocked) {
            var e = sh.run("pm enable --user 0 " + pkg)
            if (!e.ok) e = sh.run("pm enable --user 0 " + pkg)
            var u = sh.run("pm unsuspend --user 0 " + pkg)
            if (!u.ok) u = sh.run("pm unsuspend --user 0 " + pkg)
        }

        val remaining = (targets - knownBlocked).toList()
        for (chunk in remaining.chunked(20)) {
            val args = chunk.joinToString(" ")
            sh.run("for p in " + args + "; do pm unsuspend --user 0 \"\$p\" >/dev/null 2>&1; done", quiet = true)
        }

        val toRestoreBg = HashSet<String>().apply {
            addAll(knownBlocked)
            addAll(modeRest)
            addAll(zzzRest)
            addAll(zzzHib)
        }.filter { Apps.validPkg(it) }
        for (pkg in toRestoreBg) {
            sh.run("cmd appops set " + pkg + " RUN_IN_BACKGROUND allow", quiet = true)
            sh.run("am set-standby-bucket " + pkg + " active", quiet = true)
        }

        Prefs.clearEverFrozen(c)
        Prefs.clearRestrictedByMode(c)
        ZzzPrefs.setSuspended(c, emptySet()); ZzzPrefs.setRestricted(c, emptySet()); ZzzPrefs.setHibernated(c, emptySet())

        val disabledAfter = listPackages(sh, "-d").intersect(userPkgs)
        val suspendedAfter = suspendedFromPm(c).intersect(userPkgs)
        val stillBlocked = (disabledAfter + suspendedAfter).sorted()
        val unlockedCount = (knownBlocked.size - stillBlocked.size).coerceAtLeast(0)
        log(c, "Desbloqueo completado. Desbloqueadas: " + unlockedCount + ", bloqueadas restantes: " + stillBlocked.size)
        notifyExternalUi(c)
        return UnlockReport(unlockedCount, stillBlocked, targets.size)
    }
}
