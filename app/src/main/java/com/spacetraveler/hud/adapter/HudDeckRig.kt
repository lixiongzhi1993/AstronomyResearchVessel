package com.spacetraveler.hud.adapter

import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.spacetraveler.hud.HUD_DECK_LEAVE_SECONDS
import com.spacetraveler.hud.HUD_PORTAL_MIN_VISIBLE_REVEAL
import com.spacetraveler.hud.HudDeckHit
import com.spacetraveler.hud.HudDeckHubGrab
import com.spacetraveler.hud.HudDeckRasterizer
import com.spacetraveler.hud.HudDeckRuntime
import com.spacetraveler.hud.HudDeckSpec
import com.spacetraveler.hud.HudDeckVisiblePanel
import com.spacetraveler.hud.HudInventoryItem
import com.spacetraveler.hud.HudPageHit
import com.spacetraveler.hud.HudPanelContent
import com.spacetraveler.hud.HudPanelPose
import com.spacetraveler.hud.HudPanelSlot
import com.spacetraveler.hud.HudPointer
import com.spacetraveler.hud.HudPortalGlowSquare
import com.spacetraveler.hud.edgeLineHeightMeters
import com.spacetraveler.hud.edgeLineWidthMeters
import com.spacetraveler.hud.followHudPanelPose
import com.spacetraveler.hud.hitAt
import com.spacetraveler.hud.hudCursorPlacement
import com.spacetraveler.hud.hudDeckEdgeLinePose
import com.spacetraveler.hud.hudDeckHubPose
import com.spacetraveler.hud.hudDeckPickVisible
import com.spacetraveler.hud.hudDeckSlotPose
import com.spacetraveler.hud.hudEdgeLineRgb
import com.spacetraveler.hud.hudPanelCrop
import com.spacetraveler.hud.hudPanelPointM
import com.spacetraveler.hud.hudPointerAzimuthDegrees
import com.spacetraveler.hud.hudPortalGlowRgb
import com.spacetraveler.hud.wrapDegrees
import com.spacetraveler.math.Vec3
import com.spacetraveler.platform.setSurfaceInteractive
import java.util.EnumMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.abs

// TODO(交互标准): 四屏 HUD 面板的平台输入接入见 `HudDeckSurface.kt`（2026-12-08 接通，BUG-0303）：
// 每屏随显隐 `setSurfaceInteractive`，命中吃本类的 `visiblePanels`，点击只排队、由本类下一帧执行。
/**
 * **随头跟随的四屏 HUD 整组**（没有座舱宿主时的独立装配）。
 *
 * ## 为什么需要第二份装配，而不是复用舱内那一份
 *
 * 舱内的四屏长在 `tablet/PortholeEditorHost` 里：它每帧要读飞行会话、航线草稿、
 * 平板面板、沉浸星图、标定物……这些在地表 Stage 一个都不存在，而
 * `surface → tablet` 是分层规则明确禁止的方向。所以这里把"四屏 + 中央球 + 门框竖线 +
 * 开合 + 注视展开 + 指向命中"里**与语境无关**的那部分独立出来，
 * 由调用方通过 [pagesSource]（内容）与 [onRowActivated]（hud-4 行动作）接上自己的真值。
 *
 * 舱内那份**保留原样**：它和飞行会话、平板、标定物共享同一批眼位与手势状态，
 * 硬拆会让"抓着标定物时握持键归谁"这类互斥变成跨模块协议。两份装配共用同一批纯函数
 * （[hudDeckSlotPose] / [hudPanelCrop] / [hudDeckPickVisible] / [HudDeckRuntime] …），
 * 所以摆位、开合、命中与舱内逐像素一致 —— 差异只有"画什么内容、点什么动作"。
 *
 * ## 每帧的顺序（与舱内一致，不要重排）
 *
 * ```
 * pumpUploads()      换绑上一帧后台建好的贴图（O(1)，不动主线程）
 * applyPlacement()   写姿态 / 裁剪窗口 / 可见性 / 门框竖线 / 光效
 * redrawIfDue()      4 Hz：内容变了的面板提交后台光栅化 + 建贴图
 * advancePointer()   视线展开、抓球旋转、命中、点击、光标
 * ```
 *
 * ## 线程
 *
 * 全部公开方法都**只能在渲染线程（帧循环 / 场景初始化）调用**。
 * 贴图创建与 Canvas 光栅化在自建的单线程执行器上跑（`TextureResource.create` 模拟器上
 * 单张 0.7–0.9 s，主线程同步做就是冷启动 ANR，KB C50）。
 *
 * @param pagesSource 本帧四屏内容。**只在 4 Hz 重画点调用**，实现方可以现场读真值拼页面
 * @param onRowActivated hud-4 某一行被点击时的动作；返回值是一行回执（写日志 / `hud status`）
 */
