# BUG-0176：调试换系后降落状态跨系存活（阶段停在 DOCKED、落点沿用上一个系）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-23 |
| 最后更新 | 2026-11-23（当日修复：`SurfaceApproach.resetForDebugTeleport` + 宿主摆位入口统一归零） |
| 状态 | 已修复（模拟器已验证读数；真机未验证） |
| 复现次数 | 1（AI 在 `P2-B7` 恒星停靠验收中自查发现） |
| 影响模块 | `tablet`（组合根摆位入口）/ `autopilot`（`SurfaceApproach` 状态机） |
| 回归锁 | [`SurfaceApproachTest`](../../app/src/test/java/com/spacetraveler/autopilot/SurfaceApproachTest.kt)（`调试归零能从停靠态清回空闲` / `调试归零后可以重新开始接近`） |
| 相关文档 | [BUG-0170](BUG-0170-docked-lock-was-only-a-log.md)（同一对状态变量）、[`plans/2026-11-22-gap-closure-plan.md`](../plans/2026-11-22-gap-closure-plan.md) `P2-B7`、[`landing-and-terrain.md`](../design/landing-and-terrain.md) §7.4.4 |

## 1. 现象

> **来源**：AI 按 `P2-B7` 验收"恒星 5 m 停靠"后，直接发 `bh` 切到黑洞测试行星系，
> 再读 `landing status` 时发现模式 / 阶段自相矛盾，且下一个系的降落请求被上一个系的天体污染。

| 关键词 | 说明 |
| --- | --- |
| 换系后还是"已停靠" / 模式=FLIGHT 阶段=DOCKED / 离地=NaNm / 判定=NO_TERRAIN / 天体=— | 现场读数 |
| `bh` 之后 `landing start` 回"已开始接近"但一帧后自己退回 | 第二个症状 |
| `landing cancel` 回"已停靠，中止无效" | 用户能看到的拒绝话术 |
| `resetForDebugTeleport` / `resetLandingForDebugTeleport` | 修复入口 |

**成立**：

1. 恒星 5 m 停靠（`模式=LANDING 阶段=DOCKED 离地=5.000m`）后发 `bh`：
   `landing status` 读成 `模式=FLIGHT 阶段=DOCKED 地板=5.000m 判定=NO_TERRAIN 离地=NaNm 天体=—`。
   同一个状态机同时说"在飞"和"停在地上"。
2. 在这个状态下 `landing start` 回 **"已开始接近 天体=? 判定=NO_TERRAIN"**，
   随后（下一帧）又自己退回 `FLIGHT/IDLE` —— 因为落点仍是上一个系的天体。

**不成立**（排除误解）：

- 不是 `applyProximity` 的平坦场算错：新系里 `status` 的 `离地=黑洞:离面 656757.7 km` 正常；
  坏掉的是**降落的宿主状态**，不是接触面。
- 不是 BUG-0170 复现：那一条是"停靠态主动 `landing cancel`"留下矛盾读数，
  判据在 `cancelLanding` 的 `DOCKED` 早退；本次是**瞬移**没有归零，`cancelLanding` 根本没被调用。
- 不是"黑洞也该可降"：本 bug 与 `P2-B7` 的黑洞取舍无关；换到**任何**系都会跨系存活。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（`emulator-5554`），debug 包 + `OPEN_STAGE` 入口 |
| 前置 | 任意天体 5 m 停靠（本次用 `surface 150` → `landing start` → 太阳 `DOCKED 5.000 m`） |
| 步骤 | 1. `landing status` 确认 `阶段=DOCKED`；2. `bh`（或 `arrival` / `planet` / `moon` / `surface` / `land`）；3. 再读 `landing status` |
| 触发概率 | 必现（只要停靠后换系 / 换天体） |

## 3. 根因

**一句话**：所有调试摆位入口都只改"船在哪"，**没有改"降落状态属于哪颗天体"**；
而 `SurfaceApproach.cancel()` 按产品纪律对 `DOCKED` 拒绝归零，于是状态机与落点跟着船一起进了下一个系。

- 根因 A（`autopilot/SurfaceApproach.kt`）：没有"强制归零"入口。`cancel()` 的
  `if (phase == DOCKED) return` 是正确的产品约束（停靠只能靠起飞离开），
  但它让调试瞬移无路可走。
- 根因 B（`tablet/PortholeEditorHost.kt` 的 `installDebug*` 系列）：换系 / 摆位只写
  `systemCruise` / 档位 / 姿态，**不清** `surfaceMode`、`landingTargetCenterAu`、
  `landingTargetTerrain`、`landingReading`、`landingBodyLabel`、`landedLatched`。
