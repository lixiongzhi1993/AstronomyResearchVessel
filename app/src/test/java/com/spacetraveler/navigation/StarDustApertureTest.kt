package com.spacetraveler.navigation

import com.spacetraveler.flight.FlightQuat
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI

/**
 * 孔径视锥与条数预算的纯函数锁。
 *
 * ## 为什么要有这一套
 *
 * "每窗 160 条"改成"按立体角分配"之后，条数变成一个**算出来的量**：
 * 立体角算错、预算公式写错、视锥判据写错，画面都会静默地变成"窗里几乎没东西"
 * 或"整片糊住"。这里把三件事分别锁死：
 *
 * 1. [starDustSolidAngle]：与解析解对表（含偏离窗轴、倾斜、退化）；
 * 2. [starDustStreakBudget]：单调、上下限、密度反推；
 * 3. [StarDustAperture.containsStage]：只有穿过窗孔的射线才算看得见。
 */
class StarDustApertureTest {

    private fun window(
        center: Vec3 = Vec3(0f, 0f, -2f),
        right: Vec3 = Vec3.RIGHT,
        up: Vec3 = Vec3.UP,
        outward: Vec3 = Vec3.FORWARD,
        halfWidthM: Float = 0.5f,
        halfHeightM: Float = 0.5f,
    ) = StarDustWindowFrame(
        // 单个窗的孔径测试，给固定 id 即可（`windowId` 只用于逐窗状态对齐）
        windowId = 1L,
        centerStageM = center,
        rightAxis = right,
        upAxis = up,
        outwardAxis = outward,
        rotation = FlightQuat.quatFromBasis(right, up, -outward),
        apertureHalfWidthM = halfWidthM,
        apertureHalfHeightM = halfHeightM,
    )

    @Test
    fun `正对窗面的立体角等于矩形解析解`() {
        // 解析解：眼在轴上、距窗面 c 时 Ω = 4·atan(ab / (c·√(a²+b²+c²)))。
        val halfWidth = 0.5f
        val halfHeight = 0.3f
        val distance = 2f
        val aperture = starDustApertureOf(window(halfWidthM = halfWidth, halfHeightM = halfHeight), Vec3.ZERO)
        val expected =
            4f *
                kotlin.math.atan(
                    (halfWidth * halfHeight) /
                        (distance * kotlin.math.sqrt(halfWidth * halfWidth + halfHeight * halfHeight + distance * distance)),
                ).toFloat()
        // 视锥横向外扩 (1.15)² 倍面积 ⇒ 立体角同比放大
        val marginSquared = STAR_DUST_APERTURE_MARGIN * STAR_DUST_APERTURE_MARGIN
        assertEquals(
            "矩形立体角应等于解析解 × 外扩面积系数",
            expected * marginSquared,
            aperture.solidAngleSr,
            expected * 0.02f,
        )
    }

    @Test
    fun `立体角随距离平方衰减`() {
        // 小孔径才满足小角近似：0.1 m 见方在 1 m / 2 m 处。
        val near =
            starDustApertureOf(
                window(center = Vec3(0f, 0f, -1f), halfWidthM = 0.05f, halfHeightM = 0.05f),
                Vec3.ZERO,
            ).solidAngleSr
        val far =
            starDustApertureOf(
                window(center = Vec3(0f, 0f, -2f), halfWidthM = 0.05f, halfHeightM = 0.05f),
                Vec3.ZERO,
            ).solidAngleSr
        val ratio = near / far
        assertTrue("距离翻倍立体角应降到约 1/4，实际比 $ratio", ratio in 3.6f..4.4f)
    }

    @Test
    fun `眼偏离窗轴时立体角下降`() {
        val onAxis = starDustApertureOf(window(), Vec3.ZERO).solidAngleSr
        val offAxis =
            starDustApertureOf(window(), Vec3(0.9f, 0.3f, 0f)).solidAngleSr
        assertTrue("偏离窗轴必须看到更小的角：$offAxis vs $onAxis", offAxis < onAxis * 0.9f)
        assertTrue("偏离后仍应看得见：$offAxis", offAxis > 0f)
    }

    @Test
    fun `贴到玻璃上时不再画星尘`() {
        // 眼到窗面 2 cm：窗占满整个视野，再往里堆条数只会糊成一片。
        val aperture =
            starDustApertureOf(window(center = Vec3(0f, 0f, -0.02f)), Vec3.ZERO)
        assertEquals("贴脸时立体角按 0 处理", 0f, aperture.solidAngleSr, 1e-6f)
        assertEquals("贴脸时条数为 0", 0, aperture.streakBudget)
    }

    @Test
    fun `刚离开贴脸距离时立体角有限且拿到上限条数`() {
        val aperture =
            starDustApertureOf(window(center = Vec3(0f, 0f, -0.2f)), Vec3.ZERO)
        assertTrue("刚离开贴脸距离必须可见：${aperture.solidAngleSr}", aperture.solidAngleSr > 0f)
        assertTrue(
            "立体角不得越过半球：${aperture.solidAngleSr}",
            aperture.solidAngleSr < 2f * PI.toFloat(),
        )
        assertEquals(
            "近距离必然顶到顶点上限",
            MAX_STREAKS_PER_WINDOW,
            aperture.streakBudget,
        )
    }

