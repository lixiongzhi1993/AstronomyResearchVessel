package com.spacetraveler.surface.cloud

import com.spacetraveler.math.LinearRgb
import com.spacetraveler.porthole.CLOUD_DOME_SPEC
import com.spacetraveler.porthole.CLOUD_PORT_COUNT
import com.spacetraveler.porthole.SKY_PORT_COUNT
import com.spacetraveler.porthole.SURFACE_SKY_SPEC
import com.spacetraveler.surface.AtmosphereSky
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **合成天空入口**（`surfaceSky`）的三方一致性锁：GLSL ↔ Kotlin 常量 ↔ `.usda` 端口。
 *
 * ## 为什么需要这一条
 *
 * 合成天空把"大气渐变 + 体积云"放进同一个片元（`out = 天空 × 透射率 + 散射`），
 * 于是有三处必须逐项对齐，而**任何一处不对都不会报错**：
 *
 * | 对不齐 | 画面表现 |
 * | --- | --- |
 * | 渐变带宽（GLSL `SS_HORIZON_BAND_RAD` vs Kotlin `HORIZON_BAND_DEG`） | 地平线上一条色带，看不出是谁画的（2026-11-28 起两者都是 45°：抬头即深蓝） |
 * | 端口数与形参数 | 第 11 个参数写进第 10 个端口（静默错位，整片天空偏色） |
 * | 天顶色公式 | 天顶与顶点色穹顶不同色，切换实现时天空"换脸" |
 *
 * ## 读文件的方式
 *
 * 与 [CloudDomeShaderParityTest] 同一条约定：Gradle 单测工作目录是 `app/`，
 * 着色器 / 场景在兄弟模块里，路径以 `../editor-asset/...` 开头；文件缺失直接失败。
 */
class SurfaceSkyShaderParityTest {

    /** 着色器源文件（合成天空入口与云入口同一个文件） */
    private val shader = File("../editor-asset/src/main/res3d/probe/Sources/Assets/cloudDome.glsl")

    /** 场景文件（端口默认值 / 函数名 / 源文件引用） */
    private val scene = File("../editor-asset/src/main/res3d/probe/Sources/Scenes/SurfaceSkyScene.usda")

    private fun shaderText(): String {
        assertTrue("着色器文件必须存在：${shader.absolutePath}", shader.isFile)
        return shader.readText()
    }

    private fun sceneText(): String {
        assertTrue("场景文件必须存在：${scene.absolutePath}", scene.isFile)
        return scene.readText()
    }

    @Test
    fun `地平线亮带宽度必须与AtmosphereSky同值`() {
        val match =
            Regex("""const\s+float\s+SS_HORIZON_BAND_RAD\s*=\s*([-0-9.eE+]+)\s*;""")
                .find(shaderText())
        assertNotNull("cloudDome.glsl 里找不到 SS_HORIZON_BAND_RAD（合成天空的渐变带宽）", match)
        val shaderRad = match!!.groupValues[1].toDouble()
        val expectedRad = Math.toRadians(AtmosphereSky.HORIZON_BAND_DEG)
        assertEquals(
            "渐变带宽必须与 AtmosphereSky.HORIZON_BAND_DEG（${AtmosphereSky.HORIZON_BAND_DEG}°）同值；" +
                "不一致时地平线上会出现一条色带，且两条天空实现切换时明显换脸",
            expectedRad,
            shaderRad,
            1e-6,
        )
    }

