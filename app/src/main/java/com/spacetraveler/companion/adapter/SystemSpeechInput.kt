package com.spacetraveler.companion.adapter

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import com.spacetraveler.companion.CompanionSpeechEvent
import com.spacetraveler.companion.CompanionSpeechInput
import com.spacetraveler.companion.CompanionSpeechPolicy
import java.util.Locale

/** 日志标签：与项目其它模块同一串（`adb logcat -s SpaceTraveler` 一次筛出）。 */
private const val TAG_SPEECH = "SpaceTraveler"

/**
 * 用**系统 `RecognitionService`** 把麦克风语音变成文本（`android.speech.SpeechRecognizer`）。
 *
 * ## 它不是主路径（2026-12-14 真机实测后改写）
 *
 * 这条通道曾经是主路径，理由是"设备上有一个现成的识别服务、不需要 PICO APP ID"：
 *
 * ```
 * android.speech.RecognitionService → com.qualcomm.qti.voiceai.speech/.SpeechRecognitionService
 * settings get secure voice_recognition_service = com.qualcomm.qti.voiceai.speech/.SpeechRecognitionService
 * ```
 *
 * 但真机（`PB3110MGLB140225B` / OS 6.3.1）上它**根本出不了结果**：Qualcomm 的实现内部走
 * `ASRModuleForDSP`，要求调用方自带 DSP 模型文件（`android.speech.extra.EXTRA_ASR_MODEL_FILE` 等
 * 私有 extra），标准 `startListening(intent)` 拿不到模型，HAL 直接失败：
 *
 * ```text
 * W System.err: android.os.ServiceSpecificException: INVALID (code -1)
 * W System.err:   at vendor.qti.hardware.qasr.IQasr$Stub$Proxy.initSession(IQasr.java:236)
 * E ASRModuleForDSP: Hal service init session fail!
 * W SpaceTraveler: BIRD-STT: 识别错误 4（server）识别服务出错
 * ```
 *
 * 连续 `ERROR_SERVER` 到 [MAX_CONSECUTIVE_FAILURES] 次本类就按设计停麦 —— 现象就是
 * "喊『啾啾过来』没反应"。
 *
 * **现在的主路径是 [PpsSpeechInput]**（PICO 平台服务的语音识别，ASR 引擎跑在系统 Matrix 里）。
 * 本类保留为**可切换的备选通道**（`bird mic engine system`）：换一台系统自带合格识别服务的设备
 * 时它仍然可用，而且它不需要 APP ID、不联网、不受 PPS 的 60 s 会话限制。
 * 两条通道都实现 [CompanionSpeechInput]，选择在 [SpeechEngineSwitch] 里一处完成。
 *
 * ## 连续听：一句说完自动再开
 *
 * 系统识别器是"一次一句话"的语义：`onResults` / 可恢复的 `onError` 之后必须重新
 * `startListening`。本类在收尾后延迟 [CompanionSpeechPolicy.RESTART_GAP_SECONDS] 自动重开，
 * 直到 [stop]。**不可恢复的错误**（缺权限 / 服务不可用 / 语言不支持）不重开，避免刷屏。
 *
 * ## 线程
 *
 * `SpeechRecognizer` 必须在**主线程**创建与调用，它的回调也回到主线程。本类对外的方法
 * 可以在任意线程调用（内部 post 到主线程），[onEvent] 一律在主线程发出，
 * 所以调用方可以直接改实体状态。
 *
 * ## 失败形态（都要有可见行为）
 *
 * | 情况 | 上报 | 重开 |
 * | --- | --- | --- |
 * | 缺 `RECORD_AUDIO` | [CompanionSpeechEvent.Failure] `permission`，并申请一次 | ❌ |
 * | 设备没有识别服务 | `unavailable` | ❌ |
 * | 没听清 / 超时 / 服务忙 | `no_match` / `speech_timeout` / `recognizer_busy` | ✅ |
 * | 语言不支持 / 权限被拒 / 服务断开 | `language_not_supported` / `insufficient_permissions` / `server_disconnected` | ❌ |
 *
 * @param context 应用上下文（只用来检查权限 / 读系统设置；不持有 Activity）
 * @param onEvent 事件出口（主线程）
 */
