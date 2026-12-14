package com.spacetraveler.horizon

import com.spacetraveler.math.Vec3
import com.spacetraveler.planet.BodyScale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin

/**
 * 世界视界三条推论的锁：包络数值、圈角半径、限速梯度、退巡航边界。
 *
 * 这些量都没有"报错"形态 —— 算错了只表现为"圈画在天体轮廓外一点点"、
 * "贴地还能飞 20 km/s"或"进界了却没退巡航"，在模拟器上很难复盘，所以在这里钉住。
 */
class WorldHorizonTest {

    /** 地球量级的包络（半径 6371 km、1 g）。 */
    private val earth = WorldHorizon.envelopeOf(BodyScale.EARTH_RADIUS_M, 1.0)

    @Test
    fun `地球大气层高度是卡门线量级`() {
        // 12 × 7.3 km ≈ 88 km：这条是"公式有没有写反"的唯一自证（卡门线 100 km 同量级）
        assertEquals(88_000.0, earth.atmosphereHeightM, 2_000.0)
        assertEquals("视界 = 大气 × 1.2", 1.2 * earth.atmosphereHeightM, earth.horizonAltitudeM, 1e-6)
        assertEquals(
            "视界半径 = 地表 + 视界高度",
            BodyScale.EARTH_RADIUS_M + earth.horizonAltitudeM,
            earth.horizonRadiusM,
            1e-6,
        )
    }

    @Test
    fun `大气层高度被夹在半径的 0_2 到 2 百分比之间`() {
        // 无重力小行星：12 个标高会发散，必须被上限挡住
        val asteroid = WorldHorizon.envelopeOf(1_000.0, 0.0005)
        assertEquals(1_000.0 * WorldHorizon.ATMOSPHERE_MAX_RADIUS_RATIO, asteroid.atmosphereHeightM, 1e-9)
        // 气巨（重力大、标高小）：必须被下限抬起，否则视界线带薄到看不见
        val giant = WorldHorizon.envelopeOf(70_000_000.0, 2.53)
        assertEquals(70_000_000.0 * WorldHorizon.ATMOSPHERE_MIN_RADIUS_RATIO, giant.atmosphereHeightM, 1e-6)
    }

    @Test
    fun `视界圈是视界球的轮廓_永远贴在本体临边外侧`() {
        // 2026-11-19 手绘口径：圈画在 R_horizon = R + 1.2·H_atm 这层球面的**轮廓**上，
        // 角半径 = asin(R_horizon/d)。本体临边是 asin(R/d)，两者同心、圈恒在外侧。
        val surfaceRadius = BodyScale.EARTH_RADIUS_M
        val horizon = earth.horizonRadiusM

        // 一眼能看出是一圈线的距离：d = 2·R_horizon ⇒ 圈 30.00°、本体 29.46°，差 0.54°
        val ringAtDouble = WorldHorizon.ringHalfAngleDegrees(horizon, horizon * 2.0)
        assertEquals("asin(1/2) = 30°", 30f, ringAtDouble, 1e-3f)
        val limbAtDouble = Math.toDegrees(asin(surfaceRadius / (horizon * 2.0))).toFloat()
        assertEquals("本体临边 29.46°", 29.46f, limbAtDouble, 0.02f)
        val gapDegrees = ringAtDouble - limbAtDouble
        assertEquals("圈比本体大 0.54°", 0.54f, gapDegrees, 0.02f)
        // 2K 舷窗约 20 px/deg ⇒ 约 11 px：这是 BUG-0146 缺的那条判据（"画出来"≠"看得见"）
        assertTrue("角差在 2K 舷窗上必须 ≥ 8 px（实际 ${gapDegrees * 20f} px）", gapDegrees * 20f >= 8f)

        // 任何距离（眼在壳外）圈都在本体临边之外，且相对差 ≈ R_h/R − 1 = 1.66%
        listOf(horizon * 1.01, horizon * 1.5, horizon * 3.0, horizon * 10.0, horizon * 100.0).forEach { distance ->
            val ring = WorldHorizon.ringHalfAngleDegrees(horizon, distance)
            val limb = Math.toDegrees(asin(surfaceRadius / distance)).toFloat()
            assertTrue("d=${distance / 1000.0} km：圈 $ring° 必须在本体临边 $limb° 之外", ring > limb)
        }
        val nearRatio = WorldHorizon.ringHalfAngleDegrees(horizon, horizon * 3.0) /
            Math.toDegrees(asin(surfaceRadius / (horizon * 3.0))).toFloat()
        assertEquals("近处相对差 ≈ R_h/R = 1.0166", 1.0166f, nearRatio, 0.004f)
    }

