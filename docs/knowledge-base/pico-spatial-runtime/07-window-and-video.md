# 窗口交互（拖动 / 缩放 / 隐藏 / 关闭）与视频播放（2D / 3D / 180° / 360°）

- 建立时间：**2026-12-06**
- 语料来源：`docs/pico-cli-corpus/pico-sdk/6.1/agent-vault/spatial/documentation/` 下的
  `spatial-design_foundation_window.md`、`spatial-design_foundation_component_action-&-menu_augment.md`、
  `spatial-ui_spatial-window-related_augment.md`、
  `spatial-sdk_spatial-container_manage-windowcontainers_*.md`、
  `spatial-sdk_video_*.md`（overview / projection-mode / use-videomaterial / use-videoplayercomponent /
  sample-play-spatial-video-in-an-app / video-faqs）
- 档位：除标 **`本机核实`**（解包本项目 BOM `6.2.8` 的 AAR 类表与签名）之外，
  本文一律为 **`官方文档（未实测）`**。**在模拟器 / 真机上跑通之前不算已验证。**

> 分工：本文讲「窗口与视频这套能力**设计成什么样、接口叫什么**」；
> 「本机模拟器到底能不能播、能播多大规格」仍归 [`../pico-emulator/`](../pico-emulator/)，
> 手势归 [`06-interaction-and-gestures.md`](06-interaction-and-gestures.md)。

---

## 1. 事实：Planar 窗口的尺寸、距离与缩放

| 项 | 值 | 出处 |
| --- | --- | --- |
| 默认尺寸 | **1280 × 720 × 640 dp**（Planar 的深度**固定 640 dp**，不可改） | `spatial-design_foundation_window.md` |
| 允许尺寸 | 不小于 **320 × 180**、不大于 **2700 × 1800** | 同上 |
| 默认距离 | 落在佩戴者正前方 **1.75 m**；用户可以自己调远近 | 同上 |
| 圆角 | 固定 **32 dp** | 同上 |
| 缩放模式 · 动态（`worldscaletype=1`） | 走远时系统**自动放大**、走近自动缩小 ⇒ 视角内的视觉大小基本不变 | 同上 + `declare-a-windowcontainer.md` |
| 缩放模式 · 固定（`worldscaletype=2`） | 实际尺寸固定，走近变大、走远变小（像真实的物体） | 同上 |
| 缩放缓动 | `resizerestriction`：`0` 自由缩放（**可非等比**）、`1` 等比缩放 | `declare-a-windowcontainer.md` |
| 尺寸约束来源 | `resizetype` `1` = 只约束最小；`2` = 同时约束最大与最小（取 `Modifier.windowConstraints` 的 min/max） | 同上 |

**对本项目的含义**：视频屏要「看起来像挂在舱里的一块屏」就选 **固定缩放**（用米做尺寸、不随距离放大）；
要「像系统面板」就选动态缩放。两者不是代码分支，而是容器的一个属性。

### 2.1 事实：系统 chrome 提供「拖动 / 缩放」，但不提供「抓手点」组件

分三件事说清楚，别混：

