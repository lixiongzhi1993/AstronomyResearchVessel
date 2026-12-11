package com.spacetraveler.autopilot

import com.spacetraveler.landing.LandingSite
import com.spacetraveler.landing.ReactionSpeedLaw
import com.spacetraveler.surface.SurfaceContact

/**
 * 地表接近流程的**阶段**（2026-11-20 拍板的四段 + 起飞）。
 *
 * 名称与 [`docs/design/autopilot.md`](../../../../../../../docs/design/autopilot.md) §3 一致，
 * 日志与 HUD 直接用 `name`，不另起中文码。
 */
enum class SurfacePhase {

    /** 没有在接近地表（正常飞行）。 */
    IDLE,

    /** 从高空降到 200 m 摆平高度，速度走 [ReactionSpeedLaw]。 */
    APPROACH,

    /** 停在 200 m 把船底调到当地水平面（倾角 ≤ [SurfaceApproach.LEVEL_TOLERANCE_DEGREES]）。 */
    LEVEL,

    /** 保持 200 m 慢速水平飞，每帧重判脚下足迹，找一块可停的地。 */
    SCAN,

    /** 垂直下降，速度走 [ReactionSpeedLaw]，下界就是 5 m 停靠高度。 */
    DESCENT,

    /** 5 m 停靠：输入全锁（[DockedInputGate]），只有起飞能解。 */
    DOCKED,

    /** 起飞：从 5 m 升到 100 m，速度同样走 [ReactionSpeedLaw]。 */
    TAKEOFF,

    /**
     * **取证悬停**：把高度慢慢走到指定米数并停在那儿（`surface hover <米>`）。
     *
     * 不是产品阶段：存在的唯一理由是 `P2-B4` 的 A/B 判据要求"同一落点、87 m 上下各一帧"，
     * 而降落剖面会一路降到 5 m、起飞剖面 0.4 s 就冲过 87 m（见 [SurfaceApproach.hoverAt]）。
     * 它仍然走 [ReactionSpeedLaw]，所以画面上看得出"船在升降"，不是瞬移。
     */
    HOVER,
}

/**
 * 一帧的地表读数（由宿主每帧采集后喂给控制器）。
 *
 * 全部是**测量值**，控制器只做决策、不做坐标换算 —— 这样它能在 JVM 里跑完整个起降流程。
 *
 * @param altitudeM 船正下方**离接触面**的高度（米，见 `SurfaceContact.sample`）
 * @param tiltDegrees 船底与当地水平面的夹角（度，0 = 完全水平）
 * @param siteReady 脚下足迹的 37 点判定是不是 `READY`（可降落）
 * @param lateralErrorM 船正下方那一点到**请求落点**的大圆距离（米）；
 *   `NaN` = 这次接近没有请求落点（手动降落 / 调试摆位），横向对准整段跳过
 * @param bodyRadiusM 脚下天体的**半径**（米）：横向对准的扫掠限速要它算可见地面直径。
 *   `NaN` = 未知 ⇒ 横向只走反应律（与加扫掠限速之前一致）
 * @param alignCeilingM 对准段允许爬升到的**最高离地高度**（米，离接触面）。
 *   `NaN` = 不允许爬升（保持"在进入高度上横移"的旧行为）。由宿主按分带 / 表面世界还活着的
 *   尺度算出（见 `PortholeEditorHost.alignCeilingAltitudeM`），控制器不猜这个上限。
 */
data class SurfaceTelemetry(
    val altitudeM: Double,
    val tiltDegrees: Double,
    val siteReady: Boolean,
    val lateralErrorM: Double = Double.NaN,
    val bodyRadiusM: Double = Double.NaN,
    val alignCeilingM: Double = Double.NaN,
)

/**
 * 控制器给出的**本帧指令**（宿主负责把它落成船位）。
 *
 * @param phase 本帧所处阶段（与指令同源，宿主不必再存一份）
 * @param targetAltitudeM 本帧要把船摆到的离地高度（米）；`null` = 保持当前高度不动
 * @param lateralSpeedM 水平速度（米/秒，`0` = 不动）：只有 [SurfacePhase.SCAN] 非 0
 * @param levelAttitude 是否要求把船底调平（[SurfacePhase.LEVEL] 与 [SurfacePhase.SCAN] 为真）
 * @param docked 是否处于停靠锁定（宿主据此接 [DockedInputGate]）
 * @param finished 本帧是否**刚刚完成**流程（进入停靠 / 起飞到位）：只在那一帧为真，
 *   宿主据此收尾（切回飞行地板、写日志），不必另存"上一帧阶段"
 * @param skipReason 本帧决定跳过该航点的原因（扫描超时）；非 `null` 时宿主应转给航线游标
 */
