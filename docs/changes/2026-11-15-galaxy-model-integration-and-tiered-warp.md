# 修改报告：星系模型集成与跃迁分级下潜

- 日期：2026-11-15
- 触发：用户需求（集成子项目星系生成 + 改跃迁逼近与分级逻辑）；同日 6 问 6 答拍板
- 影响面：需求 · 设计 · 代码（新增 `com.spacetraveler.galaxy`、`universe.adapter` 星系视图；改 `warp` / `flight` / `tablet` 的逼近与下潜流程）
- 决策：[ADR-0020](../architecture/ADR-0020-galaxy-model-and-tiered-warp-descent.md) · 方案：[`galaxy-model-and-approach.md`](../design/galaxy-model-and-approach.md)

> 本报告只记"从什么改到什么 + 为什么"。**本轮已落地 P0**（把子项目的星系生成算法移植成 `com.spacetraveler.galaxy` 纯算法包 + 58 条单测）；
> P1–P4（贴片重烘 / 模型建件 / 六段序列 / 内部天球）仍是方案，代码未动。

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求新增 | 星系贴片由固定 32 格形态图集 + 解析椭圆提供 | 贴片像素**改由子项目星系生成算法烘**；按角径分三档（光点 / 贴片 / 模型） | 用户：「星系贴片图也需要使用子项目的星系模型生算法中的星系贴图生成来做」 |
| 2 | 需求修正 | 逼近 = 贴片原地放大，**半角封顶 2.2°**，还差很远就闪白换天 | 逼近 = 光点 → 光斑遮挡 → 光斑变暗露出**3D 星系模型** → **完全贴脸** → 所有点**拉成直线光束** → 白闪 → 换天 | 用户：「靠近到一定的距离时白光闪烁……需要改为靠近星系时，星系从光点开始加载出星系 3D 模型，模型逐渐放大靠近，最终完全贴脸……然后星系光所有点拉出一条条直线光束，同时闪白光」 |
| 3 | 需求新增 | 抵达星系团 / 星系即终点，只能掉回超巡 | 抵达上级结构后**自动降一档**并朝最近的成员继续跃迁，直到行星系这一级 | 用户：「跃迁抵达对应天文结构时下一步将朝向低一级子天文结构继续跃迁」 |
| 4 | 需求修正 | 降档（含自动）把前进速度**清零**（`resetForwardSpeedOnDownshift`） | 自动下潜降档时速度**按新档区间重标定，不清零**，并触发一次 `TIER_SHIFT` 抖动 | 用户：「如果继续保持原速度不合理……自动降低跃迁档位（降低档位时伴随对应的飞船震动）」；拍板 `waypoint_rescale` |
| 5 | 需求修正 | 越过目标后按 `§4.5.2` 排队重锁"更大一级"；无目标时无行为 | 错过航点**只清目标、不再降档**，保持当档与速度；**越界档 + 无目标**才自动锁前方最近目标并逐级拉升 | 用户：「错过目标则保持降低后的跃迁等级/速度……或者速度在无限加速度档位则会根据自动目标继续逐级拉升」+ 对"不自动重锁"的澄清原话 |
| 6 | 需求新增 | 星系团进近 = 成员星系摊在环带 + 深空增亮 | 团级航段 = **团内弥漫光贴片 + 成员光点**（不建单体模型）；靠近时 光点 → 光斑遮挡 → 贴片/模型显现 | 用户拍板 `glow_plus_points` 与其补充说明 |
| 7 | 设计 | 星系模型未定义 | 模型 = **底盘贴片（弥散光/尘埃/核球）+ 5–6 k 点云**，一次 `createWithMeshModel`，**锁定后就建**（充能期内落地） | 平台实测：`create` 成本与顶点数几乎无关、`replace` 11.5 ms/1000 顶点（KB 06 §7.4） |
| 8 | 设计 | 无阈值 | 阈值：光点 < 3 px；贴片 3 px–6°（边长上限 512）；模型仅目标星系 / ≥ 6° | 子项目 `MIN_PATCH_DIAMETER_PIXELS = 3.0`、`DETAILED_PATCH_SIZE = 48` 及其实测注释 |
| 9 | 设计 | 家庭天球由父项目自研 `GalaxySkyModel` 视线积分 | 换子项目 `SkyModel` / `InteriorGalaxySky`，**亮度锚点（Leinert，银心 22.92 / 北银极 23.83 ±1.2 mag）一起搬** | 用户拍板 `yes_all`；锚点是现行 `GalaxySkyModelTest` 的判据 |
| 10 | 设计 | 邻近星系不处理 | 邻近非目标星系用**贴片**（≤6 颗同时在队、LRU 24、512² 上限），更远仍是光点 | 用户：「由于近处星系是逐渐放大的因此不需要星系团内每个星系都建」 |
| 11 | 设计撤销 | 10 秒窗口一打开就换底 | 窗口降级为**时钟**；换底只在**贴脸 + 拉线之后的白闪峰值**；窗口内拉杆走"短序列"（0.12 → 0.18 s） | 用户："最终完全贴脸……同时闪白光，切换背景天空球" |
| 12 | 设计撤销 | 上级结构没有落点也会进窗口流程 | **只有行星系终点**开窗口、只有它算落点；团 / 星系航段不写落点 | 与 #3 同一依据；否则会出现"拉杆无事发生" |
| 13 | 架构 | 星系能力散在 `universe`（`GalaxySkyModel` 等） | 新增纯算法包 `com.spacetraveler.galaxy`，平台绑定只在 `universe.adapter`；组合根加一行 | [`modular-decoupling.mdc`](../../.cursor/rules/modular-decoupling.mdc)、[`gpu-dual-path.mdc`](../../.cursor/rules/gpu-dual-path.mdc) |
| 14 | 代码（P0，已落地） | 项目内没有子项目的星系生成算法；`math` 里没有确定性随机与双精度 HDR 色 | 新增 `com.spacetraveler.galaxy`（10 个生产文件 + 契约 `GalaxyCloud`）与 `math/DeterministicRandom`、`math/LinearColor`；子项目 9 份星系单测一并移植 | 用户：「集成到当前父项目中替换所有星系贴图」；ADR-0020 决策 7 |