| 问题 | 答案 | 证据 |
| --- | --- | --- |
| 拖动入口 | **系统给**：抓**标题栏**拖整窗；`captionbar` 控制常显 / 3 s 自动隐藏 | 官方 `spatial-design_foundation_window.md`、`declare-a-windowcontainer.md` |
| 缩放入口 | **系统给**：抓**窗口边缘 / 边角**；`resizetype`（`1` 只约束最小 / `2` 约束最大最小）+ `resizerestriction`（`0` 自由 / `1` 等比） | 同上 |
| 「抓手点 / 一排小圆点」组件 | **没有**：`design-6.2.8.aar`（701 类）只有 `TitleBar` / `Toolbar` / `TabBar` / `Subwindow` / `Snackbar`；`ui-foundation-6.2.8`、`platform-6.2.8` 也没有 handle / dots 类 | `本机核实`（2026-12-06 解包按类名检索） |
| 装饰由谁画 | **系统 UI 进程**：模拟器 `dumpsys window windows` 共 10 个窗口，其中 8 个属 `com.picoxr.systemui`，本项目 `com.spacetraveler` 只占 1 个 | `模拟器已验证`（2026-12-06，归属层面） |
| 应用能否程序化改窗口位姿（位置 / 深度） | **不能**：`WindowContainerParamsUpdater` 只有 `setCaptionBarType` / `setResizeRestriction` / `setVolumeBasePanelType` / `toggleMaterialBackground`；`SpatialNavigator` 只有 open / close / minimize / restore；`SpatialContainerUtils` 只有 `resizeCurrentWindowContainer(Context, Int, Int)`（像素尺寸）；`placement` 只在**打开时**相对锚点窗口生效，同 `id + tag` 再次调用只是提到前台 | `本机核实`（结构）+ 官方文档 |

**推论（对本项目）**：自绘「屏幕下方一排抓手圆点」既没有组件、也没有 API 支撑 ——
即使画出来，捏它也无法移动窗口。要「像系统 App 一样拖动 / 缩放」，正确做法是**用系统 chrome**，
不要复刻。若确实需要"应用主动摆位"，唯一路径是**关闭再打开**并给新的 `placement`，
但那会走 `ON_DESTROY`（清缓存），与「隐藏续播」语义冲突，不能当日常操作。

---

## 2. 事实：拖动、最小化、关闭 —— 都是**系统标题栏**给的

Planar / Volumetric 窗口自带系统 chrome（标题栏 + 缩放把手），拖动与缩放**不需要应用自己实现**：

| 用户动作 | 系统行为 | 应用收到 |
| --- | --- | --- |
| 抓住标题栏拖 | 整窗在地面坐标系里平移；`worldscaletype` 决定视觉大小是否变 | — |
| 抓边角缩放 | 按 `resizetype` / `resizerestriction` 夹取；内容跟着重排 | `windowConstraints` 的尺寸变化（Compose 尺寸变化） |
| 点**最小化**（隐藏） | 窗口进后台，**不销毁** | `ON_PAUSE → ON_STOP`；再打开 `ON_START → ON_RESUME` |
| 点**关闭** | 窗口销毁 | `ON_PAUSE → ON_STOP → ON_DESTROY`；下次打开是 `ON_CREATE` |

`captionbar` 属性：`0` 常显、`1` 3 秒后自动隐藏（指针移开即倒计时）。
`materialbackground` 属性：磨砂玻璃底板开关（视频场景官方建议关掉）。

**这条是「隐藏保留缓存 / 关闭清缓存」可以直接落到平台生命周期上**：
`ON_STOP` 里**不要**释放播放器，`ON_DESTROY` 里才释放。
比自己在应用里维护「缓存」状态机更可靠，也不会出现"隐藏了但播放没停"。

---

## 3. 事实：`openWindowContainer` 的 `tag` 决定「复用同一个窗口」还是「每次新建」

| 调用 | 行为 |
| --- | --- |
| `openWindowContainer(id, tag = null)` | 每次都是**新**窗口（内容状态全新） |
| `openWindowContainer(id, tag = "x")` | 同 `id` + 非空 `tag` ⇒ **复用**：第一次之后每次调用只是把原窗口提到前台，Compose 状态与播放器都在 |

关闭：`closeWindowContainer()` 关当前、`closeWindowContainer(id)` 关同名全部、
`closeWindowContainer(id, tag)` 关指定那个。
`SpatialNavigator` 的**无参**重载作用于"调用方所在的容器"（Stage 里调它收不到默认窗口，
见 [`../pico-emulator/06-api-surface.md`](../pico-emulator/06-api-surface.md) §2.2 的实测记录）。

