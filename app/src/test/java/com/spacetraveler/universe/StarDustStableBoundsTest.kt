package com.spacetraveler.universe

import com.spacetraveler.math.Vec3
import com.spacetraveler.navigation.StarDustStreak
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import com.spacetraveler.porthole.stableStarDustBounds

/**
 * `stableStarDustBounds` 的回归测试（BUG-0065 §16）。
 *
 * 这个函数存在的唯一理由：星尘网格的包围盒**每帧微变**会让平台替换单价从
 * "几千顶点十几毫秒"涨到 "572 顶点 24–74 ms"。所以测试锁三件事：
 * 稳定（格子内微动输出完全相同）、必包含（不裁掉几何）、不单调膨胀（长跑不越变越大）。
 */
class StarDustStableBoundsTest {

    /** 造一条以 (x, y, z) 为起点、沿 +Z 长 [lengthM] 的光条。 */
    private fun streak(x: Float, y: Float, z: Float, lengthM: Float = 0.2f) =
        StarDustStreak(
            tail = Vec3(x, y, z),
            head = Vec3(x, y, z + lengthM),
            intensity = 1f,
        )

    @Test
    fun `同一格子内的微动输出完全相同的盒子`() {
        val first = stableStarDustBounds(listOf(streak(0f, 0f, 0f)))
        val second = stableStarDustBounds(listOf(streak(0.01f, 0f, 0.01f)))
        assertEquals(first.center.x, second.center.x, 0f)
        assertEquals(first.center.z, second.center.z, 0f)
        assertEquals(first.halfExtent.x, second.halfExtent.x, 0f)
    }

    @Test
    fun `盒子中心落在量化网格上`() {
        val box = stableStarDustBounds(listOf(streak(1.23f, -2.77f, 0.41f)))
        for (component in listOf(box.center.x, box.center.y, box.center.z)) {
            val gridSteps = component / 0.5f
            assertEquals("中心 $component 不在 0.5 m 网格上", gridSteps, Math.round(gridSteps).toFloat(), 1e-4f)
        }
    }

    @Test
    fun `盒子必然包住全部光条`() {
        val streaks = listOf(streak(-3f, 0f, 0f), streak(2.4f, 1.9f, 0.7f), streak(0.3f, -2.2f, 1.1f))
        val box = stableStarDustBounds(streaks)
        streaks.forEach { streak ->
            listOf(streak.tail, streak.head).forEach { point ->
                val dx = kotlin.math.abs(point.x - box.center.x)
                val dy = kotlin.math.abs(point.y - box.center.y)
                val dz = kotlin.math.abs(point.z - box.center.z)
                assertTrue("X 方向漏了：$point", dx <= box.halfExtent.x + 1e-3f)
                assertTrue("Y 方向漏了：$point", dy <= box.halfExtent.y + 1e-3f)
                assertTrue("Z 方向漏了：$point", dz <= box.halfExtent.z + 1e-3f)
            }
        }
    }

    @Test
    fun `盒子不会随光条持续平移单调膨胀`() {
        // 光条沿 +Z 每帧前进 0.3 m（模拟流星空速飞行下的流动）：盒子半跨必须只在支撑面
        // 跨格时跳一次 0.5 m，不能随着前进距离一直变大。
        var maxHalfZ = 0f
        var previousHalfZ = 0f
        for (frame in 0 until 200) {
            val box = stableStarDustBounds(listOf(streak(0f, 0f, frame * 0.3f)))
            maxHalfZ = maxOf(maxHalfZ, box.halfExtent.z)
            previousHalfZ = box.halfExtent.z
        }
        assertTrue("盒子半跨膨胀到 $previousHalfZ，量化没有起作用", maxHalfZ <= 0.51f)
    }

    @Test
    fun `空光条不崩且给出最小盒`() {
        val box = stableStarDustBounds(emptyList())
        assertTrue(box.halfExtent.x > 0f)
        assertTrue(box.halfExtent.y > 0f)
        assertTrue(box.halfExtent.z > 0f)
    }
}
