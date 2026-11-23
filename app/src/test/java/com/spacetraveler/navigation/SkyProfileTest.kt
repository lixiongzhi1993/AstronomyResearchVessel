package com.spacetraveler.navigation

import com.spacetraveler.universe.HomeGalaxy
import com.spacetraveler.warp.WarpLocation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「哪一层该用哪一档窗外剖面」的回归锁（BDD / TDD）。
 *
 * ## 为什么这条必须单测
 *
 * 剖面错了**不会报错、不会缺层，只会画错**：
 * 在团内虚空里仍显示母星系的银河带，是一条看起来"很正常"的星空，没有人会怀疑它。
 * 而它正是阶段 C 要修的那个问题（"跳出星系后看到的应该是这个团的其他星系"）。
 * 阶段 D 又把"别的星系内"从母星系档拆给了程序化档，同一个错误会以
 * "进别的星系后仍然看见银河系盘面"的形式复现。所以在 JVM 里把四种层级到剖面的映射钉死。
 *
 * ## 断言的分工
 *
 * | 断言 | 防的是什么 |
 * | --- | --- |
 * | 母星系内 → 母星系档 | 跃迁回到银河系后把母星系天球关掉（那会变成"到家反而一片假天"） |
 * | 别的星系内 → 程序化档 | 阶段 D 的核心：那张贴图只在母星系成立 |
 * | 团内虚空 / 团外深空 → 虚空档 | 阶段 C 的原始缺陷（虚空仍显示母星系盘面） |
 * | 开局（母星系内）→ 母星系档 | 开局层级改成银河系内之后，母星系天球必须仍然成立 |
 * | 程序化档 / 虚空档不用星表 | HYG 是太阳邻域的星表，不能贴到别的星系或 Mpc 之外 |
 * | 程序化档不用深空星表 | OpenNGC 的天体方向是"从地球看"的，别处没有意义 |
 * | 虚空档深空提亮 | 没有银河带与星点抢对比度时，深空是唯一有层次的远景 |
 */
class SkyProfileTest {

    /** 一个"别的星系"：不在母星系内，但确实在某个星系里。 */
    private val otherGalaxyId = "cluster:Abell 1656-G3"

    @Test
    fun `开局在母星系内用母星系档`() {
        val location = WarpLocation(galaxyId = HomeGalaxy.ID)
        assertEquals(SkyProfile.HOME, skyProfileOf(location))
    }

    @Test
    fun `跃迁抵达别的星系内部用程序化档`() {
        val location = WarpLocation(clusterId = "cluster:Abell 1656", galaxyId = otherGalaxyId)
        assertEquals(
            "别的星系里没有我们星系的盘面：必须走程序化档（阶段 D）",
            SkyProfile.PROCEDURAL,
            skyProfileOf(location),
        )
    }

    @Test
    fun `团内虚空用虚空档`() {
        val location = WarpLocation(clusterId = "cluster:Abell 1656")
        assertTrue("团内虚空必须已经不在任何星系里", location.isInsideCluster && !location.isInsideGalaxy)
        assertEquals(SkyProfile.VOID, skyProfileOf(location))
    }

    @Test
    fun `团外深空用虚空档`() {
        assertEquals(SkyProfile.VOID, skyProfileOf(WarpLocation()))
    }

    @Test
    fun `疾驰档在星系内压过层级剖面`() {
        val home = WarpLocation(galaxyId = HomeGalaxy.ID)
        val other = WarpLocation(clusterId = "cluster:Abell 1656", galaxyId = otherGalaxyId)
        assertEquals(
            "母星系内高速跃迁也要熄天球（那张全景追不上船）",
            SkyProfile.WARP_SHEAR,
            skyProfileOf(home, warpShear = true),
        )
        assertEquals(
            "别的星系里同样熄天球，且不再排程序化天图",
            SkyProfile.WARP_SHEAR,
            skyProfileOf(other, warpShear = true),
        )
        assertFalse("疾驰档不该有底图", SkyProfile.WARP_SHEAR.usesBakedPanorama)
        assertFalse("疾驰档不该有星表", SkyProfile.WARP_SHEAR.usesStarCatalog)
        assertFalse("疾驰档不该有深空层", SkyProfile.WARP_SHEAR.usesDeepSky)
    }

