# 性能优化途径调研（2026-12-07）：外部资料 + 开源实现对照

- 目的：在**不动代码**的前提下，把"还能从哪些维度优化"这件事查清楚、排好序、写清依据
- 输入数据：本项目 2026-12-07 两轮实测（[帧预算报告](2026-12-07-frame-budget-and-ablation.md) ·
  [调度器 A/B](2026-12-07-scheduler-ab-measurement.md)）
- 档位：外部结论一律标 **官方文档 / 开源实现**（不是我们的实测）；
  与本项目数字的对应关系标 `模拟器已验证` / `真机未验证` / `未验证`
- 这不是设计变更，不需要修改报告；一旦某条要落地，按 [`design-change-report.mdc`](../../.cursor/rules/design-change-report.mdc) 另写

> **一句话结论**：卡顿的成因**已经不在"我们的 CPU 算得慢"**。
> 近地稳态我们只花 18–27 ms 帧体，而同一时刻整机 CPU 只用 22–26%（4 核里的 1 核出头）；
> 转场那 240 ms 里多核其实已经被吃满（**2.84 核**）。
> 所以接下来能拿到的收益来自三个完全不同的地方：
> **① 少做（可见性 / LOD / 合并绘制） ② 拆小（把不可中断的大活切成帧内预算） ③ 别让主线程等（双缓冲 + 提交队列）**。
> 继续在单线程里抠常数（现在是 12 ms 的 `systemCruise`）只能拿回 1–3 ms，量级不对。

---

## 0. 先修度量：现在的读数还不足以支撑"调哪里"

官方工具链里有三样我们现在完全没接的东西，缺了它们，下面一半的方向无法验收：

| 缺什么 | 官方依据 | 影响 |
| --- | --- | --- |
| **PICO Spatial Profiler / Perfetto**（`SpatialFrames`、`Bottlenecks`、`Spatial Metrics`） | 官方专文：帧分正常 / 晚帧 / 丢帧 / 过早帧，`frameDrop` 计数**只在 Perfetto 里可见** | 我们只能看到"自己的 35 段"，看不到引擎侧 2D 转贴图、合成、GPU 阶段 —— 而帧间隔里 11–13 ms 正是在那里 |
| **`adb shell setprop debug.sprt.fps.log 1`** | 同上（App FPS 需要它才显示） | 现在"APP FPS / SPR FPS"两个数拿不到，无法套用官方的判读三步 |
| **引擎侧计数器**（`Draw Call Count` / `Triangle Count` / `ViewAttachment` / `Effect_*Count`） | 官方 trace 清单 | `viewAttachmentCount`、2D 效果数是官方八类瓶颈里的两类，我们一次都没量过 |

> 结论：**P0 是接 Perfetto/PICO Profiler**（真机）；模拟器上它只能给"整机"口径，
> 但那也比现在"只有 logcat"强。项目内的 `perf` 继续负责"我们自己的 35 段 + 帧间隔"，
> 两者是互补关系，不是替代关系。

---

## 1. 外部资料综述（只写与本项目有关的结论）

### 1.1 平台提交链：帧间隔里的 10–15 ms 是什么

