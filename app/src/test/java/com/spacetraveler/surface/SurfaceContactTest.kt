package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.planet.BodyScale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 解析高度场接触判定（`landing-and-terrain.md` §7.2）。
 *
 * 三条必须锁住的性质：
 *
 * 1. **高度是纯函数**：同一个方向采样，结果与船位远近无关（只有距离项在变）；
 * 2. **扫掠不漏山**：一段高速位移上的最小高度必须 ≤ 沿线的任意单点采样；
 * 3. **100 m / 5 m 判定不被 AU 精度吞掉**：`Float` 在 1 AU 处 ULP ≈ 9 km，本对象必须用 Double。
 */
class SurfaceContactTest {

    /** 地球（有大气、岩质）：半径 6,371 km，种子固定 ⇒ 地形可复现。 */
    private val earth = BodyScale.fromRadiusEarth(1.0, 1.0, hasAtmosphere = true, seed = 991L)

    /** 同一颗球的高度场：与 T2 着色器用的是同一个 `forBody` 派生。 */
    private val field = TerrainHeightField.forBody(earth)

    /** 地表方向：−Z（与 `SphereProxy` / 预览测试同一套约定）。 */
    private val down = DoubleVec3(0.0, 0.0, -1.0)

    /** 该方向上的**接触面**高度（米，相对平均球面，可为负；有海的天体水下按海面 0 m）。 */
    private val terrainHeightM = field.contactHeightM(down)

    /**
     * 把"离平均球面 `altitudeM` 米"换成系内 AU 坐标。
     *
     * 中心放在 1 AU 处（真实行星系量级），用来暴露 Float 的精度问题：
     * 中心点若经过 `Vec3`，ULP 会让 5 m 的判定变成 ±9 km。
     */
    private fun shipAtSurfacePlus(altitudeM: Double): DoubleVec3 {
        val distanceM = earth.radiusM + terrainHeightM + altitudeM
        val distanceAu = distanceM / SurfaceProximity.METERS_PER_AU
        return DoubleVec3(CENTER.x, 0.0, -distanceAu)
    }

    @Test
    fun `离地高度等于球心距减去表面半径与地形高度`() {
        val sample = SurfaceContact.sample(shipAtSurfacePlus(100.0), CENTER, earth.radiusM, field)
        assertEquals(100.0, sample.altitudeM, 1e-3)
        assertEquals(-1.0, sample.directionUnit.z, 1e-9)
    }

    @Test
    fun `进入地形内部时离地高度为负`() {
        val sample = SurfaceContact.sample(shipAtSurfacePlus(-250.0), CENTER, earth.radiusM, field)
        assertEquals(-250.0, sample.altitudeM, 1e-3)
    }

    @Test
    fun `飞行模式地板是一百米_降落模式悬停是五米`() {
        // 2026-11-19 产品口径：飞行模式贴到 100 m 就重置、不锁存；5 m 只属于降落模式（未实现）
        assertEquals(100.0, SurfaceContact.FLIGHT_FLOOR_ALTITUDE_M, 0.0)
        assertEquals(
            SurfaceBandSpec.TOUCHDOWN_ALTITUDE_M,
            SurfaceContact.LANDING_HOVER_ALTITUDE_M,
            0.0,
        )
        assertEquals(
            SurfaceContact.FLIGHT_FLOOR_ALTITUDE_M,
            SurfaceContactMode.FLIGHT.floorAltitudeM,
            0.0,
        )
        assertEquals(
            SurfaceContact.LANDING_HOVER_ALTITUDE_M,
            SurfaceContactMode.LANDING.floorAltitudeM,
            0.0,
        )
        assertFalse("飞行模式贴地只重置高度，不锁存", SurfaceContactMode.FLIGHT.latchesOnFloor)
        assertTrue("降落模式锁存后不能移动", SurfaceContactMode.LANDING.latchesOnFloor)
        assertTrue(
            "飞行地板必须高于 T4 门槛，否则飞行模式会掉进落地带的 5 m",
            SurfaceContact.FLIGHT_FLOOR_ALTITUDE_M > SurfaceBandSpec.TOUCHDOWN_ALTITUDE_M,
        )
    }

