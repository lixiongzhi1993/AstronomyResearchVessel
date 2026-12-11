package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.planet.BodyScale

/**
 * 槽位池预热用的**平地占位网格**（`landing-and-terrain.md` §6.5）。
 *
 * ## 为什么需要它
 *
 * 槽位池（36 / 64 个 `MeshResource` + 每槽材质）在旧路径上要等到"进入 T2 预装配带、
 * 拿到落点天体"之后才建。冷进程第一次建槽时，**平台侧第一次**
 * `MeshResource.createWithMeshModel` 与第一次 `ShaderGraphMaterial.load` 是秒级成本
 * （BUG-0349 §3.3：单帧 4.5–5.1 s；模拟器 `T3-POOL` 里最坏单槽 838 ms），
 * 而那一刻玩家已经在落地航段上，观感就是"贴地前卡死一下"。
 *
 * 槽位本身**不依赖天体**（BUG-0351：顶点数恒为 `(24+1)² + 4×24 = 721`，半径只改
 * `replaceWithMeshModel` 的位置载荷），所以可以提前建：只要给一份**同顶点数**的占位网格
 * 就能把平台侧那几笔首次成本挪到别处。本对象就是那份占位网格。
 *
 * ## 为什么是"零起伏"而不是"随便一个小网格"
 *
 * - 顶点数必须与真实块一致，否则第一次 `replaceWithMeshModel` 会因为缓冲区尺寸变化
 *   变成一次隐式重建 —— 那不是稳态成本，预热也就白做（`TerrainMeshPool.prepare` 的注释同一条）。
 * - 拓扑直接走 [TerrainChunkMeshBuilder.build]（同一条构建路径、同一份裙边规则），
 *   所以顶点 / 索引数与真实块逐位一致，**不存在"占位网格与真块形状漂移"**；
 *   这里只把起伏来源换成一个恒 0 的 [TerrainRelief]，625 次采样是纯算术，不做噪声。
 * - 占位网格**永远不会上屏**：槽位建出来就是 `isVisible = false`，第一次 `upload` 才会显示。
 *
 * 线程：纯 CPU、无 SDK 依赖，可在后台或主线程调用；建议进程内只建一次后复用。
 */
object TerrainSlotPlaceholder {

    /**
     * 恒 0 起伏的 [TerrainRelief]：占位网格只需要**形状**（顶点数 / 索引数），
     * 不需要任何地貌。`heightPerAmplitude` 返回 0 ⇒ 顶点落在平均球面上，采样成本可忽略。
     */
    private object FlatRelief : TerrainRelief {
        override fun heightPerAmplitude(
            x: Double,
            y: Double,
            z: Double,
            footprintM: Double,
        ): Double = 0.0

        override val id: String = "slot-placeholder-flat"

        override val label: String = "槽位占位（无起伏）"
    }

    /**
     * 占位块用的人造天体半径（米）。
     *
     * 只决定块边长，占位网格从不上屏；取地球量级便于读日志，也让 `chunkEdgeM` 落在
     * "真实地形块"的尺度附近（万一以后有人拿它做预算核对，数字不会离谱一个量级）。
     */
    const val PLACEHOLDER_RADIUS_M: Double = 6_371_000.0

    /** 占位块用的人造天体：半径只决定块边长，而占位网格从不上屏，取地球量级便于读日志。 */
    private val placeholderBody =
        BodyScale(
            radiusM = PLACEHOLDER_RADIUS_M,
            gravityG = 1.0,
            hasAtmosphere = false,
            seed = PLACEHOLDER_SEED,
        )

    /**
     * 高度场：振幅必须 > 0（[TerrainHeightField] 的构造约束），但 [FlatRelief]
     * 把比例全部乘成 0，所以实际高度恒为 0 m。
     */
    private val placeholderField =
        TerrainHeightField(
            bodySeed = PLACEHOLDER_SEED,
            amplitudeM = 1.0,
            relief = FlatRelief,
        )

    /**
     * 占位块地址：面 1（+Y 面中心附近）、级别 6（64×64 格），格取 0 ——
     * 与 [TerrainSurfaceRig] 原来的"占位子点"同一取舍：远离立方球 12 个角点。
     */
    private val placeholderKey =
        TerrainChunkKey(
            bodySeed = PLACEHOLDER_SEED,
            face = 1,
            level = 6,
            x = 0,
            y = 0,
        )

    /** 占位块的光照方向（+Y）：占位网格不上屏，取值只影响顶点色，不影响形状。 */
    private val placeholderSunDirection = DoubleVec3(0.0, 1.0, 0.0)

    /**
     * 生成一份占位块网格（顶点数以 [TerrainChunkMeshBuilder.GRID_QUADS] 为准，恒等于真实块）。
     *
     * @param vertexColorRole 与真实路径同一角色（片元路径 `PURE_ALBEDO` / 顶点色路径 `LIT_SURFACE`）；
     *   只影响顶点色内容，不影响顶点数与索引数
     * @return 可直接喂给 `chunkMeshModel` 的块网格（从未上屏）
     */
    fun chunk(vertexColorRole: TerrainChunkMeshBuilder.VertexColorRole): ChunkMesh =
        TerrainChunkMeshBuilder.build(
            key = placeholderKey,
            field = placeholderField,
            body = placeholderBody,
            sunDirection = placeholderSunDirection,
            // 与产品路径一致：真实块开裙边（625 → 721 顶点），占位必须同形
            skirt = true,
            vertexColorRole = vertexColorRole,
        )

    /** 占位块的种子（不进任何缓存键；只用于让 [TerrainChunkKey] 的约束成立）。 */
    private const val PLACEHOLDER_SEED: Long = 0L
}
