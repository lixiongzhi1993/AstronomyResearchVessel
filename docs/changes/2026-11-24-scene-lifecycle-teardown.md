# 修改报告：舷窗场景的生命周期收尾（监听成对 / 旧场景销毁 / 旧 space 释放）

- 日期：2026-11-24
- 触发：自查（缺口审查 #34 收口，`P4-D4`）
- 影响面：设计（无行为口径变化，只有资源与订阅生命周期）· 代码（`window/session`、`window/render`、`window/editing`、`tablet`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 缺陷修复 | `PortholeScene.attach` 只 `addListener`，没有摘除路径；`destroy()` 全项目 0 处调用 | 订阅抽成 `PortholeRegistrySubscription`（`subscribe` 幂等 / 换表先摘旧 / `detach` 幂等）；`PortholeScene.detach()` 单独可用，`destroy()` 内部先摘监听再销毁实体 | 审查 #34；重复监听会让旧场景在同一 `content` 上再建一遍窗 |
| 2 | 缺陷修复 | `PortholeEditorState.init` 直接 `addListener`，匿名 lambda 无法摘除；每次重建场景都新建一个状态 | 监听提成字段并在 `init` 注册；新增 `detach()`（幂等） | 审查 #34 同一形态：每重扫一次多一个闭包 + 一份已拆面板的 Compose 状态 |
| 3 | 缺陷修复 | 组合根重建场景时直接 `scene = newScene`、`this.space = space`，旧场景与旧 `PortholeSpace` 只丢引用 | 重建前按「旧场景 `destroy()` → 旧 `space.dispose()` → 旧面板 `detach()`」收尾，再建新的 | KB C30（池子在系统服务里，GC 管不到）；旧场景的宇宙世界挂在旧 space 里，顺序不能反 |
| 4 | 缺陷修复 | `dispose()` 只关 `space`，不销毁 `scene`、不摘面板监听 | `dispose()` 先 `scene.destroy()` + `state.detach()`，再 `space.dispose()` | 拆舞台是唯一必经收尾点，漏一次就是永久监听 |
| 5 | 可观测性 | 注册表没有读监听数的入口，缺口只能靠猜 | `PortholeRegistry.listenerCount`；`porthole list` 末尾增 `监听=N`（正常恒 3） | 判据必须能指到一个数 |
| 6 | 计划状态 | `P4-D4` 未完成；审查 #34 记为现状 | 两处都标已完成，`routeRunner` 一项说明为旧账 | 见 §2.5 |

## 2. 每条变更的展开

### 2.1 注册表订阅抽成成对类型（变更 1）

- **原来的设计**：`PortholeScene.attach(registry)` 里 `registry.addListener { snapshot -> sync(snapshot) }`，
  注释写着"幂等：同一个注册表重复调用只订阅一次"，**但这句话只在同一个实例内成立**。
  场景随房间重扫 / 画质切换被重建（`PortholeEditorHost.sync()` 新建 `PortholeScene`），
  旧实例谁也拿不到它注册的那个 lambda，`PortholeRegistry.removeListener` 永远摘不掉它。
- **新的设计**：
  - 新增 `window/session/PortholeRegistrySubscription.kt`：持有一个 lambda 引用与注册表引用，
    `subscribe(registry)` 幂等且换表先 `detach()`，`detach()` 幂等。
  - `PortholeScene` 用这个类型订阅；新增 `detach()`；`destroy()` 第一句就是 `detach()`。
- **为什么改**：旧场景仍然收到快照 → 在同一个 `content` 上把窗**再建一遍**（窗画两遍），
  实体树与宇宙世界无人销毁，原生网格持续占用；监听数随重建次数线性增长。
- **影响**：`PortholeScene.attach` 的调用方式不变（组合根仍只 `attach(registry)`），
  但组合根**必须**销毁旧场景 —— 这一条在变更 3 落地。
- **抽出来的收益**：`PortholeRegistry` 是纯 Kotlin，订阅是 lambda，
  所以"监听不增长"能写成 JVM 单测（`PortholeRegistrySubscriptionTest`），不必等模拟器。

### 2.2 面板状态也成对摘监听（变更 2）

- **原来的设计**：`PortholeEditorState.init { registry.addListener { ... } }`，匿名 lambda。
- **新的设计**：lambda 提成 `registryListener` 字段，`init` 用它注册，新增 `detach()`。
- **为什么改**：每次重建场景都 `PortholeEditorState(...)` 造新的，旧状态继续收快照，
  并且握着旧面板的 `records` / `editingId` 等 Compose 状态；同属 #34 的泄漏形态。
- **影响**：组合根在重建与 `dispose()` 时调用 `detach()`；面板行为不变。

### 2.3 重建场景前的收尾顺序（变更 3）

- **原来的设计**：`sync()` 在房间重扫 / 画质切换时重建整条场景链，
  直接覆盖 `scene` 与 `space` 字段。
- **新的设计**：在 `val newState = PortholeEditorState(...)` 之前插入收尾：

  ```kotlin
  scene?.destroy()      // 先摘监听并销毁实体（宇宙世界还挂在旧 space 里）
  space?.dispose()      // 再关四份共用网格 / 材质（KB C30）
  state?.detach()       // 面板状态的那条监听
  ```

