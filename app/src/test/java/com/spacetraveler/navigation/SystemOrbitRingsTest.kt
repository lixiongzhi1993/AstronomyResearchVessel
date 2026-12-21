package com.spacetraveler.navigation

import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.SolarSystem
import com.spacetraveler.universe.adapter.ORBIT_LINE_HALF_WIDTH_DEG
import com.spacetraveler.universe.adapter.ORBIT_LINE_LOCKED_HALF_WIDTH_DEG
import com.spacetraveler.universe.adapter.OrbitRingPath
import com.spacetraveler.universe.adapter.createOrbitRingMeshModel
import com.spacetraveler.universe.adapter.orbitRingStyleOf
import com.spacetraveler.universe.angularDistanceDegrees
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 行星系轨道线的**天文尺度投影**（`docs/changes/2026-11-08-*` 的实现依据）。
 *
 * 这里锁住四件事，它们每一条都对应一种"画面明明不对却看不出为什么"的缺陷：
 *
 * | 判据 | 不对时的现象 |
 * | --- | --- |
 * | 每条行星一条线，闭合 | 线缺一截 / 首尾错开一条缝 |
 * | 线**穿过行星本身** | 黄线从行星旁边擦过去（旧实现的症状） |
 * | 线宽是**角宽**，与距离无关 | 远处的线细成虚线、近处的线粗成色带 |
 * | 贴船的那一段亮度归零 | 掠过轨道时一条粗带横扫视野 |
 */
class SystemOrbitRingsTest {

    @Test
    fun `轨道透明度写入顶点 alpha 交汇处保持原色`() {
        val style = orbitRingStyleOf(locked = false)
        val path = OrbitRingPath(
            directions = listOf(Vec3.FORWARD, Vec3(0.03f, 0f, -1f).normalized()),
            fades = listOf(0.25f, 1f),
            tint = style.tint,
        )
        val colors = createOrbitRingMeshModel(List(8) { path }, 1000f).colors.orEmpty()
        assertEquals(32, colors.size)
        assertTrue(colors.all { it.red == style.tint.red && it.green == style.tint.green && it.blue == style.tint.blue })
        assertEquals(16, colors.count { it.alpha == 0.25f })
        assertEquals(16, colors.count { it.alpha == 1f })
    }


    /** 开局船位：所有轨道圆外侧、黄道面上方。玩家第一眼的几何判据都在它上面验。 */
    private val opening = OuterSolarView.cruise

    /**
     * 贴着黄道面、水平半径 1 AU 的船位。
     *
     * 这不是开局。它专门用来锁「船在多条轨道圆里面时，那些圆投成同一个大圆」这个退化，
     * 避免有人把重合归一删掉之后，飞回地球轨道时八条线再次叠成一条刺眼黄线。
     */
    private val besideEarthOrbit =
        SystemCruiseState(xAu = 1.0, yAu = 0.0002, zAu = 0.0)

    /** 主星天球方向：与 `SystemSkyFromCruise.bodiesOf` 传入的是同一个（`Vec3.FORWARD`）。 */
    private val starDirection = SolarSystemOpening.STAR_STAGE_DIRECTION

    @Test
    fun `每颗行星一条闭合轨道线`() {
        val rings =
            SystemOrbitRings.pathsOf(
                system = SolarSystem.SYSTEM,
                cruise = opening,
                starStageDirection = starDirection,
                lockedPlanetName = null,
            )
        assertEquals("13 天体各一条线", SolarSystem.SYSTEM.planets.size, rings.size)
        rings.forEach { ring ->
            val count = ring.directions.size
            assertTrue(
                "首尾同向的采样数至少是下限 + 1（实际 $count）",
                count >= SystemOrbitRings.MIN_RING_SAMPLES + 1,
            )
            assertTrue(
                "近弧细分最多追加 ${SystemOrbitRings.NEAR_ARC_MAX_EXTRA_SAMPLES} 个点（实际 $count）",
                count <= SystemOrbitRings.SAMPLES_PER_RING + 1 + SystemOrbitRings.NEAR_ARC_MAX_EXTRA_SAMPLES,
            )
        }
        rings.forEach { ring ->
            assertEquals("方向与亮度必须等长（否则渲染层会截断）", ring.directions.size, ring.fades.size)
            val first = ring.directions.first()
            val last = ring.directions.last()
            assertTrue(
                "首尾必须闭合（角距 ${angularDistanceDegrees(first, last)}°）",
                angularDistanceDegrees(first, last) < 0.05f,
            )
        }
    }

