package com.spacetraveler.locomotion

import com.spacetraveler.math.HorizontalPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * [Holoport]：落点解算 / 夹取 / 死区 / 方位换算。
 *
 * 全部是纯函数 —— 喂一个"地面长什么样"的假采样器就能验，不需要地形、不需要模拟器。
 */
class HoloportTest {

    /** 平地：接触面 0 m，坡度 0。 */
    private fun flatGround(): GroundSampler = GroundSampler {
        GroundSample(contactHeightM = 0.0, slopeDegrees = 0.0, hasTerrain = true)
    }

    private fun aimOf(result: HoloportAimResult): HoloportAim =
        (result as HoloportAimResult.Aim).aim

    @Test
    fun `推杆在死区内不瞄准`() {
        val result =
            Holoport.resolveAim(
                origin = HorizontalPoint.ORIGIN,
                yawRadians = 0f,
                stickMagnitude = Holoport.DEADZONE,
                sampler = flatGround(),
            )
        assertEquals(HoloportAimResult.Idle, result)
    }

    @Test
    fun `推杆非有限值按不瞄准处理`() {
        val result =
            Holoport.resolveAim(
                origin = HorizontalPoint.ORIGIN,
                yawRadians = 0f,
                stickMagnitude = Float.NaN,
                sampler = flatGround(),
            )
        assertEquals(HoloportAimResult.Idle, result)
    }

    @Test
    fun `推满正好走 8 米且在正前方`() {
        val aim =
            aimOf(
                Holoport.resolveAim(
                    origin = HorizontalPoint(1.0, 2.0),
                    yawRadians = 0f,
                    stickMagnitude = 1f,
                    sampler = flatGround(),
                ),
            )
        assertTrue(aim.isUsable)
        assertEquals(8.0, aim.distanceM, 1e-6)
        // yaw = 0 → Stage −Z
        assertEquals(1.0, aim.landing!!.xM, 1e-6)
        assertEquals(2.0 - 8.0, aim.landing!!.zM, 1e-6)
        assertFalse(aim.shortened)
    }

    @Test
    fun `距离按推杆量线性映射`() {
        // 0.5 → 8 × (0.5 − 0.15) / (1 − 0.15) = 3.294…
        assertEquals(3.294117647, Holoport.requestedDistanceM(0.5f), 1e-6)
        assertEquals(0.0, Holoport.requestedDistanceM(Holoport.DEADZONE), 1e-9)
        assertEquals(8.0, Holoport.requestedDistanceM(1f), 1e-6)
    }

    @Test
    fun `方位角 90 度指向负 X`() {
        // 与 PortalPlacement.yawOfForward（atan2(−x, −z)）同一套约定
        val forward = Holoport.forwardOf((Math.PI / 2).toFloat())
        assertEquals(-1.0, forward.xM, 1e-6)
        assertEquals(0.0, forward.zM, 1e-6)
        assertEquals(abs(1.0), forward.lengthM, 1e-6)
    }

    @Test
    fun `前方站不住时落点回退到上一个可走样本并标记缩短`() {
        // 2.0 m 之后坡度 40°：只能走到 1.75 m（0.25 m 步长的最后一个可站样本）
        val sampler = GroundSampler { point ->
            val distance = point.distanceTo(HorizontalPoint.ORIGIN)
            GroundSample(
                contactHeightM = 0.0,
                slopeDegrees = if (distance >= 2.0) 40.0 else 0.0,
                hasTerrain = true,
            )
        }
        val aim =
            aimOf(
                Holoport.resolveAim(
                    origin = HorizontalPoint.ORIGIN,
                    yawRadians = 0f,
                    stickMagnitude = 1f,
                    sampler = sampler,
                ),
            )
        assertTrue(aim.isUsable)
        assertEquals(HoloportBlock.NONE, aim.block)
        assertEquals(1.75, aim.distanceM, 1e-6)
        assertTrue(aim.shortened)
    }

    @Test
    fun `第一个样本就没有地形时不可用`() {
        val sampler = GroundSampler {
            GroundSample(contactHeightM = 0.0, slopeDegrees = 0.0, hasTerrain = false)
        }
        val aim =
            aimOf(
                Holoport.resolveAim(
                    origin = HorizontalPoint.ORIGIN,
                    yawRadians = 0f,
                    stickMagnitude = 0.6f,
                    sampler = sampler,
                ),
            )
        assertFalse(aim.isUsable)
        assertNull(aim.landing)
        assertEquals(HoloportBlock.NO_TERRAIN, aim.block)
        assertEquals(0.0, aim.distanceM, 1e-9)
    }

    @Test
    fun `第一个样本太陡时不可用`() {
        val sampler = GroundSampler {
            GroundSample(contactHeightM = 0.0, slopeDegrees = 36.0, hasTerrain = true)
        }
        val aim =
            aimOf(
                Holoport.resolveAim(
                    origin = HorizontalPoint.ORIGIN,
                    yawRadians = 0f,
                    stickMagnitude = 0.6f,
                    sampler = sampler,
                ),
            )
        assertFalse(aim.isUsable)
        assertEquals(HoloportBlock.TOO_STEEP, aim.block)
    }

