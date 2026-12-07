package com.spacetraveler.universe

import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.GalacticSkyLayout
import com.spacetraveler.universe.PlanetarySystemGenerator
import com.spacetraveler.universe.ProceduralUniverse
import com.spacetraveler.universe.SkyBody
import com.spacetraveler.universe.SystemSkyLayout
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.WarpTargetKind
import com.spacetraveler.universe.angularDistanceDegrees
import com.spacetraveler.universe.evenlySpacedOffsetDegrees
import com.spacetraveler.universe.kelvinToRgb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「抵达星系 / 星系团后，窗外能不能看见核心与成员」的回归锁（BDD / TDD）。
 *
 * ## 这一层为什么必须单测
 *
 * 成员星系与成员恒星系都是 `ProceduralUniverse` 生成的，深空星表里**没有**它们的位置
 * （星表只有真实观测到的那 2000 多个天体），所以"抵达后画不出来"不会有任何平台日志，
 * 也不会抛异常 —— 只会是一片黑。能在 JVM 里钉住的只有**数值上看得见**的前置条件：
 *
 * | 断言 | 防的是什么 |
 * | --- | --- |
 * | 核心在正中心 | 抵达时船头已经对准目标，核心偏了说明切平面基算错 |
 * | 成员角距随序号递增、全在窗内 | 最外侧成员跑到 45° 半视场之外，玩家转头也找不到 |
 * | 成员互不重叠 | 角距范围改小之后 6 个星系糊成一团，"有几个"读不出来 |
 * | 核心比成员大、比成员亮 | 层级看得出来的唯一依据（屏幕上只有形状与亮度） |
 * | 同一目标两次结果相同 | 方位角抖动误用了 `Random`，回访看到另一张天图 |
 *
 * 与 `SystemSkyLayoutTest` 的分工：那边管行星系（主星 + 行星），这边管上面两个层级。
 */
class GalacticSkyLayoutTest {

    /** 天球方向样本：不接近天顶，避免切平面退化分支掩盖问题。 */
    private val forward = Vec3(0.4f, 0.3f, -0.866f).normalized()

    /** 星系团目标样本（id 形如 `ProceduralUniverse.clusterIdOf` 的产物）。 */
    private fun sampleCluster(id: String = "cluster:Abell 1656"): WarpTarget =
        WarpTarget(
            id = id,
            name = id.removePrefix("cluster:"),
            kind = WarpTargetKind.GALAXY_CLUSTER,
            direction = forward,
            distanceLightYears = 100.0,
        )

    /** 星系目标样本：用生成器的成员星系，方向距离都与真实调用一致。 */
    private fun sampleGalaxy(clusterIndex: Int = 0): WarpTarget =
        ProceduralUniverse.galaxiesOf(sampleCluster())[clusterIndex]

    @Test
    fun `星系团抵达给出核心加每颗成员星系`() {
        val cluster = sampleCluster()
        val galaxies = ProceduralUniverse.galaxiesOf(cluster)
        val bodies = GalacticSkyLayout.clusterBodiesOf(cluster, galaxies)
        assertEquals("必须是 1 个核心 + N 颗成员星系", galaxies.size + 1, bodies.size)
        assertFalse("核心不是恒星：给它 isStar 会被画成星芒", bodies.first().isStar)
        assertTrue("成员星系也不是恒星", bodies.drop(1).none { it.isStar })
    }

    @Test
    fun `星系抵达给出核球加每颗成员恒星系`() {
        val galaxy = sampleGalaxy()
        val systems = ProceduralUniverse.systemsOf(galaxy)
        val bodies = GalacticSkyLayout.galaxyBodiesOf(galaxy, systems)
        assertEquals("必须是 1 个核球 + N 个成员恒星系", systems.size + 1, bodies.size)
        assertFalse("星系核球不是恒星", bodies.first().isStar)
        assertTrue("成员恒星系必须按恒星画（isStar = true）", bodies.drop(1).all { it.isStar })
    }

    @Test
    fun `核心落在正中心`() {
        val cluster = sampleCluster()
        val core = GalacticSkyLayout.clusterBodiesOf(cluster, ProceduralUniverse.galaxiesOf(cluster)).first()
        assertEquals(
            "核心方向必须等于抵达时的船头方向",
            0f,
            angularDistanceDegrees(forward, core.direction),
            1e-4f,
        )
    }

