package com.spacetraveler.predev.sky

import com.spacetraveler.predev.sky.galaxy.GalaxyArmLayout
import com.spacetraveler.predev.sky.galaxy.GalaxyShape
import com.spacetraveler.predev.sky.math.DeterministicRandom
import com.spacetraveler.predev.sky.math.Vec3
import com.spacetraveler.predev.sky.sky.CubeFaceProjection
import com.spacetraveler.predev.sky.sky.SkyMode
import com.spacetraveler.predev.sky.sky.SkyModel
import com.spacetraveler.predev.sky.sky.SkyParameters
import com.spacetraveler.predev.sky.sky.SkyRenderOptions
import com.spacetraveler.predev.sky.sky.SkyRenderer
import com.spacetraveler.predev.sky.sky.toHex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** 天球方向映射、配方确定性与立方体导出的单测（纯 JVM，不出图）。 */
class SkyDirectionTest {

    @Test
    fun `等距圆柱中心对应正前方`() {
        val direction = SkyRenderer.directionForEquirect(0.5, 0.5)
        assertEquals(0.0, direction.x, 1e-9)
        assertEquals(0.0, direction.y, 1e-9)
        assertEquals(1.0, direction.z, 1e-9)
    }

    @Test
    fun `上下边缘对应天顶与天底`() {
        val top = SkyRenderer.directionForEquirect(0.5, 0.0)
        assertEquals(1.0, top.y, 1e-9)
        val bottom = SkyRenderer.directionForEquirect(0.5, 1.0)
        assertEquals(-1.0, bottom.y, 1e-9)
    }

    @Test
    fun `方向到 UV 再回到方向保持一致`() {
        val directions = listOf(
            Vec3(1.0, 0.0, 0.0),
            Vec3(0.0, 0.0, 1.0),
            Vec3(-0.4, 0.3, 0.86),
            Vec3(0.2, -0.7, -0.68),
        )
        directions.forEach { direction ->
            val normalized = direction.normalized()
            val (u, v) = SkyRenderer.equirectUv(normalized)
            val restored = SkyRenderer.directionForEquirect(u, v)
            assertTrue("x 不一致：$direction", abs(restored.x - normalized.x) < 1e-9)
            assertTrue("y 不一致：$direction", abs(restored.y - normalized.y) < 1e-9)
            assertTrue("z 不一致：$direction", abs(restored.z - normalized.z) < 1e-9)
        }
    }

    @Test
    fun `立方体六面的中心方向正确`() {
        val expected = mapOf(
            SkyRenderer.CubeFace.POS_X to Vec3(1.0, 0.0, 0.0),
            SkyRenderer.CubeFace.NEG_X to Vec3(-1.0, 0.0, 0.0),
            SkyRenderer.CubeFace.POS_Y to Vec3(0.0, 1.0, 0.0),
            SkyRenderer.CubeFace.NEG_Y to Vec3(0.0, -1.0, 0.0),
            SkyRenderer.CubeFace.POS_Z to Vec3(0.0, 0.0, 1.0),
            SkyRenderer.CubeFace.NEG_Z to Vec3(0.0, 0.0, -1.0),
        )
        expected.forEach { (face, direction) ->
            val actual = SkyRenderer.directionForFace(face, 0.0, 0.0)
            assertEquals("${face.fileSuffix} x", direction.x, actual.x, 1e-9)
            assertEquals("${face.fileSuffix} y", direction.y, actual.y, 1e-9)
            assertEquals("${face.fileSuffix} z", direction.z, actual.z, 1e-9)
        }
    }

    @Test
    fun `立方体面的四角是归一化方向`() {
        SkyRenderer.CubeFace.entries.forEach { face ->
            listOf(-1.0 to -1.0, 1.0 to -1.0, -1.0 to 1.0, 1.0 to 1.0).forEach { (s, t) ->
                assertEquals(1.0, SkyRenderer.directionForFace(face, s, t).length(), 1e-9)
            }
        }
    }

