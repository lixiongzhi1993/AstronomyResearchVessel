package com.spacetraveler.predev.sky.sky

import com.spacetraveler.predev.sky.color.LinearColor
import com.spacetraveler.predev.sky.galaxy.GalaxyParameters

/** 天球模式：决定"天上有什么"。 */
enum class SkyMode(val commandName: String) {
    /** 星系内部视角：站在银河系盘面里抬头看。 */
    GALAXY("galaxy"),

    /** 星系团视角：在团际空间里，多个成员星系 + 团内弥漫光。 */
    CLUSTER("cluster"),
    ;

    companion object {
        /** 按命令行名解析；未知名字抛错并列出可用值。 */
        fun parse(name: String): SkyMode =
            entries.firstOrNull { it.commandName.equals(name, ignoreCase = true) }
                ?: error("未知模式 `$name`，可用：${entries.joinToString(", ") { it.commandName }}")
    }
}

/**
 * 天球配方。
 *
 * ## 这一版和上一版的根本区别
 *
 * 上一版的天球是**在 UV 图上画出来的**：一条高斯带 × 余弦相位调制 + fbm 星云 +
 * fbm 尘埃。它能出"像银河的带"，但结构与星系的三维形态无关——
 * 换个 seed 只是带的位置挪一挪，臂的数量、宽度、暗纹位置都不由物理决定。
 *
 * 这一版的天球是**同一个三维星系模型的视线积分**（见 [InteriorGalaxySky]）：
 * 观察者（太阳）在盘面内 8.15 kpc 处，往每个方向把发光与尘埃积一遍。
 * 于是"带的宽度""臂穿过视线的位置""暗纹在哪"全部由 [galaxy] 这一个配方决定，
 * 与 `galaxy-scene`（外部视角）共用同一颗星系。
 *
 * ## 单位
 *
 * - 长度：kpc（银河系尺度）；角度：度；
 * - 亮度：线性光，允许 > 1，最后由色调映射压回显示范围；
 * - 星点数按"基准分辨率 1600×900"给出，渲染时按实际像素数缩放。
 *
 * ## 集成约定
 *
 * 每个参数都应当能在运行时材质里表达（常数 / uniform）。集成时的降级顺序见
 * `docs/decisions/ADR-0004-interior-galaxy-sky.md`。
 */
