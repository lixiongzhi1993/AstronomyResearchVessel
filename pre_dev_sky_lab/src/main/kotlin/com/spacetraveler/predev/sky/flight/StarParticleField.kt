package com.spacetraveler.predev.sky.flight

import com.spacetraveler.predev.sky.math.Vec3
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * 一颗**有世界坐标**的星点。
 *
 * 与静态天球贴图里的星点不同，它不贴在球面上：相机移动时它按真实透视移动，
 * 近处的星横移快、远处的星几乎不动 —— 这就是"星辰倒退"的来源。
 *
 * @param worldPositionLightYears 世界坐标（光年，绝对量，Double）
 * @param luminosity 本征亮度（无量纲；渲染时按距离衰减成视亮度）
 * @param temperatureRoll `[0,1)` 的色温分位：0 蓝白 → 0.5 中性 → 1 暖橙
 * @param cellCoordinate 所属网格坐标，仅用于诊断
 * @param indexInCell 网格内序号，仅用于诊断
 */
data class StarParticle(
    val worldPositionLightYears: Vec3,
    val luminosity: Double,
    val temperatureRoll: Double,
    val cellCoordinate: CellCoordinate,
    val indexInCell: Int,
)

/** 星点所属的三维网格坐标（每格边长见 [StarParticleField.cellSizeLightYears]）。 */
data class CellCoordinate(val x: Int, val y: Int, val z: Int)

/**
 * 一个"额外恒星密度团"：把星点密度往某一点堆。
 *
 * 用途：飞越式演示里相机不是在银河系里，而是在星系之间穿行。
 * 每一颗世界星系都对应一个密度团，于是"飞进星系 → 星变密 → 穿出去 → 星变稀"
 * 是星场的**物理结果**，不是淡入淡出。
 *
 * @param positionLightYears 团心（世界坐标，光年）
 * @param radiusLightYears 特征半径（光年）：`d = radius` 处密度降到峰值的 `exp(-2) ≈ 13.5%`
 * @param peakDensity 团心处的密度因子（1.0 ≈ 太阳附近薄盘的水平）
 */
data class StarDensityCenter(
    val positionLightYears: Vec3,
    val radiusLightYears: Double,
    val peakDensity: Double,
)

/**
 * 世界空间星场：把银河系切成三维网格，每格按**当地恒星密度**生成若干颗星。
 *
 * ## 为什么用"世界网格 + 哈希"而不是一张天球贴图
 *
 * 天球贴图把星钉在无限远的球面上，相机平移时一颗都不会动 —— 那看起来像"天是一堵墙"。
 * 世界网格让每一颗星有真实位置：
 *
 * 1. 相机平移 → 近星横移、远星近似不动（真实运动视差）；
 * 2. 离开星密集区 → 当地网格里生成的星自然变少（"天空渐变"是物理结果，不是淡入淡出）；
 * 3. 同一坐标永远同一颗星（哈希确定），回访不会变成另一片天；
 * 4. 不需要保存全银河的星表：网格在相机周围**流式生成**，离开就丢。
 *
 * ## 密度模型
 *
 * 薄盘 + 厚盘 + 晕，参数取父项目调研稿的文献值（Jurić 2008，见
 * `docs/design/sky-generation-research.md` §4.2）：
 * 太阳位置 `R₀ = 26,000 ly (8 kpc)`、薄盘标长 `10,000 ly`、薄盘标高 `1,000 ly`。
 * 这里只用来决定"每格生几颗**能被看见**的星"，弥散光仍由烘焙天球提供，
 * 所以不需要严格的光度积分。
 *
 * ## 艺术夸张（写进 findings）
 *
 * 真实太阳附近约 `0.004 颗/ly³`，若按真实密度铺满 450 ly 视锥只有几千颗暗星。
 * 这里用 `maxStarsPerCell` 把"可分辨星"放大，并把距离衰减压平，
 * 让深空既有层次又不会只剩黑底。这是观感取舍，不是物理模拟。
 *
 * @param seed 星场种子
 * @param epoch 星表世代：切换天空球时 +1 会让所有网格重新生成（用来演示"硬切"）
 * @param cellSizeLightYears 单格边长（光年）。30 ly 时 450 ly 视程约 30³ 个候选格
 * @param maxStarsPerCell 密度最高时每格生成的星数上限
 * @param densityCenters 额外的恒星密度团（飞越式演示里每颗世界星系一个）
 * @param hostDiskEnabled 是否叠加"银河系薄盘 + 厚盘 + 晕"这一套宿主密度模型。
 *   飞越式演示在星系之间穿行，宿主模型没有意义（会整片天空都是银河盘星），要关掉
 * @param baselineDensity 没有任何密度团处的基线密度因子：星系之间不是绝对真空
 */
