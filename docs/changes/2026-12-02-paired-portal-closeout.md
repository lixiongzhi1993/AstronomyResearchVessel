# 修改报告：成对矩形传送门收尾（R1 配对 / R10 紫幕 / R7 回执 / R8 边界 / 产品门控）

- 日期：2026-12-02
- 触发：用户指令「由你自行制定开发计划，全量实施……直到传送门功能迭代开发完成」；
  施工图 [`plans/2026-12-01-paired-portal-completion-plan.md`](../plans/2026-12-01-paired-portal-completion-plan.md) §7–§10（S4/S2/S5/S6/S7/S8）
- 影响面：需求（R1 / R7 / R8 / R10 从"设计"变成"实现并上机"）· 设计（`design/egress.md` §3 圆形盘作废）· 代码（`portal/`、`surface/`、`tablet/`、`content/`、`egress/`）

> **已被后续修正覆盖的两处**（本报告的 `8.0 s` 与"就绪事件 = `isReady`"记的是当时施工结果，
> 以 [`2026-12-02-portal-curtain-and-traversal-reliability.md`](2026-12-02-portal-curtain-and-traversal-reliability.md) 为现行口径）：
> 紫幕超时 `8.0 s → 30.0 s`；就绪判据 `TerrainSurfaceRig.isReady → apertureContentReady`。

---

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 新能力（R1） | 两扇门的位姿各算一套，**没有可断言的配对关系**；「同一帧出现」这种口径在两个互斥 Stage 下不可判定 | `portal/PairedPortalPairing.kt`：`DoorAnchorPairing` + `PairedPortalPairing.cabin/exterior`，判据 = 有符号距离 = 应有值、横向 = 0、落点在 `FRONT` 侧；容差 `1e-5 m` | plan §7；U3 改写 |
| 2 | 新能力（R1） | 舱内门重建后，地表侧无从判断"这是不是同一扇门的配对" | `SurfaceHandover.portalGeneration`（舱内每次重摆 / 重建 `+1`），两侧日志都打 `配对代数=` | plan §7.2 第 4 条 |
| 3 | 新增（R10） | 门建出来时窗内世界可能是空的 → 纯黑洞 | `portal/PortalLoadingCurtain.kt` + `PortalDoorRig` 的 `curtain` 子件：紫色（`0.62/0.40/1.00`）不透明光幕，`8.0 s` 超时、`0.8 s` 淡出 | plan §5；`modular-decoupling` §三（外部等待必须有超时） |
| 4 | 缺陷修复（R10） | 首次实现里超时淡出后**每 ~7 s 又重新点亮**（地形一直没接管时来回闪紫块） | `setContentReady(ready, nowNanos, contentToken)`：内容身份（`System.identityHashCode(terrainRig)`）不变就**不再重亮** | 2026-12-02 上机实测到振荡 |
| 5 | 新能力（R7） | 地表 Stage 收到 `door edit cabin` 时"什么都没发生" | 明确拒绝回执：`door edit cabin 被拒：舱内门不在本 Stage（… R7 不可编辑）；地表侧只能编辑舱外门 …` | plan §8.1 |
| 6 | 新能力（R8） | 舱外门位置写死 | `surface/SurfaceGatePlacement.kt`（纯函数四条边界）+ `door place <距离> <朝向度>` | plan §9.1 / U4 默认值 |
| 7 | 产品化（S8） | `DEBUG_PAIRED_PORTAL_DOOR` / `DEBUG_SURFACE_STAGE_MIXED` 两个编译期开关；关掉则**产品里根本没有门** | `portal/PairedPortalAvailability.kt`：舱内门 = `舱内 Stage && 已停靠`；舱外门 = `地表 Stage && 已停靠`。两个开关删除 | plan §10 |
| 8 | 删除（S8） | 圆形平放传送门（`egress/adapter/EgressPortalRig.kt`、`egress/PortalLook.kt`、`egress/PortalLooksTest.kt`）仍在树里，与矩形门并存 | 三个文件删除；`PortholeEditorHost` 里 `egressPortalRig` / `ensureEgressPortal` / `placeEgressPortal` / `standingInPortal` 等调用点一并清掉 | plan §10；`design/egress.md` §3 已被 §4 取代 |

---

## 2. 展开

### 2.1 R1：把「配对」写成关系，不是写成同一个对象

两扇门**不可能**共享一个坐标系：舱内门在房间 Stage（玩家脚下 + 玩家朝向），舱外门在地表 Stage
（出舱点 + 船头朝向，中间还隔着一次世界平移），而房间与出舱口之间**没有标定过的几何映射**。

所以 R1 的可执行形态是**关系**：每扇门都精确地立在"它的落点"正前方 `d` 米、正面朝落点。
两半各自在自己的坐标系成立，合起来就保证"穿过这扇，正对着那扇"。

