package com.spacetraveler.content

import android.util.Log
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ModelEntity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.foundation.content.SpatialView

/** 日志标签：与项目其它模块同一串（`adb logcat -s SpaceTraveler` 一次筛出）。 */
private const val TAG_SURFACE_STAGE = "SpaceTraveler"

/**
 * 地表 Stage 的**最小验证场景**（`P4-D6d` 的 V1）。
 *
 * ## 这一版只回答一个问题
 *
 * **模拟器能不能用 `StageStyle.Full` 画出纯虚拟内容？**
 * 出舱方案（`docs/design/egress.md` §4）要求地表是 `Full`（真实房间完全不可见），
 * 而本项目此前只跑过 `Mixed`。所以这里先只放三块程序化纯色几何：
 *
 * | 实体 | 颜色 | 用途 |
 * | --- | --- | --- |
 * | 地面大板 | 暗绿 | 占满下半视野：有它才说明"虚拟内容真的合成了" |
 * | 洋红方块 | 洋红 | 上半视野里最好认的像素判据（截图中计数） |
 * | 青色方块 | 青 | 侧向参照，确认不是"只有一张贴在前面的板" |
 *
 * ## 它不是产品画面
 *
 * 地形、飞船整机、光柱都不在这里；`P4-D6d` 接线时由出舱组合根把内容换成
 * `SurfaceShipRig` + 地表世界。本文件只保证"Stage 打开 → 纯虚拟画面成立"这一条。
 */
@Composable
fun SurfaceStage() {
    val scene = remember { SurfaceProbeScene() }
    // Stage 拆掉时把自建的网格 / 材质还回平台池子（它们不在应用堆里，GC 不回收）。
    androidx.compose.runtime.DisposableEffect(scene) {
        onDispose { scene.release() }
    }
    // 两个 lambda 都调 attach：`content` 每次重组都会重跑，`initial` 只跑一次；
    // 两者先后顺序不保证，attach 必须幂等（与 `UniverseStage` 的 StageSceneHolder 同一条）。
    SpatialView(
        Modifier.fillMaxSize(),
        { content, _ -> scene.attach(content) },
        {}, // 不登记面板附件：本验证场景没有 Compose 面板
        { content, _ -> scene.attach(content) },
    )
}

/**
 * 地表验证场景的实体持有者。
 *
 * 只建一次、只挂一次：`SpatialView` 的 content lambda 会重跑，重复 `addEntity`
 * 会在同一位置叠实体（本项目已经踩过多次，见 `UniverseStage` 的探针注释）。
 */
private class SurfaceProbeScene {

    private val meshes = ArrayList<MeshResource>()
    private val materials = ArrayList<UnlitMaterial>()
    private var attachedTo: SpatialViewContent? = null

    /**
     * 把三块参考几何挂进场景（幂等）。
     *
     * 换 content 实例时重建实体：平台若给了新容器，旧实体留在旧容器里不会渲染。
     *
     * @param content 场景内容容器
     */
    fun attach(content: SpatialViewContent) {
        if (attachedTo === content) return
        attachedTo = content
        runCatching {
                addBox(
                    content = content,
                    name = "SurfaceProbeGround",
                    halfExtentsM = Vector3(30f, 0.1f, 30f),
                    centerM = Vector3(0f, -0.1f, 0f),
                    color = GROUND_COLOR,
                )
                addBox(
                    content = content,
                    name = "SurfaceProbeMagenta",
                    halfExtentsM = Vector3(1f, 1f, 1f),
                    centerM = Vector3(0f, 1f, -3f),
                    color = MAGENTA,
                )
                addBox(
                    content = content,
                    name = "SurfaceProbeCyan",
                    halfExtentsM = Vector3(1f, 1f, 1f),
                    centerM = Vector3(3f, 1f, -6f),
                    color = CYAN,
                )
                Log.i(
                    TAG_SURFACE_STAGE,
                    "SURFACE-STAGE: 最小地表场景已挂上（地面 60x60 m + 洋红 / 青 各 2 m 方块）",
                )
            }
            .onFailure { Log.w(TAG_SURFACE_STAGE, "SURFACE-STAGE: 参考几何创建失败 -> ${it.message}") }
    }

    /**
     * 建一块盒体并挂到场景里。
     *
     * 用盒体而不是平面：平面有单面剔除与绕向问题，盒体从任何角度都画得出来，
     * 这条验证不应该被"正面剔除"这种细节干扰。
     */
    private fun addBox(
        content: SpatialViewContent,
        name: String,
        halfExtentsM: Vector3,
        centerM: Vector3,
        color: Color4,
    ) {
        val mesh = MeshResource.createBox(halfExtentsM, 0f).also { meshes.add(it) }
        val material =
            UnlitMaterial.create(BlendingMode.OPAQUE).apply {
                setBaseColor(color)
                // 平台默认开色调映射会把纯色压暗（KB C56）：验证像素判据不能让它改色
                setApplyToneMapping(false)
            }.also { materials.add(it) }
        val entity = ModelEntity(mesh = mesh, material = material).apply {
            setName(name)
            components[TransformComponent::class.java]?.setPosition(centerM)
            components[ModelComponent::class.java]?.isVisible = true
        }
        content.addEntity(entity)
    }

    private companion object {
        /** 地面：暗绿，与真实房间的灰白墙面区分得开。 */
        val GROUND_COLOR: Color4 = Color4(0.10f, 0.35f, 0.12f, 1f)

        /** 洋红：截图像素计数的主力判据（房间画面里几乎不含这种纯色）。 */
        val MAGENTA: Color4 = Color4(1f, 0f, 1f, 1f)

        /** 青色：侧向参照。 */
        val CYAN: Color4 = Color4(0f, 0.9f, 1f, 1f)
    }

    /** 释放本场景自建的网格 / 材质（实体由平台随 Stage 关闭一起回收）。 */
    fun release() {
        attachedTo = null
        for (material in materials) {
            runCatching { material.close() }
                .onFailure { Log.w(TAG_SURFACE_STAGE, "SURFACE-STAGE: 材质释放失败 -> ${it.message}") }
        }
        materials.clear()
        for (mesh in meshes) {
            runCatching { mesh.close() }
                .onFailure { Log.w(TAG_SURFACE_STAGE, "SURFACE-STAGE: 网格释放失败 -> ${it.message}") }
        }
        meshes.clear()
    }
}
