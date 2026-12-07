# 修改报告：HUD 四屏编号、单屏注视展开、整组自动朝向与四页内容重做

- 日期：2026-12-03
- 触发：用户需求（本轮会话原文，见 [`../requirements/notes-2026-12-03.md`](../requirements/notes-2026-12-03.md)）
- 影响面：需求 · 设计 · 代码（`hud/` · `settings/` · `debug/command/` · `tablet/PortholeEditorHost.kt`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计 | 四块面板按内容命名（`NAVIGATION` / `FLIGHT` / `CELESTIAL` / `AUXILIARY`），日志写内容名 | 按**位置**编号 `hud-1`（左上）/ `hud-2`（左下）/ `hud-3`（右上）/ `hud-4`（右下），`HudPanelSlot.hudId` 是唯一编号口径；内容按编号重新分配 | 用户原文第 1 条 |
| 2 | 设计 | 四块面板**同时**展开 / 收起；视线离开四块 3.0 s 整组收起；收起后显示 3.0° 图标，点图标或面板原位展开 | **单屏**注视展开：视线落在哪一槽位就展开那一块；该槽位视线离开满 **5.0 s** 才收起；**删除收起态图标**，面板原位（槽位标称矩形）仍可把面板叫回来 | 用户原文第 2 条 |
| 3 | 新增 | 整组方位只能由中央球手动拖动 | 新增**自动朝向**模式（平板设置切换、持久化）：视线落在整组左右边界（±44°）内方位不变；偏出边界**超过 1.0 s** 后整组以 **90°/s** 追随视线，追到中心与视线差 ≤ **0.75°** 即停，之后再偏出才重新触发 | 用户原文第 3 条 |
| 4 | 设计 | 中央球是唯一把手，收起后由图标承担入口 | 中央球**删除菜单图标样式**，只保留径向渐变球；**自动模式下球隐藏**（逻辑上仍存在但不可抓、不可指、不参与命中） | 用户原文第 3 条 |
| 5 | 设计 | 每块面板统一"标题 + 最多 4 行读数"，槽位各自固定一段文本 | 内容包括**类型化页面**：`HudLocationPage`（hud-1）/ `HudCelestialPage`（hud-2）/ `HudFlightPage`（hud-3）/ `HudInventoryPage`（hud-4）；行数上限 **8 行**，贴图 **640×512** | 用户原文第 4–7 条 |
| 6 | 设计 | 面板高度 7.2°（288 px）、上排 +14° / 下排 −14° | 面板高度 **12.8°**（512 px），仰角改 **+15° / −15°**，中央上下净空保持 **17.2°**（内侧边缘 8.6° > 8.0° 判据） | 8 行排版放不下，见 §2.2 |
| 7 | 新增 | hud-1 只有"锁定目标 + 本系行星行" | hud-1 = 位置链 / 经纬度 / 目标链 / 目标经纬度 / 3 行蛇形航线链（每行 5 格）/ 第 8 行航点信息 | 用户原文第 4 条 |
| 8 | 新增 | hud-2 只有"最近天体 + 干扰锥" | hud-2 = 所在层级整页：星系团文字 / 星系 3D 示意 + 名称 / 行星系轨道示意图（对数半径）+ 点选定圈 + 右下「锁定」按钮 / 已登陆天体的 3D 示意 + 名称 | 用户原文第 5 条 |
| 9 | 新增 | hud-3 = 档位 + 速度 + 越界档 + 航线进度 | hud-3 = 载具名 + 当前速度（第 1 行）+ 距目标剩余距离（第 2 行，1 Hz 刷新，无目标 `-`）；第 3–8 行留空 | 用户原文第 6 条 |
| 10 | 新增 | hud-4 = 本系概况 + 跳过 + 结束 | hud-4 = 物品召唤 / 收起清单，按语境切换两组（舱内 5 件 / 天体表面 3 件），点行切换放出 / 收起 | 用户原文第 7 条 |
| 11 | 代码 | `HudDeckAutoCollapse`（整组 3 s）/ `HudHoldDwell` | 删除，改 `HudDeckRuntime`（每槽位独立开合状态机：`portalOf(slot)` / `lookAt(slot, now)` / `advance(now)`）；`HudOrientation` 里新增 `HudAutoOrient` 纯状态机 | 第 2、3 条 |
| 12 | 调试 | `hud auto-collapse` 等整组开合调试字 | 新增 `hud orient manual\|auto`（`DebugCommand.SetHudOrientationAuto`）；`hud status` 增 `朝向=` / `跟随=` / 各槽位开合读法 | 自动朝向需要不依赖手势的验收出口（KB C13） |
| 13 | 未做（明确） | — | hud-4 的"抛物线虚影放置 / 红绿合法性 / 望远镜贴墙约束 / 物品化网格消散动画"以及**除平板外**物品的真实实体显隐**本轮不接线**（见 §5 未决问题） | 用户允许动画延后；实体显隐另需各模块的 `setVisible` 入口 |

