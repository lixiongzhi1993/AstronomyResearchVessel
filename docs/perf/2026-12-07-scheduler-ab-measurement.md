# 性能报告 2026-12-07（二轮）：自适应调度器的实测收益与剩余可调度空间

- 环境：PICO 模拟器（Pico AVD / Android 16 / 4 逻辑核 / 60 Hz），debug 包，`emulator-5554`
- 场景：火星，`land 166 3`（离面 166 m，T2 带在画）与 `planet 3 3`（半角 3°，远带）
- 档位：**全部 `模拟器已验证`**。GPU 只能取宿主计数器（KB C48），**不当性能预算**；真机数字 `未验证`
- 上游：[`2026-12-07-frame-budget-and-ablation.md`](2026-12-07-frame-budget-and-ablation.md)（一轮：逐组件 / 顺序 / 消融）
- 设计：[`../design/frame-scheduling.md`](../design/frame-scheduling.md)（三层放行、四档压力、接线状态）
- 代码：`frame/`（`FramePressure.kt` / `FrameTask.kt` / `FrameScheduler.kt`）

> **一句话结论**：调度器本身是对的，但**它现在几乎没有可咬的东西**。
> 在模拟器上把 `perf degrade on/off` 对切，帧体差 **−1.0 ± 1.5 ms**（落在噪声里），
> 因为真正接了线的三个任务在当前机位合计 **< 1 ms**；而 20 ms 帧体里的
> `systemCruise`（12.5 ms）与 `cruiseSurfaceBand`（7.1 ms）**一个都不是 `FrameTask`**。
> 更大的问题是：进带那一帧帧体 **240 ms**，两条臂完全一样 —— 那 240 ms 全在
> `systemCruise → cruiseSurfaceBand → t2Raster` 这条**不可中断的同步链**里，调度器看不到它。

---

## 1. 方法（以及三个必须写下来的坑）

### 1.1 对照组

```
perf degrade off        # 全部闸门放行（含上下文闸）
perf degrade on         # 自适应
```

每条臂：

```
perf degrade <arm>  →  perf degrade reset  →  res reset  →  等 12 s  →  res / perf degrade / perf report
```

`perf degrade reset` 是这一轮新加的（`DebugCommand.ResetAdaptiveScheduling`）：只清压力统计，
不动开关。**没有它，上一条臂的 EMA 会带进下一条**（§1.3）。

### 1.2 三个坑

| 坑 | 表现 | 处理 |
| --- | --- | --- |
| **`perf degrade` 是"当前瞬间"，`res` 是"最近 240 帧"** | 两者报的帧体差 1–2 ms | 只比同一窗口的同类读数；`perf degrade` 只在判断**档位**时用 |
| **跨进程比较不可信** | 同机位两次启动，帧体 18.2 ms ↔ 25.6 ms（差 7 ms，远超 A/B 差值） | 只做**同一进程内相邻窗口**的对照；换进程等于换了一台机器 |
| **压力档会把倍数钉在最高一档** | 间隔 32–40 ms ⇒ 比 2.0–2.4 ⇒ 恒 `CRITICAL` ⇒ 抽帧倍数已吃满（3/4 倍） | 先看 `压力=…` 再解释"为什么没差"：到顶了就没有"更省"的下一档 |

### 1.3 为什么必须 `perf degrade reset`

压力计是 EMA（间隔 α=0.15 / 帧体 α=0.10，等效 6–7 帧）加 **0.4 s 降档停留**。
一条臂跑完立刻切另一条，旧臂的 `CRITICAL` 会在新臂里继续生效至少 6–24 帧；
12 s 的窗口里那是 2–10%，足以把差值抹平。**换场景（`land` / `planet` / 换系）同理。**

---

## 2. 实测（四组）

### 2.1 近地稳态（`land 166 3`，浏览器窗口在，12 s 窗口）

