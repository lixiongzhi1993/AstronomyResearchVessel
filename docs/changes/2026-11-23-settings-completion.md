# 修改报告：设置补齐（画质预设 / 平板字号 / 天体视界圈 / 操作说明）

- 日期：2026-11-23
- 触发：缺口补全计划 §6 `P3-C7`（审查缺口 #26），负责人口径「做操作说明 + 画质预设 + 视界开关 + 字号三档；音量 / 语言 / 舒适暗角写缺口记录」
- 影响面：需求 · 设计 · 代码（`settings` / `tablet/settings` / `tablet/help` / `tablet` / `debug/command` / `design`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求补齐 | 设置页只有 宇宙数据 / 导航球 / 分级渲染 / 星空贴图 四组 | 新增 **画质预设**、**显示与文字（平板字号 / 天体视界圈）**、**操作说明** 三块 | 缺口 #26；负责人 2026-11-23 选「A：操作说明 + 画质预设 + 视界开关 + 字号三档」 |
| 2 | 设计 | 字号写死在 `TabletMetrics`（9–19 sp） | 三档 `fontScale` = 0.90 / 1.00 / 1.15，经 `TabletPanelDensity` 灌进 `Density.fontScale`，**只缩 sp、不动 dp** | 平台不给面板注入字体缩放；一个入口改动，137 处引用零改动 |
| 3 | 设计 | 「画质」只有逐项开关 | 预设**不存自己的状态**：由「星空贴图 + 注视分区」推导，点选就是写这两项 | 避免两个写者与"预设说标准、贴图却是 2K"的自相矛盾 |
| 4 | 设计 | 天体世界视界线恒画 | 玩家可隐藏这圈黄线；**限速与强制退跃迁 / 超巡不受影响** | 设置项不许变成绕过飞控的后门（`first-principles.mdc` §四） |
| 5 | 新增页面 | 设置页只有一行行控件 | 新增「操作说明」页（`tablet/help/HelpAppScreen.kt`）+ 路由 `TabletRoute.HelpApp`，返回**回设置页** | 说明要按载体查找、整页阅读；不是设置页的脚注 |
| 6 | 调试通道 | 无字号 / 预设 / 视界圈入口，`tablet` 不能进说明页 | 补 `textscale`、`preset`、`ring horizon on\|off`、`tablet help` | 模拟器上面板按钮点不到（KB C13），不补就无法验 |
| 7 | 明确不做 | — | **音量 / 语言 / 舒适暗角** 不摆控件，写缺口记录 | 见 §5 |

## 2. 每条变更的展开

### 2.1 平板字号三档（`TabletTextScaleSettings`）

- **原来的设计**：`design/DesignTokens.kt` 的 `TabletMetrics` 是一组固定 `val xxx = N.sp`，面板宽度 760 dp 按「1 dp = 0.8 mm、1.10 m 观看」折算过（9 / 11 / 14 / 19 sp）。没有任何"字号设置"。
- **新的设计**：
  - `settings/TabletTextScaleSettings.kt`：枚举 `TabletTextScale` 三档（`SMALL 0.90` / `STANDARD 1.00` / `LARGE 1.15`），`shift(scale, steps)` **两端夹住不绕回**；类里存档位、`SharedPreferences("spacetraveler_settings")` 键 `tablet.text_scale`、`fontScale` 只读出口。
  - `TabletPanelDensity(fontScale = ...)` 把倍率灌进 `Density(density = 1f, fontScale = scale)`；非有限 / 非正值回 1.0（避免画出 0 宽的字）。
  - `SettingsTablet` 读宿主上的设置对象传入。
- **为什么只缩 sp**：玩家要的是"字大一点"，不是"整个界面变大"。缩放 dp 等于把面板做成放大镜，同屏信息量跟着掉，还会与已按 1.10 m 观看折算过的字号表打架。三档的取值以最小说明文字（9 sp = 7.2 mm）为标尺：0.90 → 6.5 mm、1.15 → 8.3 mm，仍在"可读且不撑破 36 dp 行高"的范围内。
- **为什么不做连续滑块**：连续缩放会把"某行开始换行 / 被裁"的临界点落在任意位置，而空间层截图在这台模拟器上是冻结的（KB C20 / C62），没有逐档人眼判据就调不出安全区间。
- **影响**：`TabletPanelDensity` 增加一个可选参数（默认 1.0，向后兼容）；`TabletMetrics` **未改**。星图桌沿面板与 HUD 不在 `TabletPanelDensity` 内，**不受影响**（设置页文案写明）。
- **没覆盖的**：行高 / 图标 / 间距不随字号变（大档时最紧的 36 dp 行仍有富余，但没有像素判据证明"不裁"）。

