package com.spacetraveler.flight

import kotlin.math.PI
import kotlin.math.sin

/**
 * 座舱抖动（换挡 / 启停 / 降落）的**分级参数与波形**，纯 Kotlin。
 *
 * ## 为什么用"相对运动"抖动
 *
 * 本项目是「房间不动、宇宙动」（`navigation.md` §0.1）：玩家的身体与房间是真实的，
 * 不能真的去晃。所以抖动做在**窗外的宇宙**上 —— 整片天球（和星尘层）按一个小角度
 * 来回摆，玩家看到的等效是"船在震，窗外的星空跟着抖"。
 * 这在视觉上与晃房间几乎等价，而且不会晕动、不会穿墙。
 *
 * ## 幅频分级：ABCDEF
 *
 * **字母越靠后 = 幅度越大 / 频率越高**。两套分级互相独立，所以一个抖动配置是
 * 一对字母：`CA` = C 档幅度 + A 档频率（大幅、低频、缓慢）。
 *
 * | 字母 | 幅度（度，天球最大偏摆） | 频率（Hz） | 观感 |
 * | --- | --- | --- | --- |
 * | A | 0.12 | 1.5 | 几乎察觉不到，慢摇 |
 * | B | 0.30 | 2.3 | 轻微抖动 |
 * | C | 0.75 | 3.6 | 明显晃动（大型机械启停） |
 * | D | 1.90 | 5.6 | 剧烈 |
 * | E | 4.70 | 8.6 | 猛烈（预留：撞击 / 受损） |
 * | F | 11.70 | 13.4 | 极端（预留：坠毁） |
 *
 * 幅度按约 2.5 倍一档、频率按约 1.55 倍一档递增：
 * - 幅度跨度小（0.12°–11.7°）是因为**窗面只有几十度视场**，1° 已经能占满 1.5% 屏幕；
 * - 频率按对数递增，听感 / 观感上"高一档"才是均匀的。
 *
 * ## 已确定的配方
 *
 * | 场景 | 幅频 | 时长 | 包络 | 依据 |
 * | --- | --- | --- | --- | --- |
 * | 0 ↔ 低速（引擎启停） | `CA` | 2.0 s | 慢起 0.5 s / 慢收 0.8 s | 大型机器启动：幅度大、频率低、缓慢 |
 * | 其它升 / 降档 | `BD` | 1.0 s | 快起 0.06 s / 快收 0.45 s | 高速切换：剧烈短促、频率高幅度小 |
 * | 0 ↔ 低速（引擎启停） | `CA` | 2.0 s | 慢起 0.5 s / 慢收 0.8 s | 大型机器启动：幅度大、频率低、缓慢；与 `shipStart` 音效同窗口（用户 2026-12-10） |
 * | 其它升 / 降档 | `BD` | 1.0 s | 快起 0.06 s / 快收 0.45 s | 高速切换：剧烈短促、频率高幅度小 |
 * | 起飞前半段（保持型） | `AA` | 整段循环（保持到松开） | 慢起 0.4 s / 松开后 0.6 s 收 | 与 `takeoffLoop` 音效同窗口（用户 2026-12-10） |
 * | 起飞完成 | `CB` | 1.70 s | 快起 0.2 s / 收 0.6 s | 第二段音频起点到最大幅度实测 1.70 s（ffmpeg 包络，100 ms 窗） |
 * | 天体降落 | `AA` | 6.02 s | 慢起 0.35 s / 慢收 1.2 s | 与 `landing` 音效（素材 6.024 s）同窗口（用户 2026-12-10） |
 * | 抵达贴脸表演结束 | `BC` | 3.0 s | 慢起 0.25 s / 慢收 0.9 s | 抵达音效 8.0 s − 贴脸扑面 5.0 s（用户 2026-12-10） |
 * | 抵达行星系刹车（**未接线**） | `CB` | 4.0 s | 慢起 0.25 s / 慢收 1.2 s | 白光之后"大船刹车 + 向前滑行"（2026-11-16 旧口径，保留配方） |
 *
 * ## 波形为什么不是单频正弦
 *
 * 单频正弦看起来像"有人在匀速摇镜头"，不像机器震。每个轴叠两个频率（基频 + 1.7 倍附近）
 * 并给固定相位，峰值仍然归一在 1.0 以内，观感是"不规则的震颤"。
 * 固定相位 = 确定性：同样的时间点永远得到同样的偏移，单测可以逐帧断言。
 */
