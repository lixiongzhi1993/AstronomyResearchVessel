package com.spacetraveler.navsphere

import com.spacetraveler.math.Vec3
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin

/**
 * 导航球上**目标标记**的几何：指向箭头（环带）、目标光点（球面）、可见范围预览圆。
 *
 * ## 三份几何分属两个坐标系（不要混）
 *
 * | 几何 | 顶点坐标 | 实体旋转 | 为什么 |
 * | --- | --- | --- | --- |
 * | 指向箭头 | **船体**（`+X` 右 / `+Y` 上 / `−Z` 前） | `Δ`（船体 → 舱室） | 环带以船头为心，跟着准星走 |
 * | 目标光点 | **天球**（目标真实方向） | `R`（天球 → 舱室） | 光点必须与窗外星空同轴同号 |
 * | 可见范围预览圆 | **船体**（绕 `−Z` 的圆） | `Δ` | 它量的是"离船头多少度"，不是宇宙方位 |
 *
 * 与 [NavSphereGeometry] 的准星（`Δ`）/ 逃逸圈（`R`）完全同一条规矩（ADR-0015 §4.3）。
 * 混用会得到两种典型症状：箭头跟着天球乱转，或光点转向时不跟着走。
 *
 * ## 为什么顶点带颜色
 *
 * 亮度必须逐支箭头 / 逐个光点不同（6 档亮度 / 6 档距离亮度），而材质只有一个。
 * 平台的 `MeshModel` 支持顶点色，加法混合下顶点色就是"亮度"——
 * 所以用一个网格 + 一份白色基色材质画完所有箭头，不必为每档建一个材质。
 *
 * ## 全部顶点都在**单位球**上
 *
 * 与准星 / 逃逸圈一致：实体按球半径缩放，角宽因此与半径无关
 * （推导见 [NavSphereSpec.unitSphereWidth]）。
 */

/**
 * 一个顶点色（线性 RGB，0..1）。
 *
 * 只在 `navsphere` 领域层用，不 import SDK 的 `Color4`：这一层要能在 JVM 单测里
 * 直接断言"第 6 档比第 1 档暗"而不依赖平台类。适配层负责转成 `Color4`。
 *
 * @param red 红分量（0..1；加法混合下直接就是亮度贡献）
 * @param green 绿分量
 * @param blue 蓝分量
 */
data class RibbonColor(val red: Float, val green: Float, val blue: Float) {
    /**
     * 按系数压暗（保持色相）。
     *
     * @param scale 0..1；0 = 全黑（加法混合下等于不画）
     */
    fun scaled(scale: Float): RibbonColor =
        RibbonColor(red * scale, green * scale, blue * scale)
}

/**
 * 一条带颜色的球面细带。
 *
 * @param corners 顶点（单位球附近，长度 ≈ 1）；3 个 = 三角形，4 个 = 四边形，
 *   三角化时按 `0-1-2` / `0-2-3` 扇形展开，所以顶点必须**按绕行顺序**给出
 * @param color 顶点色（四个顶点同色；渐变亮度由调用方拆成多条细带实现）
 */
data class ColoredSphereRibbon(val corners: List<Vec3>, val color: RibbonColor)

/**
 * 导航球线条与准星的**基色**：强调黄 `#FFDB3D`。
 *
 * 位置在领域层（而不是适配层）是因为有两处要用同一个值：线材质，以及锁定读数的文字
 * 光栅化（ARGB）。各写一份迟早会出现"准星偏绿、字偏橙"的色差。
 * 线性 RGB 口径（0..1），与 `RibbonColor` / 顶点色同一套。
 */
val NAV_RETICLE_COLOR = RibbonColor(1.00f, 0.86f, 0.24f)

/**
 * **常驻锁定目标**的主色：绿色 `#29FF6B`。
 *
 * 用户 2026-12-04 补充需求 1：锁定目标改为"绿色外边框小圆点 + 内部绿色填充"，
 * 准星外的指向箭头也换成绿色。绿色与导航球主色黄（准星 / 逃逸圈）分得开，
 * 同时不再和临时目标的橙红混淆。
 */
val NAV_TARGET_LOCK_COLOR = RibbonColor(0.16f, 1.00f, 0.42f)

/**
 * **临时目标**的外圈光圈色：黄 `#FFD633`。
 *
 * 旧实现里"黄圈 + 橙红填充 + 黄箭头"是锁定目标的样式；2026-12-04 起整套让给临时目标。
 */
