# 修改报告：舱内手势 / 放置碰撞 / 出舱改回地面圆盖与 HUD 确认弹窗

- 日期：2026-12-06
- 触发：用户反馈（口述三条交互升级 + 两条舱内放置需求 + 出舱方案调整）
- 影响面：需求 · 设计 · 代码（`avatar/gesture`、`placement`、`egress`、`locomotion`、`content`、`tablet`、`debug/command`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求新增 | 没有手势抓握；物体只能按 HUD / 座舱按钮操作 | **握拳 = 抓握**，只作用在物体自己的「抓手部位」（`grabArea`）；非抓手部位仍是交互区 | 用户 2026-12-06 第 1 条 |
| 2 | 需求新增 | 没有手枪指向移动 | **手枪瞄准（图 1）= 只预览落点，不移动**；**拇指并拢（图 2）= 确认**，形象走到锁存落点后世界反向平移，玩家视角回到形象头部 | 用户 2026-12-06 第 2 条 + 两张附图 |
| 3 | 需求新增 | 手柄扳机 / 握持是唯一输入 | **组合手势方案**：捏合 = 屏 / HUD 点击，射线 = 指向，握拳 = 抓取，手枪 + 拇指并拢 = 指向移动；手柄与手势共用同一套意图契约 | 用户 2026-12-06 第 3 条 |
| 4 | 需求新增 | 舱内物体没有放置类别 | 三类：`VOID_ALLOWED`（驾驶三件套 / 平板 / 舷窗）、`WALL_ONLY`（望远镜）、`WALL_OR_FLOOR`（沉浸式星图） | 用户 2026-12-06「新增功能需求 2」 |
| 5 | 缺陷根因 | 驾驶三件套默认摆位互相重叠 | 横向位置从 **0.46 m → 0.60 m**（仪表台转 −90° 后世界半宽 0.36 + 推杆半宽 0.164 + 0.06 间隙 = 0.584，取 0.60） | 用户 2026-12-06「三件套默认重叠」 |
| 6 | 需求新增 | 真实舷窗可互相叠放 | 真实舷窗之间做 **OBB 体积互斥**；望远镜安装位在墙面上搜索 **不含已有舷窗** 的空段 | 用户 2026-12-06「真实舷窗之间有体积碰撞」 |
| 7 | 需求回退 | 2026-12-02 起是**成对矩形立式传送门**（舱内门 + 舱外门） | 退回 **舱内地面圆形出舱盖**（外径 1.20 m / 内盘 0.95 m）；站上去（≤ 0.45 m）出现视野中央 HUD 弹窗「是否出舱登陆？」，确认才切地表；走出 0.60 m 自动消失 | 用户 2026-12-06「出舱方案调整」 |
| 8 | 需求新增 | 回舱靠穿过舱外矩形门 / `board` 调试指令 | **走进飞船尾部光束区（≤ 0.60 m）** 出现弹窗「是否返回驾驶舱？」，确认才黑屏加载回舱；离开 0.75 m 自动消失 | 用户 2026-12-06「同理回舱」 |
| 9 | 实现修正 | 舱外直立门仍会自动「穿门」回舱 | `SurfaceWorldRig` **不再创建舱外直立门**，`tickExteriorDoor` 判空后整条自动穿门路径停用；回舱只走光束弹窗 | 本轮模拟器实测：手枪移动到门口被旧门自动送回舱内 |
| 10 | 调试新增 | 模拟器头位挪不动，走不到圆盖上 | 新增 `walk <米>`：只挪舱内观察位，圆盖距离 / 弹窗 / 射线仍走产品判定；`walk 0` 复位 | 本轮模拟器验证需要 |
| 11 | 缺陷根因 | 刚出舱落到地表时，回舱弹窗「是否返回驾驶舱？」在第一帧就弹出 | 加**武装门控**：必须先走出光束退出半径（> 0.75 m）一次，再走进来才算"进入"；刚落地不武装 | 用户原话是"**进入**飞船尾部光束区域"，落地即在光束内不算进入 |
| 12 | 缺陷根因 | 圆盖默认位随调试 `walk` 一起前移，冷启时被放到玩家前 2.4 m，怎么走都站不上盖 | 摆位改用**不含调试位移**的基准眼位 `baseViewerPose()`；距离 / 弹窗判定仍用带位移的观察位 | 本轮模拟器实测：`walk 1.2` 之前圆盖已在 −2.40 m |
| 13 | 实现补齐 | `PINCH` 能被识别，但没接到任何点击通道（"捏合 = 点击"只写在方案里） | 舱内 / 地表都取捏合**上升沿**注入 `injectClick()`；舱内推到**下一帧帧首**（`pendingHandClick` + `flushHandClick()`），否则被同一帧的 `updateHud` 吃掉 | 本轮模拟器实测：就地注入时只有「捏合→注入」，没有「CONFIRM kind=EGRESS」 |
| 14 | 需求收窄 | `PORTAL` 是 hud-4 里的可召唤物品（舱内 5 项 / 地表 3 项） | `PORTAL` 从清单**删除**（舱内 4 项 / 地表 2 项），`HudInventoryDeployGate` 删除，舱门创建退到 `DEBUG_CABIN_DOOR = false` | 圆盖是固定装置，不可召唤 / 收起 / 摆放（§2.5 的直接后果） |

