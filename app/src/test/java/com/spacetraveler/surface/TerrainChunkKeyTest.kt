package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.planet.BodyScale
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `TerrainChunkKey` 的**地址事实锁**（`design/landing-and-terrain.md` §5.1 / §5.3）。
 *
 * ## 这些断言为什么值得锁
 *
 * 块地址一旦"不纯"（比如混进了相机位置或当前 LOD 状态），症状是**绕一圈回来地形变样**
 * ——而这种缺陷在真机上要飞几分钟才复现一次，靠人眼几乎抓不住。
 * 地址是纯函数这件事只能靠单测保证。
 *
 * 级别表那组数字同理：它们决定了"5 m 悬停时脚下有多少顶点"，
 * 写错一级就是 4 倍的顶点密度偏差，而单看画面看不出来。
 */
class TerrainChunkKeyTest {

    /** 块边长判据：0.5% 足够抓住"少算一级"（差 4 倍），又不会被取整影响。 */
    private fun assertRelative(expected: Double, actual: Double, tolerance: Double, what: String) {
        val allowed = abs(expected) * tolerance
        assertTrue("$what：期望 $expected ±$allowed，实际 $actual", abs(actual - expected) <= allowed)
    }

    /** 立方体的角点必须映射到"半个对角线"方向（分量绝对值相等）。 */
    @Test
    fun `面内边界映射到立方体的角`() {
        val corner = TerrainChunkKey.faceDirection(face = 0, u = -1.0, v = -1.0)
        assertRelative(1.0 / sqrt3(), abs(corner.x), 1e-12, "x 分量")
        assertRelative(1.0 / sqrt3(), abs(corner.y), 1e-12, "y 分量")
        assertRelative(1.0 / sqrt3(), abs(corner.z), 1e-12, "z 分量")
    }

    /** 面中心必须落在该面的坐标轴上。 */
    @Test
    fun `面中心落在面的法轴上`() {
        val axis = TerrainChunkKey.faceDirection(face = 0, u = 0.0, v = 0.0)
        assertEquals(1.0, axis.x, 1e-12)
        assertEquals(0.0, axis.y, 1e-12)
        assertEquals(0.0, axis.z, 1e-12)
    }

    /**
     * 相邻面在共享边上给出**完全相同**的方向。
     *
     * 这是"跨面接缝高度天然连续"的依据：方向相同 ⇒ 高度函数采样相同 ⇒ 位置重合。
     */
    @Test
    fun `相邻面在共享边方向一致`() {
        val sampleFractions = listOf(0.0, 0.25, 0.5, 0.75, 1.0)
        // +X 面的 u=+1 边（即 z = −1 那一侧）与 −Z 面的 u=−1 边是同一条棱
        for (fraction in sampleFractions) {
            val v = fraction * 2.0 - 1.0
            val fromPlusX = TerrainChunkKey.faceDirection(0, 1.0, v)
            val fromMinusZ = TerrainChunkKey.faceDirection(5, -1.0, v)
            assertEquals("Z− 棱在 v=$v 处不连续", 0.0, fromPlusX.distanceTo(fromMinusZ), 1e-12)
        }
        // +X 面的 u=−1 边与 +Z 面的 u=+1 边是同一条棱
        for (fraction in sampleFractions) {
            val v = fraction * 2.0 - 1.0
            val fromPlusX = TerrainChunkKey.faceDirection(0, -1.0, v)
            val fromPlusZ = TerrainChunkKey.faceDirection(4, 1.0, v)
            assertEquals("Z+ 棱在 v=$v 处不连续", 0.0, fromPlusX.distanceTo(fromPlusZ), 1e-12)
        }
    }

