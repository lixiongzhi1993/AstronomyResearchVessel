package com.spacetraveler.media

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * 多媒体显示屏的**几何与容器常量**。
 *
 * 单位约定：窗口尺寸用 `dp`（平台 `WindowContainerSize` 要 dp），
 * 场景里的网格尺寸用**米**（`MeshResource` 要米）。两者之间**必须**经
 * `PhysicalLengthConverter.dpToLength(...)` 换算，不许硬编码倍数
 * （官方 FAQ：窗口 dp 与 Mesh 米必须同源，否则画面被裁或被拉伸）。
 */
object MediaPanelSpec {

    /** 系统显示屏的容器 id（`WindowContainer(id = ...)` 与 `openWindowContainer(id)` 共用）。 */
    const val WINDOW_ID: String = "MediaScreen"

    /**
     * 打开窗口时用的 tag。
     *
     * **非空**是关键：同一 `(id, tag)` 再次 `openWindowContainer` 是"复用/提到前台"，
     * 而不是再开一个新窗口。隐藏（最小化）后从平板再点一次要回到原来那个窗口，
     * 这正是 M5「隐藏后状态还在」的实现基础（见 `docs/design/media-player-app.md` §2.2）。
     */
    const val WINDOW_TAG: String = "session"

    /**
     * **沉浸播放专用 Stage** 的容器 id。
     *
     * 180° / 360° 只能在 Stage 里画（窗口是矩形视口，球会被裁成一块切片）。
     * 平台同一时刻只允许一个 Stage（ADR-0004 C2），所以进出沉浸是
     * `closeStage()` → `openStage(...)`，见 `media/adapter/MediaStageTransition.kt`。
     */
    const val IMMERSIVE_STAGE_ID: String = "MediaImmersiveStage"

    /** 窗口默认宽（dp）。1280 与系统 Planar 默认宽一致，模拟器 2K 屏上不至于糊。 */
    val WINDOW_WIDTH_DP = 1280.dp

    /** 窗口默认高（dp）：视频区 720 + 控制条 80。 */
    val WINDOW_HEIGHT_DP = 800.dp

    /** 视频区高（dp）。控制条占满剩下那 80 dp。 */
    val VIDEO_AREA_HEIGHT_DP = 720.dp

    /** 面板圆角（米）。0.02 m ≈ 2 cm，与系统窗口 32 dp 的圆角在小窗上观感接近。 */
    const val PANEL_CORNER_RADIUS_M: Float = 0.02f

    /**
     * 沉浸球半径（米）。
     *
     * 12 m：VR 播放器的常规做法是"把银幕放到足够远"。半径太小（例如 2 m）会让
     * 头部平移 0.3 m 就产生明显的近大远小（像贴着脸的球）；12 m 时 1 m 的头部偏移
     * 只带来约 8% 的畸变，肉眼几乎不可察。
     *
     * 为什么不是无限远：平台网格必须有界，且要在远裁剪面（默认约 1000 m）以内。
     */
    const val SPHERE_RADIUS_M: Float = 12.0f

    /**
     * 沉浸球球心的 Stage 坐标高度（米）。
     *
     * Stage 坐标原点在房间地面中心，站姿眼高约 1.6 m。球心对准眼高，
     * 玩家站着看赤道时地平线正好在视线高度；蹲下 / 坐下会有一点俯仰偏移，
     * 这是"不做头部跟随"的已知代价（见 `docs/changes/2026-12-06-media-immersive-projection.md`）。
     */
    const val SPHERE_CENTER_HEIGHT_M: Float = 1.6f

    /** 控制条高度（dp）。 */
    val CONTROL_BAR_HEIGHT_DP = 80.dp

    /**
     * 播放器**舞台底色**（近黑，24 位 RGB）。
     *
     * 视频区用深底是播放器的通行做法：浅底会在片源黑场时形成一圈亮框，
     * 看起来像"画面被裁小了"。数值放在这里而不是浏览器调色板里 ——
     * `media` 是下层模块，不能反向 import `browser`（解耦规则）。
     */
    const val STAGE_BACKDROP_RGB: Int = 0x141414

    /** 舞台上的正文（与底色对比度 ≈ 18:1）。 */
    const val STAGE_TEXT_RGB: Int = 0xF2F2F2

    /** 舞台上的次要文字（对比度 ≈ 9:1）。 */
    const val STAGE_TEXT_MUTED_RGB: Int = 0xB8B8B8

    /**
     * 舞台底色的 Compose 形式（由 [STAGE_BACKDROP_RGB] 派生）。
     *
     * 只保留一份真值：色值改在 RGB 常量上，界面与对比度测试同时跟着变。
     * `0xFF000000` 是必要的前缀 —— Compose 的 `Color(Int)` 按 ARGB 解释，
     * 直接传 `0x141414` 会得到"alpha=0 的透明黑"，画面直接空掉。
     */
    val stageBackdrop: Color = Color(0xFF000000.toInt() or STAGE_BACKDROP_RGB)
}
