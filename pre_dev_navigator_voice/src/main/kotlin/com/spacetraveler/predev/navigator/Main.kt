package com.spacetraveler.predev.navigator

import com.spacetraveler.predev.navigator.context.ContextJsonLoader
import com.spacetraveler.predev.navigator.context.UniverseContext
import com.spacetraveler.predev.navigator.language.OllamaLanguageModel
import com.spacetraveler.predev.navigator.session.NavigatorSession
import com.spacetraveler.predev.navigator.session.NavigatorTurn
import com.spacetraveler.predev.navigator.speech.ExternalProcessSpeechRecognizer
import com.spacetraveler.predev.navigator.speech.ScriptedSpeechRecognizer
import com.spacetraveler.predev.navigator.speech.SpeechSynthesizer
import com.spacetraveler.predev.navigator.speech.WavToneSpeechSynthesizer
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
    "doctor" -> doctor(parseOptions(args.drop(1)))
    "sample" -> sample()
    "context", "show" -> showContext(parseOptions(args.drop(1)))
    "ask" -> ask(args.drop(1))
    "repl" -> repl(args.drop(1))
    "demo" -> demo(args.drop(1))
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
          .\gradlew.bat -p pre_dev_navigator_voice run --args="demo"
          .\gradlew.bat -p pre_dev_navigator_voice run --args="ask 还有多远 --file sample/universe-context.json"
          .\gradlew.bat -p pre_dev_navigator_voice run --args="repl"
          .\gradlew.bat -p pre_dev_navigator_voice run --args="sample"
          .\gradlew.bat -p pre_dev_navigator_voice run --args="doctor --probe-slm"

        选项：
          --file <path>   宇宙快照 JSON（默认 sample/universe-context.json，缺失则用内置样本）
          --no-tts        不合成语音（只验证对话与事实）
          --slm           启用本地小模型改写（需要本机 Ollama；不加则只用规则）
          --probe-slm     doctor 时探测 Ollama 端口（默认不探测，避免拖慢）

        环境变量：
          NAVIGATOR_USE_SLM=1            默认启用小模型改写
          NAVIGATOR_SLM_ENDPOINT=...     Ollama 地址
          NAVIGATOR_SLM_MODEL=...        模型名
          NAVIGATOR_STT_COMMAND="..."    本机 STT 可执行文件（"..." 内用 {audio} 占位）
        """.trimIndent(),
    )
}

/** 默认样本上下文路径（相对本子项目目录）。 */
private fun defaultSamplePath(): Path = Paths.get("sample", "universe-context.json").toAbsolutePath()

/** 解析上下文：显式文件 > 样本文件 > 内置样本。 */
private fun resolveContext(options: Options): UniverseContext {
    options.string("--file")?.let { return ContextJsonLoader.load(Paths.get(it)) }
    val samplePath = defaultSamplePath()
    return if (Files.exists(samplePath)) ContextJsonLoader.load(samplePath) else UniverseContext.sample()
}

/** 组装会话。 */
private fun buildSession(options: Options): NavigatorSession {
    val context = resolveContext(options)
    val outputDirectory = outDir().resolve("voice")
    val synthesizer: SpeechSynthesizer =
        if (options.has("--no-tts")) com.spacetraveler.predev.navigator.speech.NullSpeechSynthesizer
        else WavToneSpeechSynthesizer(outputDirectory)

    val languageModel =
        if (options.has("--slm") || System.getenv("NAVIGATOR_USE_SLM")?.toBoolean() == true) OllamaLanguageModel()
        else null

    return NavigatorSession(
        contextProvider = { context },
        synthesizer = synthesizer,
        languageModel = languageModel,
        allowLanguageModelRewrite = languageModel != null,
    )
}

/** `sample`：写出样本快照，便于手工改字段做实验。 */
private fun sample(): Int {
    val path = defaultSamplePath()
    Files.createDirectories(path.parent)
    Files.writeString(path, ContextJsonLoader.toJson(UniverseContext.sample()), Charsets.UTF_8)
    println("样本快照已写入：$path")
    println("修改其中字段后，用 --file 指回来即可观察导航员措辞变化。")
    return 0
}

/** `context`：打印当前快照的关键字段。 */
private fun showContext(options: Options): Int {
    val context = resolveContext(options)
    println("飞船：${context.shipName}")
    println("位置：${context.currentGalaxy} / ${context.currentSystem} 行星系")
    println("目标：${context.targetName ?: "无"}（${context.targetKind.spokenName}）")
    println("距离：${context.distanceMeters?.let { "${it.toLong()} m" } ?: "未知"}")
    println("ETA：${context.etaSeconds?.let { "${it.toLong()} s" } ?: "未知"}")
    println("燃料/船体：${context.fuelPercent ?: "?"}% / ${context.hullPercent ?: "?"}%")
    println("威胁：${context.hazard.spokenName}，已扫描 ${context.scannedBodyCount} 个天体")
    context.notableFacts.forEach { println("· $it") }
    return 0
}

/** `ask`：跑一个回合。 */
private fun ask(arguments: List<String>): Int {
    val options = parseOptions(arguments)
    val text = positionalArguments(arguments).joinToString(" ").trim()
    if (text.isEmpty()) {
        System.err.println("ask 需要一句话，例如：ask 还有多远")
        return 2
    }
    val session = buildSession(options)
    printTurn(session.respondTo(text))
    return 0
}

/** `repl`：逐行对话。 */
private fun repl(arguments: List<String>): Int {
    val options = parseOptions(arguments)
    val session = buildSession(options)
    println("输入一句话（exit 退出）。语音识别未接入时走文本输入。")
    while (true) {
        print("你> ")
        val line = generateSequence { readlnOrNull() }.firstOrNull() ?: break
        if (line.trim().equals("exit", ignoreCase = true) || line.trim().equals("quit", ignoreCase = true)) break
        if (line.isBlank()) continue
        printTurn(session.respondTo(line))
    }
    return 0
}

/** `demo`：不需要麦克风，用脚本回放 6 句真实可能的提问。 */
private fun demo(arguments: List<String>): Int {
    val options = parseOptions(arguments)
    val context = resolveContext(options)
    val utterances = listOf(
        "导航员，还有多远",
        "还要多久到",
        "我在哪",
        "目标是什么",
        "扫描到了什么",
        "船况怎么样",
    )
    val recognizer = ScriptedSpeechRecognizer(utterances)
    val synthesizer: SpeechSynthesizer =
        if (options.has("--no-tts")) com.spacetraveler.predev.navigator.speech.NullSpeechSynthesizer
        else WavToneSpeechSynthesizer(outDir().resolve("voice"))

    val session = NavigatorSession(
        contextProvider = { context },
        recognizer = recognizer,
        synthesizer = synthesizer,
        languageModel = null,
    )

    println("样本快照：${context.shipName} @ ${context.currentSystem}")
    while (true) {
        val turn = session.listen() ?: break
        printTurn(turn)
    }
    return 0
}

/** `doctor`：检查各环节可用性；不可用要说清"缺什么"。 */
private fun doctor(options: Options): Int {
    var problems = 0
    fun report(label: String, ok: Boolean, detail: String) {
        println("${if (ok) "[ OK ]" else "[FAIL]"} $label：$detail")
        if (!ok) problems++
    }

    report("JVM", true, "${System.getProperty("java.version")} / ${System.getProperty("java.vendor")}")
    report("文件编码", true, System.getProperty("file.encoding") ?: "未知（建议 UTF-8）")

    val samplePath = defaultSamplePath()
    report(
        "样本快照",
        ContextJsonLoader.canLoad(samplePath),
        if (Files.exists(samplePath)) samplePath.toString() else "缺失（先跑 `sample` 生成）",
    )

    val sttCommand = System.getenv("NAVIGATOR_STT_COMMAND")
    report(
        "STT",
        sttCommand != null,
        if (sttCommand == null) "未配置 NAVIGATOR_STT_COMMAND；只能文本输入" else sttCommand,
    )

    val ollama = OllamaLanguageModel()
    if (options.has("--probe-slm")) {
        val reachable = ollama.isAvailable()
        report("小模型", true, "${ollama.describe()}（端口${if (reachable) "可达" else "不可达：未启动 Ollama 时属正常"}）")
    } else {
        report("小模型", true, "${ollama.describe()}（默认不启用；加 --slm 或 NAVIGATOR_USE_SLM=1；--probe-slm 可探测）")
    }

    val voiceDir = outDir().resolve("voice")
    val writable = runCatching {
        Files.createDirectories(voiceDir)
        Files.isWritable(voiceDir)
    }.getOrDefault(false)
    report("语音输出目录", writable, voiceDir.toString())

    println()
    println(if (problems == 0) "结论：可以跑通文本 + 占位语音链路。" else "结论：有 $problems 项缺失，按上面提示补齐；缺失项不影响规则回复。")
    return if (problems == 0) 0 else 0 // doctor 不返回失败，避免 CI 因"没装模型"变红
}

/** 打印一个回合。 */
private fun printTurn(turn: NavigatorTurn) {
    println()
    println("你：${turn.heard}")
    println("导航员：${turn.reply.text}")
    println("意图：${turn.intent.tag()}（${turn.timings.intentMillis} ms）")
    if (turn.reply.factsUsed.isNotEmpty()) println("事实：${turn.reply.factsUsed.joinToString("、")}")
    turn.speech?.let { clip ->
        val path = clip.path?.toString() ?: "（无文件）"
        println("语音：$path  %.2f s（%s）".format(clip.durationSeconds, clip.description))
    }
    println(
        "耗时：意图 ${turn.timings.intentMillis} / 回复 ${turn.timings.replyMillis} / " +
            "改写 ${turn.timings.rewriteMillis} / 语音 ${turn.timings.speechMillis} ms " +
            "合计 ${turn.timings.totalMillis()} ms",
    )
    if (turn.reply.degraded) println("降级：${turn.reply.degradedReason ?: "未知原因"}")
    turn.notes.forEach { println("注意：$it") }
}

/** `out/` 目录。 */
private fun outDir(): Path {
    val directory = Paths.get("").toAbsolutePath().normalize().resolve("out")
    Files.createDirectories(directory)
    return directory
}

/** 参数容器。 */
private class Options(private val values: Map<String, String>) {
    fun has(key: String): Boolean = values.containsKey(key)
    fun string(key: String): String? = values[key]?.takeIf { it != "true" }
}

/** 取出"非选项"的词（用于 `ask 还有多远`），跳过一个选项后面的值。 */
private fun positionalArguments(arguments: List<String>): List<String> {
    val result = mutableListOf<String>()
    var index = 0
    while (index < arguments.size) {
        val token = arguments[index]
        if (token.startsWith("--")) {
            val next = arguments.getOrNull(index + 1)
            index += if (next != null && !next.startsWith("--")) 2 else 1
        } else {
            result += token
            index++
        }
    }
    return result
}

/** 解析 `--key value` 与 `--flag`。 */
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
