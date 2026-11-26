# 渲染目标分级与三段式航段节奏（方案）

- 日期：2026-11-26
- 状态：**二稿（已评审修订 18 处）+ 第 1–7 步已落地 + §16 装配窗口时序设计（代码未落地）**
- 修订：2026-11-26 下午评审，18 条问题全部改在正文，逐条见 §13
- 落地记录：§14（第 1–3 步）、§15（第 4–7 步）、§16（装配窗口时序，设计）
- 触发：负责人 2026-11-26 两段需求（渲染目标主次 + 三段时间优先级）
- 关联：
  - [`approach-pacing-and-sky-follow.md`](approach-pacing-and-sky-follow.md)（旧逼近调度，本方案**取代**其"装载只是触发视界里的常量提前量"）
  - [`galaxy-model-and-approach.md`](galaxy-model-and-approach.md) · [`throttle-tiers-and-warp.md`](throttle-tiers-and-warp.md)
  - [`landing-and-terrain.md`](landing-and-terrain.md) §2（T0–T4 分带，本方案直接沿用）
  - 修改报告：[`docs/changes/2026-11-26-render-target-tiers-and-leg-pacing.md`](../changes/2026-11-26-render-target-tiers-and-leg-pacing.md)
  - 已落地的前半：[`2026-11-26-preload-driven-leg-pacing.md`](../changes/2026-11-26-preload-driven-leg-pacing.md)（`warp/LegPacing.kt` + `universe/LoadTimeEstimator.kt`）

---

## 0. 一页结论

要解决的是三件互相纠缠的事，不是三件独立的事：

| 现象 | 真问题 | 本方案的解法 |
| --- | --- | --- |
| 到站前"加载延迟卡顿" | 装载是**全有或全无**：没全就绪就不敢开抵达表演，于是只能在门口等 | **分级装载**：抵达表演只要求"入场级别"就位，其余级别在表演的 5–10 s 里热替换 |
| 远景该是贴图却在建模型 | 没有**渲染目标主次**：所有候选天体走同一条建件路径 | 角色分类（主 / 次 / 背景）+ **层级上限**（次目标封顶贴图） |
| 抵达表演被挤掉 | 三段优先级排错：现在实现是 装载 > 飞行 > 抵达 | 改成 **装载 > 抵达表演 > 飞行表演**，抵达段不可压缩，飞行段吸收全部误差 |

一句话表述整套机制：

> 锁定目标 → 由**时间**反推档位与速度（`T = 装载 + 飞行 + 抵达`，装载实测、抵达不可压、飞行当缓冲）
> → 途中按**角径 + 视线夹角 + 预判**把候选分成主 / 次 / 背景，各自封顶在某个渲染层级
> → 装载按层级流水线推进，抵达表演只需要入场级别，其余边演边换。

---

## 1. 第一性原理落点

按 `.cursor/rules/first-principles.mdc` 的排序，本方案的每条判据都要能指到原则：

| 原则 | 本方案里它管什么 | 明确让步 |
| --- | --- | --- |
| **P1 模拟对** | 位置、角径、速度、档位、装载耗时全部可算可断言；主/次分类是**几何判据**不是美术指定 | 分级装载**不改变**天体位置与角径，只改变"画得多细" |
| **P2 画面对** | 同一 `(天体, 角径, 视线夹角)` 必须落在同一渲染层级（滞回区间除外）；层级切换必须**连续**（不出现"换脸"） | 装载超时时允许**降入场级别**（贴片先上），但必须打日志并在装配窗口内换回 |
| **P3 交互体验** | 抵达表演 5–10 s 完整播放；玩家看到的是"在飞"而不是"停住" | 不做新控件；预判分类不新增玩家可见设置 |

**P1 与 P2 冲突处的裁决**：装载超时压缩的是"飞行表演的时长"，**不是**"天体的位置 / 角径"。禁止用"把目标摆近一点"来凑时间。

---

## 2. 名词（先进 `docs/glossary.md`，本文沿用）

| 名称 | 代号 / 代码 | 定义 |
| --- | --- | --- |
| **渲染目标** | render target | 本帧需要**独立渲染实体**的候选（天体 / 星系 / 星系团），判据 = **显示全角 ≥ 1°**（半角 ≥ 0.5°）。不满足者只进背景层（星点 / 深空图集） |
| **主渲染目标** | `PRIMARY` | 至多 **1** 个：导航目标在视野内（或即将进入视野）时就是它；否则取视野内显示角径最大者 |
| **次渲染目标** | `SECONDARY` | 非主、但在视野内或预判提前量内会进入视野的渲染目标，**至多 6 个** |
| **背景候选** | `AMBIENT` | 不满足渲染目标判据的候选：只进星点层 / 深空图集，不建独立实体 |
| **渲染层级** | render tier | `POINT / BLOB / PLATE / LOW / PROXY / SHELL / WORLD` 七档，见 §4 |
| **层级上限** | tier ceiling | 角色决定的**最高**渲染层级：`PRIMARY → WORLD`、`SECONDARY → PROXY`、`AMBIENT → BLOB` |
| **入场级别** | arrival tier | 抵达表演开始前**必须**就位的最低层级，见 §5.3 |
| **装配窗口** | assembly window | 抵达表演里用于把主目标从入场级别热替换到完整级别的时间窗（`A − 2 s`） |
| **装载流水线** | load pipeline | 按渲染层级分级的装载队列，每级有独立 ETA、就位事件与失败降级 |

**不引入 `L0–L6` 编号**：`docs/glossary.md` §16.3 已禁用裸 `L` 编号（天空层 / 星图 / 跃迁 / 星尘四套历史含义）。
本文一律用上面的**中文名 + 英文代号**。

---

## 3. 现状缺口（先看清"现在为什么不对"）

| # | 现状 | 缺陷 | 证据 |
| --- | --- | --- | --- |
| 1 | `LegPacingPlanner` 的 `LegBudget` 把抵达表演排在最后（`totalSeconds = load + flight + arrival`） | 装载超时先压缩的是**飞行**（对的），但装载超过 `flight − ARRIVAL_MIN` 之后，抵达表演会被**自动缩短甚至吃掉**，与"抵达 > 飞行"冲突 | `warp/LegPacing.kt` §`LegBudget` |
| 2 | `loadWaitCapSeconds = 3×ETA + 20` 没有上下夹 | ETA 取上限 45 s 时等待上限 **155 s**，一旦探针掉线就是两分半低速飞 | 同上 |
| 3 | 装载**没有分级**：`setLegLoadReadyProbe` 只回答"ready / not ready" | 天体层冷启实测 **73 s**（KB C86），这 73 s 里抵达表演一次也开不了 | `docs/knowledge-base/pico-emulator/05-observed-limits.md` C86 |
| 4 | `SkyBodyImpostorGate` 只按 0.05° / 1% 门控 | 角径快速变化时每帧重建：实测日志 2.5 min 内 **823 次**"天体层重建" | 2026-11-26 09:45–09:50 logcat |
| 5 | 档位由 `ThrottleTier.tierForDistance(distance, 60 s)` 选 | 与本次预算 `T_total` **无关**：60 s 是写死的参考，本次装载估计 8 s 还是 40 s 都选同一档 | `drive/ThrottleTier.kt` §`tierForDistance` |
| 6 | 渲染目标没有显式分类 | 团内成员星系（半角 0.7–1.5°）、行星系成员、星表背景走同一套判定，没有"只有导航目标能升到模型"的规则 | `universe/VoidSkyLayout.kt`、`universe/SystemSkyLayout.kt` |
| 7 | 团内成员半角固定 0.7–1.5° | 已经是"渲染目标"（全角 1.4–3°），但玩家看到的是贴片 —— 这条是**对的行为**，只是没有写成规则，容易被下一次改动破坏 | 同上 |

---

## 4. 渲染层级（七档）

阈值**直接沿用现有实现**，不另造一套：

| 层级 | 中文名 | 角径判据（**物理**半角 `θ_phys`） | 画什么 | 现有实现 / 成本 | 档位 |
| --- | --- | --- | --- | --- | --- |
| `POINT` | 光点 | `θ_phys < 0.05°` | 星点层的一个顶点（4 px 级） | `universe/StarPointMesh`，一次性建层 | 模拟器已验证 |
| `BLOB` | 光斑 | `0.05° ≤ θ_phys < 0.5°` | 共享图集格的加色公告板（径向渐变） | `VoidGalaxyMesh` / 深空图集，建件 < 1 ms | 模拟器已验证 |
| `PLATE` | 贴片 | `0.5° ≤ θ_phys < 2°` | 一张**离屏烘焙**贴图的公告板（星系盘 / 行星圆面） | 512² 烘焙 + 上传 ≈ 0.3 s；1024² ≈ 1.1 s | KB C87 |
| `LOW` | 低模 | `2° ≤ θ_phys < 12°` | 低模球（icosphere L4）/ 星系底盘 quad + 点云 | 星系底盘 32² ≈ 1.2 s（模拟器） | KB C67 |
| `PROXY` | 球面代理 | `12° ≤ θ_phys < 60°` | T1 低模球，角径与相位保真 | 现有 `SphereProxy` | 设计已定 |
| `SHELL` | 曲壳 | `60° ≤ θ_phys < 85°`（**且离地 ≤ 40 km**） | T2 曲壳带（球面低频壳 + 真 3D 地形块） | 现有 | 模拟器已验证 |
| `WORLD` | 世界 | `θ_phys ≥ 85°` 或 `h ≤ 5 m`（**且离地 ≤ 40 km**） | T3 地形 + T4 落地 / 出舱 | 现有 `TerrainTakeoverGate` | 模拟器已验证 |

> **⚠️ 判据一律用物理半角 `θ_phys`，不是 `θ_disp`（2026-11-26 评审修订 R1）。**
> `SystemSkyLayout.displayHalfAngleDegrees` 把半角截在 `MAX_HALF_ANGLE_DEG = 60°`（为了摆位不炸），
> 拿它当层级判据会让 `SHELL` / `WORLD` **永不可达**。两套量的分工：
>
> | 量 | 用途 | 是否截断 |
> | --- | --- | --- |
> | `θ_disp` | 摆位、1° 渲染目标门槛、探针读数 | 截到 60° |
> | `θ_phys` | **层级判定**、`tGrow` 预判、SHELL/WORLD 进入 | `asin(R/d)`，**不截断** |
>
> `advanceSurfaceShellBand` 的注释里已经记过同一个坑（"判据必须用物理半角"），这次写进分级规则本体。
>
> **`SHELL` / `WORLD` 上的"离地 ≤ 40 km"（2026-11-26 评审修订 R16）**：T2 曲壳带是
> **贴在窗外 1 m、相对舱室不动**的四边形。只要它还 active，玩家看到的就不是"一颗星球"
> 而是"一张跟着船走的地表"——正是 BUG-0127 复现 #3 里"起飞后带着地表一起飞"的观感来源。
> 判据沿用 `SurfaceDrawDistance.canUseTerrainBand` 的同一常数（40 km）：
> **离地超过它，`SHELL` 必须退 `PROXY`（真球面代理）**，不许继续贴窗。

> **为什么 `LOW` 的上界是 12°**：四边形/纸板在 12° 以上边缘是直的一眼能看出来
> （`PortholeSpace.showCenterBodySphere` 的类注释、`landing-and-terrain.md` §2）。
> **为什么 `PROXY` 的上界是 60°**：T1 球面代理的保真上限受壳深钳制，模拟器实测 27.7°
> 之后角径开始回收（`CelestialDepthCompression`）；60° 是 T2 的起始。

### 4.1 层级由"取严"决定

```
tier = min( tierFromAngle(θ_phys), typeCeiling(body), roleCeiling(role), budgetCeiling(frame) )
```

四条上限里取**最严**的一条（`min` 作用在**层级序数**上：
`POINT < BLOB < PLATE < LOW < PROXY < SHELL < WORLD`）：

| 上限 | 来源 | 取值 |
| --- | --- | --- |
| `tierFromAngle` | 上表（**`θ_phys`**） | 由物理半角决定 |
| `typeCeiling` | 天体类型（**评审修订 R5**） | 见下表 |
| `roleCeiling` | 本方案 §5 角色 | 见下表 |
| `budgetCeiling` | 帧预算 / 装载预算 | 装载排队超预算时临时下压一档，见 §6.4 |

**天体类型上限 `typeCeiling`（评审修订 R5：原方案缺这张表）**

