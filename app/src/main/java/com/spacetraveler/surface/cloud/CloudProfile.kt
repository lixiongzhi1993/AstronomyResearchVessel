package com.spacetraveler.surface.cloud

import com.spacetraveler.math.smoothstep
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow

/**
 * 体积云的**纯函数配方**（`design/tellux-visual-alignment.md` §1.1 / §1.2）。
 *
 * 这里只放"给定若干标量，算出若干标量"的公式，不放噪声、不放采样、不碰 GPU：
 * 同一份公式要在两处成立 —— GLSL 片元（产品路径）与 JVM 单测（验收判据）。
 * 只要单测能逐点比对 tellux 的值，着色器里写错一位就会在 `c1` 的 A/B 截图里露出来。
 *
 * ## 与 tellux 的对应关系
 *
 * | 本文件函数 | tellux 里的位置 | 说明 |
 * | --- | --- | --- |
 * | [verticalProfile] | `DensityProfile`（半圆） | 云顶圆、云底平 |
 * | [coverageDensity] | `coverage` remap | 云是"有洞的块"而不是"整体变淡" |
 * | [detailModifier] | `shapeDetail` 侵蚀 | 顶部蓬松（`pow(detail,6)`）、底部絮状（`1 − detail`） |
 * | [dualLobePhase] | `hgPhase` 双瓣 | 前向散射峰变宽，云边更绒 |
 * | [powderFactor] | `powder` | 逆光时的暗边 |
 * | [multipleScatterOctaves] | 多次散射近似 | 厚云内部有层次而不是一片灰 |
 *
 * 所有函数都是纯函数：同输入必得同输出，且不抛异常（NaN / 越界输入夹到合法域）。
 */
object CloudProfile {

    /** 半圆剖面的偏置指数（tellux `heightBias = 0.35`）：越小越"馒头形"。 */
    const val HEIGHT_BIAS: Double = 0.35

    /** 双瓣 HG 的前向瓣 `g`（0.70）：云朝太阳的一侧亮。 */
    const val HENYEY_GREENSTEIN_FORWARD: Double = 0.70

    /** 双瓣 HG 的后向瓣 `g`（−0.20）：云背太阳一侧不至于死黑。 */
    const val HENYEY_GREENSTEIN_BACKWARD: Double = -0.20

    /** 双瓣混合比（0.5 = 前后各半）。 */
    const val HENYEY_GREENSTEIN_BLEND: Double = 0.5

    /** Powder 强度（tellux `powderStrength = 0.8`）。 */
    const val POWDER_STRENGTH: Double = 0.8

    /** Powder 指数（tellux `powderExponent = 150`）：逆光边缘的锐度。 */
    const val POWDER_EXPONENT: Double = 150.0

    /** 多次散射的散射率（Hillaire 近似里的 `a = 0.62`）。 */
    const val MULTIPLE_SCATTER_RATE: Double = 0.62

    /** 多次散射每阶的消光倍率（`b = 0.5`）。 */
    const val MULTIPLE_SCATTER_EXTINCTION: Double = 0.5

    /** 多次散射阶数（tellux 8 阶按片元预算砍到 3 阶，§2.4）。 */
    const val MULTIPLE_SCATTER_OCTAVES: Int = 3

    /**
     * 云面积标定：行星云量 → 覆盖度窗口的指数（`cloudDome.glsl` 的 `CD_COVERAGE_GAMMA`）。
     *
     * ## 1.21 的来历（2026-11-28 第五次标定）
     *
     * 语义契约：行星 `coverage`（0–1）就是**云占天空的面积比例**。云核抬到 0.74
     * （`CD_CLOUD_CORE_SUN`）之后，同一窗口的**面积读数整体上移**（薄纱的 Δ亮度从
     * 5 级越过 8 级阈值），贴地实测（开云 / 关云 A/B）：
     *
     * | 行星云量 | 旧指数 0.94 下的云面积 |
     * | --- | --- |
     * | 0.30 | 34.7% |
     * | 0.44 | 64.5% |
     *
     * 44% 面积落在 0.34 附近的正行云量上，即窗口 `0.44^p = 0.370` ⇒ `p ≈ 1.21`。
     * 于是 0.44 的类地云量重新得到"44% 云面积 + 56% 蓝天"，两端 0 → 0、1 → 1 不变。
     *
     * 旧表（窗口 0.43 → 52%）是云核 0.66 时量的，**已作废**；重扫用
     * `tools/debug/cloud-coverage-point.ps1`（带命令回执与关云参照帧）。
     *
     * **改这个值必须同步着色器同名常量**，否则 `CloudDomeShaderParityTest` 会红。
     */
    const val COVERAGE_GAMMA: Double = 1.21

