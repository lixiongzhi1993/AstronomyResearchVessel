package com.spacetraveler.egress.adapter

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import com.spacetraveler.egress.EgressPrompt
import com.spacetraveler.egress.EgressPromptButton
import com.spacetraveler.egress.EgressPromptKind
import com.spacetraveler.hud.HudPanelRasterizer

/**
 * 出舱 / 回舱确认弹窗的**贴图绘制**（Android Canvas，零 SDK）。
 *
 * 版面与命中判据共用 [EgressPrompt] 的归一化常量：这里画按钮的位置，
 * 与 `EgressPrompt.buttonAt` 判的位置必须来自同一组数，否则会"看得见点不中"。
 *
 * ## 为什么贴图是 512×256
 *
 * 弹窗物理尺寸 0.56 × 0.28 m，2:1；512×256 在 0.9 m 处约 4.4 px/度，
 * 中文标题 36 px 足够清楚，也不会让一次 Canvas 绘制超过几十毫秒。
 * 面板背景故意用深蓝而不是纯黑：HUD 面板是加法混合，纯黑等于不画，
 * 深蓝至少给标题一块可读的底。
 */
object EgressPromptRasterizer {

    /** 贴图宽度（像素）。 */
    const val TEXTURE_WIDTH_PX: Int = 512

    /** 贴图高度（像素）。 */
    const val TEXTURE_HEIGHT_PX: Int = 256

    /** 背景色（加法混合下的"底色"）。 */
    private val BACKGROUND = Color.rgb(22, 28, 42)

    /** 边框 / 标题色。 */
    private val BORDER = Color.rgb(255, 208, 116)
    private val TITLE = Color.rgb(255, 248, 232)
    private val HINT = Color.rgb(176, 196, 220)

    /** 取消按钮的冷灰、确认按钮的青色。 */
    private val CANCEL = Color.rgb(120, 132, 148)
    private val CONFIRM = Color.rgb(96, 224, 196)

    /**
     * 画一张弹窗贴图。
     *
     * @param kind 出舱 / 回舱（决定标题与副标题）
     * @param hovered 本帧被指着的按钮（描边加粗变亮 —— 用户 2026-12-07 需求第 2 条）
     * @param pressed 本帧按下反馈里的按钮（整块填充）
     * @return 新位图；调用方负责上传与回收（[com.spacetraveler.hud.adapter.HudPanelEntity] 会回收）
     */
    fun render(
        kind: EgressPromptKind,
        hovered: EgressPromptButton? = null,
        pressed: EgressPromptButton? = null,
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(TEXTURE_WIDTH_PX, TEXTURE_HEIGHT_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val typeface = HudPanelRasterizer.chooseTypeface()
        canvas.drawColor(Color.TRANSPARENT)

        val pad = 10f
        val frame = RectF(pad, pad, TEXTURE_WIDTH_PX - pad, TEXTURE_HEIGHT_PX - pad)
        val background =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = BACKGROUND
                style = Paint.Style.FILL
            }
        canvas.drawRoundRect(frame, 18f, 18f, background)
        val border =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = BORDER
                style = Paint.Style.STROKE
                strokeWidth = 4f
            }
        canvas.drawRoundRect(frame, 18f, 18f, border)

