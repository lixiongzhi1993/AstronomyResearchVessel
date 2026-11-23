# BUG-0115：进程级共用的贴图 / 网格没 `toGlobal()`（与 BUG-0112 同型，审计发现）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-16 |
| 最后更新 | 2026-11-16 |
| 状态 | 已修复（预防性） · 待模拟器复跑 |
| 复现次数 | 0（审计发现，尚未观察到现象） |
| 影响模块 | `universe`（`BodyImpostorTexture` / `DeepSkyAtlas` / `StarGlareTexture` / `VoidSkyBackdrop`）、`hud/adapter`（`HudMeshFactory`） |
| 回归锁 | 无 JVM 锁（平台 ECS 生命周期）；判据见 §6 |
| 相关文档 | BUG-0112（本轮已修的主因，同一机制） · BUG-0114（同型预防性修复） · BUG-0084（贴图被 `close()` 后又被用） · 官方 `spatial-sdk_resource-management_overview.md` |

## 1. 现象（本轮尚未观察到，按机制预判）

| 关键词 | 说明 |
| --- | --- |
| HUD 消失 / 面板全黑 / 重启场景后 HUD 不显示 | `cachedUnitQuadMesh` 被关掉后的预期表现 |
| 天体变成黑块 / 圆面不亮 / 只剩加法圆面 | `sharedBodyImpostorTexture` / `sharedBodyDiscTexture` 失效 |
| 深空层贴图不显示 / 星系格变纯色 | `sharedDeepSkyAtlasTexture` 失效 |
| 星点晕圈变成硬边方块 / 星尘拖尾变硬边 | `sharedStarGlareTexture` / `sharedStarDustStreakTexture` 失效 |
| `closed MeshResource` / `closed TextureResource` | 平台抛出的原始异常形态（与 BUG-0112 完全一致） |
| 换房间 / 换场景后才出现 | 触发条件不是"某一次跃迁"，而是**资源的所有持有者都消失过一次** |

**不成立的行为**（用来排除误解）：

- 不是 BUG-0112：星体三层（光球 / 日冕 / 日珥）本轮已经在 `ensureStarResources` 里钉成全局，
  且带 `valid` 自愈；本 bug 说的是**另外五处**进程级缓存。
- 不是"第一次就坏"：只要还有任何一个实体 / 材质持有同一份资源，引用计数就大于 0，
  平台不会关；所以现象一定是"跑过一段（换过场景）之后才开始坏"。

## 2. 复现条件（预判，未实测）

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器 / 真机均可能 |
| 前置 | 至少完成一次**整场景重建**（换房间 / 改画质触发重扫 / 退出重进 Stage），让上一场景的实体与材质全部释放 |
| 步骤 | 1. 进 Stage → 2. 让 HUD 与天体 impostor 都出现过 → 3. 触发一次场景重建 → 4. 再看 HUD / 天体圆面 |
| 触发概率 | 100%（按引用计数语义），但只在"缓存与使用它的材质不同寿命"时可见 |

## 3. 根因

**一句话**：这五处缓存是**进程级**的（跨场景、跨 Stage 复用），但它们交给平台的资源**没有
`toGlobal()`**；平台按引用计数释放 —— 最后一个持有它的实体或材质消失时，平台把资源关掉，
而 Kotlin 侧的缓存字段还指着那份已关闭的资源，于是下一次使用直接撞 `closed …Resource`。

逐处（都在本轮审计里核对过：都没有 `toGlobal()`，也没有 `valid` 兜底）：

| # | 缓存 | 定义位置 | 交给谁 | 谁会让它掉到 0 |
| --- | --- | --- | --- | --- |
| A | `cachedUnitQuadMesh` | `hud/adapter/HudMeshFactory.kt:38` | 每块 HUD 面板的 `ModelEntity` | HUD 重建 / 换场景时面板实体销毁 |
| B | `cachedBodyImpostorTexture` | `universe/BodyImpostorTexture.kt:87` | 天体圆面材质（`setBaseColorTexture`） | 离开行星系 / 换场景时材质 `close()` |
| C | `cachedBodyDiscTexture` | `universe/BodyImpostorTexture.kt:282` | 实体圆面材质 | 同上 |
| D | `cachedDeepSkyAtlasTexture` | `universe/DeepSkyAtlas.kt:179` | 每扇窗的深空层材质 | 场景重建时层实体被销毁 |
| E | `cachedStarGlareTexture` / `cachedStarDustStreakTexture` | `universe/StarGlareTexture.kt:88` / `:147` | 恒星光斑材质 / 星尘材质 | 同上 |
| F | `cachedVoidSkyTexture` | `universe/VoidSkyBackdrop.kt:46` | `replaceSkyTexture(...)` 挂到球面材质上 | 换场景时球面材质随实体释放 |

