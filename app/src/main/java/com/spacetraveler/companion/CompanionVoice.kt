package com.spacetraveler.companion

/**
 * **蜂鸟能发出的声音清单**（领域层，零 SDK）。
 *
 * ## 为什么是「清单」而不是「资源 id」
 *
 * 与 `sound/SoundCue` 同一口径：领域层只说"什么时候该响哪一种"，不回答"声音存在哪个文件里"。
 * 资源映射在 `companion/adapter/CompanionAudio`，所以 JVM 单测可以只断言
 * "这一刻该叫哪一种 / 该不该发声"。
 *
 * ## 两类声音，两个挂点（需求 2026-12-11 第 d 条）
 *
 * | 声音 | 挂点 | 音量口径 |
 * | --- | --- | --- |
 * | [WING_HUM] 振翅嗡嗡 | 鸟**背部** | 小（[CompanionVoice.WING_HUM_VOLUME]），只在飞的时候响；**离耳 1 m 外听不见**（[wingHumGain]） |
 * | `CHIRP_*` 鸟鸣 | 鸟**头部** | 覆盖整个房间（[CompanionVoice.CHIRP_RADIUS_LEVEL] = 1） |
 *
 * `key` 会写进日志（`BIRD-SOUND: 起播 birdChirpHungry`），**改名等于让历史日志判据失效**。
 *
 * @property key 日志与资源表用的稳定英文键
 * @property loop 是否循环（只有振翅声）
 */
enum class CompanionSound(
    val key: String,
    val loop: Boolean,
) {

    /**
     * 振翅嗡嗡声（**循环**）：蜂鸟悬停 / 飞行时一直在响，栖停与收起时停。
     *
     * 音源在鸟背（需求原文"音量范围调小放置在蜂鸟背部"），所以它跟鸟一起动；
     * 音量刻意压低 —— 它是背景，不该盖住人声与音效。
     */
    WING_HUM(key = "birdWingHum", loop = true),

    /**
     * 招呼声（一短一长两声「啾」）：召唤成功 / 「过来」起飞那一帧。
     *
     * 需求 §c「过来」原文："飞轮蜂鸟起飞，慢速到高速飞行到玩家眼前悬停，**发出"啾啾"鸟叫声**"。
     */
    CHIRP_GREETING(key = "birdChirpGreeting", loop = false),

    /**
     * 吃饱 / 采蜜完成的轻快三连音。
     */
    CHIRP_HAPPY(key = "birdChirpHappy", loop = false),

    /**
     * 无聊的低声单音：吃饱、没事可做时的随机小叫（氛围用）。
     */
    CHIRP_BORED(key = "birdChirpBored", loop = false),

    /**
     * 饿了的哀求声（两声下行）：饥饿分档进入「饿了 / 饿坏了」后的定时提醒。
     */
    CHIRP_HUNGRY(key = "birdChirpHungry", loop = false),

    /**
     * 焦急的快速尖鸣。
     *
     * 历史用途是"花没放平所以吃不到"（需求 §c 原文）；那条门控已于 2026-12-11 14:0x
     * 取消，所以当前**没有事件触发它**。素材与枚举都保留：它是"着急"这一类情绪的
     * 唯一音色，将来（飞不到花 / 被反复打断）要继续用，删掉就得重新配音。
     */
    CHIRP_ANXIOUS(key = "birdChirpAnxious", loop = false),
    ;

    companion object {
        /** 按 [key] 反查；未知键返回 `null`（日志解析与测试用，不抛异常）。 */
        fun byKey(key: String): CompanionSound? = entries.firstOrNull { it.key == key }
    }
}

/**
 * **什么时候该响哪一种声音**（纯函数，JVM 可测）。
 *
 * ## 与「安静」指令的关系
 *
 * 需求 §c「安静 / 别吵 / 小声点」：**60 分钟内不发出鸟鸣声**。所以 [ambientChirp] 与
 * 所有事件型鸟鸣都必须先过 [isQuiet]。但**振翅声不在静音范围内**：
 * 它是机械体的运转声，不是"鸟在叫"，把它一起静音会让蜂鸟像"关掉了"而看不出仍在飞。
 * 这一条是取舍，写在这里是为了下次不要凭直觉改成"全静音"。
 *
 * ## 间隔（为什么不是每帧都可能叫）
 *
 * 叫声是**事件 + 定时**两条来源，定时的部分必须限频，否则 60 FPS 下会变成持续噪音：
 * - 饿了 / 饿坏了：[HUNGRY_CHIRP_GAP_SECONDS]（20 s，催饭节奏）
 * - 正常：[BORED_CHIRP_GAP_SECONDS]（45 s）
 * - 吃饱：[HAPPY_CHIRP_GAP_SECONDS]（60 s，偶尔叫一声就够）
 *
 * 这些是**观感初值**，不是实测结论；真机上觉得吵就只改这三个常量。
 */
object CompanionVoice {

    /**
     * 振翅声的总线音量（0..1）：**1 m 内**、贴到鸟身边时的电平。
     *
     * 2026-12-11 负责人："鸟飞行的嗡鸣声音量太大" ⇒ 0.35 → 0.16（再乘距离增益）。
     * 素材本身也从"合成马达声"换成了真实录音（`tools/asset/build_wing_hum.py`），
     * 这一条与素材无关，只管电平。
     */
    const val WING_HUM_VOLUME: Float = 0.16f

