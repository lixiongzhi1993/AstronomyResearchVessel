package com.spacetraveler.universe

import com.spacetraveler.galaxy.InteriorSkyParameters
import com.spacetraveler.galaxy.InteriorSkyRadiance
import com.spacetraveler.universe.adapter.displayBrightness

/**
 * 天图烘焙只认这一份契约：**给定银道坐标，给出一条视线的亮度、颜色与消光**。
 *
 * ## 为什么要有接口
 *
 * 本轮换掉了内部天图的来源（父项目自研的视线积分 → 子项目的积分器 + 底光标定）。
 * 贴图烘焙（`GalaxySkyTexture`）与缓存（`GalaxySkyTextureCache`）不该知道用的是哪一个：
 * 换来源时只改组合根一行，出图代码一行不动（`modular-decoupling.mdc` 的验金石）。
 *
 * ## 单位
 *
 * - 坐标：银经 `l`（度，0 = 星系中心）、银纬 `b`（度，0 = 盘面）
 * - `radiance`：任意单位的面亮度，只用于相对比较
 * - 颜色：线性 0–1（不是 sRGB）
 * - `extinctionAv`：星等
 */
interface GalaxySkyRadianceSource {

    /**
     * 贴图亮度的上限（`displayBrightness` 的最大值）。
     *
     * 出图时用它把"亮度 → 0–1 的掩码"归一；不同来源允许不同上限，
     * 但同一张图里必须一致，否则细节层的强度会跟着来源跳。
     */
    val displayPeak: Float

    /** 采样一条视线。任何输入都返回有限值，不抛异常。 */
    fun sample(longitudeDegrees: Float, latitudeDegrees: Float): GalaxySkySample

    /** 面亮度 → 贴图亮度（0–[displayPeak]）。 */
    fun displayBrightness(radiance: Float): Float

    /** 日志用的来源描述（星系 id / 观察点 / 积分步数）；不该参与渲染判定。 */
    fun describe(): String
}

/**
 * 新来源：子项目积分器（[InteriorSkyRadiance]）＋ 未分辨星光底光。
 *
 * 星系配方由 [GalaxyModelRecipe] 从稳定 id 派生，与贴片 / 贴脸模型**同一份**，
 * 所以"外面看到的盘"和"进去后看到的带"是同一颗。
 *
 * 2026-11-15（P4b）：旧自研模型 `GalaxySkyModel` 的 A/B 包装（`LegacySkyRadianceSource`）
 * 随模型一起退役 —— 对照已经做完，留着只会让"现在用的是哪条公式"每次都要查一遍。
 *
 * @param radiance 标定后的内部天图
 * @param galaxyId 星系稳定 id（只为日志与排障，不参与采样）
 */
class InteriorSkyRadianceSource(
    private val radiance: InteriorSkyRadiance,
    private val galaxyId: String = "",
) : GalaxySkyRadianceSource {

    override val displayPeak: Float get() = DISPLAY_PEAK

    override fun sample(longitudeDegrees: Float, latitudeDegrees: Float): GalaxySkySample {
        val sample = radiance.sample(longitudeDegrees.toDouble(), latitudeDegrees.toDouble())
        return GalaxySkySample(
            radiance = sample.radiance.toFloat(),
            red = sample.red.toFloat().coerceIn(0f, 1f),
            green = sample.green.toFloat().coerceIn(0f, 1f),
            blue = sample.blue.toFloat().coerceIn(0f, 1f),
            extinctionAv = sample.extinctionAv.toFloat(),
        )
    }

    override fun displayBrightness(radiance: Float): Float =
        this.radiance.displayBrightness(radiance.toDouble()).toFloat()

    override fun describe(): String =
        "子项目积分/星系=$galaxyId 观察者R=${"%.2f".format(radiance.parameters.observerRadiusKpc)}kpc" +
            " z=${"%.3f".format(radiance.parameters.observerHeightKpc)}kpc" +
            " 步数=${radiance.parameters.marchSteps}" +
            " 中心L=${"%.4f".format(radiance.centerRadiance)} 底光L=${"%.4f".format(radiance.ambientRadiance)}" +
            " 极区=${"%.2f".format(radiance.magnitudeOf(radiance.sample(0.0, 90.0).radiance))}mag"

    /** 北银极方向的星等（`mag/arcsec²`）：日志与调试回执用，验标定是否还在锚点上。 */
    fun magnitudeOfPole(): Double = radiance.magnitudeOf(radiance.sample(0.0, 90.0).radiance)

    companion object {
        /**
         * 显示亮度上限。
         *
         * 取 1：`displayBrightness` 已经把"中心"映射到 1（相对辐射比开方）。
         */
        const val DISPLAY_PEAK: Float = 1f

        /** 按星系稳定 id 造一份新来源（组合根调用）。 */
        fun of(galaxyId: String, parameters: InteriorSkyParameters = InteriorSkyParameters()): InteriorSkyRadianceSource =
            InteriorSkyRadianceSource(InteriorSkyRadiance(parameters, GalaxyModelRecipe.of(galaxyId)), galaxyId)
    }
}
