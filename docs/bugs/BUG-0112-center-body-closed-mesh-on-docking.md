# BUG-0112：跃迁停靠到行星系，窗外**没有中央天体**（日志刷 `closed MeshResource`）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-16 |
| 最后更新 | 2026-11-16 |
| 状态 | 已修复 · 待模拟器人眼 |
| 复现次数 | 1 |
| 影响模块 | `universe`（`PortholeSpace`）、`star/adapter`（`StarLayer`） |
| 回归锁 | 无 JVM 锁（要平台 ECS 生命周期）；判据见 §6 |
| 相关文档 | 官方 `spatial-sdk_resource-management_overview.md`（§"资源被提前释放"）；BUG-0004（同为"中心天体消失"，成因不同）；BUG-0030（同一类 `closed …` 报错） |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「当前跃迁停靠位置(某行星系)没有出现中央天体」

| 关键词 | 说明 |
| --- | --- |
| 没有中央天体 / 没有太阳 / 窗外空的 | 用户描述 |
| `中心天体实体建立失败（第 6520 次）` | 台架日志计数（同一行按 20 次取模汇总，实际次数更大） |
| `You can't construct ModelComponent with a closed MeshResource` | 平台异常原文 |
| `窗数=0` | `中心天体球已装上 … 窗数=0`：建了但没有一扇窗装上 |
| `starPhotosphereMesh` / `starCoronaMesh` / `starProminenceMesh` | 缓存字段名 |

**可观察的行为**：

- 跃迁停在某个行星系（本次是虚拟黑洞系统），舷窗里只有天球与星空，**看不见恒星/黑洞圆面**。
- 落库日志持续出现 `中心天体实体建立失败（第 N 次） -> IllegalArgumentException: You can't
  construct ModelComponent with a closed MeshResource`，N 一路涨到 6520 且没有停。
- 同一行日志里 `窗数=0`，说明 `worldRigs.forEach` 的六个窗**每一个**都抛了异常。

**不成立的行为**（用来排除误解）：

- 不是"没算到中心天体"：同一帧日志带 `天体=` 与视直径，方向与类型都对。
- 不是"资源池拒绝"（KB C30）：那样报的是 `NO_MEMORY` / `ResourceErrorCode`，而且第一次失败之后
  指数退避会停在 `resources == null` 分支，不会连续 6520 次。
- 不是"Impostor 也没了"：失败分支会 `showBodyImpostors`，纸板在，只是真球不在。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（`adb logcat` 取证） |
| 前置 | 走过至少一次**换中心天体**（前一颗星 → 这一颗黑洞），即 `ensureStarResources` 重建过表面 |
| 步骤 | 1. 起模拟器 → 2. 进 Stage → 3. 跃迁到行星系（或 `sky body` 类调试指令切换中央天体）→ 4. 看舷窗 |
| 触发概率 | 偶发（取决于旧实体什么时候被 GC / 平台什么时候把引用计数降到 0） |

## 3. 根因

**一句话**：中心天体三层的网格与贴图是**全场景共用的一份缓存**，却**没有 `toGlobal()`**；
平台按引用计数释放资源，旧实体一没，这份缓存就被关掉，之后每次挂载都撞 `closed MeshResource`，
而缓存不清 ⇒ 永久失败。

展开（路径：`universe/PortholeSpace.kt:ensureStarResources` / `star/adapter/StarLayer.kt:attachStarLayer`）：

- **根因 A（主因，资源生命周期）**：
  `starPhotosphereMesh` / `starCoronaMesh` / `starProminenceMesh` 与三张贴图是六个字段级缓存，
  **跨窗、跨星体复用**。而平台的生命周期规则是（官方 `resource-management` 原文）：
  「实体通过 `ModelComponent` 持有材质与模型的引用计数，销毁时自动释放」；
  「材质被释放时，它挂着的贴图也被释放」。`attachStarLayer` 每次**新建三份材质**，
  网格直接挂在新建实体上 ⇒ 旧实体一消失（`detach()` 只 `removeChild`，随后靠 GC），
  网格与材质、以及材质挂着的贴图就被平台关掉，`valid == false`。
  缓存成员却还指着这六份资源 ⇒ 下一次 `ModelEntity(mesh = …)` 立刻抛
  `closed MeshResource`。缓存字段非 null 所以**永远不会重建**，这就是 6520 次同样的失败。
- **根因 B（放大器，重试没有退避）**：
  `updateCruiseSkyBodies` 的判据是「这一帧没有真球」⇒ `showCenterBodySphere(displayLead)`。
  失败后 `rig.star` 依旧为 null ⇒ 判据下一帧仍然成立 ⇒ 每帧重试，日志与帧时间双爆。
  `logLayerBuildFailure` 只做了日志取模，没有做**调用**节流。
- **根因 C（不确定性来源）**：
  `StarLayerEntities.detach()` 只 `removeChild`，释放交给 GC ⇒ 同一段逻辑"有时坏有时不坏"，
  这件事本身让 bug 看起来像"偶尔"。

三条各自的作用：A 单独就能造成现象（且是永久性的）；B 只放大日志与开销；C 决定"什么时候"。