class StarParticleField(
    private val seed: Long,
    private val epoch: Int = 0,
    val cellSizeLightYears: Double = 30.0,
    private val maxStarsPerCell: Int = 8,
    private val densityCenters: List<StarDensityCenter> = emptyList(),
    private val hostDiskEnabled: Boolean = true,
    private val baselineDensity: Double = 0.0,
) {

    /**
     * 当地恒星密度因子：1.0 ≈ 太阳附近薄盘。
     *
     * 薄盘随银心距指数衰减、随离盘高度指数衰减；厚盘与晕在远处占主导，
     * 所以飞出银河后不会"啪一下全黑"，而是先变稀、再只剩零星晕星。
     *
     * 当 [hostDiskEnabled] 关掉（飞越式演示）时，只剩密度团 + 基线：
     * 星系之间几乎全黑，飞进星系才变密。
     *
     * @param positionLightYears 世界坐标（光年）
     * @return 密度因子；已夹到 `[0, MAX_DENSITY_FACTOR]`，避免银心方向单格星数爆炸
     */
    fun densityFactor(positionLightYears: Vec3): Double {
        val clustered = clusteredDensity(positionLightYears)
        if (!hostDiskEnabled) return (baselineDensity + clustered).coerceIn(0.0, MAX_DENSITY_FACTOR)

        val radius = sqrt(
            positionLightYears.x * positionLightYears.x +
                positionLightYears.z * positionLightYears.z,
        )
        val height = abs(positionLightYears.y)

        val thinDisk = exp(-(radius - SOL_RADIUS_LIGHT_YEARS) / THIN_DISK_SCALE_LENGTH_LIGHT_YEARS) *
            exp(-height / THIN_DISK_SCALE_HEIGHT_LIGHT_YEARS)
        val thickDisk = THICK_DISK_FRACTION *
            exp(-(radius - SOL_RADIUS_LIGHT_YEARS) / THICK_DISK_SCALE_LENGTH_LIGHT_YEARS) *
            exp(-height / THICK_DISK_SCALE_HEIGHT_LIGHT_YEARS)
        val halo = HALO_FRACTION *
            (SOL_RADIUS_LIGHT_YEARS / sqrt(radius * radius + (height / HALO_FLATTENING).pow(2.0)))
                .pow(HALO_SLOPE)
        val bulge = BULGE_FRACTION * exp(
            -(radius * radius + height * height * BULGE_FLATTENING) /
                (2.0 * BULGE_RADIUS_LIGHT_YEARS * BULGE_RADIUS_LIGHT_YEARS),
        )
        return (thinDisk + thickDisk + halo + bulge + clustered).coerceIn(0.0, MAX_DENSITY_FACTOR)
    }

    /**
     * 密度团贡献：每个团是一个高斯，`σ = radius / 2`。
     *
     * 为什么 σ 取 `radius/2`（而不是 `radius/2.355` 这类 FWHM 换算）：
     * 这里的 `radius` 不是"可见边缘"，而是"再往外就基本没有星"的尺度；
     * `d = radius` 时因子降到 13.5%，穿过盘边缘时星的密度已经明显掉下来了。
     */
    private fun clusteredDensity(positionLightYears: Vec3): Double {
        if (densityCenters.isEmpty()) return 0.0
        var total = 0.0
        for (center in densityCenters) {
            val offset = positionLightYears - center.positionLightYears
            val distanceSquared = offset.dot(offset)
            val sigma = center.radiusLightYears * 0.5
            if (sigma <= 0.0) continue
            total += center.peakDensity * exp(-distanceSquared / (2.0 * sigma * sigma))
        }
        return total
    }

    /**
     * 取出相机周围**可能看见**的星。
     *
     * 只遍历相机周围的网格，不建全局星表。返回的列表未排序、未做屏幕裁剪，
     * 渲染器负责投影与亮度筛选。
     *
     * @param camera 当前相机（用位置与视线剔除背后的格子）
     * @param radiusLightYears 星场视程（光年）；超出这个半径的星不生成
     * @return 候选星列表（世界坐标、本征亮度、色温）
     */
    fun starsAround(camera: FlightCamera, radiusLightYears: Double): List<StarParticle> {
        require(radiusLightYears > 0.0) { "radiusLightYears 必须 > 0" }
        val center = camera.positionLightYears
        val cellSize = cellSizeLightYears
        val minCellX = floor((center.x - radiusLightYears) / cellSize).toInt()
        val maxCellX = floor((center.x + radiusLightYears) / cellSize).toInt()
        val minCellY = floor((center.y - radiusLightYears) / cellSize).toInt()
        val maxCellY = floor((center.y + radiusLightYears) / cellSize).toInt()
        val minCellZ = floor((center.z - radiusLightYears) / cellSize).toInt()
        val maxCellZ = floor((center.z + radiusLightYears) / cellSize).toInt()

        // 球的体积只占外接立方体的 52%，先用"格心到相机的距离"剔掉大部分。
        val radiusWithCellDiagonal = radiusLightYears + cellSize * 0.87
        val radiusSquared = radiusWithCellDiagonal * radiusWithCellDiagonal

        // 只保留视线前方 ± 一个视程的格子：转身时下一帧再生成背后的星，
        // 不需要为"当前看不见的方向"付哈希成本。
        val forward = camera.forward
        val behindLimit = -radiusWithCellDiagonal

        val stars = ArrayList<StarParticle>(4096)
        for (cellX in minCellX..maxCellX) {
            for (cellY in minCellY..maxCellY) {
                for (cellZ in minCellZ..maxCellZ) {
                    val cellCenter = Vec3(
                        (cellX + 0.5) * cellSize,
                        (cellY + 0.5) * cellSize,
                        (cellZ + 0.5) * cellSize,
                    )
                    val offset = cellCenter - center
                    val distanceSquared = offset.dot(offset)
                    if (distanceSquared > radiusSquared) continue
                    if (offset.dot(forward) < behindLimit) continue

                    val density = densityFactor(cellCenter)
                    val count = stochasticStarCount(cellX, cellY, cellZ, density)
                    for (index in 0 until count) {
                        stars += starOfCell(cellX, cellY, cellZ, index)
                    }
                }
            }
        }
        return stars
    }

    /** 一个格子里某颗星的确定性生成；位置、亮度、色温全部来自哈希。 */
    private fun starOfCell(cellX: Int, cellY: Int, cellZ: Int, index: Int): StarParticle {
        val originX = cellX * cellSizeLightYears
        val originY = cellY * cellSizeLightYears
        val originZ = cellZ * cellSizeLightYears
        val position = Vec3(
            originX + unit(cellX, cellY, cellZ, index, 0) * cellSizeLightYears,
            originY + unit(cellX, cellY, cellZ, index, 1) * cellSizeLightYears,
            originZ + unit(cellX, cellY, cellZ, index, 2) * cellSizeLightYears,
        )
        val temperatureRoll = unit(cellX, cellY, cellZ, index, 3)
        val brightRoll = unit(cellX, cellY, cellZ, index, 4)
        val fluxRoll = unit(cellX, cellY, cellZ, index, 5)
        val luminosity = if (brightRoll > 1.0 - BRIGHT_STAR_FRACTION) {
            // 极亮星：少数"眩光级"的星，撑起夜空的层次。
            4.0 + 26.0 * fluxRoll.pow(3.0)
        } else {
            // 暗星幂指数必须大：否则大部分星都带明显亮度，叠起来会把天刷灰。
            0.03 + 1.25 * fluxRoll.pow(6.0)
        }
        return StarParticle(
            worldPositionLightYears = position,
            luminosity = luminosity,
            temperatureRoll = temperatureRoll,
            cellCoordinate = CellCoordinate(cellX, cellY, cellZ),
            indexInCell = index,
        )
    }

    /**
     * 按密度做"随机取整"：期望 `maxStarsPerCell × density` 颗，
     * 用哈希决定小数部分是否进位。这样远离银河时星会**逐渐**变稀，而不是整格整格地消失。
     */
    private fun stochasticStarCount(cellX: Int, cellY: Int, cellZ: Int, density: Double): Int {
        val expected = (maxStarsPerCell * density).coerceIn(0.0, maxStarsPerCell.toDouble())
        val whole = expected.toInt()
        val fraction = expected - whole
        val roll = unit(cellX, cellY, cellZ, 0, 6)
        return whole + if (roll < fraction) 1 else 0
    }

    /** 一个 `[0,1)` 的确定性哈希值；`channel` 区分同一颗星的 6 个分量。 */
    private fun unit(cellX: Int, cellY: Int, cellZ: Int, index: Int, channel: Int): Double {
        var hash = mix(seed, 0x9E3779B97F4A7C15uL.toLong())
        hash = mix(hash, epoch.toLong())
        hash = mix(hash, cellX.toLong())
        hash = mix(hash, cellY.toLong())
        hash = mix(hash, cellZ.toLong())
        hash = mix(hash, index.toLong())
        hash = mix(hash, channel.toLong())
        hash = mix(hash, hash ushr 33)
        hash *= 0xFF51AFD7ED558CCDuL.toLong()
        hash = mix(hash, hash ushr 33)
        hash *= 0xC4CEB9FE1A85EC53uL.toLong()
        hash = mix(hash, hash ushr 33)
        return (hash ushr 11).toDouble() / 9007199254740992.0
    }

    companion object {
        /** 太阳到银心距离（光年，8 kpc）。 */
        const val SOL_RADIUS_LIGHT_YEARS: Double = 26_000.0

        /** 薄盘标长（光年）。文献值 2.6 kpc ≈ 8,480 ly（Jurić 2008 Table 10）；
         * 这里放大到 10,000 ly（+18%），让 450 ly 视程内能看出"疏—密"的层次。
         * 这是**艺术夸张**，已写进 `docs/findings/2026-11-08-sky-particles-and-range-transition.md`。
         */
        const val THIN_DISK_SCALE_LENGTH_LIGHT_YEARS: Double = 10_000.0

        /** 薄盘标高（光年，约 0.31 kpc）。 */
        const val THIN_DISK_SCALE_HEIGHT_LIGHT_YEARS: Double = 1_000.0

        /** 厚盘密度占比（相对薄盘）。 */
        const val THICK_DISK_FRACTION: Double = 0.12

        /** 厚盘标长（光年，约 3.6 kpc）。 */
        const val THICK_DISK_SCALE_LENGTH_LIGHT_YEARS: Double = 11_700.0

        /** 厚盘标高（光年，约 0.9 kpc）。 */
        const val THICK_DISK_SCALE_HEIGHT_LIGHT_YEARS: Double = 2_900.0

        /** 晕的归一化占比（相对薄盘）。 */
        const val HALO_FRACTION: Double = 0.0051

        /** 晕的径向幂指数（Jurić 2008）。 */
        const val HALO_SLOPE: Double = 2.8

        /** 晕在坚直方向的压扁系数（`r = sqrt(R² + (z/0.64)²)`）。 */
        const val HALO_FLATTENING: Double = 0.64

        /** 核球额外密度倍数（只在银心附近起作用）。
         * 注意：Jurić 2008 的 Table 10 **没有**核球分量，这一项是本 demo 为"银心方向更密"
         * 额外加的观感项，因此只在 `r ≲ 5,000 ly` 生效，不影响太阳附近的标定。
         */
        const val BULGE_FRACTION: Double = 3.0

        /** 核球半径（光年，约 1.5 kpc）。 */
        const val BULGE_RADIUS_LIGHT_YEARS: Double = 5_000.0

        /** 核球在竖直方向的压扁系数。 */
        const val BULGE_FLATTENING: Double = 4.0

        /** 密度因子上限：防止银心方向 / 星系中心单格生成过多星点拖慢渲染。
         * 飞越式演示在星系心里最密；1.6 ≈ 每 30 ly 格最多 13 颗，
         * 450 ly 视程内约 2 万颗候选（渲染器还会按视亮度再筛）。
         */
        const val MAX_DENSITY_FACTOR: Double = 1.6

        /** 极亮星占比。2% 已经能保证"满天有几颗亮星"，再高会像阴天。 */
        const val BRIGHT_STAR_FRACTION: Double = 0.02

        /** 64 位混合；与 `StarField` 同一套常量，跨 JVM 稳定。 */
        private fun mix(hash: Long, value: Long): Long =
            (hash xor value) * 0x100000001B3L
    }
}
