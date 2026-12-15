package dev.arnold.ahorroextremo

import android.content.Context
import org.json.JSONObject

/** Everything the app must remember, also across reboots. */
object Prefs {
    private fun p(c: Context) = c.getSharedPreferences("ahorro", Context.MODE_PRIVATE)

    /** Packages he chose to freeze ("Congelada"). */
    fun freeze(c: Context): Set<String> = HashSet(p(c).getStringSet("freeze", emptySet()) ?: emptySet())
    fun setFreeze(c: Context, s: Set<String>) { p(c).edit().putStringSet("freeze", HashSet(s)).commit() }

    /** Every package this app froze and has not unfrozen yet. */
    @Synchronized fun everFrozen(c: Context): Set<String> = HashSet(p(c).getStringSet("everFrozen", emptySet()) ?: emptySet())
    @Synchronized fun addEverFrozen(c: Context, pkg: String) { p(c).edit().putStringSet("everFrozen", HashSet(everFrozen(c) + pkg)).commit() }
    @Synchronized fun removeEverFrozen(c: Context, pkg: String) { p(c).edit().putStringSet("everFrozen", HashSet(everFrozen(c) - pkg)).commit() }

    /** Original settings saved when the mode was activated. */
    fun saved(c: Context): JSONObject = runCatching { JSONObject(p(c).getString("saved", "{}") ?: "{}") }.getOrDefault(JSONObject())
    fun setSaved(c: Context, j: JSONObject?) {
        val e = p(c).edit()
        if (j == null) e.remove("saved") else e.putString("saved", j.toString())
        e.commit()
    }

    fun modeActive(c: Context) = p(c).getBoolean("modeActive", false)
    fun setModeActive(c: Context, v: Boolean) { p(c).edit().putBoolean("modeActive", v).commit() }

    fun brightness(c: Context) = p(c).getInt("brightness", 30).coerceIn(1, 255)
    fun setBrightness(c: Context, v: Int) { p(c).edit().putInt("brightness", v.coerceIn(1, 255)).commit() }
}
