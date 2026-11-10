# 修改报告：飞船姿态拆成「舱室标定 Δ」+「天球旋转 R」

- 日期：2026-11-04
- 触发：用户澄清四个实体的关系（锚点模型 / 飞船 / 舱室 / 导航球），并指出 Agent 此前
  「模型朝向与飞船朝向分离」的说法是错的
- 影响面：需求 · 设计 · 代码（`flight/` / `navigation/` / `navsphere/` / `universe/` /
  `tablet/PortholeEditorHost` / JVM 单测）；**同日 S1–S6 已全部落地**（实施结果见 §9.5）

完整的代数、不变式、逐文件改法与迁移步骤见
[ADR-0015](../architecture/ADR-0015-delta-sky-rotation-split.md)，本文只记"从什么改到什么 + 为什么"。

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计修正 | `FlightState.attitude` 一个量同时表示"船↔天球""船↔舱""天球↔舱" | `modelAttitude`（`Δ`，船↔舱，只有抓握写）+ `skyRotation`（`R`，天球↔舱，只有飞行写）+ 只读导出 `shipAttitude = R⁻¹Δ` | 用户 2026-11-04：不标定时房间与飞船刚性绑定，推杆转向改的是"飞船在天球里的朝向" |
| 2 | 设计修正 | 导航球上的所有元素都按一个姿态摆 | **固定信息**（准星）用 `Δ`，**动态信息**（逃逸圈 / 后续箭头）用 `R` | 用户原话：「导航信息必然包含飞船自身位姿信息……也会有一些表示宇宙方位的指向性信息」 |
| 3 | 设计修正 | 开局 `A = I`，靠 `skyMount` 内容偏移让窗外正前方是银心 ⇒ `A·(−Z)` 与窗外差 150° | 开局 `Δ₀ = I`、`A₀ = galacticAimAttitude()`、`R₀ = Δ₀·A₀⁻¹`；**删 `skyMount`** | 目标锁定 / 跃迁对准 / 逃逸锥都读 `headingDirection()`，必须与玩家看到的正前方一致 |
| 4 | 设计修正 | `cabinFrame` 参与 `R = cabinFrame · A⁻¹`，名字暗示"舷窗定义船头" | **删除**；将来房间整体倾斜时在组合根对 `R`、`Δ` 同时左乘 `roomMount` | 当前恒为单位阵；保留它只会让人再从墙推朝向 |
| 5 | 设计修正 | 星尘实体朝向 = `A · spinBody` | 星尘朝向 = `Δ · spinBody` | 星尘挂在房间（Stage）里，参考系是船↔舱；`A·spinBody` 在纯旋转下是常量（[BUG-0026] 二次复现） |
| 6 | 需求补充 | 无 | **完全静止时星尘不可见**（`activity == 0` ⇒ 亮度 0） | 用户 2026-11-04：「星尘在飞船静止时也存在」（[BUG-0036]） |

## 2. 每条变更的展开

### 2.1 三个旋转、两个写入者

- **原来的设计**：`FlightState.attitude` 是唯一姿态字段，被四处当成不同的量使用
  （`FlightDynamics.step` 改它、导航球准星读它、逃逸圈应当读"天球在房间里的朝向"却没读
  （[BUG-0034]）、拖动标定把结果写回它（[BUG-0035]）、星尘用它当"船在房间里的姿态"
  （[BUG-0026] 复现））。
- **新的设计**：
  ```
  Δ  modelAttitude   S → C   只有 setModelAttitude（抓握拖动 / nav anchor rot）
  R  skyRotation     U → C   只有 withShipAttitude（飞行积分 / 跃迁对准 / turn）
  A  shipAttitude    S → U   = (R⁻¹ · Δ).normalized()，只读
  ```
  **不保留 `attitude` 别名**：留着它，下一次仍会有人拿它当天球姿态或模型姿态。
