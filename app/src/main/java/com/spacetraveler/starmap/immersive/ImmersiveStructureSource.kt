package com.spacetraveler.starmap.immersive

import com.spacetraveler.math.Vec3
import com.spacetraveler.starmap.ChartCatalog
import com.spacetraveler.starmap.ChartPlanetarySystem
import com.spacetraveler.starmap.ChartStarField
import com.spacetraveler.starmap.ChartUniverse
import com.spacetraveler.starmap.ChartVector
import com.spacetraveler.universe.blackbodySrgb
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sqrt

/**
 * 把星表 / 程序化宇宙翻译成[沉浸星图]的结构表（纯领域，零 SDK）。
 *
 * ## 展开链（2026-12-04 需求星图第 1–7 条的完整阶梯）
 *
 * | 当前展开的容器 | 内容层 | 立方体里的光点 | 数据来源 |
 * | --- | --- | --- | --- |
 * | 微波背景壳 | 可观测宇宙（一次真实展开） | 星系团区域 | Cosmicflows-4（`ChartUniverse.sampleGroups`） |
 * | 可观测宇宙 | 星系团 | 星系团 | 同上 |
 * | 一个星系团 | 星系 | 星系 | `ChartStarField.headStars`（成员星系） |
 * | 一个星系 | 行星系 | 行星系 | 确定性螺旋 + 星场 |
 * | 一个行星系 | 天体 | 天体 | `ChartPlanetarySystem.of` |
 *
 * 这条链与 `ChartUniverse.targetsOf` 同源：光点就是**能被锁定的目标**，
 * 不会出现"看得见却锁不上"的光点。
 *
 * ## 坐标
 *
 * 输出全部是**立方体本地坐标**（原点在立方体中心，米）。层级内部的相对位置
 * 由真实数据的方向 / 距离比决定，再用 [FILL_FRACTION] 缩到立方体内侧：
 * 贴面的光点会被六个平面裁掉一半，看起来像"缺了一块"。
 */
object ImmersiveStructureSource {

    /** 光点只铺到立方体内侧的 86%：贴面光点会被六面裁剪切成半颗。 */
    const val FILL_FRACTION: Double = 0.86

    /** 可观测宇宙层最多画多少个星系团区域。 */
    const val MAX_CLUSTERS: Int = 160

    /** 一个星系团里最多画多少个星系。 */
    const val MAX_GALAXIES: Int = com.spacetraveler.starmap.StarMapTargets.MAX_MEMBER_GALAXIES

    /** 一个星系里最多画多少个行星系。 */
    const val MAX_SYSTEMS: Int = 24

    /** 一个行星系里最多画多少颗天体。 */
    const val MAX_BODIES: Int = 12

    /** 星系团光点的基准半径（米）。 */
    private const val CLUSTER_DOT_RADIUS_M: Float = 0.008f

    /** 星系光点 / 行星系光点的基准半径（米）。 */
    private const val GALAXY_DOT_RADIUS_M: Float = 0.009f
    private const val SYSTEM_DOT_RADIUS_M: Float = 0.010f

    /** 星系团光点半径随成员数的最大放大。 */
    private const val CLUSTER_RADIUS_MEMBER_GAIN: Float = 0.010f

    /** 成员数归一化上限。 */
    private const val CLUSTER_MEMBER_SATURATION: Float = 2000f

