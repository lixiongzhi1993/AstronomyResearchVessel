package com.spacetraveler.surface.cdlod

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.surface.SurfaceDrawDistance
import com.spacetraveler.surface.SurfaceFrame
import com.spacetraveler.surface.SurfaceSkyDistance
import com.spacetraveler.surface.TerrainChunkKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.acos

/**
 * CDLOD 节点选择与 morph 数学的纯函数测试。
 *
 * 锁四条不变式：
 * 1. **确定性**：同输入两次选择结果完全一致；
 * 2. **脚下最细**：相机贴近地表时，正下方方向的叶子达到 maxLevel；
 * 3. **远处只留根**：1 AU 外所有节点停在天球根（6 个 L0），不浪费实例；
 * 4. **LOD 差 ≤ 1**：相邻叶子（跨边 / 跨角 / 跨面）级别差不超过 1，这是 morph 覆盖
 *    全部过渡、不产生 T-junction 的前提（[CdlodNodeSelector] 类尾推导：scale=5 > 4）。
 */
class CdlodNodeSelectorTest {

    private val radiusM = 6_371_000.0 // 地球半径
    private val seed = 123_456_789L

    private fun selector(
        cameraBodyM: DoubleVec3,
        maxLevel: Int = CdlodNodeSelector.DEFAULT_MAX_LEVEL,
        forward: DoubleVec3 = DoubleVec3.ZERO,
    ) = CdlodNodeSelector(seed, radiusM, cameraBodyM, maxLevel, viewForwardBody = forward)

    /** 山顶与负高程盆地都应以离地 5 m 而非离参考球数公里选级。 */
    @Test
    fun `given mountain or dry basin when docked then foot reaches the same finest leaf`() {
        val direction = DoubleVec3(0.743144825, 0.669130606, 0.0).normalized()
        val expected = TerrainChunkKey.containing(seed, direction, CdlodNodeSelector.DEFAULT_MAX_LEVEL)
        for (heightM in listOf(-3500.0, 0.0, 1110.1, 5800.0)) {
            val frame = SurfaceFrame(direction, radiusM, heightM)
            val view = CdlodView(frame, 5.0)
            assertEquals(radiusM + 5.0, view.cameraBodyM.length(), 1e-6)
            assertEquals(1.0, view.renderScale, 0.0)
            assertTrue(expected in selector(view.cameraBodyM).selectNodes())
        }
    }

    /** 在块中心附近，最近点是内部天底；用四条边会提前换级。 */
    @Test
    fun `foot inside a tile still subdivides immediately below its distance threshold`() {
        val tile = TerrainChunkKey(seed, 4, 10, 512, 512)
        val altitudeM = tile.chunkEdgeM(radiusM) * CdlodNodeSelector.LOD_DIST_SCALE * 0.499
        val camera = tile.centerDirection() * (radiusM + altitudeM)
        assertTrue(tile !in selector(camera).selectNodes())
        assertTrue(selector(camera).selectNodes().any { it in tile.children() })
    }

    /** 高空覆盖到地平线时不能把地表放在天空外面；压缩只作用于最终显示米。 */
    @Test
    fun `given approach from orbit the horizon stays in front of sky without changing physical distance`() {
        val frame = SurfaceFrame(DoubleVec3.AXIS_Z, radiusM)
        var priorScale = 0.0
        for (altitudeM in listOf(30e6, 2e6, 200000.0, 120000.0, 1000.0, 500.0, 150.0, 5.0)) {
            val view = CdlodView(frame, altitudeM)
            val reachM = SurfaceDrawDistance.horizonReachM(radiusM, altitudeM)
            assertTrue(view.renderScale in priorScale..1.0)
            assertTrue(reachM * view.renderScale < SurfaceSkyDistance.layerRadiusM(reachM))
            assertTrue("球缘必须在实测深度排序范围内", reachM * view.renderScale <= 40_000.0 + 1e-8)
            assertEquals(altitudeM, view.cameraBodyM.length() - radiusM, 1e-6)
            priorScale = view.renderScale
        }
    }

