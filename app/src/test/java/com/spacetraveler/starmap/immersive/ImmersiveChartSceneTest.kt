package com.spacetraveler.starmap.immersive

import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 渲染前场景装配的判据（需求第 1–7、9、10、11 条）。
 *
 * 这里只断言"这一帧该出现什么"，不涉及网格 / 材质：渲染层换实现时这些测试仍应全绿。
 */
class ImmersiveChartSceneTest {

    private val params = ImmersiveChartParams.DEFAULT

    /** 站在立方体正面 2 m 外（不触发 HUD），用于大多数断言。 */
    private val farViewer = Vec3(0f, 0f, -3f)

    @Test
    fun `初始壳态只画微波背景壳`() {
        val session = ImmersiveChartSession(params)
        val scene = ImmersiveSceneBuilder.build(session.state, emptyList(), farViewer)

        val shell = requireNotNull(scene.shell)
        assertEquals(Vec3.ZERO, shell.centerM)
        assertEquals(0.20, shell.radiusM, 1e-9)
        assertNull(scene.selection)
        assertTrue(scene.dots.isEmpty())
        assertNull(scene.hud)
        assertEquals(1.5, scene.clipCubeEdgeM, 1e-9)
        assertTrue(scene.interactionEnabled)
    }

    @Test
    fun `选中微波背景后壳交给选中态画且出现 21cm 圈`() {
        val session = ImmersiveChartSession(params)
        val shell = session.microwaveBackground
        assertTrue(session.select(shell))

        val scene = ImmersiveSceneBuilder.build(
            state = session.state,
            structures = emptyList(),
            viewerM = Vec3(0f, 0f, -1f),
        )

        // 同一颗球不能既画背景壳又画选中预览
        assertNull(scene.shell)
        val selection = requireNotNull(scene.selection)
        assertEquals(0.20, selection.radiusM, 1e-9)
        assertEquals(0.21, selection.ringRadiusM, 1e-9)
        assertEquals(ImmersiveTier.COSMIC_MICROWAVE_BACKGROUND, selection.structure.tier)
        // 圈正面朝向 −Z 的玩家
        assertEquals(-1f, selection.frame.normal.z, 1e-6f)
        assertTrue(selection.buttons.any { it.action == ImmersiveAction.EXPAND && it.enabled })
        assertTrue(selection.buttons.any { it.action == ImmersiveAction.CANCEL_SELECTION })
        // 微波背景没有"创建航点"（需求第 10 条）
        assertFalse(selection.buttons.any { it.action == ImmersiveAction.CREATE_WAYPOINT })
    }

    @Test
    fun `展开微波背景后壳消失并出现星系团光点`() {
        val session = ImmersiveChartSession(params)
        assertTrue(session.select(session.microwaveBackground))
        assertTrue(session.expand())
        session.finishExpansion()

        val cluster = ImmersiveStructure(
            id = "cluster-1",
            tier = ImmersiveTier.GALAXY_CLUSTER,
            name = "室女座星系团",
            centerM = Vec3(0.12f, 0.04f, 0f),
            radiusM = 0.012,
            spectrumKelvin = 7500f,
        )
        val scene = ImmersiveSceneBuilder.build(session.state, listOf(cluster), farViewer)

        assertNull(scene.shell)
        assertNull(scene.selection)
        assertEquals(1, scene.dots.size)
        assertEquals("cluster-1", scene.dots.first().structure.id)
        assertEquals(Vec3(0.12f, 0.04f, 0f), scene.dots.first().positionM)
        // 展开后内容层是可见宇宙：紫色絮状雾（需求第 3 条）
        assertEquals(ImmersiveFog.palette(ImmersiveTier.OBSERVABLE_UNIVERSE, null), scene.fog.palette)
        assertEquals(ImmersiveFogShape.FILAMENT, scene.fog.shape)
    }