## 2. 每条变更的展开

### 2.1 星系贴片的像素来源（#1、#8、#10）

- **原来的设计**：[`sky-backdrop-and-approach.md`](../design/sky-backdrop-and-approach.md) §5 阶段 C/G⑥：
  虚空档的成员星系复用**32 格形态图集**（`DeepSkyAtlas` / `DeepSkyAppearance`），
  颜色按恒星族烘进图集，单 draw call 画 220 个成员；形态是解析椭圆 + 余弦旋臂。
- **新的设计**：像素来源换成子项目 `GalaxySceneRenderer`（同一份 `GalaxyParameters` → 三层结构：
  弥散光 / 尘埃 / 星点）。**图集结构不变**（仍是 32 格、仍单 draw call），只重烘像素；
  近距离成员另走"按 id 实时烘 32–512²"的路径（§1 表）。
- **为什么改**：解析椭圆没有尘埃、没有棒、没有核球，所有成员长得一样；而子项目能让
  "同一 id"在贴片、模型、内部天球三处都是同一颗星系——这是 #9 的前提。
- **影响**：`universe/DeepSkyAtlas`、`universe/DeepSkyTileColor`、`universe/VoidSkyLayout` 的贴图来源；
  资产烘焙步骤新增一次离线烘；运行时代码路径不变。
- **没覆盖的**：图集重烘的具体排期；512² 上限在设备侧的真实耗时（§7 R3）。

### 2.2 逼近六段（#2、#11）

- **原来的设计**：`warp/WarpSkyHandoff.kt` 把 impostor 半角封顶 **2.2°**，
  10 秒窗口一打开就清除 impostor 并在闪光壳内提交程序化底图（[`sky-backdrop-and-approach.md`](../design/sky-backdrop-and-approach.md) §1.3 现行做法表）。
