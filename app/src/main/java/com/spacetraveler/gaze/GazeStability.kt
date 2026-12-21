package com.spacetraveler.gaze

import com.spacetraveler.math.Vec3
import kotlin.math.acos

/**
 * **眼追方向的稳定器**与**射线起点选择**（纯函数，零 SDK，JVM 可测）。
 *
 * ## 为什么需要它（BUG-0307 R4 / R5）
 *
 * 2026-12-08 真机把"眼手协同不灵敏"拆成两条：
 *
 * | 根因 | 现象 | 本文件对应 |
 * | --- | --- | --- |
 * | R4 起点与 HUD 眼位不同源 | 高亮落在玩家看着的按钮旁边（0.31 m 起点差在 0.9 m 上≈19°） | [gazeOriginChoice] |
 * | R5 方向在相邻读数间跳 20°–31° | 高亮在相邻行闪、22 s 里自动收起 5 次 | [GazeStabilizer] |
 *
 * ## 这不是"把眼追调准"
 *
 * 平台的眼追精度由系统校准负责（应用侧改不了）。我们能做的是**别把抖动放大**：
 * 中值滤波压掉单帧离群值、跳变时立刻换到新方向（而不是拖着旧方向滑过去）、
 * 数据持续不稳时明确退回头朝向并在日志里写清楚。
 *
 * ## 与"点击判定"的边界
 *
 * 本文件只服务**悬停反馈链**（`interaction-standard.md` §2.4）。点击落点仍只认平台
 * `SpatialTapValue`，不许拿这里的输出反推"点了哪一行"（BUG-0307 E1）。
 */

/** 两个起点可视为"同源"的距离上限（米）。2 cm ≈ 真机眼位与头显中心的正常偏差量级。 */
const val GAZE_ORIGIN_SAME_SOURCE_TOLERANCE_M: Float = 0.02f

/** 单次跳变判据（度）：相邻**样本**方向夹角超过它就算一次跳变（不是"相邻帧"）。 */
const val GAZE_JUMP_THRESHOLD_DEGREES: Float = 12f

/** 中值滤波窗口（样本数）。5 个样本在 90 Hz 下约 55 ms，仍在 M5 的 100 ms 预算内。 */
const val GAZE_FILTER_WINDOW: Int = 5

/** 连续多少次跳变才判定"数据不稳"并退回头朝向。单次跳变是人眼的正常扫视，不能算故障。 */
const val GAZE_DEGRADE_JUMP_STREAK: Int = 3

/** 从退化状态恢复需要的连续稳定样本数（防止在阈值附近来回切）。 */
const val GAZE_RECOVER_STABLE_STREAK: Int = 5

/**
 * 射线起点取自哪一边。
 *
 * @property HUD_EYE HUD 摆位实际使用的眼位（= 头显位置）。面板可见几何与它的原点一致
 * @property EYE_POSE 平台眼追给出的眼球位置（真眼位）
 */
enum class GazeOriginSource {
    HUD_EYE,
    EYE_POSE,
}

/**
 * 一次起点选择的结论。
 *
 * @param originM 本帧采用的射线起点（Stage 坐标，米）
 * @param source 这个起点来自哪一边
 * @param deltaM 眼追原点与 HUD 眼位之间的距离（米）；拿不到眼追数据时为 0
 */
data class GazeOriginDecision(
    val originM: Vec3,
    val source: GazeOriginSource,
    val deltaM: Float,
)

