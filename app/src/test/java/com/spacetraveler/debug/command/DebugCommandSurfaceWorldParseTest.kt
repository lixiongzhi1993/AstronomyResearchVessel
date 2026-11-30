package com.spacetraveler.debug.command

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `surface world` 指令解析的回归锁。
 *
 * ## 为什么这条指令必须有测试
 *
 * 出舱后的地表世界由六层叠出来（地形 / 天空穹顶 / 云 / 飞船 / 落点指示器 / 太阳平行光）。
 * 做截图 A/B 时，
 * 唯一能分辨"这片白是谁画的"的手段就是把某一层关掉。这条指令若解析错，
 * 取证会得到"画面没变"的假结论 —— 而那正是最容易把缺陷当成正常的地方。
 *
 * 这组用例锁住三件事：
 *
 * 1. 裸 `surface world` = 读状态（与 `route` / `hud` / `shipops` 的约定一致）；
 * 2. 六层名字都能解析，且浮层名字不能缺开关；
 * 3. 未知层 / 未知开关必须**拒绝**，不许退化成"什么都不做但回 ok"。
 */
class DebugCommandSurfaceWorldParseTest {

    @Test
    fun `裸 surface world 等价于读状态`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SurfaceWorldStatus),
            DebugCommandParser.parse("surface world"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SurfaceWorldStatus),
            DebugCommandParser.parse("surface world status"),
        )
    }

    @Test
    fun `六层都能解析出显隐开关`() {
        assertEquals(
            DebugCommandParseResult.Accepted(
                DebugCommand.SetSurfaceWorldLayer(DebugCommand.SurfaceWorldLayer.TERRAIN, false),
            ),
            DebugCommandParser.parse("surface world terrain off"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(
                DebugCommand.SetSurfaceWorldLayer(DebugCommand.SurfaceWorldLayer.SKY_DOME, true),
            ),
            DebugCommandParser.parse("surface world dome on"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(
                DebugCommand.SetSurfaceWorldLayer(DebugCommand.SurfaceWorldLayer.CLOUD, false),
            ),
            DebugCommandParser.parse("surface world cloud off"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(
                DebugCommand.SetSurfaceWorldLayer(DebugCommand.SurfaceWorldLayer.SHIP, true),
            ),
            DebugCommandParser.parse("surface world ship on"),
        )
        // 指示器单独一层：弧很细，A/B 时不关图层分不清"弧在动"还是"地形在刷"
        assertEquals(
            DebugCommandParseResult.Accepted(
                DebugCommand.SetSurfaceWorldLayer(DebugCommand.SurfaceWorldLayer.INDICATOR, false),
            ),
            DebugCommandParser.parse("surface world indicator off"),
        )
        // 太阳平行光单独一层：用来分辨"这块暗是没有光，还是光没照到"
        assertEquals(
            DebugCommandParseResult.Accepted(
                DebugCommand.SetSurfaceWorldLayer(DebugCommand.SurfaceWorldLayer.SUNLIGHT, false),
            ),
            DebugCommandParser.parse("surface world sun off"),
        )
        // 口语名与英文长名都要通（真机手输 / 脚本两种用法）
        assertEquals(
            DebugCommandParseResult.Accepted(
                DebugCommand.SetSurfaceWorldLayer(DebugCommand.SurfaceWorldLayer.SUNLIGHT, true),
            ),
            DebugCommandParser.parse("surface world 阳光 on"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(
                DebugCommand.SetSurfaceWorldLayer(DebugCommand.SurfaceWorldLayer.SUNLIGHT, false),
            ),
            DebugCommandParser.parse("surface world sunlight off"),
        )
        // 环境光单独一层：与太阳光并列，用来区分"缺直射光"还是"缺环境光"
        assertEquals(
            DebugCommandParseResult.Accepted(
                DebugCommand.SetSurfaceWorldLayer(DebugCommand.SurfaceWorldLayer.AMBIENT, false),
            ),
            DebugCommandParser.parse("surface world env off"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(
                DebugCommand.SetSurfaceWorldLayer(DebugCommand.SurfaceWorldLayer.AMBIENT, true),
            ),
            DebugCommandParser.parse("surface world 环境光 on"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(
                DebugCommand.SetSurfaceWorldLayer(DebugCommand.SurfaceWorldLayer.AMBIENT, true),
            ),
            DebugCommandParser.parse("surface world ambient on"),
        )
    }

    @Test
    fun `缺开关被拒绝`() {
        assertTrue(DebugCommandParser.parse("surface world terrain") is DebugCommandParseResult.Rejected)
    }

    @Test
    fun `环境光指数可调且只对环境光有效`() {
        // 平台无文档，`intensityExponent` 只能靠同一场景换值求差来标定
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetSurfaceAmbientExponent(1.5f)),
            DebugCommandParser.parse("surface world env exponent 1.5"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetSurfaceAmbientExponent(0f)),
            DebugCommandParser.parse("surface world 环境光 exponent 0"),
        )
        // 其它层没有"指数"这个概念，必须拒绝而不是静默把 env 的指数给了太阳光
        assertTrue(
            DebugCommandParser.parse("surface world sun exponent 2") is DebugCommandParseResult.Rejected,
        )
        // 非数字 / 超范围都要拒绝：0…12 之外没有可解释的语义
        // （上限 12 见 `DebugCommandParser.AMBIENT_EXPONENT_MAX`：产品值 10，留到 12 才能扫过头看饱和）
        assertTrue(
            DebugCommandParser.parse("surface world env exponent abc") is DebugCommandParseResult.Rejected,
        )
        assertTrue(
            DebugCommandParser.parse("surface world env exponent 99") is DebugCommandParseResult.Rejected,
        )
        assertTrue(
            DebugCommandParser.parse("surface world env exponent") is DebugCommandParseResult.Rejected,
        )
    }

    @Test
    fun `环境光地面反弹份额可调且只对环境光有效`() {
        // 用途：把下半球设成 0 前后对比，判断机腹吃的是哪半个半球（2026-11-24 归属未分离）
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetSurfaceAmbientGroundBounce(0f)),
            DebugCommandParser.parse("surface world env bounce 0"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetSurfaceAmbientGroundBounce(0.22f)),
            DebugCommandParser.parse("surface world 环境光 bounce 0.22"),
        )
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SetSurfaceAmbientGroundBounce(1f)),
            DebugCommandParser.parse("surface world env bounce 1"),
        )
        // 其它层没有"地面反弹"这个概念
        assertTrue(
            DebugCommandParser.parse("surface world sun bounce 0.5") is DebugCommandParseResult.Rejected,
        )
        // 非数字 / 超出 0…1（份额是比例，不是辐亮度）
        assertTrue(
            DebugCommandParser.parse("surface world env bounce abc") is DebugCommandParseResult.Rejected,
        )
        assertTrue(
            DebugCommandParser.parse("surface world env bounce 1.5") is DebugCommandParseResult.Rejected,
        )
        assertTrue(
            DebugCommandParser.parse("surface world env bounce -0.1") is DebugCommandParseResult.Rejected,
        )
        assertTrue(
            DebugCommandParser.parse("surface world env bounce") is DebugCommandParseResult.Rejected,
        )
    }

    @Test
    fun `不认识的层被拒绝`() {
        assertTrue(DebugCommandParser.parse("surface world fog off") is DebugCommandParseResult.Rejected)
    }

    @Test
    fun `不认识的开关被拒绝`() {
        assertTrue(DebugCommandParser.parse("surface world cloud maybe") is DebugCommandParseResult.Rejected)
    }

    @Test
    fun `原有的 surface where 与 attitude 不被新子组抢走`() {
        assertEquals(
            DebugCommandParseResult.Accepted(DebugCommand.SurfaceWhere),
            DebugCommandParser.parse("surface where"),
        )
        assertTrue(DebugCommandParser.parse("surface attitude 10 0") is DebugCommandParseResult.Accepted)
    }
}
