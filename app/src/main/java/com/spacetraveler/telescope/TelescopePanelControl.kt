package com.spacetraveler.telescope

import java.util.Locale

/**
 * 一次**刻度拖动**的起始状态（按下扳机抓住某条刻度的那一刻）。
 *
 * ## 为什么要把起始角度存下来，而不是每帧累加增量
 *
 * 每帧累加会把浮点误差、丢帧和"射线划出面板后再回来"都算进去，手指停住时角度还会漂。
 * 用「起点 + 当前偏移」是**绝对映射**：只要射线回到同一个 `(u, v)`，角度就回到同一个值，
 * 可复现、可测试。
 *
 * @param zone 被抓住的条（只可能是 [TelescopePanelZone.LEFT_PITCH] /
 *   [TelescopePanelZone.BOTTOM_YAW] / [TelescopePanelZone.RIGHT_ZOOM]）
 * @param startU 按下时的横向归一化坐标
 * @param startV 按下时的纵向归一化坐标
 * @param startAngles 按下时的逻辑视向
 * @param magnification 按下时的倍率（整段拖动都按它换算，避免拖到一半变灵敏度）
 * @param startZoomFraction 按下时的右侧刻度归一化位置（只有 `RIGHT_ZOOM` 用）
 * @param thetaMaxRadians 指向锥半角（弧度）
 */
data class TelescopePanelDrag(
    val zone: TelescopePanelZone,
    val startU: Double,
    val startV: Double,
    val startAngles: TelescopeMountAngles,
    val magnification: Double,
    val startZoomFraction: Double,
    val thetaMaxRadians: Double,
)

/**
 * [TelescopePanelControl.update] 的一帧结果。
 *
 * @param angles 新的逻辑视向（已夹进指向锥与俯仰机械区间）
 * @param zoomFraction 新的右侧刻度归一化位置（只有 `RIGHT_ZOOM` 会变，其余原样）
 * @param pitchDeltaDegrees 本帧相对起点的俯仰增量（度，带符号，仅读数用）
 * @param yawDeltaDegrees 本帧相对起点的方位增量（度，带符号，仅读数用）
 * @param clamped 是否被指向锥 / 机械限位夹住
 */
data class TelescopePanelSteer(
    val angles: TelescopeMountAngles,
    val zoomFraction: Double,
    val pitchDeltaDegrees: Double,
    val yawDeltaDegrees: Double,
    val clamped: Boolean,
) {
    /** 一行读数。 */
    fun describe(): String =
        String.format(
            Locale.US,
            "刻度拖动 Δ俯仰=%+.3f° Δ方位=%+.3f°%s 倍率刻度=%.3f",
            pitchDeltaDegrees,
            yawDeltaDegrees,
            if (clamped) "（限位）" else "",
            zoomFraction,
        )
}

/**
 * 三条刻度的**拖动换算**（纯函数，零 SDK）。
 *
 * ## 用户口径（2026-12-02 原话）
 *
 * > 无放大时，用户左侧刻度从上划到下（或从下到上）的转向行程是整个最大转向角度，
 * > 同理下方刻度从左划到右（或从右到左）也是整个最大转向角度；……望远镜放大倍数，
 * > 就是前面提到的转向刻度一次拉满时最大旋转角度的除数。
 *
 * 落成公式（`Δ` 是归一化拖动量，满行程 = 1）：
 *
 * ```
 * Δ俯仰 = Δv · 2θ_max / M
 * Δ方位 = −Δu · 2θ_max / M
 * ```
 *
 * 右条是**对数**刻度（[TelescopeZoom]）：`f = f₀ + Δv`，`M = 10^(f·log₁₀3000)`。
 *
 * ## 符号
 *
 * - 左条上滑（`Δv > 0`）= 抬头；下滑 = 低头；
 * - 下条右滑（`Δu > 0`）= 向右转 = 方位角**减小**（装配根 `+Y` 右手定则下，正方位角是左舷）；
 * - 右条上滑 = 放大（`f` 增大），下滑 = 缩小，最小 1×。
 */
object TelescopePanelControl {

    /**
     * 按下扳机时尝试开始一次拖动。
     *
     * @param zone 命中的分区（`PREVIEW` / `OUTSIDE` 返回 `null`）
     * @param hit 命中点
     * @param angles 当前逻辑视向
     * @param zoomFraction 当前倍率刻度
     * @param thetaMaxRadians 指向锥半角（弧度）
     * @return 拖动状态；分区不可拖时 `null`
     */
    fun begin(
        zone: TelescopePanelZone,
        hit: TelescopePanelHit,
        angles: TelescopeMountAngles,
        zoomFraction: Double,
        thetaMaxRadians: Double,
    ): TelescopePanelDrag? {
        if (zone != TelescopePanelZone.LEFT_PITCH &&
            zone != TelescopePanelZone.BOTTOM_YAW &&
            zone != TelescopePanelZone.RIGHT_ZOOM
        ) {
            return null
        }
        val fraction = TelescopeZoom.clampFraction(zoomFraction)
        return TelescopePanelDrag(
            zone = zone,
            startU = hit.u,
            startV = hit.v,
            startAngles = angles,
            magnification = TelescopeZoom.magnificationOf(fraction),
            startZoomFraction = fraction,
            thetaMaxRadians = thetaMaxRadians.coerceAtLeast(0.0),
        )
    }

