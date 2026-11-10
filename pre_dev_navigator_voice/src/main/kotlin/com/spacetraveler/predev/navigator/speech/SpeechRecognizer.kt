package com.spacetraveler.predev.navigator.speech

/**
 * 一次语音识别的结果。
 *
 * @param text 识别文本；空串表示"听到了但没识别出内容"。
 * @param confidence 0–1；STT 引擎不给时为 null（不要伪造置信度）。
 * @param source 引擎标识（`scripted` / `sherpa-onnx` / …），写进日志便于定位。
 */
data class Transcript(
    val text: String,
    val confidence: Double? = null,
    val source: String = "unknown",
)

/**
 * 语音转文字。
 *
 * ## 集成约定
 *
 * 真机上父项目已有平台 STT 时，集成方式是**新增一个实现**，不改调用方。
 * 本子项目不绑定任何平台 API；[ExternalProcessSpeechRecognizer] 只是“本机能跑通”的证明。
 */
interface SpeechRecognizer {
    /** 引擎名，用于 doctor 与日志。 */
    val id: String

    /**
     * 识别一段音频。
     *
     * @param audio 16 kHz / 16-bit / 单声道 PCM（约定）；具体引擎可以自行放宽。
     * @return 识别结果；引擎不可用或识别失败返回 null（调用方降级）。
     */
    fun transcribe(audio: ByteArray?): Transcript?
}
