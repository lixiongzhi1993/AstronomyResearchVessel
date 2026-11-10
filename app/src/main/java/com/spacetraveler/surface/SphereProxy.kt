package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.Icosphere
import com.spacetraveler.math.LinearRgb
import kotlin.math.asin
import kotlin.math.sin

/**
 * T1 带的**球面代理**网格（单位球，单精度顶点）。
 *
 * ## 为什么需要它
 *
 * 天体在 12° 以外的张角无法用"朝向球心的四边形"表达（`BodyImpostorMesh` 的上限是 12°）：
 * 一张贴片在 60° 时**边缘永远是直的**，看起来像一块纸板而不是球。
 * 所以 T1（12° ≤ θ < 60°）换成一个真正的低模球（§2 分带表、§10 S2）。
 *
 * ## 为什么是单位球 + 缩放，而不是按真实半径建
 *
 * 球面代理只需要**保角径与相位**（§10 S2 验收），不需要真实距离：渲染时把单位球放在
 * 9 m 处、按 `tan(θ) × 距离` 缩放即可（[renderRadiusM]）。这样：
 *
 * - 网格一次建好、整会话复用（`createWithMeshModel` 约 0.5 s，重建不可接受）；
 * - 接近天体时只改变换矩阵，**不改网格** —— 不触发 `replaceWithMeshModel` 的上传开销；
 * - 单精度在 9 m 处毫无精度问题（对比真实半径 6,371 km 的单精度 0.76 m 抖动）。
 *
 * ## 为什么顶点色要用"大陆层的带限高度"
 *
 * 代理顶点间距约 4.3°（L4），而山脉层的特征波长只有约 0.18°（1/318 弧度）——
 * **单点采样会得到随机斑点**，看起来像一面噪点墙而不是大陆。
 * 试过的办法是"取 5 点均值"，但那不成立：5 个离散步长跨 1.43°，每个点仍是独立随机值，
 * 均值不会收敛到面积平均。
 *
 * 正解是**先带限再采样**：顶点色取 `continentHeightM`（只有 19° / 9.6° 两层的形状），
 * 它与顶点间距同量级、天然平滑；而山脉层正是"远看不到"的那部分。
 * 代价是换到 T2 精细带时山脉细节才浮现，差异必须用交叉淡入吃掉（S4）。
 *
 * @param positions 单位球顶点位置，每顶点 3 个分量
 * @param normals 单位球法线（与位置相同），每顶点 3 个分量
 * @param colors 顶点色（线性 RGB），每顶点 3 个分量
 * @param indices 三角形索引（逆时针为正面，已按外向绕向校正）
 */
class SphereProxyMesh(
    val positions: FloatArray,
    val normals: FloatArray,
    val colors: FloatArray,
    val indices: IntArray,
) {
    /** 顶点数。 */
    val vertexCount: Int get() = positions.size / 3

    /** 三角形数。 */
    val triangleCount: Int get() = indices.size / 3

    /** 一行说明，用于日志与预算核对。 */
    fun describe(): String = "球面代理 · 顶点 $vertexCount · 三角形 $triangleCount"
}

/**
 * 相位基：把"天体坐标系的哪个方向正对观察者"表达成三个正交轴。
 *
 * 为什么不用四元数：领域层不引入平台数学库（`modular-decoupling.mdc`），而
 * "正对观察者的方向 + 两个切向"已经足够描述相位；适配层用
 * `flight/FlightQuat.quatFromBasis` 把它转成旋转，或者直接把三轴喂给变换矩阵。
 *
 * @param outward 天体坐标系中"指向观察者"的方向（单位向量）。渲染时它对应刻度方向
 * @param east 切向轴（单位），与 [outward] 垂直
 * @param north 切向轴（单位），与 [outward] 垂直
 */
data class PhaseBasis(
    val outward: DoubleVec3,
    val east: DoubleVec3,
    val north: DoubleVec3,
) {
    /** 三轴是否构成正交右手系 `(east, north, outward)`。 */
    fun isValid(): Boolean =
        DoubleVec3.isOrthonormalRightHanded(east, north, outward)
}

