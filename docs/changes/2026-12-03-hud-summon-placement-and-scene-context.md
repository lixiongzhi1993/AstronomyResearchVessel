# 修改报告：hud-4 抛物线召唤 + HUD 语境口径修正

- 日期：2026-12-03
- 触发：用户需求第 7 条「抛物线虚影 + 扳机放置 + 红绿合法性 + 望远镜贴墙」（此前允许延后，本轮补齐第一条可玩链路）+ 自查发现 HUD 语境错
- 影响面：需求 · 设计 · 代码（`placement` 新包、`tablet` 组合根、`hud` 语境、`debug` 指令）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 新能力 | hud-4 点一行只做「放出 / 收起」，没有落点选择 | 可放置物品先进入**布置模式**，虚影按抛物线落点实时跟手，扳机确认才放出 | 用户需求 7 条 |
| 2 | 新模块 | 无 `placement` 包 | `PlacementSolver`（纯数学）+ `ghostHalfExtentsM` + `adapter/SummonGhostRig` | 模块按能力切 |
| 3 | 判定口径 | 无红绿判据 | 地面件撞墙 / 望远镜落地 / 距玩家 `< 0.6 m` 一律红色并给中文原因 | 用户「无法放置处红色、可放置绿色」 |
| 4 | 落点生效 | 星图只能回默认位 | 星图确认后 `StarMapSandboxHost.setAnchorOverride` 指到落点 | 用户「点击扳机键时放置此物品」 |
| 5 | 调试口 | 无 | `hud place <id>` / `hud place ray <方位> <仰角>` / `hud place ray off` / `hud place confirm` / `hud place cancel` / `hud place` | 模拟器手柄位姿是死的（KB C37） |
| 6 | 缺陷修复 | hud-1 经纬度 / hud-2「已登录」/ hud-4 语境都用 `surfaceHandover.isActive` | 改用停靠锁存 `landedLatched`；hud-4 语境恒 `SHIP_CABIN` | [BUG-0257](../bugs/BUG-0257-hud-scene-context-reads-t2-band.md) |
| 7 | 范围收窄 | — | 本轮只有**星图**支持任意落点；三件套 / 舱门 / 望远镜仍按默认位（`hud place` 会明确拒绝） | 各自模块还没有"可重锚"能力 |

## 2. 每条变更的展开

### 2.1 抛物线落点与红绿

- **原来的设计**：hud-4 只切换放出 / 收起（`docs/changes/2026-12-03-hud-four-screens-pages-and-auto-orient.md`
  的「未决」第 1 条：除平板外没有实体显隐，抛物线虚影未做）。
- **新的设计**：
  - 轨迹固定初速 `4.6 m/s`、重力 `9.81 m/s²`、时长 `1.6 s`、`28` 步（`PlacementTrajectory`）。
    固定初速而不是"用手柄速度"：模拟器手柄位姿是静态的，速度不可信；固定初速的落点只与指向有关，
    玩家用同一指向能得到同一落点。
  - 交点取**最早**的一次：地板 `y = floorHeightM` 或房间竖直墙面矩形；窗口算到哪一步就停在哪一步。
  - 射程 `0.6–4.0 m`：近于 0.6 m 会把物件放进玩家身体里，远于 4 m 在 1.15 m 的 HUD 距离上已经看不清。
  - 形态：`PlacementForm.FLOOR`（星图 / 三件套 / 舱门 / 飞行器）与 `WALL`（望远镜）。
    地面件撞墙 ⇒ 红（"前面是墙，放不下"）；望远镜落地面 ⇒ 红（"望远镜只能贴墙"）。
  - 朝向：地面件 `atan2(dx, −dz)` 面向玩家；墙面件朝房间内侧（墙法线反向）。
- **为什么改**：用户明确要求「右手柄指向抛物线处出现虚影、扳机放置、放不下显示红色」。
- **影响**：`placement/*` 新包；`PortholeEditorHost` 每帧多一次纯函数求解（28 步、无分配地复用一个
  可变列表之外的 `ArrayList`；实测帧耗时未见变化）。
- **没覆盖的**：望远镜 / 三件套 / 舱门的重锚；化网格消散动画；平板召唤（用户允许延后）。

### 2.2 虚影为什么是盒体

- **原来的设计**：无虚影。
- **新的设计**：`MeshResource.createBox` + `UnlitMaterial(TRANSPARENT)` 的盒体，半尺寸按资产包络
  （`ghostHalfExtentsM`）。绿色 `Color4(0.15, 1, 0.35, 0.35)` / 红色 `Color4(1, 0.16, 0.12, 0.35)`，
  并 `setApplyToneMapping(false)`（平台色调映射会把红绿压暗，红绿就分不清，KB C56）。
  地面件按半高抬起（贴地），墙面件沿局部 `+Z` 退半深（不埋进墙）。
