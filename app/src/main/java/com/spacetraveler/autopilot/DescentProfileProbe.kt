package com.spacetraveler.autopilot

import java.util.Locale

import com.spacetraveler.landing.ReactionSpeedLaw

/**
 * 自动降落**垂直段**的每秒剖面读数（[DescentProfileProbe] 的输入）。
 *
 * @param bodyLabel 天体显示名（日志里要能直接读出"这是哪颗"）
 * @param phaseLabel 阶段名（`APPROACH` / `LEVEL`）；**不是**"有没有落点"
 * @param altitudeM 离地高度（米，离接触面；不是离平均球面，见 BUG-0205）
 * @param targetAltitudeM 本帧剖面给的目标高度（米）
 * @param lawSpeedMps 限速律给的速度大小（米/秒，`max(h/5, 1)`）
 * @param measuredSpeedMps 实测每秒下降速度（米/秒）；首帧为 `NaN`
 * @param horizontalSpeedMps 本帧横向速度（米/秒；0 = 纯垂直分支）
 * @param frameSeconds 产出这一帧的帧时长（秒）；**长帧会让实测秒速虚高**，必须一起打出来
 */
data class DescentProfileReading(
    val bodyLabel: String,
    val phaseLabel: String,
    val altitudeM: Double,
    val targetAltitudeM: Double,
    val lawSpeedMps: Double,
    val measuredSpeedMps: Double,
    val horizontalSpeedMps: Double,
    val frameSeconds: Double = Double.NaN,
)

/**
 * 垂直段剖面与限速律的**吻合判定**。
 *
 * 判据全部是纯函数，单测 `DescentProfileProbeTest` 逐条锁住；阈值写成常量并注明"为什么是这个数"。
 */
enum class DescentProfileVerdict {
    /** 实测速度与律相符（±50%，且差值 ≤0.5 m/s）。 */
    MATCH,

    /** 实测明显慢于律：这就是 BUG-0207 的形态（0.34 m/s 对 35 m/s）。 */
    TOO_SLOW,

    /** 实测明显快于律：可能是被另一个写者推着走（§3.4 第 2 条）。 */
    TOO_FAST,

    /** 一帧到下一秒几乎没动：`离地` 卡住。 */
    NOT_MOVING,

    /** 首帧 / 时间差非法，无法判定。 */
    UNKNOWN,
}

/**
 * 自动降落的**每秒剖面探针**（BUG-0207 取证设施，2026-11-30 第二轮新增）。
 *
 * ## 它补的是哪一半证据
 *
 * BUG-0207 的唯一一次观察（`411 m → 375 m` 用 107 s，≈0.34 m/s）**没有逐秒采样**，
 * 事后无法区分"律没在跑"与"根本没走垂直分支"。当时能用的 `LANDING-ALIGN` 只在**有落点**时
 * 才打，而那次观察是 `landing start`（无落点）⇒ 那一半根本没日志。
 *
 * 本探针只在 `APPROACH` / `LEVEL` **阶段**打，与有没有落点无关；判据不是"看着慢不慢"，
 * 而是"实测速度 ÷ 律给的速度"。下次再出现，三行日志就能定性：
 *
 * ```
 * LANDING-PROFILE: 天体=金星 阶段=APPROACH 离地=375.0m 目标=340.0m 律速=35.0m/s 实测=0.34m/s 横速=0.0m/s 判定=偏慢
 * ```
 *
 * ## 为什么阈值是这几个数
 *
 * - `TOO_SLOW`：实测 < 律 × 0.5 **且** 差值 > 0.5 m/s。取一半而不是 90% —— 一帧卡顿、
 *   一次 `deltaSeconds` 抖动都会让单帧比值偏低，0.5 倍是 BUG-0207 那种"差两个量级"与
 *   "正常抖动"之间的分界。差值门槛 0.5 m/s 让"律本来就只给 1 m/s"的末段不被误判。
 * - `NOT_MOVING`：|实测| < 0.05 m/s。日志保留一位小数，0.0 与 0.1 之间取 0.05。
 * - `TOO_FAST`：实测 > 律 × 2 **且** 多出 > 1 m/s。正常剖面不会超律（宿主是位置落位，
 *   目标由律给），超了说明有第二个写者在推。
 */
