# BUG-0084：换画质后窗外天空变黑（旧贴图被释放又被交回编辑器）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-14 |
| 最后更新 | 2026-12-17 |
| 状态 | 入口守卫生效，疾驰档回落仍有失效引用。贴图所有权与画面待复核 |
| 复现次数 | 历史 2 次。下述告警与黑窗复现分别计数 |
| 影响模块 | `content`（组合根）/ `tablet`（编辑器宿主）/ `universe`（舷窗场景）/ 天空贴图所有权 |
| 回归锁 | 暂无 JVM 锁（`TextureResource` 是平台对象）；复测判据见 §6 的日志哈希比对 |
| 相关文档 | 审查 [code-review-2026-11-14-gpu](../review/code-review-2026-11-14-gpu.md) §1；KB C30 / C50 |

## 1. 现象（关键词优先，写用户原话）

| 关键词 | 说明 |
| --- | --- |
| 换画质后天空黑 | 2K ⇄ 4K 切过一次之后 |
| 窗外全黑 / 只剩星点 | 银河带没了，星点层可能还在 |
| `stageAssets.skyTexture` / `supplyAssets` / `closeSkyTexture` | 涉及的三处代码 |
| `TextureResource` 释放后使用 | 平台可能报贴图错误或静默画黑 |
| `You can't setBaseColorTexture with a closed TextureResource` | 第 2 次复现时的现场报错原文 |

**可观察的行为**：

- 设置里切换星空画质 → 界面发生一次重组（例如拖动平台沉浸度滑块）→ 之后任何导致
  舷窗场景重建的操作（换房间、重新扫描）→ 窗外银河带消失，只剩星点 / 黑底。
- 第 2 次复现的形态不同：**不做任何画质切换**，真实跃迁升到 `JUMP_GROUP` 后降档
  （`JUMP_SECTOR → JUMP_STELLAR`）也命中同一条约束，`replaceSkyTexture` 被平台拒绝。

**不成立的行为**（用来排除误解）：

- 不是"换画质当场就黑"：当场画面正常，切换链路自己是有序的（先绑新图再关旧图）。
- 不是"贴图资源池被吃满"：`NO_MEMORY` 会有明确日志，本条没有。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | PICO Emulator 6.2.1（`docs/emulator/pico-sdk`），debug 包 |
| 前置（第 1 次） | 已存画质 4K（首帧即加载 4096×2048） |
| 步骤（第 1 次） | 1. 进 Stage；2. 换到 2K（触发一次真实的换贴图）；3. 让 `UniverseStage` 重组一次；4. 让舷窗场景重建 |
| 步骤（第 2 次） | 1. 进 Stage（1 扇窗）；2. 调试指令触发一次完整跃迁；3. 升到 `JUMP_GROUP` 后降档到 `JUMP_STELLAR` |
| 触发概率 | 第 1 次必现（3 与 4 都可控时）；第 2 次偶发（取决于贴图在此之前是否已被关过） |

## 3. 根因

**一句话**：旧天空贴图被 `close()` 之后，`StageAssets.skyTexture` 仍指向它，
而 `content` lambda 每次重组都会把这张**已释放**的贴图重新 `supplyAssets` 回编辑器。

- 根因 A（`content/UniverseStage.kt:193` + `:272`）：`StageAssets.skyTexture` 是 `val`，
  换档成功后 `closeSkyTexture(previousTexture)` 关掉的正是它最初持有的那张，但没有替换引用。
- 根因 B（`content/UniverseStage.kt:338-343` + `tablet/PortholeEditorHost.kt:1269`）：
  `content` lambda **每次重组都重跑**（代码自己的注释写明），里面无条件
  `editor.supplyAssets(stageAssets.skyTexture, …)`，而 `supplyAssets` 无条件覆盖 `texture` 字段。
- 根因 C（`:3021`）：下一次场景重建 `PortholeSpace(content, texture, …)` 用的就是被覆盖后的死贴图。

A + B 必须同时成立才把字段污染；C 只是把污染变现。当场不崩是因为
`PortholeEditorHost.sync()` 在 `appliedSource == scan.source` 时提前返回（`:2915`），
**这不是保护，只是把问题推迟**。

