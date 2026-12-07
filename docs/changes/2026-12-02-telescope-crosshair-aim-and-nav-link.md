# 修改报告：准星瞄准 + 点准星自动锁定 + 与导航的单向通知

- 日期：2026-12-02
- 触发：用户反馈（原话见 §1 表内引用）
- 影响面：需求（准星的两个状态、与导航的联动口径）· 设计（方案 §5.8.1）· 代码（`telescope/`、`tablet/`、`debug/command/`）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 新增功能面 | 准星只是一个画出来的十字 | 准星有**两个状态**（`AIMING` 黄 / `LOCKED` 绿）与**名字条**：视场半角的 10% 内有光点就显示它的名字 | 用户原话「望远镜瞄准目标后，准星旁边会显示此目标的名称（注意这里是瞄准，不是锁定）」 |
| 2 | 新增交互 | 点准星 = 什么都不发生 | 点准星 = 取**整幅画面**里离准星最近的可锁定光点 → 望远镜转过去 → 通知导航锁定 → 按回执变绿 / 保持黄 | 用户原话「点击准星，则自动对准前画面中距离准心最近的光点并变成绿色锁定此目标」 |
| 3 | 新增交互 | 无解除入口 | 已锁定时再点准星 = 通知导航清目标（`clearWarpTarget`）→ 准星回黄 | 用户原话「望远镜准心已经锁定目标时，再次点击准心则解除锁定」 |
| 4 | 契约定稿 | 无（此前望远镜锁定只是"锁了就算"） | **单向通知 + 结果反馈**：望远镜只发请求、只读导航的锁定 id；导航改锁 / 清空 → 准星回黄，**望远镜不跟过去瞄新目标** | 用户原话「望远镜的目标锁定对导航系统属于是单向通知+结果反馈」 |
| 5 | 缺陷修复 | 天体铺满视场时，准星旁没有名字、也锁不上它 | `TelescopeFrame.fullFrameSpot` 带身份（`label` / `bodyId`），准星与锁定候选都认它 | 模拟器实测：到站位置对着太阳，`准星=黄 瞄准=(无)`、`telescope crosshair` 回"没有可锁定目标" |
| 6 | 可读性 | 自动瞄准被指向锥夹紧后**静默**（回执里的 θ 已经是夹过的值） | 夹过 > `0.2°` 时回执追加 `（超出指向锥，已夹到边界 X°）` | 模拟器实测：锁到"谷神星"时 θ 钉在 `−51.74°`，看不出"没对准" |

## 2. 每条变更的展开

### 2.1 准星的两个状态：瞄准（黄）与锁定（绿）

- **原来的设计**：`TelescopePanelRig` 只画一个固定十字，没有状态，也没有名字。
- **新的设计**：
  - **瞄准**（只读）：`TelescopeCrosshair.aimedSpot(frame, radius)` 扫 `spots`，
    取**视场半角 10%**（`AIM_RADIUS_NORMALIZED = 0.10`，30° 档约 ±1.5°）内离中心最近的光点，
    名字条显示 `label`；没有 `label` 的星表恒星显示 `"5.2 等星"`。
    这一步**不看能不能锁**：星表恒星也要显示名字（用户明确要求）。
  - **锁定**（会写状态）：`TelescopeCrosshair.nearestLockableSpot(frame, maxRadius = 1.0)`
    扫**整幅画面**，只认 `bodyId` 非空的光点，取离中心最近的。
  - 两个半径不同是关键：名字跟"准星中心那一小块"走，锁定的候选可以来自画面任意位置
    （用户要的是"画面里最近的光点"），否则玩家得先把目标挪到十字上才点得动。
- **为什么把两件事分开**：合成一个函数会出现"准星对着 5 等星 → 名字有了 → 点一下却发现锁不了"，
  或者"为了锁住画面边缘的行星，名字条一直显示那颗行星"两种错法。
- **影响**：`TelescopeCrosshair`（新增）、`TelescopeAssemblyRig.update`（每帧算一次 `aimedPick`）、
  `TelescopePanelRig.setCrosshair(state, label)`、`TelescopeNamePlate`（异步光栅化 + LRU 贴图缓存）。
- **没覆盖的**：名字条的排版（0.070 × 0.012 m）对极长的虚拟天体名（`(虚拟)未知恒星-IV-J000000+000000-2X1D2`）
  只做等比缩放 / 截断，没做换行；真机上可能要缩短代号。

### 2.2 点准星：自动对准 + 通知导航

