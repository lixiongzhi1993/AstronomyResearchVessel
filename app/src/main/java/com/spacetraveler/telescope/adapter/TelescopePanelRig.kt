package com.spacetraveler.telescope.adapter

import android.graphics.Typeface
import android.util.Log
import com.spacetraveler.platform.setSurfaceInteractive
import com.pico.spatial.core.annotation.ExperimentalSpatialApi
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.pointer.PointerCursorStyle
import com.spacetraveler.telescope.TelescopeCrosshairState
import com.spacetraveler.telescope.TelescopeFrame
import com.spacetraveler.telescope.TelescopeImageStyle
import com.spacetraveler.telescope.TelescopeMountAngles
import com.spacetraveler.telescope.TelescopePanelHit
import com.spacetraveler.telescope.TelescopePanelLayout
import java.util.Locale
import java.util.concurrent.Executor
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * 望远镜控制屏上的**数字画面**：全屏星场 + 叠在上面的刻度 / 指示块 / 准星 / 目标名。
 *
 * ## 图层，从后往前（z 越负越靠近观测者）
 *
 * | 层 | 内容 | z | 材质 |
 * | --- | --- | --- | --- |
 * | 静态 chrome | 全屏底色 + 三条刻度的细线 + 边框 | 0 / −0.4 mm | 不透明 |
 * | 星场 | 星点四边形（加法混合） | −0.2 mm | `ADD` |
 * | 指示块 | 三条刻度的指针 | −0.6 mm | 不透明 |
 * | 准星 | 中央十字（黄 / 绿 + 深色描边） | −0.8 mm | 不透明 |
 * | 名字条 | 目标名贴图 | −0.9 mm | `ADD` |
 * | 光标 | 手柄射线落点的圆环 | −1.1 mm | `ADD` |
 *
 * ## 左右方向：`u = 0` 是观测者的左
 *
 * 屏面正面朝本地 −Z，所以本地 +X 在**观测者左手边**。归一化坐标 `u = 0`（左竖条一侧）
 * 对应本地 +X，于是 [TelescopePanelLayout.TelescopePanelFrame.rightAxis] 取 **−X**，
 * 网格顶点也做一次 X 镜像（见 `PanelMeshBuilder.mirrorX`）。两处必须同时成立，
 * 否则"射线打到的位置"与"画出来的位置"会分叉，而且右滑会变成左转。
 *
 * 用户 2026-12-02：「显示屏应该是全屏显示画面，刻度标在画面之上而不是挤压画面显示区域」。
 * 所以**刻度不再占边带**：它只是画在星场之上的一层细线，星场本身铺满整块显示区
 * （投影半径 = 面板半对角线，见 [TelescopePanelLayout.fieldRadiusM]）。
 *
 * ## 为什么是"网格 + 顶点色"而不是贴图
 *
 * 平台的 `TextureResource` 没有原地更新入口（见 `TelescopeImageRig` 同一段结论），
 * 每帧换画面只能重建纹理（800–919 ms）。刻度与指示块是静态小几何，
 * 星点按 `TelescopeFrame.signature` 变化 —— 两者都走 `replaceWithMeshModel`，
 * 静止时零写入。唯一的例外是**目标名字**：中文只能用字体光栅化成贴图，
 * 但它只在"看向的目标变了"时更新一次（[TelescopeNamePlate]）。
 *
 * ## 挂在哪个节点
 *
 * `Screen` 网格节点（不是 `ScreenWristJoint`）：整机资产把静止姿态 `R0` 挂在这个节点上，
 * 挂错一级会让整个叠层"躺"在屏体背后（BUG-0242 的同一形态）。
 * 叠层原点 = 显示区中心 `(0, +0.130, −0.0086)`，再沿 −Z 挪 1.2 mm，避免与屏面共面闪烁。
 *
 * ## 三条刻度
 *
 * | 条 | 归一分区 | 手势 | 换算 |
 * | --- | --- | --- | --- |
 * | 左竖条 | `u ≤ 0.14` | 上/下滑 | `Δ俯仰 = Δv · 2θ_max / M` |
 * | 下横条 | `v ≤ 0.18` | 左/右滑 | `Δ方位 = −Δu · 2θ_max / M` |
 * | 右竖条 | `u ≥ 0.86` | 上/下滑 | `ΔΔlog₁₀M = Δv · log₁₀3000` |
 *
 * 每格角度由 [TelescopePanelLayout] 按面板长宽比算；本类只负责把刻度画在正确的物理位置。
 */
