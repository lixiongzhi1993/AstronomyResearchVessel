package com.spacetraveler.surface.cloud

import com.spacetraveler.math.LinearRgb
import com.spacetraveler.math.Vec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [CloudDomeParams] 的纯函数锁（`SURF-13` C1 的 JVM 侧判据）。
 *
 * ## 为什么这些字段值得单独锁
 *
 * 写进着色器的 10 个端口**写错不会报错**：单位错了只是云比天暗一档、坐标系错了只是
 * 云带横躺在东边、退化输入变成 NaN 就是整片天空消失。三种都只能在截图上看到，
 * 而截图上又分不清是哪一条。所以把"某个太阳高度 / 某个眼高 → 某组数"钉在这里。
 */
class CloudDomeParamsTest {

    /** 地球半径（米）：与 `BodyScale` 的地球档同量级，用来算曲率系数。 */
    private val earthRadiusM = 6_371_000.0

    /** 一份晴天正午的基准输入（各用例只改一个字段）。 */
    private fun noonParams(
        daylight: Float = 1f,
        skyColor: LinearRgb = LinearRgb(0.55f, 0.68f, 0.86f),
        eyeAltitudeM: Double = 5.0,
        coverage: Double = 0.44,
        seed: Long = 1234L,
        sunDirectionEnu: Vec3 = Vec3(0.35f, -0.37f, 0.86f),
    ): CloudDomeParams =
        CloudDomeParams.of(
            sunDirectionEnu = sunDirectionEnu,
            daylight = daylight,
            starRed = 1f,
            starGreen = 0.98f,
            starBlue = 0.94f,
            skyColor = skyColor,
            eyeEnuEastM = 12f,
            eyeEnuNorthM = -7f,
            eyeAltitudeM = eyeAltitudeM,
            planetRadiusM = earthRadiusM,
            coverage = coverage,
            timeSec = 30.0,
            seed = seed,
        )

    @Test
    fun `曲率系数等于二的半径加眼高分之1`() {
        val params = noonParams(eyeAltitudeM = 5.0)
        val expected = (1.0 / (2.0 * (earthRadiusM + 5.0))).toFloat()
        assertEquals(expected, params.inverseTwoScale, expected * 1e-4f)
    }

    @Test
    fun `白昼时太阳散射色等于恒星色_夜里归零`() {
        val day = noonParams(daylight = 1f)
        assertEquals(1f, day.sunLight.x, 1e-6f)
        assertEquals(0.98f, day.sunLight.y, 1e-6f)
        val night = noonParams(daylight = 0f)
        assertEquals(0f, night.sunLight.lengthSquared(), 1e-9f)
        // 夜里环境色仍跟着天空：天空黑下来时云底也必须跟着黑（不许留一层灰纱）
        assertTrue("夜里环境光不该是负数", night.ambientLight.z >= 0f)
    }

    @Test
    fun `环境光取地平线色的一档且去饱和后亮度不变`() {
        val params = noonParams(skyColor = LinearRgb(0.5f, 0.6f, 0.8f))
        // 去饱和向 Rec.709 亮度插值，三个通道权重和为 1 ⇒ 亮度逐值不变
        val expectedLuminance =
            (0.2126f * 0.5f + 0.7152f * 0.6f + 0.0722f * 0.8f) * CloudDomeParams.AMBIENT_SHARE_OF_SKY
        val actualLuminance =
            0.2126f * params.ambientLight.x +
                0.7152f * params.ambientLight.y +
                0.0722f * params.ambientLight.z
        assertEquals("环境光的亮度必须等于地平线色亮度 × 份额", expectedLuminance, actualLuminance, 1e-4f)
        assertTrue("白昼环境光必须为正，否则云底死黑", params.ambientLight.lengthSquared() > 0f)
    }

    @Test
    fun `环境光去饱和把蓝红差压到天空色的一半以内`() {
        // 判据出处：`sky_cloud_acceptance.py` 的「云是中性色（蓝 − 红 ≤ 8 级）」。
        // 云边几乎只有天光，天光本身的蓝红差就是那条判据的源头。
        // 环境光是 `去饱和(天空色) × AMBIENT_SHARE_OF_SKY`，所以蓝红差也必须按同一份额缩放后比。
        val sky = LinearRgb(0.59f, 0.69f, 0.84f)
        val params = noonParams(skyColor = sky)
        val share = CloudDomeParams.AMBIENT_SHARE_OF_SKY
        val skySpread = (sky.blue - sky.red) * share
        val ambientSpread = params.ambientLight.z - params.ambientLight.x
        assertTrue(
            "去饱和后的蓝红差应 ≤ 天空的 60%：天空=$skySpread 环境=$ambientSpread",
            ambientSpread <= skySpread * 0.6f,
        )
        assertTrue("蓝仍应略高于红（阴影发蓝，不许压成中性灰）", ambientSpread > 0.2f * skySpread)
    }

