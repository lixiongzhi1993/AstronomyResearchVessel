package com.spacetraveler.tutorial

import com.spacetraveler.platform.addRoomEntity
import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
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
import com.spacetraveler.cockpit.adapter.CockpitAssemblyRig
import com.spacetraveler.hud.adapter.createHudMaterial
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
import com.spacetraveler.tablet.attachSettingsTablet
import com.spacetraveler.tablet.loadTabletShellAsync
import com.spacetraveler.universe.StarCatalog
import com.spacetraveler.window.render.HostSurface
import com.spacetraveler.window.render.PlaneFrame
import com.spacetraveler.window.render.SnapGuides
import com.spacetraveler.window.render.SurfaceKind
import kotlinx.coroutines.CancellationException

internal fun Entity.pose(at: Vec3, q: FlightQuat, scale: Vector3? = null) {
    components[TransformComponent::class.java]?.apply {
        setPosition(at.toVector3())
        setQuaternion(Quat(q.x, q.y, q.z, q.w))
        if (scale != null) setScaleVector(scale)
    }
}

private fun group() = Entity().apply { components.set(TransformComponent()) }

/** 教学实体没有碰撞与存档身份。网格和正式舷窗拖动共用同一渲染层。 */
private enum class Prop { TABLET, THROTTLE, STICK, CONSOLE, ANCHOR }

