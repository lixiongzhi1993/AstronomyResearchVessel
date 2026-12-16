package com.spacetraveler.warp

import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.math.Vec3
import com.spacetraveler.math.RadialProjection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 梭形透镜（R5 / R6）的纯函数锁。
 *
 * 这些用例只依赖 `WarpLens` 的数学，不碰渲染：透镜是"点 → 点"的映射，
 * 所以"梭内直线保持直线、梭外被拧弯"可以在 JVM 上锁死。
 */
class WarpLensTest {
    @Test
    fun `星系和团的角向压缩不折叠且与底盘逆投影重合`() {
        for (tier in listOf(ThrottleTier.JUMP_SECTOR, ThrottleTier.JUMP_GROUP, ThrottleTier.JUMP_OBSERVABLE)) {
            val k = WarpLens.projectionStrength(tier)
            var last = -1f
            for (step in 0..100) {
                val r = step / 100f
                val screen = r * RadialProjection.projectedScale(r, 0f, 1f, k)
                assertTrue(screen > last)
                val source = screen / kotlin.math.sqrt(1f + k * (1f - screen * screen))
                assertEquals(r, source, 1e-5f)
                assertEquals(screen, r * RadialProjection.projectedScale(0f, r * 3f, 3f, k), 1e-5f)
                last = screen
            }
            assertEquals(1f, last, 1e-6f)
            assertTrue(RadialProjection.projectedScale(0.5f, 0f, 1f, k) > 1.1f)
        }
    }


    private val identity = WarpLens.frameOf(Vec3.FORWARD)!!

    @Test
    fun `档位越高梭形越细`() {
        val tiers =
            listOf(
                ThrottleTier.JUMP_SECTOR,
                ThrottleTier.JUMP_GALACTIC,
                ThrottleTier.JUMP_INTERGALACTIC,
                ThrottleTier.JUMP_GROUP,
                ThrottleTier.JUMP_CLUSTER,
                ThrottleTier.JUMP_SUPERCLUSTER,
                ThrottleTier.JUMP_OBSERVABLE,
            )
        var previous = Float.MAX_VALUE
        tiers.forEach { tier ->
            val radius = WarpLens.radiusM(tier)
            assertTrue("${tier.titleZh} 的梭形半径必须比上一档更细", radius < previous)
            assertEquals("半径 = 半径比 × 半长", WarpLens.ratio(tier) * WarpLens.HALF_LENGTH_M, radius, 1e-5f)
            previous = radius
        }
        assertEquals("顶档要收成细梭（R/L = 0.12）", 0.12f, WarpLens.ratio(ThrottleTier.JUMP_OBSERVABLE), 1e-6f)
        assertEquals("首档是 0.55", 0.55f, WarpLens.ratio(ThrottleTier.JUMP_SECTOR), 1e-6f)
    }

    @Test
    fun `纵向压缩始终轻于横向`() {
        listOf(
            ThrottleTier.JUMP_SECTOR,
            ThrottleTier.JUMP_INTERGALACTIC,
            ThrottleTier.JUMP_OBSERVABLE,
        ).forEach { tier ->
            assertTrue(
                "${tier.titleZh} 的纵向缩放要大于横向（需求：前后扭曲更低）",
                WarpLens.longitudinalScale(tier) > WarpLens.ratio(tier),
            )
            assertTrue("纵向不能超过 1（不能拉长）", WarpLens.longitudinalScale(tier) <= 1f)
        }
    }

    @Test
    fun `近轴线段映射后仍近似笔直`() {
        val tier = ThrottleTier.JUMP_SECTOR
        val a = Vec3(0.02f, 0f, 3f)
        val b = Vec3(0.05f, 0f, 8f)
        val c = a + (b - a) * 0.5f
        assertTrue("取点必须在梭内", WarpLens.contains(tier, a))
        assertTrue("取点必须在梭内", WarpLens.contains(tier, b))

        val mappedA = WarpLens.mapLocal(tier, a)
        val mappedB = WarpLens.mapLocal(tier, b)
        val mappedC = WarpLens.mapLocal(tier, c)
        val expected = mappedA + (mappedB - mappedA) * 0.5f
        // 需求 3："越靠近中间区域星光越笔直" —— 中轴附近只允许极小的弯折
        assertEquals("近轴中点必须在中点附近", expected.x, mappedC.x, 0.01f)
        assertEquals("近轴中点必须在中点附近", expected.z, mappedC.z, 0.01f)
    }

    @Test
    fun `越靠梭壁压缩越强`() {
        val tier = ThrottleTier.JUMP_GALACTIC
        val z = 4f
        val wall = WarpLens.transverseWallRadiusM(tier, z)
        assertTrue("该 z 必须有梭壁", wall > 0f)
        val inner = Vec3(wall * 0.2f, 0f, z)
        val outer = Vec3(wall * 0.8f, 0f, z)
        val innerScale = WarpLens.mapLocal(tier, inner).x / inner.x
        val outerScale = WarpLens.mapLocal(tier, outer).x / outer.x
        // 需求 3："越靠近边缘越被扭曲" —— 外圈的压缩系数必须更小
        assertTrue("外圈压缩必须强于内圈（内=$innerScale 外=$outerScale）", outerScale < innerScale)
        assertTrue("轴心附近不能被压缩", innerScale > 0.95f)
    }

