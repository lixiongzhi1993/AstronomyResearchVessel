# 修改报告：驾驶台"信息页"与"定位页"互相否定（层级自洽修正）

- 日期：2026-12-06
- 触发：负责人反馈（口述 + 两张驾驶台照片）
- 影响面：设计（层级不变式）· 代码（`flight` / `warp` / `tablet` 组合根）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 新增不变式 | 层级三级 id 各自独立，写入方可以只换第三级 | **`systemId == "Sol"` ⇒ `galaxyId = "galaxy:Milky Way"`、`clusterId = null`**，由 `WarpHierarchy.coherent` 执行 | 编制好的太阳系只有父星系一个正确答案；银河系不在任何星表团里 |
| 2 | 行为修正 | 层级进入会话（默认开局 / 读档）时原样使用；只有调试摆位时过一次修正 | `FlightSession.location` 的**初值**就过修正，即"任何来源的层级进入会话都自洽" | 现场那份存档里有 `cluster=chart:group/166084`、`galaxy=.../g0`、`system=Sol` |
| 3 | 归属调整 | `WarpHierarchy` 放在 `warp` 包 | 移到 `flight` 包（`warp → universe` 是 `LayeringRules.frozenEdges` 里逐文件登记的冻结债务，只许减少） | `LayeringContractTest` 判"新增越界"；本函数回答的是"会话所在层级是否自洽"，归属飞控 |
| 4 | 组合根 | 组合根在解析存档后包一层修正 | 组合根**不再包**：层级只有 `FlightSession` 能写，修正跟着所有权走 | `HostBudgetRules`（import / 一级包只许降不许增）；"单一写者" |

## 2. 每条变更的展开

### 2.1 层级自洽不变式

- **原来的设计**：`WarpLocation(clusterId, galaxyId, systemId)` 是三级开放字段，
  `docs/design/navigation-hud.md` 只规定了"链条怎么显示"，没有规定"哪几级组合是可能的"。
  于是 `forceLocationForDebug(location.copy(systemId = system.id))` 这种"只换第三级"的写法
  会把 `Sol` 挂在上一次测试留下的程序化星系下，并且**被存档原样带走**。
- **新的设计**：

  ```
  systemId == SolarSystem.ID  ⇒  clusterId = null, galaxyId = HomeGalaxy.ID
  ```

  执行点 `flight/WarpHierarchy.kt:coherent`：已自洽时返回**同一个实例**（不每帧多分配一份），
  其余层级原样返回（不给程序化星系补父级 —— 那要由新增系统的人显式决定）。
- **为什么改**：同一份数据在三处显形，而且互相否定：

  | # | 显形 | 机制 |
  | --- | --- | --- |
  | 1 | 信息页四级链条 `星系群 PGC 166084 / (虚拟)未知星系-… / Sol / 太阳` | `locationChainOf` 逐级取名 |
  | 2 | 定位页画太阳系（地球、火星……） | 定位页只看 `systemId` |
  | 3 | `skyProfileOf` 按 `galaxyId` 选剖面 | 在太阳系里本该是母星系全景档，`galaxyId` 是程序化 id 时选到别的档 |

  第三条最隐蔽：画面"看着也对"，只是不是设计的那一档。
- **影响**：`flight/WarpHierarchy.kt`（新）、`flight/FlightSession.kt`（`location` 初值）、
  `tablet/PortholeEditorHost.kt`（撤掉包的一层，改在注释里指向会话层）。
- **没覆盖的**：**不**检查"银河系里的行星系是不是 Sol"（那要由新增系统的人决定父级）；
  也不改写 `systemId` —— 本函数只回答"`Sol` 的父级是谁"。

### 2.2 修正点跟着所有权走

- **原来的设计**：层级可以在多处被构造，组合根、调试摆位、跃迁抵达各写各的。
- **新的设计**：`FlightSession.location` 是唯一所有者（`private set`）。所以修正在
  `FlightSession` 里做两处：**初值**（默认开局 / 读档）与 `forceLocationForDebug`（调试摆位）。
  组合根只负责把解析出来的层级交给构造函数。
- **为什么改**：放在组合根就要给组合根加一个 import 与一个一级包，
  `HostBudgetTest` 当场红；而且"谁来保证自洽"变成"读者要记得组合根包了一层"。
- **影响**：`PortholeEditorHost.openingLocation` 恢复成三个 `when` 分支，注释指向会话层。
- **没覆盖的**：跃迁抵达（`advanceBy` → `locationAfterArrival`）与降落（`arriveAtTarget` 里的
  `landing?.location`）**都没有**再过一次修正：它们按目标表 / 落点给层级，
  如果那份数据本身就自相矛盾，本修正不会兜。这是有意的（见 §5 未决 1）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/design/navigation-hud.md` | §1 补"层级自洽不变式"一行：`systemId = Sol` 时父级唯一 |
| `docs/bugs/BUG-0290-hierarchy-contradicts-positioning-page.md` | 新建（现象 / 根因 / 修复 / 复测清单） |
| `docs/bugs/README.md` | 症状表 + 索引表各加一行 |
| `docs/index/files.md` / `modules.md` / `symbols.*` | 新增 `flight/WarpHierarchy.kt` 等行，脚本重生成 |
| 本报告 | 新建 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `WarpHierarchyTest`（6 例） | 现场那份 id 被拉回银河系 / 只撒谎团 id / 自洽时同一实例 / 程序化星系不动 / 只有星系的层级不补 `systemId` / 修正后四级链条与定位页一致 | 模拟器已验证（JVM） |
| `FlightSessionDebugPlacementTest` | 调试摆位只换第三级后层级仍自洽 | 模拟器已验证（JVM） |
| `:app:testDebugUnitTest`（全量 5580 例） | 0 失败 / 1 跳过 | 模拟器已验证（JVM） |
| 模拟器端到端 | 往 `shared_prefs/flight_save.xml` 写入现场那份坏存档（`cluster=chart:group/166084`、`galaxy=chart:group/166084/g0`、`system=Sol`）后重启：`cockpit screen` 读 `位置=-/Milky Way/Sol/太阳`、`定位 层级=行星系 星=13`；`hud status` 的 hud-1 同一条链 | 模拟器已验证（读数） |
| 三处显示一致性 | `cockpit screen` / `hud status`（hud-1 位置、hud-2 行星系）三处读同一条链 | 模拟器已验证（读数） |

## 5. 未决问题

1. **跃迁抵达 / 降落写层级的两条路径没有兜底**：`WarpTargeting.locationAfterArrival` 与
   `WarpLanding` 给的 `landing.location`（`FlightSession.arriveAtTarget` 两处）若给出 `systemId = Sol`
   但父级是程序化 id，本修正不会被调用（它们直接写 `location`）。
   现在没触发是因为目标表里只有一份编制好的行星系；等出现第二个编制行星系时必须先定父级规则。
2. 旧存档**没有被回写**：盘上仍是那份坏 id，每次启动靠初值修正。是否在修正发生时
   立刻重写存档（并记一条日志）留待下次讨论 —— 好处是文件自愈，坏处是"读档时就写盘"
   会与写盘线程的节流口径冲突。
3. 信息页链条的**命名**口径（`Milky Way` 而不是"银河系"）来自 `HomeGalaxy.nameOf`，
   属 UI 文案，未在本轮调整。