@OptIn(ExperimentalSpatialApi::class)
class TelescopePanelRig private constructor(
    private val root: Entity,
    private val chromeEntity: Entity,
    private val starsEntity: Entity,
    private val markersEntity: Entity,
    private val reticleEntity: Entity,
    private val cursorEntity: Entity,
    private val starMaterial: UnlitMaterial,
    private val markerMaterial: UnlitMaterial,
    private val reticleMaterial: UnlitMaterial,
    private val cursorMaterial: UnlitMaterial,
    private val chromeMaterial: UnlitMaterial,
    private val namePlate: TelescopeNamePlate?,
) {

    /** 最近一次画进缩略图的帧指纹；`null` = 还没画 / 需要重画。 */
    private var lastFrameSignature: Long? = null

    /** 缩略图网格；第一次画时创建。 */
    private var starMesh: MeshResource? = null

    /** 最近一次指示块的状态指纹。 */
    private var lastMarkerHash: Long? = null

    /** 指示块网格。 */
    private var markerMesh: MeshResource? = null

    /** 准星网格（随颜色重建）。 */
    private var reticleMesh: MeshResource? = null

    /** 最近一次**成功**画进准星的锁定状态；`null` = 还没画成功（下一帧要重试）。 */
    private var paintedCrosshairState: TelescopeCrosshairState? = null

    /**
     * 各层的可见性缓存（`null` = 还没写过）。
     *
     * 为什么不能"只在状态变化时写"：`setIndicators` / `setCrosshair` 失败一次就再也
     * 不会进那段分支，图层会**永久停在隐藏**（指示块以前就是这样，从来没显示过）。
     * 这里把"想要的可见性"与"已写过的值"分开，失败时下一帧自然重试。
     */
    private var starsVisible: Boolean? = null
    private var markersVisible: Boolean? = null
    private var reticleVisible: Boolean? = null
    private var cursorVisible: Boolean? = null

    /**
     * 光标实体当前**已写入**的缩放（1 = 按 [CURSOR_OBSERVATION_DISTANCE_M] 的标称尺寸）。
     *
     * 与其它图层一样把"想要的缩放"与"已写过的值"分开：写失败时下一帧自然重试，
     * 不会永久停在某个错误尺寸上。
     */
    private var cursorScale: Float = 1f

    /**
     * 支架屏上的**射线落点光标**本帧是否可见（`null` / `false` = 没画）。
     *
     * 只读出口，给组合根仲裁"一帧只画一个指向点"用：这块屏上已经画了光标时，
     * 四屏 HUD 的兜底光标必须让位（2026-12-04 用户截图里同一视线出现两个环）。
     */
    val isCursorVisible: Boolean get() = cursorVisible == true

    /** 底色（静态层）的可见性（调试读数用；`null` = 还没写过）。 */
    private var chromeVisible: Boolean? = true

    /** 叠层整体是否可见（由 [setVisible] 写；默认可见）。 */
    private var globallyVisible: Boolean = true

    /**
     * 调试用的额外法线偏移（米，正 = 更靠近观测者）；产品路径恒 0。
     *
     * 见 [setDebugNormalOffset]：只用于区分"叠层被屏体挡住"与"根本没画"。
     */
    private var debugNormalOffsetM: Float = 0f

    /** 已成功更新的缩略图帧数（调试读数）。 */
    var previewFrames: Int = 0
        private set

    /** 已成功更新的指示块帧数（调试读数）。 */
    var markerFrames: Int = 0
        private set

    /** 最近一次缩略图重建耗时（毫秒）。 */
    var lastPreviewMs: Double = 0.0
        private set

    /** 最近一次画进名字条的名字（调试读数）。 */
    var lastLabel: String? = null
        private set

    /** 当前准星状态（调试读数）。 */
    var crosshairState: TelescopeCrosshairState = TelescopeCrosshairState.AIMING
        private set

    /** 手柄射线落点（归一化）；`null` = 本帧射线没打到面板，光标隐藏。 */
    var cursorHit: TelescopePanelHit? = null
        private set

    /** 光标位置是否已知（调试读数用：`false` = 隐藏）。 */
    private var cursorShown: Boolean = false

    /** 上一次写进变换的光标位置（米，面板局部），用来避免每帧重写。 */
    private var cursorX: Float = 0f
    private var cursorY: Float = 0f

    /**
     * 画一帧星空画面（铺满整块显示区）。
     *
     * **画面常显，不随"凑到目镜前"隐藏**：支架屏装在目镜旁边 0.25–0.35 m，
     * 玩家凑近读屏或点准星时，眼睛到眼杯必然小于接管半径。早期版本把
     * "眼睛凑到目镜前"当成"玩家不看支架屏"并隐藏星场，结果一靠近屏幕星空就
     * 整块消失（BUG-0250：只剩边框 / 刻度 / 准星，底色一块空海军蓝）。
     * 所以这里没有"暂停"参数：只要求值结果在，星场网格就一直可见。
     *
     * @param frame 望远镜求值结果；`null` = 还没有结果（隐藏画面）
     * @return `true` = 本帧写了网格或可见性
     */
    fun setPreview(frame: TelescopeFrame?): Boolean {
        if (frame == null) {
            lastFrameSignature = null
            return setStarsVisible(false)
        }
        // 指纹没变也要写一次可见性：早先的"隐藏"可能来自别的路径（全局开关 / 建网失败重试）。
        if (lastFrameSignature == frame.signature) return setStarsVisible(true)

        val model = buildPreviewModel(frame)
        val start = System.nanoTime()
        val ok =
            if (starMesh == null) {
                runCatching {
                        MeshResource.createWithMeshModel(model, panelBoundingBox(), "TelescopePanelStars")
                            .also { starMesh = it }
                    }
                    .onFailure { Log.w(TAG, "TELESCOPE-PANEL: 星场网格创建失败 -> ${it.message}") }
                    .getOrNull()
                    ?.let { mesh -> attachMesh(starsEntity, mesh) }
                    ?: false
            } else {
                runCatching { starMesh!!.replaceWithMeshModel(model, panelBoundingBox()) }
                    .onFailure { Log.w(TAG, "TELESCOPE-PANEL: 星场网格替换失败 -> ${it.message}") }
                    .getOrDefault(false)
            }
        lastPreviewMs = (System.nanoTime() - start) / 1_000_000.0
        if (ok) {
            lastFrameSignature = frame.signature
            previewFrames++
            setStarsVisible(true)
        } else {
            lastFrameSignature = null
        }
        return ok
    }

    /**
     * 更新三个指示块的位置。
     *
     * 与准星同一个形态：**画成功才显示**，失败下一帧重试。以前这里只画不显示，
     * 三个指示块从建出来就一直是隐藏的（`telescope slide` 求差恒为 0 的原因）。
     *
     * @param angles 当前逻辑视向
     * @param zoomFraction 当前右侧刻度归一化位置
     * @param thetaMaxRadians 指向锥半角（弧度）
     * @return `true` = 本帧写了网格或可见性
     */
    fun setIndicators(
        angles: TelescopeMountAngles,
        zoomFraction: Double,
        thetaMaxRadians: Double,
    ): Boolean {
        var wrote = false
        val hash = markerHash(angles, zoomFraction, thetaMaxRadians)
        if (hash != lastMarkerHash) {
            val model = buildMarkerModel(angles, zoomFraction, thetaMaxRadians)
            val ok =
                if (markerMesh == null) {
                    runCatching {
                            MeshResource.createWithMeshModel(model, panelBoundingBox(), "TelescopePanelMarkers")
                                .also { markerMesh = it }
                        }
                        .onFailure { Log.w(TAG, "TELESCOPE-PANEL: 指示块网格创建失败 -> ${it.message}") }
                        .getOrNull()
                        ?.let { mesh -> attachMesh(markersEntity, mesh) }
                        ?: false
                } else {
                    runCatching { markerMesh!!.replaceWithMeshModel(model, panelBoundingBox()) }
                        .onFailure { Log.w(TAG, "TELESCOPE-PANEL: 指示块网格替换失败 -> ${it.message}") }
                        .getOrDefault(false)
                }
            if (ok) {
                lastMarkerHash = hash
                markerFrames++
                wrote = true
            }
        }
        return setMarkersVisible(markerMesh != null) || wrote
    }

    /**
     * 更新中央准星的颜色与旁边的目标名（每帧调用）。
     *
     * ## 为什么以前"看不到准心"
     *
     * 两条原因叠加，缺一条都仍然看不见：
     *
     * 1. `attach()` 里建好准星网格后**没有把引用存进 [reticleMesh]**，于是第一次
     *    `setCrosshair` 又建了第二份网格；这一次一旦被平台拒绝，`ok = false` 就写
     *    `visible = false`，而状态再没变化过 ⇒ 准星**永久隐藏**（同 BUG-0115 形态）。
     * 2. 线条太细：臂长 6 mm、线宽 0.5 mm，在 5 px/mm 的截图里是 2.5 px 的十字，
     *    压在明亮的视面上几乎读不出来。
     *
     * @param state 准星状态（黄 = 未锁定 / 绿 = 已锁定）
     * @param label 准星旁要显示的名字；`null` = 不显示
     * @return `true` = 本帧写了准星网格 / 可见性 / 名字条
     */
    fun setCrosshair(state: TelescopeCrosshairState, label: String?): Boolean {
        namePlate?.pump()
        var wrote = false
        if (state != paintedCrosshairState) {
            val model = buildReticleModel(state)
            val ok =
                if (reticleMesh == null) {
                    runCatching {
                            MeshResource.createWithMeshModel(model, panelBoundingBox(), "TelescopePanelReticle")
                                .also { reticleMesh = it }
                        }
                        .onFailure { Log.w(TAG, "TELESCOPE-PANEL: 准星网格创建失败 -> ${it.message}") }
                        .getOrNull()
                        ?.let { mesh -> attachMesh(reticleEntity, mesh) }
                        ?: false
                } else {
                    runCatching { reticleMesh!!.replaceWithMeshModel(model, panelBoundingBox()) }
                        .onFailure { Log.w(TAG, "TELESCOPE-PANEL: 准星网格替换失败 -> ${it.message}") }
                        .getOrDefault(false)
                }
            if (ok) {
                paintedCrosshairState = state
                crosshairState = state
                wrote = true
            }
        }
        wrote = setReticleVisible(reticleMesh != null) || wrote
        if (label != lastLabel) {
            lastLabel = label
            wrote = true
        }
        namePlate?.setLabel(label)
        return wrote
    }

    /**
     * 手柄射线的落点光标（每帧调用）。
     *
     * 参考平板（`PortholeEditorHost.applyHudCursor`）：离身的指向必须给落点标记，
     * 否则玩家看不出来射线打在屏幕的哪一格上。只有落在显示区内才显示；
     * 落在刻度上时也照常显示（拖动中离不开它）。
     *
     * 尺寸按**本帧眼到落点**的 0.7° 角直径换算（[cursorScaleFor]）：光标是给眼睛看的，
     * 用固定标称距离会让近看时的环比四屏 HUD / 中间屏大一倍
     * （2026-12-04 用户截图 #3：同一视线里支架屏的环明显更粗更大）。
     *
     * @param hit 本帧射线与面板的交点；`null` = 没有射线 / 与屏面平行
     * @param eyeToCursorM 眼睛到交点的距离（米）；`null` = 本帧拿不到眼位（按标称距离画）
     * @return `true` = 本帧写了位置、缩放或可见性
     */
    fun setCursor(hit: TelescopePanelHit?, eyeToCursorM: Double? = null): Boolean {
        cursorHit = hit
        val inside = hit != null && hit.inside
        if (!inside) {
            cursorShown = false
            return setCursorVisible(false)
        }
        val target = hit ?: return false
        val x = cursorXOf(target.u)
        val y = cursorYOf(target.v)
        var wrote = false
        val wantedScale = cursorScaleFor(eyeToCursorM)
        if (abs(wantedScale - cursorScale) > CURSOR_SCALE_EPSILON) {
            val scaled =
                runCatching {
                        cursorEntity.components[TransformComponent::class.java]
                            ?.setScaleVector(Vector3(wantedScale, wantedScale, 1f))
                        true
                    }
                    .onFailure { Log.w(TAG, "TELESCOPE-PANEL: 光标缩放入口失败 -> ${it.message}") }
                    .getOrDefault(false)
            if (scaled) {
                cursorScale = wantedScale
                wrote = true
            }
        }
        if (abs(x - cursorX) > CURSOR_MOVE_EPSILON_M || abs(y - cursorY) > CURSOR_MOVE_EPSILON_M) {
            cursorX = x
            cursorY = y
            wrote =
                runCatching {
                        cursorEntity.components[TransformComponent::class.java]
                            ?.setPosition(Vector3(x, y, CURSOR_Z_M))
                        true
                    }
                    .onFailure { Log.w(TAG, "TELESCOPE-PANEL: 光标位姿写入失败 -> ${it.message}") }
                    .getOrDefault(false)
        }
        cursorShown = true
        return setCursorVisible(true) || wrote
    }

    /** 整块数字画面是否可见（全局开关；各层自己的显隐仍由各自 setter 决定）。 */
    fun setVisible(visible: Boolean) {
        if (globallyVisible == visible) return
        globallyVisible = visible
        setInteractive(visible)
        // 必须逐层写：`root` 是纯 Entity（没有 ModelComponent），给它写 `isVisible` 是空操作。
        chromeVisible = visible
        setEntityVisible(chromeEntity, visible)
        if (visible) {
            // 重新打开时按"上一次想要的状态"补写：调用方下一帧还会再 set 一遍，
            // 这里先给一个合理的初值，避免出现"只有底板没有内容"的一帧。
            starsVisible = null
            markersVisible = null
            reticleVisible = null
            cursorVisible = null
            if (lastFrameSignature != null) setEntityVisible(starsEntity, true)
            if (lastMarkerHash != null) setEntityVisible(markersEntity, true)
            if (paintedCrosshairState != null) setEntityVisible(reticleEntity, true)
            if (cursorShown) setEntityVisible(cursorEntity, true)
        } else {
            // 收起时四层全部写 `false`，**并且把记录值也改成 `false`**：记录值若留 `null`，
            // `telescope status` 会读成"从来没写过"（`?`），与"已经关掉"分不出来 ——
            // 而这两者正是用户 2026-12-09 报"目镜屏 / 支架屏有残留"时要区分的东西。
            starsVisible = false
            markersVisible = false
            reticleVisible = false
            cursorVisible = false
            setEntityVisible(starsEntity, false)
            setEntityVisible(markersEntity, false)
            setEntityVisible(reticleEntity, false)
            setEntityVisible(cursorEntity, false)
        }
        namePlate?.setVisible(visible)
    }

    /**
     * 调试：把整层数字画面沿**屏面法线**再挪一段（米，正 = 更靠近观测者）。
     *
     * 只用来回答一个问题：图层看不见，是因为**叠层埋在屏体里被深度挡住**，
     * 还是**根本没画出来**。往观测者一侧挪几毫米后画面出现 ⇒ 前者；
     * 怎么挪都不出现 ⇒ 后者。截图 A/B 的后门，产品路径恒为 0。
     *
     * @param meters 沿屏面法线的额外偏移（米；0 = 回到产品位置）
     * @return `true` = 位姿写进去了
     */
    fun setDebugNormalOffset(meters: Float): Boolean {
        if (!meters.isFinite()) return false
        debugNormalOffsetM = meters
        return writeRootPosition()
    }

    /** 叠层根相对屏节点的局部坐标（毫米；调试读数用）。 */
    private fun rootOffsetText(): String {
        val position = runCatching { root.components[TransformComponent::class.java]?.position }.getOrNull()
        val hasTransform = runCatching { root.components[TransformComponent::class.java] != null }.getOrDefault(false)
        return if (position == null) {
            "叠层根=无Transform"
        } else {
            String.format(
                Locale.US,
                "叠层根%s=(%.1f, %.1f, %.1f)mm",
                if (hasTransform) "" else "(缺Transform)",
                position.x * 1000.0,
                position.y * 1000.0,
                position.z * 1000.0,
            )
        }
    }

    /**
     * 把叠层根写回 `(0, 显示区中心 Y, 显示面 Z − 抬升 − 调试偏移)`。
     *
     * 三处常量必须与**资产**对齐：`Screen` 节点局部空间里显示面在 `z = −8.6 mm`
     * （`tools/asset/build_telescope.py` 的 `−SCREEN_DEPTH_M/2 − 0.0006`），
     * 显示区中心在 `y = 130 mm`。写错的后果是整层被屏体挡住 —— 画面上看不出"没画"还是"被挡"。
     *
     * @return `true` = 写进去了
     */
    private fun writeRootPosition(): Boolean = writePanelRootPosition(root, debugNormalOffsetM)

    /** 一行状态（`telescope status`）。 */
    fun describe(): String =
        String.format(
            Locale.US,
            "支架屏 整块=%s 层=%s %s 画面=%d帧(%.1fms) 指示块=%d帧 准星=%s 名字=%s 光标=%s%s",
            if (globallyVisible) "开" else "关",
            layersText(),
            rootOffsetText(),
            previewFrames,
            lastPreviewMs,
            markerFrames,
            if (crosshairState == TelescopeCrosshairState.LOCKED) "绿（已锁定）" else "黄（未锁定）",
            lastLabel ?: "无",
            cursorHit?.let {
                if (cursorShown) String.format(Locale.US, "显示(u=%.3f v=%.3f)", it.u, it.v) else "面板外"
            } ?: "无射线",
            namePlate?.let { " · " + it.describe() } ?: "",
        )

    /**
     * 各层**已写进去的**可见性（`c/s/m/r/u` = 底色 / 星场 / 指示块 / 准星 / 光标，`1` 可见 `0` 隐藏 `?` 没写过）。
     *
     * 为什么需要这一行：`setEntityVisible` 失败是**静默**的，而网格是否建成功、
     * 可见性是否被写进去，在画面上分不出来（"准星看不见"查了两轮都卡在这里）。
     */
    private fun layersText(): String {
        fun flag(value: Boolean?): Char = if (value == null) '?' else if (value) '1' else '0'
        return "c${flag(chromeVisible)}s${flag(starsVisible)}m${flag(markersVisible)}r${flag(reticleVisible)}u${flag(cursorVisible)}"
    }

    private fun setInteractive(visible: Boolean) {
        chromeEntity.setSurfaceInteractive(
            visible, "TelescopePanel", thicknessHalfM = 0.002f,
            localWidth = TelescopePanelLayout.WIDTH_M.toFloat(),
            localHeight = TelescopePanelLayout.HEIGHT_M.toFloat(),
        )
    }

    /** 释放网格与实体（幂等）。 */
    fun dispose() {
        starMesh?.let { mesh -> runCatching { mesh.close() } }
        markerMesh?.let { mesh -> runCatching { mesh.close() } }
        reticleMesh?.let { mesh -> runCatching { mesh.close() } }
        starMesh = null
        markerMesh = null
        reticleMesh = null
        namePlate?.dispose()
        runCatching { starMaterial.close() }
        runCatching { markerMaterial.close() }
        runCatching { reticleMaterial.close() }
        runCatching { cursorMaterial.close() }
        runCatching { chromeMaterial.close() }
        runCatching { root.destroy() }
    }

    /** 星场可见性：只写一次（值没变就不写），并叠加全局开关。 */
    private fun setStarsVisible(visible: Boolean): Boolean {
        val target = visible && globallyVisible
        if (starsVisible == target) return false
        starsVisible = target
        setEntityVisible(starsEntity, target)
        return true
    }

    /** 指示块可见性（同 [setStarsVisible]）。 */
    private fun setMarkersVisible(visible: Boolean): Boolean {
        val target = visible && globallyVisible
        if (markersVisible == target) return false
        markersVisible = target
        setEntityVisible(markersEntity, target)
        return true
    }

    /** 准星可见性（同 [setStarsVisible]）。 */
    private fun setReticleVisible(visible: Boolean): Boolean {
        val target = visible && globallyVisible
        if (reticleVisible == target) return false
        reticleVisible = target
        setEntityVisible(reticleEntity, target)
        return true
    }

    /** 光标可见性（同 [setStarsVisible]）。 */
    private fun setCursorVisible(visible: Boolean): Boolean {
        val target = visible && globallyVisible
        if (cursorVisible == target) return false
        cursorVisible = target
        setEntityVisible(cursorEntity, target)
        return true
    }

    /** 光标 x（网格局部坐标，米）：与 [PanelMeshBuilder] 的镜像口径一致。 */
    private fun cursorXOf(u: Double): Float = -(u - 0.5).toFloat() * TelescopePanelLayout.WIDTH_M.toFloat()

    /** 光标 y（网格局部坐标，米）。 */
    private fun cursorYOf(v: Double): Float = (v - 0.5).toFloat() * TelescopePanelLayout.HEIGHT_M.toFloat()

    /**
     * 0.7° 角直径对应的缩放：`眼到落点距离 / 标称观测距离`。
     *
     * 网格是按 [CURSOR_OBSERVATION_DISTANCE_M] 建好的，所以只差一个纯比例；
     * 缩放同时作用在环半径、环宽、心点、衬边上，**比例不变**（与贴图光标同一套形状）。
     *
     * 眼位缺失 / 非有限值 ⇒ 1（按标称距离画），不猜也不抖。
     * 夹到 [CURSOR_SCALE_MIN]…[CURSOR_SCALE_MAX]：读数异常时不至于画出贴脸巨环或看不见的点。
     */
    private fun cursorScaleFor(eyeToCursorM: Double?): Float {
        if (eyeToCursorM == null || !eyeToCursorM.isFinite() || eyeToCursorM <= 0.0) return 1f
        val scale = eyeToCursorM / CURSOR_OBSERVATION_DISTANCE_M
        return scale.coerceIn(CURSOR_SCALE_MIN.toDouble(), CURSOR_SCALE_MAX.toDouble()).toFloat()
    }

    private fun attachMesh(entity: Entity, mesh: MeshResource): Boolean =
        runCatching {
                val component = entity.components[ModelComponent::class.java] ?: return false
                component.mesh = mesh
                true
            }
            .onFailure { Log.w(TAG, "TELESCOPE-PANEL: 挂网格失败 -> ${it.message}") }
            .getOrDefault(false)

    /**
     * 接上 `attach()` 里已经建好的四份网格（星场 / 指示块 / 准星 / 光标）。
     *
     * 必须做：`createModelEntity` 已经给实体挂了一份网格，如果这里不把引用存起来，
     * 各 setter 会走"新建网格"分支再建一份（同一个实体两次 `createWithMeshModel`），
     * 那一次失败就等于把该层永久隐藏 —— 准星"看不见"就是这么来的。
     */
    private fun adoptInitialMeshes() {
        starMesh = meshOf(starsEntity)
        markerMesh = meshOf(markersEntity)
        reticleMesh = meshOf(reticleEntity)
    }

    /** 读实体当前的网格（没有模型组件时 `null`）。 */
    private fun meshOf(entity: Entity): MeshResource? =
        runCatching { entity.components[ModelComponent::class.java]?.mesh }.getOrNull()

    /**
     * 星场网格：把归一化星点铺满整块显示区。
     *
     * 投影半径取面板**半对角线**（[TelescopePanelLayout.fieldRadiusM]），所以圆形视场
     * 刚好盖住矩形四角：画面铺满、星点不被拉扁。落在面板外的光点直接丢掉
     * （它们本来就在可见区之外，画出来也只是多一层填充）。
     */
    private fun buildPreviewModel(frame: TelescopeFrame): MeshModel {
        val builder = PanelMeshBuilder()
        val halfWidthM = (TelescopePanelLayout.WIDTH_M * 0.5).toFloat()
        val halfHeightM = (TelescopePanelLayout.HEIGHT_M * 0.5).toFloat()
        val fieldRadiusM = TelescopePanelLayout.fieldRadiusM().toFloat()
        val full = frame.fullFrame
        if (full != null) {
            // 铺满视场：不再是一整块同色矩形，而是带**径向暗角**的渐变面。
            // 同色矩形在 0.3 m 观看距离下就是一张灰卡（用户图 2），
            // 渐变之后才读得出"这是发光的视面，边上是视场光阑"。
            builder.shadedRect(
                x0 = -halfWidthM,
                y0 = -halfHeightM,
                x1 = halfWidthM,
                y1 = halfHeightM,
                z = PREVIEW_Z_M,
                base =
                    Color4(
                        full[0].toFloat().coerceIn(0f, 1f),
                        full[1].toFloat().coerceIn(0f, 1f),
                        full[2].toFloat().coerceIn(0f, 1f),
                        1f,
                    ),
                cellsX = FULL_FRAME_CELLS_X,
                cellsY = FULL_FRAME_CELLS_Y,
            )
            return builder.build()
        }
        val ranks = TelescopeImageStyle.spikeRanks(frame.spots.map { it.intensity })
        for (index in frame.spots.indices) {
            val spot = frame.spots[index]
            val x = (spot.x * fieldRadiusM).toFloat()
            val y = (spot.y * fieldRadiusM).toFloat()
            if (abs(x) > halfWidthM || abs(y) > halfHeightM) continue
            // 与目镜像面**同一个公式**：位置用归一化坐标乘本屏的视场半径（= 面板半对角线，
            // 所以矩形四角正好落在目镜视场圆上，即"目镜圆里扣出的内接矩形"），
            // 大小用 [TelescopeImageStyle.displayRadiusM]（统一增益 / 最小可见比例）。
            val radius =
                TelescopeImageStyle
                    .displayRadiusM(spot.radius, fieldRadiusM.toDouble(), spot.isBody, spot.intensity)
                    .toFloat()
            val color =
                Color4(
                    spot.red.toFloat().coerceIn(0f, 1f),
                    spot.green.toFloat().coerceIn(0f, 1f),
                    spot.blue.toFloat().coerceIn(0f, 1f),
                    1f,
                )
            for (layer in TelescopeImageStyle.layersOf(spot)) {
                builder.fan(
                    centerX = x.toDouble(),
                    centerY = y.toDouble(),
                    radiusM = radius * layer.radiusScale,
                    color = color,
                    centerAlpha = layer.centerAlpha,
                    edgeAlpha = layer.edgeAlpha,
                    segments = SPOT_SEGMENTS,
                    z = PREVIEW_Z_M,
                )
            }
            if (TelescopeImageStyle.hasSpikes(spot, ranks[index])) {
                val length = radius * TelescopeImageStyle.SPIKE_LENGTH_SCALE
                val halfWidth = radius * TelescopeImageStyle.SPIKE_HALF_WIDTH_SCALE
                builder.bar(
                    (x - length).toDouble(),
                    (y - halfWidth).toDouble(),
                    (x + length).toDouble(),
                    (y + halfWidth).toDouble(),
                    PREVIEW_Z_M,
                    color,
                    TelescopeImageStyle.SPIKE_ALPHA,
                )
                builder.bar(
                    (x - halfWidth).toDouble(),
                    (y - length).toDouble(),
                    (x + halfWidth).toDouble(),
                    (y + length).toDouble(),
                    PREVIEW_Z_M,
                    color,
                    TelescopeImageStyle.SPIKE_ALPHA,
                )
            }
        }
        return builder.build()
    }

    /** 三个指示块：左条看俯仰、下条看方位、右条看倍率。 */
    private fun buildMarkerModel(
        angles: TelescopeMountAngles,
        zoomFraction: Double,
        thetaMaxRadians: Double,
    ): MeshModel {
        val builder = PanelMeshBuilder()
        val halfWidthM = (TelescopePanelLayout.WIDTH_M * 0.5).toFloat()
        val halfHeightM = (TelescopePanelLayout.HEIGHT_M * 0.5).toFloat()
        val theta = if (thetaMaxRadians.isFinite() && thetaMaxRadians > 0.0) thetaMaxRadians else 1.0

        // 左条：俯仰归一化到 ±θ_max；超出（机械限位）时贴在端点。
        val pitchFraction = (angles.pitchRadians / (2.0 * theta)).coerceIn(-0.5, 0.5)
        val pitchY = (pitchFraction * 2.0 * halfHeightM).toFloat().coerceIn(
            -halfHeightM + MARKER_MARGIN_M,
            halfHeightM - MARKER_MARGIN_M,
        )
        builder.quad(
            x0 = -halfWidthM + MARKER_INSET_M,
            y0 = pitchY - MARKER_HALF_THICKNESS_M,
            x1 = -halfWidthM + TelescopePanelLayout.LEFT_ZONE_MAX_U.toFloat() * TelescopePanelLayout.WIDTH_M.toFloat() -
                MARKER_INSET_M,
            y1 = pitchY + MARKER_HALF_THICKNESS_M,
            z = MARKER_Z_M,
            color = MARKER_COLOR,
        )

        // 下条：方位正 = 左舷，所以 u 随方位角**减小**。
        val yawFraction = (-angles.yawRadians / (2.0 * theta)).coerceIn(-0.5, 0.5)
        val yawX = (yawFraction * 2.0 * halfWidthM).toFloat().coerceIn(
            -halfWidthM + MARKER_MARGIN_M,
            halfWidthM - MARKER_MARGIN_M,
        )
        builder.quad(
            x0 = yawX - MARKER_HALF_THICKNESS_M,
            y0 = -halfHeightM + MARKER_INSET_M,
            x1 = yawX + MARKER_HALF_THICKNESS_M,
            y1 = -halfHeightM + TelescopePanelLayout.BOTTOM_ZONE_MAX_V.toFloat() * TelescopePanelLayout.HEIGHT_M.toFloat() -
                MARKER_INSET_M,
            z = MARKER_Z_M,
            color = MARKER_COLOR,
        )

        // 右条：对数倍率刻度，f = 0 在底部（1×）、f = 1 在顶部（3000×）。
        val fraction = zoomFraction.coerceIn(0.0, 1.0)
        val zoomY = ((fraction - 0.5) * 2.0 * halfHeightM).toFloat().coerceIn(
            -halfHeightM + MARKER_MARGIN_M,
            halfHeightM - MARKER_MARGIN_M,
        )
        builder.quad(
            x0 = -halfWidthM + TelescopePanelLayout.RIGHT_ZONE_MIN_U.toFloat() * TelescopePanelLayout.WIDTH_M.toFloat() +
                MARKER_INSET_M,
            y0 = zoomY - MARKER_HALF_THICKNESS_M,
            x1 = halfWidthM - MARKER_INSET_M,
            y1 = zoomY + MARKER_HALF_THICKNESS_M,
            z = MARKER_Z_M,
            color = MARKER_COLOR,
        )
        return builder.build()
    }

    companion object {

        /** 日志标签。 */
        private const val TAG = "ST-TELESCOPE-PANEL"

        /** 叠层相对屏面再往观测者一侧挪的距离（米）：避免共面闪烁。 */
        private const val SURFACE_LIFT_M: Float = 0.0012f

        /**
         * 静态 chrome 的 z（米）：底色在 0，刻度线提到 −0.4 mm。
         *
         * 刻度必须在星场**之上**（用户口径），所以它比星场更靠近观测者
         * （本地面 +Z 朝向观测者，越负越近）。
         */
        private const val CHROME_Z_M: Float = 0.0002f

        /** 刻度层 z（相对叠层原点，米）：比星场近。 */
        private const val TICK_Z_M: Float = -0.0004f

        /** 星场层 z（米）：在底色之上、刻度之下。 */
        private const val PREVIEW_Z_M: Float = -0.0002f

        /** 指示块层 z（米）：最靠观测者，不被星点盖住。 */
        private const val MARKER_Z_M: Float = -0.0006f

        /** 准星层 z（米）：在指示块之上（准星在画面正中，不与三条刻度重叠）。 */
        private const val RETICLE_Z_M: Float = -0.0008f

        /** 星点核心 / 光晕的分段数：8 段在 1–5 mm 半径上肉眼是圆的（6 段在大星上读得出多边形）。 */
        private const val SPOT_SEGMENTS: Int = 8

        /** 铺满视场时的渐变细分：横向 / 纵向格数（8×5 = 40 格，160 顶点）。 */
        private const val FULL_FRAME_CELLS_X: Int = 8
        private const val FULL_FRAME_CELLS_Y: Int = 5

        // 光点大小口径（显示增益 / 最小可见比例）已统一到 `TelescopeImageStyle`：
        // 目镜与支架屏共用同一个公式，否则同一颗星在两块屏上大小不同（2026-12-03 用户要求内容统一）。

        /** 指示块半厚（米）。 */
        private const val MARKER_HALF_THICKNESS_M: Float = 0.0008f

        /** 指示块与条边缘的内缩（米）。 */
        private const val MARKER_INSET_M: Float = 0.0015f

        /** 指示块离面板端点的最小距离（米）。 */
        private const val MARKER_MARGIN_M: Float = 0.003f

        /** 指示块颜色：琥珀色，与冷色刻度区分。 */
        private val MARKER_COLOR = Color4(1.0f, 0.72f, 0.22f, 1f)

        /** 画面底色：近黑蓝（比纯黑亮一档，读得出"屏是亮的"）。 */
        private val PANEL_BG_COLOR = Color4(0.012f, 0.025f, 0.05f, 1f)

        /** 刻度线颜色。 */
        private val TICK_COLOR = Color4(0.36f, 0.52f, 0.58f, 1f)

        /** 每 5 格的主刻度颜色。 */
        private val MAJOR_TICK_COLOR = Color4(0.62f, 0.80f, 0.86f, 1f)

        /** 边框颜色。 */
        private val BORDER_COLOR = Color4(0.16f, 0.27f, 0.34f, 1f)

        /** 准星颜色：默认**黄色**（未锁定）。 */
        private val RETICLE_YELLOW = Color4(1.0f, 0.82f, 0.18f, 1f)

        /** 准星颜色：锁定后**绿色**。 */
        private val RETICLE_GREEN = Color4(0.25f, 1.0f, 0.40f, 1f)

        /**
         * 在 `Screen` 节点下建出数字画面。
         *
         * @param screenNode 控制屏网格节点（`TelescopeMountRig.screenNode`）
         * @param executor 名字条的后台执行器（组合根提供）；`null` = 名字条不建
         * @param typeface 名字条的字体（组合根提供）；`null` = 名字条不建
         * @return 建好的叠层；平台拒绝时 `null`（屏幕仍有资产自带的待机画面）
         */
        fun attach(screenNode: Entity?, executor: Executor? = null, typeface: Typeface? = null): TelescopePanelRig? {
            if (screenNode == null) {
                Log.w(TAG, "TELESCOPE-PANEL: 缺 Screen 节点，数字画面不建")
                return null
            }
            val root = Entity().apply { setName("TelescopePanelRoot") }
            // 位姿只在这一处算（见 writeRootPosition）：显示区中心 + 沿 −Z 抬 1.2 mm 避开共面闪烁。
            // 写失败就等于整层留在腕球原点（埋进屏体，画面上看不出"没画"），所以这里直接判失败。
            if (!writePanelRootPosition(root, 0f)) {
                Log.w(TAG, "TELESCOPE-PANEL: 叠层位姿写入失败，数字画面不建")
                runCatching { root.destroy() }
                return null
            }

            val chromeMaterial =
                UnlitMaterial.create().apply {
                    setBaseColor(Color4.WHITE)
                    setCullingMode(MaterialCullingMode.NONE)
                    setDepthWrite(true)
                    setDepthTest(true)
                    setApplyToneMapping(false)
                    setOpacity(1f)
                }
            val chrome =
                createModelEntity(
                    model = buildStaticModel(),
                    material = chromeMaterial,
                    name = "TelescopePanelChrome",
                    z = 0f,
                )
            if (chrome == null) {
                runCatching { chromeMaterial.close() }
                runCatching { root.destroy() }
                return null
            }

            val starMaterial =
                UnlitMaterial.create(BlendingMode.ADD).apply {
                    setBaseColor(Color4.WHITE)
                    setCullingMode(MaterialCullingMode.NONE)
                    setDepthWrite(false)
                    setDepthTest(true)
                    setApplyToneMapping(false)
                    setOpacity(1f)
                }
            val stars =
                createModelEntity(
                    model = PanelMeshBuilder().apply {
                        quad(-0.0001f, -0.0001f, 0.0001f, 0.0001f, PREVIEW_Z_M, Color4.WHITE)
                    }.build(),
                    material = starMaterial,
                    name = "TelescopePanelStars",
                    z = 0f,
                )
            if (stars == null) {
                runCatching { chrome.destroy() }
                runCatching { starMaterial.close() }
                runCatching { chromeMaterial.close() }
                runCatching { root.destroy() }
                return null
            }

            val markerMaterial =
                UnlitMaterial.create().apply {
                    setBaseColor(Color4.WHITE)
                    setCullingMode(MaterialCullingMode.NONE)
                    setDepthWrite(false)
                    setDepthTest(true)
                    setApplyToneMapping(false)
                    setOpacity(1f)
                }
            val markers =
                createModelEntity(
                    model = PanelMeshBuilder().build(),
                    material = markerMaterial,
                    name = "TelescopePanelMarkers",
                    z = 0f,
                )
            if (markers == null) {
                runCatching { stars.destroy() }
                runCatching { chrome.destroy() }
                runCatching { markerMaterial.close() }
                runCatching { starMaterial.close() }
                runCatching { chromeMaterial.close() }
                runCatching { root.destroy() }
                return null
            }

            // 准星 / 光标都用**覆盖混合 + 写深度**：
            // ① 描边要靠覆盖才起作用（加法混合下近黑描边等于没画）；
            // ② 写深度让"谁在前"由位置决定，而不是靠实体创建顺序 —— 否则底板后画一次
            //    就会把准星整块盖掉（`depthWrite=false` 时底板不需要跟它比深度）。
            val reticleMaterial =
                UnlitMaterial.create().apply {
                    setBaseColor(Color4.WHITE)
                    setCullingMode(MaterialCullingMode.NONE)
                    setDepthWrite(true)
                    setDepthTest(true)
                    setApplyToneMapping(false)
                    setOpacity(1f)
                }
            val reticle =
                createModelEntity(
                    model = buildReticleModel(TelescopeCrosshairState.AIMING),
                    material = reticleMaterial,
                    name = "TelescopePanelReticle",
                    z = 0f,
                )
            if (reticle == null) {
                runCatching { markers.destroy() }
                runCatching { stars.destroy() }
                runCatching { chrome.destroy() }
                runCatching { reticleMaterial.close() }
                runCatching { markerMaterial.close() }
                runCatching { starMaterial.close() }
                runCatching { chromeMaterial.close() }
                runCatching { root.destroy() }
                return null
            }

            val cursorMaterial =
                UnlitMaterial.create().apply {
                    setBaseColor(Color4.WHITE)
                    setCullingMode(MaterialCullingMode.NONE)
                    setDepthWrite(true)
                    setDepthTest(true)
                    setApplyToneMapping(false)
                    setOpacity(1f)
                }
            val cursor =
                createModelEntity(
                    model = buildCursorModel(),
                    material = cursorMaterial,
                    name = "TelescopePanelCursor",
                    z = 0f,
                )
            if (cursor == null) {
                runCatching { reticle.destroy() }
                runCatching { markers.destroy() }
                runCatching { stars.destroy() }
                runCatching { chrome.destroy() }
                runCatching { cursorMaterial.close() }
                runCatching { reticleMaterial.close() }
                runCatching { markerMaterial.close() }
                runCatching { starMaterial.close() }
                runCatching { chromeMaterial.close() }
                runCatching { root.destroy() }
                return null
            }

            runCatching {
                    root.addChild(chrome)
                    root.addChild(stars)
                    root.addChild(markers)
                    root.addChild(reticle)
                    root.addChild(cursor)
                    screenNode.addChild(root)
                }
                .onFailure {
                    Log.w(TAG, "TELESCOPE-PANEL: 叠层挂载失败 -> ${it.message}")
                    runCatching { root.destroy() }
                    return null
                }

            val namePlate = TelescopeNamePlate.attach(root, executor, typeface)
            setEntityVisible(stars, false)
            setEntityVisible(markers, false)
            setEntityVisible(reticle, false)
            setEntityVisible(cursor, false)
            Log.i(
                TAG,
                String.format(
                    Locale.US,
                    "TELESCOPE-PANEL: 数字画面已挂上 面板=%.0f×%.0fmm 星场半径=%.1fmm 刻度=%d竖/%d横 名字条=%s",
                    TelescopePanelLayout.WIDTH_M * 1000.0,
                    TelescopePanelLayout.HEIGHT_M * 1000.0,
                    TelescopePanelLayout.fieldRadiusM() * 1000.0,
                    TelescopePanelLayout.verticalTickCount(),
                    TelescopePanelLayout.horizontalTickCount(),
                    namePlate != null,
                ),
            )
            return TelescopePanelRig(
                root = root,
                chromeEntity = chrome,
                starsEntity = stars,
                markersEntity = markers,
                reticleEntity = reticle,
                cursorEntity = cursor,
                starMaterial = starMaterial,
                markerMaterial = markerMaterial,
                reticleMaterial = reticleMaterial,
                cursorMaterial = cursorMaterial,
                chromeMaterial = chromeMaterial,
                namePlate = namePlate,
            )
                // 把 attach 里已经建好的网格接上：不接的话第一次 setPreview / setIndicators /
                // setCrosshair 会**再建一份**，第二次创建一旦被平台拒绝，那层就永久隐藏（准星就是这么丢的）。
                .also { rig ->
                    rig.adoptInitialMeshes()
                    rig.setInteractive(true)
                }
        }

        /**
         * 静态层：**全屏底色** + 三条刻度的细线 + 四周边框。
         *
         * 与旧版的关键差别：不再有"左右竖条 / 下横条"的底色块 —— 那些块把画面挤到中间，
         * 正是用户图 2 里"缩略图被刻度围住"的形态。现在底色铺满整块显示区，
         * 刻度只是画在上面的细线（`TICK_Z_M`，比星场更靠近观测者）。
         */
        private fun buildStaticModel(): MeshModel {
            val builder = PanelMeshBuilder()
            val halfWidthM = (TelescopePanelLayout.WIDTH_M * 0.5).toFloat()
            val halfHeightM = (TelescopePanelLayout.HEIGHT_M * 0.5).toFloat()

            // 全屏底色
            builder.quad(-halfWidthM, -halfHeightM, halfWidthM, halfHeightM, CHROME_Z_M, PANEL_BG_COLOR)

            // 边框（画面之上的细框）
            builder.quad(-halfWidthM, -halfHeightM, halfWidthM, -halfHeightM + 0.0012f, TICK_Z_M, BORDER_COLOR)
            builder.quad(-halfWidthM, halfHeightM - 0.0012f, halfWidthM, halfHeightM, TICK_Z_M, BORDER_COLOR)
            builder.quad(-halfWidthM, -halfHeightM, -halfWidthM + 0.0012f, halfHeightM, TICK_Z_M, BORDER_COLOR)
            builder.quad(halfWidthM - 0.0012f, -halfHeightM, halfWidthM, halfHeightM, TICK_Z_M, BORDER_COLOR)

            // 左 / 右竖刻度：每 8 mm 一格，每 5 格加长
            val verticalCount = TelescopePanelLayout.verticalTickCount()
            for (index in 0..verticalCount) {
                val y = -halfHeightM + index * TelescopePanelLayout.TICK_SPACING_M.toFloat()
                if (y > halfHeightM) continue
                val major = index % MAJOR_TICK_EVERY == 0
                val length = if (major) MAJOR_TICK_LENGTH_M else TICK_LENGTH_M
                builder.quad(
                    -halfWidthM + 0.002f,
                    y - TICK_HALF_THICKNESS_M,
                    -halfWidthM + 0.002f + length,
                    y + TICK_HALF_THICKNESS_M,
                    TICK_Z_M,
                    if (major) MAJOR_TICK_COLOR else TICK_COLOR,
                )
                builder.quad(
                    halfWidthM - 0.002f - length,
                    y - TICK_HALF_THICKNESS_M,
                    halfWidthM - 0.002f,
                    y + TICK_HALF_THICKNESS_M,
                    TICK_Z_M,
                    if (major) MAJOR_TICK_COLOR else TICK_COLOR,
                )
            }

            // 下横刻度：同样 8 mm 一格，方向垂直于底边
            val horizontalCount = TelescopePanelLayout.horizontalTickCount()
            for (index in 0..horizontalCount) {
                val x = -halfWidthM + index * TelescopePanelLayout.TICK_SPACING_M.toFloat()
                if (x > halfWidthM) continue
                val major = index % MAJOR_TICK_EVERY == 0
                val length = if (major) MAJOR_TICK_LENGTH_M else TICK_LENGTH_M
                builder.quad(
                    x - TICK_HALF_THICKNESS_M,
                    -halfHeightM + 0.002f,
                    x + TICK_HALF_THICKNESS_M,
                    -halfHeightM + 0.002f + length,
                    TICK_Z_M,
                    if (major) MAJOR_TICK_COLOR else TICK_COLOR,
                )
            }
            return builder.build()
        }

        /**
         * 中央准星：四段细线（上 / 下 / 左 / 右），**中心完全留空**。
         *
         * ## 尺寸口径
         *
         * 2026-12-02 第二次改（用户："准心线条太粗、准心太大、中心要空白"）：
         * 在"看得见"的版本（臂长 15 mm / 线宽 2.6 mm / 中心 1.6 mm + 1.3 mm 中心点）基础上
         * - 线宽 **1/3**：半宽 1.3 mm → **0.43 mm**（线宽 0.87 mm ≈ 0.7 px）；
         * - 四臂长 **1/2**：臂长 15 mm → **7.5 mm**（整块 15 mm 见方 ≈ 12 px）；
         * - **去掉中心点**，并把中段空隙放大到 2.5 mm ⇒ 中心空白 2×(gap − outline) ≈ 4.1 mm
         *   （≈ 3.3 px），瞄准的天体光点（含光晕，半径 = 2.8× 核心）在正中不会被十字压住。
         *
         * 变细后仍靠**深色描边**保对比：描边外扩量同步缩到 0.45 mm，总视觉宽度
         * `0.87 + 2×0.45 ≈ 1.8 mm ≈ 1.4 px`，压在亮视面上仍有轮廓（BUG-0247 的教训：
         * 线不能亚像素，也不能用加法混合）。
         */
        private fun buildReticleModel(state: TelescopeCrosshairState): MeshModel {
            val builder = PanelMeshBuilder()
            val color = if (state == TelescopeCrosshairState.LOCKED) RETICLE_GREEN else RETICLE_YELLOW
            val half = TelescopePanelLayout.RETICLE_LINE_HALF_WIDTH_M.toFloat()
            val arm = TelescopePanelLayout.RETICLE_ARM_HALF_M.toFloat()
            val outline = RETICLE_OUTLINE_M
            // 中心空白按"净空白 + 描边"给：描边向外长，不会蚕食用户要求的那块空白
            val gap = TelescopePanelLayout.RETICLE_CENTER_HOLE_HALF_M.toFloat() + outline
            val outlineZ = RETICLE_Z_M + RETICLE_OUTLINE_BACK_M
            // 先画描边（更远一层），再画彩色层（更近）：同一次绘制里靠深度决定谁盖谁
            builder.quad(-half - outline, gap - outline, half + outline, arm + outline, outlineZ, RETICLE_OUTLINE_COLOR)
            builder.quad(-half - outline, -arm - outline, half + outline, -gap + outline, outlineZ, RETICLE_OUTLINE_COLOR)
            builder.quad(gap - outline, -half - outline, arm + outline, half + outline, outlineZ, RETICLE_OUTLINE_COLOR)
            builder.quad(-arm - outline, -half - outline, -gap + outline, half + outline, outlineZ, RETICLE_OUTLINE_COLOR)
            // 上 / 下 / 左 / 右 —— 中心不画任何东西（瞄准光点要从这儿露出来）
            builder.quad(-half, gap, half, arm, RETICLE_Z_M, color)
            builder.quad(-half, -arm, half, -gap, RETICLE_Z_M, color)
            builder.quad(gap, -half, arm, half, RETICLE_Z_M, color)
            builder.quad(-arm, -half, -gap, half, RETICLE_Z_M, color)
            return builder.build()
        }

        /**
         * 手柄落点光标：**琥珀色圆环 + 中心点**，外面垫一圈近黑衬边。
         *
         * 形状 / 比例 / 颜色来自 [PointerCursorStyle]（2026-12-04 跨屏统一：与四屏 HUD、
         * 沉浸星图 HUD、仪表台中间屏同一套）。为什么是环而不是实心点：落点常常正好压在
         * 准星 / 被瞄准的天体上，实心点会把它盖住；环只吃掉边缘一圈。
         *
         * ## 尺寸与可见性层（不属于样式）
         *
         * 角直径按统一样式 0.7°，但支架屏在约 2.2 m 外，换算出来的环宽只有 1.2 mm
         * （≈1 px）—— 旧版 0.7 mm 环宽的教训就是"亚像素等于没画"（BUG-0248）。
         * 所以这里**只在这一处**把环宽夹到 [CURSOR_MIN_STROKE_M]，并保留近黑衬边：
         * 暗底靠琥珀、亮底靠黑边，两种视面上都读得出来。
         *
         * 网格只建一次（圆心在原点），每帧只改实体位置 —— 不做网格重建。
         */
        private fun buildCursorModel(): MeshModel {
            val builder = PanelMeshBuilder()
            val segments = CURSOR_SEGMENTS
            val outer = CURSOR_RADIUS_M
            val inner = CURSOR_RADIUS_M - CURSOR_THICKNESS_M
            val haloOuter = outer + CURSOR_HALO_M
            val haloInner = inner - CURSOR_HALO_M
            val haloZ = CURSOR_Z_M + CURSOR_HALO_BACK_M
            for (index in 0 until segments) {
                val a0 = 2.0 * Math.PI * index / segments
                val a1 = 2.0 * Math.PI * (index + 1) / segments
                // 先画衬边环（更远一层），再画琥珀环（更近）：同一次绘制里靠深度决定谁盖谁
                builder.ringSegment(
                    outer0X = (cos(a0) * haloOuter).toFloat(),
                    outer0Y = (sin(a0) * haloOuter).toFloat(),
                    outer1X = (cos(a1) * haloOuter).toFloat(),
                    outer1Y = (sin(a1) * haloOuter).toFloat(),
                    inner0X = (cos(a0) * haloInner).toFloat(),
                    inner0Y = (sin(a0) * haloInner).toFloat(),
                    inner1X = (cos(a1) * haloInner).toFloat(),
                    inner1Y = (sin(a1) * haloInner).toFloat(),
                    z = haloZ,
                    color = CURSOR_HALO_COLOR,
                )
                builder.ringSegment(
                    outer0X = (cos(a0) * outer).toFloat(),
                    outer0Y = (sin(a0) * outer).toFloat(),
                    outer1X = (cos(a1) * outer).toFloat(),
                    outer1Y = (sin(a1) * outer).toFloat(),
                    inner0X = (cos(a0) * inner).toFloat(),
                    inner0Y = (sin(a0) * inner).toFloat(),
                    inner1X = (cos(a1) * inner).toFloat(),
                    inner1Y = (sin(a1) * inner).toFloat(),
                    z = CURSOR_Z_M,
                    color = CURSOR_COLOR,
                )
            }
            // 中心点：告诉玩家"这一帧确实指到了"（先衬边、后琥珀，同环的做法）。
            // 用同心扇而不是方块：贴图型光标的心点是圆形渐变，方块在同一场景里一眼看出是两套样式。
            builder.fan(
                centerX = 0.0,
                centerY = 0.0,
                radiusM = (CURSOR_DOT_HALF_M + CURSOR_HALO_M).toDouble(),
                color = CURSOR_HALO_COLOR,
                centerAlpha = 1.0,
                edgeAlpha = 1.0,
                segments = CURSOR_SEGMENTS,
                z = haloZ,
            )
            builder.fan(
                centerX = 0.0,
                centerY = 0.0,
                radiusM = CURSOR_DOT_HALF_M.toDouble(),
                color = CURSOR_COLOR,
                centerAlpha = 1.0,
                edgeAlpha = PointerCursorStyle.DOT_EDGE_BRIGHTNESS.toDouble(),
                segments = CURSOR_SEGMENTS,
                z = CURSOR_Z_M,
            )
            return builder.build()
        }

        /**
         * 把叠层根写到显示面正前方。
         *
         * 这里是**唯一**计算叠层原点的位置（`attach()` 与调试偏移共用）：
         * `Screen` 节点局部空间里显示面在 `z = −8.6 mm`、显示区中心在 `y = 130 mm`
         * （`tools/asset/build_telescope.py`：`−SCREEN_DEPTH_M/2 − 0.0006`、`SCREEN_HEIGHT_M/2 + SCREEN_STALK_M`）。
         *
         * @param root 叠层根实体
         * @param extraOffsetM 额外的法线偏移（米，正 = 更靠近观测者；产品路径 0）
         * @return `true` = 写进去了（`false` = 实体没有 `TransformComponent`，调用方应当放弃建层）
         */
        private fun writePanelRootPosition(root: Entity, extraOffsetM: Float): Boolean =
            runCatching {
                    val transform = root.components[TransformComponent::class.java] ?: return false
                    transform.setPosition(
                        Vector3(
                            0f,
                            TelescopePanelLayout.SURFACE_LOCAL_Y_M.toFloat(),
                            TelescopePanelLayout.SURFACE_LOCAL_Z_M.toFloat() - SURFACE_LIFT_M - extraOffsetM,
                        ),
                    )
                    true
                }
                .onFailure { Log.w(TAG, "TELESCOPE-PANEL: 叠层位姿写入失败 -> ${it.message}") }
                .getOrDefault(false)

        /** 用网格 + 材质建一个 ModelEntity（失败返回 `null`，并回收已建网格）。 */
        private fun createModelEntity(
            model: MeshModel,
            material: UnlitMaterial,
            name: String,
            z: Float,
        ): Entity? =
            runCatching {
                    val mesh = MeshResource.createWithMeshModel(model, panelBoundingBox(), name + "Mesh")
                    ModelEntity(mesh = mesh, material = material)
                        .apply {
                            setName(name)
                            components[TransformComponent::class.java]?.setPosition(Vector3(0f, 0f, z))
                        }
                }
                .onFailure {
                    Log.w(TAG, "TELESCOPE-PANEL: $name 创建失败 -> ${it.message}")
                    runCatching { material.close() }
                }
                .getOrNull()

        /** 包围盒：薄片，z 半尺寸 5 mm 免得被视锥裁掉。 */
        private fun panelBoundingBox(): BoundingBox =
            BoundingBox(
                Vector3.ZERO,
                Vector3(
                    (TelescopePanelLayout.WIDTH_M * 0.5).toFloat(),
                    (TelescopePanelLayout.HEIGHT_M * 0.5).toFloat(),
                    0.005f,
                ),
            )

        /** 指示块状态指纹：量化为 0.1 mm / 0.001 倍率刻度，避免每帧重建。 */
        private fun markerHash(
            angles: TelescopeMountAngles,
            zoomFraction: Double,
            thetaMaxRadians: Double,
        ): Long {
            fun quantize(value: Double, scale: Double): Long =
                if (!value.isFinite()) 0L else Math.round(value * scale)
            return quantize(angles.pitchRadians, 10_000.0) * 31 +
                quantize(angles.yawRadians, 10_000.0) * 131 +
                quantize(zoomFraction, 1_000.0) * 137 +
                quantize(thetaMaxRadians, 10_000.0) * 149
        }

        /** 每几格加长一次。 */
        private const val MAJOR_TICK_EVERY: Int = 5

        /** 普通刻度长度（米）。 */
        private const val TICK_LENGTH_M: Float = 0.005f

        /** 主刻度长度（米）。 */
        private const val MAJOR_TICK_LENGTH_M: Float = 0.011f

        /** 刻度线半厚（米）。 */
        private const val TICK_HALF_THICKNESS_M: Float = 0.00024f

        /**
         * 准星描边的外扩量（米）：**0.45 mm**（≈0.5 px 暗边）。
         *
         * 线宽缩到 1/3 后，描边也必须同步缩，否则"深色描边"会把整条线又撑回 2 mm 级，
         * 用户要求的"变细"就白改了。0.45 mm 是"能看出轮廓"与"不再变粗"的折中：
         * 总视觉宽度 `0.87 + 2×0.45 ≈ 1.8 mm ≈ 2 px`。
         *
         * 三个**几何语义**常量（线宽 / 臂长 / 中心净空白）的唯一权威在
         * [TelescopePanelLayout]（纯 Kotlin，可被 JVM 测试锁住）；这里只留渲染细节。
         */
        private const val RETICLE_OUTLINE_M: Float = 0.00045f

        /** 描边层的深度偏移（米，越正越远）：比彩色层远 0.02 mm，深度测试让彩色层盖住它。 */
        private const val RETICLE_OUTLINE_BACK_M: Float = 0.00002f

        /** 描边颜色：近黑，只为了让准星在亮视面上有轮廓（加法 / 覆盖都读得出）。 */
        private val RETICLE_OUTLINE_COLOR = Color4(0.02f, 0.02f, 0.03f, 1f)

        /** 光标层 z（米）：比准星更近，落点压在准星上也看得见。 */
        private const val CURSOR_Z_M: Float = -0.0011f

        /**
         * 支架屏光标的**建模参考距离**（米）。
         *
         * 2.2 m：玩家站在望远镜前的典型眼到屏距离（`docs/changes/2026-12-02-…` §2.4 实测口径）。
         * 网格按这个距离的 0.7° 角直径建一次；**每帧再按真实眼距缩放**（[cursorScaleFor]），
         * 所以它只是"网格的基准尺寸"，不再是"屏上的实际尺寸"。
         */
        private const val CURSOR_OBSERVATION_DISTANCE_M: Float = 2.2f

        /**
         * 光标"网格边长"（米）：0.7° 角直径在 [CURSOR_OBSERVATION_DISTANCE_M] 处的换算结果。
         *
         * 环半径 / 环宽 / 心点半径都从这里按 [PointerCursorStyle] 的比例算，
         * 保证与四屏 HUD、星图 HUD、仪表台中间屏是同一套形状比例；
         * 实际显示尺寸由每帧的眼距缩放（[cursorScaleFor]）给出。
         */
        private val CURSOR_QUAD_SIDE_M: Float =
            PointerCursorStyle.quadSideMeters(CURSOR_OBSERVATION_DISTANCE_M)

        /** 光标圆环外半径（米）：统一样式的 `0.40 × 贴图边长`。 */
        private val CURSOR_RADIUS_M: Float = PointerCursorStyle.ringRadiusM(CURSOR_QUAD_SIDE_M)

        /**
         * 光标圆环线宽（米）：统一样式是 `ringStrokeM`（当前 `0.08 × 边长`，见
         * [PointerCursorStyle.RING_STROKE_RATIO]），但**夹到 [CURSOR_MIN_STROKE_M]** ——
         * 0.8–1.2 px/mm 的屏上更细的环不到 1 px，会重演 BUG-0248 的"亚像素环看不见"。
         * 这是可见性下限，不是样式的一部分。
         */
        private val CURSOR_THICKNESS_M: Float =
            maxOf(PointerCursorStyle.ringStrokeM(CURSOR_QUAD_SIDE_M), CURSOR_MIN_STROKE_M)

        /** 光标中心点半径（米）：统一样式的 `0.16 × 贴图边长`（这里约 4.3 mm）。 */
        private val CURSOR_DOT_HALF_M: Float = PointerCursorStyle.dotRadiusM(CURSOR_QUAD_SIDE_M)

        /**
         * 落点光标外圈的**深色衬边**宽度（米）：按统一样式的环半径比例给（这里约 1.9 mm）。
         *
         * 支架屏会铺满亮行星，加法混合在那里等于没画，所以光标是**不透明输出**并垫一圈
         * 近黑衬边：暗底上琥珀看得见，亮底上黑边把环圈出来。与准星衬边同一个做法。
         */
        private val CURSOR_HALO_M: Float = PointerCursorStyle.haloWidthM(CURSOR_QUAD_SIDE_M)

        /** 光标衬边层的深度偏移（米，更远 = 正）：比彩色层远 0.02 mm，彩色层盖住它。 */
        private const val CURSOR_HALO_BACK_M: Float = 0.00002f

        /** 光标圆环分段数：32 段在约 11 mm 半径上每段 2 mm，看不出折线。 */
        private const val CURSOR_SEGMENTS: Int = 32

        /**
         * 环宽可见性下限（米）：2.2 mm。
         *
         * 依据：面板约 0.8–1.2 px/mm，2.2 mm 在最终屏上约 1.8–2.6 px；再细就会采样不足
         * （BUG-0248：0.7 mm 环宽打出来一个青色像素都没有）。
         */
        private const val CURSOR_MIN_STROKE_M: Float = 0.0022f

        /**
         * 光标缩放的上下限（无单位，相对 [CURSOR_OBSERVATION_DISTANCE_M]）。
         *
         * 0.2 / 2.0 = 0.44 m–4.4 m 的眼距。面板装在目镜旁，玩家能凑到 0.3 m 也能退到 3 m；
         * 超出这个范围多半是眼位读数坏了（BUG-0250 那类"位置不在真实眼位"），
         * 这时宁可画标称尺寸，也不要画出贴脸巨环 / 看不见的点。
         */
        private const val CURSOR_SCALE_MIN: Float = 0.2f

        /** 见 [CURSOR_SCALE_MIN]。 */
        private const val CURSOR_SCALE_MAX: Float = 2.0f

        /** 缩放写入门限：小于这个差值不写（0.5% ≈ 0.1 px，肉眼不可见）。 */
        private const val CURSOR_SCALE_EPSILON: Float = 0.005f

        /** 光标颜色：统一样式的琥珀黄（与 HUD 同一口径，不再单独用青色）。 */
        private val CURSOR_COLOR =
            Color4(PointerCursorStyle.COLOR_R, PointerCursorStyle.COLOR_G, PointerCursorStyle.COLOR_B, 1f)

        /** 光标衬边颜色：近黑（与准星衬边同色），只为了在明亮视面上圈出琥珀环。 */
        private val CURSOR_HALO_COLOR =
            Color4(
                PointerCursorStyle.HALO_COLOR_R,
                PointerCursorStyle.HALO_COLOR_G,
                PointerCursorStyle.HALO_COLOR_B,
                1f,
            )

        /** 光标位置去抖（米）：小于它不重写变换（手抖时省掉每帧的 uniform 写入）。 */
        private const val CURSOR_MOVE_EPSILON_M: Float = 0.0002f
    }
}

