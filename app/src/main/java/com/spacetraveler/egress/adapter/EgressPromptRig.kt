package com.spacetraveler.egress.adapter

import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.spacetraveler.egress.EgressPrompt
import com.spacetraveler.egress.EgressPromptAffordance
import com.spacetraveler.egress.EgressPromptButton
import com.spacetraveler.egress.EgressPromptKind
import com.spacetraveler.egress.EgressPromptVisual
import com.spacetraveler.hud.HudPanelPose
import com.spacetraveler.hud.HudViewerPose
import com.spacetraveler.hud.adapter.HudPanelEntity
import com.spacetraveler.hud.hudPanelGazePoint
import com.spacetraveler.interaction.SpatialSurface
import com.spacetraveler.interaction.projectOnSurface
import com.spacetraveler.math.Vec3
import com.spacetraveler.platform.setSurfaceInteractive
import java.util.concurrent.Executor

private const val TAG_EGRESS_PROMPT = "SpaceTraveler"

/**
 * 平台空间输入认领的面 id（`InteractiveSurfaceCatalog` 与本类必须写同一串）。
 */
private const val SURFACE_ID_EGRESS_PROMPT = "egress.prompt"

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
    private val executor: Executor,
) : SpatialSurface {

    /**
     * 平台空间输入认领的面 id（标准链路，见 `docs/design/interaction-standard.md`）。
     *
     * 有了它，眼追 + 捏合 / 指尖戳会先把**3D 落点**交给 [contains] / [consume]，
     * 而不是只走自建射线 —— 后者在真机纯手势环境下根本收不到点击（2026-12-07 实测）。
     */
    override val surfaceId: String = SURFACE_ID_EGRESS_PROMPT

    /**
     * 平台点击落在按钮上之后**待主循环处理**的那一个按钮。
     *
     * 为什么要排队而不是在 [consume] 里直接切舱：`consume` 跑在 Compose 输入回调里，
     * 切 Stage 会拆场景。把"点到了谁"交给渲染线程的同一段代码处理，
     * 保证平台点击与手柄点击走**完全相同的出口**（否则两条路会慢慢分叉）。
     */
    @Volatile
    private var platformActivation: EgressPromptButton? = null
    /** 贴图是否已上传完成；未完成前不显示（否则会闪一帧纯白）。 */
    private var ready: Boolean = false

    /** 当前是否显示（只在翻转时写 ECS）。 */
    private var visible: Boolean = false

    /**
     * 上一次同步给平台的"能不能被选中"状态；`null` = 还没同步过。
     *
     * 与 [visible] 分开记：新建时 `visible` 已经是 `false`，
     * 用 `visible == value` 早退会漏掉第一次"撤销"，隐藏的面板就会留在命中表里。
     */
    private var surfaceInteractive: Boolean? = null

    /**
     * 悬停 / 按下反馈（用户 2026-12-07 需求第 2 条：hud / 虚拟按钮必须带交互属性）。
     *
     * 只决定"画成什么样"，不决定"点不点得中" —— 命中判据仍是 [EgressPrompt.buttonAt]。
     */
    private val affordance = EgressPromptAffordance()

    /** 已经画进贴图的那份视觉状态；`null` = 还没画过。 */
    private var uploadedVisual: EgressPromptVisual? = null

    /**
     * 最近一帧**头随摆位**用的面板姿态。
     *
     * 命中判定必须复用它，不能用射线重新摆一次：射线可能来自手柄，
     * 用它当"眼睛"会把面板摆到手柄前方，看到的是头前的弹窗、算的是另一处平面。
     */
    @Volatile
    private var lastPose: HudPanelPose? = null

    /**
     * 每帧调用。
     *
     * @param viewer 当前头姿（Stage 坐标）；`null` = 平台没给，弹窗保持隐藏
     * @param shouldShow 纯函数判定的可见性（来自 [EgressPrompt.update]）
     * @param pointer 本帧指向（手柄 / 调试 / 注视）；`null` = 没有输入，按钮画常态
     * @param deltaSeconds 距上一帧的秒数（按下高亮的衰减）
     */
    fun tick(
        viewer: HudViewerPose?,
        shouldShow: Boolean,
        pointer: com.spacetraveler.hud.HudPointer? = null,
        deltaSeconds: Float = 0f,
    ) {
        val outcome = panel.pumpPendingUpload()
        if (outcome == HudPanelEntity.UploadOutcome.BOUND) ready = true
        if (!shouldShow || viewer == null || !ready) {
            setVisible(false)
            lastPose = null
            if (affordance.visual != EgressPromptVisual() || hoveredButton != null) {
                affordance.reset()
                hoveredButton = null
                pressedButton = null
                uploadedVisual = null
            }
            return
        }
        val pose = poseFor(viewer.eyeM, viewer.forward)
        lastPose = pose
        panel.applyPose(pose, EgressPrompt.PANEL_WIDTH_M, EgressPrompt.PANEL_HEIGHT_M)
        setVisible(true)
        // 悬停必须在摆位之后判：命中用的是本帧写进实体的那一份姿态（上一帧会拖一格）
        // 平台（眼追 / 指尖）给的悬停优先：它比自建射线更接近玩家真实指向
        val hovered = platformHoveredButton() ?: buttonAtRay(pointer, logOnMiss = false)
        affordance.update(hovered, deltaSeconds)
        hoveredButton = affordance.hovered
        pressedButton = affordance.pressed
        uploadVisualIfChanged()
    }

    /** 本帧被指着的按钮（`hud status` / 日志判读用）。 */
    var hoveredButton: EgressPromptButton? = null
        private set

    /** 本次按下反馈用的按钮（点击那一帧由 [hitTest] 记录）。 */
    var pressedButton: EgressPromptButton? = null
        private set

    /**
     * 指向射线是否落在某个按钮上。
     *
     * 副作用：命中时记一次**按下反馈**（用户 2026-12-07 需求第 2 条）——
     * 点击是不带悬停时序的瞬时事件，玩家需要看到"这一下被收到了"。
     *
     * @param ray 手柄 / 调试 / 注视射线（Stage 坐标）；`null` = 没有指向
     * @return `CANCEL` / `CONFIRM`；没看向弹窗、或看向空白处返回 `null`
     */
    fun hitTest(ray: com.spacetraveler.hud.HudPointer?): EgressPromptButton? {
        if (!visible || ray == null) return null
        val button = buttonAtRay(ray, logOnMiss = true) ?: return null
        affordance.press(button)
        pressedButton = button
        uploadedVisual = null
        return button
    }

    /**
     * 平台命中的 3D 点是否落在弹窗面上（**只判几何，不改状态**）。
     *
     * 判据与 [hitTest] 同一份姿态（[lastPose]，由头随摆位写入）：
     * 用射线重新算一次会得到"看到的在头前、算的是另一处平面"的分裂。
     *
     * @param pointM 平台给的 Stage 坐标落点（米）
     * @return `true` = 落在面板矩形内且离面不超过容差
     */
    override fun contains(pointM: Vec3): Boolean = pointOnPanel(pointM) != null

    /**
     * 平台点击落在弹窗上：认出按钮 → 记按下反馈 → 排队等主循环执行。
     *
     * @param pointM 平台给的 Stage 坐标落点（米）
     * @return `true` = 这一下归弹窗（落在标题 / 空白处也返回 `true`：
     *   面已被命中，就不该让点击穿透到背后那块面板）
     */
    override fun consume(pointM: Vec3): Boolean {
        val hit = pointOnPanel(pointM) ?: return false
        val button = EgressPrompt.buttonAt(hit.u, hit.v)
        if (button == null) {
            Log.i(
                TAG_EGRESS_PROMPT,
                "HUD_PROMPT: 平台点击落在空白 uv=(" +
                    "${"%.2f".format(hit.u)},${"%.2f".format(hit.v)}) kind=$kind",
            )
            return true
        }
        affordance.press(button)
        pressedButton = button
        uploadedVisual = null
        platformActivation = button
        Log.i(
            TAG_EGRESS_PROMPT,
            "HUD_PROMPT: 平台点击 uv=(" +
                "${"%.2f".format(hit.u)},${"%.2f".format(hit.v)}) → $button kind=$kind",
        )
        return true
    }

    /**
     * 取走一次平台点击留下的按钮（主循环每帧调；取走即清）。
     *
     * @return 待处理的按钮；`null` = 本帧没有平台点击
     */
    fun takePlatformActivation(): EgressPromptButton? {
        val button = platformActivation
        platformActivation = null
        return button
    }

    /** 3D 落点 → 面板 UV；不在面内返回 `null`。 */
    private fun pointOnPanel(pointM: Vec3): com.spacetraveler.interaction.SurfacePoint? {
        if (!visible) return null
        val pose = lastPose ?: return null
        return projectOnSurface(
            centerM = pose.centerM,
            toEye = pose.toEye,
            upAxis = pose.upAxis,
            widthM = EgressPrompt.PANEL_WIDTH_M,
            heightM = EgressPrompt.PANEL_HEIGHT_M,
            pointM = pointM,
        )
    }

    /**
     * 平台报告"正指着这块面"（输入线程调用）。
     *
     * 只记一个**短期有效**的悬停结果：平台在手离开时不一定发一条"取消悬停"，
     * 所以用 [PLATFORM_HOVER_HOLD_NANOS] 做衰减，避免指针离开后按钮还一直亮着。
     *
     * @param pointM 平台给的 Stage 坐标落点（米）
     */
    fun hoverAt(pointM: Vec3) {
        val hit = pointOnPanel(pointM) ?: return
        platformHoverButton = EgressPrompt.buttonAt(hit.u, hit.v)
        platformHoverNanos = System.nanoTime()
    }

    /** 平台悬停是否仍在有效期内；过期返回 `null`。 */
    private fun platformHoveredButton(): EgressPromptButton? {
        if (System.nanoTime() - platformHoverNanos > PLATFORM_HOVER_HOLD_NANOS) return null
        return platformHoverButton
    }

    /** 最近一次平台悬停落在哪个按钮上（输入线程写、渲染线程读）。 */
    @Volatile
    private var platformHoverButton: EgressPromptButton? = null

    /** 最近一次平台悬停的时刻（`System.nanoTime`）；0 = 从未有过。 */
    @Volatile
    private var platformHoverNanos: Long = 0L

    /**
     * 射线 → 按钮（命中判据的唯一实现）。
     *
     * @param ray 射线
     * @param logOnMiss `true` 时对"没交到面板"打一行取证日志（点击路径用，悬停路径每帧都打会刷屏）
     */
    private fun buttonAtRay(
        ray: com.spacetraveler.hud.HudPointer?,
        logOnMiss: Boolean,
    ): EgressPromptButton? {
        if (ray == null) return null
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
                if (logOnMiss) Log.i(TAG_EGRESS_PROMPT, "HUD_PROMPT: 命中测试 未交到面板 kind=$kind")
                return null
            }
        val button = EgressPrompt.buttonAt(point.u, point.v)
        if (logOnMiss) {
            Log.i(
                TAG_EGRESS_PROMPT,
                "HUD_PROMPT: 命中测试 uv=(${point.u},${point.v}) → ${button ?: "空白"} kind=$kind",
            )
        }
        return button
    }

    /**
     * 把当前悬停 / 按下状态画进贴图（**只在变化时重画**）。
     *
     * 每次重画都要新建一张 512×256 贴图（模拟器单张 0.8 s，KB C50），
     * 所以必须去重：指向在两个按钮之间来回扫时，一秒内只会重画两次。
     */
    private fun uploadVisualIfChanged() {
        val visual = affordance.visual
        if (visual.sameAs(uploadedVisual ?: EgressPromptVisual())) return
        if (panel.uploadAsync({ EgressPromptRasterizer.render(kind, visual.hovered, visual.pressed) }, executor)) {
            uploadedVisual = visual
        }
    }

    /** 立刻隐藏（确认 / 退出时调，避免等下一帧还残留一帧）。 */
    fun hide() {
        setVisible(false)
        platformHoverNanos = 0L
        platformHoverButton = null
        platformActivation = null
    }

    /** 释放面板与贴图。 */
    fun close() {
        runCatching { panel.close() }
        ready = false
        visible = false
    }

    private fun setVisible(value: Boolean) {
        if (visible != value) {
            visible = value
            panel.setVisible(value)
            Log.i(TAG_EGRESS_PROMPT, "HUD_PROMPT: ${if (value) "显示" else "隐藏"} kind=$kind")
        }
        // 可命中体积必须跟着可见性走：隐藏后碰撞体仍在的话，会继续吃掉眼追落点与捏合点击
        // （表现为"看向画面中央，点击却被一块看不见的面板拿走"）。
        // ★ 这一段**不能**放进上面的 `if` 里：面板新建时 `visible` 已经是 `false`，
        // 早退就永远不会执行撤销，隐藏的弹窗会一直留在命中表里。
        if (surfaceInteractive != value) {
            surfaceInteractive = value
            panel.entity.setSurfaceInteractive(value, label = SURFACE_ID_EGRESS_PROMPT)
        }
    }

    companion object {

        /**
         * 平台悬停的有效期（纳秒）。
         *
         * 0.25 s ≈ 18–22 帧（72–90 Hz）：平台在手离开画面时不保证发"取消悬停"事件，
         * 用时间衰减代替（比"等一条永远不来的事件"可靠）。
         */
        private const val PLATFORM_HOVER_HOLD_NANOS: Long = 250_000_000L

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
            // 可命中体积不在这里挂：面板新建时是隐藏的，由 `setVisible` 按可见性挂 / 撤。
            panel.uploadAsync({ EgressPromptRasterizer.render(kind) }, executor)
            Log.i(
                TAG_EGRESS_PROMPT,
                "HUD_PROMPT: 已建 kind=$kind 尺寸=${EgressPrompt.PANEL_WIDTH_M}×${EgressPrompt.PANEL_HEIGHT_M}m " +
                    "距离=${EgressPrompt.PANEL_DISTANCE_M}m（按钮带悬停 / 按下反馈）",
            )
            return EgressPromptRig(panel = panel, kind = kind, executor = executor)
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
