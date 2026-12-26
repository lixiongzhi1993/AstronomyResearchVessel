package com.spacetraveler.surface.gpu

import com.spacetraveler.surface.adapter.EarthDemTexture
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 两份行星表面着色器（真机版 / 模拟器版）的**镜像一致性锁**。
 *
 * ## 为什么要锁
 *
 * 本项目有两条绘制路径，共用同一套观感参数：
 *
 * | 文件 | 用在哪 | 种子 |
 * | --- | --- | --- |
 * | `planetSurface.glsl` | 真机 / 生产 | 64 位模拟种子（4 × 16 位端口） |
 * | `planetSurfaceLite.glsl` | 模拟器 | 32 位精简版 |
 *
 * 两份是**人手镜像**的：内核不同（fBm 次数、噪声函数），但观感常量、水陆混合结构、
 * 调试分支必须一致。否则「模拟器上调好的画面，装到真机上就不是那个样子」——
 * 而这类偏差**编译不报错、模拟器上也看不出来**，只能靠这条测试在 JVM 上先炸。
 *
 * ## 锁到的历史缺陷
 *
 * - **BUG-0120**：法线方向漏减 `centerStage`，导致贴边雾整盘铺满。
 *   两份都必须是 `hitStage - centerStage`，且不许再出现 `dot(hitStage, …)`。
 * - **BUG-0121**：水深按整体高程振幅归一化，海陆过渡被压成 2% 区间，海岸成橙褐泥滩。
 *   两份都必须是米制 `depthM = max(-height, 0.0)` + 指数吸收常量。
 *
 * ## 读文件的方式
 *
 * Gradle 单测的工作目录是模块根（`app/`），着色器在兄弟模块里，
 * 所以路径以 `../editor-asset/...` 开头（与 `SurfaceViewPreviewTest` 读 `../artifacts/` 同一约定）。
 * 文件缺失时直接失败：宁可构建红，也不要悄悄跳过。
 */
class PlanetSurfaceShaderParityTest {

    /** 着色器源目录（相对 `app/` 模块根）。 */
    private val sourceDirectory =
        File("../editor-asset/src/main/res3d/probe/Sources/Assets")

    /** 真机 / 生产版。 */
    private val production = File(sourceDirectory, "planetSurface.glsl")

    /** 模拟器版。 */
    private val lite = File(sourceDirectory, "planetSurfaceLite.glsl")

    /** 读一份着色器源码；文件不存在就直接判失败。 */
    private fun sourceOf(file: File): String {
        assertTrue("着色器文件必须存在：${file.absolutePath}", file.isFile)
        return file.readText()
    }

    /**
     * 抽出 `const float PS_X = <数>;` 与 `const vec3 PS_X = vec3(…);` 的全部定义。
     *
     * @return 常量名 → 原样字面量（浮点与 vec3 用同一个字符串比较，够用且不受格式化影响）
     */
    private fun constantLiterals(source: String): Map<String, String> {
        val pattern = Regex(
            """const\s+(?:float|vec3)\s+(PS_[A-Z0-9_]+)\s*=\s*([^;]+);""",
        )
        return pattern.findAll(source).associate { match ->
            match.groupValues[1] to match.groupValues[2].trim()
        }
    }

    /**
     * 观感常量必须同名同值。
     *
     * 只比较**两份都有的**常量：真机版多出的 `PS_FBM_MEAN` / `PS_RIDGED_SIGMA` 等
     * 属于内核统计量（模拟器版用更少的八度，不需要），刻意保留差异。
     * 但水陆混合、光照、雾、雪线、岩石这几组**必须**两边都在，缺一个都说明镜像漏了。
     */
    @Test
    fun `两份着色器的观感常量同名同值`() {
        val product = constantLiterals(sourceOf(production))
        val simplified = constantLiterals(sourceOf(lite))

        // 这些常量参与"看得见的画面"，两份都必须有。
        val required = listOf(
            "PS_WATER_ABSORPTION_M",
            "PS_FOAM_DEPTH_M",
            "PS_SEABED_ALBEDO",
            "PS_DETAIL_STRENGTH",
            "PS_DETAIL_CELLS_COARSE",
            "PS_DETAIL_CELLS_MEDIUM",
            "PS_DETAIL_CELLS_FINE",
            "PS_ROCK_SLOPE_START",
            "PS_ROCK_SLOPE_FULL",
            "PS_ROCK_BRIGHTNESS",
            "PS_ROCK_DESATURATE",
            "PS_PEAK_START",
            "PS_PEAK_FULL",
            "PS_PEAK_MIX",
            "PS_TERMINATOR_START",
            "PS_TERMINATOR_FULL",
            "PS_LIMB_HAZE_START",
            "PS_LIMB_HAZE_FULL",
            "PS_LIMB_HAZE_MAX",
            "PS_DIFFUSE",
            "PS_AMBIENT_WITH_ATMOSPHERE",
            "PS_AMBIENT_AIRLESS",
            "PS_TAU",
            // 云层：四条同心壳 + 五档频带的像素判据、鼓包量化、云影强度都必须两份同值，
            // 否则 T1（lite）切到 T2（生产版）时云会突然换高度、换厚薄、换颗粒。
            "PS_CLOUD_SHADOW_STRENGTH",
            "PS_CLOUD_EDGE_SOFTNESS",
            "PS_CLOUD_CLEAR_MAX",
            "PS_CLOUD_BAND_PRESENCE_MIN_PX",
            "PS_CLOUD_BAND_PRESENCE_FULL_PX",
            "PS_CLOUD_BAND_PARTICLE_FADE_PX",
            "PS_CLOUD_BAND_PARTICLE_GONE_PX",
            "PS_CLOUD_SHELL_GAP_MIN_PX",
            "PS_CLOUD_SHELL_GAP_FULL_PX",
            "PS_CLOUD_PUFF_NOISE_LOW",
            "PS_CLOUD_PUFF_NOISE_HIGH",
            // 天空 v2（BUG-0137）：高度衰减 + Rayleigh/Mie。两份必须同值，
            // 否则模拟器调好的天光到真机上会换一个颜色 / 换一个"多高算太空"。
            "PS_SKY_SCALE_HEIGHT_M",
            "PS_SKY_MIN_COS",
            "PS_SKY_TAU_RAYLEIGH",
            "PS_SKY_TAU_MIE",
            "PS_SKY_MIE_G",
            "PS_SKY_GAIN_RAYLEIGH",
            "PS_SKY_GAIN_MIE",
            "PS_SKY_HAZE_MIX",
            "PS_SKY_NIGHT_FLOOR",
            "PS_SKY_SUN_TINT_MIX",
            // 夜空 v1（BUG-0137 §11）：星点与气辉。两份必须同值，
            // 否则"模拟器上数得出的星"到真机会换密度、换亮度、换气辉高度。
            "PS_STAR_CELLS",
            "PS_STAR_DENSITY",
            "PS_STAR_SHARPNESS",
            "PS_STAR_GAIN",
            "PS_STAR_HORIZON_FADE",
            "PS_STAR_MIN_MAGNITUDE",
            "PS_STAR_TINT",
            "PS_AIRGLOW_STRENGTH",
            "PS_AIRGLOW_FALLOFF",
            "PS_AIRGLOW_TINT",
            // 太阳盘外形（V7，2026-11-28）：三带必须读同一条曲线，否则换带时"太阳的形状"会变
            // （BUG-0168 的角径跳变就是这个形状不一致的表现）。
            "PS_SUN_HALO_SCALE",
            "PS_SUN_LIMB_DARKENING",
            "PS_SUN_RIM_START",
            "PS_SUN_GLOW_EDGE",
            "PS_SUN_GAIN",
        )
        for (name in required) {
            assertTrue("真机版缺少常量 $name", product.containsKey(name))
            assertTrue("模拟器版缺少常量 $name（镜像漏了）", simplified.containsKey(name))
            assertEquals(
                "常量 $name 两份数值不一致：真机 ${product[name]} vs 模拟器 ${simplified[name]}",
                product.getValue(name),
                simplified.getValue(name),
            )
        }
    }

