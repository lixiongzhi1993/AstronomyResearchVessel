// 移植自：E:/pico/labs/pre_dev_sky_lab/src/main/kotlin/com/spacetraveler/predev/sky/galaxy/GalaxyArmLayout.kt
// 原算法：自研（本仓库子项目 pre_dev_sky_lab），无第三方代码，见 docs/architecture/ADR-0020
// 移植日期：2026-11-15 · 改动：包名改为 com.spacetraveler.*；Vec3 → DoubleVec3（父项目已有的双精度类型）；无其它算法改动
package com.spacetraveler.galaxy

import com.spacetraveler.math.DeterministicRandom

/**
 * 一个星系的**旋臂布局**，以及这个数字的来源。
 *
 * ## 为什么要把"来源"也记下来
 *
 * 天球里会出现几十到几百个星系。如果每个都随机抽一个条数，看起来会"平均"——
 * 全是 3–4 臂，没有任何一个能让你说"这是 M51"。所以：
 *
 * - 有实测条数的（银河系 4 臂、M51 2 臂、M101 5 臂……）**照实测值**；
 * - 只有形态分类的（"絮状旋涡""椭圆"）按形态给一个**有依据的范围**；
 * - 什么数据都没有的，才随机抽，并把 `source = RANDOM` 记下来。
 *
 * 这不是为了"准"（本子项目是程序化分布，不是星表渲染），而是为了让天球里
 * 的星系**彼此不一样**：条数、强弱搭配、臂宽都不同，才像一片天空，
 * 而不是同一个星系复制几百份。
 *
 * @param majorArmCount 主旋臂条数（对数螺线，等角分布）；`0` = 没有旋臂
 * @param minorArmCount 次级旋臂条数（错开半个臂间距）
 * @param minorContrast 次级臂相对主臂的对比度
 * @param source 条数从哪来
 * @param reference 依据（星表名 / 形态分类 / "随机"）
 */
