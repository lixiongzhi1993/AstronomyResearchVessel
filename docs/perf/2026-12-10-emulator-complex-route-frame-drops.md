# 复杂航线帧率低谷采集（模拟器，2026-12-10）

- 日期：2026-12-10
- 环境：模拟器 `emulator-5554`（PICO Spatial，冷启动后首个会话）
- 航线：
  1. **星系团跃迁**（先跑）：`warp lock chart:group/10009` + `lever 1` → 真实 TRANSIT（见 §2.4）
  2. **三航点降落航线**：`route start LAND|火星|0|0;LAND|地球|30.5|114.3;LAND|谷神星|0|0`
- 手段：`res status`（帧间隔 / 帧体 / 热线程）+ `perf on` → `perf report` / `perf report raw` / `perf order` + `perf reset` 分段归因
- 档位：**`模拟器已验证`（只证明"低谷在哪、谁在花时间"）**。
  按 [`shared-knowledge-base.mdc`](../../.cursor/rules/shared-knowledge-base.mdc)：
  **模拟器帧率不能当真机性能预算**，本文件的秒数只用于定位与排序，不得写进真机预算。

---

## 1. 一页结论

| 序 | 低谷 | 实测（模拟器） | 主因（`perf`） | 判定 |
| --- | --- | --- | --- | --- |
| 1 | **进 T3 那一段降到 1–2 fps** | 单帧 5101.9 ms（`land 100 2`，**归属未定位**）；另一次 4804.4 ms；冷进程复测：装配 5.37 s 墙上、之后 `帧体均=756.8`、`在画=63` 要 ~47 s | **建槽只占 1.98 s**（`T3-POOL 合计=1982.0ms`）；真正吃帧预算的是 `t2Raster=487.5ms/帧`（抽帧间隔 200 ms 在 770 ms/帧下失效） | **A 类（§6.5 加载态缺失）+ B 类（预装配期谁让路无条文）** → [BUG-0349](../bugs/BUG-0349-t3-assembly-single-frame-freeze.md)（根因已按实测重写） |
| 2 | 系内超巡接近行星 | **5.9–8.3 fps**（间隔均 120–169 ms，p95 383–500 ms，最大 1166 ms） | `flight.systemCruise=12.9ms` + `dust=13.7ms` + `sky=11.2ms`，另有后台 `ST-T0-EarthDisc` 抢核 25–38% | 设计已允许的量（星尘 30 Hz / 每帧一窗）+ 无预算条文 → 记为**测量**，不是缺陷 |
| 3 | 地表下降 / 起飞（火星） | 9–13 fps（间隔均 77–110 ms，最大 400 / 1383 ms） | `DefaultDispatcher` 热线程 70–98%（地表生成 / 上传） | 与 #1 同源（T3 流式 + 装配），稳定后回到 32 fps |
| 4 | 航线启动那一帧 | 983 ms 单帧 | 未细分（同帧含切场 + 存档） | 待定位 |
| 5 | 巡航稳定期 / 地表稳定期 | **32.4 fps / 30.8 ms**；地表稳定后 **32.2 fps / 31.0 ms** | `systemCruise` 常驻 12 ms | 常态基线 |
| 6 | **跃迁疾驰档（真实 TRANSIT）** | `JUMP_SECTOR` 10.3 fps → `JUMP_SUPERCLUSTER` **6.3 → 4.8 fps**（帧体均 144.8 → 201.0 ms，最大 407.1 ms） | **`redshiftCurtainBuild` 每次 168–171 ms**（p95 291 / max 439），268/488 帧都在重建；`warpShear` 105.2 ms/帧；`AndroidUI=85.7%` | **B 类（设计没写"单次重建预算"）+ 实现可优化** → [BUG-0355](../bugs/BUG-0355-warp-curtain-rebuild-eats-frame.md) |

**一句话**：常态 32 fps 可用；**跃迁疾驰档掉到 4.8–6.3 fps（水幕每次重建 170 ms）**；
进 T3 的那一段（装配 + 填充）要 ~47 s 才到满覆盖，其间 1–2 fps；超巡接近行星的全程压到 6–8 fps。
跃迁那笔是"逐顶点光谱积分放进了每次几何重建"（实现可优化 + 设计缺单次预算条文），
T3 那笔是设计明文要求分帧而实现没做（A 类），超巡那笔是"没有预算条文"的性能债（B 类）。