object ShakeModel {

    /**
     * 幅度分级表（度）：天球最大偏摆角。
     *
     * 索引 = [ShakeStep.ordinal]。**改这里等于改全部抖动的手感**，
     * 单测 `ShakeModelTest` 里钉了"越靠后越大"这条单调性。
     */
    private val AMPLITUDE_DEGREES =
        floatArrayOf(
            0.12f, // A
            0.30f, // B
            0.75f, // C
            1.90f, // D
            4.70f, // E
            11.70f, // F
        )

    /** 频率分级表（Hz）：主振荡频率。 */
    private val FREQUENCY_HZ =
        floatArrayOf(
            1.5f, // A
            2.3f, // B
            3.6f, // C
            5.6f, // D
            8.6f, // E
            13.4f, // F
        )

    /** 抖动分级字母。名字就是字母本身，日志里直接对得上需求里的 `CA` / `BD`。 */
    enum class Step {
        A,
        B,
        C,
        D,
        E,
        F,
    }

    /**
     * 一个抖动配置：幅度档 + 频率档 + 时长与包络。
     *
     * @param amplitudeStep 幅度档（决定天球偏摆的最大角度）
     * @param frequencyStep 频率档（决定主振荡频率）
     * @param durationSeconds 总时长（秒）；到点后偏移精确归零
     * @param attackSeconds 起振时间（秒）：从 0 平滑升到满幅，避免"啪"一下开始
     * @param releaseSeconds 收振时间（秒）：结束前这段时间平滑降到 0
     */
    data class Profile(
        val amplitudeStep: Step,
        val frequencyStep: Step,
        val durationSeconds: Float,
        val attackSeconds: Float,
        val releaseSeconds: Float,
    ) {
        init {
            require(durationSeconds > 0f) { "抖动时长必须为正，收到 $durationSeconds" }
            require(attackSeconds >= 0f && releaseSeconds >= 0f) { "起振 / 收振不能为负" }
            require(attackSeconds + releaseSeconds <= durationSeconds) {
                "起振 + 收振不能超过总时长（$attackSeconds + $releaseSeconds > $durationSeconds）"
            }
        }

        /** 峰值幅度（度）。 */
        val peakAmplitudeDegrees: Float get() = AMPLITUDE_DEGREES[amplitudeStep.ordinal]

        /** 主频率（Hz）。 */
        val frequencyHz: Float get() = FREQUENCY_HZ[frequencyStep.ordinal]

        /** 日志用短名，例如 `CA`。 */
        val code: String get() = "${amplitudeStep.name}${frequencyStep.name}"
    }