**为什么以前没发现**：`valid` 从来没被读过，异常被 `runCatching` 吞成本行日志；
而 `窗数=0` 那一行与失败行交错出现，很容易被读成"某一帧没装上"而不是"永久失败"。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 六份共享资源建好即 `toGlobal()`（新增 `persistStarResource`），平台不再回收；释放责任收拢到 `releaseStarResources` 一处 | `PortholeSpace.ensureStarResources` |
| 2 | 复用前先看 `valid`：缓存里任何一份已被关掉 → `detachStarLayer()` + `releaseStarResources()` 后重建（兜底自愈，不再是永久坏） | `PortholeSpace.starResourceCacheIsClosed` |
| 3 | `star/dapter` 的 `detach()` 改成"摘下来 + `destroy()`"，让三份**本层私有**材质确定性释放，不再等 GC | `star/adapter/StarLayer.kt:detach` |
| 4 | 建失败 / 一扇窗都没装上时按 1→2→4→8 s 退避重试（新增 `scheduleStarLayerRetry` / `resetStarLayerRetry`），退避期间保留 impostor 纸板 | `PortholeSpace.showCenterBodySphere` |

**不变式**：

> 中心天体三层共用资源一旦建成，除了 `releaseStarResources()` **不允许**任何路径把它关掉；
> 且任何时刻 `ensureStarResources()` 返回的六份资源都必须 `valid == true`。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `adb logcat` 取证（修复前） | `中心天体实体建立失败（第 6520 次）` + `窗数=0` + `closed MeshResource`，可稳定复读 | `模拟器已验证`（现象） |
| 官方文档对照 | 生命周期与 `toGlobal()` 语义与代码推断一致（`Resource.valid` / `toGlobal()` / `close()` 三条都有原文） | — |
| 编译 + 全量单测 | 通过（见 §6） | JVM |
| 修复后重跑同一航段 | **未做**（本轮没起模拟器跑跃迁） | `未验证` |
| **2026-11-16 模拟器复跑** | `arrival` 到站 + 换了两颗不同的中央天体（`…-2X1D2` 恒星 → `…-SGBCN` 恒星）：两次各打一行 `中心天体球已装上 … 窗数=1`（本场景只有 1 扇窗），全程 `rg "中心天体实体建立失败"` 与 `rg "closed MeshResource"` **均为 0 条** | `模拟器已验证`（日志判据） |

**未验证的部分**：

- 修复后"跃迁停靠到行星系能看到中央天体"没有重新截图取证。
- 反方向（恒星 → 黑洞 → 中子星 连续切换）的材质泄漏有没有消净，未测。
- `toGlobal()` 之后六份资源的常驻显存（光球网格 + 2 张 4 MB / 1 张 1 MB 贴图）对内存水位的影响未测。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest
```

人工 / 日志判据（无法 JVM 化）：

- 启动后 `rg "中心天体实体建立失败"` 必须**为空**；出现即未修好。
- `rg "中心天体球已装上"` 的每一行 `窗数=` 必须等于当前窗数（不再是 0）。
- 换一次中央天体（恒星 → 黑洞）后再看第一行与第二行：仍应满足上面两条。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **"共用一份资源"与"资源跟着实体活"是互斥的前提**。缓存共享资源就必须 `toGlobal()`，
   否则第一个消费者的死亡会把缓存带走 —— 这一条在 BUG-0030（`PortalMaterial`）已经踩过一次，
   只是当时只修了那一处，没有回头审"还有哪些跨实体共用的资源没钉"。
2. **`valid` 是要读的**。`runCatching` + 一行日志会把"永久坏"伪装成"这一帧没装上"。
   凡是有缓存字段的资源，复用前都该有一次 `valid` 判断（成本是一个属性读）。
3. **失败重试必须退避**。"条件不成立就再来一次"在没有退避时会变成每帧一次；
   本项目已因此刷出过 6520 行同一日志。
4. **不要用 GC 的时机当资源释放机制**。同一段代码"有时坏有时不坏"，根因往往就是它。

**如果只能留一句**：跨实体共用的网格 / 贴图建成即 `toGlobal()`，并且只在一个地方 `close()`。

## 8. 复现历史（旧 bug 复现时追加；首次修复也记一行）

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-16 | 模拟器 | 跃迁停在行星系 / 切换中央天体后 | —（首次） | — |

## 9. 未决 / 边界

- 本轮只审了星体三层的缓存。其它跨实体共用的缓存（`bodyImpostorMesh`、`warpBeaconMesh`、
  `starGlareMesh`、`voidGalaxyMesh`、`orbitGroupMeshes`、`planetProxyMeshes`、`surfaceViewQuadMesh`）
  原则相同：**只要它们的实体可能被销毁后重建，就必须 `toGlobal()` 或重建缓存**。
  2026-11-16 复核结论：`planetProxyMeshes` 已按此修复（BUG-0114）；其余几个是 `PortholeSpace` 的
  实例字段、寿命与 `PortholeSpace` 一致，且只在 `dispose()` 一处 `close()` 后立刻置 `null`
  ⇒ 不存在"缓存活着、资源已关"的窗口，无需 `toGlobal()`。
  **进程级**（跨 `PortholeSpace` 实例、跨场景）的那一批已在 BUG-0115 里统一钉成全局资源。
- 星体材质仍然是"每次挂载新建三份"，靠 `destroy()` 释放。若后续要复用（减少 0.5–1 s 的搭建），
  必须同样 `toGlobal()` 并在 `releaseStarResources` 里关。