    @Test
    fun `成员角距随序号递增且全部留在窗内`() {
        val cluster = sampleCluster()
        val galaxies = ProceduralUniverse.galaxiesOf(cluster)
        val members = GalacticSkyLayout.clusterBodiesOf(cluster, galaxies).drop(1)
        val core = GalacticSkyLayout.clusterBodiesOf(cluster, galaxies).first()
        members.forEachIndexed { index, body ->
            val separation = body.angularSeparationDegrees(core)
            val expected =
                evenlySpacedOffsetDegrees(
                    index = index,
                    count = members.size,
                    innermostDegrees = GalacticSkyLayout.CLUSTER_INNERMOST_OFFSET_DEG,
                    outermostDegrees = GalacticSkyLayout.CLUSTER_OUTERMOST_OFFSET_DEG,
                )
            assertEquals("第 $index 颗成员星系的角距", expected, separation, 0.05f)
            assertTrue(
                "第 $index 颗角距 ${separation}° 小于 ${GalacticSkyLayout.CLUSTER_INNERMOST_OFFSET_DEG}°，会被核心光晕吃掉",
                separation >= GalacticSkyLayout.CLUSTER_INNERMOST_OFFSET_DEG - 0.01f,
            )
            // 半视场 45°（整墙舷窗约 90°）：留出大量余量，轻微转头不会把成员转出去
            assertTrue(
                "第 $index 颗角距 ${separation}° 超出半视场 45°，跑到窗外了",
                separation <= 45f,
            )
        }
    }

    @Test
    fun `成员之间互不重叠`() {
        val cluster = sampleCluster()
        val members = GalacticSkyLayout.clusterBodiesOf(cluster, ProceduralUniverse.galaxiesOf(cluster)).drop(1)
        members.forEachIndexed { leftIndex, left ->
            members.drop(leftIndex + 1).forEachIndexed { rightOffset, right ->
                val separation = left.angularSeparationDegrees(right)
                val radiusSum = left.halfAngleDegrees + right.halfAngleDegrees
                assertTrue(
                    "成员 $leftIndex 与 ${leftIndex + rightOffset + 1} 只差 ${separation}°，" +
                        "两个半径之和 ${radiusSum}° —— 会糊成一个光斑",
                    separation > radiusSum,
                )
            }
        }
    }

    @Test
    fun `核心比成员更大更显眼`() {
        val cluster = sampleCluster()
        val bodies = GalacticSkyLayout.clusterBodiesOf(cluster, ProceduralUniverse.galaxiesOf(cluster))
        val core = bodies.first()
        bodies.drop(1).forEachIndexed { index, member ->
            assertTrue(
                "核心半角 ${core.halfAngleDegrees}° 不大于成员 ${member.halfAngleDegrees}°",
                core.halfAngleDegrees > member.halfAngleDegrees,
            )
            // 核心的面积大得多，即使单位面积更暗，总的"看得见的量"也必须更大
            assertTrue(
                "第 $index 个成员比核心还显眼（通量 ${member.visibleFlux()} > ${core.visibleFlux()}）",
                core.visibleFlux() > member.visibleFlux(),
            )
        }
    }

    @Test
    fun `同一个星系团每次摊开的排布完全一样`() {
        val cluster = sampleCluster()
        val first = GalacticSkyLayout.clusterBodiesOf(cluster, ProceduralUniverse.galaxiesOf(cluster))
        val second = GalacticSkyLayout.clusterBodiesOf(cluster, ProceduralUniverse.galaxiesOf(cluster))
        assertEquals("方位角抖动必须是确定性的（同一种子同一宇宙）", first, second)
    }

    @Test
    fun `不同星系团的成员方位角不同`() {
        val first = sampleCluster("cluster:Abell 1656")
        val second = sampleCluster("cluster:Abell 1689")
        val a = GalacticSkyLayout.clusterBodiesOf(first, ProceduralUniverse.galaxiesOf(first)).drop(1)
        val b = GalacticSkyLayout.clusterBodiesOf(second, ProceduralUniverse.galaxiesOf(second)).drop(1)
        assertNotEquals(
            "两个不同星团的成员方位角不应完全一致",
            a.map { it.direction },
            b.map { it.direction },
        )
    }

