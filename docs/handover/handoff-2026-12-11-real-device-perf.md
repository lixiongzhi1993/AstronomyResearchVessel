# 交接：真机性能复查（近天体带 / 登陆帧率）与 BUG-0358

- 日期：2026-12-11（本地凌晨 02:15–02:50）
- 班次：真机调试（`DEVICE`），开发人员本轮明确要求"查登陆帧率 + 全部已知性能问题"
- 设备：PICO Space Pro `PB3110MGLB140225B`，**无线 adb 仍在线**（`192.168.31.124:8020`），
  app 仍在运行（pid 见 `adb shell pidof com.spacetraveler`）。**下一轮开工仍需开发人员一句新的授权**。

## 1. 变更内容

| # | 改了什么 | 为什么 | 关键路径 |
| --- | --- | --- | --- |
| 1 | `PlanetSurfaceShaderSurface.show()` 把"材质预热是否就绪"**前置到网格建件之前**；未就绪直接 `return false` | 真机策略闸永久禁止加载着色器图 ⇒ 原顺序每帧每扇窗建一次网格再 `close()`，一次会话 1732 行失败日志、0 次接管 | `app/src/main/java/com/spacetraveler/surface/adapter/PlanetSurfaceShaderSurface.kt` |
| 2 | 新增 `materialPathForPlatform()`，成为"真机版 / 模拟器 Lite 版"的**唯一**判据 | 原来 `PortholeSpace.createShaderSurface` 里另有一份 `if (isEmulator)`；判就绪与建件看不同路径时表现为"永远未就绪" | 同上（`PortholeSpace` 改为调用它） |
| 3 | `PortholeSpace.useShaderSurface` 增加"材质未就绪"这条 GPU 判据，走"只在原因变化时打一行"的通道 | 让 `surface gpu status` 能直接读出"为什么没有 GPU 窗面"，而不是每帧刷失败日志 | `app/src/main/java/com/spacetraveler/porthole/PortholeSpace.kt` |
| 4 | 文档：新建 BUG-0358、真机近天体带帧预算复查、需求清单；`docs/bugs/README.md` 与 `docs/perf/README.md` 各加一行 | 记账 | 见 §4 |

## 2. 开发总结（已验证的结果）

### 2.1 本轮的实测数字（真机，`perf on` → `perf reset` → 稳态 16 s → `perf report`）

| 场景 | 帧体均 | 帧间隔均（p95） | fps | 大头 |
| --- | --- | --- | --- | --- |
| 舱内 DOCKED 5 m | 23.5 ms | 31.9（33.3） | 31.3 | `systemCruise 11.1` |
| 地球 15 km | 56.6 ms | 63.7（88.9） | 15.7 | `t2Raster 39.9` |
| 地球 200 km | 64.3 ms | 69.8（88.9） | 14.3 | `t2Raster 45.4` |
| 地球 15 km、窗口朝向转开 | 10.6 ms | 16.4（22.2） | 61.0 | 无 `t2Raster` |
| 地球 15 km、`surface gpu product off` | 66.7 ms | 73.2（88.9） | 13.7 | 与开着同量级 |

### 2.2 结论

- **"天体登陆帧率低"没有修好**：近天体带 13–16 fps，唯一大头是 T2 CPU 球面光栅
  （`t2Raster` 39.9–45.4 ms/帧，占帧体 70%，约 **78 µs/纹素**）。
- **贴地（T3 接管后）不是瓶颈**：2026-12-10 同一台机 22.2 ms / 45 fps、地形 tick 3.5 ms。
- **GPU 窗面在真机上一条都没跑**：`surface gpu status` 三扇窗全是 `CPU原因=材质未就绪(...)`，
  被 BUG-0343 的策略闸挡着 ⇒ 任何 GPU 侧开关都不该指望省帧（A/B 无差异，方向还相反）。
