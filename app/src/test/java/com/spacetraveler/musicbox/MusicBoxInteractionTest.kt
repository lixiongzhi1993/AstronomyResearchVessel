package com.spacetraveler.musicbox

import com.spacetraveler.math.Vec3
import com.spacetraveler.musicbox.grab.HeldRecord
import com.spacetraveler.musicbox.orbit.OrbitSlots
import com.spacetraveler.musicbox.orbit.OrbitSnapshot
import com.spacetraveler.musicbox.orbit.OrbitQuantizer
import com.spacetraveler.musicbox.playback.BellState
import com.spacetraveler.musicbox.playback.PlaybackBell
import com.spacetraveler.musicbox.playback.PlaybackSpin
import com.spacetraveler.musicbox.playback.PlayheadMath
import com.spacetraveler.musicbox.ui.AudioFolder
import com.spacetraveler.musicbox.ui.MusicBoxLocalTrackRow
import org.junit.Assert.assertEquals
import org.junit.Test

class MusicBoxInteractionTest {
    @Test fun savedOrbitKeepsTiltDirectionSlotAndPhase() {
        val drop = Vec3(0.5f, 0.2f, 0.3f)
        for (velocity in listOf(Vec3.UP, -Vec3.UP, Vec3.ZERO)) {
            val plane = requireNotNull(OrbitQuantizer.solve(drop, velocity, 4, 42L))
            val saved = OrbitSnapshot.encode(plane, 1.3f)
            val restored = requireNotNull(OrbitSnapshot.decode(saved))
            assertEquals(plane.normal, restored.normal)
            assertEquals(plane.directionSign, restored.directionSign)
            assertEquals(plane.radiusM, restored.radiusM, 0f)
            val expected = plane.ringPointAt(Vec3.ZERO, 1.3f)
            assertEquals(0f, restored.ringPointAt(Vec3.ZERO, 0f).distanceTo(expected), 0.00001f)
        }
    }

    @Test fun absentOrInvalidSnapshotDoesNotMount() {
        for (text in listOf(null, "", "0.2,1,0,0,0,0,0,0,0", "0.2,1,NaN,0,1,0,1,0,0",
            "0.2,1,0,0,1,0,0,1,0", "0.21,1,0,0,1,0,1,0,0")) {
            assertEquals(null, OrbitSnapshot.decode(text))
        }
    }

    @Test fun moveKeepsGripOffsetAndCanReuseOwnSlot() {
        val held = HeldRecord("id", Vec3(0.19f, 0f, 0f), Vec3(0.2f, 0f, 0f), 0)
        held.drag(Vec3(0.52f, 0f, 0f), 100)
        assertEquals(0.53f, held.centerM.x, 0.0001f)
        assertEquals(3.3f, held.velocityMps.x, 0.0001f)
        held.drag(Vec3(0.52f, 0f, 0f), 350)
        assertEquals(3.3f, held.velocityMps.x, 0.0001f)
        held.drag(Vec3(0.52f, 0f, 0f), 500)
        assertEquals(Vec3.ZERO, held.velocityMps)
        assertEquals(3, held.pickSlot(Vec3.ZERO, 0.2f, setOf(0)))
        assertEquals(0, held.pickSlot(Vec3.ZERO, 0.2f, (0 until OrbitSlots.SLOT_COUNT).toSet()))
    }

    @Test fun folderBoundariesAndFilenameSearch() {
        fun row(path: String, name: String) = MusicBoxLocalTrackRow(name, name, null, 0L, path)
        val track = row("disk/Music", "月光 Sonata.mp3")
        val tracks = listOf(track, row("disk/Music/live", track.label), row("disk/Music2", track.label))
        assertEquals(listOf("disk"), AudioFolder(tracks, "").children)
        assertEquals(listOf("Music", "Music2"), AudioFolder(tracks, "disk").children)
        val folder = AudioFolder(tracks, "disk/Music")
        assertEquals(listOf("live"), folder.children)
        assertEquals(listOf(track), folder.search("SON   光"))
        assertEquals(0, folder.search("live").size)
        assertEquals(1, folder.search("").size)
    }

    @Test fun seekingKeepsNewDropLongitude() {
        val spin = 0.4f
        val start = 0.2f
        val drop = 5.3f
        val seek = PlayheadMath.progressAtDrop(start, PlayheadMath.toLocalLongitude(drop, spin))
        val origin = PlayheadMath.spinOriginAtDrop(spin, seek)
        assertEquals(drop, PlayheadMath.toWorldLongitude(start, origin), 0.00001f)
        assertEquals(spin, PlayheadMath.wrapLongitude(origin + seek * PlayheadMath.TWO_PI), 0.00001f)
    }

    @Test fun needleStaysAtFirstDropAcrossPlayback() {
        val origin = 1.73f
        for (degree in 0 until 360 step 5) {
            val drop = PlaybackBell.degreesToRadians(degree.toFloat())
            val start = PlayheadMath.toLocalLongitude(drop, origin)
            for (progress in listOf(0f, 0.25f, 0.9f)) {
                val spin = PlaybackSpin.nextSpinRad(origin, BellState.PLAYING, false, true,
                    progress, 0f, 0.01f, originRad = origin)
                val needle = PlayheadMath.toWorldLongitude(PlayheadMath.needleLongitudeRad(start, progress), spin)
                assertEquals(1f, kotlin.math.cos(needle - drop), 0.00001f)
            }
        }
    }
}
