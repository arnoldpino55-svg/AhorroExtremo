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

    /** settings get; null when the key does not exist or the command failed. */
    fun get(ns: String, key: String): String? {
        val r = run("settings get " + ns + " " + key)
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

    /** Settings saved on activation and restored on exit. value null = the brightness he chose. */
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
        val r = sh.run("cmd uimode night")
        if (!r.ok) return null
        val v = r.out.substringAfter(":", "").trim().lowercase()
        return v.takeIf { it in setOf("yes", "no", "auto", "custom") }
    }

    /** "on", "off" or "?" when dumpsys does not say. */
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

    private fun put(sh: Sh, s: S, v: String) = sh.run("settings put " + s.ns + " " + s.key + " " + q(v))

    fun notifyExternalUi(c: Context) {
        runCatching { AhorroWidgetProvider.updateAll(c) }
        runCatching { AhorroTileService.requestUpdate(c) }
    }

    fun activate(c: Context, sh: Sh) {
        val strongFreeze = Prefs.freezeAppsEnabled(c)
        log(c, if (strongFreeze) "=== ACTIVAR MODO (FUERTE: CONGELAR) ===" else "=== ACTIVAR MODO (SEGURO: SIN PLOMO) ===")
        var saved = Prefs.saved(c)
        if (!saved.optBoolean("_ok")) {
            saved = JSONObject()
            for (s in SETTINGS) saved.put(s.ns + ":" + s.key, sh.get(s.ns, s.key) ?: JSONObject.NULL)
            saved.put("bt", sh.get("global", "bluetooth_on") == "1")
            saved.put("loc", locationOn(sh))
            saved.put("locmode", sh.get("secure", "location_mode") ?: JSONObject.NULL)
            saved.put("nfc", nfcState(sh))
            saved.put("night", nightMode(sh) ?: JSONObject.NULL)
            saved.put("sync", runCatching { ContentResolver.getMasterSyncAutomatically() }.getOrDefault(false))
            saved.put("_ok", true)
            Prefs.setSaved(c, saved)
            log(c, "Valores originales guardados: " + saved.toString())
        } else {
            log(c, "Ya había valores originales guardados de antes; se conservan esos.")
        }
        Prefs.setModeActive(c, true)

        // 1. Apply app power saving to chosen user apps
        val protected = Apps.protectedSet(c)
        val pm = c.packageManager
        for (pkg in Prefs.freeze(c)) {
            if (!Apps.validPkg(pkg)) continue
            if (pkg in protected) { log(c, "• " + pkg + " está protegida, no se toca"); continue }
            val ai = runCatching { pm.getApplicationInfo(pkg, PackageManager.MATCH_DISABLED_COMPONENTS) }.getOrNull()
            if (ai == null) { log(c, "• " + pkg + " ya no está instalada"); continue }
            if (Apps.isSystem(ai)) { log(c, "• " + pkg + " es del sistema, no se toca"); continue }
            if (strongFreeze) {
                Prefs.addEverFrozen(c, pkg)
                val r = sh.run("pm disable-user --user 0 " + pkg)
                if (!(r.ok && r.out.contains("disabled", ignoreCase = true))) {
                    log(c, "  disable-user no funcionó; se intenta pausar (suspend)")
                    sh.run("pm suspend --user 0 " + pkg)
                }
                sh.run("am force-stop " + pkg)
            } else {
                // Safe default: force-stop + restrict background without disabling or suspending icons
                sh.run("am force-stop " + pkg)
                sh.run("cmd appops set " + pkg + " RUN_IN_BACKGROUND ignore")
                sh.run("am set-standby-bucket " + pkg + " restricted")
                Prefs.addRestrictedByMode(c, pkg)
            }
        }

        // 2. Settings
        val b = Prefs.brightness(c).toString()
        for (s in SETTINGS) put(sh, s, s.value ?: b)
        sh.run("cmd uimode night yes")

        // 3. Radios (never mobile data, WiFi or calls)
        if (!sh.run("cmd bluetooth_manager disable").ok) sh.run("svc bluetooth disable")
        if (!sh.run("cmd location set-location-enabled false").ok) sh.run("settings put secure location_mode 0")
        sh.run("svc nfc disable")
        runCatching { ContentResolver.setMasterSyncAutomatically(false); log(c, "✓ sincronización automática apagada") }
            .onFailure { log(c, "✗ sincronización: " + it) }
        log(c, "=== MODO ACTIVO ===")
        notifyExternalUi(c)
    }

    fun unfreezeAll(c: Context, sh: Sh) {
        val list = HashSet(Prefs.everFrozen(c))
        // Also pick up any user apps currently disabled or suspended even if prefs were reset on reinstall
        val userPkgs = listPackages(sh, "-3")
        val disabledNow = listPackages(sh, "-d").intersect(userPkgs)
        val suspendedNow = suspendedFromPm(c).intersect(userPkgs)
        list.addAll(disabledNow)
        list.addAll(suspendedNow)

        if (list.isEmpty()) {
            log(c, "No hay apps congeladas o pausadas.")
            return
        }
        for (pkg in list) {
            if (!Apps.validPkg(pkg)) { Prefs.removeEverFrozen(c, pkg); continue }
            var e = sh.run("pm enable --user 0 " + pkg)
            if (!e.ok) e = sh.run("pm enable --user 0 " + pkg)
            var u = sh.run("pm unsuspend --user 0 " + pkg)
            if (!u.ok) u = sh.run("pm unsuspend --user 0 " + pkg)
            sh.run("cmd appops set " + pkg + " RUN_IN_BACKGROUND allow", quiet = true)
            sh.run("am set-standby-bucket " + pkg + " active", quiet = true)
            val installed = sh.run("pm path " + pkg, quiet = true).ok
            if ((e.ok && u.ok) || !installed) Prefs.removeEverFrozen(c, pkg)
        }
        val left = Prefs.everFrozen(c)
        if (left.isNotEmpty()) log(c, "Quedaron sin descongelar: " + left.joinToString())
    }

    /**
     * Emergency unlock for all grey (suspended/disabled) user apps.
     * Works even after reinstalling the APK (does NOT depend on saved Prefs/ZzzPrefs).
     * Never enables disabled system apps.
     */
    fun unlockAllGreyApps(c: Context, sh: Sh): UnlockReport {
        log(c, "=== DESBLOQUEAR APPS EN PLOMO (TODAS) ===")
        val userPkgs = listPackages(sh, "-3")
        val disabledBefore = listPackages(sh, "-d")
        val disabledUserBefore = disabledBefore.intersect(userPkgs)
        val suspendedBeforePm = suspendedFromPm(c)
        val disabledBeforePm = disabledUserFromPm(c)

        val everFrozen = Prefs.everFrozen(c)
        val modeRest = Prefs.restrictedByMode(c)
        val zzzSusp = ZzzPrefs.suspended(c)
        val zzzRest = ZzzPrefs.restricted(c)
        val zzzHib = ZzzPrefs.hibernated(c)

        // Only user (-3) packages + packages explicitly recorded by this app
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

        log(c, "Escaneadas: " + targets.size + " apps de usuario (" + knownBlocked.size + " detectadas en plomo/registradas)")

        // 1. Individually enable + unsuspend every detected/recorded app with retry
        for (pkg in knownBlocked) {
            var e = sh.run("pm enable --user 0 " + pkg)
            if (!e.ok) e = sh.run("pm enable --user 0 " + pkg)
            var u = sh.run("pm unsuspend --user 0 " + pkg)
            if (!u.ok) u = sh.run("pm unsuspend --user 0 " + pkg)
        }

        // 2. Sweep pm unsuspend across all remaining user (-3) apps in fast batches
        val remaining = (targets - knownBlocked).toList()
        for (chunk in remaining.chunked(20)) {
            val args = chunk.joinToString(" ")
            sh.run("for p in " + args + "; do pm unsuspend --user 0 \"\$p\" >/dev/null 2>&1; done", quiet = true)
        }

        // 3. Restore background permissions & standby bucket on all touched/known apps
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

        // 4. Re-verify real Android state
        val disabledAfter = listPackages(sh, "-d").intersect(targets)
        val suspendedAfter = suspendedFromPm(c).intersect(targets)
        val stillBlocked = (disabledAfter + suspendedAfter).sorted()
        val stillBlockedSet = stillBlocked.toSet()

        // 5. Clean prefs ONLY for packages confirmed unlocked (or uninstalled)
        val newEver = HashSet(everFrozen)
        val newModeRest = HashSet(modeRest)
        val newZzzSusp = HashSet(zzzSusp)
        val newZzzRest = HashSet(zzzRest)
        val newZzzHib = HashSet(zzzHib)

        for (pkg in (everFrozen + modeRest + zzzSusp + zzzRest + zzzHib)) {
            val installed = pkg in userPkgs || sh.run("pm path " + pkg, quiet = true).ok
            if (pkg !in stillBlockedSet || !installed) {
                newEver -= pkg
                newModeRest -= pkg
                newZzzSusp -= pkg
                newZzzRest -= pkg
                newZzzHib -= pkg
            }
        }
        everFrozen.forEach { if (it !in newEver) Prefs.removeEverFrozen(c, it) }
        modeRest.forEach { if (it !in newModeRest) Prefs.removeRestrictedByMode(c, it) }
        ZzzPrefs.setSuspended(c, newZzzSusp)
        ZzzPrefs.setRestricted(c, newZzzRest)
        ZzzPrefs.setHibernated(c, newZzzHib)

        val unlockedCount = knownBlocked.count { it !in stillBlockedSet }
        log(c, "Desbloqueo completado: " + unlockedCount + " restauradas, " + stillBlocked.size + " siguen bloqueadas.")
        if (stillBlocked.isNotEmpty()) {
            log(c, "Siguen bloqueadas: " + stillBlocked.joinToString())
        }
        notifyExternalUi(c)
        return UnlockReport(unlockedCount, stillBlocked, targets.size)
    }

    fun restoreAll(c: Context, sh: Sh) {
        log(c, "=== RESTAURAR ===")
        unfreezeAll(c, sh)

        // Restore background restrictions applied by Safe Mode
        val modeRest = Prefs.restrictedByMode(c)
        for (pkg in modeRest) {
            if (!Apps.validPkg(pkg)) { Prefs.removeRestrictedByMode(c, pkg); continue }
            val a = sh.run("cmd appops set " + pkg + " RUN_IN_BACKGROUND allow", quiet = true)
            val b = sh.run("am set-standby-bucket " + pkg + " active", quiet = true)
            val installed = sh.run("pm path " + pkg, quiet = true).ok
            if ((a.ok && b.ok) || !installed) Prefs.removeRestrictedByMode(c, pkg)
        }

        val saved = Prefs.saved(c)
        if (saved.optBoolean("_ok")) {
            for (s in SETTINGS) {
                val k = s.ns + ":" + s.key
                if (!saved.has(k)) continue
                if (saved.isNull(k)) sh.run("settings delete " + s.ns + " " + s.key)
                else put(sh, s, saved.getString(k))
            }
            if (!saved.isNull("night")) sh.run("cmd uimode night " + saved.optString("night", "no"))
            if (saved.optBoolean("bt")) { if (!sh.run("cmd bluetooth_manager enable").ok) sh.run("svc bluetooth enable") }
            if (saved.optBoolean("loc")) {
                if (!sh.run("cmd location set-location-enabled true").ok) {
                    val mode = if (saved.isNull("locmode")) "3" else saved.optString("locmode", "3")
                    sh.run("settings put secure location_mode " + q(mode))
                }
            }
            val nfc = saved.optString("nfc", "?")
            if (nfc == "on" || nfc == "?") sh.run("svc nfc enable")
            if (saved.optBoolean("sync")) runCatching { ContentResolver.setMasterSyncAutomatically(true); log(c, "✓ sincronización automática encendida") }
                .onFailure { log(c, "✗ sincronización: " + it) }
            Prefs.setSaved(c, null)
            log(c, "Ajustes devueltos a como estaban.")
        } else {
            log(c, "No había ajustes guardados que devolver.")
        }
        Prefs.setModeActive(c, false)
        log(c, "=== LISTO ===")
        notifyExternalUi(c)
    }

    /** Force-stops running user apps (not protected; active ones only if includeActive) and kills background processes. */
    fun closeAll(c: Context, sh: Sh, includeActive: Boolean) {
        log(c, "=== CERRAR TODO ===")
        if (includeActive) {
            val protected = Apps.protectedSet(c)
            val running = sh.run("ps -A -o NAME", quiet = true).out.lines()
                .map { it.trim().substringBefore(':') }.filter { it.contains('.') }.toSet()
            val third = sh.run("pm list packages -3", quiet = true).out.lines()
                .map { it.trim().removePrefix("package:") }.filter { it.isNotEmpty() }.toSet()
            var n = 0
            for (pkg in running.intersect(third)) {
                if (pkg in protected || !Apps.validPkg(pkg)) continue
                sh.run("am force-stop " + pkg); n++
            }
            log(c, "Apps cerradas: " + n)
        }
        sh.run("am kill-all")
    }

    fun setBrightness(c: Context, sh: Sh, v: Int) {
        Prefs.setBrightness(c, v)
        sh.run("settings put system screen_brightness_mode 0", quiet = true)
        sh.run("settings put system screen_brightness " + v.coerceIn(1, 255), quiet = true)
    }
}