    @Test
    fun `每条轨道线都穿过它自己的行星`() {
        // 旧实现的症状就是这条：轨道弧按"显示约定"角距画，行星按 AU 摆，两者不在同一套坐标里。
        // 现在两者共用 planetAzimuthRadians + stageDirectionOf，所以线一定经过行星所在方向。
        val rings =
            SystemOrbitRings.pathsOf(
                system = SolarSystem.SYSTEM,
                cruise = opening,
                starStageDirection = starDirection,
                lockedPlanetName = null,
            )
        val bodies = SystemSkyFromCruise.bodiesOf(SolarSystem.SYSTEM, opening, starDirection)
        // bodies 的第一项是主星，行星从第 2 项开始
        SolarSystem.SYSTEM.planets.forEachIndexed { index, planet ->
            val planetDirection = bodies[index + 1].direction
            val closest =
                rings[index].directions.minOf { direction ->
                    angularDistanceDegrees(direction, planetDirection)
                }
            // 240 段采样 ⇒ 相邻采样方向差约 1.5°（近距时更大），半个采样间隔以内就算"穿过"
            assertTrue(
                "${planet.name} 的轨道线离它最近的采样差 ${closest}°（应 ≤ 2°）",
                closest <= 2f,
            )
        }
    }

    @Test
    fun `开局在轨道外侧时每条线都是绕太阳的闭合曲线`() {
        // 船在所有轨道圆内侧时，圆投成绕船的大圆，太阳不在画面中心。
        // 开局必须落在外侧并离开黄道面，让每条线收成太阳附近的一圈，并且绕太阳转满一圈。
        val shipRadiusAu = kotlin.math.hypot(opening.xAu, opening.zAu)
        SolarSystem.SYSTEM.planets.forEach { planet ->
            assertTrue(
                "船的水平半径 ${shipRadiusAu} AU 必须在 ${planet.name}（${planet.semiMajorAxisAu} AU）外侧",
                shipRadiusAu > planet.semiMajorAxisAu,
            )
        }
        assertTrue("开局必须离开黄道面，否则椭圆会被压成一条线", opening.yAu > 10.0)
        assertEquals(
            "外侧视点没有任何一条轨道覆盖整圈，重合归一系数回到 1",
            1f,
            SystemOrbitRings.bandWeightOf(SolarSystem.SYSTEM, opening),
            1e-6f,
        )

        val rings =
            SystemOrbitRings.pathsOf(
                system = SolarSystem.SYSTEM,
                cruise = opening,
                starStageDirection = starDirection,
                lockedPlanetName = null,
            )
        val sun = OuterSolarView.viewDirectionToStar
        val right =
            Vec3.cross(Vec3.UP, sun).normalized().let { candidate ->
                if (candidate.lengthSquared() < 0.5f) {
                    Vec3.cross(Vec3(1f, 0f, 0f), sun).normalized()
                } else {
                    candidate
                }
            }
        val up = Vec3.cross(sun, right).normalized()
        rings.forEachIndexed { index, ring ->
            val name = SolarSystem.SYSTEM.planets[index].name
            val widest = ring.directions.maxOf { angularDistanceDegrees(it, sun) }
            val nearestToSun = ring.directions.minOf { angularDistanceDegrees(it, sun) }
            // 开局船位在半长轴最大的那个天体（阋神星 67.78 AU）外侧，所以每条轨道都整个在船前方：
            // 张角上限 ≈ asin(a_max / 船日距) = asin(67.78 / 99.0) ≈ 43°。留 12° 余量给黄道面倾斜。
            // 真正要排除的是"线绕到船背后"（那会接近 90°），而不是某个具体度数。
            assertTrue(
                "$name 的轨道必须收在太阳附近（最大角距 ${widest}°，绕到船背后会接近 90°）",
                widest < 55f,
            )
            assertTrue(
                "$name 的轨道不能从太阳身上穿过去（最小角距 ${nearestToSun}°）",
                nearestToSun > 0.05f,
            )
            val quadrants =
                ring.directions
                    .map { direction ->
                        val alongRight = Vec3.dot(direction, right)
                        val alongUp = Vec3.dot(direction, up)
                        when {
                            alongRight >= 0f && alongUp >= 0f -> 0
                            alongRight < 0f && alongUp >= 0f -> 1
                            alongRight < 0f && alongUp < 0f -> 2
                            else -> 3
                        }
                    }
                    .toSet()
            assertEquals("$name 的轨道必须绕太阳转满一圈", 4, quadrants.size)
            var sumX = 0.0
            var sumY = 0.0
            var sumZ = 0.0
            ring.directions.forEach { direction ->
                sumX += direction.x
                sumY += direction.y
                sumZ += direction.z
            }
            val mean = Vec3(sumX.toFloat(), sumY.toFloat(), sumZ.toFloat()).normalized()
            val centerOffset = angularDistanceDegrees(mean, sun)
            // 环的"质心方向"必然偏离太阳方向：轨道越大，近侧张角比远侧大得越多，
            // 质心就越往近侧（船这边）挪。这是透视，不是错位 —— 所以判据取"相对环的张角"，
            // 不取绝对度数（旧的 ≤2° 是按 30 AU 以内调出来的，加了柯伊伯带天体后必然误报）。
            val offsetLimit = maxOf(2f, 0.4f * widest)
            assertTrue(
                "$name 的轨道质心离太阳 ${centerOffset}°（应 ≤ ${offsetLimit}°，即张角 ${widest}° 的 40%）",
                centerOffset <= offsetLimit,
            )
        }
    }

