package com.spacetraveler.cockpit.adapter

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.spacetraveler.cockpit.CockpitThrottleMotion
import com.spacetraveler.cockpit.adapter.panel.CockpitControlPanelEntity
import com.spacetraveler.drive.ThrottleStroke
import com.spacetraveler.math.Vec3
import kotlin.math.roundToInt

/** v3 甲板高度 46 mm。右槽外缘 x=90 mm，护轨始于 142.5 mm，正好留出内侧读数带。 */
internal object ThrottleScale {
    private const val WIDTH_MM = 50
    // 前后各预留 20 mm 给特殊档引线和文字。中线可走的部分严格等于滑架全行程。
    private const val HEIGHT_MM = 180
    private const val POINTER_MM = 10
    private const val PX_PER_MM = 6

    // 每秒五格。两侧独立分格，固定 Min、机械中位和 Max 的实际杆位。
    private const val TICKS_PER_SECOND = 5
    private val rearTicks = (ThrottleStroke.REAR_SECONDS * TICKS_PER_SECOND).roundToInt()
    private val frontTicks = (ThrottleStroke.FRONT_SECONDS * TICKS_PER_SECOND).roundToInt()
    internal val tickRange = -rearTicks..frontTicks

    fun attach(content: SpatialViewContent, model: Entity, slide: Entity): List<CockpitControlPanelEntity> {
        fun decal(parent: Entity, name: String, width: Int, height: Int, draw: (Canvas) -> Unit): CockpitControlPanelEntity? {
            val w = width / 1000f
            val h = height / 1000f
            val panel = CockpitControlPanelEntity.create(content, parent, name, w, h) {
                val bitmap = Bitmap.createBitmap(width * PX_PER_MM, height * PX_PER_MM, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bitmap)
                canvas.scale(PX_PER_MM.toFloat(), PX_PER_MM.toFloat())
                draw(canvas)
                bitmap
            } ?: return null
            panel.applyLocalPose(
                centerLocalM = Vec3(0.091f + w / 2f, 0.0466f, 0f),
                upLocal = Vec3(0f, 0f, -1f),
                toEyeLocal = Vec3.UP,
                widthM = w,
                heightM = h,
            )
            return panel
        }

        // 滑架只沿 Z 平移，指针继承实际行程和卡位震动，无须逐帧重画或另算手位。
        return listOfNotNull(
            decal(model, "ThrottleScale", WIDTH_MM, HEIGHT_MM, ::drawScale),
            decal(slide, "ThrottlePointer", POINTER_MM, POINTER_MM, ::drawPointer),
        )
    }

    /** 贴图纵坐标以毫米计。中心与滑架原点对齐，端点取滑架中心极限，不取槽的端面。 */
    internal fun scaleYmm(lever: Float): Float =
        HEIGHT_MM / 2f + CockpitThrottleMotion.slideOffsetM(lever) * 1000f

    internal fun tickYmm(index: Int): Float {
        val count = if (index < 0) rearTicks else frontTicks
        return scaleYmm(ThrottleStroke.position(index.toFloat() / count))
    }

    private fun drawScale(canvas: Canvas) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.DEFAULT_BOLD
            textSize = 11f
        }
        fun label(text: String, center: Float) {
            canvas.drawText(text, 25f, center - (paint.ascent() + paint.descent()) / 2f, paint)
        }

        paint.color = Color.rgb(108, 224, 255)
        paint.strokeWidth = 0.9f
        canvas.drawLine(11f, scaleYmm(1f), 11f, scaleYmm(0f), paint)
        for (i in tickRange) {
            val center = tickYmm(i)
            val major = i % TICKS_PER_SECOND == 0
            paint.strokeWidth = if (major) 1.6f else 1f
            paint.color = if (i == 0) Color.WHITE else Color.rgb(108, 224, 255)
            canvas.drawLine(11f, center, if (major) 22f else 17f, center, paint)
            when (i) {
                tickRange.first -> label("Min", center)
                0 -> label("0", center)
                tickRange.last -> label("Max", center)
            }
        }

        // 特殊区仅宽 4.2 / 5.6 mm，折线从实际端点引出，避免两行文字相叠。
        fun detent(lever: Float, offset: Float, text: String, tint: Int) {
            val end = scaleYmm(lever)
            paint.color = tint
            canvas.drawLine(11f, end, 16f, end, paint)
            canvas.drawLine(16f, end, 22f, end + offset, paint)
            label(text, end + offset)
        }
        detent(1f, -10f, "O/D", Color.rgb(255, 108, 76))
        detent(0f, 10f, "DN", Color.rgb(255, 181, 53))
    }

    private fun drawPointer(canvas: Canvas) {
        val arrow = Path().apply {
            moveTo(0f, 0f)
            lineTo(10f, 5f)
            lineTo(0f, 10f)
            close()
        }
        canvas.drawPath(arrow, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(255, 245, 102) })
    }
}
