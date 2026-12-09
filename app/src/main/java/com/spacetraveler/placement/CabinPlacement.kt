package com.spacetraveler.placement

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * 舱内物体**可以放在哪种面上**（用户 2026-12-06 定的三类）。
 *
 * 用枚举而不是布尔，是因为"必须贴墙"与"墙/地都行"不是同一条规则：
 * 前者拒绝虚空与地面，后者拒绝虚空但接受两种承载面。
 */
enum class CabinPlacementRule {

    /** 可以虚空放置（不贴任何面）。不贴墙的舷窗呈现透明玻璃。 */
    VOID_ALLOWED,

    /** 必须贴墙放置。 */
    WALL_ONLY,

    /** 必须贴墙或贴地（沉浸式星图）。 */
    WALL_OR_FLOOR,
}

/**
 * 一件舱内物体的放置规则（唯一数据源）。
 *
 * @param id 稳定标识（与 `com.spacetraveler.interaction.GrabCatalog` / `HudInventoryItem` 的 id 对齐）
 * @param label 中文名（日志与人读）
 * @param rule 允许的承载面
 * @param hasVolume 是否有实体体积（沉浸式星图内部无体积，但仍与墙碰撞）
 */
data class CabinPlacementSpec(
    val id: String,
    val label: String,
    val rule: CabinPlacementRule,
    val hasVolume: Boolean,
)

/**
 * 舱内物体放置规则清单。
 *
 * 舷窗的 id 与抓握清单一致（`porthole`），但舷窗不在 HUD 清单里：
 * 它由舷窗编辑器创建，规则只用于"能不能放在这里"的判定。
 */
object CabinPlacementCatalog {

    /** 速度推杆：可以虚空放置。 */
    val throttle = CabinPlacementSpec("throttle", "速度推杆", CabinPlacementRule.VOID_ALLOWED, hasVolume = true)

    /** 飞行摇杆：可以虚空放置。 */
    val joystick = CabinPlacementSpec("joystick", "飞行摇杆", CabinPlacementRule.VOID_ALLOWED, hasVolume = true)

    /** 中央仪表台：可以虚空放置。 */
    val console = CabinPlacementSpec("console", "中央仪表台", CabinPlacementRule.VOID_ALLOWED, hasVolume = true)

    /** 平板电脑：可以虚空放置。 */
    val tablet = CabinPlacementSpec("tablet", "平板电脑", CabinPlacementRule.VOID_ALLOWED, hasVolume = true)

    /** 舷窗：可以虚空放置（不贴墙时呈现透明玻璃）。 */
    val porthole = CabinPlacementSpec("porthole", "舷窗", CabinPlacementRule.VOID_ALLOWED, hasVolume = true)

    /** 天文望远镜：必须贴墙（球冠窗只能长在竖直墙面上）。 */
    val telescope = CabinPlacementSpec("telescope", "天文望远镜", CabinPlacementRule.WALL_ONLY, hasVolume = true)

    /** 沉浸式星图：必须贴墙或贴地；内部无体积，但与房间墙壁有体积碰撞。 */
    val starMap =
        CabinPlacementSpec("starmap", "沉浸式星图", CabinPlacementRule.WALL_OR_FLOOR, hasVolume = false)

    /** 全部规则（顺序固定，便于日志复现）。 */
    val all: List<CabinPlacementSpec> = listOf(throttle, joystick, console, tablet, porthole, telescope, starMap)

    /** 按 id 查；未知 id 返回 `null`。 */
    fun find(id: String): CabinPlacementSpec? = all.firstOrNull { it.id == id }
}

/**
 * 舱内物体的**水平足迹**（OBB：中心 + 半尺寸 + 绕 Y 偏航）。
 *
 * 坐标是 Stage 水平坐标（米）：`x` 向右、`z` 向玩家身后，偏航 0 时半尺寸沿坐标轴。
 * 只用 OBB 而不做三角网格碰撞：舱内物体都是规则外形，OBB 已能表达"这两件撞上了"。
 *
 * @param centerX 中心 x（米）
 * @param centerZ 中心 z（米）
 * @param halfWidth 局部 x 半宽（米）
 * @param halfDepth 局部 z 半深（米）
 * @param yawRadians 局部 x 轴绕 +Y 的旋转（弧度）
 */
data class CabinFootprint(
    val centerX: Float,
    val centerZ: Float,
    val halfWidth: Float,
    val halfDepth: Float,
    val yawRadians: Float = 0f,
) {

    /** 局部右轴在世界 x 上的分量：偏航 0 时 = 1。 */
    val rightX: Float get() = cos(yawRadians)

    /** 局部右轴在世界 z 上的分量：偏航 0 时 = 0。 */
    val rightZ: Float get() = -sin(yawRadians)

    /** 局部前轴在世界 x 上的分量：偏航 0 时 = 0。 */
    val forwardX: Float get() = sin(yawRadians)

    /** 局部前轴在世界 z 上的分量：偏航 0 时 = 1。 */
    val forwardZ: Float get() = cos(yawRadians)
}

