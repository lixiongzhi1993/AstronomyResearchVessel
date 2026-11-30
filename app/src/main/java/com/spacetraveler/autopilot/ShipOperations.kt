package com.spacetraveler.autopilot

import com.spacetraveler.drive.ThrottleTier

/**
 * 航线要去的**一个点**（只描述"去哪"，不含任何动作与渲染概念）。
 *
 * 与 [RouteTarget] 的区别：本类没有 `动作`（降落 / 路过），因为"怎么去"是导航意图的事，
 * "到了做不做降落"是航线阶段机的事。拆开之后 [ShipNavigationControl] 的消费者不需要认识航线。
 *
 * 坐标口径与 [RouteTarget] 相同（天体固定系）：纬度北正 `[-90, 90]`，经度东经为正 `[0, 360)`。
 *
 * @param bodyLabel 天体标签（识别天体的钥匙，与 `PortholeSpace` 的 bodyLabel 同口径）
 * @param latitudeDegrees 纬度（度，北正）
 * @param longitudeDegrees 经度（度，东经为正）
 */
data class ShipWaypoint(
    val bodyLabel: String,
    val latitudeDegrees: Double = 0.0,
    val longitudeDegrees: Double = 0.0,
    /**
     * 到达距离（以天体半径为单位）；`0` = 产品默认的接近壳（半角 72.5°）。
     *
     * 存在的理由：`FLYBY`（飞越 / 观察）航点要求"到附近但不进接近壳"。
     * 接近壳只有 `1.049 R`，土星的光环外缘到 `2.27 R` —— 用默认壳距飞越等于
     * 从**光环内部**穿过去，既穿模也看不出环形。飞越的观测距离由调用方给定，
     * 导航消费者只负责"按这个距离把船送过去"。
     */
    val standoffMultiple: Double = 0.0,
)

/**
 * **一帧的只读遥测**：航线执行器能看到的全部世界状态。
 *
 * 为什么单独一个类型、而不是让执行器直接读 `FlightSession` / `LandingSite`：
 * 前者的字段会随渲染与界面需要膨胀，后者的判定要采 37 个点。
 * 把"航线需要知道的"收成一份不可变快照之后，执行器可以在 JVM 里用假实现跑完整条航线。
 *
 * ## 谁写、谁读
 *
 * - **写**：组合根每帧采集一次（唯一写者），经 [ShipTelemetryReader] 交给航线执行器。
 * - **读**：`autopilot` 的阶段机与日志。
 *
 * ## 单位与"未知"
 *
 * 所有"可能没有"的量用 [Double.NaN] / `null` 表示，**不要**用 0 表示未知：
 * 0 在高度与命中判定上都是合法值，混用会把"没有地形"读成"贴着接触面"。
 *
 * @param surfacePhase 地表接近阶段（`IDLE` = 没有在接近）
 * @param docked 是否已经停在 5 m（输入闸的判据）
 * @param altitudeM 船正下方到接触面的高度（米）；`NaN` = 下方没有可降落的解析地形
 * @param siteBodyLabel 当前落点判定对应的天体标签；`null` = 本帧没有落点判定
 * @param siteReady 脚下足迹是不是 `READY`（可降落）
 * @param tier 当前档位（只读；换档必须走 [ShipTierControl]）
 * @param arrivedBodyLabel 导航消费者报"已到该天体上空"的天体标签；`null` = 没有到达报告。
 *   与 [siteBodyLabel] 分开：后者只说明"脚下有地形可评估"，远在 0.5 AU 时也可能成立；
 *   本字段只在**真的进入该天体的接近壳**（被逼出超巡）时由导航消费者写一次（A2）
 * @param targetDistanceAu 船到当前航点天体**球心**的距离（AU）；`NaN` = 当前没有导航目标
 *   或本帧拿不到几何。它是航线执行器判断"控制器还在进展"的唯一依据（A2）：
 *   固定总时长会在远处航点上误判（接近走廊把闭合速度压到 `距离 ÷ 10 s`，
 *   2 AU 的航点光指数逼近段就要 130 s 以上），所以超时要看"距离有没有真的在缩"。
 * @param alignErrorM 地表接近时船到**请求落点**的大圆距离（米）；`NaN` = 没有落点请求
 *   （手动降落 / 调试摆位）或本帧拿不到读数。与 [targetDistanceAu] 同一个用途：
 *   下降段的超时也按"横距有没有在缩"判进展，而不是按总时长（BUG-0197）。
 */
