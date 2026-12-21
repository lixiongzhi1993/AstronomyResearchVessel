package com.spacetraveler.navsphere

import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.log10
import kotlin.math.roundToInt

/**
 * 导航球面上的**目标标记**：指向箭头（环带）与目标光点（球面）的纯逻辑。
 *
 * ## 一个目标在球面上有两种表示，缺一不可
 *
 * | 元素 | 位置 | 用哪个旋转 | 回答的问题 |
 * | --- | --- | --- | --- |
 * | **目标光点** | 目标在球面上的**真实方位** | `R`（天球 → 舱室） | "它在宇宙的哪个方向" |
 * | **指向箭头** | 准星外的**环带**上，方位角 = 目标相对船头的方位 | `Δ`（船体 → 舱室） | "我要往哪转才能看到它" |
 *
 * 两个都用同一个球面是刻意的：光点会随船转向沿球面扫过去（近处大窗里能看到），
 * 而箭头**永远在准星周围**（不会被转到背后去）。只画光点的话，目标在身后时玩家无从知道
 * 该往哪边转；只画箭头的话，玩家看不出"它现在在球面的哪个位置"。
 *
 * ## 权重（需求 4）
 *
 * ```
 * 总权重 = 角度项(0..10) + 距离项(0..10) + 强锁项(0 或 21)
 * ```
 *
 * - **角度项**：`10 · (1 − θ/180)`。正后方（θ=180°）为 0 —— 需求原文"偏转角度最小值为 180 度
 *   目标位于飞船正后方时权重取 0"。
 * - **距离项**：在当前这**一批**目标里按 `log10` 归一。距离跨 AU → 百万光年（十几个数量级），
 *   线性归一会让除最近者之外全部贴近 0（等于没有这一项）。只有一个目标、或最远/最近小于
 *   [NAV_TARGET_DISTANCE_SPREAD_MIN_RATIO] 时，全部给满分。
 * - **强锁项**：21 = 比"角度 + 距离"两项满分之和（20）还高一点，**保证强锁目标永远是最亮那档**。
 *
 * 权重按 0.1 量化后再比较：距离连续变化时若按原始浮点比大小，档位会在阈值上反复翻，
 * 表现为箭头亮度闪。
 *
 * ## 箭头的可见性只由"目标可见范围"决定
 *
 * 目标离船头小于玩家设的可见半角时**不画箭头**（需求 2）：那时光点就在准星附近，
 * 玩家一眼能看到。可见半角由平板设置给出（默认 15°，范围 5.2–60°）。
 *
 * ## 这套逻辑刻意不 import `com.pico.spatial.*`
 *
 * 它是纯几何 + 纯排序，JVM 单测能直接驱动；适配层只负责把 [NavTargetBadge] 变成顶点。
 */

/** 强锁项权重（需求 4）：比"角度 + 距离"两项满分之和（20）略高，保证强锁目标永远第 1 档。 */
const val NAV_TARGET_LOCK_WEIGHT = 21f

/** 角度项 / 距离项各自的满分（需求 4：每项满分 10）。 */
const val NAV_TARGET_ITEM_WEIGHT_MAX = 10f

/**
 * "这一批目标距离差不多"的判据（最远 / 最近）。
 *
 * 1.05：差不到 5% 就当作同一档距离，免得几个几乎等距的目标因为浮点差互相拉开权重。
 */
const val NAV_TARGET_DISTANCE_SPREAD_MIN_RATIO = 1.05

/** 判距离为零的兜底值（光年）。`WarpTarget` 保证距离 > 0，这里只防 0 让 `log10` 变负无穷。 */
private const val NAV_TARGET_MIN_DISTANCE_LY = 1e-9

/**
 * 一个导航球目标标记的**角色**（2026-12-04 新增）。
 *
 * | 角色 | 谁创建 | 球面配色 | 箭头尺寸 |
 * | --- | --- | --- | --- |
 * | [PERMANENT] | 玩家正常锁定（`FlightSession.lockTarget`） | 绿圈 + 绿填充 + 绿箭头 | 正常档位（第 6 档 ×0.6） |
 * | [TEMPORARY] | 驾驶台「定位」页点选的临时目标 | 黄圈 + 橙红填充 + 黄箭头 | **恒定** ×0.6（比常驻目标更小） |
 *
 * 角色只影响**显示**，不影响锁定机制：临时目标不写 `FlightSession`，
 * 所以准星右侧的锁定读数、HUD-3 的"距目标"仍然只指向常驻目标。
 */
