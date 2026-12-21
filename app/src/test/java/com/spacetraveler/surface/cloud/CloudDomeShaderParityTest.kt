package com.spacetraveler.surface.cloud

import java.io.File
import kotlin.math.PI
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `cloudDome.glsl` 与 Kotlin 侧（[CloudLayerSpec] / [CloudProfile]）的**镜像一致性锁**。
 *
 * ## 为什么要锁
 *
 * 云的配方有两处实现：GLSL 片元（产品路径，模拟器 / 真机上真正画出来的那份）
 * 与 Kotlin 纯函数（JVM 验收判据）。两侧是**人手抄写**的常量表，改一边不改另一边
 * 不会编译报错 —— 表现只是"和 tellux 对不上"或"云忽然变厚"，而没人知道是哪一天改坏的。
 *
 * `cloudDome.glsl` 的文件头写明"两侧常量由 `CloudDomeShaderParityTest` 锁住"，
 * 这条测试就是那个承诺。
 *
 * ## 读文件的方式
 *
 * Gradle 单测的工作目录是模块根（`app/`），着色器在兄弟模块里，所以路径以
 * `../editor-asset/...` 开头（与 [com.spacetraveler.surface.gpu.PlanetSurfaceShaderParityTest]
 * 同一约定）。文件缺失直接失败：宁可构建红，也不要悄悄跳过。
 */
class CloudDomeShaderParityTest {

    /** 着色器源目录（相对 `app/` 模块根）。 */
    private val shader =
        File("../editor-asset/src/main/res3d/probe/Sources/Assets/cloudDome.glsl")

    /** 着色器源码；文件不存在直接判失败。 */
    private fun source(): String {
        assertTrue("着色器文件必须存在：${shader.absolutePath}", shader.isFile)
        return shader.readText()
    }

    /**
     * 抽出全部 `const float CD_X = <字面量>;` / `const int CD_X = <字面量>;`。
     *
     * @return 常量名（含 `CD_` 前缀）→ 字面量字符串
     */
    private fun constants(): Map<String, String> {
        val pattern = Regex("""const\s+(?:float|int)\s+(CD_[A-Z0-9_]+)\s*=\s*([-0-9.eE+]+)\s*;""")
        return pattern.findAll(source())
            .associate { match -> match.groupValues[1] to match.groupValues[2] }
    }

    /** 取一个浮点常量；缺失即失败（说明着色器被改过名字而测试没跟上）。 */
    private fun floatConstant(name: String): Double {
        val raw = constants()[name] ?: error("cloudDome.glsl 里找不到常量 $name")
        return raw.toDouble()
    }

    /** 取一个整数常量。 */
    private fun intConstant(name: String): Int = floatConstant(name).toInt()

    @Test
    fun `三层高度与厚度与CloudLayerSpec逐项同值`() {
        val layers = CloudLayerSpec.DEFAULT_LAYERS
        val expected =
            listOf("LOW" to layers[0], "MID" to layers[1], "HIGH" to layers[2])
        for ((prefix, layer) in expected) {
            assertEquals(
                "$prefix 云底高度不一致",
                layer.bottomAltitudeM,
                floatConstant("CD_${prefix}_BOTTOM_M"),
                1e-6,
            )
            assertEquals(
                "$prefix 云层厚度不一致",
                layer.thicknessM,
                floatConstant("CD_${prefix}_THICKNESS_M"),
                1e-6,
            )
            assertEquals(
                "$prefix 密度尺度不一致",
                layer.densityScale,
                floatConstant("CD_${prefix}_DENSITY"),
                1e-9,
            )
            assertEquals(
                "$prefix 形状振幅不一致",
                layer.shapeAmount,
                floatConstant("CD_${prefix}_SHAPE"),
                1e-6,
            )
            assertEquals(
                "$prefix 细节振幅不一致",
                layer.shapeDetailAmount,
                floatConstant("CD_${prefix}_DETAIL"),
                1e-6,
            )
            assertEquals(
                "$prefix 覆盖滤宽不一致",
                layer.filterWidth,
                floatConstant("CD_${prefix}_FILTER"),
                1e-6,
            )
            assertEquals(
                "$prefix 云量份额不一致（三层各画一份会把面积并集推到满云）",
                layer.coverageScale,
                floatConstant("CD_${prefix}_COVERAGE_SCALE"),
                1e-6,
            )
        }
    }

