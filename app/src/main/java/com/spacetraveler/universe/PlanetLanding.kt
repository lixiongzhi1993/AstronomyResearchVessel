package com.spacetraveler.universe

import com.spacetraveler.surface.BodyScale
import com.spacetraveler.surface.LandingVisualProfile
import com.spacetraveler.surface.LandingVisualProfiles
import com.spacetraveler.surface.PlanetSurfaceKind
import com.spacetraveler.surface.SurfaceProximity

/**
 * 生成侧的行星（[Planet]）→ **本项目的天体尺度与降落视觉档**（唯一定义处）。
 *
 * ## 为什么必须集中在一处
 *
 * 同一个行星半径会被四条链路用到，它们必须**逐位相同**：
 *
 * | 链路 | 用哪个半径 | 不一致的后果 |
 * | --- | --- | --- |
 * | T1 球面代理（网格半径 / 张角） | 最低带 | 球比地表小一圈，看着"没贴上去" |
 * | 近域逼停 / 刷回（`SurfaceProximity`） | 最低带 | 停在云层里或穿过云顶 |
 * | 升档锁（最近天体高度） | 最低带 | 锁与退档的阈值差一层，能"贴脸升档" |
 * | T2 窗面着色器（地平线） | 最低带 | 地平线与停止位置错开，贴地时穿模/悬空 |
 *
 * 2026-11-03 之前这几处各写一份 `planet.radiusEarth / EARTH_RADII_PER_AU`，
 * 气巨一旦改成"云顶当表面"就会埋下三处不一致 —— 所以统一收进本对象。
 *
 * ## 依赖方向
 *
 * `universe` → `surface`（与 `PortholeSpace` 早已存在的依赖同向）。
 * 反向（`surface` 依赖 `universe` 的 `PlanetKind`）不允许：那会让 `surface` 的单测
 * 必须构造生成侧对象，`LandingVisualProfileTest` 就再也测不了纯规则。
 */
object PlanetLanding {

    /**
     * 生成侧行星类型 → `surface` 包的表面类别。
     *
     * 冰巨星（2.5–6 R⊕）与气巨一样**没有固体地表**：最低一层是云顶。
     * 早先只判 `GAS_GIANT` 会让冰巨星落到 `TerrainHeightField`（山脉 / 大陆 / 海岸线）。
     */
    fun surfaceKindOf(planet: Planet): PlanetSurfaceKind =
        when (planet.kind) {
            PlanetKind.GAS_GIANT, PlanetKind.ICE_GIANT -> PlanetSurfaceKind.GAS_GIANT
            PlanetKind.TERRESTRIAL, PlanetKind.SUPER_EARTH -> PlanetSurfaceKind.ROCKY
        }

    /**
     * 生成侧行星 → 天体尺度（`landing-and-terrain.md` §3 的唯一真值）。
     *
     * 大气判定：气巨只有在反照率很低（厚云顶）时才算"无大气外壳"，其余都按有大气上色。
     * 种子取行星名的哈希：跨会话不变（同一条记录永远是同一颗行星）。
     */
    fun bodyScaleOf(planet: Planet): BodyScale =
        BodyScale.fromRadiusEarth(
            radiusEarth = planet.radiusEarth,
            gravityG = planet.surfaceGravityG,
            hasAtmosphere = planet.kind != PlanetKind.GAS_GIANT || planet.albedo > 0.2,
            seed = planet.name.hashCode().toLong(),
        )

    /**
     * 行星的降落视觉档：决定"最低带半径 / 有没有位移 / 用哪套着色器"。
     *
     * @return 岩质行星的最低带 = 固体半径；气巨 / 冰巨的最低带 = 云顶半径（参考壳 × 1.02）
     */
    fun profileOf(planet: Planet): LandingVisualProfile =
        LandingVisualProfiles.forPlanet(
            surfaceKind = surfaceKindOf(planet),
            radiusM = bodyScaleOf(planet).radiusM,
        )

    /**
     * 行星**最低带半径（AU）**：逼停 / 刷回 / 升档锁 / T1 代理 / T2 地平线共用的那一个数。
     *
     * 单独给出 AU 版本，是因为近域那几条链路全在 AU 里算船位（`SystemCruiseState`），
     * 而 `surface` 侧一律用米。两处各写一次除法就会出现"差 0.2%"这种查不出来的偏差。
     */
    fun surfaceRadiusAuOf(planet: Planet): Double =
        profileOf(planet).surfaceRadiusM / METERS_PER_AU

    /**
     * 1 AU 的米数，由 [SurfaceProximity.METERS_PER_AU]（IAU 2012 定义值）派生。
     *
     * **不要**再写一个 `1.495978707e11`：两处常量四舍五入不同就会让近域半径偏移几公里。
     */
    private val METERS_PER_AU = SurfaceProximity.METERS_PER_AU
}
