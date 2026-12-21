package com.spacetraveler.telescope

import com.spacetraveler.math.DoubleVec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 目镜像面**沿孔轴跟随相机**的纯函数锁（2026-12-03 用户：进筒后屏幕在相机后方）。
 *
 * 锁的是三段行为：远离时不动、贴近时保持跟随间隙、越过筒底时停在筒底。
 * 同时锁住"横向门槛"：头从孔外侧掠过时像面不许被拖到眼前。
 */
class TelescopeEyepiecePlaneTest {

    private val rest = TelescopeEyepiecePlane.REST_OFFSET_Y_M
    private val bottom = TelescopeEyepiecePlane.DEEPEST_OFFSET_Y_M

    private fun eye(y: Double, x: Double = 0.0, z: Double = 0.0) = DoubleVec3(x, y, z)

    @Test
    fun `没有眼位时停在静止位置`() {
        assertEquals(rest, TelescopeEyepiecePlane.offsetY(null), 0.0)
        assertNull(TelescopeEyepiecePlane.eyeDepthBelowRestM(null))
    }

    @Test
    fun `眼睛远离时位置不变`() {
        // 眼杯顶上方"一个间隙 + 1 mm"就是跟随的门槛：再高一点都算"远"
        val justFar = TelescopeEyepiecePlane.EYE_GAP_M + 0.001
        for (height in listOf(justFar, 0.10, 1.0)) {
            assertEquals(rest, TelescopeEyepiecePlane.offsetY(eye(height)), 0.0)
        }
    }

    @Test
    fun `眼睛刚好在静止像面外一个间隙时不跟随`() {
        val justOutside = rest + TelescopeEyepiecePlane.EYE_GAP_M
        assertEquals(rest, TelescopeEyepiecePlane.offsetY(eye(justOutside)), 1e-12)
        // 再近 1 mm 就开始跟随（连续，不跳变）
        val closer = justOutside - 0.001
        val offset = TelescopeEyepiecePlane.offsetY(eye(closer))
        assertTrue("必须开始跟随", offset < rest)
        assertEquals(TelescopeEyepiecePlane.EYE_GAP_M, closer - offset, 1e-12)
    }

    @Test
    fun `眼睛贴到孔口时像面让到相机前一个间隙`() {
        // 孔口在锚点本地 y = -2 mm
        val offset = TelescopeEyepiecePlane.offsetY(eye(-TelescopeEyepiecePlane.ANCHOR_ABOVE_RIM_M))
        assertEquals(
            -TelescopeEyepiecePlane.ANCHOR_ABOVE_RIM_M - TelescopeEyepiecePlane.EYE_GAP_M,
            offset,
            1e-12,
        )
        assertEquals(
            TelescopeEyepiecePlane.EYE_GAP_M,
            -TelescopeEyepiecePlane.ANCHOR_ABOVE_RIM_M - offset,
            1e-12,
        )
    }

    @Test
    fun `跟随过程中间隙恒定`() {
        var previous = Double.POSITIVE_INFINITY
        var sample = TelescopeEyepiecePlane.REST_OFFSET_Y_M
        // 跟随区间：从静止像面外 5 mm 到"眼睛到达筒底上方 5 mm"（再往下就贴到筒底了）
        val lastTracked = TelescopeEyepiecePlane.DEEPEST_OFFSET_Y_M + TelescopeEyepiecePlane.EYE_GAP_M
        while (sample >= lastTracked - 1e-9) {
            val offset = TelescopeEyepiecePlane.offsetY(eye(sample))
            val gap = sample - offset
            assertEquals("y=$sample 处间隙必须等于产品间隙", TelescopeEyepiecePlane.EYE_GAP_M, gap, 1e-12)
            assertTrue("偏移必须单调不增（y=$sample）", offset <= previous + 1e-12)
            previous = offset
            sample -= 0.002
        }
    }

    @Test
    fun `越过筒底后停在筒底上方 1 mm`() {
        assertEquals(bottom, TelescopeEyepiecePlane.offsetY(eye(TelescopeEyepiecePlane.BORE_BOTTOM_OFFSET_Y_M)), 1e-12)
        assertEquals(bottom, TelescopeEyepiecePlane.offsetY(eye(-0.13)), 1e-12)
        // 筒底在封板上方 1 mm：不能穿到封板下面
        assertTrue(bottom > TelescopeEyepiecePlane.BORE_BOTTOM_OFFSET_Y_M)
        assertEquals(0.001, bottom - TelescopeEyepiecePlane.BORE_BOTTOM_OFFSET_Y_M, 1e-12)
    }

    @Test
    fun `静止位置在孔口上方 2点5 毫米`() {
        // 用户 2026-12-03 第二次反馈后的口径：「目镜显示屏位置太深了，需要靠近目镜出口位置」
        assertEquals(0.0025, rest + TelescopeEyepiecePlane.ANCHOR_ABOVE_RIM_M, 1e-12)
    }

