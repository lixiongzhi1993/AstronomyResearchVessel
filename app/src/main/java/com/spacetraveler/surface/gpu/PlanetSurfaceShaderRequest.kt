package com.spacetraveler.surface.gpu

import com.spacetraveler.celestial.appearance.PlanetAppearance
import com.spacetraveler.celestial.appearance.SurfaceKind
import com.spacetraveler.celestial.terrain.LandformRecipe
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.planet.PlanetSurfaceKind
import com.spacetraveler.surface.TerrainHeightField
import com.spacetraveler.celestial.photometry.SunAngularSize

/**
 * 组合根交给窗面模块的「这一天体的表面用什么配方画」——**与坐标系无关的那一半**。
 *
 * ## 为什么要把请求和参数分开
 *
 * [PlanetSurfaceRecipe] 里有一半字段是**逐窗**的：中心方向（眼睛→天体）、眼距、
 * 像素足迹。它们只有 [com.spacetraveler.porthole.PortholeSpace] 知道（窗在哪、眼在哪）。
 * 而外观 / 天体尺度 / 高程振幅是**逐天体**的，由组合根（`PortholeEditorHost`）决定。
 *
 * 于是这条边界的切法就是：
 *
 * ```
 * 组合根：appearance + body + 高程振幅 + 天体基      → PlanetSurfaceShaderRequest
 * 窗面模块：× 中心方向 / 眼距 / 足迹                → PlanetSurfaceRecipe
 * ```
 *
 * 把逐窗量留在窗面模块里，组合根就不必知道窗的像素尺寸，也不必碰 `WindowViewport`。
 *
 * ## 与 CPU 版共用同一份外观
 *
 * [appearance] 必须来自 `PlanetAppearanceSource.appearanceOf(kind, body)`（与
 * `TerrainSurfacePainter` / `GasGiantSurfacePainter` 同一个函数）——
 * 这是「GPU 版与 CPU 版画的是同一颗星」的唯一保证。
 *
 * @param appearance 外观配方（色板 / 海平面 / 带纹 / kind，全部来自它）
 * @param body 天体尺度（半径 / 种子 / 大气）
 * @param amplitudeM 高程振幅（米，3σ）。**必须与碰撞侧 `terrainFieldOf` 同一个数**
 * @param toBodyX 天体坐标 X 轴在**天球坐标系**里的方向（窗面模块负责乘天球旋转）
 * @param toBodyY 同上，天体 Y
 * @param toBodyZ 同上，天体 Z
 * @param sunDirectionBody 指向主星的方向（天体坐标系，单位）
 * @param usesRealElevation 该天体的地形途径是否读**真实高程**（DEM）。
 *   为 `true` 时 GPU 路径必须关掉：`planetSurface.glsl` 里的高度是程序化公式，
 *   与真实 DEM 天然对不上，两者并存会重演 BUG-0149 那类"换带时地貌跳变"
 * @param seaLevel01Override 该途径的海平面覆盖值（色板归一化位置）；`null` = 用外观配方里的
 * @param landformRecipes 该途径叠的地貌配方（空表 = 没有地貌）。
 *   着色器有与 CPU 逐位同源的坑 / 谷 / 锥 / 丘公式，所以这里把配方直接传下去（P2-B5b）；
 *   只有"五槽装不下"（多余同类配方 / 未知的盐）时 GPU 才退回 CPU 光栅
 */
data class PlanetSurfaceShaderRequest(
    val appearance: PlanetAppearance,
    val body: BodyScale,
    val amplitudeM: Double = TerrainHeightField.forBody(body).amplitudeM,
    val toBodyX: DoubleVec3 = DoubleVec3.AXIS_X,
    val toBodyY: DoubleVec3 = DoubleVec3(0.0, 1.0, 0.0),
    val toBodyZ: DoubleVec3 = DoubleVec3(0.0, 0.0, 1.0),
    val sunDirectionBody: DoubleVec3 = DoubleVec3(0.0, 0.0, 1.0),
    val usesRealElevation: Boolean = false,
    val seaLevel01Override: Double? = null,
    val landformRecipes: List<LandformRecipe> = emptyList(),
    /**
     * 主星在该天体处的物理半角（度，V7）。由组合根按 `asin(R★ / d)` 现算
     * （`SunAngularSize`），缺省为太阳在 1 AU 处（0.2666°）。
     */
    val sunHalfAngleDeg: Double = SunAngularSize.HALF_ANGLE_AT_ONE_AU_DEG.toDouble(),
) {

    /**
     * 配上逐窗量，得到着色器参数。
     *
     * @param centerDirectionUnit 眼睛 → 天体中心的单位方向（**Stage 坐标系**）
     * @param eyeDistanceM 眼睛到天体中心的距离（米）
     * @param texelGroundM 一个窗面像素覆盖的地表米数（米）
     */
    fun recipeOf(
        centerDirectionUnit: DoubleVec3,
        eyeDistanceM: Double,
        texelGroundM: Double,
    ): PlanetSurfaceRecipe =
        PlanetSurfaceRecipe.of(
            appearance = appearance,
            body = body,
            centerDirectionUnit = centerDirectionUnit,
            eyeDistanceM = eyeDistanceM,
            toBodyX = toBodyX,
            toBodyY = toBodyY,
            toBodyZ = toBodyZ,
            sunDirectionBody = sunDirectionBody,
            texelGroundM = texelGroundM,
            amplitudeM = amplitudeM,
            usesRealElevation = usesRealElevation,
            seaLevel01Override = seaLevel01Override,
            landformRecipes = landformRecipes,
            sunHalfAngleDeg = sunHalfAngleDeg,
        )

    /** 这个天体的表面类型（日志用；与 CPU 版 `PlanetSurfaceKind` 由同一份外观决定）。 */
    val kind: SurfaceKind get() = appearance.kind
}
