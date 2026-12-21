package com.spacetraveler.surface.gpu

import kotlin.math.abs

/**
 * 一个"值不值得为它预热行星表面材质"的候选目标（纯数据，可注入，便于单测）。
 *
 * ## 为什么要有这个类型
 *
 * 预热触发是**三条与会话状态强耦合的条件**（在行星系内 / 锁定的是行星 / 准星对准）。
 * 直接写成 `if` 散在 `PortholeEditorHost` 的每帧 `update` 里，就只能在真机上二分，
 * 而这正是本项目反复踩的坑（`modular-decoupling.mdc` §四：把输入来源与判定拆开）。
 *
 * @param id 稳定标识（日志 / 去重用）
 * @param offAxisDegrees 目标与**船头**的夹角（度）。必须有限；非有限视为"这一帧算不出"
 * @param distanceRank 到该目标的距离（**只用于排序，不参与判据**；调用方保证同一量纲，`WarpTarget.distanceLightYears` 直接传即可）
 * @param isPlanetLike 是否是**行星系内的星体**（行星 / 矮行星 / 卫星）。
 *   恒星 / 黑洞 / 上层结构不是预热对象：它们的表面不走 T2 窗面着色器
 * @param isTemporary 是否是导航球上的**临时目标**（黄圈 + 橙红填充），
 *   用于日志区分"常驻锁定"与"临时目标"
 */
data class WarmupCandidate(
    val id: String,
    val offAxisDegrees: Double,
    val distanceRank: Double,
    val isPlanetLike: Boolean,
    val isTemporary: Boolean,
) {
    /** 这一帧是否算得出夹角。非有限值（缺数据 / 方向退化）一律当"算不出"，不猜。 */
    val hasAngle: Boolean get() = offAxisDegrees.isFinite() && !offAxisDegrees.isNaN()

    /**
     * 夹角**绝对值**（度）。
     *
     * 比较一律用它而不是裸值：换基矩阵算反号时会出现 `-170°`，
     * 裸值与 90 比较会被误判成"在前方"，于是双目标排序会挑错那一个。
     */
    val offAxisMagnitudeDegrees: Double get() = if (hasAngle) abs(offAxisDegrees) else Double.MAX_VALUE
}

/**
 * 行星表面 GPU 材质**什么时候开始预热**的判定（纯函数，JVM 可测）。
 *
 * ## 用户口径（2026-12-10 拍板）
 *
 * > "应该是在行星系内，锁定了某行星，并且飞船导航球准心对准此行星目标时开始预热。"
 *
 * ## 为什么值得预热的对象只有"星体"
 *
 * 着色器画的是**行星表面**（T2 窗面）。恒星 / 黑洞走的是另一套表面（平坦伪高度场 /
 * 事件视界），星系 / 星系团根本没有表面。所以预热判据里的"锁定目标"必须是
 * [WarmupCandidate.isPlanetLike]，用 `WarpTargetKind.isOrbitingBody` 生成。
 *
 * ## 双目标裁决（用户 2026-12-10 定，原话）
 *
 * > "如果两个目标分别与飞船的连续的夹角小于 90 度，则按照目标距离的远近顺序排序预加载；
 * > 如果夹角超过 90 度，则看飞船导航球准心首先瞄准哪个目标，以被瞄准的目标为第一顺序加载。"
 *
 * 落地为 [plan] 的排序规则。**注意**：着色器材质全项目只有一份（`PlanetSurfaceMaterial`），
 * 编译产物与"是哪颗行星"无关，所以这个顺序对**编译**没有意义 ——
 * 它是给**每目标贴图产物**（圆面图集槽 / DEM）预留的接口，见 perf 文档 §15.3。
 */
object SurfaceWarmupTrigger {

    /**
     * 判"准星对准"的锥半角（度）。
     *
     * 取 **5.2°**：与导航球指向环外沿同值（`NavSphereSpec.WARP_HINT_RING_DEGREES`）。
     * 这里不直接 import，是为了保持 **surface（领域）不反向依赖 navsphere（表现）**；
     * 两边同值由测试 `SurfaceWarmupTriggerTest.锥角与导航球准星圈同值` 钉住。
     */
    const val ALIGN_CONE_DEGREES = 5.2

    /** 判"两个目标都在前方"的分界（度）：夹角小于它才算"同一半球"。 */
    const val SAME_HEMISPHERE_DEGREES = 90.0

    /**
     * 双目标预加载的**顺序**（第一项 = 最先准备）。
     *
     * 规则（用户口径）：
     * 1. 只保留 [WarmupCandidate.isPlanetLike] 的候选（恒星 / 上层结构不是预热对象）；
     * 2. 两个都在前方（夹角 < [SAME_HEMISPHERE_DEGREES]）⇒ **按距离由近到远**；
     * 3. 否则（任一在身后 / 侧后）⇒ **当前瞄准的那个优先**（夹角小的在前）。
     *
     * ## 关于"首先瞄准"
     *
     * 用户的原文是"**首先**瞄准哪个"，那是**时间先后**。纯函数没有记忆，这里用
     * "当前夹角更小"近似 —— 因为真正触发预热的判据是 [ALIGN_CONE_DEGREES]（5.2°），
     * 对准的那一刻只有它自己在锥内，所以"被瞄准的"与"先被瞄准的"在触发时刻必然同一个。
     * 需要严格时间序时要另加一小段状态，见修改报告 §5。
     *
     * @return 有序候选（可能为空）；调用方按顺序决定先准备谁
     */
    fun plan(
        locked: WarmupCandidate?,
        temporary: WarmupCandidate?,
    ): List<WarmupCandidate> {
        val candidates =
            listOfNotNull(
                locked?.takeIf { it.isPlanetLike },
                temporary?.takeIf { it.isPlanetLike },
            )
        if (candidates.size <= 1) return candidates
        val bothAhead =
            candidates.all { it.offAxisMagnitudeDegrees < SAME_HEMISPHERE_DEGREES }
        return if (bothAhead) {
            // 都在前方：近的先准备（"按距离的远近顺序"）
            candidates.sortedBy { it.distanceRank }
        } else {
            // 有目标在身后：瞄准中的先准备（"以被瞄准的目标为第一顺序"）
            candidates.sortedBy { it.offAxisMagnitudeDegrees }
        }
    }

    /**
     * 这一帧要不要起预热。
     *
     * 三条判据必须**全真**（用户口径）：
     * 1. [inPlanetarySystem]：在行星系内（不在虚空 / 跃迁途中）；
     * 2. 至少一个候选是星体（见 [WarmupCandidate.isPlanetLike]）；
     * 3. 该候选与船头夹角 ≤ [ALIGN_CONE_DEGREES]（准星对准）。
     *
     * @return `true` = 该起预热。已经预热过 / 策略不允许由 `warmInBackground` 自己挡（幂等）
     */
    fun shouldWarm(
        locked: WarmupCandidate?,
        temporary: WarmupCandidate?,
        inPlanetarySystem: Boolean,
        alignConeDegrees: Double = ALIGN_CONE_DEGREES,
    ): Boolean {
        if (!inPlanetarySystem) return false
        return plan(locked, temporary).any { it.offAxisMagnitudeDegrees <= alignConeDegrees }
    }
}
