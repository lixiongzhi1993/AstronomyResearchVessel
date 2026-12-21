package com.spacetraveler.musicbox

import com.spacetraveler.math.Vec3
import com.spacetraveler.musicbox.orbit.CenterFollower
import com.spacetraveler.musicbox.orbit.OrbitKinematics
import com.spacetraveler.musicbox.orbit.OrbitQuantizer
import com.spacetraveler.musicbox.orbit.OrbitSlots
import com.spacetraveler.musicbox.playback.PlaybackBell
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI

/**
 * 轨道与铃铛几何：槽位半径、1° 量化、跟随运动学、纬度带与经度比例。
 */
class MusicBoxOrbitTest {

    @Test
    fun `十二个槽位 - 20cm 起 每级 11cm 最外 1_41m`() {
        assertEquals(12, OrbitSlots.SLOT_COUNT)
        assertEquals(0.20f, OrbitSlots.radiusOf(0), 1e-4f)
        assertEquals(0.31f, OrbitSlots.radiusOf(1), 1e-4f)
        assertEquals(1.41f, OrbitSlots.radiusOf(11), 1e-4f)
        assertEquals(1.52f, OrbitSlots.BOUNDARY_RADIUS_M, 1e-4f)
    }

    @Test
    fun `最近槽位吸附 - 松手半径落到最近的离散级`() {
        assertEquals(0, OrbitSlots.nearestSlot(0.19f))
        assertEquals(1, OrbitSlots.nearestSlot(0.30f))
        assertEquals(11, OrbitSlots.nearestSlot(1.50f))
    }

    @Test
    fun `同一槽位不会被两颗星球占用`() {
        assertEquals(1, OrbitSlots.pickSlot(0.21f, occupied = setOf(0)))
        assertNull("12 条都占了就没有位置", OrbitSlots.pickSlot(0.5f, occupied = (0 until 12).toSet()))
    }

    @Test
    fun `放置吸附 - 落哪一轨只看松手距离 且优先最近的空间轨道`() {
        // 0.20 + 0.11×6 = 0.86：松手在 0.90 m 应该落到第 6 轨
        assertEquals(6, OrbitSlots.pickSlot(0.90f, occupied = emptySet()))
        // 第 6 轨被占时，优先往外找（7 = 0.97）而不是往里（5 = 0.75）
        assertEquals(7, OrbitSlots.pickSlot(0.90f, occupied = setOf(6)))
        // 外圈满了就往里退，不会掉到边界外
        val outerOccupied = (6 until 12).toSet()
        assertEquals(5, OrbitSlots.pickSlot(0.90f, occupied = outerOccupied))
    }

    @Test
    fun `公转速度 - 最内轨 0_15 弧度每秒 且外轨更慢`() {
        assertEquals(0.15f, OrbitKinematics.orbitOmegaRadiansPerSecond(0.20f), 1e-5f)
        // 原值 0.45 rad/s 的 1/3（2026-12-08 需求"降低为当前 1/3"）
        assertEquals(0.45f / 3f, OrbitKinematics.INNERMOST_ORBIT_RAD_PER_SECOND, 1e-6f)
        val outer = OrbitKinematics.orbitOmegaRadiansPerSecond(OrbitSlots.OUTER_RADIUS_M)
        assertTrue("外轨必须比内轨慢，实际 $outer", outer < 0.15f)
        assertTrue("外轨也不该慢到看不出在动，实际 $outer", outer > 0.03f)
    }

    @Test
    fun `放置过渡 - 从松手半径单调缓入到轨道半径 不超调`() {
        val start = 0.95f
        val target = 0.86f
        var previous = start
        var elapsed = 0f
        repeat(60) {
            val radius = OrbitKinematics.placementTransitRadiusM(
                startRadiusM = start,
                targetRadiusM = target,
                elapsedSeconds = elapsed,
            )
            assertTrue("半径必须单调趋近目标，实际 $radius", radius <= previous + 1e-5f)
            assertTrue("不允许越过目标", radius >= target - 1e-5f)
            previous = radius
            elapsed += 1f / 60f
        }
        assertEquals(target, previous, 1e-4f)
        // 起点必须是松手点（放上去不跳）
        assertEquals(start, OrbitKinematics.placementTransitRadiusM(start, target, 0f), 1e-6f)
    }

