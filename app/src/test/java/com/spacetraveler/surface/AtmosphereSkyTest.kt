package com.spacetraveler.surface

import com.pico.spatial.core.math.Color4
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.planet.AtmosphereProfile
import com.spacetraveler.platform.toVec3
import java.io.File
import kotlin.math.PI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 地面天空（切片 H）的**纯函数锁**。
 *
 * ## 锁的是什么
 *
 * 1. 昼夜判据：`sunUp` → `dayFactor` → 地平线色的单调关系（贴地常在晨昏线附近，
 *    这里错一点就是"夜里地平线发蓝光"）；
 * 2. 穹顶亮度份额：地平线必须**逐值等于 1**（否则地面雾与天空之间出现一条色阶缝），
 *    天顶必须落到 [AtmosphereSky.ZENITH_BRIGHTNESS_SHARE]；
 * 3. ENU → Stage 的**反向**：`groundSkyLook` 给的旋转必须把 ENU 的"上"
 *    映射到 Stage 的"上"（乘错方向时地平线会歪 90°，而画面不会报错）；
 * 4. GLSL 常量镜像：`terrainChunk.glsl` 里那四个常量必须与 Kotlin 侧同值
 *    （着色器读不到 Kotlin 常量，只能靠这条测试拦住漂移）。
 */
class AtmosphereSkyTest {

    /** 着色器源文件（相对 `app/` 模块根，与 `TerrainChunkDetailFrameTest` 同一约定）。 */
    private val shaderFile = File("../editor-asset/src/main/res3d/probe/Sources/Assets/terrainChunk.glsl")

    @Test
    fun `太阳在地平线以上时白昼程度单调上升`() {
        val belowTwilight = AtmosphereSky.dayFactor(hasAtmosphere = true, sunUp = -0.5)
        val atHorizon = AtmosphereSky.dayFactor(hasAtmosphere = true, sunUp = 0.0)
        val aboveTwilight = AtmosphereSky.dayFactor(hasAtmosphere = true, sunUp = 0.10)
        assertEquals("暮光下端的另一侧必须完全按夜面处理", 0.0, belowTwilight, 1e-9)
        assertTrue("地平线处应已有明显天光（晨昏线一侧也要有）", atHorizon in 0.5..1.0)
        assertEquals("到达上端必须是满亮", 1.0, aboveTwilight, 1e-9)
        assertTrue(belowTwilight <= atHorizon)
        assertTrue(atHorizon <= aboveTwilight)
    }

    @Test
    fun `无大气时恒为夜面_真空里不该有散射光`() {
        assertEquals(0.0, AtmosphereSky.dayFactor(hasAtmosphere = false, sunUp = 1.0), 1e-9)
        assertEquals(AtmosphereSky.NIGHT_SKY, AtmosphereSky.horizonColor(hasAtmosphere = false, sunUp = 1.0))
    }

    @Test
    fun `有大气夜面必须比真空夜面亮_且真空夜面接近纯黑`() {
        // BUG-0161 的不变式：这两条必须同时成立，否则"夜面没有大气"与"真空"无法区分。
        val airless = AtmosphereSky.nightSkyOf(hasAtmosphere = false)
        val glow = AtmosphereSky.nightSkyOf(hasAtmosphere = true)
        val airlessPeak = maxOf(airless.red, airless.green, airless.blue)
        val glowBlueScreen = glow.blue * 255f

        // 档位口径：日面对照帧上曾测到"屏幕读数 ≈ 基色 × 255"（基色 0.52 → 133/255），
        // 但夜面同机位不成立（基色已 0.140 而窗内仍读 3/255，见 BUG-0164），
        // 所以这里锁的是**设计目标**：两档要在 36–70 与 ≤2 这一档上拉开，而不是已验证的画面。
        assertTrue(
            "有大气夜面必须明显亮于真空（屏幕上 ${glowBlueScreen.toInt()}/255 vs ${airlessPeak * 255f}/255）",
            glow.blue >= airlessPeak * 10f,
        )
        assertTrue("真空夜面必须接近纯黑（屏幕上 ≤ 2/255）", airlessPeak * 255f <= 2f)
        // 36 以下读成黑（BUG-0161 原症状）；70 以上会和黄昏档撞在一起
        assertTrue("夜空太暗，屏幕上仍是黑的（${glowBlueScreen.toInt()}/255）", glowBlueScreen >= 36f)
        assertTrue("夜空太亮，会读成黄昏（${glowBlueScreen.toInt()}/255）", glowBlueScreen <= 70f)
        assertTrue("夜空应偏蓝（B 最大）", glow.blue > glow.green && glow.green >= glow.red)
    }

