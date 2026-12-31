package com.spacetraveler.hud.adapter

import com.spacetraveler.avatar.HandFrame
import com.spacetraveler.avatar.HandJointKind
import com.spacetraveler.avatar.HandJointPose
import com.spacetraveler.avatar.HandSide
import com.spacetraveler.avatar.HandSource
import com.spacetraveler.interaction.ControllerActions
import com.spacetraveler.interaction.PadReading
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3

/** DiagnosticsGate only. Emulated Stage poses enter before the same conversion and edge detector as PSP. */
internal class ControllerProbe(private val actions: ControllerActions) {
    @Volatile var enabled = false
        private set
    private var offsetM = 0f
    private var poses = emptyList<HandFrame>()

    fun frames(): List<HandFrame>? = poses.takeIf { enabled }

    fun command(line: String): String {
        if (line == "off") {
            actions.reset()
            enabled = false
            return "CTRL probe off"
        }
        val words = line.trim().lowercase().split(Regex("\\s+"))
        val axes = words.take(3).mapNotNull { it.toFloatOrNull()?.takeIf { x -> x in -1f..1f } }
        if (axes.size != 3) return "controller <leftY> <rightX> <rightY> [a,b,x,y,lt,rt,lg,rg,ls,rs] [offsetM] [leftX]"
        val keys = words.getOrNull(3).orEmpty().split(",")
        offsetM = words.getOrNull(4)?.toFloatOrNull()?.takeIf { it in -0.15f..0.15f } ?: 0f
        if (!enabled) actions.reset()
        enabled = true
        poses = HandSide.entries.map { side ->
            val x = if (side == HandSide.LEFT) -.19f else .19f
            val pose = HandJointPose(Vec3(x + offsetM, 1.49f, -.56f), FlightQuat.IDENTITY)
            HandFrame(side, mapOf(HandJointKind.WRIST to pose), HandSource.CONTROLLER)
        }
        actions.accept(
            PadReading(x = words.getOrNull(5)?.toFloatOrNull()?.takeIf { it in -1f..1f } ?: 0f,
                y = axes[0], trigger = "lt" in keys, grip = "lg" in keys, stickPressed = "ls" in keys,
                xPressed = "x" in keys, yPressed = "y" in keys),
            PadReading(axes[1], axes[2], a = "a" in keys, trigger = "rt" in keys, grip = "rg" in keys,
                bPressed = "b" in keys, stickPressed = "rs" in keys),
        )
        return "CTRL probe $line"
    }
}
