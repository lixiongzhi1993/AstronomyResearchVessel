package com.spacetraveler.window.activity

import com.spacetraveler.math.Vec3
import com.spacetraveler.surface.GazeConeMembership
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.min

/**
 * 一扇舷窗（以及窗内那一套世界）在**头朝向**坐标系里的活跃度档位。
 *
 * 这不是平台能力：Spatial SDK 没有注视点渲染 / 可变着色率 / LOD API（KB §6.2），
 * 所以本项目只能做**内容分级**（挂不挂哪一层、烘不烘几何、写不写 ECS），
 * 不能做像素级分辨率分级。名字、UI 文案、日志都必须按「内容分级」这个口径写。
 *
 * 档位分界（见 `ADR-0017` §3）：
 *
 * | 档 | 位置 | 允许做的事 |
 * | --- | --- | --- |
 * | [GAZE]（A） | 注视区（P/2 以内） | 全效果 |
 * | [PERIPHERAL]（B） | 注视区外、视锥 + R 度内 | 少层 / 少几何 / 低更新率（Phase 4 落地） |
 * | [DORMANT]（C） | 视锥 + R 度外 | 只保留事件与状态逻辑，不做重渲染 |
 */
enum class WindowActivityTier {
    /** A 档：注视区内，全效果。 */
    GAZE,

    /** B 档：注视区外、视锥 + R 度内，**内容降档**（星尘重烘降到 10 Hz；见 `StarDustRig`）。 */
    PERIPHERAL,

    /** C 档：视锥 + R 度外，停止重渲染（关 Portal、停星尘重烘、停天球跟眼写入）。 */
    DORMANT,
}

/**
 * 活跃度判定的参数表。
 *
 * ## 为什么要用「猜的半 FOV」而不是真实 FOV
 *
 * `HMDTrackingData` 只给 `position` + `rotation`（`javap` 核对 6.1.9），**没有投影矩阵 / FOV**。
 * 想知道"窗在不在视野里"只能拿「窗心方向与头朝前的夹角」和一个人为阈值比。
 * 阈值取大是安全方向：宁可多渲染一扇看不见的窗，也不要让侧窗在视野边缘突然熄掉。
 *
 * @property halfHorizontalFovDeg 水平半 FOV 的**猜测值**（度）。模拟器 FOV 比真机窄
 *   （KB `01-capability.md` §1.2），真机具体值未知，取 55° 保守偏大。
 * @property marginDeg R：视锥外再扩的半角（度）。负责人 2026-11-06 定 10°，
 *   目的是把"整层开关"发生在**外周不易察觉的位置**之外，而不是视锥边缘。
 * @property stereoMarginDeg 立体余量（度）：VR 双眼视锥是并集，比单眼宽。
 *   IPD 6.3 cm 在 1 m 处约 3.6°，取 4°。
 * @property exitHysteresisDeg 迟滞（度）：判"还在档内"时放宽这么多，防止在阈值上下抖动
 *   导致整层反复开关（外周对闪烁最敏感）。
 * @property gazeHalfAngleDeg 注视区**半角**（度）；`null` = 不做注视分区，
 *   视锥 + R 度内一律按 [WindowActivityTier.GAZE]（平板开关默认关，见 ADR-0017 §3.4）。
 *   打开后取 [DEFAULT_GAZE_HALF_ANGLE_DEG_NO_EYE_TRACKING]（无眼动，15°）
 *   或 [DEFAULT_GAZE_HALF_ANGLE_DEG_WITH_EYE_TRACKING]（有眼动，12°）。
 *   **两个值的口径不同，不要合并成一个常量**（ADR-0017 §3.5）。
 */
