package com.spacetraveler.starmap.immersive

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 沉浸星图状态机（需求第 2–4、6、7、11 条）的回归锁。
 *
 * 覆盖四条主线：
 * 1. 壳 → 选中 → 展开 → 点光点 → 再展开 → 逐层坍缩（姿态栈）；
 * 2. 拖动 / 平移 / 立方体碰撞夹取；
 * 3. 双手缩放、10 cm 挤压坍缩、不足 10 cm 回弹、拉过头回弹；
 * 4. 导航门、过渡门、按钮可用性、参数热更新。
 */
class ImmersiveChartSessionTest {

    private val defaultParams = ImmersiveChartParams.DEFAULT

    private fun session(params: ImmersiveChartParams = defaultParams): ImmersiveChartSession =
        ImmersiveChartSession(params)

    private fun structure(
        tier: ImmersiveTier,
        id: String = tier.name.lowercase(),
        centerM: Vec3 = Vec3.ZERO,
        radiusM: Double = 0.01,
        expandable: Boolean = true,
        spectrumKelvin: Float? = null,
    ): ImmersiveStructure = ImmersiveStructure(
        id = id,
        tier = tier,
        name = tier.displayName,
        centerM = centerM,
        radiusM = radiusM,
        spectrumKelvin = spectrumKelvin,
        expandable = expandable,
        coordinatesLabel = "测试坐标",
    )

    /** 把过渡走完（每次 0.2 s，最多 1000 步防止死循环）。 */
    private fun ImmersiveChartSession.finishTransition() {
        var guard = 0
        while (state.transition != null && guard++ < 1000) {
            advance(0.2)
            // 真实宿主在目标世界生成完成后放行内层放大；测试里立即放行
            if (state.transition != null) worldReady()
        }
    }

    /** 反复回弹直到 `reboundRadiusM` 清空。 */
    private fun ImmersiveChartSession.finishRebound() {
        var guard = 0
        while (state.pose.reboundRadiusM != null && guard++ < 1000) {
            advance(0.1)
        }
    }

    @Test
    fun `初始状态是立方体中心的微波背景壳`() {
        val s = session()
        assertEquals(ImmersivePhase.SHELL, s.state.phase)
        assertNull(s.state.selection)
        assertNull(s.state.container)
        assertEquals(0.20, s.state.primaryRadiusM, 1e-9)
        assertEquals(ImmersiveTier.COSMIC_MICROWAVE_BACKGROUND, s.state.contentTier)
        assertEquals(ImmersiveTier.COSMIC_MICROWAVE_BACKGROUND, s.state.itemTier)
        assertEquals(Vec3.ZERO, s.state.panM)
        assertTrue(s.interactionEnabled)
        assertFalse(s.state.navigating)
    }

    @Test
    fun `点击微波背景壳进入选中态 黄色边界圈对应的半径是边界减一厘米`() {
        val s = session()
        assertTrue(s.select(s.microwaveBackground))
        assertEquals(ImmersivePhase.SELECTED, s.state.phase)
        assertNotNull(s.state.selection)
        assertEquals(0.20, s.state.selectionRadiusM, 1e-9)
        assertEquals(Vec3.ZERO, s.state.selectionCenterAbsoluteM)
        assertTrue(s.cancelSelection())
        assertEquals(ImmersivePhase.SHELL, s.state.phase)
        assertNull(s.state.selection)
    }

    @Test
    fun `壳态只能选中微波背景 不能直接点下一层光点`() {
        val s = session()
        assertFalse(s.select(structure(ImmersiveTier.GALAXY_CLUSTER)))
        assertFalse(s.select(structure(ImmersiveTier.CELESTIAL_BODY)))
    }

    @Test
    fun `拖动被选中结构到立方体边缘会卡住`() {
        val s = session()
        s.select(s.microwaveBackground)
        assertTrue(s.dragSelectedStructureBy(Vec3(0.5f, 0f, 0f)))
        assertEquals(0.5f, s.state.selectionCenterAbsoluteM.x, 1e-6f)
        assertTrue(s.dragSelectedStructureBy(Vec3(10f, 0f, 0f)))
        assertEquals(0.55f, s.state.selectionCenterAbsoluteM.x, 1e-6f)
        // 反方向也卡在 −0.55
        s.dragSelectedStructureBy(Vec3(-100f, 0f, 0f))
        assertEquals(-0.55f, s.state.selectionCenterAbsoluteM.x, 1e-6f)
    }

