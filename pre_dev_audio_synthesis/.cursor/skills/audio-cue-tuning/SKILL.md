---
name: audio-cue-tuning
description: >-
  单个音效 / 抵达音效的一轮调音闭环：写清"要传达什么" → 只改一个参数 → 渲染 →
  看指标与人耳复核 → 补测试 → 写 docs/findings 记录。
  在调整中央天体听觉人格、改 UI 音效、修削波/尾巴/太轻等工程问题时使用。
---

# 调一段音

> 前置：[`audio-mastering-headroom.mdc`](../../rules/audio-mastering-headroom.mdc) ·
> [`audio-sound-personality.mdc`](../../rules/audio-sound-personality.mdc)

## 0. 先写清目标（一句话）

例："黑洞要让人在 3 秒内觉得'这里不该来'，不是'这里很吵'"。

写不出这句话就不要动参数 —— 没有目标时任何调整都只是"换一个声音"。

## 1. 找对应参数

| 想要 | 动 | 别同时动 |
| --- | --- | --- |
| 更巨大 | `fundamentalHz` ↓、`reverbDecaySeconds` ↑ | 亮度 |
| 更不安 | `harmonicRatio` → 1.06 / 1.414 | 时长 |
| 更狂暴 | `brightness` ↑ | 基频 |
| 撞击更狠 | `impactStrength` ↑ | 混响 |
| 更机械 | `pulseRateHz` > 0 | 混响（会糊掉脉冲） |
| 更庄重 | `swellSeconds` ↑ | 撞击强度 |

UI 音效改 `SfxRenderer` 里对应 `renderXxx`，一次只加 / 改**一层**。

## 2. 渲染单条

```powershell
.\gradlew.bat -p . run --args="arrival --profile black-hole --seed 7"
.\gradlew.bat -p . run --args="sfx --kind warp --seed 7"
```

看输出的 `summary()`：峰值是否 −1 / −3、有没有 `warnings`。

## 3. 必须人耳复核

指标只能排除工程问题，判断不了"怕不怕人"。用系统播放器打开 `out/*.wav` 听三遍：

1. 正常音量：能不能说出是哪个天体；
2. 小音量（模拟一体机扬声器）：还听不听得见（低频层会消失）；
3. 连续听两个不同 profile：区分度够不够。

## 4. 补测试

| 改动 | 该加的测试 |
| --- | --- |
| 新 profile | 时长 / 峰值范围、与相邻 profile 的指标差异 |
| 改混音层 | 尾巴 < −40 dBFS、无削波 |
| 改随机用法 | 同 seed 字节一致、不同 seed 不完全一致 |

```powershell
.\gradlew.bat -p . test
```

## 5. 记录

`docs/findings/YYYY-MM-DD-<主题>.md`，必须包含：改了什么（旧值 → 新值）、
指标前后、人耳结论、**未验证的部分**。

## 6. 什么时候可以交给父项目

1. 5 个 central body profile + 6 个基础音效都有通过 `warnings` 检查的 WAV；
2. `batch` 报告里没有未解释的警告；
3. 接入口径写清：触发时机、是否随天体类型切换、冲突时谁让位（音乐 / 语音导航）；
4. 有降级方案：内存不足时只加载当前恒星系对应的那一条。

## 不要做

- ❌ 同时改三个参数（出了问题时无法归因）
- ❌ 只在大音量耳机上试听
- ❌ 用"再加一层"解决"听不清"（先查是不是被低频能量掩蔽了）
- ❌ 改完不重跑 `batch`，让报告与 WAV 不一致
