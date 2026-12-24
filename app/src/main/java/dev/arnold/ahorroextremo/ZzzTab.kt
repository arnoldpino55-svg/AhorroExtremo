package dev.arnold.ahorroextremo

import android.content.Context
import android.graphics.Color
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import rikka.shizuku.Shizuku

/** The "Zzz / Apps" tab. Builds its UI in code and returns the root view. */
class ZzzTab(private val act: BaseActivity) {
private val ctx: Context get() = act
private lateinit var root: LinearLayout
private lateinit var statusText: TextView
private lateinit var shizukuButton: Button
private lateinit var appsBox: LinearLayout
private lateinit var countText: TextView
private lateinit var summaryText: TextView
private lateinit var suspendSwitch: Switch

private val selected = HashSet<String>()
private var running: Set<String> = emptySet()
private val rowChecks = HashMap<String, CheckBox>()

private val permissionListener = Shizuku.OnRequestPermissionResultListener { _, _ -> act.runOnUiThread { refreshStatus() } }
private val binderListener = Shizuku.OnBinderReceivedListener { act.runOnUiThread { refreshStatus() } }
private val deadListener = Shizuku.OnBinderDeadListener { act.runOnUiThread { refreshStatus() } }

fun build(): View {
if (::root.isInitialized) onDestroy()
root = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; setPadding(act.dp(18), act.dp(18), act.dp(18), act.dp(30)) }

root.addView(act.text("Zzz / Apps", 24f, Color.rgb(138, 43, 226), true))
statusText = act.text("", 14f)
root.addView(statusText)
shizukuButton = act.button("Abrir Shizuku", Color.rgb(120, 90, 255), Color.WHITE) { act.openShizuku() }
root.addView(shizukuButton)

root.addView(act.text("Cierre y restricción de apps en segundo plano. Selecciona apps y usa los botones. Las protegidas (WhatsApp por defecto, sistema, Teléfono, Mensajes, teclado, launcher, Shizuku, Play Services) nunca se cierran.", 13f, Color.GRAY))

val srow = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, act.dp(8), 0, act.dp(8)) }
srow.addView(TextView(ctx).apply { text = "Además pausar apps (pm suspend)"; textSize = 14f; setTextColor(Color.WHITE); layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f) })
suspendSwitch = Switch(ctx).apply {
isChecked = ZzzPrefs.suspendEnabled(ctx)
setOnCheckedChangeListener { _, v -> ZzzPrefs.setSuspendEnabled(ctx, v) }
}
srow.addView(suspendSwitch)
root.addView(srow)
root.addView(act.text("Una app pausada no se puede abrir hasta despausarla. Apagado por defecto.", 12f, Color.DKGRAY))

countText = act.text("", 14f, Color.LTGRAY)
root.addView(countText)

val r1 = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
val half = { b: Button -> b.layoutParams = LinearLayout.LayoutParams(0, act.dp(48), 1f).apply { setMargins(act.dp(3), act.dp(4), act.dp(3), act.dp(4)) }; b }
r1.addView(half(act.button("Seleccionar todo", Color.rgb(40, 40, 40), Color.WHITE) { selectAll(true) }))
r1.addView(half(act.button("Ninguna", Color.rgb(40, 40, 40), Color.WHITE) { selectAll(false) }))
root.addView(r1)

root.addView(act.button("Zzz (Forzar cierre)", Color.rgb(138, 43, 226), Color.WHITE, 60) { doHibernate() })
val r2 = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
r2.addView(half(act.button("Restringir en segundo plano", Color.rgb(0, 120, 160), Color.WHITE) { doRestrict() }))
r2.addView(half(act.button("Quitar restricción", Color.rgb(40, 40, 40), Color.WHITE) { doUnrestrict() }))
root.addView(r2)

root.addView(act.button("Despertar / Quitar todo", Color.rgb(255, 140, 0), Color.BLACK, 54) { doWakeAll() })
root.addView(act.button("Analizar apps", Color.rgb(40, 40, 40), Color.WHITE, 48) { doAnalyze() })
root.addView(act.button("Suspensión profunda de Samsung", Color.rgb(40, 40, 40), Color.rgb(0, 229, 255), 48) { openSamsungDeepSleep() })
root.addView(act.text("En Samsung: Batería > Límites de uso en segundo plano > Apps en suspensión profunda", 11f, Color.DKGRAY))

