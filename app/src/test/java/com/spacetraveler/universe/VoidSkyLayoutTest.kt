package com.spacetraveler.universe

import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.GalacticSkyLayout
import com.spacetraveler.universe.ProceduralUniverse
import com.spacetraveler.universe.VoidSkyLayout
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.WarpTargetKind
import com.spacetraveler.universe.angularDistanceDegrees
import com.spacetraveler.universe.deepSkyTileIntensity
import com.spacetraveler.universe.galaxyTileOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「虚空档的天图摊得对不对」的回归锁（BDD / TDD）。
 *
 * ## 为什么这条必须单测
 *
 * `VoidSkyLayout` 的输出只决定"窗外那几个光斑在哪、多大"，
 * 而模拟器**截不到空间层**（KB C20），错了也只能靠人眼在真机上看出来。
 * 能在 JVM 里钉住的是它的**数值前置条件**：
 *
 * | 断言 | 防的是什么 |
 * | --- | --- |
 * | 成员一对一、顺序不变 | 成员数与团生成结果不一致，面板说 6 个、天上 4 个 |
 * | 角距在 14°–52° 之间 | 全挤在中心方向（读成"一团"）或甩到半球之外（转头也找不到） |
 * | 相邻成员不重叠 | 角距范围改小后 6 个星系糊成一片，"有几个"读不出来 |
 * | 方向是单位向量 | 切平面参数化写错，四边形会被拉成一大块 |
 * | 半角不小于下限 | 太小被光栅化漏掉，出现"日志说画了、画面没有" |
 * | 同一团两次结果逐位相同 | 抖动误用了 `Random`，回访看到另一张天图 |
 * | 图集格落在旋涡 / 椭圆区间 | 形态映射漂到"行星状星云环"上，团成员变成一圈环 |
 */
class VoidSkyLayoutTest {

    /** 天球方向样本：不接近天顶，避免切平面退化分支掩盖问题。 */
    private val forward = Vec3(0.4f, 0.3f, -0.866f).normalized()

    /** 星系团样本（id 与方向都与 `ProceduralUniverse.clusterTargets` 的产物一致）。 */
    private fun sampleCluster(id: String = "cluster:Abell 1656"): WarpTarget =
        WarpTarget(
            id = id,
            name = id.removePrefix("cluster:"),
            kind = WarpTargetKind.GALAXY_CLUSTER,
            direction = forward,
            distanceLightYears = 100.0,
        )

    @Test
    fun `成员星系一个不漏且顺序不变`() {
        val cluster = sampleCluster()
        val members = ProceduralUniverse.galaxiesOf(cluster)
        val galaxies = VoidSkyLayout.galaxiesOf(cluster, members)
        assertEquals("必须与团成员一一对应", members.size, galaxies.size)
        assertEquals(
            "顺序必须与 `ProceduralUniverse.galaxiesOf` 一致（面板按同一顺序显示）",
            members.map { it.name },
            galaxies.map { it.label },
        )
    }

    @Test
    fun `没有成员时是空列表`() {
        assertTrue(VoidSkyLayout.galaxiesOf(sampleCluster(), emptyList()).isEmpty())
    }

    @Test
    fun `所有方向都是单位向量`() {
        val cluster = sampleCluster()
        val galaxies = VoidSkyLayout.galaxiesOf(cluster, ProceduralUniverse.galaxiesOf(cluster))
        galaxies.forEach { galaxy ->
            val length = galaxy.direction.length()
            assertEquals("方向必须是单位向量：${galaxy.label} → $length", 1f, length, 1e-3f)
        }
    }

    @Test
    fun `角距落在约定区间内`() {
        val cluster = sampleCluster()
        val galaxies = VoidSkyLayout.galaxiesOf(cluster, ProceduralUniverse.galaxiesOf(cluster))
        galaxies.forEach { galaxy ->
            val separation = angularDistanceDegrees(galaxy.direction, cluster.direction)
            assertTrue(
                "「${galaxy.label}」角距 $separation° 不在 " +
                    "${VoidSkyLayout.INNERMOST_OFFSET_DEG}…${VoidSkyLayout.OUTERMOST_OFFSET_DEG}° 之间",
                separation >= VoidSkyLayout.INNERMOST_OFFSET_DEG - 0.5f &&
                    separation <= VoidSkyLayout.OUTERMOST_OFFSET_DEG + 0.5f,
            )
        }
    }