    @Test
    fun `横向偏出观察孔时不跟随`() {
        val inside = TelescopeEyepiecePlane.offsetY(eye(-0.010))
        assertTrue("孔内必须跟随", inside < rest)
        // 横向刚超过门槛（50 mm = IPD 半宽 + 对准余量，见 ENGAGE_LATERAL_M）
        val outside = TelescopeEyepiecePlane.offsetY(eye(-0.010, x = 0.052))
        assertEquals("头在孔外侧时像面不动", rest, outside, 0.0)
        // 边界恰好落在门槛上：算"在孔前"
        val edge = TelescopeEyepiecePlane.offsetY(eye(-0.010, x = TelescopeEyepiecePlane.ENGAGE_LATERAL_M))
        assertEquals(inside, edge, 1e-12)
    }

    @Test
    fun `单眼贴目镜时两眼中点横向偏 IPD 半宽仍然跟随`() {
        // 2026-12-03 真机失败根因：眼位是头显位姿（两眼中点），单眼贴到 36 mm 孔口时
        // 中点横向必然偏出 IPD/2 ≈ 31–35 mm。旧门槛 18 mm 把这种情况一律判成"头在孔外"，
        // 像面永远不动 → 相机进筒后看到空筒（用户原话「自适应目镜显示屏未实现」）。
        for (ipdHalf in listOf(0.031, 0.035)) {
            val offset = TelescopeEyepiecePlane.offsetY(eye(-0.020, x = ipdHalf))
            assertTrue("IPD/2=${ipdHalf}m 时必须跟随", offset < rest)
            assertEquals("间隙必须仍然是产品间隙", TelescopeEyepiecePlane.EYE_GAP_M, -0.020 - offset, 1e-12)
        }
    }

    @Test
    fun `站在目镜轴线正下方时不跟随`() {
        // 比筒底再低 5 cm 以上 = 玩家在望远镜下方，不是在看孔里（放宽横向门槛后必须补这条）
        assertEquals(
            rest,
            TelescopeEyepiecePlane.offsetY(
                eye(TelescopeEyepiecePlane.ENGAGE_LOWEST_EYE_Y_M - 0.02),
            ),
            0.0,
        )
        // 恰好在下限上仍然跟随（边界算"在"）
        assertTrue(
            TelescopeEyepiecePlane.offsetY(eye(TelescopeEyepiecePlane.ENGAGE_LOWEST_EYE_Y_M)) < rest,
        )
    }

    @Test
    fun `调试间隙改变跟随距离并夹进合法区间`() {
        // 量近裁剪面用：间隙可调，但产物必须落在 [1 mm, 100 mm]
        assertEquals(-0.040, TelescopeEyepiecePlane.offsetY(eye(-0.010), gapM = 0.030), 1e-12)
        assertEquals(-0.010 - TelescopeEyepiecePlane.MIN_GAP_M, TelescopeEyepiecePlane.offsetY(eye(-0.010), gapM = 0.0), 1e-12)
        // 间隙 1 m 会被夹到 100 mm，且不能穿到筒底下面
        assertEquals(bottom, TelescopeEyepiecePlane.offsetY(eye(-0.010), gapM = 1.0), 1e-12)
        assertEquals(TelescopeEyepiecePlane.EYE_GAP_M, TelescopeEyepiecePlane.effectiveGapM(Double.NaN), 0.0)
    }

    @Test
    fun `非法眼位退回静止位置`() {
        assertEquals(rest, TelescopeEyepiecePlane.offsetY(eye(Double.NaN)), 0.0)
        assertEquals(rest, TelescopeEyepiecePlane.offsetY(eye(0.0, x = Double.POSITIVE_INFINITY)), 0.0)
        assertEquals(rest, TelescopeEyepiecePlane.offsetY(eye(0.0, z = Double.NaN)), 0.0)
    }

    @Test
    fun `进入筒内深度按静止像面算`() {
        assertEquals(0.0, TelescopeEyepiecePlane.eyeDepthBelowRestM(eye(rest))!!, 1e-12)
        assertEquals(0.05, TelescopeEyepiecePlane.eyeDepthBelowRestM(eye(rest - 0.05))!!, 1e-12)
        // 还没进到静止像面时是负数
        assertTrue(TelescopeEyepiecePlane.eyeDepthBelowRestM(eye(rest + 0.02))!! < 0.0)
    }

    @Test
    fun `读数包含静止位置与间隙`() {
        val text = TelescopeEyepiecePlane.describe(rest, eye(0.05))
        assertTrue(text.contains("静止"))
        assertTrue(text.contains("跟随间隙"))
    }
}