val NAV_TARGET_TEMP_RING_COLOR = RibbonColor(1.00f, 0.84f, 0.20f)

/**
 * **临时目标**的内盘填充色：橙红 `#FF5A1E`（旧锁定目标的内盘色，原样保留）。
 */
val NAV_TARGET_TEMP_FILL_COLOR = RibbonColor(1.00f, 0.36f, 0.12f)

/**
 * **临时目标**的指向箭头色：黄 `#FFD633`。
 *
 * 与外圈同为黄色：箭头与光点是"同一个临时目标"的两种表示，同色才读得出是一件事。
 */
val NAV_TARGET_TEMP_ARROW_COLOR = RibbonColor(1.00f, 0.84f, 0.20f)

/**
 * 目标光点的**主色**（向后兼容的旧名）。
 *
 * 2026-12-04 起它只代表临时目标的内盘色；常驻目标见 [NAV_TARGET_LOCK_COLOR]。
 * 新代码请按角色取色（[navTargetRingColor] / [navTargetFillColor] / [navTargetArrowColor]）。
 */
val NAV_TARGET_DOT_COLOR = NAV_TARGET_TEMP_FILL_COLOR

/** 某角色目标的外圈光圈色。 */
fun navTargetRingColor(role: NavTargetRole): RibbonColor =
    when (role) {
        NavTargetRole.PERMANENT -> NAV_TARGET_LOCK_COLOR
        NavTargetRole.TEMPORARY -> NAV_TARGET_TEMP_RING_COLOR
    }

/** 某角色目标的内盘填充色（仍会乘距离亮度与 [INNER_DISC_BRIGHTNESS_SCALE]）。 */
fun navTargetFillColor(role: NavTargetRole): RibbonColor =
    when (role) {
        NavTargetRole.PERMANENT -> NAV_TARGET_LOCK_COLOR
        NavTargetRole.TEMPORARY -> NAV_TARGET_TEMP_FILL_COLOR
    }

/** 某角色目标的指向箭头色（仍会乘亮度档）。 */
fun navTargetArrowColor(role: NavTargetRole): RibbonColor =
    when (role) {
        NavTargetRole.PERMANENT -> NAV_TARGET_LOCK_COLOR
        NavTargetRole.TEMPORARY -> NAV_TARGET_TEMP_ARROW_COLOR
    }

/**
 * 可见范围预览圆的颜色：与准星同一套黄，亮度 0.85。
 *
 * 用黄而不是橘红：它是"围绕准星的量具"，不是目标。橘红在球面上已经表示"有目标在这里"，
 * 再复用会让玩家以为预览圆本身是一个目标。
 */
val NAV_TARGET_PREVIEW_COLOR = RibbonColor(0.85f, 0.73f, 0.20f)

/**
 * 生成指向箭头（**单位球、船体坐标**）。
 *
 * ## 形状
 *
 * 一个细长三角形，尾端在环带内沿内侧 [NavSphereSpec.TARGET_ARROW_TAIL_INSET_DEGREES]、
 * 尖端朝**外圈**，长度 [NavSphereSpec.TARGET_ARROW_LENGTH_DEGREES]（第 6 档整体缩放）。
 *
 * ## 宽度为什么用"球面弧长"而不是"方位角"
 *
 * 环带在离船头 3.4–4.4° 的地方，那里绕一圈的周长很小（`2π·sin 3.9° ≈ 0.43` 个球半径）。
 * 若把半宽写成固定方位角（例如 ±2°），同一支箭头在内沿会显得比外沿窄一半，
 * 而且环带越靠内、方位角占得越多，箭头会挤成一团。用弧长反解方位角跨度后，
 * 每支箭头的**物理宽度**处处相同：
 *
 * ```
 * Δ方位 = 半宽角 / sin(极角)
 * ```
 *
 * @param badges 要画的箭头（[navTargetBadges] 的输出）
 * @return 每条箭头一个三角形细带；空输入返回空表
 */
