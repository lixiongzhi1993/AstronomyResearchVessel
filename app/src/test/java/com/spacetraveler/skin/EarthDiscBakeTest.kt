package com.spacetraveler.skin

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.phaseBasisOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 窗外圆面（T0）的地球反照率烘焙自检。
 *
 * ## 为什么需要这组测试
 *
 * `ADR-0023` 拍板「T0 圆面按皮肤烘焙」之后，圆面从"径向渐变"变成"正交投影的真实反照率"。
 * 这条链上有三处必须同时正确，任何一处错了症状都是"颜色不对"这种极难定位的现象：
 *
 * | 环节 | 错了会怎样 |
 * | --- | --- |
 * | 圆面坐标 → 球面方向 | 大洲位置错（太平洋贴在非洲的位置） |
 * | 方向 → 皮肤 uv | 南北 / 东西镜像 |
 * | 线性 → sRGB | 整颗星球发暗（线性 0.25 按 ×255 写成 64，正确是 137） |
 *
 * 模拟器截图只能看到"大致是颗蓝绿球"（空间层还叠了天球旋转与明暗相位），
 * 所以这三条必须在这里用**合成皮肤**锁住：合成图里色块是分片的，颜色去了哪无法含糊。
 */
class EarthDiscBakeTest {

    /** 合成皮肤的宽度（纹素）；宽 ≥ 8 是 `EarthSkin.decode` 的下限。 */
    private val width = 32

    /** 合成皮肤的高度（纹素）；等距圆柱要求 = 宽 / 2。 */
    private val height = 16

    /** 海洋色（sRGB）：深蓝。 */
    private val ocean = (30 shl 16) or (60 shl 8) or 120

    /** 陆地色（sRGB）：沙黄。 */
    private val land = (200 shl 16) or (170 shl 8) or 90

    /** 北半球色（sRGB）：冰白偏蓝。 */
    private val ice = (210 shl 16) or (215 shl 8) or 230

    /** 南半球色（sRGB）：植被绿。 */
    private val vegetation = (30 shl 16) or (110 shl 8) or 50

    /**
     * 合成皮肤：分片着色的等距圆柱图。
     *
     * | 区域 | 颜色 | 用来验什么 |
     * | --- | --- | --- |
     * | 中心两列（经度 ±22°）× 中心两行（纬度 ±22°） | 沙黄 | 圆面中心对准本初子午线 × 赤道 |
     * | 北纬 45° 以北 | 冰白 | 圆面的"上"是北 |
     * | 南纬 45° 以南 | 植被绿 | 圆面的"下"是南 |
     * | 其余 | 海蓝 | 侧向采到海洋 |
     */
    private val skin: EarthSkin = run {
        val pixels = IntArray(width * height) { ocean }
        for (y in 0 until height) {
            val latitudeShare = y.toDouble() / height // 0 = 北极
            val color =
                when {
                    latitudeShare < 0.25 -> ice
                    latitudeShare > 0.75 -> vegetation
                    else -> ocean
                }
            for (x in 0 until width) {
                pixels[y * width + x] = color
            }
        }
        // 覆盖中心那 2×2 格为陆地（经度 0 附近、赤道附近）
        for (y in height / 2 - 1..height / 2) {
            for (x in width / 2 - 1..width / 2) {
                pixels[y * width + x] = land
            }
        }
        EarthSkin.decode(
            albedoArgb = pixels,
            albedoWidth = width,
            albedoHeight = height,
            heightGray = ByteArray(width * height),
            heightWidth = width,
            heightHeight = height,
        )
    }

    @Test
    fun `圆面中心对着本初子午线与赤道 读到陆地色`() {
        // east = north = 0 ⇒ 方向 (0, 0, 1) ⇒ 经度 0、纬度 0 ⇒ 合成图中心那一格。
        // 同时验 sRGB → 线性：沙黄 (200,170,90) 的线性值约 (0.578, 0.402, 0.103)，
        // 按"线性 ×255"错算会得到 (147,102,26) 那种偏暗的结果。
        val color = EarthDiscBake.surfaceLinearAt(0.0, 0.0, skin)
        assertEquals("中心红分量应为沙黄的线性值", 0.578f, color.red, 0.02f)
        assertEquals("中心蓝分量应为沙黄的线性值", 0.103f, color.blue, 0.02f)
    }

    @Test
    fun `圆面东侧读到海洋色`() {
        // east = 0.9 对应经度约 +64°（远在合成图那块陆地之外）
        val color = EarthDiscBake.surfaceLinearAt(0.9, 0.0, skin)
        assertTrue("圆面东侧应偏蓝（海洋色）：$color", color.blue > color.red)
    }

