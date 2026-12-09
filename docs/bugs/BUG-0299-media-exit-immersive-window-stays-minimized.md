# BUG-0299：退出 180°/360° 沉浸后播放窗口没回来，之后调试指令全部排队

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-07 |
| 最后更新 | 2026-12-07（真机验收通过） |
| 状态 | 已修复 · 真机已验证 |
| 复现次数 | 1 |
| 影响模块 | `media`（`adapter/MediaImmersivePage`） |
| 回归锁 | 无纯函数可锁（窗口容器状态在平台侧）；用下方日志判据复测 |
| 相关文档 | [`changes/2026-12-07-media-immersive-floating-bar-and-browser-ux.md`](../changes/2026-12-07-media-immersive-floating-bar-and-browser-ux.md) |

## 1. 现象（关键词优先）

> **用户原话**：（自查发现，非用户报告）

| 关键词 | 说明 |
| --- | --- |
| `窗口恢复=false` | `MEDIA-IMMERSIVE: 已退出沉浸（…）舱内Stage回来=true 窗口恢复=false` |
| 退出沉浸后窗口不见了 / 只剩舱内 | 玩家从 180°/360° 退出后回到舱内，多媒体窗口仍处于最小化 |
| `已排队，pending=N，下一帧执行` | 退出后 `media status` / `media theater` 全部超时 |
| `尚未取得指令通道消费者身份` | 宿主在抢通道时打的重试日志 |
| `MEDIA-SCREEN` | 相关日志前缀（窗口页帧循环） |

**可观察的行为**：

- 180° 沉浸播放中发 `media immersive off`：Stage 切回舱内成功、日志写
  `舱内Stage回来=true 窗口恢复=false`。
- 之后 `media status` 返回 `已排队，pending=1，下一帧执行；本次未在 1800 ms 内执行`，
  并且长时间不消失。
- 画面侧：回到舱内后看不到多媒体窗口（它仍是最小化态），窗口页的帧循环没有恢复。

**不成立的行为**（用来排除误解）：

- 不是 Stage 切换失败：同一行日志里 `舱内Stage回来=true`，`MEDIA-STAGE[debug]: 已打开 UniverseStage`。
- 不是调试通道丢了：`DEBUG-CMD: 交接完成，活跃消费者已切到下一个 Stage` 正常打出。
- 不是播放器坏了：`phase=ENDED/PLAYING` 与进度照常刷新（进沉浸前那一份读数）。
- 不是 `minimize` 没生效：进沉浸时 `窗口最小化=true`，窗口确实被收起。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（Emulator 6.2.1 / Spatial SDK 6.2.8） |
| 前置 | 系统显示屏（`MediaScreen`，tag=`session`）已打开，正播 180° 或 360° |
| 步骤 | 1. `media open` → 2. `media source <180 视频>` 进沉浸 → 3. `media immersive off` |
| 触发概率 | 必现 |

## 3. 根因

**一句话**：进沉浸时用**带 tag** 的 `minimizeWindowContainer(id, tag)` 收起了
「同 id + 该 tag」那个窗口实例，退出时却用**只给 id** 的 `restoreWindowContainer(id)`
去恢复 —— 平台认不回那个实例，返回 `false`，窗口继续最小化。

- 根因（`media/adapter/MediaScreenPage.kt:LaunchedEffect(immersive)`）：
  `navigator?.minimizeWindowContainer(MediaPanelSpec.WINDOW_ID, MediaPanelSpec.WINDOW_TAG)`。
- 根因（`media/adapter/MediaImmersivePage.kt:exitImmersive`）：
  `handle.restoreWindowContainer(MediaPanelSpec.WINDOW_ID)` —— **少了 tag**。

**为什么它会连带把调试指令卡住**：窗口最小化时 `MediaScreenPage` 的帧循环停摆
（`ON_STOP` 里已经 `DebugCommandChannel.release`），而窗口页在非沉浸态是**不 claim** 的
（设计如此，避免和舱内宿主抢通道）。窗口没恢复 ⇒ 窗口页永远回到"不 claim"的状态，
宿主虽持有通道，但窗口容器的 Compose 树没有重新可见 ⇒ 页面的播放状态与读数更新都停在退出前那一拍；
调试请求在服务器侧堆到超时（`pending=N`）。这条因果链是**现象放大**，不是第二个 bug。

