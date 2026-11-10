# BUG-0017：行星系跃迁档撞向恒星不强制退出 —— 卡在 JUMP_SYSTEM、速度不变、恒星钉在前方

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-03 |
| 最后更新 | 2026-11-03 |
| 状态 | 已修复 · 待模拟器人眼 |
| 复现次数 | 1 |
| 影响模块 | `surface`（判据）/ `tablet`（组合根）/ `flight`（档位） |
| 回归锁 | `SurfaceProximityTest`（`干扰触发后非亚光速档都必须压下来`） |
| 相关文档 | [BUG-0007](BUG-0007-sublight-brake-noop.md)（同档空操作类）· `SurfaceProximity.shouldApplyForcedSublight` |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「当前在恒星附近跃迁直接撞向恒星，没有实现强制退出，而是卡在行星系跃迁档，速度不变且恒星一直在前方」

| 关键词 | 说明 |
| --- | --- |
| `行星系跃迁` / `JUMP_SYSTEM` | HUD 档位名 |
| `强制退出` / `SURFACE-GATE` | 设计里的干扰退档 |
| `速度不变` / `恒星一直在前方` | 卡住时的观感 |
| `shouldApplyForcedSublight` | 本修复新增的纯函数判据 |

**可观察的行为**：

- 靠近恒星时档位停在 `JUMP_SYSTEM`（或其它高于亚光速的档），**不会**落到亚光速；
- 日志里没有 `SURFACE-GATE: 受到天体干扰，强制退出… → 亚光速`；
- 系内船位在跃迁档下不积分 → 半角卡死、恒星方位与大小几乎不动；
- 速度读数保持跃迁档量级（ly/s）。

**不成立的行为**：

- 不是 [BUG-0007](BUG-0007-sublight-brake-noop.md)（那是已经在亚光速时 `setTier` 空操作）；
- 不是升档锁没生效（升档锁只挡**再往上**，不负责把已在跃迁档的船拉下来）。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（用户报告）；JVM 可锁判据 |
| 前置 | 已在某恒星系（`location.systemId != null`）；半角接近或超过 72.5°；档位为 `JUMP_SYSTEM`（或充能后进入跃迁） |
| 步骤 | 1. 超巡靠近恒星 2. 在干扰边缘升到行星系跃迁 3. 继续朝恒星 4. 看是否强制退到亚光速 |
| 触发概率 | 必现（判据是档位相等比较） |

## 3. 根因

**一句话**：强制退档写成了 `needForceSublight && tier == SUPERCRUISE`，跃迁档整段空转。

- 根因 A（`tablet/PortholeEditorHost.kt:advanceSystemCruise`）：
  干扰成立后只在超巡档调用 `setTier(SUBLIGHT)`。`JUMP_SYSTEM` / `JUMP_GALAXY` / `JUMP_CLUSTER` 一律忽略。
- 根因 B（同函数）：系内船位只在 `SUPERCRUISE` / `SUBLIGHT` 下积分。
  升到跃迁档后半角冻结；若冻结点已过退出角，A 又不退档 → 永久卡住。
- 根因 C（跃迁时间线）：即使退档，若 `warp.isChargingUp` / `isInTransit` 仍为真，
  下一帧时间线会与亚光速档冲突；必须先 `abortWarp()`。

**为什么以前没发现**：调试摆位强制设超巡（`installDebugPlanetNearby`），
验收路径永远走 `tier == SUPERCRUISE` 分支；跃迁档近恒星没有单测。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 新增 `shouldApplyForcedSublight(interference, alreadySublight)` | `surface/SurfaceProximity.kt` |
| 2 | 组合根：干扰成立且非亚光速 → 先 `abortWarp()`（若在充能/途中）再 `setTier(SUBLIGHT)` | `tablet/PortholeEditorHost.kt` |
| 3 | 日志改为「强制退出{原档名} → 亚光速」，并注明是否中止跃迁 | 同上 |
| 4 | 单测锁住"非亚光速必须压 / 已是亚光速不空操作 / 无干扰不压" | `SurfaceProximityTest` |

**不变式**：

> `shouldForceSublight(θ) && tier != SUBLIGHT` ⇒ 本帧结束后 `tier == SUBLIGHT`；
> 若本帧开始时 `warp.isChargingUp || warp.isInTransit`，则跃迁时间线必须已被中止。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `SurfaceProximityTest` | 新例通过；原有半角 / 回滞例仍绿 | JVM 已验证 |
| 全量单测 | 待本轮收尾跑 | — |
| 模拟器人眼 / 日志 | 朝恒星冲到 72.5° 应出现 `SURFACE-GATE: 强制退出行星系跃迁 → 亚光速` | **未验证** |

**未验证的部分**：模拟器上从 JUMP_SYSTEM 撞恒星的完整路径（需重装后推杆）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.surface.SurfaceProximityTest"
```

人工 / 日志判据：

- 半角 ≥ 72.5° 时，无论当前是超巡还是行星系跃迁，都必须落到亚光速；
- 若当时在充能/跃迁途中，同一行日志含「已中止跃迁」。

## 7. 踩坑教训

1. **"强制退超巡"命名会把实现带偏**：产品说的是"锁在低速"，不是"只退出超巡这一个枚举值"。
2. **调试摆位用超巡会掩盖跃迁档分支**：验收路径与真实推杆路径不一致时，条件分支等于没测。
3. **退档与跃迁时间线是两条状态机**：只改 `tier` 不 `abortWarp`，下一帧时间线会把你拉回去。

**如果只能留一句**：干扰退档的条件里不要写死某一个 `ThrottleTier` 枚举值。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-03 | 模拟器（用户） | 恒星附近行星系跃迁撞向恒星 | —（首次） | — |

## 9. 未决 / 边界

- 跃迁途中按**出发系**的船位算半角：若从恒星近旁起跳且半角仍 ≥ 72.5°，会中止跃迁 —— 这是有意的安全网；
  从远方起跳不受影响。
- 「系内挂着跃迁档但既不充能也不在途中」的死档（半角 < 72.5° 时）不在本 bug 范围；
  若再出现，应另开「系内禁止空挂 JUMP_*」的设计变更。