fun navTargetArrowRibbons(badges: List<NavTargetBadge>): List<ColoredSphereRibbon> {
    if (badges.isEmpty()) return emptyList()
    return badges.map { badge ->
        val scale = badge.sizeScale.coerceAtLeast(0.01f)
        val tailPolar = NavSphereSpec.TARGET_ARROW_BAND_INNER_DEGREES + NavSphereSpec.TARGET_ARROW_TAIL_INSET_DEGREES
        val tipPolar = tailPolar + NavSphereSpec.TARGET_ARROW_LENGTH_DEGREES * scale
        val halfWidthDegrees = NavSphereSpec.TARGET_ARROW_HALF_WIDTH_DEGREES * scale
        val tailSin = sin(radians(tailPolar)).coerceAtLeast(1e-4f)
        // 半宽是**度**，除一个无量纲的 sin 之后仍然是度：不要再做一次角度换算
        val azimuthSpan = halfWidthDegrees / tailSin
        val azimuth = badge.azimuthDegrees
        val tip = bodyBearing(azimuth, tipPolar)
        val tailLeft = bodyBearing(azimuth - azimuthSpan, tailPolar)
        val tailRight = bodyBearing(azimuth + azimuthSpan, tailPolar)
        ColoredSphereRibbon(
            corners = listOf(tip, tailLeft, tailRight),
            color = navTargetArrowColor(badge.role).scaled(badge.brightness),
        )
    }
}

/**
 * 生成目标光点（**单位球、天球坐标**）。
 *
 * 每个目标两件东西：
 * 1. **外圈细线光圈**（宽度 [NavSphereSpec.TARGET_DOT_RING_WIDTH_DEGREES]），亮度恒定 ——
 *    保证再远的目标也"有一个点"可看；
 * 2. **内盘**，亮度按距离档（[navTargetDotBrightness]）；第 6 档亮度 0 时**整块不生成**，
 *    于是只剩光圈（需求："距离在星系团级别时则光点只有外圈橘红色光圈，内部全暗"）。
 *
 * 外半径 = 准星中空半径，所以光点正好套进准星中心的洞口（需求 5）。
 *
 * @param markers 要画的目标（天球方向 + 距离）
 * @return 每条细带一份；空输入返回空表
 */
fun navTargetDotRibbons(markers: List<NavTargetMarker>): List<ColoredSphereRibbon> {
    if (markers.isEmpty()) return emptyList()
    val outerRadius = NavSphereSpec.TARGET_DOT_OUTER_RADIUS_DEGREES
    val ringInner = (outerRadius - NavSphereSpec.TARGET_DOT_RING_WIDTH_DEGREES).coerceAtLeast(1e-3f)
    val innerRadius = NavSphereSpec.TARGET_DOT_INNER_RADIUS_DEGREES.coerceIn(1e-3f, ringInner)
    val segments = NavSphereSpec.TARGET_DOT_SEGMENTS
    val ribbons = ArrayList<ColoredSphereRibbon>(markers.size * (segments * 2 + 1))
    markers.forEach { marker ->
        val axis = marker.directionSky.normalized()
        if (axis.lengthSquared() < 0.5f) return@forEach
        val (right, up) = dotBasis(axis)

        fun pointOnDot(radiusDegrees: Float, azimuthRadians: Float): Vec3 {
            val radius = radians(radiusDegrees)
            val ring = right * cos(azimuthRadians) + up * sin(azimuthRadians)
            return (axis * cos(radius) + ring * sin(radius)).normalized()
        }

        // ---- 外圈光圈：一圈细四边形 ----
        for (index in 0 until segments) {
            val start = index.toFloat() / segments * TWO_PI
            val end = (index + 1).toFloat() / segments * TWO_PI
            ribbons.add(
                ColoredSphereRibbon(
                    corners =
                        listOf(
                            pointOnDot(ringInner, start),
                            pointOnDot(outerRadius, start),
                            pointOnDot(outerRadius, end),
                            pointOnDot(ringInner, end),
                        ),
                    color = navTargetRingColor(marker.role),
                ),
            )
        }

        // ---- 内盘：三角扇，亮度按距离档；档 6（亮度 0）整块不生成 ----
        val brightness = navTargetDotBrightness(marker.distanceLightYears)
        if (brightness > 0f) {
            val discColor = navTargetFillColor(marker.role).scaled(brightness * INNER_DISC_BRIGHTNESS_SCALE)
            for (index in 0 until segments) {
                val start = index.toFloat() / segments * TWO_PI
                val end = (index + 1).toFloat() / segments * TWO_PI
                ribbons.add(
                    ColoredSphereRibbon(
                        corners = listOf(axis, pointOnDot(innerRadius, start), pointOnDot(innerRadius, end)),
                        color = discColor,
                    ),
                )
            }
        }
    }
    return ribbons
}