    /**
     * **可保持抖动**：起振后一直以满幅振荡，直到调用方 [CockpitShake.release] 再按收振段衰减。
     *
     * 与 [Profile] 的区别只有"结束时刻由谁决定"：
     *
     * - [Profile] 自带 [Profile.durationSeconds]，到点自动停（换挡 / 降落 / 抵达这类**有固定时长**的动作）；
     * - [Sustain] 没有总时长，由外部事件结束（起飞循环音效的 `Stop` 那一帧）。
     *
     * 为什么需要它：需求要求"震动窗口 = 音频窗口"，而循环音效的窗口是**相位边沿**给出的
     * （实测约 20 s，随帧长略有浮动）。写死一个 20 s 的 [Profile] 会在帧长抖动时
     * 比音频早停或晚停，那正是这一轮要修掉的形态。
     *
     * @param amplitudeStep 幅度档（决定天球偏摆的最大角度）
     * @param frequencyStep 频率档（决定主振荡频率）
     * @param attackSeconds 起振时间（秒）：从 0 平滑升到满幅
     * @param releaseSeconds 收振时间（秒）：[CockpitShake.release] 之后平滑降到 0 的时长
     */
    data class Sustain(
        val amplitudeStep: Step,
        val frequencyStep: Step,
        val attackSeconds: Float,
        val releaseSeconds: Float,
    ) {
        init {
            require(attackSeconds >= 0f && releaseSeconds >= 0f) { "起振 / 收振不能为负" }
        }

        /** 峰值幅度（度）。 */
        val peakAmplitudeDegrees: Float get() = AMPLITUDE_DEGREES[amplitudeStep.ordinal]

        /** 主频率（Hz）。 */
        val frequencyHz: Float get() = FREQUENCY_HZ[frequencyStep.ordinal]

        /** 日志用短名，例如 `AA`。 */
        val code: String get() = "${amplitudeStep.name}${frequencyStep.name}"
    }

    /** 已确定的三个配方（见类注释的表）。 */
    object Presets {

        /**
         * 0 速度 ↔ 低速：**引擎启动 / 停止**。
         *
         * 大幅（C = 0.75°）+ 低频（A = 1.5 Hz）+ 2 s：表述"大型机械缓慢起转"。
         * 2 s 内大约 3 个振荡周期，看起来是"沉下去晃两下"而不是"抖成一片"。
         */
        val START_STOP =
            Profile(
                amplitudeStep = Step.C,
                frequencyStep = Step.A,
                durationSeconds = 2.0f,
                attackSeconds = 0.5f,
                releaseSeconds = 0.8f,
            )

        /**
         * 其它升档 / 降档。
         *
         * 小幅（B = 0.30°）+ 高频（D = 5.6 Hz）+ 1 s：表述"高速切换的一记顿挫"。
         * 1 s 内约 5.6 个周期，起振只有 0.06 s —— 短促、干脆。
         */
        val TIER_SHIFT =
            Profile(
                amplitudeStep = Step.B,
                frequencyStep = Step.D,
                durationSeconds = 1.0f,
                attackSeconds = 0.06f,
                releaseSeconds = 0.45f,
            )

        /**
         * 天体降落：**与 `landing` 音效同窗口**（用户 2026-12-10 第 2 条）。
         *
         * 幅频取 `AA` = 幅度 A（0.12°）+ 频率 A（1.5 Hz）：落地是一记很轻的贴地颤动，
         * 不是撞击。时长必须等于素材时长 **6.024 s**（`sfx_landing.ogg`，ffmpeg 实测），
         * 这样音频收尾与抖动收尾同时结束（`SoundDirector` 在停靠到位那一帧起播）。
         *
         * 2026-12-10 之前这里记的是 `CC` 3.0 s（"需求已记录，功能未接线"），
         * 用户当轮改为 AA + 音频时长；`ShakeModelTest` 钉住幅频与时长。
         */
        val LANDING =
            Profile(
                amplitudeStep = Step.A,
                frequencyStep = Step.A,
                durationSeconds = 6.024f,
                attackSeconds = 0.35f,
                releaseSeconds = 1.2f,
            )

        /**
         * 起飞前半段：**保持型**，与 `takeoffLoop` 循环音效同窗口（用户 2026-12-10 第 3 条）。
         *
         * 幅频取 `AA` = 0.12° / 1.5 Hz：起飞流程实测约 20 s，大幅抖动会成为持续晕眩；
         * 这一段要的是"引擎在转"的轻微共震。
         *
         * 为什么是 [Sustain] 而不是 [Profile]：循环音效的结束时刻由地表流程给出
         * （`TAKEOFF → 其它相位`），不是固定秒数。保持型由组合根在相位离开时 [CockpitShake.release]，
         * 抖动的起止与音频的起止就是同一条边沿。
         */
        val TAKEOFF_LOOP =
            Sustain(
                amplitudeStep = Step.A,
                frequencyStep = Step.A,
                attackSeconds = 0.4f,
                releaseSeconds = 0.6f,
            )

