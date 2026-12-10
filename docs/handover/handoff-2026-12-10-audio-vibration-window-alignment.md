# 交接：起降 / 抵达抖动与音效同窗口 · 中央天体背景音 2 分钟生命周期（2026-12-10 02:00–03:15）

> 本轮只做开发人员口述的第 10 轮 5 条（音频与震动时间窗口 + BGM 生命周期）。
> 同一时段的另两份交接覆盖 12-09 的坐标空间换算与座舱摇杆模式，与本轮不重叠。
> 规格不抄这里：音频口径看 [`design/flight-audio.md`](../design/flight-audio.md)，
> 抖动配方看 [`design/flight-controls.md`](../design/flight-controls.md) §6.5，
> 需求状态看 [`requirements/index.md`](../requirements/index.md)，
> 缺陷看 [`bugs/README.md`](../bugs/README.md)（本轮修 BUG-0341）。

## 1. 变更内容

| # | 做了什么 | 为什么 | 关键路径 |
| --- | --- | --- | --- |
| 1 | 启停音不再自己判阈值：直接复用抖动侧的 `isStartStopCrossing`，删掉 `ZERO_SPEED_KM_PER_SECOND` / `START_SPEED_KM_PER_SECOND` / `START_COOLDOWN_SECONDS`；起播后 2.0 s 排程 `Stop(SHIP_START)` | 用户第 1 条「震了却不响」：两套判据 + 2 s 冷却把 0 附近来回晃的第二次起播吞掉；素材 4.0 s 也比 `CA` 抖动长一倍 | `sound/SoundDirector.kt` → [BUG-0341](../bugs/BUG-0341-ship-start-missing-when-shake-fires.md) |
| 2 | `CuePlayer.stop(cue)` 从「只停循环音效」扩成「停任意在播音效」（`activeStreamIds: Map<SoundCue, streamId>`） | 旧实现 `if (!cue.loop) return`，让「按窗口停一次性音效」变成空操作 —— 调了等于没做 | `sound/adapter/CuePlayer.kt` |
| 3 | 降落抖动 `CC` 3.0 s（仅记录未接线）→ `AA` 6.024 s，进 `DOCKED` 那一帧触发 | 用户第 2 条：时长 = `landing` 素材实测长度 6.024 s | `flight/ShakeModel.kt`（`Presets.LANDING`） |
| 4 | 起飞新增两段：前半段 `AA` **保持型**（随 `takeoffLoop` 起停，起振 0.4 s / 收振 0.6 s），后半段 `CB` 1.70 s（`takeoffEnd` 起点 → RMS 峰值） | 用户第 3 条；循环窗口由相位边沿给出（约 20 s，随帧长浮动），写死 `Profile` 会与音频错开 | `ShakeModel.Sustain` + `CockpitShake.sustain/releaseSustain/isSustaining` |
| 5 | 贴脸表演结束新增 `BC` 3.0 s：扑面 5.0 s 结束时起，正好到 `warpArrival` 8.0 s 结束 | 用户第 4 条 + 选定 `until_audio_end` | `Presets.ARRIVAL_TOUCHDOWN`、`PortholeEditorHost.advanceArrivalApproach` |
| 6 | 中央天体 BGM：抵达后总生命周期 120 s（`0–60 s` 满幅、`60–120 s` 线性降到 0、120 s 释放）；唱片机一响立刻 ×0.5，30 s 内压到 0 | 用户第 5 条；多段衰减无法用平台单条 `fade()` 叠加，改为每帧合成一条总比例 | `sound/adapter/StarMusicRig.kt` |
| 7 | 抖动的事件边沿与配方分派抽成 `tablet/CockpitShakeHost.kt`（纯 JVM），事件用 `sealed interface ShakeEvent`；组合根只调 `applyEvents(events, shake, log)` | 塞在组合根会让 `PortholeEditorHost` 越过 `HostBudgetRules`；抽完函数数 532 / 预算 533 | `tablet/CockpitShakeHost.kt`、`tablet/PortholeEditorHost.kt`、[`HostBudgetRules`](../../app/src/test/java/com/spacetraveler/architecture/HostBudgetRules.kt) |
| 8 | 抖动锚点改为**多窗口 RMS 互证**并落文档 | 峰值时刻是窗口的函数（`takeoff_end`：0.10 s 窗 1.696 s vs 0.50 s 窗 1.468 s），不写清下轮会凭印象改 | [`design/flight-audio.md`](../design/flight-audio.md) §2.2 |

## 2. 开发总结

**已验证（模拟器 `emulator-5554`，档位 = 模拟器已验证）**

