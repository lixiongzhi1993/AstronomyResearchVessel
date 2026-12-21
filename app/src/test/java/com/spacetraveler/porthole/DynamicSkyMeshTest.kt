package com.spacetraveler.porthole

import org.junit.Assert.assertEquals
import org.junit.Test

class DynamicSkyMeshTest {
    @Test
    fun `红移字节顺序与旧网格颜色一致且黑色保持不透明`() {
        assertEquals(0xff000000.toInt(), curtainRgba(0))
        assertEquals(0xff563412.toInt(), curtainRgba(0x123456))
        assertEquals(-1, curtainRgba(0xffffff))
    }
}
