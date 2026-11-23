package com.spacetraveler.window.session

import com.spacetraveler.window.model.HostPlane
import com.spacetraveler.window.model.PlaneId
import com.spacetraveler.window.model.PortholeRecord
import com.spacetraveler.window.model.PortholeState
import com.spacetraveler.window.model.PortholeStyle
import com.spacetraveler.window.model.FrameColor
import com.spacetraveler.window.model.FrameThickness
import com.spacetraveler.window.shape.HullShape
import com.spacetraveler.window.shape.Point2
import com.spacetraveler.window.shape.polygonArea
import com.spacetraveler.window.shape.polygonCentroid
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 融合规划器的测试。
 *
 * 这里钉住的是需求里最容易做错、又最难在模拟器上用眼睛判断的四条：
 * 1. 只有**吸附在墙上**才能融合（D9）；
 * 2. 融合吃掉的是**整组重叠**的舷窗，不是只吃掉触发的那一扇（D7）；
 * 3. 样式**以真实舷窗为准**（D12）；
 * 4. 融合后重心**出墙**就**拒绝这次融合**（D10 于 2026-11-24 修订：不再产出 `host = null` 的悬空窗）。
 */
class MergePlannerTest {

    /** 一面 4 × 3 m 的墙（平面坐标以墙心为原点）。 */
    private val host = HostPlane(planeId = PlaneId(1), halfWidthM = 2f, halfHeightM = 1.5f)

    /** 另一面墙，用来验证"不同平面不参与融合"。 */
    private val otherHost = HostPlane(planeId = PlaneId(2), halfWidthM = 2f, halfHeightM = 1.5f)

    private fun rectangle(minX: Float, minY: Float, maxX: Float, maxY: Float): List<Point2> = listOf(
        Point2(minX, minY),
        Point2(maxX, minY),
        Point2(maxX, maxY),
        Point2(minX, maxY),
    )

    /** 一个真实舷窗：只有外轮廓。 */
    private fun realRecord(
        id: Long,
        minX: Float,
        minY: Float,
        maxX: Float,
        maxY: Float,
        style: PortholeStyle = PortholeStyle(),
        host: HostPlane? = this.host,
    ): PortholeRecord {
        val outline = rectangle(minX, minY, maxX, maxY)
        return PortholeRecord(
            id = id,
            state = PortholeState.REAL,
            shapes = emptyList(),
            outline = outline,
            style = style,
            host = host,
            anchor = polygonCentroid(outline),
        )
    }

    /** 一个已确定的虚拟舷窗：一个矩形图元。 */
    private fun virtualRecord(
        id: Long,
        minX: Float,
        minY: Float,
        maxX: Float,
        maxY: Float,
        style: PortholeStyle = PortholeStyle(),
        host: HostPlane? = this.host,
        state: PortholeState = PortholeState.CONFIRMED,
    ): PortholeRecord {
        val shape = HullShape.fromPoints(rectangle(minX, minY, maxX, maxY))!!
        return PortholeRecord(
            id = id,
            state = state,
            shapes = listOf(shape),
            outline = emptyList(),
            style = style,
            host = host,
            anchor = shape.centroid,
        )
    }

    @Test
    fun `merging a confirmed virtual into an overlapping real produces the union outline`() {
        val real = realRecord(1, -1f, -0.5f, 0f, 0.5f)
        val virtual = virtualRecord(2, -0.5f, -0.5f, 0.5f, 0.5f)

        val plan = MergePlanner.plan(listOf(real, virtual), triggerId = 2, newId = 9)!!

        assertEquals(setOf(1L, 2L), plan.consumedIds.toSet())
        assertEquals(PortholeState.REAL, plan.mergedRecord.state)
        // 并集 = [-1, 0.5] × [-0.5, 0.5] = 1.5 m²，重心 x = -0.25
        assertEquals(1.5f, polygonArea(plan.mergedRecord.outline), 1e-3f)
        assertEquals(-0.25f, polygonCentroid(plan.mergedRecord.outline).x, 1e-3f)
        assertEquals(host, plan.mergedRecord.host)
    }

    @Test
    fun `the whole connected group is consumed including other real portholes`() {
        // 虚拟 A 与真实 B 重叠、虚拟 A 与虚拟 C 重叠：三扇都要被吃掉
        val realB = realRecord(1, -1f, -0.5f, 0f, 0.5f)
        val virtualA = virtualRecord(2, -0.5f, -0.5f, 0.5f, 0.5f)
        val virtualC = virtualRecord(3, 0.4f, -0.5f, 1.2f, 0.5f)

        val plan = MergePlanner.plan(listOf(realB, virtualA, virtualC), triggerId = 2, newId = 9)!!

        assertEquals(setOf(1L, 2L, 3L), plan.consumedIds.toSet())
        assertEquals(9L, plan.mergedRecord.id)
    }

    @Test
    fun `an editing porthole is not consumed by surprise`() {
        val real = realRecord(1, -1f, -0.5f, 0f, 0.5f)
        val confirmed = virtualRecord(2, -0.5f, -0.5f, 0.5f, 0.5f)
        val stillEditing = virtualRecord(3, 0.2f, -0.5f, 1.2f, 0.5f, state = PortholeState.EDITING)

        val plan = MergePlanner.plan(listOf(real, confirmed, stillEditing), triggerId = 2, newId = 9)!!

        assertEquals(setOf(1L, 2L), plan.consumedIds.toSet())
    }

