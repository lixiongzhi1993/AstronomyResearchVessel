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
 * 最初的网格与衰减口径取自预研子项目 `E:\pico\labs\pre_dev_celestial_lab` 的中子星外壳实现
 * （`descent/ShellBody.kt` 的 `JET_*` 常量，2026-11-13 的出图验收），只把"逐像素体积积分"
 * 换成"网格 + 加法混合"（本项目没有逐像素着色器入口，见 `gpu-dual-path.mdc`）。
 *
 * **2026-12-06 第七轮：照参照图重做**（负责人给了实拍 / 示意图，见
 * `docs/changes/2026-12-06-neutron-star-jet-reference-style.md`）。
 *
 * 前六轮一直在调"一根管子 + 末端突然张开一把伞"的几何参数（10%→4% 尾段、3→9 倍放粗），
 * 但参照图的形态是另一套语言：**一根极细极亮、几乎笔直的脊柱，外面缠着几条柔软、
 * 互相穿插、末端逐渐化开的丝**。所以这一版不再是"单层锥面 + 尾段放大"，而是：
 *
 * | 层 | 是什么 | 负责的观感 |
 * | --- | --- | --- |
 * | 脊柱 [spineRadiusRadii] | 直径 ≈ 长度 / 76 的细管 | "极细极亮的一根针" |
 * | 羽 [plumeStrandCenter] | 6 条绕轴的细丝，轴环半径从 0 连续长到 [JET_PLUME_COLLAR_TIP_RADII] | "越往外越散、末端化开的丝" |
 *
 * 两条关键结论（都来自参照图的实测剖面，见该报告的 §2）：
 *
 * 1. **张开必须是连续的**：参考图里半宽从 2.5 px 一路涨到 30 px（约 12 倍），
 *    中间没有"恒定段 → 突张"的台阶；
 * 2. **亮度必须随距离衰减**：峰值 242 → 31，而半宽在同步变大 —— 即"面亮度 ∝ 1/宽度"。
 *
 * 长度 144 倍是**显示约定**，不是物理上限：真实脉冲星喷流可延伸到上千倍，
 * 取 144 是为了"一屏能装下整条射流，同时本体只剩一个小点"。
 */
object CompactStructure {

    /**
     * 射流轴向长度（星体半径的倍数）。
     *
     * **48 → 144（2026-12-06，用户口径「两极抛射射线应该更长，当前的 3 倍」）**。
     *
     * 长度翻三倍之后，抵达距离 `d = 结构半径 / tan30°` 也跟着翻三倍，所以射流仍然占满
     * 60° 全角，**变的是射流与本体之间的比例**：本体角径从 0.69° 掉到 ≈0.18°（视直径
     * ≈0.36°）—— 这正是"更长"在画面上唯一能表达的方式（窗口角宽是固定的）。
     *
     * 这是**唯一按观感可调的常量**：改它之后 [structureRadii]（含尾拖半径）/ 构图距离 /
     * 网格长度 / 尾段折点间距都跟着变，不需要改别处。
     */
    const val JET_OUTER_RADII = 144.0

    /** 射流内端（半径倍数）：贴着光球往外长，不从球心画出来。 */
    const val JET_INNER_RADII = 1.02

    /**
     * **脊柱半径**（星体半径倍数）：0.50 ⇒ 直径 1.0 R。
     *
     * 参照图的实测比例是「脊柱宽度 / 可见长度 ≈ 0.006–0.018」，取中值 ⇒
     * `144 R × 0.013 ≈ 1.9 R` 直径 —— 但那是**长曝光照片**上晕开之后读到的宽度，
     * 不能直接当管径用：加法混合会在管壁外再糊一层亮边，实测管半径 0.95 R
     * （直径 1.9 R ≈ 13 px）的脊柱在舷窗上是一条发光棒，与参照图那根"针"明显不同。
     *
     * 0.50 R（直径 1.0 R ≈ 7 px）是**先按几何画细、再让混合去晕开**：
     * 屏幕上最终读到的宽度回到 1.5–2 R，与参照图的测量值对得上，
     * 而几何本身仍是细的，丝状羽才有对比可衬。
     *
     * 前六轮停在 0.95 R：那是配"末端突然张伞"的形态用的，脊柱要撑住画面。
     * 参照图里脊柱全程都细，靠稀疏的丝去衬，粗细对比才立得住；
     * 脊柱一粗，丝就只是"管壁上的花纹"。
     */
    const val JET_SPINE_RADII = 0.50

    /**
     * 脊柱**末端羽毛化**占全长的比例：7%。
     *
     * 参照图的细线不是被一刀切断，而是逐渐没入丝里。0.07 = 最后 10 R 用 `smoothstep`
     * 把半径收到 0；不收的话开口的管端会出现一条硬边（加法混合下就是一圈亮环）。
     * 取太大（>0.15）会把"针"读成"锥"。
     */
    const val JET_SPINE_FEATHER_SHARE = 0.07

    /**
     * 根部**线性涨到满粗**的长度（占全长比例）与起始半径比例。
     *
     * 负责人 2026-12-06 第三轮口径：「抛射起始位置需要近似线性的，抛射射线粗细线性变化到
     * 一定的尺度时不再线性变化，保持此尺度到近 90% 位置」。
     *
     * - 起点半径 = 脊柱的 12%（0.11 R）—— 射流从极点"长出来"，
     *   不从一根比星体还粗的圆盘开始；
     * - 从起点到 28% 长度（≈40 R）**严格线性**涨到满粗，之后**恒定**到羽化起点。
     *
     * 这两条线在 28% 处相交成一个"肩"（斜率不连续），那是**要求本身**：
     * 线性段结束就"不再线性变化"，不做平滑过渡。
     */
    const val JET_NOZZLE_SPAN = 0.28

    const val JET_NOZZLE_RADIUS_SHARE = 0.12

    /**
     * **脊柱中心线蛇形的振幅**（弧度，2.47°）。
     *
     * 参照图的中心线不是"单调弯过去"，而是一条**有反向的起伏**：正偏 → 过轴 → 负偏 → 回轴。
     * 用局部倾角 `k(span)` 的正弦表达（`centerline` 里 `radial = u·sin k`），
     * 峰值横向偏移 ≈ `144 R × 0.022`（参照图实测 9.6 px / 440 px ≈ 2.2% 长度）⇒
     * `A ≈ 0.043 rad`。取 0 变成一根机械直棒；取 >0.06 会与羽的散开抢视觉重点。
     */
    const val JET_SNAKE_AMPLITUDE_RADIANS = 0.043

