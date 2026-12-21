package com.spacetraveler.surface.adapter

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix

/**
 * 把等距柱状贴图**上下翻一次**再交给 `TextureResource.create`（P2-B4 / BUG-0154 §10.9）。
 *
 * ## 为什么必须翻
 *
 * 项目里的 uv 是**北在上**（`DemV = 0.5 − lat/π`：北极 v = 0、南极 v = 1，见
 * `PlanetSurfaceScene.usda` 的 `DemV`），而平台的 `ND_image_color3` 采样把 **v = 0 落在位图
 * 的最后一行**（OpenGL 的 bottom-up 约定）。两者叠加，等于 v 被镜像了一次：
 * 纬度 +23° 会采到纬度 −23° 的像素。
 *
 * 2026-11-23 实测（地球 23°N 10°E、离地 100 m、`debug 28` 原样输出反照率采样值）：
 *
 * | 量 | 值 |
 * | --- | --- |
 * | 窗内读数 | `(30, 59, 117)` 整窗恒定 |
 * | `albedo_4096.png` 在 u = 0.528、v = 0.372（北在上，lat +23°） | `(236, 216, 189)` 沙色 |
 * | 同一张图在 u = 0.528、v = 0.628（镜像，lat −23°） | **`(30, 59, 117)`**（逐字节相同） |
 *
 * 所以这条链"值是错的、路径是对的"：uv 算对了、贴图也绑上了，只是行方向镜像。
 * 同一处镜像也解释了 BUG-0154 的"撒哈拉被判成水下"：`height_2048.png` 在 lat +23° 是
 * 字节 149（陆地），在 lat −23° 是 90（海盆），镜像后 RGB 换成海底 ⇒ `heightRatio < 0`。
 *
 * ## 为什么在 Kotlin 侧翻，而不是改 `.usda` 的 `DemV`
 *
 * 两条路都能修。改 `DemV`（`0.5 + lat/π`）要重跑一次 Editor + `spatialbundle` 的构建回合；
 * 翻位图只影响本项目的两处上传（[EarthDemTexture] / [EarthAlbedoTexture]），
 * 一次 `assembleDebug` 就能验证，且 CPU 侧读灰度字节的那条通道（`EarthSkinLoader`）
 * 仍是北在上、不受影响。
 *
 * ## 约束
 *
 * - 只对**静态等距柱状资产**用（地球高程 / 反照率）。运行期画出来的位图（HUD、圆面）
 *   都是自己按显示坐标画的，翻过来就颠倒了。
 * - 翻转会产生一张新位图：调用方必须在 `TextureResource.create` 之后把**两张**都回收。
 *
 * @param bitmap 北在上的源位图（解码结果，调用方不再使用）
 * @return 行序翻过来的新位图；尺寸与配置不变（ARGB_8888）
 */
internal fun flipRowsForBottomUpSampler(bitmap: Bitmap): Bitmap {
    // 先按 y 轴镜像，再把整幅图**下移一个高度**：镜像后位图的 y 变负，不补这一下
    // 画面会整块落在画布之外（`Bitmap.createBitmap` 出来是全透明的黑图）。
    val matrix =
        Matrix().apply {
            preScale(1f, -1f)
            postTranslate(0f, bitmap.height.toFloat())
        }
    val flipped = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
    Canvas(flipped).drawBitmap(bitmap, matrix, null)
    return flipped
}
