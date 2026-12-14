package com.machiav3lli.backup.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.machiav3lli.backup.Prefs

private val COMPRESSION_OPTIONS = listOf(1 to "最快", 6 to "标准", 9 to "最高")
private val SIZE_LIMITS = listOf(0 to "无限制", 50 to "50 MB", 100 to "100 MB", 500 to "500 MB", 1024 to "1 GB")

@Composable
fun BackupSettingsPage(onBack: () -> Unit) {
    var encrypt by remember { mutableStateOf(Prefs.encryptData) }
    var password by remember { mutableStateOf(Prefs.encryptPassword) }
    var passwordSaved by remember { mutableStateOf<String?>(null) }
    var level by remember { mutableStateOf(Prefs.compressionLevel) }
    var perms by remember { mutableStateOf(Prefs.restorePermissions) }
    var special by remember { mutableStateOf(Prefs.restoreSpecial) }
    var skipFail by remember { mutableStateOf(Prefs.skipInstallFailure) }
    var stopFirst by remember { mutableStateOf(Prefs.stopBeforeBackup) }
    var ssaid by remember { mutableStateOf(Prefs.restoreSsaid) }
    var limit by remember { mutableStateOf(Prefs.dataSizeLimitMb) }
    var cache by remember { mutableStateOf(Prefs.backupCache) }
    var downgrade by remember { mutableStateOf(Prefs.allowDowngrade) }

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
            Text(
                text = "应用备份",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
        }

        LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                SectionCard(title = "加密与压缩") {
                    SwitchRow(
                        "加密应用数据备份",
                        "默认使用 AES-256-GCM 加密",
                        encrypt
                    ) {
                        encrypt = it
                        Prefs.encryptData = it
                    }
                    if (encrypt) {
                        OutlinedTextField(
                            value = password,
                            onValueChange = {
                                password = it
                                passwordSaved = null
                            },
                            label = { Text("加密密码") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Button(
                                onClick = {
                                    Prefs.encryptPassword = password
                                    passwordSaved = if (password.isEmpty()) "密码已清空"
                                    else "密码已保存"
                                }
                            ) { Text("保存密码") }
                            Text(
                                text = passwordSaved ?: "改完密码记得点保存",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (passwordSaved != null)
                                    MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "还原加密备份时要用同一个密码；密码丢了备份就打不开。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Text("压缩级别", style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        COMPRESSION_OPTIONS.forEach { (value, label) ->
                            if (level == value) {
                                Button(
                                    onClick = {
                                        level = value
                                        Prefs.compressionLevel = value
                                    },
                                    modifier = Modifier.weight(1f)
                                ) { Text(label) }
                            } else {
                                OutlinedButton(
                                    onClick = {
                                        level = value
                                        Prefs.compressionLevel = value
                                    },
                                    modifier = Modifier.weight(1f)
                                ) { Text(label) }
                            }
                        }
                    }
                }
            }

            item {
                Text(
                    text = "应用数据",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 4.dp, top = 4.dp)
                )
            }

            item {
                SectionCard {
                    SwitchRow(
                        "还原运行权限",
                        "还原已备份文件的属主与权限",
                        perms
                    ) {
                        perms = it
                        Prefs.restorePermissions = it
                    }
                    SwitchRow(
                        "还原特殊权限和附加数据",
                        "SELinux 上下文与数据目录权限",
                        special
                    ) {
                        special = it
                        Prefs.restoreSpecial = it
                    }
                    SwitchRow(
                        "还原应用 SSAID（Android 8.0 及以上）",
                        "还原每个应用的 Android 设备 ID，设备 ID 变了导致还原异常时有用。" +
                                "\n注意：启用后，还原这类应用需要重启设备才能生效。",
                        ssaid
                    ) {
                        ssaid = it
                        Prefs.restoreSsaid = it
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("为应用程序数据备份设置大小限制", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        text = "超过限制的应用只备份 APK，不备份数据",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SIZE_LIMITS.take(3).forEach { (mb, label) ->
                            LimitButton(
                                modifier = Modifier.weight(1f),
                                label = label,
                                selected = limit == mb
                            ) {
                                limit = mb
                                Prefs.dataSizeLimitMb = mb
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SIZE_LIMITS.drop(3).forEach { (mb, label) ->
                            LimitButton(
                                modifier = Modifier.weight(1f),
                                label = label,
                                selected = limit == mb
                            ) {
                                limit = mb
                                Prefs.dataSizeLimitMb = mb
                            }
                        }
                        Spacer(Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(10.dp))
                    SwitchRow(
                        "备份前停止应用",
                        "先停止正在运行的应用再打包数据，避免数据不一致和残留的 profile 锁文件",
                        stopFirst
                    ) {
                        stopFirst = it
                        Prefs.stopBeforeBackup = it
                    }
                    SwitchRow(
                        "备份应用缓存",
                        "应用缓存一般不需要备份，需要时再打开",
                        cache
                    ) {
                        cache = it
                        Prefs.backupCache = it
                    }
                    SwitchRow(
                        "无需卸载即可降级应用",
                        "使用 pm install -d 在已安装的应用上降级",
                        downgrade
                    ) {
                        downgrade = it
                        Prefs.allowDowngrade = it
                    }
                    SwitchRow(
                        "安装失败自动跳过",
                        "APK 装不上（如 32 位应用装在 64 位系统）时跳过这个应用，继续还原下一个",
                        skipFail
                    ) {
                        skipFail = it
                        Prefs.skipInstallFailure = it
                    }
                }
            }
        }
    }
}

@Composable
private fun SwitchRow(
    label: String,
    summary: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = label, style = MaterialTheme.typography.bodyMedium)
            if (summary.isNotEmpty()) {
                Text(
                    text = summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun LimitButton(
    modifier: Modifier = Modifier,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
    val height = 40.dp
    if (selected) {
        Button(
            onClick = onClick,
            modifier = modifier.height(height),
            shape = shape,
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
        ) {
            Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
    } else {
        OutlinedButton(
            onClick = onClick,
            modifier = modifier.height(height),
            shape = shape,
            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
        ) {
            Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
    }
}