    /**
     * 蛇形一个完整波长的长度（占全长比例）：0.60。
     *
     * 参照图的零点在 s = 144 / 440 = 0.327 与 276 / 440 = 0.627，两个零点间距就是一个半波长
     * ⇒ 全波长 0.60 长度。峰值在 0.52（s ≈ 228 px）处最负 —— 与实测的 −9.6 px 对应。
     */
    const val JET_SNAKE_PERIOD_SPAN = 0.60

    /** 蛇形的第一个零点（占全长比例）：0.327（参照图 144 px / 440 px）。 */
    const val JET_SNAKE_ZERO_SPAN = 0.327

    /** 蛇形在根部淡入的长度（占全长比例）：前 10% 用 `smoothstep` 起坡，极点处严格贴轴。 */
    private const val JET_SNAKE_FADE_END = 0.10

    /** 脊柱的方位总圈数：0.35 圈，只让"轻微偏转"的方向缓慢旋转。 */
    const val JET_STRAIGHT_TURNS = 0.35

    // ---------------------------------------------------------------- 羽（plume）

    /**
     * 羽**开始离开轴线**的位置（占全长比例）：0.26。
     *
     * 参照图里"分叉"在约 40% 长度处才肉眼可辨，但丝从更早就已缓慢偏轴；
     * 0.26 让分叉有个平缓起点，不会在某个折点上突然出现 6 根管。
     */
    const val JET_PLUME_START_SPAN = 0.26

    /**
     * 羽的**末端轴环半径**（星体半径倍数，即丝的中心到轴的距离）：5.2 R。
     *
     * 参照图实测「羽半宽 / 可见长度 ≈ 0.034」⇒ `144 × 0.034 ≈ 4.9 R`。
     * 取 5.2 略宽一点，是为了在 2160 px 舷窗上仍有 ≈70 px 的可辨宽度；
     * 再宽就会盖住"细长"的主印象 —— 上一版 17.4 R 的那把伞正是这个问题。
     */
    const val JET_PLUME_COLLAR_TIP_RADII = 5.2

    /**
     * 单条丝的**管半径**（星体半径倍数）：1.05。
     *
     * 参照图里单条丝宽约 2–4 px / 可见长度 440 px ⇒ 比例 0.005–0.009 ⇒ 0.7–1.3 R 直径。
     * 0.5 R（直径 1.0 R）时，舷窗上每条丝只有 4–5 px，六条之间的空隙比丝还宽：
     * 模拟器剖面里 FWHM 从根部到末端一直卡在 5 px，读不出"轮廓连续变宽"这个参照图的主特征。
     * 1.05 R 后 FWHM 连续涨到 **28 px**（`模拟器已验证`，2026-12-06 第七轮）。
     */
    const val JET_PLUME_STRAND_RADII = 1.05

    /** 丝的条数：6。参照图能数出 4–6 条；再多会在 70 px 的宽度里糊成一片。 */
    const val JET_PLUME_STRAND_COUNT = 6

    /**
     * 轴环半径的生长幂次：`t^1.15`（`t` = 羽内进度）。
     *
     * 略大于 1 ⇒ 根部几乎不动、越往外越快，与参照图"半宽随距离近线性增长、
     * 末端加速"的实测剖面一致（见变更报告 §2）。
     */
    const val JET_PLUME_WIDEN_EXPONENT = 1.15

    /**
     * 羽的总扭角（圈）：0.5。
     *
     * 负责人 2026-12-06 第六轮要"旋转半圈"；参照图也能看出丝在沿长度缓慢缠绕。
     * 扭角只作用在**方位**上，丝同时沿轴环继续外扩，所以是锥螺旋而不是原地打转。
     */
    const val JET_PLUME_TWIST_TURNS = 0.5

    /** 扭角的时间幂次：`t^1.2`，起点不突拧（与脊柱的 `smoothstep` 起坡相接）。 */
    const val JET_PLUME_TWIST_EXPONENT = 1.2

    /**
     * 丝的**径向编织幅度**：0.32。
     *
     * 每条丝的轴环半径乘 `1 ± 0.32·sin(2π(1.7·t + k/K))`，相邻丝相位差 1/6 圈，
     * 于是它们沿长度互相穿插 —— 读成"缠绕的丝"，而不是"6 根平行管"。
     * 参照图的丝确实在交叉，这是"柔软"的主要来源。
     *
     * 0.20 → 0.32：±20% 只让丝贴着轴环轻微起伏，投影上仍像三条平行线；
     * 0.32 才让相邻丝真正换位（±1.7 R 的横向摆动），读得出"编织"。
     */
    const val JET_PLUME_WEAVE = 0.32

    /** 编织的轴向波数：1.7 次往返。再多会在 70 px 宽度里抖成锯齿。 */
    const val JET_PLUME_WEAVE_WAVES = 1.7

    /**
     * 丝的**长短错落**：0.22。
     *
     * 第 k 条丝在 `1 − 0.22·k/(K−1)` 处结束（即 0.78–1.00），
     * 于是末端不是一圈齐口，而是长短不一的羽梢 —— 参照图的尾端正是这样。
     * 取 0 会让 6 条丝在同一高度齐齐断开，一眼看出是程序生成的。
     */
    const val JET_PLUME_STAGGER = 0.22

    /** 脊柱的折点数：34（间距 4.2 R；脊柱几乎笔直，够用）。 */
    const val JET_SPINE_STATIONS = 34

    /** 羽的折点数：30（间距 4.8 R；丝是螺旋，比脊柱略密才不会折成折线）。 */
    const val JET_PLUME_STATIONS = 30

    /**
     * 单条丝截面的圆周分段数：6。
     *
     * 丝直径 ≈ 7 px，6 边已看不出多边形；比脊柱的 20 段省 2/3 顶点
     * （6 条丝 × 30 折点 × 6 段 × 2 极 = 2160 顶点，与原来的一层锥面同量级）。
     */
    const val JET_PLUME_TUBE_SEGMENTS = 6

    /**
     * 脊柱**方位**起转的两个端点（归一化位置）。
     *
     * `0.55 → 1.00`：前 55% 方位不转 ⇒ 整段蛇形落在**同一个平面**内（投影上读得出 S 形）；
     * 之后方位缓慢转 [JET_STRAIGHT_TURNS] 圈，读成"轻微螺旋偏转"。
     * 注意这条只管方位；中心线的起伏由 [JET_SNAKE_AMPLITUDE_RADIANS] 那一组常量决定。
     */
    private const val STRAIGHT_RAMP_START = 0.55