    @Test
    fun `拖动空白会取消选中并平移整张星图`() {
        val s = session()
        s.select(s.microwaveBackground)
        assertTrue(s.dragChartBy(Vec3(0.3f, 0.1f, 0f)))
        assertEquals(ImmersivePhase.SHELL, s.state.phase)
        assertNull(s.state.selection)
        assertEquals(0.3f, s.state.panM.x, 1e-6f)
        assertEquals(0.1f, s.state.panM.y, 1e-6f)
    }

    @Test
    fun `展开会把结构放大到立方体半边长并居中`() {
        val s = session()
        val cmb = s.microwaveBackground
        s.select(cmb)
        s.dragSelectedStructureBy(Vec3(0.4f, -0.3f, 0f))

        assertTrue(s.expand())
        assertEquals(ImmersiveTransitionKind.EXPAND, s.state.transition?.kind)

        s.advance(0.25)
        val mid = s.state.effectivePose
        // 外围先放大：容器半径在长，选中结构静默等加载（需求「缓冲加载」）
        assertTrue(mid.containerRadiusM > 0.2)
        assertTrue(mid.containerRadiusM < defaultParams.minExpandedRadiusM)
        // 光圈内目标在外围放大阶段保持原位（不被拉到立方体中心）
        assertEquals(0.4f, mid.selectionCenterM.x, 1e-5f)

        s.finishTransition()
        assertEquals(ImmersivePhase.EXPANDED, s.state.phase)
        assertEquals(defaultParams.minExpandedRadiusM, s.state.containerRadiusM, 1e-9)
        assertEquals(Vec3.ZERO, s.state.containerCenterAbsoluteM)
        assertEquals(ImmersiveTier.OBSERVABLE_UNIVERSE, s.state.contentTier)
        assertEquals(ImmersiveTier.GALAXY_CLUSTER, s.state.itemTier)
    }

    @Test
    fun `展开后的立方体里点选的是下一级光点`() {
        val s = session()
        s.select(s.microwaveBackground)
        s.expand()
        s.finishTransition()

        assertTrue(s.state.canSelect(structure(ImmersiveTier.GALAXY_CLUSTER)))
        assertFalse(s.state.canSelect(structure(ImmersiveTier.GALAXY)))
        assertFalse(s.state.canSelect(s.microwaveBackground))
    }

    @Test
    fun `从星系团展开后点选行星系 再坍缩回星系团`() {
        val s = session()
        s.select(s.microwaveBackground)
        s.expand()
        s.finishTransition()

        val cluster = structure(ImmersiveTier.GALAXY_CLUSTER, id = "cluster-a", centerM = Vec3(0.3f, 0.2f, 0f))
        assertTrue(s.select(cluster))
        assertTrue(s.expand())
        s.finishTransition()
        assertEquals(ImmersiveTier.GALAXY_CLUSTER, s.state.contentTier)
        assertEquals(ImmersiveTier.GALAXY, s.state.itemTier)

        assertTrue(s.collapse())
        assertEquals(ImmersiveTransitionKind.COLLAPSE, s.state.transition?.kind)
        s.finishTransition()
        assertEquals(ImmersivePhase.SELECTED, s.state.phase)
        assertEquals(cluster.id, s.state.selection?.id)
        assertEquals(0.20, s.state.selectionRadiusM, 1e-9)
        // 父层（可观测宇宙）的缩放被姿态栈恢复，而不是重置
        assertEquals(ImmersiveTier.OBSERVABLE_UNIVERSE, s.state.container?.tier)
        assertEquals(defaultParams.minExpandedRadiusM, s.state.containerRadiusM, 1e-9)
    }

    @Test
    fun `选中另一个光点会替换原来的选中`() {
        val s = session()
        s.select(s.microwaveBackground)
        s.expand()
        s.finishTransition()

        val first = structure(ImmersiveTier.GALAXY_CLUSTER, id = "first", centerM = Vec3(-0.3f, 0f, 0f))
        val second = structure(ImmersiveTier.GALAXY_CLUSTER, id = "second", centerM = Vec3(0.4f, 0f, 0f))
        s.select(first)
        assertTrue(s.select(second))
        assertEquals("second", s.state.selection?.id)
        assertEquals(0.4f, s.state.selectionCenterAbsoluteM.x, 1e-6f)
    }

