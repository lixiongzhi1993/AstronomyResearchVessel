# BUG-0284：调试平移把人扫回舱

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-05 |
| 最后更新 | 2026-12-05 |
| 状态 | 已修复 · 模拟器已验证 |
| 复现次数 | 1（2026-12-05 一次会话内连续 3 次：25 m / 3 m / 门对齐，同一现象） |
| 影响模块 | `content`（`SurfaceWorldRig`）/ `portal`（`PortalDoorTick`）/ 取证流程 |
| 回归锁 | `PortalDoorAnchorTest`（5 例：复现 / 修复 / 不补假跨越 / 25 m / 走路不回归） |
| 相关文档 | [设计 §4.1 穿门判据](../design/egress.md) · [changes/2026-12-01-portal-door-distance-2m-and-traversal.md](../changes/2026-12-01-portal-door-distance-2m-and-traversal.md) · [BUG-0240](BUG-0240-portal-walk-through-swallowed-by-hysteresis.md) |

## 1. 现象（关键词优先，写用户原话）

> **本次观察**：T3 地表取证时执行 `avatar travel 25 0`（再试 `avatar travel 3 0`），
> 画面立刻"回到舱内"，logcat 出现 `STAGE-SWITCH[穿门]: 回舱开始`。

| 关键词 | 说明 |
| --- | --- |
| `调试平移把人扫回舱` / `travel 回舱` | 用户口语 |
| `穿门 THROUGH 横向=0.000m/限0.595m 高度=1.467m/限0.124..2.035m 偏移 +2.000→-1.000m` | 判定日志原串（3 m 平移那一趟） |
| `STAGE-SWITCH[穿门]` / `STAGE-OPEN[穿门 → 舱内]` | 后果日志 |
| `avatar travel` / `applyWorldShift` / `lastDoorSample` / `PortalDoorTick` | 代码符号 |
| `偏移 +2.000` | 出舱后玩家正好站在舱外门正面 `EXTERIOR_DOOR_DISTANCE_M = 2.0 m` 处 |

**可观察的行为**：

- T3 地表（已 `egress`）执行任意"跨过舱外门平面"的 `avatar travel`，**不论距离多小（3 m 就够）**，
  都会在下一帧触发一次穿门，`closeStage()` 关地表、开舱内 Stage，玩家被送回飞船。
- 平移距离小于 2 m（没跨过门平面）时不会发生；反向方位（`avatar travel 3 180`）也不会发生。

**不成立的行为**（用来排除误解）：

- 不是"眼位抖一下就被判穿越"（消抖 `0.02 m` 与 `BUG-0240` 的锚点规则没有失效：`+2.000→-1.000`
  是真正跨了平面）。
- 不是 Stage 切换本身出错：切过去的路径与 `door walk` 正常回舱时**完全一样**，
  只是"玩家没走进门，工具把他搬过去了"。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器 `emulator-5554`（`模拟器已验证`）；真机未验 |
| 前置 | 已降落 `DOCKED` → `egress` 进入 T3；舱外门已摆（日志 `舱外门 配对=成立`） |
| 步骤 | 1. `egress` 等 18 s 进 T3；2. `avatar travel 3 0`（或 `25 0`） |
| 触发概率 | 必现（只要方位朝门、距离跨过门平面） |

## 3. 根因

**一句话**：舱外门的穿行判定把"眼位在**一帧内**被搬过门平面"与"玩家**走过去**"当成同一件事；
`avatar travel` 是传送（一帧 3 m / 25 m），于是插值出的"跨越点"落在净开口里，触发了产品级回舱。

- 根因 A（路径：`content/SurfaceWorldRig.kt:applyWorldShift`）：世界是"人不动、世界动"的实现方式，
  产品走路与调试传送**共用同一个入口**，但两者在采样上只差一个步长；入口没有"这是传送"的声明。
- 根因 B（路径：`content/SurfaceWorldRig.kt:placeExteriorDoor` 的注释）：
  "位置变化**不作废**（门的移动就是人走过去）" —— 这条对走路成立、对传送不成立，
  而代码里只有"朝向变化"这一条作废条件，位置变化一律沿用旧锚点。
- 根因 C（路径：`portal/PortalDoorTick.step`）：`towardBack = previous > 0 && current < 0`，
  只判符号翻转，天然无法区分"走过去的 2 cm"与"被搬过去的 3 m"。

根因 A + B 同时成立才会触发（C 只是说明纯函数层看不到意图）。几何上必然成立：
`EXTERIOR_DOOR_DISTANCE_M = 2.0` 把门摆到出舱点沿船头方向 2 m 处、正面朝出舱点，
而玩家出舱后朝向就是船头方向 ⇒ **正前方 2 m 就是回舱门**，`yaw = 0` 的取证平移正好对着它。

**为什么以前没发现**：2026-12-01/02 验穿门用的是 `door walk`（假设眼位、每帧一小步），
`door walk` 收尾与两次门重摆都会主动作废锚点；`avatar travel` 的路径从来没在门前跑过。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 新增 `PortalDoorAnchor`：把"锚点什么时候有效"收成一条显式规则（`invalidate()` + `step()`） | `portal/PortalDoorAnchor.kt` |
| 2 | `applyWorldShift` 增加 `isTeleport`：传送时**在重摆门之后**作废锚点并打一行日志 | `content/SurfaceWorldRig.kt` |
| 3 | `debugTravel` 传 `isTeleport = true`；回执写明"这一趟跨过了舱外门（偏移 a→b）"与反向方位 | `content/SurfaceWorldRig.kt` |
| 4 | 四处原有的 `lastDoorSample = null` 收口到 `doorAnchor.invalidate()`（首次摆放 / 重摆 / `door walk` 收尾 / 传送） | `content/SurfaceWorldRig.kt` |

