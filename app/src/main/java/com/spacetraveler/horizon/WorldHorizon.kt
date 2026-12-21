package com.spacetraveler.horizon

import com.spacetraveler.math.Vec3
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/**
 * **天体世界视界**：围绕每颗天体的那层"大气包络"，以及它的三条产品推论。
 *
 * ## 定义（负责人 2026-11-19）
 *
 * ```
 * 大气层高度 H_atm = 12 个标高（见 atmosphereHeightM），并夹在 [0.2%, 2%] × 天体半径
 * 世界视界半径 R_horizon = R_地表 + 1.2 × H_atm
 * ```
 *
 * **所有天体都有大气层**：无大气天体只是"大气全透明、无体积云"，包络仍然存在
 * （否则同一套导航 / 速度规则要给无大气天体开一条特例，代码里会长出一串 `if`）。
 *
 * ## 三条推论（本文件就是这三条的纯函数）
 *
 * | 推论 | 函数 | 用在哪 |
 * | --- | --- | --- |
 * | 视界边界线：**视界球在眼前的轮廓**（切线锥），角半径 `asin(R_horizon / d)` | [ringHalfAngleDegrees] | 窗外那条黄线（`PortholeSpace.showWorldHorizonRing`） |
 * | 进入视界后按高度梯度压低正负速度上限 | [speedCapKmPerSecond] | 组合根每帧夹一次（`FlightSession.clampSpeedKmPerSecond`） |
 * | 抵达视界附近强制退出跃迁 / 巡航 | [forcesSublevelAt] | 组合根并进既有的"强制亚光速"闸门 |
 *
 * ## 画出来的那一圈是什么（负责人 2026-11-19 手绘口径，第三次也是最终口径）
 *
 * ```
 * 圈   = 视界球（半径 R_horizon = R_地表 + 1.2 × H_atm）在眼前的**轮廓**
 * 角半径 θ = asin(R_horizon / d)      θ 从「指向天体球心」的方向量起
 * ```
 *
 * 1. **位置就是"大气层高度 × 1.2"那层球面**：圈上每一点都落在 `R_horizon` 上，
 *    没有另外选半径 —— 换半径就是换需求。
 * 2. **它永远在天体临边外侧**：本体轮廓是 `asin(R/d)`，视界球轮廓是 `asin(R_horizon/d)`，
 *    `R_horizon/R = 1.0166` ⇒ 两者同心、圈比本体大 1.66%（`d = 2·R_horizon` 时
 *    `30.00°` vs `29.46°`，差 **0.54°**，2K 舷窗上约 **11 px**，一眼能看出是一圈线）。
 * 3. **站在壳里看不到**：贴地时 `d ≈ R < R_horizon`，眼在视界球**内部**，看到的是壳的内壁，
 *    没有"边"可画 ⇒ [eyeOutsideHorizonShell] 为 false、不画。飞出 1.2 × 大气层高度
 *    （地球 ≈ 106 km）之后圈才出现：刚出壳时 θ ≈ 90°（圈就是地平线），越飞越小，
 *    最后贴在天体轮廓外侧 —— 这就是"太空中把天体圈起来"。
 *
 * ## 为什么不用"过球心的大圆"（同日 21 时那一版，已被本版推翻）
 *
 * 大圆的角半径是 `atan(R_horizon/d)`，它与本体临边的角差在整个定义域上 ≤ **0.0655°**
 * （≈ 1.3 px），并且在可见性临界处恰好重合；更糟的是 `d ≤ 35 442 km` 时整圈落在球心平面
 * 后面、被本体挡死 ⇒ **近处不画、远处画了也看不见**。A/B 逐像素差能证明"画了"，
 * 人眼看不到 —— 见 [BUG-0146](../bugs/BUG-0146-world-horizon-ring-invisible-in-space.md)。
 *
 * 教训不是"三角函数选错了"，而是**"这个圆在天上看起来是不是一圈独立的线"必须当成判据**：
 * 任何"圈住天体"的方案都要先算清楚它与本体临边的角差（见
 * [BUG-0144](../bugs/BUG-0144-world-horizon-ring-uses-atan-instead-of-asin.md) §11）。
 */
object WorldHorizon {

    /** 通用气体常数（J/(mol·K)）。 */
    private const val GAS_CONSTANT_J_PER_MOL_K = 8.314462618

