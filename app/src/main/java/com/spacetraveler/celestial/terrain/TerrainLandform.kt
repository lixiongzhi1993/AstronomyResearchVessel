// ─── 算法来源（`algorithm-provenance.mdc` 第 0–1 档）────────────────────────
// 自研：四类地貌的成形公式都是本项目的产品取舍，不是从第三方实现移植的。
// 参考的公开做法（无代码移植）：
//   · 陨石坑 / 火山锥：三维晶格哈希 + 距离场（cellular / Worley 思想，公开教科书做法）；
//   · 峡谷：噪声等值面附近的窄带（"等高线式河谷"，公开做法）；
//   · 沙丘：沿风向的相位锯齿 + 低频沙丘场遮罩（公开做法）。
// 没有反编译、没有移植任何商业软件的实现，也没有引入第三方数据。
package com.spacetraveler.celestial.terrain

import com.spacetraveler.celestial.noise.ValueNoise3
import com.spacetraveler.universe.fnv1a64
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 一种**地貌类型**（Gap #19，"所有天体共用一套 fBm、没有地貌类型"的补法）。
 *
 * 每一类都只回答"这一带的形状长成什么样"，不回答"哪颗天体该有它"
 * （那是组合根的事，见 `surface/LandformTerrainRelief.kt` 的 `Landforms.of`）。
 */
enum class LandformKind(
    /** 日志 / 调试读数用的中文名（与 `docs/glossary.md` 同一口径）。 */
    val title: String,
) {
    /** 陨石坑场：碗状凹坑 + 抬高坑缘，按晶格哈希铺满球面。 */
    CRATER_FIELD("陨石坑场"),

    /** 峡谷：低频噪声等值面附近的窄带凹槽，形成蜿蜒的谷网。 */
    CANYON("峡谷"),

    /** 火山：稀疏分布的锥体 + 顶部火山口。 */
    VOLCANO("火山"),

    /** 沙丘：沿固定风向排列的锯齿状脊，只覆盖低频遮罩内的"沙丘海"。 */
    DUNE("沙丘"),
}

/**
 * 一条地貌配方：**在哪一层加多少起伏**。
 *
 * ## 强度为什么是"天体振幅的比例"
 *
 * `TerrainRelief` 的米口径由天体振幅给出（岩质 6 km / 卫星 3 km，再受 `0.004 R` 压一次）。
 * 地貌如果写死"坑深 800 m"，在小天体上就会比整颗星的起伏还大（月球振幅只有 3 km，
 * 800 m 的坑看起来像被人拿勺子挖过）。按比例给就自动跟着天体缩放：
 * 同一个 `0.2` 在地球是 1.2 km、在月球是 0.6 km。
 *
 * ## 特征尺度为什么是米
 *
 * 陨石坑的直径、沙丘的波长在真实天体上都是**物理米**，不随半径缩放
 * （月球上的坑与地球上的坑同一个量级）。它同时是 LOD 的判据：
 * 足迹远大于它时该地貌淡出（见 [TerrainLandformField.unitOffsetAt]）。
 *
 * @param kind 地貌类型
 * @param strength01 最大起伏占天体振幅（`±amplitudeM`）的比例，取值 `(0, 0.5]`
 * @param featureScaleM 特征尺度（米）：陨石坑 / 火山是晶格边长，峡谷是噪声波长，沙丘是沙脊波长
 * @param salt 同一类型多组共存时的区分盐（例：大坑与小坑各一条，晶格必须错开）
 * @param density01 晶格里有特征的比例（`0–1`）：坑 / 火山用"每格长不长的概率"，
 *   峡谷 / 沙丘用"整体强度"（它们本来就是连续场，不需要稀疏化）。默认 1 = 每格都有
 */
data class LandformRecipe(
    val kind: LandformKind,
    val strength01: Double,
    val featureScaleM: Double,
    val salt: Long = 0L,
    val density01: Double = 1.0,
) {
    init {
        require(strength01 > 0.0 && strength01 <= 0.5) {
            "${kind.title}的强度必须落在 (0, 0.5]：$strength01"
        }
        require(featureScaleM > 0.0 && featureScaleM.isFinite()) {
            "${kind.title}的特征尺度必须为正的有限值：$featureScaleM"
        }
        require(density01 > 0.0 && density01 <= 1.0) {
            "${kind.title}的密度必须落在 (0, 1]：$density01"
        }
    }
}

