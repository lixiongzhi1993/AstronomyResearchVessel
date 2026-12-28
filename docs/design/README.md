# 玩法设计（仅设定与已定项）

项目正式名称为 **[Astronomy Research Vessel-天文科考船](../glossary.md#项目正式名称)**。

这个目录放玩法方案与数值。**取舍写 ADR，方案写这里**，两边交叉引用，不维护两份正文。

> **名词口径看 [`../glossary.md`](../glossary.md)**：同一概念的统一名、英文名、代码名与
> 新旧对照都在那里；本目录的文档不再各自造词。

## 现状

本版[核心循环](core-experience.md)涵盖布置、选目标、出航、抵达、舱内观光与再次起飞。设计与缺陷裁定见[审查记录](../review/2026-12-17-design-audit.md)。

> 把房间装饰成飞船，在宇宙中航行旅游。
> **主打观光：各种天体都要能降落看风景。**

需求正文（R1–R8）见 [`core-experience.md`](core-experience.md)——
它记录了项目负责人口述的需求、从需求推出的两层结构，以及 **2026-10-30 已拍板的三处冲突**
（虚拟相机走仪表化、~~只做飞船底部~~ → **2026-11-24 改为整机**）。**2026-11-05 修订**：
观察屏取消、舷窗数量改按窗口上限、内外尺度互不约束。

舱内装置的具体方案见 [`cockpit-systems.md`](cockpit-systems.md)——
舷窗、传感器屏、操纵台和传送门的布局与验证范围。四类物品的收放、调整计时和启动恢复见[舱内物品位姿存档](cockpit-systems.md#72-舱内物品位姿存档)。

中央仪表台**中间屏上的附着屏**（2026-12-04）见
[`cockpit-console-screen.md`](cockpit-console-screen.md)——三标签页（信息 / 定位 / 驾驶）、
临时目标、射线命中与页面刷新口径。

平板上的**多媒体浏览器**（2026-12-07）见
[`multimedia-browser.md`](multimedia-browser.md)——GeckoView 无头承载、进程级会话所有者、
固定「流媒体播放」标签、网页视频接管判定与返回浏览口径。
关于在飞船内打开其他应用，见 [PSP 窗口、Windows 远程操作与 Proton 可行性复评](cabin-app-windows-research.md)。

**平板上的商城（2026-12-11）**见 [`store.md`](store.md)——商品分**珍藏品**（买断、最多 1 件、
可取出 / 收起、同皮肤组替换）与**消耗品**（最多 99 件、用一件扣一件），价格全 0。
两件消耗品各带一个世界动作：**天体收藏卡**打开行星系结构图（复用 hud-2 的轨道半径 / 相位 / 配色，
[卫星沿母行星局部轨道显示](../changes/2026-12-27-moons.md)）选一颗天体收进「天体唱片」，收藏成功才扣卡、取消不扣；
**天星花蜜**取出新的即刻销毁旧的、底面吸附水平面才可采食，一朵补 200 点饥饿值，采空只剩茎。
持有规则是 `StoreState` 的四条不变式（JVM 可测），世界动作的失败**不允许**扣件数。
报告：[`changes/2026-12-11-store-app-and-consumables.md`](../changes/2026-12-11-store-app-and-consumables.md)。

**自适应帧调度（2026-12-07）**见 [`frame-scheduling.md`](frame-scheduling.md)——
三层放行（上下文 → 压力 → 节拍）、四档压力双 EMA 与迟滞、`CADENCE` / `HEAVY` 两类任务表与
**接线状态表**、三条上下文降级（浏览器盖视野 / 望远镜 2.20 m / 跃迁星图 1 Hz）、
降级阶梯 0–3 与"2/3 级为什么先不接"。数据来源是
[`perf/2026-12-07-frame-budget-and-ablation.md`](../perf/2026-12-07-frame-budget-and-ablation.md)。

**进舱与飞行的分阶段加载**　[帧数据契约 §8](frame-data-contract.md#8-进舱与飞行资源交接)说明旧资源可复用的边界、天空层挂载和地球双图交接。
[航段节奏 §8.4](render-target-tiers-and-leg-pacing.md#84-飞行中的落点预取)说明何时放行抵达，[水幕](warp-vision-filter.md)和[黑洞透镜](universe-visuals.md#黑洞透镜动画的交接)说明画面如何连续更新。
[低帧率判据](frame-scheduling.md#131-低帧率验收)与[专项实测](../testing/streaming-1217/report.md)分开查阅。

**启动与进舱**见[核心体验 §0.3](core-experience.md#03-启动与进舱)。从星空版权面板进入游戏，新档在近地轨道开局，旧档恢复飞船和舱内布置。调试宏的清档范围及关闭方式也见该节。

**飞行音频**见[音效与空间声源](flight-audio.md)及[开场和抵达音乐](flight-audio.md#43-触发与播放范围2026-12-16)。地球开场曲和跃迁抵达音乐共用距离衰减及唱片机压低规则。普通读档不触发两者。验证范围见[音频验证记录](flight-audio.md#7-验证)。

**手柄落点提示只有一套样式（2026-12-04）**见
[`pointer-cursor.md`](pointer-cursor.md)——0.7° 琥珀「环 + 心点」、五块屏的落点光标清点、
只允许的三处偏离（环宽下限 / 近黑衬边 / 白色蒙版）、摆位与可见性纪律。
代码权威在 `pointer/PointerCursorStyle.kt`；规则在 `.cursor/rules/pointer-cursor.mdc`。

**降落与出舱**

当前采用[光滑球面降落](smooth-landing-appearance.md)。玩家停靠后留在舱内，可继续观光或起飞。[出舱](egress.md)与[地表指点瞬移](avatar-and-locomotion.md)保留为历史实现，本版关闭入口。

舷窗的**形状编辑器**单列一份（2026-10-31 起，它已从"固定矩形装置"变成独立子系统）：
[`porthole-editor.md`](porthole-editor.md) 涵盖自由平面编辑、轮廓合并、[持续环境检测](porthole-editor.md#601-持续环境检测)、[重启恢复](porthole-editor.md#21-布置存档)和[重叠处理](porthole-editor.md#62-真实舷窗重叠处理)。决策见
[ADR-0006](../architecture/ADR-0006-porthole-custom-shape.md)。

生成侧另有一份方案稿（不属于玩法）：[`universe-generation.md`](universe-generation.md)——
四层接口、`LandingTarget` 契约、参数表与数值算法，来源与许可证见
[ADR-0002](../architecture/ADR-0002-universe-generation.md) 第 4、5 节。

本轮新增两份方案稿（2026-10-30 调研产出，**结论未拍板**）：

- [`universe-visuals.md`](universe-visuals.md)——宇宙图景的三层结构、平台渲染能力边界
  （无相机 / 无后期 / 无天空盒）、黑洞与恒星与大气的伪造方案、可商用资产清单。
- [`navigation.md`](navigation.md)——「房间不动、宇宙动」的运动模型、四级 3D 星图、
  三级跃迁的时间线与参数、舱内设施清单（必须 / 建议 / 后续）。
- [`starmap-linkage.md`](starmap-linkage.md)——星图导航联动的**完整规格**：需求条款 R1–R15、
  四段联动序列（缩小 → 平移 → 取景 → 锁定）、尺度阶梯与前置判断、取景公式、
  航点折叠与虚线、**起点段独立配色**、玩家优先、与现状的差距清单（G1–G11）、需求原文（§12）。
- [沉浸式立方体星图](immersive-star-map.md)（2026-12-16 更新）。默认边长 1.5 m，可随手放置并水平转向，进入后外景渐暗。
  星系及更大尺度用网格选取，展开行星系后直接捏轨道上的天体。光圈内显示不透明预览。
  §5 详述手势，§7 说明星光、轨道和遮罩，§8–10 说明航点、航线和 HUD。
  3D 实体层已实施，旧桌面沙盘保留兜底，验证范围见 §13。
- [`hummingbird-companion.md`](hummingbird-companion.md)——**蜂鸟代理体「小蜂」（2026-12-08，方案稿，零代码）**：
  唤醒词 `小蜂小蜂`、六态状态机与三档录音、时序预算、感知上下文注入、8 个场景工具、
  3D 声源链路、五种飞行行为与临界阻尼参数、片段映射表、降级矩阵、P0–P4 交付顺序。
  决策见 [ADR-0033](../architecture/ADR-0033-hummingbird-companion.md)。

**2026-11-01 已实现的第一版飞行**（不是方案稿，是代码事实）：
[`flight-controls.md`](flight-controls.md)——`FlightControl` 操作契约（供模拟驾驶操作台绑定）、
街机 6 自由度参数表、`Δ`（船↔舱）/ `R`（天球↔舱）/ 只读 `A = R⁻¹Δ` 三个旋转与不变式、
整墙舷窗的选墙规则（**不定义船头**）、
4K/8K 画质档（模拟器默认 2K）、平板驾驶台与验证分档。深空天体数据见
[`../astronomy/deep-sky-catalog.md`](../astronomy/deep-sky-catalog.md)。

星尘手感的**逐个参数调参表**：[`star-dust-tuning.md`](star-dust-tuning.md)——
长度 / 密度 / 亮度三个旋钮各改哪个常量、派生量怎么换算、调参纪律。
**参数定稿排在功能调试之后**，现在不改数值。
斜向大窗偏稀的**方案 2（走廊 ∪ 窗裁剪球）**仅调研、现行维持走廊：  
[`star-dust-volume-union-research.md`](star-dust-volume-union-research.md)。

**档位化飞行与跃迁导航（2026-11-01，已拍板，M0+M1 已实现；2026-11-15 跃迁档改按距离分级）**：
[`throttle-tiers-and-warp.md`](throttle-tiers-and-warp.md)——术语规范化（"河系星系"→星系）、
**十档速度模型**（亚光速 / 行星系超巡 / 8 段跃迁阶梯，首尾相接、比值 10.4077，
顶档 75.723 Mly/s = 20 分钟横跨可见宇宙直径）、档位状态机与"越界档"、
两个轮盘 + 两个滑块的控制面、8° 捕获锥 + 60° 兜底与 10 秒退出窗口、
退出落点规则、M0–M5 分期。**结构降档保留**（团 → 星系 → 行星系逐级降一档），
再叠加 `min()` 的距离降档。改版报告：
[`changes/2026-11-15-distance-governed-warp-tiers.md`](../changes/2026-11-15-distance-governed-warp-tiers.md)。

坐标与尺度分层见 [ADR-0003](../architecture/ADR-0003-space-scale-and-coordinates.md)：
**语义坐标用 Double、渲染坐标用 float32 并做浮点原点重定**（依据：`Vector3` 是 float）。

**天体近域与地表（2026-11-01 方案；2026-11-03 P0+S2 已接线）**：
[`landing-and-terrain.md`](landing-and-terrain.md)——按张角分 T0–T4；`BodyScale` 唯一半径；
全体类型可降落（§11 #8）。**已落地**：眼外钳制、表面刷回、强制退超巡、行星 T1 `SphereProxy`。
**未落地续作计划**（注视锥 / 分类型视觉 / T2–T3，含文献）：  
[`landing-next-implementation-plan.md`](landing-next-implementation-plan.md)。

**行星系导航与虚拟信息导航系统（2026-11-03 方案稿；逃逸锥已落地）**：
[`navigation-hud.md`](navigation-hud.md)——参考 Elite Dangerous：细黄色实线轨道弧、
逃逸圈黄色虚线圆（画的是背对天体的 60° 逃逸锥）、透明的淡黄发光侧面板（注视展开）。
**已落地**：干扰范围判定 + 逃逸锥放行升档 + 会话只读状态位；圈与面板待实施（N1–N4）。

**导航球与锚点模型（2026-11-04 已实现）**：
[`nav-sphere.md`](nav-sphere.md)——第三层虚拟数据，以**锚点模型**为基准：
球面画 4 条中空黄准星（船头）+ 世界固定的 60° 逃逸虚线圆（背离干涉天体）。
**概念前提**：房间是飞船内的「异空间舱室」，球面与房间**无绑定**，球心/朝向由锚点模型
位姿（= 房间外飞船的位姿）决定，因此球半径可以大于房间。所有几何参数用**角度**描述、
网格建在单位球上按半径缩放，实现"线宽与字号不随半径变化"。见
[`../changes/2026-11-04-nav-sphere-anchor-and-other-space-cabin.md`](../changes/2026-11-04-nav-sphere-anchor-and-other-space-cabin.md)。

**飞行遥测与探针台账（2026-11-25 已实现）**：
[`flight-trace.md`](flight-trace.md)——`FlightTrace` 三级开关（编译期常量 / `log on|off` /
会话计数）、六个通道（跃迁 / 天球 / 星系贴图 / 档位 / 导航 / 航线降落），以及
**P01–P17 探针台账**（位置、行号、判据、上线清理方式），用来记录"渲染了哪些星系、
切了几次天空球、换挡几次、导航球光点与准星差多少"。导航球球面坐标口径见
[`nav-sphere.md`](nav-sphere.md) §3.1；光点偏离准心的三个来源见
[`../bugs/BUG-0190-nav-target-dot-off-reticle.md`](../bugs/BUG-0190-nav-target-dot-off-reticle.md)。

**天空背景与抵达逼近（2026-11-02 夜，方案稿；三条已拍板、代码未动）**：
[`sky-backdrop-and-approach.md`](sky-backdrop-and-approach.md)——三件事：
① 背景是一份**只在太阳附近成立**的观测数据，切换的单位是「天空剖面」（底图 + 星点源 + 深空源），
且**只能"藏"不能"溶"**（半透明交叉淡入会踩 §6.5 的排序坑，`DrawOrderGroup` 只支持半透明）；
② "天空永远在最底下"**今天已经成立**（`OPAQUE` + `depthWrite=false`，与距离无关），
真缺陷是**球心在窗上、眼睛不在球心** ⇒ 玩家走远会球面翻转；而 `10 m` 半径会让侧头 0.3 m
横移 **1.72°**，VR 里读成"天是 10 m 外的墙"，所以半径要与远平面一起议；
③ 抵达**现在是纯缩放**（距离是常量、只乘半径），改成"由远及近"只需**压缩比恒定、距离做动画**
——两者单眼画面等价，**只有视差能区分，截图证不了**。1 px 起点 ⇒ 9.4 km（`R=3.56 m`），
远平面**至今未验证**，是本文唯一的开工门槛。
**已拍板**：不写母星系字段 / 开局用真实照片、其余全部程序化 / 最大贴脸角 38.7°。

**星系模型与跃迁分级下潜（2026-11-15，方案已定、代码未动）**：
[`galaxy-model-and-approach.md`](galaxy-model-and-approach.md)——把子项目 `pre_dev_sky_lab` 的星系生成
（`GalaxyFactory` / `GalaxySampler` / `GalaxySceneRenderer`）接进正式工程：星系在窗外有**三种表示**
（光点 < 3 px / 贴片 3 px–6° / **3D 点云模型**，且只有跃迁目标能升级到模型）；
逼近改成**六段**（光点 → 光斑遮挡 → 光斑变暗露出模型 → 完全贴脸 → 所有点拉成直线光束 → 白闪换天），
**作废"impostor 半角 2.2° 封顶"和"窗口一开就换底"两条旧结论**；
跃迁抵达上级结构改成**航点**（团 → 星系 → 行星系逐级下潜、速度重标定不清零、每降档抖一次），
只有行星系终点保留 10 秒窗口与落点。决策：[ADR-0020](../architecture/ADR-0020-galaxy-model-and-tiered-warp-descent.md)、
报告：[`changes/2026-11-15-galaxy-model-integration-and-tiered-warp.md`](../changes/2026-11-15-galaxy-model-integration-and-tiered-warp.md)。

**虚拟天体开关与停靠层级上延（2026-11-16，第 1–4 步与 5a 已实现、5b / 6 未做）**：
[`virtual-body-mode.md`](virtual-body-mode.md)——平板新增「开启虚拟天体」（默认开）。开着时用生成物
把宇宙填满；关掉后**终点 = 该目标有真实数据的最高层级**：只有星系数据就停在星系旁、只有团数据
就停在团旁，与行星系一样占 **60° 全角**、一样开 10 s 窗口、一样 50°→60° 刹车。
团 / 星系停靠时 60° 内是**光点 + 大量大小不一的星系贴图 + 与该结构光谱对应的体积雾**，
没有可锁定的内部天体（星表没有成员表）。朝已停靠结构推油门不升跃迁档、HUD 提示
「当前目标无法继续靠近」；星图手动锁定它后面的目标可以飞过（像穿过光点体积雾）。
真实模式的目标集合 = 38 053 群 + 265 团 + 173 星系 + 银河系 + 太阳系；
已知缺口：Messier 天体在星表里没有距离列，关闭虚拟天体时去不了仙女座。
决策：[ADR-0020](../architecture/ADR-0020-galaxy-model-and-tiered-warp-descent.md) §6、
报告：[`changes/2026-11-16-sixty-degree-docking-and-virtual-designation.md`](../changes/2026-11-16-sixty-degree-docking-and-virtual-designation.md) §2.3。

**行星系轨道模型（2026-11-16，判据已落地、同构待做）**：
[`planetary-orbit-model.md`](planetary-orbit-model.md)——轨道线**逐天体判**：环双星行星必须
`a ≥ 2.8 × 分离度` 才画，站不住的只画天体不画线（旧实现"三星系统一刀切不画"已作废）。
同时定下星图与抵达共用一份 `SystemRecipe(pgc, ordinal, seed)`：星图画缩略圆环、
抵达画真实椭圆，几何同源。实现在 [`OrbitStability`](../../app/src/main/java/com/spacetraveler/starmap/OrbitStability.kt)，
报告：[`changes/2026-11-16-arrival-choreography-and-action-pacing.md`](../changes/2026-11-16-arrival-choreography-and-action-pacing.md)、
[`changes/2026-11-16-chart-data-authenticity-and-lazy-targets.md`](../changes/2026-11-16-chart-data-authenticity-and-lazy-targets.md)。

**逼近节奏与天球跟随（2026-11-15，方案已定，代码未动）**：
[`approach-pacing-and-sky-follow.md`](approach-pacing-and-sky-follow.md)——四条需求拆成三件事：
① 天球随船位置变（方位角靠旋转免费、半径 / 高度按 0.30 / 0.40 kpc 阈值重烘 128×64；
母星系也跟随，用离线观察者网格保画质）；② 逼近调度器（10–100 s 飞行 + 5–10 s 表演，
闭环 `v = 2 · D / T_remaining`（`p = 2`，速度线性降到 0；`p = 1` 是**中性解**、永不减速，
见 [BUG-0106](../bugs/BUG-0106-top-tier-arrival-white-flash-target-loss.md)），
上限 `max/min(本档上限, 距离上限)`；**"顶档 1.5×"与"越界到上一档下限"
两条旧结论已在 2026-11-15 作废**，因为 8 段阶梯首尾相接）；
③ 多尺度视觉（贴片 → 点云 LOD，点径恒定、点数递增，行星系贴脸 30° 半角，
只有星系级白闪）。含 P0–P4 分期与 P0 必须实测的三项。

**跃迁疾驰档视觉（2026-11-15，R1–R6 已实现并在模拟器验过切档）**：
[`warp-vision-filter.md`](warp-vision-filter.md)——`tier ≥ JUMP_SECTOR` 的巡航段撤下天球
（不再排烘焙），改成①星尘直线光束、②≈1 s 内船尾生成当前星系模型快速后掠、
③红移 / 蓝移**前后 30° 双水幕**（贴在梭形外壁上，轴上最亮、30° 边缘淡到全透明，
档位越高越破碎、波速越快；降档按 0.45 s 淡出）、④梭形透镜扭曲
（横向压缩强、前后弱，`R/L` 0.55 → 0.12），且**中轴光束笔直、越靠边缘越贴壁**
（几何映射 `WarpLens`，不依赖后期通道）。含 7 条验收判据与 4 张参数表。
**触发边界是"逼近相位 ≠ `PERFORMANCE`"**（`APPROACH` 不退），理由见
[BUG-0101](../bugs/BUG-0101-warp-shear-never-activates.md)。

算法与数据源的**调研底稿**：[`sky-generation-research.md`](sky-generation-research.md)——
四种行业做法与取舍、可移植开源实现的许可逐项核实（Celestia 是 GPL-2.0、Stellata 是 AGPL-3.0，
**都不能抄代码**）、专业天文数据表（ESO / NASA SVS / HYG / OpenNGC / Gaia 的许可与边界）、
密度场与尘埃盘的文献参数（Jurić 2008、Drimmel & Spergel 2001、Ringermacher & Mead 2009）、
亮度锚点（Leinert 1998），以及"真实天体力求还原"的逐项差距清单。

近景地形 / 水体 / 云雾的**对标调研**：[`surface-visuals-research.md`](surface-visuals-research.md)——
《Voidstruck》的 WebGPU/WGSL 管线拆解（烘焙 texture array、GPU clipmap、16 步地形自阴影、
天空-云反射水体、积云 puff 公告板、抖动透明），与本项目逐项对照后的结论是**差距只在三处**
（地形无方向性阴影、水面反射为单色、无终色调），而水的结构、云影、AO、雾我们都有；
同时记录了 **PolyForm Strict 1.0.0 ⇒ 不得抄代码、只能借公开方法**这条硬约束。

体积云 / 地表 / 环境光照的**第二份对标调研**：[`petalwake-and-star-citizen-research.md`](petalwake-and-star-citizen-research.md)——
逐文件拆解 Petalwake（MIT）的 `clouds.js`：体积云 **ray-march 一次烘成 4096×1024 经纬图**、
密度场四件套（覆盖 fbm + 每格塔高 + 反相 worley + 细节 worley）、受光四件套
（多散射近似 / 高度环境光 / 三叶 HG 相位 / powder），以及它离线地形里的**水滴侵蚀**与**地层悬崖**；
《星际公民》只取官方月报与演讲描述（VDB 分块 ray march、多散射 LUT + 臭氧 + 云感知、
温度/湿度推 biome、medium tiles）。结论：**我们缺的是云的形状核与受光模型，不是渲染架构**——
W1 形状核（worley + 塔高）与 W2 受光模型是可纯函数落地、最该先做的两条；
VDB / clipmap / medium tiles 明确不取。**结论未拍板**。

**远场云 LOD 与边缘半透明的第三份调研**：[`cloud-lod-and-translucency-research.md`](cloud-lod-and-translucency-research.md)——
把「云太近、天空太远」翻译成几何：天空壳固定半径时**仰角就是距离**（`d = 云高 / sin 仰角`），
而云穹顶的 8° 仰角门把 90 km 以外的云整条裁掉 ⇒ 远云现在**根本不存在**；给出量级
（远带用粒子铺满约需 6.5 万片 / 240 万顶点 = 现状 54 倍）、三条候选（顶点色双层 / 真贴图
impostor / 运行时烘焙）、以及「绑贴图整层不画」可能是缺 `uv0` 的待验假设与 2×2 探针设计。
**结论未拍板**。

**天空载体的第六份调研（2026-12-10，便宜且好看的天空）**：
[`sky-visual-alternatives-research.md`](sky-visual-alternatives-research.md)——
起因是逐层归因实测把「灰蒙蒙像雾的滤镜」指到了**全屏体积步进的合成天空着色器**：其他六层全关时它仍值
**22–55 ms**，关掉它地表空载是 **11.1 ms**（90 Hz 的全部预算），而 `cloud off` 只置 `coverage` ⇒ 帧时**一点不变**
（所以"关云没差别"证明的是"载体贵"，不是"云不贵"）。把业界做法与本平台约束对完之后给六个候选，
推荐 **天空 = 解析 Preetham（`Custom Function`，0 次贴图采样）+ 云 = 3 层预烘视差贴图壳**：
前者买 V1–V3（太阳晕 / 方向性渐变 / 暮光），后者买 V4（云体积），且后者已有真机 27.3–35.8 fps 的实测。
**结论未拍板**（S1 要不要立刻把默认切回顶点色，属负责人取舍）。

**大气 / 体积云 / 地形的第四份调研（tellux）**：[`tellux-reference-analysis.md`](tellux-reference-analysis.md)——
先拆开了它的真实来源：**tellux 自己没写大气与云**，那是 `@takram/three-atmosphere`（Bruneton 预计算
LUT）与 `@takram/three-clouds`（Skybolt 系四层密度场 + Kulla 八阶多次散射 + 级联 Beer 阴影图），
两个仓库都是 MIT；tellux 的原创业绩是**云与大气的联合积分**（分部积分，不用"前沿深度"一次透视）。
结论：可借的是**四条公式**（形状高度函数、覆盖度连续映射、密度剖面、多次散射几何级数）与
**联合积分**，不可借的是逐像素 200–500 步 raymarch、STBN 抖动、TAA 重投影、瓦片流的**数据源**（网络 / `quantized-mesh`）与贴地分类
（调度架构是否可借，2026-11-28 已单独立项：见下条）。
与我们差距最实的三条：云背光面发黑（无多次散射）、云与大气单一深度耦合、边缘软化受顶点密度上限。
**已顺手做了一次外部口径对拍**（§2.3）：把他们的系数换成垂直 τ 后，我们的瑞利 β 只差 **+0.15% / +0.58% / +0.67%**
（那 6% 的 τ 差全来自标高 8.43 vs 8.0 km）⇒ **瑞利标定确认无误**；米氏 τ 差 7.5× 是日晕标定所致、不改；
新记两条可选项：米氏缺吸收（`ω`）、臭氧比公开截面低约 26%。
**结论未拍板**。

**生成路径清单（唯一索引）**：[`generation-paths-inventory.md`](generation-paths-inventory.md)——
把「分带 / 路径 / 载体」三个词拆开，分别列出**天体外观**（`APP-1`…`APP-9`：圆面图集、球面代理、
窗面着色器、恒星烘盘、黑洞透镜、致密星结构、星系模型、深空图集、行星环）与
**天体表面世界**（`SURF-1`…`SURF-13`：曲壳带、环带地形、地形材质双路、气巨流体层顶、光球表面、
大气穹顶、空气透视、云穹顶、云团粒子、近景细节、地平线阴影、瓦片流地表、云光栅步进），
并给出**天体类型 × 路径矩阵**。新增 / 换 / 删路径都先改这张表。

**瓦片流地表世界（已实现，`T3` 默认）**：[`tiled-terrain-path.md`](tiled-terrain-path.md)——
有大气行星的**瓦片流地表世界**（`SURF-12` / `TiledTerrain`）：把 `T3` 地形从"脚下 4 环 × 3×3"
换成**立方球四叉树 + 屏幕空间误差细化 + LRU 缓存 + 父级兜底**；瓦片源仍是我们自己的程序化高度场。
动机是三条实测：覆盖只到 **1948 m**（真实地平 **11.6 km**）、细化不看视向、槽位一满就冻结最外环。
同时**修正**上一份调研 §9 的「我们没有它的 LOD 问题」——被证伪的是这一句，不是"不接瓦片数据源"。
已定：云的载体选 **GPU 逐像素（`SURF-13`）**；地形细节选**片元程序化 + 单张全局细节贴图（只进相对亮度）**
+ 解析法线，**不接逐瓦片影像 / 外部影像源**（§8.1 已于 2026-11-29 修正，原"不引任何贴图"的依据被实测推翻）。

**连续地形调研（2026-12-11，方案待拍板）**：
[`continuous-terrain-research.md`](continuous-terrain-research.md)——回应"地形存在不连续拼接"：
实测相邻块级别差 ≥ 2 时粗块弦与真实地表差 **30.9 m**（5 m 眼高，63 叶），
裙边按 `0.05 × 块边长` 下拉（L11 = 244 m）把缝盖成**幕墙**；给出四条可断言判据
（水密 / 裙边只兜浮点 / 光照连续 / 无洞无幕）与五条候选（推荐先做**边界缝合**，
不加顶点、不改覆盖），并列出需要开发人员拍板的三项。

**无缝登陆总体架构（提案，2026-12-11，待拍板）**：
[`seamless-landing-architecture.md`](seamless-landing-architecture.md)——回应"接近天体时整颗天体消失、
只剩一块远景地形"：现状是四个表示层在三个边界上互相换人且每次都关掉旧层；提案改成
**全球壳（常驻） + 接管环 + 近层 + 大气壳**四层叠画，只有"新层盖满旧层可见范围"才允许收旧层。
含开源对照（KSP scaled space、Gaia、NoMansSkyThreeJS、CDLOD、Cesium `forbidHoles`）与 P0–P5 分阶段。

**这条路径的开发经验（复盘）**：[`tellux-surface-path-lessons.md`](tellux-surface-path-lessons.md)——
十二条经验（分带/路径/载体分离、纯函数先行、调度形状 vs 调参、判据随实测改口径、加槽前先做单常量 A/B、
`ε` 不许虚报、日志把"块数"与"覆盖"分开打、值噪声豹纹的数学根因、贴图按物理边长且不带色相、
"未核实"决策被反证后怎么改、云面积必须用 α 解算、取证流程本身的三个缺陷），
加一份反面清单与"接手先看的三笔账"（真机帧预算 → `ε` 到 1 px → 人眼判据）。

**与 tellux 的视觉对齐规格**：[`tellux-visual-alignment.md`](tellux-visual-alignment.md)——
从本地克隆的 tellux `858bda3` / three-geospatial `b012ad0` 源码里逐项取出参数：云的三层高度与密度、
半圆剖面、覆盖度 remap、双瓣 HG（0.7 / −0.2 / 0.5）、Powder（0.8 / 150）、多散射阶数、
地形 `errorTarget = 1` / 30° 折角法线 / 平滑裙边、AgX 与曝光 5、夜间光照数值。
并**逐条写明不能对齐的部分与原因**（无逐瓦片影像数据源、无后处理入口、固定色调映射曲线），
给出预补偿 LUT 的做法与三项前置探针。**这就是"视觉效果尽量对齐"的可执行定义。**
§4.3 进一步拆开它**近景地形材质/贴图**的真实来源（逐瓦片 256² 影像合成 ≤10 层、`roughness 1`/`metalness 0`、
影像 ε 参与 LOD、逐层昼夜透明度、单层快路径）——结论是**差的只有 albedo 信息量，不是材质模型**，
由此新增 **M1 带宽限制**（实现取 `min(|dFdx|, |dFdy|)`，不是 `fwidth`）与 **M2 曲率 AO**（挂起）；
§4.6 记 Cesium 等外部数据源**全部放弃**（授权不可商用）。**细节贴图 ≠ 影像贴图**：
单张全局照片细节贴图已落地（`§8.1.1`），逐瓦片影像仍不做。

**降落时"表面世界加载不顺畅"的第五份调研（2026-11-30，对标 + 现场日志）**：
[`landing-world-transition-research.md`](landing-world-transition-research.md)——
用户反馈「降落过程画面经常突变，像是按距离无级加载有问题」后，把现象拆成**三件不同的事**并用
02:27–02:29 地球起降日志逐条对上：**A 真实几何只在 `h ≤ 87 m` 才存在**（`1.2 × 地平距 ≤ 40 km` 反解）、
**B 装配起点与可见起点是同一个高度门**（`槽位建满 64 个 2629 ms`，而 `T3 接管` 在 `离地 5.47 m`）、
**C 误差预算饱和**（实测 `ε=27.5…289 px` vs 目标 12/26/55/110，`叶=63` 贴 64 上限）。
对标 SpaceEngine（同一棵立方球四叉树从轨道画到地面、祖先纹理最多跳 3 级）、
KSP PQS（`fadeStart/fadeEnd` 60→120 km 两层重叠 + `planetOpacity`）、
《星际公民》（统一 4 km 瓦片 + 气候数据无缝混合 + v5 远景着色器"替未加载资产画画"）、
《无人深空》GDC 2016（立方球 + 对偶等值面 + LOD 重叠混合）、
CDLOD / Geometry Clipmap（15%–30% 距离带顶点 morph）、Cesium / OpenSpace（1 s LOD 过渡、
旧瓦片等新瓦片淡入、互补抖动）。给出**甲**装配与所有权解耦（1–2 天，建议先做）、
**乙**T2↔T3 时间交叉（2–4 天）、**丙**让世界在 87 m 以上也存在（抬视距 / 粗壳，先量深度）、
**丁**细化交叉（先做 2 块抖动 A/B）四条路，外加可断言判据与 6 条未决项。**结论未拍板**。

**2026-12-06 两份新增方案稿（都不是玩法设定，是能力方案）**：

- [`parallax-texture-cloud-plan.md`](parallax-texture-cloud-plan.md)——地表云从**体积步进**改成
  **几何视差贴图云**：世界锚定的多层球面壳（1.5 / 5.6 / 9.4 km）+ 预烘贴图，
  视差由壳的真实半径差给出；远带合成一张、近带分层，降级链从最高层开始砍。
  依据是真机实测（体积云 2.4 fps、云量置 0 仍 3.4 fps）。
- [`in-app-vr-browser-research.md`](in-app-vr-browser-research.md)——Full Stage 独占导致
  "看视频必须摘头显退出"，规划**应用内浏览**：先做视频（2D / 3D SBS·TB / 180° / 360°，
  投影与几何是纯函数 + 自建网格，解码用 Media3），网页浏览留给平台问号 Q1/Q2 实测后定；
  候选引擎 **Wolvic**（MPL-2.0，官方支持 Pico 系）。

**T3 接管高度能不能从 545 m 抬到 800 m～数 km（2026-12-11，真机反馈驱动，结论未拍板）**：
[`t3-takeover-altitude-research.md`](t3-takeover-altitude-research.md)——
用户真机看到"舷窗外只有一层贴在圆窗上的 2D 带锯齿图层、没有距离感"，根因是 800 m 时
`1.2 × 地平距 = 121 km > 100 km` 上限，T3 被门关掉、退回 T2 窗面 128×127 平面图。
调研把"缺多少"换算成**俯角差**：800 m 上只画到 100 km 与真地平线的角差是 **0 px**，
且现场日志证明**63 块计划已经画到地平线**（`覆盖=100958m 地平=100958m`）——
所以推荐**只改接管门为角差判据**（A），不抬 `ceiling`（B 会同时推高天空层半径与深度量子）；
≥1.5 km / 数 km 给出为何不可行，以及落地前必须补的 V1–V6 验证。

## 已定

| # | 已定内容 | 定于 | 影响 |
| --- | --- | --- | --- |
| A | **主打宇宙旅游观光**，不是生存、不是战斗 | 2026-10-30 | 去掉「资源紧张」类的核心循环假设 |
| B | **多种天体都要能降落观光**：岩质行星、气态巨行星、恒星表面 | 2026-10-30 | 生成器接口从「地表」升级为 `LandingTarget`，见生成方案 4.0 |
| C | **所有天体都能降落**（2026-11-21 纠正）：接触面 = 岩质地表 / 气巨**流体层顶（10 bar）** / 恒星光球 / 黑洞事件视界 / 白矮星与中子星的星体半径；非岩质用**平坦伪高度场**，机制上不分"能落 / 不能落"。**画面口径**（尤其黑洞视界）另定 | 2026-10-30 立 / **2026-11-21 纠正**（原"气巨与恒星没有固体表面、改为悬停观光"沿用了开源项目口径，已作废）；**2026-11-23 接触面从云顶改流体层顶** | 见 [`changes/2026-11-21-design-review-rulings.md`](../changes/2026-11-21-design-review-rulings.md) §2.4、[`landing-and-terrain.md`](landing-and-terrain.md) §11 #10 / #22 |
| D | 星体表面必须**脚踩得到**，即岩质行星要有可站立地形 | 2026-10-30 | 排除「只做轨道视角」的省事路线 |
| E | **房间就是飞船**；墙上安虚拟舷窗，用舷窗看外部宇宙 | 2026-10-30 | 决定 Portal 是核心渲染机制，见 [`core-experience.md`](core-experience.md) R2 |
| F | 房间内放**虚拟操纵台**，用手柄控制飞船飞行 | 2026-10-30 | R3 |
| G | 飞船外形 ~~只做**底部**~~ → **2026-11-24 改为整机** `starship_v1_rigged`（含起落架收放）；舱内看不到外形，外部看不到房间 | 2026-10-30 / 2026-11-05 改 / **2026-11-24 整机** | R5；内部与外部是两套渲染内容。**2026-11-05**：飞船尺度与房间尺度**互不约束**；见 [`egress.md`](egress.md) §1.3 |
| H | 出舱入口已关闭，保留传送出口台与地表场景实现 | 2026-12-14 | [降落决策](smooth-landing-appearance.md) |
| I | ~~降落后**飞船底部距地表 5 m**~~ → **降落后驾驶舱地面距地表 5 m**；飞船按**起落架真实接地高度**落地 | 2026-10-30 / 2026-11-05 明确 / **2026-11-24 修正** | R5；**5 m 只有这一个定义**（驾驶舱离地），与起落架高度**解耦、永不相减**。见 [`egress.md`](egress.md) §1 |
| J | 内存**上限 8 GB**：**模拟器阶段硬上限**（本机内存不足）、**真机阶段软上限**，优化是必做项 | 2026-10-30 / 2026-11-05 分档 | R6；分项预算待首测后定，见 [`core-experience.md`](core-experience.md) §5 |
| K | 开发期用「先构建 APK、再单开模拟器」的串行流程 | 2026-10-30 | R8；规避本机 15.8 GB 内存踩线 |
| L | **虚拟相机屏改为「空间传感器视图」**（C1 路线 B） | 2026-10-30 | 平台无离屏渲染与第二相机；**副作用：不占 Portal 预算**，见 [`cockpit-systems.md`](cockpit-systems.md) §4 |
| M | ~~飞船外形只做底部~~ → **整机已交付**（`starship_v1_rigged`，14.19 × 6.06 × 17.44 m） | 2026-10-30 / **2026-11-24 改** | C2；出舱镜头与"抬头看见自己的船"同时满足 |
| N | Portal 预算：**只由舷窗占用**，模拟器 ≤ 6 扇 / 真机不设上限（平台上限 8 对）；**预算不按活跃度分配，渲染按活跃度开关**（ADR-0017 C 档关 Portal） | 2026-10-30 / 2026-11-05 改 / **2026-11-21 措辞修正** | C3；观察屏**整项取消**，原「舷窗 4 + 观察屏 1 = 5 对」「同屏活跃 ≤ 2」两条作废。见 [`cockpit-systems.md`](cockpit-systems.md) §0、§2.3 |
| O | 按推荐方案制定舱内系统方案 | 2026-10-30 | [`cockpit-systems.md`](cockpit-systems.md) |
| P | **运动模型：房间不动、宇宙动**（「速度」是标量，玩家从不被物理加速） | 2026-10-30 | [`navigation.md`](navigation.md) §0.1；XR 里唯一不穿墙不晕动的做法 |
| Q | **视觉风格：风格化低模 + 强发光** | 2026-10-30 | 程序化为主、不做照片级；与平台"会发光、不会模糊"同构，见 [`universe-visuals.md`](universe-visuals.md) |
| R | **引入 PICO Spatial Editor，但先做 V7 试验**（能否加载 `.bundle` / 能否读场景颜色） | 2026-10-30 | 决定自定义着色器能否作为视觉主力，见 [`universe-visuals.md`](universe-visuals.md) §6 |
| S | **跃迁是过场，但 ③ 通道段可随时跳出**，落在途中插值点（HUD 读数与落点共用同一个 `p`） | 2026-10-30 | 需要距离模型与「任意点 → 扇区 → 最近星系」查询；见 [`navigation.md`](navigation.md) §3.3、[ADR-0003](../architecture/ADR-0003-space-scale-and-coordinates.md) §2.1.1 |
| T | **沙盘：摇杆为主，手势可选**（不是二选一） | 2026-10-30 | 输入端按"摇杆必有、手势可缺"设计；手势缺失不影响任何功能可达 |
| U | **旅程天体数不限；离场即卸载，靠种子可无损重建**（卸载的是缓存，不是事实） | 2026-10-30 | 数量不限 ≠ 驻留不限；见 [`universe-generation.md`](universe-generation.md) §5.2 |
| V | **用「引力差导致的时间感受差异」吸收地表生成等待** | 2026-10-30 | 只作用于「下降」；**叙事装置，不是物理模拟**，且不得当作性能许可；见 [`universe-generation.md`](universe-generation.md) §5.3 |
| W | **承载模型 = 默认 WindowContainer + 非默认 Stage**（已实测共存） | 2026-10-30 | 一个应用只能有一个默认容器；Stage 靠 `openStage()` 打开，一次只能开一个。见 [ADR-0004](../architecture/ADR-0004-stage-immersion-and-singleton.md) |
| X | **不做沉浸度**：舱内就是**真实房间**（`StageStyle.Mixed`，真实环境永远可见） | 2026-10-30 | 实测证实代码改不了 immersion（`internal`），产品决策干脆不要这一档。**「沉浸度由玩法驱动」作废**。副作用：Mixed 的 IBL 来自真实 VST，舱内**不需要自建天空盒**。见 [ADR-0004](../architecture/ADR-0004-stage-immersion-and-singleton.md) |
| Y | **摆件由玩家自己摆放**；**船头 = 锚点模型姿态**（`A·(−Z)`）；舱内不渲染飞船模型，内外是「异空间」 | 2026-10-30 / **2026-11-05 修正** | 摆件位置**必须存空间锚点**（Stage 坐标跨会话不稳定）；**原「飞船前方 = 操作台正前方」删除** —— 操作台只是家具，摆在哪都不影响船头 |
| Z | **星系三种表示 + 跃迁分级下潜**：远景光点 / 中景贴片 / 目标星系用 3D 点云模型；抵达团、星系是**航点**（降一档继续朝成员飞），只有行星系是终点（10 秒窗口 + 落点）；降档速度重标定不清零 | 2026-11-15 | 见 [ADR-0020](../architecture/ADR-0020-galaxy-model-and-tiered-warp-descent.md)、[`galaxy-model-and-approach.md`](galaxy-model-and-approach.md) |
| AA | **终点层级由数据可用性决定**（平板「开启虚拟天体」默认开；关掉后只停靠到有真实数据的最高层级，星系 / 团也占 60° 全角、同样开窗口；前方阻挡「当前目标无法继续靠近」） | 2026-11-16 | Z 只说"上级结构是航点"，那是**有真实成员**时成立；补上"没有成员就是终点"。见 [ADR-0020](../architecture/ADR-0020-galaxy-model-and-tiered-warp-descent.md) §6、[`virtual-body-mode.md`](virtual-body-mode.md) |

> B 项带来的「飞船尺度（10⁰ m）与行星尺度（10⁶–10²⁰ m）如何统一」，已在
> [ADR-0003](../architecture/ADR-0003-space-scale-and-coordinates.md) 解决：
> **语义坐标 Double + 渲染坐标 float32 + 浮点原点重定 + 近真远假（近域 20 km 1:1，远域只保角尺寸）**。
> 仍然要实测的是阈值（20 km、压缩比），不是方案本身。

## 待定的问题

| # | 问题 | 状态 | 为什么必须先定 |
| --- | --- | --- | --- |
| 1 | 核心循环 | 布置 → 出航 → 抵达 → 舱内观光 → 再次起飞。途中也可调整摆放。 | [核心体验 §0.1](core-experience.md) |
| 2 | 房间里的真实物体如何映射成飞船部件（床=休眠舱？桌子=控制台？） | 未定 | 决定空间网格 / 平面检测的用法与交互设计 |
| 3 | `immersion` 到底做什么 | ✅ **已定（2026-11-05 终局）：完全不用** —— 不声明、不设 Progressive 调试通道、不做产品内调节 | 见 [ADR-0004](../architecture/ADR-0004-stage-immersion-and-singleton.md) §2.3 |
| 4 | 旅行是目标导向（去某颗星）还是漫游（随机遇见）？ | **倾向目标导向**；[`navigation.md`](navigation.md) 的四级星图已按此写 | 决定生成器接口（按坐标查询 vs 随机流） |
| 5 | 一次旅程多长？单次 5 分钟还是可累积数小时？ | ✅ **已定：旅程长度不限**（所去天体数不限，靠离场卸载控内存），见 [`universe-generation.md`](universe-generation.md) §5.2 | 单次会话仍是 **5–15 分钟**一段（与 [`core-experience.md`](core-experience.md) §0.1 同值），但可跨会话累积 |
| 6 | 有没有失败 / 风险状态（燃料、护盾、迷航）？ | ✅ **已定（2026-11-05）：没有** —— 无燃料 / 护盾 / 耐久，不存在不可恢复状态 | 见 [`core-experience.md`](core-experience.md) §0.2、[`navigation.md`](navigation.md) §0.2 |
| 7 | 多窗口放什么（星图 / 仪表 / 旅行日志 / 相册） | ✅ **已定（2026-11-21）**：HUD 面板组 + 平板 + 多舷窗已构成多窗口，视为满足赛事要求；航路窗口 / 旅行日志仍可做，但不再以"评分需要多窗口"为理由排队 | 见 [`changes/2026-11-21-design-review-rulings.md`](../changes/2026-11-21-design-review-rulings.md) §2.2 |
| 8 | C1 虚拟相机走哪条路线 | ✅ **已定 B**（传感器视图） | 见 [`cockpit-systems.md`](cockpit-systems.md) §4 |
| 9 | C2 是否只做飞船**底部** | ✅ **已定：只做底部**；**尺度与房间互不约束**（2026-11-05）。**2026-11-24 已改为整机** | 见 [`egress.md`](egress.md) §1.3 |
| 10 | 舷窗数量与布局 | ✅ **已定（2026-11-05）：模拟器 ≤ 6 扇、真机不设上限**（平台 8 对）；**预算不按活跃度分配，渲染按活跃度开关**（ADR-0017 C 档） | 见 [`cockpit-systems.md`](cockpit-systems.md) §1.2、§2.3 |
| 11 | ~~观察屏走真曲面还是折角近似~~ | ✅ **已结案（2026-11-05）：观察屏整项取消** | 舱内不再有观察屏，也没有 A/B 双模式 |
| 12 | 出舱区域 | 本版关闭。旧版采用可摆放的传送出口台。 | [出舱](egress.md) |

## 「同一间屋子」的张力的处理（2026-11-24 重写）

原担心：降落到行星表面时若把玩家传送到另一个场景，「房间即飞船」的核心机制就断了。

处理方式（**机制得以保留**）：

- **降落不等于出舱**。降落后玩家仍在房间里，房间与地表**没有共享高度基准**（异空间）。
  确定的是**驾驶舱地面距地表接触面 5 m**（俯瞰舷窗的视野高度），
  而**飞船外形按起落架真实接地高度站在地面上**（`starship_v1_rigged` 1:1 米制，不缩放）。
  两个高度是**两个独立量**，任何一方改动都不影响另一方。
- 本版停靠后不切换到地表场景。保留的场景切换和回舱规则见[出舱设计](egress.md)。

## 约束（已定，不要违背）

- 目标设备是 PICO Space Pro（OS 6），跑在移动级 SoC 上：**宁可少，不要卡**
- 舱内固定 `StageStyle.Mixed`，**不用 `immersion`**（ADR-0004 §4；2026-11-05 重议中，拍板前不变）
- 空间感知用 `com.pico.spatial.sense`（空间网格 / 平面检测 / 空间锚点）
- 生成算法必须自研且来源可追溯，见 [ADR-0002](../architecture/ADR-0002-universe-generation.md)
- **降落的生成不许阻塞渲染线程**，见生成方案 5.1
- **内存上限 8 GB**：模拟器阶段硬上限、真机阶段软上限；优化是必做项，见 [`core-experience.md`](core-experience.md) §5
- **Portal 同时 ≤ 8 对**；本项目**只由舷窗占用**（模拟器 ≤ 6 对、真机不设上限）；**预算不按活跃度分配，渲染按活跃度开关**（ADR-0017 C 档）
- **虚拟相机屏是仪表，不是写实画面**（平台无离屏渲染与第二相机）
- **飞船外形用整机**（`starship_v1_rigged`），且**与房间尺寸互不约束**；
  驾驶舱 5 m 与起落架接地高度**解耦**（2026-11-24）
- **飞行 / 转向中不许改与导航、姿态相关的装置**：摆放可以改，写 `Δ` / `R` / 锚点姿态的操作必须在
  速度 = 0 且角速度 = 0 时执行（2026-11-05，见 [`cockpit-systems.md`](cockpit-systems.md) §7）
- 开发期运行环境只有 PICO Emulator；结论必须标 `模拟器已验证` / `真机已验证` / `未验证`
- 实现前先跑 [`cockpit-systems.md`](cockpit-systems.md) §9 的未验证项 V1、V5

## 定下来之后

按 [`organize-requirements`](../../.cursor/skills/organize-requirements/SKILL.md) 的规则写入本目录，
并在 [`docs/requirements/index.md`](../requirements/index.md) 把对应条目从「待建」移到「已定」。
