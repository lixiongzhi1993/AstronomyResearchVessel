# 实施方案：近地卡顿的填充率归因诊断（E1）

- 状态：**方案，未实施**（2026-12-07 定；本轮按要求只写方案，不动代码）
- 决策来源：用户 2026-12-07 在选项中选择 `fill_diag`——「先做 E1 降分辨率诊断：
  判清近地卡顿是 fill-bound 还是 CPU 侧」
- 上游证据（**必须先读这三份，本文所有数字都出自它们**）：
  - [`2026-12-07-frame-budget-and-ablation.md`](2026-12-07-frame-budget-and-ablation.md)：五场景帧间隔 / 帧体 / 逐切片 / 消融
  - [`2026-12-07-scheduler-ab-measurement.md`](2026-12-07-scheduler-ab-measurement.md)：调度器 A/B、转场归因、剩余可调度空间
  - [`2026-12-07-optimization-avenues-research.md`](2026-12-07-optimization-avenues-research.md)：外部资料对照与 A–H 途径目录（本文是其中 **E1** 的展开）
- 设计背景：[`../design/frame-scheduling.md`](../design/frame-scheduling.md)（压力四档、三层放行、放行台账）
- 档位口径：`模拟器已验证` / `真机已验证` / `未验证`。本文是**方案**，所有预期值都标 `未验证`。

> **给新会话的十行摘要（读完这段就能接活）**
>
> 1. 近地稳态我们只花 18–27 ms 帧体，整机 CPU 22–26%（4 核的 1 核出头），帧间隔却 31–41 ms。
> 2. 靠近行星时**宿主 GPU 3D 引擎从 20% 涨到 36.8–72.5%**，帧率同时掉到 28–39 fps —— 这一段很可能在片元。
> 3. 但"很可能"还不够：帧间隔里另有 **11–13 ms 在 present / 合成**（KB C99），两者混在一个数里。
> 4. 所以这一步只回答一个问题：**近地掉帧里，有多少能被"少画像素 / 少叠透明层"解释掉**。
> 5. 平台**没有**渲染分辨率、FOV、离屏 RT、`CameraComponent`、引擎 draw call 计数器 —— 经典"半分辨率对照"做不了。
> 6. 可用的只有三层代理：**覆盖面积**（窗/天体角径）、**透明层数**（穹顶/云/大气）、**着色器变体**（模拟器只有 Lite 版）。
> 7. 两个 fill 现场要分开测：**主舱窗面 GPU 圆面**（1776 px 宽逐像素程序化着色器）与 **地表 Stage T3 的 3–4 层全屏透明穹顶**。
> 8. 判据写死：ΔGPU ≥ 8 pp 且 Δ间隔 ≥ 1.5 ms 且 CPU 没动，三条同时成立才算 fill-bound。
> 9. 预计 4 步、约 1.5 天；任何一步"过不了"都有明确早停分支（见 §7、§5）。
> 10. 不要用 `porthole delete` 做对照却不还原 —— 删除会在 1 s 内**落盘**（§6.3 陷阱 1）。

---

## 1. 为什么先做这一步

### 1.1 已经测到的三个"都没满"

| 量 | 读数 | 出处 | 说明 |
| --- | --- | --- | --- |
| 我们的帧体 | **6.8–16 ms**（近地稳态 18–27 ms） | 帧预算报告 §1 / §2 | 主线程里我们自己跑的 35 段 |
| 整机 CPU | **12–26%**（4 核） | 同上 §4.1 | 连一个核都没跑满 |
| 主线程 | 39–42% | 同上 | 单线程顺序链 |
| 宿主 GPU 3D 引擎 | 纯星空 20–24% → **近地 36.8 / 72.5 / 69.2%** | 同上 §4.2（KB C48 / C99） | "模拟器整机"口径，含系统 UI |
| 帧间隔 | 17.1 → 25.1 → **25.4 ms（近地）** | 同上 §1 | 玩家感受到的卡顿就是这个 |

同一场景里 CPU 有空、GPU 在涨、帧间隔在掉 —— 这三件事同时成立，说明"哪里贵"还没定。

### 1.2 两个候选解释（互斥，必须先分开）

| 假设 | 内容 | 若成立，下一步该做什么 |
| --- | --- | --- |
| **H1 fill-bound** | 近地的瓶颈是**片元 / 带宽**：云穹顶、大气穹顶、云团粒子、行星表面逐像素着色、多层透明 resolve | E2（合并透明层 / 降 overdraw）、E3（去 `discard`、保 depth write、压缩纹理 + mipmap）、E4（真机 foveated）。**B/C/D 系仍有收益但不再决定帧率** |
| **H2 present-bound** | 近地的瓶颈仍是**每帧交接**（引擎合成 / 2D 转贴图 / Surface 提交），GPU 涨只是"画面内容变多"的副作用 | 转 F 系（2D / 附件瘦身）+ A1（真机 Profiler 定帧归因），E 系降级为低优先 |

> 两种假设的后续投入完全不同，而现有数据无法区分 —— 这就是 E1 存在的理由。

### 1.3 为什么不能靠"再并行化"救

Filament 的 `View.cpp` 原文给了最硬的反例：剔除 4000 个图元在 Pixel4 上约 100 µs，
**作业系统的调度开销大于计算本身**，所以 Filament 故意把剔除留在主线程。
我们的转场已经用满 **2.84 核**（`283.9%` 单核，`ST-T0-EarthDisc` 36.7%），
近地稳态却只用 1 核出头 —— 说明转场是"总量大 + 不可中断"，稳态是"单线程 + 等平台"。
两条都不该用"多开线程"解（详见研究文档 §1.5 / §H）。

