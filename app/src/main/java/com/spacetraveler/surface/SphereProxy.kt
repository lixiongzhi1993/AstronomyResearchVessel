package com.spacetraveler.surface

import com.spacetraveler.celestial.appearance.CloudDeck
import com.spacetraveler.celestial.appearance.CloudField
import com.spacetraveler.celestial.noise.ValueNoise3
import com.spacetraveler.celestial.shading.PlanetSurfaceShader
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.Icosphere
import com.spacetraveler.math.LinearRgb
import com.spacetraveler.math.PhaseBasis
import com.spacetraveler.math.SkyToBodyFrame
import com.spacetraveler.math.phaseBasisOf
import com.spacetraveler.planet.AtmosphereProfile
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.planet.PlanetSurfaceKind
import com.spacetraveler.skin.EarthSkin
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
 * @param colors 顶点色（线性 RGB），每顶点 3 个分量。
 *   P1 起可只含**光照份额**（见 [vertexColorAt] 的 `shadeOnly`），底色由 [uvs] 采图集
 * @param indices 三角形索引（逆时针为正面，已按外向绕向校正）
 * @param uvs 立方球图集 UV（每顶点 2 个分量）；空数组 = 本网格不带贴图
 */
class SphereProxyMesh(
    val positions: FloatArray,
    val normals: FloatArray,
    val colors: FloatArray,
    val indices: IntArray,
    val uvs: FloatArray = FloatArray(0),
) {
    /** 顶点数。 */
    val vertexCount: Int get() = positions.size / 3

    /** 三角形数。 */
    val triangleCount: Int get() = indices.size / 3

    /** 一行说明，用于日志与预算核对。 */
    fun describe(): String = "球面代理 · 顶点 $vertexCount · 三角形 $triangleCount"
}

