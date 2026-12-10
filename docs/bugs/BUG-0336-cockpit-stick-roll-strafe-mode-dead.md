# BUG-0336：摇杆滚转模式只会前后动、横移模式完全推不动船，平板转向轮盘也还接偏航

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-09 |
| 最后更新 | 2026-12-09 |
| 状态 | 已修复 · 模拟器已验证 |
| 复现次数 | 1（用户 2026-12-09 模拟器反馈） |
| 影响模块 | `cockpit` / `cockpit.adapter` / `tablet` |
| 回归锁 | `CockpitStickModeTest`（含 `rotatePadChannels` / `visualDeflection` 各模式用例） |
| 相关文档 | [`changes/2026-12-09-cockpit-throttle-detents-buttons-stick-modes.md`](../changes/2026-12-09-cockpit-throttle-detents-buttons-stick-modes.md) §2.2 |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「飞行摇杆的滚转模式被你做成了，摇杆转动只有前后方向(错误)……
> 摇杆左推飞船朝左翻滚(当前缺失)/摇杆右推飞船朝右翻滚(当前缺失)；
> 这个模式是平板上的转向轮盘保留俯仰方向，并吧左右转向替换成左右翻滚」
>
> 「飞行摇杆的横移模式被你做成了摇杆无法使用，实际上是让摇杆对应平板控制上的平移轮盘」
>
> 「注意，飞行摇杆的转向模式当前正确，别改错了」

| 关键词 | 说明 |
| --- | --- |
| `摇杆转动只有前后方向` | 滚转模式下实体杆的横向偏折恒为 0 |
| `滚转缺失` / `横移模式摇杆无法使用` | `FlightAxis.ROLL` / `STRAFE_*` 从未被写 |
| `转向轮盘` / `偏航 / 俯仰` | 平板轮盘的左右轴固定接 `YAW`，标签也不随模式变 |
| `CockpitStickDeflection` / `visualDeflection` / `rotatePadChannels` | 修复后的关键符号 |
| `飞行轴=(前后=… 偏航=… 滚转=… 横移H=… 横移V=…)` | `cockpit status` 的五轴回读 |

**可观察的行为**：

- 切到滚转模式后，把摇杆左右推：实体杆纹丝不动（`实体杆=(前后=… 左右=0.0)`）、
  `摇杆角` 只有俯仰分量，飞船不滚转；
- 切到横移模式后推摇杆：飞船既不转也不平移（摇杆等于失效）；
- 滚转模式下平板的转向轮盘左右拖仍写 `YAW`，标签仍写「偏航 / 俯仰」。

**不成立的行为**（用来排除误解）：

- 不是抓握失效：`COCKPIT-GRAB: 抓起了 joystick.lever` 与 `摇杆输入 → pitch=… yaw=…` 都正常；
- 不是模式切换失效：`cockpit status` 的 `摇杆模式=` 会跟随按钮变化；
- 不是转向模式坏了：转向模式下俯仰 / 偏航两轴始终正确（用户特别叮嘱的部分没有回归）。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（`cockpit mode` + `cockpit grab` + `cockpit move` 注入） |
| 前置 | 座舱三件套已建立、hud-4「驾驶组件」放出 |
| 步骤 | 1. 点模式按钮切到滚转模式（或 `cockpit mode roll`）2. 抓住摇杆左右推 |
| 触发概率 | 必现 |

## 3. 根因

**一句话**：模式那一层只换了"左右那一路接到哪个飞行轴"，但**画面**与**写轴**两处都还只认
`pitch + yaw`，于是非转向模式里横向通道恒为 0。

- 根因 A（`tablet/PortholeEditorHost.kt:advanceCockpit`）：组合根只写
  `PITCH / YAW / ROLL`，**从未写** `STRAFE_HORIZONTAL / STRAFE_VERTICAL`；横移模式
  产出的 `strafeUp / strafeRight` 全被丢弃 ⇒ 摇杆"没反应"。
- 根因 B（`cockpit/adapter/CockpitAssemblyRig.update`）：模型偏折直接拿 `yawInput`
  当左右偏折。滚转 / 横移模式里 `yaw = 0`，杆就僵在中位，只剩前后能倒。
- 根因 C（`tablet/flight/FlightAppScreen.kt`）：转向轮盘 `onDeflection` 固定写 `YAW`，
  `axesLabel` 固定 `flight_rotate_axes`（"偏航 / 俯仰"），模式信息进不到平板。

三条各自单独成立：A 让船不动、B 让杆不动、C 让平板与实体杆说法不一致。

