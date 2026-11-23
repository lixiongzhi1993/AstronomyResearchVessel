package com.spacetraveler.universe

import org.junit.Assert.assertEquals
import org.junit.Test
import com.spacetraveler.porthole.SURFACE_VIEW_MIN_INTERVAL_NANOS
import com.spacetraveler.porthole.SURFACE_VIEW_PERIPHERAL_FRAME_GAP
import com.spacetraveler.porthole.SURFACE_VIEW_PERIPHERAL_INTERVAL_NANOS
import com.spacetraveler.porthole.SurfaceRasterDecision
import com.spacetraveler.porthole.surfaceRasterDecision

/**
 * 曲壳带窗面的逐窗抽帧判据（ADR-0017 §6.5 的 A / B / C 三档）。
 *
 * ## 为什么这条必须是纯函数测试
 *
 * 真实收益只能在设备上数主线程毫秒（一次光栅化 15–20 ms），但**"这一轮该不该画"**是纯逻辑。
 * 旧实现把判据写在 `showSurfaceView` 的循环里，只认 `rig.peripheral`、不认 `rig.dormant`：
 * 一扇 Portal 已关、窗面已换成玻璃的休眠窗，照样每 200 ms 花 15–20 ms 光栅化一张没人看的图。
 * 分量叠起来（6 扇窗全休眠）就是一个核的 30% 被白烧（BUG-0052）。
 *
 * 判据抽成 [surfaceRasterDecision] 之后，加档位的人必须在 `when` 里加分支，
 * 而这里会把每个分支都钉住。
 */
class SurfaceRasterThrottleTest {

    /** 远超任何档位阈值的"很久以前"（纳秒 / 帧）。 */
    private val longAgo = Long.MAX_VALUE

    @Test
    fun `休眠窗整扇跳过即使已经过了最小间隔`() {
        // C 档：Portal 已关、窗面是玻璃 —— 画出来谁也看不见。
        // 注意必须优先于"外周节流"：休眠窗不在外周档，走不到那条分支。
        assertEquals(
            SurfaceRasterDecision.SKIP_DORMANT,
            surfaceRasterDecision(
                dormant = true,
                peripheral = false,
                hasTexture = true,
                elapsedNanos = longAgo,
                framesSinceLastRaster = longAgo,
            ),
        )
    }

    @Test
    fun `休眠窗即使还没有贴图也不画`() {
        // 休眠窗不存在"首帧必须有图"的理由：醒来那一轮会重新判一次，
        // 而这一轮画出来的图 Portal 一关就没人看。
        assertEquals(
            SurfaceRasterDecision.SKIP_DORMANT,
            surfaceRasterDecision(
                dormant = true,
                peripheral = true,
                hasTexture = false,
                elapsedNanos = longAgo,
                framesSinceLastRaster = longAgo,
            ),
        )
    }

    @Test
    fun `外周窗时间与隔帧都要满足才画`() {
        // 时间没到（400 ms 门槛）⇒ 节流
        assertEquals(
            SurfaceRasterDecision.THROTTLE_PERIPHERAL,
            surfaceRasterDecision(
                dormant = false,
                peripheral = true,
                hasTexture = true,
                elapsedNanos = SURFACE_VIEW_PERIPHERAL_INTERVAL_NANOS - 1L,
                framesSinceLastRaster = 100L,
            ),
        )
        // 时间到了但只隔了 1 帧 ⇒ 仍然节流（慢帧设备靠这条省下来）
        assertEquals(
            SurfaceRasterDecision.THROTTLE_PERIPHERAL,
            surfaceRasterDecision(
                dormant = false,
                peripheral = true,
                hasTexture = true,
                elapsedNanos = longAgo,
                framesSinceLastRaster = SURFACE_VIEW_PERIPHERAL_FRAME_GAP - 1L,
            ),
        )
        // 两条都满足 ⇒ 画
        assertEquals(
            SurfaceRasterDecision.DRAW,
            surfaceRasterDecision(
                dormant = false,
                peripheral = true,
                hasTexture = true,
                elapsedNanos = SURFACE_VIEW_PERIPHERAL_INTERVAL_NANOS,
                framesSinceLastRaster = SURFACE_VIEW_PERIPHERAL_FRAME_GAP,
            ),
        )
    }

    @Test
    fun `注视窗只按最小间隔抽帧`() {
        assertEquals(
            SurfaceRasterDecision.THROTTLE_CADENCE,
            surfaceRasterDecision(
                dormant = false,
                peripheral = false,
                hasTexture = true,
                elapsedNanos = SURFACE_VIEW_MIN_INTERVAL_NANOS - 1L,
                framesSinceLastRaster = longAgo,
            ),
        )
        assertEquals(
            SurfaceRasterDecision.DRAW,
            surfaceRasterDecision(
                dormant = false,
                peripheral = false,
                hasTexture = true,
                elapsedNanos = SURFACE_VIEW_MIN_INTERVAL_NANOS,
                framesSinceLastRaster = longAgo,
            ),
        )
    }

    @Test
    fun `还没出过图的窗必须立刻画`() {
        // 空窗面比"多画一次"糟糕得多：时间判据对一次都没画过的窗没有意义。
        listOf(false, true).forEach { peripheral ->
            assertEquals(
                "peripheral=$peripheral 时首帧必须立刻画",
                SurfaceRasterDecision.DRAW,
                surfaceRasterDecision(
                    dormant = false,
                    peripheral = peripheral,
                    hasTexture = false,
                    elapsedNanos = 0L,
                    framesSinceLastRaster = 0L,
                ),
            )
        }
    }
}