data class GalaxyArmLayout(
    val majorArmCount: Int,
    val minorArmCount: Int,
    val minorContrast: Double,
    val source: ArmCountSource,
    val reference: String,
) {
    init {
        require(majorArmCount in 0..8) { "majorArmCount 必须在 0–8（现在是 $majorArmCount）" }
        require(minorArmCount in 0..8) { "minorArmCount 必须在 0–8（现在是 $minorArmCount）" }
        require(minorContrast in 0.0..1.0) { "minorContrast 必须在 0–1" }
    }

    /** 圆周上可见的臂脊总数，供日志与指标使用。 */
    fun totalArmCount(): Int = majorArmCount + minorArmCount

    /** 一句话摘要，写进指标 md 与 findings。 */
    fun summary(): String =
        "${majorArmCount}主+${minorArmCount}次（${source.label}：$reference）"

    companion object {

        /**
         * 银河系：四臂。
         *
         * 人马-船底臂（Sagittarius–Carina）、盾牌-半人马臂（Scutum–Centaurus）为主，
         * 矩尺臂（Norma）、英仙臂（Perseus）较弱；另有一条局部的猎户臂（Orion Spur），
         * 太阳就在它附近。这里用 2 主 + 2 次（等角四臂）表示，
         * 猎户臂当作"臂间的一段羽毛"，不单独建一条臂。
         */
        fun milkyWay(): GalaxyArmLayout = GalaxyArmLayout(
            majorArmCount = 2,
            minorArmCount = 2,
            minorContrast = 0.62,
            source = ArmCountSource.CATALOGUE,
            reference = "银河系四臂：人马-船底 / 盾牌-半人马 / 矩尺 / 英仙（Reid et al. 2019）",
        )

        /**
         * 没有实测条数时，按形态随机抽一个**合理**的条数。
         *
         * 权重反映真实分布，不是均匀抽取：旋涡星系里 2 臂最常见，
         * 3–4 臂次之，5 臂以上很少（M101 这种多臂是少数）。
         * 但"很少"不等于"没有"——天球里必须真的出现几条 5 臂、6 臂，
         * 否则用户看到的还是一族"条数统一"的星系。
         */
        fun randomFor(shape: GalaxyShape, random: DeterministicRandom): GalaxyArmLayout = when (shape) {
            GalaxyShape.ELLIPTICAL ->
                GalaxyArmLayout(0, 0, 0.0, ArmCountSource.MORPHOLOGY, "椭圆星系无旋臂")

            GalaxyShape.LENTICULAR ->
                GalaxyArmLayout(0, 0, 0.0, ArmCountSource.MORPHOLOGY, "透镜星系以盘 + 核球为主，无旋臂")

            GalaxyShape.IRREGULAR ->
                GalaxyArmLayout(1, 0, 0.0, ArmCountSource.MORPHOLOGY, "不规则星系：一条棒 / 一段臂")

            GalaxyShape.GRAND_DESIGN_SPIRAL -> {
                // 大设计旋涡绝大多数是 2 臂；少数三臂（如 NGC 4254）。
                // 臂间常有 1–2 条更短、更开的小臂，不是第二条同样长的主臂。
                val major = if (random.nextDouble() < 0.82) 2 else 3
                val minor = when {
                    random.nextDouble() < 0.28 -> 0
                    random.nextDouble() < 0.62 -> 1
                    else -> 2
                }
                val contrast = if (minor == 0) 0.0 else random.nextBetween(0.22, 0.42)
                GalaxyArmLayout(major, minor, contrast, ArmCountSource.RANDOM, "大设计：$major 条主臂，臂间 $minor 条短臂")
            }

            GalaxyShape.BARRED_SPIRAL -> {
                val major = when {
                    random.nextDouble() < 0.55 -> 2
                    random.nextDouble() < 0.70 -> 3
                    else -> 4
                }
                val minor = if (random.nextDouble() < 0.72) 1 + random.nextInt(2) else 0
                val contrast = if (minor == 0) 0.0 else random.nextBetween(0.20, 0.38)
                GalaxyArmLayout(major, minor, contrast, ArmCountSource.RANDOM, "棒旋：$major 条主臂，臂间 $minor 条短臂")
            }

            GalaxyShape.MULTI_ARM_SPIRAL -> {
                val major = 3 + random.nextInt(4) // 3–6
                // 基因串把主臂 + 次臂的总数卡在 8。主臂已经占满时，小臂只补到这个上限。
                val minorRoom = (8 - major).coerceIn(1, 3)
                val minor = 1 + random.nextInt(minorRoom)
                GalaxyArmLayout(
                    major,
                    minor,
                    random.nextBetween(0.28, 0.48),
                    ArmCountSource.RANDOM,
                    "多臂旋涡：$major 条主臂 + $minor 条更短的臂",
                )
            }

            GalaxyShape.FLOCCULENT_SPIRAL -> {
                // 絮状：几条短主段，再叠更碎的臂间段，没有一条能走到盘边。
                val major = 2 + random.nextInt(2)
                val minor = 2 + random.nextInt(3)
                GalaxyArmLayout(
                    major,
                    minor,
                    random.nextBetween(0.40, 0.65),
                    ArmCountSource.RANDOM,
                    "絮状旋涡：$major 条短段 + $minor 条碎段",
                )
            }
        }
    }
}

/** 旋臂条数的来源。写进指标与文档，便于分辨"实测"与"随机"。 */
enum class ArmCountSource(val label: String) {
    /** 有观测依据（星表 / 论文 / 公认的结构描述）。 */
    CATALOGUE("实测"),

    /** 只有形态分类，按形态给一个有依据的范围。 */
    MORPHOLOGY("形态"),

    /** 没有任何数据，随机抽（并按形态约束合理范围）。 */
    RANDOM("随机"),

    /** 由星系基因串直接写出（用户手写 / 手改的条数）。 */
    GENOME("基因串"),
}

/** 星系形态大类：决定盘 / 核球 / 旋臂 / 尘埃的相对权重。 */
enum class GalaxyShape(val label: String) {
    /** 大设计旋涡（M51）：两条长而清晰的臂。 */
    GRAND_DESIGN_SPIRAL("大设计旋涡"),

    /** 多臂旋涡（M101）：4–6 条，长度不一。 */
    MULTI_ARM_SPIRAL("多臂旋涡"),

    /** 絮状旋涡（M33）：没有主导臂，一堆短而碎的臂段。 */
    FLOCCULENT_SPIRAL("絮状旋涡"),

    /** 棒旋（银河系 / NGC 1300）：棒 + 从棒端甩出的臂。 */
    BARRED_SPIRAL("棒旋"),

    /** 透镜（M104）：有盘、有核球、几乎无臂、有尘埃带。 */
    LENTICULAR("透镜"),