    @Test
    fun `展开星系团后雾改用星系团光谱`() {
        val session = ImmersiveChartSession(params)
        assertTrue(session.select(session.microwaveBackground))
        assertTrue(session.expand())
        session.finishExpansion()

        val cluster = ImmersiveStructure(
            id = "cluster-1",
            tier = ImmersiveTier.GALAXY_CLUSTER,
            name = "室女座星系团",
            centerM = Vec3(0.1f, 0f, 0f),
            radiusM = 0.012,
            spectrumKelvin = 9000f,
        )
        assertTrue(session.select(cluster))
        assertTrue(session.expand())
        session.finishExpansion()

        val scene = ImmersiveSceneBuilder.build(session.state, emptyList(), farViewer)
        assertEquals(ImmersiveFog.palette(ImmersiveTier.GALAXY_CLUSTER, 9000f), scene.fog.palette)
    }

    @Test
    fun `无详细数据的结构展开按钮置灰`() {
        val session = ImmersiveChartSession(params)
        assertTrue(session.select(session.microwaveBackground))
        assertTrue(session.expand())
        session.finishExpansion()

        val opaque = ImmersiveStructure(
            id = "cluster-no-data",
            tier = ImmersiveTier.GALAXY_CLUSTER,
            name = "未解析星系团",
            centerM = Vec3.ZERO,
            radiusM = 0.01,
            expandable = false,
        )
        assertTrue(session.select(opaque))
        val scene = ImmersiveSceneBuilder.build(session.state, listOf(opaque), farViewer)
        val expand = requireNotNull(scene.selection).buttons.first { it.action == ImmersiveAction.EXPAND }
        assertFalse(expand.enabled)
        assertFalse(session.expand())
    }

    @Test
    fun `天体层的菜单没有展开只有创建航点`() {
        val body = ImmersiveStructure(
            id = "body-1",
            tier = ImmersiveTier.CELESTIAL_BODY,
            name = "火星",
            centerM = Vec3.ZERO,
            radiusM = params.markedStructureRadiusM,
            spectrumKelvin = 4200f,
            expandable = false,
        )
        val scene = ImmersiveSceneBuilder.build(
            state = stateOfSelectedBody(body),
            structures = listOf(body),
            viewerM = farViewer,
        )
        val buttons = requireNotNull(scene.selection).buttons
        assertFalse(buttons.any { it.action == ImmersiveAction.EXPAND })
        assertTrue(buttons.any { it.action == ImmersiveAction.CREATE_WAYPOINT })
        assertTrue(buttons.any { it.action == ImmersiveAction.CANCEL_SELECTION })
    }

    @Test
    fun `有航点草稿时创建按钮变成确定航点`() {
        val body = ImmersiveStructure(
            id = "body-1",
            tier = ImmersiveTier.CELESTIAL_BODY,
            name = "火星",
            centerM = Vec3.ZERO,
            radiusM = params.markedStructureRadiusM,
            expandable = false,
        )
        val draft = requireNotNull(ImmersiveWaypointPlacement.begin(body, params))
        val scene = ImmersiveSceneBuilder.build(
            state = stateOfSelectedBody(body),
            structures = listOf(body),
            viewerM = farViewer,
            waypointDraft = draft,
        )
        val buttons = requireNotNull(scene.selection).buttons
        assertTrue(buttons.any { it.action == ImmersiveAction.CONFIRM_WAYPOINT })
        assertFalse(buttons.any { it.action == ImmersiveAction.CREATE_WAYPOINT })
        requireNotNull(scene.waypointDraft)
    }

    @Test
    fun `飞船落在被选中天体上时贴到球面经纬度`() {
        val body = ImmersiveStructure(
            id = "body-1",
            tier = ImmersiveTier.CELESTIAL_BODY,
            name = "火星",
            centerM = Vec3.ZERO,
            radiusM = params.markedStructureRadiusM,
        )
        val scene = ImmersiveSceneBuilder.build(
            state = stateOfSelectedBody(body),
            structures = listOf(body),
            viewerM = farViewer,
            ship = ImmersiveShipInput(
                positionM = Vec3.ZERO,
                onBodyId = body.id,
                latitudeRad = 0.0,
                longitudeRad = 0.0,
            ),
        )
        val ship = requireNotNull(scene.ship)
        assertTrue(ship.onBody)
        // 经度 0 = +Z，赤道 ⇒ (0, 0, 0.20)
        assertEquals(0.20f, ship.positionM.z, 1e-6f)
    }