    @Test
    fun `梭外的点贴合梭形外壁`() {
        val tier = ThrottleTier.JUMP_SECTOR
        val z = 3f
        val wall = WarpLens.transverseWallRadiusM(tier, z)
        val far = Vec3(wall * 12f, 0f, z)
        val mapped = WarpLens.mapLocal(tier, far)
        // 需求 3："梭形扭曲场外面的星光被扭曲贴合到外壁上" ⇒ 横向半径钳在壁内一点点
        assertTrue(
            "远处横向半径必须收进梭壁（映射=${mapped.x} 壁=${wall}）",
            mapped.x <= wall * WarpLens.HUG_FRACTION + 1e-4f,
        )
        assertTrue(
            "远处横向半径必须真的贴到壁上（不能塌到轴上）",
            mapped.x >= wall * WarpLens.HUG_FRACTION * 0.9f,
        )
    }

    @Test
    fun `梭外两端斜率被拧弯`() {
        val tier = ThrottleTier.JUMP_SECTOR
        val inside = Vec3(1f, 0f, 2f)
        val outside = Vec3(6f, 0f, 14f)
        assertTrue("起点在梭内", WarpLens.contains(tier, inside))
        assertFalse("终点在梭外", WarpLens.contains(tier, outside))

        val mappedInside = WarpLens.mapLocal(tier, inside)
        val mappedOutside = WarpLens.mapLocal(tier, outside)
        val actualSlope = (mappedOutside.x - mappedInside.x) / (mappedOutside.z - mappedInside.z)

        // 假设整段都在梭内（纯线性缩放）会得到的斜率：这是"没被拧弯"的参照
        val ratio = WarpLens.ratio(tier)
        val longitudinal = WarpLens.longitudinalScale(tier)
        val linearSlope = ratio * (outside.x - inside.x) / (longitudinal * (outside.z - inside.z))

        val deviation = abs(actualSlope - linearSlope) / linearSlope
        assertTrue(
            "跨梭边界的光束斜率要明显偏离线性参照（实际偏差=${"%.1f".format(deviation * 100)}%）",
            deviation > 0.1f,
        )
    }

    @Test
    fun `梭边界处映射连续`() {
        val tier = ThrottleTier.JUMP_GALACTIC
        val radius = WarpLens.radiusM(tier)
        val onBoundary = Vec3(radius, 0f, 0f)
        val justOutside = Vec3(radius * 1.0001f, 0f, 0f)
        assertEquals("边界点的归一化半径必须是 1", 1f, WarpLens.normalizedRadius(tier, onBoundary), 1e-4f)

        val boundary = WarpLens.mapLocal(tier, onBoundary)
        val outside = WarpLens.mapLocal(tier, justOutside)
        val jump = abs(outside.x - boundary.x) / boundary.x
        assertTrue("跨边界不能有跳变（实际=${"%.4f".format(jump)}）", jump < 1e-3f)
    }

    @Test
    fun `轴向点只被纵向缩放`() {
        val tier = ThrottleTier.JUMP_INTERGALACTIC
        val onAxis = Vec3(0f, 0f, 6f)
        val mapped = WarpLens.mapLocal(tier, onAxis)
        assertEquals("轴上点不能横向移动", 0f, mapped.x, 1e-6f)
        assertEquals("轴上点不能横向移动", 0f, mapped.y, 1e-6f)
        assertEquals("轴上点只受纵向缩放", 6f * WarpLens.longitudinalScale(tier), mapped.z, 1e-5f)
    }

    @Test
    fun `透镜帧把眼睛当原点`() {
        val tier = ThrottleTier.JUMP_GALACTIC
        val eye = Vec3(0f, 1.6f, -2f)
        val point = eye + Vec3(1f, 0.5f, 3f)
        val mapped = identity.map(tier, eye, point)
        val expected = eye + WarpLens.mapLocal(tier, Vec3(1f, 0.5f, 3f))
        assertEquals(expected.x, mapped.x, 1e-4f)
        assertEquals(expected.y, mapped.y, 1e-4f)
        assertEquals(expected.z, mapped.z, 1e-4f)
    }

    @Test
    fun `船头朝上时坐标系不退化`() {
        val frame = WarpLens.frameOf(Vec3.UP)
        assertNotNull("船头贴近 UP 时必须换参考轴，不能建出零向量", frame)
        val built = frame!!
        assertEquals("基向量必须正交", 0f, Vec3.dot(built.forward, built.right), 1e-5f)
        assertEquals("基向量必须正交", 0f, Vec3.dot(built.forward, built.up), 1e-5f)
        assertEquals("基向量必须正交", 0f, Vec3.dot(built.right, built.up), 1e-5f)
    }

    @Test
    fun `零速度不建透镜`() {
        assertNull("速度为零时没有船头方向，透镜必须关掉", WarpLens.frameOf(Vec3.ZERO))
    }
}
