# 修改报告：红移水幕改为「预算闸 + 1 维色表 + 前后分片」，并给重建定 8 ms 预算

- 日期：2026-12-10
- 触发：用户对"跃迁卡顿是不是 bug"提出质疑，要求先查设计再定方案（
  [`design-first-bugfix.mdc`](../../.cursor/rules/design-first-bugfix.mdc)）；实测见 [BUG-0355](../bugs/BUG-0355-warp-curtain-rebuild-eats-frame.md)
- 影响面：设计（`warp-vision-filter.md` §3.1）· 代码（`warp/`、`frame/`、`porthole/`、`tablet/`）
- 决策依据：开发人员 2026-12-10 三选一 —— **先 A+B+C1 并实测、单次预算 8 ms、降顶点密度等 A/B 截图后再定**

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计缺口补齐（B） | 只写"按 `REBUILD_INTERVAL_SECONDS = 0.1 s` 节流"，无单次耗时上限 | **单次重建 ≤ 8 ms**；两次之间 ≥ `max(0.1 s, 3 × 上次实测耗时)` | 实测单次 168–171 ms > 0.1 s ⇒ 节流失效、每帧重建、4.8 fps |
| 2 | 实现方式（A） | 每顶点做 81 波段两遍光谱积分（≈1300 次 `exp` 级/顶点） | 逐顶点查 `D` 的 1 维表；表存 `(r,g,b,相对亮度)`，`D < 0.10416` 不跨阈值插值 | 色相只是 `D` 的一维函数（同项目公式推导 + 外部同构做法） |
| 3 | 结构（C1） | 前后两片合并成一份网格，一次上载 880 顶点 | 前蓝 / 后红**各一个网格 + 各一个实体**，交替重建 | `replaceWithMeshModel` ≈ 11.5 ms/1000 顶点且只能主线程 |
| 4 | 未做（用户决定） | — | 顶点密度（`RINGS`/`SECTORS`）**本轮不动**，等 A/B 截图后再定 | 属观感项（第一性原理 P2 边界），需单独拍板 |

## 2. 每条变更的展开

### 2.1 单次重建预算 = 8 ms（设计缺口补齐）

- **原来的设计**：`warp-vision-filter.md` §3.1 原文"按 `REBUILD_INTERVAL_SECONDS = 0.1 s` 节流重建几何"，
  另在代码常量注释里写"10 Hz 足够，且远低于每帧预算"。
- **新的设计**：§3.1 增加硬条文 —— 单次重建（几何 + 顶点色 + 上载）≤ 8 ms；
  重建间隔 ≥ `max(0.1 s, 3 × 上次实测耗时)`。两条都由组合根的 `FrameBudgetGate` 执行，纯函数可单测。
- **为什么改**：节流是**频率**约束，单次耗时是**幅度**约束；只约束频率时，
  一旦单次耗时超过间隔，约束自动失效（实测 171 ms vs 100 ms）。这是第二次出现同形态
  （前一次是 BUG-0349 的 T2 抽帧），按 `bug-knowledge-base.mdc` 的"复现 > 2 次要结构性修复"
  提前做成通用工具而不是再写一遍 `if`。
- **影响**：`warp/WarpRedshiftCurtain.REBUILD_INTERVAL_SECONDS` 保留（作为最小间隔），
  新增 `REBUILD_BUDGET_SECONDS = 0.008`；`PortholeEditorHost.advanceRedshiftCurtain` 改走闸。
- **没覆盖的**：8 ms 在模拟器上可能达不到（上载 ≈ 9 ms/半片），本轮只**记录实测值**，
  不为了达标去降顶点密度（那要 A/B 截图，属观感项）。

### 2.2 逐顶点色改查 1 维表

- **原来的设计**：§3.1"每个顶点按自己的视线与船头夹角 θ 取多普勒因子 `D`，把来源光谱整体搬移
  `D` 倍后与 CIE 1931 配色函数积分"。设计只描述**结果**，没说每次重建都要重算。
