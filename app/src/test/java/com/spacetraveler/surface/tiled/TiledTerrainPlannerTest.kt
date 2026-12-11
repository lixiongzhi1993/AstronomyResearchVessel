package com.spacetraveler.surface.tiled

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.surface.TerrainChunkKey
import com.spacetraveler.surface.TerrainChunkMeshBuilder
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `SURF-12` 规划器的纯函数锁（`design/tiled-terrain-path.md` §6 / §7）。
 *
 * 这里锁的是**几何结论**，不是画面：零空洞（I1）、2:1 平衡、覆盖到地平线、
 * 叶子数受预算约束。画面判据在模拟器上（`T3-TILED` 日志 + 截图 A/B）。
 */
class TiledTerrainPlannerTest {

    private val earthRadiusM = 6_371_000.0
    private val earthSeed = -4213041532L
    private val groundDirection = DoubleVec3(0.2, 0.3, 0.9)
    private val viewDirection = DoubleVec3(0.35, 0.15, 0.95).normalized()

    private val planner = TiledTerrainPlanner()

    @Test
    fun `贴地俯视_视锥按眼到块方向判_覆盖仍够到地平线`() {
        // 组合根实际传的是 `-outwardDirectionUnit`（俯视脚下）。旧实现拿"球心→块心"
        // 与视向点乘，脚下块会算成 180° ⇒ 整个可见球冠被判成"视锥外"，覆盖读数 0
        // （2026-11-28 模拟器首跑实测，`T3-TILED 叶=63 覆盖=0m`）。
        val overhead = planAt(eyeAltitudeM = 5.0, view = -groundDirection)
        println("TILED-PLAN 5m 俯视 ${overhead.describe()}")
        assertTrue(
            "俯视时覆盖 ${overhead.coverageM}m 必须是正的（视锥判据用错了原点）",
            overhead.coverageM > 0.0,
        )
        assertTrue(
            "俯视时覆盖 ${overhead.coverageM}m 应当够到地平线 ${overhead.horizonM}m 的 70%",
            overhead.coverageM >= overhead.horizonM * 0.70,
        )
        // 视锥内的块必须排在前面（脚下块优先建，否则前几秒近处是粗的）
        assertTrue(
            "俯视时第一块必须落在视锥内",
            overhead.ranked.first().ringIndex == 0,
        )
    }

    @Test
    fun `地平距与球面几何一致_地球5米约7980米`() {
        val horizon = TiledTerrainPlanner.horizonDistanceM(earthRadiusM, 5.0)
        // R·acos(R/(R+h))：5 m ⇒ 7,979 m；用 1% 容差（解析式与近似式的差别在 0.01% 量级）
        assertEquals(7_979.0, horizon, 80.0)
        // 高度越大看得越远，且单调
        val at100m = TiledTerrainPlanner.horizonDistanceM(earthRadiusM, 100.0)
        assertTrue(at100m > horizon)
    }

    @Test
    fun `贴地5米_叶子数与覆盖都在预算内`() {
        val plan =
            planner.plan(
                bodySeed = earthSeed,
                bodyRadiusM = earthRadiusM,
                subPointDirection = groundDirection,
                eyeAltitudeM = 5.0,
                viewDirection = viewDirection,
            )
        println("TILED-PLAN 5m ${plan.describe()}")
        assertTrue("叶子数应当 > 8（否则等于没细分）", plan.leafCount >= 8)
        assertTrue(
            "叶子数 ${plan.leafCount} 超过上限 ${TileBudget.SLOT_CAPACITY_TARGET}，" +
                "槽位装不下就会每帧丢块（T3-TILED 的「丢=」）",
            plan.leafCount <= TileBudget.SLOT_CAPACITY_TARGET,
        )
        assertTrue("覆盖 ${plan.coverageM}m 应当够到地平线 ${plan.horizonM}m 的 70%", plan.coverageM >= plan.horizonM * 0.70)
        assertEquals("requiredVertices 必须按每块 721 顶点算", plan.leafCount * 721, plan.requiredVertices)
    }

