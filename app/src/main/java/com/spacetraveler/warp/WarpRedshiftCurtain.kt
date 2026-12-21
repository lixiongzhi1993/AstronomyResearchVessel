package com.spacetraveler.warp

import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.math.Vec3
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 跃迁的**全局红移壳 + 向后滚动的噪声条纹**（R4 于 2026-12-11 重做）。
 *
 * ## 它画在哪
 *
 * 一层**包住整艘船**的加法球壳（前半球一片 + 后半球一片），顶点贴在 [WarpLens] 的梭壁上。
 * 与旧版（"正前 / 正后各 25°–69° 一片水幕，侧向没有几何"）的区别：
 *
 * | 项 | 旧（2026-11-16） | 新（2026-12-11） |
 * | --- | --- | --- |
 * | 覆盖 | 前后锥，侧向为空 | **整圈 360°**（前后两半球拼成一个闭合壳） |
 * | 角向形态 | 6 瓣水波 → 四频不规则波浪 | **不要波浪**：噪声条纹沿飞行轴拉长 |
 * | 时间变化 | 边缘起伏来回摆 | **噪声从前向后循环滚动** |
 * | 亮度 | 中心 0.385–0.665（锥内） | 0.115–0.20（全视野，压得更淡） |
 *
 * 需求原话（负责人 2026-12-11）：
 *
 * > 初开始出现全局红移现象(覆盖飞船周围视角)，并且红移现象取消当前的水波纹效果，
 * > 换成覆盖一层从前向后循环滚动的噪声贴图，让红移效果不至于完全纯色，无变化感。
 *
 * ## 为什么是"加法几何"而不是遮罩
 *
 * 遮罩（不透明面）会把**前景场景挡住**，需求明确不接受。这里走
 * `SKY_ADDITIVE_DRAW_STYLE`（`BlendingMode.ADD` + `depthWrite = false`）：
 * 加法只往画面里**加光**，挡不住任何东西，观感是"整个视野被染上一层颜色"。
 * 判断依据在代码里就是这一行 —— [WarpRedshiftCurtain] 只产出**顶点色**，
 * 强度为 0 的顶点不加光，等价于完全透明。
 *
 * ## 为什么噪声是"顶点色里的程序化噪声"而不是一张贴图
 *
 * 平台没有更新贴图像素的 API（KB C49：`TextureResource` 只有 `create(Bitmap)` /
 * `load` / `close`），每次换一张噪声图都要重建并重传，模拟器实测 800–919 ms。
 * 而顶点色本来就是这条通道里唯一的"逐顶点可变量"（`gpu-dual-path.mdc` 的模拟器版）。
 * 所以噪声写成 [noiseAt] 纯函数，按相位烘进顶点色。固定壳就绪后只更新颜色缓冲。
 *
 * ## 噪声为什么看起来"被向后拉"
 *
 * 三个手法叠在一起：
 *
 * 1. **各向异性频率**：横向（x/y）频率 3–20，轴向（z）频率只有 0.6–2.4
 *    ⇒ 每一道条纹都是"沿飞行方向拉长的长条"，而不是一个个圆斑；
 * 2. **沿 -z 平移**：所有分量共用同一个 `-phase` 轴向项，相位越大条纹越往船尾走；
 * 3. **色相按视线方向取**：用 [RelativisticDoppler.directionChromaticFast]
 *    逐顶点取色 —— 船头偏蓝、船尾偏红、侧向居中，正是"全局红移"的物理形态。
 *
 * ## 与旧实现的关系
 *
 * 旧版的水波（[WAVE_FREQUENCIES]、`angularShimmer`、边缘极角波浪、破碎幅度）**整段删除**。
 * 现在没有"边缘"，因为壳是闭合的：`θ` 从船头 0° 走到 90°（赤道），后半球再接回船尾。
 * 两半在赤道**重合于同一圈顶点位置**（`sin θ = 1`、`z = 0`），所以拼起来没有缝。
 *
 * ## 线程与预算
 *
 * 纯函数，不碰 ECS。首建与回退时按 [HalfTurn] 交替提交两片。固定壳就绪后，
 * 两片同相采样，最高 30 Hz，合计超过 [REBUILD_BUDGET_SECONDS] 时退避。
 */
