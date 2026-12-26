package com.spacetraveler.universe

import com.spacetraveler.compact.CompactStructure
import com.spacetraveler.compact.CompactStructureKind
import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.Planet
import com.spacetraveler.universe.PlanetKind
import com.spacetraveler.universe.PlanetModel
import com.spacetraveler.universe.PlanetarySystem
import com.spacetraveler.universe.PlanetarySystemGenerator
import com.spacetraveler.universe.ProceduralUniverse
import com.spacetraveler.universe.SkyBodyKind
import com.spacetraveler.universe.SystemCenterKind
import com.spacetraveler.universe.SystemSkyLayout
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.WarpTargetKind
import com.spacetraveler.universe.adapter.BODY_HALO_SCALE
import com.spacetraveler.universe.angularDistanceDegrees
import com.spacetraveler.universe.centerKindToSkyBodyKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「抵达行星系后，窗外能不能看见主星与行星」的回归锁（BDD / TDD）。
 *
 * ## 为什么这一层要单测
 *
 * 天体层是**纯数值 + 纯显示约定**：角距、角半径、方位角全都能在 JVM 里算出来。
 * 而它是否"真的画在窗里"只能靠人眼（空间层截图不可靠，KB C20），
 * 所以这里把**数值上看得见**的前置条件全部钉住：
 *
 * | 断言 | 防的是什么 |
 * | --- | --- |
 * | 主星在正中心 | 抵达时船头已经对准主星，主星偏了说明切平面基算错 |
 * | 行星角距随序号递增、全在窗内 | 排序映射写反 / 视场收窄后行星跑到窗外 |
 * | 角半径不小于显示下限 | 物理张角只有 0.001°，漏了下限就只看得见主星 |
 * | 同一系统两次结果相同 | 方位角抖动误用了 `Random`，回访时排布变了 |
 *
 * 与 `SkyLayerVisibilityTest` 的分工：那边管"这一层在深度上不被别人盖住"，
 * 这边管"这一层里每个天体在哪个方向、多大"。
 */
class SystemSkyLayoutTest {

    /** 天球方向样本：取一个不接近天顶的方向，避免切平面退化分支掩盖问题。 */
    private val starDirection = Vec3(0.4f, 0.3f, -0.866f).normalized()

    /** 用真实生成器造系统：手写系统容易与生成器的字段约定漂移。 */
    private fun sampleSystem(systemId: String = "A1656-G3-S2"): PlanetarySystem =
        PlanetarySystemGenerator.generate(systemId)

    @Test
    fun `天体数等于主星加行星和卫星`() {
        val system = sampleSystem()
        val bodies = SystemSkyLayout.bodiesOf(system, starDirection)
        assertEquals("必须正好 1 颗主星 + N 颗行星 + M 颗卫星", system.planets.size + system.moons.size + 1, bodies.size)
        assertTrue("第一项必须是主星（HUD 与日志都按这个顺序读）", bodies.first().isStar)
        assertTrue("其余必须是行星", bodies.drop(1).none { it.isStar })
    }

    @Test
    fun `主星落在正中心`() {
        val system = sampleSystem()
        val star = SystemSkyLayout.bodiesOf(system, starDirection).first()
        val separation = angularDistanceDegrees(starDirection, star.direction)
        assertEquals("主星方向必须等于船头对准的方向", 0f, separation, 1e-4f)
    }

    @Test
    fun `行星角距随序号递增且全部留在窗内`() {
        val system = sampleSystem()
        val bodies = SystemSkyLayout.bodiesOf(system, starDirection).drop(1).take(system.planets.size)
        assertTrue("生成器保证至少 1 颗行星", bodies.isNotEmpty())
        val star = SystemSkyLayout.bodiesOf(system, starDirection).first()
        bodies.forEachIndexed { index, body ->
            val separation = body.angularSeparationDegrees(star)
            val expected = SystemSkyLayout.offsetDegreesOf(index, bodies.size)
            assertEquals("第 $index 颗行星的角距", expected, separation, 0.05f)
            assertTrue(
                "第 $index 颗角距 ${separation}° 小于 ${SystemSkyLayout.INNERMOST_OFFSET_DEG}°，会与主星糊在一起",
                separation >= SystemSkyLayout.INNERMOST_OFFSET_DEG - 0.01f,
            )
            assertTrue(
                "第 $index 颗角距 ${separation}° 超过 ${SystemSkyLayout.OUTERMOST_OFFSET_DEG}°，跑到窗外了",
                separation <= SystemSkyLayout.OUTERMOST_OFFSET_DEG + 0.01f,
            )
        }
    }