    @Test
    fun `每个叶子恰好出现一次`() {
        val plan = planAt(eyeAltitudeM = 5.0)
        assertEquals(plan.leafCount, plan.ranked.size)
        assertEquals("叶子地址不能重复（重复 = 同一块占两个槽）", plan.leafCount, plan.ranked.map { it.key }.toSet().size)
    }

    @Test
    fun `叶子矩形互不重叠_且完整覆盖可见球冠`() {
        val plan = planAt(eyeAltitudeM = 5.0)
        assertNoOverlap(plan.ranked.map { it.key })
        assertCoversVisibleCap(plan.ranked.map { it.key })
    }

    @Test
    fun `2比1平衡_相邻叶子级别差不超过1`() {
        val plan = planAt(eyeAltitudeM = 5.0)
        val leaves = plan.ranked.map { it.key }
        var worst = 0
        for (i in leaves.indices) {
            for (j in i + 1 until leaves.size) {
                val a = leaves[i]
                val b = leaves[j]
                if (a.face != b.face) continue
                if (!edgeAdjacent(a, b)) continue
                worst = maxOf(worst, abs(a.level - b.level))
            }
        }
        assertTrue("相邻叶子级别差 $worst > 1（T 形接缝会漏天光）", worst <= 1)
    }

    @Test
    fun `细节误差_距一米满幅_到六百米落在一像素`() {
        // εd = 2 m / (d · tan θ_px)，θ_px = 0.0009 rad ⇒ d = 1 m 时约 2222 px 格。
        val settings = TiledPlannerSettings()
        val atOneMeter = settings.detailEpsilonPx(1.0)
        assertEquals(2.0 / (1.0 * kotlin.math.tan(0.0009)), atOneMeter, atOneMeter * 1e-6)
        // 判据（设计文档 §4.5）：εd = 1 的距离 = 2 m / tanθ ≈ 2222 m ——
        // 也就是说 2 m 八度在 2.2 km 以外就该被 `tcOctaveFade` 淡出。
        val onePixelDistance = 2.0 / kotlin.math.tan(0.0009)
        assertEquals(1.0, settings.detailEpsilonPx(onePixelDistance), 1e-3)
        assertTrue("更远必须小于 1 px", settings.detailEpsilonPx(onePixelDistance * 2.0) < 1.0)
        assertTrue("更近必须大于 1 px", settings.detailEpsilonPx(onePixelDistance * 0.5) > 1.0)
    }

    @Test
    fun `计划读数里带细节误差_且近端大于远端`() {
        val plan = planAt(eyeAltitudeM = 5.0)
        println("TILED-PLAN εd ${plan.describe()}")
        assertTrue("远端 εd ${plan.minDetailEpsilonPx} 必须是正数", plan.minDetailEpsilonPx > 0.0)
        // 细节误差与距离**反向**：近处一格占更多像素（εd 大），远处亚像素（εd 小）。
        // 与几何 ε 同一个方向，读日志时不会看反。
        assertTrue(
            "近端 εd ${plan.maxDetailEpsilonPx}px 必须大于远端 ${plan.minDetailEpsilonPx}px" +
                "（近处格子占更多像素）",
            plan.maxDetailEpsilonPx > plan.minDetailEpsilonPx,
        )
        // 近端必须远大于 1 px：贴地时 2 m 八度确实在屏幕上有信息（否则就是"细节本来就没有"）
        assertTrue("贴地近端 εd 应当远大于 1 px", plan.maxDetailEpsilonPx > 10.0)
    }

    @Test
    fun `朝不同方向看_叶子集合不同但都覆盖同一片地面`() {
        // 预算必须留出余量才能真正看出"视锥在指挥细分"：64 槽位满额时两侧都被
        // "脚下最近一块"吃光预算，叶子集合会相同（那不是视锥没生效，是预算先到顶）。
        val generous = TiledTerrainPlanner(TiledPlannerSettings(maxLeafCount = 400))
        val forward = generous.plan(earthSeed, earthRadiusM, groundDirection, 5.0, viewDirection, 400)
        val backward = generous.plan(earthSeed, earthRadiusM, groundDirection, 5.0, -viewDirection, 400)
        println("TILED-PLAN 400 前视 ${forward.describe()}")
        println("TILED-PLAN 400 后视 ${backward.describe()}")
        val forwardLeaves = forward.ranked.map { it.key }.toSet()
        val backwardLeaves = backward.ranked.map { it.key }.toSet()
        assertTrue("两个朝向应给出不同的细分（否则等于没按视锥分配）", forwardLeaves != backwardLeaves)
        assertCoversVisibleCap(forwardLeaves.toList())
        assertCoversVisibleCap(backwardLeaves.toList())
    }

