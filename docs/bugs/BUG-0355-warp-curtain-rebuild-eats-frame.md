# BUG-0355：跃迁疾驰档每帧重建红移水幕，单次 168–171 ms，帧率跌到 4.8–6.3 fps

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-10 |
| 最后更新 | 2026-12-10（模拟器真实 TRANSIT 复测：帧体均 201.0 → 16.7 ms，27.2 fps）；同日**真机复测**：`redshiftCurtainBuild` 出现时 2.458 ms（p95 5.299 / max 7.483）✅ 但单次上载 8.4–10.1 ms ❌ |
| 状态 | **已修（A+B+C1）· 模拟器已验证 · 真机几何项已验证**；上载项真机**原理性超 8 ms**，残留项见 §9 |
| 复现次数 | 3（2026-12-10 模拟器：① 星系群 / 星系团档途中 1.0–1.2 fps；② 冷启动后 `星系团 PGC 10009` 真实跃迁，`JUMP_SECTOR 10.3 fps → JUMP_SUPERCLUSTER 4.8 fps`；③ 修复后复测时发现**两片交替方向写反**导致后片永不刷新 + 闸门被每帧强制放行） |
| 影响模块 | `warp`（`WarpRedshiftCurtain.buildHalf` / `RelativisticDoppler` / `DopplerColorTable`）· 组合根（`advanceRedshiftCurtain` 的节流）· `frame`（`FrameBudgetGate`） |
| 回归锁 | `DopplerColorTableTest`（表 ⇄ 现场积分逐点对拍，窄带外 ≤ 2 级 / 拐点窄带 ≤ 5 级 / `D = 1` 逐位相同 / 跨近黑阈值不插值）+ `FrameBudgetGateTest`（首帧放行、`3×` 成本退避、非法输入忽略、"171 ms × 10 帧最多执行 4 次"）+ `WarpRedshiftCurtainTest` 的三条 `交替游标按前片后片严格轮流` / `后片没建过才强制补齐` / `退场复位后重新从前片开始`（2026-12-10 复测回归）；设备判据 = 真实跃迁途中 `perf report raw` 的 `redshiftCurtainBuild` 出现时 p95 ≤ 8 ms，且 `res status` 帧体均 ≤ 33 ms |
| 相关文档 | 设计 [`warp-vision-filter.md`](../design/warp-vision-filter.md) §3.1（红移遮罩：0.1 s 节流、亮度烘在顶点色里）；性能报告 [`2026-12-10-emulator-complex-route-frame-drops.md`](../perf/2026-12-10-emulator-complex-route-frame-drops.md) §2.4；优化调研 [`2026-12-10-warp-curtain-rebuild-optimization.md`](../perf/2026-12-10-warp-curtain-rebuild-optimization.md) |

## 1. 现象（关键词优先）

| 关键词 | 说明 |
| --- | --- |
| 跃迁时卡顿 | 用户原话（2026-12-10 前已多次提到） |
| `redshiftCurtainBuild` 168–171 ms | `perf report raw` 的「出现时」均值（每次重建的真实耗时） |
| `redshiftCurtainBuild p95=291.347 最大=439.371` | 单次重建峰值 |
| `warpShear=105.190ms 出现= 488/ 488帧` | 父切片每帧都出现，其中 268/488 帧带重建 |
| `档位=JUMP_SUPERCLUSTER … 4.8fps 帧体均=201.0ms 最大=407.1` | `res status` |
| `AndroidUI=85.7%` | 热线程：全部落在主线程 |

**可观察的行为**（2026-12-10 冷启动后真实跃迁，`emulator-5554`）：

