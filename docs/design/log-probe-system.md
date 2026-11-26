# 全流程日志探针系统（跃迁 → 抵达 → 降落 → 起飞）

- 日期：2026-11-25
- 负责范围：`app/src/main/java/com/spacetraveler/trace/`、组合根 `tablet/PortholeEditorHost.kt` 的探针调用点、`tools/debug/flow-check.ps1`
- 相关文档：[`flight-trace.md`](flight-trace.md)（`ST-TRACE` 开关与既有 P01–P19 探针表）

---

## 0. 这份文档解决什么

「跃迁 → 抵达 → 降落 → 起飞跑不通」在 logcat 里的样子不是一行报错，而是**某一段不再往下走**：

| 人看到的现象 | 日志里真实的样子 |
| --- | --- |
| "跃迁了但一直没到" | `WARP_TRANSIT` 之后再没有 `WARP_ARRIVE` |
| "到了但窗外还是星星" | `ARRIVAL_APPROACH` 结束了，但 `T3_TAKEOVER pass=false` 一直拒 |
| "按降落没反应" | `SURFACE_APPROACH` 都没进（请求被拒，且拒绝原因只在中文正文里） |
| "停稳了但起不来" | 停在 `DOCKED`，`TAKEOFF` 从未出现，或 `GATE name=FLOOR_RESET pass=true` 每帧都有 |
| "画面在闪 / 换脸" | `RENDER` 里 T2 窗面与 T3 地形来回切 |

原有的产品日志按模块散开（`SURFACE-EXIT:` / `T3-GATE:` / `T2 ...`），
要看一条链路只能人工翻几千行、凭时间戳对齐。本系统把**流程、状态、闸门、画面、模型**
拆成五条固定通道，其中 `FLOW` 是机器可读的，脚本可以直接给出"缺哪一段"。

它**不**替代单测，也**不**证明"跑通了"：它只回答"这一趟走到哪、哪一步拒了、画了什么"。

---

## 1. 五条通道（`TraceChannel`）

| 通道 | 回答的问题 | 代表行 |
| --- | --- | --- |
| `FLOW` | 流程走到哪一段？ | `FLOW run=1 stage=SURFACE_SCAN order=110 step=ENTER` |
| `STATE` | 哪个开关被谁改了？ | 模式切换、锁存、姿态所有权、输入闸 |
| `GATE` | 放行还是拒绝？ | `GATE name=T3_TAKEOVER pass=false 原因=content-not-ready` |
| `RENDER` | 这一帧窗外到底画了什么？ | `T3 地形登台 天体=Mercury 在画=12/12` |
| `MODEL` | 模型 / 贴图烘到哪了？ | `T3 地形流送 … 在画=9/17 生成中=3` |

`WARP` / `SKY` / `GALAXY` / `TIER` / `NAV` / `ROUTE` / `LAND` 是既有通道，保持不变。

### 1.1 通道掩码

```
log only flow,gate,render     # 只留判据要用到的三类
log all                       # 全开
```

掩码只改出口，不改探针是否被调用；`FLOW` 行不会被节流（每段只在进入 / 关键读数时写），
`MODEL` / `RENDER` 的逐帧读数用 `FlightTrace.lineThrottled` 压到 0.5–5 s 一行。

---

## 2. 阶段令牌（`FlowStage`）

15 个**稳定英文大写令牌**，`order` 单调递增。脚本只认 token 与 order，
中文正文只给人看 —— 改文案不该让判据失效，改 token 一定失效。

