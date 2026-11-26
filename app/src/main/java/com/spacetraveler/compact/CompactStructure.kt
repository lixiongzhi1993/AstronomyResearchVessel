package com.spacetraveler.compact

import com.spacetraveler.math.DoubleVec3
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 致密天体的**结构尺度**与两极射流的形状（纯函数，不碰 SDK、不读时钟）。
 *
 * ## 为什么需要"结构尺度"这一层（2026-11-26）
 *
 * 在此之前，中心天体的构图只有一个尺度：**光球半径**。抵达距离按
 * `d = R_光球 / sin(30°)` 反算（`SystemSkyLayout.arrivalDistanceAu`），所以任何天体
 * 抵达时本体都占满 60° 全角。对中子星这是错的：真实脉冲星的可辨识结构是
 * **沿磁轴伸出几十倍星体半径的两极射流**，本体只是中间的一小颗。
 * 只按本体定构图 ⇒ 本体的蓝面糊满窗，射流被挤出画面（这正是用户 2026-11-26 报的现象）。
 *
 * 于是把"看得见的结构有多大"单独表达成 [structureRadii]：
 * **单位是星体半径**，中子星取射流外包络，其余天体就是本体（1.0）。
 * - 构图（抵达距离 / 深度压缩）用 [framingRadii]（射流轴向长度，决定横向占屏）；
 * - 近域安全（不能插进房间）用 [structureRadii]（含锥口半径的外包络球）。
 *
 * ## 数字来源
 *
 * 全部取自预研子项目 `E:\pico\labs\pre_dev_celestial_lab` 的中子星外壳实现
 * （`descent/ShellBody.kt` 的 `JET_*` 常量，2026-11-13 的出图验收），
 * 只把"逐像素体积积分"换成"网格 + 加法混合"（本项目没有逐像素着色器入口，
 * 见 `gpu-dual-path.mdc`）。长度 48 倍半径是**显示约定**，不是物理上限：
 * 真实脉冲星喷流可延伸到上千倍甚至更多，取 48 是为了"一屏能装下整条射流"，
 * 与子项目的 124 倍半径起点是同一套构图意图。
 */
object CompactStructure {

    /**
     * 射流轴向长度（星体半径的倍数）。
     *
     * 48：子项目 `JET_OUTER_RADII` 的原值。**这是本轮唯一按观感可调的常量**：
     * 改它之后 [structureRadii] / 构图距离 / 网格长度会一起跟着变，不需要改别处。
     */
    const val JET_OUTER_RADII = 48.0

    /** 射流内端（半径倍数）：贴着光球往外长，不从球心画出来。 */
    const val JET_INNER_RADII = 1.02

    /**
     * 实心核的锥面正切（约 22°）。
     *
     * 毫秒自转把磁轴扫成一个锥，在画面尺度里密到分不出螺线，看起来就是实心的
     * —— 所以用"实心锥"而不是"一根细线"。
     */
    const val JET_CORE_TAN = 0.40

    /** 暗鞘的正切（约 30°）。核与鞘之间连续过渡，没有壳层。 */
    const val JET_SHEATH_TAN = 0.58

    /**
     * 远端弯折的最大偏角（弧度）。
     *
     * 0.28 ≈ 16°。蟹状星云与船帆座脉冲星喷流的远端都离开直线
     * （Begelman 1998, ApJ 493, 291；Hester 2008, ARA&A 46, 127）。
     */
    const val JET_KINK_RADIANS = 0.28

    /** 整条射流转过的圈数。0.85 圈让远端摆开，又不会绕成弹簧。 */
    const val JET_KINK_TURNS = 0.85

    /** 弯折中心线的折点数。固定次数 ⇒ 同一种子逐次相同。 */
    const val JET_SPINE_STATIONS = 18

    /** 射流截面的圆周分段数：网格与包络共用，否则两者算的不是同一个形状。 */
    const val JET_RING_SEGMENTS = 20

