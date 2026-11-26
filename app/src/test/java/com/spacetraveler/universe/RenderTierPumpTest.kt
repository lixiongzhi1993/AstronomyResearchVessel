package com.spacetraveler.universe

import com.spacetraveler.math.DoubleVec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **渲染分级泵的行为锁**（方案 §10 第 6 步）。
 *
 * 锁五件事：
 * 1. 导航目标当主目标、其余按角径落在贴片 / 光斑；
 * 2. `pipelineCeiling` 把本流水线封在 `PROXY`（`SHELL` / `WORLD` 归 T2 / T3）；
 * 3. 预算上限**只压非主目标**（§4.1 R2）；
 * 4. `OFF` 模式输出空表（R18：完整退回旧判据）；
 * 5. `isArrivalReady` 只在**真实建件**报就位之后为真。
 */
class RenderTierPumpTest {

    /** 正前方（−Z 在本项目是"正前方"；分类只做点积，谁朝哪都一样）。 */
    private val forward = DoubleVec3(0.0, 0.0, -1.0)

    /** 正前方方向。 */
    private val ahead = DoubleVec3(0.0, 0.0, -1.0)

    private fun candidate(
        id: String,
        physicalHalfAngleDegrees: Double,
        direction: DoubleVec3 = ahead,
        kind: RenderBodyKind = RenderBodyKind.ROCKY,
    ) = RenderCandidate(
        id = id,
        direction = direction,
        physicalHalfAngleDegrees = physicalHalfAngleDegrees,
        displayHalfAngleDegrees = physicalHalfAngleDegrees,
        kind = kind,
    )

    private fun input(
        candidates: List<RenderCandidate>,
        navTargetId: String? = null,
        nowSeconds: Double = 1.0,
        deltaSeconds: Double = 0.05,
        arrivalTier: RenderTier = RenderTier.PROXY,
        overBudget: Boolean = false,
        budgetCeiling: RenderTier? = null,
        arrivalSecondsLeft: Double? = null,
    ) = RenderTierFrameInput(
        nowSeconds = nowSeconds,
        deltaSeconds = deltaSeconds,
        candidates = candidates,
        forward = forward,
        navTargetId = navTargetId,
        loadEstimateSeconds = 4.0,
        arrivalTier = arrivalTier,
        overBudget = overBudget,
        budgetCeiling = budgetCeiling,
        arrivalSecondsLeft = arrivalSecondsLeft,
    )

    /** 导航目标是主目标；团内成员（0.7–1.5°）落在贴片以下，永远不升模型。 */
    @Test
    fun `导航目标为主且团内成员只到贴片`() {
        val pump = RenderTierPump()
        val output =
            pump.update(
                input(
                    candidates =
                        listOf(
                            candidate("nav", 20.0),
                            candidate("member-a", 0.7),
                            candidate("member-b", 1.5),
                        ),
                    navTargetId = "nav",
                ),
            )
        assertEquals("导航目标必须是主目标", "nav", output.primaryId)
        assertEquals(RenderRole.PRIMARY, output.roleOf("nav"))
        assertTrue(
            "团内成员（0.7°）不许升到 LOW：" + output.tierOf("member-a"),
            output.tierOf("member-a")!!.ordinal <= RenderTier.PLATE.ordinal,
        )
        assertTrue(
            "团内成员（1.5°）不许升到 LOW：" + output.tierOf("member-b"),
            output.tierOf("member-b")!!.ordinal <= RenderTier.PLATE.ordinal,
        )
    }

    /** 本流水线封顶 `PROXY`：主目标 80° 也只报 `PROXY`（`SHELL` 归 T2 曲壳带）。 */
    @Test
    fun `流水线封顶球面代理`() {
        val pump = RenderTierPump()
        val output = pump.update(input(listOf(candidate("nav", 80.0)), navTargetId = "nav"))
        assertEquals(RenderTier.PROXY, output.tierOf("nav"))
    }

