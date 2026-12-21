package com.spacetraveler.universe

import com.spacetraveler.universe.adapter.BODY_DISC_ATLAS_WIDTH_PX
import com.spacetraveler.universe.adapter.BODY_DISC_TEXTURE_SIZE_PX
import com.spacetraveler.universe.adapter.BodyDiscSkin
import com.spacetraveler.universe.adapter.DISC_EDGE_RATIO
import com.spacetraveler.universe.adapter.fillPlaceholderDiscSlots
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 占位圆面图集的**槽位契约**锁（[BUG-0342] 的回归锁）。
 *
 * ## 为什么要有这组测试
 *
 * 真机上"四张行星圆面"的烘焙要 5020 ms，落在主线程就必然 ANR。修法是把主线程的建图换成
 * **占位图集**（每槽通用灰圆面）+ 后台补全。占位阶段的观感代价可以接受（灰两秒），
 * 但有一条**不可接受的失败形态**：某个槽是空的 —— UV 按槽位平移，空槽 ⇒ 那颗行星整个消失，
 * 玩家会以为"天体层里没有它"。
 *
 * 所以这里锁三件事：
 *
 * | 断言 | 防的是什么 |
 * | --- | --- |
 * | 每个槽都有不透明核心 | 空槽 ⇒ 那颗天体在补全完成前消失 |
 * | 槽与槽逐位相同 | 占位内容被误写成"只有左槽"（历史上所有槽共用左槽 UV 的坑） |
 * | 圆心不透明、槽角全透明 | 占位图集画成方块 ⇒ 星点被方框挡住 |
 *
 * [BUG-0342]: ../../../../../../docs/bugs/BUG-0342-disc-atlas-baked-on-main-thread-anr.md
 */
class BodyDiscAtlasPlaceholderTest {

    /** 按真实图集尺寸铺一份占位像素（行宽 = 图集行宽，槽 = 256×256）。 */
    private fun placeholderPixels(): IntArray {
        val pixels = IntArray(BODY_DISC_ATLAS_WIDTH_PX * BODY_DISC_TEXTURE_SIZE_PX)
        fillPlaceholderDiscSlots(pixels, BODY_DISC_ATLAS_WIDTH_PX)
        return pixels
    }

    /** 取第 [slotIndex] 个槽里某个相对位置（0..1）的像素。 */
    private fun pixelAt(pixels: IntArray, slotIndex: Int, u: Float, v: Float): Int {
        val slot = BODY_DISC_TEXTURE_SIZE_PX
        val x = (slotIndex * slot + (u * (slot - 1)).toInt()).coerceIn(0, BODY_DISC_ATLAS_WIDTH_PX - 1)
        val y = (v * (slot - 1)).toInt().coerceIn(0, slot - 1)
        return pixels[y * BODY_DISC_ATLAS_WIDTH_PX + x]
    }

    @Test
    fun `每一槽都有不透明核心 空槽会让那颗天体消失`() {
        val pixels = placeholderPixels()
        for (skin in BodyDiscSkin.entries) {
            val center = pixelAt(pixels, skin.slotIndex, 0.5f, 0.5f)
            val alpha = (center ushr 24) and 0xFF
            assertEquals("槽 ${skin.name} 的圆心必须完全不透明（空槽 = 天体消失）", 255, alpha)
        }
    }

    @Test
    fun `槽与槽逐位相同 占位内容只有一份`() {
        val pixels = placeholderPixels()
        val slot = BODY_DISC_TEXTURE_SIZE_PX
        val genericStart = BodyDiscSkin.GENERIC.slotIndex * slot
        for (skin in BodyDiscSkin.entries) {
            if (skin === BodyDiscSkin.GENERIC) continue
            val start = skin.slotIndex * slot
            for (y in 0 until slot) {
                val rowOffset = y * BODY_DISC_ATLAS_WIDTH_PX
                for (x in 0 until slot) {
                    assertEquals(
                        "槽 ${skin.name} 与通用槽在 ($x,$y) 不一致：占位图集必须只有一份内容",
                        pixels[rowOffset + genericStart + x],
                        pixels[rowOffset + start + x],
                    )
                }
            }
        }
    }

    @Test
    fun `圆面是圆的 槽角必须全透明`() {
        val pixels = placeholderPixels()
        for (skin in BodyDiscSkin.entries) {
            // 槽角到圆心的归一化半径是 √2 > 1，覆盖度必须为 0
            val corner = pixelAt(pixels, skin.slotIndex, 0f, 0f)
            assertEquals("槽 ${skin.name} 的角上必须透明（否则会看到方框挡住星点）", 0, (corner ushr 24) and 0xFF)
        }
    }

    @Test
    fun `圆面边界附近仍有覆盖 不是缩成一个小点`() {
        val pixels = placeholderPixels()
        for (skin in BodyDiscSkin.entries) {
            // 圆面半径占槽半宽的 DISC_EDGE_RATIO：在 90% 圆面半径处必须还是不透明的
            val radius = DISC_EDGE_RATIO * 0.9f * 0.5f
            val inside = pixelAt(pixels, skin.slotIndex, 0.5f + radius, 0.5f)
            assertTrue(
                "槽 ${skin.name} 的圆面在 90% 半径处已经透明，占位圆面缩成了一个小点",
                ((inside ushr 24) and 0xFF) >= 255 - 8,
            )
        }
    }
}