    @Test
    fun `线宽是角宽与行星远近无关`() {
        val rings =
            SystemOrbitRings.pathsOf(
                system = SolarSystem.SYSTEM,
                cruise = opening,
                starStageDirection = starDirection,
                lockedPlanetName = null,
            )
        rings.forEach { ring ->
            assertEquals(
                "普通轨道线一律 ${ORBIT_LINE_HALF_WIDTH_DEG}° 半宽（角宽恒定 ⇒ 屏幕粗细与距离无关）",
                ORBIT_LINE_HALF_WIDTH_DEG,
                ring.halfWidthDegrees,
                1e-6f,
            )
        }
    }

    @Test
    fun `锁定行星的轨道线更粗更亮`() {
        val lockedName = "地球"
        val rings =
            SystemOrbitRings.pathsOf(
                system = SolarSystem.SYSTEM,
                cruise = opening,
                starStageDirection = starDirection,
                lockedPlanetName = lockedName,
            )
        val earthRing = rings[SolarSystem.EARTH_INDEX]
        assertEquals("锁定那条用锁定线宽", ORBIT_LINE_LOCKED_HALF_WIDTH_DEG, earthRing.halfWidthDegrees, 1e-6f)
        val otherRing = rings[0]
        assertEquals("其余仍是普通线宽", ORBIT_LINE_HALF_WIDTH_DEG, otherRing.halfWidthDegrees, 1e-6f)
        assertTrue(
            "锁定那条的顶点色必须更亮（R 分量即可判）",
            earthRing.tint.red > otherRing.tint.red,
        )
    }

    @Test
    fun `贴着轨道飞时那一段亮度归零`() {
        // 把船放在地球轨道正上方极近处（同一方位角、半径 1 AU、高度 1 万 km）：
        // 地球轨道线在船附近的那几段必须压暗，否则会看到一条横扫视野的粗带。
        val a = SolarSystem.EARTH_SEMI_MAJOR_AXIS_AU
        val azimuth = SolarSystemOpening.earthAzimuthRadians()
        val onOrbit =
            SystemCruiseState(
                xAu = a * cos(azimuth),
                yAu = 6.7e-5, // 1 万 km ≈ 6.7×10⁻⁵ AU
                zAu = a * sin(azimuth),
            )
        val rings =
            SystemOrbitRings.pathsOf(
                system = SolarSystem.SYSTEM,
                cruise = onOrbit,
                starStageDirection = starDirection,
                lockedPlanetName = null,
            )
        val earthRing = rings[SolarSystem.EARTH_INDEX]
        assertTrue(
            "船正贴着地球轨道，必须至少有一段被压到 0",
            earthRing.fades.any { it <= 0f },
        )
        assertTrue(
            "远处的行星轨道线不该被连带压暗（水星轨道离船 0.6 AU）",
            rings[0].fades.any { it > 0.5f },
        )
    }