        /**
         * 起飞完成：与第二段音频（`takeoffEnd`）的"起点 → 最大幅度"同窗口（用户 2026-12-10 第 3 条）。
         *
         * 幅频取 `CB` = 幅度 C（0.75°）+ 频率 B（2.3 Hz）：起飞离地那一下是"整条船顶出去"，
         * 要沉、要能看出推力。
         *
         * **1.70 s 的来历**：`sfx_takeoff_end.ogg` 总长 4.493 s，100 ms 窗 RMS 包络的最大值
         * 落在第 1.70 s（ffmpeg + numpy 实测，2026-12-10）。需求原文是"第二段音频开始到其
         * 音频最大幅度的时间"，所以抖动只覆盖这 1.70 s，音频继续响完。
         */
        val TAKEOFF_END =
            Profile(
                amplitudeStep = Step.C,
                frequencyStep = Step.B,
                durationSeconds = 1.70f,
                attackSeconds = 0.2f,
                releaseSeconds = 0.6f,
            )

        /**
         * 抵达贴脸表演结束：`BC`，持续到抵达音效结束（用户 2026-12-10 第 4 条）。
         *
         * 幅频取 `BC` = 幅度 B（0.30°）+ 频率 C（3.6 Hz）：比"退出跃迁"的 `AC` 更实，
         * 但不抢"贴脸"那几秒的画面。
         *
         * **3.0 s 的来历**：抵达音效 `warpArrival` 长 8.0 s，从抵达那一帧起播；行星系贴脸
         * 扑面（`ArrivalApproach.APPROACH_SECONDS`）是 5.0 s。表演结束时音频只剩 3.0 s，
         * 抖动正好与音频同时收尾（用户 2026-12-10 选定"持续到音频结束"）。
         */
        val ARRIVAL_TOUCHDOWN =
            Profile(
                amplitudeStep = Step.B,
                frequencyStep = Step.C,
                durationSeconds = 3.0f,
                attackSeconds = 0.25f,
                releaseSeconds = 0.9f,
            )

        /**
         * **退出跃迁抵达行星系**（负责人 2026-11-16 更新：白光一闪之后 4 s 刹车表演）。
         *
         * 幅频取 `CB` = 幅度 C（0.75°）+ 频率 B（2.3 Hz）：
         * 与 `AC`（退出跃迁的细密震颤）相比"更沉、更慢"，读起来是**质量很大的船在刹车**，
         * 而不是"引擎在高频抖"。这段同时伴随两张画面：
         *
         * 1. 恒星从 `arrivalSweepStartHalfAngleDeg`（= 停稳半角 − 5°）长到停稳半角 30°
         *    （`SystemSkyLayout.ARRIVAL_HALF_ANGLE_DEG`，全角 60°）；中间这 **10° 全角**
         *    是留给"滑行"的余量，**不是**到站时天体只占 10°（负责人 2026-11-16 澄清）；
         * 2. 飞船仍在向前滑行，距离从 `R/sin(起点半角 25°)` 收到 `R/sin(30°)`，
         *    震动收尾时正好停在停靠位置。
         *
         * 4.0 s 是负责人给的时长；包络慢起 0.25 s / 慢收 1.2 s —— 起振要能看出"撞上减速带"，
         * 收尾要停在"完全静止"而不是突然断掉。
         *
         * ## 与 [WARP_EXIT] 的分工
         *
         * [WARP_EXIT] 仍在"白光那一瞬"播（0.12 s 抬盖期间的那一记），本配方接管**之后**的 4 s。
         * 两条都触发会让前 2 s 叠成双倍幅度，所以接线时先 `stop()` 再 `trigger(ARRIVAL_BRAKE)`。
         */
        val ARRIVAL_BRAKE =
            Profile(
                amplitudeStep = Step.C,
                frequencyStep = Step.B,
                durationSeconds = 4.0f,
                attackSeconds = 0.25f,
                releaseSeconds = 1.2f,
            )

