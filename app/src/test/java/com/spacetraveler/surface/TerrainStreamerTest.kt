package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T3 流式调度（切片 C 的纯逻辑）的回归锁。
 *
 * ## 为什么这些断言值得写
 *
 * 调度出错时**画面不会报错**：少一块就是"远处突然空一块"，槽位漏归还就是"跑一会儿不出新块"，
 * 重复排同一块就是"后台队列被同一块塞满"。三类都不会抛异常、也不会进 logcat，
 * 只能靠不变式在 JVM 里卡住。所以这里的重点不是"某帧返回了什么"，
 * 而是**任何一帧之后都成立的那几条**：
 *
 * 1. 槽位守恒：`在画 + 在飞 + 待传 + 上传中 + 空闲 = 槽位总数`
 * 2. 每帧预算：生成 / 上传 / 归还各自不超过上限
 * 3. 同一块不重复排（在飞 / 待传 / 上传中 / 在画 四个阶段互斥）
 * 4. 同一输入给同一顺序（同一位置两次 `update` 不产生新任务）
 */
class TerrainStreamerTest {

    private val earthRadiusM = 6_371_000.0
    private val earthSeed = -4213041532L

    /** 一处贴地 9 m 的观察点（天体坐标方向）。 */
    private val groundDirection = DoubleVec3(0.2, 0.3, 0.9)

    // ---------------- 基本状态 ----------------

    @Test
    fun `不在地形带时是空闲且不排任何任务`() {
        val streamer = TerrainStreamer()
        val tick = streamer.update(request(isTerrainEnabled = false))
        assertEquals(TerrainStreamState.IDLE, tick.state)
        assertTrue(tick.builds.isEmpty())
        assertTrue(tick.uploads.isEmpty())
        assertTrue(tick.evictions.isEmpty())
    }

    @Test
    fun `进入地形带后是跟踪状态`() {
        val streamer = TerrainStreamer(slotCapacity = 64)
        val tick = streamer.update(request())
        assertEquals(TerrainStreamState.TRACKING, tick.state)
        assertTrue("第一帧至少要排一块", tick.builds.isNotEmpty())
    }

    @Test
    fun `预热窗口内报预热状态`() {
        val streamer = TerrainStreamer(slotCapacity = 64)
        streamer.warmUp()
        assertEquals(TerrainStreamState.WARMING, streamer.update(request()).state)
        streamer.beginTracking()
        assertEquals(TerrainStreamState.TRACKING, streamer.update(request()).state)
    }

    // ---------------- 每帧预算 ----------------

    @Test
    fun `每帧生成不超过上限_在飞不超过上限`() {
        val streamer = TerrainStreamer(slotCapacity = 64)
        repeat(30) {
            val tick = streamer.update(request())
            assertTrue("单帧生成 ${tick.builds.size} 超过上限", tick.builds.size <= 2)
            assertTrue("在飞 ${streamer.inFlightCount} 超过上限", streamer.inFlightCount <= 3)
        }
    }

    @Test
    fun `每秒新块令牌桶把总量压在预算内`() {
        // 把速率调到 1 块/秒、burst 2 秒 = 2 块，60 帧（1 s）内最多排 2 + 1 = 3 块
        val streamer =
            TerrainStreamer(
                slotCapacity = 64,
                maxNewChunksPerSecond = 1.0,
            )
        var scheduled = 0
        repeat(60) {
            val tick = streamer.update(request(deltaSeconds = 1.0 / 60.0))
            scheduled += tick.builds.size
            // 立即回报完成（留在待传、继续占槽），只观察"新块进入速率"
            tick.builds.forEach { streamer.onBuildFinished(it.key) }
        }
        assertTrue("1 s 内至少应排进一块", scheduled >= 1)
        assertTrue("1 s 内排了 $scheduled 块，超过 burst 2 + 速率 1", scheduled <= 3)
    }

