// 移植自：E:/pico/labs/pre_dev_sky_lab/src/main/kotlin/com/spacetraveler/predev/sky/galaxy/GalaxyStructure.kt
// 原算法：自研（本仓库子项目 pre_dev_sky_lab），无第三方代码，见 docs/architecture/ADR-0020
// 移植日期：2026-11-15 · 改动：包名改为 com.spacetraveler.*；Vec3 → DoubleVec3（父项目已有的双精度类型）；无其它算法改动
package com.spacetraveler.galaxy

import com.spacetraveler.math.DeterministicRandom

/**
 * 一个星系**除主旋臂之外**的宏观结构。
 *
 * ## 为什么要把这些结构单独建模
 *
 * 早先的模型只有"盘 + 棒 + 核球 + 主/次旋臂 + 尘埃"。这足以画出银河系一类的
 * 棒旋，但天球里几十颗星系会因此看起来像同一个星系换 seed：都有臂，都没有环、
 * 没有棒端亮结、没有臂刺、没有 m=1 不对称。
 *
 * 真实星系恰恰靠这些**二级结构**互相区分（Buta 2013 的形态学综述里把它们
 * 统称为 "secular evolution 的痕迹"）：
 *
 * | 结构 | 观测事实 | 本文件对应的类 |
 * | --- | --- | --- |
 * | 环 / 伪环 | 内环 + 伪环约 35–50%（样本相关），外环约 10–16%，核环约 20% | [RingFeature] |
 * | 臂刺 / 羽毛 / 分支 | 与主臂成 30–50°，常串着 HII 区；有清晰尘埃主带的星系里出现率可达 83% | [ArmBranchFeature] |
 * | m=1 不对称 | 约 30% 的旋涡星系 A1 ≥ 0.1，M101 可达 0.3 | [LopsidednessFeature] |
 * | 外盘增厚（flare） | HI 盘标高从中心几百 pc 增到外缘 1–2 kpc | [DiskFlareFeature] |
 * | 盒状 / 花生状核球 | 银河系核球是棒的内禀三维部分，近端视呈 boxy/peanut | [BoxyBulgeFeature] |
 * | 棒端亮结（ansae） | 早型棒旋中约 40% 有，多为年老星族，也有星暴型 | [AnsaeFeature] |
 * | 核星团 / 活动核 | 几乎所有大星系中心都有致密核星团；部分有 AGN | [NuclearClusterFeature] |
 * | 巨 HII 区链 | 沿臂成串的巨 HII 复合体（30 Dor 量级） | [HiiChainFeature] |
 * | 潮汐尾 / 桥 / 壳层 | 椭圆星系约 17%（Malin & Carter 1983）有壳层；并合系统有长尾 | [TidalTailFeature] |
 *
 * ## 为什么用 sealed interface，而不是一个"万能参数数据类"
 *
 * 环要半径 / 宽度 / 轴比 / 断裂谐波，臂刺要条数 / 螺距 / 径向窗口，核星团只要一个
 * 半径。硬塞进一个类会得到一半字段对一半类型无意义的对象，模型里再靠 `kind`
 * 猜哪些字段有效——那正是"新增一种结构要改五个地方"的来源。
 *
 * 代价是每加一种结构多一个 data class；但这正好把改动限制在**新文件 + 模型里一个 when 分支**。
 *
 * ## 单位与坐标系
 *
 * - 长度：kpc；角度：度（渲染时换弧度）。
 * - 盘面为 XZ 平面，+Y 为盘面法线，方位角 `θ = atan2(z, x)`。
 * - `positionAngleDegrees` / `phaseDegrees` 一律是盘面内相对 +X 轴的方位角。
 *
 * @see GalaxyStructureFactory 按星表或 seed 生成一组结构
 */
enum class GalaxyFeatureKind(val label: String) {
    /** 核环：最小、最靠近中心，常是星暴环。 */
    NUCLEAR_RING("核环"),

    /** 内环 / 内伪环：包住棒的中等尺度环。 */
    INNER_RING("内环 / 伪环"),

    /** 外环 / 外伪环：棒外约 2 倍棒长，面亮度低。 */
    OUTER_RING("外环 / 伪环"),

    /** 臂刺 / 羽毛 / 分叉：主臂上甩出的短支。 */
    ARM_BRANCH("臂刺 / 羽毛"),

    /** m=1 盘不对称（单臂主导、核偏移）。 */
    LOPSIDEDNESS("m=1 不对称"),

    /** 外盘标高随半径增大。 */
    DISK_FLARE("外盘增厚"),

    /** 盒状 / 花生状（X 形）核球。 */
    BOXY_BULGE("盒状 / 花生状核球"),

    /** 棒两端的亮结。 */
    ANSAE("棒端亮结"),

    /** 致密核星团或活动星系核点源。 */
    NUCLEAR_CLUSTER("核星团 / 活动核"),

    /** 沿旋臂成串的巨 HII 区。 */
    HII_CHAIN("巨 HII 区链"),

    /** 潮汐尾 / 桥 / 壳层。 */
    TIDAL_TAIL("潮汐尾 / 壳层"),
}

/** 这条结构从哪来：该星系自己的观测记录，还是按形态约束 + 观测频率随机抽的。 */
enum class GalaxyFeatureSource(val label: String) {
    /** 有该星系自己的观测记录（星表 / 论文 / 公认结构描述）。 */
    CATALOGUE("实测"),

    /** 没有该星系的数据，按观测频率随机抽（并受形态约束）。 */
    RANDOM("随机"),

    /** 由星系基因串直接指定（用户手写 / 手改的结构）。 */
    GENOME("基因串"),
}

/** 一条宏观结构。所有子类型都带"叫什么变体 / 从哪来 / 依据是什么"。 */
sealed interface GalaxyFeature {
    /** 结构类别，用于统计与文档。 */
    val kind: GalaxyFeatureKind

    /** 这一条具体是哪种科学构造，例如 "R1' 外伪环"、"羽状臂刺"、"花生状核球"。 */
    val variant: String

    /** 来源档位。 */
    val source: GalaxyFeatureSource

    /** 观测依据（星表 / 论文 / 出现率），写进指标 md 便于追溯。 */
    val reference: String
}

/**
 * 环 / 伪环。
 *
 * ## 科学构造
 *
 * - `harmonic = 0`：闭合环（R）；
 * - `harmonic = 1`：断成两段弧的伪环（R'）；
 * - `harmonic = 2..3`：更碎的弧，用于"多段伪环"。
 *
 * `axisRatio < 1` 表示环是椭圆的。R1 族的长轴**垂直于棒**，R2 族**平行于棒**，
 * 由 [GalaxyStructureFactory] 写进 `positionAngleDegrees`。
 *
 * @param radiusKpc 环的（长轴）半径
 * @param widthKpc 环的径向半宽（高斯 FWHM 量级）
 * @param axisRatio 短轴 / 长轴，1 = 正圆
 * @param positionAngleDegrees 长轴方位角
 * @param harmonic 方位向断裂谐波；0 = 闭合
 * @param youngStarShare 环里年轻星占比（核环 / 内环多为星暴环，取 0.35–0.65）
 * @param strength 相对强度（0–1）
 */
