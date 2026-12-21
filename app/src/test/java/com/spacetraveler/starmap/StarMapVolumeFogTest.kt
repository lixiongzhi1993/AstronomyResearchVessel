package com.spacetraveler.starmap

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream

/**
 * 体积雾：星系以上是一整片密度场，星系及更近是空的。
 * 覆盖度不超过 0.40。着色器没绑上时真机路径退回模拟器。
 */
class StarMapVolumeFogTest {

    @Test
    fun `星系以上仍有密度场`() {
        val field = StarMapDensityField.build(
            sampleCatalog(),
            StarMapView.HOME.copy(viewRadiusMpc = 500.0),
        )
        assertTrue(!field.isClear)
        assertTrue(field.sample(8.0, 0.0, 0.0) > 0f)
        assertTrue(field.opacity <= StarMapDensityField.MAX_ALPHA)
    }

    @Test
    fun `质量更大的群把密度场堆得更高`() {
        val light = StarMapDensityField.build(catalogOf(1), StarMapView.HOME)
        val heavy = StarMapDensityField.build(catalogOf(400), StarMapView.HOME)
        assertTrue(heavy.peak > light.peak)
    }

    @Test
    fun `星系尺度不画体积雾`() {
        val field = StarMapDensityField.build(
            sampleCatalog(),
            StarMapView.HOME.copy(viewRadiusMpc = 0.2),
        )
        assertTrue(field.isClear)
        assertEquals(0.0, StarMapScale.fogStrength(0.2), 0.0)
        assertEquals(1.0, StarMapScale.fogStrength(500.0), 0.0)
    }

    @Test
    fun `有密度的地方都留着雾且尖峰更浓`() {
        val empty = ChartCatalog(emptyList(), IntArray(0), IntArray(0))
        val flat = StarMapDensityField.build(empty, StarMapView.HOME, fogVolume { 1f })
        assertTrue(!flat.isClear)
        val flatSample = flat.sample(0.0, 0.0, 0.0)
        assertTrue(flatSample > 0f)
        assertTrue(flatSample < 0.5f)
        val ridged = StarMapDensityField.build(empty, StarMapView.HOME, fogVolume { index -> if (index == 0) 20f else 1f })
        val spike = ridged.sample(-1_500.0, -1_500.0, -1_500.0)
        val background = ridged.sample(1_500.0, 1_500.0, 1_500.0)
        assertTrue(spike > background)
        assertTrue(background > 0f)
    }

    @Test
    fun `雾的颜色固定为淡紫且与光点色板无关`() {
        assertTrue(StarMapDensityField.BLUE > StarMapDensityField.RED)
        assertTrue(StarMapDensityField.RED > StarMapDensityField.GREEN)
        val spiral = GalaxyIntegratedLight.srgb(spiralPgc())
        assertTrue(spiral[1] > spiral[0])
        assertTrue(StarMapDensityField.BLUE > StarMapDensityField.RED)
        assertTrue(StarMapDensityField.RED > StarMapDensityField.GREEN)
        assertTrue(StarMapDensityField.RED > 0.6f)
    }

    @Test
    fun `视线穿过星系比擦边浓且不超过四成覆盖`() {
        val hit = GpuVolumeFog.march(
            eyeMpc = ChartVector(0.0, 0.0, -2_000.0),
            directionUnit = ChartVector(0.0, 0.0, 1.0),
            galaxiesMpc = listOf(ChartVector.ZERO),
            marchLengthMpc = 4_000.0,
        )
        val miss = GpuVolumeFog.march(
            eyeMpc = ChartVector(8_000.0, 0.0, -2_000.0),
            directionUnit = ChartVector(0.0, 0.0, 1.0),
            galaxiesMpc = listOf(ChartVector.ZERO),
            marchLengthMpc = 4_000.0,
        )
        assertTrue(hit.alpha > miss.alpha)
        assertTrue(hit.alpha > 0.05f)
        assertTrue(hit.alpha <= GpuVolumeFog.MAX_ALPHA)
        assertTrue(miss.alpha < 0.02f)
    }

    @Test
    fun `真机路径在着色器未绑定时退回模拟器版`() {
        assertEquals(
            StarMapFogPath.EMULATOR,
            StarMapVolumeFog.resolvedPath(StarMapFogPath.DEVICE_GPU, shaderBound = false),
        )
        assertEquals(
            StarMapFogPath.DEVICE_GPU,
            StarMapVolumeFog.resolvedPath(StarMapFogPath.DEVICE_GPU, shaderBound = true),
        )
        val pixels = StarMapFogSprite.argb()
        val side = StarMapFogSprite.SIDE_PX
        val center = pixels[(side / 2) * side + side / 2] ushr 24
        assertEquals(0, pixels[0] ushr 24)
        assertTrue(center > 200)
    }

    /** 两颗靠在一起，第三颗稍远。三颗都会落进原点附近的格子。 */
    private fun sampleCatalog(): ChartCatalog = ChartCatalog(
        groups = listOf(
            GalaxyGroupRecord(1, 4, ChartVector(8.0, 0.0, 0.0)),
            GalaxyGroupRecord(2, 2, ChartVector(12.0, 1.0, 0.0)),
            GalaxyGroupRecord(3, 1, ChartVector(40.0, 0.0, 0.0)),
        ),
        linkFrom = intArrayOf(0),
        linkTo = intArrayOf(1),
    )

    /** 原点一颗群，成员数由调用方给。 */
    private fun catalogOf(members: Int): ChartCatalog = ChartCatalog(
        groups = listOf(GalaxyGroupRecord(1, members, ChartVector.ZERO)),
        linkFrom = IntArray(0),
        linkTo = IntArray(0),
    )

    /** 抽到旋涡（蓝高于红）的一个 PGC。 */
    private fun spiralPgc(): Int = (1..500).first { pgc ->
        val color = GalaxyIntegratedLight.srgb(pgc)
        color[2] > color[0]
    }

    /** 4³ 密度格、半宽 2000 Mpc。下标 0 的格心大约在 (−1500, −1500, −1500)。 */
    private fun fogVolume(valueAt: (Int) -> Float): ChartTracerVolume {
        val resolution = 4
        val count = resolution * resolution * resolution
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            out.write("UW3D".toByteArray(Charsets.US_ASCII))
            out.writeInt(1)
            out.writeInt(1)
            out.writeInt(resolution)
            out.writeFloat(2_000f)
            out.writeFloat(0f)
            out.writeFloat(0f)
            out.writeFloat(0f)
            repeat(count) { index -> out.writeFloat(valueAt(index)) }
        }
        return ChartTracerVolume.parse(bytes.toByteArray(), includeFog = true)
    }
}
