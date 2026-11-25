package com.spacetraveler.avatar

import com.spacetraveler.math.LinearRgb

/**
 * 随身光的**贴地光池**几何（纯 Kotlin，无 SDK 类型，可 JVM 单测）。
 *
 * ## 为什么需要它（而不是只用点光源）
 *
 * 地表地形块用的是**自写着色器图**（`terrainChunk.glsl`）：光照在片元里按
 * "环境常数 + Lambert(主星) + 地平线阴影"自己算，**不采样场景里的光源**。
 * 平台的 `PointLightComponent` 只对会受光的材质（`PhysicallyBasedMaterial`）生效，
 * 所以点光源照不亮脚下的地（2026-11-24 模拟器 A/B 实测：强度 0 与 2000 的整帧差 **0 像素**）。
 *
 * 要在"地形不吃光"的前提下满足"角色自带隐形光源照亮四周"，只剩两条路：
 * 1. 改地形着色器加一个随身光端口（要回 Spatial Editor 重打 bundle，`gpu-dual-path` 的成本）；
 * 2. 在脚下贴一层**加色光池**网格（本类），亮度按半径平滑衰减。
 *
 * 本类走第 2 条：改一行就能重装验证，且与地形材质解耦（顶点色路径 / 片元路径都有效）。
 * 代价写清楚：它只增亮**地面**，不会像真光源那样随法线变化；船体与形象的受光仍由
 * [AvatarLamp] 的点光源负责。
 *
 * ## 几何
 *
 * 以形象脚下为中心的一张**环扇形**（中心 1 点 + [RINGS] 圈 × [SEGMENTS] 段），
 * 每个顶点的亮度由 [brightnessAt] 按半径给出，中心最亮、边缘为 0（加法混合下即"不增亮"）。
 * 顶点的 Y 由**调用方按地形高度填**（适配层做），本类只给水平偏移与亮度。
 *
 * ## 坐标与单位
 *
 * - 偏移：米，相对光池中心（Stage 水平面：X 向右、Z 向后）。
 * - 亮度：0–1 的线性光权重，适配层乘到顶点色上。
 */
object AvatarLampGlow {

    /**
     * 光池半径（米）。
     *
     * 6 m：与 [AvatarLamp.ATTENUATION_RADIUS_M]（8 m）同量级但更小 ——
     * 点光源的衰减在半径处归零，光池若比它更大，画面会先出现"没有光源的一圈亮"。
     * 贴地视角下 6 m 已经能覆盖视野下缘，再大就是"整片地都亮"，与"降低地面反光"相反。
     */
    const val RADIUS_M: Float = 6f

    /** 径向圆环数（不含中心点）：5 圈 × 32 段 = 160 个顶点，够平滑且重建只要约 3 ms。 */
    const val RINGS: Int = 5

    /** 每圈的分段数：6 m 半径下每段约 1.2 m，加法渐变的边缘看不出折线。 */
    const val SEGMENTS: Int = 32

    /**
     * 光池抬离地面的高度（米）。
     *
     * 5 cm：地形是"高度场三角化"，顶点之间比解析高度面低几厘米是正常的；
     * 贴得太近会被地形面咬出锯齿，抬太高又会在地面起伏处"浮起来"。
     */
    const val GROUND_OFFSET_M: Float = 0.05f

    /**
     * 重建几何的水平位移阈值（米）。
     *
     * 0.5 m：光池随形象移动是"贴着走"的观感，位移超过半米才按新位置重采地面高度；
     * 阈值太小会每帧触发 `replaceWithMeshModel`（约 3 ms/百顶点）从而挤压主线程。
     */
    const val REBUILD_STEP_M: Double = 0.5

    /** 亮度变化的写入阈值（0–1）：低于它不重建顶点色（避免逐帧重传）。 */
    const val BRIGHTNESS_EPSILON: Float = 0.02f

    /**
     * 最大增亮系数（0–1，线性光）。
     *
     * 0.30：光池中心把地面**加亮约 30%**。这比"把全局地面反弹从 0.40 抬到 1.0"温和得多，
     * 但足以看出"人站在这里"；模拟器 A/B 的像素判据见修改报告。
     */
    const val GLOW_GAIN: Float = 0.30f

    /**
     * 强度相对默认值的上限倍数。
     *
     * = `MAX_INTENSITY / DEFAULT_INTENSITY` = 2000 / 800 = **2.5**：更强的请求会先被
     * [AvatarLamp.clampIntensity] 夹到 2000 lm，所以光环再大也没有意义。
     * 默认强度下倍数是 1（光池中心加亮 [GLOW_GAIN]），扫到上限时加亮 2.5 × [GLOW_GAIN]。
     */
    const val MAX_INTENSITY_MULTIPLE: Float = 2.5f

