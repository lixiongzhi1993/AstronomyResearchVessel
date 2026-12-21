package com.spacetraveler.hud.adapter

import android.util.Log
import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3

/**
 * HUD 层用到的两个网格与唯一的材质配方。
 *
 * ## 为什么网格要共用
 *
 * `MeshResource.createWithMeshModel` 实测约 **0.5 s**（KB 06 §7.4），
 * 而 HUD 面板 + 每扇窗的目标箭头会同时需要网格。每处各建一份就会卡好几秒，
 * 且每份都占一次显存池（KB C30）。所以这里只建两张：一张单位四边形（面板）、
 * 一张箭头（所有窗共用，靠实体变换定位与缩放）。
 *
 * ## 材质为什么必须是加法
 *
 * 面板贴图的"背景"是纯黑，`BlendingMode.ADD` 下黑色不发光 —— 于是面板天然是
 * **无背景的发光字**（设计稿 §3）。换成 `TRANSPARENT` 会带一块半透明底，
 * 观感立刻从"头盔 HUD"变成"贴了一张灰玻璃"。
 */

/** 日志标签（与项目其它模块同一串，便于 `adb logcat -s SpaceTraveler` 一次筛出）。 */
private const val TAG_HUD_ADAPTER = "SpaceTraveler"

/** 单位四边形的包围盒半尺寸：留 5% 余量只影响视锥剔除，不影响绘制。 */
private const val QUAD_BOUNDING_HALF_EXTENT = 0.55f

/** 已建好的单位四边形网格；进程内共用一份（`createWithMeshModel` 是 0.5 s 级操作）。 */
private var cachedUnitQuadMesh: MeshResource? = null

/**
 * 单位四边形（1 × 1，局部 `+Z` 朝观察者）的网格资源。
 *
 * 顶点顺序从 `+Z` 看是逆时针；UV 的 `v = 1` 在上边缘，与位图"第 0 行是顶部"
 * 由光栅化侧一次性翻转（这里不再翻第二次，否则文字上下颠倒）。
 *
 * @return 网格资源；创建失败返回 `null`（HUD 整层不显示，不影响飞行）
 */
fun unitHudQuadMesh(): MeshResource? {
    cachedUnitQuadMesh?.takeIf { it.valid }?.let { return it }
    return runCatching {
            val half = 0.5f
            val model =
                MeshModel(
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
                            Vector2(0f, 0f),
                            Vector2(1f, 0f),
                            Vector2(1f, 1f),
                            Vector2(0f, 1f),
                        ),
                )
            MeshResource.createWithMeshModel(
                    model,
                    BoundingBox(Vector3.ZERO, Vector3(QUAD_BOUNDING_HALF_EXTENT, QUAD_BOUNDING_HALF_EXTENT, 0.01f)),
                    "HudPanelQuad",
                )
                .also { mesh ->
                    // 进程级共用 ⇒ 必须钉成全局资源：它被交给每块 HUD 面板的实体，
                    // 面板实体一销毁（HUD 重建 / 换场景），平台会连带关掉这份网格，
                    // 而缓存仍指着它 ⇒ 下一次 `ModelEntity` 抛 closed MeshResource（BUG-0115）
                    runCatching { mesh.toGlobal() }
                        .onFailure { Log.w(TAG_HUD_ADAPTER, "HUD: 四边形网格转全局资源失败 -> ${it.message}") }
                    cachedUnitQuadMesh = mesh
                }
        }
        .onFailure { Log.w(TAG_HUD_ADAPTER, "HUD: 四边形网格创建失败 -> ${it.message}") }
        .getOrNull()
}

/**
 * 已建好的梯形网格：按"下底 / 上底"比值缓存（进程内共用，同 [unitHudQuadMesh] 的理由）。
 *
 * 键用比值而不是引用：调用方换资产时比值会变，旧网格留着也没人用，
 * 但去重必须命中同一份 —— 每建一份就是 0.5 s 与一次显存池占用（KB 06 §7.4 / C30）。
 */
private val cachedTrapezoidMeshes: MutableMap<Int, MeshResource> = HashMap()

