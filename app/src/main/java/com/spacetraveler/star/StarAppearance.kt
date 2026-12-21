package com.spacetraveler.star

import com.spacetraveler.math.LinearRgb
import com.spacetraveler.math.vendor.FastNoiseLite

/**
 * 一颗恒星"长什么样"的全部输入。
 *
 * ## 为什么只有四项
 *
 * 星体的观感由**有效温度**（决定色调）与**表面扰动**（米粒组织 / 黑子）决定，
 * 前者由 `universe` 层从黑体拟合算出来再传进来，本模块不重算温度——
 * 否则"同温度两颗星颜色不一样"这类问题会在两个地方各有一个成因。
 *
 * @param baseColor 光球基色（线性 RGB，已含温度决定的色调）。来自 `SkyBody` 的顶点色
 * @param seed 表面扰动的种子。**同一种子必须给出同一个表面**，否则每次抵达看到的
 *   米粒组织都不一样，无法做 A/B 对比
 * @param granulationAmplitude 米粒组织相对基色的亮度起伏幅度（0–1）。
 *   0.10 表示"最亮处比平均亮 10%"。真实太阳的粒间暗纹约 15–20%，但它是
 *   角秒级结构，这里画的是"带限后的大尺度起伏"，压到 0.10 才不会看起来像花斑
 * @param spotCoverage 黑子覆盖率（0–1）。0.06 表示约 6% 的表面被压暗
 */
