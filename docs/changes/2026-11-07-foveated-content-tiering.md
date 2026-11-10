# 修改报告：注视点内容分级（ADR-0017 Phase 4）——注视方向平滑 + 注视分区开关 + B 档星尘降频

- 日期：2026-11-07
- 触发：用户指令「继续下一阶段开发工作」+ ADR-0017 §5 Phase 4
- 影响面：设计（A/B 档判据、B 档到底降什么、玩家可调项）· 代码（`window/activity/` · `window/render/` · `universe/` · `navigation/` · `settings/` · `tablet/` · `debug/command/`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计（A/B 判据） | 判档用**原始头朝向**；`gazeHalfAngleDeg` 恒为 `null`，视锥 69° 内一律 A 档 | 判档用**平滑后的注视方向**；`gazeHalfAngleDeg` 由玩家设置（默认关），开着时 P/2 内是 A、之外是 B | ADR-0017 §3.3 / §3.4 |
| 2 | 设计（新增） | — | 注视方向一阶低通 τ = **0.2 s**，按**角度**插值（slerp），`α ≥ 0.99` 直接吸附 | 头姿抖动会让档位在阈值上每帧翻转 |
| 3 | 设计（B 档语义） | B 档「等同 A」（Phase 2 留下的占位） | B 档 = Portal / 天球**照常**，只有星尘重烘从 40 Hz 上限降到 **10 Hz** | ADR-0017 §3.2：稳态只有 CPU 侧重烘是我们能动的 |
| 4 | 设计（迟滞来源） | A/B 边界用 `exitHysteresisDeg`（3°）自己做迟滞 | 复用 `GazeConeMembership`：±2° 回滞 + **0.4 s 最短停留**（进锥立刻、出锥要停留） | ADR-0017 §3.5「不要造第二套锥」 |
| 5 | 需求（新增玩家设置） | — | 平板「设置 → 分级渲染」：注视分区开关（默认**关**）+ 注视区半角 5–30°、步长 0.5°，持久化 | ADR-0017 §3.4 |
| 6 | 观测（新增） | 只能肉眼看星尘顺不顺 | `render gaze` 给出逐窗**累计重烘次数**，两次读数相减除以间隔 = 该窗 Hz | B 档降频需要一个能断言的判据 |
| 7 | 调试（新增） | — | `render gaze` / `render gaze on\|off` / `render gaze <半角>`（越界拒绝） | 模拟器头位挪不动（KB C34） |

## 2. 每条变更的展开

### 2.1 判档方向从「头朝向」改成「平滑后的注视方向」

- **原来的设计**（ADR-0017 §6.1 的落地实现）：`cullInactiveWindows(eye, headForward)` 直接拿
  `currentViewerPose().forward` 算夹角。
- **新的设计**：
  - `window/activity/GazeDirectionSmoother.kt`（新）：`update(target, dt)` 返回平滑后的单位向量。
    `α = 1 − e^(−dt/τ)`，τ = `DEFAULT_GAZE_SMOOTHING_SECONDS = 0.2f`。
  - **按角度插值**：每帧把方向朝目标转 `α × 当前夹角`（`previous·cos(step) + perpUnit·sin(step)`）。
    不做「向量线性插值后归一化」——nlerp 的角速度不均匀，90° 阶跃只走完 56% 的角度，
    与一阶低通要求的 63% 对不上，公式就推不动了。
  - 帧卡顿（`α ≥ 0.99`，即 `Δ ≥ 0.92 s`）直接吸附；首帧 / `reset()` 也是吸附。
  - 坏输入（零向量 / NaN）**不污染历史**，这一帧继续用旧方向。
- **为什么改**：VR 头姿叠着心跳与颈肌的微动。拿原始朝向直接判，窗会在阈值上每帧翻转 ——
  而星空（点状自发光）与星尘（运动条纹）恰好是外周最容易被察觉闪烁的两类内容
  （ADR-0017 §3.3）。τ 取 0.5 s 会让 0.3 s 的快速转头出现"看着新窗、旧窗还是 A"；
  取 0.05 s 压不住抖动。0.2 s 是两端之间的建议值。
- **影响**：`window/activity/GazeDirectionSmoother.kt`（新）· `tablet/PortholeEditorHost.kt`
  （`gazeSmoother` 字段 + 每帧 `update`，设置变化时 `reset`）· `PortholeScene.cullInactiveWindows`
  的形参从 `headForward` 改名 `gazeForward`。