**为什么以前没发现**：换画质与场景重建是两条不相邻的路径，中间隔着一次"看似无害"的重组；
日志里也没有贴图身份，肉眼只能看到"某天窗外的银河带没了"。

第 2 次复现暴露的是同一条约束的**第三个出口**：`PortholeEditorHost.applySkyProfileNow`
的"回落母星系档"分支（`texture?.let { space.replaceSkyTexture(it) }`）直接假设字段里的贴图一定有效。
第 1 次修的不变式（"`close()` 之后同步换引用"）只在**换画质**那条路径上被执行了，
而**档位回落**这条路径没有对应的换引用动作 —— 一旦贴图在别处被关，这里就绑死图。

## 4. 修复

> **2026-11-14 已按建议 1 修复**（用户选定"最小改动"）。同时在 `content` lambda 里补了第 4 条根因。
> **2026-11-16 因第 2 次复现补了入口守卫**（§4.3）。

### 4.1 根因 D（修复时一并发现，与 A/B 同源）

`content` lambda 每次重组都会重跑，里面无条件 `editor.skyQuality.markApplied(stageAssets.quality)`。
换档之后这就变成两个错误：

1. 把 `appliedQuality` **改回** `stageAssets.quality` 里那次的值（修复后两者已经一致，但
   换档失败降级的场景会不一致）；
2. `markApplied` 会顺手把 `failureMessage` 置空，于是刚写下的"已降级到 2K"提示被一次重组抹掉。

同一个"重组不幂等"错误，所以一并修：只报第一次。

### 4.2 改动（第 1 次）

| 文件 | 改动 |
| --- | --- |
| `content/UniverseStage.kt` `StageAssets` | `skyTexture` / `quality` 改成 `var`；新增 `appliedQualityReported` 标记 |
| `content/UniverseStage.kt` `applySkyQuality()` | 换档成功后 `stageAssets.skyTexture = loaded.texture`、`stageAssets.quality = appliedQuality`（顺序在 `replaceSkyTexture` 之后、`closeSkyTexture(previous)` 之前） |
| `content/UniverseStage.kt` content lambda | `markApplied` 只在 `appliedQualityReported == false` 时执行一次，置位后不再重复 |

保留的另一处冗余也一并说清：`supplyAssets` 仍会在每次重组时被调用，但传入的已经是
**当前有效**的那张图（`sameAsCurrent=true`，重复注入是幂等的，不再需要额外拦截）。

**不变式**（修复后必须一直成立）：

> `PortholeEditorHost.texture` 永远指向一张**未被 `close()`** 的贴图；任何 `close()` 之后，
> 所有持有该引用的地方（含 `StageAssets`）必须同步换掉引用。

### 4.3 改动（第 2 次复现后补的入口守卫）

不变式本身没错，错在**只有写者自愿履行它时才成立**。所以这次不再依赖调用方自觉，
而是在绑定入口做硬拦截 + 让日志能对账：

| 文件 | 改动 |
| --- | --- |
| `universe/PortholeSpace.kt` `replaceSkyTexture()` | 入口先 `if (!newTexture.valid)`：记一条带身份哈希的警告并返回 `null`，**不改动当前底图**（保留上一张有效的，而不是把材质指向死图） |
| `tablet/PortholeEditorHost.kt` `applySkyProfileNow()` 回落分支 | 分三种情况：字段为空 → 什么都不做；字段贴图已关闭 → 记警告并把字段置 `null`（等 `supplyAssets` 重给）；有效 → 才 `replaceSkyTexture` |
| `content/UniverseStage.kt` `closeSkyTexture()` | 日志加 `identity=`，用于和 `supplyAssets` 的注入日志对账（**常驻，不是临时取证**） |
| `tablet/PortholeEditorHost.kt` `supplyAssets()` | 只在实例变化时打印 `identity=`，同实例重复注入不刷屏 |

新增的两条日志格式（后续复测直接看这个）：

