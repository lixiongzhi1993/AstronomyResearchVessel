# ADR-0029：星图网格的纯 CPU 生成搬到后台，主线程只上传

> 2026-12-17 补充。本文的星图活网格沿用原约束。对尚未发布的独占天空网格，已依据 SDK 6.2.8 说明将 createWithMeshModel 移到工作线程。详情见[分阶段加载与验证边界](../plans/2026-12-17-frame-streaming.md)。

- 状态：已采纳（2026-11-27），已实施并模拟器验证
- 决策人：负责人选定工作项「先消除星图跨档重帧」
- 相关：[`changes/2026-11-27-starmap-rebuild-offload.md`](../changes/2026-11-27-starmap-rebuild-offload.md)、
  [BUG-0049](../bugs/BUG-0049-anr-startup-porthole-world-creation.md) 第 20 次与 §4.5、
  [ADR-0028](ADR-0028-starmap-linkage-sequence-and-feed.md)、
  `docs/knowledge-base/pico-emulator/06-api-surface.md` §7.4.1（上传成本）
- 规则依据：`modular-decoupling.mdc`（单一写者、异步、超时与降级）、`first-principles.mdc`（原则 2）

## 1. 问题

星图跨档（`starmap view 0.02 → 14000`）时主线程单帧 **919–1284 ms**。测量把成本拆开后，
`replaceWithMeshModel` 只有 **43–101 ms**（与 KB 06 §7.4.1 的 11.5 ms / 1000 顶点吻合），
剩下是**纯 CPU 生成**：`StarMapPointCloud.*Cloud` 扫全表（38 053 群）+ `buildDotMeshModel`
展开顶点；体积雾同理（`StarMapVolumeFog.field` + `buildDensitySliceMesh`）。

既有的两道闸门（`StarMapBuildPacer` 2.5 s 间隔、光点 / 雾分档）只限**频率**，不限**单次时长**，
所以每次跨档仍会独占一个 900 ms 级帧，直接违反原则 2（逐帧渐变）的观感要求，
并且逼近 WindowManager 的 5 s 输入派发超时。

## 2. 决策

### D1 生成器是纯函数，放哪都能跑

`*Cloud(...)`、`buildDotMeshModel(...)`、`StarMapVolumeFog.field(...)`、`buildDensitySliceMesh(...)`
都不碰平台对象、不碰主线程可变字段 ⇒ 可以整体搬进 `Dispatchers.Default`。
主线程只保留 `replaceWithMeshModel`（渲染线程资源，不能搬）与记账。

### D2 用「单飞 + 票据号」而不是「取消上一次」

新增纯类型 `starmap/StarMapBuildTicket`：`issue()` 在飞时原样返回（**单飞**）、
`isCurrent(serial)` 判定结果是否过期、`complete(serial)` 结账、`abandon()` 只放行不记账。

不取消的理由：生成是纯循环，不协作检查取消点；取消只会让 worker 白跑到结束，
而"算完但丢弃"同样安全，且少一条控制流。**允许算完，不允许写入。**

### D3 快照在主线程抓，后台只读值

`eyeInMeshSpace` 读 `latestEyeStageM`、`screenSizeLocked` 读 `smoothedScreenDistanceM`，
两者都由渲染线程每帧写。后台若直接读字段就是数据竞争 ⇒ 发请求前先算成值传进去
（`eyeLocalM` / `constantScreenSize` / `offsetM` / `fillSample` 引用 / `fillRevision`）。
`StarMapView` 是数据类，按值传，后台持有安全。

### D4 记账用"请求时"的取景与示踪版本

换上网格后写 `buildFocusMpc / buildZoom / builtFillRevision = fillAtRequest`，
**不写当前帧的值**：网格顶点与实体位姿必须同源；示踪读完后版本号会推进，
用当前值记账会让"补齐类星体"那次重建被误判已完成。

### D5 在飞时不推进建件闸门钟

