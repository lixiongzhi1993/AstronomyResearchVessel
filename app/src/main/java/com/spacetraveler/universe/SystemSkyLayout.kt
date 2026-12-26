package com.spacetraveler.universe

import com.spacetraveler.celestial.photometry.SunAngularSize
import com.spacetraveler.compact.CompactStructure
import com.spacetraveler.math.AstronomicalUnit
import com.spacetraveler.math.Vec3
import com.spacetraveler.math.fnv1a64
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.planet.SurfaceClimate
import com.spacetraveler.planet.SurfaceClimateRules
import com.spacetraveler.planet.SurfaceOrigin
import com.spacetraveler.planet.SurfaceRegime
import kotlin.math.sin
import kotlin.math.tan

/**
 * 把一个 [PlanetarySystem] 摊成"窗外看得见的天体"：[SkyBody] 列表。
 *
 * ## 为什么不模拟真实轨道位置
 *
 * 真实的行星方位角要由**轨道相位 + 观测时刻**决定，而本项目没有时间演化
 * （行星不绕、不公转，生成时也没有"当前时刻"）。硬造一个相位等于凭空编一个
 * 每天都在变的量，既不可复算，也没有人能用它验证什么。
 *
 * 所以这里的角位置是**显示约定**，不是物理位置（与 `DeepSkyMesh` 的
 * "角尺寸下限"同一性质）：
 *
 * | 量 | 约定 | 为什么 |
 * | --- | --- | --- |
 * | 到主星的角距 | 按半长轴**排序**在 [planetInnermostOffsetDegrees]…[OUTERMOST_OFFSET_DEG] 之间等分 | 保证"近的行星靠里、远的靠外"可读，且全部落在可达视场内、不被主星光球盖住 |
 * | 方位角 | 按序号**均匀**分布，再叠一个种子抖动 | 均匀分布避免 8 颗行星挤在同一侧；抖动让相邻系统看起来不一样 |
 * | 角半径 | `max(物理张角, 显示下限)` | 物理张角在轨道距离上只有 ~0.001°，不设下限就永远看不见 |
 *
 * 主星永远在**正中心**（= 抵达时船头对准的方向），这一点很重要：
 * 玩家抵达后看到的第一眼必须是"我停在一颗恒星前面"，行星围绕它铺开。
 *
 * ## 角距范围为什么是 1.6°–44°
 *
 * 整墙舷窗的视场约 90°（`docs/design/star-dust-tuning.md` §47 的实测视场），
 * 半视场 45°。上限 44° 是为了让**最外侧的行星也留在窗内**；下限 1.6° 是为了让最内侧行星
 * **不与主星重叠** —— 主星最小按 [STAR_HALF_ANGLE_FLOOR_DEG] 画出来是 0.15° 半角，
 * 1.6° 处两者已经分开（`planetInnermostOffsetDegrees` 还会按恒星实际角径再外推）。
 *
 * ⚠️ 抵达时主星半角是 [ARRIVAL_HALF_ANGLE_DEG] = 30°，行星会被
 * [planetInnermostOffsetDegrees] 整体推到 35°–44° 的外环带（见该常量注释）。
 * 1.6° 只在"主星很小"的巡航视角下生效。
 *
 * ## 纯函数
 *
 * 不碰 SDK、不读时钟、不用 `Random`：方位角抖动来自 [fnv1a64]（与行星系生成同一套
 * 哈希与种子派生规则）。所以同一个系统每次看到的排布**完全一样**，
 * 而且**不会扰动** `PlanetarySystemGenerator` 的随机流（它只读系统对象，不抽新数）。
 */
object SystemSkyLayout {
    /**
     * 远场黑洞按 3 Rs 构图，接触面为 Rs。越过 30° 落点后连续收束到视界，
     * 保持视半角随接近单调增加，避免把飞船包进远场阴影球。
     */
    fun renderRadiusAu(system: PlanetarySystem, distanceAu: Double): Double {
        val far = system.centerRadiusSolar * PlanetModel.SUN_RADIUS_IN_AU
        if (system.centerKind != SystemCenterKind.BLACK_HOLE || distanceAu >= far * 2.0) return far
        val horizon = PlanetLanding.centerSurfaceRadiusAuOf(system.centerKind, system.centerMassSolar) ?: return far
        if (distanceAu <= horizon) return horizon
        val progress = (distanceAu - horizon) / (2.0 * far - horizon)
        return distanceAu / (1.0 + progress)
    }