/**
 * 面板网格构建器：只加**轴对齐四边形**（法线 −Z，朝观测者），顶点色。
 *
 * 所有坐标都在叠层根（显示区中心）的本地系里，单位米。
 *
 * ## `mirrorX`：为什么默认要镜像
 *
 * 屏面正面是本地 **−Z**，于是本地 `+X` 落在观测者的**左手边**（右手系）。而面板的
 * 归一化坐标 `u = 0` 是"观测者的左"（与 `TelescopePanelLayout` 的 `rightAxis = −X`
 * 一致）。所以"按 `u` 算出来的 x"必须**取反**再写进网格，否则整层内容左右反着画：
 * 星图是镜像的、左竖条跑到屏幕右边、右滑变成左转（2026-12-02 用户反馈的转向问题）。
 *
 * 只镜像**顶点**，不镜像实体变换：文字类元素（名字条）自带贴图 UV，另行处理。
 */
private class PanelMeshBuilder(private val mirrorX: Boolean = true) {
    private val positions = ArrayList<Vector3>()
    private val normals = ArrayList<Vector3>()
    private val colors = ArrayList<Color4>()
    private val indices = ArrayList<Int>()

    /** 把"按 u 算出的 x"换成网格里真正要写的 x（见类注释）。 */
    private fun px(x: Float): Float = if (mirrorX) -x else x

