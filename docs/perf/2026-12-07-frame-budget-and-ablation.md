# 性能报告 2026-12-07：帧预算、执行顺序与逐模块消融

- 环境：PICO 模拟器（Pico AVD / Android 16 / 4 逻辑核 / 60 Hz），debug 包，冷启动后第一轮
- 应用：`com.spacetraveler`（BOM 6.2.8），`HEAD=2b55462` + 本轮 `perf children` 读数改动
- 档位：**全部 `模拟器已验证`**。GPU 只能取宿主计数器（KB C48），**不得当性能预算**；真机数字仍是 `未验证`
- 数据来源：`perf on` / `perf report` / `perf report raw` / `perf order` / `perf modules` / `res` / `perf children`

> 一句话结论：**我们的主线程每帧只花 6.8–16 ms，整机 CPU 只用到 12–20%（4 核里的不到 1 核）；
> 卡顿不是"算不过来"，而是"帧体 + 每帧交接（present / 合成 / Gecko Surface）"超过了 16.7 ms，
> 于是掉到 33 ms 的节奏。** 浏览器网页视频在播时帧体 9.6 ms、宿主 3D 引擎只用 18–25%、
> 主线程 39% —— 三个都没满，帧间隔却是 25 ms。

---

## 1. 场景与总览

| # | 场景 | 帧间隔均 / p95 | 帧体均 | CPU 单核 / 整机 | 主线程 | 宿主 GPU 3D |
| --- | --- | --- | --- | --- | --- | --- |
| A | 舱内静止（出生点、0 速度、15 天体） | 17.1 ms / 16.7 → **58.5 fps** | **6.8 ms** | 67.8% / 17.0% | 42.3% | 未采 |
| B | 打开浏览器窗口（内置「流媒体播放」页） | 17.7 ms / 33.3 → 56.5 fps | 7.0 ms | 61.2% / 15.3% | — | 未采 |
| C | 浏览器网页 + 页内 180° SBS 视频在播 | 25.1 ms / 33.3，最大 50 → **39.9 fps** | **9.6 ms** | 65.6% / 16.4% | 39.1% | **17.7–24.8%** |
| D | 火星近旁（半角 14° → 悬停 166 km） | 25.4 ms / 33.3 → 39.3 fps | **11.0 ms**（更近时 16.1） | 64.4% / 16.1% | 41.4% | **36.8–72.5%** |
| E | 沉浸 180° 播放 Stage（球面换视野） | 该 Stage **无帧统计**（见 §6） | — | 本进程 26.9% + media 11.5% + gpu 15.3% = **54% 单核 / 13.5% 整机** | — | 未采 |

- 「帧体」= 我们在帧回调里从进入到返回的时间（`FrameBudgetMeter`），**不含**引擎渲染、合成与 present。
- 「CPU 单核」100% = 一个核跑满；「整机」= 再除 4 核。两者同时给，避免"只用 16% 却卡"被误读。
- 场景 C 与 D 的 p95 都落在 33.3 ms，即**四成以上的帧掉到 30 fps 节奏**——用户说的"卡顿"就是这个形态，
  不是偶发长帧。

---

## 2. 逐组件每帧耗时（场景 A：舱内静止）

`perf report`（724 帧窗口）：

| 模块 | 均摊/帧 | 占帧体 | 最贵的切片 |
| --- | --- | --- | --- |
| flight（基线，不可关） | 3.53 ms | 52% | `systemCruise` 2.32 / `cruiseProximity` 0.57 / `warpShear` 0.51 |
| sky（背景天空球） | 1.74 ms | 26% | `cruiseSkyUpdate` 0.94 / `skyProxy` 0.77 |
| telescope（望远镜装配 + 像面） | 1.42 ms | 21% | `telescopeView` 1.17 / `teleCrosshair` 0.13 |
| terrain（地形 + 水体同一次绘制） | 0.78 ms | 11% | `cruiseSurfaceBand` 0.40 / `bandGeom` 0.22 |
| hud（四面板 + 光标） | 0.46 ms | 7% | `updateHud` 0.46 |
| cockpit（轮盘 / 推杆 / 托盘） | 0.43 ms | 6% | `cockpit` 0.43 |
| starmap（全息沙盘） | 0.31 ms | 5% | `starMap` 0.31 |
| bodies（天体模型 / 分级） | 0.28 ms | 4% | `renderTiers` 0.16 / `cruiseSkyBodies` 0.12 |
| nav（导航球 + 轨道环） | 0.19 ms | 3% | `updateNavSphere` 0.18 |
| porthole（建窗 / 判档 / 跟眼） | 0.11 ms | 2% | `windowCull` 0.04 / `followEye` 0.03 |
| light（系统光照） | 0.07 ms | 1% | `cruiseLight` 0.07 |
| dust（星尘拖尾） | 0.01 ms | 0% | 静止时为 0；接近行星时见 §5 |

