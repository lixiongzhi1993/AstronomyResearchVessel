# 上下文检查点 C9：两阶段已按序完成模拟器验证，转入 T5

- 时间：2026-12-27 03:27:15
- 触发原因：threshold
- 运行目标：卫星系统与分段发现式教程，串行开发，每阶段先模拟器验收再转段

## 1. 当前计划与状态

T1 至 T4 已完成。T5 需同步卫星现行设计、验收页、索引及账本。用户要求逐一开发，两个阶段均在转段前完成了独立验证。

## 2. 已完成的工作（含证据）

卫星见 docs/changes/2026-12-27-moons.md。教程见 docs/changes/2026-12-27-discovery-tutorial.md。最终 discovery5.log、discovery5-tests、checkedV5-test.log、checked5-complete.log、hud4-eyes.log、fresh-first-state.txt 与 receipts.txt 在 artifacts/moons-tutorial。

## 3. 关键决策与依据

使用独立调试包与两份独立 AVD，均已结束。专题一太阳系 33 颗主要卫星，局部示意轨道。专题二五章 16 句，13 个发现主题，眼追问答和首用去重。允许日常教学提问，桌面星图继续停用。

## 4. 不可丢的事实

最终全测 7465 项含 1 既有跳过，零失败。语音库 1066 份和 2989 种问法，增 26 改 28 复用 1012，另有 44 段课件和 25 张天文卡。四屏逐一实测模拟器眼追，脚本文本走识别结果入口。

## 5. 卡点与绕过

开场早关 HUD、旧四屏语料、遮挡手模已修复并复测。模拟器抢先查询及半帧保留，正式取证只引用可用画面。真人手眼和设备收音仍未验证。

## 6. 下一步

先核验文档与 T1 设计差异，补齐 docs/testing/moons-tutorial-1227/report.md 和本地 review.html。按 maintain-index 更新索引，检查地址、变更范围、账本报告和 verify。不要修改既有本地成果和发布包。
