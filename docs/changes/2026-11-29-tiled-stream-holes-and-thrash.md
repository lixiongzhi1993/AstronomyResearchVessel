# 修改报告：瓦片流地形的父子时序 / 滞回 / 叶边长下限 / 准入速率

- 日期：2026-11-29
- 触发：负责人报告「地形动态加载/距离分级渲染似乎都有问题」，要求对照优秀开源实现优化加载与渲染算法
- 影响面：需求（无变更）· **设计**（`tiled-terrain-path.md` §4.3 新增规则 C/D、§5.2 父级兜底落地、§6 预算）·
  **代码**（`surface` / `surface.tiled` / `surface.adapter`）
- 关联：缺陷 [BUG-0230](../bugs/BUG-0230-tiled-stream-drops-inflight-chunks.md) · 调研 [`terrain-lod-streaming-research.md`](../design/terrain-lod-streaming-research.md)

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计 + 实现 | 建块完成判据 = 本帧计划（`lastWantedChunks`） | 近 `2 × slotCapacity` 帧内"想要过"即可收（`recentWantedChunks`） | 仿真：50 m/s 下算完的块 100% 被丢弃，在画均 0.3/63 |
| 2 | 设计 + 实现 | 瓦片流不传 `pinnedChunks`（父块无保护） | 每帧把"最近一层已驻留祖先"钉住（`TileResidency.protectedAncestors`） | 消融：关掉兜底后有洞帧 43→84、65→143；对齐 Cesium `forbidHoles` |
| 3 | 实现 | `protectedAncestors` 保护整条祖先链 | 只保护**最近一层** | 上层已被最近一层盖住，实测会吃掉近半个槽位池 |
| 4 | 设计 + 实现 | `TiledPlannerSettings.minLeafEdgeM = 4.0` | `12.0` | 高度场最高几何波长 1.8 m ⇒ 12 m 边（0.5 m 间距）已 3.6× 过采样；4 m 是 10×，画面无差别、换块 ×4 |
| 5 | 设计 + 实现 | 分裂/合并单阈值 `ratio > 1.0` | `shouldKeepExpanded(ratio, wasExpanded)`：`>1.0` 分裂，`>0.8` 且刚拆开过则保持 | CDLOD / 四叉树滞回的常规做法；实测翻转 7.23 → 0.89 次/帧 |
| 6 | 设计 + 实现 | 叶边长不随速度变 | `e_min = max(12 m, 0.5 s × 地速)` | 50 m/s 实测 0.46 块/帧换块；钉住 ≤ 20 块/秒以低于上传吞吐 30 块/秒 |
| 7 | 实现 | `TileBudget.DEFAULT_NEW_TILES_PER_SECOND = 12`；`TerrainStreamer` 默认 8 都给瓦片流用 | 瓦片流 **24**；环带仍 8（默认常量回退为 8，瓦片流在组合根显式传 24） | 8 块/秒 vs 需要 14–27 块/秒 ⇒ 永久欠账 |
| 8 | 实现 | 规划器只吃 `subPointDirection / eyeAltitudeM / viewDirection` | 新增 `speedMps` / `previousLeaves` | 规则 C/D 需要"上一帧叶子"与"地速" |

**没有变的行为**（重要，避免误读）：

- 瓦片键、高度场、材质、裙边、2:1 邻级约束、细化度量（屏幕空间误差 px）、
  误差目标 `ε_target = 2 px`、槽位 64、每帧建 2 / 传 1 **全都没动**。
- 环带路径（`SURF-2`）的准入仍是 8 块/秒，行为不变。

## 2. 每条变更的展开

### 2.1 建块完成判据改成时间宽容窗口（#1）

- **原来的设计**：`onBuildFinished(key)` 仅当 `lastWantedChunks` / `lastPinnedChunks` 含这个 key 才收，
  否则 `releaseSlot` 丢弃（`tiled-terrain-path.md` 未明文写这条，属实现细节，但**后果**是设计级的：
  它决定了"移动时地面上不上"）。
- **新的设计**：额外维护 `recentWantedChunks`（FIFO `LinkedHashSet`，容量 `2 × slotCapacity`），
  每次 `update` 把本帧 wanted 的 key 推进去并按容量淘汰。收块条件改为
  「本帧想要 **或** 本帧被钉 **或** 近期想要过」。真不需要的块不再靠"当场丢弃"回收，
  而是排在 `pendingUploadChunks` 里，由后续帧的 LRU 归还（`leastRecentlyUsedUnwanted`）。
- **为什么改**：建块是 1–3 帧的异步过程，而计划每帧全量重算；"按本帧计划收结果"
  等价于"**移动时永不收**"。仿真读数：50 m/s 上传 64 / 归还 65、净在画 0。
- **影响**：`TerrainStreamer`（新增字段 + `onBuildFinished` / `update` 的过滤条件 + `residentKeys()`）、
  `TerrainStreamerTest` 一条用例语义（改名 `移动一帧后算完的块仍然排进上传_移动时不白做`，
  并新增 `久不再需要的在画块最终被归还_槽位不泄漏` 锁住"不泄漏"这一半）。
