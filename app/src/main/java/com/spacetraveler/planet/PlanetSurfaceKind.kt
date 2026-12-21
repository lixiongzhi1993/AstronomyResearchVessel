package com.spacetraveler.planet

/**
 * 一颗行星用哪种**表面类别**：有没有固体地表、有没有云顶。
 *
 * ## 为什么单独成文件、且放在 `planet`
 *
 * 生成侧的 `PlanetKind` 还有"矮行星 / 卫星"这类纯叙事分类，而着色只关心
 * "有没有固体地表、有没有云顶"这一件事。把两者绑成一个枚举会让渲染层
 * 反向依赖生成侧；组合根做一次映射即可（`PlanetKind.GAS_GIANT → GAS_GIANT`，其余 `ROCKY`）。
 *
 * 它是**行星描述数据**（"这颗天体是什么"），不是渲染实现：`universe`（星表 / 天空布局）
 * 与 `surface`（地形 / 着色）都要读它，所以与 `BodyScale` / `SurfaceClimate` 一起
 * 归 `planet` 叶子包，两侧都以它为下游（见 ADR-0025）。
 */
enum class PlanetSurfaceKind {
    /** 岩质 / 冰质：`TerrainHeightField` + `SurfaceColorizer`。 */
    ROCKY,

    /** 气巨（木星 / 土星）：没有固体表面，最低一层是云顶，暖色条带（`landing-next-implementation-plan.md` §3.5）。 */
    GAS_GIANT,

    /** 冰巨（天王星 / 海王星）：与气巨同为云顶 + 条带，但配色走青蓝冰巨色板。 */
    ICE_GIANT,
}
