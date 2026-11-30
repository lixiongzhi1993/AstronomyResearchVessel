package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import kotlin.math.sqrt

/**
 * 解析高度场的**接触判定**（`landing-and-terrain.md` §7.2「不能穿地」）。
 *
 * ## 为什么是纯函数 + 双精度
 *
 * 判定要在离地 5 m 的尺度上做，而船位与行星中心都存成 AU（1 AU ≈ 1.5×10¹¹ m）。
 * 用 `Float` 表示 AU 坐标时，1 AU 处的 ULP 约 **9 km**（`Vec3` 就是 Float）——
 * 拿它算"离地 5 m"等于在噪声里找信号。所以这里一律收 `DoubleVec3`，
 * 中间不经过任何浮点投影，并且不持有 SDK 对象，可以在 JVM 单测里逐米验证。
 *
 * ## 为什么是"扫掠"而不是"单点"
 *
 * 亚光速上限 200 km/s，一帧 16 ms 走 **3.2 km**；地球地形最细特征约 2.5 km，
 * 所以**单点采样会整座山漏过去**。沿本帧位移取 [SWEEP_SAMPLES] 个点（间隔约 200 m），
 * 取最小高度 —— 这与设计文档 §7.2 的 `K=8` 是同一件事，点数取得更多是因为
 * 这里的位移跨得更快（§7.2 写的是"沿本帧位移采样"，没有固定 K）。
 *
 * ## "地面"取的是接触面，不是海床
 *
 * 全部高度都走 [TerrainHeightField.contactHeightM]：有液态水海洋的天体上，
 * `heightM < 0` 是海床，船该停的是**海面**（0 m）而不是海底（负责人 2026-11-20 口径）。
 * 所以"离地 5 m"在太平洋深海盆地 = 水面上方 5 m，不是海床上方 5 m。
 */
object SurfaceContact {

    /**
     * 一帧位移上的扫掠采样点数。
     *
     * 200 km/s × 16 ms = 3.2 km，除以 16 得 200 m —— 远小于最细地形特征（约 2.5 km），
     * 所以不会漏掉一座山脊。再少（8 点 = 400 m）在极陡地形上仍有漏采风险；
     * 再多只是线性增加高度场采样成本，收益已经饱和。
     */
    const val SWEEP_SAMPLES = 16

    /**
     * **飞行模式**的离地地板（米）：贴到这里就把船重置回这个高度，然后再继续飞。
     *
     * 100 m 是产品口径（用户 2026-11-19）：飞行模式下飞船不该贴地，
     * 5 m 那一档只属于**降落模式**（尚未实现）。取值理由：
     * - 地形起伏（振幅上限约 12 km）在 100 m 尺度上仍会踩到坡面，所以地板必须同时参考
     *   "船正下方地形"与"本帧扫掠最低点地形"，见 [holdDistanceM]；
     * - 100 m 仍在 T3（真几何地形，接管上限 100 km ⇒ 地球到顶 545 m）之内，
     *   贴地视图不会因为地板而丢掉；
     * - 与 [LANDING_HOVER_ALTITUDE_M] 分开成两个常量，是因为这是**两种模式**的两种行为，
     *   不是"同一个数的两次抄写"。
     */
    const val FLIGHT_FLOOR_ALTITUDE_M: Double = 100.0

    /**
     * **降落模式**的悬停高度（米）：固定在地面上方 5 m，且锁存后不能移动。
     *
     * 与 [SurfaceBandSpec.TOUCHDOWN_ALTITUDE_M] 同源（T4 落地带的进入门槛），
     * 避免"落地视图的门槛"与"撞停高度"两处各写一个数。
     *
     * ## 这个 5 m 是**驾驶舱地面**离地，不是飞船底部 / 起落架高度（2026-11-24 口径）
     *
     * 房间驾驶舱与飞船外形是**异空间解耦**的：房间这间"舱室"与飞船几何不共享原点、
     * 不共享体积；飞船整机按起落架**真实接地**站在地形接触面上（`ShipLandingGear.originHeightM`）。
     * 所以：
     *
     * - 5 m 只服务驾驶舱（悬停 / 舷窗俯瞰 / T4 分带）；
     * - 飞船接地点 = `TerrainHeightField.contactHeightM`；
     * - 两者**永不相减**。出现"5 m − 起落架"或"起落架 + 5"都是旧口径回潮。
     *
     * 消费者：[SurfaceContactMode.LANDING] 的地板（驾驶台「降落」按钮 / `landing start`），
     * 以及 T4 分带判定。量的是**接触面**高度（海里按海面 0 m 算，见 `TerrainHeightField.contactHeightM`）。
     */
    val LANDING_HOVER_ALTITUDE_M: Double = SurfaceBandSpec.TOUCHDOWN_ALTITUDE_M

