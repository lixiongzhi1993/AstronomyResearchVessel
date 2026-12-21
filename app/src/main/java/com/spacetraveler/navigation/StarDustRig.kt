package com.spacetraveler.navigation

import com.spacetraveler.flight.FlightDynamics
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.math.closeTo
import com.spacetraveler.math.Vec3
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 一扇窗的尘埃坐标系（Stage 坐标）。
 *
 * P1 之后：[rotation] **不再**参与速度场与残余转动的计算，只用于：
 * 1. 日志把 Stage 流向投影成窗局部（`流向·窗外`）；
 * 2. 构造孔径视锥（`rightAxis` / `upAxis` / 半尺寸，含**倾斜吸附**的任意朝向）。
 *
 * @property windowId 该窗的稳定标识（= 舷窗 `windowId`）。**逐窗状态按它对齐，不按下标**
 * （BUG-0053：删一扇窗 / 把窗挪到另一面墙都会让列表下标整体移位）
 * @property centerStageM 窗心（米，Stage）
 * @property rightAxis 局部 `+X` 在 Stage 里的方向（单位向量）
 * @property upAxis 局部 `+Y` 在 Stage 里的方向（单位向量）
 * @property outwardAxis **窗外**方向（Stage，单位向量）= −墙法线
 * @property rotation 窗面局部 → Stage（仅日志 / 调试；算方向时不用）
 * @property apertureHalfWidthM 孔径沿 [rightAxis] 的半宽（米）；**窗口的开口尺寸**，不是墙的尺寸
 * @property apertureHalfHeightM 孔径沿 [upAxis] 的半高（米）
 */
data class StarDustWindowFrame(
    val windowId: Long,
    val centerStageM: Vec3,
    val rightAxis: Vec3,
    val upAxis: Vec3,
    val outwardAxis: Vec3,
    val rotation: FlightQuat,
    val apertureHalfWidthM: Float,
    val apertureHalfHeightM: Float,
)

/**
 * 多窗星尘驱动器（P1）：**一份** Stage 场 + 每窗裁剪烘网格。
 *
 * ## 运动权威
 *
 * 先用飞船位姿算 `v_stage = Δ·v_body`、`ω_stage = Δ·ω_body`，再取宇宙反向相对场
 * `−(v + ω × p)`；窗只裁剪 / 烘网格，不参与方向。
 *
 * ## 一帧的固定顺序（硬约束，BUG-0032 #2）
 *
 * ```
 * advance(...)        // 只推进粒子与逐窗时钟
 * takeBake()          // 至多一扇窗：清零该窗时钟 + 按当前粒子位置重烘
 * streaksOf(...)       // 新窗补建（可选）
 * framesNow()         // 按"烘完之后"的时钟算残余刚体
 * applyDustField(...) // 摆实体
 * ```
 *
 * 反过来（先算残余再烘）会让重烘那一帧多叠一次残余：实测平移 0.90 m / 转动 5.7°，
 * 下一帧掉回 0.15 m / 0.7° ⇒ 每扇窗每 6 帧整层跳一下（用户描述的"一顿一顿"）。
 *
 * ## 网格何时必须重建
 *
 * | 时机 | 原因 |
 * | --- | --- |
 * | 舷窗**吸附**到墙（含倾斜） | 窗心 / 窗外法线变了，孔径视锥与可见集变了 |
 * | 窗被**缩放 / 改形** | 孔径半尺寸变了 ⇒ 立体角与条数预算一起变 |
 * | **眼睛**移动超过 1 cm | 孔径视锥是"眼→孔"张开的，眼一挪可见集就变 |
 * | 玩家改了飞船↔房间相对位姿 `Δ` | 窗相对船的前后左右变了，按旧 `Δ` 烘的拖尾方向过期 |
 * | 常规轮转（每帧一扇，见 [takeBake]） | 粒子在动，几何要跟上 |
 *
 * `Δ` / 窗位姿变化会 [markAllWindowsDirty]：即使完全静止也排队重烘
 * （不受活动度门限挡住）。
 *
 * ## 逐窗残余时钟
 *
 * 粒子只有一份，但每扇窗的网格独立重烘。若共用一个残余计时，烘 A 会把 B/C 的
 * 补间清掉 → 没轮到的窗会跳一下。所以 [secondsSinceBake] 按窗累计。
 *
 * @param seed 世界场随机种子
 */
class StarDustRig(seed: Long = DEFAULT_SEED) {

    private val world = StarDustField(seed = seed)

    private var trackedWindowCount = 0

    /**
     * 上一帧参与跟踪的窗 id（顺序与各逐窗数组一致）。
     *
     * 逐窗数组仍然按下标存放（烘焙是热路径，不想引入 map 查询），
     * 但"哪一扇对应哪个下标"由这个列表担保：窗集合一变就按 id 重排一次。
     */
    private var trackedWindowIds: List<Long> = emptyList()
    private var bakeCursor = 0
    private var lastWindows: List<StarDustWindowFrame> = emptyList()
    private var lastAnchorStageM: Vec3 = Vec3.ZERO

    /**
     * 上一帧的孔径视锥（每窗一份）。
     *
     * 只在本帧 [advance] 里算一次：立体角要拆三角形求和，但**每帧每窗一次**是常数级开销，
     * 重烘时才拿它做裁剪，不在烘焙内层重复算。
     */
    private var lastApertures: List<StarDustAperture> = emptyList()

