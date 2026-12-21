package com.spacetraveler.store

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 商城持有状态的规则（需求 2026-12-11 第 4、5、6 条）。
 *
 * 锁的是"卖什么 / 能买几件 / 取出与替换"，不锁界面：
 * 界面文案与卡片布局由 `StoreAppScreen` 自己的渲染决定。
 */
class StoreStateTest {

    private fun newState(): StoreState = StoreState()

    @Test
    fun `目录自检通过且两类商品都不为空`() {
        StoreCatalog.validate()
        assertTrue(StoreCatalog.itemsOf(StoreItemKind.COLLECTIBLE).isNotEmpty())
        assertTrue(StoreCatalog.itemsOf(StoreItemKind.CONSUMABLE).isNotEmpty())
    }

    @Test
    fun `珍藏品只能买一次`() {
        val state = newState()
        assertEquals(
            StoreState.PurchaseOutcome.BOUGHT,
            state.purchase(StoreCatalog.TURNTABLE_PIANO_ID),
        )
        assertEquals(
            StoreState.PurchaseOutcome.ALREADY_OWNED,
            state.purchase(StoreCatalog.TURNTABLE_PIANO_ID),
        )
        assertEquals(1, state.ownedCount(StoreCatalog.TURNTABLE_PIANO_ID))
    }

    @Test
    fun `消耗品可以买到九十九件但到顶即止`() {
        val state = newState()
        repeat(StoreCatalog.CONSUMABLE_MAX_OWNED) {
            assertEquals(
                StoreState.PurchaseOutcome.BOUGHT,
                state.purchase(StoreCatalog.STAR_NECTAR_ID),
            )
        }
        assertEquals(99, state.ownedCount(StoreCatalog.STAR_NECTAR_ID))
        assertEquals(
            StoreState.PurchaseOutcome.AT_LIMIT,
            state.purchase(StoreCatalog.STAR_NECTAR_ID),
        )
        assertEquals(99, state.ownedCount(StoreCatalog.STAR_NECTAR_ID))
    }

    @Test
    fun `未购买时不能取出`() {
        val state = newState()
        assertEquals(
            StoreState.TakeOutOutcome.NotOwned,
            state.takeOut(StoreCatalog.TURNTABLE_PIANO_ID),
        )
        assertNull(state.equippedIn(StoreCatalog.TURNTABLE_SKIN_GROUP))
    }

    @Test
    fun `同一皮肤组取出另一款会替换而不是同时装着`() {
        val state = newState()
        state.purchase(StoreCatalog.TURNTABLE_PIANO_ID)
        state.purchase(StoreCatalog.TURNTABLE_PIPA_ID)

        val first = state.takeOut(StoreCatalog.TURNTABLE_PIANO_ID)
        assertEquals(
            StoreState.TakeOutOutcome.TakenOut(replacedId = null),
            first,
        )
        val second = state.takeOut(StoreCatalog.TURNTABLE_PIPA_ID)
        assertEquals(
            StoreState.TakeOutOutcome.TakenOut(replacedId = StoreCatalog.TURNTABLE_PIANO_ID),
            second,
        )
        assertEquals(
            StoreCatalog.TURNTABLE_PIPA_ID,
            state.equippedIn(StoreCatalog.TURNTABLE_SKIN_GROUP),
        )
        assertFalse(state.isEquipped(StoreCatalog.TURNTABLE_PIANO_ID))
        assertTrue(state.isEquipped(StoreCatalog.TURNTABLE_PIPA_ID))
    }

    @Test
    fun `重复取出同一件不改状态`() {
        val state = newState()
        state.purchase(StoreCatalog.PET_HUMMINGBIRD_ID)
        state.takeOut(StoreCatalog.PET_HUMMINGBIRD_ID)
        assertEquals(
            StoreState.TakeOutOutcome.AlreadyEquipped(StoreCatalog.PET_HUMMINGBIRD_ID),
            state.takeOut(StoreCatalog.PET_HUMMINGBIRD_ID),
        )
    }

    @Test
    fun `收起之后同组恢复为空`() {
        val state = newState()
        state.purchase(StoreCatalog.TURNTABLE_PIANO_ID)
        state.takeOut(StoreCatalog.TURNTABLE_PIANO_ID)
        assertTrue(state.putAway(StoreCatalog.TURNTABLE_PIANO_ID))
        assertNull(state.equippedIn(StoreCatalog.TURNTABLE_SKIN_GROUP))
        assertFalse(state.putAway(StoreCatalog.TURNTABLE_PIANO_ID))
    }

    @Test
    fun `用掉一张卡数量减一且不会变成负数`() {
        val state = newState()
        state.purchase(StoreCatalog.CELESTIAL_CARD_ID)
        state.purchase(StoreCatalog.CELESTIAL_CARD_ID)
        assertTrue(state.useConsumable(StoreCatalog.CELESTIAL_CARD_ID))
        assertEquals(1, state.ownedCount(StoreCatalog.CELESTIAL_CARD_ID))
        assertTrue(state.useConsumable(StoreCatalog.CELESTIAL_CARD_ID))
        assertEquals(0, state.ownedCount(StoreCatalog.CELESTIAL_CARD_ID))
        assertFalse(state.useConsumable(StoreCatalog.CELESTIAL_CARD_ID))
    }

    @Test
    fun `消耗品没有取出这条路径`() {
        val state = newState()
        state.purchase(StoreCatalog.STAR_NECTAR_ID)
        assertEquals(
            StoreState.TakeOutOutcome.NotCollectible,
            state.takeOut(StoreCatalog.STAR_NECTAR_ID),
        )
    }

    @Test
    fun `恢复快照会丢弃未知商品与没拥有却在装的记录`() {
        val state = newState()
        state.restore(
            owned =
                mapOf(
                    StoreCatalog.TURNTABLE_PIANO_ID to 1,
                    "legacy_item" to 5,
                    StoreCatalog.STAR_NECTAR_ID to 500,
                ),
            equipped =
                mapOf(
                    StoreCatalog.TURNTABLE_SKIN_GROUP to StoreCatalog.TURNTABLE_PIANO_ID,
                    StoreCatalog.STAR_NECTAR_ID to StoreCatalog.STAR_NECTAR_ID,
                    "legacy_group" to "legacy_item",
                ),
        )
        assertEquals(1, state.ownedCount(StoreCatalog.TURNTABLE_PIANO_ID))
        assertEquals(99, state.ownedCount(StoreCatalog.STAR_NECTAR_ID))
        assertEquals(0, state.ownedCount("legacy_item"))
        // 消耗品不能"装着"，这条记录必须丢掉
        assertNull(state.equippedIn(StoreCatalog.STAR_NECTAR_ID))
        assertEquals(
            StoreCatalog.TURNTABLE_PIANO_ID,
            state.equippedIn(StoreCatalog.TURNTABLE_SKIN_GROUP),
        )
    }
}
