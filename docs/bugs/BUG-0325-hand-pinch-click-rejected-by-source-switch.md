# BUG-0325：掐捏不灵敏，放置星图时捏合多次无反应

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-09 |
| 最后更新 | 2026-12-09 |
| 状态 | 已修复 · 真机复验待做 |
| 复现次数 | 1（2026-12-09 真机，用户实测报告） |
| 影响模块 | `interaction`（点击源白名单）· `hud/adapter`（点击注入）· `tablet`（组合根） |
| 回归锁 | `ClickSourceDeclarationRulesTest`（静态闸）+ `InputSourceSwitchTest`（既有白名单语义） |
| 相关文档 | `docs/bugs/BUG-0302-pinch-never-classified.md`、`docs/bugs/BUG-0303-hud-panels-missing-platform-hit-surface.md`、`docs/design/interaction-standard.md` §2.4 |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「注意，掐捏动作不灵敏，放置星图时，掐捏多次无反应」

| 关键词 | 说明 |
| --- | --- |
| `掐捏` / `捏合无反应` / `放置星图` / `捏合不灵敏` | 用户口径 |
| `手柄扳机被源开关拒绝` | 修复前的日志串（每次捏合后面紧跟一行） |
| `捏合 → 排入一次点击` / `捏合点击已注入` | 手部判据生效的正向证据 |
| `HUD 点击：RAY_PINCH 被源开关拒绝` | 修复后的日志形态（只有真·扳机会出现） |
| `DIRECT_PINCH` / `InputSourceSwitch` / `injectClick` / `consumeTriggerClickKind` | 代码符号 |

**可观察的行为**：

- 真机（PICO Space Pro，手部追踪、无手柄）上盯着 hud-4「星图」行捏合，**面板与行都不动**；
  反复捏合 5 次仍然没有任何状态变化，也没有任何提示文案。
- 日志里每一次捏合都成对出现：
  `CABIN-HAND: 捏合 → 排入一次点击（下一帧帧首注入…）`
  `CABIN-HAND: 捏合点击已注入（帧首，出舱弹窗优先认领）`
  `HUD 点击：手柄扳机被源开关拒绝（点击判定方=平台，允许源=GAZE_PINCH+DIRECT_PINCH+POKE）`
- 同一段时间里平台侧 `INTERACT: 平台点击 kind=GazePinch` **一次都没有**（`live.log` 计数 = 0）：
  布置模式下眼前没有任何可命中面，平台不会替我们产生点击。

**不成立的行为**（用来排除误解）：

- 不是"手部关节没数据"：同一批日志里手势分类与去抖都在正常工作（捏合上升沿被检测到 5 次）。
- 不是"白名单整体关掉了点击"：平台派发的 `GazePinch` 在面板上仍然生效（BUG-0303 已验证）。
- 不是"星图布置逻辑本身坏了"：`hud place confirm` 调试指令能确认落点。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 真机 PICO Space Pro（Wi-Fi ADB `192.168.31.124:8020`），纯手部追踪、无手柄 |
| 前置 | 舱内；四面板 HUD 展开；`cabin hand off`（退回真实手部） |
| 步骤 | 1. 盯着 hud-4「星图」行捏合 → 无反应（预期：进布置模式、前方出虚影）<br>2. 再捏 4 次 → 仍然无反应<br>3. 同一动作在 hud-1…hud-3 上也不行 |
| 触发概率 | 必现（只要走"应用自建捏合点击"这条链路就 100% 被拒） |

## 3. 根因

**一句话**：自建的手部捏合点击注入时**没申报交互源类型**，消费侧按默认的
`ClickKind.RAY_PINCH`（手柄扳机）去过产品白名单，而白名单只放行
`GAZE_PINCH + DIRECT_PINCH + POKE` ⇒ 每一次真实捏合都在"源开关"这一步被整条丢掉。

- 根因 A（写侧：`tablet/PortholeEditorHost.kt:flushHandClick`）：
  调 `hudControllerRay.injectClick()`，而 `injectClick` 只写"有一次待消费的按下"，
  没有类型字段 ⇒ 消费侧无从知道这一下是"手捏合"还是"扳机"。
- 根因 B（读侧：`tablet/PortholeEditorHost.kt:advanceHudPointer`）：
  门控写死成 `hudClickSwitch.allows(ClickKind.RAY_PINCH)`。自建输入与真扳机共用同一个槽，
  这句话等价于"**所有**自建点击都按手柄扳机处理" ⇒ 与 H5 的产品口径（点击判定方是平台）
  直接冲突，一次捏合也不放行。
- 两条必须同时成立才造成现象：只改一边（例如放宽白名单）会把真手柄扳机也放进来，
  违背 `interaction-standard.md` §2.4.2；只改写侧、不改读侧则类型根本不被读取。

**为什么以前没发现**：

- 平台派发的 `GazePinch` 在**四块面板**上一直有效（BUG-0303），日常点面板看起来"能用"，
  只有"墙上 / 空中没有可命中面"的路径（布置确认、出舱弹窗、纯手势虚空点击）才完全依赖
  自建注入，而这些路径恰好缺少真机验收。
