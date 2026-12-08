package com.machiav3lli.backup

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Backup / restore logs. One file per task. The directory is verified to be
 * writable at init time (external app dir first, internal files dir as
 * fallback) so logs never silently disappear.
 */
object Logging {
    private var dir: File? = null
    private var initError: String? = null

    fun init(context: Context) {
        if (dir != null) return
        val candidates = listOfNotNull(
            context.getExternalFilesDir(null),
            context.filesDir,
        )
        for (base in candidates) {
            val candidate = File(base, "Logs")
            val ok = runCatching {
                candidate.mkdirs()
                val probe = File(candidate, ".probe")
                probe.writeText("ok")
                probe.delete()
                true
            }.getOrDefault(false)
            if (ok) {
                dir = candidate
                return
            }
        }
        initError = "无法创建可写的日志目录"
    }

    fun directory(): File = dir ?: File("/data/local/tmp/cloud_backup_logs")

    fun initError(): String? = initError

    fun begin(title: String): File? {
        val folder = dir
        if (folder == null) {
            initError = initError ?: "日志目录未初始化"
            return null
        }
        runCatching { folder.mkdirs() }
        val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date())
        val safe = title
            .replace(Regex("[^\\p{L}\\p{N}]+"), "_")
            .trim('_')
            .take(40)
            .ifEmpty { "task" }
        val file = File(folder, "${stamp}_${safe}.log")
        val head = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val written = runCatching {
            file.writeText("===== $head  $title =====\n")
            true
        }.getOrDefault(false)
        if (!written) {
            initError = "写入日志失败：${file.absolutePath}"
            return null
        }
        return file
    }

    fun append(file: File?, line: String) {
        val target = file ?: return
        runCatching { target.appendText(line + "\n") }
    }

    fun end(file: File?) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        append(file, "===== $time  结束 =====")
    }

    data class Entry(val name: String, val time: Long, val size: Long) {
        val title: String
            get() = name.removeSuffix(".log")
                .split("_")
                .drop(2)
                .joinToString("_")
                .replace('_', ' ')
                .ifEmpty { name }
    }

    fun list(): List<Entry> = runCatching {
        dir?.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".log") }
            ?.map { Entry(it.name, it.lastModified(), it.length()) }
            ?.sortedByDescending { it.time }
            ?: emptyList()
    }.getOrDefault(emptyList())

    fun read(name: String): String =
        runCatching { File(directory(), name).readText() }.getOrDefault("")

    fun delete(name: String) {
        runCatching { File(directory(), name).delete() }
    }

    fun clear() {
        runCatching { dir?.listFiles()?.forEach { it.delete() } }
    }

    /** Deletes log files older than [days]; 0 keeps them forever (never cleanup). */
    fun cleanup(days: Int) {
        if (days <= 0) return
        val limit = System.currentTimeMillis() - days * 24L * 60L * 60L * 1000L
        runCatching {
            dir?.listFiles()?.forEach { file ->
                if (file.isFile && file.name.endsWith(".log") && file.lastModified() < limit) {
                    file.delete()
                }
            }
        }
    }
}
