package com.spacetraveler.surface.adapter

import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.AssetBundle
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.Material
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.ShaderGraphMaterial
import com.pico.spatial.core.ecs.resource.TextureResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.debug.DebugSwitches
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.platform.toVector3
import com.spacetraveler.surface.ChunkMesh
import com.spacetraveler.surface.ShipLamp
import com.spacetraveler.surface.TerrainChunkKey
import com.spacetraveler.surface.gpu.HorizonUvBasis
import com.spacetraveler.surface.gpu.PaletteColor
import com.spacetraveler.surface.gpu.TerrainChunkShaderParams

/**
 * T3 真几何地形的**网格槽池**（`t3-terrain-implementation-plan.md` §5 的适配层一半）。
 *
 * ## 为什么必须先建满再替换
 *
 * 平台实测（S0，KB 06 §7.4）：`MeshResource.createWithMeshModel` 约 **0.5 s/次**，
 * 而 `replaceWithMeshModel` 换掉同样的顶点只需几毫秒。地形块进出是**每秒两次**的动作，
 * 每次进出都 `create` 会在`进带的一瞬间`卡住整整几秒 —— 所以会话内**只 replace 不 create**：
 * 槽位在装配期一次建满（可以放在加载动画 / 预热窗口里），之后只把新顶点换进旧槽位。
 *
 * ## 槽位与实体的关系
 *
 * 一个槽位 = 一份 `MeshResource` + 一个 [ModelEntity]。实体**永远指向同一份资源**，
 * 所以"换一块地形"不产生新实体、不改 ECS 树，只改这份资源的顶点。
 * 这正是 `TerrainStreamer` 的槽位契约（`在画 + 在飞 + 待传 + 上传中 + 空闲 = slotCapacity`）
 * 在适配层要兑现的东西：**槽位号就是池的下标**，两边不许各自编号。
 *
 * ## 为什么实体默认不可见
 *
 * 本池只负责**资源与槽位**。把一块地形摆到房间 / 宇宙世界的哪一处，
 * 要由 ENU→Stage 的 `terrainRoot` 变换决定（切片 D，`t3-terrain-implementation-plan.md` §6）；
 * 在那套变换定型之前让实体可见，只会让九块各自"块内相对坐标"的弧面片叠在原点，
 * 得到一片看不出对错的噪点。所以实体**默认隐藏**，由调用方在上传后显式
 * [place] + [show]（探针只验上传记账，不调这两个，行为与旧版一致）。
 *
 * ## 实体挂到哪
 *
 * 产品路径把实体挂在 `terrainRoot`（[parent]）下，于是"块内相对坐标"叠上
 * `terrainRoot` 的 ENU→Stage 变换后落在星球表面；探针传 `parent = null`，
 * 实体仍挂房间容器 [content]（不可见，挂哪都一样）。两者都只在装配期决定一次。
 *
 * ## 线程约定
 *
 * 非线程安全，只在**提交上传的那一个线程**上调用（组合根 / 探针的主线程）。
 * `replaceWithMeshModel` 是按顶点线性的主线程成本（S0：625 顶点约 9.29 ms），
 * 所以每帧只该换一块（`TerrainStreamer.maxUploadsPerTick` 已经这么限了）。
 *
 * @param content 房间侧容器：实体挂在它下面（[parent] 为 `null` 时的挂载点）
 * @param slotCapacity 槽位数。必须与 [com.spacetraveler.surface.TerrainStreamer.slotCapacity] 相同
 * @param parent 实体父节点；非 `null` 时实体挂在它下面（产品路径传 `terrainRoot`），
 *   `null` 时挂 [content]（探针路径）
 */
