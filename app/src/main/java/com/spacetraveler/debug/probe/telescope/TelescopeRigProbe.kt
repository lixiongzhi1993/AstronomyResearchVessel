package com.spacetraveler.debug.probe.telescope

import android.util.Log
import com.pico.spatial.core.annotation.ExperimentalSpatialApi
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.sin

/**
 * S3 门控探针：**加载整机 GLB 之后，能不能按节点名拿到关节、写它的旋转能不能出画**。
 *
 * ## 要回答的问题
 *
 * 施工图 §2.3 的两条实现对法（路线 A：整机 + 按名取关节；路线 B：五份拆件自己拼）
 * 都依赖同一个前提：`Entity.loadSuspend` 加载出来的 **glTF 节点层级**会变成子实体，
 * 且写它们的 `TransformComponent` 会真的改变渲染姿态。
 *
 * - KB §7.5 记的是**蒙皮骨骼**（`findSkeletonRootEntity` 的子实体）写变换**不出画**；
 * - 望远镜整机是 `skins = 0` 的**纯节点层级**（施工图 §2.6 表），性质不同，
 *   所以不能直接套用那条结论 —— 必须单独验。
 *
 * ## 判据：**同机位时间 A/B**（不是两台并排比）
 *
 * 两台并排看形状差异没法归因（位置不同、透视不同）。所以只放**一台**、相机不动：
 *
 * | 阶段 | 时长 | 关节 |
 * | --- | --- | --- |
 * | REST | 前 [REST_HOLD_MS] ms | 全部**单位阵**（资产出厂姿态） |
 * | TURNED | 之后一直是 | `YawJoint` 35°、`PitchJoint` 40°、`ScreenArmJoint` 20°、`ScreenWristJoint` 30° |
 *
 * 判据：在 REST 与 TURNED 各截一帧，**同一块像素区域**出现差异 ⇒ 写变换出画。
 * 日志里 `TURNED` 那一行出现之前截的图属于 REST 段。
 *
 * @param content 场景内容容器（`initial` 里传入）
 * @param eyeWorldM 眼位（Stage 坐标，米）
 */
@OptIn(ExperimentalSpatialApi::class)
suspend fun runTelescopeRigProbe(content: SpatialViewContent, eyeWorldM: Vector3) {
    Log.i(TAG, "S3 门控：眼位=(${eyeWorldM.x}, ${eyeWorldM.y}, ${eyeWorldM.z})")

    val model =
        runCatching { Entity.loadSuspend(RIGGED_ASSET) }
            .onFailure { Log.w(TAG, "S3 门控：整机加载失败 -> ${it.javaClass.simpleName}: ${it.message}") }
            .getOrNull()
    if (model == null) {
        Log.w(TAG, "S3 门控：探针无法进行（整机没加载出来）")
        return
    }
    model.setName("TelescopeProbeRig")

    // 摆在眼位正前方、底座贴地：相机不动，整机在视野中央。
    val root = Entity().apply { setName("TelescopeProbeRoot") }
    root.addChild(model)
    runCatching {
        root.components[TransformComponent::class.java]
            ?.setPosition(Vector3(eyeWorldM.x, 0f, eyeWorldM.z - DISTANCE_M))
    }.onFailure { Log.w(TAG, "S3 门控：摆放失败 -> ${it.message}") }
    content.addEntity(root)

    logTree(model, "rest")

    // ---------- REST 段：不碰任何关节 ----------
    Log.i(TAG, "S3 门控：REST 段开始（${REST_HOLD_MS} ms，关节全部单位阵）")
    delay(REST_HOLD_MS)

    // ---------- TURNED 段：四个关节各转一个明显角度 ----------
    val yaw = writeJoint(model, "YawJoint", yawQuat(YAW_DEG))
    val pitch = writeJoint(model, "PitchJoint", axisQuat(Vector3(1f, 0f, 0f), PITCH_DEG))
    val arm = writeJoint(model, "ScreenArmJoint", axisQuat(ARM_AXIS, ARM_DEG))
    val wrist = writeJoint(model, "ScreenWristJoint", axisQuat(WRIST_AXIS, WRIST_DEG))
    Log.i(
        TAG,
        "S3 门控：TURNED 段开始 —— yaw=$yaw(${YAW_DEG}°) pitch=$pitch(${PITCH_DEG}°) " +
            "arm=$arm(${ARM_DEG}°) wrist=$wrist(${WRIST_DEG}°)",
    )
    if (!yaw || !pitch || !arm || !wrist) {
        Log.w(TAG, "S3 门控：有关节没写上（见上面的 W 日志），本次 A/B 不成立")
    }
    logTree(model, "turned")
    Log.i(TAG, "S3 门控：A/B 已就绪 —— 现在截图即 TURNED 段，与 REST 段同机位对比")
}

