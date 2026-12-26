package com.spacetraveler.planet

/**
 * 一颗岩石天体的**气候档**：决定它该用哪一套表面外观（色板 / 海平面 / 云量 / 大气色）。
 *
 * ## 为什么需要它（缺陷 2026-11-18）
 *
 * 之前只有一条判据：`hasAtmosphere` 为真 ⇒ 用 `EARTHLIKE` 色板。
 * 而火星、金星、水星都"有大气"（气巨除外都算有），于是**火星被涂成了地球**：
 * 低地是绿的、海是蓝的、天空是地球蓝。用户 2026-11-18 看 `v2-landing.mp4` 的原话是
 * "靠近时突然切换成绿色低特效球体模型"和"陆地看起来就是一块块绿色贴图块"。
 *
 * 错误的根因不是"绿色不好看"，而是**分类维度选错了**：有没有大气只回答"要不要画天空"，
 * 不回答"这颗星是湿的还是干的"。所以把"气候"单独抽出来，由
 * [SurfaceClimateRules.of] 从平衡温度 / 反照率 / 大气三个可观测量判定。
 *
 * ## 为什么是一个独立枚举，而不是往 `PlanetKind` 里加
 *
 * `PlanetKind` 回答的是"这颗行星怎么生成"（岩质 / 气巨 / 冰巨），一个生成类别可以对应
 * 多种气候（岩质可以是海洋行星、沙漠行星、冰封行星）。往生成枚举里塞气候，
 * 下游 `when` 会按组合爆炸增长（`LandingVisualProfile` 的注释已经把这条记为教训）。
 *
 * ## 与 `PlanetPreset` 的关系
 *
 * 气候是**本项目的判据**，`PlanetPreset` 是 `celestial` 的外观配方名。
 * 两者只在 [PlanetAppearanceSource] 这一处映射（见那里的 `when`），
 * 其它任何地方都不要"看到 ARID 就自己挑颜色"。
 */
enum class SurfaceClimate(
    /** 日志 / 调试面板用的中文名。 */
    val title: String,
) {
    /** 温带：可能有液态水与海洋，类地色板（蓝海 + 绿/褐陆地 + 白云）。 */
    TEMPERATE("温带"),

    /**
     * 干旱：没有液态水海洋、大气稀薄、地表是矿物色（如火星）。
     *
     * 包括"太热"与"太冷"两端：热到水留不住、冷到水结冰，地表都读不出海洋。
     */
    ARID("干旱"),

    /** 浓云：反照率很高、可见面其实是云顶（金星）。 */
    CLOUDED("浓云"),

    /**
     * 无大气：昼夜对比强、天空恒黑（卫星 / 矮行星 / 小行星）。
     *
     * **口径（负责人 2026-11-19）**：设计上所有天体都有大气层，这一档只是"大气**全透明、
     * 无体积云**"——渲染上天空恒黑、云量 0，但**几何上仍有一层大气包络**，
     * 世界视界（[com.spacetraveler.horizon.WorldHorizon]）照样成立。
     * 不要因为这一档就跳过包络 / 视界圈 / 限速，那条规则只吃 `(半径, 重力)` 两个量。
     */
    AIRLESS("无大气"),
    ;

    /** 这一档是否有可画的**液态水海洋**（决定海平面是否参与色板分段）。 */
    val hasLiquidWater: Boolean get() = this == TEMPERATE

    /** 这一档的大气是否有可观的散射（浓云比温带更厚，干旱只有薄霾）。 */
    val hasVisibleAtmosphere: Boolean get() = this != AIRLESS
}

