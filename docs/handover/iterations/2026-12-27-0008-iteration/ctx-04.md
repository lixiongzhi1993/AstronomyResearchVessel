# 上下文检查点 C4：第一阶段模拟器通过转教程

- 时间：2026-12-27 00:57:09
- 触发原因：threshold
- 运行目标：卫星系统与分段发现式教程，串行开发，每阶段先模拟器验收再转段

## 1. 当前计划与状态

T1、T2 完成。现在只做 T3、T4 教程。T5 维护索引并收尾。

## 2. 已完成的工作（含证据）

docs/changes/2026-12-27-moons.md 及 artifacts/moons-tutorial 中三组截图、receipts.txt、moon-all2.log。

## 3. 关键决策与依据

模拟器通过，商城收藏走命令，点选面由单测覆盖。天文和示意模型约定见阶段报告。

## 4. 不可丢的事实

独立 MoonTutorial AVD emulator-5626；.moonqa 包，开发 HTTP 经 adb forward tcp:18626 tcp:8766。artifacts/moons-tutorial/cmd.py 保留回执，shot=名称 调用工具连拍。模拟器禁用宿主音频。

## 5. 卡点与绕过

无。非真机、非发布构建，原有修改与历史证据均保留。

## 6. 下一步

读取 update-voice 和教程现状，落实启动与发现事件、存档及物体问答，再验模拟器。
