package dev.arnold.ahorroextremo

import android.app.AlertDialog
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.Switch
import android.widget.TextView

/** Tab 2: Zzz / Apps (force-stop, background restriction, emergency unlock, running analyzer, Samsung Deep Sleep shortcut). */
class ZzzTab(private val host: MainActivity) {
    val view: View

    private val statusText: TextView
    private val shizukuButton: Button
    private val busyText: TextView
    private val summaryText: TextView
    private val suspendSwitch: Switch
    private val listView: ListView
    private val zzzButton: Button
    private val restrictButton: Button
    private val unrestrictButton: Button
    private val wakeAllButton: Button
    private val unlockGreyButton: Button
    private val analyzeButton: Button

    private var allApps: List<AppItem> = emptyList()
    private val selected = HashSet<String>()
    private val runningPkgs = HashSet<String>()
    private val rows = ArrayList<RowItem>()
    private val adapter = ZzzAdapter()
    private var loadedOnce = false

    private sealed class RowItem {
        class Header(val title: String) : RowItem()
        class App(val item: AppItem, val hardProtected: Boolean, val userProtected: Boolean, val group: Int) : RowItem()
    }

    init {
        val root = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
            setPadding(host.dp(14), host.dp(14), host.dp(14), host.dp(6))
        }

        root.addView(host.text("Zzz / Apps", 24f, Color.rgb(0, 229, 255), true))

        statusText = host.text("", 14f)
        root.addView(statusText)
        shizukuButton = host.button("Abrir Shizuku", Color.rgb(120, 90, 255), Color.WHITE, 46) {
            host.openShizuku()
        }
        root.addView(shizukuButton)

        busyText = host.text("", 14f, Color.rgb(255, 200, 0), true).apply {
            visibility = View.GONE
        }
        root.addView(busyText)

        unlockGreyButton = host.button("DESBLOQUEAR APPS EN PLOMO (TODAS)", Color.rgb(30, 136, 229), Color.WHITE, 46) {
            host.runUnlockAllGreyApps { rebuildRows() }
        }.apply { textSize = 13f }
        root.addView(unlockGreyButton)

        zzzButton = host.button("Zzz (Forzar cierre)", Color.rgb(0, 229, 255), Color.BLACK, 48) {
            runZzz()
        }
        root.addView(zzzButton)

        val actionRow1 = LinearLayout(host).apply { orientation = LinearLayout.HORIZONTAL }
        val wBtn = { b: Button ->
            b.layoutParams = LinearLayout.LayoutParams(0, host.dp(42), 1f).apply {
                setMargins(host.dp(2), host.dp(2), host.dp(2), host.dp(2))
            }
            b.textSize = 13f
            b
        }
        restrictButton = wBtn(host.button("Restringir 2° plano", Color.rgb(45, 50, 70), Color.WHITE, 42) {
            applyRestrict(true)
        })
        unrestrictButton = wBtn(host.button("Quitar restricción", Color.rgb(45, 50, 70), Color.WHITE, 42) {
            applyRestrict(false)
        })
        actionRow1.addView(restrictButton)
        actionRow1.addView(unrestrictButton)
        root.addView(actionRow1)

        suspendSwitch = Switch(host).apply {
            text = "Además pausar apps (pm suspend)"
            textSize = 13f
            setTextColor(Color.LTGRAY)
            isChecked = ZzzPrefs.suspendAlsoEnabled(host)
            setOnCheckedChangeListener { _, checked ->
                ZzzPrefs.setSuspendAlsoEnabled(host, checked)
            }
        }
        root.addView(suspendSwitch)
        root.addView(
            host.text(
                "Recomendado APAGADO: pausar (pm suspend) deja el ícono en plomo y bloqueado hasta despausar.",
                11f, Color.GRAY
            )
        )

        val actionRow2 = LinearLayout(host).apply { orientation = LinearLayout.HORIZONTAL }
        analyzeButton = wBtn(host.button("Analizar apps", Color.rgb(40, 60, 50), Color.rgb(61, 220, 132), 42) {
            analyzeRunning()
        })
        wakeAllButton = wBtn(host.button("Despertar / Quitar todo", Color.rgb(80, 45, 20), Color.rgb(255, 190, 120), 42) {
            confirmWakeAll()
        })
        actionRow2.addView(analyzeButton)
        actionRow2.addView(wakeAllButton)
        root.addView(actionRow2)

