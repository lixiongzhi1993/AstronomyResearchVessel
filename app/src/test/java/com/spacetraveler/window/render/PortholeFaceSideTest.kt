package com.spacetraveler.window.render

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 舷窗"从哪一侧看"的判定契约（纯函数，零 SDK）。
 *
 * 这条判定决定**窗里画 Portal 星空还是透明玻璃**（负责人 2026-11-04 反馈：从房间外看
 * 舷窗背面是一块黑片）。它必须是纯函数，否则这一段只能在真机 / 模拟器上用眼睛试。
 *
 * 三个必须钉死的性质：
 * 1. 远离窗面时按法线符号分侧（房间侧 / 背面）；
 * 2. 站在窗面附近抖动**不换侧**（否则会每帧在星空与玻璃之间闪）；
 * 3. 真的走到另一侧之后必须换过去（消抖不能把换侧永久卡死）。
 */
class PortholeFaceSideTest {

    /**
     * 第一次判定（`previous == null`）：按符号直接给结论，不带消抖。
     *
     * 为什么首次不能消抖：开局玩家站在房间正中，眼位到窗面通常有 1 m 以上，
     * 符号本身就很确定；这里再叠一层消抖只会让"开局那一刻"的默认值（房间侧）残留。
     */
    @Test
    fun `首次判定按有符号距离的符号分侧`() {
        assertEquals("眼睛在法线一侧 = 房间侧", true, viewedFromRoomSide(signedDistanceM = 1.2f, previous = null))
        assertEquals("眼睛在法线反侧 = 背面", false, viewedFromRoomSide(signedDistanceM = -1.2f, previous = null))
        assertEquals("恰好落在窗面上按房间侧处理（默认值一致）", true, viewedFromRoomSide(0f, null))
    }

    /**
     * 已在房间侧：向背面走过中线，但没超过消抖距离 → **仍然算房间侧**。
     *
     * 这是防闪的核心：玩家把脸贴到窗面上时眼位会越过窗面几毫米，
     * 若此时立刻换侧，画面会在星空与玻璃之间高频跳变。
     */
    @Test
    fun `房间侧跨过中线但未超消抖距离时不换侧`() {
        val hysteresis = FACE_SIDE_HYSTERESIS_M
        assertEquals(
            "越过中线 1 mm 仍在消抖带内",
            true,
            viewedFromRoomSide(signedDistanceM = -0.001f, previous = true, hysteresisM = hysteresis),
        )
        assertEquals(
            "差 1 mm 到消抖边界仍算房间侧（消抖带是开区间）",
            true,
            viewedFromRoomSide(
                signedDistanceM = -(hysteresis - 0.001f),
                previous = true,
                hysteresisM = hysteresis,
            ),
        )
    }

    /**
     * 消抖边界值本身归"要换过去的那一侧"。
     *
     * 判据是 `signed > -hysteresis` 才留在房间侧，所以恰好等于 `-hysteresis` 时已经换侧。
     * 把这条写成断言是为了让"边界属于谁"有明文，而不是留给下一个人从浮点比较里猜。
     */
    @Test
    fun `恰好等于消抖距离时换到背面`() {
        val hysteresis = FACE_SIDE_HYSTERESIS_M
        assertEquals(
            "边界值归换侧的一侧",
            false,
            viewedFromRoomSide(signedDistanceM = -hysteresis, previous = true, hysteresisM = hysteresis),
        )
    }

    /** 已在房间侧：越过消抖距离 → 换到背面（消抖带必须能走出去）。 */
    @Test
    fun `房间侧越过消抖距离后换到背面`() {
        val hysteresis = FACE_SIDE_HYSTERESIS_M
        assertEquals(
            "越过消抖距离再多 1 mm 必须换侧",
            false,
            viewedFromRoomSide(signedDistanceM = -(hysteresis + 0.001f), previous = true, hysteresisM = hysteresis),
        )
        assertEquals(
            "走到墙外半米更要换侧",
            false,
            viewedFromRoomSide(signedDistanceM = -0.5f, previous = true, hysteresisM = hysteresis),
        )
    }

    /**
     * 已在背面：必须走过中线**再超出**消抖距离才回房间侧。
     *
     * 与上一组对称：从背面往房间走时，中线附近同样有一段抖动带。
     */
    @Test
    fun `背面回到房间侧需要越过中线加消抖距离`() {
        val hysteresis = FACE_SIDE_HYSTERESIS_M
        assertEquals(
            "刚过中线（1 mm）仍然算背面",
            false,
            viewedFromRoomSide(signedDistanceM = 0.001f, previous = false, hysteresisM = hysteresis),
        )
        assertEquals(
            "恰好等于消抖距离仍然算背面",
            false,
            viewedFromRoomSide(signedDistanceM = hysteresis, previous = false, hysteresisM = hysteresis),
        )
        assertEquals(
            "超出消抖距离才回到房间侧",
            true,
            viewedFromRoomSide(signedDistanceM = hysteresis + 0.001f, previous = false, hysteresisM = hysteresis),
        )
    }

    /**
     * 抖动序列不产生换侧：模拟站在窗面附近 ±1 cm 来回呼吸一次。
     *
     * 这是"背面玻璃"这条需求里唯一的观感风险（闪黑 / 闪玻璃），
     * 用一串真实抖动值跑一遍，比只看单个阈值更贴近现场。
     */
    @Test
    fun `窗面附近的毫米级抖动序列不会换侧`() {
        val hysteresis = FACE_SIDE_HYSTERESIS_M
        val jitter =
            listOf(
                -0.009f, 0.004f, -0.006f, 0.010f, -0.003f, 0.002f, -0.010f, 0.008f, 0f, -0.007f,
            )
        var side = true // 开局在房间侧
        for (signedM in jitter) {
            side = viewedFromRoomSide(signedM, previous = side, hysteresisM = hysteresis)
            assertEquals("抖动 ${signedM} m 不应换侧", true, side)
        }
    }

    /**
     * 墙面法线朝外时，站在房间里仍必须判成**房间侧**。
     *
     * 这是 2026-11-04 第二次复现的根因锁：`(眼 − 窗心)·法线` 的符号只有在法线指向
     * 房间内侧时才等于"房间侧"。自标定用第一次判侧时的眼位（那时人必然在房间里）
     * 得到符号 `−1`，把距离乘过去之后结论才与"法线朝里"的情形一致。
     */
    @Test
    fun `法线朝外时房间侧标定仍是房间侧`() {
        // 人在房间里，但墙的法线朝外 → 原始有符号距离是负的
        val rawSignedM = -2.0f
        val roomSign = roomSideSignOf(rawSignedM)
        assertEquals("法线反侧才是房间侧", -1f, roomSign, 0f)
        assertEquals(
            "标定之后，站在房间里就是房间侧",
            true,
            viewedFromRoomSide(rawSignedM * roomSign, previous = null),
        )
        // 走到墙外：法线朝外时"更靠法线正方向"= 离开房间，原始距离变成正的
        assertEquals(
            "走到墙外要判成背面",
            false,
            viewedFromRoomSide(6.0f * roomSign, previous = null),
        )
    }

    /** 法线指向房间内侧（常见情形）时，标定符号必须是 `+1`，行为与修复前完全一致。 */
    @Test
    fun `法线朝内时标定不改变原有结论`() {
        assertEquals("法线正侧就是房间侧", 1f, roomSideSignOf(2.0f), 0f)
        assertEquals(true, viewedFromRoomSide(2.0f * roomSideSignOf(2.0f), previous = null))
        assertEquals(false, viewedFromRoomSide(-2.0f * roomSideSignOf(2.0f), previous = null))
    }
}
