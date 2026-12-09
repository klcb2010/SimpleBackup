package com.machiav3lli.backup

import android.util.Base64
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Minimal root shell helper. Every file operation of the backup engine goes
 * through here, so the app can work with directories it cannot reach directly
 * (e.g. /data/data/... and paths outside its own external files dir).
 */
object Shell {
    data class Result(val code: Int, val output: String) {
        val ok: Boolean get() = code == 0
    }

    @Volatile
    var lastRootCheck: Boolean? = null
        private set

    @Volatile
    private var rootCached: Boolean? = null

    fun run(command: String, timeoutSeconds: Long = 600): Result = try {
        val process = ProcessBuilder("su", "-c", command)
            .redirectErrorStream(true)
            .start()
        val output = process.inputStream.bufferedReader().use { it.readText() }
        val finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS)
        if (!finished) {
            process.destroyForcibly()
            Result(-2, output + "\n[timeout]")
        } else {
            Result(process.exitValue(), output)
        }
    } catch (t: Throwable) {
        Result(-1, t.message ?: t.toString())
    }

    fun rootAvailable(force: Boolean = false): Boolean {
        if (!force) rootCached?.let { return it }
        val ok = run("id -u", 20).output.trim().split("\n").lastOrNull()?.trim() == "0"
        rootCached = ok
        lastRootCheck = ok
        return ok
    }

    fun mkdirs(path: String): Boolean = run("mkdir -p '${esc(path)}'").ok

    fun exists(path: String): Boolean = run("test -e '${esc(path)}' && echo 1 || echo 0")
        .output.trim().endsWith("1")

    fun isDir(path: String): Boolean = run("test -d '${esc(path)}' && echo 1 || echo 0")
        .output.trim().endsWith("1")

    fun list(path: String): List<String> = run("ls -1 '${esc(path)}' 2>/dev/null")
        .output.lines().map { it.trim() }.filter { it.isNotEmpty() }

    fun readText(path: String): String? {
        val result = run("cat '${esc(path)}' 2>/dev/null")
        return if (result.ok) result.output else null
    }

    fun readBytes(path: String): ByteArray? {
        // base64 through the shell keeps binary data intact
        val result = run("base64 '${esc(path)}' 2>/dev/null | tr -d '\\n'", 600)
        if (!result.ok) return null
        val data = result.output.trim()
        if (data.isEmpty()) return null
        return runCatching { Base64.decode(data, Base64.DEFAULT) }.getOrNull()
    }

    fun writeText(path: String, content: String): Boolean {
        val parent = File(path).parent ?: return false
        val encoded = Base64.encodeToString(content.toByteArray(), Base64.NO_WRAP)
        return run(
            "mkdir -p '${esc(parent)}' && echo '$encoded' | base64 -d > '${esc(path)}'"
        ).ok
    }

    fun delete(path: String): Boolean = run("rm -rf '${esc(path)}'").ok

    /** Packages currently disabled / frozen (pm list packages -d). */
    fun disabledPackages(): Set<String> =
        run("pm list packages -d", 30).output.lineSequence()
            .map { it.trim().removePrefix("package:").trim() }
            .filter { it.contains('.') }
            .toSet()

    /** Freezes (disable-user) or unfreezes (enable) one package. */
    fun setFrozen(pkg: String, frozen: Boolean, timeoutSeconds: Long = 60): Boolean {
        val command =
            if (frozen) "pm disable-user --user 0 $pkg"
            else "pm enable $pkg"
        val result = run(command, timeoutSeconds)
        val bad = result.output.contains("Error", true) ||
                result.output.contains("Exception", true) ||
                result.output.contains("Unknown", true)
        return !bad
    }

    /** Exact byte size of a file (stat), 0 when missing/unreadable. */
    fun fileBytes(path: String): Long =
        run("stat -c %s '${esc(path)}' 2>/dev/null").output.trim().toLongOrNull() ?: 0L

    fun sizeKb(path: String): Long =
        run("du -sk '${esc(path)}' 2>/dev/null | cut -f1").output.trim().toLongOrNull() ?: 0L

    private fun esc(value: String): String = value.replace("'", "'\\''")
}