data class SurfaceCommand(
    val phase: SurfacePhase,
    val targetAltitudeM: Double?,
    val lateralSpeedM: Double,
    val levelAttitude: Boolean,
    val docked: Boolean,
    val finished: Boolean,
    val skipReason: RouteSkipReason? = null,
) {
    /**
     * 本帧位移是否**归控制器所有**（宿主据此把飞船自身的速度清零）。
     *
     * ## 为什么需要这个标志
     *
     * 这些阶段的船位是控制器逐帧"摆"出来的（[ReactionSpeedLaw] 剖面）：宿主每帧把船放到
     * `天体半径 + 地形高度 + 目标离地高度`。只要飞控那一边还在按杆位 / 摇杆积分速度，
     * 实际高度就变成 `剖面 − v·dt`，收敛点停在 `h ≈ 5·v` 而不是 5 m
     * （BUG-0207 实测：杆位 1.00、亚光速约 2.6 km/s ⇒ 卡在 ~13 km 来回）。
     *
     * 判据只看"这一段是不是运动学剖面"，不看玩家意图。
     *
     * [SurfacePhase.TAKEOFF] **不在**其中：起飞是"松开地板"，玩家杆位本来就该把船带走。
     */
    val ownsMotion: Boolean
        get() = phase.ownsMotion
}

/**
 * 这个阶段是不是"船位由控制器逐帧摆出"的运动学剖面。
 *
 * 定义在 [SurfacePhase] 上而不是只留在 [SurfaceCommand] 里，是因为**输入闸**也要问同一句：
 * 只把船位摆过去、却让飞控继续按杆位积分速度，等于每帧先被推走 `v·dt` 再摆回来，
 * 收敛点会停在 `h ≈ 5·v`（BUG-0207）。组合根用 [SurfaceApproach.ownsMotion] 喂
 * `DockedInputGate`，让"速度保持 0"与"摆位"同时成立。
 */
val SurfacePhase.ownsMotion: Boolean
    get() = when (this) {
        SurfacePhase.APPROACH,
        SurfacePhase.LEVEL,
        SurfacePhase.SCAN,
        SurfacePhase.DESCENT,
        SurfacePhase.HOVER,
        -> true

        SurfacePhase.IDLE,
        SurfacePhase.DOCKED,
        SurfacePhase.TAKEOFF,
        -> false
    }

/**
 * **地表接近状态机**（纯逻辑，JVM 可测）。
 *
 * ```
 * APPROACH ─到 200 m→ LEVEL ─倾角达标保持 0.5 s→ SCAN ─脚下 READY→ DESCENT ─到 5 m→ DOCKED
 *                                                      └─超时 60 s→ 跳过该航点（回 IDLE）
 * DOCKED ─起飞→ TAKEOFF ─到 100 m→ IDLE（完成）
 * ```
 *
 * ## 为什么把它独立成一个类
 *
 * 这件事的全部风险都在**时序**上：什么时候该停、什么时候算摆平、扫描多久算失败、
 * 5 m 与 100 m 的到位判据差 1 cm 会不会卡住。这些都能写成"喂一串读数、断言阶段序列"的
 * JVM 测试；接进 9800 行的宿主之后就没法单独验了。
 *
 * ## 它不做什么
 *
 * - 不改船位：只给"目标高度 / 水平速度"，摆位由宿主按径向算（与既有 `advanceLandingDescent` 同法）。
 * - 不判能不能降落：`siteReady` 是宿主喂进来的 `LandingSite` 判定结果。
 * - 不改档位 / 不解锁：停靠锁与起飞解锁由 [DockedInputGate] 与宿主负责。
 */
class SurfaceApproach {

    /** 当前阶段；初始 [SurfacePhase.IDLE]。 */
    var phase: SurfacePhase = SurfacePhase.IDLE
        private set

    /** 进入当前阶段后经过的秒数（用于摆平保持与扫描超时）。 */
    private var phaseElapsedSeconds: Double = 0.0

    /** [SurfacePhase.LEVEL] 里倾角已经连续达标的秒数。 */
    private var levelHeldSeconds: Double = 0.0

    /**
     * 本段要**保持的离地高度**（米）：摆平段与扫描段都停在这个高度。
     *
     * 不是恒定 200：从 150 m 手动按「降落」时，摆平与扫描就该在 150 m 做，
     * 而不是先把船顶回 200 m（那会看到"按了降落反而升空"）。
     * 从高空下来时它正好等于 [LEVEL_ALTITUDE_M]。
     */
    private var holdAltitudeM: Double = LEVEL_ALTITUDE_M

    /**
     * 对准段**当前保持**的离地高度（米）：初始 = 进入接近时的高度，远距离对准时会按
     * [LateralSweepLaw.alignAltitudeM] 抬高（只升不降，见 [alignmentAltitudeCommand]）。
     *
     * 与 [holdAltitudeM] 的分工：那个是"摆平 / 扫描"的高度（≤ 200 m 的摆平高度），
     * 这个是"横移到落点正上方时踩在哪一层"。对准收敛后船必须先从这一层回到 [holdAltitudeM]
     * 再进扫描（[SurfacePhase.LEVEL] 的降回分支）。
     */
    private var alignHoldAltitudeM: Double = LEVEL_ALTITUDE_M