    @Test
    fun `圆面的上方是北 下方是南`() {
        // 这一条防的是 "north 取负写反"：合成图北半球是冰白、南半球是植被绿，
        // 写反了就会在"上方"读到绿色（= 大洲上下颠倒）。
        val north = EarthDiscBake.surfaceLinearAt(0.0, 0.9, skin)
        val south = EarthDiscBake.surfaceLinearAt(0.0, -0.9, skin)
        assertTrue("圆面上方应读到冰白（三通道都高）：$north", north.red > 0.4f && north.green > 0.4f)
        assertTrue("圆面下方应读到植被绿（g 最高）：$south", south.green > south.red && south.green > south.blue)
    }

    @Test
    fun `圆面中心跟着观察者走 背面看到的是另一半球`() {
        // BUG-0149 的核心：旧实现没有观察者入参，圆面中心恒为 +Z（合成图里的沙黄陆地）。
        // 现在给一个"从地球背面看"的观察基（outward = −Z = 180°E），中心应读到海洋，
        // 而不是仍然读到地中海那块陆地。
        val seaView = phaseBasisOf(DoubleVec3(0.0, 0.0, -1.0))
        val center = EarthDiscBake.surfaceLinearAt(0.0, 0.0, seaView, skin)
        assertTrue("背面视图的圆面中心应读到海洋（蓝 > 红）：$center", center.blue > center.red)
        // 同一套皮肤、同一个圆面坐标：默认视图（+Z）必须仍然是陆地色。
        // 两条一起断言才说明"跟着观察者走"，而不是"整体换个颜色"。
        val defaultCenter = EarthDiscBake.surfaceLinearAt(0.0, 0.0, skin)
        assertTrue("默认视图的中心应仍是陆地色：$defaultCenter", defaultCenter.red > defaultCenter.blue)
    }

    @Test
    fun `圆面坐标反算出的方向是单位向量`() {
        val basis = phaseBasisOf(DoubleVec3(0.3, -0.5, 0.81))
        for (east in doubleArrayOf(0.0, 0.5, -0.7)) {
            for (north in doubleArrayOf(0.0, 0.5, -0.4)) {
                val squared = east * east + north * north
                if (squared >= 1.0) continue
                val direction = basis.directionAt(east, north, kotlin.math.sqrt(1.0 - squared))
                assertEquals("($east,$north) 反算方向不是单位向量", 1.0, direction.length(), 1e-9)
            }
        }
    }

    @Test
    fun `圆面之外给出大气色 而不是继续采反照率`() {
        val outside = EarthDiscBake.surfaceLinearAt(1.4, 0.0, skin)
        assertEquals(EarthDiscBake.ATMOSPHERE_LINEAR.red, outside.red, 1e-6f)
        assertEquals(EarthDiscBake.ATMOSPHERE_LINEAR.blue, outside.blue, 1e-6f)
    }

    @Test
    fun `圆面边缘混入大气蓝 但中心不混`() {
        // 中心：反照率原样（上面那条已经锁到 0.103）；边缘：向大气蓝（0.78）靠。
        // 若 RIM_BLEND_START 写错（例如把 0.94 写成 9.4），中心也会被混色。
        val center = EarthDiscBake.surfaceLinearAt(0.0, 0.0, skin)
        val rim = EarthDiscBake.surfaceLinearAt(0.0, 0.98, skin)
        assertTrue("边缘应显著更偏蓝：center=${center.blue} rim=${rim.blue}", rim.blue > center.blue + 0.1f)
        assertTrue("边缘不该整颗发蓝到丢掉反照率：rim=${rim.blue}", rim.blue < 0.9f)
    }

    @Test
    fun `线性转 sRGB 是可逆的`() {
        // 六档覆盖暗部（线性段）、中间调、亮部；误差 1 个字节以内。
        for (byte in intArrayOf(0, 10, 64, 128, 200, 255)) {
            val back = EarthDiscBake.srgbByteOf(EarthSkin.srgbByteToLinear(byte))
            assertEquals("$byte 往返后变了", byte.toLong(), back.toLong())
        }
    }

    @Test
    fun `线性 0_25 必须编码成 sRGB 约 137 而不是 64`() {
        // 这条锁的是"整颗星球发暗"这个具体缺陷：直接把线性值 ×255 会得到 64。
        val encoded = EarthDiscBake.srgbByteOf(0.25f)
        assertTrue("线性 0.25 应编码成 sRGB ≈137，实际 $encoded", encoded in 134..140)
    }

    @Test
    fun `足迹常量的量级是几十公里`() {
        // 80 km 是 ADR-0023 §4.2 给 T0 的固定值。换成弧度后必须落在 0.01 rad 量级，
        // 否则 `EarthSkin.levelForFootprintRad` 会选错 mip（太小闪烁、太大糊掉大洲）。
        assertTrue("足迹弧度 ${EarthDiscBake.FOOTPRINT_RAD}", EarthDiscBake.FOOTPRINT_RAD in 0.005..0.02)
        assertTrue("足迹米数 ${EarthDiscBake.FOOTPRINT_M}", EarthDiscBake.FOOTPRINT_M in 5e4..2e5)    }
}
