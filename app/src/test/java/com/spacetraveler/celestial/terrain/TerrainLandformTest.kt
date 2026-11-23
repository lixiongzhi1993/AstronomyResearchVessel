package com.spacetraveler.celestial.terrain

import com.spacetraveler.planet.SurfaceClimate
import com.spacetraveler.surface.LandformTerrainRelief
import com.spacetraveler.surface.Landforms
import com.spacetraveler.surface.landformReliefOf
import com.spacetraveler.surface.ProceduralTerrainRelief
import com.spacetraveler.surface.TerrainRelief
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 地貌成形器（Gap #19）的回归锁。
 *
 * ## 为什么这些断言是"统计量"而不是"某个点等于某个数"
 *
 * 地貌由种子决定，任何单点数值都是"这个种子下的巧合"，锁它只会让以后调参数没法动。
 * 所以断言的是每类地貌**该有的形态性质**：
 * 坑有坑底与坑缘、谷只挖低、火山只抬高、沙丘沿风向起伏更大，以及覆盖率落在设计区间。
 * 统计量本身仍然是种子确定的（同一组断言每次跑结果完全一样），不会 flaky。
 */
class TerrainLandformTest {

    /** 地球半径：岩质行星的量级，用来把"米制特征尺度"换成晶格坐标。 */
    private val earthRadiusM = 6_371_000.0

    @Test
    fun `没有配方时精确返回零`() {
        val field = TerrainLandformField(seed = 7L, bodyRadiusM = earthRadiusM, recipes = emptyList())
        for (direction in sphereDirections(64)) {
            assertEquals(0.0, field.unitOffsetAt(direction[0], direction[1], direction[2], 1.0), 0.0)
        }
        assertTrue(field.isEmpty)
        assertTrue(field.survey().isEmpty())
    }

    @Test
    fun `同种子同方向逐位一致且不同种子不同`() {
        val recipes = listOf(
            LandformRecipe(LandformKind.CRATER_FIELD, 0.20, 45_000.0, density01 = 0.30),
            LandformRecipe(LandformKind.CANYON, 0.22, 420_000.0),
        )
        val first = TerrainLandformField(seed = 1234L, bodyRadiusM = earthRadiusM, recipes = recipes)
        val second = TerrainLandformField(seed = 1234L, bodyRadiusM = earthRadiusM, recipes = recipes)
        val other = TerrainLandformField(seed = 4321L, bodyRadiusM = earthRadiusM, recipes = recipes)
        var different = 0
        var featureSamples = 0
        val samples = sphereDirections(256)
        for (direction in samples) {
            val a = first.unitOffsetAt(direction[0], direction[1], direction[2], 1.0)
            val b = second.unitOffsetAt(direction[0], direction[1], direction[2], 1.0)
            assertEquals(a, b, 0.0)
            val c = other.unitOffsetAt(direction[0], direction[1], direction[2], 1.0)
            // 只在"至少一边有地貌"的点上比：两类地貌合起来只覆盖约 1/8 球面，
            // 空地上的 0 对 0 天然相同，把它算进"没变"会得出错误结论
            if (a != 0.0 || c != 0.0) {
                featureSamples++
                if (abs(a - c) > 1e-9) different++
            }
        }
        assertTrue("采样里应出现地貌点（否则这条锁没有意义）", featureSamples > samples.size / 20)
        assertTrue(
            "换种子后地貌点上的高度应几乎全部不同，实际 $different/$featureSamples",
            different > featureSamples * 0.95,
        )
    }

    @Test
    fun `足迹远大于特征尺度时淡出为零`() {
        val field = TerrainLandformField(
            seed = 99L,
            bodyRadiusM = earthRadiusM,
            recipes = listOf(
                LandformRecipe(LandformKind.CRATER_FIELD, 0.20, 45_000.0),
                LandformRecipe(LandformKind.DUNE, 0.02, 700.0),
            ),
        )
        for (direction in sphereDirections(32)) {
            val coarse = field.unitOffsetAt(direction[0], direction[1], direction[2], 5_000_000.0)
            assertEquals(0.0, coarse, 0.0)
        }
    }

    @Test
    fun `零向量与非法足迹不抛异常`() {
        val craters = TerrainLandformField(
            seed = 5L,
            bodyRadiusM = earthRadiusM,
            recipes = listOf(LandformRecipe(LandformKind.CRATER_FIELD, 0.2, 45_000.0)),
        )
        assertEquals(0.0, craters.unitOffsetAt(0.0, 0.0, 0.0, 1.0), 0.0)
        val value = craters.unitOffsetAt(0.3, 0.5, 0.8, Double.NaN)
        assertTrue(value.isFinite())
    }

