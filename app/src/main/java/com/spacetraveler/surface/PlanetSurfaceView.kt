package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3

/**
 * 一颗行星在 T2 曲壳带里用哪种**表面着色器**。
 *
 * ## 为什么在 `surface` 里另立一个枚举
 *
 * 生成侧的 `PlanetKind` 还有"矮行星 / 卫星"这类纯叙事分类，而着色只关心
 * "有没有固体地表、有没有云顶"这一件事。把两者绑成一个枚举会让 `surface`
 * 反向依赖生成侧；组合根做一次映射即可（`PlanetKind.GAS_GIANT → GAS_GIANT`，其余 `ROCKY`）。
 */
enum class PlanetSurfaceKind {
    /** 岩质 / 冰质：`TerrainHeightField` + `SurfaceColorizer`。 */
    ROCKY,

    /** 气巨 / 冰巨：没有固体表面，最低一层是云顶（`landing-next-implementation-plan.md` §3.5）。 */
    GAS_GIANT,
}

/**
 * T2 曲壳带的行星星做着色器工厂：把"哪颗行星、在哪、往哪看"变成 [SurfaceViewPainter]。
 *
 * ## 为什么需要工厂而不是让调用方两处 `when`
 *
 * 岩质与气巨的构造参数不同（前者要 [TerrainHeightField]，后者要种子与条带数），
 * 但**进 T2 的条件、天球方向、眼距**完全一致。放在这里之后，
 * 以后新增"熔岩行星 / 海洋行星"只改这一个函数，`PortholeSpace` 与组合根都不用动。
 *
 * ## 天体坐标系
 *
 * 当前三轴取单位阵（与 T1 的 `SphereProxy` 一致：那套代理也没做体自转）。
 * 等 T3 引入体固定坐标时，这里加一个"体姿态"参数即可，调用方不必改。
 */
object PlanetSurfaceView {

    /** 行星表面色默认的太阳方向（天体坐标系）：与 `SphereProxy` 的调用点同一个常量。 */
    val DEFAULT_SUN_DIRECTION_BODY: DoubleVec3 = DoubleVec3(0.0, 0.0, 1.0)

    /**
     * 构造一个行星星做着色器。
     *
     * @param kind 表面类型（决定用哪个着色器）
     * @param body 天体尺度（半径 / 大气 / 种子）
     * @param sunDirectionBody 指向主星的方向（天体坐标系，单位）
     * @param centerDirectionUnit 眼睛 → 天体中心的单位方向（Stage）
     * @param eyeDistanceM 眼睛到天体中心的距离（**物理米**，不是渲染米）
     */
    fun painter(
        kind: PlanetSurfaceKind,
        body: BodyScale,
        sunDirectionBody: DoubleVec3 = DEFAULT_SUN_DIRECTION_BODY,
        centerDirectionUnit: DoubleVec3,
        eyeDistanceM: Double,
    ): SurfaceViewPainter =
        when (kind) {
            PlanetSurfaceKind.ROCKY ->
                TerrainSurfacePainter(
                    body = body,
                    field = TerrainHeightField.forBody(body),
                    toBodyX = DoubleVec3.AXIS_X,
                    toBodyY = DoubleVec3(0.0, 1.0, 0.0),
                    toBodyZ = DoubleVec3(0.0, 0.0, 1.0),
                    sunDirectionBody = sunDirectionBody,
                    centerDirectionUnit = centerDirectionUnit,
                    eyeDistanceM = eyeDistanceM,
                )

            PlanetSurfaceKind.GAS_GIANT ->
                GasGiantSurfacePainter(
                    body = body,
                    seed = body.seed,
                    toBodyX = DoubleVec3.AXIS_X,
                    toBodyY = DoubleVec3(0.0, 1.0, 0.0),
                    toBodyZ = DoubleVec3(0.0, 0.0, 1.0),
                    sunDirectionBody = sunDirectionBody,
                    centerDirectionUnit = centerDirectionUnit,
                    eyeDistanceM = eyeDistanceM,
                )
        }
}