data class WindowActivityConfig(
    val halfHorizontalFovDeg: Float = DEFAULT_HALF_HORIZONTAL_FOV_DEG,
    val marginDeg: Float = DEFAULT_MARGIN_DEG,
    val stereoMarginDeg: Float = DEFAULT_STEREO_MARGIN_DEG,
    val exitHysteresisDeg: Float = DEFAULT_EXIT_HYSTERESIS_DEG,
    val gazeHalfAngleDeg: Float? = null,
) {
    /**
     * 判为「活跃」的夹角上限（度）= 半 FOV + R + 立体余量。
     *
     * 默认 55 + 10 + 4 = 69°。**窗面按矩形最近点算角**，不是按窗心：
     * 整墙风挡的窗心可能在 80°，但它铺满视野，必须判成活跃。
     */
    val activeLimitDeg: Float
        get() = halfHorizontalFovDeg + marginDeg + stereoMarginDeg
}

/**
 * 计算「从眼睛看出去，这扇窗离头朝向最近的那一点」的夹角（度）。
 *
 * 判定对象是一个有尺寸的矩形（窗面），不是点。取**最近点**而不是窗心，
 * 否则整墙风挡（窗心可能偏出 80°、但铺满视野）会被误判成看不见。
 *
 * 算法（三路取最小，任一路命中即视为靠得最近）：
 *
 * 1. 正前方射线若打在矩形内 → **0°**（这就是"铺满视野"的情形）；
 * 2. 射线打在矩形外 → 把它夹到矩形边界，取到夹点的夹角；
 * 3. 四个角各算一次，取最小（对斜墙 / 大窗更稳）。
 *
 * @param eyeM 眼睛位置（米，Stage 坐标）
 * @param forward 头朝前方向（Stage，任意长度；长度不足视为无效，返回 0 = 不剔除）
 * @param centerM 窗心（米，Stage 坐标）
 * @param rightAxis 窗面局部 `+X`（Stage，任意长度，内部归一化）
 * @param upAxis 窗面局部 `+Y`（Stage，任意长度，内部归一化）
 * @param halfWidthM 窗面沿 [rightAxis] 的半宽（米）
 * @param halfHeightM 窗面沿 [upAxis] 的半高（米）
 * @return 夹角（度，0–180）；输入退化（眼在窗心、姿态无效）时返回 0（保守 = 不剔除）
 */
fun windowAngleFromForwardDeg(
    eyeM: Vec3,
    forward: Vec3,
    centerM: Vec3,
    rightAxis: Vec3,
    upAxis: Vec3,
    halfWidthM: Float,
    halfHeightM: Float,
): Float {
    val forwardUnit = forward.normalized()
    // 姿态拿不到时不能剔除任何东西：返回 0 让调用方判成"正对着"
    if (forwardUnit.lengthSquared() < 0.5f) return 0f
    val fromEyeToCenter = centerM - eyeM
    if (fromEyeToCenter.lengthSquared() < 1e-8f) return 0f

    val right = rightAxis.normalized()
    val up = upAxis.normalized()
    val normal = Vec3.cross(right, up)
    // 窗面基退化（半宽 / 半高为 0 也走这里）：只能退回"窗心方向"
    if (normal.lengthSquared() < 1e-8f) {
        return angleBetweenDegrees(fromEyeToCenter, forwardUnit)
    }
    val normalUnit = normal.normalized()

    var closestDeg = angleBetweenDegrees(fromEyeToCenter, forwardUnit)
    val halfWidth = abs(halfWidthM)
    val halfHeight = abs(halfHeightM)

    // 路径 1 / 2：正前方射线与窗面所在平面的交点
    val denominator = Vec3.dot(forwardUnit, normalUnit)
    if (abs(denominator) > RAY_PARALLEL_EPSILON) {
        val distanceM = Vec3.dot(centerM - eyeM, normalUnit) / denominator
        if (distanceM > 0f) {
            val hit = eyeM + forwardUnit * distanceM
            val offset = hit - centerM
            val alongRightM = Vec3.dot(offset, right)
            val alongUpM = Vec3.dot(offset, up)
            if (abs(alongRightM) <= halfWidth && abs(alongUpM) <= halfHeight) {
                // 正前方就落在窗里：这扇窗铺满视野，必须全档
                return 0f
            }
            val clamped =
                centerM +
                    right * alongRightM.coerceIn(-halfWidth, halfWidth) +
                    up * alongUpM.coerceIn(-halfHeight, halfHeight)
            closestDeg = min(closestDeg, angleBetweenDegrees(clamped - eyeM, forwardUnit))
        }
    }

    // 路径 3：四个角（斜墙 / 射线打不到平面时的兜底）
    for (signRight in CORNER_SIGNS) {
        for (signUp in CORNER_SIGNS) {
            val corner =
                centerM + right * (signRight * halfWidth) + up * (signUp * halfHeight)
            closestDeg = min(closestDeg, angleBetweenDegrees(corner - eyeM, forwardUnit))
        }
    }
    return closestDeg
}