data class SkyParameters(
    val mode: SkyMode,
    val seed: Long,

    /**
     * 整体曝光（乘在最终线性颜色上）。
     *
     * ## 为什么是 0.10 而不是 1.0
     *
     * [InteriorGalaxySky] 的视线积分给出的是**物理面亮度**（银心方向约 1.0，
     * 银极约 0.017）。这个量级适合"把星系当主体拍"的外部视角，但直接进 ACES
     * 会把整片天压到中灰——`sky-probe` 的实测：曝光 1.0 时 p50=0.023、
     * 饱和像素约 3%，天空看起来像黄昏。
     *
     * 乘 0.10 后 p50≈0.0023、p99≈0.13、只有最亮的几颗星过 1.0，
     * 符合"深空 = 大面积低亮度 + 少量高亮星"。要更亮就调这个数，别去改 [diffuseGain]
     * （那个会连带改变带与带外的对比）。
     */
    val exposure: Double = 0.10,
    // ---- 宿主星系 ----
    /**
     * 脚底下这颗星系的配方。
     *
     * 星系团模式不看它（团际空间里没有银河带），但仍要求合法，
     * 以免把"模式"和"参数合法性"绑在一起。
     */
    val galaxy: GalaxyParameters = GalaxyParameters.milkyWay(seed),

    // ---- 观察者位置 ----
    /** 观察者到银心的距离（kpc）。太阳是 8.15 kpc。 */
    val observerRadiusKpc: Double = 8.15,
    /** 观察者离盘面的高度（kpc）。0 = 正好在中面，暗纹最锐。 */
    val observerHeightKpc: Double = 0.0,

    // ---- 银盘在天球里的姿态 ----
    /** 北银极相对天球 +Y 的倾角（度）。0 = 银河带正好沿水平赤道。 */
    val poleTiltDegrees: Double = 32.0,
    /** 绕天球 +Y 的滚转（度）：决定带在天空里的走向。 */
    val poleRollDegrees: Double = 18.0,

    // ---- 弥散光（视线积分） ----
    /** 每条视线的步进次数。192 在 2048 宽母图上已看不出条带。 */
    val marchSteps: Int = 192,
    /** 弥散光整体增益（线性）。 */
    val diffuseGain: Double = 1.0,
    /**
     * 尘埃透射率下限。
     *
     * 天球视角下"暗纹"本来就是应有的结构（大暗隙 / 煤袋），所以可以比外部视角
     * （0.30）压得更暗；但也不能是纯黑——真实天空里没有 0 透射率的方向，
     * 总有前场星光与散射光。0.10 ≈ 挡住 90%，已经是最黑的暗隙。
     */
    val minimumTransmission: Double = 0.10,

    // ---- 局部尘埃团（给出大暗隙的丝状细节） ----
    /** 太阳附近 2–3 kpc 内的尘埃团个数。 */
    val localDustCloudCount: Int = 3_600,
    /** 局部尘埃团的采样半径（kpc）。 */
    val localDustHorizonKpc: Double = 2.4,

    // ---- 星点层 ----
    /** 可分辨星点数（基准 1600×900）；渲染时按像素数缩放。 */
    val starCount: Int = 260_000,
    /** 星点总增益（乘在每颗星的能量上）。 */
    val starFluxGain: Double = 2.0,
    /** 极亮星占比。1.2% 已经够"整片天有几颗耀眼的白星"。 */
    val starBrightFraction: Double = 0.012,
    /** 星色向"局部星族色"偏移的强度：0 = 全按色温随机，1 = 完全跟随弥散光颜色。 */
    val starColorTint: Double = 0.45,

    // ---- 星云 / 星团 ----
    /** HII 区个数（沿旋臂，集中在太阳附近几 kpc）。 */
    val hiiCount: Int = 420,
    /** HII 区亮度增益。 */
    val hiiGain: Double = 1.0,
    /** HII 区的采样半径（kpc）：更远的电离区在天空里太小，交给弥散层。 */
    val hiiHorizonKpc: Double = 3.0,
    /** 球状星团个数（球形分布，整片天空都能看到几颗）。 */
    val globularCount: Int = 180,

    // ---- 近邻星系 / 暗星系 ----
    /** 是否放"有实测数据"的近邻星系（M31 / M33 / 大小麦哲伦云 / M51 …）。 */
    val includeKnownGalaxies: Boolean = true,
    /** 额外补的暗星系个数（没有实测数据，旋臂条数随机）。 */
    val faintGalaxyCount: Int = 16,
    /** 星系贴片整体亮度增益。 */
    val galaxyBrightnessGain: Double = 1.0,

    // ---- 星系团 ----
    /** 成员星系个数。 */
    val clusterGalaxyCount: Int = 220,
    /**
     * 成员向"团核心方向"聚集的程度：`0` = 全天空均匀，`1` = 几乎全挤在核心附近。
     * 实测：0.55 时既有明显的核心密度，又能在背后看到零散成员，不像"一条银河"。
     */
    val clusterConcentration: Double = 0.55,
    /** 核心方向的偏移（度），决定团心在天空的哪一侧。 */
    val clusterCoreTiltDegrees: Double = 24.0,
    /** 核心弥漫光的角半径（度，按高斯 σ 折算后的全宽）。 */
    val clusterCoreGlowDegrees: Double = 18.0,
    /** 核心弥漫光强度（线性）。超过 0.10 会像"雾霾"，不是"深空"。 */
    val intraClusterGlow: Double = 0.06,

    // ---- 背景 ----
    /** 深空底色（线性）。 */
    val deepSpaceColor: LinearColor = LinearColor(0.0016, 0.0022, 0.0045),
) {
    init {
        require(marchSteps in 24..1024) { "marchSteps 必须在 24–1024（现在是 $marchSteps）" }
        require(starCount >= 0) { "starCount 不能为负" }
        require(clusterGalaxyCount in 0..5_000) { "clusterGalaxyCount 超出合理范围" }
        require(minimumTransmission in 0.0..1.0) { "minimumTransmission 必须在 0–1" }
        require(observerRadiusKpc > galaxy.armStartRadiusKpc * 0.5) {
            "观察者必须在盘里（R = $observerRadiusKpc kpc）"
        }
    }

    companion object {
        /** 星系内部视角：站在银河系盘面里抬头看。 */
        fun galaxy(seed: Long): SkyParameters = SkyParameters(mode = SkyMode.GALAXY, seed = seed)

        /**
         * 星系团视角：没有银河带，成员更多，只有很淡的团内弥漫光。
         *
         * 星点数压到 4 万：团际空间的背景星本来就只有零星几颗，
         * 铺 26 万颗会让"空"消失。
         */
        fun cluster(seed: Long): SkyParameters = SkyParameters(
            mode = SkyMode.CLUSTER,
            seed = seed,
            // 团际天空的曝光与"盘内"不同：盘内是整条银河沿视线积出来的面亮度（很大），
            // 团际只有几十颗成员 + 极淡的团内弥漫光。实测（`sky-probe --mode cluster`）：
            // 曝光 0.10 时平均亮度 0.001、对比度 0.008（像坏图）；1.0 时 0.011 / 0.076。
            exposure = 1.0,
            starCount = 40_000,
            starFluxGain = 1.4,
            localDustCloudCount = 0,
            hiiCount = 0,
            globularCount = 0,
            includeKnownGalaxies = false,
            faintGalaxyCount = 0,
            clusterGalaxyCount = 220,
            clusterConcentration = 0.55,
            clusterCoreGlowDegrees = 18.0,
            intraClusterGlow = 0.06,
        )
    }
}
