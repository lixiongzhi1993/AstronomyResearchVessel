package com.spacetraveler.locomotion

import com.spacetraveler.math.HorizontalPoint
import com.spacetraveler.surface.GroundStandability
import com.spacetraveler.surface.TerrainStandability
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin

/**
 * 地面上的一次采样（**米 / 度**，世界水平坐标）。
 *
 * @param contactHeightM 该点的**接触面**高度（米，相对海平面；有液态水的天体上海面以下按 0）
 * @param slopeDegrees 该点的地表坡度（度，0 = 水平）
 * @param hasTerrain 是否解析到了高度场（`false` = 悬空 / 采样超出地形范围）
 */
data class GroundSample(
    val contactHeightM: Double,
    val slopeDegrees: Double,
    val hasTerrain: Boolean,
)

/**
 * 地面采样器：**世界水平坐标 → 这一点的地面**。
 *
 * 用函数接口而不是传 `TerrainHeightField`：高度场在**天体坐标系**（方向向量），
 * 换算到 Stage 水平坐标要经过地表世界的锚定（`SurfaceWorldRig`），
 * 而那段换算属于适配层。纯函数只负责"沿射线找落点"。
 */
fun interface GroundSampler {
    fun sample(point: HorizontalPoint): GroundSample
}

/** 全息落点不可用的原因（`NONE` = 可用）。 */
enum class HoloportBlock {
    /** 落点可用。 */
    NONE,

    /** 采样点没有地形（悬空 / 超出高度场范围）。 */
    NO_TERRAIN,

    /** 最近的一段地面就站不住（坡度超 35°）。 */
    TOO_STEEP,
}

/**
 * 一次瞄准的结果（纯数据）。
 *
 * @param origin 弧的起点 = 本次瞄准的锚点（世界水平坐标，米）。驱动在"起推 / 推杆实质变化"时
 *   才把锚点挪到形象当前位置（[HoloportDriver] 的 `aimAnchor`），所以它**不等于**形象当前位置：
 *   指示弧必须从锚点画出去，否则弧会随形象前进一路前移（BUG 级别的观感差异）。
 * @param landing 落点（世界水平坐标，米）；`null` = 不可用
 * @param distanceM 实际水平距离（米，从形象当前位置量到**落点**）
 * @param requestedDistanceM 按推杆量算出的期望距离（米，0…[Holoport.MAX_DISTANCE_M]）
 * @param shortened 是否因为前方站不住而缩短（`true` 时落点比推杆要求更近）
 * @param block 不可用的原因
 * @param arcHeightM 落点指示弧的顶点高度（米，**只是画弧用**，不是形象的运动轨迹）
 */
data class HoloportAim(
    val origin: HorizontalPoint,
    val landing: HorizontalPoint?,
    val distanceM: Double,
    val requestedDistanceM: Double,
    val shortened: Boolean,
    val block: HoloportBlock,
    val arcHeightM: Double,
) {
    /** 能不能落（唯一判据，UI 与驱动都读它）。 */
    val isUsable: Boolean get() = landing != null && block == HoloportBlock.NONE
}

/** 瞄准结果：摇杆在死区内时不是"被拒绝"，而是**没有瞄准**。 */
sealed interface HoloportAimResult {
    /** 摇杆在死区内（或非有限值）：不画弧、不移动。 */
    data object Idle : HoloportAimResult

    /** 有瞄准（可能可用也可能被拒绝）。 */
    data class Aim(val aim: HoloportAim) : HoloportAimResult
}

/**
 * 摇杆走（VRChat **Holoport** 语义）的**落点解算**（纯函数，JVM 可测）。
 *
 * ## 语义（`design/avatar-and-locomotion.md` §2.3，负责人口述）
 *
 * 推杆 → 一道抛物线指向落点 → 形象走过去 → 松杆时视野瞬移到形象处。
 * 本文件只算**落点**；抛物线是"落点指示器"的画法，形象的运动在 [HoloportDriver]。
 *
 * ## 为什么要沿地面找"站得住"的点
 *
 * 推 8 m 可能推下悬崖或推上 45° 的坡。落点必须是**从脚下连续可走**的一段地面的末端：
 * 先出现一个站不住的采样点，就说明走不过去，落点回退到上一个站得住的位置
 * （设计 §2.3.1「不可站立则回退到上一个可站立样本」）。
 */
object Holoport {

    /** 摇杆死区：低于它视为 0（与平板轮盘同一量级）。 */
    const val DEADZONE: Float = 0.15f

    /**
     * 一次全息移动的最大水平距离（米）。
     *
     * 8 m：跨过一块地形细节（地面网格最细块 1–2 m）又不会远到失去空间感；
     * 再远玩家会分不清"我在哪"，而真实房间只有 2–4 m 可走。
     */
    const val MAX_DISTANCE_M: Double = 8.0