    /**
     * 立方体面只能看见自己朝向内的方向。
     *
     * 锁的不变式：`pixelFor` 对**面背侧**与**视场外**的方向返回 `NaN`。
     *
     * 为什么必须锁：不判这条时，面背后的星系会因为 `depth → 0` 被算出
     * 21355 px 的"贴片直径"，于是一次 128² 的立方体烘焙跑 32 s（实测），
     * 而画面上什么都看不到。修复后同样的烘焙 2 s。
     */
    @Test
    fun `立方体面看不见背后的方向`() {
        val projection = CubeFaceProjection(64, SkyRenderer.CubeFace.POS_X)
        // 正中心：本面可见。
        assertTrue(!projection.pixelFor(Vec3(1.0, 0.0, 0.0)).first.isNaN())
        // 正对面：不可见。
        assertTrue(projection.pixelFor(Vec3(-1.0, 0.0, 0.0)).first.isNaN())
        // 近乎垂直背面（depth ≈ 0）：必须跳过，不能给出天文数字的像素位置。
        assertTrue(projection.pixelFor(Vec3(-3.0, 0.5, 0.2).normalized()).first.isNaN())
        // 在本面朝向一侧，但已经超出 90° 视场（|t| > 1.02）：也不画。
        assertTrue(projection.pixelFor(Vec3(1.0, 2.0, 0.0).normalized()).first.isNaN())
    }

    @Test
    fun `同 seed 的同一天球完全一致`() {
        val parameters = SkyParameters.galaxy(7L)
        val first = SkyModel(parameters)
        val second = SkyModel(parameters)
        val directions = listOf(
            Vec3(0.0, 0.0, 1.0),
            Vec3(0.3, 0.8, 0.5),
            Vec3(-0.7, -0.2, 0.68),
        )
        directions.forEach { direction ->
            assertEquals(first.sample(direction).toHex(), second.sample(direction).toHex())
        }
    }

    @Test
    fun `不同 seed 给出不同天球`() {
        val first = SkyModel(SkyParameters.galaxy(7L))
        val second = SkyModel(SkyParameters.galaxy(8L))
        val direction = Vec3(0.2, 0.1, 0.97)
        assertNotEquals(first.sample(direction).toHex(), second.sample(direction).toHex())
    }

    @Test
    fun `银河带在带面上亮、在银极方向暗`() {
        val model = SkyModel(SkyParameters.galaxy(7L))
        // 银心方向（l=0, b=0）穿过整个内盘与核球，必须最亮。
        val towardCenter = model.directionForGalactic(0.0, 0.0)
        // 银极（b=90°）只穿过薄盘，几乎全黑。
        val towardPole = model.directionForGalactic(0.0, 90.0)
        val centerLuminance = model.sample(towardCenter).luminance()
        val poleLuminance = model.sample(towardPole).luminance()
        assertTrue("银心方向应有明显亮度：$centerLuminance", centerLuminance > 1e-3)
        assertTrue(
            "银极方向应比银心暗 20 倍以上（实际 ${centerLuminance / (poleLuminance + 1e-9)} 倍）",
            centerLuminance > poleLuminance * 20.0,
        )
    }

    @Test
    fun `银道坐标与天球方向互逆`() {
        val model = SkyModel(SkyParameters.galaxy(7L))
        listOf(0.0 to 0.0, 90.0 to 12.0, 210.0 to -45.0, 330.0 to 78.0).forEach { (l, b) ->
            val direction = model.directionForGalactic(l, b)
            val (restoredLongitude, restoredLatitude) = model.galacticCoordinates(direction)
            assertTrue("经度不一致：$l → $restoredLongitude", abs(wrapDegrees(restoredLongitude - l)) < 1e-6)
            assertTrue("纬度不一致：$b → $restoredLatitude", abs(restoredLatitude - b) < 1e-6)
        }
    }

    @Test
    fun `银河带方向被尘埃压暗且透射率不低于下限`() {
        val model = SkyModel(SkyParameters.galaxy(7L))
        val sample = model.newSample()
        // 银心附近：视线穿过整条盘的尘埃，透射率应明显小于 1。
        model.sampleInto(model.directionForGalactic(0.0, 0.0), sample)
        val minimum = model.parameters.minimumTransmission
        assertTrue("银心方向应被尘埃压暗：transmission=${sample.transmission}", sample.transmission < 0.9)
        assertTrue("透射率不该突破下限：${sample.transmission}", sample.transmission >= minimum - 1e-9)
    }