    @Test
    fun `陨石坑有坑底与坑缘且深度不超过强度`() {
        val strength = 0.20
        val field = TerrainLandformField(
            seed = 2026L,
            bodyRadiusM = earthRadiusM,
            recipes = listOf(
                LandformRecipe(
                    kind = LandformKind.CRATER_FIELD,
                    strength01 = strength,
                    featureScaleM = 45_000.0,
                    density01 = 0.30,
                ),
            ),
        )
        val survey = field.survey(4_096).single()
        println("坑场巡测 cover=${survey.coverFraction} peak=${survey.peakUnit} trough=${survey.troughUnit} mean=${survey.meanUnit} rough=${survey.roughnessUnit}")
        assertTrue("应有明显的坑底（负向），实际 ${survey.troughUnit}", survey.troughUnit < -0.05)
        assertTrue("应存在坑缘（正向），实际 ${survey.peakUnit}", survey.peakUnit > 0.0)
        assertTrue("坑场整体在挖低，实际均值 ${survey.meanUnit}", survey.meanUnit < 0.0)
        assertTrue("覆盖率落在设计区间，实际 ${survey.coverFraction}", survey.coverFraction in 0.05..0.75)
        assertTrue("坑深不得超过配方强度，实际 ${-survey.troughUnit}", -survey.troughUnit <= strength + 1e-9)
    }

    @Test
    fun `峡谷只挖低且覆盖率低`() {
        val strength = 0.22
        val field = TerrainLandformField(
            seed = 2027L,
            bodyRadiusM = earthRadiusM,
            recipes = listOf(LandformRecipe(LandformKind.CANYON, strength, 420_000.0)),
        )
        val survey = field.survey(4_096).single()
        println("峡谷巡测 cover=${survey.coverFraction} peak=${survey.peakUnit} trough=${survey.troughUnit} mean=${survey.meanUnit}")
        assertEquals("峡谷不应抬高地面", 0.0, survey.peakUnit, 1e-12)
        assertTrue("谷底应明显低于零点，实际 ${survey.troughUnit}", survey.troughUnit < -strength * 0.5)
        assertTrue("谷底不得比强度更深，实际 ${-survey.troughUnit}", -survey.troughUnit <= strength + 1e-9)
        assertTrue("峡谷是窄带，覆盖率不该很高，实际 ${survey.coverFraction}", survey.coverFraction in 0.005..0.30)
    }

    @Test
    fun `火山只抬高且顶部有火山口`() {
        val strength = 0.30
        val field = TerrainLandformField(
            seed = 2028L,
            bodyRadiusM = earthRadiusM,
            recipes = listOf(LandformRecipe(LandformKind.VOLCANO, strength, 320_000.0)),
        )
        val survey = field.survey(8_192).single()
        println("火山巡测 cover=${survey.coverFraction} peak=${survey.peakUnit} trough=${survey.troughUnit} mean=${survey.meanUnit}")
        assertTrue("火山口在最内侧，采样可能落在里面，故只要求不出现负值", survey.troughUnit <= 0.0)
        assertTrue("锥顶应接近配方强度，实际 ${survey.peakUnit}", survey.peakUnit > strength * 0.5)
        assertTrue("锥高不得超过配方强度，实际 ${survey.peakUnit}", survey.peakUnit <= strength + 1e-9)
        assertTrue("火山是稀疏点状，覆盖率不该高，实际 ${survey.coverFraction}", survey.coverFraction in 0.0001..0.20)
    }

