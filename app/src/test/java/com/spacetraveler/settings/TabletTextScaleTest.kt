package com.spacetraveler.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 平板字号三档的规则锁（纯函数，`TabletTextScaleSettings` 里脱离 Android 可测的部分）。
 *
 * ## 为什么这几条值得锁
 *
 * 字号设置是**全局生效**的（一个 `fontScale` 影响所有平板页面的 sp），
 * 它的档位表 / 夹取 / 坏存档回退一旦漂移，就是"某个页面字突然变小"这类
 * 只能靠人眼发现、而人眼判据又被截图冻结挡住的问题（KB C20 / C62）。
 */
class TabletTextScaleTest {

    /** 默认档必须是"标准"：没有偏好时不能悄悄给玩家换成小字或大字。 */
    @Test
    fun `默认档是标准`() {
        assertEquals(TabletTextScale.STANDARD, TabletTextScale.DEFAULT)
        assertEquals(1.00f, TabletTextScale.DEFAULT.factor, 1e-6f)
    }

    /** 三档的倍率必须严格递增，且只有"标准"等于 1。 */
    @Test
    fun `倍率严格递增且只有标准是一倍`() {
        val factors = TabletTextScale.entries.map { it.factor }
        assertEquals(factors.sorted(), factors)
        assertEquals(listOf(TabletTextScale.STANDARD), TabletTextScale.entries.filter { it.factor == 1f })
    }

    /** 越过两端时停在端点，**不绕回**（从"大"再点 + 仍是"大"）。 */
    @Test
    fun `步进夹在两端不绕回`() {
        assertEquals(TabletTextScale.SMALL, TabletTextScale.shift(TabletTextScale.SMALL, -5))
        assertEquals(TabletTextScale.LARGE, TabletTextScale.shift(TabletTextScale.LARGE, 5))
        assertEquals(TabletTextScale.SMALL, TabletTextScale.shift(TabletTextScale.STANDARD, -1))
        assertEquals(TabletTextScale.LARGE, TabletTextScale.shift(TabletTextScale.STANDARD, 1))
    }

    /** 零步进原样返回（− / + 都不会因为一次点击跨两档）。 */
    @Test
    fun `零步进原样返回`() {
        for (scale in TabletTextScale.entries) {
            assertEquals(scale, TabletTextScale.shift(scale, 0))
        }
    }

    /** 存档里是 null / 空串 / 不认识的枚举名时回退默认档，不抛异常。 */
    @Test
    fun `坏存档回退默认档`() {
        assertEquals(TabletTextScale.DEFAULT, TabletTextScale.fromStoredName(null))
        assertEquals(TabletTextScale.DEFAULT, TabletTextScale.fromStoredName(""))
        assertEquals(TabletTextScale.DEFAULT, TabletTextScale.fromStoredName("HUGE"))
        assertNull(TabletTextScale.entries.firstOrNull { it.name == "HUGE" })
    }

    /** 枚举名往返：写进去什么，读出来还是什么。 */
    @Test
    fun `枚举名往返一致`() {
        for (scale in TabletTextScale.entries) {
            assertEquals(scale, TabletTextScale.fromStoredName(scale.name))
        }
    }
}