    @Test
    fun `same input yields identical node list`() {
        val camera = DoubleVec3(0.0, 0.0, radiusM + 10.0)
        val first = selector(camera, maxLevel = 12).selectNodes()
        val second = selector(camera, maxLevel = 12).selectNodes()
        assertEquals(first, second)
    }

    @Test
    fun `far camera keeps only visible root faces`() {
        // 相机在地球外 1.5 亿公里（约 1 AU 内边界）：任何节点的分级距离都远小于相机距离。
        // 地平线角趋近 90°，所以只剩朝向相机的一整面（正前）与四个侧面，背对的那一面
        // （face 5，与天底反向）整块落在几何地平线之下，被地平线剔除 —— 5 个 L0 面。
        val camera = DoubleVec3(0.0, 0.0, radiusM + 1.5e11)
        val nodes = selector(camera).selectNodes()
        assertEquals(5, nodes.size)
        assertTrue(nodes.all { it.level == 0 })
        // 背对相机的那一面（−Z，face 5）确实被剔除了，而不是被"更细地选中"
        assertTrue(nodes.none { it.face == 5 })
    }

    @Test
    fun `foot of a near-surface camera reaches max level`() {
        // 相机在 +Z 方向上、离地 10 m：正下方（+Z 方向）一定一路细分到 maxLevel
        val maxLevel = 18
        val camera = DoubleVec3(0.0, 0.0, radiusM + 10.0)
        val nodes = selector(camera, maxLevel).selectNodes()

        val foot = DoubleVec3(0.0, 0.0, 1.0)
        val footLeaf = finestLeafContaining(nodes, foot)
        assertTrue("脚下方向应被选中", footLeaf != null)
        assertEquals("脚下方向应到最细级别", maxLevel, footLeaf!!.level)
    }

    @Test
    fun `no lod gap across node boundaries`() {
        // 相机贴近地表会同时出现高 LOD（脚下）与低 LOD（地平线），跨边/跨角/跨面必须是 1 级差
        val maxLevel = 12
        val camera = DoubleVec3(0.0, 0.0, radiusM + 10.0)
        val nodes = selector(camera, maxLevel).selectNodes()

        var checked = 0
        var skippedHorizon = 0
        for (node in nodes) {
            for (dir in boundarySamples(node)) {
                val neighbor = finestLeafContaining(nodes, dir)
                if (neighbor == null) {
                    // 地平线剔除把"几何地平线之下"的整棵子树砍掉了：朝向地下的边界采样
                    // 方向没有任何选中叶子覆盖，这是**设计内的洞**（球面自己挡住，看不见），
                    // 不是 LOD 缝。只统计、不判错。
                    skippedHorizon++
                    continue
                }
                val gap = abs(neighbor.level - node.level)
                assertTrue(
                    "相邻叶子 LOD 差应 ≤1（node=${node.path()} lvl=${node.level}，" +
                        "neighbor=${neighbor.path()} lvl=${neighbor.level}）",
                    gap <= 1,
                )
                checked++
            }
        }
        assertTrue("至少应检查到若干可见内部边界（实查 $checked，跳过地平线 $skippedHorizon）", checked > 0)
    }

    @Test
    fun `visible directions beside a shared face edge are not culled by corner-only test`() {
        // 火星半径：小半径使地平线余量（4.79°）更大，更容易暴露"四角在地平线下、共享边却可见"的漏判。
        val marsRadius = 3_389_500.0
        // nadir 落在 face 0 内、靠近 face 0 ↔ face 2 共享边（x=+1, y=+1）：normalize(1, 0.9, 0)。
        val nadir = TerrainChunkKey.faceDirection(0, 0.0, 0.9)
        // 相机高度取到几何地平线角 ≈ 20°：明显大于共享边最近点与 nadir 的 3.0°。
        val cameraDist = marsRadius / Math.cos(Math.toRadians(20.0))
        val camera = nadir * cameraDist
        val nodes = CdlodNodeSelector(seed, marsRadius, camera, maxLevel = 14).selectNodes()

        // 几何地平线角（可见球冠半径）
        val geomHorizonRad = acos((marsRadius / cameraDist).coerceIn(0.0, 1.0))
        // 采样共享边**偏向 face 2 一侧**的方向（四角判据会把整块 face 2 误剔的那一侧）
        val samples = listOf(
            TerrainChunkKey.faceDirection(2, 0.95, 0.0), // normalize(0.95,1,0)：face 2 内、贴共享边
            TerrainChunkKey.faceDirection(2, 0.70, 0.0), // 离共享边稍远，仍在可见球冠内
        )
        for (dir in samples) {
            val angleRad = acos((nadir.dot(dir)).coerceIn(-1.0, 1.0))
            assertTrue(
                "采样方向应在几何地平线之上（angle=${Math.toDegrees(angleRad)}° < " +
                    "horizon=${Math.toDegrees(geomHorizonRad)}°）",
                angleRad < geomHorizonRad,
            )
            assertNotNull(
                "可见方向 ${dir} 必须被选中节点覆盖（四角判据把 face 2 整块误剔）",
                finestLeafContaining(nodes, dir),
            )
        }
    }