| 类型 | 上限 | 为什么 |
| --- | --- | --- |
| 恒星 / 黑洞 / 脉冲星 | `LOW` | 没有实体地表；`SHELL`/`WORLD` 是地形路径，对它无定义，硬升会露出无光照的假地表 |
| 气巨 / 冰巨 | `SHELL` | 有大气与云带、可贴脸看，但**没有可降落地表** ⇒ 永远不该进 `WORLD` |
| 岩质行星 / 卫星 | `WORLD` | 唯一能走 T3 地形 + T4 落地的类型 |
| 星系 / 星系团（虚拟结构） | `LOW` | 贴片 / 低模底盘是终态；"降落到星系"不存在 |

**角色上限 `roleCeiling`**

| 角色 | 上限 |
| --- | --- |
| `PRIMARY`（导航目标） | `WORLD` |
| `SALIENT`（视野内最大、但**不是**导航目标 —— 评审修订 R4） | `PROXY` |
| `SECONDARY` | `PROXY` |
| `AMBIENT` | `BLOB` |

> **`SALIENT` 为什么要单列（R4）**：原方案让"视野内角径最大的天体"直接当 `PRIMARY`、
> 上限 `WORLD`。无目标飞行时，这等于**为任意一颗路过的行星建真地形 + 允许降落判定**，
> 把装载预算和 T3 的 36 槽全吃在非目标上。拆开后：导航目标独享 `WORLD`，其余最多 `PROXY`（真球，不会贴窗）。
>
> **`budgetCeiling` 的边界（R2，原方案的内部矛盾）**：§1 承诺"同一 `(天体, θ, δ)` 落在同一层级"，
> 而 `budgetCeiling` 会随负载让同一角径落到不同层级。修法：
>
> 1. `budgetCeiling` **只能压低 `SALIENT` / `SECONDARY` / `AMBIENT`**，`PRIMARY` 永不受它约束
>    （主目标是抵达表演入场级别的唯一来源，压它就是压抵达保障）；
> 2. **贴地带完全豁免**：`θ_phys ≥ 60°` 或 `离地 ≤ 40 km` 时不许因预算降档 ——
>    脚下的地面降成贴片会露出"世界尽头"硬边（P2 硬缺陷，比掉帧严重）；
> 3. `budgetCeiling` 必须带**3 s 滞回**：只在连续 3 s 超预算后才下压，恢复后 3 s 才抬回，
>    避免每帧在 `PLATE`/`LOW` 之间跳。

**这条规则直接实现负责人的原话**：「星系团里除了导航目标星系之外，其他星系只是贴图甚至只有光点」——
团内成员星系是 `SECONDARY`，`roleCeiling = PROXY`，但它们角径 0.7–1.5° ⇒
`tierFromAngle = BLOB/PLATE`，取严结果就是**贴图 / 光点**，永远不会升到模型。

### 4.2 滞回（防抖）

层级切换必须带滞回，否则在阈值附近会每帧换画法（"换脸"是 P2 缺陷）：

| 方向 | 判据 |
| --- | --- |
| 升档 | `θ_phys ≥ 阈值 + max(阈值 × 10%, 0.02°)`，且已在该层级停留 ≥ 0.5 s |
| 降档 | `θ_phys ≤ 阈值 − max(阈值 × 10%, 0.02°)`，且已在该层级停留 ≥ 1.0 s |

**为什么要补绝对下限 0.02°（评审修订 R11）**：比值 10% 在低端退化 —— `POINT/BLOB` 边界 0.05° 的
10% 只有 **0.005°**，而星点层的角径抖动本身就在这个量级，纯比值滞回挡不住。
0.02° 约等于 `BLOB` 下限的 40%，能盖住抖动又远小于最窄两档间距。

> **2026-11-26 实施修正**：二稿写的是"`或`绝对下限（取更松者）"，两句并列取并集时，
> 低端真正生效的永远是更松的那个（0.005°），这条下限等于不存在。实现改成
> **`max`（取更严者）**，才拿到设计想要的 0.02° 停带。
> 见 `docs/changes/2026-11-26-render-tier-hysteresis-margin.md`。

**`POINT` / `BLOB` 不参与建件与撤销**：这两档由**共享星点层 / 深空图集**承载
（一次建层，与天体数量无关）。所以"层级切换"只发生在 `PLATE` 及以上；
`POINT ↔ BLOB` 的切换只是选哪张贴图格，不触发任何 build 队列。

---

## 5. 渲染目标判定（主 / 次 / 背景）

### 5.1 输入

| 量 | 符号 | 来源 |
| --- | --- | --- |
| 眼位前向 | `f̂` | 一次眼位采样（沿用 `PortholeEditorHost` 的可信标记：不可信时不分类，沿用上一帧） |
| 候选方向 | `d̂_i` | 天球方向（未旋转系），与 `SkyBody.direction` 同系 |
| **物理**半角（层级判定用） | `θ_phys_i` | `asin(R/d)`，**不截断**（评审修订 R1） |
| 显示半角（摆位 / 1° 门槛用） | `θ_disp_i` | `θ_phys` 与显示下限取大，截到 60°（`SystemSkyLayout.displayHalfAngleDegrees`） |
| 视线夹角 | `δ_i = acos(f̂ · d̂_i)` | 本帧现算 |
| 横向角速度 | `ω_i` | 由上一帧的方向差 / dt 得到（沿用 `WarpTargeting` 已有的角速度来源） |
| 角径变化率 | `dθ/dt` | `v_radial · tanθ / d`（用 `θ_phys`） |

> **1° 渲染目标门槛用哪一个？** 用 `θ_disp`（负责人说的"占据用户视野超过全角 1°"是**看得到的大小**）。
> 但注意 `θ_disp` 有显示下限，极远天体也会被抬到下限 —— 所以门槛判据写成
> `2 × θ_disp ≥ 1° 且 θ_phys ≥ 0.5°`，两条同时成立才算渲染目标，防止"下限抬出来的假目标"。

### 5.2 分类算法（纯函数）

```text
classify(candidates, f̂, Ω_half=45°, margin=4°, navTargetId, prefetchWindow, prevRoles):
  # 第一遍：只算方向点积（38 053 个星系群 + 8 000 星表目标，纯数学，允许全量）
  for c in candidates:
      cosδ = dot(f̂, c.direction)
      c.δ = acos(clamp(cosδ, -1, 1))
      c.sighted = (c.δ - c.θ_phys) <= Ω_half + margin      # 圆面外沿进视野
      c.isRenderTarget = (2 * c.θ_disp) >= 1.0° and c.θ_phys >= 0.5°

  # 主渲染目标：至多 1 个
  primary = navTarget 若 navTarget.isRenderTarget 且 (navTarget.sighted 或 tEnter(navTarget) ≤ prefetchWindow)
            否则 sighted 且 isRenderTarget 里 θ_phys 最大者（角色记为 SALIENT，**不是 PRIMARY**）
            否则 null

  # 次渲染目标：至多 6 个。已入视的排前（按 θ_phys 降序），预判的排后（按 tEnter 升序）
  sightedSec  = [c for c in candidates if c != primary and c.isRenderTarget and c.sighted]
                sortByDescending(θ_phys).take(6)
  upcomingSec = [c for c in candidates if c != primary and c.isRenderTarget and
                 not c.sighted and 0 < tEnter(c) <= prefetchWindow]
                sortBy(tEnter).take(6 - sightedSec.size)
  secondary = sightedSec + upcomingSec

  # 背景：其余全部
  ambient = candidates - primary - secondary
```

判据解释：

| 判据 | 为什么 | 负责人原话对应 |
| --- | --- | --- |
| `2θ_disp ≥ 1°` 且 `θ_phys ≥ 0.5°` 才是渲染目标 | 全角 1° 在 90° 视场里约 1.1% 屏宽；第二条排除"显示下限抬出来的假目标" | 「占据用户视野超过全角 1 度时即成为渲染目标」 |
| 判据用**圆面外沿**（`δ − θ`）进视野 | 大天体贴着视野边缘时，球心在外、盘面已经进来 | 「先贴图，再模型」要按"看得见"触发 |
| 导航目标**优先**当主目标 | 装载的时间预算挂在它身上；不能因为它暂时偏出视野就不给它最高层级 | 「通常情况下主要渲染目标和导航目标重合」 |
| 主目标可以不是导航目标，但那时叫 `SALIENT` | 视野里角径最大的那个确实该画得最细，但**不该拿到 `WORLD`**（会为路过行星建真地形 + 开降落判定） | 「可能还会有很多次要渲染目标」 |
| 次目标**至多 6 个** | 36 个候选全升贴片会把装载队列塞满；6 个覆盖一个星系团"周围一圈"的观感 | 「其他星系则只是贴图甚至只有光点」 |
| 已入视的次目标按 `θ_phys` 降序 | 原方案统一按 `tEnter` 排会让已入视的 `tEnter = 0` 挤在同一条线上，取前 6 变成任意顺序（评审修订 R12） | — |

### 5.3 预判（"按飞行朝向与目标位置预判"）

两个预判量，任一命中就升为 `SECONDARY` 并排队装载：

```text
# ① 多久之后圆面外沿进入视野（秒）
#    δ < 1° 时 acos 的导数发散，直接判"已在视野中心"，tEnter = 0（评审修订 R13）
denom  = max(-dδ/dt, ε)                      # rad/s，用上一帧差分，平滑 3 帧
tEnter = if (δ < 1°) 0.0
         else max(0, (δ - θ_phys) - (Ω_half + margin)) / denom

# ② 多久之后角径跨过 1° 门槛（秒）
tGrow  = (0.5° - θ_phys) / max(dθ/dt, ε)
```

**预判窗（评审修订 R3：原公式有循环依赖）**

原写法 `prefetchWindow = clamp(1.5 × loadEstimate(tier) + 2, 3, 45)` 里 `tier` 依赖角色，
角色又依赖 `tEnter`，`tEnter` 依赖 `prefetchWindow` ⇒ **环形依赖**，实现时必然要么死循环、
要么每帧震荡。修法：

```text
# 用"上一帧已定的角色"的层级来估，不参与本帧分类
tierForEta = prevRoles[id]?.tier ?: PLATE            # 首帧 / 新目标用 PLATE 的 ETA
prefetchWindow = clamp(1.5 × loadEstimate(tierForEta) + 2 s, 3 s, 45 s)
```

- 首帧与"目标刚从 AMBIENT 变渲染目标"都用 `PLATE` 的 ETA（3–6 s）——保守，不会因为
  低估而晚排队，也不会因为按 `WORLD` 的 73 s 估而把 45 s 的窗塞爆。
- 角色一旦定下，`prefetchWindow` 只在**目标身份或 ETA 分档变化**时重算（不是每帧）。
- 两个预判都用**平滑后**的导数（3 帧中值），单帧抖动不会让整队重新排队。
- 排队后若 `tEnter` 又变大（目标转向离开）⇒ 到点未装载就取消排队（不建件），只留 `POINT`。
- **`θ_phys ≥ 12°` 的目标不再用 `tGrow` 预判**（它已经在 `PROXY` 以上，跨 1° 门槛毫无意义），
  只保留 `tEnter` —— 这是原 §11 未决问题 4 的解法，移到正文。

### 5.4 探针

每次分类结果**变化**时打一行（沿用 `traceLegPacing` 的"变化才打"写法，不刷日志）：

```
RENDER-TARGET: 主=地球(PLATE 0.6° 视线0.0°) 次=月球(BLOB 0.2° 入视8s) 背景=13 队列=2 帧预算=6ms
```

---

## 6. 三段式时间预算（修订版）

### 6.1 优先级与不可压缩段

| 段 | 时长 | 可压缩？ | 依据 |
| --- | --- | --- | --- |
| 装载 | **实测**（探针报就位） | 不压缩时间，但**分级**：先到场级别 | 优先级 1 |
| 抵达表演 | `arrivalSeconds ∈ [5, 10]`，抽签定值 | **不可压缩** | 优先级 2 |
| 飞行表演 | `flightSeconds ∈ [30, 120]`，抽签定值 | **唯一可压缩段** | 优先级 3 |

> 与旧实现的差别：旧实现里 `totalSeconds` 只是三段相加，装载超时会**顺延**（飞行段时钟到 0 后
> 停在飞行段等装载），抵达表演在"名义上"没被压缩，但玩家实际体验是**装载把整段拉长**。
> 本方案把"装载超时"变成**显式的三种处理**（§6.3），而不是无声顺延。

### 6.2 预算公式

锁定那一刻（`distanceLightYears = D_total`）：

