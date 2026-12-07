// ─── 迁入来源（ADR-0021 阶段 A：纯函数落地）──────────────────────────────
// 原始实现：E:\pico\labs\pre_dev_celestial_lab（独立仓库，**不**并入本仓库）
//   提交：e56fa02e68c17250faf8c6378f32d4488e4d6928（2026-11-13）
//   原文件：src/main/kotlin/com/spacetraveler/predev/celestial/planet/PlanetAppearance.kt
// 迁入方式：手工拷贝 + 包名与类型名改写（子项目的双精度 Vec3 → 父项目 com.spacetraveler.math.DoubleVec3）；
//   除类型名外函数体逐字一致。**外观参数与公式不要在这里调**，否则与子项目的参考出图失去对照价值。
// 算法来源：子项目内自研（值噪声 / 黑体色 / 轨道力学 / 环光学均为公开教科书做法），
//   太阳系数值来自 JPL Table 1 等公开数据；按 `algorithm-provenance.mdc` 第 0–3 档，无第三方许可负担。
package com.spacetraveler.celestial.appearance

import com.spacetraveler.celestial.color.LinearColor
import com.spacetraveler.math.DoubleVec3

/** 天体类型：决定渲染器走哪条表面着色分支。 */
enum class SurfaceKind {
    /** 岩石行星：大陆 / 海洋 / 山脉 / 极冠。 */
    ROCKY,

    /** 气态巨行星：纬向带纹 / 涡旋 / 无固体表面。 */
    GAS,

    /** 冰质天体：冰壳 / 裂隙 / 次表面通透。 */
    ICE,
}

/** 预置外观。名字只用于命令行与文件名，不参与渲染分支。 */
enum class PlanetPreset(val commandName: String) {
    EARTHLIKE("earthlike"),
    DESERT("desert"),

    /**
     * 火星式干旱岩质行星（**父项目扩展，2026-11-18 新增**）。
     *
     * 子项目（`pre_dev_celestial_lab`）没有这个预置：那里只有 `desert`，用来画"沙色荒漠"。
     * 火星与它差在两点，而这两点正是"火星看起来像地球"的根因：
     *
     * 1. **海平面 0**：火星没有液态水海洋。用 `desert` 的 `seaLevel = 0.30` 时，
     *    低洼处会被当成"浅盆"涂成深褐色 —— 那在球面上读起来仍然是"一块块湿地"；
     * 2. **大气很薄但**有**颜色**：火星天空是暖灰（悬浮尘埃），不是地球蓝；
     *    `atmosphere.strength = 0.30`（地球 0.95）让临边光只是一条很淡的暖边。
     *
     * 色板原先取自子项目 `SolarSystemCatalog` 里手工调过的火星配色（同一套数值，便于对照；
     * 该目录已于 2026-11-22 A8-② 移除，原件在 `pre_dev_celestial_lab@e56fa02`）。
     * 没有改任何既有预置的参数，所以与子项目的参考出图仍可逐像素对照。
     */
    MARTIAN("martian"),

    GAS_GIANT("gas-giant"),
    ICE_GIANT("ice-giant"),
    ICE("ice"),

    /**
     * 无大气岩质天体（**父项目扩展，2026-12-06**）：月球 / 水星 / 小行星的太空外观。
     *
     * 以前这几类和荒漠共用 `DESERT`，于是月球是一颗**沙色沙丘球**（`DESERT` 的沙原
     * `rgb(186,132,74)` + 0.10 的云量），与真实看到的"灰高地 + 深月海 + 亮纹坑缘"差得远。
     * 这一档只改三件事，不改任何地形公式：
     *
     * 1. **色板去饱和**：五段全是中性灰，靠**明度**而不是色相拉开对比
     *    （月海 ~52 → 高地 ~176 → 坑缘亮纹 ~222，亮度极差 ≥ 150/255）；
     * 2. **海平面 0**：没有液态水，低处读成"月海"而不是"浅水盆"；
     * 3. **云量 0、大气强度 0**：无大气天体不许有任何一层雾（判据见
     *    `docs/design/space-appearance-non-earth-bodies.md` §3.2 A1）。
     *
     * 预置名只用于命令行与文件名，不参与渲染分支；判定仍然只看 `kind` / 色板。
     */
    MOON("moon"),
    ;

