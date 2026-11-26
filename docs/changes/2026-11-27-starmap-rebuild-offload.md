# 修改报告：星图跨档重建的 CPU 生成搬出主线程（方案 · 自审 · 实施）

- 日期：2026-11-27
- 触发：用户选定工作项「先消除星图跨档重帧」（约 1.2 s 单帧，直接影响观感）；
  归因证据来自 [BUG-0049](../bugs/BUG-0049-anr-startup-porthole-world-creation.md) 第 20 次
- 影响面：`starmap` 领域包（新增 1 个纯类型）、`starmap/adapter` 的 `StarMapRig`
  （内部实现，公开方法签名不变）；不改组合根、不改 `StarMapSandboxHost`、不改联动

---

## 1. 现象与归因（先量，再改）

| 证据 | 读数 | 说明 |
| --- | --- | --- |
| 本轮复测（联动关闭，`starmap view 0.02 → 14000`） | 单帧 `帧体=926 ms 明细：919ms@ST/starMap` | 与联动无关 |
| 联动四段序列跨档 | 两帧 `1279 / 1231 ms` | 第 20 次记录 |
| `STARMAP: 光点云重建 #N … 耗时 X ms` 未打印 | X < `REBUILD_LOG_THRESHOLD_MS`(120 ms) 且 `rebuildCount > 3` | **上传**（`replaceWithMeshModel`）不是主要成本 |
| 同上 ⇒ 生成 | ≈ 919 − 120 = **约 800 ms** | 成本落在 `StarMapPointCloud.*Cloud(...)` 与 `buildDotMeshModel(...)` |

结论：**主线程同步做纯 CPU 生成**是根因，不是 GPU 上传、不是联动数学、不是锁。
同一条链路上 `applyFog` 的 `StarMapVolumeFog.field(...) + buildDensitySliceMesh(...)` 也是纯 CPU，
同一批测量（§3.1）会给出它的份额。

平台约束（不变）：`replaceWithMeshModel` 约 **11.5 ms / 1000 顶点**（KB 06 §7.4.1），
上传必须留在渲染线程。本轮不动上传，只把生成搬走。

## 2. 目标与非目标

| 类别 | 内容 |
| --- | --- |
| 目标 | 跨档那一帧的主线程成本 = **只有上传**（当前约 100–160 ms），量级从 900 ms 降到百毫秒级 |
| 目标 | 视觉结果与刷新节奏不变：同样是"隔一段换一次点云"，不新增逐帧重建 |
| 目标 | 给下一次留读数：把「生成」与「上传」分开记一条日志（永久，低频） |
| 非目标 | 顶点 LOD 预算、上传本身的成本优化（需要另一次取舍：点数 ↔ 观感） |
| 非目标 | 雾的着色、真机 GPU 版（`gpu-dual-path` 的另一条路） |
| 非目标 | 改动联动、飞船标记、航点层 |

## 3. 方案

### 3.1 第一步：分相测量（先做，再谈优化）

把 `uploadPendingMesh` 的两条分支都改成"测得出来"：

- 光点：`生成 X ms（点云 N 点 + 模型 M 顶点）+ 上传 Y ms`
- 雾：`生成 X ms（场 + 切片网格）+ 上传 Y ms`

日志闸门沿用现有写法（`costMs > 阈值 || 前 3 次`），重建本身由 `StarMapBuildPacer`（2.5 s）
限频，所以不会刷屏。**测量先落，结论写回本文件 §6。**

### 3.2 后台生成 + 单飞票据

主线程不再调用 `universeCloud / galaxyCloud / systemCloud / buildDotMeshModel`，
改为：

1. 主线程**捕获快照**（见 §3.4），把请求登记成一张票据；
2. `scope.launch { withContext(Dispatchers.Default) { 纯函数生成 } }`；
3. 回到主线程（`scope` 是主调度器，`startFillLoad` 已在用这套写法），
   只有票据仍是当前那张才 `replaceWithMeshModel` + 记账。

票据是**纯类型**（`StarMapBuildTicket`，无 SDK 依赖，JVM 可测）：

| 字段 | 含义 |
| --- | --- |
| `issuedSerial` | 到目前为止发出过多少张 |
| `runningSerial` | 正在飞的那张；`0` = 没有在飞 |
| `lastAppliedSerial` | 最后一次真正换上网格的那张 |

不变式（写成断言）：

1. `issue()` 在 `isRunning` 时返回 `this` —— **单飞**，同时在飞的生成最多一张；
2. `isCurrent(serial)` 只在 `serial == runningSerial` 且确实在飞时为真 —— 过期结果一律丢弃；
3. `complete(serial)` 只在 `serial == runningSerial` 时清空在飞并把 `lastAppliedSerial` 推进；
4. `abandon()` 把在飞置空但**不推进** `lastAppliedSerial` —— 放行下一张，不伪造"已换上"。

