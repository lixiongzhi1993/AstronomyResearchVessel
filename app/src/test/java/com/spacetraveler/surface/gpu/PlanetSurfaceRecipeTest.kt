package com.spacetraveler.surface.gpu

import com.spacetraveler.celestial.appearance.PlanetAppearance
import com.spacetraveler.celestial.appearance.PlanetPreset
import com.spacetraveler.celestial.appearance.SurfaceKind
import com.spacetraveler.celestial.terrain.LandformKind
import com.spacetraveler.celestial.terrain.LandformRecipe
import com.spacetraveler.celestial.terrain.SurfaceTerrain
import com.spacetraveler.planet.SurfaceClimate
import com.spacetraveler.surface.Landforms
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.planet.BodyScale
import com.spacetraveler.surface.TerrainHeightField
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `PlanetSurfaceRecipe` 的**纯函数性质锁**。
 *
 * ## 锁的是什么
 *
 * 1. **端口拆分正确**：种子按 4 × 16 位拆、色板补齐到 5 段。着色器按位置读端口，
 *   拆错一位不会报错，只会画出"同一颗星的另一个地方"。
 * 2. **GPU 路径的边界**：足迹 ≥ 门槛（真机版 64 m / 模拟器 Lite 版 1 m，按着色器变体）
 *    且眼睛在球外。这条边界是 float32 精度与球面求交的硬约束，破了就是
 *    "近地时满屏噪声"或"整屏地面"。
 * 3. **近表面足迹**：`footprintM` 必须取"眼到地面"而非"眼到天体中心"（BUG-0123 根因 B），
 *    否则贴地时报出 207 025 m 的假足迹，把高频频带全压成 0。
 * 4. **与 CPU 高度场同源**：`amplitudeM` / `metersPerNormalizedUnit` 必须来自
 *    同一个 [TerrainHeightField]，否则"看得见的山"与"撞得到的山"会分家。
 *
 * 这三条都只能靠读数值判断，模拟器截图看不出来，所以必须钉在 JVM 单测里。
 */
class PlanetSurfaceRecipeTest {

    /** 参照地球；种子固定，保证断言可复现。 */
    private val earth = BodyScale(
        radiusM = 6_371_000.0,
        gravityG = 1.0,
        hasAtmosphere = true,
        seed = 20_261_116L,
    )

    /** 地球式外观。 */
    private val earthlike = PlanetAppearance.of(PlanetPreset.EARTHLIKE, earth.seed)

    /** 气巨外观（色板只有 4 段：用来验补齐）。 */
    private val gasGiant = PlanetAppearance.of(PlanetPreset.GAS_GIANT, earth.seed)

    /** 眼睛 → 天体中心的方向（单位）。 */
    private val viewDirection = DoubleVec3(0.0, 0.0, -1.0)

    /**
     * 构造一份参数。
     *
     * @param appearance 外观配方
     * @param texelGroundM 一像素覆盖的地表米数
     * @param eyeDistanceM 眼睛到天体中心的距离（米）
     * @param landformRecipes 地貌配方（空表 = 没叠地貌）
     */
    private fun recipe(
        appearance: PlanetAppearance = earthlike,
        texelGroundM: Double = 120.0,
        eyeDistanceM: Double = earth.radiusM + 200_000.0,
        landformRecipes: List<LandformRecipe> = emptyList(),
    ): PlanetSurfaceRecipe = PlanetSurfaceRecipe.of(
        appearance = appearance,
        body = earth,
        centerDirectionUnit = viewDirection,
        eyeDistanceM = eyeDistanceM,
        toBodyX = DoubleVec3(1.0, 0.0, 0.0),
        toBodyY = DoubleVec3(0.0, 1.0, 0.0),
        toBodyZ = DoubleVec3(0.0, 0.0, 1.0),
        sunDirectionBody = DoubleVec3(0.0, 0.6, -0.8),
        texelGroundM = texelGroundM,
        landformRecipes = landformRecipes,
    )

    @Test
    fun `等距绕到向阳面且保持行星居中时必须刷新圆面`() {
        val day = recipe().copy(sunDirectionBody = -viewDirection)
        val night = day.copy(toBodyX = -day.toBodyX, toBodyZ = -day.toBodyZ)
        fun centerLight(r: PlanetSurfaceRecipe): Double {
            val n = -r.centerDirectionUnit
            return DoubleVec3(n.dot(r.toBodyX), n.dot(r.toBodyY), n.dot(r.toBodyZ)).dot(r.sunDirectionBody)
        }
        assertEquals(-1.0, centerLight(night), 1e-9)
        assertEquals(1.0, centerLight(day), 1e-9)
        assertTrue(day.discDirectionsChangedSince(night))
        assertTrue(night.discDirectionsChangedSince(day))
    }

