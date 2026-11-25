package com.spacetraveler.navsphere.adapter

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import com.spacetraveler.navsphere.NAV_RETICLE_COLOR
import com.spacetraveler.navsphere.NavSphereSpec
import com.spacetraveler.navsphere.NavWarpHint

/**
 * 把准星下方的**跃迁提示**（单行字）光栅化成贴图（Android 图形，只在后台线程调用）。
 *
 * 与 [`NavTargetReadoutRasterizer`] 同一套做法（纯黑背景 + 加法混合 + 按宽度缩号），
 * 差别只有两点：
 *
 * | 项 | 锁定读数 | 本类 |
 * | --- | --- | --- |
 * | 行数 | 两行（名字 / 距离） | 一行（`跃迁准备` / `跃迁升级 3 秒`） |
 * | 对齐 | 左对齐 | **居中**：提示是"一句话"，居中才像提示而不是表格 |
 *
 * 背景必须纯黑：材质用加法混合，黑色不发光 ⇒ 只有字亮，没有底板
 * （与"贴了一张灰玻璃"的分界）。
 *
 * 线程：**只在后台线程使用**（贴图创建在模拟器上 0.8–0.9 s，KB C50）。
 *
 * @param typeface 字体（组合根传入 HUD 已选好的那个；缺中文字形会画成方框）
 */
internal class NavWarpHintRasterizer(private val typeface: Typeface) {

    /** 复用的画笔：字号 / 颜色每次 `render` 里重设，省一次对象分配。 */
    private val paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = this@NavWarpHintRasterizer.typeface
            isSubpixelText = true
            textAlign = Paint.Align.CENTER
        }

    /**
     * 画一帧提示。
     *
     * @param hint 这一行内容
     * @return 新位图（调用方负责 `recycle`）；背景为纯黑
     */
    fun render(hint: NavWarpHint): Bitmap {
        val width = NavSphereSpec.WARP_HINT_TEXTURE_WIDTH_PX
        val height = NavSphereSpec.WARP_HINT_TEXTURE_HEIGHT_PX
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.BLACK)

        val maxTextWidth = width - 2f * TEXT_PADDING_PX
        paint.color = argbOf(NAV_RETICLE_COLOR.red, NAV_RETICLE_COLOR.green, NAV_RETICLE_COLOR.blue)
        val text = fitText(hint.text, maxTextWidth)
        // 居中基线：贴图中心偏下半个字高才是视觉正中（`descent` 比 `ascent` 长）
        val baseline = height * 0.5f - (paint.ascent() + paint.descent()) * 0.5f
        canvas.drawText(text, width * 0.5f, baseline, paint)
        return bitmap
    }

    /**
     * 把字号缩到放得下，再放不下就按字符截断。
     *
     * 提示文字最长是 `跃迁升级 3 秒`（8 个字），正常不会触发截断；
     * 保留这条兜底是为了界面语言切换后英文文案变长时不至于溢出面片。
     *
     * @param text 原文
     * @param maxWidth 可用宽度（像素）
     * @return 实际要画的文本（**调用前**的画笔字号已被改成放得下的大小）
     */
    private fun fitText(text: String, maxWidth: Float): String {
        var size = HINT_TEXT_PX
        paint.textSize = size
        while (size > MIN_TEXT_PX && paint.measureText(text) > maxWidth) {
            size -= TEXT_SIZE_STEP_PX
            paint.textSize = size
        }
        if (paint.measureText(text) <= maxWidth) return text
        var end = text.length
        while (end > 1 && paint.measureText(text.substring(0, end) + ELLIPSIS) > maxWidth) {
            end--
        }
        return text.substring(0, end) + ELLIPSIS
    }

    /** 线性 RGB（0..1）→ 不透明 ARGB；alpha 恒 255（加法混合下亮度靠 RGB 表达）。 */
    private fun argbOf(red: Float, green: Float, blue: Float): Int =
        Color.argb(
            255,
            (red.coerceIn(0f, 1f) * 255f).toInt(),
            (green.coerceIn(0f, 1f) * 255f).toInt(),
            (blue.coerceIn(0f, 1f) * 255f).toInt(),
        )

    private companion object {

        /** 左右留白（像素）：字不从面板边缘起笔。 */
        const val TEXT_PADDING_PX = 12f

        /**
         * 字号（像素）。
         *
         * 56 px 在 144 px 高的贴图上约 39% 行高，与锁定读数的 52 px / 160 px 同档：
         * 两块字看起来一样大，不会一块像标题、一块像脚注。
         */
        const val HINT_TEXT_PX = 56f

        /** 缩号的下限（像素）：再小在 2K 舷窗上就不可读了。 */
        const val MIN_TEXT_PX = 34f

        /** 每次缩号的步长（像素）。 */
        const val TEXT_SIZE_STEP_PX = 2f

        /** 截断省略号。 */
        const val ELLIPSIS = "…"
    }
}