- **新的设计**（`PortholeEditorHost.telescopeReticleClick`）：
  1. 已锁定 → `session.clearWarpTarget()` + `rig.unlockCrosshair()` → 回黄；
  2. 未锁定 → `rig.lockCandidate()`（画面里最近的可锁定天体）→
     `rig.aimAtDirectionStage(目标方向经 skyRotation 转到 Stage)` 把望远镜转过去 →
     `lockTelescopeTargetWith(...)`：`addWarpTargets` 补表 → `lockTarget` → 用回执写准星颜色；
  3. 画面里没有可锁定天体 → 退回老的 `lockTelescopeTarget()`（准星锥检索，能命中星系 / 星团等上层结构），
     仍没有就回一段说明，并列出 `跳过不可锁定光点 …`（比准星更近但没有 `bodyId` 的那些）。
- **为什么先转向再锁定**：用户口径是"自动对准…并锁定"。先锁再转会在中间几帧出现
  "准星绿了、目标还在画面边缘"。转向受 `θ_max` 夹紧（`TelescopeScreenGrab.clampToCone`），
  夹不动就按 §2.5 打回执。
- **产品入口**：模拟器上点不到支架屏（KB C37），调试入口是 `telescope crosshair`；
  真机入口 = 手柄射线命中 `TelescopePanelZone.RETICLE`（24 mm 见方的命中区，是画出来的十字的两倍大）
  后扣扳机，走同一个函数。
- **影响**：`TelescopePanelGeometry.zoneOf` 新增 `RETICLE` 命中区（在 `PREVIEW` 之前判）、
  `TelescopePanelControl` 在该区不产生拖动、`DebugCommand.TelescopeCrosshairClick`。
- **没覆盖的**：连续点两次的节流（现在是"一次点击一次动作"，没有防连点窗口）。

### 2.3 与导航的联动：单向通知 + 结果反馈

- **原来的设计**：没有。锁定成功与否只看日志。
- **新的设计**：状态机 `TelescopeCrosshairLink` 只有四个成员：`state` / `lockedTargetId` /
  `lockedLabel` / `isLocked`。**它不存任何安装角度**，所以从结构上不可能驱动望远镜。

| 事件 | 谁发起 | 结果 |
| --- | --- | --- |
| 点准星（未锁定） | 望远镜 → 导航 | 导航执行锁定 ⇒ `confirmLock(id, label)` ⇒ **绿**；导航拒绝（相位不对）⇒ `rejectLock()` ⇒ **黄** |
| 点准星（已锁定） | 望远镜 → 导航 | `clearWarpTarget()` ⇒ **黄** |
| 导航改锁别的目标 | 导航（每帧只读） | `observeNavigation(id)` 返回 `NAV_SWITCHED` ⇒ 清本地锁 ⇒ **黄**；望远镜角度**不动** |
| 导航清空目标 | 导航（每帧只读） | `NAV_CLEARED` ⇒ **黄** |

- **为什么每帧只读一次**：导航是唯一写者（`SingleOwner`），望远镜只比较 id。
  这样"导航在星图上切了目标"与"玩家用 HUD 锁了别的"两条路都自动覆盖，不用再加事件。
- **影响**：`TelescopeCrosshairLink`（新增）、`TelescopeAssemblyRig.syncNavTarget` / `applyLockFeedback`、
  `PortholeEditorHost.advanceTelescopeView`（每帧 `rig.syncNavTarget(flight?.warpTarget()?.id)`）。
- **没覆盖的**：导航**拒绝**时的回执文案仍只有日志一行；准星只回黄，玩家不知道为什么没锁上
  （见 §5 第 1 条）。

### 2.4 铺满视场的天体：它不在 `spots` 里，但必须能瞄能锁

- **实测**：`arrival` 后 `telescope aim body 0` 指向主星 —— `TelescopeSkySampler` 判定
  `apparentHalfAngle ≥ halfField`，于是**只给 `fullFrame` 颜色、不再生成圆盘光点**。
  结果 `准星=黄 瞄准=(无)`，`telescope crosshair` 回 `准星下没有可锁定目标` ——
  玩家"对着太阳"却既没有名字也锁不上。
- **新的设计**：`TelescopeFrame` 增 `fullFrameSpot: TelescopeSkySpot?`（`radius = 1`、中心、带
  `label` / `bodyId`）。`TelescopeCrosshair.aimedSpot` / `nearestLockableSpot` 先看它；
  `skippedSpots` 不把它算作"被跳过"（`spotIndex = -1`）。
- **为什么不在 `spots` 里也放一份**：像面与支架屏都会把它当圆盘再画一遍（铺满时是整块色块，
  再叠一个圆盘会因加法混合变亮）；`fullFrame` 那条路径本来就是"只画整盘"。
- **影响**：`TelescopeSkySampler`、`TelescopeCrosshair`、`TelescopeSkySamplerTest`（+1 例）。
- **没覆盖的**：`signature` 没有混入 `fullFrameSpot.bodyId` —— 两颗颜色完全相同的天体互换时
  不会触发网格重建（只有名字条会变，名字条是另一条路径，不受影响）。

### 2.5 自动瞄准被夹紧时要说出来