    /**
     * **取证悬停**的目标高度（米，离接触面）：[hoverAt] 写入，[SurfacePhase.HOVER] 每帧朝它走。
     *
     * 初值取 [LEVEL_ALTITUDE_M]：不在悬停时这个数没有含义，但读数里出现 `0 m` 会让人以为
     * "悬停在 5 m"（离地 0 m 是地下）。
     */
    var hoverAltitudeM: Double = LEVEL_ALTITUDE_M
        private set

    /**
     * 进悬停**之前**的阶段：[cancelHover] 按它恢复，于是"撤掉取证态"是接着原来的剖面走，
     * 而不是把整条接近流程取消。产品路径上没有撤销指令（撤出用 `landing cancel`），
     * 这个恢复目标目前只服务 `land` 重新摆位前的 [cancelHover]。
     *
     * `null` = 当前不在悬停（或进悬停前本来就是 IDLE）。
     */
    private var phaseBeforeHover: SurfacePhase? = null

    /** 是否正在接近地表（从 [begin] 到停靠 / 起飞完成 / 取消之间）。 */
    val isActive: Boolean
        get() = phase != SurfacePhase.IDLE

    /** 是否已经停在 5 m（输入全锁）。 */
    val isDocked: Boolean
        get() = phase == SurfacePhase.DOCKED

    /**
     * 本帧船位是否归控制器所有（[SurfacePhase.ownsMotion]）。
     *
     * 组合根把这个值接进 `DockedInputGate`：这些阶段飞控必须**把速度钉在 0**，
     * 否则每帧 `advanceBy` 会先把船按杆位推出 `v·dt`，再被控制器摆回来 ——
     * 平衡点停在 `h ≈ 5·v`（BUG-0207：杆 1.00 时 3 fps 卡 ~28 km、50 fps 卡 ~6 km，
     * 因为每帧上浮量是 `a·dt²`）。
     */
    val ownsMotion: Boolean
        get() = phase.ownsMotion

    /**
     * 开始接近地表。
     *
     * @param altitudeM 当前离接触面高度（米）
     * @return 起始阶段：高于 200 m 走 [SurfacePhase.APPROACH]，否则直接从 [SurfacePhase.LEVEL] 摆平
     */
    fun begin(altitudeM: Double): SurfacePhase {
        phaseElapsedSeconds = 0.0
        levelHeldSeconds = 0.0
        // 新的接近流程：悬停态一律清掉（否则 `surface hover off` 会把船送回上一次的阶段）
        phaseBeforeHover = null
        // 保持高度必须夹在 [着陆悬停地板, 摆平高度] 之间。
        //
        // 下限这条是 BUG-0208 的根因：地形低于平均球面时（盆地 / 0°N 0°E 一带实测 −12.7 m），
        // 入口"离地"可以是**负值**。若把负值原样当作保持高度，`LEVEL` 段会一直命令
        // "降到 −12.7 m"，而降落地板把船钉在 5.0 m —— 高度永远收敛不到目标，
        // 摆平计时器一步都走不到，阶段永久停在 `LEVEL`（实测 2 分钟以上，航线只能超时）。
        // 地板是产品硬约束（`SurfaceContact.LANDING_HOVER_ALTITUDE_M`），
        // 任何低于它的保持高度都不可达，必须在这里就夹掉。
        val entryAltitudeM = if (altitudeM.isFinite()) altitudeM else LEVEL_ALTITUDE_M
        holdAltitudeM =
            entryAltitudeM.coerceIn(SurfaceContact.LANDING_HOVER_ALTITUDE_M, LEVEL_ALTITUDE_M)
        // 对准高度从"进入时的高度"起步：低空入口（500 m）先在这一层横移，只有横距太大
        // 才会按扫掠律反解爬高（BUG-0197）；高空入口（接近壳）本来就在这一层以上，不爬。
        // 同样不能低于地板：对准指令的目标高度也会被落位夹到地板上，负值同样永远收敛不了。
        alignHoldAltitudeM = entryAltitudeM.coerceAtLeast(SurfaceContact.LANDING_HOVER_ALTITUDE_M)
        phase =
            if (altitudeM.isFinite() && altitudeM > LEVEL_ALTITUDE_M) {
                SurfacePhase.APPROACH
            } else {
                SurfacePhase.LEVEL
            }
        return phase
    }

    /**
     * 开始起飞（只有停靠状态才有意义）。
     *
     * @return 是否真的进入了 [SurfacePhase.TAKEOFF]（没停靠时返回 `false`，调用方不该解锁）
     */
    fun beginTakeoff(): Boolean {
        if (phase != SurfacePhase.DOCKED) return false
        phase = SurfacePhase.TAKEOFF
        phaseElapsedSeconds = 0.0
        levelHeldSeconds = 0.0
        return true
    }

    /**
     * 取消接近（玩家中途放弃 / 目标天体丢了地形）：回到 [SurfacePhase.IDLE]。
     *
     * 已停靠时不取消（停靠只能靠起飞离开，§2.4）。
     */
    fun cancel() {
        if (phase == SurfacePhase.DOCKED) return
        phase = SurfacePhase.IDLE
        phaseElapsedSeconds = 0.0
        levelHeldSeconds = 0.0
        phaseBeforeHover = null
        alignHoldAltitudeM = LEVEL_ALTITUDE_M
    }

