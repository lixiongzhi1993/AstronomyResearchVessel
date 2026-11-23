# 修改报告：专名显示层双语（`P3-C8d`）

- 日期：2026-11-23
- 触发：`P3-C8c` 的修改报告 §5 #2 留下的待决项 ——「专名是否翻译」需要先定口径
- 影响面：需求 · 设计 · 代码（`readout` / `navigation` / `hud` / `starmap` / `tablet`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 口径决定 | 专名（`水星` / `星系群 PGC 1014` / `(虚拟)未知行星-…`）在英文界面原样显示 | **专名在渲染层映射，数据层不动**：`ReadoutTexts.displayName(raw)` 负责中文 → 英文显示名 | `Planet.name` / `Moon.name` 同时是 `WarpTarget.id`，且是存档、航线草稿、`StarMapSearch` 输入的一部分；改数据会让同一天体在两种语言里变成两个目标 |
| 2 | 行为 | `navigationLocked` / `navigationDocked` / `warpHeadline` / `headingCandidate` / `warpStatus` / `skipRecord` 直接拼数据名 | 这些函数内部先过 `displayName(...)`；中文界面是恒等映射，逐字输出不变 | 它们都是**显示专用**函数，日志另有固定中文路径 |
| 3 | 行为 | `NavigationBodyRow.name` / `HudPlanetRow.name` / `RouteDraftRow.name` / `StarMapNavRow.label` 存数据名 | 行构建函数多一个 `texts` 参数（默认中文），字段存**显示名**；`id` / 锁定 / 移除仍用数据名 | 行的消费者是界面；匹配与回查一律走 `id` |
| 4 | 行为 | HUD 面板的锁定目标 / 贴近天体写数据名 | `HudSnapshot.of` 用 `texts.displayName(...)` 渲染这两格 | 面板是像素贴图，不经过任何字符串资源 |
| 5 | 行为 | 准星右侧目标读数（`navTargetReadoutOf`）写数据名 | `shortNameOf` 先走 `VirtualDesignation.shortDisplayNameOf`，再过 `displayName` | 顺序敏感：压缩规则认的是 `(虚拟)未知` 前缀，先压缩再翻译 |
| 6 | 缓存 | 星图列表快照的键不含语言 | 键补 `language`（`AppLanguage`） | 否则切语言后命中旧缓存，行上仍是中文前缀 |
| 7 | 导航页标题 | 导航页右上角写 `arrivedSystem.centerLabel`（固定中文） | 改走 `readoutTextsOf(language).hudSystemCenterLabel(system)` | 与 HUD 本系行共用同一份类型映射（`G 型黄星` ↔ `G-type yellow star`） |
| 8 | 诊断 | `NAV-UI` 日志的本系首行不带名字 | 补上 `it.name` | 3D 贴图截图看不出字（KB C20），这条日志是英文行名的唯一可 grep 证据 |

## 2. 每条变更的展开

### 2.1 为什么是「显示层映射」而不是「数据层加 nameEn」

| 方案 | 代价 | 结论 |
| --- | --- | --- |
| A. `PlanetSeed` / `Planet` / `Moon` / `StarMapTargets` 直接生成英文名 | `WarpTarget.id` 由名字派生（`Moon` 的注释、`SystemSkyFromCruise` 的 `bodyId = planet.name`、`matchesBodyName`、航线 `bodyLabel` 匹配、`StarMapSearch` 输入、`SharedPreferences` 里的书签 / 历史 / 草稿）；改名等于让老存档与老航线**解析不到目标** | ❌ 风险与收益倒挂 |
| B. 数据层加 `nameEn` 字段 | 每处构造点都要同时给两种名字；`VirtualDesignation` 的坐标 / 校验是**由 id 派生**的，`nameEn` 必须跟着 id 重算；搜索输入还要接受两种前缀 | ❌ 改动面从 1 个文件扩到十几个，且引入"两份名字不一致"的新缺陷面 |
| C. 渲染时按固定表 / 命名规则映射（**本轮采用**） | 表与规则要维护；未收录的真实专名会露出中文 | ✅ 数据、存档、搜索、匹配**零改动**；风险局限在"某个名字没译到" |

