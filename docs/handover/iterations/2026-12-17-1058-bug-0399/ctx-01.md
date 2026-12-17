# 上下文检查点 C1：定位与约束

- 时间：2026-12-17 11:00:37
- 触发原因：threshold
- 运行目标：BUG-0399 优先，保画质的分阶段加载和飞行优化

## 1. 当前计划与状态

T1 完成，T2 P1 进舱，T3 P1 飞行，T4 验收，T5 真机。

## 2. 已完成的工作（含证据）

调研 R1 已落盘。旧实测 .tmp-qa1217/retest/log.txt 5448–5478，吸积环主线程约 2.8 s。

## 3. 关键决策与依据

见 docs/plans/2026-12-17-frame-streaming.md。地球两图原有 poll 仍同步创建。

## 4. 不可丢的事实

SDK 6.2.8。UniverseStage.kt 的 SpatialView 等 assets，editor.supplyAssets 合流。两处门见 PortholeEditorHost.kt 11591 / 11634。

## 5. 卡点与绕过

adb 未见头显，先测只读模拟器。保留原工作树和 BUG-0398。

## 6. 下一步

先改冷启，再做预取，构建复测。
