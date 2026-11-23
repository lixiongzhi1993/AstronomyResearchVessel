# BUG-0092：星图桌的释放路径从未被接线，进出一次 Stage 漏一轮网格 / 贴图（含 18 MB CMB）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-14 |
| 最后更新 | 2026-11-14 |
| 状态 | **已修复**（`PortholeEditorHost.dispose()` 里 cancel `starMapScope` + 调 `starMapHost.dispose()`；背板 / 支臂的网格与材质补上显式 close） |
| 复现次数 | 1（审查发现，符号判据） |
| 影响模块 | `starmap`（星图桌）、`tablet`（编辑器宿主收尾） |
| 回归锁 | 无 JVM 锁（`SpatialViewContent` / `MeshResource` / `TextureResource` 都是平台原生对象）；判据见 §6 |
| 相关文档 | [BUG-0091](BUG-0091-starmap-dispose-closes-resources-before-detach.md)（同一处 `dispose()` 的顺序）、[BUG-0085](BUG-0085-dome-mesh-leak-on-immersion-toggle.md)（同类慢泄漏）、审查 [code-review-2026-11-14-gpu](../review/code-review-2026-11-14-gpu.md) §8.2 |

## 1. 现象（关键词优先）

> **用户原话**：无（审查发现）。修 BUG-0091 的顺序时按符号追调用链查出来的。

| 关键词 | 说明 |
| --- | --- |
| 星图桌资源不释放 / `dispose` 没人调 / `starMapHost.dispose` / 死代码 | 本条缺陷的名字 |
| 进出 Stage 内存单调涨 / 反复开星图桌越来越卡 | 若真触发，形态是这一类的慢增长 |
| `starMapScope` 从不 cancel / 注释说会取消 | 注释与实现对不上 |
| 18 MB / CMB 贴图 / 3000×1500 | 单份最大的资源 |

**可观察的行为**：

- `StarMapSandboxHost.dispose()` 存在且写得挺完整，但**全项目 0 处调用**；
- 它上游的 `StarMapRig.dispose()` 因此也永远不执行（BUG-0091 修的就是这段死代码的顺序）；
- `PortholeEditorHost.dispose()` 释放了 `space` / 平板壳体 / HUD，**没有**释放星图桌，
  也没有 cancel `starMapScope`；
- `PortholeEditorHost.kt` 注释写着"`dispose()` 里跟着 `starMapHost` 一起取消"——**描述的行为不存在**。

**不成立的行为**（用来排除误解）：

- 不是"资源被过早释放"（那是 BUG-0091 / BUG-0084）；本条是**根本不释放**；
- 不是"星图桌还没建就先拆"：`attachContent` / `ensureRig` 在宿主存活期间会建，
  宿主 dispose 之后这些实体仍挂在已死的 `content` 上。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器 / 真机均可（缺陷在调用链上） |
| 前置 | 进过一次 Stage（`PortholeEditorHost` 由 `remember(context)` 构造），星图桌被建出来 |
| 步骤 | ① 进 Stage 并让星图桌出现 → ② 退出 Stage（触发 `DisposableEffect` 的 `editor.dispose()`）→ ③ 重复 10 次 |
| 触发概率 | 必现（每次退出都漏一轮）；"内存是否线性涨"取决于平台是否在销毁 view 时顺带回收，见 §5 |

## 3. 根因

- 根因 A（接线缺失）：`PortholeEditorHost.dispose()` 的收尾清单是手写的，加星图桌时没人回头补。
  于是 `StarMapSandboxHost.dispose()` → `StarMapRig.dispose()` 整条链路成了**死代码**。
- 根因 B（生命周期单位错配）：`PortholeEditorHost` 是 `remember(context)` 造的，
  **每进一次 Stage 就是新实例**；而星图桌的一切资源（点云 / 雾壳 / 飞船标记的网格、
  点与雾的 sprite 贴图、3000×1500 的 CMB 贴图、背板与支臂的网格材质）都挂在这个实例上，
  实例一死引用就丢，原生句柄没人 close。
- 根因 C（宿主 dispose 只清了实体引用）：`StarMapSandboxHost.dispose()` 原来把
  `panelBackplate` / `consoleArm` 置 `null` 就完事，**没有销毁实体、也没 close 它们各自的
  `MeshResource` / `UnlitMaterial`**。即便有人调它，这两份资源照样漏。
- 根因 D（协程作用域）：`starMapScope` 是 `SupervisorJob` 自建作用域，全项目从未 `cancel()`；
  星表解析（1.8 MB / 38 053 行）与 CMB 解码可能把结果交给已死的宿主。

四条**各自独立成立**：A 让 B/C/D 全部触发不了，C/D 是即便接线也会剩的漏。

## 4. 修复

### 4.1 `PortholeEditorHost.dispose()`