## 2. 每条变更的展开

### 2.1 握拳抓握与「抓手部位」

- **原来的设计**：舱内物体通过 HUD-4 放出 / 座舱按钮 / 平板操作，没有"抓住物体搬动"的入口。
- **新的设计**：
  - `HandGesture.FIST` 走分类器阈值（四指收拢 + 拇指折到食指侧），经 `HandGestureTracker` 稳定 3 帧进入、2 帧退出。
  - 抓握只命中物体声明的 `grabArea`；射线落在非抓手部位时仍按普通交互（点击 HUD / 屏 / 按钮）处理。
  - 抓握进入是**瞬时**的，不再要求 3 s 长按。
- **为什么改**：用户原话"抓握动作使用握拳……其他部位则是交互部位"。
- **影响**：`avatar/gesture/*`（分类器、跟踪器、合成器）；`cockpit` / `hud` 的命中判定需要区分 `grabArea` 与交互区。
- **没覆盖的**：真机手部追踪的手势阈值标定；每根手指的抓握力度（本轮只判姿态，不判力度）。

### 2.2 手枪瞄准与拇指并拢确认

- **原来的设计**：没有。移动只有「摇杆走（Holoport）」与「身体走」。
- **新的设计**：
  - `GunGesture` 两个手势：`GUN_AIM`（食指伸直、中/无名/小指收拢、拇指竖起）与 `GUN_CONFIRM`（拇指压到食指侧面）。
  - `GunPointController` 状态机：`IDLE → AIMING → CONFIRMED → SETTLING → COOLDOWN`。
  - `AIMING` **只画落点弧 / 落点圈**，`magnitude = 0`，形象不动；`GUN_CONFIRM` 把上一帧落点**锁存**，形象按同一套 `Holoport` 限速走过去；到点后 `applyWorldShift` 反向平移世界，玩家回到形象头部位置。
  - 冷却：确认完成后必须松手 3 帧才能再次瞄准，防止一次抬手触发两次。
- **为什么改**：用户原话"食指指向即虚拟形象移动位置，拇指按下并拢表示移动确认"。
- **影响**：`locomotion/GunAim.kt`（纯函数）、`locomotion/GunPointController.kt`（状态机）、`content/SurfaceWorldRig.kt`（接线）、`avatar/adapter/HandPoseSource.kt`（调试注入）。
- **没覆盖的**：真机手部追踪的指向抖动与"拇指并拢"误判率；第三人称相机在行走段的具体构图。

### 2.3 系统默认交互与组合手势

- **原来的设计**：手柄扳机 / 握持 / 摇杆是主输入；手势只在舷窗编辑器里有"拖动 / 整体移动"的抽象。
- **新的设计**（组合方案，输入只产出**意图**，由 sink 消费）：

  | 意图 | 手柄 | 手势 | 用在哪 |
  | --- | --- | --- | --- |
  | 指向 | 手柄射线 | 手枪食指 / 手掌射线 | HUD / 屏 / 物体 |
  | 点击 | 扳机 | 拇指 + 食指捏合 | 屏 / HUD 按钮 / 弹窗确认 |
  | 抓取 | 握持键 | 握拳 | 物体抓手部位 |
  | 指向移动 | 摇杆 | 手枪瞄准 + 拇指并拢 | 地表形象 |
  | 系统返回 | B / Y | 张开手掌（预留） | 面板收起（预留） |