| 臂 | 间隔均 | 帧体均 | 帧率 | CPU 单核 / 整机 | 压力 / 降级 / 余量 |
| --- | --- | --- | --- | --- | --- |
| `off` | 31.7 ms | **19.5 ms** | 31.5 fps | 88.3% / 22.1% | CRITICAL / 0 / 2.0 ms |
| `on` | 30.8 ms | **18.2 ms** | 32.4 fps | 88.9% / 22.2% | CRITICAL / 2 / 8.8 ms |

### 2.2 同一机位重复四次（10 s 窗口，交替 off/on/off/on）

| 窗口 | 臂 | 帧体均 | 间隔均 | 帧率 |
| --- | --- | --- | --- | --- |
| 1 | off | 19.7 ms | 32.2 ms | 31.1 fps |
| 2 | on | 19.0 ms | 32.7 ms | 30.6 fps |
| 3 | off | 19.3 ms | 32.6 ms | 30.6 fps |
| 4 | on | 19.5 ms | 32.7 ms | 30.7 fps |

**→ 均值差 −0.25 ms，逐对差 −0.7 / +0.2 ms。落在噪声（±0.5–1.5 ms）里。**

### 2.3 新进程稳态（无浏览器窗口，`land 166 3`，12 s 窗口）

| 臂 | 间隔均 | 帧体均 | 帧率 | CPU 单核 / 整机 |
| --- | --- | --- | --- | --- |
| `off` | 37.4 ms | 25.6 ms | 26.8 fps | 94.4% / 23.6% |
| `on` | 34.9 ms | 23.3 ms | 28.6 fps | 86.7% / 21.7% |
| `off` | 35.3 ms | 23.9 ms | 28.3 fps | 104.5% / 26.1% |
| `on` | 36.8 ms | 24.1 ms | 27.2 fps | 104.0% / 26.0% |

**→ 逐对差 −2.3 / +0.2 ms。方向不一致，不能算收益。**

### 2.4 远带（`planet 3 3`，12 s 窗口）

| 臂 | 间隔均 | 帧体均 | 帧率 | CPU 单核 / 整机 |
| --- | --- | --- | --- | --- |
| `off` | 30.1 ms | 16.8 ms | 33.3 fps | 73.1% / 18.3% |
| `on` | 30.8 ms | 16.4 ms | 32.4 fps | 74.6% / 18.6% |

**→ 差 −0.4 ms（= 噪声）。远带本来就没有望远镜 / 星图在画面里，抽帧抽的是"本来也不贵的东西"。**

### 2.5 进带转场（`planet 3 3` → `land 166 3`，跳后 5 s 窗口）

| 臂 | 间隔均 | p95 | 帧体均 | 帧体最大 | 帧率 | CPU 单核 / 整机 |
| --- | --- | --- | --- | --- | --- | --- |
| `off` | 283.3 ms | 933.3 | **240.3 ms** | 478.1 | 3.5 fps | 115.2% / 28.8% |
| `on` | 254.4 ms | 683.3 | **237.1 ms** | 517.0 | 3.9 fps | 151.6% / 37.9% |

**→ 两条臂都是灾难，差值无意义。** 调度器在这里既没帮上也没帮倒忙 —— 它**没有看见**这段活：

`perf report raw`（29 帧窗口，`on` 臂）：

| 切片 | 均摊/帧 | 出现 | 出现时均 | p95 | 最大 |
| --- | --- | --- | --- | --- | --- |
| `systemCruise` | **205.3 ms** | 29/29 | 205.3 | 693.9 | 874.3 |
| `cruiseSurfaceBand` | **189.7 ms** | 29/29 | 189.7 | 690.3 | 710.6 |
| `t2Raster` | **114.6 ms** | 20/29 | 166.2 | 552.5 | 576.1 |
| `cruiseOrbitRings` | 4.2 ms | 29/29 | 4.2 | — | 121.1 |
| `cruiseOrbitUpload` | 1.2 ms | 1/29 | 34.9 | — | 34.9 |
| `cruiseOrbitSwap` | 1.0 ms | 1/29 | 29.0 | — | 29.0 |

