package com.spacetraveler.surface.tiled

import com.spacetraveler.surface.RankedTerrainChunk
import com.spacetraveler.surface.TerrainChunkKey
import com.spacetraveler.surface.TerrainChunkMeshBuilder
import com.spacetraveler.surface.gpu.TerrainChunkDetailFrame
import com.spacetraveler.math.DoubleVec3
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * 一帧瓦片流（`SURF-12`）的**纯函数结论**：该画哪些块、按什么顺序、误差多少。
 *
 * 它只描述"几何上应该有什么"，不描述"此刻已经在画面上有什么"——
 * 后者是 [com.spacetraveler.surface.TerrainStreamer] 的槽位账本。
 * 两者分开，才能让"计划"在 JVM 上被逐帧差分测试，而不需要平台。
 *
 * @param ranked 叶子块，**按该先建谁排序**（视锥内优先，再按距离 / 夹角升序）。
 *   每个块恰好出现一次，且集合覆盖整个可见球冠 —— 这是"转头不露洞"的几何前提
 * @param leafCount 叶子数（= [ranked].size）
 * @param protectedKeys 需要**保留到子块全部就绪**的祖先块（父级兜底，不变式 I2）。
 *   由 [TileResidency.protectedAncestors] 按"当前在画集合"算出；计划本身不知道谁在画
 * @param coverageM 本帧**在视向上**画到多远（米）：视锥内叶子中心到眼的最大距离。
 *   雾饱和距离必须用它标定（`TerrainSurfaceRig` 的 `lastViewDistanceM`），
 *   否则贴地时地面会在几何远端以零雾浓度硬切到天空
 * @param horizonM 该眼高下的几何地平距（米）：覆盖是否够到地平线的判据
 * @param minEpsilonPx 本帧最细一块的几何屏幕误差（像素）
 * @param maxEpsilonPx 本帧最粗一块的几何屏幕误差（像素）
 * @param minDetailEpsilonPx 本帧最近一块的**细节**屏幕误差（像素，2 m 八度）
 * @param maxDetailEpsilonPx 本帧最远一块的细节屏幕误差（像素）
 * @param unbalancedPairs 2:1 平衡在预算内没解掉的邻接对数（`> 0` ⇒ 可能出现 T 形接缝）
 * @param requiredVertices 这些叶子按当前网格规格需要多少顶点（含裙边），用于对照槽位预算
 */
data class TerrainTilePlan(
    val ranked: List<RankedTerrainChunk>,
    val leafCount: Int,
    val protectedKeys: Set<TerrainChunkKey>,
    val coverageM: Double,
    val horizonM: Double,
    val minEpsilonPx: Double,
    val maxEpsilonPx: Double,
    val minDetailEpsilonPx: Double,
    val maxDetailEpsilonPx: Double,
    val unbalancedPairs: Int,
    val requiredVertices: Int,
    /**
     * 本帧用的**种子级别**（`TiledTerrainPlanner.baseLevelFor` 的目标或死区维持值）。
     *
     * 调用方必须在下一帧把它作为 `previousBaseLevel` 喂回来，死区才生效；
     * 不喂回来就等于每帧都从目标级别重新播种（BUG-0350 的形态）。
     */
    val baseLevel: Int = 0,
) {
    /** 一行读数，用于 `T3-TILED` 日志（判据必须能一条日志读完）。 */
    fun describe(): String =
        "叶=$leafCount 种=L$baseLevel 覆盖=${"%.0f".format(coverageM)}m 地平=${"%.0f".format(horizonM)}m " +
            "ε=${"%.1f".format(minEpsilonPx)}…${"%.1f".format(maxEpsilonPx)}px " +
            "εd=${"%.2f".format(minDetailEpsilonPx)}…${"%.2f".format(maxDetailEpsilonPx)}px " +
            "失衡=$unbalancedPairs 顶点=$requiredVertices 兜底=${protectedKeys.size}"

    companion object {
        /** 空计划（还没 attach / 不允许画地形）。 */
        val EMPTY =
            TerrainTilePlan(
                ranked = emptyList(),
                leafCount = 0,
                protectedKeys = emptySet(),
                coverageM = 0.0,
                horizonM = 0.0,
                minEpsilonPx = 0.0,
                maxEpsilonPx = 0.0,
                minDetailEpsilonPx = 0.0,
                maxDetailEpsilonPx = 0.0,
                unbalancedPairs = 0,
                requiredVertices = 0,
            )
    }
}

