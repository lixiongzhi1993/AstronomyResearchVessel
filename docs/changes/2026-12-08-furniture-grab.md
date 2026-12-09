# 修改报告：星图白桌 / 传送门门框接入 3 s 自锁定整件搬动（R5.6）

- 日期：2026-12-08
- 触发：需求表 R5.6 校对（[`docs/requirements/tasks-2026-12-08-interaction-and-grab.md`](../requirements/tasks-2026-12-08-interaction-and-grab.md)）——
  抓握规范定稿时两件家具只登记了清单条目，「rig 还没把抓握点登记进去」（design 表里是 ⏳ 未接线）
- 影响面：设计（抓握表两行从"未接线"变成"已接线"）· 代码（`interaction` / `tablet` / `starmap` / `portal` / `frame` / `debug`）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求落地 | 三维星图白桌 `starmap` 只在 `GrabCatalog` 里登记，无任何抓握实现 | 3 s 自锁定：贴桌心握拳满 3 s → 整桌（含升高）跟手 → 松手写锚点 + `CabinLayoutStore` | 用户 2026-12-07 R5.6「三维星图白桌…自锁定」 |
| 2 | 需求落地 | 传送门门框 `portal` 同上 | 3 s 自锁定：整门水平平移 + 偏航；拖动期间进移动锁（两侧透明 + 拒绝穿行），松手落位 | 用户 2026-12-07 R5.6「传送门门框…自锁定」 |
| 3 | 设计补充 | 抓握状态机只有"座舱三件套 / 望远镜支架 / 舷窗外框"三份适配 | 新增通用口 `interaction/FurnitureGrabPort` + 一份共享状态机 `tablet/CabinFurnitureGrab` | `modular-decoupling.mdc`：删掉任一家具，另一件与状态机都不必改 |
| 4 | 设计补充 | 无 | 星图桌的拖动**只搬沙盘实体**，控制台背板 / 支臂在松手时才搬（60 Hz 拖动期间不写 2D 面板位置） | 面板是平台 2D 视口，逐帧换位置会抖 |
| 5 | 设计补充 | 无 | 门的拖动**锁定 `floorYM`**（只改水平位置 + 偏航） | 抬起的门没有门槛可踩，穿行判定会给出"穿越空中"的假结论 |
| 6 | 调试通道 | 无 | `furniture status / grab <id\|off> / move <dx> <dy> <dz> / turn <度>` | 模拟器不派发握拳、手位姿是静态占位（KB C37），3 s 计时在产品路径上永远走不完 |

## 2. 每条变更的展开

### 2.1 一份状态机，两件家具（`FurnitureGrabPort` + `CabinFurnitureGrab`）

- **原来的设计**：`docs/design/grab-interaction.md` §4 的表格里，两件家具写"⏳ 清单已登记（旧分类遗留）"，
  下面一行注明"接线时**只加抓握点 + 组合根一行**，不改 `GrabHold` / `GrabCatalog`"。
- **新的设计**：
  - `interaction/FurnitureGrabPort`：`partId` / `available` / `anchorM` / `radiusM` /
    `beginDrag()` / `previewOffset(deltaM, yawRadians)` / `clearPreview()` / `commit(deltaM, yawRadians)`。
  - `tablet/CabinFurnitureGrab`：**唯一**的 3 s 计时（`GrabHold`）、命中判据（手球 ∩ 家具球，多件取球心最近）、
    拖动位移 / 偏航累计、松手提交、调试后门。它不认识任何一件具体家具。
  - 两件家具各自实现端口：`starmap/adapter/StarMapTableGrab`、`portal/adapter/PortalFrameGrab`。
- **为什么这么切**：`GrabHold` 是纯状态机、不知道物体；把"搬一件东西"也做成端口，
  组合根只多一个 `advanceFurnitureGrab()`；删掉传送门（它现在是调试态）星图桌照旧工作。
- **影响**：`PortholeEditorHost` +2 import（两个端口实现）/+1 函数 /+3 `val` 字段；
  `HostBudgetRules` 的数字上调（见 §4）。帧序新增 `FrameStage.FURNITURE_GRAB`。
- **没覆盖的**：手的**姿态**只用来算偏航；没有做"手掌朝向决定整件翻滚"（舷窗外框那一套）。
  桌子是圆桌，绕竖轴转无可见后果；门也只需要偏航。

### 2.2 命中范围

