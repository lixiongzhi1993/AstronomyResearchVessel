# BUG-0186：出舱后总是站在机尾外侧，人不在出舱口圆形下方

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-24 |
| 最后更新 | 2026-11-24 |
| 状态 | 已修复 · 待真机人眼 |
| 复现次数 | 1 |
| 影响模块 | `egress`（落点判定）、`landing`（模型几何常量）、`surface`（地表世界装配） |
| 回归锁 | `ShipLandingGearTest.全船机腹净空不足两米二 但出舱口正下方站得直`、`EgressPlacementTest.默认不出舱口外移 人站在出舱口圆形正下方` |
| 相关文档 | [`design/egress.md`](../design/egress.md) §2.3 / §2.3.1；[`changes/2026-11-24-egress-beacon-and-landing-shift.md`](../changes/2026-11-24-egress-beacon-and-landing-shift.md) §6 |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「外移把"人在机腹下"变成了"人正对机尾 0.6 m"，这一项仅在飞船高度不足时，
> 尽量还是让人出舱在机腹出舱圆形下方」

| 关键词 | 说明 |
| --- | --- |
| `人正对机尾` | 出舱第一帧正对船尾喷口，船占满上半屏 |
| `出舱落点外移=4.40m` | 日志原串（`EgressPlacement.outwardShiftLogLine`） |
| `BELLY_CLEARANCE 满足=true` | 外移原因枚举 `OutwardShiftReason.BELLY_CLEARANCE` |
| `原点=(0.00, 0.22, -9.40)` | 飞船被反解到 z = −9.40（默认应为 −5.00） |
| `机腹净空`、`局部净空`、`站不直` | 同一判据的三种叫法 |

**可观察的行为**：

- 每次出舱（`egress`）后，日志恒为 `出舱落点外移=4.40m 原因=BELLY_CLEARANCE 满足=true`；
- 飞船原点恒为 `z = −9.40 m`（中间出舱口在局部 `z = +5.0`，所以玩家被摆在机尾外侧 0.68 m）；
- 出舱第一帧的视野里，上半屏是船体尾段（黑剪影），脚下方才是地表；
- 玩家往机头方向走 4 m 才能回到"出舱口正下方"。

**不成立的行为**（用来排除误解）：

- **不是**光柱/光环错位：光柱、落点、反解三者自洽（反解单测通过），三者一起被推到了机尾外侧；
- **不是**地形问题：把飞船层关掉（`surface world ship off`）后地形与天空完全正常；
- **不是**"生成时随机"：同一天体、同一落点，外移量恒为 4.40 m。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（Emulator 6.2.1 / SDK 6.2.8），`StageStyle.Full` 地表 Stage |
| 前置 | `land 9`（地球）→ `sun phase 45` → `landing start` 降到 5 m → `egress` |
| 步骤 | 1. 进 T3 贴地带；2. `egress`；3. 看 `SURFACE-WORLD` 日志的 `出舱落点外移=` 与 `飞船已落地 原点=` |
| 触发概率 | 必现（100%） |

## 3. 根因

**一句话**：外移判据取的是**全船最低点**（0.6646 m），而要判的是**出舱口正下方那一片船体**
的高度（局部 2.4283 m）；两者相差 1.76 m、位置相差 11 m，于是"站得下"被判成"站不下"。

- 根因 A（路径：`EgressPlacement.hatchLandingShift` 的默认参数）：
  默认 `bellyClearanceM = ShipLandingGear.BELLY_CLEARANCE_M`，而
  `BELLY_CLEARANCE_M = hull_min_y − gear_min_y` 是**全船 9 296 个非起落架顶点**的最低 Y 减三腿最低 Y。
  实测那个最低点在 `x = +0.294 / z = −6.539`（机头侧龙骨，前起落架附近），
  与出舱口（`x = 0 / z = +5.0`）相距 ≈ 11.6 m —— 它不描述出舱口上方的任何几何。