    /**
     * 落点搜索步长（米）。
     *
     * 0.25 m 小于地面网格最细块（1–2 m），不会跨过一条窄沟；
     * 8 m 射线上最多 32 次采样，代价可忽略。
     */
    const val SAMPLE_STEP_M: Double = 0.25

    /** 指示弧的基础高度（米）：站着不动也能看见弧。 */
    const val ARC_BASE_M: Double = 0.30

    /** 指示弧随距离增加的高度（米/米）：8 m 时 0.96 m，弧顶约 1.26 m。 */
    const val ARC_PER_METER: Double = 0.12

    /**
     * 解算一次落点（不改任何状态）。
     *
     * @param origin 形象当前水平位置（米，世界水平坐标）
     * @param yawRadians 推杆方位（弧度，绕 +Y；0 = 正前方 −Z，与 `PortalPlacement.yawOfForward` 同口径）
     * @param stickMagnitude 推杆量（0…1，未扣死区；本函数内部扣）
     * @param sampler 地面采样（坡度 + 接触面高度）
     */
    fun resolveAim(
        origin: HorizontalPoint,
        yawRadians: Float,
        stickMagnitude: Float,
        sampler: GroundSampler,
    ): HoloportAimResult {
        if (!stickMagnitude.isFinite() || stickMagnitude <= DEADZONE) return HoloportAimResult.Idle
        val requested = requestedDistanceM(stickMagnitude)
        if (requested <= 0.0) return HoloportAimResult.Idle
        val forward = forwardOf(yawRadians)
        // 向上取整：0.47 m 的短推杆也要采到"正好 0.47 m"这个点，
        // 否则向下取整会只剩 0.25 m 一个样本、把落点凭空截短（BUG 级别的行为差异）。
        val steps = ceil(requested / SAMPLE_STEP_M).toInt().coerceAtLeast(1)

        var lastWalkable: HorizontalPoint? = null
        var lastDistanceM = 0.0
        var firstBlock = HoloportBlock.NONE
        var index = 1
        while (index <= steps) {
            // 最后一个采样点精确落在 requested 上（不足一步时不被截断）
            val distance = (index * SAMPLE_STEP_M).coerceAtMost(requested)
            val point = origin + forward * distance
            val sample = sampler.sample(point)
            val standability =
                GroundStandability.of(slopeDegrees = sample.slopeDegrees, hasTerrain = sample.hasTerrain)
            if (standability != TerrainStandability.STANDABLE) {
                firstBlock =
                    if (standability == TerrainStandability.NO_TERRAIN) {
                        HoloportBlock.NO_TERRAIN
                    } else {
                        HoloportBlock.TOO_STEEP
                    }
                break
            }
            lastWalkable = point
            lastDistanceM = distance
            if (distance >= requested) break
            index++
        }

        if (lastWalkable == null) {
            return HoloportAimResult.Aim(
                HoloportAim(
                    origin = origin,
                    landing = null,
                    distanceM = 0.0,
                    requestedDistanceM = requested,
                    shortened = false,
                    block = if (firstBlock == HoloportBlock.NONE) HoloportBlock.NO_TERRAIN else firstBlock,
                    arcHeightM = 0.0,
                ),
            )
        }
        val shortened = lastDistanceM + ARRIVE_EPS_M < requested
        return HoloportAimResult.Aim(
            HoloportAim(
                origin = origin,
                landing = lastWalkable,
                distanceM = lastDistanceM,
                requestedDistanceM = requested,
                shortened = shortened,
                block = HoloportBlock.NONE,
                arcHeightM = arcHeightOf(lastDistanceM),
            ),
        )
    }

    /**
     * 推杆量 → 期望水平距离（米）。
     *
     * 线性映射：`d = MAX × clamp((m − 死区) / (1 − 死区), 0, 1)`。
     * 线性是刻意的 —— 玩家要能预期"推多少走多远"；指数映射会让近距离难以微调。
     */
    fun requestedDistanceM(stickMagnitude: Float): Double {
        if (!stickMagnitude.isFinite()) return 0.0
        val span = 1.0 - DEADZONE.toDouble()
        if (span <= 0.0) return 0.0
        val norm = ((stickMagnitude.toDouble() - DEADZONE.toDouble()) / span).coerceIn(0.0, 1.0)
        return MAX_DISTANCE_M * norm
    }

    /**
     * 指示弧的顶点高度（米）。
     *
     * **只是画法**：形象是走过去而不是被抛过去（设计 §2.3.2 明确禁止把弧当运动轨迹）。
     */
    fun arcHeightOf(distanceM: Double): Double =
        ARC_BASE_M + ARC_PER_METER * distanceM.coerceIn(0.0, MAX_DISTANCE_M)

