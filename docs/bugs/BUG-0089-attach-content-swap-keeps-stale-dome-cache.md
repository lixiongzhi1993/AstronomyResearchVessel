# BUG-0089：换 `SpatialViewContent` 实例后穹顶缓存不失效，`sync()` 早退导致穹顶永不出现

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-14 |
| 最后更新 | 2026-11-14 |
| 状态 | **已修复（防御性）**：换实例即摘旧实体 + 作废 `appliedOpacity`；模拟器已验重建路径，触发条件未观察到 |
| 复现次数 | 0（代码审查提出，模拟器**未观察到**触发条件） |
| 影响模块 | `content`（组合根）/ 穹顶场景持有者 |
| 回归锁 | 无 JVM 锁（`SpatialViewContent` 是平台类型，JVM 构造不出来）；判据见 §6 |
| 相关文档 | 审查 [code-review-2026-11-14-gpu](../review/code-review-2026-11-14-gpu.md) §6 / §6.1 |

## 1. 现象（关键词优先）

> **用户原话**：无（审查发现，尚未有人报过）。

| 关键词 | 说明 |
| --- | --- |
| 穹顶不出现 / 星空只在房间外 | 修复前若命中，表现是"沉浸度拉到满也没有银河带" |
| `sky dome OFF` 之后再没有 `sky dome opacity=` | 日志上最直接的形态：只有 OFF，没有建 |
| 换容器 / content lambda 重跑 | `SpatialView` 的 content lambda 每次重组都会跑（实测启动阶段跑 2 次） |
| `appliedOpacity` | 早退判据 `if (target == appliedOpacity) return` |

**可观察的行为**（命中时）：
- 新的 `SpatialViewContent` 里没有任何实体，但 `appliedOpacity` 仍等于目标值，
  `sync()` 在 `if (target == appliedOpacity) return` 处直接返回；
- 直到用户拖动一次沉浸度滑块、改变目标值，穹顶才补建出来。

**不成立的行为**（用来排除误解）：
- 不是"贴图没加载"：`starTexture` 有值才走到 `sync()`，日志里会先有 `HOME-SKY: 已加载母星系天球`；
- 不是"实体被 close 了"：网关是 `appliedOpacity` 早退，`dome != null` 也成立（旧容器里的那个）。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | PICO Emulator 6.2.1，debug 包 |
| 前置 | 已进 Stage，沉浸度 > 0（穹顶已建） |
| 步骤 | 让平台在一个**新的** `SpatialViewContent` 实例上重跑 content lambda |
| 触发概率 | **未知**。本次多次重组实测 `SpatialViewContent` 身份哈希恒为同一个，**未观察到** |

**结论**：这是"平台契约没写死"的防御性缺陷，不是已复现的线上故障。

## 3. 根因

- 根因 A（`content/UniverseStage.kt` `StageSceneHolder.attach(content)`）：
  只写 `this.content = content`，不清 `appliedOpacity`，也不清 `dome` / `starPoints` 引用。
- 根因 B（`sync()`）：`if (target == appliedOpacity) return` 是无条件早退，它假设
  "`appliedOpacity` 相等 ⇒ 实体已经在这个容器里"，而这个假设只在容器不变时成立。

A 与 B 合起来才有症状；单独任一条都不成立。

## 4. 修复

```kotlin
fun attach(content: SpatialViewContent) {
    if (this.content !== content) {
        // 旧容器若还活着，不摘就会两边各画一份
        this.content?.let { previous -> detachEntities(previous) }
        appliedOpacity = -1f
    }
    this.content = content
    ...
}
```

| 决策 | 理由 |
| --- | --- |
| 先 `detachEntities(旧容器)` | 实体是挂在容器上的；换了容器还留着引用，若平台保留旧容器就会画两份 |
| 不清 `domeMesh` / `domeMaterial` / `starPointsMesh` | 这些是**独立于容器**的原生资源，重建时复用，不 close（同 BUG-0085） |
| 不清 `appliedEyeAnchorM` | 球心是 Stage 坐标下的世界位置，与容器无关；新穹顶建好时 `createDome()` 会照它摆位 |
| 用引用比较 `!==` 而不是 `!=` | 需要的是"同一实例"语义；`SpatialViewContent` 没实现值相等 |

