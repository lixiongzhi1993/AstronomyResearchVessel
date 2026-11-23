package com.spacetraveler.skin

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.MutableLinearRgb
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 真实地球皮肤的**数据正确性锁**。
 *
 * ## 为什么这些断言值得占构建时间
 *
 * 皮肤是离线烘的（`tools/earth/bake_earth.py`），两端靠**常量约定**对齐：
 * 量程 `−11 500 … 9 500 m`、贴图方向「第 0 行 = 北极、第 0 列 = 西经 180°」。
 * 任何一端改错都不会编译报错，只会让"珠峰变 71 m"这种整盘错位悄悄进画面 ——
 * 脚本自身也校验一次（`report()`），但脚本可以被绕过（用了旧资产 / 手改了 PNG）。
 *
 * 所以这里**直接读仓库里的资产**做定点断言。
 *
 * ## 读文件的方式
 *
 * Gradle 单测的工作目录是模块根（`app/`），资产在 `src/main/assets/` 下，
 * 与 `PlanetSurfaceShaderParityTest` 读 `../editor-asset/...` 同一约定。
 * 资产缺失时直接失败：宁可构建红，也不要悄悄跳过。
 */
class EarthSkinTest {

    /** 反照率资产（与 `EarthSkinLoader.ALBEDO_ASSET` 同一份文件）。 */
    private val albedoFile = File("src/main/assets/earth/albedo_4096.png")

    /** 高程资产（与 `EarthSkinLoader.HEIGHT_ASSET` 同一份文件）。 */
    private val heightFile = File("src/main/assets/earth/height_2048.png")

    /**
     * 测试用的反照率解码倍率：真正加载走 `inSampleSize = 2`（4096 → 2048），
     * 这里跳采 2 ⇒ 也是 2048 宽，与生产链路同尺寸（mip 级数才对得上）。
     */
    private val albedoStride = 2

    /** 解码一次、8 个用例共用（全幅 inflate 约 1 s，重复解 8 次是浪费）。 */
    private val skin: EarthSkin by lazy { decodeSkin() }

    /** 经纬度 → 天体固定系单位方向（与 `SurfaceGeo` 同约定：+Y 极轴、+Z 本初子午线）。 */
    private fun direction(latitudeDeg: Double, longitudeDeg: Double): DoubleVec3 {
        val latitude = Math.toRadians(latitudeDeg)
        val longitude = Math.toRadians(longitudeDeg)
        val cosLatitude = kotlin.math.cos(latitude)
        return DoubleVec3(
            cosLatitude * kotlin.math.sin(longitude),
            kotlin.math.sin(latitude),
            cosLatitude * kotlin.math.cos(longitude),
        )
    }

    /** 读资产并构造皮肤（反照率按 [albedoStride] 跳采，高程保持原尺寸）。 */
    private fun decodeSkin(): EarthSkin {
        assertTrue("反照率资产必须存在：${albedoFile.absolutePath}", albedoFile.isFile)
        assertTrue("高程资产必须存在：${heightFile.absolutePath}", heightFile.isFile)

        val albedo = TestPngDecoder.decode(albedoFile, albedoStride)
        val height = TestPngDecoder.decode(heightFile, stride = 1)
        val gray = ByteArray(height.argb.size) { index -> (height.argb[index] and 0xFF).toByte() }

        return EarthSkin.decode(
            albedoArgb = albedo.argb,
            albedoWidth = albedo.width,
            albedoHeight = albedo.height,
            heightGray = gray,
            heightWidth = height.width,
            heightHeight = height.height,
        )
    }

    @Test
    fun 资产存在且尺寸符合约定() {
        val skin = this.skin
        assertEquals("反照率 mip 级数", EarthSkin.MIP_LEVEL_COUNT, skin.levelCount)
        assertEquals("高程图宽", 2048, skin.heightWidth)
        assertEquals("高程图高", 1024, skin.heightHeight)
    }

    /**
     * 高程定点断言：珠峰 / 马里亚纳 / 撒哈拉 / 太平洋。
     *
     * 这四条一起成立，才能排除"南北颠倒""东西镜像""量程错位"三类整盘错误 ——
     * 只测一条时，另外两类仍可能通过（例如南北颠倒后珠峰落在海里，但那一条恰好被跳过）。
     */
    @Test
    fun 高程定点_珠峰与海沟与沙漠与深海() {
        val skin = this.skin
        val everest = skin.elevationMetersAt(direction(27.99, 86.93))
        val mariana = skin.elevationMetersAt(direction(11.35, 142.2))
        val sahara = skin.elevationMetersAt(direction(23.0, 10.0))
        val pacific = skin.elevationMetersAt(direction(0.0, -160.0))

        assertTrue("珠峰应在 4 000 m 以上，实际 $everest m", everest > 4_000.0f)
        assertTrue("马里亚纳应在 −5 000 m 以下，实际 $mariana m", mariana < -5_000.0f)
        assertTrue("撒哈拉应是陆地低高原，实际 $sahara m", sahara > 100.0f && sahara < 1_500.0f)
        assertTrue("太平洋应是深海，实际 $pacific m", pacific < -1_000.0f)
    }

