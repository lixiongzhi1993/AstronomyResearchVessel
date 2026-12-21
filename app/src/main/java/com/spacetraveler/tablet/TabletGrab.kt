package com.spacetraveler.tablet

import com.spacetraveler.interaction.GRAB_SHELL_SLACK_M
import com.spacetraveler.interaction.GrabCatalog
import com.spacetraveler.interaction.GrabOffer
import com.spacetraveler.interaction.GrabProbe
import com.spacetraveler.interaction.GrabRotation
import com.spacetraveler.interaction.GrabShell
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3

/**
 * 平板本体的**即时抓握**（用户 2026-12-07 抓握规范：平板电脑本体全部是即时抓握部位）。
 *
 * ## 语义
 *
 * - **抓住条件**：握拳 + 手与平板实体**几何重叠**，同一帧即可（不等 3 s）。
 * - **抓住后**：平板整体跟手平移 + **跟手腕旋转**（用户 2026-12-08 补充；旋转按
 *   [GrabRotation.STEP_DEGREES] = 1° 步进量化，见 `interaction/GrabRotation`）。
 * - **松手**：平板停在当前位置与朝向（不像摇杆那样弹回；它不是弹簧件）。
 *
 * ## 为什么这个类不碰 SDK
 *
 * 它只做两件事：判断"手有没有贴到板上"，以及算出"板该挪到哪"。
 * 读 `TransformComponent` 与写位置留在组合根 —— 于是在 JVM 里能直接测抓取/跟手/松手，
 * 不需要模拟器，也不需要假手部数据源。
 *
 * ## 坐标
 *
 * 全部是 Stage 坐标（米，原点在玩家脚下、`+Y` 向上、`−Z` 为正前方）。
 * [Pose.facing] 是背板**正面**朝向（即"平板 → 玩家"），由背板四元数把局部 `+Z` 转出来。
 *
 * @param halfWidthM 板面半宽（米），默认取资产实测 0.624 m 宽的一半
 * @param halfHeightM 板面半高（米），默认取资产实测 0.432 m 高的一半
 * @param halfThicknessM 板厚的一半（米）
 * @param handRadiusM 手近似球半径（米），与座舱抓握同一口径（手掌半宽 55 mm）
 * @param graspSlackM 物体侧外扩余量（米）：见 [GRAB_SHELL_SLACK_M]（1 cm，§2.1 统一口径）
 */
