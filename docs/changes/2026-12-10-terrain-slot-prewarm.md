# 修改报告：地形槽位池预热窗口从「跃迁期」扩到「进行星系后的系内巡航」

- 日期：2026-12-10
- 触发：用户提问「冷启动首次资源创建的秒级卡顿涉及哪些资源、是否行星系共用、能否在跃迁期间就建」
- 影响面：设计（`landing-and-terrain.md` §6.5）· 代码（`surface` / `tablet` / `frame`）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计补充 | 预热窗口 = **跃迁期**（§6.5，2026-11-02 拍板） | 跃迁期**不可用**：跃迁的落点目标是行星系，表面世界在跃迁里排队拆场；实际窗口 = **抵达行星系后的系内巡航**（`systemId != null` 且非跃迁档、无待拆场） | 代码事实：`dropSurfaceOwnership` 在跃迁档每帧重新排队拆场（2 s 倒计时），抵达后 2 s 才真拆；跳档期间建好的槽位 2 s 后会被 `dispose` |
| 2 | 设计补充 | 槽位池只能在 `attach(天体)` 之后建 | 槽位**不依赖天体**（BUG-0351：顶点数恒 721，半径只改载荷位置），可用 `TerrainSlotPlaceholder`（零起伏同拓扑占位块）在**没有落点行星**时先建池 | S0 实测 + BUG-0351 §3.2 |
| 3 | 设计补充 | — | 预热与「贴地装配」共用同一个 rig（`terrainRigOrCreate`），不许出现两个 rig / 两套槽位 | 两套槽位 = 建两遍，且会同时挂到 `terrainRoot` |
| 4 | 设计补充 | — | 预热有**三个闸**：跃迁档不建 / 不在行星系不建 / **表面世界正在排队拆场不建** | 冷启动实测：预热开始 1.1 s 后被 `T3-POOL: 已释放` 打断，整池白建 |

## 2. 展开

### 2.1 冷启动「秒级卡顿」涉及哪些资源、是否共用

| 资源 | 数量（`TILED` / `RING_BAND`） | 是否依赖天体 | 建件成本（模拟器实测） |
| --- | --- | --- | --- |
| `MeshResource.createWithMeshModel`（每槽 1 份，恒 721 顶点） | 64 / 36 | **否**：顶点数与拓扑恒定，半径只影响 `replaceWithMeshModel` 的**载荷** | 均 ~31–40 ms/槽；平台**首次**调用 0.5–0.86 s 单帧（BUG-0349 §3.3） |
| `ModelEntity`（每槽 1 个） | 64 / 36 | 否 | 小于 1 ms |
| `ShaderGraphMaterial.loadFromAssetBundle`（`terrainChunk.glsl`，每槽 1 份） | 64 / 36 | 否 | 首帧编译 ~838 ms（冷进程，BUG-0349） |
| 地平线烘焙贴图（每 rig 3 张） | 3 | **是**（按落点天体烘） | 不进池；`attach` 后才做 |

⇒ **槽位池是行星系天体共用的**：地球 → 火星不重建（BUG-0351 已修，日志 `T3-RIG: 复用槽位 64/64`）。

### 2.2 为什么不是「跃迁期间」

- 跃迁的落点目标是**行星系**（`PLANETARY_SYSTEM`），不是某颗行星；跳档时 `dropSurfaceOwnership`
  每帧重新排队拆场（`surfaceTeardownCountdownSeconds` 被重置），抵达后 2 s 才 `destroySurfaceWorld`。
- 若在跃迁期间建池，抵达后这 2 s 内整池会被 `dispose` —— 冷启动实测到过「`T3-PREWARM: 开始预热槽位`
  1.1 s 后紧跟 `T3-POOL: 已释放`」，即白付一遍建件。
- 因此窗口取「**抵达行星系后**、且没有待拆场」的系内巡航：这一刻到进入 2.1 km 预装配带之间
  通常有数十秒（行星系超巡 / 调头 / 选落点），足够把 ~2.4 s 建件与首次编译摊掉。

### 2.3 实现落点

| 位置 | 内容 |
| --- | --- |
| `surface/TerrainSlotPlaceholder.kt`（新） | 零起伏同拓扑占位块（6371 km 假半径、721 顶点、同索引、带裙边） |
| `surface/adapter/TerrainSurfaceRig.prewarmSlots()` | 无天体时提交占位块并走 `pumpPrepare`（每帧 100 ms 预算），建满即返回 |
| `tablet/PortholeEditorHost.terrainRigOrCreate()` | 预热与贴地装配共用同一个 rig；载体路径变化时才换 rig |
| `tablet/PortholeEditorHost.advanceFlight()` | 三个闸后每帧调 `prewarmSlots()`；新增 `ST/terrainPrewarm` 帧阶段 |
| `frame/FrameStage.TERRAIN_PREWARM` | 排在 `ADVANCE_SESSION` 之后、`PRELOAD_BODIES` 之前（理由见枚举 `why`） |

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/landing-and-terrain.md` §6.5.2（新） | 预热窗口的实现、占位网格、三闸门、实测数字 |
| `docs/design/landing-and-terrain.md` §6.5 | 「预热窗口 = 跃迁期」一段加 2026-12-10 指针 |
| `docs/bugs/BUG-0349-…md` §5 | 补一条「槽位巡航预热」验证行与状态说明 |
| `docs/bugs/README.md` | BUG-0349 行状态与最近验证补预热结论 |

## 4. 验证（模拟器 `emulator-5554`，2026-12-10）

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 出带拆场 → 巡航预热 | `16:52:12.036` 拆场 → `16:52:12.066` `T3-PREWARM: 开始预热槽位 64 个` → `16:52:16.031` 建满（墙上 4.0 s；CPU 合计 **2534.3 ms**、均 39.6 ms、最坏 111.4 ms） | `模拟器已验证` |
| 预热后再贴地 | `land 3000 2` 后 377 ms 出现 `T3-RIG: 复用槽位 64/64（换天体不重建）`，**无** `createWithMeshModel` 重建 | `模拟器已验证` |
| 下降段帧读数（3000 → 205 m） | `样本=240 间隔均=67.6ms p95=116.7 最大=233.3 最长间隔=266.7ms`；`上传 23→60 次 失败=0` | `模拟器已验证` |
| 全量单测 | `:app:testDebugUnitTest` 通过（含 `FrameStageOrderTest` / `HostBudgetTest` / `TerrainSlotPlaceholderTest`） | `模拟器已验证`（JVM） |
| 冷进程首次建池的单帧成本 | 仍为秒级（最坏 859.8 ms）；本轮只把它从下降航段挪到系内巡航，**没有消除** | `模拟器已验证` |

## 5. 未决问题

- 冷进程**首次** `createWithMeshModel` / 着色器编译的单帧秒级停顿仍存在（平台侧首次管线创建）。
  已挪到巡航段，但若玩家「进游戏即贴地」（存档恢复在行星表面），这一帧仍会落在接管时。
  是否要做「首启固定加载页 / 预编译管线」需另立任务。
- 系内巡航常驻 64 槽（TILED）内存开销未单列测量；当前 PSS 约 630–640 MB（模拟器）。
- 真机上的同一段数字未取（模拟器数字只能排序，不能当预算）。
