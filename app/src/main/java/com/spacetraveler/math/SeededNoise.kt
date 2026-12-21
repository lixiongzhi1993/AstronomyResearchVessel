package com.spacetraveler.math

import kotlin.math.abs

/**
 * 确定性随机与三维值噪声（**零依赖、纯函数、可复现**）。
 *
 * ## 为什么自己写
 *
 * 1. `algorithm-provenance.mdc` 要求生成算法来源可追溯：三维值噪声 + fBm 是公开的标准做法
 * （Perlin 1985 提出梯度噪声，值噪声是它的无梯度简化版，Ken Perlin 的
 * <https://mrl.cs.nyu.edu/~perlin/noise/> 与 Musgrave 的 fBm 描述均属公有知识），
 * 本实现自写、未移植任何第三方代码，因此无许可负担。
 * 2. 只需要"同一种子给出同一地形"这一条性质，不需要库的其它能力；
 * 引入依赖会让 JVM 单测与真机跑出两套浮点行为（`research-before-decide.mdc` 的算法来源一栏）。
 *
 * ## 为什么用 `Double` 采样
 *
 * 采样输入是**天体坐标系的单位方向**。地球半径 6,371 km 上，1 ulp 的单精度约 0.76 m
 * —— 高度场若用单精度采样，地面会出现 1 m 级的台阶（`landing-and-terrain.md` §5.2）。
 *
 * ## 性能
 *
 * 一块 625 顶点 × 5 octave × 8 个格点 = 25,000 次哈希，JVM 上 1 ms 级；
 * 这是 S3 的预算项 V6，属于"必须实测"的数字，不在此处估。
 */
object SeededNoise {

    /** 2⁻⁵³：把 53 位无符号整数映射到 [0,1) 的除数。 */
    private const val INVERSE_TWO_POW_53 = 1.0 / 9007199254740992.0

    /**
     * 每个 octave 的种子偏移量。
     *
     * 取黄金分割比的小数部分（0x9E3779B9 = 2,654,435,769）——相邻 octave 的格点值由此
     * 完全不相关，避免"低频起伏在高频里重影"。
     */
    private const val OCTAVE_SEED_STRIDE = 0x9E3779B9L

    /**
     * 三个整数轴各自的格点步长（与 [hashToUnit] 里用的一模一样）。
     *
     * 抽成常量是为了让 [value3] 用加法递推八个角点：`x0+1` 的组合值 = `x0` 的组合值
     * + 这个步长。改成别的数就必须同步改 [hashToUnit]，否则同一坐标采出两套噪声。
     */
    private val X_LATTICE_STRIDE = 0x9E3779B97F4A7C15uL.toLong()

    /** 见 [X_LATTICE_STRIDE]。 */
    private val Y_LATTICE_STRIDE = 0xC2B2AE3D27D4EB4FuL.toLong()

    /** 见 [X_LATTICE_STRIDE]。 */
    private val Z_LATTICE_STRIDE = 0x165667B19E3779F9uL.toLong()

    /**
     * splitmix64 的混淆函数（Steele / Lea / Flood 2014，公有领域算法）。
     *
     * 为什么不用 `Random(seed)`：这里要的是**任意 (seed, x, y, z) → 确定值**，
     * 而不是有状态的序列；`Random` 每次都要重建且无法按坐标取。
     */
    fun mix(value: Long): Long {
        var mixed = value
        mixed = (mixed xor (mixed ushr 30)) * -0x40a7b892e31b1a47L
        mixed = (mixed xor (mixed ushr 27)) * -0x6b2fb644ecceee15L
        return mixed xor (mixed ushr 31)
    }

    /**
     * 把整数格点映射到 [0,1)。
     *
     * @param seed 种子（由调用方提供，必须全流程一致才能复现）
     * @param x 格点整数坐标
     * @param y 格点整数坐标
     * @param z 格点整数坐标
     */
    fun hashToUnit(seed: Long, x: Int, y: Int, z: Int): Double {
        val combined =
            seed +
                x.toLong() * X_LATTICE_STRIDE +
                y.toLong() * Y_LATTICE_STRIDE +
                z.toLong() * Z_LATTICE_STRIDE
        return unitOfCombined(combined)
    }

    /**
     * 已经算好"格点组合值"的哈希 → `[0,1)`。
     *
     * 从 [hashToUnit] 拆出来是为了让 [value3] 的八个角点**共享一次坐标乘法**：
     * 组合值对 `x/y/z` 都是线性的，所以 `x0` 的乘积只算一次，`x0+1` 就是加上
     * 同一个常量（`Long` 加法按 2⁶⁴ 回绕，与直接乘的结果逐位相同）。
     */
    private fun unitOfCombined(combined: Long): Double {
        val bits = mix(combined)
        // 取高 53 位：低位在 splitmix 里质量最差
        return (bits ushr 11).toDouble() * INVERSE_TWO_POW_53
    }