- **新的设计**：六段序列（时钟 = 窗口剩余秒数）：

| 段 | 剩余时间 | 画面 |
| --- | --- | --- |
| ① 光点 | 10.0 → 6.0 s | 正前方光点，角径随距离匹配段变大 |
| ② 光斑遮挡 | 6.0 s 起 | 程序化径向光斑盖住目标，半径 → 模型 1.15 倍；后台建模型、建邻近贴片 |
| ③ 模型显现 | 3.0 → 2.4 s | 光斑透明度 1 → 0，模型从过曝（×2.5）降到 1.0 |
| ④ 贴脸 | 2.4 → 0.6 s | 模型盘半径 ≥ 1.25 × 窗面对角半角，边缘出框 |
| ⑤ 拉线 + 白闪 | 0.6 → 0.05 s | 放射贴片 + Z 拉伸（A 档）/ 第二份网格（B 档）；闪光壳抬盖 0.12 s |
| ⑥ 换天 | 峰值那一帧 | 换底图 / 星点源 / 深空源，隐藏模型与拉线 |

- **为什么改**：用户明确"不是当前贴图距离看起还有很远就闪光且背景图"；
  2.2° 封顶让"抵达"只能靠换图表达，没有"穿过星海"的体感。
- **影响**：`WarpSkyHandoff` 整体重写；`PortholeEditorHost.advanceWarpSkyHandoff` 与
  `commitDestinationProceduralSkyAtWindow` 改名改语义；`SkyBackdropTransition` 五态机**不动**（只换触发时机）。
- **没覆盖的**：拉线 B 档（第二份网格）是否要做，取决于 A 档真机观感（§7 R5）。

### 2.3 分级下潜（#3、#12）

- **原来的设计**：`FlightSession.advanceWarp` 里 `WarpEvent.ARRIVED` 只有两条路：
  越界档→`markOvershot`（转几秒后重锁更大一级）、非越界档→`arriveAtTarget`（开窗口 / 抵达 / 落点）。
  抵达团与抵达行星系走同一条路。
- **新的设计**：抵达按层级分流（`WarpDescent.planDescent`，纯函数）：

| 抵达 | 语义 | 下一步 | 窗口 | 换档 |
| --- | --- | --- | --- | --- |
| 星系团 | 航点 | 锁最近的成员星系 | 否 | 团跃迁 → 星系跃迁 |
| 星系 | 航点 | 锁最近的成员行星系 | 否 | 星系跃迁 → 行星系跃迁 |
| 行星系 | 终点 | 窗口内拉杆抵达 / 飞完落点 | **是** | 行星系跃迁 → 超巡（抵达时） |

"最近的成员"按**船头夹角最小**取，不按几何最近；一个成员都取不到 ⇒ 按错过处理。
- **为什么改**：用户："跃迁抵达对应天文结构时下一步将朝向低一级子天文结构继续跃迁"。
  旧行为下跨层级旅行是三次互不相关的跃迁，且每次都要从 0 重新爬档。
- **影响**：`FlightSession`、`TierController`、`WarpTransit`、`WarpLanding`（航段不再算落点）。
- **没覆盖的**：`JUMP_OBSERVABLE`（ADR-0019 的第 6 档）作为"起点档"时的下潜链是否同样成立 —— 见 §5。

### 2.4 降档速度重标定与抖动（#4）

- **原来的设计**：`resetForwardSpeedOnDownshift` 把前进速度设 **0**（为了"玩家主动降档"的语义），
  降档时长 `DOWNSHIFT_STEP_SECONDS = 1.0`。
- **新的设计**：自动下潜不复用这条路径。新增 `rescaleForwardSpeed(speed, from, to)`：
  按新档区间做对数重标定（`α` 先取 1.0），过渡 1.0 s，速度连续、不跳 0；
  每降一档触发一次 `ShakeModel.Presets.TIER_SHIFT`，两次降档间隔 ≥ 1.0 s。
