package com.spacetraveler.surface

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 分带与回滞的**行为锁**（`design/landing-and-terrain.md` §2 / §2.1）。
 *
 * ## 为什么要单独测回滞
 *
 * 换带不是换个颜色：进 T3 要建地形层（S0 实测每个网格 0.66–1.0 s），退出要卸载。
 * 如果边界上不带回滞，姿态抖动就会让张角在 85° 附近来回穿 —— 结果是每几帧重建一次整层，
 * 表现为"画面周期性卡死"。这个缺陷在模拟器上极难复现（帧率本来就低），
 * 只能靠"输入抖动序列"的单测顶住。
 *
 * 所以本文件有三类断言：**纯函数边界值**、**回滞的进入/退出不对称**、**抖动序列不换带**。
 */
class SurfaceBandSelectorTest {

    /** 便于书写：把角度转成弧度。 */
    private fun deg(value: Double): Double = Math.toRadians(value)

    // ───────────── 纯函数（无回滞） ─────────────

    /** 三个角度边界与落地高度，逐条对照 §2 的表。 */
    @Test
    fun `无回滞选带的边界值`() {
        // 边界值属于更近的一带（"θ ≥ 85° 进 T3"）。
        // 这里用 Math.toRadians 直接构造输入，与实现里的边界常量是同一个换算 ——
        // 若改成"先转度再比"，末位 1 ulp 就会让恰好 60° 的归属变化
        assertEquals(SurfaceBand.T0_IMPOSTOR, SurfaceBandRules.bandOf(Math.toRadians(11.999), 1e9))
        assertEquals(SurfaceBand.T1_SPHERE_PROXY, SurfaceBandRules.bandOf(Math.toRadians(12.0), 1e9))
        assertEquals(SurfaceBand.T1_SPHERE_PROXY, SurfaceBandRules.bandOf(Math.toRadians(59.999), 1e8))
        assertEquals(SurfaceBand.T2_SHELL_BAND, SurfaceBandRules.bandOf(Math.toRadians(60.0), 1e8))
        assertEquals(SurfaceBand.T2_SHELL_BAND, SurfaceBandRules.bandOf(Math.toRadians(84.999), 1e6))
        assertEquals(SurfaceBand.T3_TERRAIN, SurfaceBandRules.bandOf(Math.toRadians(85.0), 1e6))
        assertEquals(SurfaceBand.T3_TERRAIN, SurfaceBandRules.bandOf(Math.toRadians(89.9), 6.0))
    }

    /** 落地带只看高度：h ≤ 5 m 就是 T4，与张角无关（5 m 处张角其实已是 89.93°）。 */
    @Test
    fun `落地带由高度决定`() {
        assertEquals(SurfaceBand.T4_TOUCHDOWN, SurfaceBandRules.bandOf(deg(89.93), 5.0))
        assertEquals(SurfaceBand.T4_TOUCHDOWN, SurfaceBandRules.bandOf(deg(89.93), 0.0))
        assertEquals(SurfaceBand.T3_TERRAIN, SurfaceBandRules.bandOf(deg(89.93), 5.001))
    }

    /** 带的能力声明：只有 T3 / T4 有真实地形与碰撞，其余三带都没有 —— 调度全靠这条分流。 */
    @Test
    fun `只有最内两带有地形与碰撞`() {
        for (band in SurfaceBand.LADDER) {
            val expected = band == SurfaceBand.T3_TERRAIN || band == SurfaceBand.T4_TOUCHDOWN
            assertEquals("${band.title} 的地形标记", expected, band.hasRealTerrain)
            assertEquals("${band.title} 的碰撞标记", expected, band.hasCollision)
        }
    }

    // ───────────── 回滞 ─────────────

    /**
     * 进入与退出不对称：要越过 14° 才进 T1，退到 10° 才回 T0，中间两条都是原带。
     *
     * 这条是回滞的定义，写错方向（例如"进入用 10°、退出用 14°"）会让带永远卡在最内一层。
     * 阈值取 13.9 / 14.1 而不是卡在 14.0：回滞边界由两个弧度相加得到，恰好相等会受 1 ulp 影响。
     */
    @Test
    fun `进入与退出阈值不对称`() {
        val selector = SurfaceBandSelector(SurfaceBand.T0_IMPOSTOR)
        assertEquals(SurfaceBand.T0_IMPOSTOR, selector.update(Math.toRadians(13.9), 1e9))
        assertEquals(SurfaceBand.T1_SPHERE_PROXY, selector.update(Math.toRadians(14.1), 1e9))

        val back = SurfaceBandSelector(SurfaceBand.T1_SPHERE_PROXY)
        assertEquals(SurfaceBand.T1_SPHERE_PROXY, back.update(Math.toRadians(10.1), 1e9))
        assertEquals(SurfaceBand.T0_IMPOSTOR, back.update(Math.toRadians(9.9), 1e9))
    }