**对本项目的含义**：「隐藏后再次打开能续播」= `tag` 非空 + 播放器持有在比窗口更长的作用域里；
「关闭后重开是干净的」= `tag` 空（或关掉后重新 `ON_CREATE`）。

---

## 4. 事实：视频播放有**两条**路径，推荐平台自带播放器

| | `VideoPlayerComponent`（推荐） | `VideoComponent` |
| --- | --- | --- |
| 构造 | `(player: CypressMediaPlayer, mesh, videoMaterial)` | `(mesh, videoMaterial)` |
| 播放器 | **SDK 自带 `CypressMediaPlayer`** | 任意第三方（`MediaPlayer` / ExoPlayer） |
| Surface 绑定 | SDK 内部自动 | 手工：`SurfaceRenderTexture` → `videoMaterial.bindSurfaceRenderTexture(srt)` → `srt.acquireSurface()` → `player.setSurface(...)` |
| 适用 | 标准 / SBS / TB / 立体 等 SDK 已覆盖的形态 | 已有播放器、要 DRM、要自定义解码缓冲 |

`CypressMediaPlayer` 的能力（`官方文档`）：`setDataSource(String | AssetFileDescriptor)`、
`prepareAsync()` / `prepare()`、`play/pause/resume/stop`、`seekTo(Long)`、`getCurrentPosition()`、
`getDuration()`、`setVolume(Float)`、`setLoop(Boolean)`、`setPlaybackSpeed(Float)`、
`getVideoWidth()/getVideoHeight()`、`reset()`（切源前必须）、`close()`、`registerCypressMediaPlayerCallback(...)`。
**编码**：h264 / h265 / av1 / vp9 / vp8 / h263 / mpeg4；**容器**：mp4/mov/mkv/webm/ts/flv/avi/…
`setDataSource` 可以直接吃 **HTTPS URL**（要 `INTERNET` 权限），也可以吃 `assets` 的 `AssetFileDescriptor`。

### 4.1 平面 / 3D / 全景在 API 上怎么表达

| 形态 | 做法 |
| --- | --- |
| 平面 2D | `MeshResource.createVideoPanel(w, h, cornerRadius)` + `VideoMaterial(OPAQUE, MONO, BACK)` |
| 平面 3D（SBS / TB） | 同一个平面网格，`VideoDimensionMode.SIDE_BY_SIDE` 或 `TOP_AND_DOWN`；`DisplayMode.MONO/STEREO` 切换「当 2D 看 / 当 3D 看」 |
| 180° / 360° | **球 / 半球网格** + `VideoMaterial`，`MaterialCullingMode.FRONT`（剔正面、看内壁）；双目用 SBS / TB，或多视图 `MULTIPLE_VIEW`（MV-HEVC） |

`VideoDimensionMode`：`MONO`（默认，两眼同图）/ `TOP_AND_DOWN`（上半左眼、下半右眼）/
`SIDE_BY_SIDE`（左半左眼、右半右眼）/ `MULTIPLE_VIEW`（双缓冲独立、画质最高、显存与带宽翻倍）。
`VideoMaterial` 的混合模式**只支持 `OPAQUE` 与 `TRANSPARENT`**（不支持 ADD / MASKED）。

投影（**文件本身**怎么存）与显示（**怎么摊到几何上**）是两件事：
存储侧常见 `透视 / ERP（等距柱面 2:1）/ CMP（立方体面）/ EAC`，
官方推荐普通内容用透视、360° 用 **ERP**（兼容性最好，极区拉伸明显）。

### 4.2 官方样例的交互形态（可直接照抄的结构）

`sample-play-spatial-video-in-an-app`（SBS 4K，官方说明**模拟器用 4K、真机 8K**）：

- **`DefaultWindowContainer` = 平面播放面板 + 控制条**；**`Stage` = 沉浸球**。
- 同一个 `CypressMediaPlayer` **同时喂给**两个实体（`videoPanel` / `videoSphere`），靠 `enabled` 切换，
  进入 / 退出沉浸 = `openStage(...) + toggleFullSpace(true)` / `closeStage()`。
