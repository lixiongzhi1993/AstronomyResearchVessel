package com.spacetraveler.universe.adapter

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class StarGlarePixelsTest {
    @Test
    fun `进舱预备不改变中央光晕亮度和对称性`() {
        val a = glarePixels(192, central = true)
        prepareCentralGlarePixels()
        assertArrayEquals(a, glarePixels(192, central = true))
        assertEquals(0xff000000.toInt(), a.first())
        assertEquals(a[95 * 192 + 95], a[96 * 192 + 96])
        assertEquals(254, a[95 * 192 + 95] and 255)
    }
}