    @Test
    fun `眼在视界球内时不画圈_飞出壳面才画`() {
        // "表面世界看不到这条线"的判据：贴地时眼在视界球**内部**，看到的是壳的内壁，
        // 没有"边"可画 —— 不是靠地面遮挡，也不是靠高度阈值。
        val horizon = earth.horizonRadiusM
        assertFalse("贴地：眼在壳内", WorldHorizon.eyeOutsideHorizonShell(horizon, BodyScale.EARTH_RADIUS_M))
        assertFalse(
            "50 km 高空（大气层内）仍在壳内",
            WorldHorizon.eyeOutsideHorizonShell(horizon, BodyScale.EARTH_RADIUS_M + 50_000.0),
        )
        assertFalse("正好在壳面上：还不算出去", WorldHorizon.eyeOutsideHorizonShell(horizon, horizon))
        assertTrue("刚出壳 1 m 就该画（此时 θ ≈ 90°，圈就是地平线）", WorldHorizon.eyeOutsideHorizonShell(horizon, horizon + 1.0))
        assertTrue(
            "300 km 太空：在壳外",
            WorldHorizon.eyeOutsideHorizonShell(horizon, BodyScale.EARTH_RADIUS_M + 300_000.0),
        )

        // 壳内的角半径是钳到 90° 的（数值上），但上面这道闸保证它不会被画出来
        assertEquals(
            "壳内钳到 90°",
            90f,
            WorldHorizon.ringHalfAngleDegrees(horizon, BodyScale.EARTH_RADIUS_M),
            1e-3f,
        )
    }

    @Test
    fun `视界圈随距离单调变小_从 90 度收到天体轮廓`() {
        val horizon = earth.horizonRadiusM
        // 刚出壳：90°（圈就是地平线）
        assertEquals(
            "刚出壳 θ = 90°",
            90f,
            WorldHorizon.ringHalfAngleDegrees(horizon, horizon * 1.0000001),
            0.05f,
        )
        val samples = (1..20).map { index ->
            WorldHorizon.ringHalfAngleDegrees(horizon, horizon * (1.0 + index * 0.5))
        }
        samples.zipWithNext().forEach { (near, far) ->
            assertTrue("越远圈越小：$near° → $far°", far < near)
        }
        samples.forEach { angle -> assertTrue("永远在 (0, 90]：$angle°", angle in 0f..90f) }
    }

    @Test
    fun `圈角半径小于半度时不画`() {
        // 2026-11-19 晚：判据从"离地高度 ≤ 视界高度"改成"整圈在天上够大"。
        // 半度 ≈ 舷窗上 10 px；比这更小的圈与天体 impostor 无法区分，画了就是噪点。
        val min = WorldHorizon.MIN_RING_HALF_ANGLE_DEG
        assertFalse("0.49° 太小学", WorldHorizon.shouldDrawRing(min * 0.98f, wasVisible = false))
        assertTrue("0.51° 该画", WorldHorizon.shouldDrawRing(min * 1.02f, wasVisible = false))
        assertTrue(
            "已经画着的圈在 0.46° 保留（10% 滞回）",
            WorldHorizon.shouldDrawRing(min * 0.92f, wasVisible = true),
        )
        assertFalse(
            "跌到 0.44° 必须收线",
            WorldHorizon.shouldDrawRing(min * 0.88f, wasVisible = true),
        )
        assertFalse("0 度不画", WorldHorizon.shouldDrawRing(0f, wasVisible = true))
        assertFalse("NaN 不画", WorldHorizon.shouldDrawRing(Float.NaN, wasVisible = true))
    }

    @Test
    fun `限速从贴地 1 米每秒升到外沿 30 公里每秒`() {
        val horizon = earth.horizonAltitudeM
        assertEquals(
            "贴地 = 1 m/s（2026-12-14 需求 5）",
            WorldHorizon.SURFACE_SPEED_CAP_KM_PER_SECOND,
            WorldHorizon.speedCapKmPerSecond(0.0, horizon),
            1e-12,
        )
        assertEquals("边界：10 m 仍是 1 m/s", 1.0 / 1000.0, WorldHorizon.speedCapKmPerSecond(10.0, horizon), 1e-9)
        assertEquals(
            "外沿 = 30 km/s",
            WorldHorizon.SHELL_SPEED_CAP_KM_PER_SECOND,
            WorldHorizon.speedCapKmPerSecond(horizon * WorldHorizon.CAP_OUTER_RATIO, horizon),
            1e-6,
        )
        assertEquals(
            "外沿之外不限速",
            Double.POSITIVE_INFINITY,
            WorldHorizon.speedCapKmPerSecond(horizon * 1.5, horizon),
            0.0,
        )
    }

    @Test
    fun `十米以下恒为 1 米每秒（精细着陆带）`() {
        // 需求原文「最小速度可以限制到 1 m/s（距离地面 10 米左右时）」：
        // 停靠 5 m / 调试 land 5 都落在这一带，这一带不允许出现"一推杆就 50 m/s"。
        val horizon = earth.horizonAltitudeM
        listOf(0.0, 0.5, 2.0, 5.0, 9.9, WorldHorizon.FINE_CONTROL_ALTITUDE_M).forEach { altitude ->
            assertEquals(
                "h = $altitude m 必须恒为 1 m/s",
                1.0 / 1000.0,
                WorldHorizon.speedCapKmPerSecond(altitude, horizon),
                1e-9,
            )
        }
        // 刚过精细带：仍然只比 1 m/s 大一点点（连续，不跳变）
        val justAbove = WorldHorizon.speedCapKmPerSecond(WorldHorizon.FINE_CONTROL_ALTITUDE_M + 0.5, horizon)
        assertTrue("10.5 m 不能跳到几十 m/s（实际 $justAbove km/s）", justAbove < 0.01)
    }