    /**
     * 结构的**外包络半径**（星体半径倍数）：网格上离原点最远的那一点到原点的距离。
     *
     * 不是简单的 `hypot(48, 0.58×48)`：远端锥口是一圈**矩形圆环**（垂直于弯曲的
     * 切线），环上最远点会比"半径落在过原点的垂面上"再多出一点；而且中心线是螺旋，
     * 切线并不严格沿径向。两者叠加约 +2.5%（55.5 → 56.9）。
     *
     * 深度压缩要用它保证"整个结构都在窗平面之外"：只用轴向 48 会让锥口在斜看时
     * 比窗平面更近、插进房间里；用 `|c| + r` 这种三角不等式上界又会多算 20%，
     * 把结构整体推得太近眼睛。
     */
    val structureRadii: Double = maxConeRadii(JET_SHEATH_TAN)

    /**
     * 是否画两极射流。
     *
     * 只有中子星。白矮星没有（它的磁场与自转不足以产生可画的射流），
     * 主序星 / 黑洞各有自己的结构（日冕 / 吸积盘），都不走这一层。
     */
    fun hasJets(kind: CompactStructureKind): Boolean = kind == CompactStructureKind.NEUTRON_STAR

    /**
     * 构图用的**横向半尺寸**（星体半径倍数）：射流尖端到轴的距离。
     *
     * 与 [structureRadii] 的区别：这个数配 `d = 横向半尺寸 / tan(θ)` 用，
     * 让"射流两端恰好落在目标半角上"（30° 时射流占满 60° 全角）；
     * 包络球会因此跑到画面四角之外，那是看不见的，也是允许的。
     */
    fun framingRadii(kind: CompactStructureKind): Double =
        if (hasJets(kind)) JET_OUTER_RADII else 1.0

    /**
     * 近域安全用的**外包络半径**（星体半径倍数）。
     *
     * 无射流的天体就是本体（1.0）；有射流的用 [structureRadii]。
     */
    fun envelopeRadii(kind: CompactStructureKind): Double =
        if (hasJets(kind)) structureRadii else 1.0

    /**
     * 由**本体**半角反算**结构**半角（度）：`tan(结构) = framingRadii × tan(本体)`。
     *
     * 射流亮度必须按这个角淡出，而不是按深度压缩用的"包络球半角"：
     * 包络球（[structureRadii] ≈ 72.9）比射流尖端（48）大得多，抵达时它的半角是 61°，
     * 直接喂给 [jetLevel] 会判成"已经在射流内部"而把射流整层关掉。
     *
     * @param kind 结构类型
     * @param bodyHalfAngleDegrees 本体（光球）半角（度）
     * @return 结构半角（度）；本体角非正或非有限时返回 0
     */
    fun structureHalfAngleDegrees(kind: CompactStructureKind, bodyHalfAngleDegrees: Double): Double {
        if (!bodyHalfAngleDegrees.isFinite() || bodyHalfAngleDegrees <= 0.0) return 0.0
        val radians = Math.toRadians(bodyHalfAngleDegrees.coerceAtMost(89.0))
        val tangent = kotlin.math.tan(radians) * framingRadii(kind)
        return Math.toDegrees(kotlin.math.atan(tangent))
    }

    /**
     * 射流在"结构半角"为 [structureHalfAngleDegrees] 时的亮度系数（0–1）。
     *
     * 两张画面需要它：
     * - 结构半角 < 30°：全亮（抵达与中距，射流是主体）；
     * - 30°–50°：线性淡出（飞船正在飞进射流里，网格面片会露出"管子内壁"，不如化成雾）；
     * - ≥ 50°：熄灭（已经在射流内部或贴着本体，只剩本体表面）。
     *
     * @param structureHalfAngleDegrees 结构外包络的半角（度）；非有限值按 0 处理（全亮）
     */
    fun jetLevel(structureHalfAngleDegrees: Double): Float {
        if (!structureHalfAngleDegrees.isFinite() || structureHalfAngleDegrees <= JET_FULL_LEVEL_DEG) {
            return 1f
        }
        if (structureHalfAngleDegrees >= JET_FADE_END_DEG) return 0f
        return ((JET_FADE_END_DEG - structureHalfAngleDegrees) /
            (JET_FADE_END_DEG - JET_FULL_LEVEL_DEG)).toFloat()
    }

    /** 射流保持全亮的最大结构半角（度）。 */
    const val JET_FULL_LEVEL_DEG = 30.0

    /** 射流完全熄灭的结构半角（度）：再近就是"在射流里面"了。 */
    const val JET_FADE_END_DEG = 50.0

