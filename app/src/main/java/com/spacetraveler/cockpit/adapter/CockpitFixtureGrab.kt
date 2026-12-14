package com.spacetraveler.cockpit.adapter

import android.content.Context
import android.util.Log
import com.spacetraveler.avatar.HandFrame
import com.spacetraveler.avatar.HandSide
import com.spacetraveler.cockpit.CockpitHandSample
import com.spacetraveler.cockpit.CockpitHandSample.Side
import com.spacetraveler.cockpit.FlightGrip
import com.spacetraveler.cockpit.GRAB_MAX_DISTANCE_M
import com.spacetraveler.cockpit.GrabLeverAxis
import com.spacetraveler.cockpit.LeverShellMotion
import com.spacetraveler.cockpit.aimedAtGrabPoint
import com.spacetraveler.hud.HudPointer
import com.spacetraveler.hud.adapter.ControllerHandPose
import com.spacetraveler.interaction.GRAB_HAND_RADIUS_M
import com.spacetraveler.interaction.GRAB_SHELL_SLACK_M
import com.spacetraveler.interaction.GrabCatalog
import com.spacetraveler.interaction.GrabHold
import com.spacetraveler.interaction.GrabMode
import com.spacetraveler.interaction.GrabOffer
import com.spacetraveler.interaction.GrabPartPriority
import com.spacetraveler.interaction.GrabProbe
import com.spacetraveler.interaction.GrabRotation
import com.spacetraveler.interaction.GrabShell
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import com.spacetraveler.math.describe
import com.spacetraveler.navigation.adapter.toSdkQuat
import com.spacetraveler.platform.CabinLayoutStore
import com.spacetraveler.platform.toDoubleVec3
import com.spacetraveler.platform.toVector3
import com.pico.spatial.core.math.Vector3
import java.util.Locale

/**
 * 座舱三件套的**抓握适配层**（用户 2026-12-07 补充需求；2026-12-09 双手）。
 *
 * ## 两种语义在这里分叉（状态机在 `interaction/GrabHold`）
 *
 * | 部位 | 语义 | 抓着的时候写什么 | 松手 |
 * | --- | --- | --- | --- |
 * | 摇杆 `joystick.lever` | 即时 | 手相对抓握点的水平位移 → 俯仰 / 左右输入（±1） | 输入归零（杆回中） |
 * | 推杆 `throttle.lever` | 即时 | 手相对抓握点的前后位移 → 杆位 `0..1` | 停在当前杆位 |
 * | 摇杆底座 `joystick` / 推杆底座 `throttle` / 仪表台 `console` | 自锁定 | 整件根实体：位置跟手 + 姿态跟手腕转 | 锁定在放下时的位姿 |
 *
 * ## 双手同时操作（用户 2026-12-09 需求第 4 条）
 *
 * 旧实现只有一个 `grabbed`，两只手只能抢同一件。现在：
 *
 * - **即时部位按手各持一件**（左手推杆 + 右手摇杆可以同时成立）；
 * - **自锁定整件仍然一次只搬一件**（两只手同时搬两件家具不是这条需求，
 *   而且会让"哪只手在转它"变得说不清）。
 *
 * 每只手的握拳状态由宿主按**真实侧别**给（`CabinFistKeys.isFist`），
 * 这里不再从"控制手"里挑一只 —— 控制手仲裁本来是给平板 / 望远镜那类单手势设备用的。
 *
 * ## 为什么即时抓握不移动实体
 *
 * 杆与推杆是**关节**：它们的位姿由 `CockpitAssemblyRig.update` 每帧从输入重算。
 * 抓握层再写一次位置 / 旋转，两者会互相覆盖（BUG-0244 的形态）。
 * 所以即时抓握只输出**输入**，让同一条关节路径去画杆。
 *
 * ## 命中判据：手与部位重叠
 *
 * 产品路径看**手在哪**（用户原话"手位于摇杆重叠位置"），不是手柄射线指向哪：
 * 手球（半径 0.055 m）与部位球相交即命中。手柄射线只在调试通道与没有手部数据时兜底。
 *
 * ## 模拟器限制
 *
 * 模拟器从不派发握持事件、手位姿是静态占位（KB C37），产品路径在模拟器上抓不到东西。
 * `cockpit aim <部位>` / `cockpit grab <部位>` / `cockpit move|turn` 是取证入口，
 * 它们走**同一个** [GrabHold] 与同一条跟手 / 偏转路径，只是跳过 3 s 计时。
 */
