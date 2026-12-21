package com.spacetraveler.settings

import com.spacetraveler.universe.SkyPanoramaQuality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 画质预设的规则锁（纯函数）：档位 → 两个设置值的映射，以及反向推导。
 *
 * ## 为什么反向推导必须锁
 *
 * 预设是**推导**出来的（不存自己的状态）。如果 `presetOf`（推导）与 `targetOf`（应用）
 * 不是同一张表，就会出现"点了「标准」之后界面显示「自定义」"这种自相矛盾的读数 ——
 * 玩家会以为设置没保存。所以本测试的核心是**应用后再推导必须回到同一档**（往返）。
 */
class GraphicsPresetTest {

    /** 每个档位应用后的两个值，模拟器与真机两种环境各一份。 */
    @Test
    fun `应用后反向推导回到同一档`() {
        for (emulator in listOf(true, false)) {
            for (preset in GraphicsPreset.entries) {
                val target = GraphicsPreset.targetOf(preset, emulator)
                assertEquals(
                    "环境 emulator=$emulator 档位 $preset",
                    preset,
                    GraphicsPreset.presetOf(
                        quality = target.quality,
                        gazePartitionEnabled = target.gazePartitionEnabled,
                        emulator = emulator,
                    ),
                )
            }
        }
    }

    /** 模拟器不吃 8K：精细档在模拟器上落 4K，真机才落 8K。 */
    @Test
    fun `精细档在模拟器上是 4K 在真机上是 8K`() {
        assertEquals(
            SkyPanoramaQuality.STANDARD_4K,
            GraphicsPreset.targetOf(GraphicsPreset.FINE, emulator = true).quality,
        )
        assertEquals(
            SkyPanoramaQuality.ULTRA_8K,
            GraphicsPreset.targetOf(GraphicsPreset.FINE, emulator = false).quality,
        )
        assertEquals(SkyPanoramaQuality.STANDARD_4K, GraphicsPreset.fineQualityOf(emulator = true))
        assertEquals(SkyPanoramaQuality.ULTRA_8K, GraphicsPreset.fineQualityOf(emulator = false))
    }

    /** 三档都打开 / 关闭注视分区的关系：流畅与标准开，精细关。 */
    @Test
    fun `注视分区只有精细档关闭`() {
        assertEquals(true, GraphicsPreset.targetOf(GraphicsPreset.FLOW, emulator = true).gazePartitionEnabled)
        assertEquals(true, GraphicsPreset.targetOf(GraphicsPreset.STANDARD, emulator = true).gazePartitionEnabled)
        assertEquals(false, GraphicsPreset.targetOf(GraphicsPreset.FINE, emulator = true).gazePartitionEnabled)
        assertEquals(false, GraphicsPreset.targetOf(GraphicsPreset.FINE, emulator = false).gazePartitionEnabled)
    }

    /** 三档在两种环境下都互不相同（不是"两个名字指同一组设置"）。 */
    @Test
    fun `三档在同一环境下互不相同`() {
        for (emulator in listOf(true, false)) {
            val targets = GraphicsPreset.entries.map { GraphicsPreset.targetOf(it, emulator) }
            assertEquals(targets.size, targets.toSet().size)
        }
    }

    /** 玩家单改一项 → 离开预设，推导返回 null（界面显示「自定义」）。 */
    @Test
    fun `单项微调后不再是任何一档`() {
        // 标准档的贴图改成 2K，但注视分区仍开着 ⇒ 恰好落成「流畅」，不是自定义
        assertEquals(
            GraphicsPreset.FLOW,
            GraphicsPreset.presetOf(SkyPanoramaQuality.COMPACT_2K, true, emulator = true),
        )
        // 8K + 注视分区开：真机上没有任何一档是这个组合
        assertNull(GraphicsPreset.presetOf(SkyPanoramaQuality.ULTRA_8K, true, emulator = false))
        // 2K + 注视分区关：没有任何一档是这个组合
        assertNull(GraphicsPreset.presetOf(SkyPanoramaQuality.COMPACT_2K, false, emulator = true))
        // 模拟器上 8K + 注视分区关：精细档在模拟器上应是 4K，所以也不是任何一档
        assertNull(GraphicsPreset.presetOf(SkyPanoramaQuality.ULTRA_8K, false, emulator = true))
    }

    /** 精细档的说明随环境变化，别的档不随环境变化。 */
    @Test
    fun `只有精细档的说明随环境变化`() {
        assertEquals(
            GraphicsPreset.detailOf(GraphicsPreset.FLOW, emulator = true),
            GraphicsPreset.detailOf(GraphicsPreset.FLOW, emulator = false),
        )
        assertEquals(
            GraphicsPreset.detailOf(GraphicsPreset.STANDARD, emulator = true),
            GraphicsPreset.detailOf(GraphicsPreset.STANDARD, emulator = false),
        )
        assertEquals(true, GraphicsPreset.detailOf(GraphicsPreset.FINE, emulator = true).contains("4K"))
        assertEquals(true, GraphicsPreset.detailOf(GraphicsPreset.FINE, emulator = false).contains("8K"))
    }
}
