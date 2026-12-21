package com.spacetraveler.universe

import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.SkyBody
import com.spacetraveler.universe.SkyBodyKind
import com.spacetraveler.universe.adapter.BODY_DISC_TEXTURE_SIZE_PX
import com.spacetraveler.universe.adapter.BODY_HALO_SCALE
import com.spacetraveler.universe.adapter.DISC_AA_BAND_SHARE
import com.spacetraveler.universe.adapter.DISC_EDGE_RATIO
import com.spacetraveler.universe.adapter.bodyDiscBrightnessAt
import com.spacetraveler.universe.adapter.bodyDiscCoverageAt
import com.spacetraveler.universe.adapter.bodyImpostorIntensityAt
import com.spacetraveler.universe.adapter.createBodyImpostorMeshModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 天体圆面贴图与 impostor 四边形的形状自检。
 *
 * ## 为什么要有这组测试
 *
 * 负责人 2026-11-01 反馈「抵达星系团、退出跃迁后前方没有看到恒星天体」。
 * 当时的日志证明天体层已经装上（`天体=7`）、网格非退化、方向在正前方，
 * 唯一的问题是**贴图用了星点晕圈那种点状 PSF**：高斯核 σ=0.10，
 * 1.14° 的恒星只剩 0.1° 的亮核，和一颗普通星点没有区别。
 *
 * 这组断言把"圆面必须占满物理半径"变成可执行的条件：
 *
 * | 断言 | 防的是什么 |
 * | --- | --- |
 * | 圆面边界（`1/2.6`）处仍有 0.2 以上亮度 | 贴图退化成点状 PSF（本次缺陷） |
 * | 圆面一半半径处 ≥ 0.6 | 圆面变成"中心亮、周围立刻暗"的光点 |
 * | 四边形边界归零 + 单调不增 | 出现硬边方块 / 明暗环 |
 * | 四边形顶点 = 视直径 × 2.6 | 圆面比物理张角小，恒星看起来比实际远 |
 */
class BodyImpostorShapeTest {

    @Test
    fun `中心强度为 1`() {
        assertEquals(1f, bodyImpostorIntensityAt(0f), 0.02f)
    }

    @Test
    fun `四边形边界归零`() {
        assertEquals(0f, bodyImpostorIntensityAt(1f), 0f)
        assertEquals(0f, bodyImpostorIntensityAt(1.5f), 0f)
    }

    @Test
    fun `从中心到边界单调不增`() {
        var previous = bodyImpostorIntensityAt(0f)
        var radius = 0f
        while (radius < 1f) {
            radius += 0.01f
            val current = bodyImpostorIntensityAt(radius)
            assertTrue("半径 $radius 处强度上升了：$previous -> $current", current <= previous + 1e-4f)
            previous = current
        }
    }

    @Test
    fun `圆面边界处仍是实心亮度 不会退化成点状光斑`() {
        // 这条就是本次缺陷的回归锁：星点晕圈贴图在同一点只有 0.07 左右
        val atDiscEdge = bodyImpostorIntensityAt(DISC_EDGE_RATIO * 0.9f)
        assertTrue("圆面 90% 半径处强度过低：$atDiscEdge", atDiscEdge > 0.2f)
    }

    @Test
    fun `圆面内部大部分都是亮的`() {
        val atHalfDisc = bodyImpostorIntensityAt(DISC_EDGE_RATIO * 0.5f)
        assertTrue("圆面一半半径处应该 ≥0.6，实际 $atHalfDisc", atHalfDisc >= 0.6f)
    }

    @Test
    fun `外发光在圆面之外衰减 但不会立刻归零`() {
        val justOutside = bodyImpostorIntensityAt(DISC_EDGE_RATIO * 1.2f)
        assertTrue("圆面外 20% 处应该有可见光晕，实际 $justOutside", justOutside > 0.05f)
        assertTrue("光晕不该比圆面边缘更亮", justOutside < bodyImpostorIntensityAt(DISC_EDGE_RATIO * 0.9f))
    }

    @Test
    fun `四边形半边长等于视半径乘以光晕倍数`() {
        // 圆心方向取 −Z（正前方），断言顶点位置就是"球半径 × tan(半角) × 2.6"
        val radiusM = 9.85f
        val halfAngleDegrees = 1.14f
        val body =
            SkyBody(
                direction = Vec3(0f, 0f, -1f),
                halfAngleDegrees = halfAngleDegrees,
                red = 1f,
                green = 1f,
                blue = 1f,
                kind = SkyBodyKind.STAR,
                label = "K 型橙星",
            )
        val model = createBodyImpostorMeshModel(listOf(body), radiusM)
        assertEquals("一个天体 = 一个四边形", 4, model.positions.size)
        // 四边形半边长：取 x 方向最大偏移（切平面基里必有一根轴落在屏幕横向）
        val halfWidth = model.positions.maxOf { kotlin.math.abs(it.x) }
        val expected =
            (kotlin.math.tan(Math.toRadians(halfAngleDegrees.toDouble())) * radiusM * BODY_HALO_SCALE).toFloat()
        assertEquals("四边形半边长必须是视半径的 ${BODY_HALO_SCALE} 倍", expected, halfWidth, 1e-3f)
        assertTrue("圆面半径（四边形 / ${BODY_HALO_SCALE}）应等于视半径", halfWidth / BODY_HALO_SCALE > 0f)
    }