（嵌套：`t2Raster` ⊂ `cruiseSurfaceBand` ⊂ `systemCruise`，所以三者不能相加；表格只说明**谁在链上**。）
同窗口 `RES`：CPU 单核 **283.9%**（= 4 核的 71%），`ST-T0-EarthDisc` 36.7% —— 转场时**多核确实被用满了**，
不是"没用多核"，是"主线程在等一条不可中断的活"。

---

## 3. 为什么收益接近 0（三条结构性原因）

### 3.1 接了线的只有 3 个任务，合计 < 1 ms

`FrameScheduler.admit` 的**全部**调用点只有两处（`TelescopeAssemblyRig` 的 `TELESCOPE_SAMPLE` /
`TELESCOPE_PANEL`）加一处（`AdaptiveFrameHost.starMapRefreshDue` 的 `STAR_MAP_REFRESH`）。
近地稳态的切片（`on` 臂，919 帧）：

| 切片 | 均摊/帧 | 归调度器管？ |
| --- | --- | --- |
| `systemCruise` | 12.46 ms | ❌ 不是 `FrameTask` |
| `cruiseSurfaceBand` | 7.14 ms | ❌（名义上有 `TERRAIN_BAND`，**未接线**） |
| `cruiseProximity` | 2.46 ms | ❌ |
| `cruiseSkyUpdate` | 1.69 ms | ❌ |
| `telescopeView` | 1.68 ms | ❌（`teleSample` 管的是取样，不是这块渲染） |
| `skyProxy` | 1.46 ms | ❌（`SKY_PROXY` 预留） |
| `warpShear` | 0.86 ms | ❌ |
| `updateHud` | 0.85 ms | ❌（`HUD_READOUT` 预留） |
| `starMap` | 0.33 ms | ✅ 唯一真的在抽的 |
| `updateNavSphere` | 0.30 ms | ❌ |

抽帧 `starMap` 到 1/4 只省 0.25 ms；`teleSample` / `telePanel` 是**亚毫秒**级的子段。
**这就是 −1 ms 的全部来源。** 与实测差（−1.0 ± 1.5 ms）完全一致 —— 不是测不出来，是本来就没有。

> 附带一个读数可信度的提醒：上表均摊和 30.4 ms > 帧体 18.2 ms（嵌套重复计数），
> 且远带臂出现过 `systemCruise 均摊 9.66 / p95 4.18`（**均摊大于 p95 不可能**）。
> 这两个数只能用来看**相对排名**，不能当绝对值，也不能相加。见 §5.6。

### 3.2 模拟器没有眼位 ⇒ 望远镜的可见性闸永远 ACTIVE

`TelescopeAssemblyRig.update` 的第一段就是可见性闸：`!allowsCapture && gripFree` 直接早退，
把 `ST/telescopeView` 的 1.2–1.9 ms 整段省掉。但 `TelescopeVisibility` 的规则是
**"距离未知一律按 ACTIVE"**（取证优先，不许因为拿不到眼位就隐藏画面）。
模拟器不给眼位 ⇒ **这段永远跑满**。真机上玩家不在目镜前时它会自动省掉 —— 但那**不是调度器的功劳**，
所以"模拟器上调度器收益低"里有一块是**测不出来的**。

### 3.3 压力恒为 CRITICAL，已经到顶

近地：`间隔 30.8–40.9 ms / 预算 16.7 ms = 1.8–2.4×`。阈值是 1.10 / 1.35 / 1.70，
所以 **`raw = CRITICAL` 每一帧都成立**（`原始=CRITICAL`）。间隔里 **11–13 ms 是 present / 合成**，
不归我们管（一轮报告已量过：帧体 9.6 ms 而间隔 25.1 ms）。