- **没覆盖的**：窗口按"帧数 × 容量"近似"秒"，帧率剧烈波动（< 15 fps）时窗口会偏短；
  真机上若建块延迟 > 2×容量/30 s，需要把系数调大。

### 2.2 瓦片流接上父级兜底（#2 / #3）

- **原来的设计**：`§5.2` 写的是"把**祖先链**放进 `protectedKeys`"；`TileResidency.protectedAncestors`
  也按祖先链实现。但**组合根只把环带的策略传给了 `pinnedChunks`**，瓦片流一条没接。
- **新的设计**：每帧用 `TileStreamPlan` 的叶子 + `streamer.residentKeys()` 算"每个未驻留叶子的
  最近一层已驻留祖先"，作为 `pinnedChunks`；保护对象从整条链收敛到最近一层。
- **为什么改**：① 不接 ⇒ 父块被 LRU 顶掉后那片区域**真的没有几何**（真洞，不是"粗"）；
  ② 整条链 ⇒ 一层叶子圈下来会同时钉住 L0/L1/L2 三块相互重叠的覆盖，实测吃掉近半个槽位池。
- **影响**：`TileResidency`（`break` 语义 + KDoc）、`TerrainStreamer`（`residentKeys()`）、
  `TerrainSurfaceRig`（`pinnedChunks` 的 `when` 增一个分支）、`TileResidencyTest` 一条用例
  （`多个叶子共享祖先时只保留最近的一层`：5 → 4 块）。
- **没覆盖的**：没有做"Cesium 式 `refine: REPLACE` 的完整子树替换"——我们不保证 4 个子块
  同时到齐，只保证"父块在，直到子块自己上来"。两者视觉等价，槽位占用更省。

### 2.3 叶边长下限 4 m → 12 m（#4）

- **原来的设计**：`minLeafEdgeM = 4.0`，即贴脚可以细到 4 m 块（24 格 ⇒ 0.17 m 顶点间距）。
- **新的设计**：`12.0`。理由是**数据带宽**，不是手感：`SurfaceTerrain` 的几何频带最细一段
  波长 **1.8 m**、1σ 振幅 0.06 m；再往下（0.42 / 0.12 / 0.035 m）只影响**颜色**（片元/贴图），
  不影响顶点位置。12 m 边 ⇒ 0.5 m 间距 ⇒ 3.6× 过采样，已经满足几何 Nyquist；
  4 m 边是 10× 过采样，**几何一个像素都不变**。
- **为什么改**：`翻转/frame` 在 4 m 时 3.18（50 m/s）/ 7.23（150 m/s），12 m 时 0.46 / 0.89。
  换块数是上传预算的直接竞争者。
- **影响**：`TiledTerrainPlanner`（默认值 + KDoc）、仿真基线（"修复前"变体显式用 4.0 保持反向对照）。
- **没覆盖的**：将来若高度场加入更细的几何倍频（< 2 m 波长），这条下限必须同步下调；
  建议把"最细几何波长"提炼成 `SurfaceTerrain` 的常量并让规划器读它，而不是两处各写一个数。

### 2.4 分裂/合并滞回（#5）

- **原来的设计**：`ε > ε_target` 就展开，否则合并；同一个阈值两侧。
- **新的设计**：`shouldKeepExpanded(ratio, wasExpanded)`：
  `ratio > 1.0` 一定展开；`ratio ∈ (0.8, 1.0]` 时，**如果该节点上一帧是展开的（即它的子块上一帧在计划里）**
  就继续保持；`≤ 0.8` 才允许合并。
- **为什么改**：阈值附近的节点逐帧翻，每次翻都付"建 30 ms + 传 9 ms"。
- **影响**：`TiledTerrainPlanner`（新增 `mergeHoldRatio` + `shouldKeepExpanded` + 两档挑选：
  先挑必拆的、再挑死区内的）、`TerrainSurfaceRig`（记录 `previousTiledLeaves`）、
  `TiledStreamSimulationTest`（`刚拆开的块要退远才允许合并_滞回死区生效`）。
- **没覆盖的**：满预算（63/64 叶）时比值远大于 1，死区几乎不触发 ⇒ **滞回的收益在"预算宽松时"**，
  不能拿它当"消除有洞帧"的手段（消融表里两者读数相同，已在调研文档 §3 写明）。

### 2.5 叶边长随速度上调（#6）

- **原来的设计**：无。
- **新的设计**：`leafEdgeFloorM = max(minLeafEdgeM, speedMps × leafCrossSeconds)`，`leafCrossSeconds = 0.5`。
  地速由 `TerrainSurfaceRig` 用**锚点方向的角位移 / Δt × R** 算，快攻慢放平滑（衰减 0.9/帧）。
- **为什么改**：换块速率 = `v/e`，与速度成正比；上传吞吐是硬的 30 块/秒。
  把 `e` 提到 `v × 0.5` 就把换块钉在 ≤ 20 块/秒 —— 这是"高速时近景略粗但**一直有地**"与
  "细但一直空"之间的取舍，按 `first-principles.mdc` 原则 1（模拟连续）优先于原则 2（细节）。
