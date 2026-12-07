package com.spacetraveler.flight

import com.spacetraveler.drive.ThrottleLever
import com.spacetraveler.drive.ThrottleTier
import com.spacetraveler.universe.WarpTargetKind
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 档位定标表与推力滑块映射的单测。
 *
 * 这一层是纯数学 + 纯规则，**不碰 SDK、不碰协程**，所以可以在 JVM 里秒跑。
 * 每条断言都对应方案文档（`docs/design/throttle-tiers-and-warp.md`）里的一句话，
 * 断言挂掉就说明文档与代码开始漂了。
 *
 * ## 2026-11-15：档位由"天文结构"改为"距离分级"
 *
 * 旧断言盯的是"三档共用同一把尺子（比值 7.2）"与"最低速跑完最远距离约 1 小时"。
 * 新规则下这两条都不再成立（阶梯跨 8 个数量级、顶档 20 分钟横跨宇宙），
 * 换成了三条**新的不变量**：
 *
 * 1. 阶梯首尾相接（本档上限 == 上手一档下限），没有缺口；
 * 2. 每档比值相同（≈ 10.4，逐档可改，但"同一把尺子"这条不变）；
 * 3. 顶档上限 = 可观测宇宙直径 ÷ 20 min。
 */
class ThrottleTierTest {

    /** 跃迁档的阶梯（顺序即升档顺序）。 */
    private val jumpTiers = ThrottleTier.jumpTiers

    /** ly/s → km/s。 */
    private fun kmPerSecond(lyPerSecond: Double): Double =
        lyPerSecond * ThrottleTier.KILOMETERS_PER_LIGHT_YEAR

    // ---- 一、定标规则：连续阶梯 + 20 分钟横跨宇宙（2026-11-15 改） ----

    @Test
    fun `跃迁阶梯首尾相接没有缺口`() {
        // 旧规则每档之间留 25–700 倍的缺口，落在缺口里的距离只能"一秒冲过去"。
        // 新规则要求本档上限 == 上手一档下限：任何距离都恰好有一档能容纳。
        for (index in 0 until jumpTiers.size - 1) {
            val lower = jumpTiers[index].speedBandKmPerSecond()
            val higher = jumpTiers[index + 1].speedBandKmPerSecond()
            assertEquals(
                "${jumpTiers[index].titleZh} 的上限必须等于 ${jumpTiers[index + 1].titleZh} 的下限",
                lower.max,
                higher.min,
                lower.max * 1e-12,
            )
        }
    }

    @Test
    fun `每个跃迁档的区间比值一致且约为十倍`() {
        // "每档最高速度是本档最低速的 1/10"（负责人原话，比例逐档可改）。
        // 底档 0.55 ly/s 与顶档 75.72 Mly/s 之间正好 8.14 个数量级、均分 8 档 ⇒ 10.4。
        val ratios = jumpTiers.map { it.speedBandKmPerSecond().ratio }
        ratios.forEach { ratio ->
            assertTrue("比值应约为 10.4，实际 $ratio", abs(ratio - 10.4) < 0.1)
        }
        assertTrue(
            "各档比值必须彼此接近（同一套手感、不同尺度），实际 $ratios",
            ratios.max() - ratios.min() < 0.1,
        )
    }

    @Test
    fun `顶档最高速正好是二十分钟横跨可观测宇宙直径`() {
        // 负责人原话：最高档位最高速度要求 20 分钟横跨可见宇宙直径。
        // 直径 = 2 × 45 434 Mly（星图外壳半径 13 930 Mpc），20 min = 1200 s。
        val diameterLightYears = 2.0 * 45_434.0 * 1_000_000.0
        val minutes = diameterLightYears / ThrottleTier.JUMP_TOP_MAX_LY_PER_SECOND / 60.0
        assertEquals("顶档跑完直径应正好 20 分钟", 20.0, minutes, 0.05)
        assertEquals(
            "顶档区间的上限必须就是这条标定",
            kmPerSecond(ThrottleTier.JUMP_TOP_MAX_LY_PER_SECOND),
            jumpTiers.last().speedBandKmPerSecond().max,
            1.0,
        )
    }