    /** 上一帧的眼睛位置（米，Stage）；孔径随眼动，眼一挪就要重算裁剪。 */
    private var lastEyeStageM: Vec3 = Vec3.ZERO

    /** 上一帧的 `Δ`；变化 ⇒ 全部窗网格过期。 */
    private var lastShipFrame: FlightQuat? = null

    /** 距该窗上次重烘的秒数；与 [trackedWindowIds] 下标对齐。 */
    private var secondsSinceBake = FloatArray(0)

    /**
     * 该窗是否被标脏（`Δ` / 窗位姿变化 / 新建）。
     * 脏窗即使 `activity≈0` 也要重烘——否则转完锚点还停着旧拖尾方向。
     */
    private var bakeForced = BooleanArray(0)

    /**
     * 该窗是否处于**休眠档**（视锥 + R 度外，见 `ADR-0017`）。
     *
     * 休眠窗不参与 40 Hz 轮转重烘：它的 Portal 已关，烘出来的几何看不见，
     * 却要付一次 `replaceWithMeshModel`（均值 2.74 ms、最坏 12 ms）。
     * 唤醒时（`false` 的那一帧）立刻标脏，保证"转回来就有几何"。
     */
    private var dormantWindows = BooleanArray(0)

    /**
     * 该窗是否处于**外周档**（B 档：注视区外、视锥 + R 度内，见 `ADR-0017`）。
     *
     * 外周窗的 Portal 仍然开着，但重烘间隔从 [STAR_DUST_SNAPSHOT_INTERVAL_SECONDS]（40 Hz 上限）
     * 放宽到 [STAR_DUST_PERIPHERAL_INTERVAL_SECONDS]（10 Hz）。收益不只是省那几次
     * `replaceWithMeshModel`：每帧最多烘一扇，B 档窗少来抢，注视中的 A 档窗就能烘得更勤
     * （只有一扇 A 档窗时可达 40 Hz，条纹明显更顺）。
     */
    private var peripheralWindows = BooleanArray(0)

    var bakeCount: Long = 0L
        private set

    /**
     * 逐窗重烘次数（下标 = `starDustWindowFrames` 的顺序）。
     *
     * 用来验证档位是否真的降了频：两次读数相隔 N 秒，`Δ次数 / N` 就是该窗的重烘 Hz。
     * 这不是"性能指标"，是**行为判据** —— 没有它就只能靠肉眼看条纹顺不顺。
     *
     * 数值按 [trackedWindowIds] 对齐：窗被删掉 / 换墙时跟着那扇窗走，不留在原下标上
     * （否则遥测会把 A 窗的烘焙次数报成 B 窗的，见 BUG-0053）。
     */
    private var bakeCountsByWindow = LongArray(0)

    /** 某扇窗累计重烘次数（调试读数用；下标越界返回 0）。 */
    fun bakeCountOf(index: Int): Long = bakeCountsByWindow.getOrElse(index) { 0L }

    val windowCount: Int
        get() = trackedWindowCount

    /**
     * 推进一帧（**不**返回摆位状态）。
     *
     * 摆位状态必须在 [takeBake] **之后**用 [framesNow] 取 —— 见 [framesNow] 的说明。
     *
     * @param velocityBodyKmPerSecond 飞船速度（真实 km/s，船体）
     * @param angularBodyRadPerSecond 飞船角速度（rad/s，船体）
     * @param shipFrame `Δ`：船体 → Stage
     * @param eyeStageM 眼睛（米，Stage）
     * @param anchorStageM 锚点 = 回转中心（米，Stage）
     * @param windows 逐窗坐标系（只要 center / outward；可倾斜）
     * @param tier 速度档位（决定光条长度档）
     * @param shear 是否处于疾驰档（光条改走疾驰档长度表，见 `WarpShearVision`）
     * @param dormantWindowFlags 逐窗休眠标记（顺序与 [windows] 一致）；休眠窗不轮转重烘
     * @param peripheralWindowFlags 逐窗外周标记（顺序同上）；外周窗把重烘间隔放宽到 10 Hz
     */
    fun advance(
        deltaSeconds: Float,
        velocityBodyKmPerSecond: Vec3,
        angularBodyRadPerSecond: Vec3,
        shipFrame: FlightQuat,
        eyeStageM: Vec3,
        anchorStageM: Vec3,
        windows: List<StarDustWindowFrame>,
        tier: ThrottleTier = ThrottleTier.SUBLIGHT,
        shear: Boolean = false,
        dormantWindowFlags: List<Boolean> = emptyList(),
        peripheralWindowFlags: List<Boolean> = emptyList(),
        stretchLevel: Float? = null,
    ) {
        val poseChanged = windowsPoseChanged(windows, eyeStageM)
        syncWindowTracking(windows)
        applyDormantWindowFlags(dormantWindowFlags)
        applyPeripheralWindowFlags(peripheralWindowFlags)
        if (poseChanged) markAllWindowsDirty()
        val previousShip = lastShipFrame
        if (previousShip == null || !shipFrame.closeTo(previousShip, SHIP_FRAME_CHANGE_TOLERANCE)) {
            markAllWindowsDirty()
        }
        lastShipFrame = shipFrame
        lastWindows = windows
        lastAnchorStageM = anchorStageM
        lastEyeStageM = eyeStageM

        val velocityStage = shipFrame.rotate(velocityBodyKmPerSecond)
        val angularStage = shipFrame.rotate(angularBodyRadPerSecond)
        // 孔径随眼睛动：走两步窗在视野里占的角就变了，条数预算跟着变
        val apertures = windows.map { window -> starDustApertureOf(window, eyeStageM) }
        lastApertures = apertures
        world.advance(
            deltaSeconds = deltaSeconds,
            velocityStageKmPerSecond = velocityStage,
            angularStageRadPerSecond = angularStage,
            eyeStageM = eyeStageM,
            anchorStageM = anchorStageM,
            apertures = apertures,
            tier = tier,
            shear = shear,
            stretchLevel = stretchLevel,
        )

        if (deltaSeconds > 0f && deltaSeconds.isFinite()) {
            // 逐窗时钟必须与粒子积分用**同一个**截断步长。
            //
            // `StarDustField.advance` 内部把步长截到 `FlightDynamics.MAX_STEP_SECONDS`
            // （0.1 s），而残余补间表达的是"几何烘好之后粒子该走多远"。
            // 用完整帧间隔累加会让掉帧时的残移按真实时间线性膨胀：
            // 1 fps 时残移按 9 m 算，粒子实际只走了 0.9 m ⇒ 补间与几何错位，
            // 更快把整束推出孔径（BUG-0055 复现 #2 的根因 F）。
            val stepSeconds = min(deltaSeconds, FlightDynamics.MAX_STEP_SECONDS)
            for (index in secondsSinceBake.indices) {
                secondsSinceBake[index] += stepSeconds
            }
        }
    }

