# BUG-0358：真机 GPU 窗面「材质永远不就绪」时，每帧每扇窗都建一次网格再扔掉

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-11（真机 `PB3110MGLB140225B`，无线 adb `192.168.31.124:8020`） |
| 最后更新 | 2026-12-11（根因 + 修复 + 真机复测） |
| 状态 | **已修复 · 真机已验证（日志判据）**；帧率收益**未归因**（见 §5） |
| 复现次数 | 1（2026-12-11 真机，一次连续 14 分钟会话内 1732 次） |
| 影响模块 | `surface/adapter`（`PlanetSurfaceShaderSurface`）· `porthole`（`PortholeSpace.useShaderSurface`） |
| 回归锁 | 无 JVM 锁（判据是平台资源创建次数，JVM 里没有 `MeshResource`）；复测判据见 §6 |
| 相关文档 | [BUG-0343](BUG-0343-device-shader-graph-load-anr-and-runtime-abort.md)（真机禁着色器图的策略闸）· [BUG-0349](BUG-0349-t3-assembly-single-frame-freeze.md)（同一段的帧预算）· ADR-0017 §6.5.1 |

## 1. 现象（关键词优先）

| 关键词 | 形态 |
| --- | --- |
| `SURFACE-VIEW: GPU 窗面建件失败，本窗退回 CPU 光栅（足迹 78 m）` | 每帧每扇窗一行，**一次会话 1732 行**（2026-12-11 02:18–02:33，pid 22828） |
| `SURFACE-VIEW: 已接管窗` | **0 次**（同一进程内从未有一扇窗真的交给 GPU） |
| `SURFACE-GPU: 真机不预热着色器图（会冻住渲染线程 -> 运行时重启）` | 只有一行（`WARM_BLOCKED`），说明策略闸按设计生效 |
| `surface gpu status` 的 `GPU=未建 CPU原因=材质未就绪(...)` | 修复后的正确读数（修复前它只会空着或报"探针不存在"） |

**不成立的行为**（排除误解）：

- 不是"材质编译失败"：真机本来就被 [BUG-0343](BUG-0343-device-shader-graph-load-anr-and-runtime-abort.md) 的策略闸
  **禁止加载**着色器图（`DeviceShaderWarmPolicy` 返回 false），这条路径**永远不可能**就绪；
- 不是"退回了 CPU 所以没画面"：CPU 光栅一直在画（`t2Raster` 40–220 ms/帧），画面是对的，
  浪费的是**每帧一次的 GPU 资源创建/销毁**；
- 不是"`show()` 没判就绪"：判就绪的代码早就存在，只是**排在网格建件之后**。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 真机 PICO Space Pro，debug APK，无线 adb |
| 前置 | 舱内 Stage，`land 15000 2`（进入地球曲壳带，`SURFACE-BAND: 进入曲壳带` 已打） |
| 步骤 | `logcat -d \| grep 建件失败 \| wc -l` |
| 概率 | 必现（真机上材质恒不就绪 ⇒ 每次调用都走这条分支） |

## 3. 根因

`PlanetSurfaceShaderSurface.show()` 的顺序是：

```text
1. close()                                  清上一次
2. MeshResource.createWithMeshModel(...)    建网格 + 上传
3. if (!warmInBackground(materialPath)) { close(); return false }   才判材质
```

真机上第 3 步恒为 false（策略闸），于是每一帧、每一扇窗都完整走一遍
「建网格 → 上传 → 立刻 `close()` 销毁」，然后把 false 抛给 `PortholeSpace`，
后者再打一行 `GPU 窗面建件失败`。