    /**
     * 当前容器内部的结构表。
     *
     * @param container 当前展开的结构；`null` = 还在壳态（没有可点选的光点）
     * @param params 几何参数（决定内容和立方体尺寸）
     * @param catalog 星系群表；`null` = 还没读完（返回空表，不造点）
     * @return 光点结构（已按层级过滤，直接交给 `ImmersiveSceneBuilder`）
     */
    fun structuresOf(
        container: ImmersiveStructure?,
        params: ImmersiveChartParams,
        catalog: ChartCatalog?,
    ): List<ImmersiveStructure> {
        val current = container ?: return emptyList()
        val fillRadius = params.cubeHalfEdgeM * FILL_FRACTION
        return when (current.tier) {
            // 微波背景直接展开时也走宇宙网（兼容旧调用：状态机正常会先换成可观测宇宙）
            ImmersiveTier.COSMIC_MICROWAVE_BACKGROUND,
            ImmersiveTier.OBSERVABLE_UNIVERSE,
            -> clustersOf(catalog, fillRadius, parentId = current.id)
            ImmersiveTier.GALAXY_CLUSTER -> galaxiesOf(current, fillRadius)
            ImmersiveTier.GALAXY -> systemsOf(current, fillRadius)
            ImmersiveTier.PLANETARY_SYSTEM -> bodiesOf(current, fillRadius)
            // 天体是终点层：没有内部
            ImmersiveTier.CELESTIAL_BODY -> emptyList()
        }
    }

    /**
     * 可观测宇宙层：星系团区域。
     *
     * 距离按本批最远距离归一化：最近的群靠近立方体中心，最远的贴 [fillRadius]。
     */
    private fun clustersOf(
        catalog: ChartCatalog?,
        fillRadius: Double,
        parentId: String,
    ): List<ImmersiveStructure> {
        if (catalog == null || catalog.groups.isEmpty()) return emptyList()
        val sampled = ChartUniverse.sampleGroups(catalog, MAX_CLUSTERS)
        if (sampled.isEmpty()) return emptyList()
        return sampled.map { cluster(it, catalog.maxDistanceMpc, fillRadius, parentId) }
    }

    /** 搜索/定位也能访问抽样之外的群。分母固定取全表上限，确保落点与展示使用同一坐标。 */
    fun cluster(
        group: com.spacetraveler.starmap.GalaxyGroupRecord,
        furthest: Double,
        fillRadius: Double,
        parentId: String,
    ): ImmersiveStructure {
        val fraction = (group.memberCount / CLUSTER_MEMBER_SATURATION).coerceIn(0f, 1f)
        return ImmersiveStructure(
            id = clusterId(group.pgc),
            tier = ImmersiveTier.GALAXY_CLUSTER,
            name = "星系团 PGC ${group.pgc}",
            centerM = spherePoint(group.positionMpc, furthest.coerceAtLeast(1e-9), fillRadius),
            radiusM = (CLUSTER_DOT_RADIUS_M + fraction * CLUSTER_RADIUS_MEMBER_GAIN).toDouble(),
            expandable = true,
            coordinatesLabel = "PGC ${group.pgc} · ${"%.1f".format(group.positionMpc.length())} Mpc",
            parentId = parentId,
        )
    }

    /**
     * 一个星系团内部：成员星系。
     *
     * 用星场光点的**方向**当成员星系的位置：星表没有成员星系表，程序化星场是项目里
     * 唯一"同一个 PGC 得到同一份几何"的来源（算法来源见 `algorithm-provenance.mdc`）。
     */
    private fun galaxiesOf(cluster: ImmersiveStructure, fillRadius: Double): List<ImmersiveStructure> {
        val pgc = pgcOf(cluster.id) ?: return emptyList()
        val stars = ChartStarField.headStars(pgc, MAX_GALAXIES)
        if (stars.isEmpty()) return emptyList()
        val furthest = stars.maxOf { it.offsetMpc.length() }
        if (furthest <= 0.0) return emptyList()
        val result = ArrayList<ImmersiveStructure>(stars.size)
        for (star in stars) {
            result += ImmersiveStructure(
                id = galaxyId(pgc, star.index),
                tier = ImmersiveTier.GALAXY,
                name = "星系 ${star.index}",
                centerM = spherePoint(star.offsetMpc, furthest, fillRadius),
                radiusM = GALAXY_DOT_RADIUS_M.toDouble(),
                spectrumKelvin = kelvinOf(star.red, star.green, star.blue),
                expandable = true,
                coordinatesLabel = "PGC $pgc · 星系 ${star.index}",
                parentId = cluster.id,
            )
        }
        return result
    }