internal class TutorialProps(
    val content: SpatialViewContent, private val tabletPanel: Entity?, private val consolePanel: Entity?,
) : AutoCloseable {
    private val root = group()
    private var window: TutorialWindow? = null
    private val meshes = mutableListOf<MeshResource>()
    private val inks = mutableListOf<UnlitMaterial>()
    private val models = mutableMapOf<Prop, Entity>()
    private val guides = SnapGuides(content)
    private var hand: TutorialHand? = null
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
        if (tabletPanel != null) {
            attachSettingsTablet(content, tabletPanel, loadTabletShellAsync())?.let {
                it.setSubtreeModelVisible(false)
                it.pose(PARKED, FlightQuat.IDENTITY)
                models[Prop.TABLET] = it
            }
        }
        loadShipAnchorModel()?.let {
            it.applyShipAnchorScale()
            root.addChild(it)
            models[Prop.ANCHOR] = it
        }
        for ((item, path) in listOf(
            Prop.THROTTLE to CockpitAssemblyRig.THROTTLE_ASSET,
            Prop.STICK to CockpitAssemblyRig.STICK_ASSET,
            Prop.CONSOLE to CockpitAssemblyRig.CONSOLE_ASSET,
        )) {
            try {
                val model = Entity.loadSuspend(path)
                // 正式仪表台的屏幕以装配根为基准，GLB 的原点则在机身中心。
                val entity = group()
                if (item == Prop.CONSOLE) {
                    val size = CockpitLayout.CONSOLE_SCALE
                    model.pose(Vec3.UP * CockpitLayout.CONSOLE_LIFT_M, FlightQuat.IDENTITY, Vector3(size, size, size))
                }
                entity.addChild(model)
                root.addChild(entity)
                models[item] = entity
                if (item == Prop.THROTTLE) slide = entity.findEntity(CockpitAssemblyRig.SLIDE_NODE)
                    ?.components?.get(TransformComponent::class.java)
                if (item == Prop.STICK) pivot = entity.findEntity(CockpitAssemblyRig.PIVOT_NODE)
                    ?.components?.get(TransformComponent::class.java)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("SpaceTraveler", "TUTORIAL: 无法显示 $item", e)
            }
        }
        models[Prop.CONSOLE]?.let {
            console = CockpitConsoleScreenRig.attach(content, it, consolePanel)
            console?.setParentVisible(false)
        }
        val throttle = models[Prop.THROTTLE]
        val stick = models[Prop.STICK]
        if (throttle != null && stick != null) {
            buttons = CockpitControlPanelRig.create(content, throttle, stick)?.apply {
                setInteractive(false)
                updateVisual(CockpitControlVisual())
            }
        }
        root.setSubtreeModelVisible(false)
        content.addRoomEntity(root)
    }

    fun draw(motion: TutorialMotion, room: RoomScan?, sky: TextureResource, stars: StarCatalog?, eye: Vec3) {
        val cue = motion.cue
        val p = motion.p
        val gear = cue == Cue.INSTANT || cue == Cue.RELOCATE
        if (active != cue) {
            if (active?.lesson == Lesson.WINDOW && cue.lesson != Lesson.WINDOW) {
                guides.close()
                window?.hide()
            }
            models[Prop.THROTTLE]?.setSubtreeModelVisible(gear)
            models[Prop.STICK]?.setSubtreeModelVisible(gear)
            models[Prop.CONSOLE]?.setSubtreeModelVisible(cue == Cue.MOVECONSOLE)
            console?.setParentVisible(cue == Cue.MOVECONSOLE)
            models[Prop.TABLET]?.setSubtreeModelVisible(cue == Cue.INTERFACE)
            if (cue != Cue.INTERFACE) models[Prop.TABLET]?.pose(PARKED, FlightQuat.IDENTITY)
            models[Prop.ANCHOR]?.setSubtreeModelVisible(cue.lesson == Lesson.ANCHOR)
            cross.setSubtreeModelVisible(cue.lesson == Lesson.ANCHOR)
            active = cue
        }
        if (gear) buttons?.pump()
        hand?.draw(motion)
        when (cue.lesson) {
            Lesson.WINDOW -> drawWindow(motion, room, sky, stars, eye)
            Lesson.ANCHOR -> {
                val center = p.anchor.positionM
                models[Prop.ANCHOR]?.pose(center, ShipAnchorModelSpec.attitudeFor(motion.attitude))
                cross.pose(center, motion.attitude, Vector3(.55f, .55f, .55f))
            }
            Lesson.INTERFACE -> if (cue == Cue.INTERFACE) models[Prop.TABLET]?.pose(p.at(0f, -.085f, .75f), p.rotation)
            Lesson.COCKPIT -> if (gear) {
                slide?.setPosition(Vector3(0f, 0f, motion.slide))
                pivot?.setQuaternion(motion.stick.toSdkQuat())
                models[Prop.THROTTLE]?.pose(motion.throttleAt, p.rotation)
                models[Prop.STICK]?.pose(motion.stickAt, p.rotation)
            } else {
                val yaw = CockpitLayout.CONSOLE_YAW_RADIANS.toFloat()
                models[Prop.CONSOLE]?.pose(motion.consoleAt, p.rotation * FlightQuat.fromAxisAngle(Vec3.UP, yaw),
                    Vector3(.85f, .85f, .85f))
            }
            Lesson.HANDS -> Unit
        }
        lastPose = p
    }

    private fun drawGlass(frame: PlaneFrame, center: Vec3, snap: Boolean, highlight: Boolean,
        eye: Vec3, sky: TextureResource, stars: StarCatalog?) {
        val prop = window ?: TutorialWindow(content, sky, stars, frame).also { window = it }
        prop.draw(frame, center, snap, highlight, eye)
    }

    private fun drawWindow(motion: TutorialMotion, room: RoomScan?, sky: TextureResource,
        stars: StarCatalog?, eye: Vec3) {
        val p = motion.p
        val frame = PlaneFrame(p.target, p.right, Vec3.UP, -p.front, .36f, .225f)
        drawGlass(frame, motion.window, motion.snapped, !motion.snapped && (p.aimed || p.progress > 0f || motion.cue == Cue.FAR), eye, sky, stars)
        if (motion.cue == Cue.WALL && room != null) {
            if (grid != null || room !== lastScan) {
                grid = null
                lastScan = room
                val surfaces = room?.let { scanSurfaces(it) }.orEmpty()
                guides.show(surfaces, null)
                Log.i("SpaceTraveler", "TUTORIAL: 房间网格 ${surfaces.size}")
            }
        } else if (grid == null || lastPose !== p || aligned != motion.aligned) {
            val surface = frame.copy(originM = p.target + p.front * .018f).surface(SurfaceKind.FRONT)
            grid = surface
            aligned = motion.aligned
            guides.show(listOf(surface), surface.takeIf { aligned })
        }
    }

    override fun close() {
        runCatching { guides.close() }
        runCatching { window?.close() }
        runCatching { hand?.close() }
        runCatching { buttons?.close() }
        runCatching { console?.close() }
        runCatching { models[Prop.TABLET]?.destroy() }
        runCatching { root.destroy() }
        meshes.forEach { runCatching { it.close() } }
        inks.forEach { runCatching { it.close() } }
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
