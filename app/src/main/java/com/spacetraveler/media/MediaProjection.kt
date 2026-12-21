package com.spacetraveler.media

/**
 * 多媒体的**投影形态**：同一段视频的六种画法。
 *
 * 纯领域枚举（不引用任何 `com.pico.spatial.*` 或 Android 类型），
 * 平台枚举的映射在 `media/adapter` 里做（见 `MediaScreenRig.kt` / `MediaImmersiveRig.kt`）。
 *
 * ## 平面 / 沉浸是两类载体（2026-12-06 修正）
 *
 * - **平面**投影（`FLAT_*`）：画在系统显示屏窗口里的一块矩形面板上。
 * - **沉浸**投影（`PANORAMA_*`）：画在**专用 Stage** 的球面 / 半球面上。
 *   180° 必须是弯的（半球），360° 必须换掉整个视野（球）。
 *
 * 为什么不能把球塞进 `WindowContainer`：窗口有自己的矩形视口，球会被窗口边界裁成一块
 * 矩形切片，看起来仍然是"平的一块屏"（2026-12-06 实测，用户反馈"一直保持平直形态"）。
 * 窗口里只留**平面预览**（见 [windowCarrier]），真正的沉浸画在 Stage 里。
 *
 * @param logName 日志与调试读数里的固定中文名（跨语言版本可对照，见 `tablet/ui/TabletApps` 的同一条约定）
 */
enum class MediaProjection(val logName: String) {

    /** 平面播放，普通 2D 视频：一块矩形面板，整幅画面铺满。 */
    FLAT_MONO("平面"),

    /** 平面播放，左右并排（SBS）立体视频：面板显示整幅 2:1 画面，两眼各取一半。 */
    FLAT_SBS("平面左右"),

    /** 平面播放，上下（TB）立体视频。 */
    FLAT_TB("平面上下"),

    /** 沉浸播放，180° 半球（单眼）：只画朝向玩家的一半，左右各 90°。 */
    PANORAMA_180("半球 180"),

    /** 沉浸播放，180° 半球（左右并排立体）：片源每只眼各占一半。 */
    PANORAMA_180_SBS("半球 180 3D"),

    /** 沉浸播放，360° 全球（单眼）：整圈可看，接缝在正后方。 */
    PANORAMA_360("全球 360");

    /** 是否画在球面 / 半球面上（= 必须用沉浸 Stage，窗口里只有平面预览）。 */
    val isPanoramic: Boolean
        get() = this == PANORAMA_180 || this == PANORAMA_180_SBS || this == PANORAMA_360

    /** 画面里是否并排/上下塞了两只眼。 */
    val isStereoscopicPacked: Boolean
        get() = this == FLAT_SBS || this == FLAT_TB || this == PANORAMA_180_SBS

    /**
     * 全景网格的**半经度跨度**（度）：180° 片源 = 90，360° 片源 = 180，平面 = 0。
     *
     * 这个数决定 UV 的 u 方向怎么铺：180° 片源整幅只覆盖经度 [-90°, +90°]，
     * 若按 360° 去铺，画面会被横向压扁一半（看起来"人变瘦、地平线错位"）。
     */
    val halfLongitudeDegrees: Float
        get() =
            when (this) {
                PANORAMA_180, PANORAMA_180_SBS -> 90f
                PANORAMA_360 -> 180f
                FLAT_MONO, FLAT_SBS, FLAT_TB -> 0f
            }

    /** 投影按钮的循环顺序（平面 2D → 左右 → 上下 → 180° → 180° 3D → 360° → 回到 2D）。 */
    fun next(): MediaProjection = entries[(ordinal + 1) % entries.size]
}

/**
 * **画幅打包方式**：视频文件里左右/上下是怎么塞两眼画面的。
 *
 * 单独一张（而不是直接用平台的 `VideoDimensionMode`）：领域层要能 JVM 单测，
 * 平台枚举只允许出现在 `media/adapter`。同样的三态在平台侧叫
 * `MONO` / `SIDE_BY_SIDE` / `TOP_AND_DOWN`（BOM 6.2.8 反编译确认）。
 */
