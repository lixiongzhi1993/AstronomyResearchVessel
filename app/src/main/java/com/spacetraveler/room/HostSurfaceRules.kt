package com.spacetraveler.room

import com.spacetraveler.math.Vec3
import kotlin.math.abs

/**
 * 承载面**准入规则**：哪些面可以装舷窗、哪些不行、为什么不行（缺口 #32，`P4-D3`）。
 *
 * ## 为什么要有这一层
 *
 * 规则原来散在三个地方，而且都只是"能过就过"：
 *
 * - 门 / 窗的语义在网格扫描里被**当墙收进来**（`STRUCTURAL_SEMANTICS` 含 `DOOR` / `WINDOW`），
 *   于是门扇、已经开了的窗都能装舷窗；
 * - 标成 `FLOOR` 的锚点无条件变成"地板"，桌面 / 床面被误标时直接顶替地板；
 * - 斜面的倾角没有任何分界，`classifyWall` 只看水平分量，坡面照样被编进"前 / 后 / 左 / 右"。
 *
 * 现在三条都收在这一个文件里，**纯几何 + 纯语义、零 SDK**，所以能 JVM 单测钉住；
 * 适配层（`room/adapter/`）只负责把数据造出来，判不判由这里说了算。
 *
 * ## 45° 是唯一那条分界线
 *
 * 法线的**竖直分量** `|n.y|` 就是倾角的余弦：
 *
 * | `|n.y|` | 含义 |
 * | --- | --- |
 * | ≈ 0 | 竖直墙 |
 * | > [HOST_TILT_AXIS_COMPONENT]（= cos 45°） | 坡面（斜顶 / 斜坡 / 台阶斜面）：既不是墙也不是地板 / 天花板 |
 * | ≈ 1 | 水平面（地板 / 天花板） |
 *
 * 所以墙要求 `|n.y| ≤ 0.7071`、水平面要求 `|n.y| ≥ 0.7071`，两边的边界是**同一条 45° 线**。
 * 17.5°（`VERTICAL_NORMAL_MAX_Y = 0.30`）那种更严的值留在适配层当**聚类阈值**用 ——
 * 那是为了不被网格噪声拆碎，不是承载判据，两者不要混。
 *
 * ## 高度用"相对地板"，不用绝对高度
 *
 * Stage 原点**不一定在地面上**：模拟器那张房间的地板实测在 y ≈ 0.39 m（KB C51，2026-11-13；
 * 2026-11-24 复核仍一致）。所以判"这是不是地板 / 天花板"只能和**最低的那块地板**比，
 * 不能用绝对高度。家具面一般比地板高 0.3 m 以上（桌面 0.72–0.75 m、床面 0.45–0.60 m
 * 是常见尺寸，**未在本项目实测**），超过 [FLOOR_LEVEL_BAND_M] 就被排除；
 * 台阶（0.15–0.20 m）仍然算同一层地面。
 *
 * ## 已知边界：只有一块地板候选时无从比较
 *
 * 排除桌面 / 床面靠"最低那块地板"当基准。如果这间屋**只扫到一块**标成 `FLOOR` 的面，
 * 它就是基准，任何高度都判不出来 —— 此时一律准入。这是有意的取舍：
 * 错认一块桌面当地板，比"整间屋没有任何承载面、一扇窗都装不上"更容易被玩家发现并重扫。
 */

/** 承载面被拒绝的原因。文案只在 [describe] 里出，日志与调试回执共用。 */
enum class HostRejection {
    /** 语义上是门扇 / 门框 / 已经存在的窗，或者家具 —— 不是"墙皮"。 */
    NOT_STRUCTURAL,

    /** 倾角超过 45°：坡面（斜顶 / 斜坡 / 台阶斜面），不是墙也不是地板 / 天花板。 */
    TOO_OBLIQUE,

    /** 标成地板，却比这次扫描里最低的那块地板高出不止一个台阶 —— 桌面 / 床面 / 柜顶。 */
    ABOVE_FLOOR_BAND,

    /** 标成天花板，却离地板不到一个人的高度 —— 桌面 / 床面 / 柜顶。 */
    BELOW_HEADROOM,
}

/** 一面墙相对玩家朝向的方位（只看法线的水平分量）。 */
enum class WallFacing {
    /** 玩家正前方那面墙（法线大致 `+Z`：玩家面朝 `−Z`，前方那面墙正指着玩家）。 */
    FRONT,

    /** 玩家背后的墙（法线大致 `−Z`）。 */
    BACK,

    /** 玩家左侧的墙（法线大致 `+X`）。 */
    LEFT,

    /** 玩家右侧的墙（法线大致 `−X`）。 */
    RIGHT,
}

/**
 * 45° 那条分界线上的竖直分量：`cos 45° = sin 45° ≈ 0.7071`。
 *
 * 墙要 `|n.y| ≤` 它，水平面要 `|n.y| ≥` 它。两个方向都拿它比，
 * 是因为 45° 正好是"算墙还是算地"的唯一分界（见文件头注释）。
 */
