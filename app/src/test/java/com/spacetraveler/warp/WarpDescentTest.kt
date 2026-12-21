package com.spacetraveler.warp

import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.WarpTargetKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「跃迁分级下潜」的回归锁（`galaxy-model-and-approach.md` §4）。
 *
 * ## 为什么这条必须单测
 *
 * 下潜是**跃迁手感**的核心，而它的每种情形都要"先锁目标、按住越界档充能 3 s、
 * 再飞完一次跃迁"才能触发 —— 模拟器没有可自动化的输入链路（KB C13），
 * 靠设备一次只能跑到其中一两种情形。做成纯函数之后这里把 §4 的清单逐条钉住。
 *
 * 断言的全部是**可判定的行为**：降哪一档、锁谁、开不开窗口、清不清目标、
 * 速度落在哪个区间。没有一条是"看起来对不对"。
 */
class WarpDescentTest {

    /** 造一个跃迁目标；方向按给定的单位向量。 */
    private fun target(
        id: String,
        kind: WarpTargetKind,
        direction: Vec3 = Vec3.FORWARD,
        distanceLightYears: Double = 1.0,
        parentId: String? = null,
    ): WarpTarget =
        WarpTarget(
            id = id,
            name = id,
            kind = kind,
            direction = direction,
            distanceLightYears = distanceLightYears,
            parentId = parentId,
        )

    /** 一个简单的子结构表：`parentId -> members`。 */
    private fun childrenOf(vararg pairs: Pair<String, List<WarpTarget>>): (String) -> List<WarpTarget> {
        val map = pairs.toMap()
        return { parentId -> map[parentId].orEmpty() }
    }

    @Test
    fun `抵达星系团是航点：降一档并转向成员星系`() {
        val member = target("gal-a", WarpTargetKind.GALAXY, parentId = "cluster-1")
        val plan = WarpDescent.planDescent(
            arrivedKind = WarpTargetKind.GALAXY_CLUSTER,
            arrivedId = "cluster-1",
            childrenOf = childrenOf("cluster-1" to listOf(member)),
            heading = Vec3.FORWARD,
            tier = ThrottleTier.JUMP_CLUSTER,
            overdrive = false,
        )
        assertEquals(WarpDescent.DescentOutcome.WAYPOINT, plan.outcome)
        assertEquals("结构层级要求降一档：团跃迁 → 星系群跃迁", ThrottleTier.JUMP_GROUP, plan.nextTier)
        assertEquals(member, plan.nextTarget)
        assertTrue("航点不开退出窗口", !plan.opensExitWindow)
        assertTrue("航点不清目标", !plan.clearsTarget)
    }

    @Test
    fun `顶档抵达星系团也只降一档，不跳级`() {
        val member = target("gal-b", WarpTargetKind.GALAXY, parentId = "cluster-2")
        val plan = WarpDescent.planDescent(
            arrivedKind = WarpTargetKind.GALAXY_CLUSTER,
            arrivedId = "cluster-2",
            childrenOf = childrenOf("cluster-2" to listOf(member)),
            heading = Vec3.FORWARD,
            tier = ThrottleTier.JUMP_OBSERVABLE,
            overdrive = false,
        )
        assertEquals(
            "结构这一轴只负责'每深入一层降一档'：顶档抵达团也只降到超星系团，不跳级",
            ThrottleTier.JUMP_SUPERCLUSTER,
            plan.nextTier,
        )
    }

    @Test
    fun `抵达星系是航点：降一档并转向成员行星系`() {
        val system = target("sys-a", WarpTargetKind.PLANETARY_SYSTEM, parentId = "gal-a")
        val plan = WarpDescent.planDescent(
            arrivedKind = WarpTargetKind.GALAXY,
            arrivedId = "gal-a",
            childrenOf = childrenOf("gal-a" to listOf(system)),
            heading = Vec3.FORWARD,
            tier = ThrottleTier.JUMP_GALACTIC,
            overdrive = false,
        )
        assertEquals(WarpDescent.DescentOutcome.WAYPOINT, plan.outcome)
        assertEquals(ThrottleTier.JUMP_SECTOR, plan.nextTier)
        assertEquals(system, plan.nextTarget)
    }

