package com.spacetraveler.star

import com.spacetraveler.compact.CompactStructure
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 射流网格的几何回归锁。
 *
 * 网格以**星体半径**为单位（长度 1 = 中子星半径），实体按光球渲染半径缩放。
 * 所以这里断言的是"相对比例"：轴向 48、锥口 `tan × 轴向`、两极各一份、
 * 顶点色沿长度衰减。比例错了远处看着还行，贴近时射流会比本体粗一大圈。
 */
class JetMeshTest {

    private val phase = 0.35

    /** 环向分段数（网格与包络共用，取自 `CompactStructure`）。 */
    private val segments = CompactStructure.JET_RING_SEGMENTS

    private fun coreMesh() =
        buildJetMesh(
            phaseRadians = phase,
            radiusTan = CompactStructure.JET_CORE_TAN,
            red = 1f,
            green = 1f,
            blue = 1f,
        )

    @Test
    fun `两极各一份且顶点数固定`() {
        val mesh = coreMesh()
        val stations = CompactStructure.JET_SPINE_STATIONS
        assertEquals(2 * stations * segments, mesh.vertexCount)
        assertEquals(2 * (stations - 1) * segments * 2, mesh.triangleCount)
        assertEquals("UV 不参与射流（纯顶点色加法）", 0, mesh.uvs.size)
    }

    @Test
    fun `近端贴着光球外缘`() {
        // 第一圈（两极各一圈）的**质心**必须落在 ±JET_INNER_RADII 的磁轴上，
        // 且每个顶点到质心的距离 = tan × 1.02。内端若从 0 开始，射流会穿过星体表面。
        val mesh = coreMesh()
        val stations = CompactStructure.JET_SPINE_STATIONS
        val expectedRadius = CompactStructure.JET_CORE_TAN * CompactStructure.JET_INNER_RADII
        for (pole in 0..1) {
            val ringIndex = pole * stations
            val centroid = centroidOf(mesh, ringIndex * segments, segments)
            val expectedY = CompactStructure.JET_INNER_RADII * (if (pole == 0) 1.0 else -1.0)
            assertEquals("第 $pole 极近端质心必须在磁轴上", 0.0, centroid[0], 1e-6)
            assertEquals("第 $pole 极近端轴向必须是内缘", expectedY, centroid[1], 1e-6)
            assertEquals(0.0, centroid[2], 1e-6)
            for (segment in 0 until segments) {
                val base = (ringIndex * segments + segment) * 3
                val distance = distanceTo(
                    mesh.positions[base],
                    mesh.positions[base + 1],
                    mesh.positions[base + 2],
                    centroid[0],
                    centroid[1],
                    centroid[2],
                )
                assertEquals(
                    "第 $pole 极近端第 $segment 段的环半径必须是 tan × 内端",
                    expectedRadius,
                    distance,
                    1e-5,
                )
            }
        }
    }

    @Test
    fun `远端锥口半径等于正切乘轴向`() {
        val mesh = coreMesh()
        val stations = CompactStructure.JET_SPINE_STATIONS
        // 取第一极最后一圈：所有顶点到该圈质心的距离应等于 tan × 48。
        val ringStart = (stations - 1) * segments
        val centroid = centroidOf(mesh, ringStart, segments)
        val expectedRadius = CompactStructure.JET_CORE_TAN * CompactStructure.JET_OUTER_RADII
        for (segment in 0 until segments) {
            val base = (ringStart + segment) * 3
            val distance = distanceTo(
                mesh.positions[base],
                mesh.positions[base + 1],
                mesh.positions[base + 2],
                centroid[0],
                centroid[1],
                centroid[2],
            )
            assertEquals("锥口半径必须是 tan × 48", expectedRadius, distance, 1e-4)
        }
    }

