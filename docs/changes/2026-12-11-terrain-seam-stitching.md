# 修改报告：地形接缝判据改为「边界水密 + 裙边 ≤ 1 m」，并落地边界缝合

- 日期：2026-12-11
- 触发：用户反馈（2026-12-11 截图：火星日面 5 m 停靠，地形出现长直边与块状不连续，
  原话「如图所示地形存在不连续拼接，需要研究连续地形生成方法」）
- 影响面：设计（`tiled-terrain-path.md` §4.4 / §11 / §12、`continuous-terrain-research.md`）·
  代码（`surface/TerrainSeamStitch.kt` 新增、`surface/TerrainChunkMesh.kt`、
  `surface/adapter/TerrainSurfaceRig.kt`、`debug/DebugSwitches.kt`、
  `debug/command/DebugCommand.kt`、`debug/command/DebugCommandParser.kt`、
  `tablet/PortholeEditorHost.kt`）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计判据 | 不同级相邻的验收判据 = 「弦与真实地面的裂缝 ≤ 裙边深」 | 「相邻块边界**水密**（逐点重合 ≤ 1 cm）+ **已缝合边裙边 ≤ 1 m**」 | 用户 2026-12-11 截图 + `TerrainSeamStitchTest` 实测（未缝合 30.92 m → 缝合后 0） |
| 2 | 缺陷判定 | 「T 形接缝（失衡 42–54 对）不算缺陷，但要有余量」 | **算缺陷**（旧判据只保证不漏天光，代价是 61–244 m 竖直幕墙） | 同上 |
| 3 | 实现 | 跨级相邻一律靠 `0.05 × 块边长` 裙边覆盖 | 细块边界顶点**投影到粗块的 24 段弦**上；已缝合边裙边 `1 m`，无更粗邻居的边仍为 5% | `docs/design/continuous-terrain-research.md` §4.1 M1 |
| 4 | 取证设施 | 无（C4 无法判） | `terrain edges on\|off`：每块四条边叠窄带（贴地 0.4 m、**侧向法线**：火星这类天体片元路径忽略顶点色，洋红只在有真实反照率的天体上可见） | 调研文档 §3「先做取证设施」+ 2026-12-11 模拟器实测 |
| 5 | 取证设施 | 无（无法同机位 A/B 缝合） | `terrain seam on\|off`：关掉退回未缝合，并在 `T3-FRAME` 日志里打 `缝合=N块/M边` | 同上（截图管道会冻结，见 §4） |
| 6 | 结构预算 | `PortholeEditorHost` import 预算 680 | 681（载具照明灯新增的 `ShipLamp` import 补记；本轮两条指令 0 新 import） | `HostBudgetTest` 读数 |

## 2. 每条变更的展开

### 2.1 判据为什么必须换（不是"再收一点余量"）

原来的判据在 `tiled-terrain-path.md` §4.4 写着：

> 真正的判据不是"级别差 ≤ 1"，而是**弦与真实地面之间的裂缝 ≤ 裙边深度**

它成立的前提是"裙边看不见"。但裙边是把边界顶点沿**径向**往下拉：

- `0.05 × 块边长`，L11 块边长 ≈ 4.9 km ⇒ **244.3 m**；L10 ⇒ 488.6 m；
- 这个深度的竖直墙面沿整条块边界存在，**侧视**时就是一道台阶（不是一条 1 px 的缝）；
- 用户截图里亮度差 42.5 / 67.5 级的两条长直边，形态与"边界上的竖直幕墙内侧"一致。

所以旧判据验收的是"用户看不到天光"，而不是"用户看不到拼接"。新判据直接禁止这个代价：

| 判据 | 一句话 | 断言 |
| --- | --- | --- |
| **C1 水密** | 相邻块共享边上的折线逐点重合 | 两侧边界顶点高度差最大值 ≤ 1 cm |
| **C2 裙边只兜浮点** | 裙边不得承担级别差 | 已缝合边 `skirtDepthM ≤ 1 m` |