    @Test
    fun `合成天空的端口数与Kotlin常量一致且场景全部有值`() {
        val text = sceneText()
        // 1) functionName / sourceFile 必须指向本文件里的 surfaceSky 入口
        assertTrue(
            "场景必须调用 surfaceSky 入口（不是 cloudDome），实际：${text.lineSequence().firstOrNull { "functionName" in it }}",
            Regex("""inputs:functionName\s*=\s*"surfaceSky"""").containsMatchIn(text),
        )
        assertTrue(
            "场景必须引用 ../Assets/cloudDome.glsl（两个入口同一个源文件）",
            Regex("""inputs:sourceFile\s*=\s*@\.\./Assets/cloudDome\.glsl@""").containsMatchIn(text),
        )
        // 2) 端口数：Default_1..Default_N 各有一个默认值，缺一个整份材质会静默变空壳
        for (index in 1..SKY_PORT_COUNT) {
            assertTrue(
                "场景缺 inputs:Default_$index 的默认值（留空会让材质静默退化成空壳，pack 仍退出码 0）",
                Regex("""inputs:Default_$index\s*=\s*\(""").containsMatchIn(text) ||
                    Regex("""(float|float3)\s+inputs:Default_$index\s*=""").containsMatchIn(text),
            )
        }
        assertTrue(
            "场景不应出现第 ${SKY_PORT_COUNT + 1} 个端口（Kotlin 侧只写 $SKY_PORT_COUNT 个）",
            !Regex("""inputs:Default_${SKY_PORT_COUNT + 1}\s*=""").containsMatchIn(text),
        )
        // 3) 输出端口名与 Kotlin 侧读取的一致
        assertTrue(
            "节点图输出端口应为 outputs:Default_${SKY_PORT_COUNT + 1}",
            Regex("""color3f\s+outputs:Default_${SKY_PORT_COUNT + 1}""").containsMatchIn(text),
        )
        assertEquals("云端口表长度", CLOUD_PORT_COUNT, CLOUD_DOME_SPEC.portNames.size)
        assertEquals("天空端口表 = 云端口 + 渐变两端", CLOUD_PORT_COUNT + 2, SKY_PORT_COUNT)
        assertEquals("天空穹顶端口表长度", SKY_PORT_COUNT, SURFACE_SKY_SPEC.portNames.size)
    }

    @Test
    fun `天顶色等于地平线色乘逐通道份额`() {
        val cloud =
            CloudDomeParams.of(
                sunDirectionEnu = com.spacetraveler.math.Vec3(0f, 0f, 1f),
                daylight = 1f,
                starRed = 1f,
                starGreen = 1f,
                starBlue = 1f,
                skyColor = LinearRgb(0.6f, 0.71f, 0.88f),
                eyeEnuEastM = 0f,
                eyeEnuNorthM = 0f,
                eyeAltitudeM = 5.0,
                planetRadiusM = 6_371_000.0,
                coverage = 0.3,
                timeSec = 0.0,
                seed = 7L,
            )
        val horizon = LinearRgb(0.6f, 0.71f, 0.88f)
        val shares = LinearRgb(0.2f, 0.6f, 0.9f)
        val params = SurfaceSkyDomeParams.of(cloud, horizon, shares)
        assertEquals(horizon.red * shares.red, params.zenithSky.red, 1e-6f)
        assertEquals(horizon.green * shares.green, params.zenithSky.green, 1e-6f)
        assertEquals(horizon.blue * shares.blue, params.zenithSky.blue, 1e-6f)
        assertTrue("天顶必须比地平线更蓝", params.zenithSky.blue > params.zenithSky.red)
    }

    @Test
    fun `越界的天空色与份额必须被夹住`() {
        val cloud =
            CloudDomeParams.of(
                sunDirectionEnu = com.spacetraveler.math.Vec3(0f, 0f, 1f),
                daylight = 1f,
                starRed = 1f,
                starGreen = 1f,
                starBlue = 1f,
                skyColor = LinearRgb(0.5f, 0.5f, 0.5f),
                eyeEnuEastM = 0f,
                eyeEnuNorthM = 0f,
                eyeAltitudeM = 5.0,
                planetRadiusM = 6_371_000.0,
                coverage = 0.3,
                timeSec = 0.0,
                seed = 7L,
            )
        // 加法混合下超 1 的输出会被平台夹成纯白，所以纯函数这一层就先夹住
        val params =
            SurfaceSkyDomeParams.of(
                cloud = cloud,
                horizonSky = LinearRgb(1.4f, -0.2f, 0.5f),
                zenithShares = LinearRgb(2f, 1f, 0.5f),
            )
        assertEquals(1f, params.horizonSky.red, 0f)
        assertEquals(0f, params.horizonSky.green, 0f)
        assertEquals(0.25f, params.zenithSky.blue, 1e-6f)
        assertTrue("夹住之后天顶色不得超过 1", params.zenithSky.red <= 1f)
    }
}