| 量 | 判据 | 容差 | 依据 |
| --- | --- | --- | --- |
| 有符号距离（沿门正面法线） | `= expectedDistanceM` | `1e-5 m` | `Float` 偏航在 `6.28 rad` 的 ulp ≈ `4.8e-7 rad`，乘 `2.0 m` 门距 ≈ `1e-6 m`，留 10 倍余量 |
| 横向偏差 | `= 0` | `1e-5 m` | 同上 |
| 落点在哪一侧 | `FRONT` | — | `A1` / `B2` 才是"能穿过去"的那侧 |

**`expectedDistanceM` 不许用常量当默认值**：舱内门的落点会被地板边界夹取
（`PortalPlacement.defaultSpot`），靠墙时实际距离就小于 `1.2 m`；用常量会把"正常夹取"误报成"配对不成立"。
锁的是"门的实际距离 = 这次摆放意图的距离"。

`generation` 的口径：**舱内门每次重摆 / 重建 `+1`，地表侧读同一个值**。
它解决的是"锚点没变但门换了"这一类漏判（光扫锚点 token 不够）。

> 已知边界：`cabinDoorGeneration` 是**每个舱内 Stage 实例**的计数器，回舱后从 `1` 重新开始。
> 这不是缺陷（地表门只与自己这次交接单的代数比较，跨 Stage 实例不存在比较对象），
> 但**不要**把它当成"全局唯一门编号"来用。

### 2.2 R10：紫色光幕的三种形态与"为什么不能时间驱动"

| 形态 | 触发 | 表现 |
| --- | --- | --- |
| 亮起 | 门可见 × 正面 × 未在移动 × 内容未就绪 | 不透明紫板 `w=0.62`，`±0.16` 呼吸 |
| 淡出 | 内容就绪 **或** 等待超过 `8.0 s` | `0.8 s` 线性淡出 |
| 不再重亮 | 同一份内容已经超时淡出过一次 | 恒 `w=0`，直到内容身份变化或真的就绪过 |

**就绪判据是事件，不是时间**：舱内门喂 `TerrainSurfaceRig.isReady`。超时只是兜底
（`modular-decoupling.mdc` §三：一切外部等待都要有超时与降级）。

第一版把"超时"实现成"到点就淡出"，但下一帧 `ready` 仍是 `false` ⇒ 又回到加载态 ⇒
**每 ~7 s 闪一次紫块**（上机实测）。修法是给"这一段内容"一个身份：`contentToken`
（`System.identityHashCode(terrainRig)`）。身份不变就不再重亮。

三条硬约束：

1. **只盖正面**：背面按 R4 是"透过去看自己这侧的世界"，窗面本来就不画，摆紫板等于盖掉 R4。
2. **移动锁期间不画**（R9）：不能同时出现"磨砂 + 紫光"。
3. **换内容要重新提示**：`contentToken` 变了 ⇒ 清掉 `curtainTimedOut` 并重新开始计时。

### 2.3 R7：舱内门在地表 Stage 不存在，且必须有拒绝回执

架构上已经成立（两个互斥 Stage，`EgressScenePolicy` 对 `SURFACE` 返回 `cabinRoom=false`），
缺的是"被请求时明确说不"。回执照抄 `EgressPhase` 的拒绝文案风格，并**指路**到正确的口令。

### 2.4 R8：四条边界先做成纯函数，再做手势

| 边界 | 值 | 拒绝原因（日志 / 回执原样打印） |
| --- | --- | --- |
| 到出舱点距离 | `1.2 – 8.0 m` | `距离 X.XXm 超出 1.2–8.0 m` |
| 相对船头朝向 | `±60°` | `朝向 +XX.X° 超出 ±60°（门必须留在飞船前方）` |
| 地形采样缺失 | 五个采样点任一为 `null` | `请求点周围没有地形数据（可能还在流式加载）` |
| 液态水面 | 任一点 `isWater` | `落点是水面 —— 门没有地基` |
| 足迹高差 | `≤ 0.15 m` | `足迹高差 0.XXXm 超过 0.15m（太陡）` |

- **判定顺序固定**（距离 → 朝向 → 地形 → 水面 → 坡降），因为"多个边界同时不满足时报哪一条"是用户可见行为，
  测试里锁住。
- **坡降用四角高差不用坡度**：坡度要先定基线，门框（`1.700 × 0.300 m`）本身就是最好的基线，
  量"门槛能不能贴地"没有换算误差。五点 = 中心 + 四角。
- **手性只定一次**：`+` 角 = 左舷 = 加大飞船偏航的同一方向（`rotate` 与 `noseDirection` 逐位一致）。
  本项目在符号上已经吃过 BUG-0138，不再另立一套左右号。
- 产品手势（手柄 / 射线）**仍未做**：U4 只拍了边界数值，交互形态未定（原则 3 允许后补）。

### 2.5 S8：把"开关"换成"门控"，并删掉旧形态