    /**
     * 本帧梭形透镜的船头方向（Stage，单位向量）；不做透镜时为零向量。
     *
     * 组合根用它给红移遮罩定朝向（见 `WarpRedshiftCurtain`）：遮罩与光束必须贴在
     * 同一颗梭形上，所以只允许有这一个来源。
     */
    fun lensForwardStage(): Vec3 = world.lensForwardStage()

    /**
     * 逐窗摆位状态：自**该窗上次重烘**以来的残余刚体运动。
     *
     * ## 为什么必须放在 `takeBake` 之后调用
     *
     * `takeBake` 会把该窗的残余计时清零，并把粒子**当前**位置烘进几何。
     * 如果先算残余、再烘，那么烘完那一帧的实体还会额外叠上"上一段残余"
     * —— 平移 0.9 m / 转动 5.7°（实测），下一帧又掉回 0.15 m / 0.7°。
     * 视觉上就是每 6 帧整层星尘往前跳一下再弹回，即"一顿一顿 / 分批刷新"。
     *
     * 调用约定：`advance(...)` → `takeBake()` → 本函数 → `applyDustField`。
     */
    fun framesNow(): List<StarDustFrame> {
        val intensity = world.intensity
        val flowStage = world.flowDirectionStage
        val velocityField = world.velocityStageField()
        val angularField = world.angularStageField()
        val angularSpeed = world.angularSpeedRadPerSecond
        val frames = ArrayList<StarDustFrame>(lastWindows.size)
        lastWindows.forEachIndexed { index, window ->
            val elapsed = secondsSinceBake.getOrElse(index) { 0f }
            val residualRotation = residualRotationStage(angularField, angularSpeed, elapsed)
            val rawTravel = residualTravelRawStage(velocityField, angularField, window, elapsed)
            frames +=
                StarDustFrame(
                    flowDirectionLocal = window.rotation.conjugate().rotate(flowStage),
                    residualRotation = residualRotation,
                    residualTravelM = clampResidualTravelToAperture(window, rawTravel),
                    intensity = intensity,
                )
        }
        return frames
    }

    /**
     * 原始残余平移（Stage，米）：`(v + ω × offset) × −Δt`。
     *
     * @param velocityField 飞船线速度场（Stage，m/s，已在 [advance] 里取反成宇宙相对量）
     * @param angularField 飞船角速度（Stage，rad/s）
     * @param window 目标窗（用它的窗心算力臂）
     * @param elapsedSeconds 该窗自上次重烘以来的秒数
     * @return 未限幅的残余位移（Stage，米）
     */
    private fun residualTravelRawStage(
        velocityField: Vec3,
        angularField: Vec3,
        window: StarDustWindowFrame,
        elapsedSeconds: Float,
    ): Vec3 {
        if (elapsedSeconds <= 0f) return Vec3.ZERO
        val offset = window.centerStageM - lastAnchorStageM
        return (velocityField + Vec3.cross(angularField, offset)) * -elapsedSeconds
    }