    @Test
    fun `抵达行星系是终点：开退出窗口且不降档`() {
        val plan = WarpDescent.planDescent(
            arrivedKind = WarpTargetKind.PLANETARY_SYSTEM,
            arrivedId = "sys-a",
            childrenOf = childrenOf(),
            heading = Vec3.FORWARD,
            tier = ThrottleTier.JUMP_STELLAR,
            overdrive = false,
        )
        assertEquals(WarpDescent.DescentOutcome.TERMINAL, plan.outcome)
        assertTrue("终点必须开 10 s 退出窗口", plan.opensExitWindow)
        assertNull("终点不降档", plan.nextTier)
        assertNull("终点不用换锁", plan.nextTarget)
    }

    @Test
    fun `终点不受越界档影响：窗口照开`() {
        // 越界档的"冲过去"规则只约束航点（§4.4 表格的标题就是"抵达航点"）
        val plan = WarpDescent.planDescent(
            arrivedKind = WarpTargetKind.PLANETARY_SYSTEM,
            arrivedId = "sys-a",
            childrenOf = childrenOf(),
            heading = Vec3.FORWARD,
            tier = ThrottleTier.JUMP_STELLAR,
            overdrive = true,
        )
        assertEquals(WarpDescent.DescentOutcome.TERMINAL, plan.outcome)
        assertTrue("终点在越界档也要开窗口，否则玩家没有落点", plan.opensExitWindow)
    }

    @Test
    fun `航点没有成员时按终点落在结构上，不清目标`() {
        // 2026-11-16 修正（BUG-0107）：星图只展开抽样出来的群，锁一个抽样外的群时
        // 成员查不到。那不是"错过"——玩家确实飞到了这个结构，按终点处理。
        val plan = WarpDescent.planDescent(
            arrivedKind = WarpTargetKind.GALAXY_CLUSTER,
            arrivedId = "cluster-empty",
            childrenOf = childrenOf(),
            heading = Vec3.FORWARD,
            tier = ThrottleTier.JUMP_CLUSTER,
            overdrive = false,
        )
        assertEquals(WarpDescent.DescentOutcome.TERMINAL, plan.outcome)
        assertNull("没有成员就没有下一级可锁", plan.nextTarget)
        assertNull("终点的档位不变", plan.nextTier)
        assertTrue("落点是结构自身，算到站", plan.opensExitWindow)
        assertTrue("不能清目标：抵达这一条路会自己清", !plan.clearsTarget)
    }

    @Test
    fun `成员层级不对也不算数，但同样按终点处理`() {
        // 团的孩子必须是星系；混进来的行星系不能被当成"下一级"
        val wrongKind = target("sys-x", WarpTargetKind.PLANETARY_SYSTEM, parentId = "cluster-3")
        val plan = WarpDescent.planDescent(
            arrivedKind = WarpTargetKind.GALAXY_CLUSTER,
            arrivedId = "cluster-3",
            childrenOf = childrenOf("cluster-3" to listOf(wrongKind)),
            heading = Vec3.FORWARD,
            tier = ThrottleTier.JUMP_CLUSTER,
            overdrive = false,
        )
        assertEquals(WarpDescent.DescentOutcome.TERMINAL, plan.outcome)
        assertNull(plan.nextTarget)
        assertTrue(!plan.clearsTarget)
    }

    @Test
    fun `越界档冲过航点：不清零也不降档，只清目标`() {
        val member = target("gal-c", WarpTargetKind.GALAXY, parentId = "cluster-4")
        val plan = WarpDescent.planDescent(
            arrivedKind = WarpTargetKind.GALAXY_CLUSTER,
            arrivedId = "cluster-4",
            childrenOf = childrenOf("cluster-4" to listOf(member)),
            heading = Vec3.FORWARD,
            tier = ThrottleTier.JUMP_CLUSTER,
            overdrive = true,
        )
        assertEquals(WarpDescent.DescentOutcome.OVERSHOOT, plan.outcome)
        assertNull("冲过去不降档（保持当前档与速度）", plan.nextTier)
        assertTrue("冲过去必须清目标，否则会一直追一个已经过去的结构", plan.clearsTarget)
        assertTrue("冲过去不该开退出窗口", !plan.opensExitWindow)
    }

