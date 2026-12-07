package com.spacetraveler.starmap

import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.WarpTargetKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 锁定目标 → 星图航点层（纯逻辑）。
 *
 * 锁的不是"画得漂不漂亮"，而是需求里的四条硬判据：
 * ① 落点链是 团 → 星系 → 行星系；
 * ② 团档时下层航点折到祖先那一点上（看起来只画一个）；
 * ③ 放大到星系档后原地裂开，变成两个；
 * ④ 出界的航点不画点，但连线在模型边界处截断（不整条消失）。
 */
class StarMapWaypointsTest {

    /** 一个人造星系群，放在 +X 方向 0.5 Mpc：距离足够远，`WarpTarget` 才肯生成目标。 */
    private val pgc = 7
    private val groupPosition = ChartVector(0.5, 0.0, 0.0)
    private val catalog = ChartCatalog(
        groups = listOf(GalaxyGroupRecord(pgc, memberCount = 100, positionMpc = groupPosition)),
        linkFrom = IntArray(0),
        linkTo = IntArray(0),
    )

    private fun targetOf(kind: StarMapStructureRef.Kind): com.spacetraveler.universe.WarpTarget? {
        val group = catalog.groupOf(pgc) ?: return null
        return when (kind) {
            StarMapStructureRef.Kind.GALAXY_CLUSTER -> StarMapTargets.clusterTargetOf(group)
            StarMapStructureRef.Kind.GALAXY -> StarMapTargets.galaxyTargetOf(group)
            StarMapStructureRef.Kind.PLANETARY_SYSTEM -> {
                val star = ChartStarField.headStars(pgc, 1).firstOrNull() ?: return null
                StarMapTargets.systemTargetOf(group, star)
            }
        }
    }

    private fun viewOn(focusMpc: ChartVector, viewRadiusMpc: Double) = StarMapView(
        focusMpc = focusMpc,
        viewRadiusMpc = viewRadiusMpc,
        yawRadians = 0.0,
        pitchRadians = 0.0,
    )

    // ------------------------------------------------------------------ 链

    /** 锁到团：链只有一站（不存在"往下猜一个星系"）。 */
    @Test
    fun `锁到星系团只有一站`() {
        val chain = StarMapWaypoints.chainOf(targetOf(StarMapStructureRef.Kind.GALAXY_CLUSTER), catalog)
        assertEquals(1, chain.size)
        assertEquals(StarMapWaypointTier.GALAXY_CLUSTER, chain[0].tier)
        assertEquals(StarMapTargets.clusterIdOf(pgc), chain[0].id)
    }

    /** 锁到星系：团 → 星系两站，且两站在数据上同位置（星表只有群位置）。 */
    @Test
    fun `锁到星系有两站`() {
        val chain = StarMapWaypoints.chainOf(targetOf(StarMapStructureRef.Kind.GALAXY), catalog)
        assertEquals(2, chain.size)
        assertEquals(StarMapWaypointTier.GALAXY_CLUSTER, chain[0].tier)
        assertEquals(StarMapWaypointTier.GALAXY, chain[1].tier)
        assertEquals(chain[0].worldMpc, chain[1].worldMpc)
    }

    /** 锁到行星系：三站，最后一站在群位置 + 光点偏移上。 */
    @Test
    fun `锁到行星系有三站`() {
        val chain = StarMapWaypoints.chainOf(targetOf(StarMapStructureRef.Kind.PLANETARY_SYSTEM), catalog)
        assertEquals(3, chain.size)
        assertEquals(StarMapWaypointTier.PLANETARY_SYSTEM, chain[2].tier)
        assertTrue(chain[2].worldMpc != chain[1].worldMpc)
    }

    /** 没有锁定 / 目标不在星表里：空链（星图不画航点层，而不是画在原点）。 */
    @Test
    fun `没有锁定或查不到群时链为空`() {
        assertTrue(StarMapWaypoints.chainOf(null, catalog).isEmpty())
        val orphan = com.spacetraveler.universe.WarpTarget(
            id = "chart:group/999999/g0/s0",
            name = "查不到",
            kind = com.spacetraveler.universe.WarpTargetKind.PLANETARY_SYSTEM,
            direction = com.spacetraveler.math.Vec3(1f, 0f, 0f),
            distanceLightYears = 1.0e6,
        )
        assertTrue(StarMapWaypoints.chainOf(orphan, catalog).isEmpty())
    }