    /**
     * 加一个矩形。
     *
     * @param x0 左边界（米）
     * @param y0 下边界（米）
     * @param x1 右边界（米）
     * @param y1 上边界（米）
     * @param z 深度（米；越负越靠近观测者）
     * @param color 顶点色
     */
    fun quad(x0: Float, y0: Float, x1: Float, y1: Float, z: Float, color: Color4) {
        val base = positions.size
        val xa = px(x0)
        val xb = px(x1)
        positions += Vector3(xa, y0, z)
        positions += Vector3(xb, y0, z)
        positions += Vector3(xb, y1, z)
        positions += Vector3(xa, y1, z)
        repeat(4) {
            normals += Vector3(0f, 0f, -1f)
            colors += color
        }
        indices += base
        indices += base + 1
        indices += base + 2
        indices += base
        indices += base + 2
        indices += base + 3
    }

    /**
     * 加一个同心扇（中心 + `segments` 个边缘点）：显示画面里的"软边圆点"。
     *
     * @param centerX 圆心 x（米）
     * @param centerY 圆心 y（米）
     * @param radiusM 半径（米；非正或非有限时忽略）
     * @param color 顶点原色
     * @param centerAlpha 中心亮度系数
     * @param edgeAlpha 边缘亮度系数
     * @param segments 分段数（≥ 3）
     * @param z 深度（米；越负越靠近观测者。**必须显式给**：星点层要压在底色之上、刻度之下，
     *   以前这里写死 `0f`，与底色层只差 0.2 mm，三星点在某些机位上被底色挡住过）
     */
    fun fan(
        centerX: Double,
        centerY: Double,
        radiusM: Double,
        color: Color4,
        centerAlpha: Double,
        edgeAlpha: Double,
        segments: Int,
        z: Float,
    ) {
        if (!radiusM.isFinite() || radiusM <= 0.0) return
        if (!centerX.isFinite() || !centerY.isFinite()) return
        val count = segments.coerceAtLeast(3)
        val base = positions.size
        val cx = px(centerX.toFloat())
        positions += Vector3(cx, centerY.toFloat(), z)
        normals += Vector3(0f, 0f, -1f)
        colors += scaled(color, centerAlpha)
        val rim = scaled(color, edgeAlpha)
        for (i in 0 until count) {
            val angle = 2.0 * Math.PI * i / count
            positions +=
                Vector3(
                    px((centerX + cos(angle) * radiusM).toFloat()),
                    (centerY + sin(angle) * radiusM).toFloat(),
                    z,
                )
            normals += Vector3(0f, 0f, -1f)
            colors += rim
        }
        for (i in 0 until count) {
            indices += base
            indices += base + 1 + i
            indices += base + 1 + (i + 1) % count
        }
    }

