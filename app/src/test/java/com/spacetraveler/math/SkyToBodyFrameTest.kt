package com.spacetraveler.math

import com.spacetraveler.skin.EarthSkin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

/**
 * 天球系 ↔ 天体固定系 映射（`SkyToBodyFrame`）的自检。
 *
 * ## 为什么这组测试重要（BUG-0149 根因 C）
 *
 * 圆面（T0）与球面代理（T1）拿到的观察方向是**天球系**的眼 → 球心，
 * 而真实反照率 / 经纬度 / 地形高度按**天体固定系**索引。两者差一个
 * `localBasisOf(到站船头)` 的旋转：到站船头 `(0,0,-1)` 时是 `(−x, y, −z)`，
 * 也就是**经度 180°**。
 *
 * 2026-11-20 模拟器实测：`land 50000000 2 23 10`（撒哈拉上空），
 * `surface where` 读 `23°N / 10°E`，同一帧圆面烘的中心却是 `23°N / 170°W`。
 * 视觉上没有任何"错误"提示 —— 只有把经纬度读出来才发现画的是太平洋。
 *
 * 所以这里锁三件事：
 *
 * | 断言 | 错了会怎样 |
 * | --- | --- |
 * | 到站船头 `(0,0,-1)` ⇒ `(−x, y, −z)` | 经纬度差 180°，轨道上看到的大洲与脚下不是同一片 |
 * | `toSky` 是 `toBody` 的逆 | 两处各用一半（地形按天球、贴图按天体）会互相"镜像" |
 * | `basisToBody` 逐轴映射 | 只映射 outward 时圆面相对球面代理会**滚转**一个角 |
 */
class SkyToBodyFrameTest {

    /** 逐分量断言两个向量在容差内相同。 */
    private fun assertVec(expected: DoubleVec3, actual: DoubleVec3, tolerance: Double) {
        assertEquals("x", expected.x, actual.x, tolerance)
        assertEquals("y", expected.y, actual.y, tolerance)
        assertEquals("z", expected.z, actual.z, tolerance)
    }

    /** 项目里绝大多数摆位用的到站船头（`SolarSystemOpening.STAR_STAGE_DIRECTION` 同值）。 */
    private val forwardStar: DoubleVec3 = DoubleVec3(0.0, 0.0, -1.0)

    @Test
    fun `到站船头取负Z时映射是 xz 取反 y 不变`() {
        // 这就是 `localToStage` 在 `starForward = (0,0,-1)` 时的矩阵：
        // right = cross(+Y, −Z) = (−1,0,0)、up = +Y、forward = −Z
        val frame = SkyToBodyFrame(forwardStar)
        assertVec(DoubleVec3(-1.0, 0.0, 0.0), frame.right, 1e-9)
        assertVec(DoubleVec3(0.0, 1.0, 0.0), frame.up, 1e-9)
        assertVec(DoubleVec3(0.0, 0.0, -1.0), frame.forward, 1e-9)
        assertTrue("三轴不是正交右手系", frame.isValid())
        assertVec(DoubleVec3(-0.16, 0.39, -0.91), frame.toBody(DoubleVec3(0.16, 0.39, 0.91)), 1e-9)
    }

    @Test
    fun `来回换系回到原点`() {
        for (star in listOf(forwardStar, DoubleVec3(0.3, 0.1, -0.94), DoubleVec3(0.0, 0.0, 1.0))) {
            val frame = SkyToBodyFrame(star)
            for (direction in listOf(
                DoubleVec3(1.0, 0.0, 0.0),
                DoubleVec3(0.0, 1.0, 0.0),
                DoubleVec3(0.0, 0.0, 1.0),
                DoubleVec3(0.6, -0.5, 0.62).normalized(),
            )) {
                assertVec(direction, frame.toSky(frame.toBody(direction)), 1e-9)
                assertVec(direction, frame.toBody(frame.toSky(direction)), 1e-9)
            }
        }
    }