| 家具 | 抓握点 | 半径 | 为什么是这个数 |
| --- | --- | --- | --- |
| 星图白桌 | 沙盘锚点（桌心） | `StarMapSandbox.TABLE_RADIUS_M = 0.34 m` | 手搭在桌沿（离桌心 0.34 m）就算贴住；再往里是球的地盘（球上握拳是星图自己的手势） |
| 传送门 | 门心高度 = `floorYM + FRAME_OUTER_HEIGHT_M/2` | `FRAME_OUTER_WIDTH_M/2 = 0.85 m` | 覆盖整个门框外沿；代价是门洞正中握拳也算"贴着"，但穿门只要 ~0.3 s，攒不满 3 s |

### 2.3 拖动与提交分成两段

- 拖动：`previewOffset` **只写实体变换**。
  - 星图桌：`StarMapSandboxHost.previewAnchorStageM`（只搬沙盘根；控制台留在原地）。
  - 门：`CabinPortalRig.place` + `setMoving(true)`；位移 < 2 cm 且偏航 < 2° 的帧跳过写入
    （`PortalDoorRig.place` 每次都写 ECS 并打日志，60 Hz 全量会把日志冲掉）。
- 松手：`commit` 才写数据 —— 星图桌 `setAnchorOverride`（沙盘 + 控制台一起搬）+ 回调写
  `CabinLayoutStore.saveStarMap`；门 `place` + `setMoving(false, "门框落位")`。
- 星图桌有高度下限 `0.45 m`：再低整张桌子穿进地板，抓握点也沉到地面以下。
  低于下限时写回原位并记 `Log.w`（**不静默丢弃**）。

### 2.4 传送门目前的可用性（必须写明）

2026-12-06 的决定「去掉直立矩形传送门，退化到地面圆形出舱盖」让**门本身退出了产品路径**
（`PortholeEditorHost.advanceCabinDoor()` 首行 `if (!DEBUG_CABIN_DOOR) return`）。
所以本报告的传送门部分：

- 代码已接线（门存在时 `available = pose != null && !isMoving`，抓握 / 平移 / 偏航 / 落位全部可走）；
- **只有在 `DEBUG_CABIN_DOOR = true` 时才有门可抓**，模拟器 / 真机都还没跑过这一段；
- 验证档位只能是 `未验证`（见 §4）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/grab-interaction.md` §4 | 两行从 ⏳ 改成 ✅，补上实现位置与两条行为细节（沙盘 / 控制台分开搬、门锁定 `floorYM`） |
| `docs/requirements/tasks-2026-12-08-interaction-and-grab.md` | R5.6 行状态改成 ✅ + 实现指针 |
| `docs/changes/README.md` | 本文件一行索引 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `CabinFurnitureGrabTest`（11 例） | 3 s 才抓起 / 手移开重新计时 / 跟手位移 / 松手提交 / 丢帧保持 / 不可抓不命中 / 多件取最近 / 手腕偏航 90° / 手竖直不做旋转 / 调试后门 / 取消写回 —— 全绿 | JVM 已验证 |
| `DebugCommandFurnitureParseTest`（5 例） | `status` / `grab <id\|off>` / `move` 三分量 / `turn` / 未知子命令拒绝 —— 全绿 | JVM 已验证 |
| `:app:testDebugUnitTest` 全量 | 648 套 / 6 006 例 0 失败（新增 16 例） | JVM 已验证 |
| `HostBudgetTest` | import 662 → **664**、函数 528 → **529**（已写理由：两条 import 是两个端口实现，一个函数必须复用 `sampleCabinHand()` 的单帧缓存与 `cabinFistKeys`） | JVM 已验证 |
| 模拟器：星图桌抓 / 拖 / 落位 | **未做**（需要先把星图从 hud-4 放出，再走 `furniture` 后门） | 未验证 |
| 模拟器 / 真机：门框抓 / 拖 / 落位 | **未做**（门在 `DEBUG_CABIN_DOOR = false` 下不存在） | 未验证 |

## 5. 未决问题

1. **门框该不该回到产品路径**：`portal` 部位现在只有调试态能用。若确认要保留"抓门框搬门"这件事，
   需要先决定门本身回归产品（那会与地面圆盖出舱冲突）。
2. **星图桌与球的手势边界**：桌心到桌面之上是球的地盘，但球的抓握球（半径 0.34 m）与
   球手势（手柄 / 手在球上移动）在 0.34–0.40 m 这一圈可能同时响应。模拟器验不了手感。
3. **家具与其它即时抓握的仲裁**：目前只按"注册顺序 + 距离"取最近家具；与平板 / 舷窗玻璃 /
   望远镜镜筒之间没有显式互斥（它们在同一只手上时靠几何上不重叠来避免）。真机若出现
   "抓桌子时平板也跟手"，需要加一层"当帧唯一抓握者"仲裁。