        /**
         * **退出跃迁抵达目标**（负责人 2026-11-02："飞船 AC 幅频震动表示正在退出跃迁"）。
         *
         * 幅频取 `AC` = 幅度 A（0.12°）+ 频率 C（3.6 Hz）：跃迁退出是"高速减速的细密震颤"，
 * 不是引擎启停那种"沉下去晃两下"。幅度必须小 —— 这段时间屏幕上正有一颗
         * 天体从光点涨到贴脸，抖动一大就只剩晕眩，看不出"天体在靠近"。
         *
         * 4 s 刹车震动由 [ARRIVAL_BRAKE] 接管（2026-11-16）：本配方只在白光那一瞬。
         *
         * 时长 2.0 s 与天体放大动画（1.4 s）大致同长：抖动收尾时放大刚好走完。
         */
        val WARP_EXIT =
            Profile(
                amplitudeStep = Step.A,
                frequencyStep = Step.C,
                durationSeconds = 2.0f,
                attackSeconds = 0.2f,
                releaseSeconds = 0.9f,
            )
    }

    /**
     * 某一时刻的天球偏摆。
     *
     * 单位一律是**度**，由渲染层转弧度。三个轴分别是：
     * 绕船体上方的偏航、绕船体右方的俯仰、绕船头的滚转。
     *
     * @param yawDegrees 偏航偏摆（+ = 天球向一侧摆）
     * @param pitchDegrees 俯仰偏摆
     * @param rollDegrees 滚转偏摆
     */
    data class Offset(
        val yawDegrees: Float,
        val pitchDegrees: Float,
        val rollDegrees: Float,
    ) {
        /** 是否已经完全归零（渲染层据此跳过每帧写四元数）。 */
        val isZero: Boolean
            get() = yawDegrees == 0f && pitchDegrees == 0f && rollDegrees == 0f

        /** 最大分量绝对值（度）：日志与单测用。 */
        fun peakDegrees(): Float = maxOf(kotlin.math.abs(yawDegrees), kotlin.math.abs(pitchDegrees), kotlin.math.abs(rollDegrees))

        companion object {
            /** 无抖动。 */
            val NONE = Offset(0f, 0f, 0f)
        }
    }

    /**
     * 求 [profile] 在 [elapsedSeconds] 时刻的偏移（纯函数）。
     *
     * @param elapsedSeconds 从触发那一刻起经过的秒数；`<= 0` 或 `>= 时长` 返回 [Offset.NONE]
     */
    fun offsetAt(profile: Profile, elapsedSeconds: Float): Offset {
        if (!(elapsedSeconds > 0f) || !elapsedSeconds.isFinite()) return Offset.NONE
        if (elapsedSeconds >= profile.durationSeconds) return Offset.NONE
        val envelope = envelopeAt(profile, elapsedSeconds)
        if (envelope <= 0f) return Offset.NONE
        return waveAt(profile.peakAmplitudeDegrees, profile.frequencyHz, elapsedSeconds, envelope)
    }

