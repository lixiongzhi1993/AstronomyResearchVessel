# 任务表：先 HUD 眼手协同调试，再飞行控制组件抓握（2026-12-09 起）

- 建立：2026-12-08 23:48
- 触发：开发人员定下一轮顺序 ——
  > 「下一轮会话首要目的是完成对玩家 hud 手眼交互的调试，积累数据总结手眼交互开发经验，
  > 然后完成飞行控制组件的即时/自锁定抓握的开发调试。这两项完成后再处理其他需求」
- 用途：把这两项拆成**可勾选、可验收**的条目，并给每条标明「现在什么状态 / 改哪个文件 / 判据是什么」。
  需求原文与决策见 [`user-messages-and-decisions-2026-12-08.md`](user-messages-and-decisions-2026-12-08.md)，
  经验与数据口径见 [`design/hand-eye-interaction-lessons.md`](../design/hand-eye-interaction-lessons.md)。
- 名词：开发人员口语的"手眼交互" = 项目统一名 **眼手协同（Gaze-Pinch）**。

---

## 0. 硬顺序与完成门槛（不许跳）

```
Phase H：HUD 眼手协同调试          ← 首要；做完并通过 Gate H
   ↓（Gate H 通过才允许开工）
Phase C：飞行控制组件（座舱三件套）即时 / 自锁定抓握   ← 第二；通过 Gate C
   ↓
Phase X：其他需求（R16 双手、星图、唱片机、其余缺陷）
```

| 闸 | 何时算过 | 不通过时 |
| --- | --- | --- |
| **前置闸 P0** | ① 本轮有开发人员**明确**的真机开始指令（每轮一句，见 `real-device-debug-gate.mdc`）；② 开工第一件事 `cabin hand off` 且日志确认"调试手已关闭"；③ `adb -s <目标>` 显式指定 | 不碰真机；只能做 JVM / 模拟器可验部分，结论标 `未验证` |
| **Gate H** | §1 的 H1–H10 全部完成，且 §1.9 六项指标达标（M1–M6），经验文档当轮行已填 | 不许开 Phase C；先解决 H 的卡点或把卡点写进交接 |
| **Gate C** | §2 的 C1–C10 全部完成（C10 的读数表已写进 §2.1），且表内九项都能在日志里指到 | 不许开 Phase X；不许用"调试抓取"代替真人手感 |

> **为什么 Phase H 必须在前**：抓握的每一轮真机读数都依赖"手在哪、眼在哪、日志能不能对齐"。
> 眼手链路没稳之前，抓握的"没抓到"无法区分是手没到、判据太紧、还是合成手污染。

---

## 1. Phase H：HUD 眼手协同调试（首要）

**范围**：舱内四屏 HUD（hud-1..hud-4）的眼追悬停、捏合点击、行归属；
**不含**星图 HUD（`BUG-0314`）与沉浸控制条。

**现状一句话**：平台点击已能命中并派发（`处理=true`，真机已验证），但
① 悬停本身断续（眼向相邻夹角 20°–31°，22 s 自动收起 5 次）；
② 点击会落到相邻行（`uv` 反推误差）；
③ 自算射线起点与 HUD 眼位是否同源**没有同刻证据**。
三条都在 [`BUG-0307`](../bugs/BUG-0307-hud4-tap-lands-one-row-low.md)（**第 3 次复现**，按缺陷规则必须补纯函数锁）。