设计口径（本方法自身 KDoc 第 2 条、`gpu-dual-path.mdc`）写的是
**"材质失败一次之后不再重试，免得每帧白付一次 bundle 解析"**，
实现却是"每帧重试一次网格建件" ⇒ **A 类偏离**（设计已覆盖、实现与设计相反）。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 就绪判据**前置到任何平台资源创建之前**；未就绪时直接 `return false`（纯状态位读取，零成本） | `PlanetSurfaceShaderSurface.show` |
| 2 | 平台变体（真机 / 模拟器 Lite）收成**一个函数** `materialPathForPlatform()`，建件与就绪判据看同一份 | `PlanetSurfaceShaderSurface.materialPathForPlatform` |
| 3 | `useShaderSurface` 增加"材质未就绪"这条 GPU 判据，走**同一套"只在原因变化时打一行"**的通道（原因名 `材质未就绪(<path>)`） | `PortholeSpace.useShaderSurface` |

**不变式**（可断言）：

> 材质不就绪时，帧回调路径上**不创建任何平台资源**（网格 / 材质 / 实体），
> 每扇窗每帧的代价是"读一个 `AtomicInteger`"；就绪原因发生变化时日志只多一行。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 修复前：同进程日志计数 | `建件失败` **1732 行** / `已接管窗` **0 行** | `真机已验证` |
| 修复后：新进程 11 923 行日志 | `建件失败` **0**、`已接管窗` **0**、`材质预热未就绪` **0**（原因行只在判据变化时打一次） | `真机已验证` |
| `surface gpu status` | `窗5[...GPU=未建足迹=78.665m CPU原因=材质未就绪(PlanetSurfaceScene/Root/PlanetSurface/PlanetSurfaceMaterial)]` | `真机已验证` |
| 帧率收益 | **未归因**：同一机位（15 km）修复前 239.4 ms / 4.1 fps 与修复后 56.6 ms / 15.7 fps 是**两个不同构建**，且同轮清掉了孤儿窗 9001、进程重启过 ⇒ 不能把 4 倍差全部记在本条上 | `未验证` |

> 读这条记录时**不要**把它当成"登陆帧率已修"。近天体带的真正瓶颈是 T2 CPU 光栅
> （见 [`docs/perf/2026-12-11-real-device-near-body-frame-budget.md`](../perf/2026-12-11-real-device-near-body-frame-budget.md)），
> 与本条无关。

## 6. 复测清单（编译后跑）

1. 真机冷启动 → 舱内 → `land 15000 2`。
2. `adb logcat -d --pid $(pidof com.spacetraveler) | grep -c 建件失败` **必须 = 0**。
3. `surface gpu status` 每扇窗必须有 `CPU原因=材质未就绪(...)`（而不是空白 / 只有足迹原因）。
4. **不得**出现 `SURFACE-VIEW: 已接管窗`（策略闸仍然拦着，接管要等 BUG-0343 有安全加载时机）。
5. 帧率不作判据（本轮无法归因）。

## 7. 踩坑教训

- **"先建后判"是最贵的顺序错误**：判据是零成本的状态位，资源创建是平台调用，
  顺序反了就等于把"每帧一次判据"换成"每帧一次建件"。凡是"建完再决定要不要"的代码，
  都该问一句"能不能先判"。
- **"每帧都会走到这里"的分支必须限频 + 零副作用**：这条分支上原本既打了无节流日志
  （1732 行把 logcat 冲掉），又做了平台调用。
- **平台变体要在唯一一处决定**：`if (isEmulator)` 写两份时，判就绪与建件很容易看不同的路径，
  表现是"永远未就绪"，与真的编译失败长得一样。
- 如果只能留一句：**判据放在资源创建之前；判据本身必须零成本。**

## 8. 复现历史

| # | 日期 | 环境 | 触发 | 为什么上次没拦住 |
| --- | --- | --- | --- | --- |
| 1 | 2026-12-11 | 真机 `PB3110MGLB140225B` | 舱内进地球曲壳带（15 km / 200 km） | 首次发现：`show()` 的判就绪逻辑 2026-12-10 引入时就排在网格建件之后，当时验收只看"有没有退回 CPU"，没数平台资源创建次数 |