```text
budget = {
  loadEstimate  = estimator.estimateSecondsOf(stage)      # 自适应均值
  arrival       = 5 + rand() × 5                          # 不可压
  flight        = 30 + rand() × 90                        # 可压，下界 30
}

# 由时间反推需要的平均速度，再选档（取代写死的 60 s 参考）
v_avg = D_total / (loadEstimate + flight + arrival)
tier  = 区间能容纳 v_avg 的**最低**跃迁档
tier  = null（若 v_avg < JUMP_STELLAR.min）⇒ 本段不该走跃迁，交回超巡/亚光速
```

**为什么取"最低"能容纳的档**：档位越高下限越高，装载段按 `v_min` 飞会飞得更远；
取最低档让装载段的"多飞"最小，把距离误差留给飞行段。

### 6.2.1 口径澄清：装载段**在飞**，不是停着等（评审修订 R8）

负责人原话「需要先计算并度过预加载时间，**才能进入飞行表演阶段**」容易被读成
"装载段原地不动、等装载就位再开始飞"。本方案的口径是：

| 段 | 飞船在做什么 | 位移 |
| --- | --- | --- |
| `LOAD` | **按本档下限 `v_min` 飞**（不降档、不提速） | 计入 `D_total` |
| `FLIGHT` | 按 §6.5 的闭环调速 | 吃剩余距离 |
| `ARRIVE` | `v = 0` | 0 |

「度过预加载时间」指的是**装载未就位前不进入抵达表演**，不是"停着不动"。
理由：跃迁档里"停住"没有物理表达（档位本身带下限速度），
强行停会让飞控与档位状态机打架（`ThrottleTier` 的下限钳制会把它推回 `v_min`）。

⇒ `v_avg = D_total / (L_est + F + A)` 是**全程平均速度**，三段都在飞时才成立。
**如果产品口径改成"装载段原地等待"，分母必须改成 `(F + A)`**，否则按本式选出的档位会明显偏低
（会表现为"明明很近却选了很高的档、然后一路以 `v_min` 提前飞完"）。

> **已拍板（2026-11-26 下午）**：负责人选 **A —— 装载段按本档下限 `v_min` 在飞**，
> `v_avg` 分母取 `L + F + A`。本节按此定稿；"原地等待"那条不再作为待选方案，
> 只留作**将来若引入"系内悬停等待"**时的改写依据（届时必须连 `ThrottleTier` 的下限钳制一起改）。

### 6.3 装载超时：按优先级依次动用

设装载实测 `L_act`，估计 `L_est`，`Δ = L_act − L_est`（> 0 为超时）。

```text
① 压缩飞行段（首选）
   先判"压缩后所需速度会不会撞本档上限"（评审修订 R6：原方案漏这一步，会死循环）
   need = D_rem / (flightLeft − Δ + arrivalLeft)
   if need > v_max × CAPPED_RATIO:
       不能压这么多 ⇒ 只压到 v_max 允许的程度：
       flightLeft' = max(D_rem / (v_max × CAPPED_RATIO) − arrivalLeft, FLIGHT_MIN_SECONDS)
   否则
       flightLeft' = max(flightLeft − Δ, FLIGHT_MIN_SECONDS)
   若 flightLeft' == FLIGHT_MIN_SECONDS 且仍不够消化 Δ ⇒ 进 ②

② 若 Δ 仍大于 flight − FLIGHT_MIN（飞行段已到下限）：
   提高主目标装载优先级：暂停/降级全部 SECONDARY 的排队，把队列带宽让给 PRIMARY
   —— 次目标本来就封顶 PLATE/BLOB，晚一点画不影响 P2

③ 若 PRIMARY 的**入场级别**仍未就位：
   把入场级别降一档（PROXY → LOW → PLATE），并写一行
   `LOAD-DEGRADE: 主=地球 入场级别 PROXY→LOW 原因=装载超时 Δ=12.4s`
   —— 允许"贴片先上"，但抵达表演只放 5–10 s，装配窗口内必须换回

④ 若降一档仍不就位（极端）：
   进入待命圈：停在"抵达表演起点之外"，**抵达表演计时不开始**（不消耗那 5–10 s），
   直到入场级别就位或等满 T_load_cap；每秒打一行 `LOAD-HOLD: 等入场级别=… 已等=…s`
```

**④ 的落点必须写清（评审修订 R9）**："停在抵达表演起点之外"在跃迁档里没有现成机制，落点是：

1. `LegPacing` 继续保持 `FLIGHT` 相位、`flightSecondsLeft` 在 0 处停止递减
   （现有实现已经做到：`capped` 与 `flightLeft <= 0` 时不进 `ARRIVE`）；
2. 速度由闭环自然压到 `v_min`，**不允许**为了"停住"去改 `v` 或传送船位（P1）；
3. 若此时 `D_rem` 已经小于 `v_min × 1 s`（快贴脸），则改为**原地悬停**：由飞控把杆位压到 0、
   档位退到 `SUBLIGHT`，同时把 `ARRIVE` 判据改成"进场即开演"（到场了就不能再等，
   否则玩家看到的是贴脸静止）。这一支必须打 `LOAD-HOLD: 已贴脸 放弃等待`。

`T_load_cap` 修正为**夹紧**：

```text
T_load_cap = clamp(3 × L_est + 20, 30 s, 120 s)
```

（旧值是 `3×L_est+20` 无上限；ETA 45 s ⇒ 155 s，两分半的"低速飞"不可接受。）

### 6.4 抵达表演里的装配窗口

```
assembleWindow = arrival − 2 s        # 5–10 s 里留 2 s 给"停稳"，前 3–8 s 换件
```

| 阶段 | 做什么 |
| --- | --- |
| `ARRIVE` 开始 | 主目标以**入场级别**显示（可能是 `PLATE`），速度 `v = 0` |
| 前 3–8 s | 后台把主目标换到 `tierFromAngle(θ)` 的完整层级（`PROXY/SHELL`），**一次替换**，不叠层 |
| 最后 2 s | 不再换件（换件会掉帧，落在表演尾巴上最明显） |
| `ARRIVE` 结束 | 打开捕获窗 / 交回时间线判到站 |

**为什么热替换是安全的**：`v = 0`、目标角径不变、贴片与模型同一天球方向 ⇒
替换只改"画法"，不改位置与角径，P1 不受影响；P2 上要求"替换前后圆面外沿像素差 ≤ 2 px"
（替换前把两者的半角对齐到 `θ_disp`，现有 `SphereProxy` 与 `PLATE` 都按 `θ_disp` 摆）。

### 6.5 飞行段速度闭环（沿用并保留）

```text
v(T) = v_min + p · (D_rem − v_min · T) / T          # p = 2.0
      = v_min                                      当 D_rem ≤ v_min · T
v ∈ [v_min, v_max]，撞上限的那一帧**不递减时钟**（理由见 LegPacingPlanner.advance）
```

装**载快** ⇒ `D_rem` 更大 ⇒ 加速；装载**慢** ⇒ `D_rem` 更小 ⇒ 减速。
飞行段时长回到 `flightLeft`（未被上限卡住时），这就是"飞行表演充当装载的时间缓存库"。

### 6.6 档位变化

| 情形 | 动作 |
| --- | --- |
| 平均速度 `D_rem / T_left < v_min` | 降到区间能容纳 `D_rem/T_left` 的跃迁档（一次只降一档，5 s 节拍） |
| 要求速度 `> 本档上限` | **不自动升档**（沿用现有飞控纪律：升档要玩家按住 1.8 s）。写一行 `PACE-BUDGET: 预算未达成 需=… 上限=…`，飞行段按上限飞、时长顺延 |
| 装载段 | **从不降档**；速度 = `max(v_min, 剩余距离 / 剩余装载时间)` —— 见下方"为什么是 `max` 不是 `min`" |

**为什么是 `max(v_min, …)` 而不是原稿的 `min(v_min, …)`（评审修订 R10）**：
原稿写 `min(v_min, 剩余距离/剩余装载时间)` 作为"别飞过头"的保护，但 `v_min` 是**档位下限**，
飞控会把任何低于它的速度请求钳回 `v_min`（`ThrottleTier` 的下限），
所以那个 `min` **永远不生效**，等于没写。真正的"别飞过头"必须换个手段：

1. 装载段的速度恒为 `v_min`（不提速，这是"装载段是缓冲库"的原意）；
2. "别飞过头"改由**相位提前让渡**处理：当 `D_rem ≤ v_min × 剩余装载时间` 时，
   立刻结束装载段进入 `FLIGHT`（距离已经不够押着 `v_min` 飞了，再等就贴脸）；
3. 这一支要打 `PACE: 装载段提前让渡 剩余距离=… 剩余装载估计=…`。

---

## 7. 与天文层级速度上下限的接法

每段跃迁档的区间（`ThrottleTier`，写死的数据，不在本方案改动）：

| 档 | 区间 | 60 s 参考航程 | 典型航段 |
| --- | --- | --- | --- |
| 行星系超巡 | 0.001c–200.1c | — | 系内 0.01–100 AU |
| 恒星际跃迁 | 0.55–5.72 ly/s | 33–343 ly | 邻近恒星 |
| 星区跃迁 | 5.72–59.6 ly/s | 343 ly–3.6 kly | 本星际云 |
| 星系内跃迁 | 59.6–620 ly/s | 3.6–37 kly | 星系盘 |
| 星系际跃迁 | 620 ly–6.45 kly/s | 37–384 kly | 星系晕 |
| 星系群跃迁 | 6.45–67.2 kly/s | 384 kly–4 Mly | 本星系群 |
| 星系团跃迁 | 67.2–699 kly/s | 4–41 Mly | 室女座团 |
| 超星系团跃迁 | 0.699–7.28 Mly/s | 41–430 Mly | 拉尼亚凯亚 |
| 可观测宇宙跃迁 | 0.699 Mly/s 以上 | — | 可观测半径 |

**关键不变式**（写成单测）：

1. 任一段的 `v_avg = D / (L_est + F + A)` 必须落在所选档的 `[v_min, v_max]` 内；
   不在则选档错了（不是速度错了）。
2. 装载段的 `v_min · L_act ≤ D_total − D_arrive`（装载段不允许把距离吃光）。
   违反时按 §6.3 ① → ② → ③ → ④ 依次降级，**不允许**让 `v` 低于 `v_min`。
3. 飞行段 `flightLeft` 从 `F` 走到 0 时，`D_rem` 必须 ≤ `v_min · Δt`（即剩余距离恰好由下限速度收尾）。

---

## 8. 装载流水线（分级）

### 8.1 每一级的就位事件

| 层级 | 就位判据（可断言） | 谁产生 |
| --- | --- | --- |
| `POINT` / `BLOB` | 星点层 / 深空图集已建（一次性，启动时完成） | `PortholeSpace` |
| `PLATE` | 离屏烘焙回调返回 `TextureResource` 且已 `setParameter` | 烘焙 job |
| `LOW` | `MeshModel` 建好且实体已挂到所有窗 | `PortholeSpace` |
| `PROXY` | T1 代理球 + 顶点色就绪 | `SphereProxy` |
| `SHELL` | 曲壳分块上传 ≥ 阈值块数 | T2 |
| `WORLD` / `T4` | 地形上屏块 ≥ `min(9, 计划块数)`（现有 `TerrainTakeoverGate`） | T3 |

### 8.2 队列规则

1. **主目标全级别优先**：主目标的 `arrivalTier` 阻塞住整个队列的最前面。
2. **次目标封顶 `PLATE`**：`LOW` 以上的建件只给主目标（`SALIENT` 也不给，见 §4.1）。
3. **同帧预算（评审修订 R14）**：装载泵每帧最多花 `6 ms`，且**本帧建件预算与
   `pumpPendingBuilds` 的 8 ms 合计 ≤ 10 ms** —— 原稿两笔预算并存，最坏会叠成 14 ms，
   在模拟器 15 fps（66 ms/帧）下已经吃掉 1/5 帧。超预算顺延到下一帧；
   帧内先做"上传"（贵）再做"建件"（次贵）。
4. **失败降级**：某级失败 ⇒ 立刻用**下一档低级别**顶上并打 `LOAD-FAIL: 层级=… 原因=… 退=…`，
   不允许"等它成功"阻塞抵达表演。
5. **取消**：目标离开视野 / 目标改变 ⇒ 取消排队，**保留已就位的级别**（不拆件，拆件比留着贵）。
   但保留件必须有过期（评审修订 R15）：目标连续 **20 s** 不再属于任何角色
   ⇒ 释放到 `PLATE` 以下（`LOW` / `PROXY` / `SHELL` 占的是 GPU 内存，
   团内 6 个次目标全留 `PROXY` 会累积到不可控）。释放只降不拆（贴片留着当兜底）。

