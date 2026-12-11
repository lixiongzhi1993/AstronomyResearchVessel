package com.spacetraveler.warp

import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.math.Vec3
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * 跃迁疾驰档的**红移 / 蓝移遮罩**（负责人 2026-11-15 需求 2 / 4；2026-11-16 改为"无外圈"形态）。
 *
 * ## 它画在哪
 *
 * 遮罩是**贴在梭形扭曲场外壁上的一片面**：正前方与正后方各一片。几何直接从 [WarpLens]
 * 的椭球拿出来 —— 每个顶点都落在 `(r/R)² + (z/L)² = 1` 上，所以"遮罩贴合跃迁梭形扭曲场"
 * 不是另一套参数，而是**同一个曲面**。
 *
 * ```
 *        蓝幕（前方）
 *      ╲           ╱      ← 顶点在梭壁上，越靠轴越亮
 *       ╲         ╱
 *        ╲       ╱   ← 边缘：6 瓣波浪，亮度衰减到全黑（没有外圈）
 *         ╲     ╱
 *          ╲   ╱
 *           ╲ ╱
 *            ●  ← 眼睛
 *           ╱ ╲
 *          ╱   ╲
 *         ╱     ╲      ← 后方红幕（对称）
 * ```
 *
 * ## 2026-11-16 的改动（都改变了观感，不是重构）
 *
 * 1. **去掉外圈**：旧实现除主环外还有 3 圈"泼洒环"，而主环边缘亮度已衰减到 0、
 *    泼洒第一圈却是 `0.37 × peak` ⇒ 边缘处出现一圈**亮度跳变的亮边框**，
 *    模拟器截图里就是一整片浅蓝水幕外面套一个更亮的多边形环。现在泼洒环整段删除，
 *    亮度从轴心到边缘单调降到 0，不再有第二条边框。
 * 2. **更透明**：顶点亮度整体乘 [OPACITY_SCALE]（加法混合下亮度即不透明度）；
 *    中心再受绝对上限 [CENTER_CEILING] 约束，因为加法叠在星系模型上时中心太亮会把星系洗白。
 * 3. **不规则边缘（当日两轮）**：上午先按"泼溅分支 6"写成规则 6 瓣 + 9 瓣，
 *    画面上是**六角花**（每瓣一样宽一样深）；当晚改成
 *    [WAVE_FREQUENCIES] 四个非整数倍频率的不规则叠加，边缘层次不齐、无可数瓣数。
 * 4. **边缘拉伸替代泼洒**：边缘极角不再是固定 15°，而是 **25°（最低档）→ 69°（顶档）**
 *    （[RIM_ANGLE_DEG]）。这样"档越高边缘拉得越开"由主环自己承担，
 *    不再需要"半径不变、z 变近"的泼洒环把那圈亮度堆出来。
 * 5. **径向改高度场式无级渐变**：`1 − t²` 换成 [radialProfile]（余弦半波），
 *    两端一阶导为 0 ⇒ 不存在任何折线 / 台阶，剖面上看得到连续层次。
 *
 * ## 为什么亮度还烘在顶点色里
 *
 * 遮罩走**加法**混合（与星尘 / 深空同一套 `SKY_ADDITIVE_DRAW_STYLE`）。加法的语义是
 * "把颜色加起来"，所以把顶点色调到全黑就是**完全透明的加法**，不需要 shader 也不需要
 * 逐顶点 alpha。渐变、波浪、破碎全部烘进顶点色 ⇒ 模拟器上就能验
 * （`gpu-dual-path.mdc` 的模拟器版：网格 + 无光照材质 + CPU 算好的顶点）。
 *
 * ## 为什么切成"参数结构 + 2 秒渐变"而不是继续传档位
 *
 * 需求：**颜色与边缘拉伸在换档后 2 秒内渐变，不许突变**。而档位是高度离散的
 * （`JUMP_SECTOR` → `JUMP_OBSERVABLE` 一帧就能跳完），所以把"这一帧画成什么"
 * 抽成 [Tuning]，由组合根每帧用 [approachTuning] 把当前值往目标值推。
 * 相位也改成**由组合根累加弧度**（[build] 收 `phaseRadians`）——
 * 如果还按 `秒 × 波速` 算，波速渐变的瞬间相位会跳，边缘形状会闪一下。
 *
 * ## 档位怎么影响观感
 *
 * | 量 | 低档 | 高档 |
 * | --- | --- | --- |
 * | 边缘极角 `rimAngle` | 25° | 69° |
 * | 边缘破碎 `edgeBreakup` | 0.08 | 0.36 |
 * | 波浪速度 `waveSpeed` | 0.45 rad/s | 1.75 rad/s |
 * | 峰值亮度 `peakStrength` | 0.385 | 0.665 |
 */
object WarpRedshiftCurtain {

    /** 遮罩**最小**边缘极角（度）：最低疾驰档的边缘离轴 25°。 */
    const val RIM_ANGLE_MIN_DEG: Float = 25f

    /** 遮罩**最大**边缘极角（度）：越界档（顶档）的边缘拉到 69°。 */
    const val RIM_ANGLE_MAX_DEG: Float = 69f

    /**
     * 顶点亮度整体系数：需求"透明度增加 30%"，加法混合下亮度就是不透明度，故乘 0.7。
     *
     * 取 0.7 而不是逐个改参数表：这样"透明度降低三成"这件事只有**一处**来源，
     * 调它就能整体加深 / 变淡，不会出现"某个档忘了乘"。
     */
    const val OPACITY_SCALE: Float = 0.7f