/**
 * T1 球面代理的生成器（`landing-and-terrain.md` §10 S2）。
 *
 * ## 细分级别怎么选
 *
 * | 级别 | 三角形 | 顶点 | 平均边长 | 适用 |
 * | --- | --- | --- | --- | --- |
 * | 4 | 5,120 | 2,562 | 4.3° | θ < 40° |
 * | 5 | 20,480 | 10,242 | 2.2° | θ ≥ 40°（屏占比大，边缘容差更小） |
 *
 * 判据是"边缘的弓高不超过 0.5 px"：60° 张角约占屏幕高度的 2/3（≈600 px），
 * L4 的 4.3° 弧对应的弓高 ≈ 600 × (1 − cos 2.15°) ≈ 0.42 px，刚好压线；
 * 再大就换 L5。**这条是几何估算，不是实测** —— 人眼验收在 S2 的真机环节。
 */
object SphereProxy {

    /** 粗档细分级别（5,120 面）：θ < 40° 时用。 */
    const val COARSE_SUBDIVISION = 4

    /** 细档细分级别（20,480 面）：θ ≥ 40° 时用。 */
    const val FINE_SUBDIVISION = 5

    /** 切换到细档的半角阈值（弧度）：40°。依据见类注释的弓高估算。 */
    val FINE_SUBDIVISION_HALF_ANGLE_RAD: Double = Math.toRadians(40.0)

    /**
     * 构建单位球代理网格。
     *
     * @param subdivision 细分级别（建议用 [subdivisionForHalfAngle] 选）
     * @param field 高度场：顶点色按它的**大陆层带限高度**取生物群系色，保证与 T2/T3 的地貌一致
     * @param body 天体尺度（是否有大气决定色板）
     * @param sunDirection 指向主星的方向（单位向量，天体坐标系）；[DoubleVec3.ZERO] 表示只有环境光
     */
    fun build(
        subdivision: Int,
        field: TerrainHeightField,
        body: BodyScale,
        sunDirection: DoubleVec3,
    ): SphereProxyMesh =
        buildColored(subdivision = subdivision) { direction ->
            vertexColorAt(field, body, sunDirection, direction)
        }

    /**
     * 构建**气巨 / 冰巨**的单位球代理网格：顶点色是纬向条带，**没有大陆 / 山脉**。
     *
     * ## 为什么必须单独一个入口
     *
     * [build] 的顶点色来自 `TerrainHeightField.continentHeightM`（海陆 + 高地），
     * 那是岩质行星的形态。气巨在 12°–26° 这一段是"一颗球"，如果沿用岩质顶点色，
     * 窗外就会出现"斑驳的大陆"——与 T2 的条带着色自相矛盾，
     * 也正是 `landing-next-implementation-plan.md` §8 风险表里"气巨被岩质色板画成石头"。
     *
     * ## 与 T2 共用同一套条带公式
     *
     * 亮度系数与基色都取自 `GasGiantSurfacePainter`（`bandBrightness` / `baseColor`），
     * 所以"远处一颗球的条纹方向"与"贴近后的曲壳条带"是同一个函数算出来的，
     * 不会在跨带时突然换向。涡旋与云层细节不烘进顶点：4.3° 的顶点间距采不到它们。
     *
     * @param subdivision 细分级别（与 [build] 同一个选档函数）
     * @param body 天体尺度（只有 `hasAtmosphere` 参与配色）
     * @param sunDirection 指向主星的方向（天体坐标系，单位）
     * @param bandCount 纬向条带数
     */
    fun buildBandedShell(
        subdivision: Int,
        body: BodyScale,
        sunDirection: DoubleVec3,
        bandCount: Double = GasGiantSurfacePainter.DEFAULT_BAND_COUNT,
    ): SphereProxyMesh =
        buildColored(subdivision = subdivision) { direction ->
            bandedShellColorAt(body, sunDirection, direction, bandCount)
        }

