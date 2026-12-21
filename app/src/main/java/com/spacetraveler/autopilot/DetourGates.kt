package com.spacetraveler.autopilot

import com.spacetraveler.math.DoubleVec3

/**
 * 一段**背面落点绕行腿**：从船当前方向沿大圆朝落点方向转 [stepDegrees]，
 * 门（gate）落在 [DetourGates.GATE_RADIUS_SHELL_MULTIPLE] 倍接近壳的球面上。
 *
 * @param index 第几段（1 起；180° 那种要绕两段）
 * @param gateDirectionUnit 门的方向（天体固定系单位向量，从**天体中心**出发）
 * @param stepDegrees 本段从"本段起始船方向"朝落点转过的角度（度）
 * @param remainingDegrees 本段结束时"船方向 → 落点方向"的剩余夹角（度）；
 *   ≤ [WaypointAim.MAX_OFFSET_DEGREES] 时下一帧起可以直接瞄准接近壳点下降
 */
data class DetourLeg(
    val index: Int,
    val gateDirectionUnit: DoubleVec3,
    val stepDegrees: Double,
    val remainingDegrees: Double,
)

/**
 * 一帧的绕行决策。
 *
 * @param gateDirectionUnit 本帧该飞的门方向；`null` = 不绕行（按接近壳点 / 球心）
 * @param newLeg 本帧**新生成**的绕行段；`null` = 没有新段（正在飞上一段 / 不绕行）。
 *   日志与读数只在它非空时写，避免每帧刷屏
 */
data class DetourDecision(
    val gateDirectionUnit: DoubleVec3?,
    val newLeg: DetourLeg?,
)

/**
 * 绕行航路的**状态机**（门 / 段数的唯一所有者，JVM 可测）。
 *
 * ## 为什么单独一个类
 *
 * "什么时候开始绕、什么时候换段、什么时候放弃"是这条航路的核心逻辑。
 * 放在组合根的帧循环里就只能靠模拟器验；搬出来之后可以逐帧喂输入断言：
 * 同侧不绕、背面起一段、到门换段、分离角收进锥后清门。
 *
 * ## 不变式
 *
 * - 门一旦算出就**不再跟着船头转**（`gateDirectionUnit` 只在换段 / 清门时改）；
 * - 门一旦算出就**必须飞到**：`clamped` 只在"起第一段"时参与判定，之后不再看它
 * （见 [advance] 的"承诺"一节）；
 * - `legsFlown` 只增不减（除 [reset]）：读到它就知道这个航点绕过几段；
 * - 任何"不需要绕行"的帧都会清门，但**不清段数**（读数与到达日志还要用它）。
 */
class DetourCourse {

    /** 正在飞的门方向；`null` = 当前不需要绕行。 */
    var gateDirectionUnit: DoubleVec3? = null
        private set

    /** 本航点已生成过的段数（0 = 没绕过）。 */
    var legsFlown: Int = 0
        private set

    /** 换航点 / 取消 / 到达时清零（门与段数一起清）。 */
    fun reset() {
        gateDirectionUnit = null
        legsFlown = 0
    }