## 2. 每条变更的展开

### 2.1 编号取代内容命名

- **原来的设计**：`HudPanelSlot` 四个常量叫 `NAVIGATION` / `FLIGHT` / `CELESTIAL` / `AUXILIARY`，
  面板标题写 `NAV / FLY / SKY / AUX`（见 `docs/design/navigation-hud.md` §5.1、§5.3 旧表）。
  日志里说"左下的飞行块"，需求里说"左下那块"，两边对不上。
- **新的设计**：编号是**位置**，不是内容。用户原文第 1 条把四块固定成
  左上 `hud-1` / 左下 `hud-2` / 右上 `hud-3` / 右下 `hud-4`；
  `HudPanelSlot.hudId` 是唯一编号口径（日志、`hud status`、需求文档都用它）。
  内容按编号分配：hud-1 位置/目标/航线，hud-2 天文结构，hud-3 载具状态，hud-4 物品。
- **为什么改**：编号稳定、内容会变。用户后续需求直接写"hud-1 的第 8 行"，
  用内容命名就每次都要翻译一遍。
- **影响**：`HudPanelSlot` 常量名、面板标题、`hud status` 回执、全部 HUD 单测；
  `HudDeckContent.kt` 的旧"行列表"模型被 `HudDeckPage.kt` 的类型化页面取代。
- **没覆盖的**：编号只是显示与日志口径；物理槽位（左/右 × 上/下）仍是几何事实，不改。

### 2.2 单屏视线展开 + 5 s 保留

- **原来的设计**：`HudDeckAutoCollapse` 按"四块是否都被指过"做整组收起，3.0 s；
  收起后中央球位置显示 3.0° 图标（`HudDeckHit.Icon`），点图标或面板原位展开。
- **新的设计**：
  - `HudDeckRuntime` 为每个槽位维护 `HudDeckPortal`（沿用传送门滑入/滑出动画）、
    `expanded` 与 `lastSeenSeconds`。
  - 每帧把指针命中的槽位交给 `lookAt(slot, nowSeconds)`：**只展开这一块**并刷新它的计时。
  - `advance(nowSeconds)` 把"视线离开 ≥ `HUD_DECK_LEAVE_SECONDS`（5.0 s）"的槽位收起，
    返回被收起的槽位供日志。
  - 视线命中的是**槽位标称矩形**（`nominalHudPanels`），不是本帧可见面板：
    否则面板收起后会被判定成"看不见"，永远展不开。
  - **删除图标**：`HudPageHit` 里不再有 `Icon` / `CollapsedPanel`；面板原位矩形仍算命中，
    所以"看着空位能叫回来"这条没丢。
- **为什么改**：用户原文"看向哪一个，则单独展开那一个，移开视线后继续保持 5 秒再收起"。
  整组收起的副作用是"看 hud-1 时另外三块也在闪"，画面中央一直有东西在动。
- **影响**：`hud/HudDeckRuntime.kt`（新）、`hud/HudDeckInput.kt`（删旧类）、
  `PortholeEditorHost.advanceHudPointer`（单一入口）、`HudDeckInputTest`。
- **没覆盖的**：4 块同时"展开但视线不在任何块"不会发生（每块独立计时），
  所以不再需要"整组回滞"；原本"指着中央球不算离开"的规则随图标一起删除。

### 2.3 整组自动朝向（±44° 边界、1 s 闸门、90°/s、0.75° 追平）