    // -------------------------------------------------------------- 下一站

    /** 下一站是链上**第一个还没到的**，不是"下标 + 1"（层级可能被调试传送改过）。 */
    @Test
    fun `下一站是第一个未到达的`() {
        val chain = StarMapWaypoints.chainOf(targetOf(StarMapStructureRef.Kind.PLANETARY_SYSTEM), catalog)
        assertEquals(0, StarMapWaypoints.nextIndex(chain, emptySet()))
        assertEquals(1, StarMapWaypoints.nextIndex(chain, setOf(StarMapTargets.clusterIdOf(pgc))))
        assertEquals(
            2,
            StarMapWaypoints.nextIndex(
                chain,
                setOf(StarMapTargets.clusterIdOf(pgc), StarMapTargets.galaxyIdOf(pgc)),
            ),
        )
        // 全到了：停在最后一站（瞄准圈不指空）
        assertEquals(
            2,
            StarMapWaypoints.nextIndex(
                chain,
                setOf(
                    StarMapTargets.clusterIdOf(pgc),
                    StarMapTargets.galaxyIdOf(pgc),
                    StarMapTargets.systemIdOf(pgc, 0),
                ),
            ),
        )
        assertEquals(-1, StarMapWaypoints.nextIndex(emptyList(), emptySet()))
    }

    // -------------------------------------------------------------- 展开度

    /** 团档（视半径 ≥ 星系分界）展开度 0；放大到取景量级时展开度 1；中间连续。 */
    @Test
    fun `展开度随视半径连续增大`() {
        assertEquals(0.0, StarMapWaypoints.spreadAt(StarMapScale.GALAXY_VIEW_MPC), 0.0)
        assertEquals(0.0, StarMapWaypoints.spreadAt(5.0), 0.0)
        assertEquals(1.0, StarMapWaypoints.spreadAt(StarMapScale.GALAXY_VIEW_MPC * 0.30), 0.0)
        assertEquals(1.0, StarMapWaypoints.spreadAt(0.01), 0.0)
        val middle = StarMapWaypoints.spreadAt(StarMapScale.GALAXY_VIEW_MPC * 0.55)
        assertTrue(middle > 0.0 && middle < 1.0)
        // 单调：越放大（视半径越小）展开越多
        var previous = -1.0
        for (radius in listOf(0.40, 0.30, 0.25, 0.20, 0.15, 0.12)) {
            val spread = StarMapWaypoints.spreadAt(radius)
            assertTrue(spread >= previous)
            previous = spread
        }
    }

    // ---------------------------------------------------------------- 布局

    /**
     * 团档：链上三站看起来重合 ⇒ 只画**一个**点，被折进来的两站记在 `memberIds` 里。
     *
     * 这一条就是需求原文"如果没放大到星系级别，则这些星系航点被折叠重合为同一个航点"。
     */
    @Test
    fun `团档时三站折叠成一个点`() {
        val chain = StarMapWaypoints.chainOf(targetOf(StarMapStructureRef.Kind.PLANETARY_SYSTEM), catalog)
        val view = viewOn(groupPosition, 3.0)
        val layout = StarMapWaypoints.layout(chain, view, nextIndex = 0)
        assertEquals(1, layout.dots.size)
        assertEquals(3, layout.dots[0].mergedCount)
        assertEquals(2, layout.mergedAwayCount)
        assertEquals(0.0, layout.spread, 0.0)
        // 瞄准圈已经指着这一站 ⇒ 换成锁定绿圈（不再画实心点）
        assertTrue(layout.dots[0].aimed)
        assertTrue(layout.segments.isEmpty())
    }