    /** 椭圆（M87）：没有盘、没有臂、没有尘埃。 */
    ELLIPTICAL("椭圆"),

    /** 不规则（小麦哲伦云）：没有对称结构，一条棒或一团亮斑。 */
    IRREGULAR("不规则"),
    ;

    /** 是否有盘（只有有盘的天体才画旋臂与尘埃）。 */
    fun hasDisk(): Boolean = this != ELLIPTICAL
}

/**
 * 一个带实测数据的星系（银道坐标 + 角径 + 旋臂条数）。
 *
 * @param galacticLongitudeDegrees 银经 l（度）：0 = 指向银心
 * @param galacticLatitudeDegrees 银纬 b（度）：+90 = 北银极
 * @param majorAxisDegrees 长轴角径（度）
 * @param axisRatio 短轴 / 长轴
 * @param positionAngleDegrees 位置角（度）：长轴相对银经方向的夹角
 * @param brightness 面亮度权重（相对值，不是真实星等）
 */
data class KnownGalaxy(
    val id: String,
    val displayName: String,
    val galacticLongitudeDegrees: Double,
    val galacticLatitudeDegrees: Double,
    val majorAxisDegrees: Double,
    val axisRatio: Double,
    val positionAngleDegrees: Double,
    val shape: GalaxyShape,
    val layout: GalaxyArmLayout,
    val brightness: Double,
)

/**
 * 近邻星系表。
 *
 * ## 数据来源与许可
 *
 * 条数、角径、银道坐标取自公开的星表与百科（NASA/IPAC NED、Wikipedia），
 * 只作为**量级与结构的参照**，不是逐点拟合；本子项目仍用程序化分布生成。
 * 完整引用表（URL / 作者 / 许可）见
 * `docs/findings/2026-11-08-sky-from-inside-galaxy-model.md` §「引用」。
 *
 * ## 只收 11 个的原因
 *
 * 天球上肉眼 / 小望远镜能认出结构的近邻星系本来就这么几个，铺太多反而像"星系雨"。
 * 更远的暗星系由 子项目的 `SkyGalaxyField` 按随机分布补，
 * 条数随机。
 */
object GalaxyArmCatalog {

    /** 按名字查一个已知星系（大小写不敏感）；没有则返回 `null`。 */
    fun known(id: String): KnownGalaxy? =
        knownGalaxies.firstOrNull { it.id.equals(id, ignoreCase = true) }

