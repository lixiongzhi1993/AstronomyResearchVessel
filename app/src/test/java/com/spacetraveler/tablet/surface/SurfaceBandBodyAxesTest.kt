package com.spacetraveler.tablet.surface

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.Vec3
import com.spacetraveler.surface.ProceduralTerrainRelief
import com.spacetraveler.surface.gpu.PlanetSurfaceShaderRequest
import com.spacetraveler.universe.SkyBody
import com.spacetraveler.universe.SkyBodyKind
import com.spacetraveler.universe.SolarSystem
import com.spacetraveler.tablet.SurfaceBandGeometry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * **天体固定系三轴**必须与 `sunDirectionBody` 同源的锁（BUG-0167 根因 E）。
 *
 * ## 为什么要有这条锁（2026-11-27 晚，V2b）
 *
 * `SurfaceBandAssembly.painter` / `shaderRequest` 曾经只用默认值
 * （`toBodyX/Y/Z` = 单位阵）造 T2 窗面，而 `sunDirectionBody` 是
 * `bodyFrameOf(到站船头).toBody(...)` 换进**天体固定系**的。两边差一个 180° 偏航，
 * 于是 `planetSurfaceLite.glsl` 里的
 *
 * ```glsl
 * camBody   = -vec3(dot(centerStage, toBodyX), dot(centerStage, toBodyY), dot(centerStage, toBodyZ));
 * anchorDir = normalize(camBody);
 * day       = smoothstep(PS_CLOUD_DAY_LOW, PS_CLOUD_DAY_FULL, dot(anchorDir, sunDirBody));
 * if (day <= 0.0) { return base; }   // ← 天空射线的云在这里被整片丢掉
 * ```
 *
 * 把正午读成夜面：模拟器实测 `vertex 光向·视线 = 1.00`（太阳在天顶）时，
 * `debug 35` 读到 `dot(anchorDir, sunDirBody) = −0.885`，天空像素的云贡献恒为 0。
 *
 * 锁的形态：**太阳在天顶时，着色器里那个点乘必须为正**。
 * 只要有人把三轴改回单位阵（或换了基却不同步太阳方向），这条立刻红。
 */
class SurfaceBandBodyAxesTest {

    /** 被测对象。`reliefOf` 走程序化地貌（纯 JVM，不读贴图）；本用例只读三轴与太阳方向。 */
    private val bands =
        SurfaceBandAssembly(reliefOf = { _, body -> ProceduralTerrainRelief(body.seed) })

    /** 地球（真实数据来源，`PlanetLanding.profileOf` / `bodyScaleOf` 都是纯函数）。 */
    private val earth = SolarSystem.SYSTEM.planets.first { it.name == "地球" }

    /** 眼 → 天心方向（天球系）：取 `+Z`，于是当地天顶（外法线）= `−Z`。 */
    private val eyeToCenter = DoubleVec3(0.0, 0.0, 1.0)

    /** 当地天顶（天球系）= 眼所在那点的外法线。 */
    private val zenith = DoubleVec3(0.0, 0.0, -1.0)

    /**
     * 造一份最小几何：指定到站船头与**太阳在天球系里的方向**。
     *
     * 球半径 / 距离取地球真实量级，使 `profileOf` / `bodyScaleOf` 走正常档位；
     * 本用例不比较像素，只读三轴与太阳方向，所以这两个数不参与判据。
     *
     * @param starDirection 到站船头（天球系）；`null` = 还没定到站方向
     * @param sunDirectionStage 天体中心 → 主星（天球系单位向量）
     */
    private fun geometryOf(starDirection: Vec3?, sunDirectionStage: Vec3): SurfaceBandGeometry =
        SurfaceBandGeometry(
            body =
                SkyBody(
                    direction = Vec3(0f, 0f, 1f),
                    halfAngleDegrees = 89f,
                    red = 1f,
                    green = 1f,
                    blue = 1f,
                    kind = SkyBodyKind.PLANET,
                    label = "地球",
                    sunDirectionStage = sunDirectionStage,
                    bodyId = "地球",
                ),
            planet = earth,
            moon = null,
            radiusAu = 4.2587e-5,
            distanceAu = 4.2600e-5,
            centerDirection = eyeToCenter,
            outwardDirectionUnit = zenith,
        )