    /** 大气平均摩尔质量（kg/mol）：地球 28.97 g/mol 取整。 */
    private const val MEAN_MOLAR_MASS_KG_PER_MOL = 0.029

    /** 标准重力（m/s²）。 */
    private const val EARTH_GRAVITY_M_PER_S2 = 9.80665

    /**
     * 标高公式里的**名义温度**（K）。
     *
     * 250 K 的依据：本项目把温度只当外观输入（`SurfaceClimate` 决定色板），几何上不读它；
     * 用 250 K 这个"行星平均"值可以把标高简化为 `H = 7309 m / g`，误差对 12 个标高求和后
     * 小于 ±25%（金星式 700 K 与火星式 200 K 都在这个量级内）。
     * 若将来要把温度接进几何，改这一处即可（公式与调用点不用动）。
     */
    private const val NOMINAL_TEMPERATURE_K = 250.0

    /**
     * 大气层"有效顶"＝多少个标高。
     *
     * 12 个标高处密度是地表的 `e^-12 ≈ 6e-6`：对任何气体动力学都是真空，
     * 而地球（名义温度 250 K、1 g）12 × 7.3 km ≈ **88 km**，与卡门线（100 km）同一量级 ——
     * 这条是最能自证的一个数。别拿 101 km 去对：那是 288 K 的标高，本项目不接温度。
     */
    private const val ATMOSPHERE_SCALE_HEIGHTS = 12.0

    /**
     * 大气层高度的**下限**（相对天体半径）。
     *
     * 0.2% 的依据：气巨的标高很小（重力大），`12 × H` 只有 20–30 km，相对 7 万 km 的半径
     * 是一条几乎看不见的线带；给一个"任何天体都至少有 0.2% R 的包络"的下限，
     * 视界圈才在任何天体上都读得出来。地球不受影响（1.38% 在下限之上）。
     */
    const val ATMOSPHERE_MIN_RADIUS_RATIO = 0.002

    /**
     * 大气层高度的**上限**（相对天体半径）。
     *
     * 2% 的依据：小行星的重力极小，`12 × H` 会算出几百倍半径 —— 那不是大气，是希尔球。
     * 2% R 让 1 km 级小行星的包络是 20 m（一个"薄壳"），视界圈仍然贴着表面，
     * 不会出现"船在 500 m 外还在视界内"的荒谬读数。
     */
    const val ATMOSPHERE_MAX_RADIUS_RATIO = 0.02

    /**
     * 世界视界高度相对大气层高度的倍数：`H_horizon = 1.2 × H_atm`。
     *
     * 需求原文（负责人 2026-11-19）："按离地高度 = 大气层高度 × 1.2"。
     * 取 1.2 的理由：视界要包住整层大气再留 20% 余量，玩家在"刚出大气"时就已经收到
     * 减速 / 退巡航的提示，而不是等到贴着云顶才被强行刹车。
     */
    const val HORIZON_ALTITUDE_FACTOR = 1.2

    /** 天体尺度里用到的两个量；只取几何需要的，不引入 `BodyScale` 依赖。 */
    data class Envelope(val atmosphereHeightM: Double, val horizonAltitudeM: Double, val horizonRadiusM: Double)

    /**
     * 大气标高（米）：`H = R·T / (M·g)`。
     *
     * @param gravityG 表面重力（地球 g 为单位）；`<= 0` 时退回地球重力（退化输入不该产生 Infinity）
     */
    fun scaleHeightM(gravityG: Double): Double {
        val gravity = if (gravityG > 1e-6) gravityG * EARTH_GRAVITY_M_PER_S2 else EARTH_GRAVITY_M_PER_S2
        return GAS_CONSTANT_J_PER_MOL_K * NOMINAL_TEMPERATURE_K / (MEAN_MOLAR_MASS_KG_PER_MOL * gravity)
    }

    /**
     * 大气层高度（米）：12 个标高，夹在 `[0.2%, 2%] × R`。
     *
     * @param radiusM 天体平均半径（米）
     * @param gravityG 表面重力（地球 g 为单位）
     */
    fun atmosphereHeightM(radiusM: Double, gravityG: Double): Double {
        val raw = ATMOSPHERE_SCALE_HEIGHTS * scaleHeightM(gravityG)
        val min = radiusM * ATMOSPHERE_MIN_RADIUS_RATIO
        val max = radiusM * ATMOSPHERE_MAX_RADIUS_RATIO
        return raw.coerceIn(min, max)
    }

