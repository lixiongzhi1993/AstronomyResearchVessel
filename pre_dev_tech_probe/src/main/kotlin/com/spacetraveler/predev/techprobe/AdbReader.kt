package com.spacetraveler.predev.techprobe

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.concurrent.TimeUnit

/** 一次外部命令的结果。 */
data class CommandResult(
    /** 进程退出码；超时被杀时是 -1。 */
    val exitCode: Int,
    /** stdout + stderr（已合并）。 */
    val output: String,
    /** 是否因为超时被强制结束。 */
    val timedOut: Boolean,
) {
    /** 正常结束且退出码为 0。 */
    val ok: Boolean get() = !timedOut && exitCode == 0
}

/**
 * 对**已在运行**的设备 / 模拟器的只读访问。
 *
 * ## 安全设计
 *
 * 所有命令都要过 [assertReadOnly] 白名单：
 * 只允许 `devices` / `get-state` / `logcat -d`（不允许 `-c` 清空）/
 * `shell pidof|dumpsys|pm list|ps`。任何 `install` / `push` / `rm` / `reboot` 都会抛异常，
 * 而不是依赖调用方自觉 —— 见 [`.cursor/rules/no-emulator-mutation.mdc`](../../../../../../.cursor/rules/no-emulator-mutation.mdc)。
 *
 * 本类**不启动**模拟器，也不做 `adb forward`（那属于父项目调试通道的前置动作）。
 */
object AdbReader {

    /** 默认超时：日志 dump 可能稍慢，给 15 s。 */
    const val DEFAULT_TIMEOUT_MS = 15_000L

    /** 允许的 `adb shell` 子命令前缀（只读）。 */
    private val ALLOWED_SHELL_PREFIXES = listOf("pidof ", "dumpsys ", "pm list ", "ps ")

    /** 允许的 `adb` 顶层子命令。 */
    private val ALLOWED_TOP_LEVEL = setOf("devices", "get-state", "logcat", "shell")

    /**
     * 校验一组 adb 参数是否只读。
     *
     * 允许前缀 `-s <serial>`（指定实例是只读操作），其余仍按白名单校验。
     *
     * @param adbArgs 不含 `adb` 本身的参数，如 `listOf("logcat", "-d", "-t", "200")`。
     * @throws IllegalArgumentException 命中禁止项。
     */
    fun assertReadOnly(adbArgs: List<String>) {
        val withoutSerial = if (adbArgs.size >= 2 && adbArgs[0] == "-s") adbArgs.drop(2) else adbArgs
        val first = withoutSerial.firstOrNull()?.lowercase()
            ?: throw IllegalArgumentException("adb 参数为空（或只有 -s 没有子命令）")
        require(first in ALLOWED_TOP_LEVEL) {
            "拒绝非只读 adb 命令：`$first`（允许：$ALLOWED_TOP_LEVEL）"
        }
        when (first) {
            "logcat" -> require(!withoutSerial.any { it == "-c" || it == "--clear" }) {
                "拒绝清空日志缓冲（logcat -c）：会破坏父项目正在做的验证"
            }
            "shell" -> {
                val rest = withoutSerial.drop(1).joinToString(" ").lowercase()
                require(ALLOWED_SHELL_PREFIXES.any { rest.startsWith(it) }) {
                    "拒绝非只读 adb shell：`$rest`（允许前缀：$ALLOWED_SHELL_PREFIXES）"
                }
            }
            else -> Unit
        }
    }

    /**
     * 解析 adb 可执行文件。
     *
     * 顺序：`ADB_PATH` 环境变量 → `ANDROID_HOME` / `ANDROID_SDK_ROOT` 的 `platform-tools` → `PATH`。
     *
     * @return 找到则返回绝对路径，找不到返回 `null`（由调用方降级为"无设备"）。
     */
    fun resolveAdb(env: Map<String, String> = System.getenv()): Path? {
        val executable = if (isWindows()) "adb.exe" else "adb"

        env["ADB_PATH"]?.takeIf { it.isNotBlank() }?.let { configured ->
            val path = Paths.get(configured)
            if (Files.isRegularFile(path)) return path.toAbsolutePath().normalize()
        }

        listOf("ANDROID_HOME", "ANDROID_SDK_ROOT").forEach { key ->
            env[key]?.takeIf { it.isNotBlank() }?.let { sdk ->
                val candidate = Paths.get(sdk, "platform-tools", executable)
                if (Files.isRegularFile(candidate)) return candidate.toAbsolutePath().normalize()
            }
        }

        val pathVariable = env["PATH"].orEmpty()
        pathVariable.split(java.io.File.pathSeparatorChar).filter { it.isNotBlank() }.forEach { entry ->
            val candidate = Paths.get(entry, executable)
            if (Files.isRegularFile(candidate)) return candidate.toAbsolutePath().normalize()
        }
        return null
    }