- **原来的设计**：整组方位只由中央球拖动或 `hud azimuth` 写（`docs/design/navigation-hud.md` §5.2）。
- **新的设计**（`hud/HudOrientation.kt`）：
  - 边界 = 槽位偏角 `AZIMUTH_DEGREES`(36°) + 半个面板张角 `PANEL_WIDTH_DEGREES/2`(8°) = **±44°**，
    正好是"收起 / 展开的两条外侧竖线"之间的范围（用户原话）。
  - 视线角与整组方位角都折回 `(-180, 180]` 后比较**角差**，不比较 `left <= gaze <= right`：
    整组在 170°、视线 −170° 时真实角差只有 20°，直接比区间会在转身时判反。
  - 偏出边界**连续 1.0 s** 才进入跟随；进入跟随本帧就转一步，不空等一帧。
  - 跟随中**只有追平才结束**（角差 ≤ 0.75°）。理由：一进边界就停，会在离中心还差 44° 时停住，
    永远追不到"中心落在正前方"。
  - 角速度固定 **90°/s**（可解释、可单测），不用指数阻尼（永远差一点，"什么时候算追平"靠猜）。
  - 手动模式（`enabled = false`）调 `reset()`，不产生任何写值；切模式时计时清零。
- **为什么改**：用户原文第 3 条；手动拖球在长航段里是纯负担。
- **影响**：`hud/HudOrientation.kt`（新增 `HudDeckSpan` / `HudAutoOrient`）、
  `settings/HudOrientationSettings.kt`（持久化 + 平板设置开关）、
  `PortholeEditorHost.applyHudAutoOrient`、`debug/command` 的 `hud orient`。
- **没覆盖的**：仰角不跟随（面板按"相对眼睛的仰角"固定摆位）；跟随时中央球隐藏，
  所以"跟随中抓球"这个组合不存在。

### 2.4 中央球：只留球体，自动模式隐藏

- **原来的设计**：球是唯一把手；球的位置也是收起态图标的位置（两套贴图叠在同一处）。
- **新的设计**：`renderCollapsedIcon` 与图标命中整条链路删除，只留 128² 径向渐变球；
  `applyHudHubVisibility` 在自动模式把球 `setVisible(false)`，同时 `hudDeckPickVisible`
  传 `hubPose = null` —— **看不见的球也不能抓、不能挡住对面板的指向**。
- **为什么改**：用户原文"删除菜单图标""自动朝向模式下中心球显示隐藏，但是逻辑上存在，
  且用户无法持有和主动交互"。
- **影响**：`HudDeckRasterizer.renderCollapsedIcon` 删除、`HudDeckHit.Icon` 删除、
  `HudDeckSpecTest` 的图标用例删除、`HudDeckInputTest` 的图标注视用例删除。
- **没覆盖的**：手动模式下球与面板各自的显隐规则不变（面板收起时球仍显示，
  它是手动模式的唯一把手）。

### 2.5 类型化页面与 8 行 / 512 px 版面

- **原来的设计**：`HudDeckContent` = 标题 + `List<HudPanelLine>`，每块最多 4 行；
  行内容与槽位绑死。
- **新的设计**：
  - `HudPage`（sealed）四个实现，`equals` 即"要不要重传贴图"的判据；
    渲染按页面类型分派（光栅化里的 `when (page)`），不在命中或状态里写 `when (slot)`。
  - `HudDeckLayout.MAX_LINE_COUNT = 8`，`PANEL_TEXTURE_HEIGHT_PX = 512`
    （`50 + 8 × 57 = 506`，余 6 px）。
  - 高度由贴图宽高比派生（`PANEL_HEIGHT_DEGREES`），不另写常量。
- **为什么改**：hud-1 要 8 行、hud-2 要画图、hud-4 要按钮行；统一成"行列表"会逼出按槽位分支。
- **影响**：`hud/HudDeckPage.kt`、`HudLocation.kt`、`HudCelestial.kt`、`HudRouteChain.kt`、
  `HudInventory.kt`、`HudDeckRasterizer.kt`、`HudDeckLayout.kt`、`HudDeckSpec.kt`、
  `HudDeckSpecTest` / `HudDeckContentTest`。
- **没覆盖的**：hud-2 的星系 / 天体"3D 建模"目前是**页内矢量示意**（星系盘 + 核球 +
  旋臂弧线 / 天体带明暗与环带），不是复用 `galaxy` 包的点云模型（见 §5）。

### 2.6 仰角 ±15° 的取舍

- **原来的设计**：±14°，面板高 7.2°，中央上下净空 20.8°。
- **新的设计**：面板高 12.8° 后 ±14° 只剩 7.6° 净空，低于"中央至少留 8°"这条既有判据，
  所以上下各外移 1° 到 ±15°，净空回到 17.2°（内侧边缘 8.6°）。
