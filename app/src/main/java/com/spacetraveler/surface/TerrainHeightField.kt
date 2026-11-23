package com.spacetraveler.surface

import com.spacetraveler.celestial.terrain.SurfaceTerrain
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.MutableLinearRgb
import com.spacetraveler.math.MutableVec3
import com.spacetraveler.planet.BodyScale
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * 地表**高度函数**：`天体方向 → 相对**海平面**的高度（米）`（`landing-and-terrain.md` §5.2）。
 *
 * ## 形状来源是可插拔的（2026-11-20）
 *
 * 形状由 [TerrainRelief]（**生成途径**）给出，默认是 [ProceduralTerrainRelief]
 * —— 即 ADR-0021 阶段 E 迁入的 15 段自仿射频带，行为与抽取前一致。
 * 负责人要求"真实高程不是替换程序化，而是新增一条途径、后续可对比甚至混合"，
 * 所以把"形状从哪来"抽到接口，"形状怎么变成几何"仍然只有本类一处。
 *
 * 本类只做三件事：**量纲换算**（把途径的 `[-1, 1]` 乘成 [amplitudeM]）、
 * **夹紧**、以及把"可站立的接触面"从地形里分出来（[contactHeightM]，见下）。
 * 旧的三层 `SeededNoise` 公式（大陆 2 层 / 基础 4 层 / 山脊 3 层）
 * 仍然没有回来，也没有回退开关。
 *
 * ## 核心性质：几何 / 碰撞是位置的纯函数
 *
 * 同一方向永远返回同一高度，**与块地址、级别、缓存状态无关**。这一条换来三个东西：
 *
 * 1. 不同 LOD 的相邻块**天然对得上**（同一位置采样同一函数），不需要"父子块拼接"；
 * 2. 碰撞可以直接采样它，**与渲染网格无关** —— LOD 变化不改变碰撞结果（§7.3）；
 * 3. 卸载后重算得到同一份几何，绕一圈回来地形不会变样（§6.4）。
 *
 * 实现上靠"几何固定用 [GEOMETRY_FOOTPRINT_M] 这一个足迹"：
 * [SurfaceTerrain] 的高度会随采样足迹淡出细节，若几何也用变化的足迹，
 * 上面三条立刻不成立。**只有画色用的 [heightForTexelM] 才用真实纹素地距**。
 *
 * @param bodySeed 地形种子（[BodyScale.seed]）。**跨会话不变**
 * @param amplitudeM 起伏振幅（米）。必须为正，且由 [forBody] 保证 `< 0.004 × 半径`；
 *   它是"±1 归一化高程"对应的米数：`|h| ≤ amplitudeM`
 * @param bandLimitRadiusM 带限用的天体半径（米）。只影响 [detailWeightForTexel] 的门槛，
 *   不影响高度数值；由 [forBody] 传真实半径，手工构造时用 [DEFAULT_BAND_LIMIT_RADIUS_M]
 * @param relief 起伏来源（生成途径）。默认是程序化频带，即本类出现之前的行为；
 *   真实高程（DEM）等新途径由组合根显式传入，见 [TerrainRelief]
 * @param baseAmplitudeM 调用方的**基准**振幅（米）：没声明 [TerrainRelief.preferredAmplitudeM]
 *   的途径按它把 `[-1, 1]` 换成米（程序化 6 km / 卫星 3 km）。与 [amplitudeM] 分开是因为
 *   混合途径里两者可以不同 —— `amplitudeM` 是**上限**（取最大成员振幅，DEM 的 11.5 km），
 *   而程序化成员那 60% 仍必须按 6 km 换算，否则它会被 DEM 的量程整体拉伸 1.9 倍。
 *   单条途径下两者相等，行为逐位不变。
 * @param hasLiquidWater 这颗天体是否有**液态水海洋**（来自 [BodyScale.climate]）。
 *   只影响 [contactHeightM]：有海时水下（`heightM < 0`）的接触面就是海面 0 m。
 *   几何 / 画色**不读**它（海床必须照画，否则近岸会看到水面浮在半空）。
 */
