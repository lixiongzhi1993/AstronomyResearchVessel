package com.spacetraveler.surface.cdlod

import com.spacetraveler.celestial.terrain.SurfaceTerrain
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.surface.TerrainChunkKey
import kotlin.math.cos
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.max
import kotlin.math.sqrt

/**
 * CDLOD **节点选择**（纯函数，不 import 平台 SDK，JVM 可测）。
 *
 * ## 它回答的唯一问题
 *
 * 给定相机在天体坐标系里的位置，六面立方球四叉树（[TerrainChunkKey]）里**哪些节点这一帧该画**。
 * 选出来的节点集合是确定性的（同输入同输出），且相邻节点 LOD 差 ≤ 1（morph 只处理 2:1 过渡）。
 *
 * ## 判据（SpaceEngine / Taos 2026 同款，比"屏幕误差"简单且无投影奇点）
 *
 * ```
 * levelSize = node.chunkEdgeM(radius)              // 节点覆盖的地表弧长（米）
 * dist      = 节点最近点到相机的 3D 距离（米，球面位置不含高度）
 * subdivide = level < maxLevel && dist < levelSize * 0.5 * LOD_DIST_SCALE
 * ```
 *
 * **为什么必须用「最近点」而不是「中心」**（design §3.6 原文，实现曾偏离）：
 * morph 的 `lodEnd = levelSize × LOD_DIST_SCALE` 是「节点被淘汰」的阈值，而节点被淘汰
 * 由**最近点**判据决定（父节点最近点 ≥ 2×levelSize×0.5×scale 时不再细分）。若节点选择用
 * 中心距离、morph 用顶点（=最近点）距离，淘汰临界错位 ~levelSize，淘汰瞬间边界顶点
 * morphK 只有 ~0.3，奇顶点没收缩就换级 ⇒ 边界裂缝。
 *
 * `LOD_DIST_SCALE = 5`（与 morph 的 §3.3 常量约束共用）：`scale ≥ 4` 时距离判据
 * **自动保证**相邻节点 LOD 差 ≤ 1（见类尾推导），不需要额外的邻接修复遍。
 *
 * ## 与 v2 `TiledTerrainPlanner` 的差别
 *
 * v2 的瓦片流规划器按**屏幕空间误差**选节点、还带地速 / 滞回 / 父级兜底（`pinnedChunks`），
 * 服务于"每块一个 CPU 网格"的流式上传。v3 没有"块"这个对象了：选出来的只是实例列表
 * （transform + 16 float），**零顶点上传**，所以这里只保留最简距离判据，不做预算与滞回。
 *
 * ## 相机位置口径
 *
 * [cameraBodyM] 是天体坐标系里的**米**（相对天心）。高度场先忽略（用平均球面半径），
 * 节点含天底时取天底，否则取「四角 ∪ 四边大圆弧」里离天底最近的方向（[nearestDirection]）× `bodyRadiusM`，
 * 再算到相机的 3D 距离（[nearestSurfaceDistanceM]）。与 morph 的顶点距离同口径
 * （边界顶点就是最近点），保证淘汰临界与 morph 区间端点对齐。
 *
 * @property bodySeed 天体种子（节点地址的一部分）
 * @property bodyRadiusM 天体半径（米）
 * @property cameraBodyM 相机位置（天体坐标，米，相对天心）
 * @property maxLevel 最细级别（默认 [DEFAULT_MAX_LEVEL] = 18，v3 §5.1：最细块 ~38 m、
 *   9×9 网格下顶点间距 ~4.8 m，贴地质感由片元高频补，几何不必到厘米）
 * @property lodDistScale 距离分级系数（默认 [LOD_DIST_SCALE] = 5，与 morph 常量约束共用）
 * @property horizonMarginRad 地平线剔除的安全余量（弧度，默认 [HORIZON_CULL_MARGIN_RAD]）。
 *   它把"几何地平线"向外放宽，覆盖地形起伏（山比平均半径高）与立方球角点畸变，
 *   避免贴地时"近地平线的山整块 pop 进/出"。R1 MVP 用固定角余量；R2 起换成
 *   "球面 + 高度"的精确地平线（见 v3 §3.6）。
 * @property viewForwardBody 视野前向（天体固定系单位向量）。**以 VR 头显朝向为准**，
 *   不是舷窗法线：头显看得到的地形即使不在舷窗里也要画。传零向量或退化向量时关闭
 *   视锥分级（整片可见球冠按距离细分，向后兼容旧调用方与单测）。
 * @property viewHalfAngleRad 头显视野半角（弧度，默认 [VIEW_HEAD_HALF_ANGLE_RAD]）。
 *   细级范围 = 该半角 + [VIEW_DETAIL_BUFFER_RAD]（20°）。锥外不删除，只停止细分。
 */
