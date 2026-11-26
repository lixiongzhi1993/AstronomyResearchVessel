# BUG-0210：星图光点层可以不出现，而且之后永远不回来

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-27 |
| 最后更新 | 2026-11-27 |
| 状态 | **已修复 · 模拟器已验证**（补建出口 + 空云记账 + 诊断文案） |
| 复现次数 | **1**（同一现象独立报告 1 次；测试中同时命中 3 个可观察形态，见 §1） |
| 影响模块 | `starmap`（`StarMapRig` / `StarMapSandboxHost` / `StarMapPointCloud` / `StarMapDotSize`） |
| 回归锁 | `StarMapRebuildGateTest`（8 例）· `StarMapPointCloudTest.低质量群开局一个点都画不出放大后必须画出` |
| 相关文档 | [`docs/review/loop1-audit-2026-11-27.md`](../review/loop1-audit-2026-11-27.md) A1/A2/A3 · [`docs/design/navigation.md`](../design/navigation.md) §2.4 |

## 1. 现象（关键词优先，写用户原话）

| 关键词 | 说明 |
| --- | --- |
| `点云=未建` | `starmap status` 的读数；放大到任何层级都不变 |
| `开局点云为空，星图没有光点层` | 旧日志串（已删） |
| `没有这一层「dots」` | `starmap layer dots off` 的误报，且同一句里又把 `dots` 列为支持 |
| `队列剩=0 件` | 建件队列已经空了，说明不是"还在排队" |
| 光点层 / 光点云 / 星星点 / 星图没有星星 | 玩家会说的同义词 |

**可观察的行为**（同一安装包、模拟器）：

- 冷启后 `starmap status` 可能出现 `点云=未建`，并且**之后无论怎么放大都不出现**（`starmap view 0.02` 也不出现）。
- 此时 `starmap layer dots off` 回 `没有这一层「dots」（支持 table / ring / tier / dots / shell / ship / waypoints）` ——
  报错文本自相矛盾，把排查引到"层名解析"上。
- 另一种状态（点云已建）：`点云=(0.00, 0.00, 0.00) 缩放=1.0000 可见=false`，这是**正确**的
  ——开局微波背景壳不透明，内部按设计不画（[`navigation.md`](../design/navigation.md) §2.4 第 214 行）。

**不成立的行为**：

- 不是"壳挡住了光点"：壳已经半透明 / 隐藏时（`壳不透明度=0.00`）读数仍是 `未建`。
- 不是"还在建"：`队列剩=0 件`、日志里也没有任何后续建件。
- 不是"根实体没挂"：`starmap layer table/ring/shell` 都正常，错的只有 `dots` 这一层。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器 6.2.1 / SDK 6.2.8（debug 包） |
| 前置 | 冷启动进 Stage（`--ez com.spacetraveler.extra.OPEN_STAGE true`），等星表就绪 |
| 步骤 | 1. `starmap status` 看 `点云=`；2. `starmap view 0.02`；3. 再 `starmap status` |
| 触发概率 | 偶发（取决于开局那一次抽样里有没有"够亮"的群），但**一旦命中就是永久** |

**可复现的机制**（不必等运气）：

- 开局视半径 `17 370 Mpc ⇒ zoom = 1.0`；`StarMapDotSize.pixels(1.0, grade)` 只在 `grade = 1.0` 时 ≥ 1 px。
- `universeCloud` 先用哈希从 38 053 个群里抽 800 个（`UNIVERSE_DOT_BUDGET`），再逐点判像素。
- 抽中的 800 个若都不在最高档 ⇒ `pending.count == 0` ⇒ `EMPTY_CLOUD` ⇒ `buildDotMeshModel` 返回 `null`。
- 验证时用了一次临时改动，把开局那次强制落空（`STARMAP-TEMP: 强制开局光点层为空`），
  复现出完全相同的 `点云=未建` + `starmap layer dots` 误报，随后验证补建（见 §5）。

## 3. 根因

**一句话**：光点层只有"替换"出口、没有"创建"出口 —— 创建失败/为空之后，重建判据被 `dotsMesh == null` 短路。

- 根因 A（`starmap/adapter/StarMapRig.kt:maybeRebuild`）：第一行 `if (dotsMesh == null) return`。
  于是"没有网格"被当成"不用重建"，而创建动作只存在于 `buildAll()` 的一次性 `enqueueDots()`。
- 根因 B（`starmap/adapter/StarMapRig.kt:enqueueDots` 旧实现）：云为空时只 `Log.w` 一行，不建实体、不安排重试。
- 根因 C（`StarMapRig.kt:applyDots` 旧实现）：替换算出来是空云时**不记账**（不写 `buildZoom / builtFillRevision` 等），
  下一帧仍判"内容变了"⇒ 每过一个上传闸门就白跑一次后台生成；同时让审计很难区分"空"与"没建"。
- 根因 D（`StarMapRig.debugSetLayerVisible` + `StarMapSandboxHost`）：返回 `Boolean` 混合了
  "层名不认识"与"实体没建出来"，后者被打印成"没有这一层"。

