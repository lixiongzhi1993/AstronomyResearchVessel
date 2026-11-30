package com.spacetraveler.surface.tiled

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.surface.TerrainChunkKey
import com.spacetraveler.surface.TerrainStreamRequest
import com.spacetraveler.surface.TerrainStreamState
import com.spacetraveler.surface.TerrainStreamer
import com.spacetraveler.surface.TerrainStreamTick
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 瓦片流的**逐帧追赶仿真**：把真实的 [TiledTerrainPlanner] + 真实的 [TerrainStreamer]
 * 放到同一条时间线上跑，量"移动时有没有露洞、追不追得上"。
 *
 * ## 为什么必须有这一条
 *
 * 规划器的单测只证明"某一帧的计划覆盖球冠"，流式器的单测只证明"槽位守恒"。
 * 两者都没有回答"以 50 m/s 飞过去、每秒 30 帧时，**画面上的地面**还连着吗" ——
 * 而这正是 2026-11-29 用户报的"地形动态加载有问题"。
 *
 * 本测试不碰高度场、不碰平台：块生成用**帧延迟**代替真实耗时（后台线程），
 * 上传按 [TerrainStreamer] 的每帧预算执行。所以它能在任何机器上给出同一个结论。
 *
 * ## 判据
 *
 * - `洞` = 本帧计划里的叶子，此刻既不在画、也没有在画的祖先、也没有在画的**后代**
 *   （更细的块也能把这片地面填满）。三者都没有才是真洞 —— 天空从地缝里透出来。
 * - `滞` = 已由祖先或后代兜底、只是精度不到计划值的叶子数：画面粗一点，不是洞。
 * - `翻转` = 相对上一帧新进入计划的叶子数 —— 它直接决定流式器要建多少块。
 *
 * ## 2026-11-29 的结论（本测试第一次跑出来的东西）
 *
 * 旧配置在 50 m/s 下"上传 40 块 / 归还 41 块"，150 m/s 下"上传 **0** 块"：
 * 不是慢，是**从不显示**。根因是 `onBuildFinished` 只认"本帧计划"，
 * 移动时算完的块 100% 已经出计划，被当场丢弃。
 */
class TiledStreamSimulationTest {

    private val earthRadiusM = 6_371_000.0
    private val earthSeed = -4213041532L
    private val startDirection = DoubleVec3(0.2, 0.3, 0.9).normalized()
    private val eyeAltitudeM = 5.0


    @Test
    fun `修复前后在四档速度上的读数`() {
        val speeds = listOf(0.0, 10.0, 50.0, 150.0)
        val variants =
            listOf(
                Variant("修复前", legacy = true),
                Variant("修好后", legacy = false),
            )
        for (variant in variants) {
            for (speed in speeds) {
                val result = simulate(variant, speed, frames = 300, framesPerSecond = 30.0, buildLatencyFrames = 3)
                println("SIM [${variant.label}] ${speed.toInt()}m/s ${result.describe()}")
            }
        }
    }

    @Test
    fun `滞回与父级兜底各自的贡献`() {
        val variants =
            listOf(
                Variant("无滞回", legacy = false, mergeHoldRatio = 1.0),
                Variant("滞回0_8", legacy = false, mergeHoldRatio = 0.8),
                Variant("滞回0_8无兜底", legacy = false, mergeHoldRatio = 0.8, fallback = false),
            )
        for (variant in variants) {
            for (speed in listOf(10.0, 50.0)) {
                val result = simulate(variant, speed, frames = 300, framesPerSecond = 30.0, buildLatencyFrames = 3)
                println("SIM [${variant.label}] ${speed.toInt()}m/s ${result.describe()}")
            }
        }
    }

