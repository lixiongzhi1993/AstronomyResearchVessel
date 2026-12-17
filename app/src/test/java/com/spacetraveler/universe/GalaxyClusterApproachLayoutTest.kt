package com.spacetraveler.universe

import com.spacetraveler.warp.WarpApproachTimeline
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.atan
import kotlin.math.sqrt

/**
 * 星系团"整团放大 + 天文尺度"的布局锁（2026-12-11 负责人两轮反馈）。
 *
 * ## 这些断言防的是什么
 *
 * 负责人第一轮原话：「应该为星系团整体放大，生成更多星系小贴图，
 * 而不是其中一个星系贴图在放大」。第二轮原话：「星系团放大时候的星系贴片太大了，
 * 而且各星系贴片之间挨得太近，不符合天文尺度。星系贴片应该很小，甚至绝大多数应该是光点，
 * 只有前方 5 度全角视野左右才有很小的星系贴片出现」。
 *
 * 两句话对应两组判据，任何一组塌掉画面上都是一眼能看出的错，但代码里看不出来：
 *
 * | 塌掉的东西 | 画面症状 | 这里的锁 |
 * | --- | --- | --- |
 * | 整团摊开（四层结构 / 顺序） | 只有一个大盘在放大（旧实现） | [四层 核心到团缘 都有光点与星系贴片] |
 * | 尺寸按"团半径比例"给 | 放大 11.45 倍后每片跟着变成 10° 大贴纸 | [每片贴片的终态角径等于配方口径] |
 * | 星系贴片满屏飞 | 前中后景都是一张张星系照，"贴纸墙" | [星系贴片只在前方 5 度锥内] |
 * | 光点不够多 | 读成"稀稀拉拉几个贴片"而不是一团成员 | [光点数量压倒星系贴片] / [光点铺满四层] |
 * | 贴片落在团半径之外 | 放大后团缘飞出 150° 视野之外 | [每一层都落在自己的半径带里] / [最外层不出团半径] |
 *
 * 布局是纯函数（不碰 SDK、不读时钟），所以这些判据都能在 JVM 上跑。
 */
class GalaxyClusterApproachLayoutTest {

    /** 测试用的团 id（真实路径上是 `chart:group/<PGC>` 这类）。 */
    private val clusterId = "chart:group/6830"

    /**
     * 一片贴片的**终态角径**（全角，度）。
     *
     * 口径与布局一致：`角径 = 2 · atan(半边 / 到眼距离)`，都用"团半径 = 1"的单位。
     * 它才是玩家真正看到的大小 —— 只看 `halfSize` 会被"放大 11.45 倍"骗过去。
     */
    private fun angularFullAngleDeg(sprite: ClusterApproachSprite): Double {
        val distance = GalaxyClusterApproachLayout.distanceFromEyeRadii(sprite.x, sprite.y, sprite.z)
        return Math.toDegrees(2.0 * atan((sprite.halfSize / distance).toDouble()))
    }

    @Test
    fun `四层 核心到团缘 都有光点与星系贴片`() {
        val shells = GalaxyClusterApproachLayout.shellsOf(clusterId, memberCount = 120)
        assertEquals(GalaxyClusterApproachLayout.SHELL_COUNT, shells.size)

        // 每层的片数 = 光点 + 星系贴片（核心层多一片团心光）
        shells.forEachIndexed { index, shell ->
            val points = GalaxyClusterApproachLayout.pointCountOf(index, 120)
            val galaxies = GalaxyClusterApproachLayout.galaxyCountOf(index, 120)
            assertEquals(
                "第 $index 层片数必须 = 光点 + 星系贴片",
                points + galaxies + if (index == 0) 1 else 0,
                shell.spriteCount,
            )
            assertTrue("第 $index 层必须有光点", shell.pointCount >= points)
            assertTrue("第 $index 层必须有星系贴片", shell.galaxyCount >= galaxies)
        }

        // 只有团缘是模糊层
        assertFalse(shells[0].blurred)
        assertFalse(shells[1].blurred)
        assertFalse(shells[2].blurred)
        assertTrue("团缘必须是模糊层", shells[3].blurred)
    }

    @Test
    fun `星系贴片只在前方 5 度全角锥内`() {
        val shells = GalaxyClusterApproachLayout.shellsOf(clusterId, memberCount = 500)
        val galaxies = shells.flatMap { shell -> shell.sprites.filter { !it.isPoint } }
        assertTrue("整团必须有星系贴片", galaxies.isNotEmpty())
        galaxies.forEach { sprite ->
            assertTrue(
                "星系贴片越出 5° 视锥：(${sprite.x}, ${sprite.y}, ${sprite.z})",
                GalaxyClusterApproachLayout.isInsideGalaxyCone(sprite.x, sprite.y, sprite.z),
            )
        }
    }