### 2.2 新设计：细侧向粗侧对齐（单向）

- **基准**：只有更**粗**的一侧是基准，细的一侧把自己的边界顶点，按"粗块边参数"
  在粗块 24 段弦上线性取值。粗块一个顶点都不动。
- **为什么单向**：双向对齐会互相拉扯（A 迁就 B 又要求 B 迁就 A），且没有唯一解；
  单向还保证"谁改了什么"可追溯。
- **角点归属**：一个角可能同时属于两条缝合边（两个不同的粗邻居各给一条弦），
  在角上可能差几厘米。规则固定为 **下 → 上 → 左 → 右，先命中者赢**
  （`ChunkEdgeChords.heightAt` 的实现顺序）。C1 的逐点断言只针对角以外的边界顶点。
- **跨面不缝合**：立方球两个面的网格级别语义不同（`directionAt` 的 u/v 映射不同），
  强行对齐会把面边界压出一条带状畸变。跨面处仍留 5% 裙边。
- **邻居从哪来**：每帧算一张幂等的缝合表，基准集 = **计划叶子 ∪ 当前在屏块**。
  后者是父级兜底画的祖先块 —— 新叶子还没上屏的那几帧，屏幕上与它相接的正是祖先。

### 2.3 实现落点

| 文件 | 改动 |
| --- | --- |
| `surface/TerrainSeamStitch.kt`（新增） | `ChunkEdgeChords`（四条边的弦高数组 + `heightAt` / `isStitched` / `describe`）、`TerrainSeamStitch.plan(leaves, field, quads)`（纯函数，含弦缓存） |
| `surface/TerrainChunkMesh.kt` | `build(..., edgeChords, debugEdgeBand)`；边界顶点用弦高、其余顶点不变；裙边按边判 `1 m` / `5%`；新增调试边界带 `appendEdgeBand` |
| `surface/adapter/TerrainSurfaceRig.kt` | 每帧 `updateSeamStitch(...)`（集合指纹相同则跳过）、把弦传给建块任务、`rebuildAllChunks()` |
| `debug/DebugSwitches.kt` | `terrainEdgeBand` / `terrainSeamStitch` 两个开关（后者产品恒 `true`，只给取证 A/B） |
| `debug/command/*` | `terrain edges on\|off`、`terrain seam on\|off`（解析 + 回显） |
| `tablet/PortholeEditorHost.kt` / `content/SurfaceStage.kt` | 两条指令各两处分支（舱内 + 地表 Stage）：写开关 + `rebuildAllChunks()`（烘在顶点里，必须重传） |
| `surface/adapter/TerrainSurfaceRig.kt` | `seamReadout()` 进 `T3-FRAME` 日志：贴地期间唯一能读"缝合覆盖了多少块/边"的通道 |

### 2.4 实测（JVM，与旧读数同一份夹具）

