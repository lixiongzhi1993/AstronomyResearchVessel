package com.spacetraveler.companion.adapter

import com.spacetraveler.platform.addRoomEntity
import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.animation.AnimationPlayConfig
import com.pico.spatial.core.ecs.animation.AnimationPlaybackController
import com.pico.spatial.core.ecs.animation.AnimationTransitionMode
import com.pico.spatial.core.ecs.resource.AnimationResource
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.companion.CompanionClip
import com.spacetraveler.companion.CompanionSpec
import com.spacetraveler.math.Vec3
import kotlin.math.cos
import kotlin.math.sin

/** 日志标签：与项目其它模块同一串（`adb logcat -s SpaceTraveler` 一次筛出）。 */
private const val TAG_COMPANION = "SpaceTraveler"

/**
 * **蜂鸟的实体层**：加载 GLB、摆位、播片段、显隐、销毁（本包唯一 import SDK 的地方之一）。
 *
 * ## 实体结构（与虚拟形象同一套"容器 + 模型"）
 *
 * ```
 * root（容器：位置 = 鸟身中心、绕 +Y 偏航、缩放恒 1）
 *  └── model（GLB 整机：只承载骨架 / 蒙皮 / 材质，不写位置与旋转）
 * ```
 *
 * ## 为什么不缩放
 *
 * 交付件已经是真实尺度（翼展 **0.132 m**，底面 `y = 0`）。放大就不是蜂鸟了，
 * 而是一个会飞的小 HUD —— 设计 §1 定过这条，所以这里**没有任何** `DISPLAY_SCALE`。
 *
 * ## 资源所有权
 *
 * 实体（骨架 / 贴图 / 材质 / 片段）由 `Entity.loadSuspend` 建、[dispose] 时 `destroy()`。
 * 动画资源属于实体，**不单独关**（否则实体销毁时二次释放，BUG-0091 的教训）。
 */
