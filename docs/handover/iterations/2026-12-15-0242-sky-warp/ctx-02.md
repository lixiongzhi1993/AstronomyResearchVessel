## 1. 当前计划与状态
docs/plans/2026-12-15-sky-warp.md，任务状态见 state.json。
## 2. 已完成的工作（含证据）
T1–T4 已实现。模拟器右窗旧版 before.png 与新版 sky.png 右上天区确认糊斑消失。group2.png 团光点偏暗，grow.png 星系核心过曝，改为取 26 格中心点核和 GLSL 按峰值压高光，执行 all3.log 全套复验。
## 3. 关键决策与依据
星点与底图分离，纵深与投影分离。保留真实星表、团成员、145° 与默认 4K。
## 4. 不可丢的事实
模拟器 emulator-5554，工具 .tmp-shots/sky-warp/，源码以 app/src/main/java/com/spacetraveler 为根。
## 5. 卡点与绕过
真机未授权，仅做模拟器与 JVM。工作区并行变化，不覆盖座舱改动。
## 6. 下一步
按 state.json 继续覆盖回归、取证和验收。