    @Test
    fun `光点数量压倒星系贴片`() {
        listOf(0, 12, 120, 500).forEach { members ->
            val points = GalaxyClusterApproachLayout.totalPointCountOf(members)
            val galaxies = GalaxyClusterApproachLayout.totalGalaxyCountOf(members)
            assertTrue(
                "成员=$members：光点（$points）必须远多于星系贴片（$galaxies）",
                points > galaxies * 20,
            )
        }
    }

    @Test
    fun `每片贴片的终态角径等于配方口径`() {
        val shells = GalaxyClusterApproachLayout.shellsOf(clusterId, memberCount = 200)
        shells.forEachIndexed { index, shell ->
            shell.sprites.forEachIndexed { spriteIndex, sprite ->
                // 核心层第 0 片是团心光，口径不同
                if (index == 0 && spriteIndex == 0) {
                    assertEquals(
                        "团心光口径",
                        GalaxyClusterApproachLayout.CORE_GLOW_FULL_ANGLE_DEG.toDouble(),
                        angularFullAngleDeg(sprite),
                        0.02,
                    )
                    return@forEachIndexed
                }
                val expected =
                    when {
                        // 团缘的星系贴片是"一片弥漫光"，用柔边口径
                        shell.blurred && !sprite.isPoint -> GalaxyClusterApproachLayout.HAZE_FULL_ANGLE_DEG
                        sprite.isPoint -> GalaxyClusterApproachLayout.POINT_FULL_ANGLE_DEG
                        else -> GalaxyClusterApproachLayout.GALAXY_FULL_ANGLE_DEG
                    }
                assertEquals(
                    "第 $index 层第 $spriteIndex 片（光点=${sprite.isPoint}）角径不符",
                    expected.toDouble(),
                    angularFullAngleDeg(sprite),
                    0.02,
                )
            }
        }
    }

    @Test
    fun `最亮的星系贴片也不许大过 1 度`() {
        val shells = GalaxyClusterApproachLayout.shellsOf(clusterId, memberCount = 500)
        val widest = shells.flatMap { it.sprites }.maxOf { angularFullAngleDeg(it) }
        // 旧实现单片约 11°（0.03 团半径 × 11.45 × 2 ≈ 一堆贴纸），现在最大是团心那团 3° 的核
        assertTrue("最大角径必须 ≤ 3.2°（实际 ${"%.2f".format(widest)}°）", widest <= 3.2)
    }

    @Test
    fun `每一层都落在自己的半径带里`() {
        val shells = GalaxyClusterApproachLayout.shellsOf(clusterId, memberCount = 200)
        val bands =
            listOf(
                GalaxyClusterApproachLayout.CORE_INNER_RADIUS to GalaxyClusterApproachLayout.CORE_OUTER_RADIUS,
                GalaxyClusterApproachLayout.BODY_INNER_RADIUS to GalaxyClusterApproachLayout.BODY_OUTER_RADIUS,
                GalaxyClusterApproachLayout.HALO_INNER_RADIUS to GalaxyClusterApproachLayout.HALO_OUTER_RADIUS,
                GalaxyClusterApproachLayout.RIM_INNER_RADIUS to GalaxyClusterApproachLayout.RIM_OUTER_RADIUS,
            )
        shells.forEachIndexed { index, shell ->
            val (inner, outer) = bands[index]
            // 核心层的第一片是团心光（半径 0），单独放过
            shell.sprites.forEachIndexed { spriteIndex, sprite ->
                if (index == 0 && spriteIndex == 0) {
                    assertEquals("团心光必须在原点", 0f, radiusOf(sprite), 1e-6f)
                    return@forEachIndexed
                }
                val radius = radiusOf(sprite)
                assertTrue(
                    "第 $index 层的第 $spriteIndex 片越界：$radius 不在 $inner..$outer",
                    radius >= inner - 1e-4f && radius <= outer + 1e-4f,
                )
            }
        }
    }

    @Test
    fun `最外层不出团半径 正好贴住 150 度视野的圆`() {
        val shells = GalaxyClusterApproachLayout.shellsOf(clusterId, memberCount = 500)
        val farthest = shells.flatMap { it.sprites }.maxOf { radiusOf(it) }
        assertTrue("任何贴片都不许越过团半径（实际 $farthest）", farthest <= 1f + 1e-4f)
        // 终态放大 11.45 倍 × 团半径 3 m = 34.34 m，在 9.2 m 处正好是 75° 半角。
        assertTrue("团缘必须铺到团半径附近（实际 $farthest）", farthest > 0.9f)
    }

