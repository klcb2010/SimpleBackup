package com.machiav3lli.backup.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.machiav3lli.backup.BackupEngine

@Composable
fun BackupsPage(
    backups: List<BackupEngine.Entry>,
    busy: Boolean,
    onBack: () -> Unit,
    onRestore: (BackupEngine.Entry) -> Unit,
    onDelete: (BackupEngine.Entry) -> Unit,
) {
    var detail by remember { mutableStateOf<BackupEngine.Entry?>(null) }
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
                    text = "备份",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "共 ${backups.size} 份",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (backups.isEmpty()) {
                item {
                    Text(
                        text = "还没有备份。回主页点「选择备份」或「全部备份」。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            items(backups, key = { it.dir }) { entry ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { detail = entry },
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    ),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = entry.label.take(1),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = entry.label,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = entry.pkg + " · " + entry.versionName,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = if (entry.sizeBytes > 0) formatBytes(entry.sizeBytes) else "",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = formatTime(entry.time) +
                                    " · " + (if (entry.remote) "云端" else "本地") +
                                    " · " + (if (entry.hasApk) "APK" else "") +
                                    (if (entry.hasApk && entry.hasData) "+" else "") +
                                    (if (entry.hasData) "数据" else "") +
                                    " · " + entry.signature,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = { onRestore(entry) }, enabled = !busy) {
                                Text("还原")
                            }
                            TextButton(onClick = { onDelete(entry) }, enabled = !busy) {
                                Text("删除", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
    }

    val current = detail
    if (current != null) {
        AlertDialog(
            onDismissRequest = { detail = null },
            confirmButton = {
                TextButton(onClick = {
                    detail = null
                    onRestore(current)
                }) { Text("还原") }
            },
            dismissButton = {
                TextButton(onClick = {
                    detail = null
                    onDelete(current)
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            title = { Text(current.label) },
            text = {
                Column {
                    Text("包名：" + current.pkg, style = MaterialTheme.typography.bodySmall)
                    Text("版本：" + current.versionName, style = MaterialTheme.typography.bodySmall)
                    Text("时间：" + formatTime(current.time), style = MaterialTheme.typography.bodySmall)
                    Text("大小：" + formatBytes(current.sizeBytes), style = MaterialTheme.typography.bodySmall)
                    Text(
                        "内容：" + (if (current.hasApk) "APK " else "") +
                                (if (current.hasData) "数据" else "") +
                                (if (current.hasSsaid) " SSAID" else ""),
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text("签名：" + current.signature, style = MaterialTheme.typography.bodySmall)
                    Text("位置：" + current.dir, style = MaterialTheme.typography.bodySmall)
                }
            }
        )
    }
}