    /**
     * 换档后外观渐变时长（秒）。
     *
     * 实现是**速率限幅**（每秒最多走满量程的 1/本值），所以任意两档之间
     * *至多* 2 秒到位、近档更快；同时保证单帧变化量很小，不会闪。
     */
    const val TRANSITION_SECONDS: Float = 2f

    /** 网格重建间隔（秒）：波浪是缓慢变化的，10 Hz 足够。下面那条预算才是幅度约束。 */
    const val REBUILD_INTERVAL_SECONDS: Float = 0.1f

    /**
     * **单次重建的耗时预算上限（秒）**：几何 + 顶点色 + 上载合计。
     *
     * 8 ms = 90 fps 的 0.7 帧。实测依据（2026-12-10，模拟器）：
     * 改成 1 维色表前单次 168–171 ms，比 [REBUILD_INTERVAL_SECONDS] 还长 ⇒ 节流每帧失效、
     * 帧率锁死在 4.8 fps（BUG-0355）。只约束频率不约束幅度，等于没有约束。
     *
     * 执行者是组合根的 `FrameBudgetGate`：间隔 = `max(本值以上, 3 × 上次实测耗时)`。
     */
    const val REBUILD_BUDGET_SECONDS: Float = 0.008f

    /** 淡入 / 淡出时长（秒）：降档时"慢慢退"而不是一帧消失（BUG-0105）。 */
    const val FADE_SECONDS: Float = 0.45f

    /**
     * 红移遮罩的**生效判据**：与疾驰档（[WarpShearVision.MIN_TIER]）**不同**。
     *
     * ## 为什么比疾驰档低一档
     *
     * 需求把"最低跃迁档 = `v/c = 12%` 红移"钉死了，所以 `JUMP_STELLAR` 也必须有色。
     * 而疾驰档那套"撤天球 / 直线光束 / 船尾后掠"是**为了追上 0.3 kpc 的重烘阈值**
     * （`JUMP_STELLAR` 下要 182 s，天球跟得上），没有理由在最低档就把天球撤掉。
     *
     * 于是两条判据分开：
     *
     * | 档 | 疾驰档（换剖面） | 红移遮罩 |
     * | --- | --- | --- |
     * | `JUMP_STELLAR` | 否 | **是**（β = 0.12） |
     * | `JUMP_SECTOR` 及以上 | 是 | 是 |
     *
     * @param tier 当前速度档
     * @param inTransit 是否在跃迁途中（充能 / 巡航都不算）
     * @param approachPhase 逼近相位；`PERFORMANCE` 要天球与天体层，一律退出
     */
    fun isActive(
        tier: ThrottleTier,
        inTransit: Boolean,
        approachPhase: ApproachPhase,
    ): Boolean = inTransit && approachPhase != ApproachPhase.PERFORMANCE && tier.isJump

    /**
     * 一圈的分段数（φ 方向）。
     *
     * 40 段 = 9° 一段，能干净分辨 2..18 瓣的角向起伏。
     * 2026-11-16 晚起边缘改成**多频不规则叠加**（见 [WAVE_FREQUENCIES]），
     * 频率彼此不成整数比，所以没有"必须整除"的约束；40 段只决定最高能分辨到 20 瓣。
     */
    private const val SECTORS = 40

    /**
     * 从轴心到边缘的分环数（t 方向）。
     *
     * 2026-11-16 晚由 6 提到 10：需求要"类似高度场的**无级**渐变"，
     * 6 段会在径向看出分带（每圈一段亮度平台）；10 段（11 圈）配余弦钟形之后，
     * 相邻圈的落差小于 4 级色阶，肉眼就是连续过渡。顶点数代价：440/片（原 280）。
     */
    private const val RINGS = 10

    /**
     * 边缘波浪的分量频率（每圈出现多少个波峰，**非整数、彼此不成整数比**）。
     *
     * ## 为什么不再是单一 6 瓣
     *
     * 2026-11-16 上午按"泼溅分支 6"写成了 `sin(6φ)` + `sin(9φ)`，画面上是**规则的六角花**
     * —— 每瓣一样宽、一样深。负责人要的是"层次不齐的波纹"：有宽有窄、有深有浅，
     * 且不呈现明显的瓣数。
     *
     * 四个频率（2.6 / 4.3 / 7.1 / 11.4）的最小公周期极长（互不成简单整数比），
     * 叠加后一个圆周内看不到重复图案 ⇒ 观感是"不规则的长波 + 细碎起伏"。
     */
    private val WAVE_FREQUENCIES = floatArrayOf(2.6f, 4.3f, 7.1f, 11.4f)

    /** 各频率的幅度权重（和为 1）：低频占比大 ⇒ 大尺度"被拉长"，高频只负责把边缘打碎。 */
    private val WAVE_WEIGHTS = floatArrayOf(0.38f, 0.28f, 0.20f, 0.14f)

    /**
     * 色散：每个频率分量的相速依次加快 [WAVE_DISPERSION] 倍。
     *
     * 同相速时四个分量会整体同步推进，看起来像"整圈一起呼吸"；
     * 加色散后细碎起伏比大波长波走得快，波纹才会**互相错开**（真水面的形态）。
     */
    private const val WAVE_DISPERSION = 0.19f