    /**
     * 推进一帧。
     *
     * ## 承诺（2026-11-25 模拟器实测后补）
     *
     * `clamped` **只在"起第一段"时**参与判定。门一旦算出，就必须飞到门，之后不再看它。
     *
     * 为什么：`clamped` 是"**当前船头** vs 落点"的夹角。船朝门转过去之后，夹角从 155° 掉到
     * 78° 的补角 ≈ 77°，`WaypointAim` 立刻判定"不再夹取" —— 实测（`emulator-5554`）
     * 门在第一帧之后就被撤销，绕行等于没生效，船转回直线并被超巡带着冲到 1.4 AU。
     * 判定"还欠不欠绕行"是**起段时**的问题，不是每帧的问题。
     *
     * @param clamped `WaypointAim` 是否判定为夹取（落点在安全锥外）；只在没有门时生效
     * @param distanceAu 船到天体中心的距离（AU）
     * @param shellRadiusAu 接近壳半径（AU）
     * @param gateRadiusAu 门半径（AU，[DetourGates.gateRadiusAu]）
     */
    fun advance(
        shipDirectionUnit: DoubleVec3,
        targetDirectionUnit: DoubleVec3?,
        clamped: Boolean,
        distanceAu: Double,
        shellRadiusAu: Double,
        gateRadiusAu: Double,
    ): DetourDecision {
        val target = targetDirectionUnit
        val usable =
            target != null &&
                gateRadiusAu.isFinite() &&
                shellRadiusAu.isFinite() &&
                distanceAu.isFinite()
        if (!usable) {
            gateDirectionUnit = null
            return DetourDecision(gateDirectionUnit = null, newLeg = null)
        }
        // 太靠近壳：横向残差本来就归地表接近段，爬升到 6×壳 不划算（也不安全）
        if (distanceAu <= shellRadiusAu * DetourGates.MIN_CORRIDOR_DISTANCE_SHELL_MULTIPLE) {
            gateDirectionUnit = null
            return DetourDecision(gateDirectionUnit = null, newLeg = null)
        }
        val existing = gateDirectionUnit
        if (existing != null) {
            // 已承诺飞这道门：不看 `clamped`，飞到门为止
            if (!DetourGates.isGateReached(shipDirectionUnit, existing, distanceAu, gateRadiusAu)) {
                return DetourDecision(gateDirectionUnit = existing, newLeg = null)
            }
        } else if (!clamped) {
            // 没有门、也不需要绕行：清门但保留段数（读数与到达日志要用）
            return DetourDecision(gateDirectionUnit = null, newLeg = null)
        }
        val leg = DetourGates.nextLeg(shipDirectionUnit, target, legsFlown + 1)
        if (leg == null) {
            // 分离角已收进安全锥：本航点的绕行到此为止
            gateDirectionUnit = null
            return DetourDecision(gateDirectionUnit = null, newLeg = null)
        }
        gateDirectionUnit = leg.gateDirectionUnit
        legsFlown = leg.index
        return DetourDecision(gateDirectionUnit = leg.gateDirectionUnit, newLeg = leg)
    }
}

