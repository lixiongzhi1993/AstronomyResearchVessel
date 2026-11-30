# BUG-0215：出舱后走/移动一段距离，全景不见了、退回房间

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-27 |
| 最后更新 | 2026-11-27 |
| 状态 | 已修复 · 待真机人眼 |
| 复现次数 | 1 |
| 影响模块 | `locomotion` / `surface`（表象在此，根因一半在平台） |
| 回归锁 | `HoloportDriverTest.出舱地表不执行房间中心限制`（出舱不拒绝 / 舱内仍拒绝） |
| 相关文档 | [修改报告](../changes/2026-11-27-egress-panorama-kept-and-forensic-view.md) · KB C89 · [`avatar-and-locomotion.md`](../design/avatar-and-locomotion.md) §2.1 |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「当前出舱后，玩家移动一定的距离似乎就会脱离全景范围回到房间场景。」

| 关键词 | 说明 |
| --- | --- |
| `脱离全景` / `回到房间场景` / `全景边界` | 用户措辞 |
| `safeGuardOutOfBoundary` | 平台日志里的真实判据 |
| `SeeThroughStateChanged` / `needsPass` / `clearTexture` | 护界接管合成的日志串 |
| `ROOM_TOO_FAR` | 应用侧的同名"太远"拒绝 |

**可观察的行为**：

- 出舱落地后，头部**物理**位置走出安全区，画面从"天空 + 地形"变成一整片平色（房间 / 透视合成），
  再走回来才恢复。
- 应用侧没有任何「N 米后切回房间 Stage」的逻辑；Stage 一直是同一份地表世界。

**不成立的行为**（用来排除误解）：

- **不是**"离飞船太远"导致的：世界平移 723 m 后画面仍然是天空 + 地形，护界一直是 `false`。
- **不是** Stage 切换 / `StageStyle` 变化：同一个 Stage 没变过。
- **不是**应用自己能关掉的：`safeGuardEnabled` 是系统态。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（Emulator 6.2.1 / OS 6），出舱地表 Stage |
| 前置 | `land 5 2 23 10` → `landing start` → `egress` |
| 步骤 | 1. 出舱站在地表；2. 把头部**物理**前移 4 m（模拟器用 `pico-cli capture camera move` 的 `kind=move`）；3. 截屏 |
| 触发概率 | 必现（越过安全区即触发） |

## 3. 根因

**一句话**：PICO OS 的护界（safeGuard）在头部物理位置越界后接管合成，应用画面被整体丢弃；
应用侧另有一条「离房间中心 > 1.2 m 就拒绝对齐」的规则让远距离移动**走不通世界平移**这条路。

- 根因 A（平台，`SPR-SeeThroughRenderManager`）：越界后
  `needsPass=true, clearTexture=true, safeGuardOutOfBoundary=true` ⇒ 应用画的东西不被合成。
  关不掉（无 API）。
- 根因 B（应用，`locomotion/HoloportDriver.settleToPlayer`）：`headGround` 离 `roomCenter`
  超过 `ROOM_CENTER_MAX_OFFSET_M = 1.2 m` 时返回 `HoloportSettleRefusal.ROOM_TOO_FAR`，
  **出舱态也生效** ⇒ 世界平移被拒绝 ⇒ 只剩"人真的走"这一条路 ⇒ 必然撞上根因 A。

两条必须同时成立才会表现为"移动一段就退回房间"：只有 A 时用户还能用摇杆走（不满足时），
只有 B 时出舱走不动但画面不消失。

**为什么以前没发现**：`ROOM_TOO_FAR` 是为舱内房间写的（`roomCenter` = Stage 原点 = 玩家脚下），
舱内测试永远在 1.2 m 内，从来没触发；出舱态直接复用了同一个 `HoloportInput` 默认值。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | `HoloportInput` 新增 `enforceRoomCenterLimit: Boolean = true`，出舱传 `false` | `locomotion/HoloportDriver.kt`、`surface/adapter/SurfaceWorldRig.kt` |
| 2 | 新增取证指令 `avatar travel <米> [yaw°]`（世界平移，不物理位移） | `debug/command/DebugCommandParser.kt`、`SurfaceWorldRig.debugTravel` |

**不变式**：

> 出舱态下 `headGround` 距 Stage 原点任意远都不产生 `ROOM_TOO_FAR`；舱内态下超过 `1.2 m` 仍产生。
> 且任何"远距离移动"都改变 `累计平移`，不改变 PICO OS 的 `safeGuardOutOfBoundary`（保持 `false`）。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 单测 `HoloportDriverTest` | 出舱不拒绝 / 舱内仍拒绝两条用例 | `JVM 已验证` |
| 模拟器：物理前移 4 m | 日志 `safeGuardOutOfBoundary=true`；同机位连拍 3 次 **MD5 完全相同**（`均值=70.78 方差=26.88`） | `模拟器已验证` |
| 模拟器：移回原位 | `safeGuardOutOfBoundary=false`；帧 `均值=128.83 方差=61.58`（天空 + 地形恢复） | `模拟器已验证` |
| 模拟器：`avatar travel` 累计 723.47 m | 画面仍是天空 + 地形，护界始终 `false` | `模拟器已验证` |
| 模拟器：`avatar stick 0.8 0` 6 s | 累计 723.47 → 729.59（+6.12 m），护界始终 `false` | `模拟器已验证` |

**未验证的部分**：

- 真机的安全区半径与判定方式（可能是用户画的边界，不是 1.5 m 球）。
- 真机上"世界平移"是否也参与护界判定（模拟器上头部读数不随世界平移变化）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "*HoloportDriverTest"
```

人工 / 日志判据（无法 JVM 化时）：

- `.\tools\debug\send-command.ps1 "avatar travel 300 0"` 数次后 `avatar status` 的 `累计平移` 递增；
- `adb logcat -s SPR-SeeThroughRenderManager:W` 里 `safeGuardOutOfBoundary` **全程 false**；
- `python tools/emulator/shot.py <png> --burst 4`，帧的方差 > 30（平画面的方差 ≈ 26 且三次连拍 MD5 相同）。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **"退回房间"先看平台日志，不要先翻 Stage 代码**：`safeGuardOutOfBoundary` 一行就能定性，
   而且它解释了为什么"应用什么都没做，画面却没了"。
2. **模拟器的 `capture camera move kind=move` 会移动物理头部**，取证时用它做位移会把自己弄出安全区，
   之后拿到的所有帧都是同 MD5 的平画面。位移一律用 `avatar travel`，相机只用 `in-place` 转向。
3. **平画面不等于"没渲染"**：本次一度判成"地形变黑"，实际是被护界清掉的合成。
   判据要用「同机位三次连拍 MD5 是否相同 + 方差」，而不是亮度。

**如果只能留一句**：远距离移动必须是"世界动、人不动"——人一旦真的走远，平台会把应用画面整个拿走，应用无解。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-27 | 模拟器 | 出舱后物理走出安全区（4 m） | —（首次） | — |

## 9. 未决 / 边界

- 真机安全区与"世界平移是否参与护界判定"未验证。
- `avatar travel` 只作调试后门：**不得**成为产品航段（`first-principles.mdc` §四），
  若以后要做快速旅行，必须换成可见中间帧的连续运动学。
