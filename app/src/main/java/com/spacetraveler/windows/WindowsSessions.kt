package com.spacetraveler.windows

import java.util.UUID

/** One PICO system window per distinct portable program. Tokens distinguish a rapid re-open from a stale close. */
internal data class RunningProgram(val program: WindowsProgram, val token: String = UUID.randomUUID().toString())

/**
 * Main-thread ledger. Capture on the first open and release exactly once after the last window.
 * A native minimize, focus change or another application's exit must not thaw flight.
 */
internal class WindowsSessions(private val pauseCabin: () -> (() -> Unit)) {
    private val windows = linkedMapOf<String, RunningProgram>()
    private var resumeCabin: (() -> Unit)? = null

    val active: Boolean get() = windows.isNotEmpty()
    val all: List<RunningProgram> get() = windows.values.toList()

    fun byProgram(id: String) = windows.values.find { it.program.id == id }

    /** If the platform rejects the launch, roll back this window without closing any siblings. */
    fun open(program: WindowsProgram, show: (RunningProgram) -> Unit): RunningProgram {
        byProgram(program.id)?.let { return it }
        val window = RunningProgram(program)
        if (!active) resumeCabin = pauseCabin()
        windows[window.token] = window
        try {
            show(window)
        } catch (failure: Exception) {
            ended(window.token)
            throw failure
        }
        return window
    }

    /** Both the guest and the OS may report the same exit. */
    fun ended(token: String): Boolean {
        if (windows.remove(token) == null) return false
        if (!active) {
            val restore = resumeCabin
            resumeCabin = null
            restore?.invoke()
        }
        return true
    }
}
