# BUG-0027：删掉一扇舷窗后，世界引用还挂在池子里（每帧给死实体写变换）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-04 |
| 最后更新 | 2026-11-04 |
| 状态 | 已修复 · 待模拟器 |
| 复现次数 | 1 |
| 影响模块 | `window/render`（`PortholeScene`）· `universe`（`PortholeSpace`）· `navsphere/adapter`（`NavSpherePortalLayer`） |
| 回归锁 | 无 JVM 锁（需要 ECS `Entity` 生命周期，见 §5）；用 `nav status` 的挂载窗数 + 日志判据复测 |
| 相关文档 | [code-review-2026-11-04b.md](../review/code-review-2026-11-04b.md) §1.4 |

## 1. 现象

> **审查发现**（用户未报，2026-11-04 自查）：删窗 / 换墙重建舷窗之后，导航球"挂载窗数"只增不减。

| 关键词 | 说明 |
| --- | --- |
| 删窗后还在 / 窗数不对 / 挂载窗数只增不减 / 幽灵窗 | 表现 |
| `removePorthole` / `removeUniverseWorld` / `removeWorld` / `undecorate` / `detach` | 代码路径 |
| `PORTHOLE-SPACE` / `runCatching` 吞异常 | 日志形态 |

**可观察的行为**：

- 删掉一扇舷窗（或换墙后重建），`nav status` 的"已挂 N 扇窗"比实际窗数多。
- `PortholeSpace` 的 `skyRigs` / `universeWorlds` / `dustEntities` 里留着已 `removeEntity` 的世界根，
  `applyDustField` / `applySkyOrientation` / `maintainSkyLayers` 每帧继续给它写变换。
- 异常被 `runCatching` 吞掉，日志里**没有**报错。

**不成立的行为**：

- 不是"窗没删掉"：房间里确实看不到那扇窗，平台侧 `removeEntity` 已执行。
- 不是内存泄漏的"实体泄漏"：实体本身已释放，泄漏的是**本类持有的引用**。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器 / 真机（需要 ECS 生命周期） |
| 前置 | 已开至少两扇舷窗；`nav portal on`（窗外侧镜像开启）时更明显 |
| 步骤 | 1. 记下 `nav status` 的挂载窗数 2. 用编辑器删掉一扇窗（或换墙重建） 3. 再看 `nav status` |
| 触发概率 | 必现 |

## 3. 根因

**一句话**：注册路径存在、注销路径缺失 —— 建世有 `createUniverseWorld` / `attach`，
拆世只有整场 `clear()`，没有单扇窗的对称接口。

- 根因 A（路径：`window/render/RealPortholeUniverse` / `PortholeScene.removeUniverseWorld`）：
  接口里只有 `createWorldAt`，删窗时渲染层删了实体，但没有通知 `PortholeSpace` 摘引用。
- 根因 B（路径：`universe/UniverseWorldDecorator`）：原来是一个 `fun interface`（只有 `decorate`），
  结构上**不可能**注册注销行为。
- 根因 C（路径：`navsphere/adapter/NavSpherePortalLayer`）：`mirrors` 按世界根索引，
  没有 `detach(world)` 的调用方，也就没人摘。
- A / B / C 三条各自独立地造成同一类现象（不同池子里的陈旧引用）。

**为什么以前没发现**：表里的引用只被"整场重启"清过；单扇窗的增删是编辑器里的常规操作，
异常被 `runCatching` 吞掉，画面也不会立刻坏（死实体只是不再被绘制）。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | `RealPortholeUniverse` 新增 `fun removeWorld(world: Entity)`（默认实现空，兼容既有实现） | `window/render/RealPortholeUniverse.kt` |
| 2 | 删世界时先通知宇宙层再删实体 | `window/render/PortholeScene.kt:removeUniverseWorld` |
| 3 | `PortholeSpace.removeUniverseWorld(world)`：摘 `skyRigs`（含 `dustEntities` 里的星尘）、`universeWorlds`，并回调 `worldDecorator.undecorate` | `universe/PortholeSpace.kt` |
| 4 | `UniverseWorldDecorator` 从 `fun interface` 改成 `interface`，新增 `fun undecorate(world: Entity) = Unit` | `universe/UniverseWorldDecorator.kt` |
| 5 | `StarPortholeUniverse.removeWorld` 转调 `space.removeUniverseWorld` | `tablet/PortholeEditorHost.kt` |
| 6 | 导航球窗外侧镜像的装饰器同时实现 `decorate`（`attach`）与 `undecorate`（`detach`），三处注册点统一走 `navPortalDecorator(layer)` | 同上 |

**不变式**：

> 任一时刻，`PortholeSpace.skyRigs` / `universeWorlds` / `dustEntities` 与
> `NavSpherePortalLayer.mirrors` 里的每个世界根，都必须仍被场景持有；
> 删掉一扇窗之后，这些表里不得留下它的世界根。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 编译 + 全量单测 | 124 套件 0 失败（本路径无单测覆盖） | `未验证` |
| 代码审查（三条注销路径逐一核对） | 建 / 拆两向对称 | `未验证` |

**未验证的部分**：

- 模拟器端到端：删一扇窗后 `nav status` 的挂载窗数递减；连续删 / 建 10 次不增长。
- 每帧写死实体的告警是否真的消失（当前被 `runCatching` 吞，日志判据要临时打开）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest
```

模拟器判据（`nav portal on` 下最敏感）：

1. 开 3 扇窗 ⇒ `nav status` 挂载窗数 = 3；删 1 扇 ⇒ 2；再删 ⇒ 1。
2. 换墙重建（删 + 建）循环 10 次，挂载窗数不单调增长。
3. 删窗之后 `STAR-DUST` / `PORTHOLE-SPACE` 日志里不再出现指向已删世界的信息。

## 7. 踩坑教训

1. **只测"建"不测"拆"是资产池的通用漏洞**：`runCatching` 把"给死实体写变换"的异常吞掉，
   于是错得悄无声息。
2. **`fun interface` 会让"注销"在类型上无法表达**。当某件东西需要成对的生命周期时，
   接口必须一开始就有两向方法（哪怕默认实现是空的）。
3. 注册点散在三处（场景重建 / 建层 / `nav portal on|off`）时，一定要抽成一个构造器函数，
   否则下次加注销又只改一处。

**如果只能留一句**：有 `attach` 就必须有 `detach`，且必须写在同一个接口里。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-04 | 代码审查 | 删窗 / 换墙重建 | —（首次） | — |

## 9. 未决 / 边界

- `PortholeSpace.clear()`（整场重建）不逐个回调 `undecorate`：此时装饰器会被
  `setWorldDecorator(null)` 注销并 `layer.render(null)`，两条路径不会重复清理。
- 共享网格 / 贴图**不**在 `removeUniverseWorld` 里释放（下一扇窗还要用，见 KB C30 的池子）。