为什么不用"取消上一次"：`universeCloud` 是纯循环，不协作检查取消点；中途取消只会
让 worker 白跑到结束仍占一个核。用票据丢弃结果更简单，也不引入 `ensureActive()` 逐行判断。

### 3.3 主线程只剩上传与记账

`applyCloud` 拆成两半：

| 函数 | 线程 | 做什么 |
| --- | --- | --- |
| `buildDotModel(...)` | 后台 | `*Cloud(...)` + `buildDotMeshModel(...)` |
| `applyDotModel(...)` | 主线程 | `replaceWithMeshModel` + 图层可见性 + 取景记账 + 日志 |

`applyFog` 同样拆成 `buildFogModel(...)` / `applyFogModel(...)`。

上传失败、模型为 `null`（空云）仍按原语义：隐藏该层，**保留上一帧**。

### 3.4 快照捕获（后台不许读主线程可变字段）

后台读 `latestEyeStageM` / `smoothedScreenDistanceM` / `previousFrame*` 是数据竞争。
主线程在**发出请求前**把这些算成值传进去：

| 捕获项 | 来源 | 为什么必须捕获 |
| --- | --- | --- |
| `eyeLocalM` | `eyeInMeshSpace(view)` | 光点朝向与半径按眼睛算 |
| `constantScreenSize` | `screenSizeLocked(view)` | 读 `smoothedScreenDistanceM`（主线程每帧写） |
| `offsetM` | `StarMapSandbox.contentOffsetM(view.focusMpc, view)` | 纯值，避免 worker 再碰 `view` |
| `fill` | `fillSample` | `@Volatile` 字段，捕获引用即可（对象构造后不再改） |
| `tracerVolume` | 同上 | 只在示踪读完后写一次 |

**`view` 本身可以传**：`StarMapView` 是数据类，按值传递，worker 不会看到后续帧的改动。

### 3.5 生命周期与取消

- `dotBuildJob` / `fogBuildJob` 记字段；`dispose()` 先 `cancel()`，再关网格。
  取消落在 `withContext` 返回处，`launch` 的后半段（应用结果）不会执行；
  额外用 `disposed` 标记兜底。
- 不取消 `scope` 本身（它是组合根给的共享作用域，`startFillLoad` 也在用）。
- 后台生成期间 `buildQueue` 继续按 2.5 s 闸门建件，互不阻塞。

### 3.6 降级

- 后台生成抛异常：记 `W` 日志，**退回主线程同步生成一次**（旧行为），不留下空场景。
  极端情况下主线程仍会重一次 900 ms 级，但可观测、不出错。
- 后台生成比预期慢（> 2.5 s）：只记日志，不丢结果 —— 丢弃会让人以为"点云不刷新了"。

### 3.7 顺带修掉抽稀的重复哈希（先测量，再改）

第一批复测（只做了 §3.2–3.5）显示生成仍在后台跑 **1350–2594 ms**，点云要等两三秒才换。
继续往下量，成本落在 `thin()`：

```kotlin
// 旧写法
candidates.sortedBy { fnv1a64("dot/${keyOf(it)}") }
```

`sortedBy` = `sortedWith(compareBy(selector))`，而 `compareBy` **每次比较都重算选择器**
⇒ 38 053 个候选要算约 **120 万次字符串拼接**（每次两个新字符串）。

改成先算 `LongArray` 键、排序只读数组。键值与稳定排序都不变 ⇒ **抽到的子集逐项相同**
（`StarMapPointCloudTest.抽稀结果与逐次重算哈希一致` 锁住），只是不再重复计算。

实测生成耗时：**1350 / 2594 ms → 79–273 ms**。

## 4. 解耦与异步审查（逐条对齐项目规则）

| 规则 | 本方案如何满足 |
| --- | --- |
| 加功能只动新文件 + 组合根 | 新文件 1 个纯类型 + 1 个测试；`StarMapRig` 内部改动；组合根零改动 |
| 领域层不 import SDK | `StarMapBuildTicket` 只用 `kotlin` 标准库 |
| 单一所有者 | 光点 / 雾网格仍只有 `StarMapRig` 写；票据也只归它写 |
| 回调三不做 | 后台块里不做 IO、不阻塞、不反向调用宿主；只算纯数据 |
| 无 `delay` / 无锁 / 无 `runBlocking` | 只靠"每帧 `update()` 驱动 + 票据判定"，与 `StarMapBuildPacer` 同一范式 |
| 外部等待要有超时与降级 | 生成无外部依赖；异常走 §3.6 降级；慢只记日志 |
| 不为"以后可能扩展"先抽象 | 不新增 builder 接口、不做通用任务队列；只有一个票据类型 |

## 5. 自审记录（发现 → 修订）

我在写完 §3 后逐条回读落点代码，修了四处：