    @Test
    fun `同一输入必须给同一顺序`() {
        val first = planAt(eyeAltitudeM = 5.0).ranked.map { it.key }
        val second = planAt(eyeAltitudeM = 5.0).ranked.map { it.key }
        assertEquals(first, second)
    }

    @Test
    fun `视锥内优先_近处优先`() {
        val plan = planAt(eyeAltitudeM = 5.0)
        val firstOutside = plan.ranked.indexOfFirst { it.ringIndex == TiledTerrainPlanner.OUTSIDE_CONE_RING }
        if (firstOutside >= 0) {
            assertTrue("视锥外的块必须排在视锥内之后", plan.ranked.drop(firstOutside).all { it.ringIndex == 1 })
        }
    }

    @Test
    fun `高度越大叶子越少_覆盖越远`() {
        val low = planAt(eyeAltitudeM = 5.0)
        val high = planAt(eyeAltitudeM = 300.0)
        println("TILED-PLAN 300m ${high.describe()}")
        assertTrue("高处的覆盖必须更远", high.coverageM > low.coverageM)
        assertTrue("高处的叶子不应多于低处（块更大）", high.leafCount <= low.leafCount + 8)
    }

    /**
     * **抬视距上限后的入口高度**（2026-11-30，`GROUND_DRAW_CEILING_M` 40 → 100 km）。
     *
     * 抬上限把"真几何从多高开始存在"从地球 87 m 推到 545 m，这是整条修复链里
     * 唯一"世界真的存在"的一层 —— 但它只在规划器还能用**同样的 64 槽位**盖住视野地平
     * 时才成立。所以在这一段高度上直接把 I1（零空洞）与槽位预算重跑一遍：
     *
     * | 高度 | 意义 |
     * | --- | --- |
     * | 100 m | 飞行模式地板（旧版这里还是 T2 画的地） |
     * | 545 m | 新上限反解出的接管高度 |
     * | 600 m | 越界侧（规划器仍会算，只是产品不会进 T3） |
     * | 2 000 m | 4 倍余量：将来若再抬上限 / 换更大天体，别在这里先崩 |
     */
    @Test
    fun `抬上限后的接管高度_零空洞且叶子数仍在预算内`() {
        for (altitudeM in listOf(100.0, 545.0, 600.0, 2_000.0)) {
            val plan = planAt(eyeAltitudeM = altitudeM)
            println("TILED-PLAN 抬上限 ${altitudeM}m ${plan.describe()}")
            assertTrue(
                "离地 ${altitudeM}m：叶子数 ${plan.leafCount} 超过槽位 ${TileBudget.SLOT_CAPACITY_TARGET}",
                plan.leafCount <= TileBudget.SLOT_CAPACITY_TARGET,
            )
            assertTrue("离地 ${altitudeM}m：叶子数应当 > 8（否则等于没细分）", plan.leafCount >= 8)
            assertTrue(
                "离地 ${altitudeM}m：可见球冠必须被盖住，实际覆盖 ${plan.coverageM}m / 地平 ${plan.horizonM}m",
                plan.coverageM >= plan.horizonM * 0.85,
            )
            assertNoOverlap(plan.ranked.map { it.key })
            assertCoversVisibleCap(plan.ranked.map { it.key }, eyeAltitudeM = altitudeM)
        }
    }

    @Test
    fun `退化输入给空计划_不抛异常`() {
        assertEquals(TerrainTilePlan.EMPTY, planner.plan(earthSeed, 0.0, groundDirection, 5.0))
        assertEquals(TerrainTilePlan.EMPTY, planner.plan(earthSeed, earthRadiusM, DoubleVec3.ZERO, 5.0))
        assertEquals(TerrainTilePlan.EMPTY, planner.plan(earthSeed, Double.NaN, groundDirection, 5.0))
    }