    @Test
    fun `地板判定按模式取高度`() {
        assertTrue(SurfaceContact.reachedFloor(99.9, SurfaceContactMode.FLIGHT.floorAltitudeM))
        assertTrue(SurfaceContact.reachedFloor(100.0, SurfaceContactMode.FLIGHT.floorAltitudeM))
        assertFalse(SurfaceContact.reachedFloor(100.1, SurfaceContactMode.FLIGHT.floorAltitudeM))
        assertTrue(SurfaceContact.reachedFloor(4.9, SurfaceContactMode.LANDING.floorAltitudeM))
        assertFalse(SurfaceContact.reachedFloor(5.1, SurfaceContactMode.LANDING.floorAltitudeM))
        assertFalse(SurfaceContact.reachedFloor(Double.POSITIVE_INFINITY, 100.0))
    }

    @Test
    fun `自动降落停在悬停高度上时必须判成触地`() {
        // BUG-0150：下降收尾与地板判定是两条路径，逐位比较会让"刚好停在 5 m"判成"还没到"，
        // 于是 `锁存=false` / `着陆=未着陆`。容差 1 mm 只吸收浮点末位差；
        // 下降收尾那最多 5 cm 的残余由 `advanceLandingDescent` 摆到精确悬停距离来消掉。
        val hover = SurfaceContactMode.LANDING.floorAltitudeM
        assertTrue(
            "只差浮点末位也要算触地",
            SurfaceContact.reachedFloor(hover + 1e-9, hover),
        )
        assertTrue(
            "1 mm 容差内的差值都算触地",
            SurfaceContact.reachedFloor(hover + 0.0005, hover),
        )
        assertFalse(
            "容差不得吞掉毫米以上的真实高度",
            SurfaceContact.reachedFloor(hover + 0.011, hover),
        )
    }

    @Test
    fun `重置距离取船正下方与扫掠最低点中较高的地形`() {
        // 扫掠最低点在前方（另一方向），船正下方是另一处地形 —— 取两者较高者
        val otherDirection = DoubleVec3(0.30, 0.20, -0.932).normalized()
        val expectedTerrain =
            maxOf(field.contactHeightM(down), field.contactHeightM(otherDirection))
        val sample = SurfaceContact.Sample(altitudeM = -50.0, directionUnit = otherDirection)
        val hold =
            SurfaceContact.holdDistanceM(
                sample = sample,
                surfaceRadiusM = earth.radiusM,
                field = field,
                floorAltitudeM = SurfaceContact.FLIGHT_FLOOR_ALTITUDE_M,
                shipDirectionUnit = down,
            )
        assertEquals(earth.radiusM + expectedTerrain + 100.0, hold, 1e-6)
    }

    @Test
    fun `刷回后船正下方的离地高度不低于地板`() {
        // 不变式：按 holdDistanceM 刷回（沿船自己的径向）后，同一方向的采样必须 ≥ 地板
        val floor = SurfaceContact.FLIGHT_FLOOR_ALTITUDE_M
        val sample = SurfaceContact.sample(shipAtSurfacePlus(2.0), CENTER, earth.radiusM, field)
        val hold =
            SurfaceContact.holdDistanceM(
                sample = sample,
                surfaceRadiusM = earth.radiusM,
                field = field,
                floorAltitudeM = floor,
                shipDirectionUnit = down,
            )
        val snapped = DoubleVec3(CENTER.x, 0.0, -hold / SurfaceProximity.METERS_PER_AU)
        val after = SurfaceContact.sample(snapped, CENTER, earth.radiusM, field)
        assertEquals(floor, after.altitudeM, 1e-3)
    }

    @Test
    fun `致密天体的平坦伪高度场刷回目标恰为光球半径加地板`() {
        // BUG-0201 第 2 次的场景（2026-11-26，中子星 R=12 km、船在光球上方 20 m）：
        // 这里的量级与行星差 5 个数量级（8e-8 AU），而地板是固定 100 m。
        // 必须锁住三件事：读数、刷回目标、刷回后的读数 —— 三者用同一套算术，
        // 否则日志会出现"扫掠最低 39.65 m / 地板 100.0 m「已重置到地板高度」"这种自相矛盾。
        val starRadiusM = 12_000.0
        val flat = TerrainHeightField.flat(bodySeed = 20_261_126L, surfaceRadiusM = starRadiusM)
        val floor = SurfaceContact.FLIGHT_FLOOR_ALTITUDE_M
        val starCenter = DoubleVec3(0.0, 0.0, 0.0)
        val ship =
            DoubleVec3(
                0.0,
                0.0,
                -(starRadiusM + 20.0) / SurfaceProximity.METERS_PER_AU,
            )
        val sample = SurfaceContact.sample(ship, starCenter, starRadiusM, flat)
        assertEquals(20.0, sample.altitudeM, 1e-6)
        val hold =
            SurfaceContact.holdDistanceM(
                sample = sample,
                surfaceRadiusM = starRadiusM,
                field = flat,
                floorAltitudeM = floor,
                shipDirectionUnit = sample.directionUnit,
            )
        // 刷回目标是"球心距"，不是"离地高度"：必须正好是 光球半径 + 地板
        assertEquals(starRadiusM + floor, hold, 1e-6)
        val snapped = DoubleVec3(0.0, 0.0, -hold / SurfaceProximity.METERS_PER_AU)
        val after = SurfaceContact.sample(snapped, starCenter, starRadiusM, flat)
        assertEquals(floor, after.altitudeM, 1e-6)
    }

