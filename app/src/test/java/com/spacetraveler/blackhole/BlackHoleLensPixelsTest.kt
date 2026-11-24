package com.spacetraveler.blackhole

import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [BlackHoleLensPixels] 的行为锁：阴影够黑、盘面够亮、同种子可复算、可取消。
 *
 * 为什么锁这几条（而不是对比像素基线）：一张 128² 的参考图每次调参都会整体变，
 * 比对基线只会变成"改参数就改基线"的仪式。而下面四条是**物理结论**：
 *
 * | 判据 | 违反它的症状 |
 * | --- | --- |
 * | 中心（阴影）纯黑 | 阴影里透出盘面光 → 看起来像"灰色圆饼" |
 * | 阴影外有高亮像素（光子环 / 盘） | 全黑 → 黑洞变成一个洞，读不出尺度 |
 * | 同种子逐像素相同 | 每次抵达同一颗黑洞长得不一样 |
 * | 换种子有条纹差异 | 所有黑洞共用一张盘 |
 * | 取消返回 null | 关场景后还在烧 5 s CPU |
 */
class BlackHoleLensPixelsTest {

    @Test
    fun `阴影中心是纯黑`() {
        val size = 128
        val pixels = bake(size)
        // 阴影半径约 0.28 × 半边 ≈ 18 像素，中心 ±2 像素一定落在阴影内
        for (dy in -2..2) {
            for (dx in -2..2) {
                val argb = pixels[(size / 2 + dy) * size + (size / 2 + dx)]
                val luminance = (argb shr 16 and 0xFF) + (argb shr 8 and 0xFF) + (argb and 0xFF)
                assertTrue(
                    "阴影内像素必须接近纯黑：offset=($dx,$dy) argb=0x${Integer.toHexString(argb)}",
                    luminance <= 6,
                )
            }
        }
    }

    @Test
    fun `阴影外存在高亮的盘面或光子环`() {
        val pixels = bake(128)
        val brightest =
            pixels.maxOf { argb -> maxOf(argb shr 16 and 0xFF, argb shr 8 and 0xFF, argb and 0xFF) }
        assertTrue("盘面 / 光子环必须有亮像素，实测最亮通道=$brightest", brightest >= 120)
    }

    @Test
    fun `同种子逐像素可复算`() {
        val first = bake(128)
        val second = bake(128)
        assertTrue("同种子必须给出完全相同的像素", first.contentEquals(second))
    }

    @Test
    fun `换种子会改变盘面条纹`() {
        val first = bake(128, seed = 0x1111L)
        val second = bake(128, seed = 0x2222L)
        val changed = first.indices.count { first[it] != second[it] }
        // 只断言"确实变了"，不断言变多少：条纹是程序化噪声，比例会随调参浮动
        assertTrue("换种子后应有可观比例的像素不同，实测 $changed", changed > 64)
    }

    @Test
    fun `取消后不再产出像素`() {
        val result = BlackHoleLensPixels.bake(sizePx = 128, seed = 0x5EA7L, isCancelled = { true })
        assertNull("取消必须返回 null（而不是半张图）", result)
    }

    /** 用固定种子烘一张 128²；`null` 视为缺陷（这几次调用都没传取消）。 */
    private fun bake(size: Int, seed: Long = 0x5EA7L): IntArray =
        requireNotNull(BlackHoleLensPixels.bake(sizePx = size, seed = seed)) { "未传取消时不应返回 null" }
}
