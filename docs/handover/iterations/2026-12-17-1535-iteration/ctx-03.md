# C3 唱片松手结算与占用顺序
## 1. 当前计划与状态
T1 T2 通过，T3 T4 复测。P3 交互，详见 docs/plans/2026-12-17-grab.md 和 state.json。
## 2. 已完成的工作（含证据）
用户补充只有抓握再松开才能结算。HeldRecord.destination 判平板再判轨道，未命中不收回。首轮全量三处失败已修正并复跑 second.log。
## 3. 关键决策与依据
优先保证已有抓握，重叠仅决定新抓握。同手同窗一秒内二次按下，平板中心 30 cm 先于轨道。
## 4. 不可丢的事实
工作树含其他未提交改动。模拟器 emulator-5582，佐证存 artifacts/grab1217，应用 com.spacetraveler。
## 5. 卡点与绕过
无。合成手势无法评价真实遮挡。
## 6. 下一步
安装 emulator-5582，使用 artifacts/grab1217/qa.py 注入，检查抓握、舷窗、唱片，完成文档索引。
