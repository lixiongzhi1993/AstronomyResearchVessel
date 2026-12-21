package com.spacetraveler.sound

/**
 * **飞行音效清单**（需求 2026-12-09 第 1–6、8 条）。
 *
 * ## 为什么是「清单」而不是「资源 id」
 *
 * 这一层是**领域**：它只回答"什么时候该响哪一种声音"，不回答"声音存在哪个文件里"。
 * 资源名（`res/raw/...`）由适配层 `sound/adapter/CuePlayer` 按 [key] 查表 ——
 * 领域层因此不 import 平台 SDK，JVM 单测可以只断言"这一帧该播什么"。
 *
 * ## `key` 是稳定标识，不许改名
 *
 * 它会写进日志（`SOUND: play cue=takeoffLoop`），改名等于让历史日志与脚本判据失效。
 *
 * ## `loop` 的判定依据
 *
 * 只有起飞前半段是**循环素材**：需求原文"前 3 秒循环播放……起飞完成前播放此音频"，
 * 它要覆盖整段起飞流程（实测约 20 s），所以播放器必须按 `loop = true` 起播，
 * 由 [SoundDirector] 在起飞结束时显式停掉。其余都是一次性音效，播完即止。
 *
 * @property key 日志与资源表用的稳定英文键
 * @property loop 是否循环播放（只有起飞前半段为真）
 */
enum class SoundCue(
    val key: String,
    val loop: Boolean,
) {

    /**
     * 起飞前半段（`起飞前半段循环.mp3` 的源 1.0–3.0 s，共 2.0 s）：**循环**，覆盖整段起飞流程。
     *
     * 需求第 1 条前半句给的是"前 3 秒循环"；开发人员 2026-12-09 又指出该循环
     * **前 1 秒的起始音效导致回绕不连贯**，所以入库时剪掉了这 1 s（源 `0–0.5 s` 是淡入起音，
     * 回绕点落在"静音→起音"上会像发动机重启）。裁剪口径见 `docs/design/flight-audio.md` §2.1。
     */
    TAKEOFF_LOOP(key = "takeoffLoop", loop = true),

    /**
     * 起飞完成（`起飞结束.mp3` 整段 4.49 s）：起飞流程走到飞行地板的那一帧播一次。
     *
     * 需求第 1 条后半句"起飞完成前播放此音频表示起飞完成"。
     */
    TAKEOFF_END(key = "takeoffEnd", loop = false),

    /**
     * 天体降落（`降落.mp3` 整段 6.02 s）：**停靠到位**那一帧播一次。
     *
     * 需求第 2 条。放在"停靠到位"而不是"开始接近"：接近段实测要几十秒到几分钟，
     * 6 s 的音效在开头响完之后整段都是静音，与"降落"这个动作对不上。
     */
    LANDING(key = "landing", loop = false),

    /**
     * 飞船从 0 速启动（`飞船启动.mp3` 裁剪到前 4.0 s）：飞行态下前进速度由 0 起速那一帧。
     *
     * 需求第 3 条，明确"不含起飞 / 降落"—— 起飞与降落由 [TAKEOFF_LOOP] / [LANDING]
     * 覆盖，所以本音效只在 `SurfacePhase.IDLE`（无地表流程）时触发。
     */
    SHIP_START(key = "shipStart", loop = false),

    /**
     * 加速到行星系超巡（`巡航.mp3` 整段 4.49 s）：档位由亚光速升到 `SUPERCRUISE` 时播一次。
     *
     * 需求第 4 条。口径由开发人员 2026-12-09 选定：「每次从亚光速升到行星系超巡档时
     * 起播一次」，**不是**跃迁充能倒计时那 3 秒。
     */
    CRUISE(key = "cruise", loop = false),

    /**
     * 跃迁升档（`跃迁升挡.mp3` 裁剪到前 5.0 s）：档位升进任何一个跃迁档时播一次。
     *
     * 需求第 5 条。入档发生在 3 s 充能完成之后（`WarpEvent.CHARGE_COMPLETE` 那一帧
     * 才真正 `setTier`），所以音频与"真的开始跃迁"同帧，不会提前 3 s 响。
     */
    WARP_UPSHIFT(key = "warpUpshift", loop = false),

    /**
     * 速度降档（`降档.mp3` 裁剪到前 6.0 s）：档位向低速档回落时播一次。
     *
     * 需求第 6 条。**抵达目的地那一帧不播**：那一下由 [WARP_ARRIVAL] 独占
     * （降档与到站是同一帧的两个结果，两条一起响只会糊成一次噪音）。
     */
    DOWNSHIFT(key = "downshift", loop = false),

    /**
     * 跃迁抵达急停（`跃迁抵达.mp3` 裁剪到前 8.0 s）：进入新的行星系那一帧播一次。
     *
     * 需求第 8 条"目标贴脸之前飞船急停"。判据是**所在行星系 id 变化**：
     * 到站的同一帧 `FlightSession` 会把档位落回超巡、把 `location` 写成落点系，
     * 组合根再据此放背景音乐（`BodyMusic`），两者同源。
     */
    WARP_ARRIVAL(key = "warpArrival", loop = false),
    ;

    companion object {
        /** 按 [key] 反查；未知键返回 `null`（日志解析与测试用，不抛异常）。 */
        fun byKey(key: String): SoundCue? = entries.firstOrNull { it.key == key }
    }
}