    @Test
    fun `侧光时原地滚转也要刷新且微小抖动不触发重写`() {
        val initial = recipe().copy(sunDirectionBody = DoubleVec3.AXIS_X)
        fun roll(degrees: Double): PlanetSurfaceRecipe {
            val a = Math.toRadians(degrees)
            val c = kotlin.math.cos(a)
            val s = kotlin.math.sin(a)
            return initial.copy(toBodyX = DoubleVec3(c, s, 0.0), toBodyY = DoubleVec3(-s, c, 0.0))
        }
        assertFalse(initial.discDirectionsChangedSince(initial))
        assertFalse(roll(0.01).discDirectionsChangedSince(initial))
        assertTrue(roll(0.03).discDirectionsChangedSince(initial))
        assertTrue(roll(180.0).discDirectionsChangedSince(initial))
        assertTrue(initial.copy(sunDirectionBody = -initial.sunDirectionBody).discDirectionsChangedSince(initial))
        assertTrue(initial.copy(centerDirectionUnit = -viewDirection).discDirectionsChangedSince(initial))
    }

    /** 种子按高 16 位在前拆成 4 个字（着色器按这个顺序拼回 uvec2 对）。 */
    @Test
    fun `种子按 4 个 16 位字拆分且高位在前`() {
        val recipe = recipe()
        val words = recipe.seedWords
        assertEquals("必须是 4 个字", 4, words.size)
        val seed = earth.seed
        assertEquals(((seed ushr 48) and 0xFFFF).toFloat(), words[0], 0f)
        assertEquals(((seed ushr 32) and 0xFFFF).toFloat(), words[1], 0f)
        assertEquals(((seed ushr 16) and 0xFFFF).toFloat(), words[2], 0f)
        assertEquals((seed and 0xFFFF).toFloat(), words[3], 0f)
        // 拼回去必须还原（着色器侧用同样的移位与或）。
        val restored = (words[0].toLong() shl 48) or
            (words[1].toLong() shl 32) or
            (words[2].toLong() shl 16) or
            words[3].toLong()
        assertEquals("4 个字拼回必须等于原种子", seed, restored)
    }

    /** 负种子同样按无符号位拆（不能变成负数端口值）。 */
    @Test
    fun `负种子的字仍在 0 到 65535 之间`() {
        val negative = BodyScale(
            radiusM = 6_371_000.0,
            gravityG = 1.0,
            hasAtmosphere = true,
            seed = -2L,
        )
        val recipe = PlanetSurfaceRecipe.of(
            appearance = PlanetAppearance.of(PlanetPreset.EARTHLIKE, negative.seed),
            body = negative,
            centerDirectionUnit = viewDirection,
            eyeDistanceM = 1.0e7,
            toBodyX = DoubleVec3(1.0, 0.0, 0.0),
            toBodyY = DoubleVec3(0.0, 1.0, 0.0),
            toBodyZ = DoubleVec3(0.0, 0.0, 1.0),
            sunDirectionBody = DoubleVec3(0.0, 1.0, 0.0),
            texelGroundM = 120.0,
        )
        // −2 的 64 位补码是 0xFFFF…FFFE
        assertEquals("高 16 位", 65535f, recipe.seedWords[0], 0f)
        assertEquals("次高 16 位", 65535f, recipe.seedWords[1], 0f)
        assertEquals("次低 16 位", 65535f, recipe.seedWords[2], 0f)
        assertEquals("低 16 位", 65534f, recipe.seedWords[3], 0f)
    }

    /** 色板一律补齐到 5 段（着色器按 5 段写死）。 */
    @Test
    fun `色板补齐到 5 段`() {
        assertEquals("地球式本来就是 5 段", 5, recipe().palette.size)
        val gas = recipe(appearance = gasGiant)
        assertEquals("气巨只有 4 段，必须补成 5 段", 5, gas.palette.size)
        // 补齐方式是复制最后一段：第 5 段必须与第 4 段完全相同。
        assertEquals(gas.palette[3], gas.palette[4])
    }

