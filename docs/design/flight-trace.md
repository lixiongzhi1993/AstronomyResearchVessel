# 飞行追踪日志（`ST-TRACE`）与探针表

- 日期：2026-11-25
- 状态：**已实现**（诊断工具；运行时默认关闭，编译期可整体摘除）
- 代码：[`trace/FlightTrace.kt`](../../app/src/main/java/com/spacetraveler/trace/FlightTrace.kt) ·
  [`trace/TraceCounters.kt`](../../app/src/main/java/com/spacetraveler/trace/TraceCounters.kt) ·
  [`navsphere/NavSphereProbe.kt`](../../app/src/main/java/com/spacetraveler/navsphere/NavSphereProbe.kt)
- 相关：[`nav-sphere.md`](nav-sphere.md)（球面坐标口径） ·
  [`autopilot.md`](autopilot.md)（航线 / 接近） ·
  [`throttle-tiers-and-warp.md`](throttle-tiers-and-warp.md)（档位与跃迁）

> 本文只写**现行设计**：这条通道是什么、开关在哪、每个探针在哪一行。为什么加它、
> 一次实测的读数见 [`../bugs/README.md`](../bugs/README.md) 与对应缺陷记录。

---

## 1. 它解决什么问题（以及不解决什么）

产品日志按模块分散在 `SpaceTraveler` 标签下。当问题只在**一整段流程跑完之后**才显形
（“几次跃迁后目标光点偏离准心”“这一趟到底切了几次背景天空球、换了几次挡”），
翻几千行产品日志既慢又容易漏。

本通道把这些事件收成**一条带会话时钟与计数的流**：

```
I/ST-TRACE(29661): [  24.303s] [SKY   ] 剖面 程序化档 → 跃迁疾驰档 原因=进入疾驰档 …
I/ST-TRACE(29661): [ 125.146s] [TIER  ] 换挡 JUMP_INTERGALACTIC → JUMP_SECTOR（…）原因=WAYPOINT_DESCENT …
I/ST-TRACE(29661): [ 529.065s] [NAV   ] 自动驾驶到达 天体=地球 球心距=0.000045AU 接近壳=0.000045AU 档位=SUBLIGHT
```

**边界**：

| 是 | 不是 |
| --- | --- |
| 诊断 / 取证通道，开关由人控制 | 产品日志、埋点、遥测上报 |
| 只读现有状态，不改飞控与判定 | 任何“为了日志好写”而新增的状态 |
| 默认关闭，关掉时零字符串构造 | 常开的后台采集 |

---

## 2. 开关三层

| 层 | 位置 | 行为 |
| --- | --- | --- |
| 编译期 | `FlightTrace.ENABLE_FLIGHT_TRACE` | `false` 时 `inline` 的 `event/line` 在构造字符串前返回；产品包无诊断开销 |
| 运行时 | `FlightTrace.enabled`（`log on|off|status|reset`） | 关闭时不计数、不取字符串、不写 logcat |
| 会话 | `log reset` | 清空计数与会话时钟，不改变开关 |

调试指令（`DebugCommandServer`）：

| 指令 | 作用 |
| --- | --- |
| `log on` | 打开通道；重置会话时钟，**保留**已有计数 |
| `log off` | 先写一行“会话结束 + 汇总”，再关闭 |
| `log status` | `TRACE：开 · 会话=… · 跃迁相位=… 换挡=… …` |
| `log reset` | 计数清零、会话时钟归零 |

默认关闭。**不要在正常游玩时长期打开**：导航探针 1 Hz、自动驾驶转向 1 Hz，
长时间跑会产生大量行（但仍远少于逐帧日志）。

---

## 3. 日志格式与计数键

### 3.1 行格式

```
[会话秒] [通道  ] 消息
```

通道标签影响可读性，也决定**通道掩码**（`log only flow,gate,render`）是否放行；
开关本身仍是单总开关（`log on|off`），掩码只改出口、不改探针是否被调用。

| 通道 | 记什么 |
| --- | --- |
| `FLOW` | **全流程阶段**（机器可读）：`FLOW run= stage= step=`，见 [`log-probe-system.md`](log-probe-system.md) |
| `STATE` | 状态变更：模式切换、锁存、姿态所有权、输入闸 |
| `GATE` | 闸门判定：`GATE name=… pass=true\|false`（T2 / T3 接管、地板刷回、停靠输入闸） |
| `RENDER` | 画面渲染：这一帧窗外画了什么（T2 窗面 / T3 地形 / 穹顶 / 云 / 太阳盘） |
| `MODEL` | 模型与贴图生成：地形分块流送、烘焙完成、资源就绪 |
| `WARP` | 跃迁相位、退出窗口与每秒倒计时、航点降档 |
| `SKY` | 窗外天空剖面（用户口语“背景天空球”）、窗口期换天、虚空星系层 |
| `GALAXY` | 星系逼近模型登台、程序化天图烘焙完成 |
| `TIER` | 档位迁移（换挡） |
| `NAV` | 导航球目标光点 / 准星采样、光点偏离、自动驾驶转向与到达 |
| `ROUTE` | 航线执行器事件与完成汇总 |
| `LAND` | 降落请求 / 受理 / 停靠 |