    private const val STRAIGHT_RAMP_END = 1.0

    /**
     * 脊柱的**面亮度**（顶点色 0–1）：0.92。
     *
     * 0.86 → 0.92（2026-12-06 第七轮）：参照图的脊柱是**饱和白**（峰值 249/255），
     * 而 0.92 × 核色 `(0.55, 0.78, 1.00)` × 两壁 ⇒ `(1.01, 1.44, 1.84)`，
     * 三通道全部削顶 ⇒ 读数就是"白热的一根针"，这也正是"不透明"在加法混合下
     * 唯一能被表达的形态。
     */
    const val JET_SPINE_LEVEL = 0.92

    /**
     * **亮结**（knot）峰值：1.00，位置 [JET_KNOT_SPAN] = 0.58，宽 [JET_KNOT_RAMP]。
     *
     * 参照图在脊柱中段有一个明显的加亮节点；物理上对应脉冲星射流的 knot
     * （Crab / M87 都有观测到这个特征）。峰值只能写到 1.0（顶点色上限），
     * 所以它靠"比中段 0.92 高 9%"和上下坡的对比读出来。
     */
    const val JET_KNOT_LEVEL = 1.0

    const val JET_KNOT_SPAN = 0.58

    const val JET_KNOT_RAMP = 0.10

    /**
     * 脊柱**末端亮度**（顶点色 0–1）：0.34。
     *
     * 参照图的峰值从根部 242 掉到远端 31（≈ 1/8），而半宽同时涨了 12 倍 ——
     * 面亮度 ∝ 1/宽度（Blandford & Königl 1979 的锥形喷流口径）。
     * 我们的脊柱几乎不变粗，所以这条衰减只能显式写：从 [JET_SPINE_DECAY_START]
     * 起按 `smoothstep` 从 1 掉到 `0.34 / 0.92 ≈ 0.37`，让脊柱"融进"羽里，
     * 而不是在末端被一刀切断。
     */
    const val JET_SPINE_TIP_LEVEL = 0.34

    /** 脊柱开始衰减的位置（占全长比例）：0.72。之前严格保持亮结 / 中段亮度。 */
    const val JET_SPINE_DECAY_START = 0.72

    /**
     * 射流截面的圆周分段数：脊柱网格与包络共用，否则两者算的不是同一个形状。
     *
     * 20 → 28（2026-12-06 第七轮）：脊柱收到 0.5 R（≈7 px 直径）后，20 边形单边弦长
     * 1.1 px，射流随机体缓慢旋转时会看出多边形抖动；28 边形降到 0.78 px，看不出。
     * 羽的每一条丝另有 [JET_PLUME_TUBE_SEGMENTS]（6 段），不受这条影响。
     */
    const val JET_RING_SEGMENTS = 28

    /**
     * 结构的**外包络半径**（星体半径倍数）：网格上离原点最远的那一点到原点的距离。
     *
     * 不是简单的 `hypot(144, 6)`：羽的轴环是一圈**垂直于弯曲切线的圆环**，
     * 环上最远点会比"半径落在过原点的垂面上"再多出一点；而且丝是螺旋，切线不严格沿径向。
     *
     * 深度压缩要用它保证"整个结构都在窗平面之外"：只用轴向 144 会让羽梢在斜看时
     * 比窗平面更近、插进房间里；用 `|c| + r` 这种三角不等式上界又会多算，
     * 把结构整体推得太近眼睛（画面里射流会顶到脸上）。
     */
    val structureRadii: Double = maxJetRadii()

    /**
     * 是否画两极射流。
     *
     * 只有中子星。白矮星没有（它的磁场与自转不足以产生可画的射流），
     * 主序星 / 黑洞各有自己的结构（日冕 / 吸积盘），都不走这一层。
     */
    fun hasJets(kind: CompactStructureKind): Boolean = kind == CompactStructureKind.NEUTRON_STAR

    /**
     * 构图用的**横向半尺寸**（星体半径倍数）。
     *
     * 这个数配 `d = 半尺寸 / tan(θ)` 用，让"整个结构恰好落在目标半角上"
     * （30° 时铺满 60° 全角）。
     *
     * **2026-12-06 起用 [structureRadii]（包络），不再用轴向长度**：尾拖的锥口半径
     * 在末端涨到 36.7 R，轴向 144 会让尾拖四角溢出到 36° 半角（30° 之外）；
     * 而且 [structureHalfAngleDegrees] 也用同一个数 —— 若构图按 144、包络却是 180.7，
     * 抵达时算出的"结构半角"会是 36°，[jetLevel] 直接判成 0.7（射流还没看就先暗掉 30%）。
     */
    fun framingRadii(kind: CompactStructureKind): Double =
        if (hasJets(kind)) structureRadii else 1.0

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
     * [framingRadii] 与 [structureRadii] 现在是同一个数（包络 180.7 R），所以抵达时
     * 结构半角正好回到构图用的 30°，[jetLevel] 判成全亮 —— 三者必须共用同一个数，
     * 否则会出现"抵达时射流已经暗掉 30%"或"整层被关掉"的错判。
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
     * 射流在**本体**半角为 [bodyHalfAngleDegrees] 时的亮度系数（0–1）。
     *
     * ## 为什么吃「本体半角」而不是「结构半角」（2026-12-06 改口径）
     *
     * 旧实现吃的是 `structureHalfAngleDegrees(kind, 本体角)`（`tan(结构) = framingRadii × tan(本体)`），
     * 它在**远场摆位按包络半径**的那套里是必要的：那时本体角被钉在 0.4°，
     * 结构角是唯一随距离变化的量。但包络摆位让本体的角径从约 1,900 km 起就冻结
     * （越靠近越画不出来），于是出现"贴近时射流还在、本体却不变"的错配
     * （2026-12-06 实测：离面 20 km 与 1 m 是同一幅画面）。
     *
     * 改成按本体半径摆位之后，本体角**就是**物理角，射流也按 144 R 与本体同比缩放，
     * 结构角与本体角不再各自独立 —— 再经过 `framingRadii` 换算只会把门槛挪到
     * "本体还只有 0.4°" 的位置，导致射流在画面还空着的时候就熄灭。
     *
     * 所以门槛直接按本体角给：
     *
     * - `< 25°`：全亮（射流是主体，本体是中间一颗）；
     * - `25°–45°`：线性淡出到 [JET_NEAR_LEVEL]（射流尖端已扫出画面，网格内壁开始露馅）；
     * - `≥ 45°`：**不再归零**，停在 [JET_NEAR_LEVEL]（近域档）。
     *
     * ## 为什么不归零（2026-12-06 负责人口径「贴脸也要看得见射流根部」）
     *
     * 45° 之后窗面交给 T2 曲壳带逐纹素画光球，T2 接管点约 59°。
     * 旧的"45° 归零"会让射流在**接管之前**就整条消失，于是近景只剩一张"发光地面"，
     * 玩家看不出自己贴着中子星的磁极。改成保留 0.55 档之后：
     *
     * - 射流贴地的那一段会被 T2 窗面的**不透明纹素**遮住（未命中地表的纹素 `alpha = 0`），
     *   不需要额外遮挡逻辑；
     * - 露在地平线以上的**根部光柱**照常绘制，这就是"贴脸看得见的射流根部"。
     *
     * 0.55 与 [StarExposure.CLOSE_SURFACE_GAIN] 同档：近景整体压暗一档，
     * 射流与光球才不会一边满亮一边压暗（2026-12-06 实测表面亮度跳变 2.4 倍的教训）。
     *
     * @param bodyHalfAngleDegrees 本体（光球）半角（度）；非有限值按 0 处理（全亮）
     */
    fun jetLevel(bodyHalfAngleDegrees: Double): Float {
        if (!bodyHalfAngleDegrees.isFinite() || bodyHalfAngleDegrees <= JET_FULL_LEVEL_DEG) {
            return 1f
        }
        if (bodyHalfAngleDegrees >= JET_FADE_END_DEG) return JET_NEAR_LEVEL
        val fade =
            ((JET_FADE_END_DEG - bodyHalfAngleDegrees) /
                (JET_FADE_END_DEG - JET_FULL_LEVEL_DEG)).toFloat()
        return JET_NEAR_LEVEL + (1f - JET_NEAR_LEVEL) * fade
    }

