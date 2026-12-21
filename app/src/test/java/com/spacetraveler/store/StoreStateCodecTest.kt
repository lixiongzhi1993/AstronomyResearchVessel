package com.spacetraveler.store

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 商城状态的落盘格式（`store.txt`）。
 *
 * 锁三件事：往返一致、单条坏数据不拖垮整份状态、版本不认识时**不猜**。
 */
class StoreStateCodecTest {

    @Test
    fun `往返一致`() {
        val owned = linkedMapOf(StoreCatalog.TURNTABLE_PIANO_ID to 1, StoreCatalog.STAR_NECTAR_ID to 7)
        val equipped = linkedMapOf(StoreCatalog.TURNTABLE_SKIN_GROUP to StoreCatalog.TURNTABLE_PIANO_ID)
        val snapshot = StoreStateCodec.decode(StoreStateCodec.encode(owned, equipped))
        assertEquals(owned, snapshot?.owned)
        assertEquals(equipped, snapshot?.equipped)
    }

    @Test
    fun `版本不认识时返回空而不是猜旧格式`() {
        assertNull(StoreStateCodec.decode("v0\nowned=turntable_piano:1\n"))
        assertNull(StoreStateCodec.decode(""))
        assertNull(StoreStateCodec.decode("owned=turntable_piano:1\n"))
    }

    @Test
    fun `单条坏数据只丢那一条`() {
        val text =
            """
            v1
            owned=turntable_piano:1,broken,star_nectar:-3,celestial_card:2
            equipped=turntable:turntable_piano,broken-group
            """
                .trimIndent()
        val snapshot = StoreStateCodec.decode(text)!!
        assertEquals(1, snapshot.owned[StoreCatalog.TURNTABLE_PIANO_ID])
        assertEquals(2, snapshot.owned[StoreCatalog.CELESTIAL_CARD_ID])
        assertEquals(null, snapshot.owned[StoreCatalog.STAR_NECTAR_ID])
        assertEquals(
            StoreCatalog.TURNTABLE_PIANO_ID,
            snapshot.equipped[StoreCatalog.TURNTABLE_SKIN_GROUP],
        )
        assertEquals(1, snapshot.equipped.size)
    }

    @Test
    fun `空表不写多余的行`() {
        val text = StoreStateCodec.encode(emptyMap(), emptyMap())
        assertEquals("v1\n", text)
        assertEquals(emptyMap<String, Int>(), StoreStateCodec.decode(text)?.owned)
        assertEquals(emptyMap<String, String>(), StoreStateCodec.decode(text)?.equipped)
    }
}