后果有两个，都在 §4。

---

## 4. 调度器真正在起作用的地方（以及一处**负**收益风险）

### 4.1 `overBudget` → `RenderTierPump`：唯一确实生效的降级动作

`degrade=2` 在模拟器上恒开，但 2 / 3 级的动作**未接线**（`docs/design/frame-scheduling.md` §5）。
真正改画面的只有 1 级那一路：`overBudget` → `RenderTierPump.budgetCeiling` → 天体七档封顶。
这条在 CPU 上几乎不体现（省的是片元），模拟器**量不到** GPU 独占口径 ⇒ `未验证`。

### 4.2 ⚠️ 重活永不开工（这一条比收益更值得先修）

近地稳态读数：`余量=8.8 ms`、`重活=等待`。原因在 `FrameScheduler.beginFrame`：

```text
healthy = level < TIGHT && bodyMs <= budgetMs
heavyAllowed = healthyFrames >= 3 && backdropFullFidelity
```

`level` 由**间隔**判。任何一台设备只要稳定跑不到 35 fps（间隔 > 28.4 ms），`level` 就恒为 TIGHT/CRITICAL
⇒ `healthyFrames` 恒 0 ⇒ **地形补块 / 天空层补建 / 星图建件 / 星尘重烘永远排队**。
模拟器（30 Hz present）是必现的；真机若在 40–45 fps 抖动，也会周期性触发。

而 `余量` 那 8.8 ms 是**帧体口径**攒出来的（`budget − body`），说明"我们其实还有时间"。
**用间隔判"能不能开重活"等于用平台的 present 惩罚我们自己。**

### 4.3 转场：调度器完全缺席

§2.5 的 240 ms 全在 `systemCruise → cruiseSurfaceBand → t2Raster` 这条同步链上。
四个 `HEAVY` 任务（`TERRAIN_BAND` / `SKY_LAYER_REPAIR` / `STAR_DUST_BAKE` / `STAR_MAP_BUILD`）
在 `admitHeavy` 上**一个都没接**，而且它们现行的"分帧节拍"是**建块粒度**的：
一块 0.2–3.6 ms，但一次进带要连续建几十块 + 一次 114 ms 的 `t2Raster`。
**"分帧"没有把单帧上限压住**，因为闸门只管"下一块开不开"，不管"这一块本身多大"。

---

## 5. 剩余可调度空间（按 ROI 排序）

下面每条都写：数据依据 / 做法 / 风险 / 验收判据。**P6 → P1 → P2 → P3 → P4 的序号就是建议顺序。**

### 5.1 P1 可见性闸：不看就不做，而不是少做几次

**数据**：`skyProxy 1.46` + `telescopeView 1.68` + `updateHud 0.85` + `starMap 0.33` = **4.3 ms 切片和**
（折算成帧体约 2.5–3 ms）。这些玩家**大部分时间根本没在看**：
望远镜在墙上、沙盘在桌上、HUD 四屏可能全收着。

**做法**：

1. `FrameContext` 加三个字段：`telescopeInView` / `starMapInView` / `hudScreensExpanded`。
   它们由**各装置自己**报（`TelescopeVisibility` 已有判据；星图有壳半径与沙盘可见性；HUD 有展开态）。
2. `contextAllows` 对这三条返回 `false` ⇒ **整段不做**（不是抽帧）。抽帧只能省 1/2–1/4，
   可见性闸省 100%。
3. 前提：`updatePlanetSphereProxies` 先拆"摆位置（每帧、返回账本）/ 建网格（`admitHeavy`）" ——
   这是 §3.1 里 `SKY_PROXY` 预留的同一个拆法，`degradeStep` 的注释已经写好。
4. HUD 按屏拆：握持 / 指向**不动**（`pointer-cursor.mdc`），只闸"读数文本与图标重建"。

