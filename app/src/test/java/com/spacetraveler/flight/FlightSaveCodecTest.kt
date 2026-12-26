package com.spacetraveler.flight

import com.spacetraveler.math.DoubleVec3
import com.spacetraveler.math.FlightQuat
import com.spacetraveler.math.UniversalPosition
import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.BodyAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 飞行存档编解码的回归锁（P1-A7，缺口 #9）。
 *
 * 锁的是**拒绝路径**而不是"能存能读"：存档损坏时唯一正确的行为是返回 `null`
 * 让组合根回默认开局。任何一处"缺字段就用默认值"都会把"回太阳系"伪装成"读档成功"，
 * 玩家只会看到"我上次飞的地方没了"，且日志里没有任何线索。
 */
class FlightSaveCodecTest {

    /** 一份字段齐全、可用的存档（各字段都取了非零值，便于发现写反 / 漏写）。 */
    private fun sampleSave(): FlightSave =
        FlightSave(
            address =
                BodyAddress(
                    clusterId = "chart:group/12345",
                    galaxyId = "chart:group/12345/g0",
                    systemId = "chart:group/12345/g0/s3",
                ),
            positionLy = UniversalPosition(1.5e6, -2.25e5, 7.0e4),
            systemPositionAu = DoubleVec3(0.5, 0.0, -0.8660254),
            heading = Vec3(0f, 0f, -1f),
            upDirection = Vec3(0f, 1f, 0f),
            frameForward = Vec3(0f, 1f, 0f),
            lockedTargetId = "chart:group/12345/g0/s3",
            docked = true,
        )

    @Test
    fun `完整存档编码后必须逐字段读回`() {
        val original = sampleSave()
        val decoded = FlightSaveCodec.decode(FlightSaveCodec.encode(original))
        assertEquals("读回的必须是同一份存档", original, decoded)
    }

    @Test
    fun `没有锁定目标时读回是 null 而不是空串`() {
        val original = sampleSave().copy(lockedTargetId = null)
        val decoded = FlightSaveCodec.decode(FlightSaveCodec.encode(original))
        assertEquals(original, decoded)
        assertNull("`-` 占位必须读成 null", decoded?.lockedTargetId)
    }

    @Test
    fun `空文本与只有版本行都算没有存档`() {
        assertNull(FlightSaveCodec.decode(null))
        assertNull(FlightSaveCodec.decode(""))
        assertNull(FlightSaveCodec.decode("   \n\n  "))
        assertNull("只有版本行 = 缺字段，不是'全用默认值'", FlightSaveCodec.decode("v=1\n"))
    }

    @Test
    fun `版本不认识必须整体拒绝`() {
        val text = withField(FlightSaveCodec.encode(sampleSave()), "v", "4")
        assertNull("未来版本的字段含义不同，不能按当前版本解释", FlightSaveCodec.decode(text))
    }

    @Test
    fun `v2 存档没有停靠位时按未停靠读回`() {
        // v2 只缺 docked：旧版本本来就不记停靠，按 false 读是逐字复现旧行为，不是猜
        val v2Text =
            FlightSaveCodec.encode(sampleSave())
                .lineSequence()
                .filterNot { it.startsWith("docked=") }
                .joinToString("\n")
                .replaceFirst("v=3", "v=2")
        val decoded = FlightSaveCodec.decode(v2Text)
        assertTrue("v2 存档必须仍能读回", decoded != null)
        assertFalse("旧存档的语义是'没记停靠'", decoded!!.docked)
        assertEquals("其余字段不受影响（滚转参考仍在）", Vec3(0f, 1f, 0f), decoded.upDirection)
        assertEquals("船位不受影响", sampleSave().systemPositionAu, decoded.systemPositionAu)
    }

    @Test
    fun `v3 缺 docked 或值写坏都必须整体拒绝`() {
        val missing =
            FlightSaveCodec.encode(sampleSave())
                .lineSequence()
                .filterNot { it.startsWith("docked=") }
                .joinToString("\n")
        assertNull("v3 的 docked 是必需字段，缺了不能当 false", FlightSaveCodec.decode(missing))

        val garbage = withField(FlightSaveCodec.encode(sampleSave()), "docked", "也许")
        assertNull("写坏成别的字符串必须拒（静默按 false 会变成'悬在 5 m 的飞行态'）", FlightSaveCodec.decode(garbage))
    }