    /**
     * 残余平移的"孔径压力"：窗面内两个方向的位移各占孔径预算的比例，取大者。
     *
     * `1.0` = 位移刚好等于预算（[APERTURE_RESIDUAL_BUDGET_FACTOR] × 孔径半尺寸），
     * 再大就会把整块几何推出开口。用于 [pickApertureOvertravelWindow] 的排队。
     *
     * @param window 目标窗（用它的孔径半尺寸做预算）
     * @param residualStageM 未限幅的残余位移（Stage，米）
     * @return 压力值；孔径退化（半尺寸 ≤ 0）时返回 0（不参与优先重烘）
     */
    private fun apertureResidualPressure(window: StarDustWindowFrame, residualStageM: Vec3): Float {
        val local = window.rotation.conjugate().rotate(residualStageM)
        val budgetRight = window.apertureHalfWidthM * APERTURE_RESIDUAL_BUDGET_FACTOR
        val budgetUp = window.apertureHalfHeightM * APERTURE_RESIDUAL_BUDGET_FACTOR
        if (budgetRight <= APERTURE_MIN_HALF_EXTENT_M || budgetUp <= APERTURE_MIN_HALF_EXTENT_M) {
            return 0f
        }
        return max(abs(local.x) / budgetRight, abs(local.y) / budgetUp)
    }

    /**
     * 把残余平移限幅到孔径预算以内（BUG-0055 的 A 方案，**兜底层**）。
     *
     * 正常帧节奏下这里从不生效：A 档残余约 0.22 m、外周档约 0.89 m，都在预算以内
     * （见 [APERTURE_RESIDUAL_BUDGET_FACTOR]）；[pickApertureOvertravelWindow]
     * 也会在它顶到预算之前就把窗重烘掉。只有节奏被压到每秒个位数帧
     * （模拟器 1 fps、真机掉帧）时，位移才会攒到米级 ——
     * 这时**按比例缩小整个残余向量**，让几何至少留在开口里：
     * 视觉上星尘流速变慢（迟滞），但不会整块消失。
     *
     * ## 硬上限对**所有方向**生效（复现 #2 根因 G）
     *
     * 旧实现在 `pressure <= 1` 时直接早退，把 [RESIDUAL_HARD_CEILING_M] 一起跳过了。
     * 纯轴向流（前风挡迎面流、后窗）在窗面内两个分量为 0 ⇒ `pressure ≈ 0`，
     * 于是残移可以无限增长：实测后窗休眠期间累计到 **544 m**，
     * 若唤醒那一帧 `takeBake` 先烘了别的窗，这一帧实体就会被摆到几百米外 ⇒ 整窗空。
     * 所以先缩放、再无条件套硬上限。
     *
     * @param window 目标窗（用它的孔径半尺寸做预算）
     * @param residualStageM 未限幅的残余位移（Stage，米）
     * @return 限幅后的残余位移（Stage，米）；方向与 [residualStageM] 相同
     */
    private fun clampResidualTravelToAperture(
        window: StarDustWindowFrame,
        residualStageM: Vec3,
    ): Vec3 {
        val pressure = apertureResidualPressure(window, residualStageM)
        val scaled = if (pressure > 1f) residualStageM * (1f / pressure) else residualStageM
        val length = scaled.length()
        return if (length > RESIDUAL_HARD_CEILING_M) {
            scaled * (RESIDUAL_HARD_CEILING_M / length)
        } else {
            scaled
        }
    }

    /**
     * 调试：解释"这一帧为什么没烘 / 烘了谁"。
     *
     * 只读，不改任何状态。逐窗给出时钟、档位、脏标记与当前活动度 ——
     * 星尘"看不见"时，第一件事就是要能读出"几何多久没重烘了"（残余位移随它线性增长）。
     *
     * @return 形如 `活动度=1.000 计数=25 游标=2 [0:0.017外周] [1:2.000休眠] ...` 的一行文本
     */
    fun bakeDiagnostics(): String {
        if (lastWindows.isEmpty()) return "无窗"
        val builder = StringBuilder()
        builder.append("活动度=").append(formatTenths(world.activity))
        builder.append(" 计数=").append(bakeCount)
        builder.append(" 游标=").append(bakeCursor)
        for (index in lastWindows.indices) {
            builder.append(" [").append(index).append(':')
            builder.append(formatTenths(secondsSinceBake.getOrElse(index) { 0f }))
            if (dormantWindows.getOrElse(index) { false }) builder.append("休眠")
            if (peripheralWindows.getOrElse(index) { false }) builder.append("外周")
            if (bakeForced.getOrElse(index) { false }) builder.append("脏")
            builder.append(']')
        }
        return builder.toString()
    }

