package com.spacetraveler.universe

import com.spacetraveler.math.Vec3
import com.spacetraveler.math.fnv1a64

/**
 * 把**星系 / 星系团**摊成"窗外看得见的天体"：[SkyBody] 列表。
 *
 * ## 为什么需要这一层
 *
 * 抵达行星系时窗外有主星与行星（[SystemSkyLayout]），但抵达**星系**或**星系团**时
 * 原来是一片星空 —— 因为成员星系与成员恒星系都是 `ProceduralUniverse` 程序化生成的，
 * 深空星表（`DeepSkyMesh`）里只画了**真实观测到**的那 2000 多个天体，
 * 没有它们的位置，也就没有东西可画。
 *
 * ## 角位置是显示约定，不是物理位置
 *
 * 与 [SystemSkyLayout] 同一条理由：没有时间演化，也没有观测时刻。
 * 而且真实角距离在这里更小 —— 星系团的成员只有 0.8°，星系的成员只有 0.06°
 * （见 `ProceduralUniverse.CLUSTER_MEMBER_ANGULAR_RADIUS_DEG`），
 * 按真实角度画出来是一坨分不开的光斑。
 *
 * | 量 | 约定 | 为什么 |
 * | --- | --- | --- |
 * | 核心天体 | 永远在正中心（= 抵达时的船头方向） | 与"抵达后第一眼必须停在自己锁的东西前面"一致 |
 * | 成员角距 | 按序号在 [CLUSTER_INNERMOST_OFFSET_DEG]…[CLUSTER_OUTERMOST_OFFSET_DEG]（团）/ [GALAXY_INNERMOST_OFFSET_DEG]…[GALAXY_OUTERMOST_OFFSET_DEG]（星系）之间等分 | 真实角度下成员会挤在核心光晕里，数不清有几个 |
 * | 方位角 | 按序号均匀分布 + 固定种子抖动 | 均匀避免挤在一侧；抖动让"两个都有 5 个成员的星系"不雷同 |
 * | 角半径 | 固定显示值（核心大于成员） | 星系没有可用的视直径数据（它是程序化生成的） |
 *
 * 角距范围的取舍：最内侧成员的**内边缘**要留出与核心光晕的空隙，
 * 最外侧成员的**外边缘**要留在整墙舷窗（约 90° 视场，半视场 45°）之内，
 * 留 25° 以上余量，玩家轻微转头不会把成员转出去。
 *
 * ## 纯函数
 *
 * 不碰 SDK、不读时钟、不用全局 `Random`：颜色与方位角抖动都来自 [fnv1a64]，
 * 成员列表由调用方给（[bodiesOf] 才去问 [ProceduralUniverse]）。
 * 所以同一个目标每次看到的排布完全一样，回访不会变成另一张天图。
 */
object GalacticSkyLayout {

    /**
     * 星系团**核心光晕**的半角（度）。
     *
     * 2.6° 全角 5.2°：足够读出"这里有一团弥散光"，又小于最内侧成员（4.5°）
     * 减去成员半径（0.9°）之后的位置 —— 核心光晕不能盖住成员星系，
     * 否则玩家看到的是一团糊光而不是"一个团里有 6 个星系"。
     */
    const val CLUSTER_CORE_HALF_ANGLE_DEG = 2.6f

    /**
     * 星系**核心光晕**的半角（度）。
     *
     * 2.0° 比星系团小：星系本身比星系团小一档，视觉上要能一眼分出层级。
     */
    const val GALAXY_CORE_HALF_ANGLE_DEG = 2.0f

    /**
     * 成员星系的半角（度）。
     *
     * 0.9° 全角 1.8°，比核心小但仍是"一小片光"；团成员 6 个、方位间隔 60°，
     * 最内侧角距 4.5° 处的弦长是 `2·4.5·sin30° = 4.5°`，扣掉两个半径还剩 0.9° 空隙。
     */
    const val MEMBER_GALAXY_HALF_ANGLE_DEG = 0.9f