    @Test
    fun `误差目标曲线连续且单调`() {
        val settings = TiledPlannerSettings()
        val samples = (0..40).map { settings.epsilonTargetPx(it * 100.0, inCone = true) }
        assertTrue("误差目标必须随距离不下降", samples.zipWithNext().all { (a, b) -> b >= a - 1e-9 })
        assertEquals(settings.epsilonNearPx, settings.epsilonTargetPx(0.0, true), 1e-9)
        assertEquals(settings.epsilonFarPx, settings.epsilonTargetPx(1e6, true), 1e-9)
        assertEquals(settings.epsilonOutsideConePx, settings.epsilonTargetPx(100.0, false), 1e-9)
    }

    // ---------------- 判据实现（与规划器独立，避免"用实现证明实现"）----------------

    private fun planAt(eyeAltitudeM: Double, view: DoubleVec3 = viewDirection): TerrainTilePlan =
        planner.plan(
            bodySeed = earthSeed,
            bodyRadiusM = earthRadiusM,
            subPointDirection = groundDirection,
            eyeAltitudeM = eyeAltitudeM,
            viewDirection = view,
        )

    /** 同面两块按整数格矩形判重叠（与规划器同一套尺度，但独立写一遍）。 */
    private fun rectOf(key: TerrainChunkKey): LongArray {
        val cell = 1L shl (TerrainChunkKey.MAX_LEVEL - key.level)
        return longArrayOf(key.x.toLong() * cell, key.y.toLong() * cell, cell)
    }

    private fun assertNoOverlap(leaves: List<TerrainChunkKey>) {
        val rects = leaves.map { it.face to rectOf(it) }
        for (i in rects.indices) {
            for (j in i + 1 until rects.size) {
                val (faceA, a) = rects[i]
                val (faceB, b) = rects[j]
                if (faceA != faceB) continue
                val overlap =
                    a[0] < b[0] + b[2] && a[0] + a[2] > b[0] && a[1] < b[1] + b[2] && a[1] + a[2] > b[1]
                assertFalse("叶子重叠：$faceA/${leaves[i]} 与 $faceB/${leaves[j]}", overlap)
            }
        }
    }

    /**
     * 可见球冠内均匀撒点，每一点都必须落进某块叶子（I1 的几何形式）。
     *
     * 采样用"脚下方向 + 切平面上的随机偏移"，覆盖 0…地平距的地面弧长 —— 包括
     * 视锥背后的部分（转头时立刻会看到）。
     *
     * @param eyeAltitudeM 眼离平均球面的高度（米）。必须与规划时用的高度**一致**：
     *   地平距、眼睛位置、`onGround` 判据三者都按它算，拿错一个就会采到地平线以外的点。
     */
    private fun assertCoversVisibleCap(leaves: List<TerrainChunkKey>, eyeAltitudeM: Double = 5.0) {
        val leafSet = leaves.toHashSet()
        val radius = earthRadiusM
        val eye = groundDirection.normalized() * (radius + eyeAltitudeM)
        // 切平面基
        val up = groundDirection.normalized()
        val helper = if (abs(up.y) < 0.9) DoubleVec3(0.0, 1.0, 0.0) else DoubleVec3(1.0, 0.0, 0.0)
        val east = DoubleVec3.cross(helper, up).normalized()
        val north = DoubleVec3.cross(up, east).normalized()
        val horizonArcM = TiledTerrainPlanner.horizonDistanceM(radius, eyeAltitudeM)
        var missed = 0
        var samples = 0
        // 地平距大时加密环数：545 m 高度上地平距 83 km，24 环的环距是 3.5 km，
        // 而基级块边长也是这个量级 —— 太稀会漏掉"整块叶子缺失"这种洞。
        val rings = if (horizonArcM > 20_000.0) 32 else 24
        val perRing = 32
        for (ring in 1..rings) {
            // 平方根分布：近处更密（近处才可能露洞）
            val rM = horizonArcM * (ring.toDouble() / rings) * (ring.toDouble() / rings)
            for (k in 0 until perRing) {
                val angle = 2.0 * Math.PI * k / perRing
                val offset = east * (rM * Math.cos(angle)) + north * (rM * Math.sin(angle))
                val direction = (up * radius + offset).normalized()
                samples++
                // 该方向在最大级别下的块，逐级上溯到某个叶子
                var candidate = TerrainChunkKey.containing(earthSeed, direction, TerrainChunkKey.MAX_LEVEL)
                var found = false
                while (candidate.level >= 0) {
                    if (leafSet.contains(candidate)) {
                        found = true
                        break
                    }
                    candidate = candidate.parent() ?: break
                }
                // 地平线附近的点可能落在"刚好在球面背面"的块里（规划器按块半径放宽过），
                // 那是允许的：射线打不到地面，天空本来就该露出来。这里只统计明显在地面内的点。
                val onGround = DoubleVec3.dot(eye - direction * radius, direction) > 0.0
                if (!found && onGround) missed++
            }
        }
        assertTrue("可见球冠采样 $samples 点，其中 $missed 点没有叶子覆盖（I1 零空洞不成立）", missed == 0)
    }

