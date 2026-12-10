# BUG-0341：推杆在 0 附近来回晃，船在震却没有飞船启动音效

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-10 |
| 最后更新 | 2026-12-10 |
| 状态 | 已修复 · 模拟器已验证 |
| 复现次数 | 1（开发人员 2026-12-10 报告） |
| 影响模块 | `sound`（`SoundDirector`）· `flight`（`CockpitShake` 的 `CA` 抖动） |
| 回归锁 | `SoundDirectorTest.shipStartStopsWhenShakeWindowEnds` / `shipStartFollowsEveryZeroCrossing` |
| 相关文档 | [`../design/flight-audio.md`](../design/flight-audio.md) §3 · [`../changes/2026-12-10-audio-vibration-window-alignment.md`](../changes/2026-12-10-audio-vibration-window-alignment.md) |

## 1. 现象（关键词优先，写用户原话）

> **开发人员原话**：「速度推杆，让飞船速度在 0 左右来回晃动时，飞船触发了震动，但是却没有飞船启动的音效，与需求不符，需要改为音频与震动时间窗口相同」

| 关键词 | 说明 |
| --- | --- |
| 震动响了没声音 | 用户口径 |
| `SHAKE: 触发 引擎启停` | 抖动侧日志（有这条 = 震了） |
| `SOUND: play cue=shipStart` | 音效侧日志（缺这条 = 没响） |
| `START_COOLDOWN_SECONDS` | 旧实现的 2 s 冷却常量（已删除） |
| `ZERO_SPEED_KM_PER_SECOND` / `START_SPEED_KM_PER_SECOND` | 旧实现音效侧的另一套阈值（已删除） |
| `isStartStopCrossing` | 抖动侧判据（现为两侧共用） |

**可观察的行为**：

- 推杆把速度在 0 左右来回推，窗外星空出现 `CA` 抖动（日志 `SHAKE: 触发 引擎启停`）；
- 同一时间**没有** `SOUND: play cue=shipStart`；
- 反复推拉时，只有时间间隔够长的第一次会响，之后一段时间全部无声。

**不成立的行为**：

- 不是"素材没装载"：其它音效（降落 / 起飞 / 跃迁）都能正常起播；
- 不是"没有接线"：`FlightSoundHost` 确实消费 `SoundAction.Play(SHIP_START)`。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器 / 真机均可（纯逻辑，与设备无关） |
| 前置 | 舱内驾驶，相位 `IDLE`，亚光速档 |
| 步骤 | 1. 推杆加速到几 km/s；2. 推回 0；3. 0.5–2 s 内再推起来；4. 重复 |
| 触发概率 | 必现：第二次及之后的启停在 2 s 冷却窗口内一律不响 |

## 3. 根因

**一句话**：抖动与音效**各用一套判据与冷却**，两套判据的触发集合不同 ⇒ 必然出现"震了不响"。

- 根因 A（`flight/ShakeModel.kt:isStartStopCrossing`）：抖动只看"跨越 1 km/s 阈值的那一帧"，
  **没有任何冷却**，所以 0 附近每来回一次都震。
- 根因 B（`sound/SoundDirector.kt:update`，旧实现）：音效看的是另一组条件 ——
  上一帧 `≤ 0.05`、本帧 `> 0.5 km/s`（回差带），**并且**距上次启动 ≥ 2 s、距上次换档 ≥ 2 s。
  0 附近来回晃时：① 推回 0 的那一半被"只判正向跨越"漏掉；② 2 s 内的第二次被冷却吞掉。
- 根因 C（时长）：即便响了，`ship_start` 素材 4.0 s 也是播完整段，
  而 `CA` 抖动只有 2.0 s —— 需求"时间窗口相同"不成立。

三条根因**各自都能单独**造成现象；同时修才满足需求。

**为什么以前没发现**：两侧都只有"有没有触发"的日志，没有"同一帧是否成对"的判据；
单测也只分别验证各自的状态机，没有跨模块的"同帧"断言。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 音效判定改为**直接复用** `isStartStopCrossing`（与 `CA` 抖动同一条边沿、同一个阈值） | `sound/SoundDirector.kt` |
| 2 | 删除 `ZERO_SPEED_KM_PER_SECOND` / `START_SPEED_KM_PER_SECOND` / `START_COOLDOWN_SECONDS`（两套判据 = 根因） | 同上 |
| 3 | 起播后按 `START_AUDIO_SECONDS = 2.0` 排程 `Stop(SHIP_START)`，使音频窗口 = `CA` 抖动窗口 | 同上 |
| 4 | `CuePlayer.stop` 支持一次性音效（原来只停循环音效，`Stop(shipStart)` 会被直接 return） | `sound/adapter/CuePlayer.kt` |
| 5 | 抖动侧把启停判定限定在 `IDLE` 相位，与音频侧一致（地表流程的速度变化由起降音效负责） | `tablet/PortholeEditorHost.kt:updateShake` |