| order | token | 中文 | 正常用时 | 看门狗上限 |
| --- | --- | --- | --- | --- |
| 10 | `WARP_LOCK` | 锁定目标 | 等玩家 | 不监控 |
| 20 | `WARP_ALIGN` | 跃迁对齐 | 0.6 s | 3 s |
| 30 | `WARP_CHARGE` | 跃迁充能 | 3 s | 6 s |
| 40 | `WARP_TRANSIT` | 跃迁中 | 依档位（可长达 1 h） | 不监控 |
| 50 | `WARP_WINDOW` | 退出窗口 | 10 s（冻结等预加载实测 76 s） | 120 s（`WAIT_LOAD` / `WAIT_MATCH` 不监控） |
| 60 | `WARP_ARRIVE` | 抵达判定 | 瞬时 | 不监控 |
| 70 | `ARRIVAL_BODIES` | 抵达天体（预加载 + 首帧装配） | 0.8–2 s | 45 s |
| 80 | `ARRIVAL_APPROACH` | 抵达扑面（观测距收缩） | 5 s | 15 s（`END` 之后不监控） |
| 90 | `SURFACE_APPROACH` | 接近地表（降到 200 m + 横向对准） | 数十秒 | 180 s |
| 100 | `SURFACE_LEVEL` | 摆平 | 0.5 s | 15 s |
| 110 | `SURFACE_SCAN` | 扫描落点 | 0–60 s | 75 s |
| 120 | `SURFACE_DESCENT` | 垂直下降 | 约 20 s | 180 s |
| 130 | `DOCKED` | 停靠 | 等玩家 | 不监控 |
| 140 | `TAKEOFF` | 起飞（爬到 100 m） | 约 20 s | 60 s |
| 150 | `FLIGHT_RESUME` | 交回飞行 | 终态 | 不监控 |

> **不监控**的四段是合法的"等外部事件"：等玩家锁目标、低档跃迁可以飞很久、停靠着等起飞、
> 交回飞行是终态。给它们设上限只会制造假警报。
> 另有三个**动作令牌**不监控（`END` / `WAIT_LOAD` / `WAIT_MATCH`），理由见 §3。

### 2.1 `step` 令牌约定

| step | 含义 |
| --- | --- |
| `ENTER` | 进入这一段 |
| `ACCEPT` / `REJECT` / `RETRY` | 请求被接受 / 拒绝 / 可重试 |
| `OK` | 这一段的目标达成 |
| `BEGIN` / `END` | 一段有明确起止的动画 / 收缩 |
| `OPEN` / `TICK` / `WAIT_LOAD` / `WAIT_MATCH` | 段内读数（窗口、等待） |
| `SKIP` | 走了超时兜底（例如扫描 60 s 没找到落点） |
| `STALL` | **看门狗判定卡死**（停留超过上限） |

---

## 3. 卡滞看门狗（`FlowWatchdog`）

- 每个受监控阶段有一个上限（见上表）；停留超过上限 → 写一行
 `FLOW … step=STALL dwell=…s limit=…s last_step=…`。
- **每段最多报一次**，不会每帧刷屏。
- **计时按"动作令牌"算，不按整段算**：
 - 同一令牌重复（`WARP_WINDOW` 每秒一个 `TICK`）**不重置** —— 否则窗口永远"刚开始"；
 - 令牌变化（`WAIT_LOAD → WAIT_MATCH → OPEN → TICK`）**重置** —— 前一步慢不该算到后一步头上；
 - 换段立即重新计时。
- **无界令牌不判卡滞**（`UNMONITORED_STEPS`）：`END`（抵达扑面收尾，之后没有自动阶段）、
  `WAIT_LOAD`（等预加载，冷启实测 73 s）、`WAIT_MATCH`（等剩余航程对上，实测 79 s）。
  这三步给任何有限上限都只会误报，与 `WARP_TRANSIT` 不监控是同一个道理。
- **只观察，不干预**：不改飞控、不取消流程、不降级。

判据表与"为什么是这些数"写在
[`FlowWatchdog.kt`](../../app/src/main/java/com/spacetraveler/trace/FlowWatchdog.kt) 的 `DEFAULT_LIMITS` 注释里，
单测锁在 [`FlowWatchdogTest.kt`](../../app/src/test/java/com/spacetraveler/trace/FlowWatchdogTest.kt)。

---

## 4. 探针清点（本轮已接）

### 4.1 跃迁

