package com.spacetraveler.hud

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import java.util.Locale

/**
 * 把一份 [HudSnapshot] 画进一张**位图**（CPU 侧，不碰任何 SDK 类型）。
 *
 * ## 为什么用位图 + 四边形，而不是 Compose 面板
 *
 * 设计稿要求"**无背景、纯加法发光**"。Compose 面板是一块不透明的渲染面，
 * 压在窗外星空上必然带一块底（观感立刻从"头盔 HUD"变成"贴了一张玻璃片"）。
 * 位图 + `BlendingMode.ADD` 则天然满足：**黑色不发光**，只有字亮起来。
 *
 * ## 为什么背景必须是纯黑而不是透明
 *
 * 实测坑：**几乎全透明的位图 `TextureResource.create` 会报 `INVALID_CONTENT`**
 * （`StarGlareTexture.kt`、KB C30）。加法混合下黑色与透明等价，所以这里把
 * alpha 写成 255、亮度写进 RGB —— 与星点 / 日冕贴图同一约定。
 *
 * ## 排版常量全部来自 [HudPanelSpec]
 *
 * 尤其是"每一行画在哪个 y"：它必须与 [HudPanelLayout] 判注视命中的那一组数**完全一致**，
 * 否则会出现"看着第 2 行、锁到的却是第 3 颗"。本类只负责把这些数变成像素。
 *
 * ## 线程
 *
 * 只在**渲染线程**调用：产出的位图会被立刻注册成 GPU 贴图。
 *
 * @param typeface 字体（一次选定、长期复用：换字体要重建 `Paint`）
 */
class HudPanelRasterizer(private val typeface: Typeface = chooseTypeface()) {

