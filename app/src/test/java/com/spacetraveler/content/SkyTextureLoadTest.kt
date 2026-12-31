package com.spacetraveler.content

import com.spacetraveler.universe.SkyPanoramaQuality
import com.spacetraveler.universe.SkyPanoramaQuality.COMPACT_2K
import com.spacetraveler.universe.SkyPanoramaQuality.STANDARD_4K
import com.spacetraveler.universe.SkyPanoramaQuality.ULTRA_8K
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SkyTextureLoadTest {
    @Test fun unchangedHighQualityRequestAcceptsItsFallback() {
        for (source in listOf(STANDARD_4K, ULTRA_8K)) {
            val result = SkyTextureLoad(Unit, requested = source, quality = COMPACT_2K)
            assertTrue(result.degraded)
            assertTrue(result.isCurrent(source))
            assertEquals(COMPACT_2K, result.quality)
        }
    }

    @Test fun newSelectionDiscardsOldFallbackEvenWhenResolutionMatches() {
        val old = SkyTextureLoad(Unit, requested = STANDARD_4K, quality = COMPACT_2K)
        assertFalse(old.isCurrent(COMPACT_2K))
        assertFalse(old.isCurrent(ULTRA_8K))
    }

    @Test fun successfulLoadIsCurrentOnlyForTheOriginalChoice() {
        for (selected in SkyPanoramaQuality.entries) {
            val result = SkyTextureLoad(Unit, requested = selected, quality = selected)
            assertFalse(result.degraded)
            for (active in SkyPanoramaQuality.entries) {
                assertEquals(active == selected, result.isCurrent(active))
            }
        }
    }

    @Test fun validPreferenceWinsOverHardwareDefault() {
        assertEquals(STANDARD_4K, SkyPanoramaQuality.DEFAULT)
        assertEquals(STANDARD_4K, SkyPanoramaQuality.fromStoredName(null))
        assertEquals(COMPACT_2K, SkyPanoramaQuality.fromStoredName(null, COMPACT_2K))
        assertEquals(STANDARD_4K, SkyPanoramaQuality.fromStoredName(STANDARD_4K.name, COMPACT_2K))
        assertEquals(COMPACT_2K, SkyPanoramaQuality.fromStoredName(COMPACT_2K.name, STANDARD_4K))
    }
}
