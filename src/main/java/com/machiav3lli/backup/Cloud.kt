package com.machiav3lli.backup

import jcifs.CIFSContext
import jcifs.context.BaseContext
import jcifs.config.PropertyConfiguration
import jcifs.smb.NtlmPasswordAuthenticator
import jcifs.smb.SmbFile
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Properties
import java.util.concurrent.TimeUnit

/**
 * Cloud backends. Only one backend can be active at a time (WebDAV or SMB).
 */
interface CloudTarget {
    /** Throws on failure, returns a human readable result on success. */
    fun test(): String

    fun upload(remoteRelative: String, data: ByteArray)

    /** Streams a local file up (no whole-file buffer, safe for huge apks). */
    fun uploadFile(remoteRelative: String, file: File)

    fun ensureDir(remoteRelative: String)

    /** Lists a remote directory (empty list when it does not exist). */
    fun list(remoteRelative: String): List<CloudNode>

    /** Reads a remote file, null when it does not exist / cannot be read. */
    fun read(remoteRelative: String): ByteArray?

    /** Deletes a remote file or directory (best effort). */
    fun delete(remoteRelative: String): Boolean

    /**
     * Streams a remote file into a local file. Backups can be hundreds of
     * megabytes, so they must never be pulled through a ByteArray.
     */
    fun download(remoteRelative: String, dest: File): Boolean
}

data class CloudNode(val name: String, val isDir: Boolean)

/* ------------------------------------------------------------------ WebDAV */