    @Test
    fun `星系团模式的成员数量与配置一致`() {
        val model = SkyModel(SkyParameters.cluster(7L))
        assertEquals(220, model.galaxyCount())
        assertEquals(SkyMode.CLUSTER, SkyParameters.cluster(7L).mode)
    }

    @Test
    fun `星系模式放的是近邻星系而不是团成员`() {
        val model = SkyModel(SkyParameters.galaxy(7L))
        assertTrue("星系模式应至少有实测的近邻星系：${model.galaxyCount()}", model.galaxyCount() >= 10)
        // 近邻星系用星表名，团成员用 member- 前缀。
        assertTrue(
            "不应出现团成员",
            model.galaxyField.galaxies.none { it.id.startsWith("member-") },
        )
    }

    @Test
    fun `星系列表里同时存在实测星系`() {
        val model = SkyModel(SkyParameters.galaxy(7L))
        val ids = model.galaxyField.galaxies.map { it.id.lowercase() }.toSet()
        listOf("m31", "m33", "lmc", "smc").forEach { expected ->
            assertTrue("应有 $expected（这是真实天文数据，不是随机摆的）", ids.contains(expected))
        }
    }

    @Test
    fun `实测星系用真实旋臂条数`() {
        val model = SkyModel(SkyParameters.galaxy(7L))
        val byId = model.galaxyField.galaxies.associateBy { it.id.lowercase() }
        // 见 GalaxyArmCatalog 的来源注释：M51 = 2 条旋臂的大设计，
        // M101 = 5 条（不对称），M104（草帽）= 透镜星系，没有旋臂。
        assertEquals("M51 应是大设计两臂", 2, byId.getValue("m51").parameters.armCount)
        assertEquals("M101 应是 5 臂", 5, byId.getValue("m101").parameters.armCount)
        assertEquals("M104 是透镜星系，没有旋臂", 0, byId.getValue("m104").parameters.armCount)
        assertEquals("M31 是两臂", 2, byId.getValue("m31").parameters.armCount)
    }

    @Test
    fun `同一天空里的旋臂条数跨越 0 到 5 臂`() {
        val model = SkyModel(SkyParameters.galaxy(7L))
        val armCounts = model.galaxyField.galaxies.map { it.parameters.armCount }
        val distinct = armCounts.toSet()
        assertTrue("条数应有多样性（实际 $distinct）", distinct.size >= 4)
        assertTrue("应有早型星系（0 臂）：$distinct", distinct.contains(0))
        assertTrue("应有多臂旋涡（≥4 臂）：$distinct", distinct.any { it >= 4 })
    }

    @Test
    fun `随机抽条数能覆盖 0 到 6 臂`() {
        val random = DeterministicRandom(2026L)
        val counts = (0 until 600).map {
            GalaxyArmLayout.randomFor(GalaxyShape.entries[random.nextInt(GalaxyShape.entries.size)], random)
                .majorArmCount
        }.toSet()
        // 0（椭圆 / 透镜）、1（不规则）、2–4（旋涡）、5–6（多臂）都必须真的出现，
        // 否则天球里看到的还是一族"条数统一"的星系。
        listOf(0, 1, 2, 3, 5, 6).forEach { expected ->
            assertTrue("应能抽到 $expected 臂（实际 $counts）", counts.contains(expected))
        }
    }

    @Test
    fun `星系团成员里既有早型也有多臂旋涡`() {
        val model = SkyModel(SkyParameters.cluster(7L))
        val armCounts = model.galaxyField.galaxies.map { it.parameters.armCount }.toSet()
        assertTrue("团成员应包含早型星系（0 臂）：$armCounts", armCounts.contains(0))
        assertTrue("团成员应包含带旋臂的盘星系：$armCounts", armCounts.any { it >= 1 })
    }