| 资料 | 核心结论 | 对本项目 |
| --- | --- | --- |
| [Android: BufferStuffing](https://android.googlesource.com/platform/frameworks/native/+/refs/heads/main/libs/gui/BufferStuffing.md) | 客户端生产快于合成器消费时会**排队积压**（buffer stuffing），越排越卡；系统侧的补救是**把动画时间轴整体推后一帧** | 我们 `withFrameNanos` 已经是 vsync 驱动，方向正确；但**任何一帧超时都会让后续帧排进队列**，所以"偶发长帧"的代价被放大 |
| [Android: Frame Pacing](https://developer.android.com/games/sdk/frame-pacing) | 帧间隔不一致常来自"渲染节奏 ≠ 显示节奏"；主动以最快速度提交会造成 queue-stuffing 并**增加一帧延迟** | 不该追求"越快提交越好"；**稳定的 30 fps 优于抖动的 40 fps**（我们的 `perf` 里 p95 落在 33/50 ms 就是这个形态） |
| [AOSP: VSync](https://source.android.com/docs/core/graphics/implement-vsync) | app / SurfaceFlinger / HWC 三者的相位决定延迟；一帧的延迟下限是两帧 | 帧预算应按 **11.1 ms（90 Hz）** 设计，不是 16.7 ms —— 模拟器是 60 Hz，所以模拟器上的"达标"在真机上其实是超支 |
| [PICO: Spatial Profiler](https://developer.picoxr.com/zh/document/spatial-toolkit/pico-spatial-profiler/) | 空间引擎目标 **90 fps**；帧分正常 / 晚帧 / 丢帧 / **过早帧**；八类自动瓶颈含 `Too Many View Attachments`、`Too Many 2D Effect Views`、`Heavy Frame Job`、`Heavy System Update` | ① 我们的压力阈值按 16.7 ms 标定，**真机要按 11.1 ms 重标**；② "2D 转贴图 / 附件数"是我们完全没量过的一类成本 |

### 1.2 PICO 官方预算（设计上限，不是实测）

| 项 | 官网上限 | 我们的现状 |
| --- | --- | --- |
| 三角面 | Full Space 整场景 **350 k** | 未量（`TerrainMeshBudgetProbe` 待接） |
| DrawCall | Full Space **≤ 90** | 未量；结构是"少而大"，但恒星三层 + 日珥 + 星点 + 天体 + 舱壁要数清 |
| 纹理 | 2048² ≈ 16 MB（ASTC/ETC2） | 银河带 2K ≈ 8 MB / 4K ≈ 43 MB（KB C30） |
| 主线程 | **不要每帧新建对象**、不要在 `update` 里同步加载资产 | 见 §3 的 `HeapTaskDaemon` 7–8.6% 与每帧 `describe()` |
| 判读三步 | 先比 `APP FPS` ↔ `SPR FPS` → 排干扰（非焦点窗口被限流 / 引擎省电）→ 再定位类型 | 我们现在连第一步都做不了（§0） |

> 补充一条官方原话（容器）：**"内容裁剪会产生较高的性能开销，不建议你把物体默认摆放为部分超出边界区域的状态"**
> （[空间容器 & 空间状态](https://developer.picoxr.com/zh/document/spatial-sdk/learn-about-spatial-containers-and-space-states/)）。
> 我们的舷窗/平板/中间屏如果长期骑在容器边界上，会白付裁剪成本 —— 这是**检查项**，不是结论。

### 1.3 VR 片元 / 带宽：靠近行星时 GPU 上到 70% 的那一半

| 资料 | 核心结论 | 对本项目 |
| --- | --- | --- |
| [Google VR: perf best practices](https://developers.google.com/vr/develop/best-practices/perf-best-practices) | 移动 VR 最常见的瓶颈是 **fill rate**；诊断法 = **临时降分辨率看帧率**；全屏后处理极贵；**不要 HDR / 尽量少 MSAA**；必须用压缩纹理 + mipmap；减少**透明 overdraw** | 我们的云穹顶 / 大气穹顶 / 星尘拖尾都是全屏或大面透明层 —— 这正是"近地 GPU 36.8→72.5%"的量级来源。降分辨率诊断法我们现在就能做（改窗口/纹理尺寸 A/B） |
| [Vulkan: TBR best practices](https://docs.vulkan.org/guide/latest/tile_based_rendering_best_practices.html) | 带宽是 TBR 的第一成本；**不要在片元里 `discard` / 写 `gl_FragDepth`**（会关掉 early-Z）；保留 depth write；减少 render target 往返 | 我们的行星表面 / 云 / 大气若有 alpha test（`discard`），在 TBR 上代价被放大；贴地时尤其明显 |
| [Meta: 移动 VR 不该用的 PC 渲染技巧](https://developers.meta.com/vr/blog/pc-rendering-techniques-to-avoid-when-developing-for-mobile-vr/) | tile 在片上内存算完后要 "resolve" 回主存，全屏多层 = 多次 resolve | 多一层全屏半透明 = 多一次 resolved 带宽；"层数"要当硬预算管 |
| [OpenXR/Vulkan: Native Multiview](https://docs.vulkan.org/tutorial/latest/OpenXR_Vulkan_Spatial_Computing/08_Slang_Spatial_Shaders/02_native_multiview.html) | 单次 draw 广播到双眼，CPU 开销减半 | 平台已接管立体渲染；**我们能改的是"每眼各画一份的东西"**（如按窗各自重算的几何），不是立体路径本身 |
| [Foveated inset（四视图）](https://developers.meta.com/vr/documentation/native/android/os-stereo-with-foveated-inset/) | 外围低密度 + 注视点高密度，总像素约**减半**；外围 LOD 可以更粗 | 真机若支持，是**量级最大**的 GPU 手段；但需平台开关 + 视觉验收，`未验证` |

### 1.4 地形 / 行星表面的流式与 LOD（对应 `cruiseSurfaceBand` + `t2Raster`）

| 资料 | 核心结论 | 对本项目 |
| --- | --- | --- |
| [CDLOD 论文](https://aggrobird.com/files/cdlod_latest.pdf) / [fstrugar/CDLOD](https://github.com/fstrugar/CDLOD) | 四叉树选节点；**每级只用一张固定网格**，高度在顶点着色器里采样；LOD 之间在顶点着色器里**渐变**（morph），所以切换不闪 | 我们"按块建网格（`bandGeom` 0.2–3.6 ms/块）"是 CPU 侧的大头。若改成"固定网格 + 高度图采样"，这段可以整段消失 |
| [GPU Gems 2 · Geometry Clipmaps](https://developer.nvidia.com/gpugems/gpugems2/part-i-geometric-complexity/chapter-2-terrain-rendering-using-gpu-based-geometry) | 高程图金字塔 + 环形平移；升采样、法线、细节**全在 GPU**，CPU 基本空闲 | 同上，且天然解决"换带时重建"的问题（只挪环，不重建网格） |
| [OpenSpace GlobeBrowsing](https://docs.openspaceproject.com/latest/reference/asset-components/Renderable/RenderableGlobe.html) / [论文](https://immvis.appvis.se/content/publications/2017_bladin_axelsson_globebrowsing.pdf) | 分块四叉树：**几何 LOD 与纹理层解耦**；tile 异步读取，**先用已有 tile 渲染，永远不等**；LRU 缓存；视锥 + 地平线剔除；每块带 skirt 遮缝 | 对应我们的**窗面图**（`t2Raster`）：图没画完就继续显示上一张，主线程永远不等 |
| 同上（异步地形） | worker 产出**完整不可变缓冲**，主线程原子换入；"绝不让主线程读半写缓冲"；in-flight 限 2–3 个 | 我们的"在途按窗存 + 完成才换上"已经是这个形态；缺的是**每窗在途上限**与**单片时长的自适应** |

### 1.5 任务系统与"切片"（对应四个未接线的 `HEAVY`）

| 资料 | 核心结论 | 对本项目 |
| --- | --- | --- |
| [Filament FrameGraph](https://google.github.io/filament/notes/framegraph.html) / [JobSystem](https://github.com/google/filament/blob/f11780a4/libs/utils/src/JobSystem.cpp) | 帧图按资源依赖拓扑排序、剔除不可达；JobSystem 是有界工作池 + `parallel_for` | 我们的 `FrameStage` 已经是"声明顺序即合法顺序"，等价物已有；缺的是**资源级依赖**（谁产出哪张图集） |
| [Filament View.cpp 原文](https://github.com/google/filament/blob/f11780a4/filament/src/details/View.cpp) | **剔除故意不走 JobSystem**："~100 µs for 4000 primitives on Pixel4" —— 作业系统开销大于计算本身 | 这是"**不要把小块活并行化**"的最硬证据；也说明并行只该给"每项都 ≥0.5 ms"的活 |
| [Unity Job System](https://docs.unity.com/en-us/engine/6000.6/manual/scripting/programming-distribute-work-threads/job-system/creating-jobs) | 尽早 Schedule、需要结果时才 Complete；**不要提交长作业**（worker 不 yeild，长作业会堵住别的链） | 对应我们"一次 114 ms 的 `t2Raster` 是不可中断的重活"：要么切小，要么放别的线程，不能占着 worker |
| [Time Slicing（Allen Chou）](https://allenchou.net/2021/05/time-slicing/) | 保存进度索引，每帧推进一部分，最后一段做收尾 | 我们可以直接照搬到"分块建网格 / 逐块上传"，**状态可恢复**是关键 |
| [Deadlines and async work](https://nomicon.app/engine/deadlines-and-async-work/) | **毫秒预算是非确定性的**；影响模拟的活要用"固定延迟 + 工作量单位"，纯表现的活（流式纹理、LOD 生成）才可以用 ms 预算 | 我们的地形/星图/星尘都是纯表现 ⇒ 可以用 ms 预算；但**降落判据不能用 ms 预算**（会随机器变） |
| [Roblox SchedulerService](https://engine.arthonier.com/docs/services/scheduler-service) | 命名队列 + 每帧预算 + 优先级 + `MsUsedLastFrame`；**单个作业超预算就整块超** | 与上一条合起来给出我们的闸门形态：队列 + 预算 + 可观测 `MsUsedLastFrame` |

### 1.6 渲染线程解耦（对应"主线程等大活"）

| 资料 | 核心结论 | 对本项目 |
| --- | --- | --- |
| [Godot RenderingServer](https://github.com/godotengine/godot/blob/15970165/servers/rendering/rendering_server_default.cpp) | 渲染线程独立泵命令队列；主线程的调用**入队**而不是直接执行；只有需要返回值时才 sync | 这是"主线程只产出命令"的成熟形态：我们可以把"建图集 / 建网格 / 上传"做成命令，主线程只 `push` |
| [Godot: thread-safe APIs](https://docs.godotengine.org/en/stable/tutorials/performance/thread_safe_apis.html) | **警告**：不要在其他线程直接做 GPU 资源操作（建纹理 / 改图像），会因同步而卡顿 | 我们的 `ST-T2-Upload` 已经是"上传线程"，但**建图集本身在主线程**；搬到线程时，GPU 侧必须走队列，不能直调 |

### 1.7 模拟与渲染解耦（对应每帧 12 ms 的 `systemCruise`）

| 资料 | 核心结论 | 对本项目 |
| --- | --- | --- |
| [Gaffer: Fix Your Timestep](https://gafferongames.com/post/fix_your_timestep/) | 用累加器把真实帧时间切成固定步长；渲染时用 `alpha` 在 `previous / current` 之间**插值**（四元数用 slerp）；只插值连续量 | 我们的动力学是"按真实 dt 一阶响应积分"（可接受），但**位置/姿态的展示量可以降频 + 插值**：这正是"角径小的天体 4 Hz 更新 + 线性插值"的合法性依据（连续，不是跳变） |
| 同上（反例） | **外插**在方向突变时会"回弹" | 禁止外插（我们会做"接近 / 掠过"这类突变），只用插值 |

---

## 2. 本项目热点地图（把上面的资料对到我们的数字上）

近地稳态（火星离面 166 m，`perf degrade on`，919 帧）逐切片：

| 切片 | 均摊 | 归属 | 外部对照 |
| --- | --- | --- | --- |
| `systemCruise` | **12.46 ms** | 我们的 CPU（纯数学 + 每帧分配） | §1.7 插值/缓存、§1.5 切片 |
| `cruiseSurfaceBand` | **7.14 ms** | 我们的 CPU（含 `t2Raster` 的推进） | §1.4 OpenSpace/CDLOD |
| `cruiseProximity` | 2.46 ms | 我们的 CPU | §1.7 |
| `cruiseSkyUpdate` | 1.69 ms | 我们的 CPU | §1.7 |
| `telescopeView` | 1.68 ms | 我们的 CPU（像面每帧重渲） | §3 可见性闸 |
| `skyProxy` | 1.46 ms | 我们的 CPU（代理球摆位） | §1.1（引擎侧不可见的那部分） |
| `warpShear` | 0.86 ms | 我们的 CPU | — |
| `updateHud` | 0.85 ms | 我们的 CPU + **Compose 重栅格** | §1.2 "2D 转贴图多" |
| `cockpit` / `starMap` / `navSphere` | 0.72 / 0.33 / 0.30 ms | 我们的 CPU | — |

另有三个**不在任何切片里**的成本，只能靠 §0 的工具看到：

| 成本 | 证据 | 说明 |
| --- | --- | --- |
| 平台 present / 合成 | 帧间隔 30–41 ms vs 帧体 18–27 ms | 差 11–13 ms；模拟器口径，真机不同 |
| 引擎 2D 渲染（面板转贴图 / 窗口合成） | `viewAttachmentCount` / `Effect_*` 未量；平板 + 中间屏 + 浏览器 quad = 至少 3 个附件 | 官方八类瓶颈里占两类 |
| Gecko / `:media` 子进程 | `tab7` 3.6–9.3%；浏览器打开时 | 我们在帧体里**一行都没有**；A/B 必须靠帧间隔 |

转场（`planet 3 3` → `land 166 3`）的归因已经很清楚（**切片有嵌套，均摊不可相加**）：

| 段 | 单帧 | 形态 |
| --- | --- | --- |
| `systemCruise` | 205 ms（p95 694，最大 874） | 同步、不可中断 |
| ├ `cruiseSurfaceBand` | 190 ms（p95 690） | 同步、不可中断 |
| │ └ `t2Raster` | 114 ms（p95 552，20/29 帧出现） | 主线程**逐窗把窗外行星表面画成一张图**，已分 8 片推进；但**单片实测 17–34 ms**（模拟器），本身就超一帧 |
| `cruiseOrbitRings` | 最大 121 ms；`cruiseOrbitUpload` 34.9 / `swap` 29.0 | 一次重建 |
| CPU | **283.9% 单核 = 2.84 核**；`ST-T0-EarthDisc` 36.7% | **多核已被吃满** |

窗面这条路**已经有**分片（`SURFACE_VIEW_SLICE_COUNT = 8`）、按窗在途队列、窗口休眠/外围降频、
200 ms 刷新间隔、后台纹理上传（平台对象一次 **800–919 ms**，已不在主线程）。
所以它不是"缺机制"，而是**三处乘法**：
`窗数 × 8 片 × 单片 17–34 ms`，而每片本身就可能吃掉两帧预算。

> 这条是本次调研最重要的判断：**转场的问题不是"没并行"，而是"总量大 + 主线程在等一条不可中断的链"**。
> 所以 §1.4 的"几何与纹理/图像解耦，先用旧图继续画"和 §1.6 的"主线程只 push 命令"是对症的；
> 而"再多开几个线程"不是（§1.5 Filament 的反例已经说清为什么小块活并行化会亏）。

---

## 3. 优化途径目录（A–H，按"量级 × 风险"排）

每条给：**依据 / 做法 / 预期 / 风险 / 验收**。序号可直接当任务 ID 用。

### A. 度量先行（前置，不改画面）

| # | 内容 | 依据 | 验收 |
| --- | --- | --- | --- |
| A1 | 真机接 Perfetto + PICO Spatial Profiler，开 `debug.sprt.fps.log 1`，抓三场景（舱内 / 近地 / 转场） | §0 | 拿到 `APP FPS / SPR FPS`、`frameDrop`、`Draw Call`、`Triangle`、`ViewAttachment` |
| A2 | 压力阈值按 **11.1 ms** 重标（90 Hz），而不是 16.7 ms | §1.1 | 真机 `perf degrade` 在 90 fps 稳态判 RELAXED |
| A3 | `perf` 补三个计数：每任务"放行 / 被压力拦 / 被上下文拦"；切片均摊与 p95 **同窗口**取、标注父子嵌套 | 我们的读数已自相矛盾（均摊 > p95、切片和 > 帧体） | `perf degrade` 能回答"抽帧真的发生了吗" —— **台账已落地（2026-12-07）**：`FrameTaskAdmission` + `FrameScheduler.admissionOf()`，`perf degrade status` 末段打印"放行/上下文/节拍/健康"。切片均摊与 p95 的口径统一**仍未做** |

### B. 少做：可见性闸（最大的一笔"零观感损失"）

| # | 内容 | 依据 | 预期 | 风险 |
| --- | --- | --- | --- | --- |
| B1 | 望远镜不可见（`TelescopeVisibility` 已有判据）或玩家未注视 ⇒ **整段不跑** `telescopeView`（不是抽帧） | `telescopeView` 1.68 ms；模拟器无眼位 ⇒ 恒 ACTIVE，真机才有收益 | −1.7 ms（真机） | 判错 = 该在的不在；判据必须保守 + 截图 A/B |
| B2 | 星图 / HUD 不在视野 ⇒ 整段不跑（HUD 只闸"读数与图标重建"，握持与指向不动） | `starMap` 0.33 + `updateHud` 0.85 + Compose 重栅格（引擎侧） | −1 ~ −3 ms（含 2D） | 破坏 `pointer-cursor` 的"每帧跟手"；必须按屏拆 |
| B3 | 代理球 `updatePlanetSphereProxies` 拆"摆位置（每帧）/ 建网格（`admitHeavy`）" | `skyProxy` 1.46 ms；设计文档已写明这是 2/3 级接线的**前提** | −0.5 ~ −1 ms | 返回值参与 impostor 账本，抽帧会错画（原则 2） |

### C. 拆小：把不可中断的大活切成帧内预算

| # | 内容 | 依据 | 预期 | 风险 |
| --- | --- | --- | --- | --- |
| C1 | **画面与几何解耦**：新图没画完之前**继续显示上一张**（`markStale` 已有雏形，现在会"先不显示"），并把"换天体才重建"扩成"换带也只重建变化的部分" | §1.4 OpenSpace（"永远不等 tile"） | 换带不再闪空/不闪旧地表 | 一张图的"归属天体"必须严格锁死（BUG-0070 就是闪了上一颗） |
| C2 | **单片按时间自适应**：不按固定 8 片，而是"单片目标 3–4 ms"，超了就减半行数、富余就加倍；每窗在途上限 1，窗数 × 片数不叠乘 | 单片实测 17–34 ms（模拟器）/ 3–10 ms（真机），本身超一帧；§1.5 Deadlines | 转场 240 ms → 每帧 ≤ 12 ms | 片数变多 ⇒ 整图更旧（代码注释已记这个反比）；要靠"旧图继续显示"兜住 |
| C3 | 轨道环重建做成"后台建 → 原子换" | `cruiseOrbitRings` 最大 121 ms | 去掉一个 100 ms 级尖峰 | 同上（完整不可变再换入） |
| C4 | 重活闸门改判**帧体 + 余量桶**（间隔只用于选降级级数）；`consumeSpare` 接上 | 近地 `余量 8.8 ms` 却 `重活=等待`；§1.1 间隔里 11–13 ms 不是我们的债 | 修掉"低帧率设备饿死重活" | 已记在 [perf 报告 §5.5](2026-12-07-scheduler-ab-measurement.md) |
| C5 | 切片粒度用**工作量单位**（行带数 / 块数），毫秒只用于"这一帧还能不能再推一片"的门槛；预算上限按 90 Hz 重标（真机 ~6 ms，现在 25 ms） | §1.5 Deadlines 文 | 行为可复现 + 真机不超帧 | 只有影响模拟的段必须用工作量单位；表现段可继续用 ms |

### D. 数据流：把 12 ms 的 `systemCruise` 拆开

| # | 内容 | 依据 | 预期 | 风险 |
| --- | --- | --- | --- | --- |
| D1 | 每帧零分配：`buildList`（`advanceSystemCruise` 内）、`location.describe()` / `sighting.describe()` 的字符串、`String.format` 热路径 —— 改预分配 + 脏值门控 | 官方"不要每帧新建对象"；`HeapTaskDaemon` 稳定 7–8.6% | −1 ~ −3 ms + 降 GC/抖动 | 状态快照要不可变，否则 HUD 读到半更新 |
| D2 | SoA / 预计算：天体中心、角位置、窗外映射按"每帧一次算好、多人复用" | Filament 的 `RenderableSoA` 切片 | 消除重复 O(n) | 缓存失效判据必须按实例引用（已有 `SystemGeometryCache` 先例） |
| D3 | 小角径天体**降频 + 插值**（4 Hz + lerp），最大角径那颗全速 | §1.7 Gaffer（只插值连续量、禁外插） | −3 ~ −6 ms | 高速掠过的亚像素滞后；用角径阈值把关 |
| D4 | 视野外 / 背面天体早退（只算位置，不算映射与轨道环） | §1.5 Filament 剔除 | −1 ~ −2 ms | 可见性判错 |

### E. 片元 / 带宽（靠近行星掉到 30 fps 的那一半）

| # | 内容 | 依据 | 预期 | 风险 |
| --- | --- | --- | --- | --- |
| E1 | **降分辨率诊断**（把窗面/纹理临时减半看帧率） | §1.3 Google VR 的诊断法 | 先判定是否 fill-bound（**下一步的前提**） | 只是诊断，不是优化 |
| E2 | 云 / 大气 / 星尘：量化透明层数与 overdraw，合并层或降低半透明面积 | §1.3（resolve 成本、overdraw） | GPU 36.8→72.5% 的那一段有实质空间 | 观感归专门分支；本项目只判"层数 / 是否画出来" |
| E3 | 材质去 `discard` / 不写 `gl_FragDepth`；保留 depth write；压缩纹理 + mipmap | §1.3 TBR best practices | 保住 early-Z / 降带宽 | 需要 `verify_bundle` + 像素归属验证 |
| E4 | 真机评估 foveated inset / FFR 是否可用 | §1.3（总像素约 −50%） | 量级最大 | 平台开关 + 视觉验收，`未验证`；不做就别写进预算 |

### F. 2D / 窗口 / 附件（官方八类瓶颈里的两类）

| # | 内容 | 依据 | 预期 | 风险 |
| --- | --- | --- | --- | --- |
| F1 | 面板"内容没变就不重栅"：HUD 文本按变化门控（数值 4 Hz、状态事件驱动），平板/中间屏同理 | §1.2 "文字转贴图多"是引擎 CPU 瓶颈 | 影响引擎侧，`perf` 看不到但帧间隔能看到 | 读数滞后 250 ms 是否可接受（玩家读数类，通常可以） |
| F2 | 附件数瘦身：不可见面板 `hide`（已有 `panel hide` / `hud hide`），或把静态面板烘成贴图 | `Too Many View Attachments` | 降低合成成本 | 静态面板烘焙要重做交互 |
| F3 | 检查容器边界：舷窗/屏是否长期骑在 `WindowContainer` 边界上 | 官方"内容裁剪开销高" | 去掉隐性裁剪 | 属检查项，需截图对照 |

### G. 模拟 / 渲染解耦（结构性，收益中等但降低抖动）

| # | 内容 | 依据 | 预期 | 风险 |
| --- | --- | --- | --- | --- |
| G1 | 位置/姿态的**展示量**降频 + 插值；判据类（降落许可、接管门）保持每帧 | §1.7 | 降 p95，不改均值 | 必须区分"展示量"与"判据输入"，混了会改变行为 |

### H. 不做的清单（每条都有依据）

| 不做 | 依据 |
| --- | --- |
| 把 35 段搬到多线程 | §1.5 Filament：小块活并行化亏；我们的转场已经用满 2.84 核，问题在总量与不可中断 |
| 提速提交（不等 vsync 猛提交） | §1.1 buffer stuffing / queue-stuffing：会加延迟并放大抖动 |
| HDR / 高 MSAA / 全屏后处理 | §1.3 Google VR 明确禁止 |
| 用外插补位置 | §1.7 突变时会回弹 |
| 用毫秒预算决定"降落是否许可" | §1.5 Deadlines：毫秒预算随机器变，会改变结果 |
| 为省 0.6 ms 造出一次错画 | 原则 2 的"该在的在"优先于性能（`first-principles.mdc`） |

---

## 4. 建议的实验顺序（先证伪，再动手）

| 步 | 做什么 | 为什么排这里 | 失败判据（早停） |
| --- | --- | --- | --- |
| 1 | A1 + A2 + A3（度量） | 没有 `APP FPS / SPR FPS` 与引擎计数，后面一半方向无法验收 | 真机拿不到 `frameDrop` / `DrawCall` ⇒ 先解决工具链 |
| 2 | E1（降分辨率诊断） | 一条命令就能分清"CPU 侧 vs fill-bound"，决定 E 系是否值得做。**方案已细化到 [`2026-12-07-fill-rate-diagnostic-plan.md`](2026-12-07-fill-rate-diagnostic-plan.md)**（含平台做不了"半分辨率"的替代设计与实验矩阵） | 分辨率减半帧率不变 ⇒ E 系降级为"低优先" |
| 3 | B1/B2（可见性闸） | 收益确定、风险可控、不碰跨线程 | 转头看向装置时首帧缺内容 ⇒ 回退 |
| 4 | C4（重活放行改判帧体） | 修一个"真机上会饿死重活"的隐患，改动小 | 重活仍不开工 ⇒ 检查 `consumeSpare` 是否接上 |
| 5 | C1/C2/C3（转场切片） | 绝对值最大（240 ms → 目标 ≤20 ms/帧） | 出现"旧窗面图与当前天体/带不一致"⇒ 违反原则 2，停 |
| 6 | D1/D2/D3（`systemCruise`） | 稳态收益 3–8 ms，且能降 GC 抖动 | 插值造成可见滞后 ⇒ 收紧角径阈值 |
| 7 | F1/F2（2D / 附件） | 引擎侧成本，必须先有 A1 的数据 | 读数滞后影响操作 ⇒ 只对"纯展示"面板做 |

---

## 5. 待核实（明确写成假设，不当结论）

| 假设 | 观察到的信号 | 怎么证伪 |
| --- | --- | --- |
| 每帧分配导致 GC 抖动 | `HeapTaskDaemon` 三组读数稳定在 **7.0–8.6%** | `perf` 打开/关闭状态下对比；或 simpleperf 抓 GC 相关符号 |
| JIT 在稳态仍在编译 | `Jit thread pool` **11–14%**（稳态） | simpleperf 看 `jit::Compiler` 占比；若成立，说明热路径方法数过多/多态调用过多 |
| `systemCruise` 的 12 ms 主要在"每帧分配 + 全量重算"而不是"天体数" | 远带（15 天体）8.4–9.7 ms vs 近地 12.5 ms，天体数相同、只有距离不同 | 在 `advanceSystemCruise` 内加 3–4 个子切片（走廊 / 引力井 / 逃逸锥 / 组装） |
| 模拟器 11–13 ms 的 present 在真机更小 | 官方 90 fps 目标 | 真机 A1 的 `CPUTime / GPUTime` 直方图 |

---

## 6. 参考资料

平台与工具

- [Android: BufferStuffing 设计说明](https://android.googlesource.com/platform/frameworks/native/+/refs/heads/main/libs/gui/BufferStuffing.md)
- [Android: Frame Pacing library](https://developer.android.com/games/sdk/frame-pacing) · [AOSP: VSync](https://source.android.com/docs/core/graphics/implement-vsync)
- [PICO: 使用 PICO Spatial Profiler](https://developer.picoxr.com/zh/document/spatial-toolkit/pico-spatial-profiler/) · [PICO: Retrieve and analyze traces](https://developer.picoxr.com/document/spatial-sdk/trace/) · [PICO: 空间容器 & 空间状态](https://developer.picoxr.com/zh/document/spatial-sdk/learn-about-spatial-containers-and-space-states/)

GPU / VR

- [Google VR: Performance best practices](https://developers.google.com/vr/develop/best-practices/perf-best-practices)
- [Vulkan: Tile Based Rendering best practices](https://docs.vulkan.org/guide/latest/tile_based_rendering_best_practices.html)
- [Meta: PC rendering techniques to avoid for mobile VR](https://developers.meta.com/vr/blog/pc-rendering-techniques-to-avoid-when-developing-for-mobile-vr/)
- [OpenXR/Vulkan: Native Multiview](https://docs.vulkan.org/tutorial/latest/OpenXR_Vulkan_Spatial_Computing/08_Slang_Spatial_Shaders/02_native_multiview.html)
- [Meta: Primary stereo with foveated inset](https://developers.meta.com/vr/documentation/native/android/os-stereo-with-foveated-inset/)

地形 / 行星

- [CDLOD 论文（PDF）](https://aggrobird.com/files/cdlod_latest.pdf) · [fstrugar/CDLOD](https://github.com/fstrugar/CDLOD)
- [GPU Gems 2 · Ch.2 Geometry Clipmaps](https://developer.nvidia.com/gpugems/gpugems2/part-i-geometric-complexity/chapter-2-terrain-rendering-using-gpu-based-geometry)
- [OpenSpace RenderableGlobe](https://docs.openspaceproject.com/latest/reference/asset-components/Renderable/RenderableGlobe.html) · [Globe Browsing 论文（PDF）](https://immvis.appvis.se/content/publications/2017_bladin_axelsson_globebrowsing.pdf)

任务系统 / 引擎架构

- [Filament FrameGraph](https://google.github.io/filament/notes/framegraph.html) · [Filament JobSystem.cpp](https://github.com/google/filament/blob/f11780a4/libs/utils/src/JobSystem.cpp) · [Filament View.cpp（剔除不走 JobSystem 的原文）](https://github.com/google/filament/blob/f11780a4/filament/src/details/View.cpp)
- [Unity Job System: create and run a job](https://docs.unity.com/en-us/engine/6000.6/manual/scripting/programming-distribute-work-threads/job-system/creating-jobs)
- [Time Slicing（Allen Chou）](https://allenchou.net/2021/05/time-slicing/) · [Timeslicing Batched Algorithms](https://allenchou.net/2017/03/timeslicing-batched-algorithms-across-multiple-frames/)
- [Deadlines and async work](https://nomicon.app/engine/deadlines-and-async-work/) · [Roblox SchedulerService](https://engine.arthonier.com/docs/services/scheduler-service)
- [Godot RenderingServer 实现](https://github.com/godotengine/godot/blob/15970165/servers/rendering/rendering_server_default.cpp) · [Godot: Thread-safe APIs](https://docs.godotengine.org/en/stable/tutorials/performance/thread_safe_apis.html)
- [Gaffer On Games: Fix Your Timestep](https://gafferongames.com/post/fix_your_timestep/)
