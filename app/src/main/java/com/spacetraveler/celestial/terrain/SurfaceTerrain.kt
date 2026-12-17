// ─── 迁入来源（ADR-0021 阶段 E：地表几何替换的公式来源）────────────────────
// 原始实现：E:\pico\labs\pre_dev_celestial_lab（独立仓库，**不**并入本仓库）
//   提交：e56fa02e68c17250faf8c6378f32d4488e4d6928（2026-11-13）
//   原文件：src/main/kotlin/com/spacetraveler/predev/celestial/descent/DescentTerrain.kt
// 迁入方式：手工拷贝 + 包名与类型名改写（子项目 Vec3 → 父项目 DoubleVec3；
//   `fnv1a64` 改用父项目 `universe.fnv1a64`，两份实现逐字相同）。公式、频带表、振幅、
//   海平面推导**未改**：这些数值是子项目在 `docs/changes/2026-11-12-*` 里按实测校准过的。
// 算法来源：子项目内自研（多频带自仿射地形，Hurst 指数参考 Shepard et al. 2001，
//   doi:10.1029/2000JE001429）；按 `algorithm-provenance.mdc` 第 0–3 档，无第三方许可负担。
package com.spacetraveler.celestial.terrain

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.celestial.noise.TcHashU32
import com.spacetraveler.celestial.noise.ValueNoise3
import com.spacetraveler.math.fnv1a64
import com.spacetraveler.math.smoothstep
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** 地球平均半径（米）。本包内"绝对米"与归一化半径的换算基准。 */
const val EARTH_RADIUS_METERS: Double = 6_371_000.0

/**
 * 地表高度的一段"频带"。
 *
 * ## 为什么按频带拆开而不是一串固定八度
 *
 * 镜头要同时跨越"大陆（数千公里）"和"脚下的碎石（数米）"六个数量级。
 * 固定 octaves 的 fBm 在高处会走样、低处不够细。拆成频带后，
 * 每一带按**当前像素在地表上的投影尺寸**（[footprintMeters]）单独淡入淡出，
 * 这就是 LOD：远处自然只剩大陆尺度，近处才补出米级起伏。
 *
 * @property wavelengthMeters 该频带的主波长（米）
 * @property amplitudeMeters 振幅（米）；正负对称，山峰与盆地各占一半
 * @property octaves fBm 叠加层数
 * @property ridged true 时用脊状噪声（山脊），否则用普通 fBm
 */
private data class TerrainBand(
    val wavelengthMeters: Double,
    val amplitudeMeters: Double,
    val octaves: Int,
    val ridged: Boolean = false,
)

/**
 * 一条"只用于颜色"的噪声频带（不参与几何起伏）。
 *
 * @property wavelengthMeters 主波长（米）
 * @property octaves fBm 叠加层数
 * @property offsetX 噪声域偏移 X（让不同频带互不相关）
 * @property offsetY 噪声域偏移 Y
 * @property offsetZ 噪声域偏移 Z
 */
private data class NoiseBand(
    val wavelengthMeters: Double,
    val octaves: Int,
    val offsetX: Double = 0.0,
    val offsetY: Double = 0.0,
    val offsetZ: Double = 0.0,
)

/**
 * 多尺度地表高度场：一个**关于球面方向**的连续函数（米制，海平面 = 0）。
 *
 * ## 为什么不用子项目的 `surface/SurfaceHeightField`
 *
 * 那个场覆盖 4 km × 4 km 的平面方形（`WORLD_SIZE_METERS = 4_000`、`MAX_RELIEF_METERS = 620`）。
 * 从 14 000 km 降到 1.7 m 时，4 km 方块在 100 km 高度只占画面中心几十像素，
 * 周围补天空就会露出接缝。这里改成"以单位球方向为自变量、以绝对米为量纲"的连续函数：
 * 同一套公式在任意高度都成立，没有补丁、没有接缝。
 *
 * ## 坐标与量纲约定
 *
 * - 自变量 `direction` 是**单位球方向**（天体坐标系，Y 指向天体北极）。
 * - 返回值是**相对基准海平面的米数**，正 = 陆地，负 = 水下。
 *   渲染时换算成半径：`半径 = R + 高度米`。
 * - 噪声频率 `k = EARTH_RADIUS_METERS / wavelengthMeters`：`direction` 长度为 1，
 *   `direction * k` 在球面上恰好跨过 `2k` 个噪声格，一格 ≈ 一个波长。
 *
 * ## 确定性
 *
 * 全部来自显式 `seed`：几何段 0–11 是 [TcHashU32]（32 位，`seed` 折叠派生频带种子），
 * 高频 12–14 与颜色噪声是 [ValueNoise3]（64 位，`seed` 派生）；没有 `Random`、没有系统
 * 时间、没有 `hashCode()`。
 *
 * @param seed 显式种子（与天体外观种子相同，才能让"轨道上看到的"与"地面站着的"是同一颗星）
 * @param climateSeed 湿度 / 植被的种子（默认同 [seed]）
 * @param surfaceSeed 地表斑驳度的种子（默认同 [seed]）
 */
