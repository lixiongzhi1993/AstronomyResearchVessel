# BUG-0344：GPU 停止 retire（Adreno 840 / Vulkan）→ 进程被内核杀掉

> **2026-12-14 补**：同一机制在**舱内 Stage** 也复现了（不是地形专属，见 §3.3）。
> 文件名保留 `egress-` 前缀只为不破坏既有链接，实际范围已扩到"任何 Stage 长时间高负载"。

- 发现：2026-12-10 真机（PICO Space Pro `PB3110MGLB140225B`，Adreno 840，`GLES 3.2 V@0855`），
  用户场景：自动降落到火星 5 m → `egress` 出舱
- 所属模块：`content`（`SurfaceStage` 首帧装配）、`surface/adapter`（地形 / 天空 / 云材质）
- 与 [BUG-0343](BUG-0343-device-shader-graph-load-anr-and-runtime-abort.md) 的关系：**不同现象**（那条是平台编译器
  `SIGABRT`，本条是 GPU 不提交完成信号后被内核杀进程），但**可能同源**（都指向"材质图在本机编译/执行不可靠"），
  目前**未定位到具体 shader**，两条记录互相引用但**不合并**。
- 档位：现象与杀进程机制 `真机已验证`；**根因 `未验证`**（已把范围从六个图层压到四个装饰层，
  见 §3.1，仍需关层预置项才能指名单一图层）。

## 1. 现象

| 关键词 | 形态 |
| --- | --- |
| 一贴地就闪退 / 出舱后十几秒进程没了 / 回到系统桌面 | 用户可见 |
| `GPU_NO_RETIRE` / `STAB_GPU_REASON=GPU_NO_RETIRE` / `ctx_type: vulkan` | 内核 kgsl 事件 |
| `kill_attempted: 1` / `kill_success: 1` / `exit_confirmed: 1` | 内核直接杀进程，**没有** Java 异常 |
| `SURFACE-STAGE: 首批地形在画 块=1/63 …` 之后日志戛然而止 | 死前最后一条应用日志 |
| **舱内待机 / 场景已经很卡时**，进程突然消失、回桌面；死前应用日志停在最后一条普通行（如 `PUFF-DBG …`），之后**没有任何 `FRAME:` 行** | 2026-12-14 舱内复现形态（§3.3） |

**不成立的行为**：

- 不是 ANR：`am_anr` 事件里没有这一条；
- 不是 JS/Kotlin 崩溃：`logcat` 无 `FATAL EXCEPTION`、无 `AndroidRuntime`；
- 不是运行时被杀：同一次事故里 `com.pico.spatial.runtime` **存活**，只有我们的进程消失。

## 2. 复现条件

| 项 | 内容 |
| --- | --- |
| 环境 | 真机，debug APK，无线 adb |
| 前置 | 舱内 → `land 8 3`（火星 8 m）→ `landing start` → 降到 10 m、判定 READY |
| **硬前置（2026-12-10 第二轮补）** | `landing status` 必须是 `模式=LANDING 阶段=DOCKED`。若是 `模式=FLIGHT 阶段=DOCKED`，`egress` 会被拒（回「需要先在 T3 贴地带」）。取法：`landing takeoff` → 等 100 m → `landing start` → 约 21 s 到 DOCKED |
| 步骤 | `egress` → 等 `STAGE-OPEN[出舱 → 地表]: 平台接受（style=Mixed, id=SurfaceStage）` |
| 频率 | **冷进程首次出舱 4/4 必崩**（05:22 + 20:32 + 20:48 + 20:51）；**热态重出舱 2/2 存活**；**冷进程首次出舱 + 出舱后 1.5 s 内关掉 dome/cloud/ship/indicator 1/1 存活** |

时间线（2026-12-10）：

```
05:21:59.761 STAGE-OPEN[出舱 → 地表]: 平台接受（style=Mixed, id=SurfaceStage, 第 1 次）
05:22:01.107 SURFACE-STAGE: 地表世界已装配（交接：天体=火星 … 半径=3389372m 种子=918292 …）
05:22:04.173 SURFACE-STAGE: 已接手调试指令通道
05:22:06.370 SURFACE-STAGE: 飞船装配阶段结束（… curtain=LOADING, terrainReady=false）
05:22:07.540 SURFACE-STAGE: 形象装配阶段结束
05:22:09.637 SURFACE-STAGE: 首批地形在画 块=1/63 眼高=0.80m 遮罩=LOADING
05:22:25.625 am_proc_died: [0,31517,com.spacetraveler,0,2]
05:22:36     dropbox GPU_NO_RETIRE  pid=31517  thread_name=AndroidUI  ctx_type=vulkan
```

## 3. 根因

**已确定的机制**：kgsl（Adreno 840）在 11 s 内没等到 Vulkan 提交的 fence 完成信号，
判定 GPU 挂死，直接 `kill` 掉提交方进程（这是驱动级保护，进程内无法捕获）。

**未定位的部分**：是哪一次提交挂死。候选（按怀疑度排序）：

1. 地形块材质（T3 `TerrainChunkMaterial`，20 端口 + 32 位整数哈希噪声）首次上传；
2. 云穹顶（体积云 shader）；
3. 大气散射穹顶。

