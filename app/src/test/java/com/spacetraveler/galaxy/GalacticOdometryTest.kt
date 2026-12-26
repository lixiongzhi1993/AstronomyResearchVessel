package com.spacetraveler.galaxy

import com.spacetraveler.math.DoubleVec3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 星系内位置追踪的纯函数锁（方案 §3.1 / §3.3）。
 *
 * 为什么值得单独锁：这一类的输出直接决定"天图什么时候重烘"。判据错一档的两种后果都很贵 ——
 * 太敏感 → 每飞几百 AU 就烘一张 9.3 s 的图；太迟钝 → 换图时天明显跳一下。
 * 两个阈值是预研实测值，改动必须让这里的用例跟着变。
 */
class GalacticOdometryTest {

    /** 太阳位置：8.15 kpc、盘面内、进入点的方位角基线。 */
    private val homeObserver = GalacticObserver(galaxyId = "galaxy:test", radiusKpc = 8.15, heightKpc = 0.0, azimuthDegrees = 0.0)

    /** 盘半径取 3 倍太阳半径：夹紧上下限都离基线很远，测试不会被夹紧意外干扰。 */
    private val diskRadiusKpc = 24.0

    /** 盘面朝向取"无旋转"：`tilt = 0 / roll = 0` 时模型方向 = 天球方向，算式一眼可验。 */
    private val levelFrame = GalacticFrame(tiltDegrees = 0.0, rollDegrees = 0.0)

    /** 天球里的 `+X`：模型系里也是 `+X`（无旋转时两者同向）。 */
    private val skyPlusX = DoubleVec3(1.0, 0.0, 0.0)

    /** 天球里的 `+Y`：模型系的北银极方向。 */
    private val skyPlusY = DoubleVec3(0.0, 1.0, 0.0)

    /** 天球里的 `+Z`：模型系的 `l = 90°` 方向（切向）。 */
    private val skyPlusZ = DoubleVec3(0.0, 0.0, 1.0)

    /** 把光年换成 kpc，方便用例直接写"飞多少 kpc"。 */
    private fun kpcToLightYears(kpc: Double): Double = kpc * GalacticOdometry.LIGHT_YEARS_PER_KPC

    /** 造一个已进入星系的追踪器。 */
    private fun tracking(): GalacticOdometry {
        val odometry = GalacticOdometry()
        odometry.enter(homeObserver, diskRadiusKpc, levelFrame)
        return odometry
    }

    @Test
    fun `进入时观察者就是基线 且不触发重烘`() {
        val odometry = tracking()
        val observer = odometry.observer ?: error("进入之后必须有观察者")
        assertEquals(homeObserver.galaxyId, observer.galaxyId)
        assertEquals(homeObserver.radiusKpc, observer.radiusKpc, 1e-9)
        assertEquals(0.0, observer.heightKpc, 1e-9)
        assertEquals("方位角是相对进入点的，进入时必须是 0", 0.0, observer.azimuthDegrees, 1e-9)
        assertFalse("刚进入不该再烘一张", odometry.rebakeDue())
    }

    @Test
    fun `径向走 0_29 kpc 不重烘 0_31 kpc 重烘`() {
        val below = tracking()
        below.advance(kpcToLightYears(0.29), skyPlusX)
        assertFalse("阈值 0.30 kpc 以内不该换图（实际差 %.3f）".format(0.29), below.rebakeDue())

        val above = tracking()
        above.advance(kpcToLightYears(0.31), skyPlusX)
        assertTrue("超过 0.30 kpc 必须换图", above.rebakeDue())
    }

    @Test
    fun `径向位移直接加在半径上并沿同一方向累积`() {
        val odometry = tracking()
        odometry.advance(kpcToLightYears(0.20), skyPlusX)
        odometry.advance(kpcToLightYears(0.20), skyPlusX)
        val observer = odometry.observer ?: error("仍在跟踪")
        assertEquals("8.15 + 0.20 + 0.20", 8.55, observer.radiusKpc, 1e-6)
        assertEquals(0.0, observer.heightKpc, 1e-9)
        assertEquals("沿半径直飞不改方位角", 0.0, observer.azimuthDegrees, 1e-6)
    }