    /**
     * 抵达构图用的**磁轴方向**：与来船方向垂直（磁赤道视角），方位由 [phaseRadians] 定。
     *
     * ## 为什么必须垂直
     *
     * 射流沿磁轴伸出 48 倍半径。若磁轴正对来船，玩家看到的是"一根管子迎面顶来"，
     * 两极射流的"展开"完全看不见；垂直时两条射流分列本体两侧，本体只占中间一小块
     * —— 这正是子项目 `DescentScene.shellLanding` 的构图（落在磁赤道上）。
     *
     * 方位角按种子给：同一颗中子星每次抵达都是"同一个侧向"，
     * 不同星则不会像同一颗（`algorithm-provenance.mdc` §3）。
     *
     * @param viewDirection 眼睛 → 天体中心的方向（不必归一）
     * @param phaseRadians 方位相位（弧度）；由天体种子派生
     * @return 单位磁轴；[viewDirection] 退化时返回 `+Y`
     */
    fun equatorViewAxis(viewDirection: DoubleVec3, phaseRadians: Double): DoubleVec3 {
        val length = sqrt(
            viewDirection.x * viewDirection.x +
                viewDirection.y * viewDirection.y +
                viewDirection.z * viewDirection.z,
        )
        if (!(length > 1e-9) || !length.isFinite()) return DoubleVec3(0.0, 1.0, 0.0)
        val forward = DoubleVec3(
            viewDirection.x / length,
            viewDirection.y / length,
            viewDirection.z / length,
        )
        // 参考轴与视线几乎平行时换一根，避免叉积退化（射流的"侧向"就没定义了）
        val helper = if (kotlin.math.abs(forward.y) < 0.9) {
            DoubleVec3(0.0, 1.0, 0.0)
        } else {
            DoubleVec3(1.0, 0.0, 0.0)
        }
        val right = crossOf(forward, helper)
        val up = crossOf(forward, right)
        val axis = right * cos(phaseRadians) + up * sin(phaseRadians)
        val axisLength = sqrt(axis.x * axis.x + axis.y * axis.y + axis.z * axis.z)
        if (!(axisLength > 1e-9) || !axisLength.isFinite()) return DoubleVec3(0.0, 1.0, 0.0)
        return DoubleVec3(axis.x / axisLength, axis.y / axisLength, axis.z / axisLength)
    }

    /** 叉积（`DoubleVec3` 没有自带，且 `compact` 不该依赖 `star` 的内部工具）。 */
    private fun crossOf(a: DoubleVec3, b: DoubleVec3): DoubleVec3 =
        DoubleVec3(a.y * b.z - a.z * b.y, a.z * b.x - a.x * b.z, a.x * b.y - a.y * b.x)

    /**
     * 正极中心线上轴向距离为 [axialRadii] 的点（单位：星体半径）。
     *
     * 偏角从 0 涨到 [JET_KINK_RADIANS]，所以近端贴着极点、远端离开直线。
     * 负极是同一个点取反（`p * -1`），不单独建一份。
     *
     * @param phaseRadians 弯折绕轴的起始相位（弧度）。由调用方用天体种子派生，
     *   同一个种子必须给出同一条射流（`algorithm-provenance.mdc` §3）
     * @param axialRadii 沿磁轴的距离（半径倍数）；内部夹到
     *   `[JET_INNER_RADII, JET_OUTER_RADII]`
     * @return 正极中心线上的点；入射非法时返回 `(0, JET_INNER_RADII, 0)`
     */
    fun centerline(phaseRadians: Double, axialRadii: Double): DoubleVec3 {
        if (!axialRadii.isFinite()) return DoubleVec3(0.0, JET_INNER_RADII, 0.0)
        val u = axialRadii.coerceIn(JET_INNER_RADII, JET_OUTER_RADII)
        val span = ((u - JET_INNER_RADII) / (JET_OUTER_RADII - JET_INNER_RADII)).coerceIn(0.0, 1.0)
        val kink = JET_KINK_RADIANS * span.pow(0.72)
        val azimuth = phaseRadians + JET_KINK_TURNS * 2.0 * PI * span
        val axial = u * cos(kink)
        val radial = u * sin(kink)
        return DoubleVec3(radial * cos(azimuth), axial, radial * sin(azimuth))
    }

