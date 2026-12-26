# 舱内多媒体 App 与系统显示屏（浏览器 + 播放器）：需求、平台交互口径与实现

- 日期：**2026-12-06**（同日晚间按用户反馈改过一次，见 §3.4 与
  [`changes/2026-12-06-media-panoramic-immersive.md`](../changes/2026-12-06-media-panoramic-immersive.md)）
- 状态：**已实现，模拟器已验证**。M1–M7 全部有代码；`Q-A / Q-B / Q-C` 三个平台问号已实测闭合（§5）。
  剩下的是真机与人眼观感（见 §8）。
- 触发：用户 2026-12-06 要求「平板里放一个多媒体 App，点开在玩家前方出系统显示屏，
  屏下有可捏取的『点』与关闭 / 隐藏按钮，操作逻辑与 PICO 带 UI 的 App 一致；
  隐藏保留缓存续播、关闭清缓存」。同时要求**先查 PICO Space Pro 的界面交互逻辑**
  （拖动、缩放、3D / 全景视频播放）。同日晚间追加：

  > 当前播放前屏幕一直保持平直形态应该是不对的，因为 180 度 3D 必然弯曲，
  > 360 度全景更是应该完全替换视野；调研相关播放器的实现方式，完善此播放器，
  > 建议互联网下载几个几秒的 3D 视频，以及全景视频导入模拟器做测试

- 影响面：需求 · 设计 · 新增一级包 `media`（不改现有模块内部，组合根加一行）
- 名词：见 [`docs/glossary.md`](../glossary.md) §6.4；平台事实见
  [KB 07](../knowledge-base/pico-spatial-runtime/07-window-and-video.md)

> **2026-12-07 起入口与形态变了**：这个 app 已升级为
> [「多媒体浏览器」](multimedia-browser.md)（网页 + 流媒体播放 + 网页视频 3D 接管），
> 播放器现在是浏览器里的一个**形态**（`BrowserMode.PLAYER`），不再是独立入口。
> 本文的播放器载体设计（窗口预览面 / 沉浸球 / 一个播放器两个 sink）仍然有效。

---

## 0. 一句话结论

