# 审查：第 9 轮（摇杆两模式 / 望远镜收屏 / 抓握壳溢出）

- 日期：2026-12-09
- 范围：本轮实际改动的落点 —— `cockpit/CockpitStickMode.kt`、`tablet/PortholeEditorHost.advanceCockpit`、
  `cockpit/adapter/CockpitAssemblyRig.kt`、`tablet/flight/FlightAppScreen.kt`、
  `telescope/adapter/Telescope{Assembly,Panel,Image,Installation}Rig.kt`、`cockpit/CockpitGrabEnvelope.kt`
- 对照：`design/flight-controls.md` §1.5 · §7 · §9、`design/grab-interaction.md` §4.3 · §5.7、
  `changes/2026-12-09-cockpit-throttle-detents-buttons-stick-modes.md` §2.2.1、
  `bugs/BUG-0336/0337/0338`
- 方法：**静态逐行读代码 + 设计文档逐条对账 + 纯算术反解 + 物理直觉情景推演**。
  本轮是审查，不是取证：没有启动模拟器、没有上真机、没有跑构建。
- 结论：**P1 3 条 · P2 2 条 · P3 5 条**；另有 6 条疑点**核对为不成立**（写进 §六，避免下一轮重查）。

> 按 [`docs/review/README.md`](README.md)：本文只负责"说清在哪一行、错在哪个量纲"。
> 动手修之前必须按 [`bug-knowledge-base.mdc`](../../.cursor/rules/bug-knowledge-base.mdc) 先查 bug 库、
> 判定新 bug / 旧 bug 复现，并复现一次。

---

## 一、结论速览

| # | 级 | 一句话 | 位置 | 档位 | 处置 |
| --- | --- | --- | --- | --- | --- |
| R1 | **P1** | 收起「驾驶组件」/ 关掉 perf 模块 / 装配未就绪时 `advanceCockpit` 早退，**五轴停在最后值**：船自己一直转 / 一直平移 | `PortholeEditorHost.advanceCockpit` 三条早退 | 模拟器可复现（命令见 §2.1） | **已修**（[BUG-0339](../bugs/BUG-0339-stick-axes-locked-after-cockpit-stow.md)） |
| R2 | **P1** | 同一条飞行轴有**两个写者**（实体杆 vs 平板三个入口），`setAxis` 覆盖写、无所有权；手握着杆时杆会在手下跳变 | `advanceCockpit` 五轴写入 vs `FlightAppScreen` | JVM 可锁；真机可复现 | **已修**（来源仲裁，见[修改报告](../changes/2026-12-09-flight-axis-arbiter-and-relative-stick.md)） |
| R4 | **P1** | 摇杆即时抓握用**绝对位移**（离杆轴多远就是多少输入）、**没有死区**；抓握瞬间可能直接给 30–50% 输入，`handAdjust` 标定平移也会被当成杆位 | `CockpitFixtureGrab.update` + `GrabLeverAxis.stickAxes` | 确定性机制；量级需真机一次读数 | **已修**（相对零位 + 3 % 死区，[BUG-0340](../bugs/BUG-0340-joystick-grab-jumps-without-deadzone.md)） |
| R3 | P2 | 杆模型偏折吃"飞行轴回读"⇒ 没手也能自己动；手在杆上时会被另一路输入拽走 | `advanceCockpit` 的 `stickDeflection` | 设计口径未写清 | 未修（仲裁修完后观感正常，读回仍留在原处作为契约） |
| R5 | P2 | 满杆状态下切模式，船从一个轴**瞬跳**到另一个轴（满左滚 → 满左平移） | `CockpitControlDeck.press` + `channels` | 设计取舍，需拍板 | **已修**（0.25 s smoothstep 交叉渐变，通道与杆模同步混合） |
| R6 | P3 | `press` 里 `panel == Panel.STICK` 会把摇杆面板**将来任何**新按钮都当模式键 | `CockpitControlDeck.press` | 静态 | **已修**（先校验 `button in buttonsOf(panel)`，模式键只认 `Button.STICK_MODE`） |
| R7 | P3 | `FlightControl.axis()` 的 KDoc 写"不参与动力学"，与 `snapshot()` 实际读它**矛盾**（本轮 `visualDeflection` 正依赖它） | `flight/FlightControl.kt` | 静态 | **已修**（KDoc 改为"动力学按来源仲裁读，读回用于模型偏折"） |
| R8 | P3 | `CockpitFixtureGrab.Frame.stickZeroed` **没有任何读者**（宿主只读 `deckStep.stickZeroed`）⇒ 两份"松手边沿" | `CockpitFixtureGrab.update` | 静态 | **已修**（两处 `stickZeroed` 与 `wasDrivingStick` 全部删除，松手只由 `channels == null` 表达） |
| R9 | P3 | `envelopeHalfExtentsM(joystickLever)` 的 y 分量是"握把中心"而不是"半高"，换个常量就静默失效 | `CockpitGrabEnvelope` | 静态（算术） | **已注明**（注释写明 0.137 是射线外接球半径量级、真实包络半高 0.072，刻意放宽） |
| R10 | P3 | `CockpitGrabEnvelope` 注释引用**不存在的常量名**（`STICK_PIVOT_Y_M` / `STICK_SHAFT_TOP_Y_M` / `STICK_GRIP_*`） | `CockpitGrabEnvelope` 头注释 | 静态 | **已修**（改成 `JOYSTICK_*` 实际常量名） |