    /**
     * 复现着色器的天顶换算：`anchorDir = −(center·X, center·Y, center·Z)`（未归一化）。
     *
     * @param request 生产路径算出来的 GPU 参数（三轴 + 太阳方向）
     * @return 天体固定系里的眼位天顶（长度 ≈ 1，因为三轴正交且 center 是单位向量）
     */
    private fun anchorBodyOf(request: PlanetSurfaceShaderRequest): DoubleVec3 =
        DoubleVec3(
            -DoubleVec3.dot(eyeToCenter, request.toBodyX),
            -DoubleVec3.dot(eyeToCenter, request.toBodyY),
            -DoubleVec3.dot(eyeToCenter, request.toBodyZ),
        )

    /**
     * **核心判据**：太阳在天顶 ⇒ 着色器点乘 = 1。
     *
     * 覆盖多个到站船头：只要 `bodyAxesOf` 与 `sunDirectionOf` 换了同一个基，结果恒为 1。
     * 若三轴退回单位阵，`(0,0,−1)` 与 `(1,0,0)` 这类船头会直接给出 −1。
     */
    @Test
    fun `太阳在天顶时着色器的昼夜点乘必须为正`() {
        val headings =
            listOf(
                Vec3(0f, 0f, -1f),
                Vec3(1f, 0f, 0f),
                Vec3(0f, 0f, 1f),
                Vec3(0.5f, 0.5f, -0.5f),
            )
        headings.forEach { heading ->
            val geometry = geometryOf(heading, zenith.toFloatVec3())
            val request =
                requireNotNull(bands.shaderRequest(geometry, SolarSystem.SYSTEM, heading)) {
                    "地球必须能接 GPU 参数（ROCKY）"
                }
            // 太阳方向取"天顶"，就是"太阳在正上方"的相位
            assertEquals(
                "船头 $heading：太阳在天顶时点乘必须是 +1（正午不能被判成夜面）",
                1.0,
                DoubleVec3.dot(anchorBodyOf(request).normalized(), request.sunDirectionBody.normalized()),
                1e-6,
            )
            assertTrue(
                "船头 $heading：三轴必须构成正交系（bodyAxesOf 的输出）",
                DoubleVec3.isOrthonormalRightHanded(request.toBodyX, request.toBodyY, request.toBodyZ),
            )
        }
    }

    /**
     * **回归形态**：用单位阵当三轴（旧实现）时点乘变成 −1。
     *
     * 这条不是"测旧代码" —— 它把"为什么必须传三轴"固定成可执行的一句话：
     * 同一个几何、同一条太阳方向，只换基的取法就日夜颠倒。
     */
    @Test
    fun `单位阵基会把正午判成夜面`() {
        val heading = Vec3(0f, 0f, -1f)
        val geometry = geometryOf(heading, zenith.toFloatVec3())
        val request = requireNotNull(bands.shaderRequest(geometry, SolarSystem.SYSTEM, heading))

        val identityAnchor = -eyeToCenter
        assertEquals(
            "单位阵基 + 天体固定系的太阳方向 = 日夜颠倒（旧实现就是这个形态）",
            -1.0,
            DoubleVec3.dot(identityAnchor.normalized(), request.sunDirectionBody.normalized()),
            1e-6,
        )
    }

    /**
     * **没有到站船头**的退路必须自洽：三轴退回单位阵，太阳方向也退回天球系直传。
     *
     * 两个退化必须成对出现；只退一边同样会日夜颠倒（2026-11-27 的形态）。
     */
    @Test
    fun `缺到站船头时三轴与太阳方向一起退回天球系`() {
        val geometry = geometryOf(starDirection = null, sunDirectionStage = zenith.toFloatVec3())
        val request = requireNotNull(bands.shaderRequest(geometry, SolarSystem.SYSTEM, null))
        assertEquals(
            "缺船头时点乘仍必须是 +1（两边一起退回天球系）",
            1.0,
            DoubleVec3.dot(anchorBodyOf(request).normalized(), request.sunDirectionBody.normalized()),
            1e-6,
        )
    }

    /** `DoubleVec3` → `Vec3`：`SkyBody.sunDirectionStage` 的存储类型是单精度。 */
    private fun DoubleVec3.toFloatVec3(): Vec3 =
        Vec3(x.toFloat(), y.toFloat(), z.toFloat())
}