class CdlodNodeSelector(
    private val bodySeed: Long,
    private val bodyRadiusM: Double,
    private val cameraBodyM: DoubleVec3,
    private val maxLevel: Int = DEFAULT_MAX_LEVEL,
    private val lodDistScale: Double = LOD_DIST_SCALE,
    private val horizonMarginRad: Double = HORIZON_CULL_MARGIN_RAD,
    private val viewForwardBody: DoubleVec3 = DoubleVec3.ZERO,
    private val viewHalfAngleRad: Double = VIEW_HEAD_HALF_ANGLE_RAD,
) {
    init {
        require(bodyRadiusM > 0.0 && bodyRadiusM.isFinite()) { "半径必须为正有限值：$bodyRadiusM" }
        require(maxLevel in 0..TerrainChunkKey.MAX_LEVEL) { "maxLevel 必须在 0..${TerrainChunkKey.MAX_LEVEL}：$maxLevel" }
        require(lodDistScale > 0.0) { "lodDistScale 必须为正：$lodDistScale" }
        require(horizonMarginRad >= 0.0) { "horizonMarginRad 必须非负：$horizonMarginRad" }
        require(viewHalfAngleRad in 0.0..(kotlin.math.PI / 2.0)) { "viewHalfAngleRad 必须在 0..π/2：$viewHalfAngleRad" }
    }

    // ── 地平线剔除（每帧只算一次，逐节点只做一次点积 + 一次 acos）──────────────

    /** 相机到天心的距离（米）。 */
    private val cameraDistM: Double = cameraBodyM.length()

    /** 相机是否在平均球面**之外**（在里/贴面时无从谈地平线，关掉剔除，避免误删可见地形）。 */
    private val canHorizonCull: Boolean = cameraDistM > bodyRadiusM

    /**
     * 天底方向（天心 → 相机，单位向量）。相机恰在天心时退化，取 +Z 兜底
     * （此时 [canHorizonCull] 也恒 false，该值不会被读到）。
     */
    private val nadirDir: DoubleVec3 =
        if (cameraDistM > NORMALIZE_EPSILON) cameraBodyM / cameraDistM else DoubleVec3.AXIS_Z

    /**
     * 几何地平线角（弧度）：从**天底方向**量到"视线与球面相切"的夹角。
     *
     * `acos(R / |camera|)`：贴地趋近 0（只看脚下一点），1 AU 处趋近 90°（看到半球）。
     * [canHorizonCull] 为 false 时取 0（不会被读）。
     */
    private val horizonAngleRad: Double =
        if (canHorizonCull) acos((bodyRadiusM / cameraDistM).coerceIn(0.0, 1.0)) else 0.0

    // ── 视锥分级（每帧只算一次；锥外留粗叶子，不删节点）────────────────────────

    /** 头显前向是否可用。零向量 = 不分级，整片按距离细分。 */
    private val canFrustumGrade: Boolean = viewForwardBody.lengthSquared() > NORMALIZE_EPSILON

    /** 细级锥轴（单位向量）；[canFrustumGrade] 为 false 时是零向量，不会被读到。 */
    private val viewAxis: DoubleVec3 =
        if (canFrustumGrade) viewForwardBody.normalized() else DoubleVec3.ZERO

    /**
     * 细级锥半角（弧度）= 头显半角 + 20° 缓冲。
     *
     * 缓冲盖住转头一帧和头显边缘：锥边界上的 LOD 落差留在画面外，
     * 屏内仍满足相邻叶子差 ≤ 1。上限 π：再宽就等于不分级。
     */
    private val detailHalfAngleRad: Double =
        (viewHalfAngleRad + VIEW_DETAIL_BUFFER_RAD).coerceIn(0.0, Math.PI)

    /**
     * 六面四叉树的**选中节点集合**（这一帧该画的实例）。
     *
     * 从 6 个 L0 根面出发，按距离判据递归细分，叶子即选中节点。
     * 返回顺序：先按面（0..5），面内按深度优先遍历顺序 —— 确定性，不依赖任何随机源。
     */
    fun selectNodes(): List<TerrainChunkKey> {
        val selected = ArrayList<TerrainChunkKey>()
        for (face in 0 until TerrainChunkKey.FACE_COUNT) {
            selectNode(TerrainChunkKey(bodySeed, face, level = 0, x = 0, y = 0), selected)
        }
        return selected
    }

    /** 递归细分一个节点；不细分就把它加进 [selected]。 */
    private fun selectNode(node: TerrainChunkKey, selected: MutableList<TerrainChunkKey>) {
        // 地平线剔除：整块（连同子树）都在几何地平线之下 → 球面自己挡住，直接跳过。
        // 先于距离判据做，是为了不再往下递归整棵看不见的子树。
        if (isBelowHorizon(node)) return
        // 视锥外：停止细分，把当前节点当成粗叶子留下。地平线以上的方向仍有几何，
        // 只是三角形更少；头显转过来之前，细级锥 + 20° 已经盖住即将入画的一圈。
        if (isOutsideDetailCone(node)) {
            selected += node
            return
        }

        val levelSizeM = node.chunkEdgeM(bodyRadiusM)
        // 最近点距离口径（design §3.6）：与 morph 的顶点距离（GLSL distance(cameraBody, dir*radiusM)）
        // 同口径。边界顶点就是最近点，节点被淘汰的临界与 morph 区间端点对齐，morphK=1 时无缝。
        val distM = nearestSurfaceDistanceM(node)
        val subdivide =
            node.level < maxLevel && distM < levelSizeM * 0.5 * lodDistScale
        if (subdivide) {
            for (child in node.children()) selectNode(child, selected)
        } else {
            selected += node
        }
    }

    /**
     * 该节点是否**整个**落在几何地平线之下（相机看不到，应剔除）。
     *
     * 判据分两步：
     * 1. **脚下点在节点内** → 一定可见（节点包含天底），不剔。这一步不能省：
     *    立方球的面心附近，节点中心被"拉"向面心，中心到「面心侧角点」的张角可达
     *    名义半宽的 ~1.8 倍（面心映射 1 参数单位 ≈ 1 弧度，名义是 π/4）。用
     *    "中心 + 名义半宽"判会把**包含天底**的节点误剔（正是 R1-E 首版踩到的坑）。
     * 2. 否则，节点是球面凸四边形，离天底最近的点可能在**角**上，也可能在**边**上：
     *    四角 + 四条边的大圆弧最近点，只要有一个在地平线之上
     *    （`dot(最近点, 天底) > cos(地平线角 + 余量)`）就保留。
     *
     * **为什么必须查边**（2026-12-13 实测根因）：天底靠近某个面共享边时，相邻面
     * 四个角都落在地平线之下（大块角点张角 ~35°），但共享边本身离天底只有几度、
     * 清晰可见 —— "离天底最近的点必在角上"是错的，球面凸四边形离外部点最近的点
     * 常落在边上。只查四角会把可见的整面误剔、露出天空。
     *
     * `cos(地平线角 + 余量)`：几何地平线 `acos(R/|camera|)` 之外再加 [horizonMarginRad]，
     * 覆盖地形起伏（山比平均半径高）造成的"看得见但几何地平线说看不到"。
     */
    private fun isBelowHorizon(node: TerrainChunkKey): Boolean {
        if (!canHorizonCull) return false
        if (TerrainChunkKey.containing(bodySeed, nadirDir, node.level) == node) return false
        val cosHorizon = cos(horizonAngleRad + horizonMarginRad)
        // 四角
        for (u in CORNER_FRACTIONS) for (v in CORNER_FRACTIONS) {
            if (DoubleVec3.dot(node.directionAt(u, v), nadirDir) > cosHorizon) return false
        }
        // 四边的大圆弧最近点（补角判据漏掉的"边上最近点"）
        val c00 = node.directionAt(0.0, 0.0)
        val c10 = node.directionAt(1.0, 0.0)
        val c01 = node.directionAt(0.0, 1.0)
        val c11 = node.directionAt(1.0, 1.0)
        for (edge in arrayOf(c00 to c10, c01 to c11, c00 to c01, c10 to c11)) {
            val (a, b) = edge
            if (DoubleVec3.dot(closestOnArc(a, b, nadirDir), nadirDir) > cosHorizon) return false
        }
        return true
    }

    /**
     * 该节点是否**整个**落在细级锥之外（应停止细分，作为粗叶子留下）。
     *
     * ## 不是剔除
     *
     * 返回 true 时调用方把节点写入选中列表，不再递归。地平线以上因此没有洞。
     * 细级锥 = 头显半角 + [VIEW_DETAIL_BUFFER_RAD]。锥内仍按距离细分到 [maxLevel]。
     *
     * ## 为什么从相机看，不从天心看
     *
     * 贴地时从天心看可见球冠只有 `acos(R/(R+h))` ≈ 0.1°，视线里却是将近 90° 的地面。
     * 用球面方向做点积会把脚下误判成锥外。这里的夹角是
     * `normalize(表面点 − camera)` 与 [viewAxis] 的夹角。
     *
     * ## 保守性（宁可多细分，不可把细级锥内收成粗叶子）
     *
     * 1. 头显射线打中该节点 → 一定在锥内。
     * 2. 否则只看边界样本（四角 + 每边 7 个内点）。球面凸四边形上，射线不命中时
     *    离视轴最近的点在边界上。样本之间还有空隙，所以要求最近样本比细级半角
     *    再远出半个采样间隔，空隙才扫不进锥内。
     * 不能再把「整条边长」加成角半径：贴地 10 m 时一块 2 km 的节点从相机看角半径是 90°，
     * 加进 70° 之后连正背后的地面也会被判成「可能在锥内」，分级等于没做。
     */
    private fun isOutsideDetailCone(node: TerrainChunkKey): Boolean {
        if (!canFrustumGrade) return false
        if (viewRayHitsNode(node)) return false
        var nearestCos = -1.0
        fun consider(dir: DoubleVec3) {
            val cosine = cosAngleFromCamera(dir)
            if (cosine > nearestCos) nearestCos = cosine
        }
        for (u in CORNER_FRACTIONS) for (v in CORNER_FRACTIONS) {
            consider(node.directionAt(u, v))
        }
        for (t in EDGE_SAMPLE_FRACTIONS) {
            consider(node.directionAt(t, 0.0))
            consider(node.directionAt(t, 1.0))
            consider(node.directionAt(0.0, t))
            consider(node.directionAt(1.0, t))
        }
        val center = node.centerDirection() * bodyRadiusM
        val dist = (center - cameraBodyM).length()
        if (dist < NORMALIZE_EPSILON) return false
        val nodeAngularRad = asin((node.chunkEdgeM(bodyRadiusM) / dist).coerceIn(0.0, 1.0))
        // 每边 8 段（7 个内点 + 两端角）。半段是样本之间弧还可能靠近视轴的上限。
        val halfSampleStepRad = nodeAngularRad / EDGE_SAMPLE_SEGMENTS
        val cosThreshold = cos((detailHalfAngleRad + halfSampleStepRad).coerceAtMost(Math.PI))
        return nearestCos < cosThreshold
    }

    /**
     * 头显前向射线是否打在该节点覆盖的球面上。
     *
     * 只取相机前方的近交点（`t > 0`）。抬头时射线不碰球面，返回 false，
     * 地面改由边界样本判成锥外粗叶子，不会被删掉。
     */
    private fun viewRayHitsNode(node: TerrainChunkKey): Boolean {
        val cv = DoubleVec3.dot(cameraBodyM, viewAxis)
        val radiusSq = bodyRadiusM * bodyRadiusM
        val disc = cv * cv - (cameraDistM * cameraDistM - radiusSq)
        if (disc < 0.0) return false
        val sqrtDisc = sqrt(disc)
        val near = -cv - sqrtDisc
        val far = -cv + sqrtDisc
        val t = when {
            near > RAY_HIT_EPSILON_M -> near
            far > RAY_HIT_EPSILON_M -> far
            else -> return false
        }
        val hitDir = (cameraBodyM + viewAxis * t).normalized()
        return TerrainChunkKey.containing(bodySeed, hitDir, node.level) == node
    }

    /**
     * 从相机看向球面方向 [dir] 时，与视轴夹角的余弦。
     *
     * 越大越靠近视轴中心。相机就在该表面点上时返回 1（视为锥内）。
     */
    private fun cosAngleFromCamera(dir: DoubleVec3): Double {
        val to = dir * bodyRadiusM - cameraBodyM
        val len2 = to.lengthSquared()
        if (len2 < NORMALIZE_EPSILON) return 1.0
        return DoubleVec3.dot(to, viewAxis) / sqrt(len2)
    }

    /**
     * 节点球面四边形上离相机最近的**方向**（内部天底或边界上 `dot(dir, nadir)` 最大者）。
     *
     * 与 [isBelowHorizon] 遍历同一组候选点（四角 + 四边 closestOnArc），只是这里记录
     * 离天底最近的那一个。球面凸四边形离外部点最近的点**可能落在角上也可能落在边上**，
     * 所以四角 + 四边都要查（2026-12-13 地平线漏剔的教训同样适用于最近点）。
     */
    private fun nearestDirection(node: TerrainChunkKey): DoubleVec3 {
        // 天底在块内时最短距离就是离地高度；仅搜索边界会在父节点提前停止细分。
        if (TerrainChunkKey.containing(bodySeed, nadirDir, node.level) == node) return nadirDir
        var best = node.directionAt(0.0, 0.0)
        var bestDot = DoubleVec3.dot(best, nadirDir)
        for (u in CORNER_FRACTIONS) for (v in CORNER_FRACTIONS) {
            val d = node.directionAt(u, v)
            val dot = DoubleVec3.dot(d, nadirDir)
            if (dot > bestDot) { best = d; bestDot = dot }
        }
        val c00 = node.directionAt(0.0, 0.0)
        val c10 = node.directionAt(1.0, 0.0)
        val c01 = node.directionAt(0.0, 1.0)
        val c11 = node.directionAt(1.0, 1.0)
        for (edge in arrayOf(c00 to c10, c01 to c11, c00 to c01, c10 to c11)) {
            val p = closestOnArc(edge.first, edge.second, nadirDir)
            val dot = DoubleVec3.dot(p, nadirDir)
            if (dot > bestDot) { best = p; bestDot = dot }
        }
        return best
    }

    /**
     * 节点到相机的**最近点 3D 距离**（米，球面位置不含地形高度）。
     *
     * design §3.6 的节点选择口径「相机到节点最近点的 3D 距离」。与 morph 的顶点距离
     * （GLSL `distance(cameraBody, dir*radiusM)`）同口径：节点边界顶点就是最近点，
     * 淘汰临界与 morph 区间端点对齐，避免「中心距离」口径下淘汰瞬间 morph 未完成（裂缝）。
     */
    private fun nearestSurfaceDistanceM(node: TerrainChunkKey): Double =
        (nearestDirection(node) * bodyRadiusM).distanceTo(cameraBodyM)

    /**
     * 大圆弧 `[a]→[b]`（两个**单位向量**端点）上离 [nadir] 最近的点（单位向量）。
     *
     * 大圆弧所在大圆的平面法向 = `normalize(a × b)`；[nadir] 投影到该平面再归一化即
     * 圆上最近点。若投影点落在短弧 `a→b` 之外（解出的 `α`/`β` 有一个为负），则最近点
     * 退回较近的那个端点。
     */
    private fun closestOnArc(a: DoubleVec3, b: DoubleVec3, nadir: DoubleVec3): DoubleVec3 {
        val normal = a.cross(b).normalized()
        val projected = nadir - normal * DoubleVec3.dot(nadir, normal)
        if (projected.lengthSquared() < 1e-20) return a // nadir 垂直于大圆平面：弧上所有点等距
        val p = projected.normalized()
        // 解 p = α·a + β·b（在大圆平面内，a、b 是基）
        val ab = DoubleVec3.dot(a, b)
        val pa = DoubleVec3.dot(p, a)
        val pb = DoubleVec3.dot(p, b)
        val det = 1.0 - ab * ab
        if (det < 1e-12) return if (pa >= pb) a else b // a、b 共线退化
        val alpha = (pa - ab * pb) / det
        val beta = (pb - ab * pa) / det
        return if (alpha >= 0.0 && beta >= 0.0) p else if (pa >= pb) a else b
    }

    companion object {
        /**
         * 距离分级系数（与 morph 的 §3.3 常量约束共用同一个值）。
         *
         * Taos 2026 约束：`scale * (0.5 - MORPH_ZONE) > √2`。`5 × (0.5 − 0.15) = 1.75 > 1.414`，
         * 余量舒适；同时 `scale ≥ 4` 保证距离判据下相邻节点 LOD 差 ≤ 1（见 [CdlodMorph] 类尾推导）。
         */
        const val LOD_DIST_SCALE = 5.0

        /** morph 区占分级距离的比例（[CdlodMorph.MORPH_ZONE]，此处列出方便调用方一处引用）。 */
        const val MORPH_ZONE = 0.15

        /**
         * 最细四叉树级别（v3 §5.1）。
         *
         * 18：地球半径下 L18 块边长 = `6 371 km × (π/2) / 2^18 ≈ 38.2 m`，
         * 9×9 网格下顶点间距 ≈ 4.8 m。贴地质感（≤ 0.42 m 波长）由片元高频法线扰动补，
         * 几何不必到厘米（first-principles P2 判据，不是"几何越细越好"）。
         */
        const val DEFAULT_MAX_LEVEL = 18

        /**
         * 地平线剔除的**兜底**角余量（弧度）。`0.0524 ≈ 3.0°`。
         *
         * 只用于**无半径信息**的默认构造（单测 / 旧调用方）。生产路径必须按天体半径
         * 动态算（[horizonMarginFor]），不能写死这个值：它是按**地球半径**（6371 km）和
         * 过小的峰值（8.4 km）算的，小半径天体（火星/月球）上同样峰值张角更大。
         *
         * 为什么需要余量：它把"几何地平线"往外放宽，覆盖**地形起伏**（山比平均半径高，
         * 看得见但几何地平线说看不到），避免贴地时"远山缺块"（2026-12-13 真机实测）。
         *
         * 这不是终态 —— 固定角余量对"大节点（远处覆盖面积大，可能藏 >3σ 高峰）"仍会漏，
         * 且近处多留了不必要实例。终态是"球面 + 高度"的精确地平线
         * （每节点采样最大高度判可见，v3 §3.6），本常量到那时再降回小值。
         */
        const val HORIZON_CULL_MARGIN_RAD = 0.0524

        /**
         * 头显视野半角（弧度）：`50°`。
         *
         * `RenderTargetClassifier` 记真机头显约 100° 全角（半角 50°），整墙舷窗约 90° 全角。
         * 分级轴是头显，不是舷窗：舷窗外、仍落在头显视锥里的地形保持细级。
         */
        const val VIEW_HEAD_HALF_ANGLE_RAD: Double = 50.0 * kotlin.math.PI / 180.0

        /**
         * 细级锥在头显半角之外再加的缓冲（弧度）：`20°`。
         *
         * 开发人员指定。缓冲内仍按距离细分，使 LOD 落差落在头显画面外；
         * 转头不足 20° 时，新进入画面的地面已经是细级。锥外只停细分，不删节点。
         */
        const val VIEW_DETAIL_BUFFER_RAD: Double = 20.0 * kotlin.math.PI / 180.0

        /**
         * 几何段 3σ 峰值（米）：`3 × [SurfaceTerrain.reliefSigmaMeters]`。
         *
         * 顶点着色器 `cdlodVertex.glsl` 的 `cdHeight` 是 12 段频带（振幅 3000…0.060 m，
         * ΣA²≈1.568e7，1σ≈3.96 km），3σ≈11.88 km —— 高斯分布下盖住 99.7% 样本，
         * 超出的部分由 `TerrainHeightField.amplitudeM` 夹紧。地平线剔除余量按这个值算，
         * 不按"视觉上最大的山"算（那是观感，不是状态判据）。
         */
        val PEAK_HEIGHT_M: Double = 3.0 * SurfaceTerrain.reliefSigmaMeters

        /**
         * 按天体半径算地平线剔除余量（弧度）：盖住 [PEAK_HEIGHT_M] 的 3σ 起伏。
         *
         * 山峰在地平线上方的额外张角 = `acos(R/(R+h_peak))`，随半径缩小而变大：
         * 同样 11.9 km 峰值，地球（R=6371 km）3.50°、火星（R=3390 km）4.79°、
         * 月球（R=1737 km）6.68°。写死一个角度（见 [HORIZON_CULL_MARGIN_RAD]）会在
         * 小半径天体上把远山整块剔除。
         */
        fun horizonMarginFor(bodyRadiusM: Double): Double =
            acos((bodyRadiusM / (bodyRadiusM + PEAK_HEIGHT_M)).coerceIn(0.0, 1.0))

        /** 节点的四个角（块内归一化 `(u,v)` 进度 0 与 1 的组合），地平线剔除逐角判。 */
        private val CORNER_FRACTIONS = doubleArrayOf(0.0, 1.0)

        /** 边上的内点（不含端点）。8 段采样，半段张角留在 20° 缓冲里，不进头显画面。 */
        private val EDGE_SAMPLE_FRACTIONS = doubleArrayOf(
            0.125, 0.25, 0.375, 0.5, 0.625, 0.75, 0.875,
        )

        /** 一条边被切成几段。与 [EDGE_SAMPLE_FRACTIONS] 的间隔一致（8 段 = 7 个内点）。 */
        private const val EDGE_SAMPLE_SEGMENTS = 8.0
    }
}