    @Test
    fun `每帧上传不超过一块`() {
        val streamer = TerrainStreamer(slotCapacity = 64)
        fillWithReadyChunks(streamer, frames = 20)
        // 此时待传 ≥ 3；逐帧只应取一块
        repeat(5) {
            val tick = streamer.update(request())
            assertTrue("上传 ${tick.uploads.size} 超过上限 1", tick.uploads.size <= 1)
            tick.uploads.forEach { streamer.onUploadFinished(it.key) }
        }
    }

    // ---------------- 槽位守恒与互斥 ----------------

    @Test
    fun `任何一帧之后槽位守恒`() {
        val streamer = TerrainStreamer()
        repeat(50) { frame ->
            val tick = streamer.update(request(deltaSeconds = 1.0 / 60.0))
            assertSlotInvariant(streamer)
            // 交替"完成一部分、留一部分在飞"，把四个阶段同时占用
            if (frame % 3 == 0) tick.builds.forEach { streamer.onBuildFinished(it.key) }
            if (frame % 2 == 0) tick.uploads.forEach { streamer.onUploadFinished(it.key) }
        }
    }

    @Test
    fun `同一块不会同时出现在两个阶段里`() {
        val streamer = TerrainStreamer(slotCapacity = 64)
        val scheduled = LinkedHashSet<TerrainChunkKey>()
        repeat(40) {
            val tick = streamer.update(request())
            for (build in tick.builds) {
                assertTrue("块 ${build.key.path()} 被重复排入生成", scheduled.add(build.key))
                assertNotNull("排入生成的块必须占着槽", streamer.slotIndexOf(build.key))
            }
            // 只回报完成、不上传：这些块应停在"待传"，不该再被排一次
            tick.builds.forEach { streamer.onBuildFinished(it.key) }
        }
        val tick = streamer.update(request())
        assertTrue("已完成未上传的块不该被重新排入生成", tick.builds.isEmpty())
    }

    @Test
    fun `同一位置连续推进不产生新任务`() {
        val streamer = TerrainStreamer(slotCapacity = 64)
        fillWithReadyChunks(streamer, frames = 60)
        repeat(10) { streamer.update(request()).uploads.forEach { streamer.onUploadFinished(it.key) } }
        val tick = streamer.update(request())
        assertTrue("已装满时不该再排生成", tick.builds.isEmpty())
        assertTrue("已装满时不该再排上传", tick.uploads.isEmpty())
        assertTrue("计划的块都在计划里时不该归还", tick.evictions.isEmpty())
    }

    // ---------------- 降级与优先级 ----------------

    @Test
    fun `计划块数超过槽位时进入降级并冻结最外环`() {
        val capacity = 20
        val streamer = TerrainStreamer(slotCapacity = capacity)
        val tick = streamer.update(request())
        val planTotal =
            TerrainLodPolicy.plan(
                bodySeed = earthSeed,
                bodyRadiusM = earthRadiusM,
                subPointDirection = groundDirection,
                eyeAltitudeM = 9.0,
            ).sumOf { it.chunks.size }
        assertTrue("前提：3 环应超过 $capacity 块，实际 $planTotal", planTotal > capacity)
        assertEquals(capacity, tick.wantedChunkCount)
        assertEquals(planTotal - capacity, tick.droppedByCapacity)
        assertEquals(TerrainStreamState.DEGRADED, tick.state)
    }

    @Test
    fun `槽位够时不是降级状态`() {
        val streamer = TerrainStreamer(slotCapacity = 64)
        val tick = streamer.update(request())
        assertEquals(0, tick.droppedByCapacity)
        assertEquals(TerrainStreamState.TRACKING, tick.state)
    }

