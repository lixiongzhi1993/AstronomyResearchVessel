# 修改报告：房间扫描四态 + 重试 + 演示房间（缺口 #3）

- 日期：2026-11-23
- 触发：执行缺口补全计划 `P3-C2`（审查 §二 #3「`room` 扫描无降级」）
- 影响面：设计（交互失败态）· 代码（`room` / `tablet` / `window.pages` / `debug.command` / `content`）

---

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计 · 状态模型 | 隐含的"还没扫到"一种态：`state == null` 时平板只显示「正在扫描房间…」 | 显式四态 `RoomScanPhase`（`SCANNING` / `READY` / `NO_WALL` / `NO_PERMISSION`），失败态带 `detail` 理由 | 审查 §二 #3；`docs/review/module-gap-audit-2026-11-22.md:70` |
| 2 | 设计 · 恢复出口 | 无。失败后只能重启应用碰运气 | 失败态（`NO_WALL` / `NO_PERMISSION`）给「重新扫描」与「使用演示房间」两个出口 | 同上；[`first-principles.mdc`](../../.cursor/rules/first-principles.mdc) 原则 3 |
| 3 | 设计 · 降级房间 | 无替代房间 | 程序生成 **6.0 × 5.2 × 2.6 m** 演示房间（4 墙 + 地板 + 天花板，居中于 Stage 原点），来源 `demo://fixed-room` | 让"房间用不了"时仍能看到编辑界面 |
| 4 | 设计 · 存档隔离 | — | 演示房间 **不读也不写**舷窗存档；退出演示房间（真扫成功 / 重扫）时丢弃演示窗并按存档恢复真实布置 | 避免用演示几何覆盖玩家的真实布置 |
| 5 | 代码 · 适配层契约 | `loadRoomScan(...): RoomScan`（失败返回空 `RoomScan`，无法区分无权限 / 无墙） | `loadRoomScan(...): RoomScanOutcome`（`status` + 可空 `scan`）；权限被拒 ⇒ `denied`，零墙 ⇒ `noWall` | 失败原因必须能传到平板，否则说不清"该给权限还是该重扫" |
| 6 | 代码 · 重试机制 | 无 | `roomScanRetryToken: Int` 递增；`UniverseStage` 的 `LaunchedEffect(token)` 重跑扫描。**不用回调、不用可变 Job** | 协程生命周期跟 Stage 走，重试 = 重跑同一个 effect |
| 7 | 代码 · 过渡页文案 | 文案写死在 `PortholeScanGate` 的 `when` 里 | 抽成纯函数 `scanGateCopy(status)`（标题 / 说明 / 出口列表），Compose 只负责画 | 让"失败态有没有按钮"成为 JVM 可断言的性质 |
| 8 | 代码 · 调试指令 | 无 `room` 指令 | `room status`（四态读数 + 过渡页标题 + 出口）/ `room retry` / `room demo`；`help` 已登记三条 | 模拟器点不到 3D 面板按钮，需要有等价入口取证 |
| 9 | 代码 · 落盘回执 | 演示房间点落盘只打 `结果=失败`，读起来像出了 bug | `舷窗落盘 · 跳过 —— 演示房间不写存档（窗=N）` | 失败与"有意不写"必须能区分 |

---

## 2. 每条变更的展开

### 2.1 四态模型的判据

| 态 | 什么时候进 | 可观察行为 |
| --- | --- | --- |
| `SCANNING` | 启动 / 玩家点「重新扫描」 | 平板「正在扫描房间…」，无按钮（扫描自带超时，必然收敛） |
| `READY` | 扫到至少一面墙，且 `sync()` 选出了能承载当前窗尺寸的墙 | 舷窗编辑界面（过渡页不再出现） |
| `NO_WALL` | ① `scan.walls` 为空；或 ② 有墙但 `bestWall(...)` 返回 null（墙太矮 / 太窄） | 标题「没有找到可用的墙面」+ `detail`（含墙数与所需窗尺寸）+ 两个出口 |
| `NO_PERMISSION` | `awaitSpatialDataPermission` 失败（10 s 内未授权） | 标题「缺少空间数据权限」+ `detail` + 两个出口 |