- 控制条用 Spatial UI 的 **`Toolbar`**（自动浮在窗口**下方**、不占内部布局、符合设计规范），
  里面放播放 / 暂停 / 进度 `Slider`（拖动中只改 UI，`onValueChangeFinished` 才 `seekTo`）/ 音量 / 沉浸切换。
- 第一帧没出来之前，进度条与沉浸按钮**禁用**（`hasFirstFrameRendered`）；
  加载 / 失败用 `AttachmentPanel` 盖在视频面板上。
- 尺寸三处必须同源（否则视频只占一部分 / 被裁）：窗口 `defaultSize`（dp）、
  `SpatialView` 的 `Modifier.fillMaxSize()`、网格的**米**尺寸（`PhysicalLengthConverter.dpToLength`）。
  窗口可缩放时用 `BoxWithConstraints` 的 `maxWidth/maxHeight` 现算，并用 **`setMesh(newMesh)`**
  只换网格、保住 `VideoMaterial` 与 Surface 绑定（重建组件会更贵、且可能闪）。

### 4.3 2D 控件压在 3D 视频上会被遮住 ⇒ `SortAsUIElementComponent`

3D 实体按世界深度排序、2D Compose 按绘制顺序排序，两套系统不对齐 ⇒ 叠在视频上的按钮
可能"看不见 / 点不到"。官方解法：给视频实体挂 `SortAsUIElementComponent(distanceBias = -0.1f)`
把 3D 拉进与 2D 同一套排序（负值 = 在 UI 后面）。
**更省事的做法是官方推荐的那个**：控制条放 `Toolbar` / `Augment`（在窗口外），
从根上没有遮挡问题。

### 4.4 `Augment` 的位置规范（决定「按钮放哪」）

- 与所属窗口边缘距离 **≤ 32 dp**；放窗口正前方时**纵深 16 dp**。
- 水平 Augment 宽度不超过窗口宽、垂直 Augment 高度不超过窗口高。
- **主操作放窗口下方**、辅助/导航放左侧或顶部、次要信息放右侧。
- 「用户沉浸看视频 / 图片时，Augment **可以适当隐藏**」。

### 4.5 `Augment` 的 API 表面（窗口外容器，`官方文档（未实测）`）

出处：`spatial-ui_spatial-window-related_augment.md`。Augment 是**定义在主窗口之外**的容器，
用来实现贴着窗口的弹出效果；内容是 Compose，因此能看到外部锚点、但不占窗口内部布局。

| 参数 | 含义 |
| --- | --- |
| `anchor` | **相对窗口容器左上角的归一化点**：`(0,0,0)` = 左上角、z=0；`(1,1,1)` = 右下角、z=1。所以 `y = 1` 就是窗口下沿 |
| `alignment` | Augment **自身**的归一化对齐点，与 `anchor` 对齐（示例只出现 `AugmentContentAlignment.Center`，枚举成员未列全） |
| `offset` | `anchor` 与 `alignment` 生效之后的绝对偏移 |
| `rotation3D` | 相对自身的三维旋转（`Rotation3D(degree, axis = RotationAxis3D.X)`） |
| `followViewpoints` | 跟随哪些视点，默认 `ViewPoint.All` |
| `content` | Compose 内容（`Column` / `Box` / 按钮等） |

**对本项目的含义**：Augment 是"窗口之外**由应用自己画**的控件"的合法容器（自动面向用户、
不占窗口内部布局）。但**它不能改变窗口位姿** —— 项目里曾计划用它放"窗口下沿一排抓手圆点"，
核实后取消（见 §2.1）：把把手画在 Augment 里，捏它也没有 API 去移动窗口。
`anchor = (0.5, 1, 0)` 是下沿中点的写法，留给将来确有需要时的窗口外控件。
**`本机核实`（2026-12-06）**：`AugmentContentAlignment`（含 `TopCenter` / `BottomCenter` 等 9 个内置对齐点）、
`AugmentsKt`、`AugmentProperties`、`AugmentDefaults` 都在 **`com.pico.spatial.ui.foundation`** 模块
（解包 `ui-foundation-6.2.8.aar` 按类名检索；**不在** `design` 模块，`design` 里没有 `Augment` 类）。