### 8.3 与现有 `ArrivalBodyPreload` 的关系

`ArrivalBodyPreload` 继续做"行星系成员表 + 天体层数据"的那一级（它回答的是**数据**），
本流水线回答的是**画法级别**。两者不合并：

```
ArrivalBodyPreload(state=Ready)  →  PLATE/LOW 级别的数据前提
LoadPipeline(tier=PROXY)         →  建件与上传的动作
```

---

## 9. 探针与验收

### 9.1 日志探针（变化才打）

| 行 | 频率 | 内容 |
| --- | --- | --- |
| `RENDER-TARGET:` | 分类结果变化 | 主 / 次 / 背景数 / 队列长度 / 帧预算。**必须带 `θ_phys` 与 `θ_disp` 两个值**（评审修订 R17：只打一个值就无法判断层级是"角径决定的"还是"截断造成的"） |
| `TIER-SWITCH:` | 每次层级变化 | `天体= 旧层级→新层级 原因=角径/角色/类型/预算 θ_phys=… θ_disp=… 深度=…`（新增，原稿缺这条，出了"为什么它变成贴片"只能靠猜） |
| `LOAD-STAGE:` | 每次装载开始 / 就位 / 失败 | 阶段 / 层级 / 实测秒 / 估计秒 / 失败原因 |
| `LOAD-DEGRADE:` | 每次降级 | 原层级 → 新层级 / Δ / 触发原因 |
| `LOAD-HOLD:` | 待命圈每秒 | 已等秒 / 缺哪个层级 |
| `PACE:` | 已有（相位 / 档 / 估计） | 增加 `入场级别=` 与 `装配窗口剩余=` |
| `PACE-BUDGET:` | 预算未达成时一次 | 需要速度 / 上限 / 顺延秒 |

### 9.2 纯函数单测（JVM）

| 测试 | 断言 |
| --- | --- |
| `RenderTierTest` | 7 档阈值边界逐一对上表；取严（类型 / 角色上限）成立；滞回 10% **与** 0.02° 绝对下限都不抖 |
| `RenderTierPhysicalAngleTest` | **θ_phys = 70° 时 tierFromAngle 必须是 `SHELL`**（用 `θ_disp`（截到 60°）会退化成 `PROXY` —— 锁住 R1） |
| `RenderTierTypeCeilingTest` | 恒星永远到不了 `SHELL`/`WORLD`；气巨到不了 `WORLD`；只有岩质天体可 `WORLD`（锁 R5） |
| `RenderTierBudgetCeilingTest` | `PRIMARY` 不受 `budgetCeiling` 影响；贴地带（θ_phys ≥ 60° 或 h ≤ 40 km）降档必须被拒（锁 R2） |
| `RenderTierShellHeightTest` | 离地 > 40 km 时 `SHELL` 必须退 `PROXY`（锁 R16） |
| `RenderTargetClassifyTest` | 主目标唯一；导航目标优先；非导航的视野最大者角色是 `SALIENT` 且上限 `PROXY`；次目标 ≤ 6、已入视按 θ_phys 降序在前；`2θ_disp < 1°` 或 `θ_phys < 0.5°` 永不成为渲染目标 |
| `RenderPrefetchTest` | `tEnter` / `tGrow` 公式；`δ < 1°` 时 `tEnter = 0`；平滑 3 帧；离场取消排队；`θ_phys ≥ 12°` 不再用 `tGrow` |
| `RenderPrefetchNoCycleTest` | **`prefetchWindow` 不得读取本帧角色**（用上一帧）；构造一帧内角色反复变化的输入，输出必须不变（锁 R3 的循环依赖） |
| `LegPacingArrivalPriorityTest` | 装载超时先压缩飞行；抵达表演**时长不变**；`flight` 到 30 s 后触发降级而不是压抵达；压缩后速度撞上限时**先缩到上限允许的量**再进 ②（锁 R6） |
| `LegPacingLoadFloorTest` | 装载段速度恒为 `v_min`；`D_rem ≤ v_min × 剩余装载估计` 时提前让渡进 `FLIGHT`（锁 R10） |
| `LoadPipelineTest` | 主目标阻塞优先；次目标封顶 PLATE；失败降级；取消保留已就位级别；**闲置 20 s 释放到 PLATE 以下**；帧预算与 `pumpPendingBuilds` 合计 ≤ 10 ms |
| `ThrottleTierFromBudgetTest` | `v_avg` 落在所选项区间；`v_avg < v_min` 时返回 `null`（不该走跃迁）；发生顺延时不满足不变式 1 必须同时产出 `PACE-BUDGET` 读数 |

### 9.3 模拟器判据（人眼 + 日志）

1. 团内视角：`RENDER-TARGET` 里主 = 导航目标星系，次 = 其余星系且**最高 `PLATE`**；
   日志里**没有**对次目标建 `LOW/PROXY` 的行 ⇒ 证明"其他星系只贴图"。
2. 到站：`LOAD-STAGE` 显示入场级别在抵达表演开始前就位；`LOAD-DEGRADE` 不出现；
   抵达表演时长 = 抽签值 ± 0.2 s（`PACE` 读数）。
3. 冷启第一次到站（已知 73 s，KB C86）：抵达表演**照常播放**，主目标以 `PLATE` 入场，
   表演窗口内换到 `PROXY`（`LOAD-STAGE` 有对应的就位行）。

---

## 10. 落地步骤（下一轮实现）

| 步 | 内容 | 改动面 |
| --- | --- | --- |
| 1 | 新增 `universe/RenderTiers.kt`：七档阈值 + 四条上限取严 + 滞回（纯 Kotlin） | 新文件 |
| 2 | 新增 `universe/RenderTargetClassifier.kt`：主 / 次 / `SALIENT` / 背景 + 预判（纯 Kotlin） | 新文件 |
| 3 | 新增 `universe/LoadPipeline.kt`：分级队列状态机 + 就位事件接口（纯 Kotlin） | 新文件 |
| 4 | `warp/LegPacing.kt`：`LegBudget` 加 `arrivalTier`；`advance` 里抵达段改为**不可压缩**；`loadWaitCapSeconds` 夹紧 | 改既有 |
| 5 | `flight/FlightSession.kt`：选档改由 `v_avg` 反推；`setLegLoadReadyProbe` 改成按层级回答 | 改既有 |
| 6 | `tablet/PortholeEditorHost.kt`：装配 `RenderTargetClassifier` → `LoadPipeline` → `PortholeSpace`，接探针 | 改既有 |
| 7 | `PortholeSpace`：按层级选建件路径（`PLATE` 走离屏烘焙、`LOW` 走低模、`PROXY` 以上走现有） | 改既有 |

**允许改的既有文件只有 5 个**（组合根一行注册 + 既有接口新增方法）。删掉新增的三个模块时，
除组合根外不需要改别的文件 —— 符合 `modular-decoupling.mdc`。

**迁移开关（评审修订 R18，原稿缺）**：第 7 步会改变"同一角径画什么"，必须能 A/B：

```
render tier on|off|auto     # 调试指令；auto = 新方案，off = 全量退回现有按角径单一判定
render tier status          # 打印当前生效的 tier 与四条上限各自的值
```

`off` 必须能完整退回**今天的实现**（`advanceSurfaceShellBand` 的 10.24°/27.7° 判据 + `tierForDistance(distance, 60 s)` 选档），
否则出问题时无法定位是"新分级错了"还是"既有渲染错了"。这一条是 `research-before-decide.mdc` 的
"两个方案不许揉在一起"的具体落实：同一时刻只有一套生效，由开关决定。

---

## 11. 未决问题

1. ~~**装载段是否飞行（产品口径）**~~ **已确认（2026-11-26）：装载段按本档下限 `v_min` 在飞，`v_avg` 分母取 `L + F + A`（见 §6.2.1）。**
2. **`PROXY` 在装配窗口里的替换成本未实测**：`SphereProxy` 建件在模拟器上是否有 > 1 帧的停顿，
   若超过 2 帧则需要"预建空壳、只换顶点"（现有 `replaceWithMeshModel` 是毫秒级，倾向可行）。
3. **`Ω_half = 45°`** 来自整墙舷窗视场（`star-dust-tuning.md` 实测约 90° 全角）。
   真机上头显 FOV 更大（约 100°），是否改成按平台给的值，待真机实测。
4. **星表候选全量遍历**（38 053 + 8 000）：Kotlin 每帧一次点积循环估计 < 1 ms，
   但需要在模拟器上量一次 `res` 读数确认（未验证）。
   **Plan B（评审补充）**：若实测超 2 ms，按 1°×1° 天球格分桶，只遍历 `f̂` 周围
   `± (Ω_half + margin + 预判角)` 的桶。不预先实现，等实测。
5. **`SHELL` 的 40 km 高度上限会改变观感**：40 km–2.94 万 km 这段现在由 T2 曲壳带画（贴在窗上的四边形），
   改成退 `PROXY` 真球之后，"地面"会变成"一颗星球"。这是 **P2 的改善**（球就是球），
   但会和现有 `SURFACE-VIEW` 的一批读数 / 截图基线不一致，需要一次专门的 A/B。
6. **§4 表的阈值与现有实现的实际阈值不一致**（表：`PLATE ≤ 2°` / `LOW ≤ 12°` / `PROXY 12–60°`；
   实现：T2 进入 10.24°、T1 上限 27.7°）。本方案以**表为目标态**，但第 7 步落地前必须先把
   这张对照表补全（每档写"现有实现实际阈值 / 目标阈值 / 差距原因"），否则改的时候会把两条判据揉在一起。

---

## 12. 不做的事

- ❌ 不新增 `L0–L6` 编号（`glossary.md` §16.3 已禁用裸 `L`）
- ❌ 不做自动升档（升档仍要玩家按住 1.8 s；预算不够就顺延并打 `PACE-BUDGET`）
- ❌ 不用"把目标摆近 / 把高度写死"来凑时间（违反 P1）
- ❌ 不把次渲染目标升到模型（`roleCeiling` 是硬上限）
- ❌ 不用 `delay()` 猜装载完成时间（只认探针事件）
- ❌ 不在抵达表演里叠两层（替换，不是叠加）
- ❌ 不为了分级而拆掉现有 T0–T4 分带（本方案是它的**上层分类**，不是替代）

---

## 13. 评审修订记录（2026-11-26 二稿）

一稿（2026-11-26 上午）按负责人两段需求写成。下午做了一次逐条评审，
按"能不能直接写成纯函数 + 会不会让实现跑不通"筛，共 18 条，全部已改在正文：

