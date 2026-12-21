package com.spacetraveler.musicbox

import com.spacetraveler.musicbox.body.BodyBake
import com.spacetraveler.musicbox.body.BodyBakeSpec
import com.spacetraveler.musicbox.body.BodyDescriptor
import com.spacetraveler.musicbox.body.BodyDescriptorCodec
import com.spacetraveler.musicbox.body.BodyIdentity
import com.spacetraveler.musicbox.body.BodyModelSpec
import com.spacetraveler.musicbox.body.BodySizeTier
import com.spacetraveler.celestial.appearance.PlanetAppearance
import com.spacetraveler.celestial.appearance.PlanetPreset
import com.spacetraveler.math.DoubleVec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 天体档案：JSON 往返 + 纯函数烘焙。
 *
 * 这些用例全部跑在 **JVM**（不加载 Android）：`JsonCodec` 与 `BodyBake` 是纯 Kotlin，
 * 一旦有人在里面 import 了 `org.json` / `android.graphics`，这里会立刻炸。
 */
class MusicBoxBodyTest {

    private fun sampleDescriptor(seed: Long = 20261208L): BodyDescriptor {
        val appearance = PlanetAppearance.of(PlanetPreset.EARTHLIKE, seed)
        return BodyDescriptor(
            identity = BodyIdentity(
                fingerprint = "deadbeefdeadbeef",
                originSystemId = "sol",
                originBodyLabel = "Earth",
                displayName = "故乡",
                bodyClass = "terrestrial",
                landingClass = "rocky",
                radiusKm = 6371.0,
                collectedAtMs = 1_700_000_000_000L,
            ),
            appearance = appearance,
            rings = null,
            model = BodyModelSpec(),
            bake = BodyBakeSpec(),
        )
    }

    @Test
    fun `descriptor 往返保留全部字段`() {
        val original = sampleDescriptor()
        val text = BodyDescriptorCodec.encode(original)
        val decoded = BodyDescriptorCodec.decode(text)
        assertNotNull("解码失败：$text", decoded)
        val actual = decoded!!
        assertEquals(original.identity, actual.identity)
        assertEquals(original.model, actual.model)
        assertEquals(original.rings, actual.rings)
        assertEquals(original.appearance.seed, actual.appearance.seed)
        assertEquals(original.appearance.preset, actual.appearance.preset)
        assertEquals(original.appearance.kind, actual.appearance.kind)
        assertEquals(original.appearance.palette.size, actual.appearance.palette.size)
        assertEquals(
            original.appearance.atmosphere.strength,
            actual.appearance.atmosphere.strength,
            1e-6,
        )
        assertEquals(original.bake.recipeVersion, actual.bake.recipeVersion)
        // 尺寸档位随档案走（赠予给别人时同一档）；直径由档位派生，两份必须一致
        assertEquals(original.size, actual.size)
        assertEquals(5, actual.size.tier)
        assertEquals(0.035f, actual.size.diameterM, 1e-6f)
        assertEquals("radiusKm", actual.size.source)
    }

    @Test
    fun `旧档案缺 size 段时按半径现算`() {
        // 模拟"上一版写的 body.json"：删掉 size 段仍要能读，且档位与新建天体一致
        val text = BodyDescriptorCodec.encode(sampleDescriptor())
        val withoutSize = text.replace(Regex(",\"size\":\\{[^}]*\\}"), "")
        assertTrue("测试前提：确实删掉了 size 段", !withoutSize.contains("\"size\""))
        val decoded = BodyDescriptorCodec.decode(withoutSize)
        assertNotNull("缺 size 段不该让整张唱片读不出来：$withoutSize", decoded)
        assertEquals(5, decoded!!.size.tier)
        assertEquals(0.035f, decoded.size.diameterM, 1e-6f)
    }