    @Test
    fun `天体没被选中时飞船标志与小球重合`() {
        val body = ImmersiveStructure(
            id = "body-1",
            tier = ImmersiveTier.CELESTIAL_BODY,
            name = "火星",
            centerM = Vec3(0.05f, 0f, 0f),
            radiusM = 0.01,
        )
        val system = ImmersiveStructure(
            id = "system-1",
            tier = ImmersiveTier.PLANETARY_SYSTEM,
            name = "太阳系",
            centerM = Vec3.ZERO,
            radiusM = 0.2,
        )
        val state = ImmersiveChartState(
            params = params.sanitized(),
            pose = ImmersivePose(
                phase = ImmersivePhase.EXPANDED,
                container = system,
                containerRadiusM = 0.2,
                containerCenterM = Vec3.ZERO,
                selection = null,
                selectionRadiusM = params.markedStructureRadiusM,
                selectionCenterM = Vec3.ZERO,
                panM = Vec3.ZERO,
            ),
        )
        val scene = ImmersiveSceneBuilder.build(
            state = state,
            structures = listOf(body),
            viewerM = farViewer,
            ship = ImmersiveShipInput(
                positionM = Vec3.ZERO,
                onBodyId = body.id,
            ),
        )
        val ship = requireNotNull(scene.ship)
        assertTrue(ship.onBody)
        assertEquals(body.centerM * scene.layerZoom, ship.positionM)
    }

    @Test
    fun `靠近立方体正面时出现对准玩家的 HUD`() {
        val session = ImmersiveChartSession(params)
        val scene = ImmersiveSceneBuilder.build(session.state, emptyList(), Vec3(0f, 0f, -1.75f))
        val hud = requireNotNull(scene.hud)
        assertEquals(ImmersiveCubeFace.FRONT, hud.face)
        // 面板是"水平朝向 + 朝眼睛那侧倾 30°"：中心在 5 cm 近边 + 半高 × sin30° 之外
        val expectedZ = -(0.75 + 0.05 + ImmersiveHud.PANEL_HEIGHT_M * 0.5 * kotlin.math.sin(Math.toRadians(30.0)))
        assertEquals(expectedZ.toFloat(), hud.centerM.z, 1e-5f)
        // 法线朝上、朝外（不再是竖直面的法线）
        assertEquals(0.5f, hud.normal.y, 1e-5f)
        assertEquals(-0.8660254f, hud.normal.z, 1e-5f)
    }

    @Test
    fun `导航飞行期间禁用星图操作`() {
        val session = ImmersiveChartSession(params)
        session.setNavigating(true)
        val scene = ImmersiveSceneBuilder.build(session.state, emptyList(), farViewer)
        assertFalse(scene.interactionEnabled)
    }

    @Test
    fun `航线同时给出三维站点与弓形平面图`() {
        val stopA = ImmersiveRouteStop(
            id = "a",
            tier = ImmersiveTier.GALAXY,
            name = "银河系",
            coordinatesLabel = "银心",
            positionM = Vec3(0f, 0f, 0f),
        )
        val stopB = ImmersiveRouteStop(
            id = "b",
            tier = ImmersiveTier.PLANETARY_SYSTEM,
            name = "太阳系",
            coordinatesLabel = "猎户臂",
            positionM = Vec3(0.05f, 0f, 0f),
        )
        val route = ImmersiveRoute(
            stops = listOf(stopA, stopB),
            currentIndex = 0,
            inTransit = true,
        )
        val session = ImmersiveChartSession(params)
        val scene = ImmersiveSceneBuilder.build(
            state = session.state,
            structures = emptyList(),
            viewerM = farViewer,
            route = route,
        )

        assertEquals(2, scene.routeNodes3D.size)
        assertEquals(ImmersiveRouteStopState.CURRENT, scene.routeNodes3D[0].state)
        assertEquals(ImmersiveRouteStopState.NEXT, scene.routeNodes3D[1].state)
        assertTrue(scene.routeNodes3D[1].transitTarget)
        assertTrue(scene.route.segments.single().inTransit)
        assertEquals(2, scene.route.nodes.size)
    }