    @Test
    fun `角半径不小于显示下限`() {
        val system = sampleSystem()
        val bodies = SystemSkyLayout.bodiesOf(system, starDirection)
        val star = bodies.first()
        assertTrue(
            "主星半角 ${star.halfAngleDegrees}° 小于下限 ${SystemSkyLayout.STAR_HALF_ANGLE_FLOOR_DEG}°",
            star.halfAngleDegrees >= SystemSkyLayout.STAR_HALF_ANGLE_FLOOR_DEG - 1e-4f,
        )
        bodies.drop(1).forEachIndexed { index, body ->
            val ratio = if (index < system.planets.size) 1f else 0.5f
            assertTrue(
                "第 $index 颗天体半角 ${body.halfAngleDegrees}° 小于下限",
                body.halfAngleDegrees >= SystemSkyLayout.PLANET_HALF_ANGLE_FLOOR_DEG * ratio - 1e-4f,
            )
            assertTrue("半角 ${body.halfAngleDegrees}° 超过上限", body.halfAngleDegrees <= SystemSkyLayout.MAX_HALF_ANGLE_DEG)
        }
        // 主星必须比行星显眼。V7 把太阳显示下限降到 0.15° 之后，远距时它靠"更亮 + 发光裙"
        // 而不是"圆面更大"来区分：圆面 0.15° 已小于行星圆面下限 0.35°，但 impostor 四边形
        // 是圆面的 BODY_HALO_SCALE（2.6）倍，0.15 × 2.6 = 0.39° 仍不小于行星圆面。
        assertTrue(
            "主星发光裙 ${star.halfAngleDegrees * BODY_HALO_SCALE}° 必须不小于行星圆面下限 " +
                "${SystemSkyLayout.PLANET_HALF_ANGLE_FLOOR_DEG}°（否则远距时行星比太阳大一圈）",
            star.halfAngleDegrees * BODY_HALO_SCALE >= SystemSkyLayout.PLANET_HALF_ANGLE_FLOOR_DEG - 1e-4f,
        )
    }

    @Test
    fun `同一个系统每次摊开的排布完全一样`() {
        val system = sampleSystem()
        val first = SystemSkyLayout.bodiesOf(system, starDirection)
        val second = SystemSkyLayout.bodiesOf(system, starDirection)
        assertEquals("方位角抖动必须是确定性的（同一种子同一宇宙）", first, second)
    }

    @Test
    fun `不同系统的排布不同`() {
        val a = SystemSkyLayout.bodiesOf(sampleSystem("A1656-G3-S2"), starDirection)
        val b = SystemSkyLayout.bodiesOf(sampleSystem("A1656-G3-S7"), starDirection)
        // 方向集合完全相同说明方位角根本没用到种子
        assertNotEquals(
            "两个不同系统的行星方位角不应完全一致",
            a.drop(1).map { it.direction },
            b.drop(1).map { it.direction },
        )
    }

    @Test
    fun `方位角均匀铺开且落在 0 到 360 度`() {
        val count = 6
        val azimuths = (0 until count).map { SystemSkyLayout.azimuthDegreesOf("A1656-G3-S2", it, count) }
        azimuths.forEach { azimuth ->
            assertTrue("方位角 $azimuth 超出 [0, 360)", azimuth >= 0f && azimuth < 360f)
        }
        // 均匀分布 + ±40% 抖动：任意两颗的间隔不应缩到 0（糊在一起）
        val sorted = azimuths.sorted()
        sorted.zipWithNext().forEach { (left, right) ->
            assertTrue("相邻两颗方位角只差 ${right - left}°，会重叠", right - left > 5f)
        }
    }

    @Test
    fun `顶点色在 0 到 1 之间`() {
        val bodies = SystemSkyLayout.bodiesOf(sampleSystem(), starDirection)
        bodies.forEachIndexed { index, body ->
            listOf(body.red, body.green, body.blue).forEach { channel ->
                assertTrue("第 $index 个天体的色值 $channel 超出 [0, 1]", channel in 0f..1f)
            }
        }
    }