    /**
     * BUG-0120 回归锁：法线必须是**天体中心相对**的，不是眼睛相对。
     *
     * `hitStage` 是眼睛相对的命中点（`rayStage * tHit`），而球面法线要减掉球心。
     * 漏减一次，3R 距离处法线偏 ~19°，整盘都落进贴边雾区间。
     */
    @Test
    fun `法线按天体中心相对计算`() {
        for (file in listOf(production, lite)) {
            val source = sourceOf(file)
            assertTrue(
                "${file.name} 必须用 hitStage - centerStage 求球面方向（BUG-0120）",
                source.contains("hitStage - centerStage"),
            )
            assertFalse(
                "${file.name} 又出现了 dot(hitStage, …) 的旧写法（BUG-0120 复现）",
                source.contains("dot(hitStage"),
            )
        }
    }

    @Test
    fun `轨道海陆边界只取外观场且近地恢复米制水面`() {
        for (file in listOf(production, lite)) {
            val source = sourceOf(file)
            assertTrue("${file.name} 冷加载海岸必须使用扰动后的外观场", source.contains("psBiome(tone * 2.0 - 1.0, seaLevel01"))
            assertTrue("${file.name} 轨道视图不能用接触高度覆盖海岸", source.contains("orbital < 1.0 && heightRatio < seaRatio"))
            assertTrue("${file.name} 近地水面需要连续过渡", source.contains("mix(ocean, shaded, orbital)"))
        }
    }

    /**
     * BUG-0121 回归锁：水深必须以**米**为单位，不能再按高程振幅归一化。
     *
     * 振幅约 12 000 m，按振幅归一化会把 200 m 的水深压进 1.7% 的区间，
     * 整个大陆架停在"半水半陆"的混合比例上，海岸变成橙褐色泥滩。
     */
    @Test
    fun `水深按米计算而不是按振幅归一化`() {
        for (file in listOf(production, lite)) {
            val source = sourceOf(file)
            assertTrue(
                "${file.name} 必须用米制水深 depthM = max(-height, 0.0)（BUG-0121）",
                source.contains("depthM = max(-height, 0.0)"),
            )
            assertTrue(
                "${file.name} 必须用 PS_WATER_ABSORPTION_M 做指数吸收（BUG-0121）",
                source.contains("PS_WATER_ABSORPTION_M"),
            )
            assertFalse(
                "${file.name} 又出现了按振幅归一化的水深（BUG-0121 复现）",
                source.contains("(seaRatio - heightRatio) / (seaRatio + 1.0)"),
            )
        }
    }

    /**
     * 调试分支必须两份都有 1–9（P2 的 20 / 21 另由 [P2 的两档 DEM 调试分支在两份着色器里都能走到] 锁）。
     *
     * 调试模式是排查画面的唯一手段：某一版少一个分支，就意味着"另一半设备上无法取证"，
     * 而缺分支时着色器**照常编译、照常出图**（只是永远走不进那个模式）。
     * 模式 0 是正常出图（无分支），所以只断言 1–9。
     *
     * ⚠️ 已知镜像缺口（未在本轮处理，见 ADR-0024 §12）：10–19 两版档位语义并不完全一致，
     * 例如 15 在生产版是"视线基读数"、在 Lite 版是"每像素视线方向"，16（眼→球心）只在
     * Lite 版存在。它们都是调试档、不进产品画面，所以不放进 1–9 的硬锁。
     */
    @Test
    fun `两份着色器都有 1 到 9 号调试分支`() {
        for (file in listOf(production, lite)) {
            val source = sourceOf(file)
            for (mode in 1..9) {
                val lowBound = mode - 0.5
                val highBound = mode + 0.5
                val marker = "debugMode > $lowBound && debugMode < $highBound"
                assertTrue(
                    "${file.name} 缺少 $mode 号调试分支（找「$marker」）",
                    source.contains(marker),
                )
            }
        }
    }