- **新的设计**：同一公式的等价实现 —— 先算 `D`（公式不变），再查 `DopplerColorTable`。
  表按 `log D` 等分 **513** 节点，存 4 个 float（`r`、`g`、`b`、`相对亮度 y/y_ref`）；
  线性插值后走原归一化 + `CHROMA_DISPLAY_GAIN` + sRGB 编码。
  `D < 0.10416`（`NEAR_BLACK_LUMINANCE` 临界）沿用 `DEEPEST_RED_RGB`，**不跨阈值插值**。
- **为什么改**：`observedLinear(linear, D)` 的输入只有固定基色与 `D`，色相因此是 `D` 的一维函数
  （`D` 由 `β`、`cosθ` 合成，但合成后不可分）。8192 项二维表要 1.6 s 构建，1 维表只要 ~30 ms。
- **为什么是 513 而不是 129**：129 节点在"蓝通道脱离色相夸张夹紧区"的拐点（`D ≈ 0.936`）
  折角处有 23 级 8-bit 偏差（该段显示蓝是 `2.2·b_ratio − 1.2` 从 0 起步的斜坡，
  sRGB 近零处斜率 ≈ 12.9，会把插值误差放大十几级）。实测 129 / 257 / 513 → 23 / 14 / 5 级，
  取 513（建表 30 ms、表 8 KB，只多 5 ms）。
- **影响**：`RelativisticDoppler.observedLinear` 改为返回 4 个分量（多一个相对亮度），
  `shiftRgb` / `chromaticRgb` 行为不变；新增 `directionChromaticFast` 只给遮罩用；
  `directionChromatic` 保留为"参照实现"，测试用它与表对拍。
- **表在哪建**：`PortholeEditorHost.init` 起一个 daemon 线程调 `DopplerColorTable.warmUp()`，
  第一次跃迁帧用的是建好的表（懒加载仍保留给单测与调试）。
- **没覆盖的**：`shiftRgb` 那条物理口径（含亮度）未走表 —— 它当前没有热路径调用方，保持原样。

### 2.3 前后两片各一个网格

- **原来的设计**：`WarpRedshiftCurtain.build` 返回**合并**几何（前蓝 + 后红），
  `PortholeSpace` 一个实体、一份网格。
- **新的设计**：`buildHalf(...)` 公开为 `buildHalfGeometry(...)`；`PortholeSpace` 持两个实体
  （前 / 后），组合根每次重建只更新**一片**，两片交替。
- **为什么改**：单次上载 880 顶点 ≈ 17.2 ms；拆半后单次 ≈ 9 ms，尖峰减半且分摊到不同帧。
  合并网格本身没有渲染收益（同一材质、同一剔除，两片不共享三角形）。
- **影响**：`showRedshiftCurtain` 改成 `showRedshiftCurtainHalf(geometry, aim, rearSide)`；
  两个实体命名为 `WarpRedshiftCurtainFront` / `WarpRedshiftCurtainRear`（场景树与调试读数里分得清）；
  朝向写入两次（四元数，便宜）；`detachRedshiftCurtain` 释放两份网格 / 材质。
- **补齐规则**：首帧只建前片，后片在**下一帧**无条件补（`FrameBudgetGate.forceDue()`）——
  否则会有一段"只有半边水幕"的窗口。
- **没覆盖的**：`WarpRedshiftCurtain.build(tuning, phase, fade)` 保留（测试与调试读数用），
  内部改为拼两片。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`docs/design/warp-vision-filter.md`](../design/warp-vision-filter.md) | §3.1 增加"重建预算"硬条文、"色相只随 D 变 ⇒ 1 维表"、"两片各一个网格" |
