# 修改报告：起降 / 抵达抖动与音效同窗口 + 中央天体背景音 2 分钟生命周期与唱片机压低

- 日期：2026-12-10
- 触发：开发人员口述 5 条（会话内直接给出，含音频与震动的时间窗口要求）
- 影响面：设计（`docs/design/flight-controls.md` §6.5、`docs/design/flight-audio.md` §3/§4）· 代码（`flight/ShakeModel.kt`、`tablet/CockpitShakeHost.kt`、`sound/SoundDirector.kt`、`sound/adapter/CuePlayer.kt`、`sound/adapter/StarMusicRig.kt`、`tablet/FlightSoundHost.kt`、`tablet/PortholeEditorHost.kt`、`musicbox/adapter/MusicBoxSystem.kt`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求修正 / 缺陷 | 抖动响但启动音不响；响也响满 4.0 s，比 `CA` 抖动长一倍 | 音效与抖动**共用** `isStartStopCrossing`；起播后 2.0 s 停 | 用户第 1 条 + 选定 `shake_2s` |
| 2 | 需求变更 | 降落抖动 `CC` 3.0 s，「仅记录，未接线」 | `AA` 6.024 s，进入 `DOCKED` 那一帧触发 = `landing` 素材时长 | 用户第 2 条 |
| 3 | 需求新增 | 起飞只有音频，没有抖动 | 前半段 `AA` 保持型（随 `takeoffLoop` 起停）；后半段 `CB` 1.70 s（`takeoffEnd` 起点 → RMS 峰值） | 用户第 3 条 |
| 4 | 需求新增 | 贴脸表演结束没有抖动 | `BC` 3.0 s：扑面 5.0 s 结束时起，正好到 `warpArrival` 8.0 s 结束 | 用户第 4 条 + 选定 `until_audio_end` |
| 5 | 需求新增 | 中央天体 BGM 无限循环，音量恒定 | 抵达后总生命周期 120 s（60 s 起线性降、120 s 释放）；唱片机开始播放 ⇒ 立刻减半 + 30 s 内消失 | 用户第 5 条 |
| 6 | 实现方式 | `StarMusicRig` 用平台 `fade()` 做渐入 / 渐出 | 每帧算一条总比例再 `setVolume`（生命周期 × 唱片机 × 渐入 × 离系） | 多段衰减无法用单条 `fade()` 叠加 |
| 7 | 契约扩展 | `CuePlayer.stop` 只停循环音效（`if (!cue.loop) return`） | 任何在播音效都能停（按 `cue` 记 `streamId`） | 第 1 条要在 2.0 s 切掉一次性素材 |

## 2. 每条变更的展开

### 2.1 起停音效与 `CA` 抖动同窗口（第 1 条）

- **原来的设计**：`docs/design/flight-audio.md` §3 第 3 行写「前进速度跨过 `0.05 → 0.5 km/s`
  回差带，且距上次启动 ≥ 2.0 s、距上次换档 ≥ 2.0 s」；抖动侧同时用
  `isStartStopCrossing`（1 km/s 边沿、无冷却）。两套判据的触发集合不同。
- **新的设计**：音效侧直接调用 `isStartStopCrossing`（同一个纯函数、同一个阈值），
  删除三个旧常量；起播后设 `startAudioStopAtSeconds = now + 2.0`，到点产出
  `SoundAction.Stop(SHIP_START)`。抖动侧把启停判定限定在 `IDLE` 相位（与音效一致）。
- **为什么改**：用户原话「飞船触发了震动，但是却没有飞船启动的音效……需要改为音频与震动
  时间窗口相同」。根因与取舍见 [BUG-0341](../bugs/BUG-0341-ship-start-missing-when-shake-fires.md)。
- **影响**：`SoundDirectorTest` 的「冷却窗口」用例被替换为「2.0 s 停」与「每次跨越都起播」；
  `CuePlayer` 的 `stop` 语义从"只停循环"扩成"停任意在播音效"。
- **没覆盖的**：地表 Stage 的 `ShipSpatialCues` 未改（它不承载启停音）。

### 2.2 降落抖动对齐 `landing`（第 2 条）

- **原来的设计**：`Presets.LANDING = Profile(CC, 3.0 s)`，且 `updateShake` 里没有触发点
  （文档标注"仅记录，未接线"）。
- **新的设计**：`Presets.LANDING = Profile(AA, 6.024 s, 起 0.35 s / 收 1.2 s)`；
  在 `updateShake` 里判「上一帧不是 `DOCKED` / `TAKEOFF`，本帧 `DOCKED`」那一帧触发。