/**
 * 判档的前置闸门：本帧的眼位 / 前向是否可信。
 *
 * ## 为什么不可信时不能"随便给个眼位继续判"
 *
 * 平台在 `start()` 之后的头一两次读取会返回 `(0,0,0)` 占位（实测 2026-11-01），
 * `HmdPoseSource` 会把它修正成「Stage 原点 + 1.6 m 眼高」；provider 起不来时
 * `current()` 直接返回 `null`。这两种情况下组合根手里只有**兜底眼位 + 兜底前向（−Z）**，
 * 与玩家真实站位无关。
 *
 * 拿它判档的后果不是"档位不准"，而是**真的关掉 Portal**（C 档）：玩家会看到窗里星空
 * 整片消失。相比之下多画一片星空只是白费 CPU。所以不可信时**不判档**，
 * 全部窗按 [WindowActivityTier.GAZE] 呈现，并在读数里说明原因（BUG-0054）。
 *
 * 注意这只约束**降档**：兜底眼位用于摆位（`followEye` / `updateFaceSide`）是无害的，
 * 别把这条闸门挪到那些调用上 —— 那会让"头姿还没到"的启动帧窗里没有星空。
 *
 * @param eyeTrusted 本帧眼位 / 前向是否来自平台真实数据（不是零值占位、不是缺数据兜底）
 * @return `true` = 可以按夹角判档；`false` = 全部按 A 档
 */
internal fun shouldEvaluateActivityTiers(eyeTrusted: Boolean): Boolean = eyeTrusted

/**
 * 逐窗的档位判定器（**带迟滞**，纯逻辑、可在 JVM 单测）。
 *
 * ## 两条独立的边界
 *
 * | 边界 | 判据 | 迟滞来源 |
 * | --- | --- | --- |
 * | 活跃 ↔ 休眠（C 档） | 夹角 vs [WindowActivityConfig.activeLimitDeg] | 本类的 [WindowActivityConfig.exitHysteresisDeg]（3°），**退出方向才加** |
 * | 注视 ↔ 外周（A / B 档） | 夹角 vs [WindowActivityConfig.gazeHalfAngleDeg] | 复用 [GazeConeMembership] 的 ±2° 回滞 + **0.4 s 最短停留** |
 *
 * 为什么 A/B 用 `GazeConeMembership` 而不是再写一套：ADR-0017 §3.5 明确要求复用
 * ADR-0012 已经落地并单测过的注视锥判定，**不要为同一件事造第二套锥**。
 * 那边的语义正好是本档需要的「进快出慢」：进锥立刻（玩家转过来就该看到全效果），
 * 出锥要 0.4 s（外周降档一旦每帧翻转就会闪）。
 *
 * 两个边界方向相反地不对称，是有意的：
 * - 进出**休眠**：关 Portal 是重操作（换材质、动渲染节点），迟滞放 3°；
 * - 进出**注视区**：只改内容档，但闪烁在外周最明显，所以用"最短停留"而不是角度余量。
 */
