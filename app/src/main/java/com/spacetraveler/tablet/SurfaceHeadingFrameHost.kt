package com.spacetraveler.tablet

import android.util.Log
import com.spacetraveler.autopilot.SurfaceApproach
import com.spacetraveler.autopilot.SurfaceGeometry
import com.spacetraveler.flight.AttitudeFrame
import com.spacetraveler.flight.FlightState
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import com.spacetraveler.navigation.HeadingFrameBridge
import com.spacetraveler.navigation.SystemCruiseState
import java.util.Locale

/**
 * 「船头 → 系内局部」这一跳的**唯一入口** + 它的取证探针（BUG-0375）。
 *
 * ## 为什么单独成类
 *
 * 这条口径分叉（地形态 / 飞行态，见 [HeadingFrameBridge]）以前散在组合根里：
 * 姿态读数做过一次分叉（BUG-0148 §10.4），而位移积分与逃逸锥没做 —— 2026-12-11 实测
 * 「低头 60° 推杆，地面反而在后退」。分叉必须只有一个判据、只有一个调用入口，
 * 否则下一次仍然会漏掉某一条链（这正是同一族缺陷反复复发的形态）。
 *
 * 姿态和口径必须来自同一份 [FlightState]，不能在读完船头之后再去问已推进的会话。
 * @param starDirection 系内 +Z 在天球中的方向；仅在确有行星系时需要换基。
 */
