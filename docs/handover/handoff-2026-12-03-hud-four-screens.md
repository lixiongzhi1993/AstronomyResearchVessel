# 交接：HUD 四屏重做（编号 / 单屏展开 / 自动朝向 / 四页内容）

- 日期：2026-12-03
- 触发：用户七条需求（原文见 `docs/requirements/notes-2026-12-03.md` 第九轮）
- 结论：七条需求的**产品逻辑与版面**已落地，JVM 全量单测通过；**真机未验**；
  hud-4 除平板外的**实体显隐未接线**，动画类需求按用户许可延后

## 1. 做了什么

| # | 需求 | 实现 | 状态 |
| --- | --- | --- | --- |
| 1 | 四屏编号 | `HudPanelSlot.hudId` = `hud-1..hud-4`（左上/左下/右上/右下）；内容按编号重分配 | ✅ |
| 2 | 单屏注视展开 | `hud/HudDeckRuntime.kt`：每槽位独立 `HudDeckPortal` + `expanded` + `lastSeenSeconds`；`lookAt(slot, now)` / `advance(now)`；`HUD_DECK_LEAVE_SECONDS = 5.0` | ✅ |
| 3 | 自动朝向 | `hud/HudOrientation.kt` 的 `HudAutoOrient`（±44° 边界 / 1.0 s 闸门 / 90°/s / 0.75° 追平）；`settings/HudOrientationSettings.kt` 持久化；平板设置开关；`hud orient manual\|auto` | ✅ |
| 3b | 删菜单图标 / 自动模式藏球 | `renderCollapsedIcon` 与 `HudDeckHit.Icon` 删除；自动模式 `applyHudHubVisibility(false)` + `hudDeckPickVisible(hubPose = null)` | ✅ |
| 4 | hud-1 | `HudLocationPage` + `HudRouteChain`（15 格蛇形、飞船 → 空心环 → 绿点 → 暗灰、第 8 行航点信息） | ✅ |
| 5 | hud-2 | `HudCelestialPage`（星系团文字 / 星系示意 / 行星系对数轨道图 + 点选黄圈 + 右下「锁定」/ 已登陆天体示意） | ✅（图为页内矢量示意） |
| 6 | hud-3 | `HudFlightPage`（载具名 + 速度 / 距目标 1 Hz，无目标 `-`） | ✅ |
| 7 | hud-4 | `HudInventoryPage` + `HudInventory.kt`；舱内 5 件 / 天体表面 3 件；平板真实显隐 | ⚠️ 其余只记状态（见 §3） |

版面：类型化 `HudPage`、`MAX_LINE_COUNT = 8`、贴图 640×512、仰角 ±15°（中央净空 17.2°）。

## 2. 关键文件

| 文件 | 作用 |
| --- | --- |
| `hud/HudDeckRuntime.kt` | 每槽位开合状态机（取代 `HudDeckAutoCollapse`） |
| `hud/HudOrientation.kt` | `HudDeckSpan` / `HudAutoOrient` / `hudGazeInsideDeckSpan` |
| `hud/HudDeckPage.kt` | 四类页面 + `HudPanelContent` + `describe()` |
| `hud/HudLocation.kt` · `HudRouteChain.kt` | hud-1 文本与航线链 |
| `hud/HudCelestial.kt` | hud-2 页面与 `HudSystemDiagramLayout` |
| `hud/HudInventory.kt` | hud-4 语境 / 物品 / 行布局 |
| `settings/HudOrientationSettings.kt` | 朝向模式持久化（`hud.orientation_mode`） |
| `tablet/PortholeEditorHost.kt` | `buildHudContents` / `advanceHudPointer` / `applyHudAutoOrient` / `toggleHudInventoryItem` / `lockHudBodyAndClearRoute` |
| `test/.../hud/HudAutoOrientTest.kt` | 自动朝向 8 例 |

## 3. 未完成工作

1. **hud-4 实体显隐**：星图沙盘 / 驾驶组件三件套 / 舱内门 / 望远镜都没有对外 `setVisible` 入口
   （`CabinPortalRig.setVisible` 会被每帧摆位覆盖；`StarMapSandboxHost` 没有面板显隐 API）。
   接线前要先在各模块加"整件显隐"能力 + 默认降级。
2. **hud-4 动画与放置**：抛物线虚影、红/绿合法性、望远镜贴墙约束、化网格消散动画（用户允许延后）。
3. **hud-2 的"3D 建模"**：现在是页内矢量示意，未复用 `galaxy` 包点云模型。
4. **真机**：注视展开、5 s 保留、±44° 边界、90°/s、0.75° 追平均未实测。

## 4. 复测清单

| 手段 | 判据 |
| --- | --- |
| `.\gradlew.bat :app:testDebugUnitTest` | 0 失败（本轮基线：5013 例 / 0 失败 / 1 跳过，含 `HudAutoOrientTest` 8 例） |
| `hud orient auto` → 转头 | 日志出现整组方位变化；`hud status` 的 `朝向=自动` / `跟随=` 正确切换 |
| `hud orient manual` | 中央球重新可见；`hud status` 的球命中可用 |
| 注视图面板后移开 | 5 s 后该块 `HUD 自动收起（视线离开 5 s）: hud-N`，其余块不受影响 |
| `hud ray <方位> <仰角>` | 命中 `hud-1..hud-4` 时 `hud status` 的 `hud-N=` 与 `落点=` 对应 |
| 平板设置页 | 切换朝向模式后重启仍保持 |

## 5. 注意事项

- **`nominalHudPanels` 与 `hudVisiblePanels` 的分工不能混**：展开槽位用标称矩形（否则收起的块叫不回来），
  行内交互只用本帧可见几何（否则会点到看不见的字）。
- **自动模式必须同时关掉球的命中**：只 `setVisible(false)` 不够，`hubPos = null` 才是"不可交互"。
- **不要再引入整组开合布尔**：每块一个 `HudDeckRuntime` 状态，别在宿主里加 `allExpanded`。

## 6. 索引与文档

- `docs/changes/2026-12-03-hud-four-screens-pages-and-auto-orient.md`（修改报告）
- `docs/design/navigation-hud.md` §5（现行设计已改）
- `docs/glossary.md` §5 / §16（名词口径已改）
- `docs/index/`：新增文件探针 + `python tools/index/build_index.py --check` 通过