enum class NavTargetRole {
    /** 玩家正常锁定的目标：绿色系。 */
    PERMANENT,

    /** 驾驶台定位页点选的临时目标：黄色线圈 + 橙红填充 + 黄色小箭头。 */
    TEMPORARY,
}

/**
 * 一个要画在导航球上的目标标记（**输入**）。
 *
 * @param id 稳定标识（航迹 / 日志 / 并列定序都用它；必须唯一）
 * @param name 显示名（日志与状态行）
 * @param directionSky 目标在**天球坐标**里的单位方向（与 `WarpTarget.direction` 同一套）
 * @param distanceLightYears 到目标的距离（光年），必须 > 0
 * @param stronglyLocked 用户是否**强锁定**了它（同一时间只允许一个；多目标阶段由会话给出）
 * @param role 角色：常驻锁定 / 临时目标（只影响配色与箭头尺寸，见 [NavTargetRole]）
 */
data class NavTargetMarker(
    val id: String,
    val name: String,
    val directionSky: Vec3,
    val distanceLightYears: Double,
    val stronglyLocked: Boolean = false,
    val role: NavTargetRole = NavTargetRole.PERMANENT,
)

/**
 * **虚拟目标**（绕行途中的"先飞这里"）：自动驾驶为了避开挡路天体而在飞的方向。
 *
 * ## 为什么需要它（2026-12-14 需求 2）
 *
 * 用户原话：「自动驾驶系统似乎为了绕行某天体，一开始飞行时导航球准星不会直接瞄准此天体，
 * 需要增加功能，不瞄准天体时导航球应该增加一个虚拟目标光点（虚线圆环）并用虚线连接真实目标，
 * 以此标识飞船当前需要先飞行到虚拟目标然后再飞往准确目标」。
 *
 * 绕行有两处会"故意不瞄准真目标"，两者的**转向目标**都由自动驾驶算出、都在天球坐标里：
 *
 * | 绕行 | 谁算 | 场 |
 * | --- | --- | --- |
 * | 跃迁出航绕行（射线被天体挡） | `autopilot/DepartureCourse` | `departureDetourActive` |
 * | 背面落点绕行（进干扰带前先飞门） | `autopilot/DetourGates` | `waypointDetour.gateDirectionUnit` |
 *
 * 导航球把"当前真正要去的方向"画成**虚线圆环**，再用**虚线**连到真目标光点，
 * 玩家就能读出"先到这里 → 再飞那里"，而不会以为自动驾驶锁错了目标。
 *
 * ## 坐标口径
 *
 * [directionSky] 与 [NavTargetMarker.directionSky] 同一套（**物理天球基**），
 * 层旋转与光点层共用 [NavSphereRenderState.targetSkyRotation] —— 两者必须同基，
 * 否则虚线连线的两端会在球面上错开（2026-12-14 需求 1 的同一条判据）。
 *
 * @param directionSky 本帧该朝哪飞的单位方向（物理天球基）
 * @param label 来源标签（日志 / 状态行用，如 "出航绕行" / "背面落点门"）
 */
data class NavDetourWaypoint(
    val directionSky: Vec3,
    val label: String = "",
)

/**
 * 从目标表里挑出"虚线连线要连到谁"（虚拟目标 → 真目标那一条线，需求 2）。
 *
 * 判据按优先级：
 * 1. **强锁定**的那个（`stronglyLocked`）—— 玩家的锁定是唯一的，连线当然指向它；
 * 2. 否则第一个常驻目标（`PERMANENT`）—— 有锁但强锁标志丢了（航点下潜那一类）；
 * 3. 否则第一个（只剩临时目标时：连线仍要连到"真目标"，不然看不出"先到这里"的意义）。
 *
 * @param markers 这一帧的目标表
 * @return 连线终点；空表返回 `null`
 */
fun navLinkTargetOf(markers: List<NavTargetMarker>): NavTargetMarker? =
    markers.firstOrNull { it.stronglyLocked }
        ?: markers.firstOrNull { it.role == NavTargetRole.PERMANENT }
        ?: markers.firstOrNull()

