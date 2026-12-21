package com.spacetraveler.universe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 星云"长在哪"的权重（[SkyNebulaBand]）：薄盘 + 内侧集中。
 *
 * ## 锁的是这两条天文事实
 *
 * | 判据 | 依据 |
 * | --- | --- |
 * | 盘面 : 高纬 ≈ 15 : 1（且高纬不归零） | 银河系内的 HII 区是薄盘天体，|b| 多在 10° 以内；高纬只剩少量分子云 |
 * | 银心 : 反银心 ≈ 3–4 : 1 | HII 区面密度向内侧集中（穿过分子环 / 盾牌-半人马臂） |
 *
 * 母星系贴图**自己**的朝向（银极 / 核球方向那两个向量）不在这里解图核对：
 * Android 单测的 bootclasspath 里没有 `javax.imageio`，解不了 JPEG。
 * 那两个数由 `tools/sky/inspect_band_orientation.py --check` 负责
 * （它会把 `SkyNebulaBand.kt` 里的常量与贴图对一遍），判据与命令见脚本头注释。
 */
class SkyNebulaBandTest {

    @Test
    fun `程序化坐标系_带脊在 v 等于 0_5`() {
        val band = SkyNebulaBand.GALACTIC
        assertEquals("银道面必须是最强", 1f, band.weightAtUv(0.5f, 0.5f), 1e-5f)
        val tenDegrees = band.weightAtUv(0.5f, 0.5f - 10f / 180f)
        assertTrue("10° 处应衰减到 0.5 量级（实测 $tenDegrees）", tenDegrees in 0.35f..0.65f)
        val fortyDegrees = band.weightAtUv(0.5f, 0.5f - 40f / 180f)
        assertTrue("40° 处应只剩高纬残量（实测 $fortyDegrees）", fortyDegrees < 0.08f)
        assertTrue("高纬不能归零（高纬分子云存在）：$fortyDegrees", fortyDegrees > 0.05f)
    }

    @Test
    fun `程序化坐标系_银心一侧比反银心浓`() {
        val band = SkyNebulaBand.GALACTIC
        val towardCenter = band.weightAtUv(0.5f, 0.5f)
        val anticenter = band.weightAtUv(0f, 0.5f)
        assertTrue(
            "银心 : 反银心 应 > 3（实测 $towardCenter : $anticenter）",
            towardCenter > anticenter * 3f,
        )
    }

    @Test
    fun `同一纬度上银心方向最强_反银心方向最弱`() {
        val band = SkyNebulaBand.GALACTIC
        val peak = band.weightAtUv(0.5f, 0.5f)
        for (u in listOf(0.25f, 0.75f)) {
            val quarter = band.weightAtUv(u, 0.5f)
            assertTrue("l = ±90° 应弱于银心（$quarter vs $peak）", quarter < peak)
            assertTrue("l = ±90° 不该被压到反银心水平（$quarter）", quarter > band.weightAtUv(0f, 0.5f))
        }
    }
}
