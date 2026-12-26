package com.spacetraveler.surface

import com.spacetraveler.celestial.appearance.PlanetAppearance
import com.spacetraveler.celestial.appearance.PlanetPreset
import com.spacetraveler.celestial.color.LinearColor
import com.spacetraveler.math.LinearRgb
import com.spacetraveler.math.MutableLinearRgb
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.planet.PlanetSurfaceKind
import com.spacetraveler.planet.SurfaceClimate
import com.spacetraveler.planet.SurfaceRegime
import com.spacetraveler.planet.SurfaceStyle

/**
 * 父项目的天体 → `celestial` 的**外观配方**（唯一的映射入口）。
 *
 * ## 为什么必须有这一层，而不是让各处自己 `PlanetAppearance.of(...)`
 *
 * "哪颗天体长什么样"只能有一个来源（ADR-0021 的替换口径：旧的外观生成管线已删除）。
 * 如果 `GasGiantSurfacePainter`、`SphereProxy`、`TerrainSurfacePainter` 各写一次映射，
 * 同一个预设号在不同带里就会给出不同的颜色 —— 跨带切换时画面会跳（历史上已经因为
 * "远处条带、近处条纹"两套公式踩过一次，见 `SphereProxy.buildBandedShell` 的注释）。
 *
 * ## 未带外观记录时的兼容预设
 *
 * | 输入 | 预设 | 理由 |
 * | --- | --- | --- |
 * | 气巨（`GAS_GIANT`） | `GAS_GIANT` | 云顶当表面，暖色条带（木星 / 土星） |
 * | 冰巨（`ICE_GIANT`） | `ICE_GIANT` | 云顶当表面，青蓝条带（天王星 / 海王星） |
 * | 岩质且有大气 | `EARTHLIKE` | 有海洋与云；色板含深浅海 |
 * | 岩质且干旱（火星 / 水星） | `MARTIAN` | 无液态水海洋、暖色沙原、薄尘霾 |
 * | 岩质且浓云（金星） | `DESERT`（暂） | 至少不会画成蓝海绿地；真正的黄云外观仍待补 |
 * | 岩质且无大气 | `DESERT` | 色板全为矿物色，低地不会出现"没有水的蓝色海洋" |
 *
 * 判据是 [BodyScale.climate]（由 `SurfaceClimateRules.of` 从温度 / 反照率算出来），
 * **不是** `hasAtmosphere`：火星有大气，但它不是"湿的"（2026-11-18 用户反馈的根因）。
 *
 * 有外观记录时统一读 [BodyScale.appearanceSeed] 和分型色板，地形采样仍用旧种子。
 */
object PlanetAppearanceSource {

    /**
     * 一颗天体的外观配方。
     *
     * @param kind 表面类别（由 `PlanetLanding.surfaceKindOf` 从生成侧映射过来）
     * @param body 天体尺度；分型在生成侧已完成，渲染器不二次选择
     * @return 该天体的完整外观配方（色板 / 海平面 / 带纹 / 大气 / 光照）
     */
    fun appearanceOf(kind: PlanetSurfaceKind, body: BodyScale): PlanetAppearance {
        val style = body.surface?.style ?: return legacy(kind, body)
        val gas = kind != PlanetSurfaceKind.ROCKY
        // 降落时有些调用方会在气巨上请求岩质代理，不能给它塞四槽气体色板。
        if (gas != (style.regime == SurfaceRegime.GIANT)) return legacy(kind, body)
        val palette = palettes.getValue(style)
        val seed = body.appearanceSeed
        if (gas) {
            val preset = if (kind == PlanetSurfaceKind.ICE_GIANT) PlanetPreset.ICE_GIANT else PlanetPreset.GAS_GIANT
            val base = PlanetAppearance.of(preset, seed).copy(palette = palette)
            return when (style) {
                SurfaceStyle.G1 -> base.copy(bandFrequency = 4.0, bandTurbulence = 0.55, stormStrength = 0.08)
                SurfaceStyle.G2 -> base.copy(bandFrequency = 9.0, bandTurbulence = 1.2, stormStrength = 0.86)
                SurfaceStyle.G3 -> base.copy(bandFrequency = 14.0, bandTurbulence = 0.8, stormStrength = 0.20)
                SurfaceStyle.G4 -> base.copy(bandFrequency = 6.5, bandTurbulence = 1.8, stormStrength = 0.95)
                SurfaceStyle.G5 -> base.copy(bandFrequency = 5.0, bandTurbulence = 2.0, stormStrength = 0.45)
                SurfaceStyle.G6 -> base.copy(bandFrequency = 3.5, bandTurbulence = 1.4, stormStrength = 0.30)
                else -> error("缺少巨行星外观 $style")
            }
        }
        val preset = when {
            style == SurfaceStyle.O1 || style == SurfaceStyle.O2 -> PlanetPreset.EARTHLIKE
            style == SurfaceStyle.C1 -> PlanetPreset.DESERT
            !body.hasAtmosphere -> PlanetPreset.MOON
            else -> PlanetPreset.MARTIAN
        }
        val base = PlanetAppearance.of(preset, seed)
        return base.copy(
            palette = palette,
            seaLevel = when (style) {
                SurfaceStyle.O1 -> base.seaLevel
                SurfaceStyle.O2 -> 0.56
                else -> 0.0
            },
            cloudCoverage = when {
                !body.hasAtmosphere -> 0.0
                style == SurfaceStyle.C1 -> 0.93
                style == SurfaceStyle.O3 -> 0.28
                style.regime == SurfaceRegime.MOLTEN -> 0.0
                else -> base.cloudCoverage
            },
        )
    }

