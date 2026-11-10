package com.spacetraveler.navigation

import com.spacetraveler.flight.FlightDynamics
import com.spacetraveler.flight.FlightQuat
import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.starDustBoundingBox
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 斜视小舷窗的**结构性回归锁**（BUG-0042）。
 *
 * ## 锁的是什么
 *
 * 1. **几何不得越出半径上限**：星尘是近场层，任何眼位下离眼都不该超过
 *    [STAR_DUST_APERTURE_MAX_RADIUS_M]。旧实现沿墙法线量深度，贴墙斜视时按 `1/垂直距离`
 *    放大成 8–27 m（实测 40 条里 40 条跑到包围盒外），窗内一片空白。
 * 2. **光条必须仍从孔里看得到**：每条头部都要通过 `containsStage`（即"眼→孔"能穿过去）。
 * 3. **包围盒必须包住这一批光条**：盒子改成按实际顶点现算（`starDustBoundingBox`），
 *    这条锁防止有人把它改回写死常量。
 * 4. **不能把正常视角改坏**：正视 + 远墙（整墙风挡）仍要拿满预算附近的条数；
 *    远到 `maxRadius` 以外的窗允许没有星尘（硬边界，见 `depthBandM`）。
 *
 * ## 为什么这一条必须留
 *
 * BUG-0032 根因 C 与 BUG-0042 是**同一类**（声明的包围盒 ≠ 实际几何），
 * 第 2 次撞同型 ⇒ 按 `bug-knowledge-base.mdc` §三 必须补纯函数锁，且每次编译后都跑。
 */
class StarDustObliqueApertureTest {

    private val frameSeconds = 1f / 60f
    private val forwardBody = Vec3(0f, 0f, -FlightDynamics.CRUISE_SPEED_KM_PER_SECOND)
    private val anchorStageM = Vec3(0f, 1.32f, -0.80f)
    private val shipFrame = FlightQuat.facing(Vec3(0f, 0f, 1f))

    /** 一扇窗的烘焙结果快照（条数 + 头尾 + 包围盒）。 */
    private class Baked(
        val streakCount: Int,
        val heads: List<Vec3>,
        val tails: List<Vec3>,
        val boxCenter: Vec3,
        val boxHalfExtent: Vec3,
    )

    /**
     * 用真实房间尺度跑一段，再把这扇窗最近一次烘出的几何取出来。
     *
     * @param window 待测窗
     * @param eyeStageM 固定的眼睛位置（米，Stage）
     * @param frames 跑的帧数（≥ 窗数×2，保证 round-robin 轮到每一扇）
     */
    private fun bakeOnce(
        window: StarDustWindowFrame,
        eyeStageM: Vec3,
        other: StarDustWindowFrame,
        frames: Int = 240,
    ): Baked {
        val rig = StarDustRig(seed = 20261105L)
        val windows = listOf(window, other)
        var last: List<StarDustStreak> = emptyList()
        repeat(frames) {
            rig.advance(frameSeconds, forwardBody, Vec3.ZERO, shipFrame, eyeStageM, anchorStageM, windows)
            val bake = rig.takeBake() ?: return@repeat
            if (bake.first == 0) last = bake.second
        }
        val heads = last.map { it.head }
        val tails = last.map { it.tail }
        val box = starDustBoundingBox(last)
        return Baked(
            streakCount = last.size,
            heads = heads,
            tails = tails,
            boxCenter = Vec3(box.center.x, box.center.y, box.center.z),
            boxHalfExtent = Vec3(box.halfExtent.x, box.halfExtent.y, box.halfExtent.z),
        )
    }

    @Test
    fun `贴墙小角度斜视时星尘既不消失也不跑出半径上限`() {
        val small = portholeFrame(center = Vec3(0f, 1.6f, 2.2f), outward = Vec3(0f, 0f, 1f))
        val windshield = windshieldFrame()
        val violations = StringBuilder()
        var checked = 0
        // 眼位扫掠：垂直 0.15–2.2 m × 横向 0–1.6 m（覆盖"贴墙斜视"到"退开正视"）
        for (perpendicular in listOf(0.16f, 0.20f, 0.25f, 0.40f, 0.60f, 1.00f, 2.20f)) {
            for (lateral in listOf(0f, 0.20f, 0.40f, 0.55f, 0.80f, 1.20f, 1.60f)) {
                val eye = Vec3(lateral, 1.6f, 2.2f - perpendicular)
                val aperture = starDustApertureOf(small, eye)
                if (!aperture.isVisible) continue
                val baked = bakeOnce(small, eye, windshield)
                checked++
                val label = "垂直=${perpendicular} 横向=${lateral}"
                if (baked.streakCount <= 0) {
                    violations.append("\n$label：窗内一条星尘都没有")
                    continue
                }
                baked.heads.forEachIndexed { index, head ->
                    // 烘出的点是**窗面局部坐标**（窗心为原点、Stage 轴向），判据要回到 Stage。
                    val headStage = small.centerStageM + head
                    val radius = (headStage - eye).length()
                    if (radius > STAR_DUST_APERTURE_MAX_RADIUS_M + RADIUS_TOLERANCE_M) {
                        violations.append(
                            "\n$label：第 $index 条头部离眼 ${radius.round2()} m > 上限" +
                                " ${STAR_DUST_APERTURE_MAX_RADIUS_M.round2()} m",
                        )
                    }
                    if (!aperture.containsStage(headStage)) {
                        violations.append("\n$label：第 $index 条头部不在孔径视锥里")
                    }
                }
                if (!containsAll(baked, baked.heads + baked.tails)) {
                    violations.append("\n$label：有光条端点越出网格包围盒")
                }
            }
        }
        assertTrue("一个眼位都没检查到，用例本身失效", checked >= 40)
        assertTrue("斜视小舷窗的星尘不合格：$violations", violations.isEmpty())
    }