class WebDavTarget(
    baseUrl: String,
    private val user: String,
    private val password: String,
) : CloudTarget {
    private val base: String = baseUrl.trim().let {
        val withScheme = if (it.startsWith("http://") || it.startsWith("https://")) it
        else "http://$it"
        withScheme.trimEnd('/')
    }

    private val basePath: String =
        runCatching { java.net.URI(base).path ?: "" }.getOrDefault("")

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    private fun newRequest(method: String, path: String, body: okhttp3.RequestBody?): Request {
        val url = base + "/" + path.trim('/')
        val builder = Request.Builder().url(url).method(method, body)
        if (user.isNotEmpty() || password.isNotEmpty()) {
            builder.header("Authorization", Credentials.basic(user, password))
        }
        return builder.build()
    }

    override fun test(): String {
        val request = newRequest("PROPFIND", "", ByteArray(0).toRequestBody(null))
            .newBuilder()
            .header("Depth", "0")
            .build()
        val response = runCatching { client.newCall(request).execute() }
            .getOrElse { throw Exception("无法连接：${it.message}") }
        response.use {
            return when (it.code) {
                200, 207 -> "连接成功（WebDAV ${it.code}）"
                301, 302 -> "服务器要求跳转到 ${it.header("Location") ?: "?"}，请直接填写最终地址"
                401 -> throw Exception("认证失败（401），请检查用户名/密码")
                403 -> throw Exception("无访问权限（403）")
                404 -> throw Exception("路径不存在（404），请检查地址")
                405 -> throw Exception("服务器不接受 WebDAV（405）")
                else -> throw Exception("HTTP ${it.code} ${it.message}")
            }
        }
    }

    override fun uploadFile(remoteRelative: String, file: File) {
        val parent = remoteRelative.trim('/').substringBeforeLast('/', "")
        if (parent.isNotEmpty()) ensureDir(parent)
        val request = newRequest(
            "PUT", remoteRelative,
            file.asRequestBody("application/octet-stream".toMediaType())
        )
        val response = runCatching { client.newCall(request).execute() }
            .getOrElse { throw Exception("上传失败：${it.message}") }
        response.use {
            if (it.code !in listOf(200, 201, 204)) {
                throw Exception("上传 $remoteRelative 失败：HTTP ${it.code}")
            }
        }
    }

    override fun list(remoteRelative: String): List<CloudNode> {
        val request = newRequest("PROPFIND", remoteRelative, ByteArray(0).toRequestBody(null))
            .newBuilder()
            .header("Depth", "1")
            .build()
        val response = runCatching { client.newCall(request).execute() }
            .getOrElse { throw Exception("列目录失败：${it.message}") }
        val body = response.use {
            if (it.code !in listOf(200, 207)) throw Exception("列目录失败：HTTP ${it.code}")
            it.body?.string() ?: ""
        }
        val self = (basePath.trimEnd('/') + "/" + remoteRelative.trim('/')).trimEnd('/')
        val regex = Regex("<(?:[A-Za-z0-9]+:)?href[^>]*>([^<]+)</(?:[A-Za-z0-9]+:)?href>")
        return regex.findAll(body).mapNotNull { match ->
            val raw = match.groupValues[1].trim()
            val decoded = runCatching { java.net.URLDecoder.decode(raw, "UTF-8") }
                .getOrDefault(raw)
            val isDir = decoded.endsWith("/")
            val trimmed = decoded.trimEnd('/')
            if (trimmed.isEmpty() || trimmed == self) return@mapNotNull null
            val name = trimmed.substringAfterLast('/')
            if (name.isEmpty()) null else CloudNode(name, isDir)
        }.toList()
    }

    override fun read(remoteRelative: String): ByteArray? {
        val request = newRequest("GET", remoteRelative, null)
        val response = runCatching { client.newCall(request).execute() }.getOrNull()
            ?: return null
        return response.use {
            if (it.code in listOf(200, 206)) it.body?.bytes() else null
        }
    }

    override fun download(remoteRelative: String, dest: File): Boolean {
        val request = newRequest("GET", remoteRelative, null)
        val response = runCatching { client.newCall(request).execute() }.getOrNull()
            ?: return false
        return response.use { res ->
            if (res.code !in listOf(200, 206)) return@use false
            val body = res.body ?: return@use false
            dest.parentFile?.mkdirs()
            runCatching {
                dest.outputStream().use { out -> body.byteStream().copyTo(out, 256 * 1024) }
                true
            }.getOrDefault(false)
        }
    }

    override fun delete(remoteRelative: String): Boolean {
        val path = remoteRelative.trim('/')
        // a backup is a folder and most WebDAV servers refuse to remove a
        // non-empty collection (409/412), so walk the children first
        for (node in runCatching { list(path) }.getOrDefault(emptyList())) {
            if (!delete("$path/${node.name}")) return false
        }
        val request = newRequest("DELETE", path, null)
        val response = runCatching { client.newCall(request).execute() }.getOrNull()
            ?: return false
        return response.use { it.code in listOf(200, 202, 204, 404) }
    }

    override fun ensureDir(remoteRelative: String) {
        val segments = remoteRelative.trim('/').split('/').filter { it.isNotEmpty() }
        var current = ""
        for (segment in segments) {
            current = if (current.isEmpty()) segment else "$current/$segment"
            val request = newRequest("MKCOL", current, null)
            val response = runCatching { client.newCall(request).execute() }
                .getOrElse { throw Exception("创建目录失败：${it.message}") }
            response.use {
                // 405 = already exists, 409 = parent missing (we create parents first)
                if (it.code !in listOf(200, 201, 204, 301, 405)) {
                    throw Exception("创建目录 $current 失败：HTTP ${it.code}")
                }
            }
        }
    }

    override fun upload(remoteRelative: String, data: ByteArray) {
        val parent = remoteRelative.trim('/').substringBeforeLast('/', "")
        if (parent.isNotEmpty()) ensureDir(parent)
        val request = newRequest(
            "PUT", remoteRelative,
            data.toRequestBody("application/octet-stream".toMediaType())
        )
        val response = runCatching { client.newCall(request).execute() }
            .getOrElse { throw Exception("上传失败：${it.message}") }
        response.use {
            if (it.code !in listOf(200, 201, 204)) {
                throw Exception("上传 $remoteRelative 失败：HTTP ${it.code}")
            }
        }
    }
}

/* --------------------------------------------------------------------- SMB */

