package com.spacetraveler.navsphere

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
 * 光点的顶点在天球坐标里、实体乘 `R`，所以转向时**不需要**重建；只有目标集合或距离档变了才重建。
 *
 * @param baked 上一次烘进网格的签名（`id|距离档`）
 * @param markers 这一帧的目标
 */
fun navTargetDotRibbonRefresh(
    baked: List<String>,
    markers: List<NavTargetMarker>,
): RibbonRefresh =
    ribbonSignatureRefresh(
        baked = baked,
        next = navTargetDotBake(markers),
    )

/**
 * 把目标集合折算成光点网格的签名（`id|距离档|角色`）。
 *
 * 适配层烘完网格后用同一个函数记账，判据与 [navTargetDotRibbonRefresh] 才不会漂。
 *
 * @param markers 这一帧的目标
 * @return 与 [markers] 等长的签名；空输入返回空表
 */
fun navTargetDotBake(markers: List<NavTargetMarker>): List<String> =
    markers.map { marker ->
        // 角色进签名：常驻/临时换色换的是顶点色，顶点位置不变，不重建就看不到新颜色
        "${marker.id}|${navTargetDotLevel(marker.distanceLightYears)}|${marker.role.name}"
    }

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