- 根因 B（路径：`ShipLandingGear` 的常量注释）：
  注释把 `BELLY_CLEARANCE_M` 写成"决定人能不能站到机腹下"，
  于是下游照抄它做站立判据。**注释里的一句错话导致了一处必然的外移**。
- 根因 C（`EgressPlacement.outwardShift` 的分支顺序）：净空够 → 不外移、净空不够 → 外移到
  "脚下离船体 ≥ 0.6 m"。后者在中间口必然要 4.32 m 以上（`z` 从 +5.0 到 +8.7207 再 +0.6），
  所以一旦根因 A 成立，结果必然是"人站到机尾外侧"。

三条里 A 单独成立就足以造成现象；B 是 A 的来源；C 决定"错得有多远"。

**为什么以前没发现**：上一轮修的是 BUG-0185（整屏被加法光柱冲白）。当时只要"人不卡在船体里"
就算通过，判据是"外移满足=true、地形波段与关飞船逐项相同"，**没有一条判据问"人应该站在哪"**。
外移 4.40 m 反而让光柱离开了轴心、不再被衰减到 0，看起来"更像有光柱"，掩盖了错位。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 新增实测常量：`HATCH_STAND_RADIUS_M = 0.7`、`HATCH_HULL_LOCAL_Y_M = 2.205476`、`HATCH_LOCAL_CLEARANCE_M = 2.428321`（三口中最小） | `landing/ShipLandingGear.kt` |
| 2 | `BELLY_CLEARANCE_M` 的注释改成"**不是**出舱站立判据"，并说明它仍用于全船口径 | 同上 |
| 3 | `hatchLandingShift` 的默认净空改为 `HATCH_LOCAL_CLEARANCE_M`（局部） | `egress/EgressPlacement.kt` |
| 4 | 新增可复跑的测量脚本：`measure_hatch_clearance.py` → `hatch_clearance.json` | `docs/resources/starship_v1_rigged/tools/` |
| 5 | 外移分支**保留**（改名为兜底），并由单测显式走一遍 | `EgressPlacementTest` |
| 6 | `ShipLandingGearTest` 锁住"0.6646 < 2.2 ≤ 2.4283"这一对事实 | `ShipLandingGearTest` |

**不变式**（修复后必须一直成立的那句话，写成可断言的形式）：

> `ShipLandingGear.HATCH_LOCAL_CLEARANCE_M == HATCH_HULL_LOCAL_Y_M − lowestContactLocalY`
> 且 `≥ EgressPlacement.MIN_BELLY_CLEARANCE_M` ⇒ 默认 `hatchLandingShift(...).shiftM == 0.0`、
> `reason == NONE`；只有显式传入 < 2.2 m 的局部净空才允许出现非零外移。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模型测量（`measure_hatch_clearance.py`，`LandingGear_Deploy` 末帧） | 中口局部净空 **2.4283 m**（船体最低 Y 2.2055 @ `x=−0.004 / z=+5.040`）、左 2.5732、右 2.5732；全船最低点确在 `x=+0.294 / z=−6.539` | 实测（资产级） |
| JVM `:app:testDebugUnitTest --tests "com.spacetraveler.egress.*" --tests "com.spacetraveler.landing.*"` | 全绿（退出码 0），含两个新增回归锁 | JVM 已验证 |
| 模拟器 `egress` 全链路 | `出舱落点外移=0.00m 原因=NONE 满足=true`、`飞船已落地 原点=(0.00, 0.22, -5.00)`（修前 `−9.40`）；飞船层 A/B 差异 72% 像素 ⇒ 整机在画；`board` 回舱后舷窗 `TRUSTED` | `模拟器已验证` |

### 5.1 回填（2026-11-24 11:05，模拟器 `emulator-5554`）

`land 9` → `sun phase 45` → `landing start`（`阶段=DOCKED 离地=5.000m`）→ `egress`：

```
SURFACE-WORLD: 飞船已落地 原点=(0.00, 0.22, -5.00) 光柱落点=(0.00, 0.00)
SURFACE-WORLD: 出舱落点外移=0.00m 原因=NONE 满足=true
```