class TerrainMeshPool(
    private val content: SpatialViewContent,
    val slotCapacity: Int,
    private val parent: Entity? = null,
    /**
     * 片元着色器材质的 bundle 内全路径；`null` = 顶点色 `UnlitMaterial` 路径（默认）。
     *
     * 非 `null` 时每个槽位各加载一份 `ShaderGraphMaterial`（`terrainChunk.glsl`），
     * 上传后调用 [setShaderParams] 写入该槽位的锚点相对偏移等参数（切片 F1 的组合根开关）。
     */
    private val shaderMaterialPath: String? = null,
) {

    init {
        require(slotCapacity > 0) { "槽位总数必须 > 0，收到 $slotCapacity" }
    }

    /** 一个槽位：一份资源 + 一个实体 + 片元材质（可空）+ 当前装的是哪一块（`null` = 空槽）。 */
    private class Slot(
        val mesh: MeshResource,
        val entity: ModelEntity,
        val shader: ShaderGraphMaterial?,
        var key: TerrainChunkKey? = null,
        /** 当前这块是不是**海面块**（几何压在海平面上，见 `ChunkMesh.isSeaSurfaceBlock`）。 */
        var seaSurface: Boolean = false,
        /**
         * 当前这块的裙边顶点数（0 = 没开裙边）。
         *
         * 存下来只为一个判据：`describe()` 里能读出"产品路径到底有没有传 `skirt = true`"。
         * 裙边是纯几何 —— 关掉时画面只有在两环交界处出现一条天光细线，
         * 在 24 块的画面里几乎找不到，所以不能靠看。
         */
        var skirtVertexCount: Int = 0,
    )

    /** 已建好的槽位（下标 = 槽位号）。[prepare] 之前为空。 */
    private val slots = ArrayList<Slot>(slotCapacity)

    /** 顶点色路径下全部槽位共用的材质（`shaderMaterialPath == null` 时用）。 */
    private var material: UnlitMaterial? = null

    /**
     * 渐进建槽用的占位网格提供者（[beginPrepare] 登记，[pumpPrepare] 每建一个槽调一次）。
     *
     * 非空 = 正在装配（还没建满）。这是把「36 份 `createWithMeshModel` 一次同步做完」拆成
     * 「每帧一份」的装配期状态（BUG-0049 第 19 次：贴地带 `attach` 同步建 36 槽 ≈ 十几秒 → ANR）。
     */
    private var prepareModelProvider: (() -> MeshModel)? = null

    /** 建槽是否因材质 / 实体创建失败而终止（[pumpPrepare] 置位，[beginPrepare] 复位）。 */
    private var prepareFailed: Boolean = false

    /** 建件耗时（毫秒）：一次 `createWithMeshModel` 一个样本，只用于回执。 */
    private val createCostsMs = ArrayList<Double>(slotCapacity)

    /** 上传耗时（毫秒）：一次 `replaceWithMeshModel` 一个样本。 */
    private val uploadCostsMs = ArrayList<Double>()

    /** 上传失败的次数（资源坏了 / 槽位越界）。 */
    var uploadFailureCount: Int = 0
        private set

    /** 已经建好几个槽位。 */
    val readySlotCount: Int get() = slots.size

    /** 是否已建满全部槽位（= 可以开始 [upload]）。 */
    val isFull: Boolean get() = slots.size >= slotCapacity

    /**
     * 装上了片元着色器材质的槽位数。
     *
     * 少于 [readySlotCount] 时，剩下的槽位走顶点色 `UnlitMaterial` 退路 —— 于是**同一帧里
     * 会出现两种画法的地面**（着色器那片是 F2 细节，顶点色那片是 F1 之前的平滑色带）。
     * 2026-11-17 层归属取证时正是这个形态：窗内地面以平滑色带为主、只有一条细带是着色器色，
     * 光看画面会误判成"地形没画出来"。见 BUG-0123 §13。
     */
    val shaderSlotCount: Int get() = slots.count { it.shader != null }

    /** 当前装着块的槽位有几个。 */
    val occupiedSlotCount: Int get() = slots.count { it.key != null }

    /**
     * 当前压成**海面**的槽位数（几何在海平面上，见 `ChunkMesh.isSeaSurfaceBlock`）。
     *
     * 回执里必须有这个数：压平是"看不见的开关"—— 关掉时画面是天空色、打开时是水色，
     * 两者都能用"雾/光照调得不对"解释。只有这个计数能区分"没压平"与"压平了但水色不对"。
     */
    val seaSurfaceSlotCount: Int get() = slots.count { it.seaSurface }

    /**
     * 当前**在画且带裙边**的槽位数（分母是 [occupiedSlotCount]）。
     *
     * 判据用途：产品路径必须让每一块都带裙边（`skirt = true`）。只读 `ChunkMesh` 里那个字段
     * 证明不了接线 —— 所以计数取自**真正上传进槽位的那份网格**（[upload] 写入），
     * 且只数"此刻装着块"的槽位：空槽保留的是上一块的读数，会让人误以为在画的块比实际多。
     */
    val skirtSlotCount: Int get() = slots.count { it.key != null && it.skirtVertexCount > 0 }

    /** 建件耗时合计（毫秒）。 */
    val createTotalMs: Double get() = createCostsMs.sum()

    /** 建件里最慢的一次（毫秒）；没建过为 0。 */
    val createMaxMs: Double get() = createCostsMs.maxOrNull() ?: 0.0

    /** 上传次数。 */
    val uploadCount: Int get() = uploadCostsMs.size

    /** 上传平均耗时（毫秒）；没换过为 NaN。 */
    val uploadAverageMs: Double get() = if (uploadCostsMs.isEmpty()) Double.NaN else uploadCostsMs.average()

    /** 上传最慢的一次（毫秒）；没换过为 NaN。 */
    val uploadMaxMs: Double get() = uploadCostsMs.maxOrNull() ?: Double.NaN

    /** 某个槽位当前装着哪一块；空槽 / 越界为 `null`。 */
    fun keyOfSlot(slotIndex: Int): TerrainChunkKey? = slots.getOrNull(slotIndex)?.key

    /**
     * 某个槽位当前装的是不是**海面块**（几何压在海平面上，见 `ChunkMesh.isSeaSurfaceBlock`）。
     *
     * 消费者：地平线取样基的重写 —— 海面块的锚点是"方向 × 半径"，不是"方向 × (半径 + 海床高)"，
     * 两者在地球深海差 4.5 km，用错会让阴影取样基整块偏移。
     */
    fun isSeaSurfaceSlot(slotIndex: Int): Boolean = slots.getOrNull(slotIndex)?.seaSurface == true

    // ─── 地形自阴影：地平线图贴图 ────────────────────────────────────────────
    /**
     * 三张地平线图的贴图（`null` = 还没烘过）。
     *
     * 放在池子上而不是每个槽位上：这是**整片共用**的数据（一张图覆盖玩家周围 4 km），
     * 36 个槽位只是各持一份材质引用。新槽位建好、以及换图时都要重新绑，
     * 否则后建的槽位会一直采样占位图（全 0 ⇒ 没有阴影），表现为"远处的块没影子、
     * 走近了忽然有了"——这种形态难查，所以绑定入口只留 [bindHorizonTextures] 一个。
     */
    private var horizonTextures: List<TextureResource>? = null

    /** 当前绑着的地平线图贴图张数；0 = 没绑（画面无自阴影）。 */
    val boundHorizonTextureCount: Int get() = horizonTextures?.size ?: 0

    /**
     * 把三张地平线图绑到**全部槽位**的材质上（并记住，之后新建的槽位也会绑）。
     *
     * ## 为什么是 `setParameter("<图节点名>_file", TextureResource)`
     *
     * 贴图槽的公开入口只有泛型 `setParameter`（`setTextureParameter` 编译不过），
     * 名字是 `.usda` 里 image 节点的名字 + `_file`。回读不能当证据，只有画面能（KB 06 §4.0.10）。
     *
     * ## 降级
     *
     * 任何一张写失败都**不抛**：写不进去的槽位继续采样占位图（黑 = 无阴影），
     * 只会少一块地形的影子，不会变黑或闪。返回值只用于日志。
     *
     * @param textures 按方位顺序的 3 张图（方位 0–2 / 3–5 / 6–7）
     * @return 真正绑成功的（槽位数 × 贴图数）次数
     */
    fun bindHorizonTextures(textures: List<TextureResource>): Int {
        if (textures.size != HORIZON_TEXTURE_PARAMETERS.size) {
            Log.w(
                TAG,
                "T3-POOL: 地平线图贴图张数 ${textures.size} ≠ ${HORIZON_TEXTURE_PARAMETERS.size}，忽略",
            )
            return 0
        }
        val previous = horizonTextures
        horizonTextures = textures.toList()
        var bound = 0
        for (slot in slots) {
            bound += bindHorizonToMaterial(slot.shader, textures)
        }
        // 绑定完**新图之后**才关旧图：顺序反了会出现"材质还引用着已被释放的贴图"的一帧。
        // 关闭归池子管，因为池子才知道新槽位补绑的是哪一份（[bindHorizonToMaterial] 也会用到）。
        if (previous !== horizonTextures) closeHorizonTextures(previous)
        return bound
    }

    /**
     * 释放一组地平线图贴图（同一张图可能被三个槽位共用，先 `distinct` 再关）。
     *
     * ## 为什么必须显式关
     *
     * `TextureResource` 在 `com.pico.spatial.runtime` 的**独立内存池**里，应用堆 GC 管不到
     * （KB C30）。每 512 m 重烘一次 = 3 张 512² ARGB ≈ 3 MB/次，走一小时就把池子吃满，
     * 之后 `TextureResource.create` 会以 NO_MEMORY 崩掉 —— 而且重启应用不一定立刻恢复。
     */
    private fun closeHorizonTextures(textures: List<TextureResource>?) {
        textures?.distinct()?.forEach { texture ->
            runCatching { texture.close() }
                .onFailure { Log.w(TAG, "T3-POOL: 关闭地平线图贴图失败 -> ${it.message}") }
        }
    }

    /** 把 [textures] 绑到一份材质上；返回"没抛异常"的张数（材质为 `null` 时 0）。 */
    private fun bindHorizonToMaterial(material: ShaderGraphMaterial?, textures: List<TextureResource>): Int {
        if (material == null) return 0
        var bound = 0
        for ((index, name) in HORIZON_TEXTURE_PARAMETERS.withIndex()) {
            // **这个 API 不给成功信号**：`setParameter(...)` 返回 `Unit`，名字对不上也不抛，
            // 所以这里的计数只代表"没抛异常"，**不能**当成"已绑进着色器槽"的证据。
            // 2026-11-19 B1 的教训：日志写"贴图写入=108 次"，画面却逐像素不变 ——
            // 判据只能来自画面（或着色器探针），不能来自这个计数（KB 06 §4.0.10 第 2 条）。
            runCatching { material.setParameter(name, textures[index]) }
                .onSuccess { bound++ }
                .onFailure {
                    Log.w(
                        TAG,
                        "T3-POOL: 地平线图 setParameter($name) 抛 -> ${it.javaClass.simpleName}: ${it.message}",
                    )
                }
        }
        return bound
    }

    // ─── 照片细节贴图（T4/T5，2026-11-29）────────────────────────────────────
    //
    // 与地平线图同一条通道（`setParameter("<image 节点名>_file", TextureResource)`），
    // 差别只有三处：地址模式 `periodic`（平铺）、跨 `GroundDetailTextures.TILE_M`（3.0 m），
    // 以及**整个进程只建一次**（地平线图每 512 m 重烘，细节图是常量资产）。
    //
    // T5 起多了一个「宏观层」节点（`DetailMacro`）：它绑的是**同一份**反照率贴图，
    // 只是 UV 尺度不同（`MACRO_TILE_M = 11.1 m`），所以只多一个 `_file` 参数、不多占显存。
    //
    // 为什么不在这里 `close()` 旧图：两张图是进程级常量（`GroundDetailTextures`），
    // 从头到尾只有一份实例；按地平线图那样"换一份关一份"的逻辑套过来，
    // 第二次绑同一份实例时会把它关掉（BUG-0084 同型）。

    /** 当前绑着的细节贴图（反照率 + 法线）；`null` = 只采样 `.usda` 里的中性灰占位。 */
    private var detailTextures: Pair<TextureResource, TextureResource>? = null

    /** 细节贴图是否已绑上（0 或 2）。 */
    val boundDetailTextureCount: Int get() = if (detailTextures != null) 2 else 0

    /**
     * 把细节贴图绑到**全部槽位**，并记住给之后新建的槽位补绑。
     *
     * 计数只表示"`setParameter` 没抛异常"，**不能**当成"已进着色器槽"的证据
     * （KB 06 §4.0.10 第 2 条：这个 API 不给成功信号）。判据只能来自画面。
     *
     * @return 没抛异常的写入次数（槽位数 × 2）
     */
    fun bindDetailTextures(albedo: TextureResource, normal: TextureResource): Int {
        val pair = albedo to normal
        detailTextures = pair
        var bound = 0
        for (slot in slots) bound += bindDetailToMaterial(slot.shader, pair)
        return bound
    }

    /** 把一对细节贴图绑到一份材质上；返回"没抛异常"的张数。 */
    private fun bindDetailToMaterial(material: ShaderGraphMaterial?, textures: Pair<TextureResource, TextureResource>): Int {
        if (material == null) return 0
        var bound = 0
        // 宏观层（`DetailMacro`）用的是**同一份**反照率贴图：它只是同一个文件在更粗尺度上的
        // 第二次取样，不额外占资产、也不额外占显存（平台按资源句柄复用）。
        val names = arrayOf(
            PARAMETER_DETAIL_ALBEDO_FILE,
            PARAMETER_DETAIL_NORMAL_FILE,
            PARAMETER_DETAIL_MACRO_FILE,
        )
        val resources = arrayOf(textures.first, textures.second, textures.first)
        for (index in names.indices) {
            runCatching { material.setParameter(names[index], resources[index]) }
                .onSuccess { bound++ }
                .onFailure {
                    Log.w(
                        TAG,
                        "T3-POOL: 细节贴图 setParameter(${names[index]}) 抛 -> ${it.javaClass.simpleName}: ${it.message}",
                    )
                }
        }
        return bound
    }

    /**
     * 写某一块的细节贴图取样：**两条轴 + 两个偏置**（4 个参数）。
     *
     * ## 为什么轴也要写
     *
     * 片元里 `Position` 是**块内相对坐标**（`TerrainChunkMeshBuilder` 用 `bodyPos − 块锚点`，
     * 所以局部轴 = 天体轴）。若把轴写死成 `(0.667, 0, 0)` / `(0, 0, 0.667)`：
     * 在天体上 ±X / ±Z 那几处，`dot(位置, 轴)` 沿地表的方向导数为 0 ⇒ 贴图在那个方向上被拉成
     * 无限长条纹。所以轴由 Kotlin 按**落点局部切平面**算一次（`DetailTextureFrame`），
     * 所有块共用同一组轴（各块自己的轴会让块边界上贴图转向、出现接缝）。
     *
     * 轴随**落点**变、不随玩家走变（类注释里的重掷判据）；每块上传时重写一遍只是省一条
     * "谁先谁后"的时序依赖 —— 4 个 float 的成本可以忽略。
     *
     * @param slotIndex 槽位号
     * @param eastScaledBody 贴图 U 轴 × (1/边长)：`east / GroundDetailTextures.TILE_M`（3.0 m）
     * @param northScaledBody 贴图 V 轴 × (1/边长)：`north / TILE_M`
     * @param biasU U 方向偏置（[0,1)，`fract(dot(块锚点, east) / TILE_M)`）
     * @param biasV V 方向偏置
     * @return `true` = 4 个参数都写成功
     */
    fun setDetailUv(
        slotIndex: Int,
        eastScaledBody: Vector3,
        northScaledBody: Vector3,
        biasU: Double,
        biasV: Double,
    ): Boolean {
        val shader = slots.getOrNull(slotIndex)?.shader ?: return false
        var ok = true
        runCatching { shader.setParameter(PARAMETER_TEX_DETAIL_EAST, eastScaledBody) }.onFailure {
            ok = false
            Log.w(TAG, "T3-POOL: setParameter($PARAMETER_TEX_DETAIL_EAST) 失败 -> ${it.javaClass.simpleName}: ${it.message}")
        }
        runCatching { shader.setParameter(PARAMETER_TEX_DETAIL_NORTH, northScaledBody) }.onFailure {
            ok = false
            Log.w(TAG, "T3-POOL: setParameter($PARAMETER_TEX_DETAIL_NORTH) 失败 -> ${it.javaClass.simpleName}: ${it.message}")
        }
        for ((name, value) in arrayOf(
            PARAMETER_TEX_DETAIL_BIAS_U to biasU.toFloat(),
            PARAMETER_TEX_DETAIL_BIAS_V to biasV.toFloat(),
        )) {
            runCatching { shader.setParameter(name, value) }.onFailure {
                ok = false
                Log.w(TAG, "T3-POOL: setParameter($name) 失败 -> ${it.javaClass.simpleName}: ${it.message}")
            }
        }
        return ok
    }

    /**
     * 写某一块的**宏观层**偏置（2 个 float）。
     *
     * 宏观层的两条轴由节点图从细节轴乘 `1/3.7` 得到（`TexMacroScaleU/V`），所以这里只写偏置。
     * 偏置必须按宏观边长（[GroundDetailTextures.MACRO_TILE_M]）单独算：共用细节层的偏置会让
     * 相邻块差出非整数格，出现直线接缝（宏观层波长 11 m，直线接缝比网格更容易被看见）。
     *
     * @param slotIndex 槽位号
     * @param biasU U 方向偏置（[0,1)，`fract(dot(块锚点, east) / 11.1)`）
     * @param biasV V 方向偏置
     * @return `true` = 两个参数都写成功
     */
    fun setDetailMacroUv(slotIndex: Int, biasU: Double, biasV: Double): Boolean {
        val shader = slots.getOrNull(slotIndex)?.shader ?: return false
        var ok = true
        for ((name, value) in arrayOf(
            PARAMETER_TEX_MACRO_BIAS_U to biasU.toFloat(),
            PARAMETER_TEX_MACRO_BIAS_V to biasV.toFloat(),
        )) {
            runCatching { shader.setParameter(name, value) }.onFailure {
                ok = false
                Log.w(TAG, "T3-POOL: setParameter($name) 失败 -> ${it.javaClass.simpleName}: ${it.message}")
            }
        }
        return ok
    }

    /**
     * 同步建满全部槽位（幂等：建过就直接返回 `true`）。
     *
     * 探针 / JVM 测试路径用：它们在自己的协程里跑，允许同步等建满。
     * **产品路径（主线程帧回调）禁止调这个** —— 36 次 `createWithMeshModel` 一次做完
     * 是十几秒的主线程阻塞（BUG-0049 第 19 次的根因），必须走 [beginPrepare] + [pumpPrepare]。
     *
     * 每份资源先用 [placeholderModel] 顶住，顶点数必须与真正的地形块一致 ——
     * `replaceWithMeshModel` 换的是同一份缓冲区的顶点，用 3 个顶点的占位符换 625 个
     * 会让"首个块上传"变成一次隐式重建，既慢又不代表稳态成本。
     *
     * @param placeholderModel 占位网格的提供者（必须是**同顶点数**的地形块模型）
     * @return `true` = 全部建好；`false` = 中途失败（已建的会留着重试，不必重新装配场景）
     */
    fun prepare(placeholderModel: () -> MeshModel): Boolean {
        if (slots.isNotEmpty()) return true
        if (!beginPrepare(placeholderModel)) return false
        // 不设时间预算（[Long.MAX_VALUE]）：探针路径就是要一次建满。
        while (slots.size < slotCapacity) {
            if (!pumpPrepare(maxCreateMs = Long.MAX_VALUE)) return false
        }
        return true
    }

    /**
     * 开始渐进装配：登记占位网格提供者、建共享材质，之后由 [pumpPrepare] 逐帧建槽。
     *
     * 幂等：已建满 / 已在装配都直接返回 `true`。这是产品路径在**主线程帧回调**里的入口：
     * 它只做两件便宜的事（建一份 `UnlitMaterial` + 存一个 lambda），贵的
     * `createWithMeshModel` 全部留在 [pumpPrepare] 里按帧摊。
     *
     * @param placeholderModel 占位网格的提供者（必须是**同顶点数**的地形块模型）
     * @return `true` = 已开始装配（或已建满 / 已在装配）；`false` = 共享材质创建失败
     */
    fun beginPrepare(placeholderModel: () -> MeshModel): Boolean {
        if (slots.isNotEmpty()) return true
        if (prepareModelProvider != null) return true
        // 顶点色路径共享一份 UnlitMaterial；片元路径每槽位各 load 一份 ShaderGraphMaterial。
        val sharedUnlit =
            if (shaderMaterialPath == null) {
                runCatching {
                    UnlitMaterial.create(BlendingMode.OPAQUE).apply {
                        // 顶点色就是最终颜色：基色必须白，否则会被乘暗（KB C56 同一条）
                        setBaseColor(Color4.WHITE)
                        setApplyToneMapping(false)
                        // 六个面片的绕向由 `TerrainChunkMeshBuilder` 逐块校正过，但探针不主张"正面"
                        // 这件事 —— 关掉剔除，省得把"背面被剔掉"误读成"没画出来"
                        setCullingMode(MaterialCullingMode.NONE)
                        setDepthTest(true)
                        setDepthWrite(true)
                        setOpacity(1f)
                    }
                }
                    .onFailure { Log.w(TAG, "T3-POOL: 材质创建失败 -> ${it.javaClass.simpleName}: ${it.message}") }
                    .getOrNull() ?: return false
            } else {
                null
            }
        material = sharedUnlit
        prepareModelProvider = placeholderModel
        prepareFailed = false
        createCostsMs.clear()
        return true
    }

    /**
     * 在时间预算内建若干槽位（至少 1 个），返回是否已全部建满。
     *
     * 时间闸门而不是计数闸门（BUG-0049 §7 教训 7）：模拟器只有 12–15 fps，"每帧一个"在
     * 低帧率下会变成"0.4 s 连做 5 次重活"。这里写死「至少建 1 个、超 [maxCreateMs] 就停」，
     * 保证单帧最坏 ≈ 一次 `createWithMeshModel`（实测约 0.5 s），不会越过 5 s 输入超时。
     *
     * @param maxCreateMs 本次最多花多少毫秒建槽；`0`/负数按 0 处理（仍至少建 1 个）
     * @return `true` = 全部建满（此后 [isFull] 恒真，可开始 [upload]）；`false` = 还在装配或已失败
     */
    fun pumpPrepare(maxCreateMs: Long = DEFAULT_MAX_CREATE_MS_PER_TICK): Boolean {
        val provider = prepareModelProvider ?: return isFull
        if (prepareFailed) return false
        // 时间预算换算成纳秒，并防溢出：`prepare()` 传 [Long.MAX_VALUE] 表示"不限预算"，
        // 此时预算夹成 Long.MAX_VALUE，"已耗时 < 预算"恒真 → 一直建到建满。
        val budgetNanos =
            maxCreateMs.coerceAtLeast(0L).let { ms ->
                if (ms >= Long.MAX_VALUE / NANOS_PER_MILLI) Long.MAX_VALUE else ms * NANOS_PER_MILLI
            }
        val startNanos = System.nanoTime()
        var builtThisPump = 0
        while (slots.size < slotCapacity) {
            val index = slots.size
            if (!buildOneSlot(index, provider())) {
                prepareFailed = true
                return false
            }
            builtThisPump++
            if (slots.size >= slotCapacity) break
            // 至少建 1 个，建到超预算就留给下一帧（时间闸门，见方法头注释）
            if (builtThisPump >= 1 && System.nanoTime() - startNanos >= budgetNanos) break
        }
        if (slots.size >= slotCapacity) {
            Log.i(
                TAG,
                "T3-POOL: 槽位建满 $slotCapacity 个 合计=%.1fms 均=%.1fms 最坏=%.1fms 挂载=%s 着色=%d/%d"
                    .format(
                        createTotalMs,
                        createCostsMs.average(),
                        createMaxMs,
                        if (parent != null) "terrainRoot" else "content",
                        shaderSlotCount,
                        slots.size,
                    ),
            )
            prepareModelProvider = null
            return true
        }
        return false
    }

    /**
     * 建一个槽位（[beginPrepare] 之后由 [pumpPrepare] / [prepare] 调）。
     *
     * 把「建资源 → load 片元材质 → 建实体 → 挂载」四步的失败路径各自归口：
     * 任何一步失败都会关掉刚建的资源再返回 `false`，不会留半成品。
     *
     * @param index 槽位号（= 当前 [slots].size，天然递增无重复）
     * @param model 占位网格模型（同顶点数的地形块）
     * @return `true` = 这个槽位建好并已挂载
     */
    private fun buildOneSlot(index: Int, model: MeshModel): Boolean {
        val start = System.nanoTime()
        val created =
            runCatching {
                MeshResource.createWithMeshModel(model, boundingBoxOf(model), "TerrainChunkSlot$index")
            }
                .onFailure { Log.w(TAG, "T3-POOL: 槽位 $index 建件失败 -> ${it.javaClass.simpleName}: ${it.message}") }
                .getOrNull() ?: return false
        createCostsMs += (System.nanoTime() - start) / 1_000_000.0
        // 片元路径每槽位一份材质：锚点相对偏移每块不同，共享一份会互相覆盖参数（F1）。
        val slotShader = shaderMaterialPath?.let { path -> loadShaderMaterial(path) }
        val entityMaterial: Material = slotShader ?: material ?: run {
            runCatching { created.close() }
            return false
        }
        val entity =
            runCatching { ModelEntity(mesh = created, material = entityMaterial).apply { setName("TerrainChunk$index") } }
                .onFailure { Log.w(TAG, "T3-POOL: 槽位 $index 实体创建失败 -> ${it.javaClass.simpleName}: ${it.message}") }
                .getOrNull()
        if (entity == null) {
            runCatching { created.close() }
            return false
        }
        entity.components[ModelComponent::class.java]?.isVisible = false
        // 产品路径挂 terrainRoot（[parent]）下，探针路径挂房间容器 —— 都只在装配期决定一次。
        // 局部变量而不是直接判 [parent]：`parent` 是类属性，Kotlin 不做 smart-cast。
        val attachParent = parent
        if (attachParent != null) {
            runCatching { attachParent.addChild(entity) }
                .onFailure { Log.w(TAG, "T3-POOL: 槽位 $index 挂进父节点失败 -> ${it.message}") }
        } else {
            runCatching { content.addEntity(entity) }
                .onFailure { Log.w(TAG, "T3-POOL: 槽位 $index 挂进容器失败 -> ${it.message}") }
        }
        slots += Slot(mesh = created, entity = entity, shader = slotShader)
        // 新槽位必须立刻补绑地平线图：`bindHorizonTextures` 只遍历当时已有的槽位，
        // 漏掉这一行就会出现"后建的块永远没有影子"（只在靠近后才看得出，很难查）。
        horizonTextures?.let { bindHorizonToMaterial(slotShader, it) }
        detailTextures?.let { bindDetailToMaterial(slotShader, it) }
        return true
    }

    /**
     * 把一块地形换进 [slotIndex]。
     *
     * @param slotIndex 槽位号（`0 until slotCapacity`），来自
     *   [com.spacetraveler.surface.TerrainChunkSlotTask.slotIndex]，**不要**自己另编一套
     * @param key 这块的地址（只用于记账与"哪块在哪槽"的排查）
     * @param chunk 网格数据（块内相对坐标；顶点色已烘好光照与雾）
     * @return `true` = 换成功；`false` = 失败（调用方应报 `onUploadFailed` 并让槽位进冷却）
     */
    fun upload(slotIndex: Int, key: TerrainChunkKey, chunk: ChunkMesh): Boolean {
        val slot = slots.getOrNull(slotIndex)
        if (slot == null) {
            uploadFailureCount++
            Log.w(TAG, "T3-POOL: 槽位 $slotIndex 越界（只有 ${slots.size} 个），${key.path()} 传不上去")
            return false
        }
        val model = chunkMeshModel(chunk)
        val start = System.nanoTime()
        val replaced = runCatching { slot.mesh.replaceWithMeshModel(model, boundingBoxOf(model)) }
        uploadCostsMs += (System.nanoTime() - start) / 1_000_000.0
        val ok = replaced.getOrNull() == true
        if (!ok) {
            uploadFailureCount++
            Log.w(
                TAG,
                "T3-POOL: 槽位 $slotIndex 上传失败 ${key.path()} -> " +
                    (replaced.exceptionOrNull()?.let { "${it.javaClass.simpleName}: ${it.message}" } ?: "replace 返回 false"),
            )
            return false
        }
        slot.key = key
        slot.seaSurface = chunk.isSeaSurfaceBlock
        slot.skirtVertexCount = chunk.skirtVertexCount
        return true
    }

    /**
     * 把一块地形的片元着色器参数写进 [slotIndex] 的槽位（片元路径专用）。
     *
     * 顶点色路径（`shaderMaterialPath == null`）下什么都不做：该槽位没有 shader 材质。
     * 参数里含「锚点相对偏移」这类每块不同的量，所以**每块上传后都要调**（F1）；
     * 组合根在上传 + [place] 之后调它，再 [show]。
     *
     * @param slotIndex 槽位号（与 [upload] 同一个来源）
     * @param params 着色器参数（纯数据；端口按 GLSL 形参顺序写入）
     * @return `true` = 全部写入；`false` = 失败（部分端口可能没写进去）
     */
    fun setShaderParams(slotIndex: Int, params: TerrainChunkShaderParams): Boolean {
        val slot = slots.getOrNull(slotIndex) ?: return false
        val shader = slot.shader ?: return false
        val palette = TerrainChunkShaderParams.padPalette(params.palette)
        val detailFrame = params.detailFrame
        val vectors = listOf(
            PARAMETER_SUN_DIR to params.sunDirectionBody.toVector3(),
            PARAMETER_ANCHOR_DIRECTION to params.anchorDirectionBody.toVector3(),
            PARAMETER_EYE_OFFSET to params.eyeOffsetFromAnchorBody.toVector3(),
            PARAMETER_PALETTE_0 to palette[0].toVector3(),
            PARAMETER_PALETTE_1 to palette[1].toVector3(),
            PARAMETER_PALETTE_2 to palette[2].toVector3(),
            PARAMETER_PALETTE_3 to palette[3].toVector3(),
            PARAMETER_PALETTE_4 to palette[4].toVector3(),
            PARAMETER_DETAIL_FINE_BASE to detailFrame.fineCellBase.toVector3(),
            PARAMETER_DETAIL_FINE_FRACTION to detailFrame.fineCellFraction.toVector3(),
            PARAMETER_DETAIL_COARSE_BASE to detailFrame.coarseCellBase.toVector3(),
            PARAMETER_DETAIL_COARSE_FRACTION to detailFrame.coarseCellFraction.toVector3(),
            PARAMETER_DAY_SKY to params.daySky.toVector3(),
            // 载具照明灯灯心（相对本块锚点）：与 `eyeOffsetFromAnchorBody` 同一框、同一精度约定。
            PARAMETER_SHIP_LAMP_OFFSET to params.lampOffsetFromAnchorBody.toVector3(),
        )
        val scalars = listOf(
            PARAMETER_ANCHOR_HEIGHT to params.anchorHeightM.toFloat(),
            PARAMETER_SEA_LEVEL_01 to params.seaLevel01.toFloat(),
            PARAMETER_AMPLITUDE to params.amplitudeM.toFloat(),
            PARAMETER_VIEW_DISTANCE to params.viewDistanceM.toFloat(),
            PARAMETER_HAS_ATMOSPHERE to (if (params.hasAtmosphere) 1f else 0f),
            // 干天体写 0 ⇒ 片元永远走陆地位（水面分支不含自阴影，见 BUG-0142）
            PARAMETER_HAS_LIQUID_WATER to (if (params.hasLiquidWater) 1f else 0f),
            PARAMETER_INV_TWO_RADIUS to params.invTwoRadiusM.toFloat(),
            PARAMETER_DETAIL_SEED to params.detailSeed.toFloat(),
            // 30 = 1 用顶点色里的真实反照率当底色，0 = 程序化色板。没真实反照率的天体
            // 必须写 0：顶点色路径的顶点色是"反照率 × 光照 × 雾"，被片元当底色用会双重着色。
            PARAMETER_USES_VERTEX_ALBEDO to (if (params.usesVertexAlbedo) 1f else 0f),
            // 近景视差倍率：产品路径写调试开关的当前值（默认 1.0）。每块上传时写，
            // 改倍率之后由 [setReliefDepthScale] 把已占用的槽位重写一遍。
            PARAMETER_RELIEF_DEPTH_SCALE to DebugSwitches.terrainReliefDepthScale,
            // 照片细节贴图（T4）：权重走调试开关（默认 1.0，`surface texture 0` 可逐位回退），
            // 均值走常量资产里的读数（`GroundDetailTextures.MEAN_LUMINANCE`）。
            PARAMETER_DETAIL_TEX_MIX to DebugSwitches.terrainDetailTextureMix,
            PARAMETER_DETAIL_TEX_MEAN to GroundDetailTextures.MEAN_LUMINANCE,
            // 宏观层强度（T5）：0 = 只剩细节层（与加宏观层之前逐位相同）。
            PARAMETER_DETAIL_MACRO_STRENGTH to DebugSwitches.terrainMacroStrength,
            // 载具照明灯：灯心随船逐帧变（见 [setShipLamp]），这里写"建块那一刻"的值。
            PARAMETER_SHIP_LAMP_GAIN to params.lampGain.toFloat(),
        )
        var allWritten = true
        for ((name, value) in vectors) {
            runCatching { shader.setParameter(name, value) }.onFailure {
                allWritten = false
                Log.w(TAG, "T3-POOL: setParameter($name, Vector3) 失败 -> ${it.javaClass.simpleName}: ${it.message}")
            }
        }
        for ((name, value) in scalars) {
            runCatching { shader.setParameter(name, value) }.onFailure {
                allWritten = false
                Log.w(TAG, "T3-POOL: setParameter($name, $value) 失败 -> ${it.javaClass.simpleName}: ${it.message}")
            }
        }
        val uv = params.horizonUv ?: return allWritten
        if (!setHorizonUv(slotIndex, uv)) allWritten = false
        return allWritten
    }

    /**
     * 只把**太阳方向**这一个端口重写到全部片元槽位（片元路径专用）。
     *
     * ## 为什么单独开一个入口（BUG-0169）
     *
     * 太阳方向是**外部光照场**，不是地形块的固有属性：它只进一个 uniform，几何 / 顶点色 /
     * 顶点法线都与它无关。旧实现在它变化时把整片池子 `close()` 了重建 36 块，代价是
     * 「贴地覆盖掉回飞行姿态约 5 s」。同一份推理在 [setHorizonUv] 已经用过一次
     * （"图换了"只改 4 个量），这里照同一条规矩：**只写变的那一个端口**。
     *
     * 顶点色路径（`shaderMaterialPath == null`）没有 shader 材质，返回 0 ——
     * 那条路径的光照是烘进顶点色的，改太阳必须重烘，由调用方决定（见
     * `TerrainSurfaceRig.bakesLightIntoVertexColor`）。
     *
     * @param sunDirection 指向主星的方向（天体坐标，单位向量）
     * @return 实际写入的槽位数（0 = 没有片元槽位 / 全部写失败）
     */
    fun setSunDirection(sunDirection: DoubleVec3): Int {
        val value = sunDirection.toVector3()
        var written = 0
        for (slot in slots) {
            val shader = slot.shader ?: continue
            runCatching { shader.setParameter(PARAMETER_SUN_DIR, value) }
                .onSuccess { written++ }
                .onFailure {
                    Log.w(TAG, "T3-POOL: setParameter($PARAMETER_SUN_DIR, Vector3) 失败 -> ${it.javaClass.simpleName}: ${it.message}")
                }
        }
        return written
    }

    /**
     * 只把**载具照明灯**的两个端口（灯心 + 增益）重写到全部片元槽位（2026-12-11）。
     *
     * ## 为什么灯心必须每帧能写
     *
     * `setShaderParams` 只在**建块 / 摆位**时调用，而已占用的块会被长期复用：
     * 悬停时一块地可以几秒不重建。灯心若跟着 `setShaderParams` 走，船一动灯就
     * 留在地面上一个**钉住的光斑**（实测形态：飞过去以后身后还亮一块）。
     * 所以灯心走本方法，由 `TerrainSurfaceRig` 按位移阈值节流重写。
     *
     * 与 [setSunDirection] 同一条分工：灯只进两个 uniform，几何 / 顶点色 / 法线都不变，
     * 所以改它**不重建、不重新上传**。
     *
     * @param offsets 每个槽位的灯心（**相对该槽位自己的块锚点**，米，天体坐标系）。
     *   槽位号 → 偏移；调用方负责只给已经在画的槽位
     * @param gain 增益（0 = 关灯）；会被夹到 `ShipLamp.MAX_GAIN`
     * @return 实际写入的槽位数（0 = 没有片元槽位 / 全部写失败）
     */
    fun setShipLamp(offsets: Map<Int, DoubleVec3>, gain: Double): Int {
        val clampedGain = ShipLamp.clampGain(gain.toFloat())
        var written = 0
        for ((slotIndex, offset) in offsets) {
            val shader = slots.getOrNull(slotIndex)?.shader ?: continue
            val value = offset.toVector3()
            runCatching {
                shader.setParameter(PARAMETER_SHIP_LAMP_OFFSET, value)
                shader.setParameter(PARAMETER_SHIP_LAMP_GAIN, clampedGain)
            }
                .onSuccess { written++ }
                .onFailure {
                    Log.w(
                        TAG,
                        "T3-POOL: setParameter($PARAMETER_SHIP_LAMP_OFFSET) 失败 -> " +
                            "${it.javaClass.simpleName}: ${it.message}",
                    )
                }
        }
        return written
    }

    /**
     * 只把**近景视差深度倍率**这一个端口重写到全部片元槽位（`surface relief <倍率>` 用）。
     *
     * 与 [setSunDirection] 同一条理由：倍率只进一个 uniform，几何 / 顶点色 / 法线都不变，
     * 所以改它**不重建、不重新上传**。写完之后下一帧就按新深度步进 —— 这正是
     * "同一机位扫深度"要的性质（跨构建 A/B 会连机位一起换掉，读数不可比，见 BUG-0220）。
     *
     * @param scale 深度倍率（0–2；0 = 位移与自阴影都早退，1 = `TC_RELIEF_DEPTH_M`）
     * @return 实际写入的槽位数（0 = 没有片元槽位 / 全部写失败）
     */
    fun setReliefDepthScale(scale: Float): Int {
        val value = scale.coerceIn(0f, 2f)
        var written = 0
        for (slot in slots) {
            val shader = slot.shader ?: continue
            runCatching { shader.setParameter(PARAMETER_RELIEF_DEPTH_SCALE, value) }
                .onSuccess { written++ }
                .onFailure {
                    Log.w(TAG, "T3-POOL: setParameter($PARAMETER_RELIEF_DEPTH_SCALE, $value) 失败 -> ${it.javaClass.simpleName}: ${it.message}")
                }
        }
        return written
    }

    /**
     * 只把照片细节贴图（T4）的**混合权重**重写到全部片元槽位（`surface texture <权重>` 用）。
     *
     * 与 [setReliefDepthScale] 同一条理由：权重只进一个 uniform，贴图与 UV 都不变，
     * 所以"有关 / 无贴图"可以在同一机位上只改这一个数做 A/B。
     *
     * @param weight 混合权重（0–1；0 = 片元里的细节贴图分支不进入 ⇒ 与 T4 之前同貌）
     * @return 实际写入的槽位数
     */
    fun setDetailTextureMix(weight: Float): Int {
        val value = weight.coerceIn(0f, 1f)
        var written = 0
        for (slot in slots) {
            val shader = slot.shader ?: continue
            runCatching { shader.setParameter(PARAMETER_DETAIL_TEX_MIX, value) }
                .onSuccess { written++ }
                .onFailure {
                    Log.w(TAG, "T3-POOL: setParameter($PARAMETER_DETAIL_TEX_MIX, $value) 失败 -> ${it.javaClass.simpleName}: ${it.message}")
                }
        }
        return written
    }

    /**
     * 只把照片细节贴图**宏观层**的强度重写到全部片元槽位（`surface macro <强度>` 用）。
     *
     * 与 [setDetailTextureMix] 同一动机：宏观层只进一个 uniform，贴图与 UV 都不变，
     * 所以"有没有宏观层"能在同一机位上只改这一个数做 A/B（BUG-0220 纪律）。
     *
     * @param strength 强度（0–1；0 = 片元里的宏观层分支不进入 ⇒ 与加它之前逐位相同）
     * @return 实际写入的槽位数
     */
    fun setDetailMacroStrength(strength: Float): Int {
        val value = strength.coerceIn(0f, 1f)
        var written = 0
        for (slot in slots) {
            val shader = slot.shader ?: continue
            runCatching { shader.setParameter(PARAMETER_DETAIL_MACRO_STRENGTH, value) }
                .onSuccess { written++ }
                .onFailure {
                    Log.w(TAG, "T3-POOL: setParameter($PARAMETER_DETAIL_MACRO_STRENGTH, $value) 失败 -> ${it.javaClass.simpleName}: ${it.message}")
                }
        }
        return written
    }

    /**
     * 只写地平线图的取样基（4 个量），不碰其它端口。
     *
     * 单独一个入口是为了「图换了」这一条路径：那时 36 个槽位的贴图参数已经写好、
     * 网格也没变，只有取样基失效。复用 [setShaderParams] 会连带重写 20 多个端口，
     * 既慢又给了"顺手改了别的参数"的机会。
     *
     * @param slotIndex 槽位号
     * @param basis 取样基（`null` = 不写，保留材质默认值）
     * @return `true` = 4 个量全部写入成功
     */
    fun setHorizonUv(slotIndex: Int, basis: HorizonUvBasis?): Boolean {
        if (basis == null) return true
        val shader = slots.getOrNull(slotIndex)?.shader ?: return false
        var allWritten = true
        // 取样基：两个点积的乘数进**节点输入**（不是 Custom Function 端口），
        // 加法偏移同样。为什么不做成端口：节点图要拿端口值当输入只能自引用自己的
        // Custom Function 输出，打包能不能过未知；节点输入是另一套独立参数
        // （`<节点名>_<输入名>`），KB 06 §4.0.11 已验可写。
        val uvVectors = listOf(
            PARAMETER_HORIZON_EAST_SCALED to basis.eastScaledBody.toVector3(),
            PARAMETER_HORIZON_NORTH_SCALED to basis.northScaledBody.toVector3(),
            // Custom Function 端口：片元用它把太阳方向投到这两条轴上求方位角。
            // 与上面两个 scaled 量**同一个方向**，这里一起写，不能只写一处
            // （只写一处会得到"UV 对、方位错"或反之，画面都只是阴影偏了一个角度）。
            PARAMETER_HORIZON_EAST_BODY to basis.eastBody.toVector3(),
            PARAMETER_HORIZON_NORTH_BODY to basis.northBody.toVector3(),
        )
        val uvScalars = listOf(
            PARAMETER_HORIZON_BIAS_U to basis.biasU.toFloat(),
            PARAMETER_HORIZON_BIAS_V to basis.biasV.toFloat(),
        )
        for ((name, value) in uvVectors) {
            runCatching { shader.setParameter(name, value) }.onFailure {
                allWritten = false
                Log.w(TAG, "T3-POOL: setParameter($name, Vector3) 失败 -> ${it.javaClass.simpleName}: ${it.message}")
            }
        }
        for ((name, value) in uvScalars) {
            runCatching { shader.setParameter(name, value) }.onFailure {
                allWritten = false
                Log.w(TAG, "T3-POOL: setParameter($name, $value) 失败 -> ${it.javaClass.simpleName}: ${it.message}")
            }
        }
        return allWritten
    }

    /** 从资产包加载片元着色器材质；失败返回 `null` 并记日志。 */
    private fun loadShaderMaterial(path: String): ShaderGraphMaterial? {
        val bundle = bundle() ?: return null
        return runCatching { ShaderGraphMaterial.loadFromAssetBundle(bundle, path) }
            .onFailure {
                Log.w(TAG, "T3-POOL: loadFromAssetBundle($path) 失败 -> ${it.javaClass.simpleName}: ${it.message}")
            }
            .getOrNull()
            // 层归属探针（2026-11-17，BUG-0123 §13）：地形块 24 块在画、上传 0 失败、
            // 片元输出纯洋红，窗内却一个洋红像素都没有。最省事的一个可疑点就是
            // **背面剔除**：`TerrainChunkMeshBuilder` 按块校正过绕向，但只剩"校正方向错了"
            // 这一种可能时，先关剔除把"烘出来的三角形是否朝向我们"与"朝向无关地画出来"分开。
            // 关掉剔除后洋红出现 ⇒ 绕向反了；仍不出现 ⇒ 不是剔除问题（查 Transform / 裁剪）。
            ?.apply { runCatching { setCullingMode(MaterialCullingMode.NONE) } }
    }

    /**
     * 归还装着 [key] 的槽位（找不到是安全的：可能本来就空着）。
     *
     * 只改记账与显隐，**不关资源** —— 槽位要留给下一块地形。
     * 无条件隐藏实体：产品路径下这块已经不在画面上（归还即出局），
     * 不再受"池子是不是产品可见"这个构造开关影响。
     */
    fun hide(key: TerrainChunkKey) {
        val slot = slots.firstOrNull { it.key == key } ?: return
        slot.key = null
        slot.seaSurface = false
        slot.entity.components[ModelComponent::class.java]?.isVisible = false
    }

    /**
     * 隐藏**全部**槽位并清空占用记账（不关资源）。
     *
     * 这是"离开贴地带 / 飞出这个行星系 / 进跃迁档"必须走的那一条：只清
     * [com.spacetraveler.surface.TerrainStreamer] 的记账是**不够**的 —— 槽位实体还挂在
     * `terrainRoot` 下、`ModelComponent.isVisible` 仍是 `true`，而 `terrainRoot` 停在
     * 窗心。船一进跃迁，这 36 块地面就跟着舱室一起飞（BUG-0127）。
     *
     * 槽位的 `key` 必须一起清：留着的话 [occupiedSlotCount] / [keyOfSlot] 会继续报"占用"，
     * 下一次进带时 [TerrainStreamer] 也会以为这些槽已经有人，排不出上传。
     *
     * @return 本次真正被隐藏的槽位数（`0` = 本来就没有可见槽位，调用方据此决定要不要打日志）
     */
    fun hideAll(): Int {
        var hidden = 0
        for (slot in slots) {
            val component = slot.entity.components[ModelComponent::class.java]
            if (component?.isVisible == true) hidden++
            component?.isVisible = false
            slot.key = null
            slot.seaSurface = false
        }
        return hidden
    }

    /**
     * 把 [slotIndex] 的实体摆到 [bodyOffsetM]（相对 `terrainRoot` 原点的**体固定系**偏移，米）。
     *
     * 产品路径上传成功后由调用方调：块内顶点是"块中心为原点"的体固定系偏移，
     * 块中心相对锚点的偏移由 [com.spacetraveler.surface.SurfaceFrame.toBodyOffset] 算好传进来。
     * 两者同一个系 + `terrainRoot.rotation = skyRotation` ⇒ 只旋转一次。
     * 探针不调它（实体不可见，位置无所谓）。
     *
     * @param slotIndex 槽位号（与 [upload] 同一个来源）
     * @param bodyOffsetM 体固定系偏移（米）；量级几公里以内，float 足够
     */
    fun place(slotIndex: Int, bodyOffsetM: DoubleVec3) {
        val slot = slots.getOrNull(slotIndex) ?: return
        val transform = slot.entity.components[TransformComponent::class.java] ?: return
        transform.setPosition(Vector3(bodyOffsetM.x.toFloat(), bodyOffsetM.y.toFloat(), bodyOffsetM.z.toFloat()))
    }

    /**
     * 显示 [slotIndex] 的实体（产品路径在上传 + [place] 之后调）。
     *
     * 探针不调它，实体保持隐藏 —— 与旧版 `visible = false` 的行为一致。
     */
    fun show(slotIndex: Int) {
        slots.getOrNull(slotIndex)?.entity?.components?.get(ModelComponent::class.java)?.isVisible = true
    }

    /**
     * 把**所有已占用**的槽位一次性显示出来（门外预装配翻牌用）。
     *
     * ## 为什么需要"全部一起显"
     *
     * 预装配期（`T3-PRELOAD`）我们把上传照常做、但**不上屏**：这样视距门一打开，
     * 屏幕上已经有 9 块以上的真几何，接管不用再等 12 s 的流送
     * （BUG-0160 根因 F-b 的剩余部分）。
     *
     * 上游一旦决定"现在开始画"，就必须把**已经装好的全部**在**同一帧**显出来——
     * 逐块显会让某一帧只有内环的一半，窗内出现"半张脸"（比不接管更难看）。
     * 同一帧显完，画面从 T2 窗面直接换成完整地形，只剩一次硬切（由交叉淡入处理）。
     *
     * @return 本次真正由"占用但隐藏"变成可见的槽位数（`0` = 本来就是可见的，无需翻牌）
     */
    fun showAllOccupied(): Int {
        var shown = 0
        for (slot in slots) {
            if (slot.key == null) continue
            val component = slot.entity.components[ModelComponent::class.java] ?: continue
            if (component.isVisible) continue
            component.isVisible = true
            shown++
        }
        return shown
    }

    /**
     * 隐藏**所有已占用**槽位，但**保留**占用记账（`key`）。
     *
     * ## 与 [hideAll] 的差别（必须分清，混用会毁掉预装配）
     *
     * [hideAll] 是"离开贴地带"的清场：可见性关掉 **且** 记账清空，槽位彻底归还。
     * 本方法只关可见性，`key` 原样留着 —— 下次 `showAllOccupied()` 能把它们原样显回来，
     * [TerrainStreamer] 也仍然认为这些块"在画"，不会重排队重建。
     *
     * 用错 [hideAll] 的后果：预装配期攒的 9–10 块记账被清空，而流式器侧还记着
     * `residentChunkCount = 9`，两边不一致 ⇒ 接管门误判、槽位永远排不出上传。
     *
     * @return 本次由可见变隐藏的槽位数
     */
    fun hideAllOccupied(): Int {
        var hidden = 0
        for (slot in slots) {
            if (slot.key == null) continue
            val component = slot.entity.components[ModelComponent::class.java] ?: continue
            if (!component.isVisible) continue
            component.isVisible = false
            hidden++
        }
        return hidden
    }

    /**
     * 真正处于**可见**状态的槽位数（读 `ModelComponent.isVisible`，不是流式器记账）。
     *
     * 为什么要单独有这个读数（BUG-0127 复现 #3，2026-11-26）：
     * `占用 / 在画 / 裙边` 全都是**记账**——撤所有权时记账能被清成 0，而 ECS 实体的
     * `isVisible` 仍可能是 true（`hideAll` 少扫一个槽、或某条退出路径根本没调到它）。
     * 用户报"起飞后带着地形飞"时，旧读数全显示干净，正是缺这一项。
     */
    val visibleSlotCount: Int
        get() = slots.count { slot ->
            slot.entity.components[ModelComponent::class.java]?.isVisible == true
        }

    /** 一行读数（回执与日志用）。`着色` = 装上着色器材质的槽位数 / 已建槽位数；`海面` = 压成海面的槽位数。 */
    fun describe(): String =
        "槽位=$slotCapacity/建件${slots.size} 占用=$occupiedSlotCount 可见=$visibleSlotCount " +
            "着色=$shaderSlotCount 海面=${slots.count { it.seaSurface }} 裙边=$skirtSlotCount " +
            "上传=$uploadCount 次 均=%.2fms 最坏=%.2fms 失败=$uploadFailureCount"
                .format(uploadAverageMs, uploadMaxMs)

    /** 释放全部资源与实体（幂等）。场景拆掉 / 探针结束时必须调：池子不在应用堆里（ADR-0009）。 */
    fun close() {
        val attachParent = parent
        for (slot in slots) {
            // 摘除路径与装配路径对称：挂 terrainRoot 用 removeChild，挂容器用 removeEntity
            if (attachParent != null) {
                runCatching { attachParent.removeChild(slot.entity) }
                    .onFailure { Log.w(TAG, "T3-POOL: 从父节点摘除失败 -> ${it.message}") }
            } else {
                runCatching { content.removeEntity(slot.entity) }
                    .onFailure { Log.w(TAG, "T3-POOL: 摘除实体失败 -> ${it.message}") }
            }
            runCatching { slot.mesh.close() }
                .onFailure { Log.w(TAG, "T3-POOL: 关闭网格失败 -> ${it.message}") }
            runCatching { slot.shader?.close() }
                .onFailure { Log.w(TAG, "T3-POOL: 关闭片元材质失败 -> ${it.message}") }
        }
        slots.clear()
        prepareModelProvider = null
        prepareFailed = false
        runCatching { material?.close() }
            .onFailure { Log.w(TAG, "T3-POOL: 关闭材质失败 -> ${it.message}") }
        material = null
        closeHorizonTextures(horizonTextures)
        horizonTextures = null
        Log.i(TAG, "T3-POOL: 已释放（上传 ${uploadCostsMs.size} 次的样本一并丢弃）")
    }

    private companion object {
        /** 日志标签（与全项目一致，`adb logcat -s SpaceTraveler` 一次筛出）。 */
        const val TAG = "SpaceTraveler"

        /**
         * [pumpPrepare] 每次建槽的时间预算（毫秒）。
         *
         * 一次 `createWithMeshModel` 实测约 0.5 s（KB 06 §7.4 / S0），所以 100 ms 的预算
         * 实际只会建 1 个槽（"至少建 1 个"保证进度）。36 个槽摊到约 36 帧，单帧最坏 ≈ 0.5 s，
         * 远离 5 s 输入派发超时（BUG-0049 第 19 次：一次建满 36 槽 ≈ 十几秒 → ANR）。
         * 这是**时间闸门**，不是计数闸门（BUG-0049 §7 教训 7：低帧率下"每帧一个"也会啃掉输入窗口）。
         */
        const val DEFAULT_MAX_CREATE_MS_PER_TICK: Long = 100L

        /** 毫秒 → 纳秒（[pumpPrepare] 的预算换算）。 */
        private const val NANOS_PER_MILLI: Long = 1_000_000L

        /**
         * `terrainChunk.glsl` 端口名（材质参数）。
         *
         * 顺序必须与 `terrainChunk.glsl` 的形参顺序、`TerrainChunkScene.usda` 的
         * `inputs:Default_N` 一致：`fragPos` / `normal` 是连线端口（不进参数表），
         * 参数从 `Default_2` 起（KB 06 §4.0.4 第 2 条）。写错一位不会报错，只会画错。
         */
        private const val PARAMETER_SUN_DIR = "CustomFunction_Default_2"
        private const val PARAMETER_ANCHOR_DIRECTION = "CustomFunction_Default_3"
        private const val PARAMETER_EYE_OFFSET = "CustomFunction_Default_4"
        private const val PARAMETER_PALETTE_0 = "CustomFunction_Default_5"
        private const val PARAMETER_PALETTE_1 = "CustomFunction_Default_6"
        private const val PARAMETER_PALETTE_2 = "CustomFunction_Default_7"
        private const val PARAMETER_PALETTE_3 = "CustomFunction_Default_8"
        private const val PARAMETER_PALETTE_4 = "CustomFunction_Default_9"
        private const val PARAMETER_ANCHOR_HEIGHT = "CustomFunction_Default_10"
        private const val PARAMETER_SEA_LEVEL_01 = "CustomFunction_Default_11"
        private const val PARAMETER_AMPLITUDE = "CustomFunction_Default_12"
        private const val PARAMETER_VIEW_DISTANCE = "CustomFunction_Default_13"
        private const val PARAMETER_HAS_ATMOSPHERE = "CustomFunction_Default_14"
        // ─── F2：细节端口（追加在 15 之后，顺序同 `terrainChunk.glsl` 形参）───
        private const val PARAMETER_INV_TWO_RADIUS = "CustomFunction_Default_15"
        private const val PARAMETER_DETAIL_FINE_BASE = "CustomFunction_Default_16"
        private const val PARAMETER_DETAIL_FINE_FRACTION = "CustomFunction_Default_17"
        private const val PARAMETER_DETAIL_COARSE_BASE = "CustomFunction_Default_18"
        private const val PARAMETER_DETAIL_COARSE_FRACTION = "CustomFunction_Default_19"
        private const val PARAMETER_DETAIL_SEED = "CustomFunction_Default_20"
        // ─── 2026-11-18：白昼天空色（按气候档覆写，写死地球蓝会把火星地面染成青绿）───
        private const val PARAMETER_DAY_SKY = "CustomFunction_Default_21"

        // ─── 2026-11-19：地形自阴影（地平线图）───────────────────────────────
        // 端口 23/24 = 地图的东/北轴（单位向量），片元用它算太阳方位角。
        private const val PARAMETER_HORIZON_EAST_BODY = "CustomFunction_Default_22"
        private const val PARAMETER_HORIZON_NORTH_BODY = "CustomFunction_Default_23"

        // ─── 2026-11-19：干天体开关（端口 28）。1 = 有液态水（可走水面分支），0 = 永远陆地。
        // 为什么需要：`heightM < 0` 只是"低于基准面"，火星基准面 −1667.9 m ⇒ 视场内
        // 全部被画成深水，而水面分支不含自阴影（BUG-0142）。排在端口 27 是因为
        // 24–26 被三张高度角图占用（连线端口，不进参数表）。
        private const val PARAMETER_HAS_LIQUID_WATER = "CustomFunction_Default_27"

        // ─── 2026-11-20：真实反照率途径（端口 30）。1 = 用顶点色当底色，0 = 程序化色板。
        // 排在 29 是因为 28 是顶点色的**连线端口**（`GeomColor` → Custom Function），
        // 不进参数表；写成 `Default_28` 会覆盖那条连线（KB 06 §4.0.4）。
        private const val PARAMETER_USES_VERTEX_ALBEDO = "CustomFunction_Default_29"

        // ─── 2026-11-29：近景视差（R1）的深度倍率（端口 31）。
        // 0 = 位移与自阴影都早退（与 `DEBUG_RELIEF_OFF == 1` 同一形态的基准帧），1 = 标准深度。
        // 为什么做成端口而不是编译期常量：跨构建 A/B 要重跑一次摆位，机位就会换掉
        // （同一构建连拍两张近景带均值 175.8 / 189.1），差值里混进了机位差；
        // 有了这个端口，`surface relief 0|0.5|1` 能在**同一机位**上扫深度。
        private const val PARAMETER_RELIEF_DEPTH_SCALE = "CustomFunction_Default_30"

        // ─── 2026-11-29：照片细节贴图（T4，端口 32/33/34/35）。
        // 32 = 混合权重（0–1，产品 1.0，调试 `surface texture <权重>`）；
        // 33/34 = 反照率 / 切线空间法线，连线端口（不进参数表）；
        // 35 = 反照率均值（把贴图归一化成"以 1.0 为中心的相对起伏"）。
        private const val PARAMETER_DETAIL_TEX_MIX = "CustomFunction_Default_31"
        private const val PARAMETER_DETAIL_TEX_MEAN = "CustomFunction_Default_34"
        // ─── 2026-11-29：细节贴图的**宏观层**（T5，端口 36）。
        // 同一张图按 3.7× 尺度再采一次（≈11 m 一格），专治 3 m 网格在 30 m 外的重复感。
        // 0 = 这一层不存在（与加它之前逐位相同），产品 0.55，调试 `surface macro <强度>`。
        private const val PARAMETER_DETAIL_MACRO_STRENGTH = "CustomFunction_Default_36"

        // ─── 2026-12-11：载具照明灯（端口 38/39）。
        // 38 = 灯心（相对**本块锚点**，米）：随船逐帧变，走 `setShipLamp` 节流重写；
        // 39 = 增益（0 = 关灯，产品 `ShipLamp.DEFAULT_GAIN`，调试 `surface lamp <增益>`）。
        // 排在 37 之后：37 是宏观层取样（连线端口，不进参数表）。
        private const val PARAMETER_SHIP_LAMP_OFFSET = "CustomFunction_Default_37"
        private const val PARAMETER_SHIP_LAMP_GAIN = "CustomFunction_Default_38"

        /** 两张细节贴图的参数名（= `.usda` 里 image 节点名 + `_file`）。 */
        private const val PARAMETER_DETAIL_ALBEDO_FILE = "DetailAlbedo_file"
        private const val PARAMETER_DETAIL_NORMAL_FILE = "DetailNormal_file"

        /** 宏观层的取样图（与 [PARAMETER_DETAIL_ALBEDO_FILE] 是同一个文件，只是 UV 尺度不同）。 */
        private const val PARAMETER_DETAIL_MACRO_FILE = "DetailMacro_file"

        /**
         * 细节贴图的**取样基**（未接线输入，名字 = 节点名 + `_` + 输入名）。
         *
         * `u = dot(fragPos, east / 3.0) + biasU`，v 同式。
         * 轴与偏置都**逐块写**：轴随落点切平面变（不随玩家移动变），偏置随块锚点变。
         * 与地平线图同一手法（KB 06 §4.0.11）。
         */
        private const val PARAMETER_TEX_DETAIL_EAST = "TexEastDot_in2"
        private const val PARAMETER_TEX_DETAIL_NORTH = "TexNorthDot_in2"
        private const val PARAMETER_TEX_DETAIL_BIAS_U = "TexEastU_in2"
        private const val PARAMETER_TEX_DETAIL_BIAS_V = "TexNorthV_in2"

        /**
         * 宏观层的**偏置**（轴在节点图里由细节轴 × `1/3.7` 得到，所以只有两个量要写）。
         *
         * `u = dot(fragPos, east / 11.1) + macroBiasU`；偏置必须是
         * `fract(dot(块锚点, east) / 11.1)` —— 若共用细节层的偏置，块与块之间会差出非整数格，
         * 在宏观尺度上表现为一条条直线接缝。
         */
        private const val PARAMETER_TEX_MACRO_BIAS_U = "TexMacroU_in2"
        private const val PARAMETER_TEX_MACRO_BIAS_V = "TexMacroV_in2"

        /**
         * 节点图的**未接线输入**（取样基），名字 = 节点名 + `_` + 输入名。
         *
         * 与上面的 `CustomFunction_Default_N` 是两套完全不同的命名：前者是 Custom Function
         * 的端口，这里是普通节点的输入端。KB 06 §4.0.11 实测可写，但**名字只能从打包产物的
         * `.parameterinfo` 里抄**（运行期 `getParameterNames()` 返回空数组）。
         *
         * 四个量对应 `u = dot(fragPos, eastScaled) + biasU`（v 同式），见 [HorizonUvBasis]。
         */
        private const val PARAMETER_HORIZON_EAST_SCALED = "EastDot_in2"
        private const val PARAMETER_HORIZON_NORTH_SCALED = "NorthDot_in2"
        private const val PARAMETER_HORIZON_BIAS_U = "EastU_in2"
        private const val PARAMETER_HORIZON_BIAS_V = "NorthV_in2"

        /** 三张贴图的参数名（= `.usda` 里 image 节点名 + `_file`），顺序 = 方位 0–2 / 3–5 / 6–7。 */
        private val HORIZON_TEXTURE_PARAMETERS =
            listOf("HorizonMapA_file", "HorizonMapB_file", "HorizonMapC_file")

        /** 随 APK 打包的资产包（`editor-asset` 模块产出）。 */
        private const val BUNDLE_URL = "asset://editor-asset.bundle"

        /** 资产包缓存：本进程只 `AssetBundle.load` 一次（每次 load 都要读盘，KB §4.0.3）。 */
        private var cachedBundle: AssetBundle? = null

        /** 取资产包（懒加载 + 进程内缓存）；拿不到返回 `null`。 */
        private fun bundle(): AssetBundle? {
            cachedBundle?.let { return it }
            val loaded =
                runCatching { AssetBundle.load(BUNDLE_URL) }
                    .onFailure {
                        Log.w(TAG, "T3-POOL: 加载 $BUNDLE_URL 失败 -> ${it.javaClass.simpleName}: ${it.message}")
                    }
                    .getOrNull() ?: return null
            cachedBundle = loaded
            return loaded
        }

        /** 包围盒余量：2% —— 只吸收浮点误差，不掩盖真实的尺寸算错。 */
        const val BOUNDING_MARGIN_SHARE = 0.02f

        /** 包围盒单轴最小半尺寸（米）：完全平的块会算出一个 0，平台不接受零厚度盒子。 */
        const val BOUNDING_MIN_HALF_EXTENT_M = 0.01f

        /**
         * 按顶点算包围盒。
         *
         * 必须**每块重算**：块内坐标以块中心为原点，不同块的真实尺寸不同
         * （19 m 的近环块与 4.9 km 的远环块差两个数量级）。写死一个常数迟早会小于真实尺寸，
         * 症状是"建件成功、画面里什么都没有"（视锥整件剔除，`DepthPrecisionChart` 同一坑）。
         */
        fun boundingBoxOf(model: MeshModel): BoundingBox {
            if (model.positions.isEmpty()) return BoundingBox(Vector3.ZERO, Vector3(1f, 1f, 1f))
            var minX = Float.MAX_VALUE
            var minY = Float.MAX_VALUE
            var minZ = Float.MAX_VALUE
            var maxX = -Float.MAX_VALUE
            var maxY = -Float.MAX_VALUE
            var maxZ = -Float.MAX_VALUE
            for (position in model.positions) {
                if (position.x < minX) minX = position.x
                if (position.y < minY) minY = position.y
                if (position.z < minZ) minZ = position.z
                if (position.x > maxX) maxX = position.x
                if (position.y > maxY) maxY = position.y
                if (position.z > maxZ) maxZ = position.z
            }
            val center = Vector3((minX + maxX) * 0.5f, (minY + maxY) * 0.5f, (minZ + maxZ) * 0.5f)
            val half =
                Vector3(
                    ((maxX - minX) * 0.5f * (1f + BOUNDING_MARGIN_SHARE)).coerceAtLeast(BOUNDING_MIN_HALF_EXTENT_M),
                    ((maxY - minY) * 0.5f * (1f + BOUNDING_MARGIN_SHARE)).coerceAtLeast(BOUNDING_MIN_HALF_EXTENT_M),
                    ((maxZ - minZ) * 0.5f * (1f + BOUNDING_MARGIN_SHARE)).coerceAtLeast(BOUNDING_MIN_HALF_EXTENT_M),
                )
            return BoundingBox(center, half)
        }
    }
}