internal class SurfaceHeadingFrameHost(
    private val appliedRotation: () -> FlightQuat? = { null },
    private val observedCenter: () -> Vec3? = { null },
    private val starDirection: () -> Vec3?,
) {
    /** 系内基轴固定。斜向抵达或绕行时，实际视线取决于此刻的观察点。 */
    fun currentCenterDirection(): Vec3? = observedCenter() ?: starDirection()

    /** 与窗外已经提交的天球姿态一致。窗口未就绪时从飞行姿态换算一次。 */
    fun visibleSkyRotation(state: FlightState): FlightQuat = appliedRotation() ?: inSky(state).skyRotation


    /** 上一次打探针的时刻（纳秒）。只被 [logProbeIfDue] 读写。 */
    private var lastProbeNanos = 0L

    /** 地形、经纬度读数及摆平共用的体固姿态；已是 BODY 时直通。 */
    fun inBody(state: FlightState): FlightState =
        HeadingFrameBridge.inFrame(state, starDirection() ?: Vec3.FORWARD, AttitudeFrame.BODY)

    /** 天球、导航标记及存档共用的天球姿态；已是 SKY 时直通。 */
    fun inSky(state: FlightState): FlightState =
        HeadingFrameBridge.inFrame(state, starDirection() ?: Vec3.FORWARD, AttitudeFrame.SKY)

    /**
     * BUG-0148：仅供停靠读档。旧档未标口径，只有 SKY 解释违反摆平、原轴直接按 BODY
     * 解释符合摆平时才可消歧；两者都行或都不行时保留原档默认 SKY，不重构船头和滚转。
     * [outward] 是读档位置的体固天顶单位向量。
     */
    fun isLegacyDockedBody(state: FlightState, outward: DoubleVec3): Boolean {
        if (state.attitudeFrame != AttitudeFrame.SKY || outward.lengthSquared() == 0.0) return false
        // 上轴在两种解释下均与同一个天顶比较，沿用降落状态机的准入角（度）。
        fun tiltDegrees(up: Vec3) =
            SurfaceGeometry.tiltDegrees(DoubleVec3(up.x.toDouble(), up.y.toDouble(), up.z.toDouble()), outward)
        return tiltDegrees(inBody(state).upDirection()) > SurfaceApproach.LEVEL_TOLERANCE_DEGREES &&
            tiltDegrees(state.upDirection()) <= SurfaceApproach.LEVEL_TOLERANCE_DEGREES
    }

    /**
     * 船头（姿态所表达的那个系里的分量）→ **系内局部方向**。
     *
     * 位移积分 / 接近走廊限速 / 逃逸锥判定必须共用这一个结果：以前位移与逃逸锥各算一次，
     * 其中一次漏了换算，于是"朝向"在两个坐标系之间被比较（BUG-0018）。
     *
     * @param state 积分帧的姿态与口径快照
     * @param starStageDirection 主星在天球上的方向（到站船头）
     * @return 系内局部单位向量
     */
    fun localHeading(state: FlightState, starStageDirection: Vec3): Vec3 =
        HeadingFrameBridge.localHeadingOf(
            noseStage = state.headingDirection(),
            starStageDirection = starStageDirection,
            attitudeInBodyFrame = state.attitudeFrame == AttitudeFrame.BODY,
        )

    /**
     * 贴地航向换算的取证探针（`NAV-FRAME`，BUG-0375）。0.5 s 一次，只在贴地带 + 有速度时打。
     *
     * ## 判据（可断言）
     *
     * `船头 · 外法线` 必须等于当前姿态正弦：抬头 45° ⇒ `+0.707`、低头 60° ⇒ `−0.866`。
     * `另一种口径·外法线` 打的是"如果口径判错会给什么"，用来一眼看出缺陷形态
     * （2026-12-11 实测旧口径在低头 60° 时给 `+0.96`，于是船往上爬）。
     *
     * @param state 本帧飞行状态（读船头 / 速度）
     * @param headingLocal 本帧传入位移积分的系内局部船头，禁止用原始姿态冒充
     * @param cruise 本帧船位（AU，系内局部）
     * @param starStageDirection 主星在天球上的方向（"另一种口径"要用同一个入参才可比）
     * @param centersAu 参与判定的天体中心（AU，系内局部）；最近的那个决定外法线
     * @param tierName 档位名（取证用）
     * @param throttleLever 杆位（取证用）
     * @param contactBodyLabel 当前接触天体名；`null` = 不在贴地带，本函数直接返回
     */
    fun logProbeIfDue(
        state: FlightState,
        headingLocal: Vec3,
        cruise: SystemCruiseState,
        starStageDirection: Vec3,
        centersAu: List<DoubleVec3>,
        tierName: String,
        throttleLever: Float,
        contactBodyLabel: String?,
    ) {
        if (contactBodyLabel == null) return
        if (kotlin.math.abs(state.velocity.forwardKmPerSecond) < 0.001) return
        val nowNanos = System.nanoTime()
        if (nowNanos - lastProbeNanos < PROBE_INTERVAL_NANOS) return
        lastProbeNanos = nowNanos

        // 最近天体中心：主星在局部系原点，行星 / 卫星各有一份中心（全部 AU、双精度）
        val ship = DoubleVec3(cruise.xAu, cruise.yAu, cruise.zAu)
        var bestCenter = DoubleVec3.ZERO
        var bestDistance = ship.length()
        centersAu.forEach { center ->
            val distance = (ship - center).length()
            if (distance < bestDistance) {
                bestDistance = distance
                bestCenter = center
            }
        }
        val outward = (ship - bestCenter).normalized()
        val heading = unitOf(headingLocal)
        val radial = DoubleVec3.dot(heading, outward)
        // 用地形根与锚点模型在舱室里的两根轴独立复核，正值远离、负值接近。
        val roomOutward = inBody(state).skyRotation.rotate(
            Vec3(outward.x.toFloat(), outward.y.toFloat(), outward.z.toFloat()),
        )
        val visualRadial = Vec3.dot(state.headingInRoom(), roomOutward)
        val impliedPitchDeg = Math.toDegrees(kotlin.math.asin(radial.coerceIn(-1.0, 1.0)))
        // 另一种口径会给什么：只用来判"这一跳是不是被多做／少做了一次旋转"
        val other = HeadingFrameBridge.localHeadingOf(
            noseStage = state.headingDirection(),
            starStageDirection = starStageDirection,
            attitudeInBodyFrame = state.attitudeFrame != AttitudeFrame.BODY,
        )
        val otherRadial = DoubleVec3.dot(unitOf(other), outward)
        Log.i(
            TAG_HEADING_FRAME,
            String.format(
                Locale.US,
                "NAV-FRAME: 口径=%s 船位=(%.5f,%.5f,%.5f) 船头(姿态系)=(%.3f,%.3f,%.3f) " +
                    "船头(局部)=(%.3f,%.3f,%.3f) 外法线(局部)=(%.3f,%.3f,%.3f) " +
                    "船头·外法线=%+.3f 换算俯仰=%+.1f° 另一种口径·外法线=%+.3f " +
                    "画面船头·外法线=%+.3f 档位=%s 速度=%.1fkm/s 杆位=%.2f 离地=%s",
                if (state.attitudeFrame == AttitudeFrame.BODY) "地形态" else "飞行态",
                cruise.xAu,
                cruise.yAu,
                cruise.zAu,
                state.headingDirection().x,
                state.headingDirection().y,
                state.headingDirection().z,
                heading.x,
                heading.y,
                heading.z,
                outward.x,
                outward.y,
                outward.z,
                radial,
                impliedPitchDeg,
                otherRadial,
                visualRadial,
                tierName,
                state.velocity.forwardKmPerSecond,
                throttleLever,
                contactBodyLabel,
            ),
        )
    }

    /** 单精度方向 → 双精度单位向量；零向量退化为 `+Z`（探针用，不参与任何产品判定）。 */
    private fun unitOf(direction: Vec3): DoubleVec3 =
        DoubleVec3(direction.x.toDouble(), direction.y.toDouble(), direction.z.toDouble())
            .normalized()
            .let { if (it.length() < 0.5) DoubleVec3(0.0, 0.0, 1.0) else it }

    private companion object {
        /** 探针节流间隔：0.5 s。判据是姿态与位移方向的点积，2 帧内不变，打太密只会刷屏。 */
        const val PROBE_INTERVAL_NANOS: Long = 500_000_000L

        /** 日志标签：与项目其它模块同一串。 */
        const val TAG_HEADING_FRAME = "SpaceTraveler"
    }
}
