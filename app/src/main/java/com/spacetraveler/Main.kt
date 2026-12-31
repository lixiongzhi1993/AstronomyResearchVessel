package com.spacetraveler

import androidx.compose.ui.unit.dp
import com.spacetraveler.companion.adapter.AstronomyWindow
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.foundation.dsl.DefaultStage
import com.pico.spatial.ui.foundation.dsl.Form
import com.pico.spatial.ui.foundation.dsl.Immersion
import com.pico.spatial.ui.foundation.dsl.SpatialAppScope
import com.pico.spatial.ui.foundation.dsl.Stage
import com.pico.spatial.ui.foundation.dsl.WindowContainer
import com.pico.spatial.ui.foundation.dsl.WindowContainerSize
import com.pico.spatial.ui.platform.ability.UpperLimbRenderMode
import com.pico.spatial.ui.platform.resize.CaptionBarType
import com.pico.spatial.ui.platform.resize.ContainerResizeType
import com.spacetraveler.browser.adapter.BrowserHostPage
import com.spacetraveler.content.HomePage
import com.spacetraveler.content.SurfaceStage
import com.spacetraveler.content.UniverseStage
import com.spacetraveler.media.MediaPanelSpec
import com.spacetraveler.media.adapter.MediaImmersivePage

/**
 * 应用所有空间容器的声明入口。
 *
 * 默认 LaunchStage 在同一空间中完成开场与进舱。出舱或沉浸播放后，
 * 保留独立的 UniverseStage 回舱入口，避免重播开场。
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
        DefaultStage { PicoTheme { HomePage() } }

        // The OS provides position, resize, minimize and close. Each launch has its own window tag.
        WindowContainer(
            id = com.spacetraveler.windows.adapter.DesktopWindows.ID,
            form = Form.Planar,
            defaultSize = WindowContainerSize(width = 800.dp, height = 528.dp),
            resizeType = ContainerResizeType.ContentMinSize,
            defaultCaptionBarType = CaptionBarType.Default,
            enableMaterialBackground = false,
        ) {
            PicoTheme {
                com.spacetraveler.windows.adapter.WindowsWindowPage(
                    bundle?.getString(com.spacetraveler.windows.adapter.DesktopWindows.KEY).orEmpty(),
                )
            }
        }

        // 多媒体系统显示屏（M1 / M2）：**不是默认容器**，由平板上的多媒体 App 打开
        // （`SpatialNavigator.openWindowContainer(MediaPanelSpec.WINDOW_ID, WINDOW_TAG)`）。
        //
        // 为什么单独一个容器而不是在 Stage 里自建 3D 面板：用户要的"和 PICO 带 UI 的 App
        // 一样拖动 / 缩放 / 最小化 / 关闭"就是系统窗口 chrome 提供的（标题栏拖动、边缘缩放），
        // 自建要重写一整套，还不符合设计规范。见 docs/design/media-player-app.md §2.1。
        //
        // `resizeType = ContentMinSize`：允许被系统缩放，但不允许缩到内容装不下。
        //
        // **磨砂底板必须关**：官方对视频窗口的推荐配置就是 `enableMaterialBackground = false`
        // （见 `spatial-sdk_video_video-faqs_can-the-window-corner-radius-...`）。
        // 2026-12-06 模拟器实测：开着底板时窗口里只看得到一层半透明磨砂灰，
        // 视频面与 2D 文案都被盖住 ⇒ 读起来像"内容没画出来"。
        WindowContainer(
            id = MediaPanelSpec.WINDOW_ID,
            form = Form.Planar,
            defaultSize =
                WindowContainerSize(
                    width = MediaPanelSpec.WINDOW_WIDTH_DP,
                    height = MediaPanelSpec.WINDOW_HEIGHT_DP,
                ),
            resizeType = ContainerResizeType.ContentMinSize,
            defaultCaptionBarType = CaptionBarType.Default,
            enableMaterialBackground = false,
        ) {
            PicoTheme { BrowserHostPage() }
        }

        // Small planar reference window, pinned to the platform minimum width.
        WindowContainer(
            id = AstronomyWindow.ID,
            form = Form.Planar,
            defaultSize = WindowContainerSize(width = 320.dp, height = 208.dp),
            resizeType = ContainerResizeType.ContentMinSize,
            defaultCaptionBarType = CaptionBarType.Default,
            enableMaterialBackground = false,
        ) { PicoTheme { AstronomyWindow.Page() } }

        Stage(
            id = UNIVERSE_STAGE_ID,
            // min/max 就是平台滑块的行程。初值 0 = 真实房间完全可见（与产品形态一致），
            // 往 100 拖 = 虚拟场景逐渐取代真实环境。
            immersion = Immersion(default = 0, min = 0, max = 100),
            upperLimbRenderMode = UpperLimbRenderMode.Default,
        ) {
            PicoTheme { UniverseStage() }
        }

        // 地表 Stage（`P4-D6d` V1）：出舱后打开的**纯虚拟**场景。
        // 两个 Stage 不会同时开着（ADR-0004 C2），切换走 closeStage() → openStage()。
        //
        // immersion 钉在 100：`Full` 本来就会隐藏真实环境、忽略沉浸度；钉住是**排干扰**——
        // 万一平台在 Full 下仍然读沉浸度，初值 0 会让"画不出东西"变成歧义，
        // 无法区分是 Full 不支持还是沉浸度为 0 造成的（BUG-0095 踩过这条）。
        Stage(
            id = SURFACE_STAGE_ID,
            immersion = Immersion(default = 100, min = 100, max = 100),
            upperLimbRenderMode = UpperLimbRenderMode.Default,
        ) {
            PicoTheme { SurfaceStage() }
        }

        // 多媒体**沉浸播放** Stage（180° / 360°）：球面 / 半球换掉整个视野。
        //
        // 为什么必须是 Stage 而不是窗口里的一块网格：`WindowContainer` 是矩形视口，
        // 球会被窗口边界裁成一块切片 —— 用户 2026-12-06 反馈的"一直保持平直形态"。
        // 平台同一时刻只允许一个 Stage（ADR-0004 C2），所以进出沉浸是
        // `closeStage()` → `openStage(...)`（`media/adapter/MediaStageTransition.kt`）。
        //
        // 形态由 `MediaStageTransition` 在打开时给 `Mixed`：真实房间仍透传，球面把视野盖住；
        // `Full` 会关掉透传，退出沉浸回舱内时会闪一下黑。
        Stage(
            id = MediaPanelSpec.IMMERSIVE_STAGE_ID,
            immersion = Immersion(default = 0, min = 0, max = 100),
            upperLimbRenderMode = UpperLimbRenderMode.Default,
        ) {
            PicoTheme { MediaImmersivePage() }
        }
    }

const val UNIVERSE_STAGE_ID = "UniverseStage"

/**
 * 地表场景的容器 id。**形态由调用方给**：产品出舱用 `Mixed`
 * （`EgressStageTransition.SURFACE_STAGE_STYLE`，`Full` 会关掉舱外门透传），
 * V1 探针入口才用 `Full`。
 *
 * 与 [UNIVERSE_STAGE_ID]（舱内 `Mixed`）成对：出舱 = 关舱内 Stage、开这一个，
 * 见 `docs/design/egress.md` §4。
 */