- **为什么改**：用户原话"结合系统手势与自定义手势，设计组合手势交互方案并实施"。
- **影响**：`hud` / `tablet` / `cockpit` 的点击入口统一到"意图"；新增手势不新增 UI。
  捏合**实际接线**与帧序问题见 §2.9。
- **没覆盖的**：`OPEN_PALM` 返回只占位，没有接产品路径。

### 2.4 舱内放置类别与体积碰撞

- **原来的设计**：只有舷窗编辑器的承载面准入；没有统一的物体放置类别，也没有物体之间的体积碰撞。
- **新的设计**：
  - `CabinPlacementRule`：`VOID_ALLOWED` / `WALL_ONLY` / `WALL_OR_FLOOR`，清单在 `CabinPlacementCatalog`（唯一数据源）。
  - `CabinCollision.overlaps`：水平 OBB + 分离轴定理（SAT），支持额外 `gap`；沉浸式星图 `hasVolume=false`**不参与物体互撞**，但仍被墙 / 地板边界夹取。
  - 驾驶三件套默认位置：`DEFAULT_CONTROL_X_M = 0.60f`，仪表台 `z = -0.98`、两杆 `z = -0.84`。
  - 真实舷窗：`PortholeCollision` 做 OBB 互斥；望远镜 `chooseWallAnchorX` 在墙面搜索不与已有舷窗重叠的区段。
- **为什么改**：用户原话"房间舱室内的物体重叠碰撞检测，避免出现模型重叠……三件套默认重叠……望远镜舷窗与其他舷窗叠放"。
- **影响**：`placement/CabinPlacement.kt`、`cockpit/CockpitLayout.kt`、`telescope/TelescopeInstallPlacement.kt`、`window` 的舷窗互斥。
- **没覆盖的**：物体斜放 / 叠放（一件放在另一件上面）的三维判定；星图与墙的体积碰撞是**边界夹取**，不是完整网格碰撞。

### 2.5 出舱：地面圆盖 + 视野中央弹窗

- **原来的设计**：`docs/design/egress.md` §3/§4 的成对矩形立式门；舱内门跨过平面即出舱，舱外门跨过平面即回舱。
- **新的设计**：
  - 舱内：`EgressHatchRig` 在玩家正前方 1.2 m 的地板上放**圆盖**（外径 1.20 m、内盘 0.95 m）。
  - 触发：眼睛水平投影到盖心 ≤ **0.45 m** 显示弹窗；> **0.60 m** 隐藏（迟滞，防止边界抖动）。
  - 弹窗：跟随头部的 HUD 四边形，0.90 m 距离、0.56 × 0.28 m；标题「是否出舱登陆？」，左取消 / 右确认。
  - 点击确认 → 黑屏加载遮罩 → 切 `SurfaceStage`；点击取消 → 本次站上去不再询问，走出 0.60 m 后重置。
  - 回舱：地表飞船尾部光束区 ≤ **0.60 m** 显示「是否返回驾驶舱？」，> **0.75 m** 隐藏；确认 → 黑屏 → 回舱内 Stage。
- **为什么改**：用户原话"去掉直立矩形传送门，退化到地面放置的圆形出舱传送盖旧方案……跟随玩家移动的 hud 系统，在视野中间出现 hud 弹窗"。
- **影响**：`egress/EgressPrompt.kt`、`egress/adapter/EgressPromptRig.kt`、`egress/adapter/EgressHatchRig.kt`、`tablet/PortholeEditorHost.kt`、`content/SurfaceStage.kt`、`content/SurfaceWorldRig.kt`。
- **没覆盖的**：弹窗的最终美术观感（字号 / 圆角 / 配色）；真机头动手持弹窗的舒适度。

### 2.6 停用舱外直立门的自动穿门

- **原来的设计**：`SurfaceWorldRig` 从 `ExteriorPortal` 资产建出门，`tickExteriorDoor` 在眼位跨过门平面时调用 `onDoorTraversal` 回舱。
- **新的设计**：`loadShip` 不再创建 `exteriorDoor`（`exteriorDoor = null`），`tickExteriorDoor` 首行判空返回；回舱只由尾部光束弹窗触发。
- **为什么改**：本轮模拟器实测：手枪指向移动把形象走到门口，触发 `穿门 THROUGH` 自动回舱，绕过了"是否返回驾驶舱？"的确认。用户的需求是**确认后才回舱**。
- **影响**：`content/SurfaceWorldRig.kt`；`door` 调试指令对地表门不再有效（舱内门此前已停用）。
- **没覆盖的**：旧 `PairedPortal*` 类型与测试仍在仓库里（未删除），属于后续清理。