    /**
     * 一次高度采样的结果。
     *
     * @param altitudeM 真实离地高度（米，相对**接触面** `平均球面 + contactHeightM`；
     *   负 = 已在地形 / 海面内部）。有液态水的天体上水下按海面 0 m 算，
     *   所以"海底上方 5 m"不会读成 `5 m`（那种读数会让船沉到 −1 984 m 的海床上）
     * @param directionUnit 从天体中心指向该采样点的单位方向（天体坐标系）
     */
    class Sample(
        val altitudeM: Double,
        val directionUnit: DoubleVec3,
    )

    /**
     * 求单点的真实离地高度。
     *
     * `h = |船位 − 天体中心| − (表面半径 + contactHeightM(方向))`。
     *
     * @param shipAu 船位（AU，系内局部坐标）
     * @param bodyCenterAu 天体中心（AU，同一坐标）
     * @param surfaceRadiusM 天体**平均球面**半径（米，不含地形起伏）
     * @param field 高度场（米，相对平均球面）
     * @return 采样结果；船位与中心重合（退化）时方向取零向量、高度为负无穷前的保守值
     */
    fun sample(
        shipAu: DoubleVec3,
        bodyCenterAu: DoubleVec3,
        surfaceRadiusM: Double,
        field: TerrainHeightField,
    ): Sample {
        val dx = shipAu.x - bodyCenterAu.x
        val dy = shipAu.y - bodyCenterAu.y
        val dz = shipAu.z - bodyCenterAu.z
        val distanceM = sqrt(dx * dx + dy * dy + dz * dz) * SurfaceProximity.METERS_PER_AU
        val direction =
            if (distanceM <= MIN_DIRECTION_DISTANCE_M) {
                // 退化：船正好在球心。方向取零向量，高度按"中心到平均球面"算，
                // 调用方（刷回）会把它推到 −Z 方向，与 SurfaceProximity 的退化处理一致。
                DoubleVec3.ZERO
            } else {
                DoubleVec3(dx, dy, dz).normalized()
            }
        return Sample(distanceM - surfaceRadiusM - field.contactHeightM(direction), direction)
    }

    /**
     * 沿 `fromAu → toAu` 扫掠，返回**最小**离地高度的采样。
     *
     * 起点也采样（`t = 0`），因为"上一帧就已经在地形里"（例如被别处的逻辑写进来）
     * 必须能被本帧发现；终点也采样（`t = 1`），否则最后一小段会漏。
     *
     * @param fromAu 本帧起点（AU，通常是上一帧船位）
     * @param toAu 本帧终点（AU）
     * @param bodyCenterAu 天体中心（AU）
     * @param surfaceRadiusM 平均球面半径（米）
     * @param field 高度场
     * @param samples 采样点数，至少 2（起点与终点）
     * @return 最小高度的采样；[samples] 越界时按 2 处理
     */
    @Suppress("LongParameterList")
    fun minimumAlong(
        fromAu: DoubleVec3,
        toAu: DoubleVec3,
        bodyCenterAu: DoubleVec3,
        surfaceRadiusM: Double,
        field: TerrainHeightField,
        samples: Int = SWEEP_SAMPLES,
    ): Sample {
        val count = samples.coerceAtLeast(2)
        var best = sample(fromAu, bodyCenterAu, surfaceRadiusM, field)
        for (index in 1 until count) {
            val fraction = index.toDouble() / (count - 1).toDouble()
            val probe =
                DoubleVec3(
                    fromAu.x + (toAu.x - fromAu.x) * fraction,
                    fromAu.y + (toAu.y - fromAu.y) * fraction,
                    fromAu.z + (toAu.z - fromAu.z) * fraction,
                )
            val candidate = sample(probe, bodyCenterAu, surfaceRadiusM, field)
            if (candidate.altitudeM < best.altitudeM) best = candidate
        }
        return best
    }