/**
 * 瓦片流规划器的参数（`design/tiled-terrain-path.md` §11 P0 / §7.5.4）。
 *
 * ## 为什么误差目标随距离放大（而不是全局 1 px）
 *
 * tellux 用全局 `errorTarget = 1`，代价是**同屏 500–2000 块**（它没有 96 槽位的预算，
 * 也不在移动 GPU 上跑）。我们的槽位上限是 96（`TileBudget.SLOT_CAPACITY_TARGET`），
 * 叶子数 ≈ `(2π / k²)·ln(d远 / d近)`，其中 `k = GRID_QUADS × ε × θ_px`。
 * 要让 6 个数量级的距离范围装进 96 块，`k` 必须约 0.6–0.9，即 `ε ≈ 30–45 px`。
 *
 * 但**远处的 45 px 与近处的 45 px 不是一件事**：5 m 眼高时 3 km 外的一米在屏幕上只有
 * 0.03°（约 0.6 px），地面在那一带被球面曲率压成一条窄带。所以我们把误差目标
 * 做成"近处严、远处松"的分段曲线：近处保结构，远处只保轮廓与地平线。
 *
 * 数值来源：`docs/design/tiled-terrain-path.md` §7.5 的 P3 标定表（2026-11-28 设计值），
 * 现场标定后只改这里的默认值，不改算法。
 *
 * @param pixelAngleRad 每像素张角（弧度）。0.0009 ≈ 0.052°/px，相当于 96° 视场 / 1840 px
 * @param epsilonNearPx 近处（≤ [nearFullM]）误差目标（像素）
 * @param epsilonMidPx 中景（[nearFullM]…[midFullM]）误差目标
 * @param epsilonFarPx 远带（≥ [midFullM]）误差目标：地平线附近只看轮廓
 * @param epsilonOutsideConePx 视锥外的误差目标：只保"转头不露洞"的粗覆盖
 * @param nearFullM 近处档的上界（米）
 * @param midFullM 远带档的下界（米）
 * @param coneHalfAngleRad 视锥半角（弧度，含余量）。0.95 ≈ 54°，覆盖 108° 横向
 * @param minLeafEdgeM 叶子块边长的下限（米）：再细分只增加块数，看不出差别。
 *   取 12 m 的依据见 [`TiledPlannerSettings.minLeafEdgeM`] 的说明
 * @param maxLeafCount 叶子数上限。默认 [TileBudget.SLOT_CAPACITY_TARGET]
 * @param maxLevel 四叉树级别上限（细则由 [minLeafEdgeM] 兜住，不靠它）
 * @param leafCrossSeconds 速度自适应的"穿越一块的最短时间"（秒）。0 = 关闭。
 *   叶子边长下限会被抬到 `速度 × 本值`，见 [`TiledPlannerSettings.leafCrossSeconds`]
 * @param mergeHoldRatio 分裂/合并滞回：叶子的误差比值要低到这个数以下才允许退回父块
 */
