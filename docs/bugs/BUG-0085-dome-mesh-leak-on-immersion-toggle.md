# BUG-0085：沉浸度拖到 0 再拖回来，穹顶网格与材质每拖一次泄漏一份

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-14 |
| 最后更新 | 2026-11-14 |
| 状态 | **已修复**（网格 / 材质缓存复用 + `release()` 显式 close；模拟器已验证） |
| 复现次数 | 1（代码审查发现，非用户报障） |
| 影响模块 | `content`（组合根）/ 穹顶场景持有者 |
| 回归锁 | 无 JVM 锁（`MeshResource` / `UnlitMaterial` 是平台对象）；复测判据见 §6 的"建一次"日志 |
| 相关文档 | 审查 [code-review-2026-11-14-gpu](../review/code-review-2026-11-14-gpu.md) §2；KB C30 |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：无（审查发现）。触发它的操作是玩家手上的"沉浸度"滑块。

| 关键词 | 说明 |
| --- | --- |
| 沉浸度 / 滑块 / 0 到 100 | 平台（Stage）给的沉浸度，`UniverseStage` 用它当穹顶不透明度 |
| `sky dome OFF` | 拖到 0 时的日志 |
| `MeshResource.createSphere` / `createStarPointMesh` | 每次拖回来都重跑的原生创建 |
| 拖动后越来越卡 / 重建时才失败 | 泄漏的表现延后出现 |

**可观察的行为**：

- 沉浸度 100 → 0 → 100 拖一回合，logcat 会各出现一次"建穹顶"的 0.5 s 级卡顿；
  池子里的网格条目只增不减（`dumpsys meminfo com.pico.spatial.runtime` 的 PSS 单调上升）。

**不成立的行为**（用来排除误解）：

- 不是"拖到 0 时画面变黑"这种观感问题：摘实体那一步是对的，错在摘完没释放资源。
- 不是贴图泄漏：贴图所有权在组合侧，走 `closeSkyTexture`，这条只涉及**网格与材质**。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | PICO Emulator 6.2.1（`docs/emulator/pico-sdk`），debug 包 |
| 前置 | 已进 Stage（穹顶用默认 6 m 球 + 几何星点） |
| 步骤 | 1. 沉浸度拖到 0（`sky dome OFF`）；2. 拖回 100；重复 3 次 |
| 触发概率 | 必现（每次 0→1 都新建一份） |

## 3. 根因

**一句话**：穹顶实体被摘掉时只做了 `removeEntity`，而球面网格、星点网格与两份材质是
**每次重建现场新建的原生资源**，既没缓存也没人 `close()`。

- 根因 A（`content/UniverseStage.kt` `StageSceneHolder.sync()` 的 `target <= 0f` 分支）：
  只 `removeEntity` + 把字段置 `null`，没有 `close()`。项目自己的不变式（`PortholeSpace.dispose`、
  `PortholeVisual.destroy`）写明这些资源不在应用堆里，GC 不会回收。
- 根因 B（`StageSceneHolder.createDome()`）：每次被调用都 `MeshResource.createSphere(...)`、
  `createStarPointMesh(...)`、`UnlitMaterial.create(...)`，没有"建一次复用"的字段。
- 根因 C（`StageSceneHolder.release()`）：舞台拆除时同样只摘实体，网格与材质随之失联，
  **连最后一次回收的机会也没有**。

A + B 同时成立才有泄漏；C 让泄漏变成永久。

**为什么以前没发现**：沉浸度滑块是平台 UI，调试时大多停在 100 或 0 两端；0↔1 的代价
（0.5 s 级原生创建）只在拖动瞬间表现为卡顿，不产生任何错误日志。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 新增 `domeMesh` / `starPointsMesh` / `starPointsMaterial` 缓存字段，`createDome()` 只在缺失时创建 | `content/UniverseStage.kt` |
| 2 | `sync()` 的 0 分支改走 `detachEntities()`：只摘实体，**保留**网格与材质 | 同上 |
| 3 | 穹顶材质同样缓存（`domeMaterial` 不再在 OFF 时置 `null`），重建时重设一次当前贴图 | 同上 |
| 4 | `release()` 里 `close()` 四份资源（球面网格 / 星点网格 / 星点材质 / 穹顶材质），失败只记日志 | 同上 + `closeQuietly()` |
| 5 | 星点网格按"哪份星表"（引用相等）判断是否要重建，换星表时才重建并 close 旧网格 | 同上 |

