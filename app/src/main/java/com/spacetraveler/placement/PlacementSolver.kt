package com.spacetraveler.placement

import com.spacetraveler.hud.HudInventoryItem
import com.spacetraveler.math.Vec3
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * 一件召唤物的**落地形态**（决定虚影能落在哪种面上）。
 *
 * 用户 2026-12-03 第 7 条："天文望远镜只能贴墙放置"，其余物品落在地面。
 * 这里只表达"允许落在什么面"，**不含**任何 rig / SDK 语义。
 */
enum class PlacementForm {

    /** 只能落在地面（地板 / 甲板）。 */
    FLOOR,

    /** 只能贴在竖直墙面上。 */
    WALL,

    /**
     * 地面与墙面都可以（沉浸星图立方体，需求 2026-12-04 第 11 条：
     * "立方体空间可以放置在水平平面，或者附着在墙面固定"）。
     *
     * 求解器取射线**最早命中**的那一面，结果里的 `form` 仍是实际的 [FLOOR] / [WALL]。
     */
    EITHER,

    /**
     * **不吸附任何承载面**：落点由手给（凌空放置，用户 2026-12-08 R14：
     * 「驾驶组件可以凌空放置」）。
     *
     * 抛物线求解器对它**没有意义**（沿射线求出的地面 / 墙面交点不是它的落点），
     * 所以 [PlacementSolver.solve] 遇到这一形态直接返回"不可放置 + 原因"，
     * 绝不去猜一个交点。真正的落点来自 `PlacementMode.HAND_FOLLOW` 那条路径。
     */
    FREE,
}

/**
 * 物品允许落在什么面上；`null` = 这件物品不落地（直接出现在眼前 / 只是动作入口）。
 *
 * 数据来自 [`PlacementRules`]（唯一权威表）；本函数只是给老调用点留的薄包装。
 *
 * @param item hud-4 清单里的一件物品
 */
fun placementFormOf(item: HudInventoryItem): PlacementForm? = PlacementRules.find(item)?.surfaces

/**
 * 房间的一面竖直墙（摆放判定的输入，**不是**房间扫描类型）。
 *
 * 为什么不直接用 `room.WallPlane`：本包的求解器要能在 JVM 单测里构造任意房间，
 * 而 `WallPlane` 带网格补丁、语义标签等平台/扫描字段。组合根负责把扫描结果翻译成这里。
 *
 * @param centerM 墙面中心（Stage 米）
 * @param normal 朝向房间内侧的单位法线（水平分量归一化；y 分量被忽略）
 * @param halfWidthM 沿墙面的半宽（米）
 * @param halfHeightM 沿竖直方向的半高（米）
 */
data class PlacementWall(
    val centerM: Vec3,
    val normal: Vec3,
    val halfWidthM: Float,
    val halfHeightM: Float,
) {

    /** 墙面水平方向单位向量（与法线垂直，右手系）。 */
    val right: Vec3
        get() {
            val horizontal = Vec3(normal.x, 0f, normal.z)
            val length = horizontal.length()
            if (length < EPSILON) return Vec3(1f, 0f, 0f)
            val n = horizontal / length
            return Vec3(-n.z, 0f, n.x)
        }

    /** 墙面竖直方向单位向量。 */
    val up: Vec3
        get() = Vec3(0f, 1f, 0f)
}

/**
 * 一个可摆放的房间参照面集合。
 *
 * @param floorHeightM 地板在 Stage 里的高度（米）；模拟器假房间实测 y≈0.39 m
 * @param walls 竖直墙面
 */
data class PlacementRoom(
    val floorHeightM: Float,
    val walls: List<PlacementWall> = emptyList(),
)

/**
 * 抛物线的采样点（纯函数，可单测）。
 *
 * ## 为什么不用平台物理
 *
 * 这是**瞄准辅助线**，不是弹道模拟：玩家要看的是"松手后物件落在哪"，所以要的是
 * 一条稳定、可预期的曲线。用固定初速 + 重力常量采样，和手柄方向解耦，换设备不漂。
 */
object PlacementTrajectory {

