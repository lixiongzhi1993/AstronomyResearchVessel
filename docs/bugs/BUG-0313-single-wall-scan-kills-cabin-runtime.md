# BUG-0313：一次房间扫描只扫到门扇 → 整舱停摆（HUD 唤不出、平板抓不动、手部不采样）

| 项 | 值 |
| --- | --- |
| 首次记录 | 2026-12-08 |
| 最后更新 | 2026-12-08 |
| 状态 | **已修复 · 待真机复验**（因果链已由 05:11 手动 `room retry` 的 A/B 证实，冷启动自愈路径待验，见 §5） |
| 复现次数 | 1（2026-12-08 05:04 真机，玩家报「上一版平板抓握已经实现，当前版本无效，并且玩家HUD无法唤出」） |
| 影响模块 | `room/adapter`（`RoomScanSources.meshRoomScan` 的降级判据）· `tablet`（`PortholeEditorHost.sync` 的闸门 / 无墙态自愈）· `content`（`UniverseStage` 帧循环） |
| 回归锁 | `HostSurfaceRulesTest`（3 例：只有门 / 一面无标签墙 / 空扫描）+ `RoomScanSelfHealTest`（6 例：排期 / READY 清零 / SCANNING 不清零 / 次数用完停手 / 无权限不扫 / 退避封顶） |
| 相关文档 | 房间扫描四态见 `room/RoomScanStatus.kt`；BUG-0312 是本轮同批失败重试类缺陷 |

## 1. 现象（关键词优先，写用户原话）

> 玩家原话（2026-12-08 05:08）：
> **「上一版平板抓握已经实现，当前版本无效，并且玩家HUD无法唤出」**

| 关键词 | 说明 |
| --- | --- |
| 平板抓不动 / 握拳没反应 | `TABLET-GRAB` 一行都不出现（链路根本没跑） |
| HUD 唤不出 / 面板不出现 | `hud status`：`面板=0/4 屏展开`、四块全是 `无贴图 无内容` |
| `扫描=NO_WALL` | 平板首次组合打印的房间相位 |
| `没有可承载的墙，编辑器暂不启用` | `sync()` 在选墙分支提前 return |
| `扫到 1 面墙，但没有一面能装舷窗（门 / 窗 / 坡面不算墙）` | 失败理由原文 |
| `DOOR(mesh)` | 网格把这一场会话唯一扫到的竖面判成门扇 |

**可观察的行为**（2026-12-08 05:04 真机，pid 14815）：

- `MESH-SCAN: anchors=34 … walls=1`，唯一一面竖面是
  `wall@2.80,1.27,-1.64 n=(-0.99,-0.04,0.12) DOOR(mesh) 1.53x2.50 m`；
- `ROOM-SCAN: 相位=NO_WALL 墙=1 来源=sense://mesh-tracking`；
- `EDITOR-HOST: 没有可承载的墙，编辑器暂不启用`；
- 之后到 05:11:39 的 **约 7 分钟里**：**0 条** `CABIN-HAND`、**0 条** `EYE: 眼位更新为`、
  **0 条** `TABLET-GRAB`（同进程前一段 pid 17395 里这三类各有上千条 ⇒ 不是采样本身坏了），
  HUD 四块 `无贴图 无内容`；
- 玩家在 05:07:43 明显在操作（一串 `pointer Poke`），但应用侧的手势 / HUD 一条都没响应。

**不成立的行为**（用来排除误解）：

- 不是"手部追踪坏了"：同一进程里手动 `room retry` 转 READY 之后，
  05:12:42 `CABIN-HAND: 捏合 → 排入一次点击`、05:12:46 `CABIN-HAND: 握拳开始（抓握） · 左手`
  立刻出现 —— 手部数据源一直是好的，是**没人去采**；
- 不是"HUD 面板没建"：05:04:46 `HUD: 四面板就绪 已挂=4/4` —— 实体在，贴图与内容没生成；
- 不是"平板没挂上"：05:04:47 `TABLET: 设置平板已挂上 at Vector3(0.0, 1.52, -0.75)` —— 背板在，
  抓握判定没跑；
- 不是"这一版代码改坏了抓握"：本轮改动只碰了虚影包络 / 望远镜提示 / 重试节流，
  没有一条在 `TabletGrab` 的判定链路上（见 §3 根因 B）。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 真机（PICO Space Pro，无线 8020），同一间屋（地板 2.4–2.7 m 见方） |
| 前置 | 冷启动 / 重装后首次打开 Stage；开局玩家面朝门 |
| 步骤 | 1. 装包并启动 app<br>2. 进 Stage（无需任何操作）<br>3. 试握拳抓平板 / 做 HUD 手势 |
| 触发概率 | 取决于开局这一场会话的网格覆盖 —— 玩家面朝门时必现，面朝墙时不出现 |

## 3. 根因

