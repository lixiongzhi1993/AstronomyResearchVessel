package com.spacetraveler.tablet

import com.spacetraveler.interaction.GrabCatalog
import com.spacetraveler.interaction.GrabOffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [GrabArbitrationProbe] 的影子统计用例（JVM，纯计数，无 SDK）。
 *
 * 判据都落在"分子/分母"上：D1 只在**手上没东西**的自由帧上统计 ——
 * 有持有者时连续性优先本来就不做比较，把它算进分母会把偏离率稀释成永远很小的数。
 */
class GrabArbitrationProbeTest {

    private fun offer(id: String, gapM: Float, insideReach: Boolean = true): GrabOffer =
        GrabOffer(partId = id, moduleId = "test", gapM = gapM, insideReach = insideReach)

    @Test
    fun `距离赢家与帧序赢家不同时记一次顺序偏离`() {
        val probe = GrabArbitrationProbe()
        // 清单顺序 console(4) 在 tablet(10) 之前；平板明显更近 → 距离赢家 ≠ 帧序赢家
        val offers =
            listOf(
                offer(GrabCatalog.console.id, gapM = 0.050f),
                offer(GrabCatalog.tablet.id, gapM = 0.005f),
            )

        probe.onFrame(offers, holdingPartId = null, nowSeconds = 0.0)

        assertTrue(probe.statusLine().contains("自由帧=1"))
        assertTrue(probe.statusLine().contains("顺序偏离=100.0%"))
    }

    @Test
    fun `距离赢家就是帧序赢家时不记偏离`() {
        val probe = GrabArbitrationProbe()
        val offers =
            listOf(
                offer(GrabCatalog.console.id, gapM = 0.005f),
                offer(GrabCatalog.tablet.id, gapM = 0.050f),
            )

        probe.onFrame(offers, holdingPartId = null, nowSeconds = 0.0)

        assertTrue(probe.statusLine().contains("顺序偏离=0.0%"))
    }

    @Test
    fun `有持有者时算连续性帧，不计入顺序偏离的分母`() {
        val probe = GrabArbitrationProbe()
        val offers =
            listOf(
                offer(GrabCatalog.console.id, gapM = 0.050f),
                offer(GrabCatalog.tablet.id, gapM = 0.005f),
            )

        // 已抓住仪表台：连续性优先，绝不能因为平板更近就改判
        probe.onFrame(offers, holdingPartId = GrabCatalog.console.id, nowSeconds = 0.0)

        assertTrue(probe.statusLine().contains("自由帧=0"))
        assertTrue(probe.statusLine().contains("顺序偏离=0.0%"))
        assertTrue(probe.statusLine().contains("当前=${GrabCatalog.console.id}"))
    }

    @Test
    fun `换手计数跟着赢家变化`() {
        val probe = GrabArbitrationProbe()
        probe.onFrame(
            listOf(offer(GrabCatalog.console.id, gapM = 0.010f)),
            holdingPartId = null,
            nowSeconds = 0.0,
        )
        // 第二帧仪表台变得够不到，只剩平板
        probe.onFrame(
            listOf(
                offer(GrabCatalog.console.id, gapM = 0.200f),
                offer(GrabCatalog.tablet.id, gapM = 0.020f),
            ),
            holdingPartId = null,
            nowSeconds = 0.5,
        )

        assertTrue(probe.statusLine().contains("换手=2"))
    }

    @Test
    fun `清零后读数归零`() {
        val probe = GrabArbitrationProbe()
        probe.onFrame(
            listOf(offer(GrabCatalog.tablet.id, gapM = 0.010f)),
            holdingPartId = null,
            nowSeconds = 0.0,
        )

        probe.reset()

        val line = probe.statusLine()
        assertTrue(line.contains("帧=0"))
        assertTrue(line.contains("换手=0"))
        assertTrue(line.contains("当前=—"))
        assertEquals(true, line.contains("前两名差=NaNcm") || line.contains("前两名差=0.0cm"))
    }

    @Test
    fun `没有候选时不给赢家`() {
        val probe = GrabArbitrationProbe()

        probe.onFrame(emptyList(), holdingPartId = null, nowSeconds = 0.0)

        assertTrue(probe.statusLine().contains("当前=—"))
        assertTrue(probe.statusLine().contains("原因=EMPTY"))
    }

    @Test
    fun `持有者短暂够不到记一次闪断`() {
        val probe = GrabArbitrationProbe()
        val heldId = GrabCatalog.tablet.id

        // 正常持有 1 帧
        probe.onFrame(
            listOf(offer(heldId, gapM = 0.020f)),
            holdingPartId = heldId,
            nowSeconds = 0.0,
        )
        // 抖动 2 帧：手短暂超出该模块的够得到门槛
        repeat(2) {
            probe.onFrame(
                listOf(offer(heldId, gapM = 0.200f, insideReach = false)),
                holdingPartId = heldId,
                nowSeconds = 0.05,
            )
        }
        // 回到连续性
        probe.onFrame(
            listOf(offer(heldId, gapM = 0.020f)),
            holdingPartId = heldId,
            nowSeconds = 0.10,
        )

        val line = probe.statusLine()
        assertTrue(line.contains("持有失效帧=2"))
        assertTrue(line.contains("闪断=1"))
    }

    @Test
    fun `长时间够不到不算闪断`() {
        val probe = GrabArbitrationProbe()
        val heldId = GrabCatalog.tablet.id

        // 连续 8 帧超出门槛（> 3 帧上限）：按"真的走开了"记，不算闪断
        repeat(8) {
            probe.onFrame(
                listOf(offer(heldId, gapM = 0.200f, insideReach = false)),
                holdingPartId = heldId,
                nowSeconds = 0.0,
            )
        }
        probe.onFrame(listOf(offer(heldId, gapM = 0.020f)), holdingPartId = heldId, nowSeconds = 0.2)

        val line = probe.statusLine()
        assertTrue(line.contains("持有失效帧=8"))
        assertTrue(line.contains("闪断=0"))
    }
}