    /**
     * 中心亮度的**绝对上限**（加法亮度 `0..1`）。
     *
     * ## 为什么是"上限"而不是"乘一个比例"
     *
     * 遮罩是加法混合（`SKY_ADDITIVE_DRAW_STYLE`，`depthWrite = false`），所以它
     * **在几何上不会遮挡**后面的星系模型 —— 但中心亮度叠上去之后，星系贴图的暗部细节
     * 会被加到饱和（旧实现顶档中心 8-bit 值到 `(70,153,218)`），玩家看到的是
     * "星系被蓝幕糊住了"。
     *
     * 洗白的判据是**绝对亮度**，不是相对峰值：低档峰值本来只有 `0.385`，
     * 再乘一个固定比例会把它压到几乎看不见（实测 B−R 只剩 19，水幕等于消失）；
     * 而高档 `0.665` 才真的需要压。所以这里给一条绝对线：
     * `中心 = min(峰值, CENTER_CEILING)`。
     *
     * 实测依据：旧实现（中心 = 满峰值）顶档水幕 B−R 最大 167，中心一片 `(70,153,218)`；
     * 加上限之后中心降到 0.40 左右，同一姿态下水幕里能看见星尘线穿过去（不遮挡）。
     *
     * 取 0.40 而不是 0.36：首档峰值是 `0.55 × 0.7 = 0.385`，卡在 0.40 以下
     * ⇒ 最低档的水幕**完全不压**（否则 25° 的小水幕会淡到看不见）。
     */
    private const val CENTER_CEILING = 0.40f

    /** 网格顶点在梭壁上再往内收的比例：避免与"梭壁"这个数学面重合时出现条纹。 */
    private const val WALL_INSET = 0.995f

    /** 逐档边缘极角（度）：25 → 69 线性，下标 = `tier.ordinal - JUMP_SECTOR.ordinal`。 */
    private val RIM_ANGLE_DEG =
        floatArrayOf(25f, 32.33f, 39.67f, 47f, 54.33f, 61.67f, 69f)

    /** 逐档边缘破碎幅度（边缘极角的比例）：0.08 → 0.36。 */
    private val EDGE_BREAKUP = floatArrayOf(0.08f, 0.12f, 0.16f, 0.20f, 0.25f, 0.30f, 0.36f)

    /** 逐档峰值加法亮度（`0..1`，**未**乘 [OPACITY_SCALE]）：0.55 → 0.95。 */
    private val PEAK_STRENGTH = floatArrayOf(0.55f, 0.61f, 0.67f, 0.73f, 0.80f, 0.87f, 0.95f)

    /** 逐档波浪角速度（rad/s）：0.45 → 1.75。 */
    private val WAVE_SPEED = floatArrayOf(0.45f, 0.60f, 0.78f, 0.98f, 1.20f, 1.45f, 1.75f)

    /** 色相满量程（0..255）：颜色渐变按"每秒 127.5"推进，最远两个色 2 秒到位。 */
    private const val RGB_FULL_RANGE = 255f

    /**
     * 一片遮罩的网格数据（局部坐标，眼睛在原点、`+z` 朝船头）。
     *
     * @param positions 顶点位置（米）
     * @param colors 顶点色 `0xRRGGBB`（已乘上强度；`0x000000` = 完全透明）
     * @param indices 三角形下标（无绕序要求：加法 + 不剔除）
     */
    data class Geometry(
        val positions: List<Vec3>,
        val colors: List<Int>,
        val indices: List<Int>,
    ) {
        /** 是否为空网格（没有任何顶点）。 */
        val isEmpty: Boolean get() = positions.isEmpty()
    }

    /**
     * 这一帧把遮罩画成什么样（可从两个档位之间**插值**得到）。
     *
     * ## 为什么单独抽出来
     *
     * 需求要求"换档后颜色与边缘拉伸 2 秒渐变"，而 [ThrottleTier] 是离散的。
     * 把外观全部收进这个结构，[build] 就只认"现在长什么样"，不再认档位；
     * 组合根用 [approachTuning] 每帧推进一步，几何与色相一起平滑。
     *
     * @param frontRgb 前方（蓝移）色相 `0xRRGGBB`（**中轴**取值，供读数与测试）
     * @param rearRgb 后方（红移）色相 `0xRRGGBB`（**中轴**取值）
     * @param beta 速度比 `0..0.9999`：逐顶点的 `D` 由它与该顶点的方向算出
     * @param rimAngleDeg 边缘极角（度，`25..69`）：越高档拉得越开
     * @param edgeBreakup 边缘破碎幅度（边缘极角的比例）
     * @param waveSpeedRadPerSecond 波浪角速度（rad/s）：**只给组合根累加相位用**
     * @param peakStrength 峰值加法亮度（`0..1`，已乘 [OPACITY_SCALE]）
     * @param lensRadiusM 梭形横向半径（米）：遮罩必须和透镜共用它，过渡期间也一起插值
     */
    data class Tuning(
        val frontRgb: Int,
        val rearRgb: Int,
        val beta: Float,
        val rimAngleDeg: Float,
        val edgeBreakup: Float,
        val waveSpeedRadPerSecond: Float,
        val peakStrength: Float,
        val lensRadiusM: Float,
    )

    /**
     * 某个档位**目标**外观（不做任何过渡）。
     *
     * @param tier 速度档；低于首个疾驰档时按首档取，高于顶档按顶档取
     */
    fun tuningOf(tier: ThrottleTier): Tuning =
        Tuning(
            frontRgb = WarpShearVision.frontRgb(tier),
            rearRgb = WarpShearVision.rearRgb(tier),
            beta = RelativisticDoppler.betaOf(tier),
            rimAngleDeg = rimAngleDegOf(tier),
            edgeBreakup = edgeBreakupOf(tier),
            waveSpeedRadPerSecond = waveSpeedRadPerSecond(tier),
            peakStrength = peakStrength(tier),
            lensRadiusM = WarpLens.radiusM(tier),
        )