| 项 | 处置 |
| --- | --- |
| `DEBUG_PAIRED_PORTAL_DOOR` | 删除。舱内门的存在条件改为**产品语义**：`inCabinStage && docked`（`PairedPortalAvailability.cabinDoor`） |
| 舱外门建件 | 从"开关控制"改为**出舱后恒建**（`SurfaceWorldRig.loadShip`）；它的可见性仍由 `R7/R9/呈现侧` 决定 |
| `DEBUG_SURFACE_STAGE_MIXED` | 删除。地表 Stage 恒 `Mixed`（见 [`2026-12-02-surface-stage-mixed-product-style.md`](2026-12-02-surface-stage-mixed-product-style.md)） |
| `DEBUG_PAIRED_PORTAL_DOOR_FLIP` / `door face away` | **保留**：它是 B1 背面的取证后门，不是产品开关 |
| 圆形盘三件 | 删除。矩形门是唯一形态（`assets/portal/portal_frame_slim_v1.glb`） |

保留 `door walk` / `door move` / `door place` / `door face away` / `door edit cabin` 的纪律：
**调试后门，不得进产品航段**（`first-principles.mdc` §四）。

---

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/egress.md` §3 | 圆形平放门标为**已作废**（代码已删），保留数值作历史 |
| `docs/design/egress.md` §4 | 地表 Stage 形态 `Full` → `Mixed`（另一份报告） |
| `docs/plans/2026-12-01-paired-portal-completion-plan.md` | §14 验收总表逐行打勾；新增 §19 记录 S4–S8 的落地与实测 |
| `docs/requirements/index.md` | 成对门一行由"部分实现"改为"R1–R11 已实现并上机（真机待验）"；删除圆形盘指针 |
| `docs/bugs/BUG-0234` / `BUG-0235` / `BUG-0236` | 前置条件里的 `DEBUG_PAIRED_PORTAL_DOOR=true` 改为"成对门已是产品" |
| `docs/index/*` | 脚本重生成（新增 `portal/` 一级包、删除 `egress/adapter/EgressPortalRig.kt` 等） |

---

## 4. 验证

| 判据 | 手段 | 结论 | 档位 |
| --- | --- | --- | --- |
| R1 配对（JVM） | `PairedPortalPairingTest`（含随机位姿组） | 通过 | JVM 已验证 |
| R1 配对（上机，舱内） | `CABIN-DOOR: 配对 舱内门 落点=(0.00,0.00) 有符号=+1.200/应1.200m 横向=-0.000m 侧=FRONT 配对=成立` | 成立 | 模拟器已验证 |
| R1 配对（上机，地表） | `SURFACE-WORLD: 舱外门配对代数=1 舱外门 落点=(0.00,0.00) 有符号=+2.000/应2.000m 横向=+0.000m 侧=FRONT 配对=成立` | 成立，代数与舱内侧一致 | 模拟器已验证 |
| R10 就绪淡出 | `紫幕可见=true（w=0.62）` → 5.68 s → `w=0.00` | 像素：紫占 66.4 % → 5.2 % | 模拟器已验证 |
| R10 超时降级 | `紫幕可见=true（w=0.62）` → `W 窗内内容等待超过 8.0s —— 紫幕超时淡出` → `w=0.00`，且**不再重亮** | 只打一条告警 | 模拟器已验证 |
| R7 回执 | 地表 Stage 发 `door edit cabin` | 收到明确拒绝并指路 `door place` | 模拟器已验证 |
| R8 四条边界 | `door place 1.0 0` / `door place 9.0 0` / `door place 2.0 90` / `door place 2.0 0`（陡坡） / `door place 5.0 -20` | 四条各有拒绝回执并带原因；合法点受理并真的挪门 | 模拟器已验证 |
| S8 产品门控 | 停靠态进舱内 Stage ⇒ 门出现；`PairedPortalAvailabilityTest` 7 例 | 通过 | JVM + 模拟器 |
| 全量回归 | `:app:testDebugUnitTest` | 4 656 例 / 0 失败 / 1 skipped | JVM 已验证 |
| 全链路 | `door walk` → 出舱（`style=Mixed`）→ 舱外门建件 → `door place` → `board` 回舱重建 | 同一 pid 连续 3 次切换不崩（BUG-0237 守卫拦 2 次） | 模拟器已验证 |
| 真机 | — | 洞是否对齐、视差、护界、发热 | **未验证** |

---

## 5. 未决问题

1. **真机全部未跑**：`Mixed` 下抬头 / 低头是否露房间、`B2` 面房间是否对齐、`8.0 s` 紫幕超时在真机冷启是否够。
2. **U4 产品手势**：`door place` 只有调试口令；手柄 / 射线选点未做（原则 3 允许后补，但现在"可编辑"只有后门）。
3. **U6 舱内门位置**：仍是"玩家前方 `1.2 m`（靠墙则夹取）"，未改成"贴墙 / 指定墙位"。
4. **`generation` 跨 Stage 实例不连续**：见 §2.1 的已知边界，若将来要"全局门编号"必须换实现，不能只是改注释。
