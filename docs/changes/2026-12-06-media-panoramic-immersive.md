# 修改报告：全景视频不再"平直"——180° 画半球、360° 画整球，并搬到专用 Stage

- 日期：2026-12-06
- 触发：用户反馈（原话见 §2.1）
- 影响面：需求 · 设计 · 代码（新增一级包 `media`，`Main.kt` 组合根，`debug/command`）
- 关联：
  - 同日的初版需求与平台查证：[2026-12-06-media-player-app.md](2026-12-06-media-player-app.md)
  - 现行设计：[`docs/design/media-player-app.md`](../design/media-player-app.md)
  - 平台事实：[KB 07 §6](../knowledge-base/pico-spatial-runtime/07-window-and-video.md)

---

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求修正 | 所有投影（含 180° / 360°）都画在系统显示屏的那块**平面面板**上 | **平面**投影才用面板；**180° 用半径 12 m 的半球**、**360° 用整球**，画在专用沉浸 Stage 里 | 用户 2026-12-06 反馈 |
| 2 | 载体修正 | 全景球也塞在 `WindowContainer` 里 | 球的绘制搬到 `MediaImmersiveStage`（`StageStyle.Mixed`），窗口只留平面预览与控制条 | 平台矩形视口会裁剪（§2.2） |
| 3 | 结构新增 | 无 `media` 包 | 新增一级包 `media`（纯领域 6 文件）+ `media/adapter`（9 文件）+ 3 个 JVM 测试 | 本节 §3 |
| 4 | 网格来源 | 官方样例用 Editor 导出的球网格 bundle；本项目没有这份资产 | **程序化生成**：`buildPanoMesh(halfLongitudeDegrees, radius)`，180° = 90°、360° = 180° | 避免引入 Editor 构建回合（§3.3） |
| 5 | 播放器数量 | 未定义 | **一个** `CypressMediaPlayer` 同时喂窗口预览面与球面（`MediaPlaybackSession` 统一改绑），不允许两个 | 两个播放器进度/音量/解码器会各自漂移 |
| 6 | 沉浸时的窗口 | 窗口保持不透明、预览面照常画 | 进入沉浸：**收回预览面 + 窗口背景改透明**；退出时恢复 | 1 m 的不透明面板会挡住 12 m 的球（§2.3） |
| 7 | 片源 | 无 | `assets/media/` 放 6 段 ≤8 s 样例：真实 VR180 3D 实拍 3 段 + 自建 3 段；许可与转码命令写进 `SOURCE.md` | 用户要求"下载几个几秒的 3D / 全景视频导入模拟器做测试" |

---

## 2. 逐条展开

### 2.1 需求：180° 和 360° 不能是"平的一块屏"

用户原话（2026-12-06）：

> 当前播放前屏幕一直保持平直形态应该是不对的，因为 180 度 3D 必然弯曲，
> 360 度全景更是应该完全替换视野；调研相关播放器的实现方式，完善此播放器，
> 建议互联网下载几个几秒的 3D 视频，以及全景视频导入模拟器做测试

这句话拆成三条可执行的需求：

| 需求 | 判据（可断言） |
| --- | --- |
| R1 180° 必须弯 | 网格是**半球**：经度只覆盖前方 ±90°，横向不能再被当成 360° 铺满（否则横向压扁一半） |
| R2 360° 必须替换视野 | 网格是**整球**：任意朝向上都能看见画面，没有"出了面板就回到房间"的边界 |
| R3 3D 与全景能同时成立 | 180° 左右立体片源每只眼各取一半（`SIDE_BY_SIDE` + `DisplayMode.STEREO`），单眼片源整幅画 |

### 2.2 为什么"球在窗口里"一定是平的（推翻旧载体）

`WindowContainer` 是一个**矩形视口**。把球面网格放进这个窗口，运行时只会把它当普通
3D 内容投到矩形里：球上超出窗口四边的部分被裁掉，剩下的就是一块"看起来像平面的球内壁切片"。
这正是用户看到的"一直保持平直形态"——**不是材质错，也不是 UV 错，是容器错**。

官方样例（"Play spatial video in an app"）的结构印证了这一点：平面视频用
`WindowContainer` + `createVideoPanel`，沉浸视频用 **`Stage` + 球网格**，
两者共用一个播放器。项目早先沿用"全部都放窗口"，等于把官方两套载体压成了一套。

### 2.3 平台只允许一个 Stage，所以切换要有执行者

ADR-0004 C2：同一时刻只能有一个 Stage 打开。而本项目的舱内场景本身就是
`UniverseStage`（`StageStyle.Mixed`）。因此：

```
进沉浸：closeStage() → openStage("MediaImmersiveStage", Mixed)
出沉浸：closeStage() → openStage(UNIVERSE_STAGE_ID, Mixed)
```

- 执行者是 `media/adapter/MediaStageTransition.kt`，**进程级单写者**。理由与出舱
  `EgressStageTransition` 相同：`closeStage()` 会销毁发起切换的那棵组合树，
  切换协程必须活过它。