**原来的设计**：`PortholeEditorHost.state == null` 被当作"正在扫描"，而 `supplyRoom` 在零墙时直接
`return`，`state` 永远为 null ⇒「正在扫描房间…」永久显示（审查原文：`room/adapter/RoomScanSources.kt`
零墙分支 + `tablet/PortholeEditorHost.kt` 的 `state == null` 渲染）。

**为什么这样分**：修法完全不同 —— 无权限要玩家去系统里允许权限；无墙要换房间或重扫；
"有墙但放不下窗"要在墙与窗尺寸之间取舍。混成一个"扫描中"等于把三种不同修法藏起来。

### 2.2 重试为什么用令牌而不是回调

`retryRoomScan()` 只做两件事：状态立刻打回 `SCANNING`、令牌 +1。
`UniverseStage` 的 `LaunchedEffect(editor.roomScanRetryToken)` 以令牌为 key，key 变化即取消旧协程、
重跑 `loadRoomScan`。这样做的好处：

- 扫描协程的生命周期仍然跟着 Stage（`DisposableEffect` 里 `onDispose { editor.dispose() }`），
  不需要在 `PortholeEditorHost` 里持有一个可变的 `Job`；
- 重复点击天然幂等（`SCANNING` 时 `retryRoomScan()` 直接忽略并打日志）；
- 不阻塞 UI：没有任何 `runBlocking` / `join`。

### 2.3 演示房间的几何与"不该被当成真实房间"的标记

- 尺寸 **6.0（X）× 5.2（Z）× 2.6 m（Y）**，居中于 Stage 原点；前墙 `Z = −2.6 m`（法线 +Z）、
  后墙 `Z = +2.6 m`、左墙 `X = −3.0 m`、右墙 `X = +3.0 m`、地板 `Y = 0`、天花板 `Y = 2.6`。
- 尺寸取整到 0.1 m 是刻意的：`noseWall()` 靠面积与法线挑"船头那面墙"，**同尺寸的四面墙**里
  必须由法线规则选出一个确定结果，测试锁住"选到前墙"。
- 来源固定为 `demo://fixed-room`，并暴露 `RoomScan.isDemoRoom`：日志、读数、存档闸门都靠这个
  标识判断"这不是玩家的房间"。

### 2.4 存档隔离的三条规则

1. 进演示房间前，把注册表里的真实窗**整批移出**（`registry.restore(emptyList(), nextId)`），
   并重置 `portholeRestoreAttempted`，让"恢复存档"的闸门在退出演示房间时重新打开；
2. `writePortholes()` 在 `usingDemoRoom == true` 时**拒绝落盘**（`porthole save` 回执写"跳过"）；
3. 真扫成功（`realReady`）时：丢弃演示窗 ⇒ `usingDemoRoom = false` ⇒ 按存档恢复真实布置。

**不变式**：演示房间期间的任何编辑都不会出现在磁盘上；退出后注册表内容与进入前一致
（若此前已有存档）或回到默认布置（若此前没有存档）。

### 2.5 过渡页文案抽成纯函数

`scanGateCopy(status): ScanGateCopy`（标题 / 说明 / `List<ScanGateAction>`）。
`PortholeScanGate` 遍历 `actions` 渲染按钮，`room status` 也用同一个函数把"此刻能点哪些按钮"
打进日志。这样三处（界面、读数、测试）读的是同一份判定，不会出现"日志说能点、界面没按钮"。

