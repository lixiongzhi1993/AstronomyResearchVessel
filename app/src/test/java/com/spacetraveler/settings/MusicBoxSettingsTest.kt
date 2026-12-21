package com.spacetraveler.settings

import com.spacetraveler.musicbox.MusicBoxInstrument
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 中心乐器的**持久化**：默认值、写穿、重新构造后还在、同值不重复写。
 *
 * 用内存后端而不是 SharedPreferences：这里要验的是"读写口径与归一化"，
 * 平台偏好文件本身由 Android 保证；为此起 Robolectric 只会让这组用例变慢。
 */
class MusicBoxSettingsTest {

    /** 只记最后一次写入的最小后端。 */
    private class MemoryStore(private var value: String? = null) : MusicBoxSettings.Store {
        var writeCount: Int = 0

        override fun read(): String? = value

        override fun write(value: String) {
            this.value = value
            writeCount += 1
        }
    }

    @Test
    fun `没写过时默认钢琴`() {
        val settings = MusicBoxSettings(MemoryStore())
        assertEquals(MusicBoxInstrument.PIANO, settings.instrument)
    }

    @Test
    fun `读到琵琶就用琵琶，读到坏值回落钢琴`() {
        assertEquals(
            MusicBoxInstrument.PIPA,
            MusicBoxSettings(MemoryStore("pipa")).instrument,
        )
        assertEquals(
            MusicBoxInstrument.PIANO,
            MusicBoxSettings(MemoryStore("guitar")).instrument,
        )
    }

    @Test
    fun `切换写穿后端并返回 true`() {
        val store = MemoryStore()
        val settings = MusicBoxSettings(store)

        val changed = settings.setInstrument("PIPA")

        assertTrue(changed)
        assertEquals(MusicBoxInstrument.PIPA, settings.instrument)
        assertEquals("pipa", store.read())
        assertEquals(1, store.writeCount)
    }

    @Test
    fun `同值不重复写盘`() {
        val store = MemoryStore("piano")
        val settings = MusicBoxSettings(store)

        val changed = settings.setInstrument("PIANO")

        assertFalse(changed)
        assertEquals(0, store.writeCount)
    }

    @Test
    fun `重新构造后仍保留上次选择`() {
        val store = MemoryStore()
        MusicBoxSettings(store).setInstrument("pipa")

        assertEquals(MusicBoxInstrument.PIPA, MusicBoxSettings(store).instrument)
    }
}
