package com.machiav3lli.backup

import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import android.os.Environment
import android.os.StatFs
import androidx.activity.ComponentActivity
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.machiav3lli.backup.ui.AppsPage
import com.machiav3lli.backup.ui.CloudPage
import com.machiav3lli.backup.ui.HomePage
import com.machiav3lli.backup.ui.BackupSettingsPage
import com.machiav3lli.backup.ui.BackupsPage
import com.machiav3lli.backup.ui.LogPage
import com.machiav3lli.backup.ui.SOURCE_CLOUD
import com.machiav3lli.backup.ui.SOURCE_LOCAL
import com.machiav3lli.backup.ui.FreezePage
import com.machiav3lli.backup.ui.SettingsPage
import com.machiav3lli.backup.ui.UninstallPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            CloudBackupTheme {
                AppRoot()
            }
        }
    }
}

@Composable
fun CloudBackupTheme(content: @Composable () -> Unit) {
    val colors = darkColorScheme(
        primary = Color(0xFF3B82F6),
        onPrimary = Color.White,
        secondary = Color(0xFF22C55E),
        background = Color(0xFF0B0F14),
        onBackground = Color(0xFFE8EDF3),
        surface = Color(0xFF121821),
        onSurface = Color(0xFFE8EDF3),
        surfaceVariant = Color(0xFF1B2430),
        onSurfaceVariant = Color(0xFF9AA6B2),
        error = Color(0xFFEF4444),
    )
    MaterialTheme(colorScheme = colors, content = content)
}

