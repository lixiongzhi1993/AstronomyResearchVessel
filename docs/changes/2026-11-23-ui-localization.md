# 修改报告：平板界面文案抽到 `strings.xml` + 中 / 英双语切换

- 日期：2026-11-23
- 触发：负责人选定口径（`P3-C8` / 缺口 #27）：**语言范围 = 中文 + English + 设置页语言开关**；**抽取范围 = 玩家可见的平板界面文案**（注释 / 日志 / 调试读数不抽）
- 影响面：需求 · 设计 · 代码（`settings` · `tablet/*` · `tablet/navigation` · `tablet/flight` · `debug/command` · `content` · `res/values-en`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求 | `strings.xml` 只有 3 条，界面文案全硬编码中文 | **玩家可见的平板界面文案全部走资源**；中文在 `values/`，英文在 `values-en/` | 负责人 2026-11-23 选择 `en_switch` + `a_ui` |
| 2 | 设计 | 界面语言只能跟随系统 | 新增**应用内语言设置**（中文 / English），持久化到 `app.language`，切换立刻生效、不重启 | 同上 |
| 3 | 设计 | 领域枚举的 `titleZh` 同时被日志与界面使用 | 领域枚举**保留中文名给日志**；界面文案改由 UI 层 `titleRes()` / `labelRes()` 映射 | 排查时日志不能随界面语言漂移 |
| 4 | 设计 | 平板所有页面直接读系统 `Context` | `TabletShell` 用 `Context.localizedContext(语言)` 包一层 `LocalContext`，平板内所有 `tabletString(...)` 读它 | 平台启动 Activity 不是 AppCompat 体系 |
| 5 | 交互 | 设置页无语言项 | 设置页新增「语言」组（中文 / English 两行，勾选当前项） | 负责人选定 |
| 6 | 交互 | 设置页「帮助」组只有 操作说明 | 不变（本项只把该页文案抽到资源） | — |
| 7 | 调试 | 无语言指令 | 新增 `locale [zh\|en\|status]`，与设置页同一条写路径 | 模拟器点不到设置页（KB C13） |

## 2. 每条变更的展开

### 2.1 为什么用「本地化 Context」而不是 AppCompat 的按应用语言

`SpatialLaunchActivity` 不是 `AppCompatActivity`，`AppCompatDelegate.setApplicationLocales`
能否对空间容器里的 Compose 生效不受本项目控制（没有实测结论，属 `未验证`）。

改为只依赖 Android 公开 API：

```kotlin
fun Context.localizedContext(language: AppLanguage): Context {
    val configuration = Configuration(resources.configuration)
    configuration.setLocale(language.locale())
    return createConfigurationContext(configuration)
}
```

`TabletShell` 里按当前语言构造一次并 `CompositionLocalProvider(LocalContext provides …)`；
`tabletString(...)` 只读 `LocalContext.current`。**切换语言 = 改一个 MutableState = 一次重组**，
不重启进程，也不影响全局（日志 / 调试读数仍按宿主语言）。

### 2.2 为什么枚举留中文名、界面另做映射

`GraphicsPreset` / `SkyPanoramaQuality` / `TabletTextScale` / `ThrottleTier` / `WarpPhase`
的中文名同时出现在三处：日志、调试回执、界面。若把界面文案塞进枚举：

- 领域层依赖 `R.string.*`（JVM 单测只剩常量，语义上已耦合）；
- 切英文后**日志也跟着变**，排查时必须先知道玩家选了什么语言才能 grep。

所以分成两层：枚举的 `titleZh` / `logName` 固定中文（日志用），
`tablet/settings/SettingsLabels.kt` 与 `tablet/flight/FlightLabels.kt` 把枚举映射成资源 id。
新增档位时 `when` 穷尽检查会编译失败，不会悄悄退回中文。

### 2.3 本次覆盖到哪、没覆盖到哪（重要）

| 覆盖（已抽到资源） | 仍是中文（有意保留，见 §5） |
| --- | --- |
| 平板主屏：四个应用名、「更多」、状态条 | 飞行遥测卡：`油门 xx%` / `航程 …` / `所在 …` / 船头候选取读 |
| 设置页：全部组名、控件名、读数说明、语言组、帮助组 | 跃迁面板：目标行 / 距离 / 状态行 / 进度条标签（`WarpTransit.statusText` 等） |
| 操作说明页：六个分段 + 页脚 | 降落按钮与说明（`LandingReadout.buttonLabel` / `statusText`） |
| 驾驶台：标题、轮盘与翻滚标签、档位阶梯与档位名、跃迁相位标签、推力杆分区说明、全停 / 降落按钮兜底文案 | 航线区：`routeReadoutText` 的一句话读数、航点动作 / 状态（`降落` / `飞越` / `当前` / `已跳过`） |
| 导航：标题、各分区标题与计数、按钮、空态、页脚 | 星图状态行：`星系群表载入中…` / `查询「x」命中 N 条` |
| 星图搜索 / 书签 / 最近访问：分区标题、空态、清空 | HUD 四个面板全部行（Canvas 逐字绘制） |
| 房间里的 2D 默认窗口：两个按钮文案 | 调试通道的读数与回执（按设计不进玩家界面） |

