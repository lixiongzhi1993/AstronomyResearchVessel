package com.spacetraveler.surface.adapter

import com.pico.spatial.core.ecs.BoundingBox
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.surface.AtmosphereSky
import kotlin.math.cos
import kotlin.math.sin

/**
 * 地面天空的**穹顶网格**（切片 H，`t3-terrain-implementation-plan.md` §6.7）。
 *
 * ## 它是什么
 *
 * 一个半径 `radiusM` 的整球，顶点色 = [AtmosphereSky.brightnessShare]（灰度份额）。
 * 配 `BlendingMode.ADD` 的 `UnlitMaterial` 之后，基色（地平线色）乘上顶点份额，
 * 加法叠到天球背景上 —— 天空就是"黑色的宇宙 + 一层大气散射光"。
 *
 * ## 为什么是整球，不是半球
 *
 * 计划 §6.7 写的是半球（仰角 ∈ `[−1.5°, 90°]`）。实现改成整球，原因是**留白比省一半顶点重要**：
 *
 * - 半球之外（地平线以下）如果没有东西，一旦地形带有洞 / 还没生成好，看到的就是
 *   "地平线以下露星空"——比"世界尽头"更坏；
 * - 整球的地平线以下一律按地平线色叠加（[AtmosphereSky.brightnessShare] 在 ≤ 0 时为 1），
 *   于是地形没画到的地方是**雾**而不是星空；
 * - 顶点数从 3.1k 涨到 6.2k，建网格一次的代价由平台主导（约 0.5 s，KB 06 §7.4），
 *   差别在噪声级。
 *
 * ## 坐标系
 *
 * 顶点生成在**当地 ENU**（`x = 东, y = 北, z = 上`），与 [com.spacetraveler.surface.SurfaceFrame]
 * 同一套。适配层把实体四元数写成 `ENU → Stage`（`groundSkyLook` 给出），
 * 不乘飞行姿态 —— 天空的地平线由当地重力方向决定，与船头朝向无关。
 *
 * ## 顶点色份额**尚未在画面上证实**（2026-11-21）
 *
 * 设计上顶点色是"亮度份额"（地平线 1.0 / 天顶 0.18），靠顶点色插值出"地平线亮带"。
 * 2026-11-21 的取证**没能证实这一层乘进了画面**：同一机位改 `sun phase`（夜面 −30° → 日面 45°）
 * 之后窗内像素逐点相同，而昼夜切换时穹顶基色会从 `(0.140,0.160,0.200)` 变到 `(0.52,0.62,0.78)`，
 * 基色变了画面却不变 ⇒ 该窗内画的**不是这层穹顶**（或穹顶被别的东西挡住），
 * 与份额本身是否生效无关。记录见
 * `docs/bugs/BUG-0164-window-sky-ignores-dome-color.md`。
 *
 * 因此：份额按设计生成（真机与修好后的取证路径上都应生效），但**不要把它当成已验证**，
 * 也不要用窗口截图里的绝对色反推份额。
 *
 * @param radiusM 球半径（米），必须大于 0
 * @return 可直接喂给 `MeshResource.createWithMeshModel` 的模型
 */
fun atmosphereDomeMeshModel(radiusM: Float): MeshModel {
    require(radiusM > 0f) { "穹顶半径必须 > 0，收到 $radiusM" }
    val parallelCount = DOME_PARALLEL_SEGMENTS
    val meridianCount = DOME_MERIDIAN_SEGMENTS
    val vertexCount = (parallelCount + 1) * (meridianCount + 1)
    val positions = ArrayList<Vector3>(vertexCount)
    val normals = ArrayList<Vector3>(vertexCount)
    val colors = ArrayList<Color4>(vertexCount)
    val indices = ArrayList<Int>(parallelCount * meridianCount * 6)

    for (meridian in 0..meridianCount) {
        // 仰角从 -90°（正下方）线性铺到 +90°（天顶）
        val elevation = -HALF_PI + PI * (meridian.toDouble() / meridianCount)
        val cosElevation = cos(elevation)
        val sinElevation = sin(elevation)
        val share = AtmosphereSky.brightnessShare(elevation)
        // 顶点色只承载"亮度份额"：基色（地平线色）在材质上，换昼夜不用重建网格
        val color = Color4(share, share, share, 1f)
        for (parallel in 0..parallelCount) {
            val azimuth = TWO_PI * (parallel.toDouble() / parallelCount)
            val east = cosElevation * sin(azimuth)
            val north = cosElevation * cos(azimuth)
            val up = sinElevation
            positions +=
                Vector3(
                    (east * radiusM).toFloat(),
                    (north * radiusM).toFloat(),
                    (up * radiusM).toFloat(),
                )
            // 法线朝外：Unlit 不用它，但 MeshModel 不该留坏数据（将来换光照材质会读）
            normals += Vector3(east.toFloat(), north.toFloat(), up.toFloat())
            colors += color
        }
    }

    val rowStride = parallelCount + 1
    for (meridian in 0 until meridianCount) {
        for (parallel in 0 until parallelCount) {
            val lowerLeft = meridian * rowStride + parallel
            val lowerRight = lowerLeft + 1
            val upperLeft = lowerLeft + rowStride
            val upperRight = upperLeft + 1
            indices += lowerLeft
            indices += lowerRight
            indices += upperRight
            indices += lowerLeft
            indices += upperRight
            indices += upperLeft
        }
    }

    return MeshModel(
        positions = positions,
        triangleIndices = indices,
        normals = normals,
        colors = colors,
        uv0 = emptyList(),
    )
}

/**
 * 穹顶网格的包围盒（覆盖整个球）。
 *
 * 必须**按半径现算**：视锥剔除用世界空间的轴对齐盒，写死一个常数迟早小于真实尺寸，
 * 症状是"建件成功、画面里什么都没有"（与 `TerrainMeshPool.boundingBoxOf` 同一坑）。
 *
 * 构造参数是「**中心 + 半尺寸**」（见 `SphereProxyAdapter.unitSphereBoundingBox`），
 * 所以中心必须是 `ZERO`：穹顶的球心就在实体原点，也就是窗内的相机。
 * 旧写法把 `(-r,-r,-r)` 当中心，盒实际落在 `(-2r..0)³`，实体一旦带旋转就被整体剔除
 * （BUG-0164，验收口径与判据见 `porthole/SkyLayers.kt` 的同名函数）。
 *
 * @param radiusM 球半径（米）
 * @return 包围盒（米）
 */
fun atmosphereDomeBoundingBox(radiusM: Float): BoundingBox =
    BoundingBox(
        Vector3.ZERO,
        Vector3(radiusM, radiusM, radiusM),
    )

/**
 * 经线（整圈）段数：64 段 ⇒ 约 `5.6°/段`。
 *
 * 顶点色在方位上是常数，段数只影响球面轮廓的圆滑度；64 段在这个半径上肉眼已看不出折线。
 */
private const val DOME_PARALLEL_SEGMENTS = 64

/**
 * 纬线（仰角）段数：48 段 ⇒ 约 `3.75°/段`。
 *
 * 地平线亮带占 `HORIZON_BAND_DEG = 12°`，即约 3.2 段；顶点色线性插值下这条带子看不出断层。
 */
private const val DOME_MERIDIAN_SEGMENTS = 48

private const val PI = Math.PI
private const val TWO_PI = Math.PI * 2.0
private const val HALF_PI = Math.PI / 2.0
