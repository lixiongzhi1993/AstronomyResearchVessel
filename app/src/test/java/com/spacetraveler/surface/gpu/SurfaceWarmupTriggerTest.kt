package com.spacetraveler.surface.gpu

import com.spacetraveler.navsphere.NavSphereSpec
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `SurfaceWarmupTrigger` 的**规则锁**。
 *
 * ## 锁的是什么
 *
 * 预热触发的产物（"起不起一次 152 s 的编译"）在 JVM 里看不见，
 * 所以只能锁**判定**。三条会带来真实代价的错误都必须能被这里抓住：
 *
 * 1. **该不编的编了** —— 在虚空 / 锁的是恒星 / 没对准时起预热，白占渲染线程 152 s；
 * 2. **该编的没编** —— 对准了却因为夹角口径不一致（用了 60° 或 3°）不发请求，
 *    玩家到 17.6 km 处整窗退回 CPU 光栅，帧率掉到 3 fps；
 * 3. **双目标排错序** —— 顺序本身现在不影响编译（材质只有一份），
 *    但它是给每目标贴图产物（圆面图集槽 / DEM）预留的接口，排错就白等。
 *
 * 所以这里每一格都直接对应用户 2026-12-10 的口径原文。
 */
class SurfaceWarmupTriggerTest {

    /** 造一个候选：默认是"锁定的行星，夹角 0°，距离 1"。 */
    private fun candidate(
        id: String = "body",
        offAxisDegrees: Double = 0.0,
        distanceRank: Double = 1.0,
        isPlanetLike: Boolean = true,
        isTemporary: Boolean = false,
    ) = WarmupCandidate(
        id = id,
        offAxisDegrees = offAxisDegrees,
        distanceRank = distanceRank,
        isPlanetLike = isPlanetLike,
        isTemporary = isTemporary,
    )

    @Test
    fun `不在行星系内一律不预热`() {
        // 虚空 / 跃迁途中没有 T2 窗面，编了也用不上（用户口径第一条）。
        assertFalse(
            SurfaceWarmupTrigger.shouldWarm(
                locked = candidate(),
                temporary = null,
                inPlanetarySystem = false,
            ),
        )
    }

    @Test
    fun `没有锁定目标不预热`() {
        assertFalse(
            SurfaceWarmupTrigger.shouldWarm(
                locked = null,
                temporary = null,
                inPlanetarySystem = true,
            ),
        )
    }

    @Test
    fun `锁的是恒星不预热`() {
        // 恒星表面不走行星表面着色器（它走平坦伪高度场），预热没有对象。
        assertFalse(
            SurfaceWarmupTrigger.shouldWarm(
                locked = candidate(isPlanetLike = false),
                temporary = null,
                inPlanetarySystem = true,
            ),
        )
    }

    @Test
    fun `锁的是行星且准星对准就预热`() {
        assertTrue(
            SurfaceWarmupTrigger.shouldWarm(
                locked = candidate(offAxisDegrees = 3.0),
                temporary = null,
                inPlanetarySystem = true,
            ),
        )
    }

    @Test
    fun `锥角边界 5_2 度算对准 再大一度不算`() {
        // 边界必须与导航球准星圈同值：提示说"对准了"却不起预热，是最难查的一类不一致。
        assertTrue(
            SurfaceWarmupTrigger.shouldWarm(
                locked = candidate(offAxisDegrees = SurfaceWarmupTrigger.ALIGN_CONE_DEGREES),
                temporary = null,
                inPlanetarySystem = true,
            ),
        )
        assertFalse(
            SurfaceWarmupTrigger.shouldWarm(
                locked = candidate(offAxisDegrees = SurfaceWarmupTrigger.ALIGN_CONE_DEGREES + 1.0),
                temporary = null,
                inPlanetarySystem = true,
            ),
        )
    }

    @Test
    fun `锥角与导航球准星圈同值`() {
        // 5.2° 不是随便取的：`NavSphereSpec.WARP_HINT_RING_DEGREES` 是准星圈外沿。
        // 这里钉住"两边同值"，改一边而忘另一边时测试会红（避免出现两套"对准"判据）。
        //
        // 容差 1e-6 而非严格相等：导航球那侧是 `4.4f + 0.8f` 的 **Float** 相加，
        // 落成 Double 是 5.199999809265137。
        assertEquals(
            NavSphereSpec.WARP_HINT_RING_DEGREES.toDouble(),
            SurfaceWarmupTrigger.ALIGN_CONE_DEGREES,
            1e-6,
        )
    }