class SystemSpeechInput(
    private val context: Context,
    private val onEvent: (CompanionSpeechEvent) -> Unit,
) : CompanionSpeechInput {

    /** 主线程 Handler：创建识别器、开麦、重启都排在这里。 */
    private val handler = Handler(Looper.getMainLooper())

    /** 当前识别器；`null` = 还没创建过或已经销毁。 */
    private var recognizer: SpeechRecognizer? = null

    /** 是否处于"应该在听"（[start] 之后、[stop] 之前）。重启只看它。 */
    private var running = false

    /** 是否已经申请过麦克风权限（避免每次 start 都弹一次）。 */
    private var permissionAsked = false

    /** 最终结果条数（状态读数）。 */
    private var finalCount = 0

    /** 局部结果条数（状态读数；只用来判断"引擎到底在不在出结果"）。 */
    private var partialCount = 0

    /** 失败次数（状态读数）。 */
    private var failureCount = 0

    /**
     * 连续失败次数（没有任何结果就报错）。
     *
     * 可恢复错误会重开麦；但如果平台一直失败（例如服务半死、麦克风被别的应用占着），
     * 0.3 s 一次的重开就会刷爆日志。超过 [MAX_CONSECUTIVE_FAILURES] 直接停麦并写明原因，
     * 等下一次 `mic on`。
     */
    private var consecutiveFailures = 0

    /** 上一条最终文本与它的时刻（单调钟，秒），用于去重。 */
    private var lastFinalText: String? = null
    private var lastFinalAtSeconds: Float = 0f

    /** 上一条局部文本（同一句会重复上报，只在变化时打日志）。 */
    private var lastPartialText: String = ""

    /** 一行状态（`bird mic status` / `bird status` 用）。 */
    private var status: String = "未启动"

    override fun start() {
        runOnMain { startOnMain() }
    }

    override fun stop() {
        runOnMain { stopOnMain() }
    }

    override fun statusLine(): String {
        val service = recognitionServiceName()
        return "STT：状态=$status 在听=${if (running) "是" else "否"} " +
            "最终=$finalCount 局部=$partialCount 失败=$failureCount 服务=$service"
    }

    // ---- 主线程实现 ---------------------------------------------------------

    /** [start] 的主线程体：权限 → 服务可用 → 建识别器 → 开麦。 */
    private fun startOnMain() {
        if (running) return
        if (!MicrophoneAccess.granted(context)) {
            status = "缺录音权限"
            failureCount++
            onEvent(
                CompanionSpeechEvent.Failure(
                    code = "permission",
                    message = "没有 android.permission.RECORD_AUDIO（已申请，授权后自动开麦）",
                ),
            )
            // 授权弹窗的结果不经过本类：与房间扫描同一条做法 —— 轮询权限位，
            // 授权一到就自己开麦（目标 1 秒级，够快；超时就放弃，等下一次 `mic on`）。
            if (!permissionAsked) {
                permissionAsked = true
                MicrophoneAccess.request(context)
            }
            MicrophoneAccess.await(context, handler) { startOnMain() }
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            status = "设备没有识别服务"
            failureCount++
            onEvent(
                CompanionSpeechEvent.Failure(
                    code = "unavailable",
                    message = "设备没有可用的 android.speech.RecognitionService",
                ),
            )
            return
        }
        val created = recognizer ?: createRecognizer() ?: return
        recognizer = created
        created.setRecognitionListener(listener)
        running = true
        status = "在听"
        onEvent(CompanionSpeechEvent.Ready(recognitionServiceName()))
        listenOnMain()
    }

    /** 建识别器；失败时上报并返回 `null`（不抛给调用方）。 */
    private fun createRecognizer(): SpeechRecognizer? =
        try {
            SpeechRecognizer.createSpeechRecognizer(context)
        } catch (throwable: Throwable) {
            status = "建识别器失败"
            failureCount++
            onEvent(
                CompanionSpeechEvent.Failure(
                    code = "create_failed",
                    message = "SpeechRecognizer.createSpeechRecognizer 失败：$throwable",
                ),
            )
            null
        }

    /** 开一次麦（每次 `onResults` / 可恢复错误之后都要再调一次）。 */
    private fun listenOnMain() {
        if (!running) return
        val current = recognizer ?: return
        val intent =
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                // 自由说（不是命令词表）：词表由 `CompanionCommand` 自己判，识别器只负责转文字。
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                // 中文优先：命名/指令都是中文；识别失败时再由平台决定是否回退。
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, CHINESE_LANGUAGE)
                // 局部结果只打日志（见 `CompanionSpeechEvent.Partial`），不能喂给解析器。
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, MAX_RESULTS)
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
            }
        try {
            current.startListening(intent)
            status = "在听"
        } catch (throwable: Throwable) {
            failureCount++
            status = "开麦失败"
            Log.w(TAG_SPEECH, "BIRD-STT: startListening 失败：$throwable")
            scheduleRestart()
        }
    }

    /** [stop] 的主线程体：取消待执行的重启、停麦、销毁识别器。 */
    private fun stopOnMain() {
        running = false
        handler.removeCallbacksAndMessages(null)
        recognizer?.let { current ->
            runCatching { current.stopListening() }
            runCatching { current.cancel() }
            runCatching { current.destroy() }
        }
        recognizer = null
        if (status != "缺录音权限" && status != "设备没有识别服务") status = "已关"
        Log.i(TAG_SPEECH, "BIRD-STT: 已停麦（${statusLine()}）")
    }

    /** 排队一次重开；[stop] 之后不会执行。 */
    private fun scheduleRestart() {
        if (!running) return
        val gapMs = (CompanionSpeechPolicy.RESTART_GAP_SECONDS * 1000f).toLong()
        handler.postDelayed({ listenOnMain() }, gapMs)
    }

    /** 识别器回调（主线程）。 */
    private val listener =
        object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                status = "在听"
            }

            override fun onBeginningOfSpeech() {
                status = "听到人声"
            }

            override fun onRmsChanged(rmsdB: Float) = Unit

            override fun onBufferReceived(buffer: ByteArray?) = Unit

            override fun onEndOfSpeech() {
                status = "识别中"
            }

            override fun onError(error: Int) {
                handleError(error)
            }

            override fun onResults(results: Bundle?) {
                handleResults(results)
            }

            override fun onPartialResults(partialResults: Bundle?) {
                handlePartial(partialResults)
            }

            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        }

    /** 最终结果：去重 → 上报 → 再开麦。 */
    private fun handleResults(results: Bundle?) {
        val text = firstCandidate(results).orEmpty()
        if (!CompanionSpeechPolicy.isUsefulTranscript(text)) {
            // 空结果不报给上层（不是"玩家说了没听懂"，是这一轮确实没人说话）。
            status = "空结果"
            scheduleRestart()
            return
        }
        // 有结果就说明链路是通的，把"连续失败"的清零。
        consecutiveFailures = 0
        val nowSeconds = SystemClock.elapsedRealtime() / 1000f
        val duplicate =
            CompanionSpeechPolicy.isDuplicateFinal(
                previousText = lastFinalText,
                previousAgeSeconds = nowSeconds - lastFinalAtSeconds,
                currentText = text,
            )
        lastFinalText = text
        lastFinalAtSeconds = nowSeconds
        if (duplicate) {
            Log.i(TAG_SPEECH, "BIRD-STT: 丢弃重复的最终文本「$text」")
            scheduleRestart()
            return
        }
        finalCount++
        status = "在听"
        onEvent(CompanionSpeechEvent.Final(text))
        scheduleRestart()
    }

    /** 局部结果：同一句会重复上报，只在变化时记一行。 */
    private fun handlePartial(partialResults: Bundle?) {
        val text = firstCandidate(partialResults).orEmpty()
        if (!CompanionSpeechPolicy.isUsefulTranscript(text)) return
        if (text == lastPartialText) return
        consecutiveFailures = 0
        lastPartialText = text
        partialCount++
        onEvent(CompanionSpeechEvent.Partial(text))
    }

    /** 错误：可恢复的重开，不可恢复的停下并说明。 */
    private fun handleError(error: Int) {
        failureCount++
        val code = errorCodeName(error)
        val message = errorMessage(error)
        status = "错误 $code"
        Log.w(TAG_SPEECH, "BIRD-STT: 识别错误 $error（$code）$message")
        onEvent(CompanionSpeechEvent.Failure(code, message))
        if (!isTransientError(error)) {
            running = false
            status = "已停（$code）"
            return
        }
        consecutiveFailures++
        if (consecutiveFailures > MAX_CONSECUTIVE_FAILURES) {
            running = false
            status = "连续失败已停（$code）"
            Log.w(
                TAG_SPEECH,
                "BIRD-STT: 连续 $consecutiveFailures 次失败（最后一次 $code），停止重开；用 bird mic on 再试",
            )
            return
        }
        scheduleRestart()
    }

    /** 从识别结果里取第一条候选（多候选时第一条是平台最自信的那条）。 */
    private fun firstCandidate(bundle: Bundle?): String? =
        bundle
            ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
            ?.firstOrNull()
            ?.trim()

    /** 当前系统识别服务的组件名（读 `voice_recognition_service`；读不到时写"默认"）。 */
    private fun recognitionServiceName(): String =
        try {
            Settings.Secure.getString(context.contentResolver, "voice_recognition_service")
                ?: "默认"
        } catch (throwable: Throwable) {
            Log.w(TAG_SPEECH, "BIRD-STT: 读 voice_recognition_service 失败：$throwable")
            "默认"
        }

    /** 保证在主线程执行。 */
    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else handler.post(block)
    }

    companion object {

        /** 识别语言：中文（`RecognizerIntent.EXTRA_LANGUAGE` 的 BCP-47 值）。 */
        const val CHINESE_LANGUAGE: String = "zh-CN"

        /** 多候选条数：取第一条即最自信；给 3 是平台常见默认值。 */
        const val MAX_RESULTS: Int = 3

        /**
         * 连续失败多少次就停麦。
         *
         * 取 8：按 0.3 s 一次重开算，约 2.4 s 的连续失败就停 —— 正常"没听清"不会连续 8 次；
         * 连续 8 次说明链路真的坏了，继续重开只会刷日志。
         */
        const val MAX_CONSECUTIVE_FAILURES: Int = 8

        /**
         * 这个错误码值不值得自动重开。
         *
         * 可恢复 = "这一轮没听清 / 服务暂时忙 / 网络抖了一下"，人还在场，重开就能继续；
         * 不可恢复 = 权限 / 语言不支持，重开只会每 0.3 s 刷一条相同的错误。
         */
        fun isTransientError(error: Int): Boolean =
            when (error) {
                SpeechRecognizer.ERROR_NO_MATCH,
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT,
                SpeechRecognizer.ERROR_CLIENT,
                SpeechRecognizer.ERROR_AUDIO,
                SpeechRecognizer.ERROR_SERVER,
                SpeechRecognizer.ERROR_SERVER_DISCONNECTED,
                SpeechRecognizer.ERROR_NETWORK,
                SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
                SpeechRecognizer.ERROR_TOO_MANY_REQUESTS,
                -> true
                else -> false
            }

        /** 错误码的稳定短键（日志判据；改名等于让历史日志失效）。 */
        fun errorCodeName(error: Int): String =
            when (error) {
                SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "network_timeout"
                SpeechRecognizer.ERROR_NETWORK -> "network"
                SpeechRecognizer.ERROR_AUDIO -> "audio"
                SpeechRecognizer.ERROR_SERVER -> "server"
                SpeechRecognizer.ERROR_CLIENT -> "client"
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "speech_timeout"
                SpeechRecognizer.ERROR_NO_MATCH -> "no_match"
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "recognizer_busy"
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "insufficient_permissions"
                SpeechRecognizer.ERROR_TOO_MANY_REQUESTS -> "too_many_requests"
                SpeechRecognizer.ERROR_SERVER_DISCONNECTED -> "server_disconnected"
                SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED -> "language_not_supported"
                SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> "language_unavailable"
                else -> String.format(Locale.US, "error%d", error)
            }

        /** 错误码的人话说明（日志与调试回执用）。 */
        fun errorMessage(error: Int): String =
            when (error) {
                SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "网络超时"
                SpeechRecognizer.ERROR_NETWORK -> "网络错误"
                SpeechRecognizer.ERROR_AUDIO -> "录音错误"
                SpeechRecognizer.ERROR_SERVER -> "识别服务出错"
                SpeechRecognizer.ERROR_CLIENT -> "客户端调用错误"
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "一段时间没听到人声"
                SpeechRecognizer.ERROR_NO_MATCH -> "没听清（没有匹配的候选）"
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "识别器忙"
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "没有录音权限"
                SpeechRecognizer.ERROR_TOO_MANY_REQUESTS -> "请求过频"
                SpeechRecognizer.ERROR_SERVER_DISCONNECTED -> "识别服务断开"
                SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED -> "不支持中文识别"
                SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> "中文语言包不可用"
                else -> "未知错误 $error"
            }
    }
}