### 3.1 2026-12-10 第二轮：图层 A/B 把范围从"六个图层"压到"四个"

| 配置 | 结果 |
| --- | --- |
| 冷进程首次出舱、**全图层默认** | 4/4 崩（12 s / 32 s / 4 s 内 / 16 s） |
| 冷进程首次出舱、出舱后 **1.5 s 内**关掉 `dome`+`cloud`+`ship`+`indicator`（只留 terrain） | **存活 72 s+**，帧 33.3/44.4 ms |
| **热态重出舱、全图层默认** | **存活 64 s+**，帧 22.2 ms |

⇒ ① `terrain` 单独在画**不触发**挂死；② 崩溃**不需要一直开着**，只要"首次建件 + 首帧提交"那一段经历过即可；
③ 热态之所以不崩，是因为第一次出舱已经把四个装饰层的资源建过一遍（且随后 `穹顶[vis]` 一直是 `关`）。

**仍未能指名单一图层**，原因是关层的窗口只有 1–2 s：`surface world <层> off` 在地表 Stage 接管前会回
「不属于飞行类」（分流竞态），而第 3 次复现里 Stage 根本没就绪就崩了。
下一步不是继续二分，而是**先把关层做成可预置的存档项**（出舱前就生效），否则这个 A/B 做不完。

## 3.2 2026-12-10 深夜：关层预置生效后，单层归因**不成立**，重心移到合成天空着色器

先落了「关层预置项」（`DebugSwitches.surfaceLayerPreset`，舱内即可设、出舱时由 `SurfaceWorldRig`
的 `debug*Visible` 初值读取），于是冷进程首次出舱终于可以带着预设做 A/B：

| 冷进程首次出舱的预设 | 结果 | 帧时 |
| --- | --- | --- |
| `cloud=off`（其余默认，GPU 合成天空仍在） | **存活 64 s+** | 166–244 ms（3–6 fps） |
| `dome=off`（云打开） | **存活 64 s+** | 166–244 ms |
| 全默认 + `cloud gpu off`（CPU 天空） | **存活 72 s+** | 200–300 ms |

⇒ **单层归因不成立**：`cloud` 与 `dome` 各自单独关掉都不崩，"关掉某一层就活"这条推断被推翻。
同时三次冷启都极慢（3–6 fps），而**慢本身没有杀死进程**，说明"fence 超时"不是稳态负载造成的，
更像是首帧那一次"着色器首次编译 + 满屏步进"的突发。

**当前最强嫌疑：GPU 合成天空着色器**（全屏片元体积步进）。依据：

1. 逐层归因显示它是唯一的大头：其他六层全关时它仍值 22–55 ms，关掉（`cloud gpu off`）后
   地表 Stage 空载底是 **11.1 ms**（见 `docs/perf/2026-12-10-real-device-frame-probe-plan.md` §7.8）；
2. 它也是唯一能把 GPU busy 打到 99.2% 的单次提交；
3. 与 [BUG-0167](BUG-0167-t3-has-no-volumetric-clouds.md)、
   `docs/design/parallax-texture-cloud-plan.md` §1 的 F1–F3 同源（那个着色器本身是元凶）。

⚠️ **诚实记录**：今夜 3 次冷启（含全默认 + CPU 天空）**都没有复现崩溃**，与早前 4/4 必崩不一致。
差异项没有隔离（设备已连续运行约 2 小时、太阳相位/昼夜不同、`cloud gpu` 取值不同），
所以本条的"冷 4/4 崩"仍按**早前那次会话的事实**记，不能当作可重复的判据。

### 3.3 2026-12-14：舱内 Stage 同样复现 ⇒ 不是地形专属

**场景**：`am start … --ez com.spacetraveler.extra.OPEN_STAGE true` 进舱内 Stage，等场景装好
（约 17 s）→ 发调试指令 `bird status` / `bird summon`（宠物机械翠鸟 STT 联调）。

**结论先行**：机制与地表那 4 次**完全一致**（同一个 `fault_code=0x00A00100` / `reason=GPU_NO_RETIRE`
/ `ctx_type=vulkan` / `stabd` 直接 `SIGKILL`），但地上一块地形都没有 ⇒ **§3.1 的"装饰层（dome/cloud/ship/indicator）"
不可能是唯一触发源**，触发条件是"这个进程的 GPU 负载长时间顶格"，不是某个地表图层。

