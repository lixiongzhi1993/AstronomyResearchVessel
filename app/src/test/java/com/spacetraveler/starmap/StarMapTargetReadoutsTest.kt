package com.spacetraveler.starmap

import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.math.Vec3
import com.spacetraveler.readout.ReadoutTexts
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.WarpTargetKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 星图目标距离 / ETA 读数锁（缺口 #20）。
 *
 * ## 为什么 ETA 必须能对着公式验
 *
 * "约 2 min 10 s"这种文本无法直接判断对错。所以这里锁三件事：
 * 1. 距离文本与 [com.spacetraveler.flight.formatLightYearDistance] 完全一致（与 HUD 同一套量级词）；
 * 2. ETA = 距离 ÷ 该档最高速 + 起跳开销（逐项复算，不背数字）；
 * 3. 星体目标不给 ETA —— 否则玩家会以为能直接跃迁到行星上。
 */
class StarMapTargetReadoutsTest {

    private fun target(
        kind: WarpTargetKind,
        distanceLightYears: Double,
    ): WarpTarget =
        WarpTarget(
            id = "chart:group/1000",
            name = "测试目标",
            kind = kind,
            direction = Vec3(1f, 0f, 0f),
            distanceLightYears = distanceLightYears,
        )

    /** 起跳开销 = 对齐 + 充能 + 倒计时，直接来自 `WarpTransit`。 */
    @Test
    fun `起跳开销与跃迁时间线一致`() {
        assertEquals(
            com.spacetraveler.warp.WarpTransit.ALIGN_SECONDS.toDouble() +
                com.spacetraveler.warp.WarpTransit.CHARGE_SECONDS.toDouble() +
                com.spacetraveler.warp.WarpTransit.COUNTDOWN_SECONDS.toDouble(),
            StarMapTargetReadouts.overheadSeconds,
            1e-9,
        )
        assertTrue("开销必须是正数", StarMapTargetReadouts.overheadSeconds > 0.0)
    }

    /** 逐项复算：24 000 ly 落在星系内跃迁档（620 ly/s），ETA = 距离 ÷ 620 + 开销。 */
    @Test
    fun `ETA 等于距离除以该档最高速加开销`() {
        val distance = 24_000.0
        val tier = ThrottleTier.tierForDistance(distance)
        val expected = distance / tier.maxLightYearsPerSecond + StarMapTargetReadouts.overheadSeconds
        assertEquals(expected, StarMapTargetReadouts.etaSecondsOf(distance), 1e-9)
        assertEquals(ThrottleTier.JUMP_GALACTIC, tier)
    }

    /** 逐档校验：档位由距离决定，速度取该档上限（不是平均值）。 */
    @Test
    fun `每一档的 ETA 都按本档最高速算`() {
        for (tier in ThrottleTier.jumpTiers) {
            // 取档内中点，避开两个档位相接处的浮点边界（边界归属由 ThrottleTierTest 锁）
            val band = tier.speedBandKmPerSecond()
            val midLyPerSecond =
                (band.min + band.max) / 2.0 / ThrottleTier.KILOMETERS_PER_LIGHT_YEAR
            val distance = midLyPerSecond * ThrottleTier.REFERENCE_TRANSIT_SECONDS
            assertEquals("距离 $distance ly 应当选中 $tier", tier, ThrottleTier.tierForDistance(distance))
            val eta = StarMapTargetReadouts.etaSecondsOf(distance)
            assertEquals(
                distance / tier.maxLightYearsPerSecond + StarMapTargetReadouts.overheadSeconds,
                eta,
                1e-6,
            )
        }
    }

    /** 非正 / 非有限距离：NaN（界面据此写 `—`，不要编出一个 13.6 s）。 */
    @Test
    fun `非正距离没有 ETA`() {
        assertTrue(StarMapTargetReadouts.etaSecondsOf(0.0).isNaN())
        assertTrue(StarMapTargetReadouts.etaSecondsOf(-1.0).isNaN())
        assertTrue(StarMapTargetReadouts.etaSecondsOf(Double.NaN).isNaN())
        assertTrue(StarMapTargetReadouts.etaSecondsOf(Double.POSITIVE_INFINITY).isNaN())
    }

    /** 距离文本与 HUD 同一份实现：星图与窗外不许出现两种写法。 */
    @Test
    fun `距离文本复用 flight 的量级词`() {
        val reading = StarMapTargetReadouts.of(target(WarpTargetKind.GALAXY_CLUSTER, 120_000_000.0))
        assertEquals(
            com.spacetraveler.flight.formatLightYearDistance(120_000_000.0),
            reading.distanceText(),
        )
        assertEquals(WarpTargetKind.GALAXY_CLUSTER.label, reading.kindLabel())
        assertEquals(ThrottleTier.tierForDistance(120_000_000.0).titleZh, reading.tierLabel())
        assertTrue(reading.detailText().contains(reading.distanceText()))
        assertTrue(reading.detailText().contains(reading.etaText()))
    }

    /** 星体目标（行星 / 恒星）没有跃迁航段，ETA 必须是 `—`。 */
    @Test
    fun `星体目标不给 ETA`() {
        for (kind in WarpTargetKind.entries.filter { it.isCelestialBody }) {
            assertEquals("$kind 不该有跃迁 ETA", "—", StarMapTargetReadouts.etaTextOf(target(kind, 1.0)))
        }
    }

    /** 结构目标（群 / 星系 / 行星系）必须有 ETA 文本。 */
    @Test
    fun `结构目标给出 ETA 文本`() {
        for (kind in listOf(WarpTargetKind.GALAXY_CLUSTER, WarpTargetKind.GALAXY, WarpTargetKind.PLANETARY_SYSTEM)) {
            val text = StarMapTargetReadouts.etaTextOf(target(kind, 24_000.0))
            assertTrue("$kind 的 ETA 应为「约 …」而不是空", text.startsWith("约 "))
        }
    }

    /**
     * 英文界面那一份必须没有中文量级词（P3-C8b）。
     *
     * 旧实现把 `1.2 亿 ly · 约 2 min 10 s` 烘进数据，切语言后星图列表仍是中文；
     * 现在只存数值，这里锁住英文渲染结果里不出现 CJK。
     */
    @Test
    fun `英文读数的距离与 ETA 不含中文字符`() {
        val reading = StarMapTargetReadouts.of(target(WarpTargetKind.GALAXY_CLUSTER, 120_000_000.0))
        val english = ReadoutTexts.English

        val detail = reading.detailText(english)
        assertTrue("英文距离应走 SI 前缀：$detail", detail.contains("Mly"))
        assertTrue("英文 ETA 用 ~ 而不是「约」：$detail", detail.contains("~ "))
        assertTrue("英文读数不应含中日韩字符：$detail", detail.none { it.code in 0x3000..0x9FFF })
        assertEquals("cluster", reading.kindLabel(english))
        assertEquals(ThrottleTier.tierForDistance(120_000_000.0).titleEn, reading.tierLabel(english))
    }

    /** 星体目标在英文下也只写 `—`（没有跃迁航段这件事与语言无关）。 */
    @Test
    fun `英文下星体目标仍然没有 ETA`() {
        val reading = StarMapTargetReadouts.of(target(WarpTargetKind.PLANET, 1.0))
        assertEquals(null, reading.etaSeconds)
        assertEquals("—", reading.etaText(ReadoutTexts.English))
    }
}

