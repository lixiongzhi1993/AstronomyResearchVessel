# BUG-0315：调试抓握被模拟器的静态手拽走（`cockpit grab` / `cabin hand off` 两处）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-08 |
| 最后更新 | 2026-12-08 |
| 状态 | 已修复 · 模拟器已验证 |
| 复现次数 | 1（2026-12-08 自查：验抓握壳时仪表台被拽离原位） |
| 影响模块 | `cockpit` / `tablet`（调试通道） |
| 回归锁 | 无纯函数可锁（帧间"手源切换"是适配层行为）；复测见 §6 |
| 相关文档 | `docs/changes/2026-12-08-cockpit-grab-shells.md`、`docs/design/grab-interaction.md` §5.7 |

## 1. 现象（关键词优先）

> **自查时看到**：`cockpit grab console` 之后仪表台跳到一个与它无关的位置；
> 紧接着 `cockpit turn 90` 打出来的角度也不是我给的。

| 关键词 | 说明 |
| --- | --- |
| `cockpit grab` / `cockpit move` / `cockpit turn` / `cockpit release` | 复现用的调试指令 |
| `cabin hand off` / `CLEAR_CABIN_HAND` / `手部数据源切换` | 第二条路径的触发指令与日志（修复后新增） |
| 静态手 / 占位手位姿 / `KB C37` | 模拟器不派发手部动捕，给的是静态占位位姿 |
| `COCKPIT-GRAB: 抓住 …` / `COCKPIT-GRAB: 转过 …°` | 受影响的日志 |

**可观察的行为**：

- `cockpit grab console` 回执的位置是 `(0.000, 0.395, -0.980)`，但下一帧起整件被搬到
  `(-0.032, 1.650, 0.000)`（模拟器那只静态手的掌心）；位置、姿态都被改写。
- 同一帧里 `cockpit turn 90` 写进去的姿态被"手的姿态"覆盖，所以转完再看抓握区，
  长轴方向与预期不符 → 抓握壳取证全部作废。
- 路径二：`cabin hand 0.50 0.57 -0.66 … fist` 抓住仪表台，再 `cabin hand off`，
  仪表台被搬到 `(-0.54, 1.49, -0.36)`，并且这份错位姿被 `saveLockedPose` 写进
  `cabin_layout` 偏好，下次启动照它摆。

**不成立的行为**（排除误解）：

- 不是"抓握壳算错"：`GrabShell` / `CockpitGrabEnvelope` 的纯函数用例全过；
  把整件搬到静态手之后，探针自然打不到，看着像壳错了。
- 不是"`cockpit grab` 立刻掉抓"（那是 BUG-0252，已修）：状态机确实停在 `GRABBED`，
  掉的是位姿。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | PICO 模拟器（`LaunchActivity --ez com.spacetraveler.extra.OPEN_STAGE true`） |
| 前置 | 舱内 Stage 已就绪、三件套已装配；`cabin hand` 未注入（走"真实手"= 静态占位） |
| 步骤 | 1. `cockpit grab console` 2. `cockpit move 0 0 0`（只读位置）3. `cockpit turn 90` 4. `cockpit status` |
| 触发概率 | 必现 |

第二条路径：

1. `cabin hand 0.50 0.57 -0.66 0 0 0 fist`（等 3 s → `抓住 console`）
2. `cabin hand off`
3. `cockpit status` → 三件套中心从 `(0.00, 0.40, -0.89)` 变成 `(-0.18, 0.76, -0.68)`

## 3. 根因

**一句话**：模拟器的"真实手"是一份**非空的静态占位位姿**，而自锁定抓握每帧都按
"手位置 + 偏移、手姿态"写整件 —— 任何一次"手源变了但抓握没松"都会把整件搬到那只手。

- **根因 A**（路径：`cockpit/adapter/CockpitFixtureGrab.moveWhole`）：
  `debugGrab` 把 `handOffsetM` 清成 0、只冻结了状态机，没有挡住 `moveWhole`。
  于是 `cockpit grab` 之后 root = 静态手掌心，`debugTurn` 写的姿态同帧被手的姿态覆盖。
  **单独成立**。
- **根因 B**（路径：`PortholeEditorHost` 的 `ClearCabinHandProbe` 分支 →
  `sampleCabinHand` 换回真实手）：`cabin hand off` 只清注入，不处理正在进行的抓握；
  下一帧 `moveWhole` 用静态手重算位置，随后才因 `aimed=null` 松手。
  **单独成立**。