/**
 * 把 [ChunkMesh] 的平铺数组转成平台模型（每顶点 3 个分量，顺序一一对应）。
 *
 * 放在文件级而不是池的私有方法里：装配槽位（占位网格）与换块（真几何）用的是**同一条**
 * 转换，各写一份迟早会漂（例如一边补了 alpha 通道、另一边没补）。
 *
 * @param chunk 地形块网格（块内相对坐标；顶点色已烘好光照与雾）
 * @return 可直接喂给 `MeshResource.createWithMeshModel` / `replaceWithMeshModel` 的模型
 */
internal fun chunkMeshModel(chunk: ChunkMesh): MeshModel {
    val vertexCount = chunk.vertexCount
    val positions = ArrayList<Vector3>(vertexCount)
    val normals = ArrayList<Vector3>(vertexCount)
    val colors = ArrayList<Color4>(vertexCount)
    for (vertex in 0 until vertexCount) {
        val base = vertex * ChunkMesh.VERTEX_COMPONENTS
        positions += Vector3(chunk.positionsM[base], chunk.positionsM[base + 1], chunk.positionsM[base + 2])
        normals += Vector3(chunk.normals[base], chunk.normals[base + 1], chunk.normals[base + 2])
        colors +=
            Color4(
                chunk.colors[base],
                chunk.colors[base + 1],
                chunk.colors[base + 2],
                // alpha 固定 1：地壳不透明，混合模式是 OPAQUE（顶点色只承载 rgb）
                1f,
            )
    }
    return MeshModel(
        positions = positions,
        triangleIndices = chunk.indices.toMutableList(),
        normals = normals,
        colors = colors,
    )
}

/** 色板一段 → 平台 `Vector3`（rgb 顺次填进 xyz）。 */
private fun PaletteColor.toVector3(): Vector3 =
    Vector3(red.toFloat(), green.toFloat(), blue.toFloat())