---

## 2. 分段实测

### 2.1 帧统计（`res status`，每段一个采样窗 240 帧）

| 阶段 | 间隔均 | p95 | 最大 | 帧体均 | fps | 热线程 |
| --- | --- | --- | --- | --- | --- | --- |
| 舱内巡航（刚进场景） | 30.8 ms | 50.0 | 66.7 | 13.9 ms | 32.4 | `AndroidUI 50%` |
| 火星 SEEKING（起航线后） | 45.6–52.4 ms | 66.7–83.3 | 983.3 | 35.6–36.6 ms | 19.1–22.0 | `hud-texture-upload 32.6%` |
| 火星 APPROACH / DESCENT | 77.3–110.0 ms | 116.7–416.7 | 400.0 / 1383.3 | 61.5–95.4 ms | **9.1–13.0** | `DefaultDispatcher 70–98%` |
| 地球超巡接近（巡航线） | 120.1–169.0 ms | 383.3–500.0 | 1166.7 | 106.7–151.8 ms | **5.9–8.3** | `ST-T0-EarthDisc 25.6–38.0%`、`ST-Schedule-1 21.9–29.8%` |
| 地球 DESCENT（稳定后） | 30.8 ms | 50.0 | 83.3 | 20.0 ms | 32.2 | `AndroidUI 58.3%` |
| `land 100 2` 装配帧 | 89.0→264.2 ms | 1100–1316 | **5116.7** | 最大 **5101.9 ms** | 3.8–11.2 | `DefaultDispatcher 52.9–97.6%` |
| 地球 T3 贴地常驻（63 块） | 64.8–68.1 ms | 83.3–100.0 | 233.3 | 54.1–57.0 ms | 14.7–15.4 | `AndroidUI 83%`、`DefaultDispatcher 27–33%` |

> 采样窗为什么会滚动：`res` 每 240 帧重开一个窗口，`最大` 只看窗口内；
> `本段最长间隔` 是累计值，所以 4800/5116 ms 会一直挂在那里当"本段最坏"。

### 2.2 模块归因（`perf report`）

**A. 系内超巡段（1291 帧，帧体均 31.7 ms）**

| 模块 | 均摊/帧 | 占帧体 | 最贵切片 |
| --- | --- | --- | --- |
| `flight` | 18.6 ms | 59% | `systemCruise=12.9` `cruiseProximity=4.2` `warpShear=1.1` |
| `dust` | 13.7 ms | 43% | `starDustBake=4.86` `starDustSwap=4.07` `starDustUpload=3.63` |
| `sky` | 11.2 ms | 35% | `cruiseSkyUpdate=5.73` `skyProxy=5.39` |
| `terrain` | 2.1 ms | 7% | `cruiseSurfaceBand=1.77` |
| `hud` | 2.0 ms | 6% | `updateHud=2.04` |

**B. T3 装配窗口（779 帧，含 5.1 s 那一帧）**

| 模块 | 均摊/帧 | 占帧体 | 最贵切片 |
| --- | --- | --- | --- |
| `terrain` | **100.2 ms** | 223% | `cruiseSurfaceBand=62.5` `t2Raster=37.0` |
| `flight` | 86.8 ms | 193% | `systemCruise=78.7` |
| `sky` | 14.3 ms | 32% | `cruiseSkyUpdate=7.13` `skyProxy=6.74` |

### 2.3 帧内顺序读数（`perf order`，巡航稳定期）

前五名：`systemCruise 10.36 ms` · `starDustBake 5.85` · `starDustSwap 4.94` ·
`updateHud 1.90` · `warpShear 1.42`。其后 `cockpit 1.16`、`starDustField 0.90`、
`updateNavSphere 0.71`、`starMap 0.71`、`renderTiers 0.39`。

### 2.4 跃迁疾驰档（真实 TRANSIT，2026-12-10 冷启动复测）

**复现前提（关键）**：必须是真实跃迁（`warp lock <星图目标>` + `lever 1` → 充能 → TRANSIT）。
用 `tier lock <档位>` 只改档位、不进 TRANSIT 时，`WarpRedshiftCurtain.isActive` 为假
⇒ `淡入=0.00`、水幕一次都不建，读数会好看得完全量不到问题（见下表"反例"行）。