data class RingFeature(
    override val kind: GalaxyFeatureKind,
    val radiusKpc: Double,
    val widthKpc: Double,
    val axisRatio: Double = 1.0,
    val positionAngleDegrees: Double = 0.0,
    val harmonic: Int = 0,
    val youngStarShare: Double = 0.35,
    val strength: Double = 0.6,
    override val variant: String,
    override val source: GalaxyFeatureSource,
    override val reference: String,
) : GalaxyFeature {
    init {
        require(
            kind == GalaxyFeatureKind.NUCLEAR_RING ||
                kind == GalaxyFeatureKind.INNER_RING ||
                kind == GalaxyFeatureKind.OUTER_RING,
        ) { "RingFeature 的 kind 必须是三种环之一，现在是 $kind" }
        require(radiusKpc > 0.0) { "环半径必须 > 0" }
        require(widthKpc > 0.0) { "环宽必须 > 0" }
        require(axisRatio in 0.35..1.0) { "环轴比必须在 0.35–1（现在是 $axisRatio）" }
        require(harmonic in 0..4) { "环断裂谐波必须在 0–4（现在是 $harmonic）" }
        require(youngStarShare in 0.0..1.0) { "youngStarShare 必须在 0–1" }
        require(strength in 0.0..1.5) { "环强度必须在 0–1.5" }
    }
}

/**
 * 臂刺 / 羽毛 / 分叉。
 *
 * 观测上它们从尘带下游长出：与主臂夹角约 30–50°，长度只占臂间距的一部分，
 * 成团，常串着 HII 区（La Vigne et al. 2006）。不是绕中心等分的一族螺线。
 *
 * 两条画法，按 [count] 分开：
 * - `count <= 2`：一段自己的短对数螺线（猎户臂、3 kpc 臂）。[pitchDegrees] 是这段臂自己的螺距，
 *   [phaseOffsetDegrees] 把它放进主臂之间。
 * - `count >= 3`：沿主臂尘带撒开的局部短羽。[pitchDegrees] 是短羽相对主臂外向切线的张角，
 *   不是一条独立螺线的螺距。径向窗口只决定它们出现在哪一段半径。
 *
 * @param count 短羽条数，或短螺线段的条数（1–2）
 * @param startRadiusKpc 出现的内半径
 * @param endRadiusKpc 出现的外半径
 * @param pitchDegrees 短羽张角，或短螺线段自己的螺距（度）
 * @param phaseOffsetDegrees 短段相对主臂的方位，或短羽沿臂的错位种子
 * @param widthKpc 横向半宽
 * @param strength 相对强度
 */
data class ArmBranchFeature(
    val count: Int,
    val startRadiusKpc: Double,
    val endRadiusKpc: Double,
    val pitchDegrees: Double,
    val phaseOffsetDegrees: Double,
    val widthKpc: Double,
    val strength: Double = 0.6,
    override val variant: String,
    override val source: GalaxyFeatureSource,
    override val reference: String,
) : GalaxyFeature {
    override val kind: GalaxyFeatureKind get() = GalaxyFeatureKind.ARM_BRANCH

    init {
        require(count in 1..16) { "分支条数必须在 1–16（现在是 $count）" }
        require(startRadiusKpc > 0.0) { "分支起始半径必须 > 0" }
        require(endRadiusKpc > startRadiusKpc) { "分支结束半径必须大于起始半径" }
        require(pitchDegrees in 5.0..70.0) { "分支螺距必须在 5–70°" }
        require(widthKpc > 0.0) { "分支宽度必须 > 0" }
        require(strength in 0.0..1.5) { "分支强度必须在 0–1.5" }
    }
}

/**
 * m=1 盘不对称（lopsidedness）。
 *
 * 观测上约 30% 的旋涡星系在 1.5–2.5 个盘标长处的 A1 ≥ 0.1；M101 可达 0.3。
 * 模型里把盘密度乘 `1 + A1 · (R/Rd)^growth · cos(θ − phase)`，所以外盘比内盘更不对称，
 * 与观测"lopsidedness 随半径增强"一致。
 *
 * @param amplitude A1（0.05–0.35）
 * @param phaseDegrees 更亮的一侧指向
 * @param radialGrowth 随半径增长的幂次（1.0 = 线性，2.0 = 强烈外盘主导）
 */
data class LopsidednessFeature(
    val amplitude: Double,
    val phaseDegrees: Double,
    val radialGrowth: Double = 1.6,
    override val variant: String,
    override val source: GalaxyFeatureSource,
    override val reference: String,
) : GalaxyFeature {
    override val kind: GalaxyFeatureKind get() = GalaxyFeatureKind.LOPSIDEDNESS

    init {
        require(amplitude in 0.02..0.60) { "A1 必须在 0.02–0.60（现在是 $amplitude）" }
        require(radialGrowth in 0.5..3.0) { "radialGrowth 必须在 0.5–3.0" }
    }
}

/**
 * 外盘增厚（flare）。
 *
 * HI 观测显示盘标高从中心几百 pc 线性或指数增到外缘 1–2 kpc
 * （Patra 2020 的 7 个近邻旋涡样本）。模型里把薄盘标高乘
 * `1 + strength · (R/Rdisk)^1.5`。
 *
 * @param strength 0 = 不增厚；0.3–0.8 是观测量级
 */
data class DiskFlareFeature(
    val strength: Double,
    override val variant: String,
    override val source: GalaxyFeatureSource,
    override val reference: String,
) : GalaxyFeature {
    override val kind: GalaxyFeatureKind get() = GalaxyFeatureKind.DISK_FLARE

    init {
        require(strength in 0.0..1.5) { "flare 强度必须在 0–1.5" }
    }
}

/**
 * 盒状 / 花生状（boxy / peanut）核球。
 *
 * 银河系核球就是棒的内禀三维部分：近端视时呈 boxy，侧视时呈 X 形/花生形。
 * 模型里用两件事表示：
 * 1. [exponent] > 2：等相线从椭球变成超椭圆（盒状）；
 * 2. [peanutAmplitude] > 0：沿棒方向把核球拉厚（花生形）。
 *
 * @param exponent 超椭圆指数（2 = 普通椭球，2.6–3.6 = 盒状）
 * @param peanutAmplitude 棒端方向额外厚度（0–0.6）
 */
data class BoxyBulgeFeature(
    val exponent: Double = 3.0,
    val peanutAmplitude: Double = 0.35,
    val strength: Double = 1.0,
    override val variant: String,
    override val source: GalaxyFeatureSource,
    override val reference: String,
) : GalaxyFeature {
    override val kind: GalaxyFeatureKind get() = GalaxyFeatureKind.BOXY_BULGE

    init {
        require(exponent in 2.0..6.0) { "超椭圆指数必须在 2–6（现在是 $exponent）" }
        require(peanutAmplitude in 0.0..0.8) { "peanutAmplitude 必须在 0–0.8" }
    }
}

