package com.spacetraveler.surface

import com.spacetraveler.math.HorizontalPoint
import com.spacetraveler.portal.DoorPose
import com.spacetraveler.portal.PairedPortalModel
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

/**
 * 一处地形的**摆放采样**：门要站在这里需要知道的三件事。
 *
 * @param contactHeightM 接触面高度（米，相对海平面；水面上按海面算，见
 *   `TerrainHeightField.contactHeightM`）
 * @param isWater 这一点是不是**液态水面**（`hasLiquidWater && 地形高 < 0`）；
 *   水面可以走船，不能立门
 */
data class GateGroundSample(
    val contactHeightM: Double,
    val isWater: Boolean,
)

/**
 * 一次"舱外门换位置"的判定结果（[SurfaceGatePlacement.evaluate] 的返回值）。
 *
 * @param accepted 能不能放在这里
 * @param reason 一句话依据（不成立时就是拒绝原因，日志 / 回执直接打印）
 * @param centerM 门框中心的水平位置（米，地表 Stage 坐标；不成立时是**请求点**，便于排查）
 * @param floorYM 门框底面所在地面高度（米）
 * @param yawRadians 门框偏航（弧度；恒为"正面朝出舱点"）
 * @param distanceM 请求距离（米，门中心到出舱点）
 * @param headingDegrees 请求朝向（度，相对船头；正 = 左舷侧，与加大飞船偏航同向）
 * @param footprintSpreadM 足迹四角接触面的高差（米）；`null` = 采样不足
 */
data class GatePlacement(
    val accepted: Boolean,
    val reason: String,
    val centerM: HorizontalPoint,
    val floorYM: Double,
    val yawRadians: Float,
    val distanceM: Double,
    val headingDegrees: Double,
    val footprintSpreadM: Double?,
) {
    /** 成立时给出可直接写进 ECS 的位姿；不成立时为 `null`（调用方不许拿半成品摆门）。 */
    val pose: DoorPose?
        get() = if (accepted) DoorPose(centerM = centerM, floorYM = floorYM, yawRadians = yawRadians) else null

    /** 一行日志：请求参数 + 判定 + 依据。 */
    fun describe(): String =
        String.format(
            Locale.US,
            "舱外门摆放 距离=%.2fm 朝向=%+.1f° 中心=%s 地面Y=%s 坡降=%s 结论=%s（%s）",
            distanceM,
            headingDegrees,
            centerM.describe(),
            // 被拒时还没有门位（`pose == null`），`floorYM` 是占位值 —— 打 `未定` 而不是 `NaN`，
            // 免得读日志的人以为采样算出错了（2026-12-02 上机看到的形态）。
            if (pose == null) "未定" else String.format(Locale.US, "%.3f", floorYM),
            footprintSpreadM?.let { String.format(Locale.US, "%.3fm", it) } ?: "未量到",
            if (accepted) "受理" else "拒绝",
            reason,
        )
}

/**
 * 舱外门的**空间边界**（需求 R8）：玩家可以把门挪到哪儿，挪不过去时给什么理由。
 *
 * ## 为什么是纯函数 + 注入采样
 *
 * "能不能站"只取决于三个可测的量：到出舱点的距离、相对船头的朝向、那一片地面的
 * 高度 / 坡降 / 是不是水。这些都可以从**任意**几何来源取（地表 Stage 是
 * `TerrainStreamer` 的接触面；测试里是手写采样）。把采样做成 `(点) -> 采样` 的
 * 注入函数后，规则本身就能在 JVM 上穷举边界，不需要模拟器（`modular-decoupling.mdc` §四）。
 *
 * ## 四条边界从哪来（`plans/2026-12-01-paired-portal-completion-plan.md` U4 默认值）
 *
 * | 边界 | 值 | 依据 |
 * | --- | --- | --- |
 * | 到出舱点距离 | `1.2 – 8.0 m` | 下限 = 平台全景安全球（约 1.5 m）内侧留一步，且门框厚 0.3 m 不与胸口重叠；上限 = 8 m 之外玩家要"先走远再回头找门"，出舱流程会读不出目的地 |
 * | 相对船头朝向 | `±60°` | 超过 60° 门就摆到侧舷 / 船尾，与"舱外门在飞船正前方"（R1）冲突 |
 * | 足迹高差（坡降） | `≤ 0.15 m` | 门框是刚体：1.7 m 跨度的门槛一头悬空 / 一头埋土超过 15 cm，看起来就是浮在空中或插进地里 |
 * | 水面 | 不允许 | 水面可以走船，门没有地基（`TerrainHeightField.contactHeightM` 把水下压到海面，采样会显示 `isWater`） |
 *
 * ## 为什么坡降用"四角高差"而不是"坡度"
 *
 * 坡度（度）要先定一个基线长度，而门框的实际尺寸就是最好的基线：直接量门框足迹
 * 四角的接触面高差，判据就是"门槛能不能贴着地面"，没有换算误差。四个角 + 中心共
 * 五个采样点，与建地形块时的采样粒度同量级。
 */
object SurfaceGatePlacement {

    /** 门中心到出舱点的最小距离（米）。 */
    const val MIN_DISTANCE_M: Double = 1.2

    /** 门中心到出舱点的最大距离（米）。 */
    const val MAX_DISTANCE_M: Double = 8.0

    /** 相对船头的最大偏角（度）：超过它就摆到侧舷 / 船尾去了。 */
    const val MAX_HEADING_DEGREES: Double = 60.0

    /** 足迹四角允许的最大高差（米）。 */
    const val MAX_FOOTPRINT_SPREAD_M: Double = 0.15

    /** 足迹半宽（米）＝门框外廓宽 `1.700` 的一半。 */
    private const val FOOTPRINT_HALF_WIDTH_M: Double = PairedPortalModel.FRAME_OUTER_WIDTH_M / 2.0

