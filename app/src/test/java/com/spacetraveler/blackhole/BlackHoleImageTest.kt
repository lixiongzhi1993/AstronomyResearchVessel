package com.spacetraveler.blackhole

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 黑洞贴图成像的回归锁：像平面映射、阴影、盘的投影、色调映射。
 *
 * 这些断言都用**碰撞参数**表达（贴图归一化半径 × `b_crit / SHADOW_RATIO_IN_IMAGE`），
 * 而不是"第几个像素"。这样换分辨率（512 → 1024）不需要改判据。
 */
class BlackHoleImageTest {

    @Test
    fun `中心像素与阴影内部一律是黑的`() {
        val path = SchwarzschildLens.RayPath()
        val out = HdrRgb()
        listOf(5.0, 40.0, 72.0, 88.0).forEach { inclination ->
            val camera = BlackHoleImage.Camera(inclination)
            BlackHoleImage.radianceAt(0.0, 0.0, camera, SEED, path, out)
            assertEquals("i=$inclination° 正中心必须是黑的", 0.0, luminance(out), 0.0)
        }
    }

    @Test
    fun `正对盘面时整个阴影都是黑的`() {
        // 近正对（i = 5°）时盘在视线的横向，没有任何盘面挡在阴影前面 ⇒ 阴影整圈全黑。
        val path = SchwarzschildLens.RayPath()
        val out = HdrRgb()
        val camera = BlackHoleImage.Camera(5.0)
        for (angleStep in 0 until 16) {
            val angle = angleStep * Math.PI / 8.0
            val radius = BlackHoleImage.SHADOW_RATIO_IN_IMAGE * 0.95
            BlackHoleImage.radianceAt(
                normalizedX = radius * kotlin.math.cos(angle),
                normalizedY = radius * kotlin.math.sin(angle),
                camera = camera,
                seed = SEED,
                path = path,
                out = out,
            )
            assertEquals("正对盘面时阴影内部不该有任何发光（方位 $angle）", 0.0, luminance(out), 0.0)
        }
    }

    @Test
    fun `侧视时盘的前缘横穿阴影但不填满`() {
        // i = 80°：盘几乎侧对 ⇒ 盘的前缘是一条横穿阴影的亮带。两个方向都必须成立：
        //   ① 阴影里确实有一条亮带（那是盘本身，不是漏光）；
        //   ② 亮带很窄，阴影大部分区域仍是黑的（否则黑洞读成一颗亮球）。
        // 判据沿**竖直中线**扫描（亮带是水平的，竖线一定会切到它），与分辨率无关。
        val path = SchwarzschildLens.RayPath()
        val out = HdrRgb()
        val camera = BlackHoleImage.Camera(80.0)
        val samples = 200
        var lit = 0
        for (index in 0 until samples) {
            // y 从 +0.27（阴影上方边缘）扫到 -0.27
            val y = 0.27 - index * 0.54 / (samples - 1)
            BlackHoleImage.radianceAt(0.0, y, camera, SEED, path, out)
            if (luminance(out) > MIN_VISIBLE) lit++
        }
        val fraction = lit.toDouble() / samples
        assertTrue("阴影里必须有盘前缘那一条亮带（实得 $lit/$samples）", lit > 0)
        assertTrue("亮带不能占满阴影（实得 $lit/$samples = $fraction）", fraction < 0.35)
    }

    @Test
    fun `正对盘面时画出一个环`() {
        // i = 5°：盘的内缘 b = 3 R_s ⇒ 归一化半径 3×0.28/2.598 ≈ 0.323，
        // 外缘 8.5 R_s ⇒ 0.916。所以 0.5 / 0.7 都在盘上。
        val camera = BlackHoleImage.Camera(5.0)
        listOf(0.5, 0.7).forEach { radius ->
            val inner = radianceAtRadius(camera, radius, angleRadians = 0.0)
            val outer = radianceAtRadius(camera, radius, angleRadians = Math.PI / 2.0)
            assertTrue("正对盘面时 r=$radius 必须发光（实得 $inner）", inner > MIN_VISIBLE)
            assertTrue("盘面不该只有一条半径亮（实得 $outer）", outer > MIN_VISIBLE)
        }
    }

    @Test
    fun `侧视时阴影上缘出现透镜弧`() {
        // i = 80°：盘几乎侧对，阴影正上方那一条是"盘背面被弯上来的次级像"。
        // 判据：阴影上缘的一条带比同一方位远处的空天更亮。
        val camera = BlackHoleImage.Camera(80.0)
        val arc = radianceAtRadius(camera, radius = 0.36, angleRadians = Math.PI / 2.0)
        val emptySky = radianceAtRadius(camera, radius = 0.92, angleRadians = Math.PI / 2.0)
        assertTrue("阴影上缘必须有透镜弧（弧=$arc 空天=$emptySky）", arc > MIN_VISIBLE)
        assertTrue("阴影上缘应明显亮于空天（弧=$arc 空天=$emptySky）", arc > emptySky * 2.0)
    }

