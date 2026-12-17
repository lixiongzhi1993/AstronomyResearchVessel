# BUG-0411：真机手势识别失效，`HAND_TRACKING` 权限从未弹出申请

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-18 |
| 最后更新 | 2026-12-18 |
| 状态 | 权限修复已真机验证 · 手势语义单独验收 |
| 复现次数 | 1 |
| 影响模块 | `avatar`、`tablet`（舱内手部采样） |
| 回归锁 | 无 JVM 锁（Android Activity 包装链与系统权限弹窗无法在 JVM 单测表达）；用真机日志判据，见 §6 |
| 相关文档 | `avatar/adapter/HandPoseSource.kt`、`tablet/PortholeEditorHost.kt` |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「检测真机状态，手势识别有问题」

| 关键词 | 说明 |
| --- | --- |
| 手势识别有问题 / 手势没反应 | 用户真机反馈 |
| `HAND: 没有 Activity，无法申请 HAND_TRACKING` | 启动日志直接证据 |
| `HAND: 数据源已启动 手柄=true 手部追踪=false 权限=未授予` | 手部通道未启动 |
| `HAND_TRACKING: granted=false` | `dumpsys package com.spacetraveler` 权限状态 |
| `支持=DEVICE_NOT_SUPPORTED` / `support=DEVICE_NOT_SUPPORTED` | 手柄降级通道也无数据 |
| `CABIN-GESTURE` 手帧 / 有手=0 | 手势统计无手部样本 |

**可观察的行为**：

- 真机 `PB3110MGLB140225B` 安装 Release `v0.8.3` 后，握拳、捏合、剑指、手枪指向等舱内手势全部无反应；
- 系统层手部追踪正常：`SPR-InteractionModeManager` 报 `xrDevice: HAND_TRACKING`，`PinchInputAction ... hand tracking = true` 且右手捏合计数持续增长；
- App 日志只出现 `手部追踪=false 权限=未授予`，没有任何 `CABIN-GESTURE` 手帧统计。

**不成立的行为**（用来排除误解）：

- 不是平台硬件或系统手部追踪故障：系统侧捏合事件正常产生；
- 不是手势分类器阈值问题：`HandTrackingProvider` 根本没有启动，采样不到一帧 26 关节数据；
- 不是手柄模式冲突：本机 `ControllerTrackingProvider` 返回 `DEVICE_NOT_SUPPORTED`，没有手部追踪就没有任何手帧。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 真机 PICO Space Pro（`PB3110MGLB140225B`，Android 16 / OS 6，手部追踪模式） |
| 前置 | 首次安装 Release `v0.8.3`，`com.picovr.permission.HAND_TRACKING` 未手动授权 |
| 步骤 | 1. 安装并冷启动 App 进入舱内<br>2. 做捏合 / 握拳 / 剑指手势<br>3. 观察手势交互与日志 |
| 触发条件 | 旧版舱内路径且手部权限未授予，其他入口已授权时可绕过 |

## 3. 根因

**一句话**：`PortholeEditorHost` 把 `applicationContext` 传给 `HandPoseSource`，而 `requestHandPermissionOnce()` 在确认能找到 Activity 之前就把 `permissionRequested` 置为 `true`，导致 `HAND_TRACKING` 运行时权限申请在该实例中被跳过。

- 根因 A（`tablet/PortholeEditorHost.kt` 构造参数与 `sampleCabinHand()` / `debugInjectCabinGesture()`）：
  `private val appContext: Context = context.applicationContext`，随后两处使用 `HandPoseSource(appContext)`。
  `Context.findActivity()` 沿 `ContextWrapper.baseContext` 向上找 Activity，`Application` 链上找不到 Activity，返回 `null`。
- 根因 B（`avatar/adapter/HandPoseSource.kt` 的 `requestHandPermissionOnce()`）：
  先执行 `permissionRequested = true`，再检查 `context.findActivity() == null` 就直接 `return`。
  该实例无法再次发起申请。其 context 固定，重试本身也无法修复错误的传参。外部授权后仍可通过权限检查。
- 根因 C（降级路径无兜底数据）：
  权限未授予 ⇒ `HandTrackingProvider.start()` 从不调用；回退 `ControllerTrackingProvider` 在纯手部追踪模式下 `support=DEVICE_NOT_SUPPORTED`，最终手帧恒为空。

**为什么以前没发现**：模拟器 / 旧测试多用手部追踪实验室设置或调试注入（`cabin hand` / `avatar gesture`），没有在真机首次安装的真实权限状态下验证过 `HAND_TRACKING` 弹窗；日志里 `没有 Activity，无法申请 HAND_TRACKING` 只打了一行，未作为发布前门禁检查。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | `PortholeEditorHost` 新增 `hostContext` 保存构造时的原始上下文（保留 Activity 包装链），两处 `HandPoseSource(...)` 改传 `hostContext` | `tablet/PortholeEditorHost.kt` |
| 2 | `requestHandPermissionOnce()` 先 `context.findActivity()`，拿到 Activity 后才置 `permissionRequested = true`；找不到 Activity 时允许后续重试，仅打一次降级日志 | `avatar/adapter/HandPoseSource.kt` |

**不变式**（修复后必须一直成立的那句话，写成可断言的形式）：