    @Test
    fun `地平线色在两端分别等于白昼色与夜面色`() {
        assertEquals(AtmosphereSky.DAY_SKY, AtmosphereSky.horizonColor(hasAtmosphere = true, sunUp = 1.0))
        assertEquals(
            "有大气的夜面是气辉底色（BUG-0161），不是真空的近黑",
            AtmosphereSky.NIGHT_SKY_AIRGLOW,
            AtmosphereSky.horizonColor(hasAtmosphere = true, sunUp = -1.0),
        )
    }

    @Test
    fun `穹顶亮度份额在地平线处等于1_在天顶处等于天顶份额`() {
        assertEquals("地平线以下也必须是 1（地形没画到的方向是雾，不是星空）", 1f, AtmosphereSky.brightnessShare(-PI / 2), 1e-6f)
        assertEquals(1f, AtmosphereSky.brightnessShare(0.0), 1e-6f)
        val zenith = AtmosphereSky.brightnessShare(PI / 2)
        assertEquals(
            "天顶份额必须落到常量（否则天空变成一块均匀的板）",
            AtmosphereSky.ZENITH_BRIGHTNESS_SHARE.toFloat(),
            zenith,
            1e-6f,
        )
        // 亮带之内的单调下降：0° < 10° < 25°
        val at10 = AtmosphereSky.brightnessShare(Math.toRadians(10.0))
        val at25 = AtmosphereSky.brightnessShare(Math.toRadians(25.0))
        assertTrue(1f > at10)
        assertTrue(at10 > at25)
        assertTrue(at25 >= zenith)
    }

    @Test
    fun `穹顶亮度份额在地平线处连续_不留折痕`() {
        // 0° 两侧的差必须趋近 0（smoothstep 在 0° 处斜率为 0）；线性插值会在 0° 留一道折痕。
        // 步长取 0.05°：smoothstep 在这里只掉 4e-5，而同样宽度的线性曲线会掉 3.4e-3，
        // 所以 1e-3 的阈值既能放过正确实现，也能拦住"改成线性"。
        val justBelow = AtmosphereSky.brightnessShare(0.0)
        val justAbove = AtmosphereSky.brightnessShare(Math.toRadians(0.05))
        assertTrue("地平线两侧的份额必须连续", Math.abs(justAbove - justBelow) < 1e-3f)
    }

    @Test
    fun `ENU转Stage必须把当地天顶映射到该天体在Stage里的上方向`() {
        // 锚点在 +Z 极点处：ENU 的"上" = 天体 +Z；ENU 的"东" = +X 方向
        // （`SurfaceFrame.east = referenceAxis × up`，参考轴默认天体 +Y ⇒ +Y × +Z = +X）
        val frame = SurfaceFrame(anchorDirection = DoubleVec3(0.0, 0.0, 1.0), bodyRadiusM = 6_371_000.0)
        // 天体固定系 → Stage 取"把天体 +Z 摆到房间里向上"的那一个（贴地时的真实情形）
        val skyToStage =
            FlightQuat.aligning(
                com.spacetraveler.math.Vec3(0f, 0f, 1f),
                com.spacetraveler.math.Vec3(0f, 1f, 0f),
            )
        val look = groundSkyLook(frame, sunDirectionBody = DoubleVec3(0.0, 0.0, 1.0), skyToStage = skyToStage, hasAtmosphere = true)
        val upInStage = look.enuToStage.rotate(com.spacetraveler.math.Vec3(0f, 0f, 1f))
        val expectedUp = skyToStage.rotate(frame.up.toVec3())
        assertEquals("当地天顶（ENU +Z）在 Stage 里的方向必须与地形一致", expectedUp.x, upInStage.x, 1e-4f)
        assertEquals(expectedUp.y, upInStage.y, 1e-4f)
        assertEquals(expectedUp.z, upInStage.z, 1e-4f)
        // 贴地时天体 +Z 被摆成房间向上 ⇒ ENU 的上就应该是 Stage 的 +Y
        assertEquals(0f, upInStage.x, 1e-4f)
        assertEquals(1f, upInStage.y, 1e-4f)
        assertEquals(0f, upInStage.z, 1e-4f)
        // 东向同样要对齐（只对上方向不够：绕上轴转错 90°，地平线亮带会"竖"起来）
        val eastInStage = look.enuToStage.rotate(com.spacetraveler.math.Vec3(1f, 0f, 0f))
        val expectedEast = skyToStage.rotate(frame.east.toVec3())
        assertEquals(expectedEast.x, eastInStage.x, 1e-4f)
        assertEquals(expectedEast.y, eastInStage.y, 1e-4f)
        assertEquals(expectedEast.z, eastInStage.z, 1e-4f)
    }