- `openStage` 可能拿到 `NotAllowed`（平台还在收尾）⇒ 重试 3 次 × 250 ms。
- 进沉浸失败 ⇒ **把舱内 Stage 重开回来**，并把 `false` 写进状态，不假装已进沉浸。
- `immersiveOpen` 是"沉浸 Stage 是否开着"的唯一真值，别处不存第二份布尔值。

### 2.4 窗口在沉浸期间必须让位

球在 12 m 处、窗口在 1.75 m 处。窗口只要还画着那块不透明的预览面，就永远挡在球前面。
所以进入沉浸时：`screenRig.release()` 收回预览面，窗口 `background(Color.Transparent)`。
窗口本身**不关**（还要用它那排控制条与系统 chrome），只是变成一块透明的控制面板。

### 2.5 网格：程序化半球 / 整球，而不是 Editor 导出

`MeshResource.createSphere` 只有整球，直接拿来铺 180° 片源会把画面横向拉宽一倍。
新增纯函数 `media/PanoMesh.kt`：

```
buildPanoMesh(halfLongitudeDegrees, radiusM, latitudeSteps, longitudeSteps) -> PanoMeshData
  180° 系列 → halfLongitudeDegrees = 90    // 经度 [-90°, +90°]，正对 −Z
  360°      → halfLongitudeDegrees = 180   // 整圈，接缝在正后方
```

UV 严格按等距柱状：`u = 0.5` 正对玩家（世界 −Z）、`v = 0` 天顶、`v = 1` 脚底。
法线朝外 + `MaterialCullingMode.FRONT` ⇒ 玩家站在球心看内壁。

实测网格：**顶点 2145 / 三角形 4096 / 半径 12.0 m / 半经度 90° 或 180°**（日志见 §4）。
选择的理由：不用引入 Spatial Editor → `spatialbundle` 的构建回合，改一行参数就能重装验证；
而且它是纯函数，JVM 能测（`PanoMeshTest`）。

### 2.6 一个播放器，两个 sink

`MediaPlaybackSession` 持有唯一 `CypressMediaPlayer`；窗口页与沉浸页各实现
`MediaPlayerSink`。换源时所有 sink 一起重绑（`onPlayerDetached` / `onPlayerAttached`），
避免出现"窗口里在播 A、球上在播 B"。

### 2.7 样例片源与许可

| 文件 | 形态 | 来源 / 许可 |
| --- | --- | --- |
| `sample_180_sbs.mp4` | 2048×1024 VR180 左右立体 | PICO 官方示例片（`cave_4096x2048_sbs.mp4` 截取 00:06–00:14），**仅限 PICO 平台内使用** |
| `sample_180_mono.mp4` | 1024×1024 180° 单眼 | 同上，取左眼 |
| `sample_flat_sbs.mp4` | 2048×1024 平面立体（真实视差） | 同上，左右眼各裁中央 90°×90° 再拼 |
| `sample_2d.mp4` | 1280×720 平面 2D | 自建（`testsrc2`） |
| `sample_tb.mp4` | 1280×720 上下立体 | 自建 |
| `sample_360.mp4` | 2048×1024 等距柱状网格（FRONT/BACK/LEFT/RIGHT 标注） | 自建（`make_360.py`） |

转码命令、裁切窗口、方向约定都写在 `app/src/main/assets/media/SOURCE.md`，
符合 `asset-sourcing.mdc` 的"来源与许可可追溯"要求。

---

## 3. 影响

| 位置 | 改动 |
| --- | --- |
| 新增 `app/src/main/java/com/spacetraveler/media/` | 领域：`MediaSource` / `MediaProjection` / `MediaPanelSpec` / `MediaSessionState` / `PanoMesh` / `MediaDebugPort` |
| 新增 `media/adapter/` | `MediaScreenPage` / `MediaScreenRig` / `MediaImmersivePage` / `MediaImmersiveRig` / `MediaPlayerRig` / `MediaPlaybackSession` / `MediaPlayerSink` / `MediaControlBar` / `MediaStageTransition` |
| 新增 `app/src/test/java/com/spacetraveler/media/` | `MediaProjectionTest` / `MediaSessionStateTest` / `PanoMeshTest` |
| `Main.kt`（组合根） | 注册 `MediaImmersiveStage`（一行），并把它接进 Stage 列表 |
| `debug/command` | 新增 `media open/close/hide/show/play/pause/toggle/seek/volume/projection/status` |
| 资产 | `app/src/main/assets/media/`（6 段样例 + `SOURCE.md` + `make_360.py`） |
| `architecture/HostBudgetRules.kt`（测试） | 组合根结构棘轮上调 3 个数：import 647→**649**、函数 519→**521**、一级包 35→**36**，理由写进 `reason`（入口只有组合根拿得到导航句柄；`media` 领域层不该认识 `SpatialNavigator`），并把这 2 个入口记进 `nextSlice` |
| 文档 | 本报告；`docs/design/media-player-app.md` 的状态与 §3.4 / §4 / §5 / §8；`docs/changes/README.md` 索引；缺陷 [BUG-0293](../bugs/BUG-0293-media-immersive-exit-errors-out.md) |