    /**
     * 把当前外观往目标外观推进一步（**速率限幅**，这就是"2 秒渐变"的实现）。
     *
     * 每个数值量每秒最多走"该量的满量程 ÷ [TRANSITION_SECONDS]"，因此：
     *
     * - 任意两档之间**至多** 2 秒到位（近档更快，符合"2 秒内"）；
     * - 单帧位移很小（60 fps 下色相每帧 2 级），观感是连续过渡而不是跳变；
     * - 纯函数、无隐藏状态 ⇒ 可以单测"一帧不许跳完、2 秒必须到位"。
     *
     * 色相按 `R/G/B` 三通道各自限速；这样"颜色改变"不会借道透明度 ——
     * 亮度是独立的 [Tuning.peakStrength]，与色相插值互不影响。
     *
     * @param current 这一帧之前的外观
     * @param target 本帧档位对应的目标外观
     * @param deltaSeconds 本帧秒数；`<= 0` 或非有限值时**直接返回目标**（静止帧不必过渡）
     */
    fun approachTuning(current: Tuning, target: Tuning, deltaSeconds: Float): Tuning {
        if (!(deltaSeconds > 0f) || !deltaSeconds.isFinite()) return target
        val step = deltaSeconds / TRANSITION_SECONDS
        return Tuning(
            frontRgb = approachRgb(current.frontRgb, target.frontRgb, step),
            rearRgb = approachRgb(current.rearRgb, target.rearRgb, step),
            // β 是逐顶点取色的输入，必须与其它量同步过渡；满量程 1（0→0.9999）
            beta = approach(current.beta, target.beta, 1f, step),
            rimAngleDeg = approach(current.rimAngleDeg, target.rimAngleDeg, RIM_ANGLE_MAX_DEG - RIM_ANGLE_MIN_DEG, step),
            edgeBreakup = approach(current.edgeBreakup, target.edgeBreakup, MAXIMUM_BREAKUP - MINIMUM_BREAKUP, step),
            waveSpeedRadPerSecond =
                approach(
                    current.waveSpeedRadPerSecond,
                    target.waveSpeedRadPerSecond,
                    MAXIMUM_WAVE_SPEED - MINIMUM_WAVE_SPEED,
                    step,
                ),
            peakStrength =
                approach(
                    current.peakStrength,
                    target.peakStrength,
                    MAXIMUM_PEAK - MINIMUM_PEAK,
                    step,
                ),
            lensRadiusM =
                approach(
                    current.lensRadiusM,
                    target.lensRadiusM,
                    LENS_RADIUS_SPAN,
                    step,
                ),
        )
    }

    /**
     * 建两片遮罩（前蓝 + 后红）的合并网格。
     *
     * @param tuning 这一帧的外观（见 [approachTuning]）
     * @param phaseRadians 波浪的**累计相位**（弧度，由组合根按波速累加；不是秒）
     * @param fade 淡入淡出系数 `0..1`（见 [fadeStep]）；`0` 返回空网格
     * @return 网格数据；`fade <= 0` 或参数退化时为空
     */
    fun build(tuning: Tuning, phaseRadians: Float, fade: Float): Geometry {
        if (!(fade > 0f) || !phaseRadians.isFinite()) return EMPTY
        val clampedFade = fade.coerceIn(0f, 1f)
        val frontHalf = buildHalfGeometry(tuning, phaseRadians, clampedFade, rearSide = false)
        val rearHalf = buildHalfGeometry(tuning, phaseRadians, clampedFade, rearSide = true)
        return Geometry(
            positions = frontHalf.positions + rearHalf.positions,
            colors = frontHalf.colors + rearHalf.colors,
            indices = frontHalf.indices + rearHalf.indices.map { it + frontHalf.positions.size },
        )
    }

    /**
     * 只建**一片**（前蓝或后红）。
     *
     * 组合根把两片拆成两个网格交替重建（单次上载的顶点数减半，见
     * `docs/changes/2026-12-10-warp-curtain-rebuild-budget.md`），所以半片构建是正式入口；
     * [build] 只是"两片拼起来"的便捷重载（测试与调试读数用）。
     *
     * @param tuning 这一帧的外观
     * @param phaseRadians 累计相位（弧度）
     * @param fade 淡入淡出系数 `0..1`；`<= 0` 返回空网格
     * @param rearSide `true` = 后方（沿 `-z`）
     */
    fun buildHalfGeometry(
        tuning: Tuning,
        phaseRadians: Float,
        fade: Float,
        rearSide: Boolean,
    ): Geometry {
        if (!(fade > 0f) || !phaseRadians.isFinite()) return EMPTY
        return buildHalf(tuning, phaseRadians, fade.coerceIn(0f, 1f), rearSide)
    }

    /**
     * 便捷重载：按"某个档位的目标外观 + 秒数相位"直接建网格。
     *
     * 只给测试与调试读数用 —— 产品路径必须走 [approachTuning]（否则换档会突变）。
     *
     * @param tier 目标档位
     * @param phaseSeconds 相位秒数（内部乘该档波速；不解耦相位，仅供一次性取证）
     * @param fade 淡入淡出系数
     */
    fun build(tier: ThrottleTier, phaseSeconds: Float, fade: Float): Geometry =
        build(
            tuning = tuningOf(tier),
            phaseRadians = phaseSeconds * waveSpeedRadPerSecond(tier),
            fade = fade,
        )