    /**
     * 放大到行星系自己的取景半径：原来重合的那一点**原地裂开**（团 + 星系仍重合，行星系分开）。
     *
     * 阈值来自**当前链上那个结构自己的取景半径**（规格 §6.2 / G4），不再用全局常量；
     * 所以"什么时候裂开"随目标不同而不同，测试也从 `foldRadiiOf` 取半径。
     */
    @Test
    fun `放大到行星系取景半径时航点分开`() {
        val chain = StarMapWaypoints.chainOf(targetOf(StarMapStructureRef.Kind.PLANETARY_SYSTEM), catalog)
        val fold = StarMapWaypoints.foldRadiiOf(catalog, chain)
        val view = viewOn(groupPosition, fold.systemMpc)
        val layout = StarMapWaypoints.layout(chain, view, nextIndex = 2, fold = fold)
        assertEquals(2, layout.dots.size)
        assertEquals(2, layout.dots[0].mergedCount)
        assertEquals(1, layout.dots[1].mergedCount)
        assertEquals(1, layout.segments.size)
        assertEquals(1.0, layout.spread, 0.0)
        // 瞄准圈指向的是行星系那一站：它被替换成绿圈，点上不再画实心点
        assertTrue(layout.dots[1].aimed)
        assertTrue(!layout.dots[0].aimed)
        // 两点的沙盘坐标必须真的分开了
        assertTrue((layout.dots[0].positionM - layout.dots[1].positionM).length() > 0.0)
    }

    /** 下一站落在折叠组里也算"瞄准这一点"（需求：无论是否重合都换成锁定绿圈）。 */
    @Test
    fun `瞄准折叠组时整组算作已锁定`() {
        val chain = StarMapWaypoints.chainOf(targetOf(StarMapStructureRef.Kind.PLANETARY_SYSTEM), catalog)
        val layout = StarMapWaypoints.layout(chain, viewOn(groupPosition, 3.0), nextIndex = 2)
        assertEquals(1, layout.dots.size)
        assertTrue(layout.dots[0].aimed)
        assertEquals(StarMapTargets.systemIdOf(pgc, 0), layout.nextWaypointId)
    }

    /** 空链 → 空布局（不画任何点与线）。 */
    @Test
    fun `空链给出空布局`() {
        val layout = StarMapWaypoints.layout(emptyList(), StarMapView.HOME, -1)
        assertTrue(layout.dots.isEmpty())
        assertTrue(layout.segments.isEmpty())
        assertNull(layout.nextWaypointId)
    }

    // ---------------------------------------------------------------- 裁剪

    /** 两端都在球内：原样返回。 */
    @Test
    fun `线段在球内时原样返回`() {
        val clipped = StarMapWaypoints.clipSegmentToSphere(
            ChartVector(0.0, 0.0, 0.0),
            ChartVector(0.5, 0.0, 0.0),
            1.0,
        )
        assertNotNull(clipped)
        assertEquals(0.0, clipped!!.first.x, 0.0)
        assertEquals(0.5, clipped.second.x, 0.0)
    }

    /** 一端出界：在球面上截断，另一个端点不动（需求：连线延伸到显示边缘处截断）。 */
    @Test
    fun `一端出界时在球面截断`() {
        val clipped = StarMapWaypoints.clipSegmentToSphere(
            ChartVector(0.0, 0.0, 0.0),
            ChartVector(3.0, 0.0, 0.0),
            1.0,
        )
        assertNotNull(clipped)
        assertEquals(1.0, clipped!!.second.x, 1e-9)
    }

    /** 两端都在球外但穿过球：取穿过的那一段。 */
    @Test
    fun `两端在球外但穿过球时取中间段`() {
        val clipped = StarMapWaypoints.clipSegmentToSphere(
            ChartVector(-2.0, 0.0, 0.0),
            ChartVector(2.0, 0.0, 0.0),
            1.0,
        )
        assertNotNull(clipped)
        assertEquals(-1.0, clipped!!.first.x, 1e-9)
        assertEquals(1.0, clipped.second.x, 1e-9)
    }

    /** 整段都在球外：不连线（画不出来，也不能画到球心）。 */
    @Test
    fun `整段在球外时不连线`() {
        assertNull(
            StarMapWaypoints.clipSegmentToSphere(
                ChartVector(2.0, 0.0, 0.0),
                ChartVector(3.0, 0.0, 0.0),
                1.0,
            ),
        )
    }