### 2.7 调试 `walk <米>`

- **原来的设计**：模拟器没有"走到圆盖上"的入口（头位静态）。
- **新的设计**：`DebugCommand.CabinWalk` 只改 `PortholeEditorHost.currentViewerPose()` 的眼位（沿视线水平前移），`walk 0` 复位。圆盖距离、弹窗、射线全部走产品判定。
- **为什么改**：需要在本轮模拟器上真正验「站上盖 → 弹窗 → 点击确认 → 切地表」。
- **影响**：`debug/command/DebugCommand.kt`、`DebugCommandParser.kt`、`tablet/PortholeEditorHost.kt`、`HostBudgetRules.kt`。
- **没覆盖的**：真机不需要这条（真机可以用身体走）；它只是模拟器取证通道。

### 2.8 回舱弹窗的武装门控与圆盖摆位修正

- **原来的设计**：回舱触发中心 = 接引光柱落点，进入 0.60 m 显示；出舱落点**就在光柱上**。
- **新的设计**：
  - `boardPromptArmed` 初始 `false`，只有在距离 > `BOARD_EXIT_RADIUS_M`（0.75 m）时才置真；
    置真后才允许弹窗显示。切到地表时重置，回舱时释放。
  - 圆盖摆位与弹窗判定分用两个眼位：`baseViewerPose()`（真实头姿）负责**摆位**，
    `currentViewerPose()`（叠加调试 `walk`）负责**距离 / 弹窗 / 射线**。
- **为什么改**：
  - 落点就在光束上，没有门控时第一帧就会问"是否返回驾驶舱？"，玩家还没站稳；
  - 调试 `walk` 是"让观察位站到盖上去"，若参与摆位，会把圆盖一起推远——
    实测冷启时盖心被放到玩家前 2.4 m，任何 `walk` 都落不到 0.45 m 判据内。
- **影响**：`content/SurfaceStage.kt`（`boardPromptArmed`）、`tablet/PortholeEditorHost.kt`
  （`baseViewerPose()`）、`HostBudgetRules.kt`（函数预算 518 → 519，理由写进预算表）。
- **没覆盖的**：一次世界平移（最大 8 m）可能整段跨过 0.60 m 触发带而**不**弹窗（单帧位移，
  逐帧判定只看当前帧距离）。真机用连续摇杆走时几乎不会跨过；是否需要"扫掠判定"留给下一轮决定。

### 2.9 捏合 = 系统默认点击：接线与**帧序**

- **原来的设计**：点击只有手柄扳机（`ControllerRaySource.injectClick`）与调试 `hud click`。
  手势能识别出 `PINCH`，但没有接到任何点击通道上 —— 也就是 §2.3 表里"捏合 = 点击"只写在纸上。
- **新的设计**：
  - 舱内：`PortholeEditorHost.sampleCabinHand()` 取 `HandGesture.PINCH` 的**上升沿**
    （`cabinPinchHeld` 记上一帧；按住不放只算一次），置 `pendingHandClick = true`；
    `advanceFlight()` **第一行**调 `flushHandClick()`，那里才 `hudControllerRay.injectClick()`。
  - 地表：`SurfaceWorldRig.sampleHandGesture()` 同样取上升沿，`onPinchTap` 回调由
    `SurfaceStage` 接到 `controllerRay.injectClick()`（地表帧序没有 HUD 抢占问题）。
- **为什么必须推到帧首**：舱内一帧的顺序是
  `出舱弹窗（advanceCabinEgress）→ 座舱（采样手部）→ 四面板 HUD（updateHud）`。
  采样手部发生在**弹窗之后**，若就地注入，这一下点击会留给同一帧后跑的 `updateHud`
  当成面板点击吃掉 —— 模拟器实测现象是日志里只有「捏合 → 注入一次点击」，
  没有「命中测试 → CONFIRM kind=EGRESS」。推到下一帧帧首注入，弹窗先认领。
