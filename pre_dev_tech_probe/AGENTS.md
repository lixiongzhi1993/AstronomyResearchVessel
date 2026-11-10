# 子项目约定（每次进入本目录必读）

本目录是 `E:\SpaceTraveler` 的**预研子项目**，与父项目是"只读借阅"关系。

## 三条硬边界

1. **只读父项目**：不得新增 / 修改 / 删除 / 移动 `..`（父项目根）下的**任何**文件。
   包括 `app/`、`docs/`、`tools/`、`settings.gradle.kts`、`.cursor/`。
   需要看就直接读；需要摘抄代码就复制到本目录并注明出处（`文件:行号`）。
2. **不改父项目工程**：不把本目录 `include` 进父项目 `settings.gradle.kts`；
   不向父项目 `gradle/libs.versions.toml` 加依赖。本目录自己声明依赖。
3. **不启动模拟器**：本子项目的开发与验证一律在 JVM 上完成。
   允许**只读**访问一台**已经在运行**的设备/模拟器（`adb logcat -d` / `dumpssys` / `pidof`），
   不得 `install` / `push` / `shell rm` / `reboot`，不得启动或重启模拟器。

## 构建与运行

```powershell
# 在 E:\SpaceTraveler 下执行（复用父项目 wrapper）
.\gradlew.bat -p pre_dev_tech_probe build        # 编译 + 单测
.\gradlew.bat -p pre_dev_tech_probe run --args="doctor"
.\gradlew.bat -p pre_dev_tech_probe run --args="map"
.\gradlew.bat -p pre_dev_tech_probe run --args="find 星尘"
.\gradlew.bat -p pre_dev_tech_probe run --args="log --grep STAR-DUST --lines 80"
```

## 产出位置

| 类型 | 位置 | 是否入库 |
| --- | --- | --- |
| 可重跑的报告（源码地图、日志切片） | `out/` | 否（gitignore） |
| 需要长期保留的结论 | `docs/findings/` | 是 |
| 技术取舍 | `docs/decisions/` | 是 |

## 收尾自检

```powershell
# 父项目工作区里，除 pre_dev_* 之外不应出现新的改动
git -C .. status --porcelain | Select-String -NotMatch 'pre_dev_'
```

有输出就是越界了，先撤回，再继续。

## 详细规则

- [`.cursor/rules/predev-parent-readonly.mdc`](.cursor/rules/predev-parent-readonly.mdc)
- [`.cursor/rules/tech-probe-evidence.mdc`](.cursor/rules/tech-probe-evidence.mdc)
- [`.cursor/rules/no-emulator-mutation.mdc`](.cursor/rules/no-emulator-mutation.mdc)

## 技能

- [`.cursor/skills/parent-code-map/SKILL.md`](.cursor/skills/parent-code-map/SKILL.md) —— 生成父项目结构地图
- [`.cursor/skills/read-runtime-log/SKILL.md`](.cursor/skills/read-runtime-log/SKILL.md) —— 只读取运行日志