- **为什么这个顺序**：`PortholeScene.destroy()` 会对每扇真实窗 `removeUniverseWorld(id)`，
  宇宙世界属于旧 `PortholeSpace`；先关 space 会操作已释放的实体。
- **影响**：每次重建多一次 `dispose()` 的耗时（关网格），但换来的是"重建 N 次不涨资源"。
  日志新增一行 `PORTHOLE-SCENE: 重建场景（旧场景 / 旧 space / 旧面板状态已释放）注册表监听=N`。

### 2.4 `dispose()` 收尾（变更 4）

- **原来的设计**：`dispose()` 里只有 `space?.dispose()`，`scene` 与 `state` 直接丢弃。
- **新的设计**：`scene.destroy()` → `state.detach()` → `space.dispose()`，然后字段清空。
- **为什么改**：`dispose()` 是拆舞台的唯一必经点；漏掉这里，即使重建路径修好，
  进出一次 Stage 仍会留下一个订阅者与一份场景实体。

### 2.5 「`dispose()` 不清 `routeRunner`」这一项是旧账

审查 #34 的原文包含「宿主 `dispose()` 不清 `routeRunner`」。核对当前代码：
字段已改名为 `routeDirector`，`dispose()` 里早已是

```kotlin
routeDirector?.stop()
routeDirector = null
```

所以这一条**在本次改动之前就已经成立**，本轮只是复核并记录，没有额外改动。
`RouteRunner.stop()` 只重置阶段，不持有协程或线程，因此不存在"停了但还活着"的 runner。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/porthole-editor.md` | §9 模块表增 `PortholeRegistrySubscription`；§11 验证表增模拟器 / JVM 两行 |
| `docs/plans/2026-11-22-gap-closure-plan.md` | `P4-D4` 标 ✅ 并写判据与证据；§6 覆盖表 #34 行补结论 |
| `docs/review/module-gap-audit-2026-11-22.md` | #34 行改为已收口，记录字段改名与旧账说明 |
| `docs/changes/README.md` | 增本报告一行 |
| `docs/handover/handoff-2026-11-24.md` | 更新本轮完成项与下一步 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `porthole list` 冷启动基线 | `监听=3`（持久化 / 面板 / 场景各 1） | 模拟器已验证 |
| `room retry` ×3 后 `porthole list` | 每次 `监听=3`，不增长；`#1 REAL` 窗仍在原墙、Portal=开 | 模拟器已验证 |
| `room demo` → `room retry` 后 `porthole list` | `监听=3`；演示房间窗 id=3，回真实房间恢复 id=1 | 模拟器已验证 |
| 重建日志 | `注册表监听=1`（旧场景 / 旧 space / 旧面板状态已释放后只剩持久化项） | 模拟器已验证 |
| 重复建窗判据 | 每次重建只出现一条 `建窗排队 本次入队=1`（若旧场景仍订阅，会看到两条 / 已建成计数错乱） | 模拟器已验证 |
| `porthole side` 重建后 | `窗=1 距窗面=4.03 m 判定=房间侧 显示=星空 Portal=开` | 模拟器已验证 |
| `PortholeRegistrySubscriptionTest` | 6 例：订阅一次 / 同表重复订阅不叠 / 换表先摘旧 / detach 幂等 / 脱开后无回调 / 10 次重建后恒 1 | JVM 已验证 |
| `PortholeEditorStateTest` | 新增 1 例：`detach()` 后 `listenerCount` 回 0 且不再镜像注册表 | JVM 已验证 |
| 全量单测 | 354 套 / **3389 例 / 0 失败 / 1 skipped** | JVM 已验证 |
| 真机 | 未跑（本轮无平台 API 变化，但 `space.dispose()` 进入重建路径属新时序） | 未验证 |

## 5. 未覆盖的 / 待观察

1. **真机未验**：`space.dispose()` 现在会在房间重扫时执行。模拟器上重扫后的画面、
   窗体与星空都正常（`porthole side` + 截图），但真机的 GPU 资源释放时序未测。
2. **进出 Stage 未做自动化计数**：本轮用 `room retry` / `room demo` 制造重建（同一宿主内），
   没有反复拆 / 建整个 Stage 去数监听。`dispose()` 的收尾是同一套 API，但判据未实测。
3. **旧 `StarDustRig` 等未逐一审计**：它们自身不持有网格（只是数据 + 每帧把内容塞进当前
   `space`），重建时被替换掉没有资源泄漏，但本次没有为它们写锁。
4. **审查 #34 的行号引用已过期**（`PortholeScene.kt:230-238` / `PortholeEditorHost.kt:4889-4905`）：
   那段代码早已移位；本次按行为而不是行号收口。

## 6. 没覆盖的（明确不做）

- 不改"场景重建的触发条件"（房间重扫、画质切换）；本轮只做收尾，不优化触发频率。
- 不给 `PortholeRegistry` 加弱引用 / 自动清理：订阅成对是调用方责任，
  自动回收会掩盖"忘了 detach"的缺陷，反而难查。

## 7. 未决问题

- 无。若后续引入第二类订阅者（例如新的 UI 面板），它也必须走 `PortholeRegistrySubscription`，
  否则监听数这条判据会被稀释。这一点写进本报告作为约定。