/**
 * 棒端亮结（ansae）。
 *
 * 观测上约 40% 的早型棒旋有 ansae；多数是年老星族（与棒同色），少数是蓝色星暴结。
 * 形状分三种，对应 Buta 2013 里能分开的棒端：圆结、沿棒的短线、棒端外的一段弧。
 * 变体名必须和 [shape] 一致，不能只改名字、几何仍是同一个圆高斯。
 *
 * @param widthKpc 亮结的特征尺度（0.2–0.6 kpc）
 * @param starForming 是否用蓝色年轻星族（NGC 4151 一类）
 * @param shape 圆结 / 线状 / 弧状
 */
data class AnsaeFeature(
    val widthKpc: Double = 0.4,
    val starForming: Boolean = false,
    val strength: Double = 0.8,
    val shape: AnsaeShape = AnsaeShape.KNOT,
    override val variant: String,
    override val source: GalaxyFeatureSource,
    override val reference: String,
) : GalaxyFeature {
    override val kind: GalaxyFeatureKind get() = GalaxyFeatureKind.ANSAE

    init {
        require(widthKpc > 0.0) { "ansae 宽度必须 > 0" }
        require(strength in 0.0..1.5) { "ansae 强度必须在 0–1.5" }
    }
}

/** 棒端亮结的形状。圆结、沿棒短线、棒端外弧是三种不同的等光轮廓。 */
enum class AnsaeShape {
    /** 棒端一个近圆的亮结。 */
    KNOT,

    /** 沿棒方向拉长的短线，横向上更窄。 */
    STREAK,

    /** 贴在棒端外侧的一段弧，不是整圈环。 */
    ARC,
}

/**
 * 致密核星团 / 活动星系核点源。
 *
 * 几乎所有大星系中心都有核星团（有效半径几 pc 到几十 pc）；这里为了可见性
 * 放大到 0.05–0.2 kpc，并在 [activeNucleus] 时叠一个更小更蓝的点源。
 *
 * @param radiusKpc 核星团有效半径（艺术放大，不是真值）
 * @param activeNucleus 是否加 AGN 点源
 */
data class NuclearClusterFeature(
    val radiusKpc: Double = 0.12,
    val activeNucleus: Boolean = false,
    val strength: Double = 1.0,
    override val variant: String,
    override val source: GalaxyFeatureSource,
    override val reference: String,
) : GalaxyFeature {
    override val kind: GalaxyFeatureKind get() = GalaxyFeatureKind.NUCLEAR_CLUSTER

    init {
        require(radiusKpc > 0.0) { "核星团半径必须 > 0" }
    }
}

/**
 * 沿旋臂成串的巨 HII 区（"beads on a string"）。
 *
 * 观测上 HII 区不是均匀撒在臂上，而是聚成复合体（30 Dor、M51 的亮结）。
 * 模型里用沿半径的周期权重让采样器**成串**接受 HII 区；它只影响离散天体层，
 * 不改连续密度，所以不会把弥散光改成一条亮链。
 *
 * @param startRadiusKpc 链条起始半径
 * @param endRadiusKpc 链条结束半径
 * @param beadCount 链上的结数
 * @param concentration 0 = 均匀，1 = 强烈成串
 */
data class HiiChainFeature(
    val startRadiusKpc: Double,
    val endRadiusKpc: Double,
    val beadCount: Int,
    val concentration: Double = 0.7,
    val strength: Double = 0.7,
    override val variant: String,
    override val source: GalaxyFeatureSource,
    override val reference: String,
) : GalaxyFeature {
    override val kind: GalaxyFeatureKind get() = GalaxyFeatureKind.HII_CHAIN

    init {
        require(startRadiusKpc > 0.0) { "HII 链起始半径必须 > 0" }
        require(endRadiusKpc > startRadiusKpc) { "HII 链结束半径必须大于起始半径" }
        require(beadCount in 2..40) { "HII 链结数必须在 2–40" }
        require(concentration in 0.0..1.0) { "concentration 必须在 0–1" }
    }
}

/**
 * 潮汐尾 / 潮汐桥 / 壳层。
 *
 * 椭圆星系约 17% 有壳层（Malin & Carter 1983），并合系统可以有长尾
 * （Toomre & Toomre 1972）。两种几何不能共用一条螺线：
 * - [interleavedArc] 为假：一条拖尾螺线，宽度沿程变粗，亮度有团块；
 * - 为真：分立半径上的同心弧，外缘更锐，相邻壳层相位差 180°（交错壳层）。
 *
 * @param count 尾巴条数，或壳层条数（1–2）
 * @param startRadiusKpc 从盘缘附近开始
 * @param lengthKpc 尾巴沿径向的长度；壳层时是最内与最外壳之间的跨度
 * @param widthKpc 尾巴横向宽度，或壳层的径向厚度
 * @param phaseDegrees 第一条的方位
 * @param pitchDegrees 尾巴卷曲程度（20–40°）；壳层不使用
 * @param interleavedArc 真 = 同心壳层弧，假 = 潮汐尾
 */
data class TidalTailFeature(
    val count: Int = 1,
    val startRadiusKpc: Double,
    val lengthKpc: Double,
    val widthKpc: Double,
    val phaseDegrees: Double,
    val pitchDegrees: Double = 28.0,
    val strength: Double = 0.6,
    val interleavedArc: Boolean = false,
    override val variant: String,
    override val source: GalaxyFeatureSource,
    override val reference: String,
) : GalaxyFeature {
    override val kind: GalaxyFeatureKind get() = GalaxyFeatureKind.TIDAL_TAIL

    init {
        require(count in 1..2) { "潮汐尾条数必须在 1–2" }
        require(startRadiusKpc > 0.0) { "潮汐尾起始半径必须 > 0" }
        require(lengthKpc > 0.0) { "潮汐尾长度必须 > 0" }
        require(widthKpc > 0.0) { "潮汐尾宽度必须 > 0" }
        require(pitchDegrees in 5.0..60.0) { "潮汐尾螺距必须在 5–60°" }
    }
}

/**
 * 按**星表**或**seed**生成一组宏观结构。
 *
 * ## 两种来源，一条边界
 *
 * | 星系 | 结构怎么来 |
 * | --- | --- |
 * | 银河系 / M31 / M51 ……（有完整资料） | `catalogue()` 里逐条写死，seed 只决定星点与尘埃 |
 * | 只有形态分类 / 什么都没有的 | `randomFor()` 按观测频率抽，seed 决定抽到哪些、哪种变体 |
 *
 * 这正是"有资料按资料，没资料按 seed 随机"的分界。随机不是均匀撒：
 * 每种结构的出现概率来自观测频率（见 [randomFor] 的注释），且受形态约束——
 * 椭圆星系不会长出旋臂分支，絮状星系很少有大设计式的长分支。
 */
