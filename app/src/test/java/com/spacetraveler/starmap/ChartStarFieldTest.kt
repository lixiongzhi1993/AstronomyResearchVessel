package com.spacetraveler.starmap

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * 星场前缀（[ChartStarField.headStars]）与整张星场的**一致性**锁。
 *
 * ## 为什么这条必须存在（BUG-0111）
 *
 * 目标表只用到每群前 8 颗光点，旧实现却建整张 6 500 颗的星场：800 个群 = 主线程造 520 万颗，
 * 实测越过 5 s 输入派发超时（`am_anr`）。改成"只建前缀"之后，前缀必须与整张星场的
 * 前 8 项**逐位相同**，否则同序号的"行星系"在星图锁定与跃迁目标表里会指向两个不同的位置
 * —— 那种偏差肉眼看不出来，却会让落点算错。
 *
 * 断言用的是 `index / offsetMpc / 颜色 / 光度` 四元组，不只比个数：
 * 数量对、位置错是最容易骗过测试的失败形态。
 */
class ChartStarFieldTest {

    /** 前 8 颗必须与整张星场的前 8 颗逐位相同（位置、颜色、光度、序号）。 */
    @Test
    fun `前缀与整张星场逐位一致`() {
        val pgc = 41220
        val full = ChartStarField.of(pgc).stars
        val head = ChartStarField.headStars(pgc, HEAD_COUNT)

        assertEquals(HEAD_COUNT, head.size)
        for (index in 0 until HEAD_COUNT) {
            val expected = full[index]
            val actual = head[index]
            assertEquals("第 $index 颗序号", expected.index, actual.index)
            assertEquals("第 $index 颗 x", expected.offsetMpc.x, actual.offsetMpc.x, 1e-12)
            assertEquals("第 $index 颗 y", expected.offsetMpc.y, actual.offsetMpc.y, 1e-12)
            assertEquals("第 $index 颗 z", expected.offsetMpc.z, actual.offsetMpc.z, 1e-12)
            assertEquals("第 $index 颗红", expected.red, actual.red)
            assertEquals("第 $index 颗绿", expected.green, actual.green)
            assertEquals("第 $index 颗蓝", expected.blue, actual.blue)
            assertEquals("第 $index 颗光度", expected.flux, actual.flux, 1e-12)
        }
    }

    /** 同一个 PGC 反复问前缀必须返回同一批光点（缓存不能改变结果，也不能改顺序）。 */
    @Test
    fun `前缀是确定性的且缓存返回同一对象`() {
        val first = ChartStarField.headStars(7777, HEAD_COUNT)
        val second = ChartStarField.headStars(7777, HEAD_COUNT)
        assertSame("命中缓存时应返回同一份列表", first, second)
        val third = ChartStarField.headStars(7777, HEAD_COUNT - 1)
        assertEquals("较短前缀必须是同一批光点的前缀", first.take(HEAD_COUNT - 1), third)
    }

    /** 要的颗数超过盘面预算时夹到盘面颗数，不会把核球 / 亮臂混进"行程序号"。 */
    @Test
    fun `前缀不超过盘面颗数`() {
        val head = ChartStarField.headStars(4242, ChartStarField.DISK_STAR_COUNT + 50)
        assertEquals(ChartStarField.DISK_STAR_COUNT, head.size)
    }

    /** 目标表用到的颗数：`ChartUniverse.SYSTEMS_PER_GROUP = 8`，这里写死同一个数便于阅读。 */
    private companion object {
        const val HEAD_COUNT = 8
    }
}