    @Test
    fun `三层云量份额必须受控_低云最高且高云有光学厚度上限`() {
        val low = floatConstant("CD_LOW_COVERAGE_SCALE")
        val mid = floatConstant("CD_MID_COVERAGE_SCALE")
        val high = floatConstant("CD_HIGH_COVERAGE_SCALE")
        assertTrue("低云必须是主角（拿满份额）：$low", low >= 0.99)
        assertTrue("中云份额必须小于低云：$mid vs $low", mid < low)
        // 2026-11-29：原来这里要求"高云份额 < 中云份额"，理由是"份额叠起来会满云"。
        // 但真正该守的是**并集面积**，而高云 500 m 厚、密度 0.006 的单层上限是
        // `1 − exp(−0.006·0.08·500) ≈ 21%`，份额再大也叠不成满云（模型：并集 49.2%）。
        // 反过来，份额 0.25 时该层的覆盖窗口只有 0.11、模型面积恒为 0 —— 一层云等于不存在。
        // 所以判据改成：高云份额不得低于中云的一半（否则这一层画不出来），
        // 同时它的光学厚度上限必须 ≤ 25%（保证它只可能是薄卷云）。
        assertTrue("高云份额不能小到画不出来：$high vs $mid", high >= mid * 0.5)
        val highTau =
            floatConstant("CD_HIGH_DENSITY") * 0.08 * floatConstant("CD_HIGH_THICKNESS_M")
        assertTrue("高云单层不透明度上限必须 ≤ 25%：$highTau", 1.0 - Math.exp(-highTau) <= 0.25)
    }

    @Test
    fun `高云必须是薄透配方_密度与细节都不能被顺手改大`() {
        assertTrue("高云密度必须 ≤ 0.01（现在是 ${floatConstant("CD_HIGH_DENSITY")}）", floatConstant("CD_HIGH_DENSITY") <= 0.01)
        assertEquals(0.0, floatConstant("CD_HIGH_DETAIL"), 1e-9)
        assertTrue("高云形状必须 < 低云", floatConstant("CD_HIGH_SHAPE") < floatConstant("CD_LOW_SHAPE"))
    }

    @Test
    fun `步进必须足够密_否则云被读成多层切片`() {
        val main = intConstant("CD_LOW_STEPS") + intConstant("CD_MID_STEPS")
        // 2026-11-28：用户反馈「云看着像多层贴图」。根因是 4 + 4 步 —— 650 m / 1200 m
        // 两层各只有 4 个样本，画面上是 4 张切片叠起来；层次来自切片数而不是体积。
        assertTrue("低云 + 中云必须 ≥ 16 步（原 8 步，见设计 §2.4）：$main", main >= 16)
        assertTrue("高云必须 ≥ 4 步：${intConstant("CD_HIGH_STEPS")}", intConstant("CD_HIGH_STEPS") >= 4)
        assertTrue("单层步数不能超过循环上界 16", intConstant("CD_LOW_STEPS") <= 16)
        assertTrue(
            "循环上界必须与 CD_LOW_STEPS 的上限一致（改步数要一起改）",
            source().contains("for (int i = 0; i < 16; i++)"),
        )
        assertTrue(
            "必须有逐像素抖动：没有它，层内台阶会站成等亮度横带",
            source().contains("cdInterleavedGradientNoise(gl_FragCoord.xy)"),
        )
    }

    @Test
    fun `步进预算必须与着色器常量同值`() {
        // 日志（`T3-CLOUD 步=…`）与降档讨论读的是 Kotlin 侧的 [CloudDomeGpuSteps]，
        // 着色器读的是自己的 `CD_*_STEPS`。两份必须逐项相等 —— 2026-11-28 就是这里漂过：
        // 着色器改成 16/12/4，日志还印 `8+2`，看日志的人会以为云还是 4 步。
        assertEquals(
            "低云步进 Kotlin / GLSL 不一致",
            CloudDomeGpuSteps.LOW,
            intConstant("CD_LOW_STEPS"),
        )
        assertEquals(
            "中云步进 Kotlin / GLSL 不一致",
            CloudDomeGpuSteps.MID,
            intConstant("CD_MID_STEPS"),
        )
        assertEquals(
            "高云步进 Kotlin / GLSL 不一致",
            CloudDomeGpuSteps.HIGH,
            intConstant("CD_HIGH_STEPS"),
        )
        assertEquals(
            "向阳光学厚度步数 Kotlin / GLSL 不一致",
            CloudDomeGpuSteps.LIGHT,
            intConstant("CD_LIGHT_STEPS"),
        )
        assertEquals("16+12+4", CloudDomeGpuSteps.readout)
    }