    @Test
    fun `熔岩行星偏红而冷行星不偏红`() {
        val hot =
            Planet(
                name = "hot",
                kind = PlanetKind.TERRESTRIAL,
                semiMajorAxisAu = 0.05,
                radiusEarth = 1.0,
                massEarth = 1.0,
                surfaceGravityG = 1.0,
                equilibriumTemperatureK = SystemSkyLayout.LAVA_TEMPERATURE_K + 100.0,
                albedo = 0.3,
                orbitalPeriodYears = 0.01,
            )
        val cold = hot.copy(equilibriumTemperatureK = 280.0)
        val hotTint = SystemSkyLayout.tintOf(hot)
        val coldTint = SystemSkyLayout.tintOf(cold)
        assertTrue("熔岩行星应该偏红", hotTint.red > hotTint.green && hotTint.red > hotTint.blue)
        assertFalse("冷行星不应该偏红", coldTint.red > coldTint.blue && coldTint.red > coldTint.green)
    }

    @Test
    fun `物理张角在贴脸时不会变成 NaN`() {
        // 半径大于距离：asin 的参数必须被夹到 1，否则得到 NaN
        val tooClose = SystemSkyLayout.physicalHalfAngleDegrees(radiusAu = 2.0, distanceAu = 1.0)
        assertFalse("物理半角算成了 NaN", tooClose.isNaN())
        assertEquals("超过 90° 必须被截到 12° 上限", SystemSkyLayout.MAX_HALF_ANGLE_DEG, SystemSkyLayout.displayHalfAngleDegrees(tooClose, 0f), 1e-4f)
        assertEquals("非法入参应返回 0", 0f, SystemSkyLayout.physicalHalfAngleDegrees(0.0, 1.0), 0f)
        assertEquals("非法入参应返回 0", 0f, SystemSkyLayout.physicalHalfAngleDegrees(1.0, 0.0), 0f)
    }

    @Test
    fun `观测距离取最外侧半长轴的一点四倍`() {
        val system = sampleSystem()
        val outermost = system.planets.maxOf { it.semiMajorAxisAu }
        assertEquals(
            outermost * SystemSkyLayout.OBSERVER_DISTANCE_OVER_OUTERMOST_AU,
            SystemSkyLayout.observerDistanceAu(system),
            1e-9,
        )
    }

    @Test
    fun `单行星系统放在角距中间`() {
        assertEquals(
            (SystemSkyLayout.INNERMOST_OFFSET_DEG + SystemSkyLayout.OUTERMOST_OFFSET_DEG) * 0.5f,
            SystemSkyLayout.offsetDegreesOf(0, 1),
            1e-6f,
        )
    }

    @Test
    fun `抵达距离按目标半角反算`() {
        // 三条：① 距离放回物理公式能还原目标半角；② 永远在星体之外；
        // ③ 与恒星大小无关地给出同一个角径（红矮星 / 巨星都是 30°，即 60° 全角）
        val system = sampleSystem()
        val radiusAu = system.centerRadiusSolar * PlanetModel.SUN_RADIUS_IN_AU
        val distance = SystemSkyLayout.arrivalDistanceAu(system)
        val halfAngle = SystemSkyLayout.physicalHalfAngleDegrees(radiusAu, distance)
        assertEquals(
            "抵达半角必须等于 ARRIVAL_HALF_ANGLE_DEG",
            SystemSkyLayout.ARRIVAL_HALF_ANGLE_DEG,
            halfAngle,
            1e-3f,
        )
        assertTrue(
            "抵达距离 $distance AU 落在星体内部（半径 $radiusAu AU）",
            distance >= SystemSkyLayout.MIN_ARRIVAL_DISTANCE_RADII * radiusAu,
        )
    }

