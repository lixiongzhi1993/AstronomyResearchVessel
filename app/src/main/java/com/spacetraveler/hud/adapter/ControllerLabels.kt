package com.spacetraveler.hud.adapter

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.spacetraveler.cockpit.CockpitStickMode
import com.spacetraveler.cockpit.ControlHint
import com.spacetraveler.cockpit.controllerLegends
import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.hud.HudPanelPose
import com.spacetraveler.hud.HudPanelRasterizer
import com.spacetraveler.hud.HudPanelSpec
import com.spacetraveler.hud.cockpitHintPose
import com.spacetraveler.hud.controllerHintPose
import com.spacetraveler.hud.controllerLabelPose
import com.spacetraveler.hud.controllerMenuPose
import com.spacetraveler.interaction.PadFrame
import com.spacetraveler.math.Vec3
import com.spacetraveler.platform.removeRoomEntity
import com.spacetraveler.windows.menuLabel
import java.util.concurrent.ExecutorService

/**
 * 手柄说明和两组操作限制共用不参与命中的 HUD。位姿逐帧更新，文字变动才异步栅格化。
 * 手势驾驶时只在实体杆附近出现限制。收起座舱后手柄仍独立可用。
 */
internal class ControllerLabels {
    private val left = Label("ControllerLabels-LEFT")
    private val right = Label("ControllerLabels-RIGHT")
    private val lever = Label("CockpitHint-Throttle", "ControllerHint-LEFT")
    private val stick = Label("CockpitHint-Stick", "ControllerHint-RIGHT")
    private val menu = Label("ControllerMenu-LEFT", hint = true)
    private val panels = listOf(left, right, lever, stick, menu)
    val menuEntity get() = menu.entity

    /** The guest owns both controllers. Only the left menu shortcut stays near the thumb. */
    fun showMenu(
        content: SpatialViewContent?, eye: Vec3, hands: List<ControllerHandPose>, pads: PadFrame,
        gamepadMode: Boolean, english: Boolean, worker: ExecutorService,
    ) {
        if (content == null || pads.left == null || pads.flightEnabled) return hide()
        val hand = hands.firstOrNull { it.hand == ControllerHandPose.Hand.LEFT } ?: return hide()
        val pose = controllerMenuPose(eye, hand.positionM, hand.forward, hand.up) ?: return hide()
        left.hide()
        right.hide()
        lever.hide()
        stick.hide()
        menu.present(content, pose, Warning(menuLabel(gamepadMode, english)), worker, System.nanoTime())
    }

    /** 两组可选握把只在驾驶台展开且对应提示有效时提供。 */
    fun update(
        content: SpatialViewContent?, eye: Vec3, hands: List<ControllerHandPose>,
        pads: PadFrame, mode: CockpitStickMode, tier: ThrottleTier, leverPosition: Float, speed: String,
        english: Boolean, worker: ExecutorService, throttleHint: ControlHint?, stickHint: ControlHint?,
        throttleGrip: Vec3?, stickGrip: Vec3?,
    ) {
        if (content == null) return hide()
        menu.hide()
        val now = System.nanoTime()
        val speedWarning = throttleHint?.let { Warning(it.label(english)) }
        val steeringWarning = stickHint?.let { Warning(it.label(english)) }
        val tracked = if (pads.connected) hands else emptyList()
        val leftPose = tracked.firstOrNull { it.hand == ControllerHandPose.Hand.LEFT }?.let {
            controllerLabelPose(eye, it.positionM, it.forward, it.up, true)
        }
        val rightPose = tracked.firstOrNull { it.hand == ControllerHandPose.Hand.RIGHT }?.let {
            controllerLabelPose(eye, it.positionM, it.forward, it.up, false)
        }
        // 提示先于常驻速度读数排队。每种原因只上传一张透明贴图。
        lever.present(content, throttleGrip?.let { cockpitHintPose(eye, it, true) }, speedWarning, worker, now,
            leftPose?.controllerHintPose())
        stick.present(content, stickGrip?.let { cockpitHintPose(eye, it, false) }, steeringWarning, worker, now,
            rightPose?.controllerHintPose())
        if (tracked.isEmpty()) {
            left.hide()
            right.hide()
            return
        }
        val legend = controllerLegends(english, mode, tier, leverPosition)
        left.present(content, leftPose, Captions(legend.throttleUp, legend.throttleDown,
            readout = speed, upperKey = legend.speedMax, lowerKey = legend.speedMin), worker, now)
        right.present(content, rightPose, Captions(legend.forward, legend.back, legend.left, legend.right,
            legend.mode, upperKey = legend.speedZero), worker, now)
    }

    fun hide() = panels.forEach { it.hide() }
    fun close() = panels.forEach { it.close() }

    /** T-TEST：模拟器无实体手柄 · controller status 核对已经绑定的各面 · 真机覆盖后可删 */
    fun visibleNames() = buildList {
        panels.forEach { label ->
            if (label.visible) add(label.name)
            if (label.padVisible) label.padName?.let { add(it) }
        }
    }.joinToString(",")

