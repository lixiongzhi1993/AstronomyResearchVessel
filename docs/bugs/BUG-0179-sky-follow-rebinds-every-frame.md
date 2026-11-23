# BUG-0179：程序化天图每帧重绑，日志被刷满、取证日志只剩几秒

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-23 |
| 最后更新 | 2026-11-23 |
| 状态 | 已修复 · 模拟器已验证 |
| 复现次数 | 1（本轮 M1 取证时自查） |
| 影响模块 | `tablet`（`PortholeEditorHost` 组合根 · 天球跟随换图）· `universe`（`SkyFollow` 记账） |
| 回归锁 | 无 JVM 锁（组合根走 SDK 贴图路径）；日志判据见 §6 |
| 相关文档 | [BUG-0100](BUG-0100-sky-follow-dead-in-cruise-and-rebake-storm.md)（同一天球跟随模块的另一形态）· [知识库 05 观测极限](../knowledge-base/pico-emulator/05-observed-limits.md) |

## 1. 现象（关键词优先）

| 关键词 | 说明 |
| --- | --- |
| `SKY-FOLLOW: 已换上跟随天图` | 每帧一条（实测 66 条/秒） |
| `GALAXY-SKY: bind ok（复用）` | 同一张天图每帧"复用绑定"一次 |
| `PORTHOLE-SPACE: 星空贴图已替换，共用世界=0` | 同一帧内逐窗重绑 |
| `adb logcat` 只剩几秒 / 取证抓不到航行日志 | logcat 环缓冲被刷掉的后果 |

**可观察的行为**：

- 在程序化星系内（例如跃迁进 `chart:group/1014/g0` 之后）以超巡巡航，logcat 每秒新增约 66 组
  `GALAXY-SKY: bind ok（复用）` + `SKY-FOLLOW: 已换上跟随天图` + `PORTHOLE-SPACE: 星空贴图已替换`。
- 由于每秒刷掉上千行，`adb logcat -d` 只能看到最近几秒；本轮 M1 取证时因此丢掉了整段跃迁日志
  （需要预先 `adb logcat > file` 才能留下来）。
- 画面本身没有明显异常（同一张图重绑，视觉上是幂等的）。

**不成立的行为**（排除误解）：

- 不是"天图每帧重烘"：`越过阈值，排入重烘` 没有出现，`GalaxySkyTextureCache` 没被反复排单。
- 不是"天球跟随算错了位移"：`SKY-FOLLOW` 状态里的半径 / 高度 / 方位读数稳定，偏差来自记账而不是里程。
- 不是"每一帧都真的新建贴图"：走的是复用分支（`bind ok（复用）`），但每帧仍调一次
  `PortholeSpace.replaceSkyTexture` 并打两条日志。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（debug 包，天图用程序化档） |
| 前置 | 已抵达某个**程序化**星系（`appliedSkyProfile.usesProceduralBackdrop == true`），在系内巡航 |
| 步骤 | 1. 跃迁进 `chart:group/1014/g0/s4`；2. `lever 1` 进入超巡；3. `adb logcat -d -s SpaceTraveler:*` 统计 |
| 触发概率 | 必现 |

## 3. 根因

**一句话**：`bindProceduralSkyTexture` 的"复用已有贴图"分支提前 `return`，漏掉 `skyFollow.onBound(key)`；
`appliedKey` 永远是 `null`，于是 `SkyFollow.takeApplicableOrder` 每帧都认为"该换的图还没换上"。

- 根因 A（路径：`tablet/PortholeEditorHost.kt:bindProceduralSkyTexture` 的复用分支）：
  ```
  if (existing != null && proceduralSkyKey == order.key) {
      space.replaceSkyTexture(existing)
      Log.i(… "bind ok（复用）" …)
      return true                 // ← 这里跳过了下面的 onBound
  }
  ```
  新建贴图那条路径在末尾有 `if (skyFollow.galaxyId == galaxyId) skyFollow.onBound(order.key)`，
  复用分支没有 ⇒ 两条成功路径的记账不对称。
- 根因 B（路径：`universe/SkyFollow.kt:takeApplicableOrder`）：
  `if (order.key == appliedKey) return null`。`appliedKey` 没被写过 ⇒ 每帧返回同一张订单。
- 根因 C（连带）：`GalacticOdometry.markBaked()` 也因此没被调用，`rebakeDue()` 永远为 `true`。
  当前桶号没变时不会重排烘焙，所以**这次**只表现为重绑洪水；一旦桶号变化，`requestedOrder`
  的覆盖与"待烘卡死"判据会以未验证过的状态工作。