    @Test
    fun `限速随高度单调递增`() {
        val horizon = earth.horizonAltitudeM
        val samples = (0..20).map { index -> WorldHorizon.speedCapKmPerSecond(horizon * index / 20.0, horizon) }
        samples.zipWithNext().forEach { (lower, higher) ->
            assertTrue("高度越高上限不能更低：$lower → $higher", higher >= lower)
        }
        // 视界高度处已经"大幅降低"：不到外沿上限的一半
        val atShell = WorldHorizon.speedCapKmPerSecond(horizon, horizon)
        assertTrue("视界处必须明显低于 30 km/s（实际 $atShell）", atShell < 25.0)
        assertTrue("但又要远高于贴地（实际 $atShell）", atShell > 10.0)
    }

    @Test
    fun `每帧位移小于最细地形特征`() {
        // 贴地 1 m/s @ 60 Hz = 1.7 cm < 1.8 m 最细几何波长（见 TerrainHeightField）
        val perFrame = WorldHorizon.SURFACE_SPEED_CAP_KM_PER_SECOND * 1000.0 / 60.0
        assertTrue("贴地每帧 $perFrame m", perFrame < 1.8)
        // 视界处 30 km/s @ 60 Hz = 500 m，16 点扫掠的间隔 31 m
        val shellStep = WorldHorizon.SHELL_SPEED_CAP_KM_PER_SECOND * 1000.0 / 60.0
        assertTrue("视界处每帧 $shellStep m，扫掠间隔 ${shellStep / 16} m", shellStep / 16 < 2_000)
    }

    @Test
    fun `退巡航边界与限速外沿同一个数`() {
        val horizon = earth.horizonAltitudeM
        val boundary = horizon * WorldHorizon.CAP_OUTER_RATIO
        assertTrue(WorldHorizon.forcesSublevelAt(boundary * 0.999, horizon))
        assertFalse(WorldHorizon.forcesSublevelAt(boundary * 1.001, horizon))
        assertEquals(
            "边界上的限速必须正好是外沿值（两条规则不能各算各的）",
            WorldHorizon.SHELL_SPEED_CAP_KM_PER_SECOND,
            WorldHorizon.speedCapKmPerSecond(boundary, horizon),
            1e-6,
        )
    }

    @Test
    fun `退化输入不产生 NaN 或除零`() {
        assertEquals(Double.POSITIVE_INFINITY, WorldHorizon.speedCapKmPerSecond(0.0, 0.0), 0.0)
        assertFalse(WorldHorizon.forcesSublevelAt(0.0, 0.0))
        assertEquals(0f, WorldHorizon.ringHalfAngleDegrees(0.0, 1.0), 0f)
        assertEquals("非有限距离不能变成 NaN", 0f, WorldHorizon.ringHalfAngleDegrees(1.0, Double.NaN), 0f)
        assertEquals("非有限视界半径不能变成 NaN", 0f, WorldHorizon.ringHalfAngleDegrees(Double.NaN, 1e6), 0f)
        val degenerate = WorldHorizon.solidRingDirections(Vec3.ZERO, 30f, 32)
        assertEquals(32, degenerate.size)
        degenerate.forEach { direction ->
            assertTrue("不能出现 NaN", direction.x.isFinite() && direction.y.isFinite() && direction.z.isFinite())
        }
    }

    @Test
    fun `实线环每个采样点都落在给定角半径上`() {
        val axis = Vec3(0.2f, -0.3f, 0.93f).normalized()
        val halfAngle = 45f
        val directions = WorldHorizon.solidRingDirections(axis, halfAngle, segments = 64)
        assertEquals(64, directions.size)
        directions.forEach { direction ->
            assertEquals(1f, direction.length(), 1e-3f)
            val dot = Vec3.dot(axis, direction).coerceIn(-1f, 1f)
            assertEquals(halfAngle, Math.toDegrees(acos(dot.toDouble())).toFloat(), 1e-3f)
        }
    }

    @Test
    fun `实线环的采样方向不重复首点`() {
        // 2026-11-19 起视界圈改画细线：`solidRingDirections` 不补闭合段，
        // 补段由 `universe.createClosedSkyLineMeshModel` 负责。这条锁说明分工，防止
        // 两边都补（会多出一段重叠）或两边都不补（环上留缺口）。
        val directions = WorldHorizon.solidRingDirections(Vec3(0f, 1f, 0f), 90f, segments = 128)
        assertEquals(128, directions.size)
        assertTrue(
            "首尾必须是不同方向（差 360/128 = 2.81°）",
            Vec3.dot(directions.first(), directions.last()) < 0.999999f,
        )
    }
}