**风险**：判错"看不见"= 该在的不在（原则 2 硬受伤）。所以每条的可见性判据必须**偏保守**
（拿不准按"看得见"），并且要用截图 A/B 验一次"转头看向它时第一帧就有内容"。

**验收**：`land 166`，头朝窗外（`gazeWindowCount>0`）但背对望远镜 / 沙盘，
`perf report` 里 `telescopeView` / `skyProxy` / `starMap` 应降到 ≈0，帧体 **−2.5 ms 以上**；
转头看它们，第一帧恢复。

### 5.2 P2 重活接线 + 把"能不能开重活"改成判帧体

**数据**：`starDustBake` 近地 **1.7–2.4 ms/帧**、p95 **18.8 ms**、最大 23.2 ms，**完全没过闸**；
转场时 `cruiseOrbitUpload` 34.9 ms / `cruiseOrbitSwap` 29.0 ms 也是"一次做完"。
同时 `余量` 有 0–8.8 ms 空转（§4.2）。

**做法**：

1. 四个 `HEAVY` 任务在"开新工"处接 `admitHeavy`，"续做"处不看闸（`FrameTask` 文件头已写明这条拆法）。
2. **重活放行改判帧体**，间隔只用来选降级级数：
   `canStart = spareBudget > 该活单价估算 && 最近 N 帧 body ≤ budget && 间隔不是持续恶化`。
   理由写在 §4.2：间隔里的 present 不是我们的债。
3. `consumeSpare()` 现在**没有任何调用点**（`spareBudgetMs` 只涨不跌）。接线后必须按实测 ms 记账，
   否则桶永远是满的，"错峰"退化成"随时开工"。
4. 延后不得超过界限：星尘脏窗是**累积**的（不是丢帧），地形块、星图建件同理 ——
   否则"省 CPU"会变成"永远不补"。

**风险**：把 `admitHeavy` 接在"续做"上会造成半成品（`FrameTask` 注释里的"错画一张纸板"）。
**验收**：人为制造 40 fps（`render tier force c` 或加一个睡帧探针），确认重活在 5 s 内**至少开了 3 次**
（现在是一次都不开）。

### 5.3 P3 切分不可中断的重活（**绝对值最大的一条**）

**数据**：进带一帧 **240 ms**（p95 690–874 ms），链路
`systemCruise(205) → cruiseSurfaceBand(190) → t2Raster(114，p95 552)`。
玩家看到的是 0.7–0.9 s 的整帧冻结，两条臂一样。

**做法**（三步，可分开验收）：

1. **`t2Raster` 下沉**：`ST-T2-Upload` 线程已存在，说明"上传"已经能离开主线程；
   现在是**光栅化**在主线程。把它挪到 `ST-Schedule` 工作线程，产出**双缓冲**图集，
   主线程只做"接一份已完成的图集 + 一次上传"。
2. **按行带切片**：若必须留在主线程，按 4 ms/帧切片（图集行带），用旧图集占位到新图集完成
   （`skyProxy` / impostor 已经是这个模式）。**不改观感判据**：旧图集在这段时间里画的是同一片地表，
   只是精细度逐步提升 —— 这正是原则 2 要求的"连续"而不是"硬切"。
3. **轨道环重建**（`cruiseOrbitRings` max 121 ms、upload 34.9、swap 29）同样做成双缓冲 + 异步建。

**风险**：跨线程碰 ECS 会引出所有权问题（`modular-decoupling.mdc` §三）。
所以第 1 步的限制是：**工作线程只产出纯数据（图集字节 / 顶点数组），不碰世界**。

**验收**：进带全程 **帧体 ≤ 20 ms、无 > 50 ms 的帧**；地表图集在 **1 s 内**完成精细度提升；
同一 `(天体, 纬度, 经度)` 前后底色族一致（原则 2 的"同一片地表"）。

### 5.4 P4 `systemCruise` 的输入缓存与降频（最大单项）