场景 C（浏览器网页 + 视频在播）的逐切片前 15 名：

| 切片 | 均摊/帧 | p95 | 最大 |
| --- | --- | --- | --- |
| `systemCruise` | 2.14 ms | 3.73 | 7.18 |
| `telescopeView` | 1.17 ms | 2.99 | 4.93 |
| `cruiseSkyUpdate` | 0.80 ms | 1.67 | 3.18 |
| `warpShear` | 0.80 ms | 2.55 | 3.16 |
| `skyProxy` | 0.61 ms | 1.34 | 2.70 |
| `updateHud` | 0.56 ms | 1.07 | 2.23 |
| `cruiseProximity` | 0.55 ms | 0.93 | 1.75 |
| `cockpit` | 0.49 ms | 0.90 | 1.43 |
| `starMap` | 0.35 ms | 0.69 | 1.35 |
| `cruiseSurfaceBand` | 0.30 ms | 0.71 | 4.96 |
| `bandGeom` | 0.28 ms | 0.68 | 4.67 |
| `updateNavSphere` | 0.21 ms | 0.40 | 0.71 |
| `renderTiers` | 0.16 ms | 0.33 | 0.70 |
| `cruiseSkyBodies` | 0.14 ms | 0.30 | 0.51 |
| `advanceSession` | 0.14 ms | 0.26 | 0.61 |

> 浏览器内核与播放器**没有行**：网页排版与合成在 Gecko 子进程，解码在 `:media`，
> 我们的帧体里一行代码都没有。它们的代价只出现在 `perf children` 与帧间隔上（§4）。

---

## 3. 执行顺序：哪些必须串行，哪些可以并行

`perf order` 输出 35 段，每段自带"为什么必须排在这里"。归纳成四类：

### 3.1 硬顺序（写读同一条链，动一下画面就错）

| 链 | 段 | 依据（摘自 `FrameStage.why`） |
| --- | --- | --- |
| 舷窗链 | `portholeBuild` → `skyLayers` → `windowCull` → `worldContentTier` → `followEye` | 新建的窗本帧就要被判档；先跟眼再判档会白写一次 ECS；球心落后于眼睛 = 几何错误 |
| 飞行链 | `advanceSession` → `preloadBodies` → `handleWarpExit` → `systemCruise` → `warpSkyHandoff` → `skyFollow` → `warpShear` → `proceduralSky` | 抵达帧要"先装天体、再处理抵达"；跟随要在同一帧接手新剖面；疾驰档进来就要停跟随 |
| 抖动 → 天球 | `updateShake` → `skyOrientation` | 天球朝向必须用本帧抖动偏移，反了就晚一帧 |
| 桌面 → 视线 | `cockpit`（早于 `flight ?: return`）、`portholeFaceSide`（早于飞行会话） | 没进入飞行时也要摆出杆位 / 判窗背面 |
| 抓握互斥 | `updateNavSphere` → `updateHud` | 同一颗握持键不能同时拖两颗球 |
| 抵达 → 星图 | `handleWarpExit` → `systemCruise` → `starMap` | 抵达那一帧 location 才刚更新 |

### 3.2 可以降频（不改变画面正确性，只改变更新率）

| 段 | 现状 | 可降频的依据 | 风险 |
| --- | --- | --- | --- |
| `telescopeView` 1.17–1.9 ms | 每帧 | 像面是一张贴图；镜筒没转、倍率没变时内容不变（`telePointing`/`teleSample` 可作"变没变"判据） | 转动镜筒时降到 30 Hz 会看到一顿 |
| `skyProxy` 0.61–0.9 ms | 每帧 | 窗外侧代理球只跟船位 / 姿态，静止或匀速时可隔帧 | 高速接近时滞后一帧会让代理球与真实天体错位（要按角径定阈值） |
| `updateHud` 0.46–0.67 ms | 每帧 | 读数是文本，1 Hz 级也够（`hud` 已有开合与逐屏展开状态） | 视线展开 / 抓球期间要恢复每帧 |
| `starMap` 0.31–0.47 ms | 每帧 | 沙盘只有在位置 / 锁定变化时才需要重排 | 抵达帧必须立即更新（顺序依据已写明） |

这四条都**没有**实现，属于"可做但需要判据"的优化候选。

### 3.3 已经移出主线程 / 已在后台的

- `t2Upload`（曲壳贴图上传）：`ST-T2-Upload` 线程（KB C50）。
- HUD 贴图重建：`hudUploadExecutor`（KB C50 补充）。
- 地形流式生成：`ST-Schedule` 线程池（`ST-Schedule-1` 在热线程里常驻 2–3%）。

