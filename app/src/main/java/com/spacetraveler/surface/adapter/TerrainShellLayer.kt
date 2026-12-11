package com.spacetraveler.surface.adapter

import android.util.Log
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.surface.TerrainHeightField
import com.spacetraveler.surface.TerrainShell

/**
 * **全球壳**（S 层）的实体与资源：一颗天体一份，挂在 `terrainRoot` 下。
 *
 * ## 为什么挂在 `terrainRoot` 下而不是自己算摆位
 *
 * 壳必须与近层在**同一个渲染空间**里，否则"近层叠在壳上"这件事从根上不成立：
 * `terrainRoot` 已经承担了「锚点位置 + 体固定系旋转 + 远带压缩 `1/k`」三件事
 * （[TerrainSurfaceRig.placeTerrainRoot]），壳只要写在**体固定系米**里就够了。
 *
 * 若把壳放在"天球压缩空间"（像球面代理那样摆在窗外 9 m 处），就会与近层分处两个空间：
 * 代理球会盖住所有近层块（它离眼更近且不写深度），而那正是"贴图贴在窗上"的老问题。
 *
 * ## 为什么半径乘 [TerrainShell.RADIUS_SCALE]
 *
 * 近层地形画在真实半径上；壳同半径时会在远处与近层同深度打架（`z-fighting`）。
 * 压到 0.999 之后壳的整面都落在近层之后，缺口处看到的仍是"比地面略低的世界"，
 * 而不是黑天 —— 这是本层存在的全部意义。
 *
 * ## 生命周期
 *
 * - 一颗天体一份：`bodySeed + level` 不变就不重建（`createWithMeshModel` 约 0.5 s/次）；
 * - 换天体只换内容（与槽位同一条纪律，见 `TerrainSlotLifetime`）；
 * - [release] 才关资源（换载体路径 / 拆场）；
 * - 隐藏 ≠ 释放：离开贴地带只 [hide]，回带同一颗天体时零成本再显。
 */
internal class TerrainShellLayer(private val parent: Entity) {

    /** 壳实体（`null` = 还没建）。 */
    private var entity: Entity? = null

    /** 壳网格资源（与 [entity] 同生共死）。 */
    private var mesh: MeshResource? = null

    /** 与 [entity] 共用的材质（不透明、写深度）。 */
    private var material: UnlitMaterial? = null

    /** 当前网格对应的天体种子与级别；`null` = 还没有网格。 */
    private var builtKey: Pair<Long, Int>? = null

    /** 网格是否已经可见（显隐是幂等的，这里只用来避免每帧写 ECS）。 */
    private var visible: Boolean = false

    /** 上一次摆位用的锚点方向与半径（浮点相等就跳过写 Transform，省掉每帧矩阵重建）。 */
    private var lastAnchor: DoubleVec3? = null
    private var lastRadiusM: Double = 0.0

    /** 壳是否已经建好并挂上（接管门用它判"球冠有没有东西兜底"）。 */
    val isReady: Boolean
        get() = entity != null && builtKey != null

