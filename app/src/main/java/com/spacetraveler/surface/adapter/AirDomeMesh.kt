package com.spacetraveler.surface.adapter

import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.spacetraveler.math.LinearRgb
import com.spacetraveler.planet.AtmosphereProfile
import com.spacetraveler.surface.AerialPerspective
import com.spacetraveler.surface.AtmosphereSky
import com.spacetraveler.celestial.appearance.CloudDeck
import kotlin.math.cos
import kotlin.math.sin

/**
 * 地面天空的**空气透视层**网格：一层"云前面的空气"。
 *
 * ## 它是什么
 *
 * 一个半径 `radiusM` 的整球，顶点色 = `(份额 RGB, 不透明度 α)`：
 *
 * | 通道 | 含义 | 出处 |
 * | --- | --- | --- |
 * | RGB | 该仰角处天空相对地平线的逐通道份额（0.18–1） | [AtmosphereSky.shareAt] |
 * | A | 该仰角处"眼到云带中面"那段大气的消光比例 | [AerialPerspective.alphaAt] |
 *
 * 配透明混合的 `UnlitMaterial`、基色取本帧地平线色之后，
 * 合成结果就是 `云·(1−α) + 天空色·α`；而天空本身已经是 `天空色·份额`，
 * 所以**空白天区逐像素不变**（恒等性质见 [AerialPerspective] 文件头）。
 *
 * ## 恒等性质的**第二个**前提：与天穹同一套球面剖分
 *
 * 上面的代数只保证"顶点上相等"。GPU 在三角形内部做线性插值，如果两张球的行数 /
 * 仰角分布不同，同一条视线采样到的份额就不同 —— 恒等在地平线附近破掉。
 * 2026-11-28 实测：拿云穹顶的地平线加密剖分（96 行）做这一层，`sky air on/off`
 * 在地平线一带差 3–4/255（空白天区，本来应当为 0）。改成天穹的均匀 48 行 + 64 段之后，
 * 两张球的每个顶点、每条边、每片三角形都一一对应，恒等只剩浮点误差。
 *
 * α 的精度不受影响：它只决定"云被洗淡多少"，与恒等无关（式子里 α 取什么值都成立）。
 *
 * ## 为什么单独一层，而不是把 α 烘进云穹顶
 *
 * 云穹顶的顶点色是"相对亮度 × 云基色"，而空气透视要加的是**天空色**。
 * 两者单位不同（一个乘云白、一个乘地平线色），烘进同一份顶点色必须做
 * `天空色 / 云白` 的归一化，且会把"昼夜切换"从材质基色的一处乘法撕成两处。
 * 单独一层的代价只是一次透明绘制与 0.5 s 建件，换来的是：
 *
 * - 昼夜 / 暮光 / 阴天**自动跟随**基色，不需重建网格；
 * - 可单独 A/B（`hideAirDome`），量到的差值就是这一层的贡献。
 *
 * ## 半径必须**比云穹顶与云团粒子层都靠内**
 *
 * 三层都是 `depthWrite = false` 的透明层，先后由"远 → 近"的距离排序决定。
 * 空气透视要在**所有云之后**画，所以半径必须小于云穹顶、也小于粒子的最内壳
 * （`cloudPuffMeshModel` 的壳半径从穹顶半径的 0.28 起）⇒ 取 0.25 档，见
 * [AIR_DOME_RADIUS_SHARE]。
 *
 * ## 坐标系
 *
 * 与天空 / 云穹顶完全一致：顶点生成在**当地 ENU**（`x = 东, y = 北, z = 上`），
 * 实体四元数由调用方写成 `ENU → Stage`。
 *
 * @param radiusM 球半径（米），必须 > 0
 * @param eyeAltitudeM 眼睛海拔（米）：决定整层密度的起点（高空时大气更薄）
 * @param zenithShares 天顶相对地平线的逐通道份额（与天空穹顶同一份）
 * @param profile 该天体的大气剖面；`null` ⇒ α 全 0（真空里没有空气透视）
 * @param deck 云带高度表（决定"到云有多远"）
 * @return 可直接喂给 `MeshResource.createWithMeshModel` 的模型
 */
