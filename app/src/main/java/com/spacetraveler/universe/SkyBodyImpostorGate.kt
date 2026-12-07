package com.spacetraveler.universe

import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.adapter.PHASE_MIN_HALF_ANGLE_DEG

/**
 * 天体 impostor 网格（`BodyImpostorMesh`）的**重建门控**。
 *
 * ## 为什么需要它
 *
 * `createBodyImpostorMeshModel` 把每颗天体的**方向、半角、颜色、相位太阳方向**
 * 全部烘进顶点：`center = direction × 半径`、`halfSize = tan(半角) × 半径 × 2.6`。
 * 所以哪怕只转了一个像素的角度，几何也必须整份重传 ——
 * `replaceWithMeshModel` 是线性成本（约 11.5 ms / 1000 顶点，KB §7.4.1），
 * 一次是几毫秒到二十几毫秒，而它**每帧都发生**。
 *
 * 实测（BUG-0065 §13）：系内超巡 0.92 杆位时 `ST/skyImpostorSwap` 常态 7–25 ms，
 * 占帧体（52 ms 级）的一半左右。腾掉它，等于把一帧的逻辑预算翻倍。
 *
 * ## 判据与阈值
 *
 * | 量 | 阈值 | 为什么是它 |
 * | --- | --- | --- |
 * | 方位角变化 | [DEFAULT_ANGLE_TOLERANCE_DEG] = 0.05° | 1080p 舷窗约 42 px/°（FOV 45°）⇒ 0.05° ≈ 2 px，看不出来 |
 * | 半角相对变化 | [DEFAULT_HALF_ANGLE_REL_TOLERANCE] = 1% | 10° 圆盘 1% = 直径 0.2°≈8 px 的前后差，但 ±这是上限，通常远小于 |
 * | 颜色分量差 | [DEFAULT_COLOR_TOLERANCE] = 0.02 | RGB 归一化后的 2%，肉眼不可分辨 |
 * | 相位太阳方向 | 与方位角同阈值 | 相位圆盘的晨昏线由它算，转超过 0.05° 晨昏线才会挪 1–2 px |
 *
 * ## 超巡时为什么能挡住绝大多数帧
 *
 * 0.92 杆位位移约 0.0035 AU/帧，到主星 97 AU ⇒ 视差角变化 0.0035/97 rad ≈ **0.002°/帧**。
 * 要累积到 0.05° 得 25 帧 ⇒ 稳态平飞时约 **96% 的帧可以跳过 swap**。
 * 玩家主动转向时天球姿态每帧变，门控会正常放行 —— 那时画面本来就在变，付这个代价是应该的。
 *
 * ## 单一所有者
 *
 * 这个对象只被 `PortholeSpace` 的巡航 impostor 路径读写；`showBodyImpostors`
 * （换系统 / 到站重挂）必须 [reset]，因为它走的是"拆球重建"的另一条路径。
 */
