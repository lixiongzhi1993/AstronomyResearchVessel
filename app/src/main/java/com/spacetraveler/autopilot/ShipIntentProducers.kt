package com.spacetraveler.autopilot

/**
 * 一帧的**操纵意图**，口径与 [ShipManeuverControl] 完全一致：
 * 杆位，不是角度、不是位移。
 *
 * ## 为什么单独一个数据类
 *
 * 生产者（虚拟操纵杆 / 手柄重映射 / 演示脚本）只认识"我这一帧把杆推到了哪"，
 * 不认识飞控。把它们统一成一份不可变意图之后，[ShipManeuverMixer] 才能比较优先级、
 * 才能在松手时发回中，而不必知道每个生产者的内部状态。
 *
 * ## 单位与取值
 *
 * - [yaw] 偏航 `-1..1`（+1 = 右转）
 * - [pitch] 俯仰 `-1..1`（+1 = 抬头）
 * - [roll] 翻滚 `-1..1`（+1 = 右翻滚）
 * - [thrustLever] 推力杆 `0..1`；`null` = **本帧不管杆位**（例如虚拟摇杆只接管姿态）
 *
 * 越界值由混音器夹紧后发出，生产者不需要自己保证范围。
 *
 * @param yaw 偏航杆位
 * @param pitch 俯仰杆位
 * @param roll 翻滚杆位
 * @param thrustLever 推力杆位置；`null` = 不改杆位
 */
data class ShipManeuverIntent(
    val yaw: Float = 0f,
    val pitch: Float = 0f,
    val roll: Float = 0f,
    val thrustLever: Float? = null,
) {

    /**
     * 夹到契约允许的范围。
     *
     * 夹紧放在这里而不是生产者里：生产者常常是"物理器件读数 / 触摸归一化"，
     * 各家都会漏边界；一个人漏，混音器就把它整体夹住。
     */
    fun clamped(): ShipManeuverIntent =
        ShipManeuverIntent(
            yaw = yaw.coerceIn(-1f, 1f),
            pitch = pitch.coerceIn(-1f, 1f),
            roll = roll.coerceIn(-1f, 1f),
            thrustLever = thrustLever?.coerceIn(0f, 1f),
        )
}

/**
 * 任何"操作意图生产者"的身份。
 *
 * ## 优先级
 *
 * 数字越大越优先；**同优先级后注册者优先**。这条顺序是有用的：
 * 虚拟操纵杆（玩家）应当能盖过演示脚本，而演示脚本又盖过自动驾驶的默认值 ——
 * 把顺序交给注册顺序 + 优先级，比在混音器里写一串 `if (isVirtualStick)` 干净。
 *
 * @property producerId 注册表里的键，也是日志里"这一帧谁在操纵"的唯一标识；
 *   必须唯一，重复注册会抛 [IllegalArgumentException]
 * @property priority 优先级（大者优先）；必须非负，负值会让注册序号盖过优先级
 */
interface ShipIntentProducer {

    /** 注册表键 / 日志标识，必须唯一。 */
    val producerId: String

    /** 优先级，大者优先；必须非负；默认 0。 */
    val priority: Int get() = 0
}

/**
 * **每帧被采集一次**的操纵生产者。
 *
 * 与事件式入口（`debug stick yaw 0.4` 之类的"按住不放"）不同：这里表达的是
 * "我这一帧握着杆"，所以返回 `null` 表示松手，而不是回中 —— 回中由混音器统一发，
 * 免得每个生产者各写一份"松手要置零"的逻辑。
 */
interface ShipManeuverProducer : ShipIntentProducer {

    /**
     * 采集本帧的操纵意图。
     *
     * 实现**不允许**在这里做重活（读磁盘、等网络、阻塞）：它跑在每帧的驱动链上。
     *
     * @return 本帧的意图；`null` = 本帧不接管（松手 / 未握杆）
     */
    fun pollManeuver(): ShipManeuverIntent?
}

/** [ShipManeuverMixer.applyFrame] 的一帧结论，用于日志与测试断言"这帧到底是谁在操纵"。 */
enum class ManeuverFrameOutcome {

    /** 没有任何生产者认领，本帧一个字节都没写给下沉（玩家自己那条链路不受影响）。 */
    IDLE,

    /** 某个生产者的意图已交给 [ShipManeuverControl]。 */
    DISPATCHED,

    /** 上一个认领者松手了，本帧发了一次回中，避免船一直转。 */
    RELEASED,

    /** 下沉拒绝（停靠闸 / 没有飞行会话），本帧不算认领。 */
    REJECTED,
}

/**
 * 一帧混音结果。
 *
 * @property outcome 本帧结论
 * @property producerId 认领 / 松手 / 被拒的生产者；[ManeuverFrameOutcome.IDLE] 时为 `null`
 */
data class ManeuverFrameResult(
    val outcome: ManeuverFrameOutcome,
    val producerId: String? = null,
)