**一句话**：房间扫描只跑一次、只看**这一场会话里看过的网格**；这次唯一一面竖面被语义判成
门扇（`DOOR` → 准入拒绝）⇒ `NO_WALL` ⇒ `sync()` 在选墙处提前 return ⇒
**飞行会话没建** ⇒ 组合根的帧循环 `if (editor.flight != null) advanceFlight(...)` 整段跳过 ⇒
HUD 内容 / 手部采样 / 平板抓握 / 座舱装配**全部不跑**。

- 根因 A（`room/adapter/RoomScanSources.kt:meshRoomScan`）：降级判据写的是
  `if (scan.walls.isNotEmpty()) return logMerge(scan)`。
  它问的是"网格有没有墙"，而 `sync()` 需要的是"有没有**能承载**的墙"
  （`HostSurfaceRules.WallPlane.rejection()` 拒绝 `DOOR` / `WINDOW` / >45° 坡面）。
  实测这一面 `DOOR(mesh)` 让 `walls=1` 而 `hostWalls=0`，**降级分支因此没触发**，
  平面检测（同一间屋、同一次会话里能给 5 面 `WALL`，见 §5）根本没被问。

- 根因 B（`tablet/PortholeEditorHost.kt:sync` → `content/UniverseStage.kt` 帧循环）：
  `sync()` 在 `wall == null` 时只写状态 + 打日志就 `return`，而**飞行会话、舷窗场景、
  舷窗编辑状态全在这段之后创建**；帧循环又用 `editor.flight != null` 当"要不要推进舱内"的开关。
  于是"没扫到能装窗的墙"这一个局部失败，被放大成"整舱运行时不启动"。
  这是**耦合缺陷**：HUD / 手部 / 平板抓握与"墙"没有任何几何关系（`sync()` 自己的注释也写着
  「窗外星空**不依赖任何一面墙**」）。

- 根因 C（产品行为）：房间扫描**只在启动时跑一次**（`UniverseStage` 的
  `LaunchedEffect(editor.roomScanRetryToken)`），失败态不会自己重试。
  玩家要走动到别的方向才有新网格，却没有任何机制触发第二次扫描 —— 失败态提示在平板里，
  而他这一刻连 HUD 都唤不出。

**为什么以前没发现**：04:45 那次会话同一间屋扫到的是另一面竖面
`wall@1.18,1.34,-2.30 n=(0.30,-0.00,0.95) WALL(mesh) 2.06x2.67 m`（`WALL` 语义、准入通过），
所以"扫到门"这条路径从未被走到过。这不是代码回归，是**一条从未被走到的降级分支写错了判据**。

## 4. 修复

| # | 改了什么 | 关键路径 |
| --- | --- | --- |
| 1 | 新增判据 `RoomScan.hasHostableWall()`（`hostWalls().isNotEmpty()`），降级条件从"有没有墙"改成"有没有**能承载**的墙"；日志区分"没有墙"与"有墙但一面都装不上" | `room/HostSurfaceRules.kt` · `room/adapter/RoomScanSources.kt` |
| 2 | 无墙态自愈：停在 `NO_WALL` 时按 6 s → 12 s → 18 s 退避自动重扫，最多 3 次；**只在 READY 时清零**；演示房间不动 | `tablet/RoomScanSelfHeal.kt`（新增，纯类 + 可注入时钟）· `tablet/PortholeEditorHost.tickRoomScanSelfHeal` |
| 3 | 自愈节拍挂在 `UniverseStage` 帧循环（`drainDebugCommands()` 之后）——**不能**放 `advanceFlight` 里，因为无墙时它整段不跑 | `content/UniverseStage.kt` |
| 4 | 常量与依据进 tuning 表（6 s / 30 s 封顶 / 3 次，均带实测理由） | `tablet/PortholeEditorHostTuning.kt` |
| 5 | 结构预算显式上调：`functions 530 → 531`（+1 函数），理由写进预算表 | `app/src/test/.../architecture/HostBudgetRules.kt` |

**不变式**：

> ① 只要房间里**存在**一面语义为墙皮（`WALL` / `UNKNOWN` / `NONE`）且倾角 ≤45° 的竖面，
> 网格扫描就必须把平面检测也问一遍；
> ② 房间相位停在 `NO_WALL` 时，最长 6 s 内必须有下一次扫描在跑，且最多自动跑 3 次；
> ③ 走到 `READY` 之后自愈计数必须清零（否则下一间屋的第一次重扫会被上一间屋的次数吃掉）。

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 真机日志（2026-12-08 05:04 冷启动，`verify-0504.log`） | `walls=1` 且该墙是 `DOOR(mesh)`；`相位=NO_WALL`；此后 3 分钟无 `CABIN-HAND` / `EYE` / `TABLET-GRAB`，HUD 四块 `无贴图 无内容` | `真机已验证`（现象） |
| 真机手动验证 A/B（05:11:39 `room retry`，旧包） | 同一进程、同一间屋：重扫时网格这次给 `walls=0`，旧判据因此降级到平面检测 → `5 WALL` → `相位=READY` → 3.5 s 内 `CABIN-HAND: 手部数据源已启动`、`HUD: 启动默认值 → 显示（四屏展开）`、四块贴图 `640x512`，05:11:56 起 `握拳开始`、05:17 起 `抓住平板（即时抓握）` | `真机已验证`（因果） |
| 修复后重装（`lastUpdateTime=05:20`）+ 冷启动 | 包已装、进程已起（`RES: 资源监视器已启动`），但玩家还没进 Stage（仍在 2D 首页 `SpaceTravelerMainWindow`） | `未验证` |
| JVM | `HostSurfaceRulesTest` 3 例 + `RoomScanSelfHealTest` 6 例；全量 `:app:testDebugUnitTest` 6061 例通过 | `已验证（JVM）` |