    /** 初始速度（m/s）。4.6 ≈ "往前轻轻一抛"，4 m 外落地约需 1.1 s。 */
    const val SPEED_MPS: Float = 4.6f

    /** 重力加速度（m/s²，取地表值；舱内也用它，判据统一）。 */
    const val GRAVITY_MPS2: Float = 9.81f

    /** 采样总时长（秒）。要盖住最大射程（[PlacementSolver.MAX_REACH_M]）再加余量。 */
    const val DURATION_SECONDS: Float = 1.6f

    /** 采样段数。28 段在 4 m 处相邻点间距约 0.25 m，够判面不够精确时再由线段插值补。 */
    const val STEPS: Int = 28

    /**
     * 从 [originM] 沿 [direction] 抛出的采样点（含起点，共 [STEPS] + 1 个）。
     *
     * @param originM 起点（Stage 米），通常是右手柄位置
     * @param direction 单位方向；零向量时返回空列表（调用方按"没有指向"处理）
     */
    fun points(originM: Vec3, direction: Vec3): List<Vec3> {
        if (direction.lengthSquared() < EPSILON) return emptyList()
        val dir = direction.normalized()
        val dt = DURATION_SECONDS / STEPS
        val velocity = Vec3(
            dir.x * SPEED_MPS,
            dir.y * SPEED_MPS,
            dir.z * SPEED_MPS,
        )
        val points = ArrayList<Vec3>(STEPS + 1)
        for (index in 0..STEPS) {
            val t = dt * index
            points += Vec3(
                originM.x + velocity.x * t,
                originM.y + velocity.y * t - 0.5f * GRAVITY_MPS2 * t * t,
                originM.z + velocity.z * t,
            )
        }
        return points
    }
}

/**
 * 一次摆放求解的结果。
 *
 * @param positionM 物件锚点（落地形态 FLOOR = 地面接触点；WALL = 墙面接触点）；
 *   `null` = 抛物线没落到任何面上
 * @param form 实际落在哪种面上；`null` = 没落到面
 * @param yawRadians 物件朝向（弧度，绕 +Y；0 = 面向 Stage −Z）
 * @param distanceM 起点到锚点的水平距离（米）
 * @param valid 是否允许放置；`false` 时虚影显示红色
 * @param reason 给人看的一句话（日志 / HUD 提示共用）
 * @param inwardNormalM 墙面落点的**朝向房间内侧**单位法线；地面 / 没落点 = `null`。
 *   星图要贴墙时用它把立方体中心从墙面往里推半个边长。
 */
data class PlacementSolve(
    val positionM: Vec3?,
    val form: PlacementForm?,
    val yawRadians: Float,
    val distanceM: Float,
    val valid: Boolean,
    val reason: String,
    val inwardNormalM: Vec3? = null,
) {
    /** 一行读数（调试指令与日志用）。 */
    fun describe(): String {
        val at = positionM?.let { "(${fmt(it.x)}, ${fmt(it.y)}, ${fmt(it.z)})m" } ?: "—"
        return "虚影 ${if (valid) "可放置" else "不可放置"} 落点=$at 形态=${form?.name ?: "无"} 距离=${fmt(distanceM)}m · $reason"
    }

    private fun fmt(value: Float): String = String.format(java.util.Locale.US, "%.2f", value)
}

/**
 * 抛物线落点求解（纯函数）。
 *
 * ## 判定顺序（每一步都是"先发生的那件事"）
 *
 * 1. 沿采样点找**最早**的相交：地板（水平面 `y = floorHeightM`）或墙面（竖直矩形）。
 * 2. 最早相交决定形态；形态不匹配物品 → 不可放置（红虚影），不硬拽到另一种面上。
 *    - 望远镜指到地板 → 红，理由"望远镜只能贴墙"；
 *    - 其他物品指到墙 → 红，理由"前面是墙，放不下"。
 * 3. 距离闸：`MIN_REACH_M..MAX_REACH_M`，太近会与玩家 / HUD 重叠，太远够不着。
 *
 * 不检查家具碰撞：房间扫描给的是墙与地板，家具遮挡是渲染层的事（见 `RoomMeshOccluder`）。
 * 这一条写在这里，免得以后有人以为是漏了。
 */