/**
 * 一次地貌**巡测**结果：把"这种地貌到底长什么样"落成可断言的数字
 * （Gap #19 要求的"坑密度 / 高差谱"）。
 *
 * 巡测在球面上用 Fibonacci 点均匀采样，结果只依赖种子与配方，
 * 所以同一颗天体每次得到同一组数字 —— JVM 单测可以直接把它钉死。
 *
 * @param kind 地貌类型
 * @param coverFraction 该地貌**改变了高度**的球面占比（`0–1`）
 * @param peakUnit 采样到的最大正向偏移（单位：天体振幅的比例）
 * @param troughUnit 采样到的最大负向偏移（单位：天体振幅的比例，负数）
 * @param meanUnit 采样到的平均值（负数 = 整体在挖低，正数 = 整体在抬高）
 * @param roughnessUnit 相邻采样点之间的平均绝对高差（"高差谱"的粗粒度代理）
 */
data class LandformSurvey(
    val kind: LandformKind,
    val coverFraction: Double,
    val peakUnit: Double,
    val troughUnit: Double,
    val meanUnit: Double,
    val roughnessUnit: Double,
)

/**
 * 一组地貌成形器：`球面方向 → 归一化高度偏移`（纯函数、种子确定、零分配）。
 *
 * ## 契约（与 [SurfaceTerrain] 的同一套约定，破一条就会破坏 LOD 与碰撞一致性）
 *
 * 1. **纯函数**：同输入同输出，与调用顺序、线程、缓存、块地址无关；
 * 2. **零分配**：热循环里逐顶点 / 逐纹素调用，方法体只允许标量运算；
 * 3. **单位**：返回值是**天体振幅的比例**（`±1` = 达到 `±amplitudeM`），
 *    换算成米由调用方（`surface/LandformTerrainRelief.kt`）做，本类不认识"米口径"的振幅上限；
 * 4. **零 = 不加任何起伏**：没有地貌的方向必须精确返回 `0.0`
 *    （否则"关掉地貌"与"没有地貌"就不是同一件事）。
 *
 * ## LOD：按特征尺度淡出
 *
 * 每一类都用 [SurfaceTerrain.bandWeightFor]（地形与云层共用的那一条规则）：
 * 足迹远大于特征尺度时权重归零。所以 T1 球面代理（30 km 足迹）看不到沙丘与中号坑，
 * 只保留大坑与峡谷的轮廓 —— 这与"远处只该看到大结构"是同一条设计口径。
 *
 * ## 为什么陨石坑 / 火山只查 8 个晶格而不是 27 个
 *
 * 坑心被限制在**自己那一格**内（抖动 `[0.15, 0.85]`），坑半径上限 `0.5` 格，
 * 于是"可能影响本点的坑"只可能落在"本点所在格 + 每个轴上离本点更近的那一格"，
 * 共 `2×2×2 = 8` 格 —— 这是**完备**搜索，不是近似。27 格是多查了 19 个必然超距的格子。
 * T2 每个纹素要采 5 次高度（1 底色 + 4 法线差分），少 19 格就是每纹素省 19 次哈希。
 *
 * @param seed 天体地形种子（与 `BodyScale.seed` 同一个：轨道上看到的与脚下站的是同一颗星）
 * @param bodyRadiusM 天体半径（米）。**只用于**把"米制特征尺度"换成晶格坐标 / 角度：
 *   同一个特征尺度在半径不同的天体上对应不同格数，形状因此不同（这正是我们要的）
 * @param recipes 地貌配方（顺序不影响结果，各类之间是相加）
 */
