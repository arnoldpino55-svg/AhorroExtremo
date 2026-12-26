package dev.arnold.ahorroextremo

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

object Prefs {
    private fun p(c: Context) = c.getSharedPreferences("ahorro", Context.MODE_PRIVATE)

    fun freeze(c: Context): Set<String> = HashSet(p(c).getStringSet("freeze", emptySet()) ?: emptySet())
    fun setFreeze(c: Context, v: Set<String>) { p(c).edit().putStringSet("freeze", HashSet(v)).apply() }

    /** Ordered list of up to 6 apps displayed in the AMOLED 3x2 grid. */
    fun homeSlots(c: Context): List<String> {
        val raw = p(c).getString("homeSlots", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val out = ArrayList<String>(arr.length())
            for (i in 0 until arr.length()) {
                val pkg = arr.optString(i, "")
                if (pkg.isNotBlank() && pkg !in out && out.size < 6) out += pkg
            }
            out
        }.getOrDefault(emptyList())
    }

    fun setHomeSlots(c: Context, pkgs: List<String>) {
        val arr = JSONArray()
        pkgs.distinct().take(6).forEach { arr.put(it) }
        p(c).edit().putString("homeSlots", arr.toString()).apply()
    }

    /** Whether to skip the Xiaomi activation confirmation dialog ("No mostrar de nuevo"). */
    fun skipActivationDialog(c: Context): Boolean = p(c).getBoolean("skipActivationDialog", false)
    fun setSkipActivationDialog(c: Context, v: Boolean) {
        p(c).edit().putBoolean("skipActivationDialog", v).apply()
    }

    fun brightness(c: Context): Int = p(c).getInt("brightness", 25).coerceIn(1, 255)
    fun setBrightness(c: Context, v: Int) { p(c).edit().putInt("brightness", v.coerceIn(1, 255)).apply() }

    fun modeActive(c: Context): Boolean = p(c).getBoolean("active", false)
    fun setModeActive(c: Context, v: Boolean) { p(c).edit().putBoolean("active", v).apply() }

    fun setupDone(c: Context): Boolean = p(c).getBoolean("setup", false)
    fun setSetupDone(c: Context, v: Boolean) { p(c).edit().putBoolean("setup", v).apply() }

    /** Kept false by default: normal activation NEVER uses pm suspend or pm disable-user. */
    fun freezeAppsEnabled(c: Context): Boolean = false
    fun setFreezeAppsEnabled(c: Context, v: Boolean) { p(c).edit().putBoolean("freezeApps", false).apply() }

    /** Packages whose background was restricted by safe mode activation (restored on exit). */
    fun restrictedByMode(c: Context): Set<String> = HashSet(p(c).getStringSet("restrictedByMode", emptySet()) ?: emptySet())
    fun addRestrictedByMode(c: Context, pkg: String) {
        val s = HashSet(restrictedByMode(c)); s += pkg
        p(c).edit().putStringSet("restrictedByMode", s).apply()
    }
    fun clearRestrictedByMode(c: Context) { p(c).edit().remove("restrictedByMode").apply() }

    /** Every package this app has ever disabled/suspended (legacy rescue). */
    fun everFrozen(c: Context): Set<String> = HashSet(p(c).getStringSet("ever", emptySet()) ?: emptySet())
    fun addEverFrozen(c: Context, pkg: String) {
        val s = HashSet(everFrozen(c)); s += pkg
        p(c).edit().putStringSet("ever", s).apply()
    }
    fun removeEverFrozen(c: Context, pkg: String) {
        val s = HashSet(everFrozen(c)); s -= pkg
        p(c).edit().putStringSet("ever", s).apply()
    }
    fun clearEverFrozen(c: Context) { p(c).edit().remove("ever").apply() }

    fun saved(c: Context): JSONObject =
        runCatching { JSONObject(p(c).getString("saved", "{}") ?: "{}") }.getOrDefault(JSONObject())
    fun setSaved(c: Context, v: JSONObject?) {
        val e = p(c).edit()
        if (v == null) e.remove("saved") else e.putString("saved", v.toString())
        e.apply()
    }
}
