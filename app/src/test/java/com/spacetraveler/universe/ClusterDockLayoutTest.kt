package com.spacetraveler.universe

import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.ClusterDockLayout
import com.spacetraveler.universe.DockingSweep
import com.spacetraveler.universe.SystemSkyLayout
import com.spacetraveler.universe.TILE_ELLIPTICAL_BASE
import com.spacetraveler.universe.TILE_REFLECTION_HAZE
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.WarpTargetKind
import com.spacetraveler.universe.angularDistanceDegrees
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「停靠星系团时的 60° 构图」回归锁（负责人 2026-11-16 11:56 的第二版口径）：
 *
 * > 星系贴图太统一了，应该形象各异，角度不同，并且只有少数几个距离飞船近的才能看清，
 * > 其他大多数都是光点……更多的应该是稀薄的体积雾以及很多星系光点，
 * > 极少数距离较近的星系可勉强看清星系贴图，星系团不应该如图所示那样的密集
 *
 * | 断言 | 防的是什么 |
 * | --- | --- |
 * | 可辨星系只有 4–7 片 | 有人把数量调回"大量"，画面又变回一屏贴纸 |
 * | 光点 ≥ 320 片且角径 ≤ 0.12° | "大多数是光点"落空：要么点太少，要么点大到能看清形状 |
 * | 光点比可辨星系暗 | 背景比主体亮，视觉重心从"几颗近邻"翻到"一片噪声" |
 * | 外边缘都不越出包络（30° 半角） | 停稳构图从 60° 全角胀成 62°，与行星系那条构图对不上 |
 * | 近邻尺寸 / 转角各不相同 | 一律同尺寸、同朝向 = 复制粘贴，负责人明确否掉过 |
 * | 同 id 两次逐位相同 | 用了 `Random` / 时钟，回访变成另一张图 |
 * | 雾 72 片、逐片更暗、比最亮成员暗 | 退回"48 片更浓的雾"或雾亮到读成第二层星系 |
 * | 雾只用柔边格（31 / E2），且不碰星系亮核格 | 换回椭圆星系格 = 一堆褐色云团 + 砖红色（第三版否掉过） |
 * | 富团偏黄白、稀疏群偏蓝白 | `spectrumOf` 被改成常量，"与团光谱对应"落空 |
 */
class ClusterDockLayoutTest {

    /** 一个测试用的星系团目标（方向朝 +Z 之外的地方，避免与退化处理撞车）。 */
    private fun cluster(id: String = "chart:group/40001") =
        WarpTarget(
            id = id,
            name = "Abell 1656",
            kind = WarpTargetKind.GALAXY_CLUSTER,
            direction = Vec3(0.34f, 0.21f, -0.91f).normalized(),
            distanceLightYears = 320_000_000.0,
        )

    /** 可辨星系数：下限、随成员数微增、上限、负数兜底。 */
    @Test
    fun `可辨星系只有四到七片`() {
        assertEquals(ClusterDockLayout.MIN_NEAR_SPRITE_COUNT, ClusterDockLayout.nearSpriteCountOf(0))
        assertEquals(ClusterDockLayout.MIN_NEAR_SPRITE_COUNT, ClusterDockLayout.nearSpriteCountOf(-7))
        val six = ClusterDockLayout.nearSpriteCountOf(6)
        assertTrue("成员数微增后仍要在区间内，实际 $six", six in 4..7)
        assertEquals(ClusterDockLayout.MAX_NEAR_SPRITE_COUNT, ClusterDockLayout.nearSpriteCountOf(5000))
        assertTrue(
            "上限必须远小于光点数（否则又回到贴纸墙）",
            ClusterDockLayout.MAX_NEAR_SPRITE_COUNT * 10 <= ClusterDockLayout.MIN_POINT_COUNT,
        )
    }

    /** 光点数：下限、随成员数增长、上限、负数兜底。 */
    @Test
    fun `星系光点至少三百二十片且随成员数增长`() {
        assertEquals(ClusterDockLayout.MIN_POINT_COUNT, ClusterDockLayout.pointCountOf(0))
        assertEquals(ClusterDockLayout.MIN_POINT_COUNT, ClusterDockLayout.pointCountOf(-7))
        assertTrue(
            "富团要比稀疏群的点多",
            ClusterDockLayout.pointCountOf(400) > ClusterDockLayout.MIN_POINT_COUNT,
        )
        assertEquals(ClusterDockLayout.MAX_POINT_COUNT, ClusterDockLayout.pointCountOf(5000))
    }

