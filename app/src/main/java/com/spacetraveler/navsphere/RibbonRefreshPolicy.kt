package com.spacetraveler.navsphere

import com.spacetraveler.math.Vec3
import kotlin.math.abs

/**
 * 球面细带网格的**换页判定**（箭头 / 光点 / 可见范围预览圆共用）。
 *
 * ## 为什么需要这一层
 *
 * 三个网格都是"一份网格 + 原地 `replaceWithMeshModel`"的写法。两条判据必须同时成立：
 *
 * 1. **空集绝不能送进平台。** 顶点为空时平台返回
 *    `{error code: INVALID_CONTENT, message: Need Positions}`，而且这个失败**不会**让调用方
 *    记住"试过了" —— 于是每一帧都重试一次，60 次/秒的异常 + 失败的网格替换，
 *    表现为导航球上的标记闪烁（BUG-0047）。空集只应该"隐藏这一层"。
 * 2. **方位抖动不能触发重建。** 箭头方位就是顶点位置，只能靠重建改；但把方位**量化成档**再比
 *    会让"在档位边界上来回抖 0.01°"每帧都重建。所以比对的是**上一次真正烘进网格的方位**，
 *    只有差到 [NAV_TARGET_ARROW_AZIMUTH_QUANTUM_DEGREES] 才重建。
 *
 * ## 为什么放在纯逻辑层
 *
 * 这三条判据全是纯函数：不碰 SDK、不持状态。适配层只负责"按 [RibbonRefresh] 动作"，
 * JVM 单测能直接驱动 —— 包括那条最关键的不变式"空集永远不会产生一次网格替换"。
 */

/**
 * 一份细带网格在这一帧该做什么。
 *
 * | 值 | 适配层要做的 | 绝对不能做的 |
 * | --- | --- | --- |
 * | [KEEP] | 什么都不做 | —— |
 * | [REBUILD] | 把新几何烘进**另一份**网格，成功后再切换可见的那一份 | 直接替换正在显示的那份 |
 * | [HIDE] | 把这一层隐藏（可见性门控），签名记成空 | `replaceWithMeshModel(空模型)` |
 */
enum class RibbonRefresh {
    /** 内容没变：这一帧不碰网格。 */
    KEEP,

    /** 内容变了：换到另一份缓冲上重建（见 `NavSphereRig` 的双缓冲，避免"换的那一帧看不见"）。 */
    REBUILD,

    /** 内容变成空集：只隐藏，**不要**把空网格交给平台。 */
    HIDE,
}

/**
 * 一支箭头**已经烘进网格**时的签名。
 *
 * 与 `NavSphereBadge` 的区别：这里存的是"真正写进顶点的那个方位角"，不是这一帧算出来的。
 * 只有拿它比，才能判出"这一帧的方位相对网格里的方位挪了多少度"。
 *
 * @param id 目标 id（排序与日志用）
 * @param level 亮度档 1..6（档变了一定要重建：亮度写在顶点色里）
 * @param azimuthDegrees 烘进顶点时的方位角（度，−180..180，0 = 正上方）
 * @param role 目标角色（决定箭头颜色；角色变了必须重建）
 * @param sizeScale 烘进顶点时的尺寸系数（临时目标恒 0.6，常驻前 5 档 1.0）
 */
data class NavTargetArrowBake(
    val id: String,
    val level: Int,
    val azimuthDegrees: Float,
    val role: NavTargetRole = NavTargetRole.PERMANENT,
    val sizeScale: Float = 1f,
)

/**
 * 目标箭头方位角的**量化步长**（度）：相对上一次烘进网格的方位，差不到它就不重建。
 *
 * 0.75° 在默认 5 m 球上是 6.5 cm 的横向位移 —— 低于这个量级的抖动看不出来；
 * 取 1° 会让快速转向时箭头一顿一顿，取 0.25° 则等于"几乎每帧重建"。
 *
 * 注意判据是"与**已烘进网格的方位**比"，不是"量化档位是否变化"：后者在档位边界上
 * 抖动 0.01° 也会触发重建（这正是箭头闪烁的放大器，见 BUG-0047）。
 */
const val NAV_TARGET_ARROW_AZIMUTH_QUANTUM_DEGREES = 0.75f

/**
 * 把这一帧要画的箭头记成签名（等于"把它们烘进网格之后应该记下的东西"）。
 *
 * @param badges 这一帧的箭头（[navTargetBadges] 的输出，顺序即烘焙顺序）
 * @return 与 [badges] 等长的签名；空输入返回空表
 */
fun navTargetArrowBake(badges: List<NavTargetBadge>): List<NavTargetArrowBake> =
    badges.map { badge ->
        NavTargetArrowBake(
            id = badge.id,
            level = badge.level,
            azimuthDegrees = badge.azimuthDegrees,
            role = badge.role,
            sizeScale = badge.sizeScale,
        )
    }