    /**
     * 级别表（§5.3）：地球 L21 ≈ 4.8 m、L19 ≈ 19 m、L15 ≈ 305 m、L11 ≈ 4.9 km。
     *
     * 面边长是 `πR/2 = 10,007 km`，所以每降一级边长翻倍。
     */
    @Test
    fun `块边长与级别表一致`() {
        val earthRadius = BodyScale.EARTH_RADIUS_M
        val expectations =
            mapOf(
                21 to 4.8,
                19 to 19.0,
                15 to 305.0,
                13 to 1_220.0,
                11 to 4_880.0,
        )
        for ((level, expectedMeters) in expectations) {
            val key = TerrainChunkKey(bodySeed = 1L, face = 0, level = level, x = 0, y = 0)
            assertRelative(expectedMeters, key.chunkEdgeM(earthRadius), 0.02, "L$level 块边长")
        }
        // 每降一级边长必须翻倍
        val coarse = TerrainChunkKey(1L, 0, 11, 0, 0).chunkEdgeM(earthRadius)
        val fine = TerrainChunkKey(1L, 0, 12, 0, 0).chunkEdgeM(earthRadius)
        assertRelative(coarse / 2.0, fine, 1e-12, "L12 应为 L11 的一半")
    }

    /** 块四角必须包住块中心（方向夹在四角方向之间）。 */
    @Test
    fun `中心方向落在四角之间`() {
        val key = TerrainChunkKey(bodySeed = 42L, face = 2, level = 7, x = 13, y = 29)
        val center = key.centerDirection()
        val corners =
            listOf(
                key.directionAt(0.0, 0.0),
                key.directionAt(1.0, 0.0),
                key.directionAt(1.0, 1.0),
                key.directionAt(0.0, 1.0),
            )
        for (corner in corners) {
            val angle = kotlin.math.acos(DoubleVec3.dot(center, corner).coerceIn(-1.0, 1.0))
            assertTrue("中心与角点的夹角应小于块张角的一半，实际 $angle 弧度", angle < 0.02)
        }
    }

    /** 子块必须完整覆盖父块，且 `child.parent == parent`。 */
    @Test
    fun `子块与父块地址互为逆运算`() {
        val parent = TerrainChunkKey(bodySeed = 9L, face = 3, level = 6, x = 21, y = 34)
        val children = parent.children()
        assertEquals(4, children.size)
        for (child in children) {
            assertEquals(parent, child.parent())
            assertEquals(parent.face, child.face)
            assertEquals(parent.level + 1, child.level)
        }
        // 子块的四个角必须正好覆盖父块的四角（顺序为左下、右下、左上、右上）
        val parentCorners =
            listOf(
                parent.directionAt(0.0, 0.0),
                parent.directionAt(1.0, 0.0),
                parent.directionAt(0.0, 1.0),
                parent.directionAt(1.0, 1.0),
            )
        val childCorners =
            listOf(
                children[0].directionAt(0.0, 0.0),
                children[1].directionAt(1.0, 0.0),
                children[2].directionAt(0.0, 1.0),
                children[3].directionAt(1.0, 1.0),
            )
        for (index in 0 until 4) {
            assertEquals(
                "第 $index 个角不重合",
                0.0,
                parentCorners[index].distanceTo(childCorners[index]),
                1e-12,
            )
        }
    }

    /** 同一地址必须给出同一派生种子（这是"卸载重生成一致"的基础）。 */
    @Test
    fun `同一地址派生种子一致`() {
        val first = TerrainChunkKey(bodySeed = 5L, face = 1, level = 9, x = 100, y = 200)
        val second = TerrainChunkKey(bodySeed = 5L, face = 1, level = 9, x = 100, y = 200)
        assertEquals(first.chunkSeed(), second.chunkSeed())
        // 换个格子必须换种子
        assertTrue(first.chunkSeed() != second.copy(x = 101).chunkSeed())
    }

    /** 非法地址必须立刻失败，而不是画出错位的块。 */
    @Test(expected = IllegalArgumentException::class)
    fun `格坐标越界被拒绝`() {
        TerrainChunkKey(bodySeed = 1L, face = 0, level = 3, x = 8, y = 0)
    }

    /** 面编号越界必须立刻失败。 */
    @Test(expected = IllegalArgumentException::class)
    fun `面编号越界被拒绝`() {
        TerrainChunkKey(bodySeed = 1L, face = 6, level = 0, x = 0, y = 0)
    }

    /** √3，用于角点判据。 */
    private fun sqrt3(): Double = kotlin.math.sqrt(3.0)
}