    @Test
    fun `扫掠的最小高度不超过起点与终点`() {
        // 从"地表上方 10 km"一路穿到"地表下 1 km"：扫掠必须发现 ≤ −1000 m 的采样
        val from = shipAtSurfacePlus(10_000.0)
        val to = shipAtSurfacePlus(-1_000.0)
        val worst = SurfaceContact.minimumAlong(from, to, CENTER, earth.radiusM, field)
        assertTrue("扫掠应发现最低点 ≤ 终点高度，实际 ${worst.altitudeM}", worst.altitudeM <= -999.0)
    }

    @Test
    fun `扫掠在近似水平的位移上不误报触地`() {
        // 沿"地表上方 3 km"的切向移动 3 km：所有采样都远高于 100 m 地板
        val from = shipAtSurfacePlus(3_000.0)
        val to = from + DoubleVec3(3_000.0, 0.0, 0.0) / SurfaceProximity.METERS_PER_AU
        val worst = SurfaceContact.minimumAlong(from, to, CENTER, earth.radiusM, field)
        assertTrue("水平位移不该触地，实际最小离地=${worst.altitudeM}", worst.altitudeM > 1_000.0)
    }

    @Test
    fun `停在地板上爬升时不刷回`() {
        // BUG-0194：扫掠从本帧起点开始采样，停在地板抬头起飞时最小高度恒等于地板。
        // 只看最小高度会把这一帧的爬升整帧撤销，飞船永久钉在 100 m。
        val floor = SurfaceContact.FLIGHT_FLOOR_ALTITUDE_M
        assertFalse(
            "起点=地板、终点=地板+2.5 m（爬升）不该刷回",
            SurfaceContact.needsFloorReset(
                minimumAltitudeM = floor,
                startAltitudeM = floor,
                endAltitudeM = floor + 2.5,
                floorAltitudeM = floor,
            ),
        )
        assertFalse(
            "继续爬升（起点已在地板上方）更不该刷回",
            SurfaceContact.needsFloorReset(
                minimumAltitudeM = floor + 2.5,
                startAltitudeM = floor + 2.5,
                endAltitudeM = floor + 5.0,
                floorAltitudeM = floor,
            ),
        )
    }

    @Test
    fun `正好停在地板上不算穿地_不刷回`() {
        // BUG-0194 形态 B：起飞剖面把船送到精确的 100 m 后，船的前进速度是 0。
        // 若"终点=地板"就判触地，组合根每帧 `haltForwardSpeed()` ⇒ 推满杆也起不来。
        val floor = SurfaceContact.FLIGHT_FLOOR_ALTITUDE_M
        assertFalse(
            "起点=终点=地板（悬停 / 起飞剖面收尾）不该刷回",
            SurfaceContact.needsFloorReset(
                minimumAltitudeM = floor,
                startAltitudeM = floor,
                endAltitudeM = floor,
                floorAltitudeM = floor,
            ),
        )
        assertFalse(
            "地板上下 1 mm 以内的抖动也不该刷回",
            SurfaceContact.needsFloorReset(
                minimumAltitudeM = floor - 0.0005,
                startAltitudeM = floor,
                endAltitudeM = floor - 0.0005,
                floorAltitudeM = floor,
            ),
        )
        assertTrue(
            "从 150 m 掉到 90 m（真的穿到地板以下）必须刷回",
            SurfaceContact.needsFloorReset(
                minimumAltitudeM = 90.0,
                startAltitudeM = 150.0,
                endAltitudeM = 90.0,
                floorAltitudeM = floor,
            ),
        )
        assertTrue(
            "已经埋在地板下方、正在往上爬，也要先托回地板（否则会一路从地形里穿出去）",
            SurfaceContact.needsFloorReset(
                minimumAltitudeM = -500.0,
                startAltitudeM = -800.0,
                endAltitudeM = -500.0,
                floorAltitudeM = floor,
            ),
        )
    }

