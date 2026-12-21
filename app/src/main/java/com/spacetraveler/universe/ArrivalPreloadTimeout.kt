package com.spacetraveler.universe

/**
 * 落点天体预加载的**超时判据**（纯函数，JVM 可测）。
 *
 * ## 为什么必须有超时
 *
 * 门 1（`WarpTransit` 的 `targetReady`）在预加载 Ready / Failed 之前不开，
 * 而预加载跑在一个**进程级单线程池**上。一旦那一份任务卡住（生成器死循环、
 * 网格预算异常、线程池被更早的任务阻塞），门 1 就永远不会开：
 * 飞船一直飞、倒计时一直不出现、玩家只能重启 —— 这是缺口 #22。
 *
 * 超时的降级口径：**放行到站**，由主线程按非预加载路径现场生成（那条路本来就在，
 * 见 `PortholeEditorHost.showArrivalOf`），并在日志里写明"预加载超时"。
 * 宁可到站时卡一下，也不要一直飞。
 *
 * ## 为什么是 15 s
 *
 * 实测依据（KB 06 §7.4.1 第 3 条 / BUG-0049）：8 个 5 329 顶点网格连续创建要 7.9 s，
 * 这是**最坏一档**的落点规模。取它的约 2 倍作为上限，既能容忍慢机器，又不会让玩家
 * 盯着"正在加载目标天体"超过十几秒。
 */
object ArrivalPreloadTimeout {

    /** 允许后台预加载持续的最长时间（毫秒）。见类注释里的实测依据。 */
    const val LIMIT_MILLIS: Long = 15_000L

    /**
     * 这一份预加载是否已经超时。
     *
     * @param startedAtMillis 发起 request 的时刻（毫秒，单调即可，只要同一来源）
     * @param nowMillis 当前时刻（同一来源）
     * @param limitMillis 上限；默认 [LIMIT_MILLIS]
     * @return 已超时为 `true`（含刚好到上限）
     */
    fun overdue(
        startedAtMillis: Long,
        nowMillis: Long,
        limitMillis: Long = LIMIT_MILLIS,
    ): Boolean = nowMillis - startedAtMillis >= limitMillis

    /**
     * 降级原因的日志文案。
     *
     * @param systemId 落点系统 id
     * @param elapsedMillis 已经等了多久（毫秒）
     * @return 一行中文原因，写进 `ARRIVAL-PRELOAD` 日志
     */
    fun reason(systemId: String, elapsedMillis: Long): String =
        "预加载超时 ${elapsedMillis / 1000}s（上限 ${LIMIT_MILLIS / 1000}s），放行到站并改走现场生成 $systemId"
}