    /** 正文画笔；颜色每行按亮度重设。 */
    private val textPaint =
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface = this@HudPanelRasterizer.typeface
            color = HudPanelSpec.PRIMARY_COLOR_ARGB
        }

    /** 装饰线（标题下的分隔线、左侧竖条、滑块轨道）；只用亮度，不带 alpha。 */
    private val rulePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = colorAt(HudPanelSpec.LABEL_BRIGHTNESS / 2f) }

    /**
     * 画展开态面板。
     *
     * @param snapshot 面板内容
     * @return 640 × 576 的位图（**调用方负责 `recycle()`**）
     */
    fun render(snapshot: HudSnapshot): Bitmap {
        val bitmap =
            Bitmap.createBitmap(
                HudPanelSpec.TEXTURE_WIDTH_PX,
                HudPanelSpec.TEXTURE_HEIGHT_PX,
                Bitmap.Config.ARGB_8888,
            )
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.BLACK)

        val baseColor = if (snapshot.isAlert) HudPanelSpec.ALERT_COLOR_ARGB else HudPanelSpec.PRIMARY_COLOR_ARGB
        val widthPx = HudPanelSpec.TEXTURE_WIDTH_PX
        val contentRightPx = widthPx - HudPanelSpec.PANEL_RIGHT_PADDING_PX

        // 左侧竖条：一条 4 px 的亮条，把"面板"与星空分开，同时不引入背景色
        rulePaint.color = colorAt(HudPanelSpec.LABEL_BRIGHTNESS, baseColor)
        canvas.drawRect(
            LEFT_RULE_X,
            HudPanelSpec.TITLE_BASELINE_PX - TITLE_TEXT_PX,
            LEFT_RULE_X + LEFT_RULE_WIDTH,
            HudPanelSpec.TEXTURE_HEIGHT_PX - 6f,
            rulePaint,
        )

        // 标题
        textPaint.textSize = TITLE_TEXT_PX
        textPaint.color = colorAt(1f, baseColor)
        canvas.drawText(snapshot.title, HudPanelSpec.CONTENT_LEFT_PX, HudPanelSpec.TITLE_BASELINE_PX, textPaint)

        // 标题下分隔线：只画到内容右边界
        rulePaint.color = colorAt(0.35f, baseColor)
        canvas.drawRect(
            HudPanelSpec.CONTENT_LEFT_PX,
            HudPanelSpec.RULE_Y_PX,
            contentRightPx,
            HudPanelSpec.RULE_Y_PX + 1f,
            rulePaint,
        )

        // 副标题（层级链）：小一号、暗一档
        textPaint.textSize = SUBTITLE_TEXT_PX
        textPaint.color = colorAt(HudPanelSpec.NOTE_BRIGHTNESS, baseColor)
        canvas.drawText(
            fitText(snapshot.subtitle, contentRightPx - HudPanelSpec.CONTENT_LEFT_PX),
            HudPanelSpec.CONTENT_LEFT_PX,
            HudPanelSpec.SUBTITLE_BASELINE_PX,
            textPaint,
        )

        // ---- ① – ⑤ 基础读数（恒 5 行） ----
        snapshot.rows.take(HudPanelSpec.BASE_ROW_COUNT).forEachIndexed { index, row ->
            val top = HudPanelSpec.ROWS_TOP_PX + index * HudPanelSpec.ROW_HEIGHT_PX
            textPaint.textSize = LABEL_TEXT_PX
            textPaint.color = colorAt(HudPanelSpec.LABEL_BRIGHTNESS, baseColor)
            canvas.drawText(row.label, HudPanelSpec.CONTENT_LEFT_PX, top + VALUE_TEXT_PX, textPaint)

            val valueLeft = HudPanelSpec.CONTENT_LEFT_PX + LABEL_COLUMN_PX
            textPaint.textSize = VALUE_TEXT_PX
            textPaint.color = colorAt(1f, baseColor)
            canvas.drawText(
                fitText(row.value, contentRightPx - valueLeft, VALUE_TEXT_PX),
                valueLeft,
                top + VALUE_TEXT_PX,
                textPaint,
            )

            row.note?.let { note ->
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

        drawAzimuthSlider(canvas, snapshot.azimuthDegrees, baseColor, contentRightPx)
        drawPlanetRows(canvas, snapshot, baseColor, contentRightPx)
        return bitmap
    }

    /**
     * 画方位滑块（面板中间那条）：说明字 + 当前角度 + 轨道 + 刻度 + 拇指。
     *
     * 为什么拇指位置由 [HudPanelSpec.azimuthFractionOf] 算而不是本地算一遍：
     * 注视命中反推方位用的是同一个函数，两边共用才不会"拖到哪、画到别处"。
     *
     * @param canvas 目标画布
     * @param azimuthDegrees 当前方位角（度）
     * @param baseColor 基色（告警时是橙色）
     * @param contentRightPx 内容右边界（像素）
     */
    private fun drawAzimuthSlider(canvas: Canvas, azimuthDegrees: Float, baseColor: Int, contentRightPx: Float) {
        val trackLeft = HudPanelSpec.CONTENT_LEFT_PX
        val trackRight = contentRightPx
        val trackY = HudPanelSpec.SLIDER_TRACK_Y_PX

        // 说明 + 当前值：左"方位"、右"+25°"
        textPaint.textSize = SLIDER_LABEL_TEXT_PX
        textPaint.color = colorAt(HudPanelSpec.LABEL_BRIGHTNESS, baseColor)
        canvas.drawText("方位", trackLeft, HudPanelSpec.SLIDER_LABEL_BASELINE_PX, textPaint)
        textPaint.color = colorAt(1f, baseColor)
        val readout = String.format(Locale.US, "%+.0f°", azimuthDegrees)
        textPaint.textSize = SLIDER_LABEL_TEXT_PX
        canvas.drawText(
            readout,
            trackRight - textPaint.measureText(readout),
            HudPanelSpec.SLIDER_LABEL_BASELINE_PX,
            textPaint,
        )

        // 轨道：一条 2 px 的暗线
        rulePaint.color = colorAt(0.30f, baseColor)
        canvas.drawRect(trackLeft, trackY - 1f, trackRight, trackY + 1f, rulePaint)

        // 刻度：0 / 0.25 / 0.5 / 0.75 / 1（正前 / 正右 / 正后 / 正左 / 正前）
        rulePaint.color = colorAt(0.22f, baseColor)
        for (index in 0..TICK_COUNT) {
            val x = trackLeft + (trackRight - trackLeft) * index / TICK_COUNT
            canvas.drawRect(x - 0.5f, trackY - TICK_HALF_HEIGHT_PX, x + 0.5f, trackY + TICK_HALF_HEIGHT_PX, rulePaint)
        }

        // 拇指
        val fraction = HudPanelSpec.azimuthFractionOf(azimuthDegrees)
        val thumbX = trackLeft + (trackRight - trackLeft) * fraction
        rulePaint.color = colorAt(1f, baseColor)
        canvas.drawRect(
            thumbX - HudPanelSpec.SLIDER_THUMB_HALF_WIDTH_PX,
            trackY - HudPanelSpec.SLIDER_THUMB_HALF_HEIGHT_PX,
            thumbX + HudPanelSpec.SLIDER_THUMB_HALF_WIDTH_PX,
            trackY + HudPanelSpec.SLIDER_THUMB_HALF_HEIGHT_PX,
            rulePaint,
        )
    }

    /**
     * 画「本系行星」分区（最多 3 行；空时写一句说明而不是留白）。
     *
     * 锁定的那一行前面加 `●` 并在右侧写"已锁定"：面板上也会锁目标，
     * 所以"哪一颗是当前目标"必须和基础读数 ① 行说的一致。
     *
     * @param canvas 目标画布
     * @param snapshot 面板内容
     * @param baseColor 基色
     * @param contentRightPx 内容右边界（像素）
     */
    private fun drawPlanetRows(canvas: Canvas, snapshot: HudSnapshot, baseColor: Int, contentRightPx: Float) {
        val rows = snapshot.planetRows.take(HudPanelSpec.MAX_PLANET_ROWS)

        textPaint.textSize = PLANET_HEADER_TEXT_PX
        textPaint.color = colorAt(HudPanelSpec.NOTE_BRIGHTNESS, baseColor)
        val header = if (rows.isEmpty()) "本系行星" else "本系行星 · ${rows.size}（注视 0.6 s 锁定）"
        canvas.drawText(
            fitText(header, contentRightPx - HudPanelSpec.CONTENT_LEFT_PX, PLANET_HEADER_TEXT_PX),
            HudPanelSpec.CONTENT_LEFT_PX,
            HudPanelSpec.PLANET_HEADER_BASELINE_PX,
            textPaint,
        )

        if (rows.isEmpty()) {
            textPaint.color = colorAt(HudPanelSpec.NOTE_BRIGHTNESS * 0.8f, baseColor)
            canvas.drawText(
                "不在行星系内",
                HudPanelSpec.CONTENT_LEFT_PX,
                HudPanelSpec.PLANET_ROWS_TOP_PX + PLANET_NAME_TEXT_PX,
                textPaint,
            )
            return
        }

        rows.forEachIndexed { index, row ->
            val top = HudPanelSpec.PLANET_ROWS_TOP_PX + index * HudPanelSpec.PLANET_ROW_HEIGHT_PX
            val marker = if (row.locked) "● " else ""
            textPaint.textSize = PLANET_NAME_TEXT_PX
            textPaint.color = colorAt(if (row.locked) 1f else 0.86f, baseColor)
            canvas.drawText(
                fitText(marker + row.name, contentRightPx - HudPanelSpec.CONTENT_LEFT_PX, PLANET_NAME_TEXT_PX),
                HudPanelSpec.CONTENT_LEFT_PX,
                top + PLANET_NAME_TEXT_PX,
                textPaint,
            )
            textPaint.textSize = PLANET_DETAIL_TEXT_PX
            textPaint.color = colorAt(HudPanelSpec.NOTE_BRIGHTNESS, baseColor)
            canvas.drawText(
                fitText(row.detailText, contentRightPx - HudPanelSpec.CONTENT_LEFT_PX, PLANET_DETAIL_TEXT_PX),
                HudPanelSpec.CONTENT_LEFT_PX,
                top + PLANET_NAME_TEXT_PX + PLANET_DETAIL_GAP_PX,
                textPaint,
            )
        }
    }

    /**
     * 画**收起态**图标：三条横线 + 一个小圆点（设计稿 §5.1）。
     *
     * 内容永远不变，所以调用方只需画一次并长期复用这张贴图。
     *
     * @return 128 × 128 的位图（**调用方负责 `recycle()`**）
     */
    @Synchronized
    fun renderCollapsedIcon(): Bitmap {
        val sizePx = COLLAPSED_ICON_PX
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.BLACK)

        rulePaint.color = colorAt(1f)
        val barLeft = sizePx * 0.16f
        val barRight = sizePx * 0.70f
        val barHeight = sizePx * 0.085f
        for (index in 0 until 3) {
            val top = sizePx * (0.26f + index * 0.17f)
            canvas.drawRect(barLeft, top, barRight, top + barHeight, rulePaint)
        }
        // 圆点：指示"这里可以展开"，也是三根线的视觉落点
        canvas.drawCircle(sizePx * 0.83f, sizePx * 0.44f, sizePx * 0.085f, rulePaint)
        return bitmap
    }

    /**
     * 把一行字裁到可用宽度内（超宽时先缩字号，仍放不下再截断加省略号）。
     *
     * @param text 原始文本
     * @param maxWidthPx 可用宽度（像素）
     * @param textSizePx 起始字号（像素）；缩到 [MIN_TEXT_PX] 仍超宽就截断
     */
    private fun fitText(text: String, maxWidthPx: Float, textSizePx: Float = VALUE_TEXT_PX): String {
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
     * 由"亮度"与"基色"得到实际颜色。
     *
     * alpha 恒为 255：加法混合下亮度靠 RGB 表达（见类注释的"不能是透明图"）。
     *
     * @param brightness 0..1 的亮度倍率
     * @param baseColor 基色（ARGB，只用它的 RGB）
     */
    private fun colorAt(brightness: Float, baseColor: Int = HudPanelSpec.PRIMARY_COLOR_ARGB): Int {
        val scale = brightness.coerceIn(0f, 1f)
        val red = (Color.red(baseColor) * scale).toInt().coerceIn(0, 255)
        val green = (Color.green(baseColor) * scale).toInt().coerceIn(0, 255)
        val blue = (Color.blue(baseColor) * scale).toInt().coerceIn(0, 255)
        return Color.argb(255, red, green, blue)
    }

    companion object {

        /**
         * 选字体：优先等宽（等宽数字不会让读数左右跳），但必须先确认它有中文字形。
         *
         * 平台上的 `monospace` 映射到 Droid Sans Mono，**不一定**带中日韩字形；
         * 缺字形时中文会画成方框（`hasGlyph` 返回 false 或宽度为 0）。
         * 那时退回 `sans-serif` —— 中文可读性优先于数字对齐，数字跳动由
         * "最多 0.25 s 重画一次 + 定宽格式"缓解。
         */
        fun chooseTypeface(): Typeface {
            val mono = Typeface.create("monospace", Typeface.NORMAL)
            val usable =
                runCatching {
                        val probe = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = mono }
                        probe.hasGlyph("导") && probe.measureText("导航") > 0f
                    }
                    .getOrDefault(false)
            return if (usable) mono else Typeface.create("sans-serif", Typeface.NORMAL)
        }

        /** 左侧竖条的横坐标。 */
        private const val LEFT_RULE_X = 12f

        /** 左侧竖条宽度（像素）。 */
        private const val LEFT_RULE_WIDTH = 4f

        /** 标签列宽度（像素）：三字标签 + 间隙。 */
        private const val LABEL_COLUMN_PX = 84f

        /** 标题字号（像素）。 */
        private const val TITLE_TEXT_PX = 26f

        /** 副标题字号（像素）。 */
        private const val SUBTITLE_TEXT_PX = 17f

        /** 标签字号（像素）。 */
        private const val LABEL_TEXT_PX = 20f

        /** 主读数字号（像素）。 */
        private const val VALUE_TEXT_PX = 24f

        /** 次读数字号（像素）。 */
        private const val NOTE_TEXT_PX = 16f

        /** 主读数与次读数之间的行距（像素）。 */
        private const val NOTE_LINE_GAP_PX = 21f

        /** 方位滑块说明字的字号（像素）。 */
        private const val SLIDER_LABEL_TEXT_PX = 18f

        /** 轨道的刻度段数（0 / 0.25 / 0.5 / 0.75 / 1 共 5 个刻度）。 */
        private const val TICK_COUNT = 4

        /** 刻度线半高（像素）。 */
        private const val TICK_HALF_HEIGHT_PX = 5f

        /** 「本系行星」标题字号（像素）。 */
        private const val PLANET_HEADER_TEXT_PX = 17f

        /** 行星名字号（像素）。 */
        private const val PLANET_NAME_TEXT_PX = 21f

        /** 行星轨道文本字号（像素）。 */
        private const val PLANET_DETAIL_TEXT_PX = 15f

        /** 行星名基线与轨道文本基线之间的距离（像素）。 */
        private const val PLANET_DETAIL_GAP_PX = 17f

        /** 收缩字号的下限（像素）：再小在 2K 舷窗上就不可读了。 */
        private const val MIN_TEXT_PX = 14f

        /** 收起态图标的贴图边长（像素）。 */
        private const val COLLAPSED_ICON_PX = 128

        /** 日志用：把面板内容与目标尺寸打成一行（"面板到底画了没有"的可判定证据）。 */
        fun describeTarget(snapshot: HudSnapshot): String =
            String.format(
                Locale.US,
                "%dx%d 行数=%d 行星行=%d 方位=%+.0f° 告警=%s",
                HudPanelSpec.TEXTURE_WIDTH_PX,
                HudPanelSpec.TEXTURE_HEIGHT_PX,
                snapshot.rows.size,
                snapshot.planetRows.size,
                snapshot.azimuthDegrees,
                snapshot.isAlert,
            )
    }
}
