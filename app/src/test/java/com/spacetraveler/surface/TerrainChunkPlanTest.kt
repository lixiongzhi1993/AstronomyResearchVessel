package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T3 首片的纯逻辑锁：`SurfaceFrame`（锚点系）与 `TerrainLodPolicy`（环带选级别）。
 *
 * 这两块都没有 SDK 依赖，所以"加地形"这件事至少有一半能在 JVM 里判死
 * （`modular-decoupling.mdc` §4 的验金石）。
 */
class TerrainChunkPlanTest {

    private val earthRadiusM = 6_371_000.0
    private val earthSeed = -4213041532L

    /** 一处贴地观察点（天体坐标方向）：与 `TerrainStreamerTest` 用同一个点，便于交叉对照。 */
    private val groundDirection = DoubleVec3(0.2, 0.3, 0.9)

    // ---------------- SurfaceFrame / 锚点系 ----------------

    @Test
    fun `锚点系是右手正交基`() {
        val frame = SurfaceFrame(DoubleVec3(0.3, 0.5, 0.8), earthRadiusM, anchorAltitudeM = 9.0)
        assertEquals(1.0, frame.up.length(), 1e-9)
        assertEquals(1.0, frame.east.length(), 1e-9)
        assertEquals(1.0, frame.north.length(), 1e-9)
        // 两两正交
        assertEquals(0.0, DoubleVec3.dot(frame.up, frame.east), 1e-9)
        assertEquals(0.0, DoubleVec3.dot(frame.up, frame.north), 1e-9)
        assertEquals(0.0, DoubleVec3.dot(frame.east, frame.north), 1e-9)
        // 右手：east × north = up
        val cross = DoubleVec3.cross(frame.east, frame.north)
        assertEquals(1.0, DoubleVec3.dot(cross, frame.up), 1e-9)
    }

    @Test
    fun `锚点自身在局部系原点上_沿径向抬升只改上分量`() {
        val direction = DoubleVec3(0.0, 0.0, 1.0)
        val frame = SurfaceFrame(direction, earthRadiusM, anchorAltitudeM = 0.0)
        val origin = frame.toAnchorFrame(frame.anchorPositionM)
        assertEquals(0.0, origin.length(), 1e-6)

        // 沿径向再抬 9 m：局部系里应当只有"上"分量变化
        val lifted = frame.toAnchorFrame(direction * (earthRadiusM + 9.0))
        assertEquals(0.0, lifted.x, 1e-6)
        assertEquals(0.0, lifted.y, 1e-6)
        assertEquals(9.0, lifted.z, 1e-6)
    }

    @Test
    fun `块偏移用体固定系_地面必须在脚下而不是头顶`() {
        // 回归锁（2026-11-17）：地形块顶点是体固定系，块偏移若改用 ENU 投影、
        // 而 terrainRoot 又按 ENU 基旋转，等于对同一批顶点转了两次。
        // 锚向取 (0,0,-1)（实测调试行星就落在这个方向）：两个量**符号相反**，
        // 混用就等于地面翻到眼睛上方、法线也翻过来 —— 画面上是一堵黑墙填满舷窗。
        val direction = DoubleVec3(0.0, 0.0, -1.0)
        val frame = SurfaceFrame(direction, earthRadiusM, anchorAltitudeM = 0.0)
        // 脚下 30 m（半径更小）：体固定系里是 +Z 30 m（因为"下"就是 -Z）
        val below = frame.toBodyOffset(direction * (earthRadiusM - 30.0))
        assertEquals(0.0, below.x, 1e-6)
        assertEquals(0.0, below.y, 1e-6)
        assertEquals(30.0, below.z, 1e-6)
        // 同一个点投影到 ENU 是 -30（"上"分量），与体固定系符号相反 —— 这就是当年被混用的量
        val enu = frame.toAnchorFrame(direction * (earthRadiusM - 30.0))
        assertEquals(-30.0, enu.z, 1e-6)
    }

    @Test
    fun `赤道上东指向取参考轴叉乘`() {
        // up = +Z（赤道上某点），参考轴 +Y ⇒ 东 = Y × Z = +X，北 = Z × X = +Y
        val frame = SurfaceFrame(DoubleVec3(0.0, 0.0, 1.0), earthRadiusM)
        assertEquals(1.0, frame.east.x, 1e-9)
        assertEquals(1.0, frame.north.y, 1e-9)
    }

    @Test
    fun `极区参考轴退化时仍给出正交基`() {
        // up 与默认参考轴 +Y 重合 ⇒ 必须自动换轴，不能出现零向量
        val frame = SurfaceFrame(DoubleVec3(0.0, 1.0, 0.0), earthRadiusM)
        assertEquals(1.0, frame.east.length(), 1e-9)
        assertEquals(0.0, DoubleVec3.dot(frame.east, frame.up), 1e-9)
        val cross = DoubleVec3.cross(frame.east, frame.north)
        assertEquals(1.0, DoubleVec3.dot(cross, frame.up), 1e-9)
    }