**未验证 / 未覆盖**：

- 「空间网格只覆盖这一场会话看过的区域」是**推断**（两次扫描锚点数 34 / 34，但竖面不同；
  平面检测有持久化数据）。没有做"同一开局朝向"的重放实验，所以 §9 把它列为待核实；
- 根因 B（无墙 ⇒ 整舱不跑）**只做了自愈，没有做解耦**：见 §9 第 1 条。

## 6. 复测清单（每次编译后）

```powershell
.\gradlew.bat :app:testDebugUnitTest --tests "com.spacetraveler.room.HostSurfaceRulesTest" --tests "com.spacetraveler.tablet.RoomScanSelfHealTest"
```

真机 / 日志判据（无法 JVM 化）：

```powershell
$adb = "docs\emulator\pico-sdk\platform-tools\adb.exe"
# 1) 冷启动后 15 s 内必须看到 READY（或一次"无墙态自愈 → 自动重扫"后转 READY）
& $adb -s 192.168.31.124:8020 logcat -d SpaceTraveler:I | Select-String "ROOM-SCAN|MESH-SCAN|自愈"
# 2) HUD 必须有内容（不能是"无内容"）
Invoke-WebRequest "http://127.0.0.1:8766/cmd?c=hud%20status" | Select-String "hud-1"
```

- 通过：`相位=READY`；`hud status` 四块各自带 `640x512` 与正文（不是 `无内容`）；
  出现握拳时 `CABIN-HAND: 握拳开始` 与 `TABLET-GRAB:` 至少一类日志。
- 失败：相位仍是 `NO_WALL` 且 40 s 内没有自愈日志 ⇒ 自愈没挂上帧循环。

## 7. 踩坑教训

1. **"有墙"与"有能装窗的墙"是两件事**：同一个词被两处用成两个判据，
   一处按 `walls`、一处按 `hostWalls()`，不匹配的分支就永远不会走。判据只能有一份。
2. **一个局部失败不该放大成整舱失败**：`sync()` 里"选不到承载墙"被写成了 `return`，
   而它后面的东西（飞行会话 / HUD / 手部 / 平板）与墙无关。凡是在 `return` 之前的
   那一段逻辑，都要问一句"它真的需要这个前置吗"。
3. **一次性扫描 + 失败态自愈提示在看不见的地方 = 没有恢复路径**：失败态 UI 在平板里，
   而玩家此刻正好看不到任何 UI。自愈必须由帧循环负责，不能指望玩家点按钮。
4. **不要用"上一版是好的"推代码回归**：先对日志。本次两版代码在抓握链路上完全一致，
   差异在**房间扫描的结果**；只看 diff 会查很久。

**如果只能留一句**：房间扫描失败时，要么换个来源再扫一次，要么别让整舱陪葬。

## 8. 复现历史

| # | 日期 | 环境 | 触发条件 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-08 05:04 | 真机（重装后冷启动） | 开局唯一竖面被网格判成 `DOOR`，`walls=1` 但 `hostWalls=0`，降级不触发 | —（首次） | — |

## 9. 未决 / 边界

1. **根因 B 未解耦（P1，结构性）**：当前只做了"自愈重扫"，没有把
   「飞行会话 / HUD / 手部 / 平板」从"必须有可承载墙"里解出来。
   如果玩家真的在一间没有可装窗墙面的屋子里（玻璃幕墙 / 户外 / 网格损坏），
   3 次自愈之后仍然是整舱停摆。正确做法是把 `sync()` 拆成
   「天空 + 飞行会话（不需要墙）」与「舷窗场景（需要墙）」两段，
   后者缺席时 HUD 与抓握照常。这是一次对 26 k 行组合根的结构改动，
   必须先按 `modular-decoupling.mdc` 的"删除某个功能模块时其他模块不需要改"验一遍再动。
2. **网格的空间覆盖范围待核实**：本次推断"网格只覆盖这一场会话看过的区域"，
   证据是两次扫描锚点数相同但竖面不同（`WALL` → `DOOR`）。要么用同一开局朝向重放两次，
   要么在 `sense` 文档里找到明确说法后再写进知识库；现在只按"未核实"对待。
3. **平面检测的语义过滤偏窄**：`RoomScan.fromSense` 只认 `SemanticLabelType.WALL`。
   如果真机上某间屋的墙被标成 `UNKNOWN`，平面这条兜底路径会给出 0 面墙 ——
   届时又会落到"无墙"。这一条没有实测样本，先记录不改。