    /**
     * 确保壳存在并挂好（幂等）。天体种子或级别变了才重建。
     *
     * @return `true` = 壳可用（本帧可以接管）；`false` = 建件失败（调用方应继续画代理）
     */
    fun ensure(
        field: TerrainHeightField,
        body: BodyScale,
        sunDirection: DoubleVec3,
        level: Int = TerrainShell.DEFAULT_LEVEL,
    ): Boolean {
        val key = body.seed to level
        if (builtKey == key && entity != null) return true
        release()
        val startedNanos = System.nanoTime()
        val built =
            runCatching { TerrainShell.build(field, body, sunDirection, level) }
                .onFailure { Log.w(TAG, "T3-SHELL: 网格生成失败 -> ${it.javaClass.simpleName}: ${it.message}") }
                .getOrNull() ?: return false
        val resource =
            runCatching { createTerrainShellResource(built) }
                .onFailure { Log.w(TAG, "T3-SHELL: 网格建件失败 -> ${it.javaClass.simpleName}: ${it.message}") }
                .getOrNull() ?: return false
        val shellMaterial =
            runCatching { createTerrainShellMaterial() }
                .onFailure { Log.w(TAG, "T3-SHELL: 材质创建失败 -> ${it.javaClass.simpleName}: ${it.message}") }
                .getOrNull()
        if (shellMaterial == null) {
            runCatching { resource.close() }
            return false
        }
        val created =
            runCatching { ModelEntity(mesh = resource, material = shellMaterial).apply { setName("TerrainShell") } }
                .onFailure { Log.w(TAG, "T3-SHELL: 实体创建失败 -> ${it.javaClass.simpleName}: ${it.message}") }
                .getOrNull()
        if (created == null) {
            runCatching { resource.close() }
            return false
        }
        // 壳是背景：默认可见（`preparing` 期间就要能挡住"代理已经淡出、近层还没上来"）
        created.components[ModelComponent::class.java]?.isVisible = true
        val attached =
            runCatching { parent.addChild(created) }
                .onFailure { Log.w(TAG, "T3-SHELL: 挂进 terrainRoot 失败 -> ${it.message}") }
                .isSuccess
        if (!attached) {
            runCatching { created.components[ModelComponent::class.java]?.isVisible = false }
            runCatching { resource.close() }
            return false
        }
        entity = created
        mesh = resource
        material = shellMaterial
        builtKey = key
        visible = true
        lastAnchor = null
        val elapsedMs = (System.nanoTime() - startedNanos) / 1_000_000.0
        Log.i(
            TAG,
            "T3-SHELL: ${built.describe()} 建件=${"%.1f".format(elapsedMs)}ms " +
                "天体=${body.describe()} 半径比例=${TerrainShell.RADIUS_SCALE}",
        )
        return true
    }

    /**
     * 按本帧锚点摆位（体固定系，米，相对锚点）。
     *
     * 位置 = 球心相对锚点的偏移 = `−anchorDirection × 半径`；
     * 缩放 = `半径 × RADIUS_SCALE`（网格是单位球）。
     *
     * @param anchorDirection 脚点方向（体固定系，径向向外，单位向量）
     * @param radiusM 天体平均半径（米）
     */
    fun place(anchorDirection: DoubleVec3, radiusM: Double) {
        val shell = entity ?: return
        val transform = shell.components[TransformComponent::class.java] ?: return
        if (lastAnchor == anchorDirection && lastRadiusM == radiusM) return
        lastAnchor = anchorDirection
        lastRadiusM = radiusM
        val center =
            Vector3(
                (-anchorDirection.x * radiusM).toFloat(),
                (-anchorDirection.y * radiusM).toFloat(),
                (-anchorDirection.z * radiusM).toFloat(),
            )
        transform.setPosition(center)
        val scale = (radiusM * TerrainShell.RADIUS_SCALE).toFloat()
        transform.setScaleVector(Vector3(scale, scale, scale))
    }

    /** 显隐（幂等；只在状态真的变化时写 ECS）。 */
    fun setVisible(visible: Boolean) {
        if (this.visible == visible) return
        val shell = entity ?: run {
            this.visible = visible
            return
        }
        this.visible = visible
        shell.components[ModelComponent::class.java]?.isVisible = visible
    }

    /** 一行读数（`SURFACE-LAYERS` / `T3-RIG` 用）。 */
    fun describe(): String =
        when {
            !isReady -> "壳=未建"
            visible -> "壳=可见"
            else -> "壳=隐藏"
        }

    /** 关闭资源并摘实体（幂等）。 */
    fun release() {
        entity?.let { shell ->
            runCatching { parent.removeChild(shell) }
                .onFailure { Log.w(TAG, "T3-SHELL: 摘除壳实体失败 -> ${it.message}") }
        }
        entity = null
        runCatching { mesh?.close() }
            .onFailure { Log.w(TAG, "T3-SHELL: 关闭壳网格失败 -> ${it.message}") }
        mesh = null
        material = null
        builtKey = null
        lastAnchor = null
        lastRadiusM = 0.0
        visible = false
    }

    private companion object {
        /** 日志标签（与全项目一致）。 */
        const val TAG = "SpaceTraveler"
    }
}
