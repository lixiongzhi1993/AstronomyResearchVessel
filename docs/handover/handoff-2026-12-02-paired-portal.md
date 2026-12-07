# 交接：成对矩形传送门迭代收口（2026-12-02）

> 上一份：[`handoff-2026-12-01.md`](handoff-2026-12-01.md) · 当天收口：[`handoff-2026-12-02.md`](handoff-2026-12-02.md) · 施工图：[`plans/2026-12-01-paired-portal-completion-plan.md`](../plans/2026-12-01-paired-portal-completion-plan.md) §19
> 本轮用户指令：**"由你自行制定开发计划，全量实施……直到传送门功能迭代开发完成"**，本轮结束点 = S8 收口 + 索引结账。

---

## 1. 一句话结论

成对矩形传送门的 **R1–R11 全部实现并在模拟器上逐条取证**（S0–S8 全绿），
两个调试开关换成产品门控，圆形平放门与两个一次性 Portal 探针从树里清退。
JVM **4 663 例 / 0 失败 / 1 skipped**（2026-12-02 复跑），索引 `--check` **退出码 0**。真机仍未验。

---

## 2. 本轮做了什么（按施工图编号）

| 项 | 交付 | 证据 |
| --- | --- | --- |
| **S0 / S1**（上一轮） | 门里地面归因 + 摆位竖直基准改"船体接触面" | §16 / §17；[BUG-0238](../bugs/BUG-0238-terrain-datum-uses-window-center.md) |
| **S3**（上一轮） | 穿行锁失败自愈（`PortalTraversalGate` + 两条出口） | §18；[BUG-0236](../bugs/BUG-0236-traversal-lock-no-failure-branch.md) |
| **S4** R1 配对 | `portal/PairedPortalPairing.kt`（`DoorAnchorPairing`，容差 `1e-5 m`）+ `SurfaceHandover.portalGeneration` | 日志：`配对 舱内门 … 有符号=+1.200/应1.200m … 配对=成立`、`舱外门配对代数=1 … 有符号=+2.000/应2.000m … 配对=成立` |
| **S2** R10 紫幕 | `portal/PortalLoadingCurtain.kt` + `PortalDoorRig` 的 `curtain` 子件（超时兜底、`contentToken` 防重亮） | 就绪淡出 `w=0.62 → 0.00`；超时行 `W 窗内内容等待超过 …s` 之后 30 s 不再亮。**现行口径见 §2.1** |
| **S5** R7 回执 | 地表 Stage 的 `door edit cabin` 明确拒绝 + 指路 | 回执原文见 §19.3 |
| **S6** B1 背面 | `door face away` 取证：`portal=false` + 全透明，门框里是真实房间 | 与正面逐像素差 29.6 %，无 `(0,0,0)` 矩形 |
| **S7** R8 边界 | `surface/SurfaceGatePlacement.kt`（五条判据、判定顺序固定）+ `door place <米> <度>` | 四条拒绝回执 + 合法点受理 |
| **S8** 收口 | `PairedPortalAvailability` 取代开关；`SURFACE_STAGE_STYLE = Mixed`；删圆形盘三件 + 两个探针文件 + 两个开关 | 停靠态进舱内 Stage 即建门；全链路 3 轮不崩 |

设计变更报告三份：
[`changes/2026-12-02-paired-portal-closeout.md`](../changes/2026-12-02-paired-portal-closeout.md)、
[`changes/2026-12-02-surface-stage-mixed-product-style.md`](../changes/2026-12-02-surface-stage-mixed-product-style.md)、
[`changes/2026-12-02-portal-curtain-and-traversal-reliability.md`](../changes/2026-12-02-portal-curtain-and-traversal-reliability.md)。

### 2.1 施工后修正（同一天，上机后自查发现）

| 缺陷 | 现象 | 修正 | 记录 |
| --- | --- | --- | --- |
| 紫幕盖住已画好的世界 | `T3-TILED … 在画=14` 时 `isReady(pool.isFull)` 仍 `false`；`8.0 s` 超时先到，洞里空着 | 就绪改喂 `apertureContentReady`（`TerrainTakeoverGate`：计划块里 ≥ 9 块上屏）；超时 `30.0 s` | [BUG-0239](../bugs/BUG-0239-portal-curtain-covers-ready-world.md) |
| 走到对面却不传送 | 走路每帧 ≈ `2 cm`，必然命中 `±2 cm` 消抖带；带内采样被当基准 ⇒ 跨越被吞 | `DoorTickResult.anchor`：只有离开消抖带的采样才前移基准 | [BUG-0240](../bugs/BUG-0240-traversal-swallowed-in-hysteresis-band.md) |
| 门框底角穿墙 / 门被夹到身后 | 摆放按旧圆盘半径 `0.60 m` 夹中心点；矩形门半宽 `0.85 m` | 夹取改按**门框足迹**（AABB，随朝向），沿前向射线截短；`< 0.6 m` **或门中心落不进内缩矩形（侧墙）**则不摆并回执 | [BUG-0241](../bugs/BUG-0241-cabin-door-footprint-borrowed-round-radius.md) |
| 水面拒绝没有现场证据 | 上一轮落点附近没有液态水面 | 2026-12-02 复测时存档停靠点正在**海面**（`地面Y=0.000`、窗内 `海面=38/38`）：`door place 3.0 0` ⇒ `落点是水面 —— 门没有地基` | §19.4；[收尾方案](2026-12-01-paired-portal-completion-plan.md) §19.4 |

