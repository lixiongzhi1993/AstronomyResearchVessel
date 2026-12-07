package com.spacetraveler.surface.adapter

import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.math.HorizontalPoint
import com.spacetraveler.surface.GroundShadow

/** 日志标签：与项目其它模块同一串（`adb logcat -s SpaceTraveler` 一次筛出）。 */
private const val TAG_GROUND_SHADOW = "SpaceTraveler"

/**
 * 影子盘隐藏时整棵子树挪到的高度（Stage Y，米）。
 *
 * 与 `HoloportIndicator` / `AvatarGroundGlow` 同一招：**不用 `ModelComponent.isVisible` 切换**，
 * 实测反复切 `isVisible` 后会不再恢复绘制（KB 06 §5 的已知坑）。
 */
private const val HIDDEN_Y_M = -60f

/**
 * 一块**贴地剪影影子**（`surface` 模块的适配层，唯一 import SDK 的地方）。
 *
 * ## 它画什么
 *
 * 一张铺在被投影物下方、逐顶点贴地的采样网格：顶点色 `RGB = 0`、`alpha = 浓度 × 覆盖度`，
 * `BlendingMode.TRANSPARENT` 混合后屏幕结果是 `地形 × (1 − α)` —— 纯压暗，
 * 不会像加法混合那样把地面提亮，也不会盖住地形纹理。
 *
 * 形状不是椭圆，而是 [GroundShadow.Shape] 给的**胶囊并集**：机身 + 翼展 + 尾部 /
 * 躯干 + 两腿，投影沿太阳方向偏置并按高度拉长。网格只负责"把形状铺到地面，
 * 逐点取真实高度"，不参与形状计算。
 *
 * ## 为什么是矩形采样网格而不是极坐标环带
 *
 * 环带只能表达"从中心看每方向一个半径"的星形轮廓，翼与翼之间、两条腿之间的**缺口**
 * 表达不了（那正是"看得出是谁的影子"的关键）。矩形网格每格独立取值，缺口自然为 0。
 * 代价是顶点数固定（[resolution]²）且矩形内大部分顶点 alpha 为 0 —— 透明顶点几乎无成本，
 * 而 `replaceWithMeshModel` 要求顶点数恒定，正好匹配。
 *
 * ## 写入纪律
 *
 * - 根实体位置每帧可写（廉价）；
 * - 顶点只在形状"看得出来变了"时重建（[GroundShadow.shapeAlmostEquals] + 浓度步长），
 *   船停在原地时几乎不重建；
 * - 顶点数固定，所以复用同一个 [MeshResource]。
 */