    companion object {
        /** 按命令行名解析；未知名字抛错并列出可用值。 */
        fun parse(name: String): PlanetPreset =
            entries.firstOrNull { it.commandName.equals(name, ignoreCase = true) }
                ?: error("未知预置 `$name`，可用：${entries.joinToString(", ") { it.commandName }}")
    }
}

/** 大气参数（只描述"边缘光"这一层，还没做体积散射）。 */
data class AtmosphereSpec(
    /** 边缘光颜色（线性）。 */
    val color: LinearColor,
    /** 强度：越大边缘越亮；0 = 没有大气。 */
    val strength: Double,
    /** Fresnel 指数：越大边缘越"窄"（更像致密大气）。 */
    val rimPower: Double,
)

/** 光照参数。方向是**从天体指向光源**的单位向量。 */
data class LightSpec(
    /** 主光方向（单位向量）。 */
    val direction: DoubleVec3,
    /** 主光强度（线性，可 > 1）。 */
    val intensity: Double,
    /** 环境光（线性），决定背光面是否全黑。 */
    val ambient: Double,
)

/**
 * 一颗天体的"外观配方"：所有可调参数集中在这里，渲染器只读它。
 *
 * ## 集成到父项目时的约定
 *
 * 半径在本子项目里归一化为 1；[seaLevel] 等阈值都是**归一化高程**（0–1）。
 * 父项目里用真实半径（米）时，只乘半径，不要改这里的比例参数 ——
 * 否则预研阶段调好的观感会全部漂移。
 *
 * @property palette 语义随 [kind] 变化：
 * - `ROCKY`：深海 / 浅海 / 低地 / 高地 / 峰顶（5 段）
 * - `GAS`：暗带 / 中间调 / 亮带 / 涡旋（4 段，循环使用）
 * - `ICE`：深盆 / 冰架 / 冰原 / 脊线 / 峰顶（5 段）
 */
