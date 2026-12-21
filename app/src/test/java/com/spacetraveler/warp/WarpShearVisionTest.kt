package com.spacetraveler.warp

import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.navigation.StarDustLengthTable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 疾驰档判据与参数表的单测（切片 1：R1–R4）。
 *
 * ## 这一层守的契约
 *
 * | 设计判据 | 断言 |
 * | --- | --- |
 * | R1 只在 `tier ≥ JUMP_SECTOR` 的巡航段熄天球 | [低于星区档不算疾驰]、[逼近接管就退出疾驰档] |
 * | R4 色层不透明度恒定、色相随档位外推 | [色层不透明度不随档位变]、[色相随档位单调外推] |
 * | R2 疾驰档光束整体更长、且逐档增长 | [疾驰档光束比普通拖尾长且逐档增长] |
 *
 * 这一段是纯函数，不碰平台：判据错在这里，模拟器上只会看到"窗外黑得莫名其妙"。
 */
class WarpShearVisionTest {

    private val shearTiers =
        ThrottleTier.entries.filter { it.ordinal >= WarpShearVision.MIN_TIER.ordinal }

    /** 第一个疾驰档的红分量（`JUMP_SECTOR` = `#BFE0FF`）。顶档必须明显低于它的一半。 */
    private val FRONT_RED_OF_FIRST_SHEAR_TIER = 0xBF

    @Test
    fun `低于星区档不算疾驰`() {
        listOf(ThrottleTier.SUBLIGHT, ThrottleTier.SUPERCRUISE, ThrottleTier.JUMP_STELLAR)
            .forEach { tier ->
                assertFalse(
                    "$tier 不该进疾驰档（天球重烘跟得上）",
                    WarpShearVision.isActive(tier, inTransit = true, approachPhase = ApproachPhase.CRUISE),
                )
            }
        shearTiers.forEach { tier ->
            assertTrue(
                "$tier 必须进疾驰档",
                WarpShearVision.isActive(tier, inTransit = true, approachPhase = ApproachPhase.CRUISE),
            )
        }
    }

    @Test
    fun `逼近接管不算退出但表演要退出`() {
        val tier = ThrottleTier.JUMP_GALACTIC
        assertFalse(
            "没在跃迁（充能 / 巡航）时窗外还是正常天球",
            WarpShearVision.isActive(tier, inTransit = false, approachPhase = ApproachPhase.CRUISE),
        )
        assertTrue(
            "逼近段前 90% 只是光点，仍算疾驰（档位按 60 s 标定 ⇒ 逼近必然从头接管）",
            WarpShearVision.isActive(tier, inTransit = true, approachPhase = ApproachPhase.APPROACH),
        )
        assertFalse(
            "表演一开始就要显出目标与天球，必须退出疾驰档",
            WarpShearVision.isActive(tier, inTransit = true, approachPhase = ApproachPhase.PERFORMANCE),
        )
        assertTrue(
            "逼近结束（DONE）后如果还在高速档，仍按疾驰处理",
            WarpShearVision.isActive(tier, inTransit = true, approachPhase = ApproachPhase.DONE),
        )
    }

    @Test
    fun `色相随档位单调外推`() {
        // 前方蓝移色：档位越高越饱和地偏蓝 ⇒ 红、绿分量单调降，蓝分量不降（恒 0xFF）
        var previousRed = 256
        var previousGreen = 256
        var previousBlue = -1
        shearTiers.forEach { tier ->
            val argb = WarpShearVision.frontRgb(tier)
            val red = (argb shr 16) and 0xFF
            val green = (argb shr 8) and 0xFF
            val blue = argb and 0xFF
            assertTrue("$tier 的红分量必须随档位下降（越高速越不吃暖色）", red <= previousRed)
            assertTrue("$tier 的绿分量必须随档位下降", green <= previousGreen)
            assertTrue("$tier 的蓝分量不能下降", blue >= previousBlue)
            previousRed = red
            previousGreen = green
            previousBlue = blue
        }
        assertTrue("顶档必须明显更蓝（红分量不足首档的一半）", previousRed < FRONT_RED_OF_FIRST_SHEAR_TIER / 2)
    }

    @Test
    fun `后方红移色随档位单调变红`() {
        // 后方红移色：档位越高红分量保持、绿 / 蓝单调降（橙 → 深红）
        var previousGreen = 256
        var previousBlue = 256
        shearTiers.forEach { tier ->
            val argb = WarpShearVision.rearRgb(tier)
            val green = (argb shr 8) and 0xFF
            val blue = argb and 0xFF
            assertTrue("$tier 的绿分量必须随档位下降", green <= previousGreen)
            assertTrue("$tier 的蓝分量必须随档位下降", blue <= previousBlue)
            previousGreen = green
            previousBlue = blue
        }
    }

    @Test
    fun `疾驰档光束比普通拖尾长且逐档增长`() {
        var previousMax = 0f
        shearTiers.forEach { tier ->
            val shearMax = StarDustLengthTable.shearMaxLengthMeters(tier)
            val normalMax = StarDustLengthTable.maxLengthMeters(tier)
            assertTrue("$tier 的疾驰档光束必须比普通拖尾长（窗外没有天球，光束是唯一内容）", shearMax > normalMax)
            assertTrue("$tier 的光束必须比上一档更长", shearMax > previousMax)
            previousMax = shearMax
        }
        assertEquals(
            "低于疾驰档时不启用光束表",
            0f,
            StarDustLengthTable.shearMaxLengthMeters(ThrottleTier.JUMP_STELLAR),
            0f,
        )
    }

    @Test
    fun `疾驰档一档也应看得见速度感`() {
        val tier = ThrottleTier.JUMP_SECTOR
        val max = StarDustLengthTable.shearLengthMeters(tier, StarDustLengthTable.LEVEL_COUNT)
        val min = StarDustLengthTable.shearLengthMeters(tier, 1)
        assertEquals("5 档就是最长光束", StarDustLengthTable.shearMaxLengthMeters(tier), max, 1e-5f)
        assertTrue("1 档也别退化成星点（否则疾驰档读不出速度）", min >= max * 0.49f)
    }
}