| 位置 | 阶段 / 闸门 | step | 读数 |
| --- | --- | --- | --- |
| `logWarpState` 锁目标 / 清目标 | `WARP_LOCK` | `ENTER` / `CLEAR` | 目标、天体种类 |
| `logWarpState` 相位变化 | 对应阶段 | `ENTER` | 充能剩余、倒计时、档位、层级 |
| `logWarpState` 等天体就绪 | `WARP_WINDOW` | `WAIT_LOAD` | 已就绪 / 计划 |
| `logWarpState` 等速度匹配 | `WARP_WINDOW` | `WAIT_MATCH` | 速度差、距离差 |
| `logWarpState` 窗口打开 / 每秒 | `WARP_WINDOW` | `OPEN` / `TICK` | 剩余秒数、速度、档位 |

### 4.2 抵达

| 位置 | 阶段 | step | 读数 |
| --- | --- | --- | --- |
| `preloadArrivalBodies` | `ARRIVAL_BODIES` | `PRELOAD_REQUEST` / `PRELOAD_READY` / `PRELOAD_FAIL` | 天体数、耗时 |
| `showArrivalOf` | `WARP_ARRIVE` | `OK` / `NO_SYSTEM` / `NO_BODIES` | 目标、星系、天体数 |
| `showArrivalOf` | `ARRIVAL_BODIES` | `OK` | 天体数、总耗时 |
| `showArrivalOf` | `ARRIVAL_APPROACH` | `BEGIN` | 持续时间、起止观测距 |
| `advanceArrivalApproach` | `ARRIVAL_APPROACH` | `END` | 最终观测距 |
| `logPassedBy` / `logWaypointDescent` | `WARP_ARRIVE` | `PASSED` / `WAYPOINT` | 过站 / 航点降档 |
| `handleWarpExit` | `WARP_TRANSIT` / `WARP_ARRIVE` | `VOID_EXIT` / `LOCATION_CHAIN` | 虚空星系层、位置链 |

### 4.3 降落

| 位置 | 阶段 / 闸门 | step | 读数 |
| --- | --- | --- | --- |
| `requestLanding` | `SURFACE_APPROACH` | `ACCEPT` / `RETRY` / `REJECT` | 天体、离地、拒绝原因 |
| `advanceSurfaceApproach` 相位变化 | `SURFACE_LEVEL` / `SURFACE_SCAN` / `SURFACE_DESCENT` | `ENTER` | 高度、残差 |
| `advanceSurfaceApproach` 扫描超时 | `SURFACE_SCAN` | `SKIP` | 超时秒数 |
| `onSurfaceApproachFinished` | `DOCKED` | `OK` | 天体、离地 |
| `enterSurfaceMode`（所有 `FLIGHT ⇄ LANDING`） | —— | —— | `STATE` 通道，原因与前后模式 |

### 4.4 起飞

| 位置 | 阶段 / 闸门 | step | 读数 |
| --- | --- | --- | --- |
| `requestTakeoff` | `TAKEOFF` | `ACCEPT` / `REJECT` | 离地、拒绝原因 |
| 逃逸锥推杆越阈（`advanceSystemCruise`） | `TAKEOFF` | `LEVER` | 推杆量、阈值 |
| `advanceSystemCruise` 地板刷回 | `GATE FLOOR_RESET` | `pass=true/false` | 净爬升、起点 / 终点采样 |
| `onSurfaceApproachFinished` | `FLIGHT_RESUME` | `OK` | 交回时的档位与目标 |

### 4.5 画面与模型

