package com.spacetraveler.predev.navigator

import com.spacetraveler.predev.navigator.context.ContextJsonLoader
import com.spacetraveler.predev.navigator.context.HazardLevel
import com.spacetraveler.predev.navigator.context.TargetKind
import com.spacetraveler.predev.navigator.context.UniverseContext
import com.spacetraveler.predev.navigator.json.MiniJson
import com.spacetraveler.predev.navigator.json.MiniJson.JsonParseException
import com.spacetraveler.predev.navigator.json.number
import com.spacetraveler.predev.navigator.json.objectValue
import com.spacetraveler.predev.navigator.json.string
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 快照 JSON 的往返与容错：父项目导出少字段不能整段罢工，但坏 JSON 必须早失败。 */
class ContextJsonTest {

    @Test
    fun `样本快照写出再读回字段一致`() {
        val original = UniverseContext.sample()
        val restored = ContextJsonLoader.parse(ContextJsonLoader.toJson(original))

        assertEquals(original.shipName, restored.shipName)
        assertEquals(original.currentSystem, restored.currentSystem)
        assertEquals(original.currentGalaxy, restored.currentGalaxy)
        assertEquals(original.targetName, restored.targetName)
        assertEquals(TargetKind.PLANET, restored.targetKind)
        assertEquals(original.distanceMeters!!, restored.distanceMeters!!, 1e-6)
        assertEquals(original.etaSeconds!!, restored.etaSeconds!!, 1e-6)
        assertEquals(original.fuelPercent!!, restored.fuelPercent!!, 1e-6)
        assertEquals(original.hullPercent!!, restored.hullPercent!!, 1e-6)
        assertEquals(HazardLevel.LOW, restored.hazard)
        assertEquals(original.scannedBodyCount, restored.scannedBodyCount)
        assertEquals(original.notableFacts, restored.notableFacts)
    }

    @Test
    fun `缺字段时退化为未知而不是抛错`() {
        val restored = ContextJsonLoader.parse("""{"ship": {"name": "测试船"}, "hazard": "HIGH"}""")
        assertEquals("测试船", restored.shipName)
        assertNull(restored.targetName)
        assertEquals("未知行星系", restored.currentSystem)
        assertEquals(HazardLevel.HIGH, restored.hazard)
        assertEquals(0, restored.scannedBodyCount)
        assertTrue(restored.notableFacts.isEmpty())
    }

    @Test
    fun `嵌套对象与数组能被解析`() {
        val root = MiniJson.parseObject(
            """
            {
              "ship": { "name": "星尘号", "speedMetersPerSecond": 68000 },
              "list": [1, 2.5, "三"],
              "flag": true,
              "nothing": null
            }
            """.trimIndent(),
        )
        assertEquals("星尘号", root.objectValue("ship")?.string("name"))
        assertEquals(68000.0, root.objectValue("ship")?.number("speedMetersPerSecond")!!, 1e-9)
        assertEquals(3, (root["list"] as List<*>).size)
        assertEquals(true, root["flag"])
        assertNull(root["nothing"])
    }

    @Test
    fun `字符串转义与中文能往返`() {
        val parsed = MiniJson.parse("""{"a": "第一行\n第二行\t\"引号\"", "b": "\u4e2d\u6587"}""") as Map<*, *>
        assertEquals("第一行\n第二行\t\"引号\"", parsed["a"])
        assertEquals("中文", parsed["b"])
    }

    @Test
    fun `坏 JSON 抛异常并带位置`() {
        val error = runCatching { MiniJson.parse("""{"a": 1,}""") }.exceptionOrNull()
        assertTrue(error is JsonParseException)
        assertTrue("应带字符位置：${error?.message}", (error as JsonParseException).offset >= 0)
    }
}