---

## 5. `本机核实`：这些 API 在本项目 BOM `6.2.8` 里都在

解包 `core-6.2.8.aar` / `design-6.2.8.aar` / `platform-6.2.8.aar` 的 `classes.jar`（2026-12-06）：

| 类 | 所在模块 | 关键签名 |
| --- | --- | --- |
| `com.pico.spatial.core.ecs.video.CypressMediaPlayer` | core | `setDataSource(String)` / `setDataSource(AssetFileDescriptor)` / `prepareAsync()` / `seekTo(long)` / `getDuration()` |
| `com.pico.spatial.core.ecs.VideoPlayerComponent` | core | `VideoPlayerComponent(CypressMediaPlayer, MeshResource, VideoMaterial)`、`setMesh(...)` |
| `com.pico.spatial.core.ecs.VideoComponent` | core | `VideoComponent(MeshResource, VideoMaterial)` |
| `com.pico.spatial.core.ecs.resource.VideoMaterial` | core | `(BlendingMode, VideoDimensionMode, MaterialCullingMode, Color4)` |
| `com.pico.spatial.core.ecs.video.VideoDimensionMode` | core | `MONO / TOP_AND_DOWN / SIDE_BY_SIDE / MULTIPLE_VIEW` |
| `com.pico.spatial.core.ecs.video.DisplayMode` | core | `NONE / MONO / STEREO` |
| `MeshResource.createVideoPanel(float, float, float)` | core | 宽 / 高（**米**）/ 圆角 |
| `com.pico.spatial.core.ecs.SortAsUIElementComponent` | core | `distanceBias` |
| `com.pico.spatial.core.ecs.resource.SurfaceRenderTexture` | core | 第三方播放器路径用 |
| `com.pico.spatial.ui.design.windows.ToolbarKt.Toolbar(...)` | design | Compose `RowScope` 内容 |
| `com.pico.spatial.ui.platform.resize.SpatialContainerUtils.resizeCurrentWindowContainer(Context, Int, Int)` | platform | 运行时改窗口像素尺寸 |
| `WindowContainerParamsUpdater.toggleMaterialBackground(Boolean)` | platform | 运行时开关磨砂底板 |
| `com.pico.spatial.ui.foundation.AugmentContentAlignment` | **ui.foundation** | 9 个内置对齐点（`TopCenter` / `Center` / `BottomRight` …）+ 归一化 `x,y`；`AugmentsKt` / `AugmentProperties` / `AugmentDefaults` 同模块 |
| `WindowContainerParamsUpdater` 全部成员 | platform | 仅 `setCaptionBarType` / `setResizeRestriction` / `setVolumeBasePanelType` / `toggleMaterialBackground` —— **没有**位置 / 深度 / 姿态 setter |
| `com.pico.spatial.ui.platform.resize.SpatialContainerUtils` 全部成员 | platform | 仅 `resizeCurrentWindowContainer(Context, Int, Int)`（像素宽高） |
| `ExpandableView` / `ExpandableViewState` | platform | "主内容 + 可展开面板"并让容器跟着变尺寸 |

> 「类存在」只等于**接口面够用**。能不能在模拟器里解出第一帧、帧率多少、
> 4K/8K 是否硬解，全部是 `未验证`。

---

## 6. 未核实（不要写成结论）