| 采样点 | 档位 | 帧率 | 帧体均 | `redshiftCurtainBuild` 出现时 |
| --- | --- | --- | --- | --- |
| 起步 15 s | `JUMP_SECTOR` | 10.3 fps | 61.8 ms | —（尚未采样到该切片） |
| +20 s | `JUMP_SUPERCLUSTER` | 6.3 fps | 144.8 ms | 均 168.1 ms（p95 286.2 / max 439.4），174/394 帧 |
| +32 s | `JUMP_SUPERCLUSTER` | **4.8 fps** | 201.0 ms | 均 **171.0 ms**（p95 291.3 / max 439.4），268/488 帧 |

**不成立的行为**（排除误解）：

- **不是**"跃迁档本身重"：同一个档位用 `tier lock jump_cluster` 摆出来（不进 TRANSIT）时，
  `warpShear` 只有 **1.05–1.26 ms/帧**、`redshiftCurtainBuild` **一次都不出现**、帧率 27.9 fps。
  遮罩的生效判据是 `WarpRedshiftCurtain.isActive = inTransit && phase != PERFORMANCE && tier.isJump`
  —— 不真实的 TRANSIT 就没有红移水幕，也就没有这笔开销。
- **不是** GPU / 光栅瓶颈：`res status` 报 `GPU 占用=不可用（无厂商计数节点）`，
  同时 `AndroidUI=85.7%`、帧体 201 ms 与 `redshiftCurtainBuild` 171 ms 同量级 ⇒ 是主线程 CPU。
- **不是**帧率统计误差：`perf` 的「出现时」= 累计 ÷ 它出现过的帧数，与 `FRAME:` 明细的
  `…ms@ST/redshiftCurtainBuild` 一致。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器 `emulator-5554`（debug 包，`perf on`） |
| 前置 | **必须是真实跃迁**：`warp lock <星图目标>` + `lever 1` → 充能 → `IDLE/APPROACH` 的 TRANSIT |
| 步骤 | 1. `virtual off`；2. `warp lock chart:group/10009`；3. `lever 1`；4. 等 15–30 s；5. `perf report raw` |
| 触发概率 | 必现（每次真实跃迁） |
| **反例（别用这个做法量）** | `tier lock jump_cluster` 只改档位、不进 TRANSIT ⇒ 淡入=0.00、无重建、读数漂亮但**量不到这个问题** |

## 3. 根因

**一句话**：遮罩的"逐顶点色"是把 81 波段的光谱积分放在每次几何重建里重算，
而一次重建要算 `440 × 2 = 880` 个顶点。

```kotlin
// warp/WarpRedshiftCurtain.kt —— buildHalf 的内层循环（每顶点一次）
val rgb = RelativisticDoppler.directionChromatic(tuning.beta, direction.z)
colors += scalePacked(rgb, brightness)
```

`directionChromatic → chromaticRgb → observedLinear` 每次做：

1. `SPECTRUM_SAMPLES = 81` 次 `logPlanck(λ, T·D)` 求最大值（每次含 `exp`）；
2. 再 81 次 `logPlanck` + `exp` + `reflectanceAt`（3 个高斯）+ 3 条 CIE 1931 多项式近似；
3. 每次调用都新分配两个 `FloatArray`/`FloatArray?` 返回。

⇒ 单次重建 ≈ `880 × 162 ≈ 14.3 万` 次 `exp` 级运算 + 1760 次数组分配。

而节流是**按墙上时间**的 `REBUILD_INTERVAL_SECONDS = 0.1 s`：

```kotlin
shearCurtainSinceRebuild += deltaSeconds
val due = !shearCurtainBuilt ||
    shearCurtainSinceRebuild >= WarpRedshiftCurtain.REBUILD_INTERVAL_SECONDS
```

一旦单次重建 > 100 ms，`sinceRebuild` 每帧都被这一帧的 `deltaSeconds` 撑过阈值
⇒ **每一帧都重建** ⇒ 帧时间被锁死在"重建耗时"上（本例 170–200 ms / 帧）。
这是"越慢越要重建、越重建越慢"的自锁闭环，与 BUG-0349 的 T2 光栅抽帧失效**同一形态**。

