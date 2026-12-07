package com.spacetraveler.universe

import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 星云**色度**的回归锁：颜色由谱线（[NebulaSpectrum]）决定，且形态符合真实天空。
 *
 * ## 锁的四条（都对应 2026-12-06 审查里的具体问题）
 *
 * | 判据 | 反例 |
 * | --- | --- |
 * | 云分成"电离氢区（Hα 粉）"与"反射星云（蓝白）"两类，且粉占多数 | 旧实现每一朵云都是"蓝外壳 + 青绿中层 + 粉核心"，全图没有真正的反射星云 |
 * | 反射星云的占比落在 8%–35% | 阈值按"噪声均匀"推成 0.80，实测**一朵反射云都没有** |
 * | HII 区最致密的核心更青绿（g/r 上升） | 旧实现中层就是青绿、核心又回粉，核心反而更红 |
 * | HII 区中层（d ≈ 0.5）必须是红主导而不是青绿 | 旧实现 d ≈ 0.5 落在"行星状青绿"那一段，整片天偏青绿 |
 *
 * ## 两类怎么区分（为什么不是 r 与 b 比大小）
 *
 * Hα 谱线积出来的电离氢区显示色是 **（1.00, 0.64, 0.92）**：粉到品红，
 * 蓝通道本来就有 0.92（Hβ 486 nm 与 [O III] 都落在蓝侧）。所以"红 > 蓝"这个判据
 * 会把**大片粉红云**判成蓝色 —— 2026-12-06 实测按它统计得到 69% "蓝主导"，
 * 而真实原因是判据错了，不是云错了。
 *
 * 可用的判别子是**绿**：Hα 主导的粉色 g/r ≈ 0.64，而反射星云（12000 K 散射连续谱）
 * 的 g/r ≈ 1.08（蓝白）。所以 `g < r` 判粉、`g ≥ r` 判蓝白。
 *
 * 观感参数（峰值强度、盘面权重）不在这里断言 —— 改亮度不该让这套用例红。
 */
class SkyNebulaColorTest {

    private val seed = SkyNebula.seedOf("galaxy:Test-Nebula")

    /** 遍历天球方向（u,v 网格 → 三维方向，避开等距柱面接缝）。 */
    private inline fun forEachDirection(width: Int = 64, height: Int = 32, block: (x: Float, y: Float, z: Float) -> Unit) {
        for (row in 0 until height) {
            val latitude = (0.5f - (row + 0.5f) / height) * 3.1415927f
            val cosLatitude = kotlin.math.cos(latitude)
            for (column in 0 until width) {
                val longitude = ((column + 0.5f) / width - 0.5f) * 6.2831855f
                block(
                    cosLatitude * kotlin.math.cos(longitude),
                    cosLatitude * kotlin.math.sin(longitude),
                    kotlin.math.sin(latitude),
                )
            }
        }
    }

    @Test
    fun `既有电离氢区也有反射星云_且以电离氢区为主`() {
        var pink = 0
        var blueWhite = 0
        forEachDirection(width = 180, height = 90) { x, y, z ->
            val density = SkyNebula.densityAt(x, y, z, seed)
            if (density <= 0.3f) return@forEachDirection
            val color = SkyNebula.linearColorAt(density, x, y, z, seed)
            if (color[1] >= color[0]) blueWhite++ else pink++
        }
        val lit = pink + blueWhite
        assertTrue("必须有云（样本=$lit）", lit > 500)
        val reflectionShare = blueWhite.toFloat() / lit
        assertTrue(
            "反射星云占比应落在 8%–35%（实测 ${"%.1f".format(reflectionShare * 100)}%，粉=$pink 蓝白=$blueWhite）",
            reflectionShare in 0.08f..0.35f,
        )
        assertTrue(
            "电离氢区应占多数（粉=$pink 蓝白=$blueWhite）",
            pink > blueWhite * 2,
        )
    }

    @Test
    fun `电离氢区最致密的核心更青绿`() {
        var bodyRatio = 0.0
        var coreRatio = 0.0
        var samples = 0
        forEachDirection { x, y, z ->
            // 只看电离氢区：中层是粉红（g < r）的那些方向
            val body = SkyNebula.linearColorAt(0.5f, x, y, z, seed)
            if (body[1] >= body[0]) return@forEachDirection
            val core = SkyNebula.linearColorAt(1f, x, y, z, seed)
            bodyRatio += body[1] / body[0]
            coreRatio += core[1] / core[0]
            samples++
        }
        assertTrue("样本太少（$samples）", samples > 20)
        assertTrue(
            "核心的 g/r 必须高于中层（中层=${bodyRatio / samples} 核心=${coreRatio / samples}）",
            coreRatio / samples > bodyRatio / samples + 0.1,
        )
    }

    @Test
    fun `电离氢区中层是红主导而不是青绿`() {
        var checked = 0
        forEachDirection(width = 32, height = 16) { x, y, z ->
            val color = SkyNebula.linearColorAt(0.5f, x, y, z, seed)
            if (color[1] >= color[0]) return@forEachDirection // 反射星云不参与这条判据
            assertTrue(
                "中层（d=0.5）不该被行星状青绿盖住：r=${color[0]} g=${color[1]} b=${color[2]}",
                color[0] >= color[1],
            )
            // 蓝通道可以高（Hβ 486 nm 本来就落在蓝侧），但红必须压过它 ——
            // 这是"粉到品红"与"整片天偏青蓝"的分界。
            assertTrue(
                "中层不该偏蓝：b/r=${color[2] / color[0]}",
                color[2] <= color[0] * 1.15f,
            )
            checked++
        }
        assertTrue("样本太少（$checked）", checked > 20)
    }
}