| 采样点 | 档位 | 帧率 | 帧体均 / 最大 | `redshiftCurtainBuild` | `warpShear` | 热线程 |
| --- | --- | --- | --- | --- | --- | --- |
| 起步 15 s | `JUMP_SECTOR` | 10.3 fps | 61.8 / 608.4 ms | —（未采样到） | — | `AndroidUI 79.8%` |
| +20 s | `JUMP_SUPERCLUSTER` | 6.3 fps | 144.8 / 608.4 ms | 出现 174/394，出现时 **168.1**（p95 286.2 / max 439.4） | 83.5 ms/帧 | `AndroidUI 87.0%` |
| +32 s | `JUMP_SUPERCLUSTER` | **4.8 fps** | 201.0 / 407.1 ms | 出现 268/488，出现时 **171.0**（p95 291.3 / max 439.4） | 105.2 ms/帧 | `AndroidUI 85.7%` |
| **反例** | `tier lock jump_cluster`（无 TRANSIT） | **27.9 fps** | 12.5 / 30.0 ms | **一次都不出现** | 0.99–1.26 ms/帧 | `AndroidUI 32.5%` |

**同段其它切片**（出现时均值，ms）：`redshiftCurtainUpload 17.2`（p95 29.5 / max 48.5）、
`starDustBake 7.0`、`starDustSwap 5.9`、`starDustUpload 7.2`、`systemCruise 3.5`。

**为什么是"每帧都重建"**：

- 节流是**墙上时间** `REBUILD_INTERVAL_SECONDS = 0.1 s`；
- 单次重建本身要 168–171 ms（≈ 0.17 s > 0.1 s）⇒ `shearCurtainSinceRebuild` 每帧都被撑过阈值；
- 于是每帧都付一次重建 ⇒ 帧时间被锁在重建耗时上 ⇒ 帧越慢越确定"每帧都重建"的自锁闭环。
- 成本来源：`buildHalf` 对 880 个顶点逐个 `RelativisticDoppler.directionChromatic`
  → `chromaticRgb` → `observedLinear`，每次 81 波段两遍积分（≈ 14.3 万次 `exp` + 1760 次数组分配）。

**与档位的关系**：`JUMP_SECTOR 10.3 fps → SUPERCLUSTER 4.8 fps`，随 β 与档位参数一起恶化；
顶档 `JUMP_OBSERVABLE` 未测。

### 2.5 航段时长实测（同批后台采样，10–12 s 一次）

只记"每段在哪个状态待了多久"，用于后续给绕行门 / 接近段定节奏；不是帧率数据。

| 航点 | 观测时长 | 时间线（按采样点） |
| --- | --- | --- |
| 1/4 地球 | 0 → 120 s 进接近 | `SEEKING 绕行=1段` 0–50 s（26 246 888 km/s、船头持续变化）→ 50–110 s 降 `SUBLIGHT 191.4 km/s` 稳定 → 120 s `DESCENDING / APPROACH` |
| 2/4 月球 | 约 60 s | `APPROACH 262.9 m` → `DESCENT 72.1 → 10.7 m`（判定 `TOO_HIGH → READY`）→ `TAKEOFF 73.4 → 98.9 m` → 72 s `SEEKING 3/4` |
| 3/4 火星 | ≥ 48 s（采样起点已在 `APPROACH`） | `APPROACH → LEVEL`(24 s) `→ DESCENT`(36 s) `→ TAKEOFF`(48–60 s) `→ 72 s SEEKING 4/4`；转段后 `landing status` = `NO_TERRAIN 离地=NaNm 天体=—`（深空无地形，正常） |
| 4/4 谷神星 | ≥ 204 s 仍在绕行 | `SEEKING 4/4 绕行=1段`，采样结束时（204 s）未进接近（当轮手动收场） |

**要点（两条，一条是测量、一条待核实）**：

1. 两个"背面目标"（地球、谷神星）都要先过 `绕行=1段` 的飞门，耗时 120 s / ≥204 s。
   设计 `autopilot.md` §3.3 **只给了门的几何**（6 × 接近壳、单段 78°、到门判据 = 角度 + 半径带）
   与"绕行段的速度由 `ApproachCorridor` 管"，**没有给"飞门段允许多久"** ⇒ 时长本身记为测量。
