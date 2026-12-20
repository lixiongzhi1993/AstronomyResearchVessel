package com.spacetraveler.content

import com.spacetraveler.platform.addRoomEntity
import com.spacetraveler.platform.removeRoomEntity
import android.content.Context
import android.graphics.Bitmap
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.SortAsUIElementComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.SphereOption
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.hud.HudViewerPose
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import com.spacetraveler.platform.toVector3
import com.spacetraveler.universe.TILE_SOFT_GLOW
import com.spacetraveler.universe.TILE_SPIRAL_BASE
import com.spacetraveler.universe.adapter.deepSkyTileUvRect
import com.spacetraveler.universe.adapter.sharedDeepSkyAtlasTexture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** 局部 -Z 朝向延迟跟随的水平轴。星系共享深空图集，动画只改实体变换。 */
internal class LaunchRig private constructor(
    context: Context,
    val content: SpatialViewContent,
    panel: Entity,
    private val meshes: MutableList<MeshResource>,
) : AutoCloseable {
    companion object {
        /** Only unpublished resources cross threads. Keep entity/material mutation on the scene thread. */
        suspend fun create(context: Context, content: SpatialViewContent, panel: Entity): LaunchRig {
            val prepared = mutableListOf<MeshResource>()
            try {
                withContext(Dispatchers.IO) {
                    fun upload(data: MeshModel, name: String, radius: Float = 1f) {
                        ensureActive()
                        val bounds = BoundingBox(Vector3.ZERO, Vector3(radius, radius, radius))
                        prepared += MeshResource.createWithMeshModel(data, bounds, name)
                    }
                    upload(domeMesh(0, 13), "LaunchNight", 8f)
                    upload(domeMesh(13, 18), "LaunchDusk", 9f)
                    upload(tile(TILE_SOFT_GLOW), "LaunchGlow")
                    upload(starMesh(), "LaunchStars", 5f)
                    repeat(16) { upload(tile(TILE_SPIRAL_BASE + it), "LaunchGalaxy$it") }
                }
                return LaunchRig(context, content, panel, prepared)
            } catch (failure: Throwable) {
                prepared.forEach { runCatching { it.close() } }
                throw failure
            }
        }
    }

    private val heading = LaunchHeading()
    private var hidden = false
    private val root = Entity().apply { components.set(TransformComponent()) }
    private val materials = mutableListOf<UnlitMaterial>()
    private val atlas = sharedDeepSkyAtlasTexture(context)
    private val gradient = darkGradient()
    // 半球的网格中心在眼位，直接排序会把黑底画到星系上。让它的排序原点在远端，
    // 并跳过房间和面板矩形的深度测试，保留按钮四周的星空。
    private val night = material(BlendingMode.TRANSPARENT).apply {
        setBaseColor(Color4(0f, 0f, 0f, 1f))
        setDepthTest(false)
    }
    private val dusk = material(BlendingMode.TRANSPARENT, gradient).apply { setDepthTest(false) }
    private val blackout = material(BlendingMode.TRANSPARENT).apply { setDepthTest(false) }
    private val galaxies = List(3) { material(BlendingMode.ADD, atlas) }
    private val sparks = material(BlendingMode.ADD, atlas)
    private val flare = material(BlendingMode.ADD, atlas)
    private val core = model(meshes[0], night)
    private val dome = model(meshes[1], dusk)
    private val veil = model(MeshResource.createSphere(SphereOption(.24f)).also(meshes::add), blackout)
    private val panelBase = model(
        MeshResource.createBox(Vector3(.001f, .001f, .001f), 0f).also(meshes::add),
        material(BlendingMode.TRANSPARENT).apply { setOpacity(0f) },
    )
    private val glow = model(meshes[2], flare)
    private val stars = model(meshes[3], sparks)
    private val tiles = List(16) { meshes[4 + it] }
    private val random = Random(365)
    private val cards = List(168) { i ->
        // 分层抖动采样覆盖整个前半球，深度、倾角和发射时刻彼此独立。
        val yaw = ((i % 21 + random.nextFloat()) / 21 - .5f) * PI.toFloat()
        val pitch = ((i / 21 + random.nextFloat()) / 8 - .5f) * 2.72f
        val width = .036f + .070f * random.nextFloat()
        val aspect = .40f + .60f * random.nextFloat()
        val depth = random.nextFloat()
        val band = (depth * galaxies.size).toInt()
        Card(model(tiles[i % tiles.size], galaxies[band]), yaw, pitch, width,
            aspect, 1.55f + depth * 2.55f,
            random.nextFloat() * 6.28f, random.nextFloat() * .68f)
    }

    init {
        panel.components[TransformComponent::class.java]?.setPosition(Vector3(0f, 0f, .005f))
        panelBase.addChild(panel)
        panelBase.transform().setPosition(Vector3(0f, 0f, -.91f))
        blackout.setBaseColor(Color4(0f, 0f, 0f, 1f))
        blackout.setCullingMode(MaterialCullingMode.FRONT)
        // 近眼黑幕仍遮住场景，但混排时放在 0.905 m 的进度环之后。
        veil.components.set(SortAsUIElementComponent(distanceBias = -1.05f))
        veil.visible(false)
        core.visible(false)
        dome.visible(false)
        stars.visible(false)
        glow.visible(false)
        cards.forEach { it.entity.visible(false) }
        content.addRoomEntity(root)
    }

    fun render(viewer: HudViewerPose, time: LaunchTimeline, dt: Float, teaching: Boolean = false) {
        val forward = heading.follow(viewer.forward, dt)
        root.transform().apply {
            setPosition(viewer.eyeM.toVector3())
            setQuaternion(FlightQuat.facing(forward).sdk())
        }
        if (!time.black) {
            val spread = time.darkness
            core.visible(spread > .001f)
            dome.visible(spread > .001f)
            // 沿水平轴收拢，远裁剪面以内由缩放控制最初的开角。
            // 原点固定在星系背后，网格在局部空间向眼睛方向偏移相同的距离。
            val center = Vector3(0f, 0f, -5f - 1.5f * spread)
            val scale = Vector3(spread, spread, spread)
            for (part in listOf(core, dome)) {
                part.transform().setPosition(center)
                part.transform().setScaleVector(scale)
            }
            val burst = time.age - 2f
            if (burst > 0f) {
                val flash = smooth(burst / .28f) * (1f - smooth((burst - .3f) / 1.05f))
                glow.visible(flash > 0f)
                if (flash > 0f) {
                    glow.transform().setPosition(Vector3(0f, 0f, -2f))
                    val size = .06f + 1.6f * smooth(burst / 1.4f)
                    glow.transform().setScaleVector(Vector3(size, size, 1f))
                    flare.brightness(flash * 3f)
                }
                stars.visible(true)
                sparks.brightness(1.35f * smooth(burst / 1.6f) * time.light)
                galaxies[0].brightness(1.72f * time.light)
                galaxies[1].brightness(1.10f * time.light)
                galaxies[2].brightness(.62f * time.light)
                for (card in cards) card.fly(burst)
            }
        } else if (!hidden) {
            hidden = true
            core.visible(false)
            dome.visible(false)
            stars.visible(false)
            cards.forEach { it.entity.visible(false) }
        }
        if (teaching != panelRaised) {
            panelRaised = teaching
            panelBase.transform().apply {
                setPosition(if (teaching) Vector3(0f, .252f, -.91f) else Vector3(0f, 0f, -.91f))
                setScaleVector(if (teaching) Vector3(1.32f, 1.32f, 1f) else Vector3(1f, 1f, 1f))
            }
        }
        veil.visible(!teaching && time.veil > 0f)
        blackout.setOpacity(time.veil)
    }

    private var panelRaised = false

    private class Card(
        val entity: ModelEntity, val yaw: Float, val pitch: Float, val width: Float,
        val aspect: Float, val depth: Float, val spin: Float, val delay: Float,
    ) {
        private val transform by lazy { entity.transform() }
        private var settled = false

        fun fly(seconds: Float) {
            val elapsed = seconds - .18f - delay
            if (elapsed <= 0f) return
            val t = (elapsed / 1.45f).coerceAtMost(1f)
            val reach = 1f - (1f - t) * (1f - t) * (1f - t)
            val az = reach * (yaw + .018f * sin(elapsed * .41f + spin))
            val el = reach * (pitch + .021f * sin(elapsed * .57f + spin))
            val axis = Vec3(sin(az) * cos(el), sin(el), -cos(az) * cos(el))
            val distance = 4.6f + (depth - 4.6f) * reach
            val size = width * smooth(t * 1.65f)
            val rotation = FlightQuat.facing(axis) * FlightQuat.fromAxisAngle(Vec3.FORWARD, spin + elapsed * .032f)
            if (!settled) entity.visible(true)
            transform.apply {
                setPosition((axis * distance).toVector3())
                setQuaternion(rotation.sdk())
                if (!settled) {
                    setScaleVector(Vector3(size, size * aspect, 1f))
                    settled = t >= 1f
                }
            }
        }
    }

    private fun material(mode: BlendingMode, texture: TextureResource? = null) =
        UnlitMaterial.create(mode).apply {
            materials.add(this)
            setCullingMode(MaterialCullingMode.NONE)
            setDepthTest(true)
            setDepthWrite(false)
            setApplyToneMapping(false)
            setOpacity(1f)
            setBaseColor(Color4.WHITE)
            if (texture != null) setBaseColorTexture(texture)
        }

    private fun model(mesh: MeshResource, material: UnlitMaterial) =
        ModelEntity(mesh = mesh, material = material).also { root.addChild(it) }

    override fun close() {
        runCatching { content.removeRoomEntity(root) }
        materials.forEach { runCatching { it.close() } }
        meshes.forEach { runCatching { it.close() } }
        runCatching { gradient.close() }
        // atlas 由舷窗与开场共用，所有权在 sharedDeepSkyAtlasTexture。
    }
}