- **为什么改**：用户："如果继续保持原速度不合理，需要改为自动降低跃迁档位（降低档位时伴随对应的飞船震动）"；
  拍板选 `waypoint_rescale`（**不清零**）。"清零"只保留给玩家自己拉降档档位。
- **影响**：`flight/FlightSession`、`warp/TierController`；`ShakeModel` 复用既有配方，不新造曲线。
- **没覆盖的**：`α` 的最终取值（§7 R6，手感后调）。

### 2.5 错过与重新捕获（#5）

- **原来的设计**：`§4.5.2` 的越过后队列只处理"锁更大一级"，与"是否有目标"无关；
  项目 2026-11-08 的硬规矩写的是"跃迁中不自动重锁"。
- **新的设计**：
  1. 抵达航点时若在**越界档** ⇒ 不下潜、不降档，清目标 + `overshot = true`，保持当档与速度；
  2. 无目标 + 越界档 ⇒ 兜底锥 60° 内取当前档 `jumpTargetKind` 的最近目标，锁定后按住 1.8 s 升一档（逐级拉升）；
  3. 无目标 + 非越界档 ⇒ 不动作，玩家自己拉杆落虚空。
- **为什么改**：用户澄清（原话）：「自动重锁的前提是错过最终目标，错过后已经自动放开错过的目标锁定，
  此时飞船处于无目标跃迁……准确描述应该是『朝目标跃迁中不自动重锁、全手动锁定』」。
- **影响**：`§4.5.2` 的语义要补一条前置条件（有目标时禁自动重锁）；`WarpTransit` 增加"无目标"分支。
- **没覆盖的**：无目标时"最近目标"若就在正后方（夹角 > 60°）怎么办 —— 按无目标处理，不硬造（与旧规矩一致），见 §5。

### 2.6 星系模型怎么造（#7）

- **原来的设计**：无。窗外星系只有贴片。
- **新的设计**：模型 = **底盘贴片**（`GalaxySliceVolume` + `GalaxySliceCompositor` 渐进合成，或一次性 768² 烘）
  + **5–6 k 点云**（`GalaxySampler` 按 `flux` 截断）。渲染半径固定 3.0 m，
  逼近靠**距离动画**（`d_start` → ≈2.4 m），不靠缩放；贴脸定义 = 盘半径 ≥ 1.25 × 窗面对角半角。
  建件在**锁定后到充能结束**之间做，一次 `create`，之后只改变换。
- **为什么改**：用户要求"加载出星系 3D 模型，模型逐渐放大靠近，最终完全贴脸"。
  平台没有自定义着色器入口、没有离屏渲染，所以"3D"只能由**几何 + 无光照加法材质**承担；
  而 `create` 是 0.5–1.0 s 级的操作，必须挑时机。
- **影响**：新增 `galaxy/`（纯算法）与 `universe.adapter.GalaxyModelRig`；`PortholeSpace` 多一个模型层。
- **没覆盖的**：24 k 顶点 + 1024² 底盘在模拟器 / 真机的帧耗时（§7 R1、R2）。

### 2.7 团级航段（#6）

- **原来的设计**：进入团内虚空档 = 成员星系摊在 14°–52° 环带 + 深空 ×1.6。
- **新的设计**：团级航段的逼近不建任何单体模型：**团内弥漫光贴片**（一张大贴片，强度随接近上升）
  + **成员光点**；靠近时成员按角径升级为贴片（≤6 颗），目标星系那一颗才可能升级为模型（下一个航段）。
- **为什么改**：用户拍板 `glow_plus_points` + 补充："不需要星系团内每个星系都建（距离远的用光点即可）"。
- **影响**：`VoidSkyLayout` / `VoidGalaxy` 的成员绘制路径，新增"弥漫光贴片"层。
- **没覆盖的**：弥漫光贴片的烘法（是否复用同一份 `GalaxyBake`）留到 P3。

