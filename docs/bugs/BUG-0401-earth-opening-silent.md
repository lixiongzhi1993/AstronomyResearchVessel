# BUG-0401 首次进舱时听不到 Age of Wonder

2026-12-17 · 首次报告 · `content`、`sound`、`tablet` · 模拟器已验证，真机待验。

## 现象与复现

无飞行存档时从正常入口进入游戏，等黑幕揭开、启动曲淡出。日志出现
`OPENING: 播放中` 且地心距约 1.28R，但听不到《Age of Wonder》。

## 原因与修复

起播和飞行更新均把音源摆到地心在 10 m 天球上的投影。PICO 模拟器中即使使用
`FIXED`，这个位置仍出现无声。仅把增益控制从播放器移到组件上也无效。
保持控制器、曲目与淡入逻辑不变，改用 2 m 后恢复。尚未确定平台内部静音机制。

`LaunchScene` 和 `PortholeEditorHost` 共用 `EarthOpeningMusic.emitterPosition`，
按内容空间的眼位和地心单位方向求 2 m 处的音源。飞船到地球的真实距离独立决定音量。
见[飞行音频 §4.3](../design/flight-audio.md#43-触发与播放范围2026-12-16)。

## 验证和复测

- `BodyMusicTest.earthEmitterFollowsDirectionAtTwoMetersRegardlessOfSkyRadius` 校验移动眼位、方向与不同长度的输入向量。
- 在 PICO 模拟器正常启动新档，单独采集模拟器进程的立体声输出。对比启动曲结束后的连续片段与原版 MP3 的短时频谱，核对曲目和时间推进。
- 10 m 时输出降至约 −97 dBFS，2 m 时连续片段匹配原曲，启动曲淡出后仍有音乐。单看 `isPlaying()` 无法判定实际出声。

## 复现历史

2026-12-17 首次报告，模拟器复现。此前只检查了播放器状态和增益，本次补充了输出采样。