/**
 * 决定悬停射线的**起点**（唯一入口，不许调用点各写一套）。
 *
 * ## 口径（2026-12-09 定，BUG-0307 H2 的默认候选）
 *
 * 1. 没有眼追原点（未授权 / 首帧零值）⇒ 用 HUD 眼位；
 * 2. 两个原点相距 ≤ [GAZE_ORIGIN_SAME_SOURCE_TOLERANCE_M] ⇒ **同源**，用真眼位
 *    （更符合"平台点击从眼球出发"的物理事实，且差异小于面板行高）；
 * 3. 相距更大 ⇒ 用 **HUD 眼位**。理由：面板是照着 HUD 眼位摆的，射线起点必须与
 *    玩家**看见的几何**同源，否则高亮与画面必然错位（R4 的 0.31 m 就是这么来的）。
 *
 * 每次读数都会把 [GazeOriginDecision.deltaM] 打出来，所以"到底差多少"不需要再猜。
 *
 * @param headEyeM HUD 摆位用的眼位（米，Stage 坐标）
 * @param eyePoseOriginM 平台眼追给出的眼球位置；`null` = 这一帧没有可用数据
 */
fun gazeOriginChoice(headEyeM: Vec3, eyePoseOriginM: Vec3?): GazeOriginDecision {
    if (eyePoseOriginM == null || !eyePoseOriginM.isFiniteVector()) {
        return GazeOriginDecision(originM = headEyeM, source = GazeOriginSource.HUD_EYE, deltaM = 0f)
    }
    val delta = headEyeM.distanceTo(eyePoseOriginM)
    if (!delta.isFinite()) {
        return GazeOriginDecision(originM = headEyeM, source = GazeOriginSource.HUD_EYE, deltaM = 0f)
    }
    return if (delta <= GAZE_ORIGIN_SAME_SOURCE_TOLERANCE_M) {
        GazeOriginDecision(originM = eyePoseOriginM, source = GazeOriginSource.EYE_POSE, deltaM = delta)
    } else {
        GazeOriginDecision(originM = headEyeM, source = GazeOriginSource.HUD_EYE, deltaM = delta)
    }
}

/**
 * 两个方向之间的夹角（度）。
 *
 * @return `[0, 180]`；任一方向退化（零向量 / 非有限）时返回 0，调用方据此当"没有跳变"
 */
fun gazeAngleDegrees(first: Vec3, second: Vec3): Float {
    val a = first.normalized()
    val b = second.normalized()
    if (a == Vec3.ZERO || b == Vec3.ZERO) return 0f
    val cosine = Vec3.dot(a, b).coerceIn(-1f, 1f)
    return Math.toDegrees(acos(cosine.toDouble())).toFloat()
}

/**
 * 一次眼追样本稳定化后的读数。
 *
 * @param rawDirection 平台这一帧给的方向（已归一化）
 * @param filteredDirection 中值滤波后的方向（跳变时会清空窗口、等于本帧方向）
 * @param direction **实际用于悬停**的方向：正常 = 滤波值，退化 = 头朝向
 * @param degraded `true` = 连续跳变过多，已退回头朝向
 * @param jump 本帧相对上一**样本**是否算一次跳变
 * @param jumpStreak 当前连续跳变次数
 * @param rawToFilteredDegrees 原始方向与滤波方向的夹角（滤波压掉了多少）
 * @param sampleRateHz 最近几次样本的速率（无足够样本时为 0）
 */
data class StabilizedGaze(
    val rawDirection: Vec3,
    val filteredDirection: Vec3,
    val direction: Vec3,
    val degraded: Boolean,
    val jump: Boolean,
    val jumpStreak: Int,
    val rawToFilteredDegrees: Float,
    val sampleRateHz: Float,
)