- **为什么改**：真资产做半透明要逐材质改色与混合，而资产材质由外部工具导出、有的没有 baseColor 参数；
  盒体还能避免"点按钮才开始下载 GLB"的卡顿。
- **影响**：`placement/adapter/SummonGhostRig.kt`（唯一碰 SDK 的地方）。
- **没覆盖的**：盒体与真实资产轮廓的偏差（星图桌是圆桌，盒体是方盒）。

### 2.3 确认放置只走一条路

- **新的设计**：扳机沿（`consumeTriggerClick`，已释放去重）与 `hud place confirm` 都调
  `confirmHudPlacement()`：校验 `solve.valid` → 星图改锚点 → 清布置状态 → 隐藏虚影 →
  调**同一个** `toggleHudInventoryItem(item)` 的放出分支。没有"放置版"与"默认版"两份装配代码。
- **为什么改**：两份装配必然漂移（例如遮挡、抓握、存档只接到一份）。
- **没覆盖的**：放置后的位置不进存档（重启回默认位）。

### 2.4 HUD 语境口径（缺陷修复）

- **原来**：`surfaceHandover.isActive` 是 T2 窗面接管带（`SurfaceHandoverLatch`），舱内看舷窗外天体时为真。
  用它判「在地表」导致 hud-1 假经纬度、hud-2 提前「已登录」、hud-4 切成表面清单。
- **现在**：`landedLatched`（船停在 5 m 悬停上不动）才是「在地表」；hud-4 语境本宿主恒 `SHIP_CABIN`。
- **为什么改**：见 [BUG-0257](../bugs/BUG-0257-hud-scene-context-reads-t2-band.md)。
- **没覆盖的**：地表 Stage 还没有 HUD 承载；接上时语境必须由那边的宿主构造参数给。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/bugs/BUG-0257-hud-scene-context-reads-t2-band.md` | 新增缺陷记录 + README 症状表 / 索引表各一行 |
| `docs/requirements/notes-2026-12-03.md` | 第十轮：抛物线放置 + 语境修正 + 未决更新 |
| `docs/index/files.md` | 新增 `placement` 小节两条、`surface` 两条、测试两条 |
| `docs/index/modules.md` | 新增一级包 `placement` 一行 + 功能链路「hud-4 召唤 / 抛物线放置」一行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM | `:app:testDebugUnitTest` 全量通过（含 `PlacementSolverTest` 9 例、`VehicleSummonPlacementTest`） | `模拟器已验证`（JVM 档） |
| 模拟器日志 | `hud place ray 30 -12` → `落点=(0.79, 0.39, -1.37)m 形态=FLOOR 距离=1.58m · 可放置`；`hud place confirm` → `锚点=(-0.73, 1.48, -1.50)`（与落点同一个 x/z） | `模拟器已验证` |
| 模拟器截图 | 可放置帧绿色像素 **57 311**（同机位无虚影帧 80），不可放置帧红色像素 **118 341**（基线 5 686） | `模拟器已验证` |
| 模拟器真实扳机 | 19:08:31 平台派发 right trigger press → 日志 `HUD-4 放置：star_map 落点=… 可放置`（扳机确认走通，不是只有调试命令） | `模拟器已验证` |
| 行星飞行器 | `surface vehicle on` → `已加载 asset://vehicle/hover_lowalt_v1.glb（出生收起）` → `放出=true 位置=(0.00, 0.71, -6.00)`；`off` → `放出=false` | `模拟器已验证` |

**未验证**：

- 真机手柄指哪放哪的手感；
- 望远镜 / 三件套 / 舱门的重锚（本轮明确拒绝进入布置模式）；
- 放置位置是否要进存档。

## 5. 未决问题

- 望远镜的「只能贴墙」在模拟器这间房里几乎走不到：固定 1.6 s 飞行让落点永远在 `1.9 m` 内，
  墙面在这段距离之外 ⇒ 只能验到"落地判红"。要验贴墙要么给望远镜单独放宽时长，要么等房间更小。
- 虚影是盒体不是资产轮廓：星图（圆桌）看着会偏方，是否值得按资产包围盒之外再画一层轮廓，需要人眼判断。
- `hud place ray` 的起点仍取真实手柄位置：模拟器手柄在胸口高度，所以"指天空"也会落在地板上（抛物线必然回落）。
  这不是缺陷，但取证时要记得它限制了什么角度。