    /** 预算上限只压非主目标：主目标保持球面代理，次目标降到贴片。 */
    @Test
    fun `预算上限不压主目标`() {
        val pump = RenderTierPump()
        // 3 s 滞回：连续超预算 3 s 才下压
        var output =
            pump.update(
                input(
                    candidates = listOf(candidate("nav", 20.0), candidate("side", 20.0)),
                    navTargetId = "nav",
                    overBudget = true,
                    budgetCeiling = RenderTier.PLATE,
                ),
            )
        var index = 0
        while (index < 70) {
            index++
            output =
                pump.update(
                    input(
                        candidates = listOf(candidate("nav", 20.0), candidate("side", 20.0)),
                        navTargetId = "nav",
                        overBudget = true,
                        budgetCeiling = RenderTier.PLATE,
                    ),
                )
        }
        assertEquals("主目标永不受预算约束", RenderTier.PROXY, output.tierOf("nav"))
        assertEquals("次目标必须被压到预算上限", RenderTier.PLATE, output.tierOf("side"))
    }

    /** `OFF` 模式输出空表：调用方按旧判据画（R18）。 */
    @Test
    fun `关闭模式输出空表`() {
        val pump = RenderTierPump()
        pump.mode = RenderTierPump.Mode.OFF
        val output = pump.update(input(listOf(candidate("nav", 20.0)), navTargetId = "nav"))
        assertTrue("OFF 下不应有任何层级", output.tiers.isEmpty())
        assertNull("OFF 下不该回答入场就位", pump.isArrivalReady("nav"))
    }

    /** 入场就位只认**真实建件**：没报 `reportDrawn` 之前必须为 false。 */
    @Test
    fun `入场就位只认真实建件`() {
        val pump = RenderTierPump()
        pump.update(
            input(
                candidates = listOf(candidate("nav", 20.0)),
                navTargetId = "nav",
                arrivalTier = RenderTier.PROXY,
            ),
        )
        assertFalse("还没报就位时不能说已就位", pump.isArrivalReady("nav") == true)
        pump.reportDrawn("nav", RenderTier.PROXY, 2.0)
        assertTrue("报了就位之后必须为真", pump.isArrivalReady("nav") == true)
    }

    /** `TIER-SWITCH` 只在变化时打，且带 `θ_phys` / `θ_disp` 两个值（R17）。 */
    @Test
    fun `层级切换探针只在变化时打`() {
        val pump = RenderTierPump()
        pump.update(input(listOf(candidate("nav", 20.0)), navTargetId = "nav"))
        // 首帧没有"变化"可打（没有上一档）
        val firstLines = pump.drainLogLines().filter { it.startsWith("TIER-SWITCH:") }
        assertTrue("首帧不该有 TIER-SWITCH：$firstLines", firstLines.isEmpty())
        // 角径跨过 60° → PROXY→PROXY（被 pipelineCeiling 封住）不产生切换
        pump.update(input(listOf(candidate("nav", 80.0)), navTargetId = "nav", nowSeconds = 2.0))
        assertTrue(
            "封顶后不产生切换",
            pump.drainLogLines().none { it.startsWith("TIER-SWITCH:") },
        )
        // 掉到 0.3°（BLOB）→ 产生一次切换，并且两个角度都打
        pump.update(input(listOf(candidate("nav", 0.3)), navTargetId = "nav", nowSeconds = 3.0))
        // 需要跨过降档滞回（1 s 停留 + 阈值），跑几帧
        var now = 3.0
        repeat(40) {
            now += 0.1
            pump.update(input(listOf(candidate("nav", 0.3)), navTargetId = "nav", nowSeconds = now))
        }
        val switch = pump.drainLogLines().firstOrNull { it.startsWith("TIER-SWITCH:") }
        assertTrue("降档必须打 TIER-SWITCH", switch != null)
        assertTrue("必须带 θ_phys：$switch", switch!!.contains("θ_phys="))
        assertTrue("必须带 θ_disp：$switch", switch.contains("θ_disp="))
    }