    /**
     * 天气图抬高位指数（`CD_WEATHER_GAMMA`）。
     *
     * 值噪声均值 0.5、几乎不超 0.85，而 tellux 的烘焙天气图格心接近 1；
     * 0.75 次幂把高位抬高，让"云有多下"的分布接近 tellux（详见着色器常量表注释）。
     */
    const val WEATHER_GAMMA: Double = 0.75

    /**
     * 天气图的**对比度扩展**（`CD_WEATHER_CONTRAST`）：先绕 0.5 拉伸再抬高位。
     *
     * ## 为什么必须扩（2026-11-28 贴地实测）
     *
     * 三倍频（0.45/0.35/0.20）平均把标准差压到单倍频的 **0.60 倍**，而值噪声本身
     * 又几乎不超 0.85：天气值挤在 0.5±0.06 这一小段里。后果是**任何阈值都是二值的** ——
     * 门限略低就满云、略高就全晴，云量根本调不出连续变化（实测同一窗口在不同时刻
     * 云面积从 0% 跳到 100%）。
     *
     * 3.0 把标准差还原到单倍频的 1.8 倍：够宽到"阈值 → 面积"是连续可调的，
     * 又不至于把天气图变成二值噪声（那会让云边长出直线段）。
     *
     * 顺序固定：**先扩对比度、再抬高位**。反过来会让 [WEATHER_GAMMA] 的标定失效。
     */
    const val WEATHER_CONTRAST: Double = 3.0

    /**
     * 天气值归一：`pow(clamp((n − 0.5)·对比度 + 0.5), 抬高位)`。
     *
     * @param noise 原始值噪声（0..1）
     * @return 0..1 的天气值
     */
    fun weatherValue(noise: Double): Double {
        val n = noise.finiteOr(0.5).coerceIn(0.0, 1.0)
        val expanded = ((n - 0.5) * WEATHER_CONTRAST + 0.5).coerceIn(0.0, 1.0)
        return expanded.pow(WEATHER_GAMMA)
    }

    /**
     * 形状（腐蚀）噪声抬高位指数（`CD_SHAPE_GAMMA`）。
     *
     * 0.40 次幂让腐蚀只挖掉真正的洞，而不是把整片云磨成薄雾。
     */
    const val SHAPE_GAMMA: Double = 0.40

    /**
     * 竖直半圆剖面：`1 − (2h^b − 1)²`，`h ∈ [0,1]` 是层内高度份额。
     *
     * 保留它是因为 `CloudProfileTest` 与旧记录仍按这个名字读；**产品路径已不再用它推覆盖度**
     * （2026-11-28 贴地实测：用它推时云只在 h≈0.14 一条窄带上成云、天顶 99.8% 是晴，
     * 见 [coverageShape]）。现在覆盖度用的是 [coverageShape]，它只用来描述"云有多底"。
     *
     * @param heightFraction 层内高度份额（0 = 云底，1 = 云顶；越界自动夹住）
     * @param bias 偏置指数，默认 [HEIGHT_BIAS]
     * @return 0..1 的高度权重
     */
    fun heightScale(heightFraction: Double, bias: Double = HEIGHT_BIAS): Double {
        if (!heightFraction.isFinite()) return 0.0
        val h = heightFraction.coerceIn(0.0, 1.0)
        val curve = 2.0 * h.pow(bias) - 1.0
        return (1.0 - curve * curve).coerceIn(0.0, 1.0)
    }