class SmbTarget(
    private val host: String,
    private val share: String,
    private val basePath: String,
    user: String,
    password: String,
    domain: String,
) : CloudTarget {
    private val context: CIFSContext = run {
        val props = Properties().apply {
            setProperty("jcifs.smb.client.minVersion", "SMB202")
            setProperty("jcifs.smb.client.maxVersion", "SMB311")
            setProperty("jcifs.smb.client.responseTimeout", "15000")
            setProperty("jcifs.smb.client.connTimeout", "15000")
        }
        val base = BaseContext(PropertyConfiguration(props))
        if (user.isNotEmpty() || password.isNotEmpty()) {
            base.withCredentials(
                NtlmPasswordAuthenticator(
                    domain.trim(),
                    user.trim(),
                    password
                )
            )
        } else {
            base.withAnonymousCredentials()
        }
    }

    private fun url(relative: String): String {
        val cleanedHost = host.trim().removePrefix("smb://").trim('/')
        val cleanedShare = share.trim('/')
        val base = basePath.trim('/')
        val rel = relative.trim('/')
        val path = listOf(base, rel).filter { it.isNotEmpty() }.joinToString("/")
        return "smb://$cleanedHost/$cleanedShare/" + if (path.isEmpty()) "" else "$path"
    }

    @Throws(Exception::class)
    private fun dir(relative: String): SmbFile = SmbFile(url(relative).let {
        if (it.endsWith("/")) it else "$it/"
    }, context)

    override fun test(): String {
        val root = runCatching { dir("") }
            .getOrElse { throw Exception("地址无效：${it.message}") }
        try {
            if (!root.exists()) {
                root.mkdirs()
                if (!root.exists()) throw Exception("无法访问或创建目录")
            }
            return "连接成功（SMB）"
        } catch (t: Throwable) {
            throw Exception("无法连接：${t.message}")
        }
    }

    override fun ensureDir(remoteRelative: String) {
        val target = dir(remoteRelative)
        if (!target.exists()) {
            runCatching { target.mkdirs() }
        }
        if (!target.exists()) throw Exception("无法创建云端目录：${url(remoteRelative)}")
    }

    override fun uploadFile(remoteRelative: String, file: File) {
        val parent = remoteRelative.trim('/').substringBeforeLast('/', "")
        if (parent.isNotEmpty()) ensureDir(parent)
        val smb = SmbFile(url(remoteRelative), context)
        file.inputStream().use { input ->
            smb.outputStream.use { output -> input.copyTo(output, 256 * 1024) }
        }
    }

    override fun list(remoteRelative: String): List<CloudNode> {
        val smbDir = runCatching { dir(remoteRelative) }.getOrNull() ?: return emptyList()
        return runCatching {
            smbDir.listFiles().map { CloudNode(it.name.trimEnd('/'), it.isDirectory) }
        }.getOrDefault(emptyList())
    }

    override fun read(remoteRelative: String): ByteArray? = runCatching {
        SmbFile(url(remoteRelative), context).inputStream.use { it.readBytes() }
    }.getOrNull()

    override fun download(remoteRelative: String, dest: File): Boolean = runCatching {
        dest.parentFile?.mkdirs()
        SmbFile(url(remoteRelative), context).inputStream.use { input ->
            dest.outputStream().use { output -> input.copyTo(output, 256 * 1024) }
        }
        true
    }.getOrDefault(false)

    override fun delete(remoteRelative: String): Boolean {
        val path = remoteRelative.trim('/')
        return runCatching {
            val file = SmbFile(url(path), context)
            if (file.exists()) {
                if (file.isDirectory) {
                    for (child in file.listFiles()) {
                        if (!delete("$path/${child.name.trimEnd('/')}")) return@runCatching false
                    }
                }
                file.delete()
            }
            true
        }.getOrDefault(false)
    }

    override fun upload(remoteRelative: String, data: ByteArray) {
        val parent = remoteRelative.trim('/').substringBeforeLast('/', "")
        if (parent.isNotEmpty()) ensureDir(parent)
        val file = SmbFile(url(remoteRelative), context)
        file.outputStream.use { it.write(data) }
    }
}

/* ------------------------------------------------------------------ Camera */

