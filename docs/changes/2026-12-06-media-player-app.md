# 修改报告：新增「舱内多媒体 App + 系统显示屏」需求，并作废「视频必须先变成 TextureResource」

- 日期：2026-12-06
- 触发：用户 2026-12-06 提出新需求（平板多媒体 App / 系统显示屏 / 隐藏与关闭语义），
  并要求先查 PICO Space Pro 的界面交互逻辑再动手
- 影响面：需求 · 设计 · 文档（**代码未改**；后续新增模块 `media`）
- 档位：全部平台结论按 KB 07 标注；本文**没有**任何"已实现"的断言

---

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求新增 | 无 | 平板里有**多媒体 App**；点开在玩家前方出现**系统显示屏**；屏下有可捏按钮 + 隐藏 / 关闭；3D / 全景视频；隐藏续播、关闭清缓存 | 用户 2026-12-06 原话（[media-player-app.md](../design/media-player-app.md) §1） |
| 2 | 设计推翻 | 应用内视频「必须先证明视频帧能变成 `TextureResource`」才算可行；否则降到低帧率或放弃 | **作废**。平台自带 `CypressMediaPlayer` + `VideoPlayerComponent`，视频帧由 SDK 内部解码上网格 | 解包 BOM `6.2.8` 的 `core` AAR（`本机核实`）+ 官方样例 `sample-play-spatial-video-in-an-app` |
| 3 | 设计新增 | 无 | 「系统显示屏」= Planar `WindowContainer`（拖动 / 缩放 / 最小化 / 关闭都由系统 chrome 提供），不自建 3D 面板 + 自绘标题栏 | KB 07 §1–§3（官方 `spatial-design_foundation_window.md`、`declare-a-windowcontainer.md`） |
| 4 | 设计新增 | 无 | 隐藏 / 关闭**不自造状态**：隐藏 = 最小化（`ON_PAUSE→ON_STOP`，不释放播放器）；关闭 = `ON_DESTROY` 才释放；再次打开用 `openWindowContainer(id, tag≠null)` 复用 | KB 07 §2–§3（官方 `manage-the-lifecycle-and-state-of-a-windowcontainer.md`、`open-or-close-a-windowcontainer.md`） |
| 5 | 设计新增 | 无 | 控制条走 `Toolbar`（窗口下方、Augment 规范），不叠在 3D 视频上（2D 压 3D 会被遮挡） | 官方 FAQ `how-to-add-playback-control` / `playback-control-buttons-obscured` |
| 6 | 名词新增 | 无 | 多媒体 App / 系统显示屏 / 播放器控制条 / 平面播放 / 沉浸播放 / 隐藏（窗口）/ 关闭（窗口） | [glossary.md](../glossary.md) §6.4 |
| 7 | 名词修正 | 「成对矩形传送门」写着"2026-11-30 起取代圆形平放出舱口的设计目标" | 改为**已停用**（2026-12-06 用户要求退回地面圆形盖），其派生词只作历史口径 | 用户 2026-12-06 + [egress.md](../design/egress.md) 开头「2026-12-06 现行形态」 |
| 8 | 需求澄清（M3） | 「屏下方可捏取的点」按**一排功能按钮**落地（`Toolbar`），且明确"不再额外画抓取小球" | ~~**两者都要**：`Toolbar` 功能按钮 **+** 窗口下沿一排独立小圆点抓手（自绘 `Augment`）~~ → **同日再改**：见 #9 | 用户 2026-12-06 选择「both」（后被 #9 收紧） |
| 9 | 设计收紧（M3） | 曾计划自绘「窗口下沿一排小圆点抓手」（`Augment`）与系统 chrome 并存 | **不作自绘圆点**：可捏取的落点由**系统窗口 chrome** 提供（标题栏拖动 + 边缘/边角缩放），屏下方只做功能按钮 | 用户 2026-12-06：「系统本身可以提供的就不另外制作」+ 本机核实（见 §2.6） |

---

## 2. 每条变更的展开

### 2.1 新增：平板多媒体 App + 系统显示屏（需求）

