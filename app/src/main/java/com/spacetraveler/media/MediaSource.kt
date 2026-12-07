package com.spacetraveler.media

/**
 * 可直接播放的**内置样例片源**（APK assets 里的相对路径）。
 *
 * ## 素材来源（两条完全不同的路）
 *
 * 1. **实拍素材**：`sample_180_sbs.mp4` / `sample_180_mono.mp4` / `sample_flat_sbs.mp4`
 *    由 PICO 官方视频样例 `cave_4096x2048_sbs.mp4`（PICO 官方示例素材，**仅限 PICO 平台内使用**）
 *    截取 8 s 并转码得到；来源与许可见 `app/src/main/assets/media/SOURCE.md`。
 *    这份素材是**真的 VR180 左右立体**（每只眼 1:1 等距柱状），所以它同时能验
 *    "180° 是弯的"和"左右眼真的不同"。
 * 2. **自建素材**：`sample_2d.mp4` / `sample_tb.mp4` / `sample_360.mp4` 用 ffmpeg /
 *    Python 程序化生成（无第三方素材）。`sample_360` 是按等距柱状画的方位网格片：
 *    `u=0.5` 正对玩家（FRONT），`u=0.25` LEFT、`u=0.75` RIGHT，赤道是地平线，
 *    赤道上有一个横向移动的红点用来判"是不是真的在播"。
 *
 * 每个投影配一份**判据明确的**片源：换投影就换片，避免"拿 2D 片当 3D 片"
 * 把"没有立体感"误判成渲染问题。
 *
 * @param assetPath `AssetManager` 用的相对路径（不带 `assets/` 前缀）
 * @param logName 日志与调试读数里的固定中文名
 */
enum class MediaSource(val assetPath: String, val logName: String) {

    /** 1280x720 整幅测试图（`testsrc2`）：每帧都在变，用来判"是不是真的在播"。 */
    SAMPLE_2D("media/sample_2d.mp4", "2D 测试片"),

    /** 2048x1024 左右并排的**实拍立体**片（每只眼 1024x1024）：判左右眼不串。 */
    SAMPLE_SBS("media/sample_flat_sbs.mp4", "平面 3D 实拍"),

    /** 1280x720 上下格式测试片：上半与下半是两种画面，一眼能看出 TB 解算对不对。 */
    SAMPLE_TB("media/sample_tb.mp4", "上下测试片"),

    /** 1024x1024 的 180° 单眼等距柱状（实拍）：判半球朝向与"只有前半圈"。 */
    SAMPLE_180_MONO("media/sample_180_mono.mp4", "180 实拍"),

    /** 2048x1024 的 180° 左右立体等距柱状（实拍，每只眼 1024x1024）：判立体半球。 */
    SAMPLE_180_SBS("media/sample_180_sbs.mp4", "180 3D 实拍"),

    /** 2048x1024（2:1）的 360° 等距柱状方位网格片：判整圈视野、朝向与接缝。 */
    SAMPLE_360("media/sample_360.mp4", "360 网格片");

    companion object {

        /** 投影变化时自动切到配套的测试片（用户不手动选源时用）。 */
        fun forProjection(projection: MediaProjection): MediaSource =
            when (projection) {
                MediaProjection.FLAT_MONO -> SAMPLE_2D
                MediaProjection.FLAT_SBS -> SAMPLE_SBS
                MediaProjection.FLAT_TB -> SAMPLE_TB
                MediaProjection.PANORAMA_180 -> SAMPLE_180_MONO
                MediaProjection.PANORAMA_180_SBS -> SAMPLE_180_SBS
                MediaProjection.PANORAMA_360 -> SAMPLE_360
            }
    }
}
