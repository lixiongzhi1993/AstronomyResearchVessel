# 交接：代码备份到 E 盘 + 平板多媒体 App / 系统显示屏需求落档（2026-12-06 夜）

- 时间：2026-12-06 20:52–21:0x（UTC+8）
- 触发：负责人告知**真机当前被占用**；要求备份代码到本机磁盘、整理项目、交接会话，
  下一轮在模拟器里做「浏览器 + 播放器」
- 本轮性质：**只有文档与备份，没有代码改动**（编译 / 单测 / 索引均未跑，因为没有源码变化）

---

## 1. 变更内容

### 1.1 代码备份（本机 E 盘）

| 项 | 值 |
| --- | --- |
| 目标目录 | `E:\backup\SpaceTraveler-2026-12-06_2052` |
| 内容 | 27 708 文件 / **10.17 GB**，**含 `.git`**（完整历史与分支状态可恢复） |
| 分支 / HEAD | `feature/tiered-rendering` / `eea314412965e37c573d8578c42b1ecd55b7f60f` |
| 方式 | `robocopy /E /MT:8 /XJ /R:1 /W:1`（同盘复制），之后两次增量刷新补入本轮新写的文档 |
| 排除 | 目录：`build`、`build-artifacts`、`.gradle`、`.tmp*`、`tmp`、`tmp-shots`、`.idea`、`.kotlin`、**`docs\emulator`（35.6 GB AVD 运行时）**；文件：根目录 `.tmp*` / `tmp*`（草稿脚本 + **1.6 GB logcat 抓包 `.tmp-pinch2.log`**）、`docs\files.zip` |
| 附带说明 | 目录里 `BACKUP-INFO.txt` 写了来源、分支、HEAD、文件数与恢复方式 |
| 恢复方式 | 把该目录内容拷回任意路径即可；`.git` 在，`git status` / `git log` 直接可用 |

> 没备份的东西：模拟器运行时与 AVD（`docs/emulator/`，35.6 GB，可重装）、
> Gradle 缓存、构建产物、根目录草稿脚本与 1.6 GB 的 logcat 抓包（`.tmp-pinch2.log`）、`docs/files.zip`。
> **这些都不是"代码"**。备份后用 `robocopy /L` 做过一次比对：源码侧 0 个文件待复制，
> 唯一"多余项"是手写的 `BACKUP-INFO.txt`（预期内）。

### 1.2 需求与设计文档

| 文件 | 做了什么 |
| --- | --- |
| `docs/design/media-player-app.md` | **新建**。需求 M1–M8、平台交互口径、模块边界 `media`（领域 + adapter）、打开链路、控制条布局、隐藏/关闭映射、硬问号 Q-A/Q-B/Q-C、S0–S6 实验顺序（M3 抓手圆点同日提出即取消，Q-D/Q-E/S3b 一并作废） |
| `docs/knowledge-base/pico-spatial-runtime/07-window-and-video.md` | **新建**。窗口尺寸/缩放/生命周期、`openWindowContainer` 的 tag 语义、视频两条通道与投影、`SortAsUIElementComponent`、AAR 类表 `本机核实` |
| `docs/knowledge-base/CHANGELOG.md` / `00-index.md` | 各加一行 |
| `docs/design/in-app-vr-browser-research.md` | 顶部加修订块；**§4 Q1（视频帧 → `TextureResource`）划掉**；§5 说明 S2 换路径 |
| `docs/changes/2026-12-06-media-player-app.md` | **新建**修改报告（7 条变更 + 文档同步表 + 验证表） |
| `docs/changes/README.md` | 加本报告索引行 |
| `docs/requirements/notes-2026-12-06.md` | 追加一节「21:0x 平板多媒体 App + 系统显示屏」 |
| `docs/requirements/index.md` | 「应用内浏览能力」一行改写为新方案与新的未验证项 |
| `docs/glossary.md` | 新增 §6.4（多媒体 App / 系统显示屏 / 播放器控制条 / 平面播放 / 沉浸播放 / 隐藏 / 关闭）；「成对矩形传送门」改为**已停用**；头部加修订行 |

---

## 2. 开发总结（这一轮**查到了什么**）

### 2.1 已核实（`本机核实`：解包本项目 BOM `6.2.8`）

`core-6.2.8.aar` 里这些类**都在**，`javap` 读到的签名与官方文档一致：

- `CypressMediaPlayer`：`setDataSource(String)` / `setDataSource(AssetFileDescriptor)` /
  `prepareAsync()` / `seekTo(long)` / `getDuration()` / `close()`
- `VideoPlayerComponent(CypressMediaPlayer, MeshResource, VideoMaterial)`、`VideoComponent(MeshResource, VideoMaterial)`
- `VideoMaterial(BlendingMode, VideoDimensionMode, MaterialCullingMode, Color4)`、`VideoDimensionMode`、`DisplayMode`
- `MeshResource.createVideoPanel(float, float, float)`
- `SortAsUIElementComponent`、`SurfaceRenderTexture`
- `design` 模块：`Toolbar`（Compose）；`platform` 模块：`SpatialContainerUtils.resizeCurrentWindowContainer(Context,int,int)`

### 2.2 官方文档结论（`官方文档（未实测）`）

