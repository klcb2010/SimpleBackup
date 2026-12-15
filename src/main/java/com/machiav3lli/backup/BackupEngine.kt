package com.machiav3lli.backup

import android.content.Context
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Backup format of this app (root based):
 *
 *   <root>/<package>/<yyyy-MM-dd-HH-mm-ss>/
 *       info.json        -> metadata + storage signature
 *       apk/<name>.apk   -> base + split apks
 *       data.tar.gz      -> /data/data/<package>, tar | gzip
 *       data.tar.gz.enc  -> same, AES-256-GCM encrypted (optional)
 *       ssaid.txt        -> the package's settings_ssaid.xml entry (optional)
 *
 * Restoring only checks the storage signature written in info.json. There is no
 * device id, no account and no other coupling to the phone that made it.
 */
object BackupEngine {
    const val CIPHER_NONE = "none"
    const val CIPHER_AES = "aes-256-gcm"
    const val COMPRESSION_GZIP = "gzip"

    private const val INFO = "info.json"
    private const val APK_DIR = "apk"
    private const val DATA_FILE = "data.tar.gz"
    private const val DATA_DIR_NAME = "data"
    private const val DATA_ENC_FILE = "data.tar.gz.enc"
    private const val SSAID_FILE = "ssaid.txt"
    private const val PERMS_FILE = "perms.txt"
    private const val DE_FILE = "de.tar.gz"

    /** our own package: force-stop / pm clear would kill the running task */
    private const val SELF_PACKAGE = "com.machiav3lli.backup"
    private const val MAGIC = "CBA1"

    data class Entry(
        val pkg: String,
        val label: String,
        val dir: String,
        val time: Long,
        val hasApk: Boolean,
        val hasData: Boolean,
        val cipher: String,
        val compression: String,
        val versionName: String,
        val sizeBytes: Long,
        val dataFile: String = DATA_FILE,
        val hasSsaid: Boolean = false,
        val hasPerms: Boolean = false,
        /** device-encrypted app data, /data/user_de/0/<pkg> */
        val hasDe: Boolean = false,
        val remote: Boolean = false,
    ) {
        val stamp: String get() = dir.substringAfterLast('/')
        val signature: String get() = "cipher=$cipher, compression=$compression"
    }

    /* --------------------------------------------------------------- listing */

    fun listBackups(root: String): List<Entry> {
        if (root.isEmpty()) return emptyList()
        // one single su call for the whole tree: spawning a shell per directory
        // made the first screen take seconds on devices with many backups
        val script = "cd '" + root + "' 2>/dev/null || exit 0; " +
                "for f in */*/info.json; do [ -f \"\$f\" ] || continue; " +
                "echo \"@@@\$f\"; cat \"\$f\"; echo; done"
        val out = Shell.run(script, 120).output
        if (out.isBlank()) return emptyList()

        val result = ArrayList<Entry>()
        var currentDir: String? = null
        val buffer = StringBuilder()

        fun flush() {
            val dir = currentDir ?: return
            val raw = buffer.toString()
            if (raw.isNotBlank()) parse(raw, dir)?.let { result.add(it) }
            buffer.setLength(0)
        }

        for (line in out.lines()) {
            if (line.startsWith("@@@")) {
                flush()
                currentDir = root + "/" + line.removePrefix("@@@").removeSuffix("/$INFO")
            } else if (currentDir != null) {
                buffer.append(line).append('\n')
            }
        }
        flush()
        return result.sortedByDescending { it.time }
    }

    private fun parse(raw: String, dir: String): Entry? = try {
        val json = JSONObject(raw)
        Entry(
            pkg = json.optString("package"),
            label = json.optString("label"),
            dir = dir,
            time = json.optLong("time"),
            hasApk = json.optBoolean("apk"),
            hasData = json.optBoolean("data"),
            cipher = json.optString("cipher", CIPHER_NONE),
            compression = json.optString("compression", COMPRESSION_GZIP),
            versionName = json.optString("versionName"),
            sizeBytes = json.optLong("size"),
            dataFile = json.optString("dataFile", DATA_FILE),
            hasSsaid = json.optBoolean("ssaid"),
            hasPerms = json.optBoolean("perms"),
            hasDe = json.optBoolean("de"),
        ).takeIf { it.pkg.isNotEmpty() && (it.hasApk || it.hasData) }
    } catch (t: Throwable) {
        null
    }

    /* ---------------------------------------------------------------- backup */

