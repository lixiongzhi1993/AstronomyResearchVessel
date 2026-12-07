# BUG-0198：飞出星系盘（团外深空）之后回不了家，存档也不再更新

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-25 |
| 最后更新 | 2026-12-05 |
| 状态 | 已修复（模拟器已验证；真机未验） |
| 复现次数 | 2 |
| 影响模块 | `navigation`（星图坐标 / 返航目标）、`tablet`（飞行存档）、`flight`（层级越界） |
| 回归锁 | `IntergalacticAnchorTest`（6 条）、`FlightSessionIntergalacticVoidTest`（6 条） |
| 相关文档 | [修改报告](../changes/2026-11-25-out-of-galaxy-deep-space-coordinate.md)；`FlightSession.crossGalaxyBoundary` / `StarMapTargets.positionOfLocation` / `HomeReturnTargets` |

## 1. 现象（关键词优先）

| 关键词 | 说明 |
| --- | --- |
| `FLIGHT-SAVE: 跳过写盘（星图无坐标）` | 存档跳过那一行 |
| `层级 - / - / -` / `层级 - / - / Sol` | 日志里被跳过时的层级串 |
| `target find Sol` / `target find Milky` 查不到（星图 id） | 玩家可见结果之一（注意 `target find 太阳` 仍能命中"本系天体"，见下） |
| `团外深空` / `crossGalaxyBoundary` / `hasLeftDisk` / `positionOfLocation` | 代码里的判据名 |
| `SKY-PROFILE: … 虚空档（盘外边界） 所在=团外深空 团成员星系=0` | 同一帧的剖面行 |

**可观察的行为**：

- 在银河系里一直往外飞（或 `galaxy boundary cross`），越过盘外边界后层级变成 `团外深空`（`galaxyId` / `systemId` 都为 `null`，默认开局的 `clusterId` 也是 `null`）；
- 此后每 3 s 的定时写盘都打一行 `FLIGHT-SAVE: 跳过写盘（星图无坐标）—— 层级 …，保留上一次可解析的存档`；
- 返航目标（银河系 / 太阳系）不再被登记：`target find Sol`、`target find Milky` 查不到；
  但 `target find 太阳` **仍能找到"本系天体"里的那颗太阳**（越界时系统层实体还留着，见 §3 根因 D），
  它只是"当前位置附近的那颗恒星"，不是返航目标；
- 重启游戏会回到**上一次可解析的位置**（实测：越界后 `force-stop` + 重开，写盘行回到
  `地址=- / galaxy:Milky Way / Sol`、系内 `(0, 70, −70) AU`，即越界时那一点）。

**不成立的行为**（用来排除误解）：

- 不是"星表没读到"：同一时刻 `target find PGC` 能列出 8 000 个星图目标；
- 不是"剖面没切"：`SKY-PROFILE` 明确报了 `母星系档 -> 虚空档（盘外边界） 所在=团外深空`，星点层也按虚空档关闭；
- 不是"调试指令特有"：越界判定在组合根每帧跑（`GalacticOdometry.hasLeftDisk()`），产品路径同样会触发；
- 不是"整个目标搜索都坏了"：`target find` 的星图部分仍在工作，丢的只是**返航那一对**
  （`Sol` / `Milky Way` 两项从 8 002 掉到 8 000）。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 模拟器 `emulator-5554`（Emulator 6.2.1 / Spatial SDK BOM 6.2.8） |
| 前置 | 默认开局（`clusterId=-` / `galaxy:Milky Way` / `Sol`），`log on` |
| 步骤 | 1. `galaxy boundary cross`（等价于玩家一直往外飞越盘）→ 2. 等 10 s → 3. 看 `FLIGHT-SAVE` 行 → 4. `target find Sol` / `target find 太阳` → 5. `force-stop` + 重开 → 6. 看写盘行与 `status` |
| 触发概率 | 必现（只要 `galaxyId` 变 `null` 且 `clusterId` 也为 `null`） |

## 3. 根因

**一句话**：全局坐标只对"在一个星系里"定义过；`WarpLocation` 掉到团外深空之后没有任何坐标可用，而存档与返航目标都要求坐标。