object PlacementSolver {

    /** 最近摆放距离（米）。0.6 m ≈ 半臂长，比这更近物品会插进玩家身体。 */
    const val MIN_REACH_M: Float = 0.6f

    /** 最远摆放距离（米）。4.0 m 再远虚影就落到对面墙根，玩家也读不清落点。 */
    const val MAX_REACH_M: Float = 4.0f

    /**
     * 沉浸式星图立方体的**中心**（Stage 米）：虚影与确认放置**共用这一份换算**。
     *
     * ## 为什么必须是同一个函数
     *
     * 2026-12-08 之前虚影用"接触点 + 半高"（= 地面 + 1.0 m），而确认放置把中心抬到
     * `IMMERSIVE_CUBE_CENTER_HEIGHT_M`（= 地面 + 1.45 m）—— 虚影比实物低 0.45 m，
     * 玩家照着虚影确认，实物却从他看的位置往上跳了将近半米。
     * 这正是本项目反复踩的"两份真值源"形态（BUG-0020 / BUG-0300 / BUG-0307）。
     *
     * @param contactM 射线与地面 / 墙面的接触点（Stage 米）
     * @param form 命中的面：`WALL` = 贴墙，其余按落地处理
     * @param cubeHalfM 立方体半边长（米）= 沉浸星图 `params.cubeEdgeM / 2`
     * @param floorY 地板高度（Stage 米）
     * @param centerHeightM 落地形态的中心高度（米，相对地板）
     * @param wallGapM 贴墙形态背面与墙面的间隙（米）
     * @param inwardNormalM 墙面**朝房间内侧**的法向（`WALL` 时必须给；缺省按 +Z）
     * @return 立方体中心（Stage 米）
     */
    fun immersiveCubeCenterM(
        contactM: Vec3,
        form: PlacementForm,
        cubeHalfM: Float,
        floorY: Float,
        centerHeightM: Float,
        wallGapM: Float,
        inwardNormalM: Vec3? = null,
    ): Vec3 {
        if (form != PlacementForm.WALL) {
            // 落地：钉在地板上方固定高度（不跟着射线交点上下漂）
            return Vec3(contactM.x, floorY + centerHeightM, contactM.z)
        }
        val inward = inwardNormalM ?: Vec3(0f, 0f, 1f)
        val push = cubeHalfM + wallGapM
        return Vec3(
            // 贴墙：中心沿内法线从墙面推进"半个边长 + 间隙"，否则一半埋进墙里
            contactM.x + inward.x * push,
            // 高度不许低于"底面贴地"的位置，否则立方体穿地板
            contactM.y.coerceAtLeast(floorY + cubeHalfM),
            contactM.z + inward.z * push,
        )
    }

