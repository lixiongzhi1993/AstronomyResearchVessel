# 修改报告：星图搜索（全表 38 053 群）+ 书签 / 最近访问 + 距离与 ETA

- 日期：2026-11-23
- 触发：缺口 #20（`P3-C4`，见 [`plans/2026-11-22-gap-closure-plan.md`](../plans/2026-11-22-gap-closure-plan.md)）
- 影响面：需求 · 设计 · 代码（`starmap` / `tablet/navigation` / `tablet` / `debug/command`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求实现 | 星图上的光点"看得见、搜不到"：目标表只抽样展开 800 群 | 搜索查**全量** `ChartCatalog`（38 053 群），命中群 / 中心星系 / 前 8 个行星系；锁定前按需补表 | 缺口 #20；负责人 2026-11-23 选定「数字键盘 + 平板导航页」 |
| 2 | 设计新增 | 平板导航页只有「当前锁定 / 航线 / 本系天体」 | 新增「星图搜索」区：0–9 数字键盘 + 候选行 + 书签 + 最近访问 + 反馈行 | 同上（用户选 `keypad` + `tablet_persist`） |
| 3 | 设计新增 | 书签 / 历史无落盘 | `SharedPreferences("starmap_nav")` 两个键：书签 32 条、最近访问 16 条；重启保留 | 与 `RoutePlanStore` 同一套存档纪律 |
| 4 | 设计新增 | 星图目标没有距离 / 耗时读数 | 每行 `距离 · ETA`：距离复用 `formatLightYearDistance`；ETA = 起跳开销 + 距离 ÷ 该档最高速 | HUD 与星图必须同一套量级词 |
| 5 | 调试通道 | 无 | `starmap search <查询>` / `starmap lock <id\|PGC>` / `starmap bookmark <id\|PGC>` / `starmap nav` / `starmap history clear` | 平板数字键盘无法被 adb 驱动，验收必须能一条命令验完 |

## 2. 每条变更的展开

### 2.1 搜索为什么必须查星表，而不是查目标表

- **原来的设计**：`ChartUniverse.expand()` 按距离分层抽样 800 群 × 10 条 = 8 000 条 `WarpTarget`
  （`CLUSTER_BUDGET = 800`，`SYSTEMS_PER_GROUP = 8`）。星图沙盘上画的是 `ChartCatalog` 的全部 38 053 个光点，
  瞄准圈能咬住任何一个，列表却只能搜到抽中的那 800 个。
- **新的设计**：`StarMapSearch.search(catalog, query)` 直接遍历 `ChartCatalog.groups`：
  - 完整 id（`chart:group/1014/g0/s4`）→ 恰好那一条；
  - 精确 PGC（`1014` / `PGC 1014`）→ 群 + 中心星系 + 前 8 个行星系（rank 0..9）；
  - PGC 前缀 / 包含（`101` / `014`）→ 只列群（rank 100+），避免候选行被同一群的成员灌满；
  - 写明了 id / 路径却查不到 → **空表**，不退化成"像它的群"。
- **为什么改**：缺口 #20 的验收是"搜一个群名能定位并锁定"，而抽样表之外的目标占 95% 以上。
- **影响**：新增 `starmap/StarMapSearch.kt`；锁定走既有 `lockNavigationTarget`（内部 `registerChartGroupForLock` 按需补表），
  不改 `FlightSession` 的锁定规则。
- **没覆盖的**：不按名称搜（星表里只有 PGC，没有群名）；不支持 `/g1`、`/s8+`（目标表本来就不展开这些层级，
  搜到了也补不进表 —— 宁可说搜不到）。

### 2.2 数字键盘：为什么不是输入框

- **原来的设计**：平板上的 Compose 面板挂在 `AttachmentPanelComponent` 的 3D 四边形上，平台不为它拉起 IME。
- **新的设计**：面板内自绘数字键盘（3×3 + `⌫ / 0 / 清空`），输入状态放在组合根（`PortholeEditorHost.starMapQuery`），
  调试指令与面板按键写同一份状态 —— 否则 adb 验过的路径和玩家按的不是一条。
- **为什么改**：没有外部键盘时 PGC 无法输入；VR 里也不该要求玩家去摸键盘。
- **影响**：`tablet/navigation/StarMapNavSection.kt`（新区）、`NavigationAppScreen.kt`（多 7 个参数）、
  `TabletShell.kt`（接线）。
- **没覆盖的**：不做字母键盘（星表里没有可搜的名称）；键盘不弹系统 IME，也不支持粘贴。

### 2.3 书签 / 最近访问：存什么、不存什么