    @Test
    fun `注视方向决定同环内先建哪一块`() {
        // 每帧只排一块，看清顺序：近环 9 块之后，远环里"正对视轴"的那块应先于背向的
        val streamer = TerrainStreamer(slotCapacity = 64, maxBuildsPerTick = 1)
        val plan =
            TerrainLodPolicy.plan(earthSeed, earthRadiusM, groundDirection, 9.0)
        val secondRing = plan[1].chunks
        val aimedAt = secondRing.first()
        // 同环内**最背离**视轴的块：与 aimedAt 中心方向夹角最大 = 点积最小
        val awayFrom = secondRing.minByOrNull { chunk ->
            DoubleVec3.dot(chunk.centerDirection(), aimedAt.centerDirection())
        }!!
        val order = ArrayList<TerrainChunkKey>()
        repeat(60) {
            val tick = streamer.update(
                request(
                    deltaSeconds = 1.0,
                    viewDirection = aimedAt.centerDirection(),
                ),
            )
            tick.builds.forEach { order += it.key }
            tick.builds.forEach { streamer.onBuildFinished(it.key) }
        }
        val aimedIndex = order.indexOf(aimedAt)
        val awayIndex = order.indexOf(awayFrom)
        assertTrue("正对视轴的块必须被排进计划", aimedIndex >= 0)
        if (awayIndex >= 0) {
            assertTrue(
                "正对视轴 ($aimedIndex) 应早于背向 ($awayIndex)",
                aimedIndex < awayIndex,
            )
        }
    }

    // ---------------- 失败与丢弃 ----------------

    @Test
    fun `移动一帧后算完的块仍然排进上传_移动时不白做`() {
        val streamer = TerrainStreamer(slotCapacity = 64)
        val tick = streamer.update(request())
        val survivor = tick.builds.first().key
        assertTrue(streamer.onBuildFinished(survivor))

        // 换到星球的另一侧：这块已经不在**本帧**计划里
        val moved = request(subPointDirection = groundDirection * -1.0)
        val after = streamer.update(moved)
        // 但它 1 帧前还被要过（生成延迟的必然产物）：必须照常上传。
        // 判据改成"只认本帧计划"时，移动中每一次生成都会在算完那一刻被丢弃 —— 50 m/s 以上
        // 上传数直接归零、地面全是洞（2026-11-29 `TiledStreamSimulationTest` 实测）。
        assertTrue(
            "最近还要过的块必须排进上传",
            after.uploads.any { it.key == survivor },
        )
    }

    @Test
    fun `久不再需要的在画块最终被归还_槽位不泄漏`() {
        val streamer = TerrainStreamer(slotCapacity = 64)
        val tick = streamer.update(request())
        val victim = tick.builds.first().key
        assertTrue(streamer.onBuildFinished(victim))
        val uploaded = streamer.update(request()).uploads.first()
        assertEquals(victim, uploaded.key)
        assertTrue(streamer.onUploadFinished(victim))
        assertTrue(streamer.isResident(victim))

        // 换到星球另一侧并跑若干帧：它不在计划里，LRU 每帧归还一块，最终必须让出槽位
        val moved = request(subPointDirection = groundDirection * -1.0)
        var frames = 0
        while (streamer.isResident(victim) && frames < 200) {
            streamer.update(moved)
            frames++
        }
        assertFalse("久不再需要的块必须被归还，实际 $frames 帧后仍在画", streamer.isResident(victim))
        assertNull(streamer.slotIndexOf(victim))
    }

    @Test
    fun `生成失败进入冷却_不会每帧重试`() {
        val streamer = TerrainStreamer(slotCapacity = 64, maxBuildsPerTick = 1)
        val first = streamer.update(request()).builds.first().key
        streamer.onBuildFailed(first, retryDelayTicks = 30)

        var retriedAtFrame = -1
        repeat(40) { frame ->
            val tick = streamer.update(request(deltaSeconds = 1.0))
            if (tick.builds.any { it.key == first } && retriedAtFrame < 0) retriedAtFrame = frame
            tick.builds.filter { it.key != first }.forEach { streamer.onBuildFinished(it.key) }
        }
        assertTrue("失败块必须被重试", retriedAtFrame >= 0)
        // 冷却 30 帧：失败发生在 tick 1，最早允许重试是 tick 31 ≈ 循环第 29 帧
        assertTrue("冷却 30 帧内不该重试，实际第 $retriedAtFrame 帧", retriedAtFrame >= 25)
    }

