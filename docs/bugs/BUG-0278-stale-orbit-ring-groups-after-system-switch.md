# BUG-0278：HUD 说"行星 1"，舷窗里却有七八条同心轨道，环心还没有恒星

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-05 |
| 最后更新 | 2026-12-05 |
| 状态 | 已修复 · 模拟器已验证（换系往返的实体可见集合）· 舷窗像素 A/B 未取到 |
| 复现次数 | 1 |
| 影响模块 | `porthole`（轨道线分组显隐）· `navigation`（轨道线投影） |
| 回归锁 | `OrbitRingGroupVisibilityTest`（5 例：分组 / 单行星系只显示第 0 组 / 换系后五组收起 / 空系全收 / 内到外顺序） |
| 相关文档 | [BUG-0058](BUG-0058-orbit-rings-additive-overlap-saturation.md)（轨道线重合归一）· [BUG-0102](BUG-0102-star-off-orbit-ring-center-on-arrival.md)（恒星不在环心，同症状不同根因）· `docs/design/navigation-hud.md` |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「我注意到当前在 hud-2 和仪表台"定位"页面看到的行星系都是单轨道行星+恒星的简单星系(不是太阳系)，但是从舷窗观察外面的行星系画面时，看到多条同心圆行星轨道，并且中间似乎没有看到恒星光照」

| 关键词 | 说明 |
| --- | --- |
| 多条同心圆行星轨道 / 七八条轨道 / 轨道线多出来 | 用户口语 |
| HUD 行星 1 / 定位 星=1 / 单轨道行星 | 仪器侧读数，与窗外矛盾 |
| 中间没有恒星 / 环心没有星 / 恒星不在圆心 | 多出来的环是**上一个行星系**的，环心当然没有当前这颗星 |
| 旧轨道残留 / 换系后轨道没清 | 代码侧称呼 |
| `UniverseOrbitArcs0..5` · `orbitGroupActive` · `splitOrbitRingGroups` · `showOrbitRings` · `clearOrbitRings` | 便于 `rg` 的符号 |

**可观察的行为**：

- 抵达一个**只有 1 颗行星**的程序化行星系（`debug-star-ahead-0`）后：
  - hud-2 写「行星 1」，「定位」页写 `星=1`，`status` 写 `弧=1`（账本认为只画了 1 条）；
  - 舷窗里却有**多组同心轨道线**（数量取决于上一个行星系有几颗行星）；
  - 这一组环的**圆心不是当前恒星**——环心停在上一处行星系的恒星方向上，所以看起来"中间没有恒星光照"。
- 舱内平行光正常：`light` 读 `灯=有 强度=3759.46 来源=恒星`，因此不是恒星没发光，而是环心与恒星方向脱钩。

**不成立的行为**（用来排除误解）：

- 不是 HUD / 定位页少算了行星：三处（hud-2、`cockpit screen status`、`status 弧=`）读数一致，都是 1。
- 不是轨道投影算错：`SystemOrbitRings.pathsOf(system.planets)` 的入参就是 `arrivedSystem`，与 HUD 同源。
- 不是恒星没渲染：`arrivedBodies.size = 2`（中心天体 + 1 行星），`setCenterBodyVisible(true)` 已调用。
- 不是"等一会自愈"：等待多帧后 `status` 仍是 `弧=1`，而场景里的轨道线组实体数量不变。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（当前实测）；真机同代码路径 |
| 前置 | 从**行星数多**的行星系（开局太阳系 = 8 行星 + 24 圈小行星带）跃迁到**行星数少**的行星系 |
| 步骤 | 1. 在太阳系等待轨道线 6 组全部建好（约 9 s，逐组出现） 2. 锁定并跃迁到一个单行星系 3. 抵达后看舷窗 |
| 触发概率 | 必现（只要新系的行星数比旧系少；行星数相同 / 更多时看不出来） |

调试通道可复现（2026-12-05 实测，无需摆位）：`warp lock <chart id>` → `tier super` → `lever 1`，
等 `ARRIVAL:` 那行。行星数是**系统 id 的确定性函数**（`PlanetarySystemGenerator`），
可以先离线算出候选系的行星数再挑目标 —— 本轮用 2 条腿造出了"少一颗行星"的形态：
`chart:group/5064336/g0/s7`（2 行星）→ `chart:group/95594/g0/s0`（1 行星）。
注意锁定必须在 `WarpPhase.IDLE` 时下发（超巡 / 跃迁中会被拒，回执写明相位）。

## 3. 根因

**一句话**：轨道线网格按 6 组常驻、只做显隐；换系后**分不到线的组被"跳过"而不是"收起"**，
于是上一次行星系烘进去的网格继续显示，而显隐写入又统一按"网格存在 ⇒ 显示"处理。