/**
 * 气候判定规则（**纯函数**，零 SDK 依赖、零生成侧依赖）。
 *
 * 判据只用三个可观测 / 可生成量：
 *
 * | 量 | 从哪来 | 用途 |
 * | --- | --- | --- |
 * | 是否有大气 | `PlanetLanding.bodyScaleOf` 的同一判据 | 无大气一律 [SurfaceClimate.AIRLESS] |
 * | 平衡温度 `T_eq` | `Planet.equilibriumTemperatureK` | 太热 / 太冷都没有液态水 |
 * | 几何反照率 | `Planet.albedo` | 高反照率 = 云顶（金星） |
 *
 * ## 阈值怎么来的（可复核）
 *
 * | 阈值 | 值 | 依据 |
 * | --- | --- | --- |
 * | 液态水上界 | 360 K | 常压下水的临界点 647 K 太宽；本项目取"海洋会沸腾到留不住"的量级。地球 255 K、火星 210 K、水星 440 K，三者被这条分开 |
 * | 液态水下界 | 245 K | 全球平均低于此值时海洋会长期封冻（雪球地球的判据在 240–250 K 一档）。地球 255 K 刚好在内侧 |
 * | 浓云反照率 | 0.55 | 金星 0.76、地球 0.306、火星 0.250。高反照率在本项目里只出现在浓云行星（冰封天体反照率也高，但它们多半无大气 / 是卫星，先被前一条拦掉） |
 *
 * 这三个数都是**产品取舍**，不是物理常数；改它们必须同时改
 * `docs/changes/2026-11-18-surface-climate-and-t3-content-gate.md` 的对照表。
 */
object SurfaceClimateRules {

    /** 液态水存在的最低温（K）：低于它按全球封冻处理。 */
    const val LIQUID_WATER_MIN_K = 245.0

    /** 液态水存在的最高温（K）：高于它按"水留不住"处理。 */
    const val LIQUID_WATER_MAX_K = 360.0

    /** 判"可见面是云顶"的反照率下限（金星 0.76，地球 0.306）。 */
    const val CLOUD_DECK_MIN_ALBEDO = 0.55

    /**
     * 按可观测量判定气候。
     *
     * 判定顺序即优先级：无大气 → 浓云 → 太热 → 太冷 → 温带。
     * 顺序不能换：金星 `T_eq ≈ 227 K`（因反照率高）**低于** [LIQUID_WATER_MIN_K]，
     * 若先判"太冷"就会把浓云行星判成沙漠。
     *
     * @param hasAtmosphere 有没有大气（与 `BodyScale.hasAtmosphere` 同一个判据）
     * @param albedo 几何反照率（0–1）；生成侧缺值时传 0.3（地球量级）
     * @param equilibriumTemperatureK 平衡温度（K）；缺值时传 255（地球量级）
     */
    fun of(
        hasAtmosphere: Boolean,
        albedo: Double,
        equilibriumTemperatureK: Double,
    ): SurfaceClimate {
        if (!hasAtmosphere) return SurfaceClimate.AIRLESS
        if (albedo >= CLOUD_DECK_MIN_ALBEDO) return SurfaceClimate.CLOUDED
        if (equilibriumTemperatureK >= LIQUID_WATER_MAX_K) return SurfaceClimate.ARID
        if (equilibriumTemperatureK < LIQUID_WATER_MIN_K) return SurfaceClimate.ARID
        return SurfaceClimate.TEMPERATE
    }
}

/** 可见光临边散射的美术近似。颜色为线性 RGB，强度相对旧版外圈，不能用来判定液态水。 */
enum class LimbScattering(val red: Float, val green: Float, val blue: Float, val strength: Float) {
    NONE(0f, 0f, 0f, 0f),
    CLEAR(0.22f, 0.46f, 0.86f, 0.68f),
    DUST(0.65f, 0.35f, 0.20f, 0.19f),
    VAPOUR(0.54f, 0.40f, 0.31f, 0.12f),
    FROST(0.40f, 0.59f, 0.77f, 0.29f),
    HAZE(0.72f, 0.43f, 0.18f, 0.77f),
    CLOUD(0.82f, 0.74f, 0.55f, 0.82f),
    HYDROGEN(0.52f, 0.61f, 0.74f, 0.48f),
    METHANE(0.18f, 0.54f, 0.77f, 0.54f),
}
