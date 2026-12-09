# 修改报告：指向链路接入真眼球注视（手柄 → 眼球 → 头朝向）

- 日期：2026-12-07
- 触发：真机反馈「手势交互无效，hud无法手势交互，也无眼动追踪」，同一条反馈里补了一句「但是头显朝向是有效的」；随后开发人员选定「接入真眼追：申请 EYE_TRACKING，用 EyePose 驱动高亮 / 瞄准」
- 影响面：需求（指向反馈）· 设计（`docs/design/interaction-standard.md` §2.3）· 代码（`tablet` / `content` / `media` / `android` 清单）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计 | 注视 = **头显朝向**（`HmdPoseSource.forward`），只动眼不转头时高亮不跟 | 注视 = **眼球** 6DoF 射线；没有眼球数据才退回头朝向 | 开发人员 2026-12-07「也无眼动追踪」+ 选择接真眼追 |
| 2 | 需求 | 高亮 / 瞄准链只有两级（手柄 → 头朝向） | **三级**：手柄 → 眼球 → 头朝向，舱内 / 地表 / 沉浸播放三处同一条顺序 | 同上；`interaction-standard.md` 新增 §2.3 |
| 3 | 代码 | 清单里没有 `com.picovr.permission.EYE_TRACKING` | 清单声明 + 运行时申请（没有 Activity 就等 `pm grant`） | 官方《眼动追踪》：只写清单拿不到数据 |
| 4 | 代码 | —— | 新增 `tablet/EyeRaySource.kt`（`EyeTrackingProvider` 适配层） | 与 `ControllerRaySource` 同一模式 |
| 5 | 代码 | —— | 新增 4 例 JVM 锁（`EyeRaySourceTest`） | 方向写反了画面不会报错，只能靠纯函数锁 |

## 2. 每条变更的展开

### 2.1 注视从"头朝向"换成"眼球位姿"

- **原来的设计**：`PortholeEditorHost.hudPointerCandidate` / `advanceHudPointer` 的 `GAZE` 分支一律
  用 `HudPointer(viewer.eyeM, viewer.forward)`；`SurfaceStage` 的弹窗与四屏 HUD、
  `MediaImmersivePage` 的控制条同样如此。
- **新的设计**：新增 `EyeRaySource`，读 `EyeTrackingProvider.latestData.eyePose`
  （`position` 米 + `rotation` 四元数，Stage 坐标）。方向取**局部 −Z** 旋转到世界
  （与手柄射线同一约定；SDK 的 `Vector3.FORWARD` 是 `+Z`，直接用会让射线朝后）。
  三级顺序写进 `interaction-standard.md` §2.3：手柄 → 眼球 → 头朝向。
- **为什么改**：头朝向与眼球朝向差一个转头量。玩家"看着按钮"时眼球已到位、头还没转，
  用头朝向算出的高亮就停在旧位置 —— 读起来正是"没有眼动追踪"。
- **影响**：
  - `tablet/PortholeEditorHost.kt`：新增 `hudEyeRay` 字段；`hudPointerCandidate` 与
    `advanceHudPointer` 的 `gazePointer` 改走眼球射线；出舱弹窗 `tick(pointer=…)` 同序；
    `dispose()` 里 `stop()`。
  - `content/SurfaceStage.kt`：新增 `eyeRay`；回舱弹窗 `tick` / `hitTest` 与四屏 HUD 指向同序；
    `start()` / `release()` 成对。
  - `media/adapter/MediaImmersivePage.kt`：控制条指向 `controllerRay ?: eyeRay`
    （**不**加头朝向兜底，没数据时与改动前一样是 `null`）。
- **没覆盖的**：平台托管的窗口（`AttachmentPanel` / `WindowContainer`）交互仍由系统负责，
  本项目不接；`hud.deck.panel` 的点击面仍是欠账（`PENDING_MAX = 1`）。

### 2.2 权限

`com.picovr.permission.EYE_TRACKING` 在 `AndroidManifest.xml` 声明，`EyeRaySource.start()`
检查并用 `ActivityCompat.requestPermissions` 申请一次；没授权就每秒最多重试一次
（`START_RETRY_INTERVAL_MS = 1000`），**不阻塞帧**。`currentRay()` 在未启动 / 无数据时返回 `null`。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/interaction-standard.md` | 新增 §2.3「悬停 / 瞄准的指向链路（自建射线）」；§6 验收口径加一行真机眼追判据 |
| `docs/changes/README.md` | 追加本行索引 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `.\gradlew.bat :app:compileDebugKotlin` | 通过（`EyeTrackingProvider` / `EyePose` 字段与 6.2.8 签名一致） | 模拟器已验证（编译期） |
| `EyeRaySourceTest` 4 例 | 单位四元数 → `−Z`；绕 Y +90° → `−X`；绕 X +90° → `+Y`；半圈不退化 | 模拟器已验证（JVM） |
| `.\gradlew.bat :app:testDebugUnitTest` 全量 | 通过（含 `HostBudgetTest`：新增字段是 `val`、同包不加 import，预算未动） | 模拟器已验证（JVM） |
| 真机：只动眼不转头，`hud.toggle.chip` / `egress.prompt` 高亮跟随；日志 `EYE-RAY: 眼球 起点=… 方向=…` | 未跑 | 未验证 |

## 5. 未决问题

- 设备是否真给眼追数据未核实（KB 记的是"SDK 里存在、设备未核实"）；若 `latestData` 恒空，
  退化形态等于改动前，需要靠 `EYE-RAY` 那行日志判"是没授权还是设备不给"。
- 眼球射线用的是**单个合成眼位**（SDK 不给左右眼），所以不能用它做"左右眼分别对准"这类判定。
- 眼追有效范围（视线偏离头朝向多少度时仍可信）没有标定，暂按"多少度都直接采信"处理。