    /** 取一扇该重烘的窗（每帧最多一扇）。
     *
     * 选窗顺序（BUG-0055）：
     * 1. [bakeForced] 脏窗（`Δ` / 窗位姿变了，按旧参数烘的几何方向已过期），不受活动度门限限制；
     * 2. **残余位移已经顶到孔径上限的窗**（[pickApertureOvertravelWindow]）—— 不烘这扇，
     *    它的几何就会被补间整块推出窗口，画面里"一条都没有"；
     * 3. 常规轮转（`due` 按档位间隔）。
     *
     * 不论走哪条，**每帧仍然只烘一扇**（顶点预算约束）。
     *
     * @return `窗口下标 to 光条`；无需重烘时为 `null`
     */
    fun takeBake(allowRoutine: Boolean = true): Pair<Int, List<StarDustStreak>>? {
        if (trackedWindowCount == 0 || lastWindows.isEmpty()) return null
        pickForcedWindow()?.let { index -> return bakeWindowAt(index) }
        pickApertureOvertravelWindow()?.let { index -> return bakeWindowAt(index) }
        if (!allowRoutine) return null
        for (step in 0 until trackedWindowCount) {
            val index = (bakeCursor + step) % trackedWindowCount
            // 休眠窗（Portal 已关）一律不烘：不清时钟、不清脏标记 ——
            // 时钟继续走，唤醒时 `due` 自然为真；脏标记留给 `applyDormantWindowFlags` 用
            if (dormantWindows.getOrElse(index) { false }) continue
            val intervalSeconds =
                if (peripheralWindows.getOrElse(index) { false }) {
                    STAR_DUST_PERIPHERAL_INTERVAL_SECONDS
                } else {
                    STAR_DUST_SNAPSHOT_INTERVAL_SECONDS
                }
            val due = secondsSinceBake.getOrElse(index) { 0f } >= intervalSeconds
            if (!due) continue
            if (world.activity < ACTIVITY_DEADBAND_FOR_BAKE) continue
            return bakeWindowAt(index)
        }
        return null
    }

    /**
     * 真正烘一扇窗：清时钟、清脏标记、推进轮转游标、累计计数。
     *
     * @param index 窗口下标（已由调用方确认为非休眠）
     * @return `窗口下标 to 光条`
     */
    private fun bakeWindowAt(index: Int): Pair<Int, List<StarDustStreak>> {
        bakeCursor = (index + 1) % trackedWindowCount
        if (index in secondsSinceBake.indices) secondsSinceBake[index] = 0f
        if (index in bakeForced.indices) bakeForced[index] = false
        bakeCount++
        if (index in bakeCountsByWindow.indices) bakeCountsByWindow[index]++
        return index to world.bakeForWindow(aperture = apertureAt(index), anchorStageM = lastAnchorStageM)
    }

    /**
     * 挑一扇**残余位移已经顶到孔径上限**的窗（BUG-0055 的 B 方案）。
     *
     * 残余位移随时间线性增长（`|v|·Δt`）。帧节奏正常时 Δt 只有几十毫秒、位移几厘米，
     * 远小于孔径；一旦节奏掉到每秒 1 帧，2 s 的空档就攒出 18 m 的位移 ——
     * 整块几何被平移出 0.3 m 的开口，画面里一条光条都看不到（BUG-0055 实测）。
     *
     * 所以在**常规间隔到期之前**也允许重烘：只要某窗的残余已经会把几何推出孔径，
     * 这一帧就优先烘它。多个窗同时顶到时取压力最大的那扇；
     * 刚烘过的窗压力为 0，所以下一帧自然会轮到别人（无需额外的公平计数器）。
     *
     * @return 需要优先重烘的窗口下标；都不顶到孔径时为 `null`
     */
    private fun pickApertureOvertravelWindow(): Int? {
        if (lastWindows.isEmpty()) return null
        val velocityField = world.velocityStageField()
        val angularField = world.angularStageField()
        var bestIndex = -1
        var bestPressure = APERTURE_REBAKE_PRESSURE
        lastWindows.forEachIndexed { index, window ->
            if (dormantWindows.getOrElse(index) { false }) return@forEachIndexed
            val elapsed = secondsSinceBake.getOrElse(index) { 0f }
            if (elapsed <= 0f) return@forEachIndexed
            val raw = residualTravelRawStage(velocityField, angularField, window, elapsed)
            val pressure = apertureResidualPressure(window, raw)
            if (pressure > bestPressure) {
                bestPressure = pressure
                bestIndex = index
            }
        }
        return if (bestIndex >= 0) bestIndex else null
    }

    /**
     * 挑一扇被 [markAllWindowsDirty] 标脏的窗（含静止时也要烘的 `Δ` 变化）。
     *
     * @return 脏窗口下标；没有脏窗时为 `null`
     */
    private fun pickForcedWindow(): Int? {
        for (step in 0 until trackedWindowCount) {
            val index = (bakeCursor + step) % trackedWindowCount
            if (dormantWindows.getOrElse(index) { false }) continue
            if (bakeForced.getOrElse(index) { false }) return index
        }
        return null
    }

    /**
     * 强制为某扇窗烘一份几何（窗刚吸附 / 还没有网格时用）。
     *
     * 吸附瞬间组合根调这里：按**当时**的 `Δ` 与窗面位姿（可倾斜）生成网格。
     */
    fun streaksOf(index: Int): List<StarDustStreak>? {
        if (lastWindows.getOrNull(index) == null) return null
        if (index in secondsSinceBake.indices) secondsSinceBake[index] = 0f
        if (index in bakeForced.indices) bakeForced[index] = false
        return world.bakeForWindow(aperture = apertureAt(index), anchorStageM = lastAnchorStageM)
    }

    /**
     * 调试：按当前粒子位置**试算**该窗光条，但**不动重烘时钟与脏标记**。
     *
     * 与 [streaksOf] 的唯一区别是"只读"：调试日志每 2 s 会把所有窗试算一遍，
     * 若走 [streaksOf] 就会把 `secondsSinceBake` 清零 —— 于是日志本身把
     * "几何多久没重烘"这个正在观测的量改掉了（自证伪）。
     *
     * @param index 窗口下标（顺序 = [advance] 传进来的 `windows`）
     * @return 至多 `streakBudget` 条；窗不存在时为 `null`
     */
    fun peekStreaksOf(index: Int): List<StarDustStreak>? {
        if (lastWindows.getOrNull(index) == null) return null
        return world.bakeForWindow(aperture = apertureAt(index), anchorStageM = lastAnchorStageM)
    }