| 项 | 现状 |
| --- | --- |
| 模拟器里 `CypressMediaPlayer` 能否解出画面（官方样例声称模拟器用 4K） | `未验证` —— 这是下一个要做的探针 |
| 4K / 8K 全景在真机上是否硬解、帧率与发热 | `未验证` |
| **Full Stage 里能否再开一个 WindowContainer**（本项目主场景是 Full 空间 Stage） | `未验证` —— 官方只给了"默认容器 + Stage"的样例 |
| 非焦点窗口被系统降帧（`03-performance-budget.md`）对"隐藏后继续播放"的影响 | `未验证`（隐藏后若还在播，可能被限流） |
| 手部捏合/直接触控落在 WindowContainer 的 2D UI 上的实际手感 | `未验证`（`InteractionKind` 层面只有 `Poke / GazePinch` 两说） |
| 空间音频 / 多声道 | **已有确切通道（2026-12-08）**：`SpatialAudioTrackExtension` + `SpatialAudioMode.OBJECT` 可把任意 `AudioTrack` 绑到 `Entity` 做 3D 定位，见 [`pico-emulator/06-api-surface.md`](../pico-emulator/06-api-surface.md) §6.3。**模拟器能否听出方位仍 `未验证`** |

---

## 7. 对本项目（SpaceTraveler）的结论

1. **过去那条"视频必须先解决 Q1（帧→`TextureResource`）"的结论作废**：
   平台自带 `CypressMediaPlayer` + `VideoPlayerComponent`，不需要把帧变成位图再上传。
   原判断只对"用 Media3 当播放器"这一条路成立。
2. **播放器 UI 不要自己发明**：控制条用 `Toolbar`（窗口下方），第一帧前禁用，
   加载/失败用 `AttachmentPanel`；这与官方样例、设计规范一致，也天然躲开 3D/2D 遮挡。
3. **「隐藏 / 关闭」不要自造状态**：直接映射系统标题栏的最小化 / 关闭 + 平台生命周期
   （`ON_STOP` 不释放、`ON_DESTROY` 才释放）+ `openWindowContainer(tag)` 的复用语义。
4. **尺寸三处同源**：窗口 dp、`SpatialView.fillMaxSize()`、网格米尺寸走 `PhysicalLengthConverter`，
   缩放时只 `setMesh`。这条不遵守就会出现"视频只占窗口一角"。
5. **平面 / 沉浸是同一个播放器的两个载体**：平面（`createVideoPanel`）与全景（球网格 + `FRONT` 剔除）
   共用 `CypressMediaPlayer`，用一个 `enabled` 切换，不要建两个播放器（进度会不同步）。
6. **拖动 / 缩放不要复刻**：系统 chrome 已经提供（标题栏 + 窗口边缘），而应用侧**没有**窗口位姿 API，
   自绘把手不可能真正移动窗口。屏幕下方只挂功能按钮（`Toolbar`）。

---

## 8. 网页端 3D 视频（WebXR Layers）与它的原生等价物

问题来源（2026-12-06 开发人员）：「PICO 官方播放器可以在 web 端直接嵌入 3D 视频播放，这是如何实现的？
我们能否复现？」

### 8.1 事实：官方浏览器用的是 WebXR Layers 的 `createEquirectLayer`

```js
const binding = new XRMediaBinding(xrSession);
const layer = binding.createEquirectLayer(videoElement, {
  space: refSpace,
  centralHorizontalAngle: Math.PI,   // 180° 用 π；360° 用 2π（默认）
  layout: "stereo-left-right",       // 或 "stereo-top-bottom" / "mono"
});
xrSession.updateRenderState({ layers: [layer] });
```

- `centralHorizontalAngle` 就是球面张角（弧度）：**π = 半球（180°）**，**2π = 整球（360°）**。
- `layout` 决定逐眼拆分：`mono` / `stereo-left-right` / `stereo-top-bottom`。
- **视频帧不经过 JS**：解码器输出直接交给 XR 合成器，合成器做球面投影与逐眼拆分。
  规范（`immersive-web/layers` explainer）给的理由是「逐帧拷进 WebGL 纹理要引入额外拷贝、
  卡顿、音画不同步、且**无法播放加密媒体**」。这就是它能播 8K、能播 DRM 的原因。