- **为什么改**：`sfx_landing.ogg` 实测 6.024 s（ffmpeg 解码 + 帧数换算）；`AA` 是"很轻的贴地
  颤动"（0.12° / 1.5 Hz），符合"降落"而不是"撞击"。
- **影响**：`ShakeModelTest.降落配方与降落音频同窗口` 钉住幅频与时长。

### 2.3 起飞两段抖动（第 3 条）

- **原来的设计**：无抖动。
- **新的设计**：
  - 进入 `TAKEOFF` ⇒ `CockpitShake.sustain(TAKEOFF_LOOP)`（`AA`，起振 0.4 s，松开后 0.6 s 收振）；
    离开 `TAKEOFF` ⇒ `releaseSustain()`。
  - 离开 `TAKEOFF` 且不是退回 `DOCKED` ⇒ `trigger(TAKEOFF_END)`（`CB` 1.70 s）。
- **为什么改**：第 3 条要求"AA 对应第一段循环音频窗口、CB 对应第二段起点到最大幅度"。
  `sfx_takeoff_end.ogg` 的 100 ms RMS 包络峰值在 1.70 s（ffmpeg + numpy 实测），
  所以 CB 只覆盖 1.70 s，音频继续响完。
- **新增类型**：`ShakeModel.Sustain` + `CockpitShake.sustain/releaseSustain/isSustaining`。
  循环音效的窗口由相位边沿给出（约 20 s，随帧长浮动），写死 `Profile` 会与音频错开。
- **没覆盖的**：起飞被打断（`TAKEOFF → DOCKED`）只收循环、不补 `CB`（与音频侧一致）。

### 2.4 贴脸表演结束的 `BC`（第 4 条）

- **原来的设计**：抵达只有 `WARP_EXIT`（白光一瞬）与 `ARRIVAL_BRAKE`（4 s 刹车），后续无抖动。
- **新的设计**：`advanceArrivalApproach` 在 `progress >= 1` 的终态分支调
  `cockpitShakeHost.requestArrivalTouchdown()`，下一帧 `updateShake` 起
  `Presets.ARRIVAL_TOUCHDOWN`（`BC` 3.0 s）。
- **为什么改**：用户选定"持续到音频结束"：`warpArrival` 8.0 s、扑面 5.0 s ⇒ 剩 3.0 s。
- **没覆盖的**：`warpArrival` 音频在"抵达那一帧"起播的时序未变（仍在 `SoundDirector` 里）。

### 2.5 中央天体 BGM 的 2 分钟生命周期与唱片机压低（第 5 条）

- **原来的设计**：`docs/design/flight-audio.md` §4.4「起播 2 s 立方渐入；离系 1.2 s 渐出」，
  同一系内无限循环。
- **新的设计**（`StarMusicRig`）：见设计文档 §4.6 表。要点：
  - `playbackElapsedSeconds` 按帧时钟差值累加（单帧夹 0.5 s，暂停回来不跳段）；
  - 60 s 起 `lifecycleFraction = (120 − t)/60` 线性降到 0，120 s 释放播放器；
  - `finishedSystemId` 防重播（离系才清空），否则会出现"释放 → 起播"循环；
  - `musicBoxPlaying` 由组合根每帧传入（源 `MusicBoxSystem.isRecordPlaying`），
    触发时立刻降到"当前生命周期音量 × 0.5"，30 s 内线性到 0 并释放；
  - 起播渐入 / 离系渐出 / 生命周期 / 唱片机全部乘成一条总比例，每帧 `setVolume`（变化 < 0.005 不下发）。