    /**
     * 主星的**显示**半角下限（度）。
     *
     * ## 2026-11-28（V7）：0.6° → 0.15°，与真实角径口径对齐
     *
     * 旧值 0.6°（全角 1.2°）是"远看恒星也要是个盘"的年代留下的。它的问题不在远距，
     * 而在**近距也生效**：跃迁落点到 1 AU 时太阳物理半角 0.267° 仍小于 0.6°，
     * 于是 1 AU 的太阳被画成 1.2° 全角（物理的 2.25 倍），与 T3 地面太阳盘的 0.53°
     * 对不上 —— 换带时直径缩 2.25 倍（BUG-0168）。
     *
     * 现在这条下限的唯一职责是压住**亚像素抖动**：0.15°（全角 0.3°）对应整墙舷窗
     * 约 4.5 px，等价于"距离 ≤ 1.78 AU 一律按物理角径画"（1.78 AU 外物理角径本就不可分辨）。
     * 数值与推导见 [`SunAngularSize.DISPLAY_FLOOR_HALF_ANGLE_DEG`]。
     */
    const val STAR_HALF_ANGLE_FLOOR_DEG = SunAngularSize.DISPLAY_FLOOR_HALF_ANGLE_DEG

    /**
     * 行星的**显示**半角下限（度）。
     *
     * 0.35° 全角 0.7°，整墙舷窗上约 10 像素：够看出"是个小球"，
     * 又不会大到把相邻行星糊在一起（60° 停靠时 8 颗行星铺在 35°–44°，
     * 平均间距约 1.3°，仍是它的 1.9 倍）。
     */
    const val PLANET_HALF_ANGLE_FLOOR_DEG = 0.35f

    /**
     * 任何天体的半角上限（度）。
     *
     * ## 为什么从 12° 抬到 60°（2026-11-02）
     *
     * 12° 是**四边形 impostor 的上限**：一张朝向球心的贴片在 12° 以上时边缘永远是
     * 直的，看起来像一块纸板。但那是"用什么画"的限制，不是"天体能占多大"的限制。
     *
     * `landing-and-terrain.md` §2 的分带表把 12° 定为 T0/T1 的边界，T1（12°–60°）
     * 明确要求换**低模球**。星体层已经这么做了（`PortholeSpace.showCenterBodySphere`），
     * 所以上限跟着抬到 T1 的上界 60°。
     *
     * 注意：低角径仍然走 impostor（`SPHERE_STAR_MIN_HALF_ANGLE_DEG`），
     * 这里只放开"允许到多大"。
     */
    const val MAX_HALF_ANGLE_DEG = 60f

    /**
     * 跃迁抵达时中心天体的**目标半角**（度）：30°（**全角 60°**）—— 这是**停稳之后**的角度。
     *
     * ## 为什么是 60° 全角（负责人 2026-11-16 决定）
     *
     * 停靠到站要"贴脸"：中央天体占满视场的三分之二，玩家第一眼就知道自己停在一颗恒星前面。
     * 半角 30° 对应抵达距离 `R / sin 30° = 2.0 R`，仍在星面之外
     * （[MIN_ARRIVAL_DISTANCE_RADII] = 1.6 R 是硬底线）。
     *
     * ## 代价：行星被挤到外圈窄带
     *
     * 行星的显示角距上限是 [OUTERMOST_OFFSET_DEG] = 44°，而最内侧必须留在恒星轮廓之外
     * （[planetInnermostOffsetDegrees]：`30° × 1.15 + 0.8° = 35.3°`）。
     * 于是 60° 停靠角径下 8 颗行星只能铺在 **35°–44°** 这一条外环带上，
     * 比低角度停靠（14° 时是 17°–34°）挤得多。这是"要贴脸"的必然代价：
     * 恒星占掉 60° 全角之后，窗内剩下的角度本来就不多。
     *
     * ## 与世界角度的"刹车滑行"预算分开（2026-11-16 澄清）
     *
     * 白光之后那 4 s 表演里，恒星从 [arrivalSweepStartHalfAngleDeg] 涨到本值 ——
     * 中间这 [BRAKING_SWEEP_FULL_ANGLE_DEG] 全角是**留给"急刹仍在向前滑行"的**，
     * 不是"到站时天体只占 10°"。所以：**本值 = 停稳角度**，
     * 起始角 = 本值 − 5°（半角）。两个数不能混用。
     *
     * 当前取值：停稳 60° 全角 → 白光散去那一帧 50° 全角（25° 半角）→ 4 s 涨到 60°。
     */
    const val ARRIVAL_HALF_ANGLE_DEG = 30f

    /**
     * 抵达刹车表演预留的**全角**幅度（度）：10°。
     *
     * 负责人 2026-11-16 原话："抵达时增加的全角 10 度，是指为视场最大角度预留 10 度
     * 用于表演飞船跃迁'刹车'向前滑行靠近天体，不是最终此天体占据的视场角度。
     * 比如设计上停靠时中央天体占据全角 60°，则白光一闪后从全角 50° 开始，剩余 10° 用于表演。"
     *
     * 所以它是**相对量**：终值由 [ARRIVAL_HALF_ANGLE_DEG]（或以后的设计值）决定，
     * 起始角永远 = 终值 − 本值 / 2。改停稳角度时**不要**改这个数，
     * 否则"滑行多远"会跟着变（那是手感参数，不是构图参数）。
     */
    const val BRAKING_SWEEP_FULL_ANGLE_DEG = 10f