class TabletGrab(
    private val halfWidthM: Float = HALF_WIDTH_M,
    private val halfHeightM: Float = HALF_HEIGHT_M,
    private val halfThicknessM: Float = HALF_THICKNESS_M,
    private val handRadiusM: Float = HAND_RADIUS_M,
    private val graspSlackM: Float = GRAB_SHELL_SLACK_M,
) {

    /** 背板当前位姿（位置 + 正面朝向，Stage 米 / 单位向量）。 */
    data class Pose(
        val positionM: Vec3,
        val facing: Vec3,
        /**
         * 背板的完整姿态（局部 → Stage）；`null` = 调用方只有朝向（单测 / 旧路径）。
         *
         * 抓握旋转必须从**完整姿态**出发：只拿 `facing` 重建会丢掉绕朝向轴的滚转，
         * 玩家拧手腕时平板会先"跳正"再转。
         */
        val rotation: FlightQuat? = null,
    )

    /**
     * 一次 [update] 的结果。
     *
     * @param holding 这一帧是否正被抓住（跟手）
     * @param started 这一帧是否**刚抓住**（调用方据此取消滑入 / 滑出动画）
     * @param positionM 抓住时背板该在的位置（米）；没抓住时 `null`（保持原位）
     * @param rotation 抓住时背板该摆的姿态（1° 步进量化后的累计量）；`null` = 本帧不改姿态
     */
    data class Step(
        val holding: Boolean,
        val started: Boolean = false,
        val positionM: Vec3? = null,
        val rotation: FlightQuat? = null,
    )

    /** 是否正被抓住。 */
    var isHolding: Boolean = false
        private set

    /** 抓住瞬间"背板中心 − 手"的偏移（米）：跟手时保持不变，物体不跳。 */
    private var offsetM: Vec3 = Vec3.ZERO

    /** 抓住瞬间的手腕姿态与背板姿态：抓握旋转按"相对起点"算，避免逐帧累积漂移。 */
    private var startHandQuat: FlightQuat? = null
    private var startPlateQuat: FlightQuat? = null

    /** 本帧待打的读数（[takeDiagnostic] 限频取走）。 */
    private var pendingDiagnostic: String? = null

    /** 限频器：握拳但没够到 / 拿不到手位置时，1 s 一条读数（BUG-0305 的可观测性）。 */
    private val probe = GrabProbe(tag = TAG_TABLET_GRAB)

    /**
     * 推进一帧。
     *
     * @param plate 本帧背板位姿（还没被本次抓握改动过的位置）
     * @param handM 本帧**掌心**位置（米）；`null` = 没有手部数据。
     *   **不要传腕关节**：腕关节在掌心后方约 4–6 cm，压在 12 mm 厚的板上时
     *   腕到板面已经有 6–7 cm，5.5 cm 的手半径判不进去 —— 这正是真机上
     *   "拳握得再紧也抓不起来"的直接原因（BUG-0304）。
     * @param handQuat 本帧**手腕**姿态（局部 → 世界）；`null` = 没有旋转数据（模拟器 / 手柄）
     * @param fistHeld 本帧是否保持握拳
     * @return 见 [Step]
     */
    /**
     * 平板这一件的房间平移。`null` = 不平移。
     *
     * 命中和跟手必须用同一个点：跟手是「板心 = 手 + 抓住时的偏移」，只改命中会在抓住那一帧把板甩开。
     */
    var handAdjust: ((String, Vec3) -> Vec3)? = null

    fun update(
        plate: Pose,
        handM: Vec3?,
        handQuat: FlightQuat? = null,
        fistHeld: Boolean,
        ownerPartId: String? = null,
    ): Step {
        latestPlate = plate
        val handM = handM?.let { raw -> handAdjust?.invoke(GrabCatalog.tablet.id, raw) ?: raw }
        if (!fistHeld) {
            isHolding = false
            lastGapM = Float.NaN
            lastShell = null
            pendingDiagnostic = null
            startHandQuat = null
            startPlateQuat = null
            probe.reset()
            return Step(holding = false)
        }
        if (handM == null) {
            // 握拳成立但拿不到掌心：旧实现这里直接早退、一行不打，于是"关节缺数据"
            // 与"手离得远"在日志上完全一样（BUG-0305 的另一半盲区）。
            isHolding = false
            lastGapM = Float.NaN
            pendingDiagnostic = GrabProbe.noHandLine(targetLabel = "平板", frameCount = 0)
            return Step(holding = false)
        }
        if (isHolding) {
            // 抓住期间壳跟着板一起更新：可视化层与"松手后仍在手上的体积"必须是同一份
            lastShell = shellOf(plate)
            val targetPosition = handM + offsetM
            val startRoot = startPlateQuat
            val targetRotation =
                if (startRoot == null) {
                    null
                } else {
                    GrabRotation.following(startRoot, startHandQuat, handQuat)
                }
            return Step(holding = true, positionM = targetPosition, rotation = targetRotation)
        }
        val shell = shellOf(plate)
        lastShell = shell
        val gap = shell?.gapM(handM) ?: Float.MAX_VALUE
        lastGapM = gap
        if (gap <= reachM) {
            // 单手一件（BUG-0329）：别的模块已经在拿着东西时，本帧只许"看"，不许"起抓"。
            // 已经抓着的情况在上面的 `isHolding` 分支里早退了，这里一定是"起抓"。
            if (ownerPartId != null) return Step(holding = false)
            offsetM = plate.positionM - handM
            startHandQuat = handQuat
            startPlateQuat = plate.rotation
            isHolding = true
            pendingDiagnostic = null
            probe.reset()
            return Step(holding = true, started = true, positionM = plate.positionM)
        }
        // 握拳了但没够到：留一条"手在哪、差多少"的证据。上限 [FAR_FIST_RANGE_M] 只是为了
        // 挡住"在房间另一头握拳"的噪音，不是为了猜——1 s 一条，真机复现时一定看得到。
        // 而真机每次复现都要占用头显（BUG-0304 第一次就是靠这条定位到腕 vs 掌心）。
        pendingDiagnostic =
            if (gap <= FAR_FIST_RANGE_M) {
                GrabProbe.missLine(
                    handM = handM,
                    targetLabel = "平板",
                    gapM = gap,
                    reachM = reachM,
                )
            } else {
                null
            }
        return Step(holding = false)
    }

    /**
     * 取走一条**限频**的诊断读数（每 [GrabProbe.DEFAULT_INTERVAL_SECONDS] 最多一条）。
     *
     * 限频放在这里而不是调用点：调用点每帧都跑，多一个时间戳字段就是组合根多背一份状态。
     *
     * @param nowSeconds 单调时钟（秒）
     * @return 本帧要打的一行（已带 `TABLET-GRAB:` 前缀）；`null` = 没有读数或还没到间隔
     */
    fun takeDiagnostic(nowSeconds: Double): String? {
        val text = pendingDiagnostic ?: return null
        return probe.take(nowSeconds) { text }
    }

    /** 这一帧手到板面的距离（米，0 = 已经贴住）；`NaN` = 没有握拳 / 没有手。 */
    var lastGapM: Float = Float.NaN
        private set

    /**
     * 本帧判定真正用过的壳（与 [surfaceGapM] 同一份几何）；`null` = 本帧没判。
     *
     * 可视化层（`grab volume on`）只读它：重算一遍会让"画的"与"判的"分成两条实现。
     */
    private var lastShell: GrabShell.Box? = null

    // 没有握拳时也保留板位，供舱内其他物体按需取碰撞盒。
    private var latestPlate: Pose? = null
    internal fun stationaryShell(): GrabShell.Box? = if (isHolding) null else latestPlate?.let(::shellOf)

    /**
     * 影子仲裁候选（`docs/design/interaction-arbitration.md` §8 P0）。
     *
     * 只读本帧已经算过的 [lastGapM]，**不推进任何状态**；没握拳 / 没手时为 `null`。
     * 平板自己的"够得到"判据就是 [reachM]（9.5 cm 吸附带），不与别的模块统一。
     */
    fun snapshotOffer(): GrabOffer? {
        val gap = lastGapM
        if (gap.isNaN()) return null
        return GrabOffer(
            partId = GrabCatalog.tablet.id,
            moduleId = MODULE_ID,
            gapM = gap,
            insideReach = gap <= reachM,
        )
    }

    /** 当前蓄力 / 抓住的部位 id（`null` = 手上没东西）；影子仲裁用。 */
    fun activePartId(): String? = if (isHolding) GrabCatalog.tablet.id else null

    /**
     * 本帧判定真正用过的壳（`grab volume on` 的可视化层只读）。
     *
     * @param partId 部位 id；只认 `tablet`
     */
    fun debugShells(partId: String?): List<GrabShell> =
        if (partId == GrabCatalog.tablet.id) listOfNotNull(lastShell) else emptyList()

    /** 手与板面（有厚度的长方体）是否重叠：手掌球心到壳体距离 ≤ 手半径 + 物体侧 1 cm。 */
    fun overlaps(plate: Pose, handM: Vec3): Boolean = surfaceGapM(plate, handM) <= reachM

    /**
     * 平板**实物的近似壳**（§2.1）：薄长方体，半尺寸 (半宽, 半高, 半厚)。
     *
     * ## 轴怎么取
     *
     * `forward` 用背板正面朝向（权威），`right` 优先从完整姿态 [Pose.rotation] 的局部 `+X`
     * 投到与 `forward` 垂直的平面上得到 —— 这样玩家**拧过手腕**（绕正面轴滚转）之后，
     * 壳的长边仍跟着平板走；只按世界 `+Y` 构造会把壳留在"水平"姿态，
     * 板竖着拿时"看得见的边角抓不到、空气里反而抓得到"。
     *
     * `rotation` 为空（单测 / 旧路径）或退化时退回 `cross(UP, forward)`：至少方向正确，只是不含滚转。
     *
     * 外扩 1 cm 不在这里做：那由 [GrabShell.touches] 统一加（物体侧只加一次，§4.4）。
     *
     * @param plate 背板当前位姿
     * @return 薄盒壳；朝向退化时返回 `null`（判不出就不抓）
     */
    fun shellOf(plate: Pose): GrabShell.Box? {
        val forwardCandidate = plate.facing
        if (forwardCandidate.lengthSquared() < MIN_AXIS_LENGTH_SQUARED) return null
        val forward = forwardCandidate.normalized()
        val fromRotation = plate.rotation?.rotate(Vec3(1f, 0f, 0f))
        val right =
            if (fromRotation != null && fromRotation.lengthSquared() >= MIN_AXIS_LENGTH_SQUARED) {
                // 去掉沿 forward 的分量后归一，保证与 forward 正交
                val orthogonal = fromRotation - forward * Vec3.dot(fromRotation, forward)
                if (orthogonal.lengthSquared() >= MIN_AXIS_LENGTH_SQUARED) {
                    orthogonal.normalized()
                } else {
                    Vec3.cross(Vec3.UP, forward).normalized()
                }
            } else {
                Vec3.cross(Vec3.UP, forward).normalized()
            }
        if (right.lengthSquared() < MIN_AXIS_LENGTH_SQUARED) return null
        val up = Vec3.cross(forward, right).normalized()
        return GrabShell.Box(
            centerM = plate.positionM,
            rightAxis = right,
            upAxis = up,
            forwardAxis = forward,
            halfExtentsM = Vec3(halfWidthM, halfHeightM, halfThicknessM),
        )
    }

    /**
     * 掌心到板面长方体的**最短距离**（米，0 = 已经贴住或穿进去）。
     *
     * 判据 = [shellOf] 的薄盒到掌心的距离，正反两面 + 四边一视同仁
     * （§2.1：旧实现只认"正面那一片"，真机实测背面抓不到）。
     *
     * @return 距离（米）；朝向退化时返回 [Float.MAX_VALUE]（判不出就不抓）
     */
    fun surfaceGapM(plate: Pose, handM: Vec3): Float =
        shellOf(plate)?.gapM(handM) ?: Float.MAX_VALUE

    /** 抓握生效的判定距离（米）：手半径 + 物体侧 1 cm 外扩（§2.1 统一口径）。 */
    private val reachM: Float
        get() = handRadiusM + graspSlackM

    /** 放过这次抓握（例如平板被收起 / 场景重建）：只清状态，不动任何实体。 */
    fun cancel() {
        latestPlate = null
        isHolding = false
        offsetM = Vec3.ZERO
        startHandQuat = null
        startPlateQuat = null
        lastGapM = Float.NaN
        pendingDiagnostic = null
    }

    companion object {
        /** 板面半宽（米）：`SETTINGS_TABLET_WIDTH_DP` 760 dp × 0.8 mm = 0.608 m，取资产 0.624 m 外接盒的一半。 */
        const val HALF_WIDTH_M: Float = 0.312f

        /** 板面半高（米）：0.432 m 高的一半。 */
        const val HALF_HEIGHT_M: Float = 0.216f

        /** 板厚的一半（米）：机身 12 mm。 */
        const val HALF_THICKNESS_M: Float = 0.006f

        /**
         * 手近似球半径（米）：成人手掌半宽。
         *
         * 与 `cockpit/GrabAim.HAND_RADIUS_M` 同一个口径 —— 两处都是"伸手抓握"，
         * 判据必须一样，否则同一只手在平板边 6 cm 抓得到、在摇杆边抓不到。
         */
        const val HAND_RADIUS_M: Float = 0.055f

        /**
         * 握拳读数的**距离上限**（米）：2.5 m。
         *
         * 只用来挡住"在房间另一头随手握拳"的噪音，不参与抓握判定
         * （判定仍是 [reachM] = 9.5 cm）。留这么宽是因为 BUG-0305 的取证需要看到
         * "手到底在哪"：如果玩家真的在 2 m 外握拳，那条读数正是判"没伸手"的证据。
         */
        private const val FAR_FIST_RANGE_M: Float = 2.5f

        /** 判"朝向退化"的阈值（模长平方，无单位）：四元数读回零值时挡住 NaN。 */
        private const val MIN_AXIS_LENGTH_SQUARED: Float = 1e-6f

        /** 日志标签前缀（`GrabProbe` 拼在读数最前面）。 */
        private const val TAG_TABLET_GRAB: String = "TABLET-GRAB"

        /** 仲裁候选的模块标识（影子探针按它分组，不参与排序）。 */
        private const val MODULE_ID: String = "tablet"
    }
}
