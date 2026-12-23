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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
 * Lists installed non-system apps that have no local backup, lets the user pick
 * some of them and uninstalls the selection after a explicit confirmation.
 */
@Composable
fun UninstallPage(
    apps: List<AppEntry>,
    busy: Boolean,
    onBack: () -> Unit,
    onUninstall: (List<AppEntry>) -> Unit,
    includeSystem: Boolean = false,
) {
    // only explicit picks are stored: uninstalling is destructive, nothing is
    // checked by default
    val checked = remember { mutableStateMapOf<String, Boolean>() }
    var askConfirm by remember { mutableStateOf(false) }
    val selected = apps.filter { checked[it.pkg] == true }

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
                    text = "卸载未备份程序",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "已选 ${selected.size} / ${apps.size}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (apps.isNotEmpty()) {
                TextButton(onClick = { apps.forEach { checked[it.pkg] = true } }) {
                    Text("全选", style = MaterialTheme.typography.labelMedium)
                }
                TextButton(onClick = {
                    apps.forEach {
                        if (checked[it.pkg] == true) checked.remove(it.pkg) else checked[it.pkg] = true
                    }
                }) { Text("反选", style = MaterialTheme.typography.labelMedium) }
            }
        }

        Text(
            text = if (includeSystem)
                "下面是备份不完整（本地或云端缺失）的应用，包含系统应用（标「系统」，谨慎卸载）；卸载会连应用数据一起删除。"
            else "下面是备份不完整（本地或云端缺失）的非系统应用，卸载会连应用数据一起删除。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
        )

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (apps.isEmpty()) {
                item {
                    Text(
                        text = "所有应用都有本地备份，没有需要卸载的。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            items(apps, key = { it.pkg }) { app ->
                val isChecked = checked[app.pkg] == true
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
                                        (if (app.system) " · 系统" else ""),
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
            Text("卸载选中（${selected.size}）")
        }
    }

    if (askConfirm) {
        AlertDialog(
            onDismissRequest = { askConfirm = false },
            title = { Text("确认卸载") },
            text = {
                Text(
                    "确定卸载选中的 ${selected.size} 个程序？" +
                            "应用数据会一起删除，卸载后无法恢复，除非云端还有备份。"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val targets = selected.toList()
                    askConfirm = false
                    onUninstall(targets)
                }) { Text("卸载", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { askConfirm = false }) { Text("取消") }
            }
        )
    }
}