@Composable
fun AppRoot() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var tab by remember { mutableStateOf(0) }
    var appsMode by remember { mutableStateOf<Int?>(null) } // null: main, 0: backup, 1: restore
    var apps by remember { mutableStateOf<List<AppEntry>>(emptyList()) }
    var backups by remember { mutableStateOf<List<BackupEngine.Entry>>(emptyList()) }
    var rootOk by remember { mutableStateOf<Boolean?>(null) }
    var storage by remember { mutableStateOf(0L to 0L) }
    var progressTitle by remember { mutableStateOf<String?>(null) }
    var progressDone by remember { mutableStateOf(0) }
    var progressTotal by remember { mutableStateOf(0) }
    var progressMessage by remember { mutableStateOf("") }
    var progressLabel by remember { mutableStateOf("") }
    var toast by remember { mutableStateOf<String?>(null) }
    var appsKey by remember { mutableStateOf(0) }
    var selectionReset by remember { mutableStateOf(0) }
    var refreshTick by remember { mutableStateOf(0) }
    var backupsKey by remember { mutableStateOf(0) }
    var restoreSource by remember { mutableStateOf(SOURCE_LOCAL) }
    var cloudBackups by remember { mutableStateOf<List<BackupEngine.Entry>>(emptyList()) }
    var cloudLoading by remember { mutableStateOf(false) }
    var showLogs by remember { mutableStateOf(false) }
    var showBackupSettings by remember { mutableStateOf(false) }
    var showBackups by remember { mutableStateOf(false) }
    var showOrphanRestore by remember { mutableStateOf(false) }
    var showOrphanDelete by remember { mutableStateOf(false) }
    var showUninstall by remember { mutableStateOf(false) }
    var freezeMode by remember { mutableStateOf<Boolean?>(null) } // true: freeze, false: unfreeze
    var frozenPkgs by remember { mutableStateOf<Set<String>>(emptySet()) }
    var freezeApps by remember { mutableStateOf<List<AppEntry>>(emptyList()) }

    var backupsRemote by remember { mutableStateOf(false) }
    var backupsDeleteMode by remember { mutableStateOf(false) }
    var askDeleteTarget by remember { mutableStateOf<Boolean?>(null) }
    var logs by remember { mutableStateOf<List<Logging.Entry>>(emptyList()) }
    var logDetail by remember { mutableStateOf<Pair<String, String>?>(null) }

    fun isInstalled(pkg: String): Boolean =
        runCatching { context.packageManager.getPackageInfo(pkg, 0) }.isSuccess

    /**
     * Installed non-system apps whose backup is not complete: missing locally or
     * (when a cloud is configured) missing in the cloud. Falls back to local only
     * when no cloud is configured.
     */
    val uninstallCandidates = remember(apps, backups, cloudBackups) {
        val local = backups.map { it.pkg }.toSet()
        val cloudConfigured = Prefs.cloudType != "none" && cloudBackups.isNotEmpty()
        val cloud = if (cloudConfigured) cloudBackups.map { it.pkg }.toSet() else local
        // `apps` already honors 设置→包含系统应用, so system apps show up here
        // exactly when the user enabled that switch
        apps.filter { it.pkg !in local || it.pkg !in cloud }
    }

    /** backups (local and cloud) whose app is no longer installed */
    val orphanBackups = remember(backups, cloudBackups, refreshTick) {
        (backups + cloudBackups)
            .filter { !isInstalled(it.pkg) }
            .distinctBy { it.dir }
    }

    LaunchedEffect(appsKey) {
        apps = withContext(Dispatchers.IO) { Apps.load(context, Prefs.includeSystem) }
    }

    LaunchedEffect(backupsKey) {
        val loaded = withContext(Dispatchers.IO) {
            coroutineScope {
                val backupsD = async { BackupEngine.listBackups(Prefs.backupDir) }
                val rootD = async { Shell.rootAvailable() }
                val storageD = async {
                    runCatching {
                        val stat = StatFs(Environment.getExternalStorageDirectory().absolutePath)
                        stat.availableBytes to stat.totalBytes
                    }.getOrDefault(0L to 0L)
                }
                HomeSnapshot(backups = backupsD.await(), root = rootD.await(), storage = storageD.await())
            }
        }
        backups = loaded.backups
        rootOk = loaded.root
        storage = loaded.storage
    }

    fun reload() {
        backupsKey++
    }

    fun reloadApps() {
        appsKey++
    }

    // refresh when coming back from other apps / installers, so counts are never stale
    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    var firstResume by remember { mutableStateOf(true) }
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                if (firstResume) {
                    firstResume = false
                } else {
                    reload()
                    reloadApps()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    /** Bottom navigation must always land on a real tab, not on a sub page. */
    fun goTab(index: Int) {
        tab = index
        appsMode = null
        showLogs = false
        showBackups = false
        showOrphanRestore = false
        showOrphanDelete = false
        showUninstall = false
        freezeMode = null
        showBackupSettings = false
    }

    val dirPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            val path = treeUriToPath(context, uri)
            val pathError = path?.let { Prefs.backupDirError(it) }
            if (path == null) {
                toast = "这个位置无法转换成路径，请手动输入（例如 /sdcard/backups）"
            } else if (pathError != null) {
                toast = pathError
            } else {
                Prefs.backupDir = path
                if (Shell.rootAvailable()) Shell.mkdirs(path)
                toast = "备份目录：" + path
                reload()
            }
        }
    }

    fun loadCloudBackups() {
        val target = CloudFactory.current()
        if (target == null) {
            toast = "还没有配置云端，请到「云同步」页配置"
            return
        }
        if (cloudLoading) return
        cloudLoading = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                CloudCatalog.load(target) { }
            }
            cloudLoading = false
            result.onSuccess { list ->
                cloudBackups = list
            }
            result.onFailure { toast = it.message ?: "读取云端备份失败" }
        }
    }

    LaunchedEffect(backupsKey, tab) {
        if (tab != 0) return@LaunchedEffect
        val target = CloudFactory.current() ?: return@LaunchedEffect
        if (cloudLoading) return@LaunchedEffect
        cloudLoading = true
        val loaded = withContext(Dispatchers.IO) {
            CloudCatalog.load(target) { }
        }.getOrNull()
        cloudLoading = false
        if (loaded != null) cloudBackups = loaded
    }

    LaunchedEffect(showLogs) {
        if (!showLogs) return@LaunchedEffect
        logs = withContext(Dispatchers.IO) {
            Logging.cleanup(Prefs.logRetentionDays)
            Logging.list()
        }
    }

    LaunchedEffect(showBackups, backupsRemote) {
        if (!showBackups) return@LaunchedEffect
        reload()
        reloadApps()
        if (backupsRemote && !cloudLoading) loadCloudBackups()
    }

    LaunchedEffect(showOrphanRestore) {
        if (!showOrphanRestore) return@LaunchedEffect
        refreshTick++
        reload()
    }

    LaunchedEffect(appsMode) {
        if (appsMode == null) return@LaunchedEffect
        refreshTick++
        reload()
        reloadApps()
    }

    LaunchedEffect(appsMode) {
        if (appsMode != 2 || cloudLoading || cloudBackups.isNotEmpty()) return@LaunchedEffect
        val target = CloudFactory.current() ?: return@LaunchedEffect
        cloudLoading = true
        val loaded = withContext(Dispatchers.IO) { CloudCatalog.load(target) { } }.getOrNull()
        cloudLoading = false
        if (loaded != null) cloudBackups = loaded
    }

    LaunchedEffect(appsMode, restoreSource) {
        if (appsMode == 1 && restoreSource != SOURCE_LOCAL &&
            cloudBackups.isEmpty() && !cloudLoading
        ) {
            loadCloudBackups()
        }
    }

    fun runTask(
        title: String,
        refreshApps: Boolean = false,
        block: suspend (log: (String) -> Unit, tick: (Int, Int, String) -> Unit) -> Unit,
    ) {
        if (progressTitle != null) return
        val window = if (Prefs.keepAwake) (context as? MainActivity)?.window else null
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        progressTitle = title
        progressDone = 0
        progressTotal = 0
        progressMessage = ""
        progressLabel = ""
        val logFile = Logging.begin(title)
        scope.launch {
            val log: (String) -> Unit = { line ->
                progressMessage = line
                Logging.append(logFile, line)
            }
            val tick: (Int, Int, String) -> Unit = { done, total, msg ->
                progressDone = done
                progressTotal = total
                if (msg.isNotEmpty()) progressMessage = msg
                progressLabel = if (msg == "完成") "" else msg
            }
            val result = withContext(Dispatchers.IO) { runCatching { block(log, tick) } }
            result.exceptionOrNull()?.let { log("错误：" + (it.message ?: it.toString())) }
            Logging.end(logFile)
            if (logFile == null) {
                log("注意：日志文件未能创建（" + (Logging.initError() ?: "未知原因") + "）")
            }
            logs = withContext(Dispatchers.IO) {
                Logging.cleanup(Prefs.logRetentionDays)
                Logging.list()
            }
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            progressTitle = null
            selectionReset++
            refreshTick++
            reload()
            if (refreshApps) reloadApps()
        }
    }

    fun restoreEntries(entries: List<BackupEngine.Entry>, apk: Boolean, data: Boolean) {
        runTask("还原 ${entries.size} 个应用（${contentLabel(apk, data)}）") { log, tick ->
            val target = CloudFactory.current()
            var ok = 0
            for ((index, original) in entries.withIndex()) {
                tick(index, entries.size, original.label)
                log(
                    "[${index + 1}/${entries.size}] ${original.label}" +
                            if (original.remote) "（云端）" else ""
                )
                var item = original
                if (original.remote) {
                    if (target == null) {
                        log("  失败：云端未配置")
                        continue
                    }
                    val fetched = CloudRestore.fetch(
                        original,
                        File(context.cacheDir, "cloud_restore"),
                        target,
                        log
                    )
                    if (fetched == null) {
                        log("  失败：云端文件下载失败")
                        continue
                    }
                    item = fetched
                }
                val result = BackupEngine.restore(item, apk, data, log)
                if (result.isSuccess) {
                    ok++
                } else {
                    log("  失败：" + (result.exceptionOrNull()?.message ?: ""))
                    if (!Prefs.skipInstallFailure) {
                        log("已中止：设置里关闭了「安装失败自动跳过」")
                        if (original.remote) runCatching { File(item.dir).deleteRecursively() }
                        break
                    }
                }
                if (original.remote) {
                    // the downloaded copy is only needed while restoring this app
                    runCatching { File(item.dir).deleteRecursively() }
                }
            }
            log("完成：成功 $ok / ${entries.size}")
            tick(entries.size, entries.size, "完成")
            withContext(Dispatchers.Main) {
                Toast.makeText(
                    context,
                    if (ok == entries.size) "还原完成：$ok / ${entries.size}"
                    else "还原完成：成功 $ok，失败 ${entries.size - ok}（原因见日志）",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    fun deleteEntry(entry: BackupEngine.Entry) {
        runTask("删除备份 ${entry.label}") { log, tick ->
            var ok = false
            if (entry.remote) {
                val target = CloudFactory.current()
                if (target == null) {
                    log("失败：云端未配置")
                } else if (target.delete(entry.dir)) {
                    CloudCatalog.removeFromIndex(target, listOf(entry.dir), log)
                    log("已删除云端 ${entry.dir}")
                    ok = true
                } else {
                    log("删除失败：${entry.dir}")
                }
            } else {
                ok = BackupEngine.delete(entry)
                if (ok) log("已删除 ${entry.dir}") else log("删除失败：${entry.dir}")
            }
            tick(1, 1, "完成")
            withContext(Dispatchers.Main) {
                Toast.makeText(
                    context,
                    if (ok) "已删除「${entry.label}」的备份" else "删除失败，原因见日志",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    fun deleteMany(list: List<BackupEngine.Entry>) {
        runTask("删除 ${list.size} 份备份") { log, tick ->
            val target = CloudFactory.current()
            var ok = 0
            val removed = ArrayList<String>()
            for ((index, item) in list.withIndex()) {
                tick(index, list.size, item.label)
                val done = if (item.remote) {
                    if (target == null) false else target.delete(item.dir)
                } else {
                    BackupEngine.delete(item)
                }
                if (done) {
                    ok++
                    removed.add(item.dir)
                } else {
                    log("删除失败：${item.pkg}/${item.stamp}")
                }
            }
            if (removed.isNotEmpty()) {
                cloudBackups = cloudBackups.filter { it.dir !in removed }
                CloudFactory.current()?.let { CloudCatalog.removeFromIndex(it, removed, log) }
            }
            log("完成：删除 $ok / ${list.size}")
            tick(list.size, list.size, "完成")
            withContext(Dispatchers.Main) {
                Toast.makeText(
                    context,
                    when {
                        ok == list.size -> "已删除 $ok 份备份"
                        ok == 0 -> "删除失败，原因见日志"
                        else -> "已删除 $ok 份，${list.size - ok} 份失败（见日志）"
                    },
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    fun uninstallApps(targets: List<AppEntry>) {
        runTask("卸载 ${targets.size} 个程序", refreshApps = true) { log, tick ->
            log("共 ${targets.size} 个")
            var ok = 0
            for ((index, app) in targets.withIndex()) {
                tick(index, targets.size, app.label)
                val result = Shell.run("pm uninstall ${app.pkg}", 120)
                if (result.output.contains("Success")) {
                    ok++
                    log("已卸载 ${app.pkg}")
                } else {
                    log("卸载失败 ${app.pkg}：" + result.output.trim().take(120))
                }
            }
            log("完成：卸载 $ok / ${targets.size}")
            tick(targets.size, targets.size, "完成")
        }
    }

    LaunchedEffect(showOrphanDelete) {
        if (!showOrphanDelete) return@LaunchedEffect
        reload()
        val target = CloudFactory.current() ?: return@LaunchedEffect
        if (cloudLoading) return@LaunchedEffect
        cloudLoading = true
        val loaded = withContext(Dispatchers.IO) { CloudCatalog.load(target) { } }.getOrNull()
        cloudLoading = false
        if (loaded != null) cloudBackups = loaded
    }

    LaunchedEffect(showUninstall) {
        if (!showUninstall) return@LaunchedEffect
        reload()
        reloadApps()
        val target = CloudFactory.current() ?: return@LaunchedEffect
        if (cloudLoading) return@LaunchedEffect
        cloudLoading = true
        val loaded = withContext(Dispatchers.IO) { CloudCatalog.load(target) { } }.getOrNull()
        cloudLoading = false
        if (loaded != null) cloudBackups = loaded
    }

    fun loadFreezeState() {
        scope.launch {
            val frozen = withContext(Dispatchers.IO) { Shell.disabledPackages() }
            val list = withContext(Dispatchers.IO) { Apps.load(context, true) }
            frozenPkgs = frozen
            freezeApps = list
        }
    }

    fun applyFreeze(targets: List<AppEntry>, freeze: Boolean) {
        runTask(
            if (freeze) "冻结 ${targets.size} 个程序" else "解冻 ${targets.size} 个程序",
            refreshApps = true
        ) { log, tick ->
            var ok = 0
            for ((index, app) in targets.withIndex()) {
                tick(index, targets.size, app.label)
                if (Shell.setFrozen(app.pkg, freeze)) {
                    ok++
                    log((if (freeze) "已冻结 " else "已解冻 ") + app.pkg)
                } else {
                    log("失败 " + app.pkg)
                }
            }
            log("完成：${ok} / ${targets.size}")
            tick(targets.size, targets.size, "完成")
            val frozen = Shell.disabledPackages()
            val list = Apps.load(context, true)
            withContext(Dispatchers.Main) {
                frozenPkgs = frozen
                freezeApps = list
            }
        }
    }

    LaunchedEffect(freezeMode) {
        if (freezeMode == null) return@LaunchedEffect
        loadFreezeState()
    }

    fun backupAll() {
        runTask("备份全部应用") { log, tick ->
            val dirError = Prefs.backupDirError(Prefs.backupDir)
            if (dirError != null) {
                log("错误：$dirError")
                log("请到 设置 → 备份目录 改成子目录，例如 /storage/emulated/0/backups")
                return@runTask
            }
            val targets = apps.filter { !(it.pkg == context.packageName) }
            log("共 ${targets.size} 个应用")
            var ok = 0
            for ((index, app) in targets.withIndex()) {
                tick(index, targets.size, app.label)
                log("[${index + 1}/${targets.size}] ${app.label}")
                val result = BackupEngine.backup(
                    context, Prefs.backupDir, app,
                    Prefs.backupApk, Prefs.backupData, log
                )
                if (result.isSuccess) ok++ else log("  失败：" + (result.exceptionOrNull()?.message ?: ""))
            }
            log("完成：成功 $ok / ${targets.size}")
            tick(targets.size, targets.size, "完成")
        }
    }

    val pendingTitle = progressTitle
    if (pendingTitle != null) {
        AlertDialog(
            onDismissRequest = { },
            confirmButton = { },
            title = { Text(pendingTitle) },
            text = {
                Column {
                    if (progressTotal > 0) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "已完成 $progressDone / $progressTotal",
                                style = MaterialTheme.typography.titleMedium
                            )
                            if (progressLabel.isNotEmpty()) {
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = progressLabel,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        LinearProgressIndicator(
                            progress = {
                                (progressDone.toFloat() / progressTotal).coerceIn(0f, 1f)
                            },
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    if (progressMessage.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = progressMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 3
                        )
                    }
                }
            }
        )
    }

    val askDel = askDeleteTarget
    if (askDel != null) {
        AlertDialog(
            onDismissRequest = { askDeleteTarget = null },
            title = { Text("清理备份") },
            text = {
                Text(
                    if (askDel) "将打开云端备份列表，勾选后才会删除。确定继续？"
                    else "将打开本地备份列表，勾选后才会删除。确定继续？"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    askDeleteTarget = null
                    backupsRemote = askDel
                    backupsDeleteMode = true
                    showBackups = true
                }) { Text("继续") }
            },
            dismissButton = {
                TextButton(onClick = { askDeleteTarget = null }) { Text("取消") }
            }
        )
    }

    val currentToast = toast
    if (currentToast != null) {
        AlertDialog(
            onDismissRequest = { toast = null },
            confirmButton = { TextButton(onClick = { toast = null }) { Text("好") } },
            title = { Text("提示") },
            text = { Text(currentToast) }
        )
    }

    val activity = context as? MainActivity
    val currentDetail = logDetail
    if (currentDetail != null) {
        AlertDialog(
            onDismissRequest = { logDetail = null },
            confirmButton = {
                TextButton(onClick = { logDetail = null }) { Text("关闭") }
            },
            title = { Text(currentDetail.first.removeSuffix(".log")) },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 460.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = currentDetail.second,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        )
    }

    BackHandler {
        when {
            appsMode != null -> appsMode = null
            showBackupSettings -> showBackupSettings = false
            showBackups      -> showBackups = false
            showOrphanRestore -> showOrphanRestore = false
            showOrphanDelete -> showOrphanDelete = false
            showUninstall -> showUninstall = false
            freezeMode != null -> freezeMode = null
            showLogs         -> showLogs = false
            tab != 0         -> tab = 0
            else             -> activity?.finish()
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            if (appsMode == null) {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                    NavigationBarItem(
                        selected = tab == 0,
                        onClick = { goTab(0) },
                        icon = { Icon(Icons.Filled.Home, contentDescription = "主页") },
                        label = { Text("主页") }
                    )
                    NavigationBarItem(
                        selected = tab == 1,
                        onClick = { goTab(1) },
                        icon = { Icon(Icons.Filled.Refresh, contentDescription = "云同步") },
                        label = { Text("云同步") }
                    )
                    NavigationBarItem(
                        selected = tab == 2,
                        onClick = { goTab(2) },
                        icon = { Icon(Icons.Filled.Settings, contentDescription = "设置") },
                        label = { Text("设置") }
                    )
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            val mode = appsMode
            when {
                mode != null -> AppsPage(
                    apps = apps,
                    restore = mode == 1,
                    pendingOnly = mode == 2,
                    resetKey = selectionReset,
                    cloudReady = Prefs.cloudType != "none" && cloudBackups.isNotEmpty(),
                    backups = backups,
                    cloudBackups = cloudBackups,
                    cloudLoading = cloudLoading,
                    restoreSource = restoreSource,
                    onRestoreSource = { source ->
                        restoreSource = source
                        if (source == SOURCE_CLOUD) loadCloudBackups()
                    },
                    busy = progressTitle != null,
                    onBack = { appsMode = null },
                    onBackup = { selected, apk, data, toDevice, toCloud ->
                        val where = when {
                            toDevice && toCloud -> "both"
                            toDevice            -> "device"
                            else                -> "cloud"
                        }
                        val whereLabel = when (where) {
                            "cloud" -> "云端"
                            "both"  -> "设备 + 云端"
                            else    -> "设备"
                        }
                        runTask(
                            "备份 ${selected.size} 个应用（${contentLabel(apk, data)} → $whereLabel）"
                        ) { log, tick ->
                            val dirError = Prefs.backupDirError(Prefs.backupDir)
                            if (dirError != null) {
                                log("错误：$dirError")
                                log("请到 设置 → 备份目录 改成子目录，例如 /storage/emulated/0/backups")
                                return@runTask
                            }
                            val cloud = if (where == "device") null else CloudFactory.current()
                            if (where != "device" && cloud == null) {
                                log("云端未配置，本次只备份到设备")
                            }
                            var ok = 0
                            for ((index, app) in selected.withIndex()) {
                                tick(index, selected.size, app.label)
                                log("[${index + 1}/${selected.size}] ${app.label}")
                                val result = BackupEngine.backup(
                                    context, Prefs.backupDir, app, apk, data, log
                                )
                                val entry = result.getOrNull()
                                if (entry == null) {
                                    log("  失败：" + (result.exceptionOrNull()?.message ?: ""))
                                    continue
                                }
                                ok++
                                if (cloud != null && where != "device") {
                                    val uploaded = CloudSync.uploadEntry(
                                        entry, cloud, File(context.cacheDir, "cloud_upload"), log
                                    )
                                    if (!uploaded) {
                                        log("  已备份到设备，但上传云端失败")
                                    } else if (where == "cloud") {
                                        if (BackupEngine.delete(entry)) log("  已删除本地副本")
                                    }
                                }
                            }
                            if (cloud != null && where != "device") {
                                CloudSync.publishIndex(Prefs.backupDir, cloud)
                            }
                            log("完成：成功 $ok / ${selected.size}")
                            tick(selected.size, selected.size, "完成")
                        }
                    },
                    onRestore = { entries, apk, data -> restoreEntries(entries, apk, data) }
                )

                freezeMode != null -> FreezePage(
                    apps = freezeApps,
                    frozen = frozenPkgs,
                    freeze = freezeMode == true,
                    includeSystem = Prefs.includeSystem,
                    busy = progressTitle != null,
                    onBack = { freezeMode = null },
                    onApply = { list -> applyFreeze(list, freezeMode == true) }
                )

                showOrphanDelete -> BackupsPage(
                    entries = orphanBackups,
                    remote = false,
                    deleteMode = true,
                    busy = progressTitle != null,
                    onBack = { showOrphanDelete = false },
                    onRestore = { },
                    onDeleteOne = { entry -> deleteEntry(entry) },
                    onDeleteSelected = { list -> deleteMany(list) },
                    title = "删除未安装备份"
                )

                showUninstall -> UninstallPage(
                    apps = uninstallCandidates,
                    busy = progressTitle != null,
                    onBack = { showUninstall = false },
                    onUninstall = { list -> uninstallApps(list) },
                    includeSystem = Prefs.includeSystem
                )

                showOrphanRestore -> BackupsPage(
                    entries = orphanBackups,
                    remote = false,
                    deleteMode = false,
                    busy = progressTitle != null,
                    onBack = { showOrphanRestore = false },
                    onRestore = { entry -> restoreEntries(listOf(entry), Prefs.backupApk, Prefs.backupData) },
                    onDeleteOne = { },
                    onDeleteSelected = { },
                    restoreMode = true,
                    onRestoreSelected = { list, apk, data -> restoreEntries(list, apk, data) }
                )

                showLogs -> LogPage(
                    logs = logs,
                    onOpen = { entry -> logDetail = entry.name to Logging.read(entry.name) },
                    onDelete = { entry ->
                        Logging.delete(entry.name)
                        logs = Logging.list()
                        toast = "已删除该条日志"
                    },
                    onClear = {
                        Logging.clear()
                        logs = Logging.list()
                        toast = "日志已清空"
                    },
                    onBack = { showLogs = false }
                )

                showBackupSettings -> BackupSettingsPage(onBack = { showBackupSettings = false })

                showBackups -> BackupsPage(
                    entries = if (backupsRemote) cloudBackups else backups,
                    remote = backupsRemote,
                    deleteMode = backupsDeleteMode,
                    busy = progressTitle != null,
                    onBack = { showBackups = false },
                    onRestore = { entry ->
                        runTask("还原 ${entry.label}") { log, tick ->
                            val target = CloudFactory.current()
                            var item = entry
                            if (entry.remote) {
                                if (target == null) {
                                    log("失败：云端未配置")
                                    return@runTask
                                }
                                val fetched = CloudRestore.fetch(
                                    entry, File(context.cacheDir, "cloud_restore"), target, log
                                )
                                if (fetched == null) {
                                    log("失败：云端文件下载失败")
                                    return@runTask
                                }
                                item = fetched
                            }
                            val result = BackupEngine.restore(
                                item, Prefs.backupApk, Prefs.backupData, log
                            )
                            result.exceptionOrNull()?.let { log("失败：" + (it.message ?: "")) }
                            if (entry.remote) runCatching { File(item.dir).deleteRecursively() }
                        }
                    },
                    onDeleteOne = { entry -> deleteEntry(entry) },
                    onDeleteSelected = { list -> deleteMany(list) }
                )

                tab == 0 -> HomePage(
                    appsCount = apps.size,
                    backups = backups,
                    cloudCount = cloudBackups.size,
                    rootOk = rootOk,
                    storage = storage,
                    busy = progressTitle != null,
                    cloudReady = Prefs.cloudType != "none" && cloudBackups.isNotEmpty(),
                    onOpenApps = { restore ->
                        if (restore) restoreSource = SOURCE_LOCAL
                        appsMode = if (restore) 1 else 0
                    },
                    onOpenBackups = { remote ->
                        backupsRemote = remote
                        backupsDeleteMode = false
                        showBackups = true
                    },
                    onOpenPending = { appsMode = 2 },
                    onOpenOrphanRestore = { showOrphanRestore = true },
                    onOpenFreeze = { freezeMode = true },
                    onOpenUnfreeze = { freezeMode = false },
                    onDeleteOrphanBackups = { showOrphanDelete = true },
                    onUninstallUnbacked = { showUninstall = true },
                    onDeleteBackups = { remote -> askDeleteTarget = remote }
                )

                tab == 1 -> CloudPage(
                    busy = progressTitle != null,
                    onTest = {
                        val target = CloudFactory.current()
                        if (target == null) {
                            Toast.makeText(context, "请先填写并保存云端配置", Toast.LENGTH_SHORT).show()
                        } else {
                            scope.launch {
                                val result = withContext(Dispatchers.IO) {
                                    runCatching { target.test() }
                                }
                                val text = result.fold(
                                    { it },
                                    { "测试失败：" + (it.message ?: "未知原因") }
                                )
                                Toast.makeText(context, text, Toast.LENGTH_LONG).show()
                            }
                        }
                    },
                    onDiagnose = {
                        val target = CloudFactory.current()
                        if (target == null) {
                            Toast.makeText(context, "请先填写并保存云端配置", Toast.LENGTH_SHORT).show()
                        } else {
                            runTask("云端诊断") { log, tick ->
                                CloudCatalog.diagnose(target, log)
                                tick(1, 1, "完成")
                            }
                        }
                    },
                    onSync = {
                        val target = CloudFactory.current()
                        if (target == null) {
                            toast = "请先填写并保存云端配置"
                        } else {
                            runTask("同步到云端") { log, tick ->
                                val result = CloudSync.sync(
                                    Prefs.backupDir, target, File(context.cacheDir, "cloud_sync"), log
                                )
                                result.exceptionOrNull()?.let { log("失败：" + (it.message ?: "")) }
                                result.getOrNull()?.let {
                                    log("完成：${it.files} 个文件，${it.bytes / 1024 / 1024} MB")
                                }
                            }
                        }
                    },
                    onSyncDown = {
                        val target = CloudFactory.current()
                        if (target == null) {
                            toast = "请先填写并保存云端配置"
                        } else {
                            runTask("同步到本地") { log, tick ->
                                val result = CloudSync.downloadMissing(
                                    Prefs.backupDir, target,
                                    File(context.cacheDir, "cloud_download"), log
                                ) { index, total, label -> tick(index, total, label) }
                                result.exceptionOrNull()?.let { log("失败：" + (it.message ?: "")) }
                                result.getOrNull()?.let {
                                    log("完成：下载 ${it.files} 份，${it.bytes / 1024 / 1024} MB")
                                }
                                tick(1, 1, "完成")
                            }
                        }
                    }
                )

                else -> SettingsPage(
                    backupDir = Prefs.backupDir,
                    appsCount = apps.size,
                    onSaveDir = { dir ->
                        val error = Prefs.backupDirError(dir)
                        if (error != null) {
                            toast = error
                        } else {
                            Prefs.backupDir = dir
                            if (Shell.rootAvailable()) Shell.mkdirs(Prefs.backupDir)
                            reload()
                        }
                    },
                    onUseDefaultDir = {
                        Prefs.backupDir = Prefs.defaultBackupDir(context)
                        Shell.mkdirs(Prefs.backupDir)
                        reload()
                    },
                    onPickDir = { dirPicker.launch(null) },
                    onOpenBackupSettings = { showBackupSettings = true },
                    onOpenLogs = { showLogs = true },
                    onRetentionChange = { days ->
                        Prefs.logRetentionDays = days
                        Logging.cleanup(days)
                        logs = Logging.list()
                    },
                    onRefresh = { reloadApps(); reload() }
                )
            }
        }
    }
}

/** Converts a SAF tree uri (primary:backups) into a real absolute path. */
private fun treeUriToPath(context: android.content.Context, uri: Uri): String? {
    val docId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull()
        ?: return null
    val parts = docId.split(":", limit = 2)
    val volume = parts.getOrNull(0) ?: return null
    val relative = parts.getOrNull(1)?.trim('/') ?: ""
    val root = when {
        volume.equals("primary", true) ->
            Environment.getExternalStorageDirectory().absolutePath
        volume.length >= 4 -> "/storage/$volume"
        else -> return null
    }
    if (!java.io.File(root).exists()) return null
    return if (relative.isEmpty()) root else "$root/$relative"
}

private data class HomeSnapshot(
    val backups: List<BackupEngine.Entry>,
    val root: Boolean,
    val storage: Pair<Long, Long>,
)

private fun contentLabel(apk: Boolean, data: Boolean): String = when {
    apk && data -> "程序 + 数据"
    apk         -> "程序"
    data        -> "数据"
    else        -> "无"
}
