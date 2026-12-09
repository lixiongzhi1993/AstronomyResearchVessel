package com.spacetraveler.telescope

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [TelescopeEyepieceView]：目镜接近显隐的纯函数锁。
 *
 * 用户口径（2026-12-02）：观察画面**只在玩家相机靠近观察孔时**出现；
 * 距离是从眼睛到眼杯顶中心量的，不是"朝向是否对准"——眼睛没凑上去时，
 * 目镜应该看起来就是一个真实的空孔，而不是一块贴在孔口的屏。
 */
class TelescopeEyepieceViewTest {

    @Test
    fun `近距离完全可见`() {
        assertEquals(1.0, TelescopeEyepieceView.opacityForDistance(0.0), 1e-12)
        assertEquals(1.0, TelescopeEyepieceView.opacityForDistance(0.10), 1e-12)
        assertEquals(1.0, TelescopeEyepieceView.opacityForDistance(TelescopeEyepieceView.FULLY_VISIBLE_M), 1e-12)
    }

    @Test
    fun `远距离完全透明`() {
        assertEquals(0.0, TelescopeEyepieceView.opacityForDistance(TelescopeEyepieceView.FADED_OUT_M), 1e-12)
        assertEquals(0.0, TelescopeEyepieceView.opacityForDistance(2.5), 1e-12)
        assertEquals(0.0, TelescopeEyepieceView.opacityForDistance(10.0), 1e-12)
    }

    @Test
    fun `淡出段是线性过渡`() {
        val span = TelescopeEyepieceView.FADED_OUT_M - TelescopeEyepieceView.FULLY_VISIBLE_M
        val mid = TelescopeEyepieceView.FULLY_VISIBLE_M + span * 0.5
        assertEquals(0.5, TelescopeEyepieceView.opacityForDistance(mid), 1e-12)
        val quarter = TelescopeEyepieceView.FULLY_VISIBLE_M + span * 0.25
        assertEquals(0.75, TelescopeEyepieceView.opacityForDistance(quarter), 1e-12)
    }

    @Test
    fun `没有眼位数据时按可见处理`() {
        // 退化方向取"不隐藏"：拿不到眼位就藏画面，会让玩家以为望远镜坏了
        assertEquals(1.0, TelescopeEyepieceView.opacityForDistance(null), 1e-12)
        assertEquals(1.0, TelescopeEyepieceView.opacityForDistance(Double.NaN), 1e-12)
    }

    @Test
    fun `看目镜的判据比可见边界更紧`() {
        // 贴到孔口算"在看目镜"
        assertTrue(TelescopeEyepieceView.isAtEyepiece(0.0))
        assertTrue(TelescopeEyepieceView.isAtEyepiece(TelescopeEyepieceView.AT_EYEPIECE_M - 0.01))
        // 只要能看到画面的距离**不等于**在看目镜：这时玩家看的往往是并排的支架屏，
        // 冻结支架屏会把它停在一个旧帧上（2026-12-02 分开这两个判据的原因）。
        assertTrue(TelescopeEyepieceView.AT_EYEPIECE_M < TelescopeEyepieceView.FULLY_VISIBLE_M)
        assertFalse(TelescopeEyepieceView.isAtEyepiece(TelescopeEyepieceView.AT_EYEPIECE_M))
        assertFalse(TelescopeEyepieceView.isAtEyepiece(TelescopeEyepieceView.FULLY_VISIBLE_M))
        assertFalse(TelescopeEyepieceView.isAtEyepiece(TelescopeEyepieceView.FADED_OUT_M))
        assertFalse(TelescopeEyepieceView.isAtEyepiece(null))
        assertFalse(TelescopeEyepieceView.isAtEyepiece(0.34))
    }

    @Test
    fun `可见带覆盖玩家站位到目镜的常见距离`() {
        // 安装前提：站位到目镜 ≈ 0.7 m；真实观星时眼睛在 0.1–0.3 m。
        // 0.38 m 的上限会让"站在观测位置低头看"整块消失（用户图 1 的形态），
        // 所以全可见带覆盖到 0.75 m（站位）。
        // 2026-12-07 放大到 2.2 m：隔一步远仍要能看见发光视场，超出即静态色板
        // （省掉距离外的星表采样，见 TelescopeVisibilityGate）。
        assertEquals(true, TelescopeEyepieceView.FULLY_VISIBLE_M >= 0.70)
        assertEquals(true, TelescopeEyepieceView.FADED_OUT_M > TelescopeEyepieceView.FULLY_VISIBLE_M)
        assertEquals(1.0, TelescopeEyepieceView.opacityForDistance(0.30), 1e-12)
        assertEquals(1.0, TelescopeEyepieceView.opacityForDistance(0.66), 1e-12)
        // 1.5 m（隔一步）：淡出带内，仍是连续过渡而不是硬消失
        assertTrue(TelescopeEyepieceView.opacityForDistance(1.5) > 0.0)
        assertTrue(TelescopeEyepieceView.opacityForDistance(1.5) < 1.0)
        assertEquals(0.0, TelescopeEyepieceView.opacityForDistance(2.5), 1e-12)
    }
}