    @Test
    fun `子结构查询抛异常时不崩，按终点落结构`() {
        val plan = WarpDescent.planDescent(
            arrivedKind = WarpTargetKind.GALAXY,
            arrivedId = "gal-boom",
            childrenOf = { throw IllegalStateException("星表读失败") },
            heading = Vec3.FORWARD,
            tier = ThrottleTier.JUMP_GALACTIC,
            overdrive = false,
        )
        assertEquals(WarpDescent.DescentOutcome.TERMINAL, plan.outcome)
        assertTrue("查表失败不能顺手把锁定清掉（BUG-0107 的同一形态）", !plan.clearsTarget)
    }

    @Test
    fun `终点判据与下潜结论一致：没有成员的团与星系都是终点`() {
        // 2026-11-16：关闭「开启虚拟天体」后，只有星系 / 团数据的目标就是终点。
        // 判据（`isDockingTerminal`）与到站结论（`planDescent`）必须同源，否则会出现
        // "窗口开了但抵达是航点"（拉杆无事发生）或"窗口没开但抵达是终点"（没有刹车表演）。
        assertTrue(
            "没有成员星系时团是终点",
            WarpDescent.isDockingTerminal(WarpTargetKind.GALAXY_CLUSTER, "cluster-empty", childrenOf()),
        )
        assertTrue(
            "没有成员行星系时星系是终点",
            WarpDescent.isDockingTerminal(WarpTargetKind.GALAXY, "gal-empty", childrenOf()),
        )
        assertTrue(
            "行星系永远是终点",
            WarpDescent.isDockingTerminal(WarpTargetKind.PLANETARY_SYSTEM, "sys", childrenOf()),
        )
        assertTrue(
            "星体不是跃迁终点（不该开窗口）",
            !WarpDescent.isDockingTerminal(WarpTargetKind.PLANET, "earth", childrenOf()),
        )
    }

    @Test
    fun `有下一级成员时上级结构不是终点`() {
        val member = target("gal-a", WarpTargetKind.GALAXY, parentId = "cluster-1")
        assertTrue(
            "团里有星系 ⇒ 航点，不开窗口",
            !WarpDescent.isDockingTerminal(
                WarpTargetKind.GALAXY_CLUSTER,
                "cluster-1",
                childrenOf("cluster-1" to listOf(member)),
            ),
        )
        val system = target("sys-a", WarpTargetKind.PLANETARY_SYSTEM, parentId = "gal-a")
        assertTrue(
            "星系里有行星系 ⇒ 航点，不开窗口",
            !WarpDescent.isDockingTerminal(
                WarpTargetKind.GALAXY,
                "gal-a",
                childrenOf("gal-a" to listOf(system)),
            ),
        )
    }

    @Test
    fun `子结构查询抛异常时按终点算（窗口照开，不白飞一段）`() {
        // 星表读失败等同于"查不到成员"：宁可让玩家能停在结构旁，也不要静默跳过窗口
        assertTrue(
            WarpDescent.isDockingTerminal(
                WarpTargetKind.GALAXY,
                "gal-boom",
                { throw IllegalStateException("星表读失败") },
            ),
        )
    }

    @Test
    fun `星体不是跃迁结构：不降档也不清目标`() {
        val plan = WarpDescent.planDescent(
            arrivedKind = WarpTargetKind.PLANET,
            arrivedId = "earth",
            childrenOf = childrenOf(),
            heading = Vec3.FORWARD,
            tier = ThrottleTier.SUPERCRUISE,
            overdrive = false,
        )
        assertEquals(WarpDescent.DescentOutcome.DEAD_END, plan.outcome)
        assertNull(plan.nextTier)
        assertTrue("星体不是结构，误清目标会让玩家莫名丢锁", !plan.clearsTarget)
    }

