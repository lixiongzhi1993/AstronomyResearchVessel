package com.spacetraveler.universe

import com.spacetraveler.universe.adapter.VoidGalaxyImpostorScale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 目的地占位"角径 → 实体缩放"的锁。
 *
 * 这一条锁的是 BUG-0104 的**修法本身**：角径必须由实体缩放表达，且平面四边形在半径 `R`
 * 上要真的张开目标角度。写错了有两个典型症状：
 *
 * 1. 用线性近似（`h = θ · R`）而不是 `tan`：光斑段 20° 时贴片比光斑小 6%；
 * 2. 缩放值算成"直径"或忘了乘半径：贴片突兀地大一倍 / 小一圈。
 *
 * 纯算术，不碰 SDK —— 模拟器截不到空间层（KB C20），这是唯一能自动跑的判据。
 */
class VoidGalaxyImpostorScaleTest {

    /** 虚空星系层的天球半径（米），与 `VoidSkyLayout` 的实际量级一致。 */
    private val radiusM = 9.85f

    @Test
    fun `半边是 tan 乘半径，不是弧度乘半径`() {
        val halfSizeM = VoidGalaxyImpostorScale.halfSizeM(radiusM, 20f)
        val tanValue = (kotlin.math.tan(Math.toRadians(20.0)) * radiusM).toFloat()
        val linearValue = Math.toRadians(20.0).toFloat() * radiusM
        assertEquals(tanValue, halfSizeM, 1e-5f)
        // 大角径下两者必须能分开：20° 时 tan 比弧度大 4.3%（30° 时 10%），
        // 差异小于它说明算成了线性近似
        assertTrue("tan 版应明显大于线性近似", halfSizeM > linearValue * 1.03f)
    }

    @Test
    fun `反算角度与目标角度一致`() {
        for (degrees in listOf(0.5f, 1f, 6f, 12.5f, 20.8f)) {
            val halfSizeM = VoidGalaxyImpostorScale.halfSizeM(radiusM, degrees)
            assertEquals(degrees, VoidGalaxyImpostorScale.halfAngleDegreesOf(radiusM, halfSizeM), 1e-3f)
        }
    }

    @Test
    fun `角径越大半边越大且严格单调`() {
        val sizes = listOf(0.5f, 1f, 3f, 6f, 12f, 20.8f).map { VoidGalaxyImpostorScale.halfSizeM(radiusM, it) }
        sizes.zipWithNext().forEach { (smaller, larger) -> assertTrue(larger > smaller) }
    }

    @Test
    fun `退化参数返回零而不是 NaN`() {
        assertEquals(0f, VoidGalaxyImpostorScale.halfSizeM(0f, 10f), 0f)
        assertEquals(0f, VoidGalaxyImpostorScale.halfSizeM(-1f, 10f), 0f)
        assertEquals(0f, VoidGalaxyImpostorScale.halfSizeM(radiusM, 0f), 0f)
        assertEquals(0f, VoidGalaxyImpostorScale.halfSizeM(radiusM, -3f), 0f)
        assertEquals(0f, VoidGalaxyImpostorScale.halfSizeM(radiusM, Float.NaN), 0f)
        assertEquals(0f, VoidGalaxyImpostorScale.halfSizeM(Float.NaN, 10f), 0f)
    }

    @Test
    fun `角径上限夹住 tan 不会发散`() {
        val clamped = VoidGalaxyImpostorScale.halfSizeM(radiusM, 89.9f)
        val atFortyFive = VoidGalaxyImpostorScale.halfSizeM(radiusM, 45f)
        assertEquals(atFortyFive, clamped, 1e-5f)
        assertTrue("上限值必须是有限的正数", clamped.isFinite() && clamped > 0f)
    }
}