    /**
     * 加一根细长条：十字星芒的一臂。
     *
     * @param x0 起点 x（米）
     * @param y0 起点 y（米）
     * @param x1 终点 x（米）
     * @param y1 终点 y（米）
     * @param z 深度（米）
     * @param color 顶点原色
     * @param alpha 亮度系数
     */
    fun bar(x0: Double, y0: Double, x1: Double, y1: Double, z: Float, color: Color4, alpha: Double) {
        quad(x0.toFloat(), y0.toFloat(), x1.toFloat(), y1.toFloat(), z, scaled(color, alpha))
    }

    /**
     * 加一块**带径向暗角**的矩形（铺满视场时用）。
     *
     * 均匀矩形在 0.3 m 观看距离下读成"一张灰卡"（用户图 2）；按
     * [TelescopeImageStyle.rectFalloff] 四角落到 0.55，才读得出"发光的视面 + 视场光阑"。
     *
     * @param x0 左边界（米）
     * @param y0 下边界（米）
     * @param x1 右边界（米）
     * @param y1 上边界（米）
     * @param z 深度（米）
     * @param base 中心处的原色
     * @param cellsX 横向格数（≥ 1）
     * @param cellsY 纵向格数（≥ 1）
     */
    fun shadedRect(
        x0: Float,
        y0: Float,
        x1: Float,
        y1: Float,
        z: Float,
        base: Color4,
        cellsX: Int,
        cellsY: Int,
    ) {
        val nx = cellsX.coerceAtLeast(1)
        val ny = cellsY.coerceAtLeast(1)
        val halfWidth = (x1 - x0) * 0.5
        val halfHeight = (y1 - y0) * 0.5
        for (iy in 0 until ny) {
            val ya = y0 + (y1 - y0) * iy / ny
            val yb = y0 + (y1 - y0) * (iy + 1) / ny
            for (ix in 0 until nx) {
                val xa = x0 + (x1 - x0) * ix / nx
                val xb = x0 + (x1 - x0) * (ix + 1) / nx
                val base0 = positions.size
                val corners =
                    arrayOf(
                        xa to ya,
                        xb to ya,
                        xb to yb,
                        xa to yb,
                    )
                for ((cx, cy) in corners) {
                    positions += Vector3(px(cx), cy, z)
                    normals += Vector3(0f, 0f, -1f)
                    colors +=
                        scaled(
                            base,
                            TelescopeImageStyle.rectFalloff(
                                cx.toDouble(),
                                cy.toDouble(),
                                halfWidth.toDouble(),
                                halfHeight.toDouble(),
                            ),
                        )
                }
                indices += base0
                indices += base0 + 1
                indices += base0 + 2
                indices += base0
                indices += base0 + 2
                indices += base0 + 3
            }
        }
    }