- **原来的设计**：平板只有驾驶 / 舷窗 / 导航 / 设置四类页面；看视频只能摘头显退出应用。
  早先的"应用内浏览"调研（[in-app-vr-browser-research.md](../design/in-app-vr-browser-research.md)）
  只给了模块骨架与投影纯函数，**没有入口形态**，也没提"系统窗口"这个载体。
- **新的设计**（可执行部分）：
  - 入口：平板首页新增一格「多媒体」；点它 → `openWindowContainer("media-screen", tag = "session")`。
  - 载体：Planar `WindowContainer`，默认 16:9（1760×990 dp），落位用系统默认（正前方 1.75 m），
    `captionbar` 常显、`materialbackground` 关（视频不需要磨砂底板）。
  - 控制条：窗口下方一条 `Toolbar`，左播放/暂停、中进度、右音量/投影/沉浸、最右隐藏/关闭。
  - 播放：`CypressMediaPlayer` + `VideoPlayerComponent`；平面用 `createVideoPanel`（米），
    3D 用 `VideoDimensionMode.SIDE_BY_SIDE / TOP_AND_DOWN`，全景用球/半球网格 + `FRONT` 剔除。
  - 沉浸：同一个播放器喂给球网格，`enabled` 切换 + `openStage/closeStage`。
- **为什么改**：用户明确要"与 PICO 带 UI 的 App 一样的操作逻辑"，那就是系统窗口的交互；
  自己实现一套拖动/缩放/最小化既不符合规范，也会把"隐藏保留缓存"做成第二套状态机。
- **影响**：新增 `docs/design/media-player-app.md`；`glossary.md` 新增 §6.4；
  需求索引与需求清单各加一条；代码无改动。
- **没覆盖的**：多媒体 App 的**内容来源**（仅 assets 样例 + 直链 URL，不做媒体库与网页浏览）、
  空间音频、字幕、倍速 UI、多窗口并排。

### 2.2 作废：Q1「视频帧 → `TextureResource`」

- **原来的设计**（原文引用，见该文旧 §4 Q1）：平台只给 `TextureResource.create(Bitmap)`，
  每张图 800–919 ms ⇒「30 fps 播放不可能」，验不通就要降到低分辨率低帧率或放弃视频。
- **新的设计**：视频这条路**不经 Bitmap**。`CypressMediaPlayer` 解码 + `VideoPlayerComponent`
  把帧贴到网格（`本机核实`：`core-6.2.8.aar` 里 `CypressMediaPlayer` / `VideoPlayerComponent` /
  `VideoMaterial` / `VideoDimensionMode` / `DisplayMode` / `MeshResource.createVideoPanel(float,float,float)`
  全部存在）。
- **为什么改**：旧结论只对"用 Media3 / 第三方播放器"这一条路成立。官方样例甚至写明
  **4K 素材面向模拟器、8K 面向真机**，说明这条路在模拟器上就是设计内的。
- **影响**：`in-app-vr-browser-research.md` 顶部加修订说明、§4 Q1 划掉、§5 实施顺序改写；
  新方案见 `media-player-app.md`。**未推翻的**：网页浏览（Q2：Full Stage 里能否放 `WebView`）
  仍是硬问号，仍要实测。
- **没覆盖的**：模拟器实际能不能出第一帧（降级为 `media-player-app.md` 的 Q-A，未验证）。

### 2.3 新增：隐藏 / 关闭 = 系统生命周期（这是本轮最关键的一条）

- **原来的设计**：无（用户新提）。容易的错法是"自己在应用里维护一个缓存 Map / 单例播放器"。
- **新的设计**：

  | 事件 | 处理 |
  | --- | --- |
  | `ON_PAUSE` | `pause()`，记 `positionMs` |
  | `ON_STOP`（隐藏） | **不释放**播放器 |
  | `ON_RESUME` | 回到原状态（不自动播） |
  | `ON_DESTROY`（关闭） | `stop()` + `unregister…` + `close()`，清状态 |

  再次打开用 `openWindowContainer(id, tag = "session")`：同 `id` + 非空 `tag` ⇒ **复用**原窗口，
  Compose 状态与播放器都在；关闭后重开（或 `tag = null`）⇒ 全新 `ON_CREATE`。
