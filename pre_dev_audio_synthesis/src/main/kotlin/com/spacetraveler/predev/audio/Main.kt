package com.spacetraveler.predev.audio

import com.spacetraveler.predev.audio.analysis.AudioAnalysis
import com.spacetraveler.predev.audio.analysis.AudioReport
import com.spacetraveler.predev.audio.arrival.ArrivalCueRenderer
import com.spacetraveler.predev.audio.arrival.CentralBodyProfile
import com.spacetraveler.predev.audio.dsp.AudioBuffer
import com.spacetraveler.predev.audio.io.WavFile
import com.spacetraveler.predev.audio.sfx.SfxKind
import com.spacetraveler.predev.audio.sfx.SfxRenderer
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import kotlin.system.exitProcess

/** 命令入口。 */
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

private fun dispatch(args: Array<String>): Int = when (args.first().lowercase()) {
    "list" -> {
        list()
        0
    }
    "arrival" -> arrival(args.drop(1))
    "sfx" -> sfx(args.drop(1))
    "batch" -> batch(args.drop(1))
    "analyze" -> analyze(args.drop(1))
    "doctor" -> doctor()
    "-h", "--help", "help" -> {
        printUsage()
        0
    }
    else -> {
        System.err.println("未知子命令：${args.first()}")
        printUsage()
        2
    }
}

private fun printUsage() {
    println(
        """
        用法（在父项目根执行）：
          .\gradlew.bat -p pre_dev_audio_synthesis run --args="list"
          .\gradlew.bat -p pre_dev_audio_synthesis run --args="arrival --profile black-hole --seed 7"
          .\gradlew.bat -p pre_dev_audio_synthesis run --args="sfx --kind warp --seed 7"
          .\gradlew.bat -p pre_dev_audio_synthesis run --args="batch"
          .\gradlew.bat -p pre_dev_audio_synthesis run --args="analyze out/arrival-black-hole-seed7.wav"

        选项：
          --profile <id>   中央天体类型（见 list）
          --kind <id>      基础音效类型（见 list）
          --seed <n>       随机种子（默认 7）
          --duration <s>   覆盖该 profile 的时长（只影响总长，不改变撞击位置）
          --out <dir>      输出目录（默认本子项目 out/）
        """.trimIndent(),
    )
}

/** `list`：列出可用 profile 与音效。 */
private fun list() {
    println("中央天体抵达音效：")
    CentralBodyProfile.all.forEach { profile ->
        println(
            "  ${profile.id.padEnd(14)} ${profile.displayName}  " +
                "基频 %.1fHz / 亮度 %.2f / 撞击 %.2f / %.1fs".format(
                    profile.fundamentalHz,
                    profile.brightness,
                    profile.impactStrength,
                    profile.durationSeconds,
                ),
        )
        println("      ${profile.intent}")
    }
    println()
    println("基础音效：")
    SfxKind.entries.forEach { kind ->
        println("  ${kind.id.padEnd(10)} %.2fs  ${kind.description}".format(kind.durationSeconds))
    }
}

/** `arrival`：渲染一段抵达音效。 */
private fun arrival(arguments: List<String>): Int {
    val options = parseOptions(arguments)
    val profileId = options.string("--profile") ?: run {
        System.err.println("需要 --profile（见 list）")
        return 2
    }
    val seed = options.long("--seed") ?: 7L
    val outputDirectory = options.path("--out") ?: outDir()
    val profile = CentralBodyProfile.byId(profileId).let { base ->
        options.double("--duration")?.let { base.copy(durationSeconds = it) } ?: base
    }

    val buffer = ArrivalCueRenderer().render(profile, seed)
    val path = outputDirectory.resolve("arrival-${profile.id}-seed$seed.wav")
    WavFile.write(path, buffer)
    println("${profile.displayName}（${profile.id}）→ $path")
    printReport(AudioAnalysis.analyze(buffer))
    return 0
}

/** `sfx`：渲染一个基础音效。 */
private fun sfx(arguments: List<String>): Int {
    val options = parseOptions(arguments)
    val kindId = options.string("--kind") ?: run {
        System.err.println("需要 --kind（见 list）")
        return 2
    }
    val seed = options.long("--seed") ?: 7L
    val kind = SfxKind.byId(kindId)
    val buffer = SfxRenderer().render(kind, seed)
    val path = (options.path("--out") ?: outDir()).resolve("sfx-${kind.id}.wav")
    WavFile.write(path, buffer)
    println("${kind.id}（${kind.description}）→ $path")
    printReport(AudioAnalysis.analyze(buffer))
    return 0
}

