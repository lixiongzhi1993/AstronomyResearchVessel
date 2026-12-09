package com.spacetraveler.telescope

import com.spacetraveler.interaction.GrabShell
import com.spacetraveler.math.DoubleQuat
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.Vec3
import java.util.Locale

/**
 * 一次**镜筒握持**的起点状态。
 *
 * @param hand 抓住镜筒的那只手（左手 / 右手都支持）
 * @param handRotationStage 抓取那一帧的手部姿态（手局部 → Stage）
 * @param startAngles 抓取那一帧的镜筒指向
 */
data class TelescopeTubeGrab(
    val hand: TelescopeHand,
    val handRotationStage: DoubleQuat,
    val startAngles: TelescopeMountAngles,
)

/**
 * [TelescopeTubeGrip.turn] 的一帧结果。
 *
 * @param angles 新的镜筒指向（已夹进指向锥与俯仰机械区间）
 * @param deltaDegrees 相对抓取瞬间转过的角度（度，读数用）
 * @param clamped 是否被指向锥 / 机械限位挡住
 */
data class TelescopeTubeTurn(
    val angles: TelescopeMountAngles,
    val deltaDegrees: Double,
    val clamped: Boolean,
) {
    /** 一行读数。 */
    fun describe(): String =
        String.format(
            Locale.US,
            "抓握转向 %s Δ=%.3f°%s",
            angles.describe(),
            deltaDegrees,
            if (clamped) "（限位）" else "",
        )
}

/**
 * 镜筒的**直接握持**（纯函数，零 SDK）。
 *
 * ## 手感口径（用户 2026-12-02）
 *
 * > 望远镜可以左/右手柄握持键握住望远镜镜筒，用于调整望远镜朝向（不能超出观察窗可视角度），
 * > 松开握持键即停止望远镜转向，锁定当前角度。
 *
 * 实现取「**相对旋转**」：抓住那一刻记下手部姿态 `Q₀` 与镜筒指向 `d₀`；之后每一帧用
 *
 * ```
 * ΔQ = Q · Q₀⁻¹
 * d* = ΔQ · d₀
 * θ  = clampToCone(d*, 指向锥 θ_max) → 再夹俯仰
 * ```
 *
 * 换句话说，镜筒像**刚性焊在手上**一样跟手转 —— 不是"手掌位置推着镜筒走"，
 * 所以手不用一直贴着筒身，也不会因为手抖平移而让镜筒乱跳。
 *
 * ## 为什么用"转方向"而不是分别解 yaw / pitch
 *
 * 欧拉分解在俯仰接近 ±90° 时会奇异，而且绕光轴滚转会被错误地算成 yaw。
 * 直接把相对旋转作用在方向上，滚转分量自然不改变指向；限位仍由
 * [TelescopeAim.anglesFromAim] 的两条约束给出（锥面 + 俯仰机械区间）。
 *
 * ## 抓取判据
 *
 * 手到**镜筒壳**的距离：壳是沿光轴的胶囊（`telescope_tube_v5.glb`：长 1.39 m、半径取 0.13 m），
 * 判定 = 掌心到胶囊表面 ≤ 手球 5.5 cm + 物体侧 1 cm（[TelescopeGrabShells.REACH_M]）。
 * 用胶囊而不是"轴线距离 + 手调半径"：镜筒两端（物镜罩、目镜）也要能抓，
 * 而且换成壳之后与舱内其它装置的判定同口径（`grab-interaction.md` §2.1）。
 */
object TelescopeTubeGrip {

    /** 俯仰轴原点（米，装配根坐标）：镜筒绕它转。 */
    val PITCH_AXIS_LOCAL_M: DoubleVec3 = DoubleVec3(0.0, 1.455, 0.0)

    /** 判零阈值（米）。 */
    private const val MIN_LENGTH_M: Double = 1e-9

    /** "是否触限"的角度余量（度）：小于它当作浮点噪声。 */
    private const val CLAMP_EPSILON_DEGREES: Double = 0.01

    /**
     * 手到镜筒壳表面的距离（米，Stage 坐标）。
     *
     * @param handPositionStage 手的位置（米，Stage）
     * @param assemblyPositionM 装配根位置（米，Stage）
     * @param assemblyRotation 装配根旋转（装配根 → Stage）
     * @param scale 整机缩放
     * @param angles 当前镜筒指向（装配根坐标）
     */
    fun distanceToTubeM(
        handPositionStage: DoubleVec3,
        assemblyPositionM: DoubleVec3,
        assemblyRotation: DoubleQuat,
        scale: Double,
        angles: TelescopeMountAngles,
    ): Double {
        val shell =
            TelescopeGrabShells.tubeShellM(
                assemblyPositionM = assemblyPositionM,
                assemblyRotation = assemblyRotation,
                scale = scale,
                angles = angles,
            )
        return shell.gapM(Vec3(handPositionStage.x.toFloat(), handPositionStage.y.toFloat(), handPositionStage.z.toFloat()))
            .toDouble()
    }

    /**
     * 开始握持。
     *
     * @param hand 手（左 / 右）
     * @param handRotationStage 手部姿态（手局部 → Stage）
     * @param angles 当前镜筒指向
     */
    fun begin(hand: TelescopeHand, handRotationStage: DoubleQuat, angles: TelescopeMountAngles): TelescopeTubeGrab =
        TelescopeTubeGrab(
            hand = hand,
            handRotationStage = handRotationStage.normalized(),
            startAngles = angles,
        )

    /**
     * 握持中的一帧：把手的相对旋转作用在起始指向上。
     *
     * @param grab 抓取起点
     * @param handRotationStage 当前手部姿态（手局部 → Stage）
     * @param assemblyRotation 装配根旋转（装配根 → Stage）
     * @param apertureThetaMaxDegrees 指向锥半角（度）
     */
    fun turn(
        grab: TelescopeTubeGrab,
        handRotationStage: DoubleQuat,
        assemblyRotation: DoubleQuat,
        apertureThetaMaxDegrees: Double,
    ): TelescopeTubeTurn {
        val deltaStage = (handRotationStage.normalized() * grab.handRotationStage.conjugate()).normalized()
        val deltaLocal = (assemblyRotation.conjugate() * deltaStage * assemblyRotation).normalized()
        val requested = deltaLocal.rotate(grab.startAngles.direction())
        val clamped =
            TelescopeAim.anglesFromAim(
                directionAssemblyLocal = requested,
                apertureThetaMaxDegrees = apertureThetaMaxDegrees.coerceAtLeast(0.0),
            )
        val startDirection = grab.startAngles.direction()
        val actualDegrees = Math.toDegrees(
            TelescopeScreenGrab.angleBetween(startDirection, clamped.direction()),
        )
        val requestedDegrees = Math.toDegrees(
            TelescopeScreenGrab.angleBetween(startDirection, requested),
        )
        return TelescopeTubeTurn(
            angles = clamped,
            deltaDegrees = actualDegrees,
            clamped = requestedDegrees - actualDegrees > CLAMP_EPSILON_DEGREES,
        )
    }

    /** 手部姿态是否可用（有限四元数）。 */
    fun isUsable(rotation: DoubleQuat): Boolean = rotation.isFinite() && rotation.length() > MIN_LENGTH_M

    /** 一行读数。 */
    fun describe(grab: TelescopeTubeGrab): String =
        String.format(
            Locale.US,
            "握筒 手=%s 起点=%s",
            grab.hand,
            grab.startAngles.describe(),
        )
}