    @Test
    fun `取与船头夹角最小的成员而不是几何最近的`() {
        val ahead = target("ahead", WarpTargetKind.GALAXY, direction = Vec3.FORWARD, distanceLightYears = 9.0)
        // 正后方、但距离最近
        val behind = target(
            "behind",
            WarpTargetKind.GALAXY,
            direction = Vec3(0f, 0f, 1f),
            distanceLightYears = 0.5,
        )
        val chosen = WarpDescent.nearestToHeading(listOf(behind, ahead), Vec3.FORWARD)
        assertEquals("需求是'朝前方最近的成员'：正后方那颗再近也不能选", "ahead", chosen?.id)
    }

    @Test
    fun `船头退化时退回距离最近且结果确定`() {
        val near = target("near", WarpTargetKind.GALAXY, direction = Vec3.RIGHT, distanceLightYears = 1.0)
        val far = target("far", WarpTargetKind.GALAXY, direction = Vec3.UP, distanceLightYears = 5.0)
        val chosen = WarpDescent.nearestToHeading(listOf(far, near), Vec3.ZERO)
        assertEquals("near", chosen?.id)
        // 同距离时按 id 字典序，保证两次运行选中的是同一颗
        val tieA = target("b", WarpTargetKind.GALAXY, distanceLightYears = 2.0)
        val tieB = target("a", WarpTargetKind.GALAXY, distanceLightYears = 2.0)
        assertEquals("a", WarpDescent.nearestToHeading(listOf(tieA, tieB), Vec3.ZERO)?.id)
    }

    @Test
    fun `没有候选返回 null`() {
        assertNull(WarpDescent.nearestToHeading(emptyList(), Vec3.FORWARD))
    }

    @Test
    fun `降档重标定落在新档区间内`() {
        val tiers = ThrottleTier.entries
        tiers.forEach { from ->
            tiers.forEach { to ->
                val fromBand = from.speedBandKmPerSecond()
                listOf(fromBand.min, fromBand.max, (fromBand.min + fromBand.max) / 2.0).forEach { speed ->
                    val rescaled = WarpDescent.rescaleForwardSpeed(speed, from, to)
                    val toBand = to.speedBandKmPerSecond()
                    assertTrue(
                        "$from($speed) → $to 重标定后越界：$rescaled 不在 [${toBand.min}, ${toBand.max}]",
                        rescaled >= toBand.min - 1e-6 && rescaled <= toBand.max + 1e-6,
                    )
                    assertTrue("重标定结果必须是有限值：$from → $to = $rescaled", rescaled.isFinite())
                }
            }
        }
    }

    @Test
    fun `重标定单调：更快进去不会更慢出来`() {
        val from = ThrottleTier.JUMP_GALACTIC
        val to = ThrottleTier.JUMP_STELLAR
        val fromBand = from.speedBandKmPerSecond()
        var previous = -1.0
        // 在旧档区间里取 21 个速度点
        for (step in 0..20) {
            val fraction = step / 20.0
            val speed = WarpDescent.speedAtFraction(fraction, fromBand.min, fromBand.max)
            val rescaled = WarpDescent.rescaleForwardSpeed(speed, from, to)
            assertTrue("重标定必须单调不减：$speed -> $rescaled（上一步 $previous）", rescaled >= previous - 1e-9)
            previous = rescaled
        }
    }

    @Test
    fun `重标定保住行程比例`() {
        // 旧档正中间的速度，重标定后应落在新档正中间（对数区间）
        val from = ThrottleTier.JUMP_CLUSTER
        val to = ThrottleTier.JUMP_GALACTIC
        val fromBand = from.speedBandKmPerSecond()
        val middle = WarpDescent.speedAtFraction(0.5, fromBand.min, fromBand.max)
        val rescaled = WarpDescent.rescaleForwardSpeed(middle, from, to)
        val toBand = to.speedBandKmPerSecond()
        val expected = WarpDescent.speedAtFraction(0.5, toBand.min, toBand.max)
        assertEquals("行程比例必须是不变量（§4.2 的对数重标定）", expected / rescaled, 1.0, 1e-6)
    }

