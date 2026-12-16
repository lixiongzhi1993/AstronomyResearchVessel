package com.spacetraveler.starmap.immersive.adapter

import android.os.SystemClock
import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.SceneCaptureComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.RenderTextureDescriptor
import com.pico.spatial.core.ecs.resource.TexturePixelFormat
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.math.Vec3
import com.spacetraveler.platform.TextureBinding
import com.spacetraveler.starmap.immersive.ImmersiveGeometry
import kotlin.math.abs

/**
 * 星图六面上的深色磨砂背景。单台离屏相机从盒心轮流采样外景，用低分辨率双线性放大
 * 保留模糊色块。只包含其他虚拟实体，透视房间不进入捕获。相机不可用时仍有深色遮罩。
 */
internal class ImmersiveBackdrop(private val root: Entity, private val content: SpatialViewContent) {
    private class Wall(val entity: ModelEntity, val material: UnlitMaterial) {
        var texture: TextureResource? = null
    }

    private val walls = ArrayList<Wall>()
    private val camera = Entity()
    private var capture: SceneCaptureComponent? = null
    private var cameraActive = false
    private var unavailable = false
    private var edge = 0f
    private var index = 0
    private var nextFaceAt = 0L
    var opacity = 0f
        private set

    fun update(eye: Vec3, cubeEdge: Double) {
        val amount = ImmersiveGeometry.exteriorOpacity(eye, cubeEdge)
        if (amount <= 0f) return hide()
        if (walls.isEmpty()) build()
        if (edge != cubeEdge.toFloat()) {
            edge = cubeEdge.toFloat()
            for ((i, wall) in walls.withIndex()) {
                wall.entity.components[TransformComponent::class.java]?.apply {
                    setPosition((DIRECTIONS[i] * (edge * 0.5f)).toVector3())
                    setScaleVector(Vector3(edge, edge, 1f))
                    setQuaternion(ROTATIONS[i])
                }
            }
            capture?.setPerspectiveCameraParameters(90f, 1f, edge * 0.5f, 100f)
        }
        if (opacity == 0f || abs(amount - opacity) > 0.005f) {
            for (wall in walls) {
                wall.material.setOpacity(amount)
                if (opacity == 0f) wall.entity.showOrHide(true)
            }
            opacity = amount
        }
        if (unavailable || SystemClock.uptimeMillis() < nextFaceAt) return
        runCatching { sampleFace() }.onFailure {
            unavailable = true
            stopCapture()
            Log.w("SpaceTraveler", "IMMERSIVE: 外景采样不可用，保留暗幕", it)
        }
    }

    fun build() {
        if (walls.isNotEmpty()) return
        // 每面只画一次。透射率由材质控制，顶点色把外景压到深蓝黑。
        val mesh = MeshResource.createWithMeshModel(
            MeshModel(
                positions = listOf(Vector3(-0.5f, 0.5f, 0f), Vector3(0.5f, 0.5f, 0f),
                    Vector3(0.5f, -0.5f, 0f), Vector3(-0.5f, -0.5f, 0f)),
                triangleIndices = listOf(0, 1, 2, 0, 2, 3),
                colors = List(4) { Color4(0.007f, 0.014f, 0.029f, 1f) },
                normals = List(4) { Vector3.FORWARD },
                uv0 = listOf(Vector2(1f, 1f), Vector2(0f, 1f), Vector2(0f, 0f), Vector2(1f, 0f)),
            ),
            BoundingBox(Vector3.ZERO, Vector3(0.5f, 0.5f, 0.01f)), "ImmersiveBackdrop",
        )
        repeat(6) { i ->
            val material = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                setBaseColor(Color4.WHITE)
                setApplyToneMapping(false)
                setCullingMode(MaterialCullingMode.NONE)
                setDepthTest(true)
                setDepthWrite(false)
            }
            val wall = ModelEntity(mesh = mesh, material = material)
            wall.setName("ImmersiveBackdrop$i")
            wall.showOrHide(false)
            root.addChild(wall)
            walls += Wall(wall, material)
        }
    }

    private fun sampleFace() {
        val component = capture ?: SceneCaptureComponent().also {
            camera.components.set(it)
            capture = it
        }
        if (!cameraActive) {
            root.addChild(camera)
            cameraActive = true
            component.setPerspectiveCameraParameters(90f, 1f, edge * 0.5f, 100f)
            component.backgroundColor = Color4(0.02f, 0.04f, 0.08f, 1f)
            var included = 0
            for (other in content.entities) {
                // 舱内各模块会独立收起和重建，集合快照中可能仍有已经脱离场景的根。
                if (other == root || !other.valid || !other.enabled) continue
                try {
                    component.addEntityToRenderList(other, true)
                    included++
                } catch (_: IllegalArgumentException) {
                    // 检查和注册之间卸载，跳过这一棵子树即可。
                }
            }
            Log.i("SpaceTraveler", "IMMERSIVE: 背景相机 外景根=$included")
        }
        val wall = walls[index]
        camera.components[TransformComponent::class.java]?.setQuaternion(ROTATIONS[index])
        val target = wall.texture ?: TextureResource.createRenderTexture(
            RenderTextureDescriptor(32, 32, TexturePixelFormat.RGBA8_UNORM), "ChartBackground$index",
        )
        if (!component.setColorRenderTarget(target)) {
            if (wall.texture !== target) TextureBinding.retire(target, "外景相机绑定失败")
            error("离屏相机拒绝目标")
        }
        if (wall.texture !== target) {
            wall.texture = target
            check(TextureBinding.bindBaseColor(wall.material, target, "沉浸星图-外景"))
        }
        index = (index + 1) % walls.size
        // 6.2.8 默认循环周期约 330 ms。每个方向至少留一次采样，六面复用一个相机。
        nextFaceAt = SystemClock.uptimeMillis() + 460L
    }

    private fun stopCapture() {
        if (!cameraActive) return
        capture?.clearRenderList()
        root.removeChild(camera)
        cameraActive = false
        nextFaceAt = 0L
        index = 0
    }

    fun hide() {
        if (opacity == 0f) return
        opacity = 0f
        walls.forEach { it.entity.showOrHide(false) }
        stopCapture()
    }

    fun dispose() {
        hide()
        walls.forEach { TextureBinding.retire(it.texture, "沉浸星图-外景收尾") }
        walls.clear()
    }

    companion object {
        private const val Q = 0.70710677f
        private val DIRECTIONS = listOf(Vec3(0f, 0f, -1f), Vec3.RIGHT, -Vec3.RIGHT, Vec3.UP, -Vec3.UP, Vec3(0f, 0f, 1f))
        private val ROTATIONS = listOf(Quat(0f, 1f, 0f, 0f), Quat(0f, Q, 0f, Q), Quat(0f, -Q, 0f, Q),
            Quat(-Q, 0f, 0f, Q), Quat(Q, 0f, 0f, Q), Quat.identity())
    }
}