### 3.2 计数键（`TraceCounters`）

| 键 | 汇总标签 | 含义 |
| --- | --- | --- |
| `warp.phase` | 跃迁相位 | 相位变化次数（IDLE / ALIGNING / CHARGING / TRANSIT） |
| `warp.waypoint` | 航点降档 | 官方航点（团 → 星系 → 行星系）降档次数 |
| `tier.shift` | 换挡 | 真正的档位迁移次数 |
| `sky.profile.switch` | 天空球切换 | 窗外剖面切换次数 |
| `sky.warp.commit` | 换天提交 | 跃迁窗口里真正换天球次数 |
| `sky.void.galaxies` | 虚空星系层 | 虚空档挂上团成员星系层的次数 |
| `galaxy.approach` | 星系逼近 | 星系 3D 模型登台次数 |
| `galaxy.sky.ready` | 天图烘好 | 程序化天图烘焙完成次数（含重烘） |
| `route.event` | 航线事件 | 航线执行器事件条数 |
| `nav.sample` | 导航采样 | 导航球目标采样条数（1 Hz / 目标） |
| `nav.drift` | 光点偏离 | 眼位夹角 > 0.30° 的采样条数 |
| `land.request` | 降落请求 | 降落请求次数（含被拒） |
| `land.docked` | 停靠 | 停靠到位次数 |
| `flow.stage` | 流程段 | `FLOW` 阶段事件条数（`FLOW_STAGE`） |
| `gate.refused` | 闸门拒绝 | `GATE pass=false` 条数（接管门 / 地板 / 输入闸） |
| `model.ready` | 资源就绪 | 地形分块 / 贴图就绪条数（`MODEL` 通道） |
| `render.shown` | 画面登台 | 画面组件登台 / 撤台条数（`RENDER` 通道） |

`log status` 只输出**非零**项，因此一趟纯系内降落不会出现一长串 `天空球切换=0`。

---

## 4. 探针总表

> **行号会随改动漂移**。检索键是注释 `// TRACE-PROBE(Pxx)`，不是行号；
> 下表行号以 2026-11-25 为准，用于快速定位。
>
> **全流程（跃迁 → 抵达 → 降落 → 起飞）的 `FLOW` / `GATE` / `RENDER` / `MODEL` 探针不在本表**，
> 见 [`log-probe-system.md`](log-probe-system.md)：那里按阶段列出探针调用点、`step` 令牌、
> 看门狗上限与 `tools/debug/flow-check.ps1` 的判据。

