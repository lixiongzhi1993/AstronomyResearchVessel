# 手眼交互评估

## 静态检查

2026-12-27，以本轮签名 ARM64 包为准。应用清单含空间、手部、眼追与录音权限，未设置调试或诊断入口。[构建清单](../../../artifacts/release-103-1227/release/manifest.txt)与[单测汇总](../../../artifacts/release-103-1227/unit.csv)可查。涉及 avatar、gaze、PermissionQueue、HudPointer 与教程动作、调度、射线的 15 个套件合计 125 项。

- [启动 Activity](../../../app/src/main/java/com/spacetraveler/platform/LaunchActivity.kt)在恢复状态逐个请求权限，按实际结果完成请求。[权限队列](../../../app/src/main/java/com/spacetraveler/platform/PermissionQueue.kt)同一时间只保留一个在途请求，空结果按取消处理，最多补两次，明确拒绝不自动重弹。
- [手部](../../../app/src/main/java/com/spacetraveler/avatar/adapter/HandPoseSource.kt)与[眼动](../../../app/src/main/java/com/spacetraveler/gaze/adapter/EyeTrackingSource.kt)均先取得 Activity，再设置已申请标记。[座舱](../../../app/src/main/java/com/spacetraveler/tablet/PortholeEditorHost.kt)保留宿主上下文。地表与沉浸媒体分别使用所在场景的上下文。已核对 [BUG-0411](../../bugs/BUG-0411-hand-tracking-permission-never-requested.md) 的防回归点。
- [开场](../../../app/src/main/java/com/spacetraveler/content/LaunchScene.kt)把练习动作限制在指定教学物件。正式舱内先判断可见教学面板范围，按下事件单次交给目标，脱离面板后恢复正常命中。稳定视线由有效眼追或头向回退得到。手、眼模式、捏合按下次数、松手及最终应用状态需要分别验明。
- 源码审阅不代替操作结果。下文区分模拟器真实系统弹窗、模拟器软件生成的眼手关节、应用内诊断命令和实体头显。

## 6.2.1 原包首装、拒绝和恢复

2026-12-27 04:26，先记录第一阶段评估。独立实例 Arv103Rel，序列号 emulator-5630，支持 ARM64 和 x86_64。安装后[哈希一致](../../../artifacts/release-103-1227/release/original-hash.txt)，普通 MAIN 入口。手、眼权限初始为未授予，输入模式在启动前、授权后和同进程恢复后均为 1。

| 步骤 | 实际结果 | 结论 |
| --- | --- | --- |
| 首装请求 | PID 5115。空间、录音、手部、眼追依次弹窗。允许空间，拒绝录音，逐项允许手、眼。两项均有独立系统回调及授权状态。手部服务支持 26 关节，眼追有效 892/893。 | 通过 |
| 撤权拒绝 | 隔离实例关闭进程后撤权，从正常入口冷启并明确拒绝手、眼。PID 6741，权限分别为 false，HUD 无眼追数据，仍能进舱。 | 通过 |
| 同进程恢复 | 使用模拟器权限管理分别恢复两项授权，PID 6741 未变。手部服务重新可用，眼追有效 380/381。该步用于诊断恢复。 | 通过 |
| 再次冷启 | PID 8227，手、眼授权均保留，眼追有效 1018/1020，HUD 选择眼追。拒绝麦克风后仍可操作。 | 通过 |

[首次权限与回调](../../../artifacts/release-103-1227/release/first.out) · [拒绝和恢复](../../../artifacts/release-103-1227/hand-results.json) · [重启](../../../artifacts/release-103-1227/release/permission-reboot.out)

首项结论为权限、服务和眼追输入通过。6.2.1 未提供有效双手动作证据，命中和脱靶留给 6.3 模拟关节与辅助输入分列检查。无法据此认定实体头显手势通过。

## PICO 6.3 的眼手动作

独立模拟器 Arv103Hands（emulator-5636）。从普通入口安装同一签名包，[安装后读回哈希](../../../artifacts/release-103-1227/hands/release/first-hash.txt)。输入来自 SDK 的模拟关节、眼追和指针。逐次比对[注入请求](../../../artifacts/release-103-1227/hands/release/input.jsonl)、[动作列表](../../../artifacts/release-103-1227/hands/gestures.csv)与[应用回调](../../../artifacts/release-103-1227/hands/timeline.log)。SDK 送出动作记录本身无法说明应用是否执行。