### 1.4 为什么 fill 判定会改变整张排期

研究文档 §4 的实验顺序里，E1 排在第 2 步，理由是"一条命令就能分清 CPU 侧 vs fill-bound，
决定 E 系是否值得做"。如果 E1 判成 H2，则：

- E2 / E3 / E4 全部降级（**不做**，或只做零成本项）；
- 排期直接跳到 F1 / F2（2D / 附件）与 C4（重活放行改判）；
- 真机 A1 的优先级上升到第一位（因为只有 Profiler 能看见 present 内部）。

反过来若判成 H1，则 C1/C2/C3（转场切片）依然要做，但"近地稳态"的收益预期要按
`GPU%` 的构成重新分配 —— 因为那时省 CPU 不再换帧率。

---

## 2. 平台事实：能改什么、不能改什么

> **这一节是给新会话避坑的。** 上一轮已有人想找"渲染分辨率"开关找了一轮。
> 平台没有这个东西，别再找。

### 2.1 不存在的东西（每一条都核对过）

| 想要的 | 为什么没有 |
| --- | --- |
| 渲染分辨率 / render scale / 半分辨率对照 | 平台不暴露渲染目标与相机；`universe-visuals.md` §1.1 已写明**没有 `CameraComponent`、没有离屏渲染** |
| FOV / 刷新率 API | KB §6.2：无 FOV、无刷新率接口；只有靠实测最小间隔反推（`FramePressureTracker.floorMs`） |
| 引擎 draw call / triangle / view attachment 计数 | 只有 PICO Spatial Profiler / Perfetto 里能看；app 内拿不到 |
| 片元/顶点耗时拆分 | 同上；模拟器连 app 的 GPU 占用都拿不到（KB C48），只能取宿主计数器 |
| 屏幕分辨率 | 域层拿不到；`PlanetSurfaceRecipe.GPU_REFERENCE_WIDTH_PX = 1920` 是**按截图标定的常量**，不是查询值 |

### 2.2 真实的"像素量"杠杆（只有这四类）

| 杠杆 | 改的是什么 | 现成入口 | 精度 |
| --- | --- | --- | --- |
| **覆盖面积** | 被着色的像素数（片元数） | `porthole delete`（删窗）/ 飞远离行星（角径变小）/ `egress` 进出 T3 | 粗但直接；删窗会落盘（§6.3） |
| **透明层数** | resolve 次数与带宽（overdraw） | `sky air on\|off`、`sky cloud on\|off`、`surface world dome\|cloud\|terrain\|sun\|indicator on\|off`、`cloud gpu on\|off` | 精确到"层"；一次改一层 |
| **贴图尺寸** | 采样带宽（不改片元数） | 只有改资源（如地球 albedo/DEM 2048²→1024²）后重装。**近地的火星走程序化，没有这个旋钮** | 低（要重建资源） |
| **着色器变体** | 每像素 ALU（不改像素数） | 模拟器**已经**是 Lite 版（`planetSurfaceLite.glsl`，3 段）；真机版会把模拟器渲染线程冻住（KB C73）⇒ **模拟器上无法做这条 A/B** | 只能真机 |

### 2.3 由此得到的结论（本文最重要的一句）

> **经典"把分辨率减半看帧率"在这个平台上不可实现。**
> 能做的替代是：**减覆盖面积**、**减透明层数**、**换着色器变体**（仅真机），
> 并用 **帧间隔 + 宿主 GPU% + CPU%** 三个量的联动来判定。

这也解释了为什么研究文档把 E1 写成"降分辨率诊断"时加了括号注明是**诊断**：
它的目的是**判定**，不是**优化**。

### 2.4 两个现场不要混成一个数

| 现场 | 进入方式 | 谁在画 | 主要成本形态 | 可用读数 |
| --- | --- | --- | --- | --- |
| **主舱 Stage（近地）** | 默认 Stage；`land 166 3` | 窗面 **GPU 圆面**：逐屏幕像素的程序化行星表面（宽按 1776 px 标定） | 每像素 ALU + 纹理/noise 采样；近似 `覆盖像素 × ALU` | `perf report`（35 段，只含 CPU 侧）+ `res` + 宿主 GPU% |
| **地表 Stage（T3）** | `egress`（出舱），`board` 回舱 | 地形 + **云穹顶（128×96 段）+ 空气穹顶（64×48 段）+ 云团粒子（≤1200 个 × 12 段）+ 太阳/晕** | 3–4 层全屏级**半透明**叠加 ⇒ overdraw / resolve 带宽 | `T3-FRAME` 日志（p50/p95 间隔与地形 tick）+ 宿主 GPU%；**`res` 在 T3 被调试通道拒绝** |

> 主舱窗面贴图（T2 的 CPU 光栅）只有 **128×≤160 px**（`SURFACE_VIEW_BASE_WIDTH_PX`），
> 片元成本可以忽略；近地那 36.8→72.5% 的 GPU 增幅**不可能来自它**。
> 所以主舱的 fill 嫌疑只有一处：**圆面着色器**。

---

## 3. 外部资料怎么支撑这套设计