    /** 该窗本帧的孔径视锥；尚未 [advance] 过时按眼在锚点构造一份兜底。 */
    private fun apertureAt(index: Int): StarDustAperture =
        lastApertures.getOrNull(index)
            ?: starDustApertureOf(
                window = lastWindows[index],
                eyeStageM = lastAnchorStageM,
            )

    /**
     * 把所有窗标脏，排队重烘（每帧仍最多一扇，避免顶点预算爆掉）。
     *
     * 供组合根在显式得知 `Δ` 被抓握改写时调用；[advance] 内也会自动检测。
     */
    fun markAllWindowsDirty() {
        for (index in secondsSinceBake.indices) {
            secondsSinceBake[index] = STAR_DUST_SNAPSHOT_INTERVAL_SECONDS
            bakeForced[index] = true
        }
    }

    fun flowDirectionOf(index: Int): Vec3 {
        val window = lastWindows.getOrNull(index) ?: return Vec3.ZERO
        return window.rotation.conjugate().rotate(world.flowDirectionStage)
    }

    /**
     * 某扇窗当前的残余转动（Stage）。
     *
     * 方向感锁 D2/D3（见 `docs/glossary.md` §16.3）与残转轴日志用。P1 下轴 = `−ω̂_stage`，与窗旋无关。
     */
    fun residualRotationOf(index: Int): FlightQuat {
        if (index < 0 || index >= trackedWindowCount) return FlightQuat.IDENTITY
        val elapsed = secondsSinceBake.getOrElse(index) { 0f }
        return residualRotationStage(
            angular = world.angularStageField(),
            angularSpeed = world.angularSpeedRadPerSecond,
            elapsedSeconds = elapsed,
        )
    }

    fun levelHistogramOf(index: Int): IntArray {
        if (index < 0 || index >= trackedWindowCount) {
            return IntArray(StarDustLengthTable.LEVEL_COUNT)
        }
        return world.levelHistogram()
    }

    fun peakActivity(): Float = world.activity

    fun peakIntensity(): Float = world.intensity

    /** 是否仍有脏窗未烘完（单测 / 日志用）。 */
    fun hasForcedBakePending(): Boolean = bakeForced.any { it }

    /**
     * 让逐窗状态与 [windows] 的窗集合对齐（**按 id 重排，不按下标**）。
     *
     * 只在 id 序列变化时才动数组：常态（同一批窗、同一顺序）只是比较一次列表。
     *
     * ## 为什么不按下标复制
     *
     * 旧实现按下标前缀复制：窗 A 被删掉后，B/C 的下标各减一，于是
     * B 继承 A 的 `secondsSinceBake` 与 `bakeCountsByWindow`、C 继承 B 的 ——
     * 结果是重烘节拍整体错位（该烘的不烘、不该烘的抢着烘），遥测也报错窗。
     * 把窗拖到另一面墙（`skyRigs.remove(rig)` 后再 `add`）同样会让下标整体移位。
     *
     * ## 两条对齐规则
     *
     * 1. **同 id ⇒ 继承状态**：时钟、脏标记、档位、计数都跟着那扇窗走；
     * 2. **新 id ⇒ 立刻标脏**：吸附后的第一轮就按当前 `Δ` 出网格，不等轮转。
     *
     * @param windows 本帧的逐窗坐标（顺序即新下标顺序）
     */
    private fun syncWindowTracking(windows: List<StarDustWindowFrame>) {
        val ids = windows.map { window -> window.windowId }
        if (ids == trackedWindowIds) return
        val nextSeconds = FloatArray(ids.size)
        val nextForced = BooleanArray(ids.size)
        val nextDormant = BooleanArray(ids.size)
        val nextPeripheral = BooleanArray(ids.size)
        val nextBakeCounts = LongArray(ids.size)
        ids.forEachIndexed { index, id ->
            val previousIndex = trackedWindowIds.indexOf(id)
            if (previousIndex >= 0) {
                nextSeconds[index] = secondsSinceBake.getOrElse(previousIndex) { 0f }
                nextForced[index] = bakeForced.getOrElse(previousIndex) { false }
                nextDormant[index] = dormantWindows.getOrElse(previousIndex) { false }
                nextPeripheral[index] = peripheralWindows.getOrElse(previousIndex) { false }
                nextBakeCounts[index] = bakeCountsByWindow.getOrElse(previousIndex) { 0L }
            } else {
                // 新建的窗：立刻标脏，吸附后第一轮就按当前 Δ 出网格
                nextSeconds[index] = STAR_DUST_SNAPSHOT_INTERVAL_SECONDS
                nextForced[index] = true
            }
        }
        secondsSinceBake = nextSeconds
        bakeForced = nextForced
        dormantWindows = nextDormant
        peripheralWindows = nextPeripheral
        bakeCountsByWindow = nextBakeCounts
        trackedWindowIds = ids
        trackedWindowCount = ids.size
        if (bakeCursor >= trackedWindowCount) bakeCursor = 0
    }

