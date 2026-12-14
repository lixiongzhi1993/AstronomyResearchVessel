package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 立方球六面图集的坐标换算（P1 原型，2026-12-11）。
 *
 * ## 为什么这条必须有测试
 *
 * 图集把"天体方向 → 图集纹素"这条**唯一的桥**固定下来。桥一旦反了或歪了，
 * 不会报错，只会出现两种很难查的假象：
 *
 * - `v` 反了 ⇒ 远看的天体与近看的地形**上下颠倒**（大陆轮廓镜像，但颜色族仍对）；
 * - 面内 `u` 反了 ⇒ 12 条面接缝处的纹理左右错位，像接缝上贴了一条别处的皮肤。
 *
 * 这两种都不是"烘焙算错"，所以 `BodySkinAtlasBakeTest` 的颜色等价性测试**抓不到**；
 * 只有"用同一个方向走一遍 方向 → UV → 纹素 → 方向"的往返才能锁住。
 */
class CubeSphereAtlasTest {

    private val faceSize = 32

    @Test
    fun `方向到面内坐标是 faceDirection 的严格逆映射`() {
        for (face in 0 until CubeSphereAtlas.FACE_COUNT) {
            // 避开面边界：边界上的点按最大分量判面可能落到相邻面，这是允许的
            for (uStep in -9..9) {
                for (vStep in -9..9) {
                    val u = uStep / 10.0
                    val v = vStep / 10.0
                    val direction = TerrainChunkKey.faceDirection(face, u, v)
                    val back = CubeSphereAtlas.faceCoordinatesOf(direction)
                    assertEquals("面内点 ($u,$v) 应判回面 $face，实际 ${back.face}", face, back.face)
                    assertTrue(
                        "面内 u 往返误差过大：期望 $u 实际 ${back.u}",
                        abs(back.u - u) < 1e-9,
                    )
                    assertTrue(
                        "面内 v 往返误差过大：期望 $v 实际 ${back.v}",
                        abs(back.v - v) < 1e-9,
                    )
                }
            }
        }
    }

    @Test
    fun `面内纹素中心经 UV 映射后仍落在同一个纹素`() {
        for (face in 0 until CubeSphereAtlas.FACE_COUNT) {
            for (column in 0 until faceSize step 7) {
                for (row in 0 until faceSize step 5) {
                    val direction = CubeSphereAtlas.directionOfTexel(face, column, row, faceSize)
                    val uv = CubeSphereAtlas.packedUvOf(direction, faceSize)
                    val x = (uv[0] * CubeSphereAtlas.atlasWidth(faceSize)).toInt()
                    val y = (uv[1] * CubeSphereAtlas.atlasHeight(faceSize)).toInt()
                    val expectedX =
                        face * (faceSize + 2 * CubeSphereAtlas.TEXEL_PADDING) +
                            CubeSphereAtlas.TEXEL_PADDING + column
                    val expectedY = CubeSphereAtlas.TEXEL_PADDING + row
                    assertEquals("面 $face 纹素 ($column,$row) 的 UV 列错位", expectedX, x)
                    assertEquals("面 $face 纹素 ($column,$row) 的 UV 行错位", expectedY, y)
                }
            }
        }
    }

    @Test
    fun `六个面的 UV 区间互不重叠且都在图集内`() {
        val width = CubeSphereAtlas.atlasWidth(faceSize)
        val height = CubeSphereAtlas.atlasHeight(faceSize)
        for (face in 0 until CubeSphereAtlas.FACE_COUNT) {
            val minUv = CubeSphereAtlas.uvOf(face, 0.0, 0.0, faceSize)
            val maxUv = CubeSphereAtlas.uvOf(face, 1.0, 1.0, faceSize)
            assertTrue("面 $face 的 u 下界越界", minUv[0] >= 0f)
            assertTrue("面 $face 的 u 上界越界", maxUv[0] <= 1f)
            assertTrue("面 $face 的 v 下界越界", minUv[1] >= 0f)
            assertTrue("面 $face 的 v 上界越界", maxUv[1] <= 1f)
            val faceWidth = faceSize + 2 * CubeSphereAtlas.TEXEL_PADDING
            // 面内区域必须落在自己的护边之内：min 落在第一个内纹素中心，max 落在最后一个
            assertEquals(
                "面 $face 的 u 下界应落在第一个内纹素",
                (face * faceWidth + CubeSphereAtlas.TEXEL_PADDING) / width.toFloat(),
                minUv[0],
                1e-6f,
            )
            assertEquals(
                "面 $face 的 u 上界应落在最后一个内纹素",
                (face * faceWidth + CubeSphereAtlas.TEXEL_PADDING + faceSize) / width.toFloat(),
                maxUv[0],
                1e-6f,
            )
            assertEquals(
                "面 $face 的 v 下界应落在第一行内纹素",
                CubeSphereAtlas.TEXEL_PADDING / height.toFloat(),
                minUv[1],
                1e-6f,
            )
            assertEquals(
                "面 $face 的 v 上界应落在最后一行内纹素",
                (CubeSphereAtlas.TEXEL_PADDING + faceSize) / height.toFloat(),
                maxUv[1],
                1e-6f,
            )
        }
    }

    @Test
    fun `护边方向仍在同一面附近_只比面内边缘差半格`() {
        for (face in 0 until CubeSphereAtlas.FACE_COUNT) {
            val inner = CubeSphereAtlas.directionOfTexel(face, 0, 0, faceSize)
            val pad = CubeSphereAtlas.directionOfTexel(face, -1, -1, faceSize)
            val dot = inner.x * pad.x + inner.y * pad.y + inner.z * pad.z
            assertTrue("面 $face 的护边方向偏离面内边缘太多：dot=$dot", dot > 0.999)
            assertTrue("护边方向必须是单位向量", abs(pad.length() - 1.0) < 1e-9)
        }
    }

    @Test
    fun `图集尺寸按护边公式`() {
        assertEquals(6 * (faceSize + 2), CubeSphereAtlas.atlasWidth(faceSize))
        assertEquals(faceSize + 2, CubeSphereAtlas.atlasHeight(faceSize))
        // 默认 256：1548 × 258，约 1.6 MB ARGB
        assertEquals(1548, CubeSphereAtlas.atlasWidth(BodySkinAtlasBake.DEFAULT_FACE_SIZE))
        assertEquals(258, CubeSphereAtlas.atlasHeight(BodySkinAtlasBake.DEFAULT_FACE_SIZE))
    }

    @Test
    fun `同一方向两次换算得到同一个 UV_不依赖调用顺序`() {
        val direction = DoubleVec3(0.31, -0.52, 0.79)
        val first = CubeSphereAtlas.packedUvOf(direction, faceSize)
        val second = CubeSphereAtlas.packedUvOf(DoubleVec3(0.62, -1.04, 1.58), faceSize)
        assertEquals("同一方向的 UV 必须与向量长度无关", first[0], second[0], 1e-6f)
        assertEquals("同一方向的 UV 必须与向量长度无关", first[1], second[1], 1e-6f)
    }
}
