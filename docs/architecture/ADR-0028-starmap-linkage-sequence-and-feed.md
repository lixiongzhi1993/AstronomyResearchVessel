# ADR-0028：星图导航联动的数据通道与序列编排

- 状态：已采纳（2026-11-27），分阶段实施
- 决策人：负责人（要求"先方案、自审、再实施"，并限制耦合与阻塞）
- 相关：[`design/starmap-linkage.md`](../design/starmap-linkage.md)（规格 R1–R15 / G1–G11）、
  [`design/navigation.md`](../design/navigation.md) §2.6、[ADR-0008](ADR-0008-domain-sdk-boundary.md)、
  [ADR-0027](ADR-0027-ship-control-interface.md)
- 规则依据：`modular-decoupling.mdc`、`first-principles.mdc`、`research-before-decide.mdc`

## 1. 问题

规格 [`design/starmap-linkage.md`](../design/starmap-linkage.md) 已定稿，第一版只实现了
"平移瞄准 + 逐层放大 + 折叠"。要补齐缩小段（G1/G2）、起点段（G5/G10/G11）、折叠阈值（G4）、
玩家优先（G9）时，现有实现有三处会**随着功能增加而扩大耦合**：

| 现状 | 风险 |
| --- | --- |
| `StarMapSandboxHost.frame(...)` 已有 5 个参数，另有构造参数 `currentLock`；每加一类飞行数据就再加一个参数 / 一个 lambda | 星图的公开面变成"飞行状态的平面镜像"，组合根与星图两边都要改 |
| `driveLinkage` 里只有一个 `StarMapMotion?`，触发判定、序列编排、时长、日志混在适配层 | 四段序列会变成 `if/else` 套娃，且只能在模拟器上验 |
| `StarMapWaypoints.layout` 只有一个全局 `spread`，阈值是全局常量 | 多结构 / 多层级后"什么时候裂开"没法按目标校准，且改一处影响全链 |

同时必须避免两类错误：

1. **为了让星图看到航线，让星图直接持有 `RouteRunner` / `RouteProgress`** —— 两个写者、
   两份真相，且星图包反向依赖自动驾驶。
2. **把 60 Hz 的位姿 / 阶段数据做成 `Flow` 或事件总线** —— 每帧一次调度与背压，
   帧内还要等一次收集，等于在主线程上加同步点。

## 2. 决策

### D1 飞行 → 星图只有一条通道：每帧一份不可变快照

新增 `StarMapFlightFeed`（`starmap/StarMapFlightFeed.kt`，纯数据）：

```kotlin
data class StarMapFlightFeed(
    val shipWorldMpc: ChartVector?,   // 星图坐标；null = 解析不到（标记隐藏）
    val inTransit: Boolean,           // 巡航 / 跃迁途中；标记与起点段共用的唯一判据
    val shipLocation: WarpLocation?,  // 所在层级（只读；判定 LCA 与"抵达"）
    val lockedTarget: WarpTarget?,    // 锁定真值的镜像（星图不复制真值）
    val routeInProgress: Boolean,     // "在路上"（决定锁定被清空时是否沿用链）
)
```

- 由**组合根**（`PortholeEditorHost.advanceStarMap`）每帧组装并交给 `host.frame(eye, feed)`。
- 删除构造参数 `currentLock`：锁定镜像也走快照，飞行 → 星图的入口只剩一个。
- 快照只含**值 / 已有领域类型**，不含可变对象、不含 SDK 类型、不含协程。
- 下一阶段（G3/G8）新增航线链时，只在这个类里加一个字段
  （`routeWaypoints: List<StarMapRouteWaypoint>`），`frame` 签名不变。

**为什么不直接传 `FlightSession`**：会话会在场景重建时被整体替换，星图持有它就会
产生"星图还看着旧会话"的悬空引用；快照是拷贝，替换天然安全。

### D2 序列编排放在纯函数层，适配层只做"推一帧 + 落地 + 日志"

新增 `StarMapLinkagePlanner`（纯函数，可 JVM 测）：

| 函数 | 职责 |
| --- | --- |
| `commonParentOf(ship, waypoint)` | 公共父结构（宇宙 / 星系团 / 行星系） |
| `zoomOutRadiusMpc(catalog, lca, focus)` | 缩小段的目标视半径 `r_out`（查不到返回 `null`） |
| `stagesOf(plan)` | 段列表（`ZOOM_OUT → PAN → FRAME → LOCK`，含跳过与合并） |
| `motionFor(stage, view, goal)` | **每段开始时**用当前视角现算一段 `StarMapMotion`；该段可跳过时返回 `null` |
| `crossClusterFitRadiusMpc(...)` | 跨团取景 `r_fit = 1.169 × D`（上下限见规格 §5.2） |