| # | 级别 | 一稿的问题 | 修订 |
| --- | --- | --- | --- |
| R1 | **致命** | §4 的 `SHELL (60–85°)` / `WORLD (≥85°)` 用"显示半角"判，而显示半角被截在 60° ⇒ `WORLD` **永不可达**、`SHELL` 只在截断边缘（恰好 60°）可达 | 拆 `θ_phys`（不截断，判层级）与 `θ_disp`（截断，判摆位 / 1° 门槛），§4 / §5.1 同步 |
| R2 | **致命** | §1 承诺"同一 `(天体, θ, δ)` 落同一层"，§4.1 又有 `budgetCeiling` ⇒ 自相矛盾；且预算能压贴地带，会露出"世界尽头" | `budgetCeiling` 只压非 `PRIMARY`、贴地带豁免、3 s 滞回 |
| R3 | **致命** | `prefetchWindow` 依赖 `tier`，`tier` 依赖角色，角色依赖 `tEnter`，`tEnter` 依赖 `prefetchWindow` ⇒ 环形依赖 | 用**上一帧**角色的层级估 ETA；新增 `RenderPrefetchNoCycleTest` |
| R4 | 重大 | 视野内最大天体直接当 `PRIMARY`、上限 `WORLD` ⇒ 会为路过的行星建真地形 + 开降落判定 | 拆出 `SALIENT` 角色，上限 `PROXY`；`WORLD` 只给导航目标 |
| R5 | 重大 | 没有"天体类型 × 层级上限"表 ⇒ 恒星 / 气巨也会被升到地形路径 | 新增 `typeCeiling`：恒星 / 黑洞 → `LOW`，气巨 → `SHELL`，只有岩质可 `WORLD` |
| R6 | 重大 | §6.3 ① 直接压缩飞行段，压完可能撞 `v_max` ⇒ 按上限飞又超时，**死循环** | 先按 `v_max` 反算最多能压多少，压不动才进 ② |
| R7 | 重大 | §6.6 装载段写 `min(v_min, …)`，但 `v_min` 是档位下限、飞控会钳回 ⇒ 那个 `min` **永不生效** | 改 `max(v_min, …)` + "距离不够时提前让渡进 `FLIGHT`" |
| R8 | 中 | "装载段在飞还是在等"没写清，与负责人原话「度过预加载时间才进入飞行表演」有歧义 | 新增 §6.2.1 口径澄清 + 若改为等待时的公式变更 |
| R9 | 中 | §6.3 ④ "停在抵达表演起点之外"在跃迁档里没有落点 | 写明落点：保持 `FLIGHT` 相位 + 速度压 `v_min` + 贴脸时的放弃分支 |
| R10 | 中 | 见 R7（同一条的另一处表述） | 同上 |
| R11 | 中 | 滞回只有 10% 比值，`POINT/BLOB` 边界 0.05° 时只有 0.005°，挡不住抖动 | 补 0.02° 绝对下限（2026-11-26 实施时修正为与比值取 `max`，见 §4.2 的实施修正）；并说明 `POINT/BLOB` 不参与建件 |
| R12 | 中 | 次目标统一按 `tEnter` 排序，已入视的目标 `tEnter = 0` 并列 ⇒ 取前 6 是任意顺序 | 已入视按 `θ_phys` 降序排前，预判的排后 |
| R13 | 中 | `tEnter` 用 `acos` 差分，`δ < 1°` 时导数发散 | `δ < 1°` 直接 `tEnter = 0` |
| R14 | 中 | 装载泵 6 ms 与 `pumpPendingBuilds` 8 ms 两笔预算并存 ⇒ 最坏 14 ms/帧 | 合计 ≤ 10 ms |
| R15 | 中 | "取消排队但保留已就位级别"没有过期 ⇒ 6 个次目标全留 `PROXY` 会累积 GPU 内存 | 闲置 20 s 释放到 `PLATE` 以下（只降不拆） |
| R16 | 中 | 分级表只有角径判据，没有高度判据 ⇒ T2 曲壳带会一路画到角径 10°（地球离地 2.94 万 km），观感是"贴在窗上的地表跟着船" | `SHELL`/`WORLD` 加"离地 ≤ 40 km"，超过退 `PROXY` 真球（与 BUG-0127 复现 #3 的旁证一致） |
| R17 | 低 | `RENDER-TARGET` 探针不打角度值，查不出层级是角径还是截断造成的 | 探针同时打 `θ_phys` / `θ_disp`；新增 `TIER-SWITCH`（带原因） |
| R18 | 低 | 没有迁移开关 ⇒ 出问题分不清"新分级错"还是"既有渲染错" | 新增 `render tier on\|off\|auto` 调试指令，`off` 完整退回今天的实现 |

**评审后仍然成立的判断**（一稿的核心没错，不要因为修订而推翻）：

1. 三段优先级 `装载 > 抵达 > 飞行`，抵达 5–10 s 不可压缩、飞行 30–120 s 吸收误差 —— 与负责人原话一致；
2. `v_avg = D/(L+F+A)` 反推选档，取代写死的 60 s 参考；
3. 1° 全角门槛 + 主 / 次 / 背景三分，次目标封顶 `PLATE`/`PROXY`，团内星系永远只贴图；
4. 分级装载 + 入场级别 + 装配窗口（`A − 2 s`）热替换；
5. `T_load_cap = clamp(3×L_est + 20, 30, 120)`。

**评审发现的最重要一条**：R1。它说明一稿的七档表在**纸面上写得出、代码里跑不到**
（`WORLD` 永远选不中，`SHELL` 只在截断边缘恰好可达），这类错误只有落到"θ 用哪个量"才会暴露 ——
所以 §9.2 里专门加了一条 `RenderTierPhysicalAngleTest` 把它锁住。

## 14. 实施记录（2026-11-26，第 1–3 步）

### 14.1 已落地（纯 Kotlin，可 JVM 测）

| 步 | 文件 | 公开类型 | 测试 |
| --- | --- | --- | --- |
| 1 | `app/src/main/java/com/spacetraveler/universe/RenderTiers.kt` | `RenderTier` / `RenderRole` / `RenderBodyKind` / `RenderTiers` / `BudgetCeilingLatch` | `RenderTierTest`、`RenderTierPhysicalAngleTest`、`RenderTierTypeCeilingTest`、`RenderTierBudgetCeilingTest`、`RenderTierShellHeightTest` |
| 2 | `.../RenderTargetClassifier.kt` | `RenderCandidate` / `RenderTargetEntry` / `RenderTargetFrame` / `RenderTargetClassifier` | `RenderTargetClassifyTest`、`RenderPrefetchTest`、`RenderPrefetchNoCycleTest` |
| 3 | `.../LoadPipeline.kt` | `LoadStageState` / `LoadJob` / `LoadDegrade` / `LoadRelease` / `LoadTick` / `LoadStatus` / `LoadPipeline` | `LoadPipelineTest` |

- 全量单测：`.\gradlew.bat :app:testDebugUnitTest` → **416 套件 / 3978 例 / 0 失败**（2026-11-26）。
- 三个模块**尚未接线**（第 4–6 步），当前对运行时行为零影响；删掉它们只需删文件。
- 滞回余量按 §4.2 的「实施修正」用 `max`，见 `docs/changes/2026-11-26-render-tier-hysteresis-margin.md`。

### 14.2 实施中发现的两处口径问题

| # | 位置 | 二稿写法 | 实施结论 |
| --- | --- | --- | --- |
| F1 | R1 | 「`SHELL`/`WORLD` 两档永不可达」 | 显示半角截到 60° 且 60° 落在 `SHELL` 区间 ⇒ `SHELL` 在截断边缘可达，只有 `WORLD` 永不可达。结论不变（不能用 `θ_disp` 判层级），测试钉的是「`WORLD` 不可达」。 |
| F2 | §5.3 ② | `tGrow` 命中就升 `SECONDARY` | `tGrow` 对"已经过 0.5° 门槛"的目标返回 `0`；若把 `0` 当成"即将入场"，一颗在视野外 120° 的大天体也会被选成主目标。实现只在 `θ_phys < 0.5°` 时使用 `tGrow`；导航目标的主目标判据只认 `sighted` / `tEnter`。 |

### 14.3 下一步的前置

1. 第 4 步（`warp/LegPacing.kt`）与第 5 步（`flight/FlightSession.kt`）按 §10 实施；
   `ThrottleTierFromBudgetTest` / `LegPacingArrivalPriorityTest` / `LegPacingLoadFloorTest` **与实现同批**落地。
2. **第 7 步之前必须先补 §11 第 6 条那张阈值对照表**（现有实现实际阈值 / 目标阈值 / 差距原因），
   否则"分级错了"与"既有渲染错了"分不开。
3. R18 的迁移开关（`render tier on|off|auto`）与第 6 步同批；`off` 必须能完整退回今天的实现。

---

## 15. 实施记录（2026-11-26，第 4–7 步）

### 15.1 已落地

| 步 | 文件 | 内容 | 测试 |
| --- | --- | --- | --- |
| 4 | `warp/LegPacing.kt` | `LegBudget.arrivalTier`；抵达段**不可压缩**；装载超时 `Δ` 只压飞行段，并按 `v_max` 反算最多能压多少（R6）；压到 30 s 地板置 `flightCompressedToFloor`；`loadWaitCapSeconds = clamp(3×L_est+20, 30, 120)`；装载段速度钉 `v_min`（R7/R10）、距离不够提前进 `FLIGHT`；`degradedArrivalTier` / `tierForBudget` / `paceDetailText` | `LegPacingPlannerTest`、`LegPacingArrivalPriorityTest`、`LegPacingLoadFloorTest` |
| 5 | `flight/FlightSession.kt` | `setLegLoadReadyProbe` 改为按 `(阶段, 入场级别)` 回答；选档由 `v_avg` 反推（`tierForBudget`），退化为 `tierForDistance`；`approachPaceDetailText` / `approachArrivalTier` / `takeArrivalTierDegradation` / `paceBudgetDeficitText` | `ThrottleTierFromBudgetTest`、`FlightSessionWarpTest`（装载段） |
| 6 | `universe/RenderTierPump.kt` + `tablet/PortholeEditorHost.kt` | 新增纯 Kotlin 编排器：每帧 `RenderTargetClassifier` → 四条上限 → `LoadPipeline` → 探针；预算压力自足（上一帧 `skippedByBudget > 0` 即下压，3 s 滞回）；组合根只做取样与落日志；`PACE` 追加读数、`PACE-BUDGET`、`PACE-DEGRADE` | `RenderTierPumpTest` |
| 7 | `porthole/PortholeSpace.kt` | 新增只读计划 `renderTierPlan`；中心天体"真球 or 纸板"改由**分级层级**判（`LOW` 及以上 = 真球），分级关闭时退回旧 2° 阈值；组合根每帧写入计划，`render tiers off` 立刻清空 | 由 `RenderTierTest` / `RenderTierPumpTest` 间接覆盖；**画面需人眼 A/B** |
| — | `universe/SkyBody.kt`、`SystemSkyLayout.kt`、`navigation/SystemSkyFromCruise.kt` | `SkyBody` 增 `physicalHalfAngleDegrees`（`null` = 未记录，退回显示值）；到站与超巡两条生产路径都填它 —— 这是 R1 真正落地：判层级拿物理值，摆位拿显示值 | `SkyBody` 无单测，由 `RenderTierPhysicalAngleTest` 锁判据侧 |

**全量单测**：`.\gradlew.bat :app:testDebugUnitTest` → **420 套件 / 4004 例 / 0 失败 / 1 跳过**（2026-11-26 本轮）。
**索引校验**：`python tools/index/build_index.py --check` → 退出码 0。

### 15.2 §11 第 6 条：阈值对照表（第 7 步的前置）

| 档 | 目标阈值（本方案） | 现有实现的实际阈值 | 差距原因 | 第 7 步的处理 |
| --- | --- | --- | --- | --- |
| `POINT` | θ_phys < 0.05° | 星点层（`StarLayer`），不建天体实体；1 px ≈ 0.07° | 一致（星点层就是 POINT 的承载者） | 分级关闭 / 级别 ≤ `BLOB` 时**仍走天体 impostor**（星点层接管尚未接线），不删实体、不制造消失 |
| `BLOB` | 0.05–0.5° | 深空图集加色公告板；天体路径有**显示下限**（恒星 0.6° / 行星 0.35°） | 显示下限把物理 0.01° 抬到 0.6° ⇒ 用显示值判会升到 `PLATE`（R1） | 同上：判层级用 `physicalHalfAngleDegrees`，画法暂不降级 |
| `PLATE` | 0.5–2° | T0 圆面 impostor 一直画到 **12°**（`SurfaceBandSpec.T0_T1_BOUNDARY_DEG`）；跃迁交接 impostor 到 2.2°（`WarpSkyHandoff`） | 现有上限宽 6 倍 | 分级开启时 `LOW` 段（2–12°）改画低模球，圆面只留在 `< 2°`（见 15.5.2） |
| `LOW` | 2–12° | **已接线**：分级计划给 `LOW` 及以上的天体跳过关面，走 `SphereProxy` 低模球（θ<40° ⇒ icosphere L4，5 120 面） | — | 已落地（15.5.2）；`render tiers off` 逐字退回圆面 |
| `PROXY` | θ_phys 12–60° | T1 球面代理实际 **12°–27.7°**（`CelestialDepthCompression`：窗距 1.2 m + 壳半径 ⇒ sinθ ≤ 0.4644）；T2 进入也按 27.7° | 27.7° 是**几何上限**，不是判据选择 | 不变；60–85° 的 `SHELL` 仍由 T2 曲壳带画 |
| `SHELL` | θ_phys 60–85° 且离地 ≤ 40 km | T2 曲壳带 **27.7°–85°**（进入 27.7° + 2° 回滞） | T1 上限压着 T2 的进入角 | 不变；"27.7–60° 改由真球画"需要先放宽深度压缩（§11 第 5 条 A/B） |
| `WORLD` | θ_phys ≥ 85° 且 h ≤ 5 m | T3 地形 ≥ 85°、T4 落地 5 m（`SurfaceBandSpec`） | 一致 | 不变 |
| 档位选择（选档） | `v_avg = D/(L+F+A)` 反推最低能容纳档 | `ThrottleTier.tierForDistance(distance)`（写死 60 s 参考） | 装载估计 8 s 与 40 s 的同距离航段要求不同 | **已替换**（第 5 步），保留 `tierForDistance` 仅作 `null` 兜底 |