summaryText = act.text("", 14f, Color.rgb(255, 200, 0), true)
root.addView(summaryText)

appsBox = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
val scroll = ScrollView(ctx).apply {
layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
addView(appsBox)
}
root.addView(scroll)

Shizuku.addBinderReceivedListenerSticky(binderListener)
Shizuku.addBinderDeadListener(deadListener)
Shizuku.addRequestPermissionResultListener(permissionListener)
refreshStatus()
loadApps()
return root
}

fun onDestroy() {
Shizuku.removeBinderReceivedListener(binderListener)
Shizuku.removeBinderDeadListener(deadListener)
Shizuku.removeRequestPermissionResultListener(permissionListener)
}

fun onResume() { refreshStatus() }

fun onPause() { }

private fun refreshStatus() {
val st = ShellClient.status(ctx)
statusText.text = when (st) {
ShellClient.Status.NOT_INSTALLED -> "✗ Shizuku no está instalado"
ShellClient.Status.NOT_RUNNING -> "✗ Shizuku no está iniciado. Ábrelo y toca Iniciar."
ShellClient.Status.NO_PERMISSION -> "• Shizuku activo: falta permiso para Ahorro Extremo"
ShellClient.Status.READY -> "✓ Shizuku listo"
}
statusText.setTextColor(if (st == ShellClient.Status.READY) Color.rgb(61, 220, 132) else Color.rgb(255, 120, 120))
shizukuButton.visibility = if (st == ShellClient.Status.READY) View.GONE else View.VISIBLE
shizukuButton.text = if (st == ShellClient.Status.NOT_INSTALLED) "Instalar Shizuku" else "Abrir Shizuku"
}

private fun loadApps() {
act.worker.execute {
val apps = Apps.userApps(ctx, true)
act.runOnUiThread { showApps(apps) }
}
}

private fun showApps(apps: List<AppItem>) {
appsBox.removeAllViews(); rowChecks.clear(); selected.clear()
val hib = ZzzPrefs.hibernated(ctx)
val rest = ZzzPrefs.restricted(ctx)
val prot = Apps.protectedSet(ctx)

val protectedApps = ArrayList<AppItem>()
val hibernatedApps = ArrayList<AppItem>()
val otherApps = ArrayList<AppItem>()

for (a in apps) {
when {
a.pkg in prot || ZzzPrefs.isProtected(ctx, a.pkg) -> protectedApps += a
a.pkg in hib || a.pkg in rest || a.pkg in ZzzPrefs.suspended(ctx) -> hibernatedApps += a
else -> otherApps += a
}
}

addSection("En hibernación / Restringidas", hibernatedApps, false, hib, rest, prot)
addSection("Protegidas (sin autosuspensión)", protectedApps, true, hib, rest, prot)
addSection("Activas / Otras", otherApps, false, hib, rest, prot)

if (apps.isEmpty()) appsBox.addView(act.text("No encontré apps instaladas por ti.", 14f, Color.GRAY))
updateCount()
}

private fun addSection(title: String, list: List<AppItem>, protectedSection: Boolean,
hib: Set<String>, rest: Set<String>, prot: Set<String>) {
if (list.isEmpty()) return
appsBox.addView(act.text("$title (${list.size})", 16f, Color.rgb(138, 43, 226), true).apply { setPadding(0, act.dp(14), 0, act.dp(4)) })
for (a in list) {
val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, act.dp(4), 0, act.dp(4)) }
row.addView(ImageView(ctx).apply { setImageDrawable(a.icon); layoutParams = LinearLayout.LayoutParams(act.dp(34), act.dp(34)).apply { rightMargin = act.dp(10) } })
row.addView(TextView(ctx).apply { text = a.label; textSize = 15f; setTextColor(Color.WHITE); layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f) })

