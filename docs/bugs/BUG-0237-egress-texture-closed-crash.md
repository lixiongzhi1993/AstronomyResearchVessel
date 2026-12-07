# BUG-0237：出舱切 Stage 时进程直接闪退（`closed TextureResource`）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-02 |
| 最后更新 | 2026-12-02 |
| 状态 | 已修复 · 模拟器已验证（连续 4 次 Stage 切换不崩） |
| 复现次数 | 2（2026-12-02 00:23 走门出舱 1 次；同日 00:45 复跑同形态再命中守卫 1 次，属同一现象的独立触发） |
| 影响模块 | `content`（UniverseStage / Starfield）/ `platform`（TextureBinding） |
| 回归锁 | 无 JVM 锁（平台线程池生命周期）；判据 = 出舱日志里 `TEXTURE-GUARD: 拒绝绑定已关闭的贴图` 出现且进程存活；见 §6 |
| 相关文档 | [BUG-0084](BUG-0084-sky-texture-closed-then-resupplied.md)（同一异常族的另一条路径）、[`docs/plans/2026-12-01-paired-portal-completion-plan.md`](../plans/2026-12-01-paired-portal-completion-plan.md) §4.1 |

## 1. 现象（关键词优先，写用户原话）

> **关键词**：`You can't setBaseColorTexture with a closed TextureResource` / 出舱闪退 / 走门出舱进程没了 /
> `STAGE-OPEN[出舱 → 地表]` 之后立刻退到桌面 / `closeSpatialContainer` / `MILKYWAY` 释放旧贴图

| 关键词 | 说明 |
| --- | --- |
| `closed TextureResource` | 平台抛出的原始异常文本 |
| `STAGE-OPEN[出舱 → 地表]` | 闪退前最后一条应用日志 |
| `closeSpatialContainer name [UniverseStage]` | 闪退时正在拆舱内 Stage |
| `MILKYWAY: 已释放旧贴图` | 修复前的同步 `close()` 日志（修复后改为“已排入退役队列”） |

**可观察的行为**：

- 舱内门 `A1` 已建好、`door status` 报 `接受穿行=true`，执行 `door walk 1.5` 后日志出现
  `EGRESS: 已交接` → `STAGE-OPEN[出舱 → 地表]`，紧接进程被杀（`has died: fg TOP`）。
- 栈里没有应用帧：`UnlitMaterial.a → … → core.thread.b.invokeSuspend`。

**不成立的行为**（用来排除误解）：

- 不是"出舱判定被拒"：日志里 `EGRESS: 已交接` 已经打出来了，交接单合法。
- 不是门的世界绑定问题：同一帧 `世界绑定 门=UniverseWorld@shared@… 同一=true 地形同一=true`。
- 不是"贴图本来就不该关"：旧贴图必须回收（4K 一张 33 MB），问题只在**关的时机**。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | PICO 模拟器（`emulator-5554`，debug 包） |
| 前置 | 舱内 Stage + `porthole attach 1 front`（建出共享世界）+ 停靠态 `landing status` 报 `阶段=DOCKED 判定=READY 离地=5.000m` |
| 步骤 | 1. `door walk 1.5` 2. 等 `穿门 THROUGH` 3. 等 `STAGE-OPEN[出舱 → 地表]` |
| 触发概率 | 必现（修复前 1/1；修复后同一路径必现地被守卫拦下 2/2，即"每次出舱都命中，但不再崩"） |

## 3. 根因

**一句话**：拆舱内 Stage 时**同步 `close()`** 了穹顶贴图，而平台把 `setBaseColorTexture` 的**真正写入**
排进了线程池协程，那条协程晚一拍恢复时撞上已关闭的贴图，异常从平台线程池冒到未捕获处理器 ⇒ 进程被杀。

- **根因 A（`UniverseStage.kt:closeSkyTexture`）**：`texture.close()` 是同步的。
  换档 / 拆场与"绑贴图"之间没有先后约束，谁先谁后由线程池调度决定。
  `runCatching` 拦不住：异常不在我们的调用栈上（见 `TextureBinding.kt` 文件头注释）。
- **根因 B（`UniverseStage.kt:createDome` / `Starfield.kt:createStarfieldMaterial`）**：
  建穹顶前只做 `setBaseColorTexture`，**不验 `texture.valid`**。出舱时会拿着一张已被别处
  关掉的贴图重新绑（`identity=0f497186` / `07c92bd9`），这是 BUG-0084 同一族的第三条出口。

两条根因**各自都能单独造成闪退**：B 单独成立时是"绑已关闭的图"；A 单独成立时是"绑完之后图被关掉"。
本次现场是两条同时存在，所以修法也必须两条一起补。