/**
 * 内盘相对光圈的最大亮度系数。
 *
 * 0.55：内盘若与光圈同亮，光点会读成一个实心圆饼（"目标是一个球"而不是"一个标记"）。
 * 压到 0.55 之后，最近的档位也已经明显比光圈暗，"外圈是线、内部是填充"的层次才出来。
 */
private const val INNER_DISC_BRIGHTNESS_SCALE = 0.55f

/**
 * 生成**可见范围预览圆**（单位球、船体坐标、绕船头 `−Z` 的同心圆）。
 *
 * 只在平板拖"目标可见范围"滑块期间显示（松手即隐藏），所以这条线是**量具**：
 * 玩家拖动时看它落在球面哪里，就知道"多大角度以内算直接可见"。
 *
 * @param halfAngleDegrees 可见范围半角（度）；被钳制到
 *   [NavSphereSpec.TARGET_VISIBLE_HALF_ANGLE_MIN_DEGREES]..[NavSphereSpec.TARGET_VISIBLE_HALF_ANGLE_MAX_DEGREES]
 * @param segments 圆周采样段数
 * @return 一圈细四边形；参数退化时返回空表
 */
fun navTargetVisibleRingRibbons(
    halfAngleDegrees: Float,
    segments: Int = NavSphereSpec.TARGET_PREVIEW_SEGMENTS,
): List<ColoredSphereRibbon> {
    val half = NavSphereSpec.clampTargetVisibleHalfAngle(halfAngleDegrees)
    val usable = segments.coerceAtLeast(8)
    val halfWidth = NavSphereSpec.TARGET_PREVIEW_LINE_DEGREES * 0.5f
    val innerPolar = (half - halfWidth).coerceAtLeast(0.01f)
    val outerPolar = half + halfWidth
    return List(usable) { index ->
        val start = index.toFloat() / usable * TWO_PI
        val end = (index + 1).toFloat() / usable * TWO_PI
        ColoredSphereRibbon(
            corners =
                listOf(
                    bodyBearing(Math.toDegrees(start.toDouble()).toFloat(), innerPolar),
                    bodyBearing(Math.toDegrees(start.toDouble()).toFloat(), outerPolar),
                    bodyBearing(Math.toDegrees(end.toDouble()).toFloat(), outerPolar),
                    bodyBearing(Math.toDegrees(end.toDouble()).toFloat(), innerPolar),
                ),
            color = NAV_TARGET_PREVIEW_COLOR,
        )
    }
}

/**
 * 虚拟目标的颜色：**天蓝 `#59D9FF`**。
 *
 * 为什么不复用绿 / 黄 / 橙：那三色已经分别表示"常驻锁定""临时目标""内盘"。
 * 虚拟目标回答的是**另一个问题**——"现在该往哪飞"（自动驾驶的当前意图），
 * 与"目标在天上哪个方向"必须一眼区分开，否则玩家会以为自动驾驶改锁了别的东西。
 */
val NAV_DETOUR_COLOR = RibbonColor(0.35f, 0.85f, 1.00f)

/**
 * 生成**虚拟目标**的两件东西（**单位球、天球坐标**，2026-12-14 需求 2）：
 *
 * 1. [waypoint] 位置的**虚线圆环**（空心，半径 [NavSphereSpec.DETOUR_RING_RADIUS_DEGREES]）——
 *    "先飞到这里"；
 * 2. 从圆环到 [target] 真目标光点的**虚线**（沿大圆、逐段断开）——
 *    "到了这里再飞它"。
 *
 * ## 两个方向的夹角太小就不画连线
 *
 * 见 [NavSphereSpec.DETOUR_LINK_MIN_SEPARATION_DEGREES]：两端几乎重合时虚线只剩几段，
 * 读起来像圆环上的毛刺。
 *
 * ## 退化处理
 *
 * 方向为零 / 非有限 → 返回空表（适配层会按"没有内容"处理，不换网格）。
 *
 * @param waypoint 虚拟目标（方向必须是**物理天球基**，与光点同基）
 * @param target 真目标光点；`null` = 没有锁定目标，只画圆环
 * @return 圆环 + 连线的细带；空输入返回空表
 */