| 时刻 | 事件 |
| --- | --- |
| 07:20:40.95 | 已经在 `FPS=26/90`、`FrmGpu=66.67ms`、`GPU=99%/902Mhz`、`GPUTemp=59.3C`、`FrmLate=96` |
| ~07:20:34.7 | **GPU 最后一次有进展**（由 42.69 的 `no_progress=8000ms` 反推） |
| 07:20:41.051 | `HUD 开合(hud-2): EXPANDING → SHOWN`（四块 640×512 面板） |
| 07:20:41.06 | 我发 `bird summon`；应用日志到 `41.15 PUFF-DBG …` 之后**再没有一条 `FRAME:`** |
| 07:20:41.08 | `CreateVulkanTextureFromStagingBuffer: vkWaitForFences still pending after 3s`（texture 640×512 / 10 mip = HUD 面板尺寸，见 `hud/HudDeckRasterizer`）⇒ **主线程被这条同步等待按住** |
| 07:20:42.69 | `kgsl … hwsched stuck watchdog ctx=57 pid=32711 … no_progress=8000ms inflight=18 busy=99% gpu_fault=0x0`；随后 `hwsched stuck progress … sop=38 eop=38 count=1`、`CP_IB1_BASE … is not found in the ringbuffer` |
| 07:20:42.744 | `stabd: gpu uevent: no-retire detected, fault_code=0x00A00100 pid=32711 … thread=AndroidUI` → `send SIGKILL` |
| 07:20:43.03 | `Process com.spacetraveler (pid 32711) has died: fg TOP`；`kill_sent=1 kill_errno=0 exit_confirmed=1` |

**与 STT 的关系（排除项）**：GPU 在 `bird summon` 之前约 6 s 就已停止 retire；同窗口内 PPS 只走到
`PPSSdkConfig: get config result - GetPPSSDKConfigResponse{}`（空配置）与 `checkApiAvailable: check available key not exist, 5`，
没有 native 调用、没有异常 ⇒ **本次闪退与语音无关**（PPS 自身的阻塞问题另记）。

**被推翻的一个猜测**：日志里 5 条 `ROOM-OCC: 锚点 … 网格加载 成功 耗时=56–64ms` 是**一次性**扫 5 个锚点
（`RoomMeshOccluder.loadAnchorMeshes` 对 `candidates` 做 `map`），**不是重载循环**，不能当成本次卡死的原因。

**新的最强嫌疑**：舱内帧里 CPU 大头是 `ST/systemCruise` 40 ms + `ST/cruiseSurfaceBand` 35 ms（帧体 56 ms），
即**舷窗里那张行星表面带**；GPU 99% 与"全屏片元步进"同族，与 §3.2 的嫌疑一致，
只是这次它出现在**舱内舷窗**而不是地表 Stage。**仍未定位到具体 draw**（`/data/syslog/monitor/error_file_zip/stabd_0x00A00100_20261214072043`
是 `Permission denied`，用户版系统读不到；GPU snapshot 只落盘 `kgsl-1797204043-devcd8.bin`，同样不可读）。

**下一步（需要真机授权）**：舱内做 A/B —— 依次 `hud hide` / `tablet hide` / `sky cloud off` / `omni off` / `render tiers off`，
每步只读 `res status`（帧统计 + GPU）与 `PxrMetric` 的 `GPU=` / `FrmGpu=`，看是否从 99% / 66.67 ms 掉下来；
**先解决"舱内为什么 26 fps"比追挂死点更划算**，因为 8 s 不 retire 是"顶格负载持续"的结果，不是单次提交的偶然。

#### 3.3.1 2026-12-14 舱内 A/B 实测（同一次会话，`perf on` + `res reset/status`，每次 10 s 窗口）

| 配置 | 帧间隔均 | 帧体均（最大） | 实测 fps | GPU 占用 |
| --- | --- | --- | --- | --- |
| 全部默认（稳态） | 24–27 ms | 17–19 ms（104 ms） | 36–41 | 57–67% |
| `perf module terrain off`（停地表带重建） | 18.8 ms | 10.9 ms（19.9 ms） | 53.2 | 47.8% |
| 再 `cockpit occluder off`（关房间网格逐像素遮挡，锚点=55） | 22.1 ms | 12.5 ms（24.9 ms） | 45.2 | 38.4% |
| `hud hide`（其余全开） | 29.0 ms | 21.2 ms（67.5 ms） | 34.4 | 57.4% |

三条读数（同一进程、`stabd` 0 条、pid 不变）：

1. **舱内稳态就已经超预算**：90 fps 预算 11.1 ms/帧，我们的逻辑帧 17–19 ms、GPU 57–67%；
   出事的那个进程是 26 fps / 99% ⇒ 只是"同一份负载再往上顶一档"，不是异常输入。
2. **地表带（`cruiseSurfaceBand`）是最大单项**：关掉它 GPU 掉 19 个点、fps 从 37 涨到 53；
   它在窗口里的峰值是 **32–35 ms/帧**（`FRAME` 明细），与 §3.2 的"全屏片元步进"同族。
3. **`ST/updateHud` 单帧 320–324 ms**（HUD 展开那一下，四块 640×512 位图重画 + 上传）。
   这正是崩溃现场 41.08 那条 `vkWaitForFences still pending after 3s`（640×512 / 10 mip）的来源 ——
   GPU 已经死了的时候，HUD 展开会**同步等 3 s 以上**，把主线程彻底按住（之后再没有 `FRAME:` 日志）。

⇒ 近期可落地的两条"降顶"措施（不属于本次改动范围，先记录）：
① HUD 展开不要在主线程同步等贴图 fence（或改成"先画旧图、后台重画再换"）；
② 舱内近天体时把 `cruiseSurfaceBand` 的更新频率降档（现在每帧重建，峰值 32–35 ms）。