    /**
     * 在 12° 上下抖动（模拟姿态噪声）时**不允许换带**。
     *
     * 序列在 10.5°–13.5° 之间来回：两个方向都没越过 ±2° 回滞，
     * 所以从 T0 出发应当一直是 T0；从 T1 出发应当一直是 T1。**回滞不记住"谁先到"以外的东西**，
     * 这正是它该有的样子。
     */
    @Test
    fun `边界抖动不换带`() {
        val fromFar = SurfaceBandSelector(SurfaceBand.T0_IMPOSTOR)
        val fromNear = SurfaceBandSelector(SurfaceBand.T1_SPHERE_PROXY)
        val noisy = listOf(13.5, 10.5, 13.4, 10.6, 12.0, 11.9, 12.3, 11.1, 13.6)
        for (value in noisy) {
            assertEquals("${value}° 时 T0 侧不应换带", SurfaceBand.T0_IMPOSTOR, fromFar.update(deg(value), 1e9))
            assertEquals("${value}° 时 T1 侧不应换带", SurfaceBand.T1_SPHERE_PROXY, fromNear.update(deg(value), 1e9))
        }
    }

    /** T3 → T4 用高度回滞：4 m 进落地，9 m 还留在落地，11 m 才退回地形带。 */
    @Test
    fun `落地带的进入与退出阈值`() {
        val selector = SurfaceBandSelector(SurfaceBand.T3_TERRAIN)
        assertEquals(SurfaceBand.T4_TOUCHDOWN, selector.update(deg(89.9), 4.0))
        assertEquals(SurfaceBand.T4_TOUCHDOWN, selector.update(deg(89.9), 9.9))
        assertEquals(SurfaceBand.T3_TERRAIN, selector.update(deg(89.9), 10.1))
    }

    /**
     * 高度在 5 m 附近抖动时不反复进出落地带（悬浮控制约 ±0.5 m）。
     *
     * 五个高度全落在 5–10 m 的回滞区间内：已经在落地带的不会退出（4.6 m 也不会，
     * 因为退出阈值是 10 m），还没进的不会进入（都要高于 5 m 门槛）。
     * 也就是"5 m 这条线只在真正越过时才生效一次"。
     */
    @Test
    fun `落地高度抖动不反复进出`() {
        val hovering = SurfaceBandSelector(SurfaceBand.T4_TOUCHDOWN)
        for (height in listOf(4.6, 5.4, 4.8, 5.2, 5.0, 9.6)) {
            assertEquals(
                "$height m 时不应退出落地带（退出阈值 10 m）",
                SurfaceBand.T4_TOUCHDOWN,
                hovering.update(Math.toRadians(89.9), height),
            )
        }
        val approaching = SurfaceBandSelector(SurfaceBand.T3_TERRAIN)
        for (height in listOf(5.2, 6.5, 5.4, 7.4, 9.9)) {
            assertEquals(
                "$height m 时不应进入落地带（进入阈值 5 m）",
                SurfaceBand.T3_TERRAIN,
                approaching.update(Math.toRadians(89.9), height),
            )
        }
    }

    /**
     * 一次大跳（调试传送）允许跨多带，但**每跨一带都要满足各自的阈值**。
     *
     * 从 0° 跳到 70° 时：12° 与 60° 两条边界都被越过 → 直接到 T2；
     * 但 85° 没越过，所以不会因为"跳得远"就落到 T3。
     */
    @Test
    fun `一次大跳按阈值逐带判定`() {
        val selector = SurfaceBandSelector(SurfaceBand.T0_IMPOSTOR)
        assertEquals(SurfaceBand.T2_SHELL_BAND, selector.update(Math.toRadians(70.0), 1e6))
        assertEquals(SurfaceBand.T3_TERRAIN, selector.update(Math.toRadians(88.0), 1e6))
        assertEquals(SurfaceBand.T0_IMPOSTOR, selector.update(Math.toRadians(0.5), 1e9))
    }

    /**
     * 抵达 / 传送造成的**跨两带**跳转不走回滞，直接落到物理带。
     *
     * 为什么必须这样：跃迁抵达时张角可能一下从 0° 变成 86°（地球对应约 15.6 km 高空）。
     * 若按回滞算，86° < 85°+2° 会被卡在曲壳带，要一路降到 87°（约 8.7 km 高）才进地形 ——
     * 也就是说最后 7 km 的下降过程看到的是粗糙壳。这是真实会发生的错位，不是理论问题。
     */
    @Test
    fun `跨两带以上的跳转直接采用物理带`() {
        val arriving = SurfaceBandSelector(SurfaceBand.T0_IMPOSTOR)
        assertEquals(SurfaceBand.T3_TERRAIN, arriving.update(Math.toRadians(86.0), 1e6))

        val toGround = SurfaceBandSelector(SurfaceBand.T1_SPHERE_PROXY)
        assertEquals(SurfaceBand.T4_TOUCHDOWN, toGround.update(Math.toRadians(89.9), 3.0))
    }

    /** `reset` 直接落位，不受回滞限制，也不改变后续阈值的方向。 */
    @Test
    fun `reset 强制落位`() {
        val selector = SurfaceBandSelector(SurfaceBand.T0_IMPOSTOR)
        selector.reset(SurfaceBand.T3_TERRAIN)
        assertEquals(SurfaceBand.T3_TERRAIN, selector.current)
        // reset 到 T3 后，同样的 88° 仍是 T3（不能因为"刚 reset 过"就允许退回）
        assertEquals(SurfaceBand.T3_TERRAIN, selector.update(deg(88.0), 1e6))
        // 但退到 83° 以下就该回到 T2
        assertEquals(SurfaceBand.T2_SHELL_BAND, selector.update(deg(82.9), 1e6))
    }
}
