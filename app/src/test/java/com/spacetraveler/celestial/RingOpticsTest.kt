package com.spacetraveler.celestial

import com.spacetraveler.celestial.ring.ParticleLod
import com.spacetraveler.celestial.ring.RingOptics
import com.spacetraveler.celestial.ring.RingPresets
import com.spacetraveler.celestial.ring.RingSampler
import com.spacetraveler.math.DoubleVec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 星环分布模型与光学积分的锁（ADR-0021 阶段 A）。
 *
 * ## 为什么不是搬子项目的 `RingSystemTest`
 *
 * 子项目那条用例断言的是**出图像素**（`RingSceneRenderer` / `RingView`），
 * 光栅器不迁入父项目（ADR-0021 §2）。这里锁的是父项目将来真正会用到的那几层：
 * 采样器（`RingSampler`）、光学深度与透射率（`RingOptics`）、预置表（`RingPresets`）。
 *
 * ## 锁什么
 *
 * 1. 穿过环带的光线**必须有遮挡**（`alpha > 0`），穿过缝隙 / 内圈的光线必须完全透明 ——
 *    这条能拦住"环面法线取反""内外半径写反"这类让整条环消失的错误；
 * 2. 同参数两次积分逐位相同（积分步长与粒子采样都不得引入随机）；
 * 3. 每个预置都能建出非空、半径递增的环带表。
 */
class RingOpticsTest {

    /** 行星半径归一化为 1，与子项目一致；土星环带在 1.24–2.35 R。 */
    private val seed = 11L

    private fun sampler(): RingSampler = RingSampler(RingPresets.create("saturn", seed))

    /** 从北极上方斜看向 B 环（1.53–1.95 R）内部一点。 */
    private fun rayIntoBRing(): Pair<DoubleVec3, DoubleVec3> {
        val origin = DoubleVec3(0.0, 1.0, 0.0)
        val target = DoubleVec3(1.74, 0.0, 0.0)
        return origin to (target - origin).normalized()
    }

    @Test
    fun `穿过 B 环的光线被遮挡且两次积分一致`() {
        val sampler = sampler()
        val (origin, direction) = rayIntoBRing()
        val sunDirection = DoubleVec3(0.0, 0.3, 1.0).normalized()
        val first =
            RingOptics.shade(
                sampler = sampler,
                origin = origin,
                direction = direction,
                pixelAngle = 0.02,
                maxDistance = 100.0,
                sunDirection = sunDirection,
            )
        val second =
            RingOptics.shade(
                sampler = sampler,
                origin = origin,
                direction = direction,
                pixelAngle = 0.02,
                maxDistance = 100.0,
                sunDirection = sunDirection,
            )
        assertEquals("同参数两次积分必须逐位相同", first, second)
        assertTrue("B 环不透光，alpha 必须 > 0（实际 ${first.alpha}）", first.alpha > 0.05)
        assertTrue("透射率必须在 0–1：${first.transmittance}", first.transmittance in 0.0..1.0)
        assertTrue("环颜色不应为负：${first.color}", first.color.r >= 0.0 && first.color.g >= 0.0 && first.color.b >= 0.0)
    }

    @Test
    fun `沿极轴向下穿过内圈的光线完全透明`() {
        // 半径 0 处没有任何环带（内缘 1.24 R），所以必须是 CLEAR。
        val composite =
            RingOptics.shade(
                sampler = sampler(),
                origin = DoubleVec3(0.0, 1.0, 0.0),
                direction = DoubleVec3(0.0, -1.0, 0.0),
                pixelAngle = 0.02,
                maxDistance = 100.0,
                sunDirection = DoubleVec3(0.0, 0.3, 1.0).normalized(),
            )
        assertEquals(RingOptics.Composite.CLEAR, composite)
    }

    @Test
    fun `背向环面的光线没有交点`() {
        val composite =
            RingOptics.shade(
                sampler = sampler(),
                origin = DoubleVec3(0.0, 1.0, 0.0),
                direction = DoubleVec3(0.0, 1.0, 0.0),
                pixelAngle = 0.02,
                maxDistance = 100.0,
                sunDirection = DoubleVec3(0.0, 0.3, 1.0).normalized(),
            )
        assertEquals(RingOptics.Composite.CLEAR, composite)
    }

    @Test
    fun `卡西尼缝的光学深度低于两侧主环`() {
        // 缝在 1.95–2.02 R。密度按下标取值，所以比较"缝中点"与"B 环中点 / A 环中点"。
        val sampler = sampler()
        val gapPoint = DoubleVec3(1.985, 0.0, 0.0)
        val bRingPoint = DoubleVec3(1.74, 0.0, 0.0)
        val aRingPoint = DoubleVec3(2.145, 0.0, 0.0)
        val gap = sampler.combinedDustDensity(gapPoint)
        val bRing = sampler.combinedDustDensity(bRingPoint)
        val aRing = sampler.combinedDustDensity(aRingPoint)
        assertTrue("卡西尼缝密度($gap) 应低于 B 环($bRing)", gap < bRing)
        assertTrue("卡西尼缝密度($gap) 应低于 A 环($aRing)", gap < aRing)
    }

    @Test
    fun `同 seed 的环带表逐字段相同`() {
        assertEquals(RingPresets.create("saturn", seed), RingPresets.create("saturn", seed))
    }

    @Test
    fun `每个预置都建出非空且半径递增的环带`() {
        RingPresets.names.forEach { name ->
            val system = RingPresets.create(name, seed)
            assertTrue("$name 不应是空环带表", system.bands.isNotEmpty())
            system.bands.forEach { band ->
                assertTrue("$name/${band.label} 内外半径写反：${band.innerRadius} -> ${band.outerRadius}", band.outerRadius > band.innerRadius)
                assertTrue("$name/${band.label} 不透明度越界：${band.opacity}", band.opacity in 0.0..1.0)
            }
        }
    }

    @Test
    fun `环面法线决定高度与轴向半径`() {
        // 法线取 +Y 时：height 就是 y，radius 是到 Y 轴的距离。
        val sampler = sampler()
        val point = DoubleVec3(2.0, 0.25, 0.0)
        assertEquals(0.25, sampler.height(point), 1e-12)
        assertEquals(2.0, sampler.radius(point), 1e-12)
    }

    @Test
    fun `粒子 LOD 按投影半径分三档`() {
        // 父项目接环几何时要按 LOD 选面片数，所以把分档判据本身锁住。
        assertEquals(ParticleLod.HAZE, ParticleLod.of(0.05))
        assertEquals(ParticleLod.GLINT, ParticleLod.of(0.5))
        assertEquals(ParticleLod.ROCK, ParticleLod.of(2.0))
        assertEquals(3, ParticleLod.entries.size)
    }
}