    /** 色板内容必须原样带过来（顺序不能反转）。 */
    @Test
    fun `色板顺序与外观一致`() {
        val palette = recipe().palette
        val source = earthlike.palette
        assertEquals(5, palette.size)
        for (index in 0 until 5) {
            assertEquals("第 $index 段红", source[index].r, palette[index].red, 1e-12)
            assertEquals("第 $index 段绿", source[index].g, palette[index].green, 1e-12)
            assertEquals("第 $index 段蓝", source[index].b, palette[index].blue, 1e-12)
        }
    }

    /**
     * GPU 路径的最小足迹边界。
     *
     * 边界值（63.9 / 64.0）必须**只差一档就翻**：把 64 改成别的数时这条测试会先失败，
     * 提醒"着色器的频带裁剪也要跟着改"（`planetSurface.glsl` 的第 9 段）。
     */
    @Test
    fun `足迹 64 米是 GPU 路径的下边界`() {
        assertFalse("63.9 m 不许走 GPU", recipe(texelGroundM = 63.9).supportsGpuPath())
        assertTrue("64.0 m 刚好可以", recipe(texelGroundM = 64.0).supportsGpuPath())
        assertTrue("远视距大足迹当然可以", recipe(texelGroundM = 9_000.0).supportsGpuPath())
    }

    /** 近表面足迹 = 眼到地面 × 像素角宽 / 入射余弦（BUG-0123 根因 B 的修复）。 */
    @Test
    fun `近表面足迹取眼到地面而非眼到天体中心`() {
        // 贴地 9 m：窗 6.78 m 宽、眼到窗 3.19 m、128 px、正下方入射。
        val grounded = PlanetSurfaceRecipe.footprintM(
            groundDistanceM = 9.0,
            windowWidthM = 6.78,
            windowDistanceM = 3.19,
            widthPx = 128,
            incidenceCos = 1.0,
        )
        val expected = 9.0 * (6.78 / 128.0) / 3.19
        assertEquals("贴地足迹应约 0.15 m", expected, grounded, 1e-9)
        assertTrue("贴地足迹应远小于 64 m 门槛", grounded < 64.0)
        assertTrue("贴地足迹应为正", grounded > 0.0)
        // 旧实现（眼到天体中心）会报 207 025 m：这里证"眼到地面"才是真值。
        assertTrue("足迹必须不是眼到中心的 207025 m", grounded < 1.0)
    }

    /** 掠射入射让足迹按 1/cos 拉伸（与 CPU 光栅同一条修正）。 */
    @Test
    fun `掠射入射余弦拉长足迹`() {
        val faceOn = PlanetSurfaceRecipe.footprintM(9.0, 6.78, 3.19, 128, incidenceCos = 1.0)
        val grazing = PlanetSurfaceRecipe.footprintM(9.0, 6.78, 3.19, 128, incidenceCos = 0.5)
        assertEquals("cos=0.5 足迹应翻倍", faceOn * 2.0, grazing, 1e-9)
    }

    /** 入射余弦封顶：cos 太小按 1/12 封顶，足迹不发散。 */
    @Test
    fun `入射余弦按十二倍拉伸封顶`() {
        val faceOn = PlanetSurfaceRecipe.footprintM(9.0, 6.78, 3.19, 128, incidenceCos = 1.0)
        val capped = PlanetSurfaceRecipe.footprintM(9.0, 6.78, 3.19, 128, incidenceCos = 0.0)
        assertEquals("cos→0 时按 12 倍封顶", faceOn * 12.0, capped, 1e-9)
    }

    /** 非法参数返回 0（判据会判成"不许走 GPU"）。 */
    @Test
    fun `足迹非法参数返回零`() {
        assertEquals(0.0, PlanetSurfaceRecipe.footprintM(0.0, 6.78, 3.19, 128, 1.0), 0.0)
        assertEquals(0.0, PlanetSurfaceRecipe.footprintM(-9.0, 6.78, 3.19, 128, 1.0), 0.0)
        assertEquals(0.0, PlanetSurfaceRecipe.footprintM(9.0, 6.78, 3.19, 0, 1.0), 0.0)
        assertEquals(0.0, PlanetSurfaceRecipe.footprintM(9.0, 0.0, 3.19, 128, 1.0), 0.0)
    }