    @Test
    fun `非极点锚点的ENU转Stage也必须等于地形旋转`() {
        // 上面那条锁的锚点在 +Z 极点：`up = (0,0,1)` 时"取逆"与"不取逆"结果相同，
        // 所以 `enuFromBody` 的方向约定写反也看不出来。这一条换成真实的着陆点
        // （23°N/10°E，撒哈拉，2026-11-22 的复现现场）：
        // 当时的读数 `上Stage=(-0.20,0.64,0.74)`、`地法线Stage=(0,1,0)`，差 49.9°。
        // 越远离极点、差得越多 —— 逃逸圈与穹顶就是按这个偏 50° 的方向画出去的。
        val latitude = Math.toRadians(23.0)
        val longitude = Math.toRadians(10.0)
        val frame =
            SurfaceFrame(
                anchorDirection =
                    DoubleVec3(
                        kotlin.math.sin(longitude) * kotlin.math.cos(latitude),
                        kotlin.math.sin(latitude),
                        kotlin.math.cos(longitude) * kotlin.math.cos(latitude),
                    ),
                bodyRadiusM = 6_371_000.0,
            )
        // 贴地时真实的天体 → Stage 是"把天体 +Z 摆到房间里向上"那一支（与上一条锁同一取法）
        val skyToStage =
            FlightQuat.aligning(
                com.spacetraveler.math.Vec3(0f, 0f, 1f),
                com.spacetraveler.math.Vec3(0f, 1f, 0f),
            )
        val look =
            groundSkyLook(
                frame = frame,
                sunDirectionBody = DoubleVec3(0.0, 0.0, 1.0),
                skyToStage = skyToStage,
                hasAtmosphere = true,
            )
        val upInStage = look.enuToStage.rotate(com.spacetraveler.math.Vec3(0f, 0f, 1f))
        val expectedUp = skyToStage.rotate(frame.up.toVec3())
        assertEquals("地形法线（ENU +Z）转到 Stage 后必须与地形块同一个方向", expectedUp.x, upInStage.x, 1e-4f)
        assertEquals(expectedUp.y, upInStage.y, 1e-4f)
        assertEquals(expectedUp.z, upInStage.z, 1e-4f)
    }

    @Test
    fun `地球的天顶份额必须偏蓝_亮度锚仍是天顶份额`() {
        val shares = AtmosphereSky.zenithShares(hasAtmosphere = true, profile = AtmosphereProfile.EARTH)
        assertTrue(
            "天顶份额必须按 R<G<B 递增（实测 ${shares.red}, ${shares.green}, ${shares.blue}）；" +
                "否则天顶还是'地平线同色相压暗'",
            shares.red < shares.green && shares.green < shares.blue,
        )
        assertTrue(
            "天顶蓝份额必须明显高于红（实测 B/R=${shares.blue / shares.red}）；" +
                "这个比值就是落地抬头看到的'天顶更蓝'",
            shares.blue >= shares.red * 2.5f,
        )
        // 2026-11-29：亮度锚是"想要多暗"，但**任何通道都不许贴近 1.0**——份额 1.0 意味着
        // 该通道从地平线到天顶完全不下降，天空会读成一块饱和蔚蓝（地球的蓝就是这一条）。
        // 所以两条同时判：① 单通道不超过 [ZENITH_SHARE_CEILING]；② 亮度仍在"明显比地平线暗"
        // 的区间里（0.30–0.55），不能因为上限把天顶压成黑。
        val luminance = luminanceOf(shares)
        val peak = maxOf(shares.red, shares.green, shares.blue)
        assertTrue(
            "天顶单通道份额必须留余量（实测峰值 $peak，上限 ${AtmosphereSky.ZENITH_SHARE_CEILING}）；" +
                "到 1.0 的通道不会随仰角变深，天空会是一块饱和蔚蓝",
            peak <= AtmosphereSky.ZENITH_SHARE_CEILING.toFloat() + 1e-4f,
        )
        assertTrue(
            "天顶**亮度**份额必须在 0.30–0.55 之间（实测 $luminance）：" +
                "高于 0.55 天顶不够深，低于 0.30 天顶会读出黄昏",
            luminance <= AtmosphereSky.ZENITH_BRIGHTNESS_SHARE.toFloat() + 2e-3f && luminance >= 0.30f,
        )
        // 蓝通道必须真的能变深：这是"更深一些"的可断言形态（单通道余量 ≥ 15%）
        assertTrue(
            "天顶蓝份额必须给地平线留出至少 15% 的下降空间（实测蓝份额 ${shares.blue}）",
            shares.blue <= 0.85f,
        )
    }