        val title =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = TITLE
                textSize = 38f
                textAlign = Paint.Align.CENTER
                this.typeface = typeface
            }
        canvas.drawText(EgressPrompt.titleOf(kind), TEXTURE_WIDTH_PX / 2f, 74f, title)
        val hint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = HINT
                textSize = 21f
                textAlign = Paint.Align.CENTER
                this.typeface = typeface
            }
        canvas.drawText(EgressPrompt.hintOf(kind), TEXTURE_WIDTH_PX / 2f, 112f, hint)

        // 按钮位置直接由归一化常量换到像素：与 EgressPrompt.buttonAt 同一组数
        val gapLeft = EgressPrompt.BUTTON_GAP_U - EgressPrompt.BUTTON_GAP_HALF_WIDTH_U
        val gapRight = EgressPrompt.BUTTON_GAP_U + EgressPrompt.BUTTON_GAP_HALF_WIDTH_U
        val top = EgressPrompt.BUTTON_TOP_V * TEXTURE_HEIGHT_PX
        val bottom = EgressPrompt.BUTTON_BOTTOM_V * TEXTURE_HEIGHT_PX
        val cancelRect =
            RectF(
                36f,
                top,
                gapLeft * TEXTURE_WIDTH_PX,
                bottom,
            )
        val confirmRect =
            RectF(
                gapRight * TEXTURE_WIDTH_PX,
                top,
                TEXTURE_WIDTH_PX - 36f,
                bottom,
            )
        drawButton(
            canvas = canvas,
            rect = cancelRect,
            label = "取消",
            color = CANCEL,
            typeface = typeface,
            hovered = hovered == EgressPromptButton.CANCEL,
            pressed = pressed == EgressPromptButton.CANCEL,
        )
        drawButton(
            canvas = canvas,
            rect = confirmRect,
            label = "确认",
            color = CONFIRM,
            typeface = typeface,
            hovered = hovered == EgressPromptButton.CONFIRM,
            pressed = pressed == EgressPromptButton.CONFIRM,
        )
        return bitmap
    }

    /**
     * 画一个按钮（描边 + 文字），带三种可读状态。
     *
     * | 状态 | 填充 | 描边 | 文字 |
     * | --- | --- | --- | --- |
     * | 常态 | alpha 48 | 3 px / 本色 | 本色 |
     * | 悬停 | alpha 96 | 5 px / 提亮 25% | 提亮 |
     * | 按下 | alpha 190 | 6 px / 最亮 | 提亮 + 更粗 |
     *
     * 加法混合下"更亮"比"更深"更容易读：弹窗背景是深蓝，压暗等于看不见。
     */
    private fun drawButton(
        canvas: Canvas,
        rect: RectF,
        label: String,
        color: Int,
        typeface: android.graphics.Typeface?,
        hovered: Boolean,
        pressed: Boolean,
    ) {
        val fill =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color
                alpha = if (pressed) 190 else if (hovered) 96 else 48
                style = Paint.Style.FILL
            }
        canvas.drawRoundRect(rect, 12f, 12f, fill)
        val strokeColor = if (hovered || pressed) brighten(color, if (pressed) 1.35f else 1.2f) else color
        val stroke =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = strokeColor
                style = Paint.Style.STROKE
                strokeWidth = if (pressed) 6f else if (hovered) 5f else 3f
            }
        canvas.drawRoundRect(rect, 12f, 12f, stroke)
        val text =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = if (hovered || pressed) brighten(color, 1.25f) else color
                textSize = if (pressed) 32f else 30f
                textAlign = Paint.Align.CENTER
                this.typeface =
                    if (pressed) {
                        android.graphics.Typeface.create(typeface, android.graphics.Typeface.BOLD)
                    } else {
                        typeface
                    }
            }
        val baseline = rect.centerY() - (text.ascent() + text.descent()) / 2f
        canvas.drawText(label, rect.centerX(), baseline, text)
    }

    /**
     * 把颜色按倍数提亮（逐通道钳到 255）。
     *
     * @param argb 原色（含 alpha，输出保持原 alpha）
     * @param scale 提亮倍数（> 1 才提亮）
     */
    private fun brighten(argb: Int, scale: Float): Int {
        val r = ((Color.red(argb) * scale).toInt()).coerceAtMost(255)
        val g = ((Color.green(argb) * scale).toInt()).coerceAtMost(255)
        val b = ((Color.blue(argb) * scale).toInt()).coerceAtMost(255)
        return Color.argb(Color.alpha(argb), r, g, b)
    }
}
