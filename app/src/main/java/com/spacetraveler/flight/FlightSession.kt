package com.spacetraveler.flight

import com.spacetraveler.math.IntergalacticOffset
import com.spacetraveler.math.UniversalPosition
import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.RenderTier
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.WarpTargetKind
import com.spacetraveler.warp.WarpAim
import com.spacetraveler.warp.WarpEvent
import com.spacetraveler.warp.WarpLocation
import com.spacetraveler.warp.WarpLanding
import com.spacetraveler.warp.LandingSite
import com.spacetraveler.warp.ApproachPhase
import com.spacetraveler.warp.LegBudget
import com.spacetraveler.warp.LegCommand
import com.spacetraveler.warp.LegLoadStage
import com.spacetraveler.warp.LegPacingPlanner
import com.spacetraveler.warp.LegPhase
import com.spacetraveler.warp.LegRun
import com.spacetraveler.universe.LoadTimeEstimator
import com.spacetraveler.warp.WarpPhase
import com.spacetraveler.warp.SystemBodyTargeting
import com.spacetraveler.warp.WarpDescent
import com.spacetraveler.warp.WarpDistanceDescent
import com.spacetraveler.warp.WarpTargeting
import com.spacetraveler.warp.WarpTransit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.drive.ThrottleLever
import com.spacetraveler.drive.TierTransition
import com.spacetraveler.drive.SpeedBand
import com.spacetraveler.drive.TierShiftReason
import com.spacetraveler.drive.TierController
import com.spacetraveler.math.FlightQuat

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
 * @param inputFilter 输入装饰链：每帧把"输入源合并出来的 [FlightInput]"过一遍再交给动力学。
 *   默认恒等。**唯一的产品用途**是停靠输入闸（组合根传入 `DockedInputGate.apply`），
 *   见 [`docs/design/autopilot.md`](../../../../../../../docs/design/autopilot.md) §1.1。
 *   做成装饰器而不是在 [advanceBy] 里写 `if (docked)`：闸的门槛（锁谁、保什么速度）
 *   要有单测，而本类的职责是"推进状态"，不是"决定能不能动"。
 */
