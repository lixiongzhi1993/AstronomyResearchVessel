package com.spacetraveler.universe

import com.spacetraveler.horizon.WorldHorizon
import com.spacetraveler.math.AstronomicalUnit
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.planet.LimbScattering
import com.spacetraveler.planet.LandingBodyClass
import com.spacetraveler.planet.LandingPermission
import com.spacetraveler.planet.LandingVisualProfile
import com.spacetraveler.planet.LandingVisualProfiles
import com.spacetraveler.planet.PlanetSurfaceKind
import com.spacetraveler.planet.SurfaceClimate
import com.spacetraveler.planet.SurfaceClimateRules
import com.spacetraveler.planet.SurfaceStyle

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
     * 早先只判 `GAS_GIANT` 会让冰巨星落到 `TerrainHeightField`（山脉 / 大陆 / 海岸线）；
     * 2026-11-18 起冰巨单独映射到 [PlanetSurfaceKind.ICE_GIANT]，配色走青蓝冰巨色板
     * （几何仍是云顶 + 条带，与气巨同一条渲染链）。
     */
    fun surfaceKindOf(planet: Planet): PlanetSurfaceKind =
        when (planet.kind) {
            PlanetKind.GAS_GIANT -> PlanetSurfaceKind.GAS_GIANT
            PlanetKind.ICE_GIANT -> PlanetSurfaceKind.ICE_GIANT
            // 矮行星（谷神星 / 冥王星 …）是固体，与岩石行星走同一条地表链 ⇒ 可着陆
            PlanetKind.TERRESTRIAL, PlanetKind.SUPER_EARTH, PlanetKind.DWARF_PLANET -> PlanetSurfaceKind.ROCKY
        }

    /**
     * 生成侧行星 → 天体尺度（`landing-and-terrain.md` §3 的唯一真值）。
     *
     * 可见大气按 [PlanetSurfaceRules.scatteringOf] 分配，旧气候只保留给既有着陆地貌。
     *
     * **矮行星一律无大气外壳**：谷神星基本没有大气，冥王星的氮大气压约 1 Pa（地球的 10⁻⁵），
     * 在当前角径下（最外侧的阋神星也只有 0.35° 的下限角径）画一层壳只会让球发毛。
     * 这是显示取舍，不是物理断言 —— 将来要做冥王星薄雾时改这一行。
     *
     * 地形沿用首次生成时的旧键。外观用独立的固定目录路径或系统与轨道槽位。
     * 新增天体（卫星 / 更多矮行星）请改用 `celestialBodySeedOf("<系统>/<类别>/<序号>")`，
     * 见 ADR-0018 §2.1；既有天体的种子**不要动**（改了地形全变）。
     */
    fun bodyScaleOf(planet: Planet): BodyScale {
        val legacyAir =
            planet.kind != PlanetKind.DWARF_PLANET &&
                (planet.kind != PlanetKind.GAS_GIANT || planet.albedo > 0.2)
        val reliefClimate = if (planet.surface?.style == SurfaceStyle.C1 && legacyAir) {
            SurfaceClimate.CLOUDED
        } else {
            SurfaceClimateRules.of(legacyAir, planet.albedo, planet.equilibriumTemperatureK)
        }
        val scattering = PlanetSurfaceRules.scatteringOf(planet)
        val hasAtmosphere = scattering != LimbScattering.NONE
        return BodyScale.fromRadiusEarth(
            radiusEarth = planet.radiusEarth,
            gravityG = planet.surfaceGravityG,
            hasAtmosphere = hasAtmosphere,
            seed = planet.surface?.legacySeed ?: planet.name.hashCode().toLong(),
            surface = planet.surface,
            climate = if (hasAtmosphere) reliefClimate else SurfaceClimate.AIRLESS,
            reliefClimate = reliefClimate,
            scattering = scattering,
        )
    }

    /**
     * 卫星 → 天体尺度。
     *
     * ## 与行星共用同一条链，只有两处不同
     *
     * | 量 | 行星 | 卫星 |
     * | --- | --- | --- |
     * | 种子 | `planet.name.hashCode()`（历史遗留，不要动） | `celestialBodySeedOf("<系统>/moon/<名>")`（ADR-0018 §2.1） |
     * | 大气 | 气巨看反照率、矮行星恒无 | **一律无**（月球实际没有可画的大气壳） |
     *
     * 种子走路径哈希而不是 `hashCode`：`String.hashCode` 是 32 位、且与平台/版本无关但**不跨语言**，
     * 预研工程（Python）无法复算同一颗月亮的地形。ADR-0018 定的规则是"种子 = 路径的 FNV-1a 64"，
     * 新天体一律按这条走；既有行星的种子保持原样（改了会把地球地形整体换掉）。
     *
     * @param systemId 所属行星系 id（种子路径的第一段）
     * @param moon 卫星
     * @return 天体尺度（`hasAtmosphere = false`）
     */
    fun bodyScaleOf(systemId: String, moon: Moon): BodyScale =
        BodyScale.fromRadiusEarth(
            radiusEarth = moon.radiusEarth,
            gravityG = moon.surfaceGravityG,
            hasAtmosphere = false,
            seed = moon.surface?.legacySeed ?: celestialBodySeedOf("$systemId/moon/${moon.name}"),
            surface = moon.surface,
            climate = SurfaceClimate.AIRLESS,
        )

    /**
     * 卫星的降落视觉档。
     *
     * 卫星一律是**固体**（太阳系里没有气态卫星），所以固定走 `ROCKY`：
     * 有地形高度场、可以贴地悬停。将来要画土卫六那类厚雾大气时，
     * 在这一行按反照率 / 气压分支，而不是在调用点判断。
     *
     * @param systemId 所属行星系 id（种子路径的第一段）
     * @param moon 卫星
     */
    fun profileOf(systemId: String, moon: Moon): LandingVisualProfile =
        LandingVisualProfiles.forPlanet(
            surfaceKind = PlanetSurfaceKind.ROCKY,
            radiusM = bodyScaleOf(systemId, moon).radiusM,
        )

    /**
     * 卫星的**登陆类别**：一律岩质（太阳系没有气态卫星），见 [profileOf]。
     *
     * 单独给一行而不是让调用方写 `LandingBodyClass.TERRESTRIAL`：将来土卫六那类厚雾卫星
     * 如果要换类别，只改这里，不必到处搜。
     */
    fun landingClassOf(systemId: String, moon: Moon): LandingBodyClass =
        LandingBodyClass.TERRESTRIAL

    /**
     * 卫星**最低带半径（AU）**：与 [surfaceRadiusAuOf] 同一语义（见其注释）。
     *
     * @param systemId 所属行星系 id
     * @param moon 卫星
     */
    fun surfaceRadiusAuOf(systemId: String, moon: Moon): Double =
        profileOf(systemId, moon).surfaceRadiusM / METERS_PER_AU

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
     * 行星的**登陆类别**（`LandingPermission` 的输入）：由表面类别一次性映射。
     *
     * 岩质 / 超级地球 / 矮行星都走 [PlanetSurfaceKind.ROCKY] ⇒ 同为类地行星；
     * 气巨与冰巨分开，因为它们的下降剖面（1 bar 高程 / 标高）不同。
     *
     * @param planet 生成侧行星
     */
    fun landingClassOf(planet: Planet): LandingBodyClass =
        LandingPermission.classOf(surfaceKindOf(planet))

    /**
     * **中心天体**的登陆类别：黑洞单独一类，恒星 / 中子星 / 白矮星同属恒星体（都画光球）。
     *
     * 星系 / 星云这类装饰光点不会被近域几何认领（`SurfaceBandGeometry.geometryOf` 对
     * 非系中心返回 `null`），所以 `PLANET` / `GALAXY` 走 `else` 只是防御式兜底。
     *
     * @param kind 窗外天体类型（`SkyBody.kind`）
     */
    fun landingClassOfCenter(kind: SkyBodyKind): LandingBodyClass =
        if (kind == SkyBodyKind.BLACK_HOLE) LandingBodyClass.BLACK_HOLE else LandingBodyClass.STAR

    /**
     * 中心天体的登陆类别（生成侧类型版）：黑洞单独一类，恒星 / 中子星 / 白矮星同为恒星体。
     *
     * 与上面 `SkyBodyKind` 版并存：组合根在**远场聚合**里只拿得到 `SystemCenterKind`
     * （还没有 `SkyBody`），在**近域几何**里拿得到 `SkyBody.kind` —— 两处都必须走这一份映射，
     * 各写一次 `if (== BLACK_HOLE)` 迟早会漏掉新加的第四种中心天体。
     *
     * @param kind 行星系中心天体类型
     */
    fun landingClassOfCenter(kind: SystemCenterKind): LandingBodyClass =
        if (kind == SystemCenterKind.BLACK_HOLE) LandingBodyClass.BLACK_HOLE else LandingBodyClass.STAR

    /**
     * 行星的**天体世界视界包络**（`WorldHorizon` 的输入）。
     *
     * 只取两个几何量：半径与重力。**不看 `hasAtmosphere`** —— 需求明确规定
     * "所有天体从设计上都有大气层，无大气天体只是全透明、无体积云"，
     * 所以无大气的月球与有大气的地球走同一条视界规则。
     *
     * @param planet 生成侧行星
     */
    fun horizonEnvelopeOf(planet: Planet): WorldHorizon.Envelope {
        val scale = bodyScaleOf(planet)
        return WorldHorizon.envelopeOf(scale.radiusM, scale.gravityG)
    }

    /**
     * 卫星的**天体世界视界包络**；与 [horizonEnvelopeOf] 同一条规则（不论有无大气）。
     *
     * @param systemId 所属行星系 id
     * @param moon 卫星
     */
    fun horizonEnvelopeOf(systemId: String, moon: Moon): WorldHorizon.Envelope {
        val scale = bodyScaleOf(systemId, moon)
        return WorldHorizon.envelopeOf(scale.radiusM, scale.gravityG)
    }

    /**
     * 行星**最低带半径（AU）**：逼停 / 刷回 / 升档锁 / T1 代理 / T2 地平线共用的那一个数。
     *
     * 单独给出 AU 版本，是因为近域那几条链路全在 AU 里算船位（`SystemCruiseState`），
     * 而 `surface` 侧一律用米。两处各写一次除法就会出现"差 0.2%"这种查不出来的偏差。
     */
    fun surfaceRadiusAuOf(planet: Planet): Double =
        profileOf(planet).surfaceRadiusM / METERS_PER_AU

    /**
     * 行星系**中心天体**的降落视觉档（`P2-B7` 收尾，`landing-and-terrain.md` §11 #10 / #22）。
     *
     * ## 覆盖范围（2026-11-30）
     *
     * | 中心天体 | 接触面 | 视觉档 | 近域画面 |
     * | --- | --- | --- | --- |
     * | 恒星 / 中子星 / 白矮星 | 光球 / 星体半径 | [LandingSurfaceKind.PHOTOSPHERE] | `PhotosphereSurfacePainter` |
     * | 黑洞 | **事件视界 `R_s`** | [LandingSurfaceKind.HORIZON] | `blackhole/HorizonSurfacePainter`（纯黑地面 + 透镜天穹） |
     *
     * ## 黑洞为什么用视界而不是发光区
     *
     * 设计已明确「所有天体都可降落」。黑洞此前返回 `null` 是因为**画面口径未定**
     * （`ACCRETION_SHADOW` 不接管 T2 窗面，盘不是球面）。2026-11-30 负责人拍板
     * 「透镜天穹 + 纯黑地面」后，接触面按需求口径落在**事件视界**：
     * `SystemCenterKind.radiusSolar` 的 `3 R_s` 是远场画出来的发光区尺寸，不是"能站的面"。
     * 两个半径同时存在，必须各用各的（[centerRadiusMOf] = 画面，本函数 = 接触面）。
     *
     * @param kind 中心天体类型
     * @param massSolar 中心天体质量（太阳质量）
     * @return 视觉档；半径非正时返回 `null`
     */
    fun centerProfileOf(kind: SystemCenterKind, massSolar: Double): LandingVisualProfile? {
        if (kind == SystemCenterKind.BLACK_HOLE) {
            val horizonM = kind.horizonRadiusSolar(massSolar) * SUN_RADIUS_M
            if (!(horizonM > 0.0) || !horizonM.isFinite()) return null
            return LandingVisualProfiles.horizon(horizonM)
        }
        val radiusM = centerRadiusMOf(kind, massSolar)
        if (!(radiusM > 0.0) || !radiusM.isFinite()) return null
        return LandingVisualProfiles.photosphere(radiusM)
    }

    /**
     * 中心天体**接触面**半径（AU）：`centerProfileOf(...).surfaceRadiusM` 的 AU 版本。
     *
     * 近域几何（`SurfaceBandGeometry.radiusAu`）与接近走廊 / 刷回必须读同一个数，
     * 否则"停靠的球"与"画出来的球"不是同一颗（黑洞上会差 3 倍）。
     *
     * @param kind 中心天体类型
     * @param massSolar 中心天体质量（太阳质量）
     * @return 半径（AU）；非法时返回 `null`
     */
    fun centerSurfaceRadiusAuOf(kind: SystemCenterKind, massSolar: Double): Double? {
        val radiusM = centerProfileOf(kind, massSolar)?.surfaceRadiusM ?: return null
        if (!(radiusM > 0.0)) return null
        return radiusM / METERS_PER_AU
    }

    /**
     * 中心天体的**接触面半径**（米）：光球 / 中子星 / 白矮星的星体半径。
     *
     * 与渲染同源（[SystemCenterKind.radiusSolar] × 太阳半径），所以"停靠的那个面"
     * 就是画出来的那个球面。两处各算一次就会出现"停进光球里"或"浮在光球外"。
     *
     * @param kind 中心天体类型（黑洞取吸积盘内缘，见 [SystemCenterKind.radiusSolar]）
     * @param massSolar 中心天体质量（太阳质量）
     * @return 半径（米）；质量非正时 `0.0`
     */
    fun centerRadiusMOf(kind: SystemCenterKind, massSolar: Double): Double =
        kind.radiusSolar(massSolar) * PlanetModel.SUN_RADIUS_IN_AU * METERS_PER_AU

    /**
     * 1 AU 的米数，直接引用 [AstronomicalUnit.METERS_PER_AU]（IAU 2012 定义值的唯一来源）。
     *
     * **不要**再写一个 `1.495978707e11`：两处常量四舍五入不同就会让近域半径偏移几公里。
     */
    private val METERS_PER_AU = AstronomicalUnit.METERS_PER_AU

    /**
     * 太阳半径的米数（`PlanetModel.SUN_RADIUS_IN_AU × METERS_PER_AU`）。
     *
     * 只给 `*Solar → 米` 的换算用（黑洞视界半径由 `SystemCenterKind.horizonRadiusSolar`
     * 以太阳半径给出）；同样不许另抄一份数字。
     */
    private val SUN_RADIUS_M = PlanetModel.SUN_RADIUS_IN_AU * METERS_PER_AU
}