    @Test
    fun `上传失败归还槽位且可重试`() {
        val streamer = TerrainStreamer(slotCapacity = 64, maxBuildsPerTick = 1)
        val key = streamer.update(request()).builds.first().key
        streamer.onBuildFinished(key)
        val upload = streamer.update(request()).uploads.first()
        assertEquals(key, upload.key)
        streamer.onUploadFailed(upload.key, retryDelayTicks = 1)
        assertNull("上传失败必须归还槽位", streamer.slotIndexOf(key))
        assertFalse(streamer.isResident(key))
        // 冷却 1 帧后应能重新排到
        val retried =
            (0 until 3).map { streamer.update(request(deltaSeconds = 1.0)) }
                .any { tick -> tick.builds.any { it.key == key } }
        assertTrue("冷却后应重新排入", retried)
    }

    // ---------------- 离开地形带 ----------------

    @Test
    fun `离开地形带逐帧归还_最终回到空闲`() {
        val streamer = TerrainStreamer(slotCapacity = 32)
        fillWithReadyChunks(streamer, frames = 40)
        assertTrue("前提：应有一些块在画面上", streamer.residentChunkCount > 0)

        var framesToEmpty = 0
        var lastState = TerrainStreamState.EVICTING
        while (framesToEmpty < 200) {
            val tick = streamer.update(request(isTerrainEnabled = false))
            assertSlotInvariant(streamer)
            assertTrue("单帧归还 ${tick.evictions.size} 超过上限 1", tick.evictions.size <= 1)
            lastState = tick.state
            framesToEmpty++
            if (lastState == TerrainStreamState.IDLE) break
        }
        assertEquals("最终必须是空闲", TerrainStreamState.IDLE, lastState)
        assertEquals(0, streamer.residentChunkCount)
        assertEquals("全部槽位都应归还", 32, streamer.freeSlotCount)
    }

    @Test
    fun `移动后旧位置的块被逐帧淘汰_不会一帧清空`() {
        val streamer = TerrainStreamer(slotCapacity = 32)
        fillWithReadyChunks(streamer, frames = 40)
        val residentBefore = streamer.residentChunkCount
        assertTrue(residentBefore > 1)

        // 走到球面上另一处（约 10° 以外，绝对换块）
        val movedDirection = rotateAlongSurface(groundDirection, 1_000_000.0, earthRadiusM)
        var evictedAnyFrameWithMoreThanOne = false
        repeat(3) {
            val tick = streamer.update(request(subPointDirection = movedDirection))
            if (tick.evictions.size > 1) evictedAnyFrameWithMoreThanOne = true
            tick.builds.forEach { streamer.onBuildFinished(it.key) }
            tick.uploads.forEach { streamer.onUploadFinished(it.key) }
        }
        assertFalse("归还必须逐帧进行", evictedAnyFrameWithMoreThanOne)
    }

    // ---------------- 毫米档常驻（M2） ----------------

    /**
     * 常驻块**出了计划也不淘汰**：这正是"薄壳周期性闪"的根因所在。
     *
     * 场景：环数因槽位压力下调（3 环 → 1 环），脚边外层那块滑出计划 ⇒ 旧调度会归还它，
     * 薄壳（贴地薄片）随之销毁、回来时重建 ⇒ 画面上闪一下。常驻集把它钉住。
     */
    @Test
    fun `常驻块出了计划也不归还`() {
        val streamer = TerrainStreamer(slotCapacity = 32)
        fillWithReadyChunks(streamer, frames = 40)
        // 取一块确实在画面上的**外层**块：环数降到 1 之后它一定离开计划
        val outerRingChunk =
            TerrainLodPolicy.plan(earthSeed, earthRadiusM, groundDirection, 9.0)[2].chunks
        val victim = outerRingChunk.firstOrNull { streamer.isResident(it) }
        assertNotNull("前提：外层应已有一块在画面上", victim)

        repeat(5) { frame ->
            val tick = streamer.update(
                request(ringCount = 1, pinnedChunks = setOf(victim!!)),
            )
            assertFalse("常驻块不该出现在归还列表里（第 $frame 帧）", tick.evictions.contains(victim))
            assertTrue("常驻块必须还在画面上（第 $frame 帧）", streamer.isResident(victim))
            assertEquals(1, tick.pinnedChunkCount)
            assertEquals(0, tick.droppedPinnedCount)
            tick.builds.forEach { streamer.onBuildFinished(it.key) }
            tick.uploads.forEach { streamer.onUploadFinished(it.key) }
            assertSlotInvariant(streamer)
        }
    }