复测判据（缺一条就不算通过）：
- `窗内内容就绪（等了 …s）—— 紫幕开始淡出（R10）` **必须出现**，`窗内内容等待超过 30.0s` **不得出现**；
- `door walk 2.6`（步长 `0.1 m`，必落 `0.000`）**必须**打出 `SURFACE-WORLD: 穿门 THROUGH`。

### 2.2 收尾复跑（2026-12-02，最终 APK，同一 pid `23200`）

按 §5 的冒烟清单从头走了一遍，作为这一轮"改完摆放数学之后没有回归"的证据：

| 步骤 | 读到的判据 | 档位 |
| --- | --- | --- |
| 启动进舱内 Stage | `CABIN-DOOR: 已摆位 … 离人=1.20m 夹进地板=false 配对代数=1` → `配对=成立`（足迹判据下正常位结果不变） | `模拟器已验证` |
| 紫幕 | `窗内内容未就绪 … 亮起（w=0.62）` → `窗内内容就绪（等了 22.02s）—— 紫幕开始淡出` → `紫幕可见=false`；**没有**超时行 | `模拟器已验证` |
| 出舱 | `CABIN-DOOR: 穿门 THROUGH 横向=0.000m/限0.595m 高度=1.600m/限0.124..2.035m` → `STAGE-OPEN[出舱 → 地表] 平台接受（style=Mixed）` | `模拟器已验证` |
| 舱外门 | `舱外门 中心=(0.00,-2.00) 地面Y=0.000 有符号=+2.000/应2.000m 横向=+0.000m 侧=FRONT 配对=成立` | `模拟器已验证` |
| R8 水面拒绝 | `door place 3.0 0` ⇒ `door place 被拒：落点是水面 —— 门没有地基` | `模拟器已验证` |
| 回舱 | `SURFACE-WORLD: 穿门 THROUGH 偏移 +0.100→-0.100m` → `STAGE-SWITCH[穿门]: 回舱` → 舱内门重建 `离人=1.20m 配对=成立` | `模拟器已验证` |

> 这次停靠点在海面（窗内地形 `海面=38/38`、`地面Y=0.000`），所以顺带把 §4 第 5 项（水面拒绝的现场取证）补上了。
> 截图存在 `.tmp-shots/portal/surface-door-on-water.png`（只做人眼存档，未据此下结论）。

**索引校验：已通过（2026-12-02，`python tools/index/build_index.py --check` 退出码 0）**
（新增 `portal/` 一级包 4 个文件、`surface/SurfaceGatePlacement.kt`，删除 5 个文件；新增行的人写探针已补）。

---

## 3. 必须知道的三个坑（新会话别重新踩）

1. **地表 Stage 是 `Mixed`，不是 `Full`**。`Full` 会把透传层关掉（KB C82），
   舱外门 `B2` 面就看不见真实房间 —— 这不是观感取舍，是 R4 的结构前提。
   代价：天穹 + 地形必须盖满视野，**盖不住的地方会透出玩家自己的房间**。
2. **紫幕不能靠时间驱动**。首版"到点淡出"在内容一直没就绪时每 ~7 s 闪一次紫块；
   现在靠 `contentToken`（`System.identityHashCode(terrainRig)`）记住"这一段内容已经超时过"。
3. **`cabinDoorGeneration` 是每个舱内 Stage 实例的计数器**，回舱后从 `1` 重来。
   它只与"这一次出舱的交接单"比较，**不要**当全局门编号用。

---

## 4. 未完成工作（按优先级）