/**
 * 箭头网格这一帧该做什么。
 *
 * @param baked 上一次**真正烘进网格**的签名（[navTargetArrowBake]）；`emptyList()` = 网格里没有箭头内容
 * @param badges 这一帧要画的箭头
 * @param quantumDegrees 方位量化步长（度），默认 [NAV_TARGET_ARROW_AZIMUTH_QUANTUM_DEGREES]
 * @return [RibbonRefresh]；**空 [badges] 永远不会返回 [RibbonRefresh.REBUILD]**
 */
fun navTargetArrowRibbonRefresh(
    baked: List<NavTargetArrowBake>,
    badges: List<NavTargetBadge>,
    quantumDegrees: Float = NAV_TARGET_ARROW_AZIMUTH_QUANTUM_DEGREES,
): RibbonRefresh {
    if (badges.isEmpty()) {
        // 空集只有一个正确动作：隐藏。送给平台会 INVALID_CONTENT，然后每帧重试（BUG-0047）
        return if (baked.isEmpty()) RibbonRefresh.KEEP else RibbonRefresh.HIDE
    }
    if (baked.size != badges.size) return RibbonRefresh.REBUILD
    val quantum = if (quantumDegrees.isFinite() && quantumDegrees > 0f) quantumDegrees
    else NAV_TARGET_ARROW_AZIMUTH_QUANTUM_DEGREES
    badges.forEachIndexed { index, badge ->
        val previous = baked[index]
        // 集合变了（换了目标 / 换了档 / 换了角色）：必须重建。
        // 档位决定顶点色亮度，角色决定颜色与箭头尺寸，id 决定画的是哪一支
        if (previous.id != badge.id || previous.level != badge.level) return RibbonRefresh.REBUILD
        if (previous.role != badge.role) return RibbonRefresh.REBUILD
        if (abs(previous.sizeScale - badge.sizeScale) > 1e-4f) return RibbonRefresh.REBUILD
        // 方位：与**已烘进网格的方位**比，避免量化档位边界上的抖动
        if (abs(navTargetAzimuthDeltaDegrees(previous.azimuthDegrees, badge.azimuthDegrees)) >= quantum) {
            return RibbonRefresh.REBUILD
        }
    }
    return RibbonRefresh.KEEP
}

/**
 * 光点网格这一帧该做什么。
 *
 * 光点的顶点在天球坐标里、实体乘 `targetSkyRotation`，所以**船转身**时不需要重建；
 * 但**船在动**时锁定天体在天球里的方位会变，网格里的方位就落后于真值 ——
 * 2026-12-14 实测：行星系内超巡 32 s，网格方位落后真值 **71.9°**（光点在球面上甩出去一大截）。
 *
 * 所以判据里必须有"目标方位相对**已烘进网格的方位**挪了多少度"，量化步长由
 * [navDotBakeQuantumDegrees] 按**当前角速率**给出（慢时 0.10°，快时最多 1.00°）——
 * 精度与重建频率不能靠一个常数同时满足。
 *
 * @param baked 上一次烘进网格的内容（[navTargetDotBake]）与**当时**的天球方向；`null` = 网格里没有光点内容
 * @param markers 这一帧的目标
 * @param detour 这一帧的虚拟目标；`null` = 不绕行
 * @param quantumDegrees 这一帧的方位量化步长（度），正常由 [navDotBakeQuantumDegrees] 算
 */
fun navTargetDotRibbonRefresh(
    baked: NavTargetDotBake?,
    markers: List<NavTargetMarker>,
    detour: NavDetourWaypoint? = null,
    quantumDegrees: Float = NAV_DOT_BAKE_QUANTUM_MIN_DEGREES,
): RibbonRefresh {
    val hasContent = markers.isNotEmpty() || detour != null
    if (!hasContent) return if (baked == null) RibbonRefresh.KEEP else RibbonRefresh.HIDE
    if (baked == null) return RibbonRefresh.REBUILD
    if (baked.markers.size != markers.size) return RibbonRefresh.REBUILD
    val quantum =
        if (quantumDegrees.isFinite() && quantumDegrees > 0f) quantumDegrees
        else NAV_DOT_BAKE_QUANTUM_MIN_DEGREES
    markers.forEachIndexed { index, marker ->
        val previous = baked.markers[index]
        // 集合变了（换目标 / 换档 / 换角色）：必须重建。档位决定内盘亮度，角色决定颜色
        if (previous.id != marker.id || previous.level != navTargetDotLevel(marker.distanceLightYears)) {
            return RibbonRefresh.REBUILD
        }
        if (previous.role != marker.role) return RibbonRefresh.REBUILD
        // 方位：与**已烘进网格的方位**比（船在动就会变），不是每帧都重建
        if (navTargetSeparationDegrees(previous.directionSky, marker.directionSky) >= quantum) {
            return RibbonRefresh.REBUILD
        }
    }
    val detourDirection = detour?.directionSky?.normalized()
    val detourValid = detourDirection != null && detourDirection.lengthSquared() > 0.5f
    val bakedDetour = baked.detourDirectionSky
    if (detourValid != (bakedDetour != null)) return RibbonRefresh.REBUILD
    if (detourValid && bakedDetour != null) {
        if (navTargetSeparationDegrees(bakedDetour, detourDirection) >= NAV_DETOUR_BAKE_QUANTUM_DEGREES) {
            return RibbonRefresh.REBUILD
        }
    }
    return RibbonRefresh.KEEP
}