    /**
     * 一个星系内部：行星系。
     *
     * 位置沿**两条对数旋臂**铺开（与预览里的兜底螺旋同一套参数），于是"点开星系预览"
     * 与"展开后看到的行星系分布"是同一幅图，不会换脸。
     */
    private fun systemsOf(galaxy: ImmersiveStructure, fillRadius: Double): List<ImmersiveStructure> {
        val pgc = pgcOf(galaxy.id) ?: return emptyList()
        val galaxyIndex = galaxyIndexOf(galaxy.id) ?: 0
        val seed = galaxy.id.hashCode().toLong()
        val disk = ImmersiveDisk(seed)
        val result = ArrayList<ImmersiveStructure>(MAX_SYSTEMS)
        for (index in 0 until MAX_SYSTEMS) {
            val position = spiralPoint(disk, index, MAX_SYSTEMS, fillRadius)
            // 每颗恒星的光谱由 PGC + 序号确定（与旧星图的星场同源）
            val (red, green, blue) = proceduralStarColor(pgc, index)
            result += ImmersiveStructure(
                id = systemId(pgc, galaxyIndex, index),
                tier = ImmersiveTier.PLANETARY_SYSTEM,
                name = "行星系 ${index + 1}",
                centerM = position,
                radiusM = SYSTEM_DOT_RADIUS_M.toDouble(),
                spectrumKelvin = kelvinOf(red, green, blue) ?: DEFAULT_STAR_KELVIN,
                expandable = true,
                coordinatesLabel = "PGC $pgc · 星系 $galaxyIndex · 行星系 ${index + 1}",
                parentId = galaxy.id,
            )
        }
        return result
    }

    /**
     * 一个行星系内部：天体。
     *
     * 位置与轨道比例都来自 `ChartPlanetarySystem`：`orbitFraction` = 轨道半径 / 最外层，
     * 正半径标记稳定轨道。轨道环和小球使用同一个投影后的中心距离。
     */
    private fun bodiesOf(system: ImmersiveStructure, fillRadius: Double): List<ImmersiveStructure> {
        val pgc = pgcOf(system.id) ?: return emptyList()
        val galaxyIndex = galaxyIndexOf(system.id) ?: 0
        val systemIndex = systemIndexOf(system.id) ?: 0
        val expanded = ChartPlanetarySystem.of(pgc, systemIndex)
        val bodies = expanded.bodies.take(MAX_BODIES)
        if (bodies.isEmpty()) return emptyList()
        val furthest = max(expanded.outerRadiusAu(), 1e-6)
        val normal = with(expanded.axisY) { Vec3(x.toFloat(), y.toFloat(), z.toFloat()) }
        val result = ArrayList<ImmersiveStructure>(bodies.size)
        for ((index, body) in bodies.withIndex()) {
            val planar = expanded.axisX * body.positionAu.x + expanded.axisZ * body.positionAu.z
            val orbitFraction = (body.orbitRadiusAu / furthest).coerceIn(0.0, 1.0)
            val id = bodyId(pgc, galaxyIndex, systemIndex, index)
            val star = index < expanded.multiplicity
            val color = with(body.color) { ImmersiveFogColor(get(0) / 255f, get(1) / 255f, get(2) / 255f) }
            // 仅改变示意图的径向刻度。保留 AU 比供导航使用，稠密内圈按平方根展开。
            val distance = sqrt((planar.length() / furthest).coerceIn(0.0, 1.0)) * fillRadius
            val center = planar.normalized() * distance
            val radius = if (star) 0.020 else 0.010 + body.radiusAu * 0.52
            result += ImmersiveStructure(
                id = id,
                tier = ImmersiveTier.CELESTIAL_BODY,
                name = if (!star) "天体 $index" else if (index == 0) "恒星" else "恒星 ${index + 1}",
                centerM = Vec3(center.x.toFloat(), center.y.toFloat(), center.z.toFloat()),
                radiusM = minOf(radius, fillRadius * 0.032),
                body = ImmersiveBody(
                    ImmersivePreviewFactory.seedOf(id), color,
                    if (star) ImmersiveSurfaceKind.STAR else ImmersiveSurfaceKind.ROCK, normal,
                ),
                spectrumKelvin = kelvinOf(body.color[0], body.color[1], body.color[2]),
                expandable = false,
                coordinatesLabel = "PGC $pgc · 星系 $galaxyIndex · 行星系 ${systemIndex + 1} · 天体 $index",
                orbitFraction = orbitFraction,
                parentId = system.id,
            )
        }
        return result
    }

