package com.spacetraveler.surface.adapter

import com.spacetraveler.egress.SurfaceHandover
import com.spacetraveler.locomotion.GroundSample
import com.spacetraveler.locomotion.GroundSampler
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.HorizontalPoint
import com.spacetraveler.math.Vec3
import com.spacetraveler.surface.SurfaceFrame
import kotlin.math.acos

/**
 * **Stage 水平坐标 → 这一点的地面**（`locomotion.GroundSampler` 的地表实现）。
 *
 * ## 为什么放在适配层
 *
 * 这一层要把三样东西接起来：Stage 坐标（平台渲染系）、体固定系（地形网格的顶点系）、
 * 程序化高度场（天体方向 → 米）。三者都是各自模块的正确抽象，只有"换算"没有归属，
 * 所以放在适配层 —— `locomotion` 只拿到一个 `GroundSampler` 接口，不 import SDK、不认识天体。
 *
 * ## 换算链（与 `TerrainSurfaceRig.placeTerrainRoot` 是同一套，写错就"落点浮在空中"）
 *
 * ```
 * Stage 水平偏移 (dx, 0, dz)
 *   ──(skyToStage 的逆)──► 体固定系偏移（米）
 *   + frame.anchorPositionM ──► 天体坐标点（米，量级 1e6）
 *   ──归一化──► 方向 ──► field.contactHeightM / normalAt
 * ```
 *
 * 地形 root 的旋转就是 `skyToStage`（体固定 → Stage），位置就是锚点，所以逆变换只有两步。
 *
 * ## 误差与近似（写清楚，别以后当成 bug 查）
 *
 * 1. **切平面近似**：采样点按"锚点切平面上平移 dx/dz"取方向，没有解"球面上的落点"。
 *    8 m 的横向偏移在半径 600 km 的星体上带来约 5 cm 的高度差（`d²/2R`），
 *    在 2.5 km 的小行星上是 1.3 cm —— 都远小于地形起伏本身。
 * 2. **高度基准**：返回值是"相对锚点地面"的高度差（米），而不是 Stage 的绝对 Y。
 *    Stage Y 由调用方加锚点高度得到（见 [stageGroundYAt]）。
 * 3. **水面**：有液态水的天体上，`contactHeightM` 把水下压到海面 0 m（与降落判定同一个面），
 *    所以"能站"= 站在海面上，与 `TerrainHeightField.contactHeightM` 的口径一致。
 *
 * ## 所有权限定
 *
 * 无内部缓存、每次 `sample` 都是纯计算（高度场是位置的纯函数），可跨线程调用。
 * 唯一的可变状态是 [anchorStageM]（世界平移，[shiftStage]），**单写者**是地表世界 rig 的
 * 主线程 `update` —— 读它的一方（落点解算）都在同一线程。
 * 但**不要每帧对整条射线重算** —— 那是 5×32 次高度场求值，见 `HoloportDriver` 的瞄准缓存。
 *
 * @param handover 舱内交接单（高度场实例 / 天体 / 天球旋转）
 * @param frame 锚点系（锚点方向 + 半径 + 锚点高度）
 * @param anchorStageM 锚点在 Stage 里的位置（米）：地形 root 的 position
 */
