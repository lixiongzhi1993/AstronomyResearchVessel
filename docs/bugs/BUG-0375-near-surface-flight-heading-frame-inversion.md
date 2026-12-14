# BUG-0375：贴地低头加速，地面反而后退（位移用的船头被多转了一层）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-12 |
| 最后更新 | 2026-12-14 |
| 状态 | 第 3 次复现：真机确认修前反向，修后模拟器已验证；真机待复测（第 2 次验收不能代替） |
| 复现次数 | 3（均用户报告） |
| 影响模块 | `flight`（新增 `AttitudeFrame` 显式口径 + `FlightState` 字段）、`tablet`（`advanceSystemCruise` 位移积分 + 逃逸锥判定 + `dropSurfaceOwnership` 回切）、`navigation`（新桥接）、`surface`（KDoc 澄清） |
| 回归锁 | `HeadingFrameBridgeTest`（8 例，含真机反号、正反推、换系与读档）+ `DualFrameTest`（默认 SKY / 显式 BODY / 转向不冲回） |
| 相关文档 | 设计 [`landing-and-terrain.md` §4.1.1](../design/landing-and-terrain.md)；修改报告 [`2026-12-12-near-surface-attitude-frame-split.md`](../changes/2026-12-12-near-surface-attitude-frame-split.md)；同族首次复现 [BUG-0148](BUG-0148-ground-flips-above-ship-on-landing.md) §10.4 |

## 1. 现象（关键词优先，写用户原话）

> 2026-12-14：「当前我正对天体飞行，星辰相对运动飞行正确，但是天体在远离」。
> 本次是 SKY 飞行态的地形朝向错，**不是**位移积分的正负号错。下文原来的第 1、2 次判定只适用于当时的版本。

> **用户原话**：「靠近天体表面状态下，飞船朝向天体表面加速时，星辰轨迹方向正确，但是视觉上天体表面却在远离。速度为负数时，反而视觉上在靠近天体表面」

| 关键词 | 说明 |
| --- | --- |
| 贴地加速地面后退 | 用户原话；贴低空 / 离面几十公里档 |
| 星尘方向对，地面反了 | 两条链口径不一致的直接特征：星尘读姿态，位移读"换算后的船头" |
| 速度为负数反而靠近 | 负数 = 沿"换算后方向"倒推 ⇒ 符号整体取反 |
| `NAV-FRAME` | 本轮新增的取证探针（`SurfaceHeadingFrameHost.logProbeIfDue`） |
| `HeadingFrameBridge` / `localDirectionOf` | 根因涉及的换算入口 |

**可观察的行为**：

- 贴地（`terrainSurfaceRigBodyLabel != null`）`surface attitude 0 -60 0`（低头 60°）+ `lever 0.9`：
  窗外星尘朝前飞（正确），**地面却越来越小**；`status` 的 `离地` 从 21 km 一路涨到 553 km。
- `NAV-FRAME` 探针给出 `船头·外法线=+0.921`（换算俯仰 **+67.0°**），而姿态是 **−60°**。
- 同一机位把杆位给负（负数 = 反推），地面反而靠近 —— 完全对称的反向。

**不成立的行为**（排除误解）：

- 不是星尘 / 星点方向算错：星尘读的是 `FlightState.headingDirection()`（姿态所表达的那个系），
  探针里 `船头(姿态系)` 与 `船头(局部)` 在修复前是**两个不同的向量**，错的是后者。
- 不是大气 / 雾把地面"画远了"：`离地` 读数本身在涨，是船真的在离开天体（位移错，不是画面错）。
- 不是速度符号约定问题：同一杆位在飞行态（无地形 rig）行为正确。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（`emulator-5554`），debug 包 |
| 前置 | 进入贴地带（`land 300000 2` 后地形 rig 在画）；主星 = 太阳，目标天体 = 地球 |
| 步骤 | 1. `land 300000 2`；2. `surface attitude 0 -60 0`（低头压向地面）；3. `lever 0.9`；4. 读 `NAV-FRAME` 与 `status` 的 `离地` |
| 触发概率 | 必现（只要贴地带 + 船头有径向分量） |

