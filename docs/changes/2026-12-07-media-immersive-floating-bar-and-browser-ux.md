# 修改报告：沉浸播放隐藏窗口并按需唤出浮条；浏览器 / 播放器交互全面重构

- 日期：2026-12-07
- 触发：用户反馈 ——

  > 180 度 3D 和全景播放时应该隐藏播放器窗口，玩家使用手柄点击 / 手势点击后，
  > 前方出现播放控制的 tool bar，以此符合这类播放器的设计；当前的播放前 / 浏览器的
  > 交互体验缺陷很多，查阅相关资料，参考优质开源项目的交互设计，全面重构当前
  > 播放器 / 浏览器的交互方式和使用体验；

  用户随后选定范围（A 档）：**交互质量重构：浮动工具栏 + 浏览器导航改造与影院模式**；
  点击方式只用**手柄扳机 + 手势捏合**，不做注视停留；窗口形态的控制条也**自动隐藏**
  （3 s），并提供唤回入口。
- 影响面：需求 · 设计 · 代码（`media`、`browser`、`debug`、`debug/command`；组合根只多一条转发）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求（新增） | 进沉浸只把窗口预览面收起、背景转透明 | 进沉浸直接 `minimizeWindowContainer(id, tag)`，窗口标题栏 / 底板 / 边缘缩放**全部离场** | 用户 2026-12-07 原话"应该隐藏播放器窗口" |
| 2 | 需求（新增） | 沉浸态没有可点的播放控制（只能回窗口） | 沉浸态有一条**跟着头走的浮动控制条**：默认不显示，扳机 / 捏合点击唤出，点空处收起，播放中 4 s 无交互自动收起 | 同上；参考 visionOS / Skybox VR / DeoVR 的"点画面出控制条"惯例 |
| 3 | 需求（新增） | 手势点击没有接进播放器 | 手部捏合取**上升沿**，与扳机合并成同一次点击意图（`barRig.update(triggerClicked=…)`） | 用户选定"只用手柄扳机 + 手势捏合" |
| 4 | 需求（新增） | 窗口形态控制条常显 | 播放中 **3 s** 无交互自动收起，右下角留一个唤回小块 | 用户选定"窗口形态下也自动隐藏" |
| 5 | 需求（新增） | 浏览器导航条与标签行常显，占掉一大块画面 | 新增**影院模式**（`chromeVisible=false`）：收起导航 + 标签行，只留网页，角落留唤回小块 | 用户"全面重构浏览器交互"；对齐桌面 / VR 浏览器的影院形态 |
| 6 | 交互（修正） | 可点区域视觉与命中同尺寸，空间屏上手抖容易点空 | 标签关闭等小图标命中区放大到 **32 dp**（视觉尺寸不变） | `interactive-affordance.mdc`「画多大就判多大」的允许例外：判得比画的大 |
| 7 | 交互（修正） | 按钮按下没有任何可见反馈 | 可点区域补上**按下态**（`BrowserTheme.accent → ink`、卡片换底）；悬停态仍交给 Spatial UI 自带效果（平台不向应用提供注视 hover 细节，见 KB `pico-spatial-runtime/06` §4.4），**自定义悬停提亮未做** | `interactive-affordance.mdc` |
| 8 | 缺陷修复（写进 BUG-0299） | 退出沉浸用只给 id 的 `restoreWindowContainer` | 改为同一对 `(id, tag)`，日志 `窗口恢复=true` | 模拟器实测 `窗口恢复=false` |
| 9 | 缺陷修复 | 沉浸后窗口帧循环停摆，调试指令排在最小化窗口的队列里 | `MediaScreenPage` 在 `ON_STOP` 立刻 `DebugCommandChannel.release(debugInbox)`；沉浸页每帧 `claim` + `drain` + 回包 | 2026-12-07 实测 `media status` 一直 `已排队，pending=1` |
| 10 | 调试通道（新增） | 没有绕过网页直接播视频的入口 | `media source <url>`（执行体在 `BrowserDebugHandle`） | 模拟器 Gecko 加载带 `<video>` 的页面会崩（BUG-0294），否则验不到播放器与控制条 |
| 11 | 调试通道（新增） | 无法模拟捏合 | `media pinch`：注入合成捏合 / 再发一次松开，走产品同一条判定链 | 模拟器没有真手（KB C15） |