    /**
     * 出界的航点不画点（`insideModel = false`），但**连线仍然存在**并被截到边界。
     *
     * 这是需求里最容易做错的一条：顺手把越界的航点连同它的线一起删掉，画面就断了。
     */
    @Test
    fun `出界航点不画点但连线截到边界`() {
        // 把瞄准点放在群上，行星系航点相对模型边界推出去：用极小的视半径把距离拉爆
        val chain = StarMapWaypoints.chainOf(targetOf(StarMapStructureRef.Kind.PLANETARY_SYSTEM), catalog)
        val view = viewOn(groupPosition, StarMapScale.MIN_VIEW_MPC * 1.0)
        val layout = StarMapWaypoints.layout(chain, view, nextIndex = 1)
        // 行星系那一点被放大倍数推到模型边界外
        val system = layout.dots.firstOrNull { it.tier == StarMapWaypointTier.PLANETARY_SYSTEM }
        assertNotNull(system)
        assertTrue(!system!!.insideModel)
        // 连线还在，而且端点被裁到边界球面上
        assertTrue(layout.segments.isNotEmpty())
        val segment = layout.segments.first()
        assertTrue(segment.toM.length() <= StarMapSandbox.MODEL_RADIUS_M + 1e-6)
    }

    /**
     * 途中被 WARP 清空锁定（「团内虚空」无目标跃迁）：沿用上一条链。
     *
     * 没有这条，最长的那几段航线会在中途整条消失（模拟器实测 `航点=0点/0段 下一航点=无`）。
     */
    @Test
    fun `途中无锁定沿用上一条航点链`() {
        val previous = StarMapWaypoints.chainOf(targetOf(StarMapStructureRef.Kind.PLANETARY_SYSTEM), catalog)
        val retained = StarMapWaypoints.retainedChain(
            previous = previous,
            fresh = emptyList(),
            lockedNow = false,
            inTransit = true,
        )
        assertEquals(previous, retained)
    }

    /** 停靠态解锁（玩家主动取消 / 到站）：立刻交回空链，不留残影。 */
    @Test
    fun `停靠态解锁不保留航点链`() {
        val previous = StarMapWaypoints.chainOf(targetOf(StarMapStructureRef.Kind.PLANETARY_SYSTEM), catalog)
        val retained = StarMapWaypoints.retainedChain(
            previous = previous,
            fresh = emptyList(),
            lockedNow = false,
            inTransit = false,
        )
        assertTrue(retained.isEmpty())
    }

    /** 重新锁定（新链非空）：用新链，不沿用旧的。 */
    @Test
    fun `重新锁定用新链`() {
        val previous = StarMapWaypoints.chainOf(targetOf(StarMapStructureRef.Kind.GALAXY_CLUSTER), catalog)
        val fresh = StarMapWaypoints.chainOf(targetOf(StarMapStructureRef.Kind.PLANETARY_SYSTEM), catalog)
        val chosen = StarMapWaypoints.retainedChain(
            previous = previous,
            fresh = fresh,
            lockedNow = true,
            inTransit = true,
        )
        assertEquals(fresh, chosen)
        assertTrue(chosen.size > previous.size)
    }

    // ---------------------------------------------------------------- 起点段

    /** 起点段：从飞船标志连到被瞄准的那一站，配色档原样带出（不复制 alpha、不改色相）。 */
    @Test
    fun `起点段从飞船标志连到被瞄准航点`() {
        val chain = StarMapWaypoints.chainOf(targetOf(StarMapStructureRef.Kind.PLANETARY_SYSTEM), catalog)
        val view = viewOn(groupPosition, 3.0)
        val origin = ChartVector(0.01, 0.0, 0.0)
        val layout = StarMapWaypoints.layout(
            chain = chain,
            view = view,
            nextIndex = 2,
            shipOriginM = origin,
            shipTone = StarMapShipLinkTone.TRANSIT,
        )
        val link = layout.shipLink
        assertNotNull(link)
        assertEquals(StarMapShipLinkTone.TRANSIT, link!!.tone)
        assertEquals(origin, link.fromM)
        assertEquals(layout.dots[0].positionM, link.toM)
        assertTrue(!link.clipped)
    }

    /** 停靠时起点段是绿：配色档跟随传进来的 tone，与"后续段恒绿"不冲突。 */
    @Test
    fun `停靠时起点段用绿色档`() {
        val chain = StarMapWaypoints.chainOf(targetOf(StarMapStructureRef.Kind.PLANETARY_SYSTEM), catalog)
        val layout = StarMapWaypoints.layout(
            chain = chain,
            view = viewOn(groupPosition, 3.0),
            nextIndex = 0,
            shipOriginM = ChartVector(0.0, 0.01, 0.0),
            shipTone = StarMapShipLinkTone.DOCKED,
        )
        assertEquals(StarMapShipLinkTone.DOCKED, layout.shipLink?.tone)
    }

