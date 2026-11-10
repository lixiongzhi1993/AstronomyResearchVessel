package com.spacetraveler.navsphere.adapter

import android.util.Log
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.navsphere.ShipAnchorModelSpec

/**
 * 锚点模型的 **GLB 资源层**：加载、摆位、显隐、释放。
 *
 * ## 为什么不是"建一份 `MeshResource`"
 *
 * 模型带自己的 UV、贴图与 PBR 材质，转成本项目手搓的 `MeshModel` 会丢掉全部这些，
 * 只剩一张纯色壳。平台的 `Entity.load` 会把 glTF 的节点树、材质、贴图一起建好，
 * 所以这里返回的是**实体**而不是网格。
 *
 * ## 为什么必须异步
 *
 * `Entity.load` 是同步阻塞的（ADR-0014 §2.7）：解码 3 张贴图 + 5870 个三角形
 * 在模拟器上足以卡住一帧甚至触发输入超时。`loadSuspend` 是平台提供的异步路径，
 * 调用方放在主线程协程里即可（内部会切走再回来），不需要自己管线程。
 *
 * ## 层级与可见性
 *
 * glTF 的根节点**不一定**带 `ModelComponent`（网格常在子节点上），所以显隐 / 释放
 * 一律按整棵子树处理 —— 只写根节点的 `isVisible` 在部分资产上等于什么都没做。
 */
private const val TAG_SHIP_ANCHOR = "SpaceTraveler"

/**
 * 锚点模型在 APK assets 里的路径。
 *
 * 走 `asset://`（平台支持 `asset` / `file` 两种 scheme，见 `Entity.load(String)` 的分派）。
 * 文件是 `docs/resources/shipfly.glb` 的贴图降采样副本，来源与改动见
 * `app/src/main/assets/starship/SOURCE.md`。
 */
private const val SHIP_ANCHOR_ASSET = "asset://starship/shipfly.glb"

/**
 * 加载锚点模型。
 *
 * 失败时返回 `null` 并打一条日志：调用方的降级策略是"标定物不显示，导航球面照旧"
 * —— 球面线条与目标标记不依赖这个模型，不能因为一个装饰件让整层消失。
 *
 * @return 已建好的实体（**尚未**加进场景、**尚未**设置缩放与可见性）
 */
suspend fun loadShipAnchorModel(): Entity? =
    runCatching { Entity.loadSuspend(SHIP_ANCHOR_ASSET) }
        .onFailure { error ->
            Log.w(TAG_SHIP_ANCHOR, "NAV: 锚点模型加载失败（标定物不显示）-> ${error.message}")
        }
        .getOrNull()

/**
 * 把资产（全长 [ShipAnchorModelSpec.MODEL_LENGTH_M] 米）缩到设计尺寸。
 *
 * 只在加载完成时写一次：这是常量缩放，逐帧写只是白白多一次 ECS 写入，
 * 还会在平台侧把"变换未变"的判定打掉。
 */
fun Entity.applyShipAnchorScale() {
    val scale = ShipAnchorModelSpec.uniformScale()
    runCatching { transform()?.setScaleVector(Vector3(scale, scale, scale)) }
        .onFailure { Log.w(TAG_SHIP_ANCHOR, "NAV: 锚点模型缩放写入失败 -> ${it.message}") }
}

/**
 * 摆一帧的位姿：位置 = 球心（= 锚点位置），姿态 = `Δ * Ry(+90°)`。
 *
 * @param centerM 锚点位置（米，Stage 坐标）
 * @param attitude 已经过 [ShipAnchorModelSpec.attitudeFor] 修正的姿态
 */
fun Entity.applyShipAnchorPose(centerM: Vector3, attitude: Quat) {
    transform()?.let { transform ->
        transform.setPosition(centerM)
        transform.setQuaternion(attitude)
    }
}

/**
 * 整棵子树一起显隐。
 *
 * 遍历深度很小（这份资产只有根节点 + 一个网格节点），而且是"值变了才写"，
 * 只在本帧可见性翻转时走到这里，不进逐帧热路径。
 *
 * @param visible `true` = 显示，`false` = 隐藏（隐藏时也**不能抓**，见 `design/nav-sphere.md` §6）
 */
fun Entity.setSubtreeModelVisible(visible: Boolean) {
    val pending = ArrayDeque<Entity>()
    pending.addLast(this)
    while (pending.isNotEmpty()) {
        val current = pending.removeFirst()
        current.components[ModelComponent::class.java]?.isVisible = visible
        val children: Array<Entity> = current.getChildren()
        for (child in children) {
            pending.addLast(child)
        }
    }
}

/**
 * 释放加载出来的实体（含平台在加载时建的材质 / 贴图 / 网格）。
 *
 * `Entity.destroy()` 会连同子树一起销毁；外面再套一层 `runCatching`，
 * 因为重复释放或场景已拆时平台会抛异常，而释放路径不该影响收尾。
 */
fun Entity.releaseShipAnchorModel() {
    runCatching { destroy() }
        .onFailure { Log.w(TAG_SHIP_ANCHOR, "NAV: 锚点模型释放失败 -> ${it.message}") }
}

/** 指向实体变换组件；`null` = 平台没给（实体没建成）。 */
private fun Entity.transform(): TransformComponent? = components[TransformComponent::class.java]
