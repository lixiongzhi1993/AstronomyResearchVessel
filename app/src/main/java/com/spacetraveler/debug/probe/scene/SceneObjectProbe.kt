package com.spacetraveler.debug.probe.scene

import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.spacetraveler.math.Vec3

/**
 * 把当前场景（`SpatialViewContent`）读成一份 [SceneObjectSnapshot]，供调试通道
 * `scene objects` / `scene objects log` 使用。
 *
 * ## 为什么要有这条探针
 *
 * 排查"画面上少了 / 多了什么东西"时，以前只能靠逐个模块的读数（`sky follow`、`starmap`、
 * `hologram`……）拼凑**自己知道的那几样**。这条探针反过来：先把容器里**实际存在**的
 * 实体按类别数一遍，再谈每类的状态。它回答的是"场景里到底有哪些物体、各多少个、
 * 分布在哪个方位"，而不是"我认为应该有什么"。
 *
 * ## 只读
 *
 * 只调 `getEntities` / `getChildren` / `getComponents` / `getPosition` / `isVisible`，
 * 不改任何组件、不建不删实体。任何一步抛异常都记一行日志并跳过那个实体
 * （实体可能正在被别的线程销毁），探针本身不允许把帧打断。
 *
 * ## 边界
 *
 * - 深度上限 [MAX_DEPTH]、实体上限 [MAX_ENTITY_COUNT]：星表点云 / 星尘这类图的实体可能成百上千，
 *   探针是取证工具，不该因为一次读数把帧时间吃掉。超限时在日志里写明截断。
 * - 只数**这个容器**里的实体。舷窗 Portal 里的"另一个世界"（`PortholeSpace` 的
 *   `universeWorldRoot`）同样挂在本容器上，所以会被数到；真正独立的世界（地表 Stage）
 *   有自己的宿主与容器，要用地表那边自己的读数。
 */
object SceneObjectProbe {

    /** 日志标签：与项目其它模块同一串（`adb logcat -s SpaceTraveler` 一次筛出）。 */
    private const val TAG = "SpaceTraveler"

    /** 递归深度上限：本项目最深的实体树是星图桌（根 → 屏 / 圈 / 点云 → 装饰），远小于这个值。 */
    private const val MAX_DEPTH = 16

    /** 一次探针最多数多少实体：超过就截断并记日志，避免把帧时间花在一次取证上。 */
    private const val MAX_ENTITY_COUNT = 4096

    /**
     * 读一份场景快照。
     *
     * @param content 场景内容容器；`null`（Stage 还没就绪）时返回 `null`
     * @param eyeM 眼位（米，Stage 坐标）：方位 / 仰角 / 最近距离以它为中心
     * @return 快照；容器为空或读取失败时 `null`
     */
    fun snapshot(content: SpatialViewContent?, eyeM: Vec3): SceneObjectSnapshot? {
        val container = content ?: return null
        val roots =
            try {
                container.entities?.toList().orEmpty()
            } catch (t: Throwable) {
                Log.w(TAG, "SCENE-PROBE: 读根实体失败 -> ${t.javaClass.simpleName}: ${t.message}")
                return null
            }
        val samples = ArrayList<SceneObjectSample>(roots.size)
        for (root in roots) collect(root, depth = 0, out = samples)
        if (samples.size >= MAX_ENTITY_COUNT) {
            Log.w(TAG, "SCENE-PROBE: 实体数达到上限 $MAX_ENTITY_COUNT，读数已截断")
        }
        return SceneObjectInventory.snapshot(rootCount = roots.size, samples = samples, eyeM = eyeM)
    }

    /**
     * 递归收集一个实体及其子孙。
     *
     * @param entity 当前实体
     * @param depth 当前深度（根 = 0）
     * @param out 采样输出（就地追加）
     */
    private fun collect(entity: Entity, depth: Int, out: MutableList<SceneObjectSample>) {
        if (out.size >= MAX_ENTITY_COUNT) return
        sampleOf(entity)?.let { out.add(it) }
        if (depth >= MAX_DEPTH) return
        val children =
            try {
                entity.getChildren()
            } catch (t: Throwable) {
                Log.w(TAG, "SCENE-PROBE: 读子实体失败 -> ${t.javaClass.simpleName}: ${t.message}")
                return
            }
        for (child in children) collect(child, depth + 1, out)
    }

    /**
     * 把一个实体读成采样。
     *
     * @param entity 目标实体
     * @return 采样；实体已失效（组件表读不出来）时 `null`，由调用方跳过
     */
    private fun sampleOf(entity: Entity): SceneObjectSample? =
        try {
            val components = entity.components ?: return null
            val names = components.mapTo(HashSet()) { it.javaClass.simpleName }
            val model = components.get(ModelComponent::class.java)
            val transform = components.get(TransformComponent::class.java)
            SceneObjectSample(
                name = entity.getName(),
                kind = SceneObjectInventory.classify(names),
                // 没有 ModelComponent 的实体没有可见性开关：它"看得见与否"取决于它的材质 / 资源，
                // 探针不去猜，按"没有开关 = 未被关掉"计。
                visible = model?.isVisible ?: true,
                positionM =
                    transform?.position?.let { position ->
                        Vec3(position.x, position.y, position.z)
                    },
            )
        } catch (t: Throwable) {
            Log.w(TAG, "SCENE-PROBE: 读实体失败 -> ${t.javaClass.simpleName}: ${t.message}")
            null
        }
}
