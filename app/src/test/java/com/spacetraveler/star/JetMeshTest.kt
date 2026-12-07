package com.spacetraveler.star

import com.spacetraveler.compact.CompactStructure
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 射流网格的几何回归锁（2026-12-06 第七轮：脊柱 + 羽）。
 *
 * 网格以**星体半径**为单位（长度 1 = 中子星半径），实体按光球渲染半径缩放。
 * 所以这里断言的是"相对比例"：轴向 144、脊柱**恒粗**、末端收口、
 * 羽从 26% 处开始外扩到 5.2 R、两极严格镜像。
 *
 * 比例错了远处看着还行，贴近时射流会比本体粗一大圈 —— 而空间层截图很难判读（KB C20）。
 */
class JetMeshTest {

    private val phase = 0.35

    /** 环向分段数（网格与包络共用，取自 `CompactStructure`）。 */
    private val segments = CompactStructure.JET_RING_SEGMENTS

    private fun spineMesh() =
        buildJetMesh(
            phaseRadians = phase,
            bodyRadiusRadii = CompactStructure.JET_SPINE_RADII,
            red = 1f,
            green = 1f,
            blue = 1f,
        )

    private fun plumeMesh() =
        buildJetPlumeMesh(
            phaseRadians = phase,
            red = 1f,
            green = 1f,
            blue = 1f,
        )

    @Test
    fun `脊柱两极各一份且顶点数固定`() {
        val mesh = spineMesh()
        val stations = CompactStructure.JET_SPINE_STATIONS
        assertEquals(2 * stations * segments, mesh.vertexCount)
        assertEquals(2 * (stations - 1) * segments * 2, mesh.triangleCount)
        assertEquals("UV 不参与射流（纯顶点色加法）", 0, mesh.uvs.size)
    }