    /**
     * 抵达刹车表演的起始半角（度）：`ARRIVAL_HALF_ANGLE_DEG − 5°` = **25°**（全角 50°）。
     *
     * 白光散去那一帧恒星就是这个大小，之后 4 s 里涨到 30° 半角（全角 60°）：
     * 画面读作"飞船还在往天体里滑"，而不是"天体在原地放大"。
     */
    val arrivalSweepStartHalfAngleDeg: Float =
        sweepStartHalfAngleDeg(ARRIVAL_HALF_ANGLE_DEG)

    /**
     * 给定**停稳**时的半角，算出刹车表演的起始半角。
     *
     * @param finalHalfAngleDeg 停稳时中心天体的半角（度）
     * @return 起始半角（度）；下限 [MIN_SWEEP_START_HALF_ANGLE_DEG]，
     *   防止终值太小（例如 3°）时算出零或负数
     */
    fun sweepStartHalfAngleDeg(finalHalfAngleDeg: Float): Float =
        (finalHalfAngleDeg - BRAKING_SWEEP_FULL_ANGLE_DEG / 2f)
            .coerceAtLeast(MIN_SWEEP_START_HALF_ANGLE_DEG)

    /**
     * 刹车表演起始半角的下限（度）。
     *
     * 0.6°：再小恒星就退化成 impostor 上的一个亮核，
     * "从 50° 全角涨到 60°" 的滑行感也就看不出来了。只在终值被调到 6° 以下时才生效。
     *
     * ⚠️ 这个 0.6° 是**表演起始角**，与显示下限
     * [STAR_HALF_ANGLE_FLOOR_DEG]（0.15°，V7 起）不是同一个量：显示下限只压亚像素抖动，
     * 刹车表演要的是"看得出在长大"，两者数值相同纯属历史巧合。
     */
    const val MIN_SWEEP_START_HALF_ANGLE_DEG = 0.6f

    /**
     * 抵达距离相对恒星半径的**下限倍数**。
     *
     * 1.6 R 是"停在星面之外"的安全边界（星体层按 `R / sin(θ)` 反算距离，
     * θ = 38.7° 时就等于 1.6 R）。抵达角度 [ARRIVAL_HALF_ANGLE_DEG] = 30° 对应
     * 2.0 R，所以这条只在有人把目标角调到 38.7° 以上时才起作用。
     */
    const val MIN_ARRIVAL_DISTANCE_RADII = 1.6

    /**
     * 行星显示角距里留给恒星轮廓的余量倍数（相对中心天体半角）。
     *
     * 1.15 + 0.8°：恒星边缘与最内侧行星之间留出约 15% 半径 + 0.8° 的缝，
     * 行星不会被日冕糊住（日冕板是光球的 2.2 倍，但那层是加色、不挡行星）。
     */
    private const val PLANET_CLEARANCE_FACTOR = 1.15f

    /** 见 [PLANET_CLEARANCE_FACTOR]。 */
    private const val PLANET_CLEARANCE_MARGIN_DEG = 0.8f

    /**
     * 行星角距至少要铺开的跨度（度）：太挤时宁可让内侧行星贴近日冕，也不再外推。
     *
     * 9° 是 60° 停靠角径下的产物：最内侧被恒星轮廓推到 35.3°，
     * 最外侧 44°，可用跨度只有 8.7°，取 9° 保证 `innermost ≤ 35°` 仍不与光球重叠。
     */
    private const val MIN_PLANET_SPREAD_DEG = 9f


    /** 最内侧行星到主星的角距（度）。见类注释"角距范围"。 */
    const val INNERMOST_OFFSET_DEG = 1.6f

    /**
     * 最外侧行星到主星的角距（度）：44°。
     *
     * 从 34° 抬到 44° 是 2026-11-16 停靠全角改成 60° 的直接后果：恒星半角 30°，
     * 行星必须整体外移才不被光球挡住。44° 距半视场（45°）还剩 1°，
     * 是"还能看见最外侧那颗"的上限；再大就会在窗边被裁掉一半。
     */
    const val OUTERMOST_OFFSET_DEG = 44f

    /**
     * 观测距离相对**最外侧半长轴**的倍数（**兜底**显示约定）。
     *
     * 只用来算**物理**角半径（`θ = asin(R/d)`），并作为"没有真实落点距离"时的默认值。
     * 1.4 的含义是"飞船停在系统外缘稍外处"。
     *
     * 注意：真实跃迁落点距中心天体只有 0.05–0.3 AU（`WarpLanding.MIN/MAX_DISTANCE_AU`），
     * 比这个约定近得多；组合根在抵达后会把这个真实距离传进 [bodiesOf]，
     * 所以**不要**把这个常量当成"飞船到恒星的距离"。
     */
    const val OBSERVER_DISTANCE_OVER_OUTERMOST_AU = 1.4