⚠️ 本轮**没有复现**崩溃：同一条启动路径跑了约 6 分钟，`stabd` 0 条、pid 1161 不变、
运行时的 `PxrMetric` 一直是 `FPS=90/90 FrmGpu≈8–10ms GPU=44–63%`。
所以"舱内必崩"**不成立**；能确认的只是"顶格负载 + 启动突发"那次撞上了驱动保护。

#### 3.3.2 2026-12-14 07:38–07:41：重装一次后**连续 3/3 冷启必崩**，卡死贴图换成 impostor 图集

**事实**：为验证 §3.3.1 末尾的"HUD 展开不要同步等 fence"那条改动，重新 `assembleDebug` +
`install -r`，然后同一条启动路径（`--ez …OPEN_STAGE true`）连跑 3 次：

| 次数 | 启动 → 死亡 | 证据 |
| --- | --- | --- |
| 7 | 约 30 s | `stabd_0x00A00100_20261214073806` |
| 8 | **19 s**（`appStartStatistics … duration:19s gone:true`） | 07:38:25.466 `no-retire detected … thread=AndroidUI ctx_type=vulkan` → `SIGKILL`；`hwsched stuck watchdog … no_progress=8000 inflight=18 busy=99%` |
| 9 | 约 40 s | 07:39:5x `pidof` 已是 `NO_PID` |

**证据（本次新增，与第 6 次不同）**：

1. 卡死的那张贴图**不是 HUD 面板**：`vkWaitForFences still pending after 3s, texture: 1536x256, mipLevels: 9`
   —— 尺寸与 mip 链都指向 `universe/adapter/BodyImpostorTexture` 的**实体圆面图集**（源码注释写明 1536×256）。
   所以"只修 HUD 换绑"**不足以**消掉这条死亡路径。
2. 死亡前 1 s 主线程在做的是**启动突发**，不是 HUD：
   `ROOM-OCC` 连续 55 条世界盒 → `舷窗挖孔 … 建网格合计=177.4ms 总耗时=414.2ms` → 紧接着 fence 卡 3 s。
3. 舱内基线本身就是顶格：`res` 连续采样 **GPU 92–99% / 26–29 fps / 帧体 11–17 ms**；
   同一时刻 `force-stop` 掉本应用后设备 `gpubusy` 掉到 **17.8%** ⇒ 这 76 个点全是我们的绘制。
4. **关什么都不动**（每次 4–6 s 窗口，同一进程）：

   | 配置 | GPU | fps |
   | --- | --- | --- |
   | 基线 | 96.5% | 27.1 |
   | `perf module terrain off` + `hud hide` + `cockpit occluder off` + `tablet/panel hide` | 93.7–96.8% | 28–29 |
   | `nav lines off` + `nav portal off` | 95.3% | 28.1 |
   | `porthole force room`（三扇窗全走玻璃侧） | 92.0% | 28.7 |
   | `preset standard` / `preset flow`（4K→2K 星空、注视分区开） | 93–94% | 25–27 |
   | `render tiers off` / `render tier force` | 91.4–94.3% | 27–28 |

5. CPU 侧没有凶手（`perf report raw`，282 帧均摊）：`systemCruise` 6.37 ms / `cruiseProximity` 2.72 /
   `furnitureGrab` 1.93 / `cruiseSurfaceBand` 1.48 / `updateHud` 1.41 —— 全部加起 19.2 ms，
   GPU 却顶着 95% ⇒ **成本在绘制，不在我们的逻辑帧**。场景普查：`网格模型 n=188 可见=111`
   （含 `UniverseStarDust×3`、`AtmosphereDome×1`），`worldContentTier=FULL`。

**档位**：`真机已验证`（读数与 `stabd` 行都来自 `PB3110MGLB140225B`，WiFi ADB `192.168.31.124:8020`）。

**影响 / 未决**：

- 与 07:28–07:34 那次（同设备、同场景，36–41 fps / 57–67%）相比，**当前这份包重了约一倍**，
  中间只发生了"重新编译 + `install -r`"。是 ART 档案重置、还是工作树（`feature/tiered-rendering`）当前代码更重，
  **两者都还没有证据排除**；90 s 预热后仍是 95%，所以"JIT 冷"不足以解释。
- HUD 那条"每帧最多换绑一张"的改动已落地（`pumpHudUploads` + `HudPanelEntity.bindTexture` 计时日志），
  并在设备上验到（同一条 WiFi 链路，进程走完两轮 `collapse → expand`）：
  `ST/updateHud` **最大 3.766 ms（p95 2.614，均摊 1.573）**，此前同一动作是 **320–324 ms**；
  两轮都没有 `vkWaitForFences`、也没有一条「换绑偏慢 ≥30 ms」。详见 §4.1。
- 同两轮里仍能看到**另外两个尖峰**没解决：`ST/systemCruise` 最大 47.4 ms、`ST/cruiseSurfaceBand`
  最大 38.6 ms（p95 都到 32–37 ms）。它们与 §3.3.1 第 2 条同族，是下一步的降顶目标。

#### 3.3.3 2026-12-14 07:47：**主导项定位到舱内 CDLOD 地形绘制**（92% → 54%）

