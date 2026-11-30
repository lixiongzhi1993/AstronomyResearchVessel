package com.spacetraveler.surface.adapter

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.surface.SurfaceFrame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

/**
 * 云团粒子网格的**纯函数锁**（[cloudPuffMeshModel]，BUG-0167 §13）。
 *
 * 锁十件事：
 *
 * 1. **扇形结构完整**：每片是 1 个盘心 + 四圈 × 12 段 = 49 个顶点、252 个索引，
 *    并且**不带 UV**（这一层不绑贴图，带 UV 只会误导后来的人以为有图集）；
 * 2. **软边真的存在**：每片的盘心最实、每一条半径上 alpha 单调不增、外圈 alpha 恰好为 0 ——
 *    这是"不看到直边"的唯一来源，掉了就等于又回到方块云；
 * 3. **壳半径只在云穹顶内侧一圈比例内**：粒子一旦跑到天球外，要么被背景球整片盖住，
 *    要么穿到地形块中间（分层约定见文件头）；
 * 4. **确定性**：同一种子两次建模逐字节相同（云不能每次落地换一套）；
 * 5. **云量单调**：云量越高片数越多（否则密度采样接反了）；
 * 6. **零云量时不出片**：晴天天上不该有半透明的白点；
 * 7. **尺寸是幂律分布**：中位数明显偏小、离散度大 —— 这是"不像均匀气泡毯"的判据；
 * 8. **片内上亮下暗**：每片上缘比下缘亮 —— 这是"圆纸片读成球面"的判据；
 * 9. **片间明暗跨度够大**：p90 − p10 ≥ 0.20 且钳在云白的片 ≤ 25% —— 这是"云不是一层灰"的判据；
 * 10. **盘心盖得住天空**：中心 alpha 中位数 ≥ 0.50 —— 这是"云不是一层淡雾"的判据（2026-11-22 第三轮）。
 *
 * 2026-11-28 加的两条（P3 边缘半透明）：**同一片云内部必须有浓淡**（不是一块同值的白盘）、
 * **单顶点 alpha 不得超过 [PUFF_ALPHA_MAX]**（云心也不 100% 不透明）。
 */
class CloudPuffMeshTest {

    /** 地球半径（米）：与生产同量级，斜距 / 足迹才有正确的角度。 */
    private val earthRadiusM = 6_371_000.0

    /** 真实量级落点系：任意非极区方向，ENU 由 `SurfaceGeo.enuOf` 生成。 */
    private val frame =
        SurfaceFrame(
            anchorDirection = DoubleVec3(0.3, 0.4, -0.8660254037844386).normalized(),
            bodyRadiusM = earthRadiusM,
            anchorAltitudeM = 5.0,
        )

    /** 生产量级的云穹顶半径（米）：`0.97 × 10 m`。 */
    private val domeRadiusM = 9.7f

    /** 每片云团的顶点数：盘心 1 + 四圈 × 12 段。必须与 `cloudPuffMeshModel` 一致。 */
    private val verticesPerPuff = 1 + 4 * 12

    /** 每片云团的索引数：12 段 ×（盘心 1 个三角形 + 三道环带各 2 个三角形）× 3 = 252。 */
    private val indicesPerPuff = 21 * 12

    /** 最外圈的段起点偏移：盘心之后跳过三圈（第 4 圈是 alpha 归零的软边）。 */
    private val outerRingOffset = 1 + 3 * 12

    @Test
    fun 扇形结构必须完整且不带UV() {
        val model = cloudPuffMeshModel(domeRadiusM, seed = 42L, coverage = 0.95, enu = frame)
        assertTrue("一片都没生成", model.positions.size > 0)
        assertEquals("顶点数不是每片 $verticesPerPuff", 0, model.positions.size % verticesPerPuff)
        assertEquals("索引不是每片 $indicesPerPuff", model.positions.size / verticesPerPuff * indicesPerPuff, model.triangleIndices.size)
        // 不绑贴图 ⇒ 不该有 UV；如果以后又要加回来，必须是"真的接了图集"的那种改法
        assertTrue("这一层不绑贴图，uv0 必须为空", model.uv0.isNullOrEmpty())
        val colors = model.colors ?: emptyList()
        val normals = model.normals ?: emptyList()
        assertEquals("顶点色数量与顶点不一致", model.positions.size, colors.size)
        assertEquals("法线数量与顶点不一致", model.positions.size, normals.size)
    }