    /**
     * 覆盖度的竖直调制：`0.65 + 0.35·h`（与着色器 `cdCoverageShape` 同一条）。
     *
     * ## 为什么不是半圆（2026-11-28 贴地实测）
     *
     * 旧实现拿 [heightScale]（半圆）当覆盖度调制：`factor = 1 − 窗口·heightScale(h)`。
     * 半圆在 h≈0.14 才到 1、在云顶回到 0，于是**一条窄带里有云、上下都晴**；
     * 量到的是"天顶 99.8% 晴、只有低仰角一条云带"——云看着像挂在地平线上的一排棉絮，
     * 抬头就没了。真实积云是**整层竖向贯通**的：云底平、云体占满 650 m 厚。
     *
     * 现方案：覆盖度几乎不随高度变（0.65 → 1.0 的轻微抬升只让云底比云顶难成云一档），
     * 竖向形状交给 [densityProfile] —— 于是同一根柱子要么整根有云、要么整根是晴。
     *
     * @param heightFraction 层内高度份额（0..1）
     * @return 0.65..1.0
     */
    fun coverageShape(heightFraction: Double): Double {
        val h = if (heightFraction.isFinite()) heightFraction.coerceIn(0.0, 1.0) else 0.0
        return COVERAGE_SHAPE_BASE + (1.0 - COVERAGE_SHAPE_BASE) * h
    }

    /** [coverageShape] 在云底的取值：0.65 = 云底比云顶难成云 35%。 */
    const val COVERAGE_SHAPE_BASE: Double = 0.65

    /**
     * 半圆剖面的旧名（第一版实现用的就是它当最终剖面）。
     *
     * 保留别名只为让旧记录 / 旧测试仍然读得懂：**产品路径已改成
     * `heightScale`（推覆盖度窗口）+ [densityProfile]（最终剖面）两件事分工**。
     */
    fun verticalProfile(heightFraction: Double, bias: Double = HEIGHT_BIAS): Double =
        heightScale(heightFraction, bias)

    // ---- 竖向形态（2026-11-28：消掉层边界的水平面） ----

    /**
     * 云底渐入份额：0.06 × 厚度（低云 ≈ 39 m）。
     *
     * 层边界不能再是 `if` 一刀切 —— 剖面在云底是 0.25、云顶是 1.0，两端都不趋于 0；
     * 直接切就是一层"水平底面 / 顶面"。这个份额是**渐入 / 渐出的长度**，不是云量。
     */
    const val BASE_TAPER: Double = 0.06

    /** 云顶渐出份额：0.20 × 厚度（低云 ≈ 130 m）。云顶比云底软得多，才有"一团团"的轮廓。 */
    const val TOP_TAPER: Double = 0.20

    /** 云底高度起伏：±0.08 × 厚度（低云 ±52 m），由天气值（对流强度）推。 */
    const val BASE_WOBBLE_FRACTION: Double = 0.08

    /**
     * 云顶高度起伏：±0.25 × 厚度（低云 ±162 m、中云 ±300 m、高云 ±125 m）。
     *
     * 这一条是"云顶不规则"的主要来源：层顶不再是等高的平面，而是天气等值线。
     * 再大就会让云顶穿到上一层里去。
     */
    const val TOP_WOBBLE_FRACTION: Double = 0.25

    /**
     * 一层云在**某一列**里的竖向边界（米，相对平均球面）。
     *
     * 与 [CloudLayerSpec.bottomAltitudeM] / [CloudLayerSpec.topAltitudeM] 的区别：
     * 后者是名义层界（平坦的），这里的边界随天气值起伏 —— 强对流列长得高。
     *
     * @param bottomM 该列的云底（米）
     * @param topM 该列的云顶（米）
     */
    data class CloudColumnBounds(val bottomM: Double, val topM: Double) {

        /** 该高度在这根柱子内的归一化位置 `h ∈ [0, 1]`（越界夹住）。 */
        fun localFraction(altitudeM: Double): Double {
            if (!altitudeM.isFinite()) return 0.0
            val span = topM - bottomM
            if (!(span > 1e-3)) return 0.0
            return ((altitudeM - bottomM) / span).coerceIn(0.0, 1.0)
        }