用 `terrain draw on|off`（"只切绘制、不停止更新"，与 `perf module terrain off` 不是一回事）做单变量 A/B：

| 配置 | GPU | fps |
| --- | --- | --- |
| 地形在画（基线） | 92.4% | 25.9 |
| **`terrain draw off`** | **54.4%** | **39.7** |
| 再关掉 HUD / 平板 / 首页面板 | 53.2% | 40.9 |
| 再 `porthole force room`（三扇窗走玻璃侧） | — | 45.4 |
| 恢复（地形开） | 93.6% | 36.2 |

⇒ **Cdlod terrain 一项 ≈ 38 个 GPU 点 / 约 14 fps**，是唯一能单独搬动读数的开关。
之前 `perf module terrain off` 无效，是因为那条只停主线程更新、**绘制仍在**（回执原话："只停主线程更新，绘制仍在"）。

`terrain status` 在**舱内**读到的是：

```
实例=538 天体=721619 半径=6371000m 气候=温带 高度场=earth-dem 可见=true 选级=497 复用=10542 参数帧=1
```

即：舱内 Stage（地球上方约 721 km）正在画 **538 个 CDLOD 实例**。而设计
`seamless-landing-v3-continuous-cdlod.md` §3.6 **写明节点数目标 ~100–200 个**，
并记录"地球停靠实测 774 个，已超过原方案目标"；§5.3 降级阶梯也写了
"**节点数超预算 → 提高屏幕误差阈值（少选节点，画面略粗）**"。
`surface/cdlod/` 里**没有任何节点预算实现**（`grep BUDGET|MAX_NODES|screenError` 零命中）
⇒ 这是"设计已覆盖、实现缺席"，不是设计缺口。

**档位**：`真机已验证`。

**仍未定位**：关掉地形后剩下的 53%——那是剩余场景（188 个网格里的 110 个可见、三扇 FULL 档舷窗、
`AtmosphereDome`、`UniverseStarDust×3`）。按 90 fps 预算（11.1 ms）算，53% 也不合格，但它是下一位，
不是本次死亡的主因。

#### 3.3.4 2026-12-14 08:00：节点预算这条路**数学上压不到目标**，且读数开始自相矛盾

**（1）先纠正一处坐标误读**：`terrain status` 的 `天体=721619` **不是高度**。同一时刻
`surface where` 读到的是 **`天体=地球 纬度=+23° 经度=+10° 离地=100.0m（离面=1057.8m，接触面高=957.8m）`**
—— 舱内这次是**悬在地球上方 100 m**（地表带开着），不是轨道。

**（2）选节点本身是"按判据正常输出"，不是异常**（JVM 探针 `CdlodInstanceCountProbeTest`）：

| 离地 | 默认余量下实例数 |
| --- | --- |
| 5 m | 580 |
| 50 m | 588 |
| 500 m | 500 |
| 5 000 m | 360 |
| 100 km | 204 |
| 500 km | 156 |
| 2 000 km | 96 |

设备上 469–541 与"5–588"同量级。设计 `seamless-landing-v3-continuous-cdlod.md` §3.6 自己就记了
"地球停靠实测 **774** 个，已超过原方案目标（100–200）" ⇒ **低空超预算是已知且已记录的状态**。

**（3）§5.3 的降级阶梯到不了目标**（同一个探针在 721 km 扫 `lodDistScale`）：

| scale | 实例 | 层级 | morph 约束 `scale×0.35 > √2` |
| --- | --- | --- | --- |
| 5.0 | 132 | 3..6 | 满足 |
| 4.6 | 120 | 3..5 | 满足 |
| 4.05 | 108 | 3..5 | 满足（边界） |
| 3.6 | 96 | 3..5 | **违反** |
| 3.0 | 72 | 3..5 | **违反** |
| 2.5 | 48 | 2..5 | **违反** |

`CdlodNodeSelector` 类尾的不等式要求 `scale × (0.5 − 0.15) > √2` ⇒ **scale > 4.04**。
低空要压到 100–200 需要 scale ≤ 3.0 ⇒ **必然破坏 morph 对齐**（1 texel 裂缝 / 换级 pop）。
所以"抬高屏幕误差阈值"这条阶梯**不可能**把低空实例数压进目标，除非另换机制。

**（4）`gpubusy` 不能当工作量指标**：它读到的是"总线被占的比例"，我们只要 GPU 受限它就 90%+，
与真实耗时无关。换成 **fps / 帧间隔** 重测后，同样的 2×2 出现**反向**结果：

| 配置（UI 全收、同机位） | fps | 帧间隔 |
| --- | --- | --- |
| 地形开 + 舷窗自动 | 51.6 | 19.4 ms |
| 地形关 + 舷窗自动 | 45.3 | 22.1 ms |
| 地形关 + 舷窗玻璃 | 38.0 | 26.3 ms |
| 地形开 + 舷窗玻璃 | 25.5 | 39.2 ms |

而 §3.3.3 的同一组开关当时是**单调**的（92.4%→54.4%→93.6%、25.9→39.7→36.2 fps）。
⇒ 设备连续跑了一段时间后读数开始漂移（热 / 调频 / 常驻状态），**单次 A/B 已不可信**。

