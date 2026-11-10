package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.MutableVec3
import com.spacetraveler.math.SeededNoise
import kotlin.math.ln

/**
 * 地表**高度函数**：`天体方向 → 相对平均球面的高度（米）`（`landing-and-terrain.md` §5.2）。
 *
 * ## 核心性质：它是位置的纯函数
 *
 * 同一方向永远返回同一高度，**与块地址、级别、缓存状态无关**。这一条换来三个东西：
 *
 * 1. 不同 LOD 的相邻块**天然对得上**（同一位置采样同一函数），不需要"父子块拼接"；
 * 2. 碰撞可以直接采样它，**与渲染网格无关** —— LOD 变化不改变碰撞结果（§7.3）；
 * 3. 卸载后重算得到同一份几何，绕一圈回来地形不会变样（§6.4）。
 *
 * 代价是 LOD 切换时轮廓会轻微跳变（采样密度变了），用裙边与淡入吃掉（§5.4）。
 *
 * ## 算法与来源（`algorithm-provenance.mdc`）
 *
 * | 成分 | 做法 | 来源 |
 * | --- | --- | --- |
 * | 大陆 / 海盆 | 三维值噪声 fBm，2 层，频率 [CONTINENT_FREQUENCY] | 自研实现（`SeededNoise`），思路属公有知识 |
 * | 基础起伏（山脉 / 丘陵） | 三维值噪声 fBm，4 层 | 自研实现（`SeededNoise`），思路属公有知识：Perlin 1985 噪声 / Musgrave fBm 描述 |
 * | 山脊线 | ridged 噪声 `(1−|v|)²`，3 层 | 同上，Musgrave "ridged multifractal" 的简化形式 |
 * | 环形凹陷（坑） | **未实现** | 只有卫星/小行星需要，等有明确需求再加（不写占位代码） |
 *
 * 参数只有下面几个常量与 `BodyScale` 的两个字段，全部在此可追溯、可复现（同种子给同一宇宙）。
 *
 * @param bodySeed 地形种子（[BodyScale.seed]）。**跨会话不变**
 * @param amplitudeM 起伏振幅（米）。必须为正，且由 [forBody] 保证 `< 0.004 × 半径`
 * @param baseFrequency 基础频率（每弧度多少个特征）。见 [BASE_FREQUENCY]
 * @param bandLimitRadiusM 带限用的天体半径（米）。只影响 [heightForTexelM] 的细节渐入门槛，
 *   不影响高度数值；由 [forBody] 传真实半径，手工构造时用 [DEFAULT_BAND_LIMIT_RADIUS_M]
 */
