# pre_dev_audio_synthesis —— 游戏音效与动态音频预研

目标是"**跃迁到什么地方，就该听到什么声音**"。
本子项目在**不用模拟器、不联网、不依赖声卡**的前提下，把程序化音效生成与工程体检跑通，
集成时把 WAV 或参数搬进父项目即可。

## 1. 范围

| 做 | 不做 |
| --- | --- |
| 程序化 DSP：振荡器 / 噪声 / 滤波器 / 混响 / 母带 | 加载第三方音色库、采样包 |
| 5 类中央天体的抵达音效（听感人格参数化） | 背景音乐作曲、动态配乐编排 |
| 6 个基础 UI / 交互音效 | 空间音频、HRTF、遮挡衰减（属父项目音频服务） |
| 客观指标体检（峰值 / RMS / 频段 / 重心 / 相关） | 主观听感评分（只能人耳） |
| 16-bit PCM WAV 写出与读回 | 实时播放、流式解码 |

## 2. 快速开始

```powershell
# 1) 看有哪些天体与音效
.\gradlew.bat -p pre_dev_audio_synthesis run --args="list"

# 2) 渲染一条抵达音效
.\gradlew.bat -p pre_dev_audio_synthesis run --args="arrival --profile black-hole --seed 7"

# 3) 渲染一个基础音效
.\gradlew.bat -p pre_dev_audio_synthesis run --args="sfx --kind warp --seed 7"

# 4) 全量渲染 + 生成报告
.\gradlew.bat -p pre_dev_audio_synthesis run --args="batch"

# 5) 体检任意 WAV
.\gradlew.bat -p pre_dev_audio_synthesis run --args="analyze out/sfx-click.wav"

# 6) 自检
.\gradlew.bat -p pre_dev_audio_synthesis run --args="doctor"
```

产物在 `out/`：`arrival-<profile>-seed<seed>.wav`、`sfx-<kind>.wav`、`AUDIO_REPORT.md`。

> 本子项目**不播放**音频；试听请用系统播放器打开 `out/` 下的文件。

## 3. 信号链

```
CueBuilder（时间轴：音调 / 滑音 / 噪声 / 脉冲 / 持续层）
   │  每层独立包络、等功率声像
   ▼
Filters（Chamberlin 状态变量带通 / 一阶高通低通）
   ▼
SchroederReverb（4 梳状 + 2 全通，按 RT60 参数化）
   ▼
Mastering（去直流 → tanh 软削波 → 峰值归一）
   ▼
fadeIn / fadeOut → WavFile（48 kHz / 16-bit / stereo）
```

抵达音效的分层（`ArrivalCueRenderer`）：

| 层 | 内容 | 作用 |
| --- | --- | --- |
| 1 | 基频振荡器 + 谐波 | "这个天体有多大" |
| 2 | 噪声扫频（swell） | 从接近到抵达的蓄势 |
| 3 | sub drop + 撞击噪声 | 抵达瞬间的冲击 |
| 4 | 持续垫 / 闪烁 / 脉冲 / 噪声底 | "这里还有什么在发生" |
| 5 | 混响 | 空间尺度 |
| 6 | 中频带通噪声 + ~430 Hz 整数次泛音 | **一体机扬声器上的可听性** |

## 4. 交付标准

| 指标 | 抵达音效 | 基础音效 |
| --- | --- | --- |
| 峰值 | −1 dBFS | −3 dBFS |
| 硬削波 | 0 样本 | 0 样本 |
| 尾 RMS（>1s 素材最后 100ms） | < −40 dBFS | < −40 dBFS |
| 确定性 | 同 seed 字节一致 | 同 seed 字节一致 |
| 时长 | 8–16 s | 0.09–1.6 s |

详见 [`.cursor/rules/audio-mastering-headroom.mdc`](.cursor/rules/audio-mastering-headroom.mdc)。

## 5. 目录

```
pre_dev_audio_synthesis/
├── src/main/kotlin/com/spacetraveler/predev/audio/
│   ├── Main.kt                     CLI：list / arrival / sfx / batch / analyze / doctor
│   ├── dsp/AudioBuffer.kt          双声道 float 缓冲（混合、声像、淡入淡出、统计）
│   ├── dsp/Noise.kt                确定性噪声源
│   ├── dsp/Filters.kt              一阶低/高通 + Chamberlin 状态变量带通
│   ├── dsp/SchroederReverb.kt      参数化 RT60 的算法混响
│   ├── dsp/Mastering.kt            去直流 / 软削波 / 峰值归一
│   ├── dsp/Fft.kt                  基-2 FFT
│   ├── synth/CueBuilder.kt         时间轴合成（tone / glide / noise / pulse / sustain）
│   ├── arrival/CentralBodyProfile.kt  5 类中央天体的听感参数
│   ├── arrival/ArrivalCueRenderer.kt  参数 → 一段抵达音效
│   ├── sfx/SfxKind.kt / SfxRenderer.kt 6 个基础音效
│   ├── analysis/AudioAnalysis.kt   指标 + 工程警告
│   └── io/WavFile.kt               16-bit PCM 读写
├── docs/decisions/ADR-0001-procedural-audio-engine.md
├── docs/findings/2026-11-07-arrival-cues.md
└── out/                            渲染产物（WAV + AUDIO_REPORT.md）
```

## 6. 与父项目的技术对齐

| 维度 | 父项目 | 本子项目 |
| --- | --- | --- |
| 语言 / 构建 | Kotlin 2.0.0 / JBR 21 / 同一份 wrapper | 同 |
| 采样率 / 位深 | 未定（集成时定） | 48 kHz / 16-bit / stereo（最常见的目标） |
| 天体类型口径 | `docs/glossary.md`（中央天体 / 黑洞 / 中子星） | 同；`CentralBodyProfile` 的枚举与之一一对应 |
| 平台 API | PICO Spatial SDK | **不依赖**；纯 JVM，无音频设备依赖 |

## 7. 集成到父项目的顺序

1. 先用 **WAV 文件**接入：父项目音频服务加载 `out/` 的 11 个文件，按事件播放；
2. 打通"跃迁完成 → 中央天体类型 → 选哪条音效"的映射（由父项目的天体数据决定）；
3. 定优先级与让位规则：抵达音效 > 导航员语音？还是语音优先？需实测玩家体验；
4. 若包体/内存受限，再考虑把合成器搬进运行时（DSP 是纯 Kotlin，不依赖平台 API）；
5. **最后**才做空间化（距离衰减、遮挡），那属于父项目音频服务。

## 8. 当前已知短板

1. 没有空间化：现在是"贴在耳边放的音乐"，不是"从前方那颗星传来的声音"。
2. 混响是 Schroeder 的，金属味在长 RT60 下会听出来；需要真机复核。
3. 低频占比高（红巨星 88%、黑洞 93%）是设计使然，但**小扬声器可听性仍是 `未验证`**。
4. 没有音乐：只有音效，动态配乐尚缺。
5. 未做多语言 / 多场景的响度基准（比如座舱内 vs 舷窗外的目标响度差）。
6. 单条渲染耗时未做预算：目前只在离线批量里跑，没测过真机上的实时合成成本。