**总体判断**：本轮四条需求（滚转 / 横移映射、平板轮盘接轴、望远镜收屏、抓握壳下沿）在
**"读数层"全部对得上**，纯函数也都有锁；问题集中在**"谁写飞行轴"与"早退分支"**这一类
跨模块状态归属，以及**真机才能暴露的抓握输入零位**。R1 / R2 都是本轮把写入面从 3 轴扩到 5 轴之后
被放大 / 显性化的，不是新造的功能错误。

---

## 二、P1

### 2.1 R1 · 收起驾驶组件时五轴不复位（轴锁死）

**代码事实**

`advanceCockpit` 在写飞行轴**之前**有三条早退：

```kotlin
// PortholeEditorHost.advanceCockpit
if (!PerfModuleSwitches.enabled(PerfModule.COCKPIT)) { cockpitRig?.setVisible(false); return } // ①perf 闸
if (cockpitRig == null && !cockpitLoading) ensureCockpit()
val rig = cockpitRig ?: return                                                                    // ②装配未就绪
...
val gearDeployed = HudInventoryItem.COCKPIT_GEAR in hudDeployedItems
cockpitGrab?.setStowed(!gearDeployed)
if (!gearDeployed) { rig.setVisible(false); ...; return }                                         // ③hud-4 收起
```

五轴写入（`PITCH / YAW / ROLL / STRAFE_H / STRAFE_V`）与"松手写 0"都在早退**之后**。
`analogAxes` 是 `FlightControl` 里的一份可变 map（`setAxis` 覆盖写，没人写就保持原值），
所以早退一旦发生在"手还在推杆"的那一帧之后，**轴就停在最后的值上**。

**触发链（逐帧）**

1. 右手抓住摇杆推到 `pitch=0.6`（`advanceCockpit` 写 `PITCH=0.6`）；
2. 左手用 hud-4 收起「驾驶组件」→ 同一帧 `cockpitGrab?.setStowed(true)`
   （`CockpitFixtureGrab.setStowed` 会 `releaseAllInstant()`，手确实松开了）；
3. 同一帧进入 ③ 分支 `return` —— **没有任何一处把轴写回 0**；
4. 之后每帧仍然是 ③ 分支早退；
5. 船按 `PITCH=0.6` 一直抬头，直到玩家重新放出驾驶组件（那时 `CockpitControlDeck` 的
   `wasDrivingStick` 边沿才补一次 `stickZeroed`），或别处 `releaseAll()`。

**为什么是本轮放大的**：改之前这里只写 `PITCH / YAW`，所以最多"抬起 / 转向停不下来"；
本轮接了 `ROLL` 与 `STRAFE_H/V`，锁死的轴变成了**五条**，其中 `STRAFE_V` 会让船
持续垂直平移（平移是"杆位 = 速度上限"，不是脉冲）。

**复现判据（模拟器，不需要真机）**