/**
 * 一支指向箭头的摆位与样式（**输出**）。
 *
 * @param id 目标 id（适配层按它判"箭头集合有没有变"）
 * @param name 目标名（状态行用）
 * @param offAngleDegrees 目标离船头的角距 θ（度，0..180）
 * @param azimuthDegrees 箭头方位 φ（度，0 = 正上方、+90 = 右手边，范围 −180..180）；
 *   θ ≥ [NavSphereSpec.TARGET_DEGENERATE_OFF_ANGLE_DEGREES] 时固定为 0
 * @param totalWeight 量化后的总权重（0..41）
 * @param level 亮度档 1..6（1 = 最亮；6 = 其余目标的统一档）
 * @param brightness 箭头亮度 0..1（写进顶点色）
 * @param sizeScale 尺寸系数（1–5 档 1.0；6 档 [NavSphereSpec.TARGET_MINOR_ARROW_SIZE_SCALE]；
 *   临时目标恒为该小尺寸）
 * @param role 目标角色（决定箭头颜色；见 [NavTargetRole]）
 */
data class NavTargetBadge(
    val id: String,
    val name: String,
    val offAngleDegrees: Float,
    val azimuthDegrees: Float,
    val totalWeight: Float,
    val level: Int,
    val brightness: Float,
    val sizeScale: Float,
    val role: NavTargetRole = NavTargetRole.PERMANENT,
)

/**
 * 第 [level] 档箭头（1..6）的亮度。
 *
 * 1.00 / 0.78 / 0.60 / 0.46 / 0.34 / 0.22：加法混合下这是"视觉上分得开的六阶"，
 * 而不是等间隔的 1.0…0.167 —— 亮度是感知量，等间隔在暗端会糊成一档。
 */
val NAV_TARGET_ARROW_BRIGHTNESS: FloatArray =
    floatArrayOf(1.00f, 0.78f, 0.60f, 0.46f, 0.34f, 0.22f)

/**
 * 目标光点内盘的**六个距离亮度档**（1 = 最近最亮，6 = 只有光圈）。
 *
 * 需求："内部橘红色根据距离等级区分明亮度，越远则越暗，距离在星系团级别时则光点只有外圈橘红色光圈，
 * 内部全暗"。最后一档 0 = 内盘完全不可见（加法混合下"黑"就是不画）。
 */
val NAV_TARGET_DOT_BRIGHTNESS: FloatArray =
    floatArrayOf(1.00f, 0.85f, 0.70f, 0.55f, 0.40f, 0.00f)

/**
 * 目标光点内盘的距离分档上界（光年），与 [NAV_TARGET_DOT_BRIGHTNESS] 一一对应。
 *
 * | 上界 | 档 | 典型对象 |
 * | --- | --- | --- |
 * | 1e-4（≈6 AU） | 1.00 | 本系天体（行星 / 中心天体） |
 * | 1e-2（≈630 AU） | 0.85 | 行星系外缘 |
 * | 30 | 0.70 | 邻近恒星系 |
 * | 3e3 | 0.55 | 银河内 |
 * | 1e6 | 0.40 | 近邻星系 |
 * | 以上 | 0.00（只有光圈） | 星系团级 |
 *
 * 注意：程序化宇宙里的星系与它所属的星系团**共用同一个距离**（成员距离只抖 ±2%），
 * 所以"星系团级"这一档实际会同时覆盖团与它的成员星系 —— 这是有意的：
 * 那个距离上它们本来就该读成"只剩一个轮廓"。
 */
private val NAV_TARGET_DOT_DISTANCE_BANDS_LY =
    doubleArrayOf(1e-4, 1e-2, 30.0, 3e3, 1e6)

/**
 * 目标光点的内盘亮度（0..1）：按距离落到 [NAV_TARGET_DOT_BRIGHTNESS] 的某一档。
 *
 * @param distanceLightYears 到目标的距离（光年）
 * @return 内盘亮度；0 = 只画外圈光圈
 */
fun navTargetDotBrightness(distanceLightYears: Double): Float {
    if (!distanceLightYears.isFinite() || distanceLightYears <= 0.0) {
        return NAV_TARGET_DOT_BRIGHTNESS.last()
    }
    val index = NAV_TARGET_DOT_DISTANCE_BANDS_LY.indexOfFirst { distanceLightYears < it }
    return NAV_TARGET_DOT_BRIGHTNESS[if (index < 0) NAV_TARGET_DOT_BRIGHTNESS.lastIndex else index]
}

/**
 * 目标光点内盘的**距离档序号**（1..6）。
 *
 * 与 [navTargetDotBrightness] 同一套分档，给状态行 / 网格重建判据用：
 * 只比序号就能判"要不要重建光点网格"，不必比浮点亮度。
 *
 * @param distanceLightYears 到目标的距离（光年）
 */
