package com.spacetraveler.universe

import com.spacetraveler.math.Vec3
import com.spacetraveler.warp.LandingSite
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference

/**
 * 跃迁抵达前的**落点天体后台预加载**。
 *
 * ## 为什么不能在飞行帧里同步生成
 *
 * 旧路径在 `PortholeEditorHost.preloadArrivalBodies` 里直接
 * `ProceduralUniverse.planetarySystemOf` + `showSkyBodies`，档位刚到目标尺度时主线程卡顿。
 * 门 1（`awaitingTargetLoad`）本来就允许因加载拖长跃迁 —— 正确做法是把生成挪到后台，
 * 主线程只在 Ready 时 bind。
 *
 * ## 状态机
 *
 * `Idle` → `request` → `Loading` → `Ready` / `Failed`。
 * 同一星表基和同一进场方向只提交一次。换向后旧任务完成只写回自己的槽位。
 *
 * **Loading 有上限**：超过 [ArrivalPreloadTimeout.LIMIT_MILLIS] 一律转成 `Failed`
 * （原因写"预加载超时"），门 1 随之放行。没有这条上限时，一份卡住的任务会让
 * 门 1 永远不开 —— 飞船一直飞、倒计时一直不出现（缺口 #22）。
 *
 * ## 线程
 *
 * 生成在 [executor]；[poll] / [request] 由组合根在渲染线程调用。
 * 失败也算「处理完」：探针放行，避免永远卡在「剩余 0 s」。
 *
 * @param executor 后台生成用的线程池（进程级共享）
 * @param clockMillis 读当前毫秒的函数；测试注入假时钟以验证超时降级
 */