### 2.2 映射规则的构成

`ReadoutTexts.displayName(raw)` 只做两段：

1. **真实天体表**（`REAL_BODY_NAMES`）：太阳系 14 个名字，天文学通用英文名。
   - `太阳` → `The Sun`，八大行星 `水星`…`海王星` → `Mercury`…`Neptune`
   - 矮行星 `谷神星` / `冥王星` / `妊神星` / `鸟神星` / `阋神星` → `Ceres` / `Pluto` / `Haumea` / `Makemake` / `Eris`
   - 卫星 `月球` → `The Moon`
2. **前缀词表**（`NAME_PREFIX_REPLACEMENTS`）：`(虚拟)` → `(virtual) `、`未知` → `unknown `、类型词
   （`行星系` / `矮行星` / `行星` / `卫星` / `恒星` / `中子星` / `白矮星` / `黑洞` / `星系团` / `星系群` / `星系` / `无宿主结构`）→ 英文。

表里没有、规则也匹配不上的名字**原样返回**（`LHS 283` / `M31` / `Abell 1656` / `Kepler-452 b` 都不含这些词）。
中文界面是 `isChinese` 早返回，逐字不变。

### 2.3 顺序敏感的两处

| 处 | 为什么 | 锁在哪 |
| --- | --- | --- |
| `NAME_PREFIX_REPLACEMENTS` 长词在前（`行星系` 先于 `行星`、`星系团` / `星系群` 先于 `星系`） | 反过来会把 `行星系` 拆成 `planet系`、`星系团` 拆成 `galaxy团` | `ReadoutTextsTest`「生成天体与星表名的前缀词两种语言」逐条断言 `planetary system` / `cluster` |
| 准星读数先 `shortDisplayNameOf` 再 `displayName` | 压缩规则认的是 `(虚拟)未知` 这个中文前缀；先翻译就认不出，压不出坐标段 | `VirtualDesignationTest` 锁压缩本身；两段的**组合顺序**只有 `PortholeEditorHost` 一处调用点 + 注释，未单测（记入 §5 #5） |

### 2.4 明确不做的

