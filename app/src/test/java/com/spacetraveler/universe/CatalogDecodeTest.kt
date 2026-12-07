package com.spacetraveler.universe

import com.spacetraveler.universe.DeepSkyCatalog
import com.spacetraveler.universe.DeepSkyType
import com.spacetraveler.universe.GalaxyClass
import com.spacetraveler.universe.GalaxyMorphology
import com.spacetraveler.universe.LuminosityClass
import com.spacetraveler.universe.SpectralType
import com.spacetraveler.universe.StarCatalog
import com.spacetraveler.universe.StellarClass
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 星表二进制格式（`STC2` / `DSC3`）的**字节级**解码单测。
 *
 * ## 为什么必须在这里测，而不是等真机看日志
 *
 * 三段编码（距离 / 光谱型 / 星系形态 + 表面亮度 + 红移）都是**位运算 + 定点数**：
 * 错一位（`uint16` 当成有符号、哨兵值判反、零点写错）不会崩，只会让"距离全部变成
 * 6553 pc""所有星系都是椭圆"这种**看不出来是 bug** 的结果。手写字节再断言是唯一
 * 能钉住它的办法，而且不需要模拟器。
 *
 * 编码规则与生成脚本必须一致：
 * - 恒星：`tools/star-catalog/build_star_catalog.ps1`（`STC2`）
 * - 深空：`tools/deep-sky/build_deep_sky_catalog.py`（`DSC3`）
 *
 * 注意：解析器用 `android.util.Log` 输出日志，JVM 单测要能在不 mock 的情况下跑，
 * 依赖 `app/build.gradle.kts` 里的 `unitTests.isReturnDefaultValues = true`。
 */
class CatalogDecodeTest {

    // ---------------------------------------------------------------- 恒星 STC2

    @Test
    fun `恒星的距离与光谱型能正确解码`() {
        val bytes =
            starCatalogBytes(
                listOf(
                    StarRecord(
                        raHours = 5.5f,
                        decDegrees = -20.25f,
                        magnitude = 1.25f,
                        colorIndex = 0.65f,
                        // 12.3 pc：真实比邻星量级，能检出 0.1 pc 步长写错
                        distanceParsecs = 12.3f,
                        // G2V：光谱类 4（G）× 6 + 光度级 4（V）
                        spectralCode = 4 * 6 + 4,
                    ),
                ),
            )

        val catalog = StarCatalog.parse(bytes, source = "test")
        assertNotNull("合法 STC2 必须解析成功", catalog)
        val star = catalog!!.stars.single()
        assertEquals(1.25f, star.magnitude, 0.03f)
        assertEquals(0.65f, star.colorIndex, 0.02f)
        assertEquals("距离按 0.1 pc 步长编码", 12.3f, star.distanceParsecs!!, 0.05f)
        assertEquals(
            SpectralType(StellarClass.G, LuminosityClass.MAIN_SEQUENCE),
            star.spectralType,
        )
    }

    @Test
    fun `恒星的距离与光谱型缺失时是 null 而不是 0`() {
        // 0 与 255 是两个哨兵：距离未知、光谱未知。都当成 0 会让"未知"变成"就在原点"
        val bytes =
            starCatalogBytes(
                listOf(
                    StarRecord(
                        raHours = 12f,
                        decDegrees = 0f,
                        magnitude = 6f,
                        colorIndex = 0.5f,
                        distanceParsecs = null,
                        spectralCode = 255,
                    ),
                ),
            )

        val star = StarCatalog.parse(bytes, source = "test")!!.stars.single()
        assertNull(star.distanceParsecs)
        assertNull(star.spectralType)
    }

    @Test
    fun `恒星表魔数或长度不符时整表判失败`() {
        val good =
            starCatalogBytes(
                listOf(StarRecord(1f, 2f, 3f, 0.5f, distanceParsecs = 4f, spectralCode = 255)),
            )
        // 魔数错：上一版 STC1 的文件必须走降级路径，不能"尽力解析"
        val wrongMagic = good.copyOf().also { it[3] = '1'.code.toByte() }
        assertNull(StarCatalog.parse(wrongMagic, source = "test"))

        // 少一个字节：半个星表比没有更糟
        assertNull(StarCatalog.parse(good.copyOf(good.size - 1), source = "test"))
    }