    @Test
    fun `夹角算不出时不预热也不猜`() {
        // 方向退化 / 缺数据时 `NaN` 会一路比较为 false，绝不能因此当成"对准"。
        assertFalse(
            SurfaceWarmupTrigger.shouldWarm(
                locked = candidate(offAxisDegrees = Double.NaN),
                temporary = null,
                inPlanetarySystem = true,
            ),
        )
        assertFalse(
            SurfaceWarmupTrigger.shouldWarm(
                locked = candidate(offAxisDegrees = Double.POSITIVE_INFINITY),
                temporary = null,
                inPlanetarySystem = true,
            ),
        )
    }

    @Test
    fun `临时目标对准也算触发`() {
        // 黄圈临时目标同样是玩家"想去"的意图，用户口径没有把它排除。
        assertTrue(
            SurfaceWarmupTrigger.shouldWarm(
                locked = null,
                temporary = candidate(id = "temp", isTemporary = true, offAxisDegrees = 1.0),
                inPlanetarySystem = true,
            ),
        )
    }

    @Test
    fun `两个目标都在前方时按距离由近到远`() {
        // 用户口径："夹角小于 90 度，则按照目标距离的远近顺序排序预加载"。
        val near = candidate(id = "near", offAxisDegrees = 40.0, distanceRank = 0.4)
        val far = candidate(id = "far", offAxisDegrees = 10.0, distanceRank = 2.5)
        val ordered = SurfaceWarmupTrigger.plan(locked = far, temporary = near)
        assertEquals(listOf("near", "far"), ordered.map { it.id })
    }

    @Test
    fun `有目标在身后时按当前瞄准优先`() {
        // 用户口径："夹角超过 90 度……以被瞄准的目标为第一顺序加载"。
        // 近但背对的那个不该排在前面：它这一帧根本不在窗里。
        val behind = candidate(id = "behind", offAxisDegrees = 150.0, distanceRank = 0.2)
        val aimed = candidate(id = "aimed", offAxisDegrees = 20.0, distanceRank = 9.0)
        val ordered = SurfaceWarmupTrigger.plan(locked = behind, temporary = aimed)
        assertEquals(listOf("aimed", "behind"), ordered.map { it.id })
    }

    @Test
    fun `非星体候选不进顺序表`() {
        // 恒星不该占"第一顺序"，否则每目标产物会先给恒星准备一份用不上的贴图。
        val star = candidate(id = "star", isPlanetLike = false, distanceRank = 0.1)
        val planet = candidate(id = "planet", distanceRank = 7.0)
        val ordered = SurfaceWarmupTrigger.plan(locked = star, temporary = planet)
        assertEquals(listOf("planet"), ordered.map { it.id })
    }

    @Test
    fun `只有一个候选时原样返回`() {
        val planet = candidate(id = "planet", offAxisDegrees = 88.0)
        assertEquals(listOf("planet"), SurfaceWarmupTrigger.plan(planet, null).map { it.id })
        assertNull(SurfaceWarmupTrigger.plan(null, null).firstOrNull())
    }

    @Test
    fun `计划顺序稳定 不因入参槽位互换而变`() {
        // "锁定 vs 临时"是**槽位**，不是优先级：两条路径必须给同样的顺序，
        // 否则同一帧里调用方换个参数顺序就换一套准备次序。
        val a = candidate(id = "a", offAxisDegrees = 10.0, distanceRank = 3.0)
        val b = candidate(id = "b", offAxisDegrees = 20.0, distanceRank = 1.0)
        assertEquals(
            SurfaceWarmupTrigger.plan(a, b).map { it.id },
            SurfaceWarmupTrigger.plan(b, a).map { it.id },
        )
    }

    @Test
    fun `排序用夹角绝对值 反号不会被误判为在前方`() {
        // 换基矩阵算反号时会出现 -170°：裸值与 90 比较会得到"在前方"，
        // 于是双目标排序按距离挑中那个其实在身后的目标。
        val negative = candidate(id = "negative", offAxisDegrees = -170.0, distanceRank = 5.0)
        val positive = candidate(id = "positive", offAxisDegrees = 20.0, distanceRank = 6.0)
        val ordered = SurfaceWarmupTrigger.plan(negative, positive)
        assertEquals("positive", ordered.first().id)
        assertTrue(abs(ordered.last().offAxisDegrees) > 90.0)
    }
}
