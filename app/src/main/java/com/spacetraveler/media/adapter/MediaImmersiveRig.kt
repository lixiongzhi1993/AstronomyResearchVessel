package com.spacetraveler.media.adapter

import android.util.Log
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.VideoComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.VideoMaterial
import com.pico.spatial.core.ecs.video.DisplayMode
import com.pico.spatial.core.ecs.video.VideoDimensionMode
import com.spacetraveler.debug.perf.ProbeMeter
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.media.MediaPanelSpec
import com.spacetraveler.media.MediaProjection
import com.spacetraveler.media.MediaSessionState
import com.spacetraveler.media.MediaStereoPacking
import com.spacetraveler.media.PanoMeshData
import com.spacetraveler.media.buildPanoMesh
import com.spacetraveler.media.stereoPacking

/**
 * 沉浸 Stage 里的**全景球 / 半球**：180° 用半个球，360° 用整球。
 *
 * ## 为什么自己生成网格
 *
 * 平台的 `MeshResource.createSphere` 只有整球：180° 片源铺上去会被当成整 360° 铺满，
 * 横向被压扁一半。这里用 [buildPanoMesh]（纯函数、JVM 可测）生成"只覆盖经度
 * [-90°, +90°]"的半球网格，UV 严格按等距柱状映射。
 *
 * ## 朝向约定（与 `sample_360.mp4` 的判读标签一致）
 *
 * 球心在 `(0, 1.6 m, 0)`（Stage 坐标，眼高）。`u = 0.5` 的像素正对玩家前方（−Z）；
 * 抬头看天顶是 `v = 0`；脚下是 `v = 1`。接缝在正后方（−Z 的背面）。
 *
 * ## 剔除与立体
 *
 * - 网格按"正面朝外"生成 + `MaterialCullingMode.FRONT` 剔掉正面 ⇒ 从球**内侧**看见画面。
 * - 180° 左右片用 `SIDE_BY_SIDE` 打包 + `DisplayMode.STEREO`，每只眼各取一半。
 *
 * ## 线程
 *
 * 只在主线程调用（`SpatialView` 的组合回调、播放器回调都在主线程）。
 */
class MediaImmersiveRig(private val session: MediaSessionState) : MediaPlayerSink {

    /** 球面实体（整个会话只建一次，换投影原地换网格）。 */
    private var entity: Entity? = null

    /** 球面上的视频组件。 */
    private var component: VideoComponent? = null
    private var boundMaterial: VideoMaterial? = null

    /** 当前网格（换投影时替换并关掉旧的）。 */
    private var mesh: MeshResource? = null

    /** 当前投影（决定半球 / 整球与打包方式）。 */
    private var projection: MediaProjection = MediaProjection.PANORAMA_360

    /** 场景句柄：`SpatialView.initial` 给的。 */
    private var content: SpatialViewContent? = null

    /** 视频材质正在采样的输出。 */
    private var boundOutput: MediaVideoOutput? = null

    /**
     * 挂到场景（幂等）。
     *
     * @param content 平台场景句柄
     * @param output 与窗口共享的视频输出
     * @param project 当前投影（必须是全景投影；调用方已从状态里取）
     */
    fun attach(content: SpatialViewContent, output: MediaVideoOutput, project: MediaProjection) {
        this.content = content
        // 投影变了也要重建：`attach` 的 `content` lambda 每次重组都会重跑，
        // 只有投影或片源输出发生变化时才重建。
        if (!project.isPanoramic) {
            // 退出沉浸的那一帧，状态里的投影已经先变成平面，而本页还在组合树里。
            // 此时**什么都不做**：按平面投影建出来的网格半经度是 0（空网格），
            // 早先直接重建会把会话写成 `phase=ERROR 全景网格为空（平面）`，
            // 退出沉浸后播放器就再也起不来了（2026-12-06 实测）。
            Log.i(TAG, "MEDIA-IMMERSIVE: 收到非全景投影 ${project.logName}，本页即将关闭，保持现状")
            return
        }
        if (entity != null && boundOutput === output && projection == project) return
        if (entity != null) destroyEntity()
        projection = project
        ProbeMeter.measure("video.rebuild") { rebuild(output) }
    }

    /** 换源前解绑（`MediaPlayerSink.onPlayerDetached`）。 */
    override fun onPlayerDetached() {
        destroyEntity()
    }

    /** 换源后用新实例重建（`MediaPlayerSink.onPlayerAttached`）。 */
    override fun onPlayerAttached(output: MediaVideoOutput) {
        if (content == null) return
        ProbeMeter.measure("video.rebuild") { rebuild(output) }
    }

    /**
     * 切换投影：只换网格与材质（播放器、实体都不动）。
     *
     * @return 真的换了时 true
     */
    fun setProjection(next: MediaProjection, output: MediaVideoOutput): Boolean {
        if (!next.isPanoramic) {
            // 调用方应先退出沉浸 Stage；这里只记日志，不强行把球换成平面。
            Log.w(TAG, "MEDIA-IMMERSIVE: 收到非全景投影 ${next.logName}，保持当前球面")
            return false
        }
        if (next == projection && entity != null) return false
        projection = next
        ProbeMeter.measure("video.rebuild") { rebuild(output) }
        return true
    }

    /** 释放实体与网格（Stage 关闭时调用；播放器归窗口所有，这里不碰）。 */
    fun release() {
        destroyEntity()
        content = null
    }