class TerrainLandformField(
    private val seed: Long,
    private val bodyRadiusM: Double,
    val recipes: List<LandformRecipe>,
) {
    init {
        require(bodyRadiusM > 0.0 && bodyRadiusM.isFinite()) {
            "天体半径必须为正的有限值：$bodyRadiusM"
        }
    }

    /** 峡谷网络的噪声（低频等值面）。 */
    private val canyonNoise = ValueNoise3(seed xor fnv1a64("landform:canyon"))

    /** 沙丘场的遮罩噪声（决定哪片区域有沙丘海）。 */
    private val duneMaskNoise = ValueNoise3(seed xor fnv1a64("landform:dune-mask"))

    /** 沙丘脊的摆动噪声（让沙脊不是笔直的平行线）。 */
    private val duneWiggleNoise = ValueNoise3(seed xor fnv1a64("landform:dune-wiggle"))

    /**
     * 稳定的途径标识（拼进高度场缓存键）。
     *
     * 只列"类型 + 强度 + 尺度"：种子与半径由调用方拼在外面
     * （`surface/LandformTerrainRelief.kt` 的 `id` 里带基础途径 id），
     * 这里再拼一次会让"同一条配方 + 不同种子"看起来像不同配置，排查日志时反而更乱。
     */
    val id: String =
        recipes.joinToString(prefix = "landform(", postfix = ")") {
            "${it.kind.name.lowercase()}×${"%.3f".format(java.util.Locale.US, it.strength01)}@${it.featureScaleM.toLong()}"
        }

    /** 这一组里有没有会改变高度的配方。 */
    val isEmpty: Boolean get() = recipes.isEmpty()

    /**
     * 这一组地貌里**最粗**的特征尺度（米）；空配方返回 `0.0`。
     *
     * 用途：地貌的 LOD 判据（`SurfaceTerrain.bandWeightFor`）在 CPU 与着色器里是同一条曲线，
     * 所以这个"最粗的特征尺度"只用于日志 / 巡测读数，不再当作 GPU 闸门
     * （2026-11-23 P2-B5b 起着色器自己算地貌，见 `PlanetSurfaceLandformPorts`）。
     * 取最大值而不是最小值：它回答的是"这一组地貌里最粗的那一类有多大"。
     */
    val maxFeatureM: Double = recipes.maxOfOrNull { it.featureScaleM } ?: 0.0

    /**
     * 归一化地貌偏移（单位：天体振幅的比例）。
     *
     * @param x 天体坐标系下的方向 X 分量（不要求单位长度；实现内部自己归一化）
     * @param y 方向 Y 分量
     * @param z 方向 Z 分量
     * @param footprintM 本次采样覆盖的地表米数（LOD 判据）
     * @return 各类地貌偏移之和；没有地貌参与时精确返回 `0.0`
     */
    fun unitOffsetAt(x: Double, y: Double, z: Double, footprintM: Double): Double {
        if (recipes.isEmpty()) return 0.0
        val length = sqrt(x * x + y * y + z * z)
        // 零向量没有方向：返回 0 而不是抛异常（与 `TerrainHeightField.normalAtInto` 同一口径）
        if (length <= ZERO_LENGTH_EPSILON) return 0.0
        val nx = x / length
        val ny = y / length
        val nz = z / length
        var offset = 0.0
        for (recipe in recipes) {
            offset += unitOffsetOf(recipe, nx, ny, nz, footprintM)
        }
        return offset.coerceIn(-MAX_TOTAL_UNIT, MAX_TOTAL_UNIT)
    }

    /**
     * 巡测这一组地貌（默认 2048 个 Fibonacci 球面点，足迹取几何口径 1 m）。
     *
     * 用途有两个：JVM 单测把"坑密度 / 覆盖 / 峰谷"钉死；组合根在日志里打一行，
     * 现场就能判断"这颗星的地貌到底有没有生效"，不必靠人眼看。
     *
     * @param sampleCount 采样点数（≥ 16；越大统计越稳，构造期只跑一次）
     * @return 每种类型一条结果（顺序与 [recipes] 首次出现顺序一致）
     */
    fun survey(sampleCount: Int = 2_048): List<LandformSurvey> {
        if (recipes.isEmpty()) return emptyList()
        val count = sampleCount.coerceAtLeast(16)
        val kinds = recipes.map { it.kind }.distinct()
        val goldenAngle = PI * (3.0 - sqrt(5.0))
        // 每类累计：覆盖数 / 峰 / 谷 / 和 / 相邻高差
        val cover = DoubleArray(kinds.size)
        val peak = DoubleArray(kinds.size) { Double.NEGATIVE_INFINITY }
        val trough = DoubleArray(kinds.size) { Double.POSITIVE_INFINITY }
        val sum = DoubleArray(kinds.size)
        val roughness = DoubleArray(kinds.size)
        var previous = DoubleArray(kinds.size)
        for (index in 0 until count) {
            val y = 1.0 - 2.0 * (index + 0.5) / count
            val radius = sqrt((1.0 - y * y).coerceAtLeast(0.0))
            val theta = goldenAngle * index
            val x = radius * kotlin.math.cos(theta)
            val z = radius * sin(theta)
            for (kindIndex in kinds.indices) {
                val kind = kinds[kindIndex]
                var value = 0.0
                for (recipe in recipes) {
                    if (recipe.kind == kind) value += unitOffsetOf(recipe, x, y, z, SURVEY_FOOTPRINT_M)
                }
                if (abs(value) > COVER_EPSILON_UNIT) cover[kindIndex] += 1.0
                if (value > peak[kindIndex]) peak[kindIndex] = value
                if (value < trough[kindIndex]) trough[kindIndex] = value
                sum[kindIndex] += value
                if (index > 0) roughness[kindIndex] += abs(value - previous[kindIndex])
                previous[kindIndex] = value
            }
        }
        return kinds.mapIndexed { kindIndex, kind ->
            LandformSurvey(
                kind = kind,
                coverFraction = cover[kindIndex] / count,
                peakUnit = if (peak[kindIndex].isFinite()) peak[kindIndex] else 0.0,
                troughUnit = if (trough[kindIndex].isFinite()) trough[kindIndex] else 0.0,
                meanUnit = sum[kindIndex] / count,
                roughnessUnit = if (count > 1) roughness[kindIndex] / (count - 1) else 0.0,
            )
        }
    }

    /** 单条配方的偏移（巡测与 [unitOffsetAt] 共用同一段数学，避免两处各写一遍）。 */
    private fun unitOffsetOf(
        recipe: LandformRecipe,
        x: Double,
        y: Double,
        z: Double,
        footprintM: Double,
    ): Double =
        when (recipe.kind) {
            LandformKind.CRATER_FIELD -> craterUnit(recipe, x, y, z, footprintM)
            LandformKind.CANYON -> canyonUnit(recipe, x, y, z, footprintM)
            LandformKind.VOLCANO -> volcanoUnit(recipe, x, y, z, footprintM)
            LandformKind.DUNE -> duneUnit(recipe, x, y, z, footprintM)
        }

    // ─── 陨石坑场 ──────────────────────────────────────────────────────────

    /**
     * 陨石坑：碗 + 坑缘。
     *
     * 剖面（`t = 距坑心 / 坑半径`）：
     * - `t < 0.72`：抛物线碗，中心最深 `-depth`；
     * - `0.72 ≤ t < 1`：正弦坑缘，最高 `+depth × 0.22`；
     * - `t ≥ 1`：0（坑外不受影响）。
     *
     * 重叠规则取"绝对值更大的那个"而不是相加：相加会让两个坑的交界处深得不真实
     * （两个 -1 km 叠加成 -2 km），而取极值保持每个坑自己的形状。
     */
    private fun craterUnit(
        recipe: LandformRecipe,
        x: Double,
        y: Double,
        z: Double,
        footprintM: Double,
    ): Double {
        val weight = SurfaceTerrain.bandWeightFor(recipe.featureScaleM, footprintM)
        if (weight <= 0.0) return 0.0
        val scale = bodyRadiusM / recipe.featureScaleM
        val px = x * scale
        val py = y * scale
        val pz = z * scale
        val baseX = floor(px).toInt()
        val baseY = floor(py).toInt()
        val baseZ = floor(pz).toInt()
        val stepX = if (px - baseX > 0.5) 1 else -1
        val stepY = if (py - baseY > 0.5) 1 else -1
        val stepZ = if (pz - baseZ > 0.5) 1 else -1
        var result = 0.0
        for (ix in 0..1) {
            for (iy in 0..1) {
                for (iz in 0..1) {
                    val cellX = baseX + if (ix == 0) 0 else stepX
                    val cellY = baseY + if (iy == 0) 0 else stepY
                    val cellZ = baseZ + if (iz == 0) 0 else stepZ
                    val hash = mix(cellX, cellY, cellZ, recipe.salt)
                    // 密度：不是每一格都长坑（默认 1 = 每格一个；大坑用 ~0.3 让整颗星不至于被坑占满）
                    if (recipe.density01 < 1.0 && unit01(hash, 4) >= recipe.density01) continue
                    // 坑心锁在本格内：抖动范围 [0.15, 0.85]，半径 ≤ 0.5 格
                    val centerX = cellX + JITTER_MIN + JITTER_SPAN * unit01(hash, 0)
                    val centerY = cellY + JITTER_MIN + JITTER_SPAN * unit01(hash, 16)
                    val centerZ = cellZ + JITTER_MIN + JITTER_SPAN * unit01(hash, 32)
                    val radius = CRATER_RADIUS_MIN + CRATER_RADIUS_SPAN * unit01(hash, 48)
                    val dx = px - centerX
                    val dy = py - centerY
                    val dz = pz - centerZ
                    val distance = sqrt(dx * dx + dy * dy + dz * dz)
                    if (distance >= radius) continue
                    val t = distance / radius
                    val depth = recipe.strength01 * weight * (DEPTH_MIN_SHARE + DEPTH_SPAN_SHARE * unit01(hash, 8))
                    val value =
                        if (t < CRATER_BOWL_EDGE) {
                            -depth * (1.0 - (t / CRATER_BOWL_EDGE) * (t / CRATER_BOWL_EDGE))
                        } else {
                            val rimT = (t - CRATER_BOWL_EDGE) / (1.0 - CRATER_BOWL_EDGE)
                            depth * CRATER_RIM_SHARE * sin(PI * rimT)
                        }
                    if (abs(value) > abs(result)) result = value
                }
            }
        }
        return result
    }

    // ─── 峡谷 ──────────────────────────────────────────────────────────────

    /**
     * 峡谷：低频噪声**等值面附近的窄带**。
     *
     * 为什么用等值面而不是"沿一条曲线画沟"：等值面天然是闭合的蜿蜒曲线，
     * 而且同一个噪声场在任何尺度上自洽（近看是谷、远看是谷网），不需要额外的路径数据结构。
     * 代价是谷底宽窄随噪声梯度变化 —— 这恰好与真实峡谷的宽窄变化同向。
     */
    private fun canyonUnit(
        recipe: LandformRecipe,
        x: Double,
        y: Double,
        z: Double,
        footprintM: Double,
    ): Double {
        val weight = SurfaceTerrain.bandWeightFor(recipe.featureScaleM, footprintM)
        if (weight <= 0.0) return 0.0
        val scale = bodyRadiusM / recipe.featureScaleM
        val network =
            canyonNoise.fbm(
                x * scale + CANYON_OFFSET_X,
                y * scale + CANYON_OFFSET_Y,
                z * scale + CANYON_OFFSET_Z,
                octaves = CANYON_OCTAVES,
            )
        val distanceToLevel = abs(network - CANYON_LEVEL)
        if (distanceToLevel >= CANYON_WIDTH) return 0.0
        // 窄带 → 1（谷心），带缘 → 0。平方让谷壁有明显的坡度而不是一条软带。
        val band = 1.0 - distanceToLevel / CANYON_WIDTH
        val shape = band * band * (3.0 - 2.0 * band)
        // 谷深沿谷变化（0.55–1.0），否则整条谷一样深，像一条水管压出来的槽
        val depthVariation =
            0.55 + 0.45 * canyonNoise.fbm(
                x * scale * 3.1 + CANYON_DEPTH_OFFSET_X,
                y * scale * 3.1 + CANYON_DEPTH_OFFSET_Y,
                z * scale * 3.1 + CANYON_DEPTH_OFFSET_Z,
                octaves = 3,
            )
        return -recipe.strength01 * weight * shape * depthVariation
    }

    // ─── 火山 ──────────────────────────────────────────────────────────────

    /**
     * 火山：稀疏锥体 + 顶部火山口。
     *
     * 与陨石坑共用"8 格完备搜索"，区别有三处：
     * - 每格只有 `VOLCANO_DENSITY` 的概率长出火山（避免整颗星长满锥子）；
     * - 高度是正向的（`(1-t)^1.6` 的锥形），不是碗；
     * - 锥顶挖一个小火山口（`t < 0.12`），否则看起来像帐篷而不是火山。
     */
    private fun volcanoUnit(
        recipe: LandformRecipe,
        x: Double,
        y: Double,
        z: Double,
        footprintM: Double,
    ): Double {
        val weight = SurfaceTerrain.bandWeightFor(recipe.featureScaleM, footprintM)
        if (weight <= 0.0) return 0.0
        val scale = bodyRadiusM / recipe.featureScaleM
        val px = x * scale
        val py = y * scale
        val pz = z * scale
        val baseX = floor(px).toInt()
        val baseY = floor(py).toInt()
        val baseZ = floor(pz).toInt()
        val stepX = if (px - baseX > 0.5) 1 else -1
        val stepY = if (py - baseY > 0.5) 1 else -1
        val stepZ = if (pz - baseZ > 0.5) 1 else -1
        var result = 0.0
        for (ix in 0..1) {
            for (iy in 0..1) {
                for (iz in 0..1) {
                    val cellX = baseX + if (ix == 0) 0 else stepX
                    val cellY = baseY + if (iy == 0) 0 else stepY
                    val cellZ = baseZ + if (iz == 0) 0 else stepZ
                    // 火山的种子用另一支盐，否则"有坑的格"与"有火山的格"完全重合
                    val hash = mix(cellX, cellY, cellZ, recipe.salt xor VOLCANO_SALT)
                    if (unit01(hash, 0) >= VOLCANO_DENSITY * recipe.density01) continue
                    val centerX = cellX + JITTER_MIN + JITTER_SPAN * unit01(hash, 16)
                    val centerY = cellY + JITTER_MIN + JITTER_SPAN * unit01(hash, 32)
                    val centerZ = cellZ + JITTER_MIN + JITTER_SPAN * unit01(hash, 48)
                    val radius = VOLCANO_RADIUS_MIN + VOLCANO_RADIUS_SPAN * unit01(hash, 8)
                    val dx = px - centerX
                    val dy = py - centerY
                    val dz = pz - centerZ
                    val distance = sqrt(dx * dx + dy * dy + dz * dz)
                    if (distance >= radius) continue
                    val t = distance / radius
                    val height = recipe.strength01 * weight * (1.0 - t) * (1.0 - t)
                    // 锥顶火山口：只影响最内侧 12%，深度是锥高的 30%
                    val summitCrater =
                        if (t < VOLCANO_SUMMIT_SHARE) {
                            -recipe.strength01 * weight * VOLCANO_SUMMIT_DEPTH_SHARE *
                                (1.0 - t / VOLCANO_SUMMIT_SHARE)
                        } else {
                            0.0
                        }
                    val value = height + summitCrater
                    if (value > result) result = value
                }
            }
        }
        return result
    }

    // ─── 沙丘 ──────────────────────────────────────────────────────────────

    /**
     * 沙丘：沿固定风向排列的**不对称锯齿脊**，只覆盖低频遮罩内的区域。
     *
     * 剖面是 `f ∈ [0,1)` 上的一对斜坡：迎风面占 72%、背风面占 28%。
     * 对称的三角波看起来像水波；真实沙丘的背风面陡，靠这个不对称才能读成"沙"。
     *
     * 遮罩来自另一层低频噪声：沙丘海只覆盖约四分之一的地表，
     * 其余地方保留原地形（否则整颗行星变成一片沙）。
     */
    private fun duneUnit(
        recipe: LandformRecipe,
        x: Double,
        y: Double,
        z: Double,
        footprintM: Double,
    ): Double {
        val weight = SurfaceTerrain.bandWeightFor(recipe.featureScaleM, footprintM)
        if (weight <= 0.0) return 0.0
        val maskScale = bodyRadiusM / (recipe.featureScaleM * DUNE_MASK_SCALE_RATIO)
        val maskNoise =
            duneMaskNoise.fbm(
                x * maskScale + DUNE_MASK_OFFSET_X,
                y * maskScale + DUNE_MASK_OFFSET_Y,
                z * maskScale + DUNE_MASK_OFFSET_Z,
                octaves = 4,
            )
        val mask = smoothstep(DUNE_MASK_LOW, DUNE_MASK_HIGH, maskNoise)
        if (mask <= 0.0) return 0.0
        // 风向由种子派生（天体固定系里的常量单位向量）
        val along = x * windX + y * windY + z * windZ
        val wiggleScale = bodyRadiusM / (recipe.featureScaleM * DUNE_WIGGLE_SCALE_RATIO)
        val wiggle =
            duneWiggleNoise.fbm(
                x * wiggleScale + DUNE_WIGGLE_OFFSET_X,
                y * wiggleScale + DUNE_WIGGLE_OFFSET_Y,
                z * wiggleScale + DUNE_WIGGLE_OFFSET_Z,
                octaves = 3,
            ) - 0.5
        // 相位 = 沿风向的格数 + 摆动。2π 归一化后取小数部分
        val phase = along * (bodyRadiusM / recipe.featureScaleM) + wiggle * DUNE_WIGGLE_STRENGTH
        val fraction = phase - floor(phase)
        val profile =
            if (fraction < DUNE_LEE_SHARE) {
                fraction / DUNE_LEE_SHARE
            } else {
                (1.0 - fraction) / (1.0 - DUNE_LEE_SHARE)
            }
        return recipe.strength01 * weight * mask * profile * profile
    }

    // ─── 哈希与工具 ────────────────────────────────────────────────────────

    /**
     * 三维晶格哈希：一次混洗同时给出 4 个 16 位字段（抖动 X / Y / Z / 尺度）。
     *
     * 为什么一次哈希而不是四次：晶格搜索每采样点要做 8–16 次哈希，
     * T2 每纹素又要采 5 次高度（底色 + 4 次法线差分）。分开哈希会把这里的成本放大四倍。
     *
     * @param ix 晶格 X（Int 环绕，与 `ValueNoise3.hash` 同语义）
     * @param iy 晶格 Y
     * @param iz 晶格 Z
     * @param salt 区分盐（同种地貌多组、以及"坑"与"火山"之间）
     */
    private fun mix(ix: Int, iy: Int, iz: Int, salt: Long): Long {
        var h = seed xor salt
        h = h xor (ix.toLong() * 0x9E3779B1L)
        h = h xor (iy.toLong() * 0x85EBCA77L)
        h = h xor (iz.toLong() * 0xC2B2AE3DL)
        h = (h xor (h ushr 33)) * 0x7FEB352DL
        h = (h xor (h ushr 29)) * 0x846CA68BL
        return h xor (h ushr 32)
    }

    /**
     * 从哈希里取一个 `[0, 1)` 的字段。
     *
     * @param hash [mix] 的返回
     * @param shift 取第几个 16 位字段（0 / 16 / 32 / 48；其它值会读到重叠位，仍确定）
     */
    private fun unit01(hash: Long, shift: Int): Double =
        ((hash ushr shift) and 0xFFFFL).toDouble() / 65535.0

    /** 三阶 smoothstep（与 `SurfaceTerrain.smoothstep` 同一条曲线，避免两套插值）。 */
    private fun smoothstep(edge0: Double, edge1: Double, value: Double): Double {
        if (edge1 <= edge0) return if (value < edge0) 0.0 else 1.0
        val t = ((value - edge0) / (edge1 - edge0)).coerceIn(0.0, 1.0)
        return t * t * (3.0 - 2.0 * t)
    }

    /**
     * 风向（天体固定系单位向量），由种子派生。
     *
     * 只算一次（构造期）：沙丘的脊线方向必须整颗星一致，逐采样重新取哈希会让"风向"随位置变化。
     */
    private val windX: Double
    private val windY: Double
    private val windZ: Double

    init {
        val hash = mix(0, 0, 0, fnv1a64("landform:wind"))
        val azimuth = 2.0 * PI * unit01(hash, 0)
        val zComponent = 2.0 * unit01(hash, 16) - 1.0
        val radial = sqrt((1.0 - zComponent * zComponent).coerceAtLeast(0.0))
        windX = radial * kotlin.math.cos(azimuth)
        windY = zComponent
        windZ = radial * sin(azimuth)
    }

    /**
     * 与 CPU / 着色器共享的常数表。
     *
     * 2026-11-23（P2-B5b）起**不再是 private**：`planetSurface.glsl` 的地貌块按同一组数值
     * 逐项移植，`PlanetSurfaceLandformParityTest` 需要把两边**钉在一起**
     * （只比较"看起来一样"没有意义，必须有一侧是编译期常量才锁得住）。
     * 这些名字只描述成形公式，不对调用方承诺稳定性。
     */
    companion object {
        /** 判零向量的阈值：与 `DoubleVec3.NORMALIZE_EPSILON` 同一量级（1e-12）。 */
        const val ZERO_LENGTH_EPSILON = 1e-12

        /** 多类地貌叠加后的硬上界：正常配方远达不到它，只用于防配方写错时炸掉几何。 */
        const val MAX_TOTAL_UNIT = 2.0

        /** 巡测用的足迹（米）：与 `TerrainHeightField.GEOMETRY_FOOTPRINT_M` 同一口径。 */
        const val SURVEY_FOOTPRINT_M = 1.0

        /** 巡测里"算作覆盖"的最小偏移（1e-6 ≈ 6 m 于 6 km 振幅）：避免浮点噪声算进覆盖。 */
        const val COVER_EPSILON_UNIT = 1e-6

        // ── 陨石坑 ──
        /** 坑心抖动下界与跨度：中心落在 `[0.15, 0.85]`，保证坑整体在自己的格子里。 */
        const val JITTER_MIN = 0.15
        const val JITTER_SPAN = 0.70

        /** 坑半径范围（格）：上限 0.5 是"8 格完备搜索"的前提，不能改大。 */
        const val CRATER_RADIUS_MIN = 0.18
        const val CRATER_RADIUS_SPAN = 0.32

        /** 碗与坑缘的分界（`t`）；0.72 对应坑缘从坑深 0 处开始抬升。 */
        const val CRATER_BOWL_EDGE = 0.72

        /** 坑缘高度占坑深的比例：真实撞击坑的坑缘约为坑深的 1/5。 */
        const val CRATER_RIM_SHARE = 0.22

        /** 同格坑深的随机范围（占强度）：0.65–1.0，避免所有坑一样深。 */
        const val DEPTH_MIN_SHARE = 0.65
        const val DEPTH_SPAN_SHARE = 0.35

        // ── 峡谷 ──
        /** 峡谷网络的 fBm 层数：6 层足够让等值线蜿蜒，再多只是把谷边加毛。 */
        const val CANYON_OCTAVES = 6

        /**
         * 等值面的位置与半宽（噪声值域 0–1，fBm 实际集中在 0.5±0.2）。
         *
         * 取 0.5 是因为 fBm 的均值就是 0.5；半宽 0.012 对应约 8% 的球面覆盖
         * （密度 ≈ 1/(σ√2π) ≈ 3.2，覆盖 ≈ 2×0.012×3.2）。
         */
        const val CANYON_LEVEL = 0.5
        const val CANYON_WIDTH = 0.012

        /** 去相关偏移（与 `SurfaceTerrain` 的频带偏移同一用法：防止不同频带撞在同一格心）。 */
        const val CANYON_OFFSET_X = 12.7
        const val CANYON_OFFSET_Y = 4.3
        const val CANYON_OFFSET_Z = 28.9
        const val CANYON_DEPTH_OFFSET_X = 91.1
        const val CANYON_DEPTH_OFFSET_Y = 33.5
        const val CANYON_DEPTH_OFFSET_Z = 57.2

        // ── 火山 ──
        /** 火山的独立盐：与同格陨石坑错开，否则"有坑的地方必有火山"。 */
        const val VOLCANO_SALT = 0x564F4C43L

        /** 每格长出火山的概率：4% 在 400 km 晶格上约等于每 10 万 km² 一座。 */
        const val VOLCANO_DENSITY = 0.04

        /** 火山底面半径（格）：0.28–0.46，明显小于格子，避免相邻火山连成墙。 */
        const val VOLCANO_RADIUS_MIN = 0.28
        const val VOLCANO_RADIUS_SPAN = 0.18

        /** 锥顶火山口占锥底半径的比例与深度占锥高的比例。 */
        const val VOLCANO_SUMMIT_SHARE = 0.12
        const val VOLCANO_SUMMIT_DEPTH_SHARE = 0.30

        // ── 沙丘 ──
        /** 沙丘场的遮罩波长相对沙脊波长的倍数（沙丘海比沙脊大两个数量级）。 */
        const val DUNE_MASK_SCALE_RATIO = 600.0

        /** 遮罩的 smoothstep 区间：噪声大于 0.62 的地方才有沙丘（约 25% 球面） */
        const val DUNE_MASK_LOW = 0.545
        const val DUNE_MASK_HIGH = 0.625

        /** 摆动噪声波长相对沙脊波长的倍数（约 8 条脊摆动一次）。 */
        const val DUNE_WIGGLE_SCALE_RATIO = 8.0

        /** 摆动强度（以格为单位）：0.55 让脊线弯曲但不会自交。 */
        const val DUNE_WIGGLE_STRENGTH = 0.55

        /** 迎风面占比：0.72 表示一个波长里 72% 是缓坡、28% 是陡的背风面。 */
        const val DUNE_LEE_SHARE = 0.72

        const val DUNE_MASK_OFFSET_X = 5.1
        const val DUNE_MASK_OFFSET_Y = 71.3
        const val DUNE_MASK_OFFSET_Z = 19.7
        const val DUNE_WIGGLE_OFFSET_X = 43.9
        const val DUNE_WIGGLE_OFFSET_Y = 8.3
        const val DUNE_WIGGLE_OFFSET_Z = 66.1
    }
}