data class ShipTelemetry(
    val surfacePhase: SurfacePhase = SurfacePhase.IDLE,
    val docked: Boolean = false,
    val altitudeM: Double = Double.NaN,
    val siteBodyLabel: String? = null,
    val siteReady: Boolean = false,
    val tier: ThrottleTier = ThrottleTier.SUBLIGHT,
    val arrivedBodyLabel: String? = null,
    val targetDistanceAu: Double = Double.NaN,
    val alignErrorM: Double = Double.NaN,
)

/**
 * 能力一：**姿态与推力**意图。
 *
 * 参数一律是"操作台那一根杆 / 那个轮盘的位置"，不是角度、不是位移：
 * 把"意图"翻译成角速度与速度的是飞行动力学（唯一所有者），调用方不参与积分。
 * 这样同一套接口可以同时喂触摸轮盘、手柄、未来的虚拟操纵杆与自动驾驶。
 */
interface ShipManeuverControl {

    /**
     * 请求本帧的转动意图。
     *
     * @param yaw 偏航，`-1..1`（+1 = 右转）
     * @param pitch 俯仰，`-1..1`（+1 = 抬头）
     * @param roll 翻滚，`-1..1`（+1 = 右翻滚）
     * @return 是否受理（停靠态应返回 `false`，见 [DockedInputGate.allowsAttitudeChange]）
     */
    fun requestAttitude(yaw: Float, pitch: Float, roll: Float): Boolean

    /**
     * 请求推力杆位置（`0..1`，四段分区的含义见 `ThrottleLever`）。
     *
     * 不提供"目标速度"接口：档位 + 杆位才是产品定义的速度表达，
     * 直接写目标速度会绕过档位状态机（例如跳过低速档直接给超巡速度）。
     *
     * @param position 杆位 `0..1`；超出由实现夹紧
     * @return 是否受理
     */
    fun requestThrustLever(position: Float): Boolean
}

/** 能力二：**档位请求**（升 / 降档）。档位状态机仍归 `flight`，这里只表达意图。 */
interface ShipTierControl {

    /**
     * 请求切到某一档。
     *
     * `false` 表示飞控拒绝（例如停靠中、或该档需要目标而当前没有目标）——
     * 调用方**不允许**把这当成成功继续往下走。
     *
     * @param tier 目标档位
     * @return 是否受理
     */
    fun requestTier(tier: ThrottleTier): Boolean
}

/**
 * 能力三：**导航**意图（去哪、取消去哪）。
 *
 * 注意这里没有 `setPosition` / `setAltitude` / `teleport`：
 * 位置只能由飞控按限速与判定逐帧推进产生，见 `first-principles.mdc` §四。
 */
interface ShipNavigationControl {

    /**
     * 请求把船开到某个航点附近。
     *
     * "附近"的判据由消费者定（A2 起是锁定目标 → 档位 → 接近走廊 → 视界）；
     * 本接口只表达"我要去这里"，不承诺何时到、也不允许跳变。
     *
     * @param waypoint 目标点（天体 + 经纬度）
     * @return 是否受理；`false` 时航线应把它当成"不可达"并记录原因
     */
    fun requestWaypointApproach(waypoint: ShipWaypoint): Boolean

    /**
     * 取消当前的接近请求（玩家接管 / 航线停止）。
     *
     * @return 是否受理
     */
    fun cancelWaypointApproach(): Boolean
}

/**
 * 产品拒绝"开始地表接近"的**具体原因**（人读），由组合根翻译成一句人话。
 *
 * 为什么要一个独立枚举而不是布尔：审查 #14 的记录里，拒绝原因被错记成 `SCAN_TIMEOUT`，
 * 复盘时无法区分"地形不能落"与"入口条件没满足"。原因必须从入口原样传出来。
 */
enum class LandingRejectReason(val label: String) {

    /** 还没有降落评估：高于 200 m 摆平高度，或脚下没有解析地形。 */
    NO_LANDING_READING("还没有降落评估"),

    /** 评估有，但下降目标（中心 / 地形）还没记下来：下一帧通常就有。 */
    NO_TERRAIN("脚下没有解析地形"),

    /**
     * 导航目标天体自己不可降落：气巨 / 恒星没有高度场，评估挑中了几 AU 之外的岩石天体。
     *
     * 与 [NO_TERRAIN] 的区别是"永远不会好"：下一帧重试没有意义，调用方应直接结束该航点。
     */
    TARGET_HAS_NO_TERRAIN("目标天体没有可降落的地形"),