现场证据（2026-12-05 模拟器，进程已运行 1 h14 m）：

| 读数 | 值 | 含义 |
| --- | --- | --- |
| `cockpit screen status` | `定位 星=1` | 当前系只有 1 颗行星 |
| `status` | `弧=1` | `OrbitRingRefreshGate.drawnRingCount` 只记了 1 条（它记的是**判定帧**的条数，不是实际挂着的网格数） |
| `scene objects` + `SpatialPack: Entity get name` | `UniverseOrbitArcs0 … UniverseOrbitArcs5` 共 6 个轨道线组实体 | 1 行星系只会建第 0 组；其余 5 个实体只能是**上一个行星系**留下的 |

- 根因 A（路径：`porthole/PortholeSpace.kt:showOrbitRings`）：
  循环里 `if (groupPaths.isEmpty()) continue` —— 空组既不更新显隐、也不清 `orbitGroupDrawnPaths`；
  循环末尾的显隐写入是 `setEntityVisible(it, orbitRingsVisible)`，**对所有已挂组无差别置 true**。
- 根因 B（路径：`porthole/PortholeSpace.kt:pumpPendingOrbitGroupBuilds`）：
  同一个"全组置 true"的写法，导致分帧建网格的下一帧又把旧组掀开（只修 A 会被这里抵消）。
- 根因 C（路径：`porthole/PortholeSpace.kt:clearOrbitRings`）：
  只置 `orbitRingsVisible = false`，不清 `orbitGroupDrawnPaths` / 待建队列。
  虚空退出 `clearOrbitRings()` 之后再抵达，旧几何仍被 `needsOrbitGroupRebuild` 当成可复用
  （组数不同时才会碰巧重建，组数相同的旧数据会直接显示）。

**为什么以前没发现**：单看仪器或单看窗外都自洽 —— 账本记 1 条、HUD 写 1 颗；
只有"仪器 + 窗外 + 场景实体数"三处对读时才暴露。且必须经历"多行星系 → 少行星系"的换系，
开局一直在太阳系、或只在行星数相同的系之间跃迁都看不到。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 新增纯函数 `splitOrbitRingGroups` / `orbitGroupShouldShow`：分组与"该不该显示"由**这一帧的轨道线列表**显式算出 | `universe/OrbitRingMesh.kt` |
| 2 | `PortholeSpace` 新增 `orbitGroupActive: BooleanArray`；空组一律 `active=false`，并清掉它的 `drawnPaths` 与待建队列 | `porthole/PortholeSpace.kt` |
| 3 | 三处显隐写入收成一个 `applyOrbitRingVisibility()`：可见 = `orbitRingsVisible && orbitGroupActive[i]` | `porthole/PortholeSpace.kt` |
| 4 | `clearOrbitRings()` 同时清空 active / drawnPaths / 待建队列 / 锁定数 | `porthole/PortholeSpace.kt` |

**不变式**（修复后必须一直成立）：

> 任意时刻，窗外可见的轨道线组数 ≤ 当前行星系按 `ORBIT_RING_GROUP_COUNT` 分组后**非空**的组数；
> 空组的实体必须 `isVisible = false`，且它的 `orbitGroupDrawnPaths` 必须为 `null`。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 单测 `OrbitRingGroupVisibilityTest` | 5 例全通过：1 条线只显示第 0 组；8→1 时收起 5 组；空系全收；分组保持内到外顺序；单条线落进第 0 组 | `模拟器已验证`（JVM） |
| 全量单测 `:app:testDebugUnitTest` | **566 套 / 5 375 例 / 0 失败 / 1 skipped** | `模拟器已验证`（JVM） |
| 修复前现场读数 | `星=1` / `弧=1`，但场景里 6 个 `UniverseOrbitArcs` 实体 | `模拟器已验证` |
| **修复后换系往返（本轮）** | 见下表：2 行星系 ↔ 1 行星系来回各一趟，可见组数始终等于"非空组数" | `模拟器已验证`（模拟器实体级） |

### 5.1 换系往返实测（2026-12-05 15:1x–15:2x，模拟器 6.2.8 debug 包）

真跃迁路径（每条都走产品链路，不是摆位）：`warp lock <id>` → `tier super` → `lever 1`，等 `ARRIVAL:`。