- 根因 C（`requestLanding`）：落点非空就受理 —— 只判 `landingTargetCenterAu == null`，
  **不校验落点属于当前行星系**，所以"上一个系的落点"足够让它回"已开始接近"，
  直到 `advanceSurfaceApproach` 用它推不动才作罢。

**为什么以前没发现**：`P2-B7` 之前只有岩质天体与气巨能 5 m 停靠，
"停靠后换系"是这一轮才第一次被当作验收步骤走；而 `landing status` 只在有人专门读它时才暴露矛盾。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 新增 `SurfaceApproach.resetForDebugTeleport()`：强制回到 `IDLE`，悬停 / 保持高度回默认；**注释写明只给调试瞬移用** | `autopilot/SurfaceApproach.kt` |
| 2 | 新增宿主 `resetLandingForDebugTeleport()`：归零状态机 + `surfaceMode = FLIGHT` + 清落点 / 判定 / 天体名 / 锁存 + `terrainTakeoverLatch.reset()` | `tablet/PortholeEditorHost.kt` |
| 3 | 7 个摆位入口统一调用：`installDebugCenterBodyAhead` / `installDebugStarNear` / `installDebugPlanetAhead` / `installDebugMoonAhead` / `installDebugLand` / `installDebugArrival` / `installDebugBlackHoleTest` | 同上 |

**不变式**（可断言）：

> 调试摆位之后，`surfaceApproach.phase` 必须是 `IDLE`、`surfaceMode` 必须是 `FLIGHT`、
> `landingTargetCenterAu` / `landingBodyLabel` 必须是 `null`；
> 于是"下一个系能不能降"只由**新系**的评估决定。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM 单测 | `SurfaceApproachTest` 新增 2 例（DOCKED → 归零 → IDLE / 可重新 `begin`），全量单测退出码 0 | JVM（不计三档） |
| 模拟器读数 | 太阳 `DOCKED 5.000m` → `bh` → `landing status`：`模式=FLIGHT 阶段=IDLE 判定=NO_TERRAIN`（不再有 `DOCKED` 跨系） | `模拟器已验证` |
| 模拟器读数 | 修复前 `bh` 后 `landing start` 回"已开始接近 判定=NO_TERRAIN"；修复后回 **"暂时不能开始（脚下没有解析地形；下一帧再试）"**，不再假装开始 | `模拟器已验证` |
| 回归 | 修复后恒星停靠链仍完整：`surface 150` → `landing start` → `阶段=DOCKED 离地=5.000m 判定=READY` | `模拟器已验证` |

**未验证的部分**：真机（无设备）。黑洞"下次再试"的话术是否该改成永久拒绝（`NO_TERRAIN` 目前是
`Retryable`，因为历史上它表示"地形还没加载好"）—— 属于契约措辞，见 §9。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.autopilot.SurfaceApproachTest"
```

模拟器判据（三条都要读）：

1. `surface 150` → `landing start` → `landing status` = `阶段=DOCKED 离地=5.000m`；
2. 接 `bh` → `landing status` 必须 `模式=FLIGHT 阶段=IDLE`（**不得**出现 `DOCKED` / `NaNm` 组合）；
3. `landing start` 的回执必须是"暂时不能开始"一类，**不得**回"已开始接近"。

## 7. 踩坑教训

1. **"状态属于哪颗天体"必须和"船在哪"一起改**。船位是一个数，降落状态是一组引用（落点中心、
   高度场、天体名、锁存位）；只改前者，后者就变成悬空引用。
2. `cancel()` 拒绝 `DOCKED` 是产品纪律，不要为了让调试方便去放宽它 ——
   应该另开一个**名字里写明调试语义**的入口（`resetForDebugTeleport`），让越权一眼可见。
3. 调试通道的"传送"是这套系统里唯一允许的不连续；它必须**清空所有跨帧引用**，
   否则下一个验证步骤读到的是上一步的残留，而读数看起来又"像真的"。

**如果只能留一句**：传送只该带走船，不该带走"你刚才停在哪颗星上"。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-23 | 模拟器 | 恒星 5 m 停靠后 `bh`，再读 `landing status` | —（首次） | — |

## 9. 未决 / 边界

- `NO_TERRAIN` 是 `Retryable`（"下一帧再试"）：历史上它表示"地形还没生成好"。
  `P2-B7` 之后所有可降天体都有场，`NO_TERRAIN` 实际上只剩"脚下没有可降天体"（黑洞 / 空域），
  是否改成永久 `Rejected` 会影响航线跳过语义，留待下一次契约整理。
- 产品路径不受影响：停靠中不能跃迁（`DockedInputGate`），所以"停靠中换系"只存在于调试通道。
