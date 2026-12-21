package com.spacetraveler.universe

import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.SkyBody
import com.spacetraveler.universe.SkyBodyKind
import com.spacetraveler.universe.adapter.BODY_DISC_ATLAS_WIDTH_PX
import com.spacetraveler.universe.adapter.BODY_DISC_SLOT_COUNT
import com.spacetraveler.universe.adapter.BODY_DISC_TEXTURE_SIZE_PX
import com.spacetraveler.universe.adapter.BodyDiscSkin
import com.spacetraveler.universe.adapter.createBodyImpostorMeshModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 天体圆面**图集槽位**的自检（`ADR-0023` E4 的装配部分）。
 *
 * ## 为什么要单独测 UV 平移
 *
 * 天体层是「一个 mesh + 一份材质 + 一张贴图」一次 draw call。真实地球的圆面没有单独的
 * 材质，它只是图集右槽 —— **"地球显示成地球"完全靠顶点 UV 落在右槽**。
 * 这条平移写错一个 0.5，症状是"地球用通用灰面 / 金星用地球大洲"，
 * 而且两处都不会报错、不会崩溃，只能靠人眼发现。
 *
 * 所以这里直接断言：地球天体的 4 个 UV 全在 `[0.5, 1.0]`，其余天体全在 `[0, 0.5]`。
 */
class BodyDiscAtlasTest {

    /** 四边形所在球半径（米）；取一个与舷窗天球同量级的值。 */
    private val radiusM = 9.85f

    @Test
    fun `地球天体走地球槽 通用天体走通用槽`() {
        val earth = body(label = "地球", direction = Vec3(0f, 0f, -1f), discSkin = BodyDiscSkin.EARTH)
        val venus = body(label = "金星", direction = Vec3(0.1f, 0f, -1f), discSkin = BodyDiscSkin.GENERIC)
        val model = createBodyImpostorMeshModel(listOf(earth, venus), radiusM)

        // 每个天体 4 个顶点（无相位数据时走普通四边形），顺序就是入参顺序
        val uvs = model.uv0 ?: error("天体 mesh 必须带 uv0（图集槽位靠它选）")
        val earthU = uvs.take(4).map { it.x }
        val venusU = uvs.drop(4).take(4).map { it.x }
        assertEquals("两个天体共 8 个顶点", 8, model.positions.size)
        val share = 1f / BODY_DISC_SLOT_COUNT
        val earthStart = BodyDiscSkin.EARTH.slotIndex * share
        assertTrue(
            "地球 UV 必须落在地球槽 [$earthStart, ${earthStart + share}]：$earthU",
            earthU.all { it in earthStart..(earthStart + share) },
        )
        assertTrue(
            "通用天体 UV 必须落在通用槽 [0, $share]：$venusU",
            venusU.all { it in 0f..share },
        )
        assertTrue("两个槽必须真的不同：$earthU vs $venusU", earthU.min() >= earthStart && venusU.max() <= share)
    }

    @Test
    fun `每个槽的 UV 区间互不重叠`() {
        // 槽位写错一位的症状是"气巨用冰巨的条带 / 地球用荒漠的沙色"，
        // 而且不报错、不崩溃，只能靠人眼发现。所以逐个槽锁区间。
        for (skin in BodyDiscSkin.entries) {
            val start = skin.atlasUOrigin
            val end = skin.atlasU(1f)
            assertEquals("槽 ${skin.name} 的起点", skin.slotIndex.toFloat() / BODY_DISC_SLOT_COUNT, start, 0f)
            assertEquals(
                "槽 ${skin.name} 的宽度",
                1f / BODY_DISC_SLOT_COUNT,
                skin.atlasWidthShare,
                1e-6f,
            )
            assertEquals("槽 ${skin.name} 的终点", start + skin.atlasWidthShare, end, 1e-6f)
            // 相邻槽必须首尾相接、不重叠
            if (skin.slotIndex > 0) {
                assertEquals(
                    "槽 ${skin.name} 必须紧接上一个槽",
                    BodyDiscSkin.entries[skin.slotIndex - 1].atlasU(1f),
                    start,
                    1e-6f,
                )
            }
        }
    }

    @Test
    fun `图集宽度等于槽数乘单槽宽度`() {
        assertEquals(BODY_DISC_TEXTURE_SIZE_PX * BODY_DISC_SLOT_COUNT, BODY_DISC_ATLAS_WIDTH_PX)
        // 槽数必须与枚举一致：漏改一处就是"最后两类圆面没地方画"
        assertEquals(BodyDiscSkin.entries.size, BODY_DISC_SLOT_COUNT)
    }