private fun Entity.transform() = checkNotNull(components[TransformComponent::class.java])
private fun FlightQuat.sdk() = Quat(x, y, z, w)
private fun ModelEntity.visible(show: Boolean) {
    val component = components[ModelComponent::class.java] ?: return
    if (component.isVisible != show) component.isVisible = show
}
private fun UnlitMaterial.brightness(gain: Float) = setBaseColor(Color4(gain, gain, gain, 1f))

/** 极角映射到纹理 U。中心纯黑，向视野边缘逐渐透出房间。 */
private fun darkGradient(): TextureResource {
    val bitmap = Bitmap.createBitmap(256, 8, Bitmap.Config.ARGB_8888)
    val pixels = IntArray(256 * 8) {
        val angle = (it % 256) / 255f
        ((255f * (1f - smooth((angle - 13f / 18f) * 3.6f))).toInt() shl 24)
    }
    bitmap.setPixels(pixels, 0, 256, 0, 0, 256, 8)
    return try { TextureResource.create(bitmap) } finally { bitmap.recycle() }
}

private fun domeMesh(first: Int, last: Int): MeshModel {
    val positions = ArrayList<Vector3>()
    val uv = ArrayList<Vector2>()
    val indices = ArrayList<Int>()
    for (i in first..last) {
        val angle = i * PI / 36
        for (j in 0..64) {
            val roll = j * PI / 32
            positions += Vector3((5 * sin(angle) * cos(roll)).toFloat(),
                (5 * sin(angle) * sin(roll)).toFloat(), (6.5 - 5 * cos(angle)).toFloat())
            uv += Vector2((i / 18f).coerceIn(.003f, .997f), .5f)
            if (i > first && j > 0) {
                val a = positions.lastIndex
                indices.addAll(listOf(a - 66, a - 65, a, a - 66, a, a - 1))
            }
        }
    }
    return MeshModel(positions = positions, triangleIndices = indices, uv0 = uv, normals = positions.map { Vector3(-it.x, -it.y, 6.5f - it.z).times(.2f) })
}