    @Test
    fun `纵向走 0_41 kpc 才重烘`() {
        val below = tracking()
        below.advance(kpcToLightYears(0.39), skyPlusY)
        assertFalse("纵向阈值 0.40 kpc 以内不换图", below.rebakeDue())
        assertEquals(0.39, below.observer?.heightKpc ?: Double.NaN, 1e-6)

        val above = tracking()
        above.advance(kpcToLightYears(0.41), skyPlusY)
        assertTrue("超过 0.40 kpc 必须换图", above.rebakeDue())
    }

    @Test
    fun `切向飞行只转方位角 不重烘`() {
        val odometry = tracking()
        // 1 kpc 的切向位移：半径从 8.15 涨到 hypot(8.15, 1) ≈ 8.21，只差 0.06 kpc
        odometry.advance(kpcToLightYears(1.0), skyPlusZ)
        val observer = odometry.observer ?: error("仍在跟踪")
        assertEquals(8.211, observer.radiusKpc, 1e-3)
        assertFalse("切向不触发重烘（方位角靠转天球免费覆盖）", odometry.rebakeDue())
        assertEquals(
            "方位角约 atan(1 / 8.15) ≈ 7.0°",
            6.997,
            observer.azimuthDegrees,
            1e-2,
        )
    }

    @Test
    fun `方位角绕行超过 180 度仍然连续累积`() {
        val odometry = tracking()
        // 沿半径 8.15 kpc 的圆做切向小步（每步 0.02 kpc ≈ 0.14°，共约 200°）：累计过 180° 之后仍在
        // 同一个方向上继续加，而不是在 ±180° 处翻成 -180（那会让天球实体反向猛转一圈）。
        // 步长要小：欧拉积分走切线每步会把半径往外推一点，40 步 0.71 kpc 会涨到 9.3（那就触发重烘了）。
        repeat(1_420) {
            val observer = odometry.observer ?: error("仍在跟踪")
            val phi = Math.toRadians(observer.azimuthDegrees)
            val tangent = DoubleVec3(-kotlin.math.sin(phi), 0.0, kotlin.math.cos(phi))
            odometry.advance(kpcToLightYears(0.02), tangent)
        }
        val azimuth = odometry.observer?.azimuthDegrees ?: Double.NaN
        assertTrue("累计方位角应当超过 180°（实际 %.1f°）".format(azimuth), azimuth > 180.0)
        assertTrue("也不该超过半圈太多（实际 %.1f°）".format(azimuth), azimuth < 240.0)
        assertEquals("小步绕圈时半径基本不变", 8.15, odometry.observer?.radiusKpc ?: Double.NaN, 0.1)
        assertTrue("大角度绕圈要更新盘内采样位置", odometry.rebakeDue())
    }

    @Test
    fun `半径读数夹在盘半径的 0_25 到 1_30 倍之间`() {
        val odometry = tracking()
        // 一直朝盘外飞：基线 8.15 + 40 kpc 远超 1.30 × 24 = 31.2
        odometry.advance(kpcToLightYears(40.0), skyPlusX)
        val observer = odometry.observer ?: error("仍在跟踪")
        assertEquals(
            "飞出盘外时半径读数被夹到上限",
            GalacticOdometry.MAX_RADIUS_FRACTION * diskRadiusKpc,
            observer.radiusKpc,
            1e-9,
        )
        assertEquals(GalacticOdometry.bucketKeyOf(homeObserver.galaxyId, 31.2, 0.0), odometry.bucketKey())

        // 反向：一路朝里飞，读数被夹在下限（贴核球）
        val inward = tracking()
        inward.advance(kpcToLightYears(2.5), DoubleVec3(-1.0, 0.0, 0.0))
        assertEquals(
            "钻进核球时半径读数被夹到下限",
            GalacticOdometry.MIN_RADIUS_FRACTION * diskRadiusKpc,
            inward.observer?.radiusKpc ?: Double.NaN,
            1e-9,
        )
    }

