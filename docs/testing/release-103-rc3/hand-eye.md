# v1.0.3 手眼交互评估

## 1. 源码与判定依据

本表只收录修正航向与单位后的签名原包与同源诊断变体。旧包手眼结果留在[此前的报告](../release-103-1227/hand-eye.md)。开始其他功能用例前先验证本节的权限与输入。

- [LaunchActivity](../../../app/src/main/java/com/spacetraveler/platform/LaunchActivity.kt) 在前台恢复后才提交下一条系统权限请求。[PermissionQueue](../../../app/src/main/java/com/spacetraveler/platform/PermissionQueue.kt) 一次只取一项。回调为空时允许两次重试，明确拒绝后不会自动弹回。同一进程恢复授权时继续检查采样。
- [HandPoseSource](../../../app/src/main/java/com/spacetraveler/avatar/adapter/HandPoseSource.kt) 与 [EyeTrackingSource](../../../app/src/main/java/com/spacetraveler/gaze/adapter/EyeTrackingSource.kt) 查找 Activity 并排队。核对 [BUG-0411](../../bugs/BUG-0411-hand-tracking-permission-never-requested.md) 时，逐个比较请求、系统选择、回调、授权结果与有效眼追或手部关节。设备报告支持也须有输入消费记录才能判手势成功。
- [座舱](../../../app/src/main/java/com/spacetraveler/tablet/PortholeEditorHost.kt) 先判可见课程卡及命中，再路由捏合。脱离课程卡的注视应能操作外部物件。HUD 直接捏合、系统注视捏合和真实抓放分项记录。剑指下划要有 HUD 状态变化，手枪指向不得混同。重复按住、错误目标和松开均单验。
- [头姿源](../../../app/src/main/java/com/spacetraveler/tablet/HmdPoseSource.kt) 校验四元数并派生前向。[内容空间入口](../../../app/src/main/java/com/spacetraveler/tablet/ContentSpaceInput.kt) 对位置、方向和姿态分别做一次相应变换。[沉浸媒体](../../../app/src/main/java/com/spacetraveler/media/adapter/MediaImmersivePage.kt) 与地面使用同一入口。用非零平移、非单位朝向与头向回退检查方向一致性。

设备分为 PICO 6.2.1 的权限和普通操作、6.3 的模拟关节、同源诊断包的内部回读。模拟关节不是头显上的真人手眼输入，真机精度与舒适度保留独立项目。

## 2. 签名包的权限和采样

在空档 PICO 6.2.1 上，包哈希与[本地构建](../../../artifacts/release-103-rc3/release/original-hash.txt)一致。先完成下表，再启动舷窗与其他操作。相关手眼、教程路由和空间输入的 14 套 [JVM 测试](../../../artifacts/release-103-rc3/unit.csv)合计 112 项通过。

| 阶段 | PID | 手部服务 | 有效眼样本 | 指向 |
| --- | ---: | --- | ---: | --- |
| 首装分别允许两项 | 5207 | 26 关节可用 | 1025/1026 | 眼追 |
| 撤权后冷启，两项均拒绝 | 6770 | 未授权 | 无 | 头向 |
| 进程内恢复 | 6770 | 26 关节可用 | 267/268 | 眼追 |
| 保留授权冷启 | 8155 | 26 关节可用 | 923/924 | 眼追 |

[授权与回调顺序](../../../artifacts/release-103-rc3/hand-events.log)、[三段样本](../../../artifacts/release-103-rc3/hand-results.json)、[拒绝时头向回退](../../../artifacts/release-103-rc3/release/denied.log)和[冷启后的样本](../../../artifacts/release-103-rc3/release/permission-reboot.out)分开核对。模式四次均为 1。手部服务就绪只证明设备报告支持。动作认定还需要关节输入、命中事件及对应的界面或对象变化。