    /**
     * 写入逐窗休眠标记；从休眠醒来时**立刻标脏**。
     *
     * 为什么必须标脏：休眠期间该窗的几何停在"休眠前那一刻"，而 Portal 一开就能看见。
     * 不标脏的话要么等 [STAR_DUST_SNAPSHOT_INTERVAL_SECONDS] 的轮转、要么等下一帧
     * `due`（时钟一直在走，通常也够了），但"立刻"才是负责人要求的预热口径（2026-11-06）。
     *
     * @param flags 逐窗休眠标记；长度不足的窗按"活跃"处理（新建窗还没被判过档）
     */
    private fun applyDormantWindowFlags(flags: List<Boolean>) {
        if (flags.isEmpty()) {
            if (dormantWindows.any { it }) dormantWindows = BooleanArray(trackedWindowCount)
            return
        }
        val next = BooleanArray(trackedWindowCount) { index -> flags.getOrElse(index) { false } }
        for (index in 0 until trackedWindowCount) {
            val wasDormant = dormantWindows.getOrElse(index) { false }
            if (wasDormant && !next[index] && index in bakeForced.indices) {
                // 唤醒：强制补烘一份，回来那一帧就有正确的拖尾方向
                bakeForced[index] = true
            }
        }
        dormantWindows = next
    }

    /**
     * 写入逐窗外周标记（B 档）。
     *
     * 不做"标脏"之类的副作用：B → A 只是把 `due` 的门槛缩短，`secondsSinceBake` 一直在累积，
     * 回到 A 档的那一帧通常立刻满足 `due`（≥ 0.025 s），自然就烘了。
     *
     * @param flags 逐窗外周标记；长度不足的窗按"注视区内"（A 档）处理 —— 宁可多烘不要少烘
     */
    private fun applyPeripheralWindowFlags(flags: List<Boolean>) {
        if (flags.isEmpty()) {
            if (peripheralWindows.any { it }) peripheralWindows = BooleanArray(trackedWindowCount)
            return
        }
        peripheralWindows = BooleanArray(trackedWindowCount) { index -> flags.getOrElse(index) { false } }
    }

    /**
     * 窗心、窗外法线、孔径半尺寸或眼睛位置是否相对上一帧变了。
     *
     * 在 [lastWindows] 被覆盖**之前**调用。眼睛也参与：孔径视锥是"眼睛 → 孔径"张开的，
     * 走两步就会换一批可见粒子，旧网格的裁剪范围过期。
     */
    private fun windowsPoseChanged(windows: List<StarDustWindowFrame>, eyeStageM: Vec3): Boolean {
        if (lastWindows.isEmpty()) return false
        if (windows.size != lastWindows.size) return true
        if ((eyeStageM - lastEyeStageM).lengthSquared() > WINDOW_POSE_EYE_EPSILON_M_SQ) return true
        windows.forEachIndexed { index, window ->
            val previous = lastWindows[index]
            val centerDelta = window.centerStageM - previous.centerStageM
            if (centerDelta.lengthSquared() > WINDOW_POSE_CENTER_EPSILON_M_SQ) return true
            if (Vec3.dot(window.outwardAxis, previous.outwardAxis) < WINDOW_POSE_OUTWARD_DOT_MIN) {
                return true
            }
            if (abs(window.apertureHalfWidthM - previous.apertureHalfWidthM) >
                WINDOW_POSE_APERTURE_EPSILON_M
            ) {
                return true
            }
            if (abs(window.apertureHalfHeightM - previous.apertureHalfHeightM) >
                WINDOW_POSE_APERTURE_EPSILON_M
            ) {
                return true
            }
        }
        return false
    }
}

/**
 * 残余转动（Stage）：绕 `ω̂` 反转 `−|ω|·Δt`，角度按 [RESIDUAL_MAX_ROTATION_RAD] 限幅。
 *
 * 与窗面无关——这是 P1「方向只算一次」的落点。
 * 限幅只在掉帧时生效（见 [RESIDUAL_MAX_ROTATION_RAD]）：整层几何被转出开口，
 * 比"转动慢一点"严重得多（BUG-0055）。
 */
private fun residualRotationStage(
    angular: Vec3,
    angularSpeed: Float,
    elapsedSeconds: Float,
): FlightQuat {
    if (angularSpeed <= ANGULAR_EPSILON_RAD_PER_SECOND || elapsedSeconds <= 0f) {
        return FlightQuat.IDENTITY
    }
    val angleRadians = min(angularSpeed * elapsedSeconds, RESIDUAL_MAX_ROTATION_RAD)
    return FlightQuat.fromAxisAngle(
        axis = angular / angularSpeed,
        angleRadians = -angleRadians,
    )
}

/**
 * 调试用：把秒数 / 比例格式化成三位小数（固定 3 位，便于日志里对齐比较）。
 *
 * @param value 待格式化数值；NaN / 无穷大按原样输出（读日志时一眼能看出异常）
 */
private fun formatTenths(value: Float): String =
    if (value.isFinite()) "%.3f".format(value) else value.toString()

