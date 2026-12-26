package com.spacetraveler.universe

import com.spacetraveler.galaxy.GalacticFrame
import com.spacetraveler.galaxy.GalacticOdometry
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.universe.GalaxySkyBakeOrder
import com.spacetraveler.universe.SkyFollow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [SkyFollow] 的 JVM 锁：基线、阈值、偏航角与"就绪才换图"这条链。
 *
 * 环境：纯 JVM（不碰 Stage / 贴图 / 线程）。所以这里能过的用例说明决策层与平台解耦，
 * 也是 `modular-decoupling.mdc` 的"能不能脱离模拟器测试"那一栏。
 *
 * 坐标约定：`tilt = 0, roll = 0` 时模型 `+X` 正好对应天球 `+X`（向外飞的径向），
 * 模型 `+Z` 对应天球 `+Z`（切向）。
 */
class SkyFollowTest {

    private val flatFrame = GalacticFrame(tiltDegrees = 0.0, rollDegrees = 0.0)
    private val testGalaxyId = "galaxy:test"

    /** 一架已进入、且**抵达那张天图已经绑好**、还没飞的跟随器。 */
    private fun entered(): SkyFollow {
        val follow = SkyFollow()
        val entry = follow.enter(testGalaxyId, diskRadiusKpc = 24.0, frame = flatFrame, travelledLightYears = 0.0)
        // 抵达时窗外的就是进入点那张图：组合根换上之后会 `onBound`。
        // 不模拟这一步的话待烘槽一直占着，后续重烘会被节流挡住（那是正确行为，见 `isPendingStale`）。
        follow.onBound(entry.key)
        return follow
    }

    @Test
    fun `进入点的键与抵达那张天图一致`() {
        val order = GalaxySkyBakeOrder.entry(testGalaxyId)
        val expected = GalacticOdometry.bucketKeyOf(testGalaxyId, 8.15, 0.0)
        assertEquals("抵达订单必须落在进入点桶里，否则刚进星系会立刻重烘", expected, order.key)
        assertEquals("进入点半径必须与配方默认观察者一致", 8.15, order.parameters.observerRadiusKpc, 1e-9)
        assertEquals(0.0, order.parameters.observerHeightKpc, 1e-9)
    }

    @Test
    fun `enter 之后原地不动既不改偏航也不重烘`() {
        val follow = entered()
        val tick = follow.tick(testGalaxyId, travelledLightYears = 0.0, heading = DoubleVec3(1.0, 0.0, 0.0))
        assertEquals("基线对齐时偏航应为 0", 0f, tick.bandYawRadians, 1e-6f)
        assertNull("没有位移就不该排烘焙", tick.bakeOrder)
    }

    @Test
    fun `径向飞出零点三kpc才重烘且同一桶只排一次`() {
        val follow = entered()
        // 0.29 kpc = 945.85 ly：差一点没到阈值
        val below = 0.29 * GalacticOdometry.LIGHT_YEARS_PER_KPC
        assertNull(
            "0.29 kpc 不该触发重烘",
            follow.tick(testGalaxyId, below, DoubleVec3(1.0, 0.0, 0.0)).bakeOrder,
        )
        // 再飞 0.04 kpc：总位移 0.33 kpc，越过 0.30 阈值
        val above = 0.33 * GalacticOdometry.LIGHT_YEARS_PER_KPC
        val triggered = follow.tick(testGalaxyId, above, DoubleVec3(1.0, 0.0, 0.0)).bakeOrder
        assertNotNull("0.33 kpc 必须排一次烘焙", triggered)
        assertEquals(testGalaxyId, triggered!!.galaxyId)
        assertEquals(
            "半径桶应该刚好加一档",
            GalacticOdometry.bucketKeyOf(testGalaxyId, 8.48, 0.0),
            triggered.key,
        )
        assertNull(
            "同一个桶第二次经过不该再排一次",
            follow.tick(testGalaxyId, above, DoubleVec3(1.0, 0.0, 0.0)).bakeOrder,
        )
    }

    @Test
    fun `切向飞行只改偏航不重烘`() {
        val follow = entered()
        // 沿 +Z 飞 0.5 kpc：半径几乎不变，只有方位角变
        val tick = follow.tick(
            testGalaxyId,
            travelledLightYears = 0.5 * GalacticOdometry.LIGHT_YEARS_PER_KPC,
            heading = DoubleVec3(0.0, 0.0, 1.0),
        )
        assertTrue("沿 +Z 飞必须让偏航变负（实际 %.4f rad）".format(tick.bandYawRadians), tick.bandYawRadians < 0f)
        assertTrue("切向位移不该超过 0.1 rad（实际 %.4f）".format(tick.bandYawRadians), tick.bandYawRadians > -0.1f)
        assertNull("切向不重烘 —— 方位角靠转天球免费实现", tick.bakeOrder)
    }