    /** 反照率的定点断言：撒哈拉偏暖（R > B），南大洋偏蓝（B > R）。 */
    @Test
    fun 反照率定点_沙漠与海水() {
        val skin = this.skin
        val sahara = skin.albedoSrgbAt(direction(23.0, 10.0))
        val ocean = skin.albedoSrgbAt(direction(-55.0, 0.0))
        val saharaRed = (sahara shr 16) and 0xFF
        val saharaBlue = sahara and 0xFF
        val oceanRed = (ocean shr 16) and 0xFF
        val oceanBlue = ocean and 0xFF
        assertTrue("撒哈拉应偏暖：R=$saharaRed B=$saharaBlue", saharaRed > saharaBlue)
        assertTrue("南大洋应偏蓝：R=$oceanRed B=$oceanBlue", oceanBlue > oceanRed)
    }

    /** 海陆判据：珠峰不是海、马里亚纳是海。 */
    @Test
    fun 海陆判据随高程() {
        val skin = this.skin
        val everest = skin.sample(direction(27.99, 86.93), footprintRad = 0.01)
        val mariana = skin.sample(direction(11.35, 142.2), footprintRad = 0.01)
        assertTrue("珠峰不该判成海", !everest.isOcean)
        assertTrue("马里亚纳该判成海", mariana.isOcean)
    }

    /**
     * 足迹越大，取用的 mip 越粗（单调不降），且最细一级在极小足迹下被选中。
     *
     * 这条是"逐帧按距离精细化"的基础：颜色随时足迹连续变化，
     * 而不是按某个距离阈值换一套画法。
     */
    @Test
    fun 足迹决定mip级且单调() {
        val skin = this.skin
        assertEquals("零足迹应取最细一级", 0, skin.levelForFootprintRad(0.0))
        val footprints = doubleArrayOf(0.0005, 0.002, 0.01, 0.04, 0.1, 0.4)
        val levels = footprints.map { skin.levelForFootprintRad(it) }
        for (index in 1 until levels.size) {
            assertTrue(
                "足迹增大时 mip 级不许变细：$footprints -> $levels",
                levels[index] >= levels[index - 1],
            )
        }
        assertEquals("4.3° 的代理顶点应落到最粗一级", skin.levelCount - 1, levels.last())
    }

    /**
     * 同一方向、细足迹与粗足迹的颜色差必须很小（< 0.12 线性）。
     *
     * 为什么允许 0.12：粗一级是盒式平均，海岸线两侧（海 / 陆）本身就是突变，
     * 平均后必然与细一级不同。取 0.12 是为了拦"整盘错位"这类量级的差异，
     * 而不是要求两者逐像素相等。
     */
    @Test
    fun 不同mip级在同方向上的色差受控() {
        val skin = this.skin
        val probes =
            listOf(
                direction(23.0, 10.0), // 撒哈拉（纯陆地）
                direction(0.0, -160.0), // 太平洋（纯海洋）
                direction(-25.0, 135.0), // 澳洲内陆
            )
        for (probe in probes) {
            val fine = skin.sample(probe, footprintRad = 0.0005)
            val coarse = skin.sample(probe, footprintRad = 0.4)
            val delta =
                kotlin.math.abs(fine.redLinear - coarse.redLinear) +
                    kotlin.math.abs(fine.greenLinear - coarse.greenLinear) +
                    kotlin.math.abs(fine.blueLinear - coarse.blueLinear)
            assertTrue("${probe.describe()} 的细/粗色差过大：$delta", delta < 0.36)
        }
    }

    /**
     * 经纬度 → 方向：与测试里独立写的一份实现逐分量相等。
     *
     * 两条独立实现互相对照，才能排除"约定写反"（+Z 当本初子午线 / 经度向东）这类错误 ——
     * 只测一条时，正反两种符号写法都能自洽。这条锁保护 `land` 调试落点。
     */
    @Test
    fun 经纬度方向与独立实现一致() {
        val probes =
            listOf(
                23.0 to 10.0, // 撒哈拉
                27.99 to 86.93, // 珠峰
                0.0 to -160.0, // 太平洋
                -33.9 to 151.2, // 悉尼（南半球 + 东经）
                -54.8 to -68.3, // 火地岛（南半球 + 西经）
                89.0 to 0.0, // 近北极（cos 纬度 → 0，除零风险）
            )
        for ((latitude, longitude) in probes) {
            val produced = EarthSkin.directionOfLatitudeLongitudeDeg(latitude, longitude)
            val expected = direction(latitude, longitude)
            assertEquals("X（$latitude,$longitude）", expected.x, produced.x, 1e-12)
            assertEquals("Y（$latitude,$longitude）", expected.y, produced.y, 1e-12)
            assertEquals("Z（$latitude,$longitude）", expected.z, produced.z, 1e-12)
            assertEquals("必须是单位向量（$latitude,$longitude）", 1.0, produced.length(), 1e-12)
        }
    }

