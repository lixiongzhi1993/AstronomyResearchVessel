package com.spacetraveler.musicbox.body

import kotlin.math.log10
import kotlin.math.roundToInt

/**
 * 天体在唱片机上**缩略显示时的直径档位**（1 cm – 6 cm，共 11 档）。
 *
 * ## 需求（负责人 2026-12-08）
 *
 * 「天体缩小时的尺寸改为最大直径 6cm，在此范围内根据天文资料或者说生成天体的 seed
 * 估算其质量或者体积的量级（如无资料、难以估算则使用随机数分档），分为 11 个档位，
 * 最低档位 1cm 直径，每增加一个档位直径增加 0.5cm；天体大小档位信息也需要保存在
 * 天体唱片文件内。」
 *
 * ## 为什么用**半径**而不是质量
 *
 * 唱片档案里现成有 `radiusKm`（`PlanetLanding.surfaceRadiusAuOf` 换算而来），
 * 而质量在本项目里从来没算过 —— 造一个质量管线只为了给缩略图定尺寸不划算。
 * 体积 ∝ R³、质量 ∝ 密度 × R³，同一档里密度差最多一个数量级，**对方指数量级没有影响**；
 * 用半径直接定档，换成"体积 / 质量量级"是同一个结论，文档里写清这条换算即可。
 *
 * ## 为什么档位锚点那么不均匀
 *
 * 真实天体在半径上**极度聚集**：要么是几十公里的小天体，要么是几千公里的岩质行星，
 * 要么是几万到几十万公里的巨行星 / 恒星，中间几乎是空的。于是锚点按
 * 「天文上真有东西的那些量级」摆，而不是按等分摆 —— 等分会把地球与木星压进同一档。
 *
 * | 档 | 直径 | 代表天体（半径 km） |
 * | --- | --- | --- |
 * | 0 | 1.0 cm | 彗核 / 小行星（0.5） |
 * | 1 | 1.5 cm | 小卫星（5） |
 * | 2 | 2.0 cm | 大卫星候选 / 大彗星（50） |
 * | 3 | 2.5 cm | 谷神星级矮行星（300） |
 * | 4 | 3.0 cm | 月球 / 水星附近（1500） |
 * | 5 | 3.5 cm | 地球 / 金星 / 火星（6371） |
 * | 6 | 4.0 cm | 天王星 / 海王星（25000） |
 * | 7 | 4.5 cm | 土星 / 木星（70000） |
 * | 8 | 5.0 cm | 褐矮星 / 热木星（150000） |
 * | 9 | 5.5 cm | 红矮星（350000） |
 * | 10 | 6.0 cm | 太阳（700000） |
 *
 * 锚点之间在 **log10(半径)** 上取中点判档（等价于按体积的立方根判），所以
 * "大一号"始终是"大一个数量级左右"，不会因为绝对差大就吃掉好几档。
 */
data class BodySize(
    /** 档位 `0..10`。 */
    val tier: Int,
    /** 该档对应的缩略直径（米），由 [BodySizeTier.diameterMOf] 从 [tier] 派生。 */
    val diameterM: Float,
    /** 定档依据：`radiusKm`（按天文资料估算）/ `seed`（无资料时随机分档）。 */
    val source: String,
)

/**
 * 档位常量与定档算法（**纯函数**，JVM 可测，不碰 SDK）。
 */
object BodySizeTier {

    /** 档位数（需求"分为 11 个档位"）。 */
    const val TIER_COUNT: Int = 11

    /** 最低档直径（米）：需求"最低档位 1cm 直径"。 */
    const val MIN_DIAMETER_M: Float = 0.010f

    /** 档间直径差（米）：需求"每增加一个档位直径增加 0.5cm"。 */
    const val STEP_M: Float = 0.005f

    /** 最高档直径（米）：需求"最大直径 6cm"。等于 [MIN_DIAMETER_M] + 10 × [STEP_M]。 */
    const val MAX_DIAMETER_M: Float = 0.060f

    /**
     * 选中 / 放大 / 播放时的直径（米）：需求"变大到原始尺寸 20cm"。
     *
     * **与档位无关**：档位只决定**收起**时的缩略大小；一颗 1 cm 的彗核被选中后
     * 也要长到 20 cm（负责人 2026-12-08 明确）。所以放大尺寸是常量，不参与定档。
     */
    const val FOCUSED_DIAMETER_M: Float = 0.200f

    /**
     * 某一帧**该画多大**（米）：唯一判据。
     *
     * 收起 = 按档位；选中/放大/播放 = 恒定 20 cm。
     * 抽成纯函数是为了让"放大不看档位"这条规则能在 JVM 里断言，
     * 也避免渲染层各写一份 `if (focused) ... else ...`（两处必然漂移）。
     *
     * @param focused 是否处于选中 / 放大 / 播放态
     * @param thumbnailDiameterM 该唱片档位对应的缩略直径（米）
     */
    fun displayDiameterM(focused: Boolean, thumbnailDiameterM: Float): Float =
        if (focused) FOCUSED_DIAMETER_M else thumbnailDiameterM.coerceIn(MIN_DIAMETER_M, MAX_DIAMETER_M)

    /** 定档依据：按半径（天文资料）。写进唱片文件，便于以后复核"这档怎么来的"。 */
    const val SOURCE_RADIUS_KM: String = "radiusKm"