data class TiledPlannerSettings(
    val pixelAngleRad: Double = 0.0009,
    val epsilonNearPx: Double = 12.0,
    val epsilonMidPx: Double = 26.0,
    val epsilonFarPx: Double = 55.0,
    val epsilonOutsideConePx: Double = 110.0,
    val nearFullM: Double = 400.0,
    val midFullM: Double = 2000.0,
    val coneHalfAngleRad: Double = 0.95,
    /**
     * 叶子块边长下限（米）。
     *
     * 12 m 不是手感值，是由**高度场的最高几何频带**反推的：`SurfaceTerrain` 的几何频带
     * 最细一段是波长 1.8 m、1σ 振幅 0.06 m，再往下（0.42 / 0.12 / 0.035 m）只影响颜色。
     * 块边长 12 m ⇒ 顶点间距 0.5 m（24 格），已经比 1.8 m 波长密 3.6 倍；再细分
     * 顶点数和上传次数成倍涨，画面上**一个像素都不会变**（旧值 4 m ⇒ 间距 0.17 m，
     * 密 10 倍）。2026-11-29 仿真实测：4 m 时 50 m/s 的叶子翻转 3.2 次/帧，
     * 12 m 时 0.8 次/帧，而近处细节在同一目标误差下没有区别。
     */
    val minLeafEdgeM: Double = 12.0,
    val maxLeafCount: Int = TileBudget.SLOT_CAPACITY_TARGET,
    val maxLevel: Int = TerrainChunkKey.MAX_LEVEL,
    /**
     * 速度自适应：一块叶子应该至少被"穿越"这么久（秒）；0 = 关闭。
     *
     * 移动时每秒要换掉的块数 ≈ `速度 / 叶子边长`。CPU 侧的上传预算是**每帧一块**
     * （`replaceWithMeshModel` 625 顶点实测 9.29 ms），30 fps 折合 30 块/秒，
     * 于是"跟得上"的条件是 `速度 / 边长 ≤ 20`（留三分之一余量）。
     * 取 0.5 s ⇒ 边长下限 ≥ 0.5 × 速度，正好对上：50 m/s 要 25 m、150 m/s 要 75 m。
     *
     * 代价是高速时近处也变粗（150 m/s 下顶点间距约 3 m）——这是**有意的交换**：
     * 高速掠过时脚下的地面本来就在糊，而缺块是"天光从地缝里透出来"，两者不可比。
     * 这一条只影响"多少块"，不改变"计划永远完整覆盖球冠"这个不变式。
     */
    val leafCrossSeconds: Double = 0.5,
    /**
     * 分裂 / 合并滞回：叶子（或其父块的误差比值）要降到这个数以下才退回粗一级。
     *
     * 0.8 对应 **1.25 倍距离**的滞回带（ε ∝ 1/距离）。没有它时，相机停在阈值附近，
     * 一块会在"自己是叶子"和"自己拆成 4 个孩子"之间逐帧翻转 —— 每翻一次就是
     * 4 次生成 + 1 次上传，画面上则是"地形一格一格地闪"。
     * 有了它，刚拆开的块要再走近 25% 才会被合并、刚合并的块要再退远 20% 才会被拆开。
     */
    val mergeHoldRatio: Double = 0.8,
) {
    init {
        require(pixelAngleRad > 0.0 && pixelAngleRad.isFinite()) { "每像素张角必须为正：$pixelAngleRad" }
        require(epsilonNearPx > 0.0 && epsilonMidPx > 0.0 && epsilonFarPx > 0.0) { "误差目标必须为正" }
        require(nearFullM > 0.0 && midFullM > nearFullM) { "中景边界必须大于近景边界" }
        require(minLeafEdgeM > 0.0) { "叶块边长下限必须为正：$minLeafEdgeM" }
        require(maxLeafCount >= 4) { "叶子数上限至少 4，收到 $maxLeafCount" }
        require(leafCrossSeconds >= 0.0 && leafCrossSeconds.isFinite()) {
            "穿越时长必须 ≥ 0：$leafCrossSeconds"
        }
        require(mergeHoldRatio > 0.0 && mergeHoldRatio <= 1.0) {
            "滞回比例必须在 (0, 1] 内：$mergeHoldRatio"
        }
    }

    /**
     * 某块该不该**继续保持展开**（是叶子就拆开、是内部节点就留住孩子）。
     *
     * 这是分裂/合并的唯一判据，写成纯函数是为了能被单测直接钉住死区：
     *
     * - `ratio > 1` —— 精度不够，必须展开（任何情况下）；
     * - `ratio ∈ (mergeHoldRatio, 1]` 且**上一帧已经展开** —— 保持；离开这个区间才允许收回。
     *
     * 注意：当前 64 槽的计划是"预算打满"的（叶子恒为 63，误差比值远大于 1），
     * 所以 [mergeHoldRatio] 这一半在生产里很少触发。它防的是**预算不紧时**在阈值上逐帧拆/合
     * （例如 `SLOT_CAPACITY_P3_TARGET` 放开以后，或误差目标被调松之后）。
     *
     * @param ratio 误差比值 `ε / 目标`
     * @param wasExpanded 上一帧这块是不是已经拆成了 4 个孩子
     */
    fun shouldKeepExpanded(ratio: Double, wasExpanded: Boolean): Boolean =
        ratio > 1.0 || (wasExpanded && ratio > mergeHoldRatio)

    /**
     * 某个距离上的几何屏幕误差目标（像素）。
     *
     * 三段线性：`[0, nearFullM]` 恒 [epsilonNearPx]，到 [midFullM] 线性升到 [epsilonFarPx]，
     * 再往外保持 [epsilonFarPx]。**不连续的分段会在地面上画出一圈"忽然变粗"的环**，
     * 所以是线性过渡而不是阶梯。
     *
     * @param distanceM 眼到块的距离（米，≥ 0）
     * @param inCone 是否在视锥内；视锥外直接返回 [epsilonOutsideConePx]
     */
    fun epsilonTargetPx(distanceM: Double, inCone: Boolean): Double {
        if (!inCone) return epsilonOutsideConePx
        val d = if (distanceM.isFinite()) max(distanceM, 0.0) else 0.0
        if (d <= nearFullM) return epsilonNearPx
        if (d >= midFullM) return epsilonFarPx
        val t = (d - nearFullM) / (midFullM - nearFullM)
        return epsilonNearPx + (epsilonFarPx - epsilonNearPx) * t
    }

    /**
     * 某个距离上**反照率细节**（2 m 八度）的屏幕误差（像素）：
     * `εd = 格宽 / (距离 · tan θ_px)`。
     *
     * 与几何 [epsilonTargetPx] 分开记（`tellux-visual-alignment.md` §4.5）：
     * 几何够细但细节太密（远处高山）是常态 —— 那时 `ε < εd`，画面会"抖"而不是"糊"。
     * 判据：`εd > 1` ⇒ 该八度已到亚像素，`tcOctaveFade` 必须把它淡出（否则是摩尔纹）。
     *
     * @param distanceM 眼到该处的距离（米，≥ 0）
     */
    fun detailEpsilonPx(distanceM: Double): Double {
        val d = if (distanceM.isFinite()) max(distanceM, 1.0) else 1.0
        return TerrainChunkDetailFrame.FINE_CELL_M / (d * tan(pixelAngleRad))
    }
}

/**
 * `SURF-12` 的**瓦片流规划器**：立方球四叉树 + 屏幕空间误差 + 2:1 平衡。
 *
 * ## 算法（三步，顺序固定）
 *
 * 1. **从"块边长 ≈ 地平距"那一级的 3×3 种子开始贪心细分**：每次挑"误差比最大"的叶子
 *    拆成 4 个可见子块。这让槽位永远花在**最缺精度的地方**，而不是像环带那样按固定环号均摊。
 *    子块若在球面背面（`dot(眼位, 方向) ≤ R − 块半径`）就丢弃 —— 那部分本来不可见，
 *    丢掉不产生洞（洞只可能出现在可见球冠内，而可见球冠始终被叶子完整覆盖）。
 * 2. **2:1 平衡**：相邻叶子的级别差必须 ≤ 1，否则 T 形接缝会漏出天光。
 *    超预算时接受并记 [TerrainTilePlan.unbalancedPairs]，不静默假装平衡。
 * 3. **排序**：视锥内 → 距离近 → 与视轴夹角小。**同角度用地址兜底**，
 *    保证同一输入永远给同一顺序（日志与单测可复现）。
 *
 * ## 它**不**做什么
 *
 * - 不碰槽位、不碰线程、不 import 平台 SDK：可以在 JVM 上逐帧驱动（`TiledTerrainPlannerTest`）
 * - 不知道"谁已经在画面上"：父级兜底由 [TileResidency.protectedAncestors] 单独算
 * - 不读高度场：距离用**平均球面**（保守值）。真实地形高度对选块的影响
 *   小于半个块（`0.004 R` 的振幅上限 ⇒ 25 km），对 LOD 判据可以忽略；用高度场
 *   会让规划器依赖具体天体数据，失去纯函数的可测性
 *
 * ## 为什么不用"固定 5° 角直径"的兜底环
 *
 * 可见球冠在**中心角**上极小（地球 5 m 眼高时 α_cap ≈ 0.072°，8 km 弧长），
 * 任何"角直径下限"都等于"让整个球冠变成一块"，判据退化。所以覆盖由第 1 步的
 * 误差比贪心自然给出：视锥外误差目标大 ⇒ 球冠边缘留下很少的粗块。
 *
 * 线程：无状态（只有不可变参数），可从任意线程调用。
 */