    /**
     * 一颗天体的视界包络（大气层高度 / 视界高度 / 视界半径，单位米）。
     *
     * @param radiusM 天体平均半径（米）
     * @param gravityG 表面重力（地球 g 为单位）
     */
    fun envelopeOf(radiusM: Double, gravityG: Double): Envelope {
        val atmosphere = atmosphereHeightM(radiusM, gravityG)
        val horizonAltitude = atmosphere * HORIZON_ALTITUDE_FACTOR
        return Envelope(
            atmosphereHeightM = atmosphere,
            horizonAltitudeM = horizonAltitude,
            horizonRadiusM = radiusM + horizonAltitude,
        )
    }

    /**
     * 视界圈的**角半径**（度）：视界球在眼前张开多大，也就是这一圈画在哪儿。
     *
     * ```
     * 视线与球面相切 ⇒ sinθ = R_horizon / d ⇒ θ = asin(R_horizon / d)
     * d = 眼到天体球心的距离（米），θ 从「指向天体球心」的方向量起
     * ```
     *
     * 依据（负责人 2026-11-19 手绘示意图 + 「在大气层高度 × 1.2 位置环绕天体」）：
     * 圈画在 `R_horizon = R_地表 + 1.2 × H_atm` 这层球面的**轮廓**上，所以它落在
     * 天体临边**外侧**、与临边同心：`R_horizon / R = 1.0166` ⇒ 圈比本体大 1.66%。
     *
     * - `d = 2 · R_horizon` ⇒ θ = 30°（本体临边 29.46°，差 0.54° ≈ 2K 舷窗 11 px）；
     * - `d → ∞` ⇒ θ → 0：远处这一圈收成天体边缘外侧的一条细线；
     * - `d ≤ R_horizon`（眼在壳内，贴地常态）⇒ 正弦钳到 1 ⇒ **90°**。
     *   这一档不该画（壳没有"边"），由 [eyeOutsideHorizonShell] 拦掉，
     *   所以 90° 只会出现在数值上，不会出现在画面里。
     *
     * 不要换回 `atan(R_horizon/d)`：那是过球心的大圆，`d ≤ 35 442 km` 时整圈被本体挡住，
     * 越过后与本体临边的角差 ≤ 0.0655°（≤ 1.3 px）—— 画了也看不见，
     * 见 [BUG-0146] 与 [BUG-0144] §11。
     *
     * @param horizonRadiusM 视界半径（米，[Envelope.horizonRadiusM]）
     * @param eyeDistanceM 眼到天体中心的距离（米）；`<= 0` 时按 1 米处理，避免除零
     * @return 角半径（度），范围 `(0, 90]`；入参非法时 0
     */
    fun ringHalfAngleDegrees(horizonRadiusM: Double, eyeDistanceM: Double): Float {
        if (horizonRadiusM <= 0.0 || !horizonRadiusM.isFinite()) return 0f
        if (!eyeDistanceM.isFinite()) return 0f
        val distance = if (eyeDistanceM > 1.0) eyeDistanceM else 1.0
        val sine = (horizonRadiusM / distance).coerceIn(0.0, 1.0)
        val radians = asin(sine)
        return (radians * 180.0 / PI).toFloat().coerceIn(0f, 90f)
    }

    /**
     * 视界圈这一帧该不该画（**远端的"太小就不画"闸**）。
     *
     * 近端（贴地、壳内）由 [eyeOutsideHorizonShell] 拦；这条只管另一头：
     * 角半径小于 [MIN_RING_HALF_ANGLE_DEG] 时整圈只有十来个像素，与天体自己的
     * impostor 圆面无法区分，画出来只是每颗远方行星旁边多一个亮点。
     *
     * 它**不是**高度判据：限速 / 退巡航仍按高度判（[speedCapKmPerSecond] /
     * [forcesSublevelAt]），两者互不影响 —— 2026-11-19 之前这条圈曾兼职"离地高度 ≤
     * 视界高度才亮"，那条判据让圈只在贴着大气的地方出现，已经删掉。
     *
     * @param ringHalfAngleDegrees 本帧的圈角半径（度，[ringHalfAngleDegrees]）
     * @param wasVisible 上一帧是否在画（决定用哪一档阈值，形成滞回）
     */
    fun shouldDrawRing(ringHalfAngleDegrees: Float, wasVisible: Boolean): Boolean {
        if (!ringHalfAngleDegrees.isFinite() || ringHalfAngleDegrees <= 0f) return false
        val limit =
            if (wasVisible) {
                MIN_RING_HALF_ANGLE_DEG * RING_HIDE_ANGLE_FACTOR
            } else {
                MIN_RING_HALF_ANGLE_DEG
            }
        return ringHalfAngleDegrees >= limit
    }