**结论**：第 7 步不能把"目标态阈值"直接抄进渲染器 —— 现有实现有四处比目标态更宽（`PLATE` 到 12°、T2 从 27.7° 起、显示下限、星点层未接管），
直接改阈值会同时改动四段观感。本轮采取**最小可回退**落地：渲染侧只接"真球 / 纸板"这一处（它今天就有现成两条路径，改成按层级判结果逐段相同），
其余四段留待各自 A/B（见 15.3）。

### 15.3 与二稿的偏差（实施结论）

| # | 位置 | 二稿写法 | 实施结论 |
| --- | --- | --- | --- |
| S1 | §10 / §13 R18 | 调试指令 `render tier on\|off\|auto` | **已存在 `render tier`**（舷窗活跃度档，ADR-0017）。新指令改为 **`render tiers`**（多一个 s），`render tier` 保持原义；`render tiers` 接受 `on` / `off` / `auto` / `status`（裸发 = `status`） |
| S2 | §4.1 预算上限 | "装载排队超预算时临时下压一档"，未写压到哪一档 | 压到 **`LOW`**（`RenderTierPump.DEFAULT_BUDGET_CEILING`）：`PROXY→LOW` 还有轮廓，一步退到 `PLATE` 会在换档瞬间"换脸"（R2 要挡的形态） |
| S3 | §10 第 7 步 | "`LOW` 走低模、`PLATE` 走离屏烘焙" | **已接线（2026-11-26 傍晚）**：2–12° 的行星按分级计划走 `SphereProxy` 低模球（15.5.2），并且 `PortholeSpace` 新增**逐天体实际档位账本** `drawnTierPlan` / `failedTierPlan`（15.5.3）—— 每个天体各自回答"这一帧真的画到了哪一档"。impostor 仍是**一份实体装全部天体**（合批本身是对的：15 张四边形不值得 15 个实体），但"哪颗画到了哪一档"不再靠合批推断，所以分档记账这一层已不需要拆实体 |
| S4 | §8.1 就位事件 | "只认真实建件" | 就位事件改由**渲染侧实际画法**驱动：`PortholeSpace.drawnTierPlan`（`WORLD`/`SHELL`/`PROXY`/`LOW`/`PLATE`）逐天体转给 `reportDrawn`，真建失败走 `failedTierPlan` → `reportFailed`。**抵达门刻意仍问数据层**（`ArrivalBodyPreload`）：跃迁途中窗外是出发系统，目的地在逐天体表里还不存在，拿泵回答会永久 `false` 或提前开门（见 15.5.3 与 `renderTierPump` 字段 KDoc） |
| S5 | §4.1 `SHELL`/`WORLD` 高度判据 | 离地 ≤ 40 km | 组合根喂泵的 `altitudeAboveGroundM` 目前恒为 `POSITIVE_INFINITY`（地形高度只有 T2/T3 自己知道）；本流水线封顶 `PROXY`，高度分支在这里**恒不触发**，与"天体不在脚下"的语义一致 |
| S6 | §11 第 6 条 | 第 7 步前补对照表 | 已补（15.2），结论是"目标态阈值不能直接抄进渲染器"，见上 |
| S7 | §8.2 分级装载 | 队列开建后由建件器回调报告就位 | **队列已进任务（`buildsPerTier = true`，2026-11-26 傍晚）**。旧状态（永久停在 `BUILDING`、`就位=0 在建=1` 持续 32 s、抵达门被判"未就位"）的根因是"没人回调"；现在每帧逐天体回调 `reportDrawn`，`就位=N 在建=0` 与 `drawnTierPlan` 一致（15.5.3）。建件仍在 `PortholeSpace` 的同步刷新里，`LoadPipeline.advance` 的 `started` 只用于预算记账与排队顺序，不另起异步建件器 |
| S8 | §10 R18 | 读数指令写作 `render tiers status` | 只实现了裸发 `render tiers`；模拟器实敲 `render tiers status` 被拒（"只接受 on / off / auto"）。已补 `status` / `读` / `状态` 三个词形，并把该行写进 `help` |
| S9 | §9.1 `RENDER-TARGET` | 只要求打主 / 次 / 背景 | 少打"显著"会让读数对不上账（实测「本帧=15 / 主=无 / 次=0 / 背景=14」）。已补 `显著=<id>(层级 θ_phys θ_disp 视线)`，`describe()` 补「本帧 / 累计」两个计数 |

### 15.4 没覆盖的

1. **星点层接管 POINT / BLOB**：天体投影仍需 impostor 兜底，否则远星会从画面消失。
2. **T1 深度压缩上限 27.7° → 60°**：要改 `CelestialDepthCompression` 与壳半径，牵动舷窗几何，需单独 A/B。
3. **40 km 以上从 T2 改画真球**（§11 第 5 条）：会改变 `SURFACE-VIEW` 的读数基线，需专门截图 A/B。
4. **画面人眼验收**：只做了统计 A/B（见 15.5），没有逐块人眼判据；`LOW` 低模球落地后还要按档各拍一组。
5. **装配窗口的逐天体热替换 / 降级**：本轮只把"实际档位"接进了流水线读数与失败降级；
   抵达表演期间按天体升档（`PROXY → SHELL` 等）还没有消费者，属下一步。

### 15.5 统一验证（2026-11-26 本轮）

| 手段 | 判据 | 结论 | 档位 |
| --- | --- | --- | --- |
| `:app:testDebugUnitTest` | 0 失败 | **420 套件 / 4004 例 / 0 失败 / 1 跳过** | JVM 已验证 |
| `:app:assembleDebug` | BUILD SUCCESSFUL | 通过（`app-debug.apk` 已装进模拟器） | 模拟器已验证 |
| `build_index.py --check` | 退出码 0 | 通过 | — |
| `render tiers status` | 一行读数与账目自洽 | `模式=auto（新分级） 本帧=15(累计=15) 主=无 显著=1 次=0 背景=14 · 装载=未接线（就位由数据层回答） · 预算上限=无 帧预算=6.0ms` | 模拟器已验证 |
| `RENDER-TARGET` 探针 | 变化时打一行，带 θ_phys / θ_disp / 显著 | `主=无 显著=阋神星(低模 θ_phys=5.00° θ_disp=5.00° 视线=4.9°) 次=0[] 背景=14 预算=无 来源=NONE` | 模拟器已验证 |
| `render tiers off` → `on` | 关：输出空表、渲染侧退回旧阈值；开：恢复 | 关后 `模式=off 本帧=0`，画面不变；开后恢复判定 | 模拟器已验证 |
| 画面 A/B（30° 到站，静态） | 开 / 关两态像素差 vs 同态两帧噪声 | 开↔关 平均差 **1.876**（>8 占 9.08%）／同态两帧 **1.445**（6.83%）⇒ 差在噪声内（星面米粒在动），**没有换脸** | 模拟器已验证 |

#### 15.5.1 真实航段（2026-11-26 15:2x，承接 §15.4 之前没做的"三段节奏实测"）

| 判据 | 实测 | 档位 |
| --- | --- | --- |
| 三段真的按 `LOAD → FLIGHT → ARRIVE` 跑 | `WARP-PHASE: IDLE → ALIGNING（0.6 s）→ CHARGING（3.0 s）→ TRANSIT`；`PACE: 飞行表演 111.2 s · 剩余 2.74e+07 ly` → `PACE: 抵达表演 7.8 s · 入场=球面代理 装配窗口=5.8 s` → `PACE: 本段完成` → 下一段 `飞行表演 43.1 s` | `模拟器已验证` |
| 抵达段不可压缩、装配窗口 = 抵达 − 2 s | 7.8 → 5.8；9.9 → 7.9；倒计时到 `0.1 s` 仍不跳段 | `模拟器已验证` |
| 飞行段吸收距离误差 | 爬档到 `星系团跃迁` 后 `飞行 111 s` 从 2.74e7 ly 单调降到 `0.9 s` 时剩 6.1e4 ly，自动降一档进抵达 | `模拟器已验证` |
| `PACE-BUDGET` 只在预算真不够时出、每档一行 | 5 行（`恒星际 5.72 → 星区 59.6 → 星系内 620 → 星系际 6.45e3 → 星系群 6.72e4 ly/s`），爬到 `星系团跃迁` 后不再出 | `模拟器已验证` |
| `PACE` 探针不得刷屏 | 51 行 / 3.5 分钟 = **0.24 行/秒**（修复前 ≈10 行/秒，见 [BUG-0206](../bugs/BUG-0206-pace-probe-log-spam.md)） | `模拟器已验证` |
| 装载段读数 | 两段航段装载都是 **0 s**（数据层已就绪）⇒ `装载 x.x s` 分支**未被真实触发** | 未验证 |

> **未决（需负责人拍板）**：抵达表演结束后是否还要走 10 s 退出窗口。实测两种都出现过 ——
> 落在星系那一跳（`chart:group/95594/g0`）多出 10 s 窗口才 `ARRIVAL` / `DOCK`；
> 落在星系群那一跳（`chart:group/10123`）`抵达表演 0.1 s` 之后 70 ms 就 `本段完成`。
> 差别只在"到站门在抵达表演结束那一刻是否已满足"，本方案没写这条关系。
> 改动会改变玩家可见时长 ⇒ 先拍板再写修改报告，本轮只记录。

> 进场景这一步本身是一条坑：`am start` 之后停在 2D 首页面板，**必须先点「进入宇宙场景」**
> 才会开 Stage，之前调试通道是断的（端口未监听，`Invoke-WebRequest` 报"连接被意外关闭"）。
> `adb shell input tap 200 384` 在默认窗口下有效（KB C 系列 §3.2 的同一结论）。

#### 15.5.2 `LOW` 低模球落地（2026-11-26 15:5x）

| 判据 | 实测 | 档位 |
| --- | --- | --- |
| 2–12° 的行星按分级计划画低模球 | `planet 5` → `SURFACE-DISC: 未接管 天体=阋神星 原因=分级计划要求低模球（半角=5.06°）` + `球面代理建网格 天体=阋神星 细分=4` + `行星球面代理 激活=1 … 物理角径=5.08° 渲染角径=5.08° 眼距=900.00m 半径=79.73m` | `模拟器已验证` |
| `render tiers off` 逐字退回圆面 | `render tiers off` → `SURFACE-DISC: 圆面已接管 天体=阋神星 着色器=模拟器版 渲染半角=5.08°` | `模拟器已验证` |
| 角径跨 40° 时换细分档 | `球面代理建网格 天体=阋神星 细分=4` → 逼近后 `细分=5`（`FINE_SUBDIVISION_HALF_ANGLE_RAD=40°` 同一门） | `模拟器已验证` |
| 帧率不因多建一颗 L4 球掉档 | `res` → 29.0 fps（p95 间隔 50 ms），与改动前同档 | `模拟器已验证` |
| 全量单测 | `:app:testDebugUnitTest` → **421 套件 / 4 011 例 / 0 失败** | JVM 已验证 |
| 人眼判据（5° 处"低模球 vs 圆面"哪个更好） | 两帧都留档，**未拍板**：低模球在 5° 处的顶点间距 4.3°，面片感比圆面着色器明显；是否把 `PLATE`/`LOW` 边界从 12° 下移（或在 2–6° 保留圆面）**需要人眼 A/B 决定** | 未验证 |

> 落地方式（可回退）：`PortholeSpace` 只加了一处判据 —— `renderTierPlan` 给到 `LOW` 及以上时
> 跳过关面（`SURFACE-DISC: 未接管 原因=分级计划要求低模球`），并放开 `T0_T1_BOUNDARY_DEG` 的球面代理下限。
> 计划为空（`render tiers off`）= 旧行为，逐字不变。
>
> 取证图：[`docs/art/render-tier-low/ab-compare.png`](../art/render-tier-low/ab-compare.png)
> （左 = 低模球 / 右 = 圆面，同一机位，两帧相隔约 4 s，船仍在超巡）。

#### 15.5.3 逐天体实际档位 + 分级装载接线（2026-11-26 16:1x）

