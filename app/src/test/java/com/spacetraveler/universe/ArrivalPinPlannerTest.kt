package com.spacetraveler.universe

import com.spacetraveler.universe.ArrivalBodyAngles
import com.spacetraveler.universe.ArrivalPinPlanner
import com.spacetraveler.universe.RenderBodyKind
import com.spacetraveler.universe.RenderRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **定档名单的规则锁**（BUG-0208 尾巴：伴星也在扑面里换档）。
 *
 * 锁五件事：
 * 1. 中心天体恒钉（哪怕起点 / 终点档相同、哪怕终态角色是 `SALIENT`）；
 * 2. 伴星只在**跨档**时钉（跨档是"纸板长成真球"的判据）；
 * 3. 终态不可见（`AMBIENT`）的伴星不钉（钉了必然在解档那一帧硬切，实测 BUG-0208 尾巴）；
 * 4. 起点角径未知（`NaN`）时按"会跨档"处理（漏钉的代价不对称）；
 * 5. 超过上限时按终点角径从大到小保留，被截掉的记进 `skipped`。
 *
 * 为什么必须锁：定档会**压过预算上限**，名单多一颗就是抵达帧多建一份终态层级；
 * 而漏钉一颗就是扑面中途一次"换脸"。两个方向的错都要能在 JVM 上看出来。
 */
class ArrivalPinPlannerTest {

    private fun body(
        id: String,
        start: Double,
        end: Double,
        role: RenderRole = RenderRole.SECONDARY,
        kind: RenderBodyKind = RenderBodyKind.ROCKY,
        isCenter: Boolean = false,
    ) = ArrivalBodyAngles(
        id = id,
        startHalfAngleDeg = start,
        endHalfAngleDeg = end,
        kind = kind,
        role = role,
        isCenter = isCenter,
    )

    private fun star(
        start: Double = 0.05,
        end: Double = 14.0,
        role: RenderRole = RenderRole.SALIENT,
    ) = body("star", start, end, role, RenderBodyKind.STAR, isCenter = true)

    @Test
    fun `中心天体恒钉`() {
        val plan = ArrivalPinPlanner.plan(listOf(star()))
        assertEquals("中心天体必须在名单里", listOf("star"), plan.requests.map { it.id })
        assertEquals(RenderRole.PRIMARY, plan.requests.first().role)
        assertEquals(0, plan.skipped)

        // 终点与起点同档也要钉：中心天体是扑面主体，规则不为它开例外
        val sameTier = ArrivalPinPlanner.plan(listOf(star(start = 0.6, end = 0.7)))
        assertEquals(listOf("star"), sameTier.requests.map { it.id })
    }

    @Test
    fun `伴星只在跨档时钉`() {
        val plan =
            ArrivalPinPlanner.plan(
                listOf(
                    star(),
                    // 0.02°(POINT) → 3.0°(LOW)：跨两档，必须钉
                    body("crossing", 0.02, 3.0),
                    // 0.02° → 0.03°：同档（POINT），不钉
                    body("steady", 0.02, 0.03),
                    // 0.9°(PLATE) → 1.8°(PLATE)：同档，不钉
                    body("plate-steady", 0.9, 1.8),
                ),
            )
        assertEquals(listOf("star", "crossing"), plan.requests.map { it.id })
        assertEquals(0, plan.skipped)
    }

    @Test
    fun `终态不可见的伴星不钉`() {
        val plan =
            ArrivalPinPlanner.plan(
                listOf(
                    star(),
                    // 跨档但终态在视野外：钉了就会"低模建一整个扑面、解档硬切回光斑"
                    body("behind", 0.02, 2.36, RenderRole.AMBIENT),
                ),
            )
        assertEquals("视野外的伴星不许进名单", listOf("star"), plan.requests.map { it.id })
    }

    @Test
    fun `起点角径未知时按跨档处理`() {
        val plan =
            ArrivalPinPlanner.plan(
                listOf(star(), body("unknown", Double.NaN, 0.7)),
            )
        assertTrue(
            "起点未知必须钉（漏钉会换脸）：${plan.requests.map { it.id }}",
            plan.requests.any { it.id == "unknown" },
        )
    }

    @Test
    fun `超额按终点角径从大到小保留`() {
        // 7 颗伴星全部跨档，终点角径递增；上限 6 含中心 ⇒ 只留角径最大的 5 颗
        val companions = (1..7).map { index -> body("companion-$index", 0.02, 0.6 + index * 0.4) }
        val plan = ArrivalPinPlanner.plan(listOf(star()) + companions)
        assertEquals(ArrivalPinPlanner.MAX_PINNED_BODIES, plan.requests.size)
        assertEquals("第一颗必须是中心天体", "star", plan.requests.first().id)
        assertEquals("被截掉 2 颗", 2, plan.skipped)
        assertFalse(
            "角径最小的那两颗必须被截掉",
            plan.requests.any { it.id == "companion-1" || it.id == "companion-2" },
        )
        assertTrue(plan.requests.any { it.id == "companion-7" })
    }
}
