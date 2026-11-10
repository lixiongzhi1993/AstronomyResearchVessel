package com.spacetraveler.predev.navigator.speech

import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 调用**本机已有**的 STT 可执行文件（sherpa-onnx / whisper.cpp / 自建脚本）。
 *
 * ## 边界
 *
 * - 本子项目**不下载**模型、不打包二进制；只负责"有就用，没有就明说没有"。
 * - 命令必须由使用者在环境变量 `NAVIGATOR_STT_COMMAND` 里给出（空格分隔），
 *   例如 `whisper-cli -m ggml-base.bin -f {audio}`；`{audio}` 会替换成临时 WAV 路径。
 * - 标准输出即识别文本（一行）；超时 / 非零退出 / 空输出都返回 null。
 *
 * ## 安全
 *
 * 不拼接 shell：用 [ProcessBuilder] 的数组形式启动，避免命令注入。
 */
class ExternalProcessSpeechRecognizer(
    private val commandTemplate: List<String>,
    private val timeoutMillis: Long = 4_000,
    override val id: String = "external",
) : SpeechRecognizer {

    init {
        require(commandTemplate.isNotEmpty()) { "命令不能为空" }
    }

    override fun transcribe(audio: ByteArray?): Transcript? {
        if (audio == null || audio.isEmpty()) return null
        val temporaryFile = File.createTempFile("navigator-stt-", ".wav")
        return try {
            temporaryFile.writeBytes(audio)
            val command = commandTemplate.map { it.replace("{audio}", temporaryFile.absolutePath) }
            val process = ProcessBuilder(command)
                .redirectErrorStream(true)
                .start()
            val finished = process.waitFor(timeoutMillis, TimeUnit.MILLISECONDS)
            if (!finished) {
                process.destroyForcibly()
                return null
            }
            val output = process.inputStream.bufferedReader().readText().trim()
            if (process.exitValue() != 0 || output.isEmpty()) null
            else Transcript(text = output.lineSequence().first(), source = id)
        } catch (_: Exception) {
            // 二进制缺失 / 不可执行：调用方应当降级为文本输入，而不是崩掉。
            null
        } finally {
            temporaryFile.delete()
        }
    }

    companion object {
        /**
         * 按环境变量构造；未配置时返回 null（doctor 会提示"未配置"）。
         */
        fun fromEnvironment(): ExternalProcessSpeechRecognizer? {
            val raw = System.getenv("NAVIGATOR_STT_COMMAND")?.trim().orEmpty()
            if (raw.isEmpty()) return null
            val parts = raw.split(Regex("\\s+")).filter { it.isNotEmpty() }
            return if (parts.isEmpty()) null else ExternalProcessSpeechRecognizer(parts)
        }
    }
}