- **原来**：`aimAtDirectionStage` 回执里的 θ 已经是夹过的值，与请求的方向不可区分。
- **实测**：`planet 4` 后 `telescope aim body 0` 请求的方向超出指向锥，θ 钉在 `−51.74°`，
  回执看起来"成功了"。随后点准星锁到 `谷神星`，θ 仍然是 `−51.74°` —— 玩家会以为瞄准坏了。
- **新的设计**：用 `local` 与 `clipped` 的夹角判定，`> 0.2°`（约等于 30° 档下十字自身的半宽）
  就追加 `（超出指向锥，已夹到边界 X°）`。不改变锁定结果：`0.94°` 的偏差仍在准星命中区
  （约 ±1.9°/30° 档）以内，目标看起来仍然压在十字上。
- **影响**：`TelescopeAssemblyRig.aimAtDirectionStage` + 私有 `angleBetweenDegrees`。
- **没覆盖的**：没有"夹紧量 > 准星命中区就不锁"的拦截 —— 那种情况目前只会发生在
  请求方向本身就超出视场（候选来自 `spots`，半径 ≤ 1，理论上不该出现），先不写死规则。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/plans/2026-11-30-telescope-development-plan.md` §5.8.1（新增） | 点准星的两态行为、瞄准 vs 锁定两个半径、铺满天体的身份、单向联动的四条判定、夹紧提示 |
| 同上 §5.10.1 | 支架屏层深表补"准星（默认黄 / 锁定绿）"与"名字条"两层 |
| `docs/changes/2026-12-02-telescope-lock-and-crosshair.md` | 那份只写"锁定链路能走通"；本次补的是**交互与联动契约**，两份互相引用，不合并 |
| `docs/changes/README.md` | 加一行索引 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM `TelescopeCrosshairTest`（13 例，本次新增 2 例） | 铺满视场的天体能瞄准 / 能锁定、无 `bodyId` 时只显示名字不锁 | 已通过 |
| JVM `TelescopeCrosshairLinkTest`（14 例） | `AIMING → LOCKED → 导航改锁 / 清空 → AIMING` 四条分支 | 已通过 |
| JVM `TelescopeSkySamplerTest`（+1 例） | 铺满时 `fullFrameSpot` 带 `label` / `bodyId`、`distanceFromCenter = 0` | 已通过 |
| JVM `TelescopePanelGeometryTest` | 面板中心命中 `RETICLE`（原来期望 `PREVIEW`） | 已通过 |
| JVM 全量 `:app:testDebugUnitTest` | 4869 例 / 0 失败 / 1 跳过 | 已通过 |
| 模拟器：到站对着主星 | `瞄准=(虚拟)未知恒星-IV-…（天体） 偏离准星 0.0%`；点准星 → `已锁定 …（准星绿）`，`nav status` 的 `目标光点` 同步变成同一颗 `@1档` | 模拟器已验证 |
| 模拟器：再点一次准星 | `已解除锁定 · 准星黄`，`nav status` 的 `目标光点` 整行消失 | 模拟器已验证 |
| 模拟器：导航被外部改锁（`starmap lock debug-star-ahead-1`） | 望远镜 `准星=黄 锁定=无`，θ 保持 `−51.74°` 不变（**没有跟过去瞄新目标**） | 模拟器已验证 |
| 模拟器：`planet 4` 后点准星 | `已锁定 谷神星（准星绿）· 补表 1 条 · 跳过不可锁定光点 <75 个星表恒星> · 瞄准 …（超出指向锥，已夹到边界 0.94°）` | 模拟器已验证 |
| 模拟器：名字随瞄准变化 | `瞄准=5.2等星（恒星）` / `瞄准=谷神星（天体）` 随画面变化 | 模拟器已验证 |
| 人眼观感（准星大小、绿 / 黄的区分度、名字条可读性） | 数值证据齐，截图无法目视判读 | 未验证 |
| 真机（手柄射线点准星、扳机） | 本轮未上真机 | 未验证 |

## 5. 未决问题

1. **导航拒绝时玩家看不到原因**：准星只回黄。要不要在名字条位置显示一行短提示
   （"相位不允许 / 目标太远"）取决于 HUD 文案口径，暂不实现。
2. **点准星的防连点**：连续两次点击会"锁定 → 解除"，没有最小间隔。手柄扳机抖动可能触发；
   真机验证后再决定是否加 200 ms 的窗口。
3. **锁定目标与名字条的一致性**：锁定后名字条显示**锁定目标**的名字，而 `aimedPick` 可能已经指到
   别处（画面里另一个光点进了准星）。当前取锁定目标（`displayLabel` 优先 `lockedLabel`），
   因为"绿十字旁边写别的名字"更容易误读；如果玩家更想看"此刻正对着谁"，要改成两级显示。
4. **准星命中区（24 mm）是画出来的十字（12 mm）的两倍**：手持抖动时更好点，但可能出现
   "点在十字外面一点也算点准星"。真机手感验证后再定。