    /** 观测距离下限（AU）：全部行星都贴着恒星时也要有个正的距离，避免除零。 */
    const val MIN_OBSERVER_DISTANCE_AU = 0.02

    /**
     * 一个天文单位折合多少地球半径（用于把行星半径换成 AU）。
     *
     * 从 `AstronomicalUnit.METERS_PER_AU` 与 `BodyScale.EARTH_RADIUS_M`（平均半径 6 371 km）
     * 派生，而不是写死 23 455（那是赤道半径的口径，与 `surface` 包差 0.11%）。
     * `SystemSkyFromCruise` 用的是同一个表达式，两处不再可能漂移。
     */
    private val EARTH_RADII_PER_AU: Double =
        AstronomicalUnit.METERS_PER_AU / BodyScale.EARTH_RADIUS_M

    /**
     * 行星顶点色的基础亮度：`0.30 + 0.55 × 反照率`。
     *
     * 反照率高的行星**应该更亮** —— 这是唯一一条让"亮度"与物理量挂钩、
     * 又不需要光照模型的关系。岩质 0.30 反照率 → 0.465，气巨 0.50 → 0.575。
     */
    private const val PLANET_BRIGHTNESS_BASE = 0.30f

    /** 反照率对亮度的影响幅度。 */
    private const val PLANET_BRIGHTNESS_PER_ALBEDO = 0.55f

    /** 主星亮度：它自己是光源，取满值。 */
    private const val STAR_BRIGHTNESS = 1.0f

    /** 高温岩石行星（熔岩）的顶点色：橙红。 */
    private const val LAVA_RED = 0.85f
    private const val LAVA_GREEN = 0.48f
    private const val LAVA_BLUE = 0.32f

    /**
     * 平衡温度高于这个值就把岩石行星画成熔岩色（K）。
     *
     * 500 K 与 `universe-generation.md` §3.3 的"熔岩行星"判据同源：
     * 那是**表面状态**而不是新类型，所以这里只改颜色，不加枚举。
     */
    const val LAVA_TEMPERATURE_K = 500.0

