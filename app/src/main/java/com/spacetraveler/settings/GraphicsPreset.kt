package com.spacetraveler.settings

import com.spacetraveler.universe.SkyPanoramaQuality

/**
 * **画质预设**：把两三个本来分散在设置页不同分组的开关收成一条"玩家语言"。
 *
 * ## 为什么是"推导"而不是"存一份预设"
 *
 * 预设**没有自己的持久化**，`presetOf` 每次都从真正生效的两个设置推导出来：
 * - 星空贴图档位（`SkyQualitySettings.quality`，已持久化）；
 * - 注视分区开关（`FoveationSettings.gazePartitionEnabled`，已持久化）。
 *
 * 这样做的三个好处：
 * 1. **不会出现两个写者**：如果预设自己存一份状态，玩家单独改贴图之后，
 *    "预设显示标准、贴图却是 2K"就成了必然要处理的同步问题（`modular-decoupling.mdc` §三）；
 * 2. 玩家单改贴图 / 单改注视分区，预设行会自动变成「自定义」—— 界面自己说实话；
 * 3. 预设应用之后仍然保留逐项微调入口，不锁死任何设置。
 *
 * ## 预设不碰的东西
 *
 * 只写"星空贴图 + 注视分区开关"两项。**不写**注视区半角（玩家手调过的 8° 不会被预设
 * 悄悄改回 15°）、不写导航球、不写宇宙数据（虚拟天体开关）。
 *
 * ## 模拟器上「精细」为什么不是 8K
 *
 * 8K 贴图解码后约 134 MB，模拟器的空间渲染资源池撑不住（KB C30 / `SkyPanoramaQuality.ULTRA_8K`）。
 * 所以同一档在模拟器上落成 **4K + 窗全效果**：三档在两种环境下都互不相同、都可验，
 * 而"切到精细就闪退"这种事不该由预设替玩家决定。
 *
 * @param title 界面上的档位名
 */
enum class GraphicsPreset(val title: String) {

    /** 流畅：显存最省的一档。 */
    FLOW("流畅"),

    /** 标准：现行默认组合。 */
    STANDARD("标准"),

    /** 精细：最大贴图 + 取消注视分区降档。 */
    FINE("精细"),
    ;

    companion object {

        /**
         * 这一档在本环境要落成的两个设置值。
         *
         * @param preset 档位
         * @param emulator `true` = 模拟器（精细档按 4K 落）
         * @return 贴图档位 + 注视分区开关
         */
        fun targetOf(preset: GraphicsPreset, emulator: Boolean): GraphicsPresetTarget =
            when (preset) {
                FLOW ->
                    GraphicsPresetTarget(
                        quality = SkyPanoramaQuality.COMPACT_2K,
                        gazePartitionEnabled = true,
                    )
                STANDARD ->
                    GraphicsPresetTarget(
                        quality = SkyPanoramaQuality.STANDARD_4K,
                        gazePartitionEnabled = true,
                    )
                FINE ->
                    GraphicsPresetTarget(
                        quality = if (emulator) SkyPanoramaQuality.STANDARD_4K else SkyPanoramaQuality.ULTRA_8K,
                        gazePartitionEnabled = false,
                    )
            }

        /**
         * 「精细」档在本环境对应的贴图档位。
         *
         * 模拟器 = 4K（不吃 8K），真机 = 8K。
         *
         * @param emulator 是否模拟器
         */
        fun fineQualityOf(emulator: Boolean): SkyPanoramaQuality =
            if (emulator) SkyPanoramaQuality.STANDARD_4K else SkyPanoramaQuality.ULTRA_8K

        /**
         * 从当前两个设置推导出"现在是哪一档"。
         *
         * @param quality 当前星空贴图档位
         * @param gazePartitionEnabled 注视分区是否打开
         * @param emulator 是否模拟器（决定「精细」对应 4K 还是 8K）
         * @return 命中的档；两个设置不是任何一档的组合时返回 `null`（界面显示「自定义」）
         */
        fun presetOf(
            quality: SkyPanoramaQuality,
            gazePartitionEnabled: Boolean,
            emulator: Boolean,
        ): GraphicsPreset? =
            when {
                quality == SkyPanoramaQuality.COMPACT_2K && gazePartitionEnabled -> FLOW
                quality == SkyPanoramaQuality.STANDARD_4K && gazePartitionEnabled -> STANDARD
                !gazePartitionEnabled && quality == fineQualityOf(emulator) -> FINE
                else -> null
            }

        /**
         * 这一档的一句代价说明（随环境变化：只有「精细」两种环境不同）。
         *
         * @param preset 档位
         * @param emulator 是否模拟器
         */
        fun detailOf(preset: GraphicsPreset, emulator: Boolean): String =
            when (preset) {
                FLOW -> "2K 贴图 + 注视分区。显存最省，模拟器首选。"
                STANDARD -> "4K 贴图 + 注视分区。真机默认，细节与显存平衡。"
                FINE ->
                    if (emulator) {
                        "4K 贴图 + 窗全效果（模拟器不吃 8K，KB C30）。"
                    } else {
                        "8K 贴图 + 窗全效果。显存约 134 MB，仅真机。"
                    }
            }
    }
}

/**
 * 一档预设落成的两个设置值。
 *
 * @param quality 星空贴图档位
 * @param gazePartitionEnabled 注视分区开关
 */
data class GraphicsPresetTarget(
    val quality: SkyPanoramaQuality,
    val gazePartitionEnabled: Boolean,
)