/**
 * 把这一帧的目标与虚拟目标记成"烘进网格之后应该记下的东西"。
 *
 * 与 `NavTargetArrowBake` 同构：记的是**真正写进顶点的那个方向**，不是量化档位 ——
 * 只有拿它比，才能量出"网格里的方位落后这一帧真值多少度"（探针也读这一份）。
 *
 * @param markers 这一帧的目标（顺序即烘焙顺序）
 * @param detour 这一帧的虚拟目标；方向退化（零向量 / 非有限）时按"没有"处理
 */
fun navTargetDotBake(
    markers: List<NavTargetMarker>,
    detour: NavDetourWaypoint? = null,
): NavTargetDotBake {
    val direction = detour?.directionSky?.normalized()
    val detourDirection =
        if (direction != null && direction.lengthSquared() > 0.5f && direction.isUsableDirection()) {
            direction
        } else {
            null
        }
    return NavTargetDotBake(
        markers =
            markers.map { marker ->
                NavTargetDotMark(
                    id = marker.id,
                    level = navTargetDotLevel(marker.distanceLightYears),
                    role = marker.role,
                    directionSky = marker.directionSky.normalized(),
                )
            },
        detourDirectionSky = detourDirection,
    )
}

/** 一个光点**已经烘进网格**时的签名（与 [NavTargetArrowBake] 同构）。 */
data class NavTargetDotMark(
    /** 目标 id（决定画的是哪一个，也用来与这一帧配对）。 */
    val id: String,
    /** 亮度档 1..6（决定内盘亮度与"第 6 档只留光圈"）。 */
    val level: Int,
    /** 目标角色（决定颜色）。 */
    val role: NavTargetRole,
    /** **烘进顶点时**的天球方向（单位向量）：船在动，它就该跟着变。 */
    val directionSky: Vec3,
)

/**
 * 一份光点网格里已经烘进去的内容。
 *
 * @param markers 各目标（顺序即烘焙顺序）
 * @param detourDirectionSky 虚拟目标圆环/虚线的方向；`null` = 这一份网格里没有虚拟目标
 */
data class NavTargetDotBake(
    val markers: List<NavTargetDotMark>,
    val detourDirectionSky: Vec3?,
)

/**
 * 光点方位重建的**最小**量化步长（度）。
 *
 * 0.10°：光点外半径 1.2°，0.10° 的残差不到洞口的 1/10，肉眼就是"正中间"。
 * 慢速移动时步长就用它（见 [navDotBakeQuantumDegrees]）。
 */
const val NAV_DOT_BAKE_QUANTUM_MIN_DEGREES = 0.10f

/**
 * 光点方位重建的**最大**量化步长（度）。
 *
 * 1.00°：快速掠过天体时方位每秒能扫过几十度，这时"洞里居中"已经没人看得清，
 * 用最大步长把重建频率压下来（配合 [NAV_DOT_REBUILD_MIN_INTERVAL_SECONDS]）。
 */
const val NAV_DOT_BAKE_QUANTUM_MAX_DEGREES = 1.00f

/**
 * 两次光点重烘之间的**最小间隔**（秒）。
 *
 * 按"角速率 × 这个间隔"给步长，等价于把重建频率上限钉在 **1 / 0.08 ≈ 12.5 次/秒**：
 * 一次 `replaceWithMeshModel` 实测约 2.7 ms，12.5 次/秒约 34 ms/s，仍在帧预算内
 * （与箭头层"持续转向时十几次每秒"同一量级）。
 */
const val NAV_DOT_REBUILD_MIN_INTERVAL_SECONDS = 0.08f