    /**
     * 执行一条（已校验的）adb 命令。
     *
     * @param adb `adb` 可执行文件路径。
     * @param args 参数列表（会先过 [assertReadOnly]）。
     * @param timeoutMs 超时；超时后 `destroyForcibly` 并返回 `timedOut = true`。
     */
    fun run(adb: Path, args: List<String>, timeoutMs: Long = DEFAULT_TIMEOUT_MS): CommandResult {
        assertReadOnly(args)
        val process = ProcessBuilder(listOf(adb.toString()) + args)
            .redirectErrorStream(true)
            .start()
        val output = StringBuilder()
        val reader = Thread {
            process.inputStream.bufferedReader(Charsets.UTF_8).useLines { lines ->
                lines.forEach { output.appendLine(it) }
            }
        }
        reader.isDaemon = true
        reader.start()
        val finished = process.waitFor(timeoutMs, TimeUnit.MILLISECONDS)
        if (!finished) {
            process.destroyForcibly()
            reader.join(1_000)
            return CommandResult(exitCode = -1, output = output.toString(), timedOut = true)
        }
        reader.join(2_000)
        return CommandResult(exitCode = process.exitValue(), output = output.toString(), timedOut = false)
    }

    /**
     * 看设备列表。
     *
     * @return 处于 `device` 状态的 serial 列表（不含 `offline` / `unauthorized`）。
     */
    fun devices(adb: Path): List<String> =
        run(adb, listOf("devices"))
            .output.lineSequence()
            .drop(1)
            .map { it.trim() }
            .filter { it.isNotEmpty() && it.endsWith("\tdevice") }
            .map { it.substringBefore('\t').trim() }
            .toList()

    /** 应用进程 pid；没在跑返回 `null`。 */
    fun appPid(adb: Path, packageName: String = "com.spacetraveler", serial: String? = null): String? {
        val args = buildList {
            if (serial != null) addAll(listOf("-s", serial))
            addAll(listOf("shell", "pidof", packageName))
        }
        val result = run(adb, args)
        return result.output.trim().takeIf { result.ok && it.isNotBlank() }
    }

    /** 顶层 Activity（只读 dumpsys 摘要）。 */
    fun topActivity(adb: Path, serial: String? = null): String? {
        val args = buildList {
            if (serial != null) addAll(listOf("-s", serial))
            addAll(listOf("shell", "dumpsys", "activity", "activities"))
        }
        val result = run(adb, args)
        if (!result.ok) return null
        return result.output.lineSequence()
            .firstOrNull { it.contains("mResumedActivity") || it.contains("topResumedActivity") }
            ?.trim()
    }

    /**
     * 拉一次日志快照并按关键字过滤。
     *
     * @param grepTokens 任一命中即保留（大小写不敏感）；空表示不过滤。
     * @param tailLines 请求设备侧最近多少行（再过滤）。
     */
    fun logcat(
        adb: Path,
        grepTokens: List<String>,
        tailLines: Int = 400,
        serial: String? = null,
    ): CommandResult {
        val args = buildList {
            if (serial != null) addAll(listOf("-s", serial))
            addAll(listOf("logcat", "-d", "-t", tailLines.toString()))
        }
        val result = run(adb, args)
        if (grepTokens.isEmpty() || !result.ok) return result
        val filtered = result.output.lineSequence()
            .filter { line -> grepTokens.any { token -> line.contains(token, ignoreCase = true) } }
            .joinToString("\n")
        return result.copy(output = filtered)
    }

    /** Windows 判定（只影响 adb 可执行文件名）。 */
    private fun isWindows(): Boolean =
        System.getProperty("os.name").orEmpty().lowercase().contains("win")
}