```powershell
# 1) 抓起摇杆杆身并给出非零轴
cockpit grab joystick.lever
cockpit move -0.03 0 0          # 局部位移 → yaw ≈ -0.48
cockpit status                  # 记下 `飞行轴=(前后=0.00 偏航=-0.48 ...)`
# 2) 收起驾驶组件
hud item cockpit_gear
cockpit status                  # 命中：`飞行轴` 仍是 偏航=-0.48（且随帧不变）
# 3) 对照组：重新放出
hud item cockpit_gear
cockpit status                  # 此时才回 0
```

**建议修法**（属于缺陷修复，不需要改设计）

> ⚠️ **不要**改成"每帧无条件写五轴"。现在"手不在杆上 ⇒ 一个字都不写"是**承重的**：
> `ShipOperations.requestAttitude`（`PortholeEditorHost` 13309–13311）、
> 出航绕行 / 对准（20230–20232、20556–20558、20699–20701）、调试 `turn`（9677–9679）
> 都是**直接写同一份 `analogAxes`**，且与 `advanceCockpit` 的先后顺序没有约定。
> 无条件写 0 会在这些来源写完之后把它们抹掉（自动驾驶表现为"每帧被夺一次权"）。

- 正确的最小修法：把"**松手边沿写 0**"提到三条早退**之前**。
  用一个 `stickWasDriving` 字段记录"上一帧手是否在驱动"，在 `!drivingNow && stickWasDriving`
  时写五轴 0（早退分支里也要走到这段），然后清 `stickWasDriving`。
  语义变成"**手不再驱动的那一帧，把它写过的五轴还回去**"，与"不写 = 让别人保持"不冲突。
- 加一条 JVM 锁：`CockpitControlDeck` 侧把"本帧是否由手驱动 + 本帧手写的五轴"输出成
  一个值（而不是 `channels: null` / `stickZeroed: true` 两个旗标）；宿主的"边沿写 0"
  从这个值算，纯函数可测（`handDrives → false` 恰好一次）。
- 若将来采纳 R2 的仲裁器方案，那时才允许"每帧唯一写者"，并且必须把
  `requestAttitude` / `ApproachSteering` / 调试一起纳入；**单独**给摇杆做无条件写会直接改坏自动驾驶。

**为什么不判"旧 bug 复现"**：BUG-0336 的现象是"模式接错轴 / 杆僵在中位"；
本条的形态是"**早退分支不归零**"，与接轴无关。按 `bug-knowledge-base.mdc` §一 应判**新 bug**、
新开一条（建议 `BUG-0339`），不要并进 0336。

---

### 2.2 R2 · 同一条飞行轴有两个写者，没有所有权与仲裁

**代码事实**

| 写者 | 写哪些轴 | 时机 |
| --- | --- | --- |
| 实体摇杆（`advanceCockpit` → `deckStep.channels`） | 按模式 2 条 + 另外 3 条写 0 | 每帧（Stage tick） |
| 平板「平移轮盘」`StickPad.onDeflection` | `STRAFE_H` / `STRAFE_V` | 指针事件（拖 + 松手 + `onDispose`） |
| 平板「转向轮盘」`StickPad.onDeflection` | `PITCH` / `YAW`（转向、横移模式）或 `PITCH` / `ROLL`（滚转模式） | 同上 |
| 平板「翻滚滑条」`AxisSlider.onValueChange` | `ROLL`（**任何模式都生效**） | 拖 + 松手回中动画（每帧写一次） + `DisposableEffect` |

`FlightControl.setAxis` 是**覆盖写**（`analogAxes[axis] = value`），
`snapshot()` 才把离散操作与轴值相加。所以两路写同一轴时，**按调用顺序最后一笔赢**，
谁都没有优先级、也没有"我正在用这一轴"的声明。

**三个可观察后果**

1. **杆在手下跳变**：右手握杆推到 `ROLL=+0.8`，左手同时拖平板转向轮盘（滚转模式，写 `ROLL`）
   → 两者在事件帧互相覆盖；因为杆模型偏折是**回读轴**（R3），视觉上杆会在手下跳到平板给的值。
   平板面板约 12 Hz，事件的抖动会被读成"杆在震"。
2. **切页一帧归零**：`StickPad` 的 `release()` 与 `DisposableEffect(onDispose)` 无条件写 `CENTER`；
   `AxisSlider` 的 `DisposableEffect(Unit)` 在**进入**页面时就把回中型写到中位。
   玩家握着杆打开 / 关闭平板驾驶页 → 那一帧的五轴被写 0（下一帧实体杆再写回来）。
   72 Hz 下是 14 ms，读不出来；但若这一帧正好跨了 `dt` 上限 0.1 s（切后台回来），
   就不是"一帧"了。