object CloudFactory {
    fun current(): CloudTarget? = when (Prefs.cloudType) {
        "webdav" -> if (Prefs.webdavUrl.isEmpty()) null
        else WebDavTarget(Prefs.webdavUrl, Prefs.webdavUser, Prefs.webdavPassword)

        "smb"    -> if (Prefs.smbHost.isEmpty() || Prefs.smbShare.isEmpty()) null
        else SmbTarget(
            Prefs.smbHost, Prefs.smbShare, Prefs.smbPath,
            Prefs.smbUser, Prefs.smbPassword, Prefs.smbDomain
        )

        else     -> null
    }

    fun describe(): String = Prefs.cloudSummary()
}

/* ------------------------------------------------------ local -> cloud sync */

object CloudSync {
    data class Summary(val files: Int, val bytes: Long)

    /**
     * Uploads every file below [root] to the configured cloud folder.
     * Files are read through the root shell so even directories the app cannot
     * open directly (e.g. /sdcard/backups) are supported.
     */
    fun sync(
        root: String,
        target: CloudTarget,
        cacheDir: File,
        log: (String) -> Unit,
    ): Result<Summary> {
        if (root.isEmpty()) return Result.failure(Exception("备份目录未设置"))
        Prefs.backupDirError(root)?.let { return Result.failure(Exception(it)) }
        log("扫描本地备份")
        val entries = BackupEngine.listBackups(root)
        if (entries.isEmpty()) {
            return Result.failure(Exception("$root 里没有备份，看起来不是备份目录"))
        }
        log("发现 ${entries.size} 份本地备份")

        // compare with what is really on the cloud and only send what is missing,
        // so a synced cloud is never uploaded again file by file
        val cloudEntries = CloudCatalog.load(target, log).getOrDefault(emptyList())
        val cloudKeys = cloudEntries.map { it.pkg to it.stamp }.toSet()
        val missing = entries.filter { (it.pkg to it.stamp) !in cloudKeys }
        log("云端已有 ${cloudEntries.size} 份，需要上传 ${missing.size} 份")
        if (missing.isEmpty()) {
            publishIndex(root, target)
            return Result.success(Summary(0, 0L))
        }

        var files = 0
        var bytes = 0L
        for ((index, entry) in missing.withIndex()) {
            log("[${index + 1}/${missing.size}] ${entry.pkg}/${entry.stamp}")
            val ok = uploadEntry(entry, target, cacheDir, log) {
                files++
                bytes += it
            }
            if (!ok) return Result.failure(Exception("上传失败，详见上方日志"))
        }
        publishIndex(root, target)
        return Result.success(Summary(files, bytes))
    }

    /**
     * Pulls every backup that exists in the cloud but not locally (same pkg +
     * stamp), so both sides end up with the same list. Streaming download is
     * reused from [CloudRestore.fetch]; already present backups are skipped.
     */
    fun downloadMissing(
        root: String,
        target: CloudTarget,
        cacheDir: File,
        log: (String) -> Unit,
        onProgress: (Int, Int, String) -> Unit = { _, _, _ -> },
    ): Result<Summary> {
        if (root.isEmpty()) return Result.failure(Exception("备份目录未设置"))
        Prefs.backupDirError(root)?.let { return Result.failure(Exception(it)) }
        log("读取云端备份列表")
        val cloudEntries = CloudCatalog.load(target, log).getOrDefault(emptyList())
        if (cloudEntries.isEmpty()) return Result.failure(Exception("云端没有备份"))
        val local = BackupEngine.listBackups(root)
        val localKeys = local.map { it.pkg to it.stamp }.toSet()
        val missing = cloudEntries.filter { (it.pkg to it.stamp) !in localKeys }
        log("云端 ${cloudEntries.size} 份，本地 ${local.size} 份，需要下载 ${missing.size} 份")
        if (missing.isEmpty()) return Result.success(Summary(0, 0L))

        var files = 0
        var bytes = 0L
        for ((index, entry) in missing.withIndex()) {
            onProgress(index, missing.size, entry.label)
            log("[${index + 1}/${missing.size}] ${entry.label}（${entry.pkg}/${entry.stamp}）")
            val fetched = CloudRestore.fetch(entry, cacheDir, target, log)
            if (fetched == null) {
                log("  下载失败，跳过")
                continue
            }
            val dest = "$root/${entry.pkg}/${entry.stamp}"
            if (!Shell.mkdirs("$root/${entry.pkg}")) {
                log("  无法创建目录：$root/${entry.pkg}")
                continue
            }
            val move = Shell.run("rm -rf '$dest' && mv '${fetched.dir}' '$dest'")
            if (!move.ok) {
                log("  保存到本地失败：${move.output.trim().take(200)}")
                continue
            }
            val size = Shell.sizeKb(dest) * 1024
            bytes += size
            files++
            log("  已保存到本地 $dest（${size / 1024 / 1024} MB）")
        }
        return Result.success(Summary(files, bytes))
    }