---

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/plans/2026-11-22-gap-closure-plan.md` | `P3-C2` 行：状态改 `✅`，补验收结论与实测；§10 矩阵缺口 #3 补结论 |
| `docs/review/module-gap-audit-2026-11-22.md` | §二 #3 标已修；§5.3 C2 标已完成 |
| `docs/requirements/index.md` | 新增一行「房间扫描四态 + 重试 + 演示房间」 |
| `docs/index/files.md` / `modules.md` | 新增文件探针 + `window.pages` 链路一行 |
| `docs/handover/handoff-2026-11-23.md` | 追加本轮小节（含未完成项） |

---

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `.\gradlew.bat :app:testDebugUnitTest` | **332 类 / 3166 例 / 0 失败**；本轮新增 `RoomScanStatusTest`（8）、`DemoRoomTest`（8）、`ScanGateCopyTest`（7） | JVM 已验证 |
| 模拟器 · 正常启动 | `ROOM-SCAN: 相位=READY 墙=11 来源=sense://mesh-tracking`；`TABLET-UI: ... 扫描=READY 编辑状态=已建` | `模拟器已验证` |
| 模拟器 · 撤销 `SPATIAL_DATA` 后冷启动 | 10 s 后 `相位=NO_PERMISSION 来源=none://spatial-data-denied`；`TABLET-UI: ... 扫描=NO_PERMISSION 编辑状态=未建`；`room status` 读出 `过渡页=缺少空间数据权限 出口=重新扫描,演示房间` | `模拟器已验证` |
| 模拟器 · 授权后 `room retry` | `ROOM-SCAN: 已授权` → `扫描=SCANNING` → 1.4 s 后 `相位=READY 墙=11`；`PORTHOLE-RESTORE: 已恢复 1 扇（悬浮 1）` ⇒ **首次扫描失败后不重启也会恢复**；`porthole list` 的 `#1` 重心 `(-0.234,0.165) m` 与存档一致 | `模拟器已验证` |
| 模拟器 · 无权限态下 `room demo` | `相位=READY 墙=4 来源=demo://fixed-room 演示=是`；默认窗落在前墙（`墙=前墙(平面=15702697)`） | `模拟器已验证` |
| 模拟器 · 演示房间落盘闸门 | `porthole save` → `舷窗落盘 · 跳过 —— 演示房间不写存档（窗=1）`；`porthole list` 的 `存档=1 扇` 仍是真实布置 | `模拟器已验证` |
| 模拟器 · 演示 → 真实 | `room retry` → `相位=READY 墙=11 演示=否`，真实窗 `#1` 按存档恢复，演示窗被丢弃 | `模拟器已验证` |

### 没覆盖的

- **`NO_WALL` 只有 JVM 覆盖，模拟器上无法自然触发**：模拟器那间房是写死的（`Toren1BD`，
  KB 04 §2），只能切 Bedroom / Livingroom / Museum；切换入口在模拟器窗口侧栏（无 adb 通道），
  而本机每种场景都至少能给出 11 面可承载墙。代码路径由 `RoomScanStatus` 与 `scanGateCopy`
  的 JVM 用例锁住（含"有墙但都放不下窗"的 `noHostableWall` 分支）。
- **平板上的按钮没有被鼠标点过**：3D 面板按钮在模拟器里点不到（KB 既有结论），
  `room retry` / `room demo` 调的是与按钮 onClick 完全相同的两个函数。
- 真机全部项未验证（无设备）。

---

## 5. 未决问题

1. **`NO_WALL` 的模拟器注入手段**：若要 live 验证，需要在调试通道加一条"人为置入无墙态"
   的指令（会同时卸下编辑器）。本轮判断收益不足、且伪状态容易被误读成真实路径，故未加。
2. **演示房间的墙高**：2.6 m 是常见住宅层高；没有根据玩家身高或窗尺寸自适应。若以后窗默认
   尺寸调大，需要重新核对 `noseWall()` 是否仍选前墙。
3. **`NO_PERMISSION` 的等待时长**：沿用既有的 10 s 授权等待（`awaitSpatialDataPermission`）。
   冷启动时玩家要盯着"正在扫描"最多 10 s 才能看到失败文案；是否缩短属体验取舍，本轮不改。
4. **平面 id 不是稳定身份**（P3-C1 的欠账，本轮撞到）：同一面墙在两个模拟器会话里给出不同
   plane id（P3-C1 时 `15702528`，本轮 `15756343`），先前落盘的窗因此恢复成「悬浮」。
   这是"存平面 id 而非空间锚点"的已知限制，与本轮的四态改动无关；本轮只按同一会话内
   `attach → save → 重启` 复验了稳定性（`15756343` 读数不变）。