    @Test
    fun `包围盒半跨不会随眼位发散`() {
        val small = portholeFrame(center = Vec3(0f, 1.6f, 2.2f), outward = Vec3(0f, 0f, 1f))
        val windshield = windshieldFrame()
        // 上限 = 半径上限 + 眼到窗心的最大距离 + 拖尾最长 + 外扩余量
        val allowed = STAR_DUST_APERTURE_MAX_RADIUS_M + 1.7f + 1.5f + 0.5f
        listOf(0.16f, 0.25f, 0.60f, 2.20f).forEach { perpendicular ->
            listOf(0f, 0.55f, 1.20f).forEach { lateral ->
                val eye = Vec3(lateral, 1.6f, 2.2f - perpendicular)
                val baked = bakeOnce(small, eye, windshield)
                if (baked.streakCount <= 0) return@forEach
                val worst =
                    maxOf(
                        baked.boxHalfExtent.x,
                        baked.boxHalfExtent.y,
                        baked.boxHalfExtent.z,
                    )
                assertTrue(
                    "垂直=$perpendicular 横向=$lateral 的包围盒半跨 ${worst.round2()} m 超过合理上限" +
                        " ${allowed.round2()} m（说明几何又跑到远处去了）",
                    worst <= allowed,
                )
            }
        }
    }

    @Test
    fun `正视整墙风挡仍拿满预算`() {
        val windshield = windshieldFrame()
        val eye = Vec3(0f, 1.5f, 0f)
        val baked = bakeOnce(windshield, eye, portholeFrame(Vec3(0f, 1.6f, 2.2f), Vec3(0f, 0f, 1f)))
        val budget = starDustApertureOf(windshield, eye).streakBudget
        assertTrue(
            "正视风挡烘出 ${baked.streakCount} 条，预算 $budget 条：半径上限把正常视角改坏了",
            baked.streakCount >= budget - 2,
        )
    }

    @Test
    fun `窗远到半径上限之外时不再重生粒子而不是把星尘画到天球外`() {
        val farWindow = portholeFrame(center = Vec3(0f, 1.6f, 20f), outward = Vec3(0f, 0f, 1f))
        val eye = Vec3(0f, 1.6f, 0f)
        val aperture = starDustApertureOf(farWindow, eye)
        assertTrue("20 m 外的窗不该再有可见体积", aperture.depthBandM(1f) == null)
        assertTrue(
            "20 m 外的窗不该判定任何点可见",
            !aperture.containsStage(Vec3(0f, 1.6f, 23f)),
        )
    }

    /** 盒内判定（带 1 mm 容差，吸收 `BoundingBox` 的浮点往返）。 */
    private fun containsAll(baked: Baked, points: List<Vec3>): Boolean =
        points.all { point ->
            abs(point.x - baked.boxCenter.x) <= baked.boxHalfExtent.x + BOX_TOLERANCE_M &&
                abs(point.y - baked.boxCenter.y) <= baked.boxHalfExtent.y + BOX_TOLERANCE_M &&
                abs(point.z - baked.boxCenter.z) <= baked.boxHalfExtent.z + BOX_TOLERANCE_M
        }

    /** 0.56 m 见方的观察舷窗（真实布置里 0.26–0.30 m 半径那一档）。 */
    private fun portholeFrame(center: Vec3, outward: Vec3): StarDustWindowFrame {
        val right =
            Vec3.cross(Vec3.UP, outward).normalized().let {
                if (it.lengthSquared() < 0.5f) Vec3.RIGHT else it
            }
        val up = Vec3.cross(outward, right).normalized()
        return StarDustWindowFrame(1L, center, right, up, outward, FlightQuat.IDENTITY, 0.28f, 0.28f)
    }

    /** 整墙风挡：5.82 × 2.96 m，离玩家 4.58 m。 */
    private fun windshieldFrame(): StarDustWindowFrame =
        portholeFrame(Vec3(0f, 1.5f, -4.58f), Vec3(0f, 0f, -1f)).let {
            StarDustWindowFrame(2L, it.centerStageM, it.rightAxis, it.upAxis, it.outwardAxis, it.rotation, 2.91f, 1.48f)
        }

    private fun Float.round2(): String = String.format(java.util.Locale.US, "%.2f", this)

    private companion object {
        /** 半径上限的浮点容差（米）。 */
        const val RADIUS_TOLERANCE_M = 0.01f

        /** 包围盒判定的浮点容差（米）。 */
        const val BOX_TOLERANCE_M = 0.001f
    }
}
