package com.spacetraveler.content

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class MediaReturnSlotTest {
    private data class Asset(val quality: Int, var valid: Boolean = true)
    private val retired = mutableListOf<Asset>()
    private val slot = MediaReturnSlot<Asset> { retired += it }

    private fun receive(quality: Int) = slot.take { it.quality == quality && it.valid }

    @Test fun receiveOnceThenOwnershipMovesToNewStage() {
        val sky = Asset(4)
        slot.park(sky)
        assertSame(sky, receive(4))
        assertNull(receive(4))
        slot.clear()
        assertEquals(0, retired.size)
    }

    @Test fun changingQualityRequiresReload() {
        val sky = Asset(8)
        slot.park(sky)
        assertNull(receive(4))
        assertNull(receive(8))
        assertSame(sky, retired.single())
    }

    @Test fun invalidResourceCannotBeBoundAfterImmersion() {
        val sky = Asset(4)
        slot.park(sky)
        sky.valid = false
        assertNull(receive(4))
        assertSame(sky, retired.single())
    }

    @Test fun sameQualityNewInstanceReleasesOldExactlyOnce() {
        val old = Asset(4)
        val new = Asset(4)
        slot.park(old)
        slot.park(old)
        slot.park(new)
        assertSame(old, retired.single())
        assertSame(new, receive(4))
    }

    @Test fun trimBeforeReturnOrAfterCancellationIsIdempotent() {
        val sky = Asset(4)
        slot.clear()
        slot.park(sky)
        slot.clear()
        slot.clear()
        assertNull(receive(4))
        assertSame(sky, retired.single())
    }
}