    @Test
    fun `没有里程或不在星系内时不积分`() {
        val odometry = tracking()
        odometry.advance(0.0, skyPlusX)
        odometry.advance(-5.0, skyPlusX)
        assertEquals("零与负里程都不该动", 8.15, odometry.observer?.radiusKpc ?: Double.NaN, 1e-9)

        odometry.advance(kpcToLightYears(1.0), DoubleVec3(0.0, 0.0, 0.0))
        assertEquals("退化方向不该动", 8.15, odometry.observer?.radiusKpc ?: Double.NaN, 1e-9)

        odometry.leave()
        assertNull("离开之后没有观察者", odometry.observer)
        assertFalse(odometry.isTracking)
        assertFalse("不在星系内不重烘", odometry.rebakeDue())
        assertNull("不在星系内没有桶号", odometry.bucketKey())
        odometry.advance(kpcToLightYears(1.0), skyPlusX)
        assertNull(odometry.observer)
    }

    @Test
    fun `换星系时基线重置`() {
        val odometry = tracking()
        odometry.advance(kpcToLightYears(3.0), skyPlusX)
        odometry.advance(kpcToLightYears(0.5), skyPlusZ)
        assertTrue("飞了这么远肯定该换图", odometry.rebakeDue())

        val next = GalacticObserver(galaxyId = "galaxy:next", radiusKpc = 4.0, heightKpc = 0.2, azimuthDegrees = 0.0)
        odometry.enter(next, diskRadiusKpc = 10.0, frame = levelFrame)
        val observer = odometry.observer ?: error("进入新星系之后必须有观察者")
        assertEquals("galaxy:next", observer.galaxyId)
        assertEquals(4.0, observer.radiusKpc, 1e-9)
        assertEquals(0.2, observer.heightKpc, 1e-9)
        assertEquals("方位角基线必须重置", 0.0, observer.azimuthDegrees, 1e-9)
        assertFalse("换星系之后参照也换过，不该立刻重烘", odometry.rebakeDue())
    }

    @Test
    fun `markBaked 之后同一位置不再重复重烘`() {
        val odometry = tracking()
        odometry.advance(kpcToLightYears(0.31), skyPlusX)
        assertTrue(odometry.rebakeDue())
        odometry.markBaked()
        assertFalse("烘过之后同一位置不该再要一张", odometry.rebakeDue())

        odometry.advance(kpcToLightYears(0.31), skyPlusX)
        assertTrue("再走一个阈值又该烘", odometry.rebakeDue())
    }

    @Test
    fun `小盘星系的进入点不被夹掉`() {
        // 配方盘半径最小 6 kpc，而进入点固定 8.15 kpc（太阳位置）。
        // 若上限还按 1.30 × 6 = 7.8 夹，进入点就被夹到 7.8，
        // 抵达那张图（按 8.15 烘）与跟随基线（按 7.8 烘）会落在不同桶里 ——
        // 表现是"刚进小星系，天立刻换了一张"。
        val small = GalacticOdometry()
        small.enter(homeObserver, diskRadiusKpc = 6.0, frame = levelFrame)
        val observer = small.observer ?: error("进入之后必须有观察者")
        assertEquals("进入点必须原样保留", 8.15, observer.radiusKpc, 1e-9)
        assertEquals(
            "进入点桶必须与抵达那张天图的键一致",
            GalacticOdometry.bucketKeyOf(homeObserver.galaxyId, 8.15, 0.0),
            small.bucketKey(),
        )
        // 朝里飞仍然能夹到下限（0.25 × 6 = 1.5），说明夹紧没被整体关掉
        small.advance(kpcToLightYears(8.0), DoubleVec3(-1.0, 0.0, 0.0))
        assertEquals(
            "贴核球时仍夹在下限",
            GalacticOdometry.MIN_RADIUS_FRACTION * 6.0,
            small.observer?.radiusKpc ?: Double.NaN,
            1e-9,
        )
    }

