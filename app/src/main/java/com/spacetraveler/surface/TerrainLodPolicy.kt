package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import kotlin.math.ceil
import kotlin.math.ln
import kotlin.math.max

/**
 * 一环（同一级别的一批块）的计划，交给流式调度去生成 / 上传。
 *
 * @param level 本环的四叉树级别
 * @param chunkEdgeM 块边长（米）
 * @param vertexSpacingM 顶点间距（米 / 顶点）——判"近处够不够密"用
 * @param chunks 本环要显示的块（中心块 + 四周邻块）
 */
data class TerrainRingPlan(
    val level: Int,
    val chunkEdgeM: Double,
    val vertexSpacingM: Double,
    val chunks: List<TerrainChunkKey>,
) {
    /** 一行读数，用于 `T3-` 日志。 */
    fun describe(): String =
        "环 L$level 块边长=${"%.1f".format(chunkEdgeM)}m 顶点间距=${"%.2f".format(vertexSpacingM)}m " +
            "块数=${chunks.size}"
}

/**
 * 一环的块按"看得见的先建"排出来的名次（`t3-terrain-implementation-plan.md` §5 解法二）。
 *
 * @param key 块地址
 * @param ringIndex 它属于第几环（0 = 最近）
 * @param viewAngleRad 块中心方向与本帧注视方向的夹角（弧度，0 = 正对视轴）
 */
data class RankedTerrainChunk(
    val key: TerrainChunkKey,
    val ringIndex: Int,
    val viewAngleRad: Double,
)

/**
 * T3 真几何地形的**环带与级别选择**（纯逻辑，不 import SDK，`landing-and-terrain.md` §5.3 / §6.3）。
 *
 * ## 它回答什么
 *
 * 给定"脚下方向 + 离地高度"，选出"该显示哪几块、每块什么级别"。
 * 三条规则都来自设计文档，不要在这里加策略分支：
 *
 * 1. **最近一档按离地高度定**：顶点间距 ≤ `max(1 m, 高度/8)`。
 *    9 m 悬停 ⇒ 间距 ≤ 1.1 m ⇒ 地球上是 L19（19 m 块 / 24 格 = 0.8 m）；
 *    305 m 巡航 ⇒ 间距 ≤ 38 m ⇒ L11（4.9 km 块 / 24 格 = 205 m）。和 §5.3 的表对得上。
 * 2. **每往外一环粗 2 级**（块边长 ×4）：环 0 用 L，环 1 用 L−2……
 *    这样各环的"块数 × 顶点数"大致同量级，不会出现某一环吃掉全部预算。
 * 3. **每环 3×3 块**（中心 + 8 邻）：同屏总块数 = 9 × [RING_COUNT]，
 *    与 §5.3 的"8 环 × 9 块 = 72 块"同一个形状；首片先取 3–4 环，环数由槽位数定。
 *
 * ## 为什么级别要按 `R` 等比而不是写死级别表
 *
 * 块边长 = `R × (π/2) / 2^level`，所以"同一张级别表对所有天体成立"的前提是
 * **级别由 `R` 反算**（§5.3 末条）。写死 L19 在小行星上会得到毫米级块。
 */
object TerrainLodPolicy {

    /**
     * 同屏环数：**4 环**（2026-11-18 由 3 改为 4）。
     *
     * ## 为什么加一环
     *
     * 覆盖半径 = `1.5 × 最外环块边长`（3×3 块以脚下为中心）。5 m 眼高时实测（`T3-DIAG` 的
     * `雾饱和=` 直接读出）：环 0 / 1 / 2 / 3 的块边长 ≈ `20.3 / 81.2 / 324.7 / 1298.7 m`
     * ⇒ 覆盖 **30 / 122 / 487 / 1948 m**。3 环只画到 487 m，而 5 m 眼高的真实地平距是 **11.6 km**：
     * 地平线以下 0.15°–0.59° 那一段只剩天空，窗内地面只占 25.5% 高度
     * （2026-11-17 截图逐行量出）、地面与天空之间有一道可见接缝 ——
     * 这是"贴地看上去像一小块绿板"的主因。
     *
     * 4 环把覆盖推到 1948 m（0.15° 俯角）：接缝压到地平线附近、且被雾吃掉；
     * 2026-11-18 同机位实测窗内地面占比 **25.5% → 50.3%**（逐行量）。
     * 再往上一环（1299 → 5195 m 块）需要 45 块槽位、装配 +800 ms，留给 S5 流式调度。
     *
     * ## 槽位代价（实测，不是估算）
     *
     * 24 槽装配 `合计=2167.6ms`（其中 `create` 均 30.1 ms、最坏 40.3 ms），即 **90 ms/槽**。
     * 4 环 = 36 槽 ⇒ 约 3.3 s，落在 `land` 的过渡动画里，且只在换天体时发生一次。
     */
    const val RING_COUNT = 4