    /**
     * 判定"要不要把船重置回地板高度"：最小离地高度已到 [floorAltitudeM] 或更低。
     *
     * ## 为什么要留 1 mm 容差（2026-11-20 实测）
     *
     * 自动降落的收尾判据是"距悬停 ≤ [com.spacetraveler.tablet.PortholeEditorHost] 的 5 cm"，
     * 而这里用的是"≤ 地板"，两个量由**不同路径**算出来（前者用下降方的地形高度，
     * 后者用扫掠采样的地形高度）。严格比较会让"刚好停在 5 m"被判成"还没到"，
     * 于是降落模式永远不锁存（模拟器实测 `锁存=false`、`着陆=未着陆`，
     * 见 `docs/bugs/BUG-0150-auto-landing-stuck-on-mean-sphere.md`）。
     * 容差取 1 mm：5 m 悬停上是 0.02%，不影响任何产品门槛。
     *
     * @param minimumAltitudeM [minimumAlong] 的读数（米）
     * @param floorAltitudeM 该模式的地板高度（米）：飞行模式 [FLIGHT_FLOOR_ALTITUDE_M]、
     *   降落模式 [LANDING_HOVER_ALTITUDE_M]
     */
    fun reachedFloor(minimumAltitudeM: Double, floorAltitudeM: Double): Boolean {
        if (!minimumAltitudeM.isFinite()) return false
        return minimumAltitudeM <= floorAltitudeM + FLOOR_COMPARE_TOLERANCE_M
    }

    /**
     * 判定"要不要把船重置回地板高度"，并且**只在船没有爬升出去时**才刷回。
     *
     * ## 为什么不能只看 [reachedFloor]（2026-11-25 模拟器实测）
     *
     * [minimumAlong] 从**本帧起点**开始采样（`t = 0`，起点必须能发现"上一帧就已经在地形里"）。
     * 船停在地板上抬头起飞时，起点的离地高度恰好等于地板 ⇒ "最小高度 ≤ 地板"每帧成立 ⇒
     * 每帧把船按回地板高度，**这一帧的爬升被整帧撤销**。飞船于是永久钉在 100 m：
     * `route start LAND|火星|…` 从地表起飞后 180 s 内 `status` 的速度恒为 0、
     * `surface where` 的离地恒为 100.0 m，火星航点被判"航点不可达"（BUG-0194）。
     *
     * ## 两个必要条件（满足任一才刷回）
     *
     * 1. **本帧结束时已经穿到地板以下** —— 真的进了地面（下降、被地形顶起来都走这条）。
     *    "正好停在地板高度上"**不算**：否则悬停在 100 m 的船每帧都被判触地、速度被清零，
     *    抬头推杆也起不来（2026-11-25 火星复现，见 BUG-0194 形态 B）；
     * 2. **本帧确实穿到了地板以下，且结束高度没有比起点更高** —— 水平掠地时前方有山，
     *    起点与终点都在地板附近、中间却进了山里，这时必须刷回（保住扫掠的原始用途）。
     *
     * 爬升的情况被两条都排除：结束高度严格高于地板（①不成立），且结束高于起点（②不成立）。
     *
     * @param minimumAltitudeM 本帧扫掠的最小离地高度（米，[minimumAlong] 的读数）
     * @param startAltitudeM 本帧**起点**的离地高度（米，单点采样；非有限时按终点处理）
     * @param endAltitudeM 本帧**终点**的离地高度（米，单点采样）
     * @param floorAltitudeM 该模式的地板高度（米）
     * @return `true` = 要把船刷回地板高度
     */
    fun needsFloorReset(
        minimumAltitudeM: Double,
        startAltitudeM: Double,
        endAltitudeM: Double,
        floorAltitudeM: Double,
    ): Boolean {
        if (!minimumAltitudeM.isFinite() || !endAltitudeM.isFinite()) return false
        // 条件 ① 必须写成"**严格低于**地板"，不能写成 `<= 地板 + 容差`：
        // 船正好停在**地板高度上**（起飞剖面收尾、悬停）时终点也等于地板，
        // 那样每帧都判触地 ⇒ 组合根每帧 `haltForwardSpeed()` ⇒ 前进速度恒为 0，
        // 抬头推满杆也永远离不开地面（2026-11-25 火星落地后复现，BUG-0194 形态 B）。
        if (endAltitudeM < floorAltitudeM - FLOOR_COMPARE_TOLERANCE_M) return true
        val startM = if (startAltitudeM.isFinite()) startAltitudeM else endAltitudeM
        val dippedBelowFloorM = minimumAltitudeM < floorAltitudeM - FLOOR_COMPARE_TOLERANCE_M
        return dippedBelowFloorM && endAltitudeM <= startM + FLOOR_COMPARE_TOLERANCE_M
    }