**被推翻的旧结论**：`docs/design/media-player-app.md` §3.4 曾写"沉浸 = 同一个窗口里
`enabled` 切换 + `openStage`"，现改为"沉浸必然换 Stage，窗口只留平面预览"。

---

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM 全量 `:app:testDebugUnitTest` | **608 套 / 5655 例 / 0 失败 / 1 跳过** | `模拟器已验证`（JVM 侧） |
| 单测：`PanoMeshTest` / `MediaProjectionTest` / `MediaSessionStateTest` | 半球/整球的顶点数与经纬跨度、UV 朝向、SBS 打包、窗口载体回退、状态机转移 | `模拟器已验证`（JVM 侧） |
| 模拟器日志：180° | `MEDIA-IMMERSIVE: 已建球面 顶点=2145 三角形=4096 半径=12.0m 半经度=90.0° 投影=半球 180` | `模拟器已验证` |
| 模拟器日志：360° | `MEDIA-IMMERSIVE: 已建球面 … 半经度=180.0° 投影=全球 360` | `模拟器已验证` |
| 模拟器日志：Stage 切换 | `MEDIA-STAGE[projection]: 进入沉浸，先关当前 Stage` → `已打开 MediaImmersiveStage（第 1 次）` → `MEDIA-SCREEN: 沉浸中，窗口预览面已收起`；退出 `已打开 UniverseStage（第 1 次）` | `模拟器已验证` |
| 平台侧容器证据 | `ContainerManager: notifyAnimationStart … isImmersiveContainerSwitch=true, openingImmersiveContainer=name=MediaImmersiveStage, closingImmersiveContainer=name=UniverseStage`（同一帧动画） | `模拟器已验证` |
| 平面 ↔ 180 ↔ 360 ↔ 平面 反复切换 | 退出沉浸不再出现 `phase=ERROR 全景网格为空（平面）`；平面预览面重新建出 1.024×0.576 m。该缺陷另立 [BUG-0293](../bugs/BUG-0293-media-immersive-exit-errors-out.md) | `模拟器已验证` |
| 截图（`.tmp-shots/verify_180.png` / `verify_360.png` / `verify_flat.png`，2064×2208） | 三种形态都有画面；上下各有约 60% 黑的信箱带，**中段与左右两侧无黑场**（球面/半球把可见区铺满） | `模拟器已验证`（像素统计）；人眼观感 `未验证` |
| 侧视/背面取景（`pico-cli capture camera move --intent-json` 原地转 90°/180°） | **不可用**：三张截图的整体差只有 5–11%，中心区仍未换内容（测试片是等距柱状网格，转 90° 后经线恰好重合，判据被稀释）。不能据此声称"转过之后仍满屏" | `未验证` |

> 记录一件容易误判的事：**不要用"截图整体差很小"来否定相机注入生效**。
> 本次测试片自带 15° 间隔经线，90° 又是 15° 的整数倍，格子会自己对齐。

---

## 5. 没覆盖的（明确留给下一次）

| 项 | 为什么可以留 |
| --- | --- |
| 真机画面与人眼立体 | 本机没有真机授权（`real-device-debug-gate.mdc`）；模拟器的相机注入又被上面那条限制住了 |
| 球心与真实眼位的关系 | 球心固定在世界点 (0, 1.6, 0)（Stage 坐标）。玩家**走出**这个点以后，离球心越远、边角越容易出现黑边。产品里玩家在舱内本来就是站定的，所以先不处理；真机上要量一次 |
| 360° 立体、上下（TB）全景 | 目前 360 只有单眼、半球立体只有 SBS。新增 = 给 `MediaProjection` 加一个枚举 + 纯函数映射，不改其它模块 |
| 全景的无缝接缝 | 整球的 u=0/1 在正后方，测试片在这里写了 BACK。接缝是否可察觉 `未验证`（需要真机转头） |
| 空间音频 / HRTF | 需求里没有；当前只有 `setVolume` |
| 沉浸里的控制条 | 进沉浸后控制条仍在窗口页里，需要扭头回去点；是否要在沉浸 Stage 里做一条"抬头即现"的控制条，待用户定 |

---

## 6. 未决问题

1. **沉浸 Stage 的打开动画**：平台日志里有 `Animation timeout` + `cancelAnimation`（720 ms 预算）。
   画面能出来，但过渡是否会有"一帧房间"没量过。要不要把 `StageStyle` 换 `Full` 需要实测对比（会产生黑场）。
2. **相机注入对本 Stage 无效**这一点是否是普遍现象：C61/C89 记的是"注入生效、画面随之改变"，
   而本次在 `MediaImmersiveStage` 里取不到变化。要么是 Stage 类型的差异，要么是 `screencap` 通道
   拿的是应用自己的眼位。**未定论**，不要写进 KB 当事实。
3. **窗口在沉浸时是否该整块隐藏**：目前保留（要控制条）。代价是窗口的系统 chrome
   （标题栏）还悬在球前面，截图里能看到。是否改成"沉浸时只留一条浮动控制条"待定。