**为什么以前没发现**：`TextureBinding.retire` 早就为"木星出舱"那条路径写好了，
但 `UniverseStage` 的穹顶/星河带一直走裸 `close()`；而且这条路径只有"真的切换 Stage"才会走到 ——
调试通道里 `land` / `avatar travel` 都不换 Stage，历史取证全躲过了它。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | `closeSkyTexture` 改为 `TextureBinding.retire(texture, "舱内银河带")`（延迟 200 ms 关闭），并把日志改成"已排入退役队列" | `content/UniverseStage.kt` |
| 2 | 建 / 复用穹顶材质时的换绑统一走 `TextureBinding.bindBaseColor(material, texture, site=…)`（内含 `valid` 守卫） | `content/UniverseStage.kt`、`universe/Starfield.kt` |

**不变式**（写成可断言的一句话）：

> 任何被 `UnlitMaterial.setBaseColorTexture` 引用过的贴图，在**拆 Stage 后的 200 ms 内**不得被
> `close()`；任何一次换绑之前必须先确认 `texture.valid == true`。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器日志（修复后第一次出舱 `00:37:16`） | `STAGE-OPEN[出舱 → 地表]: 平台接受` 之后紧接两条 `TEXTURE-GUARD: 拒绝绑定已关闭的贴图 site=星空穹顶材质 / 舱内穹顶-复用材质 identity=0f497186（保持原贴图，不崩）`，进程存活 | `模拟器已验证` |
| 模拟器日志（同进程第二次出舱 `00:45:30`） | 同形态再命中一次（`identity=07c92bd9`），进程存活；随后 `board` 回舱正常 | `模拟器已验证` |
| 连续 4 次 Stage 切换 | `door walk` 出舱 → `board` → `egress` → `board`，`ps` 始终有 `com.spacetraveler`，无 `FATAL` / `AndroidRuntime` | `模拟器已验证` |
| 出舱后地表内容 | `EGRESS: 飞船整机已加载` / `起落架展开已冻结在末帧`；`surface world status` 报 `地形=on 块=63/63` | `模拟器已验证` |

**未验证的部分**：

- 真机未跑（`未验证`）。
- 守卫挡下的那次"穹顶贴图已关闭"对**画面**的影响未量化（预期是"那一刻穹顶用自身贴图、不换绑"，
  出舱后地表 Stage 的穹顶是新建的，未看到异常）——`未验证`。
- 宽限期 200 ms 是估算值（平台没有"写入完成"回调），未做压力标定 —— `未验证`。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest
```

人工 / 日志判据（无法 JVM 化）：

1. 进舱 → `porthole attach 1 front` → 等 `landing status` 报 `DOCKED`；
2. `door walk 1.5`，判据：`STAGE-OPEN[出舱 → 地表]: 平台接受` 之后**没有** `FATAL`，
   `adb shell ps -A | grep spacetraveler` 仍有进程；
3. `rg "closed TextureResource"` 在整段 logcat 里为 **0 行**；
4. `rg "TEXTURE-GUARD: 拒绝绑定已关闭的贴图"` 允许出现（那是守卫在干活），但必须带 `不崩` 且没有栈。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **平台的 `setBaseColorTexture` 是异步的**，`try/catch` 与 `runCatching` 只能兜"当场拒绝"，
   兜不住"晚一拍才写"。凡是"绑了之后马上拆"的路径，`close()` 必须换成 `retire()`。
2. **同一个异常族有多个出口**：BUG-0084（换画质回落）、BUG-0115（进程级贴图没 `toGlobal`）、
   本条（拆 Stage 同步关图）。查到一条就应当把 `rg "\.close\(\)"` 的贴图站点全过一遍，
   而不是只修现场那一行。
3. **调试通道会掩盖这类 bug**：`land` / `avatar travel` 不换 Stage，所以"降落看着没问题"
   不等于"出舱没问题"。任何切 Stage 的验证都要真的切一次。

**如果只能留一句**：贴图先绑后关，关要延迟；拆 Stage 时不允许同步 `close()` 任何可能还在排队写入的贴图。

## 8. 复现历史（旧 bug 复现时追加；首次修复也记一行）

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-02 00:23 | 模拟器 | `door walk 1.5` 出舱 | —（首次） | — |
| 2 | 2026-12-02 00:37 | 模拟器 | 同上（修复后） | 不是"没拦住"：守卫**主动拦下**了同一条绑定（`identity=0f497186`），进程存活 | 由"闪退"变成"一行 `TEXTURE-GUARD` 日志" |

## 9. 未决 / 边界

- 守卫只覆盖 `UnlitMaterial.setBaseColorTexture`；`ShaderGraphMaterial.setParameter(..., TextureResource)`
  不走这条（见 `TextureBinding.kt` 边界说明）。若之后有用着色器图挂贴图的拆场路径，需要另加守卫。
- `retire` 的宽限期（200 ms）没有实测依据，只有"平台协程是一帧内的短任务"的推断。
  若要调小，判据是"连续 20 次出舱不出现 `closed TextureResource`"。
