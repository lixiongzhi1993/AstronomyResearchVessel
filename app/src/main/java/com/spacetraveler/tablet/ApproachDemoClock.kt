package com.spacetraveler.tablet

import com.spacetraveler.warp.WarpApproachTimeline

/** 模拟器取证用墙钟，低帧时依然按真实时间推进。 */
internal class ApproachDemoClock {
    var galaxyId: String? = null
        private set
    var speed = 1.0
        private set
    private var startedNanos = 0L

    fun start(id: String, rate: Double) {
        galaxyId = id
        speed = rate.coerceIn(0.1, 4.0)
        startedNanos = System.nanoTime()
    }

    fun stop() {
        galaxyId = null
        startedNanos = 0L
    }

    fun elapsed(): Double = (System.nanoTime() - startedNanos) / 1_000_000_000.0 * speed

    fun secondsLeft(): Double = (WarpApproachTimeline.WINDOW_SECONDS - elapsed()).coerceAtLeast(0.0)
}