/**
 * **背面落点绕行航路**的门规划（纯几何，JVM 可测）。
 *
 * ## 它解决什么
 *
 * 巡航瞄准"落点方向上的接近壳点"时，`WaypointAim` 会把方向夹到 80° 安全锥
 * （超过 80° 的直线航迹会穿过天体，见该类的推导）。但夹取式瞄准有一个**极限环**：
 * 瞄准点每帧都定在"当前船方向 +80°"，船转多少它就跟着转多少，
 * 船方向与落点方向的夹角**永远收不掉** —— 模拟器实测背面落点停在 75° 差，
 * 只能靠地表接近段横向滑过约 8 300 km（地球尺度）。
 *
 * 绕行航路把"每帧重算的滑动瞄准点"换成**静态门**：
 *
 * ```text
 * 门 = 沿大圆把船方向朝落点方向转 78°，放在 6×接近壳 的球面上
 * 到门后若剩余仍 > 80°（正背面），再算下一道门；最多两段
 * 剩余 ≤ 80° 后按既有逻辑直接瞄"落点正上方的接近壳点"下降
 * ```
 *
 * 门一旦算出就不再动，船才会真的绕过去；每段是**直线**，段与段之间是可见的转折
 * （负责人 2026-11-25 选择的"显式航点"形态，而不是连续盘旋）。
 *
 * ## 三个数值都是几何推出来的，不是调参
 *
 * 记接近壳半径 `S`、门半径 `G`、门处剩余夹角 `θ`。
 *
 * | 约束 | 推导 | 结论 |
 * | --- | --- | --- |
 * | 绕行段留在**行星系超巡** | 组合根在 `2×S` 处切亚光速；两门之间弦的最低球心距 = `G·cos(step/2)` | `G=6, step=78°` ⇒ `4.66 S > 2 S` |
 * | 到门后剩余必须进安全锥 | `剩余 = 分离 − step` | `step = 78°`（80 − 2 留浮点与死区余量） |
 * | 末段**在落点上方交接**，而不是擦壳 | 末段的最近点在终点 `P` 之外 ⇔ 三角形 `O-P-门` 在 `P` 的角 ≥ 90° ⇔ `G·cosθ ≥ S` | `θ ≤ 80°` ⇒ `G ≥ S/cos80° = 5.76 S`，取 6.0 |
 * | 开头允许从门内爬升 | 从 `r₁` 到 `G` 的直线最近点就是起点（`r₁ ≤ G` 且 `cos∠(r₁,段) ≥ 0`） | 只要 `r₁ > 1.5 S`（接近壳附近交给地表接近更省时） |
 *
 * `G ≥ 5.76 S` 这一条是**反直觉但对**的：门越高，末段在落点处越陡。
 * 取 3×壳时末段会先钻到 `0.987 S` 再爬回落点，交接判据在离落点约 2 700 km 处就触发
 * （`DetourGatesTest` 的采样用例就是锁这个的）。
 *
 * ## 单位与非职责
 *
 * - 输入输出都是单位方向（本项目天体固定系与系内局部同基，见 `SurfaceGeo` 的 `+Y` 极轴）；
 * - 只回答"门在哪、到没到"，不管速度、档位、船位，也不直接改姿态。
 */
object DetourGates {

    /**
     * 绕行门半径（× 接近壳）：**6.0**。
     *
     * 由末段陡度反推：`θ ≤ 80°` 时要 `G ≥ 5.76`。6.0 留 4% 余量（门的半径容差 2%）。
     * 副作用是好的：两个门之间的弦最低点 `6·cos39° = 4.66 × 壳`，整段留在超巡。
     *
     * 注意它**高于**船常驻的巡航高度：从 2.6×壳 出发的航线会先爬升再绕行，
     * 这是几何要求（低门绕过去之后末段会穿壳），不是多余的绕路。
     */
    const val GATE_RADIUS_SHELL_MULTIPLE: Double = 6.0

    /**
     * 单段最大转角（度）：**78°**。
     *
     * 取 `80 − 2`：门处的剩余角必须落进 `WaypointAim` 的安全锥（80°），
     * 留 2° 吸收浮点误差与 1.0° 转向死区；同时 180° 也只要两段（180 → 102 → 24）。
     */
    const val MAX_STEP_DEGREES: Double = 78.0

    /** 门"到了"的角度容差（度）：船方向与门方向夹角 ≤ 它。 */
    const val GATE_REACHED_DEGREES: Double = 8.0

    /**
     * 门"到了"的**半径下界**（比例）：球心距 ≥ `门半径 × 它`。
     *
     * 只按角度判会在船从低空大角度转向时误触发（方位角先到、高度还没爬够），
     * 那一帧开始下降会让末段钻进天体（`r = 1.5 S` 时最近点只有 `0.894 S`）。
     * 0.90 对应的最低末段最近点仍有 `0.9997 S ≈ 1.048 R`（`DetourGatesTest` 锁住）。
     */
    const val GATE_REACHED_RADIUS_MIN_MULTIPLE: Double = 0.90

    /** 门"到了"的**半径上界**（比例）：球心距 ≤ `门半径 × 它`（多给 2% 给交接时刻的帧间位移）。 */
    const val GATE_REACHED_RADIUS_MAX_MULTIPLE: Double = 1.02