`uploadPendingMesh` 判闸门之前先按票据掩掉 pending（`dotsPending && !dotTicket.isRunning`）。
否则每帧写 `lastBuildStartNanos`，结果回来后永远等不到下一次上传 ⇒ 点云停在旧帧
（表现为"缩放不动点云"，且日志里没有任何异常）。

### D6 生命周期：cancel + 标记双保险，异常回退主线程

`dispose()` 里 `cancel()` 两个 job、票据 `abandon()`、置 `disposed`；
应用结果前再判一次 `disposed` 与票据（取消不是瞬间生效，网格可能已 close）。
后台抛异常时**退回主线程同步算一次**（旧行为）：宁可卡一次，也不留空场景。

### D7 顺带修掉抽稀的重复哈希

`thin()` 原写法 `sortedBy { fnv1a64("dot/$key") }` 的比较器**每次比较都重算选择器**，
38 053 个候选约 120 万次字符串拼接。改成先算 `LongArray` 键、排序只读数组。
`sortedBy` 是稳定排序 ⇒ 键值与比较顺序不变 ⇒ **抽到的子集逐项相同**（单测锁住）。

### D8 沉浸式星图的异步贴图

2026-12-16。星系盘与天体表面分别使用一个 `ImmersiveMapTexture`，共用现有的贴图执行器。每类保留最近成功绑定的一张图，最多提交一个在途任务。这样在快速换选时，待生成的纹理数量有上限。

沿用 D2 的过期结果检查。这里使用 `FrameDataGate` 跟踪当前目标，后台生成像素和纹理，主线程校验目标后再绑定。目标已变或对象已销毁时回收结果。成功替换后再回收旧纹理，失败时至少间隔 2 秒再试。天体在等待期间显示不透明占位球。

选择两个共享网格、分别持有材质的实体，代价是多保留一个实体。换选只改显隐，避免重复使用已经失效的材质。见 [BUG-0397](../bugs/BUG-0397-chart-body-material.md) 与[星图设计 §7.2](../design/immersive-star-map.md#72-星光与选中影像)。本条仅适用于沉浸式星图的两类纹理，旧沙盘的网格耗时数据不适用于此处。

## 3. 替代方案与为何不选

| 方案 | 不选的理由 |
| --- | --- |
| 只做顶点 LOD（压到 8k 顶点） | 只压上传（43–101 ms），不解决 800 ms 级生成；且改观感（暗星消失）需要单独拍板 |
| 取消上一次后台任务 | 纯循环无取消点，取消等于白跑；还要处理半途状态 |
| 让上传也进后台 | 平台网格资源必须在渲染线程写（KB 06 §7.4.1），硬搬会崩 |
| 把 `refreshDotsForView`（眼位重算 ~100 ms）也一起搬 | 它与取景重建共用记账字段，两处一起搬容易双写；本轮只解 900 ms 级那条 |

## 4. 后果

| 项 | 结果 |
| --- | --- |
| 跨档主线程成本 | 919–1284 ms → **上传 43–101 ms** |
| 后台生成 | **79–273 ms**（模拟器） |
| 帧体 | 最大 **33 ms**（`ST/starMap` 3–12 ms），`am_anr` 0 |
| 观感 | 刷新节奏不变（仍是"隔一段换一次"），不新增逐帧重建 |
| 新增约束 | 任何新的"后台建网格"都会问三件事：能不能单飞、结果怎么判过期、dispose 怎么断 |
| 未解决 | 上传本身的平台成本（要降只能减顶点，属观感取舍）；开局首建 `createWithMeshModel` 仍同步 |

## 5. 验证档位

- `模拟器已验证`：跨档生成 / 上传分相读数、四段联动序列、`am_anr` 0、`FRAME` 帧体
- `JVM 已验证`：`StarMapBuildTicketTest` 7 条、抽稀一致性 1 条、全量 431 类 / 4143 例 0 失败
- `未验证`：真机（Space Pro）上的后台生成 + 上传时序