- **为什么改**：不为了塞 8 行牺牲前方视野；两条原则里"画面不挡中央"优先于"面板更靠近视线中心"。
- **影响**：`HudDeckSpec.ELEVATION_TOP_DEGREES` / `ELEVATION_BOTTOM_DEGREES`、
  `HudDeckSpecTest.中央必须留出前方视野的净空`。
- **没覆盖的**：再往上就要明显抬头，判定为不可接受；8 行是目前上限。

### 2.7 hud-1：位置 / 目标 / 蛇形航线链

- **新的设计**：
  - 行 1–2：`星系团/星系/行星系/天体` + 经纬度。缺级与缺坐标一律 `-`
    （`hudEmptyChainText()` 给 `-/-/-/-`），**不留空行**：行号与命中带一一对应。
  - 行 3–4：瞄准目标同格式；目标经纬度**不用当前位置冒充**（跃迁目标不带落点）⇒ 恒 `-`。
    颜色：未锁定主色黄，`targetEmphasis = LOCKED` 转绿。
  - 行 5–7：`HudRouteChain` 蛇形排布，每行 5 格、共 15 格。
    第一格是星图飞船标志（`SHIP`），其后第一个航点是**空心圆环**（`NEXT`，当前锁定目标），
    更远的是实心绿点（`AHEAD`），已过 / 已跳过的是暗淡灰（`PASSED`）。
    偶数行从左到右、奇数行从右到左，折线垂直向下衔接（公交车式）。
    超过 15 格按"飞船附近"截窗（`SHIP_LOOK_BACK_SLOTS = 2`）。
    航线跑完（`finished`）⇒ `null` ⇒ 第 5–7 行留空（用户"抵达最后一个航点时航线清除"）。
  - 行 8：指着某个航点时显示 `星系团/星系/…`（`hudWaypointChainText`）。
- **影响**：`HudRouteChain.kt`、`HudLocation.kt`、`PortholeEditorHost.buildHudContents` /
  `advanceHudPointer`（`hudHoveredWaypointIndex`）、`HudDeckContentTest` / `HudRouteReadoutTest`。
- **没覆盖的**：虚线本身由光栅化按"当前目标格"逐段画；"经过的航点变灰"用的是 `PASSED` 色阶，
  不做渐变动画。

### 2.8 hud-2：所在层级整页 + 点选定圈 + 锁定按钮

- **新的设计**（`hud/HudCelestial.kt`）：
  - 档位判定优先级：**已登陆天体** ⇒ 天体页；否则按层级从细到粗（行星系 → 星系 → 星系团）。
  - 星系团：纯文字天文资料（成员数 / 形态 / 距离等信息）。
  - 星系：星系类型矢量示意（盘 + 核球 + 旋臂弧）+ 名称。
  - 行星系：`HudSystemDiagramLayout` 轨道图，半径取 **对数压缩**（`MIN_RADIUS_U 0.075` → `MAX_RADIUS_U 0.295`），
    不要求真实比例；天体按半长轴排序摆位。
  - 点选天体：黄色选择圈（`SELECT_RING_U 0.026`）+ 名称；右下角出现「锁定」按钮
    （`u ∈ [0.63, 0.95]`、`v ∈ [0.855, 0.955]`）。
  - 点「锁定」：`lockHudBodyAndClearRoute` —— 停掉在跑的航线、清空草稿航线、锁定该天体；
    圈与按钮随即转绿。
- **影响**：`HudCelestial.kt`、`PortholeEditorHost`（`hudSelectedBodyIndex` / `hudSelectedBodyOwnerName` /
  `lockHudBodyAndClearRoute`）、`HudPageHit.CelestialBody` / `LockButton`、`HudDeckContentTest`。
- **没覆盖的**：星系"3D 建模"是页内矢量示意而不是 `galaxy` 包点云模型；
  天体页的"3D 建模"同理（用带明暗与环带的球面示意）。

### 2.9 hud-3：两行读数

- **新的设计**：第 1 行载具名 + 当前速度（`telemetry.speedReadout`，目前只有飞船）；
  第 2 行距目标剩余距离，**1 Hz** 刷新（`HUD_TARGET_DISTANCE_REFRESH_NANOS`），
  无目标写 `-`；第 3–8 行留空。
