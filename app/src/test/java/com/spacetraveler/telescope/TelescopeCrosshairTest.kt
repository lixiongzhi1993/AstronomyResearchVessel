package com.spacetraveler.telescope

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * [TelescopeCrosshair]：准星"瞄准谁"与"点谁锁定"的纯函数锁。
 *
 * ## 钉住的用户口径（2026-12-02）
 *
 * - **瞄准 ≠ 锁定**：任何光点（包括没有跃迁目标的星表恒星）进入准星中心区域，
 *   都要在准星旁显示名字；这一步与锁定无关。
 * - **点准星锁定**：锁的是"画面里离准星最近、且能锁定的"那颗 ——
 *   不能因为一颗亮星正好挡在中间就永远锁不上它背后的行星。
 * - 显示器件的黄 / 绿只是**导航回执的镜像**，本文件不测颜色，只测选点。
 */
class TelescopeCrosshairTest {

    /** 造一个光点（归一化像面坐标，圆盘半径 = 1）。 */
    private fun spot(
        x: Double,
        y: Double,
        label: String? = null,
        bodyId: String? = null,
        isBody: Boolean = bodyId != null,
        radius: Double = 0.02,
    ): TelescopeSkySpot =
        TelescopeSkySpot(
            x = x,
            y = y,
            radius = radius,
            red = 1.0,
            green = 1.0,
            blue = 1.0,
            intensity = 1.0,
            isBody = isBody,
            label = label,
            bodyId = bodyId,
        )

    /** 造一帧（只有 spots 参与判定，其余字段给占位值）。 */
    private fun frame(vararg spots: TelescopeSkySpot): TelescopeFrame =
        TelescopeFrame(
            spots = spots.toList(),
            fullFrame = null,
            fieldDegrees = 30.0,
            magnification = 1.0,
            starCount = spots.count { !it.isBody },
            bodyCount = spots.count { it.isBody },
            signature = 0L,
        )

    @Test
    fun `没有画面时不显示名字也不锁定`() {
        assertNull(TelescopeCrosshair.aimedSpot(null))
        assertNull(TelescopeCrosshair.nearestLockableSpot(null))
        assertNull(TelescopeCrosshair.aimedSpot(frame()))
        assertNull(TelescopeCrosshair.nearestLockableSpot(frame()))
    }

    @Test
    fun `恒星进入准星中心区域也显示名字`() {
        // 星表恒星没有跃迁目标：它不能"锁定"，但必须能"瞄准显示名字"
        val star = spot(0.02, -0.01, label = "5.2等星")
        val pick = TelescopeCrosshair.aimedSpot(frame(star))
        assertNotNull(pick)
        assertEquals("5.2等星", pick!!.label)
        assertEquals(false, pick.lockable)
        assertNull("恒星不能被锁定", TelescopeCrosshair.nearestLockableSpot(frame(star)))
    }

    @Test
    fun `天体进入准星中心区域显示天体名`() {
        val body = spot(0.0, 0.0, label = "木星", bodyId = "sol/jupiter")
        val pick = TelescopeCrosshair.aimedSpot(frame(body))
        assertNotNull(pick)
        assertEquals("木星", pick!!.label)
        assertEquals(true, pick.lockable)
        assertEquals("sol/jupiter", TelescopeCrosshair.nearestLockableSpot(frame(body))!!.bodyId)
    }

    @Test
    fun `中心区域之外不显示名字`() {
        // 0.30 归一化 ≈ 像面半径的 30%，远在 AIM_RADIUS_NORMALIZED 之外
        val far = spot(0.30, 0.0, label = "远处的星")
        assertNull(TelescopeCrosshair.aimedSpot(frame(far)))
    }

    @Test
    fun `瞄准取中心区域里最近的那颗`() {
        val near = spot(0.02, 0.0, label = "近")
        val farther = spot(0.07, 0.0, label = "远")
        assertEquals("近", TelescopeCrosshair.aimedSpot(frame(farther, near))!!.label)
        // 顺序无关
        assertEquals("近", TelescopeCrosshair.aimedSpot(frame(near, farther))!!.label)
    }

    @Test
    fun `锁定跳过不可锁定的亮星取最近的可锁定天体`() {
        // 亮星挡在正中（0.01），行星在旁边（0.05）：点准星应该锁到行星
        val star = spot(0.01, 0.0, label = "1.0等星")
        val planet = spot(0.05, 0.0, label = "土星", bodyId = "sol/saturn")
        val pick = TelescopeCrosshair.nearestLockableSpot(frame(star, planet))
        assertNotNull(pick)
        assertEquals("sol/saturn", pick!!.bodyId)
        // 被跳过的星要能说清（日志用），不能静默改目标
        assertEquals(listOf("1.0等星"), TelescopeCrosshair.skippedSpots(frame(star, planet), pick))
    }

