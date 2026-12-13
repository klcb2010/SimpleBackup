package com.machiav3lli.backup

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build

data class AppEntry(
    val pkg: String,
    val label: String,
    val versionName: String,
    val versionCode: Long,
    val system: Boolean,
    val installed: Boolean = true,
    /** when the installed package was last updated (0 when unknown) */
    val updatedAt: Long = 0L,
)

object Apps {
    @Suppress("DEPRECATION")
    fun load(context: Context, includeSystem: Boolean): List<AppEntry> {
        val pm = context.packageManager
        val packages = runCatching { pm.getInstalledPackages(PackageManager.GET_META_DATA) }
            .getOrDefault(emptyList())
        return packages.mapNotNull { info ->
            val appInfo = info.applicationInfo ?: return@mapNotNull null
            val system = (appInfo.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            if (system && !includeSystem) return@mapNotNull null
            val label = runCatching { appInfo.loadLabel(pm).toString() }
                .getOrDefault(info.packageName)
            AppEntry(
                pkg = info.packageName,
                label = label,
                versionName = info.versionName ?: "",
                versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P)
                    info.longVersionCode else info.versionCode.toLong(),
                system = system,
                updatedAt = info.lastUpdateTime,
            )
        }.sortedBy { it.label.lowercase() }
    }
}