    @Test
    fun `相函数必须按四π分之一归一化_不是乘以四π`() {
        val constant = floatConstant("CD_PHASE_INV_FOUR_PI")
        assertEquals(1.0 / (4.0 * PI), constant, 1e-5)
        assertTrue("写成 12.566（乘 4π）会让云亮到纯白：$constant", constant < 0.5)
    }

    @Test
    fun `剖面与光学常量与CloudProfile同值`() {
        assertEquals(CloudProfile.HEIGHT_BIAS, floatConstant("CD_HEIGHT_BIAS"), 1e-6)
        assertEquals(CloudProfile.HENYEY_GREENSTEIN_FORWARD, floatConstant("CD_HG_FORWARD"), 1e-6)
        assertEquals(CloudProfile.HENYEY_GREENSTEIN_BACKWARD, floatConstant("CD_HG_BACKWARD"), 1e-6)
        assertEquals(CloudProfile.HENYEY_GREENSTEIN_BLEND, floatConstant("CD_HG_BLEND"), 1e-6)
        assertEquals(CloudProfile.POWDER_STRENGTH, floatConstant("CD_POWDER_STRENGTH"), 1e-6)
        assertEquals(CloudProfile.MULTIPLE_SCATTER_RATE, floatConstant("CD_MULTI_RATE"), 1e-6)
        assertEquals(CloudProfile.MULTIPLE_SCATTER_EXTINCTION, floatConstant("CD_MULTI_EXTINCTION"), 1e-6)
        assertEquals(CloudLayerSpec.CLOUD_CEILING_M, floatConstant("CD_HIGH_BOTTOM_M") + floatConstant("CD_HIGH_THICKNESS_M"), 1e-6)
    }

    /**
     * 云面积标定三件套 + 空隙门控必须两侧同值（2026-11-28）。
     *
     * 这四个数是"云占天空多少"的直接决定者：只改着色器不改 Kotlin 时，
     * JVM 侧的 `densityAt` 会继续按旧配方判断"云团还是雾"，
     * 而画面上已经是另一套 —— 验收判据与产品脱钩，正是这条测试要拦的事。
     */
    @Test
    fun `云面积标定与空隙门控必须两侧同值`() {
        assertEquals("覆盖度窗口指数不一致", CloudProfile.COVERAGE_GAMMA, floatConstant("CD_COVERAGE_GAMMA"), 1e-6)
        assertEquals("天气图抬高位不一致", CloudProfile.WEATHER_GAMMA, floatConstant("CD_WEATHER_GAMMA"), 1e-6)
        assertEquals("形状图抬高位不一致", CloudProfile.SHAPE_GAMMA, floatConstant("CD_SHAPE_GAMMA"), 1e-6)
        assertEquals("空隙门控起点不一致", CloudProfile.GAP_GATE_LOW, floatConstant("CD_GAP_GATE_LOW"), 1e-6)
        assertEquals("空隙门控终点不一致", CloudProfile.GAP_GATE_HIGH, floatConstant("CD_GAP_GATE_HIGH"), 1e-6)
        assertEquals("细节侵蚀强度不一致", CloudProfile.DETAIL_CARVE, floatConstant("CD_DETAIL_CARVE"), 1e-6)
        assertTrue("门控终点必须大于起点", CloudProfile.GAP_GATE_HIGH > CloudProfile.GAP_GATE_LOW)
    }

