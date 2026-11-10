package com.spacetraveler.surface

/**
 * 一个天体在**降落近域**里按哪套规则被对待（阶段 L0）。
 *
 * ## 为什么需要"视觉档"而不是直接用 `PlanetKind`
 *
 * 生成侧的 `PlanetKind`（岩质 / 超级地球 / 气巨 / 冰巨）回答的是"这颗行星怎么生成"，
 * 而近域要回答的是三个不同的问题：
 *
 * | 问题 | 由哪个字段回答 |
 * | --- | --- |
 * | 逼停 / 刷回停在哪个半径？ | [surfaceRadiusM] |
 * | 地表有没有位移（山脉 / 大陆）？ | [displacementEnabled] |
 * | 用哪一套着色器？ | [kind] |
 *
 * 气巨把这三个答案全部改掉（云顶半径、无位移、条带着色），
 * 所以必须有一个显式对象承载，不能在下游各处 `if (kind == GAS_GIANT)` 反复判断 ——
 * 那种写法正是 `BUG-0006`（早退分支挡死一整类天体）的成因。
 *
 * ## 单位
 *
 * 全部长度是**米**（`Double`）。与 [BodyScale] 一样，任何派生量都不许先降 `Float` 再算：
 * 云顶半径与固体半径只差 2%，单精度在 6.4e6 m 上仍有 0.5 m 分辨率，
 * 但"高度 = 距离 − 半径"这个减法会把两个大数的误差放大成高度误差。
 *
 * @param kind 视觉 / 着色类别（见 [LandingSurfaceKind]）
 * @param referenceRadiusM **参考壳**半径：岩质的固体平均球面、气巨的云顶、恒星的光球
 * @param surfaceRadiusM 近域的最低带半径（逼停 / 刷回 / 地平线都用它）。
 *   岩质与恒星等于 [referenceRadiusM]；气巨按 [LandingVisualProfiles.CLOUD_DECK_RADIUS_SCALE] 抬高
 * @param displacementEnabled 地表是否允许垂直位移。气巨必须为 `false`：
 *   顶点位移会让"云顶"长出山峰，而那是岩质才有的形态（`landing-next-implementation-plan.md` §8 风险表）
 */
data class LandingVisualProfile(
    val kind: LandingSurfaceKind,
    val referenceRadiusM: Double,
    val surfaceRadiusM: Double,
    val displacementEnabled: Boolean,
) {
    init {
        require(referenceRadiusM > 0.0) { "参考壳半径必须为正：$referenceRadiusM" }
        require(surfaceRadiusM > 0.0) { "最低带半径必须为正：$surfaceRadiusM" }
        require(surfaceRadiusM >= referenceRadiusM) {
            "最低带不能落在参考壳之内：$surfaceRadiusM < $referenceRadiusM"
        }
    }

    /** 一行说明，用于日志（模拟器截不到空间层时靠它判断"这颗天体按哪套画"）。 */
    fun describe(): String =
        String.format(
            java.util.Locale.US,
            "%s 参考壳=%.0fkm 最低带=%.0fkm 位移=%s",
            kind,
            referenceRadiusM / 1_000.0,
            surfaceRadiusM / 1_000.0,
            if (displacementEnabled) "开" else "关",
        )
}

/**
 * 降落近域的视觉类别。
 *
 * 只有四种，因为只有四种**几何形态**：有固体地表、只有云顶、光球、吸积盘。
 * 新增"熔岩行星 / 海洋行星"这类变体应改配色（`SurfaceColorizer`），不要新增本枚举 ——
 * 枚举一旦按叙事分型增长，下游的 `when` 就会永远补不完。
 */
enum class LandingSurfaceKind {
    /** 岩质 / 冰质：平均球面 + 高度场位移 + `SurfaceColorizer`。 */
    ROCKY,

    /** 气巨 / 冰巨：云顶参考壳 + 纬向条带（无位移、无大陆）。 */
    CLOUD_DECK,

    /** 恒星 / 中子星：光球（米粒 + 临边昏暗），不做岩石地形。 */
    PHOTOSPHERE,

    /** 黑洞：吸积盘阴影。**不接管 T2 窗面**（盘不是球面）。 */
    ACCRETION_SHADOW,
}