fun navDetourRibbons(
    waypoint: NavDetourWaypoint?,
    target: NavTargetMarker?,
): List<ColoredSphereRibbon> {
    val axis = waypoint?.directionSky?.normalized() ?: return emptyList()
    if (axis.lengthSquared() < 0.5f) return emptyList()
    if (!axis.x.isFinite() || !axis.y.isFinite() || !axis.z.isFinite()) return emptyList()
    val ribbons = ArrayList<ColoredSphereRibbon>(NavSphereSpec.DETOUR_RING_SEGMENTS / 2 + 24)
    ribbons.addAll(dashedRingAround(axis, NAV_DETOUR_COLOR))
    val targetAxis = target?.directionSky?.normalized()
    if (targetAxis != null && targetAxis.lengthSquared() > 0.5f) {
        ribbons.addAll(dashedGreatCircle(axis, targetAxis, NAV_DETOUR_COLOR))
    }
    return ribbons
}

/**
 * 绕 [axis] 的虚线圆环（单位球坐标）。
 *
 * @param axis 圆环中心方向（不必单位化）
 * @param color 顶点色
 * @return "开 [NavSphereSpec.DETOUR_RING_ON] 空 [period − on]" 的细四边形表
 */
private fun dashedRingAround(axis: Vec3, color: RibbonColor): List<ColoredSphereRibbon> {
    val segments = NavSphereSpec.DETOUR_RING_SEGMENTS
    val radius = NavSphereSpec.DETOUR_RING_RADIUS_DEGREES
    val halfWidth = NavSphereSpec.DETOUR_RING_WIDTH_DEGREES * 0.5f
    val (right, up) = dotBasis(axis)
    fun point(radiusDegrees: Float, angleRadians: Float): Vec3 {
        val r = radians(radiusDegrees)
        val ring = right * cos(angleRadians) + up * sin(angleRadians)
        return (axis * cos(r) + ring * sin(r)).normalized()
    }
    val ribbons = ArrayList<ColoredSphereRibbon>(segments / 2)
    for (index in 0 until segments) {
        if (index % NavSphereSpec.DETOUR_RING_PERIOD >= NavSphereSpec.DETOUR_RING_ON) continue
        val start = index.toFloat() / segments * TWO_PI
        val end = (index + 1).toFloat() / segments * TWO_PI
        ribbons.add(
            ColoredSphereRibbon(
                corners =
                    listOf(
                        point(radius - halfWidth, start),
                        point(radius + halfWidth, start),
                        point(radius + halfWidth, end),
                        point(radius - halfWidth, end),
                    ),
                color = color,
            ),
        )
    }
    return ribbons
}

/**
 * 两个球面方向之间的**虚线**（沿大圆，逐段断开）。
 *
 * @param from 起点方向（不必单位化）
 * @param to 终点方向（不必单位化）
 * @param color 顶点色
 * @return 每段虚线的细四边形；夹角小于 [NavSphereSpec.DETOUR_LINK_MIN_SEPARATION_DEGREES] 时为空
 */
private fun dashedGreatCircle(from: Vec3, to: Vec3, color: RibbonColor): List<ColoredSphereRibbon> {
    val start = from.normalized()
    val end = to.normalized()
    val dot = Vec3.dot(start, end).coerceIn(-1f, 1f)
    val totalDegrees = Math.toDegrees(acos(dot.toDouble())).toFloat()
    if (!totalDegrees.isFinite() || totalDegrees < NavSphereSpec.DETOUR_LINK_MIN_SEPARATION_DEGREES) {
        return emptyList()
    }
    val halfWidth = radians(NavSphereSpec.DETOUR_LINK_WIDTH_DEGREES * 0.5f)
    val dashDegrees = NavSphereSpec.DETOUR_LINK_DASH_DEGREES
    val stepDegrees = dashDegrees + NavSphereSpec.DETOUR_LINK_GAP_DEGREES
    val ribbons = ArrayList<ColoredSphereRibbon>((totalDegrees / stepDegrees).toInt() + 1)
    var cursor = 0f
    while (cursor < totalDegrees) {
        val dashEnd = (cursor + dashDegrees).coerceAtMost(totalDegrees)
        // 每段虚线内部再切 3 小段：大圆在球面上是曲线，一段太长会切进球体
        val pieces = 3
        for (index in 0 until pieces) {
            val t0 = cursor + (dashEnd - cursor) * index / pieces
            val t1 = cursor + (dashEnd - cursor) * (index + 1) / pieces
            val a = slerpOnSphere(start, end, (t0 / totalDegrees).coerceIn(0f, 1f), dot)
            val b = slerpOnSphere(start, end, (t1 / totalDegrees).coerceIn(0f, 1f), dot)
            val mid = (a + b).normalized()
            val side = Vec3.cross(mid, b - a)
            if (side.lengthSquared() < 1e-12f) continue
            // 角半宽 w 在单位球上对应弦长 sin(w)：直接乘 w 会在两端略微变宽
            val offset = side.normalized() * sin(halfWidth)
            ribbons.add(
                ColoredSphereRibbon(
                    corners = listOf((a - offset).normalized(), (a + offset).normalized(), (b + offset).normalized(), (b - offset).normalized()),
                    color = color,
                ),
            )
        }
        cursor += stepDegrees
    }
    return ribbons
}