    /** Lite 版门槛放宽到 1 m（片元改锚点相对坐标后高频项不再崩）。 */
    @Test
    fun `Lite 版门槛放宽到一米`() {
        val lite = PlanetSurfaceRecipe.GPU_MIN_FOOTPRINT_LITE_M
        assertTrue("1.0 m 贴地 Lite 版可走 GPU", recipe(texelGroundM = 1.0).supportsGpuPath(lite))
        assertFalse("0.9 m 仍拒绝", recipe(texelGroundM = 0.9).supportsGpuPath(lite))
        // 真机版默认门槛 64 m 不受影响
        assertFalse("1.0 m 在真机版门槛 64 m 下仍拒绝", recipe(texelGroundM = 1.0).supportsGpuPath())
    }

    /** 眼睛必须在天体球外（球内求交会退化成"整屏地面"）。 */
    @Test
    fun `眼睛在球内或贴着球面时不走 GPU`() {
        val radius = earth.radiusM
        assertFalse("正好在球面", recipe(eyeDistanceM = radius).supportsGpuPath())
        assertFalse("球内", recipe(eyeDistanceM = radius * 0.5).supportsGpuPath())
        assertTrue("球外 1 米", recipe(eyeDistanceM = radius + 1.0).supportsGpuPath())
    }

    /** 高度场必须与碰撞用的那一份同源。 */
    @Test
    fun `振幅与换算系数来自同一个高度场`() {
        val recipe = recipe()
        val field = TerrainHeightField.forBody(earth)
        assertEquals("振幅必须等于 CPU 高度场的振幅", field.amplitudeM, recipe.amplitudeM, 0.0)
        val expected = field.amplitudeM / (3.0 * SurfaceTerrain.reliefSigmaMeters)
        assertEquals("归一化换算系数", expected, recipe.metersPerNormalizedUnit, 1e-15)
        assertTrue("换算系数必须为正", recipe.metersPerNormalizedUnit > 0.0)
    }

    /** 海平面与云量必须取自外观配方（不再是渲染器里的常量）。 */
    @Test
    fun `海平面与云量来自外观配方`() {
        val recipe = recipe()
        assertEquals(earthlike.seaLevel, recipe.seaLevel01, 0.0)
        assertEquals(earthlike.cloudCoverage, recipe.cloudCoverage, 0.0)
        assertEquals("相对高程零点的水位", SurfaceTerrain.seaLevelMeters, recipe.seaLevelM, 0.0)
    }

    /** 气巨走另一条着色分支（`kind > 0.5`）。 */
    @Test
    fun `气巨标记与带纹参数来自外观`() {
        val gas = recipe(appearance = gasGiant)
        assertTrue("气巨必须标记成气巨", gas.isGasGiant)
        assertEquals(SurfaceKind.GAS, gas.kind)
        assertEquals(gasGiant.bandFrequency, gas.bandFrequency, 0.0)
        assertEquals(gasGiant.bandTurbulence, gas.bandTurbulence, 0.0)
        assertEquals(gasGiant.stormStrength, gas.stormStrength, 0.0)

        val rocky = recipe()
        assertFalse("岩石行星不能走气巨分支", rocky.isGasGiant)
        assertEquals(SurfaceKind.ROCKY, rocky.kind)
    }

    /** 标量字段必须原样带过来（半径 / 视距 / 足迹 / 大气）。 */
    @Test
    fun `标量字段原样传递`() {
        val recipe = recipe(texelGroundM = 137.0, eyeDistanceM = earth.radiusM + 12_345.0)
        assertEquals(earth.radiusM, recipe.radiusM, 0.0)
        assertEquals(137.0, recipe.texelGroundM, 0.0)
        assertEquals(earth.radiusM + 12_345.0, recipe.eyeDistanceM, 0.0)
        assertEquals(earth.seed, recipe.seed)
        assertTrue("有大气", recipe.hasAtmosphere)
        // 方向与基必须原样带过来（写错顺序会导致画面整体旋转）。
        assertEquals(viewDirection, recipe.centerDirectionUnit)
        assertEquals(DoubleVec3(1.0, 0.0, 0.0), recipe.toBodyX)
        assertEquals(DoubleVec3(0.0, 1.0, 0.0), recipe.toBodyY)
        assertEquals(DoubleVec3(0.0, 0.0, 1.0), recipe.toBodyZ)
    }

