package com.spacetraveler.math

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

/**
 * 相位基（`PhaseBasis` / `phaseBasisOf`）的自检。
 *
 * ## 为什么这组测试重要（BUG-0149）
 *
 * 这个基同时决定两件事：T1 球面代理的"哪个方向正对观察者"，以及 T0 地球圆面
 * **画哪半球、朝哪边"上"**。它一旦算错，症状不是"崩"而是"大洲挪了位置 / 打了个转"，
 * 只能靠截图对比才能发现 —— 所以这里把几何性质直接断言出来：
 *
 * | 断言 | 错了会怎样 |
 * | --- | --- |
 * | 正交右手系 | 圆面左右镜像、相位晨昏线镜像 |
 * | `directionAt(0, 0, 1) == outward` | 圆面中心不是"正对观察者"的那一点（旧缺陷本身） |
 * | 单位长度 | 圆面边缘采样跑出球面，颜色在边缘出现带状错位 |
 * | 极点方向也能算 | 从极地上空看时圆面塌成一条线 |
 */
class PhaseBasisTest {

    /** 逐分量断言两个向量在容差内相同。 */
    private fun assertVec(expected: DoubleVec3, actual: DoubleVec3, tolerance: Double) {
        assertEquals("x", expected.x, actual.x, tolerance)
        assertEquals("y", expected.y, actual.y, tolerance)
        assertEquals("z", expected.z, actual.z, tolerance)
    }

    /** 一组覆盖赤道 / 中纬 / 两极 / 近极点的方向。 */
    private val directions: List<DoubleVec3> =
        listOf(
            DoubleVec3(0.0, 0.0, 1.0),
            DoubleVec3(1.0, 0.0, 0.0),
            DoubleVec3(0.0, 0.0, -1.0),
            DoubleVec3(0.6, 0.5, 0.62).normalized(),
            DoubleVec3(0.0, 1.0, 0.0),
            DoubleVec3(0.0, -1.0, 0.0),
            // 距极点 1°（dot ≈ 0.99985 ≥ PoleGuard.PARALLEL_DOT）：必须走"换参考轴"的分支，
            // 而不是让叉积退化成噪声。改前阈值是 0.97，5° 就会换轴；现在只有真正平行才换。
            DoubleVec3(sin(Math.toRadians(1.0)), cos(Math.toRadians(1.0)), 0.0),
        )

    @Test
    fun `三轴是正交右手系`() {
        for (direction in directions) {
            val basis = phaseBasisOf(direction)
            assertTrue("${direction.describe()} 的基不是正交右手系：${basis.describeForTest()}", basis.isValid())
            assertVec(basis.outward, direction.normalized(), 1e-9)
        }
    }

    @Test
    fun `圆面中心就是正对观察者的方向`() {
        // 这是 BUG-0149 的核心不变式：圆面中心纹素对应的方向必须等于 outward。
        for (direction in directions) {
            val basis = phaseBasisOf(direction)
            assertVec(basis.outward, basis.directionAt(0.0, 0.0, 1.0), 1e-9)
        }
    }

    @Test
    fun `圆面坐标反算出的方向都是单位向量`() {
        // 边缘（|e|,|n| < 1）取几档：任何一档长度不是 1，就说明切向轴不正交于 outward
        val basis = phaseBasisOf(DoubleVec3(0.3, -0.4, 0.87))
        for (east in doubleArrayOf(0.0, 0.3, -0.6, 0.9)) {
            for (north in doubleArrayOf(0.0, 0.4, -0.5)) {
                val squared = east * east + north * north
                if (squared >= 1.0) continue
                val towardViewer = kotlin.math.sqrt(1.0 - squared)
                val direction = basis.directionAt(east, north, towardViewer)
                assertEquals(
                    "($east, $north) 反算方向不是单位向量",
                    1.0,
                    direction.length(),
                    1e-9,
                )
            }
        }
    }

    @Test
    fun `默认视图的中心是本初子午线与赤道`() {
        // `DEFAULT_VIEW` 是"没有观察者信息"时的基准：+Z = 0°E / 0°N（非洲）。
        // 旧实现把圆面中心写死成这个方向，正是 BUG-0149 的根因；保留它只为 A/B 对比。
        assertVec(DoubleVec3(0.0, 0.0, 1.0), PhaseBasis.DEFAULT_VIEW.outward, 1e-9)
        // +Z 视图下：东 = +X、北 = +Y，这样"圆面右是东、圆面上是北"才成立
        assertVec(DoubleVec3(1.0, 0.0, 0.0), PhaseBasis.DEFAULT_VIEW.east, 1e-9)
        assertVec(DoubleVec3(0.0, 1.0, 0.0), PhaseBasis.DEFAULT_VIEW.north, 1e-9)
    }

    @Test
    fun `同一个方向反复构造得到同一组轴`() {
        // 参考轴必须确定（不能依赖 hashCode / 随机）：否则同一个天体每帧会绕视线自转，
        // 表现为大陆在慢慢转圈。
        val direction = DoubleVec3(0.2, 0.1, -0.97)
        val first = phaseBasisOf(direction)
        val second = phaseBasisOf(direction)
        assertFalse("两次构造的轴不同", first.east != second.east || first.north != second.north)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `零向量没有相位基`() {
        phaseBasisOf(DoubleVec3.ZERO)
    }
}

/** 测试失败时把三轴打出来（生产代码不需要这个入口）。 */
private fun PhaseBasis.describeForTest(): String =
    "outward=${outward.describe(3)} east=${east.describe(3)} north=${north.describe(3)}"
