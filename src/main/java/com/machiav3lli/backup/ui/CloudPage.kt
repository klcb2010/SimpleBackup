package com.machiav3lli.backup.ui

import android.widget.Toast

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.machiav3lli.backup.Prefs

@Composable
fun CloudPage(
    busy: Boolean,
    onTest: () -> Unit,
    onDiagnose: () -> Unit,
    onSync: () -> Unit,
    onSyncDown: () -> Unit = {},
) {
    var type by remember { mutableStateOf(Prefs.cloudType) }
    var webdavUrl by remember { mutableStateOf(Prefs.webdavUrl) }
    var webdavUser by remember { mutableStateOf(Prefs.webdavUser) }
    var webdavPass by remember { mutableStateOf(Prefs.webdavPassword) }
    var smbHost by remember { mutableStateOf(Prefs.smbHost) }
    var smbShare by remember { mutableStateOf(Prefs.smbShare) }
    var smbPath by remember { mutableStateOf(Prefs.smbPath) }
    var smbUser by remember { mutableStateOf(Prefs.smbUser) }
    var smbPass by remember { mutableStateOf(Prefs.smbPassword) }
    var smbDomain by remember { mutableStateOf(Prefs.smbDomain) }
    var cloudFolder by remember { mutableStateOf(Prefs.cloudFolder) }
    val context = LocalContext.current

    /** writes the fields into Prefs, without any feedback */
    fun applyPrefs() {
        Prefs.cloudType = type
        Prefs.webdavUrl = webdavUrl
        Prefs.webdavUser = webdavUser
        Prefs.webdavPassword = webdavPass
        Prefs.smbHost = smbHost
        Prefs.smbShare = smbShare
        Prefs.smbPath = smbPath
        Prefs.smbUser = smbUser
        Prefs.smbPassword = smbPass
        Prefs.smbDomain = smbDomain
        Prefs.cloudFolder = cloudFolder.ifEmpty { "CloudBackup" }
    }

    fun save() {
        applyPrefs()
        Toast.makeText(context, "已保存", Toast.LENGTH_SHORT).show()
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column {
                Text(
                    text = "云同步",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "只支持一种云端：WebDAV 或 SMB",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            SectionCard(title = "云端类型") {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (type == "webdav") {
                        Button(onClick = { type = "webdav" }, modifier = Modifier.weight(1f)) {
                            Text("WebDAV")
                        }
                    } else {
                        OutlinedButton(
                            onClick = { type = "webdav" },
                            modifier = Modifier.weight(1f)
                        ) { Text("WebDAV") }
                    }
                    if (type == "smb") {
                        Button(onClick = { type = "smb" }, modifier = Modifier.weight(1f)) {
                            Text("SMB")
                        }
                    } else {
                        OutlinedButton(
                            onClick = { type = "smb" },
                            modifier = Modifier.weight(1f)
                        ) { Text("SMB") }
                    }
                }
            }
        }

        if (type == "webdav") {
            item {
                SectionCard(title = "WebDAV") {
                    OutlinedTextField(
                        value = webdavUrl,
                        onValueChange = { webdavUrl = it },
                        label = { Text("地址") },
                        placeholder = { Text("http://192.168.1.1:5005/dav") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = webdavUser,
                        onValueChange = { webdavUser = it },
                        label = { Text("用户名") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = webdavPass,
                        onValueChange = { webdavPass = it },
                        label = { Text("密码") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        if (type == "smb") {
            item {
                SectionCard(title = "SMB") {
                    OutlinedTextField(
                        value = smbHost,
                        onValueChange = { smbHost = it },
                        label = { Text("主机") },
                        placeholder = { Text("192.168.50.1") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = smbShare,
                        onValueChange = { smbShare = it },
                        label = { Text("共享名") },
                        placeholder = { Text("SD") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = smbPath,
                        onValueChange = { smbPath = it },
                        label = { Text("子路径（可空）") },
                        placeholder = { Text("backup/phone") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = smbUser,
                        onValueChange = { smbUser = it },
                        label = { Text("用户名") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = smbPass,
                        onValueChange = { smbPass = it },
                        label = { Text("密码") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = smbDomain,
                        onValueChange = { smbDomain = it },
                        label = { Text("域（可空）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        item {
            SectionCard(title = "云端文件夹") {
                OutlinedTextField(
                    value = cloudFolder,
                    onValueChange = { cloudFolder = it },
                    label = { Text("文件夹名") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "本地备份会原样上传到这个文件夹下：包名/时间戳/程序与数据",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            SectionCard(title = "操作") {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = { save() }, modifier = Modifier.weight(1f)) {
                        Text("保存")
                    }
                    OutlinedButton(
                        onClick = { applyPrefs(); onTest() },
                        enabled = !busy,
                        modifier = Modifier.weight(1f)
                    ) { Text("测试连接") }
                }
                Spacer(Modifier.height(6.dp))
                OutlinedButton(onClick = onDiagnose, modifier = Modifier.fillMaxWidth()) {
                    Text("诊断云端（写入日志）")
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { save(); onSync() },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth()
                ) { Text("同步本地备份到云端") }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { save(); onSyncDown() },
                    enabled = !busy,
                    modifier = Modifier.fillMaxWidth()
                ) { Text("同步云端备份到本地") }
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "两个方向都只补齐缺失的备份（按应用+时间戳比对），不会覆盖已有文件：本地→云端上传云端没有的，云端→本地下载本地没有的。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "当前：" + Prefs.cloudSummary(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