- **影响**：`TiledTerrainPlanner`（`leafCrossSeconds` + `plan(speedMps=…)`）、`TerrainSurfaceRig`（地速估计）。
- **没覆盖的**：`0.5 s` 未在真机标定；300 m/s 以上会粗到 150 m 边，是否需要上限（例如 120 m）待实测。

### 2.6 准入速率与路径分离（#7）

- **原来的设计**：`TerrainStreamer.DEFAULT_MAX_NEW_CHUNKS_PER_SECOND = 8`，瓦片流经 `TileBudget` 用 12。
- **新的设计**：默认常量回到 **8**（环带语义，整环刷新够用）；瓦片流在组合根显式传
  `TileBudget.DEFAULT_NEW_TILES_PER_SECOND = 24`（= 1 块/帧 × 30 fps × 80%）。
- **为什么改**：8 / 12 都低于实测消耗（50 m/s ≈ 14、150 m/s ≈ 27 块/秒）⇒ 永久欠账。
  24 与上传预算同量级但不超它，令牌桶只负责"别一帧排一大波"。
- **影响**：`TileBudget`、`TerrainSurfaceRig`（两条路径各自传值 + 注释）。
- **没覆盖的**：环带的 8 未按速度复核（环带不是生产路径，36 块整环刷新，暂不动）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`docs/design/tiled-terrain-path.md`](../design/tiled-terrain-path.md) | §4.3 新增规则 C（滞回）/ 规则 D（速度自适应叶边长）；§5.2 父级兜底改成"最近一层"并标注已实现；§6.1 加"上传吞吐 30 块/秒 / 准入 24"；§6.2 新建速率 12 → 24、新增叶边长下限一行 |
| [`docs/design/terrain-lod-streaming-research.md`](../design/terrain-lod-streaming-research.md) | **新增**：四种业界架构对照、逐条 diff、实测基线、未做项清单、引用 |
| [`docs/bugs/BUG-0230-tiled-stream-drops-inflight-chunks.md`](../bugs/BUG-0230-tiled-stream-drops-inflight-chunks.md) | **新增**缺陷记录（现象 / 四条根因 / 不变式 / 复测清单 / 教训） |
| [`docs/bugs/README.md`](../bugs/README.md) | 症状表 + 索引表各加一行 |
| [`docs/changes/README.md`](../changes/README.md) | 索引加一行 |
| `docs/knowledge-base/` | **无**（本轮结论都是本项目实现与仿真口径，不是平台事实） |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `TiledStreamSimulationTest`（4 例） | 0/10/50/150 m/s：近景洞帧 240 → 0；在画均 0.0–54.7 → 57.9–62.9；翻转 7.23 → 0.89 | `模拟器已验证`（仿真口径） |
| 消融（有/无兜底、有/无滞回） | 兜底单独贡献有洞帧减半；滞回在满预算形态下不改变有洞帧（只改翻转） | 同上 |
| 槽位余量（64/80 槽 × 归还 1/2） | 64 + 归还 1 已够；300 m/s 下 64 槽 + 归还 2 时近景洞帧 0 | 同上 |
| `:app:testDebugUnitTest` 全量 | 4461 例全绿（25 s） | `模拟器已验证`（JVM） |
| 模拟器产品路径：稳态（**舱内贴地机位**，`land 5` 后窗面地形接管 rig） | 地球 5 m、`TILED`、`sun phase 45°`：`叶=63 覆盖=7822m 地平=7982m 在画=63 槽位=64 在飞=0 待传=0 空闲=1 兜底=0`；`地速` 在 2.7–5.7 m/s 间变化时读数**不抖** | `模拟器已验证`（读数） |
| 模拟器产品路径：整片重建 | `terrain path ring` → `tiled`：`在画` 单调 2→7→12→…→63（约 4.5 s），无回退、无槽位泄漏；`res` = 29.8 fps / 帧体均 20.4 ms | `模拟器已验证`（读数） |
| 模拟器人眼（低空 50 m/s 长航段） | 未做 | `未验证` |

## 5. 未决问题

1. **顶点 morph** 未做：分裂瞬间仍有"跳一下"。属 `gpu-dual-path.mdc` 的真机版范围（需要顶点位移通道）。
2. **`leafCrossSeconds = 0.5` 与 24 块/秒** 只在仿真里标定过，需要在模拟器上按
   `TILED-EVICT` / `TILED-BUDGET` 日志与帧时间复核；真机上传若慢于 9.29 ms/块，24 要同比下调。
3. **`minLeafEdgeM` 与高度场谱的绑定**：现在 12 m 写在规划器默认值里、1.8 m 写在 `SurfaceTerrain`，
   两处靠注释关联。建议后续把"最细几何波长"提成共享常量，避免改高度场时忘记改下限。
4. **仿真不建模多块同帧上传竞争**，也不建模真实帧率抖动（固定 30 fps）。