**数据**：静船（`速度=0`、姿态不变）**8.4–12.5 ms/帧**，转场时 205 ms。
15 个天体的位置 + 窗外角位置 + 轨道环每帧全量重算。

**做法**（按风险从低到高）：

1. **纯记忆化**（零近似）：输入是 (船位、姿态、层级、时间)；把"每帧都一样的中间量"
   （行星中心、卫星中心、窗面映射矩阵）按输入量化值缓存。`SystemGeometryCache` 已经做了行星中心那一层，
   `systemCruise` 里还有同样的重复（一轮报告：它每帧被调 8–12 次）。
2. **按角速度分频**：角径变化 < 0.1 px/帧 的天体，位置按 4 Hz 更新 + **线性插值**。
   这是"连续的运动学"，不是跳变（`first-principles.mdc` §四已把这条口径写死）。
   保留"最大角径那个天体"全速 —— 玩家唯一看得出差别的就是它。
3. **不可见天体早退**：窗外背面 / 视野外 / 角径 < 0.1 px 的，只算位置不算映射。

**风险**：插值会让"贴着行星表面高速掠过"出现亚像素级滞后。用角径阈值把关（只有小到看不出的才降频）。
**验收**：静船帧体 **−3~6 ms**；`surface where` 与窗外天体角位置在 T0/T1/T2 三次读数一致（≤0.5 px）。

### 5.5 P5 压力模型拆成"两本账"

**数据**：近地稳态 `帧体 18.2–26.6 ms（1.1–1.6×预算）` 而 `间隔 30.8–40.9 ms（1.8–2.5×）`。
差值 11–13 ms 全在 present / 合成（一轮报告同口径）。当前**只用间隔**判档 ⇒ 恒 CRITICAL。

**做法**：

| 决策 | 该用哪个量 | 为什么 |
| --- | --- | --- |
| 降级级数（撤穹顶 / 封顶 / 抽帧） | **间隔** | 观感就是间隔；这类动作省的是 GPU / 片元，不是我们的 CPU |
| 能不能开重活 | **帧体 + 余量桶** | 重活吃的是我们的 CPU；用间隔判等于替平台背债（§4.2） |
| 迟滞 / 恢复 | 两者都要 | 一个恢复快、一个恢复慢，混用会抖 |

另外补一条：`floorMs`（帧预算的下限学习）**只会往下学**（更快的屏），永远不会学到"这台设备
的合成链就是 30 ms"。要不要学"慢下限"是个取舍：学了会把真卡顿误判成正常。
**建议不学**，而是按上表把"重活放行"从间隔里摘出来 —— 这比改预算更安全。

**验收**：在人为 30 fps 的模拟器上，重活仍按 §5.2 的判据开工；同时 `压力` 仍然如实报 CRITICAL（读数不改）。

### 5.6 P6 先把读数修到自洽（**其他所有调参的前提**）

| 问题 | 证据 | 影响 |
| --- | --- | --- |
| 均摊 / p95 互相矛盾 | 远带 `systemCruise 均摊 9.66 / p95 4.18` | 无法判断"贵在均值还是尖峰" |
| 切片和 ≠ 帧体 | 近地均摊和 30.4 ms，帧体 18.2 ms | 无法回答"这段占帧体几成" |
| 没有"被拦了几次" | `perf degrade` 只有间隔，没有 admit 命中率 | 无法判断"抽帧真的发生了吗" |

**做法**：`FrameScheduler` 给每个 `FrameTask` 记三个计数（放行 / 被压力拦 / 被上下文拦），
`perf degrade tasks` 打出来；切片统计改成**同一窗口**取均摊与 p95，并对嵌套段标注父子关系
（`t2Raster ⊂ cruiseSurfaceBand ⊂ systemCruise`）。

### 5.7 P7 换个场景就复位压力（便宜且必要）

