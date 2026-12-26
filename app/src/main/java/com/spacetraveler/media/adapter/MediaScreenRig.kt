package com.spacetraveler.media.adapter

import com.spacetraveler.platform.addRoomEntity
import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.VideoComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.VideoMaterial
import com.pico.spatial.core.ecs.video.DisplayMode
import com.pico.spatial.core.ecs.video.VideoDimensionMode
import com.spacetraveler.debug.perf.ProbeMeter
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.media.MediaPanelSpec
import com.spacetraveler.media.MediaProjection
import com.spacetraveler.media.MediaSessionState
import com.spacetraveler.media.MediaStereoPacking
import com.spacetraveler.media.stereoPacking
import com.spacetraveler.window.probe.WindowLayerDepthProbe

/**
 * 系统显示屏窗口里的**平面视频面**：一块 `createVideoPanel` 网格。
 *
 * ## 为什么窗口里永远只有平面（2026-12-06 修正）
 *
 * 180° / 360° 的**真正画面**画在沉浸 Stage 的球面 / 半球面上（见 `MediaImmersiveRig`）。
 * 窗口是矩形视口，把球塞进来只会被窗口边界裁成一块矩形切片 —— 那正是用户反馈的
 * "播放前屏幕一直保持平直形态"。所以窗口只画**平面预览**（由
 * `MediaProjection.windowCarrier()` 决定用单眼还是左右），球一定在 Stage 里。
 *
 * ## 每个片源保留一个输出和一个窗口实体
 *
 * VideoComponent 通过材质采样共享的视频输出。换投影只更新网格与材质，
 * 保留当前实体、解码器和播放位置。换片源才切换输出。
 *
 * ## 线程
 *
 * 只在主线程调用（`SpatialView.initial` / Compose 事件都在主线程）。
 * 建网格失败不抛给界面：转成 `state.onError(...)`，窗口里画错误态。
 *
 * @param session 播放会话状态（只用于把失败写进错误态；视频数据由平台直接绑到网格上）
 */
class MediaScreenRig(private val session: MediaSessionState) : MediaPlayerSink {

    /** 当前片源挂到场景里的实体。换投影时沿用。 */
    private var entity: Entity? = null

    /** 实体上那个视频组件；换网格 / 材质时直接改它的属性。 */
    private var component: VideoComponent? = null
    private var boundMaterial: VideoMaterial? = null

    /** 实体上的位姿：探针改偏置时直接写它的 z（米）。 */
    private var transform: TransformComponent? = null

    /** 当前网格；换投影时换成新的，旧的关掉。 */
    private var mesh: MeshResource? = null

    /** 当前**窗口预览**用的投影（永远是平面投影，见文件头）。 */
    private var projection: MediaProjection = MediaProjection.FLAT_MONO

    /** 平面面板的物理宽（米），由界面按窗口 dp 换算后传进来。 */
    private var panelWidthM: Float = 1.6f

    /** 平面面板的物理高（米）。 */
    private var panelHeightM: Float = 0.9f

    /** 场景内容句柄：`SpatialView.initial` 给的，建实体时要用。 */
    private var content: SpatialViewContent? = null

    /** 视频材质正在采样的输出。 */
    private var boundOutput: MediaVideoOutput? = null

    /**
     * 挂到场景（幂等：`SpatialView` 的 `content` lambda 每次重组都会重跑）。
     *
     * 换源时 [MediaPlayerRig] 会关闭旧纹理。输出变化后必须重新绑定视频组件。
     *
     * @param content 平台给的场景句柄（加实体的唯一入口）
     * @param output 与球面共享的视频输出
     */
    fun attach(content: SpatialViewContent, output: MediaVideoOutput) {
        this.content = content
        if (entity != null && boundOutput === output) return
        if (entity != null) destroyEntity()
        ProbeMeter.measure("video.rebuild") { rebuild(output, project = projection) }
    }

    /** 换源前解绑（`MediaPlayerSink.onPlayerDetached`）。保留 [content] 供重建。 */
    override fun onPlayerDetached() {
        destroyEntity()
    }

