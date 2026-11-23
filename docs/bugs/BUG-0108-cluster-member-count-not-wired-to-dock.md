# BUG-0108：团停靠构图不随群的真实成员数变化（富团与空群画得一样稀）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-16 |
| 最后更新 | 2026-11-16 |
| 状态 | 已修复 · 已在模拟器验过数量 |
| 复现次数 | 1 |
| 影响模块 | `universe`（`WarpTarget` / `ClusterDockLayout`） · `starmap`（`StarMapTargets`） · `tablet`（`PortholeEditorHost` 停靠构图） |
| 回归锁 | `StarMapTargetsTest.群的成员数从星表带到目标` |
| 相关文档 | [`changes/2026-11-16-cluster-dock-visual-tiers.md`](../changes/2026-11-16-cluster-dock-visual-tiers.md) · [`design/virtual-body-mode.md`](../design/virtual-body-mode.md) §3.1 |

## 1. 现象（关键词优先）

> **来源**：自查发现（前一轮修改报告把它记成"已知缺口"，本次补掉）。

| 关键词 | 说明 |
| --- | --- |
| `成员=0` | 停靠日志里永远是 0 |
| `星系网格 397 个` / `421 个` | 无论落到哪个群，片数一样 |
| `富团` / `稀疏群` / `成员数` / `Ngal` / `memberCount` / `childrenOf` | 代码检索词 |

**可观察的行为**：

1. 关闭「开启虚拟天体」后分别停在 PGC 41220（星表 `Ngal` = **164**，室女团的 M87 一带）
   与 PGC 1000862（`Ngal` = **1**）旁；
2. 两次的 `DOCK: … 成员=` 都是 **0**，`VOID-SKY: 星系网格` 都是 **397**；
3. 设计稿要求"富团光点更多、雾更浓"（`ClusterDockLayout.pointCountOf` 320–900、
   `fogOf` 不透明度 0.03–0.10 按成员数插值）—— 这条从未生效。

**不成立的行为**：

- 不是"星表没有这个字段"：`GalaxyGroupRecord.memberCount` 一直是读进来的，星图光点亮度就在用它。
- 不是"构图算法没写"：`ClusterDockLayout` 的插值是对的，喂进去的输入恒为 0。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（构图循环 + 日志）；逻辑本身纯函数，可在 JVM 验 |
| 前置 | `virtual off`（关闭虚拟天体，抵达群本身会走 60° 停靠构图） |
| 步骤 | `warp lock chart:group/<PGC>` → `lever 1.0` → 等 `DOCK:` 那一行 |
| 触发概率 | 必现 |

## 3. 根因

路径：`tablet/PortholeEditorHost.dockCompositionOf` → `warpTargeting.childrenOf(id).size`

停靠构图把"成员星系数"取自 **目标表的子目标数**，而不是星表：

- 关闭虚拟天体时 `ChartUniverse.targetsOf(group, virtualBodies = false)` **只返回群本身**
  （成员星系 / 行星系在真实数据模式下不存在）⇒ `childrenOf` 为空 ⇒ 0；
- 开启虚拟天体时子目标数是 `9`（1 个生成星系 + 8 个行星系），与星表的 `Ngal` 也无关；
- 两种情况下这个数都**不是**"群里有多少星系"。而 `WarpTarget` 当时根本没有承载 `Ngal` 的字段，
  数据在 `StarMapTargets.clusterTargetOf` 那一层就被丢掉了。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | `WarpTarget` 新增 `memberCount: Int?`（`null` = 没有星表值，**不用 0 表示未知**） | `universe/WarpTarget.kt` |
| 2 | 群的展开把 `Ngal` 带上；星系 / 行星系不带（它们的成员数是生成物） | `starmap/StarMapTargets.clusterTargetOf` |
| 3 | 停靠构图与 `DOCK:` 日志共用 `dockedMemberCountOf`：**优先星表值**，落回子目标数只覆盖程序化团 | `tablet/PortholeEditorHost.dockedMemberCountOf` |

**不变式**：

> 停靠构图的光点数与雾浓度只由 `WarpTarget.memberCount` 决定（程序化团为 `null` 时落回子目标数）；
> 玩家看到的 `DOCK: 成员=` 与构图用的必须是**同一个数**，不允许两处各取一次。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 单测 `StarMapTargetsTest.群的成员数从星表带到目标` | 群带 12，星系 / 行星系为 `null` | `模拟器已验证`（纯函数） |
| 全量 `:app:testDebugUnitTest` | 213 套 / **2079 例 0 失败** | `模拟器已验证`（JVM） |
| 模拟器（12:56） | `DOCK: 停靠在 星系群 PGC 41220 … 成员=164`；`VOID-SKY: 星系网格 627 个` = 1 核心 + 5 近邻 + **549** 光点 + 72 雾（`320 + 1.4 × 164 = 549.6`），图集 `31:54` 不变 | `模拟器已验证` |
| 对照（12:41，修复前） | 同一套构图在 `Ngal` = 1 的群上只有 `397` 个（4 + 320 + 72 + 1），`成员=0` | `模拟器已验证` |

**量出来的代价**：重建一次 `ST/structureDock` 从 **30 ms（397 片）** 升到 **43–46 ms（627 片）**，
仍只在 4 s 滑行的 20 次节流重建里发生。`Ngal` 上限 278（本星表）⇒ 最多 709 + 6 + 72 = **787 片**，
所以 `pointCountOf` 的 900 上限在本星表里**永远到不了**（要到 `Ngal ≈ 414` 才触顶，记在这里免得下次当成没用上）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.starmap.StarMapTargetsTest"
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.universe.ClusterDockLayoutTest"
```

人眼判据（模拟器）：停在 PGC 41220 时 `DOCK:` 的 `成员=164`、`VOID-SKY` 的片数 **627**；
停在 PGC 1000862 时应为 `成员=1`、**398**（按公式推算，未实拍）。两次的片数差 ≈ 229 就说明这条链没断。

## 7. 踩坑教训

- **"成员数"这个数有三个来源**（星表 `Ngal` / 目标表子目标数 / 程序化生成数），
  取值点藏在渲染一侧，于是"设计里写了按成员数插值"变成了纸面结论。凡是渲染要用的统计量，
  必须在**数据结构**上带出来（`WarpTarget.memberCount`），不要在消费点现算。
- 用 `null` 而不是 `0` 表示"没有这个数据"：`0` 在这类星表里是不可能的取值，
  一旦混用，"未知"会被静默当成"空"。

**如果只能留一句**：渲染需要的星表统计量要挂在目标上带过去，不要在渲染处用"目标表里查到了几条"代替天文事实。