    /**
     * 第 [station] 个折点沿磁轴的轴向距离（半径倍数）。
     *
     * 折点等距：`JET_INNER_RADII` → `JET_OUTER_RADII` 共 [JET_SPINE_STATIONS] 个。
     */
    fun stationAxialRadii(station: Int): Double {
        val last = JET_SPINE_STATIONS - 1
        val clamped = station.coerceIn(0, last)
        return JET_INNER_RADII +
            (JET_OUTER_RADII - JET_INNER_RADII) * clamped / last.toDouble()
    }

    /**
     * 中心线在 [axialRadii] 处的切向（单位向量，未取反）。
     *
     * 用解析式对 `u` 求导再归一化：`centerline` 的偏角与方位角都依赖 `u`，
     * 用差分会在折点处给出锯齿（[JET_SPINE_STATIONS] 只有 18 个点）。
     *
     * @param phaseRadians 弯折相位（弧度）
     * @param axialRadii 轴向距离（半径倍数）；内部夹到 `[JET_INNER_RADII, JET_OUTER_RADII]`
     */
    fun coneTangent(phaseRadians: Double, axialRadii: Double): DoubleVec3 {
        val u = axialRadii.coerceIn(JET_INNER_RADII, JET_OUTER_RADII)
        val span = ((u - JET_INNER_RADII) / (JET_OUTER_RADII - JET_INNER_RADII)).coerceIn(0.0, 1.0)
        val kink = JET_KINK_RADIANS * span.pow(0.72)
        val azimuth = phaseRadians + JET_KINK_TURNS * 2.0 * PI * span
        val dKink = JET_KINK_RADIANS * 0.72 *
            span.coerceAtLeast(1e-4).pow(-0.28) /
            (JET_OUTER_RADII - JET_INNER_RADII)
        val dAzimuth = JET_KINK_TURNS * 2.0 * PI /
            (JET_OUTER_RADII - JET_INNER_RADII)
        val cosK = cos(kink)
        val sinK = sin(kink)
        val cosA = cos(azimuth)
        val sinA = sin(azimuth)
        // d/du [u·cos k, u·sin k·cos a, u·sin k·sin a]
        val dx = sinK * cosA + u * cosK * dKink * cosA - u * sinK * sinA * dAzimuth
        val dy = cosK - u * sinK * dKink
        val dz = sinK * sinA + u * cosK * dKink * sinA + u * sinK * cosA * dAzimuth
        val length = sqrt(dx * dx + dy * dy + dz * dz)
        if (!(length > 1e-9) || !length.isFinite()) return DoubleVec3(0.0, 1.0, 0.0)
        return DoubleVec3(dx / length, dy / length, dz / length)
    }

    /**
     * 给一个切向配一对正交的环向基（都单位化、与切向正交）。
     *
     * 参考轴选 `Y`，`Y` 与切向几乎平行时改 `X`：射流近端几乎沿 Y，不换轴会让
     * 叉积退化、整圈顶点塌成一点。
     */
    fun coneFrame(tangent: DoubleVec3): Pair<DoubleVec3, DoubleVec3> {
        val helper = if (kotlin.math.abs(tangent.y) < 0.9) {
            DoubleVec3(0.0, 1.0, 0.0)
        } else {
            DoubleVec3(1.0, 0.0, 0.0)
        }
        val a = crossOf(tangent, helper).normalizedOr(DoubleVec3(1.0, 0.0, 0.0))
        val b = crossOf(tangent, a).normalizedOr(DoubleVec3(0.0, 0.0, 1.0))
        return a to b
    }

    /**
     * 锥面上第 [segment] 段（共 [JET_RING_SEGMENTS] 段）的**环向单位向量**。
     *
     * @param phaseRadians 弯折相位（弧度）
     * @param axialRadii 轴向距离（半径倍数）
     * @param segment 环向序号（0 … `JET_RING_SEGMENTS - 1`）
     */
    fun ringDirection(phaseRadians: Double, axialRadii: Double, segment: Int): DoubleVec3 {
        val (sideA, sideB) = coneFrame(coneTangent(phaseRadians, axialRadii))
        val angle = 2.0 * PI * segment / JET_RING_SEGMENTS
        return (sideA * cos(angle) + sideB * sin(angle)).normalized()
    }