    /** 换源后用新实例重建（`MediaPlayerSink.onPlayerAttached`）。 */
    override fun onPlayerAttached(output: MediaVideoOutput) {
        if (content == null) return
        ProbeMeter.measure("video.rebuild") { rebuild(output, project = projection) }
    }

    /**
     * 设置窗口预览投影（调用方先用 `MediaProjection.windowCarrier()` 把沉浸投影换成平面）。
     *
     * @return 真的换了时 true
     */
    fun setProjection(next: MediaProjection, output: MediaVideoOutput): Boolean {
        if (next == projection && entity != null) return false
        projection = next
        ProbeMeter.measure("video.rebuild") { rebuild(output, project = next) }
        return true
    }

    /** 当前窗口预览用的投影。 */
    fun currentProjection(): MediaProjection = projection

    /**
     * 设置平面面板的物理尺寸（米）。窗口尺寸变化或视频帧比例到达时调用。
     *
     * 尺寸真变了才换网格，避免每次重组都重造。
     */
    fun setPanelSize(widthM: Float, heightM: Float, output: MediaVideoOutput) {
        val changed =
            kotlin.math.abs(widthM - panelWidthM) > SIZE_EPSILON_M ||
                kotlin.math.abs(heightM - panelHeightM) > SIZE_EPSILON_M
        panelWidthM = widthM
        panelHeightM = heightM
        if (!changed) return
        rebuild(output, project = projection)
    }

    /** 场景销毁（窗口关闭 / 切走过场）：释放实体与网格。播放器由 `MediaPlayerRig` 自己释放。 */
    fun release() {
        destroyEntity()
        content = null
    }

    /**
     * 建好实体（首次）或原地换网格（后续）。
     *
     * @param output 与球面共享的视频输出
     * @param project 目标预览投影（平面）
     */
    private fun rebuild(output: MediaVideoOutput, project: MediaProjection) {
        val scene = content
        if (scene == null) {
            Log.i(TAG, "MEDIA-SCREEN: 场景句柄还没到，等 attach 再建")
            return
        }
        val freshMesh =
            runCatching {
                MeshResource.createVideoPanel(
                    panelWidthM,
                    panelHeightM,
                    MediaPanelSpec.PANEL_CORNER_RADIUS_M,
                )
            }
                .onFailure { Log.w(TAG, "MEDIA-SCREEN: 建网格失败（${project.logName}）-> ${it.message}") }
                .getOrNull()
        if (freshMesh == null) {
            session.onError("网格创建失败（${project.logName}）")
            return
        }
        val freshMaterial = buildMaterial(project)
        runCatching { output.bind(freshMaterial) }.onFailure {
            runCatching { freshMesh.close() }
            Log.w(TAG, "MEDIA-SCREEN: 无法绑定视频纹理", it)
            session.onError("无法绑定视频纹理")
            return
        }
        val existing = component
        if (existing != null) {
            // 窗口尺寸或投影改变时沿用解码器和实体。
            existing.setMesh(freshMesh)
            existing.setMaterial(freshMaterial)
            runCatching { boundMaterial?.unbindSurfaceRenderTexture() }
            boundMaterial = freshMaterial
            existing.setDisplayMode(displayModeOf(project))
            // 旧网格已经不在渲染图里了，主动关掉，否则每切一次投影就漏一块顶点/索引。
            mesh?.let { runCatching { it.close() } }
            mesh = freshMesh
            boundOutput = output
            Log.i(TAG, "MEDIA-SCREEN: 已换预览面 投影=${project.logName} ${panelWidthM}x${panelHeightM}m")
            return
        }
        val fresh = Entity()
        fresh.setName("MediaPreviewPanel_${project.name}")
        // 面板贴在窗口背面（z = 0）：页面用 `alignDepth(DepthBack)` + `depth(0.dp)` 把
        // `SpatialView` 的内容原点钉到窗口背面（官方 FAQ《视频面板浮在窗口上方》）。
        // 不要往前推（早先用过 −1 m）：那会被窗口边界裁掉，表现为"只看到磨砂底板"。
        //
        // 但**完全等于 0** 会与窗面共面：逐像素抢像素，表现为紫白/黑白栅格、
        // 且转头时栅格移动（BUG-0298）。所以让 10 mm（`WindowLayerDepthProbe`，
        // 与官方 FAQ 的 `+0.01f` 同一个值），既不会被窗口体积裁掉，也不会与窗面打架。
        val freshTransform = TransformComponent().apply {
            position = Vector3(0f, 0f, WindowLayerDepthProbe.biasM)
        }
        fresh.components.set(freshTransform)
        val created = VideoComponent(freshMesh, freshMaterial)
        // `DisplayMode` 挂在**组件**上（`VideoMaterial` 只有打包方式与剔除面）：
        // 立体预览要让平台按眼别取半幅，否则左右两半会被压进同一只眼。
        created.setDisplayMode(displayModeOf(project))
        fresh.components.set(created)
        runCatching { scene.addRoomEntity(fresh) }
            .onFailure { Log.w(TAG, "MEDIA-SCREEN: addEntity 失败 -> ${it.message}") }
        entity = fresh
        component = created
        boundMaterial = freshMaterial
        transform = freshTransform
        mesh = freshMesh
        boundOutput = output
        // 登记到探针：`media probe` 读实际尺寸 / 偏置，`media probe z0` 复现共面栅格做 A/B。
        WindowLayerDepthProbe.register(
            key = PROBE_KEY,
            kind = KIND_VIDEO,
            facts = {
                WindowLayerDepthProbe.Facts(
                    name = "MediaPreviewPanel_${project.name}",
                    kind = KIND_VIDEO,
                    widthM = panelWidthM,
                    heightM = panelHeightM,
                    textureWidthPx = 0,
                    textureHeightPx = 0,
                )
            },
            applyBias = { meters -> transform?.position = Vector3(0f, 0f, meters) },
        )
        Log.i(
            TAG,
            "MEDIA-SCREEN: 已建预览面 投影=${project.logName} ${panelWidthM}x${panelHeightM}m " +
                "偏置=${WindowLayerDepthProbe.biasM}m",
        )
    }