- **队列永远补不完**：日志逐行 `本帧完成 1 扇、推 1 片、在途 2 扇、延后 2 扇`，
  图像已在半分辨率（64 px 宽）而单片仍约 40 ms（8 行 × 64 px = 512 纹素 ⇒ ≈78 µs/纹素）；
  一扇整图 = 8 片 ≈ 0.32 s、三扇一轮 ≈ 0.9 s ⇒ `t2Raster` **每帧必付一片**（`出现=239/239 帧`）。
  `SURFACE_VIEW_FRAME_BUDGET_NANOS = 25 ms` 的闸只能在"开始下一片之前"检查，单片就 40 ms ⇒ 等于不存在。
- BUG-0358 修复的日志判据成立：修复前 1732 行 `建件失败` / 0 接管；修复后新进程 11 923 行日志 **0 条**。
  **帧率收益未归因**（同轮清掉了孤儿窗 9001，且为不同构建）。

### 2.3 全部已知性能问题的现状（真机口径）

| 项 | 状态 | 依据 |
| --- | --- | --- |
| 近天体带 / 登陆帧率（T2 CPU 光栅） | **未修复**，13–16 fps | 本轮 §2.1；[perf 文档](../perf/2026-12-11-real-device-near-body-frame-budget.md) |
| GPU 窗面 / 圆面不可用 | **降级中**（策略闸），近距只有 CPU 路径 | [BUG-0343](../bugs/BUG-0343-device-shader-graph-load-anr-and-runtime-abort.md) |
| 冷进程首次出舱必崩（`GPU_NO_RETIRE`） | **未修复**（4 次），只能测热态 | [BUG-0344](../bugs/BUG-0344-egress-gpu-no-retire.md) |
| 进 T3 单帧冻结（5101.9 ms） | 观察中（甲 + 装配降档 + 槽位预热已实施） | [BUG-0349](../bugs/BUG-0349-t3-assembly-single-frame-freeze.md) |
| 下降段 LOD 换级导致 T3 永不接管 | 观察中（四方案待拍板） | [BUG-0350](../bugs/BUG-0350-descent-lod-rekey-blocks-t3-takeover.md) |
| 地表 Stage 合成天空着色器 22–55 ms/帧 | 未修（B 类：需先补设计） | [perf §7.8](../perf/2026-12-10-real-device-frame-probe-plan.md) |
| 跃迁红移水幕重建 | 已修（build 2.458 ms 达标；upload 8.4–10.1 ms 仍超 8 ms 条文） | [BUG-0355](../bugs/BUG-0355-warp-curtain-rebuild-eats-frame.md) |
| 进档帧：`warpShear` 106–191 ms ×5、船尾星系建模 650–673 ms | 观察中（B 类需先补设计） | [BUG-0357](../bugs/BUG-0357-galaxy-departure-model-build-blocks-frame.md) |
| 舷窗挖孔阻塞主线程 | 已修（真机最长间隔 111.1 ms） | [BUG-0356](../bugs/BUG-0356-room-carve-blocks-main-thread.md) |
| 唱片机图集主线程 ANR | 已修 | [BUG-0342](../bugs/BUG-0342-disc-atlas-baked-on-main-thread-anr.md) |
| BGM 合成 32.57 s（计划 2–4 s） | 未修（不影响帧率） | [perf §7.1](../perf/2026-12-10-real-device-frame-probe-plan.md) |
| 浏览器窗口 GPU 86% / 44.7 fps | 平台侧，已记录 | 同上 §7 |
| `media source` 切源冻结约 1.9 s | 未修 | 同上 §7.1 |
| GPU 窗面未就绪期每帧建网格 | **已修（本轮）** | [BUG-0358](../bugs/BUG-0358-gpu-surface-mesh-rebuilt-when-material-not-ready.md) |

## 3. 真机调试链路（Wi-Fi，权威脚本）

> 真机是独占资源：**每轮开工都要开发人员一句新的明确授权**；说停就立刻停。