    private fun scaled(color: Color4, alpha: Double): Color4 {
        val a = if (alpha.isFinite()) alpha.coerceIn(0.0, 1.0).toFloat() else 1f
        return Color4(color.red * a, color.green * a, color.blue * a, color.alpha)
    }

    /**
     * 加一段圆环（内外圈各两点，拼成一个四边形）。
     *
     * 只用来画手柄落点光标：环面比实心圆更不挡被瞄准的目标。
     *
     * @param outer0X 外圈起点 x（米）
     * @param outer0Y 外圈起点 y（米）
     * @param outer1X 外圈终点 x（米）
     * @param outer1Y 外圈终点 y（米）
     * @param inner0X 内圈起点 x（米）
     * @param inner0Y 内圈起点 y（米）
     * @param inner1X 内圈终点 x（米）
     * @param inner1Y 内圈终点 y（米）
     * @param z 深度（米）
     * @param color 顶点色
     */
    fun ringSegment(
        outer0X: Float,
        outer0Y: Float,
        outer1X: Float,
        outer1Y: Float,
        inner0X: Float,
        inner0Y: Float,
        inner1X: Float,
        inner1Y: Float,
        z: Float,
        color: Color4,
    ) {
        val base = positions.size
        positions += Vector3(px(outer0X), outer0Y, z)
        positions += Vector3(px(outer1X), outer1Y, z)
        positions += Vector3(px(inner1X), inner1Y, z)
        positions += Vector3(px(inner0X), inner0Y, z)
        repeat(4) {
            normals += Vector3(0f, 0f, -1f)
            colors += color
        }
        indices += base
        indices += base + 1
        indices += base + 2
        indices += base
        indices += base + 2
        indices += base + 3
    }

    /** 生成网格；没有任何四边形时返回一个零面积占位三角形（平台不接受空网格）。 */
    fun build(): MeshModel {
        if (positions.isEmpty()) {
            return MeshModel(
                positions = listOf(Vector3.ZERO, Vector3.ZERO, Vector3.ZERO),
                triangleIndices = listOf(0, 1, 2),
                normals = listOf(Vector3(0f, 0f, -1f), Vector3(0f, 0f, -1f), Vector3(0f, 0f, -1f)),
                colors = listOf(Color4(0f, 0f, 0f, 0f), Color4(0f, 0f, 0f, 0f), Color4(0f, 0f, 0f, 0f)),
            )
        }
        return MeshModel(
            positions = positions,
            triangleIndices = indices,
            normals = normals,
            colors = colors,
        )
    }
}

/** 实体可见性（`ModelComponent.isVisible`；组件缺失时静默忽略）。 */
private fun setEntityVisible(entity: Entity, visible: Boolean) {
    runCatching { entity.components[ModelComponent::class.java]?.isVisible = visible }
}
