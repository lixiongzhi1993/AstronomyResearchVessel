package com.spacetraveler.tutorial

import com.spacetraveler.platform.addRoomEntity
import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.cockpit.CockpitLayout
import com.spacetraveler.cockpit.CockpitControlVisual
import com.spacetraveler.cockpit.adapter.CockpitConsoleScreenRig
import com.spacetraveler.cockpit.adapter.panel.CockpitControlPanelRig
import com.spacetraveler.cockpit.CockpitStickMotion
import com.spacetraveler.cockpit.CockpitThrottleMotion
import com.spacetraveler.cockpit.adapter.CockpitAssemblyRig
import com.spacetraveler.hud.HudDeckRasterizer
import com.spacetraveler.hud.adapter.createHudMaterial
import com.spacetraveler.hud.adapter.unitHudQuadMesh
import com.spacetraveler.navsphere.NavSphereGeometry
import com.spacetraveler.navsphere.NAV_RETICLE_COLOR
import com.spacetraveler.navsphere.adapter.ribbonMeshModel
import com.spacetraveler.navsphere.adapter.unitSphereBoundingBox
import com.spacetraveler.cockpit.adapter.toSdkQuat
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import com.spacetraveler.navsphere.ShipAnchorModelSpec
import com.spacetraveler.navsphere.adapter.applyShipAnchorScale
import com.spacetraveler.navsphere.adapter.loadShipAnchorModel
import com.spacetraveler.navsphere.adapter.setSubtreeModelVisible
import com.spacetraveler.platform.toVector3
import com.spacetraveler.room.HorizontalKind
import com.spacetraveler.room.RoomScan
import com.spacetraveler.room.WallPatch
import com.spacetraveler.starmap.immersive.adapter.ImmersiveStarMapHost
import com.spacetraveler.tablet.attachSettingsTablet
import com.spacetraveler.tablet.loadTabletShellAsync
import com.spacetraveler.universe.StarCatalog
import com.spacetraveler.window.render.HostSurface
import com.spacetraveler.window.render.PlaneFrame
import com.spacetraveler.window.render.SnapGuides
import com.spacetraveler.window.render.SurfaceKind
import kotlinx.coroutines.CancellationException
import kotlin.math.sin

internal fun Entity.pose(at: Vec3, q: FlightQuat, scale: Vector3? = null) {
    components[TransformComponent::class.java]?.apply {
        setPosition(at.toVector3())
        setQuaternion(Quat(q.x, q.y, q.z, q.w))
        if (scale != null) setScaleVector(scale)
    }
}

private fun group() = Entity().apply { components.set(TransformComponent()) }

