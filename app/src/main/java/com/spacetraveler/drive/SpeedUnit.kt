package com.spacetraveler.drive

/**
 * 速度显示单位。
 *
 * 每个单位带自己的换算系数，读数换算只需要一次除法（见 `flight/SpeedReading`）。
 * 与 [ThrottleTier] 同包：档位决定单位，两者分开改容易漏掉"改了档位忘了单位"。
 */
enum class SpeedUnit(val label: String, val kilometersPerUnit: Double) {
    KILOMETERS_PER_SECOND("km/s", 1.0),
    LIGHT_SPEED("c", ThrottleTier.LIGHT_SPEED_KM_PER_SECOND),
    LIGHT_YEARS_PER_SECOND("ly/s", ThrottleTier.KILOMETERS_PER_LIGHT_YEAR),
    KILOLIGHT_YEARS_PER_SECOND("kly/s", 1_000.0 * ThrottleTier.KILOMETERS_PER_LIGHT_YEAR),
    MEGALIGHT_YEARS_PER_SECOND("Mly/s", 1_000_000.0 * ThrottleTier.KILOMETERS_PER_LIGHT_YEAR),
}