data class PlanetAppearance(
    val preset: PlanetPreset,
    val seed: Long,
    val kind: SurfaceKind,
    val palette: List<LinearColor>,
    /** 海平面（归一化高程）；`GAS` 不使用。 */
    val seaLevel: Double,
    /** 大尺度地貌频率：越大"大陆"越多。 */
    val continentScale: Double,
    /** 大陆域扭曲强度：越大海岸线越碎。 */
    val continentWarp: Double,
    /** 山脉脊状噪声权重（0–1）。 */
    val ridgeStrength: Double,
    /** 气态带纹频率（`GAS` 使用）。 */
    val bandFrequency: Double,
    /** 带纹湍流强度（`GAS` 使用）。 */
    val bandTurbulence: Double,
    /** 涡旋强度（`GAS` 使用）。 */
    val stormStrength: Double,
    /** 云量（0 = 无云，1 = 全云）。 */
    val cloudCoverage: Double,
    /** 云层频率。 */
    val cloudScale: Double,
    /**
     * 云层颜色（线性）。
     *
     * 默认是地球式白色；金星这类"整颗被硫酸云覆盖"的天体需要偏黄的云色，
     * 所以它必须是配方参数，而不是渲染器里的常量。
     */
    val cloudColor: LinearColor = LinearColor(0.92, 0.95, 1.0),
    /** 次表面通透感（冰 / 浅海），0–1。 */
    val subsurface: Double,
    val atmosphere: AtmosphereSpec,
    val light: LightSpec,
) {
    init {
        require(palette.size >= 4) { "palette 至少 4 段（现在是 ${palette.size}）" }
        require(seaLevel in 0.0..1.0) { "seaLevel 必须在 0–1（现在是 $seaLevel）" }
        require(cloudCoverage in 0.0..1.0) { "cloudCoverage 必须在 0–1（现在是 $cloudCoverage）" }
    }

    /** 主光方向归一化后的副本（调用方不必自己归一化）。 */
    val sunDirection: DoubleVec3 get() = light.direction.normalized()

    /**
     * 云噪声的"晴空阈值"（噪声值低于它就没有云）。
     *
     * 公式 = `1 − cloudCoverage`，并夹到 `[0, 0.98]`：
     * - `cloudCoverage` 的语义是**云量**（0 = 无云、1 = 全云，见字段注释）；
     * - 噪声是"值越大越像云"，所以云量越大 ⇒ 阈值越低。
     *
     * 为什么把它做成属性而不是让两处渲染器各写一遍：
     * CPU 的 T1 球面代理与 GPU 的 T2 窗面必须用同一个阈值，否则跨带时云会突然增减。
     * 早先两处都直接把云量当阈值，火星（0.07）因此被画成近满云 —— 与"干旱行星"相反。
     */
    val cloudClearThreshold: Double
        get() = (1.0 - cloudCoverage).coerceIn(0.0, CLOUD_CLEAR_THRESHOLD_MAX)

    /**
     * 某个纬度上的**晴空阈值**（见 [CloudLatitudeBands]）：云量随纬度分区后的阈值。
     *
     * T0 圆面（[com.spacetraveler.universe.BodyImpostorTexture] 经本对象的 CPU 着色）
     * 用它取代 [cloudClearThreshold]；T1/T2/T3 走 `CloudField.clearThresholdAt`，
     * 两者共用 [CloudLatitudeBands.coverageGain]，所以同一纬度上的云量一致。
     *
     * @param directionY 天体坐标系单位方向的 y 分量（极轴 +Y），即 `sin(纬度)`
     */
    fun cloudClearThresholdAt(directionY: Double): Double =
        (1.0 - CloudLatitudeBands.coverageAt(directionY, cloudCoverage))
            .coerceIn(0.0, CLOUD_CLEAR_THRESHOLD_MAX)

    companion object {
        /** 晴空阈值上限：留 0.02 的余量，避免"全云"时噪声恰好卡在 1.0 边缘产生没有云的洞。 */
        const val CLOUD_CLEAR_THRESHOLD_MAX = 0.98

        /**
         * 按预置生成外观配方。
         *
         * @param seed 显式种子；同一 seed 必须给出同一颗天体。
         */
        fun of(preset: PlanetPreset, seed: Long): PlanetAppearance {
            val light = LightSpec(
                direction = DoubleVec3(0.55, 0.38, 0.74),
                intensity = 1.35,
                ambient = 0.045,
            )
            return when (preset) {
                PlanetPreset.EARTHLIKE -> PlanetAppearance(
                    preset = preset,
                    seed = seed,
                    kind = SurfaceKind.ROCKY,
                    palette = listOf(
                        srgb(6, 24, 58), // 深海
                        srgb(22, 78, 122), // 浅海
                        srgb(42, 92, 52), // 低地
                        srgb(104, 92, 62), // 高地
                        srgb(226, 232, 238), // 峰顶
                    ),
                    seaLevel = 0.46,
                    continentScale = 1.55,
                    continentWarp = 0.85,
                    ridgeStrength = 0.45,
                    bandFrequency = 0.0,
                    bandTurbulence = 0.0,
                    stormStrength = 0.0,
                    // 0.44：配合 `CloudLatitudeBands` 的纬向分区 —— 赤道 / 中纬约 48–59% 有云、
                    // 副热带只剩约 10%（沙漠带）、极区约 13%。旧值 0.50 是"与纬度无关的一层
                    // 均匀云毯"，从太空看把地球洗成白球（用户 2026-11-26 反馈），不要再调回去。
                    cloudCoverage = 0.44,
                    cloudScale = 2.35,
                    subsurface = 0.25,
                    atmosphere = AtmosphereSpec(
                        color = srgb(96, 158, 255),
                        strength = 0.95,
                        rimPower = 3.1,
                    ),
                    light = light,
                )

                PlanetPreset.DESERT -> PlanetAppearance(
                    preset = preset,
                    seed = seed,
                    kind = SurfaceKind.ROCKY,
                    palette = listOf(
                        srgb(58, 32, 18), // 深盆
                        srgb(120, 74, 34), // 浅盆
                        srgb(186, 132, 74), // 沙原
                        srgb(150, 108, 66), // 岩地
                        srgb(236, 222, 198), // 高台
                    ),
                    seaLevel = 0.30,
                    continentScale = 1.85,
                    continentWarp = 1.35,
                    ridgeStrength = 0.62,
                    bandFrequency = 0.0,
                    bandTurbulence = 0.0,
                    stormStrength = 0.0,
                    cloudCoverage = 0.10,
                    cloudScale = 3.1,
                    subsurface = 0.0,
                    atmosphere = AtmosphereSpec(
                        color = srgb(255, 176, 120),
                        strength = 0.55,
                        rimPower = 3.6,
                    ),
                    light = light,
                )

                // 火星式干旱行星（父项目扩展，2026-11-18）：色号取自 `SolarSystemCatalog.mars()`
                // （该目录已于 A8-② 移除，数值已固化在下面的 `MARTIAN` 预置里）。
                PlanetPreset.MARTIAN -> PlanetAppearance(
                    preset = preset,
                    seed = seed,
                    kind = SurfaceKind.ROCKY,
                    palette = listOf(
                        srgb(44, 22, 14), // 深盆
                        srgb(92, 42, 22), // 低地
                        srgb(150, 72, 38), // 沙原
                        srgb(190, 116, 74), // 岩地
                        srgb(226, 200, 176), // 高台
                    ),
                    // 没有液态水海洋：海平面压到 0，整颗星都走"陆地"色带。
                    // 保留一条极薄的"深盆"过渡只是为了色板连续（海平面以上从第 2 段起）。
                    seaLevel = 0.0,
                    continentScale = 1.9,
                    continentWarp = 1.25,
                    ridgeStrength = 0.7,
                    bandFrequency = 0.0,
                    bandTurbulence = 0.0,
                    stormStrength = 0.0,
                    // 现代火星只有稀薄尘霾：云量 0.07，云色偏暖灰而不是地球白。
                    cloudCoverage = 0.07,
                    cloudScale = 3.4,
                    cloudColor = srgb(238, 228, 214),
                    subsurface = 0.0,
                    atmosphere = AtmosphereSpec(
                        // 暖色尘霾；strength 只有地球的 1/3（0.95 × 0.32 ≈ 0.30）。
                        color = srgb(255, 170, 120),
                        strength = 0.30,
                        rimPower = 4.2,
                    ),
                    light = light,
                )

                PlanetPreset.MOON -> PlanetAppearance(
                    preset = preset,
                    seed = seed,
                    kind = SurfaceKind.ROCKY,
                    // 注意 [SurfaceColorizer] 的陆地色带**从第 2 段起**（`lowestLandIndex = 2`）：
                    // 海平面为 0 时第 0/1 段不可达，所以月海必须落在第 2 段，否则最暗的那一档
                    // 一次都画不出来（会把月亮画成"两块看起来差不多的浅灰"）。
                    // 第 0/1 段刻意与第 2 段同值：将来若有人改了海平面，也不会冒出意外的深蓝/深红。
                    palette = listOf(
                        srgb(58, 58, 62), // 月海（暗，不可达，与第 2 段同值）
                        srgb(58, 58, 62), // 同上
                        srgb(58, 58, 62), // 月海：月球正面最暗的大片
                        srgb(148, 147, 141), // 高地：月球正面最亮的大片
                        srgb(224, 222, 212), // 坑缘亮纹 / 峰顶
                    ),
                    // 没有液态水：低处读成月海，不是浅水盆（判据 A2 的"减法"前提）。
                    seaLevel = 0.0,
                    continentScale = 1.6,
                    continentWarp = 1.05,
                    // 月面起伏比荒漠陡：坑缘 / 断崖要靠高程切色才看得见。
                    ridgeStrength = 0.55,
                    bandFrequency = 0.0,
                    bandTurbulence = 0.0,
                    stormStrength = 0.0,
                    // 无大气 ⇒ 没有云，也没有尘霾（否则会在盘缘糊出一圈"假大气"）。
                    cloudCoverage = 0.0,
                    cloudScale = 0.0,
                    subsurface = 0.0,
                    atmosphere = AtmosphereSpec(
                        color = srgb(0, 0, 0),
                        strength = 0.0,
                        rimPower = 1.0,
                    ),
                    light = light,
                )

                PlanetPreset.GAS_GIANT -> PlanetAppearance(
                    preset = preset,
                    seed = seed,
                    kind = SurfaceKind.GAS,
                    palette = listOf(
                        srgb(92, 64, 46), // 暗带
                        srgb(176, 136, 96), // 中间调
                        srgb(238, 214, 178), // 亮带
                        srgb(214, 156, 106), // 涡旋
                    ),
                    seaLevel = 0.0,
                    continentScale = 0.0,
                    continentWarp = 0.0,
                    ridgeStrength = 0.0,
                    bandFrequency = 8.5,
                    bandTurbulence = 1.55,
                    stormStrength = 0.65,
                    cloudCoverage = 0.0,
                    cloudScale = 0.0,
                    subsurface = 0.0,
                    atmosphere = AtmosphereSpec(
                        color = srgb(255, 206, 160),
                        strength = 0.75,
                        rimPower = 3.9,
                    ),
                    light = light,
                )

                PlanetPreset.ICE_GIANT -> PlanetAppearance(
                    preset = preset,
                    seed = seed,
                    kind = SurfaceKind.GAS,
                    palette = listOf(
                        srgb(28, 70, 110), // 暗带（深蓝，海王星大暗斑一带的底色）
                        srgb(60, 130, 168), // 中间调（青蓝）
                        srgb(150, 205, 225), // 亮带（淡青，天王星的高层雾带）
                        srgb(20, 42, 82), // 涡旋（深海军蓝，海王星暗斑）
                    ),
                    seaLevel = 0.0,
                    continentScale = 0.0,
                    continentWarp = 0.0,
                    ridgeStrength = 0.0,
                    bandFrequency = 6.0,
                    bandTurbulence = 1.2,
                    stormStrength = 0.4,
                    cloudCoverage = 0.0,
                    cloudScale = 0.0,
                    subsurface = 0.0,
                    atmosphere = AtmosphereSpec(
                        color = srgb(120, 200, 240),
                        strength = 0.7,
                        rimPower = 3.4,
                    ),
                    light = light,
                )

                PlanetPreset.ICE -> PlanetAppearance(
                    preset = preset,
                    seed = seed,
                    kind = SurfaceKind.ICE,
                    palette = listOf(
                        srgb(18, 48, 78), // 深盆
                        srgb(58, 122, 154), // 冰架
                        srgb(186, 214, 228), // 冰原
                        srgb(226, 240, 246), // 脊线
                        srgb(252, 254, 255), // 峰顶
                    ),
                    seaLevel = 0.34,
                    continentScale = 1.7,
                    continentWarp = 0.55,
                    ridgeStrength = 0.72,
                    bandFrequency = 0.0,
                    bandTurbulence = 0.0,
                    stormStrength = 0.0,
                    cloudCoverage = 0.22,
                    cloudScale = 2.8,
                    subsurface = 0.75,
                    atmosphere = AtmosphereSpec(
                        color = srgb(150, 214, 255),
                        strength = 1.05,
                        rimPower = 2.7,
                    ),
                    light = light,
                )
            }
        }

        /** 预置里用 8 位 sRGB 写色号，可读性比一串 0–1 小数好。 */
        private fun srgb(red: Int, green: Int, blue: Int): LinearColor =
            LinearColor.fromSrgb255(red, green, blue)
    }
}