    /**
     * **强制归零（只给调试换系 / 摆位用）**。
     *
     * ## 为什么产品路径不该调它
     *
     * 产品里不存在"停靠中瞬移到另一个行星系"：停靠只能靠起飞离开（§2.4），
     * 换系只发生在未停靠的巡航态。所以 [cancel] 对 `DOCKED` 的拒绝是对的。
     *
     * 但调试指令（`bh` / `arrival` / `surface` / `land` / `planet` / `moon`）会瞬移。
     * 不带这一步时 `DOCKED` / 阶段会**跨系存活**，模拟器实测：
     * 从恒星 5 m 停靠直接 `bh` 换到黑洞系，`landing status` 读成
     * `模式=FLIGHT 阶段=DOCKED 离地=NaNm 判定=NO_TERRAIN 天体=—`，
     * 并且下一个系的降落请求会拿上一个系的天体当落点（读数自相矛盾）。
     * 归零的语义是"这次传送不继承上一个系的降落"，不是产品行为。
     */
    fun resetForDebugTeleport() {
        phase = SurfacePhase.IDLE
        phaseElapsedSeconds = 0.0
        levelHeldSeconds = 0.0
        holdAltitudeM = LEVEL_ALTITUDE_M
        alignHoldAltitudeM = LEVEL_ALTITUDE_M
        hoverAltitudeM = LEVEL_ALTITUDE_M
        phaseBeforeHover = null
    }

    /**
     * **恢复到已停靠**（回舱 / 重启读档时用，`P4-D6d-2`）。
     *
     * ## 为什么这不是"跳过降落"
     *
     * 这里一个位移都不做：船位由存档里的 `systemPositionAu` 直接给（就是原先停靠的那个
     * 5 m 落点），本方法只把**状态机**摆回它当时所在的位置。所以画面不会出现
     * "从 100 m 降下来"的过程 —— 也不该出现，玩家是在舱内、原本就停在那片地上。
     *
     * 与 [hoverAt] / [cancel] 的分工：那两个是"改变正在进行的流程"，本方法是"流程本来
     * 就停在这里"。因此**只在 IDLE 时受理**：已经有接近流程在跑时说明调用方拿错了状态源，
     * 静默改写会让两套状态互相覆盖（`modular-decoupling.mdc` 的单一所有者）。
     *
     * @return 是否真的切到了 [SurfacePhase.DOCKED]；已经在 DOCKED（重复调用）或流程
     *   正在进行时返回 `false`
     */
    fun restoreDocked(): Boolean {
        if (phase == SurfacePhase.DOCKED) return true
        if (phase != SurfacePhase.IDLE) return false
        phase = SurfacePhase.DOCKED
        phaseElapsedSeconds = 0.0
        levelHeldSeconds = 0.0
        holdAltitudeM = SurfaceContact.LANDING_HOVER_ALTITUDE_M
        alignHoldAltitudeM = SurfaceContact.LANDING_HOVER_ALTITUDE_M
        hoverAltitudeM = SurfaceContact.LANDING_HOVER_ALTITUDE_M
        phaseBeforeHover = null
        return true
    }

    /**
     * **取证悬停**：切到 [SurfacePhase.HOVER]，把离地高度慢慢走到 [altitudeM]。
     *
     * ## 为什么不是一个"直接摆位"的调试入口
     *
     * `P2-B4` 的判据是"同一落点、换层边界上下各一帧、底色平均差 < 阈值"。直接摆位会让
     * 两帧之间出现**硬切**（`first-principles.mdc` §四：跳变禁止，连续运动学允许），
     * 而且摆位瞬间的高度差会被 T3 视距判据当成真飞行 —— 一条 100 km 视距的判据在
     * 545 m 两侧来回切（2026-11-30 之前是 87 m），画面上是"地形块闪一下就没"。走 [ReactionSpeedLaw] 则
     * 每一帧都只走"限速律那一步"（14 m 剩余时约 4.7 cm/帧），过程看得出来、判据也照常生效。
     *
     * ## 边界
     *
     * - 停靠态拒绝：停靠只能靠起飞离开（§2.4），不允许在停靠态直接"挪高"；
     * - 高度钳到 [SurfaceContact.LANDING_HOVER_ALTITUDE_M] … [HOVER_MAX_ALTITUDE_M]
     *   （5 … 800 m）：低于 5 m 会撞地；上限必须能**跨过 T3 接管边界**（地球 545 m）做
     *   A/B 取证，所以它不是摆平高度 [LEVEL_ALTITUDE_M]（200 m）；
     * - 非有限值拒绝（返回 `null`）且**不改阶段** —— 与"钳制"分开，否则 `NaN` 会静默变成 5 m。
     *
     * @param altitudeM 期望的离地高度（米，离接触面）
     * @return 实际采用的高度（钳制后的值）；`null` = 拒绝（停靠态 / 非有限值）
     */
    fun hoverAt(altitudeM: Double): Double? {
        if (phase == SurfacePhase.DOCKED) return null
        if (!altitudeM.isFinite()) return null
        val clamped =
            altitudeM.coerceIn(SurfaceContact.LANDING_HOVER_ALTITUDE_M, HOVER_MAX_ALTITUDE_M)
        // 已经在悬停时再改高度不该覆盖"恢复目标"（否则 off 会回到 HOVER 自己）
        if (phase != SurfacePhase.HOVER) phaseBeforeHover = phase
        hoverAltitudeM = clamped
        enter(SurfacePhase.HOVER)
        return clamped
    }