    /** 列表结构：核心在前，其后近邻、最后光点；总数 = 1 + 两层片数。 */
    @Test
    fun `核心排第一且方向等于团中心`() {
        val target = cluster()
        val galaxies = ClusterDockLayout.galaxiesOf(target, memberCount = 12)
        assertEquals(
            ClusterDockLayout.nearSpriteCountOf(12) + ClusterDockLayout.pointCountOf(12) + 1,
            galaxies.size,
        )
        val core = galaxies.first()
        assertEquals(target.direction.x, core.direction.x, 1e-6f)
        assertEquals(target.direction.y, core.direction.y, 1e-6f)
        assertEquals(target.direction.z, core.direction.z, 1e-6f)
        assertTrue("核心名要能读出来", core.label.contains("核心"))
    }

    /** 层次：紧随核心的若干片是"看得清"的，其余全部是"不可分辨"的光点。 */
    @Test
    fun `近邻可辨而其余全是不可分辨的光点`() {
        val target = cluster()
        val galaxies = ClusterDockLayout.galaxiesOf(target, memberCount = 200).drop(1)
        val nearCount = ClusterDockLayout.nearSpriteCountOf(200)
        val (near, points) = galaxies.partition { it.label.contains("近邻") }
        assertEquals("近邻片数必须等于 nearSpriteCountOf", nearCount, near.size)
        assertEquals("其余必须全是光点", ClusterDockLayout.pointCountOf(200), points.size)
        near.forEach {
            assertTrue(
                "「${it.label}」半角 ${it.halfAngleDegrees}° 小于可辨下限 " +
                    "${ClusterDockLayout.NEAR_MIN_HALF_ANGLE_DEG}°",
                it.halfAngleDegrees >= ClusterDockLayout.NEAR_MIN_HALF_ANGLE_DEG - 1e-4f,
            )
        }
        points.forEach {
            assertTrue(
                "「${it.label}」半角 ${it.halfAngleDegrees}° 超过光点上限 " +
                    "${ClusterDockLayout.POINT_MAX_HALF_ANGLE_DEG}°（会读出形状）",
                it.halfAngleDegrees <= ClusterDockLayout.POINT_MAX_HALF_ANGLE_DEG + 1e-4f,
            )
        }
        val brightestNear = near.maxOf { it.red + it.green + it.blue }
        val brightestPoint = points.maxOf { it.red + it.green + it.blue }
        assertTrue(
            "光点必须比近邻暗（点 $brightestPoint vs 近邻 $brightestNear）",
            brightestPoint < brightestNear,
        )
    }

    /** 构图包络：每一片的外边缘都落在 30° 半角之内。 */
    @Test
    fun `所有贴图外边缘不越出包络`() {
        val target = cluster()
        val envelope = SystemSkyLayout.ARRIVAL_HALF_ANGLE_DEG
        val galaxies = ClusterDockLayout.galaxiesOf(target, memberCount = 200)
        galaxies.forEach { galaxy ->
            val offset = angularDistanceDegrees(target.direction, galaxy.direction)
            val outerEdge = offset + galaxy.halfAngleDegrees
            assertTrue(
                "${galaxy.label} 偏出包络：角距 ${"%.2f".format(offset)}° + 半角 " +
                    "${"%.2f".format(galaxy.halfAngleDegrees)}° = ${"%.2f".format(outerEdge)}°",
                outerEdge <= envelope + 1e-3f,
            )
        }
    }

