# 子项目约定（每次进入本目录必读）

本目录是 `E:\SpaceTraveler` 的**预研子项目**：程序化音效生成 + 动态音频（中央天体抵达音效）。

## 三条硬边界

1. **只读父项目**：不得新增 / 修改 / 删除 `..`（父项目根）下的任何文件。
   需要父项目的天体类型、事件时机时，读出并注明 `文件:行号`，参数复制到本目录使用。
2. **不使用模拟器、不联网、不依赖声卡**：全部在 JVM 上离线渲染 WAV。
3. **指标先于耳朵**：任何"更好听了"的结论，都要能指到 `AUDIO_REPORT.md` 里的某一列或
   一条人耳复核记录；指不到就写 `未验证`。

## 构建与运行

```powershell
.\gradlew.bat -p pre_dev_audio_synthesis test
.\gradlew.bat -p pre_dev_audio_synthesis run --args="list"
.\gradlew.bat -p pre_dev_audio_synthesis run --args="arrival --profile black-hole --seed 7"
.\gradlew.bat -p pre_dev_audio_synthesis run --args="sfx --kind warp --seed 7"
.\gradlew.bat -p pre_dev_audio_synthesis run --args="batch"
.\gradlew.bat -p pre_dev_audio_synthesis run --args="analyze out/sfx-click.wav"
```

## 交付判据

1. `test` 全绿（24 个用例：缓冲 / 抵达音效 / 音效与 WAV）；
2. `batch` 生成的 11 个 WAV 峰值符合 −1 / −3 dBFS，无硬削波，无未解释的尾音；
3. 新增 profile / 音效时有对应测试，并在 `docs/findings/` 记录本轮调整；
4. 改母带链或阈值时，同步 `.cursor/rules/audio-mastering-headroom.mdc`。

## 详细规则

- [`.cursor/rules/predev-parent-readonly.mdc`](.cursor/rules/predev-parent-readonly.mdc)
- [`.cursor/rules/audio-mastering-headroom.mdc`](.cursor/rules/audio-mastering-headroom.mdc)
- [`.cursor/rules/audio-sound-personality.mdc`](.cursor/rules/audio-sound-personality.mdc)

## 技能

- [`.cursor/skills/audio-cue-tuning/SKILL.md`](.cursor/skills/audio-cue-tuning/SKILL.md) —— 调一条音效的闭环
- [`.cursor/skills/audio-batch-eval/SKILL.md`](.cursor/skills/audio-batch-eval/SKILL.md) —— 批量体检与交付清单

## 收尾自检

```powershell
git -C .. status --porcelain | Select-String -NotMatch 'pre_dev_'
```

必须没有输出。
