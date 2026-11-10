# 子项目约定（每次进入本目录必读）

本目录是 `E:\SpaceTraveler` 的**预研子项目**：导航员语音系统（STT → 本地小模型 + 宇宙上下文 → 语音）。

## 三条硬边界

1. **只读父项目**：不得新增 / 修改 / 删除 `..`（父项目根）下的任何文件。
   需要父项目的名词口径、状态字段时，读出并注明 `文件:行号`，复制到本目录使用。
2. **不使用模拟器、不联网**：全部在 JVM 上跑；STT 二进制与小模型都是"有就用、没有就降级"。
3. **事实优先于语气**：任何改动都不能让导航员说出快照里没有的数字或名词。

## 构建与运行

```powershell
.\gradlew.bat -p pre_dev_navigator_voice test
.\gradlew.bat -p pre_dev_navigator_voice run --args="sample"
.\gradlew.bat -p pre_dev_navigator_voice run --args="demo"
.\gradlew.bat -p pre_dev_navigator_voice run --args="ask 还有多远"
.\gradlew.bat -p pre_dev_navigator_voice run --args="doctor --probe-slm"
```

## 交付判据

1. 六个典型问题都能得到**通过 `GroundingValidator`** 的回复；
2. 新增 / 修改意图时有对应测试（`test` 全绿）；
3. 改动"回答什么 / 怎么降级"时，同步 `docs/design/navigator-dialogue.md`。

## 详细规则

- [`.cursor/rules/predev-parent-readonly.mdc`](.cursor/rules/predev-parent-readonly.mdc)
- [`.cursor/rules/navigator-grounding.mdc`](.cursor/rules/navigator-grounding.mdc)
- [`.cursor/rules/navigator-latency-and-degrade.mdc`](.cursor/rules/navigator-latency-and-degrade.mdc)

## 技能

- [`.cursor/skills/navigator-dialogue-tuning/SKILL.md`](.cursor/skills/navigator-dialogue-tuning/SKILL.md) —— 加意图 / 改台词 / 补测试
- [`.cursor/skills/navigator-voice-backends/SKILL.md`](.cursor/skills/navigator-voice-backends/SKILL.md) —— 接 STT / TTS / 本地模型

## 收尾自检

```powershell
git -C .. status --porcelain | Select-String -NotMatch 'pre_dev_'
```

必须没有输出。
