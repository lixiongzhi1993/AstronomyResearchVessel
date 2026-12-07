package com.spacetraveler.egress.adapter

import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.spacetraveler.egress.EgressPrompt
import com.spacetraveler.egress.EgressPromptButton
import com.spacetraveler.egress.EgressPromptKind
import com.spacetraveler.hud.HudPanelPose
import com.spacetraveler.hud.HudViewerPose
import com.spacetraveler.hud.adapter.HudPanelEntity
import com.spacetraveler.hud.hudPanelGazePoint
import com.spacetraveler.math.Vec3
import java.util.concurrent.Executor

private const val TAG_EGRESS_PROMPT = "SpaceTraveler"

/**
 * 视野中央的**出舱 / 回舱确认弹窗**（头随 HUD 面板）。
 *
 * ## 为什么不复用平板 / 舷窗面板
 *
 * 那些是"放在世界里"的实体（有位置、有可穿戴锚点）；本弹窗是**头随的**：
 * 每帧贴着眼位前方 [EgressPrompt.PANEL_DISTANCE_M] 重新摆位，转向时它跟着走，
 * 永远占视野中央。所以它不进 `PortholeSpace` 的注册表，独立一个 rig。
 *
 * ## 只做三件事
 *
 * 1. **摆位**：`eye + forward × 0.90 m`，面板正对眼睛；
 * 2. **显示**：[EgressPrompt] 判定可见才显示，隐藏时连面板一起藏；
 * 3. **命中**：把注视射线点投到面板 UV，再交给 `EgressPrompt.buttonAt` 判按钮。
 *
 * 切 Stage、黑屏、传送——都不在这里，在组合根。
 *
 * @param panel 真实渲染用的 HUD 面板（ADD 混合，黑底不会被看见）
 * @param kind 这张贴图对应"出舱"还是"回舱"
 */
class EgressPromptRig private constructor(
    private val panel: HudPanelEntity,
    private val kind: EgressPromptKind,
) {

    /** 贴图是否已上传完成；未完成前不显示（否则会闪一帧纯白）。 */
    private var ready: Boolean = false

    /** 当前是否显示（只在翻转时写 ECS）。 */
    private var visible: Boolean = false

    /**
     * 最近一帧**头随摆位**用的面板姿态。
     *
     * 命中判定必须复用它，不能用射线重新摆一次：射线可能来自手柄，
     * 用它当"眼睛"会把面板摆到手柄前方，看到的是头前的弹窗、算的是另一处平面。
     */
    private var lastPose: HudPanelPose? = null

    /**
     * 每帧调用。
     *
     * @param viewer 当前头姿（Stage 坐标）；`null` = 平台没给，弹窗保持隐藏
     * @param shouldShow 纯函数判定的可见性（来自 [EgressPrompt.update]）
     */
    fun tick(viewer: HudViewerPose?, shouldShow: Boolean) {
        val outcome = panel.pumpPendingUpload()
        if (outcome == HudPanelEntity.UploadOutcome.BOUND) ready = true
        if (!shouldShow || viewer == null || !ready) {
            setVisible(false)
            lastPose = null
            return
        }
        val pose = poseFor(viewer.eyeM, viewer.forward)
        lastPose = pose
        panel.applyPose(pose, EgressPrompt.PANEL_WIDTH_M, EgressPrompt.PANEL_HEIGHT_M)
        setVisible(true)
    }

    /**
     * 指向射线是否落在某个按钮上。
     *
     * @param ray 手柄 / 调试 / 注视射线（Stage 坐标）；`null` = 没有指向
     * @return `CANCEL` / `CONFIRM`；没看向弹窗、或看向空白处返回 `null`
     */
    fun hitTest(ray: com.spacetraveler.hud.HudPointer?): EgressPromptButton? {
        if (!visible || ray == null) return null
        // 面板姿态用 tick 里按头姿算出的那一份；射线只负责"从哪看、看哪个方向"。
        val pose = lastPose ?: return null
        val viewer = HudViewerPose(eyeM = ray.originM, forward = ray.direction, up = Vec3.UP)
        val point =
            hudPanelGazePoint(
                pose = pose,
                viewer = viewer,
                widthM = EgressPrompt.PANEL_WIDTH_M,
                heightM = EgressPrompt.PANEL_HEIGHT_M,
            ) ?: run {
                // 取证用：点击落在面板外时要能区分"射线没交到面板"与"交到了但落在标题区"。
                Log.i(TAG_EGRESS_PROMPT, "HUD_PROMPT: 命中测试 未交到面板 kind=$kind")
                return null
            }
        val button = EgressPrompt.buttonAt(point.u, point.v)
        Log.i(
            TAG_EGRESS_PROMPT,
            "HUD_PROMPT: 命中测试 uv=(${point.u},${point.v}) → ${button ?: "空白"} kind=$kind",
        )
        return button
    }

    /** 立刻隐藏（确认 / 退出时调，避免等下一帧还残留一帧）。 */
    fun hide() {
        setVisible(false)
    }

    /** 释放面板与贴图。 */
    fun close() {
        runCatching { panel.close() }
        ready = false
        visible = false
    }

    private fun setVisible(value: Boolean) {
        if (visible == value) return
        visible = value
        panel.setVisible(value)
        Log.i(TAG_EGRESS_PROMPT, "HUD_PROMPT: ${if (value) "显示" else "隐藏"} kind=$kind")
    }

    companion object {

        /**
         * 建弹窗（贴图在后台线程画 + 上传）。
         *
         * @param content 舱内或地表的场景容器（跟着当前 Stage 走）
         * @param kind 出舱 / 回舱
         * @param executor 后台执行器（与其它 HUD 面板同一个单线程池，避免并发建纹理）
         * @return 建好的 rig；平台拒绝建面板时返回 `null`
         */
        fun create(content: SpatialViewContent, kind: EgressPromptKind, executor: Executor): EgressPromptRig? {
            val panel =
                HudPanelEntity.create(
                    content = content,
                    name = "EgressPromptPanel",
                ) ?: return null
            panel.uploadAsync({ EgressPromptRasterizer.render(kind) }, executor)
            Log.i(
                TAG_EGRESS_PROMPT,
                "HUD_PROMPT: 已建 kind=$kind 尺寸=${EgressPrompt.PANEL_WIDTH_M}×${EgressPrompt.PANEL_HEIGHT_M}m " +
                    "距离=${EgressPrompt.PANEL_DISTANCE_M}m",
            )
            return EgressPromptRig(panel = panel, kind = kind)
        }
    }
}

/**
 * 头随面板姿态：正前方 0.90 m，面板正对眼睛。
 *
 * 上方向不能直接用头的 up：玩家低头超过 ±70° 时它几乎与视线平行，叉乘会退化。
 * 所以视线接近竖直时改用世界 +X 作辅助，保证面板总有一个稳定的"上"。
 */
private fun poseFor(eye: Vec3, eyeForward: Vec3): HudPanelPose {
    val forward = eyeForward.normalized()
    val center = eye + forward * EgressPrompt.PANEL_DISTANCE_M
    val toEye = (eye - center).normalized()
    val upHint = if (kotlin.math.abs(Vec3.dot(forward, Vec3.UP)) > 0.94f) Vec3.RIGHT else Vec3.UP
    val right = Vec3.cross(upHint, toEye).normalized()
    val up = Vec3.cross(toEye, right).normalized()
    return HudPanelPose(centerM = center, toEye = toEye, upAxis = up)
}