    @Test
    fun `疾驰档不改变虚空档`() {
        // 团内 / 团外本来就是黑底 + 团成员星系：那一段没有"天球追不上"的问题
        assertEquals(
            SkyProfile.VOID,
            skyProfileOf(WarpLocation(clusterId = "cluster:Abell 1656"), warpShear = true),
        )
        assertEquals(SkyProfile.VOID, skyProfileOf(WarpLocation(), warpShear = true))
    }

    @Test
    fun `别的星系的抵达行星系仍用程序化档`() {
        val location =
            WarpLocation(
                clusterId = "cluster:Abell 1656",
                galaxyId = otherGalaxyId,
                systemId = "cluster:Abell 1656-G3-S2",
            )
        assertEquals(SkyProfile.PROCEDURAL, skyProfileOf(location))
    }

    @Test
    fun `回到母星系的行星系用母星系档`() {
        val location =
            WarpLocation(
                galaxyId = HomeGalaxy.ID,
                systemId = "${HomeGalaxy.ID}-S1",
            )
        assertEquals(SkyProfile.HOME, skyProfileOf(location))
    }

    @Test
    fun `母星系 id 可以由调用方指定`() {
        val location = WarpLocation(galaxyId = otherGalaxyId)
        assertEquals(
            "把别的星系当「家」时应走母星系档：判据是 id 相等，不是硬编码银河系",
            SkyProfile.HOME,
            skyProfileOf(location, homeGalaxyId = otherGalaxyId),
        )
    }

    @Test
    fun `母星系档要烘好的全景与星点`() {
        assertTrue(SkyProfile.HOME.usesBakedPanorama)
        assertTrue(SkyProfile.HOME.usesStarCatalog)
        assertTrue(SkyProfile.HOME.usesDeepSky)
        assertFalse("母星系档不生成天图", SkyProfile.HOME.usesProceduralBackdrop)
        assertEquals("母星系档不做亮度修正", 1f, SkyProfile.HOME.deepSkyBrightnessScale, 1e-6f)
    }

    @Test
    fun `程序化档要天图但不要星表与深空`() {
        assertFalse("别的星系里没有我们星系的盘面", SkyProfile.PROCEDURAL.usesBakedPanorama)
        assertTrue("程序化档必须等待一张现场生成的天图", SkyProfile.PROCEDURAL.usesProceduralBackdrop)
        assertFalse("HYG 是太阳邻域的星表，不能贴到别的星系", SkyProfile.PROCEDURAL.usesStarCatalog)
        assertFalse(
            "OpenNGC 的方向与距离都是「从地球看」的，别处没有坐标意义",
            SkyProfile.PROCEDURAL.usesDeepSky,
        )
        assertEquals("程序化天图自带亮度，深空层又关着，不需要提亮", 1f, SkyProfile.PROCEDURAL.deepSkyBrightnessScale, 1e-6f)
    }

    @Test
    fun `虚空档不要全景也不要星点`() {
        assertFalse("虚空里没有我们自己星系的盘面", SkyProfile.VOID.usesBakedPanorama)
        assertFalse("HYG 是太阳邻域的星表，不能贴到 Mpc 之外", SkyProfile.VOID.usesStarCatalog)
        assertFalse("虚空档不生成天图，只有黑底", SkyProfile.VOID.usesProceduralBackdrop)
    }

    @Test
    fun `虚空档深空要提亮但不过曝`() {
        val scale = SkyProfile.VOID.deepSkyBrightnessScale
        assertTrue("必须比星表原来的显示强度更亮：$scale", scale > 1f)
        // 上限 2.0：再高就分不出"亮星系"与"暗星系"，深空层会糊成一片灰雾
        assertTrue("不能超过 2.0，否则层次消失：$scale", scale <= 2f)
    }

    @Test
    fun `三档的中文名互不相同`() {
        val labels = SkyProfile.entries.map { it.label }
        assertEquals("每一档在日志里必须能分辨", labels.size, labels.toSet().size)
        assertEquals("母星系档", SkyProfile.HOME.label)
        assertEquals("程序化档", SkyProfile.PROCEDURAL.label)
        assertEquals("虚空档", SkyProfile.VOID.label)
    }
}