/**
 * 球面两点之间的插值（大圆弧）。
 *
 * @param start 起点（单位向量）
 * @param end 终点（单位向量）
 * @param t 0..1
 * @param dot `start·end`（调用方已经算过，避免重复点积）
 * @return 插值方向（单位向量）
 */
private fun slerpOnSphere(start: Vec3, end: Vec3, t: Float, dot: Float): Vec3 {
    val theta = acos(dot.coerceIn(-1f, 1f))
    val sinTheta = sin(theta)
    if (sinTheta < 1e-5f) return start
    val weightStart = sin((1f - t) * theta) / sinTheta
    val weightEnd = sin(t * theta) / sinTheta
    return (start * weightStart + end * weightEnd).normalized()
}

/**
 * 网格初始化用的**极小占位细带**（颜色为黑，加法混合下看不见）。
 *
 * 为什么要占位：平台的 `MeshResource.createWithMeshModel` 拿到"零顶点"的模型时
 * 行为未验证；而这三个网格对象必须在建层时就存在（之后只 `replaceWithMeshModel` 原地换）。
 * 给一条 0.001° 见方、颜色为黑的小片，既保证网格合法，又保证它永远看不见。
 */
fun navTargetPlaceholderRibbons(): List<ColoredSphereRibbon> =
    listOf(
        ColoredSphereRibbon(
            corners =
                listOf(
                    bodyBearing(0f, 0.001f),
                    bodyBearing(0f, 0.002f),
                    bodyBearing(0.5f, 0.002f),
                    bodyBearing(0.5f, 0.001f),
                ),
            color = RibbonColor(0f, 0f, 0f),
        ),
    )

/**
 * 船体坐标里"从船头偏 [polarDegrees]、再绕船头轴转到 [azimuthDegrees]"的方向。
 *
 * @param azimuthDegrees 方位角（度，0 = 正上方、+90 = 右手边）
 * @param polarDegrees 极角（度，0 = 正前方，180 = 正后方）
 */
private fun bodyBearing(azimuthDegrees: Float, polarDegrees: Float): Vec3 {
    val azimuth = radians(azimuthDegrees)
    val polar = radians(polarDegrees)
    val side = Vec3.UP * cos(azimuth) + Vec3.RIGHT * sin(azimuth)
    return (Vec3.FORWARD * cos(polar) + side * sin(polar)).normalized()
}

/**
 * 绕某个球面方向的局部基（右 / 上）。
 *
 * 取 `UP × axis` 作为右向；轴接近 ±Y（目标在正上方）时退化，改用 `RIGHT × axis`。
 *
 * @param axis 单位方向
 */
private fun dotBasis(axis: Vec3): Pair<Vec3, Vec3> {
    val fromUp = Vec3.cross(Vec3.UP, axis).normalized()
    val right = if (fromUp.lengthSquared() > 0.5f) fromUp else Vec3.cross(Vec3.RIGHT, axis).normalized()
    if (right.lengthSquared() < 0.5f) return Vec3.RIGHT to Vec3.UP
    val up = Vec3.cross(axis, right).normalized()
    return right to if (up.lengthSquared() > 0.5f) up else Vec3.UP
}

/** 度 → 弧度（`Float`）。 */
private fun radians(degrees: Float): Float = (degrees * (Math.PI / 180.0)).toFloat()

/** 2π（`Float`），圆周采样用。 */
private const val TWO_PI = (Math.PI * 2.0).toFloat()