fun navTargetDotLevel(distanceLightYears: Double): Int {
    if (!distanceLightYears.isFinite() || distanceLightYears <= 0.0) {
        return NAV_TARGET_DOT_BRIGHTNESS.size
    }
    val index = NAV_TARGET_DOT_DISTANCE_BANDS_LY.indexOfFirst { distanceLightYears < it }
    return if (index < 0) NAV_TARGET_DOT_BRIGHTNESS.size else index + 1
}

/**
 * 角度项权重：`10 · (1 − θ/180)`。
 *
 * @param offAngleDegrees 目标离船头的角距（度）；超出 0..180 会被钳制
 */
fun navTargetAngleWeight(offAngleDegrees: Float): Float {
    val theta = if (offAngleDegrees.isFinite()) offAngleDegrees.coerceIn(0f, 180f) else 180f
    return NAV_TARGET_ITEM_WEIGHT_MAX * (1f - theta / 180f)
}

/**
 * 距离项权重：在这一批目标里按**对数**归一。
 *
 * @param distanceLightYears 本目标的距离（光年）
 * @param nearestLightYears 这一批里最近的距离（光年）
 * @param farthestLightYears 这一批里最远的距离（光年）
 * @return 0..10；最近 = 10、最远 = 0；一批里距离几乎相同（见
 *   [NAV_TARGET_DISTANCE_SPREAD_MIN_RATIO]）时全部给 10
 */
fun navTargetDistanceWeight(
    distanceLightYears: Double,
    nearestLightYears: Double,
    farthestLightYears: Double,
): Float {
    val near = nearestLightYears.coerceAtLeast(NAV_TARGET_MIN_DISTANCE_LY)
    val far = farthestLightYears.coerceAtLeast(near)
    if (far / near < NAV_TARGET_DISTANCE_SPREAD_MIN_RATIO) return NAV_TARGET_ITEM_WEIGHT_MAX
    val distance = distanceLightYears.coerceAtLeast(NAV_TARGET_MIN_DISTANCE_LY)
    val spread = log10(far) - log10(near)
    if (!(spread > 1e-9)) return NAV_TARGET_ITEM_WEIGHT_MAX
    val position = (log10(distance) - log10(near)) / spread
    return (NAV_TARGET_ITEM_WEIGHT_MAX * (1.0 - position)).toFloat().coerceIn(0f, NAV_TARGET_ITEM_WEIGHT_MAX)
}

/**
 * 总权重（量化到 0.1）。
 *
 * @param marker 目标
 * @param offAngleDegrees 目标离船头的角距（度）
 * @param nearestLightYears 这一批里最近的距离（光年）
 * @param farthestLightYears 这一批里最远的距离（光年）
 */
fun navTargetTotalWeight(
    marker: NavTargetMarker,
    offAngleDegrees: Float,
    nearestLightYears: Double,
    farthestLightYears: Double,
): Float {
    val raw =
        navTargetAngleWeight(offAngleDegrees) +
            navTargetDistanceWeight(marker.distanceLightYears, nearestLightYears, farthestLightYears) +
            if (marker.stronglyLocked) NAV_TARGET_LOCK_WEIGHT else 0f
    // 量化到 0.1：连续变化的距离/角度不该让档位在阈值上反复翻（表现为箭头闪）
    return (raw * 10f).roundToInt() / 10f
}

/**
 * 目标方向在**船体坐标**里的方位角（度）。
 *
 * 定义：`0°` = 正上方、`+90°` = 右手边、`−90°` = 左手边、`±180°` = 正下方。
 * 方位角是**环带上的角度**，与目标离船头的角距 θ 一起唯一确定箭头的位置。
 *
 * θ ≥ [NavSphereSpec.TARGET_DEGENERATE_OFF_ANGLE_DEGREES]（正后方）时返回 0：
 * 那时"绕船头轴转到哪一个方位"对"要转多少度"几乎没有区别，负责人要求固定指正上方。
 *
 * @param bodyDirection 目标方向（**船体坐标**，不必单位化）
 * @return 方位角（度，范围 −180..180）
 */
