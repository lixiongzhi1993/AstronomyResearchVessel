package com.spacetraveler.hud

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import java.util.Locale

/**
 * 把 [HudPanelContent] 画成一张 **640 × 288** 的位图（CPU 侧，不碰任何 SDK 类型）。
 *
 * ## 与旧 [HudPanelRasterizer] 的分工
 *
 * | | 旧单面板 | 本类 |
 * | --- | --- | --- |
 * | 贴图 | 640×576（5 行 + 滑块 + 行星区） | 640×288（标题 + 最多 4 行） |
 * | 用途 | 2026-11-03 之前的单块面板 | 四面板时代的每一块 |
 *
 * 旧的仍保留给"收起态图标"与滑块的实现参考，四面板不再调用它的 `render`。
 *
 * ## 为什么仍然是"黑底 + 加法混合"
 *
 * 设计稿要求无背景发光；而**几乎全透明的贴图 `TextureResource.create` 会报
 * `INVALID_CONTENT`**（KB C30）。加法混合下黑色 ⇔ 透明，所以 alpha 恒 255、亮度写进 RGB。
 *
 * ## 为什么还要画中央那颗球
 *
 * 球是"整组面板旋转"的把手（用户 2026-11-03 拍板：取消滑块，改成握持球在隐形圆轨上拖）。
 * 它是一个**朝向眼睛的四边形**贴一张径向渐变图，而不是真球体网格：
 * 2.2° 的角尺寸下两者肉眼无法区分，而四边形可复用 [HudPanelEntity] 的创建 / 上传链路，
 * 少一套实体、少一份渲染资源。命中判定本来就是按"视线与球心方向的夹角"算的，
 * 与它用球体还是四边形无关。
 *
 * ## 线程
 *
 * 只在**渲染线程**调用：产出的位图会被立刻注册成 GPU 贴图（调用方负责回收）。
 *
 * @param typeface 字体（一次选定、长期复用）
 */
class HudDeckRasterizer(private val typeface: Typeface = HudPanelRasterizer.chooseTypeface()) {

    /*
     * 线程约定：三个 `render*` 方法都是 `@Synchronized`。
     * 它们复用了同一组可变 `Paint`（字号 / 颜色每行重设），而 HUD 贴图的上传已改为
     * 在后台线程光栅化（冷启动首帧 5 s 的主因）。没有这把锁，主线程顺手重画一次
     * 就会让后台正在画的那一张出现字号 / 颜色串味（画面表现为某行文字错色）。
     * 三个方法共用一把锁：代价是序列化，但同一时刻本来也只有一张要画。
     */