- 根因 A（`starmap/StarMapTargets.positionOfLocation`）：`galaxyId == null` ⇒ 返回 `null`。这是唯一入口，调用方没有第二套坐标。
- 根因 B（`tablet/PortholeEditorHost.writeFlightSave`）：`chartPosition == null` 且 `address.galaxyId != HomeGalaxy.ID` ⇒ `skipSave("星图无坐标")`。默认开局的 `crossGalaxyBoundary` 只保留 `clusterId`，而它本来就是 `null` ⇒ 三条兜底全不成立。
- 根因 C（`refreshReturnTargetsAfterTargetingBuild` / `updateHomeReturnTargets`）：返航目标只在"写盘成功"与"目标表重建"两处更新，两处都要坐标；越界后两者都进不去 ⇒ `HomeReturnTargets` 既不登记动态对，也没有静态那一份（星图目标表里没有 `Sol` / `Milky Way` 这两项，实测条目数 8 002 → 8 000）。
- 根因 D（现象的一半，不是返航缺失的原因）：`crossGalaxyBoundary` 只清层级、没有拆系统层实体，
  所以越界后 `status` 仍报 `天体=15`、`target find 太阳` 仍能命中"本系天体"里的太阳。
  它不影响"回家"能力（那颗太阳不是返航目标），但会让"回不了家"看起来像"太阳明明在"。
- 三条根因**各自造成一部分现象**：A 是共同前置；B 造成"存档停在旧位置"；C 造成"没有返航目标"。

**为什么以前没发现**：越界只在"一直往外飞"时才发生，之前所有端到端用例都从行星系 / 到站点出发；日志里那行 `跳过写盘` 被当成"保护性设计"而没有追问"那玩家怎么回家"。

## 4. 修复

未修。方案与代价见[修改报告 §2](../changes/2026-11-25-out-of-galaxy-deep-space-coordinate.md)（A 只修导航 / **B 建议**：给团外深空一个可算的全局坐标 / C 越界不出星系）。

**不变式**（修好后必须成立）：

> 无论飞船在哪个层级（包括团外深空），① 存档都能写出一份**重启后可恢复**的位置；
> ② 非母星系位置一定有可锁定的返航目标对（银河系 + 太阳系）。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器 · 越界那一帧 | `GALAXY-BOUNDARY: 调试强制越界 星系=galaxy:Milky Way → 层级=团外深空` + `SKY-PROFILE: … 所在=团外深空 团成员星系=0`；0.26 s 后 `FLIGHT-SAVE: 跳过写盘（星图无坐标）—— 层级 - / - / -`（22:53:06.148 → .407） | `模拟器已验证` |
| 模拟器 · 目标搜索 | 越界后 `target find Sol` / `target find Milky` 均"未找到"（星图目标 8 000）；`target find 太阳` 仍命中"本系天体"（`天体=15`）—— 与根因 D 一致 | `模拟器已验证` |
| 模拟器 · 重启回到旧位置 | 越界后推进 12 s（`SUPERCRUISE`）再 `force-stop` + 带 `OPEN_STAGE` 重开：写盘行回到 `地址=- / galaxy:Milky Way / Sol 全局=(0,0,0) 系内=(0, 70, −70)AU`，即越界那一刻的存档；`target find Sol` 依旧查不到（在母星系内本来就不登记返航对） | `模拟器已验证` |
| 真机 | — | `未验证` |