    /**
     * 竖向形态三件套（2026-11-28）：端点渐隐份额 + 逐列云底/云顶起伏。
     *
     * 用户反馈"体积云有明显的水平底面 / 顶面"。根因不在噪声，而在层边界是一刀切：
     * 剖面在云底是 0.25、云顶是 1.0，两端都不趋于 0。这四个常量决定"边界怎么消失"，
     * 只改一边（例如只改 GLSL 让画面变好）会让 JVM 验收按另一套配方判断，所以必须同值。
     */
    @Test
    fun `竖向形态常量必须两侧同值`() {
        assertEquals("云底渐入份额不一致", CloudProfile.BASE_TAPER, floatConstant("CD_BASE_TAPER"), 1e-6)
        assertEquals("云顶渐出份额不一致", CloudProfile.TOP_TAPER, floatConstant("CD_TOP_TAPER"), 1e-6)
        assertEquals(
            "云底起伏份额不一致",
            CloudProfile.BASE_WOBBLE_FRACTION,
            floatConstant("CD_BASE_WOBBLE_FRACTION"),
            1e-6,
        )
        assertEquals(
            "云顶起伏份额不一致",
            CloudProfile.TOP_WOBBLE_FRACTION,
            floatConstant("CD_TOP_WOBBLE_FRACTION"),
            1e-6,
        )
        assertTrue(
            "云顶起伏必须大于云底（云底接近水平、云顶才是一团团）：" +
                "${CloudProfile.TOP_WOBBLE_FRACTION} vs ${CloudProfile.BASE_WOBBLE_FRACTION}",
            CloudProfile.TOP_WOBBLE_FRACTION > CloudProfile.BASE_WOBBLE_FRACTION,
        )
        assertTrue(
            "渐入 + 渐出不能吃满整层（否则整层密度都被压成斜坡）：" +
                "${CloudProfile.BASE_TAPER + CloudProfile.TOP_TAPER}",
            CloudProfile.BASE_TAPER + CloudProfile.TOP_TAPER < 0.6,
        )
        assertTrue("起伏余量不能大到穿过相邻层（上层厚度的 1/3）", CloudProfile.TOP_WOBBLE_FRACTION <= 0.34)
    }

    /**
     * 层边界必须是**包络**而不是 `if` 一刀切，且射线求交按展开后的区间算。
     *
     * 2026-11-28 的失败形态：层外直接 `return 0`，画面上每个云层上下各一条水平切线，
     * 三层共 6 条；观感是"几张半透明板叠起来"。这条锁住三件事：
     * 1. 存在逐列云底 / 云顶（`localBottomM` / `localTopM`）；
     * 2. 存在端点包络（`smoothstep(0.0, CD_BASE_TAPER, localFraction)`）；
     * 3. 求交调用的是 `cdExpandedBottom` / `cdExpandedThickness`（否则抬高的云顶不被步进）。
     */
    @Test
    fun `层边界必须是包络而不是一刀切`() {
        val text = source()
        assertTrue(
            "必须有逐列云底 / 云顶：`float localBottomM`",
            text.contains("float localBottomM") && text.contains("float localTopM"),
        )
        assertTrue(
            "必须有端点包络：`smoothstep(0.0, CD_BASE_TAPER, localFraction)`",
            text.contains("float envelope =") &&
                text.contains("smoothstep(0.0, CD_BASE_TAPER, localFraction)"),
        )
        assertTrue(
            "射线求交必须按展开区间：`cdExpandedBottom(` / `cdExpandedThickness(`",
            text.contains("cdExpandedBottom(") && text.contains("cdExpandedThickness("),
        )
        assertTrue(
            "早退不能停在名义层界上（会把云顶削平）",
            !text.contains("if (altitudeM < bottomM || altitudeM > topM)"),
        )
    }

    @Test
    fun `消光与太阳增益必须为正`() {
        assertTrue("消光系数必须 > 0：${floatConstant("CD_SIGMA_PER_DENSITY")}", floatConstant("CD_SIGMA_PER_DENSITY") > 0.0)
        assertTrue("太阳增益必须 > 0：${floatConstant("CD_SUN_GAIN")}", floatConstant("CD_SUN_GAIN") > 0.0)
    }