    @Test
    fun `水平掠地穿过山时仍然刷回`() {
        // 条件 ②：扫掠里真的进了地形、结束高度没有比起点更高 ⇒ 刷回（扫掠的原始用途）
        val floor = SurfaceContact.FLIGHT_FLOOR_ALTITUDE_M
        assertTrue(
            SurfaceContact.needsFloorReset(
                minimumAltitudeM = -95.0,
                startAltitudeM = 105.0,
                endAltitudeM = 105.0,
                floorAltitudeM = floor,
            ),
        )
    }

    @Test
    fun `爬升越过山脊时不刷回`() {
        // 起点 105 m、终点 300 m：中间虽然扫到山里，但这一帧确实在向上走 ——
        // 刷回会把"爬升"变成"被按回山脚"。下一帧不再爬升时条件 ② 仍会兜底救援。
        val floor = SurfaceContact.FLIGHT_FLOOR_ALTITUDE_M
        assertFalse(
            SurfaceContact.needsFloorReset(
                minimumAltitudeM = -95.0,
                startAltitudeM = 105.0,
                endAltitudeM = 300.0,
                floorAltitudeM = floor,
            ),
        )
    }

    @Test
    fun `地板判定对非有限输入不抛也不乱判`() {
        val floor = SurfaceContact.FLIGHT_FLOOR_ALTITUDE_M
        assertFalse(
            SurfaceContact.needsFloorReset(
                minimumAltitudeM = Double.NaN,
                startAltitudeM = floor,
                endAltitudeM = floor + 1.0,
                floorAltitudeM = floor,
            ),
        )
        assertFalse(
            SurfaceContact.needsFloorReset(
                minimumAltitudeM = floor,
                startAltitudeM = floor,
                endAltitudeM = Double.POSITIVE_INFINITY,
                floorAltitudeM = floor,
            ),
        )
    }

    @Test
    fun `一百米地板在 1 AU 尺度上仍然可分辨`() {        // 逐米逼近：+101 m 不算触地，+99 m 算触地。Float 中心点会把两者都算成同一个数
        val floor = SurfaceContactMode.FLIGHT.floorAltitudeM
        val above = SurfaceContact.sample(shipAtSurfacePlus(floor + 1.0), CENTER, earth.radiusM, field)
        val below = SurfaceContact.sample(shipAtSurfacePlus(floor - 1.0), CENTER, earth.radiusM, field)
        assertFalse(SurfaceContact.reachedFloor(above.altitudeM, floor))
        assertTrue(SurfaceContact.reachedFloor(below.altitudeM, floor))
        assertTrue(
            "两米之差必须能分辨（Float 在 1 AU 处 ULP ≈ 9 km）",
            above.altitudeM - below.altitudeM > 1.5,
        )
    }

    @Test
    fun `飞行地板与降落高度都在深度可靠带内`() {
        // **2026-12-11 口径**：接管门已退场（全程分级加载），"落在 T3 带内"不再是高度判据。
        // 仍然成立的不变式只有两条：
        // 1. 飞行地板高于降落悬停高度（两种模式的分界不能翻）；
        // 2. 两者的渲染视距都远小于深度可靠线（100 km），不需要压缩档介入。
        val flightFloor = SurfaceContact.FLIGHT_FLOOR_ALTITUDE_M
        assertTrue(
            "飞行地板必须仍然高于降落悬停高度（两种模式的分界不能翻）",
            flightFloor > SurfaceContact.LANDING_HOVER_ALTITUDE_M,
        )
        listOf(flightFloor, SurfaceContact.LANDING_HOVER_ALTITUDE_M).forEach { altitudeM ->
            val reach = SurfaceDrawDistance.groundDrawDistanceM(earth.radiusM, altitudeM)
            assertTrue(
                "离地 $altitudeM m 的渲染视距 ${reach}m 必须远小于深度可靠线",
                reach <= SurfaceDrawDistance.GROUND_DRAW_CEILING_M + 1e-6,
            )
        }
    }