    /** 无大气天体必须把 `hasAtmosphere` 一路带到端口（决定天空色与雾）。 */
    @Test
    fun `无大气天体标记为 false`() {
        val airless = BodyScale(
            radiusM = 1_737_000.0,
            gravityG = 0.166,
            hasAtmosphere = false,
            seed = 42L,
        )
        val recipe = PlanetSurfaceRecipe.of(
            appearance = PlanetAppearance.of(PlanetPreset.EARTHLIKE, airless.seed),
            body = airless,
            centerDirectionUnit = viewDirection,
            eyeDistanceM = 1.0e7,
            toBodyX = DoubleVec3(1.0, 0.0, 0.0),
            toBodyY = DoubleVec3(0.0, 1.0, 0.0),
            toBodyZ = DoubleVec3(0.0, 0.0, 1.0),
            sunDirectionBody = DoubleVec3(0.0, 1.0, 0.0),
            texelGroundM = 120.0,
        )
        assertFalse(recipe.hasAtmosphere)
        assertEquals(1_737_000.0, recipe.radiusM, 0.0)
    }

    /** 种子不同 ⇒ 拆分出的字必须不同（否则种子没进端口）。 */
    @Test
    fun `不同种子的拆分不同`() {
        val first = recipe().seedWords
        val other = PlanetSurfaceRecipe.of(
            appearance = earthlike,
            body = earth.copy(seed = earth.seed + 1L),
            centerDirectionUnit = viewDirection,
            eyeDistanceM = earth.radiusM + 200_000.0,
            toBodyX = DoubleVec3(1.0, 0.0, 0.0),
            toBodyY = DoubleVec3(0.0, 1.0, 0.0),
            toBodyZ = DoubleVec3(0.0, 0.0, 1.0),
            sunDirectionBody = DoubleVec3(0.0, 0.6, -0.8),
            texelGroundM = 120.0,
        ).seedWords
        assertTrue("低 16 位必须差 1", abs(other[3] - first[3]) == 1f)
    }

    /**
     * 地貌配方能装进五槽 ⇒ 足迹再小也走 GPU（P2-B5b：着色器有了与 CPU 同源的公式）。
     *
     * 火星尺度（干旱档）在 300 km 高度的窗面足迹约 26 km，坑（λ=45 km）还看得见：
     * 旧版这条判据会把这一段整段退回 CPU 光栅（实测 ~136 ms 一帧），现在必须接管。
     */
    @Test
    fun `干旱档地貌在近距离仍走 GPU`() {
        val marsRadiusM = 3_389_500.0
        val recipes = Landforms.of(SurfaceClimate.ARID, hasAtmosphere = true, seed = 7L, bodyRadiusM = marsRadiusM)
        assertTrue("干旱档必须长出地貌（配方表不能是空的）", recipes.isNotEmpty())
        val mars = recipe(texelGroundM = 26_000.0, landformRecipes = recipes)
        assertTrue("坑还看得见（λ=45 km），着色器也能画，必须接管", mars.supportsGpuPath())
        assertTrue("五槽必须装得下 `Landforms.of` 的产出", mars.landforms.exact)
        assertTrue("地貌必须真的进了端口（否则只是闸门放行、画面仍是平地）", mars.landforms.anyActive)
    }

    /**
     * 五槽装不下的配方必须退回 CPU（宁可慢，也不能"画出来是平地、撞上去有坑"）。
     *
     * 着色器只有一条峡谷槽：两条峡谷时第二份会被丢掉，地形会缺一条谷。
     */
    @Test
    fun `五槽装不下的配方拒绝 GPU`() {
        val canyon = LandformRecipe(LandformKind.CANYON, 0.20, 420_000.0)
        val twoCanyons = listOf(canyon, canyon.copy(featureScaleM = 90_000.0))
        val recipe = recipe(texelGroundM = 120.0, landformRecipes = twoCanyons)
        assertFalse("第二份峡谷没有槽位", recipe.landforms.exact)
        assertFalse("必须退回 CPU 光栅", recipe.supportsGpuPath())
    }

    /** 没有地貌时这条判据不得改变既有行为（空配方等价于旧版）。 */
    @Test
    fun `没叠地貌时不额外拒绝 GPU 路径`() {
        assertTrue(
            "64 m + 无地貌：与旧版一致",
            recipe(texelGroundM = 64.0).supportsGpuPath(),
        )
        assertFalse(
            "63.9 m 因足迹门槛拒绝，与地貌无关",
            recipe(texelGroundM = 63.9).supportsGpuPath(),
        )
    }
}