> `HandPoseSource` 构造传入的 `Context` 必须能经 `findActivity()` 找到 Activity；`permissionRequested` 仅在找到 Activity 后、调用 `ActivityCompat.requestPermissions(...)` 前置 `true`，表示本实例已开始尝试申请，不代表授权成功。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 真机 `pm grant com.picovr.permission.HAND_TRACKING` + 重启 | 权限状态变为 `granted=true`；日志出现 `HAND: 手部追踪可用（26 关节）support=SUPPORTED`、`HAND: 数据源已启动 手柄=true 手部追踪=true 权限=已授予`，`CABIN-GESTURE` 开始统计 `手帧=327（有手=148 系统捏合帧=45 判出捏合帧=38）` | `真机已验证` |
| 修复后重打 Release（SHA-256 `e0b7a40d…3507f`）+ 真机安装 | 先 `pm revoke` 清掉授权再冷启动，日志出现 `HAND: 已请求 com.picovr.permission.HAND_TRACKING，等待授权`；用户点允许后出现 `HAND: 手部追踪可用（26 关节）support=SUPPORTED`，`dumpsys package` 回读 `HAND_TRACKING: granted=true, flags=[ USER_SET … ]`，`CABIN-GESTURE` 统计到 `手帧=1273（有手=982）`，`lastanr` 无 ANR | `真机已验证` |
| 模拟器安装与冷启动 | 新包 sha256 与设备 `base.apk` 一致；`am start -W` 冷启 2854 ms，`FRAME: 间隔=50 ms`，无崩溃、`lastanr` 无 ANR；手部权限弹窗流程依赖进入舱内，模拟器本轮未进入该路径 | `模拟器已验证`（仅启动回归） |

**未验证的部分**（不许省略，没有就写"无"）：

- 新 Release 包未在模拟器上重跑完整自动化回放（本轮仅验证安装、冷启动、无 ANR 与稳态 50 ms 帧间隔）；
- 手势语义（握拳 / 剑指 / 手枪指向）仍需玩家在真机上继续体验确认，本记录只证明 26 关节手部数据已恢复。

### v0.8.3 原包复测（2026-12-18）

USB 真机重装，设备 base.apk SHA-256 与 §5 一致，未使用 pm grant。07:27:41 同一毫秒先记录申请再记录未授权，07:27:46 记录 26 关节可用。07:31:01 累计握拳 14、捏合 91、剑指 0、手枪指向 1，存在握拳结束事件。81 次直接点击中 72 次过期、9 次 HUD 无目标。平台点击另计 10 次，3 次有动作。计数不等同于有意操作次数，不能推算准确率。

首次进舱 EYE_TRACKING 未授权，HUD 退回头朝向。保留手部授权重启后 07:31:31 发起眼追请求，随后权限为 granted=true，HUD 取 EYE_POSE。首次进舱眼追未授权的原因尚未证实。眼追数据恢复不代表注视命中精度已验收。

重启后截至 07:34:31，握拳 5、捏合 8、剑指 0、手枪指向 4。直接点击 4 次中 HUD 认领 1 次、过期 3 次。最长连续捏合 1252 帧，缺少同步松手时刻，不能判定卡住。剑指、松开时延、瞄准精度和重复命中均未通过完整验收。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.avatar.*"
```

人工 / 日志判据（无法 JVM 化时）：

- 真机首次安装（先 `adb shell pm revoke com.spacetraveler com.picovr.permission.HAND_TRACKING` 或全新安装）冷启动后，logcat 必须出现 `HAND: 已请求 com.picovr.permission.HAND_TRACKING，等待授权`（而不是 `没有 Activity，无法申请 HAND_TRACKING`）；
- 用户点允许后，`dumpsys package com.spacetraveler | grep HAND_TRACKING` 必须为 `granted=true`，日志出现 `HAND: 手部追踪可用（26 关节）support=SUPPORTED`；
- 舱内做捏合 / 握拳手势，`CABIN-GESTURE` 行里 `手帧`、`有手` 在手处于追踪范围内时应增长，另核对各动作的进入、释放和实际交互；
- 源码静态检查：`PortholeEditorHost.kt` 内不得再出现 `HandPoseSource(appContext)`。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **运行时权限必须用能向上找到 Activity 的 Context**：`applicationContext` 只适合读资源 / 长生命周期持有，拿它调用 `requestPermissions` 会静默失败（`findActivity() == null`）。
2. **先找到 Activity 再标记尝试**。当前调用抛异常时不会自动清除此标记。
3. **降级链不能掩盖权限缺失**：等待授权时的 `手部追踪=false 权限=未授予` 属正常中间状态。拒绝记权限受限，找不到 Activity 或允许后仍未授权、持续无有效手帧才判失败。

**如果只能留一句**：给 `HandPoseSource` 的地方必须传带 Activity 包装链的 `Context`，找到 Activity 后再标记本次申请尝试。

## 8. 复现历史（旧 bug 复现时追加；首次修复也记一行）

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-18 | 真机 PICO Space Pro（`PB3110MGLB140225B`） | 首次安装 Release `v0.8.3`，未手动授权 `HAND_TRACKING` | —（首次） | — |

## 9. 未决 / 边界

- 修复包撤权冷启与授权恢复已完成，见 §5。预授权启动无需重复弹窗；
- `CABIN-GESTURE: 捏合已连续成立 144 帧（约 2.0 s）` 的告警与 [BUG-0405](BUG-0405-grab-recovery.md) 相关，属于另一个观察项，本记录不包含其修复。
