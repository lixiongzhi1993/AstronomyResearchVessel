package com.spacetraveler.media

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import java.util.Locale

/**
 * 沉浸播放控制条的贴图内容（纯数据）。
 *
 * 贴图只在**这个结构变化时**重画：它同时是"要不要重传一张 1024×178"的去重键
 * （每帧重建贴图会把空间渲染池吃满，见 KB C50）。
 *
 * @param playing 是否正在播放（决定中间按钮画 ▶ 还是 ❚❚）
 * @param positionFraction 已播比例 0..1
 * @param clockText 形如 `1:23 / 4:56`
 * @param volumePercent 音量 0..100
 * @param projectionLabel 投影短名（`平面` / `180°` / `360°`）
 * @param hovered 本帧指针停着的按钮；`null` = 没停在任何按钮上
 * @param pressed 本帧按下的按钮（只亮一帧，随后由 [MediaBarState.keepAlive] 维持）
 * @param durationMs 片长（毫秒）；`0` = 还没读到，进度条画成禁用色
 */
data class MediaBarContent(
    val playing: Boolean,
    val positionFraction: Float,
    val clockText: String,
    val volumePercent: Int,
    val projectionLabel: String,
    val hovered: MediaBarAction?,
    val pressed: MediaBarAction?,
    val durationMs: Long,
) {
    /** 片长未知时进度条与 +10/−10 都不可点。 */
    val seekEnabled: Boolean get() = durationMs > 0L
}

/**
 * 把 [MediaBarContent] 画成一张贴图（Android Canvas，JVM 不可测）。
 *
 * ## 为什么是"实心深底"
 *
 * 三个候选：加法混合（黑 = 透明）、透明混合、不透明。本项目实测过
 * `BlendingMode.TRANSPARENT` 在大面积 alpha=0 的贴图上不按 alpha 做覆盖（BUG-0262），
 * 加法混合又做不出"压暗"效果 —— 而控制条恰恰**必须压暗**，否则在明亮的 360° 雪景里
 * 白字会消失。所以这里走**不透明矩形**：整条是一块深色实心条，四角不做圆角
 * （圆角要 alpha，回到同一个坑）。代价是少一点"玻璃感"，收益是任何画面上都读得清。
 *
 * ## 尺寸
 *
 * 贴图 1024×178 与物理 0.92×0.16 m 同比例（5.75:1），字形不会被拉扁。
 * 所有按钮矩形都从 [MediaBarSpec.buttons] 来，与命中判定同一份。
 */
class MediaBarRasterizer {

    /** 背景：近黑深灰，压得住任何视频画面。 */
    private val backgroundPaint =
        Paint().apply {
            isAntiAlias = true
            color = COLOR_BACKGROUND
        }

    /** 按钮常态底。 */
    private val buttonPaint =
        Paint().apply {
            isAntiAlias = true
            color = COLOR_BUTTON
        }

    /** 悬停：提亮 + 琥珀描边。 */
    private val hoverPaint =
        Paint().apply {
            isAntiAlias = true
            color = COLOR_BUTTON_HOVER
        }

    /** 按下：整块琥珀。 */
    private val pressedPaint =
        Paint().apply {
            isAntiAlias = true
            color = COLOR_ACCENT
        }

    private val borderPaint =
        Paint().apply {
            isAntiAlias = true
            style = Paint.Style.STROKE
            strokeWidth = 3f
            color = COLOR_ACCENT
        }

    private val textPaint =
        Paint().apply {
            isAntiAlias = true
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }

