package com.spacetraveler.window.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/**
 * 舷窗窗面「材质键」的契约（纯函数，零 SDK）。
 *
 * ## 为什么要锁这条映射（BUG-0025，2026-11-04 负责人反馈）
 *
 * 窗面换呈现靠"键变了才写材质"。如果房间侧与背面算出**同一个键**，从背面转回房间时
 * 代码会认为"材质已经对了"而跳过写入 —— 窗面永久停在玻璃上，看起来就是
 * "从房间外看了一次舷窗之后，回到房间里窗外也变透明了"。
 *
 * 这条映射是纯函数，能在 JVM 里直接钉死；渲染层只负责按它写 ECS。
 */
class PortholeFaceMaterialKeyTest {

    /**
     * 贴墙舷窗：房间侧与背面必须是**两个不同的键**。
     *
     * 这是整个"背面玻璃"需求的执行前提。一旦两者相等，换侧就不换材质，
     * 房间侧会保留背面的玻璃材质（当年那个 bug 的形态）。
     */
    @Test
    fun `贴墙舷窗房间侧与背面的材质键必须不同`() {
        val roomKey = faceMaterialKeyFor(PortholeVisual.FaceMode.UNIVERSE, viewedFromRoom = true, FillTone.EDITING)
        val backKey = faceMaterialKeyFor(PortholeVisual.FaceMode.UNIVERSE, viewedFromRoom = false, FillTone.EDITING)
        assertNotEquals("房间侧=Portal 星空、背面=玻璃，键不能相同", roomKey, backKey)
    }

    /**
     * 贴墙舷窗的背面与离墙舷窗共用同一份玻璃材质键。
     *
     * 两种情形画的东西完全一样（透明玻璃），共用键可以少写一次 ECS；
     * 这条同时钉住"离墙窗永远是玻璃"这个不可退让的产品规则。
     */
    @Test
    fun `贴墙背面与离墙窗共用玻璃材质的键`() {
        val backKey = faceMaterialKeyFor(PortholeVisual.FaceMode.UNIVERSE, viewedFromRoom = false, FillTone.EDITING)
        val detachedKey = faceMaterialKeyFor(PortholeVisual.FaceMode.DETACHED_GLASS, viewedFromRoom = true, FillTone.EDITING)
        assertEquals("背面与离墙都是玻璃，材质键应一致", detachedKey, backKey)
    }

    /**
     * 离墙舷窗不受观察侧影响：两侧都是玻璃。
     *
     * 负责人明确要求守住"不吸附墙壁时两面透明"这条设计（2026-11-04 原话），
     * 所以这里必须与 `viewedFromRoom` 无关。
     */
    @Test
    fun `离墙舷窗的材质键与观察侧无关`() {
        val roomSide = faceMaterialKeyFor(PortholeVisual.FaceMode.DETACHED_GLASS, viewedFromRoom = true, FillTone.EDITING)
        val backSide = faceMaterialKeyFor(PortholeVisual.FaceMode.DETACHED_GLASS, viewedFromRoom = false, FillTone.EDITING)
        assertEquals("离墙窗两面都是玻璃", roomSide, backSide)
    }

    /**
     * 虚拟舷窗按提示色区分：换状态（编辑 / 已确认）必须换色。
     *
     * 与真实舷窗无关，但同一个键空间里不能和玻璃键撞上，否则真实窗会拿到提示色材质。
     */
    @Test
    fun `虚拟舷窗的键随提示色变化且不与玻璃键相同`() {
        val editing = faceMaterialKeyFor(PortholeVisual.FaceMode.VIRTUAL, viewedFromRoom = true, FillTone.EDITING)
        val confirmed = faceMaterialKeyFor(PortholeVisual.FaceMode.VIRTUAL, viewedFromRoom = true, FillTone.CONFIRMED)
        val glass = faceMaterialKeyFor(PortholeVisual.FaceMode.DETACHED_GLASS, viewedFromRoom = true, FillTone.EDITING)
        assertNotEquals("编辑态与已确认态颜色不同", editing, confirmed)
        assertNotEquals("虚拟窗不能与玻璃共用材质", editing, glass)
        assertNotEquals("虚拟窗不能与玻璃共用材质", confirmed, glass)
    }

    /**
     * 休眠档（视锥 + R 度外）的窗面必须换成**玻璃**键。
     *
     * Portal 关掉之后留下 `PortalMaterial` 会画一块不透明黑底（BUG-0024 根因 B），
     * 休眠窗虽在视野外，但阈值附近来回看时会瞥见它 —— 所以休眠与背面必须同键。
     */
    @Test
    fun `休眠档与背面共用玻璃材质的键`() {
        val dormant =
            faceMaterialKeyFor(
                PortholeVisual.FaceMode.UNIVERSE,
                viewedFromRoom = true,
                tone = FillTone.EDITING,
                activityDormant = true,
            )
        val roomSide =
            faceMaterialKeyFor(
                PortholeVisual.FaceMode.UNIVERSE,
                viewedFromRoom = true,
                tone = FillTone.EDITING,
            )
        val glass =
            faceMaterialKeyFor(
                PortholeVisual.FaceMode.DETACHED_GLASS,
                viewedFromRoom = true,
                tone = FillTone.EDITING,
            )
        assertEquals("休眠窗面 = 玻璃", glass, dormant)
        assertNotEquals("休眠与活跃必须是两个键，否则唤醒时不会换回 Portal 材质", roomSide, dormant)
    }
}
