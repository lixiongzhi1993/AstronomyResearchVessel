package com.spacetraveler.universe

import com.spacetraveler.math.Vec3
import kotlin.math.asin
import kotlin.math.sin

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
 * | 到主星的角距 | 按半长轴**排序**在 [INNERMOST_OFFSET_DEG]…[OUTERMOST_OFFSET_DEG] 之间等分 | 保证"近的行星靠里、远的靠外"可读，且全部落在可达视场内 |
 * | 方位角 | 按序号**均匀**分布，再叠一个种子抖动 | 均匀分布避免 8 颗行星挤在同一侧；抖动让相邻系统看起来不一样 |
 * | 角半径 | `max(物理张角, 显示下限)` | 物理张角在轨道距离上只有 ~0.001°，不设下限就永远看不见 |
 *
 * 主星永远在**正中心**（= 抵达时船头对准的方向），这一点很重要：
 * 玩家抵达后看到的第一眼必须是"我停在一颗恒星前面"，行星围绕它铺开。
 *
 * ## 角距范围为什么是 1.6°–34°
 *
 * 整墙舷窗的视场约 90°（`docs/design/star-dust-tuning.md` §47 的实测视场），
 * 半视场 45°。取 34° 是为了让**最外侧的行星也留在窗内**（还有 11° 余量，
 * 轻微转向不会立刻把它转出去）；取 1.6° 是为了让最内侧行星**不与主星重叠** ——
 * 主星按 [STAR_HALF_ANGLE_FLOOR_DEG] 画出来是 0.6° 半角，1.6° 处两者已经分开。
 *
 * ## 纯函数
 *
 * 不碰 SDK、不读时钟、不用 `Random`：方位角抖动来自 [fnv1a64]（与行星系生成同一套
 * 哈希与种子派生规则）。所以同一个系统每次看到的排布**完全一样**，
 * 而且**不会扰动** `PlanetarySystemGenerator` 的随机流（它只读系统对象，不抽新数）。
 */
object SystemSkyLayout {

    /**
     * 主星的**显示**半角下限（度）。
     *
     * 0.6° 全角 1.2°，在整墙舷窗（约 15 px/°）上约 18 像素 —— 一眼能看出是个盘，
     * 而不是一个星点。取默认观测距离（1.4 × 最外侧半长轴）时物理张角只有 0.05° 量级，
     * 永远由这条下限决定；但**跃迁落点会传真实距离进来**（0.05–0.3 AU，
     * 见 `warp/WarpLanding`），那时太阳的物理半角有 1–3°，这条下限就不再生效 ——
     * 这是刻意的：贴到恒星旁就该看到"大太阳"。
     */
    const val STAR_HALF_ANGLE_FLOOR_DEG = 0.6f

    /**
     * 行星的**显示**半角下限（度）。
     *
     * 0.35° 全角 0.7°，整墙舷窗上约 10 像素：够看出"是个小球"，
     * 又不会大到把相邻行星糊在一起（角距最小 1.6°，是它的 4.6 倍）。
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
     * 跃迁抵达时中心天体的**目标半角**（度）：14°（全角 28°）。
     *
     * ## 为什么不是调试用的 25°（全角 50°）
     *
     * 抵达时必须**同时**看见中心天体与行星：行星的显示角距上限是
     * [OUTERMOST_OFFSET_DEG] = 34°，而最内侧要留在恒星轮廓之外
     * （[planetInnermostOffsetDegrees]）。半角 25° 时行星只剩 31°–34° 这一条窄带，
     * 8 颗行星会挤成一串；14° 时可用范围是 17°–34°，铺得开。
     *
     * 代价是抵达时的太阳比调试入口小（28° vs 50°），但仍占窗宽 35%、窗高 61%。
     * 想让抵达更贴脸就改这一个常量，同时要接受行星被挤到窗外。
     */
    const val ARRIVAL_HALF_ANGLE_DEG = 14f

    /**
     * 抵达距离相对恒星半径的**下限倍数**。
     *
     * 1.6 R 是"停在星面之外"的安全边界（星体层按 `R / sin(θ)` 反算距离，
     * θ = 38.7° 时就等于 1.6 R）。抵达角度 [ARRIVAL_HALF_ANGLE_DEG] = 14° 对应
     * 3.9 R，所以这条只在有人把目标角调到 30° 以上时才起作用。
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

    /** 行星角距至少要铺开的跨度（度）：太挤时宁可让内侧行星贴近日冕，也不再外推。 */
    private const val MIN_PLANET_SPREAD_DEG = 8f


    /** 最内侧行星到主星的角距（度）。见类注释"角距范围"。 */
    const val INNERMOST_OFFSET_DEG = 1.6f

    /** 最外侧行星到主星的角距（度）。 */
    const val OUTERMOST_OFFSET_DEG = 34f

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

    /** 一个天文单位折合多少地球半径（用于把行星半径换成 AU）。`1 AU = 215.03 R☉`。 */
    private const val EARTH_RADII_PER_AU = 23_455.0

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