    @Test
    fun `贴图四角保持全黑`() {
        // 盘的外缘 8.5 R_s 必须整个落在板内：板角对应的 b ≈ 9.28 R_s。
        // 四角有亮度就说明盘被板边切出一条直边。
        val path = SchwarzschildLens.RayPath()
        val out = HdrRgb()
        listOf(5.0, 50.0, 72.0, 88.0).forEach { inclination ->
            val camera = BlackHoleImage.Camera(inclination)
            for (signX in listOf(-1.0, 1.0)) {
                for (signY in listOf(-1.0, 1.0)) {
                    BlackHoleImage.radianceAt(signX, signY, camera, SEED, path, out)
                    assertEquals(
                        "i=$inclination° 板角 (${signX},${signY}) 不该有发光",
                        0.0,
                        luminance(out),
                        0.0,
                    )
                }
            }
        }
    }

    @Test
    fun `倾角不同画面不同`() {
        val faceOn = BlackHoleImage.Camera(5.0)
        val edgeOn = BlackHoleImage.Camera(85.0)
        var difference = 0.0
        for (index in 0 until 12) {
            val angle = index * Math.PI / 6.0
            val a = radianceAtRadius(faceOn, 0.5, angle)
            val b = radianceAtRadius(edgeOn, 0.5, angle)
            difference += kotlin.math.abs(a - b)
        }
        assertTrue("正对与侧视的盘面投影必须明显不同（累计差 $difference）", difference > 0.2)
    }

    @Test
    fun `色调映射落在合法范围且单调`() {
        var previous = -1
        listOf(0.0, 1e-6, 0.001, 0.05, 0.2, 0.5, 1.0, 4.0, 100.0).forEach { linear ->
            val byte = BlackHoleImage.toDisplayByte(linear, BlackHoleImage.DEFAULT_EXPOSURE)
            assertTrue("显示值越界：$byte", byte in 0..255)
            assertTrue("色调映射必须单调不减（$linear -> $byte）", byte >= previous)
            previous = byte
        }
        assertEquals("线性 0 必须映射到 0", 0, BlackHoleImage.toDisplayByte(0.0, 1.0))
    }

    @Test
    fun `同一像平面参数可复算`() {
        val camera = BlackHoleImage.Camera(72.0)
        val first = radianceAtRadius(camera, 0.55, 1.2)
        val second = radianceAtRadius(camera, 0.55, 1.2)
        assertEquals("同参数必须给出同一亮度", first, second, 0.0)
        val otherSeed = HdrRgb()
        BlackHoleImage.radianceAt(
            normalizedX = 0.55 * kotlin.math.cos(1.2),
            normalizedY = 0.55 * kotlin.math.sin(1.2),
            camera = camera,
            seed = SEED + 1,
            path = SchwarzschildLens.RayPath(),
            out = otherSeed,
        )
        assertNotEquals("换种子必须换花纹", first, luminance(otherSeed))
    }

    /** 在归一化半径 [radius]、方位 [angleRadians] 处取一次亮度。 */
    private fun radianceAtRadius(
        camera: BlackHoleImage.Camera,
        radius: Double,
        angleRadians: Double,
    ): Double {
        val path = SchwarzschildLens.RayPath()
        val out = HdrRgb()
        BlackHoleImage.radianceAt(
            normalizedX = radius * kotlin.math.cos(angleRadians),
            normalizedY = radius * kotlin.math.sin(angleRadians),
            camera = camera,
            seed = SEED,
            path = path,
            out = out,
        )
        return luminance(out)
    }

    /** 亮度（线性 RGB 加权）。 */
    private fun luminance(rgb: HdrRgb): Double = 0.2126 * rgb.red + 0.7152 * rgb.green + 0.0722 * rgb.blue

    private companion object {
        /** 固定种子。 */
        const val SEED = 0x5EA7L

        /**
         * "有发光"的门槛（Rec.709 线性亮度）。
         *
         * 2026-11-26 从 0.02 降到 0.01：吸积盘改成**暗金**后蓝通道接近 0，而 Rec.709 的
         * 蓝权重是 0.0722 —— 同一个"看得见的亮度"换算出来的 luminance 比白盘低约 30–40%
         * （实测透镜弧 0.0141）。门槛不跟着调，测的就不是"有没有弧"而是"盘是不是白"。
         */
        const val MIN_VISIBLE = 0.01
    }
}
