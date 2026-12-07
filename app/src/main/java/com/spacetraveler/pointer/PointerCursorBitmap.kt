package com.spacetraveler.pointer

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader

/**
 * 把 [PointerCursorStyle] 的样式画成一张贴图（`PointerCursorStyle.TEXTURE_SIDE_PX` 见方）。
 *
 * 所有"贴图型"指向点都从这里取图：四屏 HUD、沉浸星图 HUD、中央仪表台中间屏。
 * 网格型光标（望远镜支架屏）不读这张图，但也按同一份比例建网格（见 `PointerCursorStyle`
 * 的 `ringRadiusM` / `ringStrokeM` / `dotRadiusM`）。
 *
 * ## 底为什么是黑
 *
 * 这几处都用**加法混合**：黑色加 0 光等于没画，所以黑底 ⇔ 透明，
 * 不必依赖贴图 alpha（平台对 `TextureResource.create` 的全透明图会报 `INVALID_CONTENT`，
 * KB C30）。代价是这张图**不能**用于不透明 / alpha 混合的材质。
 *
 * ## 颜色
 *
 * **琥珀色必须烘进贴图**，不能靠材质的 `setBaseColor` 染色：实测（2026-12-04 用户截图 #2）
 * 沉浸星图的加法材质挂了这张图之后，材质基色不参与输出 —— 贴图画白色就出白环，
 * 于是同一场景里星图 HUD 是白环、HUD / 中间屏是琥珀环。现在三处都调默认的
 * [PointerCursorStyle.COLOR_ARGB]，材质基色一律 [Color.WHITE]（生效时等于不乘，不生效时也不影响）。
 */
object PointerCursorBitmap {

    /**
     * 画一张指向光标贴图。
     *
     * @param colorArgb 环与心点的主色（默认 [PointerCursorStyle.COLOR_ARGB]）；
     *   只有需要"亮度蒙版"的场合才传白，而当前没有这种场合
     * @return 位图；**调用方负责 `recycle()`**（上传成功后必须回收）
     */
    fun render(colorArgb: Int = PointerCursorStyle.COLOR_ARGB): Bitmap {
        val sidePx = PointerCursorStyle.TEXTURE_SIDE_PX
        val bitmap = Bitmap.createBitmap(sidePx, sidePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        // 加法混合下黑 = 透明；同时避开"全透明贴图 INVALID_CONTENT"（KB C30）
        canvas.drawColor(Color.BLACK)
        val center = sidePx / 2f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = sidePx * PointerCursorStyle.RING_STROKE_RATIO
        paint.color = scaled(colorArgb, PointerCursorStyle.RING_BRIGHTNESS)
        canvas.drawCircle(center, center, sidePx * PointerCursorStyle.RING_RADIUS_RATIO, paint)

        paint.style = Paint.Style.FILL
        // 心点：中心满亮 → 0.55r 仍满亮 → 1r 保留 0.90。**最后一段不再渐到黑**：
        // 光标在最终屏上只有 10–14 px，整张 64² 贴图因此被缩小 4–6 倍；渐到黑时
        // 那段暗边把心点的平均亮度拉到接近背景，屏幕上读成"环里有洞"（2026-12-04
        // 用户截图的星图 HUD 与仪表台中间屏都是这个形态）。
        paint.shader =
            RadialGradient(
                center,
                center,
                sidePx * PointerCursorStyle.DOT_RADIUS_RATIO,
                intArrayOf(
                    scaled(colorArgb, 1f),
                    scaled(colorArgb, 1f),
                    scaled(colorArgb, PointerCursorStyle.DOT_EDGE_BRIGHTNESS),
                ),
                floatArrayOf(0f, PointerCursorStyle.DOT_CORE_STOP_RATIO, 1f),
                Shader.TileMode.CLAMP,
            )
        canvas.drawCircle(center, center, sidePx * PointerCursorStyle.DOT_RADIUS_RATIO, paint)
        return bitmap
    }

    /**
     * 按比例压暗一个颜色（只改 RGB、alpha 固定 255）。
     *
     * 为什么不改 alpha：加法混合不读 alpha，压 alpha 在画面上等于没变。
     *
     * @param baseColor 基色（ARGB）
     * @param factor 0..1 的亮度比例
     */
    private fun scaled(baseColor: Int, factor: Float): Int {
        val scale = factor.coerceIn(0f, 1f)
        val red = (Color.red(baseColor) * scale).toInt().coerceIn(0, 255)
        val green = (Color.green(baseColor) * scale).toInt().coerceIn(0, 255)
        val blue = (Color.blue(baseColor) * scale).toInt().coerceIn(0, 255)
        return Color.argb(255, red, green, blue)
    }
}