    /** 射流保持全亮的最大**本体**半角（度）。 */
    const val JET_FULL_LEVEL_DEG = 25.0

    /** 射流淡出到近域档的**本体**半角（度）：再近本体已经铺满窗口。 */
    const val JET_FADE_END_DEG = 45.0

    /**
     * 近域档射流亮度（0–1）：45° 以上不再归零，留在这一档给 T2 窗面当"根部光柱"。
     *
     * 与 [StarExposure.CLOSE_SURFACE_GAIN] 取同一个数，两处一起改（近景统一压暗一档）。
     */
    const val JET_NEAR_LEVEL = 0.55f

    /**
     * 抵达构图用的**磁轴方向**：与来船方向垂直（磁赤道视角），方位由 [phaseRadians] 定。
     *
     * ## 为什么必须垂直
     *
     * 射流沿磁轴伸出 144 倍半径。若磁轴正对来船，玩家看到的是"一根管子迎面顶来"，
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
     * 归一化位置：`u = 星体半径倍数` → `span`（0 = 射流内端，1 = 外端）。
     *
     * 所有形状曲线（偏角、方位、半径放粗）都以它为单位，**不是以半径倍数为单位** ——
     * 改 [JET_OUTER_RADII] 时形状不会跟着变形，只是拉长。
     *
     * @param axialRadii 沿磁轴的距离（半径倍数）；内部夹到 `[JET_INNER_RADII, JET_OUTER_RADII]`
     */
    fun spanOf(axialRadii: Double): Double {
        if (!axialRadii.isFinite()) return 0.0
        return ((axialRadii.coerceIn(JET_INNER_RADII, JET_OUTER_RADII) - JET_INNER_RADII) /
            (JET_OUTER_RADII - JET_INNER_RADII)).coerceIn(0.0, 1.0)
    }

    /**
     * 脊柱**中心线蛇形**的局部倾角（弧度，带符号：正 = 向相位方向偏，负 = 反向）。
     *
     * `−A·sin(2π(span − 零点)/波长)`，根部再乘一段 `smoothstep` 淡入：
     * - 两极极点处严格贴轴（`span = 0` 时淡入系数为 0，切线也沿轴）；
     * - 之后是**有反向的起伏**，不是"一直弯到末端"——参照图的中心线正是这样；
     * - 前 55% 方位不转（[STRAIGHT_RAMP_START]），所以整段蛇形落在**同一个平面**内，
     *   投影上读得出 S 形；之后方位缓慢转 0.35 圈，读成"轻微螺旋偏转"（负责人口径）。
     *
     * @param span 归一化位置（0–1）；越界值内部夹紧
     */
    fun kinkRadians(span: Double): Double {
        val s = if (span.isFinite()) span.coerceIn(0.0, 1.0) else 0.0
        val phase = 2.0 * PI * (s - JET_SNAKE_ZERO_SPAN) / JET_SNAKE_PERIOD_SPAN
        return -JET_SNAKE_AMPLITUDE_RADIANS * sin(phase) * smoothstep(0.0, JET_SNAKE_FADE_END, s)
    }

    /**
     * 脊柱的方位圈数（不含起始相位）：0.35 圈（`smoothstep` 起坡，前半段不转）。
     *
     * @param span 归一化位置（0–1）；越界值内部夹紧
     */
    fun azimuthTurns(span: Double): Double {
        val s = if (span.isFinite()) span.coerceIn(0.0, 1.0) else 0.0
        return JET_STRAIGHT_TURNS * smoothstep(STRAIGHT_RAMP_START, STRAIGHT_RAMP_END, s)
    }

    /**
     * **羽内进度** `t`：0 = [JET_PLUME_START_SPAN]（丝刚离开轴），1 = 外端；之前一律 0。
     *
     * @param span 归一化位置（0–1）；越界值内部夹紧
     */
    fun plumeProgress(span: Double): Double {
        val s = if (span.isFinite()) span.coerceIn(0.0, 1.0) else 0.0
        if (s <= JET_PLUME_START_SPAN) return 0.0
        return ((s - JET_PLUME_START_SPAN) / (1.0 - JET_PLUME_START_SPAN)).coerceIn(0.0, 1.0)
    }

    /**
     * 羽的**轴环半径**（丝的中心到轴的距离，星体半径倍数）。
     *
     * `tip × t^1.15`：`t = 0`（26% 处）为 0 ⇒ 六条丝都是从脊柱上"长出来"的，
     * 之后连续外扩到 [JET_PLUME_COLLAR_TIP_RADII]。
     *
     * 这一条就是参照图"轮廓连续变宽"的唯一来源：**没有恒定段、也没有突张的台阶**。
     *
     * @param span 归一化位置（0–1）；越界值内部夹紧
     */
    fun plumeCollarRadii(span: Double): Double {
        val t = plumeProgress(span)
        if (t <= 0.0) return 0.0
        return JET_PLUME_COLLAR_TIP_RADII * t.pow(JET_PLUME_WIDEN_EXPONENT)
    }