### 2.4 未覆盖部分的技术原因（不是"没时间"）

1. **领域读数**（`FlightTelemetry` / `LandingReadout` / `routeReadoutText` / `WarpTransit.statusText`）
   是**拼好的文本**，且被 JVM 单测与日志共用。要本地化必须先把它们改成结构化数据
   （状态枚举 + 数值）再在 UI 层拼字符串 —— 这是下一次独立的改动，不能顺手改，
   否则会同时动到 20 多个断言中文的测试。
2. **HUD** 是 `HudDeckRasterizer` / `HudPanelRasterizer` 用 `Canvas.drawText` 逐字绘制，
   并且有中文字形探测（`probe.hasGlyph("导")`）。换英文需要另一套字形与排版预算，
   属于 HUD 子系统的改动。

### 2.5 设置页「语言」组的说明文案

设置页脚注明确写了"飞行读数、航线与星图状态行、HUD 面板目前仍为中文"，
避免玩家以为切了英文后所有字都会变而反复切换排查。这是**有意写进界面的承诺边界**。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/plans/2026-11-22-gap-closure-plan.md` | `P3-C8` 行改为"部分完成（静态文案 + 语言开关）"，未覆盖项挂到 `P3-C8b` |
| `docs/review/module-gap-audit-2026-11-22.md` | Gap #27 行与"本地化"小表更新 |
| `docs/requirements/index.md` | 新增本项一行（含覆盖范围与未覆盖范围） |
| `docs/requirements/notes-2026-11-23.md` | 补 §7 语言与抽取口径 |
| `docs/glossary.md` | 新增 `界面语言` / `平板界面文案` / `领域读数` 三个词条 |
| `docs/design/porthole-editor.md` §8.1 | 设置页分组表补「语言」组 |
| `docs/handover/handoff-2026-11-23.md` §21 | 本轮改动、验证与剩余项 |
| `docs/changes/README.md` | 索引一行 |
| `docs/index/files.md` / `modules.md` | 新文件与模块探针 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:compileDebugKotlin` | 通过 | — |
| `:app:testDebugUnitTest` | 全量通过（含新增 `AppLanguageTest` 5 例、`locale` 解析 2 例）；**3287 例 / 0 失败 / 1 skipped** | `JVM 已验证` |
| 模拟器：设置 → 语言 → English → 返回主屏 / 导航 | `LOCALE: 界面语言 English（下一帧重组生效）`；`TABLET-UI: 界面语言=English 设置页标题=Settings 飞行页标题=Flight deck` | `模拟器已验证` |
| 模拟器：`locale zh` 切回 | 同一行日志立刻变回 `界面语言=中文 设置页标题=设置 飞行页标题=驾驶台`，无需重启 | `模拟器已验证` |
| 模拟器：`locale en` → 冷启（`am force-stop` 后重开） | 冷启首帧即 `界面语言=English 设置页标题=Settings`，说明读的是 `app.language` 而不是进程内状态 | `模拟器已验证` |
| 模拟器：英文下 `tablet settings` / `tablet help` 路由 | 两条路由都到达（`route=SettingsApp` / `route=HelpApp`），无 `FATAL` | `模拟器已验证` |
| 英文界面的像素 / 换行是否被裁 | 截图方差正常（65.25）但**未做人眼判读** | `未验证`（KB C20：平板是 3D 贴图，截图不可靠） |

## 5. 没覆盖的

1. **领域读数本地化**（见 §2.4）：`FlightTelemetry` / `LandingReadout` / `routeReadoutText` /
   星图状态行 → 记为新任务 `P3-C8b`，判据是"把中文断言改成结构化断言，再在 UI 层拼"。
2. **HUD 本地化**：需要另一套字形与排版预算，单独一项。
3. **英文文案的排版校验**：英文普遍比中文长（`settings_display_note` 等长句），
   平板面板宽度固定，是否有截断只能人眼确认。**未验证**。
4. **`values-en` 缺 `app_name` / `homepage_title`**：两者都是品牌名 `SpaceTraveler`，
   按 Android 的资源回退规则走默认值，不需要译文。

## 6. 未决问题

| # | 问题 | 现状 |
| --- | --- | --- |
| 1 | 英文文案是否需要一个"术语表"（tier 名一律用 jump / supercruise，还是保留中文拼音） | 本次按 `ThrottleTier.titleEn` 的口径意译（Sublight / System supercruise / Interstellar jump…），未与负责人确认 |
| 2 | 是否要跟随系统语言作为第三种档位 | 按设计**不做**：三档会造出"选了一个没有完整译文的档"的空白 |