    /**
     * 锥面上一点（单位 = 星体半径，正极）。
     *
     * 网格与包络都走这一条公式，所以"包络能包住网格"不需要靠容差。
     *
     * @param phaseRadians 弯折相位（弧度）
     * @param axialRadii 轴向距离（半径倍数）
     * @param radiusTan 锥面正切（[JET_CORE_TAN] 或 [JET_SHEATH_TAN]）
     * @param segment 环向序号
     */
    fun conePoint(phaseRadians: Double, axialRadii: Double, radiusTan: Double, segment: Int): DoubleVec3 =
        centerline(phaseRadians, axialRadii) +
            ringDirection(phaseRadians, axialRadii, segment) * (radiusTan * axialRadii)

    /**
     * 锥面（单极）网格顶点的**最大原点距**：用连续圆环的解析最远点，不用采样。
     *
     * `|c + r·n|² = |c|² + r² + 2r·(c·n)`，`n` 在过 `c` 且垂直切线的平面内转一圈，
     * 所以最大值取在 `n` 与 `c` 垂直分量同向时：`sqrt(|c|² + r² + 2r·|c_perp|)`。
     *
     * 中心线是绕 Y 的螺旋，`|c_perp|` 只随 `u` 变、不随相位变，所以包络与种子无关。
     *
     * @param radiusTan 锥面正切
     */
    private fun maxConeRadii(radiusTan: Double): Double {
        var farthest = JET_INNER_RADII
        for (station in 0 until JET_SPINE_STATIONS) {
            val axial = stationAxialRadii(station)
            val center = centerline(0.0, axial)
            val tangent = coneTangent(0.0, axial)
            val perpendicular = (center - tangent * center.dot(tangent)).length()
            val radius = radiusTan * axial
            val reach = sqrt(center.lengthSquared() + radius * radius + 2.0 * radius * perpendicular)
            if (reach > farthest) farthest = reach
        }
        return farthest
    }

    /** 归一化；长度退化时返回 [fallback]（`DoubleVec3.normalized` 会返回零向量）。 */
    private fun DoubleVec3.normalizedOr(fallback: DoubleVec3): DoubleVec3 {
        val length = length()
        if (!(length > 1e-12) || !length.isFinite()) return fallback
        return this / length
    }

    /** 射流沿长度方向的亮度衰减（1 = 近端最亮，0 = 外端）。
     *
     * `1 / (0.55 + 0.045·(u−1))` 让远端比近端暗约 2.6 倍；最后 10 个半径线性收到 0，
     * 网格端面因此不会出现一条硬边。与子项目 `jetFalloff` 同一口径。
     *
     * @param axialRadii 沿磁轴的距离（半径倍数）
     */
    fun falloff(axialRadii: Double): Double {
        if (!axialRadii.isFinite()) return 0.0
        val u = axialRadii.coerceIn(JET_INNER_RADII, JET_OUTER_RADII)
        val distanceFalloff = 1.0 / (0.55 + 0.045 * (u - JET_INNER_RADII))
        val endFade = 1.0 - smoothstep(JET_OUTER_RADII - 10.0, JET_OUTER_RADII, u)
        return (distanceFalloff * endFade).coerceIn(0.0, 1.0)
    }

    /** 平滑插值：`x ≤ edge0` 返回 0，`x ≥ edge1` 返回 1，中间三次平滑。 */
    private fun smoothstep(edge0: Double, edge1: Double, x: Double): Double {
        if (!(edge1 > edge0)) return if (x >= edge1) 1.0 else 0.0
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0.0, 1.0)
        return t * t * (3.0 - 2.0 * t)
    }

    /** 圆周率（这里只用于相位，避开对 `kotlin.math.PI` 的常量折叠差异）。 */
    private const val PI = 3.141592653589793
}

/**
 * 结构尺度的**类型**：决定有没有射流、包络多大。
 *
 * 独立于 `universe.SkyBodyKind` / `universe.SystemCenterKind`，是为了让
 * `compact` 包不反向依赖领域类型（`modular-decoupling.mdc` 的依赖方向）；
 * 映射只在调用方的一处 `when` 里做。
 */
enum class CompactStructureKind {

    /** 主序星：结构就是本体，日冕另有 `StarCorona` 一层。 */
    MAIN_SEQUENCE,

    /** 白矮星：小而热，平滑高温面，**没有射流**。 */
    WHITE_DWARF,

    /** 中子星：平滑高温面 + 沿磁轴的两极射流。 */
    NEUTRON_STAR,

    /** 黑洞：结构是吸积盘（`blackhole` 包），不走射流。 */
    BLACK_HOLE,
}