        /** 该高度是否落在这根柱子里（含边界）。 */
        fun contains(altitudeM: Double): Boolean =
            altitudeM.isFinite() && altitudeM >= bottomM && altitudeM <= topM
    }

    /**
     * 一根柱子（一个天气值）的云底 / 云顶：`weather` 当"对流强度"。
     *
     * `weather` 的均值是 0.5（先扩对比度再抬高位，见 [WEATHER_CONTRAST] / [WEATHER_GAMMA]），
     * 所以 `(weather − 0.5) × 2 ∈ [−1, 1]` 均值 0，不会整体抬升或压低云层。
     *
     * @param layer 层参数（提供名义云底 / 厚度）
     * @param weatherValue 该列的天气值（0..1，[weatherValue] 的输出）
     * @return 该列的云底 / 云顶（米）；云底夹到 ≥ 0
     */
    fun columnBounds(layer: CloudLayerSpec, weatherValue: Double): CloudColumnBounds {
        val w = weatherValue.finiteOr(0.5).coerceIn(0.0, 1.0)
        val wobble = (w - 0.5) * 2.0
        val thickness = layer.thicknessM
        val bottom = (layer.bottomAltitudeM + wobble * thickness * BASE_WOBBLE_FRACTION).coerceAtLeast(0.0)
        val top = layer.topAltitudeM + wobble * thickness * TOP_WOBBLE_FRACTION
        return CloudColumnBounds(bottom, maxOf(top, bottom + 1e-3))
    }

    /**
     * 端点包络：`smoothstep(0, BASE_TAPER, h) × (1 − smoothstep(1 − TOP_TAPER, 1, h))`。
     *
     * `h` 必须是**逐列**份额（[CloudColumnBounds.localFraction]），不是名义份额：
     * 渐隐要发生在这一列自己的边界上，否则又变回一个平面。
     *
     * @param localFraction 该列内的归一化高度（0 = 该列云底，1 = 该列云顶）
     * @return 0..1；两端为 0、中段为 1
     */
    fun envelope(localFraction: Double): Double {
        val h = localFraction.finiteOr(0.0).coerceIn(0.0, 1.0)
        return (smoothStep01(0.0, BASE_TAPER, h) * (1.0 - smoothStep01(1.0 - TOP_TAPER, 1.0, h)))
            .coerceIn(0.0, 1.0)
    }