    @Test
    fun 每片云团必须是盘心最实外圈归零() {
        val model = cloudPuffMeshModel(domeRadiusM, seed = 7L, coverage = 0.9, enu = frame)
        val colors = model.colors ?: error("云团网格必须带顶点色（alpha 就是软边）")
        val puffCount = model.positions.size / verticesPerPuff
        assertTrue("一片都没生成", puffCount > 0)
        for (puff in 0 until puffCount) {
            val base = puff * verticesPerPuff
            val centerAlpha = colors[base].alpha
            // 每一条半径（同一分段）上 alpha 必须单调不增 —— 细节密度允许 12 个方向
            // 各厚各薄，但不允许"外圈比内圈更实"（那是一道亮环，不是软边）
            for (segment in 0 until 12) {
                var previousAlpha = centerAlpha
                for (ring in 0 until 4) {
                    val alpha = colors[base + 1 + ring * 12 + segment].alpha
                    assertTrue(
                        "第 $puff 片第 $segment 段第 $ring 圈 alpha=$alpha 大于内侧 $previousAlpha：径向不是单调不增",
                        alpha <= previousAlpha + 1e-6f,
                    )
                    previousAlpha = alpha
                }
            }
            // 包住整个盘面：盘心必须不淡于第 1 圈的每一个顶点
            val strongestFirstRing = (0 until 12).maxOf { colors[base + 1 + it].alpha }
            assertTrue(
                "第 $puff 片盘心 alpha=$centerAlpha 小于第 1 圈最实的 $strongestFirstRing",
                centerAlpha >= strongestFirstRing - 1e-6f,
            )
            // 最外圈是软边：12 个顶点必须**恰好**归零（不是"很小"）
            for (segment in 0 until 12) {
                assertEquals(
                    "第 $puff 片最外圈第 $segment 段 alpha 必须为 0（软边）",
                    0f,
                    colors[base + outerRingOffset + segment].alpha,
                    0f,
                )
            }
        }
    }

    /**
     * 片内浓淡锁（2026-11-28，P3 边缘半透明）。
     *
     * 用户反馈"云全部是不透明白色"。只有径向 ramp 时，同一圈上 12 个顶点 alpha 完全相同 ⇒
     * 每片都是一个规整椭圆的白盘，天空里没有"薄处透光"的区域。
     * 判据取**最大的一片**：它的第 1 圈横跨 0.32 × 半角的弧长，若细节密度真的接上了，
     * 这 12 个值必须拉得开（max / min ≥ 1.5）。
     */
    @Test
    fun 云团内部必须有薄厚而不是一块同值的白盘() {
        val model = cloudPuffMeshModel(domeRadiusM, seed = 7L, coverage = 0.9, enu = frame)
        val colors = model.colors ?: error("云团网格必须带顶点色")
        val puffCount = model.positions.size / verticesPerPuff
        assertTrue("片数太少，判据没有意义：$puffCount", puffCount >= 100)
        // 找半角最大的一片（中心到最外圈的切向距离最大）
        var largestPuff = 0
        var largestOffset = -1.0
        for (puff in 0 until puffCount) {
            val base = puff * verticesPerPuff
            val center = model.positions[base]
            val rim = model.positions[base + outerRingOffset]
            val dx = (rim.x - center.x).toDouble()
            val dy = (rim.y - center.y).toDouble()
            val dz = (rim.z - center.z).toDouble()
            val offset = sqrt(dx * dx + dy * dy + dz * dz)
            if (offset > largestOffset) {
                largestOffset = offset
                largestPuff = puff
            }
        }
        val base = largestPuff * verticesPerPuff
        val ringAlphas = (0 until 12).map { colors[base + 1 + it].alpha.toDouble() }
        val minimum = ringAlphas.min()
        val maximum = ringAlphas.max()
        assertTrue(
            "最大一片云的第 1 圈 alpha 只有 ${"%.3f".format(minimum)}–${"%.3f".format(maximum)}：" +
                "同一圈上 12 个顶点几乎同值（细节密度没接上或带宽过宽）",
            maximum >= minimum * 1.5 && maximum - minimum >= 0.08,
        )
    }