### 2.8 内部天球换生成器（#9）

- **原来的设计**：`universe/GalaxySkyModel`（父项目自研）+ `GalaxySkyParameters` + `GalaxySkyTexture`，
  亮度对 Leinert 锚点 ±1.2 mag。
- **新的设计**：换子项目 `sky/SkyModel` + `InteriorGalaxySky`（含星点层 / 带星场 / 尘埃 / 旋臂几何），
  出口仍是等距柱面 `Bitmap`；**亮度锚点层保留**在父项目侧。
- **为什么改**：用户拍板 `yes_all`——内部天球与窗外模型必须同源，否则旋臂对不上。
- **影响**：`GalaxySkyTexture` 改为调用新生成器；`GalaxySkyTextureCache` 的线程与缓存键保留。
- **没覆盖的**：亮度偏差量级（§7 R4）。

### 2.9 模块切分（#13）

- **原来的设计**：星系相关代码散在 `universe/`（`GalaxySkyModel` / `GalacticSkyLayout` / `DeepSky*` / `Void*`），
  领域逻辑与 SDK 适配混在同一目录。
- **新的设计**：`com.spacetraveler.galaxy`（纯算法，禁 SDK/Android）→ `universe.adapter`（唯一 import `com.pico.spatial.*`）
  → 组合根一行注册。契约类型 `GalaxyCloud` / `GalaxyPlate` / `GalaxyAppearance` 放 `galaxy/contract`。
- **为什么改**：[`modular-decoupling.mdc`](../../.cursor/rules/modular-decoupling.mdc) 的验金石"删掉这个模块，其他模块还能编译"。
- **影响**：新包 + 三个 adapter 类；`PortholeEditorHost` 装配处加一行；既有 `universe` 文件暂不动（P4 再迁）。
- **没覆盖的**：`Vec3` / `LinearColor` 与父项目 `com.spacetraveler.math` 的查重与合并（P0 第一件事）。

### 2.10 P0 移植（#14，已落地）

- **原来的设计**：项目里只有父项目自研的 `GalaxySkyModel` / `DeepSkyAppearance`（解析椭圆），
  没有子项目那套"配方 → 密度场 → 采样"的星系生成。
- **新的设计**：
  | 落点 | 内容 |
  | --- | --- |
  | `com.spacetraveler.galaxy` | `GalaxyParameters` / `GalaxyGenome` / `GalaxyStructure` / `GalaxySeeds` / `GalaxyArmLayout` / `GalaxyFactory` / `GalaxyModel` / `GalaxySampler` / `OrderedExtinction` + 契约 `GalaxyCloud`（含 `GalaxyCloudStar` / `GalaxyDustCloud` / `GalaxyCloudBuilder`） |
  | `com.spacetraveler.math` | 移入 `DeterministicRandom`（xorshift64*）与 `LinearColor`（双精度 HDR；与单精度 `LinearRgb` 分工：顶点色 vs 烘焙累加） |
  | `app/src/test/.../galaxy/` | 子项目 9 份单测 + 新增 `GalaxyCloudTest`（同种子同点云 / 点数 / kpc 量纲 / 尘埃不透明度） |
  子项目的 `Vec3`（双精度）**没有复制**，改用父项目已有的 `DoubleVec3`；每个文件头写了来源、自研许可、移植日期与改动。
- **为什么这样切**：`modular-decoupling.mdc` 要求公开契约放模块根部、领域层不 import SDK；
  `Vec3` 复制一份会立刻出现"两份三维向量"，所以宁可改 import。
- **影响**：`math` 包多了两个类型（不与现有 `LinearRgb` / `Vec3` 冲突）；`galaxy` 是全新一级包。
- **没覆盖的**：`GalaxySceneRenderer` / `GalaxySliceVolume` / `GalaxySliceCompositor` / `GalaxyCamera`
  （都带 AWT 或属于 P1 的烘焙路径）本阶段**没有搬**；`ValueNoise3` / `CoordinateHash` 同理。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`design/galaxy-model-and-approach.md`](../design/galaxy-model-and-approach.md) | **新建**：三种表示 / 模型构造 / 六段序列 / 分级下潜 / 模块切分 / P0–P4 |