**不变式**：

> 一帧内的眼位位移如果由**传送**产生（`isTeleport = true`），则该帧一定不产出 `DoorTraversal.THROUGH`；
> 由**走路**（世界逐帧小位移）产生的跨越仍然恰好产出一次。

不按步长阈值判：产品 `SETTLE` 一次也能平移几米（松杆对齐），按步长切会把正常走路切坏。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM 单测 | `PortalDoorAnchorTest` 5 例全过：不作废时 3 m 平移判 THROUGH（复现）；作废后判 NONE；传送后不补假跨越；25 m 传送判 NONE；2.5 cm 步长走路仍只判一次 THROUGH（BUG-0240 不回归） | `模拟器已验证`（单测） |
| 全量单测 | `:app:testDebugUnitTest` → **580 套 / 5 469 例 / 0 失败**（含本轮 5 例） | `模拟器已验证`（单测） |
| 模拟器 · 5 m 传送 | `avatar travel 5 0`：`SURFACE-WORLD: avatar travel（调试平移） 是传送（一帧 5.00m）—— 已作废舱外门穿门锚点（传送不算走过去，BUG-0284）`；**无** `穿门 THROUGH`、**无** `STAGE-SWITCH`；回执带 `本方位跨过舱外门（偏移 2.00→-3.00m）…反向取证请用 yaw=180°` | `模拟器已验证` |
| 模拟器 · 25 m 传送（原报数） | `avatar travel 25 0`：`是传送（一帧 25.00m）—— 已作废…`；回执 `偏移 2.00→-23.00m`；**无**回舱 | `模拟器已验证` |
| 模拟器 · 走路回舱不回归 | `door walk 3`（假设眼位 30 帧走完 `+2.000 → -1.000`）：`穿门 THROUGH 横向=-0.000m/限0.595m 高度=1.600m/限0.124..2.035m 偏移 +0.100→-0.000m` ⇒ `STAGE-SWITCH[穿门]: 回舱开始` ⇒ `STAGE-OPEN[穿门 → 舱内]` | `模拟器已验证` |

**未验证的部分**：

- 真机（本轮只有模拟器）。
- 产品 `SETTLE` 一次跨过门净开口时的语义（仍按"走过去"处理、会回舱）：这是**有意保留**的，
  因为 `SETTLE` 是玩家自己走到落点；若以后认为它也该算传送，需要另立修改报告改产品口径。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.portal.PortalDoorAnchorTest"
.\gradlew.bat :app:testDebugUnitTest
```

人工 / 日志判据（无法 JVM 化时）：

- `egress` 进 T3 后执行 `avatar travel 5 0`：**必须**出现
  `SURFACE-WORLD: avatar travel（调试平移）是传送（一帧 5.00m）—— 已作废舱外门穿门锚点（传送不算走过去，BUG-0284）`，
  且**不得**出现 `STAGE-SWITCH[穿门]`。
- 随后 `door walk 3`：**必须**出现 `穿门 THROUGH … 偏移 +…→−…` 且 `STAGE-SWITCH[穿门]: 回舱开始`（走路仍能回舱）。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **"世界动、人不动"让"走路"与"传送"在数据上同形**：唯一的区别是步长，而步长不能当判据
   （`SETTLE` 一次也能几米）。判据必须由调用方**声明意图**，而不是由判定层去猜。
2. **同一入口上的两种语义，注释里必须分开写**：`placeExteriorDoor` 那句"位置变化不作废"
   写的时候只在想走路，结果成了传送的免死金牌。
3. **取证工具的失败形态是"看起来更严重的功能错误"**：现象像"穿门判定坏了"，实际是工具把眼位搬过去了；
   先找"谁改了输入"比先改判定快。

**如果只能留一句**：眼位一帧被搬过门平面 ≠ 玩家走过去了 —— 传送必须显式作废锚点。

## 8. 复现历史（旧 bug 复现时追加；首次修复也记一行）

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-05 | 模拟器 | T3 内 `avatar travel 25 0` / `3 0` | —（首次） | — |

## 9. 未决 / 边界

- `avatar travel` 不给方位时沿**头部偏航**走；模拟器头姿是静态假姿态，方位不可预期。
  取证请显式给方位，且方位要选**远离舱外门**的那一侧（回执会告诉你反向是多少度）。
- 舱外门默认就摆在出舱点正前方 2 m（`EXTERIOR_DOOR_DISTANCE_M`，2026-12-01 定案），
  于是"出舱后向前走两步就回舱"是**设计**而不是 bug；若要改，属于设计变更（`docs/changes/`）。
- **2026-12-06 已按设计变更处理**：用户要求回舱必须经 HUD 弹窗确认，`SurfaceWorldRig` 不再创建
  舱外门，`穿门` 自动回舱路径整条停用（卡片式出舱 → 地面圆盖 + 弹窗）。见
  [`changes/2026-12-06-cabin-gesture-placement-and-egress-modal.md`](../changes/2026-12-06-cabin-gesture-placement-and-egress-modal.md) §2.6。
  本条记录不再承接"走路穿门"类复现；若门被重新启用而现象复现，再按旧 bug 追加复现历史。