## 2. 每条变更的展开

### 2.1 沉浸播放：窗口真正离场

- **原来的设计**（`docs/design/media-player-app.md` §3.4 旧文）：
  「沉浸期间窗口**不关**，但预览面收回、背景转透明（否则 1 m 的不透明面板挡住 12 m 的球）」。
  于是系统标题栏、窗口底板与缩放边缘仍浮在 360° 画面中央。
- **新的设计**：进沉浸时 `minimizeWindowContainer(MediaPanelSpec.WINDOW_ID, WINDOW_TAG)`；
  退出时 `restoreWindowContainer` **必须带同一个 tag**（BUG-0299）。
  `MediaScreenPage` 的 `ON_STOP` 需要区分"玩家按了系统最小化"与"自己发起的沉浸收起"：
  后者**不暂停、不退出播放**（日志 `沉浸中窗口收起（自己发起的最小化），不暂停、不退出`）。
- **为什么改**：用户明确说"隐藏播放器窗口"；窗口 chrome 在球面中央本身就破坏沉浸感。
- **影响**：`MediaScreenPage`、`MediaImmersivePage`、`MediaPanelSpec`（tag 复用）；
  文档 §3.4 同步改写。
- **没覆盖的**：真机上的窗口收起 / 还回时序；地表来源进沉浸的往返（`MediaOriginBookkeeper` 记 `SurfaceStage`）。

### 2.2 浮动控制条（沉浸态）

- **原来的设计**：控制条只在窗口里（`MediaControlBar`），沉浸时玩家必须扭头找窗口。
- **新的设计**（`media/adapter/MediaBarSpec` + `MediaImmersiveBarRig`）：

| 项 | 值 | 理由 |
| --- | --- | --- |
| 距离 | 1.4 m | 手臂可即、又不占中心视野 |
| 下垂 | 0.35 m（≈14°） | 不挡球面中心，视线下移即可 |
| 尺寸 | 0.92 m × 0.16 m | 与窗口控制条同比例、按 1.4 m 处的视角换算 |
| 朝向 | 偏航跟头水平朝向；俯仰被夹住 | 抬头 / 低头时不翻面、不贴脸 |
| 自动收起 | 4 s（播放中、无交互） | 与 visionOS 同类播放器一致 |
| 首次可见 | 进沉浸先亮 2.5 s | 调研结论：控制条不能只靠"发现隐藏区域" |
| 点击语义 | 条内 = 动作；空处 = 收起 | 与桌面播放器"点画面唤出 / 点空处隐藏"一致 |

- **为什么改**：用户要求"前方出现播放控制的 tool bar"。
- **影响**：新增 `media/adapter/MediaBarSpec.kt`（纯参数 + 纯状态机）与
  `media/adapter/MediaImmersiveBarRig.kt`（摆位、命中、贴图）；`MediaImmersivePage` 只接线。
- **没覆盖的**：真机射线抖动下的按钮命中率；条上"更多"菜单（音量滑条已是循环档）。

### 2.3 手势点击 = 扳机的同一次意图

- **原来的设计**：沉浸页只读 `ControllerRaySource.consumeTriggerClick()`；捏合只在舱内接进 HUD 点击通道。
- **新的设计**：
  - 沉浸页懒建 `HandPoseSource` + `HandGestureTracker`（与舱内同一套去抖：进入 3 帧 / 退出 2 帧）；
  - 每帧 `sample → HandGestureClassifier.classify(右手) → tracker.update`，
    取 `PINCH` 的**上升沿**（按住不放不连点）；
  - 与扳机按位或后送进 `barRig.update(triggerClicked=…)` 的**同一个入口**，
    样式 / 命中 / 空处收起只有一份实现。
