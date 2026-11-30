package com.spacetraveler.blackhole

import com.spacetraveler.math.MutableLinearRgb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI

/**
 * **事件视界上的天穹**（`P2-B11`，2026-11-30 负责人拍板「透镜天穹 + 纯黑地面」）的事实锁。
 *
 * ## 锁的是什么
 *
 * 史瓦西逃逸锥 `sinθ_esc = (3√3/2)(R_s/r)√(1 − R_s/r)` 是这一整个画面的几何骨架。
 * 它算错不会报错，只会让"停在视界上抬头看见的世界"要么大得离谱（像站在普通球面上），
 * 要么彻底消失（全黑，玩家以为画面没画出来）。所以下面每条都钉一个可断言的量：
 *
 * | 断言 | 破掉的后果 |
 * | --- | --- |
 * | 视界上（0 m）锥半角 ≈ 0 | 视界上还能看见一整片星空，说明公式退化成"平面地平线" |
 * | 锥半角随高度单调增 | 往上飞世界反而变小，观感与物理同时错 |
 * | 5 m 处锥角 3° 量级 | 停靠姿态下窗外全是黑，见不到环（负责人要的是"看得见一点") |
 * | 锥外恒 0、锥内有值 | "天空只有头顶一小块"这一条最关键的观感判据 |
 * | 光子环峰值 > 锥内亮度 | 环消失，画面退化成"一个模糊白点" |
 * | 颜色暖金族、地面纯黑 | 环色与吸积盘割裂 / 地面露出假纹理 |
 */
class HorizonSkyTest {

    /** 史瓦西半径的米数：`R_s = 2GM/c² = 2.953 km / M☉`（由 [SystemCenterKind] 同一条常数）。 */
    private val horizonRadiusM = 2_953.0

    @Test
    fun `视界上逃逸锥压成一点`() {
        val cone = HorizonSky.escapeConeHalfAngleRad(0.0, horizonRadiusM)
        assertTrue("视界上 θ_esc 必须接近 0，实际 $cone", cone < 0.01)
        assertTrue("下限保护必须生效（不能是 0 拿去当分母）", cone >= HorizonSky.MIN_CONE_HALF_ANGLE_RAD)
    }

    @Test
    fun `锥半角随离地高度单调增（到光子球为止）`() {
        // 窗面只用到 0–0.5 R_s（钳位见 `HorizonSky.SKY_MAX_ALTITUDE_FRACTION`）
        val heights = listOf(0.0, 5.0, 50.0, 400.0, horizonRadiusM * 0.5)
        val cones = heights.map { HorizonSky.escapeConeHalfAngleRad(it, horizonRadiusM) }
        for (index in 1 until cones.size) {
            assertTrue(
                "高度 ${heights[index - 1]} → ${heights[index]} 时锥必须变大：${cones[index - 1]} vs ${cones[index]}",
                cones[index] > cones[index - 1],
            )
        }
        assertEquals(
            "0.5 R_s（临界光子球）处锥必须到 90° 上限",
            PI / 2.0,
            cones.last(),
            1e-9,
        )
    }

    @Test
    fun `停靠高度上的锥是能看见的一小块`() {
        // 设计口径：5 m 停靠姿态下，环必须落在窗口里（不是全黑，也不是铺满整窗）。
        val cone = HorizonSky.escapeConeHalfAngleRad(5.0, horizonRadiusM)
        val degrees = Math.toDegrees(cone)
        assertTrue("5 m 处锥半角应在 4°–9°（实际 ${degrees}°）", degrees in 4.0..9.0)
        // 窗口竖直半张角按 30° 估（T2 窗面视场），锥应只占一小条
        val share = HorizonSky.coneScreenShare(cone, Math.toRadians(30.0))
        assertTrue("锥在窗口里只占一小条（实际 $share）", share in 0.05..0.35)
    }

    @Test
    fun `四百度高度上锥开到半窗量级`() {
        val degrees = Math.toDegrees(HorizonSky.escapeConeHalfAngleRad(400.0, horizonRadiusM))
        assertTrue("400 m 处应在 45°–60°（实际 ${degrees}°）", degrees in 45.0..60.0)
    }

    @Test
    fun `锥外恒黑且锥内必须有光`() {
        val cone = HorizonSky.escapeConeHalfAngleRad(5.0, horizonRadiusM)
        assertEquals("正对天顶必须有光", true, HorizonSky.brightness(0.0, cone) > 0.0)
        assertEquals("锥外 2 倍角必须纯黑", 0.0, HorizonSky.brightness(cone * 2.0, cone), 0.0)
        assertEquals("正下方（π）必须纯黑", 0.0, HorizonSky.brightness(PI, cone), 0.0)
    }

    @Test
    fun `光子环比锥内更亮`() {
        val cone = HorizonSky.escapeConeHalfAngleRad(5.0, horizonRadiusM)
        val axis = HorizonSky.brightness(0.0, cone)
        val ring = HorizonSky.brightness(cone, cone)
        assertTrue("环峰值必须高于锥内（axis=$axis ring=$ring）", ring > axis)
        assertTrue("环峰值应接近 RING_GAIN", ring > HorizonSky.RING_GAIN * 0.9)
    }

    @Test
    fun `颜色是暖金环配冷白锥`() {
        val cone = HorizonSky.escapeConeHalfAngleRad(5.0, horizonRadiusM)
        val axisColor = MutableLinearRgb()
        assertTrue("锥内必须有光", HorizonSky.colorInto(0.0, cone, axisColor))
        assertTrue("锥内偏冷（蓝 ≥ 红）", axisColor.blue >= axisColor.red)

        val ringColor = MutableLinearRgb()
        assertTrue("环上必须有光", HorizonSky.colorInto(cone, cone, ringColor))
        assertTrue("环偏暖（红 > 蓝）", ringColor.red > ringColor.blue)

        val outside = MutableLinearRgb(1f, 1f, 1f)
        assertFalse("锥外返回 false", HorizonSky.colorInto(cone * 3.0, cone, outside))
        assertEquals("锥外必须被写成纯黑", 0f, outside.red, 0f)
        assertEquals(0f, outside.green, 0f)
        assertEquals(0f, outside.blue, 0f)
    }

    @Test
    fun `非法半径不炸`() {
        assertEquals(
            HorizonSky.MIN_CONE_HALF_ANGLE_RAD,
            HorizonSky.escapeConeHalfAngleRad(5.0, 0.0),
            0.0,
        )
        assertEquals(
            HorizonSky.MIN_CONE_HALF_ANGLE_RAD,
            HorizonSky.escapeConeHalfAngleRad(5.0, Double.NaN),
            0.0,
        )
        assertEquals(
            "负高度按视界上处理",
            HorizonSky.escapeConeHalfAngleRad(-10.0, horizonRadiusM),
            HorizonSky.escapeConeHalfAngleRad(0.0, horizonRadiusM),
            1e-12,
        )
    }

    @Test
    fun `天顶夹角与视线方向一致`() {
        assertEquals(0.0, HorizonSky.angleFromZenithRad(0.0, 1.0, 0.0, 0.0, 1.0, 0.0), 1e-12)
        assertEquals(
            Math.PI,
            HorizonSky.angleFromZenithRad(0.0, -1.0, 0.0, 0.0, 1.0, 0.0),
            1e-12,
        )
        assertEquals(
            "水平方向 = 90°",
            Math.PI / 2.0,
            HorizonSky.angleFromZenithRad(1.0, 0.0, 0.0, 0.0, 1.0, 0.0),
            1e-12,
        )
    }
}