    private fun rebuild(output: MediaVideoOutput) {
        val scene = content
        if (scene == null) {
            Log.i(TAG, "MEDIA-IMMERSIVE: 场景句柄还没到，等 attach 再建")
            return
        }
        if (!projection.isPanoramic) {
            // 兜底：非全景投影没有球面网格（半经度 0 ⇒ 空网格）。绝不能把它当失败写进会话，
            // 否则 ERROR 会盖住播放状态，退出沉浸后画面再也回不来（2026-12-06 实测）。
            Log.i(TAG, "MEDIA-IMMERSIVE: 投影 ${projection.logName} 不是全景，跳过建网格")
            return
        }
        val geometry = buildPanoMesh(projection.halfLongitudeDegrees, MediaPanelSpec.SPHERE_RADIUS_M)
        if (geometry.vertexCount == 0) {
            session.onError("全景网格为空（${projection.logName}）")
            return
        }
        val freshMesh =
            runCatching { createMeshResource(geometry, projection) }
                .onFailure { Log.w(TAG, "MEDIA-IMMERSIVE: 建网格失败 -> ${it.message}") }
                .getOrNull()
        if (freshMesh == null) {
            session.onError("全景网格创建失败（${projection.logName}）")
            return
        }
        val material =
            VideoMaterial(
                BlendingMode.OPAQUE,
                dimensionModeOf(projection),
                // 剔正面：网格法线朝外，玩家站在球心，看见的是内侧（back face）。
                MaterialCullingMode.FRONT,
                Color4.BLACK,
            )
        runCatching { output.bind(material) }.onFailure {
            runCatching { freshMesh.close() }
            Log.w(TAG, "MEDIA-IMMERSIVE: 无法绑定视频纹理", it)
            session.onError("无法绑定视频纹理")
            return
        }
        val existing = component
        if (existing != null) {
            existing.setMesh(freshMesh)
            existing.setMaterial(material)
            runCatching { boundMaterial?.unbindSurfaceRenderTexture() }
            boundMaterial = material
            existing.setDisplayMode(displayModeOf(projection))
            mesh?.let { runCatching { it.close() } }
            mesh = freshMesh
            boundOutput = output
            Log.i(TAG, "MEDIA-IMMERSIVE: 已换球面 ${describe(geometry)} 投影=${projection.logName}")
            return
        }
        val fresh = Entity()
        fresh.setName("MediaImmersiveSphere_${projection.name}")
        fresh.components.set(
            TransformComponent().apply {
                position = Vector3(0f, MediaPanelSpec.SPHERE_CENTER_HEIGHT_M, 0f)
            },
        )
        val created = VideoComponent(freshMesh, material)
        created.setDisplayMode(displayModeOf(projection))
        fresh.components.set(created)
        runCatching { scene.addEntity(fresh) }
            .onFailure { Log.w(TAG, "MEDIA-IMMERSIVE: addEntity 失败 -> ${it.message}") }
        entity = fresh
        component = created
        boundMaterial = material
        mesh = freshMesh
        boundOutput = output
        Log.i(TAG, "MEDIA-IMMERSIVE: 已建球面 ${describe(geometry)} 投影=${projection.logName}")
    }

    /** 纯几何 → 平台网格。单独一层是为了让 `buildPanoMesh` 保持 JVM 可测。 */
    private fun createMeshResource(geometry: PanoMeshData, project: MediaProjection): MeshResource {
        val positions = ArrayList<Vector3>(geometry.vertexCount)
        val normals = ArrayList<Vector3>(geometry.vertexCount)
        val uv0 = ArrayList<Vector2>(geometry.vertexCount)
        for (index in 0 until geometry.vertexCount) {
            positions.add(
                Vector3(
                    geometry.positionsXyz[index * 3],
                    geometry.positionsXyz[index * 3 + 1],
                    geometry.positionsXyz[index * 3 + 2],
                ),
            )
            normals.add(
                Vector3(
                    geometry.normalsXyz[index * 3],
                    geometry.normalsXyz[index * 3 + 1],
                    geometry.normalsXyz[index * 3 + 2],
                ),
            )
            uv0.add(Vector2(geometry.uv[index * 2], geometry.uv[index * 2 + 1]))
        }
        val model =
            MeshModel(
                positions = positions,
                triangleIndices = geometry.indices.toList(),
                normals = normals,
                tangents = null,
                uv0 = uv0,
                uv1 = null,
                colors = null,
            )
        return MeshResource.createWithMeshModel(model, name = "MediaPano_${project.name}")
    }

    private fun destroyEntity() {
        entity?.let { runCatching { it.destroy() } }
        entity = null
        component = null
        runCatching { boundMaterial?.unbindSurfaceRenderTexture() }
        boundMaterial = null
        boundOutput = null
        mesh?.let { runCatching { it.close() } }
        mesh = null
    }

    private fun describe(geometry: PanoMeshData): String =
        "顶点=${geometry.vertexCount} 三角形=${geometry.triangleCount} " +
            "半径=${MediaPanelSpec.SPHERE_RADIUS_M}m 半经度=${projection.halfLongitudeDegrees}°"

    private companion object {

        const val TAG = "SpaceTraveler"

        /** 领域打包方式 → 平台枚举。 */
        fun dimensionModeOf(projection: MediaProjection): VideoDimensionMode =
            when (projection.stereoPacking()) {
                MediaStereoPacking.MONO -> VideoDimensionMode.MONO
                MediaStereoPacking.SIDE_BY_SIDE -> VideoDimensionMode.SIDE_BY_SIDE
                MediaStereoPacking.TOP_AND_DOWN -> VideoDimensionMode.TOP_AND_DOWN
            }

        /** 立体全景按眼别取半幅；单眼全景整幅画。 */
        fun displayModeOf(projection: MediaProjection): DisplayMode =
            if (projection.isStereoscopicPacked) DisplayMode.STEREO else DisplayMode.MONO
    }
}
