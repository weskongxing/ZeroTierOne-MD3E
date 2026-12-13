package io.legado.app.feature.zerotier.system

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import io.legado.app.utils.toastOnUi

object BackgroundKeepAliveHelper {

    fun isIgnoringBatteryOptimizations(context: Context): Boolean {
        val pm = context.getSystemService(PowerManager::class.java) ?: return false
        return runCatching { pm.isIgnoringBatteryOptimizations(context.packageName) }
            .getOrDefault(false)
    }

    fun openAppKeepAliveSettings(context: Context) {
        val pkg = context.packageName
        val appLabel = runCatching {
            context.packageManager.getApplicationLabel(context.applicationInfo).toString()
        }.getOrDefault("ZeroTier One")

        val candidates = listOf(
            // Xiaomi / HyperOS per-app battery saver config
            Intent().apply {
                component = ComponentName(
                    "com.miui.powerkeeper",
                    "com.miui.powerkeeper.ui.HiddenAppsConfigActivity",
                )
                putExtra("package_name", pkg)
                putExtra("package_label", appLabel)
            },
            // Standard Android & ColorOS/OnePlus App Battery Usage / Power Management
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
            // System Battery / Power Usage Summary
            Intent(Intent.ACTION_POWER_USAGE_SUMMARY),
            // Vivo / iQOO power saving manager
            Intent().apply {
                component = ComponentName(
                    "com.iqoo.powersaving",
                    "com.iqoo.powersaving.PowerSavingManagerActivity",
                )
            },
            // Huawei / Honor startup & battery management
            Intent().apply {
                component = ComponentName(
                    "com.huawei.systemmanager",
                    "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity",
                )
            },
            // Last-resort fallback: current-app details page
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", pkg, null)
            },
        )

        for (intent in candidates) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val resolved = runCatching {
                context.packageManager.resolveActivity(intent, 0)
            }.getOrNull()
            if (resolved?.activityInfo?.exported == true) {
                val started = runCatching { context.startActivity(intent) }.isSuccess
                if (started) return
            }
        }

        // Last-resort direct start of APPLICATION_DETAILS_SETTINGS without exported pre-check
        val fallback = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", pkg, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(fallback) }.onFailure {
            context.toastOnUi("无法打开系统后台保活设置页面，请手动在系统设置中查找本应用")
        }
    }
}
