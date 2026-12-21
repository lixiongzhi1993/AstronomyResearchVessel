package com.spacetraveler.starmap

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * 星图搜索锁（缺口 #20）。
 *
 * ## 为什么用合成星表而不是真表
 *
 * 这三件事必须在**不依赖 3.8 万行数据**的情况下可复现：精确 PGC 的展开顺序、
 * 前缀 / 包含的兜底、非法路径**不许**被解释成"另一个群"。
 * 真表只用来做量级校验（见 [ChartCatalogTest]），不参与这里的行为判定。
 */
class StarMapSearchTest {

    /** 三个群：一个能被前缀命中、一个能被子串命中、一个用来验证"查不到"。 */
    private fun catalog(): ChartCatalog =
        ChartCatalog(
            groups =
                listOf(
                    GalaxyGroupRecord(
                        pgc = 1000,
                        memberCount = 12,
                        positionMpc = ChartVector(20.0, 0.0, 0.0),
                    ),
                    GalaxyGroupRecord(
                        pgc = 2000,
                        memberCount = 3,
                        positionMpc = ChartVector(0.0, 0.0, -30.0),
                    ),
                    GalaxyGroupRecord(
                        pgc = 1014,
                        memberCount = 7,
                        positionMpc = ChartVector(0.0, 10.0, 0.0),
                    ),
                    GalaxyGroupRecord(
                        pgc = 123_456,
                        memberCount = 40,
                        positionMpc = ChartVector(0.0, 50.0, 0.0),
                    ),
                ),
            linkFrom = IntArray(0),
            linkTo = IntArray(0),
        )

    /** 精确 PGC：群排第一，随后是星系与前 8 个行星系（顺序 = 展开顺序）。 */
    @Test
    fun `精确 PGC 把群与其成员按层级展开`() {
        val hits = StarMapSearch.search(catalog(), "PGC 1000", limit = 20)
        assertEquals(1 + 1 + ChartUniverse.SYSTEMS_PER_GROUP, hits.size)
        assertEquals(StarMapTargets.clusterIdOf(1000), hits[0].target.id)
        assertEquals(StarMapTargets.galaxyIdOf(1000), hits[1].target.id)
        assertEquals(StarMapTargets.systemIdOf(1000, 0), hits[2].target.id)
        assertEquals(0, hits[0].rank)
        // 群的距离必须来自星表：20 Mpc × Mpc→ly
        assertEquals(20.0 * StarMapScale.LY_PER_MPC, hits[0].target.distanceLightYears, 1e-3)
    }

    /** limit 必须真的截断（平板一屏只画得下十来行）。 */
    @Test
    fun `limit 截断且保留最强命中`() {
        val hits = StarMapSearch.search(catalog(), "1000", limit = 3)
        assertEquals(3, hits.size)
        assertEquals(StarMapTargets.clusterIdOf(1000), hits[0].target.id)
        assertTrue(StarMapSearch.search(catalog(), "1000", limit = 0).isEmpty())
    }

    /** PGC 前缀只出"群"这一级：否则候选行会被同一个群的成员灌满。 */
    @Test
    fun `前缀搜索只列群`() {
        val hits = StarMapSearch.search(catalog(), "10", limit = 10)
        assertEquals(2, hits.size)
        val ids = hits.map { it.target.id }.toSet()
        assertTrue(ids.contains(StarMapTargets.clusterIdOf(1000)))
        assertTrue(ids.contains(StarMapTargets.clusterIdOf(1014)))
        assertTrue("前缀命中的 rank 必须排在精确 PGC 之后", hits.all { it.rank >= 100 })
    }

    /** PGC 子串也能命中（玩家只记得中间几位时唯一的入口）。 */
    @Test
    fun `子串搜索命中 PGC 中包含该数字串的群`() {
        val hits = StarMapSearch.search(catalog(), "234", limit = 10)
        assertEquals(1, hits.size)
        assertEquals(StarMapTargets.clusterIdOf(123_456), hits[0].target.id)
    }

    /** 前导零不是"精确 PGC"：`014` 按子串走，不能悄悄变成 14 号群。 */
    @Test
    fun `前导零按子串搜索处理`() {
        // 表里没有 14 号群；若把 014 当数字 14 去精确查，会得到空表
        val hits = StarMapSearch.search(catalog(), "014", limit = 10)
        assertEquals(1, hits.size)
        assertEquals(StarMapTargets.clusterIdOf(1014), hits[0].target.id)
    }

