package com.spacetraveler.platform

import java.util.concurrent.locks.ReentrantLock

/** 只限后台 SDK 注册。场景线程仅报告帧间隔，绝不在帧回调抢锁或睡眠。 */
internal object ResourceSubmissions {
    private val sequence = java.util.concurrent.atomic.AtomicLong()
    private val lane = ReentrantLock(true)
    @Volatile private var busyUntil = 0L
    private var lastEnd = 0L
    private var averageMs = 0.0

    fun frame(intervalNanos: Long) {
        val ms = intervalNanos / 1e6
        if (ms <= 0 || ms > 1000) return
        if (ms > maxOf(75.0, averageMs * 1.65)) busyUntil = System.nanoTime() + 180_000_000L
        averageMs += (ms.coerceAtMost(80.0) - averageMs) * 0.1
    }

    fun busy(): Boolean = System.nanoTime() < busyUntil

    /** 分开记录排队和 SDK 调用。只从后台调度器进入，不在帧线程等锁。 */
    fun <T> register(source: String, create: () -> T): T {
        val requested = System.nanoTime()
        val id = sequence.incrementAndGet()
        android.os.Trace.beginSection("ST/submit/$source")
        try {
            return upload {
                val start = System.nanoTime()
                android.os.Trace.beginSection("ST/create/$source")
                try {
                    create()
                } finally {
                    val end = System.nanoTime()
                    android.os.Trace.endSection()
                    android.util.Log.i("SpaceTraveler", "SUBMIT: $source waitUs=${(start - requested) / 1000} createUs=${(end - start) / 1000} job=$id")
                }
            }
        } finally {
            android.os.Trace.endSection()
        }
    }

    /** 防止负载持续偏高时饿死当前目标。等待时不持有资源表的锁。 */
    fun <T> upload(create: () -> T): T {
        lane.lockInterruptibly()
        try {
            val deadline = System.nanoTime() + 180_000_000L
            while (System.nanoTime() < deadline &&
                (busy() || (lastEnd != 0L && System.nanoTime() - lastEnd < 32_000_000L))
            ) Thread.sleep(8)
            return try {
                create()
            } finally {
                lastEnd = System.nanoTime()
            }
        } finally {
            lane.unlock()
        }
    }
}