| 位置 | 通道 | 内容 |
| --- | --- | --- |
| `advanceSurfaceShellBand`（T2 窗面在画） | `RENDER`（0.5 s 节流） | 天体、半角、有无 GPU 着色器、眼距 / 地距 |
| `advanceSurfaceShellBand`（T2 交接标记） | `GATE T2_TAKEOVER` | `pass=true` 时附接管标记 |
| `advanceSurfaceShellBand`（退回 T2 时收穹顶） | `RENDER` | 四层装饰（天穹 / 云穹 / 云团 / 太阳盘）的可见性边沿 |
| `advanceTerrainBand`（T3 接管） | `GATE T3_TAKEOVER` + `RENDER` | 离地、计划 / 常驻 / 在画块数 |
| `advanceTerrainBand`（T3 被拒） | `GATE T3_TAKEOVER pass=false` | 拒绝原因（视距 / 非岩质 / 内容未就绪 / 高度场为空） |
| `advanceTerrainBand`（逐帧流送） | `MODEL`（5 s 节流） | 在画 / 计划 / 常驻 / 生成中 / 上传失败 |
| `dropSurfaceOwnership` | `RENDER` | 撤贴地所有权的原因、隐藏块数、T2 / T3 是否在画 |

---

## 5. 怎么用：一趟取证的完整步骤

```text
# 1. 打开通道，只留判据要的通道（NAV 的 1 Hz 采样会淹掉流程行）
adb shell am broadcast ...   # 或走调试通道网页
log on
log only flow,gate,render,model,land

# 2. 正常玩一趟：锁目标 → 跃迁 → 抵达 → 降落 → 停靠 → 起飞

# 3. 关闭通道（会自动写一条会话汇总）
log off

# 4. 判据
powershell -File tools\debug\flow-check.ps1
```

脚本输出四张表：**阶段到达顺序 / 缺段 / 顺序回退 / 卡滞与闸门拒绝**，
并从末行给出退出码（`0` = 12 段齐全、无卡滞、无顺序回退；`1` = 未跑通；`2` = 没采到 `FLOW`）。

也可以离线判：

```text
adb logcat -d -s ST-TRACE:I > flow.log
powershell -File tools\debug\flow-check.ps1 -FromFile flow.log -Run 2
```

---

## 6. 设计约束（改探针前必须读）

| 约束 | 理由 |
| --- | --- |
| token / step 用**英文大写**，不改名 | 脚本与单测按字面匹配；改名等于静默失效 |
| 关键读数写 `key=value`，不要只写中文句子 | 人读正文可以随便改，机器判据必须有稳定位 |
| 高频读数用 `lineThrottled`，键**必须**带天体 / 阶段 | 两个来源共用一个游标会互相吃掉 |
| 探针只观察，不参与判定 | 日志不能改变飞控结果，否则"开着日志"和"关着日志"是两次不同的飞行 |
| 不在 `callback` 里做 IO / 阻塞 | 帧线程写 logcat 已经足够慢，再加磁盘会掉帧 |
| 新增阶段先加 `FlowStage` 枚举 + `flow-check.ps1` 的 `required`，再接探针 | 否则脚本判不出"这一趟少了这一段" |

---

## 7. 验证状态

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `gradlew :app:compileDebugKotlin` | 通过 | 已实测（JVM） |
| `gradlew :app:testDebugUnitTest` | 通过（含 `FlowWatchdogTest` 15 例；全量 421 套 / 4 015 例 / 0 失败） | 已实测（JVM） |
| `flow-check.ps1` 样例日志（齐全 / 缺段 + STALL 两份） | 退出码 `0` / `1` 符合预期 | 已实测（JVM） |
| 模拟器实跑一趟 `FLOW` 链 | 2026-11-26：第 1 趟 `-Expect surface` 退出 `0`（6 段齐全）；第 4 趟 `-Expect full` 退出 `0`（真实跃迁 + 到站 + 地球降落 + 起飞，11 段齐全、无顺序回退、3 条 STALL 全判为"之后已越过"）；第 4 趟 `-Expect warp` 退出 `0`。**同日晚（§7.2 改动后）**：同一趟冷启往返 `step=STALL` **0 行**、`-Expect warp` 退出 `0` | `模拟器已验证` |
| 真机 | 未做 | 未验证 |

---

## 8. 未覆盖 / 留给下一轮

