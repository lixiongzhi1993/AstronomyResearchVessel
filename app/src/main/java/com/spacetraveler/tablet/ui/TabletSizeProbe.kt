package com.spacetraveler.tablet.ui

import android.util.Log
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity

/**
 * 平板界面的**尺寸实测**修饰符：把某个界面的实际像素尺寸与等效 dp 打进日志。
 *
 * ## 为什么需要它
 *
 * 3D 面板的排版在平面截图里判不准 —— 屏幕上"看起来小"可能只是离得远，
 * "看起来挤"可能只是密度不同。唯一能确认的方式是把 Compose 测出的像素数打出来，
 * 再和面板声明的尺寸（`SETTINGS_TABLET_WIDTH_DP` 等）比对。
 *
 * 2026-11-01 用它发现了关键事实：平台给 `AttachmentPanel` 注入的 `LocalDensity` 是 **2.0**，
 * 于是 760×520 像素的面板在 Compose 里只有 380×260 dp 的排版空间，
 * 每个 dp 被放大成 2 像素（物理 1.6 mm）—— 这才是"字太大、内容太少"的真正原因。
 * 修复见 `com.spacetraveler.tablet.TabletPanelDensity`。
 *
 * ## 判读
 *
 * - `px` 应当等于面板声明尺寸（760×520）；不等说明面板没铺满
 * - `dp` 应当等于 `px / density`；density 不是 1.0 就说明密度没重置
 *
 * @param label 日志里的界面名（"主屏" / "设置" / "舷窗" ……），用于区分是哪个界面打的
 */
fun Modifier.logPanelSize(label: String): Modifier = composed {
    val density = LocalDensity.current
    // 同一个尺寸只打一次：重组会让 onSizeChanged 反复进入，刷屏之后反而读不出东西
    val lastSize = remember { intArrayOf(-1, -1) }
    onSizeChanged { size ->
        if (size.width == lastSize[0] && size.height == lastSize[1]) return@onSizeChanged
        lastSize[0] = size.width
        lastSize[1] = size.height
        Log.i(
            TAG_PANEL_SIZE,
            "PANEL-SIZE: $label px=${size.width}x${size.height} " +
                "dp=${formatDp(size.width, density.density)}x" +
                "${formatDp(size.height, density.density)} " +
                "density=${density.density} fontScale=${density.fontScale}",
        )
    }
}

/** 把像素换算成一位小数的 dp 字符串；[density] 为 0 时直接给像素值，避免除零。 */
private fun formatDp(pixels: Int, density: Float): String =
    if (density <= 0f) "?" else String.format("%.1f", pixels / density)

private const val TAG_PANEL_SIZE = "SpaceTraveler"