    @Test
    fun `抵达时行星都留在恒星轮廓之外`() {
        // 光球写深度：落在圆面里的行星会被真的挡住。以前最内侧固定 1.6°，
        // 抵近大太阳时前几颗行星会整个消失。
        val system = sampleSystem()
        val distance = SystemSkyLayout.arrivalDistanceAu(system)
        val bodies = SystemSkyLayout.bodiesOf(system, starDirection, distance)
        val star = bodies.first()
        assertEquals(
            "抵达时主星半角应为目标角",
            SystemSkyLayout.ARRIVAL_HALF_ANGLE_DEG,
            star.halfAngleDegrees,
            1e-2f,
        )
        bodies.drop(1).forEachIndexed { index, planet ->
            val separation = planet.angularSeparationDegrees(star)
            assertTrue(
                "第 $index 颗行星角距 $separation° 小于主星半角 ${star.halfAngleDegrees}°，会被圆面挡住",
                separation > star.halfAngleDegrees + planet.halfAngleDegrees,
            )
            assertTrue(
                "第 $index 颗行星角距 $separation° 超过 ${SystemSkyLayout.OUTERMOST_OFFSET_DEG}°",
                separation <= SystemSkyLayout.OUTERMOST_OFFSET_DEG + 0.01f,
            )
        }
    }

    @Test
    fun `停靠全角是六十度`() {
        // 负责人 2026-11-16：跃迁停靠到站时中央天体占 60° 全角（半角 30°）。
        // 这条是构图约定，不是实现细节 —— 有人改小它就会把"贴脸停靠"改没。
        assertEquals("停稳半角必须是 30°（全角 60°）", 30f, SystemSkyLayout.ARRIVAL_HALF_ANGLE_DEG, 1e-6f)
        assertEquals(
            "白光散去那一帧必须是 50° 全角（半角 25°）",
            25f,
            SystemSkyLayout.arrivalSweepStartHalfAngleDeg,
            1e-6f,
        )
    }

    @Test
    fun `抵达时行星整条外环带都在恒星轮廓之外且仍在窗内`() {
        // 60° 停靠把行星挤到 35°–44°：这条同时卡住"别被光球挡住"与"别跑出半视场 45°"。
        val system = sampleSystem()
        val distance = SystemSkyLayout.arrivalDistanceAu(system)
        val bodies = SystemSkyLayout.bodiesOf(system, starDirection, distance)
        val star = bodies.first()
        val innermost = SystemSkyLayout.planetInnermostOffsetDegrees(star.halfAngleDegrees)
        assertTrue(
            "最内侧行星角距 $innermost° 必须大于恒星半角 ${star.halfAngleDegrees}°",
            innermost > star.halfAngleDegrees + SystemSkyLayout.PLANET_HALF_ANGLE_FLOOR_DEG,
        )
        assertTrue("最外侧行星角距必须留在半视场 45° 内", SystemSkyLayout.OUTERMOST_OFFSET_DEG < 45f)
    }

    @Test
    fun `刹车滑行只预留十度全角_不改变停稳角径`() {
        // 负责人 2026-11-16：那 10° 是"留给滑行的视场余量"，不是"到站时天体只占 10°"。
        // 所以：停稳角径仍是 ARRIVAL_HALF_ANGLE_DEG，起点 = 停稳 − 5°（半角）。
        assertEquals(
            "预留量必须是 10° 全角",
            10f,
            SystemSkyLayout.BRAKING_SWEEP_FULL_ANGLE_DEG,
            1e-6f,
        )
        assertEquals(
            "起始半角 = 停稳半角 − 5°",
            SystemSkyLayout.ARRIVAL_HALF_ANGLE_DEG - 5f,
            SystemSkyLayout.arrivalSweepStartHalfAngleDeg,
            1e-6f,
        )
        assertEquals(
            "停稳半角必须等于起始半角 + 预留的一半（这条规则不改构图）",
            SystemSkyLayout.arrivalSweepStartHalfAngleDeg + SystemSkyLayout.BRAKING_SWEEP_FULL_ANGLE_DEG / 2f,
            SystemSkyLayout.ARRIVAL_HALF_ANGLE_DEG,
            1e-6f,
        )
    }