    /**
     * alpha 分布锁（2026-11-28，P3 边缘半透明）：云层必须**既有实心也有半透明**。
     *
     * 用户反馈"云全部是不透明白色"。只锁"最大 alpha ≤ 0.94"不够 —— 所有顶点都挤在 0.9 附近
     * 同样是一块白盘。这条锁分布：盘心区（≥0.85）不得占绝对多数，低 alpha 的薄边必须成规模。
     * 判据取**全部顶点**（含外圈 0），所以下界只要求"薄边有量"，不要求"平均淡"。
     */
    @Test
    fun 云团alpha必须既有实心也有半透明() {
        val model = cloudPuffMeshModel(domeRadiusM, seed = 23L, coverage = 0.7, enu = frame)
        val colors = model.colors ?: error("云团网格必须带顶点色")
        val alphas = colors.map { it.alpha.toDouble() }
        val total = alphas.size
        val solid = alphas.count { it >= 0.85 }
        val translucent = alphas.count { it in 0.06..0.55 }
        val outerZero = alphas.count { it == 0.0 }
        println(
            "ALPHA-DIST total=$total solid(>=0.85)=${"%.1f".format(100.0 * solid / total)}% " +
                "translucent(0.06-0.55)=${"%.1f".format(100.0 * translucent / total)}% " +
                "zero=${"%.1f".format(100.0 * outerZero / total)}%",
        )
        assertTrue(
            "实心顶点占 ${"%.1f".format(100.0 * solid / total)}%：大半云面仍是一块不透明白",
            solid <= total * 0.45,
        )
        assertTrue(
            "半透明顶点只占 ${"%.1f".format(100.0 * translucent / total)}%：薄边没有成规模",
            translucent >= total * 0.08,
        )
        // 外圈归零的顶点应恰好是每片 12 个（软边的下限）
        assertEquals("外圈归零的顶点数不对", (total / verticesPerPuff) * 12, outerZero)
    }

    /**
     * 半透明上限锁（2026-11-28）：任何顶点的 alpha 都不得超过 0.94。
     *
     * 0.94 不是审美值，是"云心也要透一点天光"的直接判据：1.0 时最厚的云是一块纯白，
     * 用户原话"全部是不透明白色"。这条同时锁住"以后有人把常量调回 1.0 也不会悄悄通过"。
     */
    @Test
    fun 任何顶点都不得是完全不透明() {
        val model = cloudPuffMeshModel(domeRadiusM, seed = 23L, coverage = 0.9, enu = frame)
        val colors = model.colors ?: error("云团网格必须带顶点色")
        val maximumAlpha = colors.maxOf { it.alpha.toDouble() }
        assertTrue(
            "最大顶点 alpha ${"%.3f".format(maximumAlpha)} ≥ 1.0：云心又变成纯不透明白",
            maximumAlpha <= 0.941,
        )
        assertTrue(
            "最大顶点 alpha 只有 ${"%.3f".format(maximumAlpha)}：云太淡，判据失去意义",
            maximumAlpha >= 0.60,
        )
    }

    @Test
    fun 所有顶点必须落在云穹顶内侧的比例壳上() {
        val model = cloudPuffMeshModel(domeRadiusM, seed = 7L, coverage = 0.9, enu = frame)
        val minimumRadius = domeRadiusM * 0.90
        val maximumRadius = domeRadiusM * 1.01
        for (position in model.positions) {
            val radius = sqrt(
                (position.x * position.x + position.y * position.y + position.z * position.z).toDouble(),
            ).toFloat()
            assertTrue(
                "顶点半径 ${"%.2f".format(radius)}m 越界（应在 ${"%.1f".format(minimumRadius)}–${"%.1f".format(maximumRadius)}）",
                radius in minimumRadius..maximumRadius,
            )
        }
    }

    @Test
    fun 同一种子必须给出同一套云() {
        val first = cloudPuffMeshModel(domeRadiusM, seed = 2026L, coverage = 0.8, enu = frame)
        val second = cloudPuffMeshModel(domeRadiusM, seed = 2026L, coverage = 0.8, enu = frame)
        assertEquals(first.positions.size, second.positions.size)
        for (index in first.positions.indices) {
            val expected = first.positions[index]
            val actual = second.positions[index]
            assertEquals("第 $index 个顶点 x", expected.x, actual.x, 0f)
            assertEquals("第 $index 个顶点 y", expected.y, actual.y, 0f)
            assertEquals("第 $index 个顶点 z", expected.z, actual.z, 0f)
        }
        assertEquals(first.triangleIndices, second.triangleIndices)
        assertEquals(first.colors, second.colors)
    }

    @Test
    fun 云量越高片数越多() {
        val sparse = cloudPuffMeshModel(domeRadiusM, seed = 99L, coverage = 0.3, enu = frame)
        val dense = cloudPuffMeshModel(domeRadiusM, seed = 99L, coverage = 0.9, enu = frame)
        assertTrue(
            "云量 0.3 的片数 ${sparse.positions.size / verticesPerPuff} 不小于 0.9 的 ${dense.positions.size / verticesPerPuff}",
            dense.positions.size > sparse.positions.size,
        )
    }