    @Test
    fun `烘焙没就绪时不换图 就绪后只换一次`() {
        val follow = entered()
        follow.tick(testGalaxyId, 0.35 * GalacticOdometry.LIGHT_YEARS_PER_KPC, DoubleVec3(1.0, 0.0, 0.0))
        assertNull("缓存没就绪时不该换图", follow.takeApplicableOrder { false })
        val pending = follow.pendingSkyKey
        assertNotNull("触发重烘之后应有待换的键", pending)
        val order = follow.takeApplicableOrder { it == pending }
        assertNotNull("就绪后应该换一次", order)
        follow.onBound(order!!.key)
        assertNull("换过之后同一张不该重复换", follow.takeApplicableOrder { true })
        assertEquals(order.key, follow.appliedSkyKey)
    }

    @Test
    fun `离开星系把偏航复位并把跟踪清空`() {
        val follow = entered()
        follow.tick(testGalaxyId, 0.5 * GalacticOdometry.LIGHT_YEARS_PER_KPC, DoubleVec3(0.0, 0.0, 1.0))
        assertTrue(follow.isTracking)
        val tick = follow.tick(null, 0.5 * GalacticOdometry.LIGHT_YEARS_PER_KPC, DoubleVec3(0.0, 0.0, 1.0))
        assertEquals("不在星系内偏航必须是 0", 0f, tick.bandYawRadians, 1e-9f)
        assertFalse(follow.isTracking)
        assertNull(follow.observer)
    }

    @Test
    fun `同一星系重复 enter 不重置基线`() {
        val follow = entered()
        val travelled = 0.5 * GalacticOdometry.LIGHT_YEARS_PER_KPC
        follow.tick(testGalaxyId, travelled, DoubleVec3(0.0, 0.0, 1.0))
        // 组合根每帧都可能"确保已进入"：重复 enter 不能把已经飞出的位移抹掉
        follow.enter(testGalaxyId, diskRadiusKpc = 24.0, frame = flatFrame, travelledLightYears = travelled)
        val tick = follow.tick(testGalaxyId, travelled + 1.0, DoubleVec3(0.0, 0.0, 1.0))
        assertTrue(
            "基线被打回进入点会让偏航归零（实际 %.5f）".format(tick.bandYawRadians),
            tick.bandYawRadians < -0.01f,
        )
    }

    @Test
    fun `非有限里程不产生位移`() {
        val follow = entered()
        val tick = follow.tick(testGalaxyId, Double.NaN, DoubleVec3(1.0, 0.0, 0.0))
        assertEquals(0f, tick.bandYawRadians, 1e-9f)
        assertTrue("坏数不该把跟踪状态打掉", follow.isTracking)
        assertNull("坏数也不该排烘焙", tick.bakeOrder)
    }

    @Test
    fun `待烘那张还没换上时不许每帧排新单`() {
        // 2026-11-15 模拟器实测：星系档一帧几百 kpc，桶号帧帧变，
        // 于是每帧排一次烘焙（一帧十条 `越过阈值`），队列永远清不空。
        val follow = entered()
        val kpc = GalacticOdometry.LIGHT_YEARS_PER_KPC
        val first = follow.tick(testGalaxyId, 0.35 * kpc, DoubleVec3(1.0, 0.0, 0.0)).bakeOrder
        assertNotNull("第一次越过阈值应该排一次", first)
        // 连续推进：每帧都换桶，但上一张还在烘 → 不该再排
        var travelled = 0.35 * kpc
        val spurious = mutableListOf<GalaxySkyBakeOrder>()
        repeat(20) {
            travelled += 0.31 * kpc
            follow.tick(testGalaxyId, travelled, DoubleVec3(1.0, 0.0, 0.0)).bakeOrder?.let { spurious += it }
        }
        assertEquals("待烘单还没换上时不该追加新单（实际 ${spurious.map { it.key }}）", 0, spurious.size)
        // 换上之后允许排下一张
        follow.takeApplicableOrder { it == follow.pendingSkyKey }?.let { follow.onBound(it.key) }
        val afterBound = follow.tick(testGalaxyId, travelled + 0.31 * kpc, DoubleVec3(1.0, 0.0, 0.0)).bakeOrder
        assertNotNull("上一张换上之后应该能排新的一张", afterBound)
    }

    @Test
    fun `天图判为烘不出来之后读数不再声称窗外有那张图`() {
        // 缺口 #22 后半：烘不出来要改黑底。读数必须跟着变 —— 否则取证时
        // 「窗外键=<失败那张>」会让人误判成"天图还挂在窗外"。
        val follow = entered()
        assertTrue(
            "刚绑上时应报这张键",
            follow.statusText().contains("窗外键=${follow.pendingSkyKey}"),
        )
        follow.onDropped()
        assertTrue("应报窗外键为 -", follow.statusText().contains("窗外键=-"))
        assertTrue(
            "待烘槽仍应占着那张键（否则会每帧重排同一次烘焙）",
            follow.statusText().contains("待烘键=${follow.pendingSkyKey}"),
        )
    }