object WarpRedshiftCurtain {

    /** 过站、捕获窗、模型装配空隙都属于同一次跃迁，不能随疾驰层一起撤下红移壳。 */
    internal fun target(transit: Boolean, cruise: Boolean, arrival: Float, demo: Boolean): Float = when {
        cruise -> 1f
        transit -> arrival.coerceIn(0.48f, 1f)
        demo -> arrival
        else -> 0f
    }

    /**
     * 顶点亮度整体系数：需求"透明度增加 30%"，加法混合下亮度就是不透明度，故乘 0.7。
     *
     * 取 0.7 而不是逐个改参数表：这样"透明度降低三成"这件事只有**一处**来源，
     * 调它就能整体加深 / 变淡，不会出现"某个档忘了乘"。
     */
    const val OPACITY_SCALE: Float = 0.7f

    /**
     * 球壳相比"锥内水幕"再压一次的系数（2026-12-11）。
     *
     * 旧版只染前后各一片锥，中心可以亮到 0.385–0.665；现在**整个视野**都是这一层，
     * 同样的亮度会变成"一片糊住窗外的色板"。0.30 把峰值压到 0.115–0.20：
     *
     * - 低档 0.55 × 0.7 × 0.30 ≈ **0.116**：暗色天空上能看出整体偏色，但星系 / 星尘仍然清楚；
     * - 顶档 0.95 × 0.7 × 0.30 ≈ **0.200**：明显"被染色"，还没到洗白。
     *
     * 这是本文件里唯一该调的"整层浓淡"旋钮（与 [OPACITY_SCALE] 同一性质）。
     */
    const val SHELL_STRENGTH_SCALE: Float = 0.30f

    /** 换档后外观渐变时长（秒）：速率限幅，任意两档至多这么久到位。 */
    const val TRANSITION_SECONDS: Float = 2f

    /** 网格重建间隔（秒）：噪声是缓慢滚动的，10 Hz 足够。 */
    const val REBUILD_INTERVAL_SECONDS: Float = 0.1f

    /**
     * **单次重建的耗时预算上限（秒）**：几何 + 顶点色 + 上载合计。
     *
     * 8 ms = 90 fps 的 0.7 帧。实测依据（2026-12-10，模拟器）：只约束频率不约束幅度，
     * 一次 168–171 ms 的构建会把帧率锁死在 4.8 fps（BUG-0355）。
     * 执行者是组合根的 `FrameBudgetGate`：间隔 = `max(本值以上, 3 × 上次实测耗时)`。
     */
    const val REBUILD_BUDGET_SECONDS: Float = 0.008f

    /** 淡入 / 淡出时长（秒）：降档时"慢慢退"而不是一帧消失（BUG-0105）。 */
    const val FADE_SECONDS: Float = 0.45f

    /**
     * 一片壳覆盖的极角（度）：**90°**，两片拼成整圈。
     *
     * 旧版是 25°–69°（锥）。改成 90° 之后"侧向没有几何"这个缺口消失，
     * 也就是需求要的"覆盖飞船周围视角"。
     */
    const val HALF_COVERAGE_DEG: Float = 90f

    /**
     * 红移壳的**生效判据**：与疾驰档（[WarpShearVision.MIN_TIER]）**不同**。
     *
     * 需求把"最低跃迁档 = `v/c = 12%` 红移"钉死了，所以 `JUMP_STELLAR` 也必须有色。
     * 而疾驰档那套"撤天球 / 直线光束 / 船尾后掠"是为了追上 0.3 kpc 的重烘阈值，
     * 没有理由在最低档就把天球撤掉。
     *
     * @param tier 当前速度档
     * @param inTransit 是否在跃迁途中（充能 / 巡航都不算）
     * @param approachPhase 逼近相位；`PERFORMANCE` 转由 [target] 管理红移，不撤去整层
     */
    fun isActive(
        tier: ThrottleTier,
        inTransit: Boolean,
        approachPhase: ApproachPhase,
    ): Boolean = inTransit && approachPhase != ApproachPhase.PERFORMANCE && tier.isJump