    /**
     * 摊开一个行星系的天体。
     *
     * @param system 行星系（中心天体 + 行星，行星按半长轴升序）
     * @param starDirection 中心天体的天球方向（= 抵达时的船头方向）
     * @param observerDistanceAu 飞船到中心天体的距离（AU）。默认取显示约定
     *   （[observerDistanceAu]，`1.4 × 最外侧半长轴`）；跃迁落点有真实距离
     *   （0.05–0.3 AU，见 `WarpLanding`）时由组合根传进来 —— 那时中心天体的**物理**张角
     *   会明显变大几度，"贴在恒星旁"才看得出来。行星的角位置仍是显示约定，不受它影响。
     * @return 中心天体在前、行星按半长轴升序在后；**至少 1 项**
     */
    fun bodiesOf(
        system: PlanetarySystem,
        starDirection: Vec3,
        observerDistanceAu: Double = SystemSkyLayout.observerDistanceAu(system),
    ): List<SkyBody> {
        val forward = starDirection.normalized().let { if (it.lengthSquared() < 0.5f) Vec3.FORWARD else it }
        val basis = tangentBasisOf(forward)

        val starPhysicalHalfAngleDegrees =
            physicalHalfAngleDegrees(
                system.centerRadiusSolar * PlanetModel.SUN_RADIUS_IN_AU,
                observerDistanceAu,
            )
        val star =
            SkyBody(
                direction = forward,
                halfAngleDegrees =
                    displayHalfAngleDegrees(
                        physicalDegrees = starPhysicalHalfAngleDegrees,
                        floorDegrees = STAR_HALF_ANGLE_FLOOR_DEG,
                    ),
                physicalHalfAngleDegrees = starPhysicalHalfAngleDegrees,
                red = 0f,
                green = 0f,
                blue = 0f,
                // 黑洞 / 中子星**不是**恒星：它们没有光球（不画米粒 / 黑子 / 日珥），
                // 但同样是行星系中心天体，抵达时照样要真球 + 逼近（见 SkyBodyKind.isSystemCenter）。
                // 表面长什么样由 `CenterBodySurface` 按类型决定，不在这里分叉。
                kind = centerKindToSkyBodyKind(system.centerKind),
                label = VirtualDesignation.centerNameOf(system, forward),
                bodyId = centerDesignationOf(system.id),
            ).let { body ->
                // 颜色由**中心天体**的有效温度决定（复用星图的黑体拟合，不再写一套）。
                // 中子星 / 黑洞的温度取自 `SystemCenterKind`（吸积盘亮温），
                // 所以它们画出来是蓝白的高温色，而不是"黑色圆点"。
                val (red, green, blue) = kelvinToRgb(system.centerTemperatureK.toFloat())
                body.copy(
                    red = red * STAR_BRIGHTNESS,
                    green = green * STAR_BRIGHTNESS,
                    blue = blue * STAR_BRIGHTNESS,
                )
            }

        val count = system.planets.size
        // 最内侧角距必须避开中心天体的**轮廓**（大太阳下固定 1.6° 会把前几颗行星藏进圆面）。
        // 中子星用射流占的 30°（`layoutHalfAngleDegrees`），否则行星会落进射流锥里。
        val innermostOffsetDegrees =
            planetInnermostOffsetDegrees(
                layoutHalfAngleDegrees(system, star.halfAngleDegrees),
            )
        val planets =
            system.planets.mapIndexed { index, planet ->
                val offsetDegrees = offsetDegreesOf(index, count, innermostOffsetDegrees)
                val azimuthDegrees = azimuthDegreesOf(system.id, index, count)
                val direction = offsetDirectionOf(forward, basis, offsetDegrees, azimuthDegrees)
                val brightness =
                    (PLANET_BRIGHTNESS_BASE + PLANET_BRIGHTNESS_PER_ALBEDO * planet.albedo.toFloat())
                        .coerceIn(0f, 1f)
                val tint = tintOf(planet)
                val planetPhysicalHalfAngleDegrees =
                    physicalHalfAngleDegrees(
                        planet.radiusEarth / EARTH_RADII_PER_AU,
                        observerDistanceAu,
                    )
                SkyBody(
                    direction = direction,
                    halfAngleDegrees =
                        displayHalfAngleDegrees(
                            physicalDegrees = planetPhysicalHalfAngleDegrees,
                            floorDegrees = PLANET_HALF_ANGLE_FLOOR_DEG,
                        ),
                    physicalHalfAngleDegrees = planetPhysicalHalfAngleDegrees,
                    red = tint.red * brightness,
                    green = tint.green * brightness,
                    blue = tint.blue * brightness,
                    kind = SkyBodyKind.PLANET,
                    label = VirtualDesignation.planetNameOf(system, planet, index, direction),
                    bodyId = planet.name,
                    // 圆面槽位与巡航快照同源（`BodyDiscSkinRules`）：真实地球 → EARTH，
                    // 气巨 / 冰巨 → 条带槽，干旱岩质 → 荒漠槽，温带 → 通用槽
                    discSkin = BodyDiscSkinRules.of(planet),
                )
            }
        // 伴生致密天体（中子星 / 白矮星）：与行星同一套"排序等分 + 种子抖动"的显示约定，
        // 但它们是**自身发光**的星（`sunDirectionStage = null`、颜色走温度拟合、下限用恒星档），
        // 不是被照亮的行星。角半径同样用物理半径 + 恒星显示下限兜底。
        val companions =
            system.companions.mapIndexed { index, companion ->
                val offsetDegrees = offsetDegreesOf(index, system.companions.size, innermostOffsetDegrees)
                val azimuthDegrees = azimuthDegreesOf(system.id, index, system.companions.size)
                val direction = offsetDirectionOf(forward, basis, offsetDegrees, azimuthDegrees)
                val (red, green, blue) = kelvinToRgb(companion.temperatureK.toFloat())
                val companionPhysicalHalfAngleDegrees =
                    physicalHalfAngleDegrees(
                        companion.radiusSolar * PlanetModel.SUN_RADIUS_IN_AU,
                        observerDistanceAu,
                    )
                SkyBody(
                    direction = direction,
                    halfAngleDegrees =
                        displayHalfAngleDegrees(
                            physicalDegrees = companionPhysicalHalfAngleDegrees,
                            floorDegrees = STAR_HALF_ANGLE_FLOOR_DEG,
                        ),
                    physicalHalfAngleDegrees = companionPhysicalHalfAngleDegrees,
                    red = red * STAR_BRIGHTNESS,
                    green = green * STAR_BRIGHTNESS,
                    blue = blue * STAR_BRIGHTNESS,
                    kind = centerKindToSkyBodyKind(companion.kind),
                    label = VirtualDesignation.companionNameOf(system, companion, index, direction),
                    bodyId = companion.name,
                )
            }
        // 抵达缩略图与实际巡航分开。只压缩局部排布，保留物理角径和生产 id。
        val moons = system.moons.mapNotNull { moon ->
            val slot = system.moonDiagrams[moon.name] ?: return@mapNotNull null
            val parent = planets.firstOrNull { it.bodyId == moon.parentName } ?: return@mapNotNull null
            val tint = tintOf(moon)
            val brightness = (PLANET_BRIGHTNESS_BASE + PLANET_BRIGHTNESS_PER_ALBEDO * moon.albedo.toFloat())
                .coerceIn(0f, 1f)
            SkyBody(
                direction = offsetDirectionOf(
                    parent.direction, tangentBasisOf(parent.direction),
                    slot.distance(parent.halfAngleDegrees), Math.toDegrees(slot.phase).toFloat(),
                ),
                halfAngleDegrees = parent.halfAngleDegrees * MoonDiagram.RADIUS_RATIO,
                physicalHalfAngleDegrees = physicalHalfAngleDegrees(moon.radiusEarth / EARTH_RADII_PER_AU, observerDistanceAu),
                red = tint.red * brightness, green = tint.green * brightness, blue = tint.blue * brightness,
                kind = SkyBodyKind.PLANET,
                label = VirtualDesignation.moonNameOf(system, moon, forward),
                bodyId = moon.name, discSkin = BodyDiscSkinRules.ofMoon(moon),
            )
        }
        return listOf(star) + planets + moons + companions
    }

