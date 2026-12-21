package com.spacetraveler.starmap

/**
 * 可观测宇宙里、星系群表覆盖不到的那两层抽样。
 *
 * 星系群表只均匀到约 110 Mpc、最远约 773 Mpc。微波背景壳在 13930 Mpc。
 * 壳一藏，只画星系群会在球心剩下一小团。这里把类星体（真实观测，大约填到
 * 壳半径的一半）和更外面的统计延续（冻结密度场里偏亮的格子，不是观测星系）
 * 抽成固定预算的点，让模型球在壳尺度下被填满。
 *
 * 抽样在示踪文件读完后做一次。每帧重建只拿这份结果做坐标变换。
 *
 * @param quasarMpc 抽中的类星体，xyz 交替，单位 Mpc（超星系直角坐标）
 * @param continuationMpc 抽中的统计延续格心，xyz 交替，单位 Mpc
 */
class StarMapFillSample(
    val quasarMpc: FloatArray,
    val continuationMpc: FloatArray,
) {
    /** 类星体点数。 */
    val quasarCount: Int get() = quasarMpc.size / 3

    /** 统计延续点数。 */
    val continuationCount: Int get() = continuationMpc.size / 3
}

/**
 * 从 [ChartTracerVolume] 抽出沙盘画得动的那一份。
 *
 * 类星体大约 75 万颗，壳外非零格子大约 150 万。全画会让一次网格重建以秒计。
 * 预算按「近处星系群仍能看清、远处把球填满」来分，总数约五千。
 */
object StarMapObservableFill {

    /** 类星体抽样上限。真实样本的中位距离约 4390 Mpc，最远约 7700 Mpc。 */
    const val QUASAR_BUDGET: Int = 2_800

    /** 统计延续抽样上限。只取壳带里偏亮的格子，避免把噪声底铺成一片。 */
    const val CONTINUATION_BUDGET: Int = 1_600

    /**
     * 统计延续按直角网格分成多少块（每边）。
     *
     * 4³ = 64 块，每块同一份预算。按半径分段会在画面上堆成同心壳，
     * 看起来像用球面坐标在画。直角分块让近处和远处的格子都留得住点，
     * 点的位置仍是格子中心的 xyz（Mpc）。
     */
    private const val CONTINUATION_BLOCKS: Int = 4

    /**
     * 内段的密度下限。
     *
     * 壳带的第 90 百分位是 [CONTINUATION_DENSITY_MIN]（1.92）。用到 6200 Mpc 以内会把
     * 格子几乎滤光，放大后球里没有须状结构。0.72 是同一份冻结场非零格子的中位数。
     */
    const val CONTINUATION_INNER_DENSITY_MIN: Float = 0.72f

    /** 内段与壳带的分界（Mpc）。小于它用 [CONTINUATION_INNER_DENSITY_MIN]。 */
    const val CONTINUATION_INNER_MPC: Double = 6_200.0

    /**
     * 统计延续的密度下限。
     *
     * 对仓库里这份冻结场，壳带（6200–13930 Mpc）非零格子的第 90 百分位约 1.92。
     * 低于它的格子是噪声底，抽进来会把网状结构涂平。
     */
    const val CONTINUATION_DENSITY_MIN: Float = 1.92f

    /**
     * 抽出类星体坐标和统计延续格心。
     *
     * 同一份体积每次得到同一组点（哈希取模，不看遍历顺序之外的状态）。
     * 没有雾场时统计延续为空，类星体照常抽。
     *
     * @param volume 已解析的示踪体积；坐标已经是 Mpc
     * @return 两层抽样；类星体或雾场为空时对应数组长度为 0
     */
    fun prepare(volume: ChartTracerVolume): StarMapFillSample {
        val quasarMpc = copyKept(
            count = volume.quasarCount,
            budget = QUASAR_BUDGET,
            keyOf = { index -> index },
            coordinateOf = { index, axis ->
                val point = volume.quasarAt(index)
                when (axis) {
                    0 -> point.x
                    1 -> point.y
                    else -> point.z
                }
            },
        )
        val continuationMpc = sampleContinuation(volume)
        return StarMapFillSample(quasarMpc, continuationMpc)
    }

    /**
     * 稳定抽样：`mix(key) % population < budget`。
     *
     * 人口不超过预算时全部保留。预算为 0 或人口为 0 时全部丢弃。
     * 用整数混合而不是对每条拼字符串：类星体有 75 万颗，字符串键会在读文件时再分配一轮。
     *
     * @param key 稳定键（类星体下标或格子下标），同一键永远同样的去留
     * @param budget 期望保留条数
     * @param population 候选总数，必须是真正的人口而不是循环下标
     * @return 这条是否保留
     */
    fun stableKeep(key: Int, budget: Int, population: Int): Boolean {
        if (budget <= 0 || population <= 0) return false
        if (budget >= population) return true
        return mixKey(key) % population.toLong() < budget.toLong()
    }

    /**
     * 壳带里偏亮格子的格心。
     *
     * 先按密度和半径筛候选，再按预算抽样，最后把下标换回 Mpc。
     * 格心公式与 [ChartTracerVolume] 的下标约定一致：x 最慢、z 最快。
     */
    private fun sampleContinuation(volume: ChartTracerVolume): FloatArray {
        if (!volume.hasFog || volume.resolution <= 0) return FloatArray(0)
        val blocks = CONTINUATION_BLOCKS
        val perBlock = CONTINUATION_BUDGET / (blocks * blocks * blocks)
        val parts = ArrayList<FloatArray>(blocks * blocks * blocks)
        var total = 0
        for (blockX in 0 until blocks) {
            for (blockY in 0 until blocks) {
                for (blockZ in 0 until blocks) {
                    val packed = sampleContinuationBlock(volume, blockX, blockY, blockZ, perBlock)
                    parts.add(packed)
                    total += packed.size
                }
            }
        }
        val merged = FloatArray(total)
        var cursor = 0
        for (part in parts) {
            part.copyInto(merged, cursor)
            cursor += part.size
        }
        return merged
    }