    /** 完整 id：只回那一条，不展开兄弟。 */
    @Test
    fun `完整路径只命中指定目标`() {
        val hits = StarMapSearch.search(catalog(), "chart:group/1000/g0/s4", limit = 10)
        assertEquals(1, hits.size)
        assertEquals(StarMapTargets.systemIdOf(1000, 4), hits[0].target.id)
    }

    /** 写明了 id 却不存在：空表，**不许**退化成"像它的群"。 */
    @Test
    fun `不存在的显式 id 不退化成长前缀搜索`() {
        assertTrue(StarMapSearch.search(catalog(), "chart:group/1000/g1").isEmpty())
        assertTrue(StarMapSearch.search(catalog(), "chart:group/1000/g0/s9").isEmpty())
        assertTrue(StarMapSearch.search(catalog(), "chart:group/9999").isEmpty())
        assertTrue(StarMapSearch.search(catalog(), "chart:group/12abc").isEmpty())
    }

    /** 乱码 / 空串 / 只有字母：空表且不抛异常（键盘会一类一类地敲）。 */
    @Test
    fun `无数字查询返回空表`() {
        for (query in listOf("", "   ", "abc", "PGC", "/", "chart:group/")) {
            assertTrue("查询 \"$query\" 应当无命中", StarMapSearch.search(catalog(), query).isEmpty())
        }
    }

    /** 关闭虚拟天体：只出群这一级（与 `ChartUniverse.targetsOf` 的开关同义）。 */
    @Test
    fun `关闭虚拟天体时只出群`() {
        val hits = StarMapSearch.search(catalog(), "2000", limit = 20, virtualBodies = false)
        assertEquals(1, hits.size)
        assertEquals(StarMapTargets.clusterIdOf(2000), hits[0].target.id)
    }

    /** `hitOf` 必须原样解析 id（书签恢复走它），不展开、不猜。 */
    @Test
    fun `按 id 精确解析与 search 结果一致`() {
        val target = StarMapSearch.hitOf("chart:group/123456/g0/s2", catalog())!!.target
        assertEquals(StarMapTargets.systemIdOf(123_456, 2), target.id)
        assertNull(StarMapSearch.hitOf("chart:group/123456/g0/s99", catalog()))
        assertNull(StarMapSearch.hitOf("cluster:Abell 1656", catalog()))
        assertNull(StarMapSearch.hitOf("chart:group/abc", catalog()))
    }

    /** 标签是列表里唯一能被读出来的名字：三种层级都要能区分。 */
    @Test
    fun `标签按层级区分`() {
        assertEquals("星系群 PGC 1000", StarMapSearch.labelOfId("chart:group/1000"))
        assertEquals("星系群 PGC 1000 · 星系", StarMapSearch.labelOfId("chart:group/1000/g0"))
        assertEquals("星系群 PGC 1000 · 行星系 #4", StarMapSearch.labelOfId("chart:group/1000/g0/s4"))
        assertNull(StarMapSearch.labelOfId("cluster:Abell 1656"))
    }

    /**
     * 标签能**原样粘回搜索框**：三层各一条，中文与英文显示名都要认。
     *
     * 为什么需要这条：面板上那串字是玩家唯一能抄的东西（`cluster PGC 1014 · planetary system #4`）。
     * 抄回来却解析不到同一条，就会变成"看得到、锁不上"。
     */
    @Test
    fun `列表标签能粘回搜索框并解析到同一条目标`() {
        val labels =
            mapOf(
                "chart:group/1000" to listOf("星系群 PGC 1000", "cluster PGC 1000"),
                "chart:group/1000/g0" to
                    listOf("星系群 PGC 1000 · 星系", "cluster PGC 1000 · galaxy"),
                "chart:group/1000/g0/s4" to
                    listOf(
                        "星系群 PGC 1000 · 行星系 #4",
                        "cluster PGC 1000 · planetary system #4",
                    ),
            )
        labels.forEach { (id, texts) ->
            texts.forEach { label ->
                assertEquals("标签「$label」应当规范化回 $id", id, StarMapSearch.normalizeIdOf(label))
                val hits = StarMapSearch.search(catalog(), label, limit = 20)
                // 群那一级与"只输 PGC"同义：展开成员（这是列表的默认行为）；
                // 写明了星系 / 行星系的标签只回那一条。
                val expectedSize =
                    if (id.substringAfter("group/").contains('/')) {
                        1
                    } else {
                        1 + 1 + ChartUniverse.SYSTEMS_PER_GROUP
                    }
                assertEquals("标签「$label」的命中条数", expectedSize, hits.size)
                assertTrue("标签「$label」应当命中 $id", hits.any { it.target.id == id })
                assertEquals("标签「$label」应当命中 $id", id, StarMapSearch.hitOf(id, catalog())?.target?.id)
            }
        }
    }

