package com.spacetraveler

import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.dsl.DefaultWindowContainer
import com.pico.spatial.ui.foundation.dsl.Immersion
import com.pico.spatial.ui.foundation.dsl.SpatialAppScope
import com.pico.spatial.ui.foundation.dsl.Stage
import com.pico.spatial.ui.platform.ability.UpperLimbRenderMode
import com.spacetraveler.content.HomePage
import com.spacetraveler.content.UniverseStage

/**
 * 应用所有空间容器的声明入口。
 *
 * 承载模型（见 docs/design/README.md 决策 W、X，ADR-0004）：
 * - **默认容器 = WindowContainer**：房间里的 2D 界面（仪表 / 航路 / 日志）。
 * - **非默认容器 = Stage**：舱内空间。启动时不自动打开，需 `openStage()` 显式打开。
 *
 * ## 关于 `immersion`（2026-10-30 追加，**仅用于调试**）
 *
 * 产品决策是「舱内 = 真实房间」（`StageStyle.Mixed`），**不做沉浸度**（ADR-0004 §4）。
 * 但调试时需要「把房间隐去看星空」，所以这里声明一个 `Immersion` 区间。
 *
 * 平台分工（实测，见 ADR-0004 §4.4）：
 * - 区间与初值**可以**在声明期给（`Immersion` 是公开 DSL）；
 * - 运行期**改不了**（`StageImmersionManagerImpl.updateStageImmersion` 是 `internal`）；
 * - 值**读得到**（`LocalStageImmersionManager.currentImmersionLevel`，是 `IntState`）。
 *
 * 所以滑块由**平台**提供，玩家拖它 = 改沉浸度；我们只能读并做出反应。
 * 该区间只在 `StageStyle.Progressive` 下真正生效，`Mixed` 下被忽略。
 *
 * **不要用 Progressive + 初值 0 当入口**（2026-11-14，KB C64）：这个组合平台不合成任何虚拟内容，
 * 画面上只剩房间。要看舱内 3D，打开时用 `StageStyle.Mixed`。
 */
fun mainApp(scope: SpatialAppScope) =
    with(scope) {
        DefaultWindowContainer { PicoTheme { HomePage() } }

        Stage(
            id = UNIVERSE_STAGE_ID,
            // min/max 就是平台滑块的行程。初值 0 = 真实房间完全可见（与产品形态一致），
            // 往 100 拖 = 虚拟场景逐渐取代真实环境。
            immersion = Immersion(default = 0, min = 0, max = 100),
            upperLimbRenderMode = UpperLimbRenderMode.Default,
        ) {
            PicoTheme { UniverseStage() }
        }
    }

const val UNIVERSE_STAGE_ID = "UniverseStage"

/**
 * **调试入口**：启动 Activity 时带 `--ez com.spacetraveler.extra.OPEN_STAGE true`，
 * 应用启动后自动打开 [UNIVERSE_STAGE_ID]。
 *
 * ## 为什么需要它
 *
 * Stage 是 3D 空间，`adb shell input tap` 打到的是虚拟显示，**进不了空间窗口的窗口坐标系**
 * （实测：用 uiautomator 查到的按钮坐标去点，Stage 不打开、应用日志里也没有任何反应）。
 * 没有这个入口，每次验证舱内改动都要人工在模拟器里用鼠标找按钮，无法脚本化。
 *
 * 只在可调试包里生效（判据 `ApplicationInfo.FLAG_DEBUGGABLE`，
 * 见 `content/HomePage.kt` 的 `isDebuggable()`），release 包带这个参数也没用。
 */
const val EXTRA_OPEN_STAGE = "com.spacetraveler.extra.OPEN_STAGE"