/**
 * 残余平移在窗面内的位移预算 = 该方向孔径半尺寸 × 本系数（BUG-0055）。
 *
 * 为什么是 4（即允许偏移到"两倍开口尺寸"）：这个预算必须**高于正常节奏产生的残余**，
 * 否则限幅与插队重烘会反过来跟常规轮转打架（实测 60 Hz、满速时每帧残余 0.15 m，
 * 外周档 0.1 s 间隔能到 0.89 m）。
 *
 * | 场景 | 每帧/每次残余 | 孔径 0.60 × 0.40 m 的预算 |
 * | --- | --- | --- |
 * | A 档 40 Hz | ≈ 0.22 m | 1.20 / 0.80 m（不触发） |
 * | B 档 10 Hz | ≈ 0.89 m | 同上（基本不触发） |
 * | 帧节奏塌到 1 fps | ≈ 9 m / 帧 | 触发：限幅 + 插队重烘 |
 *
 * ⚠ 复现 #2（2026-11-09，37 fps、3 扇活跃窗）实测：每扇重烘周期 88 ms ⇒ 残移 **0.80 m**，
 * 恰好等于本预算（0.200 × 4），`pressure = 1.00` **不**触发限幅与插队 —— 而地面窗的
 * 开口只有 0.40 m，整束几何仍被推出。这条预算只覆盖"极端掉帧"，**不表达"还在开口里"**；
 * 是否改成 `× 1` 属于观感取舍（会跟前风挡抢重烘配额），见 BUG-0055 §11。
 */
private const val APERTURE_RESIDUAL_BUDGET_FACTOR = 4f

/**
 * 孔径压力超过此值就插队重烘（不等档位间隔）。1.0 = 位移刚好顶到预算。
 *
 * 插队发生在 [StarDustRig.takeBake] 里，所以限幅（A 方案）在正常节奏下几乎不生效，
 * 只是掉帧时的兜底。
 */
private const val APERTURE_REBAKE_PRESSURE = 1.0f

/**
 * 孔径半尺寸低于此值（米）时视为退化，不参与限幅与插队。
 *
 * 5 mm：比 `WINDOW_POSE_APERTURE_EPSILON_M` 同量级，避免除零把残余压成 0。
 */
private const val APERTURE_MIN_HALF_EXTENT_M = 0.005f

/**
 * 残余平移的硬上限（米，任意方向）。
 *
 * 迎面窗（纯轴向流）不受孔径约束 —— 沿视锥轴的位移不会推出开口 —— 但没有上限时
 * 一次掉帧能把它推到视锥外几米，几何直接飞过玩家。1 m 已经远大于正常残余（< 0.25 m）。
 *
 * **对所有路径生效**：`pressure ≤ 1`（纯轴向流）也要在这里截断。
 * 2026-11-09 之前它在压力早退之后，于是后窗残移可以无限增长（实测 544 m，BUG-0055 §10.3 G）。
 */
private const val RESIDUAL_HARD_CEILING_M = 1f

/**
 * 残余转动的角度上限（弧度）。
 *
 * 与平移同理：`|ω|·Δt` 在掉帧时能到 40°–80°，整层星尘会被转出开口。
 * 0.2 rad ≈ 11.5°，正常节奏（0.7 rad/s、0.025 s）只有 1°，不受影响。
 */
private const val RESIDUAL_MAX_ROTATION_RAD = 0.2f

private const val DEFAULT_SEED = 20261101L

/** 与场内活动度门限同量级：常规轮转在静止时不重烘；脏窗例外。 */
private const val ACTIVITY_DEADBAND_FOR_BAKE = 0.02f

private const val ANGULAR_EPSILON_RAD_PER_SECOND = 1e-4f

/**
 * `Δ` 变化判定容差（四元数分量差的 L1 范数，即四分量绝对差之和）。
 *
 * 抓握标定一松手常有 1e-3 级抖动；过紧会每帧脏刷新打满顶点预算。
 * 与 [FlightQuat.closeTo] 默认同量级。
 */
private const val SHIP_FRAME_CHANGE_TOLERANCE = 1e-4f

/** 窗心位移超过此平方距离（米²）视为位姿变了。约 1 mm。 */
private const val WINDOW_POSE_CENTER_EPSILON_M_SQ = 1e-6f

/**
 * 眼睛位移超过此平方距离（米²）视为孔径变了。
 *
 * 1 cm²（1e-4 m² = 0.01 m）：头部微颤在 1 cm 以内，此时立体角变化 < 1%，
 * 不必重烘；真走一步（10 cm）立体角变化 ~20%，必须重烘。
 */
private const val WINDOW_POSE_EYE_EPSILON_M_SQ = 1e-4f

/**
 * 孔径半尺寸变化超过此值（米）视为窗被缩放了。
 *
 * 5 mm：缩放是连续拖动，太大了条数会滞后于画面；太小会在拖动过程中每帧标脏
 * （每帧只能烘一扇，等于把轮转全占了）。
 */
private const val WINDOW_POSE_APERTURE_EPSILON_M = 0.005f

/**
 * 窗外法线点积低于此值视为朝向变了（≈ 2.6°）。
 *
 * 倾斜吸附时法线会跳变远大于此；微颤扫墙不会误触发。
 */
private const val WINDOW_POSE_OUTWARD_DOT_MIN = 0.999f
