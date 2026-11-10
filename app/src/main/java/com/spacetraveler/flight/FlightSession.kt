package com.spacetraveler.flight

import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.WarpTargetKind
import com.spacetraveler.warp.WarpAim
import com.spacetraveler.warp.WarpEvent
import com.spacetraveler.warp.WarpLocation
import com.spacetraveler.warp.WarpLanding
import com.spacetraveler.warp.LandingSite
import com.spacetraveler.warp.WarpPhase
import com.spacetraveler.warp.SystemBodyTargeting
import com.spacetraveler.warp.WarpTargeting
import com.spacetraveler.warp.WarpTransit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 一次驾驶会话：**飞行状态的唯一所有者**。
 *
 * ## 职责边界
 *
 * | 谁 | 做什么 |
 * | --- | --- |
 * | 平板驾驶台 / 未来的模拟操作台 | 只调用 [FlightControl] 的方法 |
 * | 帧循环（Compose `withFrameNanos` 等） | 每帧调一次 [tick] |
 * | 渲染 / HUD | 只读 [state]，**不写** |
 *
 * 这样"输入从哪来"和"状态怎么变"完全分开：换输入设备不用碰动力学，
 * 换动力学不用碰界面。
 *
 * ## 跃迁导航的三个持有者（都是本类，单一所有者）
 *
 * | 字段 | 说明 |
 * | --- | --- |
 * | `tierController` | 什么时候**想**升档 |
 * | [warp] | 对齐 / 充能 / 倒计时 / 抵达的时间线 |
 * | [location] | 飞船当前在宇宙的哪一层（决定捕获优先级） |
 *
 * 三者都由 [advanceBy] 独占推进，界面与渲染只读。
 *
 * ## 线程约定
 *
 * 所有方法都非线程安全，须在同一个线程（UI 线程）调用。[state] 是 `StateFlow`，
 * 其他模块可以安全订阅；但写只能发生在调用 [tick] / 各输入方法的那个线程。
 *
 * @param initialState 初始姿态与位置。组合根用"面朝银心"之类的方向构造后传进来，
 *   本类不认识任何天文概念
 * @param clock 单调时钟（纳秒），默认 [System.nanoTime]。单测可注入固定值
 * @param targeting 跃迁目标检索器；`null` = 没有星表（此时没有锁定、没有倒计时，
 *   升档仍然按 M2 的规则即时发生）
 * @param initialLocation 开局时飞船所处的宇宙层级（默认团外深空）
 * @param arrivalReadiness 抵达前的**天体就绪探针**：给他一个落点，返回"窗外天体装好了没有"。
 *   `null` = 不设门（单测与无渲染场景），此时倒计时只按剩余时间走。
 *   组合根接上它之后，倒计时与到站都会等目标天体加载完成（见 [WarpTransit.awaitingTargetLoad]）
 */