    @Test
    fun `超过重定距离才要求重定锚点`() {
        val direction = DoubleVec3(1.0, 0.0, 0.0)
        val frame = SurfaceFrame(direction, earthRadiusM)
        // 沿地面前进 1 km（近似：方向转 1 km / R 弧度）
        val near = rotateAlongSurface(direction, 1_000.0, earthRadiusM)
        assertFalse(frame.needsRebase(near * earthRadiusM))
        // 前进 6 km
        val far = rotateAlongSurface(direction, 6_000.0, earthRadiusM)
        assertTrue(frame.needsRebase(far * earthRadiusM))
    }

    // ---------------- TerrainLodPolicy / 环带 ----------------

    @Test
    fun `方向到块地址可逆_块中心方向落回同一块`() {
        val directions =
            listOf(
                DoubleVec3(0.0, 0.0, 1.0),
                DoubleVec3(0.3, 0.5, 0.8),
                DoubleVec3(-0.7, 0.1, -0.2),
                DoubleVec3(0.0, -1.0, 0.0),
                DoubleVec3(0.6, -0.4, 0.5),
            )
        for (level in listOf(0, 5, 11, 15, 19)) {
            for (direction in directions) {
                val key = TerrainChunkKey.containing(earthSeed, direction, level)
                // 该块的中心方向必须还落在同一块里（浮点边界允许偶尔差一块，这里取常见点）
                val back = TerrainChunkKey.containing(earthSeed, key.centerDirection(), level)
                assertEquals("level=$level direction=$direction", key, back)
            }
        }
    }

    @Test
    fun `块中心方向与输入方向夹角不超过半个块`() {
        val direction = DoubleVec3(0.42, 0.31, 0.85)
        val level = 15
        val key = TerrainChunkKey.containing(earthSeed, direction, level)
        val angularErrorRad = kotlin.math.acos(
            DoubleVec3.dot(key.centerDirection(), direction.normalized()).coerceIn(-1.0, 1.0),
        )
        // 半个块对角线 ≈ 0.707 × 块边长；换角度 = 0.707 × edge / R
        val halfDiagonalRad = 0.7071 * key.chunkEdgeM(earthRadiusM) / earthRadiusM
        assertTrue(
            "角误差 ${angularErrorRad} rad 超过半块对角 ${halfDiagonalRad} rad",
            angularErrorRad <= halfDiagonalRad * 1.05,
        )
    }

    @Test
    fun `贴地 9 m 时最近一档是 L19 且顶点间距小于 1 m`() {
        val level = TerrainLodPolicy.finestLevel(earthRadiusM, eyeAltitudeM = 9.0)
        assertEquals(19, level)
        val edgeM = earthRadiusM * (Math.PI / 2.0) / (1 shl level)
        val spacingM = edgeM / TerrainChunkMeshBuilder.GRID_QUADS
        assertTrue("顶点间距 $spacingM m 应 ≤ 1.1 m", spacingM <= 1.1)
    }

    @Test
    fun `高空时级别自动变粗_不会一律 L19`() {
        val low = TerrainLodPolicy.finestLevel(earthRadiusM, eyeAltitudeM = 9.0)
        val high = TerrainLodPolicy.finestLevel(earthRadiusM, eyeAltitudeM = 3_000.0)
        assertTrue("高度 3 km 应比 9 m 粗至少 4 级（low=$low high=$high）", high <= low - 4)
    }

    @Test
    fun `环带按 2 级递减_每环最多 9 块`() {
        val plan =
            TerrainLodPolicy.plan(
                bodySeed = earthSeed,
                bodyRadiusM = earthRadiusM,
                subPointDirection = DoubleVec3(0.2, 0.3, 0.9),
                eyeAltitudeM = 9.0,
            )
        assertEquals(TerrainLodPolicy.RING_COUNT, plan.size)
        for (index in 1 until plan.size) {
            assertEquals(
                "第 $index 环应比上一环粗 ${TerrainLodPolicy.LEVEL_STEP} 级",
                plan[index - 1].level - TerrainLodPolicy.LEVEL_STEP,
                plan[index].level,
            )
        }
        for (ring in plan) {
            assertTrue("每环块数 ≤ 9，实际 ${ring.chunks.size}", ring.chunks.size <= 9)
            assertTrue("每环不该为空", ring.chunks.isNotEmpty())
            assertEquals("同环所有块级别一致", ring.level, ring.chunks.first().level)
        }
    }

