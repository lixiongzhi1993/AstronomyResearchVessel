package com.spacetraveler.media

/**
 * 视频面板在可用区域里的**适配尺寸**（dp / 米都只是数，单位由调用方决定）。
 *
 * @property width 面板宽（与输入同一单位）
 * @property height 面板高（与输入同一单位）
 */
data class PanelFit(val width: Float, val height: Float)

/**
 * 按宽高比把面板放进一个矩形区域（contain 语义，不裁切、不拉伸）。
 *
 * ## 为什么必须有这一步（2026-12-07 的遮挡缺陷根因）
 *
 * 早先 `MediaScreenPage` 用**常量**算面板米数：宽 = `MediaPanelSpec.WINDOW_WIDTH_DP`（1280 dp）、
 * 高 = 宽 / 画面比例（16:9 ⇒ 720 dp）。这在"窗口内容 = 播放页本身"时是对的，
 * 但浏览器把播放页嵌在自己的框架里（工具栏 122 dp + 控制条 80 dp），
 * 可用区域只有 800 − 122 − 80 = 598 dp 高，而面板仍按 720 dp 建 ⇒
 * 面板上下各多出 61 dp，伸进工具栏与控制条**下面**去。
 *
 * 伸出去的那一截不会被裁掉（3D 内容不受窗口矩形裁剪），于是被上方的
 * 不透明工具栏「盖住」——用户看到的就是「一层被遮挡」。
 * 所以尺寸必须**从实际可用区域现算**，不能引用窗口常量。
 *
 * ## 判据
 *
 * | 可用区 | 宽高比 | 结果 |
 * | --- | --- | --- |
 * | 1280×720 | 16:9 | 1280×720（刚好铺满） |
 * | 1280×598 | 16:9 | 1063.1×598（按高度收，左右留黑边） |
 * | 900×720 | 16:9 | 900×506.25（按宽度收，上下留黑边） |
 *
 * 退化输入（区域 ≤ 0、比例 ≤ 0 或非有限）返回 `0×0` —— 调用方据此**不要**建网格，
 * 而不是按 1×1 建一块再改（那会让引擎重建合成器，见 `BrowserPageLayer` 的实测）。
 *
 * @param areaWidth 可用区域宽（> 0）
 * @param areaHeight 可用区域高（> 0）
 * @param aspect 面板宽 / 高（例如 16:9 ≈ 1.7778）
 */
fun fitPanelInArea(areaWidth: Float, areaHeight: Float, aspect: Float): PanelFit {
    if (!areaWidth.isFinite() || !areaHeight.isFinite()) return PanelFit(0f, 0f)
    if (areaWidth <= 0f || areaHeight <= 0f) return PanelFit(0f, 0f)
    if (!aspect.isFinite() || aspect <= 0f) return PanelFit(0f, 0f)
    val widthLimited = areaWidth / aspect <= areaHeight
    return if (widthLimited) {
        PanelFit(areaWidth, areaWidth / aspect)
    } else {
        PanelFit(areaHeight * aspect, areaHeight)
    }
}
