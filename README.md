# AstronomyResearchVessel

[项目名称与工程标识](docs/glossary.md#项目正式名称)

[v1.0.0 安装包与校验文件](https://github.com/lixiongzhi1993/AstronomyResearchVessel/releases/tag/v1.0.0) · [模拟器复验与真机待验项](docs/handover/2026-12-20-v1.0.0-warp/report.md) · [本轮交接](docs/handover/handoff-2026-12-20.md)

面向儿童与家庭的混合现实天文教育应用。把房间变成科考船驾驶舱，在太空场景里观察天体、对照真实资料，理解从行星到星系的空间尺度。

以观察、提问和验证为设计目标。飞行、舷窗、语音蜂鸟和天体唱片服务于探索与学习。教学内容应区分真实观测数据、模拟演示与艺术表现。

学习者戴上头显后看到的是自己的房间；舱壁、舷窗、控制台被「装」进这个房间。
**舱内始终是真实房间**（passthrough 常驻，平台也不允许代码改沉浸度），
舷窗外是独立渲染的星海——**同一间屋子，从家变成飞船**。

- 参赛：**PICO Space Program 2026**，赛道「**最佳 PICO Spatial 空间应用**」
- 技术栈：**Kotlin + Jetpack Compose + PICO Spatial SDK**（Android 体系，运行于 PICO OS 6）
- 目标设备：**PICO Space Pro**（OS 6）。开发期用 **PICO Emulator**，真机需等初选后借用
- 截止：**2026-12-19 09:00**（提交锁定，不再接受更新）

> 本文件是**唯一入口**。新接手的 agent 请从第 1 节按顺序读完，再动任何代码。

---

## 1. 接手前必读（按顺序）

| 顺序 | 读什么 | 为什么 |
| --- | --- | --- |
| 1 | 本文件第 2、3 节 | 现在有什么、没有什么。**已可运行（模拟器跑通舷窗 / 星空 / 跃迁 / 地表降落）** |
| 2 | [ADR-0001](docs/architecture/ADR-0001-platform-and-track.md) | 为什么选 Kotlin + Spatial SDK，为什么投这条赛道 |
| 3 | [ADR-0002](docs/architecture/ADR-0002-universe-generation.md) | 宇宙生成为什么自研，四层分解 |
| 4 | [`docs/glossary.md`](docs/glossary.md) | **名词唯一口径**：导航球 / 锚点模型 / 天球 / HUD 面板 / 档位 / 三级跃迁 / 干扰范围等，含新旧名对照与弃用词 |
| 5 | [`.cursor/rules/algorithm-provenance.mdc`](.cursor/rules/algorithm-provenance.mdc) | **本项目最重要的一条规则**：禁止逆向第三方软件 |
| 6 | [`docs/design/README.md`](docs/design/README.md) | 玩法设计已成立（9 份设计文档）；未定项集中在核心循环与 `sense` 映射 |
| 7 | [`.cursor/skills/spatial-app-dev/SKILL.md`](.cursor/skills/spatial-app-dev/SKILL.md) | Spatial SDK 的工程创建顺序与已知坑 |
| 8 | [`docs/architecture/PICO-emulator-capability.md`](docs/architecture/PICO-emulator-capability.md) | **初选前唯一的运行环境**。装法、支持什么、哪些只能真机验 |
| 9 | [`docs/review/code-review-2026-11-13.md`](docs/review/code-review-2026-11-13.md) | **待修的缺陷清单**（导航 / 表现 / 交互，P0 6 + P1 3，逐条到行）。动运行时代码前先读它，别重复发现 |
| 10 | [`.cursor/rules/first-principles.mdc`](.cursor/rules/first-principles.mdc) + [`docs/plans/2026-11-22-gap-closure-plan.md`](docs/plans/2026-11-22-gap-closure-plan.md) | **排期口径与当前计划**：模拟效果 > 画面表现 > 交互体验；34 条缺口补全顺序（W0 操作契约 → W1 模拟闭环 → …）。**自动驾驶禁止直接设定位置，只能走飞船操作接口**；接下来做什么以这份计划为准 |

读完后**先向用户汇报你打算做什么**，不要直接开始写代码。

## 2. 当前状态（2026-11-21）

> 下表的"状态"只写**结论**；每一轮的增量、剩活与坑以最近一份
> [`docs/handover/handoff-YYYY-MM-DD.md`](docs/handover/README.md) 为准（当前：[2026-11-22](docs/handover/handoff-2026-11-22.md)）。

| 项 | 状态 | 说明 |
| --- | --- | --- |
| 治理层 | ✅ 已建 | 规则、技能、文档骨架、本文件 |
| 玩法设计 | ✅ **主体已成立（2026-11-21 复审）** | 设计文档已成型；核心循环 2026-11-05 拍板（A 骨架 + B 二级），多窗口 / 空间音频口径 2026-11-21 澄清、空间音频 2026-12-09 落地，见 [`design/README.md`](docs/design/README.md)、[审查裁定](docs/changes/2026-11-21-design-review-rulings.md)、[飞行音频](docs/design/flight-audio.md) |
| **开发环境** | ✅ **已跑通（2026-10-30）** | AS 2025.1.4.8 + JBR 21 + SDK 35 + 插件 6.1.1 + **SDK BOM 6.2.8**（2026-11-14 升级）+ Emulator **6.2.1**。**构建 APK 与在模拟器里运行均已实测通过**，见 [environment-setup.md](docs/handover/environment-setup.md)。**2026-11-10**：模拟器 / AVD / 知识库 / 官方语料已复制进仓库，整包可搬到高配机器，见 [portable-dev-environment.md](docs/handover/portable-dev-environment.md) |
| Android 工程 | ✅ **已建（2026-10-30）** | `com.spacetraveler`，按 `planar_window_container` 模板生成。`BUILD SUCCESSFUL`，装模拟器能起，**窗口 + Stage 共存已验证**（C2） |
| **舷窗（墙面吸附）** | ✅ **已实现（2026-10-31）** | 扫模拟器环境自带空间网格定墙，吸到玩家正前方那面墙，**网格覆盖 100% / 整窗在墙内**。见 [cockpit-systems.md](docs/design/cockpit-systems.md) §2.2 |
| **真实星空** | ✅ **已实现（2026-10-31）** | HYG v4.1 星表 8920 颗（≤6.5 等）；贴图（银河带 + 兜底星点）+ 几何亮星双层。**观感未验**。见 [`docs/astronomy/`](docs/astronomy/README.md) |
| **舷窗抓取 / 玻璃材质** | ⚠️ **代码已写，交互未验（2026-10-31）** | 根实体 + 碰撞/可交互组件 + 拖动 + 松手重吸附；窗框金属 PBR、玻璃 PBR 反光层。**模拟器命中不了 3D 实体，抓取一次都没跑到**（V12） |
| **自定义形状舷窗（组合几何）** | ⚠️ **四层已落地，功能未完成（2026-10-31 下午）** | 几何 / 状态机 / 渲染 / 平板 UI + 场景接线全部写完，83 条单测全过。**控制点拖动未做**；旧矩形窗尚未登记成 `REAL`，所以融合与复制链路跑不通。见 [porthole-editor.md](docs/design/porthole-editor.md)、[ADR-0006](docs/architecture/ADR-0006-porthole-custom-shape.md) |
| **设置平板（Compose 挂进 3D）** | ✅ **已挂上 + 可点击（2026-10-31）** | 背板实体 + 面板组合成功（日志：`扫描中` → `就绪`）；**点击进应用已由用户实测确认**。桌面为 5 列图标网格 + 程序化深空壁纸，状态条显示真实电量与 WiFi 信号（Android 平台 API，见知识库 C25–C28）。图标/状态条的**观感**待确认 |
| **截图取证通道** | ⚠️ **可用，但空间层命中率低** | `screencap` 能截到空间内容（C12 复现、C22 与 UI 按钮逐像素一致）。**C20**：连拍 10 张通常只有 1–2 张含 3D，视觉取证必须连拍 + 按颜色掩膜筛帧，单张黑帧不能判"没画出来"。曾整通道全黑一次（**C21**），遇到先做 2D 首页对照 |
| 宇宙生成 | ✅ **分层已实现，地表已可降落（2026-11-21）** | 星系 → 行星系 → 中心天体（恒星 / 中子星 / 黑洞）已程序化生成并可跃迁抵达；星空由 HYG 星表驱动，深空 / 星云 / 星系按光谱配色。**地表已落地**：T2 曲壳带 + T3 真地形块、真实高程 / 程序化可插拔途径、地表停靠 / 起飞 / 落点扫描、有大气行星的体积云。**所有天体都可降**（非岩质用平坦伪高度场，未实现）。见 [`design/landing-and-terrain.md`](docs/design/landing-and-terrain.md) |
| 美术工具链 | ✅ 已就位 | `tools/tripo3d/` + `model-generation` 技能（兜底手段）。**Tripo 额度为 0**，当前只能 `--dry-run` |
| 真机验证 | 🟡 **链路已通，功能验收未开始** | PICO Space Pro（`PB3110MGLB140225B`，OS 6.3.0 / Android 16）已到位。**2026-12-06 实测通过**：无线调试（经典 TCP，本机约定端口 **8020**）、无线装包 94.75 MB / 9.2 s、启动进 Stage、8766 直连、`pico-cli capture screenshot --spatial`。流程见 [`real-device-debugging.md`](docs/testing/real-device-debugging.md)，开关用 `tools\device\wifi-debug.ps1 -Action start\|stop`。**功能与画面仍未上真机验收**，一律按 `未验证` 记 |
| GitHub 远程仓库 | ❌ 暂缓 | 赛事强制，作品成型前只做本地 git |

**一句话：舷窗吸在墙上、窗外是星表驱动的真实星空；开局在**太阳系 · 所有轨道圆外侧**（`(0, 70, −70) AU`，水平半径 70 AU > 海王星、黄道面上方 70 AU、船头朝太阳 ⇒ 八条轨道线都是绕太阳的闭合曲线并穿过各自行星，屏幕粗细恒定）；飞船姿态只由**锚点模型**决定——导航球以它为球心张出准星与 60° 逃逸圈，星尘也按它的位姿运动；**锁定由外部指令触发**（平板「锁定」/ 调试指令 / 自动驾驶控制器写目标，候选每帧只读；游戏机制本身不自动重锁）；跃迁可抵达恒星 / 中子星 / 黑洞（抵达时天体从光点涨到 14° 半角）；坐进座舱就能飞，天空背景按所处层级换档（**母星系档 / 程序化 / 虚空**）；地表可降到 5 m 停靠、再起飞。名词口径统一见 [`docs/glossary.md`](docs/glossary.md)。欠的：自定义形状舷窗的控制点拖动与旧矩形窗入注册表、多窗口（**已按"HUD + 平板 + 多舷窗"判为满足**，航路窗口 / 旅行日志降为可选增强）、空间音频（**2026-12-09 已落地，见 [飞行音频](docs/design/flight-audio.md)**）、飞船外壳模型接入、**星尘在小孔径窗上"偶尔消失"的主因（BUG-0055 P1–P4，已决定缓做）**；所有"人眼观感"仍只能在真机定。**2026-11-22 起，下一步做哪一项以 [缺口补全计划](docs/plans/2026-11-22-gap-closure-plan.md) 为准**（第一步 = 抽"飞船操作接口"契约）；每轮增量与坑见 [handoff-2026-11-22.md](docs/handover/handoff-2026-11-22.md)。**


### 已经确认的事实（可以直接用）

| 事实 | 来源 |
| --- | --- |
| `Stage(style = Mixed)` 下 IBL 光照**来自真实房间的视频透视**，不需要自建 skybox/IBL 也能看见物体 | ADR-0004（2026-10-30 模拟器实测） |
| **`immersion` 无法由代码设置**：`StageImmersionManagerImpl` 是 `internal`，`openStage` 也无此参数 | [ADR-0004](docs/architecture/ADR-0004-stage-immersion-and-singleton.md) §4 |
| **一个 App 只能有一个默认 `WindowContainer`**，但默认容器可与 `openStage` 的 Stage 共存 | ADR-0004（C2 实测） |
| `Stage` 每次打开都以用户当下位姿做空间对齐，中心在脚下，Y 向上，Z 指向用户身后 | 同上 |
| 空间感知是独立模块 `com.pico.spatial.sense`（空间锚点 / 空间网格 / 平面检测） | 官方《项目结构与依赖配置》 |
| PICO OS 6 只支持 Space Pro 与新模拟器；**PICO 4 Ultra 停在 OS 5，跑不了本项目** | PICO OS 公告与下载页 |
| 评分把「**多窗口**」写成空间应用的基本要求 | 赛事官网评分标准 03 |

### 还没核实的事（不要当成结论用）

| # | 未核实 | 影响 |
| --- | --- | --- |
| ~~1~~ | ~~Spatial SDK 当前 BOM 版本号~~ | **已核实**：现在用 **`6.2.8`**（2026-11-14 升级，见 [`libs.versions.toml`](gradle/libs.versions.toml) 与 KB `02-environment.md` §1.1）；旧记录「6.1.9 / 不要手改」是 2026-10-30 那次核实，**已过期**，那天的限制（插件市场只有 6.1.x）也已由插件 6.2.3 解决 |
| ~~2~~ | ~~PICO Emulator 不支持哪些特性~~ | **已核实（2026-10-30）**：见 [PICO-emulator-capability.md](docs/architecture/PICO-emulator-capability.md)。关键结论：**空间网格模拟 + 视频透视模拟都支持**，但不支持高清 UI 渲染 |
| 3 | 空间网格在室内的精度与覆盖 | **需求降级**：舱壁不再生成，`sense` 只用于摆件贴合放置（贴合精度仍须真机验） |
| 4 | Spatial SDK 在 Kotlin 侧的渲染体量上限 | 决定星空 / 船体 / 行星的场景规模 |
| 5 | 同一参赛者能否多个作品分别投不同赛道 | 与同机的 CivilizationSandbox 是否冲突 |
| 6 | ~~空间网格**模拟**用的是不是固定预设房间~~ | **已查清（2026-10-30 晚）**：是预设房间（Bedroom / Livingroom / Museum × Day/Night），**不能自定义**——但**不需要**自定义，环境本身导出空间网格（69 锚点 / 78388 三角形），舷窗直接用这面墙。见 [ADR-0005](docs/architecture/ADR-0005-emulator-environment-and-test-room.md) |
| 7 | **模拟器有没有能产生 3D 射线/手柄输入的开关** | 决定「抓住舷窗拖动」能否在模拟器验。实测鼠标只产生 2D 触摸（`target=null`），不解决就只能等真机（V12） |

## 3. 开发流程（下一步做什么）

严格按顺序，**前一步不通过不要做下一步**：

| 步 | 动作 | 完成判据 |
| --- | --- | --- |
| 0 | ~~装 Android Studio（2025.1.1–2025.1.4 四版之一）~~ **✅ 已完成** | AS **2025.1.4.8** 已装在 `E:\AndroidDev\android-studio`。**JDK 用 AS 自带的 JBR 21，不是 17**（插件要求 minMajor 21） |
| 1 | ~~补装 Sources 35；装 PICO Spatial Plugin~~ **✅ 已完成**；~~建本项目工程~~ **✅ 已完成** | 工程已按 `planar_window_container` 模板落地（`com.spacetraveler`），`:app:assembleDebug` 通过，模拟器安装运行、容器 `SpaceTravelerMainWindow` 正常聚焦 |
| 2 | ~~填 `libs.versions.toml` 的 SDK 版本~~ **✅ 已完成** | `spatialBom = "6.1.9"`，APK `versionName=6.1.9`，运行时 `com.pico.spatial.runtime 6.1.0.0-rls.24` |
| 3 | ~~开 `Stage`，改 `immersion`，确认「房间 → 飞船」的过渡手感~~ **✅ 已结案（决策已改）** | Stage 已开、窗口与 Stage 共存已验证（C2）。但**沉浸度代码不可设**（`internal`），**产品侧决定不做**：舱内就是真实房间（`StageStyle.Mixed`），见 [ADR-0004](docs/architecture/ADR-0004-stage-immersion-and-singleton.md) §4 |
| 4 | ~~接 `sense`，把空间网格转成舱壁几何~~ **✅ 已降级** | **舱壁取消**（不做沉浸度就没有舱壁）。`sense` 只剩「摆件贴合放置」用途，待摆件系统开工时再验 |
| 5 | ~~**做程序化星空球**（内翻球 `MeshResource` + `UnlitMaterial`），先让窗外有星~~ **✅ 已完成（2026-10-31）** | 星空球已挂上，且升级为**真实星表驱动**（HYG v4.1，8920 颗）+ 几何亮星。**观感未验**（V13），见 [`docs/astronomy/`](docs/astronomy/README.md) |
| 6 | ~~舷窗 Portal 原型（`PortalComponent` 全代码构建）~~ **✅ 已完成** | 舷窗已吸到墙上，V5 通过；窗面是 `PortalMaterial`，窗外是共享 `UniverseWorld` |
| 6.5 | **让模拟器能命中 3D 实体**（或确认做不到） | 决定「抓取拖动」能否在模拟器验；做不到就等真机（V12） |
| 7 | 做最小宇宙生成（星系 + 一颗行星），量出面数 | 面数可量；**帧率必须真机** |
| 8 | ~~补多窗口（星图 / 仪表 / 日志）~~ **✅ 已判定满足（2026-11-21）** | 评分 03 的「多窗口」按**内容面**口径：舱内 HUD 面板组 + 设置平板 + 多扇舷窗已构成多个空间内容面。航路窗口 / 旅行日志降为可选增强，见 [审查裁定](docs/changes/2026-11-21-design-review-rulings.md) §2.2 |

**第 0–2 步不做完，不要写任何业务代码。**（第 0–2 / 5 / 6 步已完成；第 7 步的"分层宇宙 + 跨层级跃迁"已落地，
**地表部分也已落地**（T2/T3、降落 / 起飞 / 落点扫描、体积云）；第 8 步已判定满足。
仍未结的：模拟器命中不了 3D 实体（第 6.5 步，抓取拖动只能等真机 V12）。
截图取证通道**已验证可用**（C12 / C22），只是空间层命中率低（C20），取证要连拍 + 掩膜；
若整屏全黑先做 C21 的 2D 对照。当前剩活见 [handoff-2026-11-21.md](docs/handover/handoff-2026-11-21.md) 第 3 节）

**第 0 步的版本不能随便选**：本机装的是 **2025.1.4.8**（build 251.27812.49），
与插件 6.1.1 的 `idea-version: 251.*` 匹配，**已实测可构建、可启模拟器、可跑空间应用**。
装 2026.x 会让插件加载失败。完整实测记录（含每个坑与可复现命令）见
[environment-setup.md](docs/handover/environment-setup.md)。

**Android SDK 已独立装到 `E:\AndroidDev\sdk`**（Platform 35 / Sources 35 / build-tools / platform-tools 齐全），
不再复用 Unity 那份，避免两套 SDK 互相污染。

## 4. 参赛硬约束

| 约束 | 内容 |
| --- | --- |
| 正式赛道名 | 「**最佳 PICO Spatial 空间应用**」（￥60,000，全场最高） |
| 易混名称 | 官网「Spatial 空间应用创作 - Android Kotlin Compose」是**推荐方向标签**，不是赛道名。填表必须用正式名 |
| 评分 | 创新 25 / 界面视觉 15 / 交互体验 15 / 功能设计 25 / 完成度 10 / 路演 10 |
| 交互硬指标 | **多窗口是基本要求**；要用到 3D 内容、空间交互、空间音频、MR。**本项目口径（2026-11-21）**：多窗口 = HUD 面板组 + 平板 + 多舷窗（已满足）；空间音频 2026-12-09 已落地（8 条全局音效 + 中央天体 BGM，[飞行音频](docs/design/flight-audio.md)；真机听感未验）（[审查裁定](docs/changes/2026-11-21-design-review-rulings.md) §2.2 / §2.3） |
| 提交 | 必须填 GitHub 仓库地址；私有仓库需向主办方分享 Deploy Key |
| 附加分 | 开源、可被二次开发有额外加分（评分 05） |
| 资格 | 每队 ≤ 4 人；已在其他赛事获奖的项目不予评选 |
| 设备 | OS 6 只支持 Space Pro 与新模拟器；初选后可借样机 |

赛事完整事实（奖项、日程、7 项待核实）在另一仓库：
`E:\CivilizationSandbox\docs\competition\pico-space-program-2026.md`。**以官网原文为准**。

## 5. 已拍板的决策

| # | 决策 | 落点 |
| --- | --- | --- |
| 1 | 走 **PICO Spatial SDK（Kotlin）**，投「最佳 PICO Spatial 空间应用」 | [ADR-0001](docs/architecture/ADR-0001-platform-and-track.md) |
| 2 | 承载模型用 **`Stage` + `style = Mixed`**；~~`immersion` 驱动过渡~~ **已作废** | [ADR-0004](docs/architecture/ADR-0004-stage-immersion-and-singleton.md) |
| 3 | 宇宙生成**自研**，不逆向 SpaceEngine | [ADR-0002](docs/architecture/ADR-0002-universe-generation.md) |
| 4 | REA 保留为**可选**工具，不作为算法来源，默认不启用 | [`tools/rea/README.md`](tools/rea/README.md) |
| 5 | GitHub 远程仓库暂缓 | 本文件第 2 节 |
| 6 | 主次：**主 Astronomy Research Vessel-天文科考船，次 CivilizationSandbox** | 另一仓库的赛道分析 |
| 7 | **运动模型：房间不动、宇宙动**（速度是标量，不移动玩家） | [navigation.md](docs/design/navigation.md) §0.1 |
| 8 | **视觉风格：风格化低模 + 强发光**（不做照片级） | [universe-visuals.md](docs/design/universe-visuals.md) |
| 9 | ~~**引入 Spatial Editor，但先做 V7 试验**~~ → **改：光环境先走程序化**（内翻球 + `UnlitMaterial`），Spatial Editor 等 V7 再说 | [ADR-0003](docs/architecture/ADR-0003-space-scale-and-coordinates.md)、`universe-visuals.md` §6.1 |
| 10 | **跃迁是过场，但通道段可随时跳出**，落在途中插值点 | [navigation.md](docs/design/navigation.md) §3.3 |
| 11 | **星图沙盘：摇杆为主、手势可选** | [navigation.md](docs/design/navigation.md) §5 |
| 12 | **旅程天体数不限**；离场卸载，按种子无损重建 | [universe-generation.md](docs/design/universe-generation.md) §5.2 |
| 13 | **引力差 / 时间感受差异**吸收地表生成等待（叙事装置） | [universe-generation.md](docs/design/universe-generation.md) §5.3 |
| 14 | **不做沉浸度**：舱内 = 真实房间（`StageStyle.Mixed`），passthrough 常驻可见 | [ADR-0004](docs/architecture/ADR-0004-stage-immersion-and-singleton.md) §4 |
| 15 | **舱内设施由玩家自己摆放、可移动**（操作台 / 观察屏 / 舷窗） | [core-experience.md](docs/design/core-experience.md) |
| 16 | **飞船前方 = 操作台正前方**（取水平分量），不用世界坐标轴 | [navigation.md](docs/design/navigation.md) §0.1 |
| 17 | **内外「异空间」**：舱内不渲染飞碟外壳，本版[关闭出舱](docs/design/smooth-landing-appearance.md) | [core-experience.md](docs/design/core-experience.md) |

**这些已经定了，不要重新论证。** 有异议先问用户，不要自己改。

## 6. 本机环境事实（2026-10-30 实测）

| 项 | 状态 |
| --- | --- |
| **蜂鸟语音环境（2026-12-14）** | 开发机 `E:\pico\labs\voice` 的 SpaceVoice 通过在线服务生成语音，问答离线校验用 `python -X utf8 tools/companion_voice/build.py --check`，系统播报另用 `python -X utf8 tools/companion_voice/flight.py --check`。游戏播放随包 WAV。系统 TTS 在 OS 6.3.1 能初始化，未合成出有效音频，详见[平台记录](docs/knowledge-base/pico-device/02-platform-services.md)。 |
| **Android Studio** | ✅ **已装 2025.1.4.8**（build 251.27812.49），便携版解压在 `E:\AndroidDev\android-studio`（`bin\studio64.exe`）。**首次运行向导需人工点一次**（SDK 路径已能被自动识别为 `E:\AndroidDev\sdk`） |
| **JDK（构建用）** | ✅ **AS 自带 JBR 21.0.8**：`E:\AndroidDev\android-studio\jbr`。**插件配置要求 `jdk.minMajor=21`，所以不再用 JDK 17** |
| 备选 JDK 17 | `D:\Unity\6000.3.27f1\Editor\Data\PlaybackEngines\AndroidPlayer\OpenJDK`（17.0.20.1，可作备选） |
| **PATH 上的 `java`** | ⚠️ 仍是 **1.8.0_503**，**不能用**。构建时显式设 `JAVA_HOME` |
| **Android SDK** | ✅ `E:\AndroidDev\sdk`（独立一套，不复用 Unity 那份） |
| ├ Platform 35 / Sources 35 | ✅ `platforms\android-35`、`sources\android-35` |
| ├ build-tools | ✅ `35.0.0`、`36.0.0` |
| ├ platform-tools | ✅ `E:\AndroidDev\sdk\platform-tools\adb.exe` |
| └ `emulator`（AOSP） | ✅ 已装 |
| **`adb` 不在 PATH 上**（2026-12-02 复核） | 直接敲 `adb` 会 `CommandNotFoundException`。用**仓库内那份**：`docs\emulator\pico-sdk\platform-tools\adb.exe`（`tools/emulator/shot.py` 与 `tools/debug/send-command.ps1` 都自动优先它） |
| **真机 PICO Space Pro（2026-12-06 补，2026-12-14 复核版本）** | ✅ 型号 `B3110` / serial `PB3110MGLB140225B`、OS **6.3.1**（`ro.build.display.id`；Android 16 / API 36）、SoC SM8850P。**无线调试走经典 TCP，本机约定端口 `8020`**（`tools\device\wifi-debug.ps1 -Action start`，设备重启后需重开）。真机与模拟器**同时在线时命令必须显式 `-s`**，否则结论会记错设备。in-app 的 **8766** 是另一条通道（HTTP 直连，不依赖 adb） |
| **本机在局域网里的两个地址（2026-12-06 记录）** | 宿主 `192.168.31.125`、头显 `192.168.31.124`（DHCP，换网段会变）。设备侧 IP 由脚本 `ip route` / `ip addr show wlan0` 现查，不写死在脚本里 |
| **PICO Spatial Plugin** | ✅ 6.1.1，`E:\AndroidDev\android-studio\plugins\PICOSpatial`（JetBrains 市场免费版，无需登录） |
| **PICO Spatial SDK BOM** | ✅ **`6.2.8`**（2026-11-14 升级；插件仍 6.1.1，实测编译与运行均通过） |
| **视频播放 / 系统窗口 API（2026-12-06 核实）** | ✅ 本项目 BOM 的 `core-6.2.8.aar` 里 `CypressMediaPlayer` / `VideoPlayerComponent` / `VideoComponent` / `VideoMaterial` / `VideoDimensionMode` / `DisplayMode` / `MeshResource.createVideoPanel(float,float,float)` / `SortAsUIElementComponent` 全在（`javap` 读过签名）；`design` 有 `Toolbar`；`platform` 有 `SpatialContainerUtils.resizeCurrentWindowContainer(Context,int,int)`。**「类在」不等于「模拟器能播」**：首帧、Full Stage 上开 `WindowContainer`、球/半球网格来源三条都 `未验证`，见 [KB 07](docs/knowledge-base/pico-spatial-runtime/07-window-and-video.md) 与 [media-player-app.md](docs/design/media-player-app.md) §5 |
| **PICO Emulator** | ✅ **6.2.1（build 2611101711）**（2026-11-14 从 6.1.0 升级）。**2026-11-10 起随仓库携带**：运行时 `docs/emulator/pico-sdk`（7.30 GB，旧树备份 `pico-sdk-6.1.0`）、AVD `docs/emulator/avd`（12.53 GB，`hw.ramSize=16384`；**6.2 换代后 userdata 已重置，需 `adb install -r`**），二者 gitignore；启动 `powershell -File tools/emulator/restart-clean.ps1` |
| **知识库 / 官方语料** | **2026-11-10 起随仓库携带**：`docs/knowledge-base/`（0.21 MB，入库）、`docs/pico-cli-corpus/`（187 MB，gitignore）。**搬机流程见 [`docs/handover/portable-dev-environment.md`](docs/handover/portable-dev-environment.md)**；**并行开发包（不含模拟器）见该文档 §11 与 `tools/env/build_devpack.py`** |
| **模拟器装了几份、跑的是哪份（2026-12-02 补）** | 本机有**两套** 6.2.1，别混：① `docs/emulator/pico-sdk/emulator/emulator.exe`（仓库携带的便携副本，**当前 qemu 实际跑的就是它**，AVD 在 `docs/emulator/avd/Pico`）；② `C:\Users\<用户>\.pico\6.2\emulator`（PICO Spatial Tools 装的那份，`spatialbundle.exe` / Editor 也在这里，AVD 在 `~/.pico/avd/Pico_Emulator_6_2`，**这份里没有 adb**）。`tools/emulator/restart-clean.ps1` 默认走 ①；要用 ② 必须传 `-EmulatorExe "$env:USERPROFILE\.pico\6.2\emulator\emulator.exe" -AvdHome "$env:USERPROFILE\.pico\avd" -Avd <名字>`。**两份的 `source.properties` 都是 `Pkg.Revision=6.2.1 / Pkg.BuildId=2611101711`**（实测 `Get-CimInstance Win32_Process` 看到的 ExecutablePath 是仓库那份） |
| **Gradle** | ✅ 8.10.2 独立解压到 `E:\AndroidDev\gradle-8.10.2`（官方源被限速，走清华镜像下的） |
| **内存** | ⚠️ 15.77 GB。**PICO 真实门槛是 `memoryCheckFloorGb=15`，本机过线，已实测能 boot**；但"IDE + Gradle + 模拟器"同时开会紧张。**2026-11-06 实测**：模拟器 + Cursor + 浏览器 + 豆包 + Steam 全开时，提交内存 `34.99 / 35.75 GB` 顶格、物理可用 **0 MB**，表现为**整个模拟器窗口卡死**（不是 app 卡死，判据见 KB `02-environment.md` §4.5）。清理后 `30.12 GB`、可用 `2266 MB`。**页面文件仍是系统自动管理（上限约 20.5 GB）**，抬到 40 GB 需要管理员权限，2026-11-06 未执行（脚本在 `%TEMP%\st-set-pagefile.cmd`，重启生效） |
| GPU | RTX 3080 Ti Laptop（满足 Emulator 的 GTX 1060 要求） |
| Node | v24.20.0（REA 要求 24.x ≥ 24.22.1，**当前装不了**） |
| Git | **2026-11-10 在第二台机器上重建**：工作仓库 `E:\pico\SpaceTraveler`（分支 `feature/tiered-rendering`，首提交 `9aa881a`，1230 文件 / 165.4 MB）。**搬机包不含 `.git`，源机器历史没有带过来**——要接回旧历史，得从源机器补 `.git` 或走远端，不能靠这台机器的仓库"合并"。唯一备份：bare 仓库在 `F:\gitsave\.git_SpaceTraveler`（`\\LXZ-CWORK\d` 的 SMB 共享，**与 E: 是不同介质**），工作仓库的 `save` 远端指向它。注意：F: 是网络盘，断网时 `push` / `fetch` 不可用，但本地 `commit` 照常。**2026-11-13 起仓库布局 = 父项目 + 同级 `E:\pico\labs\`**：五个预研子项目各自独立仓库，各配 `F:\gitsave\.git_pre_dev_<name>` 备份仓；父仓库顶层**不得**再出现 `pre_dev_*`（`.gitignore` 已加 `/pre_dev_*/` 兜底）。6 个裸库都登记了 `safe.directory`（F: 属主 SID 不同，否则报 `dubious ownership`）。理由与踩坑见 [`handover/portable-dev-environment.md`](docs/handover/portable-dev-environment.md) §4.5 |
| **Python** | **3.12.10**。`tools/tripo3d/` 只用标准库，`REA` 另需 Node（见上） |
| **离线备份（2026-12-06）** | `E:\backup\SpaceTraveler-2026-12-06_2052`：27 708 文件 / **10.17 GB**，**含 `.git`**（分支 `feature/tiered-rendering`、HEAD `eea3144`），排除了 `build` / `.gradle` / `.tmp*` / `tmp*`（含 1.6 GB 的 `.tmp-pinch2.log`）/ `.idea` / **`docs\emulator`（35.6 GB AVD 运行时）** / `docs\files.zip`，同目录 `BACKUP-INFO.txt` 记了恢复方式；`robocopy /L` 比对源码侧 0 文件待复制。**`F:\gitsave` 仍是唯一 bare 远端**，`E:` 这份只是离线快照，不替代 push |
| Tripo API | 与 CivilizationSandbox **共用同一账号**（国内站），Key 未复制到本仓库；**额度截至 10-30 为 0**，生成会返回 `code=2010` |
| 网络 | 国内网络。实测：`dl.google.com` / Maven Central / Google Maven / **Volcengine（PICO SDK）全部直连可达**；`tosv.byted.org`（字节内网）**不可达**，但模板已在插件 jar 内，无影响 |
| **模拟器给应用的内存** | ⚠️ **两套读数不要混用**：AVD 配置已从 `hw.ramSize=4096` 抬到 **`16384`**（2026-11-14 冷启实测 guest `MemTotal 15.6 GiB`，见 [BUG-0005](docs/bugs/BUG-0005-lowmemory-crash.md)），但**应用侧预算仍按旧读数设计**——旧的 `MemTotal: 4008528 kB`（空闲时常不足 150 MB）是 4096 配置下的事实，星空贴图因此定在 1024 × 512、天图烘焙定在 128×64 包络。**改内存配置时必须重测**：`4096 × 2048` 位图或多个大数组在那个配置下会被 `lowmemorykiller` 直接杀掉（实测 RSS 到 539 MB 即触发） |
| **模拟器空间渲染池** | ⚠️ `TextureResource` / `MeshResource` 在**另一个进程**（`com.pico.spatial.runtime`）的独立池里，应用既读不到余量也清不掉，`am force-stop` 那个服务是空操作。**只有无快照冷启动能清**：`powershell -File tools/emulator/restart-clean.ps1`。判据：日志里必须是 `MILKYWAY: 贴图已注册`；出现 `NO_MEMORY` / `INVALID_CONTENT` / `所有兜底尺寸都注册失败` 就是池耗尽，此时**任何星空类截图与帧率读数都不可信**（2026-11-07 实测：耗尽时帧间隔 8 s，冷启后 17–300 ms）。冷启动后 `adb forward tcp:8766 tcp:8766` 要重设 |
| **模拟器截图** | ✅ `adb shell screencap -p` **能拿到空间内容**（2064 × 2208）。不要引用旧结论「截图全黑」，见 [capability 文档](docs/architecture/PICO-emulator-capability.md) §6.3、C12。**2026-11-21 补**：取证前**先量 `wm size` / `wm density`** —— 该日实测出现 `Override size: 688x736`（物理 2064×2208 的 1/3），导致出图只有 688×736、界面整体放大 3 倍；`wm size reset` + `wm density reset` + 冷启动可复位，但**已在跑的空间层仍按旧尺寸合成**（内容只占 `y≈134..1391` 一条横带）。见 [BUG-0163](docs/bugs/BUG-0163-emulator-display-override-magnifies-ui.md) |
| **模拟器相机位姿（2026-11-27 补）** | ✅ **可以程序化注入**：`pico-cli capture camera move --intent-json "@文件.json"`。`{"kind":"in-place","view":{"horizontalDegrees":Δ,"verticalDegrees":Δ}}` 是**增量**转向（应用侧 `surface world` 的 `forward` 同步跟随）；`{"kind":"move","direction":"forward","distanceMeters":D}` 改的是**头部物理位置**，越过安全区会被平台护界接管（`safeGuardOutOfBoundary=true`，之后所有截图都是同一张平画面）。**取证只用 `in-place`，位移用 `avatar travel`**。此前"模拟器没有相机位姿 API"的结论只对 `adb emu` 与模拟器窗口按钮成立 —— 见 KB **C89**、[`emulator-screenshot` 技能](.cursor/skills/emulator-screenshot/SKILL.md) §4.2 |
| **启动与调试入口** | 启动组件为 `com.spacetraveler/.platform.LaunchActivity`，在星空中点击「进入游戏」进舱。调试包可附加 `--ez com.spacetraveler.extra.OPEN_STAGE true` 跳过开场，或 `--ez com.spacetraveler.extra.TEST_INTRO true` 自动走开场流程，后者加 `--ez com.spacetraveler.extra.TEST_CREDITS true` 会先打开鸣谢页。 |
| **模拟器鼠标输入** | ⚠️ 只产生 **2D 触摸**（`kind=Unknown, z=0.0, target=null`），**命中不了 3D 实体**。3D 抓取/拖拽无法在模拟器验证（C13） |
| **在 `adb shell` 里过滤命令（2026-12-14 补）** | ⚠️ guest 侧是 **`sh`，不认识 PowerShell cmdlet**：`adb shell "dumpsys activity activities \| Select-String mResumedActivity"` 会回 `Select-String: not found` 并让整条命令 **exit 127** —— 这个 127 是**脚本失败，不是应用启动失败**（2026-12-14 实测：同一时刻应用 PID 在跑、日志新鲜，却有一条任务被记成 `failed`）。过滤要么在宿主侧做（`& $adb -s … shell "dumpsys …" \| Select-String …`），要么用 guest 自带的 `grep` / `findstr`。同理 `… \| grep -m1` 提前关管道会打 `Failed to write while dumping service activity: Broken pipe` 并把 `$LASTEXITCODE` 弄脏，**查询其实成功了** —— 判"应用起没起来"要看 `pidof` 与日志时间戳，不要看这两个退出码 |
| **`test-session.ps1 -Action start` 会卡在设备侧日志（2026-12-14 补）** | ⚠️ 该脚本在「启动设备侧滚动日志」那一步用 `adb shell 'nohup logcat … &'` 起后台 logcat，**这台设备的 adb shell 不返回**（实测挂 710 s 无输出），于是整条命令看起来"卡在构建"——实际**10:44 就装好包并起了应用**（`lastUpdateTime` 与 `pidof` 可证）。判据：会话目录里 `host-logcat.log` 在长大、`session.json` 尚未写出，就是卡在这一步。处置：杀掉包装进程后手工补 `artifacts\device-logs\session.json`（字段见脚本 `$state`），`-Action finish` 仍可正常收尾拉日志。设备侧 logcat 本身是起得来的（`ps -A \| grep logcat` 有它，`/sdcard/Download/SpaceTravelerLogs/live.log` 在写） |
| **模拟器上跑的是哪个包（2026-11-08 补）** | 改完代码**只跑单测 ≠ 装过机**。核对用两个时间戳对照：`adb shell dumpsys package com.spacetraveler \| findstr lastUpdateTime` 与 `Get-ChildItem app\build\outputs\apk -Recurse -Filter *.apk \| Select LastWriteTime` —— 前者早于后者说明模拟器跑的是旧包。调试端口 8766 在进入舱内后可用。 |
| **应用资源读数（2026-11-09 补）** | 可调试包里有 `res` 指令：`tools\debug\send-command.ps1 "res"` 打 CPU（单核 / 整机 + 热线程）/ PSS·RSS·峰值 / 帧统计（p50·p95·max）/ GPU；`res reset` 清零峰值与帧统计。**GPU 在模拟器设备内量不到**（无 kgsl / mali 节点、`dumpsys gfxinfo` 为 0 帧），只能取宿主 `\GPU Engine(*)\Utilization Percentage` 的 `engtype_3d`；GPU 内存记在 `com.pico.spatial.runtime` 的 PSS 里（基线见 KB C48）。采样线程按 `FLAG_DEBUGGABLE` 起，release 包没有 |
| **模拟器帧率取证前提** | QEMU 窗口**在前台**才拿得到正常帧率；失焦时 XR 运行时把 vsync 降到 1–4 fps（实测 `FRAME: 间隔均=6333.3ms`），此后任何"掉帧 / 卡顿"结论都不成立（KB C43）。**2026-11-20 补**（KB **C67**）：从**不在前台**的进程调 `SetForegroundWindow` 会被 Windows **静默拒绝**，表现为 `PxrMetric FPS=22/60` + 连拍多张**方差完全相同**（拿到同一旧帧）；解法是先 `keybd_event(VK_MENU)` 再前置（`.tmp-shots/_force_foreground.py`）。**不要**用 `ShowWindow(SW_MAXIMIZE)` 操作模拟器窗口 —— 2026-11-20 两次这样调用后 qemu 直接退出（"模拟器意外退出"）。另见 KB **C68**：系统「进入全空间」确认框在场时 `uiautomator dump` 为空、`screencap` 只剩 2D 面板层 |

> **这些路径是"本机现状"，不要写进任何脚本或 Gradle 配置。**
> Gradle 只通过每个工程自己的 `local.properties`（已 gitignore）认识 SDK。
> 完整实测记录与每个坑：[environment-setup.md](docs/handover/environment-setup.md)。

模拟器能做什么、不能做什么、哪些步骤只能真机验：
[`docs/architecture/PICO-emulator-capability.md`](docs/architecture/PICO-emulator-capability.md)。

## 7. 目录结构

### 地球示例唱片

所有 APK 构建都会读取 [10 首原版 MP3](docs/musics/SOURCE.md) 和项目内的地球贴图，自动生成 `assets/musicbox/earth.jpg`。完整的天体唱片文件包含曲目与[署名](app/src/main/assets/musicbox/SOURCE.md)。平板「天体唱片」默认收藏地球，已有地球的玩家保留自己的收藏。

只制片时运行 `./gradlew.bat :app:generateDebugEarthRecord`，输出为 `app/build/generated/assets/generateDebugEarthRecord/musicbox/earth.jpg`。构建输入见[曲目表](tools/musicbox/earth-tracks.tsv)，目录名为复数 `docs/musics/`。分享唱片时请按文件发送，图片重编码会丢掉音轨。

### 仓库布局

```
SpaceTraveler/
├── README.md                      # 本文件：唯一入口
├── .gitignore                     # /REASource/ 整个目录排除在外
│
├── .cursor/
│   ├── rules/
│   │   ├── algorithm-provenance.mdc   # ★ 算法来源合规（本项目最重要的一条）
│   │   ├── asset-sourcing.mdc         # 资产获取优先级与许可
│   │   ├── naming.mdc                 # Kotlin / Gradle 命名与单位
│   │   ├── maintain-index.mdc         # ★ 改代码就记账、会话最后一步结账（索引同步义务）
│   │   ├── modular-decoupling.mdc     # 模块按能力切、单一所有者、异步不阻塞
│   │   ├── coding-standards.mdc       # 命名与注释（每条声明必须有 KDoc）
│   │   ├── bug-knowledge-base.mdc     # ★ 修 bug 先查 docs/bugs/；旧 bug 复现只追加；>2 次强制 BDD/TDD
│   │   ├── design-first-bugfix.mdc    # ★ 修 bug 前先查设计与需求，按设计定方案（不许拿最小改动绕过设计）
│   │   ├── design-change-report.mdc   # 改设计/需求就写 docs/changes/ 修改报告
│   │   ├── research-before-decide.mdc # 无法决策时先调研
│   │   └── skill-triggers.mdc         # 触发词 → 技能
│   └── skills/
│       ├── spatial-app-dev/           # Spatial SDK 开发与验证流程
│       ├── model-generation/          # Tripo3D 生成 3D 资产（兜底手段）
│       ├── maintain-index/            # 「维护索引」：重生成 + 补探针 + --check
│       ├── autonomous-iteration/      # 「自主迭代」：上下文检查点 + 卡点调研 + 绕过账本
│       ├── organize-requirements/     # 「整理项目」
│       └── handoff-session/           # 「交接会话」
│
├── docs/
│   ├── architecture/              # ADR-0001 平台与赛道 / ADR-0002 宇宙生成 / ADR-0003 空间尺度
│   │                              # ADR-0004 Stage 能力边界与沉浸度策略 / ADR-0010 项目索引与探针
│   ├── design/                    # 玩法设计（飞行手感、档位与跃迁、星尘调参、舷窗编辑…）
│   ├── index/                     # ★ 项目索引：模块 / 文件 / 符号 + 关键词探针（先查这里）
│   ├── bugs/                      # ★ 缺陷知识库：现象关键词 / 根因 / 教训 / 复现次数 / 回归锁（修 bug 先查）
│   ├── requirements/              # 需求索引 + 会话增量清单
│   ├── review/                    # 代码审查（逐条到行；结论待修时**先看这里**）
│   ├── plans/                     # ★ 开发计划：目标 / 顺序 / 前置 / 验收判据 / 状态（接下来做什么看这里）
│   └── handover/                  # 环境搭建、交接记录
│
├── labs/                          # ⚠️ git worktree（第二个工作树，`/labs/` 已忽略、不入索引）
│   └── celestial-lab/             # 分支 `lab/celestial-lab`：天体登陆 / 外观研发（见 docs/labs/）
│
├── (兄弟目录) E:\pico\labs\pre_dev_*  # 五个预研子项目，各自独立 git 仓库（不在本树内、不入本仓库）
│                                  # 与上面的仓内 worktree 是两种形态：那边靠手工对拷，这边靠 git merge
│
├── tools/
│   ├── index/                     # 索引生成与校验（build_index.py，纯标准库）
│   ├── rea/                       # 逆向工具集成说明（默认未启用）
│   └── tripo3d/                   # Tripo3D 生成 GLB 资产 + 预算校验（与 CivilizationSandbox 共享代码）
│
├── app/                           # ✅ 已生成（模板 planar_window_container）
│   └── src/main/
│       ├── AndroidManifest.xml    # 容器声明（窗口 id / 尺寸 / 缩放策略）
│       ├── java/com/spacetraveler/
│       │   ├── Main.kt            # mainApp：默认 WindowContainer + 非默认 Stage
│       │   ├── content/           # HomePage（2D 窗口）/ UniverseStage（3D 场景）
│       │   └── platform/          # SpatialApplication / LaunchActivity
│       └── res/                   # 模板资源
├── editor-asset/                  # ← 尚未生成（等 V7 试验结论再决定是否引入）
└── REASource/                     # ← 商业游戏安装（4.01 GB），不入库、不参与构建
```

## 8. 工作约定

1. **算法来源必须可追溯**。禁止反编译 / 逆向第三方商业软件。每实现一层生成，
   先把那一层的来源（论文 / 仓库 URL / 许可证）写进文件头注释，**再写代码**。
2. **不手写 Gradle 骨架**。用官方模板；SDK 版本只写在 `libs.versions.toml`。
3. **`REASource/` 不参与构建、不入库**。里面的 4.01 GB 商业游戏及其 `.pak` 资产是第三方版权物。
4. **空间能力先查文档再写**。Spatial SDK 迭代快，引用能力时连版本一起引。
5. **模拟器 ≠ 真机，但不是"没用"**。PICO Emulator 支持**空间网格模拟 + 视频透视模拟**，
   所以 Step 3/4 的**流程**能先跑通；但帧率、发热、透视贴合精度、视觉观感只在真机上量。
   结论分三档记录：`模拟器已验证` / `真机已验证` / `未验证`
   （见 [PICO-emulator-capability.md](docs/architecture/PICO-emulator-capability.md)）。
6. **`Stage` 的坐标跨会话不稳定**。要持久就把物体挂到空间锚点上，不要存裸坐标。
7. **资产先复用 → 自建/程序化 → 公开可商用 → 最后才生成**。
8. **性能改动必须给数字**。同屏面数、draw call、帧率的改前/改后实测值。
9. **凭据不落源码**，不写进命令行参数，不回显完整 key。
10. **不把机器相关的绝对路径写进脚本或代码**。路径只出现在本文件第 6 节。
11. **文档写进 `docs/`**：取舍写 ADR，方案写 `docs/design/`，缺陷写 `docs/bugs/`，经验写 `docs/handover/`。
    **修 bug 前先查 [`docs/bugs/README.md`](docs/bugs/README.md)**：命中旧 bug 只追加复现记录，
    复现 >2 次必须先补 BDD/TDD 并每次编译后复测（见 [`bug-knowledge-base.mdc`](.cursor/rules/bug-knowledge-base.mdc)）。
    查到之后**先读设计与需求再定改法**（见 [`design-first-bugfix.mdc`](.cursor/rules/design-first-bugfix.mdc)），
    不许拿"最小改动"绕过设计口径。
12. **听到触发词先读技能**：`整理项目` / `交接会话` / `维护索引` / `自主迭代`。映射见 [`skill-triggers.mdc`](.cursor/rules/skill-triggers.mdc)。
13. **命名与注释是硬要求**：名字用意义明确的英文组合；类/函数/变量/常量都要注释，
    注释写「为什么」，长度写单位、角度写弧度还是度、位置写坐标系。
    见 [`coding-standards.mdc`](.cursor/rules/coding-standards.mdc)。
14. **无法决策时先调研再问**，尤其：SDK 版本、Spatial SDK 能力边界、赛事规则、真机行为。
15. **新增对外入口或容易改错的不变量时留探针**（行首 `@probe` 注释），本项目尚未建探针索引，需要时再补。
16. **抓取/拖拽这类交互，没跑过就不要说实现了**。模拟器命中不了 3D 实体，
    相关结论只能标「代码已写，交互未验」。
17. **所有 App 构建都要带上天文科考船的圆角黑洞飞船图标**。Debug、Perf 和 Release
    共用 [启动图标](app/src/main/res/mipmap-xxxhdpi/ic_spatial_launcher.png) 和
    [PICO 分层资源](app/src/main/res/values/drawables_3d.xml)。换图时同步更新启动图标、前景、背景和两张对应的 SDF，
    五张 PNG 均为 1024 × 1024。Gradle 在 `preBuild` 自动检查，也可以单独运行 `.\gradlew.bat :app:verifyLauncherIcons`。

## 9. 不要做

- ❌ **逆向、反编译任何第三方商业软件**（含 SpaceEngine）。EULA 明文禁止，见
  [`algorithm-provenance.mdc`](.cursor/rules/algorithm-provenance.mdc)
- ❌ 把 `REASource/` 里的任何文件、贴图、常量、参数用于本项目
- ❌ 手写 Gradle 骨架、猜 SDK 版本号
- ❌ 在 `WindowContainer` 里放大模型（会被裁切，大场景要用 `Stage`）
- ❌ **用 Tripo 生成行星、星空、舱壁大结构**（程序化或 USD，见 `model-generation` 技能开头）
- ❌ 把 CivilizationSandbox 的 `presets/`（村民 / 动物，5 cm 桌面小摆件）搬到本项目用
- ❌ 未检索资产来源就调 Tripo（先复用 → 程序化 → 公开可商用 → 最后才生成）
- ❌ 假设 `Stage` 的坐标跨会话稳定（用空间锚点）
- ❌ 用模拟器的帧率 / 发热数据当参赛材料
- ❌ 用 PICO 4 Ultra 验证本项目（它是 OS 5，跑不了 Spatial SDK）
- ❌ 引用平台能力不带 SDK 版本（Spatial SDK 与 Unity SDK 是两套东西）
- ❌ 在玩法设计没定之前先写业务代码（第 3 节第 0–2 步没做完就写代码，等于猜）
- ❌ 把赛事规则抄成本地正文（引用 + 摘要即可，原文在官网）

## 10. 术语

| 术语 | 含义 |
| --- | --- |
| Spatial App | 运行在 PICO OS 6 上、能感知物理环境的空间应用 |
| `WindowContainer` | 有边界的空间容器；`Planar`（2D 为主）/ `Volumetric`（3D 为主）。超出边界会被裁切 |
| `Stage` | 无边界的空间容器；打开时把空间切到 Full Space。大场景用它 |
| Shared / Full Space | 多应用共存 / 单应用独占 |
| `immersion` | `Stage(style = Progressive)` 的 0–100 参数：0 见真实环境，100 全虚拟 |
| `sense` | 空间感知模块：空间锚点 / 空间网格 / 平面检测 |
| `editor-asset` | Spatial Editor 工程模块，构建期编成 `.bundle` 打进 APK |
| 舱段 / `Compartment` | 房间里的一个区域被装饰成的飞船部件。**不要命名成 `Room`**（撞 Android Room 库） |

## 11. 文档索引

| 想了解 | 看哪 |
| --- | --- |
| 为什么选这个技术栈 / 赛道 | [`ADR-0001`](docs/architecture/ADR-0001-platform-and-track.md) |
| 宇宙生成怎么做、来源怎么留痕 | [`ADR-0002`](docs/architecture/ADR-0002-universe-generation.md) |
| **空间尺度与坐标怎么分层**（语义双精度 / 渲染单精度 + 浮点原点） | [`ADR-0003`](docs/architecture/ADR-0003-space-scale-and-coordinates.md) |
| **宇宙图景怎么画、黑洞/恒星/大气能做到什么程度** | [`design/universe-visuals.md`](docs/design/universe-visuals.md) |
| **驾驶与导航、分级星图、三级跃迁、舱内设施** | [`design/navigation.md`](docs/design/navigation.md) |
| 玩法还差哪些决策 | [`docs/design/README.md`](docs/design/README.md) |
| 需求与状态总览 | [`docs/requirements/index.md`](docs/requirements/index.md) |
| **已知但未修的缺陷（导航 / 表现 / 交互）** | [`docs/review/code-review-2026-11-13.md`](docs/review/code-review-2026-11-13.md) |
| **全模块 34 条缺口审查（坐标 / 自动驾驶 / 外观地形 / 星图跃迁 / 交互）** | [`docs/review/module-gap-audit-2026-11-22.md`](docs/review/module-gap-audit-2026-11-22.md) |
| **接下来做什么、按什么顺序、怎么算做完** | [`docs/plans/2026-11-22-gap-closure-plan.md`](docs/plans/2026-11-22-gap-closure-plan.md) |
| 首次建档的条目 | [`docs/requirements/notes-2026-10-30.md`](docs/requirements/notes-2026-10-30.md) |
| Spatial SDK 开发顺序与坑 | [`.cursor/skills/spatial-app-dev/SKILL.md`](.cursor/skills/spatial-app-dev/SKILL.md) |
| 要生成 3D 模型时（Tripo 兜底） | [`.cursor/skills/model-generation/SKILL.md`](.cursor/skills/model-generation/SKILL.md) |
| Tripo 工具命令、预置、额度状态 | [`tools/tripo3d/README.md`](tools/tripo3d/README.md) |
| **模拟器能做什么 / 哪些步骤只能真机验** | [`docs/architecture/PICO-emulator-capability.md`](docs/architecture/PICO-emulator-capability.md) |
| **环境怎么装的、版本号、每个坑** | [`docs/handover/environment-setup.md`](docs/handover/environment-setup.md) |
| 算法来源的合规边界 | [`.cursor/rules/algorithm-provenance.mdc`](.cursor/rules/algorithm-provenance.mdc) |
| REA 怎么接、为什么没接 | [`tools/rea/README.md`](tools/rea/README.md) |
| 赛事完整事实 | 另一仓库 `CivilizationSandbox/docs/competition/pico-space-program-2026.md` |

## 启动场景与开场音乐

首次进入从地球近地轨道开始。前墙上的黄金比例舷窗可编辑和删除。飞船每分钟保存位置和姿态，在暂停、退出和切换宇宙层级时也会保存。跃迁中保留最近的稳定位置。

**反复调试首次启动**时，将 [DebugSwitches.kt](app/src/main/java/com/spacetraveler/debug/DebugSwitches.kt) 中的 `DEBUG_FORCE_FIRST_LAUNCH` 改为 `true` 并重新编译 debug 或 perf 包。每次启动都会永久清除旧飞船存档、舷窗布局、舱内物体位姿和唱片上轨位置，保留个人设置、商城物品、航线与唱片库。正常进入会再次播放地球开场音乐。出舱再回舱不会清档。本局仍会自动保存，改回默认值 `false` 并重新编译后会读取最近一局，已清除的旧档无法恢复。release 包忽略此开关。

开场版权面板的「鸣谢列表」打开[随包离线署名页](app/src/main/assets/browser/credits.html)。开场使用[原版 MP3](https://www.scottbuckley.com.au/library/age-of-wonder/)，[许可为 CC BY 4.0](https://creativecommons.org/licenses/by/4.0/)。

'Age of Wonder' by Scott Buckley - released under CC-BY 4.0. www.scottbuckley.com.au