### 2.2 画质预设（`GraphicsPreset`）

- **原来的设计**：玩家只能逐项调「星空贴图」与「注视分区」。
- **新的设计**：`settings/GraphicsPreset.kt` 三档 + 两个纯函数：
  - `targetOf(preset, emulator)` → `GraphicsPresetTarget(quality, gazePartitionEnabled)`；
  - `presetOf(quality, gazePartitionEnabled, emulator)` → 命中的档或 `null`（= 自定义）。
  - 映射：`流畅 = 2K + 注视分区开`、`标准 = 4K + 注视分区开`、`精细 = 8K + 注视分区关`；**模拟器的「精细」落 4K**（8K 约 134 MB，模拟器资源池撑不住，KB C30）。
  - 不碰：注视区半角、导航球、宇宙数据。
- **为什么这样**：预设若是"第三种状态"，就要解决"单项微调后预设显示什么"的同步问题；做成推导后界面自己说实话。且应用后仍可逐项微调。
- **影响**：`SettingsAppScreen` 在「星空贴图」上方长出一组三行（标题 + 环境化代价说明 + 勾），下面一行文案说明当前档 / 自定义与"只改两项"。
- **没覆盖的**：预设不涉及星空以外的画质（T3 流量、星尘密度没有玩家可调项，不虚构）。

### 2.3 天体视界圈开关（`WorldHorizonRingSettings`）

- **原来的设计**：`PortholeEditorHost` 每帧判断"眼已飞出视界球面 + 圈够大"就画那条太空黄实线，没有开关。
- **新的设计**：新增 `settings/WorldHorizonRingSettings.kt`（默认**显示**，键 `horizon.ring_visible`）；绘制判据加一道"玩家设置允许"，`ring` 读数补 `视界线 显示=开/关`。
- **关键边界**：`WorldHorizon.speedCapKmPerSecond` / `forcesSublevelAt` 的调用**一行未改** —— 隐藏后仍然限速、仍然强制退跃迁 / 超巡。设置页与调试回执都写明这一点。
- **为什么默认显示**：视界圈是"为什么突然被限速"的唯一可视化解释；默认关会让玩家把限速读成故障。
- **没覆盖的**：没有"只显示圈不显示限速"这类组合（不存在），也没有把视界圈颜色 / 粗细做成设置。

### 2.4 操作说明页（`HelpAppScreen`）

- **原来的设计**：没有玩家可见的操作说明（只有调试通道的 `help`）。
- **新的设计**：设置页「帮助 → 操作说明」进入独立一页，按载体分六段：平板 / 驾驶台 / 导航 / 舷窗 / 舱内与窗外 / HUD 四个面板。返回退回**设置页**（`TabletShellState.back()` 新增一条分支），不是主屏。
- **内容纪律**（写进文件头）：只写已实现的入口；不写调试指令；不写还没接入的手柄摇杆 / ABXY / 震动；状态条不写"时钟"（面板只在状态变化时重组，时钟会停在打开那一刻 —— 与 `HomeStatusBar` 的现有注释一致）。
- **没覆盖的**：不解释物理公式与档位表（属于设计文档，不属于操作说明）；没有"搜索说明内容"。

### 2.5 调试通道（4 条）

