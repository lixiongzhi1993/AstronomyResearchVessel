# v1.0.3 手眼交互评估

## 1. 源码与判定依据

本轮对应自适应轨道修正后的 v1.0.3（15）签名包与同源诊断变体。旧包手眼结果留在[此前的报告](../release-103-1227/hand-eye.md)。开始其他功能用例前先验证本节的权限与输入。

- [LaunchActivity](../../../app/src/main/java/com/spacetraveler/platform/LaunchActivity.kt) 在前台恢复后才提交下一条系统权限请求。[PermissionQueue](../../../app/src/main/java/com/spacetraveler/platform/PermissionQueue.kt) 一次只取一项。回调为空时允许两次重试，明确拒绝后不会自动弹回。同一进程恢复授权时继续检查采样。
- [HandPoseSource](../../../app/src/main/java/com/spacetraveler/avatar/adapter/HandPoseSource.kt) 与 [EyeTrackingSource](../../../app/src/main/java/com/spacetraveler/gaze/adapter/EyeTrackingSource.kt) 查找 Activity 并排队。核对 [BUG-0411](../../bugs/BUG-0411-hand-tracking-permission-never-requested.md) 时，逐个比较请求、系统选择、回调、授权结果与有效眼追或手部关节。设备报告支持也须有输入消费记录才能判手势成功。
- [座舱](../../../app/src/main/java/com/spacetraveler/tablet/PortholeEditorHost.kt) 先判可见课程卡及命中，再路由捏合。脱离课程卡的注视应能操作外部物件。HUD 直接捏合、系统注视捏合和真实抓放分项记录。剑指下划要有 HUD 状态变化，手枪指向不得混同。重复按住、错误目标和松开均单验。
- [头姿源](../../../app/src/main/java/com/spacetraveler/tablet/HmdPoseSource.kt) 校验四元数并派生前向。[内容空间入口](../../../app/src/main/java/com/spacetraveler/tablet/ContentSpaceInput.kt) 对位置、方向和姿态分别做一次相应变换。[沉浸媒体](../../../app/src/main/java/com/spacetraveler/media/adapter/MediaImmersivePage.kt) 与地面使用同一入口。用非零平移、非单位朝向与头向回退检查方向一致性。

设备分为 PICO 6.2.1 的权限和普通操作、6.3 的模拟关节、同源诊断包的内部回读。模拟关节可检验应用对输入的处理。真机精度和舒适度保留独立项目。

## 2. 新装、权限和重进

本轮固定签名包 SHA-256 为 `1aac76b8e67d8524b8a4c2a7b791de76b23d5e597bc0865393ac9676227ddf31`。先在独立 6.2.1 环境走首次允许、拒绝、系统恢复、重进四步，再进入普通操作测试。采样质量用可用样本数和样本总数表达。

| 入口 | 进程 | 观察 |
| --- | --- | --- |
| 首次分别允许 | 5184 | 支持 26 关节，眼样本 804/806 |
| 拒绝手和眼 | 6704 | 两次回调 denied、retry=false，HUD 使用头向 |
| 系统恢复 | 6704 | 眼样本 347/348，HUD 恢复眼追 |
| 保留授权冷启 | 8089 | 眼样本 1553/1554，输入模式 1 |

见[首次授权对照](../../../artifacts/release-103-rc4/hand-results.json)和[冷启动记录](../../../artifacts/release-103-rc4/release/permission-reboot.out)。另有 14 个与手、眼、权限、教学卡交互相关的单测套件，合计 113 项全部通过，已计入[全量单测](../../../artifacts/release-103-rc4/unit.csv)。

## 3. PICO 6.3 关节与教程

在独立的 6.3 实例安装相同原包。驱动完成 97 条输入，其中 58 条带 26 关节。按应用响应、控件回读和截图逐项判定，驱动完成本身不能代表 UI 动作成功。[输入和回执](../../../artifacts/release-103-rc4/hands/gestures.csv)及[事件时间线](../../../artifacts/release-103-rc4/hands/timeline.log)保留原始顺序。