| ID | 文件 | 行 | 所在函数 | 触发 | 计数键 | 说明 |
| --- | --- | --- | --- | --- | --- | --- |
| P01 | `tablet/PortholeEditorHost.kt` | 14408 | `applySkyProfileOf` | 剖面变化 | `sky.profile.switch` | 旧剖面 → 新剖面、原因、所在层级、团成员数、天图星系、是否闪光切换 |
| P02 | 同上 | 14504 | `applySkyProfileNow` | 本帧挂上虚空星系层 | `sky.void.galaxies` | 逐颗列出**渲染了哪些团成员星系**（不是逐帧计数） |
| P03 | 同上 | 16381 | `commitDestinationProceduralSkyAtWindow` | 跃迁窗口提交换天 | `sky.warp.commit` | 换的是哪颗星系的天图、是否闪光切换 |
| P04 | 同上 | 15203 | `logApproachStageTableIfChanged` | 星系逼近段表变化 | `galaxy.approach` | 目标星系、段表是“含换天”还是“过站” |
| P05 | 同上 | 17706 | `updateShake`（档位迁移边沿） | `lastTierTransition` 变化 | `tier.shift` | 换挡前后档位、原因、是否需充能、迁移速度、目标 |
| P06 | 同上 | 17931 | `logWarpState` | `WarpTransit` 相位变化 | `warp.phase` | 相位、目标、充能、倒计时、档位、所在层级 |
| P07 | 同上 | 17982 | `logWarpState` | 退出窗口打开 | —— | 剩余秒数（窗口长度） |
| P08 | 同上 | 18012 | `logWarpState` | 窗口内每秒 | —— | 剩余时间 / 速度 / 档位，用来对齐“什么时候抵达” |
| P09 | 同上 | 8128 | `logRouteEvent` | 每条 `RouteEvent` | `route.event` | 航点序号 / 事件种类 / 天体 / 高度 / 原因 |
| P09b | 同上 | 8189 | `logRouteEvent` | 航线完成 | —— | 完成时打一行本次会话计数汇总 |
| P10 | 同上 | 9474 | `logNavSphereProbe` | 1 Hz / 每个目标 | `nav.sample` | **目标光点与准星的球面坐标 + 球心夹角 + 眼位夹角 + 视差** |
| P11 | 同上 | 9479 | `logNavSphereProbe` | 眼位夹角 > 0.30° | `nav.drift` | 单独一行“光点偏离准心”，便于 `grep` |
| P12 | 同上 | 12648 | `advanceWaypointApproach` | 进入接近壳 | —— | 自动驾驶到达：球心距、接近壳、档位 |
| P13 | 同上 | 12702 | `advanceWaypointApproach` | 1 Hz | —— | 自动驾驶转向：球心距、偏差角、偏航 / 俯仰轴、档位、升档锁 |
| P14 | 同上 | 8522 | `requestLanding` | 每次降落请求（含被拒） | `land.request` | 天体、导航目标、离地、判定、是否已停靠 / 下降中 |
| P15 | 同上 | 8819 | `onSurfaceApproachFinished` | 停靠到位 | `land.docked` | 天体与离地高度（与 P09 的航线事件独立） |
| P16 | `universe/GalaxySkyTextureCache.kt` | 153 | 后台烘焙完成回调 | 一张天图烘好 | `galaxy.sky.ready` | 星系 id、贴图尺寸、观察者半径 / 高度（后台线程） |
| P17 | `tablet/PortholeEditorHost.kt` | 14333 | `logWaypointDescent` | 官方航点降档 | `warp.waypoint` | 到站结构 → 下一目标、档位、速度、原因 |
| P18 | `tablet/PortholeEditorHost.kt` | `advanceSurfaceApproach` | 落点对准（`APPROACH` / 低空 `LEVEL`） | 1 Hz | `land.align` | 当前 / 请求经纬度、剩余大圆距离（km）、横向速度、**扫掠上限**（`LateralSweepLaw` 给出的 `km/s`）、离地高度；停靠那一帧另打 `落点到达`（实际 / 请求 / 残差）。`横速 == 扫掠上限` 表示这一刻是扫掠律在压、不是反应律 |
| P19 | `tablet/PortholeEditorHost.kt` | `advanceWaypointApproach` | 1 Hz（与 P13 同一处节流） | `nav.aim` | 巡航瞄准：**瞄落点 / 瞄球心**、偏轴角、是否被夹到安全锥（`（夹到安全锥）`）、球心距与接近壳距（AU）。偏轴 0° 且无"夹取"= 直指落点；偏轴 = 80° 且带"夹取"= 落点在背面，剩余偏差交给横向对准 |
| P20 | `tablet/PortholeEditorHost.kt` | `probeSurfaceFrame`（`advanceSystemCruise` 里调） | 1 Hz | `surface.frame` | `窗外·归属` + `船位` 合成一行：`世界=共享/无窗(N)/无`、`曲壳带`、`窗面=N扇`、`T3`、`天穹/云穹/云团/太阳盘`（无共享世界时为 `-`，不是"关"）、`星尘=N扇`；船位给天体固定系的纬度 / 经度 / 离地 / 离面 / 接触面高 / 航向 / 俯仰 / 翻滚 / 模式 / 接近阶段。**离面 ≥ 1 000 km 只打 `船位 远场 离面=…m`（无经纬度语义）** |
| P21 | 同上 | 贴地循环里（`advanceSurfaceShellBand` 之后） | 1 Hz，只对离地 < 1 000 km 的天体 | `surface.contact` | `贴地·接触`：扫掠最低高度 / 起点 / 终点 / `穿地=`（负离地取正，> 0 即穿模）/ 地板高度 / 地板余量（负 = 被地板刷回按住，BUG-0194）/ 模式；**无论刷不刷回都写** |

> P05 挂在 `updateShake` 的“新迁移对象”分支，因为那里是档位迁移的**单一边沿**；
> 不要为了日志再在 `FlightSession` 里加第二个边沿判定（两处会漂）。

---

## 5. 导航球坐标口径（P10 / P11 的读数怎么读）

这一节是 P10 / P11 的**口径锁**，实现见
[`navsphere/NavSphereProbe.kt`](../../app/src/main/java/com/spacetraveler/navsphere/NavSphereProbe.kt)。

