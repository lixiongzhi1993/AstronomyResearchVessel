# 子项目约定（每次进入本目录必读）

本目录是 `E:\SpaceTraveler` 的**预研子项目**：天体外观 + 天体表面世界，**美术效果最优**优先。

## 三条硬边界

1. **只读父项目**：不得新增 / 修改 / 删除 `..`（父项目根）下的任何文件。
   需要父项目的参数、算法思路时，读出来、复制到本目录并注明 `文件:行号` 出处。
2. **不使用模拟器**：本子项目全部在 JVM 上离屏渲染（CPU），不装包、不起 AVD、不抢渲染池。
3. **性能不设限**：本阶段的渲染时间和内存**不作为判据**。禁止用"一体机跑不动"为理由
   砍采样数、砍层数、砍噪声细节。性能是父项目集成时的独立课题（见 `docs/decisions/`）。

## 构建与渲染

```powershell
# 在 E:\SpaceTraveler 下执行
.\gradlew.bat -p pre_dev_celestial_lab test                 # 单测（含确定性锁）
.\gradlew.bat -p pre_dev_celestial_lab run --args="render planet --size 1024 --seed 7"
.\gradlew.bat -p pre_dev_celestial_lab run --args="render surface --size 1024 --seed 7 --view horizon"
.\gradlew.bat -p pre_dev_celestial_lab run --args="render system --size 1024 --seed 7 --view orrery"
.\gradlew.bat -p pre_dev_celestial_lab run --args="render system --size 1024 --seed 7 --view detail --body saturn"
.\gradlew.bat -p pre_dev_celestial_lab run --args="sweep --count 6 --size 768"
```

产物在 `out/`（PNG + `metrics-*.md`），**可随时重建**；要长期保留的结论进 `docs/findings/`。

## 交付判据

一轮改动**必须有**：

1. 至少一张 `out/` 下的新图（或明确的"这轮不出图，只改参数解析"说明）；
2. `out/metrics-*.md` 里的客观指标（平均亮度、对比度、饱和像素比、色域覆盖）；
3. `docs/findings/` 里一条对比记录（这一轮比上一轮好在哪、差在哪）。

## 详细规则

- [`.cursor/rules/predev-parent-readonly.mdc`](.cursor/rules/predev-parent-readonly.mdc)
- [`.cursor/rules/art-first-quality-gate.mdc`](.cursor/rules/art-first-quality-gate.mdc)
- [`.cursor/rules/deterministic-generation.mdc`](.cursor/rules/deterministic-generation.mdc)

## 技能

- [`.cursor/skills/celestial-look-sweep/SKILL.md`](.cursor/skills/celestial-look-sweep/SKILL.md) —— 天体外观迭代闭环
- [`.cursor/skills/surface-world-sweep/SKILL.md`](.cursor/skills/surface-world-sweep/SKILL.md) —— 地表世界迭代闭环

## 收尾自检

```powershell
git -C .. status --porcelain | Select-String -NotMatch 'pre_dev_'
```

必须没有输出。
