package com.spacetraveler.portal

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 遮罩曲线 `w(d)` 的纯函数锁（方案 §7.5 / P5-1 / 需求 R11）。
 *
 * ## 这里钉的是什么
 *
 * 1. **端点与单调性**：`d ≤ d_far` 必须是 `0`、`d ≥ d_far + fade` 必须是 `1`、中间不许回头；
 * 2. **硬切**：`fade = 0` 时跨过 `d_far` 的那一步必须是阶跃（相邻两点差 `1`），
 *    不许出现"0.3 / 0.7"这类半透明帧 —— 那一帧在画面上就是"门半透明 + 里面很清楚"，
 *    正是 R11 要禁止的形态；
 * 3. **`d_far` 由房间几何来**：比例、上下夹、拿不到时的兜底与来源标记。
 *
 * 断的是数值，不是画面。画面判据（P5-2…P5-4）留在模拟器上跑。
 */
class PortalWindowOcclusionTest {

    /** 浮点容差：`w` 是 0..1 的权重，`1e-6` 远小于任何可见差异。 */
    private val weightTolerance = 1e-6f

    /** 距离容差（米）。 */
    private val distanceTolerance = 1e-9

    @Test
    fun `d_far 以内全开 d_far 以外全遮`() {
        val spec = PortalWindowOcclusion.dFarFor(roomDepthM = 2.4, source = RoomDepthSource.GRID)
        assertEquals(2.4, spec.dFarM, distanceTolerance)

        // 门口（1.2 m）与 d_far 边界本身都必须是 0
        assertEquals(0f, PortalWindowOcclusion.weightAt(0.0, spec), weightTolerance)
        assertEquals(0f, PortalWindowOcclusion.weightAt(1.2, spec), weightTolerance)
        assertEquals(0f, PortalWindowOcclusion.weightAt(spec.dFarM, spec), weightTolerance)

        // 越过一步就是 1（fade = 0 ⇒ 阶跃），远处保持 1
        assertEquals(1f, PortalWindowOcclusion.weightAt(spec.dFarM + 1e-6, spec), weightTolerance)
        assertEquals(1f, PortalWindowOcclusion.weightAt(4.0, spec), weightTolerance)
        assertEquals(1f, PortalWindowOcclusion.weightAt(1_000.0, spec), weightTolerance)
    }

    @Test
    fun `fade 为 0 时跨过 d_far 是阶跃而不是半透明`() {
        val spec = PortalWindowOcclusion.dFarFor(roomDepthM = 2.4, source = RoomDepthSource.GRID)
        val before = PortalWindowOcclusion.weightAt(spec.dFarM - 0.001, spec)
        val after = PortalWindowOcclusion.weightAt(spec.dFarM + 0.001, spec)
        assertEquals(0f, before, weightTolerance)
        assertEquals(1f, after, weightTolerance)
        // 中间不存在任何可取到的半透明值
        assertEquals(1.0f, after - before, weightTolerance)
    }

    @Test
    fun `fade 给正值时是单调的 smoothstep`() {
        val spec = PortalWindowOcclusion.dFarFor(roomDepthM = 2.4, source = RoomDepthSource.GRID)
        val fade = 1.0
        var previous = -1f
        var forward = 0.0
        while (forward <= fade + 1e-9) {
            val weight = PortalWindowOcclusion.weightAt(spec.dFarM + forward, spec, fade)
            assertTrue("w(d) 必须单调不减：d_far+$forward -> $weight", weight >= previous)
            assertTrue("w(d) 必须落在 [0,1]", weight in 0f..1f)
            previous = weight
            forward += 0.05
        }
        assertEquals(0f, PortalWindowOcclusion.weightAt(spec.dFarM, spec, fade), weightTolerance)
        assertEquals(1f, PortalWindowOcclusion.weightAt(spec.dFarM + fade, spec, fade), weightTolerance)
        // smoothstep 在正中间正好是 0.5
        assertEquals(0.5f, PortalWindowOcclusion.weightAt(spec.dFarM + fade / 2, spec, fade), 1e-5f)
    }

    @Test
    fun `d_far 按房间深度现算并夹在上下限内`() {
        // 比例 1:1 ⇒ 房间 4 m 时 d_far = 4 m
        assertEquals(
            4.0,
            PortalWindowOcclusion.dFarFor(4.0, RoomDepthSource.GRID).dFarM,
            distanceTolerance,
        )
        // 房间很浅 ⇒ 顶到下限 1.6 m（门口之前洞就该全开）
        assertEquals(
            PortalWindowOcclusion.D_FAR_MIN_M,
            PortalWindowOcclusion.dFarFor(0.4, RoomDepthSource.PLANE).dFarM,
            distanceTolerance,
        )
        // 房间很深 ⇒ 顶到上限 8.0 m（再远净开口张角已读不出内容）
        assertEquals(
            PortalWindowOcclusion.D_FAR_MAX_M,
            PortalWindowOcclusion.dFarFor(50.0, RoomDepthSource.BOUNDS).dFarM,
            distanceTolerance,
        )
    }

    @Test
    fun `拿不到房间几何时显式落兜底并标注来源`() {
        for (missing in listOf(null, 0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY)) {
            val spec = PortalWindowOcclusion.dFarFor(missing, RoomDepthSource.GRID)
            assertEquals(
                "roomDepth=$missing",
                PortalWindowOcclusion.D_FAR_FALLBACK_M,
                spec.dFarM,
                distanceTolerance,
            )
            assertEquals(RoomDepthSource.FALLBACK, spec.source)
            assertNull("兜底时不该还留着 w_room", spec.roomDepthM)
        }
    }

    @Test
    fun `非有限距离不产生遮罩突变`() {
        val spec = PortalWindowOcclusion.dFarFor(2.4, RoomDepthSource.GRID)
        assertEquals(0f, PortalWindowOcclusion.weightAt(Double.NaN, spec), weightTolerance)
        // 负距离当 0 处理，不许算出离奇的中间值
        assertEquals(0f, PortalWindowOcclusion.weightAt(-3.0, spec), weightTolerance)
    }

    @Test
    fun `describe 的格式固定成验收要 grep 的那一串`() {
        val withRoom = PortalWindowOcclusion.dFarFor(2.4, RoomDepthSource.GRID)
        assertEquals("遮罩 d_far=2.400m 来源=网格 w_room=2.400m", PortalWindowOcclusion.describe(withRoom))
        val fallback = PortalWindowOcclusion.dFarFor(null, RoomDepthSource.GRID)
        assertEquals("遮罩 d_far=2.400m 来源=兜底 w_room=n/a", PortalWindowOcclusion.describe(fallback))
    }
}