| ID | 事项 | 现状 | 改哪里 | 判据 |
| --- | --- | --- | --- | --- |
| **H1** | **统一读数一行**（眼位 / 眼球方向 / HUD 眼位 / 头位 / 头向 / 悬停行 / 平台实体 / `uv` / 米坐标 / kind / 是否接受） | **无**：字段分散在 `EYE-RAY`、`HUD 平台点击`、`hud status` 三条，且不保证同帧 | `tablet/EyeRaySource.kt` · `hud/HoverRaySource.kt` · `hud/adapter/HudDeckSurface.kt`（记录点）+ `PortholeEditorHost` 汇合成一行 | 同一行能读出全部字段；点击当帧必打一行；格式见经验文档 §2.2 |
| **H2** | **起点同源**：先用同一行日志证明"eye-pos / 眼追起点 / HUD 眼位"是否同源，再**二选一**（默认候选：悬停射线起点取 HUD 实际使用的眼位，只借眼追方向；备选：HUD 摆位改用眼追原点）。**不许两套源并存** | 未实施；R4 的 0.31 m 差值来自**跨文件**读数，不是同刻证据 | `hud/HoverRaySource.kt`（或 `tablet/EyeRaySource.kt` 的出口）+ `hud/HudDeckSpec`/`HudDeckRig` 的眼高来源；纯函数 `gazeOriginChoice(headEyeM, eyePoseOriginM)` | 同一行日志里"射线起点"与"HUD 眼位"距离 ≤ 0.02 m；纯函数锁 3 例；日志能证明改前差多少 |
| **H3** | **方向滤波 + 退化**：中值或低通 ≥5 帧；帧间夹角 > 12° 时退回头朝向并打降级日志 | 未实施 | `hud/HoverRaySource.kt` + 新纯函数 `gazeStability(prev, next)` | 静止注视同一行时悬停跳动 ≤ 1 次/秒；22 s 内自动收起 0 次（基线 5 次） |
| **H4** | **实建 hud-4 的 16 个格实体（2 列 × 8 行）**并挂 `CollisionComponent` + `InteractableComponent`，名字用 `HudRowEntities.nameOf` | **只有解析、没有实体**：`HudRowEntities.kt` 与 `HudDeckSurface.rowOf` 已就绪，平台 `targetEntity` 仍只回 `hud-4` | `hud/adapter/HudMeshFactory.kt` / `HudPanelAdapter` / `HudDeckSurface` 建实体处；`interaction/InteractiveSurfaceCatalog.kt` 状态 | 日志 `平台实体=hud4.row.RIGHT_DOWN.3`；点 10 次中平台行与动作行一致 ≥ 9 次（M1） |
| **H5** | **落点唯一**：动作只用平台 `targetEntity` / 换算后的米坐标；悬停行只做反馈 | 代码口径已有（`interaction/TapLanding.kt`），但缺一条"用到悬停行判落点"的静态守卫 | `app/src/test/java/com/spacetraveler/architecture/` 加规则（类似 `SpatialInputRulesTest`） | 单测能失败：把悬停行写进落点判定即红 |
| **H6** | **版式与偏差同轮验收**：hud-4 双列版式下量 M1 / M2，不分开签收 | 双列已实现（JVM 已验证），真机未与偏差一起验 | 无需改代码；按 §1.9 测 | 双列版式下 M1 ≤ 1/10 且 M2 ≤ 0.5 格 |
| **H7** | **A/B：眼追 vs 手柄点同一按钮** | **从未做过** | 真机两轮：手柄可用时各点同一按钮 5 次 | 两次 `uv.v` 差 ≤ 半格高（M2） |
| **H8** | **数据汇总回写**：把当轮 M1–M6 填进经验文档 §6，把新发现写成 §5 的 E 条目；平台事实（数据率 / 噪声 / 权限）回写 `docs/knowledge-base/pico-spatial-runtime/06-interaction-and-gestures.md` | 无 | `docs/design/hand-eye-interaction-lessons.md`、`docs/bugs/BUG-0307` | 文档里有当轮行；`BUG-0307` 的档位与次数按实测更新 |
| **H9** | **眼追状态自检**：每轮开始打一次"授权 / 有无最新数据 / 帧间隔 / 是否退化到头朝向" | 退化路径已实现，但没有一次性自检行 | `tablet/EyeRaySource.kt` + `debug/command`（挂在 `hud status` 或新 `eye status`） | 日志能读出四项；无授权时不出现"看起来能测"的假象 |
| **H10** | **自动收起判据可解释**：收起时打出"视线离开时长 / 判定阈值 / 当时方向" | 现有日志只有"视线离开 5 s"，无中间量 | `HudDeckRig` / `HudDeckSurface` 的显隐判定处 | 每次收起一行可解释读数；修完后 22 s 内 0 次 |