### 3.4 可以并行的判断（结论：**暂时不做**）

- 帧内 35 段里 30 段在写同一个 ECS 世界，且大部分互相读结果；把任何一段搬到工作线程都要先证明
  "它只写自己的实体子树"。
- 实测代价只有 6.8–16 ms，且**不是**当前的瓶颈（§1 的 CPU 数字），并行化收益是"省 2–3 ms 帧体"，
  代价是一整套跨线程所有权规则 —— 与 `modular-decoupling` 的"只为已出现的第二个实现抽接口"冲突。
- **唯一值得先做的是降频（§3.2），不是并行。**

---

## 4. CPU / GPU 与多核：谁真的忙

### 4.1 三个"都没满"的读数（场景 C，浏览器网页 + 视频在播）

| 量 | 读数 | 折算 |
| --- | --- | --- |
| 本进程 CPU | 65.6% 单核 | 16.4% 整机（4 核） |
| 主线程（AndroidUI） | 39.1% | 0.39 核 |
| 子进程合计 | 14.1% | `tab37` 6.6 + `media` 3.8 + `gpu` 3.8 |
| **本应用合计** | **79.7% 单核** | **19.9% 整机** |
| 宿主 GPU 3D 引擎（qemu） | 17.7–24.8% | 模拟器整机口径，含系统 UI |

`top -H` 同口径对照（同一时刻）：主线程 38.4%、RenderThread 7.6%、另一线程 3.8%。

**结论**：4 核里连一个核都没跑满。多核"没发挥"不是因为线程池不够，而是因为
**帧体天生是单线程顺序链**，剩下的一半时间在等平台 present / 合成。
把链拆到多核只会让"等"的比例更高。

### 4.2 GPU 随内容变化（宿主计数器，KB C48）

| 场景 | 宿主 3D 引擎 | 帧率 |
| --- | --- | --- |
| 舱内远处（火星半角 3°，地形带在画） | 20.0–24.2% | 45.6 fps |
| 火星近旁（半角 14° / 悬停 166 km） | 36.8 / 72.5 / 69.2% | 28–39 fps |
| 浏览器网页 + 视频在播（远处） | 17.7–24.8% | 39.9 fps |

靠近行星时宿主 GPU 上到 70%、帧率掉到 30 附近 —— 这一段的代价确实在**片元**（地形 / 云 / 大气），
与主线程的 `cruiseSurfaceBand` 2.5–3.0 ms 是两回事。KB C48 的 2026-11-09 基线（3.8–6.5%）是
"只有星空 + 舷窗"的场景，**不能**拿来当"地形很便宜"的依据。

---

## 5. 逐模块消融（`perf module <key> off`）

### 5.1 方法上的两个坑（先看这段，否则读数会被误读）

1. **舱内静止场景分辨不出差异**：帧间隔被 60 Hz vsync 钉住，关掉任何一个模块都在 56–59 fps 之间跳，
   与噪声同量级（11 个模块的帧体落在 6.2–7.4 ms）。
2. **"正在逼近"的场景会漂**：第一次消融时飞船正以 300 km/s 逼近火星，11 次测量里
   `systemCruise` 从 5.4 ms 涨到 9.0 ms，所有差值都被时间趋势污染。
   **必须先把场景钉死**（`tier sublight` + `lever 0.5`，速度 0），再做 A/B。

### 5.2 稳定机位（火星上方 166 km 悬停）的读数

基线两次（窗口各 8 s）：**16.1 ms / 14.2 ms**，即本机位噪声约 **±1.9 ms**。

| 关掉的模块 | 帧体均 | 与基线(15.2)差 | 同窗口该模块切片 |
| --- | --- | --- | --- |
| terrain | **12.4 ms** | **−2.8 ms** | 3.0–3.6 → 0.001 |
| cockpit | 12.9 ms | −2.3 ms | 0.59（差值与切片不符，见下） |
| starmap | 13.3 ms | −1.9 ms | 0.47 |
| nav | 13.5 ms | −1.7 ms | 0.32 |
| hud | 13.7 ms | −1.5 ms | 0.66 |
| light | 13.7 ms | −1.5 ms | 0.11 |
| sky | 14.5 ms | −0.7 ms | 3.27（切片远大于差值） |
| bodies | 14.5 ms | −0.7 ms | 0.43 |
| telescope | 14.6 ms | −0.6 ms | 2.06（切片远大于差值） |
| dust | 14.2 ms | −1.0 ms | 0.02 |
| porthole | 14.8 ms | −0.4 ms | 0.13 |

**只有 terrain 的差值（−2.8 ms）超过噪声（±1.9 ms）且与切片量级一致。**
其余模块的差值与切片对不上（`sky`/`telescope` 切片 2–3 ms，差值却 <1 ms），说明这些窗口里
`systemCruise` 自身的抖动（5.4–9.0 ms）把差值淹没了。