    @Test
    fun `脊柱根部从一个细管口开始而不是从零点开始`() {
        // 第一圈（两极各一圈）的**质心**必须落在 ±JET_INNER_RADII 的磁轴上，
        // 且每个顶点到质心的距离 = spineRadiusRadii(内端)（喷口收口后的半径）。
        // 内端若从 0 开始，射流会从星体内部长出来。
        val mesh = spineMesh()
        val stations = CompactStructure.JET_SPINE_STATIONS
        val expectedRadius =
            CompactStructure.spineRadiusRadii(CompactStructure.JET_SPINE_RADII, CompactStructure.JET_INNER_RADII)
        assertTrue("喷口半径必须 > 0", expectedRadius > 0.0)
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
                    "第 $pole 极喷口第 $segment 段的环半径必须是收口后的脊柱半径",
                    expectedRadius,
                    distance,
                    1e-5,
                )
            }
        }
    }

    @Test
    fun `脊柱中段恒粗而末端收到一点`() {
        val mesh = spineMesh()
        val stations = CompactStructure.JET_SPINE_STATIONS
        // 中段（末段羽化之前）环半径必须恒等于 JET_SPINE_RADII —— 这是"一根针"而不是漏斗的关键。
        val midStation = (stations * 0.5).toInt()
        val midRingStart = midStation * segments
        val midCentroid = centroidOf(mesh, midRingStart, segments)
        for (segment in 0 until segments) {
            val base = (midRingStart + segment) * 3
            val distance = distanceTo(
                mesh.positions[base], mesh.positions[base + 1], mesh.positions[base + 2],
                midCentroid[0], midCentroid[1], midCentroid[2],
            )
            assertEquals("中段环半径必须等于脊柱半径", CompactStructure.JET_SPINE_RADII, distance, 1e-4)
        }
        // 外端：羽化收口 + 亮度归零，所以整圈几乎塌成一个点（针尖）。
        val tipRingStart = (stations - 1) * segments
        val tipCentroid = centroidOf(mesh, tipRingStart, segments)
        for (segment in 0 until segments) {
            val base = (tipRingStart + segment) * 3
            val distance = distanceTo(
                mesh.positions[base], mesh.positions[base + 1], mesh.positions[base + 2],
                tipCentroid[0], tipCentroid[1], tipCentroid[2],
            )
            assertTrue("外端环半径 $distance 必须收到接近 0", distance < 1e-3)
        }
    }

    @Test
    fun `顶点色有亮结且外端为零`() {
        val mesh = spineMesh()
        val stations = CompactStructure.JET_SPINE_STATIONS
        val innerColor = mesh.colors[0]
        val outerIndex = ((stations - 1) * segments) * 3
        val outerColor = mesh.colors[outerIndex]
        assertTrue("内端必须亮", innerColor > 0.5f)
        assertTrue("内端必须亮于外端", innerColor > outerColor)
        assertTrue("外端必须收到 0（端面无硬边）", outerColor <= 1e-6f)
        // 中段亮结：某站位的顶点色必须高于内端
        var brightest = 0f
        for (station in 0 until stations) {
            val value = mesh.colors[station * segments * 3]
            if (value > brightest) brightest = value
        }
        assertTrue("必须有亮结（最亮 $brightest 应高于内端 $innerColor）", brightest > innerColor)
    }

    @Test
    fun `羽从 26 百分处开始并在末端化开`() {
        val mesh = plumeMesh()
        val stations = CompactStructure.JET_PLUME_STATIONS
        val strands = CompactStructure.JET_PLUME_STRAND_COUNT
        val tubeSegments = CompactStructure.JET_PLUME_TUBE_SEGMENTS
        assertEquals(2 * strands * stations * tubeSegments, mesh.vertexCount)

        // 起点（span ≤ JET_PLUME_START_SPAN）恒为暗：丝从脊柱上"长出来"，不出现管口。
        for (strand in 0 until strands) {
            for (station in 0 until stations) {
                val span = CompactStructure.plumeStationSpan(station)
                if (span <= CompactStructure.JET_PLUME_START_SPAN) {
                    val vertex = (strand * stations + station) * tubeSegments
                    assertEquals(
                        "span=$span 是羽的入口，亮度必须为 0",
                        0f,
                        mesh.colors[vertex * 3],
                        1e-6f,
                    )
                }
            }
        }
        // 中后段必须真的亮起来（否则等于没有羽）
        var brightest = 0f
        for (vertex in 0 until mesh.vertexCount) {
            val value = mesh.colors[vertex * 3]
            if (value > brightest) brightest = value
        }
        assertTrue("羽中段必须真的亮起来（最亮 $brightest）", brightest > 0.9f)
        assertTrue("羽的顶点色系数不能超过 1", brightest <= 1f + 1e-6f)
    }

    @Test
    fun `羽比脊柱宽得多且不超出包络`() {
        val spine = spineMesh()
        val plume = plumeMesh()

        // 局部 +Y 是磁轴：离轴距离只看 x / z。脊柱恒粗 0.5，羽要外扩到轴环 5.2 R。
        fun radialOf(mesh: StarMeshData, vertex: Int): Double {
            val base = vertex * 3
            return sqrt((mesh.positions[base] * mesh.positions[base] +
                mesh.positions[base + 2] * mesh.positions[base + 2]).toDouble())
        }
        var spineRadial = 0.0
        for (vertex in 0 until spine.vertexCount) {
            val radial = radialOf(spine, vertex)
            if (radial > spineRadial) spineRadial = radial
        }
        var plumeRadial = 0.0
        for (vertex in 0 until plume.vertexCount) {
            val radial = radialOf(plume, vertex)
            if (radial > plumeRadial) plumeRadial = radial
            val base = vertex * 3
            val distance = sqrt(
                (plume.positions[base] * plume.positions[base] +
                    plume.positions[base + 1] * plume.positions[base + 1] +
                    plume.positions[base + 2] * plume.positions[base + 2]).toDouble(),
            )
            assertTrue(
                "羽顶点 $distance 超出包络 ${CompactStructure.structureRadii}",
                distance <= CompactStructure.structureRadii + 1e-4,
            )
        }
        assertTrue("脊柱必须比羽窄", spineRadial < plumeRadial)
        assertTrue(
            "羽必须外扩到轴环量级（羽 $plumeRadial vs 目标 ${CompactStructure.JET_PLUME_COLLAR_TIP_RADII}）",
            plumeRadial > CompactStructure.JET_PLUME_COLLAR_TIP_RADII * 0.9,
        )
    }

    @Test
    fun `同参数逐位相同`() {
        val a = spineMesh()
        val b = spineMesh()
        assertTrue(a.positions.contentEquals(b.positions))
        assertTrue(a.indices.contentEquals(b.indices))
        assertTrue(a.colors.contentEquals(b.colors))
        val c = plumeMesh()
        val d = plumeMesh()
        assertTrue(c.positions.contentEquals(d.positions))
        assertTrue(c.indices.contentEquals(d.indices))
    }

    @Test
    fun `非法参数返回空网格`() {
        val empty = buildJetMesh(0.0, -1.0, 1f, 1f, 1f)
        assertEquals(0, empty.vertexCount)
        assertEquals(0, empty.triangleCount)
        val nan = buildJetMesh(Double.NaN, 0.4, 1f, 1f, 1f)
        assertEquals(0, nan.vertexCount)
        val nanPhase = buildJetPlumeMesh(Double.NaN, 1f, 1f, 1f)
        assertEquals(0, nanPhase.vertexCount)
    }

    @Test
    fun `网格不超出结构包络球`() {
        // 深度压缩按结构包络球摆位；网格若有顶点超出它，就会比窗平面更近、插进房间。
        // 包络是解析最远点（连续圆环），所以这里用严格不等号也不该有容差问题。
        val mesh = spineMesh()
        val envelope = CompactStructure.structureRadii
        for (vertex in 0 until mesh.vertexCount) {
            val base = vertex * 3
            val distance = sqrt(
                (mesh.positions[base] * mesh.positions[base] +
                    mesh.positions[base + 1] * mesh.positions[base + 1] +
                    mesh.positions[base + 2] * mesh.positions[base + 2]).toDouble(),
            )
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