    /**
     * 撤出取证悬停：恢复到进悬停前的阶段（没有则回 [SurfacePhase.IDLE]）。
     *
     * 产品路径上**没有**对应的指令（撤出用 `landing cancel`：整条接近流程作废）；
     * 这个接口服务两处：① `land` 重新摆位前必须撤掉 HOVER，否则下一帧 HOVER 段会把船
     * 拽回悬停目标（表现为"land 了但高度没变"）；② 将来若给驾驶台加"取消取证悬停"按钮。
     *
     * 与 [cancel] 的区别是**语义**：cancel 是"放弃这次接近"，本方法是"撤掉取证态、
     * 接着原来的剖面走"。
     *
     * @return 是否真的从 [SurfacePhase.HOVER] 撤出（不在悬停时返回 `false`）
     */
    fun cancelHover(): Boolean {
        if (phase != SurfacePhase.HOVER) return false
        val restored = phaseBeforeHover ?: SurfacePhase.IDLE
        phaseBeforeHover = null
        enter(restored)
        return true
    }

    /**
     * 推进一帧。
     *
     * 阶段迁移发生在同一个 `step` 里：迁移后**立即**按新阶段给出本帧指令（用 `dt = 0` 续算，
     * 时间已经记过账），否则宿主会白等一帧 —— 落地判据差一帧就可能多冲 1 m。
     *
     * @param telemetry 本帧读数
     * @param deltaSeconds 帧时长（秒）；非有限或 ≤ 0 时只算阶段迁移、不推进计时
     * @return 本帧指令
     */
    fun step(telemetry: SurfaceTelemetry, deltaSeconds: Double): SurfaceCommand {
        val dt = if (deltaSeconds.isFinite() && deltaSeconds > 0.0) deltaSeconds else 0.0
        phaseElapsedSeconds += dt
        val altitudeM = telemetry.altitudeM

        when (phase) {
            SurfacePhase.IDLE -> Unit

            SurfacePhase.APPROACH -> {
                // 落点对准（BUG-0191）：还有横向偏差时**保持当前高度先横移**，
                // 对上了再下降。理由：下降段是沿径向摆位，一旦开始下降，
                // 落点就被钉在"开始下降那一刻正下方" —— 再也不会变。
                val lateralErrorM = telemetry.lateralErrorM
                if (lateralErrorM.isFinite() && lateralErrorM > ALIGN_TOLERANCE_M) {
                    // 远距离对准先爬高（BUG-0197）：低空 500 m 的扫掠上限只有 8 km/s，
                    // 2 190 km 要 274 s，必然撞上下降超时。爬多高由扫掠律反解，一帧一步。
                    val altitudeForCapM =
                        alignmentAltitudeCommand(
                            remainingM = lateralErrorM,
                            altitudeM = altitudeM,
                            bodyRadiusM = telemetry.bodyRadiusM,
                            ceilingM = telemetry.alignCeilingM,
                            deltaSeconds = dt,
                        )
                    return command(
                        // 高度保持不变：读数为 NaN 时退回进入接近时的高度，不凭空造一个数
                        targetAltitudeM = altitudeForCapM,
                        // 反应律与扫掠律取小（`LateralSweepLaw`）：残差大时压住"地面刷屏"。
                        lateralSpeedM =
                            LateralSweepLaw.cappedSpeedM(
                                remainingM = lateralErrorM,
                                altitudeM = altitudeForCapM,
                                bodyRadiusM = telemetry.bodyRadiusM,
                            ),
                        levelAttitude = false,
                    )
                }
                val remainingM = altitudeM - LEVEL_ALTITUDE_M
                if (!remainingM.isFinite() || remainingM <= ARRIVAL_EPSILON_M) {
                    enter(SurfacePhase.LEVEL)
                    return step(telemetry, 0.0)
                }
                // 目标高度取"本帧按限速律走完这一步之后的剩余高度"：
                // 与 `LandingDescent.nextHeightM` 同一个积分，宿主只负责把船摆过去。
                val nextRemainingM = ReactionSpeedLaw.nextHeightM(remainingM, dt)
                return command(
                    targetAltitudeM = LEVEL_ALTITUDE_M + nextRemainingM,
                    lateralSpeedM = 0.0,
                    levelAttitude = false,
                )
            }

            SurfacePhase.LEVEL -> {
                // 落点对准（BUG-0191，低空入口）：如果是因为"进入接近时本来就不高于 200 m"
                // 直接进了 LEVEL，落点还差很远，也要先在同一高度横移对上去，否则
                // 扫描段一漂、下降段一落，最终落点就差出几十上百公里。
                val lateralErrorM = telemetry.lateralErrorM
                if (lateralErrorM.isFinite() && lateralErrorM > ALIGN_TOLERANCE_M) {
                    val altitudeForCapM =
                        alignmentAltitudeCommand(
                            remainingM = lateralErrorM,
                            altitudeM = altitudeM,
                            bodyRadiusM = telemetry.bodyRadiusM,
                            ceilingM = telemetry.alignCeilingM,
                            deltaSeconds = dt,
                        )
                    return command(
                        targetAltitudeM = altitudeForCapM,
                        lateralSpeedM =
                            LateralSweepLaw.cappedSpeedM(
                                remainingM = lateralErrorM,
                                altitudeM = altitudeForCapM,
                                bodyRadiusM = telemetry.bodyRadiusM,
                            ),
                        levelAttitude = true,
                    )
                }
                // 对准可能把船爬高过（`alignHoldAltitudeM`），对准收敛后必须**先回到摆平高度**
                // 再进扫描：扫描段要贴地找落点，停在 10 km 上扫是没有意义的。
                val aboveHoldM = altitudeM - holdAltitudeM
                if (aboveHoldM.isFinite() && aboveHoldM > ARRIVAL_EPSILON_M) {
                    val nextRemainingM = ReactionSpeedLaw.nextHeightM(aboveHoldM, dt)
                    return command(
                        targetAltitudeM = holdAltitudeM + nextRemainingM,
                        lateralSpeedM = 0.0,
                        levelAttitude = true,
                    )
                }
                val tilt = telemetry.tiltDegrees
                if (tilt.isFinite() && tilt <= LEVEL_TOLERANCE_DEGREES) {
                    levelHeldSeconds += dt
                } else {
                    levelHeldSeconds = 0.0
                }
                if (levelHeldSeconds >= LEVEL_HOLD_SECONDS) {
                    enter(SurfacePhase.SCAN)
                    return step(telemetry, 0.0)
                }
                // 摆平段只改姿态、不改高度：停在进入时的高度等船底转正。
                return command(
                    targetAltitudeM = holdAltitudeM,
                    lateralSpeedM = 0.0,
                    levelAttitude = true,
                )
            }

            SurfacePhase.SCAN -> {
                if (telemetry.siteReady) {
                    enter(SurfacePhase.DESCENT)
                    return step(telemetry, 0.0)
                }
                if (phaseElapsedSeconds >= SCAN_TIMEOUT_SECONDS) {
                    // 扫满 60 s 还没找到：按拍板「跳过下一点」，不原地无限转圈。
                    phase = SurfacePhase.IDLE
                    return command(
                        targetAltitudeM = null,
                        lateralSpeedM = 0.0,
                        levelAttitude = false,
                        skipReason = RouteSkipReason.SCAN_TIMEOUT,
                    )
                }
                return command(
                    targetAltitudeM = holdAltitudeM,
                    lateralSpeedM = SCAN_SPEED_M_PER_SECOND,
                    levelAttitude = true,
                )
            }

            SurfacePhase.DESCENT -> {
                val remainingM = altitudeM - SurfaceContact.LANDING_HOVER_ALTITUDE_M
                if (!remainingM.isFinite() || remainingM <= ARRIVAL_EPSILON_M) {
                    enter(SurfacePhase.DOCKED)
                    // **必须**给出精确的 5 m：地板判据是 `≤`，差 1 cm 就不刷回、不锁存
                    // （与 `advanceLandingDescent` 收尾同一条坑，见 BUG-0150）。
                    return command(
                        targetAltitudeM = SurfaceContact.LANDING_HOVER_ALTITUDE_M,
                        lateralSpeedM = 0.0,
                        levelAttitude = false,
                        finished = true,
                    )
                }
                val nextRemainingM = ReactionSpeedLaw.nextHeightM(remainingM, dt)
                return command(
                    targetAltitudeM = SurfaceContact.LANDING_HOVER_ALTITUDE_M + nextRemainingM,
                    lateralSpeedM = 0.0,
                    levelAttitude = false,
                )
            }

            SurfacePhase.DOCKED ->
                return command(
                    targetAltitudeM = SurfaceContact.LANDING_HOVER_ALTITUDE_M,
                    lateralSpeedM = 0.0,
                    levelAttitude = false,
                )

            SurfacePhase.TAKEOFF -> {
                val remainingM = SurfaceContact.FLIGHT_FLOOR_ALTITUDE_M - altitudeM
                if (!remainingM.isFinite() || remainingM <= ARRIVAL_EPSILON_M) {
                    enter(SurfacePhase.IDLE)
                    return command(
                        targetAltitudeM = SurfaceContact.FLIGHT_FLOOR_ALTITUDE_M,
                        lateralSpeedM = 0.0,
                        levelAttitude = false,
                        finished = true,
                    )
                }
                val nextRemainingM = ReactionSpeedLaw.nextHeightM(remainingM, dt)
                return command(
                    targetAltitudeM = SurfaceContact.FLIGHT_FLOOR_ALTITUDE_M - nextRemainingM,
                    lateralSpeedM = 0.0,
                    levelAttitude = false,
                )
            }

            SurfacePhase.HOVER -> {
                // 取证悬停：与 DESCENT 同一个限速律，只是目标高度可上可下（86 → 88 要能升）。
                val distanceM = kotlin.math.abs(hoverAltitudeM - altitudeM)
                if (!distanceM.isFinite() || distanceM <= ARRIVAL_EPSILON_M) {
                    return command(
                        targetAltitudeM = hoverAltitudeM,
                        lateralSpeedM = 0.0,
                        levelAttitude = false,
                    )
                }
                // 本帧该走的距离 = 剩余 − 限速律走完之后的剩余；方向由"目标在上还是在下"决定。
                val stepM = distanceM - ReactionSpeedLaw.nextHeightM(distanceM, dt)
                val nextAltitudeM =
                    if (hoverAltitudeM > altitudeM) altitudeM + stepM else altitudeM - stepM
                return command(
                    targetAltitudeM = nextAltitudeM,
                    lateralSpeedM = 0.0,
                    levelAttitude = false,
                )
            }
        }
        return command(targetAltitudeM = null, lateralSpeedM = 0.0, levelAttitude = false)
    }