    /**
     * P2（ADR-0024 §4）的两档 DEM 调试分支：两份都必须有，且都必须读 `probeDemColor`。
     *
     * | 档 | 输出 | 判据 |
     * | --- | --- | --- |
     * | 20 | `probeDemColor.r` 原样 | 能认出大陆 / 海盆；出现 8 条灰带 = 运行时贴图没换上 |
     * | 21 | `probeDemColor.r * 0.5` | 整幅比 20 暗一半 = 采样值是线性/直接读数，没有再做 sRGB 解码 |
     *
     * 缺这两档时画面**照常出图**，只是没法回答"高程贴图到底进来没有"，所以单独锁住。
     */
    @Test
    fun `P2 的两档 DEM 调试分支在两份着色器里都能走到`() {
        for (file in listOf(production, lite)) {
            val source = sourceOf(file)
            assertTrue(
                "${file.name} 缺少 20 号 DEM 灰度分支",
                source.contains("debugMode > 19.5 && debugMode < 20.5"),
            )
            assertTrue(
                "${file.name} 缺少 21 号 DEM 灰度 ×0.5 标定分支",
                source.contains("debugMode > 20.5 && debugMode < 21.5"),
            )
            assertTrue(
                "${file.name} 的 20 / 21 档必须读 probeDemColor（P2 的贴图连线端口）",
                Regex("""vec3\(probeDemColor\.r\)""").containsMatchIn(source),
            )
            assertTrue(
                "${file.name} 的 21 档必须输出 probeDemColor.r * 0.5（否则没法判断传输曲线）",
                Regex("""vec3\(probeDemColor\.r\s*\*\s*0\.5\)""").containsMatchIn(source),
            )
            assertTrue(
                "${file.name} 缺少 22 号整幅 DEM 预览分支",
                source.contains("debugMode > 21.5 && debugMode < 22.5"),
            )
            assertTrue(
                "${file.name} 的 22 档必须读 probeDemMapColor（整幅预览的连线端口）",
                Regex("""vec3\(probeDemMapColor\.r\)""").containsMatchIn(source),
            )
        }
    }

    /**
     * P3 · N1（ADR-0024 §14）：四向邻域采样的**偏移量必须是「一个纹素」**，且方向不能反。
     *
     * 为什么必须锁：2026-11-20 第一版把偏移取成 `足迹 × 1.5`（60–96 m），换算到 uv 是 1e-5 量级，
     * 四次采样全部落回中心纹素 ⇒ 法线完全变平（`debug 23` 满屏恒灰 188），而**编译与出图都正常**，
     * 只有对着图看灰度才发现。所以这里用两条互相独立的算式互相咬合：
     *
     * | 量 | 来源 | 必须等于 |
     * | --- | --- | --- |
     * | uv 偏移 Δu / Δv | Kotlin `1.0 / HEIGHT_TEXTURE_WIDTH/HEIGHT` | 2048 / 1024 的倒数 |
     * | 坡度分母的角步长 | GLSL `PS_DEM_TEXEL_LON/LAT_RAD` | 2π/2048、π/1024（≈ 0.0030680） |
     *
     * 两者必须描述**同一个纹素**：改分辨率只改一处就会让坡度整体缩放（法线变得过陡或过平），
     * 而画面仍然"有明暗"，看不出错。
     *
     * 方向也一并锁：等距柱状图的 v 随纬度**减小而增大**（`DemV = 0.5 − lat/π`），
     * 所以北邻是 `v − Δv`、南邻是 `v + Δv`；东邻是 `u + Δu`、西邻是 `u − Δu`。
     * 写反不会报错，只会让光照方向反掉（坡的亮面跑到背光侧）。
     */
    @Test
    fun `P3 的四向邻域偏移是一个 DEM 纹素且方向不反`() {
        val surface = File("src/main/java/com/spacetraveler/surface/adapter/PlanetSurfaceShaderSurface.kt")
        assertTrue("找不到适配层：${surface.absolutePath}", surface.isFile)
        val surfaceText = surface.readText()

        // ① uv 偏移：必须由贴图尺寸推导，不许出现手写常数（改分辨率时只能改一处）。
        assertTrue(
            "Δu 必须由贴图宽度推导：1.0 / EarthDemTexture.HEIGHT_TEXTURE_WIDTH",
            Regex("""val\s+demUvOffsetU\s*=\s*1\.0\s*/\s*EarthDemTexture\.HEIGHT_TEXTURE_WIDTH""")
                .containsMatchIn(surfaceText),
        )
        assertTrue(
            "Δv 必须由贴图高度推导：1.0 / EarthDemTexture.HEIGHT_TEXTURE_HEIGHT",
            Regex("""val\s+demUvOffsetV\s*=\s*1\.0\s*/\s*EarthDemTexture\.HEIGHT_TEXTURE_HEIGHT""")
                .containsMatchIn(surfaceText),
        )

        // ② 坡度分母的角步长：必须是一个纹素对应的弧度。
        for (file in listOf(production, lite)) {
            val source = sourceOf(file)
            val declared = Regex("""PS_DEM_TEXEL_(?:LON|LAT)_RAD\s*=\s*([0-9.]+)""")
                .findAll(source)
                .map { it.groupValues[1].toDouble() }
                .toList()
            assertEquals("${file.name} 必须同时声明经纬两个纹素角步长", 2, declared.size)
            val expectedLongitude = 2.0 * Math.PI / EarthDemTexture.HEIGHT_TEXTURE_WIDTH
            val expectedLatitude = Math.PI / EarthDemTexture.HEIGHT_TEXTURE_HEIGHT
            assertTrue(
                "${file.name} 的经向纹素角步长必须≈2π/2048=${"%.7f".format(expectedLongitude)}（给的是 $declared）",
                Math.abs(declared[0] - expectedLongitude) < 1e-6,
            )
            assertTrue(
                "${file.name} 的纬向纹素角步长必须≈π/1024=${"%.7f".format(expectedLatitude)}（给的是 $declared）",
                Math.abs(declared[1] - expectedLatitude) < 1e-6,
            )
        }

        // ③ 方向：北 = v 减、南 = v 加、东 = u 加、西 = u 减（两份材质各一套）。
        val scene = File("../editor-asset/src/main/res3d/probe/Sources/Scenes/PlanetSurfaceScene.usda")
        assertTrue("找不到场景文件：${scene.absolutePath}", scene.isFile)
        val sceneText = scene.readText()
        for (material in listOf("PlanetSurface/PlanetSurfaceMaterial", "PlanetSurfaceLite/PlanetSurfaceLiteMaterial")) {
            val directions = listOf(
                Triple("DemUEast", "ND_add_float", "DemUvOffsetU"),
                Triple("DemUWest", "ND_subtract_float", "DemUvOffsetU"),
                Triple("DemVNorth", "ND_subtract_float", "DemUvOffsetV"),
                Triple("DemVSouth", "ND_add_float", "DemUvOffsetV"),
            )
            for ((node, operator, offsetNode) in directions) {
                assertTrue(
                    "$material/$node 必须是 $operator 并接 $offsetNode（方向反了光照会反过来）",
                    Regex(
                        """def Shader "$node"\s*\{[^}]*info:id = "$operator"[^}]*inputs:in2\.connect = </Root/$material/$offsetNode\.outputs:out>""",
                        RegexOption.DOT_MATCHES_ALL,
                    ).containsMatchIn(sceneText),
                )
            }
        }
    }

