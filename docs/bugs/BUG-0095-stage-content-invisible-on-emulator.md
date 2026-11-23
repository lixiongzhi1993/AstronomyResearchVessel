# BUG-0095：进了宇宙场景以后，画面上只剩房间，舱内什么也看不见

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-14 |
| 最后更新 | 2026-11-14 |
| 状态 | 已修复（调试入口改回 Mixed；根因是 Progressive 且沉浸度 0） |
| 复现次数 | 1（用户人眼确认 1 次 + 自动判据 1 次，同一现象） |
| 影响模块 | `content`（Stage / SpatialView）、平台适配 |
| 回归锁 | 无 JVM 锁。判据见 §6：三通道纯色像素计数必须 > 0 |
| 相关文档 | KB **C64**（收窄 C63）、[`docs/changes/2026-11-14-progressive-zero-hides-stage.md`](../changes/2026-11-14-progressive-zero-hides-stage.md) |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「只看到房间，看不到舱内任何内容」

| 关键词 | 说明 |
| --- | --- |
| `只看到房间` / `舱内什么也看不见` | 现象本身 |
| `可见性信标` / `VisibilityBeacon` | 探针日志与实体名前缀 |
| `onSpaceViewChanged clip : Rect(0, 0 - 0, 0)` | `SpatialPack_SpatialView` 打的可疑日志 |
| `logContainerDisplayed` / `worktable_status` | 平台侧「舞台已显示」的日志，用来排除"舞台没打开" |

**可观察的行为**：

- 点首页「调试：进入场景（可调沉浸度）」后，`dumpsys window` 的 `mCurrentFocus` 变成
  `Sys2996:com.spacetraveler/…SpatialStubActivity`，平台日志有
  `ContainerManager: logContainerDisplayed id=15 … frameNumber 1`、
  `worktable_status … size(Vec3(1.55,1.06,1.13)) radius 1.75`，应用日志有
  `TABLET: 设置平板已挂上 at Vector3(0.0, 1.52, -0.75)`、`STARMAP: 星图桌已就绪`、
  `可见性信标 品红/绿/黄：位置=… 尺寸=1.5m`。
- 但人眼与三条截图通道里都**只有房间**。信标是 1.5 m 纯色四边形、摆在正前方 1.2 m，
  三个候选高度（y=0 / 1.6 / 2.84）各一块，颜色不同 —— 三个通道数出来都是 **0 个饱和色像素**。

**不成立的行为**（排除误解）：

- 不是"舞台没打开"：焦点窗口、容器生命周期、`logContainerDisplayed` 都在。
- 不是"实体没挂上"：`content.addEntity` 没抛异常，日志逐块打印了位置与尺寸。
- 不是"摆到视野外"：1.5 m 在 1.2 m 外张角约 64°，大于竖直视野；而且三个高度各摆了一块。
- 不是"看不清颜色"：`UnlitMaterial` + `setApplyToneMapping(false)` + `CullingMode.NONE`。
- 不是"只有截图通道丢内容"：**人眼也看不到**（用户确认）。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | PICO Emulator 6.2.1（AVD `Pico`，`-gpu angle_indirect`），Spatial SDK 6.2.8 / Foundation 6.2.0-alpha.40 |
| 前置 | `VISIBILITY_BEACON_ATTACHED = true`（`universe/adapter/MaterialProbe.kt`），debug 包 |
| 步骤 | 1. `adb install -r app-debug.apk` 2. `am start -n com.spacetraveler/.platform.LaunchActivity` 3. 首页点「调试：进入场景」(`input tap 1214 544`) 4. 等 15 s 5. 抓三条通道并数纯色像素 |
| 触发概率 | 必现（本次 2/2：一次旧包、一次带信标的新包） |

## 3. 根因

**一句话**：调试按钮用 `StageStyle.Progressive` 打开 Stage，声明的沉浸度初值是 0。
这个组合下平台不合成任何虚拟内容，画面只剩房间。实体、摆位、材质都没问题。

对照（同一台模拟器、BOM 6.2.8，一次只改舞台参数）：

| 条件 | 容器 | 纯色像素 |
| --- | --- | --- |
| 官方模板，style=1（Mixed） | `stageStyle=1, immersion=100` | 品红 **2 123 156** |
| 同一模板，只改成 style=2、沉浸度 0 | `stageStyle=2, immersion=0` | 品红 **0**，画面只剩房间 |
| 本项目「进入宇宙场景」（Mixed） | `stageStyle=1, immersion=0` | 绿 **1 868 633**、黄 **835 884** |
| 本项目「调试：进入场景」（修复前） | `stageStyle=2, immersion=0` | 三色全 0 |

已排除：

- 空裁剪矩形不是根因。能出图的 Mixed 模板同样打印 `onSpaceViewChanged clip : Rect(0, 0 - 0, 0)`。
- 不是截图通道把应用窗口丢掉。Mixed 下 `screencap` 能数到百万级纯色像素（收窄 KB C63，见 C64）。
- 不是傍晚的 `attach()` 缓存。官方模板没有这段代码，Progressive 沉浸度 0 时一样不画。

## 4. 修复

调试按钮改为走 `openUniverseStage` 的默认 `StageStyle.Mixed`，不再传 `Progressive`。
按钮文案保持不变，KB C57 的点击坐标不用改。

**不变式**：

> 点「调试：进入场景」后，容器必须是 `stageStyle=1`。
> 信标开关打开时，`screencap` 里绿或黄至少一块 > 10 000 像素。

诊断信标留在 `MaterialProbe.runVisibilityBeaconProbe`，开关 `VISIBILITY_BEACON_ATTACHED` 修复验证后改回 `false`。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 修复前，调试按钮（Progressive，沉浸度 0） | 人眼只看到房间；三通道饱和色全 0 | `模拟器已验证` |
| 官方模板 style=1 | 品红 2 123 156 px | `模拟器已验证` |
| 同一模板 style=2、沉浸度 0 | 品红 0 px，画面只剩房间 | `模拟器已验证` |
| 修复后点「调试：进入场景」 | 日志 `STAGE-OPEN[调试：进入场景]: 平台接受（style=Mixed）`，容器 `stageStyle=1, immersion=0`；绿 1 868 633、黄 835 884 px | `模拟器已验证` |
| 真机 | 未跑 | `未验证` |

## 6. 复测清单

1. 编译安装后进 Stage，`python .tmp-shots/beacon_count.py <三张图>` —— 三个数必须 > 0（判据）。
2. `adb logcat -d | Select-String 信标` —— 必须有 4 行（三块 + 「已就位」）。
3. `adb logcat -d | Select-String "onSpaceViewChanged"` —— 记录下来，修好后 `clip` 不应再是空矩形。

## 7. 踩坑教训

1. **"截图里没有"≠"画面上没有"**：这台机器上截图通道根本收不到应用窗口（C63）。判渲染必须**人眼打底**，
   或者先证明通道能收到内容（放一块已知纯色）。
2. **探针要大到装不进视野**：0.22–0.6 m 的探针在"没看到"时无法区分"没画"和"摆错位置"，
   1.5 m @ 1.2 m（张角 64°）才是一次判死的尺寸。
3. **纯色比贴图可靠**：贴图受色调映射 / 采样 / 透明影响，纯色只受"有没有画"影响。

**如果只能留一句**：先证明"这个通道能看见应用窗口"，再谈渲染结论。