    @Test
    fun `选中微波背景时目标雾收在光圈内`() {
        val session = ImmersiveChartSession(params)
        assertTrue(session.select(session.microwaveBackground))
        val scene = ImmersiveSceneBuilder.build(session.state, emptyList(), farViewer)
        val fog = requireNotNull(requireNotNull(scene.selection).fog)
        assertTrue("选中的雾必须收缩到光圈内", fog.fitInside)
        assertEquals(ImmersiveFogShape.SPHERE, fog.shape)
        // 微波背景的雾只摆在内层：半径严格小于选中球（需求第 1 条）
        assertTrue(fog.radiusM < requireNotNull(scene.selection).radiusM)
        assertTrue(fog.visible)
    }

    @Test
    fun `展开星系团时星系二维贴片随内容一起出现`() {
        val session = ImmersiveChartSession(params)
        assertTrue(session.select(session.microwaveBackground))
        assertTrue(session.expand())
        session.finishExpansion()
        val cluster = ImmersiveStructure(
            id = "cluster-1",
            tier = ImmersiveTier.GALAXY_CLUSTER,
            name = "室女座星系团",
            centerM = Vec3.ZERO,
            radiusM = params.markedStructureRadiusM,
            spectrumKelvin = 7000f,
        )
        assertTrue(session.select(cluster))
        assertTrue(session.expand())
        session.finishExpansion()
        val galaxies = listOf(
            ImmersiveStructure(
                id = "g-1",
                tier = ImmersiveTier.GALAXY,
                name = "NGC 4472",
                centerM = Vec3(0.2f, 0.1f, 0f),
                radiusM = 0.01,
                spectrumKelvin = 6000f,
            ),
            ImmersiveStructure(
                id = "g-2",
                tier = ImmersiveTier.GALAXY,
                name = "M87",
                centerM = Vec3(-0.25f, -0.12f, 0.05f),
                radiusM = 0.012,
                spectrumKelvin = 5200f,
            ),
        )
        val scene = ImmersiveSceneBuilder.build(session.state, galaxies, farViewer)
        assertEquals(2, scene.layerSprites.size)
        // 贴片位置 = 星系在内容坐标里的位置（不被拉到中心，需求第 4、7 条）
        assertEquals(galaxies.map { it.centerM }, scene.layerSprites.map { it.positionM })
        assertTrue(scene.layerSprites.all { it.sizeM > 0f })
    }

    @Test
    fun `平移带着整块内容而不改内容坐标`() {
        val cluster = ImmersiveStructure(
            id = "cluster-1",
            tier = ImmersiveTier.GALAXY_CLUSTER,
            name = "室女座星系团",
            centerM = Vec3(0.1f, 0f, 0f),
            radiusM = 0.012,
        )
        val pan = Vec3(0.05f, 0f, -0.08f)
        val observable = ImmersiveStructure(
            id = "observable",
            tier = ImmersiveTier.OBSERVABLE_UNIVERSE,
            name = "可观测宇宙",
            centerM = Vec3.ZERO,
            radiusM = params.minExpandedRadiusM,
        )
        val state = ImmersiveChartState(
            params = params.sanitized(),
            pose = ImmersivePose(
                phase = ImmersivePhase.EXPANDED,
                container = observable,
                containerRadiusM = params.minExpandedRadiusM,
                containerCenterM = Vec3.ZERO,
                selection = null,
                selectionRadiusM = params.markedStructureRadiusM,
                selectionCenterM = Vec3.ZERO,
                panM = pan,
            ),
        )
        val scene = ImmersiveSceneBuilder.build(state, listOf(cluster), farViewer)
        assertEquals(pan, scene.panM)
        // 内容坐标保持原样：平移是渲染层写在"内容根"上的，不是逐点改坐标
        assertEquals(cluster.centerM, scene.dots.single().positionM)
    }