    @Test
    fun `纵向飞出盘外读数被夹住 不会每帧跨几百个桶`() {
        // 船头朝下、星系档飞 4 s：不夹的话高度到 −3.8e5 kpc（实测），
        // 高度桶每帧跳几百个，烘焙线程被打满。
        val follow = entered()
        val kpc = GalacticOdometry.LIGHT_YEARS_PER_KPC
        // 朝模型 −Y（= 天球 −Y，flatFrame 下同向）飞 100 kpc
        follow.tick(testGalaxyId, 100.0 * kpc, DoubleVec3(0.0, -1.0, 0.0))
        val observer = follow.observer
        assertNotNull(observer)
        assertEquals(
            "高度读数必须夹在 ±MAX_READ_HEIGHT_KPC",
            -GalacticOdometry.MAX_READ_HEIGHT_KPC,
            observer!!.heightKpc,
            1e-9,
        )
        // 再飞 1000 kpc：读数不再变，桶号也不该再变
        val keyBefore = follow.pendingSkyKey
        follow.tick(testGalaxyId, 1100.0 * kpc, DoubleVec3(0.0, -1.0, 0.0))
        assertEquals("夹住之后高度桶不该再动", keyBefore, follow.pendingSkyKey)
    }

    @Test
    fun lateBakeDoesNotSwallowTheLastKiloparsec() {
        val follow = entered()
        val inward = DoubleVec3(-1.0, 0.0, 0.0)
        val unit = GalacticOdometry.LIGHT_YEARS_PER_KPC
        val first = follow.tick(testGalaxyId, .31 * unit, inward).bakeOrder!!
        assertNull(follow.tick(testGalaxyId, 1.31 * unit, inward).bakeOrder)
        follow.onBound(follow.takeApplicableOrder { it == first.key }!!.key)
        val latest = follow.tick(testGalaxyId, 1.31 * unit, inward).bakeOrder!!
        assertEquals(6.84, latest.parameters.observerRadiusKpc, 1e-6)
        follow.onBound(latest.key)
        repeat(1000) { assertNull(follow.tick(testGalaxyId, 1.31 * unit, inward).bakeOrder) }
    }

    @Test
    fun turnBackRejectsLateRegistrationAndKeepsTheOriginal() {
        val follow = entered()
        val entry = follow.appliedSkyKey
        val unit = GalacticOdometry.LIGHT_YEARS_PER_KPC
        val first = follow.tick(testGalaxyId, .31 * unit, DoubleVec3(-1.0, 0.0, 0.0)).bakeOrder!!
        follow.tick(testGalaxyId, .62 * unit, DoubleVec3(1.0, 0.0, 0.0))
        assertNull(follow.takeApplicableOrder { true })
        follow.onBound(first.key)
        assertEquals(entry, follow.appliedSkyKey)
    }

    @Test
    fun lostSameKeyRetriesOnceWithoutMoving() {
        val follow = entered()
        val heading = DoubleVec3(1.0, 0.0, 0.0)
        val travel = .35 * GalacticOdometry.LIGHT_YEARS_PER_KPC
        val first = follow.tick(testGalaxyId, travel, heading).bakeOrder!!
        val retries = List(SkyFollow.PENDING_TIMEOUT_FRAMES + 1) {
            follow.tick(testGalaxyId, travel, heading).bakeOrder?.key
        }.filterNotNull()
        assertEquals(listOf(first.key), retries)
    }

    @Test
    fun fullQuarterOrbitChangesTheSamplingPoint() {
        val follow = entered()
        val r = 8.15
        val order = follow.tick(testGalaxyId, r * kotlin.math.sqrt(2.0) * GalacticOdometry.LIGHT_YEARS_PER_KPC,
            DoubleVec3(-1.0, 0.0, 1.0)).bakeOrder!!
        assertEquals(r, order.parameters.observerRadiusKpc, 1e-6)
        assertEquals(90.0, order.parameters.observerAzimuthDegrees, 1e-6)
        assertTrue(order.key != follow.appliedSkyKey)
    }

    @Test
    fun slowInFlightBakeSurvivesTimeoutAndCatchesUp() {
        val moving = entered()
        val ly = GalacticOdometry.LIGHT_YEARS_PER_KPC
        val direction = DoubleVec3(-1.0, 0.0, 0.0)
        val order = moving.tick(testGalaxyId, .31 * ly, direction).bakeOrder!!
        repeat(2000) { i ->
            moving.advance((.31 + i * .0005) * ly, direction)
            assertNull(moving.poll { it == order.key }.bakeOrder)
        }
        moving.onBound(moving.takeApplicableOrder { true }!!.key)
        assertEquals(6.84, moving.poll().bakeOrder!!.parameters.observerRadiusKpc, 1e-8)
    }

    @Test
    fun azimuthCacheWrapsAndCrossingZeroDoesNotRebake() {
        val a = GalaxySkyBakeOrder.following(testGalaxyId, 8.15, 0.0, -0.01)
        val b = GalaxySkyBakeOrder.following(testGalaxyId, 8.15, 0.0, 359.99)
        assertEquals(a.key, b.key)
        assertEquals(GalaxySkyBakeOrder.entry(testGalaxyId).key, a.key)
    }
}