    /** 换阶段并清零该阶段的计时。 */
    private fun enter(next: SurfacePhase) {
        phase = next
        phaseElapsedSeconds = 0.0
        levelHeldSeconds = 0.0
    }

    /**
     * 对准段的**高度指令**：横距太大时先按连续剖面爬高，否则保持当前高度。
     *
     * ## 为什么要爬高（BUG-0197）
     *
     * 横向速度上限是"可见地面直径 ÷ 20 s"（[LateralSweepLaw]），它在 500 m 高度上只有
     * 7.98 km/s：2 190 km 的横距要 274 s，比航线的下降超时还长，整段航点被判超时。
     * 而这条上限**随高度自动变快**（10.4 km 处约 36 km/s），所以正确的剖面是
     * "先爬高、再横移、最后下降"，爬多高由 [LateralSweepLaw.alignAltitudeM] 反解。
     *
     * ## 连续性与单调性
     *
     * - 一帧只走"限速律那一步"（[ReactionSpeedLaw]），和垂直起降 / 取证悬停同一条法；
     *   所以画面上看得出船在升，不是瞬移（`first-principles.mdc` §四）。
     * - [alignHoldAltitudeM] **只升不降**：横距收敛后由调用方（[SurfacePhase.LEVEL]）负责
     *   降回摆平高度，这里不降，否则会与"对准时保持高度"的老行为打架。
     * - 只有横距 ≥ [CLIMB_MIN_REMAINING_M] 才考虑爬高：100 m 的尾段在 500 m 高度上只要
     *   0.013 s，爬高纯属浪费，也会让尾段收敛变慢。
     *
     * @param remainingM 到落点的大圆距离（米）
     * @param altitudeM 本帧离地高度（米，`NaN` = 未知 ⇒ 用 [alignHoldAltitudeM] 兜底）
     * @param bodyRadiusM 天体半径（米）
     * @param ceilingM 允许爬升的最高离地高度（米）；`NaN` = **不爬**（保持旧行为）
     * @param deltaSeconds 本帧秒数（0 只算目标、不推进）
     * @return 本帧要把船摆到的离地高度（米）
     */
    private fun alignmentAltitudeCommand(
        remainingM: Double,
        altitudeM: Double,
        bodyRadiusM: Double,
        ceilingM: Double,
        deltaSeconds: Double,
    ): Double {
        val currentM = if (altitudeM.isFinite()) altitudeM else alignHoldAltitudeM
        if (remainingM >= CLIMB_MIN_REMAINING_M && ceilingM.isFinite()) {
            val neededM = LateralSweepLaw.alignAltitudeM(remainingM, bodyRadiusM)
            if (neededM.isFinite()) {
                val cappedM = minOf(neededM, ceilingM)
                if (cappedM > alignHoldAltitudeM) alignHoldAltitudeM = cappedM
            }
        }
        if (!currentM.isFinite()) return alignHoldAltitudeM
        // 已经在目标层（或更高）：保持当前高度。跨过上限时**不降**，交给调用方的降回分支。
        if (currentM >= alignHoldAltitudeM - ALIGN_ARRIVAL_EPSILON_M) {
            return maxOf(currentM, alignHoldAltitudeM)
        }
        val gapM = alignHoldAltitudeM - currentM
        val stepM = gapM - ReactionSpeedLaw.nextHeightM(gapM, deltaSeconds)
        return currentM + stepM
    }