class TerrainHeightField(
    val bodySeed: Long,
    val amplitudeM: Double,
    val bandLimitRadiusM: Double = DEFAULT_BAND_LIMIT_RADIUS_M,
    val relief: TerrainRelief = ProceduralTerrainRelief(bodySeed),
    val baseAmplitudeM: Double = amplitudeM,
    val hasLiquidWater: Boolean = false,
) {
    init {
        require(amplitudeM > 0.0 && amplitudeM.isFinite()) { "振幅必须为正的有限值：$amplitudeM" }
        require(bandLimitRadiusM > 0.0 && bandLimitRadiusM.isFinite()) {
            "带限半径必须为正的有限值：$bandLimitRadiusM"
        }
    }

    /**
     * 该途径的海平面在色板归一化位置上的覆盖值；`null` = 用 `PlanetAppearance.seaLevel`。
     *
     * 画色方（[TerrainSurfacePainter]）读它，几何方（本类）不读 —— 海平面只影响颜色分类，
     * 不影响高度数值。这一条必须守住：让海平面去改高度会同时改掉碰撞与地平线。
     */
    val seaLevel01Override: Double? get() = relief.seaLevel01Override

    /**
     * 该途径是否读真实高程数据（见 [TerrainRelief.usesRealElevation]）。
     *
     * 2026-11-20（ADR-0024 P3）之后**不再**用它禁 GPU 着色器路径：片元已经接了 DEM 高程与
     * 四向邻域法线（`PlanetSurfaceShaderSurface` 的 `demRealElevation` 端口），
     * 真实高程天体照常上图。现在它只用于 `T3-DIAG` 读数与"这条途径要不要 DEM 贴图"。
     */
    val usesRealElevation: Boolean get() = relief.usesRealElevation

    /**
     * 该途径是否有真实反照率（见 [TerrainRelief.usesRealAlbedo]）。
     *
     * 片元路径据此决定 T3 的底端口（`usesVertexAlbedo`）写 1 还是 0：写 1 时片元拿顶点色
     * 当底色，而这个顶点色只有在途径有真实反照率时才是"原色"而不是程序化色板。
     */
    val usesRealAlbedo: Boolean get() = relief.usesRealAlbedo

    /** 途径标识：拼进高度场缓存键，换途径必须拿到新的场（见 [TerrainRelief.id]）。 */
    val reliefId: String get() = relief.id

    /**
     * 取该点的**反照率（线性 RGB）**：写进 [out] 并返回 `true`；返回 `false` 表示这条途径没有
     * 真实反照率，调用方应退回程序化色板（[SurfaceColorizer.biomeColorInto]）。
     *
     * 为什么放在高度场上而不是另开一个参数：画色的两条路径（T2 逐纹素、T3 逐顶点）手里
     * **都已经**有这个对象，而它们不该知道"途径"这个概念。高度、海平面、反照率三者同源，
     * 才不会出现"海岸线对了、山的颜色没对"。
     *
     * 返回 `false` 时不会写 [out] —— 调用方可以复用同一个容器（先调 [heightM] 之类再调这里）。
     *
     * @param x 天体坐标系下的方向 X 分量（不要求单位长度）
     * @param y 方向 Y 分量
     * @param z 方向 Z 分量
     * @param footprintM 本次采样覆盖的地表米数（决定取哪一级 mip）
     * @param out 写入线性反照率（复用容器，调用方自备）
     * @return 是否写入了真实反照率
     */
    fun albedoInto(
        x: Double,
        y: Double,
        z: Double,
        footprintM: Double,
        out: MutableLinearRgb,
    ): Boolean = relief.albedoInto(x, y, z, footprintM, out)

    /**
     * 采样高度（米，**相对海平面**；正 = 陆地，负 = 水下）。
     *
     * 足迹固定为 [GEOMETRY_FOOTPRINT_M]，所以这是**位置的纯函数**（见类注释）。
     * 返回值已夹在 `[-amplitudeM, amplitudeM]`：极端频带叠加时也不会越界。
     *
     * @param up **单位**方向（天体坐标系，天心为原点）
     */
    fun heightM(up: DoubleVec3): Double = heightM(up.x, up.y, up.z)

    /**
     * [heightM] 的**标量版本**（热循环用；与向量版逐位一致）。
     *
     * @param x 单位方向 X 分量（天体坐标系）
     * @param y 单位方向 Y 分量
     * @param z 单位方向 Z 分量
     */
    fun heightM(x: Double, y: Double, z: Double): Double =
        clampToAmplitude(relief.heightMetersAt(x, y, z, GEOMETRY_FOOTPRINT_M, baseAmplitudeM))

    /**
     * 取该点的**接触面高度**（米，相对海平面）：降落 / 悬停 / 离地读数用的那个"地面"。
     *
     * ## 与 [heightM] 的唯一差别：海面以下按海面算
     *
     * 有液态水海洋的天体上，`heightM < 0` 是**海床**，不是可停的面。
     * 负责人 2026-11-20 口径：**停在海面** —— "地形高 < 0 且天体有液态水时按 0 m 算，
     * 5 m 悬停即水面上方 5 m"。所以这里把水下压到 `0.0`（海面）。
     *
     * 压平不是"看不见海床"：几何 / 画色仍走 [heightM]，水下深度还决定水色与近岸泡沫
     * （`terrainChunk.glsl` 的水面分支按 `-heightM` 算吸收）。
     *
     * ## 为什么放在高度场上，而不是让每个调用方自己夹
     *
     * 接触判定（[SurfaceContact]）、降落判定（`LandingSite`）、自动下降、`surface where`
     * 的离地读数、地平线阴影烘焙五处都要**同一个面**。五处各写一条 `max(h, 0)` 的判据，
     * 只要一处忘了带 `hasLiquidWater` 就会出现"读数说在水上、船却沉到海床"这类矛盾
     * （与 BUG-0138 的"两个方向差一个符号"同一类问题）。
     *
     * @param up **单位**方向（天体坐标系，天心为原点）
     */
    fun contactHeightM(up: DoubleVec3): Double = contactHeightM(up.x, up.y, up.z)

    /**
     * [contactHeightM] 的**标量版本**（热循环用；与向量版逐位一致）。
     *
     * @param x 单位方向 X 分量（天体坐标系）
     * @param y 单位方向 Y 分量
     * @param z 单位方向 Z 分量
     */
    fun contactHeightM(x: Double, y: Double, z: Double): Double {
        val terrain = heightM(x, y, z)
        return if (hasLiquidWater && terrain < 0.0) 0.0 else terrain
    }

    /**
     * **只含大尺度**的高度（米）：把几何足迹放宽到 [CONTINENT_FOOTPRINT_M]。
     *
     * 用途是 T1（球面代理，12°–60° 张角）的顶点色。代理球顶点间距约 4.3°，
     * 比米级特征大六个数量级 —— 直接用 [heightM] 给顶点点色，每点采到的是独立随机值，
     * 画出来是一片花斑（`SphereProxy` 类注释里有实测记录）。
     *
     * 数学上这是"一个 4° 见方像素的平均高度"：波长远小于足迹的频带被
     * [SurfaceTerrain.bandWeightFor] 压成 0，剩下的就是大洲轮廓。
     *
     * @param up **单位**方向（天体坐标系）
     */
    fun continentHeightM(up: DoubleVec3): Double = continentHeightM(up.x, up.y, up.z)

    /**
     * [continentHeightM] 的**标量版本**（热循环用）。
     *
     * @param x 单位方向 X 分量（天体坐标系）
     * @param y 单位方向 Y 分量
     * @param z 单位方向 Z 分量
     */
    fun continentHeightM(x: Double, y: Double, z: Double): Double =
        clampToAmplitude(relief.heightMetersAt(x, y, z, CONTINENT_FOOTPRINT_M, baseAmplitudeM))

    /**
     * **按采样尺度带限**的高度（米）：T2 曲壳带的逐纹素取色走这条路径。
     *
     * 与 [heightM] 的唯一差别是足迹取自真实纹素地距：一个纹素覆盖 20 m 时，
     * 波长 20 m 以下的频带被淡出（见 [SurfaceTerrain.bandWeightFor]）。
     * 这避免"拿 3 km 的采样间隔去采 5 m 的细节"，那得到的不是模糊的山，而是随机高低斑。
     *
     * @param up **单位**方向（天体坐标系）
     * @param texelGroundM 该纹素覆盖的地表米数（≤ 0 或非有限时按"最细"处理）
     */
    fun heightForTexelM(up: DoubleVec3, texelGroundM: Double): Double =
        heightForTexelM(up.x, up.y, up.z, texelGroundM)

    /**
     * [heightForTexelM] 的**标量版本**（热循环用）。
     *
     * @param x 单位方向 X 分量（天体坐标系）
     * @param y 单位方向 Y 分量
     * @param z 单位方向 Z 分量
     * @param texelGroundM 该纹素覆盖的地表米数
     */
    fun heightForTexelM(x: Double, y: Double, z: Double, texelGroundM: Double): Double {
        val footprint = footprintOf(texelGroundM)
        return clampToAmplitude(relief.heightMetersAt(x, y, z, footprint, baseAmplitudeM))
    }

    /**
     * 细节权重（0 = 只剩大尺度，1 = 全部频带）。
     *
     * 与旧公式保持同一个语义（调用方 [TerrainSurfacePainter] 的
     * `NORMAL_DETAIL_MIN_WEIGHT` 门槛、`PhotosphereSurfacePainter` 的同名曲线都按它理解），
     * 只是门槛的"最细特征"换成迁入高度场的最小几何波长 [FINEST_GEOMETRY_WAVELENGTH_M]：
     *
     * - `texel ≤ 最细波长 / [DETAIL_FULL_RATIO]` → 1
     * - `texel ≥ 最细波长 × [DETAIL_FADE_RATIO]` → 0
     * - 之间按**对数**平滑过渡（人眼对"细节渐入"的感知是对数的）
     *
     * @param texelGroundM 一个纹素覆盖的地表米数
     */
    fun detailWeightForTexel(texelGroundM: Double): Double {
        if (texelGroundM <= 0.0 || !texelGroundM.isFinite()) return 1.0
        val finestFeatureM = finestGeometryWavelengthM().coerceAtLeast(1e-6)
        val fullDetailM = (finestFeatureM / DETAIL_FULL_RATIO).coerceAtLeast(1e-9)
        val noDetailM = finestFeatureM * DETAIL_FADE_RATIO
        if (texelGroundM <= fullDetailM) return 1.0
        if (texelGroundM >= noDetailM) return 0.0
        val t = (ln(texelGroundM) - ln(fullDetailM)) / (ln(noDetailM) - ln(fullDetailM))
        val smooth = t * t * (3.0 - 2.0 * t)
        return 1.0 - smooth
    }

    /**
     * 该处地表的**单位法线**（天体坐标系）。
     *
     * 用解析差分算，**不依赖网格**：网格再粗、LOD 再低，光照方向也不会跟着抖（§5.5）。
     * 推导：`P(x,y) = dir(x,y)·(R+h)`，切平面局部坐标下
     * `∂P/∂x ≈ t₁ + h_x·n`、`∂P/∂y ≈ t₂ + h_y·n`，叉积即 `n − h_x·t₁ − h_y·t₂`。
     *
     * @param up **单位**方向（天体坐标系）
     * @param radiusM 天体半径（米）。只用于把"米"的差分步长换算成角度
     */
    fun normalAt(up: DoubleVec3, radiusM: Double): DoubleVec3 {
        // 与零分配版**共用同一段数学**（同一个足迹、同一个中心差分），
        // 避免"向量版与热循环版各写一遍"导致两边对不上（旧实现正是两段独立表达式）。
        val out = MutableVec3()
        normalAtInto(up.x, up.y, up.z, radiusM, out, GEOMETRY_FOOTPRINT_M)
        return DoubleVec3(out.x, out.y, out.z)
    }

    /**
     * [normalAt] 的**零分配版本**：输入输出全是标量 / 复用容器。
     *
     * 数学与 [normalAt] 逐位相同（同一个中心差分、同一个归一化），只是不再建中间向量 ——
     * T2 曲壳带每帧 7,552 个纹素，原先每纹素这里要建近 20 个 `DoubleVec3`。
     *
     * ## 为什么用 `texelGroundM` 而不是"细节权重"
     *
     * 旧签名传 `detailWeight`，再把权重乘到细节层上；迁入后的高度场**按足迹自身淡出频带**，
     * 权重已经揉进 [SurfaceTerrain.bandWeightFor]，再乘一次会重复衰减。
     * 所以这里直接传纹素地距：差分步长与参与求和的频带都由它决定，与画出来的高度**同源**。
     *
     * ### 早退
     *
     * `detailWeightForTexel(texel) ≤ 0` 时直接返回球面法线，**一次噪声都不采**。
     * 远距离（T2 全环视）几乎总是这一条：旧实现同样是"法线占单纹素成本八成"。
     *
     * @param x 采样方向的 X 分量（天体坐标系，不要求单位长度）
     * @param y 采样方向的 Y 分量
     * @param z 采样方向的 Z 分量
     * @param radiusM 天体半径（米），用于把差分步长换算成角度
     * @param out 写入单位法线（**复用容器**，调用方自备）
     * @param texelGroundM 该纹素覆盖的地表米数
     */
    fun normalAtInto(
        x: Double,
        y: Double,
        z: Double,
        radiusM: Double,
        out: MutableVec3,
        texelGroundM: Double,
    ) {
        val radialLength = sqrt(x * x + y * y + z * z)
        val radialX: Double
        val radialY: Double
        val radialZ: Double
        if (radialLength < ZERO_LENGTH_EPSILON) {
            // 与 DoubleVec3.normalized() 一致：零向量返回零向量（后续结果也是零向量）
            radialX = 0.0
            radialY = 0.0
            radialZ = 0.0
        } else {
            radialX = x / radialLength
            radialY = y / radialLength
            radialZ = z / radialLength
        }

        // 细节权重为 0：整片地表只留大尺度轮廓，球面法线就是"正确法线"（起伏项被压掉了）。
        if (detailWeightForTexel(texelGroundM) <= 0.0) {
            out.set(radialX, radialY, radialZ)
            return
        }

        // east = normalize(cross(北极, 径向))；极点附近换 +X 作参考轴（与 tangentEast 一致）
        var eastX = radialZ
        var eastY = 0.0
        var eastZ = -radialX
        var eastLengthSquared = eastX * eastX + eastY * eastY + eastZ * eastZ
        if (eastLengthSquared < POLE_EPSILON) {
            // cross(AXIS_X, radial) = (0, −z, y)
            eastX = 0.0
            eastY = -radialZ
            eastZ = radialY
            eastLengthSquared = eastY * eastY + eastZ * eastZ
        }
        if (eastLengthSquared < ZERO_LENGTH_EPSILON) {
            out.set(0.0, 0.0, 0.0)
            return
        }
        val eastLength = sqrt(eastLengthSquared)
        eastX /= eastLength
        eastY /= eastLength
        eastZ /= eastLength

        // north = cross(radial, east)
        val northX = radialY * eastZ - radialZ * eastY
        val northY = radialZ * eastX - radialX * eastZ
        val northZ = radialX * eastY - radialY * eastX

        // 差分步长跟随足迹（下限 [MIN_SAMPLE_STEP_M]）：步长必须小于最细几何波长，
        // 否则近处的土埂 / 草丘频带会被"平均掉"，地面重新变回平板。
        val footprint = footprintOf(texelGroundM)
        val stepM = (footprint * NORMAL_STEP_FOOTPRINT_RATIO).coerceAtLeast(MIN_SAMPLE_STEP_M)
        val angularStep = stepM / radiusM

        val slopeEast =
            (heightAtOffset(radialX, radialY, radialZ, eastX, eastY, eastZ, angularStep, footprint) -
                heightAtOffset(radialX, radialY, radialZ, -eastX, -eastY, -eastZ, angularStep, footprint)) /
                (2.0 * stepM)
        val slopeNorth =
            (heightAtOffset(radialX, radialY, radialZ, northX, northY, northZ, angularStep, footprint) -
                heightAtOffset(radialX, radialY, radialZ, -northX, -northY, -northZ, angularStep, footprint)) /
                (2.0 * stepM)

        val resultX = radialX - eastX * slopeEast - northX * slopeNorth
        val resultY = radialY - eastY * slopeEast - northY * slopeNorth
        val resultZ = radialZ - eastZ * slopeEast - northZ * slopeNorth
        val resultLength = sqrt(resultX * resultX + resultY * resultY + resultZ * resultZ)
        if (resultLength < ZERO_LENGTH_EPSILON) {
            out.set(0.0, 0.0, 0.0)
        } else {
            out.set(resultX / resultLength, resultY / resultLength, resultZ / resultLength)
        }
    }

    /**
     * 沿切向方向走 [angularStep] 弧度后的**归一化方向**上的带限高度（米）。
     *
     * 等价于 `heightForTexelM((radial + tangent × angularStep).normalized(), footprint)`，
     * 只是不建向量。法线的起伏项必须和高度场用**同一个足迹**，否则远处会出现"光照随纹素闪"。
     *
     * @param radialX 单位径向 X
     * @param radialY 单位径向 Y
     * @param radialZ 单位径向 Z
     * @param tangentX 单位切向 X（符号任意：传负向量就是另一侧）
     * @param tangentY 单位切向 Y
     * @param tangentZ 单位切向 Z
     * @param angularStep 角步长（弧度）
     * @param footprint 采样足迹（米）
     */
    private fun heightAtOffset(
        radialX: Double,
        radialY: Double,
        radialZ: Double,
        tangentX: Double,
        tangentY: Double,
        tangentZ: Double,
        angularStep: Double,
        footprint: Double,
    ): Double {
        val vx = radialX + tangentX * angularStep
        val vy = radialY + tangentY * angularStep
        val vz = radialZ + tangentZ * angularStep
        val length = sqrt(vx * vx + vy * vy + vz * vz)
        if (length < ZERO_LENGTH_EPSILON) return heightM(0.0, 0.0, 0.0)
        val x = vx / length
        val y = vy / length
        val z = vz / length
        return clampToAmplitude(relief.heightMetersAt(x, y, z, footprint, baseAmplitudeM))
    }

    /**
     * 把米数夹到 `[-amplitudeM, amplitudeM]`。
     *
     * 3σ 换算下越界只发生在 0.3% 的样本上，但"半径 + 高度为负"会让几何直接翻到球心另一侧，
     * 所以这里是无条件的硬上界，而不是靠概率。
     *
     * @param meters 未夹紧的高度（米）
     */
    private fun clampToAmplitude(meters: Double): Double =
        if (!meters.isFinite()) 0.0 else meters.coerceIn(-amplitudeM, amplitudeM)

    /**
     * 把"纹素地距"换成 [SurfaceTerrain] 的采样足迹。
     *
     * @param texelGroundM 一个纹素覆盖的地表米数；`≤ 0` 或非有限时按最细几何足迹处理
     */
    private fun footprintOf(texelGroundM: Double): Double =
        if (texelGroundM <= 0.0 || !texelGroundM.isFinite()) GEOMETRY_FOOTPRINT_M else texelGroundM

    /**
     * 最细的**几何**波长（米）：频带表里第一条会在 [GEOMETRY_FOOTPRINT_M] 下参与的波长。
     *
     * 迁入的表以绝对米定义（1.8 m 是最后一条真正参与几何的频带，0.42 m 及以下
     * 在 1 m 足迹下权重已为 0）。按天体半径缩放**没有意义**——1.8 m 在任何天体上都是 1.8 m。
     */
    private fun finestGeometryWavelengthM(): Double = FINEST_GEOMETRY_WAVELENGTH_M

    companion object {
        /**
         * 几何 / 碰撞的固定采样足迹（米）。
         *
         * **不能改成随 LOD 变化的值**：这是 [TerrainHeightField] "高度是位置纯函数"的实现方式。
         * 取 1.0 m：`1.8 m` 频带权重 0.5、`5.5 m` 及以上全开；`0.42 m` 及以下不参与几何
         * （它们的振幅是厘米级，只在贴地画色时才需要）。
         */
        const val GEOMETRY_FOOTPRINT_M = 1.0

        /**
         * 大尺度（T1 球面代理）的采样足迹（米）。
         *
         * 30 km ≈ 地球 0.27°：代理球一个顶点覆盖约 4.3°，所以这个足迹足以把
         * "大洲轮廓"以外的所有频带压掉（实测：陆地占比与全频带在同一档）。
         */
        const val CONTINENT_FOOTPRINT_M = 30_000.0

        /** 几何足迹里参与的最细频带波长（米），见 `finestGeometryWavelengthM`。 */
        const val FINEST_GEOMETRY_WAVELENGTH_M = 1.8

        /** 细节满权重比：`texel ≤ 最细波长 / 8` 时细节全开（Nyquist 的 4 倍，混叠可忽略）。 */
        const val DETAIL_FULL_RATIO = 8.0

        /** 细节归零比：`texel ≥ 最细波长 × 1.2` 时细节全关（多留 20% 余量压平"半纹素一个山包"）。 */
        const val DETAIL_FADE_RATIO = 1.2

        /**
         * 振幅上界（相对半径）：**0.004 R**（§5.2）。
         *
         * 再大远端几何与地平距就对不上了：地平线会把"山"藏到球面之下，
         * 而碰撞仍在同一高度函数上采样 —— 表现是"翻过一座不存在的山"。
         */
        const val AMPLITUDE_RADIUS_LIMIT = 0.004

        /**
         * 岩质天体的基准振幅（米）。
         *
         * 取 6,000 m：地球最高点 8.8 km、平均起伏 2–4 km，6 km 在"看起来像行星"这一档里居中
         * （§5.2 的"岩质 2–8 km"）。它会再被 [AMPLITUDE_RADIUS_LIMIT] 压一次，
         * 所以小天体上会自动变小。
         */
        const val BASE_AMPLITUDE_M = 6_000.0

        /**
         * 卫星的基准振幅（米）。
         *
         * 取 3,000 m：`landing-and-terrain.md` §5.2 的卫星口径是 **0.5–3 km**（比岩质行星低一档）。
         * 它同样会被 [AMPLITUDE_RADIUS_LIMIT] 压一次：月球（1,737 km）落在 6.9 km 上限内，
         * 所以实际振幅就是 3 km；火卫一那样的 11 km 小天体会被压到 44 m。
         *
         * **必须与 T2 着色器的振幅是同一个数**（`PlanetSurfaceView.painter` 的同名参数），
         * 否则"画出来的山"与"撞停判定用的山"不是同一座。
         */
        const val MOON_BASE_AMPLITUDE_M = 3_000.0

        /**
         * 平坦伪高度场的**占位振幅**（米）。
         *
         * 平坦场（[flat]）的实际高度恒 0，这个值只用来满足构造器的 `amplitudeM > 0`
         * 断言（振幅参与夹紧与带限，取 0 会让 `require` 失败）。
         * **不要拿它做任何几何推算**：平坦场的高度不经过振幅乘法。
         */
        const val FLAT_PSEUDO_AMPLITUDE_M = 1.0

        /** 差分步长下限（米）：低于它时双精度差分会被舍入误差淹没。 */
        private const val MIN_SAMPLE_STEP_M = 0.05

        /** 法线差分的步长 = 足迹 × 1.5（与 [SurfaceTerrain.normal] 同一条经验值）。 */
        private const val NORMAL_STEP_FOOTPRINT_RATIO = 1.5

        /** 判极点阈值：`|cross(北极, 径向)|²` 小于它就认为已对齐极点。 */
        private const val POLE_EPSILON = 1e-12

        /**
         * 归一化判零阈值：与 `DoubleVec3.normalized()` 里的 `NORMALIZE_EPSILON` **必须是同一个数**。
         */
        private const val ZERO_LENGTH_EPSILON = 1e-12

        /**
         * 无半径信息时的带限半径（米）：地球半径。
         *
         * 只有单测或旧调用方手工构造高度场时会走到它（迁入后门槛与半径无关，
         * 保留它是为了不改调用方签名与日志里的字段）。
         */
        const val DEFAULT_BAND_LIMIT_RADIUS_M = BodyScale.EARTH_RADIUS_M

        /**
         * 按天体尺度构造高度场，并**强制**振幅上界（§5.2），同时把真实半径交给带限门槛。
         *
         * ## 振幅的取法（加途径之后）
         *
         * | 途径 | 振幅 | 理由 |
         * | --- | --- | --- |
         * | 程序化（默认） | `baseAmplitudeM`（岩质 6 km / 卫星 3 km） | 设计口径 §5.2 |
         * | 声明了 [TerrainRelief.preferredAmplitudeM] 的途径（真实高程） | 途径自己说了算 | 珠峰 8.8 km、马里亚纳 −10.9 km，6 km 装不下 |
         *
         * 两条都会被 [AMPLITUDE_RADIUS_LIMIT]（`0.004 R`）再压一次：小天体上真实振幅也会被压小，
         * 这不是缺陷 —— "半径 + 高度为负"会让几何翻到球心另一侧。
         *
         * @param body 天体尺度（取 `seed`、`radiusM`、`climate.hasLiquidWater`）
         * @param baseAmplitudeM 岩质基准振幅（米），默认 [BASE_AMPLITUDE_M]；
         *   **途径声明了自己的振幅时它被忽略**
         * @param relief 起伏来源（生成途径），默认程序化（行为与抽取前一致）
         */
        fun forBody(
            body: BodyScale,
            baseAmplitudeM: Double = BASE_AMPLITUDE_M,
            relief: TerrainRelief = ProceduralTerrainRelief(body.seed),
        ): TerrainHeightField {
            val limit = body.radiusM * AMPLITUDE_RADIUS_LIMIT
            val requested = relief.preferredAmplitudeM ?: baseAmplitudeM
            return TerrainHeightField(
                bodySeed = body.seed,
                amplitudeM = minOf(requested, limit),
                bandLimitRadiusM = body.radiusM,
                relief = relief,
                // 基准不跟着 preferred 走：混合途径的上限是 DEM 的 11.5 km，
                // 但其中程序化成员仍要按 6 km 换米（见类注释与 TerrainRelief.heightMetersAt）。
                baseAmplitudeM = minOf(baseAmplitudeM, limit),
                // 海面判据只在这里取：`BodyScale.climate` 是"这颗星有没有液态水"的唯一来源，
                // 与 T3 片元的 `hasLiquidWater` 端口同源（都来自 `climate.hasLiquidWater`），
                // 两处若各判一次，"船停在水上、水面分支却不画"就会重现 BUG-0142 那类分裂。
                hasLiquidWater = body.climate.hasLiquidWater,
            )
        }

        /**
         * **平坦伪高度场**：非岩质天体（气巨 / 冰巨 / 恒星 / 黑洞）的接触面。
         *
         * ## 语义（`landing-and-terrain.md` §11 #10 / #22，2026-11-21 拍板）
         *
         * 所有方向 `heightM == contactHeightM == 0` ⇒
         * `离地 = |船位 − 中心| − surfaceRadiusM`，落点判定恒 `READY`
         * （倾角 0°、起伏 0 m）。接触面由调用方给的 [surfaceRadiusM] 决定：
         * 气巨 / 冰巨 = 云顶（`LandingVisualProfile.surfaceRadiusM`，参考壳 × 1.02）、
         * 恒星 = 光球、黑洞 = 阴影球。
         *
         * ## 只给碰撞与判定
         *
         * 画面走 T2（条带 / 光球 / 吸积盘）；T3 的入口（`advanceTerrainBand`）对非岩质
         * 直接退回 T2，不会用这个场建地形网格。
         *
         * @param bodySeed 天体种子（只进日志与缓存键，不参与任何高度计算）
         * @param surfaceRadiusM 最低带半径（米，必须为正）；见 `LandingVisualProfile.surfaceRadiusM`
         */
        fun flat(bodySeed: Long, surfaceRadiusM: Double): TerrainHeightField =
            TerrainHeightField(
                bodySeed = bodySeed,
                amplitudeM = FLAT_PSEUDO_AMPLITUDE_M,
                bandLimitRadiusM = surfaceRadiusM,
                relief = FlatTerrainRelief,
                baseAmplitudeM = FLAT_PSEUDO_AMPLITUDE_M,
                hasLiquidWater = false,
            )
    }
}

