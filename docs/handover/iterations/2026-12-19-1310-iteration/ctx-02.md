# 上下文检查点 C2：校准、布局、模拟器初验

- 时间：2026-12-19 13:27:15
- 触发原因：threshold
- 运行目标：空间重定位与分组摆放

## 1. 当前计划与状态

T1 T2 已完成，T3 P2 设备布置联调，随后 T4 P3 交互、T5 P1 全量验证和索引、T6 P2 设备记录。

## 2. 已完成的工作（含证据）

6.2.1 只读模拟器 5588，WorldAnchor 三次稳定，ROOM READY 25 墙、遮挡 48/48。suite1 7276 例仅结构预算失败，已清无用 import 并收紧预算待复测。

## 3. 关键决策与依据

显式房间根和双向变换。主源 SDK 世界锚，按原 UUID 持久恢复；网格在房间空间确认。

## 4. 不可丢的事实

代码见 RoomCalibrationSession、RoomCalibration、RoomWorldRoot、RoomMonitor、CabinLayoutSession。验证 .tmp/room/mirror.gradle，调试 extra.OPEN_STAGE true，工具 send-command.ps1 端口 8766。

## 5. 卡点与绕过

无真实设备。旧工作树已有方形舷窗等改动要保留。

## 6. 下一步

查回正前后与冷启，做错误路径加固，重跑全套和文档。