    /**
     * 抵达距离（AU）：按"想要的角径"从**结构半径**反算，`d = R_结构 / tan(θ)`。
     *
     * ## 为什么用半径反算，而不是固定 AU 区间
     *
     * 恒星半径跨三个数量级（红矮星 0.1 R☉、红超巨星 20+ R☉）。固定 0.05–0.3 AU
     * 会让红矮星只有 0.9°、红超巨星直接掉进星体内部。按"目标角径"反算则
     * **每颗星抵达时看起来是同一个大小**，而且距离永远是物理上自洽的
     * （HUD 上的距离与窗外角径一致）。
     *
     * ## 2026-11-26：致密天体按"看得见的结构"反算，不按光球
     *
     * 中子星的可辨识结构是**沿磁轴伸出 48 倍半径的两极射流**（`CompactStructure`），
     * 光球只占中间一小块。若仍按光球半径反算（`d = R/sin30°` = 2 R），
     * 射流会被放大到窗外、本体糊满视野 —— 用户 2026-11-26 报的就是这个现象。
     *
     * 所以这里改成 `d = R_横向 / tan(θ)`：`R_横向 = framingRadii × R_本体`，
     * 让**射流两端**恰好落在目标半角上（30° 时射流占满 60° 全角），
     * 本体角径只剩约 0.7°。用 `tan` 而不是 `asin` 是因为这里量的是
     * "横向偏移 / 距离"，不是"球体相切角"。
     *
     * 无射流的天体 `framingRadii = 1`，仍走原来的 `d = R / sin(θ)`
     * （球体相切角的定义式），**行为与 2026-11-26 之前逐位相同**。
     *
     * 下限由 [MIN_ARRIVAL_DISTANCE_RADII] 兜底，保证不会停进星体内部。
     *
     * @param system 行星系（取中心天体半径与类型）
     * @param halfAngleDegrees 目标半角（度），默认 [ARRIVAL_HALF_ANGLE_DEG]
     * @return 距离（AU）；半径非法时退回 [observerDistanceAu]
     */
    fun arrivalDistanceAu(
        system: PlanetarySystem,
        halfAngleDegrees: Float = ARRIVAL_HALF_ANGLE_DEG,
    ): Double {
        val structureKind = compactStructureKindOf(system.centerKind)
        val framingRadii = CompactStructure.framingRadii(structureKind)
        val radiusAu = system.centerRadiusSolar * PlanetModel.SUN_RADIUS_IN_AU * framingRadii
        val radians = Math.toRadians(halfAngleDegrees.toDouble())
        // 有射流：横向尖端落在目标半角（tan）；无射流：球体相切角（sin，旧口径）
        val denominator =
            if (CompactStructure.hasJets(structureKind)) tan(radians) else sin(radians)
        if (radiusAu <= 0.0 || denominator <= 0.0) return observerDistanceAu(system)
        return (radiusAu / denominator)
            .coerceAtLeast(MIN_ARRIVAL_DISTANCE_RADII * radiusAu)
    }

    /**
     * 行星排布该避开的**半角**（度）。
     *
     * 有射流的中子星：射流本身就是占满 60° 的那层结构，行星必须排在它外面，
     * 所以用 [ARRIVAL_HALF_ANGLE_DEG] 当"主星轮廓"；否则用本体半角（旧行为）。
     *
     * @param system 行星系
     * @param bodyHalfAngleDegrees 本体（光球）半角（度）
     */
    fun layoutHalfAngleDegrees(system: PlanetarySystem, bodyHalfAngleDegrees: Float): Float =
        if (CompactStructure.hasJets(compactStructureKindOf(system.centerKind))) {
            maxOf(bodyHalfAngleDegrees, ARRIVAL_HALF_ANGLE_DEG)
        } else {
            bodyHalfAngleDegrees
        }

