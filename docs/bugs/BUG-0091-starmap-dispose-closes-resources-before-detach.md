# BUG-0091：`StarMapRig.dispose()` 先关原生资源、后摘实体，同一函数里两种释放顺序并存

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-14 |
| 最后更新 | 2026-11-14 |
| 状态 | **已修复**（顺序统一 + 关完置 null；静态复查 0 处反序） |
| 复现次数 | 1（代码审查发现，静态判据） |
| 影响模块 | `starmap`（星图桌运行时装置） |
| 回归锁 | 无 JVM 锁（`Entity` / `MeshResource` / `TextureResource` 都是平台原生对象，JVM 单测造不出来）；判据见 §6（符号复查 + 开合冒烟） |
| 相关文档 | 审查 [code-review-2026-11-14-gpu](../review/code-review-2026-11-14-gpu.md) §8；同类 [BUG-0084](BUG-0084-sky-texture-closed-then-resupplied.md)、[BUG-0085](BUG-0085-dome-mesh-leak-on-immersion-toggle.md) |

## 1. 现象（关键词优先）

> **用户原话**：无（审查发现）。审查时的措辞是"`dispose()` 的释放顺序反了"。

| 关键词 | 说明 |
| --- | --- |
| 释放顺序反了 / 先关后摘 / `dispose` 顺序 | 本次缺陷的名字 |
| `StarMapRig.dispose` / `removeEntity(rigRoot)` / `dotSpriteTexture` / `fogSpriteTexture` / `fogMesh` | 出问题的符号 |
| 星图关掉再打开闪退 / 关星图后花屏 | 若真触发，形态是这一类的偶发崩溃或残留图形 |
| 同一函数两种顺序 | 判定"不是有意为之"的依据 |

**可观察的行为**：

- 修复前 `StarMapRig.dispose()` 里，`dotSpriteTexture` / `fogSpriteTexture` / `fogMesh`
  在 `content.removeEntity(rigRoot)` **之前**被 `close()`；
- 同一函数的另外三份资源（`dotsMesh` / `shipMesh` / `cmbTexture`）却在 `removeEntity` **之后**被 close。

**不成立的行为**（用来排除误解）：

- 不是"资源没释放"（那类问题见 BUG-0085，是慢泄漏；本条是**释放过早**，方向相反）；
- 不是"`dispose()` 没被调用"：星图桌销毁路径确实会走到它；
- 当前调用栈里**没有插入帧**，所以本条在模拟器上**尚未观察到崩溃**（见 §5 档位）。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 任意（缺陷在代码结构里，不依赖设备） |
| 前置 | 构造过星图桌（`StarMapSandboxHost` → `StarMapRig`），并触发一次 `dispose()` |
| 步骤 | ① 打开星图桌 → ② 关闭星图桌（或退出 Stage 触发组合根收尾）→ ③ 反复若干次 |
| 触发概率 | 崩溃：**未观察到**（同栈无帧）；静态判据：**必现**（读代码即可判定） |

## 3. 根因

- 根因 A（结构）：`rigRoot` 的所有子实体（点云 / 雾壳 / 瞄准圈 / 飞船标记 / CMB 平面）
  引用着这六份原生资源。**资源被 close 之后，绑在场景图上的实体仍持有指向它们的句柄**。
  原生资源不在应用堆上、GC 不会回收也不会替我们兜底，所以"句柄指向已释放内存"这件事
  只能靠**调用顺序**避免。
- 根因 B（可抄性）：同一函数里存在两套顺序，读者会照最近的写法抄。项目里真正跨帧的路径
  （`PortholeScene.removeUniverseWorld`、`UniverseStage.release`）都写成"先摘实体 / 通知实现方清引用，
  再 close"，所以这两处反序迟早会被复制到一个**有帧在跑**的路径上。BUG-0084 就是这么踩的
  （天球贴图先 close、又被重新登记上窗）。
- 根因 C（幂等性）：`close()` 之后字段不置 `null`，第二次 `dispose()` 会对已关句柄再 close 一遍，
  靠 `runCatching` 吞掉异常——出问题时日志里什么也看不到。