**未验证的部分**：真机；方案 B 落地后的坐标连续性；"从母星系出发、纯手飞越盘"这条真实操作路径（本轮用 `galaxy boundary cross`，它走的是同一个 `crossGalaxyBoundary` 入口）。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest
```

日志 / 人工判据（修好后）：

- 越盘后 `FLIGHT-SAVE` **不再出现** `跳过写盘（星图无坐标）`；
- `target find Sol` 能在团外深空找到 `Sol`（星图 id，不是本系那颗），`target lock Sol` 能锁上；
- 越盘后立刻杀进程重启，恢复位置与越盘时一致（差值在一帧位移内）。

## 7. 踩坑教训

1. **"跳过写盘"是一种保护，但保护不等于可用**：保留旧存档避免了坏存档，代价是玩家进度与返航能力一起丢了，必须同时给出"那这条路怎么走"。
2. **坐标定义缺失会以"三个无关的小现象"出现**（存档跳过、返航目标空、星图没有我的位置），根因只有一个。
3. 判定"调试特有还是玩家可达"必须看**触发者**（这里触发者是组合根每帧的里程判据），不能看"我平时怎么进入这个状态"。

**如果只能留一句**：凡是"没有坐标就不做"的分支，都要回答"那玩家怎么回去"。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-11-25 | 模拟器 | 银河系内 `galaxy boundary cross` → 团外深空 | —（首次） | — |
| 2 | 2026-12-05 | 模拟器 | 实现 B1 后首次实测：越界写盘写成 `全局=(0,0,0)`（母星系在原点） | 上一轮只登记缺口、没写代码，没有任何锁 | 这次是**修复过程中**暴露的新形态：存档能写了，但坐标是 0 ⇒ 重启仍被当坏数据丢掉（见 §11.3 D2） |
| 3 | 2026-12-06 | 模拟器 | 全功能测试 D9：锁定 11 Mly 外的星系团 → 满杆升到团跃迁 → 半路把杆拉回 0（逐档降档 → 半路退出到团外深空）→ 写盘 `地址=- / - / - 全局=(0.000, 0.000, -0.000) ly`，重启必被 `resolveRestoredVoidScene` 判坏数据 | D2 的修复只补在**组合根**（`voidAnchorOf` 的盘外半径 + 航向兜底），会话里两条入口仍直接收下游给的锚点；本轮退出发生在一个 `galaxyId = null` 的层级上（上一轮测试留下的团外深空 → `land` 调试摆位只补 `systemId`），`voidAnchorOf` 在 `galaxyId == null` 时**原样返回**星图坐标 = 原点 ⇒ 零锚点被装进会话 | 入口不同（跃迁半路退出，不是平飞越界），但毒化形态相同：**会话不校验"锚点在原点"**。这次改成会话侧统一把关（`usableVoidAnchor`），两条入口共用同一把锁 |

## 9. 未决 / 边界

- 方案拍板后才能动 `docs/design/`；本轮只登记缺口。
- 与 [BUG-0197](BUG-0197-route-descent-timeout-skips-waypoint.md) 无关（那条是地表接近的时序），同一轮会话里先后出现。

## 10. 方案复核（2026-12-05，代码现状核对）

三周过去，代码有变动，先把"报告的结论还成立吗"逐条核了一遍：

| 报告里的说法 | 2026-12-05 现状 | 结论 |
| --- | --- | --- |
| `writeFlightSave` 在星图无坐标时跳过 | 仍在：`PortholeEditorHost.writeFlightSave` 的 `?: return skipSave("星图无坐标", …)` | 成立 |
| `crossGalaxyBoundary()` 只掉星系一级 | 仍在：`FlightSession.kt:230` `location = WarpLocation(clusterId = location.clusterId)` | 成立 |
| 越界会清掉里程 | 仍在：同函数 `travelledLightYears = 0.0` | 成立，且是方案 B 的前置障碍 |
| 存档格式能不能表达"三级全空" | **能**：`FlightSaveCodec` 三级 id 用 `-` 占位，`xLy/yLy/zLy` 独立成行，与层级无关 | 方案 B **不需要改存档格式** |
| 恢复侧能不能还原"三级全空" | **不能**：`resolveRestoredFlightScene` 首行 `if (systemId == null) return null` ⇒ 走默认开局（太阳系） | 方案 B 需要新增恢复分支 |
| 团外深空的天空是否已有 | **已有**：`SkyProfile.VOID`（纯黑底 + 团成员星系 + 深空层增亮）；但 `clusterId == null` 时"团成员星系"返回空列表 | B1 不需要新做星空，能还原"位置对 + 窗外与越界时一致" |
| `UniversalPosition` 是否够用 | 是：Double / 光年 / 原点银河系中心，且 ADR-0003 §2.1 已承认"星际空间没有所属星系" | 缺的只是"谁在越界后继续累加" |
| 新增的 `AuthoredSystemPositions` | 手写行星系优先于星图解析（`remnant:*` 防误判） | 返航目标可用它当"最后可解析坐标"的候选 |

### 三个方案的现状化版本

| 方案 | 具体做法 | 改动面 | 代价 | 缺口 |
| --- | --- | --- | --- | --- |
| **A 最小** | 只在 `writeFlightSave` 的 `skipSave("星图无坐标")` 之前，用最后一次可解析的 `positionLy`（`lastWrittenSave` 或 `AuthoredSystemPositions`）反向登记 `HomeReturnTargets` | `PortholeEditorHost` 一处 + 单测 | **约 1 h** | 存档仍不更新，重启回到越界前（可能几十分钟前）；"团外停留"期间位置信息整体丢失 |
| **B1 推荐** | ① 越界那一刻由组合根算出 **anchor**（最后可解析 `positionLy`）传给 `crossGalaxyBoundary(anchor)`；② 新增"盘外航程"字段（**不复用** `travelledLightYears`，它是"当前星系内里程"）：每帧 `travel += speed × dt`，`positionLy = anchor + 船头方向 × travel`；③ 写盘不再跳过（三级全空 + `positionLy` 有效）；④ 恢复侧新增分支：`systemId == null` 且 `positionLy` 有限 ⇒ 用 `VOID` 档还原（位置 + 船头姿态），不还原天体；⑤ 返航目标按 `positionLy` 反向指向原点 | `FlightSession`（anchor + 盘外航程）/ `PortholeEditorHost`（写盘 + 恢复分支 + 返航登记）/ 单测 | **约半天** | 团外深空里"附近有哪些星系"仍是空（`SkyProfile.VOID` 的空列表）—— 属 B2，不在本轮 |
| **C 产品收敛** | 不让长期停留：越界即自动掉头 / 把 `hasLeftDisk` 半径扩到飞不到 | `GalacticOdometry` 一处 | **约 1 h** | 取消"飞出银河"这个体验；而它正是需求 1b 离别动画的触发条件，属改设计而非修缺陷 |

**建议 B1**：A 只是把失败延后到重启（玩家能回家但存档丢）；C 是取消功能。B1 的四段都能落成可断言句子，
且**不需要改存档格式**、**不需要新做团外星空**，是本轮"功能完整性"里最实的一块。
B2（团外深空按坐标渲染邻近星系）单独排期，属模拟扩展而不是缺陷。

### B1 的两个设计约束（拍板后直接照这个做）

1. **`FlightSession` 不碰星图**：anchor 由组合根算好后作为参数传入（`crossGalaxyBoundary(anchorPositionLy)`），
   与现有"判定在组合根、层级变更在会话"的分工一致；会话内只做"anchor + 盘外航程 × 船头方向"的纯算术。
2. **盘内里程与盘外航程是两个量**：`travelledLightYears` 继续表示"当前星系内里程"（越界清零，语义不变），
   新增 `voidTravelledLightYears` 只在越界后累加，回到星系内时清零。两个量各自的写者是 `FlightSession`，
   组合根只读 —— 避免出现"两个模块都能写同一份里程"。

## 11. 实现与验证（2026-12-05，按 B1 落地）

### 11.1 落地的代码

| 位置 | 新增 / 改动 | 作用 |
| --- | --- | --- |
| `math/IntergalacticOffset.kt` | 新增 | 团外位移的**向量**累加（`advancedBy(方向, 光年)`）。不用"标量里程 × 当前船头"：转向后那样算会把走过的折线抹平 |
| `galaxy/IntergalacticAnchor.kt` | 新增 | 把越界那一刻的可解析位置**缩放到盘外半径**；位置在原点（母星系）时按航向补半径（见 §11.3 D2） |
| `warp/WarpTargeting.kt` | `WarpLocation.isIntergalacticVoid` | 三级全空的唯一判据。`galaxyId == null` **不能**当判据：团内虚空的 `galaxyId` 也是 `null` |
| `flight/FlightSession.kt` | 构造注入 `chartPositionLyOf`；`crossGalaxyBoundary(anchorLy?)`；`exitWarpToVoid` 补锚点；`accumulateOdometer` 累加 `voidOffset`；`intergalacticPositionLy()` / `restoreIntergalacticAnchor()` / `isInIntergalacticVoid` | 两条越界入口（平飞越界 / 跃迁半路退出）都在**清层级之前**取一次锚点；会话内只做纯算术，不碰星图 |
| `tablet/PortholeEditorHost.kt` | `voidAnchorOf(location, heading)`；`chartPositionLyOf(location)`；`resolveRestoredVoidScene` / `applyRestoredVoidScene`；`teardownSystemScene`；`writeFlightSave` 增加团外坐标兜底 | 单一坐标来源 + 读档还原 + 拆场共用 |

### 11.2 关掉的两个入口

1. **平飞越界**：`advanceGalaxyBoundary` 判 `hasLeftDisk()` → 用**越界那一刻的半径**（`rawRadiusKpc`）算锚点 → `crossGalaxyBoundary(anchor)`。
2. **跃迁半路退出**：`exitWarpToVoid` 按掉档后的目标层级判断，若落到三级全空则同样取一次锚点（此时还查得到星图坐标）。

两者共用 `voidAnchorOf`，避免"判越界的半径"与"算锚点的半径"两套口径。

### 11.3 落地时抓到的两个新缺陷（都已修）

#### D1：团内虚空存档被当成团外深空还原

- **形态**：旧存档 `chart:group/95594 / - / -`（团内虚空，有 `clusterId`）被 `resolveRestoredVoidScene` 判成"团外深空"，
  于是 `teardownSystemScene` 拆掉太阳系、`applyRestoredVoidScene` 装 VOID 档 —— 层级明明还在团里，窗外却只剩深空。
- **根因**：判据只写了 `systemId == null`，没有区分"有 clusterId 的团内虚空"。
- **修复**：改为 `BodyAddress.isEmpty`（三级全空）才走这条分支。日志实测已验证（`SAVE: 找到团外深空存档 地址=- / - / -`）。
- **不变式**：**只有三级全空的存档才允许拆世界层**。

#### D2：母星系在原点 ⇒ 锚点被算成 0 ⇒ 存档写成"在银心"

- **形态**：越界后 `FLIGHT-SAVE: 已写盘（层级变化）地址=- / - / - 全局=(0.000, 0.000, 0.000) ly`。
  重启时 `resolveRestoredVoidScene` 按"距原点 1 ly 内 = 坏数据"丢掉，回到默认开局 —— 越界位移全丢，和修之前一样。
- **根因**：母星系的星图坐标**就是原点**（`chartPositionLyOf` 对 `Sol` 返回 `UniversalPosition.ORIGIN`），
  `IntergalacticAnchor.of` 在"半径 ≤ 1 ly"时原样返回 ⇒ 锚点 = 0。缩放在原点处没有径向分量可用。
- **修复**：`IntergalacticAnchor.of(..., fallbackDirection)` 在基线落在原点时改用**航向 × 边界半径**；
  `voidAnchorOf` 统一给两条入口传当前船头。方向为零向量时仍原样返回（不编方向）。
- **踩坑**：第一版把"方向长度"与 `ORIGIN_TOLERANCE_LY`（光年）比较，单位向量长度 1.0 ≤ 1 ly ⇒ 永远补不上；
  由单测 `母星系在原点时按航向补边界半径` 抓到，已改为独立的 `MIN_DIRECTION_LENGTH = 1e-6`。

### 11.4 验证（模拟器 `emulator-5554`）

| # | 手段 | 结果 | 档位 |
| --- | --- | --- | --- |
| 1 | 清 `flight_save.xml` → 默认开局（`- / galaxy:Milky Way / Sol`）→ `galaxy boundary cross` | `GALAXY-BOUNDARY: 调试强制越界 … → 层级=团外深空`；`SKY-PROFILE: 母星系档 -> 虚空档（盘外边界）` | `模拟器已验证` |
| 2 | 同一帧看写盘 | `FLIGHT-SAVE: 已写盘（层级变化）地址=- / - / - 全局=(0.000, -41581.015, -41581.019) ly`；\|r\|=58 804 ly = 18.03 kpc × 3261.56，方向 = 船头 (0, −0.707, −0.707) | `模拟器已验证` |
| 3 | `force-stop` + 重开 + 进入场景 | `SAVE: 找到团外深空存档 … → 可还原` → `OPENING: Sol`（兜底）→ `SAVE: 已还原团外深空 全局=(0.000, -41581.015, -41581.019) ly 距离银心=58804.4 ly` → `SKY-PROFILE: 已应用虚空档` | `模拟器已验证` |
| 4 | 还原后再看写盘 | `FLIGHT-SAVE: 已写盘（层级变化）地址=- / - / - 全局=(…58804 ly…)`，不再出现 `跳过写盘（星图无坐标）` | `模拟器已验证` |
| 5 | 返航目标登记 | `target find Milky` → `Milky Way（星系，id=galaxy:Milky Way）`；`target angle Milky` → `距离=59 千 ly`；`target lock "galaxy:Milky Way"` 成功 | `模拟器已验证` |
| 6 | 团内虚空不被误判 | 旧存档 `chart:group/95594 / - / -` 不再走团外分支（日志 `地址=- / - / -` 才算命中） | `模拟器已验证`（日志判据） |
| 7 | 真机 | — | `未验证` |

### 11.5 复测清单（每次编译后）

1. `.\gradlew.bat :app:testDebugUnitTest` —— 基线 5 496 条（586 套，含本轮新增 20 条），
   期望 `0 失败 / 1 跳过`。
2. 单测锁：`IntergalacticAnchorTest`（半径 = 越界半径 / 原点按航向补半径 / 零向量不编方向）、
   `FlightSessionIntergalacticVoidTest`（带锚点 / 不带锚点 / 团内虚空 / 回到星系内 / 读档装回 / 重复越界幂等）。
3. 模拟器：清存档 → `galaxy boundary cross` → 写盘行有非零坐标 → `force-stop` 重开 → `SAVE: 已还原团外深空`。

### 11.6 这次没覆盖的

- **团外深空里"附近有哪些星系"**：`SkyProfile.VOID` 的团成员列表在 `clusterId == null` 时为空。属 B2，不是缺陷。
- **团内虚空 / 星系内（有 clusterId / galaxyId、无 systemId）的存档还原**：本轮只关掉"误判成团外深空"这条路，
  它们目前仍退默认开局。这是**同源但独立**的缺口，需要一个"层级有上层、没有行星系"的还原分支，另记缺陷。
- **切向飞出的锚点误差**：`IntergalacticAnchor` 只按半径缩放，切向分量丢了（见该文件「已知偏差」）。
- **真机**：全部 `未验证`。

## 12. 第三次复现（2026-12-06）：会话不校验"锚点在原点"

### 12.1 现象

全功能测试 D9（跃迁半路拉杆落虚空）之后，写盘行：

```
FLIGHT-SAVE: 已写盘（层级变化）地址=- / - / - 全局=(0.000, 0.000, -0.000) ly 系内=(0,0,0)AU
```

存档文件里 `xLy/yLy/zLy ≈ 1e-13`，读档时 `resolveRestoredVoidScene` 按 `|r| < 1 ly` 判坏数据
⇒ 重启回默认开局，越界位移全丢。**现象与 D2 相同，触发入口不同**。

### 12.2 触发条件（可复现）

1. 上一轮测试把船留在团外深空（`location` 三级全空）；
2. `land 150` 调试摆位只补 `systemId`（`forceLocationForDebug(location.copy(systemId = …))`），
   于是层级是"恒星系旁"但 `galaxyId = null`；
3. 锁定 11 Mly 外的团 → 满杆升到团跃迁 → 半路 `lever 0` → 逐档降档 → `exitWarpToVoid` 落到团外深空。

### 12.3 根因

`voidAnchorOf(location, heading)` 的第一条守卫是 `location.galaxyId ?: return base`：
**没有 galaxyId 时原样返回星图坐标**（母星系 = 原点），既不做盘外半径缩放，也不做航向兜底。
`exitWarpToVoid` 把这个 0 直接装成 `voidAnchorLy`，写盘随即把 0 落盘。

D2 那次的修复只补在组合根（`voidAnchorOf` 的半径 + 航向兜底），**会话侧没有任何校验**：
"锚点必须是一处团外深空点"这条不变式没有落成代码，任何下游给出 0 都会被照单全收。

### 12.4 修复

`FlightSession.usableVoidAnchor(candidate)`：非有限或落在原点容差内 → `null`（不装）。
两条入口（`crossGalaxyBoundary` / `exitWarpToVoid`）共用这一个把关点。
不装的后果只是"没有团外坐标"：写盘跳过、保留上一份好存档 —— 比写一份读不回来的好。

**不变式**：`voidAnchorLy != null` ⇒ `isFinite && !isAtOrigin()`。

### 12.5 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 单测 `FlightSessionIntergalacticVoidTest`（新增「锚点落在原点时不装」「锚点非有限时不装」） | 两条新用例通过 | JVM |
| 模拟器：按 §12.2 复现后写盘 | 修复后该场景 `FLIGHT-SAVE: 跳过写盘（星图无坐标）`，不再出现 `全局=(0,0,0)` | `模拟器已验证` |
| 模拟器：从母星系（`galaxyId` 齐全）真实跃迁半路退出 | 写盘为非零坐标（见 D9 记录） | `模拟器已验证` |