    /** 建材质：平面窗口用背面剔除（正面朝玩家）。 */
    private fun buildMaterial(project: MediaProjection): VideoMaterial =
        VideoMaterial(
            BlendingMode.OPAQUE,
            dimensionModeOf(project),
            MaterialCullingMode.BACK,
            Color4.BLACK,
        )

    private fun destroyEntity() {
        WindowLayerDepthProbe.unregister(PROBE_KEY)
        transform = null
        entity?.let { runCatching { it.destroy() } }
        entity = null
        component = null
        runCatching { boundMaterial?.unbindSurfaceRenderTexture() }
        boundMaterial = null
        boundOutput = null
        // `MeshResource` 是 `Resource`（`Closeable`），没有 `destroy()`；不关掉会把显存里的
        // 顶点/索引留着（每次换投影都会新建一块，来回切几次就攒起来了）。
        mesh?.let { runCatching { it.close() } }
        mesh = null
    }

    private companion object {

        const val TAG = "SpaceTraveler"

        /** 尺寸变化判据（米）：小于 1 mm 的重建只会白掉一帧。 */
        const val SIZE_EPSILON_M = 0.001f

        /** 探针里的唯一键：一个窗口只有一块视频面，换投影不换键（否则读数里会漏层）。 */
        const val PROBE_KEY = "MediaPreviewPanel"

        /** 探针里的类别名：用来在读数里区分"视频面"与"网页面"。 */
        const val KIND_VIDEO = "视频"

        /** 领域打包方式 → 平台枚举。 */
        fun dimensionModeOf(projection: MediaProjection): VideoDimensionMode =
            when (projection.stereoPacking()) {
                MediaStereoPacking.MONO -> VideoDimensionMode.MONO
                MediaStereoPacking.SIDE_BY_SIDE -> VideoDimensionMode.SIDE_BY_SIDE
                MediaStereoPacking.TOP_AND_DOWN -> VideoDimensionMode.TOP_AND_DOWN
            }

        /** 投影 → 平台显示模式：打包了左右/上下两眼的投影要按眼别取半幅，其余整幅画。 */
        fun displayModeOf(projection: MediaProjection): DisplayMode =
            if (projection.isStereoscopicPacked) DisplayMode.STEREO else DisplayMode.MONO
    }
}