| [`docs/bugs/BUG-0355-warp-curtain-rebuild-eats-frame.md`](../bugs/BUG-0355-warp-curtain-rebuild-eats-frame.md) | §4 修复方向换成调研后的 A–F 清单（含已排除项）；相关文档加调研报告指针 |
| [`docs/perf/2026-12-10-warp-curtain-rebuild-optimization.md`](../perf/2026-12-10-warp-curtain-rebuild-optimization.md) | 新增：定性、成本账、外部资料对照、A–G 方案与预期、验收清单 |
| [`docs/perf/README.md`](../perf/README.md) | 索引加一行 |
| [`docs/changes/README.md`](README.md) | 索引加一行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM 单测 `DopplerColorTableTest` | 4 000–20 000 点全域对拍：99.9% 逐位相同；窄带外 ≤ 2 级；拐点窄带（`D ≈ 0.936`，相对宽度 < 2%）≤ 5 级；`D = 1` 与积分逐位相同；`D` 超范围夹端点；跨近黑阈值不插值 | `未验证`（JVM 单测，非设备） |
| JVM 单测 `FrameBudgetGateTest` | 首帧必放行、按帧时间到期、`3×` 成本退避、非法输入忽略、`forceDue`、`reset`；"171 ms × 10 帧"复现用例里最多执行 4 次（旧判据是 10 次） | `未验证`（JVM 单测，非设备） |
| JVM 单测 `WarpRedshiftCurtainTest`（新增三条） | `HalfTurn` 交替游标：前→后 严格轮流、后片未建才强制补齐、退场复位回到前片（锁 2026-12-10 复测时暴露的方向写反） | `未验证`（JVM 单测，非设备） |
| JVM 单测（全量） | `:app:testDebugUnitTest` 全绿（含 `architecture/HostBudgetRules`：`PortholeEditorHost` 679 import / **369** 可变字段 / 533 函数） | `未验证`（JVM 单测，非设备） |
| 模拟器真实 TRANSIT（修后） | `chart:group/10009`、`JUMP_SUPERCLUSTER`、`淡入=1.00`：帧体均 **14.5 ms / 29.3 fps**（修前 201.0 ms / 4.8 fps）、`redshiftCurtainBuild` 出现时 **2.34 ms**（p95 7.19，≤ 8 ms）、`本段最长间隔` 66.7 ms、`AndroidUI` 36.6% | `模拟器已验证` |
| 模拟器（残留） | 单次上载 9.1–35.6 ms，**仍超 8 ms 预算**；退避未触发（`3 × 成本 < 0.1 s`） | `模拟器已验证` |

**复测中修掉的一次自身回归**：C1 首版的交替方向写反（`rearSide = built && !frontLast`），
后片永不刷新 + "后片未建则强制放行"每帧为真（重建覆盖 81% 帧，应 ≈ 27%）。
现在方向与补齐判据都在 `WarpRedshiftCurtain.HalfTurn` 里，组合根只调用。
详见 [BUG-0355](../bugs/BUG-0355-warp-curtain-rebuild-eats-frame.md) §5.1 与 §7 教训 4。

## 5. 未决问题

1. **8 ms 预算只覆盖"算"、上载仍超（已实测，口径待拍板）**：`redshiftCurtainBuild`（几何 + 顶点色）
   已达 2.34 ms / p95 7.19 ms，**达标**；但 `redshiftCurtainUpload`（`replaceWithMeshModel`）
   实测 9.1–35.6 ms，与顶点数不成正比 ⇒ 是 SDK 的固定上载成本。§3.1 现在把"上载"也写进 8 ms，
   因此按现行条文**不达标**。两种走法都不该由我单方面决定：
   - **维持条文**：只能走 C2（降顶点密度，观感 A/B）或 F（顶点着色器，零重建）；
   - **改口径**：把 8 ms 限定在"重建计算"，上载按设备实测记录（模拟器不作验收）。
   当前均摊 2.0 ms/帧、帧体 14.5 ms，功能上已不影响帧率，所以**建议先按后一条改口径、把 C2/F 排到后面**。
   见 [BUG-0355](../bugs/BUG-0355-warp-curtain-rebuild-eats-frame.md) §9。
2. **顶点密度**（`RINGS 10→7`、`SECTORS 40→28`）：等 A/B 截图（是否出现折线）后再决定。
3. **淡出改材质乘子**（免掉淡出期重建）：需一次 A/B 证明 `UnlitMaterial.setBaseColor` 乘在顶点色上。
4. **每片刷新率降到 5 Hz**：分片后同一片两次重建间隔 ≈ 0.2 s（原合并网格是 0.1 s）。
   两片几何各自相位连续、无跳变，但**同一片的波浪边缘**在 5 Hz 下是否可见步进，
   要一次连拍 A/B 确认（本轮未做）。
