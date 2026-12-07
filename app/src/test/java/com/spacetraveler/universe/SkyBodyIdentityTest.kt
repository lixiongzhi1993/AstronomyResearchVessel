package com.spacetraveler.universe

import com.spacetraveler.math.Vec3
import com.spacetraveler.universe.SkyBody
import com.spacetraveler.universe.SkyBodyKind
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [SkyBody.matchesBodyName] 的口径锁（BUG-0117）。
 *
 * 背景：T2 曲壳带曾用 `planet.name == body.label` 认领行星。虚拟行星系里
 * `label` 是虚拟代号、`planet.name` 是 `"$systemId $letter"`，两者永不相等 ⇒
 * 整个生成宇宙的曲壳带都不进入。这条用例把"身份键优先、显示名兜底"钉住。
 */
class SkyBodyIdentityTest {

    /** 造一个最小光点：只有认领相关的字段有意义。 */
    private fun body(label: String, bodyId: String?) =
        SkyBody(
            direction = Vec3(0f, 0f, -1f),
            halfAngleDegrees = 12f,
            red = 1f,
            green = 1f,
            blue = 1f,
            kind = SkyBodyKind.PLANET,
            label = label,
            bodyId = bodyId,
        )

    @Test
    fun `虚拟系的显示代号不等于行星名时仍按 bodyId 认领`() {
        val skyBody = body(label = "(虚拟)未知超级地球-IV-J000000+000000-SGBCN-c", bodyId = "debug-planet-ahead-4-0 c")
        assertTrue(skyBody.matchesBodyName("debug-planet-ahead-4-0 c"))
        // 显示代号**不该**被当成身份键：它随坐标变，行星飞一圈就换一个
        assertFalse(skyBody.matchesBodyName("(虚拟)未知超级地球-IV-J000000+000000-SGBCN-c"))
    }

    @Test
    fun `没有 bodyId 的老快照退回比显示名`() {
        val legacy = body(label = "地球", bodyId = null)
        assertTrue(legacy.matchesBodyName("地球"))
        assertFalse(legacy.matchesBodyName("火星"))
    }

    @Test
    fun `bodyId 与显示名不同也不会误认成别的天体`() {
        val skyBody = body(label = "月球", bodyId = "月球")
        assertTrue(skyBody.matchesBodyName("月球"))
        assertFalse(skyBody.matchesBodyName("地球"))
    }

    @Test
    fun `读数路径两种口径都收`() {
        val virtual = body(label = "(虚拟)未知岩石行星-IV-J054521-385740-30M1X-b", bodyId = "chart:group/1014/g0/s4 b")
        // 调试指令传显示名、圆面 key 传生产者名，两条都要命中（BUG-0182）
        assertTrue(virtual.matchesLabelOrBodyName("(虚拟)未知岩石行星-IV-J054521-385740-30M1X-b"))
        assertTrue(virtual.matchesLabelOrBodyName("chart:group/1014/g0/s4 b"))
        assertFalse(virtual.matchesLabelOrBodyName("chart:group/1014/g0/s4 c"))
        // 母星系 / 老快照同样两种都收
        assertTrue(body(label = "地球", bodyId = null).matchesLabelOrBodyName("地球"))
    }
}