    /** 标签回填不能顺手放宽非法路径：`/g1`、`#9` 仍然不命中。 */
    @Test
    fun `标签写法不外溢到非法层级`() {
        assertNull(StarMapSearch.normalizeIdOf("星系群 PGC 1000 · 星系团"))
        assertNull(StarMapSearch.normalizeIdOf("星系群 PGC 1000 · 行星系 #9"))
        assertNull(StarMapSearch.normalizeIdOf("星系群 PGC 1000 · 行星系 #x"))
        assertNull(StarMapSearch.normalizeIdOf("cluster PGC 1000 · galaxy 9"))
    }

    /** id 形状校验：只接受三种真实形态，其余一律拒绝写进存档。 */
    @Test
    fun `合法 id 只认群 星系 与前八个行星系`() {
        assertTrue(StarMapSearch.isValidId("chart:group/1000"))
        assertTrue(StarMapSearch.isValidId("chart:group/1000/g0"))
        assertTrue(StarMapSearch.isValidId("chart:group/1000/g0/s0"))
        assertTrue(StarMapSearch.isValidId("chart:group/1000/g0/s${ChartUniverse.SYSTEMS_PER_GROUP - 1}"))
        assertFalse(StarMapSearch.isValidId("chart:group/1000/g0/s${ChartUniverse.SYSTEMS_PER_GROUP}"))
        assertFalse(StarMapSearch.isValidId("chart:group/1000/g1"))
        assertFalse(StarMapSearch.isValidId("chart:group/1000/g0/s04"))
        assertFalse(StarMapSearch.isValidId("chart:group/0"))
        assertFalse(StarMapSearch.isValidId("chart:group/"))
        assertFalse(StarMapSearch.isValidId("cluster:Abell 1656"))
        assertFalse(StarMapSearch.isValidId(""))
    }

    /** 规范化 id 只补 PGC 不修复非法路径。 */
    @Test
    fun `规范化 id 只补 PGC 不修复非法路径`() {
        assertEquals("chart:group/1014", StarMapSearch.normalizeIdOf("1014"))
        assertEquals("chart:group/1014", StarMapSearch.normalizeIdOf("  PGC 1014 "))
        assertEquals("chart:group/1014/g0", StarMapSearch.normalizeIdOf("1014/g0"))
        assertEquals("chart:group/1014/g0/s2", StarMapSearch.normalizeIdOf("chart:group/1014/g0/s2"))
        assertNull(StarMapSearch.normalizeIdOf("chart:group/1014/g1"))
        assertNull(StarMapSearch.normalizeIdOf("chart:group/1014/g0/s9"))
        assertNull(StarMapSearch.normalizeIdOf("abc"))
        assertNull(StarMapSearch.normalizeIdOf("0"))
        assertNull(StarMapSearch.normalizeIdOf("014"))
    }

    /**
     * 真表：搜索能命中**抽样目标表之外**的群（缺口 #20 的核心承诺）。
     *
     * 这条不能用合成表验：它要证明的正是"38 053 个群里有 37 000 多个只在星表里、
     * 不在 8 000 条目标表里"。所以直接读仓库里的真表，找一个不在
     * [ChartUniverse.sampleGroups] 里的群，按它的 PGC 搜。
     */
    @Test
    fun `搜索覆盖抽样目标表之外的群`() {
        val file = File("src/main/assets/starmap/cosmicflows4-groups.tsv")
        assumeTrue("仓库里没有星系群表，跳过真表校验", file.isFile)
        val catalog = ChartCatalog.parse(file.readText())
        val sampledPgcs = ChartUniverse.sampleGroups(catalog).mapTo(HashSet()) { it.pgc }
        val outside =
            catalog.groups.firstOrNull { it.pgc !in sampledPgcs && it.positionMpc.length() > 1.0 }
        assertTrue("真表里应当存在抽样表之外的群", outside != null)
        val targetId = StarMapTargets.clusterIdOf(outside!!.pgc)
        val sampledIds = ChartUniverse.expand(catalog, virtualBodies = false).mapTo(HashSet()) { it.id }
        assertFalse("$targetId 必须不在抽样目标表里（否则这条测试就退化了）", targetId in sampledIds)

        val hits = StarMapSearch.search(catalog, outside.pgc.toString(), limit = 3)
        assertEquals(targetId, hits.first().target.id)
        assertEquals(
            1 + 1 + ChartUniverse.SYSTEMS_PER_GROUP,
            StarMapSearch.search(catalog, outside.pgc.toString(), limit = 100).size,
        )
    }
}