/**
 * 舱内体积碰撞（纯函数，平面 OBB）。
 *
 * 用途只有两个：
 * - 默认摆位自检（驾驶三件套不能重叠）；
 * - 放置 / 抓握移动时的"这一下会撞上谁"。
 *
 * 不做三维判定：舱内物体都立在地板或贴在同一面墙上，水平足迹重叠就足以判"撞了"。
 * 需要判高低的场合（星图内部无体积）由 [CabinPlacementSpec.hasVolume] 先过滤。
 */
object CabinCollision {

    /** 判定容差（米）：小于它的重叠当作贴边。 */
    const val EPSILON_M: Float = 1e-4f

    /**
     * 两个水平足迹是否重叠（分离轴定理）。
     *
     * @param gap 额外间距（米）：0 = 只判重叠；>0 时"贴得比 gap 近"也算重叠
     */
    fun overlaps(first: CabinFootprint, second: CabinFootprint, gap: Float = 0f): Boolean {
        val axes =
            listOf(
                Pair(first.rightX, first.rightZ),
                Pair(first.forwardX, first.forwardZ),
                Pair(second.rightX, second.rightZ),
                Pair(second.forwardX, second.forwardZ),
            )
        for ((axisX, axisZ) in axes) {
            val length = kotlin.math.hypot(axisX, axisZ)
            if (length < EPSILON_M) continue
            val nx = axisX / length
            val nz = axisZ / length
            val firstProjection = projectionRadius(first, nx, nz)
            val secondProjection = projectionRadius(second, nx, nz)
            val centerDistance = abs((second.centerX - first.centerX) * nx + (second.centerZ - first.centerZ) * nz)
            val required = firstProjection + secondProjection + gap
            if (centerDistance > required - EPSILON_M) return false
        }
        return true
    }

    /** 足迹在轴 `(nx, nz)` 上的投影半径（米）。 */
    private fun projectionRadius(footprint: CabinFootprint, nx: Float, nz: Float): Float {
        val alongRight = abs(footprint.rightX * nx + footprint.rightZ * nz)
        val alongForward = abs(footprint.forwardX * nx + footprint.forwardZ * nz)
        return alongRight * footprint.halfWidth + alongForward * footprint.halfDepth
    }
}

/**
 * 舱内物体默认摆位的**足迹表**（尺寸依据见各常量注释）。
 *
 * 三件套的足迹来自 `CockpitOcclusionRig` 的离线包络；仪表台按托盘跨度（本地 z ±0.325 m）
 * 取半宽，而不是用平板槽位的粗略盒 —— 仪表台被绕 Y 转 −90° 后，本地 z 变成世界 x，
 * 这一项决定"推杆到底会不会压到仪表台侧面"。
 */
object CabinFootprints {

    /** 中央仪表台：本地 x ±0.25 m、z ±0.36 m；装配根偏航 −90°。 */
    val consoleAtOrigin =
        CabinFootprint(0f, 0f, halfWidth = 0.25f, halfDepth = 0.36f, yawRadians = -Math.PI.toFloat() / 2f)

    /** 速度推杆：0.327 × 0.268 m 外接盒的一半。 */
    val throttleAtOrigin = CabinFootprint(0f, 0f, halfWidth = 0.164f, halfDepth = 0.134f)

    /** 飞行摇杆：0.204 × 0.196 m 外接盒的一半。 */
    val joystickAtOrigin = CabinFootprint(0f, 0f, halfWidth = 0.102f, halfDepth = 0.098f)

    /**
     * 三件套默认横向位置（米）。
     *
     * 仪表台转过 −90° 后世界 x 半宽 = 本地 z 半宽 0.36 m；推杆半宽 0.164 m。
     * 要留 0.06 m 间隙，`x ≥ 0.36 + 0.164 + 0.06 = 0.584`，取 0.60。
     * 旧值 0.46 会让推杆内缘压进仪表台侧面约 0.06 m —— 这就是用户报的"三件套默认重叠"。
     */
    const val DEFAULT_CONTROL_X_M: Float = 0.60f

    /**
     * 三件套默认纵向位置（米）：仪表台在 −0.98，两杆在 −0.54（玩家手自然落点）。
     *
     * 2026-12-09（用户第 1 条）：两杆由 −0.84 **后移 0.30 m** 到 −0.54，仪表台不动。
     * 目的是让仪表台**单独前出**——旧值下两杆的深度区间 `[−0.974, −0.706]`
     * 与仪表台 `[−1.282, −0.678]` 相叠（两者并排挤在同一层）；
     * 后移后两杆变成 `[−0.674, −0.406]`，与仪表台后缘只差 4 mm，仪表台整体落在两杆之前。
     * 想要更大间隙改这里（只影响 `CockpitLayout` 派生的出厂摆位，不用改 rig）。
     */
    const val DEFAULT_CONSOLE_Z_M: Float = -0.98f
    const val DEFAULT_CONTROL_Z_M: Float = -0.54f
}