    @Test
    fun `同一颗星同一方向两次规划结果一致`() {
        val first =
            TerrainLodPolicy.plan(earthSeed, earthRadiusM, DoubleVec3(0.1, 0.2, 0.97), 9.0)
        val second =
            TerrainLodPolicy.plan(earthSeed, earthRadiusM, DoubleVec3(0.1, 0.2, 0.97), 9.0)
        assertEquals(first.map { it.level }, second.map { it.level })
        assertEquals(first.flatMap { it.chunks }, second.flatMap { it.chunks })
    }

    @Test
    fun `首片总顶点数在预算内`() {
        val perRing = TerrainLodPolicy.worstCaseVertexCount()
        val total = perRing * TerrainLodPolicy.RING_COUNT
        // 设计 §5.3：同屏上限 4.5 万顶点
        assertTrue("首片 $total 顶点超过 45000", total <= 45_000)
    }

    /**
     * **计划块数必须恰好等于槽位总数**（2026-11-18 新增的回归锁）。
     *
     * 为什么必须锁：`TerrainStreamer.update` 用 `ranked.take(slotCapacity)` 截断，
     * 少一个槽位就会静默裁掉**最外环**的块 —— 覆盖半径直接掉一档（245 m 而不是 960 m），
     * 而画面上只是"地面边缘比预期近"，没有任何报错。实机读数 `计划=24 丢=3` 就是这么来的。
     */
    @Test
    fun `计划块数必须装得进槽位_丢块数恒为零`() {
        for (altitude in listOf(5.0, 9.0, 30.0, 305.0)) {
            val plan =
                TerrainLodPolicy.plan(
                    bodySeed = earthSeed,
                    bodyRadiusM = earthRadiusM,
                    subPointDirection = groundDirection,
                    eyeAltitudeM = altitude,
                )
            val planned = plan.sumOf { it.chunks.size }
            assertEquals(
                "离地 $altitude m 时计划 $planned 块 ≠ 槽位 ${TerrainStreamer.DEFAULT_SLOT_CAPACITY} 个",
                TerrainStreamer.DEFAULT_SLOT_CAPACITY,
                planned,
            )
        }
    }

    /**
     * **贴地 5 m 时最外环覆盖半径 ≥ 1500 m**（2026-11-18 新增的设计数字锁）。
     *
     * 覆盖半径 = `最外环块边长 × 1.5`（3×3 块以脚下为中心，沿轴只跨 1.5 块）。
     * 旧配置（3 环）只有 487 m ⇒ 窗内地面只占 25.5% 高度、地面与天空之间有可见接缝。
     * 4 环实测 **1948 m**（`T3-DIAG 雾饱和=1948m`）：窗内地面占比 50.3%，接缝压到地平线附近。
     *
     * `1.5` 是 `TerrainSurfaceRig.BAND_OUTER_RING_HALF_SPAN` 的值（私有常量，这里按设计口径写死）：
     * 改那个常量时必须同时改这里，否则本测试会先红。
     */
    @Test
    fun `贴地五米时最外环覆盖半径不小于一点五公里`() {
        val plan =
            TerrainLodPolicy.plan(
                bodySeed = earthSeed,
                bodyRadiusM = earthRadiusM,
                subPointDirection = groundDirection,
                eyeAltitudeM = 5.0,
            )
        val coverageM = plan.last().chunkEdgeM * 1.5
        assertTrue("最外环覆盖只有 ${"%.0f".format(coverageM)} m，地面会在地平线下 1° 处断掉", coverageM >= 1500.0)
    }