    fun backup(
        context: Context,
        root: String,
        app: AppEntry,
        doApk: Boolean,
        doData: Boolean,
        log: (String) -> Unit,
    ): Result<Entry> {
        if (root.isEmpty()) return Result.failure(Exception("备份目录未设置"))
        if (!doApk && !doData) return Result.failure(Exception("没有选择备份内容"))
        if (!Shell.rootAvailable()) return Result.failure(Exception("未获取到 root 权限"))
        if (!Shell.mkdirs(root)) return Result.failure(Exception("无法创建备份根目录：$root"))

        val stamp = SimpleDateFormat("yyyy-MM-dd-HH-mm-ss", Locale.US).format(Date())
        val dir = "$root/${app.pkg}/$stamp"
        if (!Shell.mkdirs(dir)) return Result.failure(Exception("无法创建备份目录：$dir"))
        log("目录：$dir")
        log("环境：" + Shell.run("tar --version 2>&1 | head -1").output.trim().ifEmpty { "tar 不可用" })
        log("root：" + Shell.run("id -u; id 2>/dev/null | cut -d' ' -f1-2").output.trim().replace("\n", " / "))

        var apkOk = false
        if (doApk) {
            log("复制 APK")
            val paths = ArrayList(
                Shell.run("pm path '${app.pkg}'").output.lines()
                    .map { it.trim() }
                    .filter { it.startsWith("package:") }
                    .map { it.removePrefix("package:") }
            )
            // some ROMs list only the base apk here while the native libraries
            // live in split_config.*: those paths are in dumpsys
            val dump = Shell.run("dumpsys package '${app.pkg}' 2>/dev/null", 120).output
            Regex("splitCodePaths=\\[([^\\]]*)\\]").find(dump)?.groupValues?.get(1)
                ?.split(':')
                ?.map { it.trim() }
                ?.filter { it.endsWith(".apk") && it !in paths }
                ?.forEach { paths.add(it) }
            log("APK 路径 ${paths.size} 个")
            if (paths.isEmpty()) {
                log("取不到 APK 路径，跳过 APK")
            } else {
                Shell.mkdirs("$dir/$APK_DIR")
                val cmd = "cp -f " + paths.joinToString(" ") { "'$it'" } + " '$dir/$APK_DIR/'"
                val copy = Shell.run(cmd, 600)
                Shell.run("chmod -R 644 '$dir/$APK_DIR'/*.apk 2>/dev/null")
                apkOk = copy.ok && Shell.list("$dir/$APK_DIR").any { it.endsWith(".apk") }
                log(if (apkOk) "APK 已复制（${paths.size} 个）" else "APK 复制失败：${copy.output.take(200)}")
            }
        }

        var dataOk = false
        var dataFile = DATA_FILE
        var cipher = CIPHER_NONE
        if (doData) {
            if (Prefs.stopBeforeBackup && app.pkg != SELF_PACKAGE) {
                // a running app keeps writing (sqlite wal, firefox profile locks):
                // stop it first so the archive is consistent and lock free
                Shell.run("am force-stop '${app.pkg}'", 60)
                Thread.sleep(600)
                log("已停止应用，保证数据一致")
            }
            val dataDir = dataDirOf(app.pkg) ?: "/data/data/${app.pkg}"
            val found = Shell.isDir(dataDir)
            log("数据目录：$dataDir（" + if (found) "存在" else "未检测到，仍尝试打包" + "）")
            if (!found) log("su 探测：\n" + Shell.suProbe(app.pkg))
            run {
                val sizeKb = Shell.sizeKb(dataDir)
                val limitMb = Prefs.dataSizeLimitMb
                if (limitMb > 0 && sizeKb > limitMb * 1024L) {
                    log("数据 ${sizeKb / 1024} MB 超过限制 ${limitMb} MB，跳过数据")
                } else {
                    val level = Prefs.compressionLevel
                    log("打包数据（约 ${sizeKb / 1024} MB，" + if (level > 0) "gzip）" else "不压缩）")
                    val errFile = "$dir/.tar_err"
                    // a real file (not a pipe) keeps tar's exit code meaningful
                    val gz = if (level > 0) "-czf" else "-cf"
                    // profile locks are runtime state, they must never be restored
                    val lockExclude =
                        " --exclude='*.parentlock'" +
                                " --exclude='./files/mozilla/*/lock'" +
                                " --exclude='./files/mozilla/*/.parentlock'" +
                                " --exclude='./files/mozilla/*/Telemetry.FailedProfileLocks.txt'"
                    val exclude = (if (Prefs.backupCache) "" else " --exclude=./cache --exclude=./code_cache") + lockExclude
                    // sockets / fifos (live sockets from a killed app) make tar abort
                    // with "unknown file type 140000" and drop the whole archive
                    Shell.run("find '$dataDir' \\( -type s -o -type p \\) -delete 2>/dev/null", 120)
                    var pack = Shell.run(
                        "cd '$dataDir' && tar $gz '$dir/$DATA_FILE'$exclude . 2>'$errFile'",
                        3600
                    )
                    var packedKb = Shell.fileBytes("$dir/$DATA_FILE")
                    if ((!pack.ok || packedKb <= 0) && exclude.isNotEmpty()) {
                        log("排除缓存失败，改为完整打包")
                        pack = Shell.run(
                            "cd '$dataDir' && tar $gz '$dir/$DATA_FILE' . 2>'$errFile'",
                            3600
                        )
                        packedKb = Shell.fileBytes("$dir/$DATA_FILE")
                    }
                    val tarErr = Shell.readText(errFile)?.trim().orEmpty()
                    dataOk = pack.ok && packedKb > 0
                    if (!dataOk) {
                        log("数据打包失败（tar 退出码 ${pack.code}）：${tarErr.take(300)}")
                        log("改用直接复制数据目录")
                        val plainDir = "$dir/$DATA_DIR_NAME"
                        Shell.run("rm -rf '$plainDir'")
                        val copy = Shell.run(
                            "mkdir -p '$plainDir' && cp -a '$dataDir/.' '$plainDir/' 2>'$errFile'",
                            3600
                        )
                        val copiedFiles = Shell.list(plainDir).size
                        if (copy.ok && copiedFiles > 0) {
                            dataFile = DATA_DIR_NAME
                            dataOk = true
                            Shell.run("rm -f '$errFile'")
                            log("已直接复制数据目录（$copiedFiles 个顶层条目）")
                        } else {
                            log(
                                "复制数据目录也失败：" +
                                        (Shell.readText(errFile) ?: copy.output).take(300)
                            )
                        }
                    } else {
                        Shell.run("rm -f '$errFile'")
                        Shell.run("chmod 644 '$dir/$DATA_FILE'")
                        log(
                            "数据已打包（${packedKb / 1024} KB）" +
                                    if (tarErr.isNotEmpty()) "，部分文件被跳过" else ""
                        )
                        if (Prefs.encryptData) {
                            if (Prefs.encryptPassword.isEmpty()) {
                                log("已开启加密但没有设置密码，本次未加密")
                            } else {
                                val plain = File(dir, DATA_FILE)
                                val encrypted = File(dir, DATA_ENC_FILE)
                                val ok = runCatching {
                                    encryptFile(plain, encrypted, Prefs.encryptPassword)
                                    true
                                }.getOrDefault(false)
                                if (ok && encrypted.length() > 0) {
                                    plain.delete()
                                    dataFile = DATA_ENC_FILE
                                    cipher = CIPHER_AES
                                    log("数据已加密（AES-256-GCM）")
                                } else {
                                    log("加密失败，保留未加密数据包")
                                }
                            }
                        }
                    }
                }
            }
        }

        var deOk = false
        if (doData) {
            // many apps (the MIUI launcher for one) keep real state in the
            // device-encrypted dir /data/user_de/0/<pkg>; the ce dir alone
            // restores to a factory default
            val deDir = "/data/user_de/0/${app.pkg}"
            if (Shell.isDir(deDir) && Shell.sizeKb(deDir) > 0) {
                val gzDe = if (Prefs.compressionLevel > 0) "-czf" else "-cf"
                val packDe = Shell.run(
                    "cd '$deDir' && tar $gzDe '$dir/$DE_FILE' . 2>'$dir/.tar_err'",
                    1800
                )
                val deKb = Shell.fileBytes("$dir/$DE_FILE")
                deOk = packDe.ok && deKb > 0
                log("附加数据（de）：" + if (deOk) "已打包 ${deKb / 1024} KB" else "打包失败")
            }
        }

        var permsOk = false
        if (doData && Prefs.restorePermissions) {
            val perms = collectPerms(app.pkg)
            if (perms.isNotEmpty()) {
                permsOk = Shell.writeText("$dir/$PERMS_FILE", perms.joinToString("\n") + "\n")
                log(if (permsOk) "已保存权限 ${perms.size} 项" else "权限保存失败")
            } else {
                log("没有可保存的权限记录")
            }
        }

        var ssaidOk = false
        if (doData && Prefs.restoreSsaid) {
            val out = Shell.run(
                "grep -o '<package name=\"${app.pkg}\"[^>]*>' /data/system/users/0/settings_ssaid.xml 2>/dev/null",
                60
            )
            val line = out.output.trim()
            if (line.isNotEmpty()) {
                ssaidOk = Shell.writeText("$dir/$SSAID_FILE", line + "\n")
                log(if (ssaidOk) "已保存 SSAID" else "SSAID 保存失败")
            } else {
                log("该应用没有 SSAID 记录")
            }
        }

        val size = Shell.sizeKb(dir) * 1024L
        val info = JSONObject().apply {
            put("package", app.pkg)
            put("label", app.label)
            put("versionName", app.versionName)
            put("versionCode", app.versionCode)
            put("time", System.currentTimeMillis())
            put("apk", apkOk)
            put("data", dataOk)
            put("cipher", cipher)
            put("compression", COMPRESSION_GZIP)
            put("dataFile", dataFile)
            put("ssaid", ssaidOk)
            put("perms", permsOk)
            put("de", deOk)
            put("size", size)
            put("device", android.os.Build.MODEL)
        }
        Shell.writeText("$dir/$INFO", info.toString(2))
        Shell.run("chmod -R 644 '$dir'/*.json '$dir'/*.txt 2>/dev/null")

        if (!apkOk && !dataOk) {
            Shell.delete(dir)
            return Result.failure(Exception("备份失败：APK 与数据都没有成功"))
        }
        trimLocal(root, app.pkg)
        return Result.success(
            Entry(
                pkg = app.pkg,
                label = app.label,
                dir = dir,
                time = info.optLong("time"),
                hasApk = apkOk,
                hasData = dataOk,
                cipher = cipher,
                compression = COMPRESSION_GZIP,
                versionName = app.versionName,
                sizeBytes = size,
                dataFile = dataFile,
                hasSsaid = ssaidOk,
                hasPerms = permsOk,
                hasDe = deOk,
            )
        )
    }