    /**
     * 视界圈**最小可画角半径**（度）：0.5°。
     *
     * 2K 舷窗上约 1° ≈ 20 px（见 `OrbitRingMesh` 的 0.12° ≈ 2.4 px 实测），所以 0.5° ≈ 10 px：
     * 再小的一圈只有几个像素，与天体自己的 impostor 圆面无法区分，画出来只会变成
     * 每颗远方行星旁边的一个亮点。低于它就交给天体 impostor 自己表达。
     *
     * 反过来说，这条阈值也定义了"飞多远就不画了"：地球量级 R_horizon ≈ 6476 km，
     * `asin(R_horizon/d) = 0.5°` ⇒ `d ≈ 742 000 km`（离地约 73.6 万 km）。
     * 这只是**远端**的下限；近端由 [eyeOutsideHorizonShell] 卡（飞出 1.2 × 大气层高度）。
     */
    const val MIN_RING_HALF_ANGLE_DEG = 0.5f

    /**
     * 收线阈值相对 [MIN_RING_HALF_ANGLE_DEG] 的倍数：0.90。
     *
     * 10% 滞回，防止圈在阈值附近因为浮点抖动一帧亮一帧灭。收线比亮线**更容易**
     * （阈值更低）⇒ 宁可多重画一小段，也不要画面上一闪一闪。
     */
    const val RING_HIDE_ANGLE_FACTOR = 0.90f

    /**
     * 眼是不是在视界球**外面**（`d > R_horizon`）—— 这是近端唯一的一道闸。
     *
     * 圈画的是这层球面的**轮廓**：站在壳里（贴地常态，`d ≈ R < R_horizon`）看到的是
     * 壳的内壁，这一层没有"边"可画；只有飞出 `R_horizon`（地球 ≈ 106 km，即
     * 1.2 × 大气层高度）之后，轮廓才成为天上一圈闭合线 —— 刚出壳时 θ ≈ 90°（圈就是
     * 地平线），越飞越小，最后贴到天体临边外侧。这就是需求里的"表面看不到，
     * 飞出一定高度才看得到"。
     *
     * 它替代了旧的遮挡闸 `ringClearsSolidBody`：轮廓按定义就在本体之外
     * （`R_horizon > R` ⇒ `asin(R_horizon/d) > asin(R/d)` 恒成立），不会再被本体挡住，
     * 也就没有"整圈被挡住"这种状态了。
     *
     * @param horizonRadiusM 视界半径（米，[Envelope.horizonRadiusM]）
     * @param eyeDistanceM 眼到球心的距离（米）
     * @return true = 眼在壳外，该画；视界半径非正 / 距离非有限 / 眼在壳内 一律 false
     */
    fun eyeOutsideHorizonShell(horizonRadiusM: Double, eyeDistanceM: Double): Boolean {
        if (!(horizonRadiusM > 0.0) || !horizonRadiusM.isFinite()) return false
        if (!eyeDistanceM.isFinite()) return false
        return eyeDistanceM > horizonRadiusM
    }