3. **"不写"是承重的**：`channels == null` 时宿主**一个字都不写** —— 这是
   `ShipOperations.requestAttitude`（13309–13311）、出航绕行 / 对准
   （20230–20232、20556–20558、20699–20701）、调试 `turn`（9677–9679）能保持轴的唯一原因。
   这既是"最后写入赢"的最强证据，也意味着**任何"每帧无条件写"的修法都会改坏自动驾驶**。
3. **滚转模式有两个滚转入口**：转向轮盘左右（本轮新增）+ 翻滚滑条（一直在）。
   两路都写 `ROLL`、行程不同、没有主次；设计文档只写了"轮盘左右换成滚转"，
   没写"滑条在这个模式下还算不算数"。

**建议**（先拍板，再动代码）

- 最小改动：把 `cockpitGrab.isDrivingStick()` 接到 `FlightAppScreen`，**手握着杆时把平板对应入口置灰**
  （`interactive-affordance.mdc` 的"画多大就判多大"仍然成立：置灰不是隐藏）。
- 或者做一个显式的 `FlightAxisArbiter`（每帧按来源优先级取一份：手 > 平板 > 自动），
  组合根唯一选择 —— 与 `modular-decoupling.mdc` 的"单一所有者"一致。
- 无论选哪条：`StickPad` / `AxisSlider` 的 `DisposableEffect` 不要在**进入**页面时写值，
  只在松手 / 离开时写；并且"写 0"要在"当前没人拥有这一轴"的前提下才成立。
- 锁：新增 `CockpitAxisOwnershipTest`（纯函数：给定"手在推 / 平板在拖 / 两者同时"，断言唯一输出）。

---

### 2.3 R4 · 摇杆即时抓握是绝对位移、没有死区（真机才会暴露）

**代码事实**

```kotlin
// CockpitFixtureGrab.updateInstant（摇杆分支）
val anchor = fixture.anchorM()!!            // 杆轴上的固定点 (0, 0.19, 0)，不是抓握那一刻的手位
val axes = GrabLeverAxis.stickAxes(
    anchorM = anchor, handM = hand, rootRotation = rootRotation, travelM = LEVER_TRAVEL_M,
)
```

```kotlin
// GrabLeverAxis.stickAxes（无死区、无归零）
pitch = (local.z / travelM).coerceIn(-1f, 1f)
yaw   = (local.x / travelM).coerceIn(-1f, 1f)
```

对比推杆：`throttleLever(startLever, startHandM, handM, ...)` 用**抓住那一刻**的手位做起点，
所以"抓在哪儿"不影响杆位。摇杆没有这条 —— 它的零点是**杆轴**，而手在握把上不可能正好落在轴线上。

**量级（算术）**

| 手偏离杆轴 | 输入 |
| --- | --- |
| 1 cm | 0.16 |
| 2 cm | 0.32 |
| 3 cm | 0.48 |
| 6.2 cm（`LEVER_TRAVEL_M`） | 1.00（满舵） |

握把盒半宽 0.022 / 半深 0.030；抓握点取的是 `HandFrame.grabPointM`（手部追踪 = 指根连线，
实物握持时大约在握把侧面上）⇒ **正常握杆的静态偏移就有 1–3 cm**。

**为什么本轮变严重**

- 转向模式下这只是"抓住就有一点抬头 / 偏航"，转得慢（上限 13–17°/s），玩家容易归因成"我手在动"；
- **横移模式**把同一个偏移变成**平移速度指令**：抓杆 3 cm 偏右 ⇒ `strafeRight≈0.48` ⇒
  船一开始就持续侧移；前后偏 3 cm ⇒ 持续上下。平移是"杆位 = 速度上限"，
  不是"松手就停"（松手确实会停，但抓着的整个过程都在移）。

**第三个机制：标定会被当成杆位**

`CockpitFixtureGrab.handAdjust`（`GrabCalibrationHost.bindAdjust`，BUG-0328 的绕行）会把
"追踪点减本部位平移"应用到 `hand` 上，而这个 `hand` 同时是 `stickAxes` 的输入。
标一个 2 cm 的平移去修"手看得见对不上"，等价于给摇杆加 0.32 的**常驻杆位**。

