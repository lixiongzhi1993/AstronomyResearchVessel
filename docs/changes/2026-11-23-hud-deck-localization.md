# 修改报告：舱内 HUD 四面板中 / 英双语（`P3-C8c`）

- 日期：2026-11-23
- 触发：执行缺口补全计划 §6 `P3-C8c`（缺口 #27 尾项），接 `P3-C8b` 的领域读数本地化
- 影响面：需求 · 设计 · 代码（`readout` / `hud` / `tablet`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求收口 | `P3-C8c` 的验收写成「英文界面下 HUD 无中文残留」 | 拆成两条口径：**HUD 自己拼的文案**零中文残留；**星表 / 天体专名**是数据，不随语言变 | 见 §2.4：专名双语要改数据模型（`PlanetSeed` / `StarMapTargets`），且搜索输入依赖中文前缀 |
| 2 | 设计（标签口径） | 四面板标题 / 行标签只有中文 | 英文取 **3–4 字符缩写**（`NAV` / `FLY` / `SKY` / `AUX`，行 `LOCK` / `TIER` / `BODY` / `INTF` / `SYS` / `ROUTE` / `SKIP` / `END` / `DOCK`），中文态保持 `导航 · NAV` 的双语对照写法 | 面板宽 640 px、标签列 78 px（`HudDeckLayout.LABEL_COLUMN_PX`），长词会压进数值列 |
| 3 | 行为 | `hudExtrasOf` 只拿会话与行星行，`离面` / 锁定轨道 / 中心天体类型固定中文 | `hudExtrasOf(session, planetRows, texts)`；三段文本改由 `ReadoutTexts` 拼（`hudContactAltitude` / `targetDistance` / `hudSystemCenterLabel`） | 这三段是 HUD 拼的，不是数据 |
| 4 | 行为 | 英文航线次读数写 `Draft 1 waypoints` / `All 1 waypoints skipped` | 走 `plural()`：`Draft 1 waypoint` / `All 1 waypoint skipped` | 单复数错是玩家能当场看出的缺陷 |
| 5 | 数据 | `HudSnapshot.idle()` 只有中文常量 | 已在上一步带 `texts` 参数（本轮不改结构），英文空快照走 `idle(English)` | 与 `HudSnapshot.of` 同一口径 |

## 2. 每条变更的展开

### 2.1 四面板文案跟界面语言（`P3-C8b` 预留的接线收口）

- **原来**：`HudDeckContent` 的标题 / 标签 / 航线行已能收 `texts`，但 `PortholeEditorHost.updateHud` 传的是默认中文；行星行的 `detailText` / `kindLabel` 也固定中文。
- **现在**：`updateHud` 用 `readoutTextsOf(languageSettings.language)` 取一份 `hudTexts`，同时喂给 `hudPlanetRowsCached`、`HudSnapshot.of`、`hudDeckContents`；缓存键加上 `hudCachedReadoutLanguage`，切语言当帧失效。
- **为什么**：行星名之外的所有格子（类型标签、轨道距离、航线进度）都是界面文案，不跟着切就会在英文界面里留半句中文。

### 2.2 HUD 自己拼的三段读数

| 段 | 旧实现 | 新实现 |
| --- | --- | --- |
| 天体行次读数 | `formatContactAltitude` 固定 `离面 %.0f m` | `ReadoutTexts.hudContactAltitude`：中文 `离面 120 m`、英文 `Alt 120 m`；三档单位（m / km / AU）阈值与原实现逐位一致 |
| 本系行（锁定天体） | `orbitRadiusTextOf` 走中文 | `texts.targetDistance(orbitDistanceOf(...))`，英文 `Orbit 0.39 AU` |
| 本系行（中心天体类型） | `PlanetarySystem.centerLabel` 固定中文（`G 型黄星`） | `texts.hudSystemCenterLabel(system)`：恒星走 `starClassLabel(StarClass)`，致密天体走 `centerKindLabel(SystemCenterKind)`；英文 `G-type yellow star` / `Black hole` |

`centerLabel` 本身**没有改**：日志、层级链、`summary()` 仍要中文。界面在读取处重新拼一次，是这一轮确定的拆分方式。

### 2.3 单复数

`hudRouteNoteDraft` / `hudRouteNoteAllSkipped` / `hudRouteNoteCompleted` 改用 `plural(count)`；`hudSkipValue` 原本就用了，保持。