- **为什么改**：官方把"最小化 / 关闭"的生命周期写得非常明确，直接照抄比自造状态机更可靠，
  也自然避免"隐藏了但声音还在舱里"和"隐藏后仍被非焦点窗口限流"两个坑（隐藏时一律 `pause()`）。
- **影响**：`media-player-app.md` §3.5；KB 07 §2–§3。
- **没覆盖的**：真机上"隐藏后系统是否真的停掉音频焦点"未验证。

### 2.4 修正：「成对矩形传送门」在词汇表里的状态

- **原来的写法**：「2026-11-30 起取代圆形平放出舱口的设计目标（未实现）」。
- **新的写法**：**2026-12-06 已停用**（产品不再建门，退回地面圆形盖），
  其派生词（A1/B1/A2/B2、穿行/绕过、遮罩板、分侧呈现）只作历史口径。
- **为什么**：`docs/design/egress.md` 已在同日改成圆盖现行形态，词汇表不改会让下一个人按旧名排期。
- **影响**：仅 `glossary.md` 一行；行为无改动。

### 2.5 澄清：M3 的「点」= 功能按钮 + 抓手圆点（both）

- **原来的设计**（本报告 §2.1 与本日 `media-player-app.md` §3.3 的原文）：
  「『可捏取的**点**』在本设计里落地为**这排按钮本身**……**不再额外画抓取小球**：
  拖动 / 缩放交给系统标题栏与边角把手」，并把这一点列为未决 1 等用户确认。
- **新的设计**：
  - **两块并存，不合并**：`Toolbar` 功能按钮（播放 / 进度 / 音量 / 投影 / 沉浸 / 隐藏 / 关闭）
    ＋ 窗口**下沿**一排独立小圆点抓手（自绘 `Augment`，`anchor = (0.5, 1.0, 0)`、
    `alignment` 取顶部对齐档、成员名待核实；依据官方 `augment.md` 的归一化锚点定义）。
  - **层叠**：圆点贴窗口下沿，功能按钮在其下方 16–32 dp，互不重叠；两者都在窗口外容器，
    因此不受「2D 压 3D 被遮挡」影响。
  - **职责**：按用户原话，圆点是"拖动 / 缩放的把手"。但系统 chrome 的标题栏与边角把手**关不掉**，
    同一份窗口位姿会出现两个写者 —— 这一条必须先解决（新未决 1a），**不是先画出来再说**。
  - **新增两个硬前置**：**Q-D**（`Augment` composable 在本项目 BOM 可用吗、与 `Toolbar` 是否重叠）、
    **Q-E**（能否程序化设置窗口位姿）。Q-E 不通过，圆点就只是装饰，M3 只能按未决 1a-(a) 降级成槽位摆位。
- **为什么改**：用户 2026-12-06 在「一排按钮 / 一排小圆点抓手 / 两者都要」三个选项里选择了 **both**。
- **影响**：`media-player-app.md` §1 M3 行、§3.3（拆成 3.3.1 / 3.3.2）、§4 未决 1、§5 增 Q-D/Q-E、
  §6 增 S3b；`glossary.md` §6.4 新增「屏下抓手点」；`handoff-2026-12-06-media-player-and-backup.md`
  的前置条件改写。**代码未改**。
- **没覆盖的**：圆点与系统 chrome 的职责边界（未决 1a，等用户拍）、Q-D / Q-E 未实测、
  圆点尺寸与行距的真机捏取手感未验。这三条没解决之前，S3b 不进入实现。

### 2.6 收紧（同日再改）：不自绘抓手圆点，拖动 / 缩放归系统 chrome

> 本节推翻 §2.5 的结论。§2.5 保留原样，只用来看"曾经想怎么做"。

- **原来的设计**（§2.5）：`Toolbar` 功能按钮 **+** 窗口下沿一排自绘小圆点抓手（`Augment`），
  圆点负责拖动 / 缩放；并登记 Q-D（`Augment` 是否可用）、Q-E（能否程序化改窗口位姿）。