    /**
     * 淡入淡出的一步（纯函数，调用方每帧喂一次）。
     *
     * 降档时 `target` 变 0，系数按 [FADE_SECONDS] 线性降到 0 —— 这就是
     * "红移现象不会突然消失"那条修复（[BUG-0105]）。
     *
     * @param current 当前系数 `0..1`
     * @param target 目标系数（疾驰档内为 1，退出为 0）
     * @param deltaSeconds 本帧秒数；`<=0` / 非有限值时原样返回
     * @return 新系数 `0..1`
     */
    fun fadeStep(current: Float, target: Float, deltaSeconds: Float): Float {
        if (!(deltaSeconds > 0f) || !deltaSeconds.isFinite()) return current
        val clampedTarget = target.coerceIn(0f, 1f)
        val maxStep = deltaSeconds / FADE_SECONDS
        val difference = clampedTarget - current
        if (abs(difference) <= maxStep) return clampedTarget
        return (current + if (difference > 0f) maxStep else -maxStep).coerceIn(0f, 1f)
    }

    /** 该档的波浪角速度（rad/s）：档越高变化越快。 */
    fun waveSpeedRadPerSecond(tier: ThrottleTier): Float = table(WAVE_SPEED, tier)

    /** 该档的边缘破碎幅度（边缘极角的比例）：`0.08` = 边缘起伏 ±8%。 */
    fun edgeBreakupOf(tier: ThrottleTier): Float = table(EDGE_BREAKUP, tier)

    /** 该档的边缘极角（度）：25°（最低档）→ 69°（顶档）。 */
    fun rimAngleDegOf(tier: ThrottleTier): Float = table(RIM_ANGLE_DEG, tier)

    /** 该档的峰值加法亮度（`0..1`，**已乘** [OPACITY_SCALE]）。 */
    fun peakStrength(tier: ThrottleTier): Float = table(PEAK_STRENGTH, tier) * OPACITY_SCALE

    /**
     * 建半片（前或后）。
     *
     * 只建主环：`t = 0`（轴心）→ `1`（边缘），每个顶点都落在梭壁上。
     * 2026-11-16 起**没有泼洒环** —— 边缘拉伸由 [Tuning.rimAngleDeg] 承担。
     *
     * @param tuning 本帧外观
     * @param phaseRadians 累计相位（弧度）
     * @param fade 淡入淡出系数 `0..1`
     * @param rearSide `true` = 后方（沿 `-z`）
     */
    private fun buildHalf(
        tuning: Tuning,
        phaseRadians: Float,
        fade: Float,
        rearSide: Boolean,
    ): Geometry {
        val radius = tuning.lensRadiusM
        val halfLength = WarpLens.HALF_LENGTH_M
        val breakup = tuning.edgeBreakup
        // 用**未乘淡出**的峰值算中心比例：淡出只整体缩放，不该改变亮度分布的形状
        val centerFraction = centerFraction(tuning.peakStrength)
        val peak = tuning.peakStrength * fade
        val positions = ArrayList<Vec3>((RINGS + 1) * SECTORS)
        val colors = ArrayList<Int>(positions.size)
        val indices = ArrayList<Int>()

        for (ring in 0..RINGS) {
            val t = ring.toFloat() / RINGS
            for (sector in 0 until SECTORS) {
                val phi = TWO_PI * sector / SECTORS
                val thetaRad = edgeAngleRadians(t, phi, breakup, phaseRadians, tuning.rimAngleDeg)
                val direction = directionOf(thetaRad, phi, rearSide)
                val wall = wallDistanceM(direction, radius, halfLength)
                positions += direction * (wall * WALL_INSET)
                val strength = radialProfile(t, centerFraction)
                val shimmer = angularShimmer(phi, phaseRadians, breakup)
                val brightness = (peak * strength * shimmer).coerceIn(0f, 1f)
                // 逐顶点取色：`direction.z` 就是与船头的夹角余弦（后幕天然为负）。
                // 走 1 维色表（`D` 是唯一输入），不在这里做 81 波段积分 —— 见 DopplerColorTable。
                val rgb = RelativisticDoppler.directionChromaticFast(tuning.beta, direction.z)
                colors += scalePacked(rgb, brightness)
            }
        }
        connectRings(indices, firstRing = 0, ringCount = RINGS, sectors = SECTORS)
        return Geometry(positions = positions, colors = colors, indices = indices)
    }

    /**
     * 把第 `ring` 圈到第 `ring+1` 圈之间接成四边形（每段两个三角形）。
     *
     * @param firstRing 起始圈号（摊平下标用 `ring × SECTORS` 算）
     * @param ringCount 要连的**间隔数**（连 `ringCount` 段）
     */
    private fun connectRings(indices: MutableList<Int>, firstRing: Int, ringCount: Int, sectors: Int) {
        for (ring in 0 until ringCount) {
            val base = (firstRing + ring) * sectors
            val next = base + sectors
            for (sector in 0 until sectors) {
                val a = base + sector
                val b = base + (sector + 1) % sectors
                val c = next + (sector + 1) % sectors
                val d = next + sector
                indices += a
                indices += b
                indices += c
                indices += a
                indices += c
                indices += d
            }
        }
    }