- **为什么改**：用户选定"只用手柄扳机 + 手势捏合"。手部不可用时降级为只认手柄（日志 `手部=降级`）。
- **影响**：`MediaImmersivePage`；调试入口 `media pinch`（经 `HandPoseSource.injectGesture`，走产品链路）。
- **没覆盖的**：真机捏合阈值与误触率；两手同时捏合（只取右手主权）。

### 2.4 窗口形态控制条 3 s 自动收起

- **原来的设计**：窗口里控制条常显。
- **新的设计**：与沉浸态共用 `MediaBarState`，时限换成 `MediaBarSpec.WINDOW_AUTO_HIDE_SECONDS = 3`；
  收起态右下角留 `MediaBarSummonChip`（40 dp），点它 = 召唤；按下任一控制条按钮时 `keepAlive()` 重置倒计时。
- **为什么改**：用户选定"窗口形态下也自动隐藏"；常显控制条会压住视频下缘。
- **影响**：`MediaScreenPage` / `MediaControlBar` / `MediaBarSummonChip`。
- **没覆盖的**：窗口形态的"悬停 / 拖动进度条保活"未接线（`tick()` 仍传 `pointerOnBar=false` /
  `draggingTrack=false`，拖动中可能被 3 s 计时收走）；真机手指悬停判据也未验。

### 2.5 浏览器：三态反馈、32 dp 命中、影院模式

- **原来的设计**：导航 / 标签行常显；小图标命中区等于视觉尺寸；按钮按下没有可见反馈。
- **新的设计**：
  1. 每个可点区域都有**按下态**（`collectIsPressedAsState` → `BrowserTheme.accent → ink`、卡片换底）；
     **悬停态没有自绘**：平台明确不向应用提供注视 hover 细节（KB `pico-spatial-runtime/06-interaction-and-gestures.md` §4.4），
     Spatial UI 组件自带默认 hover 效果，自定义提亮要等真机确认默认效果是否够用；
  2. 标签关闭按钮等小图标命中区 ≥ 32 dp（视觉仍 12 sp 字 + 20 dp 图标）；
  3. `BrowserSnapshot.chromeVisible` 控制**影院模式**：收起导航 + 标签行，只留网页 + 角落唤回小块；
     调试读数 `media browser` 的 `导航=收起(影院)`。
- **为什么改**：用户"全面重构浏览器交互"；空间屏上手指 / 射线抖动比桌面触屏大。
- **影响**：`browser/BrowserSessionState`、`browser/adapter/BrowserChrome`、`BrowserHostPage`、
  `BrowserDebugHandle`（`theater` 指令）、`BrowserTheme`（新增文件）。
- **没覆盖的**：真机上影院模式的拖拽 / 缩放与网页输入的互斥；浏览器设置页（未做）。

### 2.6 退出沉浸后窗口没回来（BUG-0299）

- **原来的实现**：`exitImmersive` 里 `handle.restoreWindowContainer(MediaPanelSpec.WINDOW_ID)`。
- **根因**：收起用的是带 tag 的重载，恢复用只给 id 的重载 ⇒ 平台认不回实例、返回 `false`；
  窗口继续最小化 ⇒ 窗口页帧循环不恢复，调试指令堆到超时。
- **修复**：改为 `(WINDOW_ID, WINDOW_TAG)`；日志从 `窗口恢复=false` 变 `窗口恢复=true`。
- **影响**：`media/adapter/MediaImmersivePage`；详见
  [BUG-0299](../bugs/BUG-0299-media-exit-immersive-window-stays-minimized.md)。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`docs/design/media-player-app.md`](../design/media-player-app.md) §3.4 | 沉浸期间窗口改为**最小化**；补浮动控制条的摆位 / 唤出 / 收起 / 手势口径；链接 BUG-0299 |
