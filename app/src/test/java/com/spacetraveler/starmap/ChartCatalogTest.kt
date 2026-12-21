package com.spacetraveler.starmap

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * 星系群表解析锁。
 *
 * ## 为什么要有一条"读真表"的测试
 *
 * 解析器对列顺序、缺省距离、注释行都很敏感，而**这些规则是从 VizieR 导出的实际格式反推的**。
 * 只用合成文本测，很容易写出"我们的格式"，而真表一行都不认（表现为星图全黑、
 * 但所有单测都是绿的）。所以这里额外读一次仓库里的真表。
 *
 * 真表不在（例如只 checkout 了源码）时用 `Assume` 跳过，而不是失败：
 * 它验证的是**数据与解析器**的配合，不是构建产物。
 */
class ChartCatalogTest {

    /** 距离优先用 Dist；缺失时用距离模数换算；两者都没有的行丢弃。 */
    @Test
    fun `按列解析距离并跳过无距离行`() {
        val text = buildString {
            appendLine("# PGC\tNgal\tSGL\tSGB\tDist\tDMav")
            appendLine("1000\t12\t0.0\t0.0\t20.0\t0.0")
            // 没有 Dist，只有距离模数 35 → 10^((35-25)/5) = 100 Mpc
            appendLine("2000\t3\t90.0\t0.0\t\t35.0")
            // 两列都没有 → 丢弃
            appendLine("3000\t1\t10.0\t10.0\t\t")
            appendLine("")
        }
        val catalog = ChartCatalog.parse(text)
        assertEquals(2, catalog.groups.size)
        assertEquals(1000, catalog.groups[0].pgc)
        assertEquals(20.0, catalog.groups[0].positionMpc.length(), 1e-9)
        assertEquals(2000, catalog.groups[1].pgc)
        assertEquals(100.0, catalog.groups[1].positionMpc.length(), 1e-6)
    }

    /** 超星系经纬度换算：l=0, b=0 沿 +X；b=+90 沿 +Y（超星系北在画面上方）。 */
    @Test
    fun `超星系坐标换算把北极放在 Y 轴`() {
        val alongX = ChartCatalog.supergalacticPosition(0.0, 0.0, 10.0)
        assertEquals(10.0, alongX.x, 1e-12)
        assertEquals(0.0, alongX.y, 1e-12)
        assertEquals(0.0, alongX.z, 1e-12)

        val north = ChartCatalog.supergalacticPosition(0.0, 90.0, 10.0)
        assertEquals(0.0, north.x, 1e-9)
        assertEquals(10.0, north.y, 1e-9)

        // l = 90° 在超星系平面内，Z 取负（右手系），所以落在 −Z
        val alongNegativeZ = ChartCatalog.supergalacticPosition(90.0, 0.0, 10.0)
        assertEquals(0.0, alongNegativeZ.x, 1e-9)
        assertEquals(-10.0, alongNegativeZ.z, 1e-9)
    }

    /** 空表必须直接失败：静默返回空星图会让"星图全黑"变成难查的观感问题。 */
    @Test
    fun `没有可用距离行时抛错`() {
        val failed = runCatching { ChartCatalog.parse("# 只有注释\n") }.isFailure
        assertTrue("空表必须抛错", failed)
    }

    /** 连线只连最近的邻居，且不超过间距上限。 */
    @Test
    fun `连线不超过间距上限`() {
        val positions = listOf(
            ChartVector(0.0, 0.0, 0.0),
            ChartVector(5.0, 0.0, 0.0),
            ChartVector(40.0, 0.0, 0.0),
        )
        val (from, to) = ChartCatalog.linkNearest(positions, 11.0, 1)
        assertEquals(1, from.size)
        assertEquals(0, from[0])
        assertEquals(1, to[0])
    }

    /** 真表：行数、最远距离、连线数量都在合理量级。 */
    @Test
    fun `仓库里的真表能解析出三万八千个群`() {
        val file = File("src/main/assets/starmap/cosmicflows4-groups.tsv")
        assumeTrue("仓库里没有星系群表，跳过真表校验", file.isFile)
        val catalog = ChartCatalog.parse(file.readText())
        assertEquals(38_053, catalog.groups.size)
        // 表里的最远群约 300 Mpc；超过 1 Gpc 说明把速度列当成了距离
        assertTrue("最远群 ${catalog.maxDistanceMpc} Mpc 不在合理量级", catalog.maxDistanceMpc in 700.0..800.0)
        assertTrue("连线数量应当与群数量同级", catalog.linkFrom.size in 20_000..60_000)
    }
}
