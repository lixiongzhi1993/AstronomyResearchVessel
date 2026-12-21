package com.spacetraveler.debug.probe.cockpit

import android.util.Log
import com.pico.spatial.core.annotation.ExperimentalSpatialApi
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import kotlinx.coroutines.delay

/**
 * 房间遮挡探针：**"只写深度、不写颜色"的遮挡板能不能成立**。
 *
 * ## 为什么要验这一条
 *
 * 用户要求"虚拟物体被真实房间 mesh 挡住的地方不显示"。平台没给"深度预写"材质，
 * 唯一可能做到**逐像素**遮挡的办法，是拿房间网格画一遍"透明但写深度"的遮挡体：
 * 颜色 alpha = 0（让系统合成的透传房间照常露出）+ `depthWrite = true`（挡住后面的虚拟物体）。
 *
 * ## 两块板，一个开关
 *
 * ```text
 *   眼 ── 0.80 m ── 遮挡板(0.60 m，alpha=0，待测)
 *        2.00 m ── 绿板(1.20 m，不透明，被挡的那一方)
 * ```
 *
 * | 段 | 时长 | `depthWrite` | 期望（若"只写深度"成立） |
 * | --- | --- | --- | --- |
 * | WRITE | 前 [PHASE_HOLD_MS] ms | `true` | 绿板中心被**挖掉**、遮挡板本身**不出现黑色**、四周仍是真实房间 |
 * | NO_WRITE | 之后 | `false` | 绿板整块回来（对照组） |
 *
 * 判据只看两件事：
 *
 * 1. 绿板中心在 WRITE 段消失、NO_WRITE 段回来 ⇒ 深度确实写进去了；
 * 2. 遮挡板所在区域**始终不是黑色 / 不透明色块** ⇒ 颜色没有写进帧缓冲。
 *
 * 两条同时成立才可以通过。只有第 1 条成立 = 会画出一块黑墙；只有第 2 条成立 = 没写深度。
 *
 * ## 为什么不再放第三块"前面的板"
 *
 * 第一版用三块板（前 / 中 / 后），结果"前面的绿板"整块不可见，无法归因——
 * 两块板的版本只有一条因果链：绿板消失只可能是遮挡板写了深度。
 */
@OptIn(ExperimentalSpatialApi::class)
suspend fun runCockpitOcclusionProbe(content: SpatialViewContent, eyeWorldM: Vector3) {
    Log.i(TAG, "OCC-PROBE: 眼位=(${eyeWorldM.x}, ${eyeWorldM.y}, ${eyeWorldM.z})，先等 ${START_DELAY_MS} ms 让 S1 平移探针跑完")

    // 先等 S1 平移探针把 A/B 走完：两台探针同屏会让"谁变了"无法归因。
    delay(START_DELAY_MS)

    val centerX = eyeWorldM.x + SIDE_OFFSET_M
    val centerY = eyeWorldM.y
    val centerZ = eyeWorldM.z

    val backdrop =
        content.quad(
            name = "OccProbeBackdrop",
            center = Vector3(centerX, centerY, centerZ - BACKDROP_DISTANCE_M),
            sizeM = BACKDROP_SIZE_M,
            color = Color4(0f, 1f, 0f, 1f),
        )
    val occluderMaterial =
        UnlitMaterial.create(BlendingMode.OPAQUE).apply {
            // 关键组合：不透明混合 + alpha 0 ⇒ 输出 (0,0,0,0)。
            // 若系统合成把 alpha 当"透出透传"的开关，房间照常可见；深度仍然写进去。
            setBaseColor(Color4(0f, 0f, 0f, 0f))
            setOpacity(0f)
            setDepthTest(true)
            setDepthWrite(true)
            setCullingMode(MaterialCullingMode.NONE)
            setApplyToneMapping(false)
        }
    val occluder =
        content.quadWithMaterial(
            name = "OccProbeOccluder",
            center = Vector3(centerX, centerY, centerZ - OCCLUDER_DISTANCE_M),
            sizeM = OCCLUDER_SIZE_M,
            material = occluderMaterial,
        )

    val placed = listOfNotNull(backdrop, occluder)
    if (placed.size != 2) {
        Log.w(TAG, "OCC-PROBE: 只有 ${placed.size}/2 块板建出来，本次不成立")
        return
    }

    Log.i(
        TAG,
        "OCC-PROBE: WRITE 段开始（${PHASE_HOLD_MS} ms，depthWrite=true）—— " +
            "判据：绿板中心消失 + 遮挡板区域不是黑块 + 四周仍是真实房间",
    )
    delay(PHASE_HOLD_MS)

    val released = runCatching { occluderMaterial.setDepthWrite(false); true }.getOrDefault(false)
    Log.i(TAG, "OCC-PROBE: NO_WRITE 段开始 —— setDepthWrite(false) 成功=$released（对照：绿板应整块回来）")
}