### 1.9 Gate H 的指标（与经验文档 §3 同一份定义）

| # | 指标 | 目标 |
| --- | --- | --- |
| M1 | 跨行率（点错行 / 总点击） | ≤ 1/10，连续两轮 |
| M2 | 眼追 vs 手柄 `uv.v` 差 | ≤ 0.5 格高 |
| M3 | 悬停跳动率 | ≤ 1 次/秒 |
| M4 | 22 s 静止注视的自动收起 | 0 次 |
| M5 | 注视→高亮延迟 p95 | ≤ 100 ms |
| M6 | 捏合→动作延迟 p95 | ≤ 50 ms（不含平台派发） |

> M5 / M6 若当前没有计时点，允许本轮先补计时再量；**不许用"感觉快了"代替**。

### 1.10 卡点处理

| 卡点 | 处理 |
| --- | --- |
| 眼追授权拿不到 / 设备不给数据 | 先做 H1 / H4 / H5 的 JVM 与模拟器可验部分；真机项标 `未验证`；**不得**因此宣布 Gate H 通过 |
| 平台 `targetEntity` 在行实体上仍不返回 | 记录原始 `SpatialTapValue` 全部字段（含 `targetEntity` 是否 null），回到 H4；同时保留 `uv` 兜底但标"未根治" |
| 手柄不在场（只有手势） | H7 的 A/B 改到下一轮；其余指标不受影响 |
| 时间不够 | 只做 H1–H4 + M1/M4 两项指标，把其余写成下一轮的明确条目；**不许**提前开 Phase C |

---

## 2. Phase C：飞行控制组件（座舱三件套）即时 / 自锁定抓握

**范围**：飞行摇杆（杆 = 即时 / 底座 = 自锁定）、速度推杆（推杆 = 即时 / 底座 = 自锁定）、
中央仪表台（整体 = 自锁定）。即 [`GrabCatalog`](../../app/src/main/java/com/spacetraveler/interaction/GrabCatalog.kt) 的前 5 个部位。

**设计权威**：[`design/grab-interaction.md`](../design/grab-interaction.md)
§1（两语义）、§2.1（1 cm 壳）、§4.3（即时优先）、§5.1–§5.5（座舱实现口径）、§5.7（壳尺寸表）。

**现状一句话**：三件套的壳与适配器都在（模拟器已验证），但
① 真机抓握第 5 次复现"抓不到"，其中判据被换壳缩到 6.5 cm（[`BUG-0320`](../bugs/BUG-0320-grab-envelope-shrunk-to-six-point-five-cm.md)）；
② 自锁定的 3 s **从未在真机进入过 `CHARGING`**（历史日志 `抓握=IDLE`）；
③ **即时优先于自锁定未实现**（[`R15`](tasks-2026-12-08-interaction-and-grab.md) §9：`CockpitFixtureGrab.hitFixture` 按"最近"取）；
④ 2026-12-09 真机新增三条已定位的缺陷：座舱喂**腕**而不是掌心、杆位/杆倾按**世界轴**投影（推杆 `-145°` ⇒ 方向相反）、
   命中"取最近"把即时区压成杆心一小圈（[`BUG-0328`](../bugs/BUG-0328-grab-point-offset-wrist-world-axis-nearest-shell.md)）；
⑤ 左手对座舱完全无效（写死右手）且控制手"右优先 + 上一任继续持有"会让左手的拳全局失效
   （[`BUG-0330`](../bugs/BUG-0330-left-hand-cannot-grab-cockpit.md)）。