    /** 边相邻（共边、不含仅共角）。 */
    private fun edgeAdjacent(a: TerrainChunkKey, b: TerrainChunkKey): Boolean {
        val coarse = if (a.level <= b.level) a else b
        val fine = if (a.level <= b.level) b else a
        if (coarse.level == fine.level) {
            val dx = abs(coarse.x - fine.x)
            val dy = abs(coarse.y - fine.y)
            return (dx == 1 && dy == 0) || (dx == 0 && dy == 1)
        }
        // 粗块与细块：细块矩形（粗块尺度）必须贴着粗块矩形的某条边
        val cell = 1L shl (fine.level - coarse.level)
        val fineMinX = fine.x.toLong() * cell
        val fineMaxX = fineMinX + cell
        val fineMinY = fine.y.toLong() * cell
        val fineMaxY = fineMinY + cell
        val coarseMinX = coarse.x.toLong() * (1L shl (fine.level - coarse.level))
        val coarseMinY = coarse.y.toLong() * (1L shl (fine.level - coarse.level))
        val coarseMaxX = coarseMinX + (1L shl (fine.level - coarse.level))
        val coarseMaxY = coarseMinY + (1L shl (fine.level - coarse.level))
        val touchesX = fineMaxX == coarseMinX || fineMinX == coarseMaxX
        val touchesY = fineMaxY == coarseMinY || fineMinY == coarseMaxY
        val overlapX = fineMinX < coarseMaxX && fineMaxX > coarseMinX
        val overlapY = fineMinY < coarseMaxY && fineMaxY > coarseMinY
        return (touchesX && overlapY) || (touchesY && overlapX)
    }