**结论（写进待办，不当作已定方案）**：

1. 要降顶必须换机制（例如"细级范围按**真实孔径**=舷窗可见锥定，而不是头显 70° 锥"），
   这属于设计变更，得先补设计、不能顺手改代码。
2. 在定机制之前**先要有一个可信的测量协议**：冷启后固定 60 s 窗口、固定机位、
   每配置连续 3 次取中位数；否则连"改好了没有"都判不了。




- 下一步必须先把"为什么 111 个可见网格 + 三扇 FULL 档舷窗能把 Adreno 840 顶到 95%"查清，
  或先证明这份包与 07:28 那份在绘制上等价 —— 否则任何 HUD / 关层微调都会淹没在 95% 里。

## 4. 修复

**尚未修复**。当前只有取证与隔离手段：

- 复现时**立刻**跑 `adb logcat -d -b main,system | grep stabd` ——
  权威证据是这一行：
  `stabd: gpu recovery: collect diagnostics end, fault_code=0x00A00100 pid=… thread=AndroidUI ctx_type=vulkan dir=/data/syslog/monitor/error_file_zip/stabd_0x00A00100_<时间戳>`。
  **`dumpsys dropbox` 在 2026-12-10 的两次复现里都没有记录**（首轮结论里那条路的写法是错的，已更正）；
- **先看被杀的是谁**：`process=` 是我们自己 ⇒ 只是我们进程没了；`process=com.pico.spatial.runtime` ⇒
  整机空间框架会重启（还伴随 `APxrRuntime [CrashRecovery]` 与一批 `forceStopPackage`），
  此时**不要**拿 PID 还在当"活着"用（见 §7 #11 的僵尸态判据），必须 `am force-stop` 清干净再起；
- 需要连续采地表读数时，用「热态重出舱」绕过（先出舱一次让它崩/或先关层活下来，再 `board` → 重新 `landing start` → `egress`）；
- 下一次尝试要按 §6 的顺序做图层 A/B，且**必须先有关层的预置项**（否则窗口不够）。

### 4.1 已落地：HUD 换绑改成每帧最多一张（2026-12-14）

| 项 | 内容 |
| --- | --- |
| 设计口径 | `docs/design/navigation-hud.md` §5.5「换绑频率」：四块面板 + 球 + 光标共用**每帧一张**的预算，顺序为正在展开的槽位 → 其余槽位 → 球 → 光标 |
| 实现 | `tablet/PortholeEditorHost.kt` 的 `pumpHudUploads()` 拆出 `bindPendingHudPanel(slot)`，一旦本帧换绑成功就 `break`；`hud/adapter/HudPanelAdapter.kt` 的 `bindTexture` 加耗时计时（≥30 ms 才记一行「换绑偏慢」，2 s 限频） |
| 为什么这样修 | `material.setBaseColorTexture` 是主线程上的 GPU 写。GPU 正常 <1 ms；四张同帧换绑实测 320–324 ms。摊到每帧一张后最坏多等 3 帧（≈50 ms），期间**旧图仍留在面板上**，画面不变白 |
| 验证 | 真机两轮 `hud collapse → hud expand`（`perf on` + `perf reset`，197 / 166 帧）：`ST/updateHud` **最大 3.766 ms / 3.9 量级、p95 2.614**；0 条 `vkWaitForFences`、0 条「换绑偏慢」。改前同一动作是 320–324 ms |
| 档位 | `真机已验证`（`PB3110MGLB140225B`，WiFi ADB `192.168.31.124:8020`） |
| **不解决什么** | 它只消掉"展开那一下的 320 ms 主线程阻塞"，**不降低**舱内 92–99% 的持续 GPU 占用；冷启三连崩这次卡的是 impostor 图集（§3.3.2），与本修复无关 |

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| dropbox `GPU_NO_RETIRE` | 首轮 `pid=31517` / `thread_name: AndroidUI` / `ctx_type: vulkan` / `kill_success: 1` | `真机已验证` |
| `logcat \| grep stabd` | 第二轮 3 次全部命中 `fault_code=0x00A00100`、`thread=AndroidUI`、`ctx_type=vulkan` | `真机已验证` |
| `dumpsys dropbox` | 第二轮 2 次复现**都没有记录** ⇒ 不能作为取证入口 | `真机已验证` |
| logcat | 无 `FATAL`、无 `am_anr`，日志停在"首批地形在画" | `真机已验证` |
| 冷/热态差异 | 冷首次出舱 4/4 崩；热态重出舱 2/2 存活 | `真机已验证` |
| 图层 A/B | 关掉四个装饰层后存活 ⇒ 根因不在纯净地形路径 | `真机已验证` |
| 根因（单一图层） | 未定位（关层窗口只有 1–2 s） | `未验证` |
| 被杀进程是谁（2026-12-14 09:22:45） | `process=com.pico.spatial.runtime`、`thread=2D-9942`（运行时代我们进程合成 2D 层）、`pid=5258`、`ctx_type=vulkan` | `真机已验证` |
| 运行时被杀后的整机后果 | 同一秒对 launcher / worldspace / matrix / keyguard / systemui / spacetraveler 逐个 `forceStopPackage` + `APxrRuntime [CrashRecovery]`；我们的活动进程全停，随后被系统以新 pid 重拉 | `真机已验证` |
| 运行时被杀后的恢复判据 | 重拉进程可能进僵尸态（`8766` 不监听 + 只有 `LifeCycle … onSigned` 反复抖动）⇒ 必须 `am force-stop` → 确认 `ps` 无进程 → `am start` → `8766` 12 s 内监听 | `真机已验证` |