| 判据 | 实测 | 档位 |
| --- | --- | --- |
| 每个天体各自记"实际画到哪一档" | `render tiers status` → `· 实际=15[贴片=14 低模=1]`（`planet 5`，阋神星走 L4 低模球、其余 14 颗在 impostor 合批里） | `模拟器已验证` |
| 中心天体真球记 `LOW`、背景行星记 `PLATE` | 抵达太阳后 `主=太阳`；`RENDER-TARGET: 主=太阳(低模 θ_phys=34.78°…)`；`TIER-SWITCH: 太阳 光点→低模 原因=角色上限视野显著目标`；同一帧 `实际=15[贴片=14 低模=1]` | `模拟器已验证` |
| `render tiers off` 时账本仍如实、泵不进队 | `off` → `模式=off 本帧=0 … 实际=15[贴片=15]`（圆面接管）；`on` 恢复 `实际=15[贴片=14 低模=1]` | `模拟器已验证` |
| 队列不再永久停在 `BUILDING` | 三个场景（开局 / 5° 行星 / 太阳真球）连续读数都是 `装载 就位=1…2 在建=0 排队=0 失败=0`；旧状态是「就位=0 在建=1」持续 32 s | `模拟器已验证` |
| 抵达门不被泵卡死 | 星系群跃迁（`chart:group/10123`）与回到 `Sol` 两段都打 `PACE: 本段完成`；到站后 `WARP-PHASE: TRANSIT → IDLE`，进系统后 `天体=15` | `模拟器已验证` |
| 真建失败才降级 | 两段航段 + 两次摆位全程 `LOAD-DEGRADE` / `LOAD-STAGE` **0 行**（没有把"锥外没画"误判成失败） | `模拟器已验证` |
| 帧率不因每帧逐天体回告掉档 | 同一机位 `res`：`render tiers off` 23.6 fps / `on` **28.2 fps**（p95 50 ms）—— 差异在模拟器抖动范围内，`on` 侧不慢于 `off` | `模拟器已验证` |
| 全量单测 | `:app:testDebugUnitTest` → **421 套件 / 4 011 例 / 0 失败** | JVM 已验证 |

> 落地方式（可回退）：`PortholeSpace` 新增 `drawnTierPlan` / `failedTierPlan`，由**真正选画法的那几处**
> 逐天体写；组合根在 `advanceRenderTiers` 里每帧转发给 `RenderTierPump.reportDrawn` / `reportFailed`，
> 并把 `buildsPerTier` 改回 `true`。抵达门仍问 `ArrivalBodyPreload`（理由见 S4）。
> 回退只需 `render tiers off`（计划空 ⇒ 旧阈值 + 泵输出空表）。

---

## 16. 装配窗口的逐天体热替换时序（2026-11-26 晚 · 已落地，JVM 已验证）

§6.4 只写了"前 3–8 s 换件、最后 2 s 不换"，没有写清**谁提出换件、按什么时刻判定、失败怎么办**。
§15.4 第 5 条把它列为"下一步"。本节只定时序与判定，**不改任何代码**；
实现清单见 §16.8，验收见 §16.12。

### 16.1 三个问题与结论

| 问题 | 结论 | 为什么 |
| --- | --- | --- |
| 谁请求**升档**？ | **没有额外的请求者**。分类器每帧解析出的层级（角径 + 滞回 + 类型 / 角色 / 流水线上限取严）就是升档目标；装配窗口只决定"**何时禁止变化**"（冻结）与"**失败回退到哪一档**"，自己不重新分类 | 泵已经是计划的唯一写者。再加一个"请求者"就有两个写者，违反 `modular-decoupling.mdc` §三.1 |
| 谁请求**降级**？ | 两条，都有既有出处：① 会话的装载超时降级（§6.3③，`FlightSession.takeArrivalTierDegradation`）；② 渲染侧建件失败（§8.2④，`reportFailed`）。**抵达表演开始后 ① 一律作废**；② 只允许一次"回退到已画层级" | ① 在表演中降档 = 当着玩家的面换脸（P2）；② 不回退会让泵每帧重试同一层（`planetProxyMeshes` 只缓存成功，见 §11 第 2 条） |
| 来不及 / 失败怎么办？ | 冻结时保持"**上一帧实际画出来的层级**"，不再动；窗口结束后打一行"未达到目标"，**不补降级** | 入场级别已经由抵达门保证过底线；表演尾段掉档比"没升上去"更糟 |

> **这里的"升档"指渲染层级，不是跃迁档位。** §12 的"不做自动升档"说的是 `ThrottleTier`（升档仍要玩家按住 1.8 s），
> 与本节的 `PLATE → PROXY` 无关；两条不要混。

### 16.2 三个单一所有者（本节不新增第四个）

| 量 | 唯一写者 | 读者 | 现有入口 |
| --- | --- | --- | --- |
| 本段入场级别 | `FlightSession`（`LegBudget.arrivalTier`） | 泵 / 抵达门 | `approachArrivalTier()` |
| 每个天体的**计划**层级 | `RenderTierPump`（`renderTierPlan`） | `PortholeSpace` | `update()` 的 `tiers` |
| 每个天体**实际画到**哪一档 | `PortholeSpace`（`drawnTierPlan`） | 泵（`reportDrawn`） | 组合根每帧转发 |

装配窗口**不是**第四个所有者：它只是泵内部的一段判定，输出"主目标的计划层级要不要改写"。
所以本节不新增表、不新增写者，也不让 `PortholeSpace` 反向问"现在该换哪一档"。

### 16.3 状态机

```
CLOSED ──抵达表演第一帧──▶ OPEN ──抵达剩余 ≤ 2 s + 1 帧──▶ FROZEN ──离开 ARRIVE──▶ CLOSED
```

| 状态 | 进入条件 | 主目标计划 | 允许建件 |
| --- | --- | --- | --- |
| `CLOSED` | 不在 `ARRIVE`（`LOAD` / `FLIGHT` / `DONE` / 没接管） | 分类结果（不改写） | 是 |
| `OPEN` | 会话相位 = `ARRIVE`，`arrivalSecondsLeft != null`，主目标 id 非空；离开 `ARRIVE` 即关窗（同一段 `ARRIVE` 只穿越一次，重开只由主目标变化触发、至多一次） | **不改写**：计划就是泵本帧解析出的 `targetTier`（**含滞回**，不是裸 `tierFromAngle`）；窗口只做"抑制降档" | 是（一次换件） |
| `FROZEN` | `arrivalSecondsLeft ≤ 2.0 s + max(dt, 0.1 s)` | 锁为**上一帧 `drawnTierPlan`**（没有则入场级别） | **否** |

> **`targetTier` 用"解析后的层级"而不是裸角径（2026-11-26 定稿）**：`RenderTierPump.resolveTier` 已经把
> 角径、滞回、类型 / 角色 / 预算 / 流水线四条上限全部合完。装配窗口若改用裸 `tierFromAngle`，
> 等于在表演里**绕过 §4.2 的滞回**，阈值附近会重新出现"换脸"。窗口的职责是**限时**，不是重新分类。

> **前提：抵达表演内 `v = 0`**，主目标的物理角径不变，所以渲染侧自己按角径选路径的那几处
> （`PortholeSpace` 用物理半角决定 `LOW` / `PROXY` 细分）也不会在窗口里跨阈值。
> 若将来抵达表演允许残余速度，必须把渲染侧的角径判据也纳入冻结 —— 本轮不做（见 §16.11）。

**为什么冻结要加一帧余量**：计划 → 屏幕差一帧（§15.5.3：`PortholeSpace` 这一帧用的是上一帧的计划）。
若在 `剩余 = 2.0 s` 才锁，最后一次计划改动会落在 `1.9x s` 处。冻结阈值取 `2.0 + max(dt, 0.1 s)`，
保证**任何计划改动生效的时刻都 > 2.0 s**。

**为什么锁"已画"而不是"目标"**：锁本身必须对画面**零影响**。若 `上一帧画的是 PLATE、计划是 PROXY`
（代理还没建完），锁 `PLATE` 只是把计划拉回屏幕上已经存在的状态；锁 `PROXY` 反而会在表演尾巴上请求一次换件，
正是 §6.4 要禁止的形态。

### 16.4 时间轴（逐时刻的动作者）

| 时刻 | 动作者 | 动作 | 日志（变化才打） |
| --- | --- | --- | --- |
| 锁定后 ~ `LOAD` / `FLIGHT` | 会话 | 只保证入场级别；装载超时按 §6.3 ①→②→③ 压飞行、让带宽、降一档 | `PACE-DEGRADE`（既有） |
| 同上 | 泵 | 分类照常；`PRIMARY` 豁免 `budgetCeiling`；主目标计划 = 分类结果 | `RENDER-TARGET` / `TIER-SWITCH`（既有） |
| `ARRIVE` 第一帧 | 泵 | 记 `entryTier = min(本段入场级别, targetTier)`、`targetTier`、`drawnAtOpen`；**计划不改写**（分类结果本来就是它）。若 `drawnAtOpen < targetTier`，屏幕上的"换件"由渲染侧这一帧的懒建件兑现 | `ASSEMBLY: 开 …` |
| 窗口内（`> 2 s + 1 帧`） | 泵 | 计划保持分类结果；分类若给出更低的目标 ⇒ **抑制**（主目标只升不降）；收到主目标**任一层**建件失败 ⇒ 锁为失败前的 `drawn`，本段不再升 | `ASSEMBLY: 抑制降档` / `ASSEMBLY: 换件失败` |
| 窗口内 | 会话 | 装载超时降档请求**在 `ARRIVE` 内作废**（`takeArrivalTierDegradation` 自己返回 `null` 并标记本段已处理） | `ASSEMBLY: 忽略降级` |
| `FROZEN`（`≤ 2 s + 1 帧`） | 泵 | 计划锁为上一帧 `drawn`；`pipeline.request(fullTier = 锁值)` ⇒ 队列自然停止往上建 | `ASSEMBLY: 冻结 保持=… 目标=… 达成=是/否` |
| `ARRIVE → DONE` 或相位离开 | 泵 | 解锁；下一帧起回 `CLOSED`，常规分级（T2/T3 接管照旧） | `ASSEMBLY: 结束 换件=n 达成=…` |
| 期间主目标 id 变化 | 泵 | 旧锁立即失效，新主目标**重开一次**窗口（同一段最多重开一次） | `ASSEMBLY: 重开 旧→新` |

**为什么换件发生在窗口第一帧，而不是"前 3–8 s 里随便挑一刻"**：计划从抵达第一帧起就是分类结果，
渲染侧是"计划说哪一档，就在那一帧同步建"（§15.3 S7：建件仍在 `PortholeSpace` 的同步刷新里），
所以换件自然落在第一帧。**越早越确定**：观众看到完整层级的时间更长，也不会把建件的掉帧挪到表演中段。
"前 3–8 s"是允许范围，不是目标。

### 16.5 判定伪代码（纯函数）

```kotlin
// 每帧一次；由 RenderTierPump.update 在分类之后调用。不读外部可变状态，不改任何表。
fun advance(input: AssemblyInput): AssemblyOutput =
    when {
        input.legPhase != LegPhase.ARRIVE ||
            input.arrivalSecondsLeft == null ||
            input.primaryId == null -> close(input)           // 结束一行（若之前是 OPEN / FROZEN）
        state == CLOSED || input.primaryId != primaryId -> open(input)   // 记 entry / target / drawn；planTier = null
        input.arrivalSecondsLeft <= FREEZE_SECONDS + max(input.deltaSeconds, MIN_STEP_SECONDS) ->
            freeze(input)                                      // 锁 = lastDrawn ?: entry
        state == FROZEN -> hold()                              // 计划 = 锁值，allowBuild = false
        input.primaryBuildFailed ->
            fallback(input)                                    // 锁 = lastDrawn ?: entry，本段不再升
        else -> maintain(input)                                // 不改写；分类目标变低则抑制
    }
```

输出只有三样：`planTier`（`null` = 不干预，用分类结果）、`allowBuild`、`logLines`。
泵把它作用在 `tiers[primaryId]` 上，再交给流水线与渲染侧 —— **计划与流水线读的是同一个值**，
不会出现"计划升了、队列还按旧档建"。

**实现补充（2026-11-26 落地时定的一条）**：若**开窗那一帧就已经越过冻结线**
（例如接管晚了、第一帧只剩 2 s），当帧先 `open` 再立刻 `freeze`，两条日志同帧落。
否则会出现"已经该锁的时刻还放行一次换件"，与 §16.7 第 2 条冲突。

常量：

| 常量 | 值 | 依据 |
| --- | --- | --- |
| `FREEZE_SECONDS` | `2.0` | 直接复用 `LegPacingPlanner.ARRIVAL_ASSEMBLY_RESERVE_SECONDS`，不另立一个数 |
| `MIN_STEP_SECONDS` | `0.1` | 与 `LegPacingPlanner` 的单步上限同值；防止某帧 `dt` 异常小导致余量消失 |
| 窗口 | `arrivalSecondsLeft − 2 s` | §6.4；`LegRun.assemblyWindowSecondsLeft` 已经算好，会话可直接读 |

### 16.6 降级的三条来源与闸门