    /**
     * 一圈的分段数（φ 方向）。
     *
     * 40 段 = 9° 一段。噪声的横向频率最高到 20 rad/单位方向，
     * 按 40 段采样刚好不混叠（低于 2 个样本/周期就会退化成随机闪烁）。
     */
    private const val SECTORS = 40

    /**
     * 从船头（或船尾）轴到赤道的分环数（t 方向）。
     *
     * 10 段（11 圈）配 [shellProfile] 的余弦钟形之后，相邻圈的亮度落差小于 4 级色阶，
     * 肉眼就是连续过渡。顶点数代价：一片 440（与旧版相同，重建预算不变）。
     */
    private const val RINGS = 10

    /** 赤道方向的亮度衰减：轴心 1.0、赤道 0.72。两片在赤道取同一个值 ⇒ 接缝不会有亮度台阶。 */
    private const val EQUATOR_DIM = 0.28f

    /**
     * 噪声的**轴向频率上界**（`|fz|`）。
     *
     * 0.6–2.4 与横向 3–20 相差一个数量级 ⇒ 条纹被拉长成 5–20 倍长的条。
     * 再小就变成"整圈一起明暗"（等于没变化），再大就看不出是被拉长的。
     */
    private val NOISE_AXIAL_FREQUENCIES = floatArrayOf(0.62f, 0.88f, 1.31f, 1.77f, 2.36f)

    /** 横向频率对（`fx`, `fy`）：与轴向频率**不成整数比**，所以一圈内没有重复图案。 */
    private val NOISE_TRANSVERSE_X = floatArrayOf(3.1f, -5.7f, 8.9f, -13.3f, 19.7f)
    private val NOISE_TRANSVERSE_Y = floatArrayOf(2.3f, 4.4f, 7.6f, 11.1f, -17.9f)

    /** 各分量权重（和为 1）：低频占比大 ⇒ 大尺度色差，高频只负责把条纹打碎。 */
    private val NOISE_WEIGHTS = floatArrayOf(0.26f, 0.22f, 0.20f, 0.17f, 0.15f)

    /** 逐档噪声深度（相对峰值的比例）：0.35 → 0.62。越高档明暗差越大。 */
    private val NOISE_DEPTH = floatArrayOf(0.35f, 0.40f, 0.44f, 0.49f, 0.53f, 0.58f, 0.62f)

    /**
     * 逐档滚动角速度（rad/s）：1.0 → 4.0。
     *
     * 轴向位移速度 = 本值 ÷ 该分量的轴向频率；最慢分量（`fz = 2.36`）顶档约 1.7 方向单位/秒，
     * 最快（`fz = 0.62`）首档约 1.6 —— 条纹每秒横扫视野两三个来回，读起来是"迎面甩过去"。
     */
    private val NOISE_SCROLL_SPEED = floatArrayOf(1.0f, 1.4f, 1.8f, 2.3f, 2.8f, 3.3f, 4.0f)

    /** 逐档峰值加法亮度（`0..1`，**未**乘 [OPACITY_SCALE] / [SHELL_STRENGTH_SCALE]）：0.55 → 0.95。 */
    private val PEAK_STRENGTH = floatArrayOf(0.55f, 0.61f, 0.67f, 0.73f, 0.80f, 0.87f, 0.95f)

    /** 色相满量程（0..255）：颜色渐变按"每秒 127.5"推进，最远两个色 2 秒到位。 */
    private const val RGB_FULL_RANGE = 255f

    /**
     * 一片壳的网格数据（局部坐标，眼睛在原点、`+z` 朝船头）。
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
     * 这一帧把壳画成什么样（可从两个档位之间**插值**得到）。
     *
     * ## 为什么单独抽出来
     *
     * 需求要求"换档后颜色与形态 2 秒渐变"，而 [ThrottleTier] 是离散的。
     * 把外观全部收进这个结构，[build] 就只认"现在长什么样"，不再认档位；
     * 组合根用 [approachTuning] 每帧推进一步，几何与色相一起平滑。
     *
     * @param frontRgb 前方（蓝移）色相 `0xRRGGBB`（**中轴**取值，供读数与测试）
     * @param rearRgb 后方（红移）色相 `0xRRGGBB`（**中轴**取值）
     * @param beta 速度比 `0..0.9999`：逐顶点的 `D` 由它与该顶点的方向算出
     * @param noiseDepth 噪声深度 `0..1`：0 = 完全纯色，1 = 明暗差到峰值 ±100%
     * @param scrollSpeedRadPerSecond 噪声滚动角速度（rad/s）：**只给组合根累加相位用**
     * @param peakStrength 峰值加法亮度（`0..1`，已乘 [OPACITY_SCALE] 与 [SHELL_STRENGTH_SCALE]）
     * @param lensRadiusM 梭形横向半径（米）：壳必须和透镜共用它，过渡期间也一起插值
     */
    data class Tuning(
        val frontRgb: Int,
        val rearRgb: Int,
        val beta: Float,
        val noiseDepth: Float,
        val scrollSpeedRadPerSecond: Float,
        val peakStrength: Float,
        val lensRadiusM: Float,
    )