**为什么以前没发现**：天球跟随的验收（BUG-0100）看的是"天图有没有换、换得对不对"，
`已换上跟随天图` 只被当成"换上了"的正面信号，没有统计频次；而且只有程序化档才走这条路，
母星系全景档根本不会触发。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 复用分支补上记账：`if (skyFollow.galaxyId == galaxyId) skyFollow.onBound(order.key)`，让"新建"与"复用"两条成功路径都经过同一个记账点 | `tablet/PortholeEditorHost.kt`（`bindProceduralSkyTexture`） |

**不变式**：

> `bindProceduralSkyTexture` 返回 `true` 之后，`skyFollow.appliedKey` 必须等于 `order.key`。
>
> 等价判据：同一次绑定结束后下一帧 `takeApplicableOrder { true } == null`；日志里
> `SKY-FOLLOW: 已换上跟随天图` 在系内巡航 60 s 内 ≤ 1 条。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器 · 修复前 | `chart:group/1014/g0/s4` 系内超巡 92 s：`bind ok（复用）` **6080** 条、`已换上跟随天图` **6080** 条 | 模拟器已验证 |
| 模拟器 · 修复后短测 | 装新包后同一星系巡航 20 s：`已换上` **1** 条、`星空贴图已替换` **1** 条、`bind 复用` **0** 条 | 模拟器已验证 |
| 模拟器 · 修复后长测 | 同一次会话跑 220 s 两航点航线（含降落 / 起飞）：logcat 总计 **1244** 行，`已换上` 与 `星空贴图已替换` 均为 **0** 条（本次没有跨桶） | 模拟器已验证 |
| 采集方式 | 用 `adb logcat -s SpaceTraveler:* > .tmp-record/m1-run-fixed.logcat.txt` 落盘再统计 | 模拟器已验证 |

**未验证的部分**：

- 真机；以及"跨桶重烘"时 `markBaked()` 恢复后的时序（本次修复只把记账补齐，跨桶路径没有专门复测）。
- 画面侧是否有可感知的改善（修复前每帧重绑一张同图，人眼未见异常；像素级未做 A/B）。

## 6. 复测清单（每次编译后）

JVM 无法表达（组合根持有 SDK 贴图资源，`bindProceduralSkyTexture` 是私有主机函数）。
人工 / 日志判据：

```powershell
# 1. 进程序化星系、系内巡航
.\tools\debug\send-command.ps1 "status"
# 2. 清日志、巡航 20 s 后统计
adb logcat -c ; Start-Sleep 20 ; adb logcat -d -s SpaceTraveler:* > .tmp-record/skybind.logcat.txt
Select-String -Path .tmp-record\skybind.logcat.txt -Pattern "已换上跟随天图","星空贴图已替换" | Measure-Object
```

- `已换上跟随天图` 在 60 s 内 ≤ 1 条；
- `GALAXY-SKY: bind ok（复用）` 不应按帧出现（正常应为 0 或 1 条）；
- 对照：修复前同一场景为 66 条/秒。

## 7. 踩坑教训

1. **同一动作有两条成功路径时，记账必须收敛到一个出口**：这次是"新建贴图"和"复用贴图"各写一份成功处理，
   前者记得 `onBound`、后者忘了，状态就永久停在"还没换上"。
2. **"已经换上"这类正面日志要看频次，不只看有没有**：它每次都对，所以怎么看都像正常。
   本次是靠统计 6080 条/92 s 才暴露。
3. **日志洪水本身就是缺陷**：它把 logcat 环缓冲冲成几秒，让同一次会话里真正重要的航行日志留不下来 ——
   本轮 M1 取证第一次就跑丢了整段跃迁日志，只能改用 `adb logcat > file` 常驻采集。

**如果只能留一句**：成功路径不许分叉记账；"每次都对"的日志要数条数。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-23 | 模拟器 | 程序化星系内超巡 | —（首次） | — |

## 9. 未决 / 边界

- `rebakeDue()` 依赖 `markBaked()`；修复后跨桶时序恢复正常，但"跨桶 + 待烘卡死"的组合未单独复测。
- 母星系（全景贴图）档不走 `advanceSkyFollow`，不受本条影响。
- 是否要给 `已换上跟随天图` 加节流/降级为 `Log.d`：本次按"记账修对之后自然不再重复"处理，未改日志级别。
