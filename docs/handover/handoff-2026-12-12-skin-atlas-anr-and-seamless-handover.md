# 交接：真机低空收尾（接缝 / 缺块 / ANR）+ 无缝降落全过程重构移交

- 日期：2026-12-12（本地 07:00–08:40）
- 班次：真机调试（`DEVICE`），开发人员先后授权「开始真机验证」「当前已经飞行到了天体附近。开始真机采样」
- 设备：PICO Space Pro `PB3110MGLB140225B`（debug APK，`pid` 15234）
- 结束时状态：**无线 adb 已断开**（`192.168.31.124:8020` disconnected）；USB 侧当时不在线 ⇒
  adbd 可能仍在监听 TCP 端口，下次 `wifi-debug.ps1 -Action start` 会重设；应用已被 `finish` 强停。
- 本轮全部证据：`E:\pico\SpaceTraveler\artifacts\device-logs\20261212-080250-seam-hole-2026-12-12`
  （`host-logcat.log` 91 MB · `device-log-combined.log` 41 MB · `device-final-snapshot.log` 28 MB）
- **下一轮开工仍需开发人员一句新的真机授权**（`real-device-debug-gate.mdc`）。

> 阅读顺序：§1–§2 是本轮做完并验过的东西；**§3 是给新会话的移交**（无缝降落全过程重构）；
> §4–§6 是欠账、坑与禁令。

## 1. 变更内容

| # | 改了什么 | 为什么 | 关键路径 |
| --- | --- | --- | --- |
| 1 | 航向换算收成唯一入口：`HeadingFrameBridge`（纯函数）+ `SurfaceHeadingFrameHost`（口径判定 + `NAV-FRAME` 探针） | 贴地低头加速地面却在后退（BUG-0375） | `navigation/HeadingFrameBridge.kt` · `tablet/SurfaceHeadingFrameHost.kt` · `surface/SurfaceProximity.kt` · `tablet/PortholeEditorHost.kt` |
| 2 | 缝合 C3（3 格余弦渐隐，角点取权重最大边）+ 已缝合边裙边改 `max(1 m, 实测 pull + 1 m)` | 真机「地块之间有缝隙」（BUG-0361） | `surface/TerrainSeamStitch.kt` · `surface/adapter/TerrainSurfaceRig.kt` |
| 3 | 缺块改主动请求最近粗祖先：`backdropRequests` + `BACKDROP_SLOT_RESERVE = 4`（叶子 59）+ 兜底块进淘汰排除集 + `T3-TILED` 加 `兜底请求=` | 真机「加载缺失地块」（BUG-0376） | `surface/tiled/TileResidency.kt` · `TileBudget.kt` · `TiledTerrainPlanner.kt` · `surface/TerrainStreamer.kt` |
| 4 | 皮肤图集全部后台烘焙：`cachedTextureOf` / `cachedEquirectOf`（主线程只取已烘好的）+ `versionOf(seed)` 版本号进建件缓存键 + 圆面按 `skyDiscSkinVersions` 重建一次 | 真机「app 弹窗无响应」（BUG-0377，主线程烘 19.17 s） | `surface/adapter/BodySkinAtlasAdapter.kt` · `porthole/PortholeSpace.kt` · `surface/adapter/TerrainShellLayer.kt` |
| 5 | 文档：新建 BUG-0377、BUG-0378；修改报告 `2026-12-12-skin-atlas-background-bake.md`；设计 `landing-and-terrain.md` §5.5.1、`seamless-landing-architecture.md` 状态行 + §9 Q5；需求清单 `notes-2026-12-12.md` | 记账与移交 | `docs/**` |

## 2. 开发总结（已验证的结果）

### 2.1 单测

- `.\gradlew.bat :app:testDebugUnitTest` → **BUILD SUCCESSFUL**（2026-12-12 08:37，最后一次代码改动之后重跑）。
- 新增/改动的锁：`HeadingFrameBridgeTest`（5）· `TileAdjacencyTest`（`backdropRequests` 2 条）·
  `TiledTerrainPlannerTest` · `TerrainSeamStitchTest`（折叠衰减 / 动态裙边）。

### 2.2 ANR 修复（真机，`真机已验证`）