    /**
     * 一圈细线的采样方向（天球坐标，顺序沿圆周）。
     *
     * 与 `EscapeConeGuide.dashedRingDirections` 的区别只有"不跳段"：视界是**世界边界**，
     * 用实线读作"实体边界"；黄虚线在本项目里已经被逃逸锥占用（视觉语言不能混）。
     *
     * 返回值**不重复首点**（`segments` 个互不相同的方向）。要烘成闭合线时用
     * `universe.createClosedSkyLineMeshModel`，它负责补最后一段；自己拼网格时必须记得补，
     * 否则环上会留一个缺口（缺口落在正后方时几乎永远看不见）。
     *
     * @param axis 圆轴（单位方向；退化时退回正前方）
     * @param halfAngleDegrees 圆的角半径（度）
     * @param segments 整圈段数（至少 8）
     */
    fun solidRingDirections(axis: Vec3, halfAngleDegrees: Float, segments: Int): List<Vec3> {
        val count = segments.coerceAtLeast(8)
        val forward =
            axis.normalized().let {
                if (it.lengthSquared() < 0.5f) Vec3.FORWARD else it
            }
        val right =
            Vec3.cross(Vec3.UP, forward).normalized().let {
                if (it.lengthSquared() < 0.5f) {
                    Vec3.cross(Vec3(1f, 0f, 0f), forward).normalized()
                } else {
                    it
                }
            }
        val up = Vec3.cross(forward, right).normalized()
        val offsetRad = Math.toRadians(halfAngleDegrees.toDouble()).toFloat()
        val cosO = cos(offsetRad)
        val sinO = sin(offsetRad)
        val out = ArrayList<Vec3>(count)
        for (index in 0 until count) {
            val azimuth = index.toFloat() / count.toFloat() * (PI * 2.0).toFloat()
            out.add(
                ((forward * cosO) +
                    (right * (sinO * cos(azimuth))) +
                    (up * (sinO * sin(azimuth)))).normalized(),
            )
        }
        return out
    }

    /**
     * 视界内的**速度上限**（km/s）：把正负前进速度与侧移一起压到这个值以下。
     *
     * ## 曲线（两段，2026-12-14 需求 5 改）
     *
     * ```
     * h ≤ 10 m（精细着陆带）      cap = 1 m/s
     * h > 10 m                    cap = 1 m/s + (30 km/s − 1 m/s) · ((h − 10) / (1.15 · H_h − 10))^1.5
     * ```
     *
     * - `h ≥ 1.15 · H_h`：不限（返回 `POSITIVE_INFINITY`）。这个 1.15 也是强制退巡航的边界，
     *   所以"进界 → 退巡航 + 开始减速"是同一帧、同一个数，不会出现"退了巡航却还全速"的空档；
     * - `h ≤ 10 m`：**1 m/s** —— 负责人 2026-12-14 需求「最小速度可以限制到 1 m/s
     *   （距离地面 10 米左右时）」。停靠高度 5 m、调试 `land 5` 都落在这一带，
     *   于是进场最后 10 m 是一段可以贴住地面的爬行，而不是"一推杆就 50 m/s 撞上去"；
     * - `h = 0.1 · H_h`（约 10 km）≈ **0.77 km/s**（旧曲线 0.82 km/s，差 6%）；
     * - `h = H_h`（视界高度）≈ **24 km/s** —— 这就是"进入视界后大幅降低"。
     *
     * ## 为什么把"锚点"从 0 移到 10 m 而不是整体乘一个系数
     *
     * 旧曲线把 50 m/s 锚在 `h = 0`，而 1.5 次幂在 `h → 0` 处几乎是平的：
     * 要让 `h = 10 m` 落到 1 m/s，只能把整个低空段一起压下来（10 m 与 0 m 在这个形状下
     * 只差 0.7%）。所以把锚点搬到 10 m 之后：**10 m 以下恒为 1 m/s**（需求要的"最小速度"），
     * **10 m 以上仍按 1.5 次幂涨**，1 km 以上与旧曲线的差距 < 3 倍、10 km 以上几乎一致。
     *
     * 已知取舍（写在这里，别当成缺陷）：贴地 100 m 附近的上限从 ~50 m/s 降到 ~1.6 m/s，
     * 低空横向机动会明显变慢。这是"最小 1 m/s"的直接后果 —— 上限是**上界**，
     * 想要更快就得先爬高（横向扫掠另有 `LateralSweepLaw`，不受这一条影响）。
     *
     * ## 为什么端值是 1 m/s 与 30 km/s
     *
     * - 贴地 1 m/s：60 Hz 下每帧 1.7 cm，远小于地形最细特征（1.8 m 波长），
     *   解析高度场扫掠（`SurfaceContact.SWEEP_SAMPLES = 16` 点）不可能漏山 ——
     *   比旧值 50 m/s（每帧 0.83 m）更保守；
     * - 视界处 30 km/s：60 Hz 下每帧 500 m，16 点扫掠的采样间隔 31 m，仍小于地形块
     *   最细**几何**波长（`TerrainHeightField.FINEST_GEOMETRY_WAVELENGTH_M`）。
     *   再高（200 km/s 亚光速满杆 = 3.3 km/帧）就会从 6 km 宽的山峰上一跃而过。
     *
     * @param altitudeM 离地高度（米，可负 —— 按 0 算）
     * @param horizonAltitudeM 视界高度（米）
     * @return 速度上限（km/s）；不在视界内时为 `POSITIVE_INFINITY`
     */
    fun speedCapKmPerSecond(altitudeM: Double, horizonAltitudeM: Double): Double {
        if (horizonAltitudeM <= 0.0 || !horizonAltitudeM.isFinite()) return Double.POSITIVE_INFINITY
        val outerAltitude = horizonAltitudeM * CAP_OUTER_RATIO
        if (altitudeM > outerAltitude) return Double.POSITIVE_INFINITY
        val altitude = altitudeM.coerceAtLeast(0.0)
        if (altitude <= FINE_CONTROL_ALTITUDE_M) return SURFACE_SPEED_CAP_KM_PER_SECOND
        // 视界极低的天体（H_h 小于精细带）在数值上是退化输入：整段直接用外沿值，
        // 否则下面的分母会 ≤ 0（会算出 Infinity 或负幂）。
        val riseSpan = outerAltitude - FINE_CONTROL_ALTITUDE_M
        if (riseSpan <= 0.0) return SHELL_SPEED_CAP_KM_PER_SECOND
        val t = ((altitude - FINE_CONTROL_ALTITUDE_M) / riseSpan).coerceIn(0.0, 1.0)
        val shaped = t.pow(SPEED_CAP_EXPONENT)
        return SURFACE_SPEED_CAP_KM_PER_SECOND + (SHELL_SPEED_CAP_KM_PER_SECOND - SURFACE_SPEED_CAP_KM_PER_SECOND) * shaped
    }