    @Test
    fun 零云量时不该生成任何云团() {
        val clear = cloudPuffMeshModel(domeRadiusM, seed = 5L, coverage = 0.0, enu = frame)
        assertEquals("晴空仍有云团", 0, clear.positions.size)
        assertEquals("晴空仍有索引", 0, clear.triangleIndices.size)
        assertEquals("晴空不该有顶点色", 0, clear.colors?.size ?: 0)
    }

    /**
     * 幂律尺寸分布锁。
     *
     * 均匀抽样时每片角径都落在量程中段 ⇒ 满屏同样大小的圆（"气球毯"，2026-11-22 人眼复核
     * 指出的第二个问题）。幂律之后中位数压到量程的 ~35% 以下、离散系数 > 0.30。
     *
     * 判据用的是**从网格反推的角径**（盘心到外圈顶点的切向距离 `/ 盘心半径` 取 atan），
     * 不是内部常量 —— 这样即使以后改抽样方式，只要结果不是幂律也会失败。
     */
    @Test
    fun 云团尺寸必须是幂律分布而不是一样大() {
        val model = cloudPuffMeshModel(domeRadiusM, seed = 31L, coverage = 0.9, enu = frame)
        val puffCount = model.positions.size / verticesPerPuff
        assertTrue("片数太少，判据没有意义：$puffCount", puffCount >= 100)
        val halfAngles = DoubleArray(puffCount) { puff ->
            val base = puff * verticesPerPuff
            val center = model.positions[base]
            val shellRadius = sqrt(
                (center.x * center.x + center.y * center.y + center.z * center.z).toDouble(),
            )
            var maximumOffset = 0.0
            for (segment in 0 until 12) {
                val rim = model.positions[base + outerRingOffset + segment]
                val dx = (rim.x - center.x).toDouble()
                val dy = (rim.y - center.y).toDouble()
                val dz = (rim.z - center.z).toDouble()
                val offset = sqrt(dx * dx + dy * dy + dz * dz)
                if (offset > maximumOffset) maximumOffset = offset
            }
            kotlin.math.atan(maximumOffset / shellRadius)
        }
        halfAngles.sort()
        val medianRad = halfAngles[puffCount / 2]
        val meanRad = halfAngles.average()
        val variance = halfAngles.sumOf { (it - meanRad) * (it - meanRad) } / puffCount
        val coefficientOfVariation = sqrt(variance) / meanRad
        // 量程是 0.0350–0.1920（2026-11-27 第二轮上调，见 BUG-0167 §18）；中位数应明显偏下段
        assertTrue(
            "中位角径 ${"%.4f".format(medianRad)} rad 太大：尺寸退化成一样大（量程中段约 0.114）",
            medianRad < 0.100,
        )
        assertTrue(
            "角径离散系数 ${"%.3f".format(coefficientOfVariation)} 太小：云片尺寸过于一致",
            coefficientOfVariation > 0.30,
        )
    }

    /**
     * 片内上下明暗锁：每片的**上缘必须比下缘亮**。
     *
     * 没有这条梯度时每片是一个亮度均匀的圆纸片，几十片叠起来就是"一床被子"；
     * 有了它，眼睛才会把圆片读成朝上的球面（见 [cloudPuffMeshModel] 文件头）。
     *
     * 判据按 `z`（穹顶局部系 +Z 就是上）分组比较外圈顶点亮度，跳过椭圆竖轴几乎
     * 与 z 垂直的退化片（那类片本来就看不出上下）。
     */
    @Test
    fun 每片云团必须上缘比下缘亮() {
        val model = cloudPuffMeshModel(domeRadiusM, seed = 17L, coverage = 0.9, enu = frame)
        val colors = model.colors ?: error("云团网格必须带顶点色")
        val puffCount = model.positions.size / verticesPerPuff
        var evaluated = 0
        var brighterOnTop = 0
        for (puff in 0 until puffCount) {
            val base = puff * verticesPerPuff
            val centerZ = model.positions[base].z
            var topSum = 0.0
            var topCount = 0
            var bottomSum = 0.0
            var bottomCount = 0
            for (segment in 0 until 12) {
                val index = base + outerRingOffset + segment
                val brightness = colors[index].red.toDouble()
                val dz = model.positions[index].z - centerZ
                if (dz > 1e-6f) {
                    topSum += brightness
                    topCount++
                } else if (dz < -1e-6f) {
                    bottomSum += brightness
                    bottomCount++
                }
            }
            if (topCount == 0 || bottomCount == 0) continue
            evaluated++
            if (topSum / topCount > bottomSum / bottomCount) brighterOnTop++
        }
        assertTrue("可评判的片数太少：$evaluated", evaluated >= puffCount / 2)
        assertTrue(
            "只有 $brighterOnTop / $evaluated 片是上缘更亮：片内竖直梯度丢了",
            brighterOnTop >= evaluated * 9 / 10,
        )
    }

