package dev.arnold.ahorroextremo

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.provider.Settings
import android.provider.Telephony
import android.telecom.TelecomManager

class AppItem(val pkg: String, val label: String, val icon: Drawable?)

object Apps {
    /** Never frozen, suspended, restricted, or force-stopped. */
    val HARD_PROTECTED = setOf(
        ShellClient.SHIZUKU_PACKAGE, "com.android.systemui", "com.android.settings",
        "com.samsung.android.dialer", "com.android.phone", "com.android.server.telecom",
        "com.samsung.android.incallui", "com.google.android.dialer", "com.android.providers.telephony",
        "com.samsung.android.messaging", "com.google.android.apps.messaging",
        "com.samsung.android.app.contacts", "com.android.contacts", "com.google.android.contacts",
        "com.google.android.gms", "com.android.vending", "com.sec.android.app.launcher", "android",
        "dev.arnold.ahorroextremo",
        "com.whatsapp", "com.whatsapp.w4b",
        "com.google.android.apps.photos",
        "cl.bancoestado.android", "cl.bancoestado.be"
    )

    /** Keywords for Chilean banks & essential finance apps protected by default. */
    val PROTECTED_KEYWORDS = listOf(
        "bancoestado", "santander", "bci", "bancochile", "scotiabank",
        "itau", "tenpo", "mach", "mercadopago", "mercado"
    )

    fun matchesProtectedKeyword(pkg: String): Boolean {
        val low = pkg.lowercase()
        return PROTECTED_KEYWORDS.any { low.contains(it) }
    }

    fun isSystem(ai: ApplicationInfo) =
        (ai.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0

    fun isSuspended(ai: ApplicationInfo): Boolean =
        (ai.flags and ApplicationInfo.FLAG_SUSPENDED) != 0

    fun defaultLauncher(c: Context): String? = runCatching {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        c.packageManager.resolveActivity(home, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
    }.getOrNull()

    fun defaultKeyboard(c: Context): String? = runCatching {
        Settings.Secure.getString(c.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.substringBefore('/')
    }.getOrNull()

    fun defaultDialer(c: Context): String? = runCatching {
        (c.getSystemService(Context.TELECOM_SERVICE) as TelecomManager).defaultDialerPackage
    }.getOrNull()

    fun defaultSms(c: Context): String? = runCatching { Telephony.Sms.getDefaultSmsPackage(c) }.getOrNull()

    /** Full protected set: hard list + this app + keyboard/launcher/dialer/SMS + banks + user's 6 allowed apps. */
    fun protectedSet(c: Context): Set<String> {
        val s = HashSet(HARD_PROTECTED)
        s += c.packageName
        s.addAll(Prefs.homeSlots(c))
        listOf(defaultLauncher(c), defaultKeyboard(c), defaultDialer(c), defaultSms(c)).forEach {
            if (!it.isNullOrBlank()) s += it
        }
        val installed = runCatching {
            c.packageManager.getInstalledApplications(PackageManager.MATCH_DISABLED_COMPONENTS)
        }.getOrDefault(emptyList())
        for (ai in installed) {
            if (matchesProtectedKeyword(ai.packageName)) s += ai.packageName
        }
        return s
    }

    fun isProtectedPackage(c: Context, pkg: String): Boolean {
        if (pkg in HARD_PROTECTED || pkg == c.packageName || matchesProtectedKeyword(pkg)) return true
        return pkg in protectedSet(c)
    }

    /** User-installed apps, sorted by name. */
    fun userApps(c: Context, withIcons: Boolean): List<AppItem> {
        val pm = c.packageManager
        val list = runCatching { pm.getInstalledApplications(PackageManager.MATCH_DISABLED_COMPONENTS) }.getOrDefault(emptyList())
        return list.filter { !isSystem(it) && it.packageName != c.packageName }
            .map { ai ->
                AppItem(ai.packageName, runCatching { pm.getApplicationLabel(ai).toString() }.getOrDefault(ai.packageName),
                    if (withIcons) runCatching { pm.getApplicationIcon(ai) }.getOrNull() else null)
            }
            .sortedBy { it.label.lowercase() }
    }

    /** All launchable installed apps (including Phone, Messages, Contacts, WhatsApp, Clock, etc.) for the "+ Añadir" picker. */
    fun launchableApps(c: Context, withIcons: Boolean): List<AppItem> {
        val pm = c.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = runCatching { pm.queryIntentActivities(intent, 0) }.getOrDefault(emptyList())
        val seen = HashSet<String>()
        val out = ArrayList<AppItem>(resolved.size)
        for (ri in resolved) {
            val pkg = ri.activityInfo?.packageName ?: continue
            if (pkg == c.packageName || !seen.add(pkg)) continue
            val label = runCatching { ri.loadLabel(pm).toString() }.getOrDefault(pkg)
            val icon = if (withIcons) runCatching { ri.loadIcon(pm) }.getOrNull() else null
            out += AppItem(pkg, label, icon)
        }
        return out.sortedBy { it.label.lowercase() }
    }

    fun loadAppItem(c: Context, pkg: String): AppItem? {
        val pm = c.packageManager
        val ai = runCatching { pm.getApplicationInfo(pkg, 0) }.getOrNull() ?: return null
        val label = runCatching { pm.getApplicationLabel(ai).toString() }.getOrDefault(pkg)
        val icon = runCatching { pm.getApplicationIcon(ai) }.getOrNull()
        return AppItem(pkg, label, icon)
    }

    private val PKG = Regex("^[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+$")
    fun validPkg(pkg: String) = PKG.matches(pkg)
}
