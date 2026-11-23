package com.spacetraveler.window.demo

import com.spacetraveler.starmap.StarMapSandbox
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 观察舷窗布置与常驻展件**不重叠**的几何契约（纯常量，零 SDK）。
 *
 * ## 为什么值得单独钉
 *
 * 2026-11-13 用户反馈「圆柱星图桌面落在地面舷窗上有重叠遮挡」：地面观察窗的默认落点是
 * "正前方 1 m"，而全息星图沙盘的圆柱桌恰好立在正前方 1.05 m、半径 0.34 m ——
 * 两者在 Stage 上的投影整个套在一起。这类"两个模块各自摆自己的东西"的冲突，
 * 在截图里只表现为"看起来怪"，看不出是哪两个数打架，所以用常量关系卡住。
 *
 * 约束只有一条：地面窗的横向偏移必须 ≥ 地面窗半长轴 + 星图桌半径。
 */
class MultiPortholeLayoutTest {

    @Test
    fun `地面窗横向偏移大于等于不重叠所需的最小间距`() {
        assertTrue(
            "FLOOR_LEFT_OFFSET_M=${abs(FLOOR_LEFT_OFFSET_M)} m 小于不重叠下限 " +
                "FLOOR_CLEARANCE_MIN_M=$FLOOR_CLEARANCE_MIN_M m：桌面投影会擦到地面窗沿",
            abs(FLOOR_LEFT_OFFSET_M) >= FLOOR_CLEARANCE_MIN_M,
        )
    }

    @Test
    fun `不重叠下限等于地面椭圆半长轴加星图桌半径`() {
        // 0.30（地面窗椭圆半长轴，见 OBSERVATION_SLOTS 的 FLOOR 槽位）+ 0.34（星图桌半径）
        val semiMajorM = 0.30f
        val expected = semiMajorM + StarMapSandbox.TABLE_RADIUS_M
        assertTrue(
            "下限应取 $expected m（地面窗半长轴 + 星图桌半径），实际 $FLOOR_CLEARANCE_MIN_M m",
            abs(FLOOR_CLEARANCE_MIN_M - expected) < 1e-4f,
        )
    }

    @Test
    fun `地面窗朝玩家左侧让开而不是右侧`() {
        assertTrue(
            "偏移必须为负（Stage −X = 玩家左侧）；正负写反会让窗压到右手边那扇侧窗",
            FLOOR_LEFT_OFFSET_M < 0f,
        )
    }
}