    /* --------------------------------------------------------------- restore */

    fun restore(
        entry: Entry,
        doApk: Boolean,
        doData: Boolean,
        log: (String) -> Unit,
    ): Result<Unit> {
        // only the storage signature matters - never the device that made it
        if (entry.cipher != CIPHER_NONE && entry.cipher != CIPHER_AES) {
            return Result.failure(Exception("备份使用了 ${entry.cipher} 加密，当前版本无法解密"))
        }
        if (entry.compression != COMPRESSION_GZIP) {
            return Result.failure(Exception("备份使用了 ${entry.compression} 压缩，当前版本不支持"))
        }
        if (entry.cipher == CIPHER_AES && Prefs.encryptPassword.isEmpty()) {
            return Result.failure(
                Exception("该备份已加密，请先在 设置 → 应用备份 里填写备份时用的密码")
            )
        }
        if (!doApk && !doData) return Result.failure(Exception("没有选择还原内容"))
        if (!Shell.rootAvailable()) return Result.failure(Exception("未获取到 root 权限"))

        // drop empty / broken backup dirs instead of failing on them silently
        val localApks = Shell.list("${entry.dir}/$APK_DIR").filter { it.endsWith(".apk") }
        val localData = Shell.exists("${entry.dir}/${entry.dataFile}") &&
                Shell.sizeKb("${entry.dir}/${entry.dataFile}") > 0
        if (localApks.isEmpty() && !localData) {
            log("这份备份没有任何可用文件，已删除该目录")
            Shell.delete(entry.dir)
            return Result.failure(Exception("无效备份（目录为空），已删除"))
        }

        if (doApk && entry.hasApk) {
            val savedApks = Shell.list("${entry.dir}/$APK_DIR").filter { it.endsWith(".apk") }
            val savedAbis = savedApks
                .flatMap { apkAbis(File("${entry.dir}/$APK_DIR/$it")) }
                .distinct()
            val deviceAbis = android.os.Build.SUPPORTED_ABIS.toList()
            log(
                "备份 APK ${savedApks.size} 个，原生库：" +
                        (if (savedAbis.isEmpty()) "无" else savedAbis.joinToString("/"))
            )
            if (savedAbis.isNotEmpty() && deviceAbis.none { it in savedAbis }) {
                // e.g. a 32-bit apk on a device that only advertises arm64: pm
                // would reject it, the install below passes the abi explicitly
                log(
                    "这份备份是 ${savedAbis.joinToString("/")} 包（本机 ${deviceAbis.joinToString("/")}），" +
                            "安装时会显式指定该 ABI"
                )
            }

            // Re-installing the very same version would move /data/app to a new
            // random directory; apps that remember their install path (B站 tribe,
            // split loaders, ...) then crash right after the data restore.
            val installedName = installedVersionName(entry.pkg)
            if (installedName != null && installedName == entry.versionName) {
                log("已安装同版本（${entry.versionName}），跳过安装，只还原数据")
            } else {
            if (doApk && entry.hasApk) {
                log("安装 APK")
                val apks = Shell.list("${entry.dir}/$APK_DIR").filter { it.endsWith(".apk") }
                if (apks.isEmpty()) {
                    log("备份里没有 APK 文件")
                } else {
                    // pm install runs inside system_server, which cannot read files on
                    // /storage/emulated (fuse) - stage them in /data/local/tmp first.
                    val stage = "/data/local/tmp/cb_restore_${entry.pkg.replace('.', '_')}"
                    Shell.run("rm -rf '$stage' && mkdir -p '$stage'")
                    Shell.run("cp -f '${entry.dir}/$APK_DIR'/*.apk '$stage'/ 2>/dev/null")
                    Shell.run("chmod 644 '$stage'/*.apk 2>/dev/null")
                    Shell.run("chown root:shell '$stage'/*.apk 2>/dev/null")
                    val staged = Shell.list(stage).filter { it.endsWith(".apk") }
                    if (staged.isEmpty()) {
                        Shell.run("rm -rf '$stage'")
                        return Result.failure(Exception("无法把 APK 复制到 /data/local/tmp"))
                    }
                    val downgrade = if (Prefs.allowDowngrade) "-d" else ""
                    // pm checks the apk abi against the device default and rejects
                    // a 32-bit only apk on a 64-bit system, even when the 32-bit
                    // runtime is present. Hand the abi the apk carries over.
                    val apkAbiList = staged.flatMap { apkAbis(File("$stage/$it")) }.distinct()
                    val apkAbi = apkAbiList.firstOrNull { it in android.os.Build.SUPPORTED_ABIS }
                        ?: apkAbiList.firstOrNull()
                    val abiFlag = if (apkAbi != null) " --abi $apkAbi" else ""
                    if (apkAbi != null) log("安装 ABI：$apkAbi（本机 ${android.os.Build.SUPPORTED_ABIS.joinToString("/")}）")
                    var output = ""
                    var installed = false
                    if (staged.size == 1) {
                        val single = Shell.run("pm install -r $downgrade -t$abiFlag '$stage/${staged[0]}'", 900)
                        output = single.output.trim()
                        installed = single.ok || output.contains("Success")
                        if (!installed) {
                            val size = Shell.run("stat -c %s '$stage/${staged[0]}'").output.trim()
                            if (size.isNotEmpty()) {
                                log("改用流式安装")
                                val stream = Shell.run(
                                    "cat '$stage/${staged[0]}' | pm install -r $downgrade -t$abiFlag -S $size",
                                    900
                                )
                                output = stream.output.trim()
                                installed = stream.ok || output.contains("Success")
                            }
                        }
                    } else {
                        // split apks are installed through a session, "pm install-multiple"
                        // is not available on every ROM
                        val sizes = staged.associateWith {
                            Shell.run("stat -c %s '$stage/$it'").output.trim().toLongOrNull() ?: 0L
                        }
                        val total = sizes.values.sum()
                        val create = Shell.run("pm install-create -r $downgrade -t$abiFlag -S $total", 300)
                        val session = Regex("\\[(\\d+)]").find(create.output)?.groupValues?.get(1)
                        if (session == null) {
                            log("install-create 失败：" + create.output.trim().take(200))
                            val multi = Shell.run(
                                "pm install-multiple -r $downgrade -t " +
                                        staged.joinToString(" ") { "'$stage/$it'" },
                                900
                            )
                            output = multi.output.trim()
                            installed = multi.ok || output.contains("Success")
                        } else {
                            log("安装会话 $session，共 ${staged.size} 个分片")
                            var written = 0
                            for (apk in staged) {
                                val partSize = sizes[apk] ?: 0L
                                val write = Shell.run(
                                    "pm install-write -S $partSize $session '$apk' '$stage/$apk'",
                                    300
                                )
                                if (!write.ok) {
                                    log("写入 $apk 失败：" + write.output.trim().take(120))
                                    break
                                }
                                written++
                            }
                            if (written == staged.size) {
                                val commit = Shell.run("pm install-commit $session", 900)
                                output = commit.output.trim()
                                installed = commit.ok && !output.contains("Failure")
                            } else {
                                Shell.run("pm install-abandon $session")
                                output = "写入 split 失败（$written/${staged.size}）"
                            }
                        }
                    }
                    Shell.run("rm -rf '$stage'")
                    log(output.take(600))
                    if (!installed) {
                        val alreadyInstalled = Shell.run("pm path '${entry.pkg}' 2>/dev/null")
                            .output.contains("package:")
                        if (alreadyInstalled) {
                            // e.g. a 32-bit APK on a 64-bit-only system: the
                            // installed build stays, only the data is restored
                            log("APK 安装失败，但该应用已安装：继续还原数据")
                        } else {
                            val hint = when {
                                output.contains("NO_MATCHING_ABIS") || output.contains("res=-113") ->
                                    "这份备份的 APK 与新系统的 CPU 架构不兼容（常见于 32 位 APK 装到只支持 64 位的系统）。" +
                                            "请先在应用商店安装该应用，再用「选择程序还原」只勾「数据」还原。"
                                output.contains("VERSION_DOWNGRADE") ->
                                    "备份的版本比已安装的版本旧，系统不允许降级安装。"
                                else -> ""
                            }
                            if (hint.isNotEmpty()) log("提示：" + hint)
                            log(
                                if (Prefs.skipInstallFailure) "已跳过这个应用（安装失败），继续下一个"
                                else "已停止：设置里关闭了「安装失败自动跳过」"
                            )
                            return Result.failure(Exception("APK 安装失败：${output.take(200)}"))
                        }
                    }
                }
            }
            }
        }

        if (doData && entry.hasData) {
            log("还原数据")
            if (entry.pkg == SELF_PACKAGE) {
                log("不能还原自己的数据（会清掉正在运行的备份程序），已跳过")
                return Result.failure(Exception("不能还原自己的数据"))
            }
            Shell.run("am force-stop '${entry.pkg}'")
            val target = dataDirOf(entry.pkg) ?: "/data/data/${entry.pkg}"
            Shell.mkdirs(target)
            // Per-app data carries SELinux MLS categories (app_data_file:s0:c512,c768).
            // If they are gone (older builds ran restorecon), the app can never read
            // the files again - let installd rebuild the directory, then re-extract.
            // restores are always written into a freshly rebuilt data directory:
            // that is the only way to get the per-app SELinux categories back,
            // otherwise the app cannot open its own files ("Permission denied").
            log("重建数据目录（pm clear）以便拿到正确的 SELinux 标签")
            val cleared = Shell.run("pm clear '${entry.pkg}'", 300)
            log("pm clear：" + cleared.output.trim().take(80))
            Shell.mkdirs(target)
            // remember the owner of the freshly rebuilt directory: installd sets
            // the real app uid (also for cloned apps), while tar would rewrite it
            val ownerBefore = Regex("(\\d+):(\\d+)")
                .find(Shell.run("stat -c %u:%g '$target' 2>/dev/null").output)?.value
            log("应用 uid：" + (ownerBefore ?: "未知"))
            // never run restorecon here: it rewrites the per-app MLS categories
            // (app_data_file:s0) and the app itself then cannot read its files
            // stale caches from the current install can conflict with the restored data
            if (!Prefs.backupCache) {
                Shell.run("rm -rf '$target/cache' '$target/code_cache' 2>/dev/null")
            }

            var workFile = "${entry.dir}/${entry.dataFile}"
            var decrypted: File? = null
            if (entry.cipher == CIPHER_AES) {
                log("解密数据")
                val out = File(entry.dir, "data.decrypted.tar.gz")
                val ok = runCatching {
                    decryptFile(File(workFile), out, Prefs.encryptPassword)
                }.getOrDefault(false)
                if (!ok) {
                    return Result.failure(Exception("解密失败：密码不正确或文件损坏"))
                }
                workFile = out.absolutePath
                decrypted = out
            }

            // make sure the archive really holds something before touching the app data
            if (entry.dataFile == DATA_DIR_NAME && Shell.isDir("${entry.dir}/$DATA_DIR_NAME")) {
                log("直接复制数据目录")
                val copy = Shell.run(
                    "cp -a '${entry.dir}/$DATA_DIR_NAME/.' '$target/' 2>&1",
                    3600
                )
                if (!copy.ok) {
                    return Result.failure(Exception("复制数据失败：${copy.output.take(200)}"))
                }
                log("数据已还原")
                if (Prefs.restorePermissions || Prefs.restoreSpecial) {
                    fixDataPermissions(target, entry.pkg, ownerBefore, log)
                }
                if (Prefs.restoreSsaid && entry.hasSsaid) restoreSsaid(entry, log)
                return Result.success(Unit)
            }

            val probe = Shell.run(
                "gzip -dc '$workFile' 2>/dev/null | tar -t 2>/dev/null | head -3",
                1800
            )
            if (probe.output.trim().isEmpty()) {
                decrypted?.delete()
                return Result.failure(
                    Exception("这份备份里没有可用的数据（数据包为空或已损坏），只能还原程序")
                )
            }
            val unpack = Shell.run(
                "gzip -dc '$workFile' | tar -xf - -C '$target' 2>&1",
                3600
            )
            decrypted?.delete()
            if (!unpack.ok || unpack.output.contains("Error", true)) {
                val recovered = Shell.run("find '$target' -type f 2>/dev/null | wc -l")
                    .output.trim().toIntOrNull() ?: 0
                if (recovered <= 0) {
                    return Result.failure(Exception("数据解包失败：${unpack.output.take(300)}"))
                }
                log("部分文件未能解包（tar 退出码 ${unpack.code}）：${unpack.output.lineSequence().firstOrNull()?.take(200)}")
            }

            fixDataPermissions(target, entry.pkg, ownerBefore, log)
            // stale profile locks (Firefox, Chromium) are archived while the app
            // runs; restored they point at a dead process and the app refuses to
            // start, so drop them right after unpacking
            Shell.run(
                "find '$target' -maxdepth 5 -name '.parentlock' -exec rm -f {} + 2>/dev/null; " +
                        "find '$target' -maxdepth 5 -name 'parent.lock' -exec rm -f {} + 2>/dev/null; " +
                        "find '$target' -maxdepth 5 -name 'lock' -type l -exec rm -f {} + 2>/dev/null; " +
                        "find '$target' -maxdepth 5 -name 'Telemetry.FailedProfileLocks.txt' -exec rm -f {} + 2>/dev/null",
                120
            )
            log("已清理残留的 profile 锁文件")
            val files = Shell.run("find '$target' -type f 2>/dev/null | wc -l").output.trim()
            log("数据已还原（$files 个文件）")

            val deArchive = "${entry.dir}/$DE_FILE"
            if (Shell.exists(deArchive) && Shell.fileBytes(deArchive) > 0) {
                val deDir = "/data/user_de/0/${entry.pkg}"
                Shell.mkdirs(deDir)
                val unpackDe = Shell.run("tar -xpf '$deArchive' -C '$deDir' 2>&1", 1800)
                if (unpackDe.ok) {
                    val uid = Regex("uid:(\\d+)")
                        .find(Shell.run("pm list packages -U 2>/dev/null | grep '${entry.pkg}'").output)
                        ?.groupValues?.get(1)
                        ?: ownerBefore?.substringBefore(":")
                    if (!uid.isNullOrEmpty()) {
                        Shell.run("chown -R $uid:$uid '$deDir' 2>/dev/null")
                    }
                    Shell.run("find '$deDir' -type d -exec chmod 771 {} + 2>/dev/null")
                    Shell.run("find '$deDir' -type f -exec chmod 660 {} + 2>/dev/null")
                    log("附加数据（de）已还原")
                } else {
                    log("附加数据（de）解包失败：" + unpackDe.output.take(200))
                }
            }

            if (Prefs.restorePermissions) {
                restorePerms(entry, log)
            }

            if (Prefs.restoreSsaid && entry.hasSsaid) {
                restoreSsaid(entry, log)
            }
        }

        return Result.success(Unit)
    }