/**
 * **操纵意图混音器**：把多个 [ShipManeuverProducer] 合成一帧杆位，交给 [ShipManeuverControl]。
 *
 * ## 它解决什么
 *
 * 现在的产品路径里，玩家轮盘与自动驾驶转向各自直接 `setAxis`，谁后写谁生效 ——
 * 两个来源同时存在时"谁在开船"是时间顺序的偶然产物。混音器把它变成显式规则：
 * 每帧只有**一个**生产者生效（优先级决定），松手发一次回中，停靠态由契约层拒绝。
 *
 * ## 三条语义（都是可测的纯逻辑）
 *
 * 1. **不叠加**：杆位相加会越过 `1` 且两个方向互相抵消，语义不成立；只取优先级最高的一个。
 * 2. **松手只发一帧回中**：认领者返回 `null` 时发 `(0,0,0)`，且**不动推力杆** ——
 *    杆位是"保持"量，松手的手柄不该把速度拉回去。
 * 3. **被拒不锁存**：停靠闸拒绝时本帧不认领，下一帧继续问（闸放开后立刻能开船）。
 *
 * ## 边界
 *
 * 混音器**不**知道船位、档位、阶段，也不写任何状态；它只读生产者、写契约。
 * 因此它可以在 JVM 里用一个记录用的假 [ShipManeuverControl] 完整测完。
 *
 * @param control 下沉（通常是 `DockedShipOperations` 套着的 `ShipOperations`）
 */
class ShipManeuverMixer(private val control: ShipManeuverControl) {

    /** 注册表：键 = [ShipIntentProducer.producerId]；插入顺序参与"同优先级后注册者优先"。 */
    private val producers = LinkedHashMap<String, ShipManeuverProducer>()

    /** 上一帧真正认领的生产者；用来决定"这一帧要不要发回中"。 */
    private var claimingProducerId: String? = null

    /**
     * 注册一个生产者。
     *
     * @throws IllegalArgumentException `producerId` 已被占用（同一个键注册两次会让注销语义含糊）
     */
    fun register(producer: ShipManeuverProducer) {
        require(!producers.containsKey(producer.producerId)) {
            "生产者 ${producer.producerId} 已注册；先 unregister 再注册"
        }
        require(producer.priority >= 0) {
            "优先级必须非负（负数会让注册序号盖过优先级）：${producer.producerId}=${producer.priority}"
        }
        producers[producer.producerId] = producer
    }

    /**
     * 注销一个生产者；正在认领的话，下一帧会发回中。
     *
     * @return 是否真的移除了（没注册过为 `false`）
     */
    fun unregister(producerId: String): Boolean {
        // 认领记录保留不动：下一帧没有别的生产者接手时会走"松手"分支补一次回中，
        // 否则船会一直按上一帧的杆位转（表里已经没人能松手了）。
        return producers.remove(producerId) != null
    }

    /** 已注册的生产者 id（插入顺序）。供日志与测试用。 */
    fun producerIds(): List<String> = producers.keys.toList()

    /** 是否有生产者正在认领。 */
    fun isClaiming(): Boolean = claimingProducerId != null

    /** 认领者的 id；没有为 `null`。 */
    fun claimingProducer(): String? = claimingProducerId

    /**
     * 采集并下发一帧。
     *
     * 每个生产者**每帧只 poll 一次**（有副作用的实现可能计数，poll 两次会改变行为）。
     *
     * @return 本帧结论（谁在操纵 / 松手 / 被拒 / 空闲）
     */
    fun applyFrame(): ManeuverFrameResult {
        val winner = pickWinner() ?: return releaseFrame()
        val (producer, intent) = winner
        val clamped = intent.clamped()
        if (!control.requestAttitude(clamped.yaw, clamped.pitch, clamped.roll)) {
            // 姿态被拒 = 本帧整条命令没生效（停靠闸拒绝时杆位同样会被拒），不认领。
            claimingProducerId = null
            return ManeuverFrameResult(ManeuverFrameOutcome.REJECTED, producer.producerId)
        }
        val lever = clamped.thrustLever
        if (lever != null && !control.requestThrustLever(lever)) {
            claimingProducerId = null
            return ManeuverFrameResult(ManeuverFrameOutcome.REJECTED, producer.producerId)
        }
        claimingProducerId = producer.producerId
        return ManeuverFrameResult(ManeuverFrameOutcome.DISPATCHED, producer.producerId)
    }

    /**
     * 选出本帧生效的生产者。
     *
     * 规则：优先级大者胜；同优先级时**后注册者**胜（见 [ShipIntentProducer]）。
     * 用 `>=` 而不是 `>` 就是"后注册者胜"的实现方式；每个生产者只 poll 一次。
     */
    private fun pickWinner(): Pair<ShipManeuverProducer, ShipManeuverIntent>? {
        var best: Pair<ShipManeuverProducer, ShipManeuverIntent>? = null
        var bestRank = Int.MIN_VALUE
        for ((index, producer) in producers.values.withIndex()) {
            val intent = producer.pollManeuver() ?: continue
            val rank = producer.priority * REGISTRATION_ORDER_WEIGHT + index
            if (rank >= bestRank) {
                bestRank = rank
                best = producer to intent
            }
        }
        return best
    }

    /** 没有任何生产者认领时：如果上一帧有人认领，补一帧回中。 */
    private fun releaseFrame(): ManeuverFrameResult {
        val previous = claimingProducerId ?: return ManeuverFrameResult(ManeuverFrameOutcome.IDLE)
        claimingProducerId = null
        val accepted = control.requestAttitude(0f, 0f, 0f)
        return ManeuverFrameResult(
            if (accepted) ManeuverFrameOutcome.RELEASED else ManeuverFrameOutcome.REJECTED,
            previous,
        )
    }

    /**
     * 优先级与注册序号的合成权重。
     *
     * 取 1 000：注册表里同时存在的操纵生产者是"个位数"，远小于 1 000；
     * 而优先级本身也是小整数。这样 `priority * 1000 + index` 不会让序号盖过优先级。
     */
    private companion object {
        const val REGISTRATION_ORDER_WEIGHT = 1_000
    }
}
