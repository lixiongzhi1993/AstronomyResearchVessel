# 天文望远镜：开发方案（定稿，未实施）

- 日期：2026-11-30
- 性质：**方案**。本文只回答"按什么顺序做、每一步改哪些文件、怎么验收、什么时候停"。
  所有"为什么这么设计"的算据在
  [`2026-11-30-telescope-feasibility-research.md`](2026-11-30-telescope-feasibility-research.md)
  （下文简称**研究稿**）里，本文只引用章节号，**不复制正文**（复制必然漂移）。
- 前置状态：研究稿 §1 的 11 项口径已定；§14 的 19 项里剩 6 项未定（见 §1.3）。
  **未定的 6 项不阻塞 S0/S1/S2**，只阻塞 S3 之后。
- 代码现状：**零改动**。项目里没有 `telescope` 包，没有球冠舷窗几何，没有第二个
  `RenderTierPump` 实例。

---

## 1. 本轮定的两个口径（研究稿 §14-18 / §14-19 结案）

### 1.1 `count = 64`：望远镜展开星系成员的数量

**判据不是"越多越像"，而是"在最小的那一档视场里还能不能分开点选"。**

像面 512 px / 30° 预算 ⇒ **17.07 px/deg**；成员盘角半径
`GALAXY_MEMBER_ANGULAR_RADIUS_DEG = 0.06°` 固定不动（研究稿 §12.11.5 禁改）。
于是成员盘在像面上的直径 = `0.06 × 2 × (30/F) × 17.07` px：

| 档 `F` | `M = 30/F` | `θ_img` | 盘直径（px） | 盘面积（px²） |
| --- | --- | --- | --- | --- |
| 30° | 1× | 0.06° | 2.0 | 3 |
| 3° | 10× | 0.6° | 20.5 | 329 |
| **1°（L3，最小可用档）** | 30× | 1.8° | **61.4** | **2 965** |
| 0.3° | 100× | 6° | 204.8 | 32 942 |
| 0.1° | 300× | 18° | 614.4 | 296 478 |

**约束来自 1° 档**（再往下的 0.3°/0.1° 已按研究稿 §12.8③ 退化，不再画成员点）。
在 61.4 px 的盘里放 `n` 个点，平均间距 = `√(2965/n)`：

| `n` | 平均间距 | 判定 |
| --- | --- | --- |
| 5 | 24.35 px | 可分辨（现状） |
| 32 | 9.63 px | 可分辨 |
| **64** | **6.81 px** | **可分辨，且读数里能逐个点选** |
| 128 | 4.81 px | 勉强（点与点快贴上） |
| 256 | 3.40 px | 糊成一团 |
| 1024 | 1.70 px | 一片噪点 |

顶点代价（一个标记 4 顶点，`11.5 ms/1000 顶点`，研究稿 §12.8②）：

| `n` | 顶点 | 重建耗时 |
| --- | --- | --- |
| 64 | 256 | **2.9 ms** |
| 128 | 512 | 5.9 ms |
| 256 | 1 024 | 11.8 ms |

**结论：`TELESCOPE_SYSTEM_MARKERS = 64`。**

- 比研究稿 §6.2 对 L3 的要求（"5 个标记可分别点选"）高一个量级，
  同时离"糊成团"还有一档余量（128 才开始勉强）。
- **不做成玩家可调**：这不是画质档，是"能不能点选"的判据；做成滑杆等于允许玩家把它调坏。
- **不跟着视场变**：`F` 变小就让 64 个点自然散开（0.3° 档间距 21 px），不需要按档改数量。
- 代价必须写在读数里：0.1° 档看到的**不是 64 颗系**，而是"一片星系内核 + 若干可锁点"
  （真实望远镜看 2.5 Mly 外的星系也只能分辨最亮的团）。

### 1.2 现在就加 `PROCEDURAL_RECIPE_VERSION = 1`

**理由一句话**：`seed = f(id)` 只保证"同一份代码 + 同一个 id ⇒ 同一结果"；
改了常数 / 改了哈希输入串 / 换了算法，同一个 id 就换脸，而**改常数是必然发生的**
（本次就要动 `systemsOf` 的索引上限）。

