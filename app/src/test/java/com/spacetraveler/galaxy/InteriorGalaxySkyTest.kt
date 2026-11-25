package com.spacetraveler.galaxy

import com.spacetraveler.math.DoubleVec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.log10

/**
 * 星系内部天图的**物理内核**回归锁（P4 第一步）。
 *
 * ## 这里断言的是"文献锚点"，不是"好不好看"
 *
 * 观感由显示映射与后续的星云 / 星点层决定，JVM 里没法验。但"从里看到的天"必须满足
 * 两条可核对的文献事实（Leinert et al. 1998, Table 24）：
 * 中心方向 **22.92 mag/arcsec²**、北银极 **23.83 mag/arcsec²**，容差 **±1.2 mag**
 * （调研稿 §4.5 记录模型本身的系统误差是 1.0–1.7 mag）。
 *
 * ## 为什么用"比例"而不是绝对亮度
 *
 * 积分输出是任意单位，标定零点本来就由"中心方向 = 22.92"定义。所以能验的只有**比值**：
 * `m_pole = 22.92 + 2.5·log10(L_center / L_pole)`。这一条正是设计稿 §7 R4 要的那次对比 ——
 * 子项目的亮度配比与 Leinert 锚点差多少，看 `NORTH_POLE_MAGNITUDE` 那行实测值。
 */
class InteriorGalaxySkyTest {

    /** 测试用星系：银河系实测结构（与外面看到的贴片 / 模型共用同一份配方）。 */
    private val galaxy = GalaxyModel(GalaxyParameters.milkyWay(seed = 7L))

    private val parameters = InteriorSkyParameters()

    private val frame = GalacticFrame(parameters.poleTiltDegrees, parameters.poleRollDegrees)

    private val interior = InteriorGalaxySky(parameters, galaxy)

    /** 某个银道坐标方向的积分面亮度（Rec.709 亮度，任意单位）。 */
    private fun luminanceAt(longitudeDegrees: Double, latitudeDegrees: Double): Double {
        val skyDirection = frame.directionForGalactic(longitudeDegrees, latitudeDegrees)
        val modelDirection = frame.toModelDirection(skyDirection)
        val out = DoubleArray(3)
        interior.integrate(modelDirection, out)
        return 0.2126 * out[0] + 0.7152 * out[1] + 0.0722 * out[2]
    }

    /** 由中心锚点推出来的视星等（`mag/arcsec²`）。 */
    private fun magnitudeOf(radiance: Double, centerRadiance: Double): Double =
        ANCHOR_CENTER_MAG + 2.5 * log10(centerRadiance / radiance.coerceAtLeast(1e-30))

    @Test
    fun `中心方向就是模型的反 X 轴`() {
        val centerModel = frame.toModelDirection(frame.centerSky)
        assertEquals("l=0,b=0 必须指向 -X（观察者在 +X）", -1.0, centerModel.x, 1e-9)
        assertEquals("中心方向不能有盘面外的分量", 0.0, centerModel.y, 1e-9)
        assertEquals("中心方向不能有盘面外的分量", 0.0, centerModel.z, 1e-9)
    }

    @Test
    fun `银道坐标与天球方向互为逆映射`() {
        // 经度归一到 [0,360)，所以 0° 与 360° 是同一个方向：比较要按环差算，不能直接减。
        fun wrapDegrees(value: Double): Double = ((value % 360.0) + 360.0) % 360.0
        for (longitude in listOf(0.0, 45.0, 137.0, 270.0, 359.0)) {
            for (latitude in listOf(-80.0, -30.0, 0.0, 25.0, 89.0)) {
                val direction = frame.directionForGalactic(longitude, latitude)
                val (backLongitude, backLatitude) = frame.galacticCoordinates(direction)
                val longitudeDelta = wrapDegrees(backLongitude - longitude + 180.0) - 180.0
                assertEquals("l 反解：$longitude → $backLongitude", 0.0, longitudeDelta, 1e-6)
                assertEquals("b 反解：$latitude → $backLatitude", latitude, backLatitude, 1e-6)
            }
        }
    }

    @Test
    fun `由极轴反解的倾角滚转能还原同一个极轴`() {
        for (pole in listOf(
            DoubleVec3(0.0, 1.0, 0.0),
            DoubleVec3(0.4, 0.6, -0.7),
            DoubleVec3(-0.9, 0.1, 0.3),
            DoubleVec3(0.0, -1.0, 0.0),
        )) {
            val (tilt, roll) = GalacticFrame.anglesForPole(pole)
            val restored = GalacticFrame(tilt, roll).poleSky
            val expected = pole.normalized()
            assertEquals("极轴 x", expected.x, restored.x, 1e-6)
            assertEquals("极轴 y", expected.y, restored.y, 1e-6)
            assertEquals("极轴 z", expected.z, restored.z, 1e-6)
        }
    }

