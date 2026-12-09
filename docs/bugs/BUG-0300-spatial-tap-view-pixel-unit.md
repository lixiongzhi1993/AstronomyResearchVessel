# BUG-0300：自绘 HUD 真机收不到眼追捏合 —— 平台落点是视图局部像素，被当成米去判几何

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-07 |
| 最后更新 | 2026-12-07（真机验证通过） |
| 状态 | 已修复 · 真机已验证 |
| 复现次数 | 1 |
| 影响模块 | `interaction`（`adapter/SpatialTapSource`、`adapter/SpatialInputHub`）、`content`（`UniverseStage` / `SurfaceStage`）、`media/adapter/MediaImmersivePage` |
| 回归锁 | 换算本身在平台侧（`convertPosition`），JVM 无法复现；用下方日志判据复测 |
| 相关文档 | [`changes/2026-12-07-spatial-tap-view-pixel-to-meter.md`](../changes/2026-12-07-spatial-tap-view-pixel-to-meter.md) · [`design/interaction-standard.md`](../design/interaction-standard.md) §1.1 C4 |

## 1. 现象（关键词优先）

> **用户原话**：「手势交互无效，hud无法手势交互，也无眼动追踪」

| 关键词 | 说明 |
| --- | --- |
| `面=未命中 处理=false` | `SPATIAL-INPUT: 平台点击(GAZE_PINCH) 落点=… → 面=未命中 处理=false` |
| `认领=0次` | `spatial status` 的 `输入路由=N次 认领=0次` |
| 手势没反应 / HUD 点不动 | 盯着 HUD 切换按钮捏合，四屏不收起也不展开 |
| 无眼动追踪 | 只动眼睛（不转头）时高亮不跟 —— 见 §9「未覆盖」 |
| `SPATIAL-INPUT` / `INTERACT` | 相关日志前缀 |

**可观察的行为**（真机 `PB3110MGLB140225B`，2026-12-07 22:11）：

```
INTERACT: 平台点击 kind=GazePinch 落点=(2037.00, -1269.00, 2235.01)m target=Entity {entityId = 26}
SPATIAL-INPUT: 平台点击(GAZE_PINCH) 落点=(2037.00, -1269.00, 2235.01) → 面=未命中 处理=false
```

六次点击（含 `Poke`）全部 `面=未命中`，`spatial status` 读 `输入路由=6次 认领=0次`。

**不成立的行为**（用来排除误解）：

- **不是平台没命中我们的面**：`target=Entity {entityId = 26}` 非空，且事后确认 26 就是
  `HudChip-ToggleHud`（`INTERACT: 已挂可命中体积 HudChip-ToggleHud`）。碰撞体 + 可交互组件是好的。
- **不是头显没在追踪**：同一份日志里 `头视=方位 18° / 仰角 -16°` 随头动。
- **不是面几何算错**：换算修好后同一个按钮的 `uv=(0.52,0.31)`、`uv=(0.42,0.39)` 都落在面内。
- **不是手势检测器没挂上**：`SPATIAL-INPUT: 已注册可点面「hud.toggle.chip」` 在启动时就打出来了。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 真机 PICO Space Pro / OS 6（`PB3110MGLB140225B`），debug 包 |
| 前置 | 进舱内 Stage，HUD 切换按钮已显示（贴图渲染完成、碰撞体已挂） |
| 步骤 | 盯着按钮 → 捏合（`GazePinch`）或指尖戳（`Poke`） |
| 触发概率 | 必现（换算错误与设备无关） |

## 3. 根因

**一句话**：`SpatialTapValue.position` / `SpatialPointerInfo.position3D` 的官方口径是
**`ViewCoordinateSpace.Local`（虚拟像素，原点在视图左上角）**，而本项目把它当成
**Stage 坐标（米）** 直接塞进 `SpatialClick.pointM`，于是"点是像素、面是米"，
`contains()` 永远为假。

- 根因（`interaction/adapter/SpatialTapSource.kt`，修复前）：
  `internal fun Offset3D.toStagePointOrNull(): Vec3? = Vec3(x, y, z)` —— 原样透传。
- 官方原文（SDK 语料 `api-reference/com.pico.spatial.ui.foundation.gesture.md`，
  `SpatialTapValue`）：*"The position in pixels where a spatial tap happens. And the position 3d
  value is under view local coordinate."*
- 换算口径（`documentation/spatial-sdk_spatial-mathematics_convert-coordinate-spaces.md`）：
  `SpatialView` 的坐标空间以米计、原点在包围盒中心；`View` 是虚拟像素、原点在左上角；
  两者只能通过 `SpatialCoordinateSpaceConverter.convertPosition` 互转。

**为什么以前没发现**：模拟器不给 3D 命中点（KB C15），走的是调试探针
`spatial tap <x> <y> <z>`（直接给米），所以"像素 vs 米"这条分支从来没被真数据走过。
真机第一次跑就暴露，但因为日志把像素打上了 `m` 后缀，读数看起来"就是个很大的米值"，
很容易误判成"面摆错位置"。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 新增 `SpatialViewContent.spacePointOf(x,y,z)`：视图局部像素 → 米（`convertPosition`，失败返回 `null`） | `interaction/adapter/SpatialTapSource.kt` |
| 2 | `spatialTapInput` / `spatialHoverInput` 多一个 `spaceOf` 参数；换算失败**不派发**（不拿脏点判命中） | 同上 |
| 3 | `SpatialInputHub.attachContent(content)` + `spacePointOf(...)`：容器由 Stage 的 content lambda 写入（幂等） | `interaction/adapter/SpatialInputHub.kt` |
| 4 | 三个 Stage 接线：舱内 / 地表 / 沉浸播放各传一个 `spaceOf`，并在 content lambda 里绑定容器 | `content/UniverseStage.kt`、`content/SurfaceStage.kt`、`media/adapter/MediaImmersivePage.kt` |
| 5 | 日志同时打**像素**与**换算后的米**，下一次看错单位能立刻分辨 | `SpatialTapSource` |