    @Test
    fun `眼睛在窗背面时不产生星尘`() {
        val aperture = starDustApertureOf(window(center = Vec3(0f, 0f, -2f)), Vec3(0f, 0f, -3f))
        assertEquals("从背面看窗，立体角必须为 0", 0f, aperture.solidAngleSr, 1e-6f)
        assertEquals("从背面看窗，条数必须为 0", 0, aperture.streakBudget)
    }

    @Test
    fun `孔径半尺寸为零时不产生星尘`() {
        val aperture = starDustApertureOf(window(halfWidthM = 0f), Vec3.ZERO)
        assertEquals(0, aperture.streakBudget)
    }

    @Test
    fun `预算在上下限之间且随立体角单调`() {
        assertEquals(
            "极小立体角必须落到美术下限",
            STAR_DUST_MIN_STREAKS_PER_WINDOW,
            starDustStreakBudget(0.001f),
        )
        assertEquals(
            "极大立体角必须落到顶点上限",
            MAX_STREAKS_PER_WINDOW,
            starDustStreakBudget(1.0f),
        )
        var previous = 0
        var solidAngle = 0.05f
        while (solidAngle < 0.75f) {
            val budget = starDustStreakBudget(solidAngle)
            assertTrue("预算必须随立体角单调不减：Ω=$solidAngle → $budget", budget >= previous)
            assertTrue("预算不得越过顶点上限", budget <= MAX_STREAKS_PER_WINDOW)
            previous = budget
            solidAngle += 0.01f
        }
    }

    @Test
    fun `密度常量使默认房间整墙窗保持原观感`() {
        // 默认房间：整墙窗 5.82 × 2.96 m，眼到窗面 4.58 m（模拟器实测）。
        // 旧实现烘 160 条、实测可见 141 条；新预算必须落在 140–160 之间，
        // 否则"大窗观感不变"这条就破了。
        val aperture =
            starDustApertureOf(
                window(
                    center = Vec3(0f, 2.10f, -4.58f),
                    halfWidthM = 2.91f,
                    halfHeightM = 1.48f,
                ),
                Vec3(0f, 1.65f, 0f),
            )
        assertTrue(
            "整墙窗预算应在 140–${MAX_STREAKS_PER_WINDOW} 之间，实际 ${aperture.streakBudget}（Ω=${aperture.solidAngleSr}）",
            aperture.streakBudget in 140..MAX_STREAKS_PER_WINDOW,
        )
    }

    @Test
    fun `视锥只包含穿过窗孔的射线`() {
        val aperture =
            starDustApertureOf(window(center = Vec3(0f, 0f, -2f), halfWidthM = 0.2f, halfHeightM = 0.2f), Vec3.ZERO)
        // 正中、窗外 1 m
        assertTrue("窗心正前方必须可见", aperture.containsStage(Vec3(0f, 0f, -3f)))
        // 同样深度，横向 1 m（远在孔径外）
        assertTrue("深度 3 m 处横向 1 m 已在孔外", !aperture.containsStage(Vec3(1f, 0f, -3f)))
        // 玻璃内侧
        assertTrue("玻璃内侧不许有星尘", !aperture.containsStage(Vec3(0f, 0f, -1.5f)))
        // 眼睛后方
        assertTrue("眼睛后方不许有星尘", !aperture.containsStage(Vec3(0f, 0f, 1f)))
        // 超出纵深
        assertTrue(
            "超出视锥纵深（${STAR_DUST_APERTURE_DEPTH_M} m）不许有星尘",
            !aperture.containsStage(Vec3(0f, 0f, -2f - STAR_DUST_APERTURE_DEPTH_M - 0.5f)),
        )
    }

    @Test
    fun `视锥随眼睛平移而平移`() {
        // 窗心 (0,0,−1)、半宽 0.2（外扩后 0.23）。深度 2 m 处（z = −2）：
        // 眼在原点时可见 |x| ≤ 0.46；眼右移 1 m 后可见 x ∈ [−1.46, −0.54]。
        // x = −0.4 正好在"原点可见、右移后不可见"这段里。
        val narrow = window(center = Vec3(0f, 0f, -1f), halfWidthM = 0.2f, halfHeightM = 0.2f)
        val centered = starDustApertureOf(narrow, Vec3.ZERO)
        val shifted = starDustApertureOf(narrow, Vec3(1f, 0f, 0f))
        val probe = Vec3(-0.4f, 0f, -2f)
        assertTrue("眼在窗轴上时该点在孔内", centered.containsStage(probe))
        assertTrue("眼右移 1 m 后该点应落到孔外", !shifted.containsStage(probe))
    }

    @Test
    fun `重生点必须落在自己这扇窗的视锥内`() {
        // 这条锁住"先取窗面点、再沿眼射线推远"这个采样方式：
        // 若改成"窗面点 + 沿法线平移"，眼偏离窗轴时重生的粒子会落到孔外，
        // 粒子就会陷入"重生 → 立刻判出视锥 → 再重生"的活锁。
        val aperture =
            starDustApertureOf(
                window(center = Vec3(0f, 0f, -2f), halfWidthM = 0.3f, halfHeightM = 0.2f),
                Vec3(1.1f, 0.4f, 0f),
            )
        val random = kotlin.random.Random(20261105L)
        repeat(400) {
            val point = aperture.sampleStagePoint(random)
            assertTrue(
                "重生点必须在视锥内：${point.describe()}",
                aperture.containsStage(point),
            )
        }
    }
}