| 项 | 读数 |
| --- | --- |
| `am_anr` | 共 **1** 次（只有 08:06 修复前那次），修复后 **0 次新增** |
| 首次烘焙 | `SKIN-ATLAS … 烘焙=23824.2ms 上传=41.2ms`，线程 **`ST-BodySkin`**（tid 25935） |
| 自动升级 | 随后主线程 `BAND-FADE: 地球 球面代理 重建 … 皮肤图集=开`（版本号打破缓存命中） |
| 烘焙期帧 | 最长帧间隔 356 ms（进场首启另有一次 2 222 ms，属冷启动） |
| 贴近稳态 | `PERF-PROBE: 帧=240 间隔均=22.2ms p95=22.2 帧体均=12.7ms 最大=26.7 → 45.0fps`（半角 60.26°、离地 965.5 km） |

### 2.3 贴近段的地形 / 层读数（真机，`真机已验证` 的是读数本身）

- `T3-SHELL: 全球壳 · L4 · 顶点 1734 · 三角形 3072 建件=39.2–62.8ms 半径比例=0.999 皮肤图集=开`
- `T3-POOL: 槽位建满 64 个 合计=988.9ms 均=15.5ms 最坏=23.3ms`
- **`T3-BUILD` 真机单块 363.5–2 264.7 ms**（14 个样本，均 895 ms，`顶点=721`）——
  设计预算量级 30 ms；注意这 14 个只是"每次 attach 后前 12 块"的抽样，不是分布。
- `SURFACE-LAYERS` 每行至少一层可见（`代理` 或 `壳`），但 `地形` 长期 `0/35`、退带时 `地形块=0`。
- `SURFACE-DISC: 圆面建件失败` 全段 **31 795 行 / 1 212 s（约 26 行/秒）** —— 真机不预热着色器图（BUG-0343），
  12°–60° 恒由球面代理画。

### 2.4 未验证（不许当成已验）

- 接缝 / 缺块的**真机画面**：本轮只有 JVM 与读数，没有像素 A/B（真机截图通道不可控）。
- 天球圆面那条链（`SKIN-EQ` / `equirectVersionOf`）：真机上验不了（BUG-0343），只能模拟器验。
- 单块建块为什么 0.36–2.26 s：只测到量级，未归因。
- 贴到 60° 时"整屏球壳"的画面归属：**未取得画面证据**（见 BUG-0378 §4）。

## 3. 移交给新会话：天体无缝降落全过程重构

> ⚠️ **2026-12-12 下午更新：本节 §3.2–§3.4 写作于 v2 时代，v2 已被 v3 取代。**
> 移交的权威方案是 [`design/seamless-landing-v3-continuous-cdlod.md`](../design/seamless-landing-v3-continuous-cdlod.md)
> （单一立方球四叉树 + 顶点 morph），修改报告 [`changes/2026-12-12-seamless-landing-v3-single-tree-cdlod.md`](../changes/2026-12-12-seamless-landing-v3-single-tree-cdlod.md)。
> 实施进度：**未拍板、未改产品代码**，仅 R0 取证探针落地（`InstanceCustomDataProbe` / `CdlodShaderBench`，
> V1/V2 闸门模拟器已通过）；推进顺序以 v3 §6 的 R0–R4 为准（非本节 §3.4 的 R0–R3）。
> 本节其余内容（§3.3 已证事实、§3.5 硬约束）仍有效。

### 3.1 需求与判定（先读这条再读方案）

开发人员 2026-12-12 原话：

> 「当前天体球壳从视觉上已经近在眼前，与无缝降落的视觉感受差异巨大。」
> 「由新会话接手全面重构天体无缝降落的全过程实施方案。」

按 `design-first-bugfix.mdc` 判定为 **B 类（设计未覆盖）**：

- 现行设计 [`seamless-landing-architecture.md`](../design/seamless-landing-architecture.md) §4 R4 只要求
  "任何方向至少一层在画"，所以"整屏低模球壳"在条文上**是合规的**；
- 缺的是"近距下这一层必须**读成地表**"的判据，以及"高速穿越带"的口径（见 §3.3）。
- ⇒ 新会话的第一产出应是**取证 + 设计方案**（含取舍与验收判据），**不是**先改代码。

### 3.2 必读文档（按序）