    /**
     * BUG-0123 着色器侧回归锁：模拟器 Lite 版的高频项必须用锚点相对坐标。
     *
     * `psLandDetail` 与 `psWaveNormal` 的采样坐标随足迹变小而放大（`direction × (R/λ)`），
     * 贴地时 k 涨到 1e6–1e8，float32 没有小数位 ⇒ 满屏随机噪声。改锚点相对
     * （`hitLocalBody / 格宽`）后量级 ≤ 视距，足迹小到 1 m 也安全。
     * 真机版仍走 `pixelsPerRadian`（它门槛 64 m，k 最大 3.3e4，本就安全）；
     * 真机版加段到 21 m 以下时再一起改锚点相对。
     */
    @Test
    fun `Lite 版高频项用锚点相对坐标`() {
        val source = sourceOf(lite)
        assertTrue("Lite 版必须有锚点相对坐标 hitLocalBody（BUG-0123）", source.contains("hitLocalBody"))
        assertFalse(
            "Lite 版不许再用 direction × (R/λ) 的旧细节采样 pixelsPerRadian（BUG-0123 复现）",
            source.contains("pixelsPerRadian"),
        )
        assertFalse(
            "Lite 版不许再用 dot(direction, east) × radiusM 的旧波浪采样（BUG-0123 复现）",
            source.contains("dot(direction, east) * radiusM"),
        )
    }