    @Test
    fun `重合归一 同一个大圆上的合计远景亮度不超过一条线`() {
        // 所有轨道共面、船又几乎在平面上 ⇒ 船外侧每条都投成同一个大圆。
        // 如果逐条按满亮度叠加，加法混合会把 R/G 一起裁到 255（实测修复前 (255,254,87)）。
        // 归一系数 = 1 / 投影覆盖整圈的条数。
        //
        // ⚠️ 这里**不写死条数**：天体表从 8 颗扩到 13 颗（加入 5 颗矮行星）后，
        // 覆盖条数从 6 变成 11，任何硬编码的 1/6 都只是"当时的天体表有多长"的副本。
        // 判据改成两条与天体数无关的性质：①外侧各条远景亮度彼此相等；②合计 ≈ 1。
        val rings =
            SystemOrbitRings.pathsOf(
                system = SolarSystem.SYSTEM,
                cruise = besideEarthOrbit,
                starStageDirection = starDirection,
                lockedPlanetName = null,
            )
        val bodies = SystemSkyFromCruise.bodiesOf(SolarSystem.SYSTEM, besideEarthOrbit, starDirection)
        val shipRadiusAu = kotlin.math.hypot(besideEarthOrbit.xAu, besideEarthOrbit.zAu)
        var bandTotal = 0f
        var bandCount = 0
        var expectedFade = -1f
        SolarSystem.SYSTEM.planets.forEachIndexed { index, planet ->
            val ring = rings[index]
            val planetDirection = bodies[index + 1].direction
            // 远景 = 沿着轨道走到离行星最远的那一点（行星就近高亮已经完全衰减掉）
            val farIndex =
                ring.directions.indices.maxBy { angularDistanceDegrees(ring.directions[it], planetDirection) }
            val farFade = ring.fades[farIndex]
            if (planet.semiMajorAxisAu >= shipRadiusAu) {
                bandTotal += farFade
                bandCount++
                if (expectedFade < 0f) expectedFade = farFade
                assertEquals("${planet.name} 的远景亮度必须与其它覆盖整圈的轨道一致", expectedFade, farFade, 0.03f)
            } else {
                assertEquals("${planet.name} 的轨道在船内侧，不参与重合归一", 1f, farFade, 0.03f)
            }
        }
        assertTrue("船外侧必须有多条轨道参与归一（实际 $bandCount 条）", bandCount >= 2)
        assertTrue(
            "同一条轨道的远景亮度必须是 1/覆盖条数 = ${1f / bandCount}（实际 $expectedFade）",
            kotlin.math.abs(expectedFade - 1f / bandCount) <= 0.03f,
        )
        assertTrue(
            "同一大圆上的合计远景亮度必须在 1 附近（实际 $bandTotal）",
            bandTotal in 0.9f..1.1f,
        )
    }

    @Test
    fun `地球落在一条可见的轨道线上`() {
        // 开局必须让地球落在自己那条线的亮段上。
        // 旧开局（贴着地球轨道、离面 3 万 km）曾经把地球所在的采样整段压成 0。
        val rings =
            SystemOrbitRings.pathsOf(
                system = SolarSystem.SYSTEM,
                cruise = opening,
                starStageDirection = starDirection,
                lockedPlanetName = null,
            )
        val earthRing = rings[SolarSystem.EARTH_INDEX]
        val earthDirection = SystemSkyFromCruise.bodiesOf(SolarSystem.SYSTEM, opening, starDirection)[SolarSystem.EARTH_INDEX + 1].direction
        val nearestVisible =
            earthRing.directions.indices
                .filter { earthRing.fades[it] > 0.5f }
                .minOfOrNull { angularDistanceDegrees(earthRing.directions[it], earthDirection) }
        assertTrue(
            "地球所在方向 8° 以内必须有亮度 > 0.5 的采样点（实际 ${nearestVisible ?: Float.NaN}°）",
            nearestVisible != null && nearestVisible <= 8f,
        )
    }

