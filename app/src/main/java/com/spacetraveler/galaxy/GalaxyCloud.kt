package com.spacetraveler.galaxy

import com.spacetraveler.math.LinearColor

/**
 * 点云里的一颗亮星 / HII 区。
 *
 * ## 单位与坐标系
 *
 * 位置是**星系盘坐标**，单位 **kpc**：原点在星系中心，`+Y` 为盘面法线（北），
 * 盘面在 `y = 0`。这是 [GalaxySampler] 与 [GalaxyModel] 的原始坐标系，
 * 换算成"米"是适配层的事（`universe.adapter.GalaxyModelRig`）。
 *
 * @param xKpc 盘坐标 X（kpc）
 * @param yKpc 盘坐标 Y，即**高度**（kpc）；盘面 |y| 很小，核球会大一些
 * @param zKpc 盘坐标 Z（kpc）
 * @param flux 光度（线性、任意单位）。**点光源约定为总光度**；
 *   `radiusKpc > 0` 的扩展天体（HII 区）约定为 `面亮度 × π·r²`
 * @param red 线性光红分量（0..∞，允许 HDR）
 * @param green 线性光绿分量（0..∞）
 * @param blue 线性光蓝分量（0..∞）
 * @param radiusKpc 物理半径（kpc）；`0` 表示"按星点 PSF 画"，不是"零尺寸"
 */
data class GalaxyCloudStar(
    val xKpc: Double,
    val yKpc: Double,
    val zKpc: Double,
    val flux: Double,
    val red: Double,
    val green: Double,
    val blue: Double,
    val radiusKpc: Double,
) {

    /** 到星系中心的盘面距离（kpc）；判"是否落在盘内"用它，不用三维距离。 */
    fun diskRadiusKpc(): Double = kotlin.math.hypot(xKpc, zKpc)
}

/**
 * 一个尘埃团块：只挡光，不发光。
 *
 * @param xKpc 盘坐标 X（kpc）
 * @param yKpc 盘坐标 Y（kpc）
 * @param zKpc 盘坐标 Z（kpc）
 * @param opacity `[0, 1)`：正对团块中心时挡掉多少光
 * @param radiusKpc 团块物理半径（kpc）
 */
data class GalaxyDustCloud(
    val xKpc: Double,
    val yKpc: Double,
    val zKpc: Double,
    val opacity: Double,
    val radiusKpc: Double,
)

/**
 * 一颗星系的**离散点云**：跃迁目标升级成 3D 模型时唯一需要拿到的数据。
 *
 * ## 为什么只带点、不带贴图
 *
 * 点数与贴图是两条成本完全不同的路径（贴图一次烘焙、点云一次建网格）。
 * 把两者都塞进一个类型，调用方就会不自觉地"都要"。这里只给点，
 * 弥散光 / 尘埃的**面**由 `GalaxyPlate` 单独出（同源于 [GalaxyParameters]）。
 *
 * ## 为什么保留 [parameters]
 *
 * 贴片、点云、内部天球三处必须由**同一份配方**生成（ADR-0020 §2 决策 1），
 * 携带配方让适配层能校验"这份点云与那张贴片是同一颗星系"。
 *
 * @param parameters 生成这份点云用的配方（含 seed）
 * @param stars 亮星 / HII，已按 [GalaxyCloudStar.flux] **降序**排好
 * @param dust 尘埃团块（可为空）
 */
data class GalaxyCloud(
    val parameters: GalaxyParameters,
    val stars: List<GalaxyCloudStar>,
    val dust: List<GalaxyDustCloud>,
) {

    /** 盘半径（kpc）：点云里所有非核球成员都不应超过它太多。 */
    val diskRadiusKpc: Double get() = parameters.diskRadiusKpc.toDouble()

    /** 总光度（线性、任意单位）；调曝光时用它做归一化。 */
    fun totalFlux(): Double = stars.sumOf { it.flux }
}

