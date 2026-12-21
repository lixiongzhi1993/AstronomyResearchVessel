package com.spacetraveler.universe

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.universe.ArrivalPinRequest
import com.spacetraveler.universe.RenderBodyKind
import com.spacetraveler.universe.RenderCandidate
import com.spacetraveler.universe.RenderRole
import com.spacetraveler.universe.RenderTier
import com.spacetraveler.universe.RenderTierFrameInput
import com.spacetraveler.universe.RenderTierPump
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
     * 抵达帧定档（BUG-0208 方案 A+）：定档之后，主星层级**不随本帧角径变化**。
     *
     * 为什么必须锁：抵达帧 `arrivedBodies` 摆在扑面**远点**（恒星半角约 0.05°），
     * 按本帧角径只会得到贴片；整段 5 s 扑面里这颗星被拉大成一张纸板，到扑面结束才换成真球，
     * 就是"换脸"。定档输入的是**扑面终点**角径（按它算出来是低模球），所以这里必须报 `LOW`。
     */
    @Test
    fun `抵达帧定档让主星不随本帧角径换档`() {
        val unpinned = RenderTierPump()
        val loose =
            unpinned.update(
                input(listOf(candidate("nav", 0.05, kind = RenderBodyKind.STAR)), navTargetId = "nav"),
            )
        assertTrue(
            "未定档时远点那颗星只能到贴片：" + loose.tierOf("nav"),
            loose.tierOf("nav")!!.ordinal <= RenderTier.PLATE.ordinal,
        )
        val pump = RenderTierPump()
        pump.pinArrivalTarget(
            id = "nav",
            endHalfAngleDeg = 14.0,
            kind = RenderBodyKind.STAR,
            nowSeconds = 1.0,
            durationSeconds = 5.0,
        )
        val pinned =
            pump.update(
                input(
                    listOf(candidate("nav", 0.05, kind = RenderBodyKind.STAR)),
                    navTargetId = "nav",
                    nowSeconds = 1.2,
                ),
            )
        assertEquals("定档后必须按终点角径画低模真球", RenderTier.LOW, pinned.tierOf("nav"))
        val lines = pump.drainLogLines()
        assertTrue(
            "定档必须留痕：$lines",
            lines.any { it.startsWith("ASSEMBLY: 定档") && it.contains("扑面终点") },
        )
    }

    /**
     * 定档到期 / 显式解档后交回常规分级。
     *
     * 解档是**无感**的：扑面结束时那颗星本来就已经长到终态角径，交回分类算出来还是同一档。
     * 这里锁两件事：到期一定解档（不会永久钉住一颗不该钉的星），解档只留一行。
     */
    @Test
    fun `定档到期交回常规分级`() {
        val pump = RenderTierPump()
        pump.pinArrivalTarget(
            id = "nav",
            endHalfAngleDeg = 14.0,
            kind = RenderBodyKind.STAR,
            nowSeconds = 1.0,
            durationSeconds = 5.0,
        )
        pump.update(
            input(
                listOf(candidate("nav", 0.05, kind = RenderBodyKind.STAR)),
                navTargetId = "nav",
                nowSeconds = 2.0,
            ),
        )
        pump.drainLogLines()
        // 到期末帧：解档，并把降档滞回跑完（1 s 停留后才允许降回去）
        var now = 6.1
        var output = pump.update(input(listOf(candidate("nav", 0.05, kind = RenderBodyKind.STAR)), navTargetId = "nav", nowSeconds = now))
        repeat(40) {
            now += 0.1
            output =
                pump.update(
                    input(
                        listOf(candidate("nav", 0.05, kind = RenderBodyKind.STAR)),
                        navTargetId = "nav",
                        nowSeconds = now,
                    ),
                )
        }
        val lines = pump.drainLogLines()
        assertEquals("到期后必须只解一次档", 1, lines.count { it.startsWith("ASSEMBLY: 解档") })
        assertTrue(
            "解档后必须交回分类（回到贴片）：" + output.tierOf("nav"),
            output.tierOf("nav")!!.ordinal <= RenderTier.PLATE.ordinal,
        )
    }

    /** 解档幂等：重复调用只留一行（扑面结束 + 离开行星系可能连着来）。 */
    @Test
    fun `重复解档只留一行`() {
        val pump = RenderTierPump()
        pump.pinArrivalTarget("nav", 14.0, RenderBodyKind.STAR, nowSeconds = 1.0, durationSeconds = 5.0)
        pump.releaseArrivalPin("扑面结束")
        pump.releaseArrivalPin("离开行星系")
        assertEquals(
            "解档必须幂等",
            1,
            pump.drainLogLines().count { it.startsWith("ASSEMBLY: 解档") },
        )
    }

    /**
     * 定档名单里的**伴星**同样生效（BUG-0208 尾巴：41% 的系里至少一颗伴星在扑面里跨档）。
     *
     * 锁三件事：
     * 1. 伴星按**扑面终点**角径定档（0.02° 的当前角径不能把它拉回 `POINT`）；
     * 2. 定档期间跟随角径变化**不产生 `TIER-SWITCH`**（换档被藏进白闪）；
     * 3. 解档日志要写明伴星数量（否则看日志的人会以为只钉了中心天体）。
     */
    @Test
    fun `定档覆盖会跨档的伴星`() {
        val pump = RenderTierPump()
        pump.pinArrivalTargets(
            requests =
                listOf(
                    ArrivalPinRequest(
                        id = "star",
                        endHalfAngleDeg = 14.0,
                        kind = RenderBodyKind.STAR,
                        role = RenderRole.PRIMARY,
                    ),
                    // 0.066°(BLOB) → 3.66°(LOW)：实测星表里最坏的一例
                    ArrivalPinRequest(
                        id = "companion",
                        endHalfAngleDeg = 3.66,
                        kind = RenderBodyKind.ROCKY,
                        role = RenderRole.SECONDARY,
                    ),
                ),
            nowSeconds = 1.0,
            durationSeconds = 5.0,
        )
        pump.update(
            input(
                candidates =
                    listOf(
                        candidate("star", 0.05, kind = RenderBodyKind.STAR),
                        candidate("companion", 0.066),
                    ),
                navTargetId = "star",
                nowSeconds = 1.2,
            ),
        )
        val pinned =
            pump.update(
                input(
                    candidates =
                        listOf(
                            candidate("star", 2.0, kind = RenderBodyKind.STAR),
                            // 扑面中途已经长到 3.0°：按分类本该是 LOW
                            candidate("companion", 3.0),
                        ),
                    navTargetId = "star",
                    nowSeconds = 2.0,
                ),
            )
        assertEquals("伴星必须按终点角径定档为低模", RenderTier.LOW, pinned.tierOf("companion"))
        val lines = pump.drainLogLines()
        assertTrue(
            "伴星定档必须留痕：$lines",
            lines.any { it.startsWith("ASSEMBLY: 定档 伴=companion") },
        )
        assertTrue(
            "伴星定档期间不许有 TIER-SWITCH：$lines",
            lines.none { it.startsWith("TIER-SWITCH:") && it.contains("companion") },
        )
        pump.releaseArrivalPin("扑面结束")
        val release = pump.drainLogLines().first { it.startsWith("ASSEMBLY: 解档") }
        assertTrue("解档必须写伴星数量：$release", release.contains("伴=1"))
    }
}