    /** 每往外一环粗几级（2 级 = 块边长 ×4）。 */
    const val LEVEL_STEP = 2

    /** 每环的横向块数（3 = 中心 + 左右各一）。 */
    const val CHUNKS_PER_RING_SIDE = 3

    /** 近带顶点间距下限（米）：再密也看不出差别，只会让块数暴涨。 */
    const val MIN_VERTEX_SPACING_M = 1.0

    /** 顶点间距相对离地高度的比例（高度/8）：8 个顶点跨过一个高度，透视上够平滑。 */
    const val SPACING_FROM_ALTITUDE_DIVISOR = 8.0

    /**
     * 判定"这一帧有没有注视方向"的长度下限（无量纲）。
     *
     * 1e-9 只是拒绝"零向量 / 坏数"：`DoubleVec3.ZERO` 与 NaN 都必须退回"无偏好"，
     * 而不是拿一个随机方向去排序。真正的方向由组合根从船头 / 窗法线给出。
     */
    const val VIEW_DIRECTION_EPSILON = 1e-9

    /**
     * 最近一档的级别。
     *
     * 解 `edge(L) / GRID_QUADS ≤ 目标间距`，其中 `edge(L) = R × (π/2) / 2^L`。
     *
     * @param bodyRadiusM 天体平均半径（米）
     * @param eyeAltitudeM 眼睛离**平均球面**的高度（米）；≤ 0 时按 [MIN_VERTEX_SPACING_M] 算
     * @return 级别，夹在 `0..TerrainChunkKey.MAX_LEVEL`
     */
    fun finestLevel(bodyRadiusM: Double, eyeAltitudeM: Double): Int {
        require(bodyRadiusM > 0.0) { "天体半径必须为正，收到 $bodyRadiusM" }
        val targetSpacingM =
            max(MIN_VERTEX_SPACING_M, eyeAltitudeM / SPACING_FROM_ALTITUDE_DIVISOR)
        val maxEdgeM = targetSpacingM * TerrainChunkMeshBuilder.GRID_QUADS
        val faceEdgeM = bodyRadiusM * (kotlin.math.PI / 2.0)
        val exact = ln(faceEdgeM / maxEdgeM) / ln(2.0)
        return ceil(exact).toInt().coerceIn(0, TerrainChunkKey.MAX_LEVEL)
    }

    /**
     * 生成整套环带计划。
     *
     * @param bodySeed 天体种子（块地址的一部分；同一颗星必须给出同一份结果）
     * @param bodyRadiusM 天体平均半径（米）
     * @param subPointDirection 脚下方向（天体坐标，单位向量，不必精确归一化）
     * @param eyeAltitudeM 眼睛离平均球面的高度（米）
     * @param ringCount 环数，默认 [RING_COUNT]；槽位不够时调用方往下调
     * @return 由近到远的环；某环的块数可能少于 9（贴近立方球面边缘时邻块越界被丢掉）
     */
    fun plan(
        bodySeed: Long,
        bodyRadiusM: Double,
        subPointDirection: DoubleVec3,
        eyeAltitudeM: Double,
        ringCount: Int = RING_COUNT,
    ): List<TerrainRingPlan> {
        require(ringCount > 0) { "环数必须 ≥ 1，收到 $ringCount" }
        val finest = finestLevel(bodyRadiusM, eyeAltitudeM)
        val faceEdgeM = bodyRadiusM * (kotlin.math.PI / 2.0)
        return (0 until ringCount).map { ring ->
            val level = (finest - ring * LEVEL_STEP).coerceIn(0, TerrainChunkKey.MAX_LEVEL)
            val edgeM = faceEdgeM / (1 shl level).toDouble()
            TerrainRingPlan(
                level = level,
                chunkEdgeM = edgeM,
                vertexSpacingM = edgeM / TerrainChunkMeshBuilder.GRID_QUADS,
                chunks = ringChunks(bodySeed, level, subPointDirection),
            )
        }
    }