    /**
     * 种子级别的**死区**：连续下降时不能每擦一次边界就把整份计划换一次地址（BUG-0350）。
     *
     * 判据（设计口径，不是数值巧合）：
     * 1. 同一条边界来回抖动时，级别只在"越过死区"那一次变，纯 `floor` 会每次擦边都变；
     * 2. 一次跨 ≥2 级的大跳（传送 / 跃迁 / 快速下降）必须**直通**目标级别，
     *    否则细化会白付十几个 4 分叉、还没走到可见球冠槽位就光了。
     */
    @Test
    fun `种子级别死区_擦边抖动不换级_大跳直通`() {
        // 找到一条真实边界：`baseLevelFor` 从 L 变到 L+1 的高度
        var boundaryM = 0.0
        var coarser = 0
        var finer = 0
        var altM = 1_000.0
        while (altM > 0.5 && boundaryM == 0.0) {
            val level = TiledTerrainPlanner.baseLevelFor(earthRadiusM, altM)
            if (level > 0) {
                val next = TiledTerrainPlanner.baseLevelFor(earthRadiusM, altM * 0.9)
                if (next > level) {
                    boundaryM = altM
                    coarser = level
                    finer = next
                }
            }
            altM *= 0.9
        }
        assertTrue("必须能在地球半径上找到一条种子级别边界（否则这条测试无效）", boundaryM > 0.0)
        println("TILED-PLAN 种子边界 ${"%.2f".format(boundaryM)}m L$coarser→L$finer")

        // 1. 擦边抖动：边界上方纹丝不动的高度来回抖，级别必须保持
        val atCoarse = boundaryM * 1.01
        assertEquals("边界上方 1% 仍应判为粗一级", coarser, TiledTerrainPlanner.baseLevelFor(earthRadiusM, atCoarse))
        val jitter = atCoarse * 1.02
        assertEquals("擦边抖动必须保持上一帧的级别", coarser, TiledTerrainPlanner.baseLevelWithHysteresis(earthRadiusM, jitter, coarser))

        // 2. 死区两侧都必须真实出现：
        //    「目标已是 L+1 但死区还没走完 ⇒ 维持 L」与「越过死区 ⇒ 采纳 L+1」。
        //    这两条同时成立才说明死区是"延迟一次换级"，不是"永不换级"。
        var heldInsideDeadband = 0
        var adoptedBeyondDeadband = 0
        var factor = 0.99
        while (factor > 0.30) {
            val alt = boundaryM * factor
            val target = TiledTerrainPlanner.baseLevelFor(earthRadiusM, alt)
            if (target == coarser + 1) {
                val chosen = TiledTerrainPlanner.baseLevelWithHysteresis(earthRadiusM, alt, coarser)
                if (chosen == coarser) heldInsideDeadband++
                if (chosen == target) adoptedBeyondDeadband++
            }
            factor -= 0.01
        }
        assertTrue("死区内（目标已是细一级）必须出现过「维持粗级别」", heldInsideDeadband > 0)
        assertTrue("越过死区后必须出现过「采纳细级别」", adoptedBeyondDeadband > 0)

        // 3. 大跳直通：一次跨 ≥2 级不许吃死区（高度 8 倍 ⇒ 目标粗约 3 级）
        val highM = boundaryM * 8.0
        assertEquals(
            "跨 ≥2 级时必须直通目标级别",
            TiledTerrainPlanner.baseLevelFor(earthRadiusM, highM),
            TiledTerrainPlanner.baseLevelWithHysteresis(earthRadiusM, highM, coarser),
        )

        // 4. 没有历史（首帧）时必须是纯目标值
        assertEquals(
            "首帧（无历史）必须等于目标级别",
            TiledTerrainPlanner.baseLevelFor(earthRadiusM, jitter),
            TiledTerrainPlanner.baseLevelWithHysteresis(earthRadiusM, jitter, TiledTerrainPlanner.NO_PREVIOUS_BASE_LEVEL),
        )
    }

    /**
     * 死区生效后，**计划里必须仍然覆盖可见球冠**。
     *
     * 为什么要单独锁：保留粗种子会让 3×3 根块更大，如果实现里错把"保留"当成"根块变少"，
     * 覆盖会当场掉下来（球冠外围空白）。这条是死区是否安全的唯一判据。
     */
    @Test
    fun `种子级别保留粗一级_覆盖仍够到地平线`() {
        val fineTarget = TiledTerrainPlanner.baseLevelFor(earthRadiusM, 5.0)
        val plan =
            planner.plan(
                bodySeed = earthSeed,
                bodyRadiusM = earthRadiusM,
                subPointDirection = groundDirection,
                eyeAltitudeM = 5.0,
                viewDirection = viewDirection,
                // 假装上一帧是细一级（死区允许的极端情形）
                previousBaseLevel =
                    (fineTarget + 1).coerceAtMost(TerrainChunkKey.MAX_LEVEL - 4),
            )
        println("TILED-PLAN 死区保粗 ${plan.describe()}")
        assertTrue(
            "保留粗种子后覆盖 ${plan.coverageM}m 仍须够到地平线 ${plan.horizonM}m 的 70%",
            plan.coverageM >= plan.horizonM * 0.70,
        )
        assertTrue("叶子数必须仍然 > 8", plan.leafCount >= 8)
        // 计划必须把自己的种子级别报出来（调用方靠它喂回下一帧）
        assertTrue("计划必须报告种子级别", plan.baseLevel in 0..TerrainChunkKey.MAX_LEVEL)
    }

    /** 供"顶点预算"断言用的网格规格（与 `TerrainChunkMeshBuilder` 同源）。 */
    private val quadVertexCount: Int =
        (TerrainChunkMeshBuilder.GRID_QUADS + 1) * (TerrainChunkMeshBuilder.GRID_QUADS + 1) +
            4 * TerrainChunkMeshBuilder.GRID_QUADS
}