    /**
     * 气巨 / 冰巨单个顶点的颜色（纬度条带 + Lambert），供 [buildBandedShell] 与单测使用。
     *
     * @param direction 顶点的天体方向（单位向量；纬度 = `asin(direction.y)`）
     */
    fun bandedShellColorAt(
        body: BodyScale,
        sunDirection: DoubleVec3,
        direction: DoubleVec3,
        bandCount: Double = GasGiantSurfacePainter.DEFAULT_BAND_COUNT,
    ): LinearRgb {
        val latitude = asin(direction.y.coerceIn(-1.0, 1.0))
        val scale = GasGiantSurfacePainter.bandBrightness(latitude, bandCount)
        val base = GasGiantSurfacePainter.baseColor(body.hasAtmosphere)
        val biome = LinearRgb(base.red * scale, base.green * scale, base.blue * scale)
        return SurfaceColorizer.shade(
            biome = biome,
            normal = direction,
            sunDirection = sunDirection,
            distanceM = 0.0,
            viewDistanceM = 0.0,
            hasAtmosphere = body.hasAtmosphere,
        )
    }

    /**
     * 逐顶点填位置 / 法线 / 颜色（[build] 与 [buildBandedShell] 的公共部分）。
     *
     * @param colorOf 顶点色函数：输入**单位**天体方向，返回线性 RGB（已含光照）
     */
    private inline fun buildColored(
        subdivision: Int,
        colorOf: (DoubleVec3) -> LinearRgb,
    ): SphereProxyMesh {
        require(subdivision in 0..6) { "细分级别必须在 0..6，收到 $subdivision" }
        val vertices = Icosphere.vertices(subdivision)
        val faces = Icosphere.indices(subdivision)
        val vertexCount = vertices.size

        val positions = FloatArray(vertexCount * 3)
        val normals = FloatArray(vertexCount * 3)
        val colors = FloatArray(vertexCount * 3)

        for (index in 0 until vertexCount) {
            val direction = vertices[index]
            val base = index * 3
            // 单位球：位置即法线
            positions[base] = direction.x.toFloat()
            positions[base + 1] = direction.y.toFloat()
            positions[base + 2] = direction.z.toFloat()
            normals[base] = direction.x.toFloat()
            normals[base + 1] = direction.y.toFloat()
            normals[base + 2] = direction.z.toFloat()

            val color = colorOf(direction)
            colors[base] = color.red
            colors[base + 1] = color.green
            colors[base + 2] = color.blue
        }

        return SphereProxyMesh(
            positions = positions,
            normals = normals,
            colors = colors,
            indices = faces,
        )
    }

    /**
     * 按张角选细分级别。
     *
     * @param halfAngleRad 天体当前半角（弧度）
     */
    fun subdivisionForHalfAngle(halfAngleRad: Double): Int =
        if (halfAngleRad >= FINE_SUBDIVISION_HALF_ANGLE_RAD) FINE_SUBDIVISION else COARSE_SUBDIVISION

    /**
     * 单位球在给定距离下应有的**渲染半径**（米）。
     *
     * `r = sin(θ) × d`：视锥与球相切时 `sinθ = R/d`，这是**定义**而不是近似。
     * 旧实现用 `tan(θ)·d` 配 `atan` 角径，两者互为反函数、自洽但**角径是错的**：
     * `atan` 天花板 45°，贴表面时球只画到 45° 而不是 90°（2026-11-03 实测确认）。
     *
     * @param distanceM 球心到观察者的距离（米，> 0）
     * @param halfAngleRad 天体半角（弧度，`asin(R/d)` 的结果）
     */
    fun renderRadiusM(distanceM: Double, halfAngleRad: Double): Double {
        require(distanceM > 0.0) { "距离必须为正：$distanceM" }
        return sin(halfAngleRad) * distanceM
    }