    /** 组装指令：`docked` 由阶段自动带上，避免宿主各判一遍。 */
    private fun command(
        targetAltitudeM: Double?,
        lateralSpeedM: Double,
        levelAttitude: Boolean,
        finished: Boolean = false,
        skipReason: RouteSkipReason? = null,
    ): SurfaceCommand =
        SurfaceCommand(
            phase = phase,
            targetAltitudeM = targetAltitudeM,
            lateralSpeedM = lateralSpeedM,
            levelAttitude = levelAttitude,
            docked = phase == SurfacePhase.DOCKED,
            finished = finished,
            skipReason = skipReason,
        )

    companion object {

        /** 摆平高度（米）：与 `LandingSite.MAX_ALTITUDE_M` 同源，不另写一个 200。 */
        val LEVEL_ALTITUDE_M: Double = LandingSite.MAX_ALTITUDE_M

        /**
         * 取证悬停（`landing hover`）的高度上限（米）：**2 000 m**。
         *
         * 它**不是**摆平高度 [LEVEL_ALTITUDE_M]（200 m），也不是产品飞行高度：
         * 这条指令唯一的用途是在 **T2 曲壳窗面与 T3 真几何的换层边界**两侧各停一帧做
         * 逐像素 A/B（`changes/2026-11-30-ground-draw-ceiling-100km.md`）。
         *
         * 边界由 `SurfaceDrawDistance.canUseTerrainBand` 给出，**2026-12-11 起分两条**：
         * 有大气天体按角差（地球 ≈**1 396 m**），无大气天体按距离（地球 ≈**545 m**）。
         * 上限取 2 000 m = 有大气边界的 1.43 倍：既能跨过两个口径各自的边界，
         * 又留出"边界随天体半径 / 地形高度漂移"的余量
         * （同一上限在 1 000 km 半径的天体上给出 739 m）。
         */
        const val HOVER_MAX_ALTITUDE_M: Double = 2_000.0

        /**
         * 摆平判据（度）：船底与当地水平面的夹角上限。
         *
         * 5° 是"看着已经平了"的量级：`LandingSite` 允许 30° 的**地面**倾角，
         * 但船体自己不摆平就下降会让起落架三点高度差变大（足迹半径 3.33 m × tan 5° ≈ 0.29 m），
         * 再大就会看到"一边先插进地里"。
         */
        const val LEVEL_TOLERANCE_DEGREES: Double = 5.0

        /**
         * 摆平要连续保持的秒数。
         *
         * 0.5 s 是为了滤掉姿态控制的一帧抖动（船体在 5° 附近来回穿时不会被当成"已摆平"）。
         */
        const val LEVEL_HOLD_SECONDS: Double = 0.5

        /**
         * 扫描段水平速度（米/秒）。
         *
         * 20 m/s 是修改报告 §5 的建议值：60 s 最多扫 1.2 km，正好是"200 m 高、40 km 视距"下
         * 玩家能看出位移的量级；再快会明显看出"横着漂"而脚下盘面来不及重建。
         */
        const val SCAN_SPEED_M_PER_SECOND: Double = 20.0

        /**
         * 扫描超时（秒）：超时即按拍板跳过该航点。
         *
         * 60 s 对应"最坏再飞 1.2 km"—— 一块 30° 的坡与碎裂地形的横向尺度都是几十米级，
         * 正常地形几秒内就能找到 `READY` 点；一直找不到说明这片区域真的不能落。
         */
        const val SCAN_TIMEOUT_SECONDS: Double = 60.0

        /** 到位判据（米）：1 cm，与 `SurfaceContact.FLOOR_COMPARE_TOLERANCE_M` 同量级。 */
        private const val ARRIVAL_EPSILON_M: Double = 0.01

        /**
         * 落点对准的收敛判据（米，地表大圆距离）。
         *
         * 取 100 m 的理由：比它更小的偏差在行星尺度上没有叙事意义（地球 100 m ≈ 0.0009°），
         * 而扫描段本来还会横向漂最多 1.2 km 去找平地。
         * 下限不能取 0：`ReactionSpeedLaw` 的速度下限是 1 m/s，最后几十米会拖很久；
         * 取 100 m 时尾段只多约 5 s（100 m 从 20 m/s 指数收敛）。
         */
        private const val ALIGN_TOLERANCE_M: Double = 100.0

        /**
         * 值得为对准爬高的**最小横距**（米）：5 km。
         *
         * 依据：地球 500 m 高度上扫掠上限 7.98 km/s，5 km 只要 0.63 s —— 爬高带来的复杂度
         * （一段额外的垂直剖面、额外的阶段边沿）远大于省下的 0.6 s。只有横距进入"分钟级"
         * （即 ≥ 5 km 时才会在低空明显变慢）才爬。
         */
        private const val CLIMB_MIN_REMAINING_M: Double = 5_000.0

        /** 对准高度到位判据（米）：1 cm，与 [ARRIVAL_EPSILON_M] 同量级。 */
        private const val ALIGN_ARRIVAL_EPSILON_M: Double = 0.01
    }
}