- **星图 3D 沙盘面板**（`StarMapTabletPanel` 那几行「全息宇宙星图 / 距离 …」）仍是硬编码中文。它是 3D 沙盘的世界层 UI，不在平板 Compose 体系里，且没有走 `ReadoutTexts`；记入 §5。
- **搜索结果与书签行的输入口径**：`StarMapSearch` 仍只接受中文前缀 / 纯数字。英文界面显示 `cluster PGC 1014`，但玩家输入 `cluster` 不会命中 —— 这是输入侧的待办，不在本轮。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/plans/2026-11-22-gap-closure-plan.md` | 新增 `P3-C8d` 行（已完成）；W3 推进状态 |
| `docs/requirements/index.md` | #27 状态补 `P3-C8d`，新增一行需求权威位置 |
| `docs/review/module-gap-audit-2026-11-22.md` | Gap #27 结论补专名显示层口径 |
| `docs/design/navigation-hud.md` / `porthole-editor.md` | HUD 与平板读数补「专名在显示层映射、数据不动」 |
| `docs/glossary.md` | §15 补「专名显示名」条目（`displayName` 的口径） |
| `docs/handover/handoff-2026-11-23.md` | 本轮结论、剩余项（星图沙盘面板 / 搜索输入） |
| `docs/changes/README.md` | 本报告一行索引 |
| `res/values/strings.xml` / `res/values-en/strings.xml` | 设置页语言边界的说明改成"专名按当前语言显示，但存档 / 搜索 / 锁定仍用同一份数据名"（旧文案写"专名不随语言变"，已不成立） |
| `res/values/strings.xml` / `res/values-en/strings.xml` | 设置页语言边界的说明改成"专名按当前语言显示，但存档 / 搜索 / 锁定仍用同一份数据名"（旧文案写"专名不随语言变"，已不成立） |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器 `locale en` + `nav lock 2` + `hud status` | `LOCK=Venus`、`●planet=Venus`、`planet=Mercury`、`planet=Earth`、`BODY=Venus`；本系行 `Orbit 0.39 AU` | `模拟器已验证` |
| 模拟器 `locale zh` + `hud status` | 同一条逐字回到 `锁定=金星`、`●行星=金星`、`行星=水星`、`行星=地球`、`天体=金星` | `模拟器已验证` |
| 模拟器 `locale en` + `tablet nav` | `NAV-UI: 读数语言=ENGLISH 锁定=Locked Venus · planet 本系首行=star The Sun Observed 0.72 AU 航线=Idle · draft 1 waypoint(s)…` | `模拟器已验证` |
| 模拟器 `locale zh` | `NAV-UI: 读数语言=CHINESE 锁定=已锁定 金星 · 行星 本系首行=恒星 太阳 观测 0.72 AU 航线=未运行 · 草稿 1 个航点…` | `模拟器已验证` |
| JVM `:app:testDebugUnitTest` | **3323 例 / 0 失败 / 1 skipped**；新增 `ReadoutTextsTest` 3 例（真实天体表 / 前缀词 / 未收录原样返回）与 `NavigationListTest` 2 例（`水星` ↔ `Mercury` 与 id 不变、英文停靠读数前缀） | `JVM 已验证` |
| 星表前缀的**实机**行（`cluster PGC …`） | 星图搜索区需要键盘输入，当前没有对应调试指令；只有 JVM 断言 | `未验证` |
| 英文行宽 / 换行 | 3D 面板截图拿不到字（KB C20） | `未验证` |
| 重装后复测（2026-11-24 01:09，新一轮构建装包） | `locale en` + `nav lock 2` + `hud status` ⇒ `NAV \| LOCK=Venus（Orbit 0.72 AU · Off 140° (out of view, turn to face)）\| ●planet=Venus \| planet=Mercury \| planet=Earth`、`FLY \| TIER=Sub-light·0 km/s \| ROUTE=Idle`、`SKY \| BODY=Venus`、`AUX \| SYS=8 planets + 5 dwarf + 1 moon`；`tablet nav` ⇒ `NAV-UI: 读数语言=ENGLISH 锁定=Locked Venus · planet 本系首行=star The Sun Observed 0.72 AU`；`locale zh` ⇒ HUD 逐字回到 `锁定=金星` / `行星=水星` / `行星=地球`，`NAV-UI: 读数语言=CHINESE … 已锁定 金星 · 行星 恒星 太阳 观测 0.72 AU` | `模拟器已验证` |
| 真机 | — | `未验证` |

## 5. 未决问题

1. **星图 3D 沙盘面板仍为中文**（`StarMapTabletPanel`）。它不在平板 Compose 体系里，需要先把那几行文案抽到一个纯函数再套 `displayName`；本轮不动。
2. **搜索输入只认中文前缀**：英文界面显示 `cluster PGC 1014`，但输入 `cluster` / `galaxy` 不会命中。要么接受（搜索以数字为主），要么给 `StarMapSearch` 加英文前缀别名 —— 属交互口径，要单独定。
3. **真实天体的英文冠词**：`The Sun` / `The Moon` 在行内读起来比 `Sun` / `Moon` 长，HUD 的 `fitText` 会把名字缩到更小字号。真机上看是否该去掉 `The`（改一行表即可）。
4. **未收录的真实专名**（`LHS 283`、`M31` 这类）保持原文，这是规则允许的降级；但若有中文星名（如「仙女座星系 M31」）在英文界面就会半中半英，需要时再补表。
5. **准星的"先压缩、再翻译"顺序未单测**：`PortholeEditorHost` 那一行是唯一调用点，顺序错了只会在虚拟天体上表现为"短名压不出来"（仍是完整中文名），不会崩。可把组合提取成 `readout` 里的纯函数再加一条锁（下一轮顺手做）。