object DescentProfileProbe {

    /** 采样间隔（秒）。与 `LANDING-ALIGN` 的 1 Hz 对齐，读日志时两行可以逐行对照。 */
    const val SAMPLE_INTERVAL_SECONDS: Double = 1.0

    /** 判定 `NOT_MOVING` 的实测速度上限（米/秒）。 */
    const val NOT_MOVING_SPEED_MPS: Double = 0.05

    /** 判定 `TOO_SLOW` 的比值上限（实测 / 律）。 */
    const val SLOW_RATIO: Double = 0.5

    /** 判定 `TOO_SLOW` 的绝对差额下限（米/秒）：律只有 1 m/s 的末段不判慢。 */
    const val SLOW_MARGIN_MPS: Double = 0.5

    /** 判定 `TOO_FAST` 的比值下限（实测 / 律）。 */
    const val FAST_RATIO: Double = 2.0

    /** 判定 `TOO_FAST` 的绝对超量下限（米/秒）。 */
    const val FAST_MARGIN_MPS: Double = 1.0

    /**
     * 单帧超过这个时长（秒）就**不判**吻合/偏快/偏慢，只报 `无法判定`。
     *
     * ## 为什么必须有一条
     *
     * 宿主是**位置落位**：每帧把船摆到剖面给的目标高度。若某一帧卡了 2.8 s，
     * 位置在这一帧里一次走掉 2.8 s 的量，而探针是 1 Hz 采样 ⇒ 用 1.03 s 去除这个高度差，
     * 秒速被放大 2.7 倍，出现"实测 993 m/s / 偏快"这种**读数伪影**
     * （2026-11-30 首轮实测就撞到了，见 `docs/bugs/BUG-0207` §10）。
     *
     * 0.5 s = 30 fps 下 15 帧。正常下降段的重帧最坏 90–300 ms，超过 0.5 s 的帧本身就说明
     * "这一窗里有一次大跳"，此时秒速这个量已经不成立。
     */
    const val FRAME_JUMP_SECONDS: Double = 0.5

    /**
     * 律在 [altitudeM] 处给出的下降速度（米/秒）。
     *
     * @param altitudeM 离地高度（米）
     * @param levelAltitudeM 摆平/下降终点高度（米，地球 200 m）
     * @return `ReactionSpeedLaw.speedM(离地 − 终点高度)`；不足终点高度时为 1 m/s（末段匀速）
     */
    fun lawSpeedMps(altitudeM: Double, levelAltitudeM: Double): Double =
        ReactionSpeedLaw.speedM(altitudeM - levelAltitudeM)

    /**
     * 由两次采样算实测速度（米/秒，正数 = 正在下降）。
     *
     * 用**两次采样的高度差除以时间差**，不用单帧 `deltaSeconds` —— 单帧受帧率抖动影响，
     * 而本探针要回答的是"一秒走了多少米"。
     *
     * @param previousAltitudeM 上一次采样的离地高度（米）；`null` = 首帧
     * @param altitudeM 本次采样的离地高度（米）
     * @param deltaSeconds 两次采样的时间差（秒）
     * @return 速度（米/秒）；首帧 / 时间差非法 / 非有限高度时返回 `NaN`
     */
    fun measuredSpeedMps(
        previousAltitudeM: Double?,
        altitudeM: Double,
        deltaSeconds: Double,
    ): Double {
        if (previousAltitudeM == null) return Double.NaN
        if (!previousAltitudeM.isFinite() || !altitudeM.isFinite()) return Double.NaN
        if (!deltaSeconds.isFinite() || deltaSeconds <= 0.0) return Double.NaN
        return (previousAltitudeM - altitudeM) / deltaSeconds
    }