    /** Uploads one backup (info.json + apk/ + data + ssaid). */
    fun uploadEntry(
        entry: BackupEngine.Entry,
        target: CloudTarget,
        cacheDir: File,
        log: (String) -> Unit,
        onFile: (Long) -> Unit = {},
    ): Boolean {
        val folder = Prefs.cloudFolder.trim('/').ifEmpty { "CloudBackup" }
        val remoteDir = "$folder/${entry.pkg}/${entry.stamp}"
        return try {
            target.ensureDir(remoteDir)
            val items = ArrayList<Pair<String, String>>()
            if (entry.hasData) items.add(entry.dataFile to entry.dataFile)
            if (entry.hasSsaid) items.add("ssaid.txt" to "ssaid.txt")
            if (entry.hasPerms) items.add("perms.txt" to "perms.txt")
            if (entry.hasDe) items.add("de.tar.gz" to "de.tar.gz")
            if (entry.hasApk) {
                target.ensureDir("$remoteDir/apk")
                for (apk in Shell.list("${entry.dir}/apk").filter { it.endsWith(".apk") }) {
                    items.add("apk/$apk" to "apk/$apk")
                }
            }
            // info.json goes last: a backup on the cloud is only "valid" once
            // its payload is there, and load() checks exactly that
            items.add("info.json" to "info.json")
            for ((local, remote) in items) {
                val source = "${entry.dir}/$local"
                val staged = File(cacheDir, "upload/${entry.pkg}/${entry.stamp}/$local")
                staged.parentFile?.mkdirs()
                val ready = runCatching {
                    val direct = File(source)
                    if (direct.exists() && direct.canRead()) {
                        direct.copyTo(staged, true)
                        true
                    } else {
                        Shell.run(
                            "cp -f '$source' '${staged.absolutePath}' && " +
                                    "chmod 644 '${staged.absolutePath}'"
                        ).ok && staged.length() > 0
                    }
                }.getOrDefault(false)
                if (!ready) throw Exception("读不到 $local")
                target.uploadFile("$remoteDir/$remote", staged)
                val size = staged.length()
                staged.delete()
                log("↑ ${entry.pkg}/${entry.stamp}/$remote (${size / 1024} KB)")
                onFile(size)
            }
            trimCloud(target, entry.pkg, log)
            true
        } catch (t: Throwable) {
            log("上传失败（${entry.pkg}/${entry.stamp}）：${t.message}")
            false
        }
    }

    /** Keeps only the newest [Prefs.maxBackupsPerApp] backups of one package. */
    fun trimCloud(target: CloudTarget, pkg: String, log: (String) -> Unit) {
        val keep = Prefs.maxBackupsPerApp
        if (keep <= 0) return
        val folder = Prefs.cloudFolder.trim('/').ifEmpty { "CloudBackup" }
        val stamps = runCatching {
            target.list("$folder/$pkg").filter { it.isDir }.map { it.name }
        }.getOrDefault(emptyList()).sortedDescending()
        stamps.drop(keep).forEach { old ->
            log("云端保留 ${keep} 份，删除旧备份 $pkg/$old")
            runCatching { target.delete("$folder/$pkg/$old") }
        }
    }

    /** Refreshes index.json from what is really stored on the cloud. */
    fun publishIndex(root: String, target: CloudTarget) {
        CloudCatalog.rebuildIndex(target) { }
    }
}

/* -------------------------------------------------------- cloud catalogue */

/**
 * Lists the backups that live in the cloud. The app keeps a small index.json
 * next to the backup folders; when it is missing (e.g. backups uploaded by an
 * older build) the directory tree is walked instead.
 */