    /** 光池颜色（线性光）：与 [AvatarLamp.COLOR] 同一族的暖白（3400 K 左右）。 */
    val TINT: LinearRgb = AvatarLamp.COLOR

    /**
     * 一个光池顶点。
     *
     * @param offsetXM 相对光池中心的 X 偏移（米，Stage）
     * @param offsetZM 相对光池中心的 Z 偏移（米，Stage）
     * @param brightness 该点的亮度权重（0–1，中心 1、边缘 0）
     */
    data class Sample(val offsetXM: Float, val offsetZM: Float, val brightness: Float)

    /**
     * 环扇形的全部顶点（**固定顺序**，适配层按同一顺序重建网格）。
     *
     * 顺序：先中心 1 点，再第 1 圈（内 → 外）、每圈从角度 0 开始按 [SEGMENTS] 段逆时针。
     * 顶点数固定为 `1 + RINGS × SEGMENTS`，所以适配层可以复用同一个 `MeshResource`。
     */
    fun samples(): List<Sample> {
        val result = ArrayList<Sample>(1 + RINGS * SEGMENTS)
        result.add(Sample(offsetXM = 0f, offsetZM = 0f, brightness = brightnessAt(0f)))
        for (ring in 1..RINGS) {
            val radiusM = RADIUS_M * ring.toFloat() / RINGS
            val brightness = brightnessAt(radiusM)
            for (segment in 0 until SEGMENTS) {
                val angle = 2.0 * Math.PI * segment / SEGMENTS
                result.add(
                    Sample(
                        offsetXM = (radiusM * kotlin.math.cos(angle)).toFloat(),
                        offsetZM = (radiusM * kotlin.math.sin(angle)).toFloat(),
                        brightness = brightness,
                    ),
                )
            }
        }
        return result
    }

    /**
     * 三角索引（与 [samples] 的顺序一一对应）。
     *
     * 中心点与第 1 圈之间是三角扇；其余圈之间是四边形拆两个三角形。
     * 绕向统一为"从 +Y 看逆时针"（材质 `culling = NONE`，绕向不影响可见性，
     * 但保持统一便于将来打开背面剔除）。
     */
    fun indices(): List<Int> {
        val result = ArrayList<Int>(SEGMENTS * 3 + (RINGS - 1) * SEGMENTS * 6)
        val firstRingStart = 1
        // 中心 → 第 1 圈
        for (segment in 0 until SEGMENTS) {
            val a = firstRingStart + segment
            val b = firstRingStart + (segment + 1) % SEGMENTS
            result.add(0)
            result.add(a)
            result.add(b)
        }
        // 第 n 圈 → 第 n+1 圈
        for (ring in 0 until RINGS - 1) {
            val innerStart = firstRingStart + ring * SEGMENTS
            val outerStart = innerStart + SEGMENTS
            for (segment in 0 until SEGMENTS) {
                val next = (segment + 1) % SEGMENTS
                val innerA = innerStart + segment
                val innerB = innerStart + next
                val outerA = outerStart + segment
                val outerB = outerStart + next
                result.add(innerA)
                result.add(outerA)
                result.add(outerB)
                result.add(innerA)
                result.add(outerB)
                result.add(innerB)
            }
        }
        return result
    }

    /**
     * 半径 [distanceM] 处的亮度权重（0–1）：中心 1，[radiusM] 处 0。
     *
     * 用 smoothstep（`t²(3−2t)`，`t = 1 − d/R`）而不是线性：线性衰减在边缘有一道可见的
     * "亮圈边界"，smoothstep 在两端导数都为 0，接缝看不出来。
     *
     * @param distanceM 到光池中心的水平距离（米）；负数按 0 处理
     * @param radiusM 光池半径（米），必须 > 0
     */
    fun brightnessAt(distanceM: Float, radiusM: Float = RADIUS_M): Float {
        if (!distanceM.isFinite() || !radiusM.isFinite() || radiusM <= 0f) return 0f
        val t = (1f - distanceM.coerceAtLeast(0f) / radiusM).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /**
     * 由开关与强度得到**顶点色的最大增亮**（0–1）。
     *
     * @param enabled 随身光开关（`avatar lamp off` 时为 false）
     * @param intensity 点光源强度（流明，与 [AvatarLamp] 同一个数）
     * @return 0（关灯）到 `GLOW_GAIN × MAX_INTENSITY_MULTIPLE`；默认强度下就是 [GLOW_GAIN]
     */
    fun brightnessOf(enabled: Boolean, intensity: Float): Float {
        if (!enabled) return 0f
        val clamped = AvatarLamp.clampIntensity(intensity)
        if (clamped <= AvatarLamp.MIN_INTENSITY) return 0f
        val multiple = (clamped / AvatarLamp.DEFAULT_INTENSITY).coerceAtMost(MAX_INTENSITY_MULTIPLE)
        return GLOW_GAIN * multiple
    }
}