    @Test
    fun `刹车滑行的起点角径对应的距离比停稳更远`() {
        // 滑行必须是"真的在靠近"：起点距离 > 停稳距离，否则画面只能靠缩放糊弄。
        val system = sampleSystem()
        val radiusAu = system.centerRadiusSolar * PlanetModel.SUN_RADIUS_IN_AU
        val finalDistance = SystemSkyLayout.arrivalDistanceAu(system)
        val startDistance =
            SystemSkyLayout.arrivalDistanceAu(
                system,
                halfAngleDegrees = SystemSkyLayout.arrivalSweepStartHalfAngleDeg,
            )
        assertTrue(
            "起点距离 $startDistance AU 必须大于停稳距离 $finalDistance AU",
            startDistance > finalDistance,
        )
        assertEquals(
            "起点角径要能反算回来",
            SystemSkyLayout.arrivalSweepStartHalfAngleDeg,
            SystemSkyLayout.physicalHalfAngleDegrees(radiusAu, startDistance),
            1e-2f,
        )
    }

    @Test
    fun `停稳角径很小时滑行起点不会掉到零或负数`() {
        // 终值若被调到 6° 以下，`终值 − 5°` 会逼近 0：半角 0 意味着距离无穷远。
        assertEquals(0.6f, SystemSkyLayout.sweepStartHalfAngleDeg(3f), 1e-6f)
        assertEquals(0.6f, SystemSkyLayout.sweepStartHalfAngleDeg(0f), 1e-6f)
        // 正常构图下不触发下限
        assertEquals(25f, SystemSkyLayout.sweepStartHalfAngleDeg(30f), 1e-6f)
    }

    @Test
    fun `致密中心天体不算恒星`() {
        // 黑洞 / 中子星没有光球：标成 STAR 会让星体层把它们画成
        // "带米粒组织和日珥的太阳"。生成器里致密中心占 6%，这里扫到第一个为止。
        val compact =
            (0 until 200)
                .map { PlanetarySystemGenerator.generate("A1656-G3-S$it") }
                .firstOrNull { it.centerKind != SystemCenterKind.STAR }
        assertTrue("200 个系统里应该有致密中心（生成器占 6%）", compact != null)
        val bodies = SystemSkyLayout.bodiesOf(compact!!, starDirection)
        assertFalse("致密中心天体不能被标成恒星", bodies.first().isStar)
        assertEquals(
            "致密中心的类型必须跟着 SystemCenterKind",
            centerKindToSkyBodyKind(compact.centerKind),
            bodies.first().kind,
        )
        assertTrue("致密中心天体仍然必须有颜色（吸积盘 / 热表面）", bodies.first().red > 0f || bodies.first().blue > 0f)
    }

    @Test
    fun `抵达恒星系后能摊出看得见的天体`() {
        // 端到端：目标 → 行星系 → 天体。这条链断了，抵达后窗外就只有星空，
        // 而"没画出来"与"画得太小看不清"在日志里无法区分。
        val target =
            WarpTarget(
                id = "cluster:Abell 1656-G1-S1",
                name = "测试恒星系",
                kind = WarpTargetKind.PLANETARY_SYSTEM,
                direction = starDirection,
                distanceLightYears = 1.0,
            )
        val system = ProceduralUniverse.planetarySystemOf(target)
        assertTrue("恒星系目标必须能生成行星系", system != null)
        val bodies = SystemSkyLayout.bodiesOf(system!!, target.direction)
        assertEquals(system.planets.size + system.moons.size + 1, bodies.size)
        assertTrue("抵达后必须至少看得见主星", bodies.first().halfAngleDegrees > 0f)
    }

    /**
     * 扫出一个中子星系统。中子星只占生成器样本的一小部分，
     * 手写系统又容易与生成器字段漂移（见 [sampleSystem] 的注释）。
     */
    @Test
    fun `黑洞扑面和巡航共用三十度落点且接近视界时角径不回跳`() {
        val system = (0..10000).asSequence().map { PlanetarySystemGenerator.generate("BH-$it") }
            .first { it.centerKind == SystemCenterKind.BLACK_HOLE }
        val dock = SystemSkyLayout.arrivalDistanceAu(system)
        val horizon = PlanetLanding.centerSurfaceRadiusAuOf(system.centerKind, system.centerMassSolar)!!
        assertEquals(0.5, SystemSkyLayout.renderRadiusAu(system, dock) / dock, 1e-6)
        var previous = 0.0
        for (step in 0..200) {
            val d = horizon + (dock * 2 - horizon) * (200 - step) / 200
            val ratio = SystemSkyLayout.renderRadiusAu(system, d) / d
            assertTrue(ratio >= previous && ratio <= 1.0)
            previous = ratio
        }
        assertEquals(1.0, previous, 1e-6)
    }

