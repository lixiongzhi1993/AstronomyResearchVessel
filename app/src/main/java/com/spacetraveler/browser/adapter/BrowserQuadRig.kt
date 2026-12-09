package com.spacetraveler.browser.adapter

import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.VideoComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.SurfaceRenderTexture
import com.pico.spatial.core.ecs.resource.VideoMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.window.probe.WindowLayerDepthProbe

/**
 * 网页在窗口里的**那一块面**：一张贴着 `SurfaceRenderTexture` 的矩形网格。
 *
 * ## 与 `MediaScreenRig` 的关系（为什么不是同一个类）
 *
 * | | `MediaScreenRig` | 本类 |
 * | --- | --- | --- |
 * | 纹理来源 | `CypressMediaPlayer` 自带（`VideoPlayerComponent`） | 我们自己建的 `SurfaceRenderTexture` |
 * | 谁往里写像素 | 平台播放器 | 网页引擎（`GeckoDisplay`） |
 * | 换件方式 | 换网格 / 材质，播放器不动 | **只改尺寸**，纹理与网格都不换 |
 *
 * 两件事的唯一共同点是"往一块矩形上贴纹理"。合成一个类会让"浏览器"被迫了解播放器状态机，
 * 所以分开：删掉浏览器不影响玩家。
 *
 * ## 为什么纹理要长期持有
 *
 * 官方文档原文：「To prevent the SurfaceRenderTexture from being garbage collected, we highly
 * recommend maintaining a strong reference ... If you want to reuse the SurfaceRenderTexture
 * instance, please call 'toGlobal()'」。
 * 所以这里把它存成字段（而不是局部变量），并在 [release] 时 `close()`。
 *
 * ## 尺寸
 *
 * 网格尺寸是**米**，由界面按窗口 dp 经 `dpToLength` 换算后传进来；纹理尺寸是**像素**，
 * 用来告诉网页引擎视口多大。两者必须同时更新，否则页面会被拉伸。
 *
 * @param sessionTag 日志里用来区分"是哪一块网页"的短标签（调试探针会打印）
 */
class BrowserQuadRig(private val sessionTag: String) {

    /** 挂到场景里的实体。 */
    private var entity: Entity? = null

    /** 实体上的视频组件（贴纹理的那一个）。 */
    private var component: VideoComponent? = null

    /** 实体上的位姿：探针改偏置时直接写它的 z（米）。 */
    private var transform: TransformComponent? = null

    /** 页面纹理：网页引擎往它里面画。 */
    private var texture: SurfaceRenderTexture? = null

    /** 当前网格（换尺寸时关掉旧的）。 */
    private var mesh: MeshResource? = null

    /** 材质（纹理绑定在它上面）。 */
    private var material: VideoMaterial? = null

    /** 场景句柄：`SpatialView.initial` 给的。 */
    private var content: SpatialViewContent? = null

    /** 面板物理宽（米）。 */
    private var widthM: Float = 1.6f

    /** 面板物理高（米）。 */
    private var heightM: Float = 0.9f

    /** 纹理像素宽。 */
    private var textureWidthPx: Int = DEFAULT_TEXTURE_WIDTH_PX

    /** 纹理像素高。 */
    private var textureHeightPx: Int = DEFAULT_TEXTURE_HEIGHT_PX

    /** 当前是否已经建好实体（界面据此判断要不要再 attach）。 */
    val isAttached: Boolean
        get() = entity != null

    /**
     * 当前的渲染目标（给网页引擎绑）—— 实体还没建时返回 `null`。
     */
    fun renderTexture(): SurfaceRenderTexture? = texture

    /** 纹理像素宽。 */
    fun textureWidth(): Int = textureWidthPx

    /** 纹理像素高。 */
    fun textureHeight(): Int = textureHeightPx

    /**
     * 挂到场景（幂等：`SpatialView` 的 `content` lambda 每次重组都会重跑）。
     *
     * @param content 场景句柄
     */
    fun attach(content: SpatialViewContent) {
        this.content = content
        if (entity != null) return
        build()
    }

    /**
     * 设置面板的物理尺寸与纹理像素尺寸。
     *
     * 像素尺寸只在**真的变了**时才换纹理：换纹理会让网页引擎那边拿到一张新 Surface，
     * Gecko 要重建合成器（几百毫秒的闪黑）。窗口缩放时像素尺寸通常只在档位变化，
     * 所以这里按整数比较即可。
     *
     * @return 纹理是否被换过（`true` 时调用方要重新 bindSurface）
     */
    fun setSize(
        widthM: Float,
        heightM: Float,
        textureWidthPx: Int,
        textureHeightPx: Int,
    ): Boolean {
        val metersChanged =
            kotlin.math.abs(widthM - this.widthM) > SIZE_EPSILON_M ||
                kotlin.math.abs(heightM - this.heightM) > SIZE_EPSILON_M
        val pixelsChanged =
            textureWidthPx != this.textureWidthPx || textureHeightPx != this.textureHeightPx
        this.widthM = widthM
        this.heightM = heightM
        if (textureWidthPx > 0) this.textureWidthPx = textureWidthPx
        if (textureHeightPx > 0) this.textureHeightPx = textureHeightPx
        if (!metersChanged && !pixelsChanged) return false
        if (entity == null) return false
        rebuildMeters()
        return pixelsChanged
    }