    /**
     * 求 [sustain] 在 [elapsedSeconds] 时刻的偏移（纯函数）。
     *
     * @param elapsedSeconds 从保持开始起经过的秒数
     * @param releasedAtSeconds 松开那一刻的 [elapsedSeconds]；`null` = 仍在保持（满幅振荡）
     */
    fun offsetAt(
        sustain: Sustain,
        elapsedSeconds: Float,
        releasedAtSeconds: Float? = null,
    ): Offset {
        if (!(elapsedSeconds > 0f) || !elapsedSeconds.isFinite()) return Offset.NONE
        val envelope = envelopeAt(sustain, elapsedSeconds, releasedAtSeconds)
        if (envelope <= 0f) return Offset.NONE
        return waveAt(sustain.peakAmplitudeDegrees, sustain.frequencyHz, elapsedSeconds, envelope)
    }

    /**
     * 三轴波形（共同实现）：给定峰值、频率、时刻与包络，返回这一帧的天球偏摆。
     *
     * 单频正弦像"有人在匀速摇镜头"，所以每轴叠两个频率（基频 + 1.7 倍附近）并给固定相位；
     * 峰值仍归一在 1.0 以内。固定相位 = 确定性，单测可逐帧断言。
     *
     * @param peakAmplitudeDegrees 满幅摆角（度）
     * @param frequencyHz 主频率（Hz）
     * @param elapsedSeconds 从触发 / 保持开始起经过的秒数
     * @param envelope 包络（0..1）
     */
    private fun waveAt(
        peakAmplitudeDegrees: Float,
        frequencyHz: Float,
        elapsedSeconds: Float,
        envelope: Float,
    ): Offset {
        val amplitude = peakAmplitudeDegrees * envelope
        val phase = 2.0 * PI * frequencyHz * elapsedSeconds
        val yaw = amplitude * (0.62f * sin(phase) + 0.38f * sin(phase * 1.73 + 1.10)).toFloat()
        val pitch = amplitude * (0.55f * sin(phase * 1.19 + 2.31) + 0.45f * sin(phase * 2.31 + 0.42)).toFloat()
        // 滚转给 0.6 的权重：同样的角度下滚转最晕，压低一点观感更稳
        val roll = amplitude * 0.6f * (0.5f * sin(phase * 0.87 + 4.10) + 0.5f * sin(phase * 1.61 + 2.70)).toFloat()
        return Offset(yawDegrees = yaw, pitchDegrees = pitch, rollDegrees = roll)
    }

    /**
     * 包络（0..1）：起振用 smoothstep 升、结束前用 smoothstep 降。
     *
     * 用 smoothstep 而不是线性：线性起振会让加速度在 t=0 处有个尖角，
     * 观感上像"被撞了一下"；smoothstep 两端一阶导为 0，起收都是软的。
     *
     * @param elapsedSeconds 已经过的时间（秒）
     */
    fun envelopeAt(profile: Profile, elapsedSeconds: Float): Float {
        if (elapsedSeconds <= 0f || elapsedSeconds >= profile.durationSeconds) return 0f
        val rise =
            if (profile.attackSeconds <= 0f) 1f
            else smoothStep((elapsedSeconds / profile.attackSeconds).coerceIn(0f, 1f))
        val fall =
            if (profile.releaseSeconds <= 0f) 1f
            else smoothStep(((profile.durationSeconds - elapsedSeconds) / profile.releaseSeconds).coerceIn(0f, 1f))
        return rise * fall
    }

    /**
     * 保持型抖动在某一时刻的包络（0..1）。
     *
     * - 未松开：只有起振段，之后恒为 1；
     * - 已松开：从松开那一刻起按 [Sustain.releaseSeconds] smoothstep 降到 0（松开瞬间连续，无跳变）。
     *
     * @param elapsedSeconds 从保持开始起经过的秒数
     * @param releasedAtSeconds 松开那一刻的 [elapsedSeconds]；`null` = 仍在保持
     */
    fun envelopeAt(
        sustain: Sustain,
        elapsedSeconds: Float,
        releasedAtSeconds: Float?,
    ): Float {
        if (elapsedSeconds <= 0f || !elapsedSeconds.isFinite()) return 0f
        val rise =
            if (sustain.attackSeconds <= 0f) 1f
            else smoothStep((elapsedSeconds / sustain.attackSeconds).coerceIn(0f, 1f))
        if (releasedAtSeconds == null || elapsedSeconds <= releasedAtSeconds) return rise
        val sinceRelease = elapsedSeconds - releasedAtSeconds
        if (sinceRelease >= sustain.releaseSeconds) return 0f
        val fall =
            if (sustain.releaseSeconds <= 0f) 0f
            else 1f - smoothStep((sinceRelease / sustain.releaseSeconds).coerceIn(0f, 1f))
        return rise * fall
    }