internal class SkyBodyImpostorGate(
    private val angleToleranceDegrees: Float = DEFAULT_ANGLE_TOLERANCE_DEG,
    private val halfAngleRelTolerance: Float = DEFAULT_HALF_ANGLE_REL_TOLERANCE,
    private val colorTolerance: Float = DEFAULT_COLOR_TOLERANCE,
) {
    /** 上一次真正烘进网格的那批天体（`null` = 从未烘过）。 */
    private var lastKeys: List<SkyBodyImpostorKey>? = null

    /** 上一次烘进网格时的天球半径（米）；换半径等于换整份几何，必须重建。 */
    private var lastRadiusM: Float = Float.NaN

    /** 门控正在生效的次数（自上次重建起），用于在日志里证明"真的跳过了"。 */
    var skippedFrames: Int = 0
        private set

    /**
     * 本帧是否需要重建网格。
     *
     * 判 true 时**已经**把本帧的键记为"已烘"——调用方必须在拿到 true 之后真的去重建；
     * 若重建失败（平台抛错），调用 [reset] 以便下一帧重试。
     *
     * @param keys 本帧待画的天体键（顺序即绘制顺序）
     * @param radiusM 本次要用的天球半径（米），参与几何
     * @return true = 需要 `replaceWithMeshModel` / `createWithMeshModel`
     */
    fun shouldRebuild(keys: List<SkyBodyImpostorKey>, radiusM: Float): Boolean {
        val previous = lastKeys
        if (previous == null ||
            previous.size != keys.size ||
            radiusM != lastRadiusM ||
            changed(previous, keys)
        ) {
            lastKeys = keys
            lastRadiusM = radiusM
            skippedFrames = 0
            return true
        }
        skippedFrames++
        return false
    }

    /** 忘记上一次的键：换系统、拆球、重建失败后都必须调用，否则会拿旧签名挡掉一次必要的重建。 */
    fun reset() {
        lastKeys = null
        lastRadiusM = Float.NaN
        skippedFrames = 0
    }

    private fun changed(previous: List<SkyBodyImpostorKey>, current: List<SkyBodyImpostorKey>): Boolean {
        val minDot = Math.cos(Math.toRadians(angleToleranceDegrees.toDouble())).toFloat()
        for (index in current.indices) {
            val before = previous[index]
            val after = current[index]
            if (before.label != after.label) return true
            // 退化方向（零向量）不参与点积判据：它本来就会被网格构建跳过
            if (after.direction.lengthSquared() >= 0.5f) {
                if (Vec3.dot(before.direction, after.direction) < minDot) return true
            }
            if (relativeChange(before.halfAngleDegrees, after.halfAngleDegrees) > halfAngleRelTolerance) {
                return true
            }
            if (kotlin.math.abs(before.red - after.red) > colorTolerance ||
                kotlin.math.abs(before.green - after.green) > colorTolerance ||
                kotlin.math.abs(before.blue - after.blue) > colorTolerance
            ) {
                return true
            }
            val beforeSun = before.sunDirection
            val afterSun = after.sunDirection
            if ((beforeSun == null) != (afterSun == null)) return true
            if (beforeSun != null && afterSun != null) {
                if (Vec3.dot(beforeSun, afterSun) < minDot) return true
            }
        }
        return false
    }

    /** 相对变化量；两个都为 0 时算 0（避免 0/0 变成 NaN 把门控永久打开）。 */
    private fun relativeChange(before: Float, after: Float): Float {
        val scale = kotlin.math.max(kotlin.math.abs(before), kotlin.math.abs(after))
        if (scale <= 1e-6f) return 0f
        return kotlin.math.abs(after - before) / scale
    }

    companion object {
        /** 方位角容差（度）：1080p / FOV 45° 下约 2 px，见类注释的表。 */
        const val DEFAULT_ANGLE_TOLERANCE_DEG = 0.05f

        /** 半角相对容差（1%）：小于它时圆盘直径的像素变化落在抗锯齿噪声里。 */
        const val DEFAULT_HALF_ANGLE_REL_TOLERANCE = 0.01f

        /** 颜色分量容差（归一化 RGB，2%）。 */
        const val DEFAULT_COLOR_TOLERANCE = 0.02f
    }
}

/**
 * 一颗天体影响 impostor 几何的**全部**输入。
 *
 * 字段与 `createBodyImpostorMeshModel` 真正读的字段一一对应：多一个字段会让门控白白放行，
 * 少一个字段会让画面停在旧状态。加字段前先看那个函数读了什么。
 *
 * @param label 天体名（顺序或成员变化必须重建）
 * @param direction 天球方向（单位向量、天球坐标）；网格里烘的是 `direction × 半径`
 * @param halfAngleDegrees 圆面半角（度）；网格里烘的是 `tan(半角) × 半径 × 2.6`
 * @param red 顶点色红（归一化，来自 `SkyBody.red`）
 * @param green 顶点色绿
 * @param blue 顶点色蓝
 * @param sunDirection 相位圆盘的太阳方向（天球坐标）；`null` = 该天体走普通四边形
 */
internal data class SkyBodyImpostorKey(
    val label: String,
    val direction: Vec3,
    val halfAngleDegrees: Float,
    val red: Float,
    val green: Float,
    val blue: Float,
    val sunDirection: Vec3?,
)

/**
 * 从 [SkyBody] 抽出几何键。
 *
 * 相位太阳方向只有"够大且带相位"的行星才被网格消费（`PHASE_MIN_HALF_ANGLE_DEG`），
 * 这里也按同一条件置 `null`：否则一颗 0.01° 的小行星的太阳方向变化会白白触发全量重传。
 */
internal fun SkyBody.toImpostorKey(): SkyBodyImpostorKey {
    val phaseSun =
        sunDirectionStage?.takeIf {
            kind == SkyBodyKind.PLANET && halfAngleDegrees >= PHASE_MIN_HALF_ANGLE_DEG
        }
    return SkyBodyImpostorKey(
        label = label,
        direction = direction,
        halfAngleDegrees = halfAngleDegrees,
        red = red,
        green = green,
        blue = blue,
        sunDirection = phaseSun,
    )
}
