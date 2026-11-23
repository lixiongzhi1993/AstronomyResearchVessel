package com.spacetraveler.porthole

import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.SkyBody
import com.spacetraveler.universe.SkyBodyKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
}