| 项 | 读数 / 判据 |
| --- | --- |
| 第 1 条 启停同帧 | `02:55:49.763 SOUND: play cue=shipStart` + `49.770 SHAKE: 触发 引擎启停 幅频=CA 时长=2.0s`，`51.779 SOUND: stop cue=shipStart`（2.016 s）；第二次 `54.781 play` + `54.793 SHAKE`，`56.804 stop`（2.023 s）。0.5 s 内重复跨越仍起播，冷却不再吞声 |
| 第 2 条 降落 | `02:57:18.986 SHAKE: 触发 降落到位 幅频=AA 时长=6.024s` + `19.127 SOUND: play cue=landing`（进 `DOCKED` 同一边沿） |
| 第 3 条 起飞前半段 | `37.795 play cue=takeoffLoop` + `37.825 SHAKE: 开始保持 起飞前半段 幅频=AA`；循环约 19 s 期间保持不释放 |
| 第 3 条 起飞后半段 | `56.789 SHAKE: 松开保持` + `56.789 SHAKE: 触发 起飞完成 幅频=CB 时长=1.7s` + `56.811 stop takeoffLoop` + `56.812 play cue=takeoffEnd`（同一帧成对） |
| 第 5 条 BGM 生命周期 | `03:02:00.975 起播 system=Sol` → `03:04:00.998 播放结束（抵达背景音 120s 生命周期结束）` = **120.02 s**；中途 `sound star` 读数 `已播=68.7s 阶段=衰减 音量=0.47`（= 0.55 × 51.3/60，公式自洽） |
| 第 5 条 唱片机压低 | `02:59:40.498 唱片机开始播放 → 背景音立刻减半 基准=1.00`；读数 `已播=42.4s 唱片机压低=是 音量=0.25`（≒ 0.55 × 0.5）；`03:00:10.515 播放结束（唱片机已接管，30s 内消失完毕）` = **30.017 s** |
| JVM 全量 | `:app:testDebugUnitTest`：**720 套 / 6,632 例，失败 0、错误 0、跳过 1** |
| 索引 | `python tools/index/build_index.py --check` 退出码 **0** |

**未验证**

- 第 4 条 `BC` 的**端到端**：调试 `arrival` 直达走 `installDebugArrival`，不经过扑面剖面
  （`arrivalApproachElapsedSeconds` 不动），所以模拟器上不会出现 `BC`。JVM 侧只锁住
  pending → `ARRIVAL_TOUCHDOWN` → `BC` 这条链。（本轮尝试绕开直达、用真实跃迁取证，
  途中被自动升档打断，没拿到判据。）
- 真机一切听感：2.0 s 硬切是否生硬、半音是否够"让位"、30 s 消失是否太慢。
- 模拟器不出声（KB 既有事实），所以以上全部是"日志成对"，不是"听到了"。

## 3. 未完成工作

1. **第 4 条 `BC` 端到端**（前置：一次干净的真实跃迁，不要用 `arrival` 直达）。
   判据 = `ARRIVAL-APPROACH: 扑面结束` 之后同一帧出现
   `SHAKE: 触发 贴脸表演结束 幅频=BC 时长=3.0s`。取证后把 `flight-audio.md` §7 与
   `notes-2026-12-10.md` §5 的「部分验证」改档。
   注意：跃迁途中 `tier` 会自动升档（`JUMP_STELLAR → JUMP_GALACTIC`），
   手动发 `tier jump_stellar` 会被后续自动升档覆盖，取证时不要以为是自己发错。
2. **真机音频验收**（前置：开发人员本轮明确说"上真机"；按 `real-device-debug-start` 开 8020）。
   顺序：先听 2.0 s 切断有没有爆音 → 再听降落 / 起飞两段抖动是否与声音同起同收 →
   最后听 BGM 半音与 30 s 消失够不够"让位"。结论回写 `flight-audio.md` §7。
3. **"停车"也响启动音**：抖动对启、停对称，音效按"同窗口"跟随。若只想起步出声，
   要改共享判据（加方向参数），**不要**在音效侧另写阈值（那正是 BUG-0341 的根因）。
4. **唱片机停止不恢复背景音**：需求只描述"逐渐消失"；恢复需要新语义（重新抵达 / 换系才重放），
   当前用 `finishedSystemId` 主动防止重播。

## 4. 注意事项

1. **同一事件只许有一个判据函数**：抖动与音效只要描述"船刚起步"，就必须调同一个纯函数；
   冷却也只能加在共享判据上。各写一套阈值 = BUG-0341。
2. **`Stop` 对一次性音效的隐式契约已改**：`CuePlayer` 现在按 `cue` 记 `streamId`，
   能停任意在播音效。别再按"`stop` 只对循环有效"写新代码。
3. **峰值时刻是窗口的函数，不是素材常数**：改锚点必须重新量，且用两条细窗（0.02 / 0.10 s）互证；
   只用 0.5 s 窗会读到 1.468 s 而不是 1.696 s。测量命令见 `flight-audio.md` §2.2。
4. **`landing` 与 `warp_arrival` 刻意不对峰值对齐**：前者能量峰值在 4.2 s（抖动贴整段 6.024 s），
   后者 0.06 s 就峰值化（`BC` 只贴 5.0–8.0 s 的衰减尾段）。看到"不对齐"不要改成"对齐"。
5. **BGM 音量是三路相乘**：渐入 / 生命周期 / 唱片机压低 / 离系渐出合成一条总比例，
   变化 < 0.005 不下发。改任一段只改对应乘子，不要退回 `fade()`。
6. **`finishedSystemId` 不能删**：删掉就变成"播完释放 → 下一帧起播 → 再释放"的死循环。
7. **模拟器重启应用后调试通道可能连不上**：本轮 `am force-stop` + 重启 `LaunchActivity` 后
   `tcp:8766` 一度 `Connection refused`（容器 `SpaceTravelerMainWindow` 先被销毁），
   `send-command.ps1` 会报「连接被意外关闭」。等容器重新可见后再试，不要以为通道坏了。
8. **测试锁要写清"绕过什么"**：`CockpitShakeHostTest` 里"起飞被打断只收循环、不补 `CB`"
   是**与音频侧一致**的刻意行为，不是漏写。

## 5. 环境事实

本会话未改变 `README.md` 第 6 节的任何环境事实（模拟器 `emulator-5554`、调试端口 8766、
构建命令均未变）。唯一一次现场异常见注意事项第 7 条，属一次性状态，不必写进环境事实。