    @Test
    fun `顶档最高速不超过可观测宇宙标定`() {
        // 20 分钟是**硬上界**：任何一档的上限都不许超过它，否则"最远航段 10 分钟"
        // 这条玩家能感知的节奏会被打破。
        jumpTiers.forEach { tier ->
            assertTrue(
                "${tier.titleZh} 上限 ${tier.maxLightYearsPerSecond} ly/s 超过了顶档标定",
                tier.maxLightYearsPerSecond <= ThrottleTier.JUMP_TOP_MAX_LY_PER_SECOND * (1 + 1e-9),
            )
        }
    }

    @Test
    fun `底档最低速仍是 0_55 光年每秒`() {
        // 底档沿用旧行星系跃迁的下限：短航段（几十到几百 ly）的手感不变。
        assertEquals(0.55, jumpTiers.first().speedBandKmPerSecond().min / ThrottleTier.KILOMETERS_PER_LIGHT_YEAR, 1e-6)
    }

    @Test
    fun `亚光速上限被限制到 200 km每秒`() {
        // 2026-11-03 负责人指定：低速飞离天体时"天体视觉上变小应该很慢很慢"。
        // 3000 km/s 是每秒甩掉半个行星半径，观感是天体被抽走。
        assertEquals(200.0, ThrottleTier.SUBLIGHT_FORWARD_MAX_KM_PER_SECOND, 1e-9)
    }

    @Test
    fun `超巡不能为零且上限是 200_1c`() {
        assertTrue("超巡下限必须大于 0（需求明确要求）", ThrottleTier.SUPERCRUISE_MIN_KM_PER_SECOND > 0.0)
        assertEquals(
            "上限 = 旧值 2001c 的 1/10",
            ThrottleTier.LIGHT_SPEED_KM_PER_SECOND * 200.1,
            ThrottleTier.SUPERCRUISE_MAX_KM_PER_SECOND,
            1e-3,
        )
    }

    @Test
    fun `亚光速上限低于超巡下限 升档处允许速度跳变`() {
        // 负责人 2026-11-03：允许下一档从其上限升到高一档下限时出现数值跳变。
        // 这条锁的是"两档不重叠"这个前提 —— 一旦有人把亚光速上限调回去，
        // 这个断言会立刻失败，而不是等到实际飞行才发现两档粘在一起。
        val sublightTop = ThrottleTier.SUBLIGHT_FORWARD_MAX_KM_PER_SECOND
        val supercruiseBottom = ThrottleTier.SUPERCRUISE_MIN_KM_PER_SECOND
        assertTrue(
            "亚光速上限（$sublightTop）必须低于超巡下限（$supercruiseBottom）",
            sublightTop < supercruiseBottom,
        )
        val jumpRatio = supercruiseBottom / sublightTop
        assertTrue("跳变幅度应只有一倍出头，实际 $jumpRatio", jumpRatio in 1.2..2.0)
    }

    @Test
    fun `只有亚光速与超巡不是跃迁档`() {
        assertTrue(!ThrottleTier.SUBLIGHT.isJump)
        assertTrue(!ThrottleTier.SUPERCRUISE.isJump)
        assertEquals("跃迁档应有 8 个（旧规则 3 个）", 8, jumpTiers.size)
        jumpTiers.forEach { tier -> assertTrue("$tier 应算跃迁档", tier.isJump) }
    }

    // ---- 一之二、距离 → 档位（2026-11-15 新增的核心映射） ----

    @Test
    fun `距离决定升档上限`() {
        // 满杆巡航要 6–60 s 飞完的那一档。三行覆盖本项目的三种典型航段。
        assertEquals(
            "24 kly（星系内）",
            ThrottleTier.JUMP_GALACTIC,
            ThrottleTier.tierForDistance(24_000.0),
        )
        assertEquals(
            "330 kly（团外深空 → 星系）",
            ThrottleTier.JUMP_INTERGALACTIC,
            ThrottleTier.tierForDistance(330_000.0),
        )
        assertEquals(
            "45.4 Gly（可观测边缘）",
            ThrottleTier.JUMP_OBSERVABLE,
            ThrottleTier.tierForDistance(45_434_000_000.0),
        )
    }