fun navTargetAzimuthDegrees(bodyDirection: Vec3): Float {
    val unit = bodyDirection.normalized()
    if (unit.lengthSquared() < 0.5f) return 0f
    val offAngle = navTargetOffAngleDegrees(unit)
    if (offAngle >= NavSphereSpec.TARGET_DEGENERATE_OFF_ANGLE_DEGREES) return 0f
    val towardRight = Vec3.dot(unit, Vec3.RIGHT)
    val towardUp = Vec3.dot(unit, Vec3.UP)
    // 正前方 / 正后方时横向分量为 0，方位角没有意义：给 0（正上方）而不是 NaN
    if (abs(towardRight) < 1e-6f && abs(towardUp) < 1e-6f) return 0f
    return Math.toDegrees(atan2(towardRight.toDouble(), towardUp.toDouble())).toFloat()
}

/**
 * 一个**船体坐标**方向离船头（`−Z`）的角距（度，0..180）。
 *
 * @param bodyDirection 方向（船体坐标，不必单位化）
 */
fun navTargetOffAngleDegrees(bodyDirection: Vec3): Float {
    val unit = bodyDirection.normalized()
    if (unit.lengthSquared() < 0.5f) return 180f
    val cosine = Vec3.dot(unit, Vec3.FORWARD).coerceIn(-1f, 1f)
    return Math.toDegrees(acos(cosine.toDouble())).toFloat()
}

/**
 * 两个**同一坐标系**方向之间的夹角（度，0..180）。
 *
 * 虚拟目标那条虚线（需求 2）就是按这个角画到真目标上的，读出来也能回答
 * "自动驾驶这一帧离真目标偏了多少度"。
 *
 * @param first 方向一（天球基，不必单位化）
 * @param second 方向二（天球基，不必单位化）
 * @return 夹角（度）；任一退化时返回 180
 */
fun navTargetSeparationDegrees(first: Vec3, second: Vec3): Float {
    val a = first.normalized()
    val b = second.normalized()
    if (a.lengthSquared() < 0.5f || b.lengthSquared() < 0.5f) return 180f
    return Math.toDegrees(acos(Vec3.dot(a, b).coerceIn(-1f, 1f).toDouble())).toFloat()
}

/**
 * 天球方向 → 船体方向（`A⁻¹ · d`）。
 *
 * @param headingSky 船体 → 天球姿态 `A`（= `FlightState.shipAttitude`）
 * @param directionSky 目标的天球方向
 */
fun navTargetBodyDirection(headingSky: FlightQuat, directionSky: Vec3): Vec3 =
    headingSky.conjugate().rotate(directionSky.normalized())

/**
 * 一支箭头该用的尺寸系数。
 *
 * - 临时目标：**恒定** [NavSphereSpec.TARGET_MINOR_ARROW_SIZE_SCALE]（0.6）。
 *   需求原文是"在准星一定角度范围外时有一个更小一些的箭头指向此方位"；
 *   有常驻目标同时存在时，临时目标按权重通常落在第 2 档（×1.0），
 *   只按档位缩放会让它和常驻箭头一样大。所以角色优先于档位。
 * - 常驻目标：前 5 档 ×1.0，第 6 档 ×0.6（沿用原分档）。
 *
 * @param role 标记角色
 * @param level 亮度档 1..6
 */
fun navTargetArrowSizeScale(role: NavTargetRole, level: Int): Float =
    when (role) {
        NavTargetRole.TEMPORARY -> NavSphereSpec.TARGET_MINOR_ARROW_SIZE_SCALE
        NavTargetRole.PERMANENT ->
            if (level <= NAV_TARGET_ARROW_BRIGHTNESS.size - 1) {
                1f
            } else {
                NavSphereSpec.TARGET_MINOR_ARROW_SIZE_SCALE
            }
    }

/**
 * 算出这一帧要画的**指向箭头**（已排序、已分档、已截断）。
 *
 * ## 为什么只有"可见区之外"的目标参与排名
 *
 * 需求 4 说的是"1 描述的指向箭头，在对应目标处于观察圈 (0,B) 范围外时，都需要有对应的指向箭头"。
 * 可见区内的目标根本不画箭头，把它们一起排名只会白占一个"前 5 档"名额。
 *
 * ## 档位怎么分（严格照需求 4 的例子）
 *
 * 1. 按总权重降序（并列按 id 升序，保证稳定）；
 * 2. 取前 [NavSphereSpec.TARGET_TOP_LEVEL_COUNT] 个；
 * 3. 在这 5 个里，按**不同权重值**从高到低依次给 1、2、3… 档 ——
 *    同权重同档（所以可能出现 `1,2,2,2,3`）；
 * 4. 其余全部第 6 档，尺寸 ×[NavSphereSpec.TARGET_MINOR_ARROW_SIZE_SCALE]。
 *
 * 需求给的例子（权重 `10,5,5,5,4,4,3,3,2,1`）在这里得到 `1,2,2,2,3` + 其余 6 档，
 * 与本文件的单测逐项对齐。
 *
 * @param markers 这一帧全部目标（可空）
 * @param headingSky 船体 → 天球姿态 `A`
 * @param visibleHalfAngleDegrees 目标可见范围（半角，度）；θ 小于它的目标不画箭头
 * @return 箭头列表；按档位升序（亮的在前），最多 [NavSphereSpec.TARGET_ARROW_LIMIT] 支
 */