| 来源 | 触发 | `LOAD` / `FLIGHT` | `ARRIVE` |
| --- | --- | --- | --- |
| 装载超时（§6.3③） | `LegRun.flightCompressedToFloor` | 允许，降一档；同一段一次 | **作废**（`takeArrivalTierDegradation` 返回 `null` 并标记已处理） |
| 建件失败（§8.2④） | 渲染侧 `failedTierPlan` | 允许，按 `lowerTier` 降一档 | **只回退，不降级**：计划锁到 `lastDrawn`，`buildCeiling` 自然收窄，不再重试 |
| 预算上限（§4.1） | `budgetCeiling` | 只压非 `PRIMARY` | 同左（`PRIMARY` 永不受压） |

**为什么 ① 在 `ARRIVE` 内作废**：降级存在的目的是保护**抵达门**（宁可贴片先上，也不让装载把整段拉长），
不是让表演中途换脸。5–10 s 的表演里掉一档，玩家看到的是"刚看清又糊了"；
而入场级别在这一刻已经由抵达门保证过。

**为什么 ② 只回退不降级**：渲染侧这一帧已经自己退回 impostor（`failedTierPlan` 是"真的去建了、建不出来"），
计划必须跟着它走；否则下一帧泵还会请求同一层，形成"每帧重试 → 每帧失败"的循环。
回退值取**已画层级**，所以回退本身不可见；`buildCeiling` 由 `LoadPipeline.onFailed` 收窄，后续不再重试。

### 16.7 不变式（实现后逐条写成断言）

1. 抵达表演内主目标的**实际画出层级**单调不降（纸板 → 真球，至多一次）。计划本身在冻结 / 失败回退时可能被拉回 `drawn`，但那两次都**不改变画面**。
2. 会**改变画面**的计划改写只发生在 `arrivalSecondsLeft > 2.0 s + max(dt, 0.1 s)`；进入 `FROZEN` 之后零改写（`planTier` 恒等于锁值，且锁值 = 已画层级）。
3. 冻结本身不产生画面变化：锁值取上一帧 `drawn`，把计划改回"屏幕上已经存在的那一档"。
4. 一段抵达表演**至多一次有效换件**（屏幕上的纸板 → 真球）；主目标变化时重开窗口，重开也至多一次。
5. 冻结后流水线对主目标的 `fullTier` 不再上升（`request(fullTier = 锁值)`），队列不会再开新层级。
6. **抵达门仍问数据层**（§15.3 S4 不变）：本窗口只回答"开演之后画到哪一档"，不回答"能不能开演"。

### 16.8 实现时的改动面（2026-11-26 已落地）

| 文件 | 改什么 | 为什么不是新模块 |
| --- | --- | --- |
| **新增** `universe/ArrivalAssembly.kt` | `AssemblyPhase` / `AssemblyInput` / `AssemblyOutput` + `ArrivalAssembly` 状态机（`advance` / `reset`） | 有独立状态与时钟，必须能 JVM 测；塞进泵会让泵同时管分类与时序 |
| `universe/RenderTierPump.kt` | `update` 里先算完全部层级，再 `applyAssemblyWindow` 覆写主目标，**最后**才进队列；新增 `lastDrawnTierOf`（`reportDrawn` 缓存）与 `primaryBuildFailedPending`（`reportFailed` 转来）；`RenderTierFrameInput` 增 `arrivalSecondsLeft`（默认 `null`）；`describe()` 末尾加 `装配=…` | 泵已经是计划的唯一写者 |
| `flight/FlightSession.kt` | `takeArrivalTierDegradation` 增加闸门（`LegPacingPlanner.mayDegradeArrivalTier`）；新增 `markArrivalDegradationIgnored()` 供 `ASSEMBLY: 忽略降级` 探针每段打一次 | 相位与降级标志都在会话里，闸门必须放在所有者一侧 |
| `warp/LegPacing.kt` | 新增纯函数 `mayDegradeArrivalTier(run)` = `flightCompressedToFloor && phase != ARRIVE` | 让闸门能 JVM 直测，不用造真装载超时航段 |
| `tablet/PortholeEditorHost.kt` | 输入填 `arrivalSecondsLeft = session.approachPerformanceSecondsLeft()`；降级被作废时落 `ASSEMBLY: 忽略降级` | 组合根只做取样与落日志 |
| `porthole/PortholeSpace.kt` | **未改** | 它只读计划、写实际档位；改它就把时序又散成两处 |

新增字段一律带默认值（`arrivalSecondsLeft = null`），既有单测与 `render tiers off` 逐值不变。

**未接线（`buildsPerTier = false`）时窗口不介入**：没有 `reportDrawn` 账本就无从知道"已画层级"，
硬拿入场级别当锁值会把分类结果**降**下来（违反只升不降），所以 `update` 里这一支直接 `assembly.reset()`。

**没有加 `FlightSession.approachPhase()`**（原计划要加）：`approachPerformanceSecondsLeft()` 已经是
"在 `ARRIVE` 就非空、否则 `null`"，再加一个相位入口等于让同一个事实有两个来源。
窗口用 `arrivalSecondsLeft == null` 判"不在表演"，一处判定、不会漂移。

### 16.9 探针（产品日志通道，不是 `FlowStage`）

| 行 | 频率 | 内容 |
| --- | --- | --- |
| `ASSEMBLY: 开` / `ASSEMBLY: 重开` | 每段一次（重开同段至多一次） | `主=… 入场=… 目标=… 已画=… 窗口=…s` |
| `ASSEMBLY: 换件` | 主目标**实际画出**层级变化时（泵从 `reportDrawn` 看到） | `主=… 旧→新 剩余=…s` |
| `ASSEMBLY: 抑制降档` | 每一对（旧 → 新）一次 | `主=… 旧→新（被抑制） 原因=抵达表演内只升不降` |
| `ASSEMBLY: 换件失败` | 每段一次 | `主=… 目标=… 保持=… 原因=建件失败` |
| `ASSEMBLY: 冻结` | 每段一次 | `主=… 保持=… 目标=… 剩余=…s 达成=是/否` |
| `ASSEMBLY: 结束` | 每段一次 | `主=… 换件=n 达成=是/否` |
| `ASSEMBLY: 忽略降级` | 每段一次（组合根落，`markArrivalDegradationIgnored()` 去重） | `原因=抵达表演已开始` |
| `ASSEMBLY: 低于入场级别` | 每段一次 | `主=… 入场=… 实画=…`（P2 缺陷诊断：抵达门说就位、屏幕没兑现） |

`ASSEMBLY` 与 `PACE` / `LOAD-*` 同级，**不进 `flow-check.ps1` 的 15 段判据**：
窗口是渲染时序，不是流程阶段，混进 `FLOW` 会让"缺段"的含义变糊。

### 16.10 单测（JVM，纯函数）

| 测试 | 断言 | 状态 |
| --- | --- | --- |
| `ArrivalAssemblyTest`（10 例，已落地） | ① 非 `ARRIVE` ⇒ `CLOSED`、`planTier = null`；② `ARRIVE` 第一帧开窗一次、**`planTier = null`（窗口不改写计划）**；③ 已画 = 目标 ⇒ 不发"换件"事件；④ 分类目标在窗口内下降 ⇒ 抑制、`planTier = 旧值`、只打一行；⑤ `剩余 = 2.5 s` 仍 `OPEN`、`剩余 = 2.05 s`（`dt = 0.05`）转 `FROZEN`；⑥ 冻结后即使目标升高也恒等于锁值；⑦ 目标建件失败 ⇒ 锁到 `drawn`、`allowBuild = false`、只打一行；⑧ 主目标变化 ⇒ 重开一次、旧锁释放；⑨ `ARRIVE → DONE` 恰好一行"结束"、换件计数正确；⑩ `FREEZE_SECONDS` 与 `LegPacingPlanner.ARRIVAL_ASSEMBLY_RESERVE_SECONDS` 同值 | ✅ |
| `LegPacingArrivalPriorityTest`（新增 1 例，已落地） | `mayDegradeArrivalTier`：`FLIGHT + flightCompressedToFloor` ⇒ `true`；`ARRIVE` ⇒ `false`；没压到地板 ⇒ `false` | ✅ |
| `RenderTierPumpTest`（新增 2 例，已落地） | 输入带 `arrivalSecondsLeft = 2.0` 且已报 `reportDrawn(主, PLATE)` ⇒ `tiers[主] = PLATE`（冻结锁已画）并落 `ASSEMBLY` 行；`arrivalSecondsLeft` 缺省 ⇒ 输出与改动前逐值相同、无 `ASSEMBLY` 行 | ✅ |

**上一版清单的 ⑩（"同一段重复进入 `ARRIVE` 不再开第二次窗"）改成了常量同值锁**：
窗口没有"航段 id"输入，靠 `legRun` 的 `ARRIVE` 只穿越一次 + 主目标变化至多一次重开来保证，
写不出一条不依赖会话内部的断言；旧 ⑩ 的意图由 ⑧ 与 `FREEZE_SECONDS` 同值锁覆盖。

### 16.11 没覆盖的 / 明确不做

1. **真·后台预建**：现在渲染侧是"计划说哪一档，就在那一帧同步建"，计划从抵达第一帧起就是分类结果，
   所以"换件"发生在第一帧、由渲染侧的懒建件兑现，**不是**"后台建好、只换顶点"。
   要后者需要 `PortholeSpace.preparedTierPlan`（建好但不挂显示），属性能问题：等真机实测出现 > 2 帧停顿时再做（§11 第 2 条）。
2. **T2 / T3 接管（`SHELL` / `WORLD`）不受本窗口管辖**：它们的判据是物理高度与角径（40 km / 60°），
   延迟接管会在 5 m 处还贴着纸板，比晚换件更糟。本窗口只锁 `PLATE`–`PROXY`。
3. **抵达表演后是否走 10 s 退出窗口**：与本设计正交，仍待负责人拍板（§15.5.1 的未决）。
4. **多窗 / 真机**：模拟器单窗。`drawnTierPlan` 已按"任一窗画出来"记账，预计不受窗数影响，但未验证。

### 16.12 验收（实现后按此跑）

**2026-11-26 落地结果**：JVM 已验证（全量 `:app:testDebugUnitTest` 4028 例 / 0 失败，
其中本设计新增 13 例）。**模拟器未验证**，原因与复现配方见本节末尾。

| 判据 | 期望读数 | 档位 |
| --- | --- | --- |
| 冷启到站（装载超时 ⇒ 降级） | `PACE-DEGRADE` 出现在 `FLIGHT`；`ASSEMBLY: 开 入场=贴片 目标=球面代理`；`ASSEMBLY: 换件` 的 `剩余 > 2 s`；`ASSEMBLY: 冻结 达成=是` | 未验证（模拟器） |
| 正常到站（装载就绪） | `ASSEMBLY: 开` 之后**没有** `ASSEMBLY: 换件`（开演前已画层级就是目标）、`冻结 达成=是` | 未验证（模拟器） |
| 人为让代理建件失败 | `ASSEMBLY: 换件失败` 1 行、`冻结 保持=贴片 达成=否`；同一 `LOAD-STAGE` 失败行只有 1 行（无每帧重试） | 未验证（模拟器） |
| 表演内不降档 | 日志里没有 `TIER-SWITCH: 主目标 …→更低` | 未验证（模拟器） |
| `render tiers off` | `ASSEMBLY` **0 行**、计划空表、旧阈值接管 | JVM 已验证（既有 `关闭模式输出空表` 通过）；模拟器未验证 |
| 帧率 | 同机位不低于改动前 ±3 fps（模拟器抖动范围内） | 未验证 |
| 真机 / 多窗 | 未做 | 未验证 |

**为什么模拟器那四行没跑**（2026-11-26 实测记录）：窗口只在 `LegRun.phase == ARRIVE` 时打开，
而这次会话能低成本到达的两条入口都不产生 `LegRun`：

- `arrival <半角>` 调试指令只把船摆到 `SUPERCRUISE`（不是跃迁档），`advanceApproach` 直接返回，
  `ASSEMBLY` 0 行（`PACE` 也为 0）；
- `route start LAND|…` 是**同系**航线，不经过 `LegPacing`；
- 唯一真跃迁入口 `warp lock Sol` 距离 **330 kly**；`tier jump_sector` 后速度 5.5e14 km/s
  仍需 ≈1.5 h 才到站，本次不可能等到表演。

下次验证的最小配方：从**距当前系 ≤ 1 ly** 的星图目标起跳（或临时把某个星图目标距离改小），
在 `ARRIVE` 那 5–10 s 内抓 `ASSEMBLY:` 行；判据同上表。**不要**用 `installDebugLand` 一类摆位冒充本项验收。