/** 射线打到球面的最近距离（米）。小于此值视为相机贴在交点上，不当成命中前方地形。 */
private const val RAY_HIT_EPSILON_M = 1e-3

/** 判零阈值：与 [DoubleVec3.normalized] 同一量级，仅用于天底方向的退化保护。 */
private const val NORMALIZE_EPSILON = 1e-12

/**
 * CDLOD **morph** 参数（纯函数，与 [CdlodNodeSelector] 共用同一组常量）。
 *
 * ## morph 的数学（Taos 2026 同款）
 *
 * 顶点着色器里每个**奇索引顶点**向最近的**偶索引顶点**弯曲（CDLOD 的 8 三角 → 2 三角退化）：
 *
 * ```
 * lodEnd   = levelSize * LOD_DIST_SCALE          // 本节点被淘汰（换更粗一级）的距离
 * lodStart = lodEnd * (1 - MORPH_ZONE)           // morph 开始的距离
 * t        = clamp((dist - lodStart) / max(lodEnd - lodStart, 1e-4), 0, 1)
 * morphK   = smoothstep(lodStart, lodEnd, dist)  // t²(3−2t)，端点导数为 0（C1 连续）
 * finalPos = mix(finePos, evenPos, morphK)       // morphK=1 时奇顶点完全落到偶顶点上
 * ```
 *
 * ## 常量约束（缺失即出 1-texel 边界裂缝）
 *
 * 一个粗节点是叶子（不再细分）当它的最近点距离 ≥ `0.5 · size · scale`；它的最远角比最近点
 * 多 `√2 · size`。要让最远角在 morph 区**完成之前**就进入 morph 区（否则换级瞬间有裂缝），
 * 需要 `0.5·size·scale + √2·size < (1 − morph_zone)·size·scale`，即 `scale·(0.5 − morph_zone) > √2`。
 * `scale=5, morph_zone=0.15` 给 `1.75 > 1.414`。**改这两个常量必须重算这条不等式。**
 *
 * ## 相邻节点 LOD 差 ≤ 1 的推导（为什么距离判据自动成立）
 *
 * 节点 A（边长 s）细分的条件是 `dist_A < 0.5·s·scale`（dist 都是最近点距离）。A 的相邻同级
 * 节点 B（边长 s）**不**细分的条件是 `dist_B ≥ 0.5·s·scale`。A 的边界子节点 C（边长 s/2，
 * 贴共享边）的最近点候选集是 B 最近点候选集（整条共享边）的子集 ⇒ `dist_C ≥ dist_B`。
 * C 要再细分需 `dist_C < 0.5·(s/2)·scale = 0.25·s·scale`，但 `dist_C ≥ dist_B ≥ 0.5·s·scale`，
 * 而 `0.5·s·scale > 0.25·s·scale` ⇒ C 必不细分。所以任何情况下相邻节点最多差 1 级，
 * morph（只处理 2:1）覆盖全部过渡，**不需要 T-junction 修复**。这个推导在最近点口径下
 * **严格成立**（不需要旧中心距离口径里「中心距 ≤ s」的近似）。
 */
