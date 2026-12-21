package com.spacetraveler.surface

import com.spacetraveler.math.Vec3
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * 干扰范围**逃逸圈**的纯几何（无 SDK、无渲染）。
 *
 * ## 画的是什么
 *
 * 以「背离最近天体」的方向为轴、半角 = [SurfaceProximity.ESCAPE_CONE_HALF_ANGLE_RAD] 的
 * 天球圆。锥内允许升档，所以这条圈就是"现在可以把船头对准哪里起飞"的边界。
 *
 * ## 为什么是虚线
 *
 * 虚线读作"辅助线 / 边界"，实线读作"实体轨道" —— 视觉语言不能混：
 * 行星轨道弧用细黄实线（ED 风格），干扰范围用黄虚线（本文件）。
 * 采样按 `dashSegments 开 / gapSegments 关` 生成，不按弧长自适应：
 * 固定段数在任何角径下都不会因为浮点累积而"最后一段特别长"。
 */
object EscapeConeGuide {

    /** 整圈采样段数。128 段 @ 30° 半角时每段约 1.4°，2 段一组 ≈ 2.8° 的短划。 */
    const val SEGMENTS = 128

    /** 一段虚线连续占几段采样。 */
    const val DASH_SEGMENTS = 2

    /** 两段虚线之间空几段采样。 */
    const val GAP_SEGMENTS = 2

    /**
     * 生成一条虚线圆的方向采样（只含"实"的部分）。
     *
     * @param axis 圆轴（单位方向，天球坐标）；退化时退回 [Vec3.FORWARD]
     * @param halfAngleDegrees 圆的角半径（度）
     * @param segments 整圈段数（至少 8）
     * @return 实线段上的方向列表（顺序沿圆周）
     */
    fun dashedRingDirections(
        axis: Vec3,
        halfAngleDegrees: Float,
        segments: Int = SEGMENTS,
    ): List<Vec3> {
        val count = segments.coerceAtLeast(8)
        val forward =
            axis.normalized().let {
                if (it.lengthSquared() < 0.5f) Vec3.FORWARD else it
            }
        val right =
            Vec3.cross(Vec3.UP, forward).normalized().let {
                if (it.lengthSquared() < 0.5f) {
                    Vec3.cross(Vec3(1f, 0f, 0f), forward).normalized()
                } else {
                    it
                }
            }
        val up = Vec3.cross(forward, right).normalized()
        val offsetRad = Math.toRadians(halfAngleDegrees.toDouble()).toFloat()
        val cosO = cos(offsetRad)
        val sinO = sin(offsetRad)
        val period = DASH_SEGMENTS + GAP_SEGMENTS
        val out = ArrayList<Vec3>(count)
        for (i in 0 until count) {
            if (i % period >= DASH_SEGMENTS) continue
            val azimuth = (i.toFloat() / count) * (PI * 2.0).toFloat()
            out.add(
                ((forward * cosO) +
                    (right * (sinO * cos(azimuth))) +
                    (up * (sinO * sin(azimuth)))).normalized(),
            )
        }
        return out
    }

    /** 虚线圆上的实线段数（给 HUD / 日志读）。 */
    fun dashCount(segments: Int = SEGMENTS): Int =
        (segments.coerceAtLeast(8) / (DASH_SEGMENTS + GAP_SEGMENTS)) * DASH_SEGMENTS}