    /**
     * 成员恒星系的半角（度）。
     *
     * 0.45° 是**星点**的量级（对比行星下限 0.35°）：星系里的恒星系应该看起来像
     * "几颗亮星"，而不是"几个球"。方位间隔 72°，最内侧 3.0° 处弦长 3.5°，
     * 相邻两颗之间留出 2.6° 空隙。
     */
    const val MEMBER_SYSTEM_HALF_ANGLE_DEG = 0.45f

    /** 星系团成员星系的最内侧角距（度）。见类注释"角距范围的取舍"。 */
    const val CLUSTER_INNERMOST_OFFSET_DEG = 4.5f

    /** 星系团成员星系的最外侧角距（度）。 */
    const val CLUSTER_OUTERMOST_OFFSET_DEG = 16f

    /** 星系成员恒星系的最内侧角距（度）。 */
    const val GALAXY_INNERMOST_OFFSET_DEG = 3.0f

    /** 星系成员恒星系的最外侧角距（度）。 */
    const val GALAXY_OUTERMOST_OFFSET_DEG = 12f

    /** 成员方位角的抖动幅度（占一个扇格的比例）。0.3 保证相邻成员不会靠到一起。 */
    private const val MEMBER_AZIMUTH_JITTER_FRACTION = 0.3f

    /**
     * 程序化星系**阶段码的上限**（`0` = `Sa` / `E0`，`7` = `Sd` / `E7`）。
     *
     * 阶段码由星系 id 在 `0..7` 上均匀派生（[morphologyOfGalaxy]）：8 个阶段 × 3 个形态大类
     * 一共 24 种可分辨的图集格，同一屏里才不会"全都是同一张旋涡图"。
     *
     * **为什么第二版不再固定 4**（2026-11-16 11:56）：固定阶段码等于固定贴图，
     * 负责人一眼看出"星系贴图太统一了，应该形象各异"。阶段码变化带来的是旋臂张角、
     * 核球占比、椭圆扁率的真实差异，而不是把同一张图旋转一下。
     */
    const val PROCEDURAL_GALAXY_STAGE_MAX = 7

    /** 核心光晕亮度：团中心是大量星系的叠加光，按"暗而大"画，避免糊掉成员。 */
    private const val CLUSTER_CORE_BRIGHTNESS = 0.42f

    /** 星系核心（核球）亮度；核球本来就比旋臂亮。 */
    private const val GALAXY_CORE_BRIGHTNESS = 0.5f

    /** 成员星系的亮度：低于核心，让"中心更亮"可读。 */
    private const val MEMBER_GALAXY_BRIGHTNESS = 0.55f

    /**
     * 成员恒星系的亮度。
     *
     * 0.9 而不是 1.0：它们只是一颗星，不该在舷窗里比抵达行星系时的主星（1.0）还亮。
     */
    private const val MEMBER_SYSTEM_BRIGHTNESS = 0.9f

    /** 核心光晕的颜色（暖白）：老年恒星为主的核球与团内弥漫光的共同色。 */
    private val CORE_RED = 0.95f
    private val CORE_GREEN = 0.87f
    private val CORE_BLUE = 0.74f

    /** 旋涡星系的顶点色（偏蓝）：年轻恒星与电离气体。 */
    private val SPIRAL_RED = 0.62f
    private val SPIRAL_GREEN = 0.74f
    private val SPIRAL_BLUE = 1.00f

    /** 椭圆星系的顶点色（偏橙）：几乎没有年轻恒星。 */
    private val ELLIPTICAL_RED = 1.00f
    private val ELLIPTICAL_GREEN = 0.82f
    private val ELLIPTICAL_BLUE = 0.62f

    /**
     * 成员星系是**无棒旋涡**的概率。
     *
     * 0.40 与"附近宇宙里旋涡星系略占多数"的直观一致即可 —— 程序化星系没有形态学数据，
     * 这里只求"几种形状都出现"，不追求统计正确（UI 里也没有地方标注形态）。
     */
    private const val SPIRAL_SHARE = 0.40

    /**
     * 成员星系是**棒旋**的概率。
     *
     * 0.20：棒旋在画面上与无棒旋涡有可辨的差别（中心一条棒 + 两条旋臂），
     * 但比例过大会让一屏里全是"中间一横"，反而不真实。
     */
    private const val BARRED_SPIRAL_SHARE = 0.20