    @Test
    fun `槽位与归还预算的余量`() {
        val variants =
            listOf(
                Variant("归还2_槽64", legacy = false, maxEvictionsPerTick = 2),
                Variant("归还1_槽80", legacy = false, slotCapacity = 80),
                Variant("归还2_槽80", legacy = false, maxEvictionsPerTick = 2, slotCapacity = 80),
            )
        for (variant in variants) {
            for (speed in listOf(50.0, 150.0, 300.0)) {
                val result = simulate(variant, speed, frames = 300, framesPerSecond = 30.0, buildLatencyFrames = 3)
                println("SIM [${variant.label}] ${speed.toInt()}m/s ${result.describe()}")
            }
        }
    }

    @Test
    fun `刚拆开的块要退远才允许合并_滞回死区生效`() {
        // 只钉判据本身：`shouldKeepExpanded` 是分裂/合并的唯一入口（规划器里那两档挑选都走它）。
        // 为什么不在整份计划上测：64 槽的计划是"预算打满"的（叶子恒为 63、误差比值远大于 1），
        // 死区在生产里几乎不触发 —— 用整份计划去测只会得到"改目标也不变叶数"的假阴性。
        val settings = TiledPlannerSettings()
        assertTrue("精度不够必须展开", settings.shouldKeepExpanded(ratio = 1.2, wasExpanded = false))
        assertTrue("边界上必须展开", settings.shouldKeepExpanded(ratio = 1.0001, wasExpanded = false))
        assertFalse("够精且没有历史 ⇒ 不展开", settings.shouldKeepExpanded(ratio = 0.95, wasExpanded = false))
        assertTrue("刚拆开、比值仍在死区 ⇒ 保持", settings.shouldKeepExpanded(ratio = 0.95, wasExpanded = true))
        assertTrue("刚拆开、正好在死区下沿 ⇒ 保持", settings.shouldKeepExpanded(ratio = 0.81, wasExpanded = true))
        assertFalse("退出死区 ⇒ 允许合并", settings.shouldKeepExpanded(ratio = 0.79, wasExpanded = true))
        // 关掉滞回（=1.0）时，两者行为一致
        val noHold = TiledPlannerSettings(mergeHoldRatio = 1.0)
        assertFalse(noHold.shouldKeepExpanded(ratio = 0.99, wasExpanded = true))
    }