    /** ABI folders (lib/<abi>/) inside an apk; empty when it has no native code. */
    private fun apkAbis(file: File): List<String> = runCatching {
        java.util.zip.ZipFile(file).use { zip ->
            zip.entries().asSequence()
                .mapNotNull { entry ->
                    if (!entry.name.startsWith("lib/")) null
                    else entry.name.split('/').getOrNull(1)?.takeIf { it.isNotEmpty() }
                }
                .distinct()
                .toList()
        }
    }.getOrDefault(emptyList())

    /** versionName of the currently installed app, null when not installed. */
    private fun installedVersionName(pkg: String): String? {
        val out = Shell.run("dumpsys package '$pkg' 2>/dev/null | grep -m1 versionName=").output
        return Regex("versionName=(\\S+)").find(out)?.groupValues?.get(1)
    }

    /**
     * chown / chmod / restorecon after writing app data. Without this the files
     * are owned by root and the app itself gets "Permission denied" when it
     * opens its own databases.
     */
    private fun fixDataPermissions(
        target: String,
        pkg: String,
        knownOwner: String?,
        log: (String) -> Unit,
    ) {
        if (Prefs.restorePermissions) {
            // ask several sources: they disagree on some ROMs, and only the one
            // that matches the running process keeps the app able to read its data
            val pmLine = Shell.run("pm list packages -U 2>/dev/null | grep '$pkg'").output.trim()
            val pmUid = Regex("uid:(\\d+)").find(pmLine)?.groupValues?.get(1)
            val dump = Shell.run("dumpsys package '$pkg' 2>/dev/null | grep -m1 'userId='").output
            val dumpUid = Regex("userId=(\\d+)").find(dump)?.groupValues?.get(1)
            log("pm uid=$pmUid dumpsys uid=$dumpUid 目录属主=$knownOwner")
            val dumpOwner = (pmUid ?: dumpUid)?.let { "$it:$it" }
            var owner = dumpOwner ?: knownOwner
            if (owner == null) {
                val stat = Shell.run("stat -c %u:%g '$target' 2>/dev/null").output
                owner = Regex("(\\d+):(\\d+)").find(stat)?.value
            }
            if (dumpOwner != null && knownOwner != null && dumpOwner != knownOwner) {
                log("目录属主 $knownOwner 与系统记录 $dumpOwner 不一致，采用系统记录")
            }
            if (owner != null) {
                Shell.run("chown -R $owner '$target' 2>&1")
                log("属主已还原：$owner")
            } else {
                log("无法确定应用 uid，跳过 chown")
            }
        }
        if (Prefs.restoreSpecial) {
            // directories and files were extracted by root, give them the usual
            // app-data modes, then put the SELinux labels back
            Shell.run("find '$target' -type d -exec chmod 771 {} + 2>/dev/null")
            Shell.run("find '$target' -type f -exec chmod 660 {} + 2>/dev/null")
            Shell.run("find '$target' \\( -name '*.so' -o -name '*.sh' \\) -exec chmod 755 {} + 2>/dev/null")
            // labels of extracted files are inherited from the target directory,
            // restoring them with restorecon would drop the MLS categories
            val sample = Shell.run("ls -ldZ '$target' 2>/dev/null").output.trim()
            log("目录属性：$sample")
            log("已还原特殊权限与 SELinux 上下文")
        }
    }

