package com.spacetraveler.surface.adapter

import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.surface.CloudDomeShading
import com.spacetraveler.surface.CloudField
import com.spacetraveler.surface.CloudLayer
import com.spacetraveler.surface.SurfaceFrame
import kotlin.math.cos
import kotlin.math.sin

/**
 * 地面天空的**云穹顶网格**（阶段 1.3，模拟器版）。
 *
 * ## 它是什么
 *
 * 与 [atmosphereDomeMeshModel] 同构的一个整球，顶点色承载**两个量**
 * （见 [CloudDomeShading]）：
 *
 * | 通道 | 量 | 含义 |
 * | --- | --- | --- |
 * | alpha | 不透明度（0–1） | 这条视线被云挡住的比例 |
 * | RGB | 相对亮度（[CloudDomeShading.SHADED_BRIGHTNESS_SHARE]–1） | 云顶亮、云底暗的自阴影 |
 *
 * 配 `BlendingMode.TRANSPARENT` 的 `UnlitMaterial` 之后，屏幕结果 =
 * `天空·(1−α) + 云白·昼夜因子·亮度·α`。云于是能**比天空暗**（云底），
 * 这是上一版加法混合（`BlendingMode.ADD`，只加光不遮光）做不到的事 —— BUG-0167 的主体。
 *
 * ## 为什么是**第二个**球，而不是把云烘进天空穹顶
 *
 * 天空穹顶的顶点色只承载"仰角亮度份额"（灰度），基色是**地平线蓝**；云要的是**白**。
 * 两者基色不同，塞进同一个球就必须把完整 RGB 烘进顶点色 —— 那会丢掉天空穹顶
 * "每帧只改基色就换昼夜"的能力（云和太阳盘一样随昼夜变化）。
 * 分开成两个球：天空穹顶每帧改蓝、云穹顶每帧改白，两个网格都只在首次落地时建一次。
 *
 * ## 为什么密度与明暗要在建网格时算（一次）
 *
 * 云是**固定在天体上的程序化纹理**（种子 = 云场的 `seed`），
 * 不随太阳移动，与地形同性质。建网格时逐顶点算一次（约 12k 顶点，每个顶点走
 * [CloudDomeShading.MARCH_STEPS] 段体积步进），之后每帧只改基色（昼夜）——
 * 与"太阳方向变化后不重建网格"的既有约定一致（BUG-0169）。
 *
 * @param radiusM 球半径（米），必须大于 0
 * @param seed 天体种子（`BodyScale.seed`）：同一颗天体跨会话给同一套云
 * @param coverage 云量（`PlanetAppearance.cloudCoverage`）：与 T2 着色器同一个值，
 *   否则贴地前后云多寡会跳
 * @param enu 落点的当地 ENU 基（天体坐标系）：把穹顶的 ENU 顶点方向换到云场的天体坐标系，
 *   天上那片云才与着陆前窗外看到的一致
 * @param alphaShare 不透明度的总缩放（1.0 = 只画这一层）。叠上云团粒子层时传 0.18–0.25：
 *   底图退成"大面积阴天的底盘"，云的结构与软边交给粒子 —— 底图的边是顶点色线性插值的直边，
 *   压得越重越像"方块云"（见 `SurfaceBandAssembly.CLOUD_DOME_BASE_ALPHA_SHARE`）
 * @return 可直接喂给 `MeshResource.createWithMeshModel` 的模型
 */
fun cloudDomeMeshModel(
    radiusM: Float,
    seed: Long,
    coverage: Double = CloudLayer.DEFAULT_COVERAGE,
    enu: SurfaceFrame? = null,
    alphaShare: Double = 1.0,
): MeshModel {
    require(radiusM > 0f) { "云穹顶半径必须 > 0，收到 $radiusM" }
    val parallelCount = CLOUD_DOME_PARALLEL_SEGMENTS
    val meridianCount = CLOUD_DOME_MERIDIAN_SEGMENTS
    val vertexCount = (parallelCount + 1) * (meridianCount + 1)
    val positions = ArrayList<Vector3>(vertexCount)
    val normals = ArrayList<Vector3>(vertexCount)
    val colors = ArrayList<Color4>(vertexCount)
    val indices = ArrayList<Int>(parallelCount * meridianCount * 6)
    // 采样器与中间容器一次建好、逐顶点复用（每顶点新建会多十几万个噪声 / 数组对象）
    val cloudSampler = CloudField.Sampler(seed)
    val shadingScratch = CloudDomeShading.Scratch()
    // 单测会传 null（省一个夹具）：那时把穹顶的 ENU 当体坐标 —— 与 CloudLayer.coverage2D 同约定
    val frame = enu ?: fallbackFrame()

    for (meridian in 0..meridianCount) {
        // 仰角从 -90°（正下方）线性铺到 +90°（天顶）
        val elevation = -HALF_PI + PI * (meridian.toDouble() / meridianCount)
        val cosElevation = cos(elevation)
        val sinElevation = sin(elevation)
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
            normals += Vector3(east.toFloat(), north.toFloat(), up.toFloat())
            // RGB = 相对亮度（云顶 1、云底 SHADED_BRIGHTNESS_SHARE），A = 不透明度。
            // 晴空写 (1,1,1,0)：alpha 0 不混合，但 RGB 留 1 而不是 0 —— 三角形顶点之间
            // 只在"有云的一侧"插值，云边缘那圈不会因为邻居写着 (0,0,0) 被拖暗。
            val hasCloud =
                CloudDomeShading.sample(
                    sampler = cloudSampler,
                    frame = frame,
                    elevationRad = elevation,
                    azimuthRad = azimuth,
                    coverage = coverage,
                    scratch = shadingScratch,
                )
            if (hasCloud) {
                val brightness = shadingScratch.brightness.toFloat()
                val opacity = (shadingScratch.opacity * alphaShare).toFloat()
                colors += Color4(brightness, brightness, brightness, opacity)
            } else {
                colors += Color4(1f, 1f, 1f, 0f)
            }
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
 * 没有传落点 ENU 时用的替代系：`up = +Z`、`east = +X`、`north = +Y`，半径取地球量级。
 *
 * 只有单测与"还没有地形锚点"的降级路径会走到这里；生产路径一定传真实 `SurfaceFrame`
 * （否则云会按天体坐标系里另一片天空来铺，见 [cloudDomeMeshModel] 的 `enu` 说明）。
 */
private fun fallbackFrame(): SurfaceFrame =
    SurfaceFrame(
        anchorDirection = com.spacetraveler.math.DoubleVec3(0.0, 0.0, 1.0),
        bodyRadiusM = 6_371_000.0,
    )

/**
 * 经线（整圈）段数：128 段 ⇒ 约 `2.8°/段`。
 *
 * 云密度在方位上有结构（fBm 斑块），段数太粗会看出折线；128 段在这个半径上云斑已圆滑。
 */
private const val CLOUD_DOME_PARALLEL_SEGMENTS = 128

/**
 * 纬线（仰角）段数：96 段 ⇒ 约 `1.9°/段`。
 *
 * 云带从 8° 到 22° 只占约 14°，即约 7 段；顶点色线性插值下云斑边缘还够软。
 */
private const val CLOUD_DOME_MERIDIAN_SEGMENTS = 96

private const val PI = Math.PI
private const val TWO_PI = Math.PI * 2.0
private const val HALF_PI = Math.PI / 2.0
