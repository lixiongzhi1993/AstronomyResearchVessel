package com.spacetraveler.tablet

import com.spacetraveler.platform.addRoomEntity
import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.interaction.CORNER_COUNT
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import com.spacetraveler.platform.toVec3

/**
 * 标点用的八个小球（黄 = 还没点，当前这个更大；绿 = 手势已经确认）。
 *
 * 点不是按钮：变绿只认食指手势，不接受点击。画在关深度测试的层上，
 * 否则模型正面会把贴在表面上的点吃掉（与抓握体积层同一条实测）。
 *
 * 球网格只建一次。每帧新建球体要大约 0.5 s，标点时会卡住。
 *
 * @param logTag 失败日志的标签
 */
class GrabCalibrationMarkers {

    /** 已经挂上的球。换过 SpatialView 容器后整表丢掉重建（旧容器上的实体已经死了）。 */
    private val slots = ArrayList<Slot>(CORNER_COUNT)

    /** 这些球挂在哪个容器上。容器换了就要重建。 */
    private var boundContent: SpatialViewContent? = null

    /**
     * 把八个点摆到 [cornersM]。
     *
     * @param content 当前场景容器；`null` 时什么都不画
     * @param cornersM 世界顶点（米）；不是 8 个就全部藏起来
     * @param captured 已经变绿的个数（0..8）。等于 8 时八个都是绿的
     */
    fun sync(content: SpatialViewContent?, cornersM: List<Vec3>, captured: Int) {
        if (content == null) return
        if (boundContent !== content) {
            slots.clear()
            boundContent = content
        }
        val visible = cornersM.size == CORNER_COUNT
        for (index in 0 until CORNER_COUNT) {
            val slot = slotAt(content, index) ?: return
            if (!visible) {
                slot.model?.isVisible = false
                continue
            }
            val done = index < captured
            val current = index == captured && captured < CORNER_COUNT
            slot.model?.isVisible = true
            slot.material.setBaseColor(if (done) GREEN else YELLOW)
            slot.transform?.setPosition(cornersM[index].toPlatform())
            val diameter = if (current) CURRENT_DIAMETER_M else DOT_DIAMETER_M
            slot.transform?.setScaleVector(Vector3(diameter, diameter, diameter))
        }
    }

    /**
     * 取第 [index] 个球；不够就新建。
     *
     * @return `null` = 平台拒绝建实体（没有点也要能继续标，下一帧再试）
     */
    private fun slotAt(content: SpatialViewContent, index: Int): Slot? {
        while (slots.size <= index) {
            val slot = newSlot(content, slots.size) ?: return null
            slots += slot
        }
        return slots[index]
    }

    /** 新建一个球。网格用进程里那一份单位球，避免每颗球各付一次创建。 */
    private fun newSlot(content: SpatialViewContent, index: Int): Slot? =
        runCatching {
                val material =
                    UnlitMaterial.create(BlendingMode.OPAQUE).apply {
                        setCullingMode(MaterialCullingMode.NONE)
                        setDepthWrite(false)
                        // 点贴在模型表面上，开深度测试会被模型吃掉。
                        setDepthTest(false)
                        setApplyToneMapping(false)
                        setBaseColor(YELLOW)
                    }
                val entity =
                    ModelEntity(mesh = unitSphere, material = material).apply {
                        setName("GrabCalib$index")
                    }
                val transform = entity.components[TransformComponent::class.java]
                val model = entity.components[ModelComponent::class.java]
                transform?.setScaleVector(Vector3(0f, 0f, 0f))
                model?.isVisible = false
                content.addRoomEntity(entity)
                Slot(transform, model, material)
            }
            .onFailure { Log.w(TAG, "标点：建黄点失败 -> ${it.message}") }
            .getOrNull()

    /** 一个球的可写部分。实体本身交给容器，这里只留每帧要改的三样。 */
    private class Slot(
        val transform: TransformComponent?,
        val model: ModelComponent?,
        val material: UnlitMaterial,
    )
}

/**
 * 读一个实体的位置与姿态（局部 → 世界）。
 *
 * 背板是 GLB 根，标点盒要跟着它走。读失败（容器已死、组件还没挂上）返回 `null`，
 * 调用方这帧不画点。
 *
 * @param entity 实体；`null` = 还没建
 * @return 位置（米）与姿态；读不到时 `null`
 */
fun entityPoseOf(entity: Entity?): Pair<Vec3, FlightQuat>? =
    runCatching {
            val transform = entity?.components?.get(TransformComponent::class.java) ?: return null
            val position = transform.position
            val quaternion = transform.quaternion
            position.toVec3() to FlightQuat(quaternion.x, quaternion.y, quaternion.z, quaternion.w)
        }
        .getOrNull()

/** 单位球半径 0.5，缩放 0.03 得到直径 3 cm 的点。 */
private const val DOT_DIAMETER_M: Float = 0.030f

/** 当前待点的那个略大，方便在八个黄点里认出现在该点哪一个。 */
private const val CURRENT_DIAMETER_M: Float = 0.046f

/** 还没确认。 */
private val YELLOW: Color4 = Color4(1.00f, 0.82f, 0.15f, 1f)

/** 手势已经确认。 */
private val GREEN: Color4 = Color4(0.25f, 0.85f, 0.35f, 1f)

private const val TAG: String = "SpaceTraveler"

/**
 * 进程里唯一的单位球。建一次大约 0.5 s，标点期间不再付这笔。
 *
 * 用 lazy：类加载时不建网格，第一次画出黄点才建。
 */
private val unitSphere: MeshResource by lazy {
    val mesh = MeshResource.createSphere(0.5f)
    runCatching { mesh.toGlobal() }
        .onFailure { Log.w(TAG, "标点：单位球转全局资源失败 -> ${it.message}") }
    mesh
}

/** 领域向量 → 平台向量（只在写实体时用）。 */
private fun Vec3.toPlatform(): Vector3 = Vector3(x, y, z)