    /**
     * 云核受光的三条关系（2026-11-28 第四次贴地实测）。
     *
     * 实测问题：云像素 `(182,204,237)`、天空 `(150,188,239)` —— 云是"蓝雾"。
     * 修法给云核一个与穿透率无关的阳光份额，并把天光份额压下去。
     * 这里只锁**关系**（核比边少天光、核有足够阳光、core 率大于 0），
     * 具体数值由贴地实测（云像素均值 / 蓝天占比）标定。
     */
    /**
     * 天气图三个倍频的权重必须归一（2026-11-28 第三次贴地实测）。
     *
     * 权重和不等于 1 时天气图的均值不再是 0.5，`CD_WEATHER_GAMMA` 与覆盖度窗口的
     * 全部标定（云面积 / 白云占比）都要重来；这一条把它锁在编译期。
     */
    @Test
    fun `天气图三倍频权重必须归一`() {
        val sum =
            floatConstant("CD_WEATHER_BROAD_WEIGHT") +
                floatConstant("CD_WEATHER_FINE_WEIGHT") +
                floatConstant("CD_WEATHER_MICRO_WEIGHT")
        assertEquals("三个权重之和必须是 1（现在是 $sum）", 1.0, sum, 1e-6)
        assertTrue("细格必须比次格更密", floatConstant("CD_WEATHER_MICRO_SCALE") > floatConstant("CD_WEATHER_FINE_SCALE"))
    }

    @Test
    fun `云核受光必须让厚云靠阳光而不是天光`() {
        val coreSun = floatConstant("CD_CLOUD_CORE_SUN")
        val ambientEdge = floatConstant("CD_CLOUD_AMBIENT_EDGE")
        val ambientCore = floatConstant("CD_CLOUD_AMBIENT_CORE")
        assertTrue("云核阳光份额必须 ≥ 0.5（现在是 $coreSun）", coreSun >= 0.5)
        assertTrue("云核必须比薄边更少吃天光：$ambientCore vs $ambientEdge", ambientCore < ambientEdge)
        assertTrue("云核份额的收敛率必须 > 0", floatConstant("CD_CLOUD_CORE_RATE") > 0.0)
    }

    /**
     * 云核亮度必须落在"白色"一档，同时又没有整体夹平（2026-11-28 第五次贴地标定）。
     *
     * ## 为什么要锁这两条
     *
     * `CD_CLOUD_CORE_SUN` 0.66 时实测云像素 p90 只有 **228**、>232 的只占天空 0.2%，
     * 而天空基线就有 199 —— 差 18 级，画面上是淡灰纱而不是积云。抬到 0.92 时核值
     * 1.12 超过 `CD_MAX_SCATTER`，**所有云核一起夹平**，云顶 / 云底层次又被削掉。
     *
     * 所以这里锁的不是"某个数"，而是两条可断言的边界：
     * 1. 核值的**红通道**（太阳色按 1.0、天光按 0.30 保守估）必须 ≥ 0.85 线性
     *    （sRGB ≥ 238，接近白）；
     * 2. 核值在**高光肩部**之后必须仍有余量、且斜率不为零 —— 不能是一段平台。
     *
     * ## 2026-11-29：第 2 条从"核值 < CD_MAX_SCATTER"改成"肩部之后仍有梯度"
     *
     * 硬夹时代必须要求核值 < 上限，否则所有云核一起被夹成同一个值。改成肩部之后
     * 核值**可以**略高于上限（它会被平滑压缩到上限以下），所以真正要锁的是
     * "肩部在核值处的导数仍然明显大于 0"：有导数就有层次。
     *
     * 判据的实证在 `tools/emulator/sky_cloud_acceptance.py`（开云 / 关云 A/B）；
     * 这条测试只保证"改了常量之后不可能退回 0.66 那种灰纱，也不会退化成白板"。
     */
    @Test
    fun `云核亮度必须够白且不整体夹平`() {
        val coreSun = floatConstant("CD_CLOUD_CORE_SUN")
        val ambientCore = floatConstant("CD_CLOUD_AMBIENT_CORE")
        val gain = floatConstant("CD_CLOUD_ALBEDO_GAIN")
        val cap = floatConstant("CD_MAX_SCATTER")
        val knee = floatConstant("CD_HIGHLIGHT_KNEE")
        // 太阳色按 1.0（日照色 R = 1.00），天光红通道取 0.30（地球档环境色 R ≈ 0.32）
        val coreRadiance = (coreSun * 1.0f + ambientCore * 0.30f) * gain
        assertTrue(
            "云核红通道线性亮度必须 ≥ 0.85（sRGB ≥ 238），现在是 $coreRadiance：" +
                "低于它云就是一层灰纱（实测 p90 = 228 的样子）",
            coreRadiance >= 0.85f,
        )
        // 肩部（[cdHighlightShoulder]）在核值处的导数：`exp(−(x−knee)/(cap−knee))`。
        // 这一项 < 0.35 就说明核值已经贴到渐近线上，云顶 / 云底的差会被压成几级。
        val span: Double = cap - knee
        val over: Double = coreRadiance.toDouble() - knee
        val shoulder: Double = if (over <= 0.0) coreRadiance.toDouble() else knee + span * (1.0 - Math.exp(-over / span))
        val slope: Double = if (over <= 0.0) 1.0 else Math.exp(-over / span)
        assertTrue(
            "肩部输出必须不超过 CD_MAX_SCATTER（$cap），现在是 $shoulder",
            shoulder <= cap + 1e-6,
        )
        assertTrue(
            "云核处的肩部斜率必须 ≥ 0.35（现在是 $slope）：再小就贴住渐近线，层次被压平",
            slope >= 0.35,
        )
    }