enum class MediaStereoPacking {

    /** 单眼画面，整幅就是一张图。 */
    MONO,

    /** 左右并排：左半是左眼。 */
    SIDE_BY_SIDE,

    /** 上下：上半是左眼。 */
    TOP_AND_DOWN,
}

/**
 * 投影 → 画幅打包。
 *
 * 全景片源在本项目里有两种：
 * - 单眼等距柱状（180° 是 1:1，360° 是 2:1）⇒ `MONO`；
 * - 180° 立体（左右并排的等距柱状，整幅 2:1，每只眼 1:1）⇒ `SIDE_BY_SIDE`。
 *
 * 给单眼全景错配 `SIDE_BY_SIDE` 会让每只眼各取半张纹理，整幅 360 被切成两段、朝向全错
 * （旧版本踩过：360 片源按 SBS 解算后左右两半各出现在对面）。
 */
fun MediaProjection.stereoPacking(): MediaStereoPacking =
    when (this) {
        MediaProjection.FLAT_SBS, MediaProjection.PANORAMA_180_SBS -> MediaStereoPacking.SIDE_BY_SIDE
        MediaProjection.FLAT_TB -> MediaStereoPacking.TOP_AND_DOWN
        MediaProjection.FLAT_MONO,
        MediaProjection.PANORAMA_180,
        MediaProjection.PANORAMA_360,
        -> MediaStereoPacking.MONO
    }

/**
 * 窗口里那块**平面预览**用哪种投影画。
 *
 * 沉浸投影（180° / 360°）真正的画面在 Stage 的球面上；窗口只是控制面板，所以：
 * - 单眼全景 → 平面单眼（整幅铺在面板上，横向会被压扁，但只当预览看）；
 * - 180° 立体 → 平面左右（用 `SIDE_BY_SIDE` 让每只眼各看一半，预览不变形）。
 *
 * 这里**不返回**"窗口里画球"：球在窗口里一定被矩形视口裁成一块切片，
 * 那正是用户报的"一直保持平直形态"。
 */
fun MediaProjection.windowCarrier(): MediaProjection =
    when (this) {
        MediaProjection.PANORAMA_180, MediaProjection.PANORAMA_360 -> MediaProjection.FLAT_MONO
        MediaProjection.PANORAMA_180_SBS -> MediaProjection.FLAT_SBS
        MediaProjection.FLAT_MONO, MediaProjection.FLAT_SBS, MediaProjection.FLAT_TB -> this
    }

/**
 * 平面面板按视频帧算出的**宽高比**（宽度 ÷ 高度）。
 *
 * 面板高度必须按它算，否则画面被拉伸（官方 FAQ 原文：
 * `spatial-sdk_video_video-faqs_how-to-resolve-the-issue-of-the-video-not-filling-the-entire-window`）。
 *
 * 三种平面投影都返回**整幅帧**的比例：SBS 面板把左右两半一起铺在面板上（每只眼取自己那一半），
 * 所以整块面板的宽高比就是整幅帧的宽高比；按"每只眼半幅"去缩短面板反而会把画面压扁。
 * 全景投影同样按整幅帧比（1:1 的 180° 片 → 方面板；2:1 的 360° 片 → 2:1 面板）。
 *
 * @param frameAspect 视频帧本身的宽高比（由 `onVideoSizeChanged` 给出，width / height）
 * @return 面板应有的宽高比；视频尺寸还没到时退回 16:9
 */
fun MediaProjection.panelAspect(frameAspect: Float): Float {
    val safeFrame =
        if (frameAspect.isFinite() && frameAspect > 0f) frameAspect else DEFAULT_FRAME_ASPECT
    return safeFrame
}

/** 视频尺寸未知时的默认宽高比（16:9）。 */
const val DEFAULT_FRAME_ASPECT: Float = 16f / 9f