class CockpitFixtureGrab(
    private val rig: CockpitAssemblyRig,
    /**
     * 跨会话保存位姿用的上下文；`null` = 不保存（单测 / 还没拿到应用上下文）。
     *
     * 用户 2026-12-07：自锁定抓握挪动过的家具要"下次启动还在原地"。
     */
    private val context: Context? = null,
) {

    /**
     * 构造即恢复上次会话的位姿。
     *
     * 时机是刻意的：宿主在装配成功后的第一帧才构造本类（`advanceCockpit`），
     * 此刻三件套的根实体已经有变换，写位姿不会被装配覆盖。
     */
    init {
        restoreLockedPoses()
    }

    /**
     * 把上次会话说过的"这一套在哪"恢复回来（用户 2026-12-07：自锁定抓握挪动后要跨启动保存）。
     *
     * ## 按**整组**恢复，不按件恢复（BUG-0331）
     *
     * 旧实现逐件读 `fixture.<ownerId>` 并逐件 `placeAt`：单件拖动过的推杆 / 仪表台
     * 各自带着自己的高度与转角回来，于是启动后三件相距一米以上、还浮在半空
     * （真机日志：`恢复 throttle pos=(0.45, 0.96, -0.65)`、`恢复 console pos=(-0.73, 0.72, -0.15)`）。
     *
     * 现在只记"三件的几何中心"，恢复时由 `moveGearTo` 按出厂间距重新摆一套 ——
     * 跨启动不会继承上一轮的散乱布局。
     */
    private fun restoreLockedPoses() {
        val context = context ?: return
        val stored = CabinLayoutStore.loadGear(context) ?: return
        runCatching {
                // 与 HUD-4 放置同一条路径：位置取存档中心，相对间距 / 朝向回出厂口径
                rig.moveGearTo(Vector3(stored.centerM.x, stored.centerM.y, stored.centerM.z))
            }
            .onSuccess { receipt ->
                Log.i(
                    TAG_COCKPIT_GRAB,
                    "COCKPIT-GRAB: 恢复三件套整组中心 pos=${stored.centerM.describe()} → $receipt",
                )
            }
            .onFailure {
                Log.w(TAG_COCKPIT_GRAB, "COCKPIT-GRAB: 恢复三件套位姿失败 -> ${it.message}")
            }
    }

    /**
     * 记下"这一套现在在哪"（跨会话保存）。
     *
     * 只在**自锁定**松手时写：即时抓握的杆 / 推杆不动根实体，没有可存的东西。
     * 存整组中心而不是单件位姿 —— 理由见 [restoreLockedPoses]。
     *
     * @param fixture 刚松手的部位（只用来确认是自锁定语义）
     */
    private fun saveLockedPose(fixture: GrabFixture) {
        if (fixture.part.mode != GrabMode.SELF_LOCKING) return
        saveGearPlacement()
    }

    /**
     * 把三件套当前的整组中心写进存档（自锁定松手 / HUD-4 重新放置后调用）。
     *
     * 重新放置也必须写：否则下次启动会恢复到"放置之前"的旧位置。
     */
    fun saveGearPlacement() {
        val context = context ?: return
        val center = rig.gearCenterM() ?: return
        runCatching {
                CabinLayoutStore.saveGear(
                    context,
                    CabinLayoutStore.GearPose(
                        centerM = Vec3(center.x, center.y, center.z),
                        rotation = FlightQuat.IDENTITY,
                    ),
                )
            }
            .onFailure { Log.w(TAG_COCKPIT_GRAB, "COCKPIT-GRAB: 保存三件套中心失败 -> ${it.message}") }
    }

    /**
     * 本帧的双手抓握样本：手部追踪优先，手柄腕位姿兜底（两条输入的并集）。
     *
     * 组合根每帧只调这一个入口，不必自己拼 [CockpitHandSampler] 的两步 ——
     * 一是"判定点用 `HandFrame.grabPointM`、握拳按真实侧别读"这条口径只该有一处，
     * 二是组合根（`tablet/PortholeEditorHost`）的 import 预算已被 `HostBudgetRules` 锁死，
     * 每加一个 import 都要从别处搬走一段逻辑。
     *
     * @param cabinHand 本帧手部追踪帧（0–2 条，顺序不保证）
     * @param controllerPoses 本帧手柄位姿（可空表；只补手部追踪没覆盖的那只手）
     * @param isFist 这只手这一帧是否握拳（宿主的 `CabinFistKeys.isFist`，已去抖）
     * @return 每只手至多一条样本；没有位姿的手直接跳过
     */
    fun handsOf(
        cabinHand: List<HandFrame>,
        controllerPoses: List<ControllerHandPose>,
        isFist: (HandSide) -> Boolean,
    ): List<CockpitHandSample> {
        val tracked = CockpitHandSampler.of(cabinHand, isFist)
        // 去抖器在短暂丢帧期间仍保持握拳。冻结该手上一次输入，避免切到静止的手柄占位。
        val samples = tracked.toMutableList()
        for (side in Side.entries) {
            if (instantGrabs[side.ordinal] == null && selfHandSide != side) continue
            val hand = if (side == Side.LEFT) HandSide.LEFT else HandSide.RIGHT
            if (isFist(hand) && tracked.none { it.side == side }) {
                samples.add(CockpitHandSample(side, fist = true))
            }
        }
        return CockpitHandSampler.withControllers(samples, controllerPoses)
    }

    /** 自锁定抓握状态机（双手共用；同一时刻只搬一件整件）。 */
    private val hold = GrabHold()

    /**
     * 本帧杆身关节状态（推杆滑架偏移 / 摇杆枢轴倾斜）。
     *
     * 每帧在 [update] 开头从装配体重取：壳与可视化层都读同一份，
     * 避免"判定用的壳"与"画出来的壳"是两套几何（BUG-0331）。
     */
    private var leverMotion: LeverShellMotion = LeverShellMotion()

    /** 自锁定抓握当前搬着的那一件；`null` = 没搬。 */
    private var selfGrab: GrabFixture? = null

    /** 自锁定抓握正在跟的那只手；`null` = 没搬。 */
    private var selfHandSide: Side? = null

    /** 自锁定跟手时"手 → 根实体"的位移（米）：保持抓取瞬间的相对关系，物体不会跳一下。 */
    private var selfHandOffsetM: Vec3 = Vec3.ZERO

    /** 自锁定旋转用的起点：手腕姿态与根实体姿态。 */
    private var selfStartHandQuat: FlightQuat? = null
    private var selfStartRootQuat: FlightQuat? = null

    /** 每只手的即时抓握（左手 / 右手各一格）。 */
    private val instantGrabs = arrayOfNulls<InstantGrab>(Side.entries.size)

    /** 上一帧指到的部位（日志节流用；取主手）。 */
    private var lastAimedId: String? = null

    /** 本帧手到最近座舱件的壳间隙（米）；`NaN` = 本帧没算 —— 影子仲裁用。 */
    private var lastGapM: Float = Float.NaN

    /**
     * 本帧判定真正用过的壳（与命中判据是同一份几何）。
     *
     * 存在理由：抓握区可视化层（`grab volume on`）要画"判定到的体积"，而不是按位姿重算一遍。
     */
    private var lastShells: List<GrabShell> = emptyList()

    /** [lastShells] 所属的部位 id（`null` = 本帧没有命中任何部位）。 */
    private var lastShellPartId: String? = null

    /** 本帧手到**最近**部位的 id（不论是否够得到）；`null` = 本帧没算。 */
    private var lastNearestPartId: String? = null

    /** 本帧最近部位的壳间隙（米）；[Float.MAX_VALUE] = 本帧没算。 */
    private var lastNearestGapM: Float = Float.MAX_VALUE

    /** 握拳但没够到时的限频读数（1 s 一条）；"两只手 + 头"由宿主用 [update] 的回调补。 */
    private val missProbe = GrabProbe(tag = GRAB_PROBE_TAG)

    /**
     * 调试抓住（`cockpit grab`）：跳过计时后**冻结**产品路径的自动更新。
     *
     * 不冻结的话，下一帧的判定会把状态机打回 `IDLE`，刚抓起的件立刻被放下 ——
     * 模拟器没有握持事件（KB C37），必须在调试通道里保持住。
     */
    private var debugHeld: Boolean = false

    /**
     * 调试瞄准：把"本帧指到的部位"钉在指定 id 上（`null` = 用真实手位 / 射线）。
     *
     * 只为模拟器取证存在（手位姿是静态占位、假射线打不到抓握点，KB C37）。
     */
    private var debugAimedId: String? = null

    /**
     * 三件套是否被 hud-4 收起。
     *
     * 收起时**不接受抓握**：东西已经看不见，还能把它抓在手上是比不能抓更难解释的形态。
     */
    private var stowed: Boolean = false

    /** 上一帧的即时输入（松手那帧要把 0 写回去，否则飞行输入会停在最后的值上）。 */
    private var lastStickPitch: Float = 0f
    private var lastStickYaw: Float = 0f

    /** 调试抓住的推杆杆位（`null` = 没抓住推杆）。 */
    private var leverOutput: Float? = null

    /**
     * 跟随 hud-4 的开 / 关。
     *
     * 收起时顺手松手：正在抓的件留在原地，状态机回到 `IDLE`，恢复放出后要重新握拳。
     *
     * @param stowed `true` = 已收起（不接受抓握）
     */
    fun setStowed(stowed: Boolean) {
        if (this.stowed == stowed) return
        this.stowed = stowed
        if (stowed) {
            debugHeld = false
            hold.release()
            releaseSelf(recordLock = false)
            releaseAllInstant()
            lastAimedId = null
        }
    }

    /**
     * 本帧抓握的**输出**：即时抓握接管的飞行输入 / 有无被抓住的整件。
     *
     * @param stickPitch 俯仰输入 `-1..1`（`null` = 本帧不接管）
     * @param stickYaw 左右输入 `-1..1`（`null` = 不接管；读法由摇杆模式决定）
     * @param throttleLever 杆位 `0..1`（`null` = 不接管）
     * @param grabbedObjectId 本帧被自锁定抓住的整件 id（遮挡豁免用）
     */
    data class Frame(
        val stickPitch: Float? = null,
        val stickYaw: Float? = null,
        val throttleLever: Float? = null,
        val grabbedObjectId: String? = null,
    )

    /**
     * 按部位把追踪点换成与实体同一套数字（米）。
     *
     * `null` = 不平移（没标过，或测试）。平移是房间向量，这里只做减法，不乘物体姿态。
     */
    var handAdjust: ((String, Vec3) -> Vec3)? = null

    /**
     * 每帧推进抓握（**双手**版本）。
     *
     * @param pointer 手柄射线（`null` = 没有输入源）；只在没有手位时兜底自锁定命中
     * @param hands 本帧两只手的样本（可只给一只）；空表 = 没有手部数据
     * @param nowSeconds 单调时钟（秒）
     * @param currentLever 当前杆位 `0..1`（即时抓握推杆时作为起点）
     * @param handReport 可选的附加读数（"控制手 / 两只手的掌与腕 / 头"由宿主拼）
     * @return 本帧要接管的飞行输入与"整件是否被抓住"
     */
    fun update(
        pointer: HudPointer?,
        hands: List<CockpitHandSample>,
        nowSeconds: Double,
        currentLever: Float = 0.5f,
        handReport: (() -> String)? = null,
        ownerPartId: String? = null,
    ): Frame {
        if (stowed) return Frame()
        // 杆身关节当前状态：壳必须跟着关节走（推杆滑架 Z 偏移 / 摇杆枢轴倾斜）
        leverMotion =
            LeverShellMotion(
                slideOffsetM = rig.throttleSlideOffsetLocalM(),
                pivotM = rig.stickPivotLocalM(),
                tilt = rig.stickLeverTiltLocal() ?: FlightQuat.IDENTITY,
            )

        // 调试抓住时冻结状态机：模拟器不会真的握拳，也不该每帧重新判"没抓着"。
        if (debugHeld) return debugFrame()

        val samples = hands.associateBy { it.side }
        val primarySide = if (samples[Side.RIGHT]?.positionM != null) Side.RIGHT else Side.LEFT
        val hits = HashMap<Side, Candidate>(Side.entries.size)
        for (side in Side.entries) {
            val sample = samples[side] ?: continue
            val hand = sample.positionM ?: continue
            // 调试瞄准（`cockpit aim`）钉住目标：模拟器的假射线打不到抓握点，没有它就无法验
            // 「握拳 = 抓住」这条产品路径（KB C37）。
            val pinned = debugAimedId?.let { rig.grabFixture(it) }
            val hit = pinned?.let { Candidate(it, 0f, emptyList()) } ?: hitFixtureForHand(hand, recordDiagnostics = side == primarySide)
            if (hit != null) hits[side] = hit
        }
        logAimed(hits[primarySide])
        logMissIfNeeded(hits, samples, nowSeconds, handReport)

        // 先处理松手，左右互换顺序也不会抢走另一只手正在操作的杆。
        for (side in Side.entries) {
            if (instantGrabs[side.ordinal] != null && samples[side]?.fist != true) releaseInstant(side)
        }
        for (side in Side.entries) {
            val sample = samples[side] ?: continue
            val hit = hits[side]?.fixture
            val active = instantGrabs[side.ordinal]
            val selected = FlightGrip.select(
                active?.fixture?.id, hit?.id, instantGrabs[side.other().ordinal]?.fixture?.id,
                selfGrab?.id ?: hold.state().partId ?: ownerPartId, sample.fist,
            ) ?: continue
            if (active != null) {
                updateInstant(side, handOf(sample, active.fixture))
            } else if (hit != null && selected == hit.id) {
                startInstant(side, hit, handOf(sample, hit), currentLever)
            }
        }

        // 任何一根杆在手上时，不允许另一只手同时开始搬动整组。
        if (instantGrabs.all { it == null }) updateSelfLock(hits, samples, nowSeconds, ownerPartId)

        val stickGrab = instantGrabs.firstOrNull { it?.fixture?.id == GrabCatalog.joystickLever.id }
        val throttleGrab = instantGrabs.firstOrNull { it?.fixture?.id == GrabCatalog.throttleLever.id }
        val drivingStick = stickGrab != null
        lastStickPitch = stickGrab?.pitch ?: 0f
        lastStickYaw = stickGrab?.yaw ?: 0f
        return Frame(
            stickPitch = if (drivingStick) lastStickPitch else null,
            stickYaw = if (drivingStick) lastStickYaw else null,
            throttleLever = throttleGrab?.lever,
            grabbedObjectId = selfGrab?.takeIf { it.part.mode == GrabMode.SELF_LOCKING }?.ownerId,
        )
    }

    /** 调试抓住时的输出：只认 `cockpit move` / `cockpit grab` 写下的值。 */
    private fun debugFrame(): Frame {
        val stick = debugHeld && selfGrab?.id == GrabCatalog.joystickLever.id
        return Frame(
            stickPitch = if (stick) lastStickPitch else null,
            stickYaw = if (stick) lastStickYaw else null,
            throttleLever = if (debugHeld && selfGrab?.id == GrabCatalog.throttleLever.id) leverOutput else null,
            grabbedObjectId = selfGrab?.takeIf { it.part.mode == GrabMode.SELF_LOCKING }?.ownerId,
        )
    }

    /**
     * 推进自锁定抓握（整件跟手 / 跟腕转）。
     *
     * @param hits 每只手本帧命中的部位（含即时与自锁定）
     * @param samples 每只手本帧的样本
     * @param nowSeconds 单调时钟（秒）
     */
    private fun updateSelfLock(
        hits: Map<Side, Candidate>,
        samples: Map<Side, CockpitHandSample>,
        nowSeconds: Double,
        ownerPartId: String?,
    ) {
        // 正在搬的那一件：**只有手势退出**才放开（设计 §4.7「一旦抓握，手势变化之前目标不变」）。
        // 不能用 `hits[side]` 续持：快速拖动时手一帧跨过判定壳，几何就会短暂判不中，
        // 按几何续持的观感就是"甩一下就掉"（2026-12-12 真机报的第 2 条）。
        val current = selfGrab
        if (current != null) {
            val side = selfHandSide
            val sample = side?.let { samples[it] }
            val stillHolding = side != null && sample != null && sample.fist
            if (!stillHolding) {
                hold.release()
                releaseSelf(recordLock = true)
                return
            }
            when (current.part.id) {
                GrabCatalog.joystickLever.id -> Unit
                GrabCatalog.throttleLever.id -> Unit
                else -> followSelf(current, side, sample)
            }
            return
        }
        // 还没搬：挑一只握着拳、命中自锁定部位的手去攒 3 s
        val candidate =
            selfCandidate(selfHandSide, hits, samples)
        if (candidate == null) {
            // 手不在了 / 松开 / 指向别处：把状态机拉回 IDLE，否则会停在 CHARGING 里等一只
            // 再也不回来的手（下次握拳时进度条会从半截开始）。
            hold.update(null, false, nowSeconds)
            selfHandSide = null
            return
        }
        val (side, hit) = candidate
        if (selfHandSide != null && selfHandSide != side) hold.release()
        val state = hold.update(hit.fixture.id, true, nowSeconds, ownerPartId)
        selfHandSide = side
        if (state.phase != GrabHold.Phase.GRABBED) return
        val sample = samples[side] ?: return
        selfGrab = hit.fixture
        selfHandOffsetM = handOffset(hit.fixture, sample.positionM)
        selfStartHandQuat = sample.rotation
        selfStartRootQuat = hit.fixture.rootQuat()
        Log.i(
            TAG_COCKPIT_GRAB,
            "COCKPIT-GRAB: 抓住 ${hit.fixture.id}（自锁定，${sideName(side)}）" +
                " 手=${sample.positionM?.describe() ?: "无"}",
        )
    }

    /**
     * 选一只去攒自锁定抓握的手。
     *
     * 只有**握着拳**的手才参与（自锁定是"握拳 3 s"，不是"手贴着"）。
     *
     * @param preferred 上一帧正在蓄力的那只手（没有则按右优先）
     * @param hits 本帧命中
     * @param samples 本帧手样（取握拳状态）
     * @return 手别 + 命中；没有可用的返回 `null`
     */
    private fun selfCandidate(
        preferred: Side?,
        hits: Map<Side, Candidate>,
        samples: Map<Side, CockpitHandSample>,
    ): Pair<Side, Candidate>? {
        val candidates = Side.entries.mapNotNull { side ->
            val hit = hits[side] ?: return@mapNotNull null
            if (samples[side]?.fist != true) return@mapNotNull null
            if (hit.fixture.part.mode != GrabMode.SELF_LOCKING) return@mapNotNull null
            side to hit
        }
        if (candidates.isEmpty()) return null
        return candidates.firstOrNull { it.first == preferred }
            ?: candidates.firstOrNull { it.first == Side.RIGHT }
            ?: candidates.first()
    }

    /** 自锁定整件：位置跟手（保持抓取瞬间的相对偏移）+ 姿态跟手腕转（1° 步进）。 */
    private fun followSelf(fixture: GrabFixture, side: Side?, sample: CockpitHandSample?) {
        val handPositionM = sample?.positionM
        if (handPositionM != null) {
            fixture.placeAt(
                Vec3(
                    handPositionM.x + selfHandOffsetM.x,
                    handPositionM.y + selfHandOffsetM.y,
                    handPositionM.z + selfHandOffsetM.z,
                ).toVector3(),
            )
        }
        val startRoot = selfStartRootQuat ?: return
        // 相对旋转按"手现在的姿态 · 手起点姿态⁻¹"算，再量化到 1°（用户 2026-12-08 补充）；
        // 手部旋转数据缺失时保持上一帧姿态，不要写回起点（否则会突然弹回）。
        val target = GrabRotation.following(startRoot, selfStartHandQuat, sample?.rotation) ?: return
        fixture.setQuat(target)
    }

    /** 放开自锁定整件（可选：把位姿写进存档）。 */
    private fun releaseSelf(recordLock: Boolean) {
        val fixture = selfGrab ?: return
        if (recordLock) {
            Log.i(TAG_COCKPIT_GRAB, "COCKPIT-GRAB: 放开 ${fixture.id}（已重新锁定）")
            saveLockedPose(fixture)
        }
        selfGrab = null
        selfHandSide = null
        selfHandOffsetM = Vec3.ZERO
        selfStartHandQuat = null
        selfStartRootQuat = null
    }

    /** 开始一只手的即时抓握。 */
    private fun startInstant(side: Side, fixture: GrabFixture, handM: Vec3?, currentLever: Float) {
        val grab =
            InstantGrab(
                side = side,
                fixture = fixture,
                startHandM = handM,
                startLever = currentLever.coerceIn(0f, 1f),
            )
        instantGrabs[side.ordinal] = grab
        Log.i(
            TAG_COCKPIT_GRAB,
            "COCKPIT-GRAB: 抓住 ${fixture.id}（即时，${sideName(side)}）" +
                " 手=${handM?.describe() ?: "无"}",
        )
        updateInstant(side, handM)
    }

    /** 推进一只手的即时抓握（按部件当前姿态投影位移）。 */
    private fun updateInstant(side: Side, handM: Vec3?) {
        val grab = instantGrabs[side.ordinal] ?: return
        val hand = handM ?: return
        val fixture = grab.fixture
        val rootRotation = fixture.rootQuat() ?: FlightQuat.IDENTITY
        when (fixture.part.id) {
            GrabCatalog.joystickLever.id -> {
                // 零点是**抓住那一刻**的手位（与推杆同一口径）：手在握把上必然偏离杆轴，
                // 拿杆轴当零点等于"抓住不动就给 0.16–0.48 的杆位"（审查 R4）。
                val zero = grab.startHandM ?: run { grab.startHandM = hand; return }
                val axes =
                    GrabLeverAxis.stickAxes(
                        zeroM = zero,
                        handM = hand,
                        rootRotation = rootRotation,
                        travelM = LEVER_TRAVEL_M,
                    )
                grab.pitch = axes.pitch
                grab.yaw = axes.yaw
            }
            GrabCatalog.throttleLever.id -> {
                val start = grab.startHandM ?: run { grab.startHandM = hand; return }
                grab.lever =
                    GrabLeverAxis.throttleLever(
                        startLever = grab.startLever,
                        startHandM = start,
                        handM = hand,
                        rootRotation = rootRotation,
                        travelM = com.spacetraveler.cockpit.CockpitThrottleMotion.TRAVEL_M,
                    )
            }
        }
    }

    /** 放开一只手的即时抓握。 */
    private fun releaseInstant(side: Side) {
        val grab = instantGrabs[side.ordinal] ?: return
        Log.i(TAG_COCKPIT_GRAB, "COCKPIT-GRAB: 放开 ${grab.fixture.id}（${sideName(side)}）")
        instantGrabs[side.ordinal] = null
    }

    /** 放开所有即时抓握。 */
    private fun releaseAllInstant() {
        for (side in Side.entries) instantGrabs[side.ordinal] = null
    }

    /** 一只手的样本 → 该部位判定用的手位（含房间平移修正）。 */
    private fun handOf(sample: CockpitHandSample, fixture: GrabFixture): Vec3? {
        val hand = sample.positionM ?: return null
        return handAdjust?.invoke(fixture.id, hand) ?: hand
    }

    /** 手 → 根实体的偏移（米）；缺手位 / 缺变换时退化为"零偏移"。 */
    private fun handOffset(fixture: GrabFixture, handPositionM: Vec3?): Vec3 {
        val position = fixture.positionM() ?: return Vec3.ZERO
        if (handPositionM == null) return Vec3.ZERO
        return Vec3(
            position.x - handPositionM.x,
            position.y - handPositionM.y,
            position.z - handPositionM.z,
        )
    }

    /**
     * 一只手的命中：手位姿可用时只看手与**该部位自己的近似壳**的重叠。
     *
     * 同时够到多个部位时交给 [GrabPartPriority]（即时全排在自锁定之前）。
     *
     * @param handPositionM 手球球心（米，Stage）
     * @param recordDiagnostics `true` = 同时写 `status` / `grab volume` 用的读数
     */
    private fun hitFixtureForHand(handPositionM: Vec3, recordDiagnostics: Boolean): Candidate? {
        if (recordDiagnostics) {
            lastGapM = Float.NaN
            lastShellPartId = null
            lastShells = emptyList()
            lastNearestPartId = null
            lastNearestGapM = Float.MAX_VALUE
        }
        val candidates = ArrayList<Candidate>(rig.grabFixtures().size)
        for (fixture in rig.grabFixtures()) {
            val shells = fixture.shellsM(leverMotion)
            val sample = handAdjust?.invoke(fixture.id, handPositionM) ?: handPositionM
            val gap = shells.minOfOrNull { it.gapM(sample) } ?: Float.MAX_VALUE
            if (recordDiagnostics && gap < lastNearestGapM) {
                lastNearestGapM = gap
                lastNearestPartId = fixture.id
            }
            if (gap > REACH_M) continue
            candidates += Candidate(fixture = fixture, gapM = gap, shells = shells)
        }
        if (candidates.isEmpty()) return null
        val chosenId = GrabPartPriority.pick(candidates.map { it.fixture.part })?.id
        val chosen = candidates.firstOrNull { it.fixture.id == chosenId } ?: return null
        if (recordDiagnostics) {
            lastGapM = chosen.gapM
            lastShellPartId = chosen.fixture.id
            lastShells = chosen.shells
        }
        return chosen
    }

    /** 调试 / 无手位时的射线命中（只看自锁定部位也没关系：即时部位没有输入可算）。 */
    private fun hitFixtureByRay(pointer: HudPointer?): GrabFixture? {
        if (pointer == null) return null
        val origin = pointer.originM.toDoubleVec3()
        val direction = pointer.direction.toDoubleVec3()
        var best: GrabFixture? = null
        var bestAlong = Double.MAX_VALUE
        for (fixture in rig.grabFixtures()) {
            val anchor = fixture.anchorM()?.toDoubleVec3() ?: continue
            if (!aimedAtGrabPoint(origin, direction, anchor, fixture.aimRadiusM().toDouble(), GRAB_MAX_DISTANCE_M)) continue
            val along = anchor - origin
            val alongDistance = along.length()
            if (alongDistance < bestAlong) {
                bestAlong = alongDistance
                best = fixture
            }
        }
        return best
    }

    /** 主手瞄准变化的日志（节流：只在变化时打一行）。 */
    private fun logAimed(hit: Candidate?) {
        val id = hit?.fixture?.id
        if (id == lastAimedId) return
        lastAimedId = id
        if (id != null) {
            Log.i(
                TAG_COCKPIT_GRAB,
                "COCKPIT-GRAB: 手贴到 $id（${hit!!.fixture.part.grabArea}，" +
                    "${if (hit.fixture.part.mode == GrabMode.INSTANT) "即时抓握" else "握拳 3 s 自锁定"}）",
            )
        }
    }

    /** 握拳但没够到：留一行读数（1 s 限频）。 */
    private fun logMissIfNeeded(
        hits: Map<Side, Candidate>,
        samples: Map<Side, CockpitHandSample>,
        nowSeconds: Double,
        handReport: (() -> String)?,
    ) {
        val missHand = Side.entries.firstOrNull { side ->
            val sample = samples[side] ?: return@firstOrNull false
            sample.fist && sample.positionM != null && hits[side] == null
        }
        if (missHand == null) {
            missProbe.reset()
            return
        }
        val hand = samples.getValue(missHand).positionM ?: return
        missProbe
            .take(nowSeconds) {
                GrabProbe.missLine(
                    handM = hand,
                    targetLabel = "座舱件（最近=${lastNearestPartId ?: "无"}）",
                    gapM = lastNearestGapM,
                    reachM = REACH_M,
                ) + (handReport?.let { " ${it()}" } ?: "")
            }
            ?.let { Log.i(TAG_COCKPIT_GRAB, it) }
    }

    /** 一行读数（`cockpit status` 追加）。 */
    fun describe(): String {
        val state = hold.state()
        val grabbedId = selfGrab?.id ?: state.partId ?: "—"
        val mode =
            when (selfGrab?.part?.mode ?: state.mode) {
                GrabMode.INSTANT -> "即时"
                GrabMode.SELF_LOCKING -> "自锁定"
                null -> "—"
            }
        val hands =
            Side.entries.joinToString(" ") { side ->
                val grab = instantGrabs[side.ordinal]
                "${sideName(side)}=${grab?.fixture?.id ?: "—"}"
            }
        return "抓握=${state.phase.name} 语义=$mode 目标=$grabbedId 进度=${
            String.format(Locale.US, "%.0f%%", state.progress * 100f)
        } 已锁定=${state.lockedPartId ?: "—"} 双手即时=$hands"
    }

    /**
     * 调试：直接抓起一个部位（跳过计时，走同一个状态机）。
     *
     * @param id 部位 id（`throttle.lever` / `joystick.lever` / `throttle` / `joystick` / `console`）
     */
    fun debugGrab(id: String): String {
        val fixture =
            rig.grabFixture(id)
                ?: return "COCKPIT-GRAB: 没有可抓握部位「$id」（可用：${
                    rig.grabFixtures().joinToString("/") { it.id }
                }）"
        val position = fixture.positionM() ?: return "COCKPIT-GRAB: $id 根实体没有变换，抓不动"
        selfGrab = fixture
        selfHandSide = null
        selfHandOffsetM = Vec3.ZERO
        selfStartHandQuat = null
        selfStartRootQuat = fixture.rootQuat()
        leverOutput = if (fixture.id == GrabCatalog.throttleLever.id) 0.5f else null
        lastStickPitch = 0f
        lastStickYaw = 0f
        hold.forceGrab(id)
        debugHeld = true
        return String.format(
            Locale.US,
            "COCKPIT-GRAB: 抓起 $id（%s）于 (%.3f, %.3f, %.3f)（调试后门，跳过计时）",
            if (fixture.part.mode == GrabMode.INSTANT) "即时部位" else "自锁定部位",
            position.x,
            position.y,
            position.z,
        )
    }

    /**
     * 调试：把手挪到某个位置（米，Stage 坐标的**增量**）。
     *
     * 走的是与真实抓握同一条"根实体位置 = 手位置 + 偏移"的路径，不是直接摆位。
     * 即时部位（杆 / 推杆）只改输出输入，不移动实体。
     */
    fun debugMove(deltaM: Vec3): String {
        val fixture = selfGrab ?: return "COCKPIT-GRAB: 没有抓住任何部位（先 cockpit grab <id>）"
        when (fixture.id) {
            GrabCatalog.joystickLever.id -> {
                lastStickPitch = (lastStickPitch + deltaM.z / LEVER_TRAVEL_M).coerceIn(-1f, 1f)
                lastStickYaw = (lastStickYaw + deltaM.x / LEVER_TRAVEL_M).coerceIn(-1f, 1f)
                return String.format(
                    Locale.US,
                    "COCKPIT-GRAB: 摇杆输入 → pitch=%.2f yaw=%.2f",
                    lastStickPitch,
                    lastStickYaw,
                )
            }
            GrabCatalog.throttleLever.id -> {
                val lever =
                    ((leverOutput ?: 0.5f) -
                        deltaM.z / com.spacetraveler.cockpit.CockpitThrottleMotion.TRAVEL_M).coerceIn(0f, 1f)
                leverOutput = lever
                return String.format(Locale.US, "COCKPIT-GRAB: 推杆杆位 → %.3f", lever)
            }
        }
        fixture.moveBy(deltaM.toVector3())
        val position = fixture.positionM() ?: return "COCKPIT-GRAB: ${fixture.id} 根实体没有变换"
        return String.format(
            Locale.US,
            "COCKPIT-GRAB: ${fixture.id} → (%.3f, %.3f, %.3f)",
            position.x,
            position.y,
            position.z,
        )
    }

    /**
     * 调试：把抓住的整件绕竖直轴转一个增量（度）。
     *
     * @param degrees 转角（度，正 = 逆时针俯视）
     */
    fun debugTurn(degrees: Float): String {
        val fixture = selfGrab ?: return "COCKPIT-GRAB: 没有抓住任何部位（先 cockpit grab <id>）"
        if (fixture.part.mode != GrabMode.SELF_LOCKING) {
            return "COCKPIT-GRAB: ${fixture.id} 是即时部位，不跟手旋转（只驱动关节）"
        }
        val current = fixture.rootQuat() ?: return "COCKPIT-GRAB: ${fixture.id} 根实体没有变换"
        val delta = FlightQuat.fromAxisAngle(Vec3.UP, Math.toRadians(degrees.toDouble()).toFloat())
        fixture.setQuat((delta * current).normalized())
        // 跟手旋转是按「相对抓握起点」算的（见 [followSelf]）：起点姿态不跟着改，
        // 下一帧就会把"手腕相对起点"的同一份转角重新写回去，把这次转角原样抹掉。
        if (selfGrab === fixture) selfStartRootQuat = fixture.rootQuat()
        return String.format(Locale.US, "COCKPIT-GRAB: ${fixture.id} 转过 %.1f°（已重新锁定）", degrees)
    }

    /** 调试：松手（物体留在原地并重新锁定）。 */
    fun debugRelease(): String {
        val id = selfGrab?.id ?: "—"
        debugHeld = false
        selfGrab?.let { saveLockedPose(it) }
        hold.release()
        selfGrab = null
        selfHandSide = null
        selfHandOffsetM = Vec3.ZERO
        selfStartHandQuat = null
        selfStartRootQuat = null
        leverOutput = null
        lastStickPitch = 0f
        lastStickYaw = 0f
        return "COCKPIT-GRAB: 松手 $id（物体留在原地，已重新锁定）"
    }

    /**
     * 调试：把抓握瞄准钉在一个部位上（`null` = 回到真实手位 / 射线）。
     *
     * 模拟器的假射线打不到抓握点（KB C37），没有这条入口就无法验证
     * 「握拳 = 抓住」这条产品路径。
     */
    fun debugAim(id: String?): String {
        if (id == null) {
            debugAimedId = null
            return "COCKPIT-GRAB: 调试瞄准已取消（回到真实手位 / 射线）"
        }
        val fixture =
            rig.grabFixture(id)
                ?: return "COCKPIT-GRAB: 没有可抓握部位「$id」（可用：${
                    rig.grabFixtures().joinToString("/") { it.id }
                }）"
        debugAimedId = fixture.id
        return "COCKPIT-GRAB: 调试瞄准 = ${fixture.id}（握拳即抓；`cockpit aim off` 取消）"
    }

    /** 当前抓在手上的部位 id（`null` = 没抓）；遮挡判定用 [grabbedObjectId] 更合适。 */
    fun forEachHeldPart(emit: (String, List<GrabShell>) -> Unit) {
        if (stowed || !isHolding()) return
        val motion = LeverShellMotion(
            slideOffsetM = rig.throttleSlideOffsetLocalM(),
            pivotM = rig.stickPivotLocalM(),
            tilt = rig.stickLeverTiltLocal() ?: FlightQuat.IDENTITY,
        )
        selfGrab?.let { emit(it.id, it.shellsM(motion)) }
        for (grab in instantGrabs) {
            val fixture = grab?.fixture ?: continue
            emit(fixture.id, fixture.shellsM(motion))
        }
    }

    fun grabbedId(): String? = selfGrab?.id ?: instantGrabs.firstNotNullOfOrNull { it?.fixture?.id }

    /** 当前蓄力 / 抓住的部位 id（含 `CHARGING` 阶段）；影子仲裁用它判"连续性"。 */
    fun activePartId(): String? =
        selfGrab?.id ?: hold.state().partId ?: instantGrabs.firstNotNullOfOrNull { it?.fixture?.id }

    /**
     * 影子仲裁候选（`docs/design/interaction-arbitration.md` §8 P0）：只读本帧算过的壳间隙，
     * 不推进状态机；没手 / 走指针路径时为 `null`。
     */
    fun snapshotOffer(): GrabOffer? {
        val id = selfGrab?.id ?: lastAimedId ?: hold.state().partId
        val gap = lastGapM
        if (id == null || gap.isNaN()) return null
        return GrabOffer(
            partId = id,
            moduleId = MODULE_ID,
            gapM = gap,
            insideReach = gap <= GRAB_HAND_RADIUS_M + GRAB_SHELL_SLACK_M,
        )
    }

    /** 当前抓在手上的**整件** id（即时部位不算"整件被抓"）；遮挡豁免用它。 */
    fun grabbedObjectId(): String? = selfGrab?.takeIf { it.part.mode == GrabMode.SELF_LOCKING }?.ownerId

    /**
     * 本帧判定真正用过的壳（`grab volume on` 的可视化层只读）。
     */
    fun debugShells(partId: String?): List<GrabShell> =
        if (partId != null && partId == lastShellPartId) lastShells else emptyList()

    /**
     * 本帧手到**最近**部位的读数（`cockpit status` / 日志用）。
     *
     * @return `最近=throttle 距=12.3cm`；本帧没算时为 `null`
     */
    fun nearestLine(): String? {
        val id = lastNearestPartId ?: return null
        if (!lastNearestGapM.isFinite() || lastNearestGapM == Float.MAX_VALUE) return null
        return String.format(Locale.US, "最近=%s 距=%.1fcm", id, lastNearestGapM * 100f)
    }

    /** 本帧即时抓握是否正在接管摇杆（宿主用来决定是否覆盖轴值）。 */
    fun isDrivingStick(): Boolean =
        (debugHeld && selfGrab?.id == GrabCatalog.joystickLever.id) ||
            instantGrabs.any { it?.fixture?.id == GrabCatalog.joystickLever.id }

    /** 是否正在抓任意部位（`advanceCockpitGearPlacement` 的互斥用）。 */
    fun isHolding(): Boolean = activePartId() != null

    /** 释放装配时清掉抓握状态（不写场景）。 */
    fun close() {
        debugHeld = false
        hold.release()
        selfGrab = null
        selfHandSide = null
        releaseAllInstant()
        leverOutput = null
    }

    /**
     * 手部数据源切换（调试手 `cabin hand off`）时松手：不让新数据源把整件拽走。
     *
     * 为什么需要：模拟器的"真实手"是一份**静态占位位姿**，与刚才那只注入的手没有关系。
     * 抓着东西切回去，下一帧跟手就会把整件搬到占位手的掌心并写进存档（BUG-0315）。
     */
    fun releaseForHandSourceChange() {
        if (debugHeld) return
        if (activePartId() == null) return
        Log.i(TAG_COCKPIT_GRAB, "COCKPIT-GRAB: 手部数据源切换 → 松手（停在当前位姿）")
        hold.release()
        releaseSelf(recordLock = true)
        releaseAllInstant()
    }

    /**
     * 一帧里的一个命中候选（部位 + 壳间隙 + 判定用过的壳）。
     */
    private data class Candidate(val fixture: GrabFixture, val gapM: Float, val shells: List<GrabShell>)

    /**
     * 一只手的即时抓握状态。
     *
     * @param side 手别
     * @param fixture 抓着的部位
     * @param startHandM 抓住那一刻的手位（推杆按相对位移算杆位）
     * @param startLever 抓住那一刻的杆位
     */
    private class InstantGrab(
        val side: Side,
        val fixture: GrabFixture,
        var startHandM: Vec3?,
        val startLever: Float,
    ) {
        /** 摇杆前后输入 `-1..1`（+1 = 回拉 / 抬头）。 */
        var pitch: Float = 0f

        /** 摇杆左右输入 `-1..1`（+1 = 右推）。 */
        var yaw: Float = 0f

        /** 推杆杆位 `0..1`；`null` = 不是推杆。 */
        var lever: Float? = null
    }

    private companion object {

        /**
         * 摇杆输入的满舵行程（米）：走 0.062 m 打满 ±1。
         *
         * 摇杆每轴最大偏转 18°，杆长 0.20 m ⇒ 杆头横移 `0.20 × sin18° ≈ 0.062 m`。
         */
        const val LEVER_TRAVEL_M: Float = 0.062f

        /**
         * 命中判据上限（米）：手球半径 + 物体侧外扩。
         */
        const val REACH_M: Float = GRAB_HAND_RADIUS_M + GRAB_SHELL_SLACK_M

        /** 仲裁候选的模块标识（影子探针按它分组，不参与排序）。 */
        const val MODULE_ID: String = "cockpit"

        /** 手别的人读名（日志用）。 */
        fun sideName(side: Side): String = if (side == Side.LEFT) "左手" else "右手"
    }
}

/** 日志标签：与项目其它模块同一串。 */
private const val TAG_COCKPIT_GRAB = "SpaceTraveler"

/**
 * 未命中读数的行首标签（与 `TABLET-GRAB` / `PORTHOLE-GRAB` 同一套格式）。
 */
private const val GRAB_PROBE_TAG = "COCKPIT-GRAB"