宿主只保留一个游标（`ArrayDeque<StarMapLinkageStage>` + 当前 `StarMapMotion`）：
每帧 `advance(deltaSeconds)`；一段走完用 `endView` 精确落地，再取下段；
段列表走完 ⇒ 圈变绿、打一行"联动完成"。

**只预生成"段列表"、不预生成"段内容"**：取景半径依赖当时的飞船位置（几十秒的跃迁里
飞船在动），平移时长依赖上一段的终点半径。每段开始时现算是唯一不会算错的写法。

### D3 帧内零等待

| 潜在的阻塞点 | 处理 |
| --- | --- |
| 星表解析（1.8 MB / 38 053 行） | 保持既有协程 `prefetch()`；`catalog == null` 时整帧直接返回，不等待 |
| 折叠阈值 / 取景半径（星系盘 4 200 星取最远点） | **只在链变化时算一次**（以 `chainKey` 为缓存键），进 `layout` 作参数 |
| 航点网格重建（≤ 200 顶点，3 ms 级） | 沿用 80 ms 重建闸门；联动期间不逐帧重建 |
| 联动本身 | 只有 `O(链长)` 的算术；没有锁、没有 IO、没有 `runBlocking`、没有新协程 |

### D4 起点段的颜色与显隐只有一个来源：飞船标志

`StarMapShipLink` 直接由 `shipMarkerOf(...)` 的结果派生（同一个 `visible`、同一个 `style`），
不另设"仅跃迁相位"或"离飞船多远"的判据：

```kotlin
val marker = shipMarkerOf(feed.shipWorldMpc, view, feed.inTransit)
val layout = StarMapWaypoints.layout(
    chain = chain,
    view = view,
    nextIndex = nextIndex,
    fold = foldRadii,
    // 只给"起点 + 色调"，终点与裁剪在 layout 内部算（与航点合并 / 边界裁剪同一处）
    shipOriginM = if (marker.visible) marker.positionM else null,
    shipTone = if (marker.style == ShipMarkerStyle.TRANSIT_SOLID) TRANSIT else DOCKED,
)
```

- `tone` 是枚举，不是 `Color4`：纯层（`StarMapWaypoints`）不认识 SDK 颜色类型。
- 终点不是从外面传的：被瞄准的那一站可能已被折叠合并成别的点，也可能出界；
  `layout` 已经知道每个显示点的最终位置，终点与边界裁剪必须在同一处算，
  否则会出现"线连到一个不存在的点"。
- 网格层把 `TRANSIT` 映射成 `TRANSIT_COLOR` 的 RGB + **alpha = 1**（加法混合下
  半透明等于看不见，见规格 §6.5 第 2 条）。
- `tone` 进 `StarMapWaypointLayout` 的**值域**，于是"标志换色"和"起点段换色"
  在比较 `layout != builtLayout` 时是同一个事件 —— 不需要再加一条"标脏"通知链（G11）。

### D5 折叠阈值按链算一次，`layout` 收参数

新增 `StarMapFoldRadii(clusterMpc, galaxyMpc, systemMpc)`（对当前链上的结构自己的取景半径），
`layout(chain, view, nextIndex, fold, shipLink)`：

- 旧 `spreadAt(radius)` 保留（等价于"星系对 + 全局常量"），旧测试不改；
  新代码走 `spreadAt(fold, tier, radius)`。
- 天体 → 行星系那一对在 G7 之前没有航点可折，但**分支先留着**：加 `BODY` 时只补一行。
- `layout.spread` 仍保留（取最深一层级的展开度），供 `starmap status` 读数。

### D6 触发只认事件，玩家优先要能"吞掉"事件

- 触发只有两类（本阶段可实现的）：**锁定变化**（T4）、**抵达新层级**（T3）。
  航线推进（T1/T2）要等 G3/G8，不在本阶段冒充已实现。
- 玩家握持（手柄）由 `setPlayerHolding(true)` 告知：立即取消序列，**并在握持期间吞掉触发**
  —— 边沿状态（`lastLockedId` / `lastShipDepth`）照常推进，只是不起段。
  否则松手后会把"握持期间的抵达"补播一遍，违反 §7.2。

### D7 分阶段交付，未实现的不许写成已实现

| 阶段 | 内容 | 前置 |
| --- | --- | --- |
| **A（本轮）** | D1–D6；G1 / G2 / G4 / G5 / G10 / G11 / G9 | 无 |
| B | G3 + G8（航线含星图目标）：`RouteTarget` 带星图 id、跨系航段 | 航线格式变更报告 |
| C | G6（标志推边）、G7（天体级航点）、R5 最后一段的行星系判档 | C 依赖 B 的航线链 |

阶段 B/C 的规格已在 `design/starmap-linkage.md` §9 写好，本 ADR 不复制。

## 3. 依赖方向

