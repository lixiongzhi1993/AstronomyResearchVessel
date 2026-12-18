# 上下文检查点 C2：教程与配音初版

- 时间：2026-12-18 13:17:20
- 触发原因：threshold
- 运行目标：极光号可选互动新手教程

## 1. 当前计划与状态

T1–4 开发完成待测。T5 需 JVM、模拟器和维护索引。

## 2. 已完成的工作（含证据）

tools/companion_voice/tutorial.py --check 20 段，build.py --check 1011 条，增 11 条。编译日志 .tmp-tutorial-build.log。

## 3. 关键决策与依据

按用户补充把单独录音条目上限调到 3000，多种问法不重复计。原 200 MB 预算按相同比例扩到 600 MB。完成课程调用 deployAfterTutorial，跳过回原路径。

## 4. 不可丢的事实

tutorial/ 实现练习、道具、手模、状态机、面板和配音。content/LaunchScene 控制延迟装舱。TEST_INTRO 为自动进场入口。SDK 与 AVD 见环境手册。

## 5. 卡点与绕过

首次长句已缩短，网络中断后命中缓存补齐。模拟器启动中 .tmp-tutorial-emu.log。

## 6. 下一步

检查编译、补单测、模拟器截图与隔离输入回放。