    /** 判"到点了"的水平容差（米）：比一个脚印小，不会来回抖。 */
    const val ARRIVE_EPS_M: Double = 0.05

    /**
     * 期望水平距离（米）→ 推杆量（0…1），[requestedDistanceM] 的逆映射。
     *
     * 只给**调试通道**用（`avatar aim <米>` 要按距离出弧，而不是让操作者试推杆量）。
     * 产品路径永远从手柄读数出发，不走这个方向 —— 逆映射多一处就会与正映射漂开。
     */
    fun stickMagnitudeFor(distanceM: Double): Float {
        if (!distanceM.isFinite()) return 0f
        val requested = distanceM.coerceIn(0.0, MAX_DISTANCE_M)
        if (requested <= 0.0) return DEADZONE
        val span = 1.0 - DEADZONE.toDouble()
        return (DEADZONE.toDouble() + span * (requested / MAX_DISTANCE_M)).toFloat().coerceIn(0f, 1f)
    }

    /**
     * 世界水平前向 → 偏航角（弧度，绕 +Y），[forwardOf] 的逆。
     *
     * `yaw = atan2(−x, −z)`：与 `PortalPlacement.yawOfForward` 同一口径，
     * 所以头部朝 −Z 时 yaw = 0、朝 −X 时 yaw = +90°（偏差一律是整体反号，不会左右反档）。
     *
     * @param directionX 前向的 X 分量（米，不必单位化）
     * @param directionZ 前向的 Z 分量（米，不必单位化）
     * @return 偏航（弧度）；输入退化（零向量 / 非有限）时返回 0
     */
    fun yawOf(directionX: Float, directionZ: Float): Float {
        if (!directionX.isFinite() || !directionZ.isFinite()) return 0f
        if (abs(directionX) < 1e-9f && abs(directionZ) < 1e-9f) return 0f
        return kotlin.math.atan2(-directionX, -directionZ)
    }

    /**
     * 落点指示弧的分段数（段，不是点）。
     *
     * 24 段：8 m 弧长每段 33 cm，正视时折线在 2 m 外用肉眼分辨不出；
     * 再密只增加顶点数（这条弧每帧最多重建 10 次，见 `HoloportIndicator`）。
     */
    const val ARC_SEGMENTS: Int = 24

    /** 指示弧上的一个采样点（米）：水平偏移相对弧起点，高度相对弧起点地面。 */
    data class ArcPoint(
        val offsetM: HorizontalPoint,
        val heightM: Double,
    )

    /**
     * 算落点指示弧的采样点（**只是画法**，不是形象的运动轨迹）。
     *
     * 形状 = "起点 → 落点的直线" + 一段两端归零的抛物线：
     * `h(s) = landingHeightM · s + apexHeightM · 4s(1 − s)`。
     * 加上 `landingHeightM · s` 是为了让弧的**末端正好落在落点的地面上**（地形起伏时不会悬空 / 入地）。
     *
     * @param landingOffsetM 落点相对弧起点的水平偏移（米）
     * @param landingHeightM 落点地面相对弧起点地面的高度差（米，可正可负）
     * @param apexHeightM 弧顶相对直线的抬高（米，[arcHeightOf] 给出的值）
     * @return `ARC_SEGMENTS + 1` 个点，第一个在起点、最后一个在落点
     */
    fun arcPoints(
        landingOffsetM: HorizontalPoint,
        landingHeightM: Double,
        apexHeightM: Double,
    ): List<ArcPoint> {
        val apex = if (apexHeightM.isFinite()) apexHeightM.coerceAtLeast(0.0) else 0.0
        val landing = if (landingHeightM.isFinite()) landingHeightM else 0.0
        return List(ARC_SEGMENTS + 1) { index ->
            val s = index.toDouble() / ARC_SEGMENTS
            ArcPoint(
                offsetM = landingOffsetM * s,
                heightM = landing * s + apex * 4.0 * s * (1.0 - s),
            )
        }
    }

    /**
     * 推杆方位 → 单位水平方向（米）。
     *
     * 与 `PortalPlacement.yawOfForward`（`atan2(−x, −z)`）/ `EgressPlacement.tailDirection`
     * 同一套约定：绕 **+Y** 右手旋转，`yaw = 0` 指向 Stage **−Z**（正前方），
     * `yaw = +90°` 指向 **−X**（左手边）。
     *
     * 推导：本地前向 `(0, 0, −1)` 经 `Ry(yaw)` → `(−sin, −cos)`。
     * 不要为了"看起来对称"改成 `(sin, cos)` —— 那样左右会整体反一档。
     */
    fun forwardOf(yawRadians: Float): HorizontalPoint {
        val yaw = yawRadians.toDouble()
        return HorizontalPoint(xM = -sin(yaw), zM = -cos(yaw))
    }
}