object CloudCatalog {
    const val INDEX_NAME = "index.json"

    private val PACKAGE_PATTERN = Regex("^[A-Za-z0-9_]+(\\.[A-Za-z0-9_]+)+$")

    fun folder(): String = Prefs.cloudFolder.trim('/').ifEmpty { "CloudBackup" }

    fun load(target: CloudTarget, log: (String) -> Unit): Result<List<BackupEngine.Entry>> = try {
        val folder = folder()
        val indexRaw = runCatching { target.read("$folder/$INDEX_NAME") }.getOrNull()
        if (indexRaw != null) {
            val parsed = parseIndex(indexRaw)
            if (parsed.isNotEmpty()) {
                log("云端索引：${parsed.size} 份备份")
                return Result.success(parsed)
            }
        }
        log("没有云端索引，改为遍历目录")
        val result = ArrayList<BackupEngine.Entry>()
        for (pkgNode in target.list(folder)) {
            if (!pkgNode.isDir || !PACKAGE_PATTERN.matches(pkgNode.name)) continue
            for (stampNode in target.list("$folder/${pkgNode.name}")) {
                if (!stampNode.isDir) continue
                val dirRel = "$folder/${pkgNode.name}/${stampNode.name}"
                val infoRaw = runCatching { target.read("$dirRel/info.json") }.getOrNull()
                    ?: continue
                parseInfo(String(infoRaw), dirRel)?.let { entry -> result.add(entry) }
            }
        }
        val sorted = result.sortedByDescending { it.time }
        log("扫描云端目录：${sorted.size} 份备份")
        if (sorted.isNotEmpty()) runCatching { rebuildIndex(target) { } }
        Result.success(sorted)
    } catch (t: Throwable) {
        Result.failure(Exception("读取云端备份失败：${t.message}"))
    }

    /**
     * true: the backup looks complete, false: the directory is readable but has
     * no content, null: could not read it (network problem) - callers must treat
     * null as valid, because deleting on a failed listing would wipe real data.
     */
    private fun backupState(target: CloudTarget, entry: BackupEngine.Entry): Boolean? {
        val nodes = runCatching { target.list(entry.dir) }.getOrNull() ?: return null
        if (nodes.isEmpty()) return false
        val names = nodes.map { it.name }.toSet()
        if (entry.hasApk && "apk" in names) {
            val apks = runCatching { target.list("${entry.dir}/apk") }.getOrNull() ?: return null
            if (apks.any { it.name.endsWith(".apk") }) return true
        }
        if (entry.hasData && entry.dataFile in names) return true
        return null
    }

    /** Prints what the cloud really contains, to debug "0 backups" reports. */
    fun diagnose(target: CloudTarget, log: (String) -> Unit) {
        val folder = folder()
        log("云端目录：" + folder)
        val indexRaw = runCatching { target.read("$folder/$INDEX_NAME") }
        if (indexRaw.isSuccess) {
            val bytes = indexRaw.getOrNull()
            log("index.json：读到了 ${bytes?.size ?: 0} 字节")
            if (bytes != null) {
                val parsed = parseIndex(bytes)
                log("index.json 解析出 ${parsed.size} 条")
                if (parsed.isEmpty()) log("index 内容：" + String(bytes).take(300))
            }
        } else {
            log("index.json 读取失败：" + (indexRaw.exceptionOrNull()?.message ?: "未知"))
        }
        val rootNodes = runCatching { target.list("") }
        log("根目录：" + (rootNodes.getOrNull()?.size ?: -1) + " 项")
        rootNodes.getOrNull()?.take(10)?.forEach { log("  " + it.name + (if (it.isDir) "/" else "")) }
        val nodes = runCatching { target.list(folder) }
        if (nodes.isFailure) {
            log("列 $folder 失败：" + (nodes.exceptionOrNull()?.message ?: "未知"))
            return
        }
        val list = nodes.getOrDefault(emptyList())
        log("$folder 下有 " + list.size + " 项")
        list.take(10).forEach { log("  " + it.name + (if (it.isDir) "/" else "")) }
        var count = 0
        for (pkgNode in list) {
            if (!pkgNode.isDir || !PACKAGE_PATTERN.matches(pkgNode.name)) continue
            val stamps = runCatching { target.list("$folder/${pkgNode.name}") }
                .getOrDefault(emptyList())
            count += stamps.count { it.isDir }
        }
        log("统计到备份目录 " + count + " 份")
    }

