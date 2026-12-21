package com.spacetraveler.surface

import com.spacetraveler.celestial.appearance.CloudField
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.Icosphere
import com.spacetraveler.planet.BodyScale
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `SphereProxy` 的**视觉事实锁**（`design/landing-and-terrain.md` §10 S2）。
 *
 * ## 为什么这些能被单测锁住
 *
 * S2 的验收原话是"人眼：靠近行星时它长到 60° 且**边缘是圆的**；退回 12° 贴片时无跳变"。
 * "看起来圆"看似只能看，但它等价于两条可算的性质：
 *
 * 1. 所有顶点都在**单位球面上**（否则轮廓会变成多边形或椭圆）；
 * 2. 三角形的**绕向朝外**（否则整块被背面剔除，什么都看不见）。
 *
 * 角径那半也可以用 `tan(θ) × 距离` 精确锁住 —— 已锁，见 `renderRadiusM`。
 * 剩下真正需要人眼的只有"换带时有没有闪"（要等 S4 的交叉淡入）。
 */
class SphereProxyTest {

    /** 参照地球：有大气，色板会走"水体 + 平原"这一支。 */
    private val earth = BodyScale.fromRadiusEarth(1.0, 1.0, hasAtmosphere = true, seed = 991L)

    /** 太阳方向：斜射，保证有明暗分界（否则半球全黑，绕向错也看不出来）。 */
    private val sunDirection = DoubleVec3(0.5, 0.4, -0.76).normalized()

    /** 地形场（只用于顶点色，不影响几何）。 */
    private val field = TerrainHeightField.forBody(earth)

    /** 实际三角面到球心的最小距离。保留符号，同时检查所有面的绕向。 */
    private fun inradius(level: Int): Double {
        val vertices = Icosphere.vertices(level)
        val indices = Icosphere.indices(level)
        return (indices.indices step 3).minOf { i ->
            val a = vertices[indices[i]]
            val b = vertices[indices[i + 1]]
            val c = vertices[indices[i + 2]]
            a.dot((b - a).cross(c - a).normalized())
        }
    }

    @Test
    fun `任意相对旋转下内球顶点都在两档外球面以内`() {
        val level = SphereProxy.OCCLUDER_SUBDIVISION
        assertEquals(1280, Icosphere.indices(level).size / 3)
        val radius = SphereProxy.OCCLUDER_RADIUS_RATIO
        val maxRadius = Icosphere.vertices(level).maxOf { it.length() } * radius
        for (outer in listOf(SphereProxy.COARSE_SUBDIVISION, SphereProxy.FINE_SUBDIVISION)) {
            assertTrue(inradius(outer) - maxRadius >= .018)
        }
    }

    @Test
    fun `内球减面后在六十度半角内保留至少九成二的立体角覆盖`() {
        val inner = inradius(SphereProxy.OCCLUDER_SUBDIVISION) * SphereProxy.OCCLUDER_RADIUS_RATIO
        for (degrees in 2..60) {
            val angle = Math.toRadians(degrees.toDouble())
            val covered = kotlin.math.asin(inner * kotlin.math.sin(angle))
            val fraction = (1 - kotlin.math.cos(covered)) / (1 - kotlin.math.cos(angle))
            assertTrue("half=$degrees coverage=$fraction", fraction >= .92)
        }
    }

    /** 粗档：5,120 个三角形、2,562 个顶点（二十面体细分 4 次）。 */
    @Test
    fun `粗档球面代理规模正确`() {
        val mesh = SphereProxy.build(SphereProxy.COARSE_SUBDIVISION, field, earth, sunDirection)
        assertEquals(5_120, mesh.triangleCount)
        assertEquals(2_562, mesh.vertexCount)
    }

    /** 细档：20,480 个三角形、10,242 个顶点（细分 5 次）。 */
    @Test
    fun `细档球面代理规模正确`() {
        val mesh = SphereProxy.build(SphereProxy.FINE_SUBDIVISION, field, earth, sunDirection)
        assertEquals(20_480, mesh.triangleCount)
        assertEquals(10_242, mesh.vertexCount)
    }

    /** 所有顶点必须在单位球面上（这是"边缘是圆的"的前提）。 */
    @Test
    fun `所有顶点落在单位球面上`() {
        val mesh = SphereProxy.build(SphereProxy.COARSE_SUBDIVISION, field, earth, sunDirection)
        for (vertex in 0 until mesh.vertexCount) {
            val base = vertex * 3
            val length =
                kotlin.math.sqrt(
                    (
                        mesh.positions[base].toDouble() * mesh.positions[base] +
                            mesh.positions[base + 1].toDouble() * mesh.positions[base + 1] +
                            mesh.positions[base + 2].toDouble() * mesh.positions[base + 2]
                    ),
                )
            assertEquals("顶点 $vertex 不在单位球面上", 1.0, length, 1e-6)
        }
    }