    /** 主文字画笔；颜色每行按亮度重设。 */
    private val textPaint =
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = this@HudDeckRasterizer.typeface
            color = HudPanelSpec.PRIMARY_COLOR_ARGB
        }

    /** 装饰线（左侧竖条、标题分隔线）；只用亮度，不带 alpha。 */
    private val rulePaint = Paint(Paint.ANTI_ALIAS_FLAG)

    /**
     * 画一块面板。
     *
     * @param content 该槽位的内容
     * @return 640 × 288 的位图（**调用方负责 `recycle()`**）
     */
    @Synchronized
    fun render(content: HudPanelContent): Bitmap {
        val bitmap =
            Bitmap.createBitmap(
                HudDeckSpec.PANEL_TEXTURE_WIDTH_PX,
                HudDeckSpec.PANEL_TEXTURE_HEIGHT_PX,
                Bitmap.Config.ARGB_8888,
            )
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.BLACK)

        val baseColor = if (content.isAlert) HudPanelSpec.ALERT_COLOR_ARGB else HudPanelSpec.PRIMARY_COLOR_ARGB
        val contentRightPx = HudDeckSpec.PANEL_TEXTURE_WIDTH_PX - HudDeckLayout.PANEL_RIGHT_PADDING_PX

        // 竖条**不画在贴图里**：它是面板滑进滑出的"门框"，必须留在原地不动。
        // 画进贴图就会跟着面板一起平移，看起来只是面板上的一道装饰杠（2026-11-04 改）。
        // 竖线由 `hud/adapter/HudSolidQuadEntity` 那个独立实体负责，见 `HudDeckPortal`。

        // 标题
        textPaint.textSize = TITLE_TEXT_PX
        textPaint.color = colorAt(1f, baseColor)
        canvas.drawText(
            fitText(content.title, contentRightPx - HudDeckLayout.CONTENT_LEFT_PX, TITLE_TEXT_PX),
            HudDeckLayout.CONTENT_LEFT_PX,
            HudDeckLayout.TITLE_BASELINE_PX,
            textPaint,
        )

        // 标题下分隔线：由标题宽度决定，不横贯整块（横贯会像"一条表格线"）
        rulePaint.color = colorAt(0.35f, baseColor)
        canvas.drawRect(
            HudDeckLayout.CONTENT_LEFT_PX,
            HudDeckLayout.RULE_Y_PX,
            contentRightPx,
            HudDeckLayout.RULE_Y_PX + 1f,
            rulePaint,
        )

        content.lines.take(HudDeckLayout.MAX_LINE_COUNT).forEachIndexed { index, line ->
            val top = HudDeckLayout.ROWS_TOP_PX + index * HudDeckLayout.ROW_HEIGHT_PX
            textPaint.textSize = LABEL_TEXT_PX
            textPaint.color = colorAt(HudPanelSpec.LABEL_BRIGHTNESS, baseColor)
            canvas.drawText(line.label, HudDeckLayout.CONTENT_LEFT_PX, top + VALUE_TEXT_PX, textPaint)

            val valueLeft = HudDeckLayout.CONTENT_LEFT_PX + HudDeckLayout.LABEL_COLUMN_PX
            val marker = if (line.locked) "● " else ""
            textPaint.textSize = VALUE_TEXT_PX
            textPaint.color = colorAt(1f, baseColor)
            canvas.drawText(
                fitText(marker + line.value, contentRightPx - valueLeft, VALUE_TEXT_PX),
                valueLeft,
                top + VALUE_TEXT_PX,
                textPaint,
            )

            line.note?.let { note ->
                textPaint.textSize = NOTE_TEXT_PX
                textPaint.color = colorAt(HudPanelSpec.NOTE_BRIGHTNESS, baseColor)
                canvas.drawText(
                    fitText(note, contentRightPx - valueLeft, NOTE_TEXT_PX),
                    valueLeft,
                    top + VALUE_TEXT_PX + NOTE_LINE_GAP_PX,
                    textPaint,
                )
            }
        }
        return bitmap
    }

    /**
     * 画中央那颗球的贴图（径向渐变：中心亮、边缘黑）。
     *
     * 因为叠加在加法混合上，边缘为黑就等价于"边缘透明"，
     * 不需要也不允许真的用 alpha（见类注释的 `INVALID_CONTENT` 坑）。
     *
     * @return 128 × 128 的位图（**调用方负责 `recycle()`**）
     */
    @Synchronized
    fun renderHubBall(): Bitmap {
        val sizePx = HUB_TEXTURE_PX
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.BLACK)
        val centerX = sizePx / 2f
        val centerY = sizePx / 2f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader =
            RadialGradient(
                centerX,
                centerY,
                sizePx / 2f,
                intArrayOf(
                    colorAt(1f),
                    colorAt(0.85f),
                    colorAt(0.25f),
                    Color.BLACK,
                    Color.BLACK,
                ),
                floatArrayOf(0f, 0.34f, 0.46f, 0.52f, 1f),
                Shader.TileMode.CLAMP,
            )
        canvas.drawCircle(centerX, centerY, sizePx / 2f, paint)
        return bitmap
    }

    /**
     * 画**指向光标**的贴图：中心实心点 + 一圈细环。
     *
     * ## 为什么是"点 + 环"而不是只一个点
     *
     * 光标的背景可能是亮面板，也可能是一颗星。只有实心点时，落在亮处会"糊进去"看不出来；
     * 只有环时，落在暗处中心会显得空。环 + 点两件一起，任何背景上都认得出"这是落点"。
     *
     * 加法混合 ⇒ 黑色即透明（见 [renderHubBall] 的同一条理由），alpha 恒 255。
     *
     * @return [CURSOR_TEXTURE_PX] 见方的位图（**调用方负责 `recycle()`**）
     */
    @Synchronized
    fun renderPointerDot(): Bitmap {
        val sizePx = CURSOR_TEXTURE_PX
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.BLACK)
        val center = sizePx / 2f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        // 外环：细、亮，负责"在任何背景上都看得见"
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = sizePx * CURSOR_RING_STROKE_RATIO
        paint.color = colorAt(0.85f)
        canvas.drawCircle(center, center, sizePx * CURSOR_RING_RADIUS_RATIO, paint)

        // 中心点：径向渐变收边，避免在暗背景上变成一个硬邦邦的方块
        paint.style = Paint.Style.FILL
        paint.shader =
            RadialGradient(
                center,
                center,
                sizePx * CURSOR_DOT_RADIUS_RATIO,
                intArrayOf(colorAt(1f), colorAt(0.9f), Color.BLACK),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP,
            )
        canvas.drawCircle(center, center, sizePx * CURSOR_DOT_RADIUS_RATIO, paint)
        return bitmap
    }

    /**
     * 把一行字裁到可用宽度内（超宽先缩字号，仍放不下再截断加省略号）。
     *
     * @param text 原始文本
     * @param maxWidthPx 可用宽度（像素）
     * @param textSizePx 起始字号（像素）
     */
    private fun fitText(text: String, maxWidthPx: Float, textSizePx: Float): String {
        if (text.isEmpty()) return text
        val previous = textPaint.textSize
        textPaint.textSize = textSizePx
        var fitted = text
        if (textPaint.measureText(text) > maxWidthPx) {
            var size = textSizePx
            while (size > MIN_TEXT_PX && textPaint.measureText(text) > maxWidthPx) {
                size -= 2f
                textPaint.textSize = size
            }
            if (textPaint.measureText(text) > maxWidthPx) {
                var end = text.length
                while (end > 1 && textPaint.measureText(text.substring(0, end) + "…") > maxWidthPx) {
                    end--
                }
                fitted = text.substring(0, end) + "…"
            }
        }
        textPaint.textSize = previous
        return fitted
    }

    /**
     * 由"亮度"与"基色"得到实际颜色（alpha 恒 255，亮度写进 RGB）。
     *
     * @param brightness 0..1 的亮度倍率
     * @param baseColor 基色（只用它的 RGB）
     */
    private fun colorAt(brightness: Float, baseColor: Int = HudPanelSpec.PRIMARY_COLOR_ARGB): Int {
        val scale = brightness.coerceIn(0f, 1f)
        val red = (Color.red(baseColor) * scale).toInt().coerceIn(0, 255)
        val green = (Color.green(baseColor) * scale).toInt().coerceIn(0, 255)
        val blue = (Color.blue(baseColor) * scale).toInt().coerceIn(0, 255)
        return Color.argb(255, red, green, blue)
    }

    companion object {

        /** 标题字号（像素）。 */
        private const val TITLE_TEXT_PX = 24f

        /** 标签字号（像素）。 */
        private const val LABEL_TEXT_PX = 17f

        /** 主读数字号（像素）。 */
        private const val VALUE_TEXT_PX = 22f

        /** 次读数字号（像素）。 */
        private const val NOTE_TEXT_PX = 15f

        /** 主读数与次读数之间的行距（像素）。 */
        private const val NOTE_LINE_GAP_PX = 24f

        /** 收缩字号的下限（像素）。 */
        private const val MIN_TEXT_PX = 13f

        /** 中央球贴图边长（像素）。 */
        private const val HUB_TEXTURE_PX = 128

        /** 指向光标贴图边长（像素）。64 对 0.7° 的角尺寸已经足够（屏上约 20 px）。 */
        private const val CURSOR_TEXTURE_PX = 64

        /** 光标外环半径占贴图半边的比例：留 10% 边距，环形不会被裁掉。 */
        private const val CURSOR_RING_RADIUS_RATIO = 0.40f

        /** 光标外环线宽占贴图边长的比例：细环才不像"实心圆"。 */
        private const val CURSOR_RING_STROKE_RATIO = 0.045f

        /** 中心点半径占贴图半边的比例。 */
        private const val CURSOR_DOT_RADIUS_RATIO = 0.16f

        /**
         * 日志用：把一块面板的内容打成一行。
         *
         * @param slot 槽位（写进前缀，便于多块面板同时判读）
         * @param content 内容
         */
        fun describe(slot: HudPanelSlot, content: HudPanelContent): String =
            String.format(Locale.US, "%s %dx%d 行=%d", slot.displayName, HudDeckSpec.PANEL_TEXTURE_WIDTH_PX, HudDeckSpec.PANEL_TEXTURE_HEIGHT_PX, content.lines.size) +
                " · " + content.readout()
    }
}