/**
 * 按名字找关节并写旋转。
 *
 * `findEntity` 是**整棵子树按名深搜**（PICO 文档 `manage-entity-hierarchies`），所以不用自己递归。
 *
 * @return 写入是否成功（找不到节点 / 没有 `TransformComponent` / 写抛异常都是 `false`）
 */
private fun writeJoint(root: Entity, name: String, rotation: Quat): Boolean {
    val node = runCatching { root.findEntity(name) }.getOrNull()
    if (node == null) {
        Log.w(TAG, "S3 门控：找不到节点 $name")
        return false
    }
    val transform = node.components[TransformComponent::class.java]
    if (transform == null) {
        Log.w(TAG, "S3 门控：节点 $name 没有 TransformComponent")
        return false
    }
    return runCatching { transform.setQuaternion(rotation); true }
        .onFailure { Log.w(TAG, "S3 门控：节点 $name 写旋转失败 -> ${it.message}") }
        .getOrDefault(false)
}

/** 把整棵子树的节点名 / 局部位置 / 子节点数打进日志（装配路线要靠它核对层级）。 */
private fun logTree(root: Entity, tag: String) {
    val stack = ArrayDeque<Pair<Entity, Int>>()
    stack.addLast(root to 0)
    var visited = 0
    while (stack.isNotEmpty() && visited < TREE_LOG_LIMIT) {
        val (entity, depth) = stack.removeLast()
        visited += 1
        val transform = entity.components[TransformComponent::class.java]
        val position = transform?.position
        val children = runCatching { entity.getChildrenCount() }.getOrDefault(0)
        Log.i(
            TAG,
            "S3 树[$tag] ${"  ".repeat(depth)}${entity.getName()} " +
                "pos=(${position?.x}, ${position?.y}, ${position?.z}) children=$children",
        )
        if (children > 0) {
            runCatching { entity.getChildren() }.getOrNull()?.forEach { child ->
                stack.addLast(child to depth + 1)
            }
        }
    }
    if (visited >= TREE_LOG_LIMIT) Log.w(TAG, "S3 树[$tag] 到上限 $TREE_LOG_LIMIT 个节点，已截断")
}

/** 绕 +Y 的偏航四元数：SDK 的 `Quat(axis, angle)` 构造器是 `internal`，只能自己写。 */
private fun yawQuat(degrees: Float): Quat {
    val half = Math.toRadians(degrees.toDouble()).toFloat() / 2f
    return Quat(0f, sin(half), 0f, cos(half)).normalize()
}

/**
 * 绕**任意单位轴**的旋转四元数 `q = (axis·sin(θ/2), cos(θ/2))`。
 *
 * 探针里显式取斜轴，是为了避免"只在正交轴上成立"的假阳性：
 * 真实握屏的 `qA` / `qW` 都是任意轴（施工图 §5.9.3）。
 */
private fun axisQuat(axis: Vector3, degrees: Float): Quat {
    val half = Math.toRadians(degrees.toDouble()).toFloat() / 2f
    val s = sin(half)
    return Quat(axis.x * s, axis.y * s, axis.z * s, cos(half)).normalize()
}

/** S3 门控探针总开关。取证完改回 `false`，不要留在产品构建里。 */
const val TELESCOPE_RIG_PROBE_ATTACHED: Boolean = false

private const val TAG = "ST-TELESCOPE-S3"

/** 整机资产（`asset://` 根 = `app/src/main/assets/`）。 */
private const val RIGGED_ASSET = "asset://telescope/telescope_rigged_v5.glb"

/** 离眼距离（米）：整机 1.6 m 高，1.7 m 外刚好占满竖直视野。 */
private const val DISTANCE_M = 1.7f

/** REST 段时长（毫秒）：Stage 起来要 10 s 以上，留 25 s 才来得及在 REST 段内截图。 */
private const val REST_HOLD_MS = 25_000L

/** TURNED 段方位角（度）：35° 明显，又不至于把屏幕转到看不见。 */
private const val YAW_DEG = 35f

/** TURNED 段俯仰角（度）：40° 朝上，仍在资产允许的 −50°…+70° 内。 */
private const val PITCH_DEG = 40f

/** TURNED 段连杆锥角（度）：取满行程 20°（施工图 §5.9.4 的出厂夹紧值）。 */
private const val ARM_DEG = 20f

/** TURNED 段腕角（度）：取满行程 30°。 */
private const val WRIST_DEG = 30f

/** 连杆的旋转轴：与静止方向 `u0` 垂直的一条斜轴（故意不用正交轴）。 */
private val ARM_AXIS = Vector3(0.5f, 0.0f, -0.866f).normalize()

/** 腕部的旋转轴：另一条斜轴。 */
private val WRIST_AXIS = Vector3(0.408f, 0.408f, 0.816f).normalize()

/** 树遍历日志上限：整机 9 个节点，给 32 足够，超了说明层级比预期深。 */
private const val TREE_LOG_LIMIT = 32