    @Test
    fun `距离映射单调且落在阶梯内`() {
        // 距离越远档位只能越高或不变（不许出现"更远反而更慢"）。
        val samples = listOf(0.0, 1.0, 33.0, 1e3, 1e5, 1e7, 1e9, 1e11, 1e13)
        var previous = -1
        samples.forEach { distance ->
            val tier = ThrottleTier.tierForDistance(distance)
            assertTrue("$distance ly 映射出了 $tier，单调性被破坏", tier.ordinal >= previous)
            previous = tier.ordinal
            assertTrue("$distance ly 必须映射到跃迁档", tier.isJump)
        }
    }

    @Test
    fun `比底档还近和比顶档还远的距离各自夹到端点`() {
        assertEquals(ThrottleTier.JUMP_STELLAR, ThrottleTier.tierForDistance(0.0))
        assertEquals(ThrottleTier.JUMP_STELLAR, ThrottleTier.tierForDistance(-5.0))
        assertEquals(ThrottleTier.JUMP_OBSERVABLE, ThrottleTier.tierForDistance(1e15))
        // 非有限值按 0 处理：不许把 NaN 传播成"某一档"
        assertEquals(ThrottleTier.JUMP_STELLAR, ThrottleTier.tierForDistance(Double.NaN))
    }

    @Test
    fun `每条航段满杆巡航落在六到六十秒`() {
        // 这是"距离 → 档位"选 60 s 作参考时间的直接后果：
        // 上限速度（本档 max）× 60 s 必然覆盖这段距离，且最多富余一个档位比值。
        listOf(1_000.0, 24_000.0, 330_000.0, 4.0e6).forEach { distance ->
            val band = ThrottleTier.tierForDistance(distance).speedBandKmPerSecond()
            val seconds = distance * ThrottleTier.KILOMETERS_PER_LIGHT_YEAR / band.max
            assertTrue("$distance ly 满杆要 $seconds s，超出 5.7–60 s", seconds in 5.5..60.0 + 1e-6)
        }
    }

    @Test
    fun `超出顶档能力的航段落在顶档并由二十分钟标定收口`() {
        // 顶档是硬标定：90.868 Gly / 75.723 Mly per s = 1200 s。
        // 比它更远的航段（这里取 45 Gly 的团间航段）没有更高的档可升 —— 不是选档出错，
        // 而是"20 分钟横跨可见宇宙"这条标定本身决定了它要飞几分钟。
        val observable = 90_868_000_000.0
        assertEquals(ThrottleTier.JUMP_OBSERVABLE, ThrottleTier.tierForDistance(observable))
        assertEquals(ThrottleTier.JUMP_OBSERVABLE, ThrottleTier.tierForDistance(4.5e10))
        val band = ThrottleTier.JUMP_OBSERVABLE.speedBandKmPerSecond()
        val observableSeconds = observable * ThrottleTier.KILOMETERS_PER_LIGHT_YEAR / band.max
        assertEquals("可见宇宙直径必须正好 20 分钟飞完", 1_200.0, observableSeconds, 1.0)
        val legSeconds = 4.5e10 * ThrottleTier.KILOMETERS_PER_LIGHT_YEAR / band.max
        assertTrue("$legSeconds s 不该超过标定的 20 分钟", legSeconds <= 1_200.0)
    }

    // ---- 二、滑块映射：行程两端必须精确落在区间端点上 ----

    @Test
    fun `滑块行程起点在本档最低速`() {
        val tier = ThrottleTier.JUMP_STELLAR
        val speed = ThrottleLever.forwardSpeedKmPerSecond(tier, ThrottleLever.DOWNSHIFT_ZONE_END)
        val expected = tier.speedBandKmPerSecond().min
        assertEquals(expected, speed, expected * 1e-9)
    }