    @Test
    fun `view grading is deterministic for a fixed headset forward`() {
        val camera = DoubleVec3(0.0, 0.0, radiusM + 10.0)
        val forward = DoubleVec3(0.0, 0.0, -1.0)
        val first = selector(camera, maxLevel = 12, forward = forward).selectNodes()
        val second = selector(camera, maxLevel = 12, forward = forward).selectNodes()
        assertEquals(first, second)
    }

    @Test
    fun `looking down keeps the foot at full detail and still covers the horizon ring`() {
        // 相机贴地 10 m，头显朝天心：脚下到最细；地平线环在细级锥外，但方向仍被粗叶子盖住。
        val camera = DoubleVec3(0.0, 0.0, radiusM + 10.0)
        val full = selector(camera, maxLevel = 12).selectNodes()
        val lookingDown = selector(camera, maxLevel = 12, forward = DoubleVec3(0.0, 0.0, -1.0)).selectNodes()

        val foot = DoubleVec3(0.0, 0.0, 1.0)
        val footLeaf = finestLeafContaining(lookingDown, foot)
        assertEquals("看脚下时脚下应到最细级别", 12, footLeaf?.level)
        assertTrue(
            "细级锥应比 360° 全细分少实例（${lookingDown.size} vs ${full.size}）",
            lookingDown.size < full.size,
        )
        for (node in full) {
            assertNotNull(
                "地平线以上的方向 ${node.centerDirection()} 不能因视锥而消失",
                finestLeafContaining(lookingDown, node.centerDirection()),
            )
        }
    }

    @Test
    fun `looking up keeps the ground but coarser than looking down`() {
        // 抬头时地面在细级锥外：仍要有叶子，级别必须低于低头时的脚下叶子。
        val camera = DoubleVec3(0.0, 0.0, radiusM + 10.0)
        val foot = DoubleVec3(0.0, 0.0, 1.0)
        val lookingDown = selector(camera, maxLevel = 12, forward = DoubleVec3(0.0, 0.0, -1.0)).selectNodes()
        val lookingUp = selector(camera, maxLevel = 12, forward = DoubleVec3(0.0, 0.0, 1.0)).selectNodes()
        val downFoot = finestLeafContaining(lookingDown, foot)
        val upFoot = finestLeafContaining(lookingUp, foot)
        assertNotNull("抬头时脚下地面仍要画", upFoot)
        assertTrue(
            "抬头时脚下应比低头更粗（${upFoot!!.level} vs ${downFoot!!.level}）",
            upFoot.level < downFoot.level,
        )
        assertTrue(
            "抬头应比低头少实例（${lookingUp.size} vs ${lookingDown.size}）",
            lookingUp.size < lookingDown.size,
        )
    }

