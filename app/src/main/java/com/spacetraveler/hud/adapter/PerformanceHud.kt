package com.spacetraveler.hud.adapter

import com.spacetraveler.platform.removeRoomEntity
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import com.pico.spatial.core.container.SpatialViewContent
import com.spacetraveler.debug.perf.PerformanceMonitor
import com.spacetraveler.debug.perf.PerformanceReading
import com.spacetraveler.hud.HudDeckSpec
import com.spacetraveler.hud.HudPanelPose
import com.spacetraveler.hud.HudPanelRasterizer
import com.spacetraveler.hud.HudPanelSpec
import com.spacetraveler.hud.followHudPanelPose
import com.spacetraveler.hud.hudDeckPanelPose
import com.spacetraveler.math.Vec3
import java.util.Locale
import java.util.concurrent.Executor

/** HUD-5 只读，不挂碰撞体，也不进入四个交互槽的视线收起计时。 */
internal class PerformanceHud {
    private var owner: SpatialViewContent? = null
    private var panel: HudPanelEntity? = null
    private var pose: HudPanelPose? = null
    private var submitted: PerformanceReading? = null
    private var pending = false

    /** 与四角共用内容空间眼位、整组方位、仰角和阻尼。隐藏时继续跟随，停交贴图。 */
    fun place(
        content: SpatialViewContent?,
        eyeM: Vec3,
        azimuth: Float,
        elevation: Float,
        deltaSeconds: Float,
        hidden: Boolean,
        executor: Executor,
    ) {
        if (!PerformanceMonitor.running) {
            if (pose != null) close()
            return
        }
        val target = hudDeckPanelPose(eyeM, azimuth, elevation)
        val followed = followHudPanelPose(pose, target, deltaSeconds)
        pose = followed
        if (hidden || content == null) {
            panel?.setVisible(false)
            return
        }
        val width = HudDeckSpec.panelWidthMeters()
        val height = width * HEIGHT / WIDTH
        val quad = panel ?: HudPanelEntity.create(content, "HudPanel-HUD_5", width, height)?.also {
            owner = content
            panel = it
            it.setVisible(false)
        } ?: return
        quad.applyPose(followed, width, height)
        quad.setVisible(quad.textureSize != null)
        val reading = PerformanceMonitor.latest
        if (!pending && (reading !== submitted || quad.textureSize == null)) {
            pending = quad.uploadAsync({ render(reading) }, executor)
            if (pending) submitted = reading
        }
    }

    /** 由宿主在其他面板未占用本帧换绑额度时调用。 */
    fun pump() {
        if (!pending) return
        when (panel?.pumpPendingUpload()) {
            HudPanelEntity.UploadOutcome.BOUND -> pending = false
            HudPanelEntity.UploadOutcome.FAILED -> {
                pending = false
                submitted = null
            }
            else -> Unit
        }
    }

    /** 供 hud status 检查可见性和方位，不输出局域网凭据。 */
    fun status(): String = "hud-5=" + (panel?.describeTransform() ?: "off")

    /** 关闭设置时移除实体，让反复启停不会积累隐藏面板。 */
    fun close() {
        panel?.let {
            it.setVisible(false)
            runCatching { owner?.removeRoomEntity(it.entity) }
            it.close()
        }
        panel = null
        owner = null
        pose = null
        submitted = null
        pending = false
    }

    companion object {
        private const val WIDTH = HudDeckSpec.PANEL_TEXTURE_WIDTH_PX
        private const val HEIGHT = 344

        /** 两列之间留出准星位置，黑色在 HUD 的加法混合下透明。 */
        private fun render(reading: PerformanceReading?): Bitmap {
            val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(Color.BLACK)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = HudPanelRasterizer.chooseTypeface()
                color = HudPanelSpec.PRIMARY_COLOR_ARGB
                textSize = 23f
            }
            canvas.drawText("HUD-5    /    PERFORMANCE", 16f, 30f, paint)
            paint.textAlign = Paint.Align.RIGHT
            paint.textSize = 19f
            canvas.drawText("LOW   ${reading?.rates?.tailCount ?: 0} / 4096", 624f, 30f, paint)
            canvas.drawLine(16f, 42f, 624f, 42f, paint)

            fun cell(row: Int, right: Boolean, label: String, number: Number?, suffix: String = "") {
                val left = if (right) 356f else 16f
                val y = 84f + row * 57f
                paint.color = HudPanelSpec.PRIMARY_COLOR_ARGB
                paint.textAlign = Paint.Align.LEFT
                paint.textSize = 22f
                canvas.drawText(label, left, y, paint)
                paint.textAlign = Paint.Align.RIGHT
                paint.textSize = if (row == 0) 38f else 30f
                if (row == 0 || row == 2) paint.color = HudPanelSpec.LOCKED_COLOR_ARGB
                val value = number?.let { String.format(Locale.US, "%.1f", it) + suffix } ?: "—"
                canvas.drawText(value, left + 268f, y, paint)
            }
            val rates = reading?.rates
            cell(0, false, "FPS", rates?.current)
            cell(0, true, "AVG", rates?.average)
            cell(1, false, "MIN", rates?.minimum)
            cell(1, true, "MAX", rates?.maximum)
            cell(2, false, "1% LOW", rates?.low1)
            cell(2, true, "0.1% LOW", rates?.low01)
            cell(3, false, "CPU APP", reading?.cpuPercent, "%")
            cell(3, true, "GPU", reading?.gpuPercent, "%")
            cell(4, false, "RAM", reading?.ramPercent, "%")
            when {
                reading?.vramPercent != null -> cell(4, true, "VRAM", reading.vramPercent, "%")
                reading?.sharedGpuRamPercent != null -> cell(4, true, "GPU / RAM", reading.sharedGpuRamPercent, "%")
                reading?.graphicsMiB != null -> cell(4, true, "GFX APP", reading.graphicsMiB, " MiB")
                else -> cell(4, true, "VRAM", null)
            }
            return bitmap
        }
    }
}
