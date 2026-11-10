package com.spacetraveler.predev.techprobe

import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlin.system.exitProcess

/**
 * 命令入口。
 *
 * 子命令：`doctor` / `map` / `find` / `log` / `status`。
 * 全部只读父项目；写入只落在本子项目的 `out/`（经 [ParentRoot.requireWritable] 校验）。
 */
fun main(args: Array<String>) {
    if (args.isEmpty()) {
        printUsage()
        return
    }
    val exitCode = runCatching { dispatch(args) }.getOrElse { error ->
        System.err.println("失败：${error.message}")
        if (System.getenv("PRE_DEV_DEBUG") == "1") error.printStackTrace()
        1
    }
    if (exitCode != 0) exitProcess(exitCode)
}

/** 分发子命令；返回进程退出码。 */
private fun dispatch(args: Array<String>): Int {
    val command = args.first().lowercase()
    val rest = args.drop(1)
    return when (command) {
        "doctor" -> doctor()
        "map" -> map(includeTests = rest.contains("--tests"))
        "find" -> find(rest.joinToString(" "))
        "log" -> log(rest)
        "status" -> status()
        "-h", "--help", "help" -> {
            printUsage()
            0
        }
        else -> {
            System.err.println("未知子命令：$command")
            printUsage()
            2
        }
    }
}

/** 打印用法。 */
private fun printUsage() {
    println(
        """
        用法（在 pre_dev_tech_probe 目录下执行，或从父项目根用 -p 指定）：
          doctor                     自检：父项目根 / 索引 / adb / 设备
          map [--tests]              扫描源码，写 out/parent-map.md
          find <关键词…>              查父项目 docs/index/symbols.json
          log [--grep a|b] [--lines N]  只读拉一次 logcat 快照，写 out/log-<时间>.txt
          status                     只读查看设备 / 应用进程 / 顶层 Activity

        示例：
          .\gradlew.bat -p pre_dev_tech_probe run --args="find 星尘 拖尾"
        """.trimIndent(),
    )
}

/** 自检：把"能不能工作"的四个前提一次说清，避免在别处瞎试。 */
private fun doctor(): Int {
    val parent = ParentRoot.resolve()
    println("父项目根：$parent")
    println("本子项目根：${ParentRoot.localProjectRoot()}")

    val indexFile = SymbolIndexLoader.indexPath(parent)
    val indexReadable = Files.isReadable(indexFile)
    println("索引：$indexFile · ${if (indexReadable) "可读" else "不可读"}")
    if (indexReadable) {
        val index = SymbolIndexLoader.load(parent)
        println("索引条目：${index.entries.size}")
    }

    val adb = AdbReader.resolveAdb()
    println("adb：${adb ?: "未找到（设 ADB_PATH 或 ANDROID_HOME）"}")
    if (adb != null) {
        val devices = AdbReader.devices(adb)
        println("设备：${if (devices.isEmpty()) "无（本子项目不负责启动）" else devices.joinToString(", ")}")
        devices.firstOrNull()?.let { serial ->
            val pid = AdbReader.appPid(adb, serial = serial)
            println("应用进程：${pid ?: "未运行（包名 com.spacetraveler）"}")
            println("顶层 Activity：${AdbReader.topActivity(adb, serial) ?: "读不到"}")
        }
    }
    return 0
}

/** 扫描并落地图。 */
private fun map(includeTests: Boolean): Int {
    val parent = ParentRoot.resolve()
    val report = ParentSourceScanner.scan(parent, includeTests)
    val output = ParentRoot.outDir().resolve("parent-map.md")
    Files.writeString(ParentRoot.requireWritable(output), report.markdown(), Charsets.UTF_8)
    println("扫描完成：${report.files.size} 个文件 / ${report.totalSymbolCount()} 个顶层符号")
    println("地图：$output")
    report.packageSummaries().take(15).forEach {
        println("  ${it.name.ifEmpty { "(其它)" }} · 文件 ${it.fileCount} · 符号 ${it.symbolCount} · SDK 依赖文件 ${it.spatialFileCount}")
    }
    return 0
}