class WindowActivityTracker(
    /** 判定参数；运行期可换（平板开关 / P 值改了就换一份），换时清空注视成员资格。 */
    config: WindowActivityConfig = WindowActivityConfig(),
) {

    /** 当前参数表；`gazeHalfAngleDeg` 为 `null` 时不做注视分区（视锥 + R 内一律 A 档）。 */
    var config: WindowActivityConfig = config
        private set

    /** 每个窗上一次判出的档位；键 = 舷窗 id。 */
    private val tiers = HashMap<Long, WindowActivityTier>()

    /**
     * 每个窗的「是否在注视锥内」状态机（只有开了注视分区才有条目）。
     *
     * 状态机自带 ±2° 回滞与 0.4 s 停留，所以这里不再存额外的注视区迟滞历史。
     */
    private val gazeMemberships = HashMap<Long, GazeConeMembership>()

    /**
     * 换一套判定参数（平板开关 / P 值变化时调用）。
     *
     * 只有「注视分区是否开启 / 半角」真的变了才清空注视成员资格：半角一变，
     * 旧状态机的阈值就成了错的，继续用会让第一帧按旧半角判档。
     * 活跃上限（FOV + R）变化也要清 —— 它影响 C 档的迟滞历史。
     *
     * @param newConfig 新参数表
     * @return 参数真的变了返回 `true`
     */
    fun updateConfig(newConfig: WindowActivityConfig): Boolean {
        if (newConfig == config) return false
        val gazeChanged =
            newConfig.gazeHalfAngleDeg != config.gazeHalfAngleDeg ||
                newConfig.exitHysteresisDeg != config.exitHysteresisDeg ||
                newConfig.activeLimitDeg != config.activeLimitDeg
        config = newConfig
        if (gazeChanged) {
            gazeMemberships.clear()
            tiers.clear()
        }
        return true
    }

    /**
     * 给一扇窗判档。
     *
     * @param id 舷窗 id（同一扇窗必须始终用同一个 id，否则迟滞会失效）
     * @param angleDeg [windowAngleFromForwardDeg] 的结果（度，**用平滑后的注视方向**算）
     * @param nowSeconds 单调时钟（秒），供注视区"最短停留"计时；首帧传 0 也可以，
     *   代价只是第一次进锥时的停留时间按 0 起算
     * @return 本帧档位
     */
    fun update(id: Long, angleDeg: Float, nowSeconds: Double = 0.0): WindowActivityTier {
        val previous = tiers[id]
        // 角度无效（NaN / 无穷）：按"看不见"处理会误关，按活跃处理更安全
        if (!angleDeg.isFinite()) {
            val tier = previous ?: WindowActivityTier.GAZE
            tiers[id] = tier
            return tier
        }
        // 注视成员资格**每帧都推进**：休眠期间不推进的话，"睡够了回来"会带着旧的"锥内"状态，
        // 40° 的窗会被判成 A 档（见 `WindowActivityCullingTest.休眠唤醒后不会带着旧的注视状态`）。
        val inGaze = updateGazeMembership(id, angleDeg, nowSeconds)

        val activeLimit = config.activeLimitDeg
        // 已经**在活跃档**的窗：要"更靠外"才允许降档（多给一个迟滞余量）；
        // 首次看到（`null`）与刚从休眠醒来都按硬阈值判，避免"第一次就多发 3°"
        val activeBoundary =
            if (previous == null || previous == WindowActivityTier.DORMANT) {
                activeLimit
            } else {
                activeLimit + config.exitHysteresisDeg
            }
        val tier =
            when {
                angleDeg > activeBoundary -> WindowActivityTier.DORMANT
                // 没开注视分区：视锥 + R 内一律 A 档（平板开关默认关，见 ADR-0017 §3.4）
                config.gazeHalfAngleDeg == null -> WindowActivityTier.GAZE
                inGaze -> WindowActivityTier.GAZE
                else -> WindowActivityTier.PERIPHERAL
            }
        tiers[id] = tier
        return tier
    }

    /** 最近一次给该窗判出的档位；没判过时为 `null`。 */
    fun tierOf(id: Long): WindowActivityTier? = tiers[id]

    /** 清空全部历史（强制档切回自动时用，避免用旧迟滞挡住新判定）。 */
    fun clear() {
        tiers.clear()
        gazeMemberships.clear()
    }

    /**
     * 忘掉一扇窗的历史（窗被删时调用）。
     *
     * 舷窗 id 不复用，所以这主要防止长时间会话里 map 无限长。
     *
     * @param id 被删舷窗的 id
     */
    fun forget(id: Long) {
        tiers.remove(id)
        gazeMemberships.remove(id)
    }

    /**
     * 推进（必要时新建）该窗的注视成员资格，返回本帧是否在锥内。
     *
     * 没开注视分区时返回 `false`（调用方不会用到这个值）。
     */
    private fun updateGazeMembership(id: Long, angleDeg: Float, nowSeconds: Double): Boolean {
        val halfAngle = config.gazeHalfAngleDeg ?: return false
        val membership =
            gazeMemberships.getOrPut(id) {
                GazeConeMembership(gazeHalfAngleRad = Math.toRadians(halfAngle.toDouble()))
            }
        return membership.update(Math.toRadians(angleDeg.toDouble()), nowSeconds)
    }
}

