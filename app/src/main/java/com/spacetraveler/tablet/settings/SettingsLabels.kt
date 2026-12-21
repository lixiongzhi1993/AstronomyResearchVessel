package com.spacetraveler.tablet.settings

import androidx.annotation.StringRes
import com.spacetraveler.R
import com.spacetraveler.settings.GraphicsPreset
import com.spacetraveler.settings.TabletTextScale
import com.spacetraveler.universe.SkyPanoramaQuality

/**
 * 设置页里那些**枚举档位**的界面文案（资源 id）。
 *
 * ## 为什么映射放在 UI 层，而不是给枚举加 `@StringRes`
 *
 * 枚举（`GraphicsPreset` / `SkyPanoramaQuality` / `TabletTextScale`）是领域对象：
 * JVM 单测直接构造它们，注释与日志也用它们的 `title` 中文名。若让枚举自己持有 `R.string.*`，
 * 领域层就依赖了 Android 资源 id（单测里只是常量、但语义上已经耦合），且"日志中文名"与
 * "界面名字"会被迫合成一个字段 —— 切了英文以后日志也跟着变，排查时要按语言猜。
 *
 * 所以：**枚举留中文名给日志，界面文案在这里映射**。新增档位时这里少一条会编译失败
 * （`when` 穷尽），不会悄悄退回中文。
 */

/** 画质预设的档位名。 */
@StringRes
fun GraphicsPreset.titleRes(): Int =
    when (this) {
        GraphicsPreset.FLOW -> R.string.preset_flow
        GraphicsPreset.STANDARD -> R.string.preset_standard
        GraphicsPreset.FINE -> R.string.preset_fine
    }

/** 画质预设的一句代价说明（「精细」随环境有两份文案）。 */
@StringRes
fun GraphicsPreset.detailRes(emulator: Boolean): Int =
    when (this) {
        GraphicsPreset.FLOW -> R.string.preset_flow_detail
        GraphicsPreset.STANDARD -> R.string.preset_standard_detail
        GraphicsPreset.FINE ->
            if (emulator) R.string.preset_fine_detail_emulator else R.string.preset_fine_detail_device
    }

/** 星空贴图的档位名。 */
@StringRes
fun SkyPanoramaQuality.titleRes(): Int =
    when (this) {
        SkyPanoramaQuality.COMPACT_2K -> R.string.sky_2k_title
        SkyPanoramaQuality.STANDARD_4K -> R.string.sky_4k_title
        SkyPanoramaQuality.ULTRA_8K -> R.string.sky_8k_title
    }

/** 星空贴图的一句补充说明。 */
@StringRes
fun SkyPanoramaQuality.detailRes(): Int =
    when (this) {
        SkyPanoramaQuality.COMPACT_2K -> R.string.sky_2k_detail
        SkyPanoramaQuality.STANDARD_4K -> R.string.sky_4k_detail
        SkyPanoramaQuality.ULTRA_8K -> R.string.sky_8k_detail
    }

/** 平板字号的档位名（小 / 标准 / 大）。 */
@StringRes
fun TabletTextScale.titleRes(): Int =
    when (this) {
        TabletTextScale.SMALL -> R.string.textscale_small
        TabletTextScale.STANDARD -> R.string.textscale_standard
        TabletTextScale.LARGE -> R.string.textscale_large
    }