| 场景 | 观察 |
| --- | --- |
| 眼手点击 | 固定头姿，两次分别保持 1.60 和 1.65 秒。每次“帮助”打开一次。[空白处对照](../../../artifacts/release-103-1227/hands/release/tapMiss1After-ui.json)保持原页。 |
| 剑指 | 明确上划隐藏，下划展开。未勾选冷启存档可记住已听过的提示。初次卡片见[动作画面](../../../artifacts/release-103-1227/hands/release/firstHide.png)。 |
| 手枪指向 | 舱内指向计数按次从 0 到 2。手枪确认没有增加，姿态过渡短暂进入剑指分类，没有剑指滑动动作，平板留在主屏。没有把出舱移动算入。 |
| 驾驶杆 | [操作前](../../../artifacts/release-103-1227/hands/release/checkGrip.png)杆竖直。7.75 秒轨迹中[向左偏转](../../../artifacts/release-103-1227/hands/release/pilotNormal-burst/f1.png)高亮，随后[回位](../../../artifacts/release-103-1227/hands/release/pilotNormal-burst/f5.png)熄灭。抓住至放开 6.282 秒。[底座](../../../artifacts/release-103-1227/hands/release/baseHold-motion.log)在握拳后 3.022 秒自锁定。 |
| 长时间持握 | 单列[20.9 秒轨迹](../../../artifacts/release-103-1227/hands/release/stickLeft-motion.log)。持续握拳的中途出现一次放开，约 50 ms 后抓回，未用短轨迹覆盖该现象。底座另一次自锁后也出现提前松开，移动终点未能稳定验证。 |
| 星图 | 从[物品栏](../../../artifacts/release-103-1227/hands/release/itemList.png)部署。正常入口展开、拖移、缩放、[捏选木卫一](../../../artifacts/release-103-1227/hands/release/chart.log)及收回。重置使用手柄，测试后回到眼手模式。详细限制见[现场记录](findings.md)。 |

以上是隔离模拟器行为，无法据此测得真手遮挡、眼镜校准、真人误触率、双眼深度、舒适度和头显显示帧率。

### 同一存档的重复教学

SDK 共完成 55 条手部轨迹，其中 37 条带自定义 26 关节。部分为探索坐标或故意点空，不能按 55 次成功命中统计。系统指针与手柄不计入这个分母。[测试后手眼授权](../../../artifacts/release-103-1227/hands/release/end-permissions.txt)仍为 true，[输入模式](../../../artifacts/release-103-1227/hands/release/hand-end-mode.txt)仍为 1，[最终哈希](../../../artifacts/release-103-1227/hands/release/after-hash.txt)与待交付 APK 一致。

| 开场选择 | 进程 | 同档结果 |
| --- | --- | --- |
| 关闭 | 5206 | 首次剑指上划隐藏后出现两句提示，本局再隐藏不重复。 |
| 关闭 | 7354 | 上一局记录的 hud.gesture 已见，再隐藏没有重复。全部未见的 12 个主题随实际操作触发。 |
| 重新开启 | 3863 | 读回 13 个主题且 repeat=true。首次隐藏后再次出现教学卡。[操作三个按钮](../../../artifacts/release-103-1227/hands/release/checkedHide-reach.txt)都成功，播放路由从 hudopen 重播到 hudopen，再切至 hudclose。跳过后[下一次隐藏](../../../artifacts/release-103-1227/hands/release/onceClose-scope.log)未重播。 |

[分句事件表](../../../artifacts/release-103-1227/hands/lessons.csv)中的播放次数包含手动重听。热区通过真实渲染节点操作，卡片的重听、快进和跳过由测试驱动激活，不计作手势命中。蜂鸟只有听到“过来”才进入等待落手的状态。模拟器没有可用的语音样片输入，实际手背姿态与无口令行为有[单独记录](../../../artifacts/release-103-1227/hands/release/silentBird-motion.log)。没有打开宿主麦克风。

木卫一从[商城选择](../../../artifacts/release-103-1227/hands/release/chipIo-01-ui.json)开始，入库后用隔离媒体库的 8 秒静音样片[生成唱片](../../../artifacts/release-103-1227/hands/release/pickSample-07-ui.json)。[展开全息球](../../../artifacts/release-103-1227/hands/release/ioPreview.png)，模拟手握住，拖离超过 5 cm，携带到钢琴旁并放开。5 ms 后[记录上轨](../../../artifacts/release-103-1227/hands/release/orbitIo-motion.log)，槽位 0、半径 0.200 m、球直径 0.030 m，解包 1 首。本项验证生成、抓放与加载，不评价声音。