    @Test
    fun `不可展开的结构 展开按钮与拉伸都不生效`() {
        val s = session()
        s.select(s.microwaveBackground)
        s.expand()
        s.finishTransition()

        val noData = structure(
            tier = ImmersiveTier.GALAXY_CLUSTER,
            id = "no-data",
            expandable = false,
        )
        s.select(noData)
        assertFalse(s.expand())
        assertFalse(s.menuButtons(hasWaypointDraft = false).first { it.action == ImmersiveAction.EXPAND }.enabled)

        // 拉过边界：不允许展开，只留一点橡皮筋
        assertTrue(s.scaleBy(2.0))
        assertNull(s.state.transition)
        assertEquals(ImmersivePhase.SELECTED, s.state.phase)
        assertTrue(s.state.selectionRadiusM > s.params.boundaryRadiusM)

        // 松手回弹到"边界 − 1 cm"
        assertTrue(s.endGrip())
        assertNotNull(s.state.pose.reboundRadiusM)
        s.finishRebound()
        assertEquals(0.20, s.state.selectionRadiusM, 1e-9)
    }

    @Test
    fun `可展开的结构拉过边界也不自动展开`() {
        // 需求星图第 3 条：放大到最小尺度也不会自动进入下一层；展开只由按钮 / 指令触发。
        val s = session()
        s.select(s.microwaveBackground)
        assertTrue(s.scaleBy(1.2))
        assertNull(s.state.transition)
        assertEquals(ImmersivePhase.SELECTED, s.state.phase)
        assertTrue(s.state.selectionRadiusM > s.params.boundaryRadiusM)
    }

    @Test
    fun `刚展开到最小尺度时挤压十厘米会坍缩`() {
        val s = session()
        s.select(s.microwaveBackground)
        s.expand()
        s.finishTransition()
        assertEquals(defaultParams.minExpandedRadiusM, s.state.containerRadiusM, 1e-9)

        // 前 4 cm：只累计进程，不坍缩
        assertTrue(s.scaleBy(0.5, handSpanDeltaM = -0.04))
        assertEquals(0.04, s.state.squeezeProgressM, 1e-9)
        assertNull(s.state.transition)

        // 再挤 6 cm：进程达到 10 cm，立刻坍缩
        assertTrue(s.scaleBy(0.5, handSpanDeltaM = -0.06))
        assertEquals(ImmersiveTransitionKind.COLLAPSE, s.state.transition?.kind)
        s.finishTransition()
        assertEquals(ImmersivePhase.SELECTED, s.state.phase)
    }

    @Test
    fun `挤压不足十厘米松手回弹到最小展开尺度`() {
        val s = session()
        s.select(s.microwaveBackground)
        s.expand()
        s.finishTransition()

        assertTrue(s.scaleBy(0.5, handSpanDeltaM = -0.06))
        assertEquals(0.06, s.state.squeezeProgressM, 1e-9)
        assertTrue(s.endGrip())
        assertEquals(0.0, s.state.squeezeProgressM, 1e-9)
        assertEquals(defaultParams.minExpandedRadiusM, s.state.containerRadiusM, 1e-9)
        assertNull(s.state.transition)
        assertEquals(ImmersivePhase.EXPANDED, s.state.phase)
    }

    @Test
    fun `拉伸到软上限松手回弹到硬上限`() {
        val s = session()
        s.select(s.microwaveBackground)
        s.expand()
        s.finishTransition()

        assertTrue(s.scaleBy(10.0))
        assertEquals(defaultParams.softMaxExpandedRadiusM, s.state.containerRadiusM, 1e-9)
        assertTrue(s.endGrip())
        assertEquals(defaultParams.maxExpandedRadiusM, s.state.pose.reboundRadiusM!!, 1e-9)

        s.advance(1.0)
        assertEquals(defaultParams.maxExpandedRadiusM, s.state.containerRadiusM, 1e-9)
        s.advance(0.1)
        assertNull(s.state.pose.reboundRadiusM)
    }

    @Test
    fun `星图对齐把展开态复位到最小尺度并居中`() {
        val s = session()
        s.select(s.microwaveBackground)
        s.expand()
        s.finishTransition()
        s.scaleBy(2.0)
        s.dragChartBy(Vec3(0.3f, 0f, 0f))
        assertEquals(2 * defaultParams.minExpandedRadiusM, s.state.containerRadiusM, 1e-9)

        assertTrue(s.align())
        assertEquals(ImmersiveTransitionKind.ALIGN, s.state.transition?.kind)
        s.finishTransition()
        assertEquals(defaultParams.minExpandedRadiusM, s.state.containerRadiusM, 1e-9)
        assertEquals(Vec3.ZERO, s.state.containerCenterAbsoluteM)
        assertEquals(Vec3.ZERO, s.state.panM)
    }

