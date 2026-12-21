package com.spacetraveler.telescope

import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.SkyBody
import com.spacetraveler.universe.SkyBodyKind
import com.spacetraveler.universe.WarpTarget
import com.spacetraveler.universe.WarpTargetKind
import com.spacetraveler.universe.angularDistanceDegrees
import com.spacetraveler.warp.WarpAim
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 十字准星锁定的纯函数测试（方案 §5.8 的判据：锁到的必须是同一个 `WarpTarget.id`）。
 *
 * 这些用例锁的是**优先级与锥角**，不是渲染：星体与结构都由测试自己造，
 * 所以不需要星表、不需要平台（`modular-decoupling.mdc` §四）。
 */
class TelescopeLockTest {

    /** 造一个方向：绕 +Y 转 [yawDegrees]、再抬 [pitchDegrees]（度），单位向量。 */
    private fun direction(yawDegrees: Double, pitchDegrees: Double = 0.0): Vec3 {
        val yaw = Math.toRadians(yawDegrees)
        val pitch = Math.toRadians(pitchDegrees)
        return Vec3(
            (sin(yaw) * cos(pitch)).toFloat(),
            sin(pitch).toFloat(),
            (-cos(yaw) * cos(pitch)).toFloat(),
        ).normalized()
    }

    /** 造一个行星目标。 */
    private fun planet(id: String, yawDegrees: Double): WarpTarget =
        WarpTarget(
            id = id,
            name = id,
            kind = WarpTargetKind.PLANET,
            direction = direction(yawDegrees),
            distanceLightYears = 1e-5,
            parentId = "sys",
            orbitalRadiusAu = 1.0,
        )

    /** 造一个窗外天体（`bodyId` 决定它对应哪个目标）。 */
    private fun body(bodyId: String?, yawDegrees: Double, label: String = bodyId ?: "?"): SkyBody =
        SkyBody(
            direction = direction(yawDegrees),
            halfAngleDegrees = 0.2f,
            red = 1f,
            green = 1f,
            blue = 1f,
            kind = SkyBodyKind.PLANET,
            label = label,
            bodyId = bodyId,
        )

    @Test
    fun `准星锥按视场收窄但有上下限`() {
        // 30° 档：F/2 = 15° 会被夹到 8°（WarpTargeting 的瞄准锥）
        assertEquals(8.0, TelescopeLock.crosshairConeDegrees(30.0), 1e-9)
        // 1° 档：F/2 = 0.5°
        assertEquals(0.5, TelescopeLock.crosshairConeDegrees(1.0), 1e-9)
        // 0.01° 档：F/2 = 0.005° 太小，抬到下限 0.02°
        assertEquals(TelescopeLock.CROSSHAIR_MIN_CONE_DEGREES, TelescopeLock.crosshairConeDegrees(0.01), 1e-9)
        // 非法输入不产生 NaN 锥：按 0 处理后再夹到下限
        assertEquals(TelescopeLock.CROSSHAIR_MIN_CONE_DEGREES, TelescopeLock.crosshairConeDegrees(Double.NaN), 1e-9)
    }

    @Test
    fun `锥内取角距最小的本系星体`() {
        val near = planet("mars", 0.6)
        val far = planet("jupiter", 3.0)
        val lock =
            TelescopeLock.acquire(
                axis = direction(0.0),
                fieldDegrees = 10.0,
                bodies = listOf(body("jupiter", 3.0), body("mars", 0.6)),
                systemBodies = listOf(far, near),
                finder = null,
            )
        assertEquals("mars", lock?.target?.id)
        assertTrue("应标记为窗外星体", lock?.viaSystemBody == true)
        assertEquals(0.6, lock?.angularDistanceDegrees ?: Double.NaN, 0.02)
    }

    @Test
    fun `锥外的星体不参与，落到上层结构`() {
        val structural =
            WarpTarget(
                id = "sys-1",
                name = "系统一",
                kind = WarpTargetKind.PLANETARY_SYSTEM,
                direction = direction(0.0),
                distanceLightYears = 4.2,
                parentId = "gal",
            )
        val lock =
            TelescopeLock.acquire(
                axis = direction(0.0),
                fieldDegrees = 1.0,
                bodies = listOf(body("mars", 5.0)),
                systemBodies = listOf(planet("mars", 5.0)),
                finder = { _, _ -> WarpAim(target = structural, angularDistanceDegrees = 0.1f) },
            )
        assertEquals("sys-1", lock?.target?.id)
        assertFalse("上层结构不能标成窗外星体", lock?.viaSystemBody ?: true)
    }

    @Test
    fun `没有 bodyId 的老快照不参与配对`() {
        val lock =
            TelescopeLock.acquire(
                axis = direction(0.0),
                fieldDegrees = 10.0,
                bodies = listOf(body(bodyId = null, yawDegrees = 0.0)),
                systemBodies = listOf(planet("mars", 0.0)),
                finder = null,
            )
        assertNull("宁可锁不到，也不要指着月亮锁到木星", lock)
    }

    @Test
    fun `两条路都没有目标时返回空`() {
        val lock =
            TelescopeLock.acquire(
                axis = direction(0.0),
                fieldDegrees = 30.0,
                bodies = emptyList(),
                systemBodies = emptyList(),
                finder = { _, _ -> null },
            )
        assertNull(lock)
    }

    @Test
    fun `指定检索锥时越过视场锥找最近目标（点准星的宽锥兜底）`() {
        val mars = planet("mars", 20.0)
        val bodies = listOf(body("mars", 20.0))
        // 默认按视场算：30° 档 → 锥 8°，20° 外的火星进不来
        assertNull(
            TelescopeLock.acquire(
                axis = direction(0.0),
                fieldDegrees = 30.0,
                bodies = bodies,
                systemBodies = listOf(mars),
                finder = null,
            ),
        )
        // 给了指向锥（±56°）就能找到它 —— 这是"画面里没有可导航光点"时的兜底检索
        val wide =
            TelescopeLock.acquire(
                axis = direction(0.0),
                fieldDegrees = 30.0,
                bodies = bodies,
                systemBodies = listOf(mars),
                finder = null,
                coneHalfAngleDegrees = 56.0,
            )
        assertEquals("mars", wide?.target?.id)
        assertEquals(20.0, wide?.angularDistanceDegrees ?: Double.NaN, 0.02)
    }

    @Test
    fun `非法的指定锥退回视场锥`() {
        val mars = planet("mars", 20.0)
        val lock =
            TelescopeLock.acquire(
                axis = direction(0.0),
                fieldDegrees = 30.0,
                bodies = listOf(body("mars", 20.0)),
                systemBodies = listOf(mars),
                finder = null,
                coneHalfAngleDegrees = Double.NaN,
            )
        assertNull("NaN 不能变成无限锥，应退回 8° 的视场锥", lock)
    }

    @Test
    fun `方向退化时直接返回空，不调用检索器`() {
        var called = false
        val lock =
            TelescopeLock.acquire(
                axis = Vec3(0f, 0f, 0f),
                fieldDegrees = 30.0,
                bodies = emptyList(),
                systemBodies = emptyList(),
                finder = { _, _ ->
                    called = true
                    null
                },
            )
        assertNull(lock)
        assertFalse("方向不可用就不该去查表", called)
    }

    @Test
    fun `回执里带 id 与来源`() {
        val target = planet("mars", 0.0)
        val text =
            TelescopeLockResult(target = target, angularDistanceDegrees = 0.25, viaSystemBody = true).describe()
        assertTrue(text.contains("mars"))
        assertTrue(text.contains("0.25°"))
        assertTrue(text.contains("窗外星体"))
    }
}
