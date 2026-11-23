package com.spacetraveler.debug

import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * 产品构建里**不许凭空多出调试布置**的锁。
 *
 * 为什么需要一把锁：这类开关是 `const val`，改它不需要动任何逻辑代码，
 * 所以在真机验收时"临时打开"与"忘了改回来"在 diff 上完全看不出区别 ——
 * 2026-11-14 的审查（P1）就是在产品包里发现了 `DEBUG_OBSERVATION_PORTHOLES = true`，
 * 每局多出 5 扇调试舷窗（详见 [docs/review/code-review-2026-11-14-gpu.md] §3）。
 *
 * 这里只锁"会改变产品画面 / 场景规模"的几个布置开关；纯日志类开关（`*_LOG`）不在锁内，
 * 它们不影响画面，打开也不会有人误判截图。
 *
 * 如果这条测试红了：说明你正在做取证。跑完把开关改回 `false` 再提交，
 * 不要为了让测试变绿去删这个测试。
 */
class DebugScenePlacementSwitchesTest {

    @Test
    fun `五向观察舷窗不得进产品包`() {
        assertFalse(
            "DEBUG_OBSERVATION_PORTHOLES = true 会每局多出 5 扇调试窗（5 套天空层）；" +
                "取证结束后请改回 false（见 DebugSwitches 注释）",
            DEBUG_OBSERVATION_PORTHOLES,
        )
    }

    @Test
    fun `多舷窗取证布置不得进产品包`() {
        assertFalse(
            "DEBUG_MULTI_PORTHOLE_LAYOUT = true 会直接改注册表摆 6 扇测试窗；取证后请改回 false",
            DEBUG_MULTI_PORTHOLE_LAYOUT,
        )
    }

    @Test
    fun `悬浮对照窗不得进产品包`() {
        assertFalse(
            "DEBUG_FLOATING_GLASS_SAMPLE = true 会多一扇'只有玻璃没有星空'的对照窗；取证后请改回 false",
            DEBUG_FLOATING_GLASS_SAMPLE,
        )
    }

    /**
     * GPU 行星表面探针不得进产品包（[BUG-0181] 的回归锁）。
     *
     * 它是**眼睛正前方 1 m 的一块 0.12 × 0.09 m 四边形**，玩家看到的是"悬空的深绿格子 + 中间一团蓝"，
     * 而不是任何产品内容。2026-11-17 与 2026-11-23 各漏开过一次 ⇒ 第 2 次就在此上锁。
     */
    @Test
    fun `GPU 行星表面探针不得进产品包`() {
        assertFalse(
            "DEBUG_PLANET_SURFACE_PROBE = true 会在眼睛正前方摆一块着色器现画的地表四边形" +
                "（玩家看到'悬空的绿色矩形'）；取证后请改回 false（见 DebugSwitches 注释与 BUG-0181）",
            DEBUG_PLANET_SURFACE_PROBE,
        )
    }
}