| 序 | 文档 | 读什么 |
| --- | --- | --- |
| 1 | [`design/seamless-landing-v3-continuous-cdlod.md`](../design/seamless-landing-v3-continuous-cdlod.md) | **权威方案**：§0 一句话结论 · §3 单一树架构 · §5 预算 · §6 R0–R4 实施 · §7 真机闸门 V1–V7 · §8 待拍板 D1–D5 · §9 不做什么 |
| 2 | [`bugs/BUG-0378-close-body-shell-reads-as-in-your-face-dome.md`](../bugs/BUG-0378-close-body-shell-reads-as-in-your-face-dome.md) | 现象、四条真机读数、G1–G5 五条设计缺口、§4 四条取证 |
| 3 | [`design/seamless-landing-architecture.md`](../design/seamless-landing-architecture.md) | §1 四层与三个断点 · §3 目标架构 · §4 R1–R6 · §5 远景去向 · §9 Q5（已指到 v3） |
| 4 | [`design/tiled-terrain-path.md`](../design/tiled-terrain-path.md) | §5.1 不变式 I3 · §6.2 每帧建/传预算 · §6.3 降级阶梯 · §10 地形 tick p95 |
| 5 | [`design/landing-and-terrain.md`](../design/landing-and-terrain.md) | §4.1.1 贴地带 `A` 口径 · §5.5.1 图集只许后台烘 |
| 6 | [`design/render-target-tiers-and-leg-pacing.md`](../design/render-target-tiers-and-leg-pacing.md) | 分带与档位、`sighted` 口径 |
| 7 | [`bugs/BUG-0359`](../bugs/BUG-0359-body-vanishes-at-terrain-handover.md) / [`BUG-0367`](../bugs/BUG-0367-global-shell-covers-terrain-in-basins.md) / [`BUG-0350`](../bugs/BUG-0350-descent-lod-rekey-blocks-t3-takeover.md) | 这一族已经修过什么、哪些判据被证明不够 |
| 8 | [`changes/2026-12-11-seamless-landing-layered-architecture.md`](../changes/2026-12-11-seamless-landing-layered-architecture.md) | P0–P5 具体落到哪些文件 |

### 3.3 已证事实（可直接引用，不必重测）

1. **真机 12°–60° 由球面代理画，不是圆面**：`SURFACE-DISC: 圆面建件失败` 26 行/秒，
   原因是 BUG-0343 的策略闸（`真机不预热着色器图`）。任何"交给圆面"的设计必须给真机留替代。
2. **带穿越只停 0.72 s**：`08:28:43.733` 进带（半角 60.04°）→ `08:28:44.457` 解除（半角 57.95°，
   `地形块=0`）→ `08:28:45.258` 代理回到 α=1.00。相对速度 2×10⁵ m/s 量级，
   同一段 `NAV-FRAME` 自洽：`15.0 → 76.0 → 155.5 km/s`（杆位 0.76→0.96 全程推满）。
3. **近层建不完**：单块 0.36–2.26 s（均 0.90 s）× 计划 35 块，而带内只有 0.72 s；
   每次 attach 还要重走 `T3-PREWARM 开始预热槽位 64 个`（~1 s）。
4. **壳的粒度**：L4 = 6 面 × 16×16，每片 **5.63°**、1 734 顶点 / 3 072 三角形，`半径比例=0.999`
   （BUG-0367 已证明 `0.999` 是常数反解问题，见该记录）。
5. **层读数工具**：`SURFACE-LAYERS`（1 s 节流）、`T3-SHELL` / `T3-POOL` / `T3-PREWARM` / `T3-BUILD`、
   `SURFACE-VIEW` / `SURFACE-BAND` / `SURFACE-EXIT` / `BAND-FADE` 都在本轮日志里现成可用。

### 3.4 建议的推进顺序（**未拍板**，供新会话与开发人员确认）

| 阶段 | 做什么 | 产出 | 为什么先做这个 |
| --- | --- | --- | --- |
| R0 取证 | BUG-0378 §4 四条：层归属 A/B、带内停留与建块数对齐、单块成本四段拆分、壳面片角阈值 | 一份带数字的取证记录 | 没有"是哪一层"就无法定方案；也避免"删一层/加一层"式修补 |
| R1 补设计 | 回答 G1–G5：真机可用通道、近层接管时限、壳的可见阈值、高速穿越带口径、建块预算与降级阶梯 | `docs/design/` 补节 + `docs/changes/` 修改报告 | B 类缺口必须先补设计；取舍（观感 vs 性能）需开发人员拍板 |
| R2 实施 | 按 R1 拍板的方案改；层选择只在组合根一处 | 代码 + 回归锁 | 解耦规则 |
| R3 双向验证 | 模拟器（读数 + 像素）→ 真机（读数 + 人眼） | 验证表 + 交接 | 真机与模拟器可用通道不同，两边各一轮 |

### 3.5 硬约束（照抄，不许放宽）

- 任何时刻"窗外没有任何一层"仍是硬失败判据（R4 不许退化）。
- 不许用"近层盖满就藏壳"解决观感（设计 §3.1.1 已排除，会拆掉叠画连续性）。
- 不许用限速、传送、摆位制造"已经接管"（`first-principles.mdc` §四 / `no-ship-teleport.mdc`）。
- 层选择只在组合根一处；不许在渲染循环里加 `if (shell)` / `if (proxy)`。
- 缝合判据（C1 ≤ 1 cm / C2 动态裙边 / C3 渐隐）不许为画面让路。