| [`docs/design/multimedia-browser.md`](../design/multimedia-browser.md) §7.1 | 新增「交互形态」小节：三态反馈 / 32 dp 命中 / 影院模式 / 窗口控制条 3 s 自动收起 + 唤回小块 |
| [`docs/bugs/BUG-0299-media-exit-immersive-window-stays-minimized.md`](../bugs/BUG-0299-media-exit-immersive-window-stays-minimized.md) | 新建缺陷记录 |
| [`docs/bugs/README.md`](../bugs/README.md) | 症状表与索引表各加一行 |
| [`app/src/test/.../HostBudgetRules.kt`](../../app/src/test/java/com/spacetraveler/architecture/HostBudgetRules.kt) | 组合根 import 预算 664 → **661**（删掉 4 条早已不用的 import；`media source` 执行体搬进 `BrowserDebugHandle`，组合根不再认识 `BrowserWindowOwner`） |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 单测 | `:app:testDebugUnitTest` 全绿（633 套 / 5 875 例，0 失败，1 skipped） | `模拟器已验证` |
| 沉浸隐藏窗口 | `MEDIA-SCREEN: 沉浸中，窗口预览面已收起；窗口最小化=true`、`MEDIA-SCREEN: 沉浸中窗口收起（自己发起的最小化），不暂停、不退出` | `模拟器已验证` |
| 浮条自动收起 | 进沉浸 `MEDIA-BAR: 进沉浸，控制条先亮 2.5s` → `播放中 4s 无交互 → 自动收起`；`media status` 读 `控制条=收起 … vis=false` | `模拟器已验证` |
| 扳机唤出 / 空处收起 | `media click` → `控制条=显示 … vis=true`；再 `media click` → `vis=false` | `模拟器已验证` |
| 捏合唤出 / 松开不触发 | `media pinch` → `MEDIA-IMMERSIVE: 捏合 → 一次点击（与扳机同一条消费链）` + `vis=true`；再 `media pinch`（松开）→ 仍 `vis=true`、无第二条 `捏合 →` 日志；再捏 → `vis=false` | `模拟器已验证` |
| 退出沉浸 | `MEDIA-IMMERSIVE: 已退出沉浸（debug）舱内Stage回来=true 窗口恢复=true`，随后 `media status` 立即返回 `沉浸=否` | `模拟器已验证` |
| 窗口形态 3 s 自动收起 | `media play` 后 `控制条=显示 静止=3.0s 自动收起=0` → 4 s 后 `控制条=收起 自动收起=1` | `模拟器已验证` |
| 影院模式 | `media theater off` → `导航=收起(影院)`；`media theater on` → `导航=显示` | `模拟器已验证` |
| 索引校验 | `python tools/index/build_index.py --check` 退出码 0（2026-12-07） | `模拟器已验证` |

**未验证的部分**：

- 真机：捏合阈值 / 浮条在真实头姿下的摆位与命中、影院模式的拖拽缩放互斥。
- 浮条的**视觉**（贴图清晰度、按下底色）只验证了状态与读数，人眼观感未复核（模拟器截图抓不到空间层，KB C20）。
- 浏览器 chrome 的**按下态**只读了状态机，没有逐按钮截图取证；**悬停态未自绘**（平台不开放注视 hover 细节）。
- 窗口形态控制条的"悬停 / 拖动保活"未接线（`tick()` 该调用点 `pointerOnBar` / `draggingTrack` 恒为 `false`）。
- 从地表 Stage 进沉浸再退出的窗口还回时序。
- 浏览器网页本身的交互（滚动 / 缩放 / 表单）未在本轮重测。

## 5. 未决问题

1. **浏览器 chrome 的悬停态**：当前只有按下态。平台不向应用提供注视 hover 细节（KB `pico-spatial-runtime/06` §4.4），
   Spatial UI 自带默认 hover；真机确认"默认效果是否够用"，不够再考虑自绘（需要平台事件，未验证可得）。
2. **窗口形态控制条的悬停 / 拖动保活**：`MediaScreenPage` 的 `tick()` 仍传 `pointerOnBar=false`、
   `draggingTrack=false`，即"3 s 到点就收"；拖动进度条时若不松手会被收起。修法需要给 Compose 控制条补
   `onPointerEvent` 进出与拖动状态，属下一刀。
3. 影院模式下网页内容区是否要跟着放大（当前只收起 chrome，网页 viewport 不变）。
4. 窗口形态"点画面唤回控制条"目前只有角落小块入口；是否允许点视频面本身唤回，待真机手抖数据再定。
