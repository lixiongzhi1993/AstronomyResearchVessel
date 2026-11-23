package com.spacetraveler.surface

import com.spacetraveler.celestial.appearance.PlanetAppearance
import com.spacetraveler.celestial.appearance.PlanetPreset
import com.spacetraveler.math.LinearRgb
import com.spacetraveler.math.MutableLinearRgb
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.planet.PlanetSurfaceKind
import com.spacetraveler.planet.SurfaceClimate
import com.spacetraveler.planet.SurfaceClimateRules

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
 * ## 预设与种子怎么选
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
 * 种子一律取 [BodyScale.seed]：同一天体在 T1 / T2 / 顶点色 / 曲壳光栅四条路径上必须同貌。
 */
object PlanetAppearanceSource {

    /**
     * 一颗天体的外观配方。
     *
     * @param kind 表面类别（由 `PlanetLanding.surfaceKindOf` 从生成侧映射过来）
     * @param body 天体尺度；只读 `hasAtmosphere` / `climate` / `seed`，半径不参与配方
     * @return 该天体的完整外观配方（色板 / 海平面 / 带纹 / 大气 / 光照）
     */
    fun appearanceOf(kind: PlanetSurfaceKind, body: BodyScale): PlanetAppearance =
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