- **影响**：`HudFlightPage`、`PortholeEditorHost`（`hudTargetDistanceText` / `hudTargetDistanceRefreshedNanos`）。
- **没覆盖的**：天体表面载具本轮只有飞船一种，接口按"载具名 + 速度"预留。

### 2.10 hud-4：物品清单（状态机已接线，实体显隐部分未接线）

- **新的设计**：
  - 语境由 `surfaceHandover.isActive` 判：舱内 `SHIP_CABIN`（平板 / 星图 / 驾驶组件 / 传送门 / 望远镜），
    天体表面 `BODY_SURFACE`（平板 / 传送门 / 行星飞行器）。
  - 行布局 `HudInventoryLayout`（最多 5 行），点行 → `HudPageHit.InventoryRow` →
    `toggleHudInventoryItem`。
  - 平板走 `setTabletVisible`（真实显隐：召唤到眼前 / 搬到视野外）。
  - 其余物品目前只记 `hudDeployedItems` 状态并写日志（见 §5 未决问题 1）。
- **影响**：`HudInventory.kt`、`HudInventoryPage`、`HudPageHit.InventoryRow`、`PortholeEditorHost`。
- **没覆盖的**：抛物线虚影、红/绿合法性、望远镜贴墙、化网格消散动画、除平板外的实体显隐 —— 全未做。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`design/navigation-hud.md`](../design/navigation-hud.md) | §5 全面改写为四屏编号 / 单屏展开 / 自动朝向 / 类型化页面 / 现行参数 |
| [`glossary.md`](../glossary.md) | §5 增加 `hud-1..hud-4`、单屏展开、整组自动朝向、航线链、类型化页面；删除"收起态图标"，中央球定义补"自动模式隐藏" |
| [`changes/README.md`](../changes/README.md) | 追加本报告一行 |
| [`handover/2026-12-03-hud-four-screens.md`](../handover/2026-12-03-hud-four-screens.md) | 本轮交接（做了什么 / 剩什么 / 复测清单） |
| `docs/index/` | 新增文件与符号的探针（`hud/HudDeckRuntime.kt`、`HudDeckPage.kt`、`HudRouteChain.kt`、`HudInventory.kt`、`HudLocation.kt`、`HudCelestial.kt`、`settings/HudOrientationSettings.kt`）；`--check` 通过 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `.\gradlew.bat :app:testDebugUnitTest` | **5013 例 / 0 失败 / 1 跳过**（含新增 `HudAutoOrientTest` 8 例、`HudDeckInputTest` 每槽位 5 s 用例、`HudDeckContentTest` 蛇形航线 / 占位符 / 锁定按钮用例） | `模拟器已验证`（JVM） |
| `hud orient manual\|auto` 解析 | `DebugCommandParserTest` 覆盖 | `模拟器已验证`（JVM） |
| 真机注视 / 手柄射线 | 未验；模拟器只有静态手柄位姿（KB C37），自动朝向可用 `hud ray` / 转头日志判读 | `未验证` |
| hud-2 点选与锁定 | 纯函数与命中判定单测通过；端到端点击未在模拟器取证 | `未验证` |
| hud-4 除平板外的显隐 | 只有状态与日志，无实体显隐 | `未验证`（功能未做） |

## 5. 未决问题

1. **hud-4 除平板外的实体显隐**：星图（贴在舱壁的沙盘面板）、驾驶组件三件套、舱内传送门、
   望远镜都需要各自的显隐入口。现状：`CabinPortalRig.setVisible` 被每帧摆位逻辑覆盖
   （它的注释明确写"不是用来代替分侧呈现"），`StarMapSandboxHost` 没有面板显隐 API，
   `TelescopeAssemblyRig` / `CockpitAssemblyRig` 的根实体没有对外 `setVisible`。
   要接线得先在各自模块里加"整件显隐"这个能力（加接口 + 默认降级），本轮不做。
2. **hud-2 的"3D 建模"**：目前是页内矢量示意。若要复用 `galaxy` 包点云模型，
   需要把模型投影成页内 2D 图（尺寸与帧时预算另算），本轮不做。
3. **hud-1 目标经纬度**：跃迁目标不带落点，所以恒 `-`。若将来目标带落点，只需换 `targetCoordinates` 入参。
4. **真机手感**：±44° 边界、90°/s、5 s 保留、1 s 闸门都是可调常量，真机实测后再定。