**为什么模拟器读不到**

- 调试路径 `cockpit move` 是**相对累加**（`lastStickPitch + delta / travel`），
  与 `updateInstant` 的绝对映射不是同一条；
- 模拟器的手是静态占位（KB C37），永远抓不到杆。
⇒ 这是"单测全绿、读数全绿、上真机一抓就动"的典型形态，本轮交接已把它归到"未做真机复验"。

**判据（真机，一次即可）**

1. 抓住摇杆**不动**，保持 3 s，读 `cockpit status` 的 `飞行轴`：
   应为 `前后=0 偏航=0 滚转=0 横移H=0 横移V=0`；非零即命中。
2. 同一个读数下看实体杆：不应出现"抓住就倒"的位移（模型偏折同样来自这条通道）。
3. 在设置页做一次抓握标定平移，再重复 1：标定量不应改变 `飞行轴`。

**建议修法**

- 首选：改**相对映射**（记 `startHandM`，`local = hand − startHandM`），与推杆同一条口径。
  这样"抓在偏的一侧"不再等于输入；模型偏折也从 0 起，和手的初始位置一致。
- 次选（保留绝对但加手感）：`stickAxes` 加 **5–8% 死区** + 死区内吸附到 0
  （平板轮盘已有 `PadShaping.DEAD_ZONE_RADIUS`，两条输入不该一个有死区一个没有）。
- 无论选哪条：把 `handAdjust` 的平移**排除**在杆位输入之外（它只该修"判定点 vs 实体"，
  不该进入功能量），或至少让"标定后仍握杆不动 ⇒ 轴为 0"成为验收条件。
- 若采纳相对映射，属于**交互口径变更** → 按 `design-change-report.mdc` 另写 `docs/changes/`。

---

## 三、P2

### 3.1 R3 · 杆模型偏折吃"通道回读"：没手也能自己动、手在杆上会被拽走

**事实**：`advanceCockpit` 里

```kotlin
val stickDeflection = CockpitStickMapping.visualDeflection(
    mode = deckStep.visual.mode,
    channels = CockpitStickChannels(
        pitch = control?.axis(PITCH) ?: 0f, yaw = control?.axis(YAW) ?: 0f, roll = control?.axis(ROLL) ?: 0f,
        strafeRight = control?.axis(STRAFE_H) ?: 0f, strafeUp = control?.axis(STRAFE_V) ?: 0f,
    ),
)
```

**半程是对的**：平板轮盘 / 翻滚条驱动时，实体杆跟着动，玩家读得到"现在这一轴给了多少" ——
这也是 `visualDeflection` 存在的原因（BUG-0336 根因 A）。

**代价（本轮新增）**：

1. **无手自走**：自动朝向（`AutoFacingGuidance` 写轴）、调试 `turn`、航线、跃迁对准也会让杆动。
   真实飞机配平 / AFCS 会动杆，太空 side-stick（fly-by-wire）通常**不动**；本项目没有写这条口径。
2. **手下被拽走**：手抓着杆（即时抓握）时，另一路写同一轴 ⇒ 杆模型在手下跳到那一层的值，
   物理上不可能（手是刚性约束）。与 R2 是同一个根因，这里是它的视觉后果。

**建议**：`design/flight-controls.md` §1.5 只写了"画面偏折按模式**回读通道**"，没有写
"回读的目的是让平板驱动时杆也动"与"自动控制时允许杆自走"。补一句口径即可；
若要求"杆只由手驱动"，则偏折应改为 `hand ?: 0`，并在 R2 的仲裁里一起处理。
另外 `CockpitAssemblyRig.describe()` 建议加一个"本帧偏折来源=手 / 平板 / 自动"读数 ——
否则"杆自己动"只能靠猜。

### 3.2 R5 · 满杆时切模式：船瞬跳到一个新轴

**事实**：`CockpitControlDeck.press` 里模式按钮 `stickMode = stickMode.next()` 是**瞬时**的；
下一帧 `CockpitStickMapping.channels(stickMode, ...)` 用同一份手输入重新接线。没有"先回中"的门槛。

