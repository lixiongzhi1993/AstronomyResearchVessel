package com.spacetraveler.room

import java.util.concurrent.atomic.AtomicLong

/** 单个前台观察周期的网格版本。回调线程只递增版本，房间采样协程独占读写快照。 */
internal class RoomMeshRefresh {
    private val revision = AtomicLong()

    /** 先读取版本再请求 SDK。读取或分析期间到达的事件不会被这次读取覆盖。 */
    val ticket: Long get() = revision.get()

    /** 回调只做失效标记。权限和定位丢失时，调用方直接丢弃快照。 */
    fun invalidate() {
        revision.incrementAndGet()
    }

    /** 没有新通知时仍定期重读，防止漏报。复用不能延长原有期限。 */
    fun canReuse(
        readTicket: Long, ageMs: Long, trackingUpdates: Boolean, holding: Boolean, pending: Boolean,
    ): Boolean = trackingUpdates && !holding && !pending &&
        ageMs in 0L until RECHECK_MS && readTicket == ticket

    private companion object {
        /** 静止时下一次到期的轮询强制查漏。5 秒复核容易与下一轮实测更新连读两次。 */
        const val RECHECK_MS = 6_000L
    }
}