- **为什么改**：三个量合起来 6 个自由度，一个 3 自由度的变量装不下；把它们塞进一个字段，
  就只能靠 `skyMount` 这种"内容偏移"补差值，而它不参与任何坐标运算。
- **影响**：`FlightState` / `FlightDynamics` / `FlightSession` / `NavSphereRenderState` /
  两个渲染端 / 星尘调用方 / 组合根 / 调试指令 / `FlightDynamicsTest` 中的 2 条。
- **已实施**：S1 先保留 `attitude` 别名验逐位等价（29 条全绿），S2 删除别名并逐个修调用点。

### 2.2 导航球的两类信息

- **原来的设计**：`NavSphereRenderState.attitude` 一份姿态喂给准星与逃逸圈。
- **新的设计**：准星（固定信息）用 `modelAttitude`；逃逸圈等世界标记（动态信息）用
  `skyRotation`；逃逸轴字段改名为 `escapeAxisUniverseDirection`（它从来不是 Stage 方向）。
- **为什么改**：用户明确「导航球上信息并不一定与十字准星一样与锚点模型的位姿刚性绑定」。
  逃逸圈要指向**宇宙里的**天体方位，必须随天球一起转，不能随船一起转。
- **影响**：[BUG-0034] 的直接修法（渲染态里已经有 `R`，不需要再传一个"临时天球旋转"）。
- **没覆盖的**：后续的球面导航箭头按同一规则（用 `R`），本轮不实现。

### 2.3 开局姿态与 `skyMount` 的删除

- **原来的设计**：`A₀ = I`，"窗外正前方是银心"由 `skyMount = galacticAimAttitude()⁻¹` 实现
  ⇒ 窗外画面对了，但 `headingDirection()` 指向天球 −Z，与窗外差 150°。
- **新的设计**：`Δ₀ = I`、`A₀ = galacticAimAttitude()`、`R₀ = Δ₀·A₀⁻¹`
  （与旧 `skyMount` 数值逐位相同）；首帧日志同时打 `Δ` 与 `R`。
- **为什么改**：消除"数据正确但代数不自洽"的 150° 差值；目标是让目标锁定 / 跃迁 /
  逃逸锥读到的"船头"与玩家在窗里看到的正前方是同一件事。
- **影响**：`initialFlightAttitude()` 拆成 `initialModelAttitude()` 与 `initialShipAttitude()`；
  瞄准类调试入口改传 `A`。
- **没覆盖的**：拆分后 `A` 的数值会变（这正是修正），目标锁定 / 逃逸锥的实测对照见 ADR-0015 §8.2。

### 2.4 星尘参考系

- **原来的设计**：`applyDustField(shipFrame = state.attitude)`。
- **新的设计**：`shipFrame = state.modelAttitude`（`Δ`），且**每帧无条件写朝向**的判据保留。
- **为什么改**：`StarDustField.advance` 按船体角速度把 `spinBody` 累积成 `δ⁻¹`，
  同一帧里 `A` 被积分成 `A·δ`，于是 `A·spinBody ≈ 常量` —— 转向时星尘纹丝不动。
- **影响**：[BUG-0026] 二次复现的修复方式；新增锁为 ADR-0015 §5.4 第 11 条。
- **同批独立修的**：星尘"静止可见"（[BUG-0036]）判据不同（亮度 vs 朝向），
  设计变更见 [`2026-11-04-star-dust-idle-invisible.md`](2026-11-04-star-dust-idle-invisible.md)。