class TiledTerrainPlanner(val settings: TiledPlannerSettings = TiledPlannerSettings()) {

    /**
     * 规划一帧。
     *
     * @param bodySeed 天体种子（块地址的一部分）
     * @param bodyRadiusM 天体平均半径（米，> 0）
     * @param subPointDirection 脚下方向（天体坐标，不必归一化）
     * @param eyeAltitudeM 眼离**平均球面**的高度（米，< 0 按 0 处理）
     * @param viewDirection 注视方向（天体坐标）；[DoubleVec3.ZERO] = 没有偏好（全部算视锥内）
     * @param maxLeafCount 本帧叶子数上限（默认取设置）
     * @param speedMps 相机**地速**（米/秒，贴地飞行时就是相对地面的速度）。用它把
     *   [TiledPlannerSettings.minLeafEdgeM] 抬到 `速度 × leafCrossSeconds`，
     *   让"每秒要换的块数"不超出上传预算，见 [TiledPlannerSettings.leafCrossSeconds]
     * @param previousLeaves 上一帧的叶子集合（用来做分裂/合并滞回）。
     *   传空集合 = 无滞回（首帧、或调用方不保留历史时）。滞回**不需要额外状态**：
     *   判据是"这 4 个孩子上一帧都在计划里"，由调用方拿着上一帧的结论喂回来
     * @return 本帧计划；输入退化（半径 ≤ 0 / 零方向）时返回 [TerrainTilePlan.EMPTY]
     */
    fun plan(
        bodySeed: Long,
        bodyRadiusM: Double,
        subPointDirection: DoubleVec3,
        eyeAltitudeM: Double,
        viewDirection: DoubleVec3 = DoubleVec3.ZERO,
        maxLeafCount: Int = settings.maxLeafCount,
        speedMps: Double = 0.0,
        previousLeaves: Set<TerrainChunkKey> = emptySet(),
        previousBaseLevel: Int = NO_PREVIOUS_BASE_LEVEL,
    ): TerrainTilePlan {
        if (!(bodyRadiusM > 0.0) || !bodyRadiusM.isFinite()) return TerrainTilePlan.EMPTY
        if (subPointDirection.length() < DIRECTION_EPSILON) return TerrainTilePlan.EMPTY
        val radiusM = bodyRadiusM
        val altitudeM = if (eyeAltitudeM.isFinite()) max(eyeAltitudeM, 0.0) else 0.0
        // 速度自适应：高速时把"叶子边长下限"抬高，把每秒必须换掉的块数压回上传预算内。
        // 只抬下限、不改覆盖 —— 计划仍是球冠的完整划分，只是每一格更粗。
        val speedLimitedEdgeM =
            if (speedMps.isFinite() && speedMps > 0.0) {
                speedMps * settings.leafCrossSeconds
            } else {
                0.0
            }
        val leafEdgeFloorM = max(settings.minLeafEdgeM, speedLimitedEdgeM)
        // 上一帧"已展开"的节点：4 个孩子都在上一帧的叶子集合里。
        // 用它的补集做滞回：这样的节点只有误差比值低于 mergeHoldRatio 才允许收回孩子。
        val expandedNodes: Set<TerrainChunkKey> =
            if (previousLeaves.isEmpty() || settings.mergeHoldRatio >= 1.0) {
                emptySet()
            } else {
                buildSet {
                    for (leaf in previousLeaves) {
                        val parent = leaf.parent() ?: continue
                        if (parent.children().all { previousLeaves.contains(it) }) add(parent)
                    }
                }
            }
        val eye = subPointDirection.normalized() * (radiusM + altitudeM)
        val hasView = viewDirection.length() > DIRECTION_EPSILON
        val unitView = if (hasView) viewDirection.normalized() else DoubleVec3.ZERO
        val cosCone = cos(settings.coneHalfAngleRad)

        fun edgeOf(key: TerrainChunkKey): Double = key.chunkEdgeM(radiusM)
        fun centerOf(key: TerrainChunkKey): DoubleVec3 = key.centerDirection() * radiusM

        fun isVisible(key: TerrainChunkKey): Boolean {
            val center = centerOf(key)
            // 球面可见判据：点 p 可见 ⇔ dot(眼位 − p, p̂) > 0。放宽一个块半径，
            // 让跨地平线的块保留下来 —— 它自己会被地平线切掉一半，但没有它就露一条天光。
            return DoubleVec3.dot(eye - center, key.centerDirection()) > -edgeOf(key) * 0.5
        }

        /**
         * 眼到块心的方向（单位向量）。**必须用它判视锥，不能用 [TerrainChunkKey.centerDirection]**：
         * 后者是"球心 → 块心"，而视锥的原点在**眼**。贴地时两者相差 90°（脚下块：
         * 球心方向朝外、眼→块方向朝下 = 视向本身），用错了会把整个可见球冠判成"视锥外"，
         * 覆盖读数当场变 0、细化目标退化为 110 px（2026-11-28 模拟器首跑实测）。
         */
        fun directionFromEye(key: TerrainChunkKey): DoubleVec3 {
            val toChunk = centerOf(key) - eye
            val length = toChunk.length()
            return if (length > MIN_DISTANCE_M) toChunk.normalized() else key.centerDirection()
        }

        fun inCone(key: TerrainChunkKey): Boolean {
            if (!hasView) return true
            val cosine = DoubleVec3.dot(directionFromEye(key), unitView).coerceIn(-1.0, 1.0)
            // 块自身的角半径（从眼看的张角）：中心在锥外但边缘伸进锥内也算"看得见"
            val distanceM = max(MIN_DISTANCE_M, (centerOf(key) - eye).length() - edgeOf(key) * 0.5)
            val angularRadius = edgeOf(key) / (2.0 * distanceM)
            return acos(cosine) <= settings.coneHalfAngleRad + angularRadius
        }

        fun distanceOf(key: TerrainChunkKey): Double {
            val center = centerOf(key)
            return max(MIN_DISTANCE_M, (eye - center).length() - edgeOf(key) * 0.5)
        }

        fun epsilonOf(key: TerrainChunkKey, distanceM: Double): Double {
            val spacingM = edgeOf(key) / TerrainChunkMeshBuilder.GRID_QUADS
            return spacingM / (distanceM * tan(settings.pixelAngleRad))
        }

        /** 细节误差：走设置上同一个公式，避免两处各写一份 tan/除法。 */
        fun detailEpsilonOf(distanceM: Double): Double = settings.detailEpsilonPx(distanceM)

        /**
         * 误差比值 `ε / 目标`：>1 = 精度不够，<1 = 够了。
         *
         * 细分与合并都用这一个量，避免两处各写一份除法 / 目标插值。
         */
        fun ratioOf(key: TerrainChunkKey): Double {
            val distanceM = distanceOf(key)
            val target = settings.epsilonTargetPx(distanceM, inCone(key))
            if (target <= 0.0) return 0.0
            return epsilonOf(key, distanceM) / target
        }

        // ---- 0. 种子：从"块边长 ≥ 地平距"的那一级起，只取脚下块周围的 3×3 ----
        //
        // 为什么不能从 6 个面根（L0）开始：可见球冠只有 8 km 级（地球 5 m 眼高），
        // 从 90° 的面根降到 L14 需要十几个级别、每级都要付 4 个子块，
        // 96 个槽位在"还没走到球冠"时就花光了（实测：叶=94 覆盖=2483 km，
        // 全是包住球冠的巨型 L3 块）。所以先在"块边长 ≈ 地平距"这一级定位，
        // 只把球冠附近的 3×3 当作根 —— 球冠半径 = 地平距 ≤ 块边长，3×3 一定包住它。
        val baseLevel = baseLevelWithHysteresis(radiusM, altitudeM, previousBaseLevel)
        val baseCenter = TerrainChunkKey.containing(bodySeed, subPointDirection, baseLevel)
        val baseSize = baseCenter.gridSize

        // ---- 1. 贪心细分：叶子始终完整覆盖可见球冠（永不出现"父块被丢掉"的空洞）----
        val leaves = ArrayList<TerrainChunkKey>(maxLeafCount + 12)
        for (dy in -1..1) {
            for (dx in -1..1) {
                val gx = baseCenter.x + dx
                val gy = baseCenter.y + dy
                if (gx !in 0 until baseSize || gy !in 0 until baseSize) continue
                val root = baseCenter.copy(x = gx, y = gy)
                if (isVisible(root)) leaves += root
            }
        }
        if (leaves.isEmpty()) {
            // 球冠在立方球角点 / 面边界上时 3×3 可能全被判不可见（可见判据放宽了一个块半径），
            // 兜底：把脚下那一块放进来，宁可粗也不能空。
            leaves += baseCenter
        }
        var guard = 0
        while (guard < MAX_REFINE_STEPS) {
            guard++
            // 两档挑选，而不是"比值 > 1 就拆"：
            // 1. 必须拆（比值 > 1）——优先，取最差的一块；
            // 2. 滞回保持（比值在 (mergeHoldRatio, 1]，且上一帧这 4 个孩子都在）——只在
            //    没有"必须拆"的块时才用它。这就是分裂/合并的**死区**：刚拆开的块
            //    要退远 1/0.8 倍才收回，避免相机停在阈值上逐帧翻来覆去。
            var mustSplitIndex = -1
            var mustSplitRatio = 1.0
            var holdIndex = -1
            var holdRatio = settings.mergeHoldRatio
            for (index in leaves.indices) {
                val key = leaves[index]
                if (key.level >= settings.maxLevel) continue
                if (edgeOf(key) <= leafEdgeFloorM * 2.0) continue
                val ratio = ratioOf(key)
                val expanded = expandedNodes.contains(key)
                if (!settings.shouldKeepExpanded(ratio, expanded)) continue
                if (ratio > 1.0) {
                    if (ratio > mustSplitRatio) {
                        mustSplitRatio = ratio
                        mustSplitIndex = index
                    }
                } else if (ratio > holdRatio) {
                    // 只有 expanded=true 才会走到这里（shouldKeepExpanded 已过滤）
                    holdRatio = ratio
                    holdIndex = index
                }
            }
            val worstIndex = if (mustSplitIndex >= 0) mustSplitIndex else holdIndex
            if (worstIndex < 0) break
            val node = leaves[worstIndex]
            val children = node.children()
            if (children.isEmpty()) break
            // 预算：拆一块净增 3 块（4 子 − 1 父）。剩不到 3 个名额就停，宁可粗也不超槽位。
            if (leaves.size + 3 > maxLeafCount) break
            val visibleChildren = children.filter { isVisible(it) }
            if (visibleChildren.isEmpty()) break
            leaves.removeAt(worstIndex)
            leaves += visibleChildren
        }

        // ---- 2. 2:1 平衡（同一面上按整数格矩形判定邻接，跨面靠裙边）----
        val unbalanced = enforceBalance(leaves, radiusM, maxLeafCount)

        // ---- 3. 排序 + 统计 ----
        val ranked =
            leaves
                .map { key ->
                    val cosine = if (hasView) DoubleVec3.dot(directionFromEye(key), unitView) else 0.0
                    RankedTerrainChunk(
                        key = key,
                        ringIndex = if (hasView && cosine < cosCone) OUTSIDE_CONE_RING else 0,
                        viewAngleRad = if (hasView) acos(cosine.coerceIn(-1.0, 1.0)) else 0.0,
                    )
                }
                .sortedWith(
                    compareBy<RankedTerrainChunk> { it.ringIndex }
                        .thenBy { epsilonRankOf(it.key, radiusM, eye) }
                        .thenBy { it.viewAngleRad }
                        .thenBy { it.key.face }
                        .thenBy { it.key.level }
                        .thenBy { it.key.x }
                        .thenBy { it.key.y },
                )

        var coverageM = 0.0
        var minEpsilon = Double.POSITIVE_INFINITY
        var maxEpsilon = 0.0
        var minDetailEpsilon = Double.POSITIVE_INFINITY
        var maxDetailEpsilon = 0.0
        for (key in leaves) {
            val distanceM = distanceOf(key)
            val epsilon = epsilonOf(key, distanceM)
            if (epsilon < minEpsilon) minEpsilon = epsilon
            if (epsilon > maxEpsilon) maxEpsilon = epsilon
            val detail = detailEpsilonOf(distanceM)
            if (detail < minDetailEpsilon) minDetailEpsilon = detail
            if (detail > maxDetailEpsilon) maxDetailEpsilon = detail
            if (inCone(key) && distanceM > coverageM) coverageM = distanceM
        }
        if (leaves.isEmpty()) {
            minEpsilon = 0.0
            minDetailEpsilon = 0.0
        }
        val horizonM = horizonDistanceM(radiusM, altitudeM)
        // 覆盖距离不可能超过地平距（越过地平线的那部分被球面自己挡住），
        // 夹一下让日志里的"覆盖"与"地平"可比，否则粗块的块心距离会虚报成几十公里。
        if (horizonM > 0.0) coverageM = min(coverageM, horizonM)
        return TerrainTilePlan(
            ranked = ranked,
            leafCount = leaves.size,
            protectedKeys = emptySet(),
            coverageM = coverageM,
            horizonM = horizonM,
            minEpsilonPx = minEpsilon,
            maxEpsilonPx = maxEpsilon,
            minDetailEpsilonPx = minDetailEpsilon,
            maxDetailEpsilonPx = maxDetailEpsilon,
            unbalancedPairs = unbalanced,
            requiredVertices =
                leaves.size * ((TerrainChunkMeshBuilder.GRID_QUADS + 1) * (TerrainChunkMeshBuilder.GRID_QUADS + 1) +
                    4 * TerrainChunkMeshBuilder.GRID_QUADS),
            baseLevel = baseLevel,
        )
    }