/** 检索索引并打印 `文件:行号`。 */
private fun find(query: String): Int {
    if (query.isBlank()) {
        System.err.println("给一个关键词：find <关键词…>")
        return 2
    }
    val parent = ParentRoot.resolve()
    val hits = SymbolIndexLoader.load(parent).find(query)
    if (hits.isEmpty()) {
        println("没命中：$query")
        println("建议：改用英文符号名 / 中文探针词；或直接 rg 父项目源码。")
        return 0
    }
    println("命中 ${hits.size} 条（按相关度）：")
    hits.forEach { hit ->
        val owner = if (hit.owner.isBlank()) "" else "${hit.owner}."
        println("[${hit.kind}] $owner${hit.name}  ${hit.location}")
        if (hit.summary.isNotBlank()) println("        ${hit.summary}")
        if (hit.probes.isNotEmpty()) println("        探针: ${hit.probes.joinToString(", ")}")
    }
    return 0
}

/** 只读拉日志。 */
private fun log(arguments: List<String>): Int {
    val grepTokens = valueOf(arguments, "--grep")
        ?.split('|')
        ?.map { it.trim() }
        ?.filter { it.isNotEmpty() }
        ?: emptyList()
    val tailLines = valueOf(arguments, "--lines")?.toIntOrNull() ?: 400

    val adb = AdbReader.resolveAdb()
    if (adb == null) {
        System.err.println("找不到 adb（设 ADB_PATH 或 ANDROID_HOME）。本子项目不启动模拟器。")
        return 1
    }
    val serial = AdbReader.devices(adb).firstOrNull()
    if (serial == null) {
        System.err.println("没有处于 device 状态的实例。请先在父项目侧启动，本子项目不会自启。")
        return 1
    }
    val result = AdbReader.logcat(adb, grepTokens, tailLines, serial)
    if (!result.ok) {
        System.err.println("logcat 失败（exit=${result.exitCode}, 超时=${result.timedOut}）")
        return 1
    }
    val timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
    val output = ParentRoot.outDir().resolve("log-$timestamp.txt")
    val header = buildString {
        appendLine("# 采样条件")
        appendLine("- serial: $serial")
        appendLine("- 时间: ${LocalDateTime.now()}")
        appendLine("- grep: ${grepTokens.ifEmpty { listOf("(不过滤)") }.joinToString(", ")}")
        appendLine("- 设备侧 tail 行数: $tailLines")
        appendLine("- 命中行数: ${result.output.lineSequence().count { it.isNotBlank() }}")
        appendLine()
    }
    Files.writeString(ParentRoot.requireWritable(output), header + result.output, Charsets.UTF_8)
    val lines = result.output.lineSequence().count { it.isNotBlank() }
    println("命中 $lines 行 → $output")
    result.output.lineSequence().take(20).forEach { println("  $it") }
    return 0
}

/** 只读查看运行状态。 */
private fun status(): Int {
    val adb = AdbReader.resolveAdb() ?: run {
        System.err.println("找不到 adb。")
        return 1
    }
    val devices = AdbReader.devices(adb)
    if (devices.isEmpty()) {
        println("没有处于 device 状态的实例。")
        return 0
    }
    println("设备：${devices.joinToString(", ")}")
    devices.forEach { serial ->
        println("[$serial] pid=${AdbReader.appPid(adb, serial = serial) ?: "未运行"}")
        println("[$serial] top=${AdbReader.topActivity(adb, serial) ?: "读不到"}")
    }
    return 0
}

/** `--key value` 取值；键不存在返回 `null`。 */
private fun valueOf(arguments: List<String>, key: String): String? {
    val index = arguments.indexOf(key)
    if (index < 0 || index + 1 >= arguments.size) return null
    return arguments[index + 1]
}