fun airDomeMeshModel(
    radiusM: Float,
    eyeAltitudeM: Double,
    zenithShares: LinearRgb,
    profile: AtmosphereProfile?,
    deck: CloudDeck,
): MeshModel {
    require(radiusM > 0f) { "空气透视层半径必须 > 0，收到 $radiusM" }
    // 与天穹（`atmosphereDomeMeshModel`）**逐段相同**的剖分。这不是省事，是恒等性质的
    // 前提：GPU 在三角形上线性插值顶点色，只有两张球铺在同一片三角形上、同一组仰角上
    // 采同一组份额，"空气色 = 天空色"才能逐像素成立（2026-11-28 实测：用云穹顶的
    // 地平线加密剖分时，地平线一带差 3–4/255，就是插值失配带出来的）。
    val parallelCount = SKY_DOME_PARALLEL_SEGMENTS
    val meridianCount = SKY_DOME_MERIDIAN_SEGMENTS
    val vertexCount = (meridianCount + 1) * (parallelCount + 1)
    val positions = ArrayList<Vector3>(vertexCount)
    val normals = ArrayList<Vector3>(vertexCount)
    val colors = ArrayList<Color4>(vertexCount)
    val indices = ArrayList<Int>(meridianCount * parallelCount * 6)

    for (meridian in 0..meridianCount) {
        // 仰角行与天穹同一个函数：−90° … +90° 均匀
        val elevation = skyDomeVertexElevationRad(meridian, meridianCount)
        val cosElevation = cos(elevation)
        val sinElevation = sin(elevation)
        val share = AtmosphereSky.shareAt(elevation, zenithShares)
        val alpha = AerialPerspective.alphaAt(
            elevationRad = elevation,
            eyeAltitudeM = eyeAltitudeM,
            profile = profile,
            deck = deck,
        ).toFloat()
        val color = Color4(share.red, share.green, share.blue, alpha)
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
 * 空气透视层的半径占天球半径的比例：**0.25**。
 *
 * 三条约束同时成立才可用的值：
 *
 * 1. 必须比云穹顶（0.97）**近** ⇒ 画在云之后；
 * 2. 必须比云团粒子的最内壳近：粒子壳半径 = `云穹顶半径 × 0.28…1.0`，
 *    即最低 0.97 × 0.28 ≈ 0.27 ⇒ 取 0.25 才在**所有**粒子之前；
 * 3. 必须比贴地地形远（最远块不足 2 km，而天球是 40 km 档 ⇒ 0.25 档 = 10 km），
 *    否则地形会把它整片挡掉（BUG-0217 那一类）。
 *
 * 不取更小（例如 0.1 档 = 4 km）也能满足三条，但离地形越近，"有山的地平线"
 * 越容易插进这一层与云层之间；0.25 是"在粒子之内、在地形之外"的中间值。
 */
internal const val AIR_DOME_RADIUS_SHARE = 0.25f

/**
 * 空气透视层的半径（米）：`天球半径 × [AIR_DOME_RADIUS_SHARE]`。
 *
 * @param skyRadiusM 天球半径（米）
 * @return 半径（米）；非正 / 非有限时退回 1 m，保证不建出零半径球
 */
internal fun airDomeRadiusM(skyRadiusM: Float): Float =
    if (skyRadiusM > 0f && skyRadiusM.isFinite()) skyRadiusM * AIR_DOME_RADIUS_SHARE else 1f

/**
 * 经线（整圈）段数：与天穹同值（[SKY_DOME_PARALLEL_SEGMENTS] = 64）。
 *
 * 不单独取值：方位段数不同，两个球在三角形上的插值就不同，恒等性质会在
 * 地平线附近破掉（理由见 `airDomeMeshModel` 的注释）。
 */
internal const val AIR_DOME_PARALLEL_SEGMENTS = SKY_DOME_PARALLEL_SEGMENTS

/**
 * 纬线（仰角）段数：与天穹同值（[SKY_DOME_MERIDIAN_SEGMENTS] = 48，均匀 3.75°/行）。
 *
 * 这里**不**复用云穹顶的地平线加密剖分：α 在 0–8° 变化最快，但恒等性质与 α 无关
 * （式子里 α 可以取任意值都成立），所以 α 的插值精度可以让位于"份额逐像素相同"。
 * 48 行下地平线到 3.75° 之间就是一条平滑过渡带，肉眼无折线。
 */
internal const val AIR_DOME_MERIDIAN_SEGMENTS = SKY_DOME_MERIDIAN_SEGMENTS

private const val TWO_PI = Math.PI * 2.0