    /**
     * 上方向必须是 `dir.z`（ENU 的 +Z 是天顶）。
     *
     * 这一条锁的是一个**只能靠截图发现**的错误：写成 `dir.y` 时天空本身看起来完全正常，
     * 只有云带横躺在正东方向。穹顶网格的顶点顺序是 `(east, north, up)`
     * （`atmosphereDomeMeshModel` / `cloudDomeUnitSphereMeshModel` 两处同一个约定）。
     */
    @Test
    fun `上方向必须取z分量而不是y`() {
        val text = source()
        assertTrue("必须声明 `float dy = dir.z;`（ENU 的 +Z 是天顶）", text.contains("float dy = dir.z;"))
        assertTrue("太阳方向的上分量必须是 sunDirLocal.z", text.contains("float sunDy = sunDirLocal.z;"))
        assertTrue("高度项必须用 localPos.z", text.contains("localPos.z"))
        assertTrue("不许再把 y 当上方向", !text.contains("float dy = dir.y;"))
    }

    /**
     * GLSL 保留字：`input` / `output` 这类标识符会让 `MATC` 静默丢掉整份材质。
     *
     * 2026-11-28 实测：`float input = …` 之后 `spatialbundle.exe pack` 退出码 0、
     * bundle 里没有这个材质 —— 只有 `--log-level debug` 才能看到 `'input' : Reserved word`。
     */
    @Test
    fun `不许使用GLSL保留字做局部变量`() {
        val text = source()
        val forbidden = listOf("float input", "float output", "vec3 input", "vec3 output")
        for (token in forbidden) {
            assertTrue("着色器里出现保留字：$token（会让整份材质被静默丢弃）", !text.contains(token))
        }
    }

    /** 入口函数的形参顺序是端口的顺序：Kotlin 侧按 `CustomFunction_Default_1..10` 逐个写。 */
    @Test
    fun `入口必须有十个可写端口_前一个是连线`() {
        val text = source()
        val entry = Regex("""void\s+cloudDome\s*\(""").find(text)
        assertTrue("必须存在 `void cloudDome(` 入口", entry != null)
        // 10 个参数 = objPos + 9 个可写端口（sunDirLocal … debugMode）
        assertTrue("入口参数数量与端口表对不上", text.contains("float debugMode"))
        assertTrue("入口必须输出 colorOut", text.contains("out vec3 colorOut"))
    }