```powershell
# 0) 一次性前提：USB 插上，设备已授权本机调试（无授权则脚本报"没有可用真机"）
adb devices

# 1) 开无线通道（设备端 adbd 端口 8020，本机约定；AOSP 默认 5555 不要用）
powershell -File tools\device\wifi-debug.ps1 -Action start
powershell -File tools\device\wifi-debug.ps1 -Action status
#    成功后 serial 形如 192.168.31.124:8020；状态落 artifacts\device-state\wifi-debug.json
#    设备重启后端口失效（persist.adb.tcp.port 为空）⇒ 必须重新 start

# 2) 开一轮测试会话（装包 + 起双路日志：宿主流式 + 设备侧滚动）
powershell -File tools\device\test-session.ps1 -Action start -Label "登录-15km"
powershell -File tools\device\test-session.ps1 -Action start -SkipDeploy   # 只开日志
powershell -File tools\device\test-session.ps1 -Action status

# 3) 之后所有 adb 命令都必须带 -s 显式指定，避免打到模拟器上
$adb = "C:\Users\LXZ-W\AppData\Local\Android\Sdk\platform-tools\adb.exe"
& $adb -s 192.168.31.124:8020 install -r app\build\outputs\apk\debug\app-debug.apk
& $adb -s 192.168.31.124:8020 shell am start -n com.spacetraveler/.platform.LaunchActivity `
    --ez com.spacetraveler.extra.OPEN_STAGE true
#    注意：Activity 是 com.spacetraveler/.platform.LaunchActivity；
#    com.spacetraveler.MainActivity 不存在（会报 Error type 3）

# 4) 应用内调试通道（与 adb 端口 8020 无关，是 app 自己的 HTTP 口 8766）
$send = { param($c) (Invoke-WebRequest ("http://192.168.31.124:8766/cmd?c=" +
    [uri]::EscapeDataString($c)) -UseBasicParsing -TimeoutSec 25).Content }
& $send "status"; & $send "perf on"; & $send "perf reset"
Start-Sleep 16
& $send "perf report"          # 模块汇总；嵌套切片不能相加
& $send "perf report raw"      # 逐切片明细
#    冷启动后 HTTP 口要等 Stage 就绪（实测约 25–35 s），期间会"无法连接到远程服务器"

