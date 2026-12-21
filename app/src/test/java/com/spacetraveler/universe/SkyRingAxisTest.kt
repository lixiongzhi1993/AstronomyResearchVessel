package com.spacetraveler.universe

import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import com.spacetraveler.porthole.SkyRingAxis

/**
 * 辅助圈（逃逸圈 / 世界视界线）的**基准锁**：BUG-0145 的回归防护。
 *
 * ## 被锁住的现象
 *
 * 两条圈的顶点由 `SystemSkyFromCruise.stageDirectionOf` 算出，出来的是**天球方向**；
 * 实体曾经被放进 `rig.rotatingEntities`，于是每帧又被天球旋转转了一遍。
 * 贴地时表现为虚线逃逸圈翻到脚下、实线视界线跑到头顶（2026-11-19 用户截图）。
 *
 * ## 锁的是什么
 *
 * [SkyRingAxis.worldAxis] 是"天球方向 → 世界（Stage）方向"的**唯一**换算入口，
 * 三条不变式：
 * 1. 飞行域：结果 = `skyRotation · skyAxis`（乘且只乘一次）；
 * 2. 贴地域：结果只由当地天顶决定，**与 `skyRotation` 无关**（换任何姿态结果不变）；
 * 3. 退化输入不产生 NaN，也不返回零向量。
 */
class SkyRingAxisTest {

    /** 90° 绕 +Y：把 +Z 转到 +X，用来暴露"多转一层"。 */
    private val quarterYaw = FlightQuat.fromAxisAngle(Vec3.UP, (PI / 2.0).toFloat())

    /** 另一个姿态，用来验证"贴地域结果与姿态无关"。 */
    private val tilted = FlightQuat.fromAxisAngle(Vec3(1f, 0f, 0f), (PI / 3.0).toFloat())

    @Test
    fun `飞行域只乘一次天球旋转`() {
        val skyAxis = Vec3(0f, 0f, 1f)
        val world =
            SkyRingAxis.worldAxis(
                skyAxis = skyAxis,
                skyRotation = quarterYaw,
                groundUpStage = null,
                groundSkyActive = false,
                awayFromBody = true,
            )
        assertEquals("结果必须是 R·axis", 1f, world.x, 1e-5f)
        assertEquals(0f, world.y, 1e-5f)
        assertEquals(0f, world.z, 1e-5f)
        assertEquals("必须是单位向量", 1f, world.length(), 1e-5f)
    }

    @Test
    fun `贴地域逃逸圈轴就是当地天顶且与姿态无关`() {
        val up = Vec3(0.3f, 0.9f, -0.2f).normalized()
        val fromQuarter =
            SkyRingAxis.worldAxis(
                skyAxis = Vec3(0f, 0f, 1f),
                skyRotation = quarterYaw,
                groundUpStage = up,
                groundSkyActive = true,
                awayFromBody = true,
            )
        val fromTilted =
            SkyRingAxis.worldAxis(
                skyAxis = Vec3(1f, 0f, 0f),
                skyRotation = tilted,
                groundUpStage = up,
                groundSkyActive = true,
                awayFromBody = true,
            )
        // BUG-0145 的判据：贴地域的圈**不吃**天球旋转，换姿态必须一字不变
        assertEquals("与姿态无关：x", fromQuarter.x, fromTilted.x, 1e-6f)
        assertEquals("与姿态无关：y", fromQuarter.y, fromTilted.y, 1e-6f)
        assertEquals("与姿态无关：z", fromQuarter.z, fromTilted.z, 1e-6f)
        assertEquals("必须正好是天顶", 1f, Vec3.dot(fromQuarter, up), 1e-5f)
    }

    @Test
    fun `贴地域视界线轴是当地天底`() {
        val up = Vec3(0f, 1f, 0f)
        val world =
            SkyRingAxis.worldAxis(
                skyAxis = Vec3(0f, 0f, 1f),
                skyRotation = quarterYaw,
                groundUpStage = up,
                groundSkyActive = true,
                awayFromBody = false,
            )
        assertEquals("视界线指向天体中心 = −up", -1f, Vec3.dot(world, up), 1e-5f)
    }

    @Test
    fun `贴地标志为真但没有天顶时退回飞行域`() {
        val skyAxis = Vec3(0f, 0f, 1f)
        val world =
            SkyRingAxis.worldAxis(
                skyAxis = skyAxis,
                skyRotation = quarterYaw,
                groundUpStage = null,
                groundSkyActive = true,
                awayFromBody = true,
            )
        assertEquals("没有天顶就只能按天球方向画", 1f, world.x, 1e-5f)
        assertEquals(0f, world.z, 1e-5f)
    }

    @Test
    fun `退化输入不产生 NaN 也不返回零向量`() {
        val cases =
            listOf(
                Vec3.ZERO to FlightQuat.IDENTITY,
                Vec3(0f, 0f, 1f) to FlightQuat(0f, 0f, 0f, 0f),
                Vec3(Float.NaN, 0f, 0f) to FlightQuat.IDENTITY,
            )
        cases.forEach { (skyAxis, rotation) ->
            val world =
                SkyRingAxis.worldAxis(
                    skyAxis = skyAxis,
                    skyRotation = rotation,
                    groundUpStage = null,
                    groundSkyActive = false,
                    awayFromBody = true,
                )
            assertTrue(
                "(${skyAxis.x},${skyAxis.z}) + ${rotation.w} 不能出 NaN",
                world.x.isFinite() && world.y.isFinite() && world.z.isFinite(),
            )
            assertTrue("不能是零向量", world.lengthSquared() > 0.5f)
        }
    }
}