val isHard = a.pkg in prot
if (protectedSection || isHard) {
row.addView(TextView(ctx).apply { text = "Protegida"; textSize = 12f; setTextColor(Color.rgb(61, 220, 132)) })
if (!isHard) {
row.addView(Button(ctx).apply {
text = "Quitar"; textSize = 11f; isAllCaps = false; setTextColor(Color.WHITE)
background = android.graphics.drawable.GradientDrawable().apply { setColor(Color.rgb(60, 60, 60)); cornerRadius = act.dp(8).toFloat() }
setOnClickListener {
val s = HashSet(ZzzPrefs.protectedUser(ctx)); s -= a.pkg; ZzzPrefs.setProtectedUser(ctx, s); loadApps()
}
})
}
} else {
val cb = CheckBox(ctx).apply {
isChecked = a.pkg in selected
setOnCheckedChangeListener { _, v -> if (v) selected += a.pkg else selected -= a.pkg; updateCount() }
}
rowChecks[a.pkg] = cb
row.addView(cb)
row.addView(Button(ctx).apply {
text = "Proteger"; textSize = 11f; isAllCaps = false; setTextColor(Color.WHITE)
background = android.graphics.drawable.GradientDrawable().apply { setColor(Color.rgb(60, 60, 60)); cornerRadius = act.dp(8).toFloat() }
setOnClickListener {
val s = HashSet(ZzzPrefs.protectedUser(ctx)); s += a.pkg; ZzzPrefs.setProtectedUser(ctx, s); loadApps()
}
})
}
row.addView(TextView(ctx).apply {
text = if (a.pkg in running) " ●" else ""
textSize = 12f; setTextColor(Color.rgb(0, 229, 255))
})
appsBox.addView(row)
}
}

private fun selectAll(v: Boolean) {
selected.clear()
if (v) selected += rowChecks.keys
rowChecks.values.forEach { it.isChecked = v }
updateCount()
}

private fun updateCount() {
countText.text = "Seleccionadas: ${selected.size} · En ejecución: ${running.size}"
}

private fun requireShell(title: String, action: (Sh) -> Unit, after: () -> Unit = {}) {
if (selected.isEmpty() && title.contains("Zzz")) { act.toast("Selecciona al menos una app"); return }
act.runWithShell(title, action = action, after = { act.runOnUiThread { loadApps() }; after() })
}

private fun doHibernate() {
if (selected.isEmpty()) { act.toast("Selecciona al menos una app"); return }
val pkgs = HashSet(selected)
act.runWithShell("Cerrando apps…", action = { sh ->
val n = ZzzEngine.hibernate(ctx, sh, pkgs)
act.runOnUiThread { act.toast("$n apps cerradas") }
}, after = { selected.clear(); loadApps() })
}

private fun doRestrict() {
if (selected.isEmpty()) { act.toast("Selecciona al menos una app"); return }
val pkgs = HashSet(selected)
val susp = suspendSwitch.isChecked
act.runWithShell("Restringiendo apps…", action = { sh ->
val n = ZzzEngine.restrict(ctx, sh, pkgs, susp)
act.runOnUiThread { act.toast("$n apps restringidas") }
}, after = { selected.clear(); loadApps() })
}

private fun doUnrestrict() {
if (selected.isEmpty()) { act.toast("Selecciona al menos una app"); return }
val pkgs = HashSet(selected)
act.runWithShell("Quitando restricción…", action = { sh ->
val n = ZzzEngine.unrestrict(ctx, sh, pkgs)
act.runOnUiThread { act.toast("$n apps sin restricción") }
}, after = { selected.clear(); loadApps() })
}

private fun doWakeAll() {
act.runWithShell("Despertando apps…", action = { sh ->
val n = ZzzEngine.wakeAll(ctx, sh)
act.runOnUiThread { act.toast("$n apps despertadas") }
}, after = { selected.clear(); loadApps() })
}

private fun doAnalyze() {
act.runWithShell("Analizando apps…", action = { sh ->
running = ZzzEngine.runningUserApps(ctx, sh)
act.runOnUiThread { summaryText.text = "${running.size} apps en ejecución"; loadApps() }
}, after = { })
}

private fun openSamsungDeepSleep() {
val candidates = listOf(
android.content.Intent().setClassName("com.samsung.android.lool", "com.samsung.android.sm.ui.battery.BatteryActivity"),
android.content.Intent().setClassName("com.samsung.android.sm", "com.samsung.android.sm.ui.battery.BatteryActivity"),
android.content.Intent(android.provider.Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
android.content.Intent(android.provider.Settings.ACTION_BATTERY_SAVER_SETTINGS),
android.content.Intent(android.provider.Settings.ACTION_SETTINGS)
)
for (i in candidates) {
try { i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK); ctx.startActivity(i); return }
catch (_: Exception) { }
}
act.toast("No se pudo abrir la pantalla de batería")
}
}