    /** 没有下一站 / 没有飞船位置 / 空链：不画起点段（不是画一条线到边界）。 */
    @Test
    fun `缺起点或缺终点时不画起点段`() {
        val chain = StarMapWaypoints.chainOf(targetOf(StarMapStructureRef.Kind.PLANETARY_SYSTEM), catalog)
        val view = viewOn(groupPosition, 3.0)
        val origin = ChartVector(0.01, 0.0, 0.0)
        assertNull(StarMapWaypoints.layout(chain, view, nextIndex = 2, shipOriginM = null).shipLink)
        assertNull(StarMapWaypoints.layout(chain, view, nextIndex = -1, shipOriginM = origin).shipLink)
        assertNull(StarMapWaypoints.layout(emptyList(), view, nextIndex = 0, shipOriginM = origin).shipLink)
    }

    /** 终点出界：起点段仍然存在，并在模型边界处截断（与航点之间的段同一规则）。 */
    @Test
    fun `起点段在模型边界截断`() {
        val chain = StarMapWaypoints.chainOf(targetOf(StarMapStructureRef.Kind.PLANETARY_SYSTEM), catalog)
        val view = viewOn(groupPosition, StarMapScale.MIN_VIEW_MPC)
        val layout = StarMapWaypoints.layout(
            chain = chain,
            view = view,
            nextIndex = 2,
            shipOriginM = ChartVector.ZERO,
        )
        val link = layout.shipLink
        assertNotNull(link)
        assertTrue(link!!.clipped)
        assertTrue(link.toM.length() <= StarMapSandbox.MODEL_RADIUS_M + 1e-6)
    }

    // ------------------------------------------------------------ 折叠阈值

    /**
     * 三对阈值来自链上结构自己的取景半径，且严格递减；
     * 端点语义与规格 §6.2 一致（`0` = 折到祖先，`1` = 完全展开）。
     */
    @Test
    fun `折叠阈值按链上结构取景半径`() {
        val chain = StarMapWaypoints.chainOf(targetOf(StarMapStructureRef.Kind.PLANETARY_SYSTEM), catalog)
        val fold = StarMapWaypoints.foldRadiiOf(catalog, chain)
        assertTrue("团 > 星系", fold.clusterMpc > fold.galaxyMpc)
        assertTrue("星系 > 行星系", fold.galaxyMpc > fold.systemMpc)
        assertEquals(
            0.0,
            StarMapWaypoints.spreadAt(fold, StarMapWaypointTier.GALAXY, fold.clusterMpc),
            0.0,
        )
        assertEquals(
            1.0,
            StarMapWaypoints.spreadAt(fold, StarMapWaypointTier.GALAXY, fold.galaxyMpc),
            0.0,
        )
        assertEquals(
            0.0,
            StarMapWaypoints.spreadAt(fold, StarMapWaypointTier.PLANETARY_SYSTEM, fold.galaxyMpc),
            0.0,
        )
        assertEquals(
            1.0,
            StarMapWaypoints.spreadAt(fold, StarMapWaypointTier.PLANETARY_SYSTEM, fold.systemMpc),
            0.0,
        )
        // 团自己就是最外层：永不折叠
        assertEquals(
            1.0,
            StarMapWaypoints.spreadAt(fold, StarMapWaypointTier.GALAXY_CLUSTER, 1e9),
            0.0,
        )
    }

    /**
     * 起点段的两支颜色是**常量口径**：途中红 = 飞船标志的 RGB，停靠绿 = 航点绿。
     *
     * alpha 不在这里断言：它是网格层的约束（加法混合 ⇒ 必须 1），见 `StarMapRig`。
     */
    @Test
    fun `起点段颜色与标志和航点绿同源`() {
        assertEquals(1.00, StarMapShipLinkTone.TRANSIT.red, 0.0)
        assertEquals(0.22, StarMapShipLinkTone.TRANSIT.green, 0.0)
        assertEquals(0.18, StarMapShipLinkTone.TRANSIT.blue, 0.0)
        assertEquals(0.35, StarMapShipLinkTone.DOCKED.red, 0.0)
        assertEquals(1.00, StarMapShipLinkTone.DOCKED.green, 0.0)
        assertEquals(0.45, StarMapShipLinkTone.DOCKED.blue, 0.0)
    }
}
