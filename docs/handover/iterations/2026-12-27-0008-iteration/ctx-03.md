# 上下文检查点 C3：卫星视图接线和全量单测

- 时间：2026-12-27 00:39:26
- 触发原因：threshold
- 运行目标：卫星系统与分段发现式教程，串行开发，每阶段先模拟器验收再转段

## 1. 当前计划与状态

T2 P1 已构建，下一步验证独立 AVD。

## 2. 已完成的工作（含证据）

artifacts/moons-tutorial/moon-all2.log。全量 7451 项，7450 通过、1 跳过。新增 MoonViewsTest 覆盖半径、线宽、主从坐标与命中。

## 3. 关键决策与依据

太空使用 SystemOrbitRings.moonPathsOf，实景细线同色，未分辨时渐隐。MoonDiagram 按同母序号展开。旧桌面不启用。

## 4. 不可丢的事实

开发包 app/build/moons-tutorial/outputs/apk/debug/app-debug.apk，.moonqa 后缀，artifacts/moons-tutorial/boot.ps1 启动 emulator-5626 MoonTutorial。

## 5. 卡点与绕过

首次旧计数和主类规模等失败留在 views1 和 failures-all1。重跑通过。

## 6. 下一步

验证太空、HUD、驾驶台、商城和沉浸星图。记录后再进入教程。