    /**
     * 跑一段直线飞行。
     *
     * @param speedMps 地面速度（米/秒）
     * @param frames 总帧数
     * @param framesPerSecond 帧率（决定每帧移动距离与令牌桶累积）
     * @param buildLatencyFrames 一块从"提交生成"到"生成完成"的帧延迟
     */
    private fun simulate(
        variant: Variant,
        speedMps: Double,
        frames: Int,
        framesPerSecond: Double,
        buildLatencyFrames: Int,
    ): SimulationResult {
        val planner = TiledTerrainPlanner(variant.settings)
        val streamer =
            TerrainStreamer(
                slotCapacity = variant.slotCapacity,
                maxEvictionsPerTick = variant.maxEvictionsPerTick,
                maxNewChunksPerSecond = variant.newTilesPerSecond,
            )
        /** 块 → 还有几帧生成完。 */
        val building = HashMap<TerrainChunkKey, Int>()
        /** 已交给适配层、下一帧才 replace 完的块。 */
        val uploading = HashSet<TerrainChunkKey>()
        /** 本仿真自己记的在画集合（流式器不暴露集合，只暴露出数）。 */
        val resident = HashSet<TerrainChunkKey>()
        var direction = startDirection
        val up = startDirection
        val helper = if (kotlin.math.abs(up.y) < 0.9) DoubleVec3(0.0, 1.0, 0.0) else DoubleVec3(1.0, 0.0, 0.0)
        val east = DoubleVec3.cross(helper, up).normalized()
        val north = DoubleVec3.cross(up, east).normalized()
        val stepM = speedMps / framesPerSecond
        val samples = ArrayList<FrameSample>(frames)
        var previousLeaves: Set<TerrainChunkKey> = emptySet()
        for (frame in 0 until frames) {
            if (stepM > 0.0) {
                direction = (direction * earthRadiusM + north * stepM).normalized()
            }

            // 上一帧交上去的上传，这一帧算完成（适配层在 tick 之后调 onUploadFinished）
            for (key in uploading.toList()) {
                if (streamer.onUploadFinished(key)) {
                    uploading.remove(key)
                    resident += key
                }
            }
            // 生成完成的块回报
            for ((key, remaining) in building.toList()) {
                val next = remaining - 1
                if (next <= 0) {
                    building.remove(key)
                    streamer.onBuildFinished(key)
                } else {
                    building[key] = next
                }
            }

            val plan =
                planner.plan(
                    bodySeed = earthSeed,
                    bodyRadiusM = earthRadiusM,
                    subPointDirection = direction,
                    eyeAltitudeM = eyeAltitudeM,
                    viewDirection = direction * -1.0,
                    speedMps = speedMps,
                    previousLeaves = previousLeaves,
                )
            val leaves = plan.ranked.map { it.key }
            val protected =
                if (variant.fallback) {
                    TileResidency.protectedAncestors(
                        leaves = leaves,
                        occupiedKeys = resident,
                        isResident = { resident.contains(it) },
                    )
                } else {
                    emptySet()
                }
            val tick =
                streamer.update(
                    TerrainStreamRequest(
                        bodySeed = earthSeed,
                        bodyRadiusM = earthRadiusM,
                        subPointDirection = direction,
                        eyeAltitudeM = eyeAltitudeM,
                        viewDirection = direction * -1.0,
                        deltaSeconds = 1.0 / framesPerSecond,
                        pinnedChunks = protected,
                        externalPlan = plan.ranked,
                    ),
                )
            for (task in tick.uploads) uploading += task.key
            for (task in tick.builds) building[task.key] = buildLatencyFrames
            for (key in tick.evictions) resident.remove(key)

            val leafSet = leaves.toHashSet()
            val flipped = leafSet.count { !previousLeaves.contains(it) }
            previousLeaves = leafSet
            // "看得见的洞"：视锥内、2 km 以内（近景）。远景边缘的缺块会溶进雾里，
            // 近景缺块才是"天光从脚下漏出来"那种。用块心与脚下方向的夹角折算距离。
            val nearVisible =
                plan.ranked
                    .filter { entry ->
                        entry.ringIndex == 0 &&
                            kotlin.math.acos(
                                DoubleVec3.dot(entry.key.centerDirection(), direction).coerceIn(-1.0, 1.0),
                            ) * earthRadiusM <= 2_000.0
                    }
                    .mapTo(HashSet()) { it.key }
            samples += sampleFrame(frame, leaves, flipped, resident, tick, plan, nearVisible)
        }
        return SimulationResult(samples)
    }

    /**
     * 统计一帧的覆盖情况。
     *
     * 一个计划叶子算"被覆盖"只要满足任一条：自己在画 / 某个祖先在画（粗一点）/
     * 某个后代在画（细一点）。三者都没有才是洞 —— 那片地面此刻没有任何几何。
     */
    private fun sampleFrame(
        frame: Int,
        leaves: List<TerrainChunkKey>,
        flipped: Int,
        resident: Set<TerrainChunkKey>,
        tick: TerrainStreamTick,
        plan: TerrainTilePlan,
        nearVisible: Set<TerrainChunkKey>,
    ): FrameSample {
        var holes = 0
        var stale = 0
        var visibleHoles = 0
        val leafSet = leaves.toHashSet()
        // 后代覆盖：在画的块里，祖先链经过某个计划叶子的那些
        val leafWithResidentDescendant = HashSet<TerrainChunkKey>()
        for (key in resident) {
            var ancestor = key.parent()
            while (ancestor != null) {
                if (leafSet.contains(ancestor)) {
                    leafWithResidentDescendant += ancestor
                    break
                }
                ancestor = ancestor.parent()
            }
        }
        for (leaf in leaves) {
            if (resident.contains(leaf)) continue
            var ancestor = leaf.parent()
            var covered = leafWithResidentDescendant.contains(leaf)
            while (!covered && ancestor != null) {
                if (resident.contains(ancestor)) covered = true
                ancestor = ancestor.parent()
            }
            if (!covered) {
                holes++
                if (nearVisible.contains(leaf)) visibleHoles++
            } else {
                stale++
            }
        }
        return FrameSample(
            frame = frame,
            leaves = leaves.size,
            flipped = flipped,
            holes = holes,
            visibleHoles = visibleHoles,
            stale = stale,
            resident = tick.residentChunkCount,
            coverageM = plan.coverageM,
            horizonM = plan.horizonM,
            evictions = tick.evictions.size,
            uploads = tick.uploads.size,
            state = tick.state,
        )
    }