class StageGroundSampler(
    private val handover: SurfaceHandover,
    private val frame: SurfaceFrame,
    anchorStageM: Vec3,
) : GroundSampler {

    /**
     * 锚点在 Stage 里的位置（米）：地形 root 的 position。
     *
     * **会变**：松杆对齐时整片世界平移 `Δ`（形象走到落点、玩家没动），
     * 等价于锚点在 Stage 里反向挪 `Δ` —— 见 [shiftStage]。方向 / 高度场实例不变，
     * 所以不需要重建采样器，也不会触发地形块的重生成。
     */
    private var anchorStageM: Vec3 = anchorStageM

    /** 锚点处的地面高度（Stage Y，米）：采样高度差都相对它。随 [shiftStage] 变化。 */
    val anchorGroundYM: Double get() = anchorStageM.y.toDouble()

    /** 锚点的水平位置（米）：`resetAvatar` / 世界平移的参照点。 */
    val anchorGround: HorizontalPoint
        get() = HorizontalPoint(xM = anchorStageM.x.toDouble(), zM = anchorStageM.z.toDouble())

    /**
     * 世界平移（米，Stage 三轴）：把锚点在 Stage 里挪一段。
     *
     * 用于"松杆对齐"——玩家原地不动、世界整体挪 `Δ`，所以锚点的 Stage 坐标反向挪 `Δ`。
     * **只平移不重建**：`frame`（天体的哪一片）、高度场实例都不变，
     * 地形流式调度看到的只是"视点在锚点系里动了"，与玩家自己走过去是同一条路径
     * （`design/avatar-and-locomotion.md` §2.3.3）。
     *
     * @param dxM X 平移（米，Stage）
     * @param dyM Y 平移（米，Stage；非 0 时让"新的脚下地面"回到 Stage Y = 0）
     * @param dzM Z 平移（米，Stage）
     */
    fun shiftStage(dxM: Double, dyM: Double, dzM: Double) {
        if (!dxM.isFinite() || !dyM.isFinite() || !dzM.isFinite()) return
        anchorStageM =
            Vec3(
                anchorStageM.x + dxM.toFloat(),
                anchorStageM.y + dyM.toFloat(),
                anchorStageM.z + dzM.toFloat(),
            )
    }

    /**
     * 采样一点。
     *
     * @param point 世界水平坐标（米，Stage 水平面）
     * @return 接触面高度差（相对锚点地面）、坡度（度）、是否解析到地形
     */
    override fun sample(point: HorizontalPoint): GroundSample {
        val contact = contactHeightM(point) ?: return NO_TERRAIN_SAMPLE
        val slope = slopeDegreesAt(point)
        return GroundSample(
            contactHeightM = contact,
            slopeDegrees = slope,
            hasTerrain = slope.isFinite(),
        )
    }

    /**
     * 这一点的接触面高度（米，**相对锚点地面**）；解析不出来时返回 `null`。
     *
     * @param point 世界水平坐标（米）
     */
    fun contactHeightM(point: HorizontalPoint): Double? {
        val direction = directionAt(point) ?: return null
        val contact = handover.field.contactHeightM(direction)
        return contact - handover.groundHeightM
    }

    /**
     * 这一点的地面在 **Stage** 里的 Y（米）；解析不出来时返回 `null`。
     *
     * @param point 世界水平坐标（米）
     */
    fun stageGroundYAt(point: HorizontalPoint): Double? {
        val delta = contactHeightM(point) ?: return null
        return anchorGroundYM + delta
    }

    /**
     * 这一点是不是**液态水面**（`hasLiquidWater && 地形高 < 0`）。
     *
     * 为什么不用 [contactHeightM] 判：接触面把水下**压到 `0.0`（海面）**，
     * 所以"高度恰好等于海面"与"水深 3 m"在接触面读数上完全一样。
     * 判水必须回到 [TerrainHeightField.heightM]（未压平的几何高度）。
     * 与 `TerrainHeightField.contactHeightM` 同一条 `hasLiquidWater` 前置条件。
     *
     * @param point 世界水平坐标（米）
     * @return `true` = 水面；解析不出方向时按"不是水"（缺数据不该凭空拒绝摆放）
     */
    fun isWaterAt(point: HorizontalPoint): Boolean {
        val direction = directionAt(point) ?: return false
        return isWaterAtDirection(direction)
    }

    /**
     * 方向版：[isWaterAt] 的判据本体（同一份 `hasLiquidWater` 前置条件）。
     *
     * @param direction 天体固定系单位方向
     */
    fun isWaterAtDirection(direction: DoubleVec3): Boolean =
        handover.field.hasLiquidWater && handover.field.heightM(direction) < 0.0

    /**
     * 这一点的地表坡度（度，0 = 水平）；方向退化时返回 `NaN`。
     *
     * 用高度场自带的 [com.spacetraveler.surface.TerrainHeightField.normalAt]：
     * 它按"一个足迹宽度"的差分求法线，与本模块其它坡度口径（降落判定）同源，
     * 不在这里另写一套相邻采样差分（两套差分会给出两个坡度，边界处一个能站一个不能站）。
     */
    fun slopeDegreesAt(point: HorizontalPoint): Double {        val direction = directionAt(point) ?: return Double.NaN
        val normal = handover.field.normalAt(direction, handover.surfaceRadiusM)
        val radial = direction.normalized()
        val cosine = DoubleVec3.dot(normal.normalized(), radial).coerceIn(-1.0, 1.0)
        val degrees = Math.toDegrees(acos(cosine))
        return if (degrees.isFinite()) degrees else Double.NaN
    }

    /**
     * Stage 水平点 → 天体方向（单位向量，天心为原点）；退化时返回 `null`。
     *
     * 这是本类唯一的换算入口：`Stage → 体固定系 → 天体坐标点 → 方向`。
     */
    fun directionAt(point: HorizontalPoint): DoubleVec3? {
        val dx = point.xM - anchorStageM.x
        val dz = point.zM - anchorStageM.z
        if (!dx.isFinite() || !dz.isFinite()) return null
        // 水平偏移按 Float 转四元数旋转：≤ 8 m 的偏移在 Float 下的绝对误差约 1e-6 m，
        // 方向精度由随后的 1e6 量级归一化决定，不构成精度问题（见类注释 §误差 1）。
        val stageOffset = Vec3(dx.toFloat(), 0f, dz.toFloat())
        val bodyOffset = handover.skyToStage.conjugate().rotate(stageOffset)
        val bodyPoint =
            frame.anchorPositionM +
                DoubleVec3(bodyOffset.x.toDouble(), bodyOffset.y.toDouble(), bodyOffset.z.toDouble())
        val direction = bodyPoint.normalized()
        return if (direction.length() < MIN_DIRECTION_LENGTH) null else direction
    }

    private companion object {
        /** 方向退化的判据（单位向量的模长）：低于它就是算坏了。 */
        const val MIN_DIRECTION_LENGTH = 0.5

        /** 解析不出地形时的采样：`hasTerrain = false`，坡度给 0（`GroundStandability` 只看前者）。 */
        val NO_TERRAIN_SAMPLE = GroundSample(contactHeightM = 0.0, slopeDegrees = 0.0, hasTerrain = false)
    }
}
