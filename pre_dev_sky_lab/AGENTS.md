# 子项目约定（每次进入本目录必读）

本目录是 `E:\SpaceTraveler` 的**预研子项目**：星系 / 星系团的天球背景，**美术效果最优**优先。

## 三条硬边界

1. **只读父项目**：不得新增 / 修改 / 删除 `..`（父项目根）下的任何文件。
   需要父项目的天球参数、星表、贴图尺寸约定时，读出来复制到本目录并注明 `文件:行号`。
2. **不使用模拟器**：全部在 JVM 上离屏渲染，不装包、不起 AVD。
3. **性能不设限**：不因为"一体机跑不动"降分辨率 / 减层数。性能是集成时的独立课题。

## 构建与渲染

```powershell
# 在 E:\SpaceTraveler 下执行
.\gradlew.bat -p pre_dev_sky_lab test
.\gradlew.bat -p pre_dev_sky_lab run --args="render galaxy --width 2048 --seed 7"
.\gradlew.bat -p pre_dev_sky_lab run --args="render cluster --width 2048 --seed 7"
.\gradlew.bat -p pre_dev_sky_lab run --args="cubemap --face 512 --seed 7 --mode galaxy"
.\gradlew.bat -p pre_dev_sky_lab run --args="sweep --count 6 --width 1024 --mode galaxy"
```

## 交付判据

1. 一张可复现的天球图（equirect PNG）+ 同名指标 md；
2. `docs/findings/` 一条对比记录；
3. 若改动了"天空里有什物"的结构（新增层 / 去掉层），同步 `docs/decisions/`。

## 详细规则

- [`.cursor/rules/predev-parent-readonly.mdc`](.cursor/rules/predev-parent-readonly.mdc)
- [`.cursor/rules/sky-art-first.mdc`](.cursor/rules/sky-art-first.mdc)
- [`.cursor/rules/sky-observable-truth.mdc`](.cursor/rules/sky-observable-truth.mdc)

## 技能

- [`.cursor/skills/sky-backdrop-sweep/SKILL.md`](.cursor/skills/sky-backdrop-sweep/SKILL.md) —— 星系 / 星系团天球迭代
- [`.cursor/skills/sky-cubemap-export/SKILL.md`](.cursor/skills/sky-cubemap-export/SKILL.md) —— 导出运行时用的立方体贴图

## 收尾自检

```powershell
git -C .. status --porcelain | Select-String -NotMatch 'pre_dev_'
```

必须没有输出。