    /** 没有飞行会话（Stage 内容还没就绪）。 */
    NO_FLIGHT_SESSION("没有飞行会话"),

    /** 已经停在 5 m：离开停靠的唯一入口是起飞。 */
    ALREADY_DOCKED("已停靠，离开停靠只有起飞"),

    /**
     * 这一类天体的登陆**尚未开放**（[com.spacetraveler.planet.LandingPermission]）。
     *
     * 与 [NO_TERRAIN] 的区别：这是**产品口径**，不是数据缺失 —— 下一帧重试也不会变，
     * 调用方应结束该航点。当前主分支只开放类地行星，其余类别由 `labs/celestial-lab`
     * 分支继续研发（见 `docs/labs/celestial-lab-branch-spec.md`）。
     */
    BODY_NOT_PERMITTED("这一类天体的登陆尚未开放"),
}

/**
 * 产品对一次「开始地表接近」请求的回答。
 *
 * 三态而不是布尔：`Retryable` 与 `Rejected` 的**后果不同**——前者应保持阶段继续等，
 * 后者应记下真实原因并放弃该航点。把两者压成一个 `false`，调用方只能靠猜或超时。
 */
sealed interface LandingAttempt {

    /** 已经受理（含"本来就在接近中"的重复请求）。 */
    data object Accepted : LandingAttempt

    /**
     * 现在不行、下一帧可能就行（评估还没刷出来 / 目标还没记下）。
     *
     * 调用方**保持阶段**并继续等，不前进也不跳过。
     */
    data class Retryable(val reason: LandingRejectReason) : LandingAttempt

    /**
     * 这一趟就是落不下去（没有会话 / 已停靠等）：调用方应记下 [reason] 并结束该航点。
     */
    data class Rejected(val reason: LandingRejectReason) : LandingAttempt
}

/** 能力四：**地表起降**意图。 */
interface ShipSurfaceControl {

    /**
     * 请求开始地表接近（四段：摆平 → 扫描 → 垂直下降 → 5 m 停靠）。
     *
     * **不要求脚下已经是 `READY`**：`SCAN` 段就是用来横向找可落点的
     * （审查 #12：改前入口要求 `canLand`，`SCAN` 永远不可达）。
     * 产品不能用"落点还没 READY"来拒绝，那只意味着这次要多扫一会儿。
     *
     * @return 受理 / 可重试 / 拒绝三态；拒绝时必须给出**具体原因**，调用方要原样记录
     */
    fun requestLanding(): LandingAttempt

    /**
     * 请求起飞（只有 `DOCKED` 才应受理）。
     *
     * @return 是否受理
     */
    fun requestTakeoff(): Boolean

    /**
     * 取消正在进行的接近（回到正常飞行）。
     *
     * @return 是否受理
     */
    fun abortLanding(): Boolean
}

/** 只读遥测的入口。与"发意图"分开，是为了让执行器可以只读、而生产者不必实现读。 */
interface ShipTelemetryReader {

    /** @return 本帧的只读快照（不可变；每帧一次，内部不要做重活） */
    fun readTelemetry(): ShipTelemetry
}

/**
 * **飞船操作接口的完整契约**：四个能力 + 只读遥测。
 *
 * 这是 `autopilot` 与飞控之间唯一的通道（ADR-0027）。任何"我想让船怎么动"的表达都必须
 * 落在这个接口上；任何绕过它的路径（直接写船位、直接改阶段内部、用 `delay` 假装到位）
 * 都属于实现缺陷，见 [`first-principles.mdc`](../../../../../../../.cursor/rules/first-principles.mdc) §四。
 *
 * ## 生产者与消费者
 *
 * | 角色 | 现在 | 将来 |
 * | --- | --- | --- |
 * | 生产者（发意图） | [RouteDirector] | 虚拟操纵杆、全息信息台、手柄重映射 |
 * | 消费者（落成动作） | 组合根的宿主实现 + [DockedShipOperations] | 不变 |
 *
 * 新增一个生产者 = 新增一个类 + 组合根一行，**不改领域层**。
 */
interface ShipOperations :
    ShipManeuverControl,
    ShipTierControl,
    ShipNavigationControl,
    ShipSurfaceControl,
    ShipTelemetryReader