    /**
     * 是否已到"强制退出跃迁 / 巡航"的距离（`高度 ≤ 1.15 × 视界高度`）。
     *
     * 1.15 与 [speedCapKmPerSecond] 的上界同一个数：退巡航的瞬间速度上限正好是 30 km/s，
     * 两个规则不会各自为政地出现在不同高度上。
     *
     * @param altitudeM 离地高度（米）
     * @param horizonAltitudeM 视界高度（米）
     */
    fun forcesSublevelAt(altitudeM: Double, horizonAltitudeM: Double): Boolean =
        horizonAltitudeM > 0.0 && horizonAltitudeM.isFinite() && altitudeM <= horizonAltitudeM * CAP_OUTER_RATIO

    /**
     * 限速"外沿"相对视界高度的倍数：1.15。
     *
     * 超出视界 15% 就开始限速 + 退巡航。地球量级 ≈ 视界外 15.75 km，
     * 在 200 km/s 满杆下是 0.08 s —— 短到玩家读不到"为什么突然减速"，
     * 所以它是**硬边界**：进界即生效，不打算做成渐变。
     */
    const val CAP_OUTER_RATIO = 1.15

    /**
     * 贴地速度上限（km/s）：**1 m/s**（2026-12-14 需求 5，原为 50 m/s）。
     *
     * 依据见 [speedCapKmPerSecond]：停在 1 m/s 才能让进场最后 10 m 有一段能贴住地面的
     * 爬行速度；对地形扫掠只会更安全（每帧 1.7 cm）。
     */
    const val SURFACE_SPEED_CAP_KM_PER_SECOND = 0.001

    /**
     * 精细着陆带高度（米）：**10 m**。
     *
     * 这一带及以下上限恒为 [SURFACE_SPEED_CAP_KM_PER_SECOND]（1 m/s）；
     * 需求原文「最小速度可以限制到 1 m/s（距离地面 10 米左右时）」。
     * 停靠高度 5 m 在这个带内，所以"停靠 → 起飞"的第一段也受它约束。
     */
    const val FINE_CONTROL_ALTITUDE_M = 10.0

    /** 视界外沿的速度上限（km/s）：30 km/s，依据见 [speedCapKmPerSecond]。 */
    const val SHELL_SPEED_CAP_KM_PER_SECOND = 30.0

    /**
     * 高度梯度的幂次：1.5。
     *
     * 1.0（线性）会让"10 km 高度仍可 3 km/s"——降得太慢；2.0 又让 50 km 高度只剩 6 km/s，
     * 玩家会觉得"刚进视界就爬不动"。1.5 在 0.1 / 0.5 / 1.0 三个高度比例上分别是
     * 3.2% / 35% / 100% 的上限，接近"越贴地越要慢、但高空中段还能飞"。
     */
    const val SPEED_CAP_EXPONENT = 1.5
}