    /**
     * 按目标层级摊开天体。
     *
     * @param target 抵达的目标
     * @return 行星系走 [SystemSkyLayout]（这里返回空列表，避免同一份数据画两遍）；
     *   星系团返回"核心 + 成员星系"，星系返回"核心 + 成员恒星系"
     */
    fun bodiesOf(target: WarpTarget): List<SkyBody> =
        when (target.kind) {
            WarpTargetKind.GALAXY_CLUSTER -> clusterBodiesOf(target, ProceduralUniverse.galaxiesOf(target))
            WarpTargetKind.GALAXY -> galaxyBodiesOf(target, ProceduralUniverse.systemsOf(target))
            // 行星系的天体要用整份 PlanetarySystem（质量、温度、反照率），不在这里摊
            WarpTargetKind.PLANETARY_SYSTEM -> emptyList()
            // 星体自己就是窗外那一个光点，没有"下面还有什么"
            WarpTargetKind.STAR,
            WarpTargetKind.BLACK_HOLE,
            WarpTargetKind.NEUTRON_STAR,
            WarpTargetKind.WHITE_DWARF,
            WarpTargetKind.PLANET,
            WarpTargetKind.DWARF_PLANET,
            WarpTargetKind.MOON,
            -> emptyList()
        }

    /**
     * 星系团抵达：中心一团弥散光 + 每颗成员星系一个光斑。
     *
     * @param cluster 星系团目标（提供中心方向与 id）
     * @param galaxies 成员星系，顺序即角距由内到外（[ProceduralUniverse.galaxiesOf] 的顺序）
     * @return 核心在前，成员在后；成员为空时只有核心
     */
    fun clusterBodiesOf(cluster: WarpTarget, galaxies: List<WarpTarget>): List<SkyBody> {
        val forward = forwardOf(cluster)
        val basis = tangentBasisOf(forward)
        val core = coreBody(cluster, forward, CLUSTER_CORE_HALF_ANGLE_DEG, CLUSTER_CORE_BRIGHTNESS)
        val members =
            galaxies.mapIndexed { index, galaxy ->
                val offsetDegrees =
                    evenlySpacedOffsetDegrees(
                        index = index,
                        count = galaxies.size,
                        innermostDegrees = CLUSTER_INNERMOST_OFFSET_DEG,
                        outermostDegrees = CLUSTER_OUTERMOST_OFFSET_DEG,
                    )
                memberGalaxyBody(galaxy, forward, basis, offsetDegrees, index, galaxies.size, cluster.id)
            }
        return listOf(core) + members
    }

    /**
     * 星系抵达：中心核球 + 每颗成员恒星系一个星点。
     *
     * 成员的颜色取**它自己那颗主星**的黑体色（由 id 确定性生成），
     * 这样"先在这个星系外面看到 S2 是红的、再跃迁进 S2 看到它确实是 K 型星"是一致的。
     * 生成 5 个行星系只在抵达那一次发生（几次乘法 + 抽样），不进入每帧路径。
     *
     * @param galaxy 星系目标（提供中心方向与 id）
     * @param systems 成员恒星系，顺序即角距由内到外
     * @return 核球在前，成员在后；成员为空时只有核球
     */
    fun galaxyBodiesOf(galaxy: WarpTarget, systems: List<WarpTarget>): List<SkyBody> {
        val forward = forwardOf(galaxy)
        val basis = tangentBasisOf(forward)
        val core = coreBody(galaxy, forward, GALAXY_CORE_HALF_ANGLE_DEG, GALAXY_CORE_BRIGHTNESS)
        val members =
            systems.mapIndexed { index, system ->
                val offsetDegrees =
                    evenlySpacedOffsetDegrees(
                        index = index,
                        count = systems.size,
                        innermostDegrees = GALAXY_INNERMOST_OFFSET_DEG,
                        outermostDegrees = GALAXY_OUTERMOST_OFFSET_DEG,
                    )
                memberSystemBody(system, forward, basis, offsetDegrees, index, systems.size, galaxy.id)
            }
        return listOf(core) + members
    }