**为什么以前没发现**：`starmap status` 只说"未建"，没有任何一条判据区分
"空云（允许）"、"建件失败"、"层名不认识"；而画面上的后果（桌上没有光点）与开局壳不透明（本来就是暗的）难以区分。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 新增纯类型 `StarMapRebuildSignature` + `starMapSignature` / `starMapNeedsRebuild`（创建与替换共用一份判据） | `starmap/StarMapRebuildGate.kt`（新） |
| 2 | `maybeRebuild`：还没有网格时走 `requestDotsCreate`（取景变了才补建、与建件闸门同档 2.5 s、队列非空先等） | `StarMapRig.kt` |
| 3 | `createDotsLayer`：开局与补建共用一个创建实现；空云/建件失败/材质失败三条出口都写签名并打日志 | `StarMapRig.kt` |
| 4 | `applyDots`：空云也写签名，止住"每闸门重建一次" | `StarMapRig.kt` |
| 5 | `debugKnowsLayer` 区分"层名不认识"与"层还没建"，并按层给不同提示 | `StarMapRig.kt` / `StarMapSandboxHost.kt` |
| 6 | `starmap layer` 的参数缺失提示补上 `waypoints`（原先漏了，与实际支持不符） | `debug/command/DebugCommandParser.kt` |

**不变式**：

> 光点层的可见性只由"当前取景能否画出至少一个点"决定；**任何时刻**只要取景变化到能画出点，
> 最迟 `StarMapBuildPacer.CREATE_INTERVAL_NANOS`（2.5 s）内必须存在 `dotsEntity`。
> 并且同一份取景签名上不得重复发起生成。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM · `StarMapRebuildGateTest` | 8 例全绿；`built == null` ⇒ 需要重建；放大 4 倍 / 示踪版本变化 / 跨层级 ⇒ 需要重建；同一取景 / 5% 焦点漂移 ⇒ 不重建 | JVM 已验证 |
| JVM · `StarMapPointCloudTest` | 低质量群在开局视半径下 `count == 0`，放大 4 倍后 `count == 1` —— 空云合法，但必须能补建 | JVM 已验证 |
| 模拟器 · 强制落空后放大 | `STARMAP: 光点层还没建，按当前取景补建（GALAXY，视半径 65 kly）` → 2.6 s 后 `光点层建好 245 点 / 980 顶点`、`建件 光点云（补建） 耗时 118 ms`；`starmap status` 的 `点云=` 变成实体且 `可见=true` | 模拟器已验证 |
| 模拟器 · 正常冷启 | `STARMAP: 光点层建好 2746 点 / 10984 顶点（CLUSTER_REGION，视半径 56.65 Gly）`；不再有"开局点云为空" | 模拟器已验证 |
| 模拟器 · 诊断 | `starmap layer tier off` → `沙盘层 tier 还没建出来（这一层存在，只是当前没有实体；等建件队列排到它）` | 模拟器已验证 |
| 全量单测 | 432 类 / 4 152 例 / 0 失败 / 1 skipped（性能粗筛按设计 skip） | JVM 已验证 |

**未验证的部分**：

- 真机（点云建件耗时、补建是否会与建件队列抢帧）。
- 人为让 `MeshResource.createWithMeshModel` 抛异常的那条出口（只做了代码路径，未在设备上命中）。
- A2"空云不重复重建"只有 JVM 判据与代码路径，未在模拟器上造出稳定空云取景。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.starmap.*"
```

日志判据（进 Stage 后）：

- 正常冷启必须有 `STARMAP: 光点层建好 <N> 点`，且 **N > 0**。
- 若出现 `STARMAP: 光点层为空（…）`，随后 `starmap view 0.2` 必须出现 `光点层还没建，按当前取景补建` + `光点层建好`。
- `starmap layer dots off` 在实体未建时**不得**再打印"没有这一层"。

## 7. 踩坑教训

1. **"空结果"和"没有结果"必须分开记账**。旧代码把 `dotsMesh == null` 当成"没有内容"，实际上它同时意味着"还没建"。
2. **一次性创建 + 只能替换的缓存，等于没有恢复路径**。只要创建可能合法地失败／为空，就必须有同一条路径的补建出口。
3. **诊断文案也是一种契约**。`没有这一层` 把一个建件问题说成解析问题，直接浪费了一轮排查。
4. 抽取纯函数（签名 + 判据）之后，"永不出现"变成了一条 8 例的 JVM 断言，不再依赖看屏幕。

**如果只能留一句**：把"还没有"与"算出来是空"写进同一个签名，判据就只有一处，恢复路径不可能再漏。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-27 | 模拟器 6.2.1 | 冷启后开局那次点云为空（低质量群全被像素下限筛掉） | —（首次） | — |

## 9. 未决 / 边界

- 真机上"开局第一次创建"的耗时与补建是否会踩输入窗口，未测。
- 若星表整体为空（`catalogUnavailable`），补建会按"取景变化"反复尝试；当前只有一条 `Log.i`，没有退避上限。
  真出现这条路径时再决定是否加"连续 N 次失败后停止"。