## 3. 根因

### 第 3 次：CDLOD 少换一层，探针也漏了换算（2026-12-14）

- 真机 B3110，OS 6.3.1 / 20261204022939，应用 6.2.8，冷启动读档后约 4 分钟，双路日志。
  本机 `artifacts/device-logs/20261214-022922-cdlod-device-start/host-logcat.log`：
  02:36:18.729 → 19.740，地球离地 3611.9 → 3812.8 km（+198.7 km/s）；
  02:36:24.831 → 28.920，3961.3 → 3757.6 km（−49.8 km/s）。姿态几乎未变。
- `SurfaceBandAssembly` 给的是体固外法线，`advanceSystemCruise` 在 SKY 下用星向基逆变换船头，
  但 `PortholeEditorHost.advanceCdlodTerrain` 把天球 → 舱室的 R 直接交给 `CdlodSurfaceRig.placeRoot`
  去乘体固向量。星尘用锚点模型和船体速度，方向并未错。直接把速度取反会破坏原本正确的接近走廊。
- `SurfaceHeadingFrameHost.logProbeIfDue` 还把 `state.headingDirection()` 打成了「船头(局部)」。
  SKY 下它和「另一种口径」都用了未换算值，旧日志 `−0.965` 不代表积分方向。
  用真机样本 `(-0.109,0.165,-0.980)`、`(0.061,0.095,0.994)` 与 −Z 到站基重放，
  旧画面径向 `−0.96495533`，实际局部径向 `+0.9963008`。到站基是回归输入，旧日志未打印它。
- 本次修复中恢复了 CDLOD 的 `lastGroundUpStage`，模拟器复测发现逃逸圈投影在
  `advanceSurfaceShellBand` 之前，两个圈都取到上一帧天顶。`face escape` 后首个 `ring status`
  与地法线点积 0，下一次 +1；正常摆平中一度 +0.979。区别于 BUG-0145 的静态翻面。

### 第 1、2 次：位移链与姿态口径

**一句话（第 1 次复现）**：`advanceSystemCruise` 无条件把船头当作**天球系**方向再往系内局部换算一次
（`SystemSkyFromCruise.localDirectionOf`），而贴地带的 `A` 已经是**船体 → 天体固定系**
（地形 / 穹顶 / 太阳盘都按 `R = A⁻¹` 直接摆），于是多转了一层，竖直分量被翻。

**一句话（第 2 次复现，2026-12-12 真机）**：全程分级加载（2026-12-11 晚）让 T3 在**曲壳带边界
（60° 半角，约 970 km 高空）**就接管，而 `A` 要到降落摆平段（LEVEL，约 200 m）才由
`levelShipTowardLocalHorizon` 写成天体固定系 —— 中间这段「超巡接近」里
`terrainSurfaceRigBodyLabel != null` 已经是 true（旧口径代理判成地形态），但 `A` 仍是天球系。
于是接近走廊把对地球的 `closingCosine` 算成**负值**（+0.964 → −0.054），不触发
「闭合速度 ≤ 距离 ÷ 10 s」的限速，船满速（杆位 1.00 ≈ 112.7 c）在半秒内从 970 km
冲到 0.44 AU，直接穿过地球。

- 根因 A（路径：`tablet/PortholeEditorHost.kt: advanceSystemCruise` → `SystemSkyFromCruise.localDirectionOf`）：
  修复前 `headingLocal = localDirectionOf(state.headingDirection(), starDir)` **不看姿态口径**。
  `localDirectionOf` 的语义是"天球系 +Z → 主星方向"，对已经体固的船头再施加它，
  等于把"指向地心"的低头分量映射成"背向主星"，实测 `船头·外法线` 由应然的 **−0.866** 翻成 **+0.921**
  （≈ +67° 仰角）。位移 `速度 × dt × headingLocal` 于是把船推上高轨。
