package com.spacetraveler.universe

import com.spacetraveler.universe.BODY_SOLID_DRAW_STYLE
import com.spacetraveler.universe.SKY_ADDITIVE_DRAW_STYLE
import com.spacetraveler.universe.SKY_BACKGROUND_DRAW_STYLE
import com.spacetraveler.universe.SkyLayerBlending
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 星空图层绘制策略的回归锁（对应负责人反复报告的「星光 / 星尘整层消失」）。
 *
 * ## 为什么这条测试值得写
 *
 * 真正的故障现场只能靠"负责人戴上头显看一眼"判定（空间层截图不可靠，KB C20），
 * 但**故障的成因**是纯数据：一座窗外宇宙里所有图层世界坐标相同 →
 * 半透明队列的深度排序并列 → 谁先画由实现决定；
 * 背景是一张不透明贴图，被排到加高层之后就会把它们整层盖掉。
 *
 * 所以把"背景必须在不透明队列、前景必须是加法且都不写深度"写成断言：
 * 以后谁把背景改回 `TRANSPARENT`（或把加高层改成写深度），
 * 这里会先失败，不必等到再复现一次"星星又没了"。
 */
class SkyLayerDrawStyleTest {

    @Test
    fun `舷窗导航线交汇时按覆盖率混合且不遮掉背景层`() {
        assertEquals(SkyLayerBlending.ALPHA, ORBIT_RING_DRAW_STYLE.blending)
        assertFalse(ORBIT_RING_DRAW_STYLE.depthWrite)
        assertEquals(SkyLayerBlending.ADD, SKY_ADDITIVE_DRAW_STYLE.blending)
    }

    /** 背景银河带球必须是 OPAQUE：不透明队列永远先于半透明绘制，加法层必然压得住它。 */
    @Test
    fun `背景银河带球走不透明队列`() {
        assertEquals(SkyLayerBlending.OPAQUE, SKY_BACKGROUND_DRAW_STYLE.blending)
    }

    /**
     * 背景不能写深度。
     *
     * 星点层只比背景近 5 cm（`STAR_POINT_RADIUS_RATIO = 0.995`），一旦背景写深度，
     * 任何一点球面三角化误差都会让星点整层被挡掉 —— 这正是要避免的故障形态。
     */
    @Test
    fun `背景不写深度`() {
        assertFalse(SKY_BACKGROUND_DRAW_STYLE.depthWrite)
    }

    /** 星点 / 晕圈 / 深空 / 星尘必须是加法：它们是光源，彼此相加而不是遮挡（ADR-0007 R2）。 */
    @Test
    fun `加高层用加法混合`() {
        assertEquals(SkyLayerBlending.ADD, SKY_ADDITIVE_DRAW_STYLE.blending)
    }

    /** 加高层不写深度：层与层之间（以及同一层内的星之间）不能互相挡住。 */
    @Test
    fun `加高层不写深度`() {
        assertFalse(SKY_ADDITIVE_DRAW_STYLE.depthWrite)
    }

    /**
     * 两条策略必须**不同**。
     *
     * 若有人把两者合并成同一个对象，说明"背景与前景分开排队"这个前提被抹掉了：
     * 那时单测仍会通过（值是 ADD 的），却悄悄回到"背景和星点抢同一队列"的老路。
     */
    @Test
    fun `背景与加高层不能共用同一策略`() {
        assertTrue(SKY_BACKGROUND_DRAW_STYLE.blending != SKY_ADDITIVE_DRAW_STYLE.blending)
    }

    /** 每条策略都要留下"为什么"，日志与文档引用同一句话，避免两处说法漂移。 */
    @Test
    fun `策略都写明了理由`() {
        assertTrue(SKY_BACKGROUND_DRAW_STYLE.reason.isNotBlank())
        assertTrue(SKY_ADDITIVE_DRAW_STYLE.reason.isNotBlank())
        assertTrue(BODY_SOLID_DRAW_STYLE.reason.isNotBlank())
    }

    /**
     * 系统天体层必须是 alpha over —— 2026-11-03「远景行星半透明、没有实体」的回归锁。
     *
     * 加法混合只会变亮、永不遮挡，挂在它上面的行星会**透出背后的银河带与星点**。
     * 谁把天体层改回 [SkyLayerBlending.ADD]，这条先失败。
     */
    @Test
    fun `系统天体层用 alpha over 而不是加法`() {
        assertEquals(SkyLayerBlending.ALPHA, BODY_SOLID_DRAW_STYLE.blending)
    }

    /**
     * 天体层不能写深度。
     *
     * 半透明材质写深度时 alpha=0 的像素也写：天体四边形比圆面大
     * `BODY_HALO_SCALE = 2.6` 倍，于是会在行星周围钉一块看不见的方板，
     * 把范围内的星点与深空天体整片剔掉（12° 的行星能挖掉 62° 见方的星空）。
     * 天体层的球半径比值（`BODY_IMPOSTOR_RATIO = 0.985`）比星点层（0.995）与深空层（0.992）
     * 都更靠内，所以半透明队列按远近排序时它**必然最后画**，不写深度也能盖住星点。
     */
    @Test
    fun `系统天体层不写深度`() {
        assertFalse(BODY_SOLID_DRAW_STYLE.depthWrite)
    }

    /** 三条策略必须互不相同：合成一条就等于抹掉"分层排队"这个前提。 */
    @Test
    fun `三层策略互不相同`() {
        val blendings =
            setOf(
                SKY_BACKGROUND_DRAW_STYLE.blending,
                SKY_ADDITIVE_DRAW_STYLE.blending,
                BODY_SOLID_DRAW_STYLE.blending,
            )
        assertEquals("三层必须各用各的混合方式", 3, blendings.size)
    }
}