    @Test
    fun `a floating virtual cannot merge`() {
        val real = realRecord(1, -1f, -0.5f, 0f, 0.5f)
        val floating = virtualRecord(2, -0.5f, -0.5f, 0.5f, 0.5f, host = null)

        assertNull(MergePlanner.plan(listOf(real, floating), triggerId = 2, newId = 9))
    }

    @Test
    fun `an editing trigger cannot merge`() {
        val real = realRecord(1, -1f, -0.5f, 0f, 0.5f)
        val editing = virtualRecord(2, -0.5f, -0.5f, 0.5f, 0.5f, state = PortholeState.EDITING)

        assertNull(MergePlanner.plan(listOf(real, editing), triggerId = 2, newId = 9))
    }

    @Test
    fun `a virtual with no real porthole nearby does not create a real porthole`() {
        val virtualA = virtualRecord(1, -0.5f, -0.5f, 0.5f, 0.5f)
        val virtualB = virtualRecord(2, 0.2f, -0.5f, 1.2f, 0.5f)

        assertNull(MergePlanner.plan(listOf(virtualA, virtualB), triggerId = 2, newId = 9))
    }

    @Test
    fun `a real porthole on another wall plane is not merged`() {
        val realOnOtherWall = realRecord(1, -1f, -0.5f, 0f, 0.5f, host = otherHost)
        val virtualHere = virtualRecord(2, -0.5f, -0.5f, 0.5f, 0.5f)

        assertNull(MergePlanner.plan(listOf(realOnOtherWall, virtualHere), triggerId = 2, newId = 9))
    }

    @Test
    fun `frame style comes from the real porthole not the virtual`() {
        val realStyle = PortholeStyle(FrameThickness.THICK, FrameColor.RED)
        val virtualStyle = PortholeStyle(FrameThickness.THIN, FrameColor.BLUE)
        val real = realRecord(1, -1f, -0.5f, 0f, 0.5f, style = realStyle)
        val virtual = virtualRecord(2, -0.5f, -0.5f, 0.5f, 0.5f, style = virtualStyle)

        val plan = MergePlanner.plan(listOf(real, virtual), triggerId = 2, newId = 9)!!

        assertEquals(realStyle, plan.mergedRecord.style)
    }

    @Test
    fun `among several real portholes the largest area wins the style`() {
        val bigStyle = PortholeStyle(FrameThickness.THICK, FrameColor.WHITE)
        val smallStyle = PortholeStyle(FrameThickness.THIN, FrameColor.RED)
        // 大真实窗在左边，小真实窗在右边，虚拟窗把两者连起来
        val bigReal = realRecord(1, -2.4f, -0.5f, -0.6f, 0.5f, style = bigStyle)
        val smallReal = realRecord(2, 0.6f, -0.5f, 1.4f, 0.5f, style = smallStyle)
        val bridge = virtualRecord(3, -1.2f, -0.5f, 1.2f, 0.5f)

        val plan = MergePlanner.plan(listOf(bigReal, smallReal, bridge), triggerId = 3, newId = 9)!!

        assertEquals(setOf(1L, 2L, 3L), plan.consumedIds.toSet())
        assertEquals(bigStyle, plan.mergedRecord.style)
    }

    @Test
    fun `a merge whose centroid leaves the wall is refused instead of producing a floating window`() {
        // 两个 1 × 1 的窗拼在墙右侧，合起来的重心 x ≈ 2.55，超出 halfWidth = 2
        val real = realRecord(1, 1.8f, 0f, 2.8f, 1f)
        val virtual = virtualRecord(2, 2.3f, 0f, 3.3f, 1f)

        assertNull(MergePlanner.plan(listOf(real, virtual), triggerId = 2, newId = 9))
        assertEquals(
            MergeRefusal.CENTROID_OUT_OF_WALL,
            MergePlanner.refusal(listOf(real, virtual), triggerId = 2),
        )
    }

    @Test
    fun `each refusal reason is reported instead of a silent null`() {
        val real = realRecord(1, -1f, -0.5f, 0f, 0.5f)
        val editing = virtualRecord(2, -0.5f, -0.5f, 0.5f, 0.5f, state = PortholeState.EDITING)
        val floating = virtualRecord(3, -0.5f, -0.5f, 0.5f, 0.5f, host = null)
        val virtualA = virtualRecord(4, -0.5f, -0.5f, 0.5f, 0.5f)
        val virtualB = virtualRecord(5, -0.2f, -0.5f, 0.8f, 0.5f)

        assertEquals(MergeRefusal.TRIGGER_MISSING, MergePlanner.refusal(listOf(real), triggerId = null))
        assertEquals(
            MergeRefusal.TRIGGER_MISSING,
            MergePlanner.refusal(listOf(real), triggerId = 99),
        )
        assertEquals(
            MergeRefusal.TRIGGER_NOT_CONFIRMED,
            MergePlanner.refusal(listOf(real, editing), triggerId = 2),
        )
        assertEquals(
            MergeRefusal.TRIGGER_IS_REAL,
            MergePlanner.refusal(listOf(real, virtualA), triggerId = 1),
        )
        assertEquals(
            MergeRefusal.TRIGGER_FLOATING,
            MergePlanner.refusal(listOf(real, floating), triggerId = 3),
        )
        // 两扇虚拟窗互相重叠、但组内没有真实窗：不凭空造真实窗
        assertEquals(
            MergeRefusal.NO_REAL_MEMBER,
            MergePlanner.refusal(listOf(virtualA, virtualB), triggerId = 4),
        )
    }
}