    /**
     * 离线云面积模型（`tools/emulator/cloud_layer_area_model.py`）必须与着色器**逐项同值**。
     *
     * ## 为什么这条单独立锁（BUG-0221）
     *
     * 这个模型是"不进模拟器就能算云面积"的唯一手段（改一个指数跑一遍，看面积落在哪），
     * 它逐行复刻着色器的密度链，常量是**人手抄的第二份**。2026-11-28 实测漂了：
     * 着色器已把 `CD_COVERAGE_GAMMA` 改成 1.21，模型还停在 0.94 ——
     * 模型的**相对结论**（"调大这个指数会让面积变小"）仍然对，但**绝对数字**全错，
     * 用它反解出来的指数会把云量标定到别的窗口上。这正是第五次标定没达标的原因之一。
     *
     * `CloudDomeShaderParityTest` 其余用例锁的是"GLSL ↔ Kotlin"，这条锁"GLSL ↔ Python"。
     * 三层参数（高度 / 厚度 / 密度 / 形状 / 细节 / 滤宽 / 份额）也一并比对。
     */
    @Test
    fun `离线面积模型常量必须与着色器逐项同值`() {
        val model = File("../tools/emulator/cloud_layer_area_model.py")
        assertTrue("面积模型必须存在：${model.absolutePath}", model.isFile)
        val text = model.readText()

        // ── 标量常量：`CD_X = F32(1.21)` 与着色器 `const float CD_X = 1.21;` 同值 ──
        val modelConstants =
            Regex("""(?m)^CD_([A-Z0-9_]+)\s*=\s*F32\(\s*([-0-9.eE+]+)\s*\)""")
                .findAll(text)
                .associate { match -> "CD_${match.groupValues[1]}" to match.groupValues[2].toDouble() }
        val shaderConstants = constants()

        // 这几个是"云量标定"的核心，缺任何一个都说明模型被改残了
        val essential =
            listOf(
                "CD_COVERAGE_GAMMA",
                "CD_WEATHER_GAMMA",
                "CD_SHAPE_GAMMA",
                "CD_GAP_GATE_LOW",
                "CD_GAP_GATE_HIGH",
                "CD_WEATHER_CONTRAST",
                "CD_SIGMA_PER_DENSITY",
                // 竖向形态（2026-11-28）：模型也必须有这四项，否则"水平底面 / 顶面"
                // 的复现判据会悄悄退回一刀切版本
                "CD_BASE_TAPER",
                "CD_TOP_TAPER",
                "CD_BASE_WOBBLE_FRACTION",
                "CD_TOP_WOBBLE_FRACTION",
            )
        for (name in essential) {
            val actual = modelConstants[name]
            assertTrue("面积模型里找不到 $name（模型的密度链必须与着色器同名）", actual != null)
            val shaderValue = floatConstant(name)
            assertEquals("$name 在着色器与面积模型之间不一致：两边必须同时改", shaderValue, actual!!, 1e-9)
        }

        // 其余同名常量也一并比对（含 CD_LOW_BOTTOM_M 这类被模型另起的名字则跳过）
        for ((name, shaderValue) in shaderConstants) {
            val actual = modelConstants[name] ?: continue
            assertEquals("$name 在着色器与面积模型之间不一致", shaderValue.toDouble(), actual, 1e-9)
        }

        // ── 三层参数：`LOW = dict(bottom=750.0, thickness=650.0, ...)` ──
        val fields =
            mapOf(
                "bottom" to "BOTTOM_M",
                "thickness" to "THICKNESS_M",
                "density" to "DENSITY",
                "shape_amount" to "SHAPE",
                "detail_amount" to "DETAIL",
                "filter" to "FILTER",
                "share" to "COVERAGE_SCALE",
            )
        for (layer in listOf("LOW", "MID", "HIGH")) {
            val line =
                Regex("""(?m)^$layer\s*=\s*dict\((.*)\)""").find(text)?.groupValues?.get(1)
                    ?: error("面积模型里找不到 $layer = dict(...) 这一行")
            for ((pythonField, shaderSuffix) in fields) {
                val raw =
                    Regex("""$pythonField\s*=\s*([-0-9.eE+]+)""").find(line)?.groupValues?.get(1)
                        ?: error("$layer 的 $pythonField 缺失")
                val shaderValue = floatConstant("CD_${layer}_$shaderSuffix")
                assertEquals(
                    "$layer.$pythonField 与 CD_${layer}_$shaderSuffix 不一致（面积模型会算错层）",
                    shaderValue,
                    raw.toDouble(),
                    1e-9,
                )
            }
        }
    }