class HummingbirdRig private constructor(
    /** 容器实体：位置 / 偏航的唯一写者。 */
    private val root: Entity,
    /** GLB 整机：只读，不写。 */
    private val model: Entity,
    /** 骨架根（有的话优先往它身上播片段）。 */
    private val skeletonRoots: List<Entity>,
    /** 资产里实际存在的片段（键 = `animations[].name`）。 */
    private val clips: Map<String, AnimationResource>,
) {

    /** 当前是否可见（`false` = 还没就位 / 被收起）。 */
    var visible: Boolean = false
        private set

    /** 当前正在播的片段名（`null` = 还没播过）。 */
    var currentClipName: String? = null
        private set

    /** 当前写进控制器的播放速率（倍）。 */
    var playbackRate: Float = 1f
        private set

    /** 当前播放控制器（`null` = 片段缺失 / 播失败）。 */
    private var controller: AnimationPlaybackController? = null

    /** 资产里实际存在的片段名（给体检日志与 `bird status` 用）。 */
    val clipNames: List<String> = clips.keys.toList()

    /** 资产里没找到的、映射表却要用的片段（空 = 表与资产一致）。 */
    val missingClips: List<String> =
        CompanionClip.entries.map { it.clipName }.filterNot { it in clips }

    /** 上一次摆位的鸟身中心（米，内容空间）；气泡挂点要用。 */
    private var lastPositionM: Vec3 = Vec3.ZERO

    /** 上一次摆位的偏航（弧度，**不含**资产朝向补偿）。 */
    private var lastYawRadians: Float = 0f

    /**
     * 鸟头位置（米，内容空间）：气泡尖角钉在这里。
     *
     * 鸟根节点在**脚底**（资产底面 `y = 0`），所以头部 = 根 + 向上 [CompanionSpec.HEAD_UP_M]
     * + 沿朝向 [CompanionSpec.HEAD_FORWARD_M]。朝向按"资产喙朝 +Z、再补 180°"同一口径换算，
     * 与 [place] 写进四元数的那条路径一致（否则气泡会挂在鸟尾上）。
     */
    fun headM(): Vec3 {
        val yaw = lastYawRadians + CompanionSpec.MODEL_YAW_OFFSET_RADIANS
        // 绕 +Y 旋转：局部 +Z（喙）→ 世界 (sin yaw, 0, cos yaw)
        val forward = Vec3(sin(yaw), 0f, cos(yaw))
        return lastPositionM + Vec3.UP * CompanionSpec.HEAD_UP_M + forward * CompanionSpec.HEAD_FORWARD_M
    }

    /**
     * 鸟背位置（米，内容空间）：振翅嗡嗡声的音源挂点。
     *
     * 与 [headM] 同一套换算（同一偏航 + 同一资产朝向补偿），只是高度取 [CompanionSpec.BACK_UP_M]、
     * 沿前向取负值（[CompanionSpec.BACK_FORWARD_M] = -0.02 m，落在肩胛而非喙尖）。
     */
    fun backM(): Vec3 {
        val yaw = lastYawRadians + CompanionSpec.MODEL_YAW_OFFSET_RADIANS
        val forward = Vec3(sin(yaw), 0f, cos(yaw))
        return lastPositionM + Vec3.UP * CompanionSpec.BACK_UP_M + forward * CompanionSpec.BACK_FORWARD_M
    }

    /**
     * 摆到某一处。
     *
     * @param positionM 鸟身位置（米，Stage）
     * @param yawRadians 面向（弧度，**不含**资产朝向补偿；本方法内部补 180°）
     */
    fun place(positionM: Vec3, yawRadians: Float) {
        lastPositionM = positionM
        lastYawRadians = yawRadians
        val quaternion = yawQuaternion(yawRadians + CompanionSpec.MODEL_YAW_OFFSET_RADIANS)
        runCatching {
            transformOf(root)?.apply {
                setPosition(Vector3(positionM.x, positionM.y, positionM.z))
                setQuaternion(quaternion)
            }
        }.onFailure { Log.w(TAG_COMPANION, "BIRD: 摆位失败 -> ${it.message}") }
    }

    /**
     * 写一帧动作：片段变了就交叉淡入，速率**每帧都写**。
     *
     * 每帧写速率的原因：平台在 `playAnimation` 时会重建控制器，新控制器的速度是 1.0；
     * 只在换片段那一帧写，慢飞 / 急飞之间的速率差会在换挡后立刻消失。
     *
     * @param clip 想播的片段
     * @param rate 播放速率（倍）
     */
    fun play(clip: CompanionClip, rate: Float) {
        if (clip.clipName != currentClipName || controller == null) {
            playClip(clip)
        }
        playbackRate = rate
        runCatching { controller?.setSpeed(rate) }
            .onFailure { Log.w(TAG_COMPANION, "BIRD: 播放速率写入失败 -> ${it.message}") }
    }

    /**
     * 整机显隐（含所有子节点）。
     *
     * 只切"可见不可见"，不动位置：隐藏时也继续按行为推进位置，
     * 这样重新召唤时它是从"该在的地方"出现，而不是从旧位置弹出来。
     */
    fun setVisible(visible: Boolean) {
        if (this.visible == visible) return
        this.visible = visible
        setSubtreeVisible(root, visible)
    }

    /** 销毁实体（容器与模型一起；片段随实体释放）。 */
    fun dispose() {
        runCatching { root.destroy() }
            .onFailure { Log.w(TAG_COMPANION, "BIRD: 销毁失败 -> ${it.message}") }
    }

    /** 播一个片段（找不到就记一条警告，保持上一帧）。 */
    private fun playClip(clip: CompanionClip) {
        val resource = clips[clip.clipName]
        if (resource == null) {
            Log.w(TAG_COMPANION, "BIRD: 资产里没有片段「${clip.clipName}」，蜂鸟保持上一帧姿态")
            return
        }
        val target = skeletonRoots.firstOrNull() ?: model
        val config =
            AnimationPlayConfig(
                transitionDuration = CompanionSpec.CROSSFADE_SECONDS,
                transitionMode = AnimationTransitionMode.CROSSFADE,
            )
        controller =
            runCatching { target.playAnimation(resource, config) }
                .onFailure { Log.w(TAG_COMPANION, "BIRD: 片段播放失败（${clip.clipName}）-> ${it.message}") }
                .getOrNull()
        currentClipName = clip.clipName
        Log.i(TAG_COMPANION, "BIRD: 播放片段=${clip.clipName}（${clip.designName}）")
    }

    companion object {

        /**
         * 加载并装配（**初始不可见**）。
         *
         * 失败返回 `null` 并打日志：舱内照常能玩，只是看不到蜂鸟（降级而不是崩）。
         *
         * @param content 舱内场景内容容器
         */
        suspend fun load(content: SpatialViewContent): HummingbirdRig? {
            val model =
                runCatching { Entity.loadSuspend(CompanionSpec.ASSET_PATH) }
                    .onFailure {
                        Log.w(TAG_COMPANION, "BIRD: 资产加载失败（本场景不召唤蜂鸟）-> ${it.message}")
                    }
                    .getOrNull()
                    ?: return null
            return runCatching { build(content, model) }
                .onFailure {
                    Log.w(TAG_COMPANION, "BIRD: 装配失败 -> ${it.message}")
                    runCatching { model.destroy() }
                }
                .getOrNull()
        }

        /** 装配容器 + 枚举片段 + 体检日志。 */
        private fun build(content: SpatialViewContent, model: Entity): HummingbirdRig {
            model.setName("BirdModel")
            val root = Entity().apply { setName("BirdCompanion") }
            root.addChild(model)
            setSubtreeVisible(root, false)
            content.addRoomEntity(root)

            val skeletonRoots =
                runCatching { model.findSkeletonRootEntity(true).toList() }
                    .onFailure { Log.w(TAG_COMPANION, "BIRD: 骨骼根查找失败 -> ${it.message}") }
                    .getOrDefault(emptyList())
            val clips =
                runCatching {
                    (skeletonRoots.flatMap { it.getAnimationResources().toList() }
                        .ifEmpty { model.getAnimationResources().toList() })
                        .associateBy { it.getName() }
                }
                    .onFailure { Log.w(TAG_COMPANION, "BIRD: 片段枚举失败 -> ${it.message}") }
                    .getOrDefault(emptyMap())

            val rig = HummingbirdRig(root, model, skeletonRoots, clips)
            Log.i(
                TAG_COMPANION,
                "BIRD: 已加载 骨架根=${skeletonRoots.size} 片段=${clips.keys} " +
                    "缺片段=${rig.missingClips.ifEmpty { listOf("无") }}",
            )
            return rig
        }
    }
}

/** 绕 +Y 的偏航四元数（与 `avatar` 包同一口径：右手系，y 为虚部）。 */
private fun yawQuaternion(yawRadians: Float): Quat {
    val half = yawRadians * 0.5f
    return Quat(0f, sin(half), 0f, cos(half)).normalize()
}

/** 单实体的变换组件（拿不到返回 `null`）。 */
private fun transformOf(entity: Entity): TransformComponent? =
    runCatching { entity.components[TransformComponent::class.java] }.getOrNull()

/** 整棵子树显隐（深度 = 骨架层级，只在翻转时走）。 */
internal fun setSubtreeVisible(entity: Entity, visible: Boolean) {
    val pending = ArrayDeque<Entity>()
    pending.addLast(entity)
    while (pending.isNotEmpty()) {
        val current = pending.removeFirst()
        runCatching { current.components[ModelComponent::class.java]?.isVisible = visible }
        runCatching { current.getChildren().forEach { pending.addLast(it) } }
    }
}