    @Test
    fun `档位越界只夹取不拒绝整份档案`() {
        val text = BodyDescriptorCodec.encode(sampleDescriptor())
            .replace("\"tier\":5", "\"tier\":99")
        val decoded = BodyDescriptorCodec.decode(text)
        assertNotNull("越界档位不该让整张唱片读不出来", decoded)
        assertEquals(BodySizeTier.TIER_COUNT - 1, decoded!!.size.tier)
        assertEquals(BodySizeTier.MAX_DIAMETER_M, decoded.size.diameterM, 1e-6f)
    }

    @Test
    fun `同一份配方两次编码字节一致`() {
        val descriptor = sampleDescriptor()
        assertEquals(BodyDescriptorCodec.encode(descriptor), BodyDescriptorCodec.encode(descriptor))
    }

    @Test
    fun `坏 JSON 返回 null 而不是抛异常`() {
        assertNull(BodyDescriptorCodec.decode(""))
        assertNull(BodyDescriptorCodec.decode("{"))
        assertNull(BodyDescriptorCodec.decode("[]"))
        assertNull(BodyDescriptorCodec.decode("""{"identity":{}}"""))
    }

    @Test
    fun `贴图烘焙是同种子确定且尺寸正确`() {
        val appearance = PlanetAppearance.of(PlanetPreset.MARTIAN, 42L)
        val first = BodyBake.bakeAlbedo(appearance, 64, 32)
        val second = BodyBake.bakeAlbedo(appearance, 64, 32)
        assertEquals(64 * 32, first.size)
        assertTrue("同种子两次烘焙结果必须完全一致", first.contentEquals(second))
    }

    @Test
    fun `不同种子烘焙出不同贴图`() {
        val a = BodyBake.bakeAlbedo(PlanetAppearance.of(PlanetPreset.MARTIAN, 1L), 32, 16)
        val b = BodyBake.bakeAlbedo(PlanetAppearance.of(PlanetPreset.MARTIAN, 2L), 32, 16)
        assertTrue("两个种子不该画出同一颗星球", !a.contentEquals(b))
    }

    @Test
    fun `贴图不烘焙光照 - 北极与南极都不是纯黑`() {
        // 需求：贴图是"纯反照率"，光照由运行时决定（否则自转时明暗会跟着转）
        val appearance = PlanetAppearance.of(PlanetPreset.EARTHLIKE, 7L)
        val pixels = BodyBake.bakeAlbedo(appearance, 32, 16)
        // 南极点（最后一行第一个像素）与北极点都应有可见亮度
        val north = pixels.first()
        val south = pixels.last()
        assertTrue("北极不该是纯黑：${north.toUInt().toString(16)}", (north and 0xFF) > 8)
        assertTrue("南极不该是纯黑：${south.toUInt().toString(16)}", (south and 0xFF) > 8)
    }

    @Test
    fun `方向到贴图坐标 - 北极落在第 0 行 赤道落在中间行`() {
        // 返回值是**像素下标**（行优先），不是归一化 v：北极 = 第 0 行，赤道 = height/2
        val (_, yNorth) = BodyBake.directionToTexel(DoubleVec3(0.0, 1.0, 0.0), 4, 4)
        val (_, yEquator) = BodyBake.directionToTexel(DoubleVec3(1.0, 0.0, 0.0), 4, 4)
        assertEquals(0.0, yNorth, 1e-9)
        assertEquals(2.0, yEquator, 1e-9)
    }

    @Test
    fun `图标烘焙尺寸正确且中心（正对光源处）最亮`() {
        val appearance = PlanetAppearance.of(PlanetPreset.EARTHLIKE, 11L)
        val icon = BodyBake.bakeIcon(appearance, 32)
        assertEquals(32 * 32, icon.size)
        val center = icon[16 * 32 + 16]
        val corner = icon[0]
        val centerLuma = (center ushr 16 and 0xFF) + (center ushr 8 and 0xFF) + (center and 0xFF)
        val cornerLuma = (corner ushr 16 and 0xFF) + (corner ushr 8 and 0xFF) + (corner and 0xFF)
        assertTrue("圆盘中心应比圆盘外（角落）亮，实际 $centerLuma vs $cornerLuma", centerLuma > cornerLuma)
    }
}
