package dev.arnold.ahorroextremo

import android.content.Context

/** Shizuku shell operations for the "Zzz / Apps" tab. */
object ZzzEngine {

/** Force-stop all selected packages in a batch. Returns how many were closed. */
fun hibernate(c: Context, sh: Sh, pkgs: Set<String>): Int {
var n = 0
val hib = HashSet(ZzzPrefs.hibernated(c))
val prot = Apps.protectedSet(c)
for (pkg in pkgs) {
if (!Apps.validPkg(pkg)) continue
if (pkg in prot || ZzzPrefs.isProtected(c, pkg)) { Engine.log(c, "• $pkg protegida, no se cierra"); continue }; if (pkg in Prefs.everFrozen(c)) { Engine.log(c, "• $pkg congelada por Ahorro, no se toca"); continue }
val r = sh.run("am force-stop $pkg"); if (r.ok) { hib += pkg; n++ } }; ZzzPrefs.setHibernated(c, hib); Engine.log(c, "Zzz: $n apps cerradas")
return n
}

/** Apply background restriction (+ optional suspend). Returns how many were restricted. */
fun restrict(c: Context, sh: Sh, pkgs: Set<String>, suspend: Boolean): Int {
var n = 0
val rest = HashSet(ZzzPrefs.restricted(c))
val susp = HashSet(ZzzPrefs.suspended(c))
val prot = Apps.protectedSet(c)
for (pkg in pkgs) {
if (!Apps.validPkg(pkg)) continue
if (pkg in prot || ZzzPrefs.isProtected(c, pkg)) { Engine.log(c, "• $pkg protegida, no se restringe"); continue }; if (pkg in Prefs.everFrozen(c)) { Engine.log(c, "• $pkg congelada por Ahorro, no se toca"); continue }
sh.run("cmd appops set $pkg RUN_IN_BACKGROUND ignore")
sh.run("am set-standby-bucket $pkg restricted")
rest += pkg
if (suspend) {
val r = sh.run("pm suspend --user 0 $pkg"); if (r.ok) susp += pkg }; n++ }; ZzzPrefs.setRestricted(c, rest); ZzzPrefs.setSuspended(c, susp); Engine.log(c, "Zzz: $n apps restringidas (suspend=$suspend)")
return n
}

fun unrestrict(c: Context, sh: Sh, pkgs: Set<String>): Int {
var n = 0
val rest = HashSet(ZzzPrefs.restricted(c))
val susp = HashSet(ZzzPrefs.suspended(c))
for (pkg in pkgs) {
if (!Apps.validPkg(pkg)) continue
sh.run("cmd appops set $pkg RUN_IN_BACKGROUND allow")
sh.run("am set-standby-bucket $pkg active")
if (pkg in susp) { sh.run("pm unsuspend --user 0 $pkg"); susp -= pkg }; rest -= pkg; n++ }; ZzzPrefs.setRestricted(c, rest); ZzzPrefs.setSuspended(c, susp); Engine.log(c, "Zzz: $n apps sin restricción")
return n
}

/** Revert everything this tab touched: unrestrict, unsuspend, and clear hibernation. */
fun wakeAll(c: Context, sh: Sh): Int {
val touched = ZzzPrefs.touched(c)
var n = 0
val susp = HashSet(ZzzPrefs.suspended(c))
for (pkg in touched) {
if (!Apps.validPkg(pkg)) continue
sh.run("cmd appops set $pkg RUN_IN_BACKGROUND allow")
sh.run("am set-standby-bucket $pkg active")
if (pkg in susp) { sh.run("pm unsuspend --user 0 $pkg"); susp -= pkg }; n++ }; ZzzPrefs.setRestricted(c, emptySet()); ZzzPrefs.setSuspended(c, susp); ZzzPrefs.setHibernated(c, emptySet()); Engine.log(c, "Zzz: $n apps despertadas")
return n
}

/** Returns the set of user packages currently running. */
fun runningUserApps(c: Context, sh: Sh): Set<String> {
val protected = Apps.protectedSet(c)
val running = sh.run("ps -A -o NAME", quiet = true).out.lines()
.map { it.trim().substringBefore(':') }.filter { it.contains('.') }.toSet()
val third = sh.run("pm list packages -3", quiet = true).out.lines()
.map { it.trim().removePrefix("package:") }.filter { it.isNotEmpty() }.toSet()
return running.intersect(third) - protected
}
}