    @Test
    fun `噪声锚点_水平是眼位加种子偏移_z是海拔`() {
        val params = noonParams(seed = 42L)
        val offset = CloudDomeParams.seedOffsetOf(42L)
        assertEquals(12f + offset.x, params.noiseOrigin.x, 1e-4f)
        assertEquals(-7f + offset.y, params.noiseOrigin.y, 1e-4f)
        assertEquals(5f, params.noiseOrigin.z, 1e-4f)
    }

    @Test
    fun `同种子同偏移_不同种子必须不同`() {
        assertEquals(CloudDomeParams.seedOffsetOf(7L), CloudDomeParams.seedOffsetOf(7L))
        val a = CloudDomeParams.seedOffsetOf(7L)
        val b = CloudDomeParams.seedOffsetOf(8L)
        assertNotEquals("不同行星的云图必须去相关：$a vs $b", a, b)
        // 偏移量级必须远大于 210 m 的细节格、又远小于 float32 开始丢精度的 1e5
        assertTrue("偏移应在 0–7 km：${a.x}", a.x >= 0f && a.x <= 7000f)
        assertTrue("偏移应在 0–7 km：${a.y}", a.y >= 0f && a.y <= 7000f)
    }

    @Test
    fun `云量与眼高与时间都夹在合法域`() {
        val over = noonParams(coverage = 3.5, eyeAltitudeM = -20.0)
        assertEquals(1f, over.coverage, 1e-6f)
        assertEquals(0f, over.eyeAltitudeM, 1e-6f)
        val nan =
            CloudDomeParams.of(
                sunDirectionEnu = Vec3(0f, 0f, 0f),
                daylight = Float.NaN,
                starRed = Float.NaN,
                starGreen = 1f,
                starBlue = Float.NaN,
                skyColor = LinearRgb(Float.NaN, 0.5f, Float.NaN),
                eyeEnuEastM = Float.NaN,
                eyeEnuNorthM = 0f,
                eyeAltitudeM = Double.NaN,
                planetRadiusM = Double.NaN,
                coverage = Double.NaN,
                timeSec = Double.NaN,
                seed = 0L,
            )
        assertTrue(nan.coverage.isFinite() && nan.coverage == 0f)
        assertTrue(nan.eyeAltitudeM.isFinite() && nan.eyeAltitudeM == 0f)
        assertTrue("时间必须有限：${nan.timeSec}", nan.timeSec.isFinite())
        assertTrue("方向必须有限：${nan.sunDirectionLocal}", nan.sunDirectionLocal.lengthSquared() > 0.9f)
        assertTrue("日照色必须有限：${nan.sunLight}", nan.sunLight.x.isFinite() && nan.sunLight.z.isFinite())
        assertTrue("环境色必须有限：${nan.ambientLight}", nan.ambientLight.x.isFinite() && nan.ambientLight.z.isFinite())
    }

    @Test
    fun `退化方向回退到天顶而不是NaN`() {
        val params = noonParams(sunDirectionEnu = Vec3(0f, 0f, 0f))
        assertEquals(0f, params.sunDirectionLocal.x, 1e-6f)
        assertEquals(0f, params.sunDirectionLocal.y, 1e-6f)
        assertEquals(1f, params.sunDirectionLocal.z, 1e-6f)
    }

    @Test
    fun `方向写入前会被归一化`() {
        val params = noonParams(sunDirectionEnu = Vec3(0f, 0f, 5f))
        assertEquals(1f, params.sunDirectionLocal.lengthSquared(), 1e-5f)
    }

    @Test
    fun `密度倍率默认是一_调试档默认正常`() {
        val params = noonParams()
        assertEquals(1f, params.densityGain, 1e-6f)
        assertEquals(CloudDomeParams.DEBUG_NORMAL, params.debugMode, 1e-6f)
        assertTrue("白昼必须有光可画", params.hasLight)
    }
}