    /**
     * 羽的方位扭角（弧度）：`2π × 0.5 × t^1.2`（半圈，起点不突拧）。
     *
     * @param span 归一化位置（0–1）；越界值内部夹紧
     */
    fun plumeTwistRadians(span: Double): Double =
        2.0 * PI * JET_PLUME_TWIST_TURNS * plumeProgress(span).pow(JET_PLUME_TWIST_EXPONENT)

    /**
     * 第 [strand] 条丝的**结束位置**（占全长比例）：0.78–1.00。
     *
     * `k = 0` 最长（到 100%），`k = K−1` 最短（到 78%）。长短错落是"羽梢"读感的来源：
     * 六条齐口会在末端形成一道横切面，一眼看出是程序生成的。
     *
     * @param strand 丝的序号（任意整数，内部取模到 `0 until JET_PLUME_STRAND_COUNT`）
     */
    fun plumeStrandEndSpan(strand: Int): Double {
        val count = JET_PLUME_STRAND_COUNT
        if (count <= 1) return 1.0
        val k = ((strand % count) + count) % count
        return 1.0 - JET_PLUME_STAGGER * (k.toDouble() / (count - 1))
    }

    /**
     * 第 [strand] 条丝的**方位角**（弧度）：均布相位 + 扭角。
     *
     * @param phaseRadians 起始相位（由天体种子派生，同种子同一条射流）
     * @param strand 丝的序号
     * @param span 归一化位置（0–1）
     */
    fun plumeStrandAzimuth(phaseRadians: Double, strand: Int, span: Double): Double {
        val count = JET_PLUME_STRAND_COUNT
        val k = ((strand % count) + count) % count
        return phaseRadians + 2.0 * PI * k / count + plumeTwistRadians(span)
    }

    /**
     * 第 [strand] 条丝的**轴环半径**（含编织）。
     *
     * `collar × (1 + 0.20·sin(2π(1.7t + k/K)))`：相邻丝相位差 1/6 圈，
     * 于是它们沿长度互相穿插 —— 这是"柔软缠绕"的来源，也是参照图里丝会交叉的原因。
     *
     * @param span 归一化位置（0–1）
     * @param strand 丝的序号
     */
    fun plumeStrandCollarRadii(span: Double, strand: Int): Double {
        val collar = plumeCollarRadii(span)
        if (!(collar > 0.0)) return 0.0
        val count = JET_PLUME_STRAND_COUNT
        val k = ((strand % count) + count) % count
        val t = plumeProgress(span)
        val phase = 2.0 * PI * (JET_PLUME_WEAVE_WAVES * t + k.toDouble() / count)
        return collar * (1.0 + JET_PLUME_WEAVE * sin(phase))
    }

    /**
     * 第 [strand] 条丝的**管半径**（星体半径倍数）：起点处从 0 涨到满粗，
     * 末段再收回到 0 —— 两端都是"化开"的，没有一刀切断的管口。
     *
     * @param span 归一化位置（0–1）
     * @param strand 丝的序号
     */
    fun plumeStrandRadiusRadii(span: Double, strand: Int): Double {
        val s = if (span.isFinite()) span.coerceIn(0.0, 1.0) else 0.0
        val end = plumeStrandEndSpan(strand)
        if (s <= JET_PLUME_START_SPAN || s >= end) return 0.0
        val fadeIn = smoothstep(JET_PLUME_START_SPAN, JET_PLUME_START_SPAN + 0.16, s)
        val fadeOut = 1.0 - smoothstep(end - 0.38 * (end - JET_PLUME_START_SPAN), end, s)
        return JET_PLUME_STRAND_RADII * fadeIn * fadeOut
    }

    /**
     * 第 [strand] 条丝在 [span] 处的**中心点**（正极，单位 = 星体半径）。
     *
     * 沿脊柱的中心线走（含轻微偏角与方位），再往外偏移一个轴环半径；
     * 所以丝的根部永远贴着脊柱，不会出现"六根管浮在针旁边"的断裂感。
     *
     * @param phaseRadians 起始相位（弧度）
     * @param span 归一化位置（0–1）
     * @param strand 丝的序号
     */
    fun plumeStrandCenter(phaseRadians: Double, span: Double, strand: Int): DoubleVec3 {
        val s = if (span.isFinite()) span.coerceIn(0.0, 1.0) else 0.0
        val u = JET_INNER_RADII + (JET_OUTER_RADII - JET_INNER_RADII) * s
        val axis = centerline(phaseRadians, u)
        val collar = plumeStrandCollarRadii(s, strand)
        if (!(collar > 0.0)) return axis
        val azimuth = plumeStrandAzimuth(phaseRadians, strand, s)
        return DoubleVec3(axis.x + collar * cos(azimuth), axis.y, axis.z + collar * sin(azimuth))
    }

    /**
     * 第 [strand] 条丝的**单位切向**（决定管子截面环的朝向）。
     *
     * 用**中心差分**而不是解析导数：丝的中心是"外扩幂函数 × 编织正弦 × 扭角"的复合，
     * 解析式要维护四个互相耦合的链式项，改错任一项都会让截面环倾斜（读成网格折痕）。
     * 中心差分的误差是 `O(h²)`：`h = 2e-3` 时位置误差 < 1e-4 R，远小于 0.5 R 的管半径；
     * 曲线本身 C¹，不会抖出锯齿。脊柱的切线仍用解析式（见 [coneTangent]）。
     *
     * @param phaseRadians 起始相位（弧度）
     * @param span 归一化位置（0–1）
     * @param strand 丝的序号
     */
    fun plumeStrandTangent(phaseRadians: Double, span: Double, strand: Int): DoubleVec3 {
        val s = if (span.isFinite()) span.coerceIn(0.0, 1.0) else 0.0
        val h = 2e-3
        val lower = (s - h).coerceAtLeast(0.0)
        val upper = (s + h).coerceAtMost(1.0)
        val a = plumeStrandCenter(phaseRadians, lower, strand)
        val b = plumeStrandCenter(phaseRadians, upper, strand)
        return (b - a).normalizedOr(DoubleVec3(0.0, 1.0, 0.0))
    }