    /** 独立纹理允许提示按时消失，即便速度读数正排队上传。 */
    private class Label(val name: String, val padName: String? = null, private val hint: Boolean = padName != null) {
        val entity get() = target?.entity
        private var mirror: HudPanelEntity? = null
        var padVisible = false
            private set
        private val widthM = if (hint) .160f else .245f
        private val heightM = if (hint) .025f else .105f
        private var target: HudPanelEntity? = null
        private var owner: SpatialViewContent? = null
        private var last: Face? = null
        private var bound: Face? = null
        private var nextUpload = 0L
        var visible = false
            private set

        /** 已绑定的旧警告绝不在新提示生成期间重新显示。 */
        fun present(
            content: SpatialViewContent, pose: HudPanelPose?, text: Face?, worker: ExecutorService, now: Long,
            padPose: HudPanelPose? = null,
        ) {
            if ((pose == null && padPose == null) || text == null) return hide()
            if (owner !== content) close()
            owner = content
            val panel = target ?: HudPanelEntity.create(content, name,
                widthM, heightM, blending = BlendingMode.TRANSPARENT)?.also {
                it.setVisible(false)
                target = it
            } ?: return
            when (panel.pumpPendingUpload()) {
                HudPanelEntity.UploadOutcome.BOUND -> bound = last
                HudPanelEntity.UploadOutcome.FAILED -> last = null
                HudPanelEntity.UploadOutcome.NONE -> Unit
            }
            if (text != last && now >= nextUpload && panel.uploadAsync({ text.render() }, worker)) {
                last = text
                nextUpload = if (hint) now else now + 100_000_000L
            }
            val ready = panel.textureSize != null && (!hint || text == bound)
            if (pose != null) panel.applyPose(pose, widthM, heightM)
            visible = ready && pose != null
            panel.setVisible(visible)
            if (padPose != null && padName != null) {
                if (mirror == null) mirror = panel.mirror(content, padName)
                mirror?.applyPose(padPose, widthM, heightM)
            }
            padVisible = ready && padPose != null && mirror != null
            mirror?.setVisible(padVisible)
        }

        fun hide() {
            if (visible) target?.setVisible(false)
            if (padVisible) mirror?.setVisible(false)
            visible = false
            padVisible = false
        }

        fun close() {
            hide()
            mirror?.let {
                runCatching { owner?.removeRoomEntity(it.entity) }
                it.close()
            }
            mirror = null
            target?.let {
                runCatching { owner?.removeRoomEntity(it.entity) }
                it.close()
            }
            target = null
            owner = null
            last = null
            bound = null
            nextUpload = 0L
            visible = false
        }
    }

    private companion object {
        /** 只有字形带一点下投影，浅色实景下也可读。整块贴图仍透明，不画底板、描边或边框。 */
        fun labelPaint() = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = HudPanelRasterizer.chooseTypeface()
            textAlign = Paint.Align.CENTER
            color = HudPanelSpec.PRIMARY_COLOR_ARGB
            isFakeBoldText = true
            setShadowLayer(3.4f, .6f, 2.2f, 0xDE1A1104.toInt())
        }
    }

    /** 各面只携带不可变文字，后台线程不访问 ECS。 */
    private interface Face {
        fun render(): Bitmap
    }

    /** 透明底上只绘制游戏 HUD 同款橙黄色文字。大小区分操作限制与常驻说明。 */
    private data class Warning(val message: String) : Face {
        override fun render(): Bitmap {
            val bitmap = Bitmap.createBitmap(512, 80, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val paint = labelPaint().apply { textSize = 36f }
            val width = paint.measureText(message)
            if (width > 454f) paint.textSize *= 454f / width
            canvas.drawText(message, 256f, 40f - (paint.ascent() + paint.descent()) * .5f, paint)
            return bitmap
        }
    }

    private data class Captions(
        val forward: String, val back: String, val left: String = "", val right: String = "", val readout: String,
        val upperKey: String, val lowerKey: String = "",
    ) : Face {
        override fun render(): Bitmap {
            val throttle = lowerKey.isNotEmpty()
            val bitmap = Bitmap.createBitmap(784, 336, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val paint = labelPaint()
            fun text(label: String, x: Float, y: Float, max: Float) {
                paint.textSize = 32f
                val width = paint.measureText(label)
                if (width > max) paint.textSize *= max / width
                canvas.drawText(label, x, y - (paint.ascent() + paint.descent()) * .5f, paint)
            }
            val cx = 282f
            val cy = 168f
            text(forward, cx, 51f, 282f)
            text(back, cx, 285f, 282f)
            if (throttle) {
                text(upperKey, 120f, 118f, 196f)
                text(lowerKey, 120f, 218f, 196f)
                text(readout, 535f, cy, 355f)
            } else {
                text(left, 113f, cy, 184f)
                text(right, 451f, cy, 184f)
                text(upperKey, 596f, 72f, 278f)
                text("A · $readout", 596f, 264f, 278f)
            }
            return bitmap
        }
    }
}