    // ---- 五、实体圆面贴图（alpha = 覆盖度）----
    //
    // 2026-11-03 负责人反馈「远景行星半透明、没有实体，边缘锯齿严重」。
    // 根因是天体层用了加法混合（只会变亮、永不遮挡），且贴图 alpha 恒为 1，
    // 换成 alpha over 就会变成一块实心方玻璃。所以新增一张 alpha 承担覆盖度的贴图，
    // 下面这几条锁住它的形状。

    @Test
    fun `实体圆面内部必须完全不透明`() {
        // 覆盖度 = 1 才挡得住背后的星点；不到 1 就又回到"半透明"的观感
        assertEquals(1f, bodyDiscCoverageAt(0f), 1e-6f)
        assertEquals(1f, bodyDiscCoverageAt(DISC_EDGE_RATIO * 0.5f), 1e-6f)
        assertEquals(1f, bodyDiscCoverageAt(DISC_EDGE_RATIO * 0.8f), 1e-6f)
    }

    @Test
    fun `实体圆面边界两侧都有半透明过渡带（抗锯齿）`() {
        // 过渡带以物理半径为中心：内侧已开始下降、外侧尚未归零
        val justInside = bodyDiscCoverageAt(DISC_EDGE_RATIO * 0.98f)
        val justOutside = bodyDiscCoverageAt(DISC_EDGE_RATIO * 1.02f)
        assertTrue("圆面内侧应已开始过渡，实际 $justInside", justInside < 1f)
        assertTrue("圆面外侧不该立刻归零，实际 $justOutside", justOutside > 0f)
        assertTrue("外侧必须比内侧更透明", justOutside < justInside)
    }

    @Test
    fun `实体圆面覆盖度单调不增且四边形边界归零`() {
        var previous = bodyDiscCoverageAt(0f)
        var radius = 0f
        while (radius < 1f) {
            radius += 0.005f
            val current = bodyDiscCoverageAt(radius)
            assertTrue("半径 $radius 处覆盖度上升了：$previous -> $current", current <= previous + 1e-5f)
            previous = current
        }
        assertEquals("四边形边界必须归零，否则会看到方框", 0f, bodyDiscCoverageAt(1f), 0f)
        assertEquals(0f, bodyDiscCoverageAt(1.5f), 0f)
    }

    @Test
    fun `实体圆面亮度在圆面内做临边昏暗 圆面外不再二次衰减`() {
        // 圆面内部：中心亮、边缘暗（读到的是球面）
        assertTrue(bodyDiscBrightnessAt(DISC_EDGE_RATIO) < bodyDiscBrightnessAt(0f))
        // 圆面外：亮度保持临边值，暗由 alpha 承担（否则光晕会变成两层衰减、看起来像黑边）
        val atEdge = bodyDiscBrightnessAt(DISC_EDGE_RATIO)
        assertEquals(atEdge, bodyDiscBrightnessAt(DISC_EDGE_RATIO * 1.5f), 1e-6f)
        assertEquals(atEdge, bodyDiscBrightnessAt(0.99f), 1e-6f)
    }

    @Test
    fun `贴图分辨率要够让过渡带经得起缩小`() {
        // 这条锁的是"为什么把贴图从 64 提到 256"：
        // 过渡带在**纹素**上的宽度 = 边长 × 圆面占比 × 带宽占比。
        // 小于 4 纹素时，缩到屏幕上（常见 3–5 倍）过渡带不足 1 像素 →
        // alpha 只能取到带里的某一个值，边缘随亚像素位置跳动 = 锯齿。
        val bandTexels =
            BODY_DISC_TEXTURE_SIZE_PX * DISC_EDGE_RATIO * DISC_AA_BAND_SHARE
        assertTrue("过渡带只有 $bandTexels 纹素，缩到屏幕上必然出现锯齿", bandTexels >= 4f)
    }

    @Test
    fun `屏幕上 20 像素的行星边缘必须有多个中间 alpha 而不是一刀切`() {
        // 直接按屏幕像素采样覆盖度：一个 r=20 px 的圆面，沿半径方向走过过渡带时
        // 中间值（0.05–0.95）的像素数必须 > 1，否则就是"半透明/不透明"二值边缘 = 锯齿。
        val radiusPx = 20f
        var intermediate = 0
        var previous = Float.MAX_VALUE
        val steps = (radiusPx * 4).toInt()
        for (step in 0..steps) {
            val r = step / steps.toFloat() * radiusPx
            val normalized = r / radiusPx * DISC_EDGE_RATIO
            val coverage = bodyDiscCoverageAt(normalized)
            if (coverage > 0.05f && coverage < 0.95f) intermediate++
            // 同时守住单调：屏幕上一个方向的采样不该回弹
            assertTrue("半径 $r px 处覆盖度回弹：$previous -> $coverage", coverage <= previous + 1e-5f)
            previous = coverage
        }
        assertTrue("20 px 的行星边缘只有 $intermediate 个中间值，抗锯齿没生效", intermediate >= 2)
    }
}