    @Test
    fun `锁定按整幅画面找最近而不是只看准星小圈`() {
        // 玩家点准星时的意思是"我要的那颗就在附近"：0.6 归一化仍在面板内，也要能选中
        val edge = spot(0.6, 0.0, label = "海王星", bodyId = "sol/neptune")
        val pick = TelescopeCrosshair.nearestLockableSpot(frame(edge))
        assertNotNull(pick)
        assertEquals("sol/neptune", pick!!.bodyId)
        // 但超出圆盘（>1）就不是画面里的东西
        assertNull(TelescopeCrosshair.nearestLockableSpot(frame(spot(1.2, 0.0, bodyId = "sol/pluto"))))
    }

    @Test
    fun `两个天体取离准星更近的那个`() {
        val first = spot(0.30, 0.0, bodyId = "a", label = "A")
        val second = spot(0.10, 0.0, bodyId = "b", label = "B")
        assertEquals("b", TelescopeCrosshair.nearestLockableSpot(frame(first, second))!!.bodyId)
        assertEquals("b", TelescopeCrosshair.nearestLockableSpot(frame(second, first))!!.bodyId)
    }

    @Test
    fun `非有限的坐标不参与判定`() {
        val broken = spot(Double.NaN, 0.0, bodyId = "nan")
        assertNull(TelescopeCrosshair.aimedSpot(frame(broken)))
        assertNull(TelescopeCrosshair.nearestLockableSpot(frame(broken)))
    }

    @Test
    fun `空 bodyId 当作不可锁定`() {
        val empty = spot(0.0, 0.0, label = "无目标", bodyId = "")
        assertNull(TelescopeCrosshair.nearestLockableSpot(frame(empty)))
        // 瞄准仍然显示名字（它是画面里的一个光点）
        assertEquals("无目标", TelescopeCrosshair.aimedSpot(frame(empty))!!.label)
    }

    @Test
    fun `铺满视场的天体也能瞄准与锁定`() {
        // 高倍率下太阳铺满整幅画面：它不在 spots 里，但准星旁必须有名字、也必须能锁
        val sun = spot(0.0, 0.0, label = "太阳", bodyId = "sol/sun")
        val frame =
            TelescopeFrame(
                spots = emptyList(),
                fullFrame = doubleArrayOf(1.0, 0.9, 0.4),
                fullFrameSpot = sun,
                fieldDegrees = 0.1,
                magnification = 300.0,
                starCount = 0,
                bodyCount = 1,
                signature = 1L,
            )
        assertEquals("太阳", TelescopeCrosshair.aimedSpot(frame)!!.label)
        assertEquals("sol/sun", TelescopeCrosshair.nearestLockableSpot(frame)!!.bodyId)
        // 铺满的天体没有"被跳过的光点"
        assertEquals(
            emptyList<String>(),
            TelescopeCrosshair.skippedSpots(frame, TelescopeCrosshair.nearestLockableSpot(frame)),
        )
    }

    @Test
    fun `铺满视场但没有跃迁目标时只显示名字`() {
        val frame =
            TelescopeFrame(
                spots = emptyList(),
                fullFrame = doubleArrayOf(0.2, 0.2, 0.2),
                fullFrameSpot = spot(0.0, 0.0, label = "无名圆面"),
                fieldDegrees = 30.0,
                magnification = 1.0,
                starCount = 0,
                bodyCount = 1,
                signature = 2L,
            )
        assertNotNull(TelescopeCrosshair.aimedSpot(frame))
        assertNull(TelescopeCrosshair.nearestLockableSpot(frame))
    }

    @Test
    fun `瞄准区半径是视场的一小段`() {        // 0.10 ≈ 视场半径的 10%（30° 档约 1.5°），与画出来的准星同一量级
        assertEquals(0.10, TelescopeCrosshair.AIM_RADIUS_NORMALIZED, 1e-12)
        val justInside = spot(TelescopeCrosshair.AIM_RADIUS_NORMALIZED * 0.95, 0.0, label = "内")
        val justOutside = spot(TelescopeCrosshair.AIM_RADIUS_NORMALIZED * 1.1, 0.0, label = "外")
        assertNotNull(TelescopeCrosshair.aimedSpot(frame(justInside)))
        assertNull(TelescopeCrosshair.aimedSpot(frame(justOutside)))
    }
}