class TerrainHeightField(
    val bodySeed: Long,
    val amplitudeM: Double,
    val baseFrequency: Double = BASE_FREQUENCY,
    val bandLimitRadiusM: Double = DEFAULT_BAND_LIMIT_RADIUS_M,
) {
    init {
        require(amplitudeM > 0.0 && amplitudeM.isFinite()) { "振幅必须为正的有限值：$amplitudeM" }
        require(baseFrequency > 0.0 && baseFrequency.isFinite()) {
            "基础频率必须为正的有限值：$baseFrequency"
        }
        require(bandLimitRadiusM > 0.0 && bandLimitRadiusM.isFinite()) {
            "带限半径必须为正的有限值：$bandLimitRadiusM"
        }
    }

    /** 山脊噪声的种子偏移：与基础 fBm 用两个互不相关的种子，避免山脊恰好长在丘陵顶上。 */
    private val ridgeSeed: Long = SeededNoise.mix(bodySeed xor RIDGE_SEED_OFFSET)

    /** 大陆层的种子偏移：与山脉层彻底解耦，否则"山"会严格长在"大陆"边缘上，看起来像描边。 */
    private val continentSeed: Long = SeededNoise.mix(bodySeed xor CONTINENT_SEED_OFFSET)

    /**
     * 采样高度（米，相对平均球面；正 = 高于平均球面）。
     *
     * `h = amp × (0.55·continent + 0.30·detail + 0.15·(2·ridged − 1))`。
     * 三项都在 [−1,1] 内、权重和为 1，所以 `|h| ≤ amp` —— 这条上界让"离地高度"与"球面半径"
     * 的换算不会出现负半径。
     *
     * ## 为什么是三层而不是一层
     *
     * 单频带 fBm **做不出大陆**：如果只留 20 km 特征（[BASE_FREQUENCY]），从 12°–60° 张角看
     * 整颗行星是一片均匀的花斑，看不出海陆分布，S2 的"看起来像一颗球"就不成立。
     * 反过来只留大陆尺度，5 m 悬停时脚下又是一块平面。两种视角的量级差 4 个数量级，
     * 所以显式拆成"大陆 / 山脉 / 山脊"三段，各段频率与权重都在常量表里可调。
     *
     * @param up **单位**方向（天体坐标系，天心为原点）
     */
    fun heightM(up: DoubleVec3): Double {
        return continentHeightM(up) + detailHeightM(up)
    }

    /**
     * [heightM] 的**标量版本**（热循环用；与向量版同一个表达式）。
     *
     * @param x 单位方向 X 分量（天体坐标系）
     * @param y 单位方向 Y 分量
     * @param z 单位方向 Z 分量
     */
    fun heightM(x: Double, y: Double, z: Double): Double =
        continentHeightM(x, y, z) + detailHeightM(x, y, z)

    /**
     * **只含大陆层**的高度（米）：把山脉与山脊层全部去掉。
     *
     * 用途是"远景的带限版本"。球面代理（12°–60°）的顶点间距约 4.3°，
     * 比山脉层 0.18° 的特征大二十多倍 —— 直接用 [heightM] 给顶点点色，
     * 每点采到的是独立随机值，画出来是一片花斑（A 手段实录：5 点均值也救不回来，
     * 因为 5 个离散点跨 1.43° 时本身就是 5 个独立随机值）。
     *
     * 数学上这才是正确的期望值：一个 4° 见方的屏幕像素，其平均高度就是
     * `大陆层 + mean(山脉层)`，而噪声的均值为 0。
     *
     * @param up **单位**方向（天体坐标系）
     */
    fun continentHeightM(up: DoubleVec3): Double =
        amplitudeM * CONTINENT_WEIGHT *
            SeededNoise.fbm(continentSeed, up, CONTINENT_FREQUENCY, CONTINENT_OCTAVES)

    /**
     * [continentHeightM] 的**标量版本**（热循环用）。
     *
     * @param x 单位方向 X 分量（天体坐标系）
     * @param y 单位方向 Y 分量
     * @param z 单位方向 Z 分量
     */
    fun continentHeightM(x: Double, y: Double, z: Double): Double =
        amplitudeM * CONTINENT_WEIGHT *
            SeededNoise.fbm(continentSeed, x, y, z, CONTINENT_FREQUENCY, CONTINENT_OCTAVES)

    /**
     * **按采样尺度带限**的高度（米）：T2 曲壳带的逐纹素取色走这条路径。
     *
     * ## 为什么不直接调 [heightM]
     *
     * 一个纹素覆盖的地表可能是 20 m，也可能是 3 km。用固定的全层高度去采后者，
     * 相当于拿 3 km 的采样间隔去采 2.5 km 的特征 —— 结果不是"模糊的山"，
     * 而是**随机高低斑**（`SphereProxy` 踩过同一条，见其类注释里的 5 点均值实录）。
     *
     * 所以这里把细节层（基础 + 山脊）按 [detailWeightForTexel] 连续加权：
     * `h = 大陆层 + w × (基础/山脊层)`。`w = 1` 时与 [heightM] **逐位相同**（同一表达式），
     * 所以 T2 与 T3 的衔接不会出现系统性色差。
     *
     * @param up **单位**方向（天体坐标系）
     * @param texelGroundM 该纹素覆盖的地表米数（≤ 0 或非有限时按"最细"处理）
     */
    fun heightForTexelM(up: DoubleVec3, texelGroundM: Double): Double {
        val weight = detailWeightForTexel(texelGroundM)
        if (weight <= 0.0) return continentHeightM(up)
        return continentHeightM(up) + detailHeightM(up) * weight
    }

    /**
     * [heightForTexelM] 的**标量版本**（热循环用）。
     *
     * @param x 单位方向 X 分量（天体坐标系）
     * @param y 单位方向 Y 分量
     * @param z 单位方向 Z 分量
     * @param texelGroundM 该纹素覆盖的地表米数
     */
    fun heightForTexelM(x: Double, y: Double, z: Double, texelGroundM: Double): Double {
        val weight = detailWeightForTexel(texelGroundM)
        if (weight <= 0.0) return continentHeightM(x, y, z)
        return continentHeightM(x, y, z) + detailHeightM(x, y, z) * weight
    }

    /**
     * 细节层的权重（0 = 只留大陆层，1 = 全部层）。
     *
     * 门槛按**天体半径**缩放：最细特征波长（米）= `半径 / FINEST_FEATURE_FREQUENCY`
     * （地球约 2.5 km；频率是"每弧度"，所以小天体的特征按比例变短）。
     *
     * - `texel ≤ 最细特征 / 8` → 1（8 个纹素跨一个特征，几乎不会混叠）
     * - `texel ≥ 最细特征 × 1.2` → 0（已经比特征还稀，采到的是随机值）
     * - 之间按**对数**平滑过渡：人眼对"细节渐入"的感知是对数的，线性过渡会在后半段突然变糊
     *
     * @param texelGroundM 一个纹素覆盖的地表米数
     */
    fun detailWeightForTexel(texelGroundM: Double): Double {
        if (texelGroundM <= 0.0 || !texelGroundM.isFinite()) return 1.0
        val finestFeatureM = (bandLimitRadiusM / FINEST_FEATURE_FREQUENCY).coerceAtLeast(1.0)
        val fullDetailM = (finestFeatureM / DETAIL_FULL_RATIO).coerceAtLeast(1e-6)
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
     * 用解析差分算，**不依赖网格**：所以网格再粗、LOD 再低，光照方向也不会跟着抖（§5.5）。
     * 推导：`P(x,y) = dir(x,y)·(R+h)`，在切平面局部坐标下
     * `∂P/∂x ≈ t₁ + h_x·n`、`∂P/∂y ≈ t₂ + h_y·n`，两者叉积即 `n − h_x·t₁ − h_y·t₂`。
     *
     * @param up **单位**方向（天体坐标系）
     * @param radiusM 天体半径（米）。只用于把"米"的差分步长换算成角度
     */
    fun normalAt(up: DoubleVec3, radiusM: Double): DoubleVec3 {
        val radial = up.normalized()
        val east = tangentEast(radial)
        val north = DoubleVec3.cross(radial, east)
        val stepM = sampleStepM(radiusM)
        // 米 → 弧度：沿切向走 stepM 米相当于把方向向量偏转 stepM/R 弧度
        val angularStep = stepM / radiusM
        val plusEast = (radial + east * angularStep).normalized()
        val minusEast = (radial - east * angularStep).normalized()
        val plusNorth = (radial + north * angularStep).normalized()
        val minusNorth = (radial - north * angularStep).normalized()

        // 中心差分：单侧差分在起伏剧烈处会系统性偏一个方向（网格会整体"打光不一致"）
        val slopeEast = (heightM(plusEast) - heightM(minusEast)) / (2.0 * stepM)
        val slopeNorth = (heightM(plusNorth) - heightM(minusNorth)) / (2.0 * stepM)
        return (radial - east * slopeEast - north * slopeNorth).normalized()
    }

    /**
     * [normalAt] 的**零分配版本**：输入输出全是标量 / 复用容器。
     *
     * 数学与 [normalAt] 逐位相同（同一个中心差分、同一个归一化），只是不再建中间向量 ——
     * T2 曲壳带每帧 7,552 个纹素，原先每纹素这里要建近 20 个 `DoubleVec3`。
     *
     * @param x 采样方向的 X 分量（天体坐标系，不要求单位长度）
     * @param y 采样方向的 Y 分量
     * @param z 采样方向的 Z 分量
     * @param radiusM 天体半径（米），用于把差分步长换算成角度
     * @param out 写入单位法线（**复用容器**，调用方自备）
     */
    fun normalAtInto(x: Double, y: Double, z: Double, radiusM: Double, out: MutableVec3) {
        val radialLength = kotlin.math.sqrt(x * x + y * y + z * z)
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
        val eastLength = kotlin.math.sqrt(eastLengthSquared)
        eastX /= eastLength
        eastY /= eastLength
        eastZ /= eastLength

        // north = cross(radial, east)
        val northX = radialY * eastZ - radialZ * eastY
        val northY = radialZ * eastX - radialX * eastZ
        val northZ = radialX * eastY - radialY * eastX

        val stepM = sampleStepM(radiusM)
        val angularStep = stepM / radiusM

        val slopeEast =
            (heightAtOffset(radialX, radialY, radialZ, eastX, eastY, eastZ, angularStep) -
                heightAtOffset(radialX, radialY, radialZ, -eastX, -eastY, -eastZ, angularStep)) /
                (2.0 * stepM)
        val slopeNorth =
            (heightAtOffset(radialX, radialY, radialZ, northX, northY, northZ, angularStep) -
                heightAtOffset(radialX, radialY, radialZ, -northX, -northY, -northZ, angularStep)) /
                (2.0 * stepM)

        val resultX = radialX - eastX * slopeEast - northX * slopeNorth
        val resultY = radialY - eastY * slopeEast - northY * slopeNorth
        val resultZ = radialZ - eastZ * slopeEast - northZ * slopeNorth
        val resultLength = kotlin.math.sqrt(resultX * resultX + resultY * resultY + resultZ * resultZ)
        if (resultLength < ZERO_LENGTH_EPSILON) {
            out.set(0.0, 0.0, 0.0)
        } else {
            out.set(resultX / resultLength, resultY / resultLength, resultZ / resultLength)
        }
    }

    /**
     * 沿切向方向走 [angularStep] 弧度后的**归一化方向**上的高度（米）。
     *
     * 等价于 `heightM((radial + tangent × angularStep).normalized())`，只是不建向量。
     *
     * @param radialX/Y/Z 单位径向
     * @param tangentX/Y/Z 单位切向（符号任意：传负向量就是另一侧）
     * @param angularStep 角步长（弧度）
     */
    private fun heightAtOffset(
        radialX: Double,
        radialY: Double,
        radialZ: Double,
        tangentX: Double,
        tangentY: Double,
        tangentZ: Double,
        angularStep: Double,
    ): Double {
        val vx = radialX + tangentX * angularStep
        val vy = radialY + tangentY * angularStep
        val vz = radialZ + tangentZ * angularStep
        val length = kotlin.math.sqrt(vx * vx + vy * vy + vz * vz)
        if (length < ZERO_LENGTH_EPSILON) return heightM(0.0, 0.0, 0.0)
        return heightM(vx / length, vy / length, vz / length)
    }

    /**
     * 细节层（基础 fBm + 山脊）的高度贡献（米），不含大陆层。
     *
     * 拆出来是为了让 [heightM] 与 [heightForTexelM] 共用同一表达式：
     * `w = 1` 时两者必须逐位相同，否则 T2/T3 衔接会出现系统性色差。
     *
     * @param up **单位**方向（天体坐标系）
     */
    private fun detailHeightM(up: DoubleVec3): Double {
        val detail = SeededNoise.fbm(bodySeed, up, baseFrequency, BASE_OCTAVES)
        val ridge = SeededNoise.ridged(ridgeSeed, up, baseFrequency * RIDGE_FREQUENCY_SCALE, RIDGE_OCTAVES)
        // ridged ∈ [0,1]，映射到 [−1,1] 再按权重混合，保证三项同量纲
        return amplitudeM * (BASE_WEIGHT * detail + RIDGE_WEIGHT * (ridge * 2.0 - 1.0))
    }

    /**
     * [detailHeightM] 的**标量版本**（热循环用）。
     *
     * @param x 单位方向 X 分量（天体坐标系）
     * @param y 单位方向 Y 分量
     * @param z 单位方向 Z 分量
     */
    private fun detailHeightM(x: Double, y: Double, z: Double): Double {
        val detail = SeededNoise.fbm(bodySeed, x, y, z, baseFrequency, BASE_OCTAVES)
        val ridge =
            SeededNoise.ridged(ridgeSeed, x, y, z, baseFrequency * RIDGE_FREQUENCY_SCALE, RIDGE_OCTAVES)
        return amplitudeM * (BASE_WEIGHT * detail + RIDGE_WEIGHT * (ridge * 2.0 - 1.0))
    }

    /**
     * 采样点的切向"东"方向（单位向量，天体坐标系）。
     *
     * 极点附近 `cross(北极, 径向)` 退化成零向量 —— 此时换用 +X 作参考轴，
     * 否则法线会变成零向量、整片极区变黑。
     */
    private fun tangentEast(radial: DoubleVec3): DoubleVec3 {
        val reference = DoubleVec3.NORTH_POLE
        val candidate = DoubleVec3.cross(reference, radial)
        return if (candidate.lengthSquared() < POLE_EPSILON) {
            DoubleVec3.cross(DoubleVec3.AXIS_X, radial).normalized()
        } else {
            candidate.normalized()
        }
    }

    /**
     * 差分步长（米）：**最细**特征尺度的 1/64。
     *
     * 太大会把小山脊抹平，太小会落进噪声的高频抖动里（法线花掉）。
     * 必须按最细频率（而不是基础频率）算 —— 基础频率那一层是 20 km 的特征，
     * 用它算步长会把 39 m 的局部坡度整个跳过去，光照看起来像"没有细节的球"。
     */
    private fun sampleStepM(radiusM: Double): Double =
        (radiusM / FINEST_FEATURE_FREQUENCY / 64.0).coerceAtLeast(MIN_SAMPLE_STEP_M)

    companion object {

        /**
         * 基础（山脉 / 丘陵）频率：每弧度多少个特征。
         *
         * 取 318 ⇒ 特征波长 ≈ 1/318 弧度：地球（6,371 km）上约 **20 km**，
         * 0.4 R⊕ 的小天体上约 **8 km**。频率**不随半径变化**，这样"同一张级别表所有天体成立"
         * （§5.3）在高度场上也成立：小行星不是被拉平的同一个地球。
         */
        const val BASE_FREQUENCY = 318.0

        /**
         * 大陆频率：每弧度多少个特征。
         *
         * 取 3.0 ⇒ 最粗波长 ≈ 1/3 弧度 = **19°**（地球上约 2,110 km），第二层 9.6°（1,070 km）。
         * 这个量级决定"从 12°–60° 张角看过去有没有海陆轮廓"：
         * 代理球的顶点间距约 4.3°（`SphereProxy`），在这个频率下每个大陆波还有 2–4 个顶点，
         * 勉强不混叠；再高就会变成花斑。
         */
        const val CONTINENT_FREQUENCY = 3.0

        /** 大陆层 octaves。只要两层：大陆只需要"形状"，细节交给下层。 */
        const val CONTINENT_OCTAVES = 2

        /** 基础 fBm 层数（§5.2 写的是 4 octaves）。 */
        const val BASE_OCTAVES = 4

        /** 山脊层数。比基础层少一层：山脊只需要轮廓，细节由基础层提供。 */
        const val RIDGE_OCTAVES = 3

        /** 基础层权重（山脉 / 丘陵）。 */
        const val BASE_WEIGHT = 0.30

        /** 山脊层权重；三档权重之和必须为 1，否则 `|h| ≤ amp` 的上界不成立。 */
        const val RIDGE_WEIGHT = 0.15

        /** 大陆层权重。取 0.55：海陆起伏是远景里最主要的信息，但不能把山脉压到看不见。 */
        const val CONTINENT_WEIGHT = 0.55

        /**
         * 最细特征频率（每弧度）：基础 fBm 的最后一层。
         *
         * 318 × 8 = 2,544，对应波长 0.0223° ≈ 地球 2.5 km。
         * 法线差分步长与带限门槛都按它算。
         */
        const val FINEST_FEATURE_FREQUENCY = BASE_FREQUENCY * 8.0

        /**
         * 细节满权重比：`texel ≤ 最细特征 / 8` 时细节全开。
         *
         * 8 个纹素跨一个波长是 Nyquist 的 4 倍，混叠可以忽略；
         * 再放宽（比如 2 倍）会在斜视远处出现摩尔纹闪烁。
         */
        const val DETAIL_FULL_RATIO = 8.0

        /**
         * 细节归零比：`texel ≥ 最细特征 × 1.2` 时细节全关。
         *
         * 1.2 而不是 1.0：恰好等于波长时采样仍会落在特征峰上，出现"半个纹素一个山包"的块状感，
         * 多留 20% 余量把这段彻底压平。
         */
        const val DETAIL_FADE_RATIO = 1.2

        /** 大陆种子偏移（任意固定常量，只需与其它两层不相关）。 */
        private const val CONTINENT_SEED_OFFSET = 0x1F123BB5L

        /** 山脊频率相对基础频率的倍数（§5.2 的 `freq×2`）。 */
        const val RIDGE_FREQUENCY_SCALE = 2.0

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

        /** 差分步长下限（米）：低于它时双精度的差分会被舍入误差淹没。 */
        private const val MIN_SAMPLE_STEP_M = 0.5

        /** 山脊种子偏移（任意固定常量，只需两套种子不相关）。 */
        private const val RIDGE_SEED_OFFSET = 0x5DEECE66DL

        /** 判极点阈值：`|cross(北极, 径向)|²` 小于它就认为已对齐极点。 */
        private const val POLE_EPSILON = 1e-12

        /**
         * 归一化判零阈值：与 `DoubleVec3.normalized()` 里的 `NORMALIZE_EPSILON` **必须是同一个数**。
         *
         * 标量版与向量版要在同样的退化输入下返回同样的零向量，否则两带衔接处会出现
         * "一边黑一边亮"的极点斑块。
         */
        private const val ZERO_LENGTH_EPSILON = 1e-12

        /**
         * 无半径信息时的带限半径（米）：地球半径。
         *
         * 只有单测或旧调用方手工构造高度场时会走到它。选地球是因为它位于本项目天体尺度区间
         * （0.4–13 R⊕）的几何中点附近，门槛不会偏到离谱。
         */
        const val DEFAULT_BAND_LIMIT_RADIUS_M = BodyScale.EARTH_RADIUS_M

        /**
         * 按天体尺度构造高度场，并**强制**振幅上界（§5.2），同时把真实半径交给带限门槛。
         *
         * @param body 天体尺度（取 `seed`、`radiusM`）
         * @param baseAmplitudeM 岩质基准振幅（米），默认 [BASE_AMPLITUDE_M]
         */
        fun forBody(body: BodyScale, baseAmplitudeM: Double = BASE_AMPLITUDE_M): TerrainHeightField {
            val limit = body.radiusM * AMPLITUDE_RADIUS_LIMIT
            return TerrainHeightField(
                bodySeed = body.seed,
                amplitudeM = minOf(baseAmplitudeM, limit),
                bandLimitRadiusM = body.radiusM,
            )
        }
    }
}