object GalaxyStructureFactory {

    /** 环在盘内允许的最大半径比例：超过它环会跑到盘外的暗处，看起来像悬浮的光圈。 */
    private const val MAX_RING_RADIUS_FRACTION = 0.94

    /** 随机结构最多几条：再多会把星系画成"堆满配件的圣诞树"。 */
    private const val MAX_RANDOM_FEATURES = 4

    /**
     * 有观测记录的星系的结构表。
     *
     * @param id 与 [GalaxyArmCatalog] 的 `id` 一致（大小写不敏感）
     * @param diskRadiusKpc 该配方最终的盘半径（环 / 尾的绝对半径按它折算）
     * @param barHalfLengthKpc 棒半长（环与棒端的位置关系按它折算）
     * @param barAngleDegrees 棒方位角（R1 长轴垂直于棒，R2 平行于棒）
     * @return 该星系的结构；没有记录时返回空表（调用方应退回随机）
     */
    fun catalogue(
        id: String,
        diskRadiusKpc: Double,
        barHalfLengthKpc: Double,
        barAngleDegrees: Double,
    ): List<GalaxyFeature> = when (id.lowercase()) {
        "milkyway" -> milkyWay(diskRadiusKpc, barHalfLengthKpc)
        "m31" -> listOf(
            RingFeature(
                kind = GalaxyFeatureKind.INNER_RING,
                radiusKpc = diskRadiusKpc * 0.62,
                widthKpc = diskRadiusKpc * 0.07,
                axisRatio = 0.86,
                positionAngleDegrees = barAngleDegrees + 90.0,
                harmonic = 1,
                youngStarShare = 0.28,
                strength = 0.55,
                variant = "10 kpc 环（断裂）",
                source = GalaxyFeatureSource.CATALOGUE,
                reference = "M31 的 10 kpc 星暴环（Spitzer 24 μm；Gordon et al. 2006）",
            ),
            RingFeature(
                kind = GalaxyFeatureKind.NUCLEAR_RING,
                radiusKpc = diskRadiusKpc * 0.05,
                widthKpc = diskRadiusKpc * 0.012,
                axisRatio = 0.9,
                harmonic = 0,
                youngStarShare = 0.45,
                strength = 0.65,
                variant = "核环",
                source = GalaxyFeatureSource.CATALOGUE,
                reference = "M31 核区恒星形成环（Spitzer/IRAC）",
            ),
            DiskFlareFeature(
                strength = 0.35,
                variant = "外盘增厚",
                source = GalaxyFeatureSource.CATALOGUE,
                reference = "M31 外盘翘曲与增厚（HI 观测综述）",
            ),
        )

        "m33" -> listOf(
            HiiChainFeature(
                startRadiusKpc = diskRadiusKpc * 0.28,
                endRadiusKpc = diskRadiusKpc * 0.88,
                beadCount = 10,
                concentration = 0.55,
                variant = "沿臂串珠状 HII 区",
                source = GalaxyFeatureSource.CATALOGUE,
                reference = "M33 的巨 HII 区复合体（NGC 604 一类）",
            ),
            DiskFlareFeature(
                strength = 0.55,
                variant = "外盘增厚（絮状盘）",
                source = GalaxyFeatureSource.CATALOGUE,
                reference = "M33 外盘翘曲 / 增厚（HI 观测）",
            ),
            ArmBranchFeature(
                count = 6,
                startRadiusKpc = diskRadiusKpc * 0.40,
                endRadiusKpc = diskRadiusKpc * 0.78,
                pitchDegrees = 40.0,
                phaseOffsetDegrees = 20.0,
                widthKpc = diskRadiusKpc * 0.025,
                strength = 0.35,
                variant = "短臂刺（絮状）",
                source = GalaxyFeatureSource.CATALOGUE,
                reference = "M33 无主导臂、多短臂段（de Vaucouleurs 分类）",
            ),
        )

        "lmc" -> listOf(
            HiiChainFeature(
                startRadiusKpc = diskRadiusKpc * 0.18,
                endRadiusKpc = diskRadiusKpc * 0.85,
                beadCount = 6,
                concentration = 0.75,
                variant = "巨 HII 复合体（30 Dor 量级）",
                source = GalaxyFeatureSource.CATALOGUE,
                reference = "LMC 的 30 Doradus 复合体",
            ),
            LopsidednessFeature(
                amplitude = 0.22,
                phaseDegrees = 0.0,
                radialGrowth = 1.2,
                variant = "m=1 不对称（棒与臂偏在一侧）",
                source = GalaxyFeatureSource.CATALOGUE,
                reference = "LMC 的棒与偏心盘（HI / 星表）",
            ),
        )

        "smc" -> listOf(
            LopsidednessFeature(
                amplitude = 0.30,
                phaseDegrees = 0.0,
                radialGrowth = 1.0,
                variant = "强 m=1 不对称",
                source = GalaxyFeatureSource.CATALOGUE,
                reference = "SMC 的不规则、拉长形态（星表）",
            ),
            TidalTailFeature(
                count = 1,
                startRadiusKpc = diskRadiusKpc * 0.85,
                lengthKpc = diskRadiusKpc * 0.45,
                widthKpc = diskRadiusKpc * 0.07,
                phaseDegrees = 20.0,
                pitchDegrees = 30.0,
                strength = 0.45,
                variant = "潮汐桥 / 尾（麦哲伦桥）",
                source = GalaxyFeatureSource.CATALOGUE,
                reference = "麦哲伦桥 / 麦哲伦流（HI 观测）",
            ),
        )

        "m51" -> listOf(
            ArmBranchFeature(
                count = 9,
                startRadiusKpc = diskRadiusKpc * 0.42,
                endRadiusKpc = diskRadiusKpc * 0.88,
                pitchDegrees = 38.0,
                phaseOffsetDegrees = 12.0,
                widthKpc = diskRadiusKpc * 0.018,
                strength = 0.80,
                variant = "羽状臂刺（spur，30–50°）",
                source = GalaxyFeatureSource.CATALOGUE,
                reference = "M51 的 spurs / feathers（La Vigne et al. 2006；HST/Spitzer）",
            ),
            HiiChainFeature(
                startRadiusKpc = diskRadiusKpc * 0.30,
                endRadiusKpc = diskRadiusKpc * 0.90,
                beadCount = 14,
                concentration = 0.70,
                variant = "沿臂串珠状 HII 区",
                source = GalaxyFeatureSource.CATALOGUE,
                reference = "M51 的 HII 区沿臂刺分布（La Vigne et al. 2006）",
            ),
            TidalTailFeature(
                count = 1,
                startRadiusKpc = diskRadiusKpc * 0.95,
                lengthKpc = diskRadiusKpc * 0.55,
                widthKpc = diskRadiusKpc * 0.06,
                phaseDegrees = 200.0,
                pitchDegrees = 32.0,
                strength = 0.35,
                variant = "与 NGC 5195 的潮汐桥 / 尾",
                source = GalaxyFeatureSource.CATALOGUE,
                reference = "M51–NGC 5195 相互作用（Toomre & Toomre 1972）",
            ),
        )

        "m101" -> listOf(
            LopsidednessFeature(
                amplitude = 0.26,
                phaseDegrees = 0.0,
                radialGrowth = 1.8,
                variant = "强 m=1 不对称（A1≈0.26）",
                source = GalaxyFeatureSource.CATALOGUE,
                reference = "M101 的强 lopsidedness（Jog & Combes 2009；A1 可达 0.3）",
            ),
            ArmBranchFeature(
                count = 10,
                startRadiusKpc = diskRadiusKpc * 0.38,
                endRadiusKpc = diskRadiusKpc * 0.90,
                pitchDegrees = 36.0,
                phaseOffsetDegrees = 24.0,
                widthKpc = diskRadiusKpc * 0.02,
                strength = 0.62,
                variant = "臂刺 / 分叉（多臂不对称）",
                source = GalaxyFeatureSource.CATALOGUE,
                reference = "M101 的多条不对称臂与臂刺（HST/Spitzer 图像）",
            ),
            HiiChainFeature(
                startRadiusKpc = diskRadiusKpc * 0.30,
                endRadiusKpc = diskRadiusKpc * 0.92,
                beadCount = 12,
                concentration = 0.60,
                variant = "巨 HII 区链",
                source = GalaxyFeatureSource.CATALOGUE,
                reference = "M101 的巨 HII 区（NGC 5461/5462/5471 一类）",
            ),
        )

        "m81" -> listOf(
            ArmBranchFeature(
                count = 7,
                startRadiusKpc = diskRadiusKpc * 0.42,
                endRadiusKpc = diskRadiusKpc * 0.85,
                pitchDegrees = 34.0,
                phaseOffsetDegrees = 18.0,
                widthKpc = diskRadiusKpc * 0.02,
                strength = 0.55,
                variant = "臂刺 / 羽毛",
                source = GalaxyFeatureSource.CATALOGUE,
                reference = "M81 的尘埃羽状结构（HST）",
            ),
            DiskFlareFeature(
                strength = 0.40,
                variant = "外盘增厚 / 翘曲",
                source = GalaxyFeatureSource.CATALOGUE,
                reference = "M81 外盘 HI 翘曲（观测）",
            ),
        )

        "m104" -> listOf(
            RingFeature(
                kind = GalaxyFeatureKind.INNER_RING,
                radiusKpc = diskRadiusKpc * 0.52,
                widthKpc = diskRadiusKpc * 0.05,
                axisRatio = 0.80,
                positionAngleDegrees = barAngleDegrees,
                harmonic = 0,
                youngStarShare = 0.06,
                strength = 0.55,
                variant = "内盘环 + 显著尘埃带",
                source = GalaxyFeatureSource.CATALOGUE,
                reference = "M104 的内盘 / 尘埃环（Sombrero；HST/Spitzer）",
            ),
            NuclearClusterFeature(
                radiusKpc = 0.14,
                activeNucleus = false,
                variant = "致密核星团",
                source = GalaxyFeatureSource.CATALOGUE,
                reference = "M104 的核星团（HST 测光）",
            ),
        )

        "m87" -> listOf(
            BoxyBulgeFeature(
                exponent = 3.2,
                peanutAmplitude = 0.0,
                variant = "盒状核球（巨型椭圆）",
                source = GalaxyFeatureSource.CATALOGUE,
                reference = "M87 的盒状等相线（椭圆星系测光）",
            ),
            NuclearClusterFeature(
                radiusKpc = 0.10,
                activeNucleus = true,
                variant = "活动核（AGN 点源）",
                source = GalaxyFeatureSource.CATALOGUE,
                reference = "M87 的射电喷流与活动核（HST/VLA）",
            ),
        )

        "cena" -> listOf(
            TidalTailFeature(
                count = 2,
                startRadiusKpc = diskRadiusKpc * 0.90,
                lengthKpc = diskRadiusKpc * 0.50,
                widthKpc = diskRadiusKpc * 0.10,
                phaseDegrees = 35.0,
                pitchDegrees = 24.0,
                strength = 0.45,
                interleavedArc = true,
                variant = "壳层 / 波纹（并合遗迹）",
                source = GalaxyFeatureSource.CATALOGUE,
                reference = "Cen A 的壳层与潮汐结构（Malin & Carter 1983 一类）",
            ),
            RingFeature(
                kind = GalaxyFeatureKind.INNER_RING,
                radiusKpc = diskRadiusKpc * 0.45,
                widthKpc = diskRadiusKpc * 0.05,
                axisRatio = 0.70,
                positionAngleDegrees = barAngleDegrees,
                harmonic = 0,
                youngStarShare = 0.05,
                strength = 0.50,
                variant = "横贯尘埃带（透镜本体）",
                source = GalaxyFeatureSource.CATALOGUE,
                reference = "Cen A 的横贯尘埃带（HST）",
            ),
        )

        "m83" -> listOf(
            RingFeature(
                kind = GalaxyFeatureKind.NUCLEAR_RING,
                radiusKpc = diskRadiusKpc * 0.07,
                widthKpc = diskRadiusKpc * 0.02,
                axisRatio = 0.85,
                harmonic = 0,
                youngStarShare = 0.62,
                strength = 0.75,
                variant = "核环（星暴环）",
                source = GalaxyFeatureSource.CATALOGUE,
                reference = "M83 的核区星暴环（HST/Spitzer）",
            ),
            ArmBranchFeature(
                count = 8,
                startRadiusKpc = diskRadiusKpc * 0.40,
                endRadiusKpc = diskRadiusKpc * 0.88,
                pitchDegrees = 36.0,
                phaseOffsetDegrees = 16.0,
                widthKpc = diskRadiusKpc * 0.02,
                strength = 0.60,
                variant = "臂刺（沿两条主臂）",
                source = GalaxyFeatureSource.CATALOGUE,
                reference = "M83 的臂刺与 HII 链（HST）",
            ),
        )

        else -> emptyList()
    }

