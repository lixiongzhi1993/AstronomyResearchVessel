package com.spacetraveler.debug.perf

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 模块表的**结构锁**（2026-12-07，逐组件性能分析）。
 *
 * 三条不变式，每一条都对应一次真实会犯的错误：
 *
 * 1. **一个切片只能属一个模块**。重复归属会让"模块均摊之和"大于真正的切片合计，
 *    看上去像"还有 3 ms 找不到出处"，实际是同一段被数了两次。
 * 2. **可关的模块必须真的能改变行为**。只登记 [PerfModule.ownedSections] 为空、
 *    又没有显隐指令的模块，关掉之后什么都不发生 —— 那一组测量全是无效数据。
 * 3. **基线不可关**。`flight` 关掉之后飞船不动，其它组件的读数全部失真。
 */
class PerfModuleTest {

    @After
    fun tearDown() {
        PerfModuleSwitches.enableAll()
    }

    @Test
    fun `切片不重复归属`() {
        val duplicated =
            PerfModule.entries
                .flatMap { module -> module.ownedSections.map { it to module.key } }
                .groupBy { it.first }
                .filterValues { it.size > 1 }
        assertTrue("这些切片被多个模块同时登记：$duplicated", duplicated.isEmpty())
    }

    @Test
    fun `切片名都带 ST 前缀`() {
        val bad = PerfModule.entries.flatMap { it.ownedSections }.filterNot { it.startsWith("ST/") }
        assertTrue("切片名必须带 ST/ 前缀（与 perfTrace 一致）：$bad", bad.isEmpty())
    }

    @Test
    fun `模块键唯一且可反查`() {
        val keys = PerfModule.entries.map { it.key }
        assertEquals("模块键有重复：$keys", keys.size, keys.toSet().size)
        for (module in PerfModule.entries) {
            assertEquals(module, PerfModule.ofKey(module.key))
            assertEquals("键大小写不敏感", module, PerfModule.ofKey(module.key.uppercase()))
        }
        assertNull(PerfModule.ofKey("不存在"))
    }

    @Test
    fun `可关模块必须至少有一条真实作用`() {
        val inert =
            PerfModule.toggleable.filter {
                it.ownedSections.isEmpty() && it.visualOffCommand == null
            }
        assertTrue(
            "这些模块关掉之后什么都不会发生（既没有切片也没有显隐指令）：${inert.map { it.key }}",
            inert.isEmpty(),
        )
    }

    @Test
    fun `模拟基线不可关`() {
        assertFalse(PerfModule.FLIGHT.switchable)
        assertFalse(PerfModule.FLIGHT.canToggle)
        assertTrue(PerfModule.SKY.switchable)
    }

    @Test
    fun `显隐指令成对出现`() {
        val unpaired = PerfModule.entries.filter { (it.visualOffCommand == null) != (it.visualOnCommand == null) }
        assertTrue("显隐指令必须成对登记（否则关掉之后打不回来）：${unpaired.map { it.key }}", unpaired.isEmpty())
    }

    @Test
    fun `开关默认全开，关掉与打开可往返`() {
        assertTrue(PerfModuleSwitches.enabled(PerfModule.TELESCOPE))
        PerfModuleSwitches.set(PerfModule.TELESCOPE, false)
        assertFalse(PerfModuleSwitches.enabled(PerfModule.TELESCOPE))
        assertEquals(listOf("telescope"), PerfModuleSwitches.disabledSnapshot())
        PerfModuleSwitches.set(PerfModule.TELESCOPE, true)
        assertTrue(PerfModuleSwitches.enabled(PerfModule.TELESCOPE))
        assertTrue(PerfModuleSwitches.disabledSnapshot().isEmpty())
    }

    @Test
    fun `全部打开会清掉所有关闭项`() {
        PerfModuleSwitches.set(PerfModule.HUD, false)
        PerfModuleSwitches.set(PerfModule.DUST, false)
        assertEquals(2, PerfModuleSwitches.disabledSnapshot().size)
        PerfModuleSwitches.enableAll()
        assertTrue(PerfModuleSwitches.disabledSnapshot().isEmpty())
    }

    @Test
    fun `模块状态清单每行一个模块`() {
        val text = PerfModuleSwitches.describe()
        val moduleLines = text.lines().filter { it.startsWith("PERF-MOD:") && "基线" !in it }
        assertNotNull(text)
        // 每个模块一行 + 末尾一条汇总
        assertEquals(PerfModule.entries.size + 1, text.lines().size)
        assertTrue("至少应列出全部可关模块：${moduleLines.size}", moduleLines.size >= PerfModule.toggleable.size)
        assertTrue("清单里必须说明当前是全开", text.contains("全开"))
    }
}
