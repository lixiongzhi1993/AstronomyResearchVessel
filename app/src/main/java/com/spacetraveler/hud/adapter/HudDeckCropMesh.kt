package com.spacetraveler.hud.adapter

import android.util.Log
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.hud.HudDeckSide

/**
 * "露出窗口"网格：两张单位四边形，**只有 UV 窗口会变**（面板滑进 / 滑出竖线时用）。
 *
 * ## 为什么不能靠缩放四边形代替
 *
 * 缩放四边形 = 连贴图一起压扁：字会变窄，"面板被吞进竖线"看起来像"面板被挤扁"。
 * 真正的吞没是**裁剪**：四边形变窄、贴图窗口跟着变窄，内容是平移出画的。
 * 而一张网格的 UV 在创建时就固定了，所以窗口变化只能靠 [MeshResource.replaceWithMeshModel]
 * 原地换模型（实测比新建快两个数量级，KB 06 §7.4）。
 *
 * ## 为什么只要两张（左 / 右各一）
 *
 * 四块面板**同开同合**（自动收起是"四块全超时"才收，展开也是整组一起），
 * 所以同侧的两块共享同一段贴图窗口。左右是镜像关系，UV 窗口方向相反，必须各一张。
 * 每帧最多 2 次 `replaceWithMeshModel`（4 个顶点，几十微秒），留在稳帧期不产生任何调用。
 *
 * ## 线程
 *
 * `create` / `applyWindow` 都只在渲染线程（帧循环 / 场景初始化）调用。
 */
class HudDeckCropMesh private constructor(
    private val leftMesh: MeshResource,
    private val rightMesh: MeshResource,
) {

    /** 左槽位上次写入的窗口左边界；`null` = 还没写过。 */
    private var leftU0: Float? = null

    /** 左槽位上次写入的窗口右边界。 */
    private var leftU1: Float? = null

    /** 右槽位上次写入的窗口左边界。 */
    private var rightU0: Float? = null

    /** 右槽位上次写入的窗口右边界。 */
    private var rightU1: Float? = null

    /**
     * 取某一侧的网格（面板实体要用它建 `ModelEntity`）。
     *
     * @param side 槽位在左还是右
     */
    fun meshOf(side: HudDeckSide): MeshResource = if (side == HudDeckSide.LEFT) leftMesh else rightMesh

    /**
     * 写一次贴图窗口（同值不重建）。
     *
     * @param side 槽位在左还是右
     * @param u0 窗口左边界（0..1）
     * @param u1 窗口右边界（0..1）；`u1 <= u0` 视为"完全不可见"，直接跳过（实体本身也会被隐藏）
     * @return 本次是否真的重建了网格（日志 / 预算判读用）
     */
    fun applyWindow(side: HudDeckSide, u0: Float, u1: Float): Boolean {
        val startU = u0.coerceIn(0f, 1f)
        val endU = u1.coerceIn(0f, 1f)
        if (endU - startU < MIN_WINDOW_WIDTH) return false
        val unchanged =
            if (side == HudDeckSide.LEFT) {
                leftU0 == startU && leftU1 == endU
            } else {
                rightU0 == startU && rightU1 == endU
            }
        if (unchanged) return false
        val mesh = meshOf(side)
        val replaced =
            runCatching { mesh.replaceWithMeshModel(quadModel(startU, endU), QUAD_BOUNDING_BOX) }
                .onFailure { Log.w(TAG_HUD_CROP, "HUD: 露出窗口重建失败 -> ${it.message}") }
                .getOrDefault(false)
        if (!replaced) return false
        if (side == HudDeckSide.LEFT) {
            leftU0 = startU
            leftU1 = endU
        } else {
            rightU0 = startU
            rightU1 = endU
        }
        return true
    }

    /** 释放两张网格（舞台拆掉时调用；**幂等**）。 */
    fun close() {
        runCatching { leftMesh.close() }
        runCatching { rightMesh.close() }
    }

    companion object {

        /**
         * 建两张网格（左 / 右）。两张同时建的意义：面板实体一落地就用得上，
         * 拖到第一次开合才建会让"第一次收起"卡半秒（`createWithMeshModel` 实测 0.5 s 级，KB 06 §7.4）。
         *
         * @return 句柄；任一张建不出来就整组返回 `null`（此时面板退回共享单位四边形、不做开合动画）
         */
        fun create(): HudDeckCropMesh? {
            val startedNanos = System.nanoTime()
            val left = createMesh("HudDeckCropLeft")
            val right = createMesh("HudDeckCropRight")
            if (left == null || right == null) {
                left?.let { runCatching { it.close() } }
                right?.let { runCatching { it.close() } }
                return null
            }
            val elapsedMs = (System.nanoTime() - startedNanos) / 1_000_000
            Log.i(TAG_HUD_CROP, "HUD: 露出窗口网格已建好（左/右各一张，用时 ${elapsedMs}ms）")
            return HudDeckCropMesh(left, right)
        }

        /**
         * 建一张单位四边形网格（**只有 UV 会变**）。
         *
         * 初始窗口取完整贴图 `[0, 1]`：第一帧还没写窗口时，面板必须是"完整可见"的。
         *
         * @param name 资源名（日志用）
         */
        private fun createMesh(name: String): MeshResource? =
            runCatching {
                    MeshResource.createWithMeshModel(quadModel(u0 = 0f, u1 = 1f), QUAD_BOUNDING_BOX, name)
                }
                .onFailure { Log.w(TAG_HUD_CROP, "HUD: 露出窗口网格创建失败（$name）-> ${it.message}") }
                .getOrNull()

        /**
         * 单位四边形（顶点在 ±0.5，正面朝局部 `+Z`），UV 只取 `[u0, u1]` 这一段。
         *
         * 顶点顺序与 `unitHudQuadMesh` 完全一致（`v = 0` 在下边缘），
         * 只有 `u` 被窗口替换 —— 两边共用一个约定，面板贴图才不会上下颠倒。
         *
         * @param u0 窗口左边界
         * @param u1 窗口右边界
         */
        private fun quadModel(u0: Float, u1: Float): MeshModel {
            val half = 0.5f
            return MeshModel(
                positions =
                    listOf(
                        Vector3(-half, -half, 0f),
                        Vector3(half, -half, 0f),
                        Vector3(half, half, 0f),
                        Vector3(-half, half, 0f),
                    ),
                triangleIndices = listOf(0, 1, 2, 0, 2, 3),
                normals = List(4) { Vector3(0f, 0f, 1f) },
                uv0 =
                    listOf(
                        Vector2(u0, 0f),
                        Vector2(u1, 0f),
                        Vector2(u1, 1f),
                        Vector2(u0, 1f),
                    ),
            )
        }
    }
}

/** 日志标签：与项目其它模块同一串。 */
private const val TAG_HUD_CROP = "SpaceTraveler"

/** UV 窗口窄于它就当"没有可见内容"：再窄的四边形在屏幕上不足一个像素，只会闪。 */
private const val MIN_WINDOW_WIDTH = 1e-4f

/** 单位四边形的包围盒（与 `unitHudQuadMesh` 同一约定：留余量只影响视锥剔除）。 */
private val QUAD_BOUNDING_BOX = BoundingBox(Vector3.ZERO, Vector3(0.55f, 0.55f, 0.01f))