**为什么以前没发现**：转向模式是默认模式，A/B/C 在它上面全部表现正常；单测也只断言了
"模式 → 通道"这一层，没有任何用例把"通道 → 模型偏折"与"通道 → 五轴"接起来。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 新增 `CockpitStickDeflection`（两个自由度的模型偏折），与 `CockpitStickChannels` 分开：通道决定"接给哪几个飞行轴"，偏折决定"杆往哪边倒" | `cockpit/CockpitStickMode.kt` |
| 2 | `visualDeflection(mode, channels)` 按模式**回读**通道：转向 = (pitch, yaw)、滚转 = (pitch, roll)、横移 = (strafeUp, strafeRight) | 同上 |
| 3 | 组合根把五轴全部写回（`PITCH / YAW / ROLL / STRAFE_HORIZONTAL / STRAFE_VERTICAL`），松手那帧五轴一起写 0 | `tablet/PortholeEditorHost.kt:advanceCockpit` |
| 4 | 座舱模型改用 `sticksDeflection`（不再传 `yawInput` 当横向） | `cockpit/adapter/CockpitAssemblyRig.kt:update` |
| 5 | 新增 `rotatePadChannels(mode, …)`：转向 / 横移模式 → (pitch, yaw)，滚转模式 → (pitch, roll) | `cockpit/CockpitStickMode.kt` |
| 6 | 平板转向轮盘按模式写轴并换标签（`flight_rotate_axes` ↔ `flight_rotate_axes_roll`），模式切换那帧把 `YAW` / `ROLL` 一起清 0 | `tablet/flight/FlightAppScreen.kt`、`values*/strings.xml` |
| 7 | 模式镜像给平板：`PortholeEditorHost.cockpitStickMode`（只读 Compose 状态，每帧从 `deckStep.visual.mode` 同步） | `tablet/PortholeEditorHost.kt`、`tablet/TabletShell.kt` |
| 8 | `cockpit status` 增加 `飞行轴=(…)` 五轴回读，模式到底写了哪几个轴一眼可见 | `tablet/PortholeEditorHost.kt` |

**不变式**（修复后必须一直成立）：

> 对任一模式，`channels(mode, pitch, lateral)` 里非零的通道，必须同时出现在
> `visualDeflection` 的两个分量里；且 `cockpit status` 的五轴读数必须与通道一一对应
> （未接的轴恒 0）。实体的俯仰方向恒为"前推=低头、回拉=抬头"。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器 `cockpit mode roll` + `grab joystick.lever` + `move 0 0 -0.03` | `飞行轴 前后=-0.48`、`实体杆=(前后=-0.5 左右=0.0)`、`显示角 pitch=-10.6`（前推 = 低头） | `模拟器已验证` |
| 模拟器 再 `move 0.03 0 0`（斜推） | `飞行轴=(前后=-0.48 滚转=+0.97)`、`实体杆=(前后=-0.5 左右=1.0)`、`显示角 pitch=-10.6 roll=+21.3` ⇒ 俯仰与滚转**同时**成立 | `模拟器已验证` |
| 模拟器 `cockpit mode strafe` + 前推 | `飞行轴=(前后=0 偏航=0 滚转=0 横移H=+0.48 横移V=-0.48)`、`实体杆=(前后=-0.5 左右=0.5)`、`摇杆角=12.31°`（前推 = 垂直向下、右推 = 水平向右） | `模拟器已验证` |
| 模拟器 `cockpit mode turn` + 右推（回归） | `飞行轴=(前后=0 偏航=+0.48 滚转=0 …)`、`显示角 yaw=13.5` ⇒ 转向模式没被改坏 | `模拟器已验证` |
| JVM `CockpitStickModeTest` | 三模式通道、斜推组合、模型偏折、轮盘映射全部断言 | JVM 已验证 |
| 平板轮盘实拖 + 标签人眼 | 模拟器无法拖 Compose 轮盘（`docs/knowledge-base/pico-emulator/05-observed-limits.md` C13） | `未验证` |

**未验证的部分**：

- 平板转向轮盘在滚转模式下"拖起来的手感"与标签在 3D 贴图上的可读性（只能人眼）；
- 真机双手同时推杆 + 推摇杆时模式切换的连贯性。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.cockpit.CockpitStickModeTest"
```

人工 / 日志判据：

- `cockpit mode roll` → 斜推后 `cockpit status` 必须同时出现非零 `前后` 与 `滚转`；
- `cockpit mode strafe` → 必须出现非零 `横移H / 横移V`，且 `前后 / 偏航 / 滚转` 全 0；
- `cockpit mode turn` → 只允许 `偏航` 非零（回归线）。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **"模式"改的是路由，不是自由度**：实体杆永远只有前后 / 左右两个自由度；
   一旦把 `channels.yaw` 直接当横向偏折，没接偏航的模式就会僵住。
   要区分 **通道**（接给飞行轴）与 **偏折**（模型往哪倒）。
2. 新增一个飞行轴通道，必须同时检查三处：组合根是否写、模型是否读、平板是否有入口。
   只改一处时另外两处**表现完全不同**（船不动 / 杆不动 / 平板说法自相矛盾），
   很容易被当成三个 bug。
3. 默认模式（转向）会把映射缺陷全部遮住 —— 新模式的验收必须逐模式跑一遍读数。

**如果只能留一句**：模式只该换"左右那一路接给谁"，杆的横向自由度永远在。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-09 | 模拟器 | 切滚转 / 横移模式后推摇杆 | —（首次） | — |

## 9. 未决 / 边界

- 横移模式的平移速度沿用既有 `FlightDynamics` 平移倍率，没有为"摇杆横移"单独标定；
- 平板是否也需要在横移模式下把"转向轮盘"换成一个真正的平移盘（现在只让实体杆接平移），
  用户原话只要求滚转模式换左右轴，**未决**。
