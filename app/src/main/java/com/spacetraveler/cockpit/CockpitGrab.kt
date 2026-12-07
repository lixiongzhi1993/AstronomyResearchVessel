package com.spacetraveler.cockpit

import com.spacetraveler.math.DoubleVec3

/**
 * 物体的**抓握类别**（用户 2026-12-03 定的三类）。
 *
 * | 类 | 语义 | 当前物体 |
 * | --- | --- | --- |
 * | [FIXED] | 不可抓握 / 不可移动 | 暂时没有 |
 * | [ANCHORED] | **长按**可抓握部的抓握点才能拿起，放下即锁定；再拿要重新长按 | 舷窗（边框）、三维星图（下方白桌）、传送门（门框）、速度推杆（底座）、飞行摇杆（底座）、中央仪表台（整体） |
 * | [FREE] | 随时可以抓握 | 暂时没有 |
 *
 * 为什么要有类别而不是一个布尔：三类物体的**门槛不同**（长按时长 / 是否允许移动），
 * 用枚举把"哪种行为"写在一处，交互层不再散落 `if`。
 */
enum class CockpitGrabClass {

    /** 固定件：不响应抓握。 */
    FIXED,

    /** 锚定抓握：在可抓握部位上长按 [CockpitGrabCatalog.DEFAULT_HOLD_SECONDS] 秒才拿起。 */
    ANCHORED,

    /** 自由抓握：按上就拿起（没有锁定语义）。 */
    FREE,
}

/**
 * 一件可抓握物体的**抓握描述**。
 *
 * @param id 稳定标识（日志 / 调试指令 / 状态机都用它，不要用显示名当键）
 * @param label 中文名（日志与人读）
 * @param grabClass 抓握类别
 * @param grabArea 可抓握部位的人读说明（"底座" / "边框" / "整体"）
 */
data class CockpitGrabTarget(
    val id: String,
    val label: String,
    val grabClass: CockpitGrabClass,
    val grabArea: String,
)

/**
 * 当前项目的抓握清单（唯一数据源）。
 *
 * 交互层只按 [id] 找物体，不自己判断"这是不是舷窗"——加一件新物体 = 这里加一行 +
 * 在对应 rig 上暴露抓握点，不改状态机。
 */
object CockpitGrabCatalog {

    /** 锚定抓握的长按时长（秒）。用户暂定 3 s；调试指令可以临时改，产品默认值只有这一处。 */
    const val DEFAULT_HOLD_SECONDS: Double = 3.0

    /** 舷窗：可抓握部位是**边框**（窗面是 Portal，抓它等于抓一块屏幕）。 */
    val porthole = CockpitGrabTarget("porthole", "舷窗", CockpitGrabClass.ANCHORED, "边框")

    /** 三维星图：抓**下方白桌**，不抓星图本体（球体没有"手位"）。 */
    val starMap = CockpitGrabTarget("starmap", "三维星图", CockpitGrabClass.ANCHORED, "下方白桌")

    /** 传送门：抓**门框**。 */
    val portal = CockpitGrabTarget("portal", "传送门", CockpitGrabClass.ANCHORED, "门框")

    /** 速度推杆：抓**底座**（握把是关节，抓它会把滑架顶到行程外）。 */
    val throttle = CockpitGrabTarget("throttle", "速度推杆", CockpitGrabClass.ANCHORED, "底座")

    /** 飞行摇杆：抓**底座**（杆是旋转关节）。 */
    val joystick = CockpitGrabTarget("joystick", "飞行摇杆", CockpitGrabClass.ANCHORED, "底座")

    /** 中央仪表台：抓**整体**（单网格，没有可分解的部件）。 */
    val console = CockpitGrabTarget("console", "中央仪表台", CockpitGrabClass.ANCHORED, "整体")

    /** 全部物体（顺序固定：同一帧多个候选时按这个顺序取第一个）。 */
    val all: List<CockpitGrabTarget> =
        listOf(porthole, starMap, portal, throttle, joystick, console)

    /** 按 id 查；未知 id 返回 `null`（调用方按"没有目标"处理，不要抛）。 */
    fun find(id: String): CockpitGrabTarget? = all.firstOrNull { it.id == id }

    /** 本类别的长按时长（秒）。[CockpitGrabClass.FIXED] 用正无穷表示永不成立。 */
    fun holdSecondsOf(grabClass: CockpitGrabClass): Double =
        when (grabClass) {
            CockpitGrabClass.ANCHORED -> DEFAULT_HOLD_SECONDS
            CockpitGrabClass.FREE -> 0.0
            CockpitGrabClass.FIXED -> Double.POSITIVE_INFINITY
        }
}

/**
 * **长按抓握**的状态机（纯函数、零 SDK、时间由调用方注入）。
 *
 * ## 三个状态
 *
 * ```
 * IDLE ──按住可抓握点──▶ CHARGING ──满 3 s──▶ GRABBED
 *   ▲                        │                    │
 *   └────松开 / 指走开────────┘       松开（放下即锁定）┘
 * ```
 *
 * 两条容易漏的规则：
 *
 * 1. **放下之后必须重新长按**：`GRABBED → IDLE` 发生在松手那一帧，下一次要再走一遍
 *    `CHARGING`（不能"松手再按立刻又拿起"）；
 * 2. **CHARGING 期间指走开 / 换目标 = 取消**，不是"接着攒"：否则玩家可以每件物体各按 1 s，
 *    攒满 3 s 后随便抓一件。
 *
 * ## 为什么状态机不做"抓起后跟手"
 *
 * 跟手是位姿问题（手 → 物体偏移），由适配层每帧算；状态机只回答"现在能不能抓 / 抓着没有"。
 * 混在一起会让单测必须构造手部位姿，而这里的核心判据只有时间与目标。
 *
 * @param holdSeconds 长按时长（秒）；`<= 0` 表示瞬时抓握（[CockpitGrabClass.FREE]）
 */
