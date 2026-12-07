package com.spacetraveler.surface.adapter

import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.surface.CloudDeck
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
 * @param alphaShare 中高天（≥12°）的不透明度份额（1.0 = 只画这一层）。叠上云团粒子层时传 0.18–0.25：
 *   底图退成"大面积阴天的底盘"，云的结构与软边交给粒子 —— 底图的边是顶点色线性插值的直边，
 *   压得越重越像"方块云"（见 `SurfaceBandAssembly.CLOUD_DOME_BASE_ALPHA_SHARE`）。
 *   **远云带（≤6°）不受这个份额压**：那一带没有粒子，底图要按 1.0 画
 *   （[CloudDomeShading.domeAlphaShare]，6°–12° 渐变）。
 * @return 可直接喂给 `MeshResource.createWithMeshModel` 的模型
 */
fun cloudDomeMeshModel(
    radiusM: Float,
    seed: Long,
    coverage: Double = CloudLayer.DEFAULT_COVERAGE,
    enu: SurfaceFrame? = null,
    alphaShare: Double = 1.0,
    deck: CloudDeck = CloudDeck.EARTH,
): MeshModel {
    require(radiusM > 0f) { "云穹顶半径必须 > 0，收到 $radiusM" }
    // 采样器与中间容器一次建好、逐顶点复用（每顶点新建会多十几万个噪声 / 数组对象）
    val cloudSampler = CloudField.Sampler(seed, deck)
    val shadingScratch = CloudDomeShading.Scratch()
    // 单测会传 null（省一个夹具）：那时把穹顶的 ENU 当体坐标 —— 与 CloudLayer.coverage2D 同约定
    val frame = enu ?: fallbackFrame()
    return buildCloudDomeGeometry(radiusM) { meridian, parallel, elevation, elevationStep, azimuth ->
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
                // 底图承担「远云带」：地平线附近就开门、并按仰角封顶
                band = CloudDomeShading.ElevationBand.FAR_BAND,
                elevationStepRad = elevationStep,
            )
        if (!hasCloud) {
            Color4(1f, 1f, 1f, 0f)
        } else {
            val brightness = shadingScratch.brightness.toFloat()
            // 份额随仰角变：远云带 1.0（这一带没有粒子，全靠底图），
            // 6°–12° 渐变到中高天的 `alphaShare`（那里由粒子承担结构与软边）
            val share = CloudDomeShading.domeAlphaShare(elevation, alphaShare)
            val opacity = (shadingScratch.opacity * share).toFloat()
            Color4(brightness, brightness, brightness, opacity)
        }
    }
}

/**
 * 地面天空**贴图云穹顶**的网格：几何与 [cloudDomeMeshModel] 完全相同，
 * 但顶点色恒白、`uv0` 铺满，逐像素的云由 `CloudDomeTexture` 烘出的贴图给出。
 *
 * ## 顶点色为什么必须写白
 *
 * 云的亮度与不透明度都搬进了贴图（A = 不透明度、RGB = 亮度）。若顶点色还留着
 * 顶点色版烘出来的灰度 / alpha，两者会在光栅里**相乘**——云会变成"顶点色 × 贴图"，
 * 边缘一圈被压暗、透明度被平方。所以这里写 `(1,1,1,1)`：
 * 屏幕结果只由"材质基色（云白 × 昼夜）× 贴图"决定。
 *
 * ## 与顶点色版的唯一区别
 *
 * | | 顶点色版 | 贴图版 |
 * | --- | --- | --- |
 * | 细节来源 | 12k 顶点插值（2.8°/顶点） | 768 × 193 位图（0.47°/像素） |
 * | 顶点色 | alpha=不透明度、RGB=亮度 | 恒白（只提供几何） |
 * | `uv0` | 同铺（平台要求与顶点数一致） | **被采样**，必须与烘焙行号对齐 |
 *
 * @param radiusM 球半径（米），必须 > 0
 * @return 可直接喂给 `MeshResource.createWithMeshModel` 的模型
 */