    /**
     * 拖动中的一帧换算。
     *
     * @param drag 起点状态
     * @param u 当前横向归一化坐标（允许在 `[0,1]` 外）
     * @param v 当前纵向归一化坐标（允许在 `[0,1]` 外）
     * @param currentZoomFraction 当前倍率刻度（只有 `RIGHT_ZOOM` 会用它，实际从起点算）
     */
    fun update(
        drag: TelescopePanelDrag,
        u: Double,
        v: Double,
        currentZoomFraction: Double = drag.startZoomFraction,
    ): TelescopePanelSteer {
        if (!u.isFinite() || !v.isFinite()) {
            return TelescopePanelSteer(
                angles = drag.startAngles,
                zoomFraction = drag.startZoomFraction,
                pitchDeltaDegrees = 0.0,
                yawDeltaDegrees = 0.0,
                clamped = false,
            )
        }
        return when (drag.zone) {
            TelescopePanelZone.LEFT_PITCH -> {
                val deltaPitch = TelescopePanelLayout.pitchDeltaRadians(
                    deltaV = v - drag.startV,
                    thetaMaxRadians = drag.thetaMaxRadians,
                    magnification = drag.magnification,
                )
                steerTo(
                    drag = drag,
                    requested = drag.startAngles.copy(pitchRadians = drag.startAngles.pitchRadians + deltaPitch),
                    zoomFraction = drag.startZoomFraction,
                    pitchDeltaDegrees = Math.toDegrees(deltaPitch),
                    yawDeltaDegrees = 0.0,
                )
            }
            TelescopePanelZone.BOTTOM_YAW -> {
                val deltaYaw = TelescopePanelLayout.yawDeltaRadians(
                    deltaU = u - drag.startU,
                    thetaMaxRadians = drag.thetaMaxRadians,
                    magnification = drag.magnification,
                )
                steerTo(
                    drag = drag,
                    requested = drag.startAngles.copy(yawRadians = normalizeYaw(drag.startAngles.yawRadians + deltaYaw)),
                    zoomFraction = drag.startZoomFraction,
                    pitchDeltaDegrees = 0.0,
                    yawDeltaDegrees = Math.toDegrees(deltaYaw),
                )
            }
            TelescopePanelZone.RIGHT_ZOOM -> {
                val fraction = TelescopeZoom.clampFraction(drag.startZoomFraction + (v - drag.startV))
                TelescopePanelSteer(
                    angles = drag.startAngles,
                    zoomFraction = fraction,
                    pitchDeltaDegrees = 0.0,
                    yawDeltaDegrees = 0.0,
                    clamped = false,
                )
            }
            // 准星区不参与拖动（点它是锁定 / 解除锁定，见组合根）；预览区只显示。
            TelescopePanelZone.RETICLE,
            TelescopePanelZone.PREVIEW,
            TelescopePanelZone.OUTSIDE,
            -> TelescopePanelSteer(
                angles = drag.startAngles,
                zoomFraction = TelescopeZoom.clampFraction(currentZoomFraction),
                pitchDeltaDegrees = 0.0,
                yawDeltaDegrees = 0.0,
                clamped = false,
            )
        }
    }

    /**
     * 把请求角度夹进指向锥与俯仰机械区间。
     *
     * 夹紧走的是产品同一条 [TelescopeAim.anglesFromAim]：先绕 `−Z` 锥面夹方向，
     * 再夹俯仰。两条约束缺一条都会出现"镜筒指着墙 / 画面还在原处"。
     */
    private fun steerTo(
        drag: TelescopePanelDrag,
        requested: TelescopeMountAngles,
        zoomFraction: Double,
        pitchDeltaDegrees: Double,
        yawDeltaDegrees: Double,
    ): TelescopePanelSteer {
        val clamped =
            TelescopeAim.anglesFromAim(
                requested.direction(),
                apertureThetaMaxDegrees = Math.toDegrees(drag.thetaMaxRadians),
            )
        val actualPitch = Math.toDegrees(clamped.pitchRadians - drag.startAngles.pitchRadians)
        val actualYaw = Math.toDegrees(normalizeYaw(clamped.yawRadians - drag.startAngles.yawRadians))
        val limited =
            kotlin.math.abs(actualPitch - pitchDeltaDegrees) > YAW_LIMIT_EPSILON_DEGREES ||
                kotlin.math.abs(actualYaw - yawDeltaDegrees) > YAW_LIMIT_EPSILON_DEGREES
        return TelescopePanelSteer(
            angles = clamped,
            zoomFraction = zoomFraction,
            pitchDeltaDegrees = actualPitch,
            yawDeltaDegrees = actualYaw,
            clamped = limited,
        )
    }

    /** 方位角归一化到 `−π..π`，避免连续拖动后数值无限增长。 */
    private fun normalizeYaw(yawRadians: Double): Double {
        var yaw = yawRadians
        while (yaw > Math.PI) yaw -= 2.0 * Math.PI
        while (yaw < -Math.PI) yaw += 2.0 * Math.PI
        return yaw
    }

    /** "是否被夹住"的角度判据（度）：0.01° 以内的差当作浮点噪声。 */
    private const val YAW_LIMIT_EPSILON_DEGREES: Double = 0.01
}