/**
 * 按当前角速率给出这一帧的方位量化步长（度）。
 *
 * 判据：**慢时求准、快时限流**。步长 = 角速率 × [NAV_DOT_REBUILD_MIN_INTERVAL_SECONDS]，
 * 夹在 [NAV_DOT_BAKE_QUANTUM_MIN_DEGREES]（准）与 [NAV_DOT_BAKE_QUANTUM_MAX_DEGREES]（省）之间。
 *
 * 例：静止 / 悬停（0°/s）→ 0.10°（重建只在目标集合变时发生）；
 * 缓慢接近（1°/s）→ 0.10°；快速掠过（10°/s）→ 0.80°（约 12 次/秒）。
 *
 * @param rateDegreesPerSecond 目标方位在天球里的角速率（度/秒，负值 / 非有限值按 0 处理）
 */
fun navDotBakeQuantumDegrees(rateDegreesPerSecond: Float): Float {
    if (!rateDegreesPerSecond.isFinite() || rateDegreesPerSecond <= 0f) {
        return NAV_DOT_BAKE_QUANTUM_MIN_DEGREES
    }
    val target = rateDegreesPerSecond * NAV_DOT_REBUILD_MIN_INTERVAL_SECONDS
    return target.coerceIn(NAV_DOT_BAKE_QUANTUM_MIN_DEGREES, NAV_DOT_BAKE_QUANTUM_MAX_DEGREES)
}

/**
 * 虚拟目标方向写进网格签名时的量化步长（度）。
 *
 * 0.5°：默认 5 m 球上是 4.4 cm，与虚线本身的粗细分不开；
 * 再小就会在转弯时每帧重建（2.7 ms/次，见 `NavSphereRig.applyTargetGeometry`）。
 */
const val NAV_DETOUR_BAKE_QUANTUM_DEGREES = 0.5f

/**
 * 一条方向是否**可用**（三个分量都是有限值）。
 *
 * 平台 / 几何链路一旦断掉会给出 NaN 或 Infinity，而 NaN 参与的任何比较都是 false ——
 * 用它去比"方位差是否超步长"会静默变成"永不重建"，所以按不可用处理。
 */
private fun Vec3.isUsableDirection(): Boolean = x.isFinite() && y.isFinite() && z.isFinite()

/**
 * 通用的"按字符串签名判换页"。
 *
 * 语义只有三条：
 * - 新签名是空集 → [RibbonRefresh.HIDE]（旧签名也是空集时 [RibbonRefresh.KEEP]）；
 * - 新旧相同 → [RibbonRefresh.KEEP]；
 * - 其余 → [RibbonRefresh.REBUILD]。
 *
 * @param baked 上一次烘进网格的签名
 * @param next 这一帧的签名
 */
fun ribbonSignatureRefresh(baked: List<String>, next: List<String>): RibbonRefresh =
    when {
        next.isEmpty() -> if (baked.isEmpty()) RibbonRefresh.KEEP else RibbonRefresh.HIDE
        next == baked -> RibbonRefresh.KEEP
        else -> RibbonRefresh.REBUILD
    }

/**
 * 两个方位角之间的**最短**差值（度，−180..180）。
 *
 * 方位角在 ±180 处接缝：`−179.8 → 179.8` 实际只挪了 0.4°，直接相减会得到 −359.6°
 * 并触发一次毫无必要的重建。归一化之后接缝两侧的抖动也不会被误判成"大幅转向"。
 *
 * @param fromDegrees 起始方位（度）
 * @param toDegrees 目标方位（度）
 * @return 最短差值（度，正 = 朝 +180 方向）
 */
fun navTargetAzimuthDeltaDegrees(fromDegrees: Float, toDegrees: Float): Float {
    if (!fromDegrees.isFinite() || !toDegrees.isFinite()) return 0f
    var delta = (toDegrees - fromDegrees) % 360f
    if (delta > 180f) delta -= 360f
    if (delta < -180f) delta += 360f
    return delta
}

/**
 * 跨层接管时目标 ID 可以不变，但天空参考方向已经切换。异步几何落地和显示前都要核对。
 * 允许正常移动时的短暂重建延迟，超过最大更新步长的三倍时隐藏旧光点，直到新几何就绪。
 */
internal fun NavTargetDotBake.matchesSky(markersNow: List<NavTargetMarker>, detour: NavDetourWaypoint?): Boolean {
    if (markers.size != markersNow.size) return false
    val tolerance = 3f * NAV_DOT_BAKE_QUANTUM_MAX_DEGREES
    for (i in markers.indices) {
        val baked = markers[i]
        val live = markersNow[i]
        if (baked.id != live.id || baked.role != live.role ||
            navTargetSeparationDegrees(baked.directionSky, live.directionSky) > tolerance
        ) return false
    }
    val direction = detour?.directionSky?.normalized()?.takeIf { it.lengthSquared() > 0.5f }
    return if (detourDirectionSky == null || direction == null) detourDirectionSky == direction
    else navTargetSeparationDegrees(detourDirectionSky, direction) <= tolerance
}