```
PortholeEditorHost（组合根）
   │ 每帧组装 StarMapFlightFeed（只读值）
   ▼
StarMapSandboxHost（适配：时序 / 装配）
   ├─► StarMapLinkagePlanner（纯）   LCA / 段列表 / 每段 motion
   ├─► StarMapLinkage（纯）          时间曲线 / 对数插值
   └─► StarMapWaypoints（纯）        链 / 折叠 / 线段 / 起点段
   ▼
StarMapRig（适配：实体 / 资源） ◄── StarMapSandboxMesh（纯几何）
```

- 星图**不** import `autopilot`；`WarpLocation` / `WarpTarget` 是既有的只读领域值（现状不变）。
- 自动驾驶 / 飞控**不**知道星图存在；唯一的反向写仍是 `applyExternalLock`（锁定真值）。
- 组合根是唯一装配处；新增一种数据 = 快照加一个字段 + 组合根填一行。

## 4. 代价与让步

| 代价 | 说明 |
| --- | --- |
| 快照每帧多一次对象分配 | 5 个字段的不可变类，一次分配 / 帧，低于噪声 |
| 链变化时有一次 ~1 ms 的取景半径计算 | 只发生在锁定变化 / 抵达，不在每帧 |
| 握持期间的抵达不补播 | 规格 §7.2 拍板接受的代价，不加"松手补一段"的隐藏分支 |
| 阶段 A 不覆盖航线多航点 | 需要 G8 的航线格式变更，另开一轮；文档如实标注 |

## 5. 被否决的方案

| 方案 | 否决理由 |
| --- | --- |
| 星图直接持有 `RouteRunner` / `FlightSession` | 反向依赖 + 双写者；会话替换后悬空 |
| 每帧 `StateFlow` / `Flow` 推快照 | 60 Hz 高频数据走 Flow 要一帧一次调度与背压，帧内还要等收集；违反"帧内零等待" |
| 事件总线广播"抵达 / 锁定 / 链变化" | 用事件掩盖依赖，出问题时无法定位谁触发 |
| 把四段序列写进 `StarMapSandboxHost` | 只能在模拟器上验；纯函数层可以 JVM 钉住段列表与跳过条件 |
| 预生成四段 `StarMapMotion` | 取景半径依赖飞行中的飞船位置，预生成会用旧值 |
| 用 `delay()` 串段 | 平台帧率与负载会漂，时间不是同步机制（`modular-decoupling.mdc` §三） |

## 6. 验收（本阶段）

| 手段 | 判据 |
| --- | --- |
| JVM | 段列表：`r_now` 与 `r_out` 的 6 种组合 → 段序列（含跳过 / 合并）；LCA 三档；跨团取景上下限；起点段颜色只跟 `inTransit`；折叠阈值端点与单调性 |
| 编译 | `:app:compileDebugKotlin` + `starmap` 子集单测 0 失败 |
| 模拟器 | `starmap status` 读到 `序列=缩小/平移/取景`；`联动开始` 日志三段齐全；`航点=…段` 多一段（起点段） |
| 真机 | 手势方向符号与"握持吞事件"（模拟器无握持事件）—— 未验证，不许写成已验证 |

## 7. 自审记录（第一稿 → 第二稿）

| # | 第一稿的问题 | 修订 |
| --- | --- | --- |
| 1 | 计划在触发时一次性预生成 4 段 `StarMapMotion` | 改为"只预生成段列表，每段开始时现算"（D2）——取景半径依赖飞行中的飞船位置 |
| 2 | 握持只在"有手势增量"时才算，无位移的握持不会取消序列 | 增加 `setPlayerHolding`，握持即取消；并且**仍消费触发边沿**，避免松手补播（D6） |
| 3 | 起点段颜色另立"跃迁相位"判据 | 改为从 `ShipMarker` 派生（同源），并在纯层用 `tone` 枚举（D4） |
| 4 | 折叠阈值每帧现算 | 链变化时算一次并缓存，`layout` 收参数（D3/D5） |
| 5 | 把 G11 写成"在 `markerMeshStyle` 变化处加一条通知" | 不需要第二条通知链：`tone` 进 layout 值域后，`layout != built` 已经是同一个事件 |
| 6 | 段列表写成"四段固定" | 补上规格 §4 的三条跳过 / 合并条件，段可空 |
| 7 | 让星图从航线读 `bodyLabel` 反查星图 id | 否决：会与航线各自漂移（规格 §9.1）；G3 等 G8 把星图 id 存进航线 |
| 8 | 把"缩小到本系（103 AU）"算进本阶段 | 本阶段 LCA 到不了"同系不同天体"（相邻站必是容器），等 G7；判档裁决一并留给阶段 C |
| 9 | 起点段终点由外部算好再传进 `layout` | 终点依赖航点合并 / 折叠 / 边界裁剪的结果，必须与 `layout` 同一处算：只传 `shipOriginM` + `shipTone` |
| 10 | 起点段在"没有被瞄准的航点"时未定义 | 链为空 / `nextIndex < 0` ⇒ 不画起点段（没有终点），返回 `null`，不是画到屏幕边缘 |