    @Test
    fun `正好 35 度仍然可站`() {
        val sampler = GroundSampler {
            GroundSample(contactHeightM = 0.0, slopeDegrees = 35.0, hasTerrain = true)
        }
        val aim =
            aimOf(
                Holoport.resolveAim(
                    origin = HorizontalPoint.ORIGIN,
                    yawRadians = 0f,
                    stickMagnitude = 1f,
                    sampler = sampler,
                ),
            )
        assertTrue(aim.isUsable)
        assertEquals(8.0, aim.distanceM, 1e-6)
    }

    @Test
    fun `指示弧高度随距离线性增长`() {
        assertEquals(0.30, Holoport.arcHeightOf(0.0), 1e-9)
        assertEquals(0.30 + 0.12 * 8.0, Holoport.arcHeightOf(8.0), 1e-9)
        // 超过上限按上限算（不会被推杆量之外的输入拉长）
        assertEquals(Holoport.arcHeightOf(Holoport.MAX_DISTANCE_M), Holoport.arcHeightOf(50.0), 1e-9)
    }

    @Test
    fun `短推杆的落点不会被 0_25 米步长截短`() {
        // 0.2 的推杆量 → 8 × (0.05/0.85) ≈ 0.47 m，不足两个步长
        val requested = Holoport.requestedDistanceM(0.2f)
        val aim =
            aimOf(
                Holoport.resolveAim(
                    origin = HorizontalPoint.ORIGIN,
                    yawRadians = 0f,
                    stickMagnitude = 0.2f,
                    sampler = flatGround(),
                ),
            )
        assertNotNull(aim.landing)
        assertEquals(requested, aim.distanceM, 1e-6)
        assertFalse(aim.shortened)
    }

    @Test
    fun `推杆量与距离互为逆映射`() {
        for (distance in listOf(0.0, 0.47, 1.0, 3.294, 8.0)) {
            val stick = Holoport.stickMagnitudeFor(distance)
            assertEquals(distance, Holoport.requestedDistanceM(stick), 1e-6)
        }
        // 距离 → 推杆量的两个端点：0 m 正好是死区、8 m 是满杆
        assertEquals(Holoport.DEADZONE, Holoport.stickMagnitudeFor(0.0), 1e-6f)
        assertEquals(1f, Holoport.stickMagnitudeFor(8.0), 1e-6f)
        assertEquals(1f, Holoport.stickMagnitudeFor(50.0), 1e-6f)
    }

    @Test
    fun `前向角与方位角互为逆映射`() {
        for (yawDegrees in listOf(0.0, 45.0, 90.0, 180.0, -135.0)) {
            val yaw = Math.toRadians(yawDegrees).toFloat()
            val forward = Holoport.forwardOf(yaw)
            val recovered = Holoport.yawOf(forward.xM.toFloat(), forward.zM.toFloat())
            // ±π 是同一个方向（atan2 在负零上给 −π），比较**最短夹角**而不是裸值
            val delta =
                Math.abs(
                    Math.atan2(
                        Math.sin((recovered - yaw).toDouble()),
                        Math.cos((recovered - yaw).toDouble()),
                    ),
                )
            assertEquals("yaw=$yawDegrees", 0.0, delta, 1e-5)
        }
        // 退化输入不抛：返回 0（朝正前方）
        assertEquals(0f, Holoport.yawOf(0f, 0f), 0f)
        assertEquals(0f, Holoport.yawOf(Float.NaN, 0f), 0f)
    }

    @Test
    fun `指示弧两端贴地且中点最高`() {
        val landing = HorizontalPoint(0.0, -4.0)
        val points = Holoport.arcPoints(landing, landingHeightM = 0.0, apexHeightM = 0.78)
        assertEquals(Holoport.ARC_SEGMENTS + 1, points.size)
        // 起点：水平偏移 0 + 高度 0
        assertEquals(0.0, points.first().offsetM.lengthM, 1e-9)
        assertEquals(0.0, points.first().heightM, 1e-9)
        // 终点：落在落点上、高度 0（不悬空）
        assertEquals(4.0, points.last().offsetM.lengthM, 1e-6)
        assertEquals(0.0, points.last().heightM, 1e-9)
        // 线段中点最高（抛物线顶点在 s = 0.5）
        val middle = points[points.size / 2]
        assertEquals(0.78, middle.heightM, 1e-6)
        assertTrue(points.all { it.heightM >= -1e-9 })
    }

    @Test
    fun `落点比起点高时弧的终点跟着抬高`() {
        val points =
            Holoport.arcPoints(
                landingOffsetM = HorizontalPoint(0.0, -2.0),
                landingHeightM = 0.6,
                apexHeightM = 0.54,
            )
        assertEquals(0.6, points.last().heightM, 1e-9)
        // 中点是"直线中点 + 弧高"，不是单纯的弧高
        assertEquals(0.3 + 0.54, points[points.size / 2].heightM, 1e-6)
    }

    @Test
    fun `弧高为负或非有限时按 0 处理`() {
        val points = Holoport.arcPoints(HorizontalPoint(0.0, -1.0), 0.0, Double.NaN)
        assertTrue(points.all { it.heightM == 0.0 })
    }
}