fun cloudTextureDomeMeshModel(radiusM: Float): MeshModel {
    require(radiusM > 0f) { "云穹顶半径必须 > 0，收到 $radiusM" }
    return buildCloudDomeGeometry(radiusM) { _, _, _, _, _ -> Color4(1f, 1f, 1f, 1f) }
}

/**
 * 云穹顶的**唯一**几何来源：整球、仰角非均匀（地平线加密）、`uv0` 铺满、三角形朝内。
 *
 * 两条云穹顶（顶点色版与贴图版）只在"顶点色怎么算"上不同，几何必须逐位一致 ——
 * 否则同一颗天体切一下实现，云的角位置就会跳。
 *
 * @param radiusM 球半径（米）
 * @param colorOf 逐顶点取色：`(纬线序号, 经度序号, 仰角/弧度, 行距/弧度, 方位角/弧度)`
 * @return 网格模型（`uv0` 与顶点一一对应）
 */
private inline fun buildCloudDomeGeometry(
    radiusM: Float,
    colorOf: (meridian: Int, parallel: Int, elevationRad: Double, elevationStepRad: Double, azimuthRad: Double) -> Color4,
): MeshModel {
    val parallelCount = CLOUD_DOME_PARALLEL_SEGMENTS
    val meridianCount = CLOUD_DOME_MERIDIAN_SEGMENTS
    val vertexCount = (parallelCount + 1) * (meridianCount + 1)
    val positions = ArrayList<Vector3>(vertexCount)
    val normals = ArrayList<Vector3>(vertexCount)
    val colors = ArrayList<Color4>(vertexCount)
    val uvs = ArrayList<Vector2>(vertexCount)
    val indices = ArrayList<Int>(parallelCount * meridianCount * 6)
    // 每一行的仰角只算一次（覆盖度面积平均还要读相邻行的间距）
    val rowElevations = DoubleArray(meridianCount + 1) { domeVertexElevationRad(it, meridianCount) }

    for (meridian in 0..meridianCount) {
        // 仰角按「地平线偏置」的非线性铺开（P2，2026-11-28）：
        // 均匀铺 180° 会让 0–8° 只有 4 行顶点，而远云带（1.2°–3°）正好全在这一段里 ——
        // 顶点色线性插值下云斑会糊成几条横带。现在 0–8° 有 17 行（4.25 倍），
        // 同顶点数、零额外成本。映射本身就是 [domeVertexElevationRad]。
        val elevation = rowElevations[meridian]
        // 这一行的行距（弧度）：远云带的覆盖度面积平均要按**真实行距**取子样本
        // （地平线 0.45°、天顶 3.6°），否则软边的宽度会随仰角忽宽忽窄
        val elevationStep =
            if (meridian < meridianCount) {
                rowElevations[meridian + 1] - elevation
            } else {
                elevation - rowElevations[meridian - 1]
            }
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
            // uv0 必须与顶点一一对应（平台要求；贴图版还要靠它采样）。
            // u = 方位角一整圈（0 = 北、0.25 = 东……），v = 纬线序号 / 段数：
            // 0 行 = 天底、最后一行 = 天顶。CloudDomeTexture 的行仰角用同一套映射。
            uvs += Vector2(parallel.toFloat() / parallelCount, meridian.toFloat() / meridianCount)
            colors += colorOf(meridian, parallel, elevation, elevationStep, azimuth)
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
        uv0 = uvs,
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
 * 纬线（仰角）段数：96 段。
 *
 * **2026-11-28 起仰角不是均匀铺的**（见 [domeVertexElevationRad]）：地平线附近加密、
 * 天顶变粗。均匀铺时是 `1.9°/段`，现在近地平线 `0.45°/段`、天顶 `3.6°/段`。
 * 云带从 22° 往上已是满密度，穹顶在天顶只是一片平滑的底盘（结构与软边由粒子层承担），
 * 所以把顶点从"天顶用不完的地方"挪到"远云带缺分辨率的地方"是净收益。
 */
internal const val CLOUD_DOME_MERIDIAN_SEGMENTS = 96

/**
 * 仰角映射的节点：半条经线里前 [HORIZON_NODE_SHARE] 的顶点铺到 [HORIZON_NODE_RAD]。
 *
 * 0.55 / 12° 的来历：96 段 ⇒ 半条经线 48 行。按 0.55 分配，
 * 0–12° 得到 26.4 行 ⇒ `0.45°/行`；剩下的 21.6 行铺 12°–90° ⇒ `3.6°/行`。
 * 于是 0–8° 带内有 17 行（原来是 4 行，4.25 倍），而地平线/天顶的间距比 = 1/8
 * （判据要求 ≤ 1/4）。12° 这个节点不随意：远云带的上沿（P1 的离带）与
 * `NEAR_SKY_FADE_HIGH_RAD` 都在这里，加密区正好盖住"云斑最需要可辨"的那一段。
 */
private const val HORIZON_NODE_SHARE = 0.55

/** 加密区的上沿仰角（弧度）= 12°，与 [HORIZON_NODE_SHARE] 配对使用。 */
private val HORIZON_NODE_RAD: Double = Math.toRadians(12.0)

/**
 * 第 `meridian` 条纬线的仰角（弧度）：**地平线偏置**的非线性映射（P2，2026-11-28）。
 *
 * 映射（`u = 2·i/N − 1`，`t = |u|`）：
 *
 * ```
 * t ≤ 0.55            →  ε = 12° · t / 0.55        （0–12°：0.45°/行）
 * t > 0.55            →  ε = 12° + 78° · (t−0.55)/0.45   （12–90°：3.6°/行）
 * ```
 *
 * 三条不变式（`CloudDomeMeshTest` 锁）：
 * 1. **单调**：`i` 增大 ⇒ 仰角严格增大（否则三角形会自己翻面）；
 * 2. **端点**：`i = 0` → −90°、`i = N` → +90°（整球闭合，不能留缺口）；
 * 3. **加密**：水平线处的间距 ≤ 天顶处的 1/4。
 *
 * 为什么不做更漂亮的连续曲线（例如 `ε ∝ t^2.4`）：幂律在 `t = 0` 处导数为 0，
 * 会把一整行顶点放在离地平线 0.01° 的地方（白扔一行），而且 0–8° 的行数对指数极敏感。
 * 两段直线是**可以直接算出行数**的映射，代价只是 12° 处一阶导跳变 ——
 * 那只改变顶点间距、不改变顶点位置，云色在两侧连续，屏上看不出。
 *
 * @param meridian 纬线序号（0..[meridianCount]）
 * @param meridianCount 纬线段数（生产值 [CLOUD_DOME_MERIDIAN_SEGMENTS]）
 * @return 仰角（弧度，地平线以上为正）
 */
internal fun domeVertexElevationRad(meridian: Int, meridianCount: Int): Double {
    require(meridianCount > 0) { "纬线段数必须 > 0，收到 $meridianCount" }
    val u = -1.0 + 2.0 * meridian / meridianCount
    val sign = if (u < 0.0) -1.0 else 1.0
    val t = if (u < 0.0) -u else u
    val elevation =
        if (t <= HORIZON_NODE_SHARE) {
            HORIZON_NODE_RAD * (t / HORIZON_NODE_SHARE)
        } else {
            HORIZON_NODE_RAD +
                (HALF_PI - HORIZON_NODE_RAD) *
                ((t - HORIZON_NODE_SHARE) / (1.0 - HORIZON_NODE_SHARE))
        }
    return sign * elevation
}

private const val PI = Math.PI
private const val TWO_PI = Math.PI * 2.0
private const val HALF_PI = Math.PI / 2.0