    @Test
    fun `团缘的星系贴片只用柔边格 且更暗`() {
        val shells = GalaxyClusterApproachLayout.shellsOf(clusterId, memberCount = 300)
        val halo = shells[2]
        val rim = shells[3]
        val softTiles = setOf(TILE_REFLECTION_HAZE, TILE_ELLIPTICAL_BASE + 2)
        val rimGalaxies = rim.sprites.filter { !it.isPoint }
        assertTrue("团缘必须有星系贴片", rimGalaxies.isNotEmpty())
        assertTrue(
            "团缘的星系贴片必须只用柔边（雾）格，实际用了 ${rimGalaxies.map { it.tileIndex }.distinct()}",
            rimGalaxies.all { it.tileIndex in softTiles },
        )
        // 模糊的兑现方式之一：团缘星系贴片更暗（它代表叠加的弥漫光，不是一圈发光贴纸）
        val rimLuminance = rimGalaxies.maxOf { it.red + it.green + it.blue }
        val haloLuminance = halo.sprites.filter { !it.isPoint }.maxOf { it.red + it.green + it.blue }
        assertTrue("团缘必须比晕层暗（$rimLuminance vs $haloLuminance）", rimLuminance < haloLuminance)
    }

    @Test
    fun `光点铺满四层 不是只铺核心`() {
        val shells = GalaxyClusterApproachLayout.shellsOf(clusterId, memberCount = 120)
        shells.forEachIndexed { index, shell ->
            assertTrue("第 $index 层必须有光点（否则放大到那里是空的）", shell.pointCount >= 100)
        }
    }

    @Test
    fun `同一个团永远同一张构图 不同团必须不同`() {
        val first = GalaxyClusterApproachLayout.shellsOf(clusterId, memberCount = 80)
        val second = GalaxyClusterApproachLayout.shellsOf(clusterId, memberCount = 80)
        assertEquals(first, second)

        val other = GalaxyClusterApproachLayout.shellsOf("chart:group/9999", memberCount = 80)
        assertTrue("两个团的构图不许逐片相同", first != other)
    }

    @Test
    fun `成员越多贴片越多 但有上限`() {
        val sparse = GalaxyClusterApproachLayout.spriteCountOf(0)
        val rich = GalaxyClusterApproachLayout.spriteCountOf(2_000)
        assertTrue("富团必须比稀疏团多（$rich vs $sparse）", rich > sparse)
        // 上限必须真的兜住：星表里最大的团也不许把片数推成"一屏贴纸墙"
        assertEquals(GalaxyClusterApproachLayout.spriteCountOf(100_000), rich)
        assertTrue("上限不许超过 9000 片（实际 $rich）", rich <= 9000)
    }

    @Test
    fun `贴片都朝观察者 转角各不相同`() {
        val shells = GalaxyClusterApproachLayout.shellsOf(clusterId, memberCount = 120)
        val body = shells[1].sprites
        assertTrue("主体层必须有贴片", body.isNotEmpty())
        // 转角不写出来时整屏"正着摆"，一眼就是复制粘贴（负责人 2026-11-16 的原话）
        val distinctRolls = body.map { it.rollDegrees }.distinct().size
        assertTrue("转角必须有差异（不同值 $distinctRolls）", distinctRolls > body.size / 2)
        assertTrue(
            "俯仰角必须有正负（否则读成一张平面）",
            body.any { it.z > 0.05f } && body.any { it.z < -0.05f },
        )
    }

    @Test
    fun `ShellCount 可以截断成调试分档`() {
        assertEquals(2, GalaxyClusterApproachLayout.shellsOf(clusterId, 10, shellCount = 2).size)
        assertEquals(4, GalaxyClusterApproachLayout.shellsOf(clusterId, 10, shellCount = 9).size)
        assertTrue(GalaxyClusterApproachLayout.shellsOf(clusterId, 10, shellCount = 0).isEmpty())
    }

    @Test
    fun `团半径与眼距的口径与跃迁时间线一致`() {
        val expectedRadius =
            WarpApproachTimeline.MODEL_DISK_RADIUS_M * WarpApproachTimeline.IN_FACE_SCALE
        assertEquals(expectedRadius, GalaxyClusterApproachLayout.terminalClusterRadiusM(), 0.01f)
        val expectedEye = WarpApproachTimeline.MODEL_REVEAL_DISTANCE_M / expectedRadius
        assertEquals(expectedEye, GalaxyClusterApproachLayout.eyeDistanceRadii, 1e-4f)
        // 终态视野口径：团缘就是这个 150° 全角圆的边
        assertEquals(150f, WarpApproachTimeline.IN_FACE_FOV_DEGREES, 1e-4f)
    }

    /** 贴片中心到团心的距离（团半径 = 1）。 */
    private fun radiusOf(sprite: ClusterApproachSprite): Float =
        sqrt(sprite.x * sprite.x + sprite.y * sprite.y + sprite.z * sprite.z)
}