    @Test
    fun `可见段的相邻夹角不超过断线阈值`() {
        // 近弧细分的作用就是把"船正下方"那一段拆小，让可见部分都是小折角。
        // 达不到这条判据的端点在渲染层会被整段丢掉 —— 断口看起来就是"线缺一截"。
        val rings =
            SystemOrbitRings.pathsOf(
                system = SolarSystem.SYSTEM,
                cruise = opening,
                starStageDirection = starDirection,
                lockedPlanetName = null,
            )
        rings.forEachIndexed { index, ring ->
            var worst = 0f
            for (i in 0 until ring.directions.size - 1) {
                if (ring.fades[i] <= 0f || ring.fades[i + 1] <= 0f) continue
                val step = angularDistanceDegrees(ring.directions[i], ring.directions[i + 1])
                if (step > worst) worst = step
            }
            assertTrue(
                "第 $index 条轨道线的可见段最大折角 ${worst}°（应 ≤ ${SystemOrbitRings.MAX_SAMPLE_STEP_DEGREES + 0.05f}°）",
                worst <= SystemOrbitRings.MAX_SAMPLE_STEP_DEGREES + 0.05f,
            )
        }
    }

    @Test
    fun `重合归一系数随船外移而变大`() {
        // 船在 1 AU：覆盖整圈的轨道很多（行星 + 矮行星）；船在 30 AU：只剩海王星以外的几条
        // ⇒ 系数回到 1/剩下那几条。条数一律**从天体表算**，不写死（见上一条用例的说明）。
        val nearShipRadiusAu = kotlin.math.hypot(besideEarthOrbit.xAu, besideEarthOrbit.zAu)
        val nearCount = SolarSystem.SYSTEM.planets.count { it.semiMajorAxisAu >= nearShipRadiusAu }
        val farCount = SolarSystem.SYSTEM.planets.count { it.semiMajorAxisAu >= 30.0 }
        val atEarth = SystemOrbitRings.bandWeightOf(SolarSystem.SYSTEM, besideEarthOrbit)
        val farOut = SystemOrbitRings.bandWeightOf(SolarSystem.SYSTEM, SystemCruiseState(30.0, 0.0, 0.0))
        assertEquals("1 AU 处系数 = 1/$nearCount", 1f / nearCount, atEarth, 0.02f)
        assertEquals("30 AU 处系数 = 1/$farCount", 1f / farCount, farOut, 0.02f)
        assertTrue("船越远，叠得越少：$nearCount 条 → $farCount 条", farOut > atEarth)
    }

    @Test
    fun `退化输入不崩`() {
        // 船正好在采样点上 / 行星数为 0：都必须是"返回空或零亮度"，不能抛异常
        val empty = SystemOrbitRings.pathsOf(SolarSystem.SYSTEM.copy(planets = emptyList()), opening, starDirection, null)
        assertTrue("没有行星就没有轨道线", empty.isEmpty())

        val atCenter = SystemCruiseState(0.0, 0.0, 0.0)
        val rings = SystemOrbitRings.pathsOf(SolarSystem.SYSTEM, atCenter, starDirection, null)
        assertEquals(SolarSystem.SYSTEM.planets.size, rings.size)
        rings.forEach { ring ->
            assertTrue("方向必须是有限的单位向量", ring.directions.all { it.lengthSquared() > 0.5f })
        }
    }

    @Test
    fun `重建判据 首帧必建 微小位移不重建 换锁必重建`() {
        val gate = OrbitRingRefreshGate()
        assertTrue("第一帧必须建", gate.shouldRefresh(opening, null, 8))
        assertEquals("记了 8 条", 8, gate.drawnRingCount)
        assertTrue("原地增环立即刷新", gate.shouldRefresh(opening, null, 9, 1L))
        assertTrue("原地删环不受最小帧间隔限制", gate.shouldRefresh(opening, null, 8, 2L))

        val tinyMove = SystemCruiseState(opening.xAu + 1e-9, opening.yAu, opening.zAu)
        assertTrue("1 km 量级的位移不该重建", !gate.shouldRefresh(tinyMove, null, 8))

        // 沿位置向量放大 1%，远大于 0.05% 的相对位移容差 → 必须重建。
        // 沿位置向量整体放大，避开"某个分量恰好接近 0、按分量缩放看不出位移"的坑
        val bigMove =
            SystemCruiseState(opening.xAu * 1.01, opening.yAu * 1.01, opening.zAu * 1.01)
        assertTrue("视角明显变化的位移必须重建", gate.shouldRefresh(bigMove, null, 8))

        assertTrue("换锁定必须重建（线宽与亮度都变）", gate.shouldRefresh(bigMove, "地球", 8))
        assertTrue("解除锁定也要重建", gate.shouldRefresh(bigMove, null, 8))

        gate.reset()
        assertTrue("清账后下一次必然重建（换系统 / 退出跃迁）", gate.shouldRefresh(bigMove, null, 8))
    }

