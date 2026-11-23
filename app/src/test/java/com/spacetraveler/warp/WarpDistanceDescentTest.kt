package com.spacetraveler.warp

import com.spacetraveler.drive.ThrottleTier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 距离降档阶梯的单测（规则来源：负责人 2026-11-16）。
 *
 * ## 锁的是这三条
 *
 * 1. 判据是"剩余距离装不进**下一档**的 60 s 行程"，一次只降一档；
 * 2. 地板是 [ThrottleTier.JUMP_STELLAR]：再往下就是退出跃迁，必须由玩家在 10 s 窗口里拉杆；
 * 3. 节拍是 5 s（常量），所以**同一段里不会两次判定之间夹着第二次降档**（会话侧按它计时）。
 *
 * 为什么用纯函数锁：跃迁手感靠模拟器验不全（KB C13：没有可自动化的输入链路），
 * 而这里全是纯数据关系，JVM 里能一次钉住所有边界。
 */
class WarpDistanceDescentTest {

    @Test
    fun `剩余距离装不进下一档 60 秒行程时该降一档`() {
        // 星系团跃迁档（7）的下一档（6）满杆 67 170 ly/s → 60 s 行程 4.03 Mly。
        // 剩余 3 Mly 装得进 ⇒ 当前档已经过剩 ⇒ 该降。
        assertTrue(
            "3 Mly < 4.03 Mly 应该降档",
            WarpDistanceDescent.shouldDescend(3.0e6, ThrottleTier.JUMP_CLUSTER),
        )
    }

    @Test
    fun `剩余距离还装得进下一档时不降`() {
        // 剩 10 Mly：下一档（6）要飞 148 s > 60 s ⇒ 降下去会把这段拖长
        assertFalse(
            WarpDistanceDescent.shouldDescend(1.0e7, ThrottleTier.JUMP_CLUSTER),
        )
    }

    @Test
    fun `目标在门口时一定满足降档条件`() {
        assertTrue(WarpDistanceDescent.shouldDescend(1e-6, ThrottleTier.JUMP_OBSERVABLE))
        assertTrue(WarpDistanceDescent.shouldDescend(1.0, ThrottleTier.JUMP_GALACTIC))
    }

    @Test
    fun `一次只降一档`() {
        // 剩 1 ly，顶档（9）离它差 7 档，但阶梯必须一步一步走
        assertEquals(
            ThrottleTier.JUMP_SUPERCLUSTER,
            WarpDistanceDescent.descendTarget(1.0, ThrottleTier.JUMP_OBSERVABLE),
        )
        assertEquals(
            ThrottleTier.JUMP_CLUSTER,
            WarpDistanceDescent.descendTarget(1.0, ThrottleTier.JUMP_SUPERCLUSTER),
        )
    }

    @Test
    fun `恒星际跃迁档不再自动降档`() {
        // 负责人 2026-11-16：最后一档**不自动降到行星系超巡** ——
        // 那是"退出跃迁"，落点从"行星系旁"变成"虚空"，必须玩家在 10 s 窗口里决定
        assertFalse(WarpDistanceDescent.isAutoDescentAllowed(ThrottleTier.JUMP_STELLAR))
        assertFalse(WarpDistanceDescent.shouldDescend(0.1, ThrottleTier.JUMP_STELLAR))
        assertNull(WarpDistanceDescent.descendTarget(0.1, ThrottleTier.JUMP_STELLAR))
    }

    @Test
    fun `非跃迁档不参与距离降档`() {
        assertFalse(WarpDistanceDescent.shouldDescend(1.0, ThrottleTier.SUPERCRUISE))
        assertFalse(WarpDistanceDescent.shouldDescend(1.0, ThrottleTier.SUBLIGHT))
        assertNull(WarpDistanceDescent.descendTarget(1.0, ThrottleTier.SUPERCRUISE))
    }

    @Test
    fun `到站与脏数据一律不降档`() {
        // 到站那一帧剩余是 0（夹过下界），不能再触发一次降档 —— 那会把"到达"变成"又慢一档"
        assertFalse(WarpDistanceDescent.shouldDescend(0.0, ThrottleTier.JUMP_GALACTIC))
        assertFalse(WarpDistanceDescent.shouldDescend(-1.0, ThrottleTier.JUMP_GALACTIC))
        assertFalse(
            WarpDistanceDescent.shouldDescend(Double.NaN, ThrottleTier.JUMP_GALACTIC),
        )
        assertFalse(
            WarpDistanceDescent.shouldDescend(Double.POSITIVE_INFINITY, ThrottleTier.JUMP_GALACTIC),
        )
    }

