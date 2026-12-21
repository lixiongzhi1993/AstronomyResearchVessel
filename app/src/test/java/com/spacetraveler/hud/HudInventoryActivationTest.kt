package com.spacetraveler.hud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * hud-4 物品行"激活 → 动作"的判定锁（[HudInventoryRowPolicy] + [HudRowRearmGuard]）。
 *
 * ## 锁的是哪两条口径
 *
 * 1. **2026-12-04（BUG-0267）**：停留不许进布置模式（否则悬停就挂出一个虚影）。
 * 2. **2026-12-05（用户修正）**：停留**任何状态下**都不许改变状态 ——
 *    用户原话「hud-4 上面的选项，交互光点靠近就被触发了点击效果，按照设计需要点击后
 *    才会触发收起 / 放置」。也就是"停留只能收起"这条旧口径也作废了。
 *
 * 两条规则各挡一半：
 *
 * | 规则 | 挡什么 |
 * | --- | --- |
 * | 停留一律 IGNORE（本文件前 7 条） | 光点靠近就切换放出 / 收起，或凭空进布置 |
 * | 免疫窗（后 5 条） | 同一次点击的重复激活把"收起"翻成"进布置" |
 */
class HudInventoryActivationTest {

    // ---- 判定：停留 / 点击分别能做什么 -------------------------------------------

    @Test
    fun `停留停在已放出的物品上_也不改变状态_这是2026-12-05的主锁`() {
        val action =
            HudInventoryRowPolicy.decide(
                source = HudRowActivationSource.HOVER,
                deployed = true,
                inPlacement = false,
                placeableByPointer = true,
            )
        assertEquals(
            "光点靠近不算意图：收起也必须是明确的点击",
            HudRowAction.IGNORE,
            action,
        )
    }

    @Test
    fun `停留停在未放出的星图上_既不进布置也不放出_这是虚影缺陷的主锁`() {
        val action =
            HudInventoryRowPolicy.decide(
                source = HudRowActivationSource.HOVER,
                deployed = false,
                inPlacement = false,
                placeableByPointer = true,
            )
        assertEquals(
            "停留不是明确意图：面板本身在动，且星图放出来是一整块实体（用户要求默认收起）",
            HudRowAction.IGNORE,
            action,
        )
    }

    @Test
    fun `停留停在未放出的不可布置物品上_也不放出`() {
        val action =
            HudInventoryRowPolicy.decide(
                source = HudRowActivationSource.HOVER,
                deployed = false,
                inPlacement = false,
                placeableByPointer = false,
            )
        assertEquals(HudRowAction.IGNORE, action)
    }

    @Test
    fun `停留停在已放出的不可布置物品上_也不收起`() {
        val action =
            HudInventoryRowPolicy.decide(
                source = HudRowActivationSource.HOVER,
                deployed = true,
                inPlacement = false,
                placeableByPointer = false,
            )
        assertEquals("不可布置物品的收起同样必须由点击发起", HudRowAction.IGNORE, action)
    }

    @Test
    fun `点击未放出的星图_才进布置模式`() {
        val action =
            HudInventoryRowPolicy.decide(
                source = HudRowActivationSource.CLICK,
                deployed = false,
                inPlacement = false,
                placeableByPointer = true,
            )
        assertEquals(HudRowAction.BEGIN_PLACEMENT, action)
    }

    @Test
    fun `点击已放出的物品_直接收起`() {
        val action =
            HudInventoryRowPolicy.decide(
                source = HudRowActivationSource.CLICK,
                deployed = true,
                inPlacement = false,
                placeableByPointer = true,
            )
        assertEquals(HudRowAction.SWITCH, action)
    }

    @Test
    fun `点击未放出的不可布置物品_直接放出`() {
        val action =
            HudInventoryRowPolicy.decide(
                source = HudRowActivationSource.CLICK,
                deployed = false,
                inPlacement = false,
                placeableByPointer = false,
            )
        assertEquals(HudRowAction.SWITCH, action)
    }

    @Test
    fun `布置模式中的停留_什么都不做`() {
        val action =
            HudInventoryRowPolicy.decide(
                source = HudRowActivationSource.HOVER,
                deployed = false,
                inPlacement = true,
                placeableByPointer = true,
            )
        assertEquals(HudRowAction.IGNORE, action)
    }

    // ---- 免疫窗：一次动作只能切换一次 ---------------------------------------------

    @Test
    fun `免疫窗_同一行的第二次激活被拒`() {
        val guard = HudRowRearmGuard()
        assertTrue(guard.accept("star_map", 10.0))
        assertFalse("同一帧的重复激活（停留 + 点击叠在一起）必须被吞掉", guard.accept("star_map", 10.0))
        assertFalse(guard.accept("star_map", 10.35))
    }

    @Test
    fun `免疫窗_过了窗口照常放行`() {
        val guard = HudRowRearmGuard()
        assertTrue(guard.accept("star_map", 10.0))
        assertTrue("0.40 s 之后是另一次动作", guard.accept("star_map", 10.45))
    }

    @Test
    fun `免疫窗_换另一行不受影响`() {
        val guard = HudRowRearmGuard()
        assertTrue(guard.accept("star_map", 10.0))
        assertTrue("免疫窗按物品 key 记，不是全局节流", guard.accept("cockpit_gear", 10.05))
    }

    @Test
    fun `免疫窗_被拒时不把窗口往后推`() {
        val guard = HudRowRearmGuard()
        assertTrue(guard.accept("star_map", 10.0))
        assertFalse(guard.accept("star_map", 10.30))
        // 10.45 距**被接受**的 10.0 已过 0.45 s；若被拒的那次也刷新时间戳，这里会被拒
        assertTrue(guard.accept("star_map", 10.45))
    }

    @Test
    fun `收起之后的二次激活_策略会把它当布置_只能靠免疫窗挡住`() {
        // 这条把两个零件的分工写死：收起之后 deployed 已经变 false，
        // 再来一次点击就是"未放出 + 可布置" ⇒ 策略判定 BEGIN_PLACEMENT（这是设计语义），
        // 所以"收起后立刻多出虚影"只能由免疫窗拦。
        val action =
            HudInventoryRowPolicy.decide(
                source = HudRowActivationSource.CLICK,
                deployed = false,
                inPlacement = false,
                placeableByPointer = true,
            )
        assertEquals(HudRowAction.BEGIN_PLACEMENT, action)

        val guard = HudRowRearmGuard()
        assertTrue("第一次：收起", guard.accept("star_map", 100.0))
        assertFalse("同一个动作的第二下：不许进布置", guard.accept("star_map", 100.1))
    }
}