/** 教学实体没有碰撞与存档身份。网格和正式舷窗拖动共用同一渲染层。 */
internal class TutorialProps(
    val content: SpatialViewContent, private val tabletPanel: Entity?, private val consolePanel: Entity?,
    private val chart: ImmersiveStarMapHost,
) : AutoCloseable {
    private val root = group()
    private var window: TutorialWindow? = null
    private val meshes = mutableListOf<MeshResource>()
    private val inks = mutableListOf<UnlitMaterial>()
    private val models = mutableMapOf<Lesson, Entity>()
    private val guides = SnapGuides(content)
    private var hand: TutorialHand? = null
    private val screens = mutableMapOf<Cue, Entity>()
    private val textures = mutableListOf<TextureResource>()
    private var slide: TransformComponent? = null
    private var pivot: TransformComponent? = null
    private var console: CockpitConsoleScreenRig? = null
    private var buttons: CockpitControlPanelRig? = null
    private var active: Cue? = null
    private var lastPose: TutorialPractice? = null
    private var lastScan: RoomScan? = null
    private var grid: HostSurface? = null
    private var aligned = false
    private lateinit var cross: ModelEntity

    suspend fun prepare() {
        val reticle = MeshResource.createWithMeshModel(
            ribbonMeshModel(NavSphereGeometry.reticleRibbons()), unitSphereBoundingBox(), "TutorialReticle")
        meshes.add(reticle)
        val line = createHudMaterial().apply {
            val c = NAV_RETICLE_COLOR
            setBaseColor(Color4(c.red, c.green, c.blue, 1f))
        }
        inks.add(line)
        cross = ModelEntity(mesh = reticle, material = line)
        root.addChild(cross)
        val glove = Entity.loadSuspend("asset://tutorial/hand.glb")
        root.addChild(glove)
        hand = TutorialHand(glove)
        val rasterizer = HudDeckRasterizer()
        val quad = checkNotNull(unitHudQuadMesh())
        for (cue in Cue.entries) {
            val page = cue.previewPage() ?: continue
            val texture = rasterizer.previewTexture(page, cue.inventoryChoice).also(textures::add)
            val paint = createHudMaterial(blending = BlendingMode.OPAQUE).apply { setBaseColorTexture(texture) }
            inks.add(paint)
            screens[cue] = ModelEntity(mesh = quad, material = paint).also { root.addChild(it) }
        }
        if (tabletPanel != null) {
            attachSettingsTablet(content, tabletPanel, loadTabletShellAsync())?.let {
                it.setSubtreeModelVisible(false)
                it.pose(PARKED, FlightQuat.IDENTITY)
                models[Lesson.TABLET] = it
            }
        }
        loadShipAnchorModel()?.let {
            it.applyShipAnchorScale()
            root.addChild(it)
            models[Lesson.ANCHOR] = it
        }
        for ((item, path) in listOf(
            Lesson.THROTTLE to CockpitAssemblyRig.THROTTLE_ASSET,
            Lesson.STICK to CockpitAssemblyRig.STICK_ASSET,
            Lesson.CONSOLE to CockpitAssemblyRig.CONSOLE_ASSET,
        )) {
            try {
                val model = Entity.loadSuspend(path)
                // 正式仪表台的屏幕以装配根为基准，GLB 的原点则在机身中心。
                val entity = group()
                if (item == Lesson.CONSOLE) {
                    val size = CockpitLayout.CONSOLE_SCALE
                    model.pose(Vec3.UP * CockpitLayout.CONSOLE_LIFT_M, FlightQuat.IDENTITY, Vector3(size, size, size))
                }
                entity.addChild(model)
                root.addChild(entity)
                models[item] = entity
                if (item == Lesson.THROTTLE) slide = entity.findEntity(CockpitAssemblyRig.SLIDE_NODE)
                    ?.components?.get(TransformComponent::class.java)
                if (item == Lesson.STICK) pivot = entity.findEntity(CockpitAssemblyRig.PIVOT_NODE)
                    ?.components?.get(TransformComponent::class.java)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("SpaceTraveler", "TUTORIAL: 无法显示 $item", e)
            }
        }
        models[Lesson.CONSOLE]?.let {
            console = CockpitConsoleScreenRig.attach(content, it, consolePanel)
            console?.setParentVisible(false)
        }
        val throttle = models[Lesson.THROTTLE]
        val stick = models[Lesson.STICK]
        if (throttle != null && stick != null) {
            buttons = CockpitControlPanelRig.create(content, throttle, stick)?.apply {
                setInteractive(false)
                updateVisual(CockpitControlVisual())
            }
        }
        root.setSubtreeModelVisible(false)
        content.addRoomEntity(root)
    }

    fun draw(cue: Cue, p: TutorialPractice, room: RoomScan?, sky: TextureResource, stars: StarCatalog?,
        time: Float, eye: Vec3) {
        val item = cue.lesson
        val screen = screens[cue]
        if (active != cue) {
            val previous = active
            if (previous?.lesson != item) {
                models[previous?.lesson]?.setSubtreeModelVisible(false)
                if (previous?.lesson == Lesson.WINDOW) {
                    guides.close()
                    window?.hide()
                }
                if (previous?.lesson == Lesson.TABLET) models[Lesson.TABLET]?.pose(PARKED, FlightQuat.IDENTITY)
                if (previous?.lesson == Lesson.CHART) chart.setVisible(false)
            }
            screens[previous]?.setSubtreeModelVisible(false)
            screen?.setSubtreeModelVisible(true)
            models[item]?.setSubtreeModelVisible(screen == null)
            cross.setSubtreeModelVisible(item == Lesson.ANCHOR)
            console?.setParentVisible(item == Lesson.CONSOLE || item == Lesson.FINISH)
            if (item == Lesson.FINISH) showOverview()
            active = cue
        }
        buttons?.pump()
        hand?.draw(cue, p, time)
        if (screen != null) {
            screen.pose(p.screenCenter(cue), p.rotation, Vector3(SCREEN_WIDTH, SCREEN_HEIGHT, 1f))
            lastPose = p
            return
        }
        when (item) {
            Lesson.WINDOW -> {
                drawWindow(cue, p, room, sky, stars, eye)
            }
            Lesson.ANCHOR -> {
                val pose = p.anchor
                models[item]?.pose(pose.positionM, ShipAnchorModelSpec.attitudeFor(pose.attitude))
                cross.pose(pose.positionM, pose.attitude, Vector3(.55f, .55f, .55f))
            }
            Lesson.TABLET -> models[item]?.pose(p.at(.015f, -.08f, .77f), p.rotation)
            Lesson.CHART -> {
                val edge = chart.session.params.cubeEdgeM.toFloat()
                drawChart(p, eye, p.at(.03f, -.14f, edge * 1.85f))
                if (cue == Cue.CHART && time >= .6f && chart.session.state.pose.container == null &&
                    chart.session.select(chart.session.microwaveBackground)) chart.session.expand()
            }
            Lesson.FINISH -> drawOverview(p, eye, sky, stars)
            Lesson.WELCOME, Lesson.LOCATION, Lesson.CELESTIAL, Lesson.FLIGHT, Lesson.INVENTORY -> Unit
            else -> {
                // 各 GLB 轴心不同，推杆与摇杆以底面为原点。展示用等比缩放，保持可见范围。
                val y = when (item) {
                    Lesson.THROTTLE -> -.22f
                    Lesson.STICK -> -.25f
                    else -> -.205f
                }
                val scale = if (item == Lesson.CONSOLE) .72f else 1f
                if (item == Lesson.THROTTLE) {
                    val lever = .5f + .43f * sin(time * 1.65f) * (5f - time).coerceIn(0f, 1f)
                    slide?.setPosition(Vector3(0f, 0f, CockpitThrottleMotion.slideOffsetM(lever)))
                }
                if (item == Lesson.STICK) pivot?.setQuaternion(
                    CockpitStickMotion.rotationForInputs(.68f * sin(time * 2f), .75f * sin(time * 1.4f)).toSdkQuat())
                val yaw = if (item == Lesson.CONSOLE) CockpitLayout.CONSOLE_YAW_RADIANS.toFloat() else 0f
                models[item]?.pose(p.at(0f, y, .78f),
                    p.rotation * FlightQuat.fromAxisAngle(Vec3.UP, yaw + .18f * sin(time * .92f)),
                    Vector3(scale, scale, scale))
            }
        }
        lastPose = p
    }

    private fun drawChart(p: TutorialPractice, eye: Vec3, center: Vec3) {
        if (!chart.visible || lastPose !== p) {
            chart.attachContent(content)
            chart.restorePlacement(center, p.rotation)
            chart.setVisible(true)
        }
        chart.frame(eye.toVector3(), allowHudInput = false)
    }

    // 结课时在教学空间合照，退出后按玩家本来的布局进舱，绝不写玩家显隐设置。
    private fun showOverview() {
        models.values.forEach { it.setSubtreeModelVisible(true) }
        cross.setSubtreeModelVisible(true)
        for (cue in listOf(Cue.LOCATION, Cue.CELESTIAL, Cue.FLIGHT, Cue.INVENTORY)) {
            screens[cue]?.setSubtreeModelVisible(true)
        }
    }

    private fun drawOverview(p: TutorialPractice, eye: Vec3, sky: TextureResource, stars: StarCatalog?) {
        val frame = PlaneFrame(p.at(0f, .025f, 1.2f), p.right, Vec3.UP, -p.front, .36f, .225f)
        drawGlass(frame, frame.originM, true, false, eye, sky, stars)
        val anchor = p.at(0f, -.095f, .68f)
        models[Lesson.ANCHOR]?.pose(anchor, ShipAnchorModelSpec.attitudeFor(p.rotation))
        cross.pose(anchor, p.rotation, Vector3(.42f, .42f, .42f))
        models[Lesson.TABLET]?.pose(p.at(-.52f, -.13f, .97f), p.rotation * FlightQuat.fromAxisAngle(Vec3.UP, .44f))
        models[Lesson.THROTTLE]?.pose(p.at(-.235f, -.37f, .72f), p.rotation, Vector3(.78f, .78f, .78f))
        models[Lesson.STICK]?.pose(p.at(.235f, -.37f, .72f), p.rotation, Vector3(.78f, .78f, .78f))
        models[Lesson.CONSOLE]?.pose(p.at(0f, -.35f, .78f),
            p.rotation * FlightQuat.fromAxisAngle(Vec3.UP, CockpitLayout.CONSOLE_YAW_RADIANS.toFloat()),
            Vector3(.44f, .44f, .44f))
        val edge = chart.session.params.cubeEdgeM.toFloat()
        drawChart(p, eye, p.at(edge * 1.18f, -.35f, edge * 2.5f))
        for (cue in listOf(Cue.LOCATION, Cue.CELESTIAL, Cue.FLIGHT, Cue.INVENTORY)) {
            val side = if (cue <= Cue.CELESTIAL) -1f else 1f
            val upper = cue == Cue.LOCATION || cue == Cue.FLIGHT
            screens[cue]?.pose(p.at(.77f * side, if (upper) .012f else -.235f, .85f),
                p.rotation * FlightQuat.fromAxisAngle(Vec3.UP, -.72f * side), Vector3(.25f, .20f, 1f))
        }
    }

    private fun drawGlass(frame: PlaneFrame, center: Vec3, snap: Boolean, highlight: Boolean,
        eye: Vec3, sky: TextureResource, stars: StarCatalog?) {
        val prop = window ?: TutorialWindow(content, sky, stars, frame).also { window = it }
        prop.draw(frame, center, snap, highlight, eye)
    }

    private fun drawWindow(cue: Cue, p: TutorialPractice, room: RoomScan?, sky: TextureResource,
        stars: StarCatalog?, eye: Vec3) {
        val frame = PlaneFrame(p.target, p.right, Vec3.UP, -p.front, .36f, .225f)
        drawGlass(frame, p.window, p.snapped, !p.snapped && (p.aimed || p.progress > 0f), eye, sky, stars)
        if (cue >= Cue.SCAN) {
            if (grid != null || room !== lastScan) {
                grid = null
                lastScan = room
                val surfaces = room?.let { scanSurfaces(it) }.orEmpty()
                guides.show(surfaces, null)
                Log.i("SpaceTraveler", "TUTORIAL: 房间网格 ${surfaces.size}")
            }
        } else if (grid == null || lastPose !== p || aligned != p.green) {
            val surface = frame.copy(originM = p.target + p.front * .018f).surface(SurfaceKind.FRONT)
            grid = surface
            aligned = p.green
            guides.show(listOf(surface), surface.takeIf { aligned })
        }
    }

    override fun close() {
        runCatching { guides.close() }
        runCatching { window?.close() }
        runCatching { hand?.close() }
        runCatching { buttons?.close() }
        runCatching { console?.close() }
        runCatching { chart.dispose() }
        runCatching { models[Lesson.TABLET]?.destroy() }
        runCatching { root.destroy() }
        meshes.forEach { runCatching { it.close() } }
        inks.forEach { runCatching { it.close() } }
        textures.forEach { runCatching { it.close() } }
    }

    private companion object {
        val PARKED = Vec3(0f, -30f, 0f)
    }
}

private fun PlaneFrame.surface(kind: SurfaceKind, patches: List<WallPatch> = emptyList()) =
    HostSurface(kind, this, toHostPlane(PlaneFrame.planeIdOf(normalAxis, originM)), patches)

/** 高亮所有扫描面，包括尺寸不足以实际装窗的墙面。 */
internal fun scanSurfaces(room: RoomScan): List<HostSurface> = buildList {
    for (wall in room.walls) add(PlaneFrame.fromWall(wall).surface(SurfaceKind.FRONT, wall.patches)
        .copy(supportPoints = wall.supportPoints))
    for (plane in room.horizontalSurfaces) {
        val kind = if (plane.kind == HorizontalKind.FLOOR) SurfaceKind.FLOOR else SurfaceKind.CEILING
        add(PlaneFrame.fromHorizontalSurface(plane).surface(kind))
    }
}
