package com.machiav3lli.backup.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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

/**
 * Freezes (pm disable-user) or unfreezes (pm enable) apps in batch.
 *
 * [freeze] = true lists the apps that are still running, [freeze] = false lists
 * the apps that are currently disabled. Nothing is selected by default, the
 * action runs only after an explicit confirmation.
 */
@Composable
fun FreezePage(
    apps: List<AppEntry>,
    frozen: Set<String>,
    freeze: Boolean,
    includeSystem: Boolean,
    busy: Boolean,
    onBack: () -> Unit,
    onApply: (List<AppEntry>) -> Unit,
) {
    val checked = remember { mutableStateMapOf<String, Boolean>() }
    var askConfirm by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val candidates = remember(apps, frozen, freeze, includeSystem) {
        if (freeze) apps.filter { (includeSystem || !it.system) && it.pkg !in frozen }
        else apps.filter { it.pkg in frozen }
    }
    val visible = candidates.filter {
        query.isEmpty() ||
                it.label.contains(query, true) || it.pkg.contains(query, true)
    }
    val selected = candidates.filter { checked[it.pkg] == true }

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
                    text = if (freeze) "选择冻结程序" else "选择解冻程序",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "已选 ${selected.size} / ${candidates.size}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (visible.isNotEmpty()) {
                TextButton(onClick = { visible.forEach { checked[it.pkg] = true } }) {
                    Text("全选", style = MaterialTheme.typography.labelMedium)
                }
                TextButton(onClick = {
                    visible.forEach {
                        if (checked[it.pkg] == true) checked.remove(it.pkg) else checked[it.pkg] = true
                    }
                }) { Text("反选", style = MaterialTheme.typography.labelMedium) }
            }
        }

        Text(
            text = if (freeze)
                if (!includeSystem)
                    "只显示普通应用，冻结后会被禁用（pm disable-user），数据保留，随时可以解冻。"
                else "冻结后应用会被禁用（pm disable-user），桌面图标消失，数据保留。标「系统」的请谨慎冻。"
            else "下面是当前已冻结的应用，解冻后会恢复成正常安装状态。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
        )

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
                        text = if (query.isNotEmpty()) "没有匹配「$query」的程序。"
                        else if (freeze) "没有可以冻结的应用。" else "当前没有被冻结的应用。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            items(visible, key = { it.pkg }) { app ->
                val isChecked = checked[app.pkg] == true
                val isFrozen = app.pkg in frozen
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .toggleable(
                            value = isChecked,
                            role = Role.Checkbox,
                            onValueChange = { checked[app.pkg] = it }
                        ),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    ),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(checked = isChecked, onCheckedChange = null)
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = app.label,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = app.pkg + " · " + app.versionName +
                                        (if (app.system) " · 系统" else "") +
                                        (if (isFrozen) " · 已冻结" else " · 运行中"),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        Button(
            onClick = { askConfirm = true },
            enabled = !busy && selected.isNotEmpty(),
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Text(
                if (freeze) "冻结选中（${selected.size}）"
                else "解冻选中（${selected.size}）"
            )
        }
    }

    if (askConfirm) {
        AlertDialog(
            onDismissRequest = { askConfirm = false },
            title = { Text(if (freeze) "确认冻结" else "确认解冻") },
            text = {
                Text(
                    if (freeze)
                        "确定冻结选中的 ${selected.size} 个程序？冻结后桌面图标会消失，数据不会丢失，可随时解冻。"
                    else "确定解冻选中的 ${selected.size} 个程序？"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val targets = selected.toList()
                    askConfirm = false
                    onApply(targets)
                }) {
                    Text(if (freeze) "冻结" else "解冻", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { askConfirm = false }) { Text("取消") }
            }
        )
    }
}