object CdlodMorph {

    /** morph 区占分级距离的比例（见 [CdlodNodeSelector.MORPH_ZONE]）。 */
    const val MORPH_ZONE = 0.15

    /**
     * 某节点的 morph 区间 `[lodStart, lodEnd]`（米，都是"到相机的距离"口径）。
     *
     * @param levelSizeM 该节点覆盖的地表弧长（米）
     * @param lodDistScale 距离分级系数（与 [CdlodNodeSelector.LOD_DIST_SCALE] 一致）
     */
    fun morphRange(levelSizeM: Double, lodDistScale: Double = CdlodNodeSelector.LOD_DIST_SCALE): MorphRange {
        val lodEnd = levelSizeM * lodDistScale
        val lodStart = lodEnd * (1.0 - MORPH_ZONE)
        return MorphRange(lodStartM = lodStart, lodEndM = lodEnd)
    }

    /**
     * 逐顶点的 morph 因子 `0..1`（顶点着色器里按每个顶点自己的 dist 算）。
     *
     * `0` = 细级（奇顶点留在原位），`1` = 已完全 morph 到粗级（奇顶点与偶顶点重合）。
     *
     * @param distM 顶点到相机的 3D 距离（米）。**口径必须是「球面距离」（不含地形高度）**：
     *   与 GLSL `cdlodVertex` 的 `distance(cameraBody, dir*radiusM)`、以及节点选择的
     *   [CdlodNodeSelector] `distM` 同口径。地形高度若算进 dist，脚下细块的高山顶点
     *   会被误判为"远处"而 morphK 拉满，块内畸变（2026-12-13 实测根因）。
     * @param levelSizeM 该节点覆盖的地表弧长（米）
     */
    fun morphFactor(
        distM: Double,
        levelSizeM: Double,
        lodDistScale: Double = CdlodNodeSelector.LOD_DIST_SCALE,
    ): Double {
        val range = morphRange(levelSizeM, lodDistScale)
        val span = max(range.lodEndM - range.lodStartM, 1e-4)
        // smoothstep（GLSL smoothstep 同构）：t²(3−2t)，C1 连续、端点导数为 0，
        // morph 起止无突变。与 GLSL `cdlodVertex` 的 `smoothstep(lodStart, lodEnd, dist)` 位对位。
        val t = ((distM - range.lodStartM) / span).coerceIn(0.0, 1.0)
        return t * t * (3.0 - 2.0 * t)
    }
}

/** morph 区间：`[lodStartM, lodEndM]`（米，到相机的距离口径）。 */
data class MorphRange(val lodStartM: Double, val lodEndM: Double)