**情景**：滚转模式满左推（`roll=-1`，船在左滚 30°/s）→ 另一只手点模式按钮切到横移
→ 同一帧 `strafeRight=-1`（水平左移的目标速度上限）⇒ 船的响应从"绕轴转"跳到"侧向平移"，
中间没有过渡。反过来（横移 → 转向）也一样。

**建议**：切模式要求 `|pitch| < 0.1 且 |lateral| < 0.1`（否则回执"请先回中"）。
不建议"切模式那一帧强制写 0 并要求重新推"—— 会被读成控件失灵。
这是产品取舍，需要一句拍板；拍板后写进 `flight-controls.md` §1.5 的表。

**连带**：`FlightAppScreen` 的 `LaunchedEffect(stickMode)` 只清了**平板侧**的 `YAW / ROLL`，
没有清实体杆侧的五轴 —— 实体杆侧靠"下一帧 `channels` 重写"，而那一帧的**换轴跳变**正是本条。

---

## 四、P3

| # | 位置 | 问题 | 为什么值得改 |
| --- | --- | --- | --- |
| R6 | `CockpitControlDeck.press`（`if (panel == Panel.STICK \|\| button == Button.STICK_MODE)`） | 摇杆面板上**任何**按钮都会被当成模式键 | 将来加第二颗摇杆按钮（例如"杆回中"）会静默切模式；与 `modular-decoupling.mdc` "扩展点要显式"冲突。改成只判 `button == Button.STICK_MODE`。 |
| R7 | `flight/FlightControl.kt` `axis()` 的 KDoc | 写"只给显示件跟随输入用，**不参与动力学**" | 实际 `snapshot()` 用 `axisValue()` 相加。本轮 `visualDeflection` 正好依赖这个 getter；下一轮若有人按注释把 `setAxis` 当"只影响显示"去改，会改坏飞行输入。只改注释。 |
| R8 | `CockpitFixtureGrab.update` 的 `Frame.stickZeroed` | **没有任何读者**（宿主只读 `deckStep.stickZeroed`） | 两份"松手边沿"（`CockpitFixtureGrab.wasDrivingStick` 与 `CockpitControlDeck.wasDrivingStick`）。将来有人修"松手不归零"会改到没接线的那一份，白改一次。删字段或改注释说明"由 Deck 负责"。 |
| R9 | `CockpitGrabEnvelope.envelopeHalfExtentsM(joystickLever)` | y 分量 `(GRIP_CENTER_Y + GRIP_HALF_Y) / 2 = 0.137` 实际是"握把中心的一半"，不是半高 | 现在恰好够用（半径 0.141 覆盖锚点 ±0.104），但常量一改（握把上移 / 加长）会静默不够。建议写成"锚点到握把最高点的距离 + 余量"，与另外两条包络同源。 |
| R10 | `CockpitGrabEnvelope` 头注释的"实测几何"表 | 引用 `STICK_PIVOT_Y_M` / `STICK_SHAFT_TOP_Y_M` / `STICK_GRIP_*`，**这些常量都不存在**（实际是 `JOYSTICK_*`） | 这张表是 `0.086 → 0.130` 反解的唯一说明；常量名对不上时，下一个人无法从注释跳到代码。 |

---

## 五、与需求 / 设计的对账