const val HOST_TILT_AXIS_COMPONENT = 0.7071f

/**
 * 同一层地面的高度带（米）：比最低那块地板高出不超过它仍算"地面"。
 *
 * 0.20 m：住宅台阶 0.15–0.20 m 能过；桌面 / 床面（常见高出地板 0.45 m 以上，
 * 本项目**未实测**）一定被排除。再放宽会把床沿和矮台阶混为一谈，再收紧会把台阶踢出去。
 */
const val FLOOR_LEVEL_BAND_M = 0.20f

/**
 * 天花板离地板的最小高度（米）。
 *
 * 1.80 m：人眼高 1.6 m 加 20 cm 余量（与 `MIN_NOSE_WALL_HEIGHT_M` 同一个口径）；
 * 比这矮的"天花板"其实是桌面 / 柜顶 / 书架隔板。模拟器实测层高 3.30 m（KB C51），
 * 所以正常天花板远在这条线之上，不会被误伤。
 */
const val CEILING_MIN_HEADROOM_M = 1.80f

/**
 * 没有扫描到地板时，判断天花板用的参考高度（米，Stage 坐标）。
 *
 * 0 是项目约定里的"玩家脚下"；模拟器实测地板在 0.39 m，所以这条兜底比有地板时宽松 39 cm，
 * 只在"这间屋根本没扫到地板"时生效，宁可多认一块天花板，也不让"头顶的舷窗"整片消失。
 */
const val CEILING_REFERENCE_WITHOUT_FLOOR_M = 0f

/**
 * 允许当**承载墙**的语义（取括号前的部分，大小写不敏感）。
 *
 * `UNKNOWN` / `NONE` 必须收：模拟器整套房的承重面几乎都在无标签锚点里
 * （实测 69 个锚点只有 1 个标 `WALL`，36 个是 `UNKNOWN`，见 ADR-0005）。
 */
private val WALL_HOST_SEMANTICS = setOf("WALL", "UNKNOWN", "NONE")

/** 明确**不是**墙皮、不能装舷窗的语义：门扇 / 门框 / 已经存在的窗。 */
private val REJECTED_HOST_SEMANTICS = setOf("DOOR", "WINDOW")

/** 语义标签归一：`"WALL(mesh)"` → `"WALL"`；空串 → `"NONE"`。 */
private fun normalizedSemantics(raw: String): String {
    val head = raw.substringBefore('(').trim().uppercase()
    return head.ifEmpty { "NONE" }
}

/**
 * 这面墙能不能装舷窗。
 *
 * @return `null` 表示可以承载；否则是拒绝原因（先看语义，再看倾角 —— 两条都成立时
 *   报语义，因为"这是门"比"门有点斜"更接近玩家看到的东西）
 */
fun WallPlane.rejection(): HostRejection? {
    val semantics = normalizedSemantics(this.semantics)
    if (semantics in REJECTED_HOST_SEMANTICS) return HostRejection.NOT_STRUCTURAL
    if (semantics !in WALL_HOST_SEMANTICS) return HostRejection.NOT_STRUCTURAL
    // 单位法线才可信：调用方若给了未归一化的法线，这里按模长折算回竖直分量
    val length = normal.length()
    if (length <= 0f) return HostRejection.TOO_OBLIQUE
    val vertical = abs(normal.y) / length
    return if (vertical > HOST_TILT_AXIS_COMPONENT) HostRejection.TOO_OBLIQUE else null
}

/**
 * 这次扫描里**可以承载舷窗**的墙（语义是墙皮、倾角在 45° 以内）。
 *
 * 选墙（[RoomScan.bestWall] / [RoomScan.noseWall]）与"各方位承载面"
 * （`window/render/RoomSurfaceFrames`）都必须走这里，不要再直接遍历 `walls`。
 */
fun RoomScan.hostWalls(): List<WallPlane> = walls.filter { it.rejection() == null }

/**
 * 这次扫描里有没有**能承载**的墙（门 / 窗语义与超过 45° 的坡面都不算）。
 *
 * 为什么单独给一句而不是让调用方写 `walls.isNotEmpty()`：
 * 2026-12-08 真机实测（BUG-0313）网格只扫到一面 1.53×2.50 m 的 `DOOR`，
 * `walls` 非空但 `hostWalls()` 为空 —— 只看 `walls` 的降级判断没触发，
 * 相位定死在 `NO_WALL`，连带飞行会话 / HUD / 手部采样全部没建。
 * **「有墙」与「有能装舷窗的墙」是两件事**，判据必须只有这一份。
 */
fun RoomScan.hasHostableWall(): Boolean = hostWalls().isNotEmpty()