    /** Real path of the app data directory, null when the app has none. */
    private fun dataDirOf(pkg: String): String? {
        val candidates = listOf(
            "/data/user/0/$pkg",
            "/data/data/$pkg",
            "/data/user_de/0/$pkg",
        )
        candidates.firstOrNull { Shell.isDir(it) }?.let { return it }
        val link = Shell.run("readlink -f '/data/data/$pkg' 2>/dev/null").output.trim()
        return if (link.isNotEmpty() && Shell.isDir(link)) link else null
    }

    fun delete(entry: Entry): Boolean = Shell.delete(entry.dir)

    /** Keeps only the newest [Prefs.maxBackupsPerApp] backups of one package. */
    fun trimLocal(root: String, pkg: String) {
        val keep = Prefs.maxBackupsPerApp
        if (keep <= 0) return
        val pkgDir = "$root/$pkg"
        val pattern = Regex("\\d{4}-\\d{2}-\\d{2}-\\d{2}-\\d{2}-\\d{2}")
        val stamps = Shell.list(pkgDir).filter { pattern.matches(it) }.sortedDescending()
        stamps.drop(keep).forEach { Shell.delete("$pkgDir/$it") }
    }

    /* ----------------------------------------------------------------- ssid */

    /**
     * Runtime permission grants and app-ops live in the system
     * (runtime-permissions.xml / appops.xml), not inside the app data
     * directory, so a data-only restore loses all of them and the app asks
     * again (notifications, camera, ...). Collected on backup, replayed with
     * pm grant / cmd appops set on restore.
     */
    private fun collectPerms(pkg: String): List<String> {
        val result = ArrayList<String>()
        val dump = Shell.run("dumpsys package '$pkg' 2>/dev/null", 120).output
        var inRuntime = false
        for (line in dump.lines()) {
            val trimmed = line.trim()
            if (trimmed == "runtime permissions:") {
                inRuntime = true
                continue
            }
            if (!inRuntime || trimmed.isEmpty()) continue
            // a new section starts with exactly four spaces of indentation
            if (line.startsWith("    ") && !line.startsWith("      ")) {
                inRuntime = false
                continue
            }
            val m = Regex("^(\\S+): granted=true").find(trimmed)
            if (m != null) result.add("P:" + m.groupValues[1])
        }
        val ops = Shell.run("cmd appops get '$pkg' 2>/dev/null", 60).output
        for (line in ops.lines()) {
            val m = Regex("^\\s+([\\w.:]+):\\s+allow").find(line)
            if (m != null) result.add("O:" + m.groupValues[1])
        }
        return result.distinct()
    }