- **为什么取上升沿**：捏合是一个**持续姿态**，按住不放会每帧都是 `PINCH`；
  不取沿就会出现"按住时连续点"（HUD-4 行反复翻转）。
- **影响**：`tablet/PortholeEditorHost.kt`（`cabinPinchHeld` / `pendingHandClick` / `flushHandClick()`）、
  `content/SurfaceWorldRig.kt`（`rightPinchHeld` / `onPinchTap`）、`content/SurfaceStage.kt`（接线）、
  `HostBudgetRules.kt`（`mutableFields` 367 → **369**，两个都是帧内时序状态，搬不进领域层）。
- **没覆盖的**：真机捏合的误触发率（拇指与食指靠近到什么距离算捏合，阈值仍用模拟器合成关节标定）；
  长按捏合拖拽（本轮只有"点一下"）。

### 2.10 传送门从 hud-4 物品清单删除

- **原来的设计**（2026-12-05）：`HudInventoryItem.PORTAL` 是舱内 / 地表都有的可召唤物品，
  放出前要过 `HudInventoryDeployGate.refuseReason`（停机坪 / 舷窗世界就绪两道闸）。
- **新的设计**：
  - `HudInventoryItem.PORTAL` 删除；舱内清单 = 平板 / 星图 / 驾驶组件 / 望远镜（4 项），
    地表清单 = 平板 / 行星飞行器（2 项）。
  - `HudInventoryDeployGate` 整个删除（它唯一的职责就是给传送门放行 / 拒绝），
    `setCabinDoorDeployed` 一并删除。
  - 舱门创建（`advanceCabinDoor` / `ensureCabinDoor`）整体退到
    `DEBUG_CABIN_DOOR = false`（`debug/DebugSwitches.kt`）之后，产品路径不再创建任何矩形门。
- **为什么改**：出舱改回**地面固定圆盖**（§2.5）之后，圆盖是装置而不是"可召唤物品"——
  留在清单里就会出现"点了没反应 / 收起了一个不存在的东西"。它也不该被玩家摆放。
- **影响**：`hud/HudInventory.kt`、`hud/HudInventoryActivation.kt`、`placement/PlacementSolver.kt`、
  `placement/SummonGhostRig.kt`、`tablet/PortholeEditorHost.kt`、`debug/DebugSwitches.kt`；
  `HudDeckContentTest` / `HudSurfacePagesTest` / `HudInventoryActivationTest` /
  `ChartPresentationWiringTest` 的清单断言同步改成 4 / 2。
- **没覆盖的**：旧 `PairedPortal*` 类型与 `PortalDoorRig` 的代码仍在仓库里（只停用、未删除），
  与 §2.6 的"旧类型清理"是同一笔账。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`design/egress.md`](../design/egress.md) | 顶部加「2026-12-06 现行形态」：地面圆盖 + HUD 弹窗 + 尾部光束回舱；旧成对矩形门标为历史；新增「已从物品清单删除」一行 |