    @Test
    fun `星图对齐在选中态只移动结构 不动父层缩放`() {
        val s = session()
        s.select(s.microwaveBackground)
        s.expand()
        s.finishTransition()
        s.select(structure(ImmersiveTier.GALAXY_CLUSTER, centerM = Vec3(0.5f, 0f, 0f)))

        assertTrue(s.align())
        s.finishTransition()
        assertEquals(Vec3.ZERO, s.state.selectionCenterAbsoluteM)
        assertEquals(defaultParams.minExpandedRadiusM, s.state.containerRadiusM, 1e-9)
    }

    @Test
    fun `重置星图回到初始微波背景壳`() {
        val s = session()
        s.select(s.microwaveBackground)
        s.expand()
        s.finishTransition()
        s.select(structure(ImmersiveTier.GALAXY_CLUSTER))
        s.expand()
        s.finishTransition()

        assertTrue(s.reset())
        assertEquals(ImmersiveTransitionKind.RESET, s.state.transition?.kind)
        s.finishTransition()
        assertEquals(ImmersivePhase.SHELL, s.state.phase)
        assertNull(s.state.container)
        assertNull(s.state.selection)
        assertEquals(0.20, s.state.primaryRadiusM, 1e-9)
        assertEquals(Vec3.ZERO, s.state.panM)
        assertEquals(ImmersiveTier.COSMIC_MICROWAVE_BACKGROUND, s.state.itemTier)
    }

    @Test
    fun `导航飞行期间所有星图操作都被锁住`() {
        val s = session()
        s.setNavigating(true)
        assertFalse(s.interactionEnabled)
        assertFalse(s.select(s.microwaveBackground))
        assertFalse(s.dragChartBy(Vec3(0.1f, 0f, 0f)))
        assertFalse(s.scaleBy(1.2))
        assertFalse(s.endGrip())
        assertFalse(s.expand())
        assertFalse(s.align())
        assertFalse(s.reset())

        s.setNavigating(false)
        assertTrue(s.interactionEnabled)
        assertTrue(s.select(s.microwaveBackground))
    }

    @Test
    fun `过渡期间不接受新的点选与展开`() {
        val s = session()
        s.select(s.microwaveBackground)
        s.expand()
        s.advance(0.2)
        assertFalse(s.select(structure(ImmersiveTier.GALAXY_CLUSTER)))
        assertFalse(s.expand())
        assertFalse(s.align())
        assertFalse(s.reset())
        assertFalse(s.cancelSelection())
    }

    @Test
    fun `进入导航会立刻落到过渡终点`() {
        val s = session()
        s.select(s.microwaveBackground)
        s.expand()
        s.advance(0.2)
        s.setNavigating(true)
        assertNull(s.state.transition)
        assertEquals(ImmersivePhase.EXPANDED, s.state.phase)
        assertTrue(s.state.navigating)
    }

    @Test
    fun `选中菜单按层级给出不同按钮`() {
        val s = session()
        assertTrue(s.menuButtons(false).isEmpty())

        s.select(s.microwaveBackground)
        val cmbButtons = s.menuButtons(false)
        assertEquals(listOf(ImmersiveAction.EXPAND, ImmersiveAction.CANCEL_SELECTION), cmbButtons.map { it.action })
        assertTrue(cmbButtons.first { it.action == ImmersiveAction.EXPAND }.enabled)

        s.expand()
        s.finishTransition()
        s.select(structure(ImmersiveTier.GALAXY_CLUSTER, expandable = false))
        val clusterButtons = s.menuButtons(false)
        assertEquals(
            listOf(ImmersiveAction.EXPAND, ImmersiveAction.CREATE_WAYPOINT, ImmersiveAction.CANCEL_SELECTION),
            clusterButtons.map { it.action },
        )
        assertFalse(clusterButtons.first { it.action == ImmersiveAction.EXPAND }.enabled)

        val withDraft = s.menuButtons(hasWaypointDraft = true)
        assertTrue(withDraft.any { it.action == ImmersiveAction.CONFIRM_WAYPOINT })
        assertFalse(withDraft.any { it.action == ImmersiveAction.CREATE_WAYPOINT })
    }