    /** "大小不一"是硬要求：可辨的那几片不能同一个半角。 */
    @Test
    fun `近邻星系尺寸有大小之分`() {
        val galaxies =
            ClusterDockLayout.galaxiesOf(cluster(), memberCount = 200).filter { it.label.contains("近邻") }
        val distinct = galaxies.map { it.halfAngleDegrees }.distinct()
        assertTrue("近邻只有 ${galaxies.size} 片，半角却有 ${distinct.size} 种", distinct.size >= 3)
        assertTrue(
            "近邻半角必须各不相同（读起来不能像复制粘贴）",
            distinct.size == galaxies.size,
        )
        assertTrue(
            "最小半角不应小于下限",
            galaxies.all { it.halfAngleDegrees >= ClusterDockLayout.NEAR_MIN_HALF_ANGLE_DEG - 1e-4f },
        )
        assertTrue(
            "最大半角不应超过上限",
            galaxies.all { it.halfAngleDegrees <= ClusterDockLayout.NEAR_MAX_HALF_ANGLE_DEG + 1e-4f },
        )
    }

    /** 转角：近邻与光点都要各不相同，且铺满四个象限（不能全"正着摆"）。 */
    @Test
    fun `每一片都有各自的转角`() {
        val galaxies = ClusterDockLayout.galaxiesOf(cluster(), memberCount = 200)
        val rolls = galaxies.map { it.rollDegrees }
        assertTrue("转角必须落在 0–360°", rolls.all { it in 0f..360f })
        val nearRolls = galaxies.filter { it.label.contains("近邻") }.map { it.rollDegrees }
        assertEquals("近邻的转角必须各不相同", nearRolls.size, nearRolls.toSet().size)
        val quadrants = rolls.map { (it / 90f).toInt().coerceIn(0, 3) }.toSet()
        assertEquals("四个象限都要有转角，否则读得出同一朝向", 4, quadrants.size)
    }

    /** 形态：同一屏里必须出现多种图集格（"形象各异"）。 */
    @Test
    fun `近邻星系的图集格不止一种`() {
        val near =
            ClusterDockLayout.galaxiesOf(cluster(), memberCount = 200).filter { it.label.contains("近邻") }
        val tiles = near.map { it.tileIndex }.toSet()
        assertTrue("近邻只有 ${tiles.size} 种贴图，读起来像复制粘贴", tiles.size >= 3)
        assertTrue(
            "格号必须落在星系形态区间（0–23）",
            tiles.all { it in 0..23 },
        )
    }

    /** 确定性：同 id 两次给出一模一样的列表；不同团给出不同的列表。 */
    @Test
    fun `同一个团两次构图逐位相同`() {
        val first = ClusterDockLayout.galaxiesOf(cluster(), memberCount = 30)
        val second = ClusterDockLayout.galaxiesOf(cluster(), memberCount = 30)
        assertEquals(first, second)
        val other = ClusterDockLayout.galaxiesOf(cluster("chart:group/40002"), memberCount = 30)
        assertNotEquals(first.drop(1).map { it.direction }, other.drop(1).map { it.direction })
    }

    /** 滑行起点（25° 包络）时整张构图等比缩小，但片数不变。 */
    @Test
    fun `包络缩小时构图等比收缩`() {
        val target = cluster()
        val final = ClusterDockLayout.galaxiesOf(target, memberCount = 30)
        val start =
            ClusterDockLayout.galaxiesOf(
                target,
                memberCount = 30,
                envelopeHalfAngleDeg = DockingSweep.startHalfAngleDeg,
            )
        assertEquals(final.size, start.size)
        val finalEdge = angularDistanceDegrees(target.direction, final.last().direction)
        val startEdge = angularDistanceDegrees(target.direction, start.last().direction)
        assertTrue("起点的最外圈必须比停稳时小", startEdge < finalEdge)
    }

    /** 色温档：富团偏黄白（红 ≥ 蓝），稀疏群偏蓝白（蓝 ≥ 红）。 */
    @Test
    fun `富团偏暖稀疏群偏冷`() {
        val rich = ClusterDockLayout.spectrumOf(300)
        assertTrue("富团应当偏黄白", rich.red >= rich.blue)
        val sparse = ClusterDockLayout.spectrumOf(4)
        assertTrue("稀疏群应当偏蓝白", sparse.blue >= sparse.red)
    }