    @Test
    fun `量化平面 - 同一平面只有一种表示（法线规范到 y 大于等于 0）`() {
        val a = OrbitQuantizer.quantizePlane(Vec3(0.3f, -0.9f, 0.2f))
        val b = OrbitQuantizer.quantizePlane(Vec3(-0.3f, 0.9f, -0.2f))
        assertEquals(a.x, b.x, 1e-5f)
        assertEquals(a.y, b.y, 1e-5f)
        assertEquals(a.z, b.z, 1e-5f)
        assertTrue("法线的 y 分量必须非负", a.y >= 0f)
    }

    @Test
    fun `松手位置决定相位零点 且环上点到圆心距离等于槽位半径`() {
        val release = Vec3(0.35f, 0.05f, 0.1f)
        val plane = OrbitQuantizer.solve(
            relativeToCenterM = release,
            velocityMps = Vec3(0f, 0f, 0.4f),
            slot = 2,
            stableSeed = 1L,
        )
        assertNotNull(plane)
        val startPoint = plane!!.ringPointAt(Vec3.ZERO, 0f)
        assertEquals(OrbitSlots.radiusOf(2), startPoint.length(), 1e-3f)
        // 相位零点 ≈ 松手点方向（量化会有 1° 级偏差，允许 3 cm）
        assertTrue(
            "起点应靠近松手点，实际 ${startPoint.describe()}",
            startPoint.normalized().distanceTo(release.normalized()) < 0.05f,
        )
    }

    @Test
    fun `完全静止时由种子决定方向且方向稳定`() {
        val first = OrbitQuantizer.solve(Vec3(0.4f, 0f, 0f), Vec3.ZERO, 3, 7L)
        val second = OrbitQuantizer.solve(Vec3(0.4f, 0f, 0f), Vec3.ZERO, 3, 7L)
        assertNotNull(first)
        assertEquals(first!!.directionSign, second!!.directionSign, 0f)
        assertTrue(first.directionSign == 1f || first.directionSign == -1f)
    }

    @Test
    fun `跟随器延迟后跟上目标且不超调`() {
        val follower = CenterFollower()
        follower.reset(Vec3.ZERO)
        val target = Vec3(1.2f, 0f, 0f)
        var lastDistance = Float.MAX_VALUE
        var increasedAtAnyPoint = false
        var elapsed = 0f
        repeat(600) {
            val position = follower.advance(1f / 60f, target)
            elapsed += 1f / 60f
            val distance = position.distanceTo(target)
            if (distance > lastDistance + 1e-4f) increasedAtAnyPoint = true
            lastDistance = distance
        }
        assertTrue("跟随器不该越过目标再回头", !increasedAtAnyPoint)
        assertTrue("5 秒内应基本到位，实际还剩 $lastDistance m", lastDistance < 0.02f)
        assertTrue(elapsed > 0f)
    }

    @Test
    fun `十条纬度带 - 赤道两侧对称 带宽 2cm`() {
        assertEquals(10, PlaybackBell.BAND_COUNT)
        for (index in 0 until PlaybackBell.BANDS_PER_HEMISPHERE) {
            val north = PlaybackBell.bandPolarAngle(index)
            val south = PlaybackBell.bandPolarAngle(PlaybackBell.BAND_COUNT - 1 - index)
            assertTrue("北半球带极角应小于 90°", north < PI / 2)
            assertTrue("南半球带极角应大于 90°", south > PI / 2)
            assertEquals(PI.toFloat(), north + south, 1e-4f)
        }
        // 带中心到赤道的弧长：band0 = 最北（离赤道最远 9 cm），band9 = 最南（同样 9 cm）
        assertEquals(0.09f, PlaybackBell.bandArcFromEquatorM(0), 1e-4f)
        assertEquals(0.07f, PlaybackBell.bandArcFromEquatorM(1), 1e-4f)
        assertEquals(0.01f, PlaybackBell.bandArcFromEquatorM(4), 1e-4f)
        assertEquals(0.01f, PlaybackBell.bandArcFromEquatorM(5), 1e-4f)
        assertEquals(0.09f, PlaybackBell.bandArcFromEquatorM(9), 1e-4f)
        // 球面带几何按**极角**生成，所以 2 cm 弧宽必须换算成角宽：0.02 / 0.10 = 0.2 rad。
        // 这一项掉了，带上文字会变成 2 cm 之外那条"错宽度"的带（BUG-0364 的同族形态）。
        assertEquals(0.2f, PlaybackBell.bandWidthRadians(), 1e-4f)
    }

