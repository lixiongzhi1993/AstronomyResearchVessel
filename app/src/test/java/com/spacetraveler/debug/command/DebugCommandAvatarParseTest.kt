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
        assertEquals("avatar jump", DebugCommand.AvatarJump.describe())
        assertEquals("avatar body on", DebugCommand.SetAvatarBodyVisible(true).describe())
        assertEquals("avatar body off", DebugCommand.SetAvatarBodyVisible(false).describe())
        assertEquals("avatar status", DebugCommand.AvatarStatus.describe())
    }

    @Test
    fun `avatar jump 解析成一次性请求`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.AvatarJump),
            DebugCommandParser.parse("avatar jump"),
        )
        // 跳跃是一次性动作，"要不要在飞"由状态机判，参数没用 ⇒ 多写就拒，别让人以为能写高度
        assertTrue(DebugCommandParser.parse("avatar jump 1") is DebugCommandParseResult.Rejected)
    }

    @Test
    fun `avatar body 解析出本体显隐`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetAvatarBodyVisible(true)),
            DebugCommandParser.parse("avatar body on"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetAvatarBodyVisible(false)),
            DebugCommandParser.parse("avatar body off"),
        )
        // 缺开关 / 写了别的词 / 多写一项都要拒：这条指令是给截图 A/B 用的，含糊就等于白拍
        assertTrue(DebugCommandParser.parse("avatar body") is DebugCommandParseResult.Rejected)
        assertTrue(DebugCommandParser.parse("avatar body maybe") is DebugCommandParseResult.Rejected)
        assertTrue(DebugCommandParser.parse("avatar body on extra") is DebugCommandParseResult.Rejected)
    }

    @Test
    fun `avatar probe 解析成关节可写性探针`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.AvatarJointProbe),
            DebugCommandParser.parse("avatar probe"),
        )
        assertEquals("avatar probe", DebugCommand.AvatarJointProbe.describe())
        // 探针不带参数（它自己选骨）：多写就拒，避免以为能指定骨名
        assertTrue(DebugCommandParser.parse("avatar probe hand") is DebugCommandParseResult.Rejected)
    }

    @Test
    fun `avatar probe report 读跨帧保持结论`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.AvatarJointProbeReport),
            DebugCommandParser.parse("avatar probe report"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.AvatarJointProbeReport),
            DebugCommandParser.parse("avatar 探针 报告"),
        )
        assertEquals("avatar probe report", DebugCommand.AvatarJointProbeReport.describe())
        // 报告是只读的：多写一项就拒（别让人以为能传帧数 / 骨名）
        assertTrue(DebugCommandParser.parse("avatar probe report 10") is DebugCommandParseResult.Rejected)
    }

    @Test
    fun `avatar probe hold 换骨与角度`() {
        // 口语名映射到 VRM 节点名；默认角度 60°（视觉取证口径）
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.AvatarJointHold("J_Bip_C_Head", 60f)),
            DebugCommandParser.parse("avatar probe hold 头"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.AvatarJointHold("J_Bip_C_Head", 90f)),
            DebugCommandParser.parse("avatar probe hold head 90"),
        )
        // 也接受直接写 VRM 节点名（调试时不必记口语表）
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.AvatarJointHold("J_Bip_C_Spine", -45f)),
            DebugCommandParser.parse("avatar probe hold J_Bip_C_Spine -45"),
        )
        assertEquals("avatar probe hold Head 60°", DebugCommand.AvatarJointHold("J_Bip_C_Head", 60f).describe())
    }

    @Test
    fun `avatar probe hold 的非法骨名与角度被拒绝`() {
        // 骨名写错必须拒：静默不写会让"读数 0°"伪装成"关节可写"
        assertTrue(DebugCommandParser.parse("avatar probe hold") is DebugCommandParseResult.Rejected)
        assertTrue(DebugCommandParser.parse("avatar probe hold tail") is DebugCommandParseResult.Rejected)
        assertTrue(DebugCommandParser.parse("avatar probe hold 头 200") is DebugCommandParseResult.Rejected)
        assertTrue(DebugCommandParser.parse("avatar probe hold 头 大") is DebugCommandParseResult.Rejected)
        assertTrue(DebugCommandParser.parse("avatar probe hold 头 60 extra") is DebugCommandParseResult.Rejected)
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

    @Test
    fun `avatar lamp 解析出开关与强度`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetAvatarLampVisible(true)),
            DebugCommandParser.parse("avatar lamp on"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetAvatarLampVisible(false)),
            DebugCommandParser.parse("avatar lamp off"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetAvatarLampIntensity(100f)),
            DebugCommandParser.parse("avatar lamp intensity 100"),
        )
        // 0 = 关灯，必须放行（扫值时要用它做"完全黑"的对照帧）
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetAvatarLampIntensity(0f)),
            DebugCommandParser.parse("avatar lamp intensity 0"),
        )
        assertEquals("avatar lamp on", DebugCommand.SetAvatarLampVisible(true).describe())
        assertEquals("avatar lamp off", DebugCommand.SetAvatarLampVisible(false).describe())
        assertEquals("avatar lamp intensity 100.0", DebugCommand.SetAvatarLampIntensity(100f).describe())
    }

    @Test
    fun `avatar lamp 的非法写法被拒绝`() {
        assertTrue(DebugCommandParser.parse("avatar lamp") is DebugCommandParseResult.Rejected)
        assertTrue(DebugCommandParser.parse("avatar lamp maybe") is DebugCommandParseResult.Rejected)
        assertTrue(DebugCommandParser.parse("avatar lamp intensity") is DebugCommandParseResult.Rejected)
        assertTrue(DebugCommandParser.parse("avatar lamp intensity -5") is DebugCommandParseResult.Rejected)
        assertTrue(DebugCommandParser.parse("avatar lamp intensity dim") is DebugCommandParseResult.Rejected)
        assertTrue(DebugCommandParser.parse("avatar lamp on extra") is DebugCommandParseResult.Rejected)
    }
}