    /** sRGB 转线性光只做一次。暗涡和亮涡分开取色，沿用既有气体着色器槽位。 */
    private val palettes = SurfaceStyle.entries.associateWith { style ->
        val colors = style.srgb.map { LinearColor.fromSrgb255(it shr 16, it shr 8 and 255, it and 255) }
        if (style.regime == SurfaceRegime.GIANT) {
            listOf(colors[1], colors[2], colors[4], colors[if (style == SurfaceStyle.G2) 0 else 3])
        } else {
            colors
        }
    }

    /** 旧存档、独立探针和没有完整系统身份的天体沿用 v1。 */
    private fun legacy(kind: PlanetSurfaceKind, body: BodyScale): PlanetAppearance =
        when (kind) {
            PlanetSurfaceKind.GAS_GIANT -> PlanetAppearance.of(PlanetPreset.GAS_GIANT, body.seed)
            PlanetSurfaceKind.ICE_GIANT -> PlanetAppearance.of(PlanetPreset.ICE_GIANT, body.seed)
            PlanetSurfaceKind.ROCKY ->
                PlanetAppearance.of(
                    preset =
                        when {
                            // 无大气优先：手工构造的 BodyScale 可能把 climate 留在默认温带
                            !body.hasAtmosphere -> PlanetPreset.DESERT
                            body.climate == SurfaceClimate.ARID -> PlanetPreset.MARTIAN
                            // 浓云行星暂用荒漠色板：金星的黄云外观要单独的云顶配方（见类注释）
                            body.climate == SurfaceClimate.CLOUDED -> PlanetPreset.DESERT
                            else -> PlanetPreset.EARTHLIKE
                        },
                    seed = body.seed,
                )
        }

    /**
     * 把 `celestial` 的双精度线性色拷进父项目的单精度顶点色容器。
     *
     * 两个类型不能合并：`celestial` 是纯公式层（按 ADR-0021 逐字迁入，不改），
     * 父项目的 `LinearRgb` 是顶点色容器（单精度、带可变版本）。
     * 转换只在**这一处**发生，避免两套色类型在渲染路径上混用。
     *
     * @param out 写入目标（复用容器，调用方自备）
     * @param red 线性红（`[0, ∞)`）
     * @param green 线性绿
     * @param blue 线性蓝
     */
    internal fun writeLinearColor(out: MutableLinearRgb, red: Double, green: Double, blue: Double) {
        out.set(red.toFloat(), green.toFloat(), blue.toFloat())
    }

    /**
     * 单次分配的转换（供顶点色这类"一次一个"的调用点使用）。
     *
     * @param red 线性红（`[0, ∞)`）
     * @param green 线性绿
     * @param blue 线性蓝
     */
    internal fun toLinearRgb(red: Double, green: Double, blue: Double): LinearRgb =
        LinearRgb(red.toFloat(), green.toFloat(), blue.toFloat())
}