```
MILKYWAY: 已释放旧贴图 identity=<hash>（换档后回收池子额度）
MILKYWAY: supplyAssets 注入贴图 identity=<hash>
PORTHOLE-SPACE: 换贴图被拒（贴图已关闭 identity=<hash>），保留当前底图
SKY-PROFILE: 母星系贴图已关闭（identity=<hash>），保留当前底图，等 supplyAssets 重给
```

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 日志身份哈希比对（本记录 §6）—— **修复前** | `close texture id=237468791` 之后 4.7 s，`supplyAssets id=237468791` —— **同一对象被重新注入** | `模拟器已验证` |
| `content` lambda 是否每次重组都重跑 | 两次重组各触发一次 `supplyAssets`（时间戳 3 s 内两次） | `模拟器已验证` |
| 日志身份哈希比对 —— **第 1 次修复后**（18:18:15） | `close texture id=243275180`（4K 旧图）→ 10 ms 后一次强制重组 `supplyAssets id=97214041`（2K 新图），`sameAsCurrent=true`；**关闭的哈希没有再出现** | `模拟器已验证` |
| 第 2 次复现现场（17:08:36） | `PORTHOLE-SPACE: 换贴图失败 -> You can't setBaseColorTexture with a closed TextureResource`，紧随 `SKY-PROFILE: 已应用母星系档` | `模拟器已验证` |
| §4.3 守卫 | 编译通过、`testDebugUnitTest` 2106 条全绿；**拦截路径尚未在模拟器上被真实触发过**（第 2 次是偶发，需要一次"贴图先被关、再回落档位"的时序） | `未验证`（守卫本身）/ `模拟器已验证`（构建与用例） |
| `:app:testDebugUnitTest` | 2106 tests / 0 failures | `模拟器已验证`（构建） |

**未验证的部分**：

- §4.3 的两条拦截分支只做过编译与代码走查，没有一次真实命中（要复现第 2 次的时序）；
- 画面后果（黑天空的具体形态）与真机行为同样未测 —— 第 1 次取证时模拟器房间扫描 `state=PAUSED`、`walls=0`。

## 6. 复测清单（每次编译后）

人工 / 日志判据（**无法 JVM 化**：`TextureResource` 是平台对象）：

1. 抓 `MILKYWAY: 已释放旧贴图 identity=` / `MILKYWAY: supplyAssets 注入贴图 identity=` /
   `PORTHOLE-SPACE: 换贴图被拒` / `SKY-PROFILE: 母星系贴图已关闭` 四类日志
   （**这四条已常驻源码，不需要临时加**）。
2. 换画质一次，然后触发一次重组；再来一次完整跃迁（升档 + 降档）。
3. 判据 A：`supplyAssets` 打印的哈希 **不得**出现在它之前任何一次 `close` 的哈希里。
4. 判据 B：`换贴图被拒` / `母星系贴图已关闭` 这两条 **不应出现**；出现即说明仍有第三处持有死引用，
   按哈希回溯谁关的。

> 本次取证用的就是这条判据（2026-11-14 18:05:02.380 close / 18:05:07.090 supply，同为 `237468791`）。
> 第 1 次修复后复验（18:18:15）：close `243275180` → supply `97214041`，**不同对象**。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **"贴图所有权"必须只有一个写者**。这个项目里 `PortholeSpace.dispose` 的文件头写得很清楚
   （"资源不在应用堆里，GC 不会碰"），但那是**读者**视角；本条踩的是**引用持有者**视角：
   `StageAssets` 拿着一个它无权释放、也不知道被释放过的引用。
2. **`close()` 之后没人负责把引用换掉，就是一个延时炸弹**。`close` 是单向动作，
   引用图不会自己更新 —— 凡是有第二处持有时，要么改 `var`，要么加"当前值"入口。
3. **重组不是幂等的**。任何"每次重组都重跑"的 lambda 里做资源注入，都在赌它的入参永远有效。
4. **不变式不能只写在文档里**（第 2 次复现的教训）。"`close()` 之后同步换引用"这条凡是靠调用方自觉，
   就一定会有一条路径漏掉。正确的做法是**在消费入口验 `valid`**：拦不住关闭，但能保证死引用不外溢，
   并且日志里能看出是哪条路径踩的。