    @Test
    fun `盘面倾斜时天球位移按模型系换算`() {
        // tilt = 90°：盘面立起来 —— 天球 +Y 不再等于北银极，而是落在盘面内
        // （`GalacticFrame` 的 rotate 给出 poleSky = +Z、centerSky = -X、eastSky = -Y，
        //  所以天球 +Y 在模型系里是 -Z ⇒ 沿它飞是**切向**而不是纵向）
        val tilted = GalacticOdometry()
        tilted.enter(homeObserver, diskRadiusKpc, GalacticFrame(tiltDegrees = 90.0, rollDegrees = 0.0))
        tilted.advance(kpcToLightYears(1.0), skyPlusY)
        assertEquals(
            "倾斜 90° 后高度不再变化（天球 +Y 已不在极轴方向）",
            0.0,
            tilted.observer?.heightKpc ?: Double.NaN,
            1e-6,
        )
        assertEquals(
            "改为切向位移：半径从 8.15 涨到 hypot(8.15, 1) ≈ 8.211",
            8.211,
            tilted.observer?.radiusKpc ?: Double.NaN,
            1e-3,
        )
    }

    @Test
    fun `飞出 1_30 倍盘半径才算离开星系`() {
        // 盘半径 24 kpc ⇒ 边界 1.30 × 24 = 31.2 kpc（进入点 8.15 远在界内）
        val odometry = tracking()
        assertEquals(31.2, odometry.boundaryRadiusKpc, 1e-9)
        assertFalse("刚进入不该判成已离开", odometry.hasLeftDisk())

        odometry.advance(kpcToLightYears(22.9), skyPlusX) // 8.15 + 22.9 = 31.05
        assertFalse("还差一点不该越界（原始半径 %.3f）".format(odometry.rawRadiusKpc), odometry.hasLeftDisk())

        odometry.advance(kpcToLightYears(0.3), skyPlusX) // 31.35
        assertTrue("越过 31.2 就必须判成离开", odometry.hasLeftDisk())
        assertEquals("原始半径不夹紧", 31.35, odometry.rawRadiusKpc, 1e-6)
        assertEquals(
            "读数仍然夹在边界（天图在盘外没有意义）",
            GalacticOdometry.MAX_RADIUS_FRACTION * diskRadiusKpc,
            odometry.observer?.radiusKpc ?: Double.NaN,
            1e-9,
        )
    }

    @Test
    fun `朝里飞永远不会越界`() {
        // 反方向一路飞 100 kpc：半径穿到另一侧也只有 ~92 kpc 的**弦**，
        // 但原始半径是 |8.15 - 100| = 91.85 —— 这里要保证的是"往盘心飞不触发"，
        // 所以只用 7 kpc：8.15 - 7 = 1.15 kpc，远离边界
        val odometry = tracking()
        odometry.advance(kpcToLightYears(7.0), DoubleVec3(-1.0, 0.0, 0.0))
        assertFalse(odometry.hasLeftDisk())
    }

    @Test
    fun `小星系的边界至少比进入点再远 20 趴`() {
        // 盘半径 6 kpc ⇒ 1.30 × 6 = 7.8 kpc，但进入点固定 8.15 kpc：
        // 若边界只按 1.30R 算，抵达那一帧就会判"已离开"，天球与离别动画立刻被触发。
        val small = GalacticOdometry()
        small.enter(homeObserver, diskRadiusKpc = 6.0, frame = levelFrame)
        assertEquals(
            "边界取 max(1.30R, 进入点 × 1.20)",
            8.15 * GalacticOdometry.BOUNDARY_ENTRY_MARGIN,
            small.boundaryRadiusKpc,
            1e-9,
        )
        assertFalse("刚进入必须仍在界内", small.hasLeftDisk())

        small.advance(kpcToLightYears(1.7), skyPlusX) // 9.85 > 9.78
        assertTrue("再往外飞一点就该越界", small.hasLeftDisk())
    }

    @Test
    fun `离开星系之后边界与原始半径都清零`() {
        val odometry = tracking()
        odometry.advance(kpcToLightYears(30.0), skyPlusX)
        assertTrue(odometry.hasLeftDisk())

        odometry.leave()
        assertEquals("边界随跟踪一起清空", 0.0, odometry.boundaryRadiusKpc, 1e-9)
        assertEquals("不在星系内原始半径为 0", 0.0, odometry.rawRadiusKpc, 1e-9)
        assertFalse("不在星系内不可能越界", odometry.hasLeftDisk())
    }
}


