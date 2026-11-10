# BUG-0050：窗全删再建之后，一降档星点就整体消失（日志仍说"限额"）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-07 |
| 最后更新 | 2026-11-07 |
| 状态 | 已修复 · 待模拟器人眼 |
| 复现次数 | 1（架构审查发现，尚未被用户报告） |
| 影响模块 | `universe`（`PortholeSpace` / `SharedUniverseWorld`） |
| 回归锁 | 无 JVM 锁（缺陷在"实体是否还活着"这一层，需要 ECS 生命周期）；判据见 §6 |
| 相关文档 | `docs/architecture/ADR-0017-tiered-activity-rendering.md` §6.5.3 |

## 1. 现象（关键词优先）

| 关键词 | 说明 |
| --- | --- |
| `lightStarPoints` | 轻量档星点实体 |
| 世界内容档=LIGHT（星点=限额） | 日志声称已切到限额层 |
| 删光窗再建 | 触发条件 |
| 星点整体消失 / 窗外一颗星都没有 | 观察结果 |
| `setEntityVisible` 静默失败 | 无异常、无警告 |

**可观察的行为**：

- 把 6 扇舷窗全删掉（`openWindowCount` 归 0，世界被拆），再新建窗；
- 之后进入外周状态 1 s 以上，日志打 `世界内容档=LIGHT（星点=限额 晕圈=关）`；
- 但窗外**没有星点**（银河带贴图还在）。

**不成立的行为**：

- 不是"轻量网格没建好"（那会走 `全量（轻量网格未就绪）` 分支，星点仍然可见）；
- 不是晕圈误关（晕圈是独立的层）；
- 不是星表被抑制（虚空档会在日志里另打一行）。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器 / 真机（与渲染环境无关，是引用生命周期） |
| 前置 | 开注视分区（`prepareLightStarPoints` 会预建轻量网格）、能进入 `LIGHT` 档 |
| 步骤 | 1. 建窗 → 看到星点 2. 删光全部窗 3. 再建窗 4. 让所有窗进外周并等满 1 s |
| 触发概率 | 必现（只要经过"世界拆掉再重建"） |

## 3. 根因

**一句话**：世界级实体引用挂在 `PortholeSpace` 上而不是世界上，世界拆了引用还在。

- 根因 A（`PortholeSpace.lightStarPoints`）：字段是 `private var lightStarPoints: Entity?`，
  与 `sharedWorld` / `skyRigs` 平级。`removeUniverseWorld()` 在引用计数归零时把
  `sharedWorld` 置 null（实体由渲染层删除），但**没有清这个字段**。
- 根因 B（`applyWorldContentTier`）：它拿 `lightStarPoints != null` 当"轻量层已就绪"。
  世界重建后字段仍非空 ⇒ 判成"就绪" ⇒ 把全量星点隐藏、去点亮**已销毁的实体**。
  `setEntityVisible` 对已回收实体不抛异常，所以没有任何告警。
- 两条必须同时成立才出现该现象（只有 A 时下一次 attach 会覆盖引用）。

**为什么以前没发现**：只在"删光窗 → 重建窗 → 又降档"这条时序上暴露；日志判据
（`星点=限额`）恰好在这一刻**是对的**——它描述的是意图，不是结果。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 把 `lightStarPoints` 挪到 `SharedUniverseWorld`（世界级状态），`SkyRig` 只做代理 | `PortholeSpace.kt`：`SharedUniverseWorld.lightStarPoints` / `SkyRig.lightStarPoints` |
| 2 | 删掉 `PortholeSpace` 上的类级字段；`attachSkyLayers` / `prepareLightStarPoints` / `dispose` 全部改走世界级引用 | `PortholeSpace.kt` |
| 3 | `attachSkyLayers` 挂上新层后立刻 `applyWorldContentTier()` 收敛可见性 | `PortholeSpace.kt` |

**不变式**：

> 任何引用"世界内实体"的字段，都必须挂在 `SharedUniverseWorld` 上；
> 世界被拆掉（`openWindowCount → 0`）之后，不存在任何还指向该世界实体的字段。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 编译 | `.\gradlew.bat :app:compileDebugKotlin` 通过 | `模拟器已验证`（JVM） |
| 单测 | `.\gradlew.bat :app:testDebugUnitTest` 1412 例全绿 | `模拟器已验证`（JVM） |
| 端到端（删光窗 → 重建 → 降档） | **未跑**：需要人眼确认"限额档仍有星点" | `未验证` |

**未验证的部分**：

- 模拟器上"删光 6 扇窗 → 重建 → `force b` 等 1 s"的完整链路（判据见 §6）；
- 真机行为（预期相同，缺陷与设备无关）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest
```

人工 / 日志判据（无法 JVM 化）：

1. 删光全部舷窗（平板里逐扇删）→ logcat 出现 `共享世界已无窗口引用`；
2. 重建窗 → 出现 `分帧补图层 轻量星点 建成 挂到 1 处`；
3. `render tier force b` 等 1 s → 日志 `世界内容档=LIGHT（星点=限额 晕圈=关）`，
   且**人眼能看到星点**（这是本 bug 的唯一真判据）；
4. `render tier force auto` → 下一帧 `世界内容档=FULL（星点=全量 晕圈=开）`，星点不变稀。

## 7. 踩坑教训

1. **世界级状态必须和世界同生共死**。共享世界重构时把 3 个层挪到了 `SharedUniverseWorld`，
   唯独"按需建的轻量星点"留在外面——正好是最晚加入、最容易忘的那一个。
2. **日志描述的是意图，不是结果**。`星点=限额` 在缺陷存在时仍然打印，因为它读的是
   判定结果而不是实体状态。这类日志只能当"决策轨迹"，不能当验收判据。

**如果只能留一句**：给实体引用找"主人"时，按**生命周期**而不是按"哪个类先建它"。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-07 | 代码审查 | 删光窗 → 重建 → 降档 | —（首次） | — |

## 9. 未决 / 边界

- 没有给"世界级引用"加静态约束（例如禁止 `PortholeSpace` 出现 `Entity?` 字段）——
  目前靠注释与 ADR §10 的约定，属于可改进项（结构化修复方向：把世界级层统一成
  `SharedUniverseWorld` 的一个 `layers` 映射）。
- `dispose()` 里已不再需要手工清该字段（世界对象整体丢弃）。
