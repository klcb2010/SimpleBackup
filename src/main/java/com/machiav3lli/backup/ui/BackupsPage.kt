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
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.machiav3lli.backup.BackupEngine

@Composable
fun BackupsPage(
    entries: List<BackupEngine.Entry>,
    remote: Boolean,
    deleteMode: Boolean,
    busy: Boolean,
    onBack: () -> Unit,
    onRestore: (BackupEngine.Entry) -> Unit,
    onDeleteOne: (BackupEngine.Entry) -> Unit,
    onDeleteSelected: (List<BackupEngine.Entry>) -> Unit,
    restoreMode: Boolean = false,
    onRestoreSelected: (List<BackupEngine.Entry>, Boolean, Boolean) -> Unit = { _, _, _ -> },
    title: String? = null,
) {
    var detail by remember { mutableStateOf<BackupEngine.Entry?>(null) }
    var askDelete by remember { mutableStateOf<List<BackupEngine.Entry>>(emptyList()) }
    var askSingle by remember { mutableStateOf(false) }
    var doApk by remember { mutableStateOf(true) }
    var doData by remember { mutableStateOf(true) }
    val selectable = deleteMode || restoreMode
    // only unchecked items are stored, so everything is selected by default
    val unchecked = remember { mutableStateMapOf<String, Boolean>() }
    val selected = entries.filter { unchecked[it.dir] != true }

    var query by remember { mutableStateOf("") }
    val visible = entries.filter {
        query.isEmpty() ||
                it.label.contains(query, true) || it.pkg.contains(query, true)
    }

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
                    text = title ?: when {
                        restoreMode -> "还原尚未安装"
                        deleteMode -> if (remote) "删除云端备份" else "删除本地备份"
                        else -> if (remote) "云端备份" else "本地备份"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = if (selectable) "已选 ${selected.size} / ${visible.size}"
                    else "共 ${visible.size} 份",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (selectable && entries.isNotEmpty()) {
                TextButton(onClick = {
                    visible.forEach { unchecked.remove(it.dir) }
                }) {
                    Text("全选", style = MaterialTheme.typography.labelMedium)
                }
                TextButton(onClick = {
                    visible.forEach {
                        if (unchecked[it.dir] != true) unchecked[it.dir] = true else unchecked.remove(it.dir)
                    }
                }) { Text("反选", style = MaterialTheme.typography.labelMedium) }
            }
        }

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("搜索应用名或包名") },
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

        key(query) {
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
            if (visible.isEmpty()) {
                item {
                    Text(
                        text = if (entries.isNotEmpty()) "没有匹配「$query」的备份。"
                        else when {
                            restoreMode -> "所有程序都已安装，无需还原。"
                            title != null -> "没有应用已卸载的备份。"
                            remote -> "云端还没有有效的备份。"
                            else -> "还没有本地备份。回主页点「选择程序备份」。"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            items(visible, key = { it.dir }) { entry ->
                val isChecked = unchecked[entry.dir] != true
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (selectable) {
                                Modifier.toggleable(
                                    value = isChecked,
                                    role = Role.Checkbox,
                                    onValueChange = {
                                        if (it) unchecked.remove(entry.dir)
                                        else unchecked[entry.dir] = true
                                    }
                                )
                            } else {
                                Modifier.clickable { detail = entry }
                            }
                        ),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    ),
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (selectable) {
                                Checkbox(checked = isChecked, onCheckedChange = null)
                                Spacer(Modifier.width(4.dp))
                            }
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
                        if (!selectable) {
                            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick = { onRestore(entry) }, enabled = !busy) {
                                    Text("还原")
                                }
                                TextButton(onClick = {
                                    askSingle = true
                                    askDelete = listOf(entry)
                                }, enabled = !busy) {
                                    Text("删除", color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                    }
                    }
                }
            }
        }

        if (restoreMode) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "包含",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(onClick = { doApk = !doApk }) {
                    Text(if (doApk) "程序 ✓" else "程序")
                }
                TextButton(onClick = { doData = !doData }) {
                    Text(if (doData) "数据 ✓" else "数据")
                }
                if (!doApk && !doData) {
                    Text(
                        text = "至少选一项",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }

        if (selectable && entries.isNotEmpty()) {
            Button(
                onClick = {
                    if (restoreMode) {
                        onRestoreSelected(selected.toList(), doApk, doData)
                    } else {
                        askSingle = false
                        askDelete = selected.toList()
                    }
                },
                enabled = !busy && selected.isNotEmpty() &&
                        (if (restoreMode) (doApk || doData) else true),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp)
            ) {
                Text(
                    if (restoreMode) "还原选中（${selected.size}）"
                    else "删除选中（${selected.size}）"
                )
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
                    askSingle = true
                    askDelete = listOf(current)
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
                                (if (current.hasSsaid) " SSAID" else "") +
                                (if (current.hasPerms) " 权限" else "") +
                                (if (current.hasDe) " 附加" else ""),
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text("签名：" + current.signature, style = MaterialTheme.typography.bodySmall)
                    Text("位置：" + current.dir, style = MaterialTheme.typography.bodySmall)
                }
            }
        )
    }

    if (askDelete.isNotEmpty()) {
        val targets = askDelete
        val single = askSingle
        AlertDialog(
            onDismissRequest = { askDelete = emptyList() },
            confirmButton = {
                TextButton(onClick = {
                    askDelete = emptyList()
                    if (single) onDeleteOne(targets[0]) else onDeleteSelected(targets)
                }) { Text("删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { askDelete = emptyList() }) { Text("取消") }
            },
            title = { Text("确认删除") },
            text = {
                Text(
                    if (targets.size == 1)
                        "确定删除「${targets[0].label}」的这份备份？删除后无法恢复。"
                    else "确定删除选中的 ${targets.size} 份备份？删除后无法恢复。"
                )
            }
        )
    }
}
