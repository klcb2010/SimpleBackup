package com.machiav3lli.backup.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.machiav3lli.backup.BackupEngine
import com.machiav3lli.backup.Prefs
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun formatBytes(bytes: Long): String {
    if (bytes <= 0) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var index = 0
    while (value >= 1024 && index < units.lastIndex) {
        value /= 1024
        index++
    }
    return String.format(Locale.US, "%.1f %s", value, units[index])
}

fun formatTime(millis: Long): String =
    SimpleDateFormat("MM-dd HH:mm", Locale.US).format(Date(millis))

@Composable
fun SectionCard(
    title: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(18.dp),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            if (title != null) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.height(10.dp))
            }
            content()
        }
    }
}

@Composable
fun HomePage(
    appsCount: Int,
    backups: List<BackupEngine.Entry>,
    cloudCount: Int,
    rootOk: Boolean?,
    storage: Pair<Long, Long>,
    busy: Boolean,
    cloudReady: Boolean,
    onOpenApps: (Boolean) -> Unit,
    onOpenPending: () -> Unit,
    onOpenOrphanRestore: () -> Unit,
    onOpenBackups: (Boolean) -> Unit,
    onDeleteBackups: (Boolean) -> Unit,
    onOpenFreeze: () -> Unit,
    onOpenUnfreeze: () -> Unit,
    onDeleteOrphanBackups: () -> Unit,
    onUninstallUnbacked: () -> Unit,
) {
    val (available, total) = storage
    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column {
                Text(
                    text = "主页",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = "应用备份 · 云同步",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MiniCard(
                    modifier = Modifier.weight(1f),
                    label = "ROOT",
                    value = when (rootOk) {
                        true -> "已授权"
                        false -> "未授权"
                        null -> "检测中"
                    },
                    color = when (rootOk) {
                        true -> Color(0xFF22C55E)
                        false -> MaterialTheme.colorScheme.error
                        null -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
                MiniCard(
                    modifier = Modifier.weight(1f),
                    label = "应用",
                    value = "$appsCount 个",
                    color = MaterialTheme.colorScheme.onSurface
                )
                MiniCard(
                    modifier = Modifier.weight(1f),
                    label = "本地",
                    value = "${backups.size} 份",
                    color = MaterialTheme.colorScheme.onSurface
                )
                MiniCard(
                    modifier = Modifier.weight(1f),
                    label = "云端",
                    value = "$cloudCount 份",
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }

        item {
            SectionCard(title = "存储") {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = formatBytes(available),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "可用 / 共 " + formatBytes(total),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (total > 0) {
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        progress = { ((total - available).toFloat() / total).coerceIn(0f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "云端：" + Prefs.cloudSummary(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "目录：" + Prefs.backupDir,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            SectionCard(title = "快捷操作") {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = { onOpenApps(false) },
                        modifier = Modifier.weight(1f)
                    ) { Text("选择程序备份") }
                    OutlinedButton(
                        onClick = { onOpenApps(true) },
                        modifier = Modifier.weight(1f)
                    ) { Text("选择程序还原") }
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = onOpenPending,
                        modifier = Modifier.weight(1f)
                    ) { Text("待备份的程序") }
                    OutlinedButton(
                        onClick = onOpenOrphanRestore,
                        enabled = !busy,
                        modifier = Modifier.weight(1f)
                    ) { Text("还原尚未安装") }
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = { onOpenBackups(false) },
                        modifier = Modifier.weight(1f)
                    ) { Text("查看本地备份") }
                    OutlinedButton(
                        onClick = { onOpenBackups(true) },
                        enabled = !busy && cloudReady,
                        modifier = Modifier.weight(1f)
                    ) { Text("查看云端备份") }
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = { onDeleteBackups(false) },
                        enabled = !busy,
                        modifier = Modifier.weight(1f)
                    ) { Text("删除本地备份") }
                    OutlinedButton(
                        onClick = { onDeleteBackups(true) },
                        enabled = !busy && cloudReady,
                        modifier = Modifier.weight(1f)
                    ) { Text("删除云端备份") }
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = onOpenFreeze,
                        enabled = !busy,
                        modifier = Modifier.weight(1f)
                    ) { Text("选择冻结程序") }
                    OutlinedButton(
                        onClick = onOpenUnfreeze,
                        enabled = !busy,
                        modifier = Modifier.weight(1f)
                    ) { Text("选择解冻程序") }
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = onDeleteOrphanBackups,
                        enabled = !busy,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp)
                    ) { Text("删除未安装备份") }
                    OutlinedButton(
                        onClick = onUninstallUnbacked,
                        enabled = !busy,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp)
                    ) { Text("卸载未备份程序") }
                }
            }
        }
    }
}

@Composable
private fun MiniCard(
    modifier: Modifier = Modifier,
    label: String,
    value: String,
    color: Color,
) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 14.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = color
            )
        }
    }
}