data class StarAppearance(
    val baseColor: LinearRgb,
    val seed: Long,
    val granulationAmplitude: Float = DEFAULT_GRANULATION_AMPLITUDE,
    val spotCoverage: Float = DEFAULT_SPOT_COVERAGE,
) {

    // 每颗星一份只读采样器。不同频带平移到独立区域，避免共用直角格点。
    private val field = FastNoiseLite((seed xor (seed ushr 32)).toInt()).apply {
        SetNoiseType(FastNoiseLite.NoiseType.OpenSimplex2S)
        SetFrequency(1f)
    }

    internal fun noise(x: Double, y: Double, z: Double, frequency: Double, channel: Int): Float =
        field.GetNoise(
            (x * frequency + 17.3 * channel).toFloat(),
            (y * frequency - 23.7 * channel).toFloat(),
            (z * frequency + 31.1 * channel).toFloat(),
        )

    internal fun turbulence(x: Double, y: Double, z: Double, frequency: Double, octaves: Int): Float {
        var total = 0f
        var weight = 1f
        var norm = 0f
        var scale = frequency
        for (i in 0 until octaves) {
            total += weight * noise(x, y, z, scale, i + 6)
            norm += weight
            scale *= 2.03
            weight *= 0.5f
        }
        return total / norm
    }

    fun describe(): String =
        "星体外观 基色=${"%.2f/%.2f/%.2f".format(baseColor.red, baseColor.green, baseColor.blue)} " +
            "米粒=${"%.2f".format(granulationAmplitude)} 黑子=${"%.2f".format(spotCoverage)}"

    companion object {

        /**
         * 默认米粒组织幅度。
         *
         * 依据：太阳光球的米粒（granule）对比度实测约 10–20%，但那是**角秒级**结构，
         * 在 25° 的圆面上会细到看不见；能画出来的只有"超米粒"尺度（约 30,000 km），
         * 视觉上就是缓慢的亮暗斑。
         *
         * **0.35（2026-11-02 起）**：用 CPU 预览量过同等条件（L5 球、频率 4.0、
         * 25° 圆面）的角向亮度起伏——
         * 0.10 → 0.9 灰阶（看不见）、0.16 → 2.5、**0.35 → 5.5（约 2.5%，能看出斑驳）**、
         * 0.50 → 8（接近"花斑"，太抢戏）。所以取 0.35。
         * 这是观感参数，不是物理常量，允许按真机观感调。
         */
        const val DEFAULT_GRANULATION_AMPLITUDE = 0.35f

        /** 默认黑子覆盖率：约 6%。太阳活动峰年黑子面积也就千分之几，这里放大到"看得出来"。 */
        const val DEFAULT_SPOT_COVERAGE = 0.06f

        /**
         * 按有效温度给出米粒对比度与黑子覆盖率（**纯函数**，可单测）。
         *
         * ## 为什么"同样是光球"要按谱型调这两项
         *
         * 米粒是**对流**的表面印记，黑子是**磁通量管**浮出表面的结果，两者都要求
         * 恒星外层存在对流区：
         *
         * | 谱型 | 温度 | 外层 | 观感 |
         * | --- | --- | --- | --- |
         * | O / B | > 10,000 K | **辐射**为主（无对流区） | 几乎没有米粒、没有黑子，表面近乎均匀发光 |
         * | A | 7,500–10,000 K | 薄对流区 | 米粒很浅 |
         * | F / G | 5,200–7,500 K | 对流区变厚 | 太阳这一档：明显米粒 + 中等黑子 |
         * | K / M | < 5,200 K | 深对流 + 强磁场 | 米粒对比更强、星斑更大（M 矮星可达几个百分点面积） |
         *
         * 真实米粒是角秒级结构（本项目的网格画不到），所以这里的数值是"在同一套
         * 带限噪声上，哪一档该更明显"的**显示参数**：绝对值沿用
         * [DEFAULT_GRANULATION_AMPLITUDE]（太阳档）的实测验收值，其余谱型按上面的
         * 物理趋势缩放。它保证"换一颗星，表面质感跟着谱型变"，而不是所有恒星
         * 共用同一张花斑贴图。
         *
         * 实现用**分段线性插值**而不是分档：档边界上不会出现"相邻两档突然换脸"。
         *
         * @param temperatureK 有效温度（K）；非有限或 ≤ 0 时按太阳档处理
         * @return 米粒幅度与黑子覆盖率
         */
        fun activityOfTemperatureK(temperatureK: Double): PhotosphereActivity {
            val kelvin =
                if (temperatureK.isFinite() && temperatureK > 0.0) {
                    temperatureK
                } else {
                    SUN_TEMPERATURE_K
                }
            // 温度升序的结点表：见 [ACTIVITY_KNOTS] 的注释
            var index = 0
            while (index < ACTIVITY_KNOTS.size - 2 && kelvin > ACTIVITY_KNOTS[index + 1].temperatureK) {
                index++
            }
            val low = ACTIVITY_KNOTS[index]
            val high = ACTIVITY_KNOTS[index + 1]
            val span = high.temperatureK - low.temperatureK
            val t =
                if (span <= 0.0) 0.0 else ((kelvin - low.temperatureK) / span).coerceIn(0.0, 1.0)
            val ratio = t.toFloat()
            return PhotosphereActivity(
                granulationAmplitude =
                    low.granulationAmplitude + (high.granulationAmplitude - low.granulationAmplitude) * ratio,
                spotCoverage = low.spotCoverage + (high.spotCoverage - low.spotCoverage) * ratio,
            )
        }

        /**
         * 温度 → 对流活跃度的结点（温度升序）。
         *
         * 数值口径：太阳档（5,772 K）固定为 [DEFAULT_GRANULATION_AMPLITUDE] /
         * [DEFAULT_SPOT_COVERAGE]（那两项是人工按出图验收过的），其余按谱型趋势缩放：
         * A 型外层对流薄 ⇒ 米粒 0.15、黑子 0；M 型深对流 ⇒ 米粒 0.48、星斑 0.14。
         * 太阳单独列一个结点（而不是夹在 5,200 / 6,000 之间插值）就是为了让它
         * **逐位等于**那两个默认常量 —— 否则"默认路径"与"传太阳温度"会差 5%。
         * 2,500 K 以下（褐矮星那一侧）不再增加：本项目最冷的中心天体也是 M 型。
         */
        private val ACTIVITY_KNOTS: List<ActivityKnot> =
            listOf(
                ActivityKnot(2_500.0, 0.50f, 0.15f),
                ActivityKnot(3_700.0, 0.48f, 0.14f),
                ActivityKnot(5_200.0, 0.42f, 0.10f),
                ActivityKnot(5_772.0, DEFAULT_GRANULATION_AMPLITUDE, DEFAULT_SPOT_COVERAGE),
                ActivityKnot(7_500.0, 0.24f, 0.02f),
                ActivityKnot(10_000.0, 0.15f, 0.00f),
                ActivityKnot(30_000.0, 0.10f, 0.00f),
            )

        /** 太阳有效温度（K）：结点表里的锚点，也是"温度缺失"时的兜底。 */
        private const val SUN_TEMPERATURE_K = 5_772.0
    }
}

/**
 * 一颗恒星光球的**对流活跃度**：米粒对比度与黑子覆盖率。
 *
 * 由 [StarAppearance.activityOfTemperatureK] 按有效温度给出，喂给
 * [StarAppearance] 的同名两项。单独成型是为了让"温度 → 活跃度"能脱离渲染单测。
 *
 * @param granulationAmplitude 米粒组织相对基色的亮度起伏幅度（0–1）
 * @param spotCoverage 黑子覆盖率（0–1）
 */
data class PhotosphereActivity(
    val granulationAmplitude: Float,
    val spotCoverage: Float,
)

/**
 * [StarAppearance.ACTIVITY_KNOTS] 的一行：某个温度下的活跃度。
 *
 * @param temperatureK 有效温度（K）
 * @param granulationAmplitude 米粒幅度
 * @param spotCoverage 黑子覆盖率
 */
private data class ActivityKnot(
    val temperatureK: Double,
    val granulationAmplitude: Float,
    val spotCoverage: Float,
)