    /**
     * 建实体 / 纹理 / 材质。
     *
     * 顺序固定：先建纹理（引擎要往它里面画），再建材质并绑上去，最后加实体。
     * 反过来的话会出现"实体已经在画一块空纹理"的中间帧，观感是窗口先黑一下再出页面。
     */
    private fun build() {
        val scene = content ?: run {
            Log.i(TAG, "BROWSER[$sessionTag]: 场景句柄还没到，等 attach")
            return
        }
        val freshTexture =
            runCatching { SurfaceRenderTexture(width = textureWidthPx, height = textureHeightPx) }
                .onFailure { Log.w(TAG, "BROWSER[$sessionTag]: 建纹理失败 -> ${it.message}") }
                .getOrNull()
                ?: return
        val freshMesh =
            runCatching { MeshResource.createVideoPanel(widthM, heightM, PANEL_CORNER_RADIUS_M) }
                .onFailure { Log.w(TAG, "BROWSER[$sessionTag]: 建网格失败 -> ${it.message}") }
                .getOrNull()
        if (freshMesh == null) {
            runCatching { freshTexture.close() }
            return
        }
        val freshMaterial =
            VideoMaterial(
                // 页面是不透明矩形：用 OPAQUE，避免半透明混合把网页的白底压灰。
                BlendingMode.OPAQUE,
                com.pico.spatial.core.ecs.video.VideoDimensionMode.MONO,
                // 正面朝玩家：与 `MediaScreenRig` 的平面面板一致（窗口内容贴在背面）。
                MaterialCullingMode.BACK,
                Color4.BLACK,
            )
        freshMaterial.bindSurfaceRenderTexture(freshTexture)

        val fresh = Entity()
        fresh.setName("BrowserPage_$sessionTag")
        // z = 偏置（米，正方向朝玩家）：`depth(0.dp)+DepthBack` 已经把它钉到窗口背面，
        // 再往回让 0 就会与窗面共面，逐像素抢像素 → 紫白栅格（BUG-0298）。
        val freshTransform = TransformComponent().apply {
            position = Vector3(0f, 0f, WindowLayerDepthProbe.biasM)
        }
        fresh.components.set(freshTransform)
        val freshComponent = VideoComponent(freshMesh, freshMaterial)
        fresh.components.set(freshComponent)
        runCatching { scene.addEntity(fresh) }
            .onFailure { Log.w(TAG, "BROWSER[$sessionTag]: addEntity 失败 -> ${it.message}") }

        texture = freshTexture
        mesh = freshMesh
        material = freshMaterial
        component = freshComponent
        transform = freshTransform
        entity = fresh
        // 登记到探针：`media probe` 能读到这块面的实际物理尺寸 / 纹理尺寸 / 偏置，
        // `media probe z0` 可以把它临时拉回共面做 A/B。
        WindowLayerDepthProbe.register(
            key = "BrowserPage_$sessionTag",
            kind = KIND_WEB,
            facts = {
                WindowLayerDepthProbe.Facts(
                    name = "BrowserPage_$sessionTag",
                    kind = KIND_WEB,
                    widthM = widthM,
                    heightM = heightM,
                    textureWidthPx = textureWidthPx,
                    textureHeightPx = textureHeightPx,
                )
            },
            applyBias = { meters -> transform?.position = Vector3(0f, 0f, meters) },
        )
        Log.i(
            TAG,
            "BROWSER[$sessionTag]: 页面面已建 ${widthM}x${heightM}m 纹理=${textureWidthPx}x$textureHeightPx " +
                "偏置=${WindowLayerDepthProbe.biasM}m",
        )
    }

    /** 只换网格（尺寸变了），纹理与材质原地不动。 */
    private fun rebuildMeters() {
        val existing = component ?: return
        val freshMesh =
            runCatching { MeshResource.createVideoPanel(widthM, heightM, PANEL_CORNER_RADIUS_M) }
                .onFailure { Log.w(TAG, "BROWSER[$sessionTag]: 换网格失败 -> ${it.message}") }
                .getOrNull()
                ?: return
        existing.setMesh(freshMesh)
        mesh?.let { runCatching { it.close() } }
        mesh = freshMesh
        Log.i(TAG, "BROWSER[$sessionTag]: 页面面尺寸 -> ${widthM}x${heightM}m")
    }

    /** 窗口关闭 / 场景销毁：拆实体、关纹理与网格。 */
    fun release() {
        WindowLayerDepthProbe.unregister("BrowserPage_$sessionTag")
        transform = null
        entity?.let { runCatching { it.destroy() } }
        entity = null
        component = null
        material?.let { runCatching { it.unbindSurfaceRenderTexture() } }
        material = null
        texture?.let { runCatching { it.close() } }
        texture = null
        mesh?.let { runCatching { it.close() } }
        mesh = null
        content = null
        Log.i(TAG, "BROWSER[$sessionTag]: 页面面已释放")
    }

    private companion object {
        const val TAG = "SpaceTraveler"

        /** 探针里的类别名：用来在读数里区分"网页面"与"视频面"。 */
        const val KIND_WEB = "网页"

        /** 面板圆角（米）：与视频面板同一档，窗口里两块面看起来才是同一种材质。 */
        const val PANEL_CORNER_RADIUS_M = 0.01f

        /** 尺寸变化判据（米）：小于 1 mm 的重建只会白掉一帧。 */
        const val SIZE_EPSILON_M = 0.001f

        /**
         * 默认纹理宽度（像素）。
         *
         * 1280 与窗口默认宽一致（`MediaPanelSpec.WINDOW_WIDTH_DP`），页面按 1:1 像素映射，
         * 文字不会因为欠采样糊掉。再高收益很小：窗口默认也只有 1280 dp 宽。
         */
        const val DEFAULT_TEXTURE_WIDTH_PX = 1280

        /** 默认纹理高度（像素）：1280×800 与窗口默认高一致（720 视频区 + 80 控制条）。 */
        const val DEFAULT_TEXTURE_HEIGHT_PX = 800
    }
}