    /**
     * 一个待测方案。
     *
     * @param legacy true = 复现 2026-11-29 之前的生产配置（边长下限 4 m、无滞回、无速度自适应、
     *   准入 8 块/s、无父级兜底），用在对比里当基线
     * @param mergeHoldRatio 滞回比例
     * @param fallback 是否启用父级兜底（`protectedAncestors` → `pinnedChunks`）
     */
    private data class Variant(
        val label: String,
        val legacy: Boolean,
        val mergeHoldRatio: Double = 0.8,
        val fallback: Boolean = true,
        val maxEvictionsPerTick: Int = 1,
        val slotCapacity: Int = TileBudget.SLOT_CAPACITY_TARGET,
    ) {
        val settings: TiledPlannerSettings
            get() =
                if (legacy) {
                    TiledPlannerSettings(
                        minLeafEdgeM = 4.0,
                        leafCrossSeconds = 0.0,
                        mergeHoldRatio = 1.0,
                        maxLeafCount = slotCapacity,
                    )
                } else {
                    TiledPlannerSettings(mergeHoldRatio = mergeHoldRatio, maxLeafCount = slotCapacity)
                }

        val newTilesPerSecond: Double
            get() = if (legacy) 8.0 else TileBudget.DEFAULT_NEW_TILES_PER_SECOND
    }

    /** 一帧的读数。 */
    private data class FrameSample(
        val frame: Int,
        val leaves: Int,
        val flipped: Int,
        val holes: Int,
        val visibleHoles: Int,
        val stale: Int,
        val resident: Int,
        val coverageM: Double,
        val horizonM: Double,
        val evictions: Int,
        val uploads: Int,
        val state: TerrainStreamState,
    )

    /** 一段飞行的汇总。 */
    private data class SimulationResult(val samples: List<FrameSample>) {
        fun describe(): String {
            val steady = samples.drop(60)
            val holeFrames = steady.count { it.holes > 0 }
            val maxHoles = steady.maxOfOrNull { it.holes } ?: 0
            val p95Holes = steady.map { it.holes }.sorted()[((steady.size - 1) * 0.95).toInt()]
            val avgResident = steady.map { it.resident }.average()
            val avgStale = steady.map { it.stale }.average()
            val avgFlipped = steady.map { it.flipped }.average()
            val degraded = steady.count { it.state == TerrainStreamState.DEGRADED }
            val visibleHoleFrames = steady.count { it.visibleHoles > 0 }
            val maxVisibleHoles = steady.maxOfOrNull { it.visibleHoles } ?: 0
            val coverage = steady.map { it.coverageM }.average()
            val horizon = steady.map { it.horizonM }.average()
            return "叶均=${"%.1f".format(steady.map { it.leaves }.average())} " +
                "翻转/frame=${"%.2f".format(avgFlipped)} " +
                "在画均=${"%.1f".format(avgResident)} 滞均=${"%.1f".format(avgStale)} " +
                "有洞帧=$holeFrames/${steady.size} 洞p95=$p95Holes 最多=$maxHoles " +
                "近景洞帧=${visibleHoleFrames} 近景最多=$maxVisibleHoles 降级帧=$degraded " +
                "覆盖=${"%.0f".format(coverage)}/${"%.0f".format(horizon)}m " +
                "上传总=${steady.sumOf { it.uploads }} 归还总=${steady.sumOf { it.evictions }}"
        }
    }
}