class SurfaceTerrain(
    val seed: Long,
    climateSeed: Long = seed,
    surfaceSeed: Long = seed,
) {

    /** 地形形状噪声（大陆 / 丘陵）。 */
    private val shapeNoise = ValueNoise3(seed)

    /** 山脊噪声（与形状噪声解耦，避免山脊严格长在丘陵顶上）。 */
    private val ridgeNoise = ValueNoise3(seed xor fnv1a64("descent:ridge"))

    /** 湿度噪声。 */
    private val moistureNoise = ValueNoise3(climateSeed xor fnv1a64("descent:moisture"))

    /** 斑驳度噪声（只影响颜色）。 */
    private val detailNoise = ValueNoise3(surfaceSeed xor fnv1a64("descent:detail"))

    /** 32 位折叠天体种子（[TcHashU32.foldBodySeed24]；几何段 0–11 的种子来源）。 */
    private val bodySeed24: Int = TcHashU32.foldBodySeed24(seed)

    /** 12 段几何频带的 32 位种子（预派生，热循环里零派生开销）。 */
    private val bandSeeds: IntArray = IntArray(TcHashU32.VERTEX_BANDS.size) { index ->
        TcHashU32.bandSeed32(bodySeed24, index)
    }

    /**
     * 地表高程（米，相对基准海平面）。
     *
     * @param direction 单位球方向（天体坐标系）
     * @param footprintMeters 当前采样点一个像素覆盖的地表尺度（米）；
     *   波长明显小于它的频带会被淡出，避免远处出现噪声墙
     */
    fun heightMeters(direction: DoubleVec3, footprintMeters: Double): Double =
        heightMeters(direction.x, direction.y, direction.z, footprintMeters)

    /**
     * [heightMeters] 的**标量版本**（热循环用；向量版委托到它，两边同一表达式）。
     *
     * 频带分成两段，噪声来源不同（R2 起的「CPU/GPU 同源」硬约束，v3 §3.3）：
     * - **几何段 0–11（2,800 km → 1.8 m）：32 位 [TcHashU32]，与 `cdlodVertex.glsl` 位对位**。
     * - 高频 12–14（0.42 m → 0.035 m）：64 位 [ValueNoise3]，只影响贴地 / 画色细节。
     *
     * @param x 单位方向 X 分量（天体坐标系，不要求单位长度以外的东西）
     * @param y 单位方向 Y 分量
     * @param z 单位方向 Z 分量
     * @param footprintMeters 该采样覆盖的地表米数
     */
    fun heightMeters(x: Double, y: Double, z: Double, footprintMeters: Double): Double {
        var height = vertexBandHeightM(x, y, z, footprintMeters)
        // BUG-0011。每个纹素都会到这里，按下标取值，避免为 SubList 分配两个迭代器。
        for (index in HIGH_BANDS.indices) {
            val band = HIGH_BANDS[index]
            val weight = bandWeight(band.wavelengthMeters, footprintMeters)
            if (weight <= 0.0) continue
            val k = EARTH_RADIUS_METERS / band.wavelengthMeters
            height += band.amplitudeMeters * weight * signedNoise(band, x * k, y * k, z * k)
        }
        // 减去基准海平面：海平面不是"高程场的平均值"，而是比它低约 0.55σ 的水位。
        // 取 0.55σ 是因为高斯分布下 P(h > 0) ≈ 29%，与地球海陆比（陆地 29%）吻合。
        return height - seaLevelMeters
    }

    /**
     * 几何段 12 段（2,800 km → 1.8 m）的加权和：**32 位 [TcHashU32]**，与 `cdlodVertex.glsl`
     * 的 `cdHeight` 位对位（CPU 碰撞与 GPU 顶点位移同源，v3 §3.3）。
     *
     * 方向分量先转成 Float32 再喂噪声（GPU 的 `dir` 也是 Float32），乘法在 Float32 里
     * 回绕，与着色器逐位一致。频率用 [TcHashU32.VertexBand.frequency]（`R/λ` 的 Float32
     * 字面量），不用这边 `R/λ` 的 Double 除——那是两种舍入，会差出亚米级高度。
     * 脊状段（band 2 / 3）走 [TcHashU32.signedRidged3]，其余走 [TcHashU32.signedNoise]，
     * 由 [TcHashU32.signedVertexNoise] 统一派发。种子用预派生的 [bandSeeds]（天体种子派生）。
     *
     * @param x 单位方向 X 分量（Double，转 Float32 后与 GPU 位对位）
     * @param y 方向 Y 分量
     * @param z 方向 Z 分量
     * @param footprintMeters 该采样覆盖的地表米数（与高频共用同一套 LOD 规则）
     */
    private fun vertexBandHeightM(x: Double, y: Double, z: Double, footprintMeters: Double): Double {
        val fx = x.toFloat()
        val fy = y.toFloat()
        val fz = z.toFloat()
        var sum = 0.0
        for (index in bandSeeds.indices) {
            val band = TcHashU32.VERTEX_BANDS[index]
            val weight = bandWeight(band.wavelengthM.toDouble(), footprintMeters)
            if (weight <= 0.0) continue
            val signed = TcHashU32.signedVertexNoise(band, bandSeeds[index], fx, fy, fz).toDouble()
            sum += band.amplitudeM.toDouble() * weight * signed
        }
        return sum
    }

    /**
     * 沿地表再走 [alongSurfaceMeters] 米时，高程最多还能升高多少米。
     *
     * 这是求交步长的安全上界（球体追踪：Hart, *Sphere Tracing*, JGT 1996）：
     * 每条频带的最坏升高取 `min(峰峰值, 坡度 × 距离)`。长波坡度很小，
     * 短波总振幅很小，两者取小，才不会把"整座大陆的高度"算进下一步。
     *
     * 振幅是 1σ。峰峰值用 ±3σ（6×振幅），坡度用正弦导数上界 `2πA/λ` 再乘 3。
     * 只统计当前足迹下还没被 LOD 淡掉的频带。
     *
     * @param alongSurfaceMeters 沿地表的水平距离（米），必须 ≥ 0
     * @param footprintMeters 与这一步求交使用的同一足迹（米）
     * @return 高程升高的上界（米）
     */
    fun heightRiseBoundMeters(alongSurfaceMeters: Double, footprintMeters: Double): Double {
        if (alongSurfaceMeters <= 0.0) return 0.0
        var rise = 0.0
        for (band in BANDS) {
            val weight = bandWeight(band.wavelengthMeters, footprintMeters)
            if (weight <= 0.0) continue
            val amplitude = band.amplitudeMeters * weight
            val peakToPeak = PEAK_SIGMAS * 2.0 * amplitude
            val slope = PEAK_SIGMAS * 2.0 * PI * amplitude / band.wavelengthMeters
            rise += min(peakToPeak, slope * alongSurfaceMeters)
        }
        return rise
    }

    /**
     * 湿度（`0–1`）：决定森林 / 草原 / 荒原的分界。
     *
     * 与高程用**不同频率**的噪声，避免"山地一定湿、盆地一定干"。
     * 三个频带（151 km / 12 km / 1.2 km）保证同一幅中景里能同时出现干坡与绿谷。
     *
     * @param direction 单位球方向
     * @param footprintMeters 像素覆盖的地表尺度（米），用于淡出高频斑块
     */
    fun moisture(direction: DoubleVec3, footprintMeters: Double): Double {
        var sum = 0.0
        var weightSum = 0.0
        var squareSum = 0.0
        for (band in MOISTURE_BANDS) {
            val weight = bandWeight(band.wavelengthMeters, footprintMeters)
            if (weight <= 0.0) continue
            val k = EARTH_RADIUS_METERS / band.wavelengthMeters
            sum += weight * moistureNoise.fbm(
                direction.x * k + band.offsetX,
                direction.y * k + band.offsetY,
                direction.z * k + band.offsetZ,
                octaves = band.octaves,
            )
            weightSum += weight
            squareSum += weight * weight
        }
        return reshape(sum, weightSum, squareSum)
    }

    /**
     * [moisture] 的**标量版本**（热循环用）。
     *
     * @param x 单位方向 X 分量
     * @param y 单位方向 Y 分量
     * @param z 单位方向 Z 分量
     * @param footprintMeters 该采样覆盖的地表米数
     */
    fun moisture(x: Double, y: Double, z: Double, footprintMeters: Double): Double {
        var sum = 0.0
        var weightSum = 0.0
        var squareSum = 0.0
        for (band in MOISTURE_BANDS) {
            val weight = bandWeight(band.wavelengthMeters, footprintMeters)
            if (weight <= 0.0) continue
            val k = EARTH_RADIUS_METERS / band.wavelengthMeters
            sum += weight * moistureNoise.fbm(
                x * k + band.offsetX,
                y * k + band.offsetY,
                z * k + band.offsetZ,
                octaves = band.octaves,
            )
            weightSum += weight
            squareSum += weight * weight
        }
        return reshape(sum, weightSum, squareSum)
    }

    /**
     * 地表斑驳度（`0–1`，0.5 为中性）。
     *
     * 高程由 [BANDS] 负责几何起伏，这里只负责**颜色**：土壤、枯草、苔藓的斑块
     * 在真实地面上比高度起伏更容易被眼睛读成"这是地面而不是一块色板"。
     * 与高程共用同一套 LOD 规则，远处（足迹大）自动淡回中性 0.5。
     *
     * @param direction 单位球方向
     * @param footprintMeters 像素覆盖的地表尺度（米）
     */
    fun detail(direction: DoubleVec3, footprintMeters: Double): Double {
        var sum = 0.0
        var weightSum = 0.0
        var squareSum = 0.0
        for (band in DETAIL_BANDS) {
            val weight = bandWeight(band.wavelengthMeters, footprintMeters)
            if (weight <= 0.0) continue
            val k = EARTH_RADIUS_METERS / band.wavelengthMeters
            sum += weight * detailNoise.fbm(
                direction.x * k + band.offsetX,
                direction.y * k + band.offsetY,
                direction.z * k + band.offsetZ,
                octaves = band.octaves,
            )
            weightSum += weight
            squareSum += weight * weight
        }
        return reshape(sum, weightSum, squareSum)
    }

    /**
     * 把"多频带加权和"整理成 `0–1` 且**跨度可用**的一个量。
     *
     * 除以 `sqrt(Σw²)` 而不是 `Σw`：各频带噪声互相独立，方差按权重平方相加；
     * 再乘 [NOISE_CONTRAST] 把单条 fBm 的 ±0.12 拉到可读的 ±0.27。
     *
     * @param sum 加权和
     * @param weightSum 权重和
     * @param squareSum 权重平方和
     */
    private fun reshape(sum: Double, weightSum: Double, squareSum: Double): Double {
        if (weightSum <= 0.0 || squareSum <= 0.0) return 0.5
        val centered = (sum - 0.5 * weightSum) / sqrt(squareSum)
        return (0.5 + centered * NOISE_CONTRAST).coerceIn(0.0, 1.0)
    }

    /**
     * 地表法线（天体坐标系，长度 1）。
     *
     * 用**中心差分**从高度函数求梯度，差分步长跟随 [footprintMeters]：
     * 远处用大步长（只反映大结构），近处用小步长（贴身地形）。
     *
     * @param direction 单位球方向
     * @param footprintMeters 像素覆盖的地表尺度（米）
     */
    fun normal(direction: DoubleVec3, footprintMeters: Double): DoubleVec3 {
        // 差分步长跟随足迹（下限 1 cm）：步长必须小于最细频带的波长，否则近处的
        // 草叶 / 碎石频带会被"平均掉"，地面重新变回平板。
        val stepMeters = max(footprintMeters * 1.5, 0.01)
        val stepRadians = stepMeters / EARTH_RADIUS_METERS
        val basis = tangentBasis(direction)
        val east = basis.first
        val north = basis.second
        val eastPlus = (direction + east * stepRadians).normalized()
        val eastMinus = (direction - east * stepRadians).normalized()
        val northPlus = (direction + north * stepRadians).normalized()
        val northMinus = (direction - north * stepRadians).normalized()
        val slopeEast =
            (heightMeters(eastPlus, stepMeters) - heightMeters(eastMinus, stepMeters)) / (2.0 * stepMeters)
        val slopeNorth =
            (heightMeters(northPlus, stepMeters) - heightMeters(northMinus, stepMeters)) / (2.0 * stepMeters)
        return (direction - east * slopeEast - north * slopeNorth).normalized()
    }

    /**
     * 陆地占比（`0–1`）：在等面积网格上统计，用来核对海陆比例是否合理。
     *
     * ## 与子项目的一处差异（有意修正）
     *
     * 子项目原签名是 `landFraction(seaLevelMeters)`，但 [heightMeters] **已经**减掉了
     * `seaLevelMeters`，于是比较 `> seaLevelMeters` 等于把水位减了两次（实测陆地占比
     * 13.5%，而不是设计的 29%）。这里改成"相对基准海平面的额外水位偏移"：
     * 默认 `0` 就是基准海平面，结果与 `P(h > 0) ≈ 29%` 的设计一致。
     *
     * @param extraSeaLevelOffsetMeters 在基准海平面之上再抬高的水位（米），正数 = 水更多
     * @param sampleCount 采样点数（Fibonacci 球面，确定性、近似等面积）
     */
    fun landFraction(extraSeaLevelOffsetMeters: Double = 0.0, sampleCount: Int = 4_096): Double {
        var land = 0
        val goldenAngle = PI * (3.0 - sqrt(5.0))
        for (index in 0 until sampleCount) {
            val y = 1.0 - 2.0 * (index + 0.5) / sampleCount
            val radius = sqrt(max(0.0, 1.0 - y * y))
            val theta = goldenAngle * index
            val direction = DoubleVec3(radius * cos(theta), y, radius * sin(theta))
            // 用 30 km 的 footprint：这是"大洲轮廓"的尺度，不受米级细节影响。
            if (heightMeters(direction, 30_000.0) > extraSeaLevelOffsetMeters) land++
        }
        return land.toDouble() / sampleCount
    }

    /**
     * 单段频带的带符号噪声：输出**标准差为 1** 的零均值场。
     *
     * @param band 频带
     * @param x 采样坐标 X（已乘频率）
     * @param y 采样坐标 Y
     * @param z 采样坐标 Z
     */
    private fun signedNoise(band: TerrainBand, x: Double, y: Double, z: Double): Double =
        if (band.ridged) {
            // 脊状噪声几乎对称地集中在 0.5 附近（实测均值 0.501、标准差 0.173）。
            (ridgeNoise.ridged(x, y, z, octaves = band.octaves) - RIDGED_MEAN) / RIDGED_SIGMA
        } else {
            (shapeNoise.fbm(x, y, z, octaves = band.octaves) - FBM_MEAN) / FBM_SIGMA
        }

    /**
     * 频带权重：波长相对像素足迹太小 → 0，足够大 → 1。
     *
     * 0.6–2.4 的过渡带是子项目调出来的：太窄会出现可见的"细节突然长出来"，
     * 太宽会把还看得清的细节提前抹掉。
     *
     * @param wavelengthMeters 该频带主波长（米）
     * @param footprintMeters 像素足迹（米）
     */
    private fun bandWeight(wavelengthMeters: Double, footprintMeters: Double): Double =
        bandWeightFor(wavelengthMeters, footprintMeters)

    companion object {
        /**
         * 值噪声经插值后**达不到**理想均匀分布的 ±1 散布：实测
         * `value()` 标准差 0.20，6 层 fBm 0.117，4 层脊状 0.173（随机 20 000 点）。
         * 这两个常数把这些分布统一归一到"1σ = 1"，频带振幅才真正等于高程的 1σ。
         */
        private const val FBM_MEAN = 0.5

        /** fBm 标准差（见 [FBM_MEAN] 的注释）。 */
        private const val FBM_SIGMA = 0.125

        /** 脊状噪声均值（见 [FBM_MEAN] 的注释）。 */
        private const val RIDGED_MEAN = 0.5

        /** 脊状噪声标准差（见 [FBM_MEAN] 的注释）。 */
        private const val RIDGED_SIGMA = 0.175

        /**
         * 颜色噪声（斑驳度 / 湿度）的对比度拉伸手数。
         *
         * 单条 fBm 标准差约 0.125，乘 2.2 之后约 0.27 —— 多数像素落在 `0.23–0.77`，
         * 少数到达两端。再大会开始截断成"色块"，再小则回到"看不见"。
         */
        private const val NOISE_CONTRAST = 2.2

        /**
         * 把 1σ 振幅放大到"几乎不会再高"的峰值。
         *
         * 3 覆盖高斯分布约 99.7% 的样本。求交用它当上界，而不是用典型坡度。
         */
        private const val PEAK_SIGMAS = 3.0

        /**
         * 波长不超过 [maximumWavelengthMeters] 的频带里，最大的典型坡度（度）。
         *
         * 典型坡度 = `atan(2πA/λ)`（A = 1σ 振幅）。回归锁用：亚米级必须 ≤ 12°，
         * 任何频带不得超过 45°。超了就是 BUG-0004 那种碎晶石坡。
         *
         * @param maximumWavelengthMeters 只统计波长不超过它的频带（米）
         */
        fun maxTypicalSlopeDegrees(maximumWavelengthMeters: Double): Double {
            var steepest = 0.0
            for (band in BANDS) {
                if (band.wavelengthMeters > maximumWavelengthMeters) continue
                val degrees = atan(2.0 * PI * band.amplitudeMeters / band.wavelengthMeters) * (180.0 / PI)
                if (degrees > steepest) steepest = degrees
            }
            return steepest
        }

        /**
         * 湿度频带：波长从气候带到谷地。
         *
         * 偏移 `offsetX/Y/Z` 用来**去相关**：同一噪声上取不同频带，不加偏移会让
         * 1.2 km 那带的格点落在 12 km 带的格心附近，叠出格子状结构。
         */
        private val MOISTURE_BANDS = listOf(
            NoiseBand(151_000.0, octaves = 4, offsetX = 3.1, offsetY = 11.7, offsetZ = 5.3),
            NoiseBand(12_000.0, octaves = 3, offsetX = 41.3, offsetY = 7.9, offsetZ = 23.4),
            NoiseBand(1_200.0, octaves = 3, offsetX = 77.1, offsetY = 31.7, offsetZ = 59.2),
        )

        /**
         * 斑驳频带：从 2.4 km（山坡的干湿块）到 0.6 m（草叶）。
         *
         * 只有米级斑块时，200 m 以外全部退化成中性 0.5，中景与远景会变成一块常数色。
         */
        private val DETAIL_BANDS = listOf(
            NoiseBand(2_400.0, octaves = 3, offsetX = 5.7, offsetY = 17.3, offsetZ = 2.9),
            NoiseBand(340.0, octaves = 3, offsetX = 61.9, offsetY = 3.7, offsetZ = 44.1),
            NoiseBand(90.0, octaves = 3),
            NoiseBand(7.0, octaves = 3, offsetX = 13.7),
            NoiseBand(0.6, octaves = 2, offsetX = 29.1),
        )

        /**
         * 频带表：从大陆尺度到脚下草叶，共 15 段。
         *
         * 振幅是这一带的 **1σ**（[BANDS] 已归一到单位标准差），不是极值。
         * 自然地表是自仿射的：Hurst 指数大多落在 0.2–0.7（Shepard et al. 2001）。
         * 所以大陆可以几乎是平的（0.4°），山坡停在约 20°，**2 m 以下的土和草不能停在 40°–55°**
         * （上一版亚米三带是 48°–56°，站在地面上看就是碎晶石，BUG-0004 根因 B）。
         */
        private val BANDS = listOf(
            TerrainBand(2_800_000.0, 3_000.0, octaves = 6), // 大陆与洋盆
            TerrainBand(900_000.0, 1_600.0, octaves = 5), // 大区起伏
            TerrainBand(360_000.0, 1_600.0, octaves = 4, ridged = true), // 山脉带
            TerrainBand(95_000.0, 1_100.0, octaves = 4, ridged = true), // 山脊
            TerrainBand(26_000.0, 550.0, octaves = 4), // 丘陵
            TerrainBand(6_000.0, 200.0, octaves = 4), // 谷地与台地
            TerrainBand(1_400.0, 60.0, octaves = 3), // 坡面
            TerrainBand(340.0, 20.0, octaves = 3), // 冲沟
            TerrainBand(85.0, 5.5, octaves = 3), // 石块
            TerrainBand(21.0, 1.4, octaves = 3), // 草丛级
            TerrainBand(5.5, 0.35, octaves = 3), // 颗粒级
            // 最后四段只在眼睛贴地（足迹 < 2 m）时从 LOD 里长出来。
            // 振幅按典型坡度 ≈ 12° 填写（atan(2πA/λ)），对应草地 / 裸土，不是熔岩碎块。
            TerrainBand(1.8, 0.060, octaves = 3), // 土埂 / 草丘，典型坡度 11.8°
            TerrainBand(0.42, 0.014, octaves = 2), // 碎石，典型坡度 11.8°
            TerrainBand(0.12, 0.004, octaves = 2), // 土块，典型坡度 11.8°
            TerrainBand(0.035, 0.00115, octaves = 2), // 草叶级，典型坡度 11.7°
        )

        /**
         * 高频段 `BANDS[12..14]`（碎石→草叶）：64 位 [ValueNoise3]，只影响贴地 / 画色细节。
         *
         * 几何段 `BANDS[0..11]` 已全部交给 32 位 [TcHashU32]（见 [vertexBandHeightM]）；
         * 64 位 [ValueNoise3] 只剩这一段纯视觉高频（贴地片元微法线）。
         */
        private val HIGH_BANDS = BANDS.subList(12, 15)

        /**
         * 基准海平面相对高程场零点的偏移（米）。
         *
         * 各频带互相独立，总高程 1σ 按平方和开方；海平面取在零点下方 `0.55σ` 处，
         * 高斯分布下 `P(h > seaLevel) ≈ 29%` —— 与地球陆地占比一致。
         * 偏移**由振幅表推导**，改振幅表时海陆比自动跟着走，不需要手调水位。
         */
        val seaLevelMeters: Double =
            0.55 * sqrt(BANDS.sumOf { it.amplitudeMeters * it.amplitudeMeters })

        /**
         * 全部频带的高程 1σ（米）：`sqrt(Σ A²)`。
         *
         * 用途：父项目把归一化高度换算成米时要用同一个量纲基准。
         */
        val reliefSigmaMeters: Double = sqrt(BANDS.sumOf { it.amplitudeMeters * it.amplitudeMeters })

        /**
         * 给定球面方向，返回局部切线基 `(east, north)`。
         *
         * `north` 指向天体北极（世界 +Y 在切平面上的投影）；极点附近退化成以世界 +Z 为参考，
         * 避免叉积为零。
         *
         * @param direction 单位球方向
         */
        fun tangentBasis(direction: DoubleVec3): Pair<DoubleVec3, DoubleVec3> {
            val reference = if (abs(direction.y) < 0.98) DoubleVec3(0.0, 1.0, 0.0) else DoubleVec3(0.0, 0.0, 1.0)
            val north = (reference - direction * reference.dot(direction)).normalized()
            // east = up × north：在 (east, north, up) 右手系里与"向东"一致。
            val east = direction.cross(north).normalized()
            return east to north
        }

        /**
         * 三阶 smoothstep；`edge1 <= edge0` 时退化为阶跃，避免除零。
         *
         * @param edge0 下边界
         * @param edge1 上边界
         * @param value 输入值
         */
        /*
         * `smoothstep` 已于 2026-12-05 迁到 `com.spacetraveler.math.Smoothstep`。
         */

        /**
         * 频带权重（LOD 的唯一规则）：波长 / 足迹 的比值越大越保留。
         *
         * 地形与云层共用这一条，两者的淡入淡出才会在同一个高度区间里**协调**地发生。
         *
         * @param wavelengthMeters 该尺度成分的主波长（米）
         * @param footprintMeters 当前一个像素覆盖的地表 / 云面尺度（米）
         * @return `0` = 完全淡出，`1` = 完全保留
         */
        fun bandWeightFor(wavelengthMeters: Double, footprintMeters: Double): Double {
            if (footprintMeters <= 0.0) return 1.0
            return smoothstep(0.6, 2.4, wavelengthMeters / footprintMeters)
        }
    }
}