    /**
     * 根部**线性**长粗倍数：`JET_NOZZLE_RADIUS_SHARE` → 1.0，在前 [JET_NOZZLE_SPAN] 长度内。
     *
     * **严格线性**（没有 `smoothstep`）：负责人 2026-12-06 第三轮要"起始位置近似线性的"，
     * 涨到满粗之后**保持**到尾段起点。线性段与恒定段在 [JET_NOZZLE_SPAN] 处形成一个肩，
     * 这是要求本身，不做平滑。
     *
     * @param span 归一化位置（0–1）；越界值内部夹紧
     */
    fun nozzleShare(span: Double): Double {
        val s = if (span.isFinite()) span.coerceIn(0.0, 1.0) else 0.0
        if (!(JET_NOZZLE_SPAN > 0.0)) return 1.0
        val progress = (s / JET_NOZZLE_SPAN).coerceIn(0.0, 1.0)
        return JET_NOZZLE_RADIUS_SHARE + (1.0 - JET_NOZZLE_RADIUS_SHARE) * progress
    }

    /**
     * **脊柱**在 [axialRadii] 处的半径（星体半径倍数）：`脊柱半径 × 根部线性收口 × 末端羽化`。
     *
     * **不含任何"随距离变粗"的项** —— 这是"细长笔直的一根针"的关键：
     * 半径若随 `u` 增长，144 R 上就变成一根 0.05 R → 7.2 R 的漏斗（负责人 2026-12-06
     * 明确否掉的形态）。变宽由**羽**（[plumeCollarRadii]）负责，不是把脊柱撑粗。
     *
     * 网格与包络共用这一条公式 —— 两边各写一份，一旦漂移"包络包住网格"立刻不成立。
     *
     * @param bodyRadiusRadii 脊柱半径（[JET_SPINE_RADII]；测试里也用别的值验证线性）
     * @param axialRadii 沿磁轴的距离（半径倍数）；内部夹到 `[JET_INNER_RADII, JET_OUTER_RADII]`
     */
    fun spineRadiusRadii(bodyRadiusRadii: Double, axialRadii: Double): Double {
        if (!bodyRadiusRadii.isFinite() || !axialRadii.isFinite()) return 0.0
        val u = axialRadii.coerceIn(JET_INNER_RADII, JET_OUTER_RADII)
        val span = spanOf(u)
        return bodyRadiusRadii * nozzleShare(span) * spineFeather(span)
    }

    /**
     * 脊柱末端的**羽化系数**（1 = 满粗，0 = 收到点）：只在最后
     * [JET_SPINE_FEATHER_SHARE] 段内用 `smoothstep` 收口。
     *
     * @param span 归一化位置（0–1）；越界值内部夹紧
     */
    fun spineFeather(span: Double): Double {
        val s = if (span.isFinite()) span.coerceIn(0.0, 1.0) else 0.0
        val start = 1.0 - JET_SPINE_FEATHER_SHARE
        return (1.0 - smoothstep(start, 1.0, s)).coerceIn(0.0, 1.0)
    }

    /**
     * **脊柱**中心线上参数为 [axialRadii] 的点（单位：星体半径）。
     *
     * `u·(sin k, cos k, 0)` 再绕轴转到方位角 —— 即"极细、几乎笔直、后半段轻微偏转"。
     * 这一版**没有尾段分支**：末端的外扩由羽（[plumeStrandCenter]）负责，
     * 脊柱自己一路走到底再羽化收口。
     *
     * 负极是同一个点取反（`p * -1`），不单独建一份 —— 两极因此严格镜像。
     *
     * @param phaseRadians 弯折绕轴的起始相位（弧度）。由调用方用天体种子派生，
     *   同一个种子必须给出同一条射流（`algorithm-provenance.mdc` §3）
     * @param axialRadii 沿磁轴的参数（半径倍数）；内部夹到
     *   `[JET_INNER_RADII, JET_OUTER_RADII]`
     * @return 正极中心线上的点；入射非法时返回 `(0, JET_INNER_RADII, 0)`
     */
    fun centerline(phaseRadians: Double, axialRadii: Double): DoubleVec3 {
        if (!axialRadii.isFinite()) return DoubleVec3(0.0, JET_INNER_RADII, 0.0)
        val u = axialRadii.coerceIn(JET_INNER_RADII, JET_OUTER_RADII)
        val span = spanOf(u)
        val azimuth = phaseRadians + azimuthTurns(span) * 2.0 * PI
        val kink = kinkRadians(span)
        val axial = u * cos(kink)
        val radial = u * sin(kink)
        return DoubleVec3(radial * cos(azimuth), axial, radial * sin(azimuth))
    }

    /**
     * 脊柱第 [station] 个折点的归一化位置（0–1）：**等距**。
     *
     * 脊柱几乎笔直、半径恒定，不需要非等距加密（旧版把折点挤到 4% 的尾段里，
     * 是因为尾段在 5.96 R 内要扫半圈；这一版尾部的螺旋由羽自己的 30 折点负责）。
     *
     * @param station 折点序号；越界值内部夹到 `0 until JET_SPINE_STATIONS`
     */
    fun stationSpan(station: Int): Double {
        val last = (JET_SPINE_STATIONS - 1).coerceAtLeast(1)
        val clamped = station.coerceIn(0, JET_SPINE_STATIONS - 1)
        return clamped.toDouble() / last
    }

    /**
     * 第 [station] 个折点沿磁轴的轴向距离（半径倍数）：`内端 + 跨度 × stationSpan`。
     */
    fun stationAxialRadii(station: Int): Double =
        JET_INNER_RADII + (JET_OUTER_RADII - JET_INNER_RADII) * stationSpan(station)

    /**
     * 羽第 [station] 个折点的归一化位置（0–1）：等距铺满整条射流。
     *
     * @param station 折点序号；越界值内部夹到 `0 until JET_PLUME_STATIONS`
     */
    fun plumeStationSpan(station: Int): Double {
        val last = (JET_PLUME_STATIONS - 1).coerceAtLeast(1)
        val clamped = station.coerceIn(0, JET_PLUME_STATIONS - 1)
        return clamped.toDouble() / last
    }