    @Test
    fun `任意到站船头的三个轴都是正交右手系`() {
        // 含"望向天顶"的退化区：forward ∥ +Y 时 right 必须走换参考轴的分支
        for (star in listOf(
            DoubleVec3(0.0, 0.0, -1.0),
            DoubleVec3(0.0, 1.0, 0.0),
            DoubleVec3(0.0, -1.0, 0.0),
            DoubleVec3(0.5, 0.5, 0.71),
            DoubleVec3(0.0, 0.0, 0.0),
        )) {
            val frame = SkyToBodyFrame(star)
            assertTrue("${star.describe(2)} 的基不是正交右手系", frame.isValid())
        }
    }

    @Test
    fun `零向量的到站船头退化成负Z`() {
        // 与 `SystemSkyFromCruise` 里 `Vec3.FORWARD` 的兜底同一个值：
        // 两处各写一个兜底时，一旦不同就会得到两套基
        val frame = SkyToBodyFrame(DoubleVec3.ZERO)
        assertVec(DoubleVec3(0.0, 0.0, -1.0), frame.forward, 1e-9)
    }

    @Test
    fun `相位基逐轴映射后仍然是正交右手系`() {
        val frame = SkyToBodyFrame(forwardStar)
        for (direction in listOf(
            DoubleVec3(0.0, 0.0, 1.0),
            DoubleVec3(0.6, 0.5, 0.62).normalized(),
            DoubleVec3(sin(Math.toRadians(5.0)), cos(Math.toRadians(5.0)), 0.0),
        )) {
            val skyBasis = phaseBasisOf(direction)
            val bodyBasis = frame.basisToBody(skyBasis)
            assertTrue("${direction.describe(2)} 映射后的基不合格", bodyBasis.isValid())
            // 中心必须与"映射后的 outward"逐位一致：只映射 outward 时中心是对的，
            // 但 east / north 会被 `phaseBasisOf` 重算，圆面相对球面代理就滚转了一个角
            assertVec(frame.toBody(skyBasis.outward), bodyBasis.outward, 1e-9)
            assertVec(frame.toBody(skyBasis.east), bodyBasis.east, 1e-9)
            assertVec(frame.toBody(skyBasis.north), bodyBasis.north, 1e-9)
        }
    }

    @Test
    fun `船在撒哈拉上空时圆面中心就是撒哈拉`() {
        // 端到端复现 BUG-0149 根因 C 的算术：船位 = 球心 + 撒哈拉外法线 × d（系内局部系），
        // 天球系的眼 → 球心方向由映射给出；圆面这一侧把这个方向映射回去必须回到撒哈拉。
        val sahara = EarthSkin.directionOfLatitudeLongitudeDeg(23.0, 10.0)
        val frame = SkyToBodyFrame(forwardStar)
        val skyViewerToCenter = -frame.toSky(sahara).normalized()
        val outwardBody = frame.toBody(-skyViewerToCenter).normalized()
        assertVec(sahara, outwardBody, 1e-6)
        // 反面：不换算的话会落在对跖点附近（经度 180°），正是实测的 23°N / 170°W
        val withoutFrame = (-skyViewerToCenter).normalized()
        assertEquals("不换算时纬度碰巧不变（这正是不换算很难被发现的原因）", sahara.y, withoutFrame.y, 1e-6)
        assertTrue("不换算时经度必须差 180°", withoutFrame.x * sahara.x + withoutFrame.z * sahara.z < 0.0)
    }

    @Test
    fun `天球系与天体固定系同向时映射不改变方向`() {
        // 到站船头取 +Z 时 `right = cross(+Y, +Z) = (+1,0,0)`、`up = cross(+Z,+X) = +Y`，
        // 于是映射是恒等 —— 这一档可以用来区分"映射写反"与"根本没映射"
        val frame = SkyToBodyFrame(DoubleVec3(0.0, 0.0, 1.0))
        assertTrue("恒等映射也必须满足正交右手系", frame.isValid())
        assertVec(DoubleVec3(0.4, -0.2, 0.89), frame.toBody(DoubleVec3(0.4, -0.2, 0.89)), 1e-9)
    }
}
