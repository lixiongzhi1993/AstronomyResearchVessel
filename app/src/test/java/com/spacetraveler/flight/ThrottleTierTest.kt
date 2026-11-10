package com.spacetraveler.flight

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 档位定标表与推力滑块映射的单测。
 *
 * 这一层是纯数学 + 纯规则，**不碰 SDK、不碰协程**，所以可以在 JVM 里秒跑。
 * 每条断言都对应方案文档（`docs/design/throttle-tiers-and-warp.md`）里的一句话，
 * 断言挂掉就说明文档与代码开始漂了。
 */
class ThrottleTierTest {

    // ---- 一、定标规则：上限 = 旧值的 1/10，下限不动（2026-11-03 改） ----

    @Test
    fun `跃迁三档的上限约为下限的 7 倍`() {
        // 旧规则是"最低速 1 小时 / 最高速 50 秒"，三档比值恒为 72。
        // 2026-11-03 把上限一律压到 1/10、下限不动之后，比值降到约 7.2 ——
        // 三条都落在 7.14–7.28 之间，所以这条断言盯的是"三档仍共用同一把尺子"。
        val ratios =
            listOf(ThrottleTier.JUMP_SYSTEM, ThrottleTier.JUMP_GALAXY, ThrottleTier.JUMP_CLUSTER)
                .map { it.speedBandKmPerSecond().ratio }
        ratios.forEach { ratio ->
            assertTrue("三档比值应约为 7.2，实际 $ratio", abs(ratio - 7.2) < 0.15)
        }
        assertTrue(
            "三档比值必须彼此接近（同一套手感、不同尺度），实际 $ratios",
            ratios.max() - ratios.min() < 0.2,
        )
    }

    @Test
    fun `行星系跃迁最低速跑完最远距离约 1 小时`() {
        val farthestLy = 2_000.0
        val minLyPerSecond = ThrottleTier.JUMP_SYSTEM_MIN_LY_PER_SECOND
        val hours = farthestLy / minLyPerSecond / 3600.0
        assertTrue("应约为 1 小时，实际 $hours h", hours in 0.9..1.2)
    }

    @Test
    fun `行星系跃迁最高速跑完最远距离约 500 秒`() {
        // 上限从 40 ly/s 压到 4 ly/s（1/10），50 s 跟着变成 500 s。
        // 这是这次"上限一律 1/10"的**已知代价**，记在
        // docs/changes/2026-11-03-cruise-dropout-and-speed-caps.md §5。
        val farthestLy = 2_000.0
        val maxLyPerSecond = ThrottleTier.JUMP_SYSTEM_MAX_LY_PER_SECOND
        val seconds = farthestLy / maxLyPerSecond
        assertTrue("应约为 500 s，实际 $seconds s", seconds in 400.0..600.0)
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
        listOf(
            ThrottleTier.JUMP_SYSTEM,
            ThrottleTier.JUMP_GALAXY,
            ThrottleTier.JUMP_CLUSTER,
        ).forEach { tier -> assertTrue("$tier 应算跃迁档", tier.isJump) }
    }

    // ---- 二、滑块映射：行程两端必须精确落在区间端点上 ----

    @Test
    fun `滑块行程起点在本档最低速`() {
        val tier = ThrottleTier.JUMP_SYSTEM
        val speed = ThrottleLever.forwardSpeedKmPerSecond(tier, ThrottleLever.DOWNSHIFT_ZONE_END)
        val expected = ThrottleTier.JUMP_SYSTEM_MIN_LY_PER_SECOND * ThrottleTier.KILOMETERS_PER_LIGHT_YEAR
        assertEquals(expected, speed, expected * 1e-9)
    }

    @Test
    fun `滑块最上端在本档最高速`() {
        val tier = ThrottleTier.JUMP_GALAXY
        val speed = ThrottleLever.forwardSpeedKmPerSecond(tier, ThrottleLever.TRAVEL_ZONE_END)
        val expected =
            ThrottleTier.JUMP_GALAXY_MAX_KLY_PER_SECOND * 1_000.0 * ThrottleTier.KILOMETERS_PER_LIGHT_YEAR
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
        listOf(ThrottleTier.SUPERCRUISE, ThrottleTier.JUMP_SYSTEM, ThrottleTier.JUMP_GALAXY).forEach { tier ->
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
        val tier = ThrottleTier.JUMP_SYSTEM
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
        listOf(
            ThrottleTier.SUPERCRUISE,
            ThrottleTier.JUMP_SYSTEM,
            ThrottleTier.JUMP_GALAXY,
            ThrottleTier.JUMP_CLUSTER,
        ).forEach { tier ->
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
        listOf(
            ThrottleTier.JUMP_SYSTEM,
            ThrottleTier.JUMP_GALAXY,
            ThrottleTier.JUMP_CLUSTER,
        ).forEach { tier ->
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
        val overshoot = ThrottleLever.forwardSpeedKmPerSecond(ThrottleTier.JUMP_SYSTEM, 3f)
        val atTop = ThrottleLever.forwardSpeedKmPerSecond(ThrottleTier.JUMP_SYSTEM, 1f)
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
        listOf(
            ThrottleTier.SUBLIGHT,
            ThrottleTier.SUPERCRUISE,
            ThrottleTier.JUMP_SYSTEM,
            ThrottleTier.JUMP_GALAXY,
            ThrottleTier.JUMP_CLUSTER,
        ).forEach { tier ->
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
        listOf(
            ThrottleTier.JUMP_SYSTEM,
            ThrottleTier.JUMP_GALAXY,
            ThrottleTier.JUMP_CLUSTER,
        ).forEach { tier ->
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
}