**这件事不需要自研播放器，也不需要「把视频帧变成 `TextureResource`」。**
本项目 BOM `6.2.8` 提供 [VideoPlayerComponent](https://developer.picoxr.com/document/spatial-sdk/use-video-player-component/) 与 [VideoComponent](https://developer.picoxr.com/document/spatial-sdk/use-video-component/)。
2026-12-26 起采用后者接收 Android 播放器画面，保留官方空间视频样例的窗口与球面结构。

> 一个 Planar `WindowContainer` 当播放面板 + 一条 `Toolbar` 控制条（浮在窗口下方）
> ＋ 一个 `Stage` 里的球面当沉浸播放，**共用一个播放器**；窗口自带的标题栏提供
> 拖动 / 缩放 / 最小化 / 关闭。

所以本项目的活只是：**把这个形态接到「平板的多媒体 App」这个入口上**，
并把「隐藏 / 关闭」明确映射到系统生命周期，而不是自己维护一套缓存状态。

---

## 1. 需求（用户 2026-12-06 原话，逐条编号）

| # | 需求 | 状态 |
| --- | --- | --- |
| M1 | 平板电脑里有一个**多媒体 App**（一个入口，与驾驶 / 舷窗 / 导航 / 设置并列） | **已实现**（模拟器） |
| M2 | 点击打开后，在**玩家前方**出现一个**系统显示屏** | **已实现**（模拟器） |
| M3 | 系统显示屏**下方有可捏取的「点」**，并有**关闭**与**隐藏**按钮 | **已实现**：可捏落点 = 系统 chrome（标题栏拖动 + 边缘缩放）+ 屏下一排功能按钮；**不自绘抓手圆点** |
| M4 | 播放器的操作逻辑与 **PICO 带 UI 的 App 一致**（拖动 / 缩放 / 播放控制 / 进沉浸） | **已实现**（拖动/缩放归系统；播放控制在 `MediaControlBar`） |
| M5 | **隐藏**：保留缓存，再次打开可继续使用（续播、位置与状态都在） | **已实现** |
| M6 | **关闭**：清理缓存，再次打开是干净的 | **已实现** |
| M7 | 播放 **3D 视频 / 全景视频**（含 180° / 360°，立体与否） | **已实现**：平面 2D / 平面 SBS / 平面 TB / 180° 半球 / 180° 半球立体 / 360° 整球。**360° 立体与 TB 全景未做**（加一个枚举即可） |
| M8 | 先查清 PICO Space Pro 的 App 界面交互逻辑（拖动、缩放、视频播放）再动手 | **已完成**（见 §2 / KB 07） |
| M9 | 180° **必须是弯的**、360° **必须完全替换视野**（2026-12-06 追加） | **已实现**：见 §3.4 |

**不在本轮范围**：任意网站浏览（需要浏览器引擎，见
[`in-app-vr-browser-research.md`](in-app-vr-browser-research.md)）、DRM 流媒体、多标签、
弹幕、书签同步、空间音频 HRTF。

---

## 2. 平台交互口径（查证结论，细节在 KB 07）

### 2.1 拖动与缩放：系统给，不要自绘

| 用户动作 | 谁提供 | 关键属性 |
| --- | --- | --- |
| 抓标题栏拖动 | 系统窗口 chrome | `captionbar`（`0` 常显 / `1` 3 s 自动隐藏） |
| 抓边角缩放 | 系统缩放把手 | `resizetype`（`1` 只约束最小 / `2` 同时约束最大最小）、`resizerestriction`（`0` 自由 / `1` 等比） |
| 走近走远的视觉大小 | 系统 | `worldscaletype`：`1` 动态（视大小不变，像系统面板）/ `2` 固定（像真实物体，走远变小） |

尺寸口径：Planar 默认 **1280×720×640 dp**（深度固定 640）、下限 **320×180**、
上限 **2700×1800**、默认落在正前方 **1.75 m**、圆角 **32 dp**。

> ⚠️ 后果：**屏幕不要做成"跟着头走"的 HUD**。系统窗口是空间锚定的，转头会离开视野——
> 这正是用户说的"系统显示屏"该有的行为，也和 HUD 面板组（跟头）是两件事。

### 2.2 隐藏 vs 关闭：就是系统的「最小化」与「关闭」

| | 隐藏（最小化） | 关闭 |
| --- | --- | --- |
| 生命周期 | `ON_PAUSE → ON_STOP`（**不销毁**）→ 再打开 `ON_START → ON_RESUME` | `ON_PAUSE → ON_STOP → ON_DESTROY` |
| 我们该做什么 | 暂停播放、**保留**播放器与进度 | 解绑视频材质，释放播放器与输出，清空状态 |
| 再次打开 | `openWindowContainer(id, tag = "…")` **复用**同一个窗口 ⇒ 状态还在 | 新窗口（`ON_CREATE`）⇒ 全新 |

也就是说 **M5 / M6 不需要自造缓存状态机**：`tag` 非空 + 在 `ON_STOP` 里不释放，
隐藏就是续播；把释放放进 `ON_DESTROY`，关闭就是清缓存。

### 2.3 视频播放的形态（官方样例的做法）

| 形态 | 载体 | 备注 |
| --- | --- | --- |
| 平面 2D | `MeshResource.createVideoPanel(w, h, corner)` + `VideoMaterial(OPAQUE, MONO, BACK)` | 宽高单位是**米** |
| 平面 3D（SBS / TB） | 同一个平面网格 + `VideoDimensionMode.SIDE_BY_SIDE` / `TOP_AND_DOWN` | `DisplayMode.MONO/STEREO` 切「当 2D 看 / 当 3D 看」 |
| 180° / 360° | **球 / 半球网格** + `MaterialCullingMode.FRONT`（剔正面看内壁） | 双目用 SBS / TB；`MULTIPLE_VIEW` 画质最高但显存翻倍 |

- 使用 Android `MediaPlayer` 解码，通过 PICO `SurfaceRenderTexture` 和 `VideoComponent` 显示。
  支持范围取决于设备解码器和片源。内置样片、本机文档与网页视频共用控制逻辑。
- 控制条放 **`Toolbar`（窗口下方）**，第一帧出来之前禁用进度与沉浸按钮；
  加载 / 失败用 `AttachmentPanel` 盖在画面上。
- 尺寸三处必须同源：窗口 `defaultSize`(dp) → `SpatialView.fillMaxSize()` →
  网格米尺寸（`PhysicalLengthConverter.dpToLength`）。窗口可缩放时用 `BoxWithConstraints`
  现算并 **`setMesh(newMesh)`** 只换网格（保住材质与 Surface 绑定）。

---

## 3. 设计（本项目怎么落）

### 3.1 模块边界（删掉它不影响其它模块）

```
com.spacetraveler.media            // 纯领域（JVM 可测，不 import com.pico.spatial.*）
├─ MediaSource.kt                  // 播放源：assets 相对路径 / 直链 URL / 本地文件
├─ MediaProjection.kt              // 平面 / SBS / TB / 180 / 360 → 网格形状与眼别拆分（纯函数）
├─ MediaPanelSpec.kt               // 面板尺寸（dp）、圆角、距离、缩放模式
└─ MediaSessionState.kt            // 播放状态机：IDLE/preparing/playing/paused/ended/error + 续播位置

com.spacetraveler.media.adapter    // 平台
├─ MediaScreenRig.kt               // WindowContainer 内容：SpatialView + 视频实体 + setMesh
├─ MediaPlayerRig.kt               // Android MediaPlayer 生命周期、定位与实际位置回读
├─ MediaVideoOutput.kt             // 供两个空间场景共享的纹理和 Surface
└─ MediaImmersiveStage.kt          // 沉浸球 Stage（与平面共用同一个播放器）
```

- 「新增一种来源 / 一种投影」= 新增一个实现 + 组合根一行，不改其它模块。
- 平板里的**入口**仍归 `tablet` 模块，只新增一个 App 屏（新增文件），不往 `TabletShell`
  塞分支；`TabletShell` 只多一行注册。

### 3.2 打开链路（M1 → M2）

```
平板首页「多媒体」图标
  → 打开系统显示屏：openWindowContainer(id = "media-screen", tag = "session")   // 复用语义
  → 屏幕出现在玩家前方 1.75 m（系统默认落位；播放器不自己摆位）
  → 第一次打开才建播放器与视频实体；之后 tag 相同即复用
```

**为什么用 `WindowContainer` 而不是自建 3D 面板**：
用户要的「与 PICO 带 UI 的 App 一样的拖动与缩放」「有隐藏 / 关闭按钮」，
恰好就是系统窗口 chrome 提供的东西。自建 3D 面板要把标题栏、拖动、缩放、最小化
全部重写一遍，还不符合设计规范。

### 3.3 屏幕下方的「点」（M3）：功能按钮 + 系统 chrome 的拖动把手

2026-12-06 定：**可捏取的落点由系统提供，我们不另做抓手圆点**。
屏下方只挂一排功能按钮；拖动与缩放归系统窗口 chrome（标题栏 + 边缘把手）。

#### 3.3.1 功能按钮（`Toolbar`）

按官方 Augment 规范：主操作放**窗口下方**、与窗口边缘距离 ≤ 32 dp、宽度不超过窗口宽。
本项目的控制条从左到右：

| 位置 | 控件 | 说明 |
| --- | --- | --- |
| 左 | 播放 / 暂停 | 第一帧前禁用 |
| 中 | 进度条（`Slider`） | 拖动中只改 UI，松手才 `seekTo`。平台拒绝时保留旧位置，接受后先显示目标，完成后回读，续播以播放时钟为准。 |
| 右 1 | 音量 | `setVolume(0..1)` |
| 右 2 | 投影切换（平面 / SBS / TB / 180 / 360 / 单双目） | 可选值由 `MediaProjection` 给，不合法组合不显示 |
| 右 3 | 沉浸播放（进出球面 Stage） | 第一帧前禁用 |
| 最右 | **隐藏** / **关闭** | 隐藏 = 系统最小化；关闭 = 系统关闭 |

定位使用毫秒和 [Android SEEK_CLOSEST](https://developer.android.com/reference/android/media/MediaPlayer#SEEK_CLOSEST)，目标可以位于两个关键帧之间。平台回调在主线程检查播放器归属，换源后丢弃旧实例的回调。定位完成、续播后均回读解码器，验收还要对照实际帧画面。详见[长关键帧定位](../changes/2026-12-26-media-seek.md)。

#### 3.3.2 抓手圆点：**不做**（2026-12-06 定，三条证据）

用户 2026-12-06 的原则是「系统本身能提供，就不要另外制作」。核实下来系统能提供的正是
**拖动入口**，而"一排小圆点"这种组件既不在 SDK 里、也没有 API 支撑：

| # | 事实 | 证据 | 档位 |
| --- | --- | --- | --- |
| 1 | 拖动 / 缩放的入口是**系统 chrome**：抓**标题栏**拖动、抓**窗口边缘/边角**缩放 | 官方 `spatial-design_foundation_window.md`、`declare-a-windowcontainer.md`（`captionbar` / `resizetype` / `resizerestriction`）；Volumetric 另有底板与拖动控制 | 官方文档（未实测） |
| 2 | SDK **没有**「抓手点 / 拖动条」组件 | 解包 `design-6.2.8.aar`（701 类）只有 `TitleBar` / `Toolbar` / `TabBar` / `Subwindow` / `Snackbar`；`ui-foundation-6.2.8` 与 `platform-6.2.8` 也无 handle / dots 类 ⇒ 窗口装饰不在应用侧画 | `本机核实` |
| 3 | **没有窗口位姿 API**，自绘的点即使画出来也拖不动窗口 | `WindowContainerParamsUpdater` 仅 `setCaptionBarType` / `setResizeRestriction` / `setVolumeBasePanelType` / `toggleMaterialBackground`；`SpatialNavigator` 仅 open / close / minimize / restore；`SpatialContainerUtils` 仅 `resizeCurrentWindowContainer(Context, Int, Int)`；`placement` 只在**打开时**相对锚点窗口生效，同 `id + tag` 再次调用只是提到前台 | `本机核实`（结构）+ 官方文档 |

补充一条排除性证据：模拟器上窗口装饰由系统 UI 进程承载 ——
`dumpsys window` 里 8 个 `com.picoxr.systemui` 窗口，本项目 App 只有 1 个。

**结论**：M3 的"可捏取的点"= 系统 chrome 的**标题栏 + 边缘把手** + 我们那排**功能按钮**
（按钮本身就是可捏落点）。不实现自绘圆点；也**不**做"槽位摆位 / 回正前"这类替代动作 ——
没有位姿 API，唯一能改位置的办法是关闭重开（走 `ON_DESTROY`，会清缓存，违反 M5 / M6）。

### 3.4 平面 ↔ 沉浸：一个播放器，**两套载体**（2026-12-06 晚修正）

| 投影 | 画在哪 | 网格 |
| --- | --- | --- |
| 平面 2D / 平面 SBS / 平面 TB | 系统显示屏窗口里的那块面板 | `MeshResource.createVideoPanel` |
| 180° 单眼 / 180° 左右立体 | **`MediaImmersiveStage`** | 半径 12 m **半球**（半经度 90°） |
| 360° 单眼 | **`MediaImmersiveStage`** | 半径 12 m **整球**（半经度 180°） |

**为什么不把球放进窗口**：`WindowContainer` 是矩形视口，球进去必被裁成一块平面切片 ——
这就是用户看到的"一直保持平直形态"。载体错，不是 UV 或材质错。

进出沉浸（平台同一时刻只允许一个 Stage，ADR-0004 C2）：

```
进：closeStage()  → openStage("MediaImmersiveStage", Mixed)   // 失败则重开 UniverseStage
出：closeStage()  → openStage(来源 Stage, Mixed)
```

- 执行者 `media/adapter/MediaStageTransition.kt` 是**进程级单写者**：切换协程必须活过
  `closeStage()` 造成的组合树销毁；`immersiveOpen` 是唯一真值。
- **从座舱返回时的资源交接（2026-12-21）**。关闭座舱前，将在用的银河带纹理标记为全局资源。原场景释放时只移交一份纹理、只读星表及窗面和窗框网格。新场景校验画质与资源有效性，再按窗号、类型及完整局部三角形匹配网格。命中的资源由新场景接管，未认领的网格在 15 秒后或场景释放时清理。已暂存窗框的舷窗在新场景建实体树时准备材质，材质仍由本扇窗独占。收到内存压力通知时清空待交接资源。交接失败仍可按原流程重建。地表来源保持原返回路径。
- 回舱仍重新采集房间参考、校验连续三次稳定结果、恢复船位并创建实体。仅在定位阶段且网格 ID 唯一时，跳过完全没有墙面、地板或天花板标签的网格几何复制。若当前场景已经采到有效网格，可直接首读，空结果按原间隔重试。正常建房间时仍读取所有网格。进程内复用已完整解析的星图数据和小贴图，回舱时分帧创建隐藏的星图实体。提前打开星图时会先完成剩余装配。具体测量方法见[回舱专项](../testing/v1.0.1-media-return/README.md)。
- **沉浸期间窗口最小化（2026-12-07 改）**：进沉浸时对
  `(MediaPanelSpec.WINDOW_ID, MediaPanelSpec.WINDOW_TAG)` 调 `minimizeWindowContainer`，
  窗口预览面与背景一起走掉；退出时用**同一对 (id, tag)** `restoreWindowContainer` 还回来
  （只给 id 会静默失败，见 [BUG-0299](../bugs/BUG-0299-media-exit-immersive-window-stays-minimized.md)）。
  旧做法只把预览面收回、背景转透明，系统标题栏与窗口底板仍浮在 360° 画面中央，
  玩家还得扭头回去找控制条 —— 这是 2026-12-07 用户明确要求改掉的部分。
- **控制条跟着人走（2026-12-07 新增）**：沉浸态没有系统 chrome，播放控制由
  `media/adapter/MediaImmersiveBarRig` 提供 —— 1.4 m 前方、下垂 0.35 m（约 14°）、
  0.92 m × 0.16 m，偏航只跟头的水平朝向（抬头 / 低头不翻面）。
  - 默认**不显示**：进沉浸先亮 2.5 s（"这里能点出控制条"的唯一可见入口），
    播放中 4 s 无交互自动收起（`MediaBarSpec.AUTO_HIDE_SECONDS`；窗口形态用 `WINDOW_AUTO_HIDE_SECONDS` = 3 s）。
  - **唤出方式只有一种意图**：手柄扳机点击 / 手部捏合。两者在消费侧合并成
    `barRig.update(triggerClicked=…)` 的同一个入口（样式、命中、空处收起只有一份实现）。
  - 点控制条按钮 = 执行动作并保活；点空处 = 收起。沉浸态的悬停（射线停在条上）与拖动轨道都会保活；
    窗口形态的控制条是 2D Compose，只能做到"按下按钮时保活"，**悬停 / 拖动保活未接入**。
  - 捏合取**上升沿**（`HandGestureTracker` 去抖后 `PINCH` 的 false→true），
    按住不放不会连点；剑指滑动与捏合互斥（同一次手势只给一个语义）。
- **一个片源只用一个解码器**。窗口预览面与球面各自通过 `VideoComponent` 绑定同一份跨场景纹理。
  由 `MediaPlaybackSession` 保管会话。切换投影时更换网格与材质，保持播放位置。

网格由纯函数 `media/PanoMesh.kt` 的 `buildPanoMesh(halfLongitudeDegrees, radiusM, …)` 生成
（顶点 2145 / 三角形 4096，JVM 可测），不走 Spatial Editor 导出的球网格 bundle。

### 3.5 隐藏 / 关闭（M5 / M6）落到哪一行

| 事件 | 处理 |
| --- | --- |
| `ON_PAUSE` | `pause()`；记录 `positionMs` |
| `ON_STOP`（隐藏） | **不释放**播放器；只停解码与音频 |
| `ON_RESUME`（再次打开） | `play()` 或按上次状态停在原位（不自动播，避免"打开就吵"） |
| `ON_DESTROY`（关闭） | 停止接收旧回调，解绑场景，释放播放器、Surface 和纹理，清空 `MediaSessionState` |
| 播放出错 | 保留窗口，画错误态（`AttachmentPanel`），关闭后才清 |

> 这条同时解决一个容易忽略的坑：**隐藏后如果还在播，声音会留在舱里**（且官方说
> 非焦点窗口会被降帧）。所以隐藏时一律 `pause()`，而不是"继续播、眼不见为净"。

### 3.6 与 Full Space 的关系（已实测闭合）

本项目主场景本身就是 `UniverseStage`（Mixed），「Full Stage / 宇宙 Stage 在场时
再开一个 `WindowContainer`」**能上屏**（Q-B 已验证）：系统显示屏与宇宙 Stage 同时存在，
窗口只占空间的一小块，Stage 仍是最底层。所以不需要退路（"Stage 内自建 3D 面板 + 自绘标题栏"）。

反过来，**沉浸全景必须是 Stage**：窗口是矩形视口，球进去会被裁（§3.4）。

---

## 4. 未决问题

1. ~~**「可捏取的点」具体指什么？**~~ **已定（2026-12-06）**：可捏取的落点由**系统窗口 chrome**
   提供（标题栏拖动 + 边缘/边角缩放），**不自绘抓手圆点**；屏下方只做功能按钮。
   依据见 §3.3.2 的三条证据。随之**作废**此前的 1a（圆点与 chrome 抢位姿）与 1b（圆点尺寸），
   因为不再有自绘圆点。
2. ~~**多媒体 App 的内容从哪来**~~ **已扩展（2026-12-07）**：除 assets 样例与直链外，
   平板 App 已升级为「多媒体浏览器」，本机视频 / SMB / WebDAV 走「流媒体播放」内置页，
   网页 `<video>` 走探测 + 接管，见 [`multimedia-browser.md`](multimedia-browser.md)。
3. **默认尺寸**：按视频分辨率算（16:9 → 1760×990 dp，与官方样例一致），
   竖屏素材要另定；是否允许非等比缩放（`resizerestriction`）待定。
4. ~~**沉浸播放用哪个 Stage**~~ **已定**：新开专用 `MediaImmersiveStage`
   （`MediaPanelSpec.IMMERSIVE_STAGE_ID`），进出走 `MediaStageTransition`
   （`closeStage → openStage`）；受 ADR-0004「两 Stage 不同时开」约束的代价是
   每次进出都会重开舱内 Stage（已实测可接受）。
5. **球心与玩家眼位的关系（新）**：球心固定在世界点 (0, 1.6, 0)（Stage 坐标）。
   玩家走出这个点后，边角会出现黑边。舱内玩家基本站定，暂不处理；真机上量一次再定要不要
   "球跟头走"（需要平台提供相机实体或每帧写 `position`）。
6. ~~**沉浸时的控制条位置（新）**~~ **已定（2026-12-07）**：不再扭头找窗口 ——
   窗口在沉浸时被最小化，控制条改由 `MediaImmersiveBarRig` 画在 1.4 m 前方、下垂 0.35 m，
   扳机点击 / 手势捏合唤出，点空处收起，播放中 4 s 无交互自动收起。见 §3.4。
7. **浮动控制条的按钮集（新）**：当前是 播放暂停 / 后退 10 s / 前进 10 s / 进度 / 音量三档 /
   投影 / 退出，**没有**字幕、倍速、亮度、画面比例。是否补，等真机一轮试用反馈。

---

## 5. 三个平台问号（全部已闭合）

| # | 问题 | 结论 | 档位 |
| --- | --- | --- | --- |
| **Q-A** | 旧版 `CypressMediaPlayer` 的第一帧和连续播放 | 1280×720 与 2048×1024 均有画面，旧记录仅用于历史对照 | `旧版模拟器已验证` |
| **Q-B** | Full Stage 在场时能否再开 `WindowContainer` | **能**。`UniverseStage` 打开状态下系统显示屏正常合成（本项目的日常形态） | `模拟器已验证` |
| **Q-C** | 180° / 360° 球面网格从哪来 | **程序化生成**。`MeshResource.createWithMeshModel` + 自建 `PanoMesh`（2145 顶点 / 4096 三角形），不依赖 Editor 导出 | `模拟器已验证` |

> **Q-D / Q-E 已于 2026-12-06 作废（已核实，不再是问号）**：
> - Q-D（`Augment` 可用吗）：**可用** —— `AugmentContentAlignment`（含 `TopCenter` 等 9 个成员）、
>   `AugmentsKt`、`AugmentProperties` 都在 `com.pico.spatial.ui.foundation` 里。但既然不做圆点，它不再需要。
> - Q-E（能否程序化设置窗口位姿）：**不能** —— `WindowContainerParamsUpdater` 只有 4 个 setter，
>   `SpatialNavigator` 只有 open / close / minimize / restore，`SpatialContainerUtils` 只有按像素 resize；
>   `placement` 只在打开时相对锚点生效。这条正是"不自绘圆点"的决定性依据（见 §3.3.2）。

> 纪律：Q-A / Q-B / Q-C 属「平台能不能」，按 `research-before-decide.mdc` **实测前不写产品代码**，
> 也不许在文档里写成"已支持"。本轮已全部实测。

---

## 6. 实施步骤与状态

| 步 | 内容 | 状态 |
| --- | --- | --- |
| S0 | `MediaProjection` / `MediaPanelSpec` 纯函数 + JVM 单测（投影 → 眼别与 UV、面板 dp → 米、尺寸夹取） | **已完成** |
| S1 | Q-B 探针：Full Stage 在场时开一个空 `WindowContainer` | **已完成** |
| S2 | Q-A 探针：空窗口里放一块视频面板，播 assets 样例 | **已完成** |
| S3 | 控制条（播放 / 进度 / 音量 / 投影 / 沉浸 / 隐藏 / 关闭）+ 生命周期语义 | **已完成** |
| S4 | Q-C：球 / 半球网格 + 沉浸 Stage | **已完成**（180° 半球 / 360° 整球，进出沉浸复测无 ERROR） |
| S5 | 平板入口（M1）接线 + 摆放 | **已完成** |
| S6 | SBS / TB 3D 与 `DisplayMode` 切换 | **已完成**（平面 SBS / TB；180° SBS 已验；**360° 立体与 TB 全景未做**） |

> 原 **S3b（自绘抓手圆点）已作废**：核实的结论是「系统 chrome 已提供拖动/缩放」且「没有窗口位姿 API」，
> 所以不实现，也不再需要探针（见 §3.3.2）。

---

## 7. 与既有文档的关系


| 内容 | 位置 |
| --- | --- |
| 平台窗口 / 视频事实（含 API 签名与生命周期表） | [KB 07](../knowledge-base/pico-spatial-runtime/07-window-and-video.md) |
| 早先的"浏览器 + 3D/全景视频"调研（**Q1 作废**，其余仍有效） | [in-app-vr-browser-research.md](in-app-vr-browser-research.md) |
| 名词口径 | [glossary.md](../glossary.md) §6.4 |
| 本次需求与变更留痕（初版） | [changes/2026-12-06-media-player-app.md](../changes/2026-12-06-media-player-app.md) |
| 全景不再平直（现行口径） | [changes/2026-12-06-media-panoramic-immersive.md](../changes/2026-12-06-media-panoramic-immersive.md) |
| 平板现有 App 的结构（新增入口在哪加一行） | `tablet/TabletShell.kt`、[design/cockpit-systems.md](cockpit-systems.md) |
| 双路径与降级（若 Q-A 不通） | [`.cursor/rules/gpu-dual-path.mdc`](../../.cursor/rules/gpu-dual-path.mdc) |

---

## 8. 当前验收状态与模拟器取证

| 形态 | 判据 | 档位 |
| --- | --- | --- |
| 平面 2D / 平面 SBS / 平面 TB | 窗口里那块面板出画；`onVideoSizeChanged` 与面板比例一致 | `模拟器已验证` |
| 180° 半球（单眼 / SBS） | 日志 `已建球面 … 半经度=90.0° 投影=半球 180`；截图有画面 | `模拟器已验证` |
| 360° 整球 | 日志 `已建球面 … 半经度=180.0° 投影=全球 360`；截图有画面且可见区无黑场 | `模拟器已验证` |
| 进出沉浸 | `进入沉浸 → 已打开 MediaImmersiveStage` / `退出沉浸 → 已打开 UniverseStage`；不出现 `phase=ERROR 全景网格为空` | `模拟器已验证` |
| 真机、人眼立体、接缝、球心偏移 | — | `未验证` |

截图（2064×2208，`adb shell screencap -p` → `pull`）：`.tmp-shots/verify_flat.png`、
`.tmp-shots/verify_180.png`、`.tmp-shots/verify_360.png`。三张都只有上下各约 60% 黑的信箱带，
中段与左右两侧无黑场 —— 说明球面/半球已经把可见区铺满。

调试试用（`tools/debug/send-command.ps1`）：

```
media status                       // 相位 / 源 / 投影 / 是否沉浸 / 进度 / 分辨率 / 控制条显隐
media projection <2d|sbs|tb|p180|p180sbs|p360>   // 换投影（会自动切合适的片源）
media play | pause | toggle | seek <0..1> | volume <0..100>
media hide | show | close | open
media click                        // 注入一次扳机点击（沉浸态：唤出 / 收起浮动控制条）
media pinch                        // 注入捏合（再发一次 = 松开）；走产品同一条判定链
media source <url>                 // 绕过网页直接播，模拟器验播放器时用
media immersive on|off             // 进 / 出沉浸（进会最小化窗口，出按 tag 还回）
```
