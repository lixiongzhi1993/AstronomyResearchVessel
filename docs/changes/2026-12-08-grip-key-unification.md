# 修改报告：抓握键统一为「握拳」并每只手各判一次

- 日期：2026-12-08
- 触发：需求表 R5.2「望远镜镜筒 / 支架显示屏并入握拳语义」校对时发现左手走了另一条判据
  （`docs/requirements/tasks-2026-12-08-interaction-and-grab.md` §2.4）
- 影响面：设计（抓握键判据）· 代码（`interaction`、`tablet`、`avatar` 读口径）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 判据统一 | 右手按分类器的**握拳**，左手按 `HandFrame.gripAmount >= 0.5` | 手部追踪 / 调试注入**只认该侧去过抖的握拳**；只有手柄读握持强度 | 用户 2026-12-07 抓握规范「手保持握拳」 |
| 2 | 语义纠正 | `gripAmount` 在手部追踪里是 `pinchValue`（捏合强度），被当握持强度用 | 明确它只属于手柄；手部追踪忽略它 | `HandPoseSource.frameOf` 传的就是 `pinchValue` |
| 3 | 每侧独立 | 一个全局布尔 `cabinFistHeld` | 每只手一个 `HandGestureTracker`（`tablet/CabinFistKeys`） | 望远镜是双手设备，一个布尔会让另一只手退回平台强度 |
| 4 | 同侧去重 | 内联 `fistHands + controllerHands.filter { none }` | `GripKeySemantics.fistsBeforeControllers`（纯函数，有 JVM 用例） | 手部追踪常态给两只手，全并进来会把手柄位姿挤掉 |

## 2. 展开

### 2.1 为什么 `gripAmount` 不能当握拳

`HandPoseSource.frameOf(side, pose, gripAmount)` 的第三个实参是 `data.leftPinch?.pinchValue`，
即**捏合强度**。它表达"拇指与食指合上了多少"，与"整只手握住"不是同一个量：

- 捏合时手指是伸直的（食指与拇指相触），握拳时四指卷曲；
- 真机日志里常见 `尺度=0.040m 捏合=0.69`，此时手形不是拳。

旧代码的左手分支读它，结果是"捏一下 = 握拳"，而"真的握拳"不一定过 0.5。

### 2.2 逐处影响

| 落点 | 变化 |
| --- | --- |
| `advanceTelescopeView` | 每只手按 `GripKeySemantics.gripHeldOf(frame.source, cabinFistKeys.isFist(frame.side), frame.gripAmount)` 判；合并改纯函数 |
| `advanceCockpit` 的 `gripHeld` | 手部那一半改为右侧握拳；手柄那一半仍读强度（并集不变） |
| `advancePortholeGrab` / `advanceTelescopeGrab` / `advanceTabletGrab` | 读主手（右优先，只有一只手时就是那只手）的握拳，行为与旧 `cabinFistHeld` 一致 |
| 调试读数 `avatar gesture status` | 多一项 `左拳=`，便于真机确认两只手各自的状态 |
| 日志 | `CABIN-HAND: 握拳开始（抓握） · 右手 / 左手`（原来只有一行、不分左右） |

### 2.3 没覆盖的

- 左手没有独立的**剑指 / 捏合**分类：这两条是单手势命令，仍只认主手。若以后要"左手也能开 HUD"，
  必须在 `SwordFingerSwipeDetector` 层面加"哪只手在划"的仲裁，不是本报告的范围。
- 抓握**接触**判据（手球半径 0.055 m）未动：它属于 R9 / BUG-0304 已修的口径。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/grab-interaction.md` | 新增 §1.3「抓握键 = 握拳（按来源判）」；部位清单里望远镜 / 舷窗三行的接线状态改为已接线 |
| `docs/requirements/tasks-2026-12-08-interaction-and-grab.md` | R5.2 行状态改 ✅ |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `GripKeySemanticsTest`（8 例） | 捏合强度再高也不算握拳；握拳即抓握键；手柄阈值 0.5；同侧握拳优先 | 模拟器已验证（JVM） |
| 全量 `:app:testDebugUnitTest` | 5990 例绿 | 模拟器已验证（JVM） |
| 真机"左手握拳握镜筒" | 本轮未上真机 | 未验证 |

## 5. 未决问题

1. 左手的握拳分类精度与右手是否一致（都走 `HandGestureClassifier`，但真机未分别验收）。
2. 两只手**同时**握镜筒 / 支架屏时的仲裁仍是"离屏幕更近"，未在真机上验过手感。
