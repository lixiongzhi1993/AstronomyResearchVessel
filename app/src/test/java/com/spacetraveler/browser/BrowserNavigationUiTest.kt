package com.spacetraveler.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserNavigationUiTest {
    @Test
    fun navigationUsesEngineHistoryAndKeepsLastLocation() {
        val state = BrowserSessionState()
        state.navigateTo("https://example.org/")
        val generation = state.snapshot.loadGeneration
        state.onLocationChanged("https://example.org/video")
        state.onNavigationCapabilityChanged(true, false)
        assertTrue(state.snapshot.canGoBack)
        state.onNavigationCapabilityChanged(false, true)
        assertFalse(state.snapshot.canGoBack)
        assertTrue(state.snapshot.canGoForward)
        assertEquals(generation, state.snapshot.loadGeneration)
        state.openHub()
        state.goHome()
        assertEquals("https://example.org/video", state.snapshot.lastWebUrl)
    }
}