- `RENDER` 只覆盖**贴地带四层装饰 + T2/T3 接管**；星空层、行星代理球、黑洞透镜的可见性边沿还没接。
- `MODEL` 只覆盖 T3 地形流送；星系天图烘焙、云穹顶 / 云团烘焙、星表加载仍是旧的产品日志。
- 脚本没有"两次运行对比"（同一个 bug 修前 / 修后的阶段耗时差），目前只能靠人看两张表。
- 看门狗上限已按 2026-11-26 实跑回填（§7.1 / §7.2）；JVM 锁了"表覆盖哪些段 + 无界令牌表"，
  `SURFACE_APPROACH` 的 180 s 仍与 [BUG-0207](../bugs/BUG-0207-surface-approach-descent-crawl-unreproduced.md)
  的未定性观察相邻，暂不动。

### 7.1 2026-11-26 实跑回填的停留时长（供调上限参考，本轮**没有**改任何上限）

| 段 | 实测停留 | 触发 `STALL`？ | 备注 |
| --- | --- | --- | --- |
| `WARP_WINDOW` | 12.4 s（`WAIT_LOAD`+`WAIT_MATCH` 总 88 s，窗口本身 78–119 s） | 是（`dwell=15.0s`） | 之后总有 `WARP_ARRIVE`，属"慢" |
| `ARRIVAL_APPROACH` | `BEGIN`→`END` 约 4.7 s；`END` 之后等玩家动作为 15 s | 是（`dwell=15.0s`） | 该段之后本来就没有自动阶段，`END` 之后再无新阶段不算卡死也不该报警 |
| `SURFACE_APPROACH` | 地球 3 km→200 m 约 41 s；金星从 22.8 km 起 >180 s | 金星那次是（`dwell=180.1s`） | 见交接 §14 的"金星下潜极慢"观察 |

> 结论：`WARP_WINDOW` / `ARRIVAL_APPROACH` 的上限偏紧（正常往返就会报一次），但**先不动**——
> 需要连同"该段之后本来就没有自动阶段"这条判据一起改（改成"允许 END 后静默"），
> 单独调大只会让真卡死更难被发现。

### 7.2 2026-11-26 17:3x 收口：判据改成"按令牌计时 + 无界令牌不监控"

§7.1 的两条误报已经改掉，改法是换**判据**而不是单纯调大：

| 改动 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- |
| 计时单位 | 整段停留 | **当前动作令牌**的停留（同令牌重复不重置，令牌变化重置） | `WAIT_MATCH` 等剩余航程、`TICK` 是窗口心跳，两者量级完全不同，不能共用一份预算 |
| `WARP_WINDOW` 上限 | 15 s | 120 s（窗口本身 / 冻结） | 冻结等预加载实测 76 s（KB C86） |
| `WAIT_LOAD` / `WAIT_MATCH` | 计入 15 s 预算 | **不监控** | 前者等预加载（冷启 73 s），后者跟的是剩余航程（本趟实测 **79–80 s**），与 `WARP_TRANSIT` 同类 |
| `ARRIVAL_APPROACH` 的 `END` | 继续计时 → 15 s 后误报 | **不监控** | `END` 之后本来就没有自动阶段（等玩家） |

**同一趟冷启往返的复测**（`arrival` → `warp lock chart:group/5064336/g0/s7` → 杆 1，Emulator 6.2.1）：

| 读数 | 改动前 | 改动后 |
| --- | --- | --- |
| `step=STALL` 行数 | 1–2（`WARP_WINDOW/WAIT_MATCH`、`ARRIVAL_APPROACH/END`） | **0** |
| 阶段序列 | 齐全 | 齐全（`WAIT_LOAD 0.05s → WAIT_MATCH 80.6s → OPEN → ARRIVE 100.4s → APPROACH BEGIN → END 105.3s`） |
| `flow-check.ps1 -Expect warp` | 退出 1（有卡滞） | **退出 0** |

> 代价（有意接受）：一段里两种令牌来回交替时会一直重置、永远不报。本项目没有任何一段
> 是设计上交替的，而"交替"本身在日志里就是有活动的证据 —— 看门狗抓的是**沉默**，不是"慢"。