    /**
     * 但**离开 T3 时**常驻不许拦路。
     *
     * 这一条是防回归：`leastRecentlyUsedUnwanted` 曾让"离开地形带"卡在 EVICTING 出不来
     * （见 `离开地形带逐帧归还_最终回到空闲`）。若常驻判断写在错误的那个循环里，
     * 状态机会永远回不到 IDLE —— 比少一块严重得多。
     */
    @Test
    fun `离开地形带时常驻不阻止归还`() {
        val streamer = TerrainStreamer(slotCapacity = 16)
        fillWithReadyChunks(streamer, frames = 30)
        val pinned = streamer.residentChunkCount
        assertTrue("前提：应有一些块在画面上", pinned > 0)
        val pinnedKeys = TerrainLodPolicy.plan(earthSeed, earthRadiusM, groundDirection, 9.0)
            .flatMap { it.chunks }
            .filter { streamer.isResident(it) }
            .toSet()

        var state = TerrainStreamState.EVICTING
        repeat(100) {
            val tick = streamer.update(
                request(isTerrainEnabled = false, pinnedChunks = pinnedKeys),
            )
            state = tick.state
            assertSlotInvariant(streamer)
            if (state == TerrainStreamState.IDLE) return@repeat
        }
        assertEquals("常驻集不该让归还卡住", TerrainStreamState.IDLE, state)
        assertEquals(0, streamer.residentChunkCount)
    }

    @Test
    fun `常驻块优先排生成`() {
        // 每帧只排一块：若常驻优先生效，第一块必须是常驻那块（哪怕它是外环的）
        val streamer = TerrainStreamer(slotCapacity = 64, maxBuildsPerTick = 1)
        val plan = TerrainLodPolicy.plan(earthSeed, earthRadiusM, groundDirection, 9.0)
        val far = plan[2].chunks.first()
        val tick = streamer.update(request(pinnedChunks = setOf(far)))
        assertEquals("常驻块必须第一个被生成", far, tick.builds.single().key)
        assertEquals(1, tick.pinnedChunkCount)
    }

    @Test
    fun `常驻点数超过槽位时按地址序截断并记账`() {
        // 槽位只有 4：钉 5 块时前 4 个生效，第 5 个必须记成"弃常驻"（不是静默丢掉）
        val streamer = TerrainStreamer(slotCapacity = 4)
        val plan = TerrainLodPolicy.plan(earthSeed, earthRadiusM, groundDirection, 9.0)
        val keys = plan.flatMap { it.chunks }.take(5).toSet()
        assertEquals("前提：应凑到 5 个不同的块", 5, keys.size)
        val tick = streamer.update(request(pinnedChunks = keys))
        assertEquals(4, tick.pinnedChunkCount)
        assertEquals(1, tick.droppedPinnedCount)
        // 截断也要确定：连续两帧给出同一组生效常驻（日志与单测都能复现）
        val again = streamer.update(request(pinnedChunks = keys))
        assertEquals(tick.pinnedChunkCount, again.pinnedChunkCount)
        assertEquals(tick.droppedPinnedCount, again.droppedPinnedCount)
    }

    // ---------------- 逐环换级（BUG-0350 的 tile 形态） ----------------