    /**
     * 某个 `(t, φ)` 对应的极角（弧度，从船头轴量起）。
     *
     * ## 为什么 θ 不是 `rimAngle × t`，而是 `atan(t × tan(rimAngle))`
     *
     * 屏幕上看到的"到中心的距离"正比于 `tan θ`，不是 `θ` 本身。
     * 若直接 `θ = rimAngle × t`，顶档 69° 时 `tan` 增长极快：
     * 角度 `t = 0.5` 对应屏幕半径只有 `tan(34.5°) / tan(69°) ≈ 26%` ——
     * 一圈环在**画面上**挤在中心，观感是"中心一大片等亮、外侧突然掉下去"（实测剖面如此）。
     *
     * 用 `atan` 反解之后，`t` 就是**屏幕半径比例**：`t = 0.5` 的环落在画面一半处，
     * 径向亮度 [radialProfile] 才看得出一条连续的渐变，而不是一块平顶。
     *
     * @param t 屏幕半径比例 `0..1`（0 = 轴心，1 = 边缘）
     * @param phi 绕轴方位（弧度）
     * @param breakup 边缘破碎幅度（相对 [rimAngleDeg]）
     * @param phaseRadians 累计相位（弧度）
     * @param rimAngleDeg 这一帧的边缘极角（度）
     * @return 极角（弧度）
     */
    private fun edgeAngleRadians(
        t: Float,
        phi: Float,
        breakup: Float,
        phaseRadians: Float,
        rimAngleDeg: Float,
    ): Float {
        val rimRadians = Math.toRadians(rimAngleDeg.toDouble()).toFloat()
        val base: Float = atan(t * tan(rimRadians))
        val wave = angularWave(phi, phaseRadians, phaseOffsetIndex = 0)
        return base * (1f + breakup * t * t * wave)
    }

    /**
     * 不规则角向波形（`-1..1`）：四个非整数倍频率按 [WAVE_WEIGHTS] 叠加。
     *
     * ## 为什么权重和为 1
     *
     * 权重和为 1 ⇒ 每项最大幅度相加也恰好是 1，所以输出**严格落在 `[-1, 1]`**，
     * 不用再归一化、也不会因为参数调整而越界（越界会让边缘极角超过 `rimAngle×(1+breakup)`，
     * 单测 `边缘顶点夹角等于边缘极角乘破碎上限` 会失败）。
     *
     * ## 为什么每个分量相速不同
     *
     * 见 [WAVE_DISPERSION]：同步推进看起来像"整圈一起呼吸"，错开才像水面。
     *
     * @param phi 绕轴方位（弧度）
     * @param phaseRadians 累计相位（弧度）
     * @param phaseOffsetIndex 用第几组错开相位（0 = 边缘形状，1 = 亮度厚薄）
     */
    private fun angularWave(phi: Float, phaseRadians: Float, phaseOffsetIndex: Int): Float {
        var value = 0f
        for (index in WAVE_FREQUENCIES.indices) {
            val frequency = WAVE_FREQUENCIES[index]
            val weight = WAVE_WEIGHTS[index]
            // 相位错开：让"边缘凹凸"与"明暗厚薄"不在同一处同相，避免看起来像规则花纹
            val offset = if (phaseOffsetIndex == 0) 0f else 1.7f * (index + 1)
            val speed = 1f + index * WAVE_DISPERSION
            value += weight * sin(frequency * phi + speed * phaseRadians + offset)
        }
        return value.coerceIn(-1f, 1f)
    }

    /**
     * 径向亮度包络（高度场式、无级渐变）。
     *
     * ## 形状
     *
     * ```
     * 1.0 ┤██
     *     │  ██
     *     │    ███
     *     │       ████
     *     │           ██████
     * 0.0 └──────────────────█████
     *      0        0.5        1.0（边缘）
     * ```
     *
     * 余弦半波 `0.5·(1 + cos(π·t))`：
     *
     * - `t = 0` 取 1、`t = 1` 取 0 —— 中心最明显、边缘全透明；
     * - **两端一阶导都为 0**（`sin(0) = sin(π) = 0`）⇒ 中心不是尖点、边缘不是折线，
     *   整条曲线处处连续可导，这就是"无级渐变、不突变"；
     * - 与 smoothstep 的区别：这条曲线从中段就开始明显下降，剖面上看得到**连续的层次**；
     *   而 smoothstep 在中心附近几乎是平的（一片等亮的圆盘），不像"渐变"。
     *
     * ## 为什么乘 `centerFraction`
     *
     * 加法叠在星系模型上时，中心亮度必须留出余量，否则星系会被洗白
     * （见 [CENTER_CEILING]）。这里乘的是**相对峰值**的比例，所以低档几乎不减。
     *
     * @param t 屏幕半径比例 `0..1`（0 = 轴心，1 = 边缘）
     * @param centerFraction 中心亮度相对峰值的比例（`0..1`，见 [centerFraction]）
     * @return 亮度系数 `0..centerFraction`
     */
    private fun radialProfile(t: Float, centerFraction: Float): Float {
        val clamped = t.coerceIn(0f, 1f)
        val shape = 0.5f * (1f + cos(PI * clamped))
        return (centerFraction * shape).coerceIn(0f, 1f)
    }

    /**
     * 中心亮度相对峰值的比例：**低档不压、高档压到 [CENTER_CEILING]**。
     *
     * @param peak 该档的峰值亮度（已乘 [OPACITY_SCALE]，**不含**淡出系数）
     * @return `0..1`；峰值不超过上限时为 1
     */
    private fun centerFraction(peak: Float): Float =
        if (peak <= CENTER_CEILING || peak <= 0f) 1f else CENTER_CEILING / peak

