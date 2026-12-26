package com.spacetraveler.frame

/**
 * 「后台数据回来了，还算不算数」的**唯一裁决处**（帧数据契约的最小实现）。
 *
 * ## 解决什么问题
 *
 * 后台线程算好的东西（天图、贴图、网格）回来时，帧循环已经可能换过场景 / 天体 / 星系，
 * 甚至已经改成了别的取景。直接采纳 = 把**别处的数据画到眼前的画面上**（原则 2 的硬受伤：
 * 窗外出现上一颗星系的天、贴图槽里躺着另一个天体的地表）。
 *
 * 所以每一张在途结果都要带两样东西才有资格被采纳：
 *
 * | 判据 | 含义 | 失效时 |
 * | --- | --- | --- |
 * | **代际**（[epoch]） | 换场景 / 换天体 / 换星系 / 拆舞台 | 旧代际的结果一律丢弃（调用方负责 `close()`） |
 * | **想要的键**（[want]） | 现在真正想显示的是哪一张 | 键不符也不采纳，但**允许**下一帧重新提交 |
 *
 * ## 单飞（同时只允许一张在飞）
 *
 * [begin] 在已有在途时返回 `null`。理由与 `StarMapBuildTicket` 相同：
 * 同一条链路重复提交会让 worker 白算，而结果只能留下一张。
 *
 * ## 线程约束
 *
 * **只在主线程使用**（提交、裁决、作废都在帧循环或主线程回调里）。
 * 后台线程只携带 [begin] 返回的**票据值**（`Long`），不碰本类的字段；
 * 结果回到主线程后才调 [finish]。所以这里不加锁 —— 加锁会让每帧一次的提交变成争用点，
 * 而这条路径本来就没有第二个写者。
 *
 * ## 与 [FrameScheduler] 的关系
 *
 * 调度器回答「现在该不该开工」，本类回答「开完工的东西还能不能用」。
 * 两者串起来才是完整的「不卡当前帧」：不该开工就不开工；开了工回来发现过时也绝不画。
 */
class FrameDataGate {

    /** 当前代际（只增）。换场景 / 换天体时 [invalidate] 推进它。 */
    private var epochCounter: Long = 0L

    /** 现在想要的那张的键；`null` = 还没声明想要什么（此时 [finish] 一律不采纳）。 */
    private var wantedKey: String? = null

    /** 正在后台生产的那张的键；`null` = 没有在途。 */
    private var inFlightKey: String? = null

    /** 代际（读给调试日志用）。 */
    val epoch: Long get() = epochCounter

    /** 现在想要的键（只读）。 */
    val wanted: String? get() = wantedKey

    /** 在途的键（`null` = 空闲）。 */
    val inFlight: String? get() = inFlightKey

    /** 是否有在途（高频读；调用方据此跳过提交）。 */
    val isInFlight: Boolean get() = inFlightKey != null

    /**
     * 作废一切：代际 +1，想要的键清空，在途标记清掉。
     *
     * 调用方**必须**自己负责关掉手上已有的资源（本类不持有资源，也不知道怎么关）。
     * 已经飞出去的那张回来后 [finish] 会返回 `false`，由调用方 `close()`。
     *
     * @return 新的代际（调用方可以把它当"这一代"的标记打日志）
     */
    fun invalidate(): Long {
        epochCounter++
        wantedKey = null
        inFlightKey = null
        return epochCounter
    }

    /**
     * 声明现在想要哪一张。
     *
     * 每帧都可调（纯赋值）。键与上次相同不会产生任何副作用。
     *
     * @param key 键（天图订单键 / 贴图内容签名）
     */
    fun want(key: String) {
        wantedKey = key
    }

    /**
     * 申请一次后台生产（**单飞**）。
     *
     * @param key 本次要生产的键
     * @return 代际票据（结果回来时原样交给 [finish]）；已有在途时返回 `null` = 这一帧不提交
     */
    fun begin(key: String): Long? {
        if (inFlightKey != null) return null
        inFlightKey = key
        return epochCounter
    }

    /**
     * 裁决一张回来的结果。
     *
     * `true` 的前提是**两条同时成立**：票据还是当前代际、产出的键等于现在想要的键。
     * 只要票据代际还对，无论采纳与否都会清掉在途标记 —— 否则"想要的键变了"会把这条链路
     * 永久堵死（新键永远提交不上去）。
     *
     * @param ticket [begin] 返回的票据
     * @param producedKey 结果实际对应的键
     * @return true = 采纳（调用方负责把它画出来）；false = 丢弃（调用方负责 `close()` 资源）
     */
    fun finish(ticket: Long, producedKey: String): Boolean {
        if (ticket != epochCounter) return false
        inFlightKey = null
        return producedKey == wantedKey
    }

    /**
     * 生产失败：清掉在途但**不推进**代际，让下一帧能重试。
     *
     * 与 [finish] 分开是为了让"失败"在调用点一眼可辨 —— 混用会让下一次重试的判据
     * 与"结果过期"的判据搅在一起。
     *
     * @param ticket [begin] 返回的票据
     */
    fun abandon(ticket: Long) {
        if (ticket == epochCounter) inFlightKey = null
    }

    /** 签名和资源所有权一起交接。过期或材质拒绝绑定时，仅退役候选，下一帧可重试。 */
    internal inline fun publish(
        ticket: Long,
        key: String,
        bind: () -> Boolean,
        discard: () -> Unit,
        commit: () -> Unit,
    ) {
        if (finish(ticket, key) && bind()) commit() else discard()
    }

    /** 一行读数（`perf` / 调试日志用）。 */
    fun describe(): String =
        "代际=$epochCounter 想要=${wantedKey ?: "-"} 在途=${inFlightKey ?: "-"}"
}