    @Test
    fun `滑块最上端在本档最高速`() {
        val tier = ThrottleTier.JUMP_GALACTIC
        val speed = ThrottleLever.forwardSpeedKmPerSecond(tier, ThrottleLever.TRAVEL_ZONE_END)
        val expected = tier.speedBandKmPerSecond().max
        assertEquals(expected, speed, expected * 1e-9)
    }

    @Test
    fun `越界档不再提速（速度停在最高速）`() {
        val tier = ThrottleTier.JUMP_CLUSTER
        val atTop = ThrottleLever.forwardSpeedKmPerSecond(tier, 1f)
        val atZoneStart = ThrottleLever.forwardSpeedKmPerSecond(tier, ThrottleLever.TRAVEL_ZONE_END)
        assertEquals(atZoneStart, atTop, atZoneStart * 1e-9)
    }

    @Test
    fun `对数映射是单调递增的`() {
        listOf(ThrottleTier.SUPERCRUISE, ThrottleTier.JUMP_STELLAR, ThrottleTier.JUMP_GALACTIC)
            .forEach { tier ->
                var previous = -1.0
                // 起点是本档"前进行程"的起点：亚光速 / 超巡是零速点（正中），
                // 跃迁档是降档档位边界（它们没有后退区，整根杆都是前进）
                var position = ThrottleLever.travelStartPosition(tier).toDouble()
                while (position <= ThrottleLever.TRAVEL_ZONE_END) {
                    val speed = ThrottleLever.forwardSpeedKmPerSecond(tier, position.toFloat())
                    assertTrue("$tier 在 $position 处不单调：$speed <= $previous", speed > previous)
                    previous = speed
                    position += 0.02
                }
            }
    }

    @Test
    fun `对数映射下每 10 percent 行程覆盖相同倍数`() {
        val tier = ThrottleTier.JUMP_STELLAR
        // 跃迁档没有后退区，行程从降档档位边界起算
        val start = ThrottleLever.DOWNSHIFT_ZONE_END
        val step = (ThrottleLever.TRAVEL_ZONE_END - start) / 10f
        val firstHop =
            ThrottleLever.forwardSpeedKmPerSecond(tier, start + step) /
                ThrottleLever.forwardSpeedKmPerSecond(tier, start)
        val lastHop =
            ThrottleLever.forwardSpeedKmPerSecond(tier, ThrottleLever.TRAVEL_ZONE_END) /
                ThrottleLever.forwardSpeedKmPerSecond(tier, ThrottleLever.TRAVEL_ZONE_END - step)
        assertEquals("首段与末段的倍数应相同（对数映射的意义）", firstHop, lastHop, 0.05)
        // 每段行程覆盖相同倍数 = 区间比值的十次方根。比值从档位表里读，
        // 避免"改了上限之后这里还留着一个旧的魔法数"（旧值是 72 的十次方根 1.536）。
        val expectedHop = Math.pow(tier.speedBandKmPerSecond().ratio, 0.1)
        assertEquals("每段行程的倍数应等于区间比值的十次方根", expectedHop, firstHop, 0.02)
    }

    @Test
    fun `亚光速从零起步`() {
        assertEquals(0.0, ThrottleLever.forwardSpeedKmPerSecond(ThrottleTier.SUBLIGHT, 0f), 1e-9)
        // 行程中点（不是滑块中点：下面还有降档档位与后退区）
        val midpoint = (ThrottleLever.ZERO_SPEED_POSITION + ThrottleLever.TRAVEL_ZONE_END) / 2f
        val half = ThrottleLever.forwardSpeedKmPerSecond(ThrottleTier.SUBLIGHT, midpoint)
        assertTrue(
            "行程中点应约为上限的 1/4（平方曲线，低速段好微调）",
            abs(half / ThrottleTier.SUBLIGHT_FORWARD_MAX_KM_PER_SECOND - 0.25) < 0.02,
        )
    }

    // ---- 三、降档档位 / 后退区的语义差异 ----

    @Test
    fun `最底下一档是降档档位而不是速度`() {
        (listOf(ThrottleTier.SUPERCRUISE) + jumpTiers).forEach { tier ->
            assertTrue("$tier 在最低处应请求降档", ThrottleLever.isDownshiftRequested(tier, 0f))
        }
        assertTrue(
            "亚光速已经是最低档，最低处不表示降档",
            !ThrottleLever.isDownshiftRequested(ThrottleTier.SUBLIGHT, 0f),
        )
    }

