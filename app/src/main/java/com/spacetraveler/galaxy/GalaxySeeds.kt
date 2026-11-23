// 移植自：E:/pico/labs/pre_dev_sky_lab/src/main/kotlin/com/spacetraveler/predev/sky/galaxy/GalaxySeeds.kt
// 原算法：自研（本仓库子项目 pre_dev_sky_lab），无第三方代码，见 docs/architecture/ADR-0020
// 移植日期：2026-11-15 · 改动：包名改为 com.spacetraveler.*；Vec3 → DoubleVec3（父项目已有的双精度类型）；无其它算法改动
package com.spacetraveler.galaxy

/**
 * 星系 seed 的唯一分配规则。
 *
 * ## 为什么不能继续用 `worldSeed xor (常数 × index)`
 *
 * 这式子看起来"每个 index 都不同"，但它把"世界 seed"和"第几颗星系"搅在同一个
 * 线性式里：只要换一个常数或换一处调用顺序，同一颗星系的 seed 就全变了，
 * 而不同来源（近邻星表 / 暗星系 / 星系团成员 / 走廊）之间没有任何命名空间隔离——
 * 两个列表的 index 撞上就得到同一颗星系。
 *
 * 这里把两件事拆开：
 *
 * 1. **混合函数**（splitmix64 finalizer）把任意输入打散成 64 位均匀值；
 * 2. **命名空间**由调用方提供的 `worldSeed` 域常量区分，而不是靠"运气不同"。
 *
 * 判据只有一条：给定同一个 (worldSeed, 命名空间, index)，永远得到同一个 seed；
 * 不同星系得到不同 seed（[GalaxySeedsTest] 对 8192 个连续 index 做唯一性检查）。
 *
 * ## 已知星系：seed 从"身份"来，结构从星表来
 *
 * 银河系 / M31 / M51 这些有完整资料的星系，结构参数是写死的（[GalaxyStructureFactory.catalogue]），
 * seed 只决定星点、尘埃团块这些"脏点"。所以它们的 seed 由 **id** 混合得到，
 * 与它在列表里的位置无关——即使以后把 M31 从第 1 个挪到第 8 个，它仍是同一颗 M31。
 */
object GalaxySeeds {

    /** 黄金比例常数（2^64 / φ）：splitmix64 的增量，保证相邻输入也充分打散。 */
    private const val GOLDEN_GAMMA: Long = -7046029254386353131L

    /** 近邻 / 暗星系命名空间，与星系团成员、走廊星系分开。 */
    const val DOMAIN_NEARBY: Long = 0x51ED270B5F2C81A9L

    /** 星系团成员命名空间。 */
    const val DOMAIN_CLUSTER: Long = 0x2545F4914F6CDD1DL

    /** 走廊（世界坐标飞行）命名空间。 */
    const val DOMAIN_CORRIDOR: Long = -7046029254386353131L

    /** FNV-1a 64 位偏移基（0xCBF29CE484222325）：用于把星表 id 摊成 64 位。 */
    private const val FNV_OFFSET_BASIS: Long = -3750763034362895579L

    /** FNV-1a 64 位质数（0x100000001B3）。 */
    private const val FNV_PRIME: Long = 1099511628211L

    /**
     * 第 [index] 颗程序化星系的 seed。
     *
     * @param worldSeed 整片天空 / 整条走廊的总 seed（同一世界的不同区域传不同域常量）
     * @param index 该区域内的序号，从 0 开始
     */
    fun forIndex(worldSeed: Long, index: Int): Long {
        require(index >= 0) { "星系序号不能为负：$index" }
        return mix64(worldSeed + GOLDEN_GAMMA * (index + 1L))
    }

    /**
     * 有星表记录的星系的 seed：由 **id** 决定，不由它在列表里的位置决定。
     *
     * @param worldSeed 这片天空的总 seed
     * @param id 星表 id（大小写不敏感；同一 id 的不同大小写得到同一 seed）
     */
    fun forCatalogue(worldSeed: Long, id: String): Long {
        // FNV-1a 64 位，而不是 String.hashCode()：后者只有 32 位，
        // 星表变多以后同一天空里可能出现两颗"身份相同"的星系。
        val identity = stableIdentityHash(id.lowercase())
        return mix64(worldSeed xor DOMAIN_NEARBY xor (identity * GOLDEN_GAMMA))
    }

    /** FNV-1a 64 位：对字符序列稳定、跨平台一致，不依赖 JVM 的 String.hashCode。 */
    private fun stableIdentityHash(text: String): Long {
        var hash = FNV_OFFSET_BASIS
        for (character in text) {
            hash = hash xor character.code.toLong()
            hash *= FNV_PRIME
        }
        return hash
    }

    /**
     * splitmix64 的 finalizer。
     *
     * 选它而不是简单乘法：简单乘法的低位周期短，`index` 连续时高位几乎不变，
     * 相邻 seed 抽出来的结构会相似。这个混合函数把每一位都摊到全字上。
     */
    private fun mix64(value: Long): Long {
        var z = value
        z = (z xor (z ushr 30)) * -4658895280553007687L
        z = (z xor (z ushr 27)) * -7723592293110705685L
        return z xor (z ushr 31)
    }
}