    /**
     * 云团明暗跨度锁：**片与片之间**的相对亮度必须拉开，而且大部分不能被钳在云白。
     *
     * 判据来自 2026-11-22 第三轮人眼复核「云太淡」：旧写法是整体乘 1.25，
     * 而自阴影输出本来就窄（0.53–0.74），乘完几乎全被钳到 1.0 —— 明暗差被钳位吃掉，
     * 画面读成"一层均匀的灰白"。现在改成绕白点拉伸（[PUFF_CONTRAST_WHITE_AT] / 增益）。
     *
     * 只锁结果、不锁常量：p90 − p10 必须 ≥ 0.20，且钳在 ≥ 0.999 的片数必须 ≤ 25%
     * （钳太多说明又回到"一片白纸"）。
     */
    @Test
    fun 云团明暗跨度必须拉得开而不是一层灰() {
        val model = cloudPuffMeshModel(domeRadiusM, seed = 23L, coverage = 0.7, enu = frame)
        val colors = model.colors ?: error("云团网格必须带顶点色")
        val puffCount = model.positions.size / verticesPerPuff
        assertTrue("片数太少，判据没有意义：$puffCount", puffCount >= 100)
        val brightness = DoubleArray(puffCount) { puff -> colors[puff * verticesPerPuff].red.toDouble() }
        brightness.sort()
        val p10 = brightness[(puffCount * 0.10).toInt()]
        val p90 = brightness[(puffCount * 0.90).toInt()]
        val clampedShare = brightness.count { it >= 0.999 } * 1.0 / puffCount
        assertTrue(
            "p90−p10 = ${"%.3f".format(p90 - p10)}（p10=${"%.3f".format(p10)} p90=${"%.3f".format(p90)}）：" +
                "片间明暗差太小，云会读成一层均匀的灰",
            p90 - p10 >= 0.20,
        )
        assertTrue(
            "有 ${"%.1f".format(clampedShare * 100)}% 的片被钳在云白：明暗差被钳位吃掉",
            clampedShare <= 0.25,
        )
    }

    @Test
    fun 盆地锚点不能把整片云判成地下() {
        // 缺陷（2026-11-27，BUG-0167 §17）：锚点高度传的是**地形高**（盆地为负），
        // 而 `slabSpan` 用平均球面 R 判"地面遮挡"，`camRadius < R` 直接给遮挡距离 0
        // ⇒ 盆地里仰望的天空整片判成"地下"，云穹顶全透明、云团 0 顶点。
        // 判据：盆地（-4 576 m）与平地（+5 m）必须都能生成云团。
        val basinFrame =
            SurfaceFrame(
                anchorDirection = DoubleVec3(0.0, 0.0, 1.0),
                bodyRadiusM = earthRadiusM,
                anchorAltitudeM = -4_576.2,
            )
        val basin = cloudPuffMeshModel(domeRadiusM, seed = 42L, coverage = 0.95, enu = basinFrame)
        assertTrue(
            "盆地锚点（-4576 m）下云团一片都没有：地面遮挡把向上视线判成了地下",
            basin.positions.size > 0,
        )
    }

    /**
     * 中心 alpha 锁：云团必须**盖得住**背后的天空。
     *
     * 0.55 份额时盘心 alpha 实测 p50 = 0.38 ⇒ 六成天空透上来，是"云太淡"的直接来源。
     * 判据取 p50 ≥ 0.50（半透明以上），外圈仍必须是 0（软边），两条一起锁住
     * "实心但边缘羽化"这个形态。
     */
    @Test
    fun 云团盘心必须盖得住天空() {
        val model = cloudPuffMeshModel(domeRadiusM, seed = 23L, coverage = 0.7, enu = frame)
        val colors = model.colors ?: error("云团网格必须带顶点色")
        val puffCount = model.positions.size / verticesPerPuff
        assertTrue("片数太少，判据没有意义：$puffCount", puffCount >= 100)
        val centerAlphas = DoubleArray(puffCount) { puff -> colors[puff * verticesPerPuff].alpha.toDouble() }
        centerAlphas.sort()
        val medianAlpha = centerAlphas[puffCount / 2]
        assertTrue(
            "盘心 alpha 中位数 ${"%.3f".format(medianAlpha)} 太低：云只盖住不到一半的背景",
            medianAlpha >= 0.50,
        )
    }
}