设计对照（`warp-vision-filter.md` §3.1）：

> 组合根每帧只做两件事：写朝向（…）、按 `REBUILD_INTERVAL_SECONDS = 0.1 s` 节流重建几何
> （亮度烘在顶点色里，不重建就没有淡出）。

设计**只给了频率**，没给"单次重建最多允许多少毫秒"，也没说"逐顶点色可以在重建之外算"。
代码注释 `/** 网格重建间隔（秒）：波浪是缓慢变化的，10 Hz 足够，且远低于每帧预算。 */`
里的"远低于每帧预算"被实测推翻（170 ms ≫ 33 ms）。

判定：**B 类（设计未覆盖"单次重建预算"）+ 实现层面可优化**。

## 4. 修复方向（A+B+C1 已实施；调研与数字见 [性能报告 §4](../perf/2026-12-10-warp-curtain-rebuild-optimization.md)）

**关键结构事实**：`observedLinear` 的输入只有固定的 `NEUTRAL_SKY_RGB` 与 `D`，所以**色相是 `D` 的一维函数**
（`D` 由 `(β, cosθ)` 合成，但合成后不再区分二者）。因此"按 `(β, cosθ)` 二维缓存"可以退化成"按 `D` 一维查表"。

| # | 做法 | 优点 | 代价 |
| --- | --- | --- | --- |
| A | 逐顶点色改成 `D` 的 1 维浮点表（77–129 节点，`log D` 等分 + 线性插值；`D < 0.10416` 的兜底色不跨阈值插值） | 单次重建 171 ms → **3–5 ms**；精度 8-bit ≤ 1 级（色域夹紧窄带 ≤ 6 级）；公式与常量不变、可 JVM 锁 | 多一张表与一次预建（≈ 15 ms，放帧外协程） |
| B | 重建预算闸：`下次允许 = max(上次 + 0.1 s, 上次 + 上次耗时 × 3)`，超预算本帧跳过 | 永久消灭"节流阈值 < 单次耗时"的自锁形态（BUG-0349 同类，第二次复现 ⇒ 应做成通用工具） | 设计要补"单次重建预算"条文（`docs/changes/`） |
| C1 | 前蓝 / 后红拆成两个网格，交替重建 | 单次上传 17.2 → ≈ 9 ms，不改观感 | 多一个实体 / 材质 |
| C2 | `RINGS 10→7`、`SECTORS 40→28`（880 → 448 顶点） | 上传再减半 | **改观感**（可能看出折线），必须 A/B 截图后拍板 |
| D | 淡出改 `UnlitMaterial.setBaseColor` 乘子，淡出期 0 次重建 | 直接消掉 BUG-0105 形状的重建 | "基色乘在顶点色上"**未验证**，需一次 A/B |
| F | `β` / 相位变材质参数，逐顶点色搬顶点阶段（KB §4.0.8 / §4.0.9） | TRANSIT 稳态 **0 次重建**；换档期也只有参数在变 | 一次 Editor + `spatialbundle` 回合；该组合形态未验 |

**已排除**：

- **"搬到后台线程"不能单独解决**：`replaceWithMeshModel` 只能主线程（KB 06 §7.4.1 现场印证：
  6.7k 顶点 79–95 ms 里纯计算只占 20–30 ms）⇒ A 之后算已不是瓶颈，后台化收益接近 0。
- **调小 `SPECTRUM_SAMPLES`**：4× 降耗仍是一帧付不起的量级，且损失色相精度，收益为负。
- **只调 `REBUILD_INTERVAL_SECONDS`**：治标，单次仍 170 ms，只是把尖峰摊开。

建议顺序 **A + B + C1**（纯 CPU、不改观感、可 JVM 测）→ D（一次 A/B 后）→ F（终点）。
**但这属于设计决策**（新增"单次重建预算"条文 + 是否允许降顶点密度），按
[`research-before-decide.mdc`](../../.cursor/rules/research-before-decide.mdc) 需要开发人员拍板。