- **新的设计**：**不自绘圆点**。M3 的"可捏取的点"由三层组成，全部是系统给的：
  1. 抓**标题栏** = 拖动（`captionbar` 控制常显 / 3 s 自动隐藏）；
  2. 抓**窗口边缘 / 边角** = 缩放（`resizetype` / `resizerestriction`）；
  3. 屏下方**那排功能按钮**（`Toolbar`）= 播放 / 进度 / 音量 / 投影 / 沉浸 / 隐藏 / 关闭。

  以下替代方案也被否掉：**"槽位摆位 / 一键回正前"**（没有位姿 API，唯一改位置的办法是关闭重开，
  而关闭会走 `ON_DESTROY` 清缓存，直接违反 M5 / M6）。
- **为什么改**：用户 2026-12-06 说「系统本身可以提供的就不另外制作」。核实后系统确实**已经提供**
  拖动与缩放的入口；同时"一排小圆点"这种组件不存在，且没有 API 支撑（见下面三条证据）。
- **依据（三条，全部可复查）**：

  | # | 事实 | 证据 | 档位 |
  | --- | --- | --- | --- |
  | 1 | 拖动 / 缩放的入口是系统 chrome（标题栏 + 窗口边缘） | 官方 `spatial-design_foundation_window.md`、`declare-a-windowcontainer.md` | 官方文档（未实测） |
  | 2 | SDK 里没有「抓手点 / 拖动条」组件 | 解包 `design-6.2.8.aar`（701 类）只有 `TitleBar` / `Toolbar` / `TabBar` / `Subwindow` / `Snackbar`；`ui-foundation-6.2.8`、`platform-6.2.8` 也无 handle / dots 类。模拟器 `dumpsys window`：8 个 `com.picoxr.systemui` 窗口 vs 本项目 1 个 ⇒ 装饰由系统进程画 | `本机核实` |
  | 3 | 没有窗口位姿 API | `WindowContainerParamsUpdater` 只有 `setCaptionBarType` / `setResizeRestriction` / `setVolumeBasePanelType` / `toggleMaterialBackground`；`SpatialNavigator` 只有 open / close / minimize / restore；`SpatialContainerUtils` 只有 `resizeCurrentWindowContainer(Context, Int, Int)`；`placement` 只在打开时相对锚点生效 | `本机核实`（结构） |

  附带结论：**Q-D 的答案是"`Augment` 存在"** —— `AugmentContentAlignment`（含 `TopCenter` 等 9 个成员）、
  `AugmentsKt`、`AugmentProperties` 都在 `com.pico.spatial.ui.foundation` 里；但不再需要它。
  **Q-E 的答案是"不能"**，这正是取消圆点的决定性依据。
- **影响**：`media-player-app.md` §1 M3 行、§3.3（3.3.2 改为「不做」并列出三条证据）、§4 未决 1、
  §5（删 Q-D / Q-E，改回三个问号，附作废说明）、§6（删 S3b）；
  `glossary.md` §6.4「屏下抓手点」改**已停用**；KB 07 §2.1 / §5 / §6 增补；
  需求清单与交接文档的前置条件回退。**代码未改**。
- **没覆盖的**：真机上标题栏与边缘把手的**捏取手感**（是否够大、是否会被 Toolbar 挡住）未验；
  这属于 `模拟器已验证` 之前的人眼判据，排在 S3 验收里，不单列探针。