### 5.1 坐标原点就是准星

| 量 | 定义 | 准星的值 |
| --- | --- | --- |
| 极角 `polar` | 与船头（船体 `−Z`）的夹角 | **恒为 0°** |
| 方位角 `azimuth` | 绕船头轴的角度，0° = 正上方、+90° = 右手边 | **未定义（记 0°）** |

光点画在天球坐标里，但它的极角 / 方位角按 `A⁻¹ · d`（天球 → 船体）算，
所以“光点极角”就是**目标离船头多少度**，与准星是同一个原点。

### 5.2 两个夹角必须分开记

| 读数 | 从哪看 | 含义 |
| --- | --- | --- |
| `球心夹角` | 球心 | 船头有没有真的对准目标（转向 / 死区 / 锁定几何） |
| `眼位夹角` | 玩家眼睛 | 玩家**实际看到**的偏移；球心与眼睛不重合时必然产生视差 |
| `视差` | `眼位夹角 − 球心夹角` | 纯几何量，随 `眼至球心` / 球半径 与离轴角增大 |

默认摆位眼离球心约 **0.91 m**、球半径默认 **5 m**。因此：

- 目标在准星上（球心夹角 0）时，两点重合，眼位夹角也必然是 0；
- 目标离轴越远，视差越大。实测 90° 离轴约 **−1.8°**，117° 离轴约 **−3.3°**，
  未对准的 36° 局面（眼到球心 0.91 m）看到 **−4.43°**；
- 光点外半径只有 **0.30°**，所以“看起来偏出洞口”不一定代表船头真的偏了。

### 5.3 判读表

| 球心夹角 | 眼位夹角 | 判读 |
| --- | --- | --- |
| ≈ 0 | ≈ 0 | 对准且无视差（跃迁自动对准的稳态） |
| ≈ 0 | > 0.30° | **纯视差**；改球心 / 眼位 / 半径，不要动飞控 |
| > 0，且自动驾驶输出的偏航 / 俯仰为 0 | 同量级 | 落在**转向死区**（约 1.0°），是控制策略，不是漂移 |
| 随时间单调增大 | 同向增大 | 才可能是姿态积分 / 锁定几何漂移；用 P10 的连续采样定位 |

### 5.4 怎么复现一次取证

```powershell
# 打开通道 → 跑一趟 → 关闭（关闭时会自动写汇总）
powershell -File tools\debug\send-command.ps1 "log on"
# …跃迁 / 航线…
powershell -File tools\debug\send-command.ps1 "log status"
powershell -File tools\debug\send-command.ps1 "log off"
```

日志过滤：

```powershell
adb logcat -s ST-TRACE
# 或把整段落到文件
adb logcat -s ST-TRACE > flight-trace.log
```

---

## 6. 上线前怎么关 / 怎么删

**推荐做法（一步）**：

1. 把 `FlightTrace.ENABLE_FLIGHT_TRACE` 置 `false`；
2. 重编 release 包；
3. 确认 `log on` 不再产生任何 `ST-TRACE` 行（通道仍是“开”的状态，但没有出口）。

**彻底删除（可选）**：

```powershell
rg -n "TRACE-PROBE\(" app/src/main/java
rg -n "FlightTrace\.(event|line|mark)" app/src/main/java
```

按 P01–P19 逐个删调用点，再删 `trace/` 包与 `navsphere/NavSphereProbe.kt`。
`log` 调试指令可以保留（编译期开关关掉后是空操作），也可以随调试通道一起移除。

**不要做**：

- ❌ 只删 `docs/design/flight-trace.md` 而不关代码（下次没人知道还有探针在跑）
- ❌ 只关运行时 `log off` 就当成上线（用户 / 脚本仍能再打开；必须关编译期开关）
- ❌ 手改 P10 的字符串去“美化”读数（下游 grep 判据会失效）

---

## 7. 已知限制

| 限制 | 说明 |
| --- | --- |
| 单总开关 | 没有 `log sky on` 这类按通道开关；需要时再加，不要先建空壳 |
| 只走 logcat | 不落盘、不上报；落盘由外部 `adb logcat > file` 完成 |
| 计数不持久 | `log off` 后不再累加；跨进程重启清零 |
| 行号会漂 | 探针表的稳定检索键是 `TRACE-PROBE(Pxx)` 注释 |
| 采样频率固定 | 导航 / 转向 1 Hz；窗口倒计时 1 Hz；不是逐帧 |
| 天体名单粒度 | P02 只列“本帧挂上的团成员星系”；P16 只列“烘好的天图”，不列未登台的星系 |