    /** Rebuilds index.json from the directories that really exist on the cloud. */
    fun rebuildIndex(target: CloudTarget, log: (String) -> Unit): Boolean {
        val folder = folder()
        val array = JSONArray()
        var count = 0
        val packages = runCatching { target.list(folder) }.getOrNull() ?: run {
            log("云端目录读取失败，索引保持不变")
            return false
        }
        for (pkgNode in packages) {
            if (!pkgNode.isDir || !PACKAGE_PATTERN.matches(pkgNode.name)) continue
            val stamps = runCatching { target.list("$folder/${pkgNode.name}") }
                .getOrDefault(emptyList())
            for (stampNode in stamps) {
                if (!stampNode.isDir) continue
                val dirRel = "$folder/${pkgNode.name}/${stampNode.name}"
                val infoRaw = runCatching { target.read("$dirRel/info.json") }.getOrNull()
                    ?: continue
                val obj = runCatching { JSONObject(String(infoRaw)) }.getOrNull() ?: continue
                if (obj.optString("package").isEmpty()) continue
                if (obj.optLong("time") <= 0L) continue
                if (!obj.optBoolean("apk") && !obj.optBoolean("data")) continue
                obj.put("remoteDir", dirRel)
                array.put(obj)
                count++
            }
        }
        if (count == 0 && packages.isNotEmpty()) {
            log("没有解析到有效备份，保留原有索引")
            return false
        }
        log("云端索引已刷新：$count 份备份")
        return runCatching {
            target.upload("$folder/$INDEX_NAME", array.toString().toByteArray())
        }.isSuccess
    }

    private fun parseIndex(raw: ByteArray): List<BackupEngine.Entry> = try {
        val array = JSONArray(String(raw))
        (0 until array.length()).mapNotNull { i ->
            val obj = array.optJSONObject(i) ?: return@mapNotNull null
            val dir = obj.optString("remoteDir")
            if (dir.isEmpty()) null else entryOf(obj, dir)
        }.sortedByDescending { it.time }
    } catch (t: Throwable) {
        emptyList()
    }

    private fun parseInfo(raw: String, dirRel: String): BackupEngine.Entry? = try {
        entryOf(JSONObject(raw), dirRel)
    } catch (t: Throwable) {
        null
    }

    private fun entryOf(json: JSONObject, dirRel: String): BackupEngine.Entry? {
        val pkg = json.optString("package")
        if (pkg.isEmpty()) return null
        // drop empty / broken entries that older builds left behind
        if (json.optLong("time") <= 0L) return null
        if (!json.optBoolean("apk") && !json.optBoolean("data")) return null
        return BackupEngine.Entry(
            pkg = pkg,
            label = json.optString("label"),
            dir = dirRel,
            time = json.optLong("time"),
            hasApk = json.optBoolean("apk"),
            hasData = json.optBoolean("data"),
            cipher = json.optString("cipher", BackupEngine.CIPHER_NONE),
            compression = json.optString("compression", BackupEngine.COMPRESSION_GZIP),
            versionName = json.optString("versionName"),
            sizeBytes = json.optLong("size"),
            dataFile = json.optString("dataFile", "data.tar.gz"),
            hasSsaid = json.optBoolean("ssaid"),
            hasPerms = json.optBoolean("perms"),
            hasDe = json.optBoolean("de"),
            remote = true,
        )
    }