    /**
     * 求解一次摆放。
     *
     * @param form 物品落地形态（来自 [placementFormOf]）
     * @param originM 射线起点（Stage 米）
     * @param direction 射线方向（任意长度，内部归一化）
     * @param room 房间参照面
     */
    fun solve(
        form: PlacementForm,
        originM: Vec3,
        direction: Vec3,
        room: PlacementRoom,
    ): PlacementSolve {
        // 凌空物品的落点由手给（`PlacementMode.HAND_FOLLOW`），沿射线求交点只会给出
        // 一个"地板上/墙上的点"——那不是它的落点。宁可明确拒绝，不要静默吸到面上。
        if (form == PlacementForm.FREE) {
            return PlacementSolve(
                positionM = null,
                form = null,
                yawRadians = 0f,
                distanceM = 0f,
                valid = false,
                reason = "凌空物品跟手放置，不走抛物线求解",
            )
        }
        val points = PlacementTrajectory.points(originM, direction)
        if (points.isEmpty()) {
            return PlacementSolve(
                positionM = null,
                form = null,
                yawRadians = 0f,
                distanceM = 0f,
                valid = false,
                reason = "没有指向",
            )
        }
        val floor = floorHit(points, room.floorHeightM)
        val wall = wallHit(points, room.walls)
        val earliest =
            when {
                floor == null && wall == null -> null
                floor == null -> wall
                wall == null -> floor
                floor.fraction <= wall.fraction -> floor
                else -> wall
            }
        val position = earliest?.positionM
            ?: return PlacementSolve(
                positionM = null,
                form = null,
                yawRadians = 0f,
                distanceM = 0f,
                valid = false,
                reason = "指向太远，没有落点",
            )
        val hitForm = earliest.form
        val distance = horizontalDistance(originM, position)
        val yaw = yawFacingFrom(position, originM)
        // EITHER（星图）：地板与墙面都接受，实际形态仍写回 hitForm。
        val matches = form == PlacementForm.EITHER || hitForm == form
        val reachReason =
            when {
                distance < MIN_REACH_M -> "太近了（< ${fmt(MIN_REACH_M)} m）"
                distance > MAX_REACH_M -> "太远了（> ${fmt(MAX_REACH_M)} m）"
                else -> null
            }
        val mismatchReason =
            if (matches) {
                null
            } else if (hitForm == PlacementForm.WALL) {
                "前面是墙，放不下"
            } else {
                "望远镜只能贴墙"
            }
        val reason = mismatchReason ?: reachReason ?: "可放置"
        val wallNormal = earliest.wall?.normal?.let { raw ->
            val length = raw.length()
            if (length < EPSILON) null else Vec3(raw.x / length, 0f, raw.z / length)
        }
        return PlacementSolve(
            positionM = position,
            form = hitForm,
            yawRadians = if (hitForm == PlacementForm.WALL) yawFacingIntoWall(earliest!!) else yaw,
            distanceM = distance,
            valid = matches && reachReason == null,
            reason = reason,
            inwardNormalM = wallNormal,
        )
    }

    /** 一次相交（形态 + 点 + 在采样序列里的位置比例）。 */
    internal data class Hit(val form: PlacementForm, val positionM: Vec3, val fraction: Float, val wall: PlacementWall? = null)

    /**
     * 最早的**地板**相交。
     *
     * 只认"从上方穿到下方"的一次：起点已经在地板下（异常位姿）时不做猜测。
     */
    internal fun floorHit(points: List<Vec3>, floorHeightM: Float): Hit? {
        for (index in 0 until points.size - 1) {
            val a = points[index]
            val b = points[index + 1]
            if (a.y >= floorHeightM && b.y < floorHeightM) {
                val t = (a.y - floorHeightM) / (a.y - b.y)
                val hit = Vec3(
                    a.x + (b.x - a.x) * t,
                    floorHeightM,
                    a.z + (b.z - a.z) * t,
                )
                return Hit(PlacementForm.FLOOR, hit, (index + t) / PlacementTrajectory.STEPS)
            }
        }
        return null
    }

    /**
     * 最早的**墙面**相交。
     *
     * 墙面按竖直矩形处理：先解平面交点，再用 `|u| <= halfWidth` 与
     * `[center.y - halfHeight, center.y + halfHeight]` 夹住竖直范围。
     */
    internal fun wallHit(points: List<Vec3>, walls: List<PlacementWall>): Hit? {
        var best: Hit? = null
        for (wall in walls) {
            val n = Vec3(wall.normal.x, 0f, wall.normal.z)
            val length = n.length()
            if (length < EPSILON) continue
            val normal = n / length
            val center = wall.centerM
            val right = wall.right
            for (index in 0 until points.size - 1) {
                val a = points[index]
                val b = points[index + 1]
                val sideA = Vec3.dot(normal, a - center)
                val sideB = Vec3.dot(normal, b - center)
                // 只认"从房间内侧穿到墙里"的一次：法线朝房间内侧 ⇒ 内侧的 side > 0
                if (sideA < 0f || sideB > 0f) continue
                val denom = sideA - sideB
                if (denom <= EPSILON) continue
                val t = sideA / denom
                if (t < 0f || t > 1f) continue
                val hit = Vec3(
                    a.x + (b.x - a.x) * t,
                    a.y + (b.y - a.y) * t,
                    a.z + (b.z - a.z) * t,
                )
                val u = Vec3.dot(hit - center, right)
                if (kotlin.math.abs(u) > wall.halfWidthM) continue
                if (hit.y < center.y - wall.halfHeightM || hit.y > center.y + wall.halfHeightM) continue
                val fraction = (index + t) / PlacementTrajectory.STEPS
                if (best == null || fraction < best.fraction) {
                    best = Hit(PlacementForm.WALL, hit, fraction, wall)
                }
            }
        }
        return best
    }