/* `PhaseBasis` 已上移到 `math/PhaseBasis.kt`（BUG-0149）：T0 圆面烘焙与 T1 相位基
   必须共用**同一份**切向轴实现，否则"谁挨着谁正确、滚转角不对"这类问题会再犯一次。
   本文件只保留它的调用方 `phaseBasis`。 */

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

    /** 遮挡球只需轮廓。L3 的 1,280 面内切半径为外接半径的 99.547%。 */
    internal const val OCCLUDER_SUBDIVISION = 3

    /** L4 最靠内的面距球心 0.99886R，任意相对旋转下至少留 0.01886R 的深度间隔。 */
    internal const val OCCLUDER_RADIUS_RATIO = 0.98

    /** 切换到细档的半角阈值（弧度）：40°。依据见类注释的弓高估算。 */
    val FINE_SUBDIVISION_HALF_ANGLE_RAD: Double = Math.toRadians(40.0)

    /**
     * 构建单位球代理网格。
     *
     * @param subdivision 细分级别（建议用 [subdivisionForHalfAngle] 选）
     * @param field 高度场：顶点色按它的**大陆层带限高度**取生物群系色，保证与 T2/T3 的地貌一致
     * @param body 天体尺度（是否有大气决定色板）
     * @param sunDirection 指向主星的方向（单位向量，天体坐标系）；[DoubleVec3.ZERO] 表示只有环境光
     * @param earthSkin 真实地球皮肤；`null` = 走程序化色板（旧行为）。
     *   只有 [EarthSkinSuitability.appliesTo] 为真的天体才该传进来（由组合根决定）
     * @param viewDirection 指向观察者的方向（单位）；[DoubleVec3.ZERO] = 不算海面高光
     * @param skinFrame 天球系 → 天体固定系 的映射（`null` = 不换算，旧行为）。
     *
     *   ## 为什么必须有它（BUG-0149 根因 C）
     *
     *   本函数拿到的 `direction / sunDirection / viewDirection` 都是**天球系**的
     *   （顶点位置也在天球系里），而 `EarthSkin` 的反照率、经纬度只认**天体固定系**。
     *   两者在到站船头 `(0,0,-1)` 时差一个 `(−x, y, −z)`（经度 180°）：
     *   不换算的话，船停在撒哈拉上空、窗外那颗球画的却是太平洋中部（实测见
     *   [com.spacetraveler.math.SkyToBodyFrame]）。
     *
     *   传了它之后，**顶点位置仍然在天球系**（几何不动），只是采样皮肤 / 云场前先把
     *   三个方向一起换算过去 —— 三个方向同时做同一个旋转，光照点积逐位不变。
     */
    fun build(
        subdivision: Int,
        field: TerrainHeightField,
        body: BodyScale,
        sunDirection: DoubleVec3,
        earthSkin: EarthSkin? = null,
        viewDirection: DoubleVec3 = DoubleVec3.ZERO,
        skinFrame: SkyToBodyFrame? = null,
        shadeOnly: Boolean = false,
        atlasFaceSize: Int = BodySkinAtlasBake.DEFAULT_FACE_SIZE,
    ): SphereProxyMesh {
        // 云采样器一次建好、逐顶点复用（每顶点新建一个会多 1 万个对象）。
        // 高度表取该天体的云壳（火星 15–25 km 等），与 T2 / T3 同一份。
        val clouds = CloudField.Sampler(body.seed, CloudDeck.of(AtmosphereProfile.of(body)))
        val cloudFootprintRad = edgeAngleRad(subdivision)
        return buildColored(subdivision = subdivision, atlasFaceSize = atlasFaceSize, textured = shadeOnly) { direction ->
            vertexColorAt(
                field = field,
                body = body,
                sunDirection = sunDirection,
                direction = direction,
                cloudSampler = clouds,
                earthSkin = earthSkin,
                viewDirection = viewDirection,
                skinFrame = skinFrame,
                cloudFootprintRad = cloudFootprintRad,
                shadeOnly = shadeOnly,
            )
        }
    }

    /**
     * 构建**气巨 / 冰巨**的单位球代理网格：顶点色来自 `celestial` 的气巨配方。
     *
     * ## 为什么必须单独一个入口
     *
     * [build] 的顶点色来自 `TerrainHeightField.continentHeightM`（海陆 + 高地），
     * 那是岩质行星的形态。气巨在 12°–26° 这一段是"一颗球"，如果沿用岩质顶点色，
     * 窗外就会出现"斑驳的大陆"——与 T2 的条带着色自相矛盾，
     * 也正是 `landing-next-implementation-plan.md` §8 风险表里"气巨被岩质色板画成石头"。
     *
     * ## 与 T2 共用同一套公式
     *
     * 顶点色直接调 [PlanetSurfaceShader.sample]（`GAS` 分支）：
     * 条带频率 / 湍流 / 涡旋强度全部读 [PlanetAppearanceSource] 给出的同一份
     * [com.spacetraveler.celestial.appearance.PlanetAppearance]，
     * 所以"远处一颗球的条纹方向"与"贴近后的曲壳条带"是同一个函数算出来的，
     * 不会在跨带时突然换向。细节频率在这里取 1.0：4.3° 的顶点间距采不到它们。
     *
     * @param subdivision 细分级别（与 [build] 同一个选档函数）
     * @param body 天体尺度（`hasAtmosphere` 影响光照环境项，种子决定配方）
     * @param sunDirection 指向主星的方向（天体坐标系，单位）
     * @param kind 表面类别（气巨暖色 / 冰巨青蓝，只选色板，条带公式相同）
     * @param skinFrame 天球系 → 天体固定系 的映射（`null` = 不换算，测试 / 旧调用方用）。
     *   **生产路径必须传**：顶点位置在天球系，而条带按天体固定系的纬度算，
     *   不换算的话同一颗气巨在 T1（天球系）与 T2（体固系）上条纹方向不同。
     */
    fun buildBandedShell(
        subdivision: Int,
        body: BodyScale,
        sunDirection: DoubleVec3,
        kind: PlanetSurfaceKind = PlanetSurfaceKind.GAS_GIANT,
        skinFrame: SkyToBodyFrame? = null,
    ): SphereProxyMesh =
        buildColored(subdivision = subdivision) { direction ->
            bandedShellColorAt(
                body = body,
                sunDirection = sunDirection,
                direction = direction,
                kind = kind,
                skinFrame = skinFrame,
            )
        }

    /**
     * 气巨 / 冰巨单个顶点的颜色（`celestial` 气巨配方 + Lambert），供 [buildBandedShell] 与单测使用。
     *
     * @param body 天体尺度（种子 / 大气）
     * @param sunDirection 指向主星的方向（**天球系**，单位）
     * @param direction 顶点的天球方向（单位向量）
     * @param kind 表面类别（气巨暖色 / 冰巨青蓝）
     * @param skinFrame 天球系 → 天体固定系 的映射；非 `null` 时方向与光源**一起**换算
     *   （同一个旋转，点积不变，所以光照不会因换系而变）
     */
    fun bandedShellColorAt(
        body: BodyScale,
        sunDirection: DoubleVec3,
        direction: DoubleVec3,
        kind: PlanetSurfaceKind = PlanetSurfaceKind.GAS_GIANT,
        skinFrame: SkyToBodyFrame? = null,
    ): LinearRgb {
        val bodyDirection = skinFrame?.toBody(direction) ?: direction
        val bodySunDirection = skinFrame?.toBody(sunDirection) ?: sunDirection
        val appearance = PlanetAppearanceSource.appearanceOf(kind, body)
        val shaded =
            PlanetSurfaceShader.sample(
                appearance = appearance,
                noise = ValueNoise3(appearance.seed),
                normal = bodyDirection,
            )
        val biome = PlanetAppearanceSource.toLinearRgb(shaded.color.r, shaded.color.g, shaded.color.b)
        return SurfaceColorizer.shade(
            biome = biome,
            normal = bodyDirection,
            sunDirection = bodySunDirection,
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
        atlasFaceSize: Int = BodySkinAtlasBake.DEFAULT_FACE_SIZE,
        textured: Boolean = false,
        colorOf: (DoubleVec3) -> LinearRgb,
    ): SphereProxyMesh {
        require(subdivision in 0..6) { "细分级别必须在 0..6，收到 $subdivision" }
        // 图集每面独立顶点，边界位置重合但 UV 分属不同槽，三角形永不跨槽插值。
        // 每面 20² / 40² 格，与原 L4 / L5 三角形预算相近。
        val cells = (1 shl subdivision) * 5 / 4
        val stride = cells + 1
        val vertices = if (textured) null else Icosphere.vertices(subdivision)
        val faces = if (textured) atlasIndices(cells) else Icosphere.indices(subdivision)
        val vertexCount = vertices?.size ?: (6 * stride * stride)

        val positions = FloatArray(vertexCount * 3)
        val normals = FloatArray(vertexCount * 3)
        val colors = FloatArray(vertexCount * 3)
        val uvs = FloatArray(vertexCount * 2)

        for (index in 0 until vertexCount) {
            val face = index / (stride * stride)
            val x = index % stride
            val y = index / stride % stride
            val direction = vertices?.get(index) ?: TerrainChunkKey.faceDirection(
                face, (2 * x - cells).toDouble() / cells, (2 * y - cells).toDouble() / cells,
            )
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
            val uv = if (textured) {
                CubeSphereAtlas.uvOf(face, x.toDouble() / cells, y.toDouble() / cells, atlasFaceSize)
            } else {
                CubeSphereAtlas.packedUvOf(direction, atlasFaceSize)
            }
            uvs[index * 2] = uv[0]
            uvs[index * 2 + 1] = uv[1]
        }

        return SphereProxyMesh(
            positions = positions,
            normals = normals,
            colors = colors,
            indices = faces,
            uvs = uvs,
        )
    }

    private fun atlasIndices(cells: Int): IntArray {
        val stride = cells + 1
        val indices = IntArray(36 * cells * cells)
        var next = 0
        for (face in 0 until 6) for (y in 0 until cells) for (x in 0 until cells) {
            val i = (face * stride + y) * stride + x
            indices[next++] = i
            indices[next++] = i + 1
            indices[next++] = i + stride
            indices[next++] = i + 1
            indices[next++] = i + stride + 1
            indices[next++] = i + stride
        }
        return indices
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
    fun phaseBasis(subObserverDirection: DoubleVec3): PhaseBasis =
        phaseBasisOf(subObserverDirection)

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
     * ## 两条底色来源
     *
     * | `earthSkin` | 底色 | 何时 |
     * | --- | --- | --- |
     * | `null` | 程序化色板（[TerrainHeightField.continentHeightM] 的大陆层带限高度） | 非地球的岩质行星；皮肤资产缺失时的降级 |
     * | 非 `null` | 真实地球反照率（[EarthSkinSurfacePainter]） | 类地行星（`EarthSkinSuitability.appliesTo`） |
     *
     * 两条路径的**光照**是同一个 [SurfaceColorizer.shade]，所以明暗不会因切换而变。
     *
     * 取**大陆层的带限高度**而不是逐点高度：4.3° 的顶点间距采不到 0.18° 的山脉特征，
     * 采了只会得到花斑（旧实现踩过）。
     *
     * @param direction 顶点的天体方向（**单位**向量；本函数收到的这个参数在**天球系**）
     * @param earthSkin 真实地球皮肤；`null` = 程序化色板
     * @param viewDirection 指向观察者的方向（单位）；零向量 = 不算海面高光
     * @param skinFrame 天球系 → 天体固定系 的映射；`null` = 不换算。
     *   非 `null` 时**三个方向一起换算**再采样：只转法线不转光源会把明暗算错，
     *   而三个一起转是同一个旋转，点积逐位不变（见 [SphereProxy.build] 的注释）。
     */
    fun vertexColorAt(
        field: TerrainHeightField,
        body: BodyScale,
        sunDirection: DoubleVec3,
        direction: DoubleVec3,
        cloudSampler: CloudField.Sampler? = null,
        earthSkin: EarthSkin? = null,
        viewDirection: DoubleVec3 = DoubleVec3.ZERO,
        skinFrame: SkyToBodyFrame? = null,
        cloudFootprintRad: Double = edgeAngleRad(COARSE_SUBDIVISION),
        /**
         * `true` = 只返回**光照份额**（白底受光），底色交给立方球图集。
         *
         * P1 原型（2026-12-11）：图集自带反照率与云，顶点色再乘一遍底色就会双计。
         * 与旧路径的等价性：`shade` 对底色是线性的（`biome × lightFactor`），
         * 所以 `图集(biome, 云) × shade(白)` 等于旧实现先分别受光再混云。
         */
        shadeOnly: Boolean = false,
    ): LinearRgb {
        // 皮肤 / 云 / 地形高度只认天体固定系（BUG-0149 根因 C）：先整体换系，
        // 之后的运算（点积、叉积）在旋转下不变，所以光照与几何都不受影响。
        val bodyDirection = skinFrame?.toBody(direction) ?: direction
        val bodySunDirection = skinFrame?.toBody(sunDirection) ?: sunDirection
        val bodyViewDirection = skinFrame?.toBody(viewDirection) ?: viewDirection
        if (shadeOnly) {
            // 贴图已含底色与云：这里只留"这颗球被照多亮"，且不再叠云（会双计）
            return shadeOnlyAt(body, bodySunDirection, bodyDirection)
        }
        val shaded =
            if (earthSkin != null) {
                EarthSkinSurfacePainter.vertexColor(
                    skin = earthSkin,
                    direction = bodyDirection,
                    // 顶点间距就是这个顶点能分辨的最小角：按它选 mip，代理不会采到花斑
                    footprintRad = edgeAngleRad(COARSE_SUBDIVISION),
                    sunDirection = bodySunDirection,
                    viewDirection = bodyViewDirection,
                    hasAtmosphere = body.hasAtmosphere,
                )
            } else {
                proceduralVertexColorAt(field, body, bodySunDirection, bodyDirection)
            }
        if (cloudSampler == null || !body.hasAtmosphere) return shaded
        val appearance = PlanetAppearanceSource.appearanceOf(PlanetSurfaceKind.ROCKY, body)
        if (appearance.cloudCoverage <= 0.001) return shaded
        // 云：T1 只有顶点色（间距 1–4°），只能用云场的**包络带**——中细带在这一带
        // 本来就没有像素可放。用同一套种子 ⇒ 12° 换到 T2 时云系位置不跳。
        //
        // 2026-11-21 起改成**顶点足迹内的面积平均**（`proxyDensity`，BUG-0156 根因 B）：
        // 顶点间距 4.3° ≈ 地球表面 478 km，比包络带一格（290 km）还大，
        // 逐顶点单点采样等于把云系当噪声采 —— 每个三角形一片随机浓淡，
        // 云的轮廓就是三角形边。平均之后云被平滑到"三角形插值能表达"的尺度。
        val density =
            cloudSampler.proxyDensity(
                bodyDirection.x,
                bodyDirection.y,
                bodyDirection.z,
                cloudFootprintRad,
                appearance.cloudCoverage,
            )
        if (density <= 0.0) return shaded
        return SurfaceColorizer.shade(
            biome = cloudColorFor(body),
            normal = bodyDirection,
            sunDirection = bodySunDirection,
            distanceM = 0.0,
            viewDistanceM = 0.0,
            hasAtmosphere = body.hasAtmosphere,
        ).let { cloud ->
            LinearRgb(
                (shaded.red + (cloud.red - shaded.red) * (density * CloudField.LOW_RES_CLOUD_ALPHA).toFloat()),
                (shaded.green + (cloud.green - shaded.green) * (density * CloudField.LOW_RES_CLOUD_ALPHA).toFloat()),
                (shaded.blue + (cloud.blue - shaded.blue) * (density * CloudField.LOW_RES_CLOUD_ALPHA).toFloat()),
            )
        }
    }

    /**
     * 只算**光照份额**：白底（无底色、无云）受光后的线性 RGB。
     *
     * 用于 P1 图集路径：底色与云在图集里，顶点色乘这一份光照即得最终颜色。
     * 与 [vertexColorAt] 的 `shadeOnly` 分支共用同一实现，所以"贴图版"与
     * "顶点色版"的明暗不会分叉（等价性见 [BodySkinAtlasBake.verifyShadeCommutation]）。
     *
     * @param body 天体尺度（`hasAtmosphere` 影响环境光与天空色）
     * @param sunDirection 指向主星的单位方向（**天体固定系**）
     * @param direction 该点的单位法线（**天体固定系**）
     */
    fun shadeOnlyAt(
        body: BodyScale,
        sunDirection: DoubleVec3,
        direction: DoubleVec3,
    ): LinearRgb =
        SurfaceColorizer.shade(
            biome = WHITE_BIOME,
            normal = direction,
            sunDirection = sunDirection,
            distanceM = 0.0,
            viewDistanceM = 0.0,
            hasAtmosphere = body.hasAtmosphere,
        )

    /**
     * 程序化色板的顶点颜色（`earthSkin == null` 时走这里）。
     *
     * 拆出来只是为了让 [vertexColorAt] 的云合成逻辑只有一份：
     * 两条底色来源之后都要叠同一层云。
     */
    private fun proceduralVertexColorAt(
        field: TerrainHeightField,
        body: BodyScale,
        sunDirection: DoubleVec3,
        direction: DoubleVec3,
    ): LinearRgb {
        // 底色与 T2 共用 [baseColorAt]：换带时同一点的颜色差异只可能来自采样密度
        val biome = baseColorAt(field, body, direction)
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
     * T1 的**底色**（不含光照与云）：与 T2 同源的那一层。
     *
     * ## 为什么单独开放这个函数
     *
     * T2 的逐纹素底色在 [TerrainSurfacePainter.baseColorInto]，两者必须是"同一个高度比
     * → 同一个 [SurfaceColorizer] 色带"。光照/云各自叠加（`shade` / `shadeInto` 同一实现），
     * 所以"底色是否同源"是一条可以单独断言的性质，不必把光照差异混进来。
     *
     * 高度取**大陆层带限**高度（[TerrainHeightField.continentHeightM]，30 km 足迹）：
     * T2 在纹素地距 = [TerrainHeightField.CONTINENT_FOOTPRINT_M] 时算出的正是同一个值，
     * 因而同一 `(纬度, 经度)` 的底色相同（锁在 `BandPaletteHomologyTest`）。
     * 更近的 T2 纹素会加上山脉层 —— 那是**有意的**细节差，不是底色漂移。
     *
     * @param field 高度场
     * @param body 天体尺度（色板由 `hasAtmosphere / climate / seed` 决定）
     * @param direction **天体固定系**的单位方向
     * @return 线性 RGB 底色
     */
    fun baseColorAt(field: TerrainHeightField, body: BodyScale, direction: DoubleVec3): LinearRgb {
        val continentRangeM = field.amplitudeM.coerceAtLeast(MIN_CONTINENT_RANGE_M)
        val heightRatio = field.continentHeightM(direction) / continentRangeM
        val appearance = PlanetAppearanceSource.appearanceOf(PlanetSurfaceKind.ROCKY, body)
        return SurfaceColorizer.biomeColor(heightRatio = heightRatio, appearance = appearance)
    }

    /**
     * T1 代理上的云色：白，往该气候档的白昼天空色拉一截 —— 与 T2 着色器的
     * `litColor = mix(白, haze × 1.5 + 0.25, 0.35)` 同一条口径，换带时云色不跳。
     */
    internal fun cloudColorFor(body: BodyScale): LinearRgb {
        val sky = GroundSkyPalette.daySkyOf(body.climate)
        return LinearRgb(
            mixFloat(CLOUD_WHITE, sky.red * 1.5f + 0.25f, HAZE_MIX),
            mixFloat(CLOUD_WHITE, sky.green * 1.5f + 0.25f, HAZE_MIX),
            mixFloat(CLOUD_WHITE, sky.blue * 1.5f + 0.25f, HAZE_MIX),
        )
    }

    /** 浮点插值（`CloudField` 的那份是 Double，这里顶点色是 Float）。 */
    private fun mixFloat(from: Float, to: Float, t: Double): Float =
        (from + (to - from) * t.toFloat())

    /**
     * T1 云在顶点色里的最大混入比例。
     *
     * **不要再写一个局部常数**：它与 T0 圆面贴图（`universe/BodyImpostorTexture`）
     * 必须同值，否则 12° 交接时整颗星球的云量会跳一次（BUG-0156 复现 #4）。
     * 定义点唯一：`CloudField.LOW_RES_CLOUD_ALPHA`。
     */

    /** 云底色的白（线性光）：与 `CloudField.CLOUD_WHITE_*` 同值。 */
    private const val CLOUD_WHITE: Float = 0.95f

    /**
     * 光照份额用的"白底"。
     *
     * `shade` 对底色是线性的（`biome × lightFactor`），所以白底受光后的结果
     * 就是纯光照因子；图集路径拿它乘反照率，与旧顶点色路径逐值等价。
     */
    internal val WHITE_BIOME: LinearRgb = LinearRgb(1f, 1f, 1f)

    /** 云色往散射色混合的比例：与 `CloudField.HAZE_MIX` 同值。 */
    private const val HAZE_MIX: Double = 0.35

    /**
     * 大陆层动态范围的下限（米）。
     *
     * 只用来避免"振幅极小 → 除零得到 NaN"。1 m 远小于任何真实天体的起伏，
     * 出现在这里只是防御性兜底，不参与任何取舍。
     */
    private const val MIN_CONTINENT_RANGE_M = 1.0

}
