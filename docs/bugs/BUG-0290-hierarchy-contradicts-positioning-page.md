# BUG-0290：信息页说"在虚拟星系"，定位页说"在太阳系"

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-06 |
| 最后更新 | 2026-12-06 |
| 状态 | 已修复 · 模拟器已验证（读数：坏存档重放后链条自洽）· 人眼未取（对话里的照片是修复前） |
| 复现次数 | 1 |
| 影响模块 | `flight`（层级所有权）· `warp`（层级值类型）· `navigation`（链条 / 剖面选择）· `tablet`（组合根读档） |
| 回归锁 | `WarpHierarchyTest`（6 例）· `FlightSessionDebugPlacementTest` |
| 相关文档 | [`changes/2026-12-06-warp-hierarchy-coherence.md`](../changes/2026-12-06-warp-hierarchy-coherence.md) · `docs/design/navigation-hud.md` |

## 1. 现象（关键词优先，写用户原话）

> **用户原话**：「信息页面显示当前飞船在某虚拟星系，但是定位页面又显示当前在太阳系，定位系统前后矛盾，信息不统一，需要审查导航定位模块」

| 关键词 | 说明 |
| --- | --- |
| 前后矛盾 / 信息不统一 / 定位系统互相否定 | 用户口语 |
| 星系群 PGC 166084 / (虚拟)未知星系-II-J010653+670558-M094B | 信息页「位置」行里的前两级 |
| Sol / 太阳 / 太阳系 / 地球 火星 木星 | 定位页画的行星系 |
| `system=Sol` `galaxy=chart:group/166084/g0` `cluster=chart:group/166084` | 归档里的三个 id（`flight_save.xml`） |
| `locationChainOf` · `WarpLocation` · `skyProfileOf` | 便于 `rg` 的符号 |

**可观察的行为**：

- 驾驶台「信息」页：`结构=Sol`，但「位置」行是
  `星系群 PGC 166084 / (虚拟)未知星系-II-J010653+670558-M094B / Sol / 太阳`。
- 同一块屏的「定位」页：标题 `行星系 · Sol`，画着太阳与 13 颗行星。
- 同一次启动里 `skyProfileOf(location)` 按 `galaxyId` 选天图剖面 —— 那条 `galaxyId` 是程序化 id，
  于是窗外走的不是母星系全景档（这条没有表现在界面上，是最隐蔽的一处）。

**不成立的行为**（用来排除误解）：

- 不是显示层拼错：`locationChainOf` 只是把 `WarpLocation` 的三个 id 逐级取名，
  两个页面读的是**同一份** `WarpLocation`，各自取了不同字段。
- 不是定位页画错了：`systemId = "Sol"` 是真的，定位页画太阳系是对的。
- 不是"重启就好"：坏 id 被存档原样带走，重启后依旧。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器（`emulator-5554`，ADB + 调试通道 `:8766`） |
| 前置 | debug 包；`shared_prefs/flight_save.xml` 里写入现场那份坏层级 |
| 步骤 | 1. `am force-stop com.spacetraveler` 2. 覆盖 `shared_prefs/flight_save.xml`（`cluster=chart:group/166084`、`galaxy=chart:group/166084/g0`、`system=Sol`） 3. `am start -n com.spacetraveler/.platform.LaunchActivity --ez com.spacetraveler.extra.OPEN_STAGE true` 4. `cockpit screen` / `hud status` |
| 触发概率 | 必现（只要有这样一份层级） |

**产线路径的触发方式**（不需要改存档）：`forceLocationForDebug(session.location.copy(systemId = system.id))`
—— 先在某个程序化星系里（`planet` / `land` / 调试摆位），再"只换第三级"去太阳系，
前两级仍是上一次留下的程序化 id。

## 3. 根因

**一句话**：`WarpLocation` 允许出现"太阳系挂在程序化星系下"这种**物理上不可能**的组合，
而唯一的自洽校验收在调试摆位一个入口上。

- 根因 A（路径：`tablet/PortholeEditorHost.kt` 的 `session.location.copy(systemId = system.id)`，
  共 6 处）：只换第三级，前两级沿用摆位前的值 ⇒ 写坏层级。
  这条路径是**产品可达**的（调试通道），而且写坏的层级会被 `FlightSaveStore.write` 落盘。
