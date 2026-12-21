package com.spacetraveler.companion

/**
 * **语音输入的契约**（领域层，零 SDK，JVM 可测）。
 *
 * ## 为什么是接口
 *
 * 本项目现在有两条能把"玩家说的一句话"变成文本的通道：
 *
 * | 通道 | 位置 | 什么时候用 |
 * | --- | --- | --- |
 * | 系统 `RecognitionService` | `adapter/SystemSpeechInput` | 主路径。真机自带
 *   `com.qualcomm.qti.voiceai.speech/.SpeechRecognitionService`，不需要 PICO APP ID |
 * | 调试文本注入 | `bird say <一句话>` | 模拟器 / 没有麦克风时回归指令解析与行为 |
 *
 * 将来的 PICO PPS STT（`com.pico.pps:platform-service-speech`）也接这一层：它需要
 * `pvr.app.id` 与真机上 Matrix 的语音服务，代价比系统通道大，所以**不是主路径**
 * （见 `docs/knowledge-base/pico-device/02-platform-services.md`）。
 *
 * 领域层只认识事件，不认识 `SpeechRecognizer` / `ISpeechClient`；
 * 语音最终都落到 `CompanionSystem.say(text)` 这一个入口 —— 与 `bird say` 完全同一条解析器。
 *
 * ## 生命周期（谁开谁关）
 *
 * 教程在场景绑定时 [start]，释放时 [stop]。蜂鸟收起时仅接受问答。
 * 这是负责人 2026-12-11 定的"鸟在场才开麦"口径；调试可用 `bird mic on|off` 单独控制。
 */
interface CompanionSpeechInput {

    /** 开始听（幂等）。没有麦克风权限时只上报一次失败，不抛异常。 */
    fun start()

    /** 停止听并释放识别器（幂等）。 */
    fun stop()

    /** 一行状态（`bird status` / `bird mic status` 用）：在听 / 在识别 / 缺权限 / 错误码。 */
    fun statusLine(): String
}

/**
 * 语音输入上报的事件。
 *
 * 只分四类：就绪、局部、最终、失败。**只有 [Final] 会驱动鸟的行为** ——
 * 局部结果只用来打日志，喂给指令解析器会得到半句话（"啾"），既解析不出命令，
 * 又会在日志里制造"玩家说了但没反应"的假象。
 */
sealed interface CompanionSpeechEvent {

    /**
     * 识别器已经能听（每次重新开麦都会来一条）。
     *
     * @param provider 实际生效的识别服务（`voice_recognition_service` 的当前值）
     */
    data class Ready(val provider: String) : CompanionSpeechEvent

    /** 局部结果：同一句话会来很多次，**不驱动行为**。 */
    data class Partial(val text: String) : CompanionSpeechEvent

    /** 最终文本：唯一驱动 [CompanionCommand.parse] 的事件。 */
    data class Final(val text: String) : CompanionSpeechEvent

    /**
     * 失败 / 降级。
     *
     * @param code 稳定短键（日志判据用：`permission` / `unavailable` / `no_match` / `error5` …）
     * @param message 给人看的一句话（含平台原始错误名）
     */
    data class Failure(val code: String, val message: String) : CompanionSpeechEvent
}

/**
 * 语音链路的**纯策略**（零 SDK，JVM 全测）。
 *
 * 这些数值以前散在适配层里，调一次就要真机重跑；收在这里之后，
 * "多久重启 / 同一句算不算重复"都能在 JVM 里断言。
 */
object CompanionSpeechPolicy {

    /**
     * 一句（或一次错误）与下一次开麦之间的静默间隙（秒）。
     *
     * 取 0.30：识别服务在 `onResults` 之后立刻 `startListening` 有概率返回
     * `ERROR_RECOGNIZER_BUSY`（平台内部还没收尾）；0.3 s 足够它释放，又不至于让
     * 玩家觉得"说完要等一下它才听"。
     */
    const val RESTART_GAP_SECONDS: Float = 0.30f

    /**
     * 同一条最终文本在这个窗口内再次到达，判为重复（秒）。
     *
     * 系统识别服务在 `onResults` 与 `onPartialResults` 的收尾阶段偶尔会把同一句
     * 再报一次；重复执行一次「啾啾，过来」会把鸟重新叫一次（观感上是抖一下）。
     * 1.5 s 是"人不会在 1.5 s 内把同一句话当成两条命令"的保守上界。
     */
    const val DUPLICATE_FINAL_WINDOW_SECONDS: Float = 1.5f

    /** 文本里有没有可判的内容（全空白 / 空串一律丢弃：识别器会给 `""`）。 */
    fun isUsefulTranscript(text: String): Boolean = text.trim().isNotEmpty()

    /**
     * PPS 的「这一段音频里没有语音」错误码（`No valid speeches found in input audio`）。
     *
     * 真机 2026-12-14 实测：一次会话（`autoStop = true`、10 s 窗口）里如果没人说话，
     * PPS **必回**这条错误；玩家随后开口照样能识别。所以它描述的是"这一窗口静音"，
     * 不是链路故障 —— 不能计入 `PpsSpeechInput` 那套"连续失败就停麦"的刹车，
     * 否则安静一分半就自己停麦（[`docs/bugs/BUG-0391`](../../../../../docs/bugs/BUG-0391-bird-stt-silence-stops-mic.md)）。
     */
    const val ASR_ERROR_NO_SPEECH: Int = 1013

    /**
     * 这个错误码是不是"静音窗口"（没听到语音）而不是链路失败。
     *
     * @param code 平台语音 SDK 上报的错误码
     * @return `true` = 静音窗口，只该重开会话，不该累计失败
     */
    fun isSilenceError(code: Int): Boolean = code == ASR_ERROR_NO_SPEECH

    /**
     * 这一条最终文本是不是上一条的重复。
     *
     * @param previousText 上一条最终文本；还没有时为 `null`
     * @param previousAgeSeconds 距上一条最终文本的秒数（第一次可传一个大于窗口的值）
     * @param currentText 这一条最终文本
     * @return `true` = 重复，应当丢弃
     */
    fun isDuplicateFinal(
        previousText: String?,
        previousAgeSeconds: Float,
        currentText: String,
    ): Boolean {
        val previous = previousText?.trim() ?: return false
        if (previous != currentText.trim()) return false
        if (!previousAgeSeconds.isFinite()) return false
        return previousAgeSeconds in 0f..DUPLICATE_FINAL_WINDOW_SECONDS
    }
}