    /** 半球上的单位方向：`θ` 从轴量起、`φ` 绕轴；后幕沿 `-z`。 */
    private fun directionOf(thetaRad: Float, phi: Float, rearSide: Boolean): Vec3 {
        val sinTheta = sin(thetaRad)
        val cosTheta = cos(thetaRad)
        val axial = if (rearSide) -cosTheta else cosTheta
        return Vec3(sinTheta * cos(phi), sinTheta * sin(phi), axial)
    }

    /**
     * 沿单位方向到梭壁的距离（米）：`1 / sqrt((sinθ/R)² + (cosθ/L)²)`。
     *
     * 由椭球方程 `(r/R)² + (z/L)² = 1` 与 `r = d·sinθ`、`z = d·cosθ` 解出。
     */
    private fun wallDistanceM(direction: Vec3, radius: Float, halfLength: Float): Float {
        val transverse = sqrt(direction.x * direction.x + direction.y * direction.y)
        val a = transverse / radius
        val b = abs(direction.z) / halfLength
        val denominator = sqrt(a * a + b * b)
        return if (denominator > MINIMUM_DENOMINATOR) 1f / denominator else halfLength
    }

    /**
     * 绕轴的亮度厚薄：让"破碎"不只是几何边，而是明暗也跟着碎。
     *
     * 用与边缘形状**同一组频率但错开相位**（`phaseOffsetIndex = 1`）：如果同相，
     * 每个凸起都恰好是高光、每个凹陷都恰好是暗部，看起来像规则的浮雕花纹；
     * 错开后"厚处不一定凸、凸处不一定亮"，才像被拉长的水幕。
     */
    private fun angularShimmer(phi: Float, phaseRadians: Float, breakup: Float): Float {
        val shimmer = 1f + breakup * 0.9f * angularWave(phi, phaseRadians, phaseOffsetIndex = 1)
        return shimmer.coerceIn(0.15f, 1.6f)
    }

    /** 档位 → 表项（低于首档按首档，超出按末档）。 */
    private fun table(values: FloatArray, tier: ThrottleTier): Float {
        val index = (tier.ordinal - ThrottleTier.JUMP_SECTOR.ordinal).coerceIn(0, values.size - 1)
        return values[index]
    }

    /**
     * 单个标量的限速逼近：每秒最多走"满量程 × `step`"。
     *
     * @param current 当前值
     * @param target 目标值
     * @param fullRange 该量的满量程（决定"2 秒到位"对应的速率）
     * @param step 本帧占 [TRANSITION_SECONDS] 的比例（`deltaSeconds / TRANSITION_SECONDS`）
     */
    private fun approach(current: Float, target: Float, fullRange: Float, step: Float): Float {
        val delta = target - current
        val maxStep = fullRange * step
        if (abs(delta) <= maxStep) return target
        val next = current + sign(delta) * maxStep
        // 浮点误差会让"刚好差一点点"的一步**越过**目标，越过之后下一帧又会往回整步走 ——
        // 那样永远到不了目标（实测会一直抖在目标两侧）。所以越过就落在目标上。
        return if ((delta > 0f && next > target) || (delta < 0f && next < target)) target else next
    }

    /** 色相的限速逼近：三通道各自走"每秒 127.5 级"，最远两色 2 秒到位。 */
    private fun approachRgb(current: Int, target: Int, step: Float): Int {
        val red = approach(((current shr 16) and 0xFF).toFloat(), ((target shr 16) and 0xFF).toFloat(), RGB_FULL_RANGE, step)
        val green = approach(((current shr 8) and 0xFF).toFloat(), ((target shr 8) and 0xFF).toFloat(), RGB_FULL_RANGE, step)
        val blue = approach((current and 0xFF).toFloat(), (target and 0xFF).toFloat(), RGB_FULL_RANGE, step)
        return (red.toInt().coerceIn(0, 255) shl 16) or
            (green.toInt().coerceIn(0, 255) shl 8) or
            blue.toInt().coerceIn(0, 255)
    }

    /**
     * 把一条 `0xRRGGBB` 色相按亮度系数缩放到顶点色（`0xRRGGBB`）。
     *
     * 加法混合下顶点色就是"加多少光"，所以"亮度 = 各通道同乘一个系数"，
     * 不需要 alpha。取整用截断而不是四舍五入：边缘要能落到**恰好 0**，
     * 那条"边缘之外没有更亮的几何"的单测就靠这个 0。
     *
     * @param rgb 色相（最亮通道为 255 时最饱和）
     * @param brightness 亮度系数 `0..1`
     */
    private fun scalePacked(rgb: Int, brightness: Float): Int {
        val clamped = brightness.coerceIn(0f, 1f)
        val red = (((rgb shr 16) and 0xFF) * clamped).toInt().coerceIn(0, 255)
        val green = (((rgb shr 8) and 0xFF) * clamped).toInt().coerceIn(0, 255)
        val blue = ((rgb and 0xFF) * clamped).toInt().coerceIn(0, 255)
        return (red shl 16) or (green shl 8) or blue
    }

    /** 空网格（`fade = 0` 或参数退化时返回）。 */
    private val EMPTY = Geometry(positions = emptyList(), colors = emptyList(), indices = emptyList())

    private const val TWO_PI: Float = (Math.PI * 2.0).toFloat()