    @Test
    fun `天体层级没有展开按钮但有创建航点`() {
        val buttons = ImmersiveMenu.buttonsFor(
            tier = ImmersiveTier.CELESTIAL_BODY,
            canExpand = false,
            hasWaypointDraft = false,
        )
        assertEquals(
            listOf(ImmersiveAction.CREATE_WAYPOINT, ImmersiveAction.CANCEL_SELECTION),
            buttons.map { it.action },
        )
        assertTrue(buttons.all { it.enabled })
    }

    @Test
    fun `微波背景菜单没有创建航点`() {
        val buttons = ImmersiveMenu.buttonsFor(
            tier = ImmersiveTier.COSMIC_MICROWAVE_BACKGROUND,
            canExpand = true,
            hasWaypointDraft = false,
        )
        assertEquals(listOf(ImmersiveAction.EXPAND, ImmersiveAction.CANCEL_SELECTION), buttons.map { it.action })
    }

    @Test
    fun `修改参数后选中半径跟着边界重新计算`() {
        val s = session()
        s.select(s.microwaveBackground)
        s.updateParams(ImmersiveChartParams(cubeEdgeM = 3.0, boundaryRadiusM = 0.30, squeezeDistanceM = 0.12))
        assertEquals(0.29, s.state.selectionRadiusM, 1e-9)
        assertEquals(0.30, s.params.boundaryRadiusM, 1e-9)
        assertEquals(3.0, s.params.cubeEdgeM, 1e-9)
    }

    @Test
    fun `修改参数会把进行中的过渡直接落到终点`() {
        val s = session()
        s.select(s.microwaveBackground)
        s.expand()
        s.advance(0.2)
        s.updateParams(ImmersiveChartParams(cubeEdgeM = 3.0, boundaryRadiusM = 0.30, squeezeDistanceM = 0.12))
        assertNull(s.state.transition)
        assertEquals(ImmersivePhase.EXPANDED, s.state.phase)
        assertEquals(1.5, s.state.containerRadiusM, 1e-9)
    }

    @Test
    fun `没展开时坍缩无效 展开态取消选中也无效`() {
        val s = session()
        assertFalse(s.collapse())
        s.select(s.microwaveBackground)
        s.expand()
        s.finishTransition()
        assertFalse(s.cancelSelection())
    }

    @Test
    fun `选中态缩到最小不会小于边界减一厘米`() {
        val s = session()
        s.select(s.microwaveBackground)
        s.scaleBy(0.1)
        assertEquals(0.20, s.state.selectionRadiusM, 1e-9)
    }

    @Test
    fun `拖动空白时平移量也夹在立方体内`() {
        val s = session()
        s.dragChartBy(Vec3(100f, 0f, 0f))
        assertEquals(0.55f, s.state.panM.x, 1e-6f)
        s.dragChartBy(Vec3(-200f, 0f, 0f))
        assertEquals(-0.55f, s.state.panM.x, 1e-6f)
    }

    @Test
    fun `壳态拖动被选中结构无效`() {
        val s = session()
        assertFalse(s.dragSelectedStructureBy(Vec3(1f, 0f, 0f)))
    }

    @Test
    fun selectedDotFollowsZoomAndPanExactlyOnce() {
        val s = session()
        s.select(s.microwaveBackground)
        s.expand()
        s.finishTransition()
        s.scaleBy(2.0)
        s.dragChartBy(Vec3(0.1f, 0f, 0f))
        val star = structure(ImmersiveTier.GALAXY_CLUSTER, centerM = Vec3(0.15f, 0f, 0f))
        val scene = ImmersiveSceneBuilder.build(s.state, listOf(star), Vec3.UP)
        val projected = scene.dots.single().positionM * scene.layerZoom + scene.panM
        assertEquals(0.4f, projected.x, 1e-6f)
        assertTrue(s.select(star))
        assertEquals(projected, s.state.selectionCenterAbsoluteM)
        s.dragGrabbedSelectionBy(Vec3.RIGHT)
        assertEquals(0.55f, s.state.selectionCenterAbsoluteM.x, 1e-6f)
        s.align()
        s.finishTransition()
        assertEquals(Vec3.ZERO, s.state.selectionCenterAbsoluteM)
    }

    @Test
    fun squeezeOnlyCountsTravelBelowMinimum() {
        val s = session()
        s.select(s.microwaveBackground)
        s.expand()
        s.finishTransition()
        s.scaleBy(1.2)
        s.scaleBy(0.8, -0.12)
        assertEquals(0.02, s.state.squeezeProgressM, 1e-6)
        assertNull(s.state.transition)
        s.endGrip()
        assertEquals(0.0, s.state.squeezeProgressM, 0.0)
    }

}