    @Test
    fun `经度换算播放比例 - 0 度为 0 180 度为 0_5 359 度接近 1`() {
        assertEquals(0f, PlaybackBell.seekFraction(0f), 1e-5f)
        assertEquals(0.5f, PlaybackBell.seekFraction(PI.toFloat()), 1e-4f)
        assertEquals(0.9972f, PlaybackBell.seekFraction(PlaybackBell.degreesToRadians(359f)), 1e-3f)
    }

    @Test
    fun `纬度反解回原带`() {
        for (band in 0 until PlaybackBell.BAND_COUNT) {
            val polar = PlaybackBell.bandPolarAngle(band)
            val latitude = (PI / 2).toFloat() - polar
            assertEquals(band, PlaybackBell.bandIndexAtLatitude(latitude))
        }
    }

    @Test
    fun `铃铛缩放 - 铃口 2cm 对应 0_1631 倍`() {
        assertEquals(0.020f, PlaybackBell.RIM_DIAMETER_M, 1e-6f)
        assertEquals(0.1631f, PlaybackBell.SCALE, 1e-3f)
        // 铃口缩小后必须明显小于 20 cm 的天体
        assertTrue(PlaybackBell.RIM_DIAMETER_M < PlaybackBell.BODY_RADIUS_M)
    }

    @Test
    fun `捏起判定 - 低于 10mm 吸附 高于 10mm 才能拿起`() {
        val resting = PlaybackBell.restingCenterDistance()
        assertTrue(!PlaybackBell.isPickedUp(resting))
        assertTrue(PlaybackBell.isPickedUp(PlaybackBell.BODY_RADIUS_M + PlaybackBell.PICK_GAP_M + 0.001f))
    }

    @Test
    fun `自转轴 - 只绕北极 +Y 转 北极不会甩到侧面`() {
        // 回归：2026-12-08 用户报「自转方向不对，北极应该始终朝上」。
        // 当时写成了绕 X 的四元数 `Quat(sin, 0, 0, cos)`，北极被甩到正前方。
        for (degrees in listOf(0f, 30f, 90f, 180f, 355f)) {
            val radians = (degrees * PI / 180.0).toFloat()
            val q = OrbitKinematics.spinQuaternion(radians)
            assertEquals("x 必须是 0（绕 Y 转）$degrees°", 0f, q[0], 1e-6f)
            assertEquals("z 必须是 0（绕 Y 转）$degrees°", 0f, q[2], 1e-6f)
            // 绕 Y 的四元数：y = sin(θ/2)、w = cos(θ/2)，且是单位四元数
            assertEquals(kotlin.math.sin(radians / 2f), q[1], 1e-5f)
            assertEquals(kotlin.math.cos(radians / 2f), q[3], 1e-5f)
            assertEquals(1f, q[1] * q[1] + q[3] * q[3], 1e-5f)
        }
        // 北极 (+Y) 在绕 Y 的旋转下是不动点：叉乘前两分量恒为 0 就是这个结论的代数形式
        val quarter = OrbitKinematics.spinQuaternion((PI / 2).toFloat())
        assertEquals(0f, quarter[0], 1e-6f)
        assertEquals(0f, quarter[2], 1e-6f)
    }
}