三个根因**各自独立成立**：A 是本条的实质风险，B 是它会被扩散的原因，C 让故障静默。

## 4. 修复

`app/src/main/java/com/spacetraveler/starmap/adapter/StarMapRig.kt` 的 `dispose()` 重排为：

| # | 步骤 | 说明 |
| --- | --- | --- |
| ① | 取消 `cmbJob` / `tableLoadJob` / `fillJob` | 先停写入者，避免释放后仍往这些资源写数据 |
| ② | `buildQueue.clear()` | 丢弃未上车的构件，避免下一次 tick 用已关资源建实体 |
| ③ | `content.removeEntity(rigRoot)` | **实体先离场**：此后场景图上没有任何句柄指向下面的资源 |
| ④ | 依次 close 并置 `null`：`dotSpriteTexture`、`fogSpriteTexture`、`fogMesh`、`dotsMesh`、`shipMesh`、`cmbTexture` | 关完全部字段为 null，重复调用只剩判空 |

**不变式**（写成可断言的一句话）：

> 任何持有原生资源的实现，`close()` 必须发生在它的实体离开场景图**之后**；
> 且 `close()` 之后必须把字段置 `null`，使释放路径幂等。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 符号复查（`close()` 出现在 `removeEntity` 之前） | 修复前 1 处（本条），修复后 **0 处** | `模拟器已验证`（静态） |
| `.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest` | BUILD SUCCESSFUL | 编译级 |
| 星图开合 ×5 的进程内存 / 日志 | 未跑 | `未验证` |
| 真机 | 未测 | `未验证` |

**未验证的部分**：

- 修复前后都**没有观察到崩溃或花屏**，所以"修好了什么"没有可见差异（这是不变式统一，不是症状修复）；
- 没有量"反复开合星图桌的内存曲线"（星图桌在模拟器里可用，但房间扫描本次 `PAUSED`，
  构造路径不稳定）。

## 6. 复测清单（每次编译后）

1. 符号复查（可脚本化）：`rg -n --pcre2 -U "close\(\)[\s\S]{0,400}?removeEntity" app/src/main/java`
   —— 命中必须是注释或"关的是别人的资源"，不允许是同一个 `dispose()` 里的反序；
2. 人眼 / 日志冒烟：打开星图桌 → 关掉 → 重复 5 次，判据是**无 `FATAL`、无 `IllegalStateException`
   且最后一次关掉后画面不留星图残影**；
3. 改这张桌子的释放路径时，先读本记录 §4 的不变式，再抄 `PortholeScene.removeUniverseWorld` 的顺序。

## 7. 踩坑教训

1. **释放顺序不是风格问题**：原生资源被实体引用时，`close()` 越早，窗口越大。
   同栈无帧只是"这次没炸"，不是"这样写安全"。
2. **一个函数里两种写法 = 一定要统一**。出现两种顺序，说明写的时候就没定过规矩；
   定规矩时应该抄项目里**跨帧那条路径**的写法，而不是就近抄。
3. **`runCatching` 会把二次释放变成静默**。关完置 `null` 比吞异常便宜，也让"到底谁关的"可读。

**如果只能留一句**：实体先离场，资源再关闭；关完置 `null`。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-14 | 静态审查（模拟器未触发） | 读 `StarMapRig.dispose()` | —（首次记录） | — |

## 9. 未决 / 边界

- **`StarMapRig.dispose()` 目前没有任何调用者**（2026-11-14 符号复查：`rig?.dispose()` 只在
  `StarMapSandboxHost.dispose()` 里，而 `StarMapSandboxHost.dispose()` 全项目 0 处调用；
  `PortholeEditorHost.dispose()` 也没调它，`starMapScope` 从未取消）。
  所以本条修复的是**不变式**，今天不改画面、不改内存曲线；"星图桌资源没人关"另立记录处理，
  见审查 §8.2；
- `PortholeVisual.destroy()`（审查 §9）是**同一形态**，本次未改；
- 是否要给"实体 → 资源"的持有关系加一个统一的 `NativeResourceOwner` 工具，让顺序由类型保证，
  没有定论；若要，应该等第二个实现出现再抽（见 `modular-decoupling.mdc` 第六节）。
