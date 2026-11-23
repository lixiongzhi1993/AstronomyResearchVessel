# BUG-0093：`PortholeVisual.destroy()` 先关网格与材质、最后才销毁 root

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-14 |
| 最后更新 | 2026-11-14 |
| 状态 | **已修复**（`root.destroy()` 提前到最前，网格与材质随后关闭） |
| 复现次数 | 1（代码审查发现，静态判据） |
| 影响模块 | `window`（舷窗渲染：窗面 / 边框 / 轮廓线 / 控制点小球） |
| 回归锁 | 无 JVM 锁（`Entity` / `MeshResource` / `Material` 都是平台原生对象）；判据见 §6 |
| 相关文档 | 审查 [code-review-2026-11-14-gpu](../review/code-review-2026-11-14-gpu.md) §9；同形态 [BUG-0091](BUG-0091-starmap-dispose-closes-resources-before-detach.md)、[BUG-0092](BUG-0092-starmap-teardown-never-wired.md)；资源回收口径 [BUG-0085](BUG-0085-dome-mesh-leak-on-immersion-toggle.md) |

## 1. 现象（关键词优先）

> **用户原话**：无（审查发现）。审查时的措辞是"`PortholeVisual.destroy()` 同类顺序"。

| 关键词 | 说明 |
| --- | --- |
| 删窗后残留 / 窗删了还在画 / `PortholeVisual.destroy` | 若真触发，形态是删窗那一帧的花屏或崩溃 |
| 先关资源后销毁实体 / 释放顺序 | 本条缺陷的名字 |
| `face.close` / `band.close` / `outlineLine.close` / `handleMesh.close` / `ownedMaterials` | 被提前关闭的资源 |
| 换墙重建 | `PortholeScene.ensureVisual` 换宿主 / 换墙时会走 `destroy()` 重建 |

**可观察的行为**：

- 修复前 `destroy()` 依次 `face?.close()` → `band?.close()` → `outlineLine?.close()` →
  小球实体 `destroy()` → `handleMesh.close()` → 材质 `close()` → **最后**才 `root.destroy()`；
- 这些网格与材质正是 `root` 子树（窗面 / 边框 / 轮廓线 / 小球）正在使用的资源。

**不成立的行为**（用来排除误解）：

- 不是"资源漏释放"：`destroy()` 已经把网格与材质都关了（那类是 BUG-0085）；
- 不是"没销毁实体"：`root.destroy()` 确实执行，只是排在最后；
- 目前**没有观察到崩溃**：`PortholeScene.destroy()` / `pruneVisuals` 都是在场景帧之间调，
  同栈内没有渲染 —— 这与 BUG-0091 的情况相同，属于**顺序不变式**被破坏，不是已触发的故障。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 任意（缺陷在代码结构里） |
| 前置 | 有一扇舷窗（虚拟或真实） |
| 步骤 | ① 删掉一扇窗（或把窗搬到另一面墙触发 `ensureVisual` 重建）→ ② 重复若干次 |
| 触发概率 | 崩溃：**未观察到**；静态判据：**必现** |

## 3. 根因

- `root` 是窗面 / 边框 / 轮廓线 / 控制点小球的父实体，`root.destroy()` 会连同子树一起销毁。
  把它排在资源 `close()` 之后，等于"资源已释放、实体还挂着引用"。
- 这个函数还有第二重风险：它是**删窗与换墙重建共用的路径**（`ensureVisual` 里换宿主 / 换墙面时
  `existing.destroy()` 之后马上 `PortholeVisual.create`），属于**会反复执行**的路径；
  BUG-0084 的教训就是"顺序错一次，被复制到高频路径上就发作了"。

## 4. 修复

`window/render/PortholeVisual.kt` 的 `destroy()` 重排为三段：

| # | 步骤 | 说明 |
| --- | --- | --- |
| ① | `runCatching { root.destroy() }` | 实体（含子树）先离场 |
| ② | `face` / `band` / `outlineLine` 的 `close()`、小球实体兜底 `destroy()`、`handleMesh.close()` | 网格归还；小球的逐实体销毁保留作兜底（`root.destroy()` 可能已覆盖，重复销毁被 `runCatching` 吞掉） |
| ③ | `ownedMaterials` 逐个 `close()` | 材质最后关（它们已转 global，平台不随实体回收，KB C30） |

**不变式**：

> 舷窗的一切原生资源（网格 / 材质）必须在 `root` 离开场景图**之后**关闭；
> 且 `destroy()` 结束时全部字段置 `null` / `clear()`，重复调用只剩判空。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 符号复查（`close()` 先于 `destroy()` / `removeEntity`） | 修复后全项目 0 处真实反序（命中项均为注释） | `模拟器已验证`（静态） |
| `.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest` | BUILD SUCCESSFUL | 编译级 |
| 删窗 / 换墙 ×10 的冒烟 | **未跑**（本次模拟器空间内容未完成组合，见交接 §14.5） | `未验证` |
| 真机 | 未测 | `未验证` |

**未验证的部分**：

- 修复前后都**没有观察到崩溃或花屏**，所以没有可见差异；
- `root.destroy()` 是否真的**连子树一起销毁**没有单独验证过。本次保留了小球逐实体 `destroy()` 作为兜底，
  所以两种行为下都不会漏实体；但这句平台事实目前只有项目内注释（`ShipAnchorModel`）支持，
  档位是 `未验证`。

## 6. 复测清单（每次编译后）

1. 符号复查（可脚本化）：`rg -n --pcre2 -U "close\(\)[\s\S]{0,400}?(removeEntity|\.destroy\(\))" app/src/main/java`
   —— 命中必须都是注释，或"关的是别人的资源"；
2. 冒烟：进 Stage → 删一扇窗 → 把窗换到另一面墙 → 重复 3 次，判据是**无 `FATAL`、
   无 `PORTHOLE-RENDER: 舷窗 id=… 释放材质失败`、删掉的窗不再出现在任何位置**；
3. 真机再跑一遍第 2 条（模拟器与真机的资源回收时机不同，KB C30）。

## 7. 踩坑教训

1. **同一个不变式会在多个文件里被违反**：BUG-0091、BUG-0092、本条是同一形态的三处。
   只按"某个 dispose 写错了"修，就会漏掉另两处；**要按 `close()` 与 `removeEntity` / `destroy()`
   的先后做全项目符号复查**。
2. **共用路径更危险**：`destroy()` 同时服务"删窗"与"换墙重建"，后者会反复执行。
   审查时看见 `close()` 就要问一句"这函数多久跑一次"。
3. **"没有观察到崩溃"不是"没问题"**：同栈无帧只说明当前调用时机安全，
   不说明这个顺序可以被抄到别处。

**如果只能留一句**：先销毁实体，再关它用过的资源；这条对每个 `destroy()` 都成立。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-14 | 静态审查（未上机） | 读 `PortholeVisual.destroy()` | —（首次记录） | — |

## 9. 未决 / 边界

- **`root.destroy()` 是否销毁子树**未单独验证（见 §5）；若要确认，可写一个孤立用例：
  建父子实体 → `parent.destroy()` → 读 `child` 是否仍可写变换；
- 本次只统一顺序，没有改"哪些资源由谁持有"：`realFaceMaterial` 仍由 `PortholeSpace` 持有、
  不在 `PortholeVisual.destroy()` 关（设计如此）；
- 全项目是否还有"资源 close 之后仍被实体引用"的第三形态（例如先 `removeEntity` 再复用旧实体）
  没有逐模块审；本次只按 `close()` ↔ `removeEntity` / `destroy()` 的先后做了符号复查。
