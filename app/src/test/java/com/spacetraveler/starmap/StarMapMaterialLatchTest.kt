package com.spacetraveler.starmap

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `StarMapMaterialLatch` 的回归锁（BUG-0075 第二次复现的产物）。
 *
 * 现象是「星图显示一片白色区域、看不到微波背景球壳」：
 * 贴图先到、材质后到，绑定被 `?.` 静默丢掉，壳永远没有贴图。
 * 所以这里把**两种到达顺序**各锁一条，另加"失败可重试"与"不重复绑"。
 */
class StarMapMaterialLatchTest {

    @Test
    fun `贴图先到 材质后到 也必须绑上`() {
        val bound = mutableListOf<String>()
        val latch = StarMapMaterialLatch<String, String> { material, texture ->
            bound += "$material<-$texture"
        }

        assertFalse("贴图单独到不该算绑上", latch.provideTexture("cmb.jpg"))
        assertFalse(latch.isBound)
        assertEquals("等材质", latch.pendingReason)

        assertTrue("材质后到应当顺手绑上", latch.provideMaterial("shellMaterial"))
        assertTrue(latch.isBound)
        assertEquals(listOf("shellMaterial<-cmb.jpg"), bound)
        assertEquals("已绑定", latch.pendingReason)
    }

    @Test
    fun `材质先到 贴图后到 也要绑上`() {
        val bound = mutableListOf<String>()
        val latch = StarMapMaterialLatch<String, String> { material, texture ->
            bound += "$material<-$texture"
        }

        assertFalse(latch.provideMaterial("shellMaterial"))
        assertEquals("等贴图", latch.pendingReason)

        assertTrue(latch.provideTexture("cmb.jpg"))
        assertTrue(latch.isBound)
        assertEquals(listOf("shellMaterial<-cmb.jpg"), bound)
    }

    @Test
    fun `绑定失败不算绑上 下一次登记还能重试`() {
        var attempts = 0
        val latch = StarMapMaterialLatch<String, String> { _, _ ->
            attempts += 1
            if (attempts == 1) error("模拟平台侧绑定失败")
        }

        latch.provideMaterial("shellMaterial")
        runCatching { latch.provideTexture("cmb.jpg") }
        assertFalse("第一次绑定抛异常，不能记成已绑", latch.isBound)

        assertTrue("重试成功", latch.provideTexture("cmb.jpg"))
        assertTrue(latch.isBound)
        assertEquals(2, attempts)
    }

    @Test
    fun `同一对只绑一次 重复登记不重复上传`() {
        var attempts = 0
        val latch = StarMapMaterialLatch<String, String> { _, _ -> attempts += 1 }

        latch.provideTexture("cmb.jpg")
        latch.provideMaterial("shellMaterial")
        latch.provideMaterial("shellMaterial")
        latch.provideTexture("cmb.jpg")

        assertEquals(1, attempts)
        assertTrue(latch.isBound)
    }
}
