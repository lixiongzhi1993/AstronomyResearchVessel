package com.spacetraveler.starmap

import com.spacetraveler.hud.HudInitialDeployment
import com.spacetraveler.hud.HudInventoryItem
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 「初始 HUD 集合 = 沉浸星图可见集 = 星图沙盘可见集」的结构锁（审查 R11，2026-12-05）。
 *
 * ## 为什么这条必须是结构测试
 *
 * 缺陷形态是**三处各写一份默认值**：hud-4 的初始集合、`ImmersiveStarMapHost.visible`、
 * `StarMapSandboxHost.playerVisible`。只要有人新增一处"默认放出的物品"却只改其中一处，
 * 编译和单测都不会红，玩家看到的是"HUD 说已放出、场上没有"或反过来。
 *
 * 这里锁三件事：
 *
 * 1. [HudInitialDeployment.cabin] 的内容（星图与传送门**不在**其中）；
 * 2. 组合根的 `hudDeployedItems` 必须**从它派生**，不许再就地手写清单；
 * 3. 两套星图宿主的可见字段默认仍是 `false`（进舱那一刻画面上没有星图）。
 */
class ChartPresentationWiringTest {

    /** 模块工作目录 = `app`。 */
    private val mainSources = File("src/main/java/com/spacetraveler")

    private fun read(relativePath: String): String {
        val file = File(mainSources, relativePath)
        assertTrue("找不到源码：${file.absolutePath}", file.isFile)
        return file.readText()
    }

    @Test
    fun `进舱初始已放出集合只含平板与驾驶组件_望远镜星图唱片机传送门不在其中`() {
        val initial = HudInitialDeployment.cabin()
        assertTrue("平板进舱即在眼前", HudInventoryItem.TABLET in initial)
        assertTrue("驾驶组件随舱装配", HudInventoryItem.COCKPIT_GEAR in initial)
        assertFalse("2026-12-09 起望远镜退出玩家清单，进舱不再自动装", HudInventoryItem.TELESCOPE in initial)
        assertFalse("天体唱片机由玩家点 hud-4 才召唤", HudInventoryItem.RECORD_PLAYER in initial)
        assertFalse("星图默认不放出（2026-12-04 用户要求）", HudInventoryItem.STAR_MAP in initial)
        assertTrue(
            "2026-12-06 起传送门退出 hud-4（出舱改走地面圆盖），初始集合里当然也不该有它",
            HudInventoryItem.entries.none { it.id == "portal" },
        )
    }

    @Test
    fun `组合根的已放出集合从 HudInitialDeployment 派生`() {
        val host = read("tablet/PortholeEditorHost.kt")
        assertTrue(
            "hudDeployedItems 必须由 HudInitialDeployment.cabin() 初始化；就地手写清单会让契约再次散开",
            host.contains("private val hudDeployedItems = LinkedHashSet(HudInitialDeployment.cabin())"),
        )
    }

    @Test
    fun `两套星图宿主的可见字段默认仍为 false`() {
        val immersive = read("starmap/immersive/adapter/ImmersiveStarMapHost.kt")
        val sandbox = read("starmap/adapter/StarMapSandboxHost.kt")
        assertTrue(
            "沉浸星图默认不显示",
            immersive.contains("var visible: Boolean = false"),
        )
        assertTrue(
            "桌面沙盘默认不显示",
            sandbox.contains("private var playerVisible: Boolean = false"),
        )
    }

    @Test
    fun `组合根必须通过 ChartPresentationPolicy 解算星图呈现`() {
        val host = read("tablet/PortholeEditorHost.kt")
        assertTrue(
            "星图显隐必须来自 ChartPresentationPolicy（与 HUD 已放出的同一个结果）",
            host.contains("ChartPresentationPolicy.resolve("),
        )
        // 防止退回"IMMERSIVE 分支自己判断 rigReady 再决定回执"的写法
        assertFalse(
            "不许再手写 refused 判定（那是 policy 的职责）",
            host.contains("val refused = next && immersive"),
        )
    }
}
