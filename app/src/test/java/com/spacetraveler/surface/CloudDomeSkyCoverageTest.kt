package com.spacetraveler.surface

import com.spacetraveler.celestial.appearance.CloudDeck
import com.spacetraveler.celestial.appearance.CloudField
import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.surface.adapter.cloudPuffMeshModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 贴地云"**整片晴空也是合法内容**"的回归锁（V10 测量副产品，2026-11-28）。
 *
 * ## 为什么需要这个锁
 *
 * BUG-0167 §17.6 的复测清单原来写的是"`landing start` 后云团顶点必须 > 0（盆地 / 赤道各一次）"，
 * 用它当"§17 盆地遮挡复发"的判据。但云场的最低频尺度是 2 715 km，**比可视天空（约 1 000 km）还大**：
 * 落点落在一个"晴空格子"里时，整片天空的云量就是 0，顶点数也是 0 —— 内容正确，判据却会误报复发。
 *
 * 2026-11-28 实测：`land 5 2 0 180`（0°N / 180°E）云穹顶顶点 alpha 全 0、云团顶点 0，
 * 与 §17 的描述逐字相同；换成 `land 5 2 -60 30`（60°S / 30°E）同一个种子 / 云量就是
 * 云团 44 400 顶点、云穹顶整片有云。
 *
 * 所以本测试锁两件事：
 *
 * 1. **整片晴空与整片有云必须同时存在**（同一云量、同一种子）：前者证明"0 顶点"不必然是缺陷，
 *    后者证明云场没有整体塌成 0（§17 那种真回归会让**所有**落点都 0）。
 * 2. **`-60°S / 30°E` 作为复测钉点**：复测清单改成"这个落点必须有云"，
 *    才既能拦住 §17，又不会被晴空格子误报。
 *
 * 钉点坐标与种子/云量都是实测值（地球：种子 721619、云量 0.44），
 * 换云场配方会让本测试失败 —— 那时应当更新钉点，而不是把断言放宽。
 */
class CloudDomeSkyCoverageTest {

    /** 地球半径（米）：与生产路径同量级。 */
    private val earthRadiusM = 6_371_000.0

    /** 实测用的地球种子（`T3-SKY: 云穹顶 … 种子=721619`）。 */
    private val earthSeed = 721619L

    /** 实测用的地球云量（`T3-SKY: 云穹顶 … 云量=0.44`）。 */
    private val earthCoverage = 0.44

    /** 复测钉点：60°S / 30°E —— 2026-11-28 实测该落点整片天空有云。 */
    private val pinnedLatDeg = -60.0
    private val pinnedLonDeg = 30.0

    /**
     * 经纬度 → 天体固定系方向：极轴 `+Y`、本初子午线 `+Z`（[com.spacetraveler.navigation.SurfaceGeo] 口径）。
     *
     * @param latDeg 纬度（度，北正）
     * @param lonDeg 经度（度，东正）
     * @param altitudeM 锚点地形高（米，相对平均球面；海面为 0）
     */
    private fun frameAt(latDeg: Double, lonDeg: Double, altitudeM: Double = 0.0): SurfaceFrame {
        val lat = Math.toRadians(latDeg)
        val lon = Math.toRadians(lonDeg)
        return SurfaceFrame(
            anchorDirection = DoubleVec3(
                kotlin.math.cos(lat) * kotlin.math.sin(lon),
                kotlin.math.sin(lat),
                kotlin.math.cos(lat) * kotlin.math.cos(lon),
            ).normalized(),
            bodyRadiusM = earthRadiusM,
            anchorAltitudeM = altitudeM,
        )
    }