    @Test
    fun `降到亚光速不会把有速度的飞船算成零`() {
        // 取行星系跃迁档**区间内**的半程速度（区间外的输入本来就会被夹紧到档边界）
        val fromBand = ThrottleTier.JUMP_STELLAR.speedBandKmPerSecond()
        val halfSpeed = WarpDescent.speedAtFraction(0.5, fromBand.min, fromBand.max)
        val rescaled = WarpDescent.rescaleForwardSpeed(
            speedKmPerSecond = halfSpeed,
            from = ThrottleTier.JUMP_STELLAR,
            to = ThrottleTier.SUBLIGHT,
        )
        assertTrue("亚光速下限是 0，但对数公式会给 0 —— 必须改用平方曲线：$rescaled", rescaled > 1.0)
        val band = ThrottleTier.SUBLIGHT.speedBandKmPerSecond()
        assertTrue("结果不能超过亚光速上限", rescaled <= band.max)
    }

    @Test
    fun `负速度与非法值按零处理`() {
        val band = ThrottleTier.JUMP_STELLAR.speedBandKmPerSecond()
        val negative = WarpDescent.rescaleForwardSpeed(-5.0, ThrottleTier.JUMP_STELLAR, ThrottleTier.JUMP_STELLAR)
        assertEquals("负速度按 0 处理", band.min, negative, 1e-6)
        val notANumber = WarpDescent.rescaleForwardSpeed(Double.NaN, ThrottleTier.JUMP_STELLAR, ThrottleTier.JUMP_STELLAR)
        assertEquals("NaN 按 0 处理", band.min, notANumber, 1e-6)
        val infinite = WarpDescent.rescaleForwardSpeed(
            Double.POSITIVE_INFINITY,
            ThrottleTier.JUMP_STELLAR,
            ThrottleTier.JUMP_STELLAR,
        )
        assertEquals("Inf 必须夹到本档上限", band.max, infinite, 1e-6)
    }

    @Test
    fun `下级结构映射与降档阶梯一致`() {
        assertEquals(WarpTargetKind.GALAXY, WarpDescent.childKindOf(WarpTargetKind.GALAXY_CLUSTER))
        assertEquals(WarpTargetKind.PLANETARY_SYSTEM, WarpDescent.childKindOf(WarpTargetKind.GALAXY))
        assertNull(WarpDescent.childKindOf(WarpTargetKind.PLANETARY_SYSTEM))
        // 结构这一轴只降一档（2026-11-15）：降到哪一档由"当前位置"决定，不由结构名决定
        assertEquals(
            ThrottleTier.JUMP_GROUP,
            WarpDescent.tierBelow(WarpTargetKind.GALAXY_CLUSTER, ThrottleTier.JUMP_CLUSTER),
        )
        assertEquals(
            ThrottleTier.JUMP_SUPERCLUSTER,
            WarpDescent.tierBelow(WarpTargetKind.GALAXY_CLUSTER, ThrottleTier.JUMP_OBSERVABLE),
        )
        assertEquals(
            ThrottleTier.JUMP_SECTOR,
            WarpDescent.tierBelow(WarpTargetKind.GALAXY, ThrottleTier.JUMP_GALACTIC),
        )
        assertNull(WarpDescent.tierBelow(WarpTargetKind.PLANETARY_SYSTEM, ThrottleTier.JUMP_STELLAR))
        // 已在底档：降不动就停在本档（不是"错过"—— 停机清目标会让玩家莫名丢锁）
        assertEquals(
            ThrottleTier.JUMP_STELLAR,
            WarpDescent.tierBelow(WarpTargetKind.GALAXY, ThrottleTier.JUMP_STELLAR),
        )
    }