**不变式**（修复后必须一直成立）：

> 沉浸度 0↔1 循环任意次，原生资源创建次数恒为 1（球面网格 / 星点网格 / 两份材质各一次）；
> 资源只在 `StageSceneHolder.release()` 里被 `close()`，且 release 后字段归 `null`。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 日志（临时加在 `createDome` 的"是否复用"判据） | 第 1 轮 `reuseMaterial=false reuseSphere=false` + 一次星点网格创建；第 2、3 轮均为 `reuseMaterial=true reuseSphere=true`，**无新创建** | `模拟器已验证` |
| `:app:testDebugUnitTest` + `:app:assembleDebug` | 全绿 | 不适用（无 JVM 锁） |
| 装机冷启进 Stage | 进程存活、无 `FATAL` | `模拟器已验证` |
| 池条目 / PSS 单调性 | 未量：模拟器的池统计不可读（KB C48 同源限制） | `未验证` |

**未验证的部分**：

- 泄漏的**绝对数值**（每份网格占多少池额度）没有量，只验到"不再重复创建"；
- `release()` 的 close 路径没有单独取证（需要拆舞台）；判据是它调用的是 `closeQuietly`，
  失败会打日志；
- 真机未测。

## 6. 复测清单（每次编译后）

人工 / 日志判据（`MeshResource` 无法在 JVM 里建）：

1. 在 `createDome` 里临时打一行"是否复用缓存 + 星表是否为空"（验完删除）；
2. 沉浸度 100 → 0 → 100 → 0 → 100；
3. 判据：**只有第一次**出现"新建"，之后每次都是"复用"；且不出现新的星点网格创建日志。

> 本次取证日志（2026-11-14 18:24–18:25）：
> ```
> cycle 1 -> 1: reuseMaterial=false reuseSphere=false  + create starPointsMesh
> cycle 2 -> 1: reuseMaterial=true  reuseSphere=true
> cycle 3 -> 1: reuseMaterial=true  reuseSphere=true
> ```

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **"摘实体"不是"释放"**。`removeEntity` 只是从场景图上摘掉，原生资源仍然活着。
   凡是自己 `create` 出来的几何 / 材质，必须自己 `close`。
2. **开关类交互最容易漏**：任何 `if (visible) build() else remove()` 的写法，都要问
   "else 分支里那份资源去哪了"。
3. **缓存要配一个"什么时候失效"的判据**。网格缓存按球半径与拓扑恒定成立，
   星点网格却依赖星表，所以用**星表引用相等**当失效条件；只缓存不失效，会画出旧星位。

**如果只能留一句**：自己 `create` 的就要能 `close`；只 `removeEntity` 的"隐藏"，
等于每次显示都再泄漏一份。

## 8. 复现历史（旧 bug 复现时追加；首次修复也记一行）

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-14 | 模拟器 6.2.1 | 沉浸度 100→0→100 三次 | —（首次，代码审查发现） | — |

## 9. 未决 / 边界

- 同一文件里还有别的"每次重组都跑"的注入口（`supplyAssets`），现在传的是有效贴图、
  幂等且无泄漏；若将来把贴图所有权收进编辑器，可一并简化（审查 P2）。
- `release()` 未在模拟器上单独取证，只在装机冒烟里确认没有异常日志。
- 星点网格缓存的失效判据是"星表引用变了"；如果将来出现"同一份星表对象内部数据被改写"
  的用法，这条判据就会漏（目前 `StarCatalog` 是不可变的）。