fun navTargetBadges(
    markers: List<NavTargetMarker>,
    headingSky: FlightQuat,
    visibleHalfAngleDegrees: Float = NavSphereSpec.TARGET_VISIBLE_HALF_ANGLE_DEFAULT_DEGREES,
): List<NavTargetBadge> {
    if (markers.isEmpty()) return emptyList()
    val visibleHalfAngle = NavSphereSpec.clampTargetVisibleHalfAngle(visibleHalfAngleDegrees)
    val nearest = markers.minOf { it.distanceLightYears }
    val farthest = markers.maxOf { it.distanceLightYears }

    val candidates =
        markers
            .map { marker ->
                val bodyDirection = navTargetBodyDirection(headingSky, marker.directionSky)
                val offAngle = navTargetOffAngleDegrees(bodyDirection)
                Candidate(
                    marker = marker,
                    offAngleDegrees = offAngle,
                    azimuthDegrees = navTargetAzimuthDegrees(bodyDirection),
                    weight = navTargetTotalWeight(marker, offAngle, nearest, farthest),
                )
            }
            .filter { it.offAngleDegrees >= visibleHalfAngle }
    if (candidates.isEmpty()) return emptyList()

    // 权重降序、同权按 id 升序：并列时"随机取"会让同一批目标每帧换档、箭头闪
    val ranked = candidates.sortedWith(compareByDescending<Candidate> { it.weight }.thenBy { it.marker.id })
    val top = ranked.take(NavSphereSpec.TARGET_TOP_LEVEL_COUNT)
    val levelByWeight =
        top.map { it.weight }
            .distinct()
            .sortedDescending()
            .mapIndexed { index, weight -> weight to index + 1 }
            .toMap()

    fun badgeOf(candidate: Candidate, level: Int): NavTargetBadge =
        NavTargetBadge(
            id = candidate.marker.id,
            name = candidate.marker.name,
            offAngleDegrees = candidate.offAngleDegrees,
            azimuthDegrees = candidate.azimuthDegrees,
            totalWeight = candidate.weight,
            level = level,
            brightness = NAV_TARGET_ARROW_BRIGHTNESS[level - 1],
            // 临时目标恒定用小箭头（用户 2026-12-04："更小一些的箭头指向此方位"）。
            // 不能只靠第 6 档：只有两个目标时它一定落在第 2 档（×1.0），比常驻目标还显眼。
            sizeScale = navTargetArrowSizeScale(candidate.marker.role, level),
            role = candidate.marker.role,
        )

    val result = ArrayList<NavTargetBadge>(ranked.size)
    top.forEach { candidate -> result.add(badgeOf(candidate, levelByWeight.getValue(candidate.weight))) }
    ranked.drop(NavSphereSpec.TARGET_TOP_LEVEL_COUNT).forEach { candidate ->
        result.add(badgeOf(candidate, NAV_TARGET_ARROW_BRIGHTNESS.size))
    }
    return if (result.size <= NavSphereSpec.TARGET_ARROW_LIMIT) {
        result
    } else {
        // 截断必须丢掉"最不重要"的：结果已按档位升序（亮的在前），直接取前 N 个
        result.subList(0, NavSphereSpec.TARGET_ARROW_LIMIT).toList()
    }
}

/**
 * 排名用的中间值：一个目标在**船体坐标**里的角度与权重。
 *
 * @param marker 目标
 * @param offAngleDegrees 离船头角距 θ（度）
 * @param azimuthDegrees 方位角 φ（度，0 = 正上方）
 * @param weight 量化后的总权重
 */
private data class Candidate(
    val marker: NavTargetMarker,
    val offAngleDegrees: Float,
    val azimuthDegrees: Float,
    val weight: Float,
)
