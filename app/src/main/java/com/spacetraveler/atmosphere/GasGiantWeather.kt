package com.spacetraveler.atmosphere

import com.spacetraveler.celestial.noise.ValueNoise3
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 气巨 / 冰巨流体层顶的**天气场**（P2-B9 第 ④ 条）：纬向风 + 局部涡旋，
 * 密度是 `(种子, 当地位置, 时间)` 的**纯函数** —— 同种子同位置同时间恒等，可 JVM 单测。
 *
 * ## 它回答的问题
 *
 * B9 ①②③ 只让画面"有结构"，结构本身是静止的：同一颗气巨停着不动，云也一动不动，
 * 看起来像一张贴图。④ 要把结构变成**随时间演化**：风把云带推走、涡旋在原地转。
 *
 * ## 三件事分开，各自可断言
 *
 * | 量 | 由谁决定 | 可测的句子 |
 * | --- | --- | --- |
 * | 纬向风（[windEastMs] / [windNorthMs]） | 种子 | 沿风向平移 `v·Δt` 后同一时刻的密度不变（平流不变性） |
 * | 局部涡旋（[storms]） | 种子（位置 / 半径 / 转向 / 强度） | 涡心附近 `|密度|` 显著大于 5 km 外；涡旋随 `t` 旋转 |
 * | 密度（[densityAt]） | 三者共同 | 值域恒在 `[-1, 1]`；`t` 推进后同一位置的值会变 |
 *
 * ## 这是**局部代理**，不是行星级风暴模型
 *
 * 涡旋半径 0.5–1.8 km、漂移与流体层顶（10 bar）的纬向风同向。真正的大红斑那类
 * 行星级风暴宽几千 km，本模型**不表达**（它属于 T0/T1 的条带色板，不属于贴地窗面）。
 * 说"风暴"时指的是"流体层顶的局部涡旋"，见 `docs/glossary.md`「气巨风暴」。
 *
 * ## 零分配
 *
 * 热路径（每像素一次）用 [sample] 写入复用容器 [Sample]；[densityAt] 只是给测试与
 * 诊断用的便捷入口（会新建一个 [Sample]，**不要**在光栅循环里调）。
 *
 * @param seed 天体种子（`BodyScale.seed`）；同种子恒等
 * @param windEastMs 东向风（米/秒，正 = 向东）；由种子确定性给出
 * @param windNorthMs 北向风（米/秒，正 = 向北）；量级远小于东向（纬向流主导）
 * @param storms 局部涡旋表（种子确定性生成，按强度从大到小）
 */
