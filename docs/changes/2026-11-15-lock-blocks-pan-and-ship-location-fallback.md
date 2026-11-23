# 修改报告：锁定后禁止拖动星图；飞船位置按三级降级解析

- 日期：2026-11-15
- 触发：用户拍板（同一轮里由"定位 ≡ 手动移动"引出的两处不一致）
- 影响面：需求 · 设计 · 代码（`starmap`、`tablet`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求确认 | 锁定后「缩放 / 定位 / 复位」不可用，但**手动拖动星图仍可移动焦点** | 锁定后**平移也禁用**；旋转仍可用（绕焦点转，目标仍在圈里） | 用户 2026-11-15 拍板（选项「禁用拖拽」） |
| 2 | 需求确认 | 飞船位置只取"最深一级 id"，`systemId` 解析不到就 `null` | 按 **行星系 → 星系 → 星系团** 依次试，取第一个能解析的 | 用户 2026-11-15 拍板（选项「降级解析」） |
| 3 | 实现 | `StarMapControls.pan` 不看锁定 | 锁定时空操作 + 提示；新增 `canPan`；面板平移盘锁定后不吞拖拽、盘面写「已锁定」 | 第 1 条 |
| 4 | 实现 | `advanceStarMap` 只喂 `systemId ?: galaxyId ?: clusterId` | 新增纯函数 `StarMapTargets.positionOfLocation` + `StarMapSandboxHost.shipChartPositionOf` | 第 2 条 |

## 2. 每条变更的展开

### 2.1 锁定后禁止拖动星图

- **原来的设计**：锁定期间「锁定后禁止缩放」只覆盖了缩放按钮与「定位」「复位」；
  左下平移盘的拖拽直接调 `StarMapControls.pan`，那里**没有**锁定判断，所以焦点照样能移。
  但 `locateShip` 的注释里写的理由是"锁定状态下移动星图会让锁的目标和圈错位"—— 同一个理由对拖拽同样成立。
- **新的设计**：
  - `StarMapControls.pan` 锁定时返回原视角 + `已锁定 <名字>，先解锁才能移动星图`；
  - 新增 `canPan = !isLocked`，与 `canZoom` / `canLocateShip` / `canReset` 同一口径；
  - 面板 `PanPad(host, enabled)`：`enabled = false` 时不装拖拽（不白吞手势），盘面字从「移动」变「已锁定」；
  - `StarMapSandboxHost.panBy` 区分"view 没变"与"焦点变了"两种情况，锁定时把提示写进 `status`，
    不再误写成 `焦点 …`；
  - **旋转不受限制**：`orbit` 绕焦点转，锁定目标与瞄准圈的关系不变。
- **为什么改**：用户拍板；把"锁定的含义"收到一句话 —— 锁定期内所有移动焦点的操作都不可用。
- **影响**：`StarMapControls.pan` / `canPan`、`StarMapTabletPanel.PanPad`、`StarMapSandboxHost.panBy`。
- **没覆盖的**：`starmap orbit` / 面板旋转轮仍可用（刻意）；锁定期间的平移没有"排队到解锁后补做"，玩家得重拖一次。

### 2.2 飞船位置按三级降级解析

- **原来的设计**：`advanceStarMap` 取 `location.systemId ?: location.galaxyId ?: location.clusterId` 中**最深**的一个，
  再交给 `StarMapTargets.positionOf`。注释写着"`null`（团外深空 / 星表认不出）→ 标记隐藏，不要退到原点"。
- **问题**：`?:` 只在 id 为 `null` 时降级，**不处理"id 存在但星图认不出"**。开局
  `location = WarpLocation(galaxyId = "galaxy:Milky Way", systemId = "Sol")`，
  `"Sol"` 不在星图里（`positionOf` 只认 `chart:group/…` 与 `galaxy:Milky Way`），
  于是 `null` ⇒ 飞船标记开局永远不出现，尽管"我在银河系"完全能解析。
- **新的设计**：`StarMapTargets.positionOfLocation(location, catalog)` 按
  **行星系 → 星系 → 星系团** 依次做**真解析**，取第一个成功的；三级都失败才返回 `null`。
  这不是"退到原点"：每一级都走 `positionOf`，原点只是 `galaxy:Milky Way` 的解析结果。
- **为什么改**：用户拍板；开局标记应当落在银河系位置。
- **影响**：`StarMapTargets.positionOfLocation`（新）、`StarMapSandboxHost.shipChartPositionOf`（新）、
  `PortholeEditorHost.advanceStarMap`。
- **没覆盖的**：`"Sol"` 仍然不能精确到太阳系在星图上的位置（星表没有太阳系坐标），标记落在银河系原点 —— 这是现有数据的上限。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [docs/design/navigation.md](../design/navigation.md) §2.5 | 「瞄准圈」行补"锁定后禁止缩放 / 平移 / 定位 / 复位，旋转仍可用"；新增「飞船位置解析」行 |
| [docs/requirements/notes-2026-11-15.md](../requirements/notes-2026-11-15.md) | 两条已拍板需求 |
| [docs/handover/handoff-2026-11-15.md](../handover/handoff-2026-11-15.md) | 变更表与未决项更新 |
| [docs/changes/README.md](README.md) | 索引加本报告一行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:testDebugUnitTest --tests "com.spacetraveler.starmap.*"` | 通过 | JVM 已验证 |
| 新增 `锁定后不能平移星图` | 锁定：`pan` 后视角逐字段不变、提示含"解锁"、`canPan=false`；`orbit` 仍生效；未锁定时 `pan` 照常生效 | JVM 已验证 |
| 新增 `飞船位置在行星系解析不到时降到星系` | `systemId="Sol"` + `galaxyId="galaxy:Milky Way"` ⇒ 解析到原点（不是 null） | JVM 已验证 |
| 新增 `行星系能解析时用行星系位置` | 三级都给了 id 时取行星系（群中心 + 光点偏移），不降级 | JVM 已验证 |
| 新增 `三级都解析不到时返回 null` | 空 `WarpLocation` 与只有 `cluster:Abell 1656` 时都是 `null`（不拿原点顶替） | JVM 已验证 |
| 全量 `:app:testDebugUnitTest` | **172 套 / 1668 例 / 0 失败** | JVM 已验证 |
| `python tools/index/build_index.py --check` | 重生成后退出码 0 | 工具已验证 |
| 模拟器装包进 Stage：开局 `starmap status` | `壳不透明度=1.00`、`点云 可见=false`、`飞船 可见=false`；`starmap view 12000` 后 `壳不透明度=0.00`、`点云 可见=true`、**`飞船 可见=true`（缩放=0.007）** | 模拟器已验证（降级解析：开局位置解析到银河系原点，否则放大后仍会是 `false`） |
| 模拟器：锁定后的平移 | **未点过面板** —— 没有 `starmap pan` 调试入口，规则由 JVM 锁 + 面板 `enabled` 保证 | 未验证 |

## 5. 未决问题

1. 锁定后「拖动星图」的**视觉反馈**只有盘面文字变「已锁定」，没有动效或震动提示；
   真机上玩家是否会误以为卡死，要人眼判断。
2. 开局标记落到银河系原点之后，壳不透明时它仍按另一条规则不画（见
   [同日报告](2026-11-15-locate-keeps-radius-and-shell-visibility.md)）——
   所以"开局看得见标记"要到壳半透明/隐藏的状态才成立。