    /**
     * Drops deleted backups from index.json. load() trusts the index, so without
     * this a deleted backup would show up again after the next start.
     */
    fun removeFromIndex(target: CloudTarget, dirs: Collection<String>, log: (String) -> Unit) {
        if (dirs.isEmpty()) return
        val folder = folder()
        val raw = runCatching { target.read("$folder/$INDEX_NAME") }.getOrNull() ?: return
        val array = runCatching { JSONArray(String(raw)) }.getOrNull() ?: return
        val kept = JSONArray()
        var removed = 0
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            if (obj.optString("remoteDir") in dirs) {
                removed++
            } else {
                kept.put(obj)
            }
        }
        if (removed == 0) return
        runCatching { target.upload("$folder/$INDEX_NAME", kept.toString().toByteArray()) }
            .onSuccess { log("云端索引已更新（移除 $removed 条）") }
            .onFailure { log("云端索引更新失败：${it.message}") }
    }

    /** Index content uploaded next to the backups on every sync. */
    fun buildIndex(root: String, folder: String): ByteArray {
        val array = JSONArray()
        for (entry in BackupEngine.listBackups(root)) {
            val raw = Shell.readText("${entry.dir}/info.json") ?: continue
            val obj = runCatching { JSONObject(raw) }.getOrNull() ?: continue
            obj.put("remoteDir", "$folder/${entry.pkg}/${entry.stamp}")
            array.put(obj)
        }
        return array.toString().toByteArray()
    }
}

/* ------------------------------------------------------- cloud -> restore */

object CloudRestore {
    /** Downloads one cloud backup into the app cache and returns a local entry. */
    fun fetch(
        entry: BackupEngine.Entry,
        cacheRoot: File,
        target: CloudTarget,
        log: (String) -> Unit,
    ): BackupEngine.Entry? {
        val root = File(cacheRoot, "${entry.pkg}/${entry.stamp}")
        root.deleteRecursively()
        if (!root.mkdirs()) return null

        fun save(name: String, bytes: ByteArray?) {
            if (bytes == null) return
            val file = File(root, name)
            file.parentFile?.mkdirs()
            runCatching { file.writeBytes(bytes) }
        }

        var failed = false

        log("下载 info.json")
        val infoBytes = target.read("${entry.dir}/info.json")
        if (infoBytes == null) failed = true
        save("info.json", infoBytes)
        if (entry.hasData) {
            log("下载 ${entry.dataFile}")
            val dest = File(root, entry.dataFile)
            if (!target.download("${entry.dir}/${entry.dataFile}", dest)) {
                failed = true
                log("下载失败：${entry.dataFile}")
            } else {
                log("已下载 ${entry.dataFile}（${dest.length() / 1024 / 1024} MB）")
            }
        }
        if (entry.hasDe) {
            log("下载 de.tar.gz")
            if (!target.download("${entry.dir}/de.tar.gz", File(root, "de.tar.gz"))) {
                failed = true
                log("下载失败：de.tar.gz")
            }
        }
        for (extra in listOf("ssaid.txt", "perms.txt")) {
            val bytes = target.read("${entry.dir}/$extra")
            if (bytes != null) save(extra, bytes)
        }
        if (entry.hasApk) {
            val nodes = runCatching { target.list("${entry.dir}/apk") }.getOrDefault(emptyList())
            if (nodes.isEmpty()) failed = true
            for (node in nodes) {
                if (node.isDir) continue
                log("下载 apk/${node.name}")
                if (!target.download("${entry.dir}/apk/${node.name}", File(root, "apk/${node.name}"))) {
                    failed = true
                    log("下载失败：apk/${node.name}")
                }
            }
        }
        if (!File(root, "info.json").exists()) {
            root.deleteRecursively()
            return null
        }
        val apkCount = File(root, "apk").listFiles()?.count { it.name.endsWith(".apk") } ?: 0
        val dataOk = File(root, entry.dataFile).let { it.exists() && it.length() > 0 }
        if (apkCount == 0 && !dataOk) {
            root.deleteRecursively()
            if (failed) {
                // download failed, the cloud content is probably fine: never delete it
                log("下载失败（网络或权限问题），云端文件保持不变")
            } else {
                log("云端这份备份没有任何文件")
            }
            return null
        }
        if (entry.hasApk && apkCount == 0) log("注意：云端备份里没有 APK")
        if (entry.hasData && !dataOk) log("注意：云端备份里没有数据")
        return entry.copy(
            dir = root.absolutePath,
            remote = false,
            hasApk = apkCount > 0,
            hasData = dataOk,
        )
    }
}