## 6. 复测清单（每次编译后 / 每次上真机贴地前）

1. 贴地前先 `perf on` + `perf reset`，出事后至少还有帧数据；
2. 进地表 Stage 后**不要立刻等它自己好**：先 `surface world terrain off`，
   若不再挂死 ⇒ 地形材质是第一嫌疑；否则再 `cloud off` / `dome off` 二分；
3. 每次尝试后 `adb logcat -d -b main,system | grep stabd | tail -n 5` 看有没有新的
   `stabd_0x00A00100_<时间戳>`（**不要用 `dumpsys dropbox`，它不记录这条**）；
4. 判据：同一路线连续 3 次出舱、进程存活、`stabd` 0 条，才算这条修复有效。

## 7. 复现历史

| # | 日期 | 环境 | 触发 | 上次为何没拦住 | 本次差异 |
| --- | --- | --- | --- | --- | --- |
| 1 | 2026-12-10 05:22 | 真机 | `egress` 进地表 16 s 后 | —（首次建档） | — |
| 2 | 2026-12-10 20:32:15 | 真机 | 冷进程首次 `egress`（地球 `land 9` → `landing start` → DOCKED） | 首轮只做了一次、没记录冷/热差别，也没试过关层 | 崩在 t+12 s；`stabd_0x00A00100_20261210203215`；`dumpsys dropbox` 查不到 |
| 3 | 2026-12-10 20:48:08 | 真机 | 同上，冷进程首次 | 同上 | 崩在 t+32 s；死亡前帧间隔从 22.2 恶化到 44.4/155.6 ms；`stabd_0x00A00100_20261210204808` |
| 4 | 2026-12-10 20:51:39 | 真机 | 同上，冷进程首次 | 同上 | 崩在 t+4 s 内（地表 Stage 就绪前，来不及关层）；`stabd_0x00A00100_20261210205139` |
| — | 2026-12-10 20:38 | 真机 | 冷进程首次 `egress` + 1.5 s 内关四个装饰层 | —（**未崩**，反证） | 存活 72 s+；33.3/44.4 ms |
| — | 2026-12-10 20:45 | 真机 | **热态重出舱** + 全图层 | —（**未崩**，反证） | 存活 64 s+；22.2 ms |
| — | 2026-12-10 21:00 | 真机 | 冷启首次出舱 + 关层预置 `cloud=off`（GPU 合成天空仍在） | —（**未崩**，反证：云不是单独凶手） | 存活 64 s+；166–244 ms |
| — | 2026-12-10 21:07 | 真机 | 冷启首次出舱 + 关层预置 `dome=off`（云打开） | —（**未崩**，反证：穹顶也不是单独凶手） | 存活 64 s+；166–244 ms |
| — | 2026-12-10 21:13 | 真机 | 冷启首次出舱 + 全默认 + `cloud gpu off`（CPU 天空） | —（**未崩**，反证） | 存活 72 s+；200–300 ms |
| 5 | 2026-12-10 21:2x | 真机 | 本应复现的"冷启首次出舱"连续 3 次都**没崩** | 早前 4/4 崩的判据没有固定环境项（温度 / 昼夜 / `cloud gpu`），换时段就不再必然复现 | 3/3 存活；说明"冷启必崩"是**当时环境**下的结论，不是无条件结论 |
| 6 | 2026-12-14 07:20:43 | 真机 | **舱内 Stage**（`--ez …OPEN_STAGE true` 进入后约 24 s），死前 `FPS=26` / `GPU=99%` / `59.3 °C` / `FrmGpu=66.67ms`；GPU 自 07:20:34.7 起 `no_progress=8000ms`，主线程卡在 `vkWaitForFences`（640×512 贴图上传） | 此前 4 次都按"地表 Stage + 地形/云/穹顶"来关层，没有在**舱内**做过任何 GPU 预算检查；§3.2 的"全屏片元步进"嫌疑一直没落到舱内 | **机制一致、场景不同**：`stabd_0x00A00100_20261214072043`；无地形、无 `egress`，仍被杀 ⇒ 范围从"出舱地表"扩到"任何 Stage 长时间顶格负载"；死前应用日志停在 `PUFF-DBG`，之后无一条 `FRAME:`（§3.3） |
| — | 2026-12-14 07:28–07:34 | 真机 | **同一条舱内启动路径**（冷进程 `--ez …OPEN_STAGE true`）+ 4 组 A/B（§3.3.1） | —（**未崩**，反证：舱内不是必崩） | 存活 6 min+、pid 1161 不变、`stabd` 0 条；稳态 36–41 fps / `GPU=44–67%`；启动段 240 帧均 16.2 fps、单帧最大 2966.7 ms |
| 7–9 | 2026-12-14 07:38:06 / 07:38:25 / 07:39:5x | 真机（WiFi ADB） | 重新 `install -r` 后连续 3 次冷启进舱（`--ez …OPEN_STAGE true`），死亡时间 30 s / **19 s** / 40 s | §3.3.1 那次之所以活下来，现在看是"当时那份进程的实测负载只有 57–67%"，而不是我们做了什么降顶动作；关层清单里**没有一项**能把这 95% 拉下来 | 卡死贴图换成 `1536x256 mipLevels 9`（impostor 图集，**不是** 640×512 的 HUD 面板）；死前 1 s 主线程在跑 `舷窗挖孔 414.2ms` 与 55 条 `ROOM-OCC`；基线 GPU 92–99% / 27–29 fps，关掉 HUD / 地形更新 / 遮挡 / 导航 / 舷窗侧 / 分级全都仍 91–96%（§3.3.2） |
| 10 | 2026-12-14 08:05:30 | 真机（WiFi ADB） | 冷启约 35 s 后，执行 `bird summon` 触发 PPS STT 初始化期间被杀：`stabd_0x00A00100_20261214080530`，`process=com.pico.spatial.runtime pid=18738 thread=2D-19955`（19955 就是我们的进程） | 前 9 次只看"死亡前卡在哪一帧 / 哪张贴图"，没有记录**死后的粘连态**，于是每次都用"重新冷启一次"当恢复手段 | **新增形态**：这次死的同一时段，前后两次冷启（pid 16454、21753）都**起步即粘住** —— 全进程只有一行 `RES: 资源监视器已启动`、之后 4 分钟无任何日志、`8766` 不监听、主线程状态 `S`（睡在 futex）而 `RenderWatchdog` 仍在报 `focus=com.spacetraveler`。判据：`pidof` 存活 + 只有一条 RES 日志 + 端口不监听 ⇒ 该进程判为已废，不要拿它取任何读数 |
| 11 | 2026-12-14 09:22:45 | 真机（WiFi ADB） | **地表 Stage 静止悬停**（地球 `离地=100.0 m`、`landing 模式=FLIGHT 阶段=IDLE`、`shipops 停靠=false`、`档位=SUBLIGHT`），上一帧无输入、无 `egress`、无 STT 调用 | 前 10 次都当成"我们自己进程被 kgsl 杀掉"，恢复手段一律是"重装 / 重冷启"；没有一条判据说明**杀的是运行时**时该怎么收拾整机状态 | **新增形态（本次关键差异）**：`stabd: gpu recovery: fault_code=0x00A00100 pid=5258 tid=14634 thread=2D-9942 start_time=1344 process=com.pico.spatial.runtime ctx_type=vulkan` —— 被杀的是**空间运行时自己**（`2D-` 前缀 = 它替我们进程 9942 合成 2D 层的那条线程），不是我们的进程。后果也不是"我们闪退"而是**整机空间框架重启**：09:22:45 系统对 `com.picoxr.launcher` / `worldspace` / `bytedance.matrix` / `keyguard` / `systemui` / `com.spacetraveler` 逐个 `forceStopPackage`，`APxrRuntime [CrashRecovery] Saved provider state`，我们的活动进程（9942 / 10085 / 20657）全被停掉，随后被系统以新 pid（20522、22003）重拉。**重拉后的僵尸态与 #10 不同**：`8766` 不监听、`SpaceTraveler` 标签 0 行日志，但 `LifeCycle: dispatch container info changed … onSigned true/false` 每 1.3 s 翻一次、`Choreographer divisor=9 ↔ 1` 同步抖动 —— 表现为"进程活着、容器在反复重签"，`am start` 回 `Activity not started, intent has been delivered`。收拾办法同 #10 的判据：`am force-stop` 后确认 `ps` 里进程消失，再 `am start`，`8766` 12 s 内起得来才算这次不是废态 |