    @Test
    fun `v1 存档没有滚转参考时仍能读回并把上方向置零`() {
        // 旧版本玩家的存档不该因为升级而丢失：v1 只缺 ux/uy/uz
        val v1Text =
            FlightSaveCodec.encode(sampleSave())
                .lineSequence()
                .filterNot { it.startsWith("ux=") || it.startsWith("uy=") || it.startsWith("uz=") }
                .joinToString("\n")
                .replaceFirst("v=3", "v=1")
        val decoded = FlightSaveCodec.decode(v1Text)
        assertTrue("v1 存档必须仍能读回", decoded != null)
        assertEquals("缺滚转参考 = 零向量（恢复侧据此退回按世界竖直摆平）", Vec3.ZERO, decoded?.upDirection)
        assertEquals("其余字段不受影响", Vec3(0f, 0f, -1f), decoded?.heading)
        assertFalse("v1 没有停靠位，按未停靠读", decoded!!.docked)
    }

    @Test
    fun `用存档的船头与上方向能重建出同一姿态`() {
        // 2026-11-22 实测的船头；参考上方故意取一个不在世界竖直上的方向
        val heading = Vec3(0.3000064f, -0.7051477f, -0.6424663f)
        val original = FlightQuat.facing(heading, Vec3(0.4f, 0.6f, 0.2f))
        val savedUp = original.rotate(Vec3.UP)
        val decoded = FlightSaveCodec.decode(
            FlightSaveCodec.encode(sampleSave().copy(heading = heading, upDirection = savedUp)),
        )
        assertTrue(decoded != null)
        val rebuilt = FlightQuat.facing(decoded!!.heading, decoded.upDirection)
        val dot = Vec3.dot(rebuilt.rotate(Vec3.UP), savedUp)
        assertTrue("滚转参考必须还原（点积=$dot，期望 ≈1）", dot > 0.99999f)
    }

    @Test
    fun `版本行不是第一个非空行也必须拒绝`() {
        val text = "cluster=x\n" + FlightSaveCodec.encode(sampleSave())
        assertNull("第一条非空行必须是 v=", FlightSaveCodec.decode(text))
    }

    @Test
    fun `缺任意一个必需字段都是没有存档`() {
        val required =
            listOf("xLy", "yLy", "zLy", "ax", "ay", "az", "hx", "hy", "hz", "ux", "uy", "uz", "fx", "fy", "fz", "docked")
        for (key in required) {
            val text =
                FlightSaveCodec.encode(sampleSave())
                    .lineSequence()
                    .filterNot { it.startsWith("$key=") }
                    .joinToString("\n")
            assertNull("缺 $key 应判为损坏存档", FlightSaveCodec.decode(text))
        }
    }

    /** 把某一行改成另一个值（按行改，避免依赖 Double 的打印格式）。 */
    private fun withField(text: String, key: String, value: String): String =
        text.lineSequence().joinToString("\n") { line ->
            if (line.startsWith("$key=")) "$key=$value" else line
        }

    @Test
    fun `非有限的坐标必须被拒绝`() {
        val text = withField(FlightSaveCodec.encode(sampleSave()), "xLy", "NaN")
        assertNull("NaN 坐标会让每一次距离比较都为 false", FlightSaveCodec.decode(text))
        val infinite = withField(FlightSaveCodec.encode(sampleSave()), "az", "Infinity")
        assertNull("无穷远船位同样不可信", FlightSaveCodec.decode(infinite))
    }

    @Test
    fun `数字写成乱码必须被拒绝`() {
        val text = withField(FlightSaveCodec.encode(sampleSave()), "ay", "半路")
        assertNull(FlightSaveCodec.decode(text))
    }

    @Test
    fun `空的 id 键按 null 处理而不是空串`() {
        val text =
            withField(
                withField(FlightSaveCodec.encode(sampleSave()), "cluster", ""),
                "lock",
                "",
            )
        val decoded = FlightSaveCodec.decode(text)
        assertTrue("其余字段完好时必须能读回", decoded != null)
        assertNull(decoded?.address?.clusterId)
        assertNull(decoded?.lockedTargetId)
    }

    @Test
    fun `未知键不影响读回`() {
        val text = FlightSaveCodec.encode(sampleSave()) + "futureKey=whatever\n"
        assertEquals(sampleSave(), FlightSaveCodec.decode(text))
    }

    @Test
    fun rawDiskPositionAndBoundaryRoundTrip() {
        val save = sampleSave()
        val point = com.spacetraveler.galaxy.GalacticObserver(save.address.galaxyId!!, 2.0, -7.0, 391.0)
        val encoded = FlightSaveCodec.encode(save.copy(galacticObserver = point, galaxyBoundaryKpc = 19.7))
        val decoded = FlightSaveCodec.decode(encoded)!!
        assertEquals(point, decoded.galacticObserver)
        assertEquals(19.7, decoded.galaxyBoundaryKpc!!, 1e-8)
        assertEquals(save, FlightSaveCodec.decode(encoded.replace("diskH=-7.0", "diskH=NaN")))
    }
}