- 根因 B（同文件，`escapeCone` 段）：逃逸锥判定也走同一条错换算
  （`SurfaceProximity.escapeConeDotFromSkyHeading`），因此"低头压向地面"被判成"背对天体"，
  `status` 里出现 `锥=是`（升档放行）—— 与画面相反的第二处符号错。两处**各自独立**成立。

**为什么以前没发现**：

- 姿态口径的分叉在 [BUG-0148](BUG-0148-ground-flips-above-ship-on-landing.md) §10.4 只在**画面回读**链上修过
  （`leveledShipAttitude` / `surface attitude`），位移链与逃逸锥链没跟着修 ——
  那两条链当时没有任何判据能看出"换算多做了一次"。
- 飞行态（无地形 rig）行为正确，所以常规飞行验证全过；只有贴地且船头带径向分量才暴露。
- 星尘方向是对的，画面看起来"星尘正常、地面反常"，很容易先怀疑地形 / 大气而不是位移。
- **第 2 次复现为什么没被第 1 次的锁拦住**：第 1 次的判据是「贴地带 `A` = 天体固定系」，
  但那次复现发生在**摆平段之后**（`A` 已经被 `levelShipTowardLocalHorizon` 写成体固）；
  而第 2 次复现发生在**摆平段之前**（超巡接近、T3 刚接管、`A` 还是天球）。
  旧口径代理 `terrainSurfaceRigBodyLabel != null` 在两个时刻都为 true，无法区分
  「T3 已接管」与「`A` 已体固」—— 这是全程分级加载把 T3 接管点从贴地推到 60° 半角之后
  新出现的一段空窗（2026-12-11 晚才上，之前 T3 只在贴地才接管，空窗不存在）。

## 4. 修复

**第 3 次**按 `landing-and-terrain.md` §4.1.1 和 ADR-0015 的同向判据修实现：
`B` 是 `SystemSkyFromCruise` 同一组基轴构成的体固 → 天球旋转。`HeadingFrameBridge.inFrame`
使地形、穹顶和交接单在 SKY 下用 `R·B`，BODY 下直接用 `R`；天球消费者在 BODY 下用
`R·B⁻¹`。摆平前先将插值起点表达在体固系，退出和存档前还原天球姿态，保留滚转。
未改存档格式、物理速度或位置。原始存档不存在口径字段，不能反推旧档当时是否误存了 BODY。

不变式：锚点模型船头与地形外法线在舱室中的点积，必须等于位移船头与系内外法线的点积。
`NAV-FRAME` 与逃逸锥直接复用本帧积分向量，另报 `画面船头·外法线`。
逃逸圈的投影延后到地表更新之后，窗外与导航球共用当帧轴；升档判定不动。以下是前两次历史修复。

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 新增纯函数桥接：按姿态口径决定"船头 → 系内局部方向"要不要换算 | `navigation/HeadingFrameBridge.kt` |
| 2 | 位移积分改用桥接结果（贴地带直通，飞行态等价旧行为） | `tablet/PortholeEditorHost.kt` `advanceSystemCruise` |
| 3 | 逃逸锥球点积改用同一份桥接结果，不再走 `escapeConeDotFromSkyHeading` | 同上 `escapeCone` 段 |
| 4 | 口径判定 + 探针节流 / 格式化收敛到一个宿主侧小类（不动巨类预算） | `tablet/SurfaceHeadingFrameHost.kt` |
| 5 | KDoc 澄清：`escapeConeDotFromSkyHeading` 只适用于飞行态 | `surface/SurfaceProximity.kt` |
| 6 | 设计补写 §4.1.1：贴地带 `A` 的口径与"所有船头消费者"表 | `docs/design/landing-and-terrain.md` |
| 7 | **第 2 次复现修**：口径从「渲染态代理」改成 `FlightState.attitudeFrame` **显式状态**，与 `A` 在同一次 `withShipAttitude` 原子更新 | `flight/FlightState.kt`（新增 `AttitudeFrame` 枚举 + 字段）、`flight/FlightSession.kt`（`resetShipAttitude` 加 `frame`） |
| 8 | 所有写 `A` 的入口按口径标注：摆平段 / `land` 摆位 / `moon` 摆位 / `surface attitude` 写 `BODY`，跃迁对准 / `face` / `turn`（右乘局部轴）/ 存档恢复保持或保留原口径 | `tablet/PortholeEditorHost.kt` |
| 9 | `FlightDynamics.step` 保留入参口径（转向右乘局部增量不换口径） | `flight/FlightDynamics.kt` |
| 10 | `dropSurfaceOwnership` 回切 `SKY`（离开地表 = 回到天球口径，`A` 值不 re-express，与旧代理翻 `null` 逐位一致） | `tablet/PortholeEditorHost.kt` |