    /** 起点到落点的**水平**距离（米）。 */
    private fun horizontalDistance(from: Vec3, to: Vec3): Float {
        val dx = to.x - from.x
        val dz = to.z - from.z
        return sqrt(dx * dx + dz * dz)
    }

    /**
     * 让物件面向 [from] 的偏航（弧度）。
     *
     * 约定：偏航 0 时前向 = Stage −Z；前向 = `(sin(yaw), 0, −cos(yaw))`。
     * 用具 = 从落点指向起点（玩家），所以"召出来的东西正面朝我"。
     */
    private fun yawFacingFrom(at: Vec3, from: Vec3): Float {
        val dx = from.x - at.x
        val dz = from.z - at.z
        if (dx * dx + dz * dz < EPSILON) return 0f
        return atan2(dx, -dz)
    }

    /**
     * 贴墙物件的偏航（弧度）：前向 = 墙面法线（朝房间内侧），所以镜筒背对墙。
     */
    private fun yawFacingIntoWall(hit: Hit): Float {
        val wall = hit.wall ?: return 0f
        val nx = wall.normal.x
        val nz = wall.normal.z
        if (nx * nx + nz * nz < EPSILON) return 0f
        return atan2(nx, -nz)
    }

    private fun fmt(value: Float): String = String.format(java.util.Locale.US, "%.1f", value)
}

/** 统一 epsilon（米 / 归一化向量的平方长度）。 */
internal const val EPSILON: Float = 1e-6f

/**
 * 一件物品的虚影盒体半尺寸（米）。
 *
 * **职责（2026-12-08 定）**：这个盒子的唯一用途是让玩家在确认前读出"这件东西要占多大空间"，
 * 所以它必须**刚好包裹实物**。用户原话：
 * 「放置时显示物体长方体的目的是为了让玩家在放置物体时对物体所占用空间大小心里有数，
 * 因此长方体应该刚好包裹此物体」。
 *
 * 因此每个值都要能从资产包络 + 装配布局推出来（推导写在 [`PlacementRules`] 的条目注释里），
 * **不要**按手感填。本函数只是那张表的薄包装：数据只有一处，改尺寸改表。
 * 填错的形态是"高而窄的立方体"—— 驾驶组件就这么被报过一次（BUG-0310：实物
 * 1.47 × 0.35 × 0.60 m，旧值给了 1.20 × 0.90 × 0.50 m，高了 1.5 倍、窄了 0.2 m，
 * 玩家读成"一个立起来的箱子"）。
 *
 * ## 星图有两种呈现形态（2026-12-08）
 *
 * 桌面沙盘是矮盒；**沉浸式星图放出的是"显示范围立方体"**，半长必须与
 * `confirmHudPlacement` 里 `params.cubeEdgeM * 0.5` 同一个来源，
 * 否则虚影比画面小一半（用户 2026-12-08 第 3 条原话：
 * 「沉浸式星图的放出 mesh 即为星图的显示范围立方体」）。
 * 形态由调用方传入 —— 本函数不许 import 沉浸星图的装配层（领域层不反向依赖）。
 *
 * @param item hud-4 物品
 * @param immersiveCubeHalfM 沉浸式星图显示立方体的半边长（米）；`null` / 非正 = 桌面沙盘
 */
fun ghostHalfExtentsM(item: HudInventoryItem, immersiveCubeHalfM: Float? = null): Vec3 =
    PlacementRules.halfExtentsOf(item, immersiveCubeHalfM)