    /**
     * 最内侧行星的显示角距（度）：至少 [INNERMOST_OFFSET_DEG]，且必须留在恒星轮廓之外。
     *
     * 恒星角径随抵达距离变化（[STAR_HALF_ANGLE_FLOOR_DEG]…[MAX_HALF_ANGLE_DEG]），
     * 固定 1.6° 在大太阳下会把前几颗行星**藏进圆面里**（光球写深度，会真的挡住它们）。
     *
     * @param starHalfAngleDegrees 中心天体的显示半角（度）
     */
    fun planetInnermostOffsetDegrees(starHalfAngleDegrees: Float): Float =
        maxOf(
            INNERMOST_OFFSET_DEG,
            starHalfAngleDegrees * PLANET_CLEARANCE_FACTOR + PLANET_CLEARANCE_MARGIN_DEG,
        ).coerceAtMost(OUTERMOST_OFFSET_DEG - MIN_PLANET_SPREAD_DEG)

    /**
     * 抵达时观测距离的**默认值**：`1.4 × 最外侧半长轴`，并按 [MIN_OBSERVER_DISTANCE_AU] 兜底。
     *
     * 只用于"没有真实距离"的场合（预览 / 星系成员）；抵达一律走 [arrivalDistanceAu]。
     *
     * @param system 行星系；没有行星时返回兜底值
     */
    fun observerDistanceAu(system: PlanetarySystem): Double {
        val outermost = system.planets.maxOfOrNull { it.semiMajorAxisAu } ?: return MIN_OBSERVER_DISTANCE_AU
        return (outermost * OBSERVER_DISTANCE_OVER_OUTERMOST_AU).coerceAtLeast(MIN_OBSERVER_DISTANCE_AU)
    }

    /**
     * 第 [index] 颗行星（按半长轴升序）到主星的角距（度）。
     *
     * 排序等分，不是按 `a` 比例：真实比例下最内侧行星会贴到主星上（角距 < 0.5°），
     * 被主星的光晕吃掉。等分让"8 颗行星"这种情况也能一颗一颗数得清。
     *
     * @param index 序号（0 = 最内侧）
     * @param count 行星总数；`0` 或 `1` 时返回中间值
     */
    fun offsetDegreesOf(index: Int, count: Int): Float =
        evenlySpacedOffsetDegrees(
            index = index,
            count = count,
            innermostDegrees = INNERMOST_OFFSET_DEG,
            outermostDegrees = OUTERMOST_OFFSET_DEG,
        )

    /**
     * 同上，但最内侧角距由调用方给（避开恒星轮廓，见 [planetInnermostOffsetDegrees]）。
     *
     * @param index 序号（0 = 最内侧）
     * @param count 行星总数；`0` 或 `1` 时返回区间中点
     * @param innermostDegrees 最内侧角距（度）；大于 [OUTERMOST_OFFSET_DEG] 时按上限处理
     */
    fun offsetDegreesOf(index: Int, count: Int, innermostDegrees: Float): Float =
        evenlySpacedOffsetDegrees(
            index = index,
            count = count,
            innermostDegrees = innermostDegrees.coerceAtMost(OUTERMOST_OFFSET_DEG),
            outermostDegrees = OUTERMOST_OFFSET_DEG,
        )

    /**
     * 第 [index] 颗行星的方位角（度，0–360）。
     *
     * 序号均匀分布 + 每颗一个固定抖动（±40% 的扇格）。抖动来自
     * `fnv1a64("<系统 id>/sky<序号>")`，所以同一个系统永远同一套排布。
     *
     * @param systemId 系统 id（种子来源）
     * @param index 序号
     * @param count 行星总数
     */
    fun azimuthDegreesOf(systemId: String, index: Int, count: Int): Float =
        evenlySpacedAzimuthDegrees(
            seedKey = "$systemId/sky",
            index = index,
            count = count,
            jitterFraction = AZIMUTH_JITTER_FRACTION,
        )

    /**
     * 物理半角（度）：`asin(R / d)`，比超过 1 时按 90° 截断。
     *
     * 实现放在 [`SunAngularSize`]（V7，2026-11-28）：三带（巡航 / 曲面 / 地面）必须读
     * 同一份角径，公式只能有一处。这里保留 AU 量纲的入口，是因为天球排布本身就是 AU 几何。
     *
     * @param radiusAu 天体半径（AU）
     * @param distanceAu 观测距离（AU），必须 > 0
     * @return 半角（度）；入参非法时返回 0
     */
    fun physicalHalfAngleDegrees(radiusAu: Double, distanceAu: Double): Float =
        SunAngularSize.halfAngleDegreesOfAu(radiusAu, distanceAu)

    /**
     * 物理张角与显示下限取大，再截到 [MAX_HALF_ANGLE_DEG]。
     *
     * @param physicalDegrees 物理半角（度）
     * @param floorDegrees 显示下限（度）
     */
    fun displayHalfAngleDegrees(physicalDegrees: Float, floorDegrees: Float): Float =
        physicalDegrees.coerceAtLeast(floorDegrees).coerceAtMost(MAX_HALF_ANGLE_DEG)
    /** 远处小圆面与星图球共用卫星表面色板，保留旧月球校色。 */
    fun tintOf(moon: Moon): SkyTint {
        val surface = moon.surface
        if (surface == null || surface.bodyId == "Sol/moon/earth/luna") {
            return tintOf(PlanetKind.TERRESTRIAL, moon.equilibriumTemperatureK)
        }
        val rgb = surface.style.srgb[2]
        return SkyTint((rgb shr 16) / 255f, (rgb shr 8 and 255) / 255f, (rgb and 255) / 255f)
    }