    private fun restorePerms(entry: Entry, log: (String) -> Unit) {
        val raw = Shell.readText("${entry.dir}/$PERMS_FILE")?.trim().orEmpty()
        if (raw.isEmpty()) {
            log("没有保存的权限记录，跳过")
            return
        }
        var perms = 0
        var ops = 0
        var failed = 0
        for (line in raw.lines()) {
            val item = line.trim()
            if (item.isEmpty()) continue
            val res = when {
                item.startsWith("P:") ->
                    Shell.run("pm grant '${entry.pkg}' '${item.removePrefix("P:")}' 2>&1", 60)
                item.startsWith("O:") ->
                    Shell.run("cmd appops set '${entry.pkg}' '${item.removePrefix("O:")}' allow 2>&1", 60)
                else -> null
            } ?: continue
            if (res.code == 0) {
                if (item.startsWith("P:")) perms++ else ops++
            } else {
                failed++
            }
        }
        log("权限已还原：运行时 $perms 项，特殊 $ops 项" + if (failed > 0) "，失败 $failed 项" else "")
    }

    private fun restoreSsaid(entry: Entry, log: (String) -> Unit) {
        val ssaid = Shell.readText("${entry.dir}/$SSAID_FILE")?.trim().orEmpty()
        if (ssaid.isEmpty()) {
            log("没有保存的 SSAID，跳过")
            return
        }
        val pkg = entry.pkg
        val scriptPath = "/data/local/tmp/cb_ssaid_${pkg.replace('.', '_')}.sh"
        val script = buildString {
            appendLine("F=/data/system/users/0/settings_ssaid.xml")
            appendLine("[ -f \"\$F\" ] || { echo nosettings; exit 1; }")
            appendLine("LINE='$ssaid'")
            appendLine("cp -f \"\$F\" \"\$F.cbbak\"")
            appendLine("grep -v 'name=\"$pkg\"' \"\$F\" > \"\$F.new\" || cp -f \"\$F\" \"\$F.new\"")
            appendLine("awk -v line=\"\$LINE\" '{ if (\$0 ~ /<\\/settings>/) print line; print }' \"\$F.new\" > \"\$F.awk\"")
            appendLine("mv -f \"\$F.awk\" \"\$F\"")
            appendLine("rm -f \"\$F.new\"")
            appendLine("chmod 660 \"\$F\"; chown system:system \"\$F\" 2>/dev/null; restorecon \"\$F\" 2>/dev/null")
            appendLine("echo done")
        }
        Shell.writeText(scriptPath, script)
        val result = Shell.run("sh '$scriptPath'", 120)
        Shell.delete(scriptPath)
        if (result.output.contains("done")) {
            log("SSAID 已写入，重启设备后生效")
        } else {
            log("SSAID 还原失败：${result.output.take(200)}")
        }
    }