    @Test
    fun `贴地视距仍然覆盖到地平线`() {
        // 全程分级加载之后，"够不够到地平线"由 `horizonReachM`（不夹断）回答，
        // 不是由接管门回答。这条锁住两个口径的方向：真实覆盖 = 1.2 × 地平距。
        val altitudeM = 300.0
        val horizonM = SurfaceDrawDistance.horizonDistanceM(earth.radiusM, altitudeM)
        assertEquals(
            SurfaceDrawDistance.GROUND_HORIZON_MARGIN * horizonM,
            SurfaceDrawDistance.horizonReachM(earth.radiusM, altitudeM),
            1e-6,
        )
    }

    @Test
    fun `有液态水的天体水下按海面零米算_干天体按地形算`() {
        // 负责人 2026-11-20 口径：停在海面 —— "地形高 < 0 且天体有液态水时按 0 m 算"。
        // 同一条地形给出两个面：几何 / 画色仍用 heightM（海床必须画出来），
        // 接触面用 contactHeightM（水下压平到 0）。
        val wet = TerrainHeightField(bodySeed = earth.seed, amplitudeM = 6_000.0, hasLiquidWater = true)
        val dry = TerrainHeightField(bodySeed = earth.seed, amplitudeM = 6_000.0, hasLiquidWater = false)
        val deepSea = firstDirectionWhere { dry.heightM(it) < -100.0 }
        val hill = firstDirectionWhere { dry.heightM(it) > +100.0 }

        assertEquals(0.0, wet.contactHeightM(deepSea), 0.0)
        assertEquals("干天体的接触面就是地形", dry.heightM(deepSea), dry.contactHeightM(deepSea), 0.0)
        assertEquals("陆地上有海的天体不做任何改动", dry.heightM(hill), wet.contactHeightM(hill), 0.0)
    }

    @Test
    fun `洋面上悬停五米读数是水面上方五米_不是海床上方五米`() {
        val wet = TerrainHeightField(bodySeed = earth.seed, amplitudeM = 6_000.0, hasLiquidWater = true)
        val dry = TerrainHeightField(bodySeed = earth.seed, amplitudeM = 6_000.0, hasLiquidWater = false)
        val deepSea = firstDirectionWhere { dry.heightM(it) < -1_000.0 }

        // 船心距 = 平均半径 + 海面 0 m + 5 m：这正是 `land 5 2 -20 -140` 摆出来的位置
        val distanceAu = (earth.radiusM + 5.0) / SurfaceProximity.METERS_PER_AU
        val ship = DoubleVec3(CENTER.x + deepSea.x * distanceAu, deepSea.y * distanceAu, deepSea.z * distanceAu)
        val onSea = SurfaceContact.sample(ship, CENTER, earth.radiusM, wet)
        assertEquals(5.0, onSea.altitudeM, 1e-3)

        // 同一个船位按"海床是地面"算，读数会是上千米 —— 那正是改之前把船沉到海底的形态
        val onSeabed = SurfaceContact.sample(ship, CENTER, earth.radiusM, dry)
        assertTrue(
            "海床口径应读到上千米（实际 ${onSeabed.altitudeM} m），否则这条测不出海面判据",
            onSeabed.altitudeM > 1_000.0,
        )
    }

    /**
     * 扫出第一个满足条件的方向（天体坐标系单位向量）。
     *
     * 不写死经纬度：种子一换地形就变，硬编码的"深海点"会变成陆地，测试随即变成
     * "断言从未成立"却仍然绿。扫描范围覆盖整个球面（纬度 −75°…75°、经度每 15°）。
     */
    private fun firstDirectionWhere(predicate: (DoubleVec3) -> Boolean): DoubleVec3 {
        for (latitudeDeg in -75..75 step 15) {
            val latitude = Math.toRadians(latitudeDeg.toDouble())
            for (longitudeDeg in 0 until 360 step 15) {
                val longitude = Math.toRadians(longitudeDeg.toDouble())
                val direction =
                    DoubleVec3(
                        Math.cos(latitude) * Math.sin(longitude),
                        Math.sin(latitude),
                        Math.cos(latitude) * Math.cos(longitude),
                    )
                if (predicate(direction)) return direction
            }
        }
        throw AssertionError("整颗球面都找不到满足条件的方向 —— 判据或种子变了")
    }

    private companion object {
        /** 天体中心（AU）：放在 1 AU 处，与真实行星系的量级一致。 */
        val CENTER = DoubleVec3(1.0, 0.0, 0.0)
    }
}