    /**
     * 行星的顶点色（未乘亮度）。
     *
     * 程序天体取分型中间色。太阳系和旧探针保留校准过的远景色。
     *
     * @param planet 行星
     */
    fun tintOf(planet: Planet): SkyTint =
        if (planet.surface?.origin == SurfaceOrigin.INFERRED) {
            val style = planet.surface.style
            val rgb = style.srgb[when (style.regime) {
                SurfaceRegime.OCEAN -> 1
                SurfaceRegime.MOLTEN -> 4
                else -> 2
            }]
            SkyTint((rgb shr 16) / 255f, (rgb shr 8 and 255) / 255f, (rgb and 255) / 255f)
        } else if (planet.kind == PlanetKind.TERRESTRIAL && planet.equilibriumTemperatureK > LAVA_TEMPERATURE_K) {
            SkyTint(LAVA_RED, LAVA_GREEN, LAVA_BLUE)
        } else if (planet.kind == PlanetKind.TERRESTRIAL || planet.kind == PlanetKind.SUPER_EARTH) {
            // 远景天体的颜色必须与近域色板同源：火星在 T0 上是一颗**暖灰红**的点，
            // 不是"灰蓝色的白斑"。判据复用 `SurfaceClimateRules`，与 T1/T2/T3 的色板同一套。
            val hasAtmosphere = planet.kind != PlanetKind.DWARF_PLANET
            when (SurfaceClimateRules.of(hasAtmosphere, planet.albedo, planet.equilibriumTemperatureK)) {
                // 暖灰红：线性 RGB 下红 > 绿 > 蓝，与 `MARTIAN` 色板的低地一致
                SurfaceClimate.ARID -> SkyTint(0.78f, 0.56f, 0.42f)
                // 浓云（金星）：偏黄的亮面，反照率已经让它比别的行星更亮
                SurfaceClimate.CLOUDED -> SkyTint(0.88f, 0.84f, 0.70f)
                // 温带 / 无大气仍走原来的灰蓝表（含熔岩判据）
                SurfaceClimate.TEMPERATE, SurfaceClimate.AIRLESS ->
                    tintOf(planet.kind, planet.equilibriumTemperatureK)
            }
        } else {
            tintOf(planet.kind, planet.equilibriumTemperatureK)
        }

    /**
     * 按**类型 + 平衡温度**取色（[tintOf] 的纯参数版本）。
     *
     * 单独公开是因为卫星（`Moon`）没有 [Planet] 实例，但必须用**同一张**取色表 ——
     * 月球不该因为"没有 Planet 对象"而被涂成母行星的颜色。
     *
     * @param kind 生成侧类型（卫星传 `TERRESTRIAL`）
     * @param equilibriumTemperatureK 平衡温度（K）；超过熔岩阈值走橙红
     */
    fun tintOf(kind: PlanetKind, equilibriumTemperatureK: Double): SkyTint =
        if (kind == PlanetKind.TERRESTRIAL && equilibriumTemperatureK > LAVA_TEMPERATURE_K) {
            SkyTint(LAVA_RED, LAVA_GREEN, LAVA_BLUE)
        } else {
            when (kind) {
                PlanetKind.TERRESTRIAL -> SkyTint(0.62f, 0.66f, 0.72f)
                PlanetKind.SUPER_EARTH -> SkyTint(0.45f, 0.66f, 0.66f)
                PlanetKind.ICE_GIANT -> SkyTint(0.42f, 0.66f, 0.85f)
                PlanetKind.GAS_GIANT -> SkyTint(0.80f, 0.70f, 0.52f)
                // 矮行星：偏冷的灰褐（谷神星 / 冥王星这类反照率低、色调中性）。
                // 刻意比岩石行星更暗更暖，让"这一颗不是行星"在 10 像素上也能读出来。
                PlanetKind.DWARF_PLANET -> SkyTint(0.52f, 0.48f, 0.44f)
            }
        }

    /**
     * 方位角抖动占一个扇格的比例。
     *
     * 0.4 = 最多偏出扇格的 40%，相邻两颗仍保持 20% 以上的扇格间隔 ——
     * 再大就可能与邻格成员靠到一起，看起来像"少了一颗"。
     */
    private const val AZIMUTH_JITTER_FRACTION = 0.4f
}

/** 顶点色（0–1，未乘亮度）。 */
data class SkyTint(val red: Float, val green: Float, val blue: Float)