    /**
     * 调试落点（[com.spacetraveler.debug.DEBUG_LAND_LATITUDE_DEG] 等）必须落在**陆地上**。
     *
     * 这条锁的由来：默认落点曾是局部 `−Z`，实际是 0°N 180°E 的太平洋深海盆地，
     * 落地后画面一片深蓝，真实反照率途径看起来像"没生效"。改成陆地站点后
     * 同一段代码立刻能看出沙色 —— 判据不是"看起来对"，而是"高程 > 0"。
     */
    @Test
    fun 调试落点是陆地() {
        val landingDirection =
            EarthSkin.directionOfLatitudeLongitudeDeg(
                com.spacetraveler.debug.DEBUG_LAND_LATITUDE_DEG,
                com.spacetraveler.debug.DEBUG_LAND_LONGITUDE_DEG,
            )
        val elevation = skin.elevationMetersAt(landingDirection)
        assertTrue("调试落点应在陆地（高程 > 0），实际 $elevation m", elevation > 0.0f)
    }

    /** sRGB → 线性：0 / 中灰 / 白三点。 */
    @Test
    fun srgb转线性() {
        assertEquals(0.0f, EarthSkin.srgbByteToLinear(0), 1e-6f)
        assertEquals(1.0f, EarthSkin.srgbByteToLinear(255), 1e-4f)
        // 中灰 128 的线性值约 0.2159（若错用平方会得到 0.2519）
        assertEquals(0.2159f, EarthSkin.srgbByteToLinear(128), 1e-3f)
    }

    /**
     * 海面高光只在太阳照到的洋面上出现，且随角度单调衰减。
     *
     * 三条：
     * 1. 正对反射方向 → 最亮；
     * 2. 背光面（`n·l < 0`）→ 0；
     * 3. 半程向量为零向量（太阳与视线相反）→ 不除零、返回 0。
     */
    @Test
    fun 海面高光方向性() {
        val normal = DoubleVec3(0.0, 0.0, 1.0)
        val sun = DoubleVec3(0.0, 0.0, 1.0)
        // 正对反射方向：视线 = 太阳方向 ⇒ 半程向量 = 法线
        val head = OceanGlint.intensity(normal, sun, DoubleVec3(0.0, 0.0, 1.0))
        // 视线偏离 30°：半程向量偏离法线 15°，高光应明显变暗
        val tiltedView = DoubleVec3(kotlin.math.sin(Math.toRadians(30.0)), 0.0, kotlin.math.cos(Math.toRadians(30.0)))
        val tilted = OceanGlint.intensity(normal, sun, tiltedView)
        // 背光：视线与太阳相反 ⇒ 半程向量为零向量，不能除零
        val backlit = OceanGlint.intensity(normal, sun, DoubleVec3(0.0, 0.0, -1.0))
        assertTrue("正视反射方向应有高光：$head", head > 0.5)
        assertTrue("偏离 30° 后应变暗：head=$head tilted=$tilted", tilted < head)
        assertEquals("太阳与视线相反时不应有高光", 0.0, backlit, 1e-9)
    }

    /**
     * 零分配线性采样与 [EarthSkin.sample] **逐通道同值**，且随足迹换级。
     *
     * 两条路径共用同一段双线性 + 同一张 sRGB 查表，所以必须完全相等；
     * 一旦有人给标量版单独写一套混合逻辑（例如在线性空间插值），这里立刻失败。
     * 这条断言就是 `TerrainRelief.albedoInto` 能安心的前提。
     */
    @Test
    fun 线性反照率采样与样本一致且随足迹换级() {
        val skin = this.skin
        val probes =
            listOf(
                direction(23.0, 10.0), // 撒哈拉：亮暖色，量化误差最明显
                direction(0.0, -160.0), // 太平洋：暗蓝，暗部最容易差一档
                direction(-25.0, 135.0), // 澳洲内陆
            )
        val outline = MutableLinearRgb()
        for (probe in probes) {
            for (footprintRad in doubleArrayOf(0.0005, 0.01, 0.4)) {
                skin.albedoLinearInto(probe.x, probe.y, probe.z, footprintRad, outline)
                val sample = skin.sample(probe, footprintRad)
                assertEquals("R 不一致（足迹 $footprintRad）", sample.redLinear, outline.red, 1e-6f)
                assertEquals("G 不一致（足迹 $footprintRad）", sample.greenLinear, outline.green, 1e-6f)
                assertEquals("B 不一致（足迹 $footprintRad）", sample.blueLinear, outline.blue, 1e-6f)
            }
        }
        // 同一方向、极大与极小足迹：颜色必须不同（证明标量版也在选 mip，而不是永远第 0 级）
        val probe = direction(23.0, 10.0)
        skin.albedoLinearInto(probe.x, probe.y, probe.z, 0.0005, outline)
        val fine = outline.red + outline.green + outline.blue
        skin.albedoLinearInto(probe.x, probe.y, probe.z, 0.4, outline)
        val coarse = outline.red + outline.green + outline.blue
        assertTrue("粗足迹必须选到不同的 mip 级：fine=$fine coarse=$coarse", fine != coarse)
    }
}
