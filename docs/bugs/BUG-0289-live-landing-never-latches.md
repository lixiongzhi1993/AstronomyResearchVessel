# BUG-0289：实降停靠后不置着陆锁存（读数说"未着陆"、HUD 无经纬度、杆位起飞分支不成立）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-06 |
| 最后更新 | 2026-12-06 |
| 状态 | 已修复 · 模拟器已验证 |
| 复现次数 | 1（模拟器读数级） |
| 影响模块 | `tablet`（组合根停靠收尾 / 停靠恢复）+ `hud`（经纬度行） |
| 回归锁 | 无 JVM 锁（收尾分支在组合根，帧循环不可 JVM 化）；判据见 §6（`锁存=true` + `着陆=已着陆（地球）`） |
| 相关文档 | [BUG-0170](BUG-0170-docked-lock-was-only-a-log.md)（停靠锁一开始只是日志）· [BUG-0211](BUG-0211-landing-status-docked-read-as-descending.md)（停靠读数） |

## 1. 现象（关键词优先）

| 关键词 | 说明 |
| --- | --- |
| `锁存=false` / `阶段=DOCKED` / `停靠=true` | `landing status` 与 `shipops status` 互相矛盾 |
| `着陆=未着陆` | `surface where` 在 5.0 m 停靠时说"未着陆" |
| `已着陆（?）` | 读档恢复停靠时天体名是问号 |
| HUD-1 没有经纬度 | `hudCoordinatesText` 的停靠判据是 `landedLatched` |

**可观察的行为**：

- `route start LAND|地球|0|0` 正常结束（`阶段=FINISHED 停靠=true`、`离地=5.000m`），
  但 `landing status` 的 `锁存=false`、`surface where` 的 `着陆=未着陆`。
- 冷启动读档恢复停靠时 `锁存=true` 但 `surface where` 打 `已着陆（?）`（名字没置）。
- `landing status` 的日志文案写着"解锁=「起飞」或背对天体推杆"，而杆位那条分支要求
  `landedLatched`（`takeoffRequested`）—— 实降后它永远不成立。

**不成立的行为**（用来排除误解）：

- 不是没停靠：`shipops status` = `阶段=DOCKED 停靠=true 允许改档=false 允许中止=false 允许起飞=true`，
  `lever 0.9` 速度仍为 0（`DockedInputGate` 在生效）。
- 不是地板没生效：`离地=5.000m`、`地板=5.000m`。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器 6.2.1（读数级） |
| 前置 | 任意岩质天体、能落下 |
| 步骤 | 1. `land 3000 2` → 2. `route start LAND|地球|0|0` → 3. 等 `阶段=DOCKED` → 4. `landing status` / `surface where` |
| 触发概率 | 必现（只要走 `SurfaceApproach` 的 `DESCENT → DOCKED`） |

## 3. 根因

**一句话**：`landedLatched` 只在"贴到地板以下再刷回"（`floorSnapBodyLabel != null`）与
"读档恢复停靠"两条路径上置位，而 `SurfaceApproach` 是**恰好**停在 5.000 m 的，不会触发地板刷回。

- 根因 A（路径：`tablet/PortholeEditorHost.kt:onSurfaceApproachFinished` DOCKED 分支）：
  只打日志、清落点方向，没有 `landedLatched = true`。
- 根因 B（路径：`tablet/PortholeEditorHost.kt:advanceRestoreDocked`）：
  置了 `landedLatched = true`，但没有 `landedBodyLabel = landingBodyLabel` ⇒ `已着陆（?）`。
- 后果（读，不是写）：
  - `hudCoordinatesText` 的停靠判据是 `landedLatched`（`val docked = landedLatched`）⇒ HUD-1 不显示经纬度；
  - `takeoffRequested = landedLatched && escapeConeAligned && lever >= 0.60` ⇒ 杆位起飞分支永不成立；
  - `heldOnSurface = landedLatched` ⇒ 停靠保持靠的是控制器的 `DOCKED` 分支，而不是这条锁。