| 设计条款 | 出处 | 实现 | 判定 |
| --- | --- | --- | --- |
| 滚转 = 前后俯仰 + 左右滚转（两轴可耦合） | `flight-controls.md` §1.5 | `channels(ROLL)` + `CockpitStickModeTest` "斜推是组合动作" | ✅ 一致 |
| 横移 = 前后 → 垂直、左右 → 水平，不转向 | 同上 | `channels(STRAFE)` + 3 条断言（`pitch/yaw/roll` 必须 0） | ✅ 一致 |
| 平板转向轮盘**始终保留俯仰**，左右按模式接（转向 / 横移 → 偏航，滚转 → 滚转） | 同上 | `rotatePadChannels` + `FlightAppScreen` + 两条字符串 | ✅ 一致 |
| 切模式那一帧清 `YAW` / `ROLL` 残留 | `changes/…stick-modes.md` §2.2.1 | `LaunchedEffect(stickMode)` | ⚠️ 只清平板侧；实体杆侧靠下一帧重写（R5） |
| 杆永远只有前后 / 左右两个自由度，偏折**回读通道** | `flight-controls.md` §1.5 | `visualDeflection` + `CockpitAssemblyRig.update(stickDeflection)` | ✅ 一致；"允许无手自走"未写（R3） |
| 底座 / 杆的壳尺寸（0.130、0.120…0.176、6.5 cm 净距） | `grab-interaction.md` §5.7 | `CockpitGrabEnvelope` 常量**逐字一致** | ✅ 一致（注释常量名有漂移，R10） |
| 即时抓握**无条件**压过自锁定 | `grab-interaction.md` §4.3 | `GrabPartPriority` + `hitFixtureForHand` | ✅ 一致；"底座面上不进即时壳"只在甲板 / 壳体侧成立（见 §六 C5） |
| 望远镜收起 = 整机 + 像面 + 支架屏 + 名字条一起关 | BUG-0337 | `setTelescopeDeployed` → `setImageVisible` → 三层 + 异步补一次 | ✅ 一致（§六 C1–C2 已核） |
| 加一种摇杆模式 = 加一项 + `channels` 一个分支 | `flight-controls.md` §9 | 实际还要改：组合根五轴写入、平板轮盘接轴、标签字符串、模型偏折 | ⚠️ 扩展说明不完整（R6 是其中一条） |

**结论**：没有发现"实现与写入的设计相反"的条目；偏离都在**设计没写到的空白**上
（谁拥有飞行轴、杆是否允许自走、满杆切模式、抓握零位）。

---

## 六、核对为**不成立**的疑点（避免下一轮重查）

| # | 疑点 | 核对结果 |
| --- | --- | --- |
| C1 | 望远镜收起后，支架屏的星场 / 指示块 / 准星 / 光标会被每帧的 `setPreview` / `setIndicators` 重新点亮 | **不会**。`TelescopePanelRig` 的四个层 setter 全部乘 `globallyVisible`（`setStarsVisible` / `setMarkersVisible` / `setReticleVisible` / 光标），且 `advanceTelescopeView` 在 `TELESCOPE !in hudDeployedItems` 时**整段早退**。 |
| C2 | 名字条贴图是异步建的，晚到时会把"收起"的屏重新画出来 | **不会**。`TelescopeNamePlate.applyVisibility` 的可见性 = `wanted != null && boundLabel == wanted && globallyVisible`；`pump()`（异步换绑）末尾也调 `applyVisibility()`。与 BUG-0337 的"异步 GLB"是同一类，但这一处已经收口。 |
| C3 | 转向模式被改坏 | **没有**。`channels(TURN)` 与 `visualDeflection(TURN)` 未改语义，且有"转向模式接俯仰与偏航""转向模式的模型偏折仍是俯仰与偏航"两条断言；`hud item` 与坐标空间的改动没碰这条链路。 |
| C4 | 横移方向与平板平移轮盘相反（一个"上 = 上"，一个"前 = 下"） | **不相反**。平板 `PadDeflection.y` 的 `+1` 是屏幕上方，直接写 `STRAFE_VERTICAL`（`+1` = 上）；实体杆"回拉"给 `+pitch` ⇒ `strafeUp = +1`（上）。两者**同号**，所以"前推 = 下"与"平板往下拖 = 下"一致。交接里"未拍板"的是**直觉取舍**（有人预期前推 = 上升），不是两入口矛盾。 |
| C5 | BUG-0338 只修了"甲板那一圈"，底座上表面（y = 0.120）中央仍被即时胶囊的球冠覆盖 | **区域确实重叠，但没有可达表面**。反解：胶囊起点 `0.130`、半径 `0.0115 + 0.065` ⇒ 球冠沿轴向下到 `0.0535`；底座盒顶面 `0.120` 上 `r ≤ 7.58 cm` 的点落在即时壳内。但底座盒（`0..0.120`）是**外接包络**：真实几何（底板 0.024 / 壳座 0.050 / 皮碗 0.086）到 0.086 就结束了，`0.086..0.120` 是空气。手落在真实壳座 / 皮碗上时，其掌心在 `r ≈ 0.06–0.10`、`y ≈ 0.10`，离胶囊 ≥ 0.09 ⇒ 自锁定。**记为"已知重叠、不修"**，避免下一轮再为 `y = 0.12` 探针打一轮补丁。 |
| C6 | 模式按钮的贴图不会跟着模式更新（面板是异步贴图） | **会更新**。`CockpitControlPanelRig.updateVisual` 用整个 `CockpitControlVisual`（含 `mode`）做 key，模式一变两张面板都重新提交贴图；`CockpitControlLayout.label(STICK_MODE, mode)` 给的是**当前**模式名。 |