    @Test
    fun `顶点色从内到外变暗且外端为零`() {
        val mesh = coreMesh()
        val stations = CompactStructure.JET_SPINE_STATIONS
        val innerColor = mesh.colors[0]
        val outerIndex = ((stations - 1) * segments) * 3
        val outerColor = mesh.colors[outerIndex]
        assertTrue("内端必须亮于外端", innerColor > outerColor)
        assertTrue("外端必须收到 0（端面无硬边）", outerColor <= 1e-6f)
    }

    @Test
    fun `鞘比核宽`() {
        val core = coreMesh()
        val sheath =
            buildJetMesh(
                phaseRadians = phase,
                radiusTan = CompactStructure.JET_SHEATH_TAN,
                red = 1f,
                green = 1f,
                blue = 1f,
            )
        // 同一站位、同一段，鞘必须比核离中心线更远
        val stations = CompactStructure.JET_SPINE_STATIONS
        val ringStart = (stations - 1) * segments
        val coreCentroid = centroidOf(core, ringStart, segments)
        val sheathCentroid = centroidOf(sheath, ringStart, segments)
        val base = (ringStart + segments / 4) * 3
        val coreDistance = distanceTo(
            core.positions[base], core.positions[base + 1], core.positions[base + 2],
            coreCentroid[0], coreCentroid[1], coreCentroid[2],
        )
        val sheathDistance = distanceTo(
            sheath.positions[base], sheath.positions[base + 1], sheath.positions[base + 2],
            sheathCentroid[0], sheathCentroid[1], sheathCentroid[2],
        )
        assertTrue("鞘必须包住核（$sheathDistance > $coreDistance）", sheathDistance > coreDistance)
    }

    @Test
    fun `同参数逐位相同`() {
        val a = coreMesh()
        val b = coreMesh()
        assertTrue(a.positions.contentEquals(b.positions))
        assertTrue(a.indices.contentEquals(b.indices))
        assertTrue(a.colors.contentEquals(b.colors))
    }

    @Test
    fun `非法参数返回空网格`() {
        val empty = buildJetMesh(0.0, -1.0, 1f, 1f, 1f)
        assertEquals(0, empty.vertexCount)
        assertEquals(0, empty.triangleCount)
        val nan = buildJetMesh(Double.NaN, 0.4, 1f, 1f, 1f)
        assertEquals(0, nan.vertexCount)
    }

    @Test
    fun `网格不超出结构包络球`() {
        // 深度压缩按结构包络球摆位；网格若有顶点超出它，就会比窗平面更近、插进房间。
        // 包络是解析最远点（连续圆环），所以这里用严格不等号也不该有容差问题。
        val mesh = coreMesh()
        val envelope = CompactStructure.structureRadii
        for (vertex in 0 until mesh.vertexCount) {
            val base = vertex * 3
            val distance = sqrt(
                mesh.positions[base] * mesh.positions[base] +
                    mesh.positions[base + 1] * mesh.positions[base + 1] +
                    mesh.positions[base + 2] * mesh.positions[base + 2],
            ).toDouble()
            assertTrue("顶点距原点 $distance 超出包络 $envelope", distance <= envelope + 1e-4)
        }
    }

    /** 某一圈顶点的质心（网格位置，单位 = 星体半径）。 */
    private fun centroidOf(mesh: StarMeshData, firstVertex: Int, count: Int): DoubleArray {
        var x = 0.0
        var y = 0.0
        var z = 0.0
        for (index in 0 until count) {
            val base = (firstVertex + index) * 3
            x += mesh.positions[base]
            y += mesh.positions[base + 1]
            z += mesh.positions[base + 2]
        }
        return doubleArrayOf(x / count, y / count, z / count)
    }

    /** 两点距离（Float 入参、Double 出参）。 */
    private fun distanceTo(
        x: Float,
        y: Float,
        z: Float,
        cx: Double,
        cy: Double,
        cz: Double,
    ): Double {
        val dx = x - cx
        val dy = y - cy
        val dz = z - cz
        return sqrt((dx * dx + dy * dy + dz * dz).toDouble())
    }
}