**不变式**：

> 任意时刻 `appliedOpacity` 非负 ⇒ `dome` 所在的容器就是这个 `content`；
> 容器换了，`appliedOpacity` 必为 `-1`。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 临时把判据改成"恒为 true"（强制每次 `attach` 都当换容器）+ 驱动把不透明度 0.6→0.7 | 第二次 `attach` 时日志 `dome=true` → 摘旧实体 → `sync()` 重建 → `sky dome opacity=0.7`；无 `FATAL`；`DomeStarPoints` 每次重建只出现一次（无叠加） | `模拟器已验证` |
| 恢复判据后装机冷启进 Stage | `sky dome OFF`，行为与修复前一致 | `模拟器已验证` |
| `:app:assembleDebug` + `:app:testDebugUnitTest` | 全绿 | 不适用（无 JVM 锁） |
| 平台是否**真会**换实例 | 多次重组 `SpatialViewContent` 身份哈希不变 | `模拟器已验证`（结论：当前平台复用实例） |
| 真机 | 未测 | `未验证` |

本次取证日志（2026-11-14 18:52–18:53）：

```text
18:52:56.531  TEMP-0089 driver opacity=0.6
18:53:04.326  TEMP-0089 attach changed=true dome=false
18:53:04.446  sky dome opacity=0.6
18:53:04.531  TEMP-0089 driver opacity=0.7
18:53:10.274  TEMP-0089 attach changed=true dome=true     ← 旧容器里已有穹顶
18:53:10.282  sky dome opacity=0.7                       ← 摘掉后在新容器重建
```

## 6. 复测清单（每次编译后）

JVM 无法表达（`SpatialViewContent` / `MeshResource` 都是平台对象），因此用日志判据：

1. 临时把 `attach()` 的判据改成 `if (true)`，并在 `detachEntities()` 里打一行"摘了几个实体"；
2. 驱动（或手拖）把沉浸度改两次（0.6 → 0.7）；
3. 判据：第二次 `attach` 日志必须是"进 attach 时 `dome=true`"，随后出现一条
   `sky dome opacity=0.7`，且 `DomeStarPoints` 的 `Entity set name` 每个容器周期只出现一次；
4. 验完把判据改回 `!==`，重新装机确认 `sky dome OFF` 正常。

## 7. 踩坑教训

1. **缓存字段的失效条件要跟"所有者"绑定**。`appliedOpacity` 记录的是"容器里已有一个这样的实体"，
   容器换了它就过期；把它当纯数值缓存就会漏。
2. **平台没写死的契约，代码要能自愈**。`SpatialViewContent` 是否复用实例，SDK 没有承诺；
   依赖"平台总是复用"属于隐式假设，成本为零的自愈分支应该写。
3. **作废缓存和释放资源是两件事**。这里只该作废引用与判据，**不能**close 网格 / 材质 ——
   它们是跨容器的，close 了下次重建就要多 0.5 s（BUG-0085 的代价）。

**如果只能留一句**：缓存里存的是"容器里的东西"，容器换了，缓存就过期。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 0 | 2026-11-14 | 模拟器 6.2.1 | 代码审查提出 | —（首次记录，触发条件未观察到） | — |

## 9. 未决 / 边界

- 触发条件（平台给新 `SpatialViewContent`）**没有**复现过；如果平台永远复用实例，这条修复
  在生产上等于死代码，但成本是每次 `attach` 一次引用比较。
- 若平台将来会在**同一进程内换容器**，`release()` 是否会被先调用也未核实；若不调用，
  旧容器上的实体靠本修复摘掉，网格 / 材质继续复用，行为正确。
- 真机未测。