在 `space?.dispose()` **之前**插一段（顺序有意义：`rigRoot` 挂在 `content` 下，
必须先摘实体再关资源；`space.dispose()` 之后 `content` 就没了）：

```text
starMapScope.cancel()                       // 先停长跑任务
runCatching { starMapHost.dispose() }       // 再拆星图桌（内部：rig → 背板 → 支臂 → 资源）
space?.dispose()
```

失败会打 `STARMAP: 星图桌释放失败`，不再静默。

### 4.2 `StarMapSandboxHost`

- 新增四个字段记住资源本体：`panelBackplateMesh` / `panelBackplateMaterial` /
  `consoleArmMesh` / `consoleArmMaterial`（实体只是引用，close 需要资源本身）；
- 建背板 / 支臂时顺手写进字段；
- `dispose()` 改为：`removeEntity` → `entity.destroy()` → `mesh.close()` / `material.close()` → 置 `null`，
  与 BUG-0091 同一条顺序不变式。

**不变式**：

> 凡是"不放在 `PortholeSpace` 里、由本模块自己 `create` 的原生资源"，
> 必须在同一个类的 `dispose()` 里有对应的 `close()`，且该 `dispose()` **必须有一个调用点**。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 符号复查（`StarMapSandboxHost.dispose` 的调用点） | 修复前 0 处，修复后 1 处（`PortholeEditorHost.dispose()`） | `模拟器已验证`（静态） |
| `.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest` | BUILD SUCCESSFUL | 编译级 |
| 进出 Stage ×10 的原生内存曲线 | **未跑** | `未验证` |
| 退出 Stage 时日志出现 `STARMAP` 相关告警 | 未跑 | `未验证` |

**未验证的部分**：

- 泄漏的**绝对量**：平台可能在 `space.dispose()` 时连带回收该 view 的 GPU 对象。
  若如此，本条修复的收益主要是"取消长跑任务 + 确定性释放"，而不是"止住线性增长"。
  判据：`adb shell dumpsys meminfo <pkg>` 或 GPU 侧计数，进出 Stage ×10 取斜率；
- 背板带着面板子实体，`destroy()` 会连子树一起销毁。面板实体由平板壳体那边管，
  壳体的 `destroy()` 可能先执行——两处都套了 `runCatching`，但**没有专门造一次"平板先死"的用例**。

## 6. 复测清单（每次编译后）

1. 符号复查：`rg -n "starMapHost\.dispose|starMapScope\.cancel" app/src/main/java`
   —— 命中必须包含 `PortholeEditorHost.dispose()` 一处；
2. 冒烟：进 Stage（星图桌出现）→ 退出 → 重复 3 次，判据是**无 `FATAL`、无
   `STARMAP: 星图桌释放失败` / `面板背板销毁失败` / `桌沿支臂销毁失败`**；
3. 若怀疑内存：进出 ×10，前后 `dumpsys meminfo` 的 Graphics / Native Heap 取差，
   与 BUG-0091 的冒烟合并做一次。

## 7. 踩坑教训

1. **`dispose()` 写了不等于会被调用**。审查释放路径时必须两头查：资源在哪 `create`、
   谁 `close`、中间有没有调用点。只查"有没有 close"会漏掉整整一类。
2. **注释是最容易被相信的假证据**。`PortholeEditorHost.kt` 那句"`dispose()` 里跟着取消"
   读起来像已实现，实际上是意图。**结论要落到符号上**。
3. **`dispose()` 里只置 `null` 等于没释放**：原生资源不在应用堆上，置 `null` 只丢引用。
4. **生命周期单位要写清**：`remember(context)` 造的对象活在"一次 Stage"里，
   任何比它长的缓存（星表、CMB 贴图）都必须自带独立作用域，否则跟着一起死。

**如果只能留一句**：资源的释放路径必须有一个调用点，注释不算。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-14 | 静态审查（模拟器未量） | 追 `StarMapRig.dispose()` 的调用者 | —（首次记录） | — |

## 9. 未决 / 边界

- **星表缓存是否该跨宿主复用**没有定论：注释的意图是"星表比面板 / 场景活得久"（避免场景重建重读 1.8 MB），
  而实现是"跟着宿主死"。现在的修复把 `starMapScope` 一起 cancel，等于选择了"跟宿主走"。
  若以后真要让星表跨 Stage 复用，应该把缓存提到比 `PortholeEditorHost` 更长的作用域（例如 Application 级），
  而不是让 `dispose()` 不 cancel；
- `PortholeVisual.destroy()`（审查 §9）是同类顺序问题，本次未改；
- 没有审 `StarMapRig` 内部是否还有别的"本模块 create 但无处 close"的资源；
  已知 `StarMapRig.dispose()` 覆盖了它自己的六份（BUG-0091）。