    /** 体积雾：包络非法时没有雾；成员越多越不透明，但一直很稀薄。 */
    @Test
    fun `雾又稀又薄且随成员数增长有上限`() {
        val target = cluster()
        assertNull(ClusterDockLayout.fogOf(target, memberCount = 10, envelopeHalfAngleDeg = 0f))
        val thin = ClusterDockLayout.fogOf(target, memberCount = 5)!!
        val thick = ClusterDockLayout.fogOf(target, memberCount = 500)!!
        assertTrue("富团的雾应当更浓", thick.opacity > thin.opacity)
        assertTrue("不透明度必须钳在 0–1", thick.opacity in 0f..1f)
        assertTrue(
            "最浓的雾也只能到 0.10 以下（负责人 2026-11-16 12:20：再薄一档）",
            thick.opacity <= 0.10f,
        )
        assertTrue("最稀的雾也要看得见，不能压到 0", thin.opacity >= 0.02f)
        assertEquals(target.direction.x, thin.direction.x, 1e-6f)
    }

    /** 雾的贴图化：72 片、全在包络内、比成员暗、只用柔边格、确定。 */
    @Test
    fun `雾团是大量又大又暗的贴图`() {
        val target = cluster()
        val envelope = SystemSkyLayout.ARRIVAL_HALF_ANGLE_DEG
        val puffs = ClusterDockLayout.fogPuffsOf(target, memberCount = 200)
        assertEquals("雾团数量应当固定", ClusterDockLayout.FOG_PUFF_COUNT, puffs.size)
        puffs.forEach { puff ->
            val offset = angularDistanceDegrees(target.direction, puff.direction)
            val outerEdge = offset + puff.halfAngleDegrees
            assertTrue(
                "${puff.label} 越出包络：${"%.2f".format(outerEdge)}° > ${"%.2f".format(envelope)}°",
                outerEdge <= envelope + 1e-3f,
            )
            assertTrue(
                "${puff.label} 半角太小，读不出弥漫感",
                puff.halfAngleDegrees >= 11f,
            )
            assertTrue(
                "${puff.label} 用了星系格（${puff.tileIndex}）：亮核会读成一团褐色云",
                puff.tileIndex == TILE_REFLECTION_HAZE || puff.tileIndex == TILE_ELLIPTICAL_BASE + 2,
            )
        }
        assertTrue(
            "雾必须是冷暖两格混用（3:1），只用一格会偏蓝或偏砖红",
            puffs.map { it.tileIndex }.toSet().size == 2,
        )
        val brightestPuff = puffs.maxOf { it.red }
        val members = ClusterDockLayout.galaxiesOf(target, memberCount = 200)
        val brightestMember = members.maxOf { it.red }
        assertTrue(
            "雾必须比最亮的成员暗（雾 ${brightestPuff} vs 成员 ${brightestMember}）",
            brightestPuff < brightestMember,
        )
        assertEquals("同一个团两次雾逐位相同", puffs, ClusterDockLayout.fogPuffsOf(target, memberCount = 200))
    }

    /**
     * 包络被真实位移压小（1°）时，雾必须**跟着缩**。
     *
     * 2026-11-16 14:09 模拟器实测：飞离 93 Mly 后角径已经从 30° 收到 6°，可雾仍按 30° 那套
     * 绝对值铺（单片 12–22°），窗外留下一个 28° 宽的淡光晕 —— 结构缩成一个点，光晕没缩。
     */
    @Test
    fun `小包络时雾跟着缩进包络`() {
        val target = cluster()
        val envelope = 1f
        val puffs = ClusterDockLayout.fogPuffsOf(target, memberCount = 164, envelopeHalfAngleDeg = envelope)
        assertEquals(ClusterDockLayout.FOG_PUFF_COUNT, puffs.size)
        puffs.forEach { puff ->
            val edge = angularDistanceDegrees(target.direction, puff.direction) + puff.halfAngleDegrees
            assertTrue(
                "${puff.label} 越出 ${envelope}° 包络：${"%.2f".format(edge)}°",
                edge <= envelope + 1e-3f,
            )
            assertTrue(
                "${puff.label} 半角没跟着缩：${"%.2f".format(puff.halfAngleDegrees)}°",
                puff.halfAngleDegrees <= envelope + 1e-4f,
            )
            assertTrue("${puff.label} 缩到看不见了：${puff.halfAngleDegrees}°", puff.halfAngleDegrees > 0.1f)
        }
    }
}