class CockpitGrabHold(private val holdSeconds: Double = CockpitGrabCatalog.DEFAULT_HOLD_SECONDS) {

    /** 抓握阶段。 */
    enum class Phase {

        /** 没有在抓、也没有在攒时长。 */
        IDLE,

        /** 正在按住可抓握点攒时长。 */
        CHARGING,

        /** 已抓起（物体跟手）。 */
        GRABBED,
    }

    /**
     * 一帧的对外状态。
     *
     * @param phase 阶段
     * @param targetId 当前目标（`null` = 没有指向任何可抓握点）
     * @param progress 长按进度 `0..1`（`GRABBED` 时恒为 1）
     */
    data class State(
        val phase: Phase = Phase.IDLE,
        val targetId: String? = null,
        val progress: Float = 0f,
    )

    private var phase: Phase = Phase.IDLE
    private var targetId: String? = null
    private var chargeStartedAtSeconds: Double = 0.0
    private var progress: Float = 0f

    /** 当前状态（不推进）。 */
    fun state(): State = State(phase = phase, targetId = targetId, progress = progress)

    /**
     * 推进一帧。
     *
     * @param aimedTargetId 本帧射线 / 距离命中的可抓握物体 id；`null` = 没有命中
     * @param gripHeld 握持键是否按住
     * @param nowSeconds 单调时钟（秒）；只要单调即可，不要求从 0 开始
     * @return 本帧状态
     */
    fun update(aimedTargetId: String?, gripHeld: Boolean, nowSeconds: Double): State {
        if (!nowSeconds.isFinite()) return state()
        when (phase) {
            Phase.GRABBED -> {
                if (!gripHeld) {
                    // 放下：物体留在原地并**重新锁定**，下一次要再长按。
                    phase = Phase.IDLE
                    targetId = null
                    progress = 0f
                }
            }

            Phase.CHARGING -> {
                val cancelled = !gripHeld || aimedTargetId == null || aimedTargetId != targetId
                if (cancelled) {
                    phase = Phase.IDLE
                    targetId = null
                    progress = 0f
                } else {
                    val elapsed = nowSeconds - chargeStartedAtSeconds
                    progress = if (holdSeconds <= 0.0) 1f else (elapsed / holdSeconds).toFloat().coerceIn(0f, 1f)
                    if (progress >= 1f) {
                        phase = Phase.GRABBED
                        progress = 1f
                    }
                }
            }

            Phase.IDLE -> {
                if (gripHeld && aimedTargetId != null) {
                    targetId = aimedTargetId
                    if (holdSeconds <= 0.0) {
                        phase = Phase.GRABBED
                        progress = 1f
                    } else {
                        phase = Phase.CHARGING
                        chargeStartedAtSeconds = nowSeconds
                        progress = 0f
                    }
                }
            }
        }
        return state()
    }

    /**
     * 强制进入"已抓起"（**调试后门**：模拟器不派发握持事件，3 s 长按无法在模拟器上完成）。
     *
     * 产品路径**不要**调它：正常路径必须先走 `CHARGING` 满时长。
     * 这里仍把 [State.progress] 置 1，随后的松手/放下语义与自然抓起完全一致。
     */
    fun forceGrab(targetId: String) {
        phase = Phase.GRABBED
        this.targetId = targetId
        progress = 1f
    }

    /**
     * 强制松手（切 Stage / 释放装配 / 调试指令）。
     *
     * 物体留在原地并重新锁定，与自然松手同一条路径。
     */
    fun release() {
        phase = Phase.IDLE
        targetId = null
        progress = 0f
    }
}

/**
 * 抓握点命中判据：**射线到抓握点的距离**（球体近似）。
 *
 * 为什么用球而不是"打到模型的三角面"：可抓握部位是设计口径（底座 / 边框 / 整体），
 * 不是网格上的某个面；球体判据可以脱离引擎单测，也不受模型版本替换影响。
 *
 * @param rayOriginM 射线起点（米，装配根坐标）
 * @param rayDirection 射线方向（不必单位化）
 * @param anchorM 抓握点（米，同一坐标系）
 * @param radiusM 抓握区半径（米）：射线离抓握点多近才算"指到了"
 * @param maxDistanceM 最大抓握距离（米）：从射线起点算，超过它不算
 * @return 是否命中
 */
fun aimedAtGrabPoint(
    rayOriginM: DoubleVec3,
    rayDirection: DoubleVec3,
    anchorM: DoubleVec3,
    radiusM: Double,
    maxDistanceM: Double,
): Boolean {
    if (!radiusM.isFinite() || radiusM <= 0.0) return false
    if (!maxDistanceM.isFinite() || maxDistanceM <= 0.0) return false
    val direction = rayDirection.normalized()
    if (direction.lengthSquared() < 1e-12) return false
    val toAnchor = anchorM - rayOriginM
    val along = DoubleVec3.dot(toAnchor, direction)
    // 抓握点在射线背后：不算命中（否则"身后"的物体也会被抓）
    if (along < 0.0 || along > maxDistanceM) return false
    val perpendicular = toAnchor - direction * along
    return perpendicular.length() <= radiusM
}