| 项 | 决定 |
| --- | --- |
| 放在哪 | **新文件** `universe/ProceduralRecipe.kt`（一个文件只放这一件事，避免挂在生成器上被顺手改） |
| 初值 | `1` |
| 什么时候 +1 | 改 `SYSTEMS_PER_GALAXY` / `GALAXIES_PER_CLUSTER` / `CLUSTER_MEMBER_ANGULAR_RADIUS_DEG` / `GALAXY_MEMBER_ANGULAR_RADIUS_DEG` / `MEMBER_DISTANCE_SPREAD`、改任何 `fnv1a64` 的输入串拼法、换 `SplitMix64` / `fnv1a64` / 生成器公式 |
| 什么时候不改 | 只加**追加式**的索引上限（`systemsOf(galaxy, count)` 默认值不动）：前 N 项逐字不变，不算换脸 |
| 谁读它 | 望远镜读数（资料面标"程序化 v1"）、将来的"已观测"清单 |
| 不做什么 | **不写进 `FlightSave`**：它不是"重启后无法重算"的状态（研究稿 §12.11.3） |

**顺带的边界**：本轮**不做"已观测列表"**。理由是它还缺一个没定的东西 —— 存哪里
（`FlightSave` 是飞行存档，塞观测记录会让"写盘闸 / 版本兼容"多一条分支）。
所以在 S5 里只做"读数里显示 `(id, recipeVersion)`"，落盘留到真要这个功能时另立决定。

### 1.3 仍阻塞 S3 之后的 6 项（研究稿 §14）

| # | 问题 | 阻塞谁 |
| --- | --- | --- |
| 2 | 指向范围 θ（±20 / ±25 / ±30 / ±33.6°） | S3 窗半径 |
| 3 | 是否允许窗半径 > 0.60 m | S3 |
| 4 | 复用现有 6 扇窗之一，还是新增第 7 扇 | S3 |
| 10 | 补点的诚实边界怎么呈现 | S5 读数 |
| 11 | 望远镜 scale 由谁定（读眼高 / 手动 / 两者） | S3 |
| 13 | 底盘退化阈值（等 P9） | S5 |
| 15 | 0.5° 死区要不要保留 | S1（状态机形态） |

> 15 号会改 S1 的接口形态，所以**S1 之前必须定**。其余 5 项只影响 S3 及之后。

---

## 2. 阶段划分：每一步都能独立验收、独立回退

原则：**先纯函数、后实体**。S1/S2 全部可以在 JVM 上测完，不需要模拟器；S3 之后才碰 SDK。

### S0 · 探针门控（不写产品代码）

| 项 | 内容 |
| --- | --- |
| 目标 | 把研究稿 §10 的 9 个 PoC 跑完，决定"这条路成不成立" |
| 新增 | `debug/TelescopeProbe.kt` —— **一个文件收 P1 / P2 / P5 / P6 / P7**（都要建实体，共用一套 rig 与清理）；一条 `telescope` 调试子指令分发 |
| 不需要新文件 | P3（控制屏可读性）：用现有 `AttachmentPanel` + 截图；P8（默认眼高）：读既有 `HMD-TRACK`；P9（底盘退化）：用连拍 + A/B；P4（跨层锁定）：走既有 `WarpTargeting` 调试指令 |
| 退出 | **任一 PoC 失败 ⇒ 停在 S0**，按研究稿 §10 的"失败 ⇒ 退路"改包或改路线，不进产品 |
| 记账 | 新增 1 个文件 ⇒ **必须记一条 `维护索引：`**（`files.md` + `symbols.md`） |

### S1 · 纯函数领域层（新包 `telescope/`，无 SDK import）

| 新增文件 | 职责 | 纯函数判据 |
| --- | --- | --- |
| `telescope/TelescopeObservation.kt` | `axis` + `fieldDegrees`；`magnification` / `imageHalfAngleDegrees` / `limitingMagnitude` / `virtualDistanceM` / `isSaturated` / `airyDiameterPx` | 研究稿 §12.7、§12.9 的公式逐条断言 |
| `telescope/TelescopePointing.kt` | `θ`（画面）/ `φ`（模型）/ `Δ`（累积）三态 `HOLD / PUSH / SETTLE` | 死区内 φ 不动、超限 φ 单调追上、静默 0.5 s 对齐；**不许跳变**（每帧位移 ≤ 上限） |
| `telescope/TelescopeMountScale.kt` | `s = (眼高 − 0.10) / 1.600` 夹在 `[0.79, 1.02]`；转轴高 / 窗心高由 `s` 定 | 眼高 1.36–1.73 m 全区间投影单调；眼高缺失时走显式默认而不是 0 |
| `telescope/TelescopeApertureGeometry.kt` | `a = θ + asin(ρ/R)`、`R = d/cos a`、`r = d·tan a`、矢高 | 研究稿 §3.3 的表 B″ 逐行复现；`r ≤ 0.60` 的上限把 θ 夹在 ±33.6° |
| `telescope/TelescopeReach.kt` | 可达层级：**只吃** `childrenOf` + `isDockingTerminal` 的结论 | 关虚拟天体时星系内部可达 = `false`；行星系恒为终点 |
| `telescope/TelescopeSystemMarkers.kt` | `TELESCOPE_SYSTEM_MARKERS = 64` + 从 `systemsOf` 取前 N 的形态 | N=64 与 N=5 的前 5 项**逐字段相同** |