    /**
     * 允许开始绕行的最近距离（× 接近壳）：**1.5**。
     *
     * 比这更近时船已经在接近壳边缘，横向残差本来就要交给地表接近段的横向对准；
     * 这时再爬升到 6×壳 绕一圈，时间与观感都不划算。1.5 也保证爬升段的最近点
     * 不会贴到壳（见类注释的表格）。
     */
    const val MIN_CORRIDOR_DISTANCE_SHELL_MULTIPLE: Double = 1.5

    /** 判零阈值（方向向量长度平方）：与 `WaypointAim` / `GroundTrackAlign` 同一量级。 */
    private const val DEGENERATE_EPSILON = 1e-12

    /**
     * 门所在球面的半径（AU）。
     *
     * @param shellRadiusAu 接近壳半径（AU）；非法时返回 `NaN`（调用方据此放弃绕行）
     */
    fun gateRadiusAu(shellRadiusAu: Double): Double {
        if (!(shellRadiusAu > 0.0) || !shellRadiusAu.isFinite()) return Double.NaN
        return shellRadiusAu * GATE_RADIUS_SHELL_MULTIPLE
    }

    /**
     * 下一段绕行门。
     *
     * @param shipDirectionUnit 天体中心 → 船 的方向（不必单位化）
     * @param targetDirectionUnit 天体中心 → 落点 的方向（不必单位化）
     * @param legIndex 这是第几段（1 起；只用于读数与日志）
     * @return `null` = 不需要绕行（分离角已在安全锥内）或输入退化
     */
    fun nextLeg(
        shipDirectionUnit: DoubleVec3,
        targetDirectionUnit: DoubleVec3,
        legIndex: Int,
    ): DetourLeg? {
        val ship = shipDirectionUnit.normalized()
        val target = targetDirectionUnit.normalized()
        if (ship.lengthSquared() < DEGENERATE_EPSILON) return null
        if (target.lengthSquared() < DEGENERATE_EPSILON) return null
        val separationDegrees = GroundTrackAlign.angularSeparationDegrees(ship, target)
        if (!separationDegrees.isFinite()) return null
        if (separationDegrees <= WaypointAim.MAX_OFFSET_DEGREES) return null
        val stepDegrees = minOf(MAX_STEP_DEGREES, separationDegrees)
        // 沿大圆朝落点转 step：单位球上走 step 弧度（`radiusM = 1.0` 时 stepM 就是弧度）
        val gate =
            GroundTrackAlign.stepToward(
                fromUnit = ship,
                toUnit = target,
                stepM = Math.toRadians(stepDegrees),
                radiusM = 1.0,
            )
        if (gate.lengthSquared() < DEGENERATE_EPSILON) return null
        return DetourLeg(
            index = legIndex,
            gateDirectionUnit = gate.normalized(),
            stepDegrees = stepDegrees,
            remainingDegrees = separationDegrees - stepDegrees,
        )
    }

    /**
     * 是否已经到门：**方向容差与半径带两个判据同时成立**。
     *
     * @param shipDirectionUnit 天体中心 → 船 的方向
     * @param gateDirectionUnit 门方向（[nextLeg] 的产物）
     * @param distanceAu 船到天体中心的距离（AU）
     * @param gateRadiusAu 门半径（AU，[gateRadiusAu] 的产物）
     */
    fun isGateReached(
        shipDirectionUnit: DoubleVec3,
        gateDirectionUnit: DoubleVec3,
        distanceAu: Double,
        gateRadiusAu: Double,
    ): Boolean {
        if (!distanceAu.isFinite() || !(gateRadiusAu > 0.0) || !gateRadiusAu.isFinite()) return false
        if (distanceAu < gateRadiusAu * GATE_REACHED_RADIUS_MIN_MULTIPLE) return false
        if (distanceAu > gateRadiusAu * GATE_REACHED_RADIUS_MAX_MULTIPLE) return false
        return GroundTrackAlign.angularSeparationDegrees(shipDirectionUnit, gateDirectionUnit) <=
            GATE_REACHED_DEGREES
    }
}