    @Test
    fun `火星天顶份额必须接近中性_尘埃主导不该出现地球蓝`() {
        // 火星的 τMie=0.90 远大于 Rayleigh ⇒ 散射效率三通道几乎相等。
        // 这一条挡住"把地球的深蓝天顶套到火星上"（火星天空是奶油色，不是蓝的）。
        val shares = AtmosphereSky.zenithShares(hasAtmosphere = true, profile = AtmosphereProfile.MARS)
        val spread = maxOf(shares.red, shares.green, shares.blue) - minOf(shares.red, shares.green, shares.blue)
        assertTrue("火星天顶份额三通道差必须接近 0（实测 $spread）", spread < 0.03f)
        // 火星的 Mie 主导 ⇒ 三通道几乎相等 ⇒ 不撞上限，亮度应逐值锚在常量上
        assertEquals(AtmosphereSky.ZENITH_BRIGHTNESS_SHARE.toFloat(), luminanceOf(shares), 2e-3f)
    }

    @Test
    fun `无大气或缺剖面时天顶份额逐值退回旧标量`() {
        // 真空里没有散射，不该出现蓝色天顶；旧调用点（profile 默认 null）也必须逐值不变。
        val uniform = AtmosphereSky.uniformZenithShares()
        assertEquals(AtmosphereSky.ZENITH_BRIGHTNESS_SHARE.toFloat(), uniform.red, 1e-9f)
        assertEquals("无大气档", uniform, AtmosphereSky.zenithShares(hasAtmosphere = false, profile = AtmosphereProfile.EARTH))
        assertEquals("缺剖面", uniform, AtmosphereSky.zenithShares(hasAtmosphere = true, profile = null))
        assertEquals("无大气剖面", uniform, AtmosphereSky.zenithShares(hasAtmosphere = true, profile = AtmosphereProfile.AIRLESS))
    }

    @Test
    fun `逐通道份额在地平线处三通道都是1_天顶落到份额`() {
        val shares = AtmosphereSky.zenithShares(hasAtmosphere = true, profile = AtmosphereProfile.EARTH)
        val horizon = AtmosphereSky.shareAt(0.0, shares)
        assertEquals(1f, horizon.red, 1e-6f)
        assertEquals(1f, horizon.green, 1e-6f)
        assertEquals(1f, horizon.blue, 1e-6f)
        val zenith = AtmosphereSky.shareAt(PI / 2, shares)
        assertEquals(shares.red, zenith.red, 1e-6f)
        assertEquals(shares.green, zenith.green, 1e-6f)
        assertEquals(shares.blue, zenith.blue, 1e-6f)
        // 统一份额下必须与旧的标量曲线逐值相同（旧锁与旧调用点靠这一条兼容）
        assertEquals(
            AtmosphereSky.brightnessShare(Math.toRadians(6.0)),
            AtmosphereSky.shareAt(Math.toRadians(6.0), AtmosphereSky.uniformZenithShares()).red,
            1e-6f,
        )
    }

    @Test
    fun `地球白昼天顶必须比地平线更蓝_按B比R量而不是亮度`() {
        // 判据用 B/R（色度）而不是 B−R（亮度差）：天顶整体暗五倍，绝对差必然更小，
        // 而"更蓝"这件事在色度上是恒定的。屏幕采样同一条口径（见修改报告 §4）。
        val shares = AtmosphereSky.zenithShares(hasAtmosphere = true, profile = AtmosphereProfile.EARTH)
        val zenith = AtmosphereSky.DAY_SKY.modulate(shares)
        val horizonRatio = AtmosphereSky.DAY_SKY.blue / AtmosphereSky.DAY_SKY.red
        val zenithRatio = zenith.blue / zenith.red
        assertTrue(
            "天顶 B/R（${zenithRatio}）必须明显高于地平线（${horizonRatio}）",
            zenithRatio >= horizonRatio * 1.5f,
        )
    }

