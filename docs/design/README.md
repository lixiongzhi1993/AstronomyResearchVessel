# 玩法设计（仅设定与已定项）

这个目录放玩法方案与数值。**取舍写 ADR，方案写这里**，两边交叉引用，不维护两份正文。

> **名词口径看 [`../glossary.md`](../glossary.md)**：同一概念的统一名、英文名、代码名与
> 新旧对照都在那里；本目录的文档不再各自造词。

## 现状

**玩法仍未成文**，但设定已经明确到可以开始设计：

> 把房间装饰成飞船，在宇宙中航行旅游。
> **主打观光：各种天体都要能降落看风景。**

需求正文（R1–R8）见 [`core-experience.md`](core-experience.md)——
它记录了项目负责人口述的需求、从需求推出的两层结构，以及 **2026-10-30 已拍板的三处冲突**
（虚拟相机走仪表化、~~只做飞船底部~~ → **2026-11-24 改为整机**）。**2026-11-05 修订**：
观察屏取消、舷窗数量改按窗口上限、内外尺度互不约束。

舱内装置的具体方案见 [`cockpit-systems.md`](cockpit-systems.md)——
舷窗 / 传感器屏 / 操纵台 / 传送门的布局、参数与未验证项清单。

**出舱与地表移动（2026-11-24，方案已定、代码未动）**：

- [`egress.md`](egress.md)——**异空间高度解耦**（驾驶舱离地 5 m 与飞船起落架接地高度是两个量）、
  飞船整机 `starship_v1_rigged` 与起落架收放、后机身 3 个出舱口与中间接引光柱、
  **可摆放的舱内圆形传送门**、`EgressGate` 接口、`IN_CABIN → EGRESSING → ON_SURFACE → BOARDING`
  状态机、**世界平移**（平台没有相机 API）、出舱净空不足时的 ≤1 m 外移与"悬壁升起"。
- [`avatar-and-locomotion.md`](avatar-and-locomotion.md)——出舱后**两套移动**：身体走（6DoF 跟随）
  与**全息移动**（VRChat 式抛物线落点 + 松杆对齐）；二次元女性虚拟形象、51 骨含手指、
  7 条动作；**自定义形象上传**的校验纯函数与重定向契约（不做通用重定向）。
  改动依据：[`changes/2026-11-24-egress-portal-and-avatar.md`](../changes/2026-11-24-egress-portal-and-avatar.md)。

舷窗的**形状编辑器**单列一份（2026-10-31 起，它已从"固定矩形装置"变成独立子系统）：
[`porthole-editor.md`](porthole-editor.md)——三类图元叠放取并集轮廓、两级保存与融合、
重心吸附、边框粗细/颜色、设置平板、纯二维几何核心与单测范围。决策见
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

## 已定

| # | 已定内容 | 定于 | 影响 |
| --- | --- | --- | --- |
| A | **主打宇宙旅游观光**，不是生存、不是战斗 | 2026-10-30 | 去掉「资源紧张」类的核心循环假设 |
| B | **多种天体都要能降落观光**：岩质行星、气态巨行星、恒星表面 | 2026-10-30 | 生成器接口从「地表」升级为 `LandingTarget`，见生成方案 4.0 |
| C | **所有天体都能降落**（2026-11-21 纠正）：接触面 = 岩质地表 / 气巨云顶 / 恒星光球 / 黑洞事件视界 / 白矮星与中子星的星体半径；非岩质用**平坦伪高度场**，机制上不分"能落 / 不能落"。**画面口径**（尤其黑洞视界）另定 | 2026-10-30 立 / **2026-11-21 纠正**（原"气巨与恒星没有固体表面、改为悬停观光"沿用了开源项目口径，已作废） | 见 [`changes/2026-11-21-design-review-rulings.md`](../changes/2026-11-21-design-review-rulings.md) §2.4、[`landing-and-terrain.md`](landing-and-terrain.md) §11 #10 / #22 |
| D | 星体表面必须**脚踩得到**，即岩质行星要有可站立地形 | 2026-10-30 | 排除「只做轨道视角」的省事路线 |
| E | **房间就是飞船**；墙上安虚拟舷窗，用舷窗看外部宇宙 | 2026-10-30 | 决定 Portal 是核心渲染机制，见 [`core-experience.md`](core-experience.md) R2 |
| F | 房间内放**虚拟操纵台**，用手柄控制飞船飞行 | 2026-10-30 | R3 |
| G | 飞船外形 ~~只做**底部**~~ → **2026-11-24 改为整机** `starship_v1_rigged`（含起落架收放）；舱内看不到外形，外部看不到房间 | 2026-10-30 / 2026-11-05 改 / **2026-11-24 整机** | R5；内部与外部是两套渲染内容。**2026-11-05**：飞船尺度与房间尺度**互不约束**；见 [`egress.md`](egress.md) §1.3 |
| H | 后续加**出舱**：~~房间划出区域~~ → **踩进可摆放的圆形传送门** → 经控制接口 → 出现在**中间出舱口正下方**的光柱落点 | 2026-10-30 / **2026-11-24 改** | R5；②→③ 是**真场景切换**（`Mixed` → `Full`），见 [`egress.md`](egress.md) §4 |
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
| 1 | 核心循环：装修 → 启航 → 到达 → 降落观光 → 回来改造？还是边飞边改？ | ✅ **已定（2026-11-05）：A 为骨架 + B 为二级目标**（主循环 A：布置 → 出航 → 抵达 → 观光 → 回舱，一次 5–15 分钟；B：边飞边改摆放） | 见 [`core-experience.md`](core-experience.md) §0.1 |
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
| 12 | 出舱区固定一角还是玩家自己划 | ✅ **已定（2026-11-24）：都不是** —— 改为**可摆放的圆形传送门**（空间锚点持久化） | 位置由玩家摆放，尺寸固定，见 [`egress.md`](egress.md) §3 |

## 「同一间屋子」的张力的处理（2026-11-24 重写）

原担心：降落到行星表面时若把玩家传送到另一个场景，「房间即飞船」的核心机制就断了。

处理方式（**机制得以保留**）：

- **降落不等于出舱**。降落后玩家仍在房间里，房间与地表**没有共享高度基准**（异空间）。
  确定的是**驾驶舱地面距地表接触面 5 m**（俯瞰舷窗的视野高度），
  而**飞船外形按起落架真实接地高度站在地面上**（`starship_v1_rigged` 1:1 米制，不缩放）。
  两个高度是**两个独立量**，任何一方改动都不影响另一方。
- **出舱是主动的、额外的动作**：踩进舱内地板上摆放的**传送门** → 经 `EgressGate` 接口 →
  一次遮幕换 Stage（`Mixed` → `Full`）→ 出现在**中间出舱口正下方**的光柱落点。
  这一次切换是**玩家主动选择的**，不是被动传送，所以张力的代价从「机制断裂」
  降为「一次有理由的场景切换」。
- 出舱后房间被隐藏，**飞船整机出现在地表世界里**（这就是"抬头看见自己的船"）。
  回舱不要求走回原位置，只要求**回到光柱落点**。
- 出舱后玩家有**两套移动**（身体走 / 全息移动）与**一个虚拟形象**，这是新增的一层，
  不改变舱内"房间不动、宇宙动"的运动模型（地表用世界平移实现同一原则）。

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