**不变式**：

> 平台给的落点（`SpatialTapValue.position` / `SpatialPointerInfo.position3D`）
> **在进入领域层之前必须是米**；任何把它当米直接用的代码都是缺陷。
> 换算失败时**不派发点击**，不拿占位点冒充落点。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 单测 | `:app:testDebugUnitTest --tests "com.spacetraveler.interaction.*" --tests "com.spacetraveler.architecture.*"` 全绿 | `模拟器已验证` |
| 编译 | `:app:compileDebugKotlin` / `:app:assembleDebug` 通过 | — |
| **真机 · 眼追捏合**（2026-12-07 22:26:58） | `像素=(1246.0,-1730.0,-396.9) → 场景=(-0.01, 0.98, -0.41)m target=Entity{26}`；`HUD-CHIP: 平台点击 uv=(0.52,0.31) → 排队一次切换`；`面=hud.toggle.chip 处理=true`；四屏 HUD **真的收起**（`隐藏 HUD 面板 … 实体=4/4`） | `真机已验证` |
| **真机 · 第二次点击**（22:26:59） | `uv=(0.42,0.39)`、`处理=true`、`切换 #2` → 四屏 **真的展开**（`展开 HUD 面板 … 4/4 屏展开`） | `真机已验证` |
| 换算精度 | 换算点 `(-0.01, 0.98, -0.41)` 对按钮中心 `(-0.02, 0.96, -0.43)`，差约 2 cm（按钮 30×8.4 cm） | `真机已验证` |

**真机复测记录（2026-12-07）**

| 项 | 命令 / 判据 | 结论 |
| --- | --- | --- |
| 容器绑定 | `logcat -s SpaceTraveler \| Select-String 已绑定场景容器` | 出现一次（幂等） |
| 眼追捏合命中 | `Select-String "INTERACT: 平台点击"` | 像素 → 米换算正确，`target` 非空 |
| 动作落地 | `Select-String "HUD-CHIP: 切换 #"` | `#1 隐藏`、`#2 展开`，与手指操作一致 |

**未验证的部分**：

- 出舱弹窗（`egress.prompt`）与沉浸控制条（`media.bar.immersive`）**未在真机复跑**
  （本轮只验了 `hud.toggle.chip`；三块面共用同一条换算路径）。
- **真正的眼球注视**未接入：见 §9。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest
```

人工 / 日志判据（真机）：

- 盯着 HUD 切换按钮 → 捏合；
- `logcat -s SpaceTraveler | Select-String "INTERACT: 平台点击"` 必须出现
  `像素=(…, …, …) → 场景=(x, y, z)m`，且 `场景` 的绝对值应在 **0.2–3 m** 量级
  （出现 `1000+` 说明坐标又没换算）；
- 紧随其后必须是 `面=hud.toggle.chip 处理=true` 与 `HUD-CHIP: 切换 #N`。

## 7. 踩坑教训

1. **单位是隐形的**：`Offset3D` 没有量纲信息，文档里一句 *"in pixels"* 决定了整套几何判定。
   凡是"平台给的点"，进领域层之前必须过一次显式换算，并在日志里同时打**原始值**与**换算值**。
2. **`targetEntity` 非空 ≠ 我们能用**：平台已经命中了，是我们自己的 `contains` 判错。
   下次看到"平台命中但应用没认领"，先怀疑**坐标系**，再怀疑几何。
3. **日志后缀也会骗人**：`落点=(2037.00, -1269.00, 2235.01)m` 里的 `m` 是拼接时写死的，
   它让"像素"看起来像"2 公里外的米"。日志的**单位后缀必须与真实量纲一致**。

**如果只能留一句**：平台给的点在 `ViewCoordinateSpace.Local` 里，先 `convertPosition` 成米再判几何。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-07 | 真机 PICO Space Pro / OS 6 | 舱内盯着 HUD 切换按钮捏合 | —（首次） | — |

## 9. 未决 / 边界

- **真眼追（眼球注视）未接**：本轮修好的 `GazePinch` 是**平台用系统眼追做选择**的结果，
  应用侧拿不到注视点（KB `06-interaction-and-gestures.md` §4.4：平台不开放 hover 细节）。
  应用自己的高亮目前来自"头朝向射线"（`hudPointerSource=AUTO` 的兜底）。
  若要"只动眼睛就高亮"，需要声明并运行时申请 `com.picovr.permission.EYE_TRACKING`，
  用 `com.pico.spatial.tracking.eye.EyeTrackingProvider` 取 `EyePose` 当射线源。
  **本轮未做**：涉及敏感权限与产品取舍，等开发人员决定。
- `detectSpatialPointerEvent` 在真机本轮**一次事件都没派发**（`pointer ` 诊断行 0 条），
  所以平台悬停流目前不可用，高亮只能走自建射线。原因未查（`未验证`）。