    /**
     * 脊柱中心线在 [axialRadii] 处的**解析**切向（单位向量，未取反）。
     *
     * 全程一条口径，所以只有一个分支；偏角与方位都用解析导数
     * （`smoothstep` 的导数是 `6u(1−u)/(b−a)`，两端为 0）。
     * 切线决定每个截面环的朝向，用差分会在这里直接读成网格折痕。
     *
     * @param phaseRadians 弯折相位（弧度）
     * @param axialRadii 沿磁轴的参数（半径倍数）；内部夹到 `[JET_INNER_RADII, JET_OUTER_RADII]`
     */
    fun coneTangent(phaseRadians: Double, axialRadii: Double): DoubleVec3 {
        val u = axialRadii.coerceIn(JET_INNER_RADII, JET_OUTER_RADII)
        val span = spanOf(u)
        val kink = kinkRadians(span)
        val azimuth = phaseRadians + azimuthTurns(span) * 2.0 * PI
        val spanPerRadius = 1.0 / (JET_OUTER_RADII - JET_INNER_RADII)
        val dKink = kinkSlope(span) * spanPerRadius
        val dAzimuth = azimuthSlope(span) * 2.0 * PI * spanPerRadius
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
     * **脊柱**表面上一点（单位 = 星体半径，正极）。
     *
     * 截面是**圆**：半径 [spineRadiusRadii]，基由 [coneFrame] 给。
     * （上一版是椭圆 —— 那是给"沿径向摊开的尾带"用的；这一版的柔软感由羽的
     * 六条圆管 + 编织提供，脊柱保持一根真圆管才读得出"针"。）
     *
     * 网格与包络都走这一条公式，所以"包络能包住网格"不需要靠容差。
     *
     * @param phaseRadians 弯折相位（弧度）
     * @param axialRadii 轴向距离（半径倍数）
     * @param bodyRadiusRadii 脊柱半径（[JET_SPINE_RADII]）
     * @param segment 环向序号
     */
    fun conePoint(phaseRadians: Double, axialRadii: Double, bodyRadiusRadii: Double, segment: Int): DoubleVec3 {
        val center = centerline(phaseRadians, axialRadii)
        val tangent = coneTangent(phaseRadians, axialRadii)
        val (major, minor) = coneFrame(tangent)
        val radius = spineRadiusRadii(bodyRadiusRadii, axialRadii)
        val angle = 2.0 * PI * segment / JET_RING_SEGMENTS
        return center + major * (radius * cos(angle)) + minor * (radius * sin(angle))
    }

    /**
     * 脊柱表面上第 [segment] 个顶点的**朝外单位法向**。
     *
     * 圆截面 ⇒ 法向就是环向基上的单位向量。加法混合不写深度、也不做光照，
     * 法向只用于网格数据的自洽（平台可能拿它做拾取 / 剔除）。
     *
     * @param phaseRadians 弯折相位（弧度）
     * @param axialRadii 轴向距离（半径倍数）
     * @param segment 环向序号
     */
    fun coneSurfaceNormal(phaseRadians: Double, axialRadii: Double, segment: Int): DoubleVec3 {
        val tangent = coneTangent(phaseRadians, axialRadii)
        val (major, minor) = coneFrame(tangent)
        val angle = 2.0 * PI * segment / JET_RING_SEGMENTS
        return (major * cos(angle) + minor * sin(angle)).normalized()
    }

    /**
     * 射流（脊柱 + 羽）顶点离原点的**最大距离**：包络半径，用解析最远点而不是采样。
     *
     * `|c + r·n|² = |c|² + r² + 2r·(c·n)`，`n` 在过 `c` 且垂直切线的平面内转一圈，
     * 所以最大值取在 `n` 与 `c` 垂直分量同向时：`sqrt(|c|² + r² + 2r·|c_perp|)`。
     *
     * 三个来源都要扫，**取最大**：
     * 1. 脊柱（半径 ≈0.95 R，但中心线有轻微偏角）；
     * 2. 每条丝的**轴环外缘**（`|center| + 管半径`，末端 5.2 R × 编织 1.2 是最外侧）；
     * 3. 轴向长度本身（`JET_OUTER_RADII`）。
     *
     * 漏掉第 2 项会让羽的最外一圈顶点落在包络外 —— 症状是"斜看时羽从窗口边缘
     * 插进房间"（[structureRadii] 同时用于近域安全距离）。
     */
    private fun maxJetRadii(): Double {
        var farthest = JET_OUTER_RADII
        for (station in 0 until JET_SPINE_STATIONS) {
            val axial = stationAxialRadii(station)
            val center = centerline(0.0, axial)
            val tangent = coneTangent(0.0, axial)
            val perpendicular = (center - tangent * center.dot(tangent)).length()
            val radius = spineRadiusRadii(JET_SPINE_RADII, axial)
            val reach = sqrt(center.lengthSquared() + radius * radius + 2.0 * radius * perpendicular)
            if (reach > farthest) farthest = reach
        }
        for (station in 0 until JET_PLUME_STATIONS) {
            val span = plumeStationSpan(station)
            for (strand in 0 until JET_PLUME_STRAND_COUNT) {
                val center = plumeStrandCenter(0.0, span, strand)
                val tangent = plumeStrandTangent(0.0, span, strand)
                val perpendicular = (center - tangent * center.dot(tangent)).length()
                val radius = plumeStrandRadiusRadii(span, strand)
                val reach = sqrt(center.lengthSquared() + radius * radius + 2.0 * radius * perpendicular)
                if (reach > farthest) farthest = reach
            }
        }
        return farthest
    }

    /**
     * [kinkRadians] 对 `span` 的一阶导。
     *
     * 蛇形是"正弦 × 根部淡入"，所以导数是两项之和：
     * `−A[(2π/波长)·cos(phase)·淡入 + sin(phase)·淡入的导数]`。
     * 根部两项都为 0（`smoothstepSlope(0, ·, 0) = 0`），所以极点处切线严格沿磁轴。
     */
    private fun kinkSlope(span: Double): Double {
        val s = span.coerceIn(0.0, 1.0)
        val phase = 2.0 * PI * (s - JET_SNAKE_ZERO_SPAN) / JET_SNAKE_PERIOD_SPAN
        val wave = sin(phase)
        val waveSlope = (2.0 * PI / JET_SNAKE_PERIOD_SPAN) * cos(phase)
        val fade = smoothstep(0.0, JET_SNAKE_FADE_END, s)
        val fadeSlope = smoothstepSlope(0.0, JET_SNAKE_FADE_END, s)
        return -JET_SNAKE_AMPLITUDE_RADIANS * (waveSlope * fade + wave * fadeSlope)
    }

    /** [azimuthTurns] 对 `span` 的一阶导（同一条 `smoothstep` 口径）。 */
    private fun azimuthSlope(span: Double): Double =
        JET_STRAIGHT_TURNS * smoothstepSlope(STRAIGHT_RAMP_START, STRAIGHT_RAMP_END, span)

    /** [smoothstep] 对 `x` 的一阶导（两端为 0，中间最大 `1.5/(b−a)`）。 */
    private fun smoothstepSlope(edge0: Double, edge1: Double, x: Double): Double {
        if (!(edge1 > edge0)) return 0.0
        val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0.0, 1.0)
        return 6.0 * t * (1.0 - t) / (edge1 - edge0)
    }

