package app.odhod.oem

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import java.util.Locale

enum class OemFamily {
    REALME_OPPO_ONEPLUS,
    XIAOMI_HYPEROS,
    VIVO_IQOO,
    HUAWEI_HONOR,
    SAMSUNG,
    GENERIC,
}

/**
 * Offline, zero-telemetry OEM background-reliability helper for Realme (Realme UI / ColorOS),
 * Oppo, OnePlus, Xiaomi / Redmi / POCO (MIUI / HyperOS), Vivo / iQOO, Huawei / Honor, and Samsung.
 */
object OemCompatibility {

    fun detectOemFamily(
        manufacturer: String = Build.MANUFACTURER.orEmpty(),
        brand: String = Build.BRAND.orEmpty(),
    ): OemFamily {
        val m = manufacturer.lowercase(Locale.ROOT)
        val b = brand.lowercase(Locale.ROOT)
        fun has(vararg keys: String): Boolean = keys.any { m.contains(it) || b.contains(it) }
        return when {
            has("realme", "oppo", "oneplus") -> OemFamily.REALME_OPPO_ONEPLUS
            has("xiaomi", "redmi", "poco", "blackshark") -> OemFamily.XIAOMI_HYPEROS
            has("vivo", "iqoo") -> OemFamily.VIVO_IQOO
            has("huawei", "honor") -> OemFamily.HUAWEI_HONOR
            has("samsung") -> OemFamily.SAMSUNG
            else -> OemFamily.GENERIC
        }
    }

    fun isAggressiveBackgroundOem(family: OemFamily = detectOemFamily()): Boolean =
        family != OemFamily.GENERIC

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        return runCatching { pm.isIgnoringBatteryOptimizations(context.packageName) }.getOrDefault(false)
    }

    internal fun autoStartComponentsFor(family: OemFamily): List<ComponentName> = when (family) {
        OemFamily.REALME_OPPO_ONEPLUS -> listOf(
            ComponentName("com.oplus.battery", "com.oplus.powermanager.fuelgaue.PowerUsageModelActivity"),
            ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
            ComponentName("com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity"),
            ComponentName("com.oppo.safe", "com.oppo.safe.permission.startup.StartupAppListActivity"),
            ComponentName("com.oneplus.security", "com.oneplus.security.chainlaunch.view.ChainLaunchAppListActivity"),
        )
        OemFamily.XIAOMI_HYPEROS -> listOf(
            ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
            ComponentName("com.miui.powerkeeper", "com.miui.powerkeeper.ui.HiddenAppsConfigActivity"),
        )
        OemFamily.VIVO_IQOO -> listOf(
            ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"),
            ComponentName("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.AddWhiteListActivity"),
            ComponentName("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager"),
        )
        OemFamily.HUAWEI_HONOR -> listOf(
            ComponentName("com.hihonor.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
            ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
            ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.optimize.process.ProtectActivity"),
        )
        OemFamily.SAMSUNG -> listOf(
            ComponentName("com.samsung.android.lool", "com.samsung.android.sm.battery.ui.BatteryActivity"),
            ComponentName("com.samsung.android.sm_cn", "com.samsung.android.sm.ui.ram.AutoRunActivity"),
        )
        OemFamily.GENERIC -> emptyList()
    }

    fun findAutoStartIntent(
        context: Context,
        family: OemFamily = detectOemFamily(),
    ): Intent? {
        val pm = context.packageManager
        for (component in autoStartComponentsFor(family)) {
            val intent = Intent().setComponent(component).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val resolved = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.resolveActivity(intent, PackageManager.ResolveInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    pm.resolveActivity(intent, 0)
                }
            }.getOrNull()
            if (resolved != null) return intent
        }
        return null
    }

    fun openBatterySettings(context: Context) {
        val batteryIntent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val launched = runCatching {
            context.startActivity(batteryIntent)
            true
        }.getOrDefault(false)
        if (!launched) {
            openAppDetailsSettings(context)
        }
    }

    fun openAutoStartOrAppSettings(context: Context, family: OemFamily = detectOemFamily()) {
        val oemIntent = findAutoStartIntent(context, family)
        if (oemIntent != null && runCatching { context.startActivity(oemIntent); true }.getOrDefault(false)) {
            return
        }
        openAppDetailsSettings(context)
    }

    fun openAppDetailsSettings(context: Context) {
        val details = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", context.packageName, null),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(details) }
    }
}