**不变式**：

> 任意一帧，`isStartStopCrossing(prev, cur)` 为真且相位为 `IDLE` ⇒ 同一帧同时产出
> `SHAKE: 触发 引擎启停` 与 `SOUND: play cue=shipStart`；后者在 2.0 s 后产出一条
> `SOUND: stop cue=shipStart`，不再响。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `SoundDirectorTest.shipStartFollowsEveryZeroCrossing` | 0.2 s 内的第二次跨越仍然起播（旧实现会被冷却吞掉） | JVM 已验证 |
| `SoundDirectorTest.shipStartStopsWhenShakeWindowEnds` | 起播 → 1.0 s 内不停 → 2.0 s 停一次 → 不重复停 | JVM 已验证 |
| `ShakeModelTest` 全量 | 抖动侧配方与保持型不受影响 | JVM 已验证 |
| 模拟器日志（`SHAKE:` 与 `SOUND:` 成对） | 2026-12-10 实测（`lever 0.5 → 0.6 → 0.5`）：`02:55:49.763 SOUND: play cue=shipStart` + `49.770 SHAKE: 触发 引擎启停 幅频=CA 时长=2.0s`，`51.779 SOUND: stop cue=shipStart`（2.016 s）；第二次 `02:55:54.781 play` + `54.793 SHAKE`，`56.804 stop`（2.023 s）。两次跨越都成对，冷却不再吞声 | 模拟器已验证 |

**未验证的部分**：

- 模拟器 / 真机上的**听感**（2.0 s 切断是否生硬）。切断点落在 `CA` 收振段（0.8 s）之后，
  波形已回到 0，理论上听不出硬切；真机需要人耳确认；
- 速度快于 1 km/s 后推回 0 的那一半也会响一次（"停车"音）。这是按"音频与震动同窗口"
  刻意保留的对称行为 —— 抖动本身对启、停是对称的。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.sound.SoundDirectorTest" --tests "com.spacetraveler.flight.ShakeModelTest"
```

人工 / 日志判据：

- 推杆 0 ↔ 5 km/s 来回三次，`logcat` 里 `SHAKE: 触发 引擎启停` 与 `SOUND: play cue=shipStart`
  条数相等、时间戳相差 ≤ 1 帧；
- 每条 `play cue=shipStart` 之后 2.0 s（±1 帧）出现 `SOUND: stop cue=shipStart`。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **两个模块各写一套"同一件事"的判据，迟早会分叉**。抖动与音效都在判"船是不是刚起步"，
   就必须共用同一个纯函数，而不是各抄一份阈值再各自加冷却。
2. **冷却窗口是"防抖"手段，不是"语义"**。它静默地改变了触发集合，而需求要的是"同窗口"，
   于是冷却本身就是缺陷来源。真要防抖，应该在**共享判据**上加迟滞，两边一起受影响。
3. **`Stop` 只对循环音效有效是隐式契约**：`CuePlayer.stop` 里 `if (!cue.loop) return` 让
   "按窗口停一次性音效"变成空操作。接线时必须先确认目标动作真的被执行，而不是"调了就等于做了"。

**如果只能留一句**：抖动与音效只要描述同一个事件，就必须调用**同一个判据函数**，冷却也只能加在那里。

## 8. 复现历史（旧 bug 复现时追加；首次修复也记一行）

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-10 | 开发人员报告（逻辑层面必现） | 0 附近来回推杆 | —（首次） | — |

## 9. 未决 / 边界

- 需求第 1 条只点名"0 左右来回"，没有要求区分"起步"与"停车"；当前两侧都对称。
  若将来只想在起步时出声，应改共享判据（加方向参数），不要回到两套阈值。
- 地表 Stage 的起降音（`ShipSpatialCues`）走的是另一条通道，本次未改；
  它只覆盖降落 / 起飞三段，不涉及启停。