    /**
     * 方向 + 距离比 → 立方体本地坐标。
     *
     * @param offset 真实偏移（任意单位，与 [furthest] 同单位）
     * @param furthest 本批最大偏移（> 0）
     * @param fillRadius 显示半径（米）
     */
    private fun spherePoint(offset: ChartVector, furthest: Double, fillRadius: Double): Vec3 {
        val direction = offset.normalized()
        val distanceRatio = (offset.length() / furthest).coerceIn(0.0, 1.0)
        val radius = distanceRatio * fillRadius
        return Vec3(
            (direction.x * radius).toFloat(),
            (direction.y * radius).toFloat(),
            (direction.z * radius).toFloat(),
        )
    }

    /**
     * 两条对数旋臂上的第 [index] 个点（确定性）。
     *
     * 与 `ImmersivePreviewFactory` 的兜底螺旋同一套口径：预览先看到什么，
     * 展开后就是什么。
     */
    private fun spiralPoint(disk: ImmersiveDisk, index: Int, total: Int, fillRadius: Double): Vec3 {
        val random = ProceduralRandom(disk.seed + index * 7919L)
        val t = (index + 0.5) / total.coerceAtLeast(1)
        val radial = 0.14 + 0.86 * sqrt(t)
        val thickness = (random.nextUnit() - 0.5) * 0.09 * (1.2 - radial * 0.6)
        return disk.point(index % 2, radial * FILL_FRACTION, (random.nextUnit() - 0.5) * 0.32, thickness) *
            (fillRadius / FILL_FRACTION).toFloat()
    }

    /** 程序化恒星显示色：由 PGC + 序号决定，越靠外的行星系越冷。 */
    private fun proceduralStarColor(pgc: Int, index: Int): Triple<Int, Int, Int> {
        val random = ProceduralRandom(pgc.toLong() * 7919L + index.toLong())
        val roll = random.nextUnit()
        return when {
            roll < 0.18 -> Triple(166, 192, 255)
            roll < 0.46 -> Triple(255, 255, 255)
            roll < 0.78 -> Triple(255, 232, 186)
            roll < 0.94 -> Triple(255, 188, 140)
            else -> Triple(255, 132, 108)
        }
    }

    /** 星系团 id。 */
    fun clusterId(pgc: Int): String = "$ID_PREFIX:cluster:$pgc"

    /** 星系 id（`ic:galaxy:<pgc>:<星系序号>`）。 */
    fun galaxyId(pgc: Int, galaxyIndex: Int): String = "$ID_PREFIX:galaxy:$pgc:$galaxyIndex"

    /** 行星系 id（`ic:system:<pgc>:<星系序号>:<系统序号>`）。 */
    fun systemId(pgc: Int, galaxyIndex: Int, systemIndex: Int): String =
        "$ID_PREFIX:system:$pgc:$galaxyIndex:$systemIndex"

    /** 天体 id（`ic:body:<pgc>:<星系序号>:<系统序号>:<天体序号>`）。 */
    fun bodyId(pgc: Int, galaxyIndex: Int, systemIndex: Int, bodyIndex: Int): String =
        "$ID_PREFIX:body:$pgc:$galaxyIndex:$systemIndex:$bodyIndex"