    @Test
    fun `气巨天体UV落在气巨槽`() {
        val gas = body(label = "木星", direction = Vec3(0f, 0f, -1f), discSkin = BodyDiscSkin.GAS_GIANT)
        val model = createBodyImpostorMeshModel(listOf(gas), radiusM)
        val uvs = model.uv0 ?: error("天体 mesh 必须带 uv0")
        val share = 1f / BODY_DISC_SLOT_COUNT
        val expectedStart = BodyDiscSkin.GAS_GIANT.slotIndex * share
        assertTrue(
            "气巨 UV 必须落在槽 [$expectedStart, ${expectedStart + share}]：${uvs.map { it.x }}",
            uvs.all { it.x in expectedStart..(expectedStart + share) },
        )
    }

    @Test
    fun `反照率槽的顶点色是白 通用槽仍是生成侧 tint`() {
        // 槽里存反照率时，顶点色再乘 tint 等于叠两层滤色（地球实测大洲完全看不见）。
        // 通用槽只有强度没有颜色，顶点色必须保留 tint，否则金星 / 火星变成灰白点。
        val albedoSlots =
            BodyDiscSkin.entries.filter { it != BodyDiscSkin.GENERIC }
        for (skin in albedoSlots) {
            val one = body(label = "测试天体", direction = Vec3(0f, 0f, -1f), discSkin = skin)
            val model = createBodyImpostorMeshModel(listOf(one), radiusM)
            val colors = model.colors ?: error("天体 mesh 必须带顶点色")
            for (color in colors.take(4)) {
                assertEquals("${skin.name} 圆面的顶点红必须是 1", 1f, color.red, 1e-6f)
                assertEquals("${skin.name} 圆面的顶点绿必须是 1", 1f, color.green, 1e-6f)
                assertEquals("${skin.name} 圆面的顶点蓝必须是 1", 1f, color.blue, 1e-6f)
            }
        }
        val generic = body(label = "金星", direction = Vec3(0f, 0f, -1f), discSkin = BodyDiscSkin.GENERIC)
        val genericModel = createBodyImpostorMeshModel(listOf(generic), radiusM)
        val genericColor = genericModel.colors!!.first()
        assertEquals("通用槽仍是 tint 红", 0.2f, genericColor.red, 1e-6f)
        assertEquals("通用槽仍是 tint 蓝", 0.4f, genericColor.blue, 1e-6f)
    }

    @Test
    fun `地球槽的顶点色是白 其余天体仍是生成侧 tint`() {
        // 右槽里存的是真实反照率；顶点色再乘 tint 会让地球叠两层滤色（大洲看不见）。
        // 左槽只有强度没有颜色，顶点色必须保留 tint，否则金星 / 火星会变成灰白点。
        val earth = body(label = "地球", direction = Vec3(0f, 0f, -1f), discSkin = BodyDiscSkin.EARTH)
        val venus = body(label = "金星", direction = Vec3(0.1f, 0f, -1f), discSkin = BodyDiscSkin.GENERIC)
        val model = createBodyImpostorMeshModel(listOf(earth, venus), radiusM)
        val colors = model.colors ?: error("天体 mesh 必须带顶点色")
        val earthColors = colors.take(4)
        val venusColors = colors.drop(4).take(4)
        for (color in earthColors) {
            assertEquals("地球圆面的顶点红必须是 1", 1f, color.red, 1e-6f)
            assertEquals("地球圆面的顶点绿必须是 1", 1f, color.green, 1e-6f)
            assertEquals("地球圆面的顶点蓝必须是 1", 1f, color.blue, 1e-6f)
        }
        assertEquals("其余天体仍应是生成侧 tint 的红", 0.2f, venusColors.first().red, 1e-6f)
        assertEquals("其余天体仍应是生成侧 tint 的蓝", 0.4f, venusColors.first().blue, 1e-6f)
    }

    @Test
    fun `退化回加法圆面时地球也保留 tint`() {
        // `discAtlas = false` 时地球采样的是单张通用贴图（只有强度），
        // 顶点色必须回到 tint，否则它会比别的行星暗一大截。
        val earth = body(label = "地球", direction = Vec3(0f, 0f, -1f), discSkin = BodyDiscSkin.EARTH)
        val model = createBodyImpostorMeshModel(listOf(earth), radiusM, discAtlas = false)
        val colors = model.colors ?: error("天体 mesh 必须带顶点色")
        assertEquals("退化路径的地球顶点红应是 tint", 0.2f, colors.first().red, 1e-6f)
    }

    /** 造一个最小可用的天体（无相位数据 ⇒ 走普通四边形，UV 只有 4 个）。 */
    private fun body(label: String, direction: Vec3, discSkin: BodyDiscSkin): SkyBody =
        SkyBody(
            direction = direction,
            halfAngleDegrees = 1.0f,
            red = 0.2f,
            green = 0.3f,
            blue = 0.4f,
            kind = SkyBodyKind.PLANET,
            label = label,
            discSkin = discSkin,
        )
}
