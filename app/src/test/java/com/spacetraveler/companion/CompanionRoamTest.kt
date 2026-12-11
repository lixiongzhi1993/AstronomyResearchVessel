package com.spacetraveler.companion

import com.spacetraveler.math.Vec3
import com.spacetraveler.room.HorizontalKind
import com.spacetraveler.room.HorizontalSurface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 房间水平面几何（`CompanionRoam`）的 JVM 用例。
 *
 * 覆盖 2026-12-11 模拟器实测暴露的三个形态：
 * 1. 花被吸到**天花板**上（`snapBelowEye` 必须排除眼睛上方的面）；
 * 2. 花放在面上但中心跑到面外（`isFlatOnSurface` 必须拒绝）；
 * 3. 航点必须离眼睛足够远（`waypoint` 的 `ROAM_MIN_EYE_DISTANCE_M`）。
 */
class CompanionRoamTest {

    /** 4 m × 4 m 的地板，面心在脚下，高度 0.39 m（模拟器实测值）。 */
    private val floor =
        HorizontalSurface(
            kind = HorizontalKind.FLOOR,
            center = Vec3(0f, 0.39f, 0f),
            halfWidth = 2f,
            halfHeight = 2f,
            semantics = "FLOOR(mesh)",
        )

    /** 同一块地板上方的天花板，高度 3.69 m（模拟器实测值）。 */
    private val ceiling =
        HorizontalSurface(
            kind = HorizontalKind.CEILING,
            center = Vec3(0f, 3.69f, 0f),
            halfWidth = 2f,
            halfHeight = 2f,
            semantics = "CEILING(mesh)",
        )

    @Test
    fun `放道具只认眼睛下方的面：目标点更近天花板也不选天花板`() {
        val eye = Vec3(0f, 1.6f, 0f)
        // 目标点被抬到 3.2 m：离天花板 0.49 m、离地板 2.81 m，按距离会选天花板
        val wanted = Vec3(0f, 3.2f, -1.2f)
        val snapped =
            CompanionRoam.snapBelowEye(wanted, eye, listOf(floor, ceiling), marginM = 0.05f)
        assertEquals(0.39f, snapped!!.y, 1e-4f)
    }

    @Test
    fun `只有天花板时放不下道具`() {
        val eye = Vec3(0f, 1.6f, 0f)
        val snapped = CompanionRoam.snapBelowEye(Vec3(0f, 1.2f, -1f), eye, listOf(ceiling))
        assertNull(snapped)
    }

    @Test
    fun `吸附不会跑出面外`() {
        val eye = Vec3(0f, 1.6f, 0f)
        // 目标点在面外 9 m 处
        val snapped =
            CompanionRoam.snapBelowEye(Vec3(9f, 1.2f, 9f), eye, listOf(floor), marginM = 0f)!!
        assertTrue(snapped.x <= floor.halfWidth)
        assertTrue(snapped.z >= -floor.halfHeight)
    }

    @Test
    fun `贴在面上算放平`() {
        assertTrue(CompanionRoam.isFlatOnSurface(Vec3(0.3f, 0.39f, 0.2f), listOf(floor)))
    }

    @Test
    fun `悬空与歪掉都不算放平`() {
        assertFalse(CompanionRoam.isFlatOnSurface(Vec3(0.3f, 0.5f, 0.2f), listOf(floor)))
        // 高度对但中心在面外 3 m：吸附会把它拉进来，判据必须拒绝
        assertFalse(CompanionRoam.isFlatOnSurface(Vec3(3f, 0.39f, 0.2f), listOf(floor)))
    }

    @Test
    fun `航点离眼睛至少一段距离`() {
        val eye = Vec3(0f, 1.6f, 0f)
        val point = CompanionRoam.waypoint(seed = 42L, index = 0, surface = floor, eyeM = eye)!!
        assertTrue(point.distanceTo(eye) >= CompanionSpec.ROAM_MIN_EYE_DISTANCE_M)
    }

    @Test
    fun `同种子同航点序列`() {
        val eye = Vec3(0f, 1.6f, 0f)
        val a = CompanionRoam.waypoint(seed = 7L, index = 3, surface = floor, eyeM = eye)
        val b = CompanionRoam.waypoint(seed = 7L, index = 3, surface = floor, eyeM = eye)
        assertEquals(a, b)
    }

    @Test
    fun `平视时没有视线落点`() {
        val eye = Vec3(0f, 1.6f, 0f)
        assertNull(CompanionRoam.gazeOnSurface(eye, Vec3(0f, 0f, -1f), listOf(floor)))
        assertNull(CompanionRoam.gazeOnSurface(eye, Vec3(0f, 1f, -0.2f), listOf(floor)))
    }

    @Test
    fun `俯视时落点在前方地面上`() {
        val eye = Vec3(0f, 1.6f, 0f)
        val point = CompanionRoam.gazeOnSurface(eye, Vec3(0f, -1f, -1f), listOf(floor))!!
        assertTrue(point.z < 0f)
        assertEquals(0.39f, point.y, 1e-4f)
    }
}