    // ---------------------------------------------------------------- 深空 DSC3

    @Test
    fun `深空的形态 表面亮度 红移能正确解码`() {
        val bytes =
            deepSkyBytes(
                listOf(
                    DeepSkyRecord(
                        name = "M31 Andromeda Galaxy",
                        type = DeepSkyType.GALAXY,
                        raHours = 0.71f,
                        decDegrees = 41.3f,
                        magnitude = 3.4f,
                        majorAxisArcmin = 190f,
                        minorAxisArcmin = 60f,
                        positionAngleDegrees = 35f,
                        // 近邻星系**故意没有**红移距离（本动速度主导），只有红移本身
                        distanceKly = null,
                        // SBb：棒旋 3 × 8 + 阶段 b（2）
                        morphologyCode = 3 * 8 + 2,
                        surfaceBrightness = 22.5f,
                        redshift = 0.0123f,
                    ),
                ),
            )

        val object_ = DeepSkyCatalog.parse(bytes, source = "test")!!.objects.single()
        assertEquals("M31 Andromeda Galaxy", object_.name)
        assertEquals(DeepSkyType.GALAXY, object_.type)
        assertNull("邻近星系不该有哈勃流距离", object_.distanceLightYears)

        val morphology = object_.morphology
        assertNotNull("形态不能丢", morphology)
        assertEquals(GalaxyClass.BARRED_SPIRAL, morphology!!.galaxyClass)
        assertEquals(2, morphology.stage)
        assertEquals("b", morphology.stageLabel)
        assertTrue("棒旋必须带棒", morphology.barred)
        assertTrue("旋涡类才算有盘", morphology.isDiscGalaxy)

        assertEquals(22.5f, object_.surfaceBrightness!!, 0.05f)
        assertEquals(0.0123f, object_.redshift!!, 0.000002f)
    }

    @Test
    fun `深空的缺失字段一律还原成 null`() {
        val bytes =
            deepSkyBytes(
                listOf(
                    DeepSkyRecord(
                        name = "Anonymous",
                        type = DeepSkyType.NEBULA,
                        raHours = 18.5f,
                        decDegrees = -5f,
                        // 星等、短轴、位置角、形态、表面亮度、红移全部缺失
                        magnitude = null,
                        majorAxisArcmin = 12f,
                        minorAxisArcmin = null,
                        positionAngleDegrees = null,
                        distanceKly = null,
                        morphologyCode = GalaxyMorphology.UNKNOWN_CODE,
                        surfaceBrightness = null,
                        redshift = null,
                    ),
                ),
            )

        val object_ = DeepSkyCatalog.parse(bytes, source = "test")!!.objects.single()
        assertNull(object_.magnitude)
        assertNull(object_.minorAxisArcmin)
        assertNull(object_.positionAngleDegrees)
        assertNull(object_.morphology)
        assertNull(object_.surfaceBrightness)
        assertNull(object_.redshift)
    }

    @Test
    fun `深空表魔数与版本不符时整表判失败`() {
        val good =
            deepSkyBytes(
                listOf(
                    DeepSkyRecord("X", DeepSkyType.GALAXY, 1f, 2f, 9f, 10f, null, null, 5, 255, null, null),
                ),
            )
        // 上一版 DSC2 的文件必须判失败：记录长度从 17 变 23，混读会错位成一堆假天体
        val oldVersion = good.copyOf().also { it[3] = '2'.code.toByte() }
        assertNull(DeepSkyCatalog.parse(oldVersion, source = "test"))
    }

    // ---------------------------------------------------------------- 编码工具

    /** 一颗待编码的恒星（字段与 `STC2` 一一对应）。 */
    private data class StarRecord(
        val raHours: Float,
        val decDegrees: Float,
        val magnitude: Float,
        val colorIndex: Float,
        /** `null` = 未知（写 0 哨兵）。 */
        val distanceParsecs: Float?,
        /** 光谱码 `类 × 6 + 光度级`；255 = 未知。 */
        val spectralCode: Int,
    )