/**
 * 把 [GalaxySampler] 的随机采样收成一份 [GalaxyCloud]。
 *
 * ## 为什么要有这一层
 *
 * 采样器是按"类"分开吐的（盘星 / 亮臂星 / 核球星 / HII / 尘埃），每条产线的
 * 数量配比与截断策略属于**展示决策**（几点云够撑住一颗星系），不该散落在适配层。
 * 集中在这里之后，调"模型看起来空不空"只改这一个文件。
 *
 * ## 确定性
 *
 * 所有随机量都来自 [GalaxyParameters.seed]，因此 `(parameters, starCount)` 相同
 * 必然得到逐位相同的点云（`GalaxyCloudTest` 锁这一条）。
 */
object GalaxyCloudBuilder {

    /** 默认点数：贴脸时 6000 颗已足够铺满一扇窗（再多只是叠亮，不加结构）。 */
    const val DEFAULT_STAR_COUNT = 6000

    /** 尘埃团块相对点数的比例：1/8。经验值——再密会让盘面糊成一片灰。 */
    private const val DUST_PER_STAR = 0.125

    /**
     * 生成一份点云。
     *
     * @param parameters 星系配方（决定形态、旋臂与随机流）
     * @param starCount 目标星点数（上限；实际返回数量等于它，除非采样异常）
     * @return 点云；`starCount <= 0` 时返回空云（调用方自己去判"该不该建模型"）
     */
    fun build(parameters: GalaxyParameters, starCount: Int = DEFAULT_STAR_COUNT): GalaxyCloud {
        if (starCount <= 0) return GalaxyCloud(parameters, emptyList(), emptyList())

        val sampler = GalaxySampler(GalaxyModel(parameters))
        val stars = ArrayList<GalaxyCloudStar>(starCount + 8)
        val sink = GalaxySpriteSink { xKpc, yKpc, zKpc, flux, color, radiusKpc, _ ->
            stars.add(cloudStarOf(xKpc, yKpc, zKpc, flux, color, radiusKpc))
        }

        // 配比：盘面星给"盘"，亮臂星给"旋臂更亮"，核球星给"中心一团"，
        // HII 只占 2% 但要够亮——它们是画面上唯一能看出的"粉红颗粒"。
        val diskCount = (starCount * 0.55).toInt()
        val armCount = (starCount * 0.28).toInt()
        val bulgeCount = (starCount * 0.15).toInt()
        val hiiCount = (starCount * 0.02).toInt().coerceAtLeast(1)
        sampler.emitDiskStars(diskCount, sink)
        sampler.emitBrightArmStars(armCount, sink)
        sampler.emitBulgeAndBarStars(bulgeCount, sink)
        sampler.emitHiiRegions(hiiCount, sink)

        val dust = ArrayList<GalaxyDustCloud>((starCount * DUST_PER_STAR).toInt() + 1)
        sampler.emitDustClouds((starCount * DUST_PER_STAR).toInt()) { xKpc, yKpc, zKpc, opacity, radiusKpc ->
            dust.add(GalaxyDustCloud(xKpc, yKpc, zKpc, opacity, radiusKpc))
        }

        // 按光度降序：截断时留下的一定是"最看得出结构"的那些（亮星 / HII / 核球）。
        stars.sortWith(compareByDescending { it.flux })
        val kept = if (stars.size > starCount) stars.subList(0, starCount).toList() else stars
        return GalaxyCloud(parameters, kept, dust)
    }

    /** 把采样器吐出的一条记录转成点云星点；颜色取线性 RGB 三分量。 */
    private fun cloudStarOf(
        xKpc: Double,
        yKpc: Double,
        zKpc: Double,
        flux: Double,
        color: LinearColor,
        radiusKpc: Double,
    ): GalaxyCloudStar = GalaxyCloudStar(
        xKpc = xKpc,
        yKpc = yKpc,
        zKpc = zKpc,
        flux = flux,
        red = color.r,
        green = color.g,
        blue = color.b,
        radiusKpc = radiusKpc,
    )
}