/**
 * 眼追方向稳定器（有状态，但全部逻辑是纯算术，JVM 可测）。
 *
 * ## 三条规则
 *
 * 1. **中值滤波**（窗口 [GAZE_FILTER_WINDOW]）：单帧离群值被邻居挤掉；
 * 2. **跳变要"连续两次同向"才采信**：真扫视会在下一个样本里重复出现，此时立刻清空窗口
 *    切到新方向（延迟一个样本，90 Hz 下约 11 ms）；单帧尖峰等不到第二个同向样本，
 *    被窗口直接压掉。这一条是"既要即时、又不能跟着抖动跑"的关键；
 * 3. **连续跳变 ⇒ 退回头朝向**：真正不稳的数据会一直交替（典型 20°–31° 每帧翻），
 *    两次同向永远等不到，于是明确降级并写日志，避免把"头朝向"伪装成"眼追可用"。
 *
 * ## 判据依赖"样本"而不是"帧"
 *
 * 平台的眼追数据率不由我们控制，所以跳变判据必须用**样本间隔**比较；
 * 用相邻帧比较会把"一帧内多次读数相同"误算成 0° 抖动，结论就反了。
 *
 * @param window 中值窗口（样本数）
 * @param jumpThresholdDegrees 跳变阈值（度）
 * @param degradeJumpStreak 连续跳变多少次判退化
 * @param recoverStableStreak 恢复需要连续多少稳定样本
 */
