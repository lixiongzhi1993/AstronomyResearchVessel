# BUG-0351：换一颗行星就重付 36/64 份槽位建件，违背设计「槽位整个会话不销毁」

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-10 |
| 最后更新 | 2026-12-10（自查发现，静态读代码 + 现有实测读数） |
| 状态 | **已修复 · 模拟器已验证（2026-12-10）** |
| 复现次数 | 1（自查；用户 2026-12-10 提问"这些资源是不是行星系共用的"时核对出来） |
| 影响模块 | `surface`（`TerrainSurfaceRig.attach` / `TerrainMeshPool.close`） |
| 回归锁 | `TerrainSlotLifetimeTest`（4 例，锁"建满 ⇒ 复用"这条契约）+ 日志判据（见 §6） |
| 相关文档 | 设计 [`landing-and-terrain.md`](../design/landing-and-terrain.md) §6.5；实测 [`perf/2026-12-10-emulator-complex-route-frame-drops.md`](../perf/2026-12-10-emulator-complex-route-frame-drops.md)；[BUG-0169](BUG-0169-sun-phase-drops-grounded-sky.md)（同一处 `pool.close()` 的另一条触发路径） |

## 1. 现象（关键词优先）

| 关键词 | 说明 |
| --- | --- |
| `T3-POOL: 槽位建满 64 个 合计=1982.0ms 均=31.0ms 最坏=181.8ms` | 一次建槽的总成本（模拟器，只统计 `createWithMeshModel`） |
| `T3-RIG: 上屏翻牌（预装配转可见）显示 3 块` | 换天体后 `在画` 从 0 起 |
| `T3-POOL: 已释放（上传 N 次的样本一并丢弃）` | `pool.close()` 的日志：换天体时**每个天体**都会打一次 |
| `attach` / `换天体 = 槽位全部重建` | 组合根与 rig 里写死的注释口径 |

**可观察的行为**：

- 地球停靠 → 起飞 → 去火星降落：第二颗天体的槽位**从 0 重新建**，`createWithMeshModel` 再付一遍
  （模拟器 64 槽 1982 ms，真机约 0.5 s/份的量级 ⇒ 十几秒）。
- 同一颗天体"离开再回来"却**不重付**：`reset()` 明确不清槽位（`TerrainSurfaceRig.reset` 的注释）。

**不成立的行为**（排除误解）：

- **不是**"槽位与天体绑定、技术上不能复用"：见 §3.2，顶点数恒定，与半径无关。
- **不是**"每次进出贴地带都重建"：`reset()` 会保留槽位，只有 `attach()`（换天体）才 `close()`。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器，产品路径 `terrain path ring` |
| 前置 | `panel hide` / `tablet hide` |
| 步骤 | `land 3000 2`（地球）→ 停靠 → `landing takeoff` → 摆到火星 → `landing start` |
| 概率 | 必现（只要换的是不同天体） |

## 3. 根因

### 3.1 代码路径

```kotlin
// TerrainSurfaceRig.attach（换天体 / 首次装配）
pool.close()          // ← 36 / 64 个 MeshResource + 每槽位 ShaderGraphMaterial 全部关闭
streamer.reset()
preparing = true
submitPlaceholderBuild(body, field, sunDirection)
```

`TerrainMeshPool.close()` 逐个 `removeChild` + `mesh.close()` + `shader.close()` + `slots.clear()`。
下一次 `update` 交给 `pumpPrepare`（每帧 100 ms 预算）重新 `createWithMeshModel` + `loadFromAssetBundle`。

### 3.2 代码里"必须重建"的理由经核对**不成立**

`attach` 的注释写：

> 槽位要**重建**（不是复用）：占位网格的顶点布局依赖半径，而半径换了顶点就得换。

但 `TerrainChunkMeshBuilder.build` 的顶点数是常量：