    /**
     * 2:1 平衡：相邻叶子级别差 > 1 时拆粗的那一块。
     *
     * 判定用**整数格矩形**（`maxLevel` 尺度），不用浮点角距：两块只要落在彼此外扩一格的
     * 矩形内就算相邻。这样跨级别、跨块尺寸的判定只有一套整数比较，不会因为浮点误差
     * 把"真相邻"漏掉（漏掉就留 T 形接缝）。
     *
     * @return **结算后**仍超预算没解掉的邻接对数（不是每轮累计的次数）
     */
    private fun enforceBalance(leaves: MutableList<TerrainChunkKey>, radiusM: Double, maxLeafCount: Int): Int {
        val scaleLevel = TerrainChunkKey.MAX_LEVEL
        var round = 0
        while (round < MAX_BALANCE_ROUNDS) {
            round++
            var split = false
            var budgetStuck = false
            for (i in leaves.indices) {
                if (split || budgetStuck) break
                val fine = leaves[i]
                for (j in leaves.indices) {
                    if (i == j) continue
                    val coarse = leaves[j]
                    if (coarse.face != fine.face || coarse.level >= fine.level) continue
                    if (fine.level - coarse.level <= 1) continue
                    if (!touchesWithinOneCell(fine, coarse, radiusM, scaleLevel)) continue
                    // 粗块要拆。预算不够就停手，最后统一结算还有几对没解 ——
                    // 逐轮累计会把同一对反复计数，读日志时无法判断到底有几条缝。
                    if (leaves.size + 3 > maxLeafCount) {
                        budgetStuck = true
                        break
                    }
                    val children = coarse.children()
                    if (children.isEmpty()) continue
                    leaves.removeAt(j)
                    leaves.addAll(children)
                    split = true
                    break
                }
            }
            if (!split) break
        }
        var unresolved = 0
        for (i in leaves.indices) {
            for (j in i + 1 until leaves.size) {
                val a = leaves[i]
                val b = leaves[j]
                if (a.face != b.face) continue
                if (a.level == b.level) continue
                val fine = if (a.level > b.level) a else b
                val coarse = if (a.level > b.level) b else a
                if (fine.level - coarse.level <= 1) continue
                if (touchesWithinOneCell(fine, coarse, radiusM, scaleLevel)) unresolved++
            }
        }
        return unresolved
    }