| [`design/avatar-and-locomotion.md`](../design/avatar-and-locomotion.md) | 新增 §2.6 手势输入：握拳 / 手枪 / 拇指确认 / 组合手势表 |
| [`design/porthole-editor.md`](../design/porthole-editor.md) | 新增 §7.3 舱内放置类别与体积碰撞 |
| [`design/navigation-hud.md`](../design/navigation-hud.md) | §5.2 hud-4 清单改成舱内 4 / 地表 2，删掉 `PORTAL` 条目与 `HudInventoryDeployGate` 说明；§5.7 地表清单同步 |
| 本文件 + [`changes/README.md`](README.md) | 一行索引 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM 全量 `:app:testDebugUnitTest` | **605 套 / 5 628 例 / 0 失败 / 1 跳过** | 模拟器已验证（JVM） |
| 模拟器：舱内停靠 → `walk 1.2` | `HATCH: 玩家已站进出舱盖` + `HUD_PROMPT: 显示 kind=EGRESS` | 模拟器已验证 |
| 模拟器：`hud ray 8.8 -7.0` + `hud click` | `uv=(0.7476,0.7407) → CONFIRM kind=EGRESS` → `STAGE-SWITCH[出舱]` | 模拟器已验证 |
| 模拟器：地表 `avatar gesture gun` → `avatar gesture confirm` | `AVATAR: 播放 anim=walk` → `GUN: 已到落点` → `avatar align 世界平移=(0.00, 2.00)`，且**不再**触发穿门回舱 | 模拟器已验证 |
| 模拟器：`avatar travel 2.0 180` → 尾部光束 | `HUD_PROMPT: 显示 kind=BOARD`；`hud ray 8.8 -8.0` + `hud click` → `CONFIRM` → `STAGE-SWITCH[回舱光束弹窗确认]` | 模拟器已验证 |
| 模拟器：出舱落到地表后**不**立即弹回舱窗 | 只在 `BOARD: 回舱弹窗已建` 之后无 `显示 kind=BOARD`；用手枪走出 2.0 m ⇒ `BOARD: 已走出光束区，回舱提示武装（再走进来才会问）` | 模拟器已验证 |
| 模拟器：武装后走回光束（`avatar travel` 落在 0.50 m） | `HUD_PROMPT: 显示 kind=BOARD`；点取消 → `BOARD: 弹窗取消` 并隐藏；原地挪到 0.20 m 不再弹；走出 0.80 m 再回 0.50 m 重新弹出 | 模拟器已验证 |
| 模拟器：回舱后再次 `walk 1.2` | `HATCH: 已摆放 中心=(0.00,-1.20)`（不再漂到 −2.40）+ `HUD_PROMPT: 显示 kind=EGRESS` | 模拟器已验证 |
| 模拟器：`avatar gesture gun` 只瞄准不确认 | `手枪阶段=AIMING 接管=true 推杆=0.00`，`累计平移` 3 s 内不变（只画预览） | 模拟器已验证 |
| 模拟器：舱内 `cockpit aim throttle` + `avatar gesture fist` | `COCKPIT-GRAB: 抓起 throttle（进度=1.0）`；`avatar gesture palm` → `放下 throttle（已重新锁定）` | 模拟器已验证 |
| 模拟器：站上圆盖 + `avatar gesture pinch` | `CABIN-HAND: 捏合点击已注入（帧首，出舱弹窗优先认领）` → `HUD_PROMPT: 命中测试 uv=(0.75,0.74) → CONFIRM kind=EGRESS` → `STAGE-SWITCH[出舱]` | 模拟器已验证 |
| 模拟器：地表走进尾部光束 + `avatar gesture pinch` | `SURFACE-WORLD: 捏合 → 注入一次点击` → `CONFIRM kind=BOARD` → `BOARD: 弹窗确认 → 已受理` → 回舱内 Stage | 模拟器已验证 |
| 模拟器：舱内 hud-4 指向驾驶组件行 + `avatar gesture pinch` | `HUD-4: 驾驶组件 → 收起（三件套收起，抓握已松手）` | 模拟器已验证 |
| 爪握 / 放置碰撞 | 纯函数单测覆盖（分类器、SAT、三件套 0.60 m、真实舷窗互斥） | 模拟器已验证（JVM） |
| 索引一致性 | `python tools/index/build_index.py --check` 退出码 **0** | 模拟器已验证（JVM） |
| 真机 | 未测 | 未验证 |

## 5. 未决问题

1. 真机手部追踪的"手枪 / 拇指并拢"阈值、以及**捏合（点击）**的捏合距离阈值，
   是否需要按实测重标（模拟器的合成关节与真手不同）。
2. 第三人称行走段的相机位置 / 高度是否还需要单独调整（本轮只验了位移与世界平移）。
3. 舱外 `PairedPortal*` 类型与旧测试的清理（本轮只停用创建，没有删除代码）。
4. 抓握只命中 `grabArea` 的实现目前由座舱抓取目录承载；平板 / 舷窗 / 星图的抓手部位是否也要各自登记，需要在真机上先摸一遍。
5. 一次世界平移（最大 8 m）可能整段跨过回舱 / 出舱的 0.60 m 触发带而不弹窗（逐帧判定只看当前帧距离）。
   真机连续摇杆走几乎不会跨过；是否改成"扫掠判定"需要与出舱盖判据一起决定（见 `design/egress.md` 的已知边界）。
6. 调试位移与圆盖摆位曾经互相污染（[BUG-0292](../bugs/BUG-0292-egress-hatch-placed-from-debug-walked-pose.md)）：
   已把两者分开，但"玩家转身后是否重摆圆盖"仍按"摆一次"的产品口径，没有改成跟随朝向。