修好后必须成立的不变式：

> 真实 TRANSIT 途中，`redshiftCurtainBuild` 单次 ≤ 8 ms（90 fps 的 0.7 帧）、
> 且两次之间 ≥ `max(0.1 s, 3 × 上次实测耗时)`；
> 换档 2 s 过渡内的色相与目标档的纯函数值偏差 ≤ 2 级。

### 4.1 已实施（2026-12-10，开发人员拍板 A+B+C1）

| 项 | 落地位置 | 关键数字 |
| --- | --- | --- |
| A：1 维色表 | `warp/DopplerColorTable.kt`；`RelativisticDoppler.directionChromaticFast`；`WarpRedshiftCurtain` 内层循环改走它 | 513 节点（`log D` 等分）；建表 ≈ 30 ms（帧外 daemon 线程）；逐顶点 ≈ 4 次数组读 + 3 次 `pow` |
| B：预算闸 | `frame/FrameBudgetGate.kt`；组合根 `shearCurtainGate` | 最小间隔 0.1 s、单次预算 8 ms、`3 × 上次耗时` 退避 |
| C1：前后分片 | `PortholeSpace.showRedshiftCurtainHalf` / 两个实体 `WarpRedshiftCurtainFront` / `-Rear` | 单次上载 880 → 440 顶点（≈ 17.2 → ≈ 9 ms）；首帧前片、后片下一帧补齐（`forceDue`） |

**没做的（等下一次拍板）**：C2 降顶点密度（观感项，需 A/B）、D 淡出改材质乘子（需 A/B）、
F 顶点着色器（要一次 Editor + `spatialbundle` 回合）。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器（真实跃迁，冷启动后） | 现象成立：4.8 fps，单次重建 171.0 ms | `模拟器已验证` |
| 模拟器（`tier lock` 反例） | 遮罩不激活（淡入=0.00），1.05–1.26 ms/帧 | `模拟器已验证` |
| 根因 | 代码路径确认（`buildHalf` 逐顶点 81 波段积分） | `模拟器已验证`（读数与代码同源） |
| 修复（JVM） | `DopplerColorTableTest` + `FrameBudgetGateTest` + `WarpRedshiftCurtainTest`（新增交替三条）全绿 | `未验证`（单测，非设备） |
| 修复（设备，A+B+C1） | **现象消失**：同一 `JUMP_SUPERCLUSTER` 真实 TRANSIT，帧体均 201.0 → 14.5 ms、4.8 → 29.3 fps、`redshiftCurtainBuild` 171.0 → 2.34 ms（p95 7.19 ms ≤ 8 ms 预算）、`本段最长间隔` 66.7 ms ≤ 100 ms | `模拟器已验证` |
| 残留：单次上载 | `WARP-SHEAR` 日志实测 **9.1–35.6 ms**，仍超 8 ms 预算（`res` 采样 p95 11.7–13.2 / max 27.2）；`3 × 成本 < 0.1 s` 所以退避没触发，间隔稳定在 0.10–0.11 s | `模拟器已验证` |

### 5.1 修复前后同一场景对比（2026-12-10，`chart:group/10009` 真实 TRANSIT，`JUMP_SUPERCLUSTER`，`淡入=1.00`）

稳态段（进 `JUMP_SUPERCLUSTER` 后 `res reset` → 22 s → 读）：