**为什么以前没发现**：以前退出沉浸是关窗口（`closeWindowContainer`）或从没跑完
"进沉浸 → 退沉浸"一整圈；`restoreWindowContainer` 的返回值只写进日志、没人对过。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 退出沉浸的恢复改走带 tag 的重载：`restoreWindowContainer(WINDOW_ID, WINDOW_TAG)` | `media/adapter/MediaImmersivePage.kt` |

**不变式**：

> 任何 `minimizeWindowContainer(id, tag)` 收起过的窗口，恢复时**必须**用同一对
> `(id, tag)`；只给 id 的重载只对"平台默认窗口"有意义。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器日志 | `MEDIA-IMMERSIVE: 已退出沉浸（debug）舱内Stage回来=true 窗口恢复=true` | `模拟器已验证` |
| 模拟器读数 | 退出后 `media status` 立即返回，`沉浸=否`、`phase=PLAYING/ENDED` 正常 | `模拟器已验证` |
| 单测 | `:app:testDebugUnitTest` 全绿（该缺陷无纯函数面） | `模拟器已验证` |
| **真机 · 进入**（2026-12-07 20:25:18，`PICO Space Pro / PB3110MGLB140225B`，`media source` 180° SBS 后 `media immersive on`） | `MEDIA-SCREEN: 沉浸中，窗口预览面已收起；窗口最小化=true（控制条移到沉浸 Stage）`；人眼确认标题栏 / 底板 / 缩放边缘**全部不可见** | `真机已验证` |
| **真机 · 退出**（20:29:04、20:32:19 两次） | `MEDIA-IMMERSIVE: 已退出沉浸（debug）舱内Stage回来=true 窗口恢复=true 投影=不变`，紧随 `MEDIA-PLAYER: 窗口恢复（不自动播）`；退出后 `media status` 立即返回，无 `已排队，pending=` | `真机已验证` |

**真机复测记录（2026-12-07）**

| 项 | 命令 / 判据 | 结论 |
| --- | --- | --- |
| 进入沉浸收窗口 | `media immersive on` → `logcat -s SpaceTraveler \| Select-String 窗口最小化` | `窗口最小化=true`，画面无窗口残留 |
| 退出恢复（往返 2 次） | `media immersive off` → `Select-String 窗口恢复` | 两次均 `窗口恢复=true`，无窗口丢失 / 无重复窗口 |
| 调试通道未卡 | 退出后立即 `media status` | 立即回包（`沉浸=否`），未出现 BUG-0299 的 `pending` 堆积 |

**未验证的部分**：

- 从**地表 Stage** 进沉浸再退出这条来源（`MediaOriginBookkeeper` 记的是 `SurfaceStage`）没有单独复跑。
- 沉浸中由玩家用**系统按钮**最小化 / 恢复窗口（E4）未做。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest
```

人工 / 日志判据：

- `media source <180 视频>` 进沉浸 → 等 5 s → `media immersive off` → 等 5 s；
- `logcat | Select-String "窗口恢复="` 必须出现 `窗口恢复=true`；
- 之后 `media status` 必须**立即**返回（不出现 `已排队，pending=`）。

## 7. 踩坑教训

1. **收 / 放必须是同一把钥匙**：`minimize` 与 `restore` 的重载形状不一致时，
   失败是静默的 `false`，日志里只有一行布尔值，很容易被当成"平台就是这样"。
2. **窗口最小化会停掉整条 Compose 帧链**：任何"窗口页每帧发布 / 认领"的设计都必须先问
   "窗口被收起时谁接棒"，否则现象会伪装成"调试通道坏了"。
3. 排查这类"指令没执行"时，先看**消费者是谁**（`端口归属=`），再看**它还在不在跑**——
   这次的消费者没丢，是"跑它的那棵树不可见了"。

**如果只能留一句**：窗口的收与放用同一对 `(id, tag)`，别用"差不多"的重载。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-07 | 模拟器 6.2.1 | 180° 沉浸中 `media immersive off` | —（首次） | — |

## 9. 未决 / 边界

- 无。