2. **待核实（可能是 A 类偏离）**：设计 §3.3 参数表写「两门弦最低点 `4.66 × 壳 > 2 × 壳`，
   **绕行段留在超巡**」，而本次地球段实测在 `SEEKING 绕行=1段` 里出现 **50–110 s 的
   `SUBLIGHT 191.4 km/s`**（191.4 = 亚光速上限）。两种解释都成立、目前没有区分开：
   ① 走廊限速在门附近把档位压到亚光速（设计允许的限速行为）；
   ② 绕行段掉出超巡（设计明文说"留在超巡"⇒ 偏离）。
   判据：绕行段内 `status` 的 `档位=` 是否出现过 `SUPERCRUISE`，以及与门半径 / 接近壳的比值。
   本轮不建档，下一轮定向实验（`warp`/`status` 连采 + `NAV-CORRIDOR` 门半径读数）再定。

### 2.6 跃迁档位阶梯的爬升节奏（杆位 1.00 按住，3 s 一采）

| 时间 | 档位 | `status` 的 `速度=` |
| --- | --- | --- |
| 0–3 s | `SUPERCRUISE` | `537221.1 km/s` |
| 6 s | `JUMP_STELLAR` | `3 471 360 917 504` |
| 27 s | `JUMP_SECTOR` | `5 342 077 848 863 637 500` |
| 33 s 起 | `JUMP_SECTOR` → `GALACTIC` → `INTERGALACTIC` | **`6 613 996 748 165 611 500`（恒定）** |
| 72 s（采样结束） | `JUMP_INTERGALACTIC` | 同上，**仍未到 `JUMP_CLUSTER`** |

- **约 15 s 一档**（`SECTOR` 27 s → `GALACTIC` 42 s → `INTERGALACTIC` 60 s）。
- 速度在 33 s 就钉在 `6.61×10¹⁸ km/s`（= 699 kly/s，`JUMP_CLUSTER` 顶速）不再上升，而档位标签继续爬 ——
  **这不是缺陷**：`throttle-tiers-and-warp.md` §4.5.1「越界档的速度上限取 `max(本档上限, 本段距离上限)`」，
  杆位 1.00 压在越界档时速度本来就可以超出当前档量程。
- 同一批数字就是 [BUG-0354](../bugs/BUG-0354-hud-speed-raw-km-per-second-digits.md) 里那串 19 位裸数字的来源。
- **测量注意**：想采到 `JUMP_CLUSTER` 需要 ≥ 80 s，本轮 75 s 的循环上限差一档没等到（后来手动复测才拿到）。

---

## 3. 逐项与设计对照

| 项 | 设计怎么说 | 实现实测 | 判定 |
| --- | --- | --- | --- |
| 星尘重烘 | 30 Hz 重烘、**每帧最多一扇窗**、脏窗排队（`frame/FrameStage.STAR_DUST_BAKE` 的顺序依据） | `bake+swap+upload = 12.6 ms/帧`，巡航期每帧都在付 | **不是偏离**：设计允许。但设计**没有写"巡航中什么条件必须重烘"**（每扇窗每帧都脏 ⇒ 预算被常年打满）→ B 类缺口 |
| 天球跟随 | 按桶重烘，桶键不变不烘 | `cruiseSkyUpdate=5.7–11.7 ms/帧`，逐帧 | 逐帧重摆天体是按设计（天体随船动）；**值不值得这个价没有预算条文** → B 类 |
| 系内超巡 | 语义位移 → 窗外角位置 / 半角 / 轨道环（无每帧预算） | `systemCruise=12.9 ms/帧`，常驻第一 | **B 类**：设计未覆盖"每帧预算" |
| T3 装配 | §6.5：36 槽预建 ≈3.3 s，**"超过 1.5 s 仍须分帧 + 加载态"**；§6.3：地形层**不能在抵达那一帧才建**，必须在 T2 中带预热 | **首轮归因已被后续实测推翻**：建槽合计仅 1.98 s（均 31 ms/槽，时间闸门生效），不是一帧建完；吃帧预算的是 T2 窗面光栅 487.5 ms/帧，导致 `在画=63` 要 ~47 s | **A 类（加载态缺失 / §6.5 约束 2）+ B 类（预装配期谁让路没条文）→ BUG-0349（根因已重写）** |
| T0 圆面图集 | T0 只画到 12°，分级开启后 2–12° 走低模球 | 后台线程 `ST-T0-EarthDisc` 在接近全程占 25–38% CPU，与主线程抢核 | 待核实：角径 0.1–0.2° 时仍在反复进图集，需查桶键粒度 |
| 导航球瞄准 | 目标光点在可见区内时不出箭头；不变式残差应为 0 | 残差 `0.000000`；`夹角 79.76°` 与 `箭头 θ=79.8°` 一致；`船体系方位 -77.65°/俯仰 33.77°` 复算 `acos(cos·cos)=79.76°` 自洽 | **无缺陷** |
| 自动驾驶转向 | 干扰离场段朝向逃逸方向 | `夹角 129.32° → 86.00° → 26.23° → 4.92° → 1.33° → 1.08° → 0.78°` 单调收敛 | **无缺陷**（BUG-0348 修好后） |
| 导航球"窗外侧" | — | 3 扇窗存在时打 `窗外侧=0 扇窗 / 未建立`：球半径 3 m < 眼到窗 4.47 m，球面不穿窗面 | 行为正确，**读数文案易误读**（建议改成"球面未触及窗面"） |
| 红移水幕重建 | §3.1：组合根每帧写朝向、按 `REBUILD_INTERVAL_SECONDS = 0.1 s` 节流重建几何（亮度烘在顶点色里） | 真实 TRANSIT 下每帧都重建，单次 **170 ms**；`tier lock` 反证：遮罩不激活时该切片一次不出现 | **B 类（未写"单次重建预算"）+ 实现把慢变量（逐顶点色）放进快循环 → BUG-0355** |