| # | 事项 | 为什么还欠着 | 建议下一步 |
| --- | --- | --- | --- |
| 1 | **真机验证** | 模拟器头姿固定、无手柄轴 | 装真机后先跑：进门 → 出舱 → 回望 `B2` 是否对齐 → 抬头 / 低头看是否露真实房间 → 紫幕 `30.0 s` 是否富余（真机若更快也不得设回 `8.0 s`）→ 发热 |
| 2 | **R8 的产品手势**（U4） | 只拍了边界数值，交互形态未定。**接缝已经就位**：`SurfaceWorldRig.placeExteriorDoorAt(距离, 朝向)` 就是"操作意图 → 回执"的消费端（调试口令只是它的一个生产者），产品手势 = 新增一个生产者 + 组合根一行，不改领域层与边界函数 | 先定交互形态（手柄射线选点 / 站到目标点"订"门 / 平板滑杆），再按 `first-principles.mdc` §四接生产者 |
| 3 | **U6 舱内门位置** | 仍是"玩家前方 `1.2 m`（靠墙沿前向截短；`< 0.6 m` 或侧墙不够宽就拒绝）" | 改它会同时牵动 U4 与配对距离，需要先拍板 |
| 4 | ~~`PortalPlacement.defaultSpot` 的夹取半径~~ | **已完成 2026-12-02**：改成门框足迹 + 沿前向射线截短，放不下就拒绝（[BUG-0241](../bugs/BUG-0241-cabin-door-footprint-borrowed-round-radius.md)） | 若要允许小房间侧移，会与 R1「横向 = 0」冲突，需先拍板 |
| 5 | ~~R8 水面拒绝的现场取证~~ | **已完成 2026-12-02**：复测时停靠点就在海面，`door place 3.0 0` ⇒ `落点是水面 —— 门没有地基`（`模拟器已验证`） | 附带结论：**默认位不受 R8 水面判据约束**（R1 强制它在出舱点前 `2.0 m`，是回舱唯一通路）；若哪天要"海面停靠不出舱"，改的是降落闸不是门 |
| 6 | **高高度门内 `可见=0`**（§17.6） | 3000 m 时 `在画=63 可见=0`，与本轮改动无关 | 若要继续 G1，先用 `T3-DIAG` + 像素判据分清"设计如此"还是"可见性上限" |

---

## 5. 复测清单（下次编译后先跑这些）

```powershell
.\gradlew.bat :app:testDebugUnitTest          # 基线 4 663 例 / 0 失败 / 1 skipped
python tools\index\build_index.py --check      # 必须退出码 0
```

模拟器冒烟（同一 pid）：

1. 停靠态进舱内 Stage ⇒ `CABIN-DOOR: 已建成` + `配对=成立` + 紫幕先亮后淡（2026-12-02 复跑等了 `22.02 s`，必须 < `30.0 s` 兜底）；
2. `door walk 1.5` ⇒ `穿门 THROUGH …` ⇒ `STAGE-OPEN[出舱 → 地表]: 平台接受（style=Mixed…）`；
3. 出舱后 ⇒ `ExteriorPortal 窗面挂 Portal OK mode=PASSTHROUGH enable=true` + `舱外门配对代数=… 配对=成立`；
4. `door place 1.0 0`（应拒）/ `door place 5.0 -20`（应受理，陆地上）/ `door place 3.0 0`（海上应拒"落点是水面"）；
5. `door walk 2.6` ⇒ `SURFACE-WORLD: 穿门 THROUGH` ⇒ `STAGE-SWITCH[穿门]: 回舱`；
6. `board` ⇒ 舱内门重建，代数从 `1` 重来（每个舱内 Stage 实例独立计数）。

**BUG-0236 的故障注入开关（`DEBUG_FAIL_STAGE_OPEN` / `DEBUG_FAIL_STAGE_CLOSE` / `DEBUG_DROP_STAGE_SETTLED`）
不要删**：它们仍是穿行锁失败分支的复测手段。

---

## 6. 调试后门清单（保留，但不得进产品航段）

| 口令 | 用途 |
| --- | --- |
| `door walk <米>` | 假设眼位沿门法线走（模拟器物理头走不动） |
| `door move start\|end` | R9 移动锁取证 |
| `door place <米> <度>` | R8 舱外门改位 |
| `door face front\|away` | B1 背面取证（`DEBUG_PAIRED_PORTAL_DOOR_FLIP`） |
| `door edit cabin` | R7 拒绝回执取证 |

---

## 7. 可复制的接力提示词

```
继续 SpaceTraveler 的成对矩形传送门工作。上一轮已把 R1–R11 全部落地并在模拟器逐条取证
（见 docs/plans/2026-12-01-paired-portal-completion-plan.md §19 与
docs/handover/handoff-2026-12-02-paired-portal.md）。

本轮请按 handoff §4 的优先级推进，第一优先是真机验证（洞是否对齐 / 抬头低头是否露真实房间 /
紫幕 8 s 是否够 / 发热）；没有真机就先做 §4 第 4 项（PortalPlacement 夹取半径改矩形足迹）
与第 2 项（R8 产品手势的意图接口）。

约束：先读 .cursor/rules 的 first-principles / modular-decoupling / bug-knowledge-base；
改动前先查 docs/bugs/；地表 Stage 必须保持 Mixed（Full 会关透传，R4 不成立）；
紫幕只盖正面、只由就绪事件驱动；改完跑 :app:testDebugUnitTest 与
python tools/index/build_index.py --check（必须退出码 0）。
```