    @Test
    fun `亚光速后退区给出负速度`() {
        val fullReverse = ThrottleLever.reverseSpeedKmPerSecond(ThrottleTier.SUBLIGHT, ThrottleLever.DOWNSHIFT_ZONE_END)
        assertEquals(-ThrottleTier.SUBLIGHT_REVERSE_MAX_KM_PER_SECOND, fullReverse, 1e-9)
        assertEquals(
            "后退区边界处应为 0",
            0.0,
            ThrottleLever.reverseSpeedKmPerSecond(ThrottleTier.SUBLIGHT, ThrottleLever.ZERO_SPEED_POSITION),
            1e-9,
        )
        assertTrue(
            "越靠近边界幅度越小",
            abs(ThrottleLever.reverseSpeedKmPerSecond(ThrottleTier.SUBLIGHT, 0.10f)) < abs(fullReverse),
        )
    }

    @Test
    fun `超巡后退对称且不为零`() {
        val maxReverse = ThrottleLever.reverseSpeedKmPerSecond(ThrottleTier.SUPERCRUISE, ThrottleLever.DOWNSHIFT_ZONE_END)
        // delta 必须取**幅度**：maxReverse 是负数，直接乘 1e-9 会得到负数，
        // 而 assertEquals 在 delta < 0 时永远判失败（旧值恰好逐位相等所以没暴露）
        val tolerance = abs(maxReverse) * 1e-9
        assertEquals(-ThrottleTier.SUPERCRUISE_MAX_KM_PER_SECOND, maxReverse, tolerance)
        val nearCenter = ThrottleLever.reverseSpeedKmPerSecond(ThrottleTier.SUPERCRUISE, 0.49f)
        assertTrue("接近边界时幅度应趋向下限而不是 0", abs(nearCenter) >= ThrottleTier.SUPERCRUISE_MIN_KM_PER_SECOND * 0.999)
        assertTrue("且仍远低于上限", abs(nearCenter) < ThrottleTier.SUPERCRUISE_MIN_KM_PER_SECOND * 10)
    }

    @Test
    fun `跃迁档没有后退速度`() {
        jumpTiers.forEach { tier ->
            assertTrue("$tier 不该有后退", !ThrottleLever.hasReverseSpeed(tier))
            assertEquals("$tier 后退区应恒为 0", 0.0, ThrottleLever.reverseSpeedKmPerSecond(tier, 0.06f), 1e-9)
        }
    }

    @Test
    fun `越界判定只看最上面那一段`() {
        assertTrue(!ThrottleLever.isOverdrive(ThrottleLever.TRAVEL_ZONE_END))
        assertTrue(ThrottleLever.isOverdrive(ThrottleLever.TRAVEL_ZONE_END + 0.01f))
        assertTrue(ThrottleLever.isOverdrive(1f))
    }

    @Test
    fun `超出范围的滑块位置被夹紧`() {
        val overshoot = ThrottleLever.forwardSpeedKmPerSecond(ThrottleTier.JUMP_STELLAR, 3f)
        val atTop = ThrottleLever.forwardSpeedKmPerSecond(ThrottleTier.JUMP_STELLAR, 1f)
        assertEquals(atTop, overshoot, atTop * 1e-9)
    }

    // ---- 四、滑块 → `-1..1` 输入的归一化 ----

    @Test
    fun `亚光速行程起点是零输入`() {
        assertEquals(
            0f,
            ThrottleLever.longitudinalFraction(ThrottleTier.SUBLIGHT, ThrottleLever.ZERO_SPEED_POSITION),
            1e-6f,
        )
    }

    @Test
    fun `推到最上端是满速前进`() {
        (listOf(ThrottleTier.SUBLIGHT, ThrottleTier.SUPERCRUISE) + jumpTiers).forEach { tier ->
            assertEquals("$tier", 1f, ThrottleLever.longitudinalFraction(tier, 1f), 1e-5f)
        }
    }