机制依据（与 BUG-0112 同一条官方结论）：官方 `resource-management` 写明「实体通过
`ModelComponent` 持有材质与模型的引用计数，销毁时自动释放」「材质被释放时，它挂着的贴图也被释放」。
BUG-0112 已在模拟器上把这个机制实测出来（`closed MeshResource` 6520 次），
本 bug 是同一机制在**另外五处缓存**上的残留。

**为什么以前没发现**：这五处缓存都没有 `valid` 判断，即使真的坏了，报错也会被
`runCatching` 吞成一行 `Log.w`（"创建失败 / 换贴图失败"），现象表现为"某层没了"而不是崩溃。

## 4. 修复（预防性，2026-11-16）

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 六份资源建好即 `toGlobal()`，并在取用时加 `?.takeIf { it.valid }` 兜底重建 | `HudMeshFactory.kt` / `BodyImpostorTexture.kt`（两张） / `DeepSkyAtlas.kt` / `StarGlareTexture.kt`（两张） / `VoidSkyBackdrop.kt` |
| 2 | 注释写清"进程级共用 ⇒ 不许任何路径 `close()`"，与 BUG-0112 的记账纪律一致 | 各缓存字段 |

**不变式**：

> 凡是**跨场景复用**的贴图与网格，一律 `toGlobal()`；此后只有进程结束（或明确的
> 全量释放函数）能关它，**任何材质 / 实体释放路径都不允许把它带走**。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 编译 | `:app:compileDebugKotlin` 通过 | JVM |
| 全量单测 | `:app:testDebugUnitTest` 通过（见 §6） | JVM |
| 现象复现 | **未复现**（审计发现，没有先复现再修） | `未验证` |
| 修复后换场景复跑 | **未做**（本轮没起模拟器换房间） | `未验证` |

**未验证的部分**：

- 五处缓存是否真的会在"换场景"时被平台关掉 —— 未在设备上取证（本轮只做了机制推理 + 代码审查）。
- `toGlobal()` 之后这些资源的常驻显存增量未测（合计 < 1 MB，但未实测）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest
```

人工 / 日志判据（无法 JVM 化）：

- `rg "closed (Mesh|Texture)Resource"` 必须**为空**。
- 连续做三次"换房间 → 回 Stage"，HUD 面板与天体圆面每次都要出现（不能只在第一次出现）。
- `rg "转全局资源失败"` 必须**为空**（`toGlobal()` 自己失败就说明资源已经不可用）。

## 7. 踩坑教训

1. **"进程级缓存"和"平台引用计数"是两个寿命模型，混用就有 bug**。写缓存时先问：
   这份资源归谁？如果它会被交给随时可能销毁的实体 / 材质，就必须 `toGlobal()`。
2. **BUG-0112 的教训没有一次性执行完**。当时只修了星体三层，`§9` 已写明"其它缓存未逐个复核"，
   本轮就是把这笔账补上 —— 这类"同型风险清单"应该在修主因的同一轮扫完，而不是留给下一个人。
3. **`runCatching` + 一行日志会把"永久坏"伪装成"这次没建出来"**。新加缓存时同时加 `valid` 判断，
   成本是一个属性读。

**如果只能留一句**：进程级缓存的资源必须在创建时就 `toGlobal()`，否则第一个消费者的死亡会把它带走。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-16 | —（审计） | 预判：整场景重建后 | BUG-0112 只修了星体三层，`§9` 把其余缓存列为"后续审计项" | 审计补上五处 |

## 9. 未决 / 边界

- 本轮只处理"进程级缓存"这一类。**实例级**缓存（`StarMapRig` / `NavSphereRig` / `GalaxyModelRig` 等
  自己持有并在 `dispose()` 里关的资源）不受影响：它们的寿命与 rig 一致，且释放点唯一。
- 若后续要把这些贴图在换档时主动释放（省显存），必须同时清缓存字段，
  否则又会回到本 bug 的形态。