    /** 全部近邻星系（星表顺序，同一天球每次都一样）。 */
    val knownGalaxies: List<KnownGalaxy> = listOf(
        KnownGalaxy(
            id = "m31", displayName = "仙女座星系 M31",
            galacticLongitudeDegrees = 121.2, galacticLatitudeDegrees = -21.6,
            majorAxisDegrees = 3.17, axisRatio = 0.32, positionAngleDegrees = 35.0,
            shape = GalaxyShape.GRAND_DESIGN_SPIRAL,
            layout = GalaxyArmLayout(2, 0, 0.0, ArmCountSource.CATALOGUE, "SA(s)b：两条主臂 + 10 kpc 环"),
            brightness = 0.085,
        ),
        KnownGalaxy(
            id = "m33", displayName = "三角座星系 M33",
            galacticLongitudeDegrees = 133.6, galacticLatitudeDegrees = -31.3,
            majorAxisDegrees = 1.10, axisRatio = 0.70, positionAngleDegrees = 23.0,
            shape = GalaxyShape.FLOCCULENT_SPIRAL,
            layout = GalaxyArmLayout(4, 0, 0.0, ArmCountSource.CATALOGUE, "SA(s)cd：无主导臂，絮状碎臂"),
            brightness = 0.045,
        ),
        KnownGalaxy(
            id = "lmc", displayName = "大麦哲伦云",
            galacticLongitudeDegrees = 280.5, galacticLatitudeDegrees = -32.9,
            majorAxisDegrees = 10.75, axisRatio = 0.85, positionAngleDegrees = 170.0,
            shape = GalaxyShape.IRREGULAR,
            layout = GalaxyArmLayout(1, 0, 0.0, ArmCountSource.CATALOGUE, "SB(s)m：一根棒 + 一段臂"),
            brightness = 0.055,
        ),
        KnownGalaxy(
            id = "smc", displayName = "小麦哲伦云",
            galacticLongitudeDegrees = 302.8, galacticLatitudeDegrees = -44.3,
            majorAxisDegrees = 5.20, axisRatio = 0.60, positionAngleDegrees = 45.0,
            shape = GalaxyShape.IRREGULAR,
            layout = GalaxyArmLayout(0, 0, 0.0, ArmCountSource.CATALOGUE, "SB(s)m pec：无旋臂，只有不规则亮斑"),
            brightness = 0.035,
        ),
        KnownGalaxy(
            id = "m51", displayName = "涡状星系 M51",
            galacticLongitudeDegrees = 104.8, galacticLatitudeDegrees = 68.6,
            majorAxisDegrees = 0.19, axisRatio = 0.68, positionAngleDegrees = 163.0,
            shape = GalaxyShape.GRAND_DESIGN_SPIRAL,
            layout = GalaxyArmLayout(2, 0, 0.0, ArmCountSource.CATALOGUE, "SA(s)bc：两条大设计旋臂"),
            brightness = 0.075,
        ),
        KnownGalaxy(
            id = "m101", displayName = "风车星系 M101",
            galacticLongitudeDegrees = 102.0, galacticLatitudeDegrees = 59.8,
            majorAxisDegrees = 0.48, axisRatio = 0.95, positionAngleDegrees = 30.0,
            shape = GalaxyShape.MULTI_ARM_SPIRAL,
            layout = GalaxyArmLayout(5, 0, 0.0, ArmCountSource.CATALOGUE, "SAB(rs)cd：五条不对称臂"),
            brightness = 0.070,
        ),
        KnownGalaxy(
            id = "m81", displayName = "波德星系 M81",
            galacticLongitudeDegrees = 142.1, galacticLatitudeDegrees = 40.9,
            majorAxisDegrees = 0.45, axisRatio = 0.55, positionAngleDegrees = 157.0,
            shape = GalaxyShape.GRAND_DESIGN_SPIRAL,
            layout = GalaxyArmLayout(2, 0, 0.0, ArmCountSource.CATALOGUE, "SA(s)ab：两条主臂"),
            brightness = 0.060,
        ),
        KnownGalaxy(
            id = "m104", displayName = "草帽星系 M104",
            galacticLongitudeDegrees = 298.5, galacticLatitudeDegrees = 51.0,
            majorAxisDegrees = 0.15, axisRatio = 0.40, positionAngleDegrees = 90.0,
            shape = GalaxyShape.LENTICULAR,
            layout = GalaxyArmLayout(0, 0, 0.0, ArmCountSource.CATALOGUE, "SA(s)a：几乎无臂，一条尘埃带"),
            brightness = 0.075,
        ),
        KnownGalaxy(
            id = "m87", displayName = "室女 A / M87",
            galacticLongitudeDegrees = 283.8, galacticLatitudeDegrees = 74.5,
            majorAxisDegrees = 0.12, axisRatio = 0.90, positionAngleDegrees = 155.0,
            shape = GalaxyShape.ELLIPTICAL,
            layout = GalaxyArmLayout(0, 0, 0.0, ArmCountSource.CATALOGUE, "E0：巨型椭圆，无盘无臂"),
            brightness = 0.080,
        ),
        KnownGalaxy(
            id = "cenA", displayName = "半人马 A",
            galacticLongitudeDegrees = 309.5, galacticLatitudeDegrees = 19.4,
            majorAxisDegrees = 0.42, axisRatio = 0.60, positionAngleDegrees = 35.0,
            shape = GalaxyShape.LENTICULAR,
            layout = GalaxyArmLayout(0, 0, 0.0, ArmCountSource.CATALOGUE, "S0 pec：透镜本体 + 一条横贯的尘埃带"),
            brightness = 0.090,
        ),
        KnownGalaxy(
            id = "m83", displayName = "南风车星系 M83",
            galacticLongitudeDegrees = 314.6, galacticLatitudeDegrees = 31.9,
            majorAxisDegrees = 0.21, axisRatio = 0.75, positionAngleDegrees = 113.0,
            shape = GalaxyShape.BARRED_SPIRAL,
            layout = GalaxyArmLayout(2, 0, 0.0, ArmCountSource.CATALOGUE, "SAB(s)c：两条主臂 + 短棒"),
            brightness = 0.065,
        ),
    )
}