    /**
     * 成员星系的形态（程序化星系的**显示约定**，不是观测到的形态）。
     *
     * 程序化星系没有形态学数据，用一个确定性哈希在**旋涡 / 棒旋 / 椭圆**之间分
     * （[SPIRAL_SHARE] / [BARRED_SPIRAL_SHARE] / 其余），阶段码再在 `0..7` 上均匀派生
     * （[PROCEDURAL_GALAXY_STAGE_MAX]）。返回值为星表那套 [GalaxyMorphology]（`DSC3` 里的
     * `Hubble` 形态），这样"形状怎么画"只有一套规则 —— 见 `DeepSkyAppearance.tileOfGalaxyMorphology`。
     *
     * ## 为什么形态要独立成函数
     *
     * 同一个星系的**颜色**（[tintOfGalaxy]）与**贴图形状**（虚空档的图集格）必须一致：
     * 不能出现"看着是旋涡的蓝星系，画出来却是椭圆核"。所以两处都从这一个函数取形态。
     *
     * ## 为什么第二版要分三档 + 变阶段码（2026-11-16 11:56）
     *
     * 第一版只有"旋涡 / 椭圆"两档、阶段码固定 4，于是整屏只有**两张**贴图。
     * 负责人原话：「星系贴图太统一了，应该形象各异」。现在 3 档 × 8 个阶段 = 24 种格，
     * 差异来自旋臂张角、核球占比、椭圆扁率本身，而不是把同一张图旋转一下。
     *
     * 取舍：透镜 / 不规则两类**不用**。贴脸模型（`GalaxyModelRecipe.shapeOf`）只有
     * "椭圆 / 多臂旋涡"两条生成路径，天球层多出两类会让"远处看是 S0、贴脸变成旋涡"露馅。
     *
     * @param galaxyId 成员星系的稳定 id（种子来源）
     * @return 形态；同一个 id 任何设备、任何启动顺序都相同。`stage` 取
     *   `0..`[PROCEDURAL_GALAXY_STAGE_MAX]，与星表天体的阶段码同一套含义（`0` = `Sa`/`E0`）
     */
    fun morphologyOfGalaxy(galaxyId: String): GalaxyMorphology {
        val random = SplitMix64(fnv1a64("$galaxyId/morph"))
        val classSample = random.nextDouble()
        val galaxyClass =
            when {
                classSample < SPIRAL_SHARE -> GalaxyClass.SPIRAL
                classSample < SPIRAL_SHARE + BARRED_SPIRAL_SHARE -> GalaxyClass.BARRED_SPIRAL
                else -> GalaxyClass.ELLIPTICAL
            }
        // 同一个随机源接着取阶段码：形态大类与阶段码一起决定图集格，
        // 所以"两类星系"不会退化成"两个固定的格号"
        val stageSample = random.nextDouble()
        val stage =
            (stageSample * (PROCEDURAL_GALAXY_STAGE_MAX + 1)).toInt()
                .coerceIn(0, PROCEDURAL_GALAXY_STAGE_MAX)
        return GalaxyMorphology(galaxyClass = galaxyClass, stage = stage)
    }

    /**
     * 成员星系的顶点色（未乘亮度）。
     *
     * 颜色由 [morphologyOfGalaxy] 决定：旋涡与棒旋偏蓝（年轻恒星与电离气体）、椭圆偏橙
     * （几乎没有年轻恒星）。**这是显示约定，不是推断出的形态** —— UI 里不标注它是哪一种。
     *
     * @param galaxyId 成员星系的稳定 id（种子来源）
     * @return 顶点色，分量 0–1
     */
    fun tintOfGalaxy(galaxyId: String): SkyTint =
        when (morphologyOfGalaxy(galaxyId).galaxyClass) {
            GalaxyClass.ELLIPTICAL -> SkyTint(ELLIPTICAL_RED, ELLIPTICAL_GREEN, ELLIPTICAL_BLUE)
            // 其余（SPIRAL / BARRED_SPIRAL）走旋涡色：棒的差别是形状，不是颜色
            else -> SkyTint(SPIRAL_RED, SPIRAL_GREEN, SPIRAL_BLUE)
        }

    /**
     * 目标方向归一化；退化（零向量）时退回 [Vec3.FORWARD]，与 [SystemSkyLayout] 一致。
     *
     * @param target 跃迁目标
     */
    private fun forwardOf(target: WarpTarget): Vec3 =
        target.direction.normalized().let { if (it.lengthSquared() < 0.5f) Vec3.FORWARD else it }

