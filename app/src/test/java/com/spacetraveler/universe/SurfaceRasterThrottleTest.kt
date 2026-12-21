package com.spacetraveler.universe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.WindowViewport
import com.spacetraveler.porthole.SURFACE_VIEW_MIN_INTERVAL_NANOS
import com.spacetraveler.porthole.SURFACE_VIEW_PERIPHERAL_FRAME_GAP
import com.spacetraveler.porthole.SURFACE_VIEW_PERIPHERAL_INTERVAL_NANOS
import com.spacetraveler.porthole.SurfaceRasterDecision
import com.spacetraveler.porthole.surfaceRasterDecision
import com.spacetraveler.porthole.surfaceRasterHeightPx
import com.spacetraveler.porthole.surfaceRasterInputsOf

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

    @Test
    fun `输入与上一张图相同就整扇跳过`() {
        // BUG-0349：冷进程进 T3 实测 770 ms/帧，`elapsed >= 200 ms` 每帧都成立 ⇒
        // 每帧把全部窗重新光栅化（约 500 ms/帧）⇒ 帧更慢 ⇒ 判据下次更容易成立。
        // 静止悬停时这些重算得到的图**逐像素相同**，唯一能止住的闸就是这一条。
        listOf(false, true).forEach { peripheral ->
            assertEquals(
                "peripheral=$peripheral 时输入未变也必须跳过",
                SurfaceRasterDecision.SKIP_UNCHANGED,
                surfaceRasterDecision(
                    dormant = false,
                    peripheral = peripheral,
                    hasTexture = true,
                    elapsedNanos = longAgo,
                    framesSinceLastRaster = longAgo,
                    inputUnchanged = true,
                ),
            )
        }
    }

    @Test
    fun `输入判据不能盖过没贴图必画`() {
        // 顺序语义：没有图时"输入没变"没有意义（上一张图并不存在），必须先出第一张。
        assertEquals(
            SurfaceRasterDecision.DRAW,
            surfaceRasterDecision(
                dormant = false,
                peripheral = false,
                hasTexture = false,
                elapsedNanos = longAgo,
                framesSinceLastRaster = longAgo,
                inputUnchanged = true,
            ),
        )
    }

    @Test
    fun `输入签名只对量化后的完全相同才判等`() {
        val viewport =
            WindowViewport(
                centerM = DoubleVec3(0.5, -1.0, -4.5),
                rightAxis = DoubleVec3(1.0, 0.0, 0.0),
                upAxis = DoubleVec3(0.0, 1.0, 0.0),
                normalAxis = DoubleVec3(0.0, 0.0, 1.0),
                halfWidthM = 3.45,
                halfHeightM = 1.62,
            )
        val eye = DoubleVec3(0.1, 1.9, -4.6)
        val direction = DoubleVec3(0.0, -1.0, 0.0)
        fun signature(
            eyeM: DoubleVec3 = eye,
            centerDir: DoubleVec3 = direction,
            eyeDistanceM: Double = 6_371_100.0,
        ) = surfaceRasterInputsOf(
            eyeStageM = eyeM,
            viewport = viewport,
            skyToStage = FlightQuat.IDENTITY,
            centerDirectionUnit = centerDir,
            eyeDistanceM = eyeDistanceM,
            radiusM = 6_371_000.0,
        )

        // 1 mm 以内的抖动来自浮点累加，不是真的移动 ⇒ 必须判"未变"
        assertEquals(signature(), signature(eyeM = DoubleVec3(0.1004, 1.9, -4.6)))
        // 真的移动了一厘米 ⇒ 判"变了"（地平线会挪，必须重画）
        assertNotEquals(signature(), signature(eyeM = DoubleVec3(0.11, 1.9, -4.6)))
        // 方向变了同理
        assertNotEquals(
            signature(),
            signature(centerDir = DoubleVec3(0.0001, -1.0, 0.0)),
        )
        // 眼距 / 半径是物理读数：差 1 m 就是另一个高度
        assertNotEquals(signature(), signature(eyeDistanceM = 6_371_101.0))
    }

    @Test
    fun `装配期半分辨率不破坏窗面宽高比`() {
        // 沿用 128 px 时的固定上下限（48–160）会把 0.46 的宽高比夹成 48 行 → 纵向拉伸，
        // 地平线变形。半分辨率时上下限必须同比例缩放。
        val wide = surfaceRasterHeightPx(halfWidthM = 3.45, halfHeightM = 1.62, widthPx = 128)
        val wideHalf = surfaceRasterHeightPx(halfWidthM = 3.45, halfHeightM = 1.62, widthPx = 64)
        assertEquals(60, wide)
        assertEquals(30, wideHalf)
        // 极扁的窗（0.1 的宽高比）会被下限抬到 24 行 —— 与全分辨率时抬到 48 行同一条规则，
        // 半分辨率没有引入新的变形形态（下限本身是"行数太少不值得"的工程取舍，不是几何推导）
        val flatHalf = surfaceRasterHeightPx(halfWidthM = 3.45, halfHeightM = 0.345, widthPx = 64)
        assertEquals(24, flatHalf)
    }
}
