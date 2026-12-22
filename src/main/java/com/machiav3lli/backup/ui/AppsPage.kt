package com.machiav3lli.backup.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.machiav3lli.backup.AppEntry
import com.machiav3lli.backup.BackupEngine
import com.machiav3lli.backup.Prefs

const val SOURCE_LOCAL = 0
const val SOURCE_CLOUD = 1
const val SOURCE_BOTH = 2

@Composable
fun AppsPage(
    apps: List<AppEntry>,
    restore: Boolean,
    backups: List<BackupEngine.Entry>,
    cloudBackups: List<BackupEngine.Entry>,
    cloudLoading: Boolean,
    restoreSource: Int,
    onRestoreSource: (Int) -> Unit,
    busy: Boolean,
    onBack: () -> Unit,
    onBackup: (List<AppEntry>, Boolean, Boolean, Boolean, Boolean) -> Unit,
    onRestore: (List<BackupEngine.Entry>, Boolean, Boolean) -> Unit,
    pendingOnly: Boolean = false,
    resetKey: Int = 0,
    cloudReady: Boolean = false,
) {
    val sourceEntries = remember(backups, cloudBackups, restoreSource) {
        if (restoreSource == SOURCE_CLOUD) cloudBackups else backups
    }
    // every version of every app, newest first (with "保留 N 份" older versions
    // are still on disk and must be selectable when restoring)
    val allBackups = remember(sourceEntries) {
        sourceEntries.sortedWith(
            compareBy<BackupEngine.Entry> { it.label.lowercase() }
                .thenByDescending { it.time }
        )
    }
    val latestBackups = remember(allBackups) {
        allBackups.groupBy { it.pkg }
            .mapNotNull { (_, list) -> list.maxByOrNull { it.time } }
            .sortedBy { it.label.lowercase() }
    }
    val latestDirs = remember(latestBackups) { latestBackups.map { it.dir }.toSet() }
    var query by remember { mutableStateOf("") }
    // what to include, everything selected by default
    var doApk by remember { mutableStateOf(true) }
    var doData by remember { mutableStateOf(true) }
    // backup target: device and cloud are independent, both on by default
    var toDevice by remember { mutableStateOf(true) }
    var toCloud by remember { mutableStateOf(true) }
    // explicit tick overrides; without one, backup mode selects everything and
    // restore mode selects the newest backup of each app
    val overrides = remember { mutableStateMapOf<String, Boolean>() }

    // an unreachable cloud must not stay highlighted
    LaunchedEffect(cloudReady, cloudLoading, restoreSource) {
        if (restore && restoreSource == SOURCE_CLOUD && !cloudReady && !cloudLoading) {
            onRestoreSource(SOURCE_LOCAL)
        }
    }
    LaunchedEffect(cloudReady) {
        if (!cloudReady) toCloud = false
    }

    // clears the ticks after a batch job finished
    fun isChecked(key: String): Boolean =
        overrides[key] ?: (if (restore) key in latestDirs else true)

    fun setChecked(key: String, checked: Boolean) {
        overrides[key] = checked
        if (restore && checked) {
            // one version per app: ticking another version switches to it
            val pkg = allBackups.firstOrNull { it.dir == key }?.pkg ?: return
            allBackups.forEach {
                if (it.pkg == pkg && it.dir != key) overrides[it.dir] = false
            }
        }
    }

    val localPkgs = remember(backups) { backups.map { it.pkg }.toSet() }
    val cloudPkgs = remember(cloudBackups) { cloudBackups.map { it.pkg }.toSet() }

    var recentOnly by remember { mutableStateOf(false) }

    // apps missing a backup in any of the destinations currently selected above
    val baseApps = if (pendingOnly) {
        apps.filter { app ->
            (toDevice && app.pkg !in localPkgs) || (toCloud && app.pkg !in cloudPkgs)
        }
    } else apps

    LaunchedEffect(resetKey) {
        // after a batch job start from an empty selection, never from "all"
        if (resetKey <= 0) return@LaunchedEffect
        if (restore) allBackups.forEach { overrides[it.dir] = false }
        else baseApps.forEach { overrides[it.pkg] = false }
    }

    // "最近更新": only the apps whose package changed during the last three
    // days, newest first - right after an update those are the ones to back up
    val recentCut = System.currentTimeMillis() - 3L * 24 * 60 * 60 * 1000
    val visibleApps = if (recentOnly)
        baseApps.filter { it.updatedAt >= recentCut }.sortedByDescending { it.updatedAt }
    else baseApps

    val filteredApps = visibleApps.filter {
        query.isEmpty() ||
                it.label.contains(query, true) || it.pkg.contains(query, true)
    }
    val filteredBackups = allBackups.filter {
        query.isEmpty() ||
                it.label.contains(query, true) || it.pkg.contains(query, true)
    }

    val selectedApps = visibleApps.filter { isChecked(it.pkg) }
    val selectedBackups = allBackups.filter { isChecked(it.dir) }
    val total = if (restore) allBackups.size else visibleApps.size
    val selectedCount = if (restore) selectedBackups.size else selectedApps.size

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Filled.ArrowBack, contentDescription = "返回")
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = when {
                        pendingOnly -> "待备份的程序"
                        restore -> "选择要还原的应用"
                        else -> "选择要备份的应用"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "已选 $selectedCount / $total",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            TextButton(onClick = {
                if (restore) {
                    // one version per app -> select the newest of each
                    allBackups.forEach { e -> overrides[e.dir] = e.dir in latestDirs }
                } else visibleApps.forEach { overrides[it.pkg] = true }
            }) {
                Text("全选", style = MaterialTheme.typography.labelMedium)
            }
            TextButton(onClick = {
                if (restore) {
                    allBackups.forEach { overrides[it.dir] = false }
                } else {
                    visibleApps.forEach { overrides[it.pkg] = !isChecked(it.pkg) }
                }
            }) { Text(if (restore) "清空" else "反选", style = MaterialTheme.typography.labelMedium) }
        }

        // where: restore source (local / cloud) or backup target (local / cloud, both on)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (restore) "来源" else "位置",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (restore) {
                SourceButton("本地", restoreSource == SOURCE_LOCAL) {
                    onRestoreSource(SOURCE_LOCAL)
                }
                SourceButton("云端", restoreSource == SOURCE_CLOUD) {
                    onRestoreSource(SOURCE_CLOUD)
                }
            } else {
                SourceButton("本地", toDevice) { toDevice = !toDevice }
                SourceButton("云端", toCloud) { toCloud = !toCloud }
                if (pendingOnly) {
                    Text(
                        text = "已备份 本地 ${localPkgs.size} · 云端 ${cloudPkgs.size}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (!toDevice && !toCloud) {
                    Text(
                        text = "至少选一项",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }

        if (restore && restoreSource == SOURCE_CLOUD) {
            Text(
                text = if (cloudLoading) "正在刷新云端备份"
                else "云端备份：${cloudBackups.size} 份",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("搜索") },
            singleLine = true,
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { query = "" }) {
                        Icon(Icons.Filled.Clear, contentDescription = "清空")
                    }
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        )

        key(recentOnly) {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
            ) {
            if (restore) {
                if (filteredBackups.isEmpty()) {
                    item {
                        Text(
                            text = if (restoreSource == SOURCE_CLOUD)
                                "云端还没有可还原的备份（先在「云同步」里同步一次）。"
                            else "还没有可还原的备份。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
                items(filteredBackups, key = { it.dir }) { entry ->
                    SelectRow(
                        title = entry.label + (if (entry.dir in latestDirs) "（最新）" else ""),
                        subtitle = entry.pkg + " · " + entry.versionName +
                                " · " + formatTime(entry.time) +
                                " · " + (if (entry.remote) "云端" else "本地") +
                                (if (entry.hasApk) " · APK" else "") +
                                (if (entry.hasData) " · 数据" else ""),
                        checked = isChecked(entry.dir),
                        onToggle = { setChecked(entry.dir, it) }
                    )
                }
            } else {
                if (filteredApps.isEmpty()) {
                    item {
                        Text(
                            text = if (recentOnly) "最近 3 天没有更新过的程序。"
                            else if (pendingOnly) "所选位置都已备份齐全，没有待备份的应用。"
                            else "没有应用（可能还没给 root，或过滤掉了系统应用）。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
                    items(filteredApps, key = { it.pkg }) { app ->
                        SelectRow(
                            title = app.label,
                            subtitle = app.pkg + " · " + app.versionName +
                                    if (app.updatedAt > 0)
                                        " · " + java.text.SimpleDateFormat("MM-dd", java.util.Locale.getDefault())
                                            .format(java.util.Date(app.updatedAt))
                                    else "",
                            checked = isChecked(app.pkg),
                            onToggle = { setChecked(app.pkg, it) }
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "包含",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            SourceButton("程序", doApk) { doApk = !doApk }
            SourceButton("数据", doData) { doData = !doData }
            if (!restore) {
                SourceButton("最近更新", recentOnly) { recentOnly = !recentOnly }
            }
            if (!doApk && !doData) {
                Text(
                    text = "至少选一项",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Button(
                onClick = {
                    if (restore) onRestore(selectedBackups, doApk, doData)
                    else onBackup(selectedApps, doApk, doData, toDevice, toCloud)
                },
                enabled = !busy && selectedCount > 0 && (doApk || doData) &&
                        (restore || toDevice || toCloud),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    if (restore) "还原选中（$selectedCount）"
                    else "备份选中（$selectedCount）"
                )
            }
        }
    }
}

@Composable
private fun SourceButton(label: String, selected: Boolean, onClick: () -> Unit) {
    if (selected) {
        Button(onClick = onClick) { Text(label) }
    } else {
        OutlinedButton(onClick = onClick) { Text(label) }
    }
}

@Composable
private fun SelectRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp)
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = onToggle)
            .padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Spacer(Modifier.width(4.dp))
        Box(modifier = Modifier.weight(1f)) {
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