    /** 定档依据：按种子随机分档（无半径资料时的兜底）。 */
    const val SOURCE_SEED: String = "seed"

    /**
     * 各档的代表半径（千米），**严格单调递增**，见类注释的表。
     *
     * 只用于定档，不用于任何物理计算：改这里会让已有唱片的档位变化，
     * 所以唱片文件里存的是**档位本身**而不是半径 —— 半径只是判据。
     */
    private val ANCHOR_RADIUS_KM: DoubleArray = doubleArrayOf(
        0.5,        // 0 彗核 / 小行星
        5.0,        // 1 小卫星
        50.0,       // 2 大彗星核
        300.0,      // 3 谷神星级
        1_500.0,    // 4 月球 / 水星
        6_371.0,    // 5 地球 / 金星 / 火星
        25_000.0,   // 6 天王星 / 海王星
        70_000.0,   // 7 土星 / 木星
        150_000.0,  // 8 褐矮星
        350_000.0,  // 9 红矮星
        700_000.0,  // 10 太阳
    )

    /** 锚点的 log10（预计算：判档在帧内也会被调用，别每次求 11 次对数）。 */
    private val ANCHOR_LOG10: DoubleArray = DoubleArray(ANCHOR_RADIUS_KM.size) {
        log10(ANCHOR_RADIUS_KM[it])
    }

    /**
     * 档位 → 缩略直径（米）。
     *
     * @param tier 档位；越界夹到 `0..10`（外来唱片可能带更激进的档位，不该让渲染层拿到 0 或负数）
     */
    fun diameterMOf(tier: Int): Float = MIN_DIAMETER_M + STEP_M * tier.coerceIn(0, TIER_COUNT - 1)

    /** 直径（米）→ 最近的档位。用于把"手改过的直径"回读成档位。 */
    fun tierOfDiameterM(diameterM: Float): Int {
        if (!diameterM.isFinite()) return 0
        val raw = (diameterM - MIN_DIAMETER_M) / STEP_M
        return raw.roundToInt().coerceIn(0, TIER_COUNT - 1)
    }

    /**
     * 按天体半径定档（天文资料路径）。
     *
     * @param radiusKm 天体半径（千米）
     * @return 档位 `0..10`；半径非法（`<= 0` / NaN / 无穷）返回 `-1`，
     *   由 [estimate] 翻成随机分档 —— 这里不越权替调用方决定兜底策略
     */
    fun tierFromRadiusKm(radiusKm: Double): Int {
        if (!radiusKm.isFinite() || radiusKm <= 0.0) return -1
        val value = log10(radiusKm)
        for (index in 1 until ANCHOR_LOG10.size) {
            val low = ANCHOR_LOG10[index - 1]
            val high = ANCHOR_LOG10[index]
            if (value <= high) {
                val middle = (low + high) * 0.5
                return if (value < middle) index - 1 else index
            }
        }
        // 比太阳还大（蓝巨星 / 超巨星）：顶档，不新开档位
        return TIER_COUNT - 1
    }

    /**
     * 按种子随机分档（无资料兜底）。
     *
     * 需求原文是"使用随机数分档"。用种子哈希而不是真随机：同一颗天体
     * （同一 `fingerprint` / 同一 `seed`）每次收藏都是同一档 ——
     * 否则玩家删了唱片再生成，同一颗星会突然变大变小（原则 2「同一块东西」）。
     *
     * @param seed 稳定种子（一般取 `seedOf(fingerprint)`）
     */
    fun tierFromSeed(seed: Long): Int {
        var mixed = seed xor 0x9E37_79B9_7F4A_7C15uL.toLong()
        mixed = mixed xor (mixed ushr 33)
        mixed *= -0x40A7_B2D9_9C4C_2A2BL
        mixed = mixed xor (mixed ushr 29)
        // `ushr` 保证非负，取模不会得到负档位
        return ((mixed ushr 1) % TIER_COUNT.toLong()).toInt()
    }

    /**
     * 定档：有半径按半径，没有就按种子随机。
     *
     * @param radiusKm 天体半径（千米）；`<= 0` 或非有限值视为"没有资料"
     * @param seed 稳定种子（兜底路径使用）
     */
    fun estimate(radiusKm: Double, seed: Long): BodySize {
        val byRadius = tierFromRadiusKm(radiusKm)
        return if (byRadius >= 0) {
            BodySize(tier = byRadius, diameterM = diameterMOf(byRadius), source = SOURCE_RADIUS_KM)
        } else {
            val tier = tierFromSeed(seed)
            BodySize(tier = tier, diameterM = diameterMOf(tier), source = SOURCE_SEED)
        }
    }

    /**
     * 由文本派生稳定种子（FNV-1a 64）。
     *
     * 为什么不用 `String.hashCode()`：那个值是 32 位，撞库之后两颗不同天体可能同档；
     * FNV-1a 只是几行位运算，且跨 JVM / Android 完全一致（不依赖平台实现）。
     *
     * @param text 一般传身份摘要 `fingerprint`
     */
    fun seedOf(text: String): Long {
        var hash = -0x340D_631B_7BDD_DCDBL // FNV-1a 64 的偏移基（0xcbf29ce484222325）
        for (character in text) {
            hash = hash xor character.code.toLong()
            hash *= 0x100_0000_01B3L // FNV 质数（0x100000001b3 = 1 099 511 628 211）
        }
        return hash
    }
}