**如果只能留一句**：`close()` 之后必须同步替换所有引用；消费端同时要验 `valid` —— 只关不改是延时炸弹，只靠自觉是漏网。

## 8. 复现历史（旧 bug 复现时追加；首次修复也记一行）

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-14 | 模拟器 6.2.1 | 换画质 4K→2K，再让 `UniverseStage` 重组 | —（首次） | — |
| — | 2026-11-14 18:18 | 模拟器 6.2.1 | 修复后同路径复验（换档 + 强制重组） | 本次为**修复后复验**，非复发 | 关闭的哈希不再被交回编辑器 |
| 2 | 2026-11-16 17:08:36 | 模拟器（debug 包，1 扇窗） | **不是换画质**：真实跃迁升到 `JUMP_GROUP` 后降档（`JUMP_SECTOR → JUMP_STELLAR`），由疾驰档回落"母星系档" | §4 的不变式只覆盖了"换画质链路"：`applySkyQuality` 会同步换引用，但**没有覆盖"疾驰档 → 母星系档"这条回落路径**；`applySkyProfileNow` 的 `else` 分支直接 `texture?.let { space.replaceSkyTexture(it) }`，既不查 `valid` 也不打身份 | 现场日志：`PORTHOLE-SPACE: 换贴图失败 -> You can't setBaseColorTexture with a closed TextureResource … Use a new resource or convert the original into a global resource via toGlobal().`，紧随 `SKY-PROFILE: 已应用母星系档`；同一进程内未出现 `SKY-QUALITY` 切换记录（logcat 已按窗口清理，无法回溯是谁关的） |

## 9. 未决 / 边界

- **谁关的仍未定位**：第 2 次复现时 logcat 窗口里没有 `SKY-QUALITY` 记录，也没有 `closeSkyTexture` 日志
  （那条日志当时还没有 `identity`）。§4.3 常驻的身份日志就是为了下一次能直接对上；
  下一轮如果再看这条 bug，先找"哪次 close 的哈希等于被拒的那张"。
- 画面后果与平台错误行为需要一间有墙的房间才能取；第 1 次取证时模拟器 `ROOM-SCAN ... state=PAUSED`。
- 顺带发现（**未单独建档，待复核**）：启动时若 `appliedQuality == null` 而 `flight` 尚未建立，
  换档 effect 会被 `flight == null` 挡住；一旦这个守卫被放开（第 1 次取证临时改过），
  会出现"同一档位重复加载一张 4K 全景"的多余开销。正常房间下是否发生**未验证**。
- `supplyAssets` 每次重组仍会被调用（现在传的是有效贴图，幂等）。若将来把 `texture`
  的所有权收进编辑器，可把这条冗余彻底去掉 —— 属于审查 P2 项，不属本缺陷。


## 2026-12-17 跨团回归补记

[专项复测](../testing/streaming-1217/report.md) 中，R 为原版同哈希插桩包，A/B/C 为分阶段加载候选包。每次从地球直达 PGC 1014，在疾驰档回落母星系档时都见到「母星系贴图已关闭」，没有手动切换画质。注入与回落告警分别使用同一 identity，R 为 176869127，A 为 142992224，B 为 88485638，C 为 75691798。透镜分批后的 D/E/F 也各触发一次，identity 分别为 88485638、35245853、135877045。identity 只在单个进程内对照。日志可在[飞行证据包](../testing/streaming-1217/frames.zip)中按 identity 查找。

这命中了 §6 判据 B。有效性检查拦住了换图，并记录保留当前底图。仅凭 valid 失败，不能推断由调用方显式 close，也不能认定出现了可见黑窗。需要在退出疾驰前后连续采集舷窗画面，对齐旧材质解绑、平台回收、重绑与最终释放，核对底图是否确实恢复。优先测试由场景持有母星系全局资源，换画质与销毁时明确归还，同时观察 8K 池余量。此次没有修改该所有权规则。