    /**
     * [fine] 与 [coarse] 是否**同面相邻**（共边或共角）。
     *
     * 判据在 `maxLevel` 整数格上做：外扩量为 0，只允许"接触或重叠"。
     * **不要**外扩一格 —— 粗块的一格在地面上就是整块粗块的边长（L10 时 9.8 km），
     * 外扩一格会把球冠里所有细块都判成"相邻"（实测：96 叶里 1702 对失衡，
     * 全是误判），平衡算法会为了消掉这些假邻居把整片地形拆散。
     */
    private fun touchesWithinOneCell(
        fine: TerrainChunkKey,
        coarse: TerrainChunkKey,
        radiusM: Double,
        scaleLevel: Int,
    ): Boolean {
        if (fine.face != coarse.face) return false
        // 先用角距做粗筛（O(1)，把 6 个面上无关的块挡在前面）。
        // 两个块心的最大"接触"角距 ≈ 半个对角线和 = 0.7071·(e细 + e粗)/R，留 10% 余量。
        val angularGap = acos(DoubleVec3.dot(fine.centerDirection(), coarse.centerDirection()).coerceIn(-1.0, 1.0))
        val reach = (fine.chunkEdgeM(radiusM) + coarse.chunkEdgeM(radiusM)) * 0.78 / radiusM + 1e-6
        if (angularGap > reach) return false

        val coarseCell = 1L shl (scaleLevel - coarse.level)
        val fineCell = 1L shl (scaleLevel - fine.level)
        val fineMinX = fine.x.toLong() * fineCell
        val fineMaxX = fineMinX + fineCell
        val fineMinY = fine.y.toLong() * fineCell
        val fineMaxY = fineMinY + fineCell
        val coarseMinX = coarse.x.toLong() * coarseCell
        val coarseMaxX = coarseMinX + coarseCell
        val coarseMinY = coarse.y.toLong() * coarseCell
        val coarseMaxY = coarseMinY + coarseCell
        return fineMinX <= coarseMaxX &&
            fineMaxX >= coarseMinX &&
            fineMinY <= coarseMaxY &&
            fineMaxY >= coarseMinY
    }

