package dev.arnold.ahorroextremo

import android.content.Context

/** Persistence for the Zzz / Apps tab, kept separate from Ahorro Extremo mode prefs. */
object ZzzPrefs {
    private val DEFAULT_USER_PROTECTED = setOf("com.whatsapp", "com.whatsapp.w4b")

    private fun p(c: Context) = c.getSharedPreferences("zzz", Context.MODE_PRIVATE)

    @Synchronized
    fun hibernated(c: Context): Set<String> =
        HashSet(p(c).getStringSet("hibernated", emptySet()) ?: emptySet())

    @Synchronized
    fun setHibernated(c: Context, s: Set<String>) {
        p(c).edit().putStringSet("hibernated", HashSet(s)).commit()
    }

    @Synchronized
    fun restricted(c: Context): Set<String> =
        HashSet(p(c).getStringSet("restricted", emptySet()) ?: emptySet())

    @Synchronized
    fun setRestricted(c: Context, s: Set<String>) {
        p(c).edit().putStringSet("restricted", HashSet(s)).commit()
    }

    @Synchronized
    fun suspended(c: Context): Set<String> =
        HashSet(p(c).getStringSet("suspended", emptySet()) ?: emptySet())

    @Synchronized
    fun setSuspended(c: Context, s: Set<String>) {
        p(c).edit().putStringSet("suspended", HashSet(s)).commit()
    }

    @Synchronized
    fun userProtected(c: Context): Set<String> {
        val prefs = p(c)
        if (!prefs.contains("userProtected")) {
            prefs.edit().putStringSet("userProtected", HashSet(DEFAULT_USER_PROTECTED)).commit()
            return HashSet(DEFAULT_USER_PROTECTED)
        }
        return HashSet(prefs.getStringSet("userProtected", emptySet()) ?: emptySet())
    }

    @Synchronized
    fun setUserProtected(c: Context, s: Set<String>) {
        p(c).edit().putStringSet("userProtected", HashSet(s)).commit()
    }

    fun suspendAlsoEnabled(c: Context): Boolean = p(c).getBoolean("suspendAlso", false)
    fun setSuspendAlsoEnabled(c: Context, v: Boolean) {
        p(c).edit().putBoolean("suspendAlso", v).commit()
    }
}