    @Test
    fun `微波背景壳在家位不透明`() {
        val session = ImmersiveChartSession(params)
        val scene = ImmersiveSceneBuilder.build(session.state, emptyList(), farViewer)
        assertEquals(1f, requireNotNull(scene.shell).opacity, 1e-6f)
    }

    @Test
    fun `选中微波背景并放大后球壳淡出`() {
        val session = ImmersiveChartSession(params)
        assertTrue(session.select(session.microwaveBackground))
        // 家位：选中球就是那颗球壳，必须看得见
        val home = ImmersiveSceneBuilder.build(session.state, emptyList(), Vec3(0f, 0f, -1f))
        assertEquals(1f, requireNotNull(home.selection).ballOpacity, 1e-6f)

        // 放大：捏合把选中半径推到上限附近（1.05 × 边界 ≈ 1.10 × 家位）
        var guard = 0
        while (session.scaleBy(1.05) && guard++ < 50) {
            // 一直放大到限位
        }
        val zoomed = ImmersiveSceneBuilder.build(session.state, emptyList(), Vec3(0f, 0f, -1f))
        val opacity = requireNotNull(zoomed.selection).ballOpacity
        assertTrue("放大后球壳必须淡出，实际=$opacity", opacity < 0.5f)
        assertFalse("放大到限位后球壳必须完全不画", ImmersiveShellVisibility.visible(opacity))
    }

    @Test
    fun `展开过渡的目标放大阶段球壳淡出`() {
        val session = ImmersiveChartSession(params)
        assertTrue(session.select(session.microwaveBackground))
        assertTrue(session.expand())

        // 加载阶段（目标还没放大）：球壳必须还在，否则画面是空的
        val loading = ImmersiveSceneBuilder.build(session.state, emptyList(), Vec3(0f, 0f, -1f))
        assertEquals(1f, requireNotNull(loading.selection).ballOpacity, 1e-6f)

        session.worldReady()
        // 走到"目标放大进度过半"：0.55 s 外围 + 0.5 s 目标 ≈ 目标进度 0.67
        session.advance(1.05)
        val growing = ImmersiveSceneBuilder.build(session.state, emptyList(), Vec3(0f, 0f, -1f))
        val opacity = requireNotNull(growing.selection).ballOpacity
        assertTrue("目标放大过半后球壳必须淡出，实际=$opacity", opacity < 1f)
    }

    /** 走完一次展开（含"目标世界已加载"的放行）。 */
    private fun ImmersiveChartSession.finishExpansion() {
        var guard = 0
        while (state.transition != null && guard++ < 200) {
            advance(0.2)
            if (state.transition != null) worldReady()
        }
    }

    /** 选中一颗天体、容器是行星系的状态（跳过展开动画）。 */
    private fun stateOfSelectedBody(body: ImmersiveStructure): ImmersiveChartState {
        val system = ImmersiveStructure(
            id = "system-1",
            tier = ImmersiveTier.PLANETARY_SYSTEM,
            name = "太阳系",
            centerM = Vec3.ZERO,
            radiusM = 0.2,
        )
        return ImmersiveChartState(
            params = params.sanitized(),
            pose = ImmersivePose(
                phase = ImmersivePhase.SELECTED,
                container = system,
                containerRadiusM = 0.2,
                containerCenterM = Vec3.ZERO,
                selection = body,
                selectionRadiusM = params.markedStructureRadiusM,
                selectionCenterM = Vec3.ZERO,
                panM = Vec3.ZERO,
            ),
        )
    }
}