const val SURFACE_STAGE_ID = "SurfaceStage"

/**
 * **调试入口**：启动 Activity 时带 `--ez com.spacetraveler.extra.OPEN_STAGE true`，
 * 跳过片头，直接在默认 Stage 进舱。
 *
 * ## 为什么需要它
 *
 * Stage 是 3D 空间，`adb shell input tap` 打到的是虚拟显示，**进不了空间窗口的窗口坐标系**
 * （实测：用 uiautomator 查到的按钮坐标去点，Stage 不打开、应用日志里也没有任何反应）。
 * 没有这个入口，每次验证舱内改动都要人工在模拟器里用鼠标找按钮，无法脚本化。
 *
 * 只在可调试包里生效（判据 `ApplicationInfo.FLAG_DEBUGGABLE`，
 * 见 `platform/DiagnosticsGate.kt`），release 包带这个参数也没用。
 */
const val EXTRA_OPEN_STAGE = "com.spacetraveler.extra.OPEN_STAGE"

/**
 * **调试入口**：带 `--ez com.spacetraveler.extra.OPEN_SURFACE_STAGE true` 时，
 * 启动后直接用 `StageStyle.Full` 打开 [SURFACE_STAGE_ID]。
 *
 * 只服务 `P4-D6d` V1（"模拟器能否 Full 画纯虚拟内容"）；**不是**产品出舱形态
 * （产品出舱用 `Mixed`，见下面的 `SURFACE_STAGE_MIXED`）。同样只在可调试包生效。
 */
const val EXTRA_OPEN_SURFACE_STAGE = "com.spacetraveler.extra.OPEN_SURFACE_STAGE"

/**
 * **调试入口**：带 `--ez com.spacetraveler.extra.SURFACE_STAGE_MIXED true` 时，
 * 启动后用 `StageStyle.Mixed` 打开 [SURFACE_STAGE_ID]（舱内那份 extra 开的是 `Full`）。
 *
 * ## 为什么需要这一条
 *
 * 成对矩形门方案里，**只有 `Mixed` 下才留得住真实房间的透传**（`Full` 会把透传关掉）。
 * 所以要单独验一次"地表世界在 `Mixed` 里能不能把房间完全盖住"：
 * 盖得住 ⇒ 方案成立；盖不住（抬头看见天花板 / 墙角）⇒ 地表必须留在 `Full`，
 * 见 `docs/plans/2026-11-30-paired-portal-verification.md` §P1（门控 G2）。
 *
 * **不要**拿 `Progressive` + 沉浸度 0 代替：那个组合平台不合成任何虚拟内容（KB C64），
 * 会把"没画"误判成"渲染坏了"。
 *
 * 同样只在可调试包生效（`ApplicationInfo.FLAG_DEBUGGABLE`）。
 */
const val EXTRA_SURFACE_STAGE_MIXED = "com.spacetraveler.extra.SURFACE_STAGE_MIXED"