    /**
     * 银河系的结构：每条都能指到观测。
     *
     * 注意旋臂条数不在这里——它属于 [GalaxyArmLayout]（四臂，条数不随机）。
     */
    private fun milkyWay(diskRadiusKpc: Double, barHalfLengthKpc: Double): List<GalaxyFeature> = listOf(
        BoxyBulgeFeature(
            exponent = 2.9,
            peanutAmplitude = 0.38,
            variant = "花生状（X 形）核球",
            source = GalaxyFeatureSource.CATALOGUE,
            reference = "银河系 box/peanut bulge（Wegg & Gerhard 2013；RAA 2020 综述）",
        ),
        ArmBranchFeature(
            count = 1,
            startRadiusKpc = diskRadiusKpc * 0.50,
            endRadiusKpc = diskRadiusKpc * 0.72,
            pitchDegrees = 20.0,
            phaseOffsetDegrees = 35.0,
            widthKpc = diskRadiusKpc * 0.03,
            strength = 0.55,
            variant = "猎户臂（Local Arm / 臂刺）",
            source = GalaxyFeatureSource.CATALOGUE,
            reference = "太阳附近的 Orion Spur / Local Arm（Reid et al. 2019；NASA/Spitzer）",
        ),
        ArmBranchFeature(
            count = 1,
            startRadiusKpc = diskRadiusKpc * 0.17,
            endRadiusKpc = diskRadiusKpc * 0.30,
            pitchDegrees = 26.0,
            phaseOffsetDegrees = 150.0,
            widthKpc = diskRadiusKpc * 0.025,
            strength = 0.45,
            variant = "3 kpc 臂（瞬变流，存在争议）",
            source = GalaxyFeatureSource.CATALOGUE,
            reference = "3 kpc arm 更像瞬变流而非稳定臂（A&A 2026；RAA 2020）",
        ),
        DiskFlareFeature(
            strength = 0.50,
            variant = "外盘增厚（HI 盘 flare）",
            source = GalaxyFeatureSource.CATALOGUE,
            reference = "HI 盘标高随半径增大（Patra 2020, MNRAS 493；银河系外盘翘曲）",
        ),
    )

