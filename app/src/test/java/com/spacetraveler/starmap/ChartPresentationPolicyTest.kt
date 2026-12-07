package com.spacetraveler.starmap

import com.spacetraveler.starmap.immersive.ImmersiveChartMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `ChartPresentationPolicy` 的组合锁定（审查 R11）。
 *
 * 修前这条契约靠三处注释各写一份"默认 false"（hud-4 初始集合 /
 * `ImmersiveStarMapHost.visible` / `StarMapSandboxHost.playerVisible`），
 * 任一处漂移都没有测试会失败。这里按语义分组成 5 个用例：
 *
 * | 场景 | 锁住的不变式 |
 * | --- | --- |
 * | 桌面沙盘放出 | 只有沙盘可见，不算降级 |
 * | 沉浸星图放出 | 只有沉浸可见 |
 * | 沉浸实体层建失败 | 画不出来 ⇒ **不是**已放出，且要求降级 |
 * | 收起 | 两套都不可见 |
 * | 任意组合 | 互斥 + 已放出 = 有且只有一套在画 |
 */
class ChartPresentationPolicyTest {

    /** 桌面沙盘装配成功 + 放出：只有沙盘可见，不算降级。 */
    @Test
    fun `桌面沙盘放出只有沙盘可见`() {
        val presentation =
            ChartPresentationPolicy.resolve(
                immersiveAssembled = false,
                immersiveRigReady = false,
                wantDeployed = true,
            )
        assertFalse(presentation.immersiveVisible)
        assertTrue(presentation.tabletopVisible)
        assertTrue(presentation.deployed)
        assertFalse(presentation.degraded)
        assertNull(presentation.fallbackMode)
    }

    /** 沉浸星图装配成功且实体层就绪 + 放出：只有沉浸可见。 */
    @Test
    fun `沉浸星图就绪时放出只有沉浸可见`() {
        val presentation =
            ChartPresentationPolicy.resolve(
                immersiveAssembled = true,
                immersiveRigReady = true,
                wantDeployed = true,
            )
        assertTrue(presentation.immersiveVisible)
        assertFalse(presentation.tabletopVisible)
        assertTrue(presentation.deployed)
        assertFalse(presentation.degraded)
        assertNull("没降级就不要写设置", presentation.fallbackMode)
    }

    /**
     * 沉浸星图装配了但实体层没建起来 + 要放出 ⇒ **画不出来就不算已放出**。
     *
     * 这是"hud-4 说已放出、窗口里空着"那种假状态，必须在这里卡死：
     * 既不显示、也不写进已放出集合，并告诉上层下次该用桌面沙盘。
     */
    @Test
    fun `沉浸实体层未建起来时不算已放出并给出降级模式`() {
        val presentation =
            ChartPresentationPolicy.resolve(
                immersiveAssembled = true,
                immersiveRigReady = false,
                wantDeployed = true,
            )
        assertFalse(presentation.immersiveVisible)
        assertFalse(presentation.tabletopVisible)
        assertFalse(presentation.deployed)
        assertTrue(presentation.degraded)
        assertEquals(ImmersiveChartMode.TABLETOP, presentation.fallbackMode)
    }

    /** 收起：两套都不可见，已放出为假；实体层是否建起来不影响"收起"这个结论。 */
    @Test
    fun `收起时两套都不可见`() {
        listOf(false, true).forEach { assembled ->
            listOf(false, true).forEach { ready ->
                val presentation =
                    ChartPresentationPolicy.resolve(
                        immersiveAssembled = assembled,
                        immersiveRigReady = ready,
                        wantDeployed = false,
                    )
                assertFalse("assembled=$assembled ready=$ready", presentation.immersiveVisible)
                assertFalse("assembled=$assembled ready=$ready", presentation.tabletopVisible)
                assertFalse("assembled=$assembled ready=$ready", presentation.deployed)
            }
        }
    }

    /** 完整性：任意组合下"已放出"必须等于两套可见的或，且两套互斥。 */
    @Test
    fun `任意组合下已放出等于有且只有一套在画`() {
        listOf(false, true).forEach { assembled ->
            listOf(false, true).forEach { ready ->
                listOf(false, true).forEach { want ->
                    val presentation =
                        ChartPresentationPolicy.resolve(
                            immersiveAssembled = assembled,
                            immersiveRigReady = ready,
                            wantDeployed = want,
                        )
                    assertFalse(
                        "沉浸与沙盘不可同时可见（assembled=$assembled）",
                        presentation.immersiveVisible && presentation.tabletopVisible,
                    )
                    assertEquals(
                        "已放出必须等于两套可见的或（assembled=$assembled ready=$ready want=$want）",
                        presentation.immersiveVisible || presentation.tabletopVisible,
                        presentation.deployed,
                    )
                }
            }
        }
    }
}