    /**
     * 换级时**不许先拆后建**：旧级粗块必须留到新级细块全部上屏。
     *
     * 现场形态（模拟器 / 真机都复现过）：下降越过种子边界 ⇒ 整份计划换地址 ⇒
     * 上一帧在画的块全部"不在计划里" ⇒ 逐帧归还 ⇒ 外围一圈空白，越降越空。
     *
     * 这条测试用"把计划整份换成下一级子块"来复刻那次换地址：
     * 1. 换级第一帧：**一块都不许归还**（那些粗块就是当前唯一画面），且记进兜底计数；
     * 2. 细块陆续上屏后：粗块必须被归还（否则永远多付一遍绘制）。
     */
    @Test
    fun `换级时粗块留到细块上屏_细块到位后才归还`() {
        val streamer = TerrainStreamer(slotCapacity = 32, maxNewChunksPerSecond = 1000.0)
        val coarseKeys =
            listOf(
                TerrainChunkKey(bodySeed = earthSeed, face = 2, level = 10, x = 500, y = 520),
                TerrainChunkKey(bodySeed = earthSeed, face = 2, level = 10, x = 501, y = 520),
                TerrainChunkKey(bodySeed = earthSeed, face = 2, level = 10, x = 500, y = 521),
                TerrainChunkKey(bodySeed = earthSeed, face = 2, level = 10, x = 501, y = 521),
            )
        val coarsePlan = coarseKeys.mapIndexed { index, key -> RankedTerrainChunk(key, index, 0.0) }

        // 阶段一：把粗块全部画出来
        repeat(10) {
            val tick = streamer.update(request(deltaSeconds = 1.0, externalPlan = coarsePlan))
            tick.builds.forEach { streamer.onBuildFinished(it.key) }
            tick.uploads.forEach { streamer.onUploadFinished(it.key) }
        }
        assertEquals("前提：粗块应当全部在画", 4, streamer.residentChunkCount)

        // 阶段二：换级 —— 计划整份换成这四块的子块（地址空间完全不同）
        val fineKeys = coarseKeys.flatMap { it.children() }
        val finePlan = fineKeys.mapIndexed { index, key -> RankedTerrainChunk(key, index, 0.0) }

        val firstSwitchTick = streamer.update(request(deltaSeconds = 1.0, externalPlan = finePlan))
        assertTrue(
            "换级第一帧不许归还任何粗块（它们是当前唯一画面）：${firstSwitchTick.evictions.size} 块被归还",
            firstSwitchTick.evictions.isEmpty(),
        )
        assertEquals(
            "换级第一帧四块粗块都应记进兜底",
            4,
            firstSwitchTick.retainedBackdropCount,
        )
        // 这一帧已经排进后台的细块必须照常回报完成（真实路径里后台一定会回报；
        // 不回报就等于"在飞永不结束"，那是测试自己的错，不是调度器的行为）
        firstSwitchTick.builds.forEach { streamer.onBuildFinished(it.key) }

        // 阶段三：细块陆续生成 / 上屏；期间槽位守恒，粗块最终必须退场
        repeat(40) {
            val tick = streamer.update(request(deltaSeconds = 1.0, externalPlan = finePlan))
            tick.builds.forEach { streamer.onBuildFinished(it.key) }
            tick.uploads.forEach { streamer.onUploadFinished(it.key) }
            assertSlotInvariant(streamer)
        }
        val finalTick = streamer.update(request(deltaSeconds = 1.0, externalPlan = finePlan))
        println(
            "RING-SWITCH 收尾 在画=${streamer.residentChunkCount} 兜底=${finalTick.retainedBackdropCount} " +
                "缺细块=${fineKeys.filter { !streamer.isResident(it) }.map { it.path() }} " +
                "仍在画粗块=${coarseKeys.filter { streamer.isResident(it) }.map { it.path() }} " +
                "计划=${finalTick.wantedChunkCount} 丢=${finalTick.droppedByCapacity}",
        )
        assertEquals(
            "细块全部上屏后粗块必须退场（兜底不是永久占位）",
            0,
            finalTick.retainedBackdropCount,
        )
        assertTrue(
            "最终在画块必须全是细块",
            fineKeys.all { streamer.isResident(it) },
        )
        assertTrue(
            "最终不许再有粗块在画",
            coarseKeys.none { streamer.isResident(it) },
        )
    }

