package com.spacetraveler.surface

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.planet.SurfaceClimate
import com.spacetraveler.math.LinearRgb
import com.spacetraveler.math.SkyToBodyFrame
import com.spacetraveler.skin.EarthSkin
import com.spacetraveler.skin.TestPngDecoder
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 锁住「T1 球面代理**真的在读真实地球皮肤**」这条接线。
 *
 * ## 为什么需要它（而不是靠模拟器截图）
 *
 * 模拟器上证明"皮肤进了画面"要靠 A/B，实测发现**做不到受控**：
 * `turn` 是相对旋转、又是绕船体局部轴转的，两次启动的初始姿态不同会让同一串指令
 * 得到不同构图（本会话实测：ON / OFF 两版跑同一串 `nav face window` + `turn 166 0`，
 * 窗内一个填满行星、一个是深空黑）。构图的差异会把"皮肤有没有生效"淹没掉。
 *
 * 而这条接线本身是**纯函数**：给定方向、太阳方向、皮肤，顶点色唯一确定。
 * 所以把它锁在 JVM 里 —— 只要有人把 `SphereProxy.vertexColorAt` 的 `earthSkin` 分支
 * 摘掉、或把 `EarthSkinSuitability` 放行到别的行星，这里就会红。
 *
 * ## 判据为什么选"撒哈拉偏暖 / 太平洋偏蓝"
 *
 * 这两点在反照率图上相隔半个地球、色相相反，是真实地理特有的组合。
 * 程序化色板在同一方向上给的是**种子噪声**，两条断言不会同时成立 ——
 * 所以它同时证明了"读的是真实数据"和"不是旧的程序化色板"。
 */
class SphereProxyEarthSkinTest {

    /** 反照率资产（与 `EarthSkinLoader.ALBEDO_ASSET` 同一份文件）。 */
    private val albedoFile = File("src/main/assets/earth/albedo_4096.png")

    /** 高程资产（与 `EarthSkinLoader.HEIGHT_ASSET` 同一份文件）。 */
    private val heightFile = File("src/main/assets/earth/height_2048.png")

    /** 地球尺度（大气 + 温带：与 `PlanetLanding.bodyScaleOf` 给地球的取值同类）。 */
    private val body: BodyScale =
        BodyScale.fromRadiusEarth(
            radiusEarth = 1.0,
            gravityG = 1.0,
            hasAtmosphere = true,
            seed = 7L,
            climate = SurfaceClimate.TEMPERATE,
        )

    /** 按 `EarthSkinLoader` 的同一尺寸（2048 宽）解码一次，各用例共用。 */
    private val skin: EarthSkin by lazy {
        assertTrue("反照率资产必须存在：${albedoFile.absolutePath}", albedoFile.isFile)
        assertTrue("高程资产必须存在：${heightFile.absolutePath}", heightFile.isFile)
        val albedo = TestPngDecoder.decode(albedoFile, 2)
        val height = TestPngDecoder.decode(heightFile, stride = 1)
        EarthSkin.decode(
            albedoArgb = albedo.argb,
            albedoWidth = albedo.width,
            albedoHeight = albedo.height,
            heightGray = ByteArray(height.argb.size) { (height.argb[it] and 0xFF).toByte() },
            heightWidth = height.width,
            heightHeight = height.height,
        )
    }

    /** 经纬度 → 天体固定系单位方向（+Y 极轴、+Z 本初子午线，与 `SurfaceGeo` 同约定）。 */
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

    /**
     * 太阳位于该点正上方时的顶点色（不算云、不算高光）。
     *
     * @param withSkin `true` = 真实皮肤；`false` = 程序化色板（旧行为）
     */
    private fun vertexColor(latitudeDeg: Double, longitudeDeg: Double, withSkin: Boolean): LinearRgb {
        val point = direction(latitudeDeg, longitudeDeg)
        return SphereProxy.vertexColorAt(
            field = TerrainHeightField.forBody(body),
            body = body,
            sunDirection = point,
            direction = point,
            cloudSampler = null,
            earthSkin = if (withSkin) skin else null,
            viewDirection = DoubleVec3.ZERO,
        )
    }

    /** 撒哈拉：真实数据下是暖色沙漠（R > B）。 */
    @Test
    fun 撒哈拉顶点色偏暖() {
        val color = vertexColor(23.0, 10.0, withSkin = true)
        assertTrue("撒哈拉应偏暖：r=${color.red} b=${color.blue}", color.red > color.blue)
    }

