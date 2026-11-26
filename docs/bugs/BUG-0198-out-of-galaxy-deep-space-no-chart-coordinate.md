# BUG-0198：飞出星系盘（团外深空）之后回不了家，存档也不再更新

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-11-25 |
| 最后更新 | 2026-11-25 |
| 状态 | 观察中（判定为玩家可达；修复未实现，待口径） |
| 复现次数 | 1 |
| 影响模块 | `navigation`（星图坐标 / 返航目标）、`tablet`（飞行存档）、`flight`（层级越界） |
| 回归锁 | 无（组合根时序 + 存档）；复测判据见 §6 |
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

## 9. 未决 / 边界

- 方案拍板后才能动 `docs/design/`；本轮只登记缺口。
- 与 [BUG-0197](BUG-0197-route-descent-timeout-skips-waypoint.md) 无关（那条是地表接近的时序），同一轮会话里先后出现。