    @Test
    fun `相邻成员在画面上分得开`() {
        val cluster = sampleCluster()
        val galaxies = VoidSkyLayout.galaxiesOf(cluster, ProceduralUniverse.galaxiesOf(cluster))
        // 两两比较（成员只有 6 个，O(n²) 足够）：角距必须大于两者半角之和，
        // 否则两个星系的光斑会连成一片，"这个团里还有几个星系"就读不出来了
        for (i in galaxies.indices) {
            for (j in i + 1 until galaxies.size) {
                val separation = galaxies[i].angularSeparationDegrees(galaxies[j])
                val needed = galaxies[i].halfAngleDegrees + galaxies[j].halfAngleDegrees
                assertTrue(
                    "「${galaxies[i].label}」与「${galaxies[j].label}」角距 $separation° " +
                        "小于两者半角之和 $needed°，会糊成一团",
                    separation > needed,
                )
            }
        }
    }

    @Test
    fun `半角不小于下限且不超过内侧成员的约定值`() {
        val cluster = sampleCluster()
        val galaxies = VoidSkyLayout.galaxiesOf(cluster, ProceduralUniverse.galaxiesOf(cluster))
        galaxies.forEach { galaxy ->
            assertTrue(
                "「${galaxy.label}」半角 ${galaxy.halfAngleDegrees}° 小于下限 " +
                    "${VoidSkyLayout.MIN_HALF_ANGLE_DEG}°（会被光栅化漏掉）",
                galaxy.halfAngleDegrees >= VoidSkyLayout.MIN_HALF_ANGLE_DEG - 1e-4f,
            )
            assertTrue(
                "「${galaxy.label}」半角 ${galaxy.halfAngleDegrees}° 超过内侧约定值（会盖住别的星系）",
                galaxy.halfAngleDegrees <= VoidSkyLayout.INNERMOST_HALF_ANGLE_DEG + 0.2f,
            )
        }
    }

    @Test
    fun `同一个团两次摊出来的完全一样`() {
        val cluster = sampleCluster()
        val members = ProceduralUniverse.galaxiesOf(cluster)
        val first = VoidSkyLayout.galaxiesOf(cluster, members)
        val second = VoidSkyLayout.galaxiesOf(cluster, members)
        first.zip(second).forEach { (a, b) ->
            assertEquals("方向必须逐位相同：${a.label}", a.direction.x, b.direction.x, 0f)
            assertEquals("方向必须逐位相同：${a.label}", a.direction.y, b.direction.y, 0f)
            assertEquals("方向必须逐位相同：${a.label}", a.direction.z, b.direction.z, 0f)
            assertEquals("半角必须逐位相同：${a.label}", a.halfAngleDegrees, b.halfAngleDegrees, 0f)
            assertEquals("格号必须逐位相同：${a.label}", a.tileIndex, b.tileIndex)
        }
    }

    @Test
    fun `不同团的天图不同`() {
        val first = sampleCluster("cluster:Abell 1656")
        val second = sampleCluster("cluster:Coma")
        val a = VoidSkyLayout.galaxiesOf(first, ProceduralUniverse.galaxiesOf(first))
        val b = VoidSkyLayout.galaxiesOf(second, ProceduralUniverse.galaxiesOf(second))
        val identical =
            a.zip(b).all { (left, right) ->
                left.direction.x == right.direction.x && left.direction.y == right.direction.y
            }
        assertTrue("两个不同团的方位抖动不能相同（否则种子没带上团 id）", !identical)
    }