    private val smallTextPaint =
        Paint().apply {
            isAntiAlias = true
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL)
        }

    private val trackPaint =
        Paint().apply {
            isAntiAlias = true
            color = COLOR_TRACK
        }

    private val progressPaint =
        Paint().apply {
            isAntiAlias = true
            color = COLOR_ACCENT
        }

    /**
     * 画一张控制条贴图。
     *
     * @return 新位图（调用方负责交给 `TextureResource` 并在之后回收）
     */
    fun render(content: MediaBarContent): Bitmap {
        val width = MediaBarSpec.TEXTURE_WIDTH_PX
        val height = MediaBarSpec.TEXTURE_HEIGHT_PX
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), backgroundPaint)
        // 上下各一条细亮线：给实心块一个边界，避免在深色画面里"融进背景"
        canvas.drawRect(0f, 0f, width.toFloat(), 2f, borderPaint)
        canvas.drawRect(0f, height - 2f, width.toFloat(), height.toFloat(), borderPaint)

        MediaBarSpec.buttons.forEach { (action, rect) ->
            val left = rect.left * width
            val right = rect.right * width
            val top = rect.top * height
            val bottom = rect.bottom * height
            val bounds = RectF(left, top, right, bottom)
            val pressed = content.pressed == action
            val hovered = content.hovered == action
            val enabled = isEnabled(action, content)
            when {
                pressed -> canvas.drawRoundRect(bounds, CORNER_PX, CORNER_PX, pressedPaint)
                hovered && enabled ->
                    canvas.drawRoundRect(bounds, CORNER_PX, CORNER_PX, hoverPaint)
                else -> canvas.drawRoundRect(bounds, CORNER_PX, CORNER_PX, buttonPaint)
            }
            if (hovered && enabled) {
                canvas.drawRoundRect(bounds, CORNER_PX, CORNER_PX, borderPaint)
            }
            drawButtonContent(canvas, action, bounds, content, pressed, enabled)
        }
        return bitmap
    }

    /** 按钮是否可点：没有片长时进度类动作禁用；播放键在首帧前也可点（可能只是还没起播）。 */
    private fun isEnabled(action: MediaBarAction, content: MediaBarContent): Boolean =
        when (action) {
            MediaBarAction.SEEK_TRACK,
            MediaBarAction.SEEK_BACK,
            MediaBarAction.SEEK_FORWARD,
            -> content.seekEnabled
            else -> true
        }

    /** 画一个按钮里面的字形 / 文字。 */
    private fun drawButtonContent(
        canvas: Canvas,
        action: MediaBarAction,
        bounds: RectF,
        content: MediaBarContent,
        pressed: Boolean,
        enabled: Boolean,
    ) {
        val color =
            when {
                pressed -> COLOR_ON_ACCENT
                !enabled -> COLOR_DISABLED
                else -> COLOR_TEXT
            }
        val cx = bounds.centerX()
        val cy = bounds.centerY()
        val size = bounds.height()
        when (action) {
            MediaBarAction.PLAY_PAUSE -> {
                if (content.playing) {
                    // 暂停：两根竖条
                    val barWidth = size * 0.16f
                    val gap = size * 0.10f
                    textPaint.color = color
                    canvas.drawRect(cx - gap - barWidth, cy - size * 0.28f, cx - gap, cy + size * 0.28f, textPaint)
                    canvas.drawRect(cx + gap, cy - size * 0.28f, cx + gap + barWidth, cy + size * 0.28f, textPaint)
                } else {
                    // 播放：三角形
                    val path =
                        android.graphics.Path().apply {
                            moveTo(cx - size * 0.16f, cy - size * 0.28f)
                            lineTo(cx + size * 0.26f, cy)
                            lineTo(cx - size * 0.16f, cy + size * 0.28f)
                            close()
                        }
                    textPaint.color = color
                    canvas.drawPath(path, textPaint)
                }
            }
            MediaBarAction.SEEK_BACK -> drawLabel(canvas, "−10s", cx, cy, size, color)
            MediaBarAction.SEEK_FORWARD -> drawLabel(canvas, "+10s", cx, cy, size, color)
            MediaBarAction.VOLUME -> drawLabel(canvas, "${content.volumePercent}%", cx, cy, size, color)
            MediaBarAction.PROJECTION -> drawLabel(canvas, content.projectionLabel, cx, cy, size, color)
            MediaBarAction.EXIT -> drawLabel(canvas, "退出", cx, cy, size, color)
            MediaBarAction.SEEK_TRACK -> drawTrack(canvas, bounds, content, enabled)
        }
    }

    /** 画一行居中文字（字号按按钮高反推）。 */
    private fun drawLabel(canvas: Canvas, label: String, cx: Float, cy: Float, size: Float, color: Int) {
        textPaint.color = color
        textPaint.textSize = size * 0.34f
        // 基线：居中要减掉 ascent/descent 的一半，否则字会偏上
        val baseline = cy - (textPaint.ascent() + textPaint.descent()) / 2f
        canvas.drawText(label, cx, baseline, textPaint)
    }

    /** 画进度轨道：底槽 + 已播段 + 圆头 + 右侧时间。 */
    private fun drawTrack(canvas: Canvas, bounds: RectF, content: MediaBarContent, enabled: Boolean) {
        val fraction = content.positionFraction.coerceIn(0f, 1f)
        val trackHeight = bounds.height() * 0.16f
        val trackTop = bounds.centerY() - trackHeight / 2f
        // 右侧留 30% 给时间文字，轨道只占左边 70%
        val trackRight = bounds.left + bounds.width() * 0.70f
        val track = RectF(bounds.left, trackTop, trackRight, trackTop + trackHeight)
        canvas.drawRoundRect(track, trackHeight / 2f, trackHeight / 2f, trackPaint)
        val played = RectF(track.left, track.top, track.left + track.width() * fraction, track.bottom)
        progressPaint.color = if (enabled) COLOR_ACCENT else COLOR_DISABLED
        canvas.drawRoundRect(played, trackHeight / 2f, trackHeight / 2f, progressPaint)
        // 圆头：让"拖到哪"一眼可见
        canvas.drawCircle(played.right, played.centerY(), trackHeight * 0.95f, progressPaint)
        smallTextPaint.color = if (enabled) COLOR_TEXT else COLOR_DISABLED
        smallTextPaint.textSize = bounds.height() * 0.26f
        smallTextPaint.textAlign = Paint.Align.RIGHT
        val baseline = bounds.centerY() - (smallTextPaint.ascent() + smallTextPaint.descent()) / 2f
        canvas.drawText(content.clockText, bounds.right, baseline, smallTextPaint)
    }

    /** 投影名 → 控制条上的短标签（`平面` / `180°` / `360°` 这类）。 */
    fun projectionLabel(projection: MediaProjection): String =
        when (projection) {
            MediaProjection.FLAT_MONO, MediaProjection.FLAT_SBS, MediaProjection.FLAT_TB -> "平面"
            MediaProjection.PANORAMA_180, MediaProjection.PANORAMA_180_SBS -> "180°"
            MediaProjection.PANORAMA_360 -> "360°"
        }

    /** 毫秒 → `分:秒`（与 `MediaControlBar` 同口径，0 显示 `0:00`）。 */
    fun clockText(positionMs: Long, durationMs: Long): String {
        val total = (positionMs.coerceAtLeast(0L) / 1000L)
        return String.format(
            Locale.US,
            "%d:%02d / %d:%02d",
            total / 60L,
            total % 60L,
            (durationMs.coerceAtLeast(0L) / 1000L) / 60L,
            (durationMs.coerceAtLeast(0L) / 1000L) % 60L,
        )
    }

    private companion object {
        /** 按钮圆角（像素）：0.02 m ≈ 22 px。 */
        const val CORNER_PX = 18f

        /** 背景近黑（不透明）：压得住任何画面的对比度。 */
        const val COLOR_BACKGROUND = 0xFF101318.toInt()
        const val COLOR_BUTTON = 0xFF1D2229.toInt()
        const val COLOR_BUTTON_HOVER = 0xFF2A313B.toInt()
        const val COLOR_ACCENT = 0xFFFFB020.toInt()
        const val COLOR_ON_ACCENT = 0xFF14161A.toInt()
        const val COLOR_TEXT = 0xFFF4F1EA.toInt()
        const val COLOR_DISABLED = 0xFF6B7280.toInt()
        const val COLOR_TRACK = 0xFF343A44.toInt()
    }
}