class GazeStabilizer(
    private val window: Int = GAZE_FILTER_WINDOW,
    private val jumpThresholdDegrees: Float = GAZE_JUMP_THRESHOLD_DEGREES,
    private val degradeJumpStreak: Int = GAZE_DEGRADE_JUMP_STREAK,
    private val recoverStableStreak: Int = GAZE_RECOVER_STABLE_STREAK,
) {

    /** 最近若干样本（最多 [window] 个）。 */
    private val recent = ArrayList<Vec3>(window.coerceAtLeast(1))

    /** 最近 8 个样本间隔（毫秒），用来算数据率。 */
    private val gapsMs = ArrayList<Long>(8)

    /** 上一个**样本**的原始方向；`null` = 还没有样本。 */
    private var previousRaw: Vec3? = null

    /** 一个"还没被确认"的跳变方向：等下一个样本同向出现才算真扫视。 */
    private var pendingJumpDirection: Vec3? = null

    /** 上一个样本的平台时间戳（毫秒）。 */
    private var lastOutput: StabilizedGaze? = null
    private var previousTimestampMs = 0L

    /** 当前连续跳变次数。 */
    private var jumpStreak = 0

    /** 当前连续稳定次数（只用于恢复判定）。 */
    private var stableStreak = 0

    /** 是否处于"退回头朝向"状态。 */
    private var degraded = false

    /** 累计样本数（诊断用）。 */
    var sampleCount: Int = 0
        private set

    /** 累计跳变次数（诊断用）。 */
    var jumpCount: Int = 0
        private set

    /** 当前是否退化（`hud status` 判读用）。 */
    val isDegraded: Boolean get() = degraded

    /** 最近测量到的样本速率（Hz）；不足两个样本时为 0。 */
    val sampleRateHz: Float
        get() {
            if (gapsMs.isEmpty()) return 0f
            val sorted = gapsMs.sorted()
            val median = sorted[sorted.size / 2]
            return if (median <= 0L) 0f else (1000.0 / median).toFloat()
        }

    /**
     * 推入一个眼追方向样本。
     *
     * @param rawDirection 平台给的方向（会归一化；零向量 / 非有限 ⇒ 返回 `null`，本帧不更新）
     * @param headForward 头朝向（退化时用它代替眼追方向）
     * @param timestampMs 平台数据时间戳（毫秒，同一台设备时钟；用于算样本率）
     */
    fun push(rawDirection: Vec3, headForward: Vec3, timestampMs: Long): StabilizedGaze? {
        val unit = rawDirection.normalized()
        if (!unit.isFiniteVector() || unit == Vec3.ZERO) return null
        // 帧率与采样率不同。同一平台样本不能重复推进跳变、恢复或中值窗口。
        if (timestampMs > 0L && previousTimestampMs == timestampMs) {
            val last = lastOutput ?: return null
            return if (last.degraded) last.copy(direction = headForward.normalized()) else last
        }
        if (timestampMs > 0L && previousTimestampMs > 0L &&
            (timestampMs < previousTimestampMs || timestampMs - previousTimestampMs > MAX_EYE_SAMPLE_AGE_MS)
        ) reset()
        sampleCount += 1

        val previous = previousRaw
        val jump = previous != null && gazeAngleDegrees(previous, unit) > jumpThresholdDegrees
        if (previous != null && timestampMs > 0L && previousTimestampMs > 0L) {
            val gap = timestampMs - previousTimestampMs
            // 只统计合理区间：0 / 负数（时钟回退）/ 超长间隔（数据断流）都不进速率
            if (gap in 1L..2000L) {
                gapsMs.add(gap)
                if (gapsMs.size > 8) gapsMs.removeAt(0)
            }
        }
        previousRaw = unit
        previousTimestampMs = timestampMs

        if (jump) {
            jumpCount += 1
            jumpStreak += 1
            stableStreak = 0
            // 先当离群值：不加入窗口，等下一个样本同向再采信（单帧尖峰就走不进这里）
            pendingJumpDirection = unit
        } else {
            jumpStreak = 0
            stableStreak += 1
            val pending = pendingJumpDirection
            if (pending != null && gazeAngleDegrees(pending, unit) <= jumpThresholdDegrees) {
                // 两个连续样本指向同一新方向 ⇒ 真扫视：立刻清窗口，别让旧方向拖 2–3 帧
                recent.clear()
                recent.add(unit)
                pendingJumpDirection = null
            } else {
                pendingJumpDirection = null
                recent.add(unit)
                while (recent.size > window) recent.removeAt(0)
            }
        }
        if (recent.isEmpty()) recent.add(unit)

        if (degraded) {
            if (stableStreak >= recoverStableStreak) {
                degraded = false
                // 恢复时窗口里全是退化前 / 抖动期的旧样本：清掉重来，否则中值还要再拖几帧
                recent.clear()
                recent.add(unit)
            }
        } else if (jumpStreak >= degradeJumpStreak) {
            degraded = true
        }

        val filtered = componentMedian(recent) ?: unit

        val direction =
            if (degraded) headForward.normalized().let { if (it == Vec3.ZERO) unit else it } else filtered
        return StabilizedGaze(
            rawDirection = unit,
            filteredDirection = filtered,
            direction = direction,
            degraded = degraded,
            jump = jump,
            jumpStreak = jumpStreak,
            rawToFilteredDegrees = gazeAngleDegrees(unit, filtered),
            sampleRateHz = sampleRateHz,
        ).also { lastOutput = it }
    }

    /** 清空（换场景 / 眼追重连时调，避免旧样本把新方向"拖"回来）。 */
    fun reset() {
        recent.clear()
        gapsMs.clear()
        previousRaw = null
        lastOutput = null
        previousTimestampMs = 0L
        pendingJumpDirection = null
        jumpStreak = 0
        stableStreak = 0
        degraded = false
    }

    /** 逐分量取中值再归一化；浮点近似，对"压单帧离群值"够用。 */
    private fun componentMedian(samples: List<Vec3>): Vec3? {
        if (samples.isEmpty()) return null
        val xs = samples.map { it.x }.sorted()
        val ys = samples.map { it.y }.sorted()
        val zs = samples.map { it.z }.sorted()
        val middle = samples.size / 2
        val median = Vec3(xs[middle], ys[middle], zs[middle])
        val unit = median.normalized()
        return if (unit == Vec3.ZERO || !unit.isFiniteVector()) null else unit
    }
}

/** 三个分量都有限（平台在没数据时会回填零值 / NaN，两者都不能进几何）。 */
internal fun Vec3.isFiniteVector(): Boolean = x.isFinite() && y.isFinite() && z.isFinite()

/** 平台时间戳为 UTC 毫秒。无时间戳的设备继续沿用位姿校验。 */
internal const val MAX_EYE_SAMPLE_AGE_MS = 250L

internal fun expiredEyeSample(timestampMs: Long, nowMs: Long): Boolean =
    timestampMs > 0L && nowMs - timestampMs > MAX_EYE_SAMPLE_AGE_MS