    /**
     * 未接线（`buildsPerTier = false`）时：分级照常输出，但**不进队列**，
     * 就位问题一律交回数据层（方案 §15.3 S3 的锁）。
     *
     * 为什么必须锁：没有建件器时队列会永久停在 `BUILDING`（实测 32 s 不动），
     * 而 `isArrivalReady` 会一直回答 `false` —— 抵达门被永久判成"未就位"。
     */
    @Test
    fun `未接线时分级照常但不进队列且就位交回数据层`() {
        val pump = RenderTierPump(buildsPerTier = false)
        val output = pump.update(input(listOf(candidate("nav", 20.0)), navTargetId = "nav"))
        assertEquals("分级必须照常输出", RenderTier.PROXY, output.tierOf("nav"))
        assertNull("就位必须交回数据层", pump.isPrimaryArrivalReady())
        assertNull("单目标查询也要交回数据层", pump.isArrivalReady("nav"))
        pump.reportDrawn("nav", RenderTier.PROXY, 2.0)
        assertNull("未接线时报告就位不该改变状态", pump.isPrimaryArrivalReady())
        assertTrue("读数必须写清未接线：${pump.describe()}", pump.describe().contains("未接线"))
    }

    /** 入场级别降一档会改写主目标的队列请求（§6.3 ③）。 */
    @Test
    fun `降级主目标入场级别`() {
        val pump = RenderTierPump()
        pump.update(
            input(
                candidates = listOf(candidate("nav", 20.0)),
                navTargetId = "nav",
                arrivalTier = RenderTier.PROXY,
            ),
        )
        val next = pump.degradePrimaryArrivalTier(RenderTier.LOW, nowSeconds = 2.0)
        assertEquals(RenderTier.LOW, next)
        val line = pump.drainLogLines().firstOrNull { it.startsWith("LOAD-DEGRADE:") }
        assertTrue("降级必须留痕：$line", line != null && line.contains("入场级别"))
    }

    /**
     * 装配窗口冻结（方案 §16.3）：抵达剩余 ≤ 2 s + 1 帧时，主目标计划锁为**已画层级**。
     *
     * 为什么锁"已画"而不是"目标"：锁本身必须对画面零影响。这里已画 `PLATE`、目标 `PROXY`，
     * 冻结后计划必须是 `PLATE`；改成 `PROXY` 就会在表演尾巴上再请求一次换件。
     */
    @Test
    fun `抵达尾段把主目标计划锁为已画层级`() {
        val pump = RenderTierPump()
        pump.update(
            input(
                candidates = listOf(candidate("nav", 20.0)),
                navTargetId = "nav",
                arrivalSecondsLeft = 5.0,
            ),
        )
        pump.reportDrawn("nav", RenderTier.PLATE, nowSeconds = 2.0)
        val frozen =
            pump.update(
                input(
                    candidates = listOf(candidate("nav", 20.0)),
                    navTargetId = "nav",
                    nowSeconds = 2.1,
                    arrivalSecondsLeft = 2.0,
                ),
            )
        assertEquals("冻结后计划必须等于已画层级", RenderTier.PLATE, frozen.tierOf("nav"))
        val lines = pump.drainLogLines()
        assertTrue(
            "必须留装配行：$lines",
            lines.any { it.startsWith("ASSEMBLY: ") },
        )
    }

    /** 不传 `arrivalSecondsLeft`（旧调用方）时，输出与改动前逐值一致且没有 ASSEMBLY 行。 */
    @Test
    fun `不带抵达剩余秒时装配窗口不介入`() {
        val pump = RenderTierPump()
        val output = pump.update(input(listOf(candidate("nav", 20.0)), navTargetId = "nav"))
        assertEquals(RenderTier.PROXY, output.tierOf("nav"))
        val lines = pump.drainLogLines()
        assertTrue("旧调用方不该看到装配日志：$lines", lines.none { it.startsWith("ASSEMBLY: ") })
    }
}