class GroundShadowDisc private constructor(
    /** 影子根（位置 = 覆盖矩形中心；只要还活着就每帧写）。 */
    private val root: Entity,
    private val mesh: MeshResource,
    private val material: UnlitMaterial,
    /** 每边的采样点数（顶点总数 = resolution²，建好之后不再变）。 */
    private val resolution: Int,
    /** 实体名（日志 / `scene objects` 里用来分辨是哪一块）。 */
    private val name: String,
) {

    /** 当前是否在画（`false` = 挪到隐藏位）。 */
    var isVisible: Boolean = false
        private set

    /**
     * 调试用"探针色"：`true` 时顶点 RGB 写成品红（1, 0, 1）。
     *
     * 用途只有一个：当"开关影子整帧 0 像素差"时，把**几何是否被光栅化**与
     * "黑色压在深色地面上看不见"两件事分开。产品恒 `false`。
     */
    var probeTint: Boolean = false
        private set

    /** 上次重建时的形状；`null` = 还没建过。 */
    private var lastShape: GroundShadow.Shape? = null

    /**
     * 推进一帧。
     *
     * @param shape 这一帧应有的影子形状；`null` = 不画（太阳在地平线下 / 输入退化）
     * @param strength 整体系数（0–2，调试通道用；产品恒 1）。乘在 [GroundShadow.Shape.opacity] 上
     * @param groundYAt 一点的接触面高度（米，Stage）；返回 `null` = 解析不出地形（本帧隐藏）
     */
    fun tick(
        shape: GroundShadow.Shape?,
        strength: Float,
        groundYAt: (HorizontalPoint) -> Double?,
    ) {
        if (shape == null) {
            hide()
            return
        }
        val center = HorizontalPoint((shape.minXM + shape.maxXM) * 0.5, (shape.minZM + shape.maxZM) * 0.5)
        val centerY = groundYAt(center)
        if (centerY == null || !centerY.isFinite()) {
            hide()
            return
        }
        val effective = (shape.opacity * strength).coerceIn(0f, 1f)
        if (effective <= MIN_VISIBLE_OPACITY) {
            hide()
            return
        }
        transformOf(root)?.setPosition(Vector3(center.xM.toFloat(), centerY.toFloat(), center.zM.toFloat()))

        val shaped = shape.copy(opacity = effective)
        if (!isVisible || shouldRebuild(shaped)) {
            rebuild(shaped, centerY, groundYAt)
        }
        isVisible = true
    }

    /** 立刻隐藏（太阳下山 / 解析不到地形 / 释放前）。幂等。 */
    fun hide() {
        if (!isVisible) return
        transformOf(root)?.setPosition(Vector3(0f, HIDDEN_Y_M, 0f))
        isVisible = false
        lastShape = null
    }

    /**
     * 切换探针色并立刻按当前形状重建（取证用）。
     *
     * @param probe `true` = 品红实色，`false` = 正常的透明黑
     */
    fun setProbeTint(probe: Boolean) {
        if (probeTint == probe) return
        probeTint = probe
        lastShape = null // 强制下一次 tick 重建
        Log.i(TAG_GROUND_SHADOW, "GROUND-SHADOW: $name 探针色=${if (probe) "品红" else "正常"}")
    }

    /** 释放：实体、材质、网格一起还回池子（GPU 资源不在应用堆上，KB C30）。 */
    fun close() {
        runCatching { root.destroy() }
            .onFailure { Log.w(TAG_GROUND_SHADOW, "GROUND-SHADOW: 影子实体销毁失败 -> ${it.message}") }
        runCatching { material.close() }
            .onFailure { Log.w(TAG_GROUND_SHADOW, "GROUND-SHADOW: 影子材质释放失败 -> ${it.message}") }
        runCatching { mesh.close() }
            .onFailure { Log.w(TAG_GROUND_SHADOW, "GROUND-SHADOW: 影子网格释放失败 -> ${it.message}") }
        isVisible = false
    }

    /**
     * 形状变化是否值得重建顶点。
     *
     * 阈值都取"画面上看不出来"的量级：0.25 m 位移 ≈ 几个网格、0.02 不透明度 ≈ 5 个灰阶。
     * 人偶以 1.6 m/s 走时约每 0.16 s 重建一次；船停着时不重建。
     */
    private fun shouldRebuild(next: GroundShadow.Shape): Boolean {
        val previous = lastShape ?: return true
        return !GroundShadow.shapeAlmostEquals(previous, next, REBUILD_STEP_M, REBUILD_OPACITY_STEP)
    }

    /**
     * 按当前形状重建顶点色 / 顶点 Y。
     *
     * 顶点在**根实体的局部系**里：XZ 是相对覆盖矩形中心的偏移（米，Stage 轴向），
     * Y 是"该点的地面 − 中心地面 + 抬高量"。
     *
     * 采样在**Stage 轴向**的矩形上做，不跟着长轴旋转：覆盖度函数本身就吃 Stage 坐标，
     * 旋转一层的只会让边界更难对齐。
     */
    private fun rebuild(
        shape: GroundShadow.Shape,
        centerY: Double,
        groundYAt: (HorizontalPoint) -> Double?,
    ) {
        val centerX = (shape.minXM + shape.maxXM) * 0.5
        val centerZ = (shape.minZM + shape.maxZM) * 0.5
        val spanX = (shape.maxXM - shape.minXM).coerceAtLeast(MIN_SPAN_M)
        val spanZ = (shape.maxZM - shape.minZM).coerceAtLeast(MIN_SPAN_M)

        val positions = ArrayList<Vector3>(resolution * resolution)
        val normals = ArrayList<Vector3>(resolution * resolution)
        val colors = ArrayList<Color4>(resolution * resolution)

        for (row in 0 until resolution) {
            // 0 → 1 铺满覆盖矩形；resolution 个点 ⇒ 步长 span / (resolution − 1)
            val v = row.toDouble() / (resolution - 1)
            val stageZ = centerZ - spanZ * 0.5 + spanZ * v
            for (column in 0 until resolution) {
                val u = column.toDouble() / (resolution - 1)
                val stageX = centerX - spanX * 0.5 + spanX * u
                val point = HorizontalPoint(stageX, stageZ)
                val groundY = groundYAt(point)?.takeIf { it.isFinite() } ?: centerY
                val localY = (groundY - centerY).toFloat() + GroundShadow.GROUND_OFFSET_M
                positions.add(Vector3((stageX - centerX).toFloat(), localY, (stageZ - centerZ).toFloat()))
                // Unlit 不读法线；给一个朝上的占位值，保持 MeshModel 的三组数组齐长
                normals.add(Vector3.UP)
                val coverage = GroundShadow.coverageAt(shape, stageX, stageZ)
                val alpha = shape.opacity * coverage
                if (probeTint) {
                    colors.add(Color4(1f, 0f, 1f, coverage.coerceAtLeast(PROBE_MIN_ALPHA)))
                } else {
                    colors.add(Color4(0f, 0f, 0f, alpha))
                }
            }
        }

        val model =
            MeshModel(
                positions = positions,
                triangleIndices = gridIndices(resolution).toMutableList(),
                normals = normals,
                colors = colors,
            )
        val halfX = (spanX * 0.5).toFloat() + SHADOW_BOUNDS_MARGIN_M
        val halfZ = (spanZ * 0.5).toFloat() + SHADOW_BOUNDS_MARGIN_M
        val halfY = SHADOW_BOUNDS_Y_M
        runCatching {
                mesh.replaceWithMeshModel(
                    model,
                    // 参数是「**中心 + 半尺寸**」，不是 min/max（BUG-0164 踩过一次：
                    // 盒心传成 (−r,−r,−r) 时几何会被判到视锥外，整块零像素）。
                    // 盒心必须落在实体原点：网格顶点本来就是相对原点的偏移。
                    BoundingBox(Vector3.ZERO, Vector3(halfX, halfY, halfZ)),
                )
            }
            .onFailure {
                Log.w(TAG_GROUND_SHADOW, "GROUND-SHADOW: $name 顶点重建失败 -> ${it.message}")
            }
        lastShape = shape
    }

    companion object {

        /**
         * 建一块影子盘并挂进场景。
         *
         * 失败只降级（地上没有这块影子，其它照常）：比"没有地形"轻得多。
         *
         * @param content 地表场景的内容容器
         * @param name 实体名（日志 / `scene objects` 里用来分辨是哪一块）
         * @param resolution 每边采样点数（顶点总数 = resolution²，建好后不变）
         * @return 建好时返回 rig；平台拒绝建网格 / 材质时返回 `null`
         */
        fun create(content: SpatialViewContent, name: String, resolution: Int): GroundShadowDisc? {
            val side = resolution.coerceIn(MIN_RESOLUTION, MAX_RESOLUTION)
            val mesh = buildPlaceholderMesh(name, side) ?: return null
            val material =
                UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
                    setBaseColor(Color4.WHITE)
                    // **必须显式写 1**：`TRANSPARENT` 材质的材质级不透明度不写会按平台默认走，
                    // 与云穹顶 / 星点 / 球面代理一致地显式置 1；真正的逐顶点浓度在顶点 alpha 里。
                    setOpacity(1f)
                    // 贴地薄片从任何角度看都该在
                    setCullingMode(MaterialCullingMode.NONE)
                    // 它是"一层压暗"：不写深度，**也不读深度**。
                    //
                    // 读深度会把影子的绝大部分咬掉（2026-11-29 实测，同机位 A/B）：
                    // - 开 `setDepthTest(true)`：只有脚下小人影出现，飞船那块整片消失，
                    //   像素差包围盒只到 `y=1617..2063`（画面底部一条）；
                    // - 关掉：两块都在，差 `11.77%` 且 **100% 是变暗、零变亮**。
                    // 原因：影子是逐顶点采样地面高度的四边形网格，格距 1.5 m 的船影在起伏地形上
                    // 会被弦切到地表以下。贴地 decal 的标准做法就是关深度测试，
                    // 代价是"山脊挡在影子前面"这种极少见的构图下影子会画在山脊上。
                    setDepthWrite(false)
                    setDepthTest(false)
                    // 不参与色调映射：影子是"地形的乘性衰减"，再映射一次会让暗部发灰
                    setApplyToneMapping(false)
                }
            val root =
                Entity().apply {
                    setName(name)
                    transformOf(this)?.setPosition(Vector3(0f, HIDDEN_Y_M, 0f))
                }
            val model =
                ModelEntity(mesh = mesh, material = material).apply {
                    setName("${name}Mesh")
                    transformOf(this)?.setPosition(Vector3.ZERO)
                }
            root.addChild(model)
            content.addEntity(root)
            Log.i(
                TAG_GROUND_SHADOW,
                "GROUND-SHADOW: $name 已建 采样=${side}×$side 顶点=${side * side}（透明黑、不写深度）",
            )
            return GroundShadowDisc(
                root = root,
                mesh = mesh,
                material = material,
                resolution = side,
                name = name,
            )
        }

        /**
         * 初始网格：顶点数与 [rebuild] 一致、alpha 全 0、Y 只留抬高的平面片。
         *
         * 为什么一开始就建满顶点：`replaceWithMeshModel` 要求顶点数固定；
         * 且第一次 `tick` 会立刻把覆盖度写进去，不需要"从退化三角形长出来"。
         */
        private fun buildPlaceholderMesh(name: String, resolution: Int): MeshResource? {
            val positions = ArrayList<Vector3>(resolution * resolution)
            val normals = ArrayList<Vector3>(resolution * resolution)
            val colors = ArrayList<Color4>(resolution * resolution)
            for (row in 0 until resolution) {
                val v = row.toFloat() / (resolution - 1)
                for (column in 0 until resolution) {
                    val u = column.toFloat() / (resolution - 1)
                    positions.add(Vector3(u * 2f - 1f, GroundShadow.GROUND_OFFSET_M, v * 2f - 1f))
                    normals.add(Vector3.UP)
                    colors.add(Color4(0f, 0f, 0f, 0f))
                }
            }
            val model =
                MeshModel(
                    positions = positions,
                    triangleIndices = gridIndices(resolution).toMutableList(),
                    normals = normals,
                    colors = colors,
                )
            return runCatching {
                    MeshResource.createWithMeshModel(
                        model,
                        // `BoundingBox(中心, 半尺寸)`：影盘围绕实体原点，盒心给 ZERO。
                        BoundingBox(Vector3.ZERO, Vector3(1f, 1f, 1f)),
                        name,
                    )
                }
                .onFailure { Log.w(TAG_GROUND_SHADOW, "GROUND-SHADOW: $name 网格创建失败 -> ${it.message}") }
                .getOrNull()
        }

        /**
         * 矩形网格的三角形索引（`resolution × resolution` 顶点，行主序）。
         *
         * 材质已关背面剔除，所以绕序不影响可见性；这里仍按"从 +Y 看逆时针"排，
         * 便于以后换成 `OPAQUE` 调试。
         */
        private fun gridIndices(resolution: Int): IntArray {
            val indices = ArrayList<Int>((resolution - 1) * (resolution - 1) * 6)
            for (row in 0 until resolution - 1) {
                for (column in 0 until resolution - 1) {
                    val topLeft = row * resolution + column
                    val topRight = topLeft + 1
                    val bottomLeft = topLeft + resolution
                    val bottomRight = bottomLeft + 1
                    indices.add(topLeft)
                    indices.add(bottomLeft)
                    indices.add(bottomRight)
                    indices.add(topLeft)
                    indices.add(bottomRight)
                    indices.add(topRight)
                }
            }
            return indices.toIntArray()
        }

        /** 采样点数下限：再低连两条腿都分不开。 */
        private const val MIN_RESOLUTION = 8

        /**
         * 采样点数上限：26×26 = 676 顶点，`replaceWithMeshModel` 约 7.8 ms/次
         * （按 KB 06 §7.4.1 的 11.5 ms/千顶点外推），按现有节流足够。
         */
        private const val MAX_RESOLUTION = 26

        /** 覆盖矩形的最小边长（米）：退化成 0 时采样点会全挤在一条线上。 */
        private const val MIN_SPAN_M = 0.1

        /** 包围盒水平余量（米）：与贴地采样误差同量级。 */
        private const val SHADOW_BOUNDS_MARGIN_M = 0.5f

        /** 包围盒竖直半高（米）：贴地起伏一般不超过它。 */
        private const val SHADOW_BOUNDS_Y_M = 4f

        /** alpha 低于它就整块隐藏：几乎看不见，留着只是每帧一次顶点重建。 */
        private const val MIN_VISIBLE_OPACITY = 0.01f

        /** 中心位移阈值（米）：0.25 m 在 30 m 长影子上不到 1%，看不出来。 */
        private const val REBUILD_STEP_M = 0.25

        /** 浓度变化阈值：0.02 ≈ 5 个 8 bit 灰阶，A/B 截图能分辨，稳态不重建。 */
        private const val REBUILD_OPACITY_STEP = 0.02f

        /** 探针色下的最低 alpha：即使是轮廓外的格子也留一点色，用来判读"网格铺到哪"。 */
        private const val PROBE_MIN_ALPHA = 0.06f
    }
}

/** 取实体变换组件；`null` = 平台没给（实体没建成）。 */
private fun transformOf(entity: Entity): TransformComponent? =
    entity.components[TransformComponent::class.java]