- Planar 窗口默认 1280×720×640 dp、允许 320×180–2700×1800、默认 1.75 m、圆角 32 dp；
  `worldscaletype` 动态（视大小不变）/固定（像真实物体）；`resizetype` 1 只约束最小、2 同时约束 max/min；
  `resizerestriction` 自由/等比。
- **最小化 = `ON_PAUSE→ON_STOP`（不销毁），关闭 = `→ON_DESTROY`**；
  `openWindowContainer(id, tag≠null)` 是**复用**语义 ⇒ 用户要的「隐藏保留缓存 / 关闭清缓存」就是平台生命周期。
- 视频：官方样例是「Planar `WindowContainer` 播放面板 + 底部 `Toolbar` 控制条 + `Stage` 沉浸球，
  **共用一个播放器**」；全景 = 球/半球网格 + `MaterialCullingMode.FRONT`；SBS/TB 用 `VideoDimensionMode`。
  4K 素材面向模拟器、8K 面向真机（官方原话）。
- 2D 控件叠在 3D 视频上会被遮挡 ⇒ 要么走 `Toolbar/Augment`（推荐），要么挂 `SortAsUIElementComponent(distanceBias=-0.1f)`。

### 2.3 没做的（**不要当成已验证**）

- **模拟器没跑任何视频**（Q-A 未验证）。
- **没有验过 Full Stage 在场时能否再开 `WindowContainer`**（Q-B 未验证）。
- 球/半球网格从哪来没定（Q-C 未验证）。
- 真机 4K/8K、隐藏后音频焦点、捏合落在窗口 2D UI 上的手感，全部 `未验证`。

---

## 3. 未完成工作（下一轮的顺序，含前置条件）

| # | 事 | 前置 | 验收判据 |
| --- | --- | --- | --- |
| 1 | 起模拟器、装当前包、进 Stage | 无（`tools/emulator/restart-clean.ps1`） | 能进 `UniverseStage`，8766 通道可用 |
| 2 | **Q-B 探针**：Stage 已开时 `openWindowContainer("media-screen")` | 需要先注册一个空 `WindowContainer` | 截图里那块窗口真的在；`isSighted/isOnstage` 读数 |
| 3 | **Q-A 探针**：窗口内 `createVideoPanel` + `CypressMediaPlayer` 播 assets 样例 | Q-B 通过 | 截图有画面；日志 `onPrepared` / `onVideoSizeChanged`；帧率读数 |
| 4 | 控制条 + 隐藏/关闭生命周期语义 | Q-A 通过 | 隐藏后重开位置不丢；关闭后重开是 0:00 |
| 5 | Q-C：球/半球网格 + 沉浸 Stage | Q-A 通过 | 转头看完整球面、接缝不可见；平面与沉浸共用同一进度 |
| 6 | 平板入口（M1）接线 + 摆放 | 4 | 点平板图标能开屏；重复点不重复开 |
| 7 | SBS/TB 与 `DisplayMode` 切换 | 5 | 左右眼不串（半幅截图比对 + 真机人眼） |

前置条件（**2026-12-06 已确认，无需再问**）：M3 的「点」= **系统窗口 chrome 提供的拖动（标题栏）
与缩放（窗口边缘）** + 屏下方那一排功能按钮；**不自绘抓手圆点**。理由是核实的硬事实：
① SDK `design-6.2.8`（701 类）/ `ui-foundation` / `platform` 里都没有 handle / dots 组件，
窗口装饰由 `com.picoxr.systemui` 承载；② 没有窗口位姿 API（`WindowContainerParamsUpdater` 仅 4 个 setter、
`SpatialNavigator` 仅 open/close/minimize/restore、`SpatialContainerUtils` 仅按像素 resize、
`placement` 仅打开时生效），自绘把手拖不动窗口。原先的 Q-D / Q-E 与 S3b 一并作废。顺序见
`media-player-app.md` §6。

---

## 4. 注意事项

1. **别再把 `Media3 / TextureResource` 当视频主路**。旧调研的 Q1 只对"第三方播放器"成立；
   平台自带 `CypressMediaPlayer` 就是设计内的通路。`TextureResource.create(Bitmap)` 仍然很贵
   （KB C50：单张 800–919 ms），但它**不再挡视频**。
2. **不要把「系统显示屏」做成跟头走的 HUD**。系统窗口是空间锚定的，转头会离开视野 ——
   这正是用户要的"系统显示屏"；HUD 面板组是另一套东西（跟头）。
3. **隐藏时必须 `pause()`**。否则声音留在舱里；而且官方说非焦点窗口会被降帧。
   释放只在 `ON_DESTROY` 做（那是"关闭"）。
4. **尺寸三处同源**，不遵守就出现"视频只占窗口一角 / 被裁"（官方 FAQ 有专文）。
   窗口可缩放时用 `setMesh` 只换网格，别重建组件（会闪、更贵）。
5. **真机是独占资源**：本轮设备被占用，**没有开真机调试**。下一轮如要上真机，
   必须由负责人说「开始真机调试」，且收工按 `real-device-debug-stop` 走（断 8020 + 还原 USB + 拉日志）。
6. 备份目录 `E:\backup\...` **不在仓库里**，也不进 git；别在代码或 Gradle 里引用这个路径。
7. 本轮**没有改代码**，所以没跑单测与索引校验；如果下一轮先动代码，记得：
   `.\gradlew.bat :app:testDebugUnitTest` + `python tools/index/build_index.py --check`。