class GasGiantWeather private constructor(
    val seed: Long,
    val windEastMs: Double,
    val windNorthMs: Double,
    val storms: List<Storm>,
) {

    /** 一个局部涡旋（气巨流体层顶的对流涡胞，不是行星级风暴）。 */
    data class Storm(
        /** `t = 0` 时的涡心东向坐标（米，以起始视点为原点）。 */
        val centerEastM: Double,
        /** `t = 0` 时的涡心北向坐标（米）。 */
        val centerNorthM: Double,
        /** 涡旋半径（米）：`r / radiusM ≥ 1` 时影响归零。 */
        val radiusM: Double,
        /** 角速度（弧度/秒，正 = 逆时针）。一圈 2π/ω 秒；取 0.05–0.20 ⇒ 31–126 s 一圈。 */
        val spinRadPerSecond: Double,
        /** 涡心自身的东向漂移（米/秒）：取 `windEastMs × STORM_DRIFT_SHARE`，被风带着走。 */
        val driftEastMs: Double,
        /** 涡心自身的北向漂移（米/秒）。 */
        val driftNorthMs: Double,
        /** 强度（0–1）：决定该涡旋对密度与云量的贡献上限。 */
        val strength: Double,
    )

    /**
     * 一次采样的结果（热路径复用容器，调用方**不要**跨帧保存）。
     *
     * @property density 归一化密度扰动 `[-1, 1]`：正 = 云更厚（挡光），负 = 更薄
     * @property whirl 涡旋角速度的加权和（弧度/秒）：供需要"旋转纹理"的调用方
     * @property stormCore 最强那个涡旋的核心权重 `[0, 1]`（1 = 正在涡心）
     */
    class Sample {
        var density: Double = 0.0
        var whirl: Double = 0.0
        var stormCore: Double = 0.0
    }

    /** 单次采样的复用容器：**只在光栅线程内使用**，不可跨帧、不可跨线程。 */
    private val sampleScratch = Sample()

    /**
     * 采样 `(东, 北, 时间)` 处的天气场（零分配）。
     *
     * @param eastM 当地东向坐标（米，眼位为原点；与 `GasGiantSeaSkin` 的命中点同一系）
     * @param northM 当地北向坐标（米，同上）
     * @param timeSeconds 演化时间（秒，单调递增；负值按 0 处理，回放不倒退）
     * @param out 写入的复用容器
     */
    fun sample(eastM: Double, northM: Double, timeSeconds: Double, out: Sample) {
        val time = if (timeSeconds > 0.0) timeSeconds else 0.0
        // 平流：把"当前位置"换算回 `t = 0` 的图案坐标 —— 风把云带推走，
        // 但密度场本身只与初始图案有关，所以这一步是纯平移，不改变任何统计量。
        val advectedEast = eastM - windEastMs * time
        val advectedNorth = northM - windNorthMs * time

        // 纬向风带：沿北向的低频起伏（±0.28）。风带是"云更厚的一条"，本身也随平流移动。
        // 注意：纯 zonal 风带在**沿东平移时不变**（这是真实的：木星条带恒在），
        // 所以画面里"在动"的细节由下面这层的行波提供。
        val bandPhaseHere = advectedNorth / WIND_BAND_WAVELENGTH_M * TWO_PI + bandPhase
        var density = WIND_BAND_AMPLITUDE * sin(bandPhaseHere)
        // 行波细节（Rossby 型）：沿东传播的波列，相位被北向风带调制 ⇒ 波峰沿云带弯曲。
        // 它随东向风整体平移，所以**任何高度、任何尺度**都能看出"云在流动"。
        density +=
            WIND_DETAIL_AMPLITUDE *
            sin(advectedEast / WIND_DETAIL_WAVELENGTH_M * TWO_PI + WIND_DETAIL_PHASE_COUPLING * sin(bandPhaseHere))

        var whirl = 0.0
        var strongestCore = 0.0
        for (index in storms.indices) {
            val storm = storms[index]
            // 涡心自身也在漂移：与风同向，但慢一点（涡旋有自己的惯性）。
            val centerEast = storm.centerEastM + storm.driftEastMs * time
            val centerNorth = storm.centerNorthM + storm.driftNorthMs * time
            val offsetEast = advectedEast - centerEast
            val offsetNorth = advectedNorth - centerNorth
            val radiusSquared = storm.radiusM * storm.radiusM
            val distanceSquared = offsetEast * offsetEast + offsetNorth * offsetNorth
            if (distanceSquared >= radiusSquared) continue

            val normalizedRadius = sqrt(distanceSquared) / storm.radiusM
            // 涡胞包络：中心 1、边缘 0（二次收敛，边界处导数也连续，不会出现硬边）。
            val envelope = 1.0 - normalizedRadius * normalizedRadius
            // 螺旋臂：角向 `SPIRAL_ARMS` 条 + 径向扭曲，再按 `spin × t` 旋转 ——
            // 这就是"涡旋在原地转"的来源；`ln(r)` 让臂从中心甩出去。
            val angle = atan2(offsetNorth, offsetEast)
            val spiral =
                cos(
                    SPIRAL_ARMS * (angle + storm.spinRadPerSecond * time) -
                        SPIRAL_TIGHTNESS * ln(normalizedRadius + SPIRAL_CENTER_EPSILON),
                )
            density += storm.strength * envelope * (STORM_BASE + STORM_SPIRAL * spiral)
            whirl += storm.spinRadPerSecond * envelope
            val core = envelope * storm.strength
            if (core > strongestCore) strongestCore = core
        }

        out.density = density.coerceIn(-1.0, 1.0)
        out.whirl = whirl
        out.stormCore = strongestCore.coerceIn(0.0, 1.0)
    }

    /**
     * 便捷采样：返回 `[-1, 1]` 的密度扰动。
     *
     * 会新建一个 [Sample]；**只给单测与诊断用**，光栅循环里请用 [sample] + 复用容器。
     *
     * @param eastM 当地东向坐标（米）
     * @param northM 当地北向坐标（米）
     * @param timeSeconds 演化时间（秒）
     * @return 归一化密度扰动 `[-1, 1]`
     */
    fun densityAt(eastM: Double, northM: Double, timeSeconds: Double): Double {
        sample(eastM, northM, timeSeconds, sampleScratch)
        return sampleScratch.density
    }

    /** 诊断读数：风向量与涡旋表（日志 / 截图判据用；不参与画面计算）。 */
    fun describe(): String {
        val stormText =
            storms.joinToString(separator = " ") { storm ->
                "(${"%.0f".format(storm.centerEastM)},${"%.0f".format(storm.centerNorthM)}" +
                    " r=${"%.0f".format(storm.radiusM)}m ω=${"%.3f".format(storm.spinRadPerSecond)})"
            }
        return "风=(${"%.1f".format(windEastMs)},${"%.1f".format(windNorthMs)})m/s 涡旋=${storms.size} $stormText"
    }

    companion object {

        /** 2π（弧度）：正弦相位换算用，避免每像素调用 `2 * PI`。 */
        private const val TWO_PI: Double = 2.0 * PI

        /**
         * 风带振幅（密度 ±0.24）。
         *
         * B9 ④ 的 A 方案（负责人 2026-11-30 选定）：把振幅从 0.28 降到 0.24，
         * 让**涡旋**成为画面里最显眼的结构 —— 否则 12 km 窗面里只剩一片明暗呼吸。
         */
        const val WIND_BAND_AMPLITUDE: Double = 0.24

        /** 风带波长（米）：1.8 km ⇒ 20 km 高空的窗面（约 12 km 跨度）里有 6–7 条起伏。 */
        const val WIND_BAND_WAVELENGTH_M: Double = 1_800.0

        /**
         * 行波细节的振幅（密度 ±0.12）。
         *
         * 为什么需要它：**纯 zonal 风带沿东平移是不变的**（条带东西向恒等），
         * 20 km 高空的窗面里 4 s 的画面差只有 0.14/255 —— 等于没动（实测见修改报告 §4）。
         * 所以细节层取"沿东传播的波列"：这是真实的 Rossby 型行波，也让任何尺度都看得出流动。
         *
         * A 方案把它从 0.18 降到 0.12：它只负责"大尺度也看得出在流动"，
         * 结构对比交给涡旋；再高就变成整片明暗闪动（12 s 同机位 A/B 实测）。
         */
        const val WIND_DETAIL_AMPLITUDE: Double = 0.12

        /** 行波波长（米）：640 m 在 20 km 高空的 83 m 纹素上约 8 px，在贴地窗面上退化成整片明暗（可接受）。 */
        const val WIND_DETAIL_WAVELENGTH_M: Double = 640.0

        /** 行波相位被北向风带调制的强度（弧度）：1.9 ≈ 波峰沿云带明显弯曲。 */
        const val WIND_DETAIL_PHASE_COUPLING: Double = 1.9

        /**
         * 纬向风的下限（米/秒）。
         *
         * 口径：这是**流体层顶（10 bar）**的风，不是云顶风（木星云顶 100–150 m/s，
         * 海王星可达 400 m/s）。深层纬向流按 30–90 m/s 取，正好让 18 m 云团格子在一秒内
         * 移动 2–5 格 —— 看得见"在流动"，又不至于变成闪烁。
         */
        const val ZONAL_WIND_MIN_MS: Double = 30.0

        /** 纬向风的上限（米/秒）；理由见 [ZONAL_WIND_MIN_MS]。 */
        const val ZONAL_WIND_MAX_MS: Double = 90.0

        /** 北向风的最大量级（米/秒）：纬向流主导，经向风只给一点偏斜。 */
        const val MERIDIONAL_WIND_MAX_MS: Double = 6.0

        /** 涡旋个数范围（含两端）：太少看不出涡旋，太多会把密度顶到饱和。 */
        const val STORM_COUNT_MIN: Int = 3
        const val STORM_COUNT_MAX: Int = 6

        /**
         * 涡旋半径范围（米）：0.5–1.8 km。
         *
         * A 方案（负责人 2026-11-30 选定）从 250–900 m 翻倍：12 km 高空窗面里
         * 250–900 m 只有 3–11% 宽度，看不出"涡"，看起来只是整片明暗在呼吸；
         * 0.5–1.8 km ⇒ 4–15% 宽度 + 更长的螺旋臂，低空近景第一次能认出涡旋。
         */
        const val STORM_RADIUS_MIN_M: Double = 500.0
        const val STORM_RADIUS_MAX_M: Double = 1_800.0

        /** 涡旋角速度范围（弧度/秒）：0.05 ⇒ 126 s 一圈，0.20 ⇒ 31 s 一圈。 */
        const val STORM_SPIN_MIN_RAD_PER_SECOND: Double = 0.05
        const val STORM_SPIN_MAX_RAD_PER_SECOND: Double = 0.20

        /** 涡旋漂移占风速的比例：涡旋被风带着走，但比纯平流慢（有自己的惯性）。 */
        const val STORM_DRIFT_SHARE: Double = 0.85

        /**
         * 涡旋表覆盖的半径范围（米）：涡心落在 ±4.5 km 内，保证"本地总有几处涡旋"。
         *
         * A 方案随半径翻倍一起放大（3 → 4.5 km）：涡旋变大之后仍挤在 3 km 里会**互相重叠**，
         * 密度被 `coerceIn` 削平成平台 —— 平台在画面里就是一片死白/死暗。
         */
        const val STORM_FIELD_RADIUS_M: Double = 4_500.0

        /** 涡旋强度的下限 / 跨度：0.60 + 0.30·h ⇒ 0.60–0.90（A 方案把均值抬到 0.75）。 */
        const val STORM_STRENGTH_MIN: Double = 0.60
        const val STORM_STRENGTH_RANGE: Double = 0.30

        /** 涡旋的"无螺旋"底值：包络内至少贡献这么多，避免涡心出现空洞。 */
        const val STORM_BASE: Double = 0.55

        /** 螺旋臂调制幅度：与 [STORM_BASE] 相加后范围 0.05–1.05。 */
        const val STORM_SPIRAL: Double = 0.5

        /** 螺旋臂条数：3 条在窗里一眼能看出"在转"。 */
        const val SPIRAL_ARMS: Double = 3.0

        /** 螺旋径向扭曲（弧度/自然对数单位）：2.4 ≈ 转一圈半径变化 e^(2π/2.4) 倍。 */
        const val SPIRAL_TIGHTNESS: Double = 2.4

        /** 涡心的对数下限（归一化半径）：避免 `ln(0)` 出现 `-Infinity`。 */
        const val SPIRAL_CENTER_EPSILON: Double = 1e-3

        /** 风带相位取种子的哈希域（与涡旋表分开，避免"风带峰正好落在涡心"）。 */
        private const val WIND_SEED_SALT: Long = 0x1F83_D9AB_FB41_BD6BL

        /** 涡旋表取种子的哈希域。 */
        private const val STORM_SEED_SALT: Long = 0x5BE0_CD19_137E_2179L

        /**
         * 建一个天体的天气场：风向量与涡旋表全部由种子确定性给出。
         *
         * @param seed 天体种子（`BodyScale.seed`）；同种子恒等
         * @return 该天体的天气场（不可变；可安全跨帧复用）
         */
        fun of(seed: Long): GasGiantWeather {
            val windNoise = ValueNoise3(seed xor WIND_SEED_SALT)
            val windSpeed =
                ZONAL_WIND_MIN_MS +
                    (ZONAL_WIND_MAX_MS - ZONAL_WIND_MIN_MS) * windNoise.cellUnitHash(0, 0, 0)
            // 一半天体顺行、一半逆行：真实气巨的纬向流方向随纬度交替，
            // 这里用种子定一个"主方向"，局部细节交给涡旋。
            val windDirection = if (windNoise.cellUnitHash(1, 0, 0) < 0.5) -1.0 else 1.0
            val windEast = windSpeed * windDirection
            val windNorth =
                (windNoise.cellUnitHash(2, 0, 0) * 2.0 - 1.0) * MERIDIONAL_WIND_MAX_MS

            val stormNoise = ValueNoise3(seed xor STORM_SEED_SALT)
            val count =
                STORM_COUNT_MIN +
                    (stormNoise.cellUnitHash(0, 0, 0) * (STORM_COUNT_MAX - STORM_COUNT_MIN + 1))
                        .toInt()
                        .coerceIn(0, STORM_COUNT_MAX - STORM_COUNT_MIN)
            val storms = ArrayList<Storm>(count)
            for (index in 0 until count) {
                // 每个涡旋用独立的哈希行，避免"东 / 北 / 半径"互相相关（同格云葫芦教训）。
                val eastUnit = stormNoise.cellUnitHash(index, 1, 0) * 2.0 - 1.0
                val northUnit = stormNoise.cellUnitHash(index, 2, 0) * 2.0 - 1.0
                // 极坐标铺开而不是均匀铺满方形：涡心都挤在中心会让整个窗面只剩一个大涡。
                val spread = sqrt(eastUnit * eastUnit + northUnit * northUnit).coerceAtMost(1.0)
                val angle = stormNoise.cellUnitHash(index, 3, 0) * TWO_PI
                val radiusFromOrigin = STORM_FIELD_RADIUS_M * sqrt(spread)
                val spinSign = if (stormNoise.cellUnitHash(index, 4, 0) < 0.5) -1.0 else 1.0
                storms.add(
                    Storm(
                        centerEastM = cos(angle) * radiusFromOrigin,
                        centerNorthM = sin(angle) * radiusFromOrigin,
                        radiusM =
                            STORM_RADIUS_MIN_M +
                                (STORM_RADIUS_MAX_M - STORM_RADIUS_MIN_M) *
                                stormNoise.cellUnitHash(index, 5, 0),
                        spinRadPerSecond =
                            spinSign *
                                (STORM_SPIN_MIN_RAD_PER_SECOND +
                                    (STORM_SPIN_MAX_RAD_PER_SECOND - STORM_SPIN_MIN_RAD_PER_SECOND) *
                                    stormNoise.cellUnitHash(index, 6, 0)),
                        driftEastMs = windEast * STORM_DRIFT_SHARE,
                        driftNorthMs = windNorth * STORM_DRIFT_SHARE,
                        strength =
                            STORM_STRENGTH_MIN +
                                STORM_STRENGTH_RANGE * stormNoise.cellUnitHash(index, 7, 0),
                    ),
                )
            }
            storms.sortByDescending { it.strength }
            return GasGiantWeather(
                seed = seed,
                windEastMs = windEast,
                windNorthMs = windNorth,
                storms = storms,
            )
        }
    }

    /** 风带的相位偏移（弧度）：让不同天体的云带相位不同，但同一颗天体恒定。 */
    private val bandPhase: Double =
        ValueNoise3(seed xor WIND_SEED_SALT).cellUnitHash(3, 0, 0) * TWO_PI

    /** 最强的涡旋强度（诊断用；[sample] 里逐点算的是包络加权值）。 */
    val peakStormStrength: Double get() = max(0.0, storms.maxOfOrNull { it.strength } ?: 0.0)
}