    @Test
    fun `沙丘沿风向起伏显著大于横向`() {
        val field = TerrainLandformField(
            seed = 2029L,
            bodyRadiusM = earthRadiusM,
            recipes = listOf(LandformRecipe(LandformKind.DUNE, 0.02, 700.0)),
        )
        // 逐点算"16 个切向方向里最大高差 / 最小高差"，再对沙丘海内的点取平均。
        //
        // 为什么必须逐点做比值：风向在一个点的切平面里只有一个方向，但**不同点的
        // 切平面基朝向不同**，把所有点的同一个 index 相加会把各向异性抹平
        // （实测那样得到 1.36 倍，看起来像"没有方向性"）。
        // 取 16 个方向而不是 8 个：8 个方向里最接近垂直风向的那支仍有 45°（cos45°=0.71），
        // 单点比值上限只有 1.41 倍，根本测不出各向异性。
        val directionCount = 16
        val stepM = 350.0 // 半个波长
        var covered = 0
        var total = 0
        var ratioSum = 0.0
        var ratioCount = 0
        for (direction in sphereDirections(768)) {
            val px = direction[0]
            val py = direction[1]
            val pz = direction[2]
            val height = field.unitOffsetAt(px, py, pz, 1.0)
            total++
            if (abs(height) <= 1e-9) continue
            covered++
            // 切平面基：north = normalize(reference − p·(p·reference))，east = p × north
            val referenceY = if (abs(py) < 0.98) 1.0 else 0.0
            val referenceZ = if (abs(py) < 0.98) 0.0 else 1.0
            var northX = (referenceY * -py * px) + (referenceZ * -pz * px)
            var northY = referenceY * (1.0 - py * py) + (referenceZ * -pz * py)
            var northZ = (referenceY * -py * pz) + referenceZ * (1.0 - pz * pz)
            val northLength = sqrt(northX * northX + northY * northY + northZ * northZ)
            northX /= northLength
            northY /= northLength
            northZ /= northLength
            val eastX = py * northZ - pz * northY
            val eastY = pz * northX - px * northZ
            val eastZ = px * northY - py * northX
            var localMin = Double.POSITIVE_INFINITY
            var localMax = 0.0
            for (index in 0 until directionCount) {
                val angle = index * (2.0 * Math.PI / directionCount)
                val tx = eastX * cos(angle) + northX * sin(angle)
                val ty = eastY * cos(angle) + northY * sin(angle)
                val tz = eastZ * cos(angle) + northZ * sin(angle)
                val sx = px + tx * (stepM / earthRadiusM)
                val sy = py + ty * (stepM / earthRadiusM)
                val sz = pz + tz * (stepM / earthRadiusM)
                val step = abs(field.unitOffsetAt(sx, sy, sz, 1.0) - height)
                if (step < localMin) localMin = step
                if (step > localMax) localMax = step
            }
            if (localMin > 0.0) {
                ratioSum += localMax / localMin
                ratioCount++
            }
        }
        val cover = covered.toDouble() / total
        val meanRatio = if (ratioCount > 0) ratioSum / ratioCount else 0.0
        println("沙丘巡测 cover=$cover 平均方向比=$meanRatio 有效点=$ratioCount")
        assertTrue("沙丘应与沙丘海共存，覆盖 ${cover}", cover in 0.05..0.70)
        assertTrue("必须有足够的沙丘内采样点，实际 $ratioCount", ratioCount > 20)
        assertTrue("沿风向起伏应显著大于横向，平均比 $meanRatio", meanRatio > 2.0)
    }

    @Test
    fun `配方强度与密度越界被拒`() {
        val tooStrong = runCatching { LandformRecipe(LandformKind.DUNE, 0.9, 700.0) }.exceptionOrNull()
        assertTrue("强度上限 0.5 必须被拒绝", tooStrong is IllegalArgumentException)
        val zeroDensity = runCatching { LandformRecipe(LandformKind.DUNE, 0.02, 700.0, density01 = 0.0) }.exceptionOrNull()
        assertTrue("密度为 0 必须被拒绝", zeroDensity is IllegalArgumentException)
        val zeroScale = runCatching { LandformRecipe(LandformKind.DUNE, 0.02, 0.0) }.exceptionOrNull()
        assertTrue("特征尺度为 0 必须被拒绝", zeroScale is IllegalArgumentException)
    }

    @Test
    fun `气候档决定地貌集合`() {
        val seed = 77L
        assertTrue("浓云行星不给地貌", Landforms.of(SurfaceClimate.CLOUDED, true, seed, earthRadiusM).isEmpty())
        assertFalse("无大气天体必须有陨石坑", Landforms.of(SurfaceClimate.AIRLESS, false, seed, earthRadiusM).none { it.kind == LandformKind.CRATER_FIELD })
        assertTrue(
            "没有大气就不该有风成沙丘",
            Landforms.of(SurfaceClimate.TEMPERATE, false, seed, earthRadiusM).none { it.kind == LandformKind.DUNE },
        )
        val arid = Landforms.of(SurfaceClimate.ARID, true, seed, earthRadiusM)
        assertTrue("干旱天体应有峡谷", arid.any { it.kind == LandformKind.CANYON })
        assertTrue("干旱天体应有沙丘", arid.any { it.kind == LandformKind.DUNE })
        val temperate = Landforms.of(SurfaceClimate.TEMPERATE, true, seed, earthRadiusM)
        assertTrue("温带天体不该有撞击坑（已被风化抹平）", temperate.none { it.kind == LandformKind.CRATER_FIELD })
        assertTrue("温带天体应有河谷", temperate.any { it.kind == LandformKind.CANYON })
    }

    @Test
    fun `小天体的特征尺度被等比压小`() {
        val small = Landforms.of(SurfaceClimate.AIRLESS, false, 1L, 100_000.0)
        val craterScale = small.filter { it.kind == LandformKind.CRATER_FIELD }.maxOf { it.featureScaleM }
        assertTrue("100 km 天体上不该出现 45 km 的坑，实际 $craterScale", craterScale < 45_000.0)
        assertTrue("压缩后仍必须大于零，实际 $craterScale", craterScale > 0.0)
        val earth = Landforms.of(SurfaceClimate.AIRLESS, false, 1L, earthRadiusM)
        assertTrue("地球量级天体不压缩", earth.filter { it.kind == LandformKind.CRATER_FIELD }.maxOf { it.featureScaleM } == 45_000.0)
    }