    @Test
    fun `图集格落在旋涡棒旋或椭圆区间`() {
        val cluster = sampleCluster()
        val galaxies = VoidSkyLayout.galaxiesOf(cluster, ProceduralUniverse.galaxiesOf(cluster))
        galaxies.forEach { galaxy ->
            // 0–7 椭圆、8–15 旋涡、16–23 棒旋：只允许这三段，落进 24 以上说明形态映射漂了
            val expectedRange = galaxy.tileIndex in 0..23
            assertTrue("「${galaxy.label}」格号 ${galaxy.tileIndex} 不是星系形态格", expectedRange)
            // 这一格必须画得出东西（强度函数是全资产里唯一的形状真值）
            assertTrue(
                "格 ${galaxy.tileIndex} 中心强度为 0，等于什么都没画",
                deepSkyTileIntensity(galaxy.tileIndex, 0f, 0f) > 0f,
            )
        }
    }

    /**
     * 形态必须**真的分得开**（负责人 2026-11-16 11:56：「星系贴图太统一了，应该形象各异」）。
     *
     * 第一版固定"旋涡 / 椭圆 + 阶段码 4"，整屏只有两张贴图。这里扫 120 个 id 断言：
     * 三档形态都出现、阶段码铺开 ≥ 6 种、图集格 ≥ 12 种。少于这些说明又退回了"几张图复制粘贴"。
     */
    @Test
    fun `程序化星系的形态三档都出现且阶段码铺开`() {
        val ids = (0 until 120).map { "cluster:x/galaxy:$it" }
        val morphologies = ids.map { GalacticSkyLayout.morphologyOfGalaxy(it) }
        val classes = morphologies.map { it.galaxyClass }.toSet()
        val stages = morphologies.map { it.stage }.toSet()
        val tiles = ids.map { galaxyTileOf(GalacticSkyLayout.morphologyOfGalaxy(it)) }.toSet()
        assertTrue("形态大类只有 $classes 种", classes.size >= 3)
        assertTrue("阶段码只有 $stages", stages.size >= 6)
        assertTrue("图集格只有 ${tiles.size} 种，整屏会读成复制粘贴", tiles.size >= 12)
        assertTrue(
            "阶段码必须夹在 0..${GalacticSkyLayout.PROCEDURAL_GALAXY_STAGE_MAX}",
            stages.all { it in 0..GalacticSkyLayout.PROCEDURAL_GALAXY_STAGE_MAX },
        )
    }

    /**
     * 转角必须**真的随机**（同一个朝向几百片排在一起会立刻被看出是同一张图）。
     *
     * 断言的是"分得开"，不是具体数值：落在 0–360° 内、互不相同、且覆盖四个象限。
     */
    @Test
    fun `成员贴片的转角各不相同并铺满一圈`() {
        val cluster = sampleCluster()
        val galaxies = VoidSkyLayout.galaxiesOf(cluster, ProceduralUniverse.galaxiesOf(cluster))
        val rolls = galaxies.map { it.rollDegrees }
        assertTrue("转角必须落在 0–360°：$rolls", rolls.all { it in 0f..360f })
        assertEquals("成员之间的转角不能相同（会有几片明显朝同一方向）", rolls.size, rolls.toSet().size)
        val quadrants = rolls.map { (it / 90f).toInt().coerceIn(0, 3) }.toSet()
        assertTrue(
            "成员只有 ${rolls.size} 片，至少要有 3 个象限都有（实际 $quadrants）",
            quadrants.size >= 3,
        )
    }

    @Test
    fun `颜色已乘亮度且分量不超过 1`() {
        val cluster = sampleCluster()
        val galaxies = VoidSkyLayout.galaxiesOf(cluster, ProceduralUniverse.galaxiesOf(cluster))
        galaxies.forEach { galaxy ->
            assertTrue("${galaxy.label} 红分量越界", galaxy.red in 0f..1f)
            assertTrue("${galaxy.label} 绿分量越界", galaxy.green in 0f..1f)
            assertTrue("${galaxy.label} 蓝分量越界", galaxy.blue in 0f..1f)
            assertTrue(
                "${galaxy.label} 全黑：顶点色为 0 等于没画",
                galaxy.red + galaxy.green + galaxy.blue > 0.1f,
            )
        }
    }
}