    /**
     * 一环的块：以"脚下那块"为中心的 3×3。
     *
     * 立方球面边界处越界的邻块**直接丢掉**（不夹到边缘重复画同一块）：
     * 夹边会让同一块出现两次，`replace` 白付一次 9 ms，而且遮挡关系取决于提交顺序。
     *
     * @return 最多 9 块，去重后按 `(x, y)` 升序（顺序稳定 ⇒ 调度与日志可复现）
     */
    fun ringChunks(
        bodySeed: Long,
        level: Int,
        subPointDirection: DoubleVec3,
    ): List<TerrainChunkKey> {
        val center = TerrainChunkKey.containing(bodySeed, subPointDirection, level)
        val size = center.gridSize
        val half = CHUNKS_PER_RING_SIDE / 2
        val result = ArrayList<TerrainChunkKey>(CHUNKS_PER_RING_SIDE * CHUNKS_PER_RING_SIDE)
        for (dy in -half..half) {
            for (dx in -half..half) {
                val gx = center.x + dx
                val gy = center.y + dy
                if (gx !in 0 until size || gy !in 0 until size) continue
                result += center.copy(x = gx, y = gy)
            }
        }
        return result
    }

    /**
     * 把整套环带按"该先建谁"排成一个序列（[TerrainStreamer] 的输入）。
     *
     * ## 排序规则（两条，顺序不能换）
     *
     * 1. **环号升序**：近环永远先于远环。脚下那几块没有就等于"人在空中"，而远环只是画面外围。
     * 2. **同环内按与注视方向的夹角升序**：舷窗只朝一个方向看，背后的块先建也看不见。
 *    9 m 悬停时窗外可见地面是一个 ~1.4 km 宽、10.7 km 长的窄扇形，
 *    按角排就能在有限槽位里覆盖到更远，而不是平均分给 360° 一圈。
     *
     * 同角度时用 `(x, y)` 兜底，保证同一输入永远给同一顺序（日志与单测可复现）。
     *
     * ## 为什么不在这里直接截断到槽位数
     *
     * 截断是**流式调度**的决定（槽位总数、当前占用、正在生成的块都在那边）。
     * 这里只排序，谁被丢掉由 [TerrainStreamer] 统一决定，避免两处各有一份上限。
     *
     * @param plan [plan] 的结果（由近到远）
     * @param viewDirection 本帧注视方向（**天体坐标**，单位向量不必精确归一化）；
     *   传 [DoubleVec3.ZERO] 表示"没有偏好"，同环内保持 `(x, y)` 顺序
     * @return 长度等于各环块数之和；**每个块恰好出现一次**
     */
    fun rankForView(
        plan: List<TerrainRingPlan>,
        viewDirection: DoubleVec3,
    ): List<RankedTerrainChunk> {
        val hasViewPreference = viewDirection.length() > VIEW_DIRECTION_EPSILON
        val unitView = if (hasViewPreference) viewDirection.normalized() else DoubleVec3.ZERO
        val ranked = ArrayList<RankedTerrainChunk>(plan.sumOf { it.chunks.size })
        plan.forEachIndexed { ringIndex, ring ->
            val ringChunks =
                if (!hasViewPreference) {
                    ring.chunks.map { RankedTerrainChunk(it, ringIndex, 0.0) }
                } else {
                    ring.chunks.map { chunk ->
                        val cosine =
                            DoubleVec3.dot(chunk.centerDirection(), unitView).coerceIn(-1.0, 1.0)
                        RankedTerrainChunk(chunk, ringIndex, kotlin.math.acos(cosine))
                    }
                }
            // 稳定排序：`sortedWith` 是稳定排序，同角度时保留 ringChunks 原有 (x, y) 顺序
            ranked += ringChunks.sortedWith(
                compareBy<RankedTerrainChunk> { it.viewAngleRad }
                    .thenBy { it.key.x }
                    .thenBy { it.key.y },
            )
        }
        return ranked
    }

