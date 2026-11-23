package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.LinearRgb
import com.spacetraveler.skin.EarthIdentity
import com.spacetraveler.skin.EarthSkin
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.planet.PlanetSurfaceKind
import com.spacetraveler.planet.SurfaceClimate
import com.spacetraveler.skin.OceanGlint

/**
 * 用**真实地球皮肤**给球面代理逐顶点上色（T1）。
 *
 * ## 与程序化色板的关系
 *
 * 只替换"底色从哪来"这一步：底色来自真实反照率（`EarthSkin`），
 * 光照仍然走 [SurfaceColorizer.shade] —— 与 T2 / T3 是**同一个** Lambert + 环境光公式。
 * 这样从太空看地球与落地后看地面，明暗行为一致，不会出现"太空里被照亮、地面上不亮"。
 *
 * ## 额外补的两样东西
 *
 * | 项 | 为什么 |
 * | --- | --- |
 * | 海洋镜面斑（[OceanGlint]） | 从轨道上认出"这是海洋行星"的主要线索；没有它，蓝色像涂上去的 |
 * | 海岸带过渡 | 反照率本身就是真实海岸线，不需要再造；但海面略压暗可避免整片洋面过曝 |
 *
 * ## 为什么只用顶点色（而不是每像素贴图）
 *
 * 平台的 `UnlitMaterial` 能挂基色贴图（`setBaseColorTexture`），但**没有光照**：
 * 挂上去就没有晨昏线。顶点色方案保住光照，代价是大洲轮廓被量化到顶点间距
 * （细分 5 时 2.2° ≈ 250 km，仍能认出大陆）。
 * 逐像素版本要等 `ShaderGraphMaterial` 的新 bundle（ADR-0023 的 E3），届时本类保留为降级路径。
 */
object EarthSkinSurfacePainter {

    /**
     * 海面高光的色调（线性 RGB）：偏青白的日光，不用纯白 —— 纯白会在地球边缘
     * 与大气蓝边混成一块死白。
     */
    private const val GLINT_RED = 0.78f
    private const val GLINT_GREEN = 0.90f
    private const val GLINT_BLUE = 1.00f

    /**
     * 海面整体的压暗系数：真实海洋反照率（Blue Marble 的深蓝）在 Lambert 满照下
     * 已经是 0.02–0.06 的量级，再压会全黑；这里只对**浅海**（−200 m 以内）稍作压暗，
     * 让海岸线更清楚。
     */
    private const val SHALLOW_OCEAN_DARKEN = 0.88f

    /** 浅海高程上限（米）：真实数据里 0 … −200 m 是大陆架。 */
    private const val SHELF_DEPTH_M = -200.0

    /**
     * 单个顶点的颜色（含海面镜面斑）。
     *
     * @param skin 已加载的真实地球皮肤
     * @param direction 顶点的天体方向（**单位**向量）
     * @param footprintRad 顶点间距（弧度）：决定取哪一级 mip，避免采到比顶点还细的细节
     * @param sunDirection 指向主星的方向（单位，天体坐标系）
     * @param viewDirection 指向观察者的方向（单位）；[DoubleVec3.ZERO] 表示不算高光
     * @param hasAtmosphere 是否有大气（影响环境光项）
     */
    fun vertexColor(
        skin: EarthSkin,
        direction: DoubleVec3,
        footprintRad: Double,
        sunDirection: DoubleVec3,
        viewDirection: DoubleVec3,
        hasAtmosphere: Boolean,
    ): LinearRgb {
        val sample = skin.sample(direction, footprintRad)
        var red = sample.redLinear
        var green = sample.greenLinear
        var blue = sample.blueLinear
        if (sample.isOcean && sample.heightMeters > SHELF_DEPTH_M) {
            red *= SHALLOW_OCEAN_DARKEN
            green *= SHALLOW_OCEAN_DARKEN
            blue *= SHALLOW_OCEAN_DARKEN
        }
        val shaded =
            SurfaceColorizer.shade(
                biome = LinearRgb(red, green, blue),
                normal = direction,
                sunDirection = sunDirection,
                distanceM = 0.0,
                viewDistanceM = 0.0,
                hasAtmosphere = hasAtmosphere,
            )
        if (!sample.isOcean || viewDirection.lengthSquared() < 0.5) return shaded
        val glint =
            OceanGlint.intensity(
                normal = direction,
                sunDirection = sunDirection,
                viewDirection = viewDirection,
            ).toFloat()
        if (glint <= 0.0f) return shaded
        // 加法叠加：高光是**加在**被照亮的洋面上，不是替换底色（替换会让背光面也亮）
        return LinearRgb(
            shaded.red + GLINT_RED * glint,
            shaded.green + GLINT_GREEN * glint,
            shaded.blue + GLINT_BLUE * glint,
        )
    }
}

/**
 * 判断一颗天体该不该用真实地球皮肤。
 *
 * ## 为什么需要这个闸门
 *
 * 真实数据只有**一个**地球。本项目其余岩质行星是程序化生成的（`ADR-0002`），
 * 如果所有岩质行星都套上真实地球的反照率，玩家会在十颗不同的行星上看到同一片非洲 ——
 * 那是比"色板不同"更严重的一致性问题。
 *
 * 现阶段（2026-11-20）只有一条判据：**类地（有大气 + 温带 + 有海洋）**。
 * 后续天体生成侧给出"这颗就是地球"的身份后，判据应改成按 id 匹配。
 */
object EarthSkinSuitability {

    /** 类地判据的温度带：只有温带会同时具备海洋与植被。 */
    private val EARTHLIKE_CLIMATES = setOf(SurfaceClimate.TEMPERATE)

    /**
     * @param kind 表面类别（气巨 / 冰巨 / 岩质）
     * @param body 天体尺度（只读 `hasAtmosphere` / `climate`）
     * @param label 天体显示名（`proxyBodiesOf` 的 `label`）
     * @return `true` = 可以用真实地球皮肤
     *
     * ## 为什么必须同时判"名字"和"类地"
     *
     * 只判类地：生成宇宙里任何一颗温带岩质行星都会满足 `ROCKY + 有大气 + 温带`，
     * 于是十颗不同的行星上会看到**同一片非洲** —— 比"色板不同"更严重的一致性问题。
     * 只判名字：万一某天给"地球"换了非岩质配置，真实反照率会被贴到气巨条带上。
     *
     * 名字判据集中放在 [`EarthIdentity`]：T0 圆面（`BodyDiscSkin.EARTH`）读同一份，
     * 两处不会漂成两个口径。
     */
    fun appliesTo(kind: PlanetSurfaceKind, body: BodyScale, label: String): Boolean =
        EarthIdentity.isEarth(label) &&
            kind == PlanetSurfaceKind.ROCKY &&
            body.hasAtmosphere &&
            body.climate in EARTHLIKE_CLIMATES
}
