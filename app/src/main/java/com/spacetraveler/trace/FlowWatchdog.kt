package com.spacetraveler.trace

/**
 * **全流程卡滞看门狗**：某一段阶段停留超过该段的正常上限时，报告一次。
 *
 * ## 为什么需要它
 *
 * 「跃迁 → 抵达 → 降落 → 起飞跑不通」在日志里的样子通常不是一行报错，而是
 * **某一段再也不往下走**：扫描段一直找不到落点、起飞被地板按回、抵达扑面停在 100%、
 * 充能结束却没入档。人盯着日志很难判断"是慢，还是死了"；脚本也只能看到"后面的阶段没出现"。
 *
 * 本类给出一个可判定的答案：每一段有一个**正常上限**（见 [DEFAULT_LIMITS]），
 * 超过就报 [Stall]，由组合根写成 `FLOW stage=… step=STALL`。
 *
 * ## 计时口径：按**动作令牌**计时，不是按整段
 *
 * 2026-11-26 的实跑回填（`docs/design/log-probe-system.md` §7.1）暴露了两个真实问题：
 *
 * | 现象 | 原因 |
 * | --- | --- |
 * | `WARP_WINDOW` 每次都报 `STALL`（`dwell=15 s last_step=WAIT_MATCH`） | 这一段包含 `WAIT_LOAD` / `WAIT_MATCH`——**等目标天体预加载 73 s、等剩余航程对上 80.6 s**——把"整段"当预算，合法等待必然超 |
 * | `ARRIVAL_APPROACH` 每次都报 `STALL` | 该段 `END` 之后**本来就没有自动阶段**（等玩家操作），整段停留继续累加 |
 *
 * 所以计时单位是「当前这个动作令牌已经持续多久」：
 *
 * - **令牌变化**（`WAIT_LOAD → WAIT_MATCH → OPEN → TICK`）重置计时 —— 那是真实推进，
 *   前一步慢不该算到后一步头上；
 * - **同一令牌重复**（窗口每秒一个 `TICK`）**不**重置 —— 否则窗口永远不会被判成卡住；
 * - **无界令牌**（[UNMONITORED_STEPS]）不判卡滞 —— 两类：`END`（终态，之后没有自动阶段）
 *   与 `WAIT_LOAD` / `WAIT_MATCH`（跟的是预加载与**剩余航程**，量级和 `WARP_TRANSIT`
 *   一样无界；实测 73 s / 80.6 s，给任何有限上限都是误报）。
 *
 * 代价（有意接受）：一段里两种令牌来回交替时会一直重置、永远不报。本项目的 15 段
 * 没有任何一段是设计上交替的，而且"交替"本身在日志里就是**有活动**的证据 ——
 * 看门狗的职责是抓**沉默**，不是抓"慢"。
 *
 * ## 边界
 *
 * - **只观察，不干预**：不改飞控、不改判定、不取消任何流程。
 * - 每一段阶段进入后**最多报一次**（[reported]），避免 30 s 后每帧刷一行。
 * - 长时间合法的阶段（跃迁途中可长达一小时、停靠、交回飞行）**不在默认表里**。
 *
 * ## 线程
 *
 * 非线程安全，由组合根在帧线程独占调用（与 [FlightTrace] 的探针同一个线程）。
 */