        val star =
            SkyBody(
                direction = forward,
                halfAngleDegrees =
                    displayHalfAngleDegrees(
                        physicalDegrees =
                            physicalHalfAngleDegrees(
                                system.centerRadiusSolar * PlanetModel.SUN_RADIUS_IN_AU,
                                observerDistanceAu,
                            ),
                        floorDegrees = STAR_HALF_ANGLE_FLOOR_DEG,
                    ),
                red = 0f,
                green = 0f,
                blue = 0f,
                // 黑洞 / 中子星**不是**恒星：它们没有光球（不画米粒 / 黑子 / 日珥），
                // 但同样是行星系中心天体，抵达时照样要真球 + 逼近（见 SkyBodyKind.isSystemCenter）。
                // 表面长什么样由 `CenterBodySurface` 按类型决定，不在这里分叉。
                kind = centerKindToSkyBodyKind(system.centerKind),
                label = centerDesignationOf(system.id),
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
        // 最内侧角距必须避开恒星轮廓（大太阳下固定 1.6° 会把前几颗行星藏进圆面）
        val innermostOffsetDegrees = planetInnermostOffsetDegrees(star.halfAngleDegrees)
        val planets =
            system.planets.mapIndexed { index, planet ->
                val offsetDegrees = offsetDegreesOf(index, count, innermostOffsetDegrees)
                val azimuthDegrees = azimuthDegreesOf(system.id, index, count)
                val direction = offsetDirectionOf(forward, basis, offsetDegrees, azimuthDegrees)
                val brightness =
                    (PLANET_BRIGHTNESS_BASE + PLANET_BRIGHTNESS_PER_ALBEDO * planet.albedo.toFloat())
                        .coerceIn(0f, 1f)
                val tint = tintOf(planet)
                SkyBody(
                    direction = direction,
                    halfAngleDegrees =
                        displayHalfAngleDegrees(
                            physicalDegrees =
                                physicalHalfAngleDegrees(
                                    planet.radiusEarth / EARTH_RADII_PER_AU,
                                    observerDistanceAu,
                                ),
                            floorDegrees = PLANET_HALF_ANGLE_FLOOR_DEG,
                        ),
                    red = tint.red * brightness,
                    green = tint.green * brightness,
                    blue = tint.blue * brightness,
                    kind = SkyBodyKind.PLANET,
                    label = planet.name,
                )
            }
        return listOf(star) + planets
    }

    /**
     * 抵达距离（AU）：按"想要的角径"从恒星半径反算，`d = R / sin(θ)`。
     *
     * ## 为什么用半径反算，而不是固定 AU 区间
     *
     * 恒星半径跨三个数量级（红矮星 0.1 R☉、红超巨星 20+ R☉）。固定 0.05–0.3 AU
     * 会让红矮星只有 0.9°、红超巨星直接掉进星体内部。按"目标角径"反算则
     * **每颗星抵达时看起来是同一个大小**，而且距离永远是物理上自洽的
     * （HUD 上的距离与窗外角径一致）。
     *
     * 下限由 [MIN_ARRIVAL_DISTANCE_RADII] 兜底，保证不会停进星体内部。
     *
     * @param system 行星系（取中心天体半径）
     * @param halfAngleDegrees 目标半角（度），默认 [ARRIVAL_HALF_ANGLE_DEG]
     * @return 距离（AU）；半径非法时退回 [observerDistanceAu]
     */
    fun arrivalDistanceAu(
        system: PlanetarySystem,
        halfAngleDegrees: Float = ARRIVAL_HALF_ANGLE_DEG,
    ): Double {
        val radiusAu = system.centerRadiusSolar * PlanetModel.SUN_RADIUS_IN_AU
        val sine = sin(Math.toRadians(halfAngleDegrees.toDouble()))
        if (radiusAu <= 0.0 || sine <= 0.0) return observerDistanceAu(system)
        return (radiusAu / sine).coerceAtLeast(MIN_ARRIVAL_DISTANCE_RADII * radiusAu)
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
     * 物理半角（度）：`asin(R / d)`，超过 90° 按 12° 上限截断。
     *
     * 用 `asin` 而不是小角近似 `R/d`：这里虽然总是小角，但将来"贴脸看行星"
     * （近域 1:1）时 `R/d` 会大于 1，`asin` 至少会被 `coerceIn` 拦住而不是给 NaN。
     *
     * @param radiusAu 天体半径（AU）
     * @param distanceAu 观测距离（AU），必须 > 0
     * @return 半角（度）；入参非法时返回 0
     */
    fun physicalHalfAngleDegrees(radiusAu: Double, distanceAu: Double): Float {
        if (radiusAu <= 0.0 || distanceAu <= 0.0) return 0f
        val ratio = (radiusAu / distanceAu).coerceIn(0.0, 1.0)
        return Math.toDegrees(asin(ratio)).toFloat()
    }

    /**
     * 物理张角与显示下限取大，再截到 [MAX_HALF_ANGLE_DEG]。
     *
     * @param physicalDegrees 物理半角（度）
     * @param floorDegrees 显示下限（度）
     */
    fun displayHalfAngleDegrees(physicalDegrees: Float, floorDegrees: Float): Float =
        physicalDegrees.coerceAtLeast(floorDegrees).coerceAtMost(MAX_HALF_ANGLE_DEG)
    /**
     * 行星的顶点色（未乘亮度）。
     *
     * 只按**类型 + 平衡温度**取，不按质量或重力：屏幕上只有 10 像素时，
     * 能分辨的只有"蓝绿的 / 土黄的 / 橙红的"三种。
     *
     * @param planet 行星
     */
    fun tintOf(planet: Planet): SkyTint =
        if (planet.kind == PlanetKind.TERRESTRIAL && planet.equilibriumTemperatureK > LAVA_TEMPERATURE_K) {
            SkyTint(LAVA_RED, LAVA_GREEN, LAVA_BLUE)
        } else {
            when (planet.kind) {
                PlanetKind.TERRESTRIAL -> SkyTint(0.62f, 0.66f, 0.72f)
                PlanetKind.SUPER_EARTH -> SkyTint(0.45f, 0.66f, 0.66f)
                PlanetKind.ICE_GIANT -> SkyTint(0.42f, 0.66f, 0.85f)
                PlanetKind.GAS_GIANT -> SkyTint(0.80f, 0.70f, 0.52f)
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