/**
 * 两个方向的夹角（度）。
 *
 * 用 `acos(dot / (|a||b|))` 而不是 `atan2`：这里只关心"差多少度"，
 * 不需要符号；退化输入返回 180°（最远），让调用方的 `min` 自然忽略它。
 */
private fun angleBetweenDegrees(a: Vec3, b: Vec3): Float {
    val lengthA = a.length()
    val lengthB = b.length()
    if (lengthA < RAY_PARALLEL_EPSILON || lengthB < RAY_PARALLEL_EPSILON) return 180f
    val cosine = (Vec3.dot(a, b) / (lengthA * lengthB)).coerceIn(-1f, 1f)
    return Math.toDegrees(acos(cosine.toDouble())).toFloat()
}

/** 四个角的正负号组合（避免在热路径里构造 List）。 */
private val CORNER_SIGNS = floatArrayOf(-1f, 1f)

/**
 * 射线与窗面平行的判据。
 *
 * 1e-4 ≈ 0.006°：低于这个值时分母会把交点推到极远，算出来的位置没有意义；
 * 此时直接走"四角"路径。
 */
private const val RAY_PARALLEL_EPSILON = 1e-4f

/**
 * 猜测的水平半 FOV（度）。
 *
 * 见 [WindowActivityConfig.halfHorizontalFovDeg] 的说明：SDK 不给 FOV，
 * 取 55° 是"宁多勿少"的保守值（真机单眼水平半 FOV 典型 50–55°）。
 */
const val DEFAULT_HALF_HORIZONTAL_FOV_DEG = 55f

/** R：视锥外扩半角（度）。负责人 2026-11-06 定 10°。 */
const val DEFAULT_MARGIN_DEG = 10f

/** 立体余量（度）：IPD 6.3 cm 在 1 m 处约 3.6°，取 4° 覆盖更近距离的窗。 */
const val DEFAULT_STEREO_MARGIN_DEG = 4f

/** 迟滞（度）：3° ≈ 阈值附近的手指级抖动，足够挡住抖动又不会让"转头"迟一帧。 */
const val DEFAULT_EXIT_HYSTERESIS_DEG = 3f

/**
 * 注视区半角（度），**无眼动数据**时用（模拟器 / 真机不给眼动）。
 *
 * 15° = 全角 30°。ADR-0017 §3.3 的取值依据：头部朝向当注视方向的误差可达 ±10–15°，
 * 必须比有眼动时放大；Patney 2016 在 DK2 上用 15° 半径做全质量中央区可作上限参考。
 */
const val DEFAULT_GAZE_HALF_ANGLE_DEG_NO_EYE_TRACKING = 15f

/**
 * 注视区半角（度），**有眼动数据**时用。
 *
 * 12° = 全角 24°。落在文献 5–15° 半径区间中段（Weier 2016 中档 `r0=10°, r1=20°`）。
 * 当前没有任何设备给我们眼动数据（Space Pro 是否支持**未核实**），所以这条只是
 * 已经写好、等眼动接入后直接用的口径，**不要**在日志里把它当成实测值。
 */
const val DEFAULT_GAZE_HALF_ANGLE_DEG_WITH_EYE_TRACKING = 12f