    /** 整数格点上的值噪声基元，范围 [−1,1]。 */
    fun latticeValue(seed: Long, x: Int, y: Int, z: Int): Double =
        hashToUnit(seed, x, y, z) * 2.0 - 1.0

    /**
     * 三维值噪声：对 8 个格点做三线性插值，插值曲线用 smoothstep（一阶导连续）。
     *
     * 不用线性插值是因为线性插值会在格点边界留下可见的"棱"。
     *
     * @return 范围 [−1,1]
     */
    fun value3(seed: Long, x: Double, y: Double, z: Double): Double {
        val x0 = kotlin.math.floor(x).toInt()
        val y0 = kotlin.math.floor(y).toInt()
        val z0 = kotlin.math.floor(z).toInt()
        val fx = smoothstep(x - x0)
        val fy = smoothstep(y - y0)
        val fz = smoothstep(z - z0)

        // 八个角点共享坐标乘法：组合值 = seed + x0·Cx + y0·Cy + z0·Cz 是线性的，
        // 所以 x0+1 的角点只需 +Cx。结果与逐点调用 hashToUnit 逐位相同
        // （单测 `value3 与 hashToUnit 组合式逐位相同` 锁住），
        // 但每个角点省掉 3 次长整数乘法 —— 1024² 圆面贴图的热循环靠这一条才降到可接受。
        val base = seed + x0.toLong() * X_LATTICE_STRIDE + y0.toLong() * Y_LATTICE_STRIDE +
            z0.toLong() * Z_LATTICE_STRIDE
        val nextX = base + X_LATTICE_STRIDE
        val nextY = base + Y_LATTICE_STRIDE
        val nextXY = nextX + Y_LATTICE_STRIDE
        val nextZ = base + Z_LATTICE_STRIDE
        val nextXZ = nextX + Z_LATTICE_STRIDE
        val nextYZ = nextY + Z_LATTICE_STRIDE
        val nextXYZ = nextXY + Z_LATTICE_STRIDE

        val c000 = unitOfCombined(base) * 2.0 - 1.0
        val c100 = unitOfCombined(nextX) * 2.0 - 1.0
        val c010 = unitOfCombined(nextY) * 2.0 - 1.0
        val c110 = unitOfCombined(nextXY) * 2.0 - 1.0
        val c001 = unitOfCombined(nextZ) * 2.0 - 1.0
        val c101 = unitOfCombined(nextXZ) * 2.0 - 1.0
        val c011 = unitOfCombined(nextYZ) * 2.0 - 1.0
        val c111 = unitOfCombined(nextXYZ) * 2.0 - 1.0

        val bottom = lerp(lerp(c000, c100, fx), lerp(c010, c110, fx), fy)
        val top = lerp(lerp(c001, c101, fx), lerp(c011, c111, fx), fy)
        return lerp(bottom, top, fz)
    }

    /**
     * 分形叠加（fBm）：每层频率 ×2、振幅 ×0.5。
     *
     * @param direction **单位**方向（体固定坐标系）
     * @param frequency 基础频率，单位是"每弧度多少个特征"。特征尺度 ≈ 1/frequency 弧度
     * @param octaves 叠加层数；本项目用 4 层（`landing-and-terrain.md` §5.2）
     * @return 范围 [−1,1]（已按权重归一化，不随 octaves 变化）
     */
    fun fbm(seed: Long, direction: DoubleVec3, frequency: Double, octaves: Int): Double =
        fbm(seed, direction.x, direction.y, direction.z, frequency, octaves)

    /**
     * [fbm] 的**标量版本**：直接收三个分量，热循环里不再建 `DoubleVec3`。
     *
     * 与向量版是**同一个表达式**（向量版就是转发到这里），所以两者逐位相同。
     *
     * @param x 单位方向 X 分量
     * @param y 单位方向 Y 分量
     * @param z 单位方向 Z 分量
     * @param frequency 基础频率（每弧度多少个特征）
     * @param octaves 叠加层数
     * @return 范围 [−1,1]
     */
    fun fbm(seed: Long, x: Double, y: Double, z: Double, frequency: Double, octaves: Int): Double {
        require(octaves >= 1) { "octaves 必须 ≥ 1，收到 $octaves" }
        var sum = 0.0
        var weightSum = 0.0
        var currentFrequency = frequency
        var weight = 1.0
        for (octave in 0 until octaves) {
            val sample =
                value3(
                    seed + octave * OCTAVE_SEED_STRIDE,
                    x * currentFrequency,
                    y * currentFrequency,
                    z * currentFrequency,
                )
            sum += sample * weight
            weightSum += weight
            currentFrequency *= 2.0
            weight *= 0.5
        }
        return sum / weightSum
    }