class FlightSession(
    initialState: FlightState = FlightState(),
    private val clock: () -> Long = { System.nanoTime() },
    targeting: WarpTargeting? = null,
    initialLocation: WarpLocation = WarpLocation(),
    private val arrivalReadiness: ((LandingSite) -> Boolean)? = null,
    private val inputFilter: (FlightInput) -> FlightInput = { it },
    /**
     * **层级 → 全局位置**的解析器（由组合根注入）；默认 `null` = 不做解析。
     *
     * ## 为什么是回调而不是在会话里算
     *
     * "在星图上的哪一点"要问星表 / 手写行星系表 / 星图宇宙，这三样都在组合根手里。
     * 会话只负责在**层级变空的那一帧**问一次，然后把结果记成团外锚点（见 [voidAnchorLy]）。
     * 把星图塞进 flight 包会违反分层（ADR-0008），而让组合根"事后补锚点"又会漏路径
     * —— 越界（`crossGalaxyBoundary`）与跃迁半路退出（`exitWarpToVoid`）是两个不同的入口。
     *
     * @param location 变空**之前**的层级（调用方保证此时还解析得出来）
     * @return 全局位置（光年，原点 = 银心）；解析不出返回 `null`
     */
    private val chartPositionLyOf: (WarpLocation) -> UniversalPosition? = { null },
    private val inSky: (FlightState) -> FlightState = { it },
    private val chartAxis: (Vec3) -> Vec3 = { it },
    private val bearingsAt: (WarpLocation, UniversalPosition?) -> ((WarpTarget) -> WarpTarget?)? = { _, _ -> null },
) : FlightControl {

    /**
     * 跃迁目标检索器（2026-11-16 起可变）。
     *
     * 星图锁定的目标可能不在抽样目标表里（星表 3.8 万群，表里只有 800 群），
     * 锁定时通过 [addWarpTargets] **按需补表**。其他逻辑仍按"构造时的快照"读，
     * 唯一的写入口就是那个方法。
     */
    private var targeting: WarpTargeting? = targeting
    private var aimSource: WarpTargeting? = null
    private var aimProjection: ((WarpTarget) -> WarpTarget?)? = null
    private var projectedAims: WarpTargeting? = null

    /** 航向候选、锁定和自动驾驶使用同一航段。落点与结构关系继续查原目录。 */
    fun legTo(target: WarpTarget): WarpTarget {
        if (target.kind.isCelestialBody) return target
        return bearingsAt(location, intergalacticPositionLy())?.invoke(target) ?: target
    }

    private fun aimFinder(): WarpTargeting? {
        val source = targeting ?: return null
        val projection = bearingsAt(location, intergalacticPositionLy()) ?: return source
        if (source !== aimSource || projection !== aimProjection) {
            projectedAims = source.seenFrom(location) { projection(it) ?: it }
            aimSource = source
            aimProjection = projection
        }
        return projectedAims
    }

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

    /**
     * 飞船当前所处的宇宙层级。抵达跃迁目标后由 [advanceBy] 改写。
     *
     * ## 初值必须过一次 [WarpHierarchy.coherent]
     *
     * 层级在构造时就定死，来源有两个：默认开局与**盘上的旧存档**（[FlightSaveCodec] 原样读回三个 id）。
     * 旧存档里可能是"太阳系挂在程序化星系下"（2026-12-06 负责人反馈的信息页 / 定位页互相否定），
     * 而 `location` 只有本类能写 —— 所以修在这里，组合根不必再包一层。
     */
    var location: WarpLocation = WarpHierarchy.coherent(initialLocation)
        private set

    /**
     * 停靠在**没有内部目标**的星系 / 星系团旁时，那个结构的目标 id；`null` = 没有停靠结构。
     *
     * ## 为什么必须单独一个字段（不能从 [location] 推）
     *
     * [location] 只记"在哪个团 / 哪个星系里"，而"停在团旁"与"在团内自由飞"在层级上**完全相同**
     * （都是 `clusterId != null && galaxyId == null`）。关闭「开启虚拟天体」之后，真实数据模式
     * 的终点会停在团 / 星系本身上 —— 那时窗外该画的是靠近景（60° 构图），团内自由飞该画的是
     * 四周散布的成员星系（`VoidSkyLayout`）。两者混起来会得到"飞到团中间还有一团光糊在船头"。
     *
     * ## 谁写
     *
     * 只有 [arriveAtTarget]（终点停靠时写入）与几条"离开这一层"的路径（起跳 / 越界 / 半路退出 /
     * 盘外边界 / 调试摆位）会改写它。组合根只读。
     */
    var dockedStructureId: String? = null
        private set

    /**
     * 前方那个已停靠的结构挡住了去路（船头仍落在它占的角范围内、且没有锁定目标）。
     *
     * 与 [upshiftLocked]（天体干扰范围）分开记：两条闸门的**判据与文案都不同**
     * （干扰是"贴近天体、有逃逸锥"，这里是"球量级的结构在前面，你怎么飞它都还在那儿"）。
     * 生效时两者合成同一条升档闸门，见 [advanceTier]。
     */
    var structureApproachBlocked: Boolean = false
        private set

    /**
     * 由组合根每帧写一次"停靠结构挡路"。
     *
     * 判据在 [com.spacetraveler.warp.StructureApproachGate]（纯函数：船头与结构方向的夹角 + 回滞），
     * 本类只接受结果 —— "船头朝哪"与"结构占多大角"都是组合根那一侧的量。
     *
     * @param blocked 本帧是否应当挡住"继续靠近"
     */
    fun setStructureApproachBlocked(blocked: Boolean) {
        structureApproachBlocked = blocked
    }

    /**
     * 姿态是否正被**外部自动流程**（地表接近 / 起飞 / 停靠）接管。
     *
     * 那些流程通过 [FlightControl.setAxis] 发轴位（见 `PortholeEditorHost` 的系内瞄准），
     * 与自动朝向抢的是同一个自由度。本类不 import `autopilot`（会成环），
     * 所以由组合根每帧把结论写进来一次，自动朝向据此让位。
     */
    private var externalAttitudeOwnership: Boolean = false

    /**
     * 由组合根每帧写一次"姿态是否被外部自动流程占用"。
     *
     * @param owned `true` = 地表接近 / 起飞 / 停靠正在发轴位，自动朝向本帧停手
     */
    fun setExternalAttitudeOwnership(owned: Boolean) {
        externalAttitudeOwnership = owned
    }

    /**
     * 本帧是否由**自动朝向**接管了姿态（推越界档 + 锁定目标，见 [AutoFacingGuidance]）。
     *
     * 只读；HUD / 日志用它证明"玩家的偏航输入被闸住了，不是没响应"。
     */
    var autoFacingActive: Boolean = false
        private set

    /**
     * 本帧自动朝向的两轴命令（含四段剖面标记）；未接管时为 [AutoFacingCommand.NONE]。
     *
     * 只读；日志与将来的 HUD 指示用。**不要**拿它去写姿态 —— 唯一持有者是 [advanceBy]。
     */
    var autoFacingCommand: AutoFacingCommand = AutoFacingCommand.NONE
        private set

    /**
     * **仅调试摆位用**：直接改写层级。
     *
     * 层级平时只有 [advanceBy] 能写（"我到哪了"必须与抵达记录同时更新）。
     * 调试摆位没有经历抵达，却又必须有层级 —— 否则超巡积分与目标捕获会整段跳过。
     * 产品路径不该调用它；调用点只有 `PortholeEditorHost` 的 `DEBUG_START_NEAR_PLANET`。
     *
     * 层级入会话前过一次 [WarpHierarchy.coherent]：调试摆位最常见的写法是
     * `location.copy(systemId = system.id)`（只换第三级），若前两级还是上一次跃迁留下的
     * 程序化星系，就会写出"太阳系挂在程序化星系下"这种自相矛盾的层级 —— 而且它会被存档
     * 原样带走（2026-12-06 负责人反馈的信息页 / 定位页互相否定就是这条路径造成的）。
     *
     * @param newLocation 摆位后飞船所在的层级
     */
    fun forceLocationForDebug(newLocation: WarpLocation) {
        location = WarpHierarchy.coherent(newLocation)
        // 调试摆位没有经历抵达：上一处"停靠结构"必须清掉，否则窗外会留着上一处的 60° 构图
        dockedStructureId = null
        structureApproachBlocked = false
    }

    /**
     * **盘外边界**：飞到星系盘外之后，层级从「星系内」退回「团内虚空」。
     *
     * ## 它为什么必须存在
     *
     * 需求 1b 的离别动画判据是 `WarpLocation.galaxyId` 从非空变 `null`，但正常玩法里
     * 没有让这件事发生的动作：星系内能捕获的目标只有行星系（档位停在 `JUMP_SYSTEM`），
     * 星图也不会把"另一颗星系"当可选目标。结果是动画只有调试指令能触发。
     * 这条路径把"一直往外飞、飞出盘面"变成那个动作。
     *
     * ## 与 [exitWarpToVoid] 的分工
     *
     * | 场景 | 谁截断层级 | 结果 |
     * | --- | --- | --- |
     * | 跃迁半路退出 | [exitWarpToVoid]（按退出档位） | 星系跃迁 → 团内，团跃迁 → 团外 |
     * | 巡航 / 亚光速飞出盘外 | 本方法（只掉星系这一级） | 团内虚空（团 id 保留） |
     *
     * 判定本身不在这里：组合根每帧用 `GalacticOdometry.hasLeftDisk()` 判（本类不碰里程积分，
     * 也不该知道盘半径）。
     *
     * 越界锚点由构造时注入的 [chartPositionLyOf] 在清层级之前解析一次（见该参数的注释）；
     * 解析不出就退化为"没有团外坐标"的旧行为（存档仍跳过、返航目标仍登记不了）。
     *
     * @param anchorLy 调用方已解析好的越界锚点（光年，原点 = 银心）；`null` = 用构造时注入的
     *   [chartPositionLyOf] 现场问一次。产品路径（`advanceGalaxyBoundary`）传它自己按**盘外半径**
     *   缩放过的锚点 —— 判越界的半径与算锚点的半径必须同一个数；调试路径（`galaxy boundary cross`）
     *   不传，走注入的那一份
     * @return 真的改了层级返回 `true`；本来就不在星系内返回 `false`（幂等）
     */
    fun crossGalaxyBoundary(anchorLy: UniversalPosition? = null): Boolean {
        if (location.galaxyId == null) return false
        // 锚点只在"清完层级就是团外深空"时才需要（团内虚空有 clusterId，星图能解析）。
        // 必须在清层级**之前**问（清了之后星图就查不到这一级了，BUG-0198）。
        val anchor =
            if (location.clusterId == null) {
                usableVoidAnchor(anchorLy ?: chartPositionLyOf(location))
            } else {
                null
            }
        location = WarpLocation(clusterId = location.clusterId)
        // 盘外没有任何落点，也没有"星系内的目标"可继续指向：留着会让导航继续指向盘里
        lastLanding = null
        lockedLanding = null
        predictedLanding = null
        arrivedTarget = null
        warp.reset()
        travelledLightYears = 0.0
        // 从这一帧起，位置改由"越界锚点 + 盘外位移"表达（BUG-0198）。
        // 锚点解析不出时保持 `null`：退化为旧行为（存档跳过、返航目标登记不了），
        // 绝不许编一个原点把船送回银心。
        voidAnchorLy = anchor
        voidOffset = IntergalacticOffset.ZERO
        alignmentStartAttitude = null
        // 飞出盘面 = 离开那一层：停在星系旁的那个"停靠结构"已经不在了
        dockedStructureId = null
        structureApproachBlocked = false
        return true
    }

    /**
     * 是否正处在"团外深空"：层级三级全空，且已经记下越界锚点。
     *
     * 只判"能不能给出坐标"，不判"玩家在不在飞"——画面口径由天空档决定。
     */
    val isInIntergalacticVoid: Boolean
        get() = voidAnchorLy != null && location.isIntergalacticVoid

    /**
     * 这个候选锚点**能不能**装进会话（`null` = 不装）。
     *
     * ## 为什么原点不行
     *
     * 原点就是银河系中心，不是"团外深空里的某一点"。星图口径下母星系的位置恰好是原点，
     * 所以"出发地在母星系 + 组合根没补盘外半径"时，算出来的锚点就是 `(0, 0, 0)`。
     * 装进去的后果不是"坐标粗"，而是**存档被毒化**：读档把 `|r| < 1 ly` 判成坏数据
     * （`UniversalPosition.ORIGIN_TOLERANCE_LY`），玩家重启回默认开局，越界位移全丢
     * （2026-12-05 `全局=(0.000, 0.000, 0.000) ly`，2026-12-06 跃迁半路退出复现）。
     *
     * 不装的后果只是"没有团外坐标"：写盘跳过、保留上一份好存档 —— 比写一份读不回来的好。
     *
     * @param candidate 组合根 / 星图给出的候选锚点（光年，原点 = 银心）
     * @return 可用锚点；非有限或落在原点容差内时 `null`
     */
    private fun usableVoidAnchor(candidate: UniversalPosition?): UniversalPosition? =
        candidate?.takeIf { it.isFinite && !it.isAtOrigin() }

    /**
     * 团外深空的全局位置（光年，原点 = 银心）；不在该状态（或没记下锚点）时 `null`。
     *
     * ## 它解决什么
     *
     * 越界后 `StarMapTargets.positionOfLocation` 解析不出坐标，存档与返航目标都拿不到位置。
     * 这里用"越界锚点 + 逐帧位移"补一份**连续**的坐标：同一份状态既能写盘，也能算返航方向。
     *
     * ## 为什么回到星系内就不返回
     *
     * 星系内位置由 `shipChartPositionOf` 给出（更准：行星系/星系两级都在星图里）。
     * 两个来源同时有效会让"我到底在哪"出现两份答案，所以一旦层级回到星系内，
     * 这里返回 `null`，把它让给星图口径。
     */
    fun intergalacticPositionLy(): UniversalPosition? {
        val anchor = voidAnchorLy ?: return null
        // 只认**团外深空**：团内虚空有 clusterId、星图能解析，不许两份答案并存
        if (!location.isIntergalacticVoid) return null
        return voidOffset.from(anchor)
    }

    /**
     * 读档时把"团外深空"的锚点装回来（存档里三级层级全空、只剩全局位置）。
     *
     * 位移从 0 起算：读档那一刻的位置就是锚点，之后按飞行继续积分。
     *
     * @param positionLy 存档里的全局位置（光年；调用方已校验有限且非原点）
     */
    fun restoreIntergalacticAnchor(positionLy: UniversalPosition) {
        voidAnchorLy = positionLy
        voidOffset = IntergalacticOffset.ZERO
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
     * 档位控制模式（2026-11-18 负责人需求：1 类锁死 / 2 类可覆盖）。
     *
     * **单一写者**是本类的 [setTierControl] / [clearTierControl]；
     * 组合根只通过调试指令改它，不在每帧循环里写。
     *
     * [TierControlMode.LOCKED] 只禁"按速度 / 距离 / 杆位自动换档"，
     * **物理安全出口照旧生效**（原因见 [TierControlMode] 的类注释）：
     * - [advanceTier]（档位阶梯）整体停用；
     * - [advanceApproach]（逼近调度：自动降速 + 降档）整体停用；
     * - [advanceDistanceDescent]（跃迁途中按距离降档）停用；
     * - [downshiftWarpIfLeverPulledBack]（跃迁途中按住拉杆降档）停用。
     * 仍然会改档的路径：贴地干扰强制退超巡（组合根 `SURFACE-GATE`）、
     * [descendToWaypoint]（航点降档）、[exitWarpToSupercruise]（抵达 / 退出跃迁）。
     */
    var tierControlMode: TierControlMode = TierControlMode.AUTO
        private set

    /**
     * 本帧是否发生了"想进跃迁档、但没有目标"的拒绝（A3 升档意图门槛）。
     *
     * 只作为日志 / HUD 的读数：`true` 说明玩家把杆推到了跃迁档位置，
     * 而船头 8° 瞄准锥里没有任何可捕获目标 —— 档位停在原处是**规则**，不是卡住。
     *
     * 每个 [advanceBy] 帧开头复位，只有真正被拒那一帧为 `true`（组合根据此打一行日志，
     * 不要做成心跳：满杆站着不动会每帧都成立）。
     */
    var upshiftRejectedForNoTarget: Boolean = false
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

    /**
     * 尚未被组合根取走的**航点**记录（先进先出）。
     *
     * 与 [pendingArrivals] 分开的理由：航点**不落点**，组合根要做的是"换这个星系的天球"
     * 而不是"装行星系天体层"。混在一起会让窗外在继续跃迁时突然冒出一颗恒星。
     */
    private val pendingWaypoints = ArrayDeque<WaypointRecord>()

    /**
     * 尚未被组合根取走的**飞越**记录（先进先出）。
     *
     * 飞越 = 到了航点但这一级没有可用下一级（`DescentOutcome.DEAD_END` / `OVERSHOOT`）：
     * 不停靠、不换天、不改层级，只放开锁定继续飞。与 [pendingWaypoints] 分开的理由：
     * 那次要**换天球**并继续下潜，这次窗外什么都不该变（缺口 #7）。
     */
    private val pendingPassedBy = ArrayDeque<PassedByRecord>()

    /** 最近一次下潜判定（HUD / 日志用）；还没抵达过航点时是 `null`。 */
    private var lastDescentPlan: WarpDescent.DescentPlan? = null

    /**
     * 本帧是否已经因"抵达航点"降过档。
     *
     * 为什么需要：[advanceBy] 的动作 ⑥ 会按"档位序号变小"判断降档并把速度归零。
     * 航点降档**必须保留速度**（按新档重标定，§4.2），所以要在那里跳过归零。
     */
    private var descendedThisFrame = false

    /**
     * 距上一次**距离降档**过去了多少秒（-1 表示还没开始计）。
     *
     * ## 为什么要这一份状态
     *
     * 负责人 2026-11-16 的规则是"触界降档之后**每 5 秒**检测一次距离降档条件，
     * 符合就降一档"。结构降档（[descendToWaypoint]）有明确的事件时刻，而距离是连续的，
     * 所以必须自己攒一个节拍：结构降档那一帧清零，随后每满 [WarpDistanceDescent.CHECK_INTERVAL_SECONDS]
     * 才允许降一次（速率上限也是 5 s 一档）。
     *
     * 存活期与会话一致；换目标 / 抵达 / 退出跃迁时清零（新的一段重新从头数）。
     */
    private var distanceDescentSeconds = 0f

    /**
     * 跃迁途中推力杆按在降档区**已经按了多久**（秒）。
     *
     * 满 [WARP_DOWNSHIFT_STEP_SECONDS] 降一档（或退出跃迁），然后清零重新数。
     * 杆离开降档区就清零：与 `TierController.downshiftHoldSeconds` 同一条规则 ——
     * 中途松手要重新按满一拍，不累积。
     */
    private var warpLeverDownshiftSeconds = 0f

    /**
     * 当前航段的**装载驱动节奏状态**（`null` = 还没接管）。
     *
     * 一个航段只锁一份预算（[LegPacingPlanner.budgetFor]），换目标就作废重建。
     * 生命周期与 [WarpTransit] 的那一段行程同步：抵达 / 错过 / 取消跃迁都会清掉。
     */
    private var legRun: LegRun? = null

    /** 本帧调度输出的指令；`CRUISE` 表示不接管速度。 */
    private var legCommand: LegCommand = LegCommand.NONE

    /**
     * 各装载阶段的实际耗时估计（实测自适应）。
     *
     * 排期的第一优先级是装载时间，而它随机器 / 天体规模差一个量级，
     * 所以估计值来自本机实测（见 [LoadTimeEstimator]），不写死常量。
     */
    private val loadTimeEstimator = LoadTimeEstimator()

    /**
     * 装载就绪探针：`true` = 该阶段、该渲染层级的入场前提已经可用。
     *
     * 组合根每帧设置它（天图是否换上、天体层是否 Ready、分级装载流水线里
     * `arrivalTier` 是否已就位）。**默认 `true`**：
     * 单测与不接渲染的调用方没有装载可等，装载阶段应当一帧坍缩 ——
     * 默认 `false` 会让所有既有测试凭空多等十几秒。
     *
     * ## 为什么要带层级（2026-11-26 方案 §8.1）
     *
     * 旧签名只回答"ready / not ready"，而天体层冷启实测 73 s（KB C86）——
     * 这 73 s 里抵达表演一次也开不了。现在问的是"**入场级别**就位了没有"
     * （[LegBudget.arrivalTier]），其余级别在抵达表演的装配窗口里热替换。
     */
    private var legLoadReadyProbe: (LegLoadStage, RenderTier) -> Boolean = { _, _ -> true }

    /**
     * [legRun] 属于哪个目标。
     *
     * 用 id 而不是对象引用：航点续飞时 `warp.target` 会换成"航段副本"，
     * 引用不等但 id 相同的那一段**仍然是同一段**（不该重建预算）；
     * 而换了目标 id 就必须重建，否则会拿上一段的时钟去掐新的一段。
     */
    private var approachTargetId: String? = null

    /**
     * 逼近调度器本帧是否在**把我们往下压**（指令速度低于当前档上限）。
     *
     * 由 [advanceApproach] 每帧写（同一帧里排在 [advanceTier] 之前）。
     * [advanceTier] 拿它当 `upshiftBlocked` 的一半：降档那一帧的速度正好落在新档
     * 上限附近（两档首尾相接），若不封住升档，1.8 s 的越界停留会把档位又顶回去 ——
     * 表现就是档位在相邻两档之间来回跳、速度指令每帧差 10 倍（BUG-0106）。
     *
     * 只在"指令速度确实低于本档上限"时为真：逼近开头速度还没爬到本段上限时，
     * 升档必须照常发生，否则 HUD 的档位会长期落后于实际速度。
     */
    private var approachDecelerating: Boolean = false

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

    /**
     * 本会话**累计飞行里程**（光年，单调递增），含巡航与跃迁。
     *
     * ## 为什么不能拿 [travelledLightYears] 代替
     *
     * 那个读数是"当前锁定航段已飞了多少"，只在**跃迁 / 充能**期间累加，且换段归零、
     * 夹在目标距离以内。天球跟随要的是"这一帧船相对上一帧挪了多远"，
     * 拿航段里程去当位移尺子会漏掉两个真实飞行段：
     * 没锁目标时的巡航、以及星系档巡航（实测 2×10⁴ ly/s，1 s 就跨过 0.3 kpc 的重烘阈值）。
     *
     * 单调递增即可：跟随层只读差分，不需要它归零；`Double` 在 1e9 ly 处仍有 1e-7 ly
     * 分辨率，远小于一帧的位移。
     */
    private var odometerLightYears: Double = 0.0

    /**
     * **团外深空的锚点**：飞出星系盘那一刻的全局位置（光年，原点 = 银心）；`null` = 没有记录。
     *
     * ## 为什么需要它
     *
     * 越界后 `WarpLocation` 三级全空，`StarMapTargets.positionOfLocation` 解析不出坐标，
     * 于是存档跳过、返航目标登记不了（[BUG-0198]）。但飞船**确实**在宇宙里的某一点移动，
     * 缺的只是一个"从哪儿开始算"的起点。锚点就是那个起点。
     *
     * ## 谁写谁读
     *
     * 只在 [crossGalaxyBoundary] 与 [restoreIntergalacticAnchor] 里写（本类是唯一写者）；
     * 组合根只通过 [intergalacticPositionLy] 读。
     */
    private var voidAnchorLy: UniversalPosition? = null

    /**
     * 自越界以来沿船头累计的位移（光年，Double 三分量，逐帧向量累加）。
     *
     * 不用标量航程乘"当前船头"：船在盘外可以转弯，标量 × 当前方向会把轨迹折成一条直线。
     * 见 [IntergalacticOffset] 的类注释。
     */
    private var voidOffset: IntergalacticOffset = IntergalacticOffset.ZERO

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
     * **锁定那一刻预定好的落点**：团 → 边缘星系 → 边缘行星系（[WarpLanding.siteForArrival]）。
     *
     * ## 为什么要在锁定时就算，而不是到站时再算
     *
     * 负责人的口径（2026-11-15）：玩家锁的是一个**光点**，它下面有许多行星系，
     * 锁定那一刻就要"预定好落在这片结构下的哪一颗"，之后导航只报结构名 ——
     * 后台数据逐级延伸，直到瞄准那个确切的行星系。"伪随机落在最近那颗"的观感就是这么来的。
     *
     * 三处必须共用同一份：落点预告（[predictedLanding]，决定提前生成哪颗星的天体层）、
     * 航点下潜的下一级目标（[plannedChildOf]）、到站停靠（[arriveAtTarget]）。
     * 各算一次必然出现"预告了一个行星系、真到了另一个"（旧实现就是这么漂移的）。
     */
    private var lockedLanding: LandingSite? = null

    /**
     * 锁定那一刻定下的落点（只读；`null` = 本段没有落点）。
     *
     * 与 [predictedLanding] 的区别：后者是"**现在该不该**提前生成"的闸门（还要看相位），
     * 本属性只回答"这一段预定落在哪" —— 装载就绪探针要用它，因为探针在
     * `predictedLanding` 重算之前就被调用（同帧，见 [advanceApproach]）。
     */
    val plannedLanding: LandingSite? get() = lockedLanding

    /**
     * **刚被越过**的那个目标的层级（`null` = 没有待补的目标）。
     *
     * 越界档在"无目标跃迁"里会自动补一个目标（§4.4 第 3 行），补的是
     * [WarpDescent.parentKindOf] 那一级 —— 即刚错过的目标的**上一级结构**。
     *
     * 为什么要记住它而不是从档位推：2026-11-15 起档位按**距离**分级，
     * `JUMP_STELLAR` 的上一档 `JUMP_SECTOR` 名义上也看行星系 —— 从档位推出来的
     * 层级还是行星系，于是刚错过的行星系被立刻补回来，10 秒窗口重开、逼近重来，
     * 1e-6 ly 的航段永远到不了站（实测死循环）。
     */
    private var overshotTargetKind: WarpTargetKind? = null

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

    // UI 线程只提交请求，取消航段和改档都留给帧线程。
    private val fullStopRequested = java.util.concurrent.atomic.AtomicBoolean(false)

    override fun press(operation: FlightOperation) {
        inputState.press(operation)
        if (operation == FlightOperation.STOP) {
            noteManualInput()
            fullStopRequested.set(true)
        }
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

    override fun setAxis(source: FlightAxisSource, axis: FlightAxis, value: Float) {
        inputState.setAxis(source, axis, value)
    }

    override fun releaseAxis(source: FlightAxisSource, axis: FlightAxis) {
        inputState.releaseAxis(source, axis)
    }

    override fun releaseSource(source: FlightAxisSource) {
        inputState.releaseSource(source)
    }

    override fun setThrottle(fraction: Float) {
        inputState.setThrottle(fraction)
    }

    override fun setThrottleLever(position: Float) {
        inputState.setThrottleLever(position)
    }

    /** 判档、模型用实际杆位，速度响应另读座舱给出的目标刻度。 */
    fun setCockpitThrottleLever(position: Float, speedLever: Float?) {
        inputState.setThrottleLever(position, speedLever)
    }

    override fun axis(axis: FlightAxis): Float = inputState.axis(axis)

    override fun throttleLever(): Float = inputState.throttleLever()

    /**
     * 玩家亲手输入的计数器（只增不减）。
     *
     * 组合根每帧读一次：值变了且航线在跑 ⇒ 玩家接管，退出自动驾驶。
     * 用计数而不是布尔，是因为"清零"会与"这一帧刚好没输入"混淆。
     *
     * `@Volatile`：平板 Compose 回调与帧循环不保证同一线程，读侧不能看到撕裂的 Long。
     */
    @Volatile
    private var manualInputEpochCounter: Long = 0L

    override fun noteManualInput() {
        manualInputEpochCounter += 1L
    }

    @Volatile
    private var manualThrottleEpoch = 0L

    override fun noteManualThrottleInput() {
        manualThrottleEpoch = manualInputEpochCounter + 1L
        noteManualInput()
    }

    /** 摇杆接管时撤掉自动推力，同时握住速度推杆时以玩家给出的杆位为准。 */
    fun manualThrottleSince(epoch: Long): Boolean = manualThrottleEpoch > epoch

    /** 玩家亲手输入的次数（单调递增；组合根用它判"航道运行中是否被手动接管"）。 */
    fun manualInputEpoch(): Long = manualInputEpochCounter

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
     * 指令设定档位并选择**控制模式**（`tier hold` / `tier lock` 的入口）。
     *
     * @param tier 要落到的档位；`null` = 只改模式、不动档位
     * @param mode 控制模式（见 [TierControlMode]）
     */
    fun setTierControl(tier: ThrottleTier?, mode: TierControlMode) {
        // 先换档再设模式：`setTier` 会按"降档归零速度"处理，顺序反过来会让
        // 锁死的第一帧仍可能被自动判档改掉（读取方在帧末才看到模式）
        if (tier != null) setTier(tier)
        tierControlMode = mode
    }

    /**
     * 解除档位控制覆盖，回到自动判档（`tier auto`）。
     *
     * 只改模式，**不动当前档位**：解除锁死之后，控制器从当前档按杆位 / 速度继续判，
     * 不会把玩家刚设好的档立刻抹掉。
     */
    fun clearTierControl() {
        tierControlMode = TierControlMode.AUTO
    }

    /**
     * 自动换档是否被**锁死档**禁止。
     *
     * 只看 [tierControlMode]：`HOLD`（2 类）本来就是"指令设定、系统可覆盖"，
     * 所以它和 `AUTO` 走同一条自动判档路径，区别只在"初始落在哪一档"。
     */
    private val automaticTierChangeBlocked: Boolean
        get() = tierControlMode == TierControlMode.LOCKED

    /**
     * 写入行星系超巡的**实际速度区间**（按系尺度定标，见 `SystemCruiseBand`）。
     *
     * 组合根在抵达行星系时传该系的区间、离开后传
     * [SystemCruiseBand.DEFAULT]；幂等，可以每帧调用。
     *
     * ## 为什么还要重标定当前速度
     *
     * 区间变小之后，杆位解释出的目标速度随之变小，但**当前速度**可能还停在旧区间的高处
     * （`bh` 这类调试直达最典型：上一帧还在虚空 200c，这一帧落进 4 AU 的系里）。
     * 交给加速度斜坡去追意味着几秒钟"越界飞行"，而这段距离在 4 AU 的系里足够撞上伴星。
     * 所以超巡中换区间时把速度夹进新区间 —— 只夹**上限**，不动方向、不清零。
     *
     * @param band 新区间（km/s）
     */
    fun setSupercruiseBand(band: SpeedBand) {
        val before = inputState.supercruiseBand()
        inputState.setSupercruiseBand(band)
        if (inputState.supercruiseBand() == before) return
        if (tierController.tier != ThrottleTier.SUPERCRUISE) return
        val current = mutableState.value.velocity.forwardKmPerSecond
        val active = inputState.supercruiseBand()
        val bounded = current.coerceIn(-ThrottleLever.reverseLimit(ThrottleTier.SUPERCRUISE, active), active.max)
        if (current == bounded) return
        mutableState.value =
            mutableState.value.copy(
                velocity = mutableState.value.velocity.copy(forwardKmPerSecond = bounded),
            )
    }

    /**
     * 当前生效的超巡区间（km/s）。界面显示"本档上限"用。
     */
    fun supercruiseBand(): SpeedBand = inputState.supercruiseBand()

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
     * 把**合速度**压到 [capKmPerSecond] 以下（方向不变，三个分量等比缩）。
     *
     * ## 谁在调
     *
     * 组合根每帧一次：`WorldHorizon.speedCapKmPerSecond(...)` 给出天体世界视界内的上限
     * （贴地 1 m/s（10 m 以下）→ 视界外沿 30 km/s）。放进视界之后不夹，调用点传 `Infinity` 即可
     * （本方法对非有限值直接返回）。
     *
     * ## 为什么夹"合速度"而不是只夹前进
     *
     * 侧移（`STRAFE_SPEED_RATIO × 巡航速度`）在亚光速档也有几十 km/s 的量级：
     * 只夹前进的话，横着飘进水箱山一样会穿模。三个分量等比缩放保证**航向不偏**，
     * 只是变慢 —— 玩家看到的读数掉下来，船头方向不变。
     *
     * @param capKmPerSecond 合速度上限（km/s）；`<= 0` 或非有限值时不做任何事
     */
    fun clampSpeedKmPerSecond(capKmPerSecond: Double) {
        if (!capKmPerSecond.isFinite() || capKmPerSecond <= 0.0) return
        val state = mutableState.value
        val velocity = state.velocity
        val forward = velocity.forwardKmPerSecond
        val right = velocity.strafeRightKmPerSecond
        val up = velocity.strafeUpKmPerSecond
        val magnitude = kotlin.math.sqrt(forward * forward + right * right + up * up)
        if (magnitude <= capKmPerSecond || magnitude <= 0.0) return
        val scale = capKmPerSecond / magnitude
        mutableState.value =
            state.copy(
                velocity =
                    FlightVelocity(
                        forwardKmPerSecond = forward * scale,
                        strafeRightKmPerSecond = right * scale,
                        strafeUpKmPerSecond = up * scale,
                    ),
            )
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
     * 导航栏该显示的目标：**最初锁定的那个天文结构**。
     *
     * 航点下潜会把 [warp] 的飞行目标换成下一级子结构（团 → 星系 → 行星系），
     * 但界面只报玩家锁的那个结构名（见 `WarpTransit.displayTarget`）。
     */
    fun navigationTarget(): WarpTarget? = warp.navigationTarget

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
        if (!replaced) {
            // 同一批 id：除了"别清锁"，还要把**锁住的几何**换成这一帧的。
            // 只比 id 会留下锁定那一刻的快照 —— 星体方向与距离此后不再变，
            // 目标光点钉在球面上、HUD 的"偏 X°"冻住（BUG-0063）。
            val locked = warp.target
            if (locked != null) {
                bodies.firstOrNull { it.id == locked.id }?.let { fresh ->
                    warp.refreshLockedTargetGeometry(fresh)
                }
            }
            return
        }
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
     * 望远镜锁定用：按一条**天球方向**在锥内找上层结构目标（只读，不改任何状态）。
     *
     * ## 为什么放在这里而不是让望远镜拿目标表
     *
     * 目标表由驾驶会话唯一持有（星图按需补表也在这里）。望远镜只需要"这条方向上有谁"，
     * 把表交出去就会出现第二个能改表的人（`modular-decoupling.mdc` §三）。
     * 本函数只是 [WarpTargeting.acquireWithin] 的只读转发（**单级锥，不兜底**）：
     * 望远镜的准星是像面中心一个十字，退到 60° 兜底会锁到玩家根本没看的方向。
     *
     * @param heading 准星方向（天球坐标，与 `WarpTarget.direction` 同一套）
     * @param coneHalfAngleDegrees 锥半角（度），由望远镜按当前视场给
     * @return 命中的目标；没有目标表或锥内没有合格目标时 `null`
     */
    fun acquireStructuralTarget(heading: Vec3, coneHalfAngleDegrees: Float): WarpAim? =
        aimFinder()?.acquireWithin(heading, location, coneHalfAngleDegrees)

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
        val leg = legTo(target)
        if (!warp.setTarget(leg)) return false
        // 换目标等于重新开始计航程：旧目标上累计的距离对新目标没有意义
        travelledLightYears = 0.0
        lastAim = null
        // 距离降档的 5 s 节拍也重新开始（新的一段要先有触界降档 / 等满一拍）
        distanceDescentSeconds = 0f
        // 落点在**锁定这一刻**定好（见 `lockedLanding`）：导航只报结构名，
        // 后台这一份逐级解到具体行星系，之后下潜 / 预告 / 停靠都认它
        lockedLanding = landingFor(leg, inSky(mutableState.value).headingDirection())
        predictedLanding = null
        return true
    }

    /**
     * **按需补表**：把一批目标并进跃迁目标表，返回新增条数（2026-11-16，BUG-0107）。
     *
     * ## 什么时候必须调
     *
     * 星图有 3.8 万个星系群，目标表只展开了抽样出来的 800 个
     * （[com.spacetraveler.starmap.ChartUniverse.CLUSTER_BUDGET]）。玩家在星图上锁一个
     * 抽样外的群 / 星系 / 行星系时，表里**没有它的成员**：抵达那一刻 `childrenOf` 为空，
     * 下潜断掉，锁定被当成"错过"清掉。
     *
     * 所以组合根在**锁定之前**用星表把这一个群展开（[com.spacetraveler.starmap.ChartUniverse.targetsOf]，
     * 10 条目标）再并进来。一次跃迁只走一次，不在每帧路径上。
     *
     * ## 为什么不在 `lockTarget` 里自动做
     *
     * `FlightSession` 不认识星表（领域层不得依赖星图 / 平台），"这一群有哪些成员"
     * 只能由组合根从星表读出来再喂进来。这里只负责"合并进唯一那份目标表"。
     *
     * @param extra 要并入的目标（可以含已在表里的 id，重复的按 id 忽略）
     * @return 实际新增的条数；`0` = 全都已在表里（或参数为空）
     */
    fun addWarpTargets(extra: Collection<WarpTarget>): Int {
        if (extra.isEmpty()) return 0
        val current = targeting
        if (current == null) {
            // 没有表（无星表 / 调试场景）：直接建一张，锁定与检索立刻可用
            targeting = WarpTargeting(extra.toList())
            return extra.size
        }
        val merged = current.mergedWith(extra)
        if (merged === current) return 0
        targeting = merged
        return merged.size - current.size
    }

    /**
     * **刷新返航目标对**（母星系 `galaxy:Milky Way` + 太阳系 `Sol`），2026-11-22，缺口 #8。
     *
     * ## 为什么与 [addWarpTargets] 分开
     *
     * 返航目标的几何（方向 / 距离）随飞船的**全局位置**变化，同一组 id 必须能**就地替换**；
     * 而 [addWarpTargets] 的约定是"重复 id 一律忽略"（星图按需补表不能改已有几何）。
     * 两条语义不同的写路径混成一个方法，以后一定会有人用错方向与距离。
     *
     * ## 调用时机（组合根唯一负责）
     *
     * ① 飞行会话建好之后；② 每次层级变化（抵达 / 空中退出 / 调试摆位）之后。
     * 传空列表 = 撤掉返航目标（飞船已经在母星系里）。
     * 表重建约 1 ms，而这条路径一次跃迁只走一次，不在每帧路径上。
     *
     * @param targets 新的返航目标（`HomeReturnTargets.of(...)` 的产物）；空 = 撤掉
     */
    fun setHomeReturnTargets(targets: List<WarpTarget>) {
        val current = targeting
        if (current == null) {
            if (targets.isNotEmpty()) targeting = WarpTargeting(targets)
            return
        }
        val kept =
            current.targets.filterNot {
                it.id == com.spacetraveler.universe.HomeGalaxy.ID ||
                    it.id == com.spacetraveler.universe.SolarSystem.ID
            }
        if (kept.size == current.targets.size && targets.isEmpty()) return
        targeting = WarpTargeting(kept + targets)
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
     * 1. **先锁定目标**：没有目标时在 8° 瞄准锥里扫一次（2026-11-18 起不再退到 60° 兜底锥，
     *    见 `WarpTargeting.acquireKind`）。锁定之后就**不再扫**
     *    —— 每帧重扫会让目标在锥边缘反复跳，HUD 上的目标名一直在变。
     *    锥内也没有目标时**不许进跃迁档**（`advanceTier` 末尾），满杆只会停在超巡。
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
            descendedThisFrame = false
            if (fullStopRequested.getAndSet(false)) {
                // 越界可能已清空航段，仍须按实际档位处理全停（BUG-0437）。
                val beforeStop = tier()
                val exited = abortWarp()
                if (exited || beforeStop.isJump || beforeStop == ThrottleTier.SUPERCRUISE) {
                    clearApproach()
                    setTier(ThrottleTier.SUBLIGHT)
                    // 仅把旧档的停车位置换算成亚光速零点，保留按下全停后新给的杆位。
                    if (exited) {
                        inputState.releaseAll()
                    } else if (beforeStop.isJump && inputState.throttleLever() == ThrottleLever.zeroPosition(beforeStop)) {
                        inputState.stopThrottleLever()
                    }
                    current = mutableState.value
                }
            }
            // 每帧复位：只有本帧真的被规则挡下才置位（见 `advanceTier` 末尾）
            upshiftRejectedForNoTarget = false

            // 判档前的档位：用来判断本帧是否发生了**降档**（降档要重标定速度，见下）
            val tierBeforeAdvance = tierController.tier

            // ---- ① 船头候选（只读：每帧重算"船头对着谁"，**不自动锁定**）----
            // 锁定只发生在玩家点平板上的"锁定"按钮时（见 lockHeadingCandidate）。
            refreshHeadingCandidate(current)

            // ---- ①.5 距离降档节拍（2026-11-16）：只累加，不判档 ----
            tickDistanceDescentClock(deltaSeconds)

            // ---- ② 拉回推力杆 = 逐档降档 / 退出跃迁（必须在推进时间线之前）----
            current = downshiftWarpIfLeverPulledBack(current, deltaSeconds)

            // ---- ②.5 逼近调度（需求 2/3）：有目标跃迁时按"距离 ÷ 剩余时间"接管速度 ----
            // 必须在时间线之前：调度器这一帧可能把"到站门"的剩余时间改写掉，
            // 而 `advanceWarp` 的 `tick` 读的正是它。
            current = advanceApproach(current, deltaSeconds)

            // ---- ②.6 距离降档阶梯（2026-11-16）：触界降档之后每 5 s 最多降一档 ----
            // 必须排在逼近调度之后：调度器接管时它自己按速度判降档，节拍闸门在那里面卡；
            // 没接管（巡航段）时才由这里按剩余距离走阶梯。
            current = advanceDistanceDescent(current)

            // ---- ③ 跃迁时间线 ----
            // 落点预告必须在推时间线**之前**算：`tick` 要用它判"目标天体就绪了没有"，
            // 而就绪与否决定倒计时能不能出现（见 `WarpTransit.awaitingTargetLoad`）
            predictedLanding = predictedLandingFor(current)
            current = advanceWarp(current, deltaSeconds)

            // ---- ③.5 自动对准：船头平滑转到已锁定的目标方向 ----
            current = applyWarpAlignment(current)

            // ---- ③.6 无目标跃迁 + 越界档：自动捕获前方目标（§4.4 第 3 行）----
            current = adoptTargetWhileTargetless(current)

            // ---- ④ 档位 ----
            // The final ten seconds are still flight. Lock only the tier and destination.
            if (!warp.isWithinCaptureWindow) advanceTier(current, deltaSeconds)
            accumulateTravelledDistance(current, deltaSeconds)
            accumulateOdometer(current, deltaSeconds)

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
            //
            // 航点降档是唯一例外：速度已经在 [descendToWaypoint] 里按新档**重标定**过了
            // （§4.2「不清零」），这里再归 0 会把"继续跃迁"变成"停在航点门口"。
            val shouldResetSpeed =
                tierController.tier.ordinal < tierBeforeAdvance.ordinal && !descendedThisFrame
            if (shouldResetSpeed) {
                current = resetForwardSpeedOnDownshift(current)
                mutableState.value = current
            }
        }
        // ---- ⑦ 自动朝向：推越界档 + 锁定目标时接管姿态轴 ----
        // 必须排在积分之前；跃迁时间线已启动时 `warpOwnsAttitude` 为真，这里不接管
        // （与 `applyWarpAlignment` 同一个自由度的单一所有者判定）。
        val playerInput = inputFilter(approachAdjustedInput(inputState.snapshot()))
        val finalInput = applyAutoFacing(current, playerInput, deltaSeconds)

        // ---- ⑧ 积分 ----
        // 逼近接管期间速度指令来自调度器（需求 3），不是杆位；见 [approachAdjustedInput]。
        // 最后再过一次输入装饰链：停靠输入闸在这里生效（默认恒等，不改变任何既有行为）。
        // A docking event owns this tick. A held throttle may accelerate again on the next one.
        val next = if (deltaSeconds > 0f && exitedWarpThisFrame && lastWarpEvent == WarpEvent.ARRIVED) {
            current
        } else FlightDynamics.step(current, finalInput, deltaSeconds)
        mutableState.value = next
        return next
    }

    /**
     * 当前逼近相位（`CRUISE` = 没接管）。
     *
     * 组合根用它决定窗外该放哪一段视觉（需求 4 的多尺度过渡：
     * 星点放大 → 模型浮现 → 贴脸 → 白光换天球）。**只读**，推进在 [advanceBy] 里。
     *
     * 对外仍暴露旧的 [ApproachPhase]（视觉层 `WarpShearVision` 与时间线只认它）：
     * 装载与飞行表演都属于"还在飞"（`APPROACH`），抵达表演才是 `PERFORMANCE`。
     */
    val approachPhase: ApproachPhase
        get() =
            when (legRun?.phase) {
                LegPhase.LOAD, LegPhase.FLIGHT -> ApproachPhase.APPROACH
                LegPhase.ARRIVE -> ApproachPhase.PERFORMANCE
                LegPhase.DONE -> ApproachPhase.DONE
                LegPhase.CRUISE, null -> ApproachPhase.CRUISE
            }

    /**
     * 装载阶段是否还在进行（组合根据此显示"正在装载目标"的提示）。
     */
    val isAwaitingTargetLoad: Boolean get() = legRun?.phase == LegPhase.LOAD

    /**
     * 设置装载就绪探针（组合根每帧调用；默认恒 `true`，见字段注释）。
     *
     * @param probe (装载阶段, 入场级别) → 该级别的入场前提是否已经可用
     */
    fun setLegLoadReadyProbe(probe: (LegLoadStage, RenderTier) -> Boolean) {
        legLoadReadyProbe = probe
    }

    /**
     * 记下"某阶段的装载已经开始"（组合根在发出预加载请求时调用）。
     *
     * @param stage 装载阶段
     * @param nowMillis 当前毫秒（与 [noteLoadFinished] 同一时钟来源）
     */
    fun noteLoadStarted(stage: LegLoadStage, nowMillis: Long) {
        loadTimeEstimator.beginLoad(stage, nowMillis)
    }

    /**
     * 记下"某阶段的装载已经完成"，并把实测耗时并入估计。
     *
     * @param stage 装载阶段
     * @param nowMillis 当前毫秒
     * @return 本次实测秒数；没有对应 [noteLoadStarted] 时 `null`
     */
    fun noteLoadFinished(stage: LegLoadStage, nowMillis: Long): Double? =
        loadTimeEstimator.recordLoaded(stage, nowMillis)

    /**
     * 某阶段当前的装载耗时估计（秒）：日志 / 探针用。
     *
     * @param stage 装载阶段
     */
    fun loadEstimateSecondsOf(stage: LegLoadStage): Double =
        loadTimeEstimator.estimateSecondsOf(stage)

    /** 一行装载估计读数（三个阶段的估计与样本数）。 */
    fun loadEstimatorReading(): String = loadTimeEstimator.describe()

    /**
     * 本航段已经飞过的光年数（只累加前进分量；换段 / 抵达时归零）。
     *
     * ## 谁在用
     *
     * 天球跟随（`universe/SkyFollow`）靠它算"这一帧飞了多远"：组合根记下上一帧的读数，
     * 相减得到本帧里程，再交给 `GalacticOdometry` 积分成星系内位移。
     *
     * ## 为什么不让外面自己算"速度 × dt"
     *
     * 降档当场把前进分量归零、逼近调度直接改写速度指令 —— 两种情况下速度曲线在
     * 帧与帧之间是**跳变**的，拿它乘 dt 得到的里程与真正累加进 `travelledLightYears`
     * 的数对不上账，位移会一点点漂。这里只暴露那一个**已经被夹到目标距离**的读数。
     */
    val warpTravelledLightYears: Double get() = travelledLightYears

    /**
     * 本会话累计飞行里程（光年，单调递增），含**巡航与跃迁**。
     *
     * 天球跟随的位移尺子用它，而不是 [warpTravelledLightYears]：后者只在跃迁 / 充能
     * 期间累加、换段归零，星系档巡航（实测 2×10⁴ ly/s）那一段在它眼里是"没动"。
     * 详见字段注释。
     */
    val travelledLightYearsTotal: Double get() = odometerLightYears

    /**
     * 表演段剩余秒；不在表演段时 `null`。
     *
     * 视觉时间线 [com.spacetraveler.warp.WarpApproachTimeline] 拿它当唯一时钟 ——
     * 不要用"跃迁剩余时间"或帧计数另开一条，否则两段对不齐（表演时长是 5–10 s 可变的）。
     */
    fun approachPerformanceSecondsLeft(): Double? {
        val run = legRun ?: return null
        return if (run.phase == LegPhase.ARRIVE) run.arrivalSecondsLeft else null
    }

    /**
     * 本次逼近的**表演段总时长**（秒，5–10）；没接管时 `null`。
     *
     * 视觉时间线 [com.spacetraveler.warp.WarpApproachTimeline] 用它缩放六段：
     * 比例固定、整体压缩。不传的话时间线按默认 10 s 处理 ——
     * 预算缩到 5 s 时会出现"表演已经放完、时间线还在第 ③ 段"的错位。
     */
    fun approachPerformanceSeconds(): Double? = legRun?.budget?.arrivalSeconds

    /**
     * 一行逼近状态文本（日志用）；没接管时 `null`。
     *
     * 只在日志里出现，**不要**拿它当界面文案 —— 界面文案由 HUD 自己排版。
     */
    fun approachStatusText(): String? {
        val run = legRun ?: return null
        val target = warp.target ?: return null
        return LegPacingPlanner.statusText(run, remainingLightYearsToTarget(target))
    }

    /**
     * `PACE` 探针的追加读数（§9.1：`入场级别=` / `装配窗口剩余=` / `超时=`）；没接管时 `null`。
     */
    fun approachPaceDetailText(): String? =
        legRun?.let { LegPacingPlanner.paceDetailText(it) }?.takeIf { it.isNotEmpty() }

    /**
     * `PACE` 探针的**语义状态签名**（变化检测用，BUG-0206）。
     *
     * ## 为什么不能直接比文本
     *
     * [approachStatusText] 与 [approachPaceDetailText] 里带 `%.1f` 的秒数、科学计数法的
     * 光年数，**每帧都不一样**。组合根若拿整串文本做"变化即记"，一条 100 s 的航段会打出
     * 1000+ 行（实测 70 s / 1080 行），把 logcat 环缓冲冲掉，真正要查的
     * `WARP-PHASE` / `TIER-SWITCH` 全被淹没。
     *
     * 所以这里只保留**离散语义**：航段、相位、档位、入场级别、两个降级标记、装载完成与否。
     * 连续量的进度由组合根按心跳（`PaceTraceGate`）补一行。
     *
     * @return 状态签名；没接管（或没有锁定目标）时 `null`，与 [approachStatusText] 的出口一致
     */
    fun approachPaceTraceKey(): String? {
        val run = legRun ?: return null
        val target = warp.target ?: return null
        return buildString {
            append(approachTargetId ?: target.id)
            append('|').append(run.phase.name)
            append('|').append(tierController.tier.name)
            append('|').append(run.budget.arrivalTier.name)
            append('|').append(run.loadCompleted)
            append('|').append(run.flightCompressedToFloor)
            append('|').append(run.loadHandoverEarly)
            // 有过装载超时（>0）才算一个状态，不把具体秒数写进签名
            append('|').append(run.loadOverrunSeconds > 0.0)
            // 换段时预算会变（同一目标重算 / 新目标仍可能撞 id），把两个时长带上
            append('|').append(run.budget.flightSeconds.toInt())
            append('|').append(run.budget.arrivalSeconds)
        }
    }

    /**
     * 本段的**入场级别**（抵达表演开始前必须就位的最低渲染层级）；没接管时 `null`。
     *
     * 组合根用它回答装载探针（`LoadPipeline.isArrivalReady`）。
     */
    fun approachArrivalTier(): RenderTier? = legRun?.budget?.arrivalTier

    /**
     * 装载超时后是否该**降一档入场级别**（§6.3 ③）；不需要时 `null`。
     *
     * 只在"飞行段已经压到最低段仍消化不完 Δ"时为真（[LegRun.flightCompressedToFloor]），
     * 且本段还没降过（同一段只降一次，避免一路降到贴片）。
     *
     * ## 抵达表演内一律返回 `null`（方案 §16.6 ①）
     *
     * 降级的目的是保护**抵达门**（宁可贴片先上，也不让装载把整段拉长），不是让表演中途换脸。
     * 闸门必须放在这里而不是组合根：标志 [arrivalTierDegradedLegId] 的所有者是本类，
     * 让调用方自己判相位会出现"两条路径都能消费"的二义性。
     * 返回 `null` 前把本段标记为**已处理**，这样表演结束后不会补降一次。
     */
    fun takeArrivalTierDegradation(): RenderTier? {
        val run = legRun ?: return null
        if (!LegPacingPlanner.mayDegradeArrivalTier(run)) {
            // 表演已开始：本段不再降级（不改变画面），但要把标志销掉，
            // 这样表演结束后不会补降一次（方案 §16.6 ①）。
            if (run.phase == LegPhase.ARRIVE) arrivalTierDegradedLegId = approachTargetId
            return null
        }
        if (arrivalTierDegradedLegId == approachTargetId) return null
        val next = LegPacingPlanner.degradedArrivalTier(run.budget.arrivalTier) ?: return null
        arrivalTierDegradedLegId = approachTargetId
        legRun = run.copy(budget = run.budget.copy(arrivalTier = next))
        return next
    }

    /**
     * 本帧是否存在"本该降级、但在抵达表演内被作废"的请求（探针用，每段一次）。
     *
     * [takeArrivalTierDegradation] 在 `ARRIVE` 返回 `null` 时**看不出**"本来要降、被规则拦下"
     * 与"根本不满足降级条件"的区别。这条读数把前者单独标出来，`ASSEMBLY: 忽略降级` 用它，
     * 否则现场只能靠"`PACE` 里装配窗口剩余还有、等级却没变"去猜。
     *
     * @return `true` = 这一行该打；`false` = 不在表演 / 没压到地板 / 本段已经打过
     */
    fun markArrivalDegradationIgnored(): Boolean {
        val run = legRun ?: return false
        if (run.phase != LegPhase.ARRIVE) return false
        if (!run.flightCompressedToFloor) return false
        val id = approachTargetId ?: return false
        if (arrivalDegradeIgnoredLegId == id) return false
        arrivalDegradeIgnoredLegId = id
        return true
    }

    /**
     * 预算未达成读数（§6.6）：本段"剩余距离 ÷ 剩余时间"要求的速度超过本档上限时给一行。
     *
     * 设计明确**不自动升档**（升档要玩家按住 1.8 s），所以这里只回答"需要多少、
     * 上限多少、要顺延多少秒"，由组合根加 `PACE-BUDGET: ` 前缀打一行。
     *
     * ## 不要把这段文字拿去做"变化检测"（BUG-0206）
     *
     * `需=` / `顺延=` 是**连续浮点**，每帧都不一样。组合根必须用
     * [markPaceBudgetWarned] 的"航段 × 档位"去重，否则爬档那 3 s 能打出 180+ 行。
     *
     * @return 一行读数（**不含**日志前缀）；预算能达成 / 没接管时 `null`
     */
    fun paceBudgetDeficitText(): String? {
        val run = legRun ?: return null
        val target = warp.target ?: return null
        val secondsLeft = run.remainingSeconds
        if (!secondsLeft.isFinite() || secondsLeft <= 0.0) return null
        val needLyPerSecond = remainingLightYearsToTarget(target) / secondsLeft
        val capLyPerSecond = tierController.tier.maxLightYearsPerSecond
        if (!capLyPerSecond.isFinite() || capLyPerSecond <= 0.0) return null
        if (needLyPerSecond <= capLyPerSecond) return null
        val delaySeconds = remainingLightYearsToTarget(target) / capLyPerSecond - secondsLeft
        val format = java.util.Locale.US
        return "预算未达成 需=${"%.3g".format(format, needLyPerSecond)}ly/s" +
            " 上限=${"%.3g".format(format, capLyPerSecond)}ly/s" +
            " 档=${tierController.tier.titleZh}" +
            " 顺延=${"%.1f".format(format, delaySeconds)}s"
    }

    /**
     * 本段的这一档是否**还没**打过 `PACE-BUDGET`（同一「航段 × 档位」只打一次）。
     *
     * ## 为什么要按档位而不是按航段
     *
     * 缺口是"当前档吃不下"的判据：玩家升一档之后上限变了，缺口量与顺延秒数完全不同，
     * 那一行是新的信息。而同**一**档里缺口会在整个爬档过程中每帧成立 —— 必须靠这里拦住
     * （实测未接闸门时 9 s 打了 188 行，见 BUG-0206）。
     *
     * @return `true` = 这一行该打；`false` = 没接管，或这一档已经打过
     */
    fun markPaceBudgetWarned(): Boolean {
        val id = approachTargetId ?: return false
        val key = "$id|${tierController.tier.name}"
        if (paceBudgetWarnedKey == key) return false
        paceBudgetWarnedKey = key
        return true
    }

    /** 已经打过 `PACE-BUDGET` 的「航段 id｜档位」；换段或换档才允许再打一行。 */
    private var paceBudgetWarnedKey: String? = null

    /** 已经降过入场级别的航段 id（同一段只降一次，§6.3 ③）。 */
    private var arrivalTierDegradedLegId: String? = null

    /** 已经打过 `ASSEMBLY: 忽略降级` 的航段 id（同一段一次，方案 §16.9）。 */
    private var arrivalDegradeIgnoredLegId: String? = null

    /**
     * 逼近接管期间把杆位给出的速度指令换成调度器的指令（需求 2 / 3）。
     *
     * ## 三条改动，其余一律不动
     *
     * | 字段 | 改成 | 为什么 |
     * | --- | --- | --- |
     * | `targetForwardSpeedKmPerSecond` | 调度值 | 这是"这一帧飞多快"的唯一接口；越界档的突破速度只能从这里进（`ThrottleLever` 最多给到本档上限） |
     * | `forwardAccelerationFraction` / `brakeFraction` | `1` | 调度期用满推力：闭环要求速度跟上 `D / T`，杆位行程不再代表玩家的加速意图 |
     * | `holdsForwardSpeed` / `longitudinal` | `false` / `0` | 杆停在降档档位时 `holdsForwardSpeed` 会把速度**冻住**，与调度直接冲突 |
     *
     * 姿态 / 油门倍率不碰：跃迁档本来就把转向输入归零，油门倍率是独立的旋钮。
     *
     * @param input 杆位合并出来的本帧输入
     * @return 接管期间换过速度指令的输入；没接管时原样返回
     */
    private fun approachAdjustedInput(input: FlightInput): FlightInput {
        val command = legCommand
        if (!command.isControlling) return input
        val planned = command.targetSpeedKmPerSecond ?: return input
        return input.copy(
            targetForwardSpeedKmPerSecond = planned.toFloat(),
            forwardAccelerationFraction = 1f,
            brakeFraction = 1f,
            longitudinal = 0f,
            holdsForwardSpeed = false,
            throttleStroke = null,
            // 加速度参照量程跟着**指令速度**走（2026-11-15）：调度接管时档位可能还没升到
            // 指令速度所在那一档（越界档上限跨档连续），若量程仍按当前档算，
            // 45 Gly 这种跨 8 档的航段会在最低档上以"本档上限 ÷ 2.6 s"的加速度爬，
            // 反算出来的抵达时间根本兑现不了。
            forwardSpeedRangeKmPerSecond = maxOf(planned, tierController.tier.speedBandKmPerSecond().max).toFloat(),
        )
    }

    /**
     * 推进逼近调度（需求 2 / 3），必要时**自动降档**。
     *
     * ## 只在"有目标 + 跃迁档 + 还在飞"时接管
     *
     * 亚光速 / 超巡的"靠近"是另一套机制（星体逼近 + 落点），不在这里调速；
     * 无目标跃迁没有距离，也就没有 `D / T` 可算。
     *
     * ## 为什么降档要在这里直接摆速度
     *
     * 降档跨度是 25–700 倍（行星系跃迁 4 ly/s ↔ 星系跃迁 2800 ly/s）。若只改档位
     * 让斜坡去追，新档的加速度量程比旧档速度小三个数量级，永远追不上 ——
     * 与 [`AccelerationModel` 的注释]是同一个坑。所以降档那一帧把速度**直接摆到调度值**。
     *
     * @param current 当前状态
     * @param deltaSeconds 本帧秒数
     * @return 可能降过档、速度被摆过的新状态
     */
    private fun advanceApproach(current: FlightState, deltaSeconds: Float): FlightState {
        // 锁死档（1 类）：逼近调度连"自动降速"一起停用。
        // 只挡降档、不挡降速会让指令设的档位与速度长期错配（HUD 上一档读着 200 c 却只有 3 c），
        // 那正是"锁死"最容易被误读成 bug 的形态。要恢复自动逼近就用 `tier auto` / `tier hold`。
        if (automaticTierChangeBlocked) {
            clearApproach()
            return current
        }
        val target = warp.target
        if (!warp.isInTransit || target == null || !tierController.tier.isJump) {
            clearApproach()
            return current
        }
        if (approachTargetId != null && approachTargetId != target.id) clearApproach()
        val distance = remainingLightYearsToTarget(target)
        val tier = tierController.tier
        val overdrive = ThrottleLever.isOverdrive(inputState.throttleLever())
        // 本段距离允许的最高速（2026-11-15）：按**整段**行程算，不按剩余距离 ——
        // 按剩余算的话，越接近目标上限越低，速度会被自己压成爬行（旧缺陷的另一种形态）。
        val ceilingKmPerSecond =
            ThrottleTier.tierForDistance(target.distanceLightYears).maxKmPerSecond
        val stage = LegPacingPlanner.stageFor(target.kind)
        var run = legRun
        if (run == null) {
            // 预算的**第一优先级是装载时间**（负责人 2026-11-26）：
            // 装载估计来自本机实测（[LoadTimeEstimator]），飞行 / 抵达表演时长随后抽签。
            val base = budgetOf(target, stage)
            val budget = if (isTerminal(target)) base.copy(arrivalSeconds = WarpTransit.COUNTDOWN_SECONDS) else base
            if (!LegPacingPlanner.shouldBegin(distance, ceilingKmPerSecond, budget)) {
                legCommand = LegCommand.NONE
                approachDecelerating = false
                return current
            }
            run = LegPacingPlanner.begin(budget)
            approachTargetId = target.id
            // 先挂上再问探针：`predictedLanding` / 探针都按"装载阶段已开始"判断，
            // 晚一帧挂就会让第一帧的装载阶段白跑（探测到的是上一帧的 null）。
            legRun = run
        }
        // 按**入场级别**问探针（§8.1）：抵达表演只要求这一级就位，更高层级装配窗口内换。
        val loadCompleted = legLoadReadyProbe(stage, run.budget.arrivalTier)
        val terminal = isTerminal(target)
        // Do not consume the preview while the destination gate is still waiting for assets.
        if (terminal && run.phase == LegPhase.ARRIVE && !warp.isWithinCaptureWindow) {
            return paceFinalLeg(current, run, distance)
        }
        run =
            LegPacingPlanner.advance(
                reserveArrival = terminal,
                run = run,
                distanceLy = distance,
                tier = tier,
                overdrive = overdrive,
                deltaSeconds = deltaSeconds.toDouble(),
                ceilingKmPerSecond = ceilingKmPerSecond,
                loadCompleted = loadCompleted,
            )
        legRun = run
        if (terminal && (run.phase == LegPhase.ARRIVE || warp.isWithinCaptureWindow)) {
            return paceFinalLeg(current, run, distance)
        }
        var command =
            LegPacingPlanner.command(run, distance, tier, overdrive, ceilingKmPerSecond, reserveArrival = terminal)
        val downshift = command.downshiftTo
        val planned = command.targetSpeedKmPerSecond
        // **一次只降一档**（2026-11-16）：调度器给出的是"能容纳要求速度"的那一档，
        // 可能比当前档低好几档（实测 9 → 6）。那样一跳掉 3 档，与"每 5 s 降一档"的
        // 阶梯规则不符，玩家也看不出过程。所以这里把目标改写成"当前档的下一个跃迁档"，
        // 速度按那一档的区间夹紧；下一档再等 5 s（节拍见下）。
        val stepTier =
            if (downshift != null && planned != null && downshift != tier) {
                val lower = TierController.lower(tier)
                if (lower.isJump && lower.ordinal > downshift.ordinal) lower else downshift
            } else {
                null
            }
        val stepSpeed =
            if (stepTier != null && planned != null) {
                val band = stepTier.speedBandKmPerSecond()
                planned.coerceIn(band.min, band.max)
            } else {
                planned
            }
        // 距离降档的 5 s 节拍（2026-11-16）：节拍没到就**先不换档**。
        // 换档只改"尺子"，速度仍按调度值压（夹进本档区间），所以飞船不会突然变慢；
        // 这样"每 5 s 一档"这条规则对逼近段与巡航段是同一套，不出现两个时钟打架。
        // 触界降档的档位同样先预留（见 [boundaryDescentsRemaining]）。
        val reservedTiers = boundaryDescentsRemaining(target)
        val gated = stepTier != null && !distanceDescentReady(distance, reservedTiers)
        if (gated && stepSpeed != null) {
            val band = tier.speedBandKmPerSecond()
            command =
                command.copy(
                    downshiftTo = null,
                    targetSpeedKmPerSecond = stepSpeed.coerceIn(band.min, band.max),
                )
        }
        legCommand = command
        // 本帧是否在"往下压"（见字段注释）：指令速度低于当前档上限 ⇒ 封住升档
        val commandSpeed = command.targetSpeedKmPerSecond
        approachDecelerating =
            command.isControlling &&
                commandSpeed != null &&
                commandSpeed < tier.speedBandKmPerSecond().max
        if (gated || stepTier == null || stepSpeed == null) {
            return if (terminal && run.isControlling) paceFinalLeg(current, run, distance) else current
        }
        // 这一拍用掉了：下一档要重新数满 5 s
        distanceDescentSeconds = 0f
        val speedBefore = current.velocity.forwardKmPerSecond
        tierController.force(stepTier)
        inputState.setTier(stepTier)
        lastTierTransition =
            TierTransition(
                from = tier,
                to = stepTier,
                reason = TierShiftReason.APPROACH_DESCENT,
                requiresCharge = false,
                speedAtShiftKmPerSecond = speedBefore,
            )
        // 挡住 ⑥ 的"降档归零"：速度已经由调度器摆到计划值，再归零就停死了
        descendedThisFrame = true
        val shifted = current.copy(velocity = current.velocity.copy(forwardKmPerSecond = stepSpeed))
        return if (terminal) paceFinalLeg(shifted, run, distance) else shifted
    }

    /** Reserve distance for actual transit during the ETA preview, even on very short legs.
     * Distance is integrated before dynamics, so bound both the incoming step and the next command. */
    private fun paceFinalLeg(current: FlightState, run: LegRun, distanceLy: Double): FlightState {
        val preview = run.phase == LegPhase.ARRIVE || warp.isWithinCaptureWindow
        val seconds = warp.countdownSeconds ?: if (preview) WarpTransit.COUNTDOWN_SECONDS else run.remainingSeconds
        if (!seconds.isFinite() || seconds <= 0.0 || distanceLy <= 0.0) return current
        val limit = distanceLy * ThrottleTier.KILOMETERS_PER_LIGHT_YEAR / seconds
        val planned = if (preview) {
            legCommand = LegCommand(LegPhase.ARRIVE, limit, null, 0.0)
            approachDecelerating = true
            limit
        } else {
            val speed = legCommand.targetSpeedKmPerSecond ?: return current
            legCommand = legCommand.copy(targetSpeedKmPerSecond = minOf(speed, limit))
            minOf(current.velocity.forwardKmPerSecond, limit)
        }
        return current.copy(velocity = current.velocity.copy(forwardKmPerSecond = planned))
    }

    /** 作废当前航段的逼近调度（抵达 / 错过 / 取消跃迁 / 换目标时调用）。 */
    private fun clearApproach() {
        legRun = null
        legCommand = LegCommand.NONE
        approachTargetId = null
        approachDecelerating = false
        paceBudgetWarnedKey = null
    }

    /**
     * 本段的预算（同目标同种子 ⇒ 同一份，不缓存是因为装载估计会随实测更新）。
     *
     * 抽出它是为了让"选档上限"（[upshiftCeilingFor]）与"逼近调度"（[advanceApproach]）
     * **用同一份预算**：两处各算一遍迟早会漂（例如一处忘了算抵达段）。
     *
     * @param target 航段目标
     * @param stage 装载阶段（`null` 时按目标层级推）
     */
    private fun isTerminal(target: WarpTarget) = WarpDescent.isDockingTerminal(
        target.kind, target.id, childrenOf = { parent -> targeting?.childrenOf(parent).orEmpty() },
    )

    private fun budgetOf(
        target: WarpTarget,
        stage: LegLoadStage = LegPacingPlanner.stageFor(target.kind),
    ): LegBudget =
        LegPacingPlanner.budgetFor(
            seed = target.id.hashCode().toLong(),
            stage = stage,
            loadEstimateSeconds = loadTimeEstimator.estimateSecondsOf(stage),
        )

    /**
     * 推进距离降档的 **5 s 节拍**（每帧一次，这是唯一累加处）。
     *
     * 节拍只在跃迁途中走：对齐 / 充能 / 不飞的时候清零，所以"按住 5 s"永远指
     * "真正在跃迁里飞了 5 s"，不把充能那 3 s 算进去。
     *
     * 累加值夹在 [WarpDistanceDescent.CHECK_INTERVAL_SECONDS]：满了就停在那里，
     * 于是条件一旦成立当帧就能降（不需要再等一拍），但**每 5 s 最多降一档**的限制仍然成立。
     *
     * @param deltaSeconds 本帧秒数
     */
    private fun tickDistanceDescentClock(deltaSeconds: Float) {
        if (!warp.isInTransit) {
            distanceDescentSeconds = 0f
            return
        }
        if (deltaSeconds <= 0f || !deltaSeconds.isFinite()) return
        val step = deltaSeconds.coerceAtMost(FlightDynamics.MAX_STEP_SECONDS)
        distanceDescentSeconds =
            (distanceDescentSeconds + step)
                .coerceAtMost(WarpDistanceDescent.CHECK_INTERVAL_SECONDS.toFloat())
    }

    /**
     * 这一拍能不能做一次距离降档（节拍已满 + 距离条件成立）。
     *
     * @param remainingLightYears 到目标还剩多少光年
     * @param reservedTiers 预留给触界降档的档数（见 [boundaryDescentsRemaining]）
     */
    private fun distanceDescentReady(remainingLightYears: Double, reservedTiers: Int): Boolean {
        if (distanceDescentSeconds + HOLD_TIME_EPSILON_SECONDS <
            WarpDistanceDescent.CHECK_INTERVAL_SECONDS.toFloat()
        ) {
            return false
        }
        return WarpDistanceDescent.shouldDescend(remainingLightYears, tierController.tier, reservedTiers)
    }

    /**
     * 本航段还要走几次**触界降档**（团 → 星系 → 行星系各一次）。
     *
     * 距离降档必须为它们**预留档位**（2026-11-16 负责人规则：先留触界，剩下的给距离）。
     * 不预留时距离降档会把档位一路花到恒星际跃迁，之后触界只能原地不动，
     * 航段退化成"新档满杆 1 秒"，看起来像瞬移过级。
     *
     * | 当前航段目标 | 还要触界几次 | 预留档数 |
     * | --- | --- | --- |
     * | 星系团 | 团 → 星系、星系 → 行星系 | 2 |
     * | 星系 | 星系 → 行星系 | 1 |
     * | 行星系（终点） | 无 | 0 |
     *
     * @param target 当前航段的目标
     * @return 预留档数（`0..2`）
     */
    private fun boundaryDescentsRemaining(target: WarpTarget): Int =
        when (target.kind) {
            WarpTargetKind.GALAXY_CLUSTER -> 2
            WarpTargetKind.GALAXY -> 1
            else -> 0
        }

    /**
     * **距离降档阶梯**（2026-11-16，负责人规则）：触界降档之后，剩余距离每缩到
     * "装不进下一档的 60 s 行程"，就降一档；每 5 s 最多一档，降到恒星际跃迁为止。
     *
     * ## 只在"巡航段"执行
     *
     * 逼近调度接管时它自己按 `距离 ÷ 剩余时间` 判降档（同样的规则，节拍闸门在
     * [advanceApproach] 里卡），这里**不再插一手**：两个时钟同时改档会出现
     * "一帧降两档 / 档位来回跳"。
     *
     * ## 为什么不归零速度
     *
     * 与航点降档同一条：速度按新档区间做对数重标定（[WarpDescent.rescaleForwardSpeed]），
     * 玩家看到的是"慢下来一档"，不是"急停"。归零留给"玩家自己拉降档档位"。
     *
     * ## 为什么不会自动降到行星系超巡
     *
     * [WarpDistanceDescent.descendTarget] 的地板是恒星际跃迁。再往下一档意味着
     * **退出跃迁**，那必须由玩家在 10 s 空窗期里拉杆决定（落点完全不同：虚空 vs 到站）。
     *
     * @param current 本帧的状态
     * @return 可能降过一档的新状态
     */
    private fun advanceDistanceDescent(current: FlightState): FlightState {
        // 锁死档（1 类）：跃迁途中"按剩余距离降档"属于自动换档，停用。
        // 安全出口不在这里：抵达 / 航点降档走 `descendToWaypoint`，退出跃迁走 `exitWarpToSupercruise`。
        if (automaticTierChangeBlocked) return current
        val target = warp.target ?: return current
        if (!warp.isInTransit || !tierController.tier.isJump) return current
        if (legRun?.isControlling == true) return current
        // 同一帧已经降过一档（航点 / 拉杆 / 调度）：这一帧不再降第二档
        if (descendedThisFrame) return current
        val remaining = remainingLightYearsToTarget(target)
        // 触界降档要用的档先留住，剩下的才轮到距离降档（W2 预算分配）
        val reserved = boundaryDescentsRemaining(target)
        if (!distanceDescentReady(remaining, reserved)) return current
        val from = tierController.tier
        val next = WarpDistanceDescent.descendTarget(remaining, from, reserved) ?: return current
        distanceDescentSeconds = 0f
        val speedBefore = current.velocity.forwardKmPerSecond
        tierController.force(next)
        inputState.setTier(next)
        lastTierTransition =
            TierTransition(
                from = from,
                to = next,
                reason = TierShiftReason.DISTANCE_DESCENT,
                requiresCharge = false,
                speedAtShiftKmPerSecond = speedBefore,
            )
        descendedThisFrame = true
        return current.copy(
            velocity =
                current.velocity.copy(
                    forwardKmPerSecond =
                        WarpDescent.rescaleForwardSpeed(speedBefore, from, next),
                ),
        )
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
        val heading = inSky(current).headingDirection()
        if (allowCelestialBodies && location.isAtSystem) {
            val bodyAim = SystemBodyTargeting.acquire(heading, systemBodies)
            if (bodyAim != null) {
                headingCandidate = bodyAim
                return
            }
        }
        val finder = aimFinder()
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
     * 推力杆拉回降档区 → **逐档降档，降到最低跃迁档之后再退出跃迁**（2026-11-16 新规则）。
     *
     * ## 规则原话（负责人 2026-11-16）
     *
     * > 跃迁途中拉杆降档，每 2 秒降低 1 档，直到退出跃迁。
     *
     * ## 与旧行为（一帧取消）的区别
     *
     * 旧实现只要杆进降档区就**当帧** `abortWarp()`：最高档直接跳到超巡，
     * 玩家看到的是"白光一闪、目标没了"，没有任何降档过程 —— 与 `TierController`
     * 那套"降档要逐级"的规则完全相反（那里是 1 s 一档，跃迁途中却 0 s 到底）。
     *
     * 现在：
     *
     * | 阶段 | 行为 |
     * | --- | --- |
     * | 对齐 / 充能中（还没入档） | 立即取消（飞船一步都没走，"降档"没有意义） |
     * | 跃迁途中、10 s 捕获窗口内 | 立即抵达（窗口语义：拉杆即到站，不能等 2 s） |
     * | 跃迁途中、档位高于恒星际跃迁 | 每 [WARP_DOWNSHIFT_STEP_SECONDS] 秒降 1 档（速度按新档重标定） |
     * | 跃迁途中、已在恒星际跃迁 | 再满 [WARP_DOWNSHIFT_STEP_SECONDS] 秒 → 退出跃迁（落在虚空，保留锁定） |
     *
     * ## 为什么每档都要重标定速度
     *
     * 档位之间差 25–700 倍，只改档位不摆速度，旧档的余速在新档的加速度量程下
     * 永远降不下来（与 [AdvanceApproach] 里同一个坑）。所以每一档都走
     * [WarpDescent.rescaleForwardSpeed]（保持"行程比例"不变）。
     *
     * @param current 本帧的状态
     * @param deltaSeconds 本帧秒数
     * @return 可能降过档 / 退出跃迁后的状态（没动作时原样返回）
     */
    private fun downshiftWarpIfLeverPulledBack(
        current: FlightState,
        deltaSeconds: Float,
    ): FlightState {
        if (!warp.isChargingUp && !warp.isInTransit) {
            warpLeverDownshiftSeconds = 0f
            return current
        }
        if (!ThrottleLever.isDownshiftRequested(inputState.tier(), inputState.throttleLever())) {
            // 杆离开降档区：这一次"按住"作废，下次要重新数满 2 s
            warpLeverDownshiftSeconds = 0f
            return current
        }
        // 充能 / 对齐中一步都没走，直接取消（既有语义）
        if (!warp.isInTransit) return if (abortWarp()) mutableState.value else current
        // 捕获窗口内拉杆 = 到站（窗口只有 10 s，等 2 s 会吃掉五分之一的窗口）
        if (warp.isWithinCaptureWindow) return if (abortWarp()) mutableState.value else current
        // 锁死档（1 类）：跃迁途中不再"按住拉杆逐档降档 / 退出跃迁"——只有控制指令能改档。
        // 上面两条保留：充能中取消与捕获窗口到站是玩家意图与落点规则，不是自动换档。
        if (automaticTierChangeBlocked) {
            warpLeverDownshiftSeconds = 0f
            return current
        }

        if (deltaSeconds > 0f && deltaSeconds.isFinite()) {
            warpLeverDownshiftSeconds += deltaSeconds.coerceAtMost(FlightDynamics.MAX_STEP_SECONDS)
        }
        if (warpLeverDownshiftSeconds + HOLD_TIME_EPSILON_SECONDS < WARP_DOWNSHIFT_STEP_SECONDS) {
            return current
        }
        warpLeverDownshiftSeconds = 0f
        val from = tierController.tier
        val lower = TierController.lower(from)
        // 已经在最低跃迁档：再按住一拍就是"退出跃迁"（落虚空，保留锁定，见 abortWarp）
        if (!lower.isJump || lower == from) {
            return if (abortWarp()) mutableState.value else current
        }
        val speedBefore = current.velocity.forwardKmPerSecond
        tierController.force(lower)
        inputState.setTier(lower)
        lastTierTransition =
            TierTransition(
                from = from,
                to = lower,
                reason = TierShiftReason.DOWN_LEVER,
                requiresCharge = false,
                speedAtShiftKmPerSecond = speedBefore,
            )
        lastWarpEvent = WarpEvent.NONE
        // 速度已按新档重标定：交给 ⑥ 跳过"降档归零"（归零会把跃迁变成急停）
        descendedThisFrame = true
        return current.copy(
            velocity =
                current.velocity.copy(
                    forwardKmPerSecond =
                        WarpDescent.rescaleForwardSpeed(speedBefore, from, lower),
                ),
        )
    }

    /**
     * 推进跃迁时间线并处理一次性事件。
     *
     * @param current 当前状态
     * @param deltaSeconds 本帧秒数
     * @return 事件处理后的状态（抵达 / 错过会退回超巡并改写速度，必须把结果传回去）
     */
    private fun advanceWarp(current: FlightState, deltaSeconds: Float): FlightState {
        val target = warp.target
        val event =
            warp.tick(
                deltaSeconds = deltaSeconds,
                remainingSeconds = arrivalGateSeconds(current),
                targetReady = targetBodiesReady(),
                // 只有**终点**那一段才开 10 s 窗口：上级结构（团 / 星系）的到站
                // 是航点，那一刻要降档接着下潜，不是退出跃迁（2026-11-15 修正）。
                // 2026-11-16 起判据不是"层级 == 行星系"，而是"这一层有没有下一级成员"：
                // 关闭「开启虚拟天体」后，只有星系 / 团数据的目标就是终点，同样要开窗口。
                exitWindowAllowed = target != null && isTerminal(target),
            )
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

            // 到站：一律走"减速到站"这一支（航点下潜 / 终点落点 / 没有下一级时按错过）
            //
            // ## 为什么不再按杆位分岔（2026-11-15 修正，BUG-0106）
            //
            // 旧写法：抵达那一刻杆位还在越界档 ⇒ 判成"没减速、直接飞过去"，于是
            // 白光一闪、解除锁定。那是逼近调度器问世之前的规则（2026-11-01）——
            // 那时速度由杆位决定，"压着越界档"确实等于"不减速"。
            //
            // 现在减速是**调度器**做的：它会按 `p·D/T` 的剖面把速度压下来并逐级降档，
            // 而杆位留在越界档只表示玩家"还想更快"。只看杆位就会把每一次自动减速到站
            // 都误判成"没减速" ⇒ 玩家看到"最高档跃迁白光一闪、丢目标、没有降档过程"。
            //
            // "冲过目标"的语义没有消失：它现在只在**航点没有可用下一级**时出现
            //（`WarpDescent.DescentOutcome.DEAD_END` → `releaseAfterWaypoint`），
            // 以及与"无目标跃迁"连用的自动补锁（§4.4）。
            WarpEvent.ARRIVED -> handleArrival(current)

            // 充能中目标就飞过去了：**没有入档**，飞船一步都没走。
            // 所以不落点、不改层级，只把时间线与挂起的迁移收掉（方案 §7.1）
            WarpEvent.MISSED -> {
                warp.reset()
                travelledLightYears = 0.0
                alignmentStartAttitude = null
                // 错过目的地 = 三条解除锁定之一（2026-11-15）
                lockedLanding = null
                predictedLanding = null
                exitWarpToSupercruise(current)
            }

            WarpEvent.ABORTED, WarpEvent.NONE -> current
        }
    }

    /**
     * **无目标跃迁 + 越界档**：在兜底锥里自动捕获下一个目标（§4.4 第 3 行）。
     *
     * ## 与"跃迁中不自动重锁"的关系
     *
     * 这条规则没有放宽：本方法只在 `target == null` 时生效。有目标的时候，
     * 换目标仍然只有玩家点"锁定"这一条路（[lockHeadingCandidate]）。
     * 而"无目标"这个状态本身是由"错过目标后放开锁定"造成的（[releaseAfterWaypoint] /
     * `WarpEvent.ARRIVED` 的越过分支）—— 那时候锁定已经被主动放开了。
     *
     * ## 取哪一级目标
     *
     * 取**上一档**的 `jumpTargetKind`：玩家的意图是"再快一档"（杆压在越界档），
     * 所以锁该是上一级结构（行星系跃迁 → 星系跃迁就锁星系）。逐级拉升由
     * [TierController] 的"按住 1.8 s"照常完成，这里只负责把目标补上。
     *
     * ## 只补**船头 8° 内**的目标（2026-11-18 改）
     *
     * 原先走 60° 兜底锥，实测后果（模拟器）：玩家只是推满杆想离开地球，18 s 后连升到
     * 河系际跃迁，`WARP-TARGET` 打出「锁定 星系群 PGC 5064336 … 来源=兜底（瞄准锥外）」，
     * 3 s 充能后直接跃迁 —— **玩家从没朝那个方向看过**。
     *
     * 现在补锁只在瞄准锥内发生：没有目标就是"无目标跃迁"（直线飞、不充能、不落点），
     * 玩家想看哪儿就转到哪儿，8° 内自然会补上。
     *
     * @param current 当前状态（取船头方向）
     * @return 捕获成功时已切换目标的状态；否则原样返回
     */
    private fun adoptTargetWhileTargetless(current: FlightState): FlightState {
        if (!warp.isInTransit || warp.hasTarget || warp.overshot) return current
        if (!ThrottleLever.isOverdrive(inputState.throttleLever())) return current
        val finder = aimFinder() ?: return current
        // 补哪一级：先从**刚错过的那个**往上抬一级（行星系 → 星系 → 星系团）。
        // 不能再用"上一档的 `jumpTargetKind`"：2026-11-15 起档位按距离分级，
        // `JUMP_SECTOR` 那一档名义上仍看行星系 —— 越界后补回来的还是同一个行星系。
        val kind =
            WarpDescent.parentKindOf(overshotTargetKind ?: WarpTargetKind.PLANETARY_SYSTEM)
                ?: TierController.higher(tierController.tier)?.jumpTargetKind
                ?: tierController.tier.jumpTargetKind
                ?: return current
        val aim = finder.acquireKind(inSky(current).headingDirection(), location, kind) ?: return current
        if (!warp.adoptTarget(aim.target)) return current
        overshotTargetKind = null
        lastAim = aim
        travelledLightYears = 0.0
        alignmentStartAttitude = inSky(current).shipAttitude
        lockedLanding = landingFor(aim.target, inSky(current).headingDirection())
        predictedLanding = predictedLandingFor(current)
        return current
    }

    /**
     * 自动朝向：推越界档 + 锁定目标时，按四段剖面把船头转向目标，并**闸住玩家的姿态轴**。
     *
     * ## 为什么在这里替换输入，而不是在组合根里 `setAxis`
     *
     * 玩家输入（平板摇杆 / 未来的虚拟操纵杆）与自动朝向写的是同一组轴位。若在组合根里
     * 先发玩家的、再发自动的，后发的赢，但"闸住"就变成一条没人保证的时序假设。
     * 在**积分前一步**做替换，闸门与姿态积分在同一帧同一处生效，没有中间态。
     *
     * ## 与 [applyWarpAlignment] 的单一所有者
     *
     * `warp.phase != IDLE`（对齐 / 充能 / 跃迁途中）时本方法直接不接管；
     * 反过来 `applyWarpAlignment` 只在相位非 `IDLE` 时写姿态。两者不可能同帧都生效。
     *
     * ## 让位条件（任一成立就交回玩家）
     *
     * - 杆离开越界档（松杆 / 降档 = 取消，负责人 2026-11-25）；
     * - 档位已升到跃迁档（接下来由跃迁时间线接管）；
     * - 姿态被地表接近 / 起飞 / 停靠占用（[setExternalAttitudeOwnership]）。
     *
     * @param current 本帧积分前的状态（取当前船头与角速度）
     * @param input 玩家输入（已过输入装饰链）
     * @param deltaSeconds 本帧秒数
     * @return 姿态轴被替换后的输入；不接管时原样返回
     */
    private fun applyAutoFacing(
        current: FlightState,
        input: FlightInput,
        deltaSeconds: Float,
    ): FlightInput {
        val target = warp.target
        val active =
            deltaSeconds > 0f &&
                AutoFacingGuidance.isActive(
                    hasLockedTarget = target != null,
                    targetIsCelestial = target?.kind?.isCelestialBody == true,
                    leverInOverdrive = ThrottleLever.isOverdrive(inputState.throttleLever()),
                    tierIsJump = tierController.tier.isJump,
                    warpOwnsAttitude = warp.phase != WarpPhase.IDLE,
                    attitudeOwnedExternally = externalAttitudeOwnership,
                )
        autoFacingActive = active
        if (!active || target == null) {
            autoFacingCommand = AutoFacingCommand.NONE
            return input
        }
        // 目标方向 → 船体局部（+X 右 / +Y 上 / −Z 前），两轴各自走四段剖面
        val bearingLocal = inSky(current).shipAttitude.conjugate().rotate(target.direction)
        val command =
            AutoFacingGuidance.command(
                bearingLocal = bearingLocal,
                yawRateRadPerSecond = current.yawRateRadPerSecond,
                pitchRateRadPerSecond = current.pitchRateRadPerSecond,
                deltaSeconds = deltaSeconds.toDouble(),
            )
        autoFacingCommand = command
        return input.copy(yaw = command.yawAxis, pitch = command.pitchAxis, roll = 0f)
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
        return inSky(current)
            .withShipAttitude(FlightQuat.slerp(start, FlightQuat.facing(target.direction), progress))
            .copy(
                yawRateRadPerSecond = 0f,
                pitchRateRadPerSecond = 0f,
                rollRateRadPerSecond = 0f,
            )
    }

    /**
     * 抵达前的落点预告（**装载阶段开始**时给，2026-11-26 改）。
     *
     * 落点用的是锁定那一刻算好的 [lockedLanding]（`WarpLanding.siteForArrival` 的产物）。
     * 在这里重算一次必然漂移 —— 重算会随船头变，而漂移的表现是
     * "预先加载了一个行星系、真到了另一个"。
     *
     * ## 为什么闸门从"剩余 30 s"改成"装载阶段已开始"
     *
     * 旧闸门是固定 30 s，与排期脱钩：装载估计若是 8 s，玩家要白白飞 22 s 才开始生成；
     * 若是 40 s，请求又发得太晚。现在装载是时间轴的第一段，请求必须与它同刻发出 ——
     * 判据直接问 [legRun] 有没有建起来（它就是在触发视界那一刻建的），
     * 于是"预加载请求"与"装载阶段"是同一个时刻，不会再对不齐。
     *
     * ## 为什么只给**最终下行航段**（2026-11-15）
     *
     * 航点航段（团 → 星系 → 行星系）换的不是最终落点。若那时就把最终落点的天体
     * 绑进窗外，玩家会在飞往**星系**的路上看到最终要落的那个行星系 ——
     * 中间还隔着一次降档与转向。所以航点航段一律不预告。
     *
     * @param current 当前状态（取船头方向，边缘成员的选择依赖它）
     * @return 落点；还早 / 不在跃迁途中 / 这一段不是最终下行时返回 `null`
     */
    private fun predictedLandingFor(current: FlightState): LandingSite? {
        if (warp.phase != WarpPhase.TRANSIT || warp.overshot) return null
        if (warp.target?.kind != WarpTargetKind.PLANETARY_SYSTEM) return null
        // 装载阶段已经建起来 = 预加载该开始了（两者同一个时刻）
        if (legRun == null) return null
        // 锁定那一刻已经定好了落点（`lockedLanding`）：这里只做"提前多久生成"的时间闸门，
        // 不再每帧重算一遍 —— 重算会随船头漂移，生成的天体层与真正停靠的那颗可能不是同一个
        return lockedLanding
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
        // 锁死档（1 类）：档位阶梯整体停用。物理安全出口不经过这里
        // （`SURFACE-GATE` / 抵达 / 航点降档直接调 `setTier`），见 `TierControlMode` 的类注释。
        if (automaticTierChangeBlocked) return
        if (warp.isChargingUp) return
        // 刚退出跃迁的这一帧不判档：档位已被强制落在超巡，再判一次会同一帧继续降/升
        if (exitedWarpThisFrame) return
        val transition =
            tierController.advance(
                leverPosition = inputState.throttleLever(),
                forwardSpeedKmPerSecond = current.velocity.forwardKmPerSecond.toDouble(),
                deltaSeconds = deltaSeconds,
                // 干扰 / 逃逸锥仍然整段封住升档；**逼近调度不再封**（2026-11-15 改）：
                // 调度器的指令速度由 `D ÷ T` 反算，可能高于当前档区间（越界档上限跨档连续），
                // 此时档位必须能跟上去，否则 HUD 上的档位与实际速度长期脱节。
                // 不会来回打架：调度的降档条件是"要求速度 < 本档下限"，那条一旦成立，
                // 速度也就低于本档上限的 97%，升档判定同样不成立。
                //
                // 2026-11-15 补丁（BUG-0106）：调度**正在往下压**时（指令速度低于本档上限）
                // 必须封住升档。降档那一帧速度被摆到 `D ÷ T`，正好贴着新档上限
                // （两档首尾相接），若不封，"速度 ≥ 97% 上限"会连续成立 1.8 s 把档位顶回去，
                // 于是档位在相邻两档之间来回跳、速度指令每帧差 10 倍。
                upshiftBlocked = upshiftLocked || approachDecelerating,
                // 停靠结构挡路：只封跃迁档。超巡必须放行 —— 否则玩家停在团旁连巡航都做不到，
                // 也就没法"转身到 60° 锥外"（那正是这条闸门给的唯一出路）
                jumpUpshiftBlocked = structureApproachBlocked,
                // 升档上限 = 到目标的剩余距离（2026-11-15 改规则，见 `upshiftCeilingFor`）
                upshiftCeiling = upshiftCeilingFor(warp.target),
                // 跃迁途中的降档由 `downshiftWarpIfLeverPulledBack` 独占（2 s 一档 + 最终退出跃迁）
                allowLeverDownshift = !warp.isInTransit,
                // 超巡区间按系尺度定标（2026-11-18）：升档门槛必须跟着它走，否则小系里
                // 永远达不到"97% × 200c"，推到杆顶也升不出跃迁档
                bandOf = inputState::bandOf,
            )
        if (!transition.changed) return

        // **逃逸锥只放行到超巡**：跃迁档起跳前会自动对准目标（`applyWarpAlignment`），
        // 船头被转向目标后就不再"背对天体"，逃逸锥当帧失效 → 又被打回亚光速并中止跃迁。
        // 实测 2026-11-03：贴地背对恒星推到越界档，5 s 后船头被转到 30.7° 偏离，规则自锁。
        if (surfaceInterference && escapeConeAligned && transition.to.isJump) {
            tierController.force(transition.from)
            return
        }

        // "非跃迁 → 跃迁"：先对齐 + 充能，档位挂起。
        //
        // ## 推满油门而没锁目标时**恢复自动锁定**（2026-11-13 负责人决定）
        //
        // 2026-11-08 起锁定改全手动，副作用是"推满油门没反应"：档位停在超巡，
        // 玩家看不出是自己没锁上还是引擎不认。现在改成**手动锁优先、没锁才补一次**：
        // 判据仍是 `headingCandidate`（船头 8° 瞄准锥），与平板"锁定"按钮
        // 同一份产出点，所以"自动锁到谁"与"按钮会锁到谁"永远一致，不存在两套判据。
        //
        // 只在 `IDLE` 可见地生效（`lockHeadingCandidate` → `setTarget` 的守卫）：
        // 对齐 / 充能 / 跃迁途中再推一次杆不会换目标，手动锁过的目标也不会被覆盖。
        if (transition.requiresCharge && !warp.hasTarget) {
            lockHeadingCandidate()
        }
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
                alignmentStartAttitude = inSky(current).shipAttitude
                // 起跳 = 离开上一处停靠结构（换个目标飞走了）。不在这里清的话，
                // 抵达新目标之前窗外会一直挂着旧那处的 60° 构图
                dockedStructureId = null
                structureApproachBlocked = false
                return
            }
        }
        // ---- 跃迁档必须有目标（2026-11-18，A3 升档意图门槛）----
        //
        // 2026-11-08 起的规矩就是"不锁目标升不了跃迁档"，但它一直靠**自动补锁必有结果**
        // 兜着：旧的补锁用 60° 兜底锥，几乎总能捞到某个几亿光年外的星系团，
        // 于是"没有目标"这条路径实际上没被走到过。2026-11-18 把补锁收到 8° 瞄准锥之后
        // （见 `WarpTargeting.acquireKind`），这条路立刻暴露：**满杆 35 s 能一路升到
        // `JUMP_OBSERVABLE`（7×10²⁰ km/s），把船扔到 54 亿 AU 之外且没有目标可回**。
        // 实测日志见 `docs/changes/2026-11-18-approach-corridor-and-landing-hold.md`。
        //
        // 因此这里把"必须有目标"变成硬条件：没有目标（含 8° 锥内没有候选）就停在原档，
        // 超巡满速 200 c 照常可飞、可转向、可重新瞄准。跃迁档之间的升档同样要求目标 ——
        // 越过航点后目标会被清空，那时候"逐级拉升"必须先补锁成功才成立。
        //
        // 判据必须带 `to.ordinal > from.ordinal`：跃迁档之间**降档**时 `to.isJump` 也为真，
        // 只看它会把"团 → 星系群"的降档一起挡掉（实测：满杆松回 0 后卡在团跃迁不动）。
        if (transition.to.isJump && transition.to.ordinal > transition.from.ordinal && !warp.hasTarget) {
            upshiftRejectedForNoTarget = true
            tierController.force(transition.from)
            return
        }
        inputState.setTier(transition.to)
        lastTierTransition = transition
    }

    /**
     * 本次跃迁允许升到的最高档 = **到目标的剩余距离**（2026-11-15 新规则）。
     *
     * ## 为什么不再看目标的天文层级
     *
     * 旧规则按 `target.kind` 封顶（锁行星系 ⇒ 行星系跃迁），于是"锁一个 24 kly 外的
     * 行星系"只能升到 4 ly/s 那一档 —— 要飞 7.7 小时（2026-11-15 模拟器实测）。
     * 星图允许玩家放大到行星系再锁定，此时"目标是行星系"与"距离是 24 kly"同时成立，
     * 拿前者封顶就把后者的信息全丢了。
     *
     * 新规则只问一件事：**这一段有多远**。由 [ThrottleTier.tierForDistance] 给出
     * "满杆巡航 6–60 秒飞完"的那一档，于是：
     *
     * | 航段 | 上限 |
     * | --- | --- |
     * | 24 kly（星系内） | 星系内跃迁 |
     * | 330 kly（团外深空 → 星系） | 星系际跃迁 |
     * | 45 Gly（可观测边缘） | 可观测宇宙跃迁 |
     *
     * 逐级降档那条时序不受影响：它由**抵达时的结构层级**驱动（`WarpDescent`），
     * 与升档上限无关 —— 两轴各管各的，才不会互相打脸。
     *
     * ## 2026-11-26 起改由**本次预算**反推（方案 §6.2）
     *
     * 写死的 60 s 参考被换成 `v_avg = D / (L_est + F + A)` 能容纳的最低跃迁档：
     * 装载估计 8 s 与 40 s 的两段同样距离，全程平均速度不同，允许的档位就该不同。
     * `v_avg` 低于底档下限（不该走跃迁）时退回几何阶梯 —— 让逼近调度自己按
     * `shouldBegin` 决定接不接管，而不是在这里把上限砍到超巡。
     *
     * 无目标（自由跃迁 / 调试）不设上限：没有距离就没有"这一档够不够"这个问题。
     *
     * @param target 当前航段的飞行目标
     */
    private fun upshiftCeilingFor(target: WarpTarget?): ThrottleTier {
        if (target == null) return ThrottleTier.JUMP_OBSERVABLE
        if (target.kind.isCelestialBody) return ThrottleTier.JUMP_OBSERVABLE
        val distance = remainingLightYearsToTarget(target)
        return LegPacingPlanner.tierForBudget(budgetOf(target), distance)
            ?: ThrottleTier.tierForDistance(distance)
    }

    /**
     * 一个目标在**星表里的几何**（方向 + 日心距离）。
     *
     * ## 为什么不能直接用 `warp.target`
     *
     * 航点续飞时 `warp.target` 是"航段副本"：它的 `distanceLightYears` 被改成了
     * **本段行程**（见 [WarpDescent.legDistanceLightYears]）。拿它当上级去算下一段，
     * 减法得到的是"上一段行程 − 子结构日心距离"，在本项目里就是两万光年这种假数 ——
     * 表现是航点之后要飞十几小时。
     *
     * 所以凡是"需要真实几何"的地方（航段行程）都从这里取；找不到条目时退回传入的那个
     * （调试注入的目标不在星表里，那种情况下它本来就是真值）。
     *
     * @param target 航段副本或星表条目
     * @return 星表里的同 id 条目；没有时返回 [target]
     */
    private fun catalogGeometryOf(target: WarpTarget): WarpTarget =
        targeting?.targetById(target.id) ?: target

    private fun landingFor(leg: WarpTarget, heading: Vec3): LandingSite? {
        val catalog = catalogGeometryOf(leg)
        val landing = WarpLanding.siteForArrival(catalog, heading, targeting?.targets.orEmpty()) ?: return null
        return if (landing.system.id == leg.id) landing.copy(centerDirection = leg.direction.normalized()) else landing
    }

    /**
     * 航点要下潜到**哪一个**子结构：锁定那一刻预定好的落点链上那一级。
     *
     * | 抵达 | 返回 |
     * | --- | --- |
     * | 星系团 | 落点所在的那颗成员星系 |
     * | 星系 | 落点那个成员行星系 |
     * | 其它 | `null`（退回按船头临时挑） |
     *
     * @param arrived 刚抵达的航点
     */
    private fun plannedChildOf(arrived: WarpTarget): WarpTarget? {
        val landing = lockedLanding ?: return null
        return when (arrived.kind) {
            WarpTargetKind.GALAXY_CLUSTER ->
                landing.system.parentId
                    ?.let { galaxyId -> targeting?.targets?.firstOrNull { it.id == galaxyId } }
            WarpTargetKind.GALAXY ->
                landing.system.takeIf { it.parentId == arrived.id }
            else -> null
        }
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
     * 累计飞行里程：把本帧前进分量换成光年加到 [odometerLightYears] 上。
     *
     * 只算前进分量（后退与平移不改变星系内位置的意义与 [accumulateTravelledDistance] 一致）。
     * 与航段里程的区别：**不看有没有锁定目标、不夹到目标距离、不归零**。
     *
     * @param current 当前状态（取前进速度）
     * @param deltaSeconds 本帧秒数
     */
    private fun accumulateOdometer(current: FlightState, deltaSeconds: Float) {
        val forwardKmPerSecond = current.velocity.forwardKmPerSecond.toDouble()
        if (!forwardKmPerSecond.isFinite() || forwardKmPerSecond <= 0.0) return
        val delta = deltaSeconds.coerceAtMost(FlightDynamics.MAX_STEP_SECONDS).toDouble()
        if (delta <= 0.0) return
        val lightYears = forwardKmPerSecond / ThrottleTier.KILOMETERS_PER_LIGHT_YEAR * delta
        odometerLightYears += lightYears
        // 团外深空的位移：与总里程同源（同一个前进分量、同一个 dt），但**逐帧沿船头累加向量**。
        // 用标量 × 当前船头会把"飞出去再拐回来"折成直线（见 IntergalacticOffset 的注释）。
        if (isInIntergalacticVoid) {
            voidOffset = voidOffset.advancedBy(chartAxis(inSky(current).headingDirection()), lightYears)
        }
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
        return remainingLightYearsToTarget(target) / lightYearsPerSecond
    }

    /**
     * 到目标还剩多少光年（先按**已飞距离**折算，再夹到 0）。
     *
     * @param target 当前航段的目标
     * @return 剩余光年（`>= 0`）
     */
    private fun remainingLightYearsToTarget(target: WarpTarget): Double =
        (target.distanceLightYears - travelledLightYears).coerceAtLeast(0.0)

    /**
     * 喂给 [WarpTransit.tick] 的"到目标还剩多少秒" —— **逼近调度接管时换成它的时钟**。
     *
     * ## 为什么必须换
     *
     * 调度器把抵达过程拆成 `飞行段（10–100 s） + 表演段（5–10 s）`。若时间线还按
     * "距离 ÷ 当前速度"判到站，两种时钟会互相打架：调度器刚把速度降下来，
     * 时间线算出的剩余时间立刻变长，倒计时来回跳，到站时刻无法预测。
     *
     * 换成调度时钟之后：
     *
     * | 相位 | 喂进去的值 | 效果 |
     * | --- | --- | --- |
     * | 逼近 | `飞行剩余 + 表演时长` | 到站门关着（> 10 s），倒数只在最后 10 s 出现 |
     * | 表演 | `表演剩余` | 到站门在这段里关着，放完表演那一帧才开 |
     * | 完成 / 没接管 | `null`→退回 `距离 ÷ 速度` | 旧行为不变 |
     *
     * @param current 当前状态（没接管时用来算 `距离 ÷ 速度`）
     * @return 剩余秒数；`null` = 不知道（没有目标 / 不在前进）
     */
    private fun arrivalGateSeconds(current: FlightState): Double? {
        val run = legRun
        if (run != null) {
            return when (run.phase) {
                // 装载 / 飞行 / 抵达表演：到站门关着（> 0）。抵达表演段喂的是"抵达剩余"，
                // 于是门在表演放完的那一帧才开 —— 这就是"贴脸放到 60° 再开窗口"。
                LegPhase.LOAD, LegPhase.FLIGHT -> run.remainingSeconds
                LegPhase.ARRIVE -> if (warp.target?.let(::isTerminal) == true) 0.0 else run.remainingSeconds
                // 表演放完 = 到站门打开：行星系在这里开 10 s 捕获窗口（需求 4），
                // 星系 / 团是航点，不开窗口，当帧就判到站降档。
                //
                // 必须显式给 0 而不是退回 `距离 ÷ 速度`：那一刻飞船可能还剩几百光年
                // （表演期间没有再前进），退回算出来是一个巨大正数，门永远不开。
                LegPhase.DONE -> 0.0
                LegPhase.CRUISE -> remainingSecondsToTarget(current)
            }
        }
        return remainingSecondsToTarget(current)
    }

    /**
     * 到站后的分岔：**航点继续飞，终点才落点**（`galaxy-model-and-approach.md` §4.1）。
     *
     * | 抵达 | 结论 | 下一步 |
     * | --- | --- | --- |
     * | 星系团 | 航点 | 降一档（团跃迁 → 星系跃迁），锁定最近的成员星系，继续跃迁 |
     * | 星系 | 航点 | 降一档（星系跃迁 → 行星系跃迁），锁定最近的成员行星系，继续跃迁 |
     * | 行星系 | 终点 | 10 s 窗口 + 落点（[arriveAtTarget]） |
     * | 航点没有成员 | 错过 | 清目标、保档保速，进入无目标跃迁 |
     *
     * 判定全部来自纯函数 [WarpDescent.planDescent]，本方法只负责**执行**：
     * 写层级、换目标、重标定速度、排一条 [WaypointRecord] 给组合根。
     *
     * @param current 到站那一帧的状态
     * @return 处理后的状态（航点要继续跃迁、终点要落点、错过要清目标）
     */
    private fun handleArrival(current: FlightState): FlightState {
        // 走到"减速到站"这一支就不再是"错过之后补目标"的场景了
        overshotTargetKind = null
        val target = warp.target ?: return exitWarpToSupercruise(current)
        val plan =
            WarpDescent.planDescent(
                arrivedKind = target.kind,
                arrivedId = target.id,
                childrenOf = { parentId -> targeting?.childrenOf(parentId).orEmpty() },
                heading = inSky(current).headingDirection(),
                tier = tierController.tier,
                // 越界档不参与抵达判定（2026-11-15 修正，BUG-0106）：
                // 抵达前减速由逼近调度器负责，杆位留在越界档只表示玩家"还想更快"，
                // 不代表没减速。旧写法把它当"冲过目标"，于是每一次自动减速到站都被
                // 判成越过（白光一闪 + 解除锁定）。
                // `planDescent` 里的 `OVERSHOOT` 规则仍然保留（航点 + 显式要求"不停"时用），
                // 但当前生产调用方一律传 false：到站就要落点 / 下潜。
                overdrive = false,
                // 落点链上预定好的下一级：导航预告 / 真正停靠 / 下潜方向必须是同一个
                plannedChild = plannedChildOf(target),
            )
        lastDescentPlan = plan
        return when (plan.outcome) {
            WarpDescent.DescentOutcome.WAYPOINT -> descendToWaypoint(current, target, plan)
            WarpDescent.DescentOutcome.TERMINAL -> arriveAtTarget(current, target)
            // 航点没有成员、或已经是最低跃迁档：**飞越** —— 不停靠、不换天、不改层级，
            // 只放开锁定继续飞（缺口 #7 的 PASSED_BY）。
            WarpDescent.DescentOutcome.DEAD_END -> releaseAfterWaypoint(current, target, plan)
            // `OVERSHOOT` 生产路径已不走（`overdrive = false`，BUG-0106）；
            // 保留它只作显式"要求不停"的入口，与死路同一条路：飞越。
            WarpDescent.DescentOutcome.OVERSHOOT -> releaseAfterWaypoint(current, target, plan)
        }
    }

    /**
     * 抵达**航点**：降一档、转向下一级子结构、速度按新档重标定（**不清零**）。
     *
     * ## 三件事的顺序
     *
     * 1. 先算新速度（要用**旧档**读当前速度的行程比例）；
     * 2. 再改档位（`tierController.force` + `inputState`），并记一条
     *    `WAYPOINT_DESCENT` 迁移 —— 组合根靠它触发一次 `TIER_SHIFT` 抖动（§4.3）；
     * 3. 最后换目标（`warp.continueTo`）并把已飞距离归零。
     *
     * ## 为什么不落点、不退出跃迁
     *
     * 航点是"逐层深入"的中转，玩家没松油门。落点与退出会把 3 秒充能与一次天体层
     * 生成白白丢掉，且窗外会从"正在接近的星系"跳成"某个边缘行星系"（§4.1）。
     *
     * @param current 到站那一帧的状态
     * @param arrived 刚抵达的航点
     * @param plan 下潜计划（一定带 `nextTarget` 与 `nextTier`）
     */
    private fun descendToWaypoint(
        current: FlightState,
        arrived: WarpTarget,
        plan: WarpDescent.DescentPlan,
    ): FlightState {
        val nextTarget = plan.nextTarget
        val mandatoryTier = plan.nextTier
        if (nextTarget == null || mandatoryTier == null) {
            return releaseAfterWaypoint(current, arrived, plan)
        }
        val fromTier = tierController.tier
        // 航段行程：子结构与上级的**真实距离差**（不是子结构的日心距离 —— 那会让玩家
        // 把整段距离重飞一遍）。见 `WarpDescent.legDistanceLightYears`。
        //
        // 上级必须取**星表里的几何**（`catalogGeometryOf`）：`arrived` 可能正是上一段
        // 的"航段副本"，它的 `distanceLightYears` 已经被改成本段行程了 ——
        // 拿它做减法会把上一段行程当成上级的日心距离，算出 2 万光年的下一段。
        val parentGeometry = catalogGeometryOf(arrived)
        // ① 先按"结构降一档"量出下一段长度，② 再让**距离**补一刀（只许更低，见
        // `WarpDescent.tierForLeg`），③ 用最终档位重算一次航段下限（下限与档位有关）
        val waypoint = targeting?.locationAfterArrival(arrived) ?: location
        val outgoing = bearingsAt(waypoint, null)?.invoke(nextTarget)
        // 只有星图能给出两端的独立坐标时，才用空间距离替代目录中的径向差。
        fun nextDistance(tier: ThrottleTier): Double =
            outgoing?.distanceLightYears ?: WarpDescent.legDistanceLightYears(nextTarget, parentGeometry, tier)
        val provisionalLeg = nextDistance(mandatoryTier)
        val nextTier = WarpDescent.tierForLeg(mandatoryTier, provisionalLeg)
        val speedBefore = current.velocity.forwardKmPerSecond
        val rescaled = WarpDescent.rescaleForwardSpeed(speedBefore, fromTier, nextTier)
        tierController.force(nextTier)
        inputState.setTier(nextTier)
        lastTierTransition =
            TierTransition(
                from = fromTier,
                to = nextTier,
                reason = TierShiftReason.WAYPOINT_DESCENT,
                requiresCharge = false,
                speedAtShiftKmPerSecond = speedBefore,
            )
        descendedThisFrame = true
        // 触界降档刚刚用掉一拍：距离降档要**从这里重新数 5 s**（2026-11-16 规则原文
        // 是"完成降档后……每 5 秒检测一次距离降档条件"，所以这一帧不能立刻再降一档）
        distanceDescentSeconds = 0f
        // 层级推进到抵达的那一级：团 → 团内，星系 → 星系内。窗外剖面据此换天。
        location = waypoint
        lastLanding = null
        // 航点是一个正在"钻进去"的壳：往下潜就该画内部，不再画靠近景
        dockedStructureId = null
        structureApproachBlocked = false
        arrivedTarget = arrived
        predictedLanding = null
        val leg = outgoing ?: nextTarget.copy(distanceLightYears = nextDistance(nextTier))
        lockedLanding?.takeIf { it.system.id == leg.id }?.let {
            lockedLanding = it.copy(centerDirection = leg.direction.normalized())
        }
        // 换目标并续飞：相位回到 TRANSIT、不重新充能、不打开新的退出窗口
        if (!warp.continueTo(leg)) {
            // 理论上不会发生（相位一定是 ARRIVED）；发生就退回"清目标继续飞"这条最保守的路
            return releaseAfterWaypoint(current, arrived, plan)
        }
        travelledLightYears = 0.0
        // 下一段的对准起点：从当前姿态转向新目标
        alignmentStartAttitude = inSky(current).shipAttitude
        val next =
            current.copy(velocity = current.velocity.copy(forwardKmPerSecond = rescaled))
        if (pendingWaypoints.size >= MAX_PENDING_ARRIVALS) pendingWaypoints.removeFirst()
        pendingWaypoints.addLast(
            WaypointRecord(
                arrived = arrived,
                nextTarget = leg,
                nextTier = nextTier,
                location = location,
                state = next,
                reason = plan.reason,
            ),
        )
        return next
    }

    /**
     * 到站了但这一级**无处可落**（没有成员 / 已是最低跃迁档 / 越界档冲过航点）：
     * **只清目标**，档位与速度都不动，并记一条 [PassedByRecord]。
     *
     * ## 为什么在清目标的地方记账
     *
     * 「飞越」与「错过」对玩家的后果不同：
     * - **飞越**（本函数）：真的到了那一层，只是这一级没有可用的下一级 —— 不换天、不降档；
     * - **错过**（`WarpEvent.MISSED`）：充能没完成就飞过去了，飞船一步都没走。
     *
     * 两条都清目标，混成一句"错过"会把一次成功抵达写成失败（缺口 #7）。
     * 记账放在这里而不是各路调用点：四个调用点（死路 / 下潜计划缺失 / 续飞失败 /
     * 显式要求不停）对玩家是同一件事，分散记账必然漏一处。
     *
     * 清完目标之后飞船处于无目标跃迁（§4.4）：玩家可以拉杆落虚空，
  2260|     * 也可以继续压着越界档 —— 那种情况下 [advanceTier] 的自动补锁会接管
     * （`lockHeadingCandidate` + [WarpTransit.adoptTarget]）。
     *
     * @param current 到站那一帧的状态（清目标后原样返回，速度 / 档位 / 姿态都不动）
     * @param arrived 被飞越的航点
     * @param plan 下潜计划（原因与日志都取自它）
     * @return 清掉目标后的状态
     */
    private fun releaseAfterWaypoint(
        current: FlightState,
        arrived: WarpTarget,
        plan: WarpDescent.DescentPlan,
    ): FlightState {
        // 飞越记录：所在层级**原样带出**（不换天），原因用下潜计划里那一句
        if (pendingPassedBy.size >= MAX_PENDING_ARRIVALS) pendingPassedBy.removeFirst()
        pendingPassedBy.addLast(
            PassedByRecord(arrived = arrived, location = location, reason = plan.reason),
        )
        // 记下错过的是哪一级：自动捕获要补**更大一级**结构，补回同一个行星系会让
        // 窗口重开、逼近重来（2026-11-15 实测死循环）。
        // 2026-11-15 修正（BUG-0106）：这一行原来写在 `ARRIVED` 的"杆位在越界档"分支里，
        // 而那条分支已被删掉 —— 错过的记录必须跟着**真正错过的地方**走。
        overshotTargetKind = arrived.kind
        // markOvershot 把相位拨回 TRANSIT，releaseOvershotTarget 才肯放开锁定
        if (!warp.overshot) warp.markOvershot()
        warp.releaseOvershotTarget()
        travelledLightYears = 0.0
        predictedLanding = null
        alignmentStartAttitude = null
        lastDescentPlan = plan
        return current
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
        // 锁定那一刻定好的落点优先（`lockedLanding`）：它与落点预告、下潜方向是同一份。
        // 只有链条缺失（星表没有成员 / 调试注入的目标）时才现场再解一次。
        val landing =
            lockedLanding?.takeIf { it.system.id == target.id }
                ?: landingFor(target, inSky(current).headingDirection())
        // 层级：有落点按落点写；没有落点（那片结构里没有成员）就按目标层级写
        location = landing?.location ?: targeting?.locationAfterArrival(target) ?: location
        // 停靠结构：**只在"没有落点"且目标是星系 / 团时**成立（2026-11-16 需求）。
        // 有落点 ⇒ 落到的是行星系，层级里的 systemId 已经说清"我在哪"，再记一个结构会让
        // 窗外同时摆出 60° 构图与行星系天体层。
        dockedStructureId =
            if (landing == null &&
                (target.kind == WarpTargetKind.GALAXY || target.kind == WarpTargetKind.GALAXY_CLUSTER)
            ) {
                target.id
            } else {
                null
            }
        // 停靠结构一换，挡路闸门的锁存也要重来（否则上一处的"已放行"会漏到这一处）
        structureApproachBlocked = false
        lastLanding = landing
        arrivedTarget = target
        warp.reset()
        travelledLightYears = 0.0
        // 对齐态与目标一起清掉：不清的话下一帧 applyWarpAlignment 会拿旧目标继续转
        alignmentStartAttitude = null
        predictedLanding = null
        // 抵达 = 三条解除锁定之一（2026-11-15）：预定落点与 `warp` 里的一起清
        lockedLanding = null
        clearApproach()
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
    private fun exitWarpToVoid(
        current: FlightState,
        target: WarpTarget?,
        retainLock: Boolean = false,
    ): FlightState {
        // 必须在 exitWarpToSupercruise 之前取档位：那里会把档位强制改成超巡
        val crossing = crossingLevelOf(tierController.tier)
        val voidLocation = WarpLanding.voidLocationFor(location, crossing)
        // 团外深空 = 三级全空：与"平飞越界"是**两条不同入口**，都要在清层级之前问一次位置，
        // 否则这条入口出来的船没有坐标（BUG-0198 §1 的第二条入口：团跃迁半路退出）。
        val voidAnchor =
            if (voidLocation.isIntergalacticVoid) {
                usableVoidAnchor(chartPositionLyOf(location))
            } else {
                null
            }
        location = voidLocation
        lastLanding = null
        // 半路退出 = 离开停靠结构：窗外要退回"四周散布的成员星系"，不是那团靠近景
        dockedStructureId = null
        structureApproachBlocked = false
        // 半路跳出保留锁定（2026-11-15）：调用方已用 `abort(retainTarget = true)` 把时间线
        // 拨回 IDLE 并把目标留下，这里**不能再 reset** —— 那会把刚保住的锁定又清掉。
        if (!retainLock) warp.reset()
        travelledLightYears = 0.0
        // 锚点只在团外深空需要；团内虚空 / 星系内一律清掉，位置回到星图口径（BUG-0198）
        voidAnchorLy = voidAnchor
        voidOffset = IntergalacticOffset.ZERO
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
     * 2026-11-15 起档位不再与"跨到哪一级"一一对应（同一个档在 3 kly 与 300 kly
     * 的航段上都可能出现），改由 [ThrottleTier.crossingKind] 按速度量级反推：
     * 慢档只敢说"还在行星系这一层"，中档说"跨星系"，快档说"跨团"。
     *
     * 反推错一侧的代价不对称：说得太细（把团说成行星系）会让玩家退出跃迁后
     * 空间位置缺层级、窗外生成不了目标；说得太粗只是多留一层上下文。
     *
     * @param tier 退出时的档位
     */
    private fun crossingLevelOf(tier: ThrottleTier): WarpTargetKind = tier.crossingKind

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
        // 半路跳出跃迁**不解除锁定**（2026-11-15 决定）：解除只有手动解除 / 抵达 / 错过三条路。
        // 窗口内拉杆算"提前抵达"，那一支走 arriveAtTarget，锁定由它自己清。
        val retainLock = phaseBeforeAbort == WarpPhase.TRANSIT && !captureOnExit
        if (!warp.abort(retainTarget = retainLock)) return false
        lastWarpEvent = WarpEvent.ABORTED
        // 退出跃迁之后"补更大一级结构"的上下文作废：下一次入档要从玩家锁的目标重新开始
        overshotTargetKind = null
        predictedLanding = null
        mutableState.value =
            when {
                captureOnExit -> arriveAtTarget(current, targetBeforeAbort)
                phaseBeforeAbort == WarpPhase.TRANSIT ->
                    // 取消时记的是**原本要跳向谁**（越过之后它已经在身后了）
                    exitWarpToVoid(current, targetBeforeAbort, retainLock)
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
        lockedLanding = null
        predictedLanding = null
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
     * 取走自上次调用以来发生的全部**航点**抵达，并清空内部队列。
     *
     * 组合根拿到它要做两件事：① 把窗外的天换成"这个星系内部"的天球
     * （`applySkyProfileOf` 已经按 [location] 做了）；② 把"降档转向了谁"写进日志。
     * **不要**去装天体层 —— 航点没有落点，装上去等于告诉玩家"到站了"。
     *
     * @return 这一帧内的航点记录；没有则返回空列表
     */
    fun drainWaypoints(): List<WaypointRecord> {
        if (pendingWaypoints.isEmpty()) return emptyList()
        val drained = pendingWaypoints.toList()
        pendingWaypoints.clear()
        return drained
    }

    /**
     * 取走自上次调用以来发生的全部**飞越**，并清空内部队列。
     *
     * 组合根拿到它只做两件事：写一行 `WARP-ARRIVE: 飞越 … 未换天` 的日志、
     * **不要**动窗外（飞越不换层级、不换天球）。
     *
     * @return 这一帧内的飞越记录；没有则返回空列表
     */
    fun drainPassedBy(): List<PassedByRecord> {
        if (pendingPassedBy.isEmpty()) return emptyList()
        val drained = pendingPassedBy.toList()
        pendingPassedBy.clear()
        return drained
    }

    /** 最近一次分级下潜的判定（HUD / 日志用）；没抵达过航点时是 `null`。 */
    fun lastDescentPlanValue(): WarpDescent.DescentPlan? = lastDescentPlan
    /**
     * 直接设置**天球**姿态（推杆复位 / 调试 / 跃迁对准用）。速度与位置不变。
     *
     * 语义是 `A`（船体 → 天球），实现走 [FlightState.withShipAttitude]：
     * 只有 `R` 变、`Δ`（模型在房间里的姿态）不变 —— 这是 [FlightState.skyRotation] 的
     * 唯一写入路径（ADR-0015 §2.2）。抓握标定请用 [setModelAttitude]。
     *
     * @param attitude 目标姿态 `A`，内部会归一化
     * @param frame 姿态口径（[AttitudeFrame]）。贴地带写入"天体固定系姿态"（`leveledShipAttitude` /
     *   `levelShipTowardLocalHorizon` / `surface attitude`）时传 [AttitudeFrame.BODY]，
     *   其余（跃迁对准 / 转向 / 复位 / 存档恢复）保持默认 [AttitudeFrame.SKY]。
     */
    fun resetShipAttitude(attitude: FlightQuat, frame: AttitudeFrame = AttitudeFrame.SKY) {
        mutableState.value = mutableState.value.withShipAttitude(attitude, frame)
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
         * 跃迁途中，推力杆按在降档区**每降一档要按多久**（秒）。
         *
         * 负责人 2026-11-16 原话：「跃迁途中拉杆降档，每 2 秒降低 1 档，直到退出跃迁」。
         *
         * 为什么不是 0（旧行为是当帧退出）：档位差 25–700 倍，一帧到底玩家只看到
         * "白光一闪、目标没了"。2 s 比超巡档的 1 s 慢，是因为跃迁档每一档都是一次
         * 数量级变化，需要让"又慢了一档"看得出来。
         */
        const val WARP_DOWNSHIFT_STEP_SECONDS = 2f

        /**
         * 按住计时的容差（秒）：浮点累加 5 × (1/60f) 可能得到 0.08332，
         * 差这一丁点就要多等一帧，读起来像"按住了没反应"。与 `TierController` 同取值。
         */
        const val HOLD_TIME_EPSILON_SECONDS = 1e-3f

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