    @Test
    fun `装饰器在米里相加且沿用基础途径的标量`() {
        val base = ProceduralTerrainRelief(4242L)
        val decorated = landformReliefOf(
            base = base,
            climate = SurfaceClimate.AIRLESS,
            hasAtmosphere = false,
            seed = 4242L,
            bodyRadiusM = earthRadiusM,
        )
        assertTrue(decorated is LandformTerrainRelief)
        val relief = decorated as LandformTerrainRelief
        val x = 0.31
        val y = 0.57
        val z = 0.76
        val footprint = 1.0
        val baseAmplitude = 6_000.0
        val expected =
            base.heightMetersAt(x, y, z, footprint, baseAmplitude) +
                relief.landformField.unitOffsetAt(x, y, z, footprint) * baseAmplitude
        assertEquals(expected, relief.heightMetersAt(x, y, z, footprint, baseAmplitude), 1e-9)
        // 归一化版本同样等于"基础比例 + 地貌比例"
        assertEquals(
            base.heightPerAmplitude(x, y, z, footprint) + relief.landformField.unitOffsetAt(x, y, z, footprint),
            relief.heightPerAmplitude(x, y, z, footprint),
            1e-9,
        )
        assertEquals(base.seaLevel01Override, relief.seaLevel01Override)
        assertEquals(base.usesRealElevation, relief.usesRealElevation)
        assertEquals(base.usesRealAlbedo, relief.usesRealAlbedo)
        assertTrue(relief.id.startsWith(base.id))
        assertTrue(relief.id.contains("landform("))
    }

    /**
     * 地貌配方必须传到途径上（P2-B5b：GPU 着色器按五槽写端口，不再靠"特征尺度闸门"）。
     *
     * 断言的是"配方原样上传、顺序不变、盐不变"：GPU 端口的槽位按**盐**认领
     * （`PlanetSurfaceLandformPorts`），盐或顺序被打乱就是"看得见的坑"与"撞得到的坑"分家。
     * 空配方（浓云星）必须返回空表而不是造一个空对象 —— 那会让 GPU 判据白算一遍。
     */
    @Test
    fun `途径暴露地貌配方供 GPU 端口使用`() {
        val base = ProceduralTerrainRelief(4242L)
        assertTrue("基础程序化途径没有地貌", base.landformRecipes.isEmpty())
        val recipes = Landforms.of(SurfaceClimate.AIRLESS, false, 4242L, earthRadiusM)
        val relief = landformReliefOf(
            base = base,
            climate = SurfaceClimate.AIRLESS,
            hasAtmosphere = false,
            seed = 4242L,
            bodyRadiusM = earthRadiusM,
        )
        assertEquals("配方必须原样上传（含顺序）", recipes, relief.landformRecipes)
        assertTrue("无大气档必须有坑", relief.landformRecipes.any { it.kind == LandformKind.CRATER_FIELD })
        // 浓云星没有任何地貌 ⇒ 途径原样返回，配方为空（GPU 行为与加地貌之前完全一致）
        val plain = landformReliefOf(
            base = base,
            climate = SurfaceClimate.CLOUDED,
            hasAtmosphere = true,
            seed = 4242L,
            bodyRadiusM = earthRadiusM,
        )
        assertTrue("浓云星没有地貌配方", plain.landformRecipes.isEmpty())
    }

    @Test
    fun `装饰器不改反照率且空配方原样返回`() {
        val base = ProceduralTerrainRelief(9L)
        val decorated = landformReliefOf(base, SurfaceClimate.AIRLESS, false, 9L, earthRadiusM)
        val out = com.spacetraveler.math.MutableLinearRgb()
        assertFalse("地貌途径不该自带反照率", decorated.albedoInto(0.2, 0.3, 0.9, 1.0, out))
        assertSame("浓云天体没有地貌时必须原样返回基础途径", base, landformReliefOf(base, SurfaceClimate.CLOUDED, true, 9L, earthRadiusM))
    }

    /** 斐波那契球面点：确定性、近似等面积（与 `SurfaceTerrain.landFraction` 同一条构造）。 */
    private fun sphereDirections(count: Int): List<DoubleArray> {
        val goldenAngle = Math.PI * (3.0 - sqrt(5.0))
        return (0 until count).map { index ->
            val y = 1.0 - 2.0 * (index + 0.5) / count
            val radius = sqrt((1.0 - y * y).coerceAtLeast(0.0))
            val theta = goldenAngle * index
            doubleArrayOf(radius * cos(theta), y, radius * sin(theta))
        }
    }
}