测试（全部 JVM，不依赖模拟器）：`TelescopeObservationTest` / `TelescopePointingTest` /
`TelescopeMountScaleTest` / `TelescopeApertureGeometryTest` / `TelescopeReachTest` /
`TelescopeSystemMarkersTest`。

**入口/出口约定**（`modular-decoupling.mdc` §四）：领域层只认
`axis: DoubleVec3`、`fieldDegrees: Double`、`eyeHeightM: Double?`、`childrenOf: (String) -> List<WarpTarget>`，
**不 import `com.pico.spatial.*`**。这正是"能脱离模拟器测试"的验金石。

### S2 · 程序化身份与追加式扩容（数据侧，先于望远镜接线）

| 文件 | 动作 |
| --- | --- |
| `universe/ProceduralRecipe.kt` | **新增**：`PROCEDURAL_RECIPE_VERSION = 1` + 注释写清"什么时候 +1"（§1.2 那张表） |
| `universe/ProceduralUniverse.kt` | **修改**：`systemsOf(galaxy, count: Int = SYSTEMS_PER_GALAXY)`；公式与 `${galaxy.id}/s$index` **逐字不动**，只是上限可变。`SYSTEMS_PER_GALAXY` 保持 5（跃迁目标表规模不变） |
| `test/.../ProceduralUniverseAppendTest.kt` | **新增**：三条判据（同 id 幂等 / 前 5 项逐字段相同 / `fnv1a64` 跨语言向量） |

> **不动** `galaxiesOf`：团的成员盘在 1° 档只有 41 px 半径，6 个成员本来就够（研究稿 §6.2 L1）。

### S3 · 安装组合与球冠舷窗（这一阶段开始依赖研究稿 §14 的 6 项）

| 文件 | 动作 | 依赖 |
| --- | --- | --- |
| `window/shape/SphericalCapPorthole.kt`（建议名） | **新增**：球冠几何（`PortholeSolid` 现在是平面挤出，球冠是**新几何路径**） | P1 通过 |
| `porthole/PortholeSpace.kt` | **修改**：曲面 Portal 挂到球冠上 | P1 通过（曲面 Portal `未验证`） |
| `telescope/adapter/TelescopeMountRig.kt` | **新增**：把 `φ` 写进 `TransformComponent`；`s` 一次算完窗心高 / 转轴高 | §14-11、§14-2 |
| `tablet/PortholeEditorHost.kt` | **修改**：组装（一行注册 + 把眼高喂给 `TelescopeMountScale`） | — |

**安装组合的硬约束**：`scale` 是一个值同时决定四样（整机 / 转轴高 / 窗心高 / `r`、`R`、`sag`），
必须**原子重算**；不能出现"望远镜缩了、窗没缩"的中间态（研究稿 §8.2、§13.5）。

### S4 · 载体（目镜像面先做，控制屏作为退路）

| 文件 | 动作 |
| --- | --- |
| `telescope/adapter/TelescopeImageRig.kt` | **新增**：像面盘 rig（挂星点网格 + 准星 + 读数面） |
| 第二个 `RenderTierPump` 实例 | **接线**（不新增类）：宿主 = 像面 rig，`approachRate` / `halfAngleGrowthRate` 恒填 0，封顶 `PROXY` |

判据：P6 的层级序列可复现（光点 → 光斑 → 贴片 → 低模），`SHELL` / `WORLD` 一次都不建。

### S5 · 合成视野求值（纯函数 + 一个生成器）

| 文件 | 动作 | 说明 |
| --- | --- | --- |
| `universe/ProceduralStarFill.kt` | **新增**：密度场 = `GalaxySkyRadianceSource`，身份 = `VirtualDesignation.star`，种子 = **天区格 key** | 放 `universe` 而不是 `telescope`：它是宇宙数据，望远镜只是消费者 |
| `telescope/TelescopeSkySampler.kt` | **新增**：`sample(axis, field, catalogs, childrenOf) -> TelescopeFrame`，实现研究稿 §12.9 的"`d_v` 处锥里有什么" | 纯函数，可 JVM 测三种情形（有天体 / 穿进体内 / 只有星空） |
| 底盘退化 | **修改**：按 P9 量出的阈值决定 `θ_img` 超过多少不画底盘 | §14-13 |
| 读数 | **修改**：`m_lim` 截顶、衍射极限、`(id, recipeVersion)`、真实数据边界 | §14-10 |