    /** 三次平滑：`x²(3−2x)`，`0→0`、`1→1`，两端导数为 0。 */
    private fun smoothStep(x: Float): Float = x * x * (3f - 2f * x)
}

/**
 * 座舱抖动的**运行期状态机**：谁触发了抖动、还剩多久、这一帧摆多少度。
 *
 * ## 单一所有者
 *
 * 只有组合根（`PortholeEditorHost` 的帧循环）能 [trigger] / [advance]；
 * 渲染层只读 [offset]。这样"什么时候抖"与"怎么抖"各有一处真相。
 *
 * ## 为什么后触发的覆盖前一个
 *
 * 抖动是"顿挫"，不是可以叠加的持续力。连续两次换挡叠在一起会得到一个既不短促
 * 也不缓慢的中间态，反而说不清是哪次换挡。覆盖 = 以最后一次事件为准，语义最直白。
 */
class CockpitShake {

    /** 正在播放的定长配置；`null` = 没有定长抖动。 */
    private var activeProfile: ShakeModel.Profile? = null

    /** 正在保持的配置；`null` = 没有保持型抖动（与 [activeProfile] 互斥）。 */
    private var activeSustain: ShakeModel.Sustain? = null

    /** 保持型抖动的松开时刻（= 当时的 [elapsedSeconds]）；`null` = 仍在保持。 */
    private var sustainReleasedAtSeconds: Float? = null

    /** 当前配置已经播放了多久（秒）。 */
    private var elapsedSeconds: Float = 0f

    /** 最近一次产出的偏移（渲染层读）。 */
    var offset: ShakeModel.Offset = ShakeModel.Offset.NONE
        private set

    /** 当前是否正在抖。 */
    val isActive: Boolean get() = activeProfile != null || activeSustain != null

    /** 是否正在**保持型**抖动且还没松开（收振段未开始）。 */
    val isSustaining: Boolean get() = activeSustain != null && sustainReleasedAtSeconds == null

    /** 当前定长配置（日志用）；没有定长抖动时是 `null`。 */
    fun activeProfile(): ShakeModel.Profile? = activeProfile

    /** 当前保持配置（日志用）；没有保持型抖动时是 `null`。 */
    fun activeSustain(): ShakeModel.Sustain? = activeSustain

    /**
     * 开始一段定长抖动（覆盖正在播放的那一段，含保持型）。
     *
     * @param profile 抖动配置；通常取自 [ShakeModel.Presets]
     */
    fun trigger(profile: ShakeModel.Profile) {
        activeProfile = profile
        activeSustain = null
        sustainReleasedAtSeconds = null
        elapsedSeconds = 0f
        offset = ShakeModel.Offset.NONE
    }

    /**
     * 开始一段**保持型**抖动（覆盖正在播放的那一段），一直振荡到 [releaseSustain]。
     *
     * 用于"窗口长度由外部事件决定"的动作（起飞前半段 = `takeoffLoop` 循环音效窗口）。
     *
     * @param sustain 保持配置；通常取自 [ShakeModel.Presets]
     */
    fun sustain(sustain: ShakeModel.Sustain) {
        activeProfile = null
        activeSustain = sustain
        sustainReleasedAtSeconds = null
        elapsedSeconds = 0f
        offset = ShakeModel.Offset.NONE
    }