| 指令 | 语义 | 为什么需要 |
| --- | --- | --- |
| `textscale small\|standard\|large\|status` | 平板字号（与设置页同一写路径） | 设置页按钮在模拟器上点不到（KB C13） |
| `preset flow\|standard\|fine\|status` | 应用 / 读画质预设 | 同上；`status` 会打「自定义」 |
| `ring horizon on\|off` | 视界圈显示（`ring` 仍可读 `显示=`） | 只关画线的判据要能在模拟器上切 |
| `tablet help` | 直达操作说明页 | 验"返回退到设置"与页面能否组合 |

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/plans/2026-11-22-gap-closure-plan.md` | `P3-C7` 行改为已验证 + 记明未做的三项；§6 W3 汇总与 §7 缺口 #26 同步 |
| `docs/review/module-gap-audit-2026-11-22.md` | 缺口 #26 标 `✅`，指向本报告与验证证据 |
| `docs/requirements/index.md` | 补需求条目「设置页补齐：画质预设 / 平板字号 / 天体视界圈 / 操作说明」并更新汇总行 |
| `docs/requirements/notes-2026-11-23.md` | 新增第六段（本轮用户输入 / 开发人员选择 / Agent 改进 / 验证） |
| `docs/glossary.md` | 新增术语：画质预设、平板字号、天体视界圈、操作说明页（§6.1） |
| `docs/design/porthole-editor.md` | §8.1 设置页与操作说明：五组控件现状 + 三条长期约束 + 明确不摆的控件 |
| `docs/index/files.md` / `docs/index/modules.md` | 新文件与跨包链路（设置补齐） |
| `docs/handover/handoff-2026-11-23.md` | 新增本轮小节（改动、实测、剩余） |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:compileDebugKotlin` | BUILD SUCCESSFUL | — |
| `:app:testDebugUnitTest` | **3280 例 / 0 失败 / 1 skipped** | `JVM 已验证` |
| 新增单测 | `TabletTextScaleTest` 6 / `GraphicsPresetTest` 6 / `DebugCommandSettingsParseTest` 7 / `TabletShellStateTest` 新增 3 | `JVM 已验证` |
| 模拟器：字号 | `textscale` 默认 `标准（1.00 倍）` → `textscale large` → `大（1.15 倍）` → 冷启后仍 `大` | `模拟器已验证` |
| 模拟器：预设 | 初始 `当前=自定义 · 贴图=2K 星空 · 注视分区=关` → `preset flow` ⇒ `流畅`；`preset standard` ⇒ `标准`（4K，切换期间帧循环被解码占住，后续指令 `pending` 属于已知行为）；`preset fine` ⇒ `精细 · 4K · 注视分区=关`；冷启后仍 `精细` | `模拟器已验证` |
| 模拟器：视界圈 | `ring horizon off` → `RING: … 视界线 显示=关`；`on` → `显示=开`；冷启后保持 | `模拟器已验证` |
| 模拟器：说明页 | `tablet help` → `TABLET-UI: 打开 操作说明 \| route=HelpApp`；`tablet back` → `返回 设置（从 操作说明）`；进程无 `FATAL EXCEPTION` | `模拟器已验证（路由与组合，无像素判据）` |
| 模拟器：像素 / 人眼 | 平板与「操作说明」页的字形、换行、1.15 倍是否裁行 | `未验证`（空间层截图冻结，KB C20 / C62；面板点击也点不到，KB C13） |
| 真机 | 全部 | `未验证` |

## 5. 明确不做的三项（缺口记录）

| 项 | 为什么不做 | 什么时候能回来 |
| --- | --- | --- |
| **音量** | 项目**零音频**：`assets` / `res` 无 mp3 / ogg / wav，代码 0 处 `MediaPlayer` / `SoundPool` / `AudioTrack`。摆一个音量滑块就是死控件，违反设置页自己写的「不把还没实现的项目先摆上来」 | 有了第一条音效之后（需要音频资产 + 播放通道 + 总线音量），属独立需求 |
| **语言** | `strings.xml` 只有 3 条字符串，界面文案全硬编码中文。语言开关切了界面不会变 —— 真正的工作是 `P3-C8`（文案抽取 + 本地化） | `P3-C8` 开工后，语言项随字符串抽取一起做 |
| **舒适暗角（vignette）** | 平台没有后期管线（Bloom / 暗角 / 色彩分级**没有 Kotlin 入口**），只能做"头前叠加板"；而空间层截图在这台模拟器上冻结（KB C20 / C62），做出来也验不了画面 | 需要先有可验的画面判据（截图恢复或真机），否则只能交付"未验证的板子" |

## 6. 未决问题

1. **大档字号的排版余量**：0.90 / 1.00 / 1.15 是按行高 36 dp 与最小 9 sp 折算出来的，没有像素判据。若真机人眼发现某行被裁，优先调 `TabletMetrics.rowHeight` 而不是降倍率（倍率是玩家设置，不能因排版暗中改）。
2. **「精细」档在模拟器上是否该直接拒绝**：现在落 4K（与「标准」同贴图、但关注视分区），好处是三档都可用且不闪退；代价是同贴图下两档差异只在注视分区。若之后 8K 在模拟器上可跑，只需改 `fineQualityOf`。
3. **操作说明的维护成本**：文案与真实控件是两份描述。新增驾驶台 / 导航控件时必须同步这一页，否则会变成"说明里没有的操作"。
