# BUG-0429 · 片尾点击控制条仍停在收起状态

| 项 | 值 |
| --- | --- |
| 发现 | 2026-12-26，本机视频回归 |
| 复现 | 窗口播放时等待进度条自动收起。自然结束，点击「▴ 控制条」 |
| 影响 | 暂停和片尾没有进度更新时，无法立即操作播放、定位和音量 |
| 状态 | 模拟器已验证，真机待验 |

## 定位

`diagnose4/perf/ui5Summon-act.json` 里操作执行成功，`media status` 回读已显示。再次查询仍只有收起状态的按钮。修改播放音量，按钮和进度条立即出现。随后设置进度 35%，画面可以正常变绿。[首次操作](../../artifacts/rc102-stability-1226/diagnose4/perf/ui5.out)与[刷新后的操作](../../artifacts/rc102-stability-1226/diagnose4/perf/ui7.out)分开保存。

显隐由纯 Kotlin 状态机持有。Compose 只订阅播放快照。进度持续变化时会顺便刷新显隐，片尾快照不再变化，点击只改了状态机的字段。

## 修复

`MediaBarState` 在显隐翻转时发一次通知，`MediaScreenPage` 订阅该布尔值。未改变计时、指针命中或自动收起规则。进度条向辅助功能公开 0 到 1 的区间和定位动作，触控与该动作共用同一回调。

## 复测清单

1. `MediaBarStateTest.visibilityChangesNotifyWindowEvenAfterTheLastPlaybackFrame` 验证自动收起、重复召唤、停止推进和手动关闭，重复操作不发第二次通知。
2. 片尾点击控制条后，立即查询到播放按钮与进度，期间不修改其他设置。在单关键帧 12 秒样片上定位至 35%，核对暂停时间、绿色画面和续播到蓝色。
3. 返回浏览并再次播放。另验沉浸控制条的召唤与自动收起。

`inspect5` 模拟器复测在片尾点击后能立即操作进度条，暂停回读 4.2 秒。见[操作](../../artifacts/rc102-stability-1226/diagnose5/perf/ui8.out)、[画面](../../artifacts/rc102-stability-1226/diagnose5/perf/ui8Green.png)和[像素计数](../../artifacts/rc102-stability-1226/diagnose5/perf/ui8-pixels.json)。后续检测须同时核对控件树和实际动作结果。

## 正式原包

[原包 R32、R33](../testing/release-102-stability-1226/cases.csv) 使用单关键帧 12 秒色标视频。自然结束后，可重新调出控制条，定位至 35% 后暂停回读 4200 ms，并核验绿色画面、续播切为蓝色及自然结束。