# 5) 收工（必须先停会话，再断无线、还原 USB 模式）
powershell -File tools\device\test-session.ps1 -Action finish
powershell -File tools\device\wifi-debug.ps1 -Action stop
```

**采帧的常用指令**（app 内）：`land 15000 2` / `landing start` / `landing status` /
`render gaze`（含"曲壳带光栅化：画 / 省 / 输入未变省"累计值）/ `surface gpu status` /
`face window body <下标>` / `porthole list` / `room status` / `log on`。

## 4. 文档落点

| 文档 | 新增内容 |
| --- | --- |
| [`docs/bugs/BUG-0358-gpu-surface-mesh-rebuilt-when-material-not-ready.md`](../bugs/BUG-0358-gpu-surface-mesh-rebuilt-when-material-not-ready.md) | 新建：现象 / 根因 / 修复 / 真机日志判据 / 复测清单 / 教训 |
| [`docs/bugs/README.md`](../bugs/README.md) | 症状表 + 索引表各一行（BUG-0358） |
| [`docs/perf/2026-12-11-real-device-near-body-frame-budget.md`](../perf/2026-12-11-real-device-near-body-frame-budget.md) | 新建：近天体带真机帧预算复查 + 四条候选改法 |
| [`docs/perf/README.md`](../perf/README.md) | 索引表一行 |
| [`docs/requirements/notes-2026-12-11.md`](../requirements/notes-2026-12-11.md) | 本轮需求清单 |

**索引校验**：已通过（2026-12-11，`python tools/index/build_index.py --check` 退出码 0）。
`symbols.*` 的 diff 很大（+3053/−1353），因为上一版索引早于本日全部改动，本次是**一次性对齐工作树**，
不是本轮代码的形状变化。

**README 第 6 节**：无需更新（8020 / 8766 / 宿主 `192.168.31.125` 与头显 `192.168.31.124` 均已记录）。

## 5. 未完成工作

| # | 事项 | 前置条件 |
| --- | --- | --- |
| 1 | **T2 光栅切片粒度 vs 25 ms 帧预算**：先读 ADR-0017 §6.5 与 `landing-and-terrain.md` §6.5.1，确认"过渡期清晰度 vs 帧率"口径，再决定改 `SURFACE_VIEW_SLICE_COUNT` / 自适应行数 / 近天体带降分辨率 | 设计口径确认（B 类可能需开发人员拍板） |
| 2 | **T2 每纹素 25 µs 的成本拆解**：高度场 / 地貌槽 / 反照率 / 细节层各占多少（用 `perf` 做不到，需要临时探针或分步关层） | 需要新探针；注意 `perf module` 不能关 T2 |
| 3 | **下降全程读数**（`landing start` 3000 m → 5 m）：T2 + T3 叠加、LOD 换级（BUG-0350）与接管门 | 真机授权；`terrain path ring`、`log on` |
| 4 | BUG-0344 冷启动出舱崩溃（阻断"冷启动首次出舱"的一切性能读数） | 需要定图层/着色器取证方案，1.5 s 内关层是当前唯一存活路径 |
| 5 | BUG-0350 四方案拍板、BUG-0357 与地表合成天空的 B 类设计补齐 | 开发人员决定 / 补 `docs/design` |
| 6 | 索引结账：`python tools/index/build_index.py --check` | 无（本轮已在新会话里改代码，必须重跑） |

## 6. 注意事项（踩坑与硬约束）

- **PowerShell `$pid` 是只读变量**：`$pid = (... pidof ...)` 会报
  `无法覆盖变量 PID，因为该变量为只读变量或常量` 并**静默沿用宿主进程号**，
  日志会抓到错误的进程。用 `$appPid` 这类名字。
- **`perf report` 的"合计"是嵌套切片相加**：`systemCruise ⊃ cruiseSurfaceBand ⊃ t2Raster`，
  相加会得到"帧体 245%"这种数；判读只看**单个最大项**与嵌套关系。
- **`surface gpu product off` 不是 GPU 的 A/B**：GPU 路径本来就没工作（材质未就绪），
  两个读数差异在噪声内，别拿它证明"GPU 拖慢"。
- **`surface world cloud off` 在合成天空路径上不省帧**：它只把 coverage 置 0，全屏片元照跑；
  要判云开销必须 `cloud gpu on|off`（换实现）。
- **`media status` 是过期探针**：判窗口开没开要看 `media browser` 的 `模式=` 与 `Browser: 页面像素 ...`。
- **`am force-stop` 后重启**：HTTP 口要 25–35 s 才恢复；`porthole list` 曾出现孤儿窗 `9001`
  （`图=无 四边形=隐藏`），房间重扫后消失 ⇒ 读数异常的窗口先查 `porthole list`。
- **`am start` 必须用 `.platform.LaunchActivity`**，`.MainActivity` 不存在。
- **单元格位是 `READY` 但窗"墙=悬浮"**：房间重扫未完成时窗不挂墙，T2 数字会失真；先 `room status` 确认。

## 7. 不要做

- ❌ 没有开发人员本轮的明确授权就上手真机（"设备连着"不算授权）
- ❌ 把本轮 56.6 ms 与上一构建的 239 ms 直接当 A/B 归因（BUG-0358 的帧率收益未归因）
- ❌ 用模拟器数字填真机预算
- ❌ 把 `perf report` 的嵌套切片相加当帧体
- ❌ 在没读 ADR-0017 §6.5 / `landing-and-terrain.md` §6.5.1 之前改 T2 抽帧与分辨率参数（那就是"用改代码代替对设计"）
- ❌ 用 `surface gpu product off` 或 `surface world cloud off` 当"关掉 GPU/云"的判据
- ❌ 改完代码不跑 `:app:testDebugUnitTest`（本轮已由 `HostBudgetTest` 拦下一次函数数超 1 的生产者）
