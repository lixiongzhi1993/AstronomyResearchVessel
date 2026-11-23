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
 * | 抵达行星系刹车（2026-11-16） | `CB` | 4.0 s | 慢起 0.25 s / 慢收 1.2 s | 白光之后"大船刹车 + 向前滑行" |
 * | 天体降落（**仅记录，未接线**） | `CC` | 3.0 s | 慢起 / 慢收 | 需求 3，接线时机在"可降落"功能之后 |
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
         * 天体降落（**需求已记录，功能未接线**）。
         *
         * 需求原文是"C 档幅频"，按本文的分级解释为**幅度 C + 频率 C**。
         * 等"降落到天体表面"做出来时，在触地 / 起落架接触那一刻 `trigger(LANDING)` 即可。
         */
        val LANDING =
            Profile(
                amplitudeStep = Step.C,
                frequencyStep = Step.C,
                durationSeconds = 3.0f,
                attackSeconds = 0.35f,
                releaseSeconds = 1.2f,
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

        val amplitude = profile.peakAmplitudeDegrees * envelope
        val phase = 2.0 * PI * profile.frequencyHz * elapsedSeconds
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

    /** 正在播放的配置；`null` = 没有抖动。 */
    private var activeProfile: ShakeModel.Profile? = null

    /** 当前配置已经播放了多久（秒）。 */
    private var elapsedSeconds: Float = 0f

    /** 最近一次产出的偏移（渲染层读）。 */
    var offset: ShakeModel.Offset = ShakeModel.Offset.NONE
        private set

    /** 当前是否正在抖。 */
    val isActive: Boolean get() = activeProfile != null

    /** 当前配置（日志用）；没有抖动时是 `null`。 */
    fun activeProfile(): ShakeModel.Profile? = activeProfile

    /**
     * 开始一段抖动（覆盖正在播放的那一段）。
     *
     * @param profile 抖动配置；通常取自 [ShakeModel.Presets]
     */
    fun trigger(profile: ShakeModel.Profile) {
        activeProfile = profile
        elapsedSeconds = 0f
        offset = ShakeModel.Offset.NONE
    }

    /**
     * 推进一帧并更新 [offset]。
     *
     * @param deltaSeconds 距上一帧的秒数；`<= 0` 只返回当前偏移，不推进时间
     * @return 本帧的偏移（与 [offset] 相同）
     */
    fun advance(deltaSeconds: Float): ShakeModel.Offset {
        val profile = activeProfile ?: return ShakeModel.Offset.NONE
        if (deltaSeconds > 0f && deltaSeconds.isFinite()) {
            elapsedSeconds += deltaSeconds.coerceAtMost(FlightDynamics.MAX_STEP_SECONDS)
        }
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