/**
 * 一块**上宽下窄**的等腰梯形网格（局部 `+Y` 一侧是宽边 / 上底）。
 *
 * 归一化口径：上底宽 1、高 1、几何中心在原点，下底宽 = [bottomToTopRatio]。
 * 调用方用实体横向缩放 = 实际**上底**宽度（米）即可，下底不用另外缩放。
 *
 * ## 为什么需要它
 *
 * 中央仪表台的显示屏不是矩形，是上宽下窄的等腰梯形（0.398 / 0.347 / 高 0.297，
 * 2026-12-04 网格实测）。挂一块矩形面板会让下缘两侧各多出约 2.5 cm 的"屏幕之外的光"，
 * 画面上读成屏幕没有贴合玻璃面 —— 只能让网格本身是梯形。
 *
 * UV 顺序与 [unitHudQuadMesh] 完全一致（左下 (0,0) → 右上 (1,1)），
 * 所以贴图上下 / 左右方向不会再翻一次。
 *
 * @param bottomToTopRatio 下底 / 上底（0 < r <= 1；1 = 矩形）
 * @param name 网格名（日志 / 资源调试用；同一比值只建一次，后到的名字被忽略）
 * @return 网格资源；创建失败返回 `null`（调用方应退回矩形，不要整块屏消失）
 */
fun trapezoidHudQuadMesh(bottomToTopRatio: Float, name: String): MeshResource? {
    val ratio = bottomToTopRatio.coerceIn(0.05f, 1f)
    val key = (ratio * 10000f).toInt()
    cachedTrapezoidMeshes[key]?.takeIf { it.valid }?.let { return it }
    return runCatching {
            val halfTop = 0.5f
            val halfBottom = 0.5f * ratio
            val halfHeight = 0.5f
            val model =
                MeshModel(
                    positions =
                        listOf(
                            Vector3(-halfBottom, -halfHeight, 0f),
                            Vector3(halfBottom, -halfHeight, 0f),
                            Vector3(halfTop, halfHeight, 0f),
                            Vector3(-halfTop, halfHeight, 0f),
                        ),
                    triangleIndices = listOf(0, 1, 2, 0, 2, 3),
                    normals = List(4) { Vector3(0f, 0f, 1f) },
                    uv0 =
                        listOf(
                            Vector2(0f, 0f),
                            Vector2(1f, 0f),
                            Vector2(1f, 1f),
                            Vector2(0f, 1f),
                        ),
                )
            MeshResource.createWithMeshModel(
                    model,
                    BoundingBox(
                        Vector3.ZERO,
                        Vector3(QUAD_BOUNDING_HALF_EXTENT, QUAD_BOUNDING_HALF_EXTENT, 0.01f),
                    ),
                    name,
                )
                .also { mesh ->
                    // 与 unitHudQuadMesh 同一条教训（BUG-0115）：进程级共用的网格必须转全局，
                    // 否则挂它的实体一销毁，平台就把它关了，下一次复用时抛 closed MeshResource。
                    runCatching { mesh.toGlobal() }
                        .onFailure { Log.w(TAG_HUD_ADAPTER, "HUD: 梯形网格转全局资源失败 -> ${it.message}") }
                    cachedTrapezoidMeshes[key] = mesh
                }
        }
        .onFailure { Log.w(TAG_HUD_ADAPTER, "HUD: 梯形网格创建失败（$name）-> ${it.message}") }
        .getOrNull()
}

/**
 * HUD 共用材质配方：无光照 + 默认加法混合 + 不写深度 + 双面 + 关色调映射。
 *
 * 每一项都有理由（缺一项就有一种具体穿帮）：
 * | 项 | 值 | 不设会怎样 |
 * | --- | --- | --- |
 * | 基色 | 白 | 贴图被乘暗，黄色字变成土黄 |
 * | 混合 | 默认 `ADD` | 发光字用黑底消隐。带衬底的手边提示用 `TRANSPARENT` |
 * | 写深度 | `false` | 会挡住同方向的星空层 / 轨道弧 |
 * | 双面 | `NONE` | 面板稍微侧一点就整块消失 |
 * | 色调映射 | `false` | 平台会把 HDR 映射压一遍，字的黄会偏色 |
 *
 * 面板与箭头共用这一份配方：箭头不绑贴图，颜色全部来自顶点色（基色白 ⇒ 加法下是纯亮度）。
 *
 * @param depthTest 是否测深度。**默认 `false`**：HUD 是叠加层，
 *   房间网格（`RoomMeshOccluder` 的只写深度体）与舱壁不该挡住它
 *   （用户 2026-12-07 需求第 2 条）。需要被真实几何遮挡的 HUD 才传 `true`。
 */
fun createHudMaterial(depthTest: Boolean = false, blending: BlendingMode = BlendingMode.ADD): UnlitMaterial =
    UnlitMaterial.create(blending).apply {
        setBaseColor(Color4.WHITE)
        setCullingMode(MaterialCullingMode.NONE)
        setDepthWrite(false)
        setDepthTest(depthTest)
        setApplyToneMapping(false)
        setOpacity(1f)
    }