private fun tile(index: Int) = sprites(index, listOf(Vec3.FORWARD), 0f)

/** 远处星点一次建成，整批随水平轴转动。 */
private fun starMesh(): MeshModel {
    val rng = Random(231)
    return sprites(TILE_SOFT_GLOW, List(3100) {
        val yaw = rng.nextDouble(-PI / 2, PI / 2)
        val y = rng.nextFloat() * 2f - 1f
        val r = sqrt(1f - y * y)
        Vec3(sin(yaw).toFloat() * r, y, -cos(yaw).toFloat() * r)
    }, 4.3f)
}

private fun sprites(index: Int, directions: List<Vec3>, radius: Float): MeshModel {
    val positions = ArrayList<Vector3>()
    val normals = ArrayList<Vector3>()
    val uv = ArrayList<Vector2>()
    val indices = ArrayList<Int>()
    val rect = deepSkyTileUvRect(index)
    val rng = Random(72)
    directions.forEach { axis ->
        val offset = positions.size
        val center = axis * radius
        val half = if (radius == 0f) .5f else .009f + .023f * rng.nextFloat().let { it * it * it }
        val right = Vec3.cross(axis, Vec3.UP).normalized() * half
        val up = Vec3.cross(right, axis)
        for (point in listOf(center - right - up, center + right - up, center + right + up, center - right + up)) {
            positions += point.toVector3()
            normals += (-axis).toVector3()
        }
        uv.addAll(listOf(Vector2(rect.u0, rect.v1), Vector2(rect.u1, rect.v1),
            Vector2(rect.u1, rect.v0), Vector2(rect.u0, rect.v0)))
        indices.addAll(listOf(offset, offset + 1, offset + 2, offset, offset + 2, offset + 3))
    }
    return MeshModel(positions = positions, triangleIndices = indices, uv0 = uv, normals = normals)
}