    @Test
    fun `direction outside the headset cone is covered by a coarser leaf`() {
        // 水平看 +X。脚下那块 L12 的前缘仍在视轴上，不能拿天底当「锥外」。
        // 天底偏 -X 2° 仍在地平线余量内，从相机看在脑后，必须更粗，但不能消失。
        val camera = DoubleVec3(0.0, 0.0, radiusM + 10.0)
        val forward = DoubleVec3(1.0, 0.0, 0.0)
        val behind = DoubleVec3(-kotlin.math.sin(Math.toRadians(2.0)), 0.0, kotlin.math.cos(Math.toRadians(2.0)))
        val full = selector(camera, maxLevel = 12).selectNodes()
        val graded = selector(camera, maxLevel = 12, forward = forward).selectNodes()
        val fullLeaf = finestLeafContaining(full, behind)
        val gradedLeaf = finestLeafContaining(graded, behind)
        assertNotNull("这个方向在地平线以上", fullLeaf)
        assertNotNull("头显背后的地面也要有叶子", gradedLeaf)
        assertTrue(
            "锥外叶子应更粗（${gradedLeaf!!.level} vs ${fullLeaf!!.level}）",
            gradedLeaf.level < fullLeaf.level,
        )
    }

    @Test
    fun `zero forward disables frustum culling and matches legacy selection`() {
        // 视锥剔除必须能关闭（零向量）：关闭后与旧行为（全 360°）完全一致，向后兼容。
        val camera = DoubleVec3(0.0, 0.0, radiusM + 10.0)
        val legacy = CdlodNodeSelector(seed, radiusM, camera, 12).selectNodes()
        val explicitZero = selector(camera, maxLevel = 12, forward = DoubleVec3.ZERO).selectNodes()
        assertEquals(legacy, explicitZero)
    }

    @Test
    fun `morph range obeys taos constant constraint`() {
        // scale·(0.5 − morph_zone) > √2 是 morph 不裂缝的必要条件（§3.3）
        val scale = CdlodNodeSelector.LOD_DIST_SCALE
        val zone = CdlodMorph.MORPH_ZONE
        val lhs = scale * (0.5 - zone)
        assertTrue("scale·(0.5−morph_zone) 必须 > √2，得 $lhs", lhs > 1.4142135623730951)

        // morph 区间端点：lodEnd = size·scale，lodStart = lodEnd·(1−zone)
        val size = 100.0
        val range = CdlodMorph.morphRange(size, scale)
        assertEquals(size * scale, range.lodEndM, 1e-9)
        assertEquals(size * scale * (1.0 - zone), range.lodStartM, 1e-9)
    }

    @Test
    fun `morph factor is clamped and monotonic`() {
        val size = 100.0
        val range = CdlodMorph.morphRange(size)

        // 区外夹紧
        assertEquals(0.0, CdlodMorph.morphFactor(range.lodStartM - 1.0, size), 1e-12)
        assertEquals(1.0, CdlodMorph.morphFactor(range.lodEndM + 1.0, size), 1e-12)

        // 区间端点
        assertEquals(0.0, CdlodMorph.morphFactor(range.lodStartM, size), 1e-12)
        assertEquals(1.0, CdlodMorph.morphFactor(range.lodEndM, size), 1e-12)

        // 单调递增（区间内三采样点）
        val a = CdlodMorph.morphFactor(range.lodStartM + 0.1 * (range.lodEndM - range.lodStartM), size)
        val b = CdlodMorph.morphFactor(range.lodStartM + 0.5 * (range.lodEndM - range.lodStartM), size)
        val c = CdlodMorph.morphFactor(range.lodStartM + 0.9 * (range.lodEndM - range.lodStartM), size)
        assertTrue(a < b && b < c)
    }

    // ---- 辅助 ----

    /** 方向是否落在 [node] 内（用 [TerrainChunkKey.containing] 的严格互逆做判定）。 */
    private fun contains(node: TerrainChunkKey, dir: DoubleVec3): Boolean =
        TerrainChunkKey.containing(node.bodySeed, dir, node.level) == node

    /** 覆盖 [dir] 的**最细**选中叶子；没有则返回 null。 */
    private fun finestLeafContaining(nodes: List<TerrainChunkKey>, dir: DoubleVec3): TerrainChunkKey? =
        nodes.filter { contains(it, dir) }.maxByOrNull { it.level }

    /** 节点边界与中心的 3×3 采样方向（含四条边中点、四个角、中心）。 */
    private fun boundarySamples(node: TerrainChunkKey): List<DoubleVec3> {
        val steps = doubleArrayOf(0.0, 0.5, 1.0)
        return steps.flatMap { u -> steps.map { v -> node.directionAt(u, v) } }
    }
}