    /** 归一化；长度退化时返回 [fallback]（`DoubleVec3.normalized` 会返回零向量）。 */
    private fun DoubleVec3.normalizedOr(fallback: DoubleVec3): DoubleVec3 {
        val length = length()
        if (!(length > 1e-12) || !length.isFinite()) return fallback
        return this / length
    }

    /**
     * **脊柱**沿长度的面亮度（顶点色 0–1，1 = 最亮）。
     *
     * ## 三段口径，按顺序叠乘
     *
     * 1. **中段恒定** [JET_SPINE_LEVEL]：负责人口径「末端散射之前的位置，射线应该更亮
     *    且不透明」—— 变暗不能由"离得远"引起。0.92 × 核色 × 两壁会三通道削顶，
     *    所以中段读成"白热的一根针"（"不透明"在加法混合下唯一能表达的形态）。
     * 2. **亮结** [JET_KNOT_LEVEL] @ [JET_KNOT_SPAN]：脊柱中段的一个加亮节点，
     *    对应脉冲星射流的 knot（Crab / M87 都有观测到）。
     * 3. **末端衰减** 到 [JET_SPINE_TIP_LEVEL]：参照图的峰值从根部 242 掉到远端 31
     *    （≈1/8），而半宽同时涨了 12 倍 —— 面亮度 ∝ 1/宽度。我们的脊柱几乎不变粗，
     *    所以这条衰减显式写出来，让脊柱"融进"羽里，而不是在末端被一刀切断。
     * 4. **羽化收口** [spineFeather]：最后 7% 半径收到 0，端面没有硬边。
     *
     * ## 专业依据（`algorithm-provenance.mdc`）
     *
     * - 锥形喷流的面亮度随张角 / 宽度稀释、近端光学厚（亮而不透）→ 远端光学薄（半透）：
     *   Blandford, R. D. & Königl, A. 1979, ApJ 232, 34（"Relativistic jets as compact
     *   radio sources"：`B ∝ r⁻¹`、`K ∝ r⁻²`，自吸收给出频率相关的"核"）。
     * - 频率每单位长度的面亮度 = `S_ν(1 − e^{−τ_ν}) × 宽度`：同一篇 §2 与 Goncharov 的
     *   教学推导（`j_ν ∝ K·B^{(p+1)/2}`、`α_ν ∝ K·B^{(p+2)/2}`）。
     *
     * 我们不实现体积积分（没有逐像素通道），只借"**面亮度 ∝ 1/宽度**"与
     * "`τ ≫ 1` 的近端读成不透"这两条可被网格顶点色表达的结论。
     *
     * @param axialRadii 沿磁轴的距离（半径倍数）；非有限值返回 0（不画）
     * @return 该折点应写入顶点色的亮度系数（0–1）
     */
    fun emissionLevel(axialRadii: Double): Double {
        if (!axialRadii.isFinite()) return 0.0
        val u = axialRadii.coerceIn(JET_INNER_RADII, JET_OUTER_RADII)
        val span = spanOf(u)
        // 亮结：0.48–0.58 抬升，0.58–0.68 回落（两段 smoothstep 拼成一个"鼓包"）
        val knotLift = smoothstep(JET_KNOT_SPAN - JET_KNOT_RAMP, JET_KNOT_SPAN, span) *
            (1.0 - smoothstep(JET_KNOT_SPAN, JET_KNOT_SPAN + JET_KNOT_RAMP, span))
        val bright = JET_SPINE_LEVEL + (JET_KNOT_LEVEL - JET_SPINE_LEVEL) * knotLift
        // 末端衰减：0.72 起到羽化起点前混到 TIP/LEVEL（羽化本身再把亮度收到 0）
        val decayShare = JET_SPINE_TIP_LEVEL / JET_SPINE_LEVEL
        val decay = 1.0 +
            (decayShare - 1.0) * smoothstep(JET_SPINE_DECAY_START, 1.0 - JET_SPINE_FEATHER_SHARE, span)
        return (bright * decay * spineFeather(span)).coerceIn(0.0, 1.0)
    }

    /**
     * 第 [strand] 条羽丝在 [span] 处的**顶点色亮度**（0–1）。
     *
     * 三段：
     * 1. **进入**：从 [JET_PLUME_START_SPAN] 起 0.16 长度内 `smoothstep` 淡入 ——
     *    丝从脊柱上"长出来"，不出现 6 个突然开始的管口；
     * 2. **末端化开**：该丝最后 38% 长度内淡出到 0（每条丝自己的终点不同，
     *    见 [plumeStrandEndSpan]），于是羽梢长短不齐；
     * 3. 绝对亮度由材质基色（`JetEntities.SHEATH_COLOR_SHARE`）给，
     *    这里只表达"沿长度怎么淡"，两者相乘才是屏幕上的值。
     *
     * @param span 归一化位置（0–1）
     * @param strand 丝的序号
     * @return 顶点色系数（0 = 不画）
     */
    fun plumeStrandLevel(span: Double, strand: Int): Double {
        val s = if (span.isFinite()) span.coerceIn(0.0, 1.0) else 0.0
        val end = plumeStrandEndSpan(strand)
        if (s <= JET_PLUME_START_SPAN || s >= end) return 0.0
        val fadeIn = smoothstep(JET_PLUME_START_SPAN, JET_PLUME_START_SPAN + 0.16, s)
        val fadeOut = 1.0 - smoothstep(end - 0.38 * (end - JET_PLUME_START_SPAN), end, s)
        return (fadeIn * fadeOut).coerceIn(0.0, 1.0)
    }

    /**
     * 脊柱末端收暗（1 = 不收，0 = 全暗）：与 [spineFeather] 同一个数。
     *
     * 保留这个别名是因为"半径收口"与"亮度收暗"必须**同时**发生 —— 只收半径会留下
     * 一根亮度不变、越来越细的线（读成"针尖"）；只收亮度会留下一圈不亮的管口。
     * 测试分别钉住两者，所以名字保留。
     *
     * @param axialRadii 沿磁轴的距离（半径倍数）；非有限值返回 0
     */
    fun endFade(axialRadii: Double): Double {
        if (!axialRadii.isFinite()) return 0.0
        val u = axialRadii.coerceIn(JET_INNER_RADII, JET_OUTER_RADII)
        return spineFeather(spanOf(u))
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


