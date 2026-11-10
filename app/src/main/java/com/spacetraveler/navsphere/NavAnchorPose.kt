package com.spacetraveler.navsphere

import com.spacetraveler.flight.FlightQuat
import com.spacetraveler.math.Vec3

/**
 * 锚点模型（旧称「飞船标定物」）的位姿：**Stage 坐标下的位置 + 船体姿态**。
 *
 * ## 它代表什么
 *
 * 它的**位姿刚性绑定飞船本体**：`positionM` = 飞船几何中心、`attitude` = 飞船姿态。
 * 它本身是**标定用的替身模型**，**不是**飞船本体本身 —— 别据此推出
 * "移动模型 = 飞船在空间里瞬移"：位置重标定只活在这份状态里，不写回 `FlightSession`。因此：
 *
 * - 导航球心 = [positionM]，球面朝向 = [attitude]；
 * - 改它 = 重新标定飞船位姿（玩家抓住模型拖动 / 调试指令）；
 * - 飞行控制改姿态时，它**反过来跟着变**（见组合根里的每帧同步）。
 *
 * ## 为什么不带"可见性 / 半径"
 *
 * 那两项是**设置**（平板可调、要持久化），不是位姿。混进来会让
 * "拖动一次"这种纯几何操作顺手改掉用户的偏好。
 *
 * @property positionM 位置（米，Stage 坐标：原点在玩家脚下、+Y 向上、−Z 正前）
 * @property attitude 姿态（**局部 → 世界**，局部约定 `+X` 右 / `+Y` 上 / `−Z` 前）
 */
data class ShipAnchorPose(
    val positionM: Vec3,
    val attitude: FlightQuat,
)

/**
 * 一条"从哪、朝哪"的指向射线（手柄 / 注视都归一成这个）。
 *
 * 单独定义而不复用 `hud.HudPointer`：导航球与 HUD 是两个模块，
 * 共用一个类型会让"HUD 改个字段"变成导航球的编译错误。
 *
 * @property originM 起点（米，Stage）
 * @property direction 方向（不必单位化；零向量视为无效射线）
 */
data class AnchorRay(
    val originM: Vec3,
    val direction: Vec3,
) {

    /**
     * 这条射线是否"指着"某个点（按**夹角**判，不按模型几何判）。
     *
     * 为什么按夹角：锚点模型只有 20 cm，精确的射线-网格求交在 1 m 外
     * 对头动误差（1–2°）毫无意义；夹角容差能保证"指着机身就抓得住"。
     *
     * @param targetM 被指的点（米，Stage）
     * @param toleranceDegrees 允许的夹角（度）
     */
    fun pointsAt(targetM: Vec3, toleranceDegrees: Float): Boolean {
        val toTarget = targetM - originM
        if (toTarget.lengthSquared() < MIN_TARGET_DISTANCE_M * MIN_TARGET_DISTANCE_M) return false
        return NavSphereGeometry.angleBetweenDegrees(direction, toTarget) <= toleranceDegrees
    }

    /** 单位方向；零向量（或过短）时返回 `null`，调用方据此跳过本帧。 */
    fun unitDirection(): Vec3? {
        val unit = direction.normalized()
        return if (unit.lengthSquared() < 0.5f) null else unit
    }
}

/**
 * 抓握拖动锚点模型（**6 自由度**：跟着手走 + 跟着手转）。
 *
 * ## 映射方式
 *
 * - **平移**：保持"抓住那一刻的径向距离"，新位置 = 射线起点 + 新方向 × 该距离。
 *   于是模型始终停在手上的同一条射线上 —— 手往哪指，模型就往哪去。
 * - **旋转**：`delta = 抓住时的方向 → 当前方向` 的最小旋转，右乘到抓住时的姿态上。
 *   手转 10°，模型也转 10°，与模型当前朝向无关（不会自激）。
 *
 * 两者同时发生：玩家换一个指向，模型既挪位也转向。这正是"任意移动旋转"。
 *
 * ## 为什么要有 `armed`（与 BUG-0023 同一类问题的预防）
 *
 * 松开后如果指针**仍停在模型上**，下一帧的握持键还按着就会立刻重新抓住 ——
 * 玩家松手的意图被吃掉，模型会继续跟手漂。所以松手后必须"指针先离开模型"
 * 才允许再次抓取。调试指令 [forceBegin] 不受此限（它本来就是人发的）。
 *
 * 线程：只在帧循环里调，非线程安全。
 */
