package com.spacetraveler.navsphere.adapter

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import com.spacetraveler.navsphere.NAV_RETICLE_COLOR
import com.spacetraveler.navsphere.NavSphereSpec
import com.spacetraveler.navsphere.NavTargetReadout

/**
 * 把锁定读数（两行字）**光栅化**成一张贴图（Android 图形，只在后台线程调用）。
 *
 * ## 为什么要走贴图
 *
 * 读数含中文，平台侧没有可直接画字的 3D 接口（导航球其余元素都是网格细带）。
 * 项目里所有文字都是"Canvas 画到位图 → `TextureResource.create` → 材质贴图"这一条链
 * （HUD 面板 / 星图标签同源），本类只负责前一半。
 *
 * ## 背景必须是纯黑
 *
 * 材质用加法混合（见 [NavTargetReadoutQuad]）：黑色不发光 ⇒ 只有字亮，没有底板。
 * 这是"头盔 HUD"与"贴了一张灰玻璃"的分界。
 *
 * ## 为什么字号会自己缩
 *
 * 坐标段 `J183742+422911`（14 字符）与中文名（每字约一个字宽）宽度差 40%。
 * 固定字号会让长名溢出到面片外（被裁掉一半），所以按可用宽度缩号；
 * 缩到下限仍然放不下就截断加省略号 —— 宁可少几个字，不要半个字。
 *
 * 线程：**只在后台线程使用**（Canvas 与 Bitmap 没有线程亲和，但贴图创建很贵，
 * 见 KB C50）。本类不持有任何跨帧状态，可在同一线程上反复调用。
 *
 * @param typeface 字体（由组合根传入 HUD 已选定的那个；缺中文字形会画成方框）
 */
internal class NavTargetReadoutRasterizer(private val typeface: Typeface, private val centered: Boolean = false) {

    /** 复用的画笔：字号 / 颜色每次 `render` 里重设，省一次对象分配。 */
    private val paint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = this@NavTargetReadoutRasterizer.typeface
            isSubpixelText = true
        }

    /**
     * 画一帧读数。
     *
     * @param readout 两行内容（简名 / 距离）
     * @return 新位图（调用方负责 `recycle`）；背景为纯黑
     */
    fun render(readout: NavTargetReadout): Bitmap {
        val width = NavSphereSpec.TARGET_READOUT_TEXTURE_WIDTH_PX
        val height = NavSphereSpec.TARGET_READOUT_TEXTURE_HEIGHT_PX
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.BLACK)

        paint.textAlign = if (centered) Paint.Align.CENTER else Paint.Align.LEFT
        val x = if (centered) width / 2f else TEXT_PADDING_PX
        val maxTextWidth = width - 2f * TEXT_PADDING_PX

        // 第一行：目标简名（主色，满亮度）
        paint.color = argbOf(NAV_RETICLE_COLOR.red, NAV_RETICLE_COLOR.green, NAV_RETICLE_COLOR.blue)
        val name = fitText(readout.name, maxTextWidth)
        canvas.drawText(name, x, NAME_BASELINE_PX, paint)

        // 第二行：剩余距离（同色相、压到 0.78 亮度：主次分明但不换色相）
        paint.color =
            argbOf(
                NAV_RETICLE_COLOR.red * DISTANCE_BRIGHTNESS,
                NAV_RETICLE_COLOR.green * DISTANCE_BRIGHTNESS,
                NAV_RETICLE_COLOR.blue * DISTANCE_BRIGHTNESS,
            )
        val distance = fitText(readout.distanceText, maxTextWidth)
        canvas.drawText(distance, x, DISTANCE_BASELINE_PX, paint)

        return bitmap
    }

    /**
     * 把字号缩到放得下，再放不下就按字符截断。
     *
     * @param text 原文
     * @param maxWidth 可用宽度（像素）
     * @return 实际要画的文本（**调用前**的画笔字号已被改成放得下的大小）
     */
    private fun fitText(text: String, maxWidth: Float): String {
        var size = NAME_TEXT_PX
        paint.textSize = size
        while (size > MIN_TEXT_PX && paint.measureText(text) > maxWidth) {
            size -= TEXT_SIZE_STEP_PX
            paint.textSize = size
        }
        if (paint.measureText(text) <= maxWidth) return text
        // 还放不下：从尾部砍，保留前面（名字的有效信息在开头）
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

        /** 左右留白（像素）：字不从面板边缘起笔，否则贴到面片边界上会看起来被切掉。 */
        const val TEXT_PADDING_PX = 10f

        /** 主名字号（像素）。两行同字号：参考图里名称与距离是一样大的。 */
        const val NAME_TEXT_PX = 52f

        /** 缩号的下限（像素）：再小在 2K 舷窗上就不可读了。 */
        const val MIN_TEXT_PX = 34f

        /** 每次缩号的步长（像素）。 */
        const val TEXT_SIZE_STEP_PX = 2f

        /** 第一行基线（像素）：上行字顶留 10 px。 */
        const val NAME_BASELINE_PX = 62f

        /** 第二行基线（像素）：与第一行留 16 px 行距。 */
        const val DISTANCE_BASELINE_PX = 130f

        /** 距离行的亮度系数：比名字低一档，读起来"名是主角、距离是附注"。 */
        const val DISTANCE_BRIGHTNESS = 0.78f

        /** 截断省略号。 */
        const val ELLIPSIS = "…"
    }
}
