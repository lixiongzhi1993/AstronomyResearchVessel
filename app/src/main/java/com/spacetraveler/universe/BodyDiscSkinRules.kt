package com.spacetraveler.universe

import com.spacetraveler.planet.SurfaceClimate
import com.spacetraveler.planet.SurfaceClimateRules
import com.spacetraveler.planet.SurfaceOrigin
import com.spacetraveler.planet.SurfaceRegime
import com.spacetraveler.skin.EarthIdentity
import com.spacetraveler.universe.adapter.BodyDiscSkin

/**
 * 「哪颗天体在 T0 圆面上用哪个图集槽」的**唯一判定入口**。
 *
 * ## 为什么单独一个对象，而不在各生产者里写 when
 *
 * 窗外天体有两个生产者（`SystemSkyFromCruise` 的巡航快照、`SystemSkyLayout` 的等分布局），
 * 它们必须给同一颗天体选**同一个槽**。否则同一颗行星在"巡航中看到的"与"到站后看到的"
 * 会换一张脸 —— 而这种缺陷不会报错、不会崩溃，只能靠人眼发现（KB C20）。
 *
 * ## 判据与 T1 / T2 的色板同源
 *
 * 槽位选择复用 `PlanetAppearanceSource` 的那张表：气巨 / 冰巨直接按类型，
 * 岩质按 [`SurfaceClimateRules`] 得到的气候决定"荒漠"还是"通用（类地）"，
 * 矮行星按平衡温度决定"冰质"还是"荒漠"（见 [DWARF_ICE_MAX_TEMPERATURE_K]）。
 * 数字（`hasAtmosphere` / `albedo` / 平衡温度）都来自 `Planet` 本身，
 * 所以 T0 圆面与 T1 顶点色看到的"这颗是什么"是同一个判据。
 *
 * ## 类地行星的未做项
 *
 * 类地行星（温带、有海洋）仍用通用槽：真实反照率只有地球那一份皮肤。
 */
object BodyDiscSkinRules {

    /**
     * 一颗行星的圆面槽位。
     *
     * @param planet 生成侧行星（读 `name` / `kind` / `albedo` / 平衡温度）
     * @return 该天体在 T0 图集里的槽
     */
    fun of(planet: Planet): BodyDiscSkin {
        // 通用灰度圆面才接受天体自己的色调，避免给冰原或熔岩套上统一的沙漠色。
        val surface = planet.surface
        if (surface?.origin == SurfaceOrigin.INFERRED && surface.style.regime != SurfaceRegime.GIANT) {
            return BodyDiscSkin.GENERIC
        }
        // 太阳系的真实地球有独立反照率。
        if (EarthIdentity.isEarth(planet.name)) return BodyDiscSkin.EARTH
        return when (planet.kind) {
            PlanetKind.GAS_GIANT -> BodyDiscSkin.GAS_GIANT
            PlanetKind.ICE_GIANT -> BodyDiscSkin.ICE_GIANT
            // 矮行星：柯伊伯带的几颗远低于冰线（冥王星 37 K / 妊神星 30 K），
            // 近的谷神星却是岩石（≈164 K）⇒ 按平衡温度分，而不是一律画荒漠。
            PlanetKind.DWARF_PLANET ->
                if (planet.equilibriumTemperatureK <= DWARF_ICE_MAX_TEMPERATURE_K) {
                    BodyDiscSkin.ICE
                } else {
                    BodyDiscSkin.DESERT
                }
            PlanetKind.TERRESTRIAL, PlanetKind.SUPER_EARTH ->
                when (
                    SurfaceClimateRules.of(
                        hasAtmosphere = true,
                        albedo = planet.albedo,
                        equilibriumTemperatureK = planet.equilibriumTemperatureK,
                    )
                ) {
                    // 温带且有可能是海洋 ⇒ 通用强度圆面 + 生成侧 tint（旧观感）
                    SurfaceClimate.TEMPERATE -> BodyDiscSkin.GENERIC
                    // 干旱 / 浓云 / 无大气 ⇒ 矿物色荒漠；浓云行星的黄云外观留给 B6
                    SurfaceClimate.ARID,
                    SurfaceClimate.CLOUDED,
                    SurfaceClimate.AIRLESS,
                    -> BodyDiscSkin.DESERT
                }
        }
    }

    /**
     * 一颗卫星的圆面槽位。
     *
     * 卫星全部按"无大气岩质"处理（月球是灰的，不该借用母行星的蓝色 tint），
     * 与 `SystemSkyFromCruise` 里卫星上色的既有口径一致。
     */
    fun ofMoon(moon: Moon? = null): BodyDiscSkin =
        if (moon?.surface?.style?.regime == SurfaceRegime.ICE) BodyDiscSkin.ICE else BodyDiscSkin.DESERT
}

/**
 * 矮行星"冰质"与"荒漠"的分界（平衡温度，K）。
 *
 * ## 为什么是这个数
 *
 * 冰与岩石的分界不是水冰熔点，而是**挥发物能不能长期留住**：水冰在 150 K 以下基本不升华，
 * 而 100 K 以下连 CO₂ / N₂ 都能以霜的形式留住。真实太阳系的两端留了很大的空档：
 *
 * | 天体 | 半长轴 | 平衡温度 | 实际外观 |
 * | --- | --- | --- | --- |
 * | 谷神星 | 2.77 AU | ≈164 K（本项目的 `PlanetModel` 算得 162–166 K） | 岩质，灰褐 |
 * | 冥王星 | 39.5 AU | ≈37 K | 冰质，霜白 + 暗红盆地 |
 * | 妊神星 / 鸟神星 / 阋神星 | 43–68 AU | ≈28–31 K | 冰质 |
 *
 * 取 120 K：离两簇都留了 30 K 以上余量，改恒星光度或反照率不会让某颗天体中途翻面；
 * 也远高于类地行星（地球 255 K / 火星 210 K），不会影响 `TERRESTRIAL` 分支。
 */
internal const val DWARF_ICE_MAX_TEMPERATURE_K = 120.0
