package com.spacetraveler.surface.gpu

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.planet.BodyScale
import java.io.File
import kotlin.math.floor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `TerrainChunkDetailFrame` 的性质锁（切片 F2 的"跨块连续"那一半）。
 *
 * ## 锁的是什么
 *
 * 细节噪声靠「CPU 算整数格号 + 格内小数，片元加块内偏移」在**相邻块之间还原同一个绝对格坐标**。
 * 一旦这条不成立，症状不是报错，而是块边界上一圈纹理缝 —— 而且只在模拟器截图上看得见，
 * JVM 里没有任何其它东西会提醒。
 *
 * 所以这里用**几何上共享的一个点**去验：两个相邻块各自用自己的锚点算这个点的格坐标，
 * 结果必须相同。
 */
class TerrainChunkDetailFrameTest {

    /** 地球半径（米）：本项目的标定基准（`BodyScale.EARTH_RADIUS_M` 同值）。 */
    private val earthRadiusM = 6_371_000.0

    /** 着色器源文件（相对 `app/` 模块根，与 `PlanetSurfaceShaderParityTest` 同一约定）。 */
    private val shaderFile = File("../editor-asset/src/main/res3d/probe/Sources/Assets/terrainChunk.glsl")

    /**
     * 相邻两块在**共享点**上必须得到同一个绝对格坐标。
     *
     * 构造：A、B 是相距约 19 m 的两个块锚点（近环块边长），P 是它们之间的地表点；
     * 两边各自用 `frame + (P − 锚点)` 还原，格坐标差必须远小于一个格。
     */
    @Test
    fun `相邻块在共享点上还原同一个绝对格坐标`() {
        val up = DoubleVec3(0.28, 0.52, 0.808).normalized()
        val east = DoubleVec3.cross(DoubleVec3(0.0, 1.0, 0.0), up).normalized()
        val anchorA = up * (earthRadiusM + 120.0)
        // 19 m 的横向偏移 ≈ 近环块边长，高度差 3 m 模拟起伏。
        val anchorB = (up + east * (19.0 / earthRadiusM)).normalized() * (earthRadiusM + 123.0)
        val sharedPoint = (up + east * (9.5 / earthRadiusM)).normalized() * (earthRadiusM + 121.0)

        val frameA = TerrainChunkDetailFrame.of(anchorA)
        val frameB = TerrainChunkDetailFrame.of(anchorB)
        val fromA = frameA.fineCellCoordinateAt(sharedPoint - anchorA)
        val fromB = frameB.fineCellCoordinateAt(sharedPoint - anchorB)

        // 容差 1e-6 格 = 2 µm：远小于任何可见误差，但允许 double 的舍入。
        assertTrue(
            "细格坐标在块边界不连续：A=$fromA B=$fromB",
            (fromA - fromB).length() < 1e-6,
        )
        val coarseA = frameA.coarseCellCoordinateAt(sharedPoint - anchorA)
        val coarseB = frameB.coarseCellCoordinateAt(sharedPoint - anchorB)
        assertTrue(
            "粗格坐标在块边界不连续：A=$coarseA B=$coarseB",
            (coarseA - coarseB).length() < 1e-6,
        )
    }

    /**
     * 格号的**整数部分是整数、格内小数在 [0,1)**。
     *
     * 取南半球（负坐标）一处：用截断代替 floor 会在这里把格号偏一格，格内小数变成负数，
     * 症状是该半球细节整块错位半格（在着色器里表现为 `fract` 落在 0 附近）。
     */
    @Test
    fun `负坐标下格号仍取整数且小数落在零到一`() {
        val anchor = DoubleVec3(-3_100_000.0, -4_500_000.0, -3_800_000.0)
        val frame = TerrainChunkDetailFrame.of(anchor)

        for (vector in listOf(frame.fineCellBase, frame.coarseCellBase)) {
            for (component in listOf(vector.x, vector.y, vector.z)) {
                assertEquals("格号必须是整数值，收到 $component", component, floor(component), 0.0)
            }
        }
        for (vector in listOf(frame.fineCellFraction, frame.coarseCellFraction)) {
            for (component in listOf(vector.x, vector.y, vector.z)) {
                assertTrue("格内小数必须在 [0,1)，收到 $component", component >= 0.0 && component < 1.0)
            }
        }
        assertTrue("南半球格号也应在 float32 精确整数范围内", frame.isExact)
    }

    /** 细格与粗格是 4 倍关系：同一个点的两种格坐标必须差 4 倍（多个 3/4 格）。 */
    @Test
    fun `粗格坐标是细格坐标的四分之一`() {
        val anchor = DoubleVec3(2_000_000.0, 1_500_000.0, 5_200_000.0)
        val frame = TerrainChunkDetailFrame.of(anchor)
        val offset = DoubleVec3(7.3, -4.1, 2.2)

        val fine = frame.fineCellCoordinateAt(offset)
        val coarse = frame.coarseCellCoordinateAt(offset)

        assertEquals(TerrainChunkDetailFrame.COARSE_CELL_M, TerrainChunkDetailFrame.FINE_CELL_M * 4.0, 0.0)
        assertTrue("细格 / 4 必须等于粗格", (fine / 4.0 - coarse).length() < 1e-9)
    }

    /**
     * 最大岩石行星（2.5 R⊕）仍在 float32 精确整数范围内；极端大半径要**明确降级**。
     *
     * `isExact = false` 不是异常，而是"可能有细缝"的诚实回执（调用方据此记日志）。
     */
    @Test
    fun `格号超出浮点精确整数范围时置为不精确`() {
        val maxRocky = DoubleVec3(0.0, 15_927_500.0, 0.0)
        assertTrue("2.5 R⊕ 的细格格号必须精确（约 7.96e6 < 2^24）", TerrainChunkDetailFrame.of(maxRocky).isExact)

        val absurd = DoubleVec3(0.0, 4.0e8, 0.0)
        assertFalse("4e8 m 的格号已超过 2^24，必须标记为不精确", TerrainChunkDetailFrame.of(absurd).isExact)
    }

    /**
     * 着色器里的格宽常量必须与本类的 Kotlin 常量同值。
     *
     * 这条锁的是"改一边忘改另一边"：CPU 用 2 m 拆格号、着色器用 2.5 m 除偏移，
     * 结果是整块纹理相对地面按 1.25 倍滑移，块边界上出现固定的错位缝。
     */
    @Test
    fun `着色器格宽常量与Kotlin常量同值`() {
        assertTrue("着色器文件必须存在：${shaderFile.absolutePath}", shaderFile.isFile)
        val source = shaderFile.readText()
        assertEquals(
            "TC_DETAIL_CELL_FINE_M 与 TerrainChunkDetailFrame.FINE_CELL_M 不一致",
            TerrainChunkDetailFrame.FINE_CELL_M,
            floatConstant(source, "TC_DETAIL_CELL_FINE_M"),
            0.0,
        )
        assertEquals(
            "TC_DETAIL_CELL_COARSE_M 与 TerrainChunkDetailFrame.COARSE_CELL_M 不一致",
            TerrainChunkDetailFrame.COARSE_CELL_M,
            floatConstant(source, "TC_DETAIL_CELL_COARSE_M"),
            0.0,
        )
    }

    /** 从着色器源码里读 `const float <名字> = <数>;`。 */
    private fun floatConstant(source: String, name: String): Double {
        val match = Regex("""const\s+float\s+$name\s*=\s*([0-9.]+)\s*;""").find(source)
        assertTrue("着色器里找不到 $name", match != null)
        return match!!.groupValues[1].toDouble()
    }
}