    @Test
    fun `穹顶顶点色必须逐通道烘焙_地平线处三通道都是1`() {
        val shares = AtmosphereSky.zenithShares(hasAtmosphere = true, profile = AtmosphereProfile.EARTH)
        val model = com.spacetraveler.surface.adapter.atmosphereDomeMeshModel(980f, shares)
        val colors = model.colors ?: error("穹顶模型必须带顶点色")
        assertEquals(model.positions.size, colors.size)
        // 天顶（ENU +Z）与地平线（+Z 分量 0）各取一个顶点，整条 Color4 比对
        // （不读字段名：相等即"三通道都对"）
        val zenithColor = Color4(shares.red, shares.green, shares.blue, 1f)
        val horizonColor = Color4(1f, 1f, 1f, 1f)
        // 天顶顶点要按**最大 z** 找，不能按"z > 0.99r"找第一个：仰角剖分是 3.75°/段，
        // 第一个越过 0.99r 的顶点在 86.25°，渐变带宽改成 90° 后它的份额还没到天顶值
        // （2026-11-28 实测差 0.013）。按最大值取，才与"天顶"这个词对得上。
        val zenithIndex = model.positions.indices.maxByOrNull { model.positions[it].z }
        var horizonChecked = false
        val radius = 980f
        for (index in model.positions.indices) {
            val position = model.positions[index]
            if (index == zenithIndex) {
                assertEquals("天顶顶点色必须是逐通道份额（不是三通道相同的标量）", zenithColor, colors[index])
            }
            if (!horizonChecked && kotlin.math.abs(position.z) < radius * 1e-4f) {
                horizonChecked = true
                assertEquals("地平线顶点色三通道都必须是 1（与雾色无缝）", horizonColor, colors[index])
            }
        }
        assertTrue("必须存在天顶顶点（+Z）", zenithIndex != null)
        assertTrue("必须存在地平线顶点（z=0）", horizonChecked)
    }

    /** Rec.709 亮度：与 `SkyOptics.luminanceOf` / 环境光同一组权重。 */
    private fun luminanceOf(color: com.spacetraveler.math.LinearRgb): Float =
        0.2126f * color.red + 0.7152f * color.green + 0.0722f * color.blue

    @Test
    fun `glsl里的天空常量必须与Kotlin侧同值`() {        assertTrue("找不到着色器源文件：${shaderFile.absolutePath}", shaderFile.isFile)
        val source = shaderFile.readText()
        val day = parseVec3(source, "TC_SKY_DAY")
        assertEquals(AtmosphereSky.DAY_SKY.red, day[0], 1e-4f)
        assertEquals(AtmosphereSky.DAY_SKY.green, day[1], 1e-4f)
        assertEquals(AtmosphereSky.DAY_SKY.blue, day[2], 1e-4f)
        val night = parseVec3(source, "TC_SKY_NIGHT")
        assertEquals(AtmosphereSky.NIGHT_SKY.red, night[0], 1e-4f)
        assertEquals(AtmosphereSky.NIGHT_SKY.green, night[1], 1e-4f)
        assertEquals(AtmosphereSky.NIGHT_SKY.blue, night[2], 1e-4f)
        val airglow = parseVec3(source, "TC_SKY_NIGHT_AIRGLOW")
        assertEquals("有大气夜面底色必须与 Kotlin 同值（BUG-0161）", AtmosphereSky.NIGHT_SKY_AIRGLOW.red, airglow[0], 1e-4f)
        assertEquals(AtmosphereSky.NIGHT_SKY_AIRGLOW.green, airglow[1], 1e-4f)
        assertEquals(AtmosphereSky.NIGHT_SKY_AIRGLOW.blue, airglow[2], 1e-4f)
        assertEquals(AtmosphereSky.SUN_UP_LOW, parseFloat(source, "TC_SKY_SUN_LOW"), 1e-4)
        assertEquals(AtmosphereSky.SUN_UP_FULL, parseFloat(source, "TC_SKY_SUN_FULL"), 1e-4)
    }

    /** 从着色器源里解析形如 `const vec3 NAME = vec3(a, b, c);` 的三个分量。 */
    private fun parseVec3(source: String, name: String): List<Float> {
        val match =
            Regex("""const\s+vec3\s+$name\s*=\s*vec3\(([^)]*)\)""").find(source)
                ?: error("着色器里找不到常量 $name")
        return match.groupValues[1].split(',').map { it.trim().removeSuffix("f").toFloat() }
    }

    /** 从着色器源里解析形如 `const float NAME = -0.18;` 的值。 */
    private fun parseFloat(source: String, name: String): Double {
        val match =
            Regex("""const\s+float\s+$name\s*=\s*(-?[\d.]+)""").find(source)
                ?: error("着色器里找不到常量 $name")
        return match.groupValues[1].toDouble()
    }
}