    companion object {
        /** 方向向量判零阈值（与 `DoubleVec3` 的归一化阈值同一量级）。 */
        private const val DIRECTION_EPSILON = 1e-9

        /** 距离下限（米）：防止"块中心与眼重合"把误差算成无穷。 */
        private const val MIN_DISTANCE_M = 1.0

        /** 贪心细分的迭代上限（防御性；正常场景 200 步内收敛到 96 叶）。 */
        private const val MAX_REFINE_STEPS = 4096

        /** 平衡的轮数上限：每轮至少拆一块，超过这个轮数说明判据有问题。 */
        private const val MAX_BALANCE_ROUNDS = 32

        /** `ln(2)`，用于把"边长比"换成级别差。 */
        private const val LN_2 = 0.6931471805599453

        /** 种子级别上限：再细就说明地平距极小（贴地），种子过多会挤占近景预算。 */
        const val MAX_SEED_LEVEL = 12

        /** 地平距下限（米）：眼高趋 0 时地平距也趋 0，种子级别不能因此爆到 23 级。 */
        private const val MIN_SEED_HORIZON_M = 24.0

        /** 视锥外叶子的 `ringIndex` 占位值（正数 = 排在视锥内之后）。 */
        const val OUTSIDE_CONE_RING = 1

        /**
         * 几何地平距（米）：`R · arccos(R / (R + h))`。
         *
         * 5 m 眼高（地球）⇒ 7,980 m，与 `terrainChunk.glsl` 里记的"5 m 眼高看 8 km"同源。
         * 用于日志判据"覆盖够不够到地平线"，不参与选块。
         */
        fun horizonDistanceM(radiusM: Double, eyeAltitudeM: Double): Double {
            if (!(radiusM > 0.0)) return 0.0
            val altitude = max(eyeAltitudeM, 0.0)
            val ratio = (radiusM / (radiusM + altitude)).coerceIn(-1.0, 1.0)
            return radiusM * acos(ratio)
        }

        /**
         * 种子级别：块边长**略大于**地平距的最粗级别（`2^L ≤ faceEdge / horizon`）。
         *
         * 为什么卡在"≈ 地平距"：可见球冠半径就是地平距，种子取 3×3 恰好包住它；
         * 取更粗（如面根）会白付十几个级别的下降代价（96 槽位在到达球冠前就花光），
         * 取更细则会用几十个种子块平铺球冠、挤占近景精细块的预算。
         *
         * 地球 5 m 眼高：faceEdge = 10,007 km，地平 7.98 km ⇒ ratio = 1254 ⇒ L10（边长 9.8 km）。
         * 300 m 眼高：地平 61.8 km ⇒ L7（边长 78 km）。
         *
         * @return 0…[MAX_SEED_LEVEL]，保证 3×3 种子（`2^L ≥ 8` 时）能覆盖可见球冠
         */
        fun baseLevelFor(radiusM: Double, eyeAltitudeM: Double): Int {
            if (!(radiusM > 0.0)) return 0
            val horizon = max(horizonDistanceM(radiusM, eyeAltitudeM), MIN_SEED_HORIZON_M)
            val faceEdge = radiusM * PI / 2.0
            val ratio = faceEdge / horizon
            if (!(ratio > 1.0)) return 0
            val level = floor(ln(ratio) / LN_2).toInt()
            return level.coerceIn(0, MAX_SEED_LEVEL)
        }

        /**
         * 带**死区**的种子级别：持续下降时不要每越过一条边界就把整份计划换一次地址。
         *
         * ## 为什么需要它（BUG-0350 的 tile 路径形态）
         *
         * [baseLevelFor] 是纯 `floor`：离地高度每越过一条边界（地球 5 m 眼高附近是
         * 12.7 m / 6.4 m 一档），种子就细一级。种子一变，**3×3 根块全部换地址**，
         * 上一帧在画的块下一帧就"不在计划里" ⇒ 逐帧被淘汰，而新块要 1–3 s 才能上屏。
         * 结果是"越降越空"，接管门永远等不到。
         *
         * ## 判据（为什么是 0.25 级而不是百分比）
         *
         * `ln(ratio)/ln2` 是连续的"级别坐标"，边界是整数。要新级别被采纳，
         * 级别坐标必须**越过边界 0.25 级**（≈ 19% 的 `ratio` 余量，即再靠近 19% 才换）。
         * 于是同一条边界来回抖动时只会在"越过 19%"那一次换级，而不是每次擦边都换。
         *
         * ## 大跳必须直通
         *
         * 传送 / 跃迁 / 快速下降一次跨 ≥2 级时**直接取目标级别**：那种情况下保留旧种子会让
         * 细化阶段白付十几个 4 分叉、还没走到可见球冠槽位就光了（覆盖当场掉一档）。
         * 只有"±1 级内"的小幅变化才吃死区。
         *
         * @param radiusM 天体平均半径（米）
         * @param eyeAltitudeM 眼离平均球面高度（米）
         * @param previousBaseLevel 上一帧的种子级别；[NO_PREVIOUS_BASE_LEVEL] = 没有历史（首帧）
         * @return 本帧种子级别
         */
        fun baseLevelWithHysteresis(
            radiusM: Double,
            eyeAltitudeM: Double,
            previousBaseLevel: Int = NO_PREVIOUS_BASE_LEVEL,
        ): Int {
            val target = baseLevelFor(radiusM, eyeAltitudeM)
            if (previousBaseLevel == NO_PREVIOUS_BASE_LEVEL) return target
            if (previousBaseLevel < 0 || previousBaseLevel > MAX_SEED_LEVEL) return target
            val delta = target - previousBaseLevel
            if (delta >= 2 || delta <= -2) return target
            if (delta == 0) return target
            val horizon = max(horizonDistanceM(radiusM, eyeAltitudeM), MIN_SEED_HORIZON_M)
            val faceEdge = radiusM * PI / 2.0
            val ratio = faceEdge / horizon
            if (!(ratio > 1.0)) return target
            val levelCoordinate = ln(ratio) / LN_2
            // 变细：级别坐标必须越过目标级别的边界 MARGIN 级才采纳；变粗同理反向。
            return if (delta > 0) {
                if (levelCoordinate >= target + BASE_LEVEL_HYSTERESIS_LEVELS) target else previousBaseLevel
            } else {
                if (levelCoordinate < previousBaseLevel - BASE_LEVEL_HYSTERESIS_LEVELS) target else previousBaseLevel
            }
        }

        /** [baseLevelWithHysteresis] 的死区宽度（单位：级别）= 0.25 级 ≈ 19% 的距离余量。 */
        const val BASE_LEVEL_HYSTERESIS_LEVELS = 0.25

        /** `previousBaseLevel` 的"没有历史"占位值（负数，且不是合法级别）。 */
        const val NO_PREVIOUS_BASE_LEVEL = -1

        /** 排序用的"距离序"：先按块心到眼的距离，再按级别（稳定、可复现）。 */
        private fun epsilonRankOf(key: TerrainChunkKey, radiusM: Double, eye: DoubleVec3): Double {
            val center = key.centerDirection() * radiusM
            return (eye - center).length() - key.chunkEdgeM(radiusM) * 0.5
        }

        /** 椭球/球面近似下的"块对角半径"（米），只用于外部做保守距离时参考。 */
        fun tileRadiusM(key: TerrainChunkKey, radiusM: Double): Double {
            val edge = key.chunkEdgeM(radiusM)
            return sqrt(2.0) * edge * 0.5
        }
    }
}
