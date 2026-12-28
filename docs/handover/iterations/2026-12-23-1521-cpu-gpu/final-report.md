# 自主迭代报告：2026-12-23-1521-cpu-gpu

- 目标：动态天空跟随真实位置，保留画质，以有界缓存降低 CPU 和 GPU 压力，保护帧率
- 生成时间：2026-12-23 16:33:02

## 1. 本轮自主迭代完成的工作

- **T1（P1）P1 复现迟到与折返，审查坐标和性能方案**：证据 app/build/sky-audit-ca1e37dc-evidence/README.md 与 measurements.txt 复现 7.84→6.84 停船千帧无补单、折返误绑和 PGC10009 盘面亮度跳变
- **T2（P1）P1 修复异步重烘跟随、实际位置与方位积分**：证据 新增 4 条回归改前全红，修改后 4 类 46 例全绿，见 .tmp-shots/sky-red.log 和 sky-t2.log
- **T3（P1）P1 接入统一位置、存档、母星系和舷窗旋转**：证据 sky-t3.log 既有套件，sky-before.log 新增落点、姿态、航段、HOME 和存档回归全部通过
- **T4（P2）P2 优化缓存、烘焙与换图，测量画质和开销**：证据 sky-before.xml 和 sky-after.xml 五组整图哈希和面积亮度差相同，暖机后六图中位 647.5→370.5ms；缓存和放大回归并入 T5
- **T5（P2）P2 集成测试、设备复核、文档索引和报告**：证据 docs/changes/2026-12-23-dynamic-sky.md、measurements.txt。单测7372通过、1跳过，隔离APK构建和索引通过。模拟器停船1885.363 ly时跟随追上。未验真机帧率。

## 2. 不可抗力卡点与绕过

- 无

## 3. 已解决卡点

- B1 / T5：复测包升级后 AVD 系统服务循环重启，ADB offline。保留原盘，隔离冷启动 → 原盘保持离线且没有修复。副本启动未保留应用列表，独立安装QA包成功，完成飞行追赶和帧时间测量。

## 4. 未完成与仍阻塞

- 无

## 5. 上下文检查点

- C1 `ctx-01.md`（threshold）
- C2 `ctx-02.md`（threshold）
- C3 `ctx-03.md`（threshold）
- C4 `ctx-04.md`（pre-final）

## 6. 验证与证据缺口

- 所有已完成任务均登记了证据。模拟器验证已完成，头显帧时间、GPU 计时、切换观感和近期存档尚未验证。
- 见[变更与实测](../../../changes/2026-12-23-dynamic-sky.md)、[测量摘录](measurements.txt)和[模拟器隔离记录](research-1-topic.md)。

## 7. 调研与产物

- R1 `research-1-topic.md`：模拟器离线时独立数据盘复测
- 账本：`E:\pico\SpaceTraveler\docs\handover\iterations\2026-12-23-1521-cpu-gpu\state.json`