    /**
     * 中心天体（星系团中心 / 星系核球）。
     *
     * @param target 目标（取 id 与名字）
     * @param forward 中心单位方向
     * @param halfAngleDegrees 半角（度）
     * @param brightness 亮度（0–1，乘到颜色上）
     */
    private fun coreBody(
        target: WarpTarget,
        forward: Vec3,
        halfAngleDegrees: Float,
        brightness: Float,
    ): SkyBody =
        SkyBody(
            direction = forward,
            halfAngleDegrees = halfAngleDegrees,
            red = CORE_RED * brightness,
            green = CORE_GREEN * brightness,
            blue = CORE_BLUE * brightness,
            // 核心不是恒星：标成 STAR 会让将来的"按类型换表面"把它画成带米粒的光球
            kind = SkyBodyKind.GALAXY,
            label = "${target.name} 核心",
        )

    /**
     * 一个成员星系的天体。
     *
     * @param galaxy 成员星系目标
     * @param forward 星系团的中心方向
     * @param basis 中心方向的切平面基
     * @param offsetDegrees 到中心的角距（度）
     * @param index 序号（决定方位角）
     * @param count 成员总数（决定方位角间隔）
     * @param parentId 所属星系团的 id（方位角种子前缀，避免不同团的第 n 颗重合）
     */
    private fun memberGalaxyBody(
        galaxy: WarpTarget,
        forward: Vec3,
        basis: SkyTangentBasis,
        offsetDegrees: Float,
        index: Int,
        count: Int,
        parentId: String,
    ): SkyBody {
        val azimuthDegrees =
            evenlySpacedAzimuthDegrees(
                seedKey = "$parentId/member",
                index = index,
                count = count,
                jitterFraction = MEMBER_AZIMUTH_JITTER_FRACTION,
            )
        val tint = tintOfGalaxy(galaxy.id)
        return SkyBody(
            direction = offsetDirectionOf(forward, basis, offsetDegrees, azimuthDegrees),
            halfAngleDegrees = MEMBER_GALAXY_HALF_ANGLE_DEG,
            red = tint.red * MEMBER_GALAXY_BRIGHTNESS,
            green = tint.green * MEMBER_GALAXY_BRIGHTNESS,
            blue = tint.blue * MEMBER_GALAXY_BRIGHTNESS,
            kind = SkyBodyKind.GALAXY,
            label = galaxy.name,
        )
    }

    /**
     * 一个成员恒星系的天体（一颗星）。
     *
     * @param system 成员恒星系目标
     * @param forward 星系中心方向
     * @param basis 中心方向的切平面基
     * @param offsetDegrees 到中心的角距（度）
     * @param index 序号（决定方位角）
     * @param count 成员总数（决定方位角间隔）
     * @param parentId 所属星系的 id（方位角种子前缀）
     */
    private fun memberSystemBody(
        system: WarpTarget,
        forward: Vec3,
        basis: SkyTangentBasis,
        offsetDegrees: Float,
        index: Int,
        count: Int,
        parentId: String,
    ): SkyBody {
        val azimuthDegrees =
            evenlySpacedAzimuthDegrees(
                seedKey = "$parentId/member",
                index = index,
                count = count,
                jitterFraction = MEMBER_AZIMUTH_JITTER_FRACTION,
            )
        // 先查星表，再使用程序化来源：同一个 id 在任何设备上都是同一颗星、同一个颜色
        val generated = PlanetarySystemSources.systemOf(system.id)
        val (red, green, blue) = kelvinToRgb(generated.starTemperatureK.toFloat())
        return SkyBody(
            direction = offsetDirectionOf(forward, basis, offsetDegrees, azimuthDegrees),
            halfAngleDegrees = MEMBER_SYSTEM_HALF_ANGLE_DEG,
            red = red * MEMBER_SYSTEM_BRIGHTNESS,
            green = green * MEMBER_SYSTEM_BRIGHTNESS,
            blue = blue * MEMBER_SYSTEM_BRIGHTNESS,
            kind = SkyBodyKind.STAR,
            label = system.name,
        )
    }
}