| 指标 | 修前 | 修后（首测窗口） | 修后（稳态窗口） |
| --- | --- | --- | --- |
| 帧率（`res status`） | 4.8 fps | **27.2 fps** | **29.3 fps** |
| 帧体均 / 最大 | 201.0 / 407.1 ms | **16.7** / 65.1 ms | **14.5** / 38.0 ms |
| 帧间隔均 / p95 / 最大 | 208 / 340 / — ms | 36.7 / 50.0 / 66.7 ms | 34.1 / 50.0 / 50.0 ms |
| `本段最长间隔` | —（自锁） | 2416.7 ms（一次性，见 §9） | **66.7 ms** |
| `redshiftCurtainBuild` 出现时 / p95 / max | 171.0 / 291.3 / 439.4 ms | **2.34 / 7.19 / 9.26 ms** | —（未变，算法同一路） |
| `redshiftCurtainUpload` 出现时 / p95 / max | （并入重建） | 7.80 / 11.72 / 25.95 ms | 6.92 / 13.16 / 27.20 ms |
| 重建覆盖帧 | 268/488 = **55%**（自锁成 100% 的形态） | 424/1562 = 27% | 176/605 = **29%** |
| `warpShear` 均摊/帧 | 105.2 ms | **3.82 ms** | 3.61 ms |
| `AndroidUI` 热线程 | 85.7% | 38.3% | **36.6%** |
| CPU 单核 / 整机 | 143.4% / 35.8% | 69.9% / 17.5% | 63.4% / 15.9% |

**修复后剩下的前三名开销**（稳态窗口 `perf report raw`，均摊/帧）：
`starDustBake` 4.42 ms（100% 帧）+ `starDustSwap` 3.70 ms + `starDustUpload` 3.35 ms = **11.5 ms**，
占 14.5 ms 帧体的大头；水幕本身（`warpShear` 3.61 ms，其中上载均摊 2.01 ms）已不再是瓶颈。

**复测时发现并当场修掉的一次自身回归**（C1 的交替方向写反）：

- 现象：`redshiftCurtainUpload` 覆盖 **81%** 的帧（应约 27–50%），且后片从未刷新（几何停在首帧）。
- 根因：组合根写成 `rearSide = built && !frontLast`，`frontLast == true`（刚建完前片）时返回 `false`
  ⇒ 每帧都建前片 ⇒ `rearPending = !rearBuilt && !rearSide` 恒为真 ⇒ `forceDue()` 每帧放行。
- 修复：方向与"后片是否补齐"收进 `WarpRedshiftCurtain.HalfTurn`（领域纯状态机），组合根只剩调用；
  三条 JVM 用例锁住"前→后→前→后"与"后片建过就不再强制放行"。
- 教训：**"两片都建了"不等于"两片都在刷新"** —— 只读 `perf` 的覆盖帧数分不出是哪一片，
  必须先确认游标方向，再谈性能。