    /**
     * 相位基：给定"天体坐标系中正对观察者的方向"，给出两个切向轴。
     *
     * 参考轴的选择必须**确定**，否则同一个天体在不同帧会绕视线自转（表现为大陆在慢慢转圈）：
     * 默认用北极；当方向接近极点（`|dot| > 0.97`）时改用 +X，避免叉积退化。
     *
     * @param subObserverDirection 天体坐标系中指向观察者的方向（不必是单位向量）
     */
    fun phaseBasis(subObserverDirection: DoubleVec3): PhaseBasis {
        val outward = subObserverDirection.normalized()
        require(outward.lengthSquared() > 0.5) {
            "相位方向不能是零向量：${subObserverDirection.describe()}"
        }
        val reference =
            if (kotlin.math.abs(DoubleVec3.dot(outward, DoubleVec3.NORTH_POLE)) > POLE_ALIGNMENT_LIMIT) {
                DoubleVec3.AXIS_X
            } else {
                DoubleVec3.NORTH_POLE
            }
        val east = DoubleVec3.cross(reference, outward).normalized()
        val north = DoubleVec3.cross(outward, east).normalized()
        return PhaseBasis(outward = outward, east = east, north = north)
    }

    /**
     * 由飞船位置（天体坐标系，米）反算"正对观察者的方向"。
     *
     * 观察者在飞船里，距离远大于舱内尺度，所以直接用天体中心 → 飞船的方向。
     *
     * @param shipPositionM 飞船位置（天体坐标系，米，天心为原点）
     */
    fun subObserverDirection(shipPositionM: DoubleVec3): DoubleVec3 = shipPositionM.normalized()

    /** icosphere 的平均边长（弧度）。见 [Icosphere.edgeAngleRad]。 */
    fun edgeAngleRad(subdivision: Int): Double = Icosphere.edgeAngleRad(subdivision)

    /**
     * 单个顶点的颜色（[build] 走这条路径；单测与调试也用它）。
     *
     * 取**大陆层的带限高度**（[TerrainHeightField.continentHeightM]）而不是 [TerrainHeightField.heightM]：
     * 理由见那个方法的注释 —— 4.3° 的顶点间距采不到 0.18° 的山脉特征，采了只会得到花斑。
     * 分带时按大陆层自己的动态范围拉伸配色，所以海陆与高地都能出现，
     * 换到 T2 精细带后山脉细节才浮现（由交叉淡入吃掉差异，S4）。
     *
     * @param direction 顶点的天体方向（**单位**向量）
     */
    fun vertexColorAt(
        field: TerrainHeightField,
        body: BodyScale,
        sunDirection: DoubleVec3,
        direction: DoubleVec3,
    ): LinearRgb {
        val continentRangeM =
            (field.amplitudeM * TerrainHeightField.CONTINENT_WEIGHT).coerceAtLeast(MIN_CONTINENT_RANGE_M)
        val heightRatio = field.continentHeightM(direction) / continentRangeM
        val biome = SurfaceColorizer.biomeColor(heightRatio, body.hasAtmosphere)
        // 代理不烘距离雾：它本身就是天体，雾由外层（背景/收边）负责
        return SurfaceColorizer.shade(
            biome = biome,
            normal = direction,
            sunDirection = sunDirection,
            distanceM = 0.0,
            viewDistanceM = 0.0,
            hasAtmosphere = body.hasAtmosphere,
        )
    }

    /**
     * 大陆层动态范围的下限（米）。
     *
     * 只用来避免"振幅极小 → 除零得到 NaN"。1 m 远小于任何真实天体的起伏，
     * 出现在这里只是防御性兜底，不参与任何取舍。
     */
    private const val MIN_CONTINENT_RANGE_M = 1.0

    /**
     * 判"方向与参考轴重合"的阈值。
     *
     * 0.97 ≈ 夹角 14°：再靠近极点时 `cross(北极, 方向)` 的长度只剩 0.24，
     * 单位化后的方向会被浮点误差放大成抖动，所以提前换参考轴。
     */
    private const val POLE_ALIGNMENT_LIMIT = 0.97
}