/** `batch`：全部 profile + 全部音效，并写一份汇总报告。 */
private fun batch(arguments: List<String>): Int {
    val options = parseOptions(arguments)
    val seed = options.long("--seed") ?: 7L
    val directory = options.path("--out") ?: outDir()
    Files.createDirectories(directory)

    val lines = mutableListOf<String>()
    lines += "# 音效批量渲染报告"
    lines += ""
    lines += "- seed：$seed"
    lines += "- 采样率：48000 Hz / 16-bit / 立体声"
    lines += "- 抵达音效峰值目标：-1 dBFS；基础音效：-3 dBFS"
    lines += ""
    lines += "| 文件 | 时长 | 峰值 | RMS | 峰值因数 | 频段(低/中/高) | 重心 | 声道相关 | 问题 |"
    lines += "| --- | --- | --- | --- | --- | --- | --- | --- | --- |"

    CentralBodyProfile.all.forEach { profile ->
        val buffer = ArrivalCueRenderer().render(profile, seed)
        val path = directory.resolve("arrival-${profile.id}-seed$seed.wav")
        WavFile.write(path, buffer)
        val report = AudioAnalysis.analyze(buffer)
        lines += tableRow(path.fileName.toString(), report)
        println("抵达 · ${profile.displayName} → ${path.fileName}  ${report.summary()}")
        report.warnings().forEach { println("   注意：$it") }
    }

    SfxKind.entries.forEach { kind ->
        val buffer = SfxRenderer().render(kind, seed)
        val path = directory.resolve("sfx-${kind.id}.wav")
        WavFile.write(path, buffer)
        val report = AudioAnalysis.analyze(buffer)
        lines += tableRow(path.fileName.toString(), report)
        println("音效 · ${kind.id} → ${path.fileName}  ${report.summary()}")
        report.warnings().forEach { println("   注意：$it") }
    }

    val reportPath = directory.resolve("AUDIO_REPORT.md")
    Files.writeString(reportPath, lines.joinToString("\n"), Charsets.UTF_8)
    println()
    println("汇总报告：$reportPath")
    return 0
}

/** `analyze`：读一个 WAV 出指标。 */
private fun analyze(arguments: List<String>): Int {
    val target = arguments.firstOrNull { !it.startsWith("--") } ?: run {
        System.err.println("需要 WAV 路径")
        return 2
    }
    val buffer = WavFile.read(Paths.get(target))
    println(WavFile.describe(Paths.get(target)))
    printReport(AudioAnalysis.analyze(buffer))
    return 0
}

/** `doctor`：环境与基本自检。 */
private fun doctor(): Int {
    println("[ OK ] JVM：${System.getProperty("java.version")} / ${System.getProperty("java.vendor")}")
    println("[ OK ] 采样率约定：48000 Hz（不依赖声卡，纯离线合成）")
    val directory = outDir()
    val writable = runCatching { Files.isWritable(directory) }.getOrDefault(false)
    println("${if (writable) "[ OK ]" else "[FAIL]"} 输出目录：$directory")
    println("[ OK ] 预置：${CentralBodyProfile.all.size} 个中央天体 / ${SfxKind.entries.size} 个基础音效")
    println()
    println("说明：本子项目不播放音频，只渲染文件；试听请用系统播放器打开 out/ 下的 WAV。")
    return 0
}

/** 打印一份指标。 */
private fun printReport(report: AudioReport) {
    println("  ${report.summary()}")
    val warnings = report.warnings()
    if (warnings.isEmpty()) println("  检查：无明显工程问题")
    else warnings.forEach { println("  注意：$it") }
}

/** 报告表格的一行。 */
private fun tableRow(name: String, report: AudioReport): String = buildString {
    append("| `$name` ")
    append("| %.2fs ".format(report.durationSeconds))
    append("| %.1f dBFS ".format(report.peakDbfs))
    append("| %.1f dBFS ".format(report.rmsDbfs))
    append("| %.1f dB ".format(report.crestFactorDb))
    append("| %.0f/%.0f/%.0f%% ".format(
        report.lowBandRatio * 100, report.midBandRatio * 100, report.highBandRatio * 100,
    ))
    append("| %.0f Hz ".format(report.spectralCentroidHz))
    append("| %.2f ".format(report.channelCorrelation))
    val warnings = report.warnings()
    append("| ${if (warnings.isEmpty()) "—" else warnings.joinToString("；")} |")
}

/** `out/` 目录。 */
private fun outDir(): Path {
    val directory = Paths.get("").toAbsolutePath().normalize().resolve("out")
    Files.createDirectories(directory)
    return directory
}

/** 参数容器。 */
private class Options(private val values: Map<String, String>) {
    fun string(key: String): String? = values[key]?.takeIf { it != "true" }
    fun long(key: String): Long? = string(key)?.toLongOrNull()
    fun double(key: String): Double? = string(key)?.toDoubleOrNull()
    fun path(key: String): Path? = string(key)?.let { Paths.get(it).toAbsolutePath().normalize() }
}

/** 解析 `--key value`。 */
private fun parseOptions(arguments: List<String>): Options {
    val values = mutableMapOf<String, String>()
    var index = 0
    while (index < arguments.size) {
        val key = arguments[index]
        if (!key.startsWith("--")) {
            index++
            continue
        }
        val next = arguments.getOrNull(index + 1)
        if (next != null && !next.startsWith("--")) {
            values[key] = next
            index += 2
        } else {
            values[key] = "true"
            index++
        }
    }
    return Options(values)
}
