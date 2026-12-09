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

    /**
     * Which way of calling su actually reaches /data/data on this ROM.
     * Magisk sometimes needs the mount-master flag, other managers need an
     * explicit SELinux context, so the first working form is cached.
     */
    @Volatile
    private var suArgs: List<String>? = null

    private fun exec(args: List<String>, command: String, timeoutSeconds: Long): Result = try {
        val cmd = ArrayList<String>(args.size + 2)
        cmd.add("su")
        cmd.addAll(args)
        cmd.add(command)
        val process = ProcessBuilder(cmd).redirectErrorStream(true).start()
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

    private fun candidates(): List<List<String>> = listOf(
        listOf("-c"),
        listOf("-M", "-c"),            // KernelSU / Magisk: global mount namespace
        listOf("--mount-master", "-c"),
        listOf("-W", "-c"),            // KernelSU: no fd wrapper
        listOf("--context", "u:r:magisk:s0", "-c"),
    )

    @Synchronized
    private fun suMode(): List<String> {
        suArgs?.let { return it }
        for (candidate in candidates()) {
            // a real root shell sees every package, an isolated one only a few
            val probe = exec(candidate, "ls /data/data 2>/dev/null | wc -l", 25)
            val count = probe.output.trim().toIntOrNull() ?: 0
            if (count >= 20) {
                suArgs = candidate
                return candidate
            }
        }
        val fallback = listOf("-c")
        suArgs = fallback
        return fallback
    }

    fun run(command: String, timeoutSeconds: Long = 600): Result =
        exec(suMode(), command, timeoutSeconds)

    /**
     * Human readable report of every su form for one package, used by the
     * backup log: shows the SELinux domain, how many entries /data/data has and
     * whether the app data directory is visible at all.
     */
    fun suProbe(pkg: String = ""): String {
        val report = StringBuilder()
        val check = if (pkg.isEmpty()) ""
        else "; ls -d '/data/data/$pkg' 2>&1; ls '/data/data/$pkg' 2>/dev/null | wc -l"
        for (candidate in candidates()) {
            val probe = exec(
                candidate,
                "cat /proc/self/attr/current 2>/dev/null | tr -d '\\000'; " +
                        "ls /data/data 2>/dev/null | wc -l" + check,
                25
            )
            report.append("su ").append(candidate.joinToString(" ")).append(" → ")
                .append(probe.output.trim().replace("\n", " | "))
                .append("\n")
        }
        return report.toString().trim()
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