    /**
     * 没有该星系资料时，按形态 + 观测频率抽一组结构。
     *
     * ## 概率从哪来
     *
     * | 结构 | 观测频率（用于这里的先验） | 形态约束 |
     * | --- | --- | --- |
     * | 内环 / 伪环 | 约 35–50%（样本相关） | 有盘 |
     * | 外环 / 伪环 | 约 10–16%（暗，可能被低估） | 有盘 |
     * | 核环 | 约 20% | 有盘 |
     * | 臂刺 / 羽毛 | 有清晰尘埃主带的星系里可达 83% | 必须有旋臂 |
     * | m=1 不对称 | 约 30% | 有盘 |
     * | 外盘增厚 | HI 盘普遍 | 有盘 |
     * | 盒状核球 | 早型 / 棒旋常见 | 有核球 |
     * | 棒端亮结 | 早型棒旋约 40% | 必须有棒 |
     * | 核星团 | 大星系几乎都有 | 全部 |
     * | 巨 HII 链 | 旋涡 / 不规则常见 | 有恒星形成 |
     * | 潮汐尾 / 壳层 | 椭圆约 17%，并合系统更多 | 椭圆 / 不规则优先 |
     *
     * ## 为什么"同一种结构要有不同变体"
     *
     * 只按概率开关会让所有带环的星系都长成同一个环。这里每个结构在生成时
     * 再抽一次**科学构造**（闭合环 / 断裂伪环、spur / feather、圆形 / 线状 ansae、
     * 核环 / 星暴环……），所以同一种特征在不同星系上是不同的东西。
     *
     * @return 0–4 条结构；调用方负责把"无旋臂星系的臂分支"过滤掉
     */
    fun randomFor(
        shape: GalaxyShape,
        diskRadiusKpc: Double,
        barHalfLengthKpc: Double,
        barAngleDegrees: Double,
        random: DeterministicRandom,
    ): List<GalaxyFeature> {
        val features = ArrayList<GalaxyFeature>(MAX_RANDOM_FEATURES)

        fun chance(probability: Double): Boolean = random.nextDouble() < probability

        when (shape) {
            GalaxyShape.GRAND_DESIGN_SPIRAL -> {
                // 大设计旋涡：长臂 + 羽毛最典型；无棒时共振环不强（外环 ~10–16%）。
                if (chance(0.78)) features += randomBranch(diskRadiusKpc, random, featherPreferred = true)
                if (chance(0.60)) features += randomHiiChain(diskRadiusKpc, random)
                if (chance(0.12)) features += randomOuterRing(diskRadiusKpc, barHalfLengthKpc, barAngleDegrees, random)
                if (chance(0.28)) features += randomLopsidedness(random)
                if (chance(0.60)) features += randomFlare(random)
            }

            GalaxyShape.BARRED_SPIRAL -> {
                // 棒旋：环 / ansae / 盒状核球是"棒驱动演化"的典型产物。
                // ansae 取晚型棒旋的量级（早型 SB0 的 40% 放到透镜形态里）。
                if (chance(0.55)) features += randomInnerRing(diskRadiusKpc, barHalfLengthKpc, barAngleDegrees, random)
                if (chance(0.18)) features += randomOuterRing(diskRadiusKpc, barHalfLengthKpc, barAngleDegrees, random)
                if (chance(0.15)) features += randomAnsae(random)
                if (chance(0.52)) features += randomBranch(diskRadiusKpc, random, featherPreferred = false)
                if (chance(0.42)) features += randomBoxyBulge(random)
                if (chance(0.22)) features += randomNuclearRing(diskRadiusKpc, random)
                if (chance(0.45)) features += randomHiiChain(diskRadiusKpc, random)
                if (chance(0.26)) features += randomLopsidedness(random)
            }

            GalaxyShape.MULTI_ARM_SPIRAL -> {
                // 多臂：臂刺 / 分叉最多，环少。
                if (chance(0.82)) features += randomBranch(diskRadiusKpc, random, featherPreferred = false)
                if (chance(0.62)) features += randomHiiChain(diskRadiusKpc, random)
                if (chance(0.32)) features += randomLopsidedness(random)
                if (chance(0.12)) features += randomInnerRing(diskRadiusKpc, barHalfLengthKpc, barAngleDegrees, random)
                if (chance(0.60)) features += randomFlare(random)
            }

            GalaxyShape.FLOCCULENT_SPIRAL -> {
                // 絮状：没有主导臂，但 HII 链 / 短臂刺 / 外盘增厚很常见。
                if (chance(0.78)) features += randomHiiChain(diskRadiusKpc, random)
                if (chance(0.45)) features += randomBranch(diskRadiusKpc, random, featherPreferred = false)
                if (chance(0.30)) features += randomLopsidedness(random)
                if (chance(0.65)) features += randomFlare(random)
                if (chance(0.10)) features += randomNuclearRing(diskRadiusKpc, random)
            }

            GalaxyShape.LENTICULAR -> {
                // 透镜：有盘、有核球、几乎没有臂；环 / ansae / 核星团是主要二级结构。
                // ansae 在早型棒旋里约 40%（SB0），透镜形态按"其中一部分有棒"折算。
                if (chance(0.42)) features += randomInnerRing(diskRadiusKpc, barHalfLengthKpc, barAngleDegrees, random)
                if (chance(0.18)) features += randomOuterRing(diskRadiusKpc, barHalfLengthKpc, barAngleDegrees, random)
                if (chance(0.30)) features += randomAnsae(random)
                if (chance(0.34)) features += randomNuclearCluster(random)
                if (chance(0.45)) features += randomFlare(random)
            }

            GalaxyShape.ELLIPTICAL -> {
                // 椭圆：没有盘 / 臂；盒状核球、核星团、壳层是主要"细结构"。
                if (chance(0.52)) features += randomBoxyBulge(random)
                if (chance(0.50)) features += randomNuclearCluster(random)
                if (chance(0.25)) features += randomTidalTail(diskRadiusKpc, random, shellPreferred = true)
            }

            GalaxyShape.IRREGULAR -> {
                // 不规则：HII 链、不对称、潮汐结构；没有稳定的环。
                if (chance(0.72)) features += randomHiiChain(diskRadiusKpc, random)
                if (chance(0.58)) features += randomLopsidedness(random)
                if (chance(0.48)) features += randomTidalTail(diskRadiusKpc, random, shellPreferred = false)
                if (chance(0.10)) features += randomAnsae(random)
            }
        }

        return features.take(MAX_RANDOM_FEATURES)
    }