---

## 七、建议的处理顺序

1. **R1**（先复现 → 新开 bug → 修 → 加锁）。这是唯一"模拟器就能证实、且后果持续"的条目，
   优先于任何手感讨论。
2. **R2 + R4**：两者都要先拍板"飞行轴归谁"与"抓握零位用相对还是死区"。
   R4 建议先做一次真机读数（抓杆不动 3 s 的 `飞行轴`），拿到量级再决定改不改。
3. **R3 / R5**：各补一句设计口径（`flight-controls.md` §1.5），不需要改代码就能收口。
4. **R6–R10**：顺手改，不需要拍板。

## 八、未覆盖（本轮明确没做）

- 真机手感：滚转 / 横移的实际跟手程度、抓握零位（R4 的量级）、满杆切模式（R5）的真实感受。
- 画面 A/B：望远镜收起是否还有残影（需要 `emulator-screenshot` 连拍求差）、
  杆模型在平板驱动时的"自走"是否可接受。
- 性能：本轮没有量帧率 / 分配（`CockpitControlDeck` 每帧 `buildSet` 一次，未评估）。
- 构建与单测：本轮**没有重跑** `:app:testDebugUnitTest`，基线以
  [handoff-2026-12-09](../handover/handoff-2026-12-09-cockpit-stick-modes-and-grab-envelope.md) 为准；
  R1 修复时应连同全量单测一起跑。

## 九、处置记录（2026-12-09 当日）

开发人员选定两条口径后，R1 / R2 / R4 已在同一轮修完：

| 条目 | 口径（用户选择） | 落地 | 锁 |
| --- | --- | --- | --- |
| R1 + R2 | **单一 sink**：按来源分槽 + 显式让出（`MANUAL 50 > TABLET_PAD 40 > TABLET_SLIDER 30 > AUTOPILOT 20 > DEBUG 10`） | `flight/FlightControl.kt` 新增 `FlightAxisSource` / `releaseAxis` / `releaseSource`；`tablet/CockpitStickAxes` 收拢实体杆写入与让出；自动驾驶改为每帧开头 `releaseSource` | `FlightAxisArbiterTest` · `CockpitStickAxesTest` |
| R4 | **相对映射**：零位 = 起抓点 + 3 % 死区 + 线性重标定 | `cockpit/GrabLeverAxis.stickAxes` 改吃 `zeroM`；`CockpitFixtureGrab` 抓握时锁 `startHandM` | `GrabLeverAxisTest` |
| R8 | — | 两处 `stickZeroed` 与 `wasDrivingStick` 全删；"松手"只由 `channels == null` 表达 | `CockpitControlDeckTest` |
| R6 | — | `press` 先校验 `button in buttonsOf(panel)`；模式键只认 `Button.STICK_MODE` | 既有 `CockpitControlDeckTest` |
| R9 / R10 | — | 注释口径修正（外接球半径量级、真实常量名） | 注释 |
| R5 | **交叉渐变**（开发人员 2026-12-09 选定） | 按下模式键记旧模式，0.25 s smoothstep 内新旧通道加权平均；杆模偏折按同一比例混合（比例放在 `Step`，不进按钮面贴图的 key） | `CockpitStickModeTest`（混合比例 / 加权平均 / 杆模不回正）· `CockpitControlDeckTest`（四分之一秒内渐变 / 松手不留过渡） |
| R7 | — | `axis()` KDoc 改为"参与动力学（按来源仲裁），读回供显示件用" | 注释 |

**验证**：`:app:testDebugUnitTest` 全量 **6621 例 0 失败（1 跳过）**；`HostBudgetTest` import 673 → 674（理由已写入 `HostBudgetRules`）。
**未做**：模拟器与真机实测均未做（开发人员选择留到真机调试轮次）。

设计变更落档：[`docs/changes/2026-12-09-flight-axis-arbiter-and-relative-stick.md`](../changes/2026-12-09-flight-axis-arbiter-and-relative-stick.md)。