/**
 * 这次扫描的**地板基准高度**（米，Stage 坐标）：所有地板候选里最低的那块。
 *
 * 没有地板候选时返回 `null` —— 此时天花板用 [CEILING_REFERENCE_WITHOUT_FLOOR_M] 兜底。
 */
fun floorReferenceYOf(candidates: List<HorizontalSurface>): Float? =
    candidates.filter { it.kind == HorizontalKind.FLOOR }.minOfOrNull { it.center.y }

/**
 * 这块水平面能不能装舷窗。
 *
 * @param floorReferenceY 地板基准高度（米，Stage 坐标），见 [floorReferenceYOf]；
 *   为 `null` 表示这间屋没扫到地板
 * @return `null` 表示可以承载；否则是拒绝原因
 */
fun HorizontalSurface.rejection(floorReferenceY: Float?): HostRejection? {
    val length = normal.length()
    if (length <= 0f) return HostRejection.TOO_OBLIQUE
    val vertical = abs(normal.y) / length
    if (vertical < HOST_TILT_AXIS_COMPONENT) return HostRejection.TOO_OBLIQUE
    return when (kind) {
        HorizontalKind.FLOOR -> {
            if (floorReferenceY == null) {
                null
            } else if (center.y - floorReferenceY > FLOOR_LEVEL_BAND_M) {
                HostRejection.ABOVE_FLOOR_BAND
            } else {
                null
            }
        }
        HorizontalKind.CEILING -> {
            val reference = floorReferenceY ?: CEILING_REFERENCE_WITHOUT_FLOOR_M
            if (center.y - reference < CEILING_MIN_HEADROOM_M) HostRejection.BELOW_HEADROOM else null
        }
    }
}

/**
 * 从一批候选里筛出可以承载舷窗的水平面（地板基准在内部现算）。
 *
 * 适配层会先把 FLOOR / CEILING 全部收集起来，再一次性过这里 ——
 * **不能**边收边判，因为"最低的那块地板"可能出现在后面。
 */
fun admittedHorizontals(candidates: List<HorizontalSurface>): List<HorizontalSurface> {
    val reference = floorReferenceYOf(candidates)
    return candidates.filter { it.rejection(reference) == null }
}

/**
 * 这次扫描里**可以承载舷窗**的指定水平面。
 *
 * 与 [RoomScan.horizontalSurface] 的区别：那里只按种类取第一块，这里还要过准入
 * （桌面 / 床面被误标成 `FLOOR` 时会被筛掉）。
 */
fun RoomScan.admittedHorizontal(kind: HorizontalKind): HorizontalSurface? {
    val candidates = horizontalSurfaces.filter { it.kind == kind }
    if (candidates.isEmpty()) return null
    val reference = floorReferenceYOf(horizontalSurfaces)
    return candidates.firstOrNull { it.rejection(reference) == null }
}

/**
 * 法线 → 方位。**45° 是分界**：落在两个方位之间正好 45° 时按主轴分量大的那个，
 * 分量相等（真 45° 斜墙）归 `FRONT` / `BACK`（严格大于比较的结果）—— 稳定、可复现。
 *
 * 只看水平分量：`n.y` 的判据在 [rejection] 里，倾角超限的墙不该走到这一步。
 */
fun wallFacingOf(normal: Vec3): WallFacing {
    val horizontalX = normal.x
    val horizontalZ = normal.z
    return if (abs(horizontalX) > abs(horizontalZ)) {
        // 法线朝 +X 说明墙在玩家左边（法线朝玩家）
        if (horizontalX > 0f) WallFacing.LEFT else WallFacing.RIGHT
    } else {
        if (horizontalZ > 0f) WallFacing.FRONT else WallFacing.BACK
    }
}

/**
 * 这面墙"有多正地"对着分类出来的那个方位：0.707…1（`|n|` 的水平分量主轴值）。
 *
 * 1 = 正对；0.707 = 45° 斜墙。同一方位的多面墙按它排序（越正越优先）。
 */
fun wallFacingAlignment(normal: Vec3): Float {
    val horizontalLength = kotlin.math.sqrt(normal.x * normal.x + normal.z * normal.z)
    if (horizontalLength <= 0f) return 0f
    return maxOf(abs(normal.x), abs(normal.z)) / horizontalLength
}

/** 拒绝原因的人话（日志与调试回执共用，别在调用处另写一份）。 */
fun HostRejection.describe(): String =
    when (this) {
        HostRejection.NOT_STRUCTURAL -> "语义不是墙皮（门 / 窗 / 家具）"
        HostRejection.TOO_OBLIQUE -> "倾角超过 45°（坡面）"
        HostRejection.ABOVE_FLOOR_BAND -> "比最低那块地板高出 ${FLOOR_LEVEL_BAND_M} m 以上（桌面 / 床面）"
        HostRejection.BELOW_HEADROOM -> "离地板不足 ${CEILING_MIN_HEADROOM_M} m（桌面 / 床面 / 柜顶）"
    }