    @Test
    fun `成员恒星系用自己那颗星的颜色`() {
        val galaxy = sampleGalaxy()
        val systems = ProceduralUniverse.systemsOf(galaxy)
        val bodies = GalacticSkyLayout.galaxyBodiesOf(galaxy, systems).drop(1)
        bodies.forEachIndexed { index, body ->
            val generated = PlanetarySystemGenerator.generate(systems[index].id)
            val (red, green, blue) = kelvinToRgb(generated.starTemperatureK.toFloat())
            assertEquals("第 $index 个成员的红分量应是它那颗星的黑体色", red * 0.9f, body.red, 1e-3f)
            assertEquals("第 $index 个成员的绿分量应是它那颗星的黑体色", green * 0.9f, body.green, 1e-3f)
            assertEquals("第 $index 个成员的蓝分量应是它那颗星的黑体色", blue * 0.9f, body.blue, 1e-3f)
        }
    }

    @Test
    fun `顶点色在 0 到 1 之间`() {
        val cluster = sampleCluster()
        val clusterBodies = GalacticSkyLayout.clusterBodiesOf(cluster, ProceduralUniverse.galaxiesOf(cluster))
        val galaxy = sampleGalaxy()
        val galaxyBodies = GalacticSkyLayout.galaxyBodiesOf(galaxy, ProceduralUniverse.systemsOf(galaxy))
        (clusterBodies + galaxyBodies).forEachIndexed { index, body ->
            listOf(body.red, body.green, body.blue).forEach { channel ->
                assertTrue("第 $index 个天体的色值 $channel 超出 [0, 1]", channel in 0f..1f)
            }
        }
    }

    @Test
    fun `星系形态两种颜色都会出现`() {
        // 抽样 40 个 id：两种形态都必须出现，否则 tintOfGalaxy 的判据被写死成一种
        val tints = (0 until 40).map { GalacticSkyLayout.tintOfGalaxy("cluster:Abell 1656-G$it") }
        assertTrue("旋涡星系（偏蓝）从未出现", tints.any { it.blue > it.red })
        assertTrue("椭圆星系（偏橙）从未出现", tints.any { it.red > it.blue })
    }

    @Test
    fun `按目标层级分派`() {
        val cluster = sampleCluster()
        assertEquals(
            "星系团：核心 + 成员星系",
            1 + ProceduralUniverse.galaxiesOf(cluster).size,
            GalacticSkyLayout.bodiesOf(cluster).size,
        )
        val galaxy = sampleGalaxy()
        assertEquals(
            "星系：核球 + 成员恒星系",
            1 + ProceduralUniverse.systemsOf(galaxy).size,
            GalacticSkyLayout.bodiesOf(galaxy).size,
        )
        val system = WarpTarget(
            id = "cluster:Abell 1656-G1-S1",
            name = "测试恒星系",
            kind = WarpTargetKind.PLANETARY_SYSTEM,
            direction = forward,
            distanceLightYears = 1.0,
        )
        assertTrue(
            "行星系必须由 SystemSkyLayout 摊（这里返回空，避免同一份数据画两遍）",
            GalacticSkyLayout.bodiesOf(system).isEmpty(),
        )
    }

    @Test
    fun `零方向输入不会产生非法天体`() {
        val cluster = sampleCluster().copy(direction = Vec3.ZERO)
        val bodies = GalacticSkyLayout.bodiesOf(cluster)
        bodies.forEachIndexed { index, body ->
            val length =
                kotlin.math.sqrt(
                    body.direction.x * body.direction.x +
                        body.direction.y * body.direction.y +
                        body.direction.z * body.direction.z,
                )
            assertEquals("第 $index 个天体方向不是单位向量（长度 $length）", 1f, length, 1e-3f)
        }
    }

    /**
     * 近似"看得见的量"：色值之和 × 半角的平方（面积比例）。
     *
     * 加法混合下屏幕亮度 ≈ 色值，覆盖面积 ≈ 半角²，两者相乘才能比较"核心与成员谁更显眼"。
     * 只用色值会判错方向：核心是**大而暗**的弥散光，成员是**小而亮**的光斑。
     */
    private fun SkyBody.visibleFlux(): Float =
        (red + green + blue) * halfAngleDegrees * halfAngleDegrees
}