    /** 太平洋：真实数据下是蓝色洋面（B > R）。 */
    @Test
    fun 太平洋顶点色偏蓝() {
        val color = vertexColor(0.0, -160.0, withSkin = true)
        assertTrue("太平洋应偏蓝：r=${color.red} b=${color.blue}", color.blue > color.red)
    }

    /**
     * 同一方向上，真实皮肤与程序化色板**必须给出不同的颜色**。
     *
     * 阈值 0.02 很小，只要是为了拦住"参数传了但没用"（两边都走同一条分支）的情形；
     * 取这么小是因为海岸 / 云量等因素不该让这条锁变得脆弱。
     */
    /**
     * 同一方向上，真实皮肤与程序化色板**必须给出不同的颜色**。
     *
     * 阈值 0.02 很小，只要是为了拦住"参数传了但没用"（两边都走同一条分支）的情形；
     * 取这么小是因为海岸 / 云量等因素不该让这条锁变得脆弱。
     */
    @Test
    fun 真实皮肤与程序化色板不同() {
        val probes = listOf(23.0 to 10.0, 0.0 to -160.0, -25.0 to 135.0)
        for ((latitude, longitude) in probes) {
            val withSkin = vertexColor(latitude, longitude, withSkin = true)
            val procedural = vertexColor(latitude, longitude, withSkin = false)
            val delta =
                kotlin.math.abs(withSkin.red - procedural.red) +
                    kotlin.math.abs(withSkin.green - procedural.green) +
                    kotlin.math.abs(withSkin.blue - procedural.blue)
            assertTrue(
                "($latitude,$longitude) 的真实皮肤与程序化色板应不同，实际差 $delta",
                delta > 0.02f,
            )
        }
    }

    /**
     * 天球系的观察方向**必须先换到天体固定系**再采皮肤（BUG-0149 根因 C）。
     *
     * ## 为什么这是必测项
     *
     * 圆面（T0）与球面代理（T1）拿到的 `direction` 是**天球系**的眼 → 球心方向，
     * 而 `EarthSkin` 只认天体固定系。到站船头取 `(0,0,-1)` 时两者差 `(−x, y, −z)` ——
     * 经度整整 180°：船停在撒哈拉上空，窗外那颗球画的却是太平洋中部。
     * 2026-11-20 模拟器实测（`land 50000000 2 23 10`）：
     * `surface where` 读 23°N / 10°E，圆面中心却烘成 23°N / 170°W。
     *
     * 视觉上"还是一颗蓝绿球"，只有把"该暖还是该蓝"断言出来才拦得住。
     */
    @Test
    fun 天球系方向经映射后落在撒哈拉() {
        val frame = SkyToBodyFrame(DoubleVec3(0.0, 0.0, -1.0))
        val sahara = direction(23.0, 10.0)
        // 天体固定系的 outward 在天球系里指向哪（两者的关系只由到站船头决定）
        val skyDirection = frame.toSky(sahara)
        val field = TerrainHeightField.forBody(body)
        // 参考值：直接把天体固定系方向喂进去（等于"完全不换系"的正确结果）
        val reference =
            SphereProxy.vertexColorAt(
                field = field,
                body = body,
                sunDirection = sahara,
                direction = sahara,
                cloudSampler = null,
                earthSkin = skin,
                viewDirection = DoubleVec3.ZERO,
            )
        // 被测：喂天球系方向 + 映射（生产路径）
        val mapped =
            SphereProxy.vertexColorAt(
                field = field,
                body = body,
                sunDirection = skyDirection,
                direction = skyDirection,
                cloudSampler = null,
                earthSkin = skin,
                viewDirection = DoubleVec3.ZERO,
                skinFrame = frame,
            )
        assertEquals("映射后的颜色 r", reference.red.toDouble(), mapped.red.toDouble(), 1e-6)
        assertEquals("映射后的颜色 g", reference.green.toDouble(), mapped.green.toDouble(), 1e-6)
        assertEquals("映射后的颜色 b", reference.blue.toDouble(), mapped.blue.toDouble(), 1e-6)
        assertTrue("撒哈拉应偏暖：r=${mapped.red} b=${mapped.blue}", mapped.red > mapped.blue)

        // 反面：不加映射（旧行为）会采到对跖点（太平洋）—— 这就是 180° 经度错的症状
        val unmapped =
            SphereProxy.vertexColorAt(
                field = field,
                body = body,
                sunDirection = skyDirection,
                direction = skyDirection,
                cloudSampler = null,
                earthSkin = skin,
                viewDirection = DoubleVec3.ZERO,
            )
        assertTrue("不换系时应采到蓝洋面：r=${unmapped.red} b=${unmapped.blue}", unmapped.blue > unmapped.red)
    }
}