    @Test
    fun `判据与距离决定档位是同一个标准`() {
        // 两条规则必须同源：`tierForDistance(剩余) < 当前档` ⇔ 剩余装不进下一档的 60 s 行程。
        // 一旦漂开，就会出现"升档上限说该在这档、距离降档说该走"的自相矛盾。
        val tiers = ThrottleTier.jumpTiers
        for (index in 1 until tiers.size) {
            val tier = tiers[index]
            val lower = tiers[index - 1]
            val justFits = lower.maxLightYearsPerSecond * ThrottleTier.REFERENCE_TRANSIT_SECONDS
            assertFalse(
                "$tier：剩余正好等于下一档 60 s 行程时不该降",
                WarpDistanceDescent.shouldDescend(justFits * 1.01, tier),
            )
            assertTrue(
                "$tier：剩余略小于下一档 60 s 行程时该降",
                WarpDistanceDescent.shouldDescend(justFits * 0.99, tier),
            )
        }
    }

    @Test
    fun `节拍常量是负责人给的 5 秒`() {
        assertEquals(5.0, WarpDistanceDescent.CHECK_INTERVAL_SECONDS, 1e-9)
        assertEquals(ThrottleTier.JUMP_STELLAR, WarpDistanceDescent.AUTO_DESCENT_FLOOR)
    }

    // ---------------------------------------------------------------------
    // 触界降档的档位预算（2026-11-16 负责人：先留触界，剩下的给距离）
    // ---------------------------------------------------------------------

    @Test
    fun `飞往星系团时距离降档留住两档给触界`() {
        // 团 → 星系、星系 → 行星系 = 2 次触界，各要一档。
        // 判据是"降这一档之后还留得下两档"：
        //   星系际（5）还可以降（降到星系内，剩 4、3 两档给两次触界）；
        //   星系内（4）不能再降（降到星区就只剩 3 一档，星系触界之后没档可用了）。
        assertTrue(
            "星系际跃迁还可以降一档，降完仍留两档给触界",
            WarpDistanceDescent.isAutoDescentAllowed(ThrottleTier.JUMP_INTERGALACTIC, reservedTiers = 2),
        )
        assertFalse(
            "星系内跃迁不能再降：那一档要留给星系触界",
            WarpDistanceDescent.isAutoDescentAllowed(ThrottleTier.JUMP_GALACTIC, reservedTiers = 2),
        )
        assertNull(
            "剩余 0.1 ly 也降不动：档位要留给两次触界",
            WarpDistanceDescent.descendTarget(0.1, ThrottleTier.JUMP_GALACTIC, reservedTiers = 2),
        )
    }

    @Test
    fun `飞往星系时只留一档`() {
        assertTrue(
            WarpDistanceDescent.isAutoDescentAllowed(ThrottleTier.JUMP_GALACTIC, reservedTiers = 1),
        )
        assertFalse(
            WarpDistanceDescent.isAutoDescentAllowed(ThrottleTier.JUMP_SECTOR, reservedTiers = 1),
        )
    }

    @Test
    fun `预留学不改变不预留时的旧行为`() {
        // 直接飞行星系（终点）时没有触界可留，档位可以一路花到地板
        assertTrue(WarpDistanceDescent.isAutoDescentAllowed(ThrottleTier.JUMP_SECTOR, reservedTiers = 0))
        assertFalse(WarpDistanceDescent.isAutoDescentAllowed(ThrottleTier.JUMP_STELLAR, reservedTiers = 0))
        assertEquals(
            ThrottleTier.JUMP_GALACTIC,
            WarpDistanceDescent.descendTarget(1.0, ThrottleTier.JUMP_INTERGALACTIC, reservedTiers = 0),
        )
    }

    @Test
    fun `预留学超过可用档数时不会算出负数档`() {
        // 脏参数（例如表里出现 99 层结构）只应该"不许降"，不能抛异常或返回非法档位
        assertFalse(WarpDistanceDescent.isAutoDescentAllowed(ThrottleTier.JUMP_OBSERVABLE, reservedTiers = 99))
        assertNull(WarpDistanceDescent.descendTarget(0.1, ThrottleTier.JUMP_OBSERVABLE, reservedTiers = 99))
        // 负数按 0 处理：与"不预留"完全一致
        assertFalse(WarpDistanceDescent.isAutoDescentAllowed(ThrottleTier.JUMP_STELLAR, reservedTiers = -5))
        assertTrue(WarpDistanceDescent.isAutoDescentAllowed(ThrottleTier.JUMP_SECTOR, reservedTiers = -5))
    }
}