| # | 发现 | 后果 | 修订 |
| --- | --- | --- | --- |
| 1 | 在飞时 `uploadPendingMesh` 仍会调用 `nextStarMapMeshUpload` 并写 `lastBuildStartNanos` | 每帧重置闸门时钟 ⇒ 后台结果回来后**永远**等不到下一次上传，点云停在旧帧 | 闸门判定前先看票据：`dotsPending = dotsUploadPending && !dotTicket.isRunning`（雾同理），在飞时 `decision = NONE`，不动时钟 |
| 2 | `refreshDotsForView` 的早退条件里没有"后台在飞" | 眼位重算会和后台结果抢同一个 `MeshResource`：一张刚换上的网格被另一张覆盖，且记账错乱 | 早退条件补 `dotTicket.isRunning` |
| 3 | 后台直接读 `latestEyeStageM` / `smoothedScreenDistanceM` | 数据竞争（非 volatile），可能读到半更新的眼位 | 改为 §3.4 的主线程捕获值 |
| 4 | `dispose()` 只 cancel job，没拦住"结果应用" | 网格已 `close()` 后仍可能 `replaceWithMeshModel` ⇒ 原生资源已释放 | 加 `disposed` 标记 + 应用前双重判定（`disposed` / 票据） |

另外确认了两件**不改**的事：

- **不把 `refreshDotsForView` 也搬后台**（实测 99 ms / 2746 点，属于拖动期 200–500 ms 一次的重算）：
  它会和"取景重建"共用记账字段，两处一起改容易出双写；本轮只解 900 ms 级的那一条。
- **不引入顶点 LOD**：上传成本按顶点线性，但"每个档位画多少点"是观感取舍，
  要单独拍板（§8）。

## 6. 验收判据与结果

| 判据 | 手段 | 目标 | 结果（2026-11-27 03:22，模拟器 debug 包） |
| --- | --- | --- | --- |
| 跨档单帧主线程成本 | `starmap view 0.02 → 14000`，看 `明细：…ms@ST/starMap` | ≤ 上传份额（< 200 ms） | 上传 **43–101 ms**；`FRAME` 帧体最大 **33 ms**（`ST/starMap` 3–12 ms） |
| 生成确实在后台 | 新日志 `光点云重建 … 生成 X ms + 上传 Y ms` | 生成 > 一帧且不叠加进帧体 | 生成 **79–273 ms**，帧体里只出现上传份额 |
| 视觉不回退 | `starmap status` + 连续跳档 | 点数 / 层级 / 锁定圈不变 | `点云 可见=true`；`2000 点 / 8000 顶点`（GALAXY）、`2746 点 / 10984 顶点`（CLUSTER_REGION），与修复前同一批点 |
| 联动不回退 | `target lock chart:group/16779/g0` 触发完整序列 | 四段齐全、圈黄→绿、起点段状态正确 | `缩小 4.5s → 跳过平移 → 取景 2.66s → 锁定`；`圈=绿（已锁定）`、`起点段=DOCKED`、`联动完成（锁定）` |
| 无 ANR | `adb logcat -d \| Select-String am_anr` | 0 | **0** |
| JVM | `:app:testDebugUnitTest --tests com.spacetraveler.starmap.*` | 全绿 | 全绿（新增 `StarMapBuildTicketTest` 7 条、抽稀一致性 1 条） |
| 索引 | `python tools/index/build_index.py --check` | 退出码 0 | 见交接文档 |

**未覆盖**：真机（Space Pro）；上传仍是单帧 43–101 ms 的平台成本（见 §8.1）。

## 7. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| 本文件 | 方案 + 自审 + 实施与测量结论 |
| [BUG-0049](../bugs/BUG-0049-anr-startup-porthole-world-creation.md) 第 20 次 | 补"修复"与复测读数 |
| [docs/bugs/README.md](../bugs/README.md) | 索引表该行补本轮状态 |
| [docs/index/files.md](../index/files.md) / [modules.md](../index/modules.md) | 新文件的探针与一行职责 |

## 8. 未决问题

1. **上传还有 43–101 ms**（10 984 顶点时约 80 ms，与 KB 06 §7.4.1 的 11.5 ms / 1000 顶点吻合）。
   要不要按档位把点数压到 8k 顶点以内（≈90 ms → ≈50 ms）？这会改变观感（抽稀比例变高），
   需要单独决定；本轮**不拍板**。
2. **开局那一帧**（`enqueueDots` 首次建 `MeshResource`）仍是同步的：它要创建网格资源本身，
   不只是算顶点。本轮的非目标，`fillRevision` 变化触发的那次重建已顺带走后台。
3. **`refreshDotsForView`（眼位重算，约 100 ms）** 仍在主线程，拖动期 200–500 ms 一次。
   它和取景重建共用记账字段，两处一起搬容易双写；本轮只解 900 ms 级那条。
4. **真机**：后台生成 + 上传时序在真机上未验证（模拟器已验证，真机算力更高应更快）。