    /** 三角形必须逆时针朝外（否则整个代理被背面剔除，窗外什么都没有）。 */
    @Test
    fun `所有三角形绕向朝外`() {
        val mesh = SphereProxy.build(SphereProxy.COARSE_SUBDIVISION, field, earth, sunDirection)
        for (triangle in 0 until mesh.triangleCount) {
            val a = vertex(mesh, mesh.indices[triangle * 3])
            val b = vertex(mesh, mesh.indices[triangle * 3 + 1])
            val c = vertex(mesh, mesh.indices[triangle * 3 + 2])
            val normal = DoubleVec3.cross(b - a, c - a)
            // 球心在原点：外向就是顶点本身的方向
            val centroid = (a + b + c) * (1.0 / 3.0)
            assertTrue(
                "第 $triangle 个三角形绕向朝内（dot=${DoubleVec3.dot(normal, centroid)}）",
                DoubleVec3.dot(normal, centroid) > 0.0,
            )
        }
    }

    /** 相位基必须是正交右手系，且 `outward` 就是输入方向。 */
    @Test
    fun `相位基正交且保留朝向`() {
        val directions =
            listOf(
                DoubleVec3(0.0, 1.0, 0.0),
                DoubleVec3(0.0, -1.0, 0.0),
                DoubleVec3(1.0, 0.0, 0.0),
                DoubleVec3(0.3, 0.5, -0.81).normalized(),
                DoubleVec3(-0.7, 0.02, 0.71).normalized(),
            )
        for (direction in directions) {
            val basis = SphereProxy.phaseBasis(direction * 3.0)
            assertEquals(
                "outward 必须保留输入的朝向",
                0.0,
                basis.outward.distanceTo(direction.normalized()),
                1e-12,
            )
            assertTrue("方向 ${direction.describe()} 的相位基不是正交右手系", basis.isValid())
        }
    }

    /** 同一方向必须给出同一相位（否则天体会绕视线慢慢自转）。 */
    @Test
    fun `同一方向相位可复现`() {
        val direction = DoubleVec3(0.2, -0.4, 0.89).normalized()
        val first = SphereProxy.phaseBasis(direction)
        val second = SphereProxy.phaseBasis(direction)
        assertEquals(0.0, first.east.distanceTo(second.east), 0.0)
        assertEquals(0.0, first.north.distanceTo(second.north), 0.0)
    }

    /**
     * 正对球心时，渲染半径必须等于 `sin(θ) × 距离`（视锥与球相切的定义式）。
     *
     * 60° 这个点特别标出来：`sin 60° = 0.866`，而旧的 `tan 60° = 1.732` 会得到
     * 两倍大、眼睛直接落进球内 —— 2026-11-03 修的缺陷。
     */
    @Test
    fun `渲染半径按 sin 而非 tan`() {
        assertEquals(0.8660254, SphereProxy.renderRadiusM(1.0, Math.toRadians(60.0)), 1e-6)
        assertEquals(6.3639610, SphereProxy.renderRadiusM(9.0, Math.toRadians(45.0)), 1e-6)
    }

    /** 细分级别选择：40° 是粗/细的分界（依据见 `SphereProxy` 类注释的弓高估算）。 */
    @Test
    fun `细分级别按张角切换`() {
        assertEquals(SphereProxy.COARSE_SUBDIVISION, SphereProxy.subdivisionForHalfAngle(Math.toRadians(39.9)))
        assertEquals(SphereProxy.FINE_SUBDIVISION, SphereProxy.subdivisionForHalfAngle(Math.toRadians(40.0)))
        assertEquals(SphereProxy.FINE_SUBDIVISION, SphereProxy.subdivisionForHalfAngle(Math.toRadians(60.0)))
    }

    /** 粗档的平均边长应约 4.3°（这是"边缘弓高 < 0.5 px"的算术依据）。 */
    @Test
    fun `粗档平均边长约四度三`() {
        val edgeDegrees = Math.toDegrees(SphereProxy.edgeAngleRad(SphereProxy.COARSE_SUBDIVISION))
        assertEquals(4.3, edgeDegrees, 0.15)
        val fineDegrees = Math.toDegrees(SphereProxy.edgeAngleRad(SphereProxy.FINE_SUBDIVISION))
        assertEquals(2.15, fineDegrees, 0.1)
    }

    /** 顶点色必须在可显示范围内（低通采样若溢出会得到发白的球）。 */
    @Test
    fun `顶点色在可显示范围内`() {
        val mesh = SphereProxy.build(SphereProxy.COARSE_SUBDIVISION, field, earth, sunDirection)
        for (index in 0 until mesh.colors.size) {
            assertTrue("颜色分量 ${mesh.colors[index]} 越界", mesh.colors[index] in 0f..1f)
        }
    }