    /** 足迹半深（米）＝门框厚 `0.300` 的一半。 */
    private const val FOOTPRINT_HALF_DEPTH_M: Double = PairedPortalModel.FRAME_DEPTH_M / 2.0

    /**
     * 判定"把舱外门放到这个位置"能不能成立。
     *
     * 判定顺序固定（先报最"根本"的原因）：距离 → 朝向 → 地形缺失 → 水面 → 坡降。
     * 顺序影响"多个边界同时不满足时报哪一条"，所以写死并在测试里锁住。
     *
     * @param egressPointM 出舱点（米，地表 Stage 水平坐标）
     * @param shipYawRadians 飞船偏航（弧度；`0` = 机头朝 Stage `−Z`）
     * @param distanceM 请求距离：门中心到出舱点（米）
     * @param headingDegrees 请求朝向：相对船头的偏角（度，正 = 左舷侧）
     * @param groundAt 地面采样（米 → 接触面高度 / 是否水面）；`null` = 该点没有地形数据
     */
    fun evaluate(
        egressPointM: HorizontalPoint,
        shipYawRadians: Float,
        distanceM: Double,
        headingDegrees: Double,
        groundAt: (HorizontalPoint) -> GateGroundSample?,
    ): GatePlacement {
        val nose = PairedPortalModel.noseDirection(shipYawRadians)
        val direction = rotate(nose, Math.toRadians(headingDegrees))
        val requested = egressPointM + direction * distanceM
        // 先算位姿再判：拒绝时也要能把"请求的是哪儿"打出来（排查用）
        val yaw = PairedPortalModel.frontFacingYaw(from = requested, toward = egressPointM)

        fun reject(reason: String, spreadM: Double? = null) =
            GatePlacement(
                accepted = false,
                reason = reason,
                centerM = requested,
                floorYM = Double.NaN,
                yawRadians = yaw,
                distanceM = distanceM,
                headingDegrees = headingDegrees,
                footprintSpreadM = spreadM,
            )

        if (!distanceM.isFinite() || distanceM < MIN_DISTANCE_M || distanceM > MAX_DISTANCE_M) {
            return reject(
                String.format(Locale.US, "距离 %.2fm 超出 %.1f–%.1f m", distanceM, MIN_DISTANCE_M, MAX_DISTANCE_M),
            )
        }
        if (!headingDegrees.isFinite() || kotlin.math.abs(headingDegrees) > MAX_HEADING_DEGREES) {
            return reject(
                String.format(
                    Locale.US,
                    "朝向 %+.1f° 超出 ±%.0f°（门必须留在飞船前方）",
                    headingDegrees,
                    MAX_HEADING_DEGREES,
                ),
            )
        }

        // 五个采样点：中心 + 足迹四角（沿门平面 ±半宽，沿门法线 ±半深）
        val lateral = HorizontalPoint(xM = 0.0 - direction.zM, zM = direction.xM)
        val offsets =
            listOf(
                HorizontalPoint.ORIGIN,
                lateral * FOOTPRINT_HALF_WIDTH_M + direction * FOOTPRINT_HALF_DEPTH_M,
                lateral * FOOTPRINT_HALF_WIDTH_M - direction * FOOTPRINT_HALF_DEPTH_M,
                lateral * (0.0 - FOOTPRINT_HALF_WIDTH_M) + direction * FOOTPRINT_HALF_DEPTH_M,
                lateral * (0.0 - FOOTPRINT_HALF_WIDTH_M) - direction * FOOTPRINT_HALF_DEPTH_M,
            )
        val samples =
            offsets.map { offset ->
                groundAt(requested + offset) ?: return reject("请求点周围没有地形数据（可能还在流式加载）")
            }
        if (samples.any { it.isWater }) {
            return reject("落点是水面 —— 门没有地基")
        }
        val heights = samples.map { it.contactHeightM }
        val spread = heights.max() - heights.min()
        if (spread > MAX_FOOTPRINT_SPREAD_M) {
            return reject(
                String.format(Locale.US, "足迹高差 %.3fm 超过 %.2fm（太陡）", spread, MAX_FOOTPRINT_SPREAD_M),
                spreadM = spread,
            )
        }
        return GatePlacement(
            accepted = true,
            reason = String.format(Locale.US, "距离与朝向在界内，足迹高差 %.3fm", spread),
            centerM = requested,
            floorYM = heights.first(),
            yawRadians = yaw,
            distanceM = distanceM,
            headingDegrees = headingDegrees,
            footprintSpreadM = spread,
        )
    }

    /**
     * 把水平单位向量绕 `+Y` 转 `angleRadians`：结果与 [`PairedPortalModel.noseDirection`]
     * 的 `nose(ψ + a)` **逐位一致**（正角 = 加大飞船偏航的同一方向，即**左舷**侧）。
     *
     * 用"与飞船偏航同一个手性"而不是另立一套左右号：`door place` 的朝向参数、
     * 屋里的门偏航、飞船偏航三处只要都按 `+Y` 正角算，就不需要任何一处做符号翻转
     * （本项目在符号上已经吃过 BUG-0138）。
     *
     * @param v 水平单位向量
     * @param angleRadians 旋转角（弧度；正 = 左舷，与 `+Y` 右手定则同向）
     */
    fun rotate(v: HorizontalPoint, angleRadians: Double): HorizontalPoint {
        val c = cos(angleRadians)
        val s = sin(angleRadians)
        // 代入 v = nose(ψ) = (−sinψ, −cosψ) 可验证结果 = (−sin(ψ+a), −cos(ψ+a))
        return HorizontalPoint(xM = v.xM * c + v.zM * s, zM = v.zM * c - v.xM * s)
    }
}