    /**
     * 一个落点上"有云的方向数"（粗格点扫一遍天空）。
     *
     * 格点取 5°–55° 仰角 × 20° 方位：云带在 8°–22° 与 42° 以下，粗格点足以区分
     * "整片晴空"与"整片有云"，又不至于让单测跑几十秒。
     *
     * @param frame 落点系
     * @return 不透明度 > 0.02 的方向数
     */
    private fun cloudyDirections(frame: SurfaceFrame): Int {
        val sampler = CloudField.Sampler(earthSeed, CloudDeck.EARTH)
        val scratch = CloudDomeShading.Scratch()
        var cloudy = 0
        for (elevationDeg in 5..55 step 10) {
            for (azimuthDeg in 0 until 360 step 20) {
                val hasCloud =
                    CloudDomeShading.sample(
                        sampler = sampler,
                        frame = frame,
                        elevationRad = Math.toRadians(elevationDeg.toDouble()),
                        azimuthRad = Math.toRadians(azimuthDeg.toDouble()),
                        coverage = earthCoverage,
                        scratch = scratch,
                    )
                if (hasCloud && scratch.opacity > 0.02) cloudy++
            }
        }
        return cloudy
    }

    @Test
    fun `同一云量下既有整片晴空的落点也有整片有云的落点`() {
        val counts = ArrayList<Pair<String, Int>>()
        for (latDeg in intArrayOf(0, -30, -60, 30, 60)) {
            for (lonDeg in intArrayOf(0, 30, 90, 180, 270)) {
                counts += "($latDeg°,$lonDeg°)" to cloudyDirections(frameAt(latDeg.toDouble(), lonDeg.toDouble()))
            }
        }
        val zero = counts.filter { it.second == 0 }.map { it.first }
        val cloudy = counts.filter { it.second > 0 }
        assertTrue(
            "必须存在整片晴空的落点（否则'0 顶点'就一定能当缺陷判据了）：$counts",
            zero.isNotEmpty(),
        )
        assertTrue(
            "云场必须真的在出云（全 0 = §17 那类整体塌陷）：$counts",
            cloudy.isNotEmpty(),
        )
        // 极值本身也留一格余地：整片晴空的比例不该是 100%（云量 0.44 不是"全晴"）
        assertTrue("晴空落点占比过高（${zero.size}/${counts.size}），云场可能退化", zero.size < counts.size)
    }

    @Test
    fun `复测钉点必须有云且云团顶点大于零`() {
        val frame = frameAt(pinnedLatDeg, pinnedLonDeg)
        val cloudy = cloudyDirections(frame)
        assertTrue(
            "钉点 ${pinnedLatDeg}°S / ${pinnedLonDeg}°E 必须有云（实测应有约 1/3 的采样方向）：有云方向=$cloudy",
            cloudy > 0,
        )
        val puffs = cloudPuffMeshModel(
            radiusM = 970f,
            seed = earthSeed,
            coverage = earthCoverage,
            enu = frame,
        )
        assertTrue(
            "钉点的云团顶点必须 > 0（§17 复测的替代判据）：实际 ${puffs.positions.size}",
            puffs.positions.size > 0,
        )
        // 顶点数必须是 12 顶点/片的整数倍：说明云团确实按扇形盘生成了，而不是别的东西凑数
        assertEquals(
            "云团顶点数必须是整片数 × 12（每片 12 边）",
            0,
            puffs.positions.size % 12,
        )
    }

    @Test
    fun `盆地锚点与海面锚点给出同一片云`() {
        // BUG-0167 §17 的不变式：`anchorAltitudeM` 是**地形高**（盆地 -4 576 m 与海面 0 m 都合法），
        // 它只该改变视差，不该把整片天空判成"从地下看天"（那是 §17 的根因）。
        val seaLevel = cloudyDirections(frameAt(pinnedLatDeg, pinnedLonDeg, altitudeM = 0.0))
        val basin = cloudyDirections(frameAt(pinnedLatDeg, pinnedLonDeg, altitudeM = -4_576.2))
        assertTrue("海面锚点必须出云：$seaLevel", seaLevel > 0)
        assertTrue("盆地锚点必须出云（§17 回归）：$basin", basin > 0)
        val tolerance = (seaLevel * 0.05).coerceAtLeast(2.0)
        assertTrue(
            "盆地与海面的有云方向数应当同量级（海面 $seaLevel / 盆地 $basin）：" +
                "两者差太多说明锚高又进了遮挡判据",
            kotlin.math.abs(seaLevel - basin) <= tolerance,
        )
    }
}