```kotlin
val gridVertexCount = (quads + 1) * (quads + 1)   // quads = GRID_QUADS = 24 ⇒ 625
val ringVertexCount = if (skirt) 4 * quads else 0 // 产品路径 skirt=true ⇒ 96
val totalVertexCount = gridVertexCount + ringVertexCount   // 恒 721
```

半径只影响**位置数值**，而位置是在 `replaceWithMeshModel` 的载荷里换的
（`TerrainMeshPool.upload`），不是资源尺寸。所以槽位（`MeshResource` + 实体 + 材质）
是**天体无关**的，可以跨天体复用。

### 3.3 设计怎么说

`landing-and-terrain.md` §6.5：

| 条文 | 原文 | 实现现状 | 判定 |
| --- | --- | --- | --- |
| 槽位生命周期 | "**整个会话不销毁**，只换内容" | 换天体时 `pool.close()` 全部销毁并重建 | **A 类**（设计已写、实现偏离，且代码里的技术理由不成立） |
| 同节 | "`create` 是对象成本 …… 销毁重建等于把 0.66 s 再付一遍" | 每换一颗行星就再付一遍（36/64 份） | 同上 |

## 4. 修复（甲方案，已实施）

`TerrainSurfaceRig.attach` 不再无条件 `pool.close()`：

| 判定 | 动作 |
| --- | --- |
| 池已建满（`TerrainSlotLifetime.reuseOnBodyChange`） | `reset()`（藏旧块 + 清占用记账 + 清历史）→ 槽位 / 每槽材质原样复用 → 打 `T3-RIG: 复用槽位` |
| 没建满（上次装配被打断 / 失败） | 走原路径：`pool.close()` + 后台生成占位网格 + 逐帧重建 |

判据抽成纯函数 `TerrainSlotLifetime.reuseOnBodyChange(builtSlotCount, slotCapacity)`，
由 `TerrainSlotLifetimeTest` 锁住（建满 ⇒ 复用；没满 / 容量 0 ⇒ 重建）。

**不变式**：换天体不得关闭已建满的槽位；`createWithMeshModel` 在整个会话里只付一次
（同一载体路径）。

## 5. 验证（2026-12-10，模拟器）

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 修复前日志 | 每换一颗天体一次 `T3-POOL: 已释放` + `槽位建满 … 合计=3290.8ms 最坏=837.6ms` | `模拟器已验证` |
| 修复后日志（进游戏 → 地球 3000 m → 火星 3000 m） | 只有**一次** `槽位建满 64 合计=2374.2ms`（地球）；火星只出现 `T3-RIG: 复用槽位 64/64`，无 `已释放`、无第二次 `建满` | `模拟器已验证` |
| 复用后流式仍正常 | 火星 `T3-PRELOAD 状态=已装好 在画=9/63 上传=31 失败=0`，随后 `在画=21` 继续涨 | `模拟器已验证` |
| `TerrainSlotLifetimeTest` | 4 例全绿 | `模拟器已验证`（JVM） |

## 6. 复测清单（编译后跑）

1. `terrain path ring`；`panel hide` / `tablet hide`。
2. 地球 `land 3000 2` → 等接管（`T3_TAKEOVER pass=true`）→ `landing takeoff`。
3. 摆到火星（`land 3000 3`）→ 等接管。
4. 判据：第二次 `T3-POOL: 槽位建满` 不出现；`T3-POOL: 已释放` 只在换路径 / 拆场时出现。
5. 人眼：换天体的第一帧不得出现"空窗 / 黑窗"。

## 7. 踩坑教训

- **"技术原因"要能落到一行代码**：注释写"顶点布局依赖半径"，翻一眼 `build` 就知道顶点数是常量。
  这类注释会让下一个人直接相信"必须重建"，于是每颗行星都白付一遍。
- **`reset()` 已经做对的事，`attach()` 自己推翻**：同一份资源在同一文件里有两套生命周期口径。
- 如果只能留一句：**换内容不等于换资源；先确认"资源尺寸依赖什么"，再决定销毁。**
