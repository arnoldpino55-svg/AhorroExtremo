package dev.arnold.ahorroextremo

import android.content.Context

/** Persistence for the "Zzz / Apps" tab. */
object ZzzPrefs {
private fun p(c: Context) = c.getSharedPreferences("ahorro", Context.MODE_PRIVATE)

fun hibernated(c: Context): Set<String> = HashSet(p(c).getStringSet("zzz_hibernated", emptySet()) ?: emptySet())
fun setHibernated(c: Context, s: Set<String>) { p(c).edit().putStringSet("zzz_hibernated", HashSet(s)).commit() }

fun restricted(c: Context): Set<String> = HashSet(p(c).getStringSet("zzz_restricted", emptySet()) ?: emptySet())
fun setRestricted(c: Context, s: Set<String>) { p(c).edit().putStringSet("zzz_restricted", HashSet(s)).commit() }

fun suspended(c: Context): Set<String> = HashSet(p(c).getStringSet("zzz_suspended", emptySet()) ?: emptySet())
fun setSuspended(c: Context, s: Set<String>) { p(c).edit().putStringSet("zzz_suspended", HashSet(s)).commit() }

fun protectedUser(c: Context): Set<String> = HashSet(p(c).getStringSet("zzz_protected", emptySet()) ?: emptySet())
fun setProtectedUser(c: Context, s: Set<String>) { p(c).edit().putStringSet("zzz_protected", HashSet(s)).commit() }

fun suspendEnabled(c: Context): Boolean = p(c).getBoolean("zzz_suspend_enabled", false)
fun setSuspendEnabled(c: Context, v: Boolean) { p(c).edit().putBoolean("zzz_suspend_enabled", v).commit() }

/** WhatsApp is protected by default. */
val DEFAULT_PROTECTED = setOf("com.whatsapp", "com.whatsapp.w4b")

fun isProtected(c: Context, pkg: String): Boolean =
pkg in DEFAULT_PROTECTED || pkg in protectedUser(c) || pkg in Apps.protectedSet(c)

/** All apps this tab has touched, for "Despertar / Quitar todo". */
fun touched(c: Context): Set<String> {
val all = HashSet<String>()
all += hibernated(c); all += restricted(c); all += suspended(c)
return all
}
}