| 腿 | 目标的 `ARRIVAL-PRELOAD` | 抵达后 `status` | 组网格日志 | 场景里**可见**的 `UniverseOrbitArcs*` |
| --- | --- | --- | --- | --- |
| ① `chart:group/5064336/g0/s7` | 中子星 · **2 颗行星** | `天体=3 弧=2` | `组=0` / `组=3` 各建 1 条 | `Arcs0`、`Arcs3` |
| ② `chart:group/5064336/g0/s0` | M 型红星 · **2 颗行星** | `天体=3 弧=2` | `组=0 段数=25` / `组=3 段数=84`（重烘） | `Arcs0`、`Arcs3` |
| ③ `chart:group/95594/g0/s0` | 中子星 · **1 颗行星** | `天体=2 弧=1` | **只** `组=0 段数=84` | **只有 `Arcs0`** —— `Arcs3` 实体仍在、已隐藏 |
| ④ `chart:group/95594/g0/s6` | M 型红星 · **2 颗行星** | `天体=3 弧=2` | `组=0 段数=17` / `组=3 段数=83`（重烘） | `Arcs0`、`Arcs3` 一起回来 |

判据来源：`scene objects log on` 每 2 s 打一次 `SpatialPack: Entity get name: …`，
它只走**可见**实体 —— ③ 里 `Arcs3` 从名字日志中消失、④ 又出现，而两条腿之间进程没重启
（pid 15753 不变），所以这不是"没建过"，是**被显隐收起**。
③ 正是修复前会露出的形态：1 行星系里 `Arcs3` 仍挂着 ② 那个系的第 4 条轨道。

另有一条顺带观测：跃迁离场（`SystemDeparture`）触发 `clearOrbitRings()` 后，
`Arcs0/3` 同时从名字日志消失（`弧=0`），说明"清空全部"这条路径也把显隐写对了。

**未验证的部分**：

- **舷窗画面**的"多出来的同心圆消失、环心回到当前恒星"：模拟器截图里轨线不在取景内
  （默认窗口已 `panel hide`、HUD/平板已藏，空间层仍不在相机视野里），
  琥珀像素统计为 0，无法做像素级 A/B。本轮的判据落在"实体可见集合"上。
- 真机同路径（代码一致，未单独跑）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.universe.OrbitRingGroupVisibilityTest"
```

人眼 / 日志判据（无法 JVM 化）：

- 从行星多的系跃迁到行星更少的系（或反过来），抵达后同一次读三处：
  1. `status` 的 `弧=`（应等于当前行星数）；
  2. `scene objects log on` 里 `SpatialPack: Entity get name: UniverseOrbitArcsN` 的**可见集合**
     （应等于 `splitOrbitRingGroups` 给出的非空组号，而不是"建过的所有组"）；
  3. `hud status` 的 `行星 N`（与 ① 同源）。
- 反向路径：单行星系 → 多行星系，确认被收起的组会**重新可见并重烘**（`组=N … 段数=` 日志），
  不能因为本次修复把"变多"也收掉。

## 7. 踩坑教训

1. **"账本记了几条" ≠ "场景里挂着几组"**：`drawnRingCount` 只在判定帧记数，
   实体是否可见是另一套状态。对不上时先数实体（`scene objects` + `SpatialPack` 名字日志）。
2. **常驻网格的显隐必须显式写双向状态**：只写"该显示的"，空组就永远停在上一帧的样子。
   凡是"建过就常驻"的资源（轨道线组、星环、代理球），显隐都要有一份"本帧该不该有"的位图。
3. **同一条显隐逻辑有多个入口时，必然有一个被漏掉**：`showOrbitRings` 里修好，
   `pumpPendingOrbitGroupBuilds` 下一帧就会把旧组掀回来。收成一个函数是唯一稳的写法。

**如果只能留一句**：换系后"分不到线的组"要主动收起并作废旧账，不能靠"网格存在"推断显示。

## 8. 复现历史（旧 bug 复现时追加；首次修复也记一行）

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-05 | 模拟器 | 太阳系（8 行星 + 小行星带）跃迁到 `debug-star-ahead-0`（1 行星） | —（首次） | — |

## 9. 未决 / 边界

- **恒星"看起来没光照"是否还有第二个原因**：本轮判据是 `light` 读 `灯=有 来源=恒星`，
  且环心与恒星方向脱钩能完整解释现象。若修复后环心回到恒星、但日盘本身仍发暗，
  按新现象另立记录（现有同族：BUG-0204 恒星边缘黑环 / BUG-0168 日盘大小跳变）。
- 旧组的网格资源仍常驻（只隐藏、不 close）：显存占用与修复前相同，不额外处理。
  若要回收，需在"连续 N 个行星系都用不到该组"时关资源，属另一项优化。
- `bh`（0 行星系）走 `clearOrbitRings`，本轮顺带清账；真机上没有单独的回归用例。