**不变式**：

> 贴地带（`attitudeFrame == BODY`，即 `A` 被写成天体固定系之后）里，`船头 · 外法线` 必须等于当前姿态的正弦：
> 低头 60° ⇒ **−0.863 ± 0.005**；且正杆位必须让 `离地` 单调下降。
> 位移 / 走廊限速 / 逃逸锥 / 星尘四处的"船头"必须来自同一个口径判定。
> **口径由 `A` 的写入决定，不由 `terrainSurfaceRigBodyLabel`（T3 是否在画）决定**：
> 超巡接近（T3 已接管、`A` 未体固）口径必须是 `SKY`，否则接近走廊 `closingCosine` 算负、满速穿过天体。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 全量单测 `:app:testDebugUnitTest` | 全绿（含 `HostBudgetTest` 2 例、`HeadingFrameBridgeTest` 5 例、`DualFrameTest` 新增口径锁 1 例） | `模拟器已验证`（JVM） |
| `NAV-FRAME` 探针（修复前） | `口径=飞行态(错) 船头·外法线=+0.921 换算俯仰=+67.0°`，`离地` 21 km → 553 km 单调上升 | `模拟器已验证` |
| `NAV-FRAME` 探针（修复后，重构前） | `口径=地形态 船头·外法线=−0.865 换算俯仰=−59.9° 另一种口径·外法线=+0.961` | `模拟器已验证` |
| 重构（抽 `SurfaceHeadingFrameHost`）后复验 | `surface attitude 0 -60 0` + `lever 0.55`：`离地` 266.5 → 257.7 → 249.4 → 241.4 → 233.1 → 225.0 km（每 4 s 一采样，单调下降）；探针稳定 `船头·外法线=−0.863~−0.864 换算俯仰=−59.7° 另一种口径=+0.959` | `模拟器已验证` |
| 长时间连续下降（同一次运行，未再动杆位） | 从 266.5 km 一路降到离地 **100 m 地板**停住（`离面 100 m`），全程无回升；贴地后 `status` 的 `锥=否`（低头压向地面 ⇒ 不在逃逸锥内，与修复前 `锥=是` 相反） | `模拟器已验证` |
| 第 2 次复现修（`AttitudeFrame` 显式口径） | `DualFrameTest`：默认 SKY / 显式 BODY / `FlightDynamics.step` 转向不冲回；全量单测绿 | `模拟器已验证`（JVM） |
| 真机（第 1 次） | 未跑 | `未验证` |
| 真机（第 2 次复现 → 修复后重测，2026-12-12） | **通过**：`planet 20 2` 摆到地球半角 20°（离地 11 650 km，超巡 299.8 km/s）后接近走廊把闭合速度压到 0，船停在离地 309.2 km（`档位=SUBLIGHT 速度=0.0km/s 干扰=是`），**未穿过地球**（修复前同条件 112.7c 冲到 0.44 AU 穿过）；随后 `landing start` 走 APPROACH → LEVEL（`律速=1.0m/s 实测=1.00m/s`）→ DESCENT → DOCKED（5 m 锁存）全程连续，`landing takeoff` 20 s 到 100 m 交回自动控制（`LANDING: 起飞到位 离地=100.000m，交回自动控制`） | `真机已验证` |

### 第 3 次修复复测（2026-12-14）