class FlightSession(
    initialState: FlightState = FlightState(),
    private val clock: () -> Long = { System.nanoTime() },
    private val targeting: WarpTargeting? = null,
    initialLocation: WarpLocation = WarpLocation(),
    private val arrivalReadiness: ((LandingSite) -> Boolean)? = null,
) : FlightControl {

    /** 合并输入的持有者；对外只暴露 [FlightControl] 的方法。 */
    private val inputState = FlightInputState()

    /**
     * 档位状态机。**唯一所有者**：只有 [advanceBy] 会推进它。
     *
     * 放在会话里而不是界面里：档位是飞行状态的一部分，切走面板、重开界面都不该丢。
     */
    private val tierController = TierController()

    /** 跃迁时间线。**唯一所有者**：只有 [advanceBy] 会推进它。 */
    val warp: WarpTransit = WarpTransit()

    /** 飞船当前所处的宇宙层级。抵达跃迁目标后由 [advanceBy] 改写。 */
    var location: WarpLocation = initialLocation
        private set

    /**
     * **仅调试摆位用**：直接改写层级。
     *
     * 层级平时只有 [advanceBy] 能写（"我到哪了"必须与抵达记录同时更新）。
     * 调试摆位没有经历抵达，却又必须有层级 —— 否则超巡积分与目标捕获会整段跳过。
     * 产品路径不该调用它；调用点只有 `PortholeEditorHost` 的 `DEBUG_START_NEAR_PLANET`。
     *
     * @param newLocation 摆位后飞船所在的层级
     */
    fun forceLocationForDebug(newLocation: WarpLocation) {
        location = newLocation
    }

    /**
     * 升档是否被锁（天体干扰范围内，见 `SurfaceProximity.blocksUpshift`）。
     *
     * 判定放在组合根：只有它知道系内超巡船位与各天体半径（"我在哪"的另一半在这里）。
     * 本类只接受结果，**降档不受这个标志影响** —— 它挡的是"再次加速"，不是"减速"。
     */
    var upshiftLocked: Boolean = false
        private set

    /**
     * 由组合根每帧写一次升档锁。
     *
     * 与"强制退超巡"共用同一个高度阈值：进来就强制降档，在范围内就一直不许升回去，
     * 否则玩家一次推杆就能把强制降档抵消掉。要升档必须**飞出这个高度**。
     *
     * @param locked `true` = 本帧禁止升档
     */
    fun setUpshiftLocked(locked: Boolean) {
        upshiftLocked = locked
    }

    /**
     * 是否正处在**天体干扰范围**内（最近天体物理半角 ≥ 72.5°，带锁存）。
     *
     * 与 [upshiftLocked] 有意分开：逃逸锥内升档已放行，但"仍在干扰范围内"
     * 这件事没有变 —— 导航辅助线（黄色虚线圈）就是按它显隐的。
     */
    var surfaceInterference: Boolean = false
        private set

    /**
     * 船头是否落在**逃逸锥**内（背对天体 60° 全角）。
     *
     * 干扰范围内为 `true` 时允许重新升档；导航圈要靠它判断"当前是否已在锥内"
     * （锥内可以把圈画得更亮一圈，或改成实线确认）。
     */
    var escapeConeAligned: Boolean = false
        private set

    /**
     * 由组合根每帧写一次天体干扰 / 逃逸锥读数。
     *
     * @param active 是否处在本帧的干扰范围内
     * @param escapeAligned 船头是否背对天体（[active] 为 `false` 时恒为 `false`）
     */
    fun setSurfaceInterference(active: Boolean, escapeAligned: Boolean) {
        surfaceInterference = active
        escapeConeAligned = active && escapeAligned
    }

    /**
     * 最近一次**抵达**的目标；`null` = 还没到过任何地方。
     *
     * ## 为什么必须留一份
     *
     * [arriveAtTarget] 会先 `warp.reset()`（时间线与目标一起清掉），
     * 组合根随后想知道"我刚才跳到哪了"就只剩这一个来源 ——
     * 没有它，抵达后无法生成 / 显示那个行星系的天体。
     *
     * 停在超巡阶段时它保持不变（玩家还停在那儿），直到下一次抵达改写。
     *
     * ## 与 [lastLanding] 的区别
     *
     * 这里记的是**锁定的那个目标**（可能是星系团 / 星系）；真正落到的行星系在
     * [lastLanding] 里。组合根要"显示窗外有什么"时必须读 [lastLanding] ——
     * 按团去生成窗外天体，会画出一个玩家并不在里面的团核心。
     */
    var arrivedTarget: WarpTarget? = null
        private set

    /**
     * 最近一次**抵达**的落点（落在哪个行星系、离中心天体多远）。
     *
     * `null` 有三种含义，调用方要区分：
     * - 还没退出过跃迁（[lastWarpEventValue] 也没有退出类事件）；
     * - 刚才是**空中退出**（没到目标就跳出）：虚空里没有任何行星系；
     * - 抵达了目标但那片结构里没有成员（星表缺失），无从取落点。
     *
     * 只有"抵达"会写它；空中退出会把它清成 `null`，并且**同一时刻**已经写进
     * [location] —— 两者不会出现"落点变了、层级没变"的中间态。
     */
    var lastLanding: LandingSite? = null
        private set

    /**
     * 尚未被组合根取走的抵达记录（先进先出，跨子步不丢）。
     *
     * ## 为什么不能用 `WarpEvent.ARRIVED`、也不能只记"最后一次"
     *
     * `WarpEvent` 是**一次性**的：`advanceBy` 每帧开头把它清成 `NONE`，一帧只留最后一次。
     * 而一帧内可能推进多次（调试钻取的压缩帧，或将来任何固定步长细分）：
     * 中间那次抵达的事件会被下一次子步清掉，组合根于是**完全错过**那个目标 ——
     * 实测就是这样漏掉了星系团与星系两次抵达（只有落在最后子步的行星系被处理）。
     *
     * 只记"最后一次"也不够：星系团 → 星系 → 行星系可以落在同一帧里，
     * 那样中间两层永远拿不到自己的天体层，连日志都看不出来到过。
     *
     * 所以按**发生顺序排队**，由组合根 [drainArrivals] 取走；取走前不丢、不覆盖。
     * 写入方只有 [arriveAtTarget]（唯一所有者），读取方只有组合根。
     *
     * 存 [ArrivalRecord] 而不是裸目标：停靠姿态必须在抵达那一刻抓，
     * 帧末读到的速度可能已经重新加过速（见该类的类注释）。
     */
    private val pendingArrivals = ArrayDeque<ArrivalRecord>()

    /**
     * 尚未被组合根取走的**空中退出**记录（先进先出）。
     *
     * 与 [pendingArrivals] 分开两条队列，是因为两者对窗外的后果相反：
     * 抵达要**装上**新天体层，空中退出要**清掉**旧天体层。合成一条会让组合根
     * 每次都要先判类型，而"清空"这一步最容易被漏掉 —— 漏了的表现是
     * 玩家在星际虚空里仍看得见刚才那个恒星系的行星。
     *
     * ## 同一帧内两种记录的顺序
     *
     * 一条路径不可能在同一帧里既抵达又空中退出：空中退出必须已经处在跃迁途中，
     * 而抵达会 `warp.reset()`；重新入档又要 3 s 充能（远超单帧上限）。
     * 所以两条队列各取各的，不需要跨队列排序。
     */
    private val pendingVoidExits = ArrayDeque<VoidExitRecord>()

    private val mutableState = MutableStateFlow(initialState)

    /** 当前飞行状态。渲染层订阅它，不要直接轮询 [FlightSession]。 */
    val state: StateFlow<FlightState> = mutableState.asStateFlow()

    /** 上一帧的时间戳（纳秒）；`null` 表示还没走过第一帧。 */
    private var previousFrameNanos: Long? = null

    /** 最近一次**真正生效**的档位迁移；`null` = 还没迁移过。 */
    private var lastTierTransition: TierTransition? = null

    /**
     * 被跃迁充能挂起的档位迁移。
     *
     * "非跃迁 → 跃迁"这一跳要先对齐 0.6 s + 充能 3 s，这期间档位必须停在旧档
     * （否则刚推到底就入档，3 秒充能等于没有）。所以迁移在这里暂存，
     * 充能完成（[WarpEvent.CHARGE_COMPLETE]）时才真正应用。
     *
     * 记的是**迁移对象**而不是单独一个档位：日志与 HUD 都需要"从哪一档到哪一档"。
     */
    private var suspendedTransition: TierTransition? = null

    /**
     * 当前锁定目标已经"飞过"了多少光年。
     *
     * 剩余距离 = `目标距离 − 已飞距离`。用**累加**而不是读世界坐标：
     * 宇宙尺度上位置会丢精度（ADR-0003 §4），而速度 × dt 的累加是标量运算。
     */
    private var travelledLightYears: Double = 0.0

    /** 最近一次跃迁事件（日志 / HUD 提示用）。 */
    private var lastWarpEvent: WarpEvent = WarpEvent.NONE

    /**
     * 当前行星系里可锁定的星体（恒星 + 行星）。
     *
     * 由组合根在**抵达行星系**时注入（`setSystemBodies`），抵达别的层级时清空。
     * 星体不在跃迁目标表里（它们是抵达后现场摊出来的，见 `SystemBodyTargets.kt`），
     * 所以单独存放在会话里：会话是"当前锁什么"的唯一所有者。
     */
    private var systemBodies: List<WarpTarget> = emptyList()

    /**
     * 上一次星体表里的 id 集合，只用来判断"是不是真的换了一批星体"。
     *
     * 不能拿 [systemBodies] 本身比结构相等：同一批星体的方向与距离每帧都在变
     * （见 [setSystemBodies] 的注释），那样每帧都会被判成换表，锁定一帧就被清掉。
     */
    private var systemBodyIds: Set<String> = emptySet()

    /**
     * 自动对准跃迁目标的**起始姿态**；`null` = 当前没有在做自动对准。
     *
     * 为什么记起始姿态而不是每帧增量：对准要求"0.6 s 内**必定**转到目标方向"。
     * 逐帧增量会受帧率影响（丢帧时转不到位，目标开始充能了船头还偏着），
     * 而"起始姿态 → 目标姿态 × 进度"是与帧率无关的表达式，
     * 进度由 [WarpTransit.alignProgress] 给出（它按时间算）。
     */
    private var alignmentStartAttitude: FlightQuat? = null

    /**
     * **抵达前的落点预告**：还要 [ARRIVAL_PRELOAD_LEAD_SECONDS] 秒以内到站时算出，
     * 告诉组合根"接下来会落到哪个行星系"，让它先把天体装好。
     *
     * `null` = 还早 / 不在跃迁中 / 没有落点语义（星表缺失）。
     * 只读：由 [advanceBy] 每帧重算，组合根据此**提前**生成天体层；
     * 生成好之后通过 `arrivalReadiness` 探针回报，倒计时才允许出现。
     */
    var predictedLanding: LandingSite? = null
        private set

    /**
     * 这一帧**船头正对着的可锁定候选**（只读；不写进 [warp]）。
     *
     * ## 为什么候选与锁定要分开
     *
     * 2026-11-08 负责人要求：**导航球不再自动锁定**，只有平板飞行控制界面上
     * 点了"锁定"按钮才真的锁。所以"指哪儿"这件事仍然每帧算（平板上要显示这行：
     * 船头对着谁），但**结果只读** —— 写进 `warp.target` 就是自动锁定。
     *
     * 判据与旧的自动锁定完全一致（本系星体 8° 锥 → 上层结构 8° 锥 + 60° 兜底），
     * 所以"点了按钮锁到的"与"界面上显示的那一行"永远是同一个目标。
     *
     * `null` = 视野里没有可锁定目标（按钮要禁用）。
     */
    var headingCandidate: WarpAim? = null
        private set

    /** 候选是不是"还锁得上"：相位为 `IDLE` 时才能改主意（见 [lockHeadingCandidate]）。 */
    val canLockHeadingCandidate: Boolean
        get() = headingCandidate != null && warp.phase == WarpPhase.IDLE


    /**
     * 本帧是否刚刚退出过跃迁（抵达 / 错过 / 主动取消）。
     *
     * 退出后档位被强制落在超巡，但**这一帧不再判档**：否则同一帧里
     * `SUPERCRUISE → SUBLIGHT` 会紧跟着发生，"拉一次杆"变成"连降三档"，
     * 与设计里"降档一次只走一档"不符。
     */
    private var exitedWarpThisFrame: Boolean = false

    override fun press(operation: FlightOperation) {
        inputState.press(operation)
    }

    override fun release(operation: FlightOperation) {
        inputState.release(operation)
    }

    override fun releaseAll() {
        inputState.releaseAll()
    }

    override fun setAxis(axis: FlightAxis, value: Float) {
        inputState.setAxis(axis, value)
    }

    override fun setThrottle(fraction: Float) {
        inputState.setThrottle(fraction)
    }

    override fun setThrottleLever(position: Float) {
        inputState.setThrottleLever(position)
    }

    override fun throttleLever(): Float = inputState.throttleLever()

    /**
     * 换档（调试 / 落点 / 异常恢复用）。
     *
     * 正常流程由 [TierController] 在 [advanceBy] 里决定，**产品代码不要自己调它**
     * ——绕过状态机会让"何时升档"有两处真相。
     *
     * @param tier 新档位
     */
    fun setTier(tier: ThrottleTier) {
        val wasHigher = tier.ordinal < tierController.tier.ordinal
        tierController.force(tier)
        inputState.setTier(tier)
        // 降档（或被强制落到更低档）要立刻把速度归 0，理由见 resetForwardSpeedOnDownshift
        if (wasHigher) {
            mutableState.value = resetForwardSpeedOnDownshift(mutableState.value)
        }
    }

    override fun tier(): ThrottleTier = tierController.tier

    /**
     * 把前进速度**立刻归零**（不动档位、不动杆位）。
     *
     * ## 为什么不能靠 [setTier]
     *
     * [setTier] 只在**降档**时归零（`wasHigher` 分支）。表面刷回时若玩家已经在亚光速，
     * 再调一次 `setTier(SUBLIGHT)` 是同档调用 → 速度原样保留 → 下一帧继续推进 →
     * 再刷回，观感是"贴着球面磨"而不是撞停。所以撞停必须走这条显式通道。
     *
     * @see resetForwardSpeedOnDownshift
     */
    fun haltForwardSpeed() {
        mutableState.value = resetForwardSpeedOnDownshift(mutableState.value)
    }

    /**
     * 越界档"按住"升档的进度（`0..1`）。
     *
     * HUD 可以把它画成升档进度条：玩家推到底之后需要按住
     * [TierController.OVERDRIVE_DWELL_SECONDS]，没有任何反馈会让人以为杆失灵。
     */
    fun overdriveHoldFraction(): Float = tierController.overdriveHoldFraction()

    /** 当前锁定的跃迁目标；`null` = 8° 瞄准锥与 60° 兜底锥里都没有可捕获目标。 */
    fun warpTarget(): WarpTarget? = warp.target

    /**
     * 换掉"本系可锁定的星体"表（抵达行星系 / 抵达别的层级时由组合根调用）。
     *
     * 换表时**立刻作废**当前的星体锁：旧系统的那颗星还挂在锁定里的话，
     * HUD 会显示一个已经飞过去的方向，而且下一次"没有目标"的判定要等到玩家拉杆。
     * 上层结构目标的锁不受影响（它们与新系统无关）。
     *
     * ## "换表"只按 id 集合判，不按整条记录判
     *
     * 组合根在**巡航 / 到站流程里每帧都会调一次**（星体方向与距离随船位变化，
     * 必须每帧刷新才能让锁定方向与视直径跟着动）。若按结构相等判"换表"，
     * 每帧都算换表 → 玩家刚在导航页 / HUD 里锁上的行星下一帧就被清掉
     * （BUG-0018：日志上表现为"注视锁定"后 25 ms 出现"清空（所在=恒星系旁）"）。
     *
     * 所以这里只比较 **id 集合**：id 集合没变 = 同一批星体、只是距离 / 方向刷新，
     * 锁必须留着；id 集合变了 = 真的换了系统（或天体生成结果变了），才作废。
     *
     * @param bodies 新的星体表（主星在前、行星在后）；空列表 = 不在任何系统旁
     */
    fun setSystemBodies(bodies: List<WarpTarget>) {
        val replaced =
            bodies.size != systemBodyIds.size ||
                bodies.any { body -> body.id !in systemBodyIds }
        if (replaced) {
            systemBodyIds = bodies.mapTo(LinkedHashSet(bodies.size)) { body -> body.id }
        }
        systemBodies = bodies
        if (!replaced) return
        if (warp.target?.kind?.isCelestialBody == true) {
            warp.setTarget(null)
            lastAim = null
        }
    }

    /**
     * 本系可锁定星体的**只读快照**（主星在前、行星在后）。
     *
     * 数据源与瞄准锁定是**同一份**列表（[SystemBodyTargeting.acquire] 用的就是它），
     * 所以平板导航页列出来的行与"指过去能锁到的那颗"永远一致 ——
     * 界面若自己再从行星系生成一遍，两边的顺序或命名只要差一点就会出现
     * "列表第 2 行点下去锁到了第 3 颗"。
     *
     * @return 星体表；空列表 = 不在任何行星系旁
     */
    fun systemBodyList(): List<WarpTarget> = systemBodies

    /**
     * 从列表**直接锁定**一个目标（平板导航页点一行时走这里）。
     *
     * ## 为什么不是"把船头转过去再等它进入瞄准锥"
     *
     * 玩家在列表里点了一行，意图就是"锁它"，让船自己转过去会突然改变飞行姿态；
     * 而瞄准锥只产出**候选**、从不写锁定（见 [refreshHeadingCandidate]），
     * 所以直接写锁定是唯一的确定做法。转向仍由玩家自己用轮盘完成，
     * HUD 与舷窗边缘箭头会指出"往哪转"。
     *
     * 守卫沿用 [WarpTransit.setTarget]：只在 `IDLE` 生效（对齐 / 充能 / 跃迁中不能改主意）。
     *
     * @param target 要锁定的目标（本系星体或上层结构）
     * @return 是否真的锁上了；`false` = 相位不允许，或锁的就是同一个
     */
    fun lockTarget(target: WarpTarget): Boolean {
        if (!warp.setTarget(target)) return false
        // 换目标等于重新开始计航程：旧目标上累计的距离对新目标没有意义
        travelledLightYears = 0.0
        lastAim = null
        return true
    }

    /**
     * 最近一次捕获的详情（角距、是否兜底）。
     *
     * HUD / 日志用：`angularDistanceDegrees` 告诉玩家"目标其实偏了 5°"，
     * `viaFallback` 告诉他是瞄准锥里锁到的还是兜底检索锁到的。
     * 只读 —— 锁定的真值在 [warp]。
     */
    var lastAim: WarpAim? = null
        private set

    /**
     * 当前输入快照的**只读视图**。
     *
     * 只给 HUD 与调试日志用（验证"滑块位置 → 前后输入"这条链路）。
     * 业务逻辑不要据此反推状态——状态的真值在 [state]。
     */
    fun inputSnapshot(): FlightInput = inputState.snapshot()

    /**
     * 推进一帧，按内部时钟算 dt。
     *
     * 第一次调用只记录时间戳、不推进（没有上一帧就没有 dt）。
     * 帧间隔异常（切后台回来）由 [FlightDynamics.MAX_STEP_SECONDS] 截断。
     *
     * @return 推进后的状态（与 [state] 相同，方便调用方直接用）
     */
    fun tick(): FlightState {
        val now = clock()
        val previous = previousFrameNanos
        previousFrameNanos = now
        if (previous == null) return mutableState.value
        val deltaSeconds = (now - previous).toFloat() / 1_000_000_000f
        return advanceBy(deltaSeconds)
    }

    /**
     * 用显式 dt 推进一帧（单测、回放、固定步长驱动用）。
     *
     * ## 顺序很重要（每一步都在修一个具体的坑）
     *
     * 1. **先锁定目标**：没有目标时在 8° 瞄准锥里扫一次，锥内没有就退到 60° 兜底锥。
     *    锁定之后就**不再扫**
     *    —— 每帧重扫会让目标在锥边缘反复跳，HUD 上的目标名一直在变。
     * 2. **再推跃迁时间线**：充能完成的瞬间才允许入档，所以这一步必须在判档之前。
     * 3. **再判档**：充能 / 对齐期间**跳过**，否则同一根杆每帧都会重新触发升档，
     *    3 秒充能会被无限续命。判档用**上一帧的实际速度**（M2 的既有规则）。
     * 4. **最后积分**：档位与目标都已确定，交给纯函数 [FlightDynamics.step]。
     *
     * @param deltaSeconds 距上一帧的秒数
     * @return 推进后的状态
     */
    fun advanceBy(deltaSeconds: Float): FlightState {
        var current = mutableState.value
        if (deltaSeconds > 0f) {
            lastWarpEvent = WarpEvent.NONE
            exitedWarpThisFrame = false

            // 判档前的档位：用来判断本帧是否发生了**降档**（降档要重标定速度，见下）
            val tierBeforeAdvance = tierController.tier

            // ---- ① 船头候选（只读：每帧重算"船头对着谁"，**不自动锁定**）----
            // 锁定只发生在玩家点平板上的"锁定"按钮时（见 lockHeadingCandidate）。
            refreshHeadingCandidate(current)

            // ---- ② 拉回推力杆 = 取消跃迁（必须在推进时间线之前）----
            current = cancelWarpIfLeverPulledBack(current)

            // ---- ③ 跃迁时间线 ----
            // 落点预告必须在推时间线**之前**算：`tick` 要用它判"目标天体就绪了没有"，
            // 而就绪与否决定倒计时能不能出现（见 `WarpTransit.awaitingTargetLoad`）
            predictedLanding = predictedLandingFor(current)
            current = advanceWarp(current, deltaSeconds)

            // ---- ③.5 自动对准：船头平滑转到已锁定的目标方向 ----
            current = applyWarpAlignment(current)

            // ---- ④ 档位 ----
            // 抵达退出窗口里**冻结档位与航程**：此刻飞船已经在目标门口，10 秒只是
            // "退出的机会窗口"。若继续推进，满油门的玩家会在这 10 秒里升档到更大一级
            // 结构（目标被换掉），或者飞出 10 秒的距离 —— 两种都与"已经到站"矛盾。
            val holdingAtArrival = warp.isWithinCaptureWindow
            if (!holdingAtArrival) advanceTier(current, deltaSeconds)

            // ---- ⑤ 记录本次跃迁飞过的距离（供下一帧算剩余时间）----
            if (!holdingAtArrival) accumulateTravelledDistance(current, deltaSeconds)

            // ---- ⑥ 降档后清零前进速度（必须在积分之前）----
            // 档位只是"换一把尺子"：降档后杆位算出的目标速度落在**新档**范围内，
            // 但当前速度还带着旧档的量级（实测 1.2×10²⁰ km/s）。不清零的话，
            // 斜坡要用新档的加速度去追这个目标 —— 亚光速档 1153 km/s² 追 1.2e20 km/s
            // 需要 1×10¹⁷ 秒；更糟的是这个量级下连 `Double` 的 ULP（16384）都大于
            // 亚光速档的每帧步长（115），速度会**逐位冻结**。
            // 表现就是"巡航速度无法下降到低速"。
            //
            // 降档的语义是"回到这一档重新起步"（负责人 2026-11-01 明确）：
            // **速度归 0，然后按杆当前所在位置加速 / 减速**。杆停在降档档位时
            // `holdsForwardSpeed` 会让速度保持在 0 不动。
            // 升档方向**不清零**：那是设计意图（杆位重解释 ⇒ 立刻更快），由斜坡冲上去。
            val shouldResetSpeed = tierController.tier.ordinal < tierBeforeAdvance.ordinal
            if (shouldResetSpeed) {
                current = resetForwardSpeedOnDownshift(current)
                mutableState.value = current
            }
        }
        val next = FlightDynamics.step(current, inputState.snapshot(), deltaSeconds)
        mutableState.value = next
        return next
    }

    /**
     * 重算"船头对着的可锁定目标"（[headingCandidate]），**不写锁定状态**。
     *
     * ## 顺序：本系星体 → 上层结构（负责人 2026-11-01 明确要求）
     *
     * | 档位 | 先看什么 | 锥内没有时 |
     * | --- | --- | --- |
     * | 亚光速 / 行星系超巡 | **本系星体**（恒星 / 行星，8° 锥） | 退到上层结构（恒星系 / 星系 / 团） |
     * | 跃迁三档 | 只认上层结构 | — |
     *
     * 为什么跃迁档不认星体：跃迁落点必须落在**三层结构之一**（落点决定"我在哪一层"），
     * 星体只是锁定与显示。到了跃迁档还保留星体候选的话，
     * "点锁定"会锁到一颗行星上 —— 那里没有落点语义。
     *
     * ## 为什么每帧都算，却仍然不是"自动锁定"
     *
     * 2026-11-08 负责人要求：导航球不再自动锁定，只有平板上的"锁定"按钮才真的锁。
     * 于是"指哪儿"（本函数）与"锁谁"（[lockHeadingCandidate]）被拆开：
     * 每帧算的是**只读候选**，界面拿它显示"船头朝向：X"并决定按钮是否可用。
     *
     * 判据与旧的自动锁定完全一致（本系星体 8° 锥 → 上层结构 8° 锥 + 60° 兜底），
     * 所以"按钮锁到的"与"界面上显示的那一行"永远是同一个目标。
     *
     * 单次检索约 0.1 ms（全量约 9 千个目标，每个一次点积），每帧一次可以接受。
     *
     * @param current 当前状态（只读，用来取船头方向）
     */
    private fun refreshHeadingCandidate(current: FlightState) {
        // 跃迁档不认星体：落点只有三层结构（见上）
        val allowCelestialBodies = !tierController.tier.isJump
        val heading = current.headingDirection()
        if (allowCelestialBodies && location.isAtSystem) {
            val bodyAim = SystemBodyTargeting.acquire(heading, systemBodies)
            if (bodyAim != null) {
                headingCandidate = bodyAim
                return
            }
        }
        val finder = targeting
        if (finder == null) {
            headingCandidate = null
            return
        }
        headingCandidate = finder.acquire(heading, location)
    }

    /**
     * 把当前候选**锁定**下来（平板飞行控制界面的"锁定"按钮走这里）。
     *
     * ## 为什么按钮要读候选而不是自己再算一遍
     *
     * 再算一遍就是第二份判据：界面显示的是 A（它算的），锁上的会变成 B（这里算的），
     * 两边任何一点差异（朝向取的时刻不同、星体表刷新过）都是"点了锁定却锁到别的东西"。
     * 所以候选只有 [refreshHeadingCandidate] 一个产出点，按钮只做写入。
     *
     * ## 守卫
     *
     * 入档用 [WarpTransit.setTarget] 自己的守卫：只在 `IDLE` 生效（对齐 / 充能 / 跃迁中
     * 不能改主意）。这也是 [canLockHeadingCandidate] 里那条相位判断的由来。
     *
     * @return 是否真的锁上了；`false` = 没有候选，或相位不允许换锁
     */
    fun lockHeadingCandidate(): Boolean {
        val candidate = headingCandidate ?: return false
        if (!lockTarget(candidate.target)) return false
        lastAim = candidate
        return true
    }

    /**
     * 推力杆拉回降档区 = 取消进行中的跃迁。
     *
     * 对齐 / 充能 / 跃迁途中都算。没有这条，"推到底等 3 秒"就没有反悔的路：
     * 杆已经拉到最下，界面还写着"跃迁中"，看起来像控件失灵。
     *
     * 取消后落**超巡**（方案 §7.1：退出跃迁不能落在亚光速），
     * 想继续降到亚光速得再拉一次 —— 这样"取消跃迁"与"降档"不会在同一次拖拽里连锁发生。
     *
     * ## 为什么返回状态
     *
     * 取消会改速度（跃迁余速要重标定到超巡）与层级（跃迁途中取消 = 空中退出）。
     * 旧实现只写 `mutableState.value`，帧末的 [FlightDynamics.step] 又用本帧开头的
     * `current` 覆盖回去 —— 于是"退出跃迁时的重标定"从未生效。所以把结果一路传回去。
     *
     * @param current 本帧的状态
     * @return 取消后的状态（没有取消时原样返回）
     */
    private fun cancelWarpIfLeverPulledBack(current: FlightState): FlightState {
        if (!warp.isChargingUp && !warp.isInTransit) return current
        if (!ThrottleLever.isDownshiftRequested(inputState.tier(), inputState.throttleLever())) return current
        return if (abortWarp()) mutableState.value else current
    }

    /**
     * 推进跃迁时间线并处理一次性事件。
     *
     * @param current 当前状态
     * @param deltaSeconds 本帧秒数
     * @return 事件处理后的状态（抵达 / 错过会退回超巡并改写速度，必须把结果传回去）
     */
    private fun advanceWarp(current: FlightState, deltaSeconds: Float): FlightState {
        val event = warp.tick(deltaSeconds, remainingSecondsToTarget(current), targetBodiesReady())
        if (event == WarpEvent.NONE) return current
        lastWarpEvent = event
        return when (event) {
            WarpEvent.CHARGE_COMPLETE -> {
                // 充能完成：把挂起的那个迁移真正应用上去。
                // 必须**同时**写进 tierController：只写 inputState 会让状态机的 tier 停在旧档，
                // 下一帧 advanceTier 又从旧档判一次升档，等于同一跳发生两次。
                suspendedTransition?.let { transition ->
                    tierController.force(transition.to)
                    inputState.setTier(transition.to)
                    lastTierTransition = transition
                }
                suspendedTransition = null
                current
            }

            // 到站：按杆位判"减速到站"还是"没减速直接飞过去"（负责人 2026-11-01）
            WarpEvent.ARRIVED ->
                if (ThrottleLever.isOverdrive(inputState.throttleLever())) {
                    // 还在越界档 = 还想更快，等于没减速 → 越过目标，保持跃迁中。
                    // 越过后**不自动重锁**更大一级结构（2026-11-08 全手动锁定）：
                    // 目标留在原处（HUD 会显示"在后方"），要不要换目标由玩家点按钮决定。
                    warp.markOvershot()
                    current
                } else {
                    arriveAtTarget(current, warp.target)
                }

            // 充能中目标就飞过去了：**没有入档**，飞船一步都没走。
            // 所以不落点、不改层级，只把时间线与挂起的迁移收掉（方案 §7.1）
            WarpEvent.MISSED -> {
                warp.reset()
                travelledLightYears = 0.0
                alignmentStartAttitude = null
                exitWarpToSupercruise(current)
            }

            WarpEvent.ABORTED, WarpEvent.NONE -> current
        }
    }

    /**
     * 自动对准：把船头从 [alignmentStartAttitude] 平滑转到目标方向。
     *
     * ## 只在对准 / 充能 / 跃迁途中生效
     *
     * 这三段里船的"姿态"不是玩家的操作，而是跃迁程序的一部分 ——
     * 否则目标在 30° 外时，玩家一边推杆一边还在转向，充能 3 秒里船头能飘走 10°，
     * 抵达时就"没停在恒星正面"。
     *
     * ## 为什么把角速度清零
     *
     * 对准是**位置控制**，不是速度控制：留着上一帧的偏航角速度会让 [FlightDynamics.step]
     * 在 slerp 结果上再叠一次惯性旋转，转到位之后还在慢慢漂。
     *
     * @param current 当前状态
     * @return 姿态已对准的状态；不在对准段时原样返回
     */
    private fun applyWarpAlignment(current: FlightState): FlightState {
        val start = alignmentStartAttitude ?: return current
        val target = warp.target ?: return current
        val progress =
            when (warp.phase) {
                WarpPhase.ALIGNING -> warp.alignProgress
                WarpPhase.CHARGING, WarpPhase.TRANSIT -> 1f
                else -> return current
            }
        return current
            .withShipAttitude(FlightQuat.slerp(start, FlightQuat.facing(target.direction), progress))
            .copy(
                yawRateRadPerSecond = 0f,
                pitchRateRadPerSecond = 0f,
                rollRateRadPerSecond = 0f,
            )
    }

    /**
     * 抵达前的落点预告（还要 [ARRIVAL_PRELOAD_LEAD_SECONDS] 秒以内才给）。
     *
     * 复用 [WarpLanding.siteForArrival]，与真正到站时算的是**同一个纯函数** ——
     * 两处各写一份必然漂移，而漂移的表现是"预先加载了一个行星系、真到了另一个"。
     *
     * @param current 当前状态（取船头方向，边缘成员的选择依赖它）
     * @return 落点；还早 / 不在跃迁途中 / 没有落点语义时返回 `null`
     */
    private fun predictedLandingFor(current: FlightState): LandingSite? {
        if (warp.phase != WarpPhase.TRANSIT || warp.overshot) return null
        val target = warp.target ?: return null
        val remaining = remainingSecondsToTarget(current) ?: return null
        if (remaining > ARRIVAL_PRELOAD_LEAD_SECONDS) return null
        return WarpLanding.siteForArrival(target, current.headingDirection(), targeting?.targets.orEmpty())
    }

    /**
     * 目标位置的天体是否已经就绪（组合根通过 `arrivalReadiness` 探针回报）。
     *
     * 三种"算就绪"的情况：
     * - 没接探针（单测、无渲染）：不设门；
     * - 还没有落点预告（还早，倒计时本来也不会出现）；
     * - 那片结构里没有成员（星表缺失）：没有天体可加载，门对空对象没有意义。
     *
     * @return 是否允许进入抵达倒计时 / 判到站
     */
    private fun targetBodiesReady(): Boolean {
        val probe = arrivalReadiness ?: return true
        val landing = predictedLanding ?: return true
        return probe(landing)
    }

    /**
     * 判档并应用迁移；对齐 / 充能期间整个跳过。
     *
     * 跃迁**途中**不跳过：方案 §4 的状态图里"越过目标后仍在越界档"就是继续升档的入口
     * （跃迁档之间升档不重新充能）。到远处星系团必须这么升两次，
     * 否则永远停在 JUMP_SYSTEM，倒计时根本走不到。
     *
     * @param current 当前状态（取上一帧的实际速度判档）
     * @param deltaSeconds 本帧秒数：升档要"在越界档按住"满
     *   [TierController.OVERDRIVE_DWELL_SECONDS] 才发生，没有 dt 就没法累计
     */
    private fun advanceTier(current: FlightState, deltaSeconds: Float) {
        if (warp.isChargingUp) return
        // 刚退出跃迁的这一帧不判档：档位已被强制落在超巡，再判一次会同一帧继续降/升
        if (exitedWarpThisFrame) return
        val transition =
            tierController.advance(
                leverPosition = inputState.throttleLever(),
                forwardSpeedKmPerSecond = current.velocity.forwardKmPerSecond.toDouble(),
                deltaSeconds = deltaSeconds,
                upshiftBlocked = upshiftLocked,
            )
        if (!transition.changed) return

        // **逃逸锥只放行到超巡**：跃迁档起跳前会自动对准目标（`applyWarpAlignment`），
        // 船头被转向目标后就不再"背对天体"，逃逸锥当帧失效 → 又被打回亚光速并中止跃迁。
        // 实测 2026-11-03：贴地背对恒星推到越界档，5 s 后船头被转到 30.7° 偏离，规则自锁。
        if (surfaceInterference && escapeConeAligned && transition.to.isJump) {
            tierController.force(transition.from)
            return
        }

        // "非跃迁 → 跃迁"且**已经手动锁定**目标：先对齐 + 充能，档位挂起。
        // 没锁目标就升不了跃迁档（充能要求 `warp.hasTarget`）——这是"全手动锁定"的直接后果：
        // 推满油门而没锁目标时，档位只停在超巡，不再替玩家自动挑一个目标。
        if (transition.requiresCharge) {
            // 星体只能锁定、不能当跃迁落点（`WarpTargetKind.isCelestialBody`）。
            // 目标仍是星体时这一跳不成立，而且**不替玩家换目标**（全手动锁定）：
            // 让档位停在原处，HUD 上那行"已锁定 X（星体，不参与跃迁）"就是原因说明。
            //
            // 必须把 tierController 拨回原档：`advance()` 在返回前已经改了自己的 tier，
            // 只 `return` 会让"控制器在跃迁档、输入层在超巡"两处真相不一致
            // （与上面逃逸锥那一支同一个处理）。
            if (warp.target?.kind?.isCelestialBody == true) {
                tierController.force(transition.from)
                return
            }
            if (warp.hasTarget && warp.begin(requiresCharge = true)) {
                tierController.force(transition.from)
                inputState.setTier(transition.from)
                suspendedTransition = transition
                // 记录对准的起点：0.6 s 后再从"当时船头"线性转到目标方向就晚了，
                // 必须在这一刻冻结起始姿态
                alignmentStartAttitude = current.shipAttitude
                return
            }
        }
        inputState.setTier(transition.to)
        lastTierTransition = transition
    }

    /**
     * 降档时把前进速度**直接归 0**（负责人 2026-11-01 明确的行为）。
     *
     * ## 为什么是 0 而不是"新档杆位的目标速度"
     *
     * 旧实现把速度重标定成"新档杆位对应的目标速度"。跨档时那不成立：
     * 降档瞬间杆还停在越界档（玩家刚把杆拉回来，第一秒还在降档档位附近），
     * 于是旧实现会给出一个"新档满速"的速度，读起来像"降档反而加速"。
     *
     * 负责人给的语义是**重新起步**：
     *
     * > 从恒星系巡航降档到低速的瞬间，速度应该为 0，然后根据油门当前位置加速 / 减速
     * > （油门在降档档位时，则保持速度不变）。
     *
     * 所以这里只做一件事：把前进分量归 0。接下来由 [FlightDynamics.step] 按杆位
     * 加速 / 减速；杆停在降档档位时 `FlightInput.holdsForwardSpeed` 会让它保持不动。
     *
     * ## 为什么必须"直接置 0"而不是"让斜坡降下来"
     *
     * 档位之间差 4–6 个数量级。斜坡的加速度上限按**新档**量程取
     * （`referenceMagnitude / FULL_RAMP_SECONDS`），所以从旧档的速度降到新档的目标
     * 需要的时间与"跨档倍数 ÷ 2.6 s"同量级 —— 实测 1.2×10²⁰ km/s 降到 0 要 10¹⁷ 秒。
     *
     * 而且这个量级上**连 `Double` 都表示不出亚光速档的减速步长**
     * （`Double` ULP@1.2×10²⁰ = 16384 km/s，步长只有 115 km/s），
     * 所以"靠斜坡慢慢降"在数值上根本不成立，速度表现为**逐位冻结**。
     *
     * ## 只改前进分量
     *
     * 平移分量的量程固定在巡航速度的 35%，不随档位变，所以不用动。
     *
     * @param state 当前状态
     * @return 前进分量已归 0 的新状态
     */
    private fun resetForwardSpeedOnDownshift(state: FlightState): FlightState =
        state.copy(velocity = state.velocity.copy(forwardKmPerSecond = 0.0))

    /**
     * 退出跃迁时把前进速度**重标定**到新档（不归 0）。
     *
     * 与 [resetForwardSpeedOnDownshift] 的区别是**语义**，不是实现细节：
     *
     * | 事件 | 速度怎么变 | 为什么 |
     * | --- | --- | --- |
     * | 降档（玩家拉杆） | 归 0，再按杆位起步 | 降档 = 回到这一档重新起步 |
     * | 退出跃迁（抵达 / 错过 / 取消） | 落到超巡档杆位的目标速度 | 跃迁是"到站"，不该把速度清成 0 让玩家以为掉进静止 |
     *
     * 两者的共同点：**都必须当场改**，不能交给斜坡 —— 跨档量级差太大，斜坡在数值上不成立
     * （推导见 [resetForwardSpeedOnDownshift]）。
     *
     * @param state 当前状态
     * @return 前进分量已换成"当前档杆位对应的目标速度"的新状态
     */
    private fun rescaleSpeedToTier(state: FlightState): FlightState {
        val input = inputState.snapshot()
        val targetForward = (input.targetForwardSpeedKmPerSecond ?: 0f).toDouble()
        return state.copy(velocity = state.velocity.copy(forwardKmPerSecond = targetForward))
    }

    /**
     * 累加"已经飞过的光年数"，供下一帧算剩余时间。
     *
     * 只累加前进分量：后退与平移不缩短到目标的距离。
     *
     * @param current 当前状态
     * @param deltaSeconds 本帧秒数（与动力学同样截断，保证两边用同一个 dt）
     */
    private fun accumulateTravelledDistance(current: FlightState, deltaSeconds: Float) {
        val target = warp.target ?: return
        if (!warp.isInTransit && !warp.isChargingUp) return
        val forwardKmPerSecond = current.velocity.forwardKmPerSecond.toDouble()
        if (forwardKmPerSecond <= 0.0) return
        val delta = deltaSeconds.coerceAtMost(FlightDynamics.MAX_STEP_SECONDS).toDouble()
        val lightYears = forwardKmPerSecond / ThrottleTier.KILOMETERS_PER_LIGHT_YEAR * delta
        travelledLightYears = (travelledLightYears + lightYears).coerceAtMost(target.distanceLightYears)
    }

    /**
     * 到目标还剩多少秒。
     *
     * @param current 当前状态（取前进速度）
     * @return 剩余秒数；没有目标 / 不在前进时返回 `null`（"不知道"与"到站了"必须能区分）
     */
    private fun remainingSecondsToTarget(current: FlightState): Double? {
        val target = warp.target ?: return null
        val forwardKmPerSecond = current.velocity.forwardKmPerSecond.toDouble()
        if (forwardKmPerSecond <= 0.0) return null
        val lightYearsPerSecond = forwardKmPerSecond / ThrottleTier.KILOMETERS_PER_LIGHT_YEAR
        val remainingLightYears = (target.distanceLightYears - travelledLightYears).coerceAtLeast(0.0)
        return remainingLightYears / lightYearsPerSecond
    }

    /**
     * **抵达**目标：被某个行星系捕获 → 停在它的中心天体旁 → 退出到超巡。
     *
     * ## 落点规则（负责人 2026-11-01 澄清 + 补充）
     *
     * 只有**抵达导航目标**才会被捕获。速度太高，在超大型结构的中心位置跳出跃迁
     * 是不可能的，飞船是"扎进引力海绵后逐级减速、被边缘行星系捕获"的。所以：
     *
     * | 锁定目标 | 落到哪 |
     * | --- | --- |
     * | 行星系 | 它本身 |
     * | 星系 | 它边缘（最外那一圈）里与航向夹角最小的成员行星系 |
     * | 星系团 | 它边缘的成员星系 → 那个星系边缘的行星系 |
     *
     * 半路退出**不**走这里（那时飞船在虚空里，见 [exitWarpToVoid]）。
     * 解算在 [WarpLanding] 里（纯函数，可单测），本类只负责"写层级 + 摆姿态 + 排队"。
     *
     * ## 什么时候才会被捕获（负责人 2026-11-01）
     *
     * "到站"只是剩余时间归零，**不等于**被捕获：速度太高时飞船会直接穿过去。
     * 所以有两条入口：
     *
     * | 入口 | 条件 |
     * | --- | --- |
     * | 到站时不在越界档（松过油门） | `WarpEvent.ARRIVED` 且杆位 ≤ [ThrottleLever.TRAVEL_ZONE_END] |
     * | 倒计时窗口内主动拉杆 | [WarpTransit.isWithinCaptureWindow] 为真（"提前减速跳出"） |
     *
     * 反之，到站时仍在越界档 → `WarpTransit.markOvershot()`，越过目标继续飞。
     *
     * ## 落点做什么
     *
     * 1. 更新所在层级（[location]，四级链条的来源）；
     * 2. 船头**正对中心天体**：它出现在视野正中，玩家一眼能看出"我到了"；
     * 3. 三轴速度归零：停在中心天体旁，而不是以跃迁余速刷过去；
     * 4. 退出到超巡（铁律 §7.1）。
     *
     * ## 为什么落点要在这里算，而不是组合根算
     *
     * `FlightSession` 是"我在哪"的唯一所有者（[location] 与它必须同时更新）。
     * 让组合根算完再回写会出现"落点变了、层级没变"的中间态，
     * 而下一帧的目标检索就按层级判优先级 —— 中间态会让它锁错层级。
     *
     * @param current 抵达前的状态
     * @param target 抵达的目标（可能来自 `warp.target`，也可能是"倒计时窗口内拉杆"时先抢下来的那份）
     * @return 停靠姿态的状态
     */
    private fun arriveAtTarget(current: FlightState, target: WarpTarget?): FlightState {
        if (target == null) return exitWarpToSupercruise(current)
        val landing =
            WarpLanding.siteForArrival(target, current.headingDirection(), targeting?.targets.orEmpty())
        // 层级：有落点按落点写；没有落点（那片结构里没有成员）就按目标层级写
        location = landing?.location ?: targeting?.locationAfterArrival(target) ?: location
        lastLanding = landing
        arrivedTarget = target
        warp.reset()
        travelledLightYears = 0.0
        // 对齐态与目标一起清掉：不清的话下一帧 applyWarpAlignment 会拿旧目标继续转
        alignmentStartAttitude = null
        predictedLanding = null
        val exited = exitWarpToSupercruise(current)
        val docked = dockAtTarget(exited, landing?.centerDirection ?: target.direction)
        // 排进抵达队列：组合根靠它装窗外天体。没有落点也要记（星表缺失时不装天体，
        // 但"到过哪一层"的日志要能对上）
        if (pendingArrivals.size >= MAX_PENDING_ARRIVALS) pendingArrivals.removeFirst()
        // 停靠姿态在这里就记下来：本帧后面还可能继续推进（油门没松会重新加速），
        // 帧末读到的速度已经不是"到站那一刻"的了
        pendingArrivals.addLast(ArrivalRecord(target = target, dockedState = docked, landing = landing))
        return docked
    }

    /**
     * **空中退出**：没到导航目标就脱离跃迁，飞船停在虚空（负责人 2026-11-01 补充）。
     *
     * > 未到达导航目标时退出，当前跃迁速度不足以抵达下一个行星系，所以停在半路虚空。
     * > 星系跃迁同理：星系与星系之间是大片虚空。
     *
     * 三件事：
     *
     * 1. 层级按"退出时的跃迁档能跨到哪一级"截断（[WarpLanding.voidLocationFor]）：
     *    行星系跃迁 → `团 / 星系`，星系跃迁 → `团`，团跃迁 → 全空；
     * 2. 姿态**不动**：玩家是"跳过"还是"停在半路看一眼"，由他自己决定，这里不替他转向；
     * 3. 速度落到超巡区间（[exitWarpToSupercruise] 的重标定）：跃迁余速是 `1e20 km/s` 量级，
     *    不重标定就再也降不下来。
     *
     * [lastLanding] 清成 `null`：虚空里没有任何落点，留着上一处会让组合根以为还在那儿。
     *
     * @param current 退出前的状态
     * @param target 原本锁定的目标；玩家主动取消时为 `null`
     * @return 退出后的状态（速度已重标定，姿态未变）
     */
    private fun exitWarpToVoid(current: FlightState, target: WarpTarget?): FlightState {
        // 必须在 exitWarpToSupercruise 之前取档位：那里会把档位强制改成超巡
        val crossing = crossingLevelOf(tierController.tier)
        val voidLocation = WarpLanding.voidLocationFor(location, crossing)
        location = voidLocation
        lastLanding = null
        warp.reset()
        travelledLightYears = 0.0
        alignmentStartAttitude = null
        predictedLanding = null
        val exited = exitWarpToSupercruise(current)
        if (pendingVoidExits.size >= MAX_PENDING_ARRIVALS) pendingVoidExits.removeFirst()
        pendingVoidExits.addLast(VoidExitRecord(target = target, state = exited, location = voidLocation))
        return exited
    }

    /**
     * 跃迁档 → 它正在跨越的层级（虚空层级截断用）。
     *
     * 跃迁档与"跨到哪一级"是一一对应的：行星系跃迁跨恒星系之间、星系跃迁跨星系之间、
     * 团跃迁跨团之间。超巡不是跃迁档，理论上不会出现在跃迁途中；真出现时按最小的一级算
     * （起码不丢星系这一层信息）。
     *
     * @param tier 退出时的档位
     */
    private fun crossingLevelOf(tier: ThrottleTier): WarpTargetKind =
        when (tier) {
            ThrottleTier.SUBLIGHT, ThrottleTier.SUPERCRUISE, ThrottleTier.JUMP_SYSTEM ->
                WarpTargetKind.PLANETARY_SYSTEM
            ThrottleTier.JUMP_GALAXY -> WarpTargetKind.GALAXY
            ThrottleTier.JUMP_CLUSTER -> WarpTargetKind.GALAXY_CLUSTER
        }

    /**
     * 停靠姿态：船头正对目标、三轴速度与角速度全部归零。
     *
     * 速度归零是负责人 2026-11-01 明确要求的"跃迁跳出时停靠到恒星附近"：
     * 跃迁是"到站"，到站就该停住；想继续飞由玩家自己推杆。
     *
     * @param state 退出跃迁后的状态
     * @param targetDirection 目标方向（天球单位方向，Stage 坐标）
     */
    private fun dockAtTarget(state: FlightState, targetDirection: Vec3): FlightState =
        state.withShipAttitude(FlightQuat.facing(targetDirection)).copy(
            velocity = FlightVelocity.ZERO,
            yawRateRadPerSecond = 0f,
            pitchRateRadPerSecond = 0f,
            rollRateRadPerSecond = 0f,
        )

    /**
     * 退出跃迁并落到超巡档。**任何**退出路径都走这里（抵达 / 空中退出 / 取消 / 错过）。
     *
     * 不允许"退出跃迁 = 停在亚光速"：跃迁落点必然在行星系尺度外，
     * 亚光速在那里等于被困住（方案 §7.1）。空中退出也是超巡 ——
     * 负责人明确要求"落在虚空（行星系巡航速度）"。
     *
     * ## 为什么不动推力杆
     *
     * 杆是**玩家的手**：把杆收回零点等于替玩家松手。
     * - 主动取消时最明显：玩家刚把杆拉到最下想停，杆却被弹回半档，等于"越停越快"；
     * - 抵达时同理：想继续深入下一层（杆在越界档）与想留下观察（杆收回行程）是两种意图，
     *   由玩家自己决定。
     *
     * 想停的入口是「全停」按钮与杆本身，不是跃迁退出逻辑。
     *
     * ## 为什么返回状态而不是就地改 [state]
     *
     * 本函数由 [advanceBy] 在**帧中间**调用，此时帧内的 `current` 还没写回 `state`。
     * 旧实现直接改 `mutableState.value`，随后帧末的 [FlightDynamics.step] 又用旧速度
     * 覆盖了它 —— 于是"退出跃迁时重标定速度"实际从未生效，
     * 跃迁档的 1e20 km/s 会被原样带进超巡档（数值上再也降不下来）。
     *
     * @param state 退出前的状态
     * @return 档位已落到超巡、速度已重标定（或停靠归零）的状态
     */
    private fun exitWarpToSupercruise(state: FlightState): FlightState {
        val wasHigher = tierController.tier.ordinal > ThrottleTier.SUPERCRUISE.ordinal
        tierController.force(ThrottleTier.SUPERCRUISE)
        inputState.setTier(ThrottleTier.SUPERCRUISE)
        suspendedTransition = null
        // 这条迁移不是状态机判出来的，是"抵达 / 取消"直接宣布的：
        // 留着上一次的迁移对象会让日志写出"原因=越界升档、判定速度=1.8e18"这种假因果关系
        lastTierTransition = null
        exitedWarpThisFrame = true
        alignmentStartAttitude = null
        // 从跃迁档落回超巡：速度还带着跃迁量级（可达 10²⁰ km/s），必须重标定到超巡区间，
        // 否则同样会"永远降不下来"。见 rescaleSpeedToTier。
        return if (wasHigher) rescaleSpeedToTier(state) else state
    }

    /**
     * 主动退出跃迁（玩家把推力杆拉回 / 按确认键）。
     *
     * ## 三种取消，后果不同（负责人 2026-11-01 补充）
     *
     * | 取消时在哪 | 飞船动过没有 | 处理 |
     * | --- | --- | --- |
     * | 对齐 / 充能中 | **没有**（那只是准备动作，档位都还没切） | 原地不动：不落点、不改层级，只落回超巡 |
     * | 跃迁途中、**倒计时窗口内**且没越过 | 动过，但已经减速到位 | **被捕获**：正常落点 + 停靠（这就是"减速到站"的动作） |
     * | 跃迁途中、其它时刻（半路 / 越过之后） | 动过 | 空中退出：层级按档位截断，速度重标定到超巡（[exitWarpToVoid]） |
     *
     * 旧实现把前两种都当"被某个边缘行星系捕获"（充能中反悔也会瞬移），
     * 又把半路取消也算成捕获 —— 两个方向都错。
     *
     * @return 是否真的取消了一个进行中的跃迁
     */
    fun abortWarp(): Boolean {
        // 先抓住取消前的相位、目标与窗口：`warp.abort()` 会把它们全部清掉
        val current = mutableState.value
        val phaseBeforeAbort = warp.phase
        val targetBeforeAbort = warp.target
        val captureOnExit = warp.isWithinCaptureWindow
        if (!warp.abort()) return false
        lastWarpEvent = WarpEvent.ABORTED
        predictedLanding = null
        mutableState.value =
            when {
                captureOnExit -> arriveAtTarget(current, targetBeforeAbort)
                phaseBeforeAbort == WarpPhase.TRANSIT ->
                    // 取消时记的是**原本要跳向谁**（越过之后它已经在身后了）
                    exitWarpToVoid(current, targetBeforeAbort)
                // 还没入档：一步都没走。清掉挂起的迁移与对齐态即可
                else -> exitWarpToSupercruise(current)
            }
        return true
    }

    /**
     * 清掉当前锁定目标（下一次 [advanceBy] 会重算"船头候选"）。
     *
     * 用于"目标已不再可见"这类情况；跃迁进行中调用无效（不能中途改主意）。
     *
     * @return 是否真的清掉了
     */
    fun clearWarpTarget(): Boolean {
        if (!warp.setTarget(null)) return false
        travelledLightYears = 0.0
        lastAim = null
        return true
    }

    /**
     * 最近一次档位迁移（界面提示 / 日志用）；还没迁移过时是 `null`。
     *
     * 只读：迁移由 [advanceBy] 内部决定，外部**不能**据此改档位。
     */
    fun lastTierTransition(): TierTransition? = lastTierTransition

    /** 最近一次跃迁事件（日志用）。 */
    fun lastWarpEventValue(): WarpEvent = lastWarpEvent

    /**
     * 取走自上次调用以来发生的全部抵达（按发生先后排序），并清空内部队列。
     *
     * 组合根每帧推进完调用一次即可：一个压缩帧里连到三层，会一次拿到三条记录，
     * 逐条展示 / 记日志，不会像 `WarpEvent` 那样被后来的子步覆盖。
     * 每条记录都带**抵达那一刻**的停靠姿态，用它判断"停住没有"才不会被后续子步误导。
     *
     * @return 这一帧内的抵达记录；没有则返回空列表（空表示"这帧没到站"）
     */
    fun drainArrivals(): List<ArrivalRecord> {
        if (pendingArrivals.isEmpty()) return emptyList()
        val drained = pendingArrivals.toList()
        pendingArrivals.clear()
        return drained
    }

    /**
     * 取走自上次调用以来发生的全部**空中退出**记录，并清空内部队列。
     *
     * 组合根拿到它必须做一件事：**清掉窗外上一处抵达的天体层**
     * （`clearSkyBodies` / `setSystemBodies(emptyList())`）。
     * 不清的话，飞船已经在星际虚空里高速飞行，窗外还挂着刚才那个恒星系的行星。
     *
     * @return 这一帧内的空中退出记录；没有则返回空列表
     */
    fun drainVoidExits(): List<VoidExitRecord> {
        if (pendingVoidExits.isEmpty()) return emptyList()
        val drained = pendingVoidExits.toList()
        pendingVoidExits.clear()
        return drained
    }

    /**
     * 直接设置**天球**姿态（推杆复位 / 调试 / 跃迁对准用）。速度与位置不变。
     *
     * 语义是 `A`（船体 → 天球），实现走 [FlightState.withShipAttitude]：
     * 只有 `R` 变、`Δ`（模型在房间里的姿态）不变 —— 这是 [FlightState.skyRotation] 的
     * 唯一写入路径（ADR-0015 §2.2）。抓握标定请用 [setModelAttitude]。
     */
    fun resetShipAttitude(attitude: FlightQuat) {
        mutableState.value = mutableState.value.withShipAttitude(attitude)
    }

    /**
     * 直接设置**舱室标定**图像 `Δ`（抓握拖动 / `nav anchor rot` 用）。速度与位置不变。
     *
     * 只改 [FlightState.modelAttitude]，`R`（窗外星空）一个字节都不动，`A = R⁻¹Δ` 自动跟着变。
     * 这是 `Δ` 的唯一入口：用它做"转向"会让窗外星空一动不动，玩家看到的是模型自己拧。
     */
    fun setModelAttitude(attitude: FlightQuat) {
        mutableState.value = mutableState.value.withModelAttitude(attitude)
    }

    /** 清空累计位移与速度（"回到出发线"，星空不受影响）。 */
    fun resetPosition() {
        mutableState.value = mutableState.value.copy(
            velocity = FlightVelocity.ZERO,
            positionMeters = Vec3.ZERO,
        )
    }

    private companion object {
        /**
         * 抵达队列上限。
         *
         * 正常一帧最多跨三层（星系团 → 星系 → 行星系），超过它说明组合根没在取
         * （例如场景重建期间没人调 [drainArrivals]）。这时丢最早的：更早的层级
         * 在视觉上早已被后来的覆盖，留着只会无界增长。
         */
        const val MAX_PENDING_ARRIVALS = 8

        /**
         * 提前多少秒开始算落点预告（让组合根预加载目标天体）。
         *
         * 30 s 比 10 s 倒计时窗口宽：生成 + 装天体要在倒计时**开始之前**完成，
         * 否则"倒计时已经跑了 3 秒，窗外才开始出现行星"。
         */
        const val ARRIVAL_PRELOAD_LEAD_SECONDS = 30.0

        /**
         * 平滑步进曲线 `3t² − 2t³`（`t` 已夹紧到 `0..1`）。
         *
         * 用于船头对准：线性 slerp 起步与收尾都是"硬拐"，观感像被一只手拧过去；
         * smoothstep 两端速度为零，读起来是"转向程序自己慢慢转过去"。
         *
         * @param fraction 线性进度 `0..1`
         * @return 缓动后的进度 `0..1`
         */
        fun smoothstep(fraction: Float): Float {
            val t = fraction.coerceIn(0f, 1f)
            return t * t * (3f - 2f * t)
        }
    }
}