    /**
     * 直角网格里一块的格心。
     *
     * 文件里密度是 x 最快（与 `prepare_observable_tracers.py` 的 `grid[z,y,x]` 一致）。
     * 下标若写成 x 最慢，亮格子会配到另一根轴上，纤维被搅成一层层壳。
     *
     * @param blockX 块的 x 序号，0 在负轴一侧
     * @param blockY 块的 y 序号
     * @param blockZ 块的 z 序号
     * @param budget 这一块最多留几个点
     */
    private fun sampleContinuationBlock(
        volume: ChartTracerVolume,
        blockX: Int,
        blockY: Int,
        blockZ: Int,
        budget: Int,
    ): FloatArray {
        val resolution = volume.resolution
        val blocks = CONTINUATION_BLOCKS
        val x0 = blockX * resolution / blocks
        val x1 = (blockX + 1) * resolution / blocks
        val y0 = blockY * resolution / blocks
        val y1 = (blockY + 1) * resolution / blocks
        val z0 = blockZ * resolution / blocks
        val z1 = (blockZ + 1) * resolution / blocks
        val half = volume.halfExtentMpc
        val cell = 2.0 * half / resolution
        val candidates = ArrayList<Int>()
        for (x in x0 until x1) {
            for (y in y0 until y1) {
                for (z in z0 until z1) {
                    val index = fogIndex(x, y, z, resolution)
                    val centerX = -half + (x + 0.5) * cell
                    val centerY = -half + (y + 0.5) * cell
                    val centerZ = -half + (z + 0.5) * cell
                    val radius = kotlin.math.sqrt(centerX * centerX + centerY * centerY + centerZ * centerZ)
                    val densityMin = if (radius < CONTINUATION_INNER_MPC) {
                        CONTINUATION_INNER_DENSITY_MIN
                    } else {
                        CONTINUATION_DENSITY_MIN
                    }
                    if (volume.fog[index] < densityMin) continue
                    candidates.add(index)
                }
            }
        }
        return copyKept(
            count = candidates.size,
            budget = budget,
            keyOf = { slot -> candidates[slot] },
            coordinateOf = { slot, axis ->
                val index = candidates[slot]
                val grid = gridOf(index, resolution)
                val gridIndex = grid[axis]
                -half + (gridIndex + 0.5) * cell
            },
        )
    }

    /**
     * 密度数组下标。x 最快，与文件里 `ravel` 的 C 顺序一致。
     *
     * @param x 格子 x，0 在负半轴
     * @param y 格子 y
     * @param z 格子 z，这一维最慢
     * @param resolution 每边格数
     */
    private fun fogIndex(x: Int, y: Int, z: Int, resolution: Int): Int =
        (z * resolution + y) * resolution + x

    /**
     * 下标还原成 xyz。x 是余数，z 是最高位。
     *
     * @param index [fogIndex] 的结果
     * @param resolution 每边格数
     * @return 长度 3 的格子序号，依次是 x、y、z
     */
    private fun gridOf(index: Int, resolution: Int): IntArray {
        val gridX = index % resolution
        val gridY = (index / resolution) % resolution
        val gridZ = index / (resolution * resolution)
        return intArrayOf(gridX, gridY, gridZ)
    }

    /**
     * 按预算留下若干点，并写成 xyz 交替的 float 数组。
     *
     * 人口大于预算时，先按 [stableKeep] 取一超集，再按哈希从小到大裁到预算。
     * 裁切用排序而不是「谁先遍历到」，避免下标顺序本身影响最终集合。
     */
    private fun copyKept(
        count: Int,
        budget: Int,
        keyOf: (Int) -> Int,
        coordinateOf: (Int, Int) -> Double,
    ): FloatArray {
        if (count <= 0 || budget <= 0) return FloatArray(0)
        val kept = ArrayList<Int>(minOf(count, budget + 64))
        for (index in 0 until count) {
            if (stableKeep(keyOf(index), budget, count)) kept.add(index)
        }
        if (kept.size > budget) {
            kept.sortBy { mixKey(keyOf(it)) }
            while (kept.size > budget) kept.removeAt(kept.lastIndex)
        }
        val packed = FloatArray(kept.size * 3)
        for (slot in kept.indices) {
            val index = kept[slot]
            val base = slot * 3
            packed[base] = coordinateOf(index, 0).toFloat()
            packed[base + 1] = coordinateOf(index, 1).toFloat()
            packed[base + 2] = coordinateOf(index, 2).toFloat()
        }
        return packed
    }

    /**
     * 把下标搅成非负长整数。同一下标永远得到同一个值，和遍历顺序无关。
     *
     * 常数来自 SplitMix64 的两步，只为打散相邻格子，不是加密。
     */
    private fun mixKey(key: Int): Long {
        var mixed = key.toULong() * 0x9E3779B97F4A7C15uL
        mixed = mixed xor (mixed shr 30)
        mixed *= 0xBF58476D1CE4E5B9uL
        mixed = mixed xor (mixed shr 27)
        return (mixed and Long.MAX_VALUE.toULong()).toLong()
    }
}