/**
 * 由"表面类别 + 半径"构造降落视觉档的**唯一入口**。
 *
 * 组合根（`PortholeEditorHost`）把生成侧的 `PlanetKind` / 中心天体类型映射成
 * [PlanetSurfaceKind] 或本文件的类别，之后所有"逼停用哪个半径、有没有位移"都从这里取，
 * 不再各自判断类型 —— 这是 `landing-and-terrain.md` §3「唯一真值」在**近域**的延伸。
 */
object LandingVisualProfiles {

    /**
     * 气巨云顶相对**参考壳**的抬升比例（初值 1.02）。
     *
     * 2%：木星级（7.1e7 m）对应约 1,420 km，落在可见云顶与"1 bar 参考面"的公开数量级之间；
     * 岩质行星（6.4e6 m）只对应 127 km，而岩质根本不会用它。
     *
     * 为什么必须 > 1：云顶在参考面**之外**。取 1.0 会让逼停发生在"名义表面"上，
     * 视觉上是"悬在云层里"，而且与 T2 着色器画出的云顶错开一层。
     * 真机观感确认后再调（入口就是这个常量）。
     */
    const val CLOUD_DECK_RADIUS_SCALE = 1.02

    /**
     * 岩质 / 冰质行星的视觉档。
     *
     * @param radiusM 平均球面半径（米），与 `BodyScale.radiusM` 同源
     */
    fun rocky(radiusM: Double): LandingVisualProfile =
        LandingVisualProfile(
            kind = LandingSurfaceKind.ROCKY,
            referenceRadiusM = radiusM,
            surfaceRadiusM = radiusM,
            displacementEnabled = true,
        )

    /**
     * 气巨 / 冰巨的视觉档：云顶当"最低带"，**禁止**位移。
     *
     * 语义（`landing-next-implementation-plan.md` §3.5，已写进 `landing-and-terrain.md` §11）：
     * 「可降落」= 可进入该天体的近域状态机并停在类型允许的最低高度带；
     * 气巨的最低带是云顶，固体 R 只作参考壳。
     *
     * @param radiusM 参考壳半径（米）
     */
    fun cloudDeck(radiusM: Double): LandingVisualProfile =
        LandingVisualProfile(
            kind = LandingSurfaceKind.CLOUD_DECK,
            referenceRadiusM = radiusM,
            surfaceRadiusM = radiusM * CLOUD_DECK_RADIUS_SCALE,
            displacementEnabled = false,
        )

    /**
     * 恒星 / 中子星：光球当表面的视觉档（无位移，半径即光球半径）。
     *
     * @param radiusM 光球半径（米）
     */
    fun photosphere(radiusM: Double): LandingVisualProfile =
        LandingVisualProfile(
            kind = LandingSurfaceKind.PHOTOSPHERE,
            referenceRadiusM = radiusM,
            surfaceRadiusM = radiusM,
            displacementEnabled = false,
        )

    /**
     * 黑洞：吸积盘阴影的视觉档（无位移）。
     *
     * 这里给的半径是**阴影球**，不是事件视界 —— 逼停与刷回都停在盘外安全壳，
     * 与"禁止落到事件视界内玩"同一条产品约束（`landing-and-terrain.md` §11）。
     *
     * @param shadowRadiusM 阴影球半径（米）
     */
    fun accretionShadow(shadowRadiusM: Double): LandingVisualProfile =
        LandingVisualProfile(
            kind = LandingSurfaceKind.ACCRETION_SHADOW,
            referenceRadiusM = shadowRadiusM,
            surfaceRadiusM = shadowRadiusM,
            displacementEnabled = false,
        )

    /**
     * 由**表面类别**（`surface` 包自己的分类）构造。
     *
     * 组合根把生成侧的类型映射成 [PlanetSurfaceKind] 之后调这个函数，
     * 于是"类型 → 视觉档"只有一次映射，不会在逼停、代理、T2 三处各写一份。
     *
     * @param surfaceKind 岩质 / 气巨（由调用方映射）
     * @param radiusM 参考壳半径（米）
     */
    fun forPlanet(surfaceKind: PlanetSurfaceKind, radiusM: Double): LandingVisualProfile =
        when (surfaceKind) {
            PlanetSurfaceKind.ROCKY -> rocky(radiusM)
            PlanetSurfaceKind.GAS_GIANT -> cloudDeck(radiusM)
        }
}
