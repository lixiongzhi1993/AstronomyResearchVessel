package com.spacetraveler.surface.adapter

/** Process-wide selection. Build type and signing certificate do not affect material quality. */
internal enum class PlanetShaderMode {
    PROXY, LITE, FULL;

    companion object {
        fun select(emulator: Boolean, override: String): PlanetShaderMode = when {
            override == "0" -> PROXY
            emulator || override == "lite" -> LITE
            override == "1" -> FULL
            else -> PROXY
        }
    }
}
