# 修改报告：平台空间落点必须先换算成米（视图局部像素 ≠ Stage 坐标）

- 日期：2026-12-07
- 触发：真机验收反馈 —— 用户原话「手势交互无效，hud无法手势交互，也无眼动追踪」
- 影响面：设计（交互标准 §1 / §1.1）· 代码（`interaction`、`content`、`media`）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计修正 | 交互标准写「`position: Offset3D`（Stage 坐标，米）」 | `position: Offset3D` 是 **`ViewCoordinateSpace.Local`（虚拟像素）**，进领域层前必须 `convertPosition` 成米 | SDK `SpatialTapValue` 原文 + 2026-12-07 真机实测 |
| 2 | 接口 | `spatialTapInput(context) { … }` | `spatialTapInput(context, spaceOf) { … }`（换算入口显式传入） | 换算需要 `SpatialViewContent`，只有 Stage 拿得到 |
| 3 | 新增能力 | 无 | `SpatialViewContent.spacePointOf(x,y,z)`、`SpatialInputHub.attachContent/spacePointOf` | 换算口径只有一份，三个 Stage 共用 |
| 4 | 行为 | 换算失败时把原值当米继续走（必然 `未命中`） | 换算失败**不派发**点击，只打一行取证日志 | 「宁可丢一下，也不拿脏点判命中」 |

## 2. 展开

### 2.1 平台的落点不是米

- **原来的设计**（`docs/design/interaction-standard.md` §1 原文）：
  `position: Offset3D（Stage 坐标，米）· interactionKind · targetEntity`。
- **官方口径**（`docs/pico-cli-corpus/.../api-reference/com.pico.spatial.ui.foundation.gesture.md`）：
  *"The position in pixels where a spatial tap happens. And the position 3d value is under view
  local coordinate."*；`SpatialPointerInfo.position3D` 同样是 *"in the coordinate space of the view"*。
- **换算规则**（`documentation/spatial-sdk_spatial-mathematics_convert-coordinate-spaces.md`）：
  `SpatialView` 用米、原点在包围盒中心；`View` 用虚拟像素、原点在左上角；
  `SpatialViewContent` 实现 `SpatialCoordinateSpaceConverter`，是唯一权威换算入口。
- **真机证据**：像素 `(1246, -1730, -397)` → 米 `(-0.01, 0.98, -0.41)`；
  该按钮中心 `(-0.02, 0.96, -0.43)`。若不做换算，两次坐标相差三个数量级。

### 2.2 为什么换算放在适配层，而不是每个 Stage 各写一遍

`sdk` 类型只能出现在适配层（`modular-decoupling.mdc`）。`SpatialClick.pointM` 是领域类型
（`Vec3`，米），所以换算必须在 `SpatialTapSource` 完成；各 Stage 只提供一个
`(Float, Float, Float) -> Vec3?` 的**入口**，不知道 SDK 的存在。

### 2.3 容器从哪来

`SpatialTapGesture` 的回调在 `Modifier.pointerInput` 里，拿不到 `SpatialView` 的 `content`；
而 `convertPosition` 必须由 `content` 执行。所以：

- 舱内 / 地表：`SpatialInputHub.attachContent(content)`，在 Stage 的 content lambda 里写（幂等）；
- 沉浸播放：该页没有 hub，用一个 `mutableStateOf<SpatialViewContent?>` 中转。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/interaction-standard.md` | §1 链路图改成"像素 → convertPosition → 米"；§1.1 新增 C4（含真机数值） |
| `docs/bugs/BUG-0300-spatial-tap-view-pixel-unit.md` | 新建：现象 / 根因 / 修复 / 真机验证记录 |
| `docs/bugs/README.md` | 症状表 + 索引表各加一行 |
| `docs/knowledge-base/pico-spatial-runtime/06-interaction-and-gestures.md` | §4.6 新增"落点量纲"实测事实 |
| `docs/knowledge-base/CHANGELOG.md` | 追加一行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 单测（interaction + architecture） | 全绿 | `模拟器已验证` |
| 真机眼追捏合 → HUD 切换按钮 | `处理=true`，四屏收起 / 展开各一次 | `真机已验证` |
| 换算精度 | 换算点与按钮中心差约 2 cm | `真机已验证` |

## 5. 没覆盖的

- **真眼球注视**（`EYE_TRACKING` 权限 + `EyeTrackingProvider`）未接：平台只给"用眼选中了哪块面"，
  不给注视点；应用侧高亮仍来自头朝向射线。是否申请该敏感权限待开发人员决定。
- 出舱弹窗、沉浸控制条**未在真机复跑**（共用同一条换算路径，模拟器探针已验证）。
- 平台悬停流（`detectSpatialPointerEvent`）真机本轮 0 事件，原因未查（`未验证`）。