| [`design/sky-backdrop-and-approach.md`](../design/sky-backdrop-and-approach.md) | §1.3 现行做法表：2.2° 封顶与"窗口即换天"改为指针（旧结论作废） |
| [`design/throttle-tiers-and-warp.md`](../design/throttle-tiers-and-warp.md) | 新增 §4.5.3 分级下潜；§6.1 补"自动重锁的前置条件" |
| [`design/README.md`](../design/README.md) | 加一行方案稿指针 |
| [`glossary.md`](../glossary.md) | 新增名词：光斑 / 星系贴片 / 星系点云模型 / 航点 / 分级下潜 |
| [`requirements/notes-2026-11-15.md`](../requirements/notes-2026-11-15.md) | 追加本轮需求原话与 6 条拍板 |
| [`architecture/ADR-0020`](../architecture/ADR-0020-galaxy-model-and-tiered-warp-descent.md) | **新建**：决策、依据、代价、被否决方案 |
| [`changes/README.md`](README.md) | 本报告一行索引 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 通读子项目 `galaxy/` `sky/` 源码，确认可移植面（无 AWT 的纯计算） | 可移植；出口需改 `IntArray`。P0 已按此搬完配方 / 密度场 / 采样，编译通过 | JVM 已验证（仅 P0 子集） |
| `MIN_PATCH_DIAMETER_PIXELS = 3.0` / `DETAILED_PATCH_SIZE = 48` 的实测注释 | 是子项目侧实测，不是本项目数字 | JVM 已验证（子项目） |
| `create` / `replace` 的耗时 | 全部引用 KB 06 §7.4，本项目未重测 | 模拟器已验证（KB） |
| P0 移植能编译、单测全绿 | `.\gradlew.bat :app:testDebugUnitTest`：**1727 条、0 失败**；其中 `com.spacetraveler.galaxy` **58 条**（9 份移植 + `GalaxyCloudTest` 6 条） | JVM 已验证 |
| 领域层没绑平台 | `rg "^import (com\.pico|android|androidx)" app/src/main/java/com/spacetraveler/galaxy` **无结果** | JVM 已验证（静态检查） |
| 六段序列、下潜状态机 | **代码未动，无任何运行结论** | 未验证 |
| 点云 / 贴片在模拟器上的帧耗时 | 未测（P2 才建网格） | 未验证 |

## 5. 未决问题

1. ✅ **已拍板（2026-11-15）**：第 6 档「可观测跃迁」作为起点档时，抵达星系群落到**星系团**这一级，
   链路 可观测 → 团 → 星系 → 行星系，不跳级。见 [`galaxy-model-and-approach.md`](../design/galaxy-model-and-approach.md) §4.1。
2. ✅ **已拍板（2026-11-15）**：建件掉的那 1 帧（0.5–1.0 s，主线程）**接受**，压在充能期内一次性落地；
   先上真机量，不可接受再改"锁定前预建下一候选"。见 §2.6 与 ADR-0020 §4「代价」。
3. **无目标时的"前方最近目标"若在 60° 之外**：按现有兜底锥规则不硬造目标（与旧规矩一致），
   但用户口语里可能期望"总能找到一个"。留给用户拍板。
4. **航点抵达是否也要"震动 + 光斑"双份反馈**：现在是降档抖一次 + 贴近时有闪光，
   连续两次降档间隔 1.0 s 内可能出现"抖 → 闪 → 抖"，观感待真机看。
5. **`WarpLanding` 的落点语义收窄后**，既有的"途中落点"（`mid-way drop`）与"抵达落点"两套测试要重排一遍，
   避免航段误算落点（P3 的验收项）。