    /** `smoothstep(edge0, edge1, x)`；`edge1 ≤ edge0` 时退化为阶跃（防御坏参数）。 */
    private fun smoothStep01(edge0: Double, edge1: Double, x: Double): Double {
        if (!(edge1 > edge0)) return if (x >= edge1) 1.0 else 0.0
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0.0, 1.0)
        return t * t * (3.0 - 2.0 * t)
    }

    /**
     * 最终竖直密度剖面（tellux `DensityProfile`：`linear 0.75 + const 0.25`）。
     *
     * 线性项让云的上半部更实、下半部更透（云底薄、云顶厚），常数项保证云底不是完全透明。
     *
     * @param heightFraction 层内高度份额（0..1）
     * @return 0.25..1.0
     */
    fun densityProfile(heightFraction: Double): Double {
        val h = if (heightFraction.isFinite()) heightFraction.coerceIn(0.0, 1.0) else 0.0
        return 0.75 * h + 0.25
    }

    /**
     * 行星云量 → 覆盖度窗口（`pow(coverage, COVERAGE_GAMMA)`）。
     *
     * 两个量语义不同：行星 `coverage` 是"云占天空的比例"，链路的窗口参数是
     * `factor = 1 − 窗口 · heightScale`，要到 1 附近才有云。
     *
     * ## 为什么不是直接映射（2026-11-28 云面积标定，两次校正）
     *
     * tellux 的天气图是 worley 烘焙纹理（格心接近 1），我们的天气源是值噪声（均值 0.5）。
     * 直接映射 c = 0.44 时只有 4% 的天空成云（实测）；0.50 次幂过头，整片天 100% 不透光。
     * 正确判据是逐像素体积步进后的透射率（`cloud_march_probe.py`）：
     * 窗口 0.52 → 云 44% / 晴 43%，正是"云量 44%"该有的样子 ⇒ 指数 0.79。
     *
     * @param coverage 行星云量（0..1）
     * @return 覆盖度窗口（0..1）
     */
    fun coverageWindow(coverage: Double): Double {
        val c = if (coverage.isFinite()) coverage.coerceIn(0.0, 1.0) else 0.0
        return c.pow(COVERAGE_GAMMA).coerceIn(0.0, 1.0)
    }

    /**
     * 覆盖度重映射：`factor = 1 − coverage · shape`，再把 `weather` 从
     * `[factor, factor + 软宽]` 重映射到 `[0, 1]`。
     *
     * 这条是"云有洞"的关键：`shape` 越大窗口越往 0 挪，`weather` 的同一片低值区
     * 就会被压到 0（洞），高值区被抬到 1（实心块）。若换成 `density *= coverage`，
     * 云只会整体变淡、轮廓不变 —— 那是"雾"不是"云"。
     *
     * ## 软边是**绝对**宽度（2026-11-28 晚 C-D，不要改回 × 余量）
     *
     * 旧写法用 `滤宽 × 余量` 当分母：云底余量只有 0.24 时软边只剩 0.073，天气高出
     * 阈值一点点就饱和到 1 ⇒ 密度是 0/1 两值，云内的形状腐蚀与细节侵蚀全是空操作，
     * 画面上是一层密度均匀的壳（"一整片灰板"）。
     * 现在 `filterWidth` 就是天气值单位下的绝对软宽（低/中 0.20、高 0.30），
     * 与 tellux 的语义一致；[CloudDomeShaderParityTest] 逐值锁住两侧。
     *
     * @param weather 天气图值（0..1，一般取该层通道的噪声）
     * @param shape 形状噪声值（0..1，这里传的其实是 `coverageShape(h)`）
     * @param coverage 云量（0..1）：目标"云面积占天空比例"由它标定
     * @param filterWidth 绝对软边宽度（[CloudLayerSpec.filterWidth]）
     * @return 0..1 的覆盖度
     */
    fun coverageDensity(weather: Double, shape: Double, coverage: Double, filterWidth: Double): Double {
        val w = weather.finiteOr(0.0).coerceIn(0.0, 1.0)
        val s = shape.finiteOr(0.0).coerceIn(0.0, 1.0)
        val c = coverage.finiteOr(0.0).coerceIn(0.0, 1.0)
        val width = filterWidth.finiteOr(0.0).coerceIn(1e-4, 1.0)
        val lower = 1.0 - c * s
        val t = (w - lower) / width
        return t.coerceIn(0.0, 1.0)
    }

    /**
     * 细节侵蚀混权：`mix(pow(detail, 6), 1 − detail, remap(h, 0.2, 0.4))`。
     *
     * 云底（`h < 0.2`）用 `1 − detail`（絮状丝缕），云顶（`h > 0.4`）用 `pow(detail, 6)`
     * （蓬松的一团团）。中间 0.2→0.4 线性过渡，避免出现一条"忽然换质地"的横线。
     *
     * @param detail 细节噪声（0..1）
     * @param heightFraction 层内高度份额（0..1）
     * @return 0..1 的密度乘子
     */
    fun detailModifier(detail: Double, heightFraction: Double): Double {
        val d = detail.finiteOr(0.0).coerceIn(0.0, 1.0)
        val h = heightFraction.finiteOr(0.0).coerceIn(0.0, 1.0)
        val blend = remap(h, 0.2, 0.4)
        val top = d.pow(6.0)
        val bottom = 1.0 - d
        return (bottom + (top - bottom) * blend).coerceIn(0.0, 1.0)
    }

    /**
     * 细节侵蚀强度（C-D，2026-11-28 晚）：乘在 [detailModifier] 上，0.50 = 最强处只压一半。
     *
     * 旧的归一化写法 `(2d − 0.5m)/(1 − 0.5m)` 在密度饱和时同样是空操作；
     * 改成乘法后它才真的在云底啃出 167 m 的絮状缺口。与 `CD_DETAIL_CARVE` 逐值一致。
     */
    const val DETAIL_CARVE: Double = 0.50

    /**
     * 单瓣 Henyey-Greenstein 相函数（各向同性归一化：`1/4π` 已省略 —— 调用方只需相对值）。
     *
     * @param cosTheta 视线与光线夹角的余弦（-1 = 正对太阳看、1 = 太阳在正后方）
     * @param g 各向异性因子（-1..1）
     * @return 相函数值（≥ 0）
     */
    fun henyeyGreenstein(cosTheta: Double, g: Double): Double {
        val c = cosTheta.finiteOr(0.0).coerceIn(-1.0, 1.0)
        val gg = g.coerceIn(-0.999, 0.999)
        val denominator = 1.0 + gg * gg - 2.0 * gg * c
        if (denominator <= 1e-6) return 0.0
        val numerator = 1.0 - gg * gg
        return numerator / (4.0 * PI * denominator.pow(1.5))
    }

    /**
     * 双瓣 HG：`mix(hg(g₁), hg(g₂), 0.5)`。
     *
     * tellux 用 0.80 / −0.30，我们取 0.70 / −0.20（§1.1 表第 150 行）：
     * 前向峰更宽 ⇒ 云边更绒、逆光时的亮边不会缩成一个点。
     *
     * @param cosTheta 视线与光线夹角的余弦
     * @return 相函数值（≥ 0）
     */
    fun dualLobePhase(cosTheta: Double): Double {
        val forward = henyeyGreenstein(cosTheta, HENYEY_GREENSTEIN_FORWARD)
        val backward = henyeyGreenstein(cosTheta, HENYEY_GREENSTEIN_BACKWARD)
        return forward * HENYEY_GREENSTEIN_BLEND + backward * (1.0 - HENYEY_GREENSTEIN_BLEND)
    }

    /**
     * Powder 逆光暗边：`1 − exp(−2 · τ · strength · exponent)`。
     *
     * 物理含义：视线刚进入云时，前几步的散射被"自己挡住"，所以逆光看云边缘会发暗。
     * 返回 0 表示完全被压暗、1 表示不受影响。
     *
     * @param opticalDepth 视线方向的累计光学厚度（τ ≥ 0）
     * @return 光照乘子 0..1
     */
    fun powderFactor(opticalDepth: Double): Double {
        val tau = opticalDepth.finiteOr(0.0).coerceIn(0.0, 1e4)
        return (1.0 - exp(-2.0 * tau * POWDER_STRENGTH * POWDER_EXPONENT)).coerceIn(0.0, 1.0)
    }

    /**
     * 多次散射近似：`Σ_{i=0..n-1} a^i · exp(−τ · b^i)`（Hillaire 2015 的几何级数）。
     *
     * 为什么需要它：单次散射模型下，云厚处的光学厚度一大就黑成一块，
     * 而真实的厚云内部有多次散射，观感是"灰里透亮"。3 阶在片元预算内（§2.4）。
     *
     * @param opticalDepth 太阳方向的累计光学厚度（τ ≥ 0）
     * @param octaves 阶数（默认 [MULTIPLE_SCATTER_OCTAVES]）
     * @return 多次散射因子（0..Σa^i）
     */
    fun multipleScatterOctaves(opticalDepth: Double, octaves: Int = MULTIPLE_SCATTER_OCTAVES): Double {
        val tau = opticalDepth.finiteOr(0.0).coerceIn(0.0, 1e4)
        val count = octaves.coerceIn(1, 8)
        var sum = 0.0
        for (i in 0 until count) {
            sum += MULTIPLE_SCATTER_RATE.pow(i.toDouble()) * exp(-tau * MULTIPLE_SCATTER_EXTINCTION.pow(i.toDouble()))
        }
        return sum
    }

    /**
     * 线性重映射：`(x − lo) / (hi − lo)`，结果夹到 `[0, 1]`。
     *
     * @return 0..1；`hi ≤ lo` 时返回 0（防御性，不让坏参数产生 NaN）
     */
    fun remap(value: Double, low: Double, high: Double): Double {
        if (!value.isFinite() || !(high > low)) return 0.0
        val t = (value - low) / (high - low)
        return t.coerceIn(0.0, 1.0)
    }

    /**
     * 一层云在某个高度上的**合成密度**（把上面几条按 tellux 的顺序串起来）。
     *
     * 顺序固定，换顺序会改变观感：
     * 覆盖度（用半圆剖面推窗口）→ **形状腐蚀** → 细节侵蚀 → 空隙门控 → 剖面 × 密度尺度。
     *
     * **腐蚀这一步是"云团 vs 薄雾"的分界**：旧实现对 `shape` 只做温和乘权，
     * 结果是整片天空一层灰；tellux 用 `remap(density, (1 − shape)·形状振幅, 1)`
     * 把低值区整块挖掉，才有云间的空隙。
     *
     * @param layer 层参数
     * @param altitudeM 采样点高度（米，相对平均球面）
     * @param shapeNoise 形状（腐蚀）噪声（0..1，3.3 km 格）
     * @param weatherNoise 天气图该层通道的值（0..1，6.4 km 格）
     * @param detailNoise 细节噪声（0..1，167 m 格）
     * @param coverage 行星云量（0..1；内部经 [coverageWindow] 换算）
     * @return 密度（0 = 空，越大越实）
     */
    fun densityAt(
        layer: CloudLayerSpec,
        altitudeM: Double,
        shapeNoise: Double,
        weatherNoise: Double,
        detailNoise: Double,
        coverage: Double,
    ): Double {
        // 逐列云底 / 云顶：用天气值（对流强度）推，和着色器 `cdLayerDensity` 的顺序一致。
        // **先算 weather 再判边界**：边界本身就依赖 weather，不能再用名义层界早退
        // （那样云顶会被削平，正是 2026-11-28 那次"水平顶面"的形态）。
        val weather = weatherValue(weatherNoise)
        val column = columnBounds(layer, weather)
        if (!column.contains(altitudeM)) return 0.0
        val heightFraction = layer.heightFraction(altitudeM)
        val localFraction = column.localFraction(altitudeM)
        // 每层的云量份额：`coverage` 说的是整片天，三层各画一份会把面积并集推到满云
        // （见 `CloudLayerSpec.COVERAGE_SCALE_LOW` 的推导）。
        val window = coverageWindow(coverage) * layer.coverageScale
        // 两端抬高位与着色器 `cdNoiseChannels` 一致（`CD_WEATHER_GAMMA` / `CD_SHAPE_GAMMA`）：
        // 不抬时值噪声的格心 0.5 会被窗口阈值判成"空"，云面积只有 4%。
        // 先扩对比度再抬高位（`WEATHER_CONTRAST`）：三倍频平均会把分布压窄到阈值不可调。
        val shape = shapeNoise.finiteOr(0.0).coerceIn(0.0, 1.0).pow(SHAPE_GAMMA)
        val coverageValue =
            coverageDensity(weather, coverageShape(heightFraction), window, layer.filterWidth)
        if (coverageValue <= 0.0) return 0.0
        // 形状腐蚀是**乘法**（C-D）：`density *= 1 − erosion` ⇒ shape = 0 整块挖空。
        // 旧写法 `(d − erosion)/(1 − erosion)` 在密度饱和到 1 时恒等于 1（等于没做），
        // 云内因此没有任何团块 —— 与着色器 `cdLayerDensity` 第 2 步同式。
        val erosion = (1.0 - shape) * layer.shapeAmount
        val carved = (coverageValue * (1.0 - erosion)).coerceIn(0.0, 1.0)
        if (carved <= 0.0) return 0.0
        val eroded = if (layer.shapeDetailAmount > 0.0) {
            val modifier = detailModifier(detailNoise, heightFraction) * layer.shapeDetailAmount
            (carved * (1.0 - modifier * DETAIL_CARVE)).coerceIn(0.0, 1.0)
        } else {
            carved
        }
        // 端点包络作用在**逐列**份额上（两端渐隐），与着色器同序：包络 → 门控 → 剖面。
        // 2026-11-29：门控挪到**相对密度**（包络之后、剖面之前）上，见 [GAP_GATE_LOW]。
        // 剖面不能进相对密度：0.25–1.0 的剖面会把整层中部拖到门控线下。
        val shaped = (eroded * envelope(localFraction)).coerceIn(0.0, 1.0)
        return (shaped * gapGate(shaped) * densityProfile(heightFraction) * layer.densityScale)
            .coerceAtLeast(0.0)
    }

    /**
     * 空隙门控的起点：低于它的密度（云边薄雾）被压到零。
     *
     * 2026-11-28 贴地实测（三轮）：0.30/0.70 时三层连成"一整片云被"；抬到 0.45/0.85
     * 后云团分开，但薄纱没杀干净 —— `cloud debug 3` 量到 48% 天空有云、只有 10% 不透明，
     * 平均不透明度 15%，观感是一层灰纱。抬到 0.62/0.90 后晴天区回到 `1 − T = 0`、
     * 云区接近 1，才是真实积云的**双峰**分布。
     *
     * 2026-11-28 晚 C-D 再降到 0.10：那三轮都是在**二值密度**上标定的（门控实际在切
     * 天气阈值）。密度改成连续场后 0.62 会把 95% 的云一起砍掉；0.10/0.42 与
     * `cloudDome.glsl` 同名常量逐值一致，模型读数：并集 52.3%、晴 45.0%、实心 48.9%。
     *
     * ## 2026-11-29：门控挪到**相对密度**上（0.60 / 0.79）
     *
     * 0.10/0.42 那一版作用在"腐蚀后、未乘包络与剖面"的密度上，而低云 densityScale 只有
     * 0.2 —— 过门控的 0.10 落到消光上只剩 0.014，900 m 光程 τ ≈ 1，正好是半透明灰纱。
     * 实测：整片天顶被均匀灰纱盖住，云像素 `(180,185,193)` 比蓝天 `(155,192,245)` 更暗。
     * 现在门控作用在 `shaped = density·envelope`（1 = 本层最实），阈值才与"多实"直接挂钩。
     *
     * 剖面**不进**相对密度：0.25–1.0 的剖面会把整层中部一起拖到门控线下（低云中段
     * 剖面 0.625，实心柱也会被砍）。
     *
     * 阈值按 `cloud_layer_area_model.py`（GPU 步数 16/12/4）扫点定：
     * 0.38/0.70 → 晴 26%、云 64%（贴地截图实测：整片天是灰纱，一块蓝天都没有）；
     * 0.60/0.79 → 晴 51%、云(>0.5) 40%、实心 34%。
     * 关键在于门控要**压到 0**：掠射视线穿 3–5 km，连相对密度 0.3 的薄裙边都累到 α≈0.5，
     * 低尾不截断就永远没有蓝天。
     */
    const val GAP_GATE_LOW: Double = 0.72

    /** 空隙门控的终点：高于它的密度保持原值（与 `CD_GAP_GATE_HIGH` 逐值一致）。 */
    const val GAP_GATE_HIGH: Double = 0.86

    /**
     * 空隙门控：`density · smoothstep(GAP_GATE_LOW, GAP_GATE_HIGH, density)`。
     *
     * 为什么需要：腐蚀后的密度在云边是连续的 0→1 渐变，这些"薄雾"在 650 m 的光程上
     * 也能累到可观的光学厚度 —— 实测整片天空被抬到 150+ 亮度（像阴天）。
     * 门控之后，云间空隙回到天空底色，云团边缘仍然软但不是雾。
     *
     * @param density 0..1 的密度
     * @return 0..1，间隙处为 0
     */
    fun gapGate(density: Double): Double {
        val d = density.finiteOr(0.0).coerceIn(0.0, 1.0)
        val t = ((d - GAP_GATE_LOW) / (GAP_GATE_HIGH - GAP_GATE_LOW)).coerceIn(0.0, 1.0)
        return d * t * t * (3.0 - 2.0 * t)
    }

    /** 视方向与太阳方向（单位向量点积）→ 相函数值的便捷入口。 */
    fun phaseFor(viewDotSun: Double): Double = dualLobePhase(viewDotSun)

    /** `cos` 的便捷封装（片元里直接传点积，这里只用于单测读数）。 */
    fun cosineOf(angleRad: Double): Double = cos(angleRad)

    private fun Double.finiteOr(fallback: Double): Double = if (isFinite()) this else fallback
}