    /**
     * 地板比较的容差（米）：吸收"两条路径算出同一个高度"时的末位差。
     *
     * 1 mm 是量级上"无意义但一定能盖住浮点误差"的取值：真实地形在 1 mm 尺度上
     * 既不连续也没有物理含义，所以不会把"其实还差一些"的地面误判成触地。
     */
    const val FLOOR_COMPARE_TOLERANCE_M: Double = 1e-3

    /**
     * 从"最小采样的方向"反算刷回距离：`表面半径 + 接触面高度 + 地板高度`（米）。
     *
     * ## 为什么地形高度取两个方向的**较大值**
     *
     * [Sample] 给的是**本帧扫掠路径上最低点**的方向（可能在前方几百米到几公里）。
     * 只按那个方向取地形高度，再把船沿**自己的径向**推出去，会得到
     * `地板 + (h(最低点方向) − h(船正下方))`：船正下方恰好是高山时结果是负的，
     * 于是刷回之后船仍然在地形内部 —— 这正是"落地穿模"的形态之一。
     *
     * 取两者较大值后，船正下方与扫掠最低点**两处**都保证 ≥ 地板高度。
     * 两处都用 [TerrainHeightField.contactHeightM]（海面以下按 0 m），
     * 否则从海面上方的船上刷回时会按海床算，把船一口气拽到水下。
     *
     * @param sample [minimumAlong] 的返回值
     * @param surfaceRadiusM 平均球面半径（米）
     * @param field 高度场
     * @param floorAltitudeM 地板高度（米）
     * @param shipDirectionUnit 船**当前**方向（天体坐标单位向量），用于取"正下方"的地形高度
     * @return 目标球心距（米）；方向退化时只按另一个方向算
     */
    fun holdDistanceM(
        sample: Sample,
        surfaceRadiusM: Double,
        field: TerrainHeightField,
        floorAltitudeM: Double,
        shipDirectionUnit: DoubleVec3,
    ): Double {
        val worstHeightM =
            if (sample.directionUnit.lengthSquared() < MIN_DIRECTION_DISTANCE_M) {
                Double.NEGATIVE_INFINITY
            } else {
                field.contactHeightM(sample.directionUnit)
            }
        val belowShipHeightM =
            if (shipDirectionUnit.lengthSquared() < MIN_DIRECTION_DISTANCE_M) {
                Double.NEGATIVE_INFINITY
            } else {
                field.contactHeightM(shipDirectionUnit)
            }
        val terrainHeightM =
            if (worstHeightM.isFinite() || belowShipHeightM.isFinite()) {
                maxOf(worstHeightM, belowShipHeightM)
            } else {
                // 两个方向都退化（船在球心）：退回平均球面
                0.0
            }
        return surfaceRadiusM + terrainHeightM + floorAltitudeM
    }

    /** 方向判零的下限（米）：低于它就当作"船在球心"，与 `DoubleVec3` 的归一化阈值同量级。 */
    private const val MIN_DIRECTION_DISTANCE_M = 1e-6
}