| ID | 事项 | 现状 | 改哪里 | 判据 |
| --- | --- | --- | --- | --- |
| **C1** | **前置**：真手可信（`cabin hand off` / BUG-0323 的 TTL 若已修则验证生效） | 合成手曾压过真手 78 条注入 | `tablet/PortholeEditorHost` 的调试手入口（若尚未修 TTL，先修） | 日志"调试手已关闭"；真手握拳日志与手位读数同源 |
| **C2** | **壳判据复核**：杆胶囊 / 底座 OBB 在真人手掌尺度下"贴面能抓、壳外 2 cm 不抓"；记录 `gap` 读数 | 有效抓握距离 0.055 + 0.010 = 0.065 m；平板边缘已被证明不够（BUG-0320） | `cockpit/CockpitGrabEnvelope.kt` · `interaction/GrabShell.kt` · `CockpitFixtureGrab.hitFixture`（加一行 `gap` 读数） | 杆 / 底座各 6 方位（正/背/左/右/上/下）贴面抓住；壳外 2 cm 不抓；日志有 `gap=` |
| **C3** | **即时：摇杆四向** | 代码在（`CockpitFixtureGrab` 写 `FlightControl`），真机未验 | `cockpit/adapter/CockpitAssemblyRig.kt` · `CockpitFixtureGrab` §5.1 | 手右移 → 右偏航；前推 → 低头；后拉 → 抬头；满舵位移 0.062 m；**松拳当帧** `PITCH/YAW=0` |
| **C4** | **即时抓握推杆** | 已实现，新时长待设备复测 | [推杆设计 §3.3](../design/flight-controls-model-motion.md#33-手推行程与底座刻度) | 手推 Min ↔ 0 用 2 秒，0 ↔ Max 用 4 秒，速度全程约 8.5 秒，正常行程内松手即停。含特殊档总行程 140 mm，内侧指针对齐滑架中线。 |
| **C5** | **自锁定：摇杆 / 推杆底座** | 状态机在；模拟器读数见过 `CHARGING 语义=自锁定 进度=35%`（`docs/emulator/grab-shell-verify2.log` 11:36:32），**真机从未进入 `CHARGING`**（设备侧始终 `抓握=IDLE`） | `interaction/GrabHold.kt`（计时唯一来源 `GrabCatalog.SELF_LOCK_SECONDS`）· `CockpitFixtureGrab` §5.3 | 握拳 3 s 进度 0→100%；中途换部位清零；松手搬整件且不跳；跟手腕旋转（1° 量化） |
| **C6** | **自锁定：中央仪表台** | 同上 | 同上 + `CockpitGrabEnvelope.console` | 3 s 后整件可搬；两端各 0.23 m 也能抓（§5.7 的壳已覆盖） |
| **C7** | **R15 即时优先于自锁定**（手横跨杆 + 底座） | **已实现（2026-12-09，JVM 已锁；真机待复测）**：`interaction/GrabPartPriority` + `hitFixture` 改用它。原先缺陷：推杆即时区只剩杆心 φ6 cm × 5.5 cm | 抽纯函数 `grabPartPriority(candidates)`（即时全排在自锁定之前；同语义内保持既有顺序）→ `hitFixture` 改用它 | 手同时落在杆与底座：日志 `目标=飞行摇杆摇杆`，底座进度恒 0；纯函数锁 4 例（杆+底座 / 推杆+底座 / 仪表台独占 / 两即时） |
| **C11** | **抓握点与输入轴口径**（本轮新增） | **已实现（2026-12-09，JVM 已锁；真机待复测）**：判定点收成 `HandFrame.grabPointM`（手部追踪 = 掌心 / 手柄 = 握持点），杆位与杆倾改按部位当前姿态投影（`cockpit/GrabLeverAxis`） | 三处统一为 `HandFrame.grabPointM`；位移改成 `Δ·部位局部轴` | 部位 yaw = ±145° 时前推 1 cm ⇒ 杆位增加；`wrist.positionM` 在抓握路径里零出现（只留诊断读数） |
| **C12** | **控制手唯一 + 左手可用**（本轮新增） | **已实现 #1（2026-12-09，JVM 已锁）**：座舱改 `grabHand` / `grabKey` / `grabPointM`。未做 #2：控制手"另一手持续握拳 ≥0.4 s 可接管"（**待拍板**，见 BUG-0330 §4） | 座舱改 `grabHand` / `grabKey`；控制手加"另一手持续握拳 ≥0.4 s 可接管"（**待拍板**） | 只用左手握拳贴三件套 ⇒ 出现 `COCKPIT-GRAB` 行；`GRAB-ARB` 的 `换手=` 不因静置而涨 |
| **C8** | **跨启动存档** | 代码在（`saveLockedPose` / `restoreLockedPoses`），真机未验 | `platform/CabinLayoutStore.kt` · `CockpitFixtureGrab` §5.4 | 搬动 → 杀进程重启 → 位姿一致；坏记录（NaN / 6 m 外 / 埋地 / 四元数长度 < 0.5）回车默认 |
| **C9** | **读数与调试通道** | `cockpit status` 已有 `抓握= / 语义= / 目标= / 进度=` | `debug/command`（现有指令够用，缺 `gap`、"两只手"与"控制手"） | 每次抓握/换手/松手都有一行；不逐帧刷屏。**新增字段（2026-12-09 定）**：`控制手=左\|右`、`左手=掌(…) 腕(…)`、`右手=掌(…) 腕(…)`、`头=(…)` —— 这是区分"控制手选错手"与"关节坐标系不同"的唯一判据（[`BUG-0328`](../bugs/BUG-0328-grab-point-offset-wrist-world-axis-nearest-shell.md) §10.3） |
| **C10** | **记录与经验**：把真机读数表写进 §2.1，并把"壳 + 手尺度"的可复用结论补进 `grab-interaction.md` §2.1 的实施进度表 | 无 | 本文件 + 设计文档 | 表里每行有档位；设计文档状态列与实测一致 |

### 2.1 Gate C 的验收读数（每项都要能指到一行日志）

| # | 判据 | 记录内容 |
| --- | --- | --- |
| 1 | 杆即时四向 | 方向 / 手位移 / 轴值 / 满舵是否到 1.00 |
| 2 | 杆松手回中 | 松拳当帧 `PITCH=0 YAW=0`（同一帧号） |
| 3 | 推杆行程与停位 | 位移 / 杆位 / 松手后杆位保持不变 |
| 4 | 底座 3 s | `CHARGING` 进度序列 0→100%，实际耗时 ≈3.0 s（±0.2） |
| 5 | 换部位清零 | 手从底座移到杆：底座进度归 0，杆当帧抓住 |
| 6 | 搬整件 | 位置差 / 旋转差 / 是否跳变（首帧位移 < 2 cm） |
| 7 | 即时优先 | 手横跨两区时 `目标=` 是即时部位；底座进度 0 |
| 8 | 存档 | 重启前后位置 / 四元数差 |
| 9 | 六方位壳 | 每方位一次"抓住 / 未够到"及 `gap=` |

### 2.2 卡点与边界

| 卡点 | 处理 |
| --- | --- |
| 真人手掌尺度下 6.5 cm 仍然偏紧 | 按 BUG-0320 §4 建议 A：**只对薄板类**侧向外扩 0.025–0.035 m；座舱杆 / 底座优先用 C2 的 `gap` 读数判断，**不许**直接改 `HAND_RADIUS_M`（会连带改所有物件） |
| 自锁定 3 s 太短 / 太长 | 3 s 是用户定的产品值（`GrabCatalog.SELF_LOCK_SECONDS` 唯一来源）；改它属需求变更，必须拍板 + `docs/changes/` |
| 抓不住但 `gap` 很小 | 先查手位来源（掌心 vs 腕）与合成手，再查壳；见 [`BUG-0304`](../bugs/BUG-0304-tablet-grab-wrist-instead-of-palm.md) 的教训 |
| 手柄在场的干扰 | 抓握只认手部关节 + 壳；手柄射线只做回退，读数里要写"源" |

---

## 3. 待开发 / 待修正：文档位置总表（交接用）

> 下一轮读这一张表就知道"要改的东西写在哪"。状态是 **2026-12-08 23:48** 的快照。

### 3.1 本轮两项直接相关（P0 / P1）

| 类别 | 路径 | 现在的状态 | 本轮怎么用 |
| --- | --- | --- | --- |
| 需求/任务 | [`tasks-2026-12-09-hud-hand-eye-then-cockpit-grab.md`](tasks-2026-12-09-hud-hand-eye-then-cockpit-grab.md)（**本文件**） | 新建 | 唯一施工清单 |
| 经验/数据 | [`design/hand-eye-interaction-lessons.md`](../design/hand-eye-interaction-lessons.md) | 新建，§6 待填 | 每轮填 M1–M6 与 E 条目 |
| 设计（眼手） | [`design/interaction-standard.md`](../design/interaction-standard.md) §2.3 / §2.4 | 口径已定；§2.3 缺"起点同源 + 滤波"两条 | H2 / H3 完成后补进去 |
| 缺陷（HUD） | [`bugs/BUG-0307-hud4-tap-lands-one-row-low.md`](../bugs/BUG-0307-hud4-tap-lands-one-row-low.md) | **第 3 次复现 · 部分修复 · 观察中**；R4 / R5 未修；强制补锁 | Phase H 的主记录 |
| 设计（抓握） | [`design/grab-interaction.md`](../design/grab-interaction.md) §1 / §2.1 / §4.3 / §5 | §4.3 **未实施**；§5 座舱口径已定 | Phase C 的主设计 |
| 抓握清单 | [`interaction/GrabCatalog.kt`](../../app/src/main/java/com/spacetraveler/interaction/GrabCatalog.kt) | 前 5 个部位已登记 | C2 / C7 的唯一数据源 |
| 缺陷（抓握） | [`bugs/BUG-0320`](../bugs/BUG-0320-grab-envelope-shrunk-to-six-point-five-cm.md)（6.5 cm 争议）、[`BUG-0305`](../bugs/BUG-0305-cabin-grab-never-enters-hit-test.md)（第 5 次复现）、[`BUG-0304`](../bugs/BUG-0304-tablet-grab-wrist-instead-of-palm.md)（掌心采样） | 均未真机复验 | C2 的先验 |
| 调试手污染 | [`bugs/BUG-0323`](../bugs/BUG-0323-cabin-debug-hand-sticky-override.md) | 未修（TTL / 让位 / 授权） | **两阶段的前置闸** |
| 变更报告 | [`changes/2026-12-08-cockpit-grab-shells.md`](../changes/2026-12-08-cockpit-grab-shells.md)、[`changes/2026-12-08-grip-key-unification.md`](../changes/2026-12-08-grip-key-unification.md)、[`changes/2026-12-08-grab-rotation-follow.md`](../changes/2026-12-08-grab-rotation-follow.md) | 已归档 | 改口径前先读，别推翻 |

### 3.2 本轮明确**不做**、但仍待开发（Phase X）

| 需求 | 文档位置 | 状态 |
| --- | --- | --- |
| R16 双手规则（同件可双手 / 后抓者接管） | [`design/grab-interaction.md`](../design/grab-interaction.md) §4.4；[`tasks-2026-12-08-interaction-and-grab.md`](tasks-2026-12-08-interaction-and-grab.md) §9 R16；[`changes/2026-12-08-record-player-scope-decisions.md`](../changes/2026-12-08-record-player-scope-decisions.md) §2.4 | 已拍板"按原话改"，代码待重写（`interaction/HandOwnership.kt` 现为"先到者锁定 + 全局单控制手"） |
| R18 星图三条手势（食指选中 / 双手拉伸 / 单手平移） | [`design/immersive-star-map.md`](../design/immersive-star-map.md) §10.1；任务表 §9 R18 | 已接入手部输入，选中改用掐捏。菜单与结构的分流见[星图 §5](../design/immersive-star-map.md) |
| R19 星图 HUD 平移轮盘 | [星图 §10.1.3](../design/immersive-star-map.md) | 2026-12-17 已实现，松手保留平移，真机待验 |
| BUG-0321 剑指迟滞 | [`bugs/BUG-0321-sword-gesture-flaps-out-before-swipe.md`](../bugs/BUG-0321-sword-gesture-flaps-out-before-swipe.md) | 未修（进 2.60 / 持 1.90 / `LOST_GRACE_SECONDS` 0.45） |
| BUG-0322 望远镜仲裁 | [`bugs/BUG-0322-telescope-grip-skipped-when-eye-far.md`](../bugs/BUG-0322-telescope-grip-skipped-when-eye-far.md) | 未修（早退块 326–336；喂掌；壳顶 ~1.10 m） |
| 唱片机 O18 舱内点选放大 | [`requirements/tasks-2026-12-08-record-player.md`](tasks-2026-12-08-record-player.md) | 未实现（O19 多颗同时放大已拍板不做） |
| 唱片机 O1–O10 / O11–O16 | 同上 | 未完成 / 真机未验 |
| BUG-0323 调试手 TTL | [`bugs/BUG-0323`](../bugs/BUG-0323-cabin-debug-hand-sticky-override.md) | **例外：它是前置闸，必须在 Phase H 之前或同轮修掉** |
| 其余在册缺陷 | [`bugs/README.md`](../bugs/README.md) | 按索引状态 |

### 3.3 明确不改的（避免下一轮重复讨论）

| 项 | 结论 | 凭证 |
| --- | --- | --- |
| 旧唱片被顶替后"10 s 缩回" | 保留**立即缩回** | `changes/2026-12-08-record-player-scope-decisions.md` §2.1 |
| 多颗天体同时放大 | 保留**全局唯一焦点** | 同上 §2.2 |
| 添加音乐从系统文件列表 | 用**应用内 `MediaStore.Audio`** | 同上 §2.3 |

---

## 4. 顺序纪律

1. **Phase H 未过 Gate H，不开 Phase C**；Phase C 未过 Gate C，不开 Phase X。
2. 每一轮结束（不论是否达标）都要：更新本表状态 → 填经验文档当轮行 → 更新 `BUG-0307` 档位 → 交接。
3. 任何"判据口径"的改动（抓握距离、自锁定秒数、点击宽容窗）都要 `docs/changes/` + 开发人员拍板。
4. 真机授权按轮生效；每轮开工重新拿一句，不要沿用上一轮。

---

## 5. 不要做

- ❌ 为了"看起来有进度"跳过 Gate H 直接做抓握（本轮的核心教训就是顺序被跳过）
- ❌ 用手眼 / 抓握的模拟器读数填真机结论
- ❌ 用自算悬停射线判定"点了哪一行"（E1 / H5）
- ❌ 只改 `HAND_RADIUS_M` 修抓握距离（会连带改所有物件）
- ❌ 用 `cockpit grab` 调试抓取代替真人手感验收（它跳过 3 s 计时）
- ❌ 在 `cabin hand` 未关闭时采信任何手部读数
- ❌ 把跨文件、相隔数分钟的两行读数当成"同一时刻"（E1 的 0.31 m 教训）
- ❌ 未经拍板改自锁定 3 s、点击宽容窗、或双手语义