**未验证的部分**：真机（4 核模拟器上的 170 ms 不能直接换算真机）；`JUMP_OBSERVABLE` 顶档是否更慢。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest
```

日志判据（**必须真实跃迁**）：

1. `res status` 帧体均 ≤ 33 ms（稳定段），`res status` 的 `本段最长间隔` ≤ 100 ms；
2. `perf report raw` 的 `redshiftCurtainBuild` 出现时 p95 ≤ 8 ms、最大 ≤ 33 ms；
   若模拟器上单次上载原理性达不到 8 ms，记录实测值并写进本节，**不许改验收口径去凑**；
3. 反例自检：`shear curtain normal` 必须报 `疾驰档=是 淡入=1.00`（否则测的不是跃迁段）。

### 6.1 真机复测（2026-12-10，PICO Space Pro / `192.168.31.124:8020`，无线）

真实跃迁 `warp lock chart:group/10009` → `lever 1`，`perf report raw` 样本 2022 帧：

| 切片 | 均摊/帧 | 出现 | 出现时 | p95 | max |
| --- | --- | --- | --- | --- | --- |
| `redshiftCurtainBuild` | 0.265 ms | 218/2022 | **2.458 ms** | 5.299 | **7.483** |
| `redshiftCurtainUpload` | 0.719 ms | 218/2022 | **6.665 ms** | 8.615 | 19.474 |
| `redshiftCurtainOrient` | 0.032 ms | 1268/2022 | 0.051 | 0.084 | 0.168 |

| 判据 | 真机实测 | 结论 |
| --- | --- | --- |
| `redshiftCurtainBuild` 出现时 p95 ≤ 8 ms | 5.299 | ✅ 通过 |
| `redshiftCurtainBuild` 出现时 max ≤ 33 ms | 7.483 | ✅ 通过 |
| 单次重建（几何 + 顶点色 + 上载）≤ 8 ms | 2.458 + 6.665 ≈ **9.1 ms**；自报 8.4–10.1 | ❌ **不通过** |

**上载项的原理性缺口（按本节第 2 条，只记录、不改口径）**：真机上 `replaceWithMeshModel`
每 0.1 s 稳定超预算，日志形态：

```
WARP-SHEAR: 遮罩单次上载 8.4 ms 超预算 8.0 ms（片=前），间隔放到 0.10 s
WARP-SHEAR: 遮罩单次上载 9.3 ms 超预算 8.0 ms（片=后），间隔放到 0.10 s
```

440 顶点单次 8.4–10.1 ms ⇒ 折合 **19–23 ms / 1000 顶点**（含固定开销），
高于星尘的 12–15 ms/1000 顶点 ⇒ 说明在 440 顶点这个量级上**平台固定开销占主导**，
不是顶点线性项。C1 拆片本身是有效的（模拟器 17.2 → 真机 8.4–10.1），
但 8 ms 条文按 90 fps 的 0.7 帧定，**真机固定开销本身就在这个量级**。

⇒ 想真正满足 8 ms，只剩 C2（降顶点，观感项，需 A/B）或 F（顶点着色器，零重建）。
完整真机账单见 [`2026-12-10-real-device-warp-frame-budget.md`](../perf/2026-12-10-real-device-warp-frame-budget.md) §3。

## 7. 踩坑教训

1. **"档位对了"不等于"现象出现了"**：遮罩要 `inTransit` 才生效，`tier lock` 摆出来的档位
   量不到这笔开销。以后量跃迁相关性能，第一条读数必须是 `shear curtain normal` 的 `淡入=`。
2. **节流阈值与单次耗时同量级时，节流失效**：0.1 s 的节流遇上 0.17 s 的单次工作，
   等价于"每帧都做"。凡是"按时间节流的重活"，都要同时写"单次耗时上限"。
3. **逐顶点色不该在重建里算**：几何（位置）随相位变，颜色只随 β 与方向变；
   两者同频重算是把慢变量放进快循环。
4. **"两片交替"必须能说出方向**：复测时把方向写反（`built && !frontLast`），后片永不刷新，
   连带"后片未建则强制放行"每帧为真 —— 表面上重建仍在跑、`perf` 也仍有样本，**只有覆盖帧数露馅**
   （81% vs 27%）。交替类逻辑一律做成领域纯状态机 + JVM 用例，不要用两个布尔在组合根里推。
5. **上载成本才是当前天花板**：`redshiftCurtainBuild` 已到 2.3 ms，但 `replaceWithMeshModel`
   单次仍 9–36 ms（模拟器），与顶点数不成正比（440 顶点 ≈ 5 ms 计算 + 固定开销）。
   想再往下降只有两条：降顶点密度（C2，观感 A/B）或搬顶点着色器（F，零重建）。

**如果只能留一句**：跃迁卡顿先读 `shear curtain normal` 的 `淡入=`，=1.00 才继续查
`redshiftCurtainBuild`；重建快了之后，下一个瓶颈是 `replaceWithMeshModel` 的固定上载开销。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-10 | 模拟器 `emulator-5554` | 四航点航线后接入星系群 / 星系团跃迁（真实 TRANSIT） | —（首次） | 1.0–1.2 fps，单次重建 1.20–1.62 s |
| 2 | 2026-12-10 | 模拟器 `emulator-5554`（冷启动） | `warp lock chart:group/10009` + `lever 1`，`JUMP_SECTOR → JUMP_SUPERCLUSTER` | 第 1 次只记了结论、没记"必须是真实 TRANSIT"，复测时用 `tier lock` 一度读到正常 | 4.8–10.3 fps，单次重建 168–171 ms；同时确认 `tier lock` 下遮罩不激活 |
| 3 | 2026-12-10 | 模拟器 `emulator-5554`（A+B+C1 装机后） | 同一星系团跃迁复测 | 无 JVM 锁覆盖"交替方向"，组合根两个布尔写反，单测与 JVM 全绿仍出错 | 重建覆盖 81% 帧（应 27%）、后片停首帧；修复后 29.3 fps / 帧体均 14.5 ms |

## 9. 未决 / 边界

- **拐点窄带 5 级**：`D ≈ 0.936` 那一段（蓝通道刚脱离色相夸张夹紧区）表路径比现场积分最多差 5 级；
  它在画面上是一条亚度级环带、且水幕本身是渐变加法层 ⇒ 不作为缺陷。要彻底消掉只能再加密节点
  （257 → 5 级已是 129 的 1/4.6），收益递减，暂不做。
- 淡出期（0.45 s）仍在重建（BUG-0105 的形态），只是现在每次 ≈ 5 ms 级；要彻底免掉需走 D（材质乘子）。
- 顶档 `JUMP_OBSERVABLE`（β = 0.9999，后向 `D = 0.0071`）已被表覆盖到（`minimumCoveredDoppler` 由
  `BETA_TOP_WARP` 算出，`BETA_TOP_WARP` 改了表会跟着走）。
- 设备上单次上载能否稳在 8 ms：**实测不达**（模拟器 9.1–35.6 ms，p95 13.2），且与顶点数不成正比
  ⇒ 这笔开销主要是 `replaceWithMeshModel` 的固定成本。要么接受（当前均摊 2.0 ms/帧，帧体已 14.5 ms），
  要么走 C2 降顶点密度（观感 A/B）或 F 顶点着色器（零重建）；真机 `未验证`。
- **一次性 2.4 s 长帧**：首测窗口 `本段最长间隔=2416.7 ms`，此后两次采样窗口都没有复现
  （最长 66.7 ms）。怀疑落在"充能 → 对齐 → TRANSIT"的切景那几帧（`starDust` 换底 / 撤天球），
  **未定位**，下次复测第一件事是分段打 `res reset` 夹住它。
- **下一个瓶颈已经不是水幕**：稳态 `perf report raw` 里 `starDustBake + Swap + Upload = 11.5 ms/帧`
  （占帧体 79%），而 `warpShear` 只有 3.6 ms。水幕优化到此收工，星空尘三切片另开一条。

## 10. 2026-12-25 复查与后续修复

旧版本已经能写固定拓扑的颜色流。12 月 24 日出现的双片上传约 500 ms 在本轮对照中未稳定复现。相同路线上仍有引擎调用等待，D 的单次颜色写入为 63.959 ms，线程睡眠 63.804 ms。

- 双缓冲只在两侧都能用流式网格且淡入完成时交接。提前准备空闲网格，同一相位写两侧，交接独立记录。观察迟到次数时也要看总交接次数。N 只交接 18 次，连续两次迟到就关闭整段异步更新。已改为只补一次最新相位，硬错误才停用。
- 同手柄模式 Z 到 J，场景线程颜色流更新从 590 次降至 12 次。J 后台单次仍可达 62.008 ms，272 次成对换绑峰值 0.297 ms。首次装载和过渡期仍会同步写入。
- 离场模型的点云生成后仍有一次主线程整件上传。保留单层星点和原盘面，改为后台准备纹理与网格。同两次疾驰的离场主线程峰值从 341.797 降到 65.152 ms。模型就绪从 518 到 609 ms，仍需跟踪接管时间。
- [分项复测](../testing/curtain-1225/report.md)包含输入模式、原始时段与回退条件。只对模拟器证据负责，不能据此关闭真机长尾。