    @Test
    fun `距离降档叠加在结构降档之上且只许更低`() {
        // 45 Gly 抵达星系（结构档 = 超星系团），下一段只有 100 kly ⇒ 距离档 = 星系际，
        // 取更低的那一个：否则 100 kly 会以 7.28 Mly/s 冲过去（0.01 s 到站）。
        assertEquals(
            ThrottleTier.JUMP_INTERGALACTIC,
            WarpDescent.tierForLeg(
                mandatoryTier = ThrottleTier.JUMP_SUPERCLUSTER,
                legLightYears = 100_000.0,
            ),
        )
        // 距离档比结构档高时**不升**：抵达那一刻必须看到降档节拍
        assertEquals(
            ThrottleTier.JUMP_STELLAR,
            WarpDescent.tierForLeg(
                mandatoryTier = ThrottleTier.JUMP_STELLAR,
                legLightYears = 45_434_000_000.0,
            ),
        )
    }

    // ---- 预定落点链 / 航段行程（2026-11-15，BUG-0098）----

    @Test
    fun `预定落点链上的成员优先于按船头临时挑`() {
        // 船头正对着「近」那颗，但落点链上定的是「远」那颗
        val near = target("near", WarpTargetKind.GALAXY, direction = Vec3.FORWARD)
        val far = target("far", WarpTargetKind.GALAXY, direction = Vec3.FORWARD)
        val plan =
            WarpDescent.planDescent(
                arrivedKind = WarpTargetKind.GALAXY_CLUSTER,
                arrivedId = "cluster",
                childrenOf = childrenOf("cluster" to listOf(near, far)),
                heading = Vec3.FORWARD,
                tier = ThrottleTier.JUMP_CLUSTER,
                overdrive = false,
                plannedChild = far,
            )
        assertEquals("落点链定好的那一颗必须被选中", "far", plan.nextTarget?.id)
        assertEquals(WarpDescent.DescentOutcome.WAYPOINT, plan.outcome)
    }

    @Test
    fun `预定落点层级不对时退回按船头挑`() {
        val member = target("member", WarpTargetKind.GALAXY, direction = Vec3.FORWARD)
        val wrongKind = target("wrong", WarpTargetKind.PLANETARY_SYSTEM, direction = Vec3.FORWARD)
        val plan =
            WarpDescent.planDescent(
                arrivedKind = WarpTargetKind.GALAXY_CLUSTER,
                arrivedId = "cluster",
                childrenOf = childrenOf("cluster" to listOf(member)),
                heading = Vec3.FORWARD,
                tier = ThrottleTier.JUMP_CLUSTER,
                overdrive = false,
                plannedChild = wrongKind,
            )
        assertEquals("层级不对的预定子结构必须被忽略", "member", plan.nextTarget?.id)
    }

    @Test
    fun `航段行程取子结构与上级的径向差`() {
        val parent = target("galaxy", WarpTargetKind.GALAXY, distanceLightYears = 65.0e6)
        val child = target("system", WarpTargetKind.PLANETARY_SYSTEM, distanceLightYears = 65.0e6 + 10.0)
        val leg = WarpDescent.legDistanceLightYears(child, parent, ThrottleTier.JUMP_STELLAR)
        assertEquals("航段必须是距离差，不是子结构的日心距离", 10.0, leg, 1e-6)
    }

    @Test
    fun `航段行程有下限，不会当帧到站`() {
        val parent = target("galaxy", WarpTargetKind.GALAXY, distanceLightYears = 1000.0)
        val child = target("system", WarpTargetKind.PLANETARY_SYSTEM, distanceLightYears = 1000.0)
        val leg = WarpDescent.legDistanceLightYears(child, parent, ThrottleTier.JUMP_STELLAR)
        val floor =
            ThrottleTier.JUMP_STELLAR.speedBandKmPerSecond().max /
                ThrottleTier.KILOMETERS_PER_LIGHT_YEAR * WarpDescent.MINIMUM_LEG_SECONDS
        assertEquals("零距离航段必须抬到下限", floor, leg, 1e-9)
        assertTrue("下限必须大于 0", leg > 0.0)
    }
}
