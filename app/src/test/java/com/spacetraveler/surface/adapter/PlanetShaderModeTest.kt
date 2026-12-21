package com.spacetraveler.surface.adapter

import org.junit.Assert.assertEquals
import org.junit.Test

class PlanetShaderModeTest {
    @Test fun deviceRequiresExplicitOptIn() {
        for (value in listOf("", "0", "unknown")) {
            assertEquals(PlanetShaderMode.PROXY, PlanetShaderMode.select(false, value))
        }
        assertEquals(PlanetShaderMode.LITE, PlanetShaderMode.select(false, "lite"))
        assertEquals(PlanetShaderMode.FULL, PlanetShaderMode.select(false, "1"))
    }

    @Test fun emulatorNeverLoadsFull() {
        assertEquals(PlanetShaderMode.PROXY, PlanetShaderMode.select(true, "0"))
        for (value in listOf("", "1", "lite")) {
            assertEquals(PlanetShaderMode.LITE, PlanetShaderMode.select(true, value))
        }
    }
}