    /** 一个待编码的深空天体（字段与 `DSC3` 一一对应）。 */
    private data class DeepSkyRecord(
        val name: String,
        val type: DeepSkyType,
        val raHours: Float,
        val decDegrees: Float,
        /** `null` = 未知（写 255 哨兵）。 */
        val magnitude: Float?,
        val majorAxisArcmin: Float,
        val minorAxisArcmin: Float?,
        val positionAngleDegrees: Float?,
        /** 距离（千光年）；`null` = 未知（写 0 哨兵）。 */
        val distanceKly: Int?,
        /** 形态码 `类 × 8 + 阶段`；255 = 未知。 */
        val morphologyCode: Int,
        /** 表面亮度（mag/arcsec²）；`null` = 未知（写 255 哨兵）。 */
        val surfaceBrightness: Float?,
        val redshift: Float?,
    )

    /** 按 `STC2` 规则编码整份星表（含文件头）。 */
    private fun starCatalogBytes(stars: List<StarRecord>): ByteArray {
        val buffer = ByteBuffer.allocate(HEADER_BYTES + stars.size * STAR_BYTES).order(ByteOrder.LITTLE_ENDIAN)
        buffer.put("STC2".toByteArray(Charsets.US_ASCII))
        buffer.putShort(2)
        buffer.putInt(stars.size)
        stars.forEach { star ->
            buffer.putShort(Math.round(star.raHours / 24f * 65535f).toShort())
            buffer.putShort((Math.round((star.decDegrees + 90f) / 180f * 65535f) - 32768).toShort())
            buffer.put(Math.round((star.magnitude + 2f) * 20f).toByte())
            buffer.put(Math.round((star.colorIndex + 0.5f) * 40f).toByte())
            buffer.putShort(Math.round((star.distanceParsecs ?: 0f) / 0.1f).toShort())
            buffer.put(star.spectralCode.toByte())
        }
        return buffer.array()
    }

    /** 按 `DSC3` 规则编码整份星表（含文件头）。 */
    private fun deepSkyBytes(objects: List<DeepSkyRecord>): ByteArray {
        val typeCodes = DeepSkyType.entries
        val encoded =
            objects.map { object_ ->
                val nameBytes = object_.name.toByteArray(Charsets.UTF_8)
                object_ to nameBytes
            }
        val size = HEADER_BYTES + encoded.sumOf { (_, name) -> DEEP_SKY_FIXED_BYTES + name.size }
        val buffer = ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
        buffer.put("DSC3".toByteArray(Charsets.US_ASCII))
        buffer.putShort(3)
        buffer.putInt(encoded.size)
        encoded.forEach { (object_, nameBytes) ->
            buffer.putShort(Math.round(object_.raHours / 24f * 65535f).toShort())
            buffer.putShort((Math.round((object_.decDegrees + 90f) / 180f * 65535f) - 32768).toShort())
            buffer.put((object_.magnitude?.let { Math.round((it + 5f) * 10f) } ?: 255).toByte())
            buffer.putShort(Math.round(object_.majorAxisArcmin * 100f).toShort())
            buffer.putShort((object_.minorAxisArcmin?.let { Math.round(it * 100f) } ?: 0).toShort())
            buffer.putShort((object_.positionAngleDegrees?.let { Math.round(it) } ?: -1).toShort())
            buffer.putInt(object_.distanceKly ?: 0)
            buffer.put(typeCodes.indexOf(object_.type).toByte())
            buffer.put(object_.morphologyCode.toByte())
            buffer.put(
                (object_.surfaceBrightness?.let { Math.round((it - SURFACE_BRIGHTNESS_OFFSET) * 10f) } ?: 255).toByte(),
            )
            buffer.putInt(
                (object_.redshift?.let { Math.round(it * 1_000_000f) } ?: 0),
            )
            buffer.put(nameBytes.size.toByte())
            buffer.put(nameBytes)
        }
        return buffer.array()
    }

    private companion object {
        /** 与 `StarCatalog` 的 `HEADER_BYTES` / `STAR_BYTES` 保持一致。 */
        const val HEADER_BYTES = 10
        const val STAR_BYTES = 9

        /** 与 `DeepSkyCatalog` 的 `RECORD_FIXED_BYTES` 保持一致（名字之外的部分）。 */
        const val DEEP_SKY_FIXED_BYTES = 23

        /** 与生成脚本的 `SURFBR_OFFSET` 一致。 */
        const val SURFACE_BRIGHTNESS_OFFSET = 15f
    }
}