| 资料 | 结论 | 本文哪里用到 |
| --- | --- | --- |
| [Google VR: perf best practices](https://developers.google.com/vr/develop/best-practices/perf-best-practices) | 移动 VR 首要瓶颈是 **fill rate**；诊断法是**临时降分辨率看帧率**；全屏后处理极贵；减少透明 overdraw | §2.3（降分辨率不可用 ⇒ 用覆盖/层数替代）、§4 判据 |
| [Vulkan: TBR best practices](https://docs.vulkan.org/guide/latest/tile_based_rendering_best_practices.html) | TBR 的第一成本是带宽；全屏多层 = 多次 tile resolve | §1.2 H1、T3 的穹顶层 |
| [Meta: PC 渲染技巧不该用于移动 VR](https://developers.meta.com/vr/blog/pc-rendering-techniques-to-avoid-when-developing-for-mobile-vr/) | 片上内存算完要 resolve 回主存，层数要当硬预算管 | §5.6 层数臂的"层数即预算" |
| [OpenXR/Vulkan: Native Multiview](https://docs.vulkan.org/tutorial/latest/OpenXR_Vulkan_Spatial_Computing/08_Slang_Spatial_Shaders/02_native_multiview.html) | 单次 draw 广播到双眼，但片元仍按视角各跑一次 | §4.4 估算"总着色像素 ≈ 2 × 覆盖像素"（`未验证`） |
| [Meta: stereo with foveated inset](https://developers.meta.com/vr/documentation/native/android/os-stereo-with-foveated-inset/) | 外围低密度，总像素约减半 | 若 E1 判成 H1，这是真机量级最大的手段（E4） |
| [Android BufferStuffing](https://android.googlesource.com/platform/frameworks/native/+/refs/heads/main/libs/gui/BufferStuffing.md) / [Frame Pacing](https://developer.android.com/games/sdk/frame-pacing) | 生产快于消费会积压；稳定 30 fps 优于抖动 40 fps | §4.4 噪声纪律：只比中位数、不追求"更快提交" |
| PICO Spatial Profiler 官方专文（KB「两进程 Trace/Counter 名称表」） | 八类自动瓶颈含 `Too Many View Attachments`、`Too Many 2D Effect Views`；`frameDrop` 只在 Perfetto 可见 | §7 第 4 步（真机）与 §9 不做清单 |

---

## 4. 判据：什么才算 fill-bound（先写死）

> 先把判据写死，是为了避免"看完数据再挑解释"。这套判据必须在跑之前评审通过。

### 4.1 主判据（三条同时成立）

| # | 判据 | 阈值 | 为什么 |
| --- | --- | --- | --- |
| 1 | Δ宿主 GPU 3D% 显著 | `|Δ| ≥ 8 pp`，且两次重复同向 | 见 §4.4：这个计数器噪声大（同一场景 36.8–72.5%），必须过噪声底 |
| 2 | Δ帧间隔同向 | `|Δ interval| ≥ 1.5 ms`，方向与 GPU 一致 | 近地同机位帧体噪声 ±1.9 ms（帧预算报告 §5.2），间隔噪声同量级 |
| 3 | ΔCPU 不解释收益 | 单核 CPU 变化 `≤ 5%`（相对）或**方向为增** | 排除"省 GPU 的同时顺手省了 CPU"造成的假归因 |

> 三条的任一单独成立都**不算**结论，只记"观察"。

### 4.2 三角证据（至少两条一致才写进报告）

| 证据 | 怎么取 | 支撑什么 |
| --- | --- | --- |
| A. 层数消融 | §5.2 / §5.6 的逐层开关 | 哪一层贵 |
| B. 覆盖线性 | §5.3 距离扫描：角径减小 ⇒ 覆盖像素 ∝ 角面积 | 成本是否随**像素数**缩放（fill 的签名） |
| C. CPU 空转对照 | §5.4：把所有可关的主线程更新关掉，画面仍在 | 若帧率不动 ⇒ 限帧项不在我们的 CPU |

### 4.3 反证与早停（必须写进报告）

| 观察 | 结论 | 动作 |
| --- | --- | --- |
| 关掉全部穹顶/云/大气，GPU% 掉但**帧间隔不掉** | GPU 有余量，限帧项不是 fill | 判 H2 倾向；转 F 系 + 真机 A1 |
| 关掉全部层，GPU% 与间隔都几乎不动 | 近地成本不在这些层（可能在地形或窗面圆面） | 补测 `surface world terrain off` 与 §5.3 距离扫描 |
| CPU 空转臂（§5.4）帧率不变、GPU% 不变 | 我们的 CPU 更新不是限帧项（**再次确认 H2**） | E 系降级，转 F 系 |
| 覆盖减半但 GPU% 不动 | 不是像素数驱动（可能是顶点/固定开销/合成） | 判"非 fill"，不再往 E 系投入 |
| 数据方向来回摆（同臂两次异号） | 噪声吞掉了信号 | 加长窗口到 20 s、加重复次数；仍不稳 ⇒ 换真机测 |

### 4.4 噪声与口径纪律（每一条都踩过坑）

| 纪律 | 原因 | 出处 |
| --- | --- | --- |
| **只在同一进程内相邻窗口比较** | 同机位两次启动帧体差 **7 ms**（18.2 ↔ 25.6），远超 A/B 差值 | 调度器报告 §1.2 |
| 每臂前 `perf degrade reset` + `res reset` | 压力计是 EMA + 0.4 s 停留，旧臂的 CRITICAL 会污染新臂 6–24 帧 | 同上 §1.3 |
| **全程 `perf degrade off`** | 否则调度器按压力抽帧，各臂 CPU 工作量不等 | 同上 §1.1 |
| 稳态采样 ≥ 12 s，取**中位数**与 p95 | 模拟器帧率在 30 / 33 / 50 ms 三档跳 | 帧预算报告 §1 |
| 至少 2 次重复；采用 **ABBA** 顺序 | 防时间漂移（研究文档 §1.1 buffer stuffing：抖动的代价被放大） | 本文 §5 设计 |
| GPU 计数器先量噪声底 | 同一场景 17.7–72.5% 的巨大跨度 | KB C48 / C99 |
| **不把模拟器数字当性能预算** | 模拟器 60 Hz、debug 包、宿主 GPU | `shared-knowledge-base.mdc` |

### 4.5 GPU 计数器的正确取法

```powershell
# 宿主侧：qemu 进程的 3D 引擎占比（KB C48 唯一可用口径）
$qemu = (Get-Process -Name qemu-system-x86_64 -ErrorAction SilentlyContinue).Id
if (-not $qemu) { $qemu = (Get-Process -Name emulator* -ErrorAction SilentlyContinue).Id }
$samples = (Get-Counter '\GPU Engine(*)\Utilization Percentage' -SampleInterval 1 -MaxSamples 12).CounterSamples |
  Where-Object { $_.InstanceName -like "*pid_$qemu*engtype_3d" }
($samples | Measure-Object CookedValue -Average -Maximum).Average
```

三条注意：

1. **必须求和**：一个进程会有多个 `engtype_3d` 实例（不同引擎实例），只取第一条会低估。
2. **进程名可能不是 `qemu-system-x86_64`**：新版模拟器有 `qemu-system-x86_64-headless` / `emulator`，
   脚本要按前缀匹配并在找不到时**报错而不是静默返回 0**。
3. 这是**整机口径**（含系统 UI 与空间运行时），只能做**相对比较**（同机同进程前后），不能当 app 的 GPU 预算。

---

## 5. 实验矩阵（可直接照做）

### 5.0 共用前置（每一步都先做）

```powershell
# 1) 装包并进 3D Stage（Stage 里 input tap 打不进去，必须走 extra）
.\gradlew.bat :app:installDebug
adb -s emulator-5554 shell am start -n com.spacetraveler/com.spacetraveler.platform.LaunchActivity `
  --ez com.spacetraveler.extra.OPEN_STAGE true
# 等 25–35 s（资源加载 + UniverseStage 构造 + 调试服务绑定），再验一次通道
.\tools\debug\send-command.ps1 "perf degrade status"     # 能回一行 FRAME-SCHED 就说明服务已起

# 2) 清场（debug-isolation 纪律：无关界面与物体全部藏掉）
.\tools\debug\send-command.ps1 "panel hide"
.\tools\debug\send-command.ps1 "tablet hide"
.\tools\debug\send-command.ps1 "hud hide"

# 3) 锁场景：近地悬停、速度为 0、朝向固定
.\tools\debug\send-command.ps1 "tier sublight"
.\tools\debug\send-command.ps1 "lever 0.5"
.\tools\debug\send-command.ps1 "land 166 3"
.\tools\debug\send-command.ps1 "face window body 3"      # 大窗正对火星（取证摆位）

# 4) 测量基线开关：调度器全放行（各臂一致），统计先关（`res` 不依赖 `perf`）
.\tools\debug\send-command.ps1 "perf degrade off"
.\tools\debug\send-command.ps1 "perf off"
```

> 为什么先关 `perf`：`perfTrace` 每段都有 `System.nanoTime()` 与数组累加，
> 35 段在 4 核模拟器上不是零成本。**各臂一致**其实也够，但 interval-only 的臂用干净口径更稳。
> 需要归因时再单独开一次 `perf on`（§5.4 末）。

### 5.1 E1-A1 基线（主舱近地）

| 项 | 内容 |
| --- | --- |
| 目的 | 量出本机位在本进程内的**噪声底**（interval 中位数、GPU% 均值、CPU%） |
| 命令 | `res reset` → 等 12 s → `res`，重复 3 次（ABBA 之外先做 3 次纯基线） |
| 记录 | 每次的 `间隔均 / p95 / 最大 / 帧体均 / fps`、GPU% 均值与最大、单核 CPU% |
| 判据 | 三次的 interval 中位数极差 ≤ 2 ms、GPU% 极差 ≤ 6 pp ⇒ 本机位可用；否则先解决噪声（关掉后台、重启模拟器） |
| 产物 | CSV 前 3 行（`baseline-1..3`） |

### 5.2 E1-A2 层数臂（主舱）——**主实验**

主舱里"全屏级"的东西只有窗面圆面与天球层；穹顶在 T3，所以这一臂主要验证
**天球层与圆面**。逐个改一层，每臂 12 s，ABBA 顺序（基线 → 层关 → 层关 → 基线）。

| 臂 | 命令 | 想验证 | 预期（若 H1） |
| --- | --- | --- | --- |
| `sky-backdrop` | `perf module sky off` + 若要撤画面再叠既有 A/B 指令 | 天球层（天图 / 星点 / 星云）的片元成本 | GPU% −3~−10 pp |
| `disc-off` | `sky disc` 无现成开关 ⇒ 用**反向**做法：飞到圆面不接管的距离（见 §5.3） | 圆面着色器是否主凶 | 见 §5.3 |
| `bodies` | `perf module bodies off` | 天体模型（恒星 / 行星 / 停靠结构） | 小幅 |
| `dust` | `perf module dust off` | 星尘拖尾（近地 0.6 ms CPU，片元是薄四边形） | 小幅 |
| `all-layer-off` | `perf module sky off` + `bodies off` + `dust off` | 上限：主舱能撤的全撤 | GPU% 应见底 |

> ⚠️ **`perf module` 只停主线程更新，不撤画面**（module-switches §2）。
> 想减片元必须叠显隐指令（`sky cloud` / `surface world` / `hud hide` / `panel hide`）。
> 这是新会话最容易搞错的一处：**"关了模块但 GPU 没变"通常不是结论，是开关没撤画面。**

### 5.3 E1-A3 覆盖扫描（主舱，**不需要删窗**）

| 项 | 内容 |
| --- | --- |
| 目的 | 用**角径**当"像素面积"的代理：行星越小 ⇒ 覆盖像素越少 ⇒ 若 GPU% 与帧间隔同向下降，说明成本随像素数缩放（fill 的签名） |
| 做法 | 固定相机（`face window body 3` 后不再转头），依次 `land 166 3` → `land 500 3` → `land 2000 3` → `land 20000 3` → `planet 3 3`，每档 12 s |
| 记录 | 每档：GPU%、interval p50/p95、fps、CPU%；**同时**跑一次 `perf report raw 10` 取 `systemCruise` / `cruiseSurfaceBand`，用来**减掉 CPU 侧变化** |
| 判据 | 从 166 m 到 `planet 3 3`：若 GPU% 单调下降且斜率与"圆面屏幕面积"近似同阶 ⇒ H1 得到支持；若 GPU% 几乎不动而 interval 也不动 ⇒ 该档本就不是 GPU 限帧 |
| 混淆项（必须写进报告） | 距离改变同时改变：①圆面是否接管（半角 ≥ 1.2° 才走 GPU）②T2 带 / 高空带的路径 ③`systemCruise` 的角位置计算量 ④云与地形的 LOD。所以**这是"同向性证据"，不是"精确标定"** |
| 附：屏幕面积怎么估 | 窗面在截图里宽 ≈ 1776 px（KB C72：2064×2208 截图中 x≈285–2064）。圆面角径 θ 时，屏上直径 ≈ `1776 × θ / 窗面角宽`。只需**相对**值，不需要绝对值 |

### 5.4 E1-A4 CPU 空转对照（主舱）

| 项 | 内容 |
| --- | --- |
| 目的 | 直接回答"我们的 CPU 更新是不是限帧项"。若把能停的全部停掉、画面仍在，帧率与 GPU% 都不动 ⇒ 限帧项在两处之外（present 或纯片元） |
| 命令 | `perf module terrain off`；`sky off`；`telescope off`；`starmap off`；`nav off`；`hud off`；`cockpit off`；`bodies off`；`dust off`；`porthole off`**不关**（关了窗外几何会错，见 module-switches）；`flight` / `browser` / `player` / `avatar` 不可关 |
| 记录 | 与基线同口径；额外 `perf degrade off`（已全程） |
| 判据 | ①若 interval 中位数改善 ≥ 3 ms ⇒ CPU 侧仍有空间，先做 B/C 系；②若 interval 不变而 CPU% 掉到 < 15% ⇒ 限帧不在我们的 CPU（H2 或 fill）；③然后**再叠** `sky air off` 等撤画面指令，用差值分离 CPU 与片元 |
| 归因收尾 | 本臂结束后单独开一次 `perf on`，跑 12 s，`perf report raw 15`，确认切片确实降到 ≈0（证明开关真的生效，而不是"忘了撤画面"） |

### 5.5 E1-B1 基线（T3 地表 Stage）

| 项 | 内容 |
| --- | --- |
| 进入 | `egress`（把交接单交给地表 Stage）；回来用 `board` |
| 机位 | 落地后静止站立（不要走动：走动会同时改地形流式与视锥） |
| 读数 | **`adb logcat -s SpaceTraveler`** 里的 `T3-FRAME 样本=… 帧间隔=(p50/p95)ms 地形tick=(p50/p95)ms 槽位=… 在画=…/计划=… 眼高=…m`，每 2 s 一行；再加宿主 GPU% |
| 注意 | **T3 里 `res` 被调试通道拒绝**（module-switches §6），所以 T3 只能靠 `T3-FRAME` + 宿主计数器。这是已知缺口，不是本轮能补的（补法见研究文档 §6「T3 接 FrameBudgetMeter」） |
| 判据 | 3 次基线：`帧间隔 p50` 极差 ≤ 2 ms、GPU% 极差 ≤ 6 pp |

### 5.6 E1-B2 层数臂（T3）——**H1 的主证据**

每臂 12 s（4 段 `T3-FRAME` 读数），ABBA。

| 臂 | 命令 | 层是什么 | 若 H1，GPU% 应下降 |
| --- | --- | --- | --- |
| `air-off` | `sky air off` | 空气透视层（64×48 整球，透明，覆盖全天） | 5–15 pp |
| `cloud-dome-off` | `sky cloud off` | 贴地云穹顶（128×96 段，透明） | 5–20 pp |
| `cloud-gpu-off` | `cloud gpu off` | GPU 体积云（若当前为开） | 视实现，可能最大 |
| `dome-off` | `surface world dome off` | 天空穹顶（不透明，但覆盖全天） | 2–8 pp |
| `terrain-off` | `surface world terrain off` | 地形 + 水体（同一次绘制） | 若下降明显 ⇒ 不是纯透明层问题 |
| `sun-off` | `surface world sun off` | 太阳盘 + 晕 | 小幅（面积小） |
| `all-dome-off` | 上面四条一起 | 上限检验 | 应见底 |

> 纪律：**一次只改一层**；每改一层先 `sky air on` / `sky cloud on` 还原其它层再改下一层。
> 顺序固定（air → cloud dome → cloud gpu → dome → terrain → sun），便于跨轮对比。

### 5.7 E1-B3 覆盖 / 细节臂（T3）

| 臂 | 做法 | 验证 |
| --- | --- | --- |
| 抬头看天 / 低头看地 | 用 `nav aim window` 之类摆位或直接改姿态，让画面从"全是天"切到"全是地" | 透明层覆盖面积变化 ⇒ GPU% 是否跟着变（fill 签名） |
| `cloud coverage <0..1>` | 减小云量覆盖 | 云层覆盖面积与 GPU% 的关系（同时验证"云是不是主凶"） |
| 走远 / 走近 | 原地不动 vs 走到地形密处 | 地形顶点/片元是否随距离变化（不是 fill 而是几何 ⇒ 反证） |

### 5.8 只读取证（截图）

每一步"关掉某层"都配一张截图（`tools/emulator/shot.py`），存 `.tmp-shots/fill-<arm>-<n>.png`：

- 用途 ①：证明"确实撤掉了画面"（而不是只停了主线程更新）；
- 用途 ②：读像素归属（同一位置同一天体，确认不是换成另一颗/另一带）；
- 用途 ③：给报告附"哪一层没了"的视觉证据，防止下一轮复现时对不上场景。

---

## 6. 需要新增的工具与代码

### 6.1 必须：`tools/debug/fill-ab.ps1`（宿主脚本，不改 app）

**为什么必须**：本实验有 20+ 臂 × 每臂 12 s × 2 轮 ≈ 10 分钟纯等待，
手工复制粘贴必然踩三个坑（忘了 reset、忘了还原层、采样窗口不一样）。
上一轮的"scheduler A/B"就是手工做的，所以在报告里专门写了一节"三个坑"。

脚本接口（建议）：

```powershell
param(
  [ValidateSet("baseline","arm","matrix","report")] [string]$Action = "baseline",
  [string]$Arm = "",                       # arm 名（见内部表）
  [int]$Seconds = 12,                      # 每臂采样时长
  [string]$Out = ".tmp-perf/fill",         # CSV 输出目录
  [string]$Serial = "emulator-5554"
)
```

内部结构（三件事，都要能单测式自检）：

| 件 | 内容 |
| --- | --- |
| `$Arms` 表 | 名字 → `@("sky air off")` 这样的命令数组 + `restore` 命令数组。**必须声明 restore**，脚本在每臂开始时先 restore（"回到全开"） |
| `Sample-Arm` | ①restore ②应用臂 ③`perf degrade reset` + `res reset` ④循环 `Seconds` 次：每秒取一次宿主 GPU ⑤结束取 `res` ⑥解析出 interval 中位数 / p95 / fps / CPU% / GPU 均值与最大 |
| `Write-Csv` + `report` | 追加一行 CSV；`report` 按臂聚合（中位数、两次重复的方向一致性）并打印"Δ vs 基线" |

CSV 列（写死，便于后续用 Python/Excel 处理）：

```
arm,round,startedAt,intervalP50,intervalP95,intervalMax,bodyMean,fps,cpuOneCore,cpuAllCores,gpuMean,gpuMax,samples,notes
```

硬要求：

1. **找不到 qemu 进程时必须抛错**（不能静默写 0 —— 那会让整份报告失真）；
2. 每臂输出一行 `[fill-ab] arm=… reset=ok restore=ok` 的人类可读日志；
3. 脚本不修改任何 app 状态以外的持久化内容（**尤其不能碰 `porthole` 布局**，见 §6.3 陷阱 1）。

### 6.2 可选 P1：`perf fill`（app 内只读读数）

**为什么要有**：A/B 只能给出"Δ GPU%"，但解释不了"这 8 pp 对应多少像素"。
有了像素账，才能判定"覆盖线性"，也才能在真机上把 `GPUTime` 换算成"每兆像素多少 ms"。

**形态**（关键：**零帧内开销**）：

- 只在**命令被敲下时**算一次，不进帧循环；
- 新增纯函数 `FillBudget.estimate(viewport, windowAngularWidthPx=1776)` →
  估计覆盖像素（`1776 × 1776 × halfHeight/halfWidth`），并对每个可见窗求和；
- 输出一张层表：层名、是否可见、覆盖等级（`全屏 / 地平带 / 小面积`）、透明与否；
- 一行汇总：`总覆盖像素≈… Mpx，其中半透明层数=N，估算着色像素≈N×覆盖（双眼 ×2）`。

读数格式建议：

```
FILL: 窗=3 覆盖≈8.4Mpx（最大窗 1776×2208）半透明层=3 估算着色≈25.2Mpx×2眼
FILL: 层 air 可见 全屏 透明
FILL: 层 cloudDome 可见 全屏 透明
FILL: 层 terrain 可见 全屏 不透明
```

验收（单测）：

- `estimate` 是纯函数：给定 viewport 宽高比，返回的像素与手算一致（±1 px）；
- 层表在"全开"下必须与 `surface world` 读数一致（同一份可见性来源，不另建一套真相）；
- **不得**每帧调用（在 `perf fill` 命令实现里调用一次即可）。

### 6.3 陷阱（每一条都会让人得出错误结论）

| # | 陷阱 | 后果 | 正确做法 |
| --- | --- | --- | --- |
| 1 | **`porthole delete` 会在 1 s 内落盘**（`PortholeEditorHost.persistPortholesIfDue`，`PORTHOLE_SAVE_INTERVAL_SECONDS`） | 下一次启动窗就少了；后续所有测量都不一样 | 本方案**不用**删窗做覆盖实验（改用 §5.3 距离扫描）。万不得已要删：先 `porthole list` 记录，测完 `porthole undo` + `porthole save`，再 `porthole list` 复核 |
| 2 | `perf module` 只停 CPU，不撤画面 | "关了还不变"被误读成"这层不贵" | 想减片元必须配 `sky air/cloud`、`surface world`、`hud hide`，并截图证明撤了 |
| 3 | `perf degrade` 是瞬时 EMA、`res` 是最近 240 帧 | 两个数差 1–2 ms，互相矛盾 | 只比同窗口同类读数；本方案 interval 一律取 `res` |
| 4 | 跨进程比较 | 同机位 7 ms 差异（远大于 A/B 差值） | 一轮内不重启应用；必须重启时整轮重跑 |
| 5 | `perf on` 自带开销 | 与 interval-only 的臂不可直接比 | 全程 `perf off`，归因单独开一次 |
| 6 | 模拟器只有 **Lite** 着色器 | 模拟器测到的"片元代价"是**下界**；真机全量版更贵 | 报告里必须写"这是 Lite 版的下界"，E4 只能真机验 |
| 7 | 立体渲染按眼各跑一次片元 | 估算像素少一半 | 估算时 ×2（`未验证`，用真机 GPUTime 校准一次） |
| 8 | T3 里 `res` 被拒 | 拿不到 CPU/帧统计 | 只用 `T3-FRAME` 日志 + 宿主 GPU%；别硬发 `res` 然后误以为"没数据" |
| 9 | 走动 / 转头会改地形流式 | 把 CPU 变化算进 fill | 每臂固定姿态；覆盖变化只在 §5.7 专门做 |
| 10 | `cloud gpu` 默认状态未知 | 把"体积云开着"的代价记到穹顶头上 | 先 `cloud gpu` 读一次状态并记进 CSV `notes` |

### 6.4 明确**不**做的代码改动

| 不做 | 原因 |
| --- | --- |
| 为诊断加一个"渲染分辨率"开关 | 平台没有渲染目标，做不到；写出来会是一个假开关 |
| 改 `SURFACE_VIEW_BASE_WIDTH_PX` / `SKY_DISC_WINDOW_WIDTH_PX` 当"降分辨率" | 前者是 CPU 光栅贴图宽（降它只会让窗面更糊、片元不变）；后者是**带限标定常量**，改了会让细节判据失真（T7 根因 A 已踩过） |
| 为省几 pp GPU 去改观感参数 | `first-principles.mdc`：观感归专门分支；本项目只判"层数 / 是否画出来" |
| 把 `admitHeavy` 接到"续做"上做 CPU 对照 | 会造半成品（`FrameTask` 注释的"错画一张纸板"），且与 E1 无关 |

---

## 7. 实施顺序（四步，每步可停）

| 步 | 内容 | 产物 | 过不了怎么办（早停） |
| --- | --- | --- | --- |
| **1** | 写 `tools/debug/fill-ab.ps1`（§6.1）+ 跑 §5.0 / §5.1 基线 3 次 | CSV 前 3 行、噪声底 | 极差 > 2 ms / 6 pp ⇒ 先关后台、重启模拟器；仍不行则本轮只做真机 |
| **2** | 主舱：§5.2 层数臂 + §5.3 覆盖扫描 + §5.4 CPU 空转 | 主舱 fill 结论（H1 主舱部分） | 三层都不动、CPU 空转也不动 ⇒ 记录"主舱非 fill"，把预算留给 T3 |
| **3** | T3：§5.5 基线 + §5.6 层数臂 + §5.7 覆盖臂 | T3 fill 结论（H1 主证据） | 同 §4.3 早停表 |
| **4** | 写报告 `2026-12-08-fill-rate-diagnostic.md`（或同日续号）+ 更新索引条目 + 决定 E 系是否继续 | 报告 + 排期裁决 | 若判 H2 ⇒ 直接把排期切到 F1/F2 + 真机 A1 |

> 预计工时（不含等待）：脚本 2–3 h、主舱 1.5 h、T3 1.5 h、报告 1 h ≈ **1.5 天**。
> 每步之间**不需要**改代码，所以任何一步中断都不会留下半成品。

---

## 8. 验收清单

```
[ ] fill-ab.ps1 能在找不到 qemu 进程时报错（不是返回 0）
[ ] 每臂都执行了 restore + perf degrade reset + res reset（日志里能看到）
[ ] 每个"关层"臂都有一张截图，肉眼确认该层确实没了
[ ] 每臂至少 2 次重复，ABBA 顺序，方向一致才写结论
[ ] 结论三条判据（ΔGPU / Δ间隔 / ΔCPU）齐全，缺哪条就写"仅观察"
[ ] 报告里标注：模拟器 = 60 Hz + debug 包 + Lite 着色器 + 宿主整机 GPU 口径
[ ] 真机相关工作全部标 `未验证`，没有把模拟器数字写成真机预算
[ ] `porthole list` 与实验前一致（没有把窗删掉留在存档里）
[ ] docs/perf/README.md 索引已加一行；交接文档写明本轮结论与下一步
```

---

## 9. 结论怎么写（报告骨架）

跑完四步后，报告只需回答四个问题，每个问题一段：

1. **主舱**：近地圆面着色器是不是主要 GPU 成本？覆盖扫描的斜率是多少（pp / Mpx）？
2. **T3**：4 层里哪几层贵？各层 ΔGPU 与 Δ间隔；层数与 GPU% 是否近似线性？
3. **归因裁决**：H1 / H2 / 混合（主舱 H1、T3 H2 也算混合），并给出"下一步做什么"。
4. **缺口**：真机 GPUTime、全量着色器、multiview 是否 ×2、`cloud gpu` 的默认状态。

写进 `docs/perf/`，并在 `docs/perf/README.md` 加一行；若结论推翻了研究文档 §2 的某条判断，
**同时改研究文档**（它不是快照，是现行结论）。

---

## 10. 不要做

- ❌ 用 `porthole delete` 做覆盖对照却不还原（会落盘，污染后续所有测量）
- ❌ 把 `perf module off` 当成"撤了画面"
- ❌ 改 `SURFACE_VIEW_BASE_WIDTH_PX` / `SKY_DISC_WINDOW_WIDTH_PX` 当"降分辨率"
- ❌ 跨进程比较 A/B
- ❌ 用模拟器数字当真机 GPU 预算
- ❌ 为了"让数据好看"改场景（换天体、换带、走动）—— 覆盖变化只在 §5.7 专门做，且要标注
- ❌ 在第 2/3 步之前就动手改渲染（那会同时改被测对象与测量条件）
- ❌ 把 E1 的结论当成"优化已完成"—— 它只产出**归因**

---

## 11. 引用清单（按"支撑本文哪一条"排列）

平台与度量

- PICO Spatial Profiler / Trace（`frameDrop` 只在 Perfetto 可见、八类自动瓶颈、90 fps 目标）→ §4.5、§7 第 4 步、§9 缺口
- KB C48 / C99（宿主 GPU 计数器是模拟器唯一口径；"没跑满一个核也会掉到 40 fps"）→ §2.1、§4.5、§1.1
- `docs/knowledge-base/pico-spatial-runtime/03-performance-budget.md`（面数 350k / DrawCall 90 / 纹理 16 MB）→ §9 缺口（我们没有计数器）

片元与带宽

- [Google VR: Performance best practices](https://developers.google.com/vr/develop/best-practices/perf-best-practices) → §2.3（诊断法）、§4 判据
- [Vulkan: Tile Based Rendering best practices](https://docs.vulkan.org/guide/latest/tile_based_rendering_best_practices.html) → §1.2 H1、§5.6
- [Meta: PC rendering techniques to avoid for mobile VR](https://developers.meta.com/vr/blog/pc-rendering-techniques-to-avoid-when-developing-for-mobile-vr/) → §5.6 层数即预算
- [OpenXR/Vulkan: Native Multiview](https://docs.vulkan.org/tutorial/latest/OpenXR_Vulkan_Spatial_Computing/08_Slang_Spatial_Shaders/02_native_multiview.html) → §6.3 陷阱 7（双眼 ×2）
- [Meta: Primary stereo with foveated inset](https://developers.meta.com/vr/documentation/native/android/os-stereo-with-foveated-inset/) → §1.2（若 H1 成立后的 E4）

提交链

- [Android: BufferStuffing](https://android.googlesource.com/platform/frameworks/native/+/refs/heads/main/libs/gui/BufferStuffing.md) · [Android: Frame Pacing](https://developer.android.com/games/sdk/frame-pacing) → §4.4 噪声纪律

工程实现

- [Filament `View.cpp`（剔除故意不走 JobSystem）](https://github.com/google/filament/blob/f11780a4/filament/src/details/View.cpp) → §1.3

项目内

- [`2026-12-07-frame-budget-and-ablation.md`](2026-12-07-frame-budget-and-ablation.md) §1/§2/§4/§5 → §1.1、§4.4
- [`2026-12-07-scheduler-ab-measurement.md`](2026-12-07-scheduler-ab-measurement.md) §1.2/§1.3/§2.5 → §4.4、§5.4
- [`2026-12-07-optimization-avenues-research.md`](2026-12-07-optimization-avenues-research.md) §1.3/§4 → §1.4、§3
- [`module-switches.md`](module-switches.md) §2/§5/§6 → §5.2、§5.5、§6.3 陷阱 2/8

---

## 附录 A：命令速查（按用途）

```text
# 场景与清场
tier sublight / lever 0.5 / land 166 3 / planet 3 3 / face window body 3
panel hide / tablet hide / hud hide / egress / board

# 逐层显隐（减片元）
sky air on|off           空气透视层
sky cloud on|off         贴地云穹顶
cloud gpu on|off         GPU 体积云
cloud coverage <0..1>    云量覆盖（标定）
surface world [terrain|dome|cloud|sun|indicator|ship] on|off
surface world             读当前层状态
hud hide / panel hide / tablet hide

# 逐模块停 CPU（不撤画面！）
perf modules
perf module <key> on|off
perf module all on

# 读数
res                      帧间隔 / 帧体 / CPU / 内存 / 热线程（**T3 里被拒**）
res reset
perf on|off|report [raw N]|order|children

# 调度器（本轮全程 off）
perf degrade on|off|status|reset

# T3 唯一帧读数（logcat）
adb -s emulator-5554 logcat -s SpaceTraveler | Select-String "T3-FRAME"

# 宿主 GPU（KB C48）
(Get-Counter '\GPU Engine(*)\Utilization Percentage' -SampleInterval 1 -MaxSamples 12).CounterSamples |
  Where-Object { $_.InstanceName -like "*pid_$qemuPid*engtype_3d" }
```

## 附录 B：本轮做过但**不是**实施的动作（避免误解）

| 动作 | 结果 |
| --- | --- |
| 模拟器装 debug 包并冷启动 | 进程存活（`RES: 资源监视器已启动`），但**本轮没有做任何测量**；装包只为确认上一轮的构建产物还在 |
| `emulator-5554` 上 `am force-stop` + `am start` | 仅用于确认"通道要等 25–35 s"这一条事实（写进 §5.0） |
| 未做：任何 `perf` / `res` / GPU 采样 | 本轮按用户要求"不实施" |

> 也就是说：**本方案的任何预期值都还没有被测过**，全部是待验证假设。
