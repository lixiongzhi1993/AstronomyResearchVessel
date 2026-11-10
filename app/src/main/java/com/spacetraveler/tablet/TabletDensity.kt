package com.spacetraveler.tablet

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density

/**
 * 空间面板内的密度覆盖：**1 dp = 1 面板像素 = 0.8 mm**。
 *
 * ## 为什么必须覆盖（实测）
 *
 * 平台的 `AttachmentPanel` 给的 `LocalDensity` 是 **2.0**（2026-11-01 模拟器实测日志
 * `FLIGHT-UI: density=2.0 fontScale=1.0 caption=18px rowTitle=22px`）。
 * 而 `LocalPhysicalLengthConverter` 是按 **1 面板像素 = 0.8 mm** 换算的
 * （`TABLET: 屏幕物理尺寸 60.8 x 41.6 cm （760x520 dp）`）。
 *
 * 两者叠起来的后果：
 *
 * | 声明 | Compose 里实际 | 面板上的物理尺寸 |
 * | --- | --- | --- |
 * | `760 × 520` 面板 | **380 × 260 dp** 的布局空间 | 60.8 × 41.6 cm |
 * | 1 dp | 2 px | **1.6 mm**（不是 0.8） |
 * | 15 sp 正文 | 30 px | **24 mm**（≈ iPad 上 45 pt 的字） |
 * | 48 dp 行高 | 96 px | 77 mm |
 *
 * 也就是说：布局空间只有一块"手机横屏"那么大（380×260 dp），
 * 而每一个 dp 都物理上放大了一倍 —— 这正是"平板看着很大、里面内容很少、
 * 字大得离谱"的全部原因。旧版 `rowHeight = 48 dp` 在面板上其实是 **7.7 cm**。
 *
 * ## 为什么是覆盖成 1.0，而不是把每个 dp 值腰斩
 *
 * 覆盖一处，全项目（含 SDK 自带控件）的 dp/sp 同时回到"1 dp = 0.8 mm"的正常含义，
 * 而且拿到**双倍的布局空间**（760×520 dp）。腰斩每个数值同样能变小，但空间还是一半，
 * 而且会与 `TabletMetrics`、SDK 控件的内部尺寸持续打架。
 *
 * ## 代价与边界
 *
 * - 面板纹理就是 760×520 px（1 dp = 1 px），所以字号是 9–19 px：这是**面板的原生分辨率**，
 *   不是我们选的；降到 1.0 不会让文字变糊，只是回到真实像素数。
 * - `fontScale` 固定为 1：空间面板没有系统字体缩放，跟随它只会让布局不可预测。
 * - 这个覆盖只放在面板内容里；**场景（3D 实体、网格）不要套**，那里的 dp 仍是平台密度。
 *
 * @param content 面板内容
 */
@Composable
fun TabletPanelDensity(content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalDensity provides Density(density = 1f, fontScale = 1f),
        content = content,
    )
}
