package com.spacetraveler.companion.adapter

import android.content.Context
import android.util.Log
import com.spacetraveler.companion.CompanionSpeechEvent
import com.spacetraveler.companion.CompanionSpeechInput

/** 日志标签：与项目其它模块同一串（`adb logcat -s SpaceTraveler` 一次筛出）。 */
private const val TAG_SPEECH = "SpaceTraveler"

/**
 * 可切换的 STT 通道（**选择只发生在这里**）。
 *
 * ## 两条通道与为什么要有切换
 *
 * | 键 | 实现 | 状态 |
 * | --- | --- | --- |
 * | [SpeechEngine.PPS] | [PpsSpeechInput] | **默认**。PICO 平台服务，引擎在系统 Matrix 里 |
 * | [SpeechEngine.SYSTEM] | [SystemSpeechInput] | 备选。`android.speech.SpeechRecognizer` |
 *
 * 默认选 PPS 的依据是 2026-12-14 真机实测：系统通道在这台设备上**必然失败**
 * （Qualcomm 的 `ASRModuleForDSP` 要 DSP 模型文件，标准 intent 拿不到 →
 * `ServiceSpecificException: INVALID` → `ERROR_SERVER` 循环 → 停麦）。取证细节见
 * [SystemSpeechInput] 的类注释。
 *
 * 保留切换的理由不是"以后可能用得上"：换一台系统自带合格识别服务的设备、
 * 或者 PPS 的 APP ID / 联网配置出问题时，需要一个能立刻换过去验证的入口
 * （`bird mic engine system`），否则现场只能改代码重新装包。
 *
 * ## 单一所有者
 *
 * 同一时刻只有一条通道在工作：切换时**先把旧的 stop 掉**再建新的，
 * 两条通道都要 `RECORD_AUDIO`，同时开会互相抢麦克风（`modular-decoupling.mdc` 的单一所有者）。
 *
 * @param context 应用上下文（两条通道都只拿它读权限 / 清单，不持有 Activity）
 * @param onEvent 事件出口（主线程；两条通道都保证在主线程发）
 */
class SpeechEngineSwitch(
    private val context: Context,
    private val onEvent: (CompanionSpeechEvent) -> Unit,
) : CompanionSpeechInput {

    /** 当前通道名（状态读数用）。 */
    // PICO x86 模拟器在获准录音后启动 PPS 原生采集会触发 Scudo 崩溃。真机沿用 PPS。
    private var engine: SpeechEngine =
        if (com.spacetraveler.platform.EmulatorRuntime.isEmulator()) SpeechEngine.SYSTEM else DEFAULT_ENGINE

    /** 当前实现（构造时就建好默认那条：召唤后第一次 `start` 不该等装配）。 */
    private var active: CompanionSpeechInput = build(engine)

    override fun start() {
        active.start()
    }

    override fun stop() {
        active.stop()
    }

    override fun statusLine(): String = active.statusLine()

    /**
     * 切通道（`bird mic engine pps|system`）。
     *
     * 旧通道先 [CompanionSpeechInput.stop]（它会卸掉引擎、释放麦克风），
     * 再建新通道并**立刻 start**（玩家切通道的目的就是要马上试）。
     *
     * @param key 通道键（[SpeechEngine.key]）
     * @return 一行读数（成功切换 / 不认识的键）
     */
    fun select(key: String): String {
        val target = SpeechEngine.byKey(key) ?: return "不认识的 STT 通道「$key」（可用 pps / system）"
        if (target == engine) {
            // 同一个通道也照样"重开一次"：现场最常见的用法就是"它好像卡住了，重来一遍"
            active.stop()
            active.start()
            return "STT 通道仍是 ${target.key}（已重开：${active.statusLine()}）"
        }
        active.stop()
        engine = target
        active = build(target)
        Log.i(TAG_SPEECH, "BIRD-STT: 通道切到 ${target.key}")
        active.start()
        return "STT 通道已切到 ${target.key}（${active.statusLine()}）"
    }

    /** 按通道建实现（唯一一处 `when`，别处不许散落 `if (engine == …)`）。 */
    private fun build(target: SpeechEngine): CompanionSpeechInput =
        when (target) {
            SpeechEngine.PPS -> PpsSpeechInput(context, onEvent)
            SpeechEngine.SYSTEM -> SystemSpeechInput(context, onEvent)
        }

    companion object {

        /**
         * 默认通道。
         *
         * 只在一处改：真机上 PPS 因为 APP ID / Matrix 配置失败时，把这里换成
         * [SpeechEngine.SYSTEM] 是一条代码级后备 —— 但**先试** PPS，它是这台系统上唯一
         * 实测能出结果的通道。
         */
        val DEFAULT_ENGINE: SpeechEngine = SpeechEngine.PPS
    }
}

/**
 * STT 通道的键（`bird mic engine <key>`）。
 *
 * @param key 调试指令里用的短键（小写，写进日志当判据）
 */
enum class SpeechEngine(val key: String) {

    /** PICO 平台服务语音识别（引擎在系统 Matrix 应用里）。 */
    PPS("pps"),

    /** 系统 `android.speech.SpeechRecognizer`。 */
    SYSTEM("system"),
    ;

    companion object {

        /** 按键找通道；不认识时返回 `null`（调用方负责报错，不静默改默认值）。 */
        fun byKey(key: String): SpeechEngine? =
            entries.firstOrNull { it.key.equals(key.trim(), ignoreCase = true) }
    }
}