---

## 4. 建议的下一步（按第一性原理排序）

| 序 | 动作 | 为什么现在做 |
| --- | --- | --- |
| 1 | 修 BUG-0349：装配/填充期让 T2 光栅让路（甲）+ 补加载态（乙） | 47 s 的 1–2 fps 直接打穿原则 2 的"逐帧渐变"；单帧 5 s 的归属另需定位 |
| 2 | **拍板 BUG-0355 的水幕修法（A 色缓存 / B GPU / C 降频 / D 后台）** | 跃迁是用户最先感知到的段落，170 ms/帧的重建把"疾驰"变成幻灯片；A 方案纯 CPU 且能 JVM 锁 |
| 3 | 给 `systemCruise` / `cruiseSkyUpdate` / 星尘重烘补**帧预算条文**（B 类缺口） | 没有条文，下一次改谁都"没超标" |
| 4 | 真机量同一航线，取得真机帧预算 | 模拟器数字不能定预算（本文件所有秒数都只用于排序） |
| 5 | 查 T0 图集桶键粒度（是否每帧换桶） | 后台线程常年 25–38% CPU，是纯浪费 |

---

## 5. 复现命令

```powershell
# 清场（取证：藏掉无关界面）
.\tools\debug\send-command.ps1 "panel hide"
.\tools\debug\send-command.ps1 "tablet hide"

# 归因
.\tools\debug\send-command.ps1 "res reset"
.\tools\debug\send-command.ps1 "perf reset"
.\tools\debug\send-command.ps1 "perf on"

# 跑航线
.\tools\debug\send-command.ps1 "route start LAND|火星|0|0;LAND|地球|30.5|114.3;LAND|谷神星|0|0"

# 分段读
.\tools\debug\send-command.ps1 "route status"
.\tools\debug\send-command.ps1 "res status"
.\tools\debug\send-command.ps1 "perf report"
.\tools\debug\send-command.ps1 "perf order"

# ---- 跃迁疾驰档（BUG-0355）：必须是真实 TRANSIT，不能用 tier lock ----
.\tools\debug\send-command.ps1 "virtual off"
.\tools\debug\send-command.ps1 "warp lock chart:group/10009"   # 星系团 PGC 10009
.\tools\debug\send-command.ps1 "perf on"
.\tools\debug\send-command.ps1 "res reset"
.\tools\debug\send-command.ps1 "perf reset"
.\tools\debug\send-command.ps1 "lever 1"                        # 充能 → 对齐 → TRANSIT
# 等 15–30 s，先确认遮罩真的在画（淡入必须是 1.00，否则测的不是跃迁段）
.\tools\debug\send-command.ps1 "shear curtain normal"
.\tools\debug\send-command.ps1 "status"
.\tools\debug\send-command.ps1 "res status"
.\tools\debug\send-command.ps1 "perf report raw"
```