        val samsungBtn = host.button("Suspensión profunda de Samsung", Color.rgb(28, 30, 48), Color.rgb(180, 200, 255), 40) {
            openSamsungDeepSleep()
        }.apply { textSize = 13f }
        root.addView(samsungBtn)
        root.addView(
            host.text(
                "En Samsung: Batería > Límites de uso en segundo plano > Apps en suspensión profunda",
                11f, Color.GRAY
            )
        )

        val selRow = LinearLayout(host).apply { orientation = LinearLayout.HORIZONTAL }
        selRow.addView(wBtn(host.button("Seleccionar todo", Color.rgb(32, 32, 32), Color.WHITE, 38) {
            selectAll(true)
        }))
        selRow.addView(wBtn(host.button("Ninguna", Color.rgb(32, 32, 32), Color.WHITE, 38) {
            selectAll(false)
        }))
        root.addView(selRow)

        summaryText = host.text("Seleccionadas: 0", 12f, Color.LTGRAY)
        root.addView(summaryText)

        listView = ListView(host).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
            dividerHeight = host.dp(1)
            adapter = this@ZzzTab.adapter
        }
        root.addView(listView)

        view = root
        refreshStatus()
    }

    fun onSelected() {
        refreshStatus()
        if (!loadedOnce) {
            loadedOnce = true
            loadApps()
        } else {
            rebuildRows()
        }
    }

    fun refreshStatus() {
        val st = ShellClient.status(host)
        statusText.text = when (st) {
            ShellClient.Status.NOT_INSTALLED -> "✗ Shizuku no está instalado"
            ShellClient.Status.NOT_RUNNING -> "✗ Shizuku no está iniciado. Ábrelo y toca Iniciar."
            ShellClient.Status.NO_PERMISSION -> "• Shizuku activo: falta permiso para Ahorro Extremo"
            ShellClient.Status.READY -> "✓ Shizuku listo"
        }
        statusText.setTextColor(
            if (st == ShellClient.Status.READY) Color.rgb(61, 220, 132)
            else Color.rgb(255, 120, 120)
        )
        shizukuButton.visibility = if (st == ShellClient.Status.READY) View.GONE else View.VISIBLE
        shizukuButton.text = if (st == ShellClient.Status.NOT_INSTALLED) "Instalar Shizuku" else "Abrir Shizuku"
    }

    fun onBusyChanged(isBusy: Boolean, title: String) {
        busyText.text = if (isBusy) title else ""
        busyText.visibility = if (isBusy) View.VISIBLE else View.GONE
        listOf(zzzButton, restrictButton, unrestrictButton, wakeAllButton, unlockGreyButton, analyzeButton).forEach {
            it.isEnabled = !isBusy
            it.alpha = if (isBusy) 0.5f else 1f
        }
    }

    private fun loadApps() {
        host.executeOnWorker {
            val apps = Apps.userApps(host.applicationContext, true)
            host.runOnUiThread {
                allApps = apps
                rebuildRows()
            }
        }
    }

    private fun rebuildRows() {
        val hardSet = Apps.protectedSet(host)
        val userProt = ZzzPrefs.userProtected(host)
        val hib = ZzzPrefs.hibernated(host)
        val rest = ZzzPrefs.restricted(host)
        val susp = ZzzPrefs.suspended(host)

        val groupHib = ArrayList<AppItem>()
        val groupProt = ArrayList<AppItem>()
        val groupOther = ArrayList<AppItem>()

        for (a in allApps) {
            val isHard = a.pkg in hardSet
            val isUserP = a.pkg in userProt
            if (isHard || isUserP) {
                selected.remove(a.pkg)
                groupProt += a
            } else if (a.pkg in hib || a.pkg in rest || a.pkg in susp) {
                groupHib += a
            } else {
                groupOther += a
            }
        }

        rows.clear()
        rows += RowItem.Header("En hibernación / Restringidas (" + groupHib.size + ")")
        groupHib.forEach { rows += RowItem.App(it, false, false, 0) }
        rows += RowItem.Header("Protegidas (sin autosuspensión) (" + groupProt.size + ")")
        groupProt.forEach { rows += RowItem.App(it, it.pkg in hardSet, it.pkg in userProt, 1) }
        rows += RowItem.Header("Activas / Otras (" + groupOther.size + ")")
        groupOther.forEach { rows += RowItem.App(it, false, false, 2) }

        adapter.notifyDataSetChanged()
        updateSummary()
    }

    private fun updateSummary(extra: String = "") {
        val base = "Seleccionadas: " + selected.size +
            (if (runningPkgs.isNotEmpty()) "   ·   " + runningPkgs.size + " apps en ejecución" else "")
        summaryText.text = if (extra.isEmpty()) base else "$base   ·   $extra"
    }

    private fun selectAll(select: Boolean) {
        selected.clear()
        if (select) {
            val hardSet = Apps.protectedSet(host)
            val userProt = ZzzPrefs.userProtected(host)
            for (a in allApps) {
                if (a.pkg !in hardSet && a.pkg !in userProt) {
                    selected += a.pkg
                }
            }
        }
        adapter.notifyDataSetChanged()
        updateSummary()
    }

    private fun selectableTargets(): List<String> {
        val hardSet = Apps.protectedSet(host)
        val userProt = ZzzPrefs.userProtected(host)
        return selected.filter { it !in hardSet && it !in userProt && Apps.validPkg(it) }
    }

    private fun runZzz() {
        val targets = selectableTargets()
        if (targets.isEmpty()) {
            host.toast("Selecciona al menos una app no protegida.")
            return
        }
        var closed = 0
        var skippedFrozen = 0
        host.runWithShell(
            "Cerrando " + targets.size + " apps…",
            action = { sh ->
                val everFrozen = Prefs.everFrozen(host)
                val hib = HashSet(ZzzPrefs.hibernated(host))
                for (pkg in targets) {
                    if (pkg in everFrozen) {
                        skippedFrozen++
                        continue
                    }
                    if (!Apps.validPkg(pkg)) continue
                    val r = sh.run("am force-stop " + pkg)
                    if (r.ok) {
                        hib += pkg
                        closed++
                        runningPkgs.remove(pkg)
                    }
                }
                ZzzPrefs.setHibernated(host, hib)
            },
            after = {
                selected.clear()
                rebuildRows()
                val msg = if (skippedFrozen > 0) {
                    "Cerradas: $closed. Omitidas por estar congeladas en Ahorro: $skippedFrozen."
                } else {
                    "Zzz listo: $closed apps cerradas."
                }
                host.toast(msg)
            }
        )
    }

    private fun applyRestrict(restrict: Boolean) {
        val targets = selectableTargets()
        if (targets.isEmpty()) {
            host.toast("Selecciona al menos una app no protegida.")
            return
        }
        val alsoSuspend = suspendSwitch.isChecked
        var count = 0
        var skippedFrozen = 0
        host.runWithShell(
            if (restrict) "Restringiendo apps…" else "Quitando restricciones y desbloqueando…",
            action = { sh ->
                val everFrozen = Prefs.everFrozen(host)
                val rest = HashSet(ZzzPrefs.restricted(host))
                val susp = HashSet(ZzzPrefs.suspended(host))
                val hib = HashSet(ZzzPrefs.hibernated(host))
                for (pkg in targets) {
                    if (restrict && pkg in everFrozen) {
                        skippedFrozen++
                        continue
                    }
                    if (!Apps.validPkg(pkg)) continue
                    if (restrict) {
                        sh.run("cmd appops set $pkg RUN_IN_BACKGROUND ignore")
                        sh.run("am set-standby-bucket $pkg restricted")
                        rest += pkg
                        if (alsoSuspend) {
                            val sr = sh.run("pm suspend --user 0 $pkg")
                            if (sr.ok) susp += pkg
                        }
                    } else {
                        sh.run("cmd appops set $pkg RUN_IN_BACKGROUND allow")
                        sh.run("am set-standby-bucket $pkg active")
                        val e = sh.run("pm enable --user 0 $pkg")
                        val u = sh.run("pm unsuspend --user 0 $pkg")
                        if (e.ok && u.ok) {
                            rest -= pkg
                            susp -= pkg
                            hib -= pkg
                            Prefs.removeEverFrozen(host, pkg)
                        }
                    }
                    count++
                }
                ZzzPrefs.setRestricted(host, rest)
                ZzzPrefs.setSuspended(host, susp)
                ZzzPrefs.setHibernated(host, hib)
            },
            after = {
                selected.clear()
                rebuildRows()
                val verb = if (restrict) "Restringidas" else "Restauradas"
                val msg = if (skippedFrozen > 0) {
                    "$verb: $count. Omitidas (congeladas por Ahorro): $skippedFrozen."
                } else {
                    "$verb: $count apps."
                }
                host.toast(msg)
            }
        )
    }

    private fun confirmWakeAll() {
        val touched = HashSet<String>().apply {
            addAll(ZzzPrefs.hibernated(host))
            addAll(ZzzPrefs.restricted(host))
            addAll(ZzzPrefs.suspended(host))
        }
        if (touched.isEmpty()) {
            AlertDialog.Builder(host)
                .setTitle("Despertar / Desbloquear todo")
                .setMessage("No hay apps guardadas en la lista de Zzz, pero puedo revisar y desbloquear cualquier app en plomo del teléfono ahora mismo.")
                .setPositiveButton("Desbloquear apps en plomo") { _, _ ->
                    host.runUnlockAllGreyApps { rebuildRows() }
                }
                .setNegativeButton("Cancelar", null)
                .show()
            return
        }
        AlertDialog.Builder(host)
            .setTitle("Despertar / Quitar todo")
            .setMessage("Se quitarán las restricciones, pausas y bloqueos de ${touched.size} apps (ejecutando siempre pm unsuspend y pm enable).")
            .setPositiveButton("Sí, quitar") { _, _ ->
                var done = 0
                host.runWithShell(
                    "Despertando y desbloqueando apps…",
                    action = { sh ->
                        val newRest = HashSet(ZzzPrefs.restricted(host))
                        val newSusp = HashSet(ZzzPrefs.suspended(host))
                        val newHib = HashSet(ZzzPrefs.hibernated(host))
                        for (pkg in touched) {
                            if (!Apps.validPkg(pkg)) {
                                newRest -= pkg; newSusp -= pkg; newHib -= pkg
                                continue
                            }
                            sh.run("cmd appops set $pkg RUN_IN_BACKGROUND allow")
                            sh.run("am set-standby-bucket $pkg active")
                            val e = sh.run("pm enable --user 0 $pkg")
                            val u = sh.run("pm unsuspend --user 0 $pkg")
                            val installed = sh.run("pm path $pkg", quiet = true).ok
                            if ((e.ok && u.ok) || !installed) {
                                newRest -= pkg
                                newSusp -= pkg
                                newHib -= pkg
                                Prefs.removeEverFrozen(host, pkg)
                                done++
                            }
                        }
                        ZzzPrefs.setRestricted(host, newRest)
                        ZzzPrefs.setSuspended(host, newSusp)
                        ZzzPrefs.setHibernated(host, newHib)
                    },
                    after = {
                        rebuildRows()
                        host.toast("Listo: $done apps despertadas y desbloqueadas.")
                    }
                )
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun analyzeRunning() {
        var found = 0
        host.runWithShell(
            "Analizando apps en ejecución…",
            action = { sh ->
                val psOut = sh.run("ps -A -o NAME", quiet = true).out
                val running = psOut.lines()
                    .map { it.trim().substringBefore(':') }
                    .filter { it.contains('.') }
                    .toSet()
                val thirdOut = sh.run("pm list packages -3", quiet = true).out
                val third = thirdOut.lines()
                    .map { it.trim().removePrefix("package:") }
                    .filter { it.isNotEmpty() }
                    .toSet()
                val hit = running.intersect(third)
                runningPkgs.clear()
                runningPkgs.addAll(hit)
                found = hit.size
            },
            after = {
                rebuildRows()
                host.toast("$found apps en ejecución")
            }
        )
    }

    private fun openSamsungDeepSleep() {
        val pm = host.packageManager
        val candidates = listOf(
            Intent().setComponent(
                ComponentName("com.samsung.android.lool", "com.samsung.android.sm.ui.battery.BatteryActivity")
            ),
            Intent().setComponent(
                ComponentName("com.android.settings", "com.android.settings.Settings\$PowerUsageSummaryActivity")
            ),
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
            Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS),
            Intent(Settings.ACTION_SETTINGS)
        )
        for (intent in candidates) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val resolved = runCatching { intent.resolveActivity(pm) != null }.getOrDefault(false)
            if (resolved) {
                val ok = runCatching { host.startActivity(intent); true }.getOrDefault(false)
                if (ok) return
            }
        }
        host.toast("No se pudo abrir la configuración de batería.")
    }

    private inner class ZzzAdapter : BaseAdapter() {
        override fun getCount(): Int = rows.size
        override fun getItem(position: Int): Any = rows[position]
        override fun getItemId(position: Int): Long = position.toLong()
        override fun getViewTypeCount(): Int = 2
        override fun getItemViewType(position: Int): Int =
            if (rows[position] is RowItem.Header) 0 else 1

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val row = rows[position]
            if (row is RowItem.Header) {
                val tv = (convertView as? TextView) ?: TextView(host).apply {
                    textSize = 14f
                    typeface = Typeface.DEFAULT_BOLD
                    setTextColor(Color.rgb(0, 229, 255))
                    setBackgroundColor(Color.rgb(18, 20, 32))
                    setPadding(host.dp(10), host.dp(8), host.dp(10), host.dp(8))
                }
                tv.text = row.title
                return tv
            }

            val appRow = row as RowItem.App
            val holder: AppHolder
            val root: LinearLayout
            if (convertView == null || convertView.tag !is AppHolder) {
                root = LinearLayout(host).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(host.dp(6), host.dp(6), host.dp(6), host.dp(6))
                    setBackgroundColor(Color.BLACK)
                }
                val cb = CheckBox(host)
                val iv = ImageView(host).apply {
                    layoutParams = LinearLayout.LayoutParams(host.dp(34), host.dp(34)).apply {
                        setMargins(host.dp(4), 0, host.dp(8), 0)
                    }
                }
                val textCol = LinearLayout(host).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                val nameTv = TextView(host).apply {
                    textSize = 14f
                    setTextColor(Color.WHITE)
                }
                val badgeTv = TextView(host).apply {
                    textSize = 11f
                    setTextColor(Color.rgb(150, 160, 180))
                }
                textCol.addView(nameTv)
                textCol.addView(badgeTv)

                val protBtn = Button(host).apply {
                    isAllCaps = false
                    textSize = 11f
                    setPadding(host.dp(8), host.dp(2), host.dp(8), host.dp(2))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, host.dp(34)
                    )
                }

                root.addView(cb)
                root.addView(iv)
                root.addView(textCol)
                root.addView(protBtn)

                holder = AppHolder(cb, iv, nameTv, badgeTv, protBtn)
                root.tag = holder
            } else {
                root = convertView as LinearLayout
                holder = convertView.tag as AppHolder
            }

            val pkg = appRow.item.pkg
            holder.iv.setImageDrawable(appRow.item.icon)
            holder.nameTv.text = appRow.item.label

            val badges = ArrayList<String>()
            if (pkg in runningPkgs) badges += "En ejecución"
            if (pkg in ZzzPrefs.hibernated(host)) badges += "Zzz"
            if (pkg in ZzzPrefs.restricted(host)) badges += "2° plano restringido"
            if (pkg in ZzzPrefs.suspended(host)) badges += "Pausada"
            if (appRow.hardProtected) badges += "Protegida"
            holder.badgeTv.text = badges.joinToString(" · ")
            holder.badgeTv.visibility = if (badges.isEmpty()) View.GONE else View.VISIBLE
            holder.badgeTv.setTextColor(
                if (pkg in runningPkgs) Color.rgb(61, 220, 132) else Color.rgb(170, 175, 190)
            )

            holder.cb.setOnCheckedChangeListener(null)
            val isProtected = appRow.hardProtected || appRow.userProtected
            holder.cb.isEnabled = !isProtected
            holder.cb.isChecked = !isProtected && pkg in selected
            holder.cb.setOnCheckedChangeListener { _, checked ->
                if (checked) selected += pkg else selected -= pkg
                updateSummary()
            }

            if (appRow.hardProtected) {
                holder.protBtn.visibility = View.INVISIBLE
                holder.protBtn.setOnClickListener(null)
            } else {
                holder.protBtn.visibility = View.VISIBLE
                holder.protBtn.text = if (appRow.userProtected) "Quitar protección" else "Proteger"
                holder.protBtn.setTextColor(
                    if (appRow.userProtected) Color.rgb(255, 180, 120) else Color.rgb(61, 220, 132)
                )
                holder.protBtn.setBackgroundColor(Color.rgb(30, 32, 44))
                holder.protBtn.setOnClickListener {
                    val up = HashSet(ZzzPrefs.userProtected(host))
                    if (appRow.userProtected) up -= pkg else up += pkg
                    ZzzPrefs.setUserProtected(host, up)
                    rebuildRows()
                }
            }
            return root
        }
    }

    private class AppHolder(
        val cb: CheckBox,
        val iv: ImageView,
        val nameTv: TextView,
        val badgeTv: TextView,
        val protBtn: Button
    )
}