- 飞船原点 `z = −5.00`（修前 `−9.40`）⇒ 中间出舱口（局部 `z = +5.0`）的世界位置正好是 `z = 0`，
  即**玩家脚下**；`光柱落点=(0.00, 0.00)` 与脚下一一致。
- 截图 `--burst 8`：`surface world ship off` 做 A/B ⇒ 逐像素平均差 **37.4**、差异 > 8 的像素 **72%**，
  飞船确实在画（不是"没渲染出来"）。
- 分层亮度（五等分，RGB 均值）：飞船 on `5/9/12/130/155`、飞船 off `42/86/110/221/159`。
  即**上 60% 视野是机腹**（暗部 `5–17`），下面 40% 是地面 —— 与"人站在机腹正下方"一致。
- 回舱：`board` ⇒ `STAGE-OPEN[Mixed]`、舷窗 `分级状态 TRUSTED`、`行星球面代理 激活=1`，
  往返正常。

**未验证的部分**（不许省略，没有就写"无"）：

- 真机人眼：站在 2.43 m 的机腹下方抬头是什么观感（是否会觉得"顶太低"）。
- **机腹偏暗**：不是几何错误。2026-11-24 已接入太阳平行光（受光面 `+12.6`），但机腹 **`10.5/255` 不变**
  —— 机腹法线朝下，缺的是**环境光 / IBL**，见 [`changes/2026-11-24-surface-sunlight.md`](../changes/2026-11-24-surface-sunlight.md) §5。
- 左右两个出舱口的实际落点（单机只用中间口，JVM 侧按三口最小值保守）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.egress.*" --tests "com.spacetraveler.landing.*"
python docs\resources\starship_v1_rigged\tools\measure_hatch_clearance.py
```

人工 / 日志判据（无法 JVM 化时）：

- `adb logcat -s SpaceTraveler | Select-String "出舱落点外移"` ⇒ 必须是
  **`出舱落点外移=0.00m 原因=NONE 满足=true`**（这一行在修复后**恒出现**，包括 0 的情况）；
- `Select-String "飞船已落地"` ⇒ 中间口 `z` 必须是 **−5.00**（不是 −9.40）；
- 改模型后：`measure_hatch_clearance.py` 的 `minimum_local_clearance_m` 必须 ≥ 2.2，
  否则说明飞船真的变矮了，这时**才**允许外移（并更新常量）。

## 7. 踩坑教训（本 bug 最值钱的部分）

1. **"净空"是个局部量，不是一个数**。同一个模型在不同 XZ 上的头顶高度差 1.76 m；
   凡是要判"人能不能站在这儿"，判据必须限定在**人站的那一片**，不是全模型的最小值。
2. **兜底路径一旦变成默认路径，就再没人检查它是否被触发**。4.40 m 的外移有日志、有单测、
   也"满足=true"，看起来一切正常 —— 缺的判据是"应该外移多少"，而不是"外移有没有成功"。
3. **注释写错会变成代码错**。`BELLY_CLEARANCE_M` 的注释说"决定人能不能站到机腹下"，
   下游就真的这么用了。常量注释里的"用途"要和它的"定义域"一致。
4. 凡是"模型派生量"，都要能一键重跑（`measure_hatch_clearance.py`），否则换模型后常量静默过期。

**如果只能留一句**：判"能不能站"要用**站着那一点正上方**的净空，全模型最小值只说明"整艘船底下最矮在哪"。

## 8. 复现历史（旧 bug 复现时追加；首次修复也记一行）

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-24 | 模拟器 `emulator-5554` | `land 9` → `landing start` → `egress` | —（首次） | — |

## 9. 未决 / 边界

- 局部净空的采样半径取 0.7 m（一个人 + 转身余量）。若将来允许"两人并排站在船下"，
  半径要加大，量出的局部净空会变小。
- 判据用**包围盒/顶点最低值**，没有考虑"头顶是斜面、可以站在斜面下"的情况；
  真实观感由真机人眼确认（`未验证`）。
