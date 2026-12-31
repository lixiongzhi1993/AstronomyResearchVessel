package com.spacetraveler.debug.perf

import android.util.Log

/**
 * Diagnostic only. Sample the actual frame caller once per long gap, including events between
 * onVsync and doFrame that cannot be attributed to a section by the frame body timer.
 * All stack reads and formatting run on the existing performance worker.
 */
internal class FrameGapSampler {
    @Volatile private var caller: Thread? = null
    @Volatile private var last = 0L
    private var sampled = 0L

    fun beat() {
        if (!SectionMeter.enabled) return
        caller = Thread.currentThread()
        last = System.nanoTime()
    }

    fun poll() {
        if (!SectionMeter.enabled) return
        val begin = last
        val thread = caller ?: return
        if (begin == 0L || begin == sampled) return
        val now = System.nanoTime()
        val elapsed = (now - begin) / 1_000_000
        if (elapsed !in 150..1500) return
        sampled = begin
        runCatching {
            val state = thread.state
            val stack = thread.stackTrace
            if (last != begin) return
            val trace = stack.take(19).joinToString(" > ") { "${it.className}.${it.methodName}:${it.lineNumber}" }
            Log.i("SpaceTraveler", "FRAME-GAP: t=${now / 1_000_000} gap=${elapsed}ms $state $trace")
        }
    }
}