- `:app:assembleDebug :app:testDebugUnitTest` 通过，6864 项中 6863 通过、1 跳过。
  `HeadingFrameBridgeTest` 8 项全过；旧实现重放时 `expected 0.9963008 but was -0.96495533`。
  `verify_bundle.py` 通过，已核实 APK 内的两份 bundle。以下仅为模拟器已验证。
- `land 3100000 2 0 0` 和 `face body 3` 仅作初态，正对地球，之后仅操纵推力杆。
  正速 +191.4 km/s 离地 2750.1 → 2644.8 km；反推后惯性仍前进，待速度为 −50 km/s，
  离地 2359.7 → 2473.0 km。`NAV-FRAME` 实际与画面径向均 −1.000，另一口径 +1.000。
- 同次飞行继续，固定视角、同一舷窗、`sun phase 45`，三次停车离地 2513.1 → 1744.0 → 2358.1 km，
  半角 45.82° → 51.73° → 46.87°。420 px 宽的缩略图 x=49 列蓝色球缘 y=148 → 101 → 139，
  先扩张后收缩（本机 `.tmp-shots/375-flight.png` 为等比例裁剪，右下为舱壁）。调头 180° 对照，
  两径向均 +1.000，另一口径 −1.000，正推离地上升。
- BODY 对照：低头 60°、杆位 0.55，每隔约 4 s 采样，离地 292.3 → 284.0 → 275.7 →
  267.0 → 258.8 → 250.5 km，末段两个径向均 −0.864，另一口径 +0.960，`锥=否`。
- SKY 起步：北纬 42° 东经 90°，`land 200000 2 42 90`、`face body 3` 仅作前置。
  `landing start` 后未再摆位，117 次采样地形均为 `earth-dem 可见=true`，未见超过 0.1 m 的回升。
  200 m 摆平，俯仰由 −90° 经 −26.84°、−3.30°、−1.23° 至 −0.54°，天顶与地法线同向；
  原经纬度 5 m 停靠。以上为画圈帧序调整前的复测。
- 最终包：增加 `FrameStageOrderTest` 摆平时序锁后全量 JVM 6864 通过、1 跳过、0 失败。
  模拟器 `face escape` 后首次与再次读取，两条逃逸圈与地法线均 +1.000，摆平中也保持同向。
  再跑 SKY 正反推、BODY 低头 60° 均符合判据。另以 `planet 20 2` 作唯一初态，首条离面
  12250.8 km，行星系超巡 299.8 km/s 时两径向 −1.000，离地 309179.1 m 自动退至亚光速、停稳。
  直接 `landing start`，未另摆位，观测 APPROACH → LEVEL（200 m）→ DESCENT → DOCKED（5 m 锁存）。
  降落 133 次采样均 `earth-dem 可见=true`，未见超过 0.1 m 回升；未单独采到扫描帧。

**未验证的部分**：