    /** 把结构列表写成一句话，用于日志 / 指标 md。 */
    fun summary(features: List<GalaxyFeature>): String {
        if (features.isEmpty()) return "无附加结构"
        return features.joinToString("；") { feature ->
            "${feature.kind.label}（${feature.variant}，${feature.source.label}）"
        }
    }

    // ------------------------------------------------------------------
    // 各结构的随机构造
    // ------------------------------------------------------------------

    /** 核环：小、常星暴；变体按"是否成串 / 是否双环"抽。 */
    private fun randomNuclearRing(diskRadiusKpc: Double, random: DeterministicRandom): RingFeature {
        val radius = diskRadiusKpc * random.nextBetween(0.05, 0.11)
        val starForming = random.nextDouble() < 0.68
        return RingFeature(
            kind = GalaxyFeatureKind.NUCLEAR_RING,
            radiusKpc = radius,
            widthKpc = diskRadiusKpc * random.nextBetween(0.010, 0.022),
            axisRatio = random.nextBetween(0.75, 0.98),
            positionAngleDegrees = random.nextBetween(0.0, 180.0),
            harmonic = if (random.nextDouble() < 0.35) 1 else 0,
            youngStarShare = if (starForming) random.nextBetween(0.45, 0.70) else random.nextBetween(0.10, 0.25),
            strength = random.nextBetween(0.55, 0.90),
            variant = when {
                starForming && random.nextDouble() < 0.45 -> "核环（双环 / 星暴环）"
                starForming -> "核环（星暴环）"
                else -> "核环（年老星族）"
            },
            source = GalaxyFeatureSource.RANDOM,
            reference = "核环出现在约 20% 的盘星系（Comerón et al. 2010）",
        )
    }

    /** 内环：包住棒；R 闭合环或 R' 断裂伪环。 */
    private fun randomInnerRing(
        diskRadiusKpc: Double,
        barHalfLengthKpc: Double,
        barAngleDegrees: Double,
        random: DeterministicRandom,
    ): RingFeature {
        val radius = (barHalfLengthKpc * random.nextBetween(1.18, 1.62))
            .coerceIn(diskRadiusKpc * 0.16, diskRadiusKpc * 0.72)
        val broken = random.nextDouble() < 0.58
        val lensLike = !broken && random.nextDouble() < 0.30
        return RingFeature(
            kind = GalaxyFeatureKind.INNER_RING,
            radiusKpc = radius,
            widthKpc = radius * random.nextBetween(0.04, 0.11),
            axisRatio = if (lensLike) random.nextBetween(0.45, 0.65) else random.nextBetween(0.72, 0.95),
            // 内环长轴多与棒同向；少数偏 90°，用 angleOffset 抽。
            positionAngleDegrees = barAngleDegrees + if (random.nextDouble() < 0.20) 90.0 else 0.0,
            harmonic = if (broken) if (random.nextDouble() < 0.7) 1 else 2 else 0,
            youngStarShare = if (lensLike) random.nextBetween(0.05, 0.15) else random.nextBetween(0.20, 0.55),
            strength = random.nextBetween(0.40, 0.75),
            variant = when {
                lensLike -> "透镜状内环（lens）"
                broken -> "R' 内伪环（断裂）"
                else -> "R 内环（闭合）"
            },
            source = GalaxyFeatureSource.RANDOM,
            reference = "内环 / 伪环约 35–50%（Buta & Combes 1996；Comerón et al. 2014）",
        )
    }

    /** 外环：R1 / R1' / R2' / R1R2' 四种构造，长轴与棒的相对方向不同。 */
    private fun randomOuterRing(
        diskRadiusKpc: Double,
        barHalfLengthKpc: Double,
        barAngleDegrees: Double,
        random: DeterministicRandom,
    ): RingFeature {
        val radius = (barHalfLengthKpc * random.nextBetween(1.8, 2.6))
            .coerceIn(diskRadiusKpc * 0.55, diskRadiusKpc * MAX_RING_RADIUS_FRACTION)
        val subtype = random.nextInt(4)
        val perpendicular = subtype != 2 // R2' 长轴平行于棒
        return RingFeature(
            kind = GalaxyFeatureKind.OUTER_RING,
            radiusKpc = radius,
            widthKpc = radius * random.nextBetween(0.06, 0.14),
            axisRatio = random.nextBetween(0.65, 0.92),
            positionAngleDegrees = barAngleDegrees + if (perpendicular) 90.0 else 0.0,
            // R1 是闭合环；R1' / R2' / R1R2' 都带断裂或双臂错位。
            harmonic = if (subtype == 0) 0 else if (subtype == 3) 2 else 1,
            youngStarShare = random.nextBetween(0.08, 0.30),
            strength = random.nextBetween(0.30, 0.60),
            variant = when (subtype) {
                0 -> "R1 外环（长轴垂直于棒）"
                1 -> "R1' 外伪环（绕棒端约 180°）"
                2 -> "R2' 外伪环（长轴平行于棒）"
                else -> "R1R2' 复合外环"
            },
            source = GalaxyFeatureSource.RANDOM,
            reference = "外环 / 伪环约 10–16%（Buta & Combes 1996；Comerón et al. 2014；R1/R2 分类见 Buta 2013）",
        )
    }

    /** 臂刺 / 羽毛：两者用同一几何，只是螺距与径向长度不同。 */
    private fun randomBranch(
        diskRadiusKpc: Double,
        random: DeterministicRandom,
        featherPreferred: Boolean,
    ): ArmBranchFeature {
        val feather = if (featherPreferred) random.nextDouble() < 0.55 else random.nextDouble() < 0.30
        val startFraction = if (feather) random.nextBetween(0.44, 0.62) else random.nextBetween(0.32, 0.55)
        val start = diskRadiusKpc * startFraction
        val lengthFraction = if (feather) random.nextBetween(0.22, 0.38) else random.nextBetween(0.14, 0.28)
        val pitch = if (feather) random.nextBetween(15.0, 25.0) else random.nextBetween(30.0, 48.0)
        return ArmBranchFeature(
            count = if (feather) random.nextInt(4) + 3 else random.nextInt(6) + 6,
            startRadiusKpc = start,
            endRadiusKpc = (start + diskRadiusKpc * lengthFraction)
                .coerceAtMost(diskRadiusKpc * 0.96),
            pitchDegrees = pitch,
            phaseOffsetDegrees = random.nextBetween(0.0, 360.0),
            widthKpc = diskRadiusKpc * random.nextBetween(0.012, 0.026),
            strength = random.nextBetween(0.40, 0.85),
            variant = if (feather) "羽毛（feather，拖尾）" else "臂刺（spur，30–50°）",
            source = GalaxyFeatureSource.RANDOM,
            reference = "臂刺 / 羽毛：与主臂成 30–50°，常串 HII 区（La Vigne et al. 2006）",
        )
    }

