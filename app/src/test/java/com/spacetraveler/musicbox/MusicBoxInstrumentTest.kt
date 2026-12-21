package com.spacetraveler.musicbox

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 中心乐器的**归一化**：只允许 piano / pipa 两个值，其它一切输入回落钢琴。
 *
 * 这一条锁住的是"设置页勾了琵琶、实际挂钢琴"这类漂移的入口：
 * 偏好文件里的值可能来自旧版本、手改、调试指令，渲染层不能拿到第三个名字。
 */
class MusicBoxInstrumentTest {

    @Test
    fun `未设置时回落钢琴`() {
        assertEquals(MusicBoxInstrument.PIANO, MusicBoxInstrument.normalize(null))
        assertEquals(MusicBoxInstrument.PIANO, MusicBoxInstrument.normalize(""))
        assertEquals(MusicBoxInstrument.PIANO, MusicBoxInstrument.normalize("   "))
    }

    @Test
    fun `琵琶接受大小写与前后空格`() {
        assertEquals(MusicBoxInstrument.PIPA, MusicBoxInstrument.normalize("pipa"))
        assertEquals(MusicBoxInstrument.PIPA, MusicBoxInstrument.normalize("PIPA"))
        assertEquals(MusicBoxInstrument.PIPA, MusicBoxInstrument.normalize("  Pipa  "))
    }

    @Test
    fun `钢琴原样通过`() {
        assertEquals(MusicBoxInstrument.PIANO, MusicBoxInstrument.normalize("piano"))
        assertEquals(MusicBoxInstrument.PIANO, MusicBoxInstrument.normalize("PIANO"))
    }

    @Test
    fun `未知值一律回落钢琴而不是保留原样`() {
        // 保留原样会让装配层拿不到资产路径（第三个名字没有 GLB）。
        assertEquals(MusicBoxInstrument.PIANO, MusicBoxInstrument.normalize("guitar"))
        assertEquals(MusicBoxInstrument.PIANO, MusicBoxInstrument.normalize("琵琶"))
        assertEquals(MusicBoxInstrument.PIANO, MusicBoxInstrument.normalize("piano2"))
    }
}