    /**
     * 脊状噪声（ridged）：`(1 − |v|)²` 叠加，用来造山脊线而不是圆丘。
     *
     * 平方是为了让脊变窄、谷变宽——山脊在视觉上是一条线，未平方时每个格点都鼓成圆包。
     *
     * @return 范围 [0,1]，0 = 谷底，1 = 脊顶
     */
    fun ridged(seed: Long, direction: DoubleVec3, frequency: Double, octaves: Int): Double =
        ridged(seed, direction.x, direction.y, direction.z, frequency, octaves)

    /**
     * [ridged] 的**标量版本**（与向量版同一个表达式）。
     *
     * @param x 单位方向 X 分量
     * @param y 单位方向 Y 分量
     * @param z 单位方向 Z 分量
     * @param frequency 基础频率（每弧度多少个特征）
     * @param octaves 叠加层数
     * @return 范围 [0,1]，0 = 谷底，1 = 脊顶
     */
    fun ridged(seed: Long, x: Double, y: Double, z: Double, frequency: Double, octaves: Int): Double {
        require(octaves >= 1) { "octaves 必须 ≥ 1，收到 $octaves" }
        var sum = 0.0
        var weightSum = 0.0
        var currentFrequency = frequency
        var weight = 1.0
        for (octave in 0 until octaves) {
            val sample =
                value3(
                    seed + octave * OCTAVE_SEED_STRIDE,
                    x * currentFrequency,
                    y * currentFrequency,
                    z * currentFrequency,
                )
            val ridge = 1.0 - abs(sample)
            sum += ridge * ridge * weight
            weightSum += weight
            currentFrequency *= 2.0
            weight *= 0.5
        }
        return sum / weightSum
    }

    /**
     * **带限 fBm**：每层等权，但按"这层的特征在本帧跨几个纹素"连续淡出。
     *
     * ## 为什么不能用 [fbm] 做近景细节
     *
     * [fbm] 的振幅是 `1/2^k`：第 10 层只有第 0 层振幅的 1/512。近景（纹素 80 m、
     * 视野 12 km）时，只有高层频率在视野里有变化，而它们的振幅已经小到 8 位色深看不出来。
     * 离线预览实录：木星云层贴到 20 km 高时 RGB 范围 **200..201（1 级差）**，画面一片平涂。
     *
     * 这里换成"**分辨到的每一层等权**"：只要某层的特征跨过 [FULL_DETAIL_TEXELS_PER_FEATURE]
     * 个纹素，它对结果的贡献就与最粗层一样大。于是任何高度下画面里都有"几十个纹素大小"的结构。
     *
     * ## 为什么按能量（√Σw²）而不是按振幅（Σw）归一化
     *
     * 按 `Σw` 平均是把 N 层当成同一份信号的分解，于是**每层只占 1/N**：10 层时最细那层
     * 的贡献只剩 10%，一到近景就又被 8 位色深吃掉了。改成 `√Σw²`（各层近似独立、
     * 方差相加）后，合成信号的**标准差与单层相同**，近景里"能变的那几层"拿到的对比度
     * 与远景一致。代价是最坏情况（10 层同号）可到 ±√N，所以调用方要么夹到合法区间、
     * 要么用它乘一个远小于 1 的幅度（本项目都是后者）。
     *
     * ## 为什么不会"游动"
     *
     * 每层的频率与种子都不随帧变化（只有它的权重变），权重按 smoothstep 连续过渡，
     * 所以降高度时新增的是"逐渐淡入的更细一层"，粗层一个像素都不动。
     *
     * 依据：Cook & DeRose, *Wavelet Noise*（SIGGRAPH 2005）—— 只保留能被采样率表达的频带。
     *
     * @param seed 种子
     * @param direction **单位**方向（体固定坐标系）
     * @param frequency 第 0 层的角频率（每弧度多少个特征）
     * @param octaves 最多叠几层
     * @param texelsPerFeature 第 `k` 层的特征在本帧跨几个纹素；`≤ 1` 视为不可分辨（权重 0），
     *   `≥ [FULL_DETAIL_TEXELS_PER_FEATURE]` 视为完全可分辨（权重 1）
     * @return 典型范围 `[−1,1]`（标准差与单层一致），最坏 `±√N`；
     *   没有任何层可分辨时返回 0
     */
    fun bandLimitedFbm(
        seed: Long,
        direction: DoubleVec3,
        frequency: Double,
        octaves: Int,
        texelsPerFeature: (octave: Int) -> Double,
    ): Double {
        require(octaves >= 1) { "octaves 必须 ≥ 1，收到 $octaves" }
        var sum = 0.0
        var squaredWeightSum = 0.0
        var currentFrequency = frequency
        for (octave in 0 until octaves) {
            val weight = resolutionWeight(texelsPerFeature(octave))
            if (weight > 0.0) {
                sum +=
                    value3(
                        seed + octave * OCTAVE_SEED_STRIDE,
                        direction.x * currentFrequency,
                        direction.y * currentFrequency,
                        direction.z * currentFrequency,
                    ) * weight
                squaredWeightSum += weight * weight
            }
            currentFrequency *= 2.0
        }
        // 这里不用 Σw² 开方后的平滑版本：要的就是"有效层数"的能量归一。
        return if (squaredWeightSum <= 0.0) 0.0 else sum / kotlin.math.sqrt(squaredWeightSum)
    }