- **为什么改**：用户第 5 条原文；另有多段衰减无法用平台 `fade()` 叠加。
- **影响**：`StarMusicRig.statusLine` 增加 `已播=xs/120s 阶段=满幅/衰减 唱片机压低=是/否 音量=`。
- **没覆盖的**：真机听感（半音量是否够"让位"、30 s 是否太慢）未验证，常量集中在
  `StarMusicRig` companion（`LIFETIME_SECONDS` / `LIFETIME_FADE_START_SECONDS` /
  `DUCK_FADE_SECONDS` / `DUCK_INITIAL_FRACTION`）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/flight-controls.md` §6.5 | 配方表从 4 条扩到 7 条，标注每条对齐的音频；验证表补三条新抖动的判据 |
| `docs/design/flight-audio.md` §3 | `SHIP_START` 判据改为共用 `isStartStopCrossing` + 2.0 s 停 |
| `docs/design/flight-audio.md` §4.4 | 渐入 / 渐出改为每帧音量合成 |
| `docs/design/flight-audio.md` §4.6（新） | 2 分钟生命周期与唱片机压低表 |
| `docs/design/flight-audio.md` §7 | 验证表补 `ShakeModelTest` 配方面、`CockpitShakeHostTest` 事件面、三条与音频同帧的模拟器读数、BGM 两分钟 / 唱片机压低的模拟器读数 |
| `docs/design/flight-audio.md` §2.2（新） | 四段素材的峰值时刻实测表（窗口 0.02–0.50 s），并写清峰值随窗口变、`landing` 与 `BC` 不对峰值对齐的原因 |
| `docs/bugs/README.md` + `BUG-0341` | 第 1 条的缺陷记录与两处索引行 |
| `docs/changes/README.md` | 本报告一行索引 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `:app:compileDebugKotlin` | 通过 | JVM 已验证 |
| `ShakeModelTest` | 六条配方的幅频 / 时长、保持型松开与覆盖、峰值不超设定 | JVM 已验证 |
| `SoundDirectorTest` | 起播 2.0 s 停、每次 0 速跨越都起播、相位抑制仍生效 | JVM 已验证 |
| `CockpitShakeHostTest`（新增） | 降落 / 起飞两段 / 贴脸结束 / 启停 / 换挡五类事件成对出现；事件→配方→`SHAKE:` 日志一一对应 | JVM 已验证 |
| `HostBudgetTest` | 组合根预算表按实测下调（672 / 370 / 532 / 41） | JVM 已验证 |
| 抖动与音频同帧（模拟器，2026-12-10） | ① 启停：`02:55:49.763 play cue=shipStart` + `49.770 SHAKE: 触发 引擎启停 CA 2.0s`，`51.779 stop`（2.016 s）；② 降落：`02:57:18.986 SHAKE 降落到位 AA 6.024s` + `19.127 play cue=landing`；③ 起飞：`37.795 play takeoffLoop` + `37.825 SHAKE 开始保持 AA`，`56.789 SHAKE 松开保持` + `56.789 SHAKE 起飞完成 CB 1.7s` + `56.811 stop takeoffLoop` + `56.812 play takeoffEnd` | 模拟器已验证（第 1–3 条） |
| 贴脸表演结束 `BC`（模拟器） | 未做：`arrival` 调试直达不触发扑面（`installDebugArrival` 绕过 `arrivalApproachElapsedSeconds`）；JVM 侧锁住 pending → `ARRIVAL_TOUCHDOWN` → `BC` 3.0 s | 部分验证 |
| BGM 生命周期与唱片机压低（模拟器，2026-12-10） | `03:02:00.975 起播 system=Sol` → `03:04:00.998 播放结束（120s 生命周期结束）` = 120.02 s；中途 `已播=68.7s 阶段=衰减 音量=0.47`。唱片机：`02:59:40.498 立刻减半 基准=1.00`，`音量=0.25`（≒ 0.55 × 0.5），`03:00:10.515 播放结束（30s 内消失完毕）` = 30.017 s | 模拟器已验证 |

## 5. 未决问题

1. **"停车"也会响启动音**：抖动对启、停是对称的，音效按"同窗口"跟随。若只想起步出声，
   要改共享判据（加方向），不要在音效侧另写阈值。
2. **2.0 s 硬切的听感**：切断点在其收振段之后，理论上无爆音；真机人耳确认。
3. **唱片机压低后不恢复**：唱片机停止不会把背景音抬回来 —— 需求只描述"逐渐消失"，
   恢复需要新的语义（重新抵达 / 换系才重放），当前不实现。
4. **`musicBoxPlaying` 的判定粒度**：取 `arbiter.playingRecordId != null`，
   不区分"有声 / 已暂停"；若唱片机将来支持暂停，需要同步改这个判据。
5. **贴脸结束 `BC` 的端到端验证**：调试直达 `arrival` 走 `installDebugArrival`，不经过
   `arrivalApproachElapsedSeconds` 的扑面剖面，所以计划中的 `BC` 不会在模拟器上出现；
   需要一次**真实跃迁**抵达才有判据（`ARRIVAL-APPROACH: 扑面结束` 紧跟
   `SHAKE: 触发 贴脸表演结束 幅频=BC 时长=3.0s`）。当前只有 JVM 侧锁住
   pending → `ARRIVAL_TOUCHDOWN` → `BC` 这条链，标 `部分验证`。
