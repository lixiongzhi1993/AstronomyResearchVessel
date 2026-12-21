package com.spacetraveler.hud.adapter

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.spacetraveler.hud.HudPanelPose
import com.spacetraveler.hud.HudPanelRasterizer
import com.spacetraveler.hud.orthogonalUp
import com.spacetraveler.interaction.GrabCatalog
import com.spacetraveler.interaction.GrabHold
import com.spacetraveler.math.Vec3
import com.spacetraveler.readout.ReadoutTexts
import java.util.concurrent.Executor
import kotlin.math.ceil

/** 在视野中沿手的右上方留出拳头的空间。用偏移后的中心朝向眼睛，避免近距离斜看文字。 */
internal fun grabUnlockPose(handM: Vec3, eyeM: Vec3): HudPanelPose {
    val normal = (eyeM - handM).normalized().let { if (it == Vec3.ZERO) -Vec3.FORWARD else it }
    val up = orthogonalUp(normal, Vec3.UP)
    val right = Vec3.cross(up, normal)
    val center = handM + up * 0.075f + right * 0.045f
    val toEye = (eyeM - center).normalized()
    return HudPanelPose(center, toEye, orthogonalUp(toEye, up))
}

/**
 * 每个秒数复用一张小贴图，进舱即后台准备，倒计时跳秒只切显隐。
 * 面片没有交互组件，靠近手时不会抢走窗框的掐捏。
 */
internal class GrabUnlockHint(private val executor: Executor) {
    private class Label(val panel: HudPanelEntity) {
        var requested: ReadoutTexts? = null
        var bound: ReadoutTexts? = null
    }

    private val labels = arrayOfNulls<Label>(ceil(GrabCatalog.SELF_LOCK_SECONDS).toInt())
    private var visible: HudPanelEntity? = null
    private var prepared: ReadoutTexts? = null

    /** 同一秒只显示当前语言已就绪的字。后台回调只换贴图，不能使取消的抓握重新出现。 */
    fun render(content: SpatialViewContent, charge: GrabHold.Charge?, eyeM: Vec3, texts: ReadoutTexts) {
        if (prepared !== texts) prepare(content, texts)
        val handM = charge?.handM ?: return hide()
        val label = labels.getOrNull(charge.secondsLeft - 1) ?: return hide()
        if (label.bound !== texts) return hide()
        if (visible !== label.panel) hide()
        val pose = grabUnlockPose(handM, eyeM)
        // 手在眼前 60 cm 时字高约 1.2 cm。随距离缩放并限幅，贴脸时也不会铺满视野。
        val widthM = pose.centerM.distanceTo(eyeM).coerceIn(0.30f, 0.85f) * 0.12f
        label.panel.applyPose(pose, widthM, widthM * HEIGHT_PX / WIDTH_PX)
        label.panel.setVisible(true)
        visible = label.panel
    }

    /** 从起始秒数向下预热，每帧最多换绑一张贴图。全部就绪后仅在切换语言时再执行。 */
    private fun prepare(content: SpatialViewContent, texts: ReadoutTexts) {
        var boundThisFrame = false
        for (index in labels.indices.reversed()) {
            val seconds = index + 1
            val label = labels[index] ?: createLabel(content, seconds)?.also { labels[index] = it } ?: continue
            if (label.bound === texts && label.requested == null) continue
            if (boundThisFrame) continue
            when (label.panel.pumpPendingUpload()) {
                HudPanelEntity.UploadOutcome.BOUND -> {
                    boundThisFrame = true
                    label.bound = label.requested
                    label.requested = null
                }
                HudPanelEntity.UploadOutcome.FAILED -> label.requested = null
                HudPanelEntity.UploadOutcome.NONE -> Unit
            }
            if (label.requested == null && label.bound !== texts &&
                label.panel.uploadAsync({ rasterize(texts.grabUnlock(seconds)) }, executor)
            ) {
                label.requested = texts
            }
        }
        prepared = texts.takeIf { labels.all { it != null && it.bound === texts && it.requested == null } }
    }

    private fun createLabel(content: SpatialViewContent, seconds: Int): Label? {
        val panel = HudPanelEntity.create(
            content, "GrabUnlock$seconds", blending = BlendingMode.TRANSPARENT,
        ) ?: return null
        panel.setVisible(false)
        return Label(panel)
    }

    fun hide() {
        visible?.setVisible(false)
        visible = null
    }

    fun close() {
        hide()
        prepared = null
        labels.forEach { it?.panel?.close() }
        labels.fill(null)
    }

    /** 明亮的舷窗和仪表台上也要能辨认小号文字，衬底只包一行字。 */
    private fun rasterize(text: String): Bitmap {
        val bitmap = Bitmap.createBitmap(WIDTH_PX, HEIGHT_PX, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = 0xD9141922.toInt()
        canvas.drawRoundRect(2f, 2f, WIDTH_PX - 2f, HEIGHT_PX - 2f, 22f, 22f, paint)
        paint.typeface = HudPanelRasterizer.chooseTypeface()
        paint.color = 0xFFFFE58A.toInt()
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = 46f
        paint.textSize *= ((WIDTH_PX - 32f) / paint.measureText(text)).coerceAtMost(1f)
        val baseline = (HEIGHT_PX - paint.ascent() - paint.descent()) * 0.5f
        canvas.drawText(text, WIDTH_PX * 0.5f, baseline, paint)
        return bitmap
    }

    private companion object {
        const val WIDTH_PX = 256
        const val HEIGHT_PX = 80
    }
}
