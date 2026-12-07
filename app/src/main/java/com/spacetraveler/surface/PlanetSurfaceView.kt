package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.planet.PlanetSurfaceKind
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.surface.gpu.PlanetSurfaceShaderRequest
import com.spacetraveler.celestial.photometry.SunAngularSize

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
 * 三轴默认取单位阵（旧行为；T1 的 `SphereProxy` 在缺 `skinFrame` 时也是单位阵）。
 * **有到站船头时必须传天体固定系三轴**（[com.spacetraveler.math.SkyToBodyFrame] 的
 * `right / up / forward`）：`sunDirectionBody` 一直是按天体固定系算的
 * （`SurfaceBandAssembly.sunDirectionOf`），两侧不一致时"天顶 · 太阳"会差 180° 偏航 ——
 * 2026-11-27 实测：太阳在天顶（`光向·视线 = 1.00`）时着色器读到 `dot = −0.885`，
 * T2 天空射线的云被昼夜因子整片判成夜面（BUG-0167 根因 D）。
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
     * @param terrainBaseAmplitudeM 地形基准振幅（米）。**必须与碰撞侧 `terrainFieldOf`
     *   传的是同一个数** —— 画的地形比撞的地形高/低，表现是"撞在画面之上"或"脚陷进山里"。
     *   行星用 [TerrainHeightField.BASE_AMPLITUDE_M]，卫星用
     *   [TerrainHeightField.MOON_BASE_AMPLITUDE_M]（设计口径见 `landing-and-terrain.md` §5.2）
     * @param relief 起伏来源（生成途径）；`null` = 程序化（旧行为）。
     *   **必须与碰撞侧传同一个实例的同一 id**，否则"画的山"与"撞的山"不是同一座
     * @param sphereRadiusM 光栅器求交的球面半径（米）：默认 = [BodyScale] 的平均球面。
     *   盆地里眼会落在平均球面以下，必须传"平均球面 + 脚下接触面高度"（见
     *   [TerrainSurfacePainter] 的同名参数）。气巨 / 恒星忽略此参数。
     * @param toBodyX/Y/Z 投影坐标 → 天体固定系的行向量（默认单位阵 = 旧行为）。
     *   **必须与 `sunDirectionBody` 同一个系**，否则昼夜相位会差 180° 偏航（见对象注释）。
     */
    fun painter(
        kind: PlanetSurfaceKind,
        body: BodyScale,
        sunDirectionBody: DoubleVec3 = DEFAULT_SUN_DIRECTION_BODY,
        centerDirectionUnit: DoubleVec3,
        eyeDistanceM: Double,
        terrainBaseAmplitudeM: Double = TerrainHeightField.BASE_AMPLITUDE_M,
        relief: TerrainRelief? = null,
        sphereRadiusM: Double = body.radiusM,
        toBodyX: DoubleVec3 = DoubleVec3.AXIS_X,
        toBodyY: DoubleVec3 = DoubleVec3(0.0, 1.0, 0.0),
        toBodyZ: DoubleVec3 = DoubleVec3(0.0, 0.0, 1.0),
    ): SurfaceViewPainter =
        when (kind) {
            PlanetSurfaceKind.ROCKY ->
                TerrainSurfacePainter(
                    body = body,
                    field =
                        if (relief == null) {
                            TerrainHeightField.forBody(body, terrainBaseAmplitudeM)
                        } else {
                            TerrainHeightField.forBody(body, terrainBaseAmplitudeM, relief)
                        },
                    toBodyX = toBodyX,
                    toBodyY = toBodyY,
                    toBodyZ = toBodyZ,
                    sunDirectionBody = sunDirectionBody,
                    centerDirectionUnit = centerDirectionUnit,
                    eyeDistanceM = eyeDistanceM,
                    sphereRadiusM = sphereRadiusM,
                )

            PlanetSurfaceKind.GAS_GIANT, PlanetSurfaceKind.ICE_GIANT ->
                GasGiantSurfacePainter(
                    kind = kind,
                    body = body,
                    toBodyX = toBodyX,
                    toBodyY = toBodyY,
                    toBodyZ = toBodyZ,
                    sunDirectionBody = sunDirectionBody,
                    centerDirectionUnit = centerDirectionUnit,
                    eyeDistanceM = eyeDistanceM,
                )
        }

    /**
     * 同一个行星的 **GPU 版参数**（`planetSurface.glsl` 用的那一半）。
     *
     * 外观必须与 [painter] **同一个来源**（`PlanetAppearanceSource.appearanceOf`）：
     * 两条路各算一次色板的话，切档时颜色会变，而"GPU 只是换个地方算同一颗星"是这条路径
     * 唯一能成立的理由。
     *
     * @param kind 表面类别
     * @param body 天体尺度（半径 / 种子 / 大气）
     * @param sunDirectionBody 指向主星的方向（天体坐标系）
     * @param terrainBaseAmplitudeM 高程振幅（米）。**与碰撞侧 `terrainFieldOf` 同一个数**
     * @param relief 起伏来源（生成途径）；`null` = 程序化。
     *   途径读真实高程时着色器**不能**接管（GLSL 里的高度是程序化公式，与 DEM 对不上），
     *   由 [PlanetSurfaceRecipe.supportsGpuPath] 自动退回 CPU 光栅；
     *   途径叠了地貌时同理，但配方会**传给着色器**（[TerrainRelief.landformRecipes]）：
     *   GLSL 的地貌块与 `TerrainLandform.kt` 逐位同源，所以足迹再小也照画
     * @param toBodyX/Y/Z 投影坐标 → 天体固定系的行向量（默认单位阵 = 旧行为）。
     *   **必须与 `sunDirectionBody` 同一个系**；`PortholeSpace.useShaderSurface` 会再乘一次
     *   天球姿态把它们转到 Stage。缺这三轴时着色器的"眼位天顶"与太阳方向差 180° 偏航，
     *   天空射线的云会被昼夜因子整片判成夜面（BUG-0167 根因 D）。
     * @return 逐窗量（中心方向 / 眼距 / 足迹）留给 `PortholeSpace` 补
     */
    fun shaderRequest(
        kind: PlanetSurfaceKind,
        body: BodyScale,
        sunDirectionBody: DoubleVec3 = DEFAULT_SUN_DIRECTION_BODY,
        terrainBaseAmplitudeM: Double = TerrainHeightField.BASE_AMPLITUDE_M,
        relief: TerrainRelief? = null,
        toBodyX: DoubleVec3 = DoubleVec3.AXIS_X,
        toBodyY: DoubleVec3 = DoubleVec3(0.0, 1.0, 0.0),
        toBodyZ: DoubleVec3 = DoubleVec3(0.0, 0.0, 1.0),
        sunHalfAngleDeg: Double = SunAngularSize.HALF_ANGLE_AT_ONE_AU_DEG.toDouble(),
    ): PlanetSurfaceShaderRequest =
        PlanetSurfaceShaderRequest(
            appearance = PlanetAppearanceSource.appearanceOf(kind, body),
            body = body,
            amplitudeM = relief?.preferredAmplitudeM ?: terrainBaseAmplitudeM,
            sunDirectionBody = sunDirectionBody,
            usesRealElevation = relief?.usesRealElevation == true,
            seaLevel01Override = relief?.seaLevel01Override,
            landformRecipes = relief?.landformRecipes ?: emptyList(),
            toBodyX = toBodyX,
            toBodyY = toBodyY,
            toBodyZ = toBodyZ,
            sunHalfAngleDeg = sunHalfAngleDeg,
        )
}