→ 结论：**这个机位上可被消融证明的只有地形（同一次绘制含水体）**；其它模块的单价请直接读 §2 的
切片均摊值（同一帧内实测，不受窗口间漂移影响）。

### 5.3 组合关掉是有效的（浏览器场景，配对实验）

同一时刻、同一页面，只改开关：

| 状态 | 帧间隔均 | 帧体均 | 帧率 | CPU 单核 |
| --- | --- | --- | --- | --- |
| 全开（浏览器网页 + 视频在播） | 25.1 ms | 9.6 ms | 39.9 fps | 65.6% |
| 关 telescope + sky + terrain | **17.9 ms** | **4.8 ms** | **55.8 fps** | 49.8% |

帧体少 4.8 ms，帧间隔少 7.2 ms，帧率 +16 fps。
**这是本轮最有行动价值的一条**：帧体与帧间隔近似 1:1.5 传导，主线程每省 1 ms 约等于
帧间隔省 1.5 ms（在 25 ms 这个区间）。

---

## 6. 未验证 / 缺口（下一轮必须补）

| 缺口 | 影响 | 修法 |
| --- | --- | --- |
| **地表 Stage（T3）没有帧统计** | "天体世界地形 / 天空 / 云 / 水"的每帧代价只能看宿主 GPU 与帧间隔，`perf` 无切片 | 在 `SurfaceStage.frame` 里接 `FrameBudgetMeter` + `SectionMeter`，并给 `SurfaceWorldRig.update` 加 `SF/` 切片 |
| **沉浸播放 Stage 没有帧统计** | 场景 E 只能报进程 CPU，报不出帧率 | 同上，`MediaImmersivePage` 的帧回调里记一次 |
| 宿主 GPU 是"模拟器整机"口径 | 含系统 UI 与空间运行时，不是 app 独占 | KB C48 已写明，不要当 app 的 GPU 预算 |
| 真机数字 | 全部 `未验证` | 真机复跑 §1 的五个场景 |
| `perf module` 关掉后**不撤画面**（只停主线程更新） | 消融只证明 CPU 侧；GPU 侧要靠 `visualOffCommand` 或 `sky cloud off` 等既有指令 | 已在 `PerfModule` 注释写明 |

---

## 7. 复现命令

```powershell
# 装包 + 进场景（Stage 是 3D 空间，input tap 打不进去，必须走这个 extra）
.\gradlew.bat :app:installDebug
adb shell am start -n com.spacetraveler/com.spacetraveler.platform.LaunchActivity `
  --ez com.spacetraveler.extra.OPEN_STAGE true

# 开统计 → 跑场景 → 取报告
.\tools\debug\send-command.ps1 "perf on"
.\tools\debug\send-command.ps1 "perf report"          # 模块汇总
.\tools\debug\send-command.ps1 "perf report raw 30"   # 逐切片
.\tools\debug\send-command.ps1 "perf order"           # 35 段顺序 + 依据
.\tools\debug\send-command.ps1 "perf children"        # 本进程 vs 子进程（浏览器 / 播放器）
.\tools\debug\send-command.ps1 "res"                  # 帧间隔 / 内存 / 热线程

# 消融（先钉死场景，否则读数会漂）
.\tools\debug\send-command.ps1 "tier sublight"
.\tools\debug\send-command.ps1 "lever 0.5"
.\tools\debug\send-command.ps1 "perf module sky off"
.\tools\debug\send-command.ps1 "perf module all on"

# 宿主 GPU（KB C48）
$qemu = (Get-Process -Name qemu-system-x86_64).Id
(Get-Counter '\GPU Engine(*)\Utilization Percentage').CounterSamples |
  Where-Object { $_.InstanceName -like "*pid_$qemu*engtype_3d" }
```

---

## 8. 下一步（按收益排序）

1. **`systemCruise` 是最大单项（2.1–8.5 ms，随天体数 / 接近度上涨）**：先量它在
   "15 天体、距离 > 1 AU"和"贴地"两种情形下各花在哪（可见性 / 角度 / 环形速度），
   再决定降频还是缓存。这一条比任何并行化收益都大。
2. **`telescopeView`（1.2–1.9 ms）改成"镜筒变了才渲"**：判据现成（`telePointing` 已算方向）。
3. **`skyProxy`（0.6–0.9 ms）按"船位变化阈值"隔帧更新**。
4. **补 T3 / 沉浸 Stage 的帧统计**（§6），否则"地形 / 云 / 水 / 播放器"永远只能给区间估计。
5. 真机复跑 §1，把"模拟器 39.9 fps"换成真机数字，再决定要不要做 §3.2 的降频。

