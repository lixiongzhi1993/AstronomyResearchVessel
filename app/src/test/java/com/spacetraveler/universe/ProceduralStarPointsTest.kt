package com.spacetraveler.universe

import com.spacetraveler.universe.adapter.createProceduralStarPointMeshModel
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 程序化档的**几何星点层**（`createProceduralStarPointMeshModel`）。
 *
 * ## 这一层为什么存在
 *
 * 2026-12-06 负责人反馈"星光看起来像素太低，有明显的方格样式"。成因是星点只烘在
 * 2048 宽的天图贴图里：舷窗 12.5° 视野中一个纹素约 4–5 屏幕像素，一颗"1 纹素亮"的
 * 星被双线性放大成约 9 px 的软方块。几何四边形由 GPU 光栅化，角尺寸与贴图分辨率无关。
 *
 * ## 这个测试锁什么
 *
 * | 判据 | 为什么必须锁 |
 * | --- | --- |
 * | 每颗星 4 顶点 / 6 索引 | 索引错一位就是"星点连成一片三角形" |
 * | 顶点都在半径 `radiusM` 的球面上 | 半径写错整层会被背景球包住（`SkyLayerRadii` 的红线） |
 * | 暗于阈值的星不建四边形 | 那是 30% 的顶点预算，浪费在看不见的星上 |
 * | 空表返回 `null` | 空 `MeshModel` 会让 `createWithMeshModel` 抛异常并丢掉整层 |
 * | 亮度越高顶点色越亮 | 强度曲线写反就是"亮星暗淡星亮" |
 */
class ProceduralStarPointsTest {

    /** 一颗可辨认的星（亮度 / 颜色都给定，位置由 (u, v) 决定）。 */
    private fun speck(
        u: Float = 0.5f,
        v: Float = 0.5f,
        brightness: Float = 1f,
    ): SkyStarSpeckle.Speck =
        SkyStarSpeckle.Speck(u = u, v = v, brightness = brightness, red = 1f, green = 1f, blue = 1f)

    @Test
    fun `每颗星一个四边形 四个顶点六个索引`() {
        val model = createProceduralStarPointMeshModel(listOf(speck(u = 0.25f), speck(u = 0.75f)), 10f)!!
        assertEquals("两颗星 = 8 个顶点", 8, model.positions!!.size)
        assertEquals("两颗星 = 12 个索引", 12, model.triangleIndices!!.size)
        assertEquals("法线逐顶点一份", 8, model.normals!!.size)
        assertEquals("顶点色逐顶点一份", 8, model.colors!!.size)
        assertTrue("核心层不采样贴图，UV 留空", model.uv0!!.isEmpty())
    }

    @Test
    fun `顶点都落在指定半径的球面上`() {
        val radiusM = 10f
        val model = createProceduralStarPointMeshModel(listOf(speck(u = 0.3f, v = 0.4f)), radiusM)!!
        model.positions!!.forEach { position ->
            val length = sqrt(position.x * position.x + position.y * position.y + position.z * position.z)
            // 四边形的角在切平面里偏出半个边长（约 0.05° ≪ 1e-3 相对误差）
            assertEquals("顶点必须在半径 $radiusM m 的球面上（实际=${length}）", radiusM, length, 0.01f)
        }
    }

    @Test
    fun `暗于阈值的星不建四边形`() {
        val model =
            createProceduralStarPointMeshModel(
                listOf(speck(brightness = 1f), speck(u = 0.7f, brightness = 0.001f)),
                10f,
            )!!
        assertEquals("只有亮星留下 = 4 个顶点", 4, model.positions!!.size)
    }

    @Test
    fun `没有可见星点时返回 null`() {
        assertNull("空表", createProceduralStarPointMeshModel(emptyList(), 10f))
        assertNull("全暗于阈值", createProceduralStarPointMeshModel(listOf(speck(brightness = 0.001f)), 10f))
        assertNull("半径非法", createProceduralStarPointMeshModel(listOf(speck()), 0f))
    }

    @Test
    fun `亮度越高顶点色越亮`() {
        val dim = createProceduralStarPointMeshModel(listOf(speck(brightness = 0.1f)), 10f)!!
        val bright = createProceduralStarPointMeshModel(listOf(speck(brightness = 1f)), 10f)!!
        val dimRed = dim.colors!![0].red
        val brightRed = bright.colors!![0].red
        assertTrue(
            "亮星必须比暗星亮（暗=$dimRed 亮=$brightRed）",
            brightRed > dimRed,
        )
        assertTrue("强度不能超过 1（加法混合单通道上限）", brightRed <= 1f)
    }

    @Test
    fun `同一批星的方向互相分开`() {
        // 两颗相距 90° 的星（银经 0° 与 90°）不能落到同一个方向：
        // 方向换算写错（例如漏掉经度偏移）时它们会重合，看起来像"星星凭空少了一半"
        val model = createProceduralStarPointMeshModel(listOf(speck(u = 0.5f), speck(u = 0.75f)), 10f)!!
        val positions = model.positions!!
        val first = positions[0]
        val second = positions[4]
        val firstLength = sqrt(first.x * first.x + first.y * first.y + first.z * first.z)
        val secondLength = sqrt(second.x * second.x + second.y * second.y + second.z * second.z)
        val cosine =
            (first.x * second.x + first.y * second.y + first.z * second.z) / (firstLength * secondLength)
        assertEquals("银经 0° 与 90° 的两个方向必须正交", 0f, cosine, 0.02f)
    }
}
