package com.spacetraveler.navsphere

import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 导航球探针的**坐标口径锁**：准星是球面原点、光点极角由船体姿态给出、
 * 球心夹角与眼位夹角必须分开记。
 *
 * ## 为什么这几条必须在 JVM 上钉死
 *
 * 负责人 2026-11-25 报"几次跃迁后目标光点偏离准心"。读数里 `球心夹角` 与
 * `眼位夹角` 各自能单独造成"看起来偏了"，但两者的修法完全不同：
 *
 * - `球心夹角 > 0` = 船头真的没对准（转向 / 死区）；
 * - `球心夹角 ≈ 0` 而 `眼位夹角 > 0` = 球心与眼睛不重合造成的几何视差。
 *
 * 模拟器截图拿不到空间层（KB C20），只能靠这两条读数区分；口径写错的代价是
 * 把"死区 1.4°"误判成"积分漂移"。所以这里用独立构造的几何逐项断言，
 * 不调用被测文件的私有辅助函数。
 */
class NavSphereProbeTest {

    /** 构造一份最小渲染态：单位姿态、球心在原点、给定半径与目标表。 */
    private fun state(
        markers: List<NavTargetMarker>,
        radiusM: Float = 5f,
        centerM: Vec3 = Vec3.ZERO,
    ): NavSphereRenderState =
        NavSphereRenderState(
            centerM = centerM,
            modelAttitude = FlightQuat.IDENTITY,
            skyRotation = FlightQuat.IDENTITY,
            radiusM = radiusM,
            anchorVisible = true,
            linesVisible = true,
            escapeAxisUniverseDirection = null,
            escapeHalfAngleDegrees = 0f,
            escapeAligned = false,
            targetMarkers = markers,
        )

    /** 目标在正前方（与准星重合）时：球面坐标就是原点，视差也必须为 0。 */
    @Test
    fun `目标与准星重合时球心夹角和眼位夹角都是零`() {
        val marker = NavTargetMarker("front", "front", Vec3.FORWARD, distanceLightYears = 1.0)
        val samples = navSphereProbeSamples(state(listOf(marker)), FlightQuat.IDENTITY, Vec3(0f, 0.91f, 0f))
        val sample = samples.single()

        assertEquals("准星光点极角 = 0（准星即球面原点）", 0f, sample.targetPolarDegrees, 1e-3f)
        assertEquals("重合时球心夹角 = 0", 0f, sample.centerSeparationDegrees, 1e-3f)
        assertEquals("两点重合时眼位夹角也是 0", 0f, sample.eyeSeparationDegrees, 1e-3f)
        assertEquals("视差 = 0", 0f, sample.parallaxDegrees, 1e-3f)
    }

    /** 眼在球心时：眼位夹角必须等于球心夹角（没有视差）。 */
    @Test
    fun `眼在球心时眼位夹角等于球心夹角`() {
        val marker = NavTargetMarker("right", "right", Vec3.RIGHT, distanceLightYears = 1.0)
        val sample = navSphereProbeSamples(state(listOf(marker)), FlightQuat.IDENTITY, Vec3.ZERO).single()

        assertEquals("光点在船体 +X = 右 90°", 90f, sample.targetPolarDegrees, 1e-3f)
        assertEquals("球心夹角 = 90°", 90f, sample.centerSeparationDegrees, 1e-3f)
        assertEquals("眼在球心时两者相等", sample.centerSeparationDegrees, sample.eyeSeparationDegrees, 1e-3f)
        assertEquals("视差 = 0", 0f, sample.parallaxDegrees, 1e-3f)
    }

    /**
     * 眼偏离球心 0.91 m、球半径 5 m、目标在右 90°：视差必须是一个可算出的负数。
     *
     * 手算：`v1 = reticle − eye = (0, −0.91, −5)`、`v2 = dot − eye = (5, −0.91, 0)`，
     * 夹角 `acos(0.91² / (0.91² + 25)) ≈ 88.16°`，比球心夹角 90° 小 ≈ 1.84°。
     */
    @Test
    fun `眼偏离球心时视差等于几何值`() {
        val marker = NavTargetMarker("right", "right", Vec3.RIGHT, distanceLightYears = 1.0)
        val eye = Vec3(0f, 0.91f, 0f)
        val sample = navSphereProbeSamples(state(listOf(marker)), FlightQuat.IDENTITY, eye).single()

        assertEquals("球心夹角与眼位无关", 90f, sample.centerSeparationDegrees, 1e-3f)
        assertEquals("眼位夹角按 0.91 m / 5 m 的几何算", 88.16f, sample.eyeSeparationDegrees, 0.05f)
        assertEquals("视差 = 眼位 − 球心", -1.84f, sample.parallaxDegrees, 0.05f)
        assertEquals("眼到球心距离", 0.91f, sample.eyeOffsetFromCenterM, 1e-3f)
        assertEquals("球半径", 5f, sample.radiusM, 1e-3f)
    }

    /** 偏离标记只在眼位夹角超过光点外半径（0.30°）时成立。 */
    @Test
    fun `光点偏离标记按眼位夹角与阈值判定`() {
        val base =
            NavSphereProbeSample(
                targetId = "t",
                targetName = "t",
                distanceLightYears = 1.0,
                targetPolarDegrees = 0.4f,
                targetAzimuthDegrees = 0f,
                centerSeparationDegrees = 0.4f,
                eyeSeparationDegrees = 0.4f,
                eyeOffsetFromCenterM = 0.91f,
                radiusM = 5f,
                shipEuler = ShipEulerDegrees(0f, 0f, 0f),
                visibleHalfAngleDegrees = 15f,
                stronglyLocked = true,
            )
        assertTrue("0.40° > 0.30° ⇒ 判偏离", base.drifted)
        assertTrue("0.29° ≤ 0.30° ⇒ 不判偏离", base.copy(eyeSeparationDegrees = 0.29f).let { !it.drifted })
    }

    /** 日志行必须把"准星 = 球面原点"直接写出来，用户不必读代码才知道口径。 */
    @Test
    fun `日志行显式写出准星是球面原点`() {
        val marker = NavTargetMarker("right", "right", Vec3.RIGHT, distanceLightYears = 1.0)
        val line = navSphereProbeLine(navSphereProbeSamples(state(listOf(marker)), FlightQuat.IDENTITY, Vec3.ZERO).single())

        assertTrue("必须写清坐标原点", line.contains("准星=球面原点"))
        assertTrue("必须同时给出球心与眼位两个角", line.contains("球心夹角=") && line.contains("眼位夹角="))
        assertTrue("必须给出视差", line.contains("视差="))
    }

    /** 没有目标时不产生采样（调用点不必自己判空）。 */
    @Test
    fun `没有目标时不产生采样`() {
        assertTrue(navSphereProbeSamples(state(emptyList()), FlightQuat.IDENTITY, Vec3.ZERO).isEmpty())
    }
}
