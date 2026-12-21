package com.spacetraveler.debug.command

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `avatar` 指令解析的回归锁（`P4-D6e`）。
 *
 * ## 为什么必须有测试
 *
 * 模拟器没有可用的手柄摇杆轴（KB C15），地表移动的落点解算 / 地形采样 / 指示弧
 * **只能**通过这条指令在模拟器上取证（`design/avatar-and-locomotion.md` §6）。
 * 解析错的表现是"回 ok 但什么都没画"，而那正是最容易把缺陷当成正常的地方。
 *
 * 锁住三件事：
 *
 * 1. 裸 `avatar` / `avatar status` = 读状态；
 * 2. `avatar aim <米>` 解析出距离，`avatar aim clear` 收起；
 * 3. 距离非法（0 / 负 / 非数字）与未知子指令必须**拒绝**。
 */
class DebugCommandAvatarParseTest {

    @Test
    fun `裸 avatar 等价于读状态`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.AvatarStatus),
            DebugCommandParser.parse("avatar"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.AvatarStatus),
            DebugCommandParser.parse("avatar status"),
        )
    }

    @Test
    fun `avatar aim 解析出距离`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.AvatarAim(3.5)),
            DebugCommandParser.parse("avatar aim 3.5"),
        )
        // 超出 8 m 不在这里拒：夹取是解算层的口径（Holoport.MAX_DISTANCE_M）
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.AvatarAim(12.0)),
            DebugCommandParser.parse("avatar aim 12"),
        )
    }

    @Test
    fun `avatar aim clear 收起指示器`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.ClearAvatarAim),
            DebugCommandParser.parse("avatar aim clear"),
        )
    }

    @Test
    fun `距离缺失或非法被拒绝`() {
        assertTrue(DebugCommandParser.parse("avatar aim") is DebugCommandParseResult.Rejected)
        assertTrue(DebugCommandParser.parse("avatar aim 0") is DebugCommandParseResult.Rejected)
        assertTrue(DebugCommandParser.parse("avatar aim -2") is DebugCommandParseResult.Rejected)
        assertTrue(DebugCommandParser.parse("avatar aim far") is DebugCommandParseResult.Rejected)
    }

    @Test
    fun `未知子指令被拒绝`() {
        assertTrue(DebugCommandParser.parse("avatar teleport") is DebugCommandParseResult.Rejected)
    }

    @Test
    fun `avatar stick 解析出推杆量与可选方位`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.AvatarStick(0.7f)),
            DebugCommandParser.parse("avatar stick 0.7"),
        )
        // 边值 0 = 松杆（要对齐）、1 = 全推杆，都必须放行
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.AvatarStick(0f)),
            DebugCommandParser.parse("avatar stick 0"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.AvatarStick(1f)),
            DebugCommandParser.parse("avatar stick 1"),
        )
        // 第二项是方位覆盖（度，绕 +Y）；不给就是"用头部偏航"
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.AvatarStick(0.7f, 45f)),
            DebugCommandParser.parse("avatar stick 0.7 45"),
        )
    }

    @Test
    fun `avatar stick 的非法推杆量与方位被拒绝`() {
        assertTrue(DebugCommandParser.parse("avatar stick") is DebugCommandParseResult.Rejected)
        assertTrue(DebugCommandParser.parse("avatar stick 1.5") is DebugCommandParseResult.Rejected)
        assertTrue(DebugCommandParser.parse("avatar stick -0.2") is DebugCommandParseResult.Rejected)
        assertTrue(DebugCommandParser.parse("avatar stick far") is DebugCommandParseResult.Rejected)
        assertTrue(DebugCommandParser.parse("avatar stick 0.5 east") is DebugCommandParseResult.Rejected)
        assertTrue(DebugCommandParser.parse("avatar stick 0.5 30 extra") is DebugCommandParseResult.Rejected)
    }

    @Test
    fun `debug describe 能回读`() {
        assertEquals("avatar aim 3.50m", DebugCommand.AvatarAim(3.5).describe())
        assertEquals("avatar stick 0.70", DebugCommand.AvatarStick(0.7f).describe())
        assertEquals("avatar stick 0.70 yaw=45.0°", DebugCommand.AvatarStick(0.7f, 45f).describe())
        assertEquals("avatar aim clear", DebugCommand.ClearAvatarAim.describe())
        assertEquals("avatar status", DebugCommand.AvatarStatus.describe())
    }

    @Test
    fun `avatar stick live 交回右手柄摇杆`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.AvatarStickLive),
            DebugCommandParser.parse("avatar stick live"),
        )
        assertEquals("avatar stick live", DebugCommand.AvatarStickLive.describe())
        // 交回输入不带参数：多写一项就拒（否则会让人以为能在这里顺便设推杆）
        assertTrue(DebugCommandParser.parse("avatar stick live 0.5") is DebugCommandParseResult.Rejected)
    }

    @Test
    fun `avatar travel 解析出距离与可选方位`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.AvatarTravel(120.0)),
            DebugCommandParser.parse("avatar travel 120"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.AvatarTravel(30.0, 90f)),
            DebugCommandParser.parse("avatar travel 30 90"),
        )
        assertEquals("avatar travel 120.00m", DebugCommand.AvatarTravel(120.0).describe())
        assertEquals("avatar travel 30.00m yaw=90.0°", DebugCommand.AvatarTravel(30.0, 90f).describe())
        // 单次上限是 400 m：连发几条，每条都要过一次地形采样与竖直对齐
        val maxTravelM = DebugCommandParser.AVATAR_TRAVEL_MAX_M
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.AvatarTravel(maxTravelM)),
            DebugCommandParser.parse("avatar travel ${maxTravelM.toInt()}"),
        )
    }

    @Test
    fun `avatar travel 的非法距离与方位被拒绝`() {
        assertTrue(DebugCommandParser.parse("avatar travel") is DebugCommandParseResult.Rejected)
        assertTrue(DebugCommandParser.parse("avatar travel 0") is DebugCommandParseResult.Rejected)
        assertTrue(DebugCommandParser.parse("avatar travel -5") is DebugCommandParseResult.Rejected)
        assertTrue(DebugCommandParser.parse("avatar travel far") is DebugCommandParseResult.Rejected)
        assertTrue(DebugCommandParser.parse("avatar travel 401") is DebugCommandParseResult.Rejected)
        assertTrue(DebugCommandParser.parse("avatar travel 30 north") is DebugCommandParseResult.Rejected)
        assertTrue(DebugCommandParser.parse("avatar travel 30 90 extra") is DebugCommandParseResult.Rejected)
    }
}