    /**
     * 毫米档常驻集：本帧计划里**与眼睛距离 ≤ 毫米档半径**（[MillimeterTier.RADIUS_M]，30 m）的块。
     *
     * ## 为什么由这里算、由 [TerrainStreamer] 消费
     *
     * 判据（多远算"毫米档内"）只有一份，在 [MillimeterTier]；而"块中心在哪、眼在哪"是环带的
     * 几何，只有本对象知道。所以本函数只做**几何连接**：把块中心到眼的距离喂给
     * [MillimeterTier.isInTier]，不自己写阈值、也不自己写"常驻多久"。
     * [TerrainStreamer] 只是消费者（不淘汰、先建），它不知道 30 m 这个数。
     *
     * ## 为什么用"块中心到眼"而不是"块到脚下的距离"
     *
     * 块是弧面片，取块内最近点会随块内位置连续变化，导致同一块在边界上反复进出常驻集
     * （每个视点抖动都翻一次），而常驻集只要抖就会带出"建—弃—重建"的尖峰。取块中心是
     * **离散且稳定**的，代价是 30 m 边界上比"最近点"晚约半块（9.5 m）才进档 —— 可以接受。
     *
     * ## 实测口径（2026-11-17）
     *
     * 9 m 悬停（地球，环 0 = L19 / 19 m 块）时，最近一环 9 块的中心距是
     * `31.04 / 23.26 / 33.07 / 23.84 / 9.00 / 23.84 / 33.07 / 23.26 / 31.04` 米
     * （脚下方向 `(0.2, 0.3, 0.9)`）⇒ **只有 5 块落进 30 m**（中心 + 四邻），两个对角在 31–33 m。
     * 换到立方球面心 `(0,1,0)` 时是 4 块（设备回执 `surface pin`）—— 常驻数**随脚下方向
     * 落在格内的位置变**，不能当常数用；gnomonic 网格在离面心远的地方块心距被拉宽（≈22.5 m
     * 而不是块边长 19.1 m）。
     *
     * 305 m 巡航与 90 m 高度时一块都不到 30 m ⇒ 常驻 0 块。
     * 这三点由 `TerrainChunkPlanTest` 卡住（断言"眼到块心 ≤ 30 m"这条几何不变式，
     * 而不是写死块数 —— 写死块数会在立方球角点附近因为邻块越界而失败）。
     *
     * @param plan [plan] 的结果（环带不必先排序，本函数只做几何筛选）
     * @param bodyRadiusM 天体平均半径（米）
     * @param subPointDirection 脚下方向（单位向量不必精确归一化；零向量 ⇒ 空集）
     * @param eyeAltitudeM 眼睛离**平均球面**的高度（米）；负值按 0 处理
     * @return 常驻块地址（可能为空集）
     */
    fun millimeterPinnedChunks(
        plan: List<TerrainRingPlan>,
        bodyRadiusM: Double,
        subPointDirection: DoubleVec3,
        eyeAltitudeM: Double,
    ): Set<TerrainChunkKey> {
        require(bodyRadiusM > 0.0) { "天体半径必须为正，收到 $bodyRadiusM" }
        if (subPointDirection.length() <= VIEW_DIRECTION_EPSILON) return emptySet()
        val eye = subPointDirection.normalized() * (bodyRadiusM + max(eyeAltitudeM, 0.0))
        val pinned = HashSet<TerrainChunkKey>()
        for (ring in plan) {
            for (chunk in ring.chunks) {
                val centerM = chunk.centerDirection() * bodyRadiusM
                if (MillimeterTier.isInTier(eye.distanceTo(centerM))) pinned += chunk
            }
        }
        return pinned
    }

    /**
     * 本环在**最坏情况**下的顶点数（含裙边），用于对照预算（§6.2）。
     *
     * 裙边按开算：不同级相邻必须有裙边（§5.4），所以预算里留它。
     */
    fun worstCaseVertexCount(chunksPerRing: Int = CHUNKS_PER_RING_SIDE * CHUNKS_PER_RING_SIDE): Int {
        val quads = TerrainChunkMeshBuilder.GRID_QUADS
        val perChunk = (quads + 1) * (quads + 1) + 4 * quads
        return perChunk * chunksPerRing
    }
}