    /**
     * 高光必须走**肩部**，不许退回硬夹（2026-11-29 负责人反馈「云白得发光、没有颜色梯度」）。
     *
     * 硬夹 `min(x, cap)` 把 1.0 与 3.0 画成同一个值：机上实测 27% 的天空像素 ≥250、
     * 厚云亮度 p5–p95 只有 24 级。肩部（[cdHighlightShoulder]）在拐点处保持斜率 1，
     * 高处按指数逼近上限，所以梯度"压缩但不消失"。
     */
    @Test
    fun `云穹顶输出必须走高光肩部而不是硬夹`() {
        val text = source()
        assertTrue("必须定义肩部函数 cdHighlightShoulder(", text.contains("vec3 cdHighlightShoulder("))
        assertTrue(
            "surfaceSky 里不许再出现 `min(cloudRadiance, vec3(CD_MAX_SCATTER))` 这种硬夹",
            !text.contains("min(cloudRadiance, vec3(CD_MAX_SCATTER))"),
        )
        val knee = floatConstant("CD_HIGHLIGHT_KNEE")
        val cap = floatConstant("CD_MAX_SCATTER")
        assertTrue("拐点必须低于上限：knee=$knee cap=$cap", knee < cap)
        // 拐点太低会把云核一起压暗（云退回灰纱），太高则 1.0 附近仍近似线性、夹平照旧。
        assertTrue("拐点必须落在 0.45–0.70（现在是 $knee）", knee in 0.45..0.70)
        assertTrue("上限必须仍在 0.85–0.95（现在是 $cap）", cap in 0.85..0.95)
    }

    /**
     * 云内起伏的参照点必须落在**加权中位数**附近（2026-11-29 实测）。
     *
     * `relativeDensity` = 包络 × 空隙门控 × 剖面。门控把 ≤`CD_GAP_GATE_LOW` 的本体压成 0，
     * 但剖面（0.25–1.0）会把幸存样本再乘下去，所以参照点**不能**直接取门控下限。
     * 用 `tools/debug/cloud_relief_stats.py` 量加权分布（三层 p50 = 0.44、p75 = 0.64）。
     *
     * 锁的是"参照点落在分布的中间"：低于 0.30 时 `1 + (relief − MID) × gain` 会让
     * 3/4 的样本越过上限（云核被同一个系数乘 ⇒ 均匀白板）；高于 0.70 时又会让
     * 大半样本撞下限（云整体压暗成灰纱）。
     */
    @Test
    fun `云内起伏的参照点必须落在实测中位数附近`() {
        val mid = floatConstant("CD_RELIEF_MID")
        val gain = floatConstant("CD_RELIEF_GAIN")
        val min = floatConstant("CD_RELIEF_MIN")
        val max = floatConstant("CD_RELIEF_MAX")
        assertTrue("MID 必须落在 0.30–0.70（现在是 $mid，实测中位数 0.44）", mid in 0.30..0.70)
        assertTrue("增益必须 > 0（现在是 $gain）", gain > 0.0)
        assertTrue("上下限必须关于 1 对称地夹住（$min / $max）", min < 1.0 && max > 1.0)
    }

    /**
     * 云核埋深只许"压太阳、抬天光"，且阈值有序（2026-11-29）。
     *
     * 反过来的话（SHADE > 1）云越厚越亮，与真实积云"顶亮底暗"相反；阈值反向则
     * `smoothstep` 的 edge0 > edge1（GLSL 未定义）。
     */
    @Test
    fun `云核埋深必须压太阳抬天光且阈值有序`() {
        val low = floatConstant("CD_CORE_BURIED_LOW")
        val high = floatConstant("CD_CORE_BURIED_HIGH")
        val shade = floatConstant("CD_CORE_BURIED_SHADE")
        val ambient = floatConstant("CD_CORE_BURIED_AMBIENT")
        assertTrue("阈值必须有序：LOW=$low < HIGH=$high", low < high)
        assertTrue("埋深必须压太阳份额（SHADE=$shade < 1）", shade < 1.0 && shade > 0.5)
        assertTrue("埋深必须抬天光份额（AMBIENT=$ambient ≥ 1）", ambient >= 1.0 && ambient <= 2.5)
    }
}