- 根因 B（路径：`flight/FlightSession.kt` 的 `location = initialLocation`）：读档 / 默认开局
  的层级**原样**进入会话，没有任何一致性检查 ⇒ 坏层级被永久带下去。
- 根因 C（路径：`navigation/SkyProfile.kt:skyProfileOf`）：按 `galaxyId` 选剖面，
  于是"在太阳系"与"窗外用哪张天图"由两个不同字段决定，坏层级会让它们分叉。

**为什么以前没发现**：没有不变式（"`Sol` 的父级只能是银河系"）被写下来，
也没有任何断言/日志覆盖"层级是否自相矛盾"；三处显示各自忠实，
只有把它们并排看才看得出矛盾 —— 而人眼并排看正是最晚的那一步。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 新增 `WarpHierarchy.coherent`：`systemId == Sol` ⇒ 清 `clusterId`、`galaxyId = Milky Way`；已自洽返回同一实例 | `flight/WarpHierarchy.kt` |
| 2 | `location` 的**初值**过修正（默认开局 / 读档共用这一条） | `flight/FlightSession.kt` |
| 3 | 调试摆位仍过修正（原入口保留） | `flight/FlightSession.kt` |
| 4 | 组合根撤掉包的一层（所有权在会话） | `tablet/PortholeEditorHost.kt` |

**不变式**（可断言）：

> 任何时刻 `session.location.systemId == SolarSystem.ID` ⇒ `session.location.galaxyId == HomeGalaxy.ID`
> 且 `session.location.clusterId == null`；因此信息页链条的前两级只有"银河系 / -"一种答案，
> 与定位页画行星系的判据（`systemId`）不可能分叉。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `WarpHierarchyTest` | 现场 id 被拉回银河系；只撒谎团 id 也清；自洽时同一实例；程序化星系不动；只有星系的层级不补 `systemId`；修正后四级链条 = `- / Milky Way / Sol / 太阳` | 模拟器已验证（JVM） |
| `FlightSessionDebugPlacementTest` | 摆位只换第三级后层级自洽 | 模拟器已验证（JVM） |
| 坏存档重放（§2 步骤） | `cockpit screen` → `位置=-/Milky Way/Sol/太阳`、`定位 层级=行星系 星=13`；`hud status` 的 hud-1 同一条链 | 模拟器已验证（读数） |
| 默认开局（无存档） | 同一条链，无回归 | 模拟器已验证（读数） |
| 窗外剖面（根因 C） | 修正后 `galaxyId = Milky Way` ⇒ 母星系档；启动日志 `HOME-SKY: 已加载母星系天球 stars/home_galaxy_equirect_4096.jpg`、`星云叠加层已画上 …` | 模拟器已验证（日志） |

## 6. 复测清单

编译后（`.\gradlew.bat :app:testDebugUnitTest`）必跑：

1. `WarpHierarchyTest` 6 例全绿 —— 这是不变式的直接锁。
2. `FlightSessionDebugPlacementTest` 绿 —— 摆位入口的锁。
3. 编译后冒烟（模拟器）：`cockpit screen` 的 `位置=` 与 `定位 层级=` 必须同源；
   `hud status` 里 hud-1 的位置行与 hud-2 的行星系名必须指向同一个系统。

人眼判据：驾驶台「信息」页与「定位」页同时可见时，
「位置」末级与「定位」标题里的系统名必须相同。

## 7. 踩坑教训

- **"两份显示都忠实"不等于"数据是对的"**：这次两个页面各自都没 bug，
  错的是它们共用的那份数据违反了一条**没被写下来**的不变式。查这类现象要先问
  "它们读的是哪几个字段、这些字段的组合有没有物理约束"，而不是先读渲染代码。
- **写入方散在多处时，修正要跟着所有权走**：本想修在组合根（离读档最近），
  结果碰到 `HostBudgetTest` 的 import / 一级包预算 —— 这不是阻碍，而是提示
  "层级只有 `FlightSession` 能写，修正就该在会话里"。包归属同理：
  `warp → universe` 是冻结债务，修正落到 `flight` 反而更准确。
- **一个 bug 会在几处显形**：链条、定位页、天图剖面是同一份数据的三个投影。
  修完要顺着"这个字段还被谁读"逐个过一遍，否则只会修掉最显眼的那一处。

**如果只能留一句**：层级是三元组，就要为它写下"哪些组合不可能"，
并在**唯一写者**那里执行，而不是在每个读者那里兜。
