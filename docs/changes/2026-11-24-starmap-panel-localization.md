# 修改报告：星图桌边面板双语 + 列表标签可回填搜索

- 日期：2026-11-24
- 触发：缺口 #27 尾项（`P3-C8d` 报告里写明的「未做：星图 3D 沙盘面板本地化、`StarMapSearch` 英文前缀输入」）
- 影响面：设计（设置页语言边界说明）· 代码（`starmap` / `readout` / `tablet`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计 / 实现 | 桌边星图触摸面板（标题 / 锁定状态 / 锁定·定位·复位 / 平移盘提示 / 旋转轮提示 / 状态行）恒为中文 | 六处文案与整行状态都跟界面语言；中文逐字不变 | 缺口 #27 尾项 |
| 2 | 实现 | `StarMapControls.notice: String`、`StarMapSandboxHost.status: String` 在状态机里拼中文句子 | 改为结构化 `StarMapMessage`（25 个变体）；句子只出现在 `ReadoutTexts.starMapMessage` | `P3-C8b` 的读数结构化口径 |
| 3 | 实现 | 语言只注入平板 Compose 树（`LocalContext` / `LocalReadoutTexts`） | 面板语言由组合根写进 `StarMapSandboxHost.panelTexts`（state），面板读它 | 2026-11-24 实测：切语言后重新登记面板**不会**重跑登记 lambda |
| 4 | 交互 | 星图搜索只认 `1014` / `PGC 1014` / `1014/g0` / `1014/s4` | 另外接受**列表标签原样粘贴**：`星系群 PGC 1014 · 星系` / `cluster PGC 1014 · galaxy` / `· 行星系 #4` / `· planetary system #4`，且只回那一条 | 面板显示 `cluster PGC 1014 · planetary system #4` 却无法抄回搜索框 |

## 2. 每条变更的展开

### 2.1 桌边星图面板文案跟语言

- **原来的设计**：`StarMapTabletPanel` 里直接写 `"全息宇宙星图"` / `"已锁定"` / `"拖拽旋转星图"` 等字面量。
  这块面板**不在平板 Compose 树里**（由平台在 `attachments` 作用域单独组合，见
  `StarMapPanelRegistration`），所以 `P3-C8` 抽 `strings.xml` 时漏掉了它。
- **新的设计**：文案进 `ReadoutTexts`（与读数同一个入口，中英相邻写）：
  `starMapPanelTitle` / `starMapLockState(locked)` / `starMapLockAction(locked)` /
  `starMapLocate` / `starMapReset` / `starMapPadIdle` / `starMapPadBlocked` / `starMapOrbitHint`。
  中文保持原字面量；英文取短词（`Holographic star map` / `Locked` / `Unlock` / `Locate` / `Reset` / `Pan` / `Drag to rotate`）。
- **为什么不用 `strings.xml`**：那块面板拿不到 `TabletShell` 注入的本地化 `LocalContext`。
  用资源就得再注入第二份 `Context`，于是"面板说不说英文"与"读数说不说英文"变成两个开关；
  走 `ReadoutTexts` 则共用一个开关，且能在 JVM 上锁（`ReadoutTextsTest`）。
- **影响**：`StarMapTabletPanel` 的 6 处字面量；`ReadoutTexts` 新增 8 个成员。
- **没覆盖的**：英文标题 / 按钮在 380×280 dp（面板 296×140 dp 的斜屏可视区）里的**折行与截断**没有判读 ——
  面板在当前模拟器相机视野外（见 §4），只能等能看见面板时人眼核对。

### 2.2 状态行结构化（`StarMapMessage`）

- **原来的设计**：`StarMapControls` 的 13 处 `copy(notice = "…")` 与 `StarMapSandboxHost` 的
  12 处 `status = "…"` 都是拼好的中文；面板原样画出，日志也用同一串。
- **新的设计**：新增 `readout/StarMapMessage.kt`（纯数据，25 个变体：装配进度 / 瞄准圈 / 焦点 /
  缩放·平移·定位·复位被拒 / 锁上·解锁 / 座舱拒绝 / `starmap place`·`orbit` 回执 …），
  句子集中在 `ReadoutTexts.starMapMessage`。**日志与调试回执固定**
  `ReadoutTexts.Chinese.starMapMessage(status)` —— 切了英文仍能 grep 同一条中文串。
- **为什么放在 `readout` 而不是 `starmap`**：文案表（`readout`）不能反过来依赖 `starmap`，
  否则是包级循环。放 `readout`、由 `starmap` 单向引用，与 `WarpStatus` / `LandingReadout` 同一种分工。
- **目标名过 `displayName`**：`AimRing` / `Locked` / `CabinRefusedLock` 里的名字在英文界面渲染成
  `cluster PGC 1014`（沿用 `P3-C8d` 的显示层映射）；中文界面逐字不变。
- **影响**：`StarMapControls.notice` 类型、`StarMapSandboxHost.status` 类型、`StarMapTabletPanel` 的读取处、
  `starMapSearchReport` 的就绪提示、`StarMapSandboxTest` 的 4 条断言（改读中文渲染）。
- **没覆盖的**：`describeLock()` / `describeFocus()` 两个只为拼串存在的私有函数被删；
  `StarMapRig.debugStatusLine` 等**纯调试读数**仍直接写中文（不在玩家界面上，见 §5）。

### 2.3 语言怎么进面板（`panelTexts`）

- **原来的设计**（本轮第一版实现）：`registerStarMapPanel(host, texts)` + `CompositionLocalProvider(LocalReadoutTexts …)`。
- **实测否定**：2026-11-24 在模拟器上 `locale en` 后，面板内容的组合日志**没有第二次**出现 ——
  重新登记面板不会让已经组合好的内容重新执行登记 lambda，新的 `CompositionLocal` 值进不去。
  （`StarMapPanelRegistration` 的旧注释里"平台按 key 覆盖旧面板"只保证实体在，不保证内容重组合。）
