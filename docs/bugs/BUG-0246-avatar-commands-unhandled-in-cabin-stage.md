# BUG-0246：舱内 Stage 里 `avatar` 类指令全部回「不属于飞行类」，人不动

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-02 |
| 最后更新 | 2026-12-05 |
| 状态 | **已修复（2026-12-05）** · 走方案 2「显式拒绝」，舱内虚拟位移未做（见 §9） |
| 复现次数 | 1（2026-12-02 截图取证时踩到） |
| 影响模块 | `debug/command`（指令分流）· `tablet/PortholeEditorHost`（舱内 Stage 的消费端） |
| 回归锁 | [`CabinAvatarCommandWiringTest`](../../app/src/test/java/com/spacetraveler/debug/command/CabinAvatarCommandWiringTest.kt)（3 条：清单非空 / 每条 `avatar` 指令都有分支 / 回执措辞）；复测 = 舱内发 `avatar status` 必须**只有两行**回执且不含「不属于飞行类」 |
| 相关文档 | [`handoff-2026-11-29.md`](../handover/handoff-2026-11-29.md) §6.3 第 2 条（当时把同一句回执当成了"抢绑 8766"的判据） |

## 1. 现象（关键词优先）

| 关键词 | 说明 |
| --- | --- |
| `失败：这条指令不属于飞行类` / `avatar status` / `avatar travel` 不动 / `ok: avatar travel 0.50m yaw=0.0°` 但人没走 / 舱内 Stage / `executeDebugCommand` 分流 | 检索用 |

**可观察的行为**（2026-12-02，舱内 Mixed Stage，`telescope` / `panel hide` 都正常应答）：

```
> send-command.ps1 "avatar travel 0.5 0"
ok: avatar travel 0.50m yaw=0.0°
失败：这条指令不属于飞行类，检查 executeDebugCommand 的分流

> send-command.ps1 "avatar status"
ok: avatar status
失败：这条指令不属于飞行类，检查 executeDebugCommand 的分流
```

第一行是 `DebugCommandServer` 的回显（`ok: ${command.describe()}`），第二行才是**执行结果**。
也就是说：指令被解析、被接受，**执行端没有分支**，位置一动不动。

**不成立的行为**（排除误解）：

- 不是"通道死了"：同一秒 `panel hide` 回 `默认窗口面板「SpaceTravelerMainWindow」→ 已收起`，
  `telescope` 回完整读数 ⇒ 8766 由舱内宿主正常持有（不是 BUG-0187 / 抢绑那种"静默失聪"）。
- 不是"参数被拒"：`avatar travel` 的距离与方位都合法，解析层没报 `error:`。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（`emulator-5554`），舱内 Mixed Stage（首页 → 进入宇宙场景） |
| 前置 | 调试包；`adb forward tcp:8766 tcp:8766` |
| 步骤 | 1. `send-command.ps1 "avatar status"` 2. `send-command.ps1 "avatar travel 0.5 0"` |
| 触发概率 | 必现（`avatar` 下每一条子指令都是这个回执） |

## 3. 根因

**一句话**：`AvatarTravel` / `AvatarStatus` 等只在 `SurfaceStage`（T3）的分流里存在，
舱内宿主 `PortholeEditorHost.executeDebugCommand` 没有对应分支，落到 `executeFlightDebugCommand`
的 `else` 兜底，于是回"不属于飞行类"。

| # | 事实 | 位置 |
| --- | --- | --- |
| 1 | `AvatarTravel` 全仓只有两处 `is` 分支：`content/SurfaceStage.kt:440`（T3 消费）与 `DebugCommand.kt:2797`（`describe()`） | `rg "AvatarTravel ->"` |
| 2 | 舱内宿主的兜底语句就是这句话 | `tablet/PortholeEditorHost.kt:6554` |
| 3 | `avatar` 从诞生起就只在 T3 上验过（所有 bug 记录里的 `avatar travel` 都在出舱后） | [`BUG-0167`](BUG-0167-t3-has-no-volumetric-clouds.md) / [`BUG-0223`](BUG-0223-terrain-leopard-spot-value-noise.md) 等的复现步骤 |

**为什么以前没暴露**：舱内取证一直不需要挪人（相机"眼睛"是固定的，摆位靠 `nav` / `hud` /
`telescope` 这类改内容的指令）；要到"在舱内换一个观察位看望远镜"时才第一次用上它。

## 4. 修复（已实施 2026-12-05）

**结论：走第 2 条「显式拒绝」**。第 1 条（舱内做世界反向平移）结构上做不到：
`avatar travel` 在 T3 的语义是把**世界反向平移**，而舱内的世界原点钉在玩家脚下、
舱壁与地板是真实房间网格（搬不动），平移只会让虚拟舱室与房间错位 —— 即记录里担心的
"人不走、房子走了"。所以不是"暂不支持"，是**这个 Stage 没有这个功能**。

| # | 改了什么 | 位置 |
| --- | --- | --- |
| 1 | `executeDebugCommand` 增一条并列分支，收下**全部 15 条** `avatar` 一族指令（`AvatarAim` / `AvatarStick` / `AvatarTravel` / `AvatarStickLive` / `SetAvatarLampVisible` / `SetAvatarLampIntensity` / `AvatarJump` / `SetAvatarBodyVisible` / `AvatarHandStatus` / `SetAvatarHandInject` / `ClearAvatarAim` / `AvatarStatus` / `AvatarJointProbe` / `AvatarJointProbeReport` / `AvatarJointHold`），分支直接返回回执文案 | `tablet/PortholeEditorHost.kt` 的 `executeDebugCommand`（`BoardShip` 之后） |
| 2 | 回执文案：说清"舱内没有出舱形象、avatar 只在 T3 装配"，并给出舱内的替代机位（`hud ray` / `telescope` / `nav`）与出舱后的用法。**内联写在这条分支里**（与相邻 `BoardShip` / `DoorPlace` 同一写法）：只在一处使用，不新增函数 —— 组合根的 `HostBudgetRules` 函数预算（507）因此不变，继续只许下降 | 同上 |
| 3 | 回归锁：源码契约测试锁住"每条 `avatar` 指令在舱内宿主里都有分支" + "该分支返回的文案里不许出现「不属于飞行类 / 分流」" | `CabinAvatarCommandWiringTest`（3 条） |

