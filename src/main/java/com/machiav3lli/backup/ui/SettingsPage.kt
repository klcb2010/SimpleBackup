package com.machiav3lli.backup.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import android.widget.Toast
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.machiav3lli.backup.BuildConfig
import com.machiav3lli.backup.Prefs

@Composable
fun SettingsPage(
    backupDir: String,
    appsCount: Int,
    onPickDir: () -> Unit,
    onOpenBackupSettings: () -> Unit,
    onOpenLogs: () -> Unit,
    onRetentionChange: (Int) -> Unit,
    onSaveDir: (String) -> Unit,
    onUseDefaultDir: () -> Unit,
    onRefresh: () -> Unit,
) {
    val context = LocalContext.current
    var dir by remember { mutableStateOf(backupDir) }
    var apk by remember { mutableStateOf(Prefs.backupApk) }
    var data by remember { mutableStateOf(Prefs.backupData) }
    var system by remember { mutableStateOf(Prefs.includeSystem) }
    var maxBackups by remember { mutableStateOf(Prefs.maxBackupsPerApp) }
    var retention by remember { mutableStateOf(Prefs.logRetentionDays) }
    var keepAwake by remember { mutableStateOf(Prefs.keepAwake) }

    LaunchedEffect(backupDir) {
        dir = backupDir
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column {
                Text(
                    text = "设置",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "备份内容、目录与信息",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            SectionCard(title = "备份目录") {
                OutlinedTextField(
                    value = dir,
                    onValueChange = { dir = it },
                    label = { Text("路径") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onPickDir, modifier = Modifier.weight(1f)) {
                        Text("选择")
                    }
                    OutlinedButton(onClick = { onSaveDir(dir) }, modifier = Modifier.weight(1f)) {
                        Text("保存")
                    }
                    OutlinedButton(onClick = {
                        onUseDefaultDir()
                        dir = Prefs.backupDir
                    }, modifier = Modifier.weight(1f)) {
                        Text("恢复默认")
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "默认 /storage/emulated/0/backups，不存在会自动创建；备份通过 root 写入，也可以改成其他路径。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            SectionCard(title = "应用备份") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "加密、压缩与还原选项",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            text = "加密应用数据 · 压缩级别 · 还原权限 · SSAID · 缓存 · 降级",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(onClick = onOpenBackupSettings) { Text("进入") }
                }
            }
        }

        item {
            SectionCard(title = "备份内容") {
                SwitchRow("备份 APK", apk) {
                    apk = it
                    Prefs.backupApk = it
                    onRefresh()
                }
                SwitchRow("备份应用数据", data) {
                    data = it
                    Prefs.backupData = it
                    onRefresh()
                }
                SwitchRow("列表中包含系统应用（共 $appsCount 项）", system) {
                    system = it
                    Prefs.includeSystem = it
                    onRefresh()
                }
            }
        }

        item {
            SectionCard(title = "运行") {
                SwitchRow("备份还原不息屏", keepAwake) {
                    keepAwake = it
                    Prefs.keepAwake = it
                }
                Text(
                    text = "开启后，备份或还原进行中屏幕保持常亮。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            SectionCard(title = "备份数量") {
                Text(
                    text = "每个应用保留的备份份数，超出的自动删除最旧的那份",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (1..5).forEach { count ->
                        CountButton(
                            modifier = Modifier.weight(1f),
                            label = "$count",
                            selected = maxBackups == count
                        ) {
                            if (maxBackups != count) {
                                maxBackups = count
                                Prefs.maxBackupsPerApp = count
                                Toast.makeText(context, "已保存：每个应用保留 $count 份备份", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (6..10).forEach { count ->
                        CountButton(
                            modifier = Modifier.weight(1f),
                            label = "$count",
                            selected = maxBackups == count
                        ) {
                            if (maxBackups != count) {
                                maxBackups = count
                                Prefs.maxBackupsPerApp = count
                                Toast.makeText(context, "已保存：每个应用保留 $count 份备份", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                }
            }
        }

        item {
            SectionCard(title = "云端") {
                Text(
                    text = Prefs.cloudSummary(),
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "在底栏「云同步」里配置 WebDAV 或 SMB。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            SectionCard(title = "日志") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "备份与还原日志",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            text = "自动清理：" + if (retention == 0) "不清理"
                            else "$retention 天",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(onClick = onOpenLogs) { Text("查看") }
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(1, 3, 7, 0).forEach { days ->
                        CountButton(
                            modifier = Modifier.weight(1f),
                            label = if (days == 0) "不清理" else "$days 天",
                            selected = retention == days
                        ) {
                            retention = days
                            onRetentionChange(days)
                        }
                    }
                }
            }
        }

        item {
            SectionCard(title = "关于") {
                Text(
                    text = "简单备份 " + BuildConfig.VERSION_NAME,
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "还原不校验设备 ID。只要备份的加密特征与当前版本一致" +
                            "（cipher=none，compression=gzip）就能直接还原；" +
                            "不匹配时会明确提示原因。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f)
        )
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun CountButton(
    modifier: Modifier = Modifier,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
    if (selected) {
        Button(
            onClick = onClick,
            modifier = modifier.height(40.dp),
            shape = shape,
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
        ) { Text(label, style = MaterialTheme.typography.labelMedium) }
    } else {
        OutlinedButton(
            onClick = onClick,
            modifier = modifier.height(40.dp),
            shape = shape,
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
        ) { Text(label, style = MaterialTheme.typography.labelMedium) }
    }
}