    @Test
    fun `超巡低帧率下 重建频率由帧数下限约束`() {
        // 根因 B 的复现条件（BUG-0065）：模拟器满杆超巡一帧走约 0.0032 AU，
        // 船在 3.3 AU 处 ⇒ 相对位移 0.097% > 0.05% 的容差，
        // 光按位移判据会**每帧**都重建（实测 201–852 ms/次，帧率塌到 1 Hz）。
        val gate = OrbitRingRefreshGate()
        val stepAu = 0.0032
        fun cruiseAt(frame: Int) = SystemCruiseState(3.3 + stepAu * frame, 0.0, 0.0)

        assertTrue("第 1 帧必须建（还没有账）", gate.shouldRefresh(cruiseAt(0), null, 13, 1L))
        for (frame in 2L..(1L + ORBIT_RING_MIN_FRAME_GAP - 1L)) {
            assertTrue(
                "第 $frame 帧位移够、但帧差不足 $ORBIT_RING_MIN_FRAME_GAP：必须延后",
                !gate.shouldRefresh(cruiseAt(frame.toInt()), null, 13, frame),
            )
        }
        assertTrue(
            "帧差达到 $ORBIT_RING_MIN_FRAME_GAP：必须重建",
            gate.shouldRefresh(cruiseAt(1 + ORBIT_RING_MIN_FRAME_GAP.toInt()), null, 13, 1L + ORBIT_RING_MIN_FRAME_GAP),
        )
        // 换锁定绕开帧门控：玩家点了锁定必须立刻看到线变亮变粗，晚 4 帧像是"点了没反应"
        assertTrue(
            "换锁定不受帧数下限约束",
            gate.shouldRefresh(cruiseAt(8), "地球", 13, 2L + ORBIT_RING_MIN_FRAME_GAP),
        )
        // 不传帧号（单测 / 一次性路径）时行为与加帧门控之前完全一致：位移够就建
        gate.markDrawn(cruiseAt(9), null, 13, NO_FRAME_INDEX)
        assertTrue(
            "不启用帧门控时只看位移",
            gate.shouldRefresh(cruiseAt(20), null, 13),
        )
    }

    @Test
    fun `网格顶点数随段数变化 线宽不改顶点数`() {
        // 一段总跨度 4°、分 8 段（每段 0.5°）：相邻方向差远小于 6° 的丢段阈值，一段都不会被跳掉
        val arc = (0..8).map { step ->
            FlightQuat.fromAxisAngle(Vec3.UP, Math.toRadians(0.5 * step).toFloat()).rotate(starDirection)
        }
        val ring = OrbitRingPath(
            directions = arc,
            fades = List(arc.size) { 1f },
            tint = orbitRingStyleOf(locked = false).tint,
            halfWidthDegrees = ORBIT_LINE_HALF_WIDTH_DEG,
        )
        val coarse = createOrbitRingMeshModel(listOf(ring), radiusM = 100f)
        val wide =
            createOrbitRingMeshModel(
                listOf(ring.copy(halfWidthDegrees = ORBIT_LINE_LOCKED_HALF_WIDTH_DEG)),
                radiusM = 100f,
            )
        assertEquals("开弧 9 个点各一对顶点", 9 * 2, coarse.positions.size)
        assertEquals("线宽只改顶点位置，不改顶点数", coarse.positions.size, wide.positions.size)
        assertEquals("8 段各 2 个三角 × 3 个索引", 8 * 6, coarse.triangleIndices.size)
        assertEquals("顶点色与顶点一一对应", coarse.positions.size, coarse.colors?.size ?: 0)
        assertEquals("法线与顶点一一对应", coarse.positions.size, coarse.normals?.size ?: 0)
    }
}