class ArrivalBodyPreload(
    private val executor: ExecutorService = sharedExecutor,
    private val clockMillis: () -> Long = System::currentTimeMillis,
    private val project: (PlanetarySystem, LandingSite, Double) -> List<SkyBody> = { system, landing, distance ->
        SystemSkyLayout.bodiesOf(system, landing.centerDirection, distance)
    },
) {

    /** 当前正在服务的落点系统 id；`null` = 空闲。 */
    private val activeSystemId = AtomicReference<String?>(null)

    private class Visit(val landing: LandingSite, start: Long) {
        val state = AtomicReference<State>(State.Loading(landing.system.id, start))

        fun matches(other: LandingSite) =
            landing.system.id == other.system.id && landing.system.direction == other.system.direction &&
                landing.centerDirection == other.centerDirection
    }

    /** 一个系统只保留最近一次进场的投影。 */
    private val visits = ConcurrentHashMap<String, Visit>()

    /**
     * 为某个落点发起预加载（幂等）。
     *
     * @param landing 与到站同一套 `WarpLanding.siteForArrival` 产物
     */
    fun request(landing: LandingSite) {
        val systemId = landing.system.id
        activeSystemId.set(systemId)
        if (visits[systemId]?.matches(landing) == true) return
        val visit = Visit(landing, clockMillis())
        visits[systemId] = visit
        val pending = visit.state.get()
        val direction = landing.centerDirection
        executor.execute {
            val result =
                runCatching {
                    val system =
                        ProceduralUniverse.planetarySystemOf(landing.system)
                            ?: return@runCatching State.Failed(systemId, "行星系生成失败")
                    val observerDistanceAu = SystemSkyLayout.arrivalDistanceAu(system)
                    val bodies = project(system, landing, observerDistanceAu)
                    if (bodies.isEmpty()) {
                        return@runCatching State.Failed(systemId, "无可画天体")
                    }
                    State.Ready(
                        systemId = systemId,
                        system = system,
                        bodies = bodies,
                        observerDistanceAu = observerDistanceAu,
                        centerDirection = direction,
                    )
                }.getOrElse { error ->
                    State.Failed(systemId, error.message ?: error.javaClass.simpleName)
                }
            // 若中途换了落点，旧任务结果仍写入 map，但 [stateOf] 只读 active
            visit.state.compareAndSet(pending, result)
        }
    }

    /**
     * 当前活跃落点的状态；无活跃请求时为 [State.Idle]。
     *
     * 唯一的状态出口：`Loading` 超时在这里被**提升**成 `Failed`（缺口 #22），
     * 所有探针与 bind 都走这里，避免某一条路径漏掉超时判定。
     */
    fun stateOf(): State {
        val id = activeSystemId.get() ?: return State.Idle
        val visit = visits[id] ?: return State.Idle
        return promoteIfOverdue(visit)
    }

    /**
     * 探针：门 1 是否可开。
     *
     * Ready、Failed（含超时）都返回 `true`（失败也要放行到站）；Loading / Idle 返回 `false`。
     */
    fun isReadyForGate(landing: LandingSite): Boolean {
        if (activeSystemId.get() != landing.system.id || visits[landing.system.id]?.matches(landing) != true) return false
        return when (val state = stateOf()) {
            is State.Ready -> state.systemId == landing.system.id
            is State.Failed -> state.systemId == landing.system.id
            else -> false
        }
    }

    /** 相同星系不同进场方向仍须等待当前预载结果在渲染线程完成绑定。 */
    fun isBoundForGate(landing: LandingSite, bound: State?): Boolean =
        bound != null && isReadyForGate(landing) && bound === stateOf()

    /**
     * 把已经超时的 `Loading` 转成 `Failed` 并写回状态表。
     *
     * 后台任务若稍后仍完成，会覆盖这一条（结果照常可用）；两种结果都放行门 1。
     *
     * @param state 当前状态（可能是任意一种）
     * @return 提升后的状态；未超时则原样返回
     */
    private fun promoteIfOverdue(visit: Visit): State {
        val state = visit.state.get()
        if (state !is State.Loading) return state
        val now = clockMillis()
        if (!ArrivalPreloadTimeout.overdue(state.startedAtMillis, now)) return state
        val failed =
            State.Failed(
                systemId = state.systemId,
                reason = ArrivalPreloadTimeout.reason(state.systemId, now - state.startedAtMillis),
            )
        visit.state.compareAndSet(state, failed)
        return visit.state.get()
    }

    /**
     * 取走一份 Ready 载荷供主线程 bind；非 Ready 返回 `null`。
     *
     * 不清除状态：抵达后组合根可能再读一次同一份。
     */
    fun peekReady(systemId: String): State.Ready? = visits[systemId]?.state?.get() as? State.Ready

    /** 空中退出 / 换目标时清活跃标记（缓存可留着给 LRU 式复用）。 */
    fun clearActive() {
        activeSystemId.set(null)
    }

    /** 拆舞台时关掉未完成任务的可见性（线程池进程级共享，不 shutdown）。 */
    fun reset() {
        activeSystemId.set(null)
        visits.clear()
    }

    /** 预加载状态。 */
    sealed class State {
        /** 还没有请求。 */
        data object Idle : State()

        /**
         * 后台正在生成。
         *
         * @param systemId 落点系统 id
         * @param startedAtMillis 发起时刻（毫秒），超时判据用 [ArrivalPreloadTimeout]
         */
        data class Loading(val systemId: String, val startedAtMillis: Long) : State()

        /**
         * 生成完成，可在主线程 bind。
         *
         * @param systemId 落点系统 id
         * @param system 行星系
         * @param bodies 窗外天体列表（中心在前）
         * @param observerDistanceAu 抵达距离（AU）
         * @param centerDirection 中心天体天球方向
         */
        data class Ready(
            val systemId: String,
            val system: PlanetarySystem,
            val bodies: List<SkyBody>,
            val observerDistanceAu: Double,
            val centerDirection: Vec3,
        ) : State()

        /**
         * 生成失败（仍算处理完，门应放行）。
         *
         * @param systemId 落点系统 id
         * @param reason 日志用原因
         */
        data class Failed(val systemId: String, val reason: String) : State()
    }

    companion object {
        /** 进程级单线程池：天体生成是 CPU 活，串行避免与程序化天图抢满核。 */
        private val sharedExecutor: ExecutorService =
            Executors.newSingleThreadExecutor { runnable ->
                Thread(runnable, "arrival-body-preload").apply { isDaemon = true }
            }
    }
}