    /** id 前缀：调试回执与日志里一眼能认出"这是沉浸星图造出来的 id"。 */
    const val ID_PREFIX: String = "ic"

    /** 从 id 里取 PGC（id 形如 `ic:<种类>:<pgc>:…`）。 */
    fun pgcOf(id: String): Int? = segmentsOf(id)?.getOrNull(2)?.toIntOrNull()

    /** 从 id 里取星系序号（旧名 `starIndexOf`，保留以兼容既有调用）。 */
    fun galaxyIndexOf(id: String): Int? = segmentsOf(id)?.getOrNull(3)?.toIntOrNull()

    /** 旧名：星系团 id 没有这一级，返回 `null`。 */
    fun starIndexOf(id: String): Int? = galaxyIndexOf(id)

    /** 从 id 里取行星系序号。 */
    fun systemIndexOf(id: String): Int? = segmentsOf(id)?.getOrNull(4)?.toIntOrNull()

    /** 从 id 里取天体序号。 */
    fun bodyIndexOf(id: String): Int? = segmentsOf(id)?.getOrNull(5)?.toIntOrNull()

    /** 拆 id；不是本类的 id 形态返回 `null`。 */
    private fun segmentsOf(id: String): List<String>? {
        val parts = id.split(':')
        if (parts.size < 3 || parts[0] != ID_PREFIX) return null
        return parts
    }

    // ------------------------------------------------------------ 色温反推

    /** 黑体色温搜索区间下限（K）。 */
    const val MIN_KELVIN: Float = 1500f

    /** 黑体色温搜索区间上限（K）。 */
    const val MAX_KELVIN: Float = 30000f

    /** 二分次数。 */
    private const val KELVIN_STEPS: Int = 24

    /** 默认恒星色温（K）：星表没给颜色时用太阳附近的白黄。 */
    private const val DEFAULT_STAR_KELVIN: Float = 5800f

    /**
     * 显示色（sRGB 8 bit）→ 近似黑体色温。
     *
     * 用途只有一个：让"每层雾用该结构的光谱做主色"在只给显示色的数据上也能落地。
     */
    fun kelvinOf(red: Int, green: Int, blue: Int): Float? {
        if (red !in 0..255 || green !in 0..255 || blue !in 0..255) return null
        if (red + green + blue <= 0) return null
        val target = (blue - red).toFloat()
        var low = MIN_KELVIN
        var high = MAX_KELVIN
        repeat(KELVIN_STEPS) {
            val middle = (low + high) * 0.5f
            val (r, _, b) = blackbodySrgb(middle)
            val key = (b - r) * 255f
            if (key < target) low = middle else high = middle
        }
        return (low + high) * 0.5f
    }

    /**
     * 结构在立方体里的"视觉大小"（米）。
     *
     * @param structure 结构
     * @param params 几何参数
     */
    fun visualRadiusOf(structure: ImmersiveStructure, params: ImmersiveChartParams): Double =
        if (structure.canExpand) {
            params.markedStructureRadiusM
        } else {
            structure.radiusM
        }

    /** 对数距离读数。 */
    fun logarithmicExponent(value: Double): Int = if (value <= 0.0) 0 else (ln(value) / ln(10.0)).toInt()

}

/**
 * 结构表内部用的确定性随机（xorshift）：同一 PGC / 同一 id 每次结果一致。
 *
 * @param seed 种子
 */
private class ProceduralRandom(seed: Long) {

    private var state: Long = if (seed == 0L) 0x2545F4914F6CDD1DuL.toLong() else seed

    /** 下一个 64 位。 */
    private fun next(): Long {
        var x = state
        x = x xor (x ushr 12)
        x = x xor (x shl 25)
        x = x xor (x ushr 27)
        state = x
        return x * 2685821657736338717L
    }

    /** [0, 1) 的 double。 */
    fun nextUnit(): Double = ((next() ushr 11).toDouble() / (1L shl 53).toDouble()).coerceIn(0.0, 0.999999)
}