    @Test
    fun `亚光速满后退要能取到负一而不是百分之二`() {
        // 亚光速后退量程只有 50 km/s；若错误地按本档上限（200）归一，
        // 满后退只会得到约 -0.25，等于"后退不动"。这条断言专门盯这个坑。
        val fraction =
            ThrottleLever.longitudinalFraction(ThrottleTier.SUBLIGHT, ThrottleLever.DOWNSHIFT_ZONE_END)
        assertEquals(-1f, fraction, 1e-5f)
    }

    @Test
    fun `跃迁档的后退区给出零输入而不是负速度`() {
        jumpTiers.forEach { tier ->
            val fraction = ThrottleLever.longitudinalFraction(tier, 0.06f)
            assertTrue("$tier 不该有后退输入，实际 $fraction", fraction >= 0f)
        }
    }

    @Test
    fun `减速行程随杆拉回变大（越靠近零速区刹车越狠）`() {
        val tier = ThrottleTier.SUBLIGHT
        // 越界档 = 满推：两个方向都按满行程算
        assertEquals("越界档应是满行程", 1f, ThrottleLever.brakeFraction(tier, 0.99f), 1e-6f)
        // 刚离开越界档下沿：几乎不减速（微调）
        assertEquals("越界档下沿应为 0", 0f, ThrottleLever.brakeFraction(tier, 0.96f), 1e-6f)
        // 零速点：满行程刹车
        assertEquals("零速点应是满行程", 1f, ThrottleLever.brakeFraction(tier, 0.5f), 1e-6f)
        // 降档档位：满行程
        assertEquals("降档档位应是满行程", 1f, ThrottleLever.brakeFraction(tier, 0.01f), 1e-6f)
        // 单调：越往下拉越大
        var previous = -1f
        var position = 0.96f
        while (position >= 0.5f) {
            val current = ThrottleLever.brakeFraction(tier, position)
            assertTrue("$position 处的减速行程不该小于更大的杆位", current >= previous - 1e-6f)
            previous = current
            position -= 0.05f
        }
    }

    @Test
    fun `降档档位覆盖整段最低行程`() {
        assertTrue("0.01 在降档档位", ThrottleLever.isInDownshiftZone(0.01f))
        assertTrue("0.029 在降档档位", ThrottleLever.isInDownshiftZone(0.029f))
        assertFalse("0.03 已离开降档档位", ThrottleLever.isInDownshiftZone(0.03f))
        assertFalse("零速点不在降档档位", ThrottleLever.isInDownshiftZone(0.5f))
    }

    // ---- 五、档位名与结构类别的兜底映射 ----

    @Test
    fun `无目标跃迁补锁的类别由速度量级反推`() {
        // 档位不再一一对应结构（2026-11-15），但补锁仍需一个"该找多大的东西"。
        assertEquals(com.spacetraveler.universe.WarpTargetKind.PLANETARY_SYSTEM, ThrottleTier.JUMP_STELLAR.jumpTargetKind)
        assertEquals(com.spacetraveler.universe.WarpTargetKind.GALAXY, ThrottleTier.JUMP_INTERGALACTIC.jumpTargetKind)
        assertEquals(com.spacetraveler.universe.WarpTargetKind.GALAXY_CLUSTER, ThrottleTier.JUMP_OBSERVABLE.jumpTargetKind)
        assertEquals(null, ThrottleTier.SUBLIGHT.jumpTargetKind)
        assertEquals(null, ThrottleTier.SUPERCRUISE.jumpTargetKind)
    }

    @Test
    fun `虚空退出截断的层级随速度量级升高`() {
        assertEquals(com.spacetraveler.universe.WarpTargetKind.PLANETARY_SYSTEM, ThrottleTier.JUMP_GALACTIC.crossingKind)
        assertEquals(com.spacetraveler.universe.WarpTargetKind.GALAXY, ThrottleTier.JUMP_GROUP.crossingKind)
        assertEquals(com.spacetraveler.universe.WarpTargetKind.GALAXY_CLUSTER, ThrottleTier.JUMP_CLUSTER.crossingKind)
    }
}
