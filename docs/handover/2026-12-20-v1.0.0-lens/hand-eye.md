# 手眼交互评估

**正式包验收未通过。** 两次首装 ANR 都在主线程等待 SDK 创建网格。运行时已有手部服务与有效眼动证据，尚缺真机手指运动和命中验证。详见[完整报告](report.md)和[按包区分的用例表](cases.csv)。

下表路径相对于[证据目录](../../../artifacts/release/v1.0.0-lens/evidence/index.csv)。

| 用例 | 证据 |
| --- | --- |
| 首次授权及第一起 ANR，PID 5436 | cold-default-permissions.txt、hand-ui.json、eye-ui.json、both.log、eyecheck.log、release-events.txt、[房间遮挡线程栈](room-anr.txt) |
| 手眼拒绝及同进程恢复，PID 7177 | denied-permissions.txt、restored-permissions.txt、recovered-live.log |
| 独立新档不预授权，PID 3477 | solo/cold-default-permissions.txt、solo/retry-lastanr.txt、solo/retry-live.log、[驾驶舱](solo-cabin.png) |
| 整机重启，PID 3373 | resume/review.log、resume/monitor-ui.json、resume/provider-last.txt、resume/outcome-ui.json |
| 再次首装，PID 4825 | live/anr-ui.json、live/check-events.txt、[开场线程栈](launch-anr.txt) |
| 重启应用后，PID 6677 | live-repeat/first-cabin-permissions.txt、live-repeat/rep-live.log、[驾驶舱](current-cabin.png) |
| 辅助包模拟捏合和抓取 | inputs.log、edge.log、edges.txt、record.log、record2.log、grip-result.log |
| 手眼、空间及权限筛选单测 | jvm-summary.txt、[单测套件](jvm.csv) |