    /** m=1 不对称：变体按 A1 强度命名（M101 量级 / 单臂主导 / 轻微）。 */
    private fun randomLopsidedness(random: DeterministicRandom): LopsidednessFeature {
        val amplitude = random.nextBetween(0.08, 0.30)
        return LopsidednessFeature(
            amplitude = amplitude,
            phaseDegrees = random.nextBetween(0.0, 360.0),
            radialGrowth = random.nextBetween(1.2, 2.0),
            variant = when {
                amplitude >= 0.24 -> "强 m=1 不对称（A1≈0.3，M101 量级）"
                amplitude >= 0.16 -> "单臂主导（A1≈0.2）"
                else -> "轻微 m=1 不对称（A1≈0.1）"
            },
            source = GalaxyFeatureSource.RANDOM,
            reference = "约 30% 的旋涡星系 A1 ≥ 0.1（Jog & Combes 2009）",
        )
    }

    /** 外盘增厚：线性 / 指数两种说法在观感上差不多，用强度区分。 */
    private fun randomFlare(random: DeterministicRandom): DiskFlareFeature {
        val strength = random.nextBetween(0.30, 0.80)
        return DiskFlareFeature(
            strength = strength,
            variant = if (random.nextDouble() < 0.5) "外盘线性增厚" else "外盘指数增厚",
            source = GalaxyFeatureSource.RANDOM,
            reference = "HI 盘标高从中心几百 pc 增到外缘 1–2 kpc（Patra 2020, MNRAS 493）",
        )
    }

    /** 盒状 / 花生状核球：早型更偏盒状，棒旋更偏花生。 */
    private fun randomBoxyBulge(random: DeterministicRandom): BoxyBulgeFeature {
        val peanut = random.nextDouble() < 0.55
        return BoxyBulgeFeature(
            exponent = random.nextBetween(2.6, 3.6),
            peanutAmplitude = if (peanut) random.nextBetween(0.20, 0.55) else 0.0,
            variant = if (peanut) "花生状（X 形）核球" else "盒状核球",
            source = GalaxyFeatureSource.RANDOM,
            reference = "boxy/peanut 核球是棒的内禀三维部分（Wegg & Gerhard 2013；RAA 2020）",
        )
    }

    /** 棒端亮结：圆形 / 线状 / 弧形，少量为蓝色星暴结。形状和变体名用同一次抽取。 */
    private fun randomAnsae(random: DeterministicRandom): AnsaeFeature {
        val starForming = random.nextDouble() < 0.22
        val shape = when {
            starForming -> AnsaeShape.KNOT
            random.nextDouble() < 0.34 -> AnsaeShape.STREAK
            random.nextDouble() < 0.50 -> AnsaeShape.ARC
            else -> AnsaeShape.KNOT
        }
        return AnsaeFeature(
            widthKpc = random.nextBetween(0.22, 0.55),
            starForming = starForming,
            strength = random.nextBetween(0.55, 1.0),
            shape = shape,
            variant = when {
                starForming -> "蓝色星暴棒端（NGC 4151 一类）"
                shape == AnsaeShape.STREAK -> "线状棒端（平行四边形棒）"
                shape == AnsaeShape.ARC -> "弧形棒端（半环）"
                else -> "圆形棒端亮结"
            },
            source = GalaxyFeatureSource.RANDOM,
            reference = "ansae 出现在约 40% 的早型棒旋（Martínez-Valpuesta et al. 2007；Buta 2013）",
        )
    }

    /** 核星团 / AGN：AGN 变体加一个更小更蓝的点源。 */
    private fun randomNuclearCluster(random: DeterministicRandom): NuclearClusterFeature {
        val active = random.nextDouble() < 0.28
        return NuclearClusterFeature(
            radiusKpc = random.nextBetween(0.05, 0.18),
            activeNucleus = active,
            strength = random.nextBetween(0.60, 1.20),
            variant = if (active) "活动核（AGN 点源）" else "致密核星团",
            source = GalaxyFeatureSource.RANDOM,
            reference = "大星系中心普遍存在核星团；部分为 AGN（形态学综述）",
        )
    }

    /** 巨 HII 链：链上结数 / 集中度随机。 */
    private fun randomHiiChain(diskRadiusKpc: Double, random: DeterministicRandom): HiiChainFeature {
        val start = diskRadiusKpc * random.nextBetween(0.24, 0.40)
        return HiiChainFeature(
            startRadiusKpc = start,
            endRadiusKpc = diskRadiusKpc * random.nextBetween(0.82, 0.94),
            beadCount = random.nextInt(13) + 6,
            concentration = random.nextBetween(0.45, 0.85),
            strength = random.nextBetween(0.50, 0.90),
            variant = if (random.nextDouble() < 0.25) "巨 HII 复合体（30 Dor 量级）" else "沿臂串珠状 HII 区",
            source = GalaxyFeatureSource.RANDOM,
            reference = "HII 区沿臂成串（M51 / M101 / 30 Dor 观测）",
        )
    }

    /** 潮汐尾 / 壳层：椭圆优先壳层（两条对称弧），不规则优先单侧尾。 */
    private fun randomTidalTail(
        diskRadiusKpc: Double,
        random: DeterministicRandom,
        shellPreferred: Boolean,
    ): TidalTailFeature {
        val shells = shellPreferred && random.nextDouble() < 0.65
        return TidalTailFeature(
            count = if (shells) 2 else 1,
            startRadiusKpc = diskRadiusKpc * random.nextBetween(0.86, 0.98),
            lengthKpc = diskRadiusKpc * random.nextBetween(0.35, 0.75),
            widthKpc = diskRadiusKpc * random.nextBetween(0.05, 0.12),
            phaseDegrees = random.nextBetween(0.0, 360.0),
            pitchDegrees = if (shells) random.nextBetween(12.0, 22.0) else random.nextBetween(24.0, 40.0),
            strength = random.nextBetween(0.30, 0.65),
            interleavedArc = shells,
            variant = if (shells) "壳层 / 波纹（并合遗迹）" else "潮汐尾 / 桥",
            source = GalaxyFeatureSource.RANDOM,
            reference = if (shells) {
                "约 17% 的场椭圆有壳层（Malin & Carter 1983）"
            } else {
                "并合 / 密近交会产生潮汐尾（Toomre & Toomre 1972）"
            },
        )
    }
}