    /* ------------------------------------------------------------ encryption */

    private fun deriveKey(password: String, salt: ByteArray): ByteArray {
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val spec = PBEKeySpec(password.toCharArray(), salt, 120_000, 256)
        return factory.generateSecret(spec).encoded
    }

    private fun encryptFile(source: File, target: File, password: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(deriveKey(password, salt), "AES"))
        FileOutputStream(target).use { out ->
            out.write(MAGIC.toByteArray())
            out.write(salt)
            out.write(cipher.iv)
            CipherOutputStream(out, cipher).use { cos ->
                FileInputStream(source).use { input -> input.copyTo(cos, 256 * 1024) }
            }
        }
    }

    private fun decryptFile(source: File, target: File, password: String): Boolean = try {
        FileInputStream(source).use { input ->
            val magic = ByteArray(4)
            require(input.read(magic) == 4 && String(magic) == MAGIC) { "bad header" }
            val salt = ByteArray(16)
            require(input.read(salt) == 16) { "bad salt" }
            val iv = ByteArray(12)
            require(input.read(iv) == 12) { "bad iv" }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(deriveKey(password, salt), "AES"),
                GCMParameterSpec(128, iv)
            )
            CipherInputStream(input, cipher).use { cis ->
                FileOutputStream(target).use { out -> cis.copyTo(out, 256 * 1024) }
            }
        }
        target.length() > 0
    } catch (t: Throwable) {
        runCatching { target.delete() }
        false
    }
}