## 4. 未完成工作

| # | 事项 | 前置条件 |
| --- | --- | --- |
| 1 | **无缝降落全过程重构**（§3）：R0 取证 → R1 设计 → R2 实施 → R3 双向验证 | 新会话 + 开发人员对 R1 的拍板；真机各轮单独授权 |
| 2 | 真机 `SURFACE-DISC: 圆面建件失败` 26 行/秒：限频，或预热未就绪期不构造对象 | 无（纯实现，但会改日志口径，需先确认） |
| 3 | 单块建块 0.36–2.26 s 的归因（噪声 / 缝合采样 / 裙边 / 顶点色 / 抢占 / 日志洪流） | 真机授权或模拟器同协议 |
| 4 | BUG-0361 / BUG-0376 的**真机画面**复核（缝隙、洞、粗→细换脸） | 真机授权 + 人眼 |
| 5 | BUG-0367 的壳显隐 A/B（老账，仍未做） | 需要一个"壳显隐"调试通道 |
| 6 | 皮肤图集烘焙成本本身（19–24 s 后台仍有）：`PROXY_AVERAGE_SAMPLES = 5` 是否可按足迹降到 1 | 单独一轮实测，会改 `BodySkinAtlasBakeTest` 的同源断言 |
| 7 | `ST/terrainHorizon` 单次 833 ms（模拟器烘焙完成那帧） | 口径待定（钳频率 or 贴图创建挪后台） |

## 5. 注意事项（踩坑）

- **`test-session.ps1 -Action finish` 实测 117.7 s**（41 MB 合并 + 91 MB 摘要），不是卡死；本次在后台跑完退出码 0。
- **`wifi-debug.ps1 -Action stop` 时 USB 侧不在线** ⇒ 输出「跳过 usb 还原」，adbd 可能仍在监听；
  要彻底关需插回 USB 再跑一次 `stop`。本次如实记录，不谎报已还原。
- **`T3-BUILD` 只在每次 attach 后前 12 块打日志**（`logSlowBuildsRemaining`）⇒ 样本数不等于块数，别当分布。
- **`T3-TILED` 本轮一次都没出现**（该读数在低空这段没打）⇒ 别用"没有 `T3-TILED`"证明计划为空，
  要看 `SURFACE-LAYERS 地形=在画/计划(门槛)`。
- **`SURFACE-LAYERS` 是 1 s 节流 + 先判后格式化** ⇒ 它给的是"那一秒的一帧"，不是全段。
- **`res` 的帧统计是 240 样本滚动窗口**（快帧只覆盖约 6 s）⇒ 读晚了会误判"不复现"（BUG-0372 §7 第 7 条）。
- **看着不可能的读数先算速度**：`离地` 1 s 内跳 160 km 不是测量错，是超巡掠过（BUG-0378 §6 第 3 条）。
- **真机截图不可控**：要画面证据时按"真机读船位姿 → 模拟器复刻同机位"的老办法，不要指望真机截图。

## 6. 不要做

- ❌ 在 R1 拍板前改实现（B 类缺口，先补设计）
- ❌ 用"关掉壳 / 藏起代理 / 加一层"让某一帧看起来对了（会在下一段换另一种断法）
- ❌ 把"墙钟太慢"直接解释成"要加更多块 / 更高 LOD"——先看单块成本与带内停留时间
- ❌ 用模拟器数字填真机预算；用静止悬停证明"贴近飞行不卡"
- ❌ 用 `land` / 传送 / 摆位制造"已经接管"（`no-ship-teleport.mdc`）
- ❌ 在渲染循环里做层选择
- ❌ 没有本轮授权就开真机；用户说停还继续跑命令

## 7. 索引校验

- `python tools/index/build_index.py`（全量重生成）→ `[ok] 生成 docs\index\symbols.md 与 symbols.json`
- `python tools/index/build_index.py --check` → **`[ok] 索引校验通过`（退出码 0，2026-12-12 08:45）**
- 两条既有告警（与本次无关）：`flight/TierTargetKind.kt`、`tablet/ContentSpaceInput.kt` 没抽到声明。
- 本轮新增的是 `.md`（BUG-0378 / 需求清单 / 本文件），不改变文件与符号数；代码改动（07:04–08:22）
  已全部计入 `symbols.json`。