class HudDeckRig(
    private val pagesSource: () -> Map<HudPanelSlot, HudPanelContent>,
    private val onRowActivated: (HudInventoryItem) -> String,
) {

    /** 每槽的开合时间轴 + 5 s 视线回滞（纯逻辑，与舱内同一份）。 */
    private val runtime = HudDeckRuntime()

    /** 内容 → 位图（Android Canvas，不碰 SDK）。 */
    private val rasterizer = HudDeckRasterizer()
    private val performanceHud = PerformanceHud()

    /** 每槽的"露出窗口"网格（UV 随开合变，几何不重建）。 */
    private var cropMesh: HudDeckCropMesh? = null

    /** 四块面板实体。 */
    private val panels = EnumMap<HudPanelSlot, HudPanelEntity>(HudPanelSlot::class.java)

    /** 每槽上一帧的阻尼后姿态（跟随用）。 */
    private val panelPoses = EnumMap<HudPanelSlot, HudPanelPose>(HudPanelSlot::class.java)

    /** 四块面板**本帧实际画出来**的几何（命中判定的唯一真值）。 */
    private var visiblePanels: Map<HudPanelSlot, HudDeckVisiblePanel> = emptyMap()

    /**
     * 平台可点面（`hud.deck.panel`，2026-12-08 接通 / BUG-0303）。
     *
     * 命中几何直接读 [visiblePanels]（本帧真画出来的那一份）；点击只排队，
     * 动作由 [advancePointer] 下一帧执行 —— 输入回调不写场景状态。
     * 由调用方注册进自己的 `SpatialInputHub`（地表在 `content/SurfaceStage`）。
     */
    val tapSurface: HudDeckSurface = HudDeckSurface { visiblePanels }

    /** 门框竖线（每槽一条）+ 伸出光效（每槽 3 块）。 */
    private val edgeLines = EnumMap<HudPanelSlot, HudSolidQuadEntity>(HudPanelSlot::class.java)
    private val glowQuads =
        EnumMap<HudPanelSlot, List<HudSolidQuadEntity>>(HudPanelSlot::class.java)

    /** 中央那颗球（整组旋转的把手）与它上一帧的阻尼后姿态。 */
    private var hub: HudPanelEntity? = null
    private var hubPose: HudPanelPose? = null

    /** 指向光标（手柄射线落点）。首次需要时再建。 */
    private var cursor: HudPanelEntity? = null

    /** 本帧四屏内容（4 Hz 更新一次）。 */
    private val pages = EnumMap<HudPanelSlot, HudPanelContent>(HudPanelSlot::class.java)

    /** 已提交 / 已绑定的内容与球 / 光标（相同就不重复上传）。 */
    private val uploadedPages = EnumMap<HudPanelSlot, HudPanelContent>(HudPanelSlot::class.java)
    private var hubUploaded = false
    private var cursorUploaded = false

    /** 场景内容容器（光标懒建时要用）；[attach] 时写入，不持有所有权。 */
    private var contentRef: SpatialViewContent? = null

    /** 整块隐藏（`hud hide`）：四屏 + 门框竖线 + 球 + 光标全不画。 */
    var hidden: Boolean = false
        private set

    /** 整组方位角（度）。产品值恒 0；玩家抓住中央球拖动时改写。 */
    private var deckAzimuthDegrees: Float = 0f

    /**
     * 整组仰角偏移（度）。**只给调试通道用**（`hud elevation`），产品值恒 0。
     *
     * 为什么需要它：模拟器的镜像相机在 Stage 原点，而地表 Stage 拿到的是平台零值头姿
     * （退回眼高 1.6 m，见 KB C58），面板因此落在相机视野上方 —— 不给偏移就永远拍不到
     * "四块面板到底画出来没有"。真机上头姿是真的，偏移保持 0。
     */
    private var elevationOffsetDegrees: Float = 0f

    /** 抓球状态机（纯逻辑，与舱内同一份）。 */
    private val hubGrab = HudDeckHubGrab()

    /** 本帧指向命中 / 落点所在物品行（`hud status` 判读用）。 */
    private var lastHit: HudDeckHit? = null
    private var lastRow: HudInventoryItem? = null

    /** 最近一次 hud-4 行动作的回执（`hud status` 判读用）。 */
    private var lastActivation: String = "—"

    /** 本帧指针是否来自手柄射线（只有手柄才画光标，注视不画）。 */
    private var pointerFromController: Boolean = false

    /** 上次提交内容重画的时刻（纳秒）；0 = 还没提交过。 */
    private var lastRedrawNanos = 0L

    private var attached = false
    private var released = false

    /** 后台贴图执行器；随 [release] 关闭（daemon，不拦进程退出）。 */
    private val textureExecutor: ExecutorService =
        Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "SurfaceHudDeckTexture").apply {
                isDaemon = true
                priority = Thread.NORM_PRIORITY - 1
            }
        }

    /**
     * 装配进场景（幂等）。
     *
     * @param content 场景内容容器；同一个 rig 只接受第一次的容器
     * @param eyeM 当前眼位（首帧摆位用；之后每帧由 [update] 传入）
     * @return 是否真的建起来了；`false` = 一块面板都建不出来（HUD 整层不显示，不影响走动）
     */
    fun attach(content: SpatialViewContent, eyeM: Vec3): Boolean {
        if (attached) return true
        if (released) return false
        contentRef = content
        val widthM = HudDeckSpec.panelWidthMeters()
        val heightM = HudDeckSpec.panelHeightMeters()
        cropMesh = HudDeckCropMesh.create()
        HudPanelSlot.entries.forEach { slot ->
            val panel =
                HudPanelEntity.create(
                    content = content,
                    name = "$ENTITY_PREFIX${slot.name}",
                    widthM = widthM,
                    heightM = heightM,
                    // 没有裁剪网格也能显示，只是开合退化成"瞬间显示 / 隐藏"（与舱内同一降级）
                    mesh = cropMesh?.meshOf(slot),
                ) ?: return@forEach
            val pose = hudDeckSlotPose(eyeM, slot, deckAzimuthDegrees, elevationOffsetDegrees)
            panelPoses[slot] = pose
            panel.applyPose(pose, widthM, heightM)
            panel.setVisible(false)
            panels[slot] = panel
        }
        attachPortalDecor(content)
        val hubSide = HudDeckSpec.hubDiameterMeters()
        hub =
            HudPanelEntity.create(content, "${ENTITY_PREFIX}Hub", hubSide, hubSide)?.also { created ->
                val pose =
                    hudDeckHubPose(
                        eyeM = eyeM,
                        azimuthDegrees = deckAzimuthDegrees,
                        elevationDegrees = HudDeckSpec.HUB_ELEVATION_DEGREES + elevationOffsetDegrees,
                    )
                hubPose = pose
                created.applyPose(pose, hubSide, hubSide)
                created.setVisible(false)
            }
        attached = panels.isNotEmpty()
        // 冷启动 = 四屏都收起（看向哪一块才展开哪一块），与舱内同一口径
        runtime.animationsEnabled = cropMesh != null
        runtime.snapAllHidden(nowSeconds())
        if (!attached) {
            Log.w(TAG_HUD_DECK, "HUD: 地表四面板一块都没建起来（HUD 整层不显示）")
            return false
        }
        Log.i(
            TAG_HUD_DECK,
            "HUD: 地表四面板就绪 已挂=${panels.size}/4 球=${if (hub != null) "已挂" else "未挂"} " +
                "尺寸=${"%.1f".format(widthM * 100f)}x${"%.1f".format(heightM * 100f)}cm " +
                "张角=${HudDeckSpec.PANEL_WIDTH_DEGREES}x" +
                "${"%.1f".format(HudDeckSpec.PANEL_HEIGHT_DEGREES)}° " +
                "距离=${HudDeckSpec.DISTANCE_M}m 偏角=±${"%.0f".format(HudDeckSpec.AZIMUTH_DEGREES)}°",
        )
        return true
    }

    /**
     * 每帧推进（渲染线程）。
     *
     * @param eyeM 眼睛位置（米，Stage 坐标）
     * @param forward 头朝向（单位向量；只用于"看着哪一屏"的判定）
     * @param pointer 本帧指向；`null` = 没有可用输入
     * @param fromController `true` = [pointer] 来自手柄射线（只有这种才画指向光标）
     * @param gripHeld 本帧握持键是否按住（抓球用；没有握持输入的来源传 `false`）
     * @param triggerClicked 本帧是否发生一次扳机点击（**已被回舱弹窗认领的点击不要传进来**）
     * @param deltaSeconds 距上一帧的秒数（阻尼用）
     */
    fun update(
        eyeM: Vec3,
        forward: Vec3,
        pointer: HudPointer?,
        fromController: Boolean,
        gripHeld: Boolean,
        triggerClicked: Boolean,
        deltaSeconds: Float,
    ) {
        if (!attached || released) return
        pointerFromController = fromController
        val now = nowSeconds()
        pumpUploads()
        applyPlacement(eyeM, deltaSeconds, now)
        redrawIfDue(System.nanoTime())
        advancePointer(eyeM, pointer, gripHeld, triggerClicked, now)
    }

    /**
     * 整块显示 / 隐藏（`hud show|hide`）。
     *
     * `show` 直接切到四屏展开的终态：敲这条指令的意图是"我要读四块读数"，
     * 而日常的"看向哪块展开哪块"仍由视线逐槽决定。
     *
     * @param visible `true` = 显示
     * @param eyeM 当前眼位（立即摆位用）
     * @return 一行回执
     */
    fun setVisible(visible: Boolean, eyeM: Vec3): String {
        if (!attached) return "HUD：地表四面板还没装配"
        hidden = !visible
        val now = nowSeconds()
        if (visible) runtime.snapAllShown(now) else runtime.snapAllHidden(now)
        if (!visible) {
            hubGrab.reset()
            resetPointer()
        }
        applyPlacement(eyeM, deltaSeconds = 0f, nowSeconds = now)
        val state = if (visible) "显示（四屏展开终态）" else "隐藏（不画任何 HUD 实体）"
        Log.i(TAG_HUD_DECK, "HUD: 地表四面板 -> $state")
        return "hud：地表四面板 -> $state"
    }

    /**
     * 调试通道：整组仰角偏移（度），立即重摆四屏。
     *
     * 产品路径不调用它（真机头姿是真的）。模拟器的镜像相机在 Stage 原点，而地表 Stage
     * 退回眼高 1.6 m（KB C58），面板落在相机视野上方，需要这条指令把整组压进画面取证。
     *
     * @param degrees 仰角偏移（度，正 = 抬高）；0 = 回到设计位置
     * @param eyeM 当前眼位（立即摆位用）
     * @return 一行回执
     */
    fun setElevationOffset(degrees: Float, eyeM: Vec3): String {
        elevationOffsetDegrees = degrees
        if (!attached) return "HUD：地表四面板还没装配（偏移已记为 $degrees°）"
        panelPoses.clear()
        applyPlacement(eyeM, deltaSeconds = 0f, nowSeconds = nowSeconds())
        Log.i(TAG_HUD_DECK, "HUD: 地表整组仰角偏移 -> ${"%.1f".format(degrees)}°")
        return "hud elevation：地表整组仰角偏移 -> ${"%.1f".format(degrees)}°"
    }

    /**
     * 一行诊断读数（`hud status`）。
     *
     * 模拟器相机看不到近场 HUD（KB C58），所以"面板到底在不在、写着什么、命中到哪"
     * 只能靠这行回执判读。
     */
    fun statusLine(): String {
        val now = nowSeconds()
        val panelPart =
            HudPanelSlot.entries.joinToString(" ") { slot ->
                val portal = runtime.portalOf(slot)
                val reveal = if (hidden) 0f else portal.revealFraction(now)
                val texture = panels[slot]?.textureSize ?: "无贴图"
                "${slot.hudId}=${portal.phase.name.lowercase()}/${"%.2f".format(reveal)}/$texture"
            }
        val hitText =
            when (val hit = lastHit) {
                is HudDeckHit.Panel -> "面板 ${hit.slot.hudId}"
                HudDeckHit.Hub -> "中央球"
                null -> "无"
            }
        val cursorText =
            if (pointerFromController && cursor?.textureSize != null && !hidden) "显示" else "隐藏"
        // 几何回读只给 hud-1：排查"实体建了却看不见"时，位置 / 缩放 / isVisible / 贴图
        // 四样里哪一样不对一目了然（模拟器截图看不到近场 HUD，见 KB C58）。
        val geometry = panels[HudPanelSlot.HUD_1]?.describeTransform() ?: "无实体"
        return "HUD 地表 · 整块=${if (hidden) "隐藏" else "显示"} 实体=${panels.size}/4 " +
            "球=${if (hub?.textureSize != null) "有贴图" else "无贴图"} 朝向=手动 " +
            "方位=${"%.0f".format(deckAzimuthDegrees)}° 仰角偏移=${"%.0f".format(elevationOffsetDegrees)}° " +
            "抓球=${if (hubGrab.grabbed) "抓住" else "松开"} " +
            "命中=$hitText 行=${lastRow?.id ?: "—"} 光标=$cursorText " +
            "离开收起=${"%.0f".format(HUD_DECK_LEAVE_SECONDS)}s 上次动作=$lastActivation " +
            "hud-1 几何=$geometry | $panelPart ${performanceHud.status()}"

    }

    /** 释放（幂等）：先面板 / 球 / 光标，再装饰与网格，最后关执行器。 */
    fun release() {
        if (released) return
        released = true
        attached = false
        performanceHud.close()
        panels.values.forEach { runCatching { it.close() } }
        panels.clear()
        runCatching { hub?.close() }
        hub = null
        runCatching { cursor?.close() }
        cursor = null
        edgeLines.values.forEach { runCatching { it.close() } }
        edgeLines.clear()
        glowQuads.values.flatten().forEach { runCatching { it.close() } }
        glowQuads.clear()
        runCatching { cropMesh?.close() }
        cropMesh = null
        runCatching { textureExecutor.shutdownNow() }
        contentRef = null
        visiblePanels = emptyMap()
        panelPoses.clear()
        pages.clear()
        uploadedPages.clear()
        Log.i(TAG_HUD_DECK, "HUD: 地表四面板已释放")
    }

    // ---- 每帧：摆位 ---------------------------------------------------------

    /**
     * 把本帧的姿态 / 裁剪窗口 / 可见性写到实体上，并登记命中真值。
     *
     * 三种状态：展开（面板满宽）、收起（面板没入竖线）、整块隐藏（都不画）。
     * 姿态每帧都写，隐藏时也写 —— 展开那一刻才写的话，面板会先出现在旧位置上再飞过来。
     *
     * @param eyeM 眼睛位置（米）
     * @param deltaSeconds 距上一帧的秒数
     * @param nowSeconds 单调时钟（秒）
     */
    private fun applyPlacement(eyeM: Vec3, deltaSeconds: Float, nowSeconds: Double) {
        val widthM = HudDeckSpec.panelWidthMeters()
        val heightM = HudDeckSpec.panelHeightMeters()
        val glowBySlot = EnumMap<HudPanelSlot, List<HudPortalGlowSquare>>(HudPanelSlot::class.java)
        HudPanelSlot.entries.forEach { slot ->
            val portal = runtime.portalOf(slot)
            portal.advance(nowSeconds)
            val reveal = if (hidden) 0f else portal.revealFraction(nowSeconds)
            // 光效必须由 portal 给（它按阶段过滤）；用 reveal 推会以为"收起也有光效"
            glowBySlot[slot] =
                if (hidden) emptyList() else portal.glowSquares(nowSeconds, widthM, heightM)
            val crop = hudPanelCrop(reveal, slot.side, widthM)
            cropMesh?.applyWindow(slot, crop.u0, crop.u1)
        }
        val visible = LinkedHashMap<HudPanelSlot, HudDeckVisiblePanel>(HudPanelSlot.entries.size)
        HudPanelSlot.entries.forEach { slot ->
            val panel = panels[slot] ?: return@forEach
            val target = hudDeckSlotPose(eyeM, slot, deckAzimuthDegrees, elevationOffsetDegrees)
            val pose = followHudPanelPose(panelPoses[slot], target, deltaSeconds)
            panelPoses[slot] = pose
            val reveal = if (hidden) 0f else runtime.portalOf(slot).revealFraction(nowSeconds)
            val crop = hudPanelCrop(reveal, slot.side, widthM)
            panel.applyPose(pose, crop.widthM, heightM, offsetAlongRightM = crop.centerOffsetM)
            // 贴图没绑上时不显示：没有 baseColorTexture 的 UnlitMaterial 画出来是一块黑
            val drawn =
                !hidden && reveal > HUD_PORTAL_MIN_VISIBLE_REVEAL && panel.textureSize != null
            panel.setVisible(drawn)
            // 平台可命中体积跟着"有没有画出来"一起切（BUG-0303）：隐藏只是 isVisible=false，
            // 碰撞体仍在就会继续吃掉眼追落点与捏合点击。
            panel.entity.setSurfaceInteractive(
                interactive = drawn,
                label = "$HUD_DECK_SURFACE_ID:${slot.hudId}",
            )
            if (drawn) {
                visible[slot] =
                    HudDeckVisiblePanel(
                        pose = pose,
                        widthM = crop.widthM,
                        heightM = heightM,
                        centerOffsetAlongRightM = crop.centerOffsetM,
                    )
            }
        }
        visiblePanels = visible
        performanceHud.place(
            contentRef, eyeM, deckAzimuthDegrees, elevationOffsetDegrees, deltaSeconds, hidden, textureExecutor,
        )
        applyHub(eyeM, deltaSeconds)
        applyPortalDecor(nowSeconds, widthM, heightM, glowBySlot)
    }

    /** 中央球：整组中间偏下（未抓取）或跟指针（抓取中），与舱内同一套阻尼。 */
    private fun applyHub(eyeM: Vec3, deltaSeconds: Float) {
        val ball = hub ?: return
        val side = HudDeckSpec.hubDiameterMeters()
        val target =
            hudDeckHubPose(
                eyeM = eyeM,
                azimuthDegrees = deckAzimuthDegrees,
                elevationDegrees = HudDeckSpec.HUB_ELEVATION_DEGREES + elevationOffsetDegrees,
            )
        val pose = followHudPanelPose(hubPose, target, deltaSeconds)
        hubPose = pose
        ball.applyPose(pose, side, side)
        // 贴图未就绪时不显示：否则是一颗黑球（与面板同一类问题）
        ball.setVisible(!hidden && ball.textureSize != null)
    }

    /**
     * 门框竖线 + 伸出光效。
     *
     * 竖线是"面板从哪儿滑出来"的参照物：面板不可见时它仍然在（收起态 = 四条灰线 + 一颗球），
     * 所以这里**不能**跟着 `visiblePanels` 一起隐藏。
     */
    private fun applyPortalDecor(
        nowSeconds: Double,
        widthM: Float,
        heightM: Float,
        squaresBySlot: Map<HudPanelSlot, List<HudPortalGlowSquare>>,
    ) {
        val lineWidthM = edgeLineWidthMeters()
        val lineHeightM = edgeLineHeightMeters()
        HudPanelSlot.entries.forEach { slot ->
            val pose = panelPoses[slot]
            val line = edgeLines[slot]
            val quads = glowQuads[slot]
            if (pose == null) {
                line?.setVisible(false)
                quads?.forEach { it.setVisible(false) }
                return@forEach
            }
            val brightness = runtime.portalOf(slot).lineBrightness(nowSeconds)
            val linePose = hudDeckEdgeLinePose(pose, slot.side, widthM)
            line?.applyPose(linePose, lineWidthM, lineHeightM)
            line?.setColor(hudEdgeLineRgb(brightness))
            line?.setVisible(!hidden)
            if (quads == null) return@forEach
            val squares = squaresBySlot[slot].orEmpty()
            // 光效从竖线往面板内侧走：左槽位往右、右槽位往左，与面板伸出方向一致
            val inwardSign = -slot.side.azimuthSign
            val rightAxis = pose.rightAxis()
            quads.forEachIndexed { index, quad ->
                val square = squares.getOrNull(index)
                if (square == null) {
                    quad.setVisible(false)
                    return@forEachIndexed
                }
                val center =
                    linePose.centerM +
                        rightAxis * (inwardSign * square.travelM) +
                        pose.upAxis * square.alongLineM
                quad.applyPose(
                    pose = HudPanelPose(centerM = center, toEye = pose.toEye, upAxis = pose.upAxis),
                    widthM = square.sizeM,
                    heightM = square.sizeM,
                )
                quad.setColor(hudPortalGlowRgb(square.brightness))
                quad.setVisible(!hidden)
            }
        }
    }

    // ---- 每帧：指向 ---------------------------------------------------------

    /**
     * 视线决定哪一屏展开、指向决定屏上哪一行、扳机决定做什么。
     *
     * | 判定 | 输入几何 | 用途 |
     * | --- | --- | --- |
     * | 这块屏要不要展开 | 面板**名义**四边形（完整宽度） | 视线落在哪一屏（收起态只剩竖线，判不到可见四边形） |
     * | 屏上哪一行被指着 | 本帧**画出来**的四边形 | 行点击（动画期间宽度在变） |
     *
     * @param eyeM 眼睛位置（米）
     * @param pointer 本帧指向
     * @param gripHeld 握持键是否按住
     * @param triggerClicked 本帧是否有一次扳机点击
     * @param nowSeconds 单调时钟（秒）
     */
    private fun advancePointer(
        eyeM: Vec3,
        pointer: HudPointer?,
        gripHeld: Boolean,
        triggerClicked: Boolean,
        nowSeconds: Double,
    ) {
        if (hidden) {
            resetPointer()
            return
        }
        val aimedSlot =
            pointer?.let { active ->
                (hudDeckPickVisible(active, hubPose = null, panels = nominalPanels(eyeM))
                    as? HudDeckHit.Panel)?.slot
            }
        runtime.lookAt(aimedSlot, nowSeconds)
        val collapsed = runtime.advance(nowSeconds)
        if (collapsed.isNotEmpty()) {
            Log.i(
                TAG_HUD_DECK,
                "HUD 自动收起（视线离开 ${"%.0f".format(HUD_DECK_LEAVE_SECONDS)} s）: " +
                    collapsed.joinToString(" ") { it.hudId },
            )
        }
        val hit = pointer?.let { hudDeckPickVisible(it, hubPose, visiblePanels) }
        lastHit = hit
        // 平台点击（眼追捏合 / 指尖戳，BUG-0303）优先：落点是平台算的，
        // 后面所有动作与手柄扳机共用同一份逻辑（不新增第二套点击语义）。
        val platformTap = tapSurface.takePendingTap()
        val panelHit =
            platformTap?.let { HudDeckHit.Panel(slot = it.slot, point = it.point) }
                ?: (hit as? HudDeckHit.Panel)
        val page = panelHit?.let { pages[it.slot]?.page }
        // 平台直接给了行实体时以它为准（BUG-0307 H8）：uv 只用来算格内纵向读数
        val pageHit =
            if (panelHit != null) {
                page?.hitAt(panelHit.point, targetEntityRow = platformTap?.targetRow)
            } else {
                null
            }
        lastRow = (pageHit as? HudPageHit.InventoryRow)?.item
        if (pointer == null) {
            hubGrab.reset()
            hideCursor()
            return
        }
        // 抓球：整组方位唯一的写入口（地表没有自动朝向开关，所以恒为手动模式）
        val releasedByTrigger = triggerClicked && hubGrab.grabbed
        val rotated =
            hubGrab.update(
                hit = hit,
                pointerAzimuthDegrees = hudPointerAzimuthDegrees(pointer),
                currentDeckAzimuthDegrees = deckAzimuthDegrees,
                nowSeconds = nowSeconds,
                gripHeld = gripHeld,
                releaseRequested = releasedByTrigger,
            )
        if (rotated != null) {
            // 1° 以内的抖动不写：否则整组一直追一个几乎不变的目标，看起来像在微颤
            if (abs(wrapDegrees(rotated - deckAzimuthDegrees)) >= AZIMUTH_DEAD_ZONE_DEGREES) {
                deckAzimuthDegrees = rotated
            }
        }
        if ((triggerClicked && !releasedByTrigger) || platformTap != null) {
            val item = (pageHit as? HudPageHit.InventoryRow)?.item
            if (item != null) {
                val reply = onRowActivated(item)
                lastActivation = "${item.id}: $reply"
                Log.i(TAG_HUD_DECK, "HUD: 点击 ${item.id} → $reply")
            }
        }
        applyCursor(eyeM, pointer)
    }

    /** 某块面板本帧的**名义**四边形（完整宽度）：只用于"视线落在哪一屏"的判定。 */
    private fun nominalPanels(eyeM: Vec3): Map<HudPanelSlot, HudDeckVisiblePanel> =
        HudPanelSlot.entries.associateWith { slot ->
            HudDeckVisiblePanel(
                pose = panelPoses[slot] ?: hudDeckSlotPose(eyeM, slot, deckAzimuthDegrees, elevationOffsetDegrees),
                widthM = HudDeckSpec.panelWidthMeters(),
                heightM = HudDeckSpec.panelHeightMeters(),
            )
        }

    /**
     * 指向光标：只有手柄射线画（注视没有"落点"可言）。
     *
     * 指着面板时贴在命中点（含展开动画的偏移），指着外面时停在正前方一臂处，
     * 与舱内同一套 [hudCursorPlacement]。
     */
    private fun applyCursor(eyeM: Vec3, pointer: HudPointer) {
        if (!pointerFromController) {
            hideCursor()
            return
        }
        val sceneContent = contentRef ?: return
        val target = ensureCursor(sceneContent) ?: return
        if (!cursorUploaded) {
            cursorUploaded = target.uploadAsync({ rasterizer.renderPointerDot() }, textureExecutor)
        }
        val anchor =
            when (val hit = lastHit) {
                is HudDeckHit.Panel -> {
                    val geometry = visiblePanels[hit.slot]
                    if (geometry == null) {
                        null
                    } else {
                        hudPanelPointM(
                            pose = geometry.visiblePose,
                            point = hit.point,
                            widthM = geometry.widthM,
                            heightM = geometry.heightM,
                        )
                    }
                }
                HudDeckHit.Hub -> hubPose?.centerM
                null -> null
            }
        val placement = hudCursorPlacement(pointer, eyeM, anchor)
        if (placement == null) {
            hideCursor()
            return
        }
        target.applyPose(placement.pose, placement.sizeM, placement.sizeM)
        // 贴图未绑时不显示：没有 baseColorTexture 的 UnlitMaterial 画出来是黑点
        target.setVisible(target.textureSize != null)
    }

    private fun hideCursor() {
        cursor?.setVisible(false)
    }

    private fun ensureCursor(sceneContent: SpatialViewContent): HudPanelEntity? {
        cursor?.let { return it }
        val side = HudDeckSpec.cursorSizeMeters(HudDeckSpec.CURSOR_MISS_DISTANCE_M)
        val created =
            HudPanelEntity.create(sceneContent, "${ENTITY_PREFIX}Cursor", side, side) ?: return null
        created.setVisible(false)
        cursor = created
        return created
    }

    /** 清掉指向链路的状态（隐藏 / 释放时调）。 */
    private fun resetPointer() {
        lastHit = null
        lastRow = null
        hubGrab.reset()
        hideCursor()
    }

    // ---- 每帧：内容与贴图 ---------------------------------------------------

    /**
     * 4 Hz 重画四块面板 + 中央球（内容没变的那块不上传）。
     *
     * 整块隐藏时**不提交**：收起状态下每 250 ms 重画四张 640×512 是纯浪费显存与 CPU。
     *
     * @param nowNanos 当前时刻（纳秒）
     */
    private fun redrawIfDue(nowNanos: Long) {
        if (hidden) return
        if (lastRedrawNanos != 0L && nowNanos - lastRedrawNanos < REDRAW_INTERVAL_NANOS) return
        lastRedrawNanos = nowNanos
        if (!hubUploaded) {
            hub?.let { ball ->
                hubUploaded = ball.uploadAsync({ rasterizer.renderHubBall() }, textureExecutor)
            }
        }
        val fresh = pagesSource()
        HudPanelSlot.entries.forEach { slot ->
            val content = fresh[slot] ?: return@forEach
            pages[slot] = content
            val panel = panels[slot] ?: return@forEach
            if (uploadedPages[slot] == content) return@forEach
            if (panel.uploadAsync({ rasterizer.render(content) }, textureExecutor)) {
                uploadedPages[slot] = content
            }
        }
    }

    /**
     * 把后台建好的贴图换绑到材质上（主线程，每帧一次，代价只有几次原子读）。
     *
     * `FAILED` 时必须把"这张内容已上传"的标记清掉，否则那块面板会永远停在失败那一刻。
     */
    private fun pumpUploads() {
        performanceHud.pump()
        panels.forEach { (slot, panel) ->
            if (panel.pumpPendingUpload() == HudPanelEntity.UploadOutcome.FAILED) {
                uploadedPages.remove(slot)
            }
        }
        hub?.let { ball ->
            if (ball.pumpPendingUpload() == HudPanelEntity.UploadOutcome.FAILED) hubUploaded = false
        }
        cursor?.let { pointer ->
            if (pointer.pumpPendingUpload() == HudPanelEntity.UploadOutcome.FAILED) {
                cursorUploaded = false
            }
        }
    }

    /** 建门框竖线（每槽一条）与伸出光效（每槽 3 块）。建不出来只少一层装饰。 */
    private fun attachPortalDecor(content: SpatialViewContent) {
        HudPanelSlot.entries.forEach { slot ->
            HudSolidQuadEntity.create(content, "$ENTITY_PREFIX${slot.name}-line")?.let {
                edgeLines[slot] = it
            }
            val quads = ArrayList<HudSolidQuadEntity>(GLOW_QUADS_PER_SLOT)
            repeat(GLOW_QUADS_PER_SLOT) { index ->
                HudSolidQuadEntity.create(content, "$ENTITY_PREFIX${slot.name}-glow$index")?.let {
                    quads.add(it)
                }
            }
            if (quads.isNotEmpty()) glowQuads[slot] = quads
        }
    }
}

/** 单位：纳秒 → 秒。 */
private const val NANOS_TO_SECONDS = 1e-9

/** 日志标签：与项目其它模块同一串。 */
private const val TAG_HUD_DECK = "SpaceTraveler"

/** 实体名前缀：`scene objects` 里能把地表 HUD 与舱内 HUD 分开。 */
private const val ENTITY_PREFIX = "SurfaceHud-"

/** 内容重画间隔（纳秒）：4 Hz。与舱内同一档（`HUD_PANEL_REDRAW_INTERVAL_NANOS`）。 */
private const val REDRAW_INTERVAL_NANOS = 250_000_000L

/** 整组方位死区（度）：小于它的抖动不写，避免整组"微颤"。 */
private const val AZIMUTH_DEAD_ZONE_DEGREES = 1f

/** 每块面板的伸出光效块数（与舱内同一档：3 块看出"一串"）。 */
private const val GLOW_QUADS_PER_SLOT = 3

/** 单调时钟（秒）。与舱内同一个口径，便于日志对照。 */
private fun nowSeconds(): Double = System.nanoTime() * NANOS_TO_SECONDS