## 8. 踩坑教训

- "进程死了但 logcat 什么都没有"要**先看 `logcat | grep stabd`**，再看 `logcat -b events`；
  `dumpsys dropbox` 在本机**不可靠**（2026-12-10 两次复现都没落盘），别把它当唯一入口。
  `am_proc_died` 只告诉你"死了"，不告诉你"为什么"。
- 出舱这条链上，我们的日志会在**地形首批在画**之后停 —— 这个位置本身就是线索，不要只看"最后一条日志是地形"。
- 真机上每 11 s 级别的挂死都会杀掉进程，**不能靠"多等一会儿"判断是不是偶发**。
- **冷/热态必须分开记录**：同一条 `egress`、同一套图层，冷进程首次 4/4 崩、热态重出 2/2 活。
  把两者混在一起统计，会得出"偶发"的错误结论。
- `surface world <层> off` 在出舱后约 1 s 内会回「不属于飞行类」（分流竞态）。
  做 A/B 必须**先轮询 `surface world` 直到返回 `SURFACE-WORLD`** 再发，否则关层根本没生效，
  却会被当成"关了这一层也没用"。

如果只能留一句：**真机 GPU 挂死是内核杀进程，进程里没有栈可看；取证靠 `stabd`，定位靠冷/热态分开 + 图层预置 A/B。**