    /**
     * 临边大气散射色必须是**端口**，不能写回常量（2026-11-18 缺陷）。
     *
     * 原来的 `const vec3 PS_HAZE_COLOR = vec3(0.42, 0.56, 0.80)` 是地球蓝：
     * 火星整圈临边、以及 T2 窗面里贴着地平线的那一条都发蓝，与已经改成锈红的地面撞色。
     * 现在颜色按气候档从 `hazeColor` 端口进来，两条链要一起锁：
     *
     * | 链 | 断言 |
     * | --- | --- |
     * | 两份 `.glsl` | 主函数有 `vec3 hazeColor`（在 `out vec3 colorOut` 之前）、`psApplyLimbHaze` 多一个同名形参、不再出现 `PS_HAZE_COLOR` 常量 |
     * | `.usda` | 两份材质都有 `float3 inputs:Default_32`，输出改名 `outputs:Default_35`（P0 / P1 各多一个连线输入）并接到 `UnlitSurface` |
     * | Kotlin | `PARAMETER_HAZE_COLOR` 指向 `CustomFunction_Default_32` |
     *
     * 2026-11-20 更新：P0 在 `hazeColor` 之后追加了 `vec3 probeTexColor`（贴图**连线**端口，
     * 不是参数），P1 又追加了 `vec3 probeUvColor`（节点图算 uv 的连线端口）。所以
     * "`hazeColor` 紧跟 `out vec3 colorOut`"这条断言要放宽成"两者之间只允许这两个探针端口"。
     * 端口顺序仍然锁死，写错一位会画错画面。
     */
    @Test
    fun `临边大气散射色走端口而不是常量`() {
        for (file in listOf(production, lite)) {
            val source = sourceOf(file)
            assertFalse(
                "${file.name} 又出现了写死的大气散射色 PS_HAZE_COLOR（火星临边会被染蓝）",
                source.contains("PS_HAZE_COLOR"),
            )
            assertTrue(
                "${file.name} 的主函数必须在 colorOut 之前接收 vec3 hazeColor、六个探针端口、demRealElevation 开关（P3）、" +
                    "五个地貌槽（P2-B5b）、V1 的云带 / 天空光学三端口、日盘角径、皮肤图集和表面光学端口",
                Regex(
                    """vec3\s+hazeColor\s*,\s*vec3\s+probeTexColor\s*,\s*vec3\s+probeUvColor\s*,\s*vec3\s+probeDemColor\s*,\s*vec3\s+probeDemMapColor\s*,\s*vec3\s+probeDemNorth\s*,\s*vec3\s+probeDemSouth\s*,\s*vec3\s+probeDemEast\s*,\s*vec3\s+probeDemWest\s*,\s*float\s+demRealElevation\s*,\s*vec3\s+probeAlbedoColor\s*,\s*vec3\s+landformCraterLarge\s*,\s*vec3\s+landformCraterSmall\s*,\s*vec3\s+landformCanyon\s*,\s*vec3\s+landformVolcano\s*,\s*vec3\s+landformDune\s*,\s*vec3\s+cloudDeck\s*,\s*vec3\s+cloudDeckEdge\s*,\s*vec3\s+ozoneTau\s*,\s*float\s+sunHalfAngleDeg\s*,(?:\s|//[^\n]*\n)*float\s+skinAtlas\s*,\s*vec3\s+surfaceOptics\s*,\s*out\s+vec3\s+colorOut""",
                ).containsMatchIn(source),
            )
            assertTrue(
                "${file.name} 的 psApplyLimbHaze 必须多一个 vec3 hazeColor 形参",
                Regex("""psApplyLimbHaze\([^)]*vec3\s+hazeColor\s*\)""").containsMatchIn(source),
            )
        }

        val scene = File("../editor-asset/src/main/res3d/probe/Sources/Scenes/PlanetSurfaceScene.usda")
        assertTrue("找不到场景文件：${scene.absolutePath}", scene.isFile)
        val sceneText = scene.readText()
        assertEquals(
            "两份材质的 hazeColor 端口都要声明成 float3（vec3 对应）",
            2,
            Regex("""float3\s+inputs:Default_32\b""").findAll(sceneText).count(),
        )
        assertEquals(
            "输出端口必须顺延到 Default_54，53 为熔融、金属和散射参数",
            2,
            Regex("""color3f\s+outputs:Default_54\b""").findAll(sceneText).count(),
        )
        assertEquals(
            "UnlitSurface 必须接到 Default_54",
            2,
            sceneText.split("CustomFunction.outputs:Default_54").size - 1,
        )
        assertEquals(
            "两个材质的光学参数端口必须一致", 2,
            sceneText.split("float3 inputs:Default_53 = (0, 0, 1)").size - 1,
        )
        assertEquals(
            "两份材质都要有 P1b 的皮肤图集开关端口 float inputs:Default_52（连线到 SkinAtlas 节点）",
            2,
            Regex("""float\s+inputs:Default_52\.connect\s*=\s*</Root/[^>]*/SkinAtlas\.outputs:out>""").findAll(sceneText).count(),
        )
        assertEquals(
            "两份材质都要有 V7 的日盘角径端口 float inputs:Default_51（标量、未接线、默认 1 AU）",
            2,
            Regex("""float\s+inputs:Default_51\s*=""").findAll(sceneText).count(),
        )
        assertEquals(
            "USDA 的 Default_51 默认值必须等于 Kotlin 的 1 AU 兜底值 0.26644（漏传时两边画同一个大小）",
            2,
            Regex("""float\s+inputs:Default_51\s*=\s*0\.26644""").findAll(sceneText).count(),
        )
        assertEquals(
            "两份材质都要有 V1 的三个参数端口 float3 inputs:Default_48..50（每档 3 × 2 = 6）",
            listOf(48 to 2, 49 to 2, 50 to 2),
            listOf(48, 49, 50).map { index ->
                index to Regex("""float3\s+inputs:Default_$index\b""").findAll(sceneText).count()
            },
        )
        assertEquals(
            "V1 的三个端口必须是**参数**（未接线，地球档默认值）而不是连线",
            6,
            Regex("""float3\s+inputs:Default_(?:48|49|50)\s*=""").findAll(sceneText).count(),
        )
        assertEquals(
            "两份材质都要有 P2-B5b 的五个地貌参数端口 float3 inputs:Default_43..47（每档 5 × 2 = 10）",
            listOf(43 to 2, 44 to 2, 45 to 2, 46 to 2, 47 to 2),
            listOf(43, 44, 45, 46, 47).map { index ->
                index to Regex("""float3\s+inputs:Default_$index\b""").findAll(sceneText).count()
            },
        )
        assertEquals(
            "地貌槽必须是**参数**（未接线，默认 0）而不是连线：写 `float3 inputs:Default_43 = (0, 0, 0)`",
            10,
            Regex("""float3\s+inputs:Default_4[3-7]\s*=\s*\(0,\s*0,\s*0\)""").findAll(sceneText).count(),
        )
        assertEquals(
            "两份材质都要有 P3 的四个邻域连线端口 color3f inputs:Default_37..40（声明 + 连线各一次 ⇒ 每档 4）",
            listOf(37 to 4, 38 to 4, 39 to 4, 40 to 4),
            listOf(37, 38, 39, 40).map { index ->
                index to Regex("""color3f\s+inputs:Default_$index\b""").findAll(sceneText).count()
            },
        )
        assertEquals(
            "四个邻域采样节点的输出必须各自连到 Default_37..40（P3：法线要四向高程）",
            listOf(
                "DemNorthImage.outputs:out" to 2,
                "DemSouthImage.outputs:out" to 2,
                "DemEastImage.outputs:out" to 2,
                "DemWestImage.outputs:out" to 2,
            ),
            listOf(
                "DemNorthImage.outputs:out",
                "DemSouthImage.outputs:out",
                "DemEastImage.outputs:out",
                "DemWestImage.outputs:out",
            ).map { token -> token to (sceneText.split(token).size - 1) },
        )
        assertEquals(
            "两份材质都要有 P0 的贴图连线端口 color3f inputs:Default_33（声明 + 连线各一次 ⇒ 4）",
            4,
            Regex("""color3f\s+inputs:Default_33\b""").findAll(sceneText).count(),
        )
        assertEquals(
            "两份材质都要有 P1 的 uv 连线端口 color3f inputs:Default_34（声明 + 连线各一次 ⇒ 4）",
            4,
            Regex("""color3f\s+inputs:Default_34\b""").findAll(sceneText).count(),
        )
        assertEquals(
            "节点图算的 uv 必须经连线进 Default_34（不是参数）",
            2,
            sceneText.split("DemUvColor.outputs:out").size - 1,
        )
        assertEquals(
            "ProbeImage 的 color3f 输出必须连到 Default_33（不是参数、是连线）",
            2,
            sceneText.split("ProbeImage.outputs:out").size - 1,
        )
        assertEquals(
            "两份材质都要有 P2 的 DEM 贴图连线端口 color3f inputs:Default_35（声明 + 连线各一次 ⇒ 4）",
            4,
            Regex("""color3f\s+inputs:Default_35\b""").findAll(sceneText).count(),
        )
        assertEquals(
            "DEM 采样节点的 color3f 输出必须连到 Default_35（P2：高程量进着色器）",
            2,
            sceneText.split("DemElevationImage.outputs:out").size - 1,
        )
        assertEquals(
            "两份材质都要有 P2 的整幅预览连线端口 color3f inputs:Default_36（声明 + 连线各一次 ⇒ 4）",
            4,
            Regex("""color3f\s+inputs:Default_36\b""").findAll(sceneText).count(),
        )
        assertEquals(
            "整幅 DEM 预览节点必须连到 Default_36（debug 22 读它）",
            2,
            sceneText.split("DemMapPreview.outputs:out").size - 1,
        )
        assertEquals(
            "两份材质各八个 ND_image_color3 采样节点（P0 探针 + P2 物理 uv + P2 整幅预览 + P3 四向邻域 + P2-B4 反照率）",
            16,
            Regex("""info:id = "ND_image_color3"""").findAll(sceneText).count(),
        )
        assertEquals(
            "两份材质都要有 P2-B4 的反照率连线端口 color3f inputs:Default_42（声明 + 连线各一次 ⇒ 4）",
            4,
            Regex("""color3f\s+inputs:Default_42\b""").findAll(sceneText).count(),
        )
        assertEquals(
            "AlbedoImage 的 color3f 输出必须连到 Default_42（P2-B4：陆地底色进着色器）",
            2,
            sceneText.split("AlbedoImage.outputs:out").size - 1,
        )
        assertEquals(
            "反照率节点 def Shader \"AlbedoImage\" 要有 2 个（每份材质一个）",
            2,
            sceneText.split("def Shader \"AlbedoImage\"").size - 1,
        )
        assertEquals(
            "两份材质都要有 DEM 采样节点 def Shader \"DemElevationImage\"",
            2,
            sceneText.split("def Shader \"DemElevationImage\"").size - 1,
        )
        for (surface in listOf("PlanetSurface", "PlanetSurfaceLite")) {
            val path = "/Root/$surface/${surface}Material"
            for ((node, uv) in listOf("DemElevationImage" to "DemUv", "AlbedoImage" to "MapUV")) {
                val blocks = sceneText.split("def Shader \"$node\"").drop(1).map { it.substringBefore("}") }
                assertEquals("$surface $node must sample $uv", 1, blocks.count {
                    it.contains("inputs:texcoord.connect = <$path/$uv.outputs:out>")
                })
            }
        }
        // The squared sine must stay normal even in half precision when all cap axes are zero.
        for (block in sceneText.split("def Shader \"CapSafe\"").drop(1)) {
            val floor = block.substringBefore("}").substringAfter("inputs:in2 = ").substringBefore("\n").trim()
            assertTrue(floor.toFloat() >= 1f / 16384f)
        }
        assertEquals(
            "整幅预览节点 def Shader \"DemMapPreview\" 要有 2 个（每份材质一个）",
            2,
            sceneText.split("def Shader \"DemMapPreview\"").size - 1,
        )
        assertEquals(
            "整幅预览的 texcoord 必须接 DemMapUv（object 空间铺满整张图，每份材质一次）",
            2,
            Regex(
                """vector2f\s+inputs:texcoord\.connect\s*=\s*</Root/PlanetSurface(Lite)?/PlanetSurface(Lite)?Material/DemMapUv\.outputs:out>""",
            ).findAll(sceneText).count(),
        )
        assertEquals(
            "v 轴必须是 0.5 − position.y（v=0 在北，与 EarthSkin.uvOf 同向）",
            2,
            Regex(
                """float\s+inputs:in1\s*=\s*0\.5\s*\n\s*float\s+inputs:in2\.connect\s*=\s*</Root/PlanetSurface(Lite)?/PlanetSurface(Lite)?Material/DemMapExtractY\.outputs:out>""",
            ).findAll(sceneText).count(),
        )

        val surface = File("src/main/java/com/spacetraveler/surface/adapter/PlanetSurfaceShaderSurface.kt")
        assertTrue("找不到适配层：${surface.absolutePath}", surface.isFile)
        val surfaceText = surface.readText()
        assertTrue(
            "PARAMETER_HAZE_COLOR 必须指向 CustomFunction_Default_32",
            Regex("""const\s+val\s+PARAMETER_HAZE_COLOR\s*=\s*"CustomFunction_Default_32"""").containsMatchIn(surfaceText),
        )
        assertTrue(
            "V7 的日盘角径必须由 PARAMETER_SUN_HALF_ANGLE = CustomFunction_Default_51 写入（写错名字会静默停在 1 AU 默认值）",
            Regex("""const\s+val\s+PARAMETER_SUN_HALF_ANGLE\s*=\s*"CustomFunction_Default_51"""").containsMatchIn(surfaceText),
        )
        assertTrue(
            "PARAMETER_SUN_HALF_ANGLE 必须真的被 setParameter 写进材质（常量定义了却不用 = 日盘永远 1 AU 档）",
            Regex("""PARAMETER_SUN_HALF_ANGLE\s+to\s+recipe\.sunHalfAngleDeg""").containsMatchIn(surfaceText),
        )
    }

    /**
     * P1 探针（ADR-0024 §4）：节点图算 uv 的 8 个常量必须**两边同名**。
     *
     * 这些常量走"未接线节点输入 → 材质参数"的通道（KB 06 §4.0.11），名字 = `<节点名>_<输入名>`。
     * **写错一个字母不会报错**：`setParameter` 静默忽略，那个量永远停在 `.usda` 的默认值上，
     * 于是节点图算出的 uv 是固定无效值 —— 画面会红，但看不出是名字写错还是公式写错。
     *
     * 锁四件事：Kotlin 侧刚好 8 个 `PARAMETER_DEM_*` 且都指向 `Dem…_in1`（恒等加法节点的未接线端口）；
     * 每个 `<节点名>` 在 `.usda` 里都有 `def Shader`；两份材质各有一整套；
     * 节点图里**不许出现 `ND_constant_*`**（2026-11-20 实测：它会让整份材质降级、参数表变成空）。
     */
    @Test
    fun `P1 探针的节点名在 Kotlin 与 usda 两边一致`() {
        val surface = File("src/main/java/com/spacetraveler/surface/adapter/PlanetSurfaceShaderSurface.kt")
        assertTrue("找不到适配层：${surface.absolutePath}", surface.isFile)
        val surfaceText = surface.readText()

        val nodeNames = Regex("""const\s+val\s+PARAMETER_DEM_[A-Z_]+\s*=\s*"(Dem[A-Za-z0-9]+)_in1"""")
            .findAll(surfaceText)
            .map { it.groupValues[1] }
            .toList()
        // 8 个是 P1 的 uv 链（窗面两轴 / 球心 / 二次方程常数项 / 天体三行基）；
        // 2 个是 P3 · N1 的四向邻域 uv 偏移（Δu / Δv，取一个 DEM 纹素）；
        // 1 个是 P3 的真实高程开关（0 = 程序化 / 1 = DEM）。
        assertEquals("Kotlin 侧必须有 11 个 Dem 常量参数（少一个节点图就算不出 uv、邻域偏移或高程开关）", 11, nodeNames.size)
        assertEquals("11 个 Dem 参数不许指向同一个节点", 11, nodeNames.toSet().size)

        val scene = File("../editor-asset/src/main/res3d/probe/Sources/Scenes/PlanetSurfaceScene.usda")
        assertTrue("找不到场景文件：${scene.absolutePath}", scene.isFile)
        val sceneText = scene.readText()
        for (nodeName in nodeNames) {
            assertEquals(
                ".usda 两份材质都要有 def Shader \"$nodeName\"（名字与 Kotlin 逐字一致）",
                2,
                sceneText.split("def Shader \"$nodeName\"").size - 1,
            )
        }

        // 2026-11-20 实测：`ND_constant_*` 会让 SpatialPack 丢掉整份材质（参数表变空、材质走默认）。
        // 常量因此一律用「恒等加法节点 + 未接线 in1」承载，这条断言把回头路堵死。
        // 只匹配**节点定义**（`info:id`），注释里提到这个名字是允许的（那段注释本身就在讲这个坑）。
        assertFalse(
            ".usda 里不许出现 ND_constant_* 节点：它会让整份材质参数表变空（改用恒等 add 节点 + 未接线 in1）",
            Regex("""info:id = "ND_constant_""").containsMatchIn(sceneText),
        )
    }

    /**
     * P2 探针（ADR-0024 §4）：DEM 高程贴图参数必须**两边同名**。
     *
     * 贴图走 `<image 节点名>_file`（KB 06 §4.0.10），名字写错**不报错**：
     * 材质继续采样 `.usda` 里的 8 条灰带占位图，画面看起来"有东西"，但那是标定图不是地球高程。
     * 所以这里把三件事一起锁死：
     *
     * | 链 | 断言 |
     * | --- | --- |
     * | Kotlin | `PARAMETER_DEM_ELEVATION_FILE` 恰好指向 `DemElevationImage_file` |
     * | `.usda` | `DemElevationImage` 的 `inputs:file` 指向占位资产（缺失时必须能一眼看出） |
     * | 采样器 | `filtertype = linear`、`uaddressmode = periodic`、`vaddressmode = clamp`（经度环绕、极点不环绕；**不能写 `wrap`**，见 KB 06 §4.0.14） |
     */
    @Test
    fun `P2 的 DEM 贴图参数名与采样器在 Kotlin 与 usda 两边一致`() {
        val surface = File("src/main/java/com/spacetraveler/surface/adapter/PlanetSurfaceShaderSurface.kt")
        assertTrue("找不到适配层：${surface.absolutePath}", surface.isFile)
        val surfaceText = surface.readText()
        assertEquals(
            "Kotlin 侧必须只有一个 PARAMETER_DEM_ELEVATION_FILE，且指向 <image 节点名>_file",
            1,
            Regex("""const\s+val\s+PARAMETER_DEM_ELEVATION_FILE\s*=\s*"DemElevationImage_file"""").findAll(surfaceText).count(),
        )
        assertEquals(
            "Kotlin 侧必须只有一个 PARAMETER_DEM_MAP_FILE，且指向 DemMapPreview_file（debug 22 的整幅预览）",
            1,
            Regex("""const\s+val\s+PARAMETER_DEM_MAP_FILE\s*=\s*"DemMapPreview_file"""").findAll(surfaceText).count(),
        )

        val scene = File("../editor-asset/src/main/res3d/probe/Sources/Scenes/PlanetSurfaceScene.usda")
        assertTrue("找不到场景文件：${scene.absolutePath}", scene.isFile)
        val sceneText = scene.readText()
        // 每个采样节点定义块内都要有占位资产与三个采样器字段。
        // 含 P2-B4 的反照率节点：它同样靠 `<节点名>_file` 在运行期换图，采样器必须一起对。
        val imageBlocks = Regex("""def Shader "(Dem(ElevationImage|MapPreview)|AlbedoImage)"\s*\{([\s\S]*?)\n            \}""")
            .findAll(sceneText)
            .map { it.groupValues[3] }
            .toList()
        assertEquals("两份材质各要有三个采样节点（物理 uv + 整幅预览 + 反照率）", 6, imageBlocks.size)
        for (block in imageBlocks) {
            assertTrue(
                "DEM 采样节点必须带占位资产 inputs:file（运行时被 DemElevationImage_file 替换）",
                Regex("""asset\s+inputs:file\s*=\s*@[^@]+@""").containsMatchIn(block),
            )
            assertTrue("DEM 采样节点必须 filtertype = linear", block.contains("\"linear\""))
            assertTrue("DEM 采样节点必须 uaddressmode = periodic（经度环绕）", block.contains("\"periodic\""))
            assertFalse(
                "DEM 采样节点不许写 uaddressmode = wrap：MaterialX 不认这个词，会让整份材质参数表变空",
                block.contains("\"wrap\""),
            )
            assertTrue("DEM 采样节点必须 vaddressmode = clamp（极点不环绕）", block.contains("\"clamp\""))
        }
    }

    /**
     * P2-B4（Gap 17b）：真实反照率贴图必须**四件事同时成立**，缺一样都会静默降级。
     *
     * 链路：`AlbedoImage_file` → `AlbedoImage` 采样 → 第 43 个端口 `Default_42` →
     * GLSL 的 `probeAlbedoColor` → DEM 陆地底色。任何一处断开的表现都是"画面还行但颜色还是色板色"，
     * 不会报错，所以每一项都单独断言：
     *
     * | 链 | 断言 |
     * | --- | --- |
     * | Kotlin | `PARAMETER_ALBEDO_FILE = "AlbedoImage_file"` 恰好一个 |
     * | `.usda` | 每份材质各一个 `AlbedoImage`，且连到 `inputs:Default_42` |
     * | GLSL | 两份主函数都收 `vec3 probeAlbedoColor`，且 DEM 分支用它当底色（`debug 28` 也读它） |
     * | 上限 | Kotlin 与调试解析器的 `DEBUG_MODE_MAX` 都 ≥ 28，否则 `debug 28` 被拒 |
     */
    @Test
    fun `P2-B4 真实反照率从贴图参数一路接到 DEM 陆地底色`() {
        val surface = File("src/main/java/com/spacetraveler/surface/adapter/PlanetSurfaceShaderSurface.kt")
        assertTrue("找不到适配层：${surface.absolutePath}", surface.isFile)
        val surfaceText = surface.readText()
        assertEquals(
            "Kotlin 侧必须只有一个 PARAMETER_ALBEDO_FILE，且指向 <image 节点名>_file",
            1,
            Regex("""const\s+val\s+PARAMETER_ALBEDO_FILE\s*=\s*"AlbedoImage_file"""").findAll(surfaceText).count(),
        )
        assertTrue(
            "适配层必须把 albedoTextureProvider 写进 PARAMETER_ALBEDO_FILE（P2-B4 的绑定点）",
            Regex("""setParameter\(PARAMETER_ALBEDO_FILE""").containsMatchIn(surfaceText),
        )
        assertTrue(
            "DEBUG_MODE_MAX 必须 ≥ 28（debug 28 = 反照率采样标定）",
            Regex("""const\s+val\s+DEBUG_MODE_MAX\s*=\s*(2[89]|[3-9]\d)f""").containsMatchIn(surfaceText),
        )

        val parser = File("src/main/java/com/spacetraveler/debug/command/DebugCommandParser.kt")
        assertTrue("找不到调试指令解析器：${parser.absolutePath}", parser.isFile)
        assertTrue(
            "调试解析器的 DEBUG_MODE_MAX 也必须 ≥ 28，否则 `surface gpu debug 28` 直接被拒",
            Regex("""const\s+val\s+DEBUG_MODE_MAX\s*=\s*(2[89]|[3-9]\d)f""").containsMatchIn(parser.readText()),
        )

        for (file in listOf(production, lite)) {
            val source = sourceOf(file)
            // O3（2026-12-10）：产品版把细节倍率提升成共享变量 `surfaceDetail`（全窗只采一次），
            // Lite 版仍是内联调用。这里接受两种写法；共享变量是否真来自 `psLandDetail`
            // 由下面单独一条断言锁住，避免有人把它换成常量。
            assertTrue(
                "${file.name} 必须把 probeAlbedoColor 用在 DEM 陆地底色上（否则端口接了也是死值）",
                Regex("""albedo\s*=\s*clamp\(probeAlbedoColor[\s\S]{0,160}(psLandDetail\(|\*\s*surfaceDetail)""").containsMatchIn(source),
            )
            assertTrue(
                "${file.name} 必须有 debug 28 分支直接输出 clamp(probeAlbedoColor)",
                Regex("""debugMode\s*>\s*27\.5[\s\S]{0,220}colorOut\s*=\s*clamp\(probeAlbedoColor""").containsMatchIn(source),
            )
        }

        // O3（2026-12-10）：产品版的细节倍率去重成一次采样，值必须仍来自 `psLandDetail`。
        // 这条替代了上面正则里"就地调用"的形态要求，否则把 `surfaceDetail` 改成常量也能过。
        assertTrue(
            "产品版必须把 surfaceDetail 定义成 psLandDetail 的返回值（去重后全窗只剩这一次采样）",
            Regex("""float\s+surfaceDetail\s*=\s*psLandDetail\(""").containsMatchIn(sourceOf(production)),
        )
    }

    /**
     * 云层必须是**两张球壳**、且海面也被覆盖。
     *
     * 旧实现是一条贴在球面上的平涂：`mix(shaded, vec3(0.92,0.95,1.0), clouds*0.72)`，
     * 只在陆地分支里执行、没有视差也没有明暗 ⇒ 从外太空看"云层与地面没有层次感"，
     * 而且整片海面无云（用户 2026-11-18 第 3 条）。
     *
     * 锁三件事：
     * 1. 两份都有 `psApplyCloudDecks` 定义 + **两处**调用（陆地一处、海面一处）；
     * 2. 两份都用两个不同高度的壳（`PS_CLOUD_LOW_ALT_M` / `PS_CLOUD_HIGH_ALT_M`）；
     * 3. 旧的平涂常量 `vec3(0.92, 0.95, 1.0)` 不许再出现。
     */
    @Test
    fun `云层是两张球壳且海面也被覆盖`() {
        for (file in listOf(production, lite)) {
            val source = sourceOf(file)
            assertTrue(
                "${file.name} 缺少 psApplyCloudDecks 定义",
                Regex("""vec3\s+psApplyCloudDecks\(""").containsMatchIn(source),
            )
            assertEquals(
                "${file.name} 的 psApplyCloudDecks 必须有 3 次出现（1 次定义 + 陆地 / 海面各 1 次调用）",
                3,
                source.split("psApplyCloudDecks(").size - 1,
            )
            assertFalse(
                "${file.name} 又回到「云只画在陆地分支」的旧结构（海面必须也被云覆盖）",
                Regex("""mix\(shaded,\s*vec3\(0\.92,\s*0\.95,\s*1\.0\)""").containsMatchIn(source),
            )
            assertTrue(
                "${file.name} 必须用云壳求交（只有交点才能产生视差）",
                source.contains("psCloudShellHit("),
            )
            assertTrue(
                "${file.name} 必须把云量取反成晴空阈值（否则干旱天体会被画成满云）",
                Regex("""1\.0\s*-\s*coverage""").containsMatchIn(source),
            )
        }
    }
}