    /**
     * 满音量半径（米）：这一距离以内不再随距离衰减。
     *
     * 取 0.45：鸟默认悬停在眼前 `0.55 m`（`CompanionSpec.HOVER_FORWARD_M`），
     * 稍微靠近一点就满音量，符合"靠近才听得清"的手感。
     */
    const val WING_HUM_FULL_M: Float = 0.45f

    /**
     * 静音半径（米）：**达到它就完全听不见**。
     *
     * 需求原文（2026-12-11）："声音范围应该需要靠近鸟 1 米内才能开始听到"。
     * 1.0 是负责人给的硬数字，不要凭手感改大。
     */
    const val WING_HUM_SILENT_M: Float = 1.0f

    /**
     * 振翅声的可闻半径档位（0..1，传给平台的 `soundRadiusLevel`）。
     *
     * **它不管距离衰减**：平台的 `soundRadiusLevel` 语义无文档（`docs/knowledge-base`
     * 未核实），距离衰减一律由 [wingHumGain] 自己算，所以这里的值只影响平台把声源
     * 画成多大一个"点"。取 0.2（小音源）。
     */
    const val WING_HUM_RADIUS_LEVEL: Float = 0.2f

    /** 鸟鸣音量：素材原电平（远近感交给距离衰减，不靠调音量造方位感）。 */
    const val CHIRP_VOLUME: Float = 1f

    /** 鸟鸣可闻半径档位：`1` = 覆盖整个房间（需求"鸟鸣声范围覆盖房间"）。 */
    const val CHIRP_RADIUS_LEVEL: Float = 1f

    /** 吃饱时的随机小叫间隔（秒）。 */
    const val HAPPY_CHIRP_GAP_SECONDS: Float = 60f

    /** 正常（不饱不饿）时的随机小叫间隔（秒）。 */
    const val BORED_CHIRP_GAP_SECONDS: Float = 45f

    /** 饿了 / 饿坏了催饭的间隔（秒）。 */
    const val HUNGRY_CHIRP_GAP_SECONDS: Float = 20f

    /**
     * 这一帧该不该有振翅声。
     *
     * 只有一条判据：鸟在不在飞。**「安静」不在判据里** —— 静音期收的是鸟鸣，
     * 振翅声是机械运转声，收掉会让"它还在飞"这件事看不出（见类注释）。
     *
     * 注意：**听不听得见是另一回事**，由 [wingHumGain] 按"耳到鸟背的距离"给。
     *
     * @param moving 鸟是否在飞（悬停也算；栖停 / 收起不算）
     * @return `true` = 振翅声应该响
     */
    fun wingHumAudible(moving: Boolean): Boolean = moving

    /**
     * 振翅声的距离增益（0..1）：**1 m 外一律 0**，0.45 m 内满量程。
     *
     * 曲线用 smoothstep：两端斜率为 0，鸟飞进 / 飞出 1 m 时不会出现音量"啪"地跳一下。
     * 平台侧的 `DistanceAttenuationMode` 固定为 `FIXED`（不做它自己的衰减），
     * 距离感**只由这一条纯函数给**，这样"1 m 外听不见"是可断言的行为，不是调参调出来的。
     *
     * @param distanceM 玩家耳朵到鸟背的距离（米，内容空间）
     * @return `1` = 满音量；`0` = 完全听不见；中间是过渡带
     */
    fun wingHumGain(distanceM: Float): Float {
        if (!distanceM.isFinite()) return 0f
        if (distanceM <= WING_HUM_FULL_M) return 1f
        if (distanceM >= WING_HUM_SILENT_M) return 0f
        val x = (WING_HUM_SILENT_M - distanceM) / (WING_HUM_SILENT_M - WING_HUM_FULL_M)
        return x * x * (3f - 2f * x)
    }

    /**
     * 这一帧该写给播放器的音量（0..1）= [WING_HUM_VOLUME] × [wingHumGain]。
     *
     * @param distanceM 玩家耳朵到鸟背的距离（米，内容空间）
     * @return 播放器音量；`0` 表示静音（但仍可以保持播放器在跑，见 `CompanionAudio.advance`）
     */
    fun wingHumVolume(distanceM: Float): Float = WING_HUM_VOLUME * wingHumGain(distanceM)

    /**
     * 定时 / 随机鸟鸣：按饥饿分档决定叫法，并按间隔限频。
     *
     * @param tier 当前饥饿分档（`CompanionHunger.tier`）
     * @param secondsSinceLastChirp 距上一次鸟鸣的秒数（第一次调用传一个大于间隔的值即可立刻叫）
     * @param quiet 是否处于「安静」静音期（为真时一律不叫）
     * @return 该播的鸟鸣；`null` = 这一帧不叫
     */
    fun ambientChirp(
        tier: CompanionHunger.Tier,
        secondsSinceLastChirp: Float,
        quiet: Boolean,
    ): CompanionSound? {
        if (quiet) return null
        val (sound, gap) =
            when (tier) {
                CompanionHunger.Tier.STARVING,
                CompanionHunger.Tier.HUNGRY,
                -> CompanionSound.CHIRP_HUNGRY to HUNGRY_CHIRP_GAP_SECONDS
                CompanionHunger.Tier.OK -> CompanionSound.CHIRP_BORED to BORED_CHIRP_GAP_SECONDS
                CompanionHunger.Tier.FULL -> CompanionSound.CHIRP_HAPPY to HAPPY_CHIRP_GAP_SECONDS
            }
        return if (secondsSinceLastChirp >= gap) sound else null
    }
}
