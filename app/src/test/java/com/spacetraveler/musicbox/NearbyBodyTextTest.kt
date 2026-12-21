package com.spacetraveler.musicbox

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 「附近天体」离地高度文本的分档（`NearbyBodyText`）。
 *
 * ## 为什么要有这组用例
 *
 * 2026-12-09 实测：站在金星地表，`status` 报 `离面 100 m`，平板收藏行却报 `0 km`
 * （当时的格式是 `"%.0f km"`）。数字本身不算错，但玩家读到的是"高度是 0"，
 * 于是会怀疑收藏判据 / 宿主喂数坏了 —— 这类"看起来像缺陷的显示"只能靠锁住分档来防。
 */
class NearbyBodyTextTest {

    @Test
    fun `近处按米报，不会显示成 0 km`() {
        // 100 m：旧格式 "%.0f km" 会输出 "0 km"
        assertEquals("100 m", NearbyBodyText.altitude(0.1))

        // 0.82 km = 820 m
        assertEquals("820 m", NearbyBodyText.altitude(0.82))

        // 999 m 仍在米档
        assertEquals("999 m", NearbyBodyText.altitude(0.999))
    }

    @Test
    fun `一公里到一千公里保留一位小数`() {
        assertEquals("12.3 km", NearbyBodyText.altitude(12.34))
        assertEquals("747.9 km", NearbyBodyText.altitude(747.85))
    }

    @Test
    fun `再远取整并带千分位`() {
        // 20 R 的收藏上限量级：金星 6052 km × 20 ≈ 121 036 km
        assertEquals("121,036 km", NearbyBodyText.altitude(121_036.0))
    }

    @Test
    fun `负的离地照实显示（站在平均面以下）`() {
        // 盆地里球面离地会是负数：不夹到 0，否则读数会掩盖"你在平均面以下"
        assertEquals("-500 m", NearbyBodyText.altitude(-0.5))
        assertEquals("-2.0 km", NearbyBodyText.altitude(-2.0))
    }

    @Test
    fun `非有限值不假装知道`() {
        assertEquals("—", NearbyBodyText.altitude(Double.NaN))
        assertEquals("—", NearbyBodyText.altitude(Double.POSITIVE_INFINITY))
    }
}
