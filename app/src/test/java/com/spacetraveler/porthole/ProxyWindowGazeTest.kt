package com.spacetraveler.porthole

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import com.spacetraveler.math.WindowViewport
import com.spacetraveler.surface.GazeConeLod
import com.spacetraveler.surface.GazeConeMembership
import com.spacetraveler.universe.SkyBody
import com.spacetraveler.universe.SkyBodyKind
import com.spacetraveler.universe.SkyFrameGeometry
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.random.Random

/** T-TEST 对照逐窗重算的结果。覆盖静止时仍须推进的退锥计时及视角、窗孔突变。 */
class ProxyWindowGazeTest {
    private val gaze = ProxyWindowGaze()
    private val front = WindowViewport(
        DoubleVec3(0.0, 0.0, -1.0),
        DoubleVec3(1.0, 0.0, 0.0),
        DoubleVec3(0.0, 1.0, 0.0),
        DoubleVec3(0.0, 0.0, 1.0),
        0.2,
        0.3,
    )
    private val planet = SkyBody(Vec3.FORWARD, 1f, 1f, 1f, 1f, SkyBodyKind.PLANET, "A")
    private val offset = planet.copy(direction = Vec3(0.65f, 0f, -1f))

    private fun see(
        seconds: Double,
        body: SkyBody?,
        windows: List<WindowViewport?> = listOf(front),
        eye: DoubleVec3 = DoubleVec3.ZERO,
        rotation: FlightQuat = FlightQuat.IDENTITY,
    ): List<Int> {
        val frame = gaze.Frame(eye, rotation, windows)
        val result = body?.let { frame.windowsSeeing(it, seconds) }.orEmpty()
        assertEquals(result.map { "${body?.label}@$it" }.toSet(), frame.finish())
        return result
    }

    @Test fun angularGrowthEntersAndDwellExpiresEvenWithIdenticalAngles() {
        assertEquals(emptyList<Int>(), see(0.0, offset))
        assertEquals(listOf(0), see(1.0, offset.copy(halfAngleDegrees = 30f)))
        assertEquals(listOf(0), see(1.39, offset))
        assertEquals(emptyList<Int>(), see(1.41, offset))
    }

    @Test fun missingOrResizedWindowsDoNotShareDwell() {
        assertEquals(listOf(0, 1), see(0.0, planet, listOf(front, front)))
        assertEquals(listOf(0), see(0.1, offset, listOf(null)))
        assertEquals(listOf(0), see(0.2, offset, listOf(front, front)))
        assertEquals(listOf(1), see(0.5, offset, listOf(front, null)))
        assertEquals(emptyList<Int>(), see(0.6, offset, listOf(front, front)))
    }

    @Test fun omittedBodyAndSceneTeardownDropPreviousMembership() {
        assertEquals(listOf(0), see(0.0, planet))
        see(0.01, null)
        assertEquals(emptyList<Int>(), see(0.02, offset))
        assertEquals(listOf(0), see(0.03, planet))
        gaze.clear()
        assertEquals(emptyList<Int>(), see(0.04, offset))
    }

    @Test fun everyGeometryInputInvalidatesTheAngle() {
        val side = DoubleVec3(0.65, 0.0, 0.0)
        assertEquals(listOf(0), see(0.0, planet))
        assertEquals(emptyList<Int>(), see(1.0, planet, eye = side))
        assertEquals(listOf(0), see(2.0, planet, listOf(front.copy(halfWidthM = 0.8)), side))
        assertEquals(emptyList<Int>(), see(3.0, planet, listOf(front), side))
        assertEquals(listOf(0), see(4.0, planet))
        val rotated = FlightQuat.fromLocalEuler(0.7f, 0f, 0f)
        assertEquals(emptyList<Int>(), see(5.0, planet, rotation = rotated))
        assertEquals(listOf(0), see(6.0, planet))
        assertEquals(emptyList<Int>(), see(7.0, offset))
    }

    @Test fun movingMultiWindowReplayMatchesIndependentUncachedGates() {
        val random = Random(421)
        val gates = HashMap<String, GazeConeMembership>()
        val left = front.copy(centerM = DoubleVec3(-0.5, 0.0, -1.0))
        var seconds = 0.0
        repeat(420) { step ->
            seconds += if (step % 23 == 0) 0.6 else 0.027
            val eye = DoubleVec3((step / 9 % 3) * 0.12, 0.0, 0.0)
            val rotation = FlightQuat.fromLocalEuler((step / 6 % 8 - 4) * 0.11f, 0f, 0f)
            val windows = when (step % 11) {
                1 -> listOf(front, null)
                3 -> listOf(front)
                6 -> emptyList()
                else -> listOf(front, left, front.copy(halfHeightM = 0.5))
            }
            val frame = gaze.Frame(eye, rotation, windows)
            val inside = HashSet<String>()
            repeat(15) { i ->
                if (random.nextInt(23) != 0) {
                    val body = planet.copy(
                        label = "body@$i",
                        direction = Vec3((i - 7) * 0.14f, (step / 10 % 5) * 0.12f, -1f),
                        halfAngleDegrees = random.nextFloat() * 18f,
                    )
                    val expected = windows.indices.filter { index ->
                        val key = "${body.label}@$index"
                        val window = windows[index]
                        val visible = window == null || run {
                            val v = SkyFrameGeometry.stageDirection(body.direction, rotation)
                            val dir = DoubleVec3(v.x.toDouble(), v.y.toDouble(), v.z.toDouble())
                            val gate = gates.getOrPut(key) {
                                GazeConeMembership(Math.toRadians(GazeConeLod.WINDOW_MARGIN_DEG))
                            }
                            gate.update(
                                GazeConeLod.outsideWindowRad(eye, window, dir),
                                Math.toRadians(body.halfAngleDegrees.toDouble()),
                                seconds,
                            )
                        }
                        if (visible) inside.add(key)
                        visible
                    }
                    assertEquals("step=$step body=$i", expected, frame.windowsSeeing(body, seconds))
                }
            }
            gates.keys.retainAll(inside)
            assertEquals("step=$step", inside, frame.finish())
        }
    }
}