- 第 3 次修复后的真机复测，须再次获授权安装新包。
- 飞行态（无地形 rig）在真机上的换算一致性 —— 单测覆盖"等于 `SystemSkyFromCruise` 旧行为"，无实机读数。
- 逃逸锥放行的**观感**（`锥` 由 `是` 改回 `否`）只做了读数验证，未做升档放行的端到端操作验证。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.navigation.HeadingFrameBridgeTest"
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.flight.DualFrameTest"
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.architecture.HostBudgetTest"
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.frame.FrameStageOrderTest"
```

人工 / 日志判据（无法 JVM 化时）：

- **第 3 次复测**：在 `SKY` 下正对地球，前推离地下降，反推且速度已为负时离地上升；
  反向朝外则符号对换。`NAV-FRAME` 的 `船头·外法线` 与 `画面船头·外法线` 应在打印精度内一致。
  必须包含 `face body 3` 或天球读档场景，不能只用 `surface attitude`（它强制 BODY）。
  JVM 场景锁为 `HeadingFrameBridgeTest` 的三个 `given ...` 用例，含非零标定、滚转、斜向与极向到站。
  另以 `land 100 2 42 90` → `surface attitude 0 0 0` → `face escape` → `ring status`，
  检查切换后首次回读及稳定时两处 `与地法线` 都为 +1.000。`FrameStageOrderTest` 锁住投影顺序。
- `land 300000 2` → `surface attitude 0 -60 0` → `lever 0.55`；
  `adb logcat -s SpaceTraveler | Select-String "NAV-FRAME"` 必须出现
  `口径=地形态`、两项船头径向约 −0.866；另一口径取决于到站基与落点，不能用固定值替代。
- 连采 `status` 6 次（间隔 4 s），`离地` 必须单调下降；出现上升即为回归。
- `status` 的 `锥` 在低头压向地面时必须是 `否`。
- **第 2 次复现复测**（超巡接近段）：锁地球 + 超巡接近，`NAV-FRAME` 在「T3 已接管（半角 ≥60°）
  但未摆平」时必须是 `口径=飞行态`；`status` 的 `离地` 到地球不得出现「突然从几百 km 跳到 0.4 AU」的穿过。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **同一个四元数在两档里指两件事**：`A` 的语义由"谁在用 `R = A⁻¹` 摆几何"决定，不是由类型决定。
   以后再出现"同一个 `A` 的第二个消费者"，先问"它在哪个系"，再问"要不要换算"，最后只留一个入口。
2. **星尘正常 ≠ 位移正常**：星尘读姿态，位移读换算后的船头，两条链可以各自自洽而互相矛盾。
   判据必须跨链（`船头 · 外法线` vs 姿态正弦），只测一条链永远看不出。
3. **画面错优先查"跨坐标系比较"**：地面后退 / 天地反了 / 轨道线压在山坡上（BUG-0373）同一族，
   都是两个不同系里的量被直接比较。先找"这两个量各自的系"，比调参数快一个量级。
4. **巨类预算会逼你把口径收成入口**：本轮为了不超 `HostBudgetTest`，把判定与探针抽成
   `SurfaceHeadingFrameHost`；抽出来之后"唯一入口"这条才真正可执行（否则下一个调用方仍会自己判）。

**如果只能留一句**：不能从地形可见推断姿态参考系；用同一帧的实际积分方向对账地形根和锚点模型。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-11 | 模拟器 | 贴地 278 km，`surface attitude 0 -60 0` + `lever 0.9` | —（首次；同族 BUG-0148 §10.4 只修了画面回读链） | — |
| 2 | 2026-12-12 | 真机 | 太阳系内超巡接近地球，杆位 1.00（112.7 c）；T3 在 60° 半角（970 km）接管后 `A` 仍是天球，接近走廊 `closingCosine` 算负，半秒内从 970 km 冲到 0.44 AU 穿过地球 | 判据只锁「`A` 已体固（摆平段之后）」那一段，没锁「T3 已接管但 `A` 未体固（摆平段之前）」的空窗；全程分级加载把 T3 接管点推到 60° 半角后这段空窗才出现 | 本次是**超巡接近**（`A` 未体固被误判成体固），上次是**贴地**（`A` 已体固被误判成飞行态），方向相反 |
| 3 | 2026-12-14 | 真机 B3110，地球 SKY | 正推约 200 km/s 远离，反推 50 km/s 接近 | 旧测试只验方向函数往返，不验 CDLOD 根旋转；旧探针重复打印原始船头 | 地形漏乘星向基，`NAV-FRAME` 也漏换；见 §3 第 3 次 |

## 9. 未决 / 边界

- 贴地带还有没有别的地方直接消费 `shipAttitude` 而没走桥接？
  已知 `surface attitude` 回读、`currentSurfaceNavigationSnapshot`、设计 §4.1.1 表内四类都已是体固口径；
  其余（目标锁定 / 跃迁对准 / 导航球）在贴地带是否需要桥接**未逐条审计**，留给下一次动这块时按 §4.1.1 表核对。
- `escapeConeDotFromSkyHeading` 保留在 `SurfaceProximity`（可能仍有飞行态调用方），
  若审计后确认无调用方，应删除以免第三次踩中。