- **新的设计**：`StarMapSandboxHost.panelTexts`（`mutableStateOf`，唯一写者是组合根
  `PortholeEditorHost.registerPanel`），面板在自己的组合里读它。
  状态一变，活着的组合就重组 —— 与登记 lambda 是否被替换无关。
- **验证**：`locale en` → `STARMAP: 控制面板文案 -> ENGLISH`；`locale zh` → `-> CHINESE`（同一进程，两次触发）。
  这行日志只在语言真的变化时打（`LaunchedEffect(host.panelTexts)`），是"语言进了面板"的可 grep 证据。
- **没覆盖的**：这条通道只保证**组合拿到新文案**；画出来的字面仍需人眼看（见 §2.1 末）。

### 2.4 列表标签可回填搜索（`StarMapSearch`）

- **原来的设计**（`StarMapSearch.parse`）：数字后只接受空、`/g0`、`/g0/s<n>`、`/s<n>`。
  面板显示的 `星系群 PGC 1014 · 行星系 #4`（英文 `cluster PGC 1014 · planetary system #4`）
  粘回搜索框会得到空表 —— "看得到、抄不回来"。
- **新的设计**：数字后另外接受 `·` + 层级名（`·` 单独剥，`trim` 不动它）：
  `· 星系` / `· galaxy` → 中心星系；`· 行星系 #<n>` / `· planetary system #<n>` / `· system #<n>` → 行星系 #n。
  序号仍受 `0 until SYSTEMS_PER_GROUP` 限制（`#9` 不命中，与"前 8 个行星系"一致）。
  查询里写明了层级时，`search` 只回那一条（`wantsExact = explicit || level != CLUSTER`）——
  与"完整 id / 路径只回那一条"同一条口径；裸 PGC / 群标签仍展开成员（列表默认行为）。
- **为什么英文认 `planetary system`**：`P3-C8d` 的前缀表把 `行星系` 译成 `planetary system`，
  面板上真实显示的就是这个词；只认 `system` 等于没解决问题。
- **影响**：`StarMapSearch.parse` / `search` 的文档与实现；新增 2 条用例（往返 + 不外溢）。
- **没覆盖的**：平板星图搜索区是**数字键盘**（无字母），英文标签里的字母在触摸端敲不出来 ——
  本条只解决"从调试通道 / 将来的文本输入粘贴回来"。真要有输入框，得先加文本键盘（未排期）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/plans/2026-11-22-gap-closure-plan.md` | 新增 `P3-C8e ✅` 行；W3 状态与 #27 行的「剩余」清零 |
| `docs/requirements/index.md` | 新增「星图桌边面板 + 列表标签回填」一行；`P3-C8d` 行的「未做」改成已完成指针 |
| `docs/review/module-gap-audit-2026-11-22.md` | Gap #27 状态补 `P3-C8e` 与剩余项 |
| `docs/design/porthole-editor.md` | §设置页「语言」组的边界说明补桌边面板与标签回填 |
| `app/src/main/res/values/strings.xml`、`values-en/strings.xml` | `settings_language_note` 补一句「桌边星图面板」与「标签可回填搜索」 |
| `docs/changes/README.md` | 本报告一行 |
| `docs/index/files.md` | 新文件 `readout/StarMapMessage.kt` + 7 个文件的探针 |
| `docs/index/modules.md` | `readout` 模块补 `StarMapMessage`；功能链路表新增本项一行 |
| `docs/knowledge-base/pico-emulator/06-api-surface.md` | §7.3 补「重新登记不会重跑 content lambda」实测坑，并修正 `attachments` 重跑措辞；`CHANGELOG.md` 追加一行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:testDebugUnitTest` 全量 | **3329 例 / 0 失败 / 1 skipped**（新增 6 例：面板文案两语言 2、状态全枚举 1、中文逐字 1、null 兜底 1、搜索往返 2） | `JVM 已验证` |
| 模拟器 `locale en` → `locale zh` | 面板组合收到 `ENGLISH` → `CHINESE`（`STARMAP: 控制面板文案 -> …`），说明语言进了面板组合 | `模拟器已验证` |
| 模拟器 `starmap search cluster PGC 1014 · planetary system #4` | `命中 1 条` → `星系群 PGC 1014 · 行星系 #4 (chart:group/1014/g0/s4)` | `模拟器已验证` |
| 模拟器 `starmap search 星系群 PGC 1014 · 星系` | `命中 1 条` → `chart:group/1014/g0` | `模拟器已验证` |
| 面板字面像素 / 折行 | **未取到**：面板挂在桌沿凸台（独立实体），`starmap place` 只搬沙盘本体不搬面板、模拟器无相机 API；把沙盘搬到眼前后帧间差被星图动画污染（21–27%），隐藏全部图层后 en/zh 逐像素差 `0.000` = 面板不在画面里 | `未验证` |

## 5. 未决问题

1. **面板英文排版**：`Holographic star map` + `Unlocked` 是否挤在同一行、`Unlock` 会不会被按钮裁剪 ——
   需要在能看见面板的机位（人眼或真机）过一遍。
2. **触摸端输入字母**：本条只让"标签能回填"。若以后要给星图搜索加文本输入，键盘与候选行要另立一项。
3. **纯调试读数的中文**：`StarMapRig.debugStatusLine` / `locale` 回执等仍固定中文，与"日志固定中文"同一条纪律；
   若哪天它们要进玩家界面，必须改成 `ReadoutTexts`。