**不变式（可断言）**：① `DebugCommand` 里任何一个名字含 `Avatar` 的指令类型，在
`PortholeEditorHost.kt` 里都必须出现 `DebugCommand.<类型名>`；② 从 `is DebugCommand.AvatarAim,`
到下一族 `DebugCommand.DoorStatus` 之间的**非注释行**不含"不属于飞行类"与"分流"。

**没有改的**：`else` 兜底那句保持原样 —— 它对**未知**指令仍是正确兜底，只是 `avatar` 一族
不再落到那里。T3（`SurfaceStage`）的分支一行没动。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器舱内连发 `avatar status` / `avatar travel 0.5 0` | 两条都是 `ok: …` + `失败：这条指令不属于飞行类` | 模拟器已验证（现象，2026-12-02） |
| 同一时刻 `panel hide` / `telescope` | 正常应答 | 模拟器已验证（排除通道问题） |
| **修复后**：舱内 `avatar status` / `avatar travel 0.5 0` / `avatar jump` / `avatar hand status` | 四条都只回 `ok: …` + 一行「舱内 Stage 没有出舱形象…」，不含"不属于飞行类"、不含"分流" | 模拟器已验证（2026-12-05） |
| **修复后**：同一轮 `panel hide` / `hud ray 0 0` / `scene objects` | 全部正常应答（`hud ray` 仍报 `实体=4/4`），说明只是 `avatar` 一族被单独收走，没有伤到别的分支 | 模拟器已验证（2026-12-05） |
| 负向验证：删掉分支里任意一条（试过 `AvatarJointHold`） | `CabinAvatarCommandWiringTest` 立刻红（`舱内宿主对每条 avatar 指令都有显式分支`），回执措辞锁仍绿 | JVM 已验证（2026-12-05） |
| 负向验证：把"不属于飞行类/分流"塞回回执文案 | 措辞锁立刻红（`舱内 avatar 回执不许把没有功能说成分流写错`），接线锁仍绿 | JVM 已验证（2026-12-05） |
| 全量单测 `:app:testDebugUnitTest` | 5 476 通过 / 0 失败 / 1 跳过；`HostBudgetTest` 绿（组合根函数仍 507 —— 回执内联，没有新增函数） | JVM 已验证（2026-12-05） |
| T3（`SurfaceStage`）`avatar travel` 仍能走 | 未复测 —— 该分支一行未改，属"没动过的地方不动用它做证据" | 未验证 |

## 6. 复测清单（修完后每次编译）

```powershell
.\tools\debug\send-command.ps1 "avatar status"
.\tools\debug\send-command.ps1 "avatar travel 0.5 0"
```

- 通过判据：每条回执**只有两行**（`ok: …` + 一行结果），且结果里**不含**「不属于飞行类」。
- 若采用"显式拒绝"方案：结果行必须写明"舱内没有这个功能"（已实现为「舱内 Stage 没有出舱形象…」），
  并且**不得**再出现"分流"这个词。

## 7. 踩坑教训

1. **同一句回执可能有两个原因**：`失败：这条指令不属于飞行类` 既可能是"抢绑 8766、答话的是另一个宿主"
   （[`handoff-2026-11-29`](../handover/handoff-2026-11-29.md) §6.3），也可能是"这个宿主根本没有这条分支"。
   区分方法：**同一条回执之外，别的指令有没有正常回** —— 有，就是后者。
2. **调试指令的可用范围要跟着"取证场景"扩**：功能只在 T3 验，不等于它在舱内也接线了。
3. **锁要锁"契约"，不要锁"写法"**：第一版测试按 `private fun cabinAvatarCommandRefusal()`
   抽文案，一旦有人把回执改成内联就误报；现在锁的是"分支区间里的非注释文案"，内联或抽函数都成立。

**如果只能留一句**：看到"分流"两个字先查指令在这一侧有没有分支，别先怀疑端口。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-02 | 模拟器（舱内 Mixed） | 想挪观察位看望远镜，发 `avatar travel` | 此前舱内取证都不需要挪人；`avatar` 只在 T3 验过 | 首次在舱内发 `avatar` 类指令 |

## 9. 未决 / 边界

- 舱内到底该不该支持"虚拟位移"没定。望远镜功能需要玩家**走到**目镜前，
  真机靠人走、模拟器靠什么？如果答案仍是 `avatar travel`，这条就从"调试补丁"升级成"必需能力"。
- **2026-12-05 补充**：本次只把回执改对了（显式拒绝），没有给舱内做位移。
  评审后的判断是"舱内用世界反向平移会让虚拟舱室与真实房间错位"，所以真要做也是
  **另一套机制**（例如只移动相机眼位而保持房间对齐），不是把 T3 的 `avatar travel` 搬过来。
  真机取景验证望远镜时是否真的需要移动 —— 留给望远镜那条线定，定完再回来看这里。
- 本记录的模式（缺分支 → 落到兜底，回一句误导性的"分流写错"）**可能不止 avatar 一家**。
  本次的锁只覆盖名字含 `Avatar` 的指令；若要扩成全量"每个 Stage 声明自己的指令归属"，
  需要先有一张归属表（谁来写、以什么为准），不在本记录范围内。