    /**
     * 毫米档常驻集：**判据是"块中心到眼 ≤ 30 m"，由 `MillimeterTier` 定义，这里只做几何连接**。
     *
     * ## 实测（2026-11-17，JVM，地球 / 种子 -4213041532 / 脚下 0.2,0.3,0.9）
     *
     * 9 m 悬停时最近一环 9 块的中心距是
     * `31.04 / 23.26 / 33.07 / 23.84 / 9.00 / 23.84 / 33.07 / 23.26 / 31.04` 米 ⇒
     * **只有 5 块落进 30 m**（中心 + 四邻），两个对角在 31–33 m。
     * 这打破了"贴地就常驻 9 块"的直觉：gnomonic 网格在离面心远的地方中心距被拉宽
     * （≈22.5 m 而不是块边长 19.1 m），所以常驻数**不能当常数用**。
     */
    @Test
    fun `贴地时常驻只有中心与四邻_对角在 30 m 外`() {
        val level = TerrainLodPolicy.finestLevel(earthRadiusM, eyeAltitudeM = 9.0)
        val plan = TerrainLodPolicy.plan(earthSeed, earthRadiusM, groundDirection, 9.0)
        val pinned = TerrainLodPolicy.millimeterPinnedChunks(plan, earthRadiusM, groundDirection, 9.0)
        val eye = groundDirection.normalized() * (earthRadiusM + 9.0)

        // 集合相等：锁"块中心到眼"这个度量本身（换成"块到脚下距离"或别的半径都会改集合）
        val expected =
            plan.flatMap { it.chunks }
                .filter { eye.distanceTo(it.centerDirection() * earthRadiusM) <= MillimeterTier.RADIUS_M }
                .toSet()
        assertEquals("常驻集必须是'中心距 ≤ 毫米档半径'的那些块", expected, pinned)

        // 量级锁：既不能一块都没有（判据接错），也不能把整环都钉住（半径接错）
        assertTrue("贴地时至少脚下那块要常驻，实际 ${pinned.size} 块", pinned.isNotEmpty())
        assertTrue("贴地时不该超过 9 块（最近一环），实际 ${pinned.size} 块", pinned.size <= 9)
        val underFoot = TerrainChunkKey.containing(earthSeed, groundDirection, level)
        assertTrue("脚下那块必须常驻", pinned.contains(underFoot))
        // 对角块在 31–33 m：必须明确**不**常驻（这条会在半径被放宽到 35 m 时失败）
        val diagonals = plan[0].chunks.filter {
            eye.distanceTo(it.centerDirection() * earthRadiusM) > 30.5
        }
        assertTrue("前提：最近一环应存在 30 m 外的对角块", diagonals.isNotEmpty())
        assertTrue("30 m 外的块不许常驻，实际钉了 $diagonals", pinned.none { it in diagonals })
    }

    @Test
    fun `偏心点也覆盖脚下那块_且块数不超过 9`() {
        // 换一个"不在块中心"的点：常驻块数会变（几何决定），但脚下那块必须在
        val plan = TerrainLodPolicy.plan(earthSeed, earthRadiusM, groundDirection, 9.0)
        val pinned = TerrainLodPolicy.millimeterPinnedChunks(plan, earthRadiusM, groundDirection, 9.0)
        assertTrue("常驻块数应在 1..9 之间，实际 ${pinned.size}", pinned.size in 1..9)
        val underFoot = TerrainChunkKey.containing(
            earthSeed,
            groundDirection,
            TerrainLodPolicy.finestLevel(earthRadiusM, 9.0),
        )
        assertTrue("脚下那块必须常驻（否则常驻判据接错了）", pinned.contains(underFoot))
    }

    @Test
    fun `305m 巡航时常驻为空`() {
        val plan = TerrainLodPolicy.plan(earthSeed, earthRadiusM, groundDirection, 305.0)
        val pinned = TerrainLodPolicy.millimeterPinnedChunks(plan, earthRadiusM, groundDirection, 305.0)
        assertTrue("305 m 高度一块都不该在 30 m 内，实际 $pinned", pinned.isEmpty())
    }

    @Test
    fun `常驻判据跟着毫米档半径走_不另立阈值`() {
        // 把高度设成档半径的 3 倍：脚下那块的中心在 90 m，必须掉出常驻集
        val plan = TerrainLodPolicy.plan(earthSeed, earthRadiusM, groundDirection, 90.0)
        val pinned = TerrainLodPolicy.millimeterPinnedChunks(plan, earthRadiusM, groundDirection, 90.0)
        assertTrue(
            "距离 ${90.0}m > 毫米档半径 ${MillimeterTier.RADIUS_M}m 时不该常驻",
            pinned.isEmpty(),
        )
        // 恰好贴地时一定常驻（脚下那块中心就在 0 m 左右）
        val groundPlan = TerrainLodPolicy.plan(earthSeed, earthRadiusM, groundDirection, 0.0)
        val groundPinned =
            TerrainLodPolicy.millimeterPinnedChunks(groundPlan, earthRadiusM, groundDirection, 0.0)
        assertTrue("贴地时脚下那块必须常驻", groundPinned.isNotEmpty())
    }

    /** 沿大圆把 [direction] 前进 [distanceM]：只用于测试，近似把方向旋转一个角度。 */
    private fun rotateAlongSurface(
        direction: DoubleVec3,
        distanceM: Double,
        radiusM: Double,
    ): DoubleVec3 {
        val angle = distanceM / radiusM
        // 取一条与 direction 正交的切向（优先 +X，退化时用 +Z）
        val tangent =
            run {
                val candidate = DoubleVec3.cross(direction, DoubleVec3(0.0, 1.0, 0.0))
                if (candidate.length() < 1e-6) DoubleVec3.cross(direction, DoubleVec3(0.0, 0.0, 1.0))
                else candidate
            }.normalized()
        return (direction * kotlin.math.cos(angle) + tangent * kotlin.math.sin(angle)).normalized()
    }
}