    @Test
    fun `团内弥漫光在核心方向最强`() {
        val model = SkyModel(SkyParameters.cluster(7L))
        val core = model.clusterCoreDirection()
        assertTrue("核心方向应接近 1：${model.clusterGlowProfile(core)}", model.clusterGlowProfile(core) > 0.9)
        val opposite = core * -1.0
        assertTrue("反向应接近 0：${model.clusterGlowProfile(opposite)}", model.clusterGlowProfile(opposite) < 0.02)
    }

    @Test
    fun `成员星系向团心聚集`() {
        val model = SkyModel(SkyParameters.cluster(7L))
        val core = model.clusterCoreDirection()
        val directions = model.clusterMemberDirections()
        assertEquals(220, directions.size)
        // 各向同性时与团心的平均点积为 0；聚集后应显著为正。
        val meanAlignment = directions.sumOf { it.dot(core) } / directions.size
        assertTrue("成员应偏向团心，实际平均点积=$meanAlignment", meanAlignment > 0.25)
    }

    @Test
    fun `成员星系可以覆盖整片天空而不是只沿一条带`() {
        val model = SkyModel(SkyParameters.cluster(7L))
        val core = model.clusterCoreDirection()
        // 统计远离团心（> 60°）的成员：聚集参数 0.55 不该把天空清空。
        val farCount = model.clusterMemberDirections().count { it.dot(core) < 0.5 }
        assertTrue("远处成员太少（$farCount）：星系团会像一坨斑点而不是'团'", farCount > 10)
    }

    @Test
    fun `等距圆柱渲染确定且非全黑`() {
        val model = SkyModel(SkyParameters.galaxy(7L))
        val first = SkyRenderer.renderEquirect(model, 128, supersample = 1)
        val second = SkyRenderer.renderEquirect(model, 128, supersample = 1)
        assertEquals(first.fingerprint(), second.fingerprint())
        assertTrue("星场与带至少应该有点亮度", first.metrics().meanLuminance > 0.0)
    }

    @Test
    fun `六面立方体互不相同且确定`() {
        val model = SkyModel(SkyParameters.galaxy(11L))
        val fingerprints = SkyRenderer.CubeFace.entries.map { face ->
            val first = SkyRenderer.renderCubeFace(model, face, 32, supersample = 1)
            val second = SkyRenderer.renderCubeFace(model, face, 32, supersample = 1)
            assertEquals("${face.fileSuffix} 不确定", first.fingerprint(), second.fingerprint())
            first.fingerprint()
        }
        assertEquals("六个面应互不相同", 6, fingerprints.toSet().size)
    }

    @Test
    fun `等距圆柱渲染包含星点且不是全黑`() {
        val model = SkyModel(SkyParameters.galaxy(7L))
        val result = SkyRenderer.renderSkyEquirect(
            model,
            256,
            SkyRenderOptions(supersample = 1),
        )
        assertTrue("应画出星点：${result.starCount}", result.starCount > 0)
        assertTrue("应画出近邻星系：${result.galaxyCount}", result.galaxyCount > 0)
        assertTrue("平均亮度不能是 0", result.buffer.metrics().meanLuminance > 0.0)
    }

    @Test
    fun `关掉星点后整图变暗`() {
        val model = SkyModel(SkyParameters.galaxy(7L))
        val withStars = SkyRenderer.renderSkyEquirect(model, 128, SkyRenderOptions(supersample = 1))
        val withoutStars = SkyRenderer.renderSkyEquirect(
            model,
            128,
            SkyRenderOptions(supersample = 1, starsEnabled = false),
        )
        assertEquals(0, withoutStars.starCount)
        assertTrue(
            "星点应贡献一部分亮度：${withStars.buffer.metrics().meanLuminance} vs ${withoutStars.buffer.metrics().meanLuminance}",
            withStars.buffer.metrics().meanLuminance > withoutStars.buffer.metrics().meanLuminance,
        )
    }

    /** 把角度差折算到 `(-180, 180]`。 */
    private fun wrapDegrees(degrees: Double): Double {
        var wrapped = degrees % 360.0
        if (wrapped > 180.0) wrapped -= 360.0
        if (wrapped <= -180.0) wrapped += 360.0
        return wrapped
    }
}
