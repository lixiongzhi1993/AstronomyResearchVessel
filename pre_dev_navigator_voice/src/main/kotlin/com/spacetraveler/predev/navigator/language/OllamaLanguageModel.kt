package com.spacetraveler.predev.navigator.language

import com.spacetraveler.predev.navigator.context.UniverseContext
import com.spacetraveler.predev.navigator.json.MiniJson
import com.spacetraveler.predev.navigator.json.string
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI

/**
 * 通过 HTTP 调用本机 Ollama 上的小模型。
 *
 * ## 前提
 *
 * 使用者自己装 Ollama 并拉好模型（例如 `ollama pull qwen2.5:1.5b`）。
 * 本子项目**不下载**模型、不内置权重、不依赖联网；没有 Ollama 时整条链路自动退回规则回复。
 *
 * ## 超时
 *
 * 连接 400ms / 读取 2000ms。这两个数是"玩家还能忍受的停顿"预算，不是网络调优参数：
 * 超过就该放弃改写，先说话。
 */
class OllamaLanguageModel(
    private val endpoint: String = System.getenv("NAVIGATOR_SLM_ENDPOINT")
        ?: "http://127.0.0.1:11434/api/generate",
    private val modelName: String = System.getenv("NAVIGATOR_SLM_MODEL") ?: "qwen2.5:1.5b",
    private val connectTimeoutMillis: Int = 400,
    private val readTimeoutMillis: Int = 2_000,
) : NavigatorLanguageModel {

    override val id: String = "ollama:$modelName"

    /** 只做 TCP 探测（不跑推理），避免 doctor 也把模型叫醒。 */
    override fun isAvailable(): Boolean = runCatching {
        val uri = URI(endpoint)
        val port = if (uri.port > 0) uri.port else 80
        Socket().use { socket ->
            socket.connect(InetSocketAddress(uri.host, port), connectTimeoutMillis)
        }
        true
    }.getOrDefault(false)

    override fun rewrite(draft: String, context: UniverseContext): String? {
        val body = buildRequestBody(draft, context)
        return try {
            val connection = (URI(endpoint).toURL().openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = connectTimeoutMillis
                readTimeout = readTimeoutMillis
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
            connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val response = if (code in 200..299) {
                connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } else {
                null
            }
            connection.disconnect()
            response?.let { extractResponse(it) }
        } catch (_: Exception) {
            // 连不上 / 模型没拉 / 超时：都当作"不可用"，调用方保留规则回复。
            null
        }
    }

    /** 组装 Ollama 的 generate 请求体（手写 JSON，避免引入序列化依赖）。 */
    private fun buildRequestBody(draft: String, context: UniverseContext): String = buildString {
        append("{")
        append("\"model\":").append(quote(modelName)).append(",")
        append("\"system\":").append(quote(RewritePrompt.SYSTEM)).append(",")
        append("\"prompt\":").append(quote(RewritePrompt.user(draft, context))).append(",")
        append("\"stream\":false,")
        append("\"options\":{\"temperature\":0.2,\"num_predict\":80}")
        append("}")
    }

    /** 从 Ollama 响应里取 `response` 字段；缺字段或空串视为失败。 */
    private fun extractResponse(raw: String): String? {
        val root = runCatching { MiniJson.parseObject(raw) }.getOrNull() ?: return null
        val text = root.string("response")?.trim().orEmpty()
        if (text.isEmpty()) return null
        // 某些模型会把解释也写进来；只取第一句，避免把"提示词复述"念给玩家。
        return text.lineSequence().firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }
    }

    /** 供 doctor 显示的模型名。 */
    fun describe(): String = "endpoint=$endpoint model=$modelName"

    private fun quote(value: String): String =
        "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "") + "\""

    /** 是否被显式启用：默认关闭，避免无意中把每条回复都塞给模型（也避免测试时联网）。 */
    fun isEnabledByDefault(): Boolean = System.getenv("NAVIGATOR_USE_SLM")?.toBoolean() ?: false
}