- 前置：必须先进 `immersive-vr` 会话（需要 XR 宿主 / OpenXR），且浏览器要支持 WebXR Layers。

档位：**`官方文档（未实测）`**。PICO 官方 Web 文档（`developer-cn.picoxr.com/document/web/webxr/`）
写明 PICO OS 6 的 Chromium Web Runtime 实现了 WebXR Device API、Gamepads、Hand Input、
**WebXR Layers API**、AR/Passthrough、Plane Detection、Hit Test、Anchors。

浏览器支持面（`caniuse`，2026-12）：Chrome 147+ / Edge 147+ / Opera 131+ / Chrome Android 158+
支持 WebXR Layers；**Firefox 2–164 全部不支持**。

### 8.2 事实：任何"可嵌入"的引擎都做不了网页内 WebXR

| 引擎 | 能不能 | 证据 |
| --- | --- | --- |
| PICO 自家浏览器 | ✅ | 它是完整 XR App，自己持有 OpenXR 会话（见 §8.1） |
| **Mozilla 官方 Maven 版 GeckoView** | ❌ | Wolvic README：「prebuilt GeckoView ... **where WebXR won't work**」；WebXR 需要 Igalia 补丁从源码编 GeckoView |
| Firefox / GeckoView 的路线图 | ❌ | Mozilla Bug 1795325 关闭时原文：「We may develop WebXR at some point, but **currently it is not on a roadmap**」 |
| Android 系统 WebView | ❌ | 不是 XR 宿主，拿不到 `immersive-vr` 会话 |
| 本项目（Spatial SDK App） | ❌ | 我们是 `Stage` / `WindowContainer`，渲染进自建 `Surface`；WebXR 要运行时把 XR 显示交给"浏览器"这个主体 |

**结论**：网页里自带「Enter VR」按钮的站点，在内嵌浏览器里点不出沉浸模式。
这不是缺陷，是"可嵌入引擎都不是 XR 宿主"这一平台边界。

### 8.3 事实：平台的原生 API 与 WebXR Layers 是同一套架构

| WebXR Layers | 本项目原生等价物（BOM 6.2.8） |
| --- | --- |
| `centralHorizontalAngle: π` | `buildPanoMesh(90°, 12 m)`（半球） |
| `centralHorizontalAngle: 2π` | `buildPanoMesh(180°)`（整球） |
| `layout: stereo-left-right` | `VideoDimensionMode.SIDE_BY_SIDE` |
| `layout: stereo-top-bottom` | `VideoDimensionMode.TOP_AND_DOWN` |
| `layout: mono` | `VideoDimensionMode.MONO` |
| 解码器 → 合成器直连，无 JS 拷贝 | `CypressMediaPlayer` → `VideoMaterial`（走 `Surface`，无位图上传） |
| 合成器做逐眼拆分 | 平台按 `VideoDimensionMode` 逐眼取半幅 |

### 8.4 影响（本项目）

1. **不要试图在网页里做 3D 投影**。网页的职责只有两件：把页面画出来、把视频源地址交出来。
   投影一律交给原生 `CypressMediaPlayer` + 球/半球网格 —— 这是本平台的上位实现，不是退路。
2. 内嵌浏览器的能力边界必须写进 UI 与文档：站点自带 WebXR 沉浸入口时给出明确提示，
   否则「点了没反应」会被报成缺陷。
3. 不可接管的两类源：`blob:`（MSE 拼出来的）与 DRM。判据是 `MediaElement.getMetadata().currentSource`
   能否给出 `http(s)` 直链。
4. 若将来真要"网页内 WebXR"，唯一路径是从源码编译带 Igalia 补丁的 GeckoView，
   且运行主体必须是 XR App，**代价以月计**，不作为本项目选项。