    /**
     * 把实测与律比一次。
     *
     * @param measuredSpeedMps 实测速度（米/秒，`NaN` = 无法判定）
     * @param lawSpeedMps 律给的速度（米/秒）
     * @return 判定；只做分类，不做日志
     */
    fun verdict(measuredSpeedMps: Double, lawSpeedMps: Double): DescentProfileVerdict {
        if (!measuredSpeedMps.isFinite() || !lawSpeedMps.isFinite()) {
            return DescentProfileVerdict.UNKNOWN
        }
        if (kotlin.math.abs(measuredSpeedMps) < NOT_MOVING_SPEED_MPS) {
            return DescentProfileVerdict.NOT_MOVING
        }
        if (measuredSpeedMps < lawSpeedMps * SLOW_RATIO &&
            lawSpeedMps - measuredSpeedMps > SLOW_MARGIN_MPS
        ) {
            return DescentProfileVerdict.TOO_SLOW
        }
        if (measuredSpeedMps > lawSpeedMps * FAST_RATIO &&
            measuredSpeedMps - lawSpeedMps > FAST_MARGIN_MPS
        ) {
            return DescentProfileVerdict.TOO_FAST
        }
        return DescentProfileVerdict.MATCH
    }

    /**
     * 按整份读数判定（比 [verdict] 多一条"长帧 ⇒ 无法判定"的门）。
     *
     * 判据顺序：帧太长 ⇒ 无法判定；否则按实测 / 律的比值分类。
     *
     * @param reading 本秒读数
     * @return 判定
     */
    fun verdictOf(reading: DescentProfileReading): DescentProfileVerdict {
        if (reading.frameSeconds.isFinite() && reading.frameSeconds > FRAME_JUMP_SECONDS) {
            return DescentProfileVerdict.UNKNOWN
        }
        return verdict(reading.measuredSpeedMps, reading.lawSpeedMps)
    }

    /**
     * 一行日志文本（不含时间戳与 TAG）。
     *
     * 字段顺序固定：读过一次的人下一行不用重新找位置。`实测=—` 表示首帧没有参照；
     * `帧=` 是产出这一帧的帧时长，长帧时判定会明确写"无法判定"（见 [FRAME_JUMP_SECONDS]）。
     *
     * @param reading 本秒读数
     * @return 形如 `天体=地球 阶段=APPROACH 离地=375.0m 目标=340.0m 律速=35.0m/s 实测=0.34m/s 横速=0.0m/s 帧=0.03s 判定=偏慢`
     */
    fun line(reading: DescentProfileReading): String {
        val measured = reading.measuredSpeedMps
        val measuredText =
            if (measured.isFinite()) String.format(Locale.US, "%.2f", measured) else "—"
        val frameText =
            if (reading.frameSeconds.isFinite()) {
                String.format(Locale.US, "%.2f", reading.frameSeconds)
            } else {
                "—"
            }
        val verdictLabel = when (verdictOf(reading)) {
            DescentProfileVerdict.MATCH -> "吻合"
            DescentProfileVerdict.TOO_SLOW -> "偏慢"
            DescentProfileVerdict.TOO_FAST -> "偏快"
            DescentProfileVerdict.NOT_MOVING -> "不动"
            DescentProfileVerdict.UNKNOWN -> "无法判定"
        }
        return String.format(
            Locale.US,
            "天体=%s 阶段=%s 离地=%.1fm 目标=%.1fm 律速=%.1fm/s 实测=%sm/s 横速=%.1fm/s 帧=%ss 判定=%s",
            reading.bodyLabel,
            reading.phaseLabel,
            reading.altitudeM,
            reading.targetAltitudeM,
            reading.lawSpeedMps,
            measuredText,
            reading.horizontalSpeedMps,
            frameText,
            verdictLabel,
        )
    }
}