### 2.4 「无中文残留」的边界（本轮的口径决定）

实测英文界面下还剩三类中文：

| 残留 | 来源 | 判定 |
| --- | --- | --- |
| `星系群 PGC 1014` | `StarMapTargets` 的目标名（数据） | **数据**：`StarMapNavRows` 已写明「属于数据，不随界面语言变」；且 `StarMapSearch` 的输入格式接受 `星系群 PGC 1014` 这一整串，改名会改玩家可输入的口径 |
| `水星` / `金星` / `地球` | `SolarSystem` 的 `PlanetSeed.name`（数据） | **数据**：`SolarSystem` 注释明确「行星名用中文：样本系统是给玩家看的」；英文名需要给 `Planet` / `Moon` / `PlanetSeed` 加 `nameEn` 并贯穿导航页 / 星图 / 停靠回执 |
| `(虚拟)未知恒星-…` | `VirtualDesignation` 生成名 | **数据**：空想编目，同一系统在两种语言里必须指向同一个 id |

因此本轮把 `P3-C8c` 的验收改成「**HUD 拼装的文案**零中文残留」，专名双语另记为待定项（§5 #2）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/plans/2026-11-22-gap-closure-plan.md` | `P3-C8c` 行改为已完成（含模拟器读数与 JVM 例数）、W3 推进状态 |
| `docs/requirements/index.md` | #27 状态补 `P3-C8c` |
| `docs/review/module-gap-audit-2026-11-22.md` | Gap #27 结论补 HUD 面板收口与专名边界 |
| `docs/design/porthole-editor.md` | HUD 面板章节补「文案跟界面语言」「专名不译」两句 |
| `docs/handover/handoff-2026-11-23.md` | 本轮结论、未完成项（专名双语 / `HudPanelRasterizer` 死代码） |
| `docs/changes/README.md` | 本报告一行索引 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器 `locale en` + `hud status` | 四面板全部英文：`NAV \| LOCK=星系群 PGC 1014（5.2 Mly · Off 120° (out of view, turn to face)）\| planet=水星（Orbit 0.39 AU）…`、`FLY \| TIER=Sub-light · 0 km/s（Throttle 100%）\| ROUTE=Idle（Draft 1 waypoint · start from the nav page）`、`SKY \| BODY=金星（Half-angle 90.0° · Alt 100 m）…`、`AUX \| SYS=8 planets + 5 dwarf + 1 moon（G-type yellow star）` | `模拟器已验证` |
| 模拟器 `nav lock 1` 后再 `hud status` | 本系行次读数 `Orbit 0.39 AU`（旧为 `轨道 0.39 AU`） | `模拟器已验证` |
| 模拟器 `locale zh` + `hud status` | 中文逐字不变：`飞行 · FLY \| 档位=亚光速 …（油门 100%）\| 航线=未运行（草稿 1 站 · 导航页可开始）`、`天体=金星（半角 90.0° · 离面 100 m）`、`本系=8 行星 + 5 矮行星 + 1 卫星` | `模拟器已验证` |
| JVM `:app:testDebugUnitTest` | **3318 例 / 0 失败 / 1 skipped**；新增 `hudContactAltitude` 三档两语言、`starClassLabel` / `centerKindLabel` 全枚举、英文航线次读数单复数 | `JVM 已验证` |
| 面板的**像素 / 换行** | 模拟器截图拿不到空间层（KB C20 / C62） | `未验证` |
| 真机 | — | `未验证` |

## 5. 未决问题

1. **四面板像素 / 人眼判据**：`640×288` 的英文行是否压到右侧被 `fitText` 截断，只有真机能判；现在只能保证「字符串不含汉字」与「标签列长度预算内」。
2. ~~**专名双语（本轮明确不做）**~~ → **同日由 `P3-C8d` 完成**：改走显示层映射 `ReadoutTexts.displayName`，数据名与 id 不动，见 [`2026-11-23-proper-name-localization.md`](2026-11-23-proper-name-localization.md)。
3. **`HudPanelRasterizer.render(...)` 是死代码**（旧 640×576 单面板，全仓无调用方；收起态图标只走 `renderCollapsedIcon()`），其中还留着 `方位` / `本系行星` / `已锁定` 三处硬编码中文。玩家看不到它，但会误导后来的读者。建议下一轮连 `HudPanelSpec` 的 640×576 常量一起删；本轮不动，避免和 HUD 摆放几何的调参混在一起。
