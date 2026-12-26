package com.spacetraveler.universe

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.PhaseBasis
import com.spacetraveler.math.phaseBasisOf
import com.spacetraveler.universe.adapter.DiscAtlasHistory
import com.spacetraveler.universe.adapter.DiscCloudInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscAtlasHistoryTest {
    private val retired = mutableListOf<Int>()
    private val history = DiscAtlasHistory<Int>(2) { retired.add(it) }
    private val front = PhaseBasis.DEFAULT_VIEW
    private val side = phaseBasisOf(DoubleVec3(1.0, 0.0, 0.0))
    private val back = phaseBasisOf(DoubleVec3(0.0, 0.0, -1.0))
    private val cloud = DiscCloudInput(721619L, 0.42)

    @Test fun rejectsChangedCloudOrRotatedBasisAndKeepsTheOriginal() {
        history.keep(1, front, cloud)
        assertNull(history.take(front, null))
        assertNull(history.take(front, cloud.copy(seed = 2L)))
        assertNull(history.take(front, cloud.copy(coverage = 0.41)))
        assertNull(history.take(front.copy(east = front.north, north = front.east * -1.0), cloud))
        assertNull(history.take(back, cloud))
        assertEquals(1, history.take(front, cloud.copy())?.texture)
        assertNull(history.take(front, cloud))
        history.clear()
        assertTrue(retired.isEmpty())
    }

    @Test fun onlyToleratesSubTexelNoiseAndReturnsTheOriginalBasis() {
        history.keep(2, front, null)
        fun offset(dx: Double) = front.copy(outward = front.outward + DoubleVec3(dx, 0.0, 0.0))
        assertNull(history.take(offset(0.001), null))
        assertEquals(front, history.take(offset(1e-6), null)?.view)
    }

    @Test fun aReturnedAtlasBecomesMostRecentAndTrimNeverRetiresACheckedOutTexture() {
        history.keep(1, front, null)
        history.keep(2, side, null)
        val current = requireNotNull(history.take(front, null))
        history.keep(current.texture, current.view, current.cloud)
        history.keep(3, back, null)
        assertEquals(listOf(2), retired)
        assertNull(history.take(side, null))
        assertEquals(1, history.take(front, null)?.texture)
        history.clear()
        history.clear()
        assertEquals(listOf(2, 3), retired)
        assertNull(history.take(back, null))
    }
}