---

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/knowledge-base/pico-spatial-runtime/07-window-and-video.md` | **新建**：窗口尺寸/缩放/生命周期、`openWindowContainer` 的 tag 语义、视频两条通道与投影、`SortAsUIElementComponent`、AAR 类表 `本机核实` |
| `docs/knowledge-base/CHANGELOG.md` | 追加一行（2026-12-06 / KB 07） |
| `docs/knowledge-base/pico-spatial-runtime/00-index.md` | §1 分工表新增一行指向 KB 07 |
| `docs/design/media-player-app.md` | **新建**：需求 M1–M8、平台口径、模块边界、打开链路、控制条、隐藏/关闭、Q-A/Q-B/Q-C、S0–S6 实验顺序 |
| `docs/design/in-app-vr-browser-research.md` | 顶部加修订块；§4 Q1 划掉并指到新文；§5 说明 S2 换路径 |
| `docs/glossary.md` | 新增 §6.4（七个在用名词 + 一个同日停用的「屏下抓手点」）；「成对矩形传送门」改为已停用；头部加修订行 |
| `docs/requirements/notes-2026-12-06.md` | 追加一节（本需求） |
| `docs/requirements/index.md` | 「应用内浏览能力」一行的状态改写（Q1 作废、改为多媒体 App 方案） |
| `docs/changes/README.md` | 加本报告一行索引（同日追加 M3 澄清与收紧说明） |
| `docs/handover/handoff-2026-12-06-media-player-and-backup.md` | 「前置条件：先问可捏取的点」改写为已确认（系统 chrome 提供，不自绘） |
| `docs/knowledge-base/pico-spatial-runtime/07-window-and-video.md` | 新增 §2.1「系统提供什么 / 不提供什么」；§5 增三条 `本机核实`；§6 的 Q-D / Q-E 改为已核实结论 |

---

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 解包 `core-6.2.8.aar` / `design-6.2.8.aar` / `platform-6.2.8.aar` 列类与 `javap` 读签名 | `CypressMediaPlayer` / `VideoPlayerComponent` / `VideoComponent` / `VideoMaterial` / `VideoDimensionMode` / `DisplayMode` / `SortAsUIElementComponent` / `SurfaceRenderTexture` / `createVideoPanel(float,float,float)` / `Toolbar` / `SpatialContainerUtils.resizeCurrentWindowContainer(Context,int,int)` 均存在 | `本机核实`（结构，不是渲染） |
| 官方语料 9 篇（window / augment / 视频 5 篇 / windowcontainer 3 篇） | 窗口尺寸与缩放模式、最小化/关闭生命周期、tag 复用语义、`Toolbar` 控制条、球面 `FRONT` 剔除、尺寸三处同源 | `官方文档（未实测）` |
| 解包 `design-6.2.8.aar`（701 类）/ `ui-foundation-6.2.8.aar` / `platform-6.2.8.aar`，按类名查 handle / dots / chrome | **没有**抓手点或拖动条组件；窗口装饰不在应用侧画。`Augment` 确实在 `ui.foundation`（`AugmentsKt` / `AugmentContentAlignment` 含 `TopCenter`） | `本机核实`（结构） |
| 逐个读 `WindowContainerParamsUpdater` / `SpatialNavigator` / `SpatialContainerUtils` 的公开成员（语料 api-reference） | 只有 4 个 setter + open/close/minimize/restore + 按像素 resize；**没有**设置窗口位置 / 深度的 API ⇒ 自绘把手无法拖窗口 | `本机核实`（结构） |
| 模拟器 `dumpsys window windows`（App 已启动） | 10 个窗口中 8 个属 `com.picoxr.systemui`、本项目 `com.spacetraveler` 只占 1 个 ⇒ 窗口装饰由系统 UI 进程承载 | `模拟器已验证`（只证明归属，不证明手势手感） |
| 模拟器跑视频 / 在 Full Stage 上开 WindowContainer | **没跑** | `未验证` |

---

## 5. 未决问题

1. ~~**「可捏取的点」的形态**~~ **已定（2026-12-06，同日两次）**：最终方案 = **系统 chrome 提供
   拖动（标题栏）/ 缩放（窗口边缘）+ 我们只做功能按钮**，**不自绘抓手圆点**，见 §2.6。
   随之**作废**此项下的 1a（与 chrome 抢位姿）与 1b（圆点尺寸），也**否掉**"槽位摆位"替代方案
   （没有位姿 API）。
2. **Full Stage 里能否再开 `WindowContainer`**（Q-B）：验不通就要退到"Stage 内自建面板 +
   自绘标题栏"，`M4`（与系统 App 一致）要打折，这个取舍必须由实测决定，不能先写代码。
3. **沉浸播放用新 Stage 还是复用现有 Stage**：受 ADR-0004「两个 Stage 不同时开」约束，
   倾向新开专用 Stage，待与地表/宇宙 Stage 的切换状态机一起确认。
4. **默认尺寸与是否等比缩放**：16:9 之外（竖屏、4:3、超宽）的默认值，以及
   `resizerestriction` 取 `0` 还是 `1`。