    /**
     * [bandLimitedFbm] 的**标量版本**，权重按"特征宽度 / 纹素地距"闭式给出。
     *
     * ## 为什么需要它
     *
     * 热循环里每像素调一次带 lambda 的重载，就要建一个捕获 `texelGroundM` 的闭包对象；
     * 7,552 个纹素就是 7,552 个闭包（模拟器实测每帧 GC 12 MB，见 `MutableLinearRgb`）。
     * 本项目的两个调用点（地表微观纹理、气巨云层）用的权重恰好都是同一个闭式：
     * 第 k 层特征宽度 = `baseFeatureMeters / 2^k`，可分辨度 = 该宽度 / 纹素地距。
     * 所以这里把闭式写进函数体，调用方不再传 lambda。
     *
     * 与 lambda 版**必须给出同一位数**（单测 `SeededNoiseScalarTest` 锁住）。
     *
     * @param x 单位方向 X 分量
     * @param y 单位方向 Y 分量
     * @param z 单位方向 Z 分量
     * @param frequency 第 0 层的角频率（每弧度多少个特征）
     * @param octaves 最多叠几层
     * @param baseFeatureMeters 第 0 层的特征**宽度**（米）
     * @param texelGroundM 一个纹素覆盖的地表米数
     * @return 典型范围 `[−1,1]`，最坏 `±√N`；没有任何层可分辨时返回 0
     */
    fun bandLimitedFbm(
        seed: Long,
        x: Double,
        y: Double,
        z: Double,
        frequency: Double,
        octaves: Int,
        baseFeatureMeters: Double,
        texelGroundM: Double,
    ): Double {
        require(octaves >= 1) { "octaves 必须 ≥ 1，收到 $octaves" }
        var sum = 0.0
        var squaredWeightSum = 0.0
        var currentFrequency = frequency
        var currentFeatureM = baseFeatureMeters
        for (octave in 0 until octaves) {
            val weight = resolutionWeight(currentFeatureM / texelGroundM)
            if (weight > 0.0) {
                sum +=
                    value3(
                        seed + octave * OCTAVE_SEED_STRIDE,
                        x * currentFrequency,
                        y * currentFrequency,
                        z * currentFrequency,
                    ) * weight
                squaredWeightSum += weight * weight
            }
            currentFrequency *= 2.0
            currentFeatureM *= 0.5
        }
        return if (squaredWeightSum <= 0.0) 0.0 else sum / kotlin.math.sqrt(squaredWeightSum)
    }

    /**
     * 一层噪声的可分辨权重（0–1）。
     *
     * `≤ 1 纹素` 时为 0（Nyquist 极限以下，采到的只是随机值）；`≥ 6 纹素` 时为 1
     * （6 倍 Nyquist，混叠可以忽略）；之间用 smoothstep 连续过渡。
     *
     * @param texels 该层特征跨几个纹素
     */
    private fun resolutionWeight(texels: Double): Double {
        if (!texels.isFinite()) return 1.0
        if (texels <= 1.0) return 0.0
        if (texels >= FULL_DETAIL_TEXELS_PER_FEATURE) return 1.0
        return smoothstep((texels - 1.0) / (FULL_DETAIL_TEXELS_PER_FEATURE - 1.0))
    }

    /** smoothstep：`3t² − 2t³`，端点一阶导为 0，插值结果不会在格点处折出棱。 */
    private fun smoothstep(t: Double): Double = t * t * (3.0 - 2.0 * t)

    /** 线性插值。 */
    private fun lerp(from: Double, to: Double, fraction: Double): Double =
        from + (to - from) * fraction

    /**
     * 一层噪声"完全可分辨"的门槛（跨几个纹素）。
     *
     * 6 = 3 倍 Nyquist：噪声是低频主导的软结构，比硬边特征（需要 8 倍）可以密一点；
     * 再往下压会在斜视远处出现摩尔纹闪烁。
     */
    private const val FULL_DETAIL_TEXELS_PER_FEATURE = 6.0
}

