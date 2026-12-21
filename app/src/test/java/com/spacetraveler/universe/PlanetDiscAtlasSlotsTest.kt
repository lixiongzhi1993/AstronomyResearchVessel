package com.spacetraveler.universe

import com.spacetraveler.universe.adapter.BODY_DISC_ATLAS_WIDTH_PX
import com.spacetraveler.universe.adapter.BODY_DISC_TEXTURE_SIZE_PX
import com.spacetraveler.universe.adapter.BodyDiscSkin
import com.spacetraveler.universe.adapter.DiscSlotStats
import com.spacetraveler.universe.adapter.measureDiscAtlasSlots
import com.spacetraveler.universe.adapter.staticDiscSlotPixels
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T0 圆面**图集内容**的自检：四类行星圆面是不是真的画出来了、能不能肉眼分开。
 *
 * ## 为什么要锁"均色距离"
 *
 * B1 的验收是"同一距离下四类天体圆面肉眼可分"。空间层截图不可靠（KB C20），
 * 而"槽位分对了、但烘出来四张几乎一样的灰球"在截图上很难判。所以把每个槽
 * **实体圆面内部**（alpha ≥ 0.9）的平均 sRGB 拉出来，直接断言两两距离：
 * 距离太小 ⇒ 到了真机 / 模拟器上一定读不出区别。
 *
 * `System.out` 那几行是给人工看数字的：收紧阈值时先看实际值，不要凭感觉调。
 */
class PlanetDiscAtlasSlotsTest {

    /** 一次烘焙的结果（全部静态槽，地球槽留空）。 */
    private val slots: List<DiscSlotStats> by lazy {
        val pixels = staticDiscSlotPixels()
        measureDiscAtlasSlots(pixels, BODY_DISC_ATLAS_WIDTH_PX, BODY_DISC_TEXTURE_SIZE_PX)
    }

    @Test
    fun `每个槽都有实体圆面像素`() {
        for (stats in slots) {
            // 地球槽不在这张"静态槽"图里（它是按观察者单独烘的），跳过
            if (stats.skin == BodyDiscSkin.EARTH) continue
            println(
                "槽 ${stats.skin.name}: 覆盖=${stats.opaqueCount} 实体=${stats.coreCount} " +
                    "均色=(${stats.meanRed},${stats.meanGreen},${stats.meanBlue}) 行对比=${stats.rowContrast}",
            )
            assertTrue(
                "槽 ${stats.skin.name} 没有覆盖像素（圆面没画出来）",
                stats.opaqueCount > 0,
            )
            // 圆面实体约占单槽总面积的 15%（1/6.76），放宽到 3000 像素
            assertTrue(
                "槽 ${stats.skin.name} 的实体圆面太小（${stats.coreCount} 像素），画出来会读不清",
                stats.coreCount > 3000,
            )
        }
    }

    @Test
    fun `四类行星圆面两两可分`() {
        val planetSkins =
            listOf(
                BodyDiscSkin.GAS_GIANT,
                BodyDiscSkin.ICE_GIANT,
                BodyDiscSkin.DESERT,
                BodyDiscSkin.ICE,
            )
        val byName = slots.associateBy { it.skin }
        for (i in planetSkins.indices) {
            for (j in i + 1 until planetSkins.size) {
                val a = byName.getValue(planetSkins[i])
                val b = byName.getValue(planetSkins[j])
                val colorDistance = rgbDistance(a, b)
                val contrastGap = kotlin.math.abs(a.rowContrast - b.rowContrast)
                println(
                    "${a.skin.name} ↔ ${b.skin.name} 均色距离=${"%.1f".format(colorDistance)} " +
                        "行对比差=$contrastGap（${a.rowContrast} vs ${b.rowContrast}）",
                )
                assertTrue(
                    "${a.skin.name} 与 ${b.skin.name} 既不同色（距离 $colorDistance）" +
                        "也没有形态差（行对比差 $contrastGap），肉眼分不出",
                    colorDistance >= MINIMUM_SLOT_COLOR_DISTANCE ||
                        contrastGap >= MINIMUM_SLOT_CONTRAST_GAP,
                )
            }
        }
    }

    @Test
    fun `气巨偏暖 冰巨偏冷`() {
        // 这是"条带之外还能一眼认出类型"的第二道判据：即使灰度截图，
        // 气巨的 R > B、冰巨的 B > R 也必须成立。
        val byName = slots.associateBy { it.skin }
        val gas = byName.getValue(BodyDiscSkin.GAS_GIANT)
        val iceGiant = byName.getValue(BodyDiscSkin.ICE_GIANT)
        assertTrue(
            "气巨必须偏暖（R=${gas.meanRed} 应大于 B=${gas.meanBlue}）",
            gas.meanRed > gas.meanBlue + 10,
        )
        assertTrue(
            "冰巨必须偏冷（B=${iceGiant.meanBlue} 应大于 R=${iceGiant.meanRed}）",
            iceGiant.meanBlue > iceGiant.meanRed + 10,
        )
    }

    @Test
    fun `同一进程内静态槽逐位可复现`() {
        // 固定种子的意义：同一次构建 / 同一台设备上，图集必须每次都一样。
        // 否则"这次截图和上次不一样"会被误判成代码改动导致的观感变化。
        val first = staticDiscSlotPixels().copyOf()
        val second = staticDiscSlotPixels().copyOf()
        assertTrue("静态槽像素必须逐位相同", first.contentEquals(second))
    }

    @Test
    fun `气巨与冰巨的条带比荒漠和冰质更明显`() {
        // 条带（气巨 / 冰巨）与无规则斑块（荒漠 / 冰质）的形态差是本项"可分"的主判据：
        // 木星与火星在远处都偏暖，均色接近，靠的是"有没有纬向条带"。
        val byName = slots.associateBy { it.skin }
        val banded = minOf(
            byName.getValue(BodyDiscSkin.GAS_GIANT).rowContrast,
            byName.getValue(BodyDiscSkin.ICE_GIANT).rowContrast,
        )
        val blotchy = maxOf(
            byName.getValue(BodyDiscSkin.DESERT).rowContrast,
            byName.getValue(BodyDiscSkin.ICE).rowContrast,
        )
        assertTrue(
            "条带类的最小行对比（$banded）必须明显高于斑块类的最大行对比（$blotchy）",
            banded >= blotchy + MINIMUM_BAND_CONTRAST_LEAD,
        )
    }

    /** 两个槽的均色欧氏距离（0–255 的 sRGB 空间，最大约 441）。 */
    private fun rgbDistance(a: DiscSlotStats, b: DiscSlotStats): Double {
        val dr = (a.meanRed - b.meanRed).toDouble()
        val dg = (a.meanGreen - b.meanGreen).toDouble()
        val db = (a.meanBlue - b.meanBlue).toDouble()
        return sqrt(dr * dr + dg * dg + db * db)
    }

    private companion object {
        /**
         * 两槽均色的最小距离（sRGB 欧氏距离）。
         *
         * 24 ≈ 每个通道差 14 左右，在 20 像素的圆面上是一眼能看出的色差下限；
         * 比它更小就该换色板，而不是指望玩家眯眼分辨。
         */
        const val MINIMUM_SLOT_COLOR_DISTANCE = 24.0

        /** 均色接近时允许用形态差补足的最小行对比差（0–255 的亮度）。 */
        const val MINIMUM_SLOT_CONTRAST_GAP = 12

        /** 条带类相对斑块类必须领先的最小行对比（证明"条带真的画出来了"）。 */
        const val MINIMUM_BAND_CONTRAST_LEAD = 8
    }
}