档位：8.1 / 8.2 为**官方文档 + 代码仓库核实**（未在模拟器实测 WebXR，本机也没有 XR 浏览器可测）；
8.3 为**本机核实**（类与签名齐在 BOM 6.2.8）+ 本项目**模拟器已验证**（180° / 360° 已跑通）。

---

## 9. GeckoView 在本项目里到底能用哪些（136 版 `javap` 实测）

不是"文档写着有就有"。以下全部来自对下载到本机的 `geckoview-omni-136.0.20250310180126.aar`
里 `classes.jar` 的 `javap` 反查（2026-12-06）。

### 9.1 版本天花板由本项目工具链决定

| 版本 | 传递依赖 | 结论 |
| --- | --- | --- |
| 161 | `androidx.core 1.19.1`、`lifecycle 2.11.0`、`media3 1.11.1` | ❌ 要求 `compileSdk 37` + `AGP 9.1.0`；本机 AGP 8.8.2 / compileSdk 35 ⇒ `checkDebugAarMetadata` 报 **15 条**错误 |
| 136 | `core 1.15.0`、`lifecycle 2.8.7`、`geckoview-exoplayer2` | ✅ 通过 `checkDebugAarMetadata`（实测） |
| 132 | `core 1.13.1`、`lifecycle 2.8.6` | ✅ 更保守的退路 |

`geckoview-omni` AAR 约 **281 MB**，带 `arm64-v8a` / `armeabi-v7a` / `x86` / `x86_64` 四套 `.so`
（`libxul.so` 等 13 个），所以 debug 加 `abiFilters += "x86_64"` 可以在模拟器跑。

**升级这个版本之前先跑 `./gradlew :app:checkDebugAarMetadata`**，否则失败点在 3 分钟构建的末端。

### 9.2 三个与预期不同的 API 事实

| 预期 | 实测 | 影响 |
| --- | --- | --- |
| `session.getDisplay()` 拿渲染目标 | **包内可见**，外部调不到 | 公开入口是 `acquireDisplay()` / `releaseDisplay(display)` |
| `MediaDelegate.onMediaAdd(session, element)` 告诉我们网页视频地址 | **136 里不存在**：`MediaDelegate` 只剩 `onRecordingStatusChanged`；`MediaElement` 整个类都没了 | 官方那套"引擎主动上报视频源"的路走不通 |
| `MediaSession.Metadata` 能读源地址 | 只有 `title` / `artist` / `album` / `artwork` | 只能判断"有媒体在播"，拿不到 URL |
| — | `ElementMetadata`（**含 `source`**）只在 `MediaSession.Delegate.onFullscreen(...)` 里给 | 网页视频进全屏是一个高精度但稀疏的信号 |

### 9.3 因此"网页里插按钮 + 拿视频地址"只剩一条路：内置 WebExtension

| 需要 | 可用的 API（136，已核实） |
| --- | --- |
| 把网页渲染到我们自己的 `Surface` | `GeckoSession.acquireDisplay()` → `GeckoDisplay.surfaceChanged(SurfaceInfo.Builder(surface).size(w, h).build())` |
| 在页面里跑 JS（扫描 `<video>`、贴浮层按钮） | 内置扩展：`WebExtensionController.ensureBuiltIn(uri, id)` |
| 页面 → 原生 通信 | `WebExtension.setMessageDelegate(delegate, "browser")` + 内容脚本 `browser.runtime.sendNativeMessage(...)` |
| 原生 → 页面 | 同一个 message 通道（`Port` / 扩展侧监听） |

**推论**：网页视频的发现与按钮必须由**我们自己打包的扩展**提供，不能指望引擎回调。
`onFullscreen` 只能作为补漏信号（例如站点禁用了我们的浮层时）。

档位：`本机核实`（jar 反查 + AAR 元数据实测），未在模拟器跑通页面渲染与扩展通信。