| 项 | 读数 |
| --- | --- |
| 夹具 | 地球 6371 km / 振幅 6 km / 5 m 眼高平视 / 63 叶 / 种子 -4213041532 |
| 未缝合边界最大落差 | **30.92 m**（与旧表 30.9 m 一致） |
| 缝合后逐点最大落差 | **0.000000 m**（2047 个边界顶点） |
| 裙边 | 已缝合边 25 个顶点 × **1 m**；未缝合边 71 个顶点 × 61.1 m（L13，边长 1222 m） |
| 测试 | `app/src/test/java/com/spacetraveler/surface/TerrainSeamStitchTest.kt`（4 条，全绿） |

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/tiled-terrain-path.md` | §4.4 换判据（保留旧读数作对照）；§11 JVM 判据；§12「T 形接缝算不算缺陷」改判 |
| `docs/design/continuous-terrain-research.md` | 状态改为 P0/P1 已实施；§3 判据表 C1/C2 打勾；§5 实施要点（邻居基准集、角点规则） |
| `docs/design/README.md` | 已在 2026-12-11 调研文档入库时登记，本次不变 |
| `docs/bugs/BUG-0361-*.md` | 新建缺陷记录（现象 / 根因 / 修复 / 复测清单） |
| `docs/bugs/README.md` | 症状表 + 索引表各加一行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:compileDebugKotlin` | 通过 | — |
| `:app:testDebugUnitTest --tests TerrainSeamStitchTest` | 4/4 通过；水密 0.000000 m；未缝合 30.92 m | `模拟器已验证`（JVM 纯函数，不需要平台） |
| 全量 `:app:testDebugUnitTest` | 首轮 3 项失败是 `TerrainChunkShaderParamsTest`（载具照明灯新增两个 GPU 端口，测试期望未同步）；**本轮顺手补齐期望后全绿**（6882 项 0 失败） | `模拟器已验证` |
| 模拟器 `terrain status` 之外的真机通道 | 舱内 `terrain status` 白名单不含该项，改用 `T3-FRAME` 日志 | `模拟器已验证` |
| 模拟器贴地实拍（2026-12-11 火星日面 / `sun phase 20` / 5 m 停靠） | `T3-FRAME ... 缝合=56块/88边`：产品路径确实在缝合（56/63 块各有一条以上边吸附）；`terrain seam off` 后同机位 A/B 有 **902 个像素**变化（最大 54 级），集中在 y 1194–1474 / x 1467–2003 的一条块边界带上，与"边界换成了粗侧弦"一致 | `模拟器已验证`（画面状态，不判帧率） |
| 模拟器 A/B 的"整幅无缝"结论 | **不能给**：`land`/`rebuildAllChunks` 之后截图管道会返回同一帧（KB C93），本次两帧只在上述 902 px 上有差；C3（亮度差 ≤ 2%）与 C4（无幕墙）需要换机位/重建 Stage 才能取到可比帧 | `未验证` |

## 5. 没覆盖的

- **P2 强制 2:1 / P3 边界法线 / P4 顶点位移**：未做，仍按调研文档 §7 等开发人员拍板。
- **跨面接缝**：仍未缝合（设计上选择留裙边），没有新增 JVM 面边界测试。
- **模拟器与真机画面**：本轮只在模拟器上取到"缝合在跑 + 一条边界带变化"的读数；
  **真机一次都没量**（真机班次另开）。C4（无幕墙）在模拟器上依旧受截图冻结限制。
- **`terrain edges` 的分辨率**：火星这类天体上它只能靠侧向法线的明暗差看出来，
  不是彩色标记；要"缝合边绿 / 未缝合边红"的染色需要另开一个不受顶点色管制的材质通道。
- **缝合表重建成本**：只在集合变化时算，实测未在真机上量过单次耗时（估算 < 1 ms，63–130 块）。
- **父级兜底退出后的陈旧弦**：块建好之后如果粗侧从"祖先块"换成"更粗的叶子"，
  已上传的细块不会重建（弦是烘进顶点的）。这两条粗弦在同一个级别里取样点一致，
  差异只出现在级别不同（祖先比叶子更粗）时，理论上会留下小于原缺陷的残余台阶；未实测。

## 6. 未决问题

1. 模拟器 A/B 的其余判据：同机位"缝合前/后"整幅对比需要绕过截图管道冻结（KB C93）——
   做法是每次改开关前后 `board` → 重新下降 → `egress` 重建 Stage，代价约 3 min/次；
   C3（长直边两侧亮度差 ≤ 2%）与 C4（无竖直幕墙）仍待补。
2. 是否需要给 `terrain edges` 增加"只画缝合状态"的染色（缝合边绿 / 未缝合边红），
   以便把画面里的边与 `ChunkEdgeChords.describe()` 对上（需要不受顶点色管制的材质通道）。
3. `TiledSeamDepthTest` 是否保留旧判据：现在保留，作为"未缝合基线"的对照；
   若后续 P2 让失衡恒为 0，它会因为"夹具里没有跨级邻居"而失败，届时需改成构造式夹具。