- **原来的设计**：无。
- **新的设计**：
  - `StarMapTargetList`：有序、去重、有容量上限的纯数据（最近操作的在前；重复收藏 = 移到最前；超容量丢末尾）；
  - 存档整份编成一段文本（`v=1` + `ids=…|…`），**任一条不合法 / 重复 / 超容量就整份作废**；
  - `StarMapNavStore`：`SharedPreferences("starmap_nav")`，`nav.bookmarks` / `nav.history` 两个键，`commit()`；
  - 只存目标 id，**不存锁定 / 航段状态**：重启后不会自动锁定或起飞。
- **为什么改**：负责人 2026-11-23 选 `tablet_persist`（两者都落盘、重启保留）。
- **影响**：`starmap/StarMapTargetList.kt`、`starmap/StarMapNavStore.kt`；`StarMapSearch.isValidId` 收紧 id 形状。
- **没覆盖的**：不做多槽位 / 分组 / 排序编辑；书签满 32 条后新收藏会挤掉最旧一条（无提示，只在反馈行里给数量）。

### 2.4 距离与 ETA 的口径

- **原来的设计**：星图目标只有名字与层级。
- **新的设计**：`StarMapTargetReadouts`：
  - `distanceText = formatLightYearDistance(distanceLightYears)`（与 HUD / 里程表同一份实现）；
  - `ETA = 对齐 0.6 s + 充能 3.0 s + 倒计时 10.0 s + 距离 ÷ ThrottleTier.tierForDistance(距离).maxLightYearsPerSecond`；
  - 起跳开销直接读 `WarpTransit` 常量，不复制数字；
  - 星体目标（恒星 / 行星 / 卫星…）不给 ETA（`—`）：它们的距离不是跃迁航段。
- **为什么改**：缺口 #20 要求"距离与 ETA 读数"。
- **影响**：`starmap/StarMapTargetReadouts.kt`。
- **没覆盖的**：ETA 是**最快到达时间**（满杆、不减速、不含接近段降档）；星表里没有红移 → 速度的换算，
  所以耗时只能由档位速度给，不是天体物理上的"旅行时间"。
- **明确区分**：这不是 `first-principles.mdc` §四禁止的"跳变" —— 它是列表读数，不改变飞船状态；
  真正的跃迁仍由充能 / 倒计时 / 限速逐帧推进。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/navigation.md` | §2.3「窗口 A：航路 / 目标列表」补实现指针（平板导航页星图区） |
| `docs/plans/2026-11-22-gap-closure-plan.md` | `P3-C4` 行改为完成；W3 汇总补 C4 |
| `docs/review/module-gap-audit-2026-11-22.md` | C4 行加 ✅ |
| `docs/requirements/index.md` | W3 已完成列表加 `P3-C4` |
| `docs/index/*` | 新文件 / 新类 / 新函数按 `maintain-index` 重生成 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:compileDebugKotlin` | BUILD SUCCESSFUL | JVM 已验证 |
| `:app:testDebugUnitTest` | **3256 例 / 0 失败**；新增 38 例（`StarMapSearchTest` 14 / `StarMapTargetListTest` 12 / `StarMapTargetReadoutsTest` 7 / `StarMapNavRowsTest` 5） | JVM 已验证 |
| 真表覆盖锁 | 找一个不在 `ChartUniverse.sampleGroups` 的群，按 PGC 搜到其群 + 星系 + 8 个行星系（`搜索覆盖抽样目标表之外的群`） | JVM 已验证 |
| 模拟器 `starmap search 1014` | 命中 10 条（群 / 星系 / s0–s7），距离 `5.2 百万 ly` = 星表 `Dist=1.6 Mpc` × 3.2616e6 ly/Mpc；ETA `约 21 s`（星系团跃迁档 0.699 Mly/s + 13.6 s 开销） | 模拟器已验证 |
| 模拟器 `starmap lock chart:group/1014` | `星图：已锁定 星系群 PGC 1014`；`starmap nav` 出现最近访问 1 条 | 模拟器已验证 |
| 模拟器重启回读 | `starmap bookmark 1014` → `force-stop` + 带 extra 冷启 → `starmap nav` 仍是 `书签 1/32` + `最近访问 1/16` | 模拟器已验证 |
| 平板导航页组合 | `tablet navigation` 后 logcat `TABLET-UI: 打开应用 导航 | route=NavigationApp`，无 `FATAL` / 异常 | 模拟器已验证（组合不崩） |

## 5. 未决问题

1. **平板星图区的像素 / 人眼判据未验**：模拟器固定眼位下平板在画面左侧、倾斜且偏小，截图上文字不可读
   （与 `P3-C3` 同一现象，KB C62）。键盘好不好按、行距够不够，要真机或人工看。
2. **面板按钮真实点击未验**：模拟器点不到 3D 面板内的 Compose 控件（KB C13），本轮只验了"命令 → 同一份状态"。
3. **名称搜索未做**：星表只有 PGC。若以后接 HYG / 具名星系表，`StarMapSearch` 的匹配分支需要扩展
   （届时"名称精确 / 前缀"应排在 PGC 前缀之后，避免抢掉数字输入的直觉）。