class FlowWatchdog(
    /** 阶段 → 该段允许的最长停留秒数；不在表里的阶段不监控。 */
    private val limits: Map<FlowStage, Double> = DEFAULT_LIMITS,
    /** 不判卡滞的动作令牌（无界等待与终态），见 [UNMONITORED_STEPS]。 */
    private val unmonitoredSteps: Set<String> = UNMONITORED_STEPS,
) {

    /**
     * 一次卡滞报告。
     *
     * @param stage 卡住的阶段
     * @param step 卡住时正在重复的动作令牌
     * @param dwellSeconds **该动作令牌**已持续的秒数（不是整段停留）
     * @param limitSeconds 该段的正常上限（写进日志，便于判断"超了多少"）
     */
    data class Stall(
        val stage: FlowStage,
        val step: String,
        val dwellSeconds: Double,
        val limitSeconds: Double,
    )

    /** 当前所处阶段；`null` = 还没收到任何阶段事件。 */
    var stage: FlowStage? = null
        private set

    /** 当前阶段里最后一次看到的动作令牌。 */
    var step: String = ""
        private set

    /** 当前**动作令牌**的起始时刻（秒）；换段或令牌变化时改写。 */
    private var stepStartedAtSeconds: Double = 0.0

    /** 当前阶段是否已经报过卡滞（每次进入只报一次）。 */
    private var reported: Boolean = false

    /**
     * 登记一次阶段事件。
     *
     * @param stage 阶段
     * @param step 动作令牌（`ENTER` / `TICK` / `END` …）
     * @param nowSeconds 当前时刻（秒，任意单调时基）
     */
    fun note(stage: FlowStage, step: String, nowSeconds: Double) {
        if (this.stage != stage) {
            this.stage = stage
            this.step = step
            stepStartedAtSeconds = nowSeconds
            reported = false
            return
        }
        // 同一段内只有**令牌变化**才算推进：`TICK` 每秒重复不能重置，
        // 否则窗口永远停在"刚开始"，真卡死也报不出来（旧行为，必须保留）。
        if (this.step != step) {
            this.step = step
            stepStartedAtSeconds = nowSeconds
        }
    }

    /**
     * 推进一次判定。
     *
     * @return 本次应当报告卡滞时返回 [Stall]（同一段只返回一次）；否则 `null`
     */
    fun tick(nowSeconds: Double): Stall? {
        if (reported) return null
        val current = stage ?: return null
        // 无界令牌（终态 / 等预加载 / 等剩余航程）之后没有该收敛的东西：
        // 继续计时只会把"还在飞"报成卡死（2026-11-26 实测：`WAIT_MATCH` 80.6 s）
        if (step in unmonitoredSteps) return null
        val limit = limits[current] ?: return null
        if (!nowSeconds.isFinite()) return null
        val dwell = nowSeconds - stepStartedAtSeconds
        if (!dwell.isFinite() || dwell < limit) return null
        reported = true
        return Stall(current, step, dwell, limit)
    }

    /** 忘掉当前阶段（换天体 / 清空流程 / 重新开始取证时调用）。 */
    fun reset() {
        stage = null
        step = ""
        stepStartedAtSeconds = 0.0
        reported = false
    }

    companion object {

        /**
         * 默认上限（秒）。数值取"正常用时的 2–10 倍"，只抓**数量级**上的卡死：
         *
         * | 阶段 | 正常用时 | 上限 | 理由 |
         * | --- | --- | --- | --- |
         * | `WARP_ALIGN` | 0.6 s | 3 s | 5 倍；再久说明姿态对准没收敛 |
         * | `WARP_CHARGE` | 3 s | 6 s | 2 倍；充能计时器卡住会超过它 |
         * | `WARP_WINDOW` | 窗口 10 s；**冻结等预加载实测 76 s** | 120 s | 1.6 倍（KB C86）；`WAIT_LOAD` / `WAIT_MATCH` 本身不监控 |
         * | `ARRIVAL_BODIES` | 首帧 0.8–2 s，**冷启预加载实测 73 s** | 45 s | 含后台预加载与首帧装配；冷启那一趟会报一次，读法是"之后有没有越过"（KB C86） |
         * | `ARRIVAL_APPROACH` | 5 s | 15 s | 3 倍；观测距收缩是纯插值（`END` 之后不监控） |
         * | `SURFACE_APPROACH` | 数十秒 | 180 s | 从任意高度降到 200 m；再久多半是横向残差没收敛 |
         * | `SURFACE_LEVEL` | 0.5 s | 15 s | 30 倍；摆平只需 0.5 s 保持 |
         * | `SURFACE_SCAN` | 0–60 s | 75 s | 产品超时 60 s + 余量 |
         * | `SURFACE_DESCENT` | 约 20 s | 180 s | 9 倍；限速律收尾不该拖到 3 分钟 |
         * | `TAKEOFF` | 约 20 s | 60 s | 3 倍 |
         *
         * **不监控**：`WARP_LOCK`（等玩家操作）、`WARP_TRANSIT`（低档跃迁合法可长达一小时）、
         * `DOCKED`（等玩家按起飞）、`FLIGHT_RESUME`（终态）。
         */
        val DEFAULT_LIMITS: Map<FlowStage, Double> =
            mapOf(
                FlowStage.WARP_ALIGN to 3.0,
                FlowStage.WARP_CHARGE to 6.0,
                FlowStage.WARP_WINDOW to 120.0,
                FlowStage.ARRIVAL_BODIES to 45.0,
                FlowStage.ARRIVAL_APPROACH to 15.0,
                FlowStage.SURFACE_APPROACH to 180.0,
                FlowStage.SURFACE_LEVEL to 15.0,
                FlowStage.SURFACE_SCAN to 75.0,
                FlowStage.SURFACE_DESCENT to 180.0,
                FlowStage.TAKEOFF to 60.0,
            )

        /**
         * 不判卡滞的动作令牌。两类，各有依据：
         *
         * | 令牌 | 为什么没有上限 |
         * | --- | --- |
         * | `END` | 终态：`ARRIVAL_APPROACH` 的 `END` 之后**本来就没有自动阶段**，玩家不动就一直停在这段（实测每次必误报一次） |
         * | `WAIT_LOAD` | 等目标天体预加载，冷启实测 **73 s**（KB C86）；量级与 `WARP_TRANSIT` 同类，不设上限 |
         * | `WAIT_MATCH` | 等速度与距离匹配 = **跟的是剩余航程**，2026-11-26 实测一趟星系际跃迁里 **80.6 s**；给 60 s 上限当场误报 |
         *
         * 这三步之后仍然有可判的输出：窗口打开后每秒一行 `TICK`（人眼看得见"在走"），
         * 窗口冻结的兜底是 [DEFAULT_LIMITS] 里 `WARP_WINDOW` 的 120 s。
         */
        val UNMONITORED_STEPS: Set<String> = setOf("END", "WAIT_LOAD", "WAIT_MATCH")
    }
}