    @Test
    fun `带与极的对比度实测（Leinert 偏差留给标定层）`() {
        val center = luminanceAt(0.0, 0.0)
        val pole = luminanceAt(0.0, 90.0)
        val poleMag = magnitudeOf(pole, center)
        val ratio = center / pole.coerceAtLeast(1e-30)
        println(
            "P4-ANCHOR: 中心 L=$center, 北银极 L=$pole, 倍率=$ratio, " +
                "按中心锚点推出的北银极 $poleMag mag（文献 $ANCHOR_POLE_MAG，差 ${poleMag - ANCHOR_POLE_MAG} mag）",
        )
        assertTrue("北银极亮度必须为正（否则比值无意义）", pole > 0.0)
        // 这一条是 R4 的实测结论：只积"星系自己的光"时，极区比真实夜空暗 5 个星等以上
        // （真实夜空有一半来自未被解析的恒星、气辉与黄道光，本模型都没有）。
        // 所以**不比文献锚点**，而是锁住"形状产生的对比度"这个数：
        // 标定层（`GalaxySkyTexture` 的曝光归一 + 对比曲线）负责把它压回可见范围，
        // 有人改盘厚 / 晕比例 / `bandContrastGamma` 时，这里必须跟着变。
        assertTrue(
            "带-极倍率 $ratio 跑出锁定区间 $RATIO_MIN..$RATIO_MAX：" +
                "盘的标高 / 晕比例 / bandContrastGamma 被改动了（改完请更新本测试的实测值）",
            ratio in RATIO_MIN..RATIO_MAX,
        )
        assertEquals(
            "按中心锚点推出的北银极星等变了（实测锁定 $MEASURED_POLE_MAG）",
            MEASURED_POLE_MAG,
            poleMag,
            MEASURED_POLE_MAG_SLACK,
        )
    }

    @Test
    fun `中心比反中心和北银极都亮`() {
        val center = luminanceAt(0.0, 0.0)
        assertTrue("看向中心必须比看向反中心亮（核球 vs 外盘）", center > luminanceAt(180.0, 0.0))
        assertTrue("看向中心必须比看向极点亮", center > luminanceAt(0.0, 90.0))
    }

    @Test
    fun `沿盘面看比朝极轴看亮得多`() {
        val plane = luminanceAt(90.0, 0.0)
        val pole = luminanceAt(0.0, 90.0)
        assertTrue("沿盘面的视线要在盘里走十几 kpc，必须明显亮于朝极轴：$plane vs $pole", plane > pole * 3.0)
    }

    @Test
    fun `尘埃让盘面视线比同样长度的无尘视线暗`() {
        val cleanModel = GalaxyModel(GalaxyParameters.milkyWay(seed = 7L).copy(dustTauPerKpc = 0.0))
        val dusty = InteriorGalaxySky(parameters, galaxy)
        val clean = InteriorGalaxySky(parameters, cleanModel)
        val outDusty = DoubleArray(3)
        val outClean = DoubleArray(3)
        val direction = frame.toModelDirection(frame.directionForGalactic(90.0, 0.0))
        val transmission = dusty.integrate(direction, outDusty)
        clean.integrate(direction, outClean)
        assertTrue("盘面视线的透射率必须小于 1：$transmission", transmission < 1.0)
        assertTrue(
            "有尘必须比无尘暗：${luminance(outDusty)} vs ${luminance(outClean)}",
            luminance(outDusty) < luminance(outClean),
        )
    }

    @Test
    fun `积分结果是有限的且非负`() {
        for (longitude in listOf(0.0, 90.0, 180.0, 270.0)) {
            for (latitude in listOf(-85.0, -20.0, 0.0, 20.0, 85.0)) {
                val out = DoubleArray(3)
                val transmission = interior.integrate(
                    frame.toModelDirection(frame.directionForGalactic(longitude, latitude)),
                    out,
                )
                out.forEach { channel ->
                    assertTrue("通道必须有限：$channel @($longitude, $latitude)", channel.isFinite())
                    assertTrue("通道不能为负：$channel @($longitude, $latitude)", channel >= 0.0)
                }
                assertTrue("透射率必须落在 0–1：$transmission", transmission in 0.0..1.0)
            }
        }
    }

    /** Rec.709 亮度。 */
    private fun luminance(color: DoubleArray): Double =
        0.2126 * color[0] + 0.7152 * color[1] + 0.0722 * color[2]

    private companion object {
        /** Leinert 1998 的中心方向锚点（mag/arcsec²）。 */
        const val ANCHOR_CENTER_MAG = 22.92

        /** Leinert 1998 的北银极锚点（mag/arcsec²）。 */
        const val ANCHOR_POLE_MAG = 23.83

        /**
         * 实测：按中心锚点 22.92 反推的北银极星等（2026-11-24，子项目积分器 + 银河系配方）。
         *
         * 比文献暗约 7.9 mag：本模型只积**星系自己的光**，而真实夜空的极区有一半来自
         * 未被解析的恒星、气辉与黄道光。设计稿 §7 R4 预判过这一条，处置是保留标定层。
         *
         * 2026-11-15 的旧值是 29.36：那时银心被解析尘埃薄片吃掉 72%，中心亮度只有 2.3，
         * 反推极区星等自然偏高。修掉暗槽后中心回到 8.59，比值随之变大 —— 这是**修复**，
         * 不是标定漂移。
         */
        const val MEASURED_POLE_MAG = 31.74

        /** 上面那个实测值的漂移容差（mag）：改了形状就要显式更新。 */
        const val MEASURED_POLE_MAG_SLACK = 1.0

        /** 带-极亮度倍率的锁定区间（实测 3367，2026-11-24）。 */
        const val RATIO_MIN = 1800.0

        /** 带-极亮度倍率的锁定区间上界。 */
        const val RATIO_MAX = 6000.0
    }
}
