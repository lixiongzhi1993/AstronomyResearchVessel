package com.spacetraveler.predev.navigator.speech

/**
 * 按脚本逐句"识别"。
 *
 * 用途：
 * 1. 单测与 demo：不依赖麦克风与任何二进制；
 * 2. 集成初期：先用脚本回放真实玩家的录音转写结果，验证回复质量。
 *
 * 线程安全：内部用 synchronized 取下一句，允许会话线程与测试线程混用。
 */
class ScriptedSpeechRecognizer(
    lines: List<String>,
    override val id: String = "scripted",
) : SpeechRecognizer {

    private val queue = ArrayDeque(lines.map { it.trim() }.filter { it.isNotEmpty() })

    /**
     * 取下一句。
     *
     * 用完就返回 null（**不重复最后一句**）：上一版会重复，导致 `demo` 永远结束不了。
     */
    override fun transcribe(audio: ByteArray?): Transcript? = synchronized(this) {
        queue.removeFirstOrNull()?.let { Transcript(text = it, confidence = 1.0, source = id) }
    }

    /** 还剩多少句没播。 */
    fun remaining(): Int = synchronized(this) { queue.size }
}