- **没覆盖的**：没有做"注视方向与头朝向分开"（眼动），因为没有任何设备给眼动数据。

### 2.2 注视分区作为玩家设置（默认关）

- **原来的设计**：`WindowActivityConfig.gazeHalfAngleDeg` 只有常量、恒为 `null`，
  即视锥 + R 度内**一律 A 档**（ADR-0017 §3.4「先不引入新行为」）。
- **新的设计**：
  - `settings/FoveationSettings.kt`（新）：`gazePartitionEnabled`（默认 `false`）+ `gazeHalfAngleDeg`
    （默认 15°，范围 5–30°，步长 0.5°，**先吸附再钳制**），持久化在 `spacetraveler_settings`。
  - 平板「设置 → 分级渲染」：`注视分区` Toggle + `注视区半角` Stepper（±0.5°）+ 两段释义。
  - 调试指令与平板按钮**走同一条写路径**（同一个 `FoveationSettings` 实例），
    避免"调试能改、界面不能改"的两套状态。
- **两个半角的口径不同，不要合并**：无眼动 15°（头朝向当注视方向，误差 ±10–15°）、
  有眼动 12°（文献 5–15° 半径区间中段）。`eyeTrackingAvailable` 当前恒 `false`，
  `setEyeTrackingAvailable(true)` 是唯一预留入口（且只把"仍是 15° 默认值"的情况降到 12°）。
- **为什么改**：分级会改变画面（外周窗星尘变疏），属于**观感取舍**，必须玩家能关掉；
  半角可调是因为不同人对"看到哪里算看清"的界限差别很大。
- **影响**：`settings/FoveationSettings.kt`（新）· `tablet/settings/SettingsAppScreen.kt` ·
  `tablet/TabletShell.kt` · `tablet/PortholeEditorHost.kt`（`applyGazePartitionIfNeeded`，每帧一次比较，
  **排在判档之前**，否则平板读数与画面差一帧）· `window/render/PortholeScene.setGazePartition`。
- **没覆盖的**：没有做眼动探测（`EyeTrackingProvider` 只在 SDK 里存在，设备是否给数据未核实）。

### 2.3 B 档：只降星尘重烘频率（40 Hz 上限 → 10 Hz）

- **原来的设计**：`StarDustRig` 每帧最多烘一扇窗，`due` 门槛是
  `STAR_DUST_SNAPSHOT_INTERVAL_SECONDS = 0.025f`（40 Hz 上限）。所有活跃窗同等竞争。
- **新的设计**：
  - `StarDustField.STAR_DUST_PERIPHERAL_INTERVAL_SECONDS = 0.1f`（10 Hz）。
  - `StarDustRig.advance(..., peripheralWindowFlags)`：外周窗的 `due` 用 10 Hz 门槛。
    条数与方向**都不变** —— 只是重烘变慢，两次重烘之间的残余运动仍由 GPU 侧按时间外推。
  - `PortholeSpace.SkyRig.peripheral` + `setPeripheralWindows` / `peripheralWindowFlags`：
    与休眠集合同一套写法，但**完全不碰 Portal**。
  - 新增逐窗 `bakeCountOf(index)`：读数用，不是性能指标。
- **为什么是 10 Hz**：B 档窗在外周，Portal 还开着、"窗内容"由平台渲染，我们只能在
  自己的 CPU 侧重烘预算上做取舍。拉到 4 Hz（0.25 s）时，以 90°/s 转头扫过外周窗
  （每步 22.5°）能看出"条纹一段一段跳"；10 Hz 足以维持连续流动的观感。
- **为什么不是更低频的视觉降档**：星点限额 / 晕圈关 / 低模壳都要按层估工（ADR-0017 §9 #3），
  本轮不做，画面元素一个没减。
- **影响**：`navigation/StarDustField.kt` · `navigation/StarDustRig.kt` · `universe/PortholeSpace.kt` ·
  `window/render/PortholeScene.kt`（`WindowActivitySummary.peripheralWindowIds`）·
  `tablet/PortholeEditorHost.kt`（两张标记表分别喂 `space` 与 `dust`）。
- **没覆盖的**：真机上 10 Hz 是否足够顺（模拟器无外周视觉、帧率不可比）。

