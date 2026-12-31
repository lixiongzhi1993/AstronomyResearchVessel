package com.spacetraveler.porthole

import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.SkyBody
import com.spacetraveler.universe.SkyBodyKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 窗外天体的**认领口径**：按生产者的天体名（`Planet.name`）找回它那一颗 `SkyBody`。
 *
 * 回归对象是 BUG-0180：只比 `SkyBody.label`（显示名）时，生成行星系里一颗都认领不到。
 */
class ProxyBodyClaimTest {

    /**
     * 造一颗窗外天体。
     *
     * @param label 显示名（`SkyBody.label`，虚拟系里是代号）
     * @param bodyId 身份键（生产者的 `Planet.name`；`null` = 老快照）
     */
    private fun skyBody(label: String, bodyId: String?): SkyBody =
        SkyBody(
            direction = Vec3(0f, 0f, -1f),
            halfAngleDegrees = 3.5f,
            red = 0.7f,
            green = 0.7f,
            blue = 0.7f,
            kind = SkyBodyKind.PLANET,
            label = label,
            bodyId = bodyId,
        )

    @Test
    fun `母星系里显示名与生产名相同就认领得到`() {
        val bodies = listOf(skyBody("地球", "地球"))
        assertEquals("地球", proxyBodyClaimOf(bodies, "地球")?.label)
    }

    @Test
    fun `生成行星系里显示名是代号_按 bodyId 仍能认领（BUG-0180 的判据）`() {
        val producedName = "chart:group/1014/g0/s4 b"
        val displayName = "(虚拟)未知岩石行星-IV-J054521-385740-30M1X-b"
        val bodies = listOf(skyBody(displayName, producedName))
        // 修前口径（只比 label）必然落空 —— 这条断言保证"红→绿"是真的发生了。
        assertNull(bodies.firstOrNull { it.label == producedName })
        assertEquals(displayName, proxyBodyClaimOf(bodies, producedName)?.label)
    }

    @Test
    fun `没有这一颗天体时返回 null`() {
        val bodies = listOf(skyBody("地球", "地球"))
        assertNull(proxyBodyClaimOf(bodies, "chart:group/1014/g0/s4 b"))
    }

    @Test
    fun `老快照没有 bodyId 时退回比显示名`() {
        val bodies = listOf(skyBody("月球", null))
        assertEquals("月球", proxyBodyClaimOf(bodies, "月球")?.label)
    }

    @Test
    fun `模拟器熔岩星按生产名保留圆面和星环_切回球面只保留球面与星环`() {
        val id = "chart:group/100169/g0/s0 b"
        val body = skyBody("(虚拟)未知超级地球-IV-J000000+000000-R66BF-b", id)
        val near = ProxyFrameVisibility().apply { showDisc(body) }
        assertTrue(near.discVisible(id))
        assertTrue(near.ringVisible(id))
        assertFalse(near.sphereVisible(body.label))
        assertFalse(near.discVisible(body.label))

        val far = ProxyFrameVisibility().apply { showSphere(body) }
        assertTrue(far.sphereVisible(body.label))
        assertTrue(far.ringVisible(id))
        assertFalse(far.discVisible(id))
        assertFalse(ProxyFrameVisibility().ringVisible(id))
    }

    @Test
    fun `显示名相同的另一颗行星不能让旧圆面继续可见_兼容目录与老快照`() {
        val body = skyBody("代号", "system b")
        val frame = ProxyFrameVisibility().apply {
            showDisc(body)
            showDisc(skyBody("地球", "地球"))
            showSphere(skyBody("月球", null))
        }
        val old = skyBody(body.label, "other b")
        assertFalse(frame.discVisible(requireNotNull(old.bodyId)))
        assertFalse(frame.ringVisible(requireNotNull(old.bodyId)))
        assertTrue(frame.discVisible("地球"))
        assertTrue(frame.sphereVisible("月球"))
        assertTrue(frame.ringVisible("月球"))
    }

    /** T-TEST 按原算法核对移动、旧存档、重复标识、调序与换系。 */
    @Test fun indexedClaimsReadTheCurrentFrame() {
        val lookup = ProxyBodyIndex()
        val a = skyBody("代号 A", "alpha")
        val b = skyBody("乙", null)
        val c = skyBody("代号 B", "alpha")
        val moved = a.copy(halfAngleDegrees = 12f)
        for (frame in listOf(listOf(a, b, c), listOf(moved, b, c), listOf(c, b, a),
                listOf(b, a), listOf(b, skyBody("甲", "z")), emptyList())) {
            lookup.prepare(frame)
            for (key in listOf("alpha", "代号 A", "乙", "z", "甲")) {
                assertTrue(proxyBodyClaimOf(frame, key) === lookup.find(frame, key))
            }
        }
        lookup.clear()
        lookup.prepare(listOf(b))
        assertEquals(b, lookup.find(listOf(b), "乙"))
    }
}