/** 不透明纯色板（探针的背景对照）。 */
@OptIn(ExperimentalSpatialApi::class)
private fun SpatialViewContent.quad(
    name: String,
    center: Vector3,
    sizeM: Float,
    color: Color4,
): ModelEntity? =
    quadWithMaterial(
        name = name,
        center = center,
        sizeM = sizeM,
        material =
            UnlitMaterial.create(BlendingMode.OPAQUE).apply {
                setBaseColor(color)
                setCullingMode(MaterialCullingMode.NONE)
                setApplyToneMapping(false)
            },
    )

/**
 * 建一块正方形板（朝 +Z，即朝向眼位）。
 *
 * @param material 已配置好的材质（函数内不再改它的任何状态）
 */
@OptIn(ExperimentalSpatialApi::class)
private fun SpatialViewContent.quadWithMaterial(
    name: String,
    center: Vector3,
    sizeM: Float,
    material: UnlitMaterial,
): ModelEntity? =
    runCatching {
        val half = sizeM / 2f
        val positions =
            listOf(
                Vector3(-half, -half, 0f),
                Vector3(half, -half, 0f),
                Vector3(half, half, 0f),
                Vector3(-half, half, 0f),
            )
        val normals = List(4) { Vector3(0f, 0f, 1f) }
        val indices = listOf(0, 1, 2, 0, 2, 3)
        // 包围盒中心必须是**实体原点**（KB C77：盒心传错会让带旋转的实体整颗不画）
        val mesh =
            MeshResource.createWithMeshModel(
                MeshModel(positions, indices, normals),
                BoundingBox(Vector3.ZERO, Vector3(half, half, 0.001f)),
                name,
            )
        val entity = ModelEntity(mesh = mesh, material = material).apply { setName(name) }
        entity.components[TransformComponent::class.java]?.setPosition(center)
        addEntity(entity)
        val actual = entity.components[TransformComponent::class.java]?.position
        Log.i(TAG, "OCC-PROBE: $name center=$center actual=$actual")
        entity
    }
        .onFailure { Log.w(TAG, "OCC-PROBE: $name 建件失败 -> ${it.javaClass.simpleName}: ${it.message}") }
        .getOrNull()

/** 遮挡探针总开关。取证完改回 `false`，不要留在产品构建里。 */
const val COCKPIT_OCCLUSION_PROBE_ATTACHED: Boolean = false

private const val TAG = "ST-COCKPIT-OCC"

/** 每段时长（毫秒）：Stage 起画面要 10 s 以上，留 30 s 够截图与切换。 */
private const val PHASE_HOLD_MS = 30_000L

/** 起跑延迟（毫秒）：S1 平移探针 REST 25 s 之后才写平移，这里等 70 s 避免两台探针同屏。 */
private const val START_DELAY_MS = 70_000L

/** 横向偏移（米）：两套探针同时在场时错开，避免遮挡板压住推杆。负 = 玩家左手侧。 */
private const val SIDE_OFFSET_M = -0.45f

/** 遮挡板距离（米）。 */
private const val OCCLUDER_DISTANCE_M = 0.80f

/** 背景绿板距离（米）：在遮挡板后面，成立时其中心应被挖掉。 */
private const val BACKDROP_DISTANCE_M = 2.00f

/** 遮挡板边长（米）：0.8 m 处 0.6 m ≈ 41°，截图里是明确的方块。 */
private const val OCCLUDER_SIZE_M = 0.60f

/** 背景绿板边长（米）：比遮挡板大，边缘要在遮挡板之外可见（证明整块板没被颜色写死）。 */
private const val BACKDROP_SIZE_M = 1.20f
