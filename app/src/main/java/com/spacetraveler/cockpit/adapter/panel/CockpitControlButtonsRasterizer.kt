package com.spacetraveler.cockpit.adapter.panel

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import com.spacetraveler.cockpit.CockpitControlLayout
import com.spacetraveler.cockpit.CockpitControlLayout.Button
import com.spacetraveler.cockpit.CockpitControlLayout.Panel
import com.spacetraveler.cockpit.CockpitControlVisual
import com.spacetraveler.cockpit.CockpitStickMode
import com.spacetraveler.hud.HudPanelRasterizer

/**
 * 座舱按钮面的**贴图绘制**（Android Canvas，零 SDK）。
 *
 * 画布坐标与命中判据共用 [CockpitControlLayout] 的归一化矩形：这里画在哪、
 * `buttonAt` 就判在哪。颜色沿用 HUD 的加法混合口径（黑 = 透明，越亮越可见）。
 * 视觉状态本身是领域类型（[CockpitControlVisual]），本文件只负责把它画出来。
 */
object CockpitControlButtonsRasterizer {

    /** 速度按钮的琥珀色（与指向光标 / HUD 强调色同族）。 */
    private val SPEED_COLOR = Color.rgb(255, 208, 116)

    /** 模式按钮的青色（与确认类动作同族，和速度按钮区分开）。 */
    private val MODE_COLOR = Color.rgb(96, 224, 196)

    /** 置灰：低饱和冷灰。 */
    private val DISABLED_COLOR = Color.rgb(96, 104, 116)

    /**
     * 画一张面板贴图。
     *
     * @param panel 面板（决定尺寸与按钮集合）
     * @param visual 本帧视觉状态
     * @return 新位图；调用方负责上传与回收
     */
    fun render(panel: Panel, visual: CockpitControlVisual): Bitmap {
        val widthPx =
            when (panel) {
                Panel.THROTTLE -> CockpitControlLayout.THROTTLE_TEXTURE_WIDTH_PX
                Panel.STICK -> CockpitControlLayout.STICK_TEXTURE_WIDTH_PX
            }
        val heightPx = CockpitControlLayout.TEXTURE_HEIGHT_PX
        val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.TRANSPARENT)
        val typeface = HudPanelRasterizer.chooseTypeface()
        val baseColor = if (panel == Panel.STICK) MODE_COLOR else SPEED_COLOR
        for (button in CockpitControlLayout.buttonsOf(panel)) {
            val bounds = CockpitControlLayout.chipBounds(panel, button) ?: continue
            val rect =
                RectF(
                    bounds.u0 * widthPx,
                    bounds.v0 * heightPx,
                    bounds.u1 * widthPx,
                    bounds.v1 * heightPx,
                )
            drawChip(
                canvas = canvas,
                rect = rect,
                label = CockpitControlLayout.label(button, visual.mode),
                color = baseColor,
                typeface = typeface,
                hovered = visual.hovered == button,
                pressed = visual.pressed == button,
                enabled = button in visual.enabled,
            )
        }
        return bitmap
    }

    /**
     * 画一枚芯片（圆角填充 + 描边 + 居中文案）。
     *
     * | 状态 | 填充 alpha | 描边 | 文字 |
     * | --- | --- | --- | --- |
     * | 常态 | 40 | 3 px | 本色 |
     * | 悬停 | 100 | 5 px / 提亮 20% | 提亮 |
     * | 按下 | 200 | 6 px / 提亮 35% | 提亮 + 加粗 |
     * | 不可用 | 18 | 2 px / 冷灰 | 冷灰 |
     */
    private fun drawChip(
        canvas: Canvas,
        rect: RectF,
        label: String,
        color: Int,
        typeface: Typeface?,
        hovered: Boolean,
        pressed: Boolean,
        enabled: Boolean,
    ) {
        val accent = if (enabled) color else DISABLED_COLOR
        val fill =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = accent
                alpha =
                    when {
                        !enabled -> 18
                        pressed -> 200
                        hovered -> 100
                        else -> 40
                    }
                style = Paint.Style.FILL
            }
        canvas.drawRoundRect(rect, 16f, 16f, fill)
        val stroke =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color =
                    if (enabled && (hovered || pressed)) {
                        brighten(accent, if (pressed) 1.35f else 1.2f)
                    } else {
                        accent
                    }
                style = Paint.Style.STROKE
                strokeWidth =
                    when {
                        !enabled -> 2f
                        pressed -> 6f
                        hovered -> 5f
                        else -> 3f
                    }
            }
        canvas.drawRoundRect(rect, 16f, 16f, stroke)
        val text =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color =
                    if (enabled && (hovered || pressed)) brighten(accent, 1.25f) else accent
                textSize = if (pressed) 48f else 46f
                textAlign = Paint.Align.CENTER
                this.typeface =
                    if (pressed) Typeface.create(typeface, Typeface.BOLD) else typeface
            }
        val baseline = rect.centerY() - (text.ascent() + text.descent()) / 2f
        canvas.drawText(label, rect.centerX(), baseline, text)
    }

    /** 逐通道提亮（钳到 255），保持 alpha。 */
    private fun brighten(argb: Int, scale: Float): Int {
        val r = (Color.red(argb) * scale).toInt().coerceAtMost(255)
        val g = (Color.green(argb) * scale).toInt().coerceAtMost(255)
        val b = (Color.blue(argb) * scale).toInt().coerceAtMost(255)
        return Color.argb(Color.alpha(argb), r, g, b)
    }
}