    /**
     * 大陆层在**代理顶点间距**上必须连续 —— 这是"顶点色不抖"的数值依据。
     *
     * 判据：取相距一个代理边长的两个方向（`SphereProxy.COARSE_SUBDIVISION` 的边长约 4.3°），
     * 大陆层的变化必须远小于振幅本身。若它退化成独立随机值（典型的"花斑球"），
     * 相邻顶点的高度差会达到 `2 × 振幅` 的量级，这条立刻失败。
     *
     * 为什么比高度而不是比颜色：颜色经过生物群系分段量化后，两个采样点经常落进同一档，
     * 得到 `0 < 0` 的平局 —— 那种断言会随断点位置随机通过或失败，不可作为判据。
     *
     * 为什么不再断言"大陆层比完整高度平稳"：迁入的频带表里 95 km 山脊带的振幅
     * （1,600 m）比 26 km 丘陵带（550 m）大得多，两者的相对变化不再单调。
     * 代理真正需要的是"在 4.3° 尺度上连续"，而不是"永远比另一种采样小"。
     */
    @Test
    fun `大陆层在代理顶点间距上连续`() {
        val samples =
            listOf(
                DoubleVec3(0.2, 0.9, 0.39).normalized(),
                DoubleVec3(-0.6, 0.3, 0.74).normalized(),
                DoubleVec3(0.85, -0.2, -0.49).normalized(),
                DoubleVec3(-0.1, -0.95, 0.3).normalized(),
                DoubleVec3(0.55, 0.55, 0.63).normalized(),
                DoubleVec3(0.02, 0.3, -0.95).normalized(),
            )
        val offsetRad = SphereProxy.edgeAngleRad(SphereProxy.COARSE_SUBDIVISION)
        for (direction in samples) {
            val east = DoubleVec3.cross(DoubleVec3.NORTH_POLE, direction).normalized()
            val neighbour = (direction + east * offsetRad).normalized()
            val continentChange = diff(field.continentHeightM(direction), field.continentHeightM(neighbour))
            assertTrue(
                "方向 ${direction.describe()} 处：一个顶点间距内大陆层变化 $continentChange 太大（振幅 ${field.amplitudeM}）",
                continentChange < field.amplitudeM * 0.9,
            )
        }
    }

    /**
     * 球面代理的顶点色必须取自**大陆层**（而不是 `heightM`）。
     *
     * 这条是接线检查：一旦有人把 `build` 绕开 `vertexColorAt` 直接采完整高度，
     * 球面就会变成花斑球，而画面上的退化不会报错，只有这条能抓住。
     */
    @Test
    fun `顶点色取自大陆层配色`() {
        val mesh = SphereProxy.build(SphereProxy.COARSE_SUBDIVISION, field, earth, sunDirection)
        for (vertex in 0 until minOf(mesh.vertexCount, 300)) {
            val base = vertex * 3
            val direction =
                DoubleVec3(
                    mesh.positions[base].toDouble(),
                    mesh.positions[base + 1].toDouble(),
                    mesh.positions[base + 2].toDouble(),
                )
            // 与 `build` 用同一个云采样器：有大气时顶点色里叠了云，
            // 这条测的是"配色路径没被绕开"，不是"云没加"
            val expected =
                SphereProxy.vertexColorAt(
                    field,
                    earth,
                    sunDirection,
                    direction,
                    CloudField.Sampler(earth.seed),
                )
            // 1e-5：网格顶点位置是 Float，反解出的方向与原始 double 方向有 ~1e-7 的差；
            // 迁入高度场的梯度更陡，这点角度误差在颜色上放大到 1e-6 量级（旧公式是 1e-7）。
            assertEquals("顶点 $vertex 的红通道", expected.red.toDouble(), mesh.colors[base].toDouble(), 1e-5)
            assertEquals("顶点 $vertex 的绿通道", expected.green.toDouble(), mesh.colors[base + 1].toDouble(), 1e-5)
            assertEquals("顶点 $vertex 的蓝通道", expected.blue.toDouble(), mesh.colors[base + 2].toDouble(), 1e-5)
        }
    }

    /** 两个数的绝对差。 */
    private fun diff(first: Double, second: Double): Double = kotlin.math.abs(first - second)

    /**
     * 球面代理不能是一片单色：顶点色必须有明显变化，否则"有地貌的球"不成立。
     *
     * 判据取"最亮与最暗的差"：只要有大陆、海洋与高地的分区，某个通道的取值范围就很宽。
     */
    @Test
    fun `顶点色有明显的地貌分区`() {
        val mesh = SphereProxy.build(SphereProxy.COARSE_SUBDIVISION, field, earth, sunDirection)
        var minChannel = Float.MAX_VALUE
        var maxChannel = -Float.MAX_VALUE
        for (index in 0 until mesh.colors.size) {
            minChannel = minOf(minChannel, mesh.colors[index])
            maxChannel = maxOf(maxChannel, mesh.colors[index])
        }
        assertTrue(
            "顶点色取值范围太窄（$minChannel..$maxChannel），看不出海陆或高地",
            maxChannel - minChannel > 0.15f,
        )
    }

    /** 零向量相位方向必须立刻失败，而不是静默给出任意朝向。 */
    @Test(expected = IllegalArgumentException::class)
    fun `零向量相位方向被拒绝`() {
        SphereProxy.phaseBasis(DoubleVec3.ZERO)
    }

    /** 取第 [index] 个顶点的位置（单位球）。 */
    private fun vertex(mesh: SphereProxyMesh, index: Int): DoubleVec3 {
        val base = index * 3
        return DoubleVec3(
            mesh.positions[base].toDouble(),
            mesh.positions[base + 1].toDouble(),
            mesh.positions[base + 2].toDouble(),
        )
    }
}