    /** 半圈弧度（余弦钟形用）；与 [TWO_PI] 同源。 */
    private const val PI: Float = Math.PI.toFloat()

    /** 方向退化判据：`sinθ/R` 与 `cosθ/L` 同时为 0 是不可能的，这个阈值只防除零。 */
    private const val MINIMUM_DENOMINATOR = 1e-6f

    /** 破碎幅度表的两端（给 [approachTuning] 定速率）。 */
    private val MINIMUM_BREAKUP = EDGE_BREAKUP.first()
    private val MAXIMUM_BREAKUP = EDGE_BREAKUP.last()

    /** 波速表的两端（给 [approachTuning] 定速率）。 */
    private val MINIMUM_WAVE_SPEED = WAVE_SPEED.first()
    private val MAXIMUM_WAVE_SPEED = WAVE_SPEED.last()

    /** 峰值亮度表的两端，**已乘** [OPACITY_SCALE]（给 [approachTuning] 定速率）。 */
    private val MINIMUM_PEAK = PEAK_STRENGTH.first() * OPACITY_SCALE
    private val MAXIMUM_PEAK = PEAK_STRENGTH.last() * OPACITY_SCALE

    /**
     * 梭形半径的**变化跨度**（米）：首档 `6.60 m` → 顶档 `1.44 m`。
     *
     * 过渡期间遮罩的椭球与透镜同步收细，不会出现"水幕还在旧梭上、星线已经贴新梭"的错位。
     * 必须取绝对值 —— 半径随档位是**变小**的，直接相减会得到负数速率（一路往外跑）。
     */
    private val LENS_RADIUS_SPAN =
        kotlin.math.abs(WarpLens.radiusM(ThrottleTier.JUMP_SECTOR) - WarpLens.radiusM(ThrottleTier.JUMP_OBSERVABLE))

    /** 顶点预算的自检：主环 `(RINGS + 1)` 圈，每圈 [SECTORS] 个。 */
    const val VERTEX_COUNT: Int = (RINGS + 1) * SECTORS

    /** 一片遮罩的**主环**圈数（含轴心那一圈，`t = 0` 的顶点就在这里）。 */
    const val MAIN_RING_COUNT: Int = RINGS + 1

    /** 每圈顶点数（φ 分段数）；顶点在数组里按 `圈号 × 本值 + 扇区号` 排列。 */
    const val SECTORS_PER_RING: Int = SECTORS

    /** 一片遮罩的三角形数（主环段，每段每扇区 2 个）。 */
    const val TRIANGLE_COUNT: Int = RINGS * SECTORS * 2

    /**
     * 边缘波浪的**分量个数**：测试与调试读数用。
     *
     * 2026-11-16 晚取消了"固定 6 瓣"，改成多频不规则叠加 —— 所以这里报的是
     * "由几个频率叠出来的"，**不是瓣数**。观感上没有可数的瓣。
     */
    const val EDGE_WAVE_COMPONENT_COUNT: Int = 4

    /** 该档中心亮度相对峰值的比例（`1` = 不压）：测试与调试读数用。 */
    fun centerFractionOf(tier: ThrottleTier): Float = centerFraction(peakStrength(tier))

    /** 中心亮度的绝对上限（加法亮度 `0..1`）：测试与调试读数用。 */
    const val CENTER_BRIGHTNESS_CEILING: Float = CENTER_CEILING

    /** 供调试读数：一片遮罩的顶点数。 */
    fun vertexCount(): Int = VERTEX_COUNT

    /** 供调试读数：一片遮罩的三角形数。 */
    fun triangleCount(): Int = TRIANGLE_COUNT

    /**
     * 两片水幕的**交替重建游标**（纯状态机；组合根每帧用它决定这次建哪一片）。
     *
     * 为什么要有它：`MeshResource.replaceWithMeshModel` 是整块替换，一片 440 顶点
     * 单次上载 ≈ 10 ms（2026-12-10 模拟器实测），三片窗口共享主线程，所以一次只付一片。
     *
     * 判据（2026-12-10 踩过）：**方向必须与"上一次"相反**。写成
     * `rearSide = built && !frontLast` 会让后片永远轮不到，连带 `rearPending` 每帧强制放行
     * 闸门 —— 表面上"两片都在刷新"，实际后片一直是首帧的旧几何，且每帧都付了上载。
     *
     * 线程约束：只在组合根的帧回调里用（主线程）；非线程安全。
     */
    class HalfTurn {
        /** 是否至少建过一片（首建走前片）。 */
        private var built: Boolean = false

        /** 上一次建的是不是**前片**（首建之后才有效）。 */
        var frontLast: Boolean = false
            private set

        /** 后片是否建过（首帧只建前片，后片必须下一帧补齐，否则只有半边水幕）。 */
        var rearBuilt: Boolean = false
            private set

        /** 这一次该建哪一片：`true` = 后片（红），`false` = 前片（蓝）。 */
        fun next(): Boolean = built && frontLast

        /** 记下这一次建的是哪一片（必须在**上载成功之后**调用）。 */
        fun record(rearSide: Boolean) {
            built = true
            frontLast = !rearSide
            if (rearSide) rearBuilt = true
        }

        /** 后片还没建过、且这一次也没轮到它 ⇒ 下一帧必须强制补齐。 */
        fun rearPending(currentRearSide: Boolean): Boolean = !rearBuilt && !currentRearSide

        /** 遮罩退场后复位：下次再进来重新从前片开始。 */
        fun reset() {
            built = false
            frontLast = false
            rearBuilt = false
        }
    }
}