    /**
     * 松开保持型抖动：从当前时刻起按配置的收振段衰减到 0。
     *
     * 没有保持型抖动时无效（幂等）；重复调用只认第一次（收振不再被延后）。
     */
    fun releaseSustain() {
        if (activeSustain == null) return
        if (sustainReleasedAtSeconds == null) sustainReleasedAtSeconds = elapsedSeconds
    }

    /**
     * 推进一帧并更新 [offset]。
     *
     * @param deltaSeconds 距上一帧的秒数；`<= 0` 只返回当前偏移，不推进时间
     * @return 本帧的偏移（与 [offset] 相同）
     */
    fun advance(deltaSeconds: Float): ShakeModel.Offset {
        if (deltaSeconds > 0f && deltaSeconds.isFinite()) {
            elapsedSeconds += deltaSeconds.coerceAtMost(FlightDynamics.MAX_STEP_SECONDS)
        }
        val sustain = activeSustain
        if (sustain != null) {
            val releasedAt = sustainReleasedAtSeconds
            val endsAt = releasedAt?.let { it + sustain.releaseSeconds }
            if (endsAt != null && elapsedSeconds >= endsAt) {
                activeSustain = null
                sustainReleasedAtSeconds = null
                elapsedSeconds = 0f
                offset = ShakeModel.Offset.NONE
                return offset
            }
            val next = ShakeModel.offsetAt(sustain, elapsedSeconds, releasedAt)
            offset = next
            return next
        }
        val profile = activeProfile ?: return ShakeModel.Offset.NONE
        val next = ShakeModel.offsetAt(profile, elapsedSeconds)
        if (elapsedSeconds >= profile.durationSeconds) {
            activeProfile = null
            offset = ShakeModel.Offset.NONE
            return offset
        }
        offset = next
        return next
    }

    /** 立即停止（场景重建 / 暂停时用）。 */
    fun reset() {
        activeProfile = null
        activeSustain = null
        sustainReleasedAtSeconds = null
        elapsedSeconds = 0f
        offset = ShakeModel.Offset.NONE
    }
}


/**
 * 「0 速度 ↔ 低速」的判定：引擎启停抖动的触发条件。
 *
 * ## 为什么需要阈值而不是"速度 == 0"
 *
 * 斜坡模型下速度几乎不会精确等于 0（最后一帧才夹到目标）。用一个小的正向阈值
 * 判定"船算不算在动"，越过它的**那一帧**才是启停事件。
 *
 * @param previousForwardSpeedKmPerSecond 上一帧的前进速度
 * @param currentForwardSpeedKmPerSecond 本帧的前进速度
 * @param thresholdKmPerSecond 判定阈值：越过它算"在动"
 * @return true = 这一帧从静止开始起步，或从运动停到了静止
 */
fun isStartStopCrossing(
    previousForwardSpeedKmPerSecond: Double,
    currentForwardSpeedKmPerSecond: Double,
    thresholdKmPerSecond: Double = START_STOP_SPEED_THRESHOLD_KM_PER_SECOND.toDouble(),
): Boolean {
    val wasMoving = kotlin.math.abs(previousForwardSpeedKmPerSecond) > thresholdKmPerSecond
    val isMoving = kotlin.math.abs(currentForwardSpeedKmPerSecond) > thresholdKmPerSecond
    return wasMoving != isMoving
}

/**
 * 启停判定的速度阈值（km/s）。
 *
 * 1 km/s 的依据：亚光速上限 2998 km/s，1 km/s 是它的 0.03%，满行程斜坡穿过这一点
 * 只用约 2 ms —— 所以它等价于"从 0 起步的瞬间"，不会被中高速的调整误触发。
 * 调大（例如 100 km/s）会让"松杆减速到 100 以下"也算停车，抖动就会在最需要安静的时候响。
 */
const val START_STOP_SPEED_THRESHOLD_KM_PER_SECOND = 1.0f