- 失败是**静默**的：没有异常、没有画面变化，只有一行 `I` 级日志。行点击还有 0.4 s 免疫窗
  与"宽容行"兜底，进一步掩盖了"这一下根本没被接受"。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 点击槽增加**类型字段**；真实扳机写 `RAY_PINCH` | `hud/adapter/ControllerRaySource.kt`（`triggerClickKind` / `injectClick(kind)`） |
| 2 | 新增 `consumeTriggerClickKind()` 返回类型（读后清 + 过期）；`consumeTriggerClick()` 改为它的布尔包装 | `hud/adapter/ControllerRaySource.kt` |
| 3 | 手部捏合注入申报 `ClickKind.DIRECT_PINCH`（它就是近场直接捏合，不是扳机） | `tablet/PortholeEditorHost.kt:flushHandClick` |
| 4 | 门控改为"按这一次点击自己申报的类型"判；一次点击只消费一次（类型在同一函数内复用） | `tablet/PortholeEditorHost.kt:advanceHudPointer` |
| 5 | 调试 `hud click` 申报 `GAZE_PINCH`（`InputSourceSwitch` 注释早已约定的口径） | `tablet/PortholeEditorHost.kt` |
| 6 | 静态闸：手部捏合必须出现 `injectClick(ClickKind.DIRECT_PINCH)`，且组合根不许出现 `allows(ClickKind.X)` 写死门控 | `app/src/test/.../architecture/ClickSourceDeclarationRules.kt` |

**不变式**：

> 任何一次点击在被判定"算不算产品点击"之前，必须带着**它自己的** `ClickKind` 进入
> `InputSourceSwitch.allows(kind)`；组合根里不许出现把类型写死的门控。
> 手部捏合的申报类型恒为 `DIRECT_PINCH`。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 真机日志（修复前） | 5 次捏合 → 5 行 `手柄扳机被源开关拒绝`，零动作；同期 `平台点击 GazePinch` 计数 0 | `真机已验证`（故障复现） |
| 单测 `ClickSourceDeclarationRulesTest` | 1 例通过 | `未验证`（JVM 静态闸，不是行为证据） |
| 全量编译 `:app:assembleDebug` | 通过 | — |
| 真机复验（修复后） | **未做**（本文写成后待用户重测） | `未验证` |

**未验证的部分**：

- 修复后真机捏合是否真正驱动 hud-4 行 / 布置确认（判据见 §6）；
- 同一次捏合在"平台也派发了 GazePinch"的面板上会不会造成**双重激活**（现有
  `HudRowRearmGuard` 0.4 s 免疫窗应当吸收，但没有真机 A/B）；
- 手柄扳机（`RAY_PINCH`）仍然被拒这条口径没有被破坏（无手柄可测）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.architecture.ClickSourceDeclarationRulesTest" --tests "com.spacetraveler.interaction.InputSourceSwitchTest"
```

人工 / 日志判据（真机）：

1. 盯着 hud-4「星图」行捏合一次 → 日志出现
   `CABIN-HAND: 捏合点击已注入（DIRECT_PINCH …）`，**不再**出现
   `HUD 点击：… 被源开关拒绝`；面板回执出现「星图 → 布置」。
2. 看着桌面 / 地板捏合一次 → 日志出现 `HUD-4: 星图 布置确认`（或 `confirmHudPlacement`
   的落点回执），画面里星图落到该处。
3. 连按 3 次同一行 → 只发生一次状态切换（免疫窗有效，不是双击）。
4. 若出现 `HUD 点击：RAY_PINCH 被源开关拒绝`，说明真手柄扳机被正确拒绝，属**预期**。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **"共用同一个槽"必须连语义一起共用**：注入点击为了走"同一条产品路径"只复用了字段，
   却没复用"这一次是什么交互"。字段相同、语义不同，是这类静默失败的标准形态。
2. **白名单类判据上线时，必须把"所有写侧"列一遍**：本次 H5 只检查了平台派发的 kind，
   漏了自建注入（手部捏合 / 调试点击）。凡新增门控，先问"谁在写这个输入"。
3. **"点了没反应"优先查被拒绝的日志，而不是查手势判据**：本次手势判据完全正常
   （5 次上升沿都对），故障在被消费端丢弃。BUG-0302 的教训是"判不出来"，
   这一次是"判出来了但没人要"，两者必须能区分。
4. 静态闸要钉"申报"，不要钉"结果"：结果在真机上才看得到，申报在源码里就能钉死。

**如果只能留一句**：自建输入必须如实申报自己属于哪一种平台交互，否则会被产品白名单静默吞掉。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-09 | 真机（手部追踪，无手柄） | hud-4 行捏合 / 星图布置确认 | —（首次） | — |

## 9. 未决 / 边界

- 平台 `GazePinch` 与自建 `DIRECT_PINCH` 在同一次捏合里**都可能触发**：面板行由
  `HudRowRearmGuard`（0.4 s）吸收；**布置确认**这一路只有自建点击，不存在双触发。
  需要真机 A/B 确认双重激活没有可见抖动。
- 手柄扳机仍按产品口径被拒；若将来开放 `RAY_BASED_PINCH`，只需改
  `InputSourceSwitch.PRODUCT_ALLOWED`，本次改动不会挡路。
