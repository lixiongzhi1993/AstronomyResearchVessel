# v1.0.3 手眼交互评估

## 1. 源码与判定依据

本表只收录修正航向后的签名原包与同源诊断变体。旧包手眼结果留在[此前的报告](../release-103-1227/hand-eye.md)。开始其他功能用例前先验证本节的权限与输入。

- [LaunchActivity](../../../app/src/main/java/com/spacetraveler/platform/LaunchActivity.kt) 在前台恢复后才提交下一条系统权限请求。[PermissionQueue](../../../app/src/main/java/com/spacetraveler/platform/PermissionQueue.kt) 一次只取一项。回调为空时允许两次重试，明确拒绝后不会自动弹回。同一进程恢复授权时继续检查采样。
- [HandPoseSource](../../../app/src/main/java/com/spacetraveler/avatar/adapter/HandPoseSource.kt) 与 [EyeTrackingSource](../../../app/src/main/java/com/spacetraveler/gaze/adapter/EyeTrackingSource.kt) 查找 Activity 并排队。核对 [BUG-0411](../../bugs/BUG-0411-hand-tracking-permission-never-requested.md) 时，逐个比较请求、系统选择、回调、授权结果与有效眼追或手部关节。设备报告支持也须有输入消费记录才能判手势成功。
- [座舱](../../../app/src/main/java/com/spacetraveler/tablet/PortholeEditorHost.kt) 先判可见课程卡及命中，再路由捏合。脱离课程卡的注视应能操作外部物件。HUD 直接捏合、系统注视捏合和真实抓放分项记录。剑指下划要有 HUD 状态变化，手枪指向不得混同。重复按住、错误目标和松开均单验。
- [头姿源](../../../app/src/main/java/com/spacetraveler/tablet/HmdPoseSource.kt) 校验四元数并派生前向。[内容空间入口](../../../app/src/main/java/com/spacetraveler/tablet/ContentSpaceInput.kt) 对位置、方向和姿态分别做一次相应变换。[沉浸媒体](../../../app/src/main/java/com/spacetraveler/media/adapter/MediaImmersivePage.kt) 与地面使用同一入口。用非零平移、非单位朝向与头向回退检查方向一致性。

设备分为 PICO 6.2.1 的权限和普通操作、6.3 的模拟关节、同源诊断包的内部回读。模拟关节不是头显上的真人手眼输入，真机精度与舒适度保留独立项目。

## 2. 签名原包与系统权限

[Manifest](../../../artifacts/release-103-final/release/manifest.txt) 的空间、录音、手、眼声明齐全。[相关 14 套测试](../../../artifacts/release-103-final/baseline/hand-suites.csv) 112 项通过，包含权限排队、手势采样、追踪入口、教学射线与头姿换算。以下是实际运行的独立结果。

| 场景 | PID | 手部 | 眼追 | 证据 |
| --- | ---: | --- | --- | --- |
| 新档、麦克风拒绝 | 5215 | 单独申请后 26 关节服务可用 | 945 / 947 | [请求与回调](../../../artifacts/release-103-final/hand-events.log) |
| 撤权冷启，两个弹窗均拒绝 | 6767 | 未授权 | HUD 无数据，仍可进舱 | [界面与选择](../../../artifacts/release-103-final/release/testDeny.out) |
| 同进程恢复两项 | 6767 | 重新报告可用 | 475 / 476 | [按进程分段](../../../artifacts/release-103-final/hand-results.json) |
| 再次冷启 | 8182 | 维持授权 | 1,862 / 1,864，HUD 取眼追 | [重启回读](../../../artifacts/release-103-final/release/permission-reboot.out) |

PICO 6.2.1，Arv103Rel，emulator-5630，输入模式始终为 1。[设备包摘要](../../../artifacts/release-103-final/release/original-hash.txt)匹配。上表记录进程内眼追样本计数，分母包含应用判为不可用的样本。撤权和重授在隔离测试实例内进行。HE01、02、03、13、14 均通过。