class NavAnchorDrag(
    private val hitToleranceDegrees: Float = NavSphereSpec.ANCHOR_HIT_TOLERANCE_DEGREES,
) {

    /** 是否正在拖动（`true` 时组合根每帧把返回值写回飞船姿态）。 */
    var grabbed: Boolean = false
        private set

    /** 是否允许开始一次新的抓取；松手后置 `false`，指针离开模型后恢复。 */
    var armed: Boolean = true
        private set

    /** 抓住那一刻的位姿（旋转增量基于它算，避免逐帧累积漂移）。 */
    private var grabbedPose: ShipAnchorPose? = null

    /** 抓住那一刻的射线方向（单位）。 */
    private var grabbedDirection: Vec3 = Vec3.ZERO

    /** 抓住那一刻模型到射线起点的距离（米）。 */
    private var grabbedDistanceM: Float = 0f

    /**
     * 推进一帧。
     *
     * @param ray 本帧的指向射线；`null` = 没有可用输入（手柄没追踪 / 注入关闭）
     * @param pose 锚点**当前**位姿
     * @param gripHeld 握持键是否按住（真机）；模拟器由调试指令注入等效状态
     * @return 正在拖动时返回**新位姿**，否则 `null`
     */
    fun update(ray: AnchorRay?, pose: ShipAnchorPose, gripHeld: Boolean): ShipAnchorPose? {
        val unitDirection = ray?.unitDirection()
        // 先把"指针是否压在模型上"判掉：它同时负责**重新武装**。
        // 必须在握持判定之前做 —— 玩家完全可能先松开握持、把手移开、再按下去，
        // 那时指针已经在别处，若不在这里武装，第二次抓取会被无理由拒绝。
        val hovering = unitDirection != null && ray.pointsAt(pose.positionM, hitToleranceDegrees)
        if (!hovering) armed = true
        if (!gripHeld) {
            if (grabbed) release()
            return null
        }
        if (unitDirection == null) {
            // 追踪丢失：保持抓住状态但本帧不动（不要让模型跳到射线起点）
            return null
        }
        if (grabbed) {
            val basePose = grabbedPose ?: return null
            return draggedPose(basePose, ray.originM, unitDirection)
        }
        if (!armed || !hovering) return null
        begin(ray, pose, unitDirection)
        return null
    }

    /**
     * 强制开始一次拖动（调试指令 `nav anchor grab` 用）。
     *
     * 不判"指针是否指着模型"、也不看 [armed]：模拟器的手柄位姿是死的（KB C37），
     * 没有这条入口就永远验不到拖动链路。抓到之后仍可用 `hud ray <方位> <仰角>`
     * 注入新的指向，从而**逐步**验证旋转与平移。
     *
     * @return `true` = 已开始；射线退化时返回 `false`
     */
    fun forceBegin(ray: AnchorRay, pose: ShipAnchorPose): Boolean {
        val unitDirection = ray.unitDirection() ?: return false
        begin(ray, pose, unitDirection)
        return true
    }

    /** 松手：停止拖动，并要求指针先离开模型才允许再次抓取（幂等）。 */
    fun release() {
        if (!grabbed) {
            // 没抓住时也要考虑"握持键没按"：此时指针离开模型就该武装
            return
        }
        grabbed = false
        grabbedPose = null
        armed = false
    }

    /** 完全复位（换场景 / 调试复位）：清掉暂停与武装状态，等效于"从没抓过"。 */
    fun reset() {
        grabbed = false
        armed = true
        grabbedPose = null
        grabbedDirection = Vec3.ZERO
        grabbedDistanceM = 0f
    }

    private fun begin(ray: AnchorRay, pose: ShipAnchorPose, unitDirection: Vec3) {
        val distance = (pose.positionM - ray.originM).length()
        grabbedDistanceM = distance.coerceIn(MIN_GRAB_DISTANCE_M, MAX_GRAB_DISTANCE_M)
        grabbedDirection = unitDirection
        grabbedPose = pose
        grabbed = true
        armed = true
    }

    /**
     * 由"抓住时位姿 + 当前指向"算出本帧位姿。
     *
     * 旋转增量是**最小旋转**（`aligning`）：手只改指向、不改滚转 ——
     * 一只 6DoF 手柄的指向只有两个自由度，滚转得靠手柄姿态另接
     * （见「未实现」：`nav anchor rot` 目前覆盖滚转）。
     */
    private fun draggedPose(basePose: ShipAnchorPose, originM: Vec3, unitDirection: Vec3): ShipAnchorPose {
        val delta = FlightQuat.aligning(grabbedDirection, unitDirection)
        val newAttitude = (delta * basePose.attitude).normalized()
        val newPosition = originM + unitDirection * grabbedDistanceM
        return ShipAnchorPose(positionM = newPosition, attitude = newAttitude)
    }
}

/**
 * 标定物**能不能被抓**（纯函数，便于单测）。
 *
 * 四个条件缺一不可，每一条对应一个已发生或可预见的问题：
 *
 * | 条件 | 不加会怎样 |
 * | --- | --- |
 * | [gripPressed] 握持键按住 | 只是指着模型就把飞船姿态改掉 |
 * | [anchorVisible] 标定物可见 | 看不见的模型被拖动 = 飞船无缘无故转向（负责人要求隐藏时不可抓） |
 * | [shipStationary] 飞船停稳 | 一边转向一边重标定，姿态真值会被两条路径同时写 |
 * | `!`[hubGrabbed] HUD 中央球没被同一个握持键抓着 | 一次握持同时拖两颗球，两颗互相拉扯 |
 *
 * 「停稳」用 `FlightState.isStationary()` 的判据（线速度与三轴角速度都约等于 0）。
 * 负责人 2026-11-04 明确选的是**线速度与角速度都要≈0**，不是只看速度。
 *
 * @param gripPressed 握持键是否按住（模拟器由调试指令注入等效状态）
 * @param anchorVisible 标定物当前是否可见
 * @param shipStationary 飞船是否停稳（`FlightState.isStationary()`）
 * @param hubGrabbed HUD 中央球是否已被这个握持键抓走
 * @return true = 允许抓握
 */
fun anchorGripAllowed(
    gripPressed: Boolean,
    anchorVisible: Boolean,
    shipStationary: Boolean,
    hubGrabbed: Boolean,
): Boolean = gripPressed && anchorVisible && shipStationary && !hubGrabbed

/** 抓取的最小距离（米）：贴到脸上时"径向距离"没有意义，钳一下避免模型钻到头里。 */
private const val MIN_GRAB_DISTANCE_M = 0.35f

/** 抓取的最大距离（米）：超过一臂半就不是"抓着"，而是"指着远处的点"。 */
private const val MAX_GRAB_DISTANCE_M = 2.5f

/** 目标点离射线起点太近时不判夹角（角度会剧烈抖动）。 */
private const val MIN_TARGET_DISTANCE_M = 0.05f