    private fun neutronStarSystem(): PlanetarySystem =
        (0 until 400)
            .map { PlanetarySystemGenerator.generate("A1656-G3-N$it") }
            .first { it.centerKind == SystemCenterKind.NEUTRON_STAR }

    @Test
    fun `中子星抵达距离按射流尖端反算`() {
        // 负责人 2026-11-26：跃迁"突脸"时占大面积视野的是**两极射流**，本体只是中心一个小点。
        // 所以到达距离必须用射流的构图半径反算（d = framingRadii·R / tan 30°），而不是本体半径。
        // 用本体半径算会停到 24 km，12 km 的中子星糊满整个窗口（用户报的"全蓝屏"）。
        // 2026-12-06 第七轮起构图半径 = 结构包络（射流从 48R 变成 144R，包络 ≈ 180.7R），
        // 所以这里必须读 `framingRadii` 而不是直接用手写常量。
        val system = neutronStarSystem()
        val radiusAu = system.centerRadiusSolar * PlanetModel.SUN_RADIUS_IN_AU
        val framingRadii = CompactStructure.framingRadii(CompactStructureKind.NEUTRON_STAR)
        val expected =
            framingRadii * radiusAu /
                kotlin.math.tan(Math.toRadians(SystemSkyLayout.ARRIVAL_HALF_ANGLE_DEG.toDouble()))
        val distance = SystemSkyLayout.arrivalDistanceAu(system)
        assertEquals("射流尖端必须落在 30° 半角上", expected, distance, expected * 1e-6)

        val bodyHalfAngle = SystemSkyLayout.physicalHalfAngleDegrees(radiusAu, distance)
        assertTrue("本体半角 $bodyHalfAngle° 太大，射流就不是构图主体了", bodyHalfAngle < 1.2f)
        assertTrue("本体半角 $bodyHalfAngle° 太小，就看不见星体了", bodyHalfAngle > 0.2f)
    }

    @Test
    fun `中子星抵达时本体只占中心一小块且行星铺在射流外`() {
        val system = neutronStarSystem()
        val distance = SystemSkyLayout.arrivalDistanceAu(system)
        val bodies = SystemSkyLayout.bodiesOf(system, starDirection, distance)
        val star = bodies.first()
        assertEquals("中子星不能被标成恒星", SkyBodyKind.NEUTRON_STAR, star.kind)
        assertEquals(
            "本体角径必须按物理半径算（射流不吃这个角）",
            SystemSkyLayout.physicalHalfAngleDegrees(
                system.centerRadiusSolar * PlanetModel.SUN_RADIUS_IN_AU,
                distance,
            ),
            star.halfAngleDegrees,
            1e-2f,
        )
        bodies.drop(1).filter { it.kind == SkyBodyKind.PLANET }.forEachIndexed { index, planet ->
            val separation = planet.angularSeparationDegrees(star)
            // 只卡**位置**：真实产品路径用 `SystemSkyFromCruise`（按飞船真实位置算角径），
            // 这里传的是结构抵达距离，行星的物理角径会失真到 60°（不是这条测试的范围）。
            assertTrue(
                "第 $index 颗行星角距 $separation°（名 ${planet.label}）落在射流包络（30°）里，会被射流穿过",
                separation >= SystemSkyLayout.ARRIVAL_HALF_ANGLE_DEG,
            )
        }
    }

    @Test
    fun `零方向输入不会产生非法天体`() {
        val bodies = SystemSkyLayout.bodiesOf(sampleSystem(), Vec3.ZERO)
        assertEquals("即使方向退化也必须给出主星", 1 + sampleSystem().planets.size + sampleSystem().moons.size, bodies.size)
        bodies.forEachIndexed { index, body ->
            val length = kotlin.math.sqrt(
                body.direction.x * body.direction.x + body.direction.y * body.direction.y + body.direction.z * body.direction.z,
            )
            assertEquals("第 $index 个天体方向不是单位向量（长度 $length）", 1f, length, 1e-3f)
        }
    }
}