    @Test
    fun `reset 之后槽位全部空闲`() {
        val streamer = TerrainStreamer(slotCapacity = 16)
        fillWithReadyChunks(streamer, frames = 20)
        streamer.reset()
        assertEquals(16, streamer.freeSlotCount)
        assertEquals(0, streamer.residentChunkCount)
        assertEquals(0, streamer.inFlightCount)
        assertEquals(TerrainStreamState.IDLE, streamer.update(request(isTerrainEnabled = false)).state)
    }

    // ---------------- 辅助 ----------------

    private fun request(
        subPointDirection: DoubleVec3 = groundDirection,
        viewDirection: DoubleVec3 = DoubleVec3.ZERO,
        deltaSeconds: Double = 1.0 / 60.0,
        isTerrainEnabled: Boolean = true,
        pinnedChunks: Set<TerrainChunkKey> = emptySet(),
        ringCount: Int = TerrainLodPolicy.RING_COUNT,
        externalPlan: List<RankedTerrainChunk>? = null,
    ): TerrainStreamRequest =
        TerrainStreamRequest(
            bodySeed = earthSeed,
            bodyRadiusM = earthRadiusM,
            subPointDirection = subPointDirection,
            eyeAltitudeM = 9.0,
            viewDirection = viewDirection,
            ringCount = ringCount,
            deltaSeconds = deltaSeconds,
            isTerrainEnabled = isTerrainEnabled,
            pinnedChunks = pinnedChunks,
            externalPlan = externalPlan,
        )

    /**
     * 像适配层那样把流式调度推几帧：生成立即完成、上传立即完成。
     *
     * [deltaSeconds] 用 1 秒而不是 1/60：这里要的是"把画面填满"，不是测速率预算；
     * 速率预算由 `每秒新块令牌桶...` 那一条单独卡。
     */
    private fun fillWithReadyChunks(streamer: TerrainStreamer, frames: Int) {
        repeat(frames) {
            val tick = streamer.update(request(deltaSeconds = 1.0))
            tick.builds.forEach { streamer.onBuildFinished(it.key) }
            tick.uploads.forEach { streamer.onUploadFinished(it.key) }
            assertSlotInvariant(streamer)
        }
    }

    /** 槽位守恒：四个阶段占用 + 空闲 = 总数。任何一条路径漏归还都会在这里炸。 */
    private fun assertSlotInvariant(streamer: TerrainStreamer) {
        val used =
            streamer.residentChunkCount +
                streamer.inFlightCount +
                streamer.pendingUploadCount +
                streamer.uploadingCount
        assertEquals(
            "槽位不守恒：在画 ${streamer.residentChunkCount} + 在飞 ${streamer.inFlightCount} + " +
                "待传 ${streamer.pendingUploadCount} + 上传中 ${streamer.uploadingCount} + " +
                "空闲 ${streamer.freeSlotCount} ≠ ${streamer.slotCapacity}",
            streamer.slotCapacity,
            used + streamer.freeSlotCount,
        )
    }

    /** 沿大圆把方向前进 [distanceM]：只用于测试。 */
    private fun rotateAlongSurface(
        direction: DoubleVec3,
        distanceM: Double,
        radiusM: Double,
    ): DoubleVec3 {
        val angle = distanceM / radiusM
        val candidate = DoubleVec3.cross(direction, DoubleVec3(0.0, 1.0, 0.0))
        val tangent =
            (if (candidate.length() < 1e-6) {
                DoubleVec3.cross(direction, DoubleVec3(0.0, 0.0, 1.0))
            } else {
                candidate
            }).normalized()
        return (direction * kotlin.math.cos(angle) + tangent * kotlin.math.sin(angle)).normalized()
    }
}