- **没覆盖的**：光条长度仍固定 1.2 m（长度随速度变需要双网格，不在本次）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`architecture/ADR-0015-…`](../architecture/ADR-0015-delta-sky-rotation-split.md)（新） | 完整方案：定义、不变式、模块清单、单测适配、迁移 S0–S6、风险；**S6 时状态改「已实施」并补 §9.5 实施结果** |
| [`requirements/index.md`](../requirements/index.md) | 「已定」表一行，S6 时改为「已实施 S1–S6」 |
| [`requirements/notes-2026-11-04.md`](../requirements/notes-2026-11-04.md) | 追加「第三轮（方案）」与「第四轮（实施）」条目 |
| [`bugs/BUG-0026`](../bugs/BUG-0026-star-dust-orientation-frozen-on-turn.md) | 次数 2 · 补根因 C · 已修复（参考系改 `Δ`）· 回归锁 `DualFrameTest` 第 11 条 |
| [`bugs/BUG-0034`](../bugs/BUG-0034-nav-sphere-world-marker-missing-sky-rotation.md) · [`BUG-0035`](../bugs/BUG-0035-anchor-drag-writes-calibration-into-flight-attitude.md) | 已修复（圈按 `R` 摆 / 抓握只写 `Δ`），补回归锁与验证档位 |
| [`bugs/BUG-0036`](../bugs/BUG-0036-star-dust-visible-when-stationary.md) | 已修复（门限 + 0.25 s 淡出到 0），设计变更见 [`…star-dust-idle-invisible.md`](2026-11-04-star-dust-idle-invisible.md) |
| [`bugs/BUG-0037`](../bugs/BUG-0037-turn-rate-too-fast-unlocated.md) | 已测量：`0.8101 rad` 在设计窗口内 ⇒ 非缺陷、属手感取舍 |
| [`bugs/README.md`](../bugs/README.md) | 症状表 / 索引表同步；状态词表新增 `已测量 · 手感取舍` |
| [`design/flight-controls.md`](../design/flight-controls.md) | §3 重写成「三个旋转 + 不变式 + 开局初值 + 抖动」；§6 星尘参考系改 `Δ`、静止不可见；§8 验证表补 `DualFrameTest` 与新读数 |
| [`design/nav-sphere.md`](../design/nav-sphere.md) | 补「两类信息用两个旋转」；锚点模型姿态 = `Δ`；抓握写回改 `setModelAttitude`；§11 未决 #6 标为已解决 |
| [`design/star-dust-tuning.md`](../design/star-dust-tuning.md) | "静止底噪 0.16" 作废：`INTENSITY_BASE` 改定义为"刚过门限亮度"，新增 `ACTIVITY_DEADBAND` / `INTENSITY_FADE_SECONDS` 两个旋钮 |
| [`glossary.md`](../glossary.md) | 新增「舱室标定 `Δ`」；`船体姿态` 改为 `A = R⁻¹Δ` 只读；`cabinFrame` / `skyMount` / `attitude` 标为已删除并给替代 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 代数自洽（`R = Δ·A⁻¹` 与两种操作） | `DualFrameTest` 12 条全绿 | `JVM 已验证` |
| `FlightDynamicsTest` | **30 条**（29 条原有 + 1 条 2 s 转角区间）全绿 | `JVM 已验证` |
| 全量单测 | 126 类 / 1261 例 / 0 失败 | `JVM 已验证` |
| 模拟器 §8.2 五条指令 | 未跑 | `未验证` |
| 真机 §8.3 三条观感 | 未跑 | `未验证` |

## 5. 未决问题

1. **`nav anchor rot` 改成写 `Δ`** 会改变调试习惯（旧脚本用它"转船头看圈"，改后星空不动）。
   是否要额外提供 `nav ship rot` 作为 `turn` 的别名？（**未加**，等负责人定）
2. **BUG-0036 与拆分同批还是先单独修**：已同批（S3），见 [`…star-dust-idle-invisible.md`](2026-11-04-star-dust-idle-invisible.md)。
3. **BUG-0037 转向过快**：已量数字 `0.8101 rad`（设计窗口 `[0.70, 0.82]`）⇒ 非调试残留、
   非常数偏大。是否要整体调慢属手感取舍，见 BUG-0037 §9。
4. 开局 `A = 银心方向` 后，`positionMeters` 的"世界速度"会指向银心；
   HUD 的"世界速度"文案是否改成"天球速度"（纯文案，未改）。