### 2.4 A/B 迟滞复用 `GazeConeMembership`

- **原来的设计**：`WindowActivityTracker.tierFor` 用同一个 `exitHysteresisDeg`（3°）同时做
  C 档和 A/B 档的迟滞。
- **新的设计**：
  - A/B 边界交给 `surface/GazeConeLod.kt:GazeConeMembership`（`halfAngleRad = P/2`）：
    **进锥立刻**（玩家转过来就该看到全效果）、**出锥要停留 ≥ 0.4 s**。
  - C 档边界仍用 `3°` 的角度余量（关 Portal 是重操作，换材质、动渲染节点，角度余量更合适）。
  - 注视成员资格**每帧都推进**，包括休眠窗 —— 不推进的话，睡够了回来会带着旧的"锥内"状态，
    40° 的窗被判成 A 档（单测 `休眠唤醒后不会带着旧的注视状态` 钉住）。
  - `updateConfig`：半角 / 活跃上限 / 迟滞变化时清空成员资格与档位缓存。
- **为什么改**：ADR-0017 §3.5 明确要求复用 ADR-0012 已落地并单测过的注视锥判定。
  两个边界方向相反地不对称是有意的：进出差错要防**重操作反复**，进出注视区要防**闪烁**。
- **影响**：`window/activity/WindowActivityCulling.kt` · `PortholeScene.setGazePartition`。
- **没覆盖的**：0.4 s 这个值直接沿用 ADR-0012 的落地值，没有针对内容档重新标定
  （模拟器上没法做"外周闪烁"的主观判定）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/architecture/ADR-0017-tiered-activity-rendering.md` | 新增 §6.4 落地记录（as-built + 实测 Hz + 未验证项）；§5 Phase 4 行标注已落地；§6.1 的两条「明确未做」改为已完成并指向 §6.4；§9 #3 改为「已部分定」 |
| `docs/changes/README.md` | 本报告索引一行 |
| `docs/glossary.md` | 未改：本轮没有引入新名词，用的都是表里已有的「注视区 / 外周 / 休眠 / 注视点内容分级」 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `.\gradlew.bat :app:testDebugUnitTest` | 全绿（新增 4 个测试类：`GazeDirectionSmootherTest` / `FoveationSettingsTest` + 扩充 `WindowActivityCullingTest` / `DebugCommandParserTest`） | `模拟器已验证`（JVM） |
| 星尘重烘频率（`render gaze` 逐窗累计次数，间隔 10 s，`lever 1`） | `render gaze on`：窗 1（0.4°）= **23.0 Hz**、窗 6（26.9°）= **8.2 Hz**；`render gaze off`：**17.4 / 17.5 Hz** | `模拟器已验证` |
| `render tier force c` → `auto` | 6 窗全部 `-> DORMANT`（关 Portal、窗面换玻璃），恢复后重新打开 | `模拟器已验证` |
| `render gaze on\|off` / `render gaze 8` / `render gaze 40` | 前三条回执与平板读数同步；40 被拒（超 30° 上限） | `模拟器已验证` |
| 平板设置页（`uiautomator dump` + 截图） | 出现「分级渲染 / 注视分区 / 注视区半角」，拨动后与调试指令读数一致 | `模拟器已验证` |
| 切换瞬间观感 | 模拟器头位挪不动（KB C34），只能靠改半角制造 A→B 切换；**没有**"转头扫过外周窗"的真实场景 | `未验证` |
| 真机 / 眼动 | 未上机；无设备给眼动数据，实际用的是无眼动的 15° | `未验证` |

## 5. 未决问题

- **B 档是否需要视觉降档**：本轮只降重烘频率，星点 / 晕圈 / 网格一份没减。若真机读数显示
  B 档的 GPU 成本仍然可观，再按层估工做低模。
- **10 Hz 在人眼里够不够**：只能真机定。判据是"转头扫过外周窗时条纹是否一段一段跳"。
- **0.4 s 停留是否适合内容档**：沿用 ADR-0012 的值，没有针对"外周闪烁"重新标定。
- **真眼动**：`EyeTrackingProvider` 只是 SDK 里存在，设备给不给数据未核实；接入后要把
  `eyeTrackingAvailable` 接到探测结果上，并把注视方向与头朝向分开。