    /**
     * 某个档位**目标**外观（不做任何过渡）。
     *
     * @param tier 速度档；低于首个跃迁档时按首档取，高于顶档按顶档取
     */
    fun tuningOf(tier: ThrottleTier): Tuning =
        Tuning(
            frontRgb = WarpShearVision.frontRgb(tier),
            rearRgb = WarpShearVision.rearRgb(tier),
            beta = RelativisticDoppler.betaOf(tier),
            noiseDepth = noiseDepthOf(tier),
            scrollSpeedRadPerSecond = scrollSpeedRadPerSecond(tier),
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
            noiseDepth =
                approach(
                    current.noiseDepth,
                    target.noiseDepth,
                    MAXIMUM_NOISE_DEPTH - MINIMUM_NOISE_DEPTH,
                    step,
                ),
            scrollSpeedRadPerSecond =
                approach(
                    current.scrollSpeedRadPerSecond,
                    target.scrollSpeedRadPerSecond,
                    MAXIMUM_SCROLL_SPEED - MINIMUM_SCROLL_SPEED,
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
     * 建两片壳（前半球 + 后半球）的合并网格。
     *
     * @param tuning 这一帧的外观（见 [approachTuning]）
     * @param phaseRadians 噪声的**累计相位**（弧度，由组合根按滚动速度累加；不是秒）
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
     * 只建**一片**（前半球或后半球）。
     *
     * 首建与回退路径把两片拆成两个网格交替重建（单次上载的顶点数减半，见
     * `docs/changes/2026-12-10-warp-curtain-rebuild-budget.md`），所以半片构建是正式入口；
     * [build] 只是"两片拼起来"的便捷重载（测试与调试读数用）。
     *
     * @param tuning 这一帧的外观
     * @param phaseRadians 累计相位（弧度）
     * @param fade 淡入淡出系数 `0..1`；`<= 0` 返回空网格
     * @param rearSide `true` = 后方半球（沿 `-z`）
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
     * @param phaseSeconds 相位秒数（内部乘该档滚动速度；不解耦相位，仅供一次性取证）
     * @param fade 淡入淡出系数
     */
    fun build(tier: ThrottleTier, phaseSeconds: Float, fade: Float): Geometry =
        build(
            tuning = tuningOf(tier),
            phaseRadians = phaseSeconds * scrollSpeedRadPerSecond(tier),
            fade = fade,
        )

    /**
     * 淡入淡出的一步（纯函数，调用方每帧喂一次）。
     *
     * 降档时 `target` 变 0，系数按 [FADE_SECONDS] 线性降到 0 —— 这就是
     * "红移现象不会突然消失"那条修复（BUG-0105）。
     *
     * @param current 当前系数 `0..1`
     * @param target 目标系数（跃迁中为 1，退出为 0）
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

    /**
     * 程序化噪声（`0..1`）：沿飞行轴拉长的条纹，随时间**向前滚动**。
     *
     * ## 形态
     *
     * 五个正弦分量按 [NOISE_WEIGHTS] 叠加（权重和为 1 ⇒ 严格落在 `0..1`）：
     *
     * ```
     * term_k = fx_k·x + fy_k·y − fz_k·z − phase
     * value  = 0.5 + 0.5 · Σ w_k · sin(term_k)
     * ```
     *
     * - 横向频率 3–20、轴向频率 0.6–2.4 ⇒ 条纹沿 z **拉长 5–20 倍**；
     * - `−phase`（配合负的 `−fz·z`）让条纹沿 **−z**（船尾方向）平移：
     *   固定相位处 `z = (const − phase) / fz`，相位增大 ⇒ `z` 减小 ⇒ 往船尾走；
     * - 频率彼此不成整数比 ⇒ 一个圆周内看不到重复图案，
     *   但每个分量都是周期函数，所以整体是**永不重置的循环滚动**（不存在"跳回起点"那一帧）。
     *
     * @param direction 单位方向（眼睛指向该顶点；`z` 越大越靠近船头）
     * @param phaseRadians 累计相位（弧度）
     * @return `0..1` 的噪声值
     */
    fun noiseAt(direction: Vec3, phaseRadians: Float): Float {
        var value = 0f
        for (index in NOISE_AXIAL_FREQUENCIES.indices) {
            val term =
                NOISE_TRANSVERSE_X[index] * direction.x +
                    NOISE_TRANSVERSE_Y[index] * direction.y -
                    NOISE_AXIAL_FREQUENCIES[index] * direction.z -
                    phaseRadians
            value += NOISE_WEIGHTS[index] * sin(term)
        }
        return (0.5f + 0.5f * value).coerceIn(0f, 1f)
    }

    /**
     * 把累计相位**回卷到一圈内**（`[0, 2π)`）。
     *
     * ## 为什么可以随便回卷
     *
     * 噪声的每个分量都是同一个 `sin(… − phase)`，所以整个场对相位严格 `2π` 周期
     * （单测锁住）。回卷不改变任何像素，却让相位永远停在 `0..6.3`：
     * 否则长会话（几十分钟高速档，1–4 rad/s）会累到 `10⁴–10⁵` rad，
     * `float` 在该量级的步长（≈ 0.008 rad @ 1e5）已经能看出噪声在"跳格"。
     *
     * @param phaseRadians 任意累计相位（可以很大、可以负）
     * @return 等价相位，落在 `[0, [PHASE_PERIOD_RADIANS])`
     */
    fun wrapPhase(phaseRadians: Float): Float {
        if (!phaseRadians.isFinite()) return 0f
        val wrapped = phaseRadians % PHASE_PERIOD_RADIANS
        return if (wrapped < 0f) wrapped + PHASE_PERIOD_RADIANS else wrapped
    }

    /** 噪声对相位的周期（弧度）：与球面的 `2π` 同值，但含义是"相位的一圈"。 */
    const val PHASE_PERIOD_RADIANS: Float = 6.2831855f

    /** 该档的噪声深度（`0..1`）：越高档明暗差越大。 */
    fun noiseDepthOf(tier: ThrottleTier): Float = table(NOISE_DEPTH, tier)

    /** 该档的滚动角速度（rad/s）：档越高滚得越快。 */
    fun scrollSpeedRadPerSecond(tier: ThrottleTier): Float = table(NOISE_SCROLL_SPEED, tier)

    /** 该档的峰值加法亮度（`0..1`，**已乘** [OPACITY_SCALE] 与 [SHELL_STRENGTH_SCALE]）。 */
    fun peakStrength(tier: ThrottleTier): Float =
        table(PEAK_STRENGTH, tier) * OPACITY_SCALE * SHELL_STRENGTH_SCALE

    /**
     * 建半片（前或后）：从轴（`t = 0`）到赤道（`t = 1`），每个顶点都落在梭壁上。
     *
     * @param tuning 本帧外观
     * @param phaseRadians 累计相位（弧度）
     * @param fade 淡入淡出系数 `0..1`
     * @param rearSide `true` = 后方半球（沿 `-z`）
     */
    private fun buildHalf(
        tuning: Tuning,
        phaseRadians: Float,
        fade: Float,
        rearSide: Boolean,
    ): Geometry {
        val peak = tuning.peakStrength * fade
        val colors = ArrayList<Int>(VERTEX_COUNT)
        val shell = if (rearSide) rearShell else frontShell
        val positions = shell.positions(tuning.lensRadiusM)
        for (ring in 0..RINGS) {
            // 同圈所有方向由相同的 cos(theta) 构造，色相和包络只求一次。
            val axial = shell.directions[ring * SECTORS].z
            val rgb = RelativisticDoppler.directionChromaticFast(tuning.beta, axial)
            val strength = shellProfile(ring.toFloat() / RINGS)
            for (sector in 0 until SECTORS) {
                val noise = shell.noise(ring * SECTORS + sector, phaseRadians)
                val modulation = (1f + tuning.noiseDepth * (2f * noise - 1f)).coerceIn(0f, 2f)
                val brightness = (peak * strength * modulation).coerceIn(0f, 1f)
                colors += scalePacked(rgb, brightness)
            }
        }
        return Geometry(positions = positions, colors = colors, indices = halfIndices)
    }

    // 两片各保留最近一个半径，换档时替换整份不可变快照。相位和亮度逐帧计算，不量化。
    private class Shell(val directions: List<Vec3>) {
        private class Shape(val radius: Float, val positions: List<Vec3>)

        @Volatile private var shape: Shape? = null
        private val offsets = FloatArray(VERTEX_COUNT * NOISE_WEIGHTS.size) { index ->
            val d = directions[index / NOISE_WEIGHTS.size]
            val i = index % NOISE_WEIGHTS.size
            NOISE_TRANSVERSE_X[i] * d.x + NOISE_TRANSVERSE_Y[i] * d.y - NOISE_AXIAL_FREQUENCIES[i] * d.z
        }

        fun positions(radius: Float): List<Vec3> {
            shape?.let { if (it.radius == radius) return it.positions }
            val next = directions.map { it * (wallDistanceM(it, radius, WarpLens.HALF_LENGTH_M) * WALL_INSET) }
            shape = Shape(radius, next)
            return next
        }

        fun noise(vertex: Int, phase: Float): Float {
            val base = vertex * NOISE_WEIGHTS.size
            var value = 0f
            for (i in NOISE_WEIGHTS.indices) {
                value += NOISE_WEIGHTS[i] * sin(offsets[base + i] - phase)
            }
            return (0.5f + 0.5f * value).coerceIn(0f, 1f)
        }
    }

    private val frontShell by lazy { Shell(forwardDirections) }
    private val rearShell by lazy { Shell(backwardDirections) }

    // 方向与档位、相位无关。逻辑梭壁和绘制球面使用同一份角度网格。
    private fun directions(rearSide: Boolean): List<Vec3> = List(VERTEX_COUNT) { index ->
        val t = (index / SECTORS).toFloat() / RINGS
        directionOf(asin(t), TWO_PI * (index % SECTORS) / SECTORS, rearSide)
    }

    private val forwardDirections by lazy { directions(false) }
    private val backwardDirections by lazy { directions(true) }
    private val halfIndices by lazy {
        ArrayList<Int>(TRIANGLE_COUNT * 3).also { connectRings(it, 0, RINGS, SECTORS) }
    }

    fun halfDirections(rearSide: Boolean): List<Vec3> =
        if (rearSide) backwardDirections else forwardDirections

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
     * 径向亮度包络（无级渐变）。
     *
     * `1 − EQUATOR_DIM·t²`：轴心 1.0、赤道 0.72，两端一阶导为 0 之外处处平滑，
     * 前后两半在赤道取**同一个值**，所以闭合壳没有亮度台阶。
     *
     * 与旧版的区别：旧版 `0.5·(1 + cos(π·t))` 在边缘**降到 0**（锥要渐隐）；
     * 现在是闭合壳，边缘必须留亮度，否则赤道上会出现一条黑缝。
     *
     * @param t 屏幕半径比例 `0..1`（0 = 轴心，1 = 赤道）
     * @return 亮度系数 `0..1`
     */
    private fun shellProfile(t: Float): Float {
        val clamped = t.coerceIn(0f, 1f)
        return (1f - EQUATOR_DIM * clamped * clamped).coerceIn(0f, 1f)
    }

    /** 半球上的单位方向：`θ` 从轴量起、`φ` 绕轴；后壳沿 `-z`。 */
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
     * 不需要 alpha。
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

    /** 洞径退化判据：`sinθ/R` 与 `cosθ/L` 同时为 0 是不可能的，这个阈值只防除零。 */
    private const val MINIMUM_DENOMINATOR = 1e-6f

    /** 顶点位置相对梭壁的内收比例：正好落在数学面上会出现深度条纹。 */
    private const val WALL_INSET = 0.995f

    /** 噪声深度表的两端（给 [approachTuning] 定速率）。 */
    private val MINIMUM_NOISE_DEPTH = NOISE_DEPTH.first()
    private val MAXIMUM_NOISE_DEPTH = NOISE_DEPTH.last()

    /** 滚动速度表的两端（给 [approachTuning] 定速率）。 */
    private val MINIMUM_SCROLL_SPEED = NOISE_SCROLL_SPEED.first()
    private val MAXIMUM_SCROLL_SPEED = NOISE_SCROLL_SPEED.last()

    /** 峰值亮度表的两端，**已乘**两个系数（给 [approachTuning] 定速率）。 */
    private val MINIMUM_PEAK = PEAK_STRENGTH.first() * OPACITY_SCALE * SHELL_STRENGTH_SCALE
    private val MAXIMUM_PEAK = PEAK_STRENGTH.last() * OPACITY_SCALE * SHELL_STRENGTH_SCALE

    /**
     * 梭形半径的**变化跨度**（米）：首档 `6.60 m` → 顶档 `1.44 m`。
     *
     * 过渡期间壳的椭球与透镜同步收细，不会出现"壳还在旧梭上、星线已经贴新梭"的错位。
     * 必须取绝对值 —— 半径随档位是**变小**的，直接相减会得到负数速率（一路往外跑）。
     */
    private val LENS_RADIUS_SPAN =
        abs(WarpLens.radiusM(ThrottleTier.JUMP_SECTOR) - WarpLens.radiusM(ThrottleTier.JUMP_OBSERVABLE))

    /** 一片壳的顶点数：`(RINGS + 1)` 圈 × 每圈 [SECTORS] 个。 */
    const val VERTEX_COUNT: Int = (RINGS + 1) * SECTORS

    /** 一片壳的圈数（含轴心那一圈，`t = 0` 的顶点在这里）。 */
    const val MAIN_RING_COUNT: Int = RINGS + 1

    /** 每圈顶点数（φ 分段数）；顶点在数组里按 `圈号 × 本值 + 扇区号` 排列。 */
    const val SECTORS_PER_RING: Int = SECTORS

    /** 一片壳的三角形数（每圈段每扇区 2 个）。 */
    const val TRIANGLE_COUNT: Int = RINGS * SECTORS * 2

    /** 噪声由几个正弦分量叠成（调试读数用）。 */
    const val NOISE_COMPONENT_COUNT: Int = 5

    /** 噪声的轴向 / 横向频率比（读数用）：条纹被拉长的倍数。 */
    fun noiseStretchRatio(): Float =
        NOISE_TRANSVERSE_X.maxOf { abs(it) } / NOISE_AXIAL_FREQUENCIES.max()

    /** 供调试读数：一片壳的顶点数。 */
    fun vertexCount(): Int = VERTEX_COUNT

    /** 供调试读数：一片壳的三角形数。 */
    fun triangleCount(): Int = TRIANGLE_COUNT

    /**
     * 两片壳的**交替重建游标**（纯状态机；组合根每帧用它决定这次建哪一片）。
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
        var built: Boolean = false
            private set

        /** 上一次建的是不是**前片**（首建之后才有效）。 */
        var frontLast: Boolean = false
            private set

        /** 后片是否建过（首帧只建前片，后片必须下一帧补齐，否则只有半边壳）。 */
        var rearBuilt: Boolean = false
            private set

        /** 这一次该建哪一片：`true` = 后片，`false` = 前片。 */
        fun next(): Boolean = built && frontLast

        /** 记下这一次建的是哪一片（必须在**上载成功之后**调用）。 */
        fun record(rearSide: Boolean) {
            built = true
            frontLast = !rearSide
            if (rearSide) rearBuilt = true
        }

        /** 后片还没建过、且这一次也没轮到它 ⇒ 下一帧必须强制补齐。 */
        fun rearPending(currentRearSide: Boolean): Boolean = !rearBuilt && !currentRearSide

        /** 壳退场后复位：下次再进来重新从前片开始。 */
        fun reset() {
            built = false
            frontLast = false
            rearBuilt = false
        }
    }
}
