package com.spacetraveler.universe

import com.spacetraveler.universe.PlanetarySystemGenerator
import com.spacetraveler.universe.SystemCenterKind
import com.spacetraveler.universe.SystemCenterProbe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `target find 黑洞 / 中子星` 的类型检索锁（需求 2026-11-30）。
 *
 * 这里最贵的一条是 [kindOf 与真实生成器交叉校验]：它防的是"检索用的随机流与生成器
 * 不同步"这种静默错误 —— 那样会搜到 A 系统、飞过去看到恒星。生成器改播种方式时，
 * 本测试必须一起红。
 */
class SystemCenterProbeTest {

    /** 抽样规模：6% 的致密比例在 400 个样本里期望 24 个，足够区分 0 与"真的在抽"。 */
    private val sampleSystemIds = (0 until 400).map { "chart:group/9$it/g1/s0" }

    @Test
    fun `检索用的中心天体类型必须与生成器逐字一致`() {
        for (id in sampleSystemIds) {
            val generated = PlanetarySystemGenerator.generate(id).centerKind
            val probed = SystemCenterProbe.kindOf(id)
            assertEquals("$id 的检索类型与生成器不一致", generated, probed)
        }
    }

    @Test
    fun `种子也参与同一套随机流`() {
        val id = sampleSystemIds.first()
        val parallel = SystemCenterProbe.kindOf(id, seed = 7L)
        val generated = PlanetarySystemGenerator.generate(id, seed = 7L).centerKind
        assertEquals(parallel, generated)
    }

    @Test
    fun `致密天体比例落在设计口径附近`() {
        val compact = sampleSystemIds.count { SystemCenterProbe.kindOf(it).isCompact }
        val ratio = compact.toDouble() / sampleSystemIds.size
        // 设计值 6%（见 SystemCenterKind）；400 个样本的 3σ 区间很宽，这里只防"抽不到"与"全抽到"
        assertTrue("致密天体比例 $ratio 明显低于设计值 6%", ratio >= 0.03)
        assertTrue("致密天体比例 $ratio 明显高于设计值 6%", ratio <= 0.10)
    }

    @Test
    fun `类型查询词映射到过滤条件`() {
        assertEquals(
            SystemCenterProbe.CenterKindFilter.Exact(SystemCenterKind.BLACK_HOLE),
            SystemCenterProbe.filterOfQuery("黑洞"),
        )
        assertEquals(
            SystemCenterProbe.CenterKindFilter.Exact(SystemCenterKind.BLACK_HOLE),
            SystemCenterProbe.filterOfQuery("black hole"),
        )
        assertEquals(
            SystemCenterProbe.CenterKindFilter.Exact(SystemCenterKind.BLACK_HOLE),
            SystemCenterProbe.filterOfQuery("BH"),
        )
        assertEquals(
            SystemCenterProbe.CenterKindFilter.Exact(SystemCenterKind.NEUTRON_STAR),
            SystemCenterProbe.filterOfQuery("中子星"),
        )
        // "neutron star" 同时含 star，必须优先匹配到中子星
        assertEquals(
            SystemCenterProbe.CenterKindFilter.Exact(SystemCenterKind.NEUTRON_STAR),
            SystemCenterProbe.filterOfQuery("neutron star"),
        )
        assertEquals(
            SystemCenterProbe.CenterKindFilter.Exact(SystemCenterKind.NEUTRON_STAR),
            SystemCenterProbe.filterOfQuery("脉冲星"),
        )
        assertEquals(
            SystemCenterProbe.CenterKindFilter.Exact(SystemCenterKind.WHITE_DWARF),
            SystemCenterProbe.filterOfQuery("white dwarf"),
        )
        assertEquals(SystemCenterProbe.CenterKindFilter.Compact, SystemCenterProbe.filterOfQuery("致密"))
        assertEquals(
            SystemCenterProbe.CenterKindFilter.Exact(SystemCenterKind.STAR),
            SystemCenterProbe.filterOfQuery("star"),
        )
    }

    /**
     * 具名天体的名字里带类型词时**不能**被当类型查询。
     *
     * 回归锁（2026-11-30 实测）：`target lock 蟹状星云脉冲星` 曾因 "脉冲星" 子串被判成
     * 中子星类型查询，锁到了距离最近的船帆座脉冲星（936 ly）而不是蟹状星云脉冲星（6500 ly）。
     * 类型词必须是**整个查询**，长名字一律走名字检索。
     */
    @Test
    fun `名字里含类型词时不算类型查询`() {
        assertNull("蟹状星云脉冲星是名字，不是类型查询", SystemCenterProbe.filterOfQuery("蟹状星云脉冲星"))
        assertNull("船帆座脉冲星是名字", SystemCenterProbe.filterOfQuery("船帆座脉冲星"))
        assertNull("天鹅座 X-1 不含类型词", SystemCenterProbe.filterOfQuery("天鹅座X-1"))
        // 纯类型词仍然可用（调用方先按名字查，查不到才问这里）
        assertEquals(
            SystemCenterProbe.CenterKindFilter.Exact(SystemCenterKind.NEUTRON_STAR),
            SystemCenterProbe.filterOfQuery("中子星"),
        )
    }

    @Test
    fun `普通天体名字不被当成类型查询`() {
        assertNull("双鱼座 / 星系名不是类型", SystemCenterProbe.filterOfQuery("Pisces"))
        assertNull("空串不算类型", SystemCenterProbe.filterOfQuery("   "))
        // 名字里带 star 的星图目标不能被一刀切成"恒星类型查询"
        assertNull(SystemCenterProbe.filterOfQuery("Starburst"))
        assertNull(SystemCenterProbe.filterOfQuery("benchmark"))
    }

    @Test
    fun `过滤条件实际把两类分开`() {
        val blanketFilter = SystemCenterProbe.CenterKindFilter.Exact(SystemCenterKind.BLACK_HOLE)
        val compactFilter = SystemCenterProbe.CenterKindFilter.Compact
        var sawBlackHole = false
        for (id in sampleSystemIds) {
            val kind = SystemCenterProbe.kindOf(id)
            if (kind == SystemCenterKind.BLACK_HOLE) {
                sawBlackHole = true
                assertTrue("黑洞必须通过黑洞过滤", SystemCenterProbe.accepts(blanketFilter, kind))
                assertTrue("黑洞必须通过致密过滤", SystemCenterProbe.accepts(compactFilter, kind))
            }
            if (kind == SystemCenterKind.STAR) {
                assertTrue("恒星不能通过黑洞过滤", !SystemCenterProbe.accepts(blanketFilter, kind))
                assertTrue("恒星不能通过致密过滤", !SystemCenterProbe.accepts(compactFilter, kind))
            }
            if (kind == SystemCenterKind.NEUTRON_STAR) {
                assertTrue("中子星不能通过黑洞过滤", !SystemCenterProbe.accepts(blanketFilter, kind))
                assertTrue("中子星必须通过致密过滤", SystemCenterProbe.accepts(compactFilter, kind))
            }
        }
        assertTrue("400 个样本里应当至少有一次黑洞（6% × 40% 黑洞占比）", sawBlackHole)
    }

    @Test
    fun `读数不空且可区分`() {
        for (kind in SystemCenterKind.entries) {
            assertTrue("${kind.name} 的中文名不能为空", SystemCenterProbe.labelOf(kind).isNotBlank())
            assertTrue("${kind.name} 的英文名不能为空", SystemCenterProbe.englishNameOf(kind).isNotBlank())
        }
        assertNotNull(SystemCenterProbe.labelOf(SystemCenterProbe.CenterKindFilter.Compact))
    }
}