### S6 · 锁定与星图联动

| 文件 | 动作 |
| --- | --- |
| `telescope/TelescopeLock.kt` | **新增**：纯函数，给定轴 + 视场 + 目录，给"该锁谁"的优先级（研究稿 §12.3） |
| `tablet/PortholeEditorHost.kt` | **修改**：`addWarpTargets` 展开 + `FlightSession.lockTarget`；锁定后在星图上高亮同一个目标 |

判据：望远镜锁的目标与星图锁的目标落到同一个 `warp.target`（同一个 id，不是"看起来一样"）。

### S7 · （可选，不在本轮范围）已观测清单

只记 `(id, recipeVersion)`；**落盘位置另定**（§1.2 末段）。

---

## 3. 文件级总账（提前记账用）

| 类型 | 数量 | 触发索引 |
| --- | --- | --- |
| 新增一级包 `com/spacetraveler/telescope/` | 1 | `modules.md` 一行 + `files.md` / `symbols.md` |
| 新增 `.kt`（`telescope/` 6 + adapter 2 + `universe/` 2 + `window/shape` 1 + `debug` 1 + 测试 7） | 约 19 | `files.md` / `symbols.md` 各若干行 |
| 修改 `.kt` | 3（`ProceduralUniverse` / `PortholeSpace` / `PortholeEditorHost`） | 只改函数体与签名不加文件 ⇒ 只要 `--check` 通过即可，但**新增函数签名要重生成 `symbols`** |

> 结论：**S0 之后每一阶段结束都要跑一次 `python tools/index/build_index.py --check`**，
> 不要攒到所有阶段做完（`maintain-index.mdc` §一：改动与记账同一步）。

---

## 4. 不可违反的 8 条（给接续会话的硬约束）

1. **领域层不 import `com.pico.spatial.*`**：`telescope/` 只认 `DoubleVec3` / 纯数据。
2. **可达层级只走 `childrenOf`**：禁止在望远镜里直连 `ProceduralUniverse.galaxiesOf` /
   `systemsOf` —— 它们无条件生成，闸在 `expand(virtualBodies=…)` 里（研究稿 §12.11.2）。
3. **不存 seed**：seed 是 `fnv1a64(id)` 的纯函数；要记账就记 `(id, recipeVersion)`。
4. **不改 `SYSTEMS_PER_GALAXY` 的默认值、不改 `GALAXY_MEMBER_ANGULAR_RADIUS_DEG`**：
   前者会改跃迁目标表规模，后者会让所有已观测成员位置漂走。
5. **放大 = 虚拟相机前移**，不是"换一套内容画"：不许出现 `when (fieldDegrees) { 1° -> … }`
   这种内容表（研究稿 §12.9）。
6. **空放大段必须变糊**：继续放大还画更细的星点 = 伪造观感（`first-principles.mdc` §三）。
7. **2.84 m 不是设计前提**：实机眼高 ≈1.6 m，2.84 是模拟器视点平移后的读数（KB C34 / C51）。
8. **不许靠传送 / 摆位让流程走通**：望远镜的"靠近"只能是分级管线的连续推进
   （`first-principles.mdc` §四）。

---

## 5. 未定但会阻塞的事（按阶段排）

| 阶段 | 必须先定 | 不定会怎样 |
| --- | --- | --- |
| S1 之前 | §14-15（0.5° 死区保不保留） | 状态机形态二选一，接口会重写 |
| S3 之前 | §14-2 / §14-3 / §14-4 / §14-11 | 窗半径、是否新增第 7 扇窗、scale 来源都定不下来 |
| S5 之前 | §14-10 / §14-13（后者等 P9） | 读数写什么、底盘何时退化无从判断 |

---

## 6. 修订记录

| 日期 | 改了什么 | 触发 |
| --- | --- | --- |
| 2026-11-30 | 首版：结案 §14-18（`count = 64`，附"1° 档 61.4 px 盘 / 间距 6.81 px / 256 顶点 2.9 ms"的算据）与 §14-19（现在就加 `PROCEDURAL_RECIPE_VERSION = 1`）；分 S0–S7 七个阶段，含文件级总账、测试清单、8 条硬约束、阻塞顺序 | 用户："按照你的建议分析并定开发方案" |