进带 / 换系 / 抵达那一帧，EMA 里还是旧场景的数（§1.3）。现在靠人敲 `perf degrade reset`。
建议在 `publishContext` 检测"层级变化 / 天体变化"时调一次 `reset()`，
并在读数里打 `压力=(场景切换重置)`，避免被误读成"刚掉帧"。

### 5.8 P8 真机才有意义的两条（`未验证`）

| 方向 | 判据 | 为什么模拟器测不了 |
| --- | --- | --- |
| 热预算参与降级 | 连续 10 min 后机身温度 / 频率档 | 模拟器没有热节流 |
| 90 / 120 Hz 的预算学习 | `floorMs` 是否真的学到 11.1 ms | 模拟器只有 60 Hz |

---

## 6. 建议排期

| 序 | 项 | 预期（帧体，模拟器近地 20 ms 量级） | 代价 |
| --- | --- | --- | --- |
| 1 | P6 读数自洽 | — | 小（只加计数与标注） |
| 2 | P1 可见性闸 | **−2.5 ms**，零观感损失（不看的东西不做） | 中（拆代理球账本 / HUD 分屏） |
| 3 | P2 重活接线（含 P5 的放行判据） | −1.7 ms 均值，**砍掉 p95 18.8 ms 的尖峰** | 中（拆"开新工 / 续做"） |
| 4 | P3 切分重活 | **进带 240 ms → ≤20 ms/帧** | 大（跨线程纯数据） |
| 5 | P4 `systemCruise` 缓存 / 分频 | **−3~6 ms** | 中（记忆化 + 插值口径） |
| 6 | P7 场景复位 | 避免跨场景误判 | 很小 |

前 5 项都做完、且模拟器上仍受 present 限制时，帧体预期从 **20 ms → 11–13 ms**；
那时能不能上 60 fps 就取决于 present（我们控制不了），但**掉到 30 fps 的概率会显著下降**。

---

## 7. 未验证 / 缺口

| 缺口 | 影响 | 修法 |
| --- | --- | --- |
| 真机全部数字 | 阈值 1.10 / 1.35 / 1.70 在真机是否成立未知 | 真机跑 §2 的四组 |
| GPU 侧收益（天体封顶） | `overBudget` 的效果只可能在 GPU 上，模拟器无独占口径 | 真机取厂商计数器 |
| 望远镜可见性闸 | 模拟器无眼位 ⇒ 恒 ACTIVE | 真机验（不在目镜前应掉到 ≈0） |
| `land 166` 的两个进程差 7 ms | 跨进程不可比（§1.2） | 只做同进程相邻窗口 |
| 重活接线后的"延后是否丢活" | 未实现 | P2 落地时补"脏集累计"单测 |

---

## 8. 复现命令

```powershell
adb shell am start -n com.spacetraveler/com.spacetraveler.platform.LaunchActivity `
  --ez com.spacetraveler.extra.OPEN_STAGE true

.\tools\debug\send-command.ps1 "perf on"
.\tools\debug\send-command.ps1 "land 166 3"          # 近地带
.\tools\debug\send-command.ps1 "planet 3 3"          # 远带

# 一条臂（必须 reset，否则上一条臂的 EMA 会带过来）
.\tools\debug\send-command.ps1 "perf degrade off"
.\tools\debug\send-command.ps1 "perf degrade reset"
.\tools\debug\send-command.ps1 "res reset"
Start-Sleep -Seconds 12
.\tools\debug\send-command.ps1 "res"
.\tools\debug\send-command.ps1 "perf degrade"
.\tools\debug\send-command.ps1 "perf report raw 15"

# 转场（两组各跑一次，间隔 ≥10 s；跨进程不可比）
.\tools\debug\send-command.ps1 "land 166 3"
Start-Sleep -Milliseconds 300
.\tools\debug\send-command.ps1 "res reset"
Start-Sleep -Seconds 5
.\tools\debug\send-command.ps1 "res"
```