**为什么以前没发现**：停靠的**功能**闸是 `DockedInputGate` / `DockedShipOperations`（它们读
`surfaceApproach.isDocked`），两条链路互相独立，所以"锁了、但状态位没置"只在**读数**和
**第二条解锁路径**上暴露；此前没有逐字段核对 `锁存=` 与 `停靠=`。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | `DOCKED` 收尾时置 `landedLatched = true` 与 `landedBodyLabel`（只在未置时） | `tablet/PortholeEditorHost.kt:onSurfaceApproachFinished` |
| 2 | 读档恢复停靠时补 `landedBodyLabel` | `tablet/PortholeEditorHost.kt:advanceRestoreDocked` |

**不变式**（修复后必须一直成立）：

> `surfaceApproach.phase == DOCKED` ⇒ `landedLatched == true` 且 `landedBodyLabel != null`；
> 起飞（`beginTakeoff`）后两者都必须被清掉。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器（2026-12-06 05:12） | 实降后 `landing status 锁存=true`、`surface where 着陆=已着陆（地球）`；`landing takeoff` → 20 s 后 `模式=FLIGHT 阶段=IDLE 离地=100.000m 锁存=false` | `模拟器已验证` |
| 读档恢复 | 冷启后 `锁存=true`、`着陆=已着陆（地球）`（名字已补） | `模拟器已验证` |
| 回归锁 | 无 JVM（组合根）；判据固定为 §6 的三行读数 | `未验证`（无自动化锁） |

**未验证的部分**：

- **杆位起飞分支**仍未在模拟器上走通：`DockedInputGate.allowsAttitudeChange(docked) == false`，
  停靠时姿态输入被清零，船头无法转到"背对天体"的逃逸锥内 ⇒ `escapeConeAligned` 恒为 false。
  这是**设计层面的第二个缺口**（要么停靠时允许改姿态，要么杆位起飞不以"背对天体"为前提），
  本次**没有**动它：属于产品口径选择，按 `research-before-decide.mdc` 留给负责人拍板。
  现状不影响离开地表：`landing takeoff` / 驾驶台「起飞」按钮（`shipops` 契约）可用。
- 真机未验。

## 6. 复测清单（每次编译后）

无自动化锁；模拟器人工判据：

1. 落下后 `landing status` 必须 `阶段=DOCKED 锁存=true`。
2. `surface where` 必须 `着陆=已着陆（<天体名>）`，且经纬度与请求落点一致（±0.1°）。
3. `landing takeoff` → 20 s 后 `模式=FLIGHT 阶段=IDLE 离地=100.000m 锁存=false`。
4. 冷启动（带停靠存档）后第 1、2 条同样成立。

## 7. 踩坑教训

1. **"锁定"有两套实现时，状态位一定要在两条路径上都置**：功能闸（输入过滤）与状态位
   （`landedLatched`）分开写，后者漏置不会让船飞走，却会让所有**读**它的地方一起错
   （HUD 经纬度、杆位起飞、`surface where`）。
2. **"恰好停在阈值上"的路径不会触发"越界再刷回"的锁存**：接近控制器收尾写的是精确
   `5.000 m`，地板刷回判据是 `< floor`，两者差一个等号。
3. **读数互相矛盾就是缺陷**：`阶段=DOCKED` 与 `锁存=false` 同时出现，说明两个状态源
   各说各话；不要用"反正船没动"放过它。

**如果只能留一句**：功能闸和状态位是两件事，停靠收尾必须把状态位一起置上。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-06 | 模拟器 | `land 3000 2` → `route start LAND|地球|0|0` → `DOCKED` | —（首次） | — |

## 9. 未决 / 边界

- **杆位起飞（背对天体 + 杆位 ≥ 0.60）仍是死的**：停靠时姿态锁死，`escapeConeAligned`
  不可能为真。需要负责人拍板：停靠时允许俯仰，还是把杆位起飞改成"杆位过线即起飞（不需要朝向）"。
  见 §5 未验证部分。
- `surface where` 的「着陆」措辞与 `landing status` 的「锁存」现在是同一个状态位；
  若以后要区分"贴地"与"停靠"，需要再加一个字段，不能复用一个布尔。