两条根因的共同点：**"位姿唯一写者"没有跟着输入源走** —— 抓握层认为自己是位姿写者，
它读的却是随时会换源的手。

**为什么以前没发现**：`cockpit grab` 之前只在"没手部数据"的心智模型下用过
（KB C37 写的是"模拟器不派发手部关节"，容易读成"手 = null"），
而 `cabin hand` 是 2026-12-08 才加的取证入口，两条路径第一次同时用在同一次取证里。
日志里 `cockpit grab` 回执打的是**抓握点**，不是随后被改写的位置，读数看起来是正常的。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 调试抓住期间 `moveWhole` 直接返回：位姿只由 `cockpit move` / `cockpit turn` 写 | `cockpit/adapter/CockpitFixtureGrab.kt` |
| 2 | 新增 `releaseForHandSourceChange()`：换手源 = 松手（`debugHeld` 的抓握不受影响） | 同上 |
| 3 | `cabin hand off` 调它，并回一句可读回执 | `tablet/PortholeEditorHost.kt`（`ClearCabinHandProbe`） |

**不变式**：

> 调试抓住（`cockpit grab`）期间，整件的位置只由 `cockpit move` 改变、姿态只由 `cockpit turn` 改变；
> 关闭调试手（`cabin hand off`）那一帧，正在进行的抓握必须已经松开，整件位姿不变。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器日志 | `cockpit grab console` 后位置保持 `(0.000, 0.395, -0.980)`；`cockpit turn 90` 后抓握区随旋转改变 | `模拟器已验证` |
| 模拟器日志 | `cabin hand off` → `COCKPIT-GRAB: 手部数据源切换 → 松手 console（停在当前位姿）`，三件套中心回到 `(0.00, 0.40, -0.89)` | `模拟器已验证` |
| 存档 | 清掉 `shared_prefs/cabin_layout.xml` 后重启，三件套回到默认布局；上述操作不再写进错位姿 | `模拟器已验证` |
| 真机 | 真机上"手真的移动"就是产品语义，本次不涉及 | `未验证`（不需要） |

**未验证的部分**：真机上 `cabin hand` 不会用到，路径二在真机不触发。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.cockpit.CockpitGrabEnvelopeTest"
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.interaction.GrabShellTest"
```

日志判据（模拟器，两条都要看）：

- `cockpit grab console` → `cockpit move 0 0 0` 的位置必须与 `grab` 回执一致（不被搬走）。
- `cockpit turn 90` → `cockpit release` → `cabin hand 0.40 0.57 -0.98 … open` 应命中，
  `cabin hand 0.00 0.57 -0.58 … open` 不应命中（长轴方向真的转了）。
- `cabin hand … fist` 抓住 console → `cabin hand off` → 必须出现
  `手部数据源切换 → 松手 …`，且 `cockpit status` 的中心不变。

## 7. 踩坑教训

1. **"没有手部动捕"≠"手为 null"**。模拟器给的是一份静态占位位姿；凡是"跟手"的写者，
   在模拟器上都会跟到那个固定点。判断"某条路径只在真机有效"时，看的是**数据是否为真手**，
   不是**数据是否存在**。
2. **调试后门要能把位姿钉住**。只要还留一条帧间自动写位姿的路径，"摆好 → 读数"就不可复现；
   取证路径必须与产品路径在**写者**上分开，而不是只在状态机上分开。
3. **回执要打被写的东西**。`cockpit grab` 回执打抓握点，掩盖了"整件被搬走"这件事；
   同一句话里既要说抓的是谁、也要说它现在在哪。

**如果只能留一句**：凡是"每帧跟手写位姿"的路径，换手源（含关闭调试手）时必须松手，
否则整件会被另一只手的位姿拽走并写进存档。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-08 | 模拟器 | 验抓握壳时 `cockpit grab console` + `cockpit turn 90`；以及 `cabin hand off` 时正抓着仪表台 | —（首次） | — |

## 9. 未决 / 边界

- `CabinLayoutStore.clear()` 没有调试指令（注释里写的 `layout reset` 从未实现）；
  清场目前用 `adb shell run-as com.spacetraveler rm -f shared_prefs/cabin_layout.xml`。
  要不要补一条指令由下一轮决定（补的话要同时补 `DebugCommand` / 解析 / 复测）。
- 真机上的"换手源"没有这个入口，本缺陷只影响模拟器取证；但教训（§7 第 2 条）对真机同样成立。