| 同档进程 | 教程勾选 | 实际触发 |
| --- | --- | --- |
| 5083 | 否 | 首次关 HUD 触发剑指两句，同局再开关未重复 |
| 7306 | 否 | 恢复 hud.gesture 已见状态，关 HUD 不再重复。首次接触物品栏、平板、窗口、其他三屏、星图放置与使用、行星与卫星、驾驶组件、唱片机时分别讲解 |
| 29722 | 是 | 重新讲解 HUD、舷窗、位置屏和驾驶组件。重听额外播放同一句，同局重新到达同一节点没有自动重讲 |

[共记录 34 次语句播放](../../../artifacts/release-103-rc4/hands/lessons.csv)，涉及 13 个发现主题。教学卡的[重听、快进和跳过](../../../artifacts/release-103-rc4/hands/release/checkedHide-reach.txt)均返回成功。近窗口前看到[完整教学卡](../../../artifacts/release-103-rc4/hands/release/nearReplay.png)，再次[操作重听](../../../artifacts/release-103-rc4/hands/release/nearReplay.out)使位置课的播放序号从 6 增为 7。

## 4. 物品、星图与驾驶

- 两次长捏“帮助”各触发一次打开，脱靶捏合无打开事件。手枪指向计数从 0 到 2，无确认或剑指上下划动作。
- [行星系层](../../../artifacts/release-103-rc4/hands/release/navStar-06.png)和[木卫一预览](../../../artifacts/release-103-rc4/hands/release/focusIo-02.png)能辨认卫星与主轨的相对位置。商城按旧眼点选到了海卫二，没有确认收藏。用新布局找到木星的四个入口后才选木卫一，卡片库存 1 降到 0。[用静音样片生成唱片并上轨](../../../artifacts/release-103-rc4/hands/release/orbitIo-motion.log)，记录 slot=0、半径 0.200 米、唱片直径 0.030 米。
- 首次模拟握杆时星图仍在前面，收到拖图事件。收纳后分别从四个相邻位置完成抓放。另一次持杆 6.321 秒，依次看到[左偏高亮](../../../artifacts/release-103-rc4/hands/release/leverHeldDuring-burst/f1.png)、[回中](../../../artifacts/release-103-rc4/hands/release/leverHeldDuring-burst/f2.png)、[释放后熄灭](../../../artifacts/release-103-rc4/hands/release/leverHeldReleased.png)。

## 5. 仍需关注

- 20.9 秒模拟长保持中出现一次约 193 毫秒的松开再抓。长捏收星图时曾重新进入预览，空间校准曾中断预览。保留[原始输入](../../../artifacts/release-103-rc4/hands/release/input.jsonl)与[运行日志](../../../artifacts/release-103-rc4/hands/release/live.log)。
- 远处星图重置在普通眼手回放中没有确认成功，收纳平板后以[手柄扳机](../../../artifacts/release-103-rc4/hands/release/resetController-motion.log)重置成功一次，过渡中拒绝了重复输入。
- 首次权限路径拒绝了录音。[该模拟器未列出系统语音识别服务](../../../artifacts/release-103-rc4/hands/release/speech-providers.txt)，也没有接入真实语音。普通入口无法验证语音召唤和蜂鸟落手。蜂鸟已能飞行、巡游、停栖和采蜜。文字问答、眼射线和真机语音分别记录。

## 6. 同源诊断的事件核对

眼位固定、视线正前。在同源 Perf 设备单独复核两条输入路径。将 HUD 调至方位 −28°、仰角 11°，平板图标的命中点为 (0.38, 0.19)。直接捏合两次，每次保持约两秒，只产生一次切换。随后把 HUD 转到 −113°，确认脱靶，第三次捏合未打开平板。关闭调试手后，独立发送两次 GAZE_PINCH 按下与释放，平板再次放出并收回。[事件记录](../../../artifacts/release-103-rc4/lessons/perf/handAligned.out) 与[应用日志](../../../artifacts/release-103-rc4/lessons/perf/edges-aligned.txt) 可复核。

[四屏问答](suite/guideGaze.txt)中，左右各偏移 30°，上、下各偏移 15°，图标与询问焦点在四屏均一致。把右侧平板移至视线正前，再收起改为星图，最近命中目标距离分别为 0.533 和 0.700 米。这里只提供了诊断问句，未测量语音转文字的准确率。
