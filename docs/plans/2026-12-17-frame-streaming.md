# 保持画质的进舱与飞行性能方案 · 2026-12-17

[修前逐帧基线](../testing/emulator-1217/report.md) · [来源与方案取舍](../handover/iterations/2026-12-17-1058-bug-0399/research-1-texture-streaming.md) · [本轮验证](../testing/streaming-1217/report.md) · [BUG-0399](../bugs/BUG-0399-cold-entry-texture-anr.md)

先保证飞行模拟、输入响应和姿态连续，然后优化完整画面的交付时间。保持贴图分辨率、星数、采样函数、档位表与已定义的航点完成规则。没有设备证据前，不通过降低默认画质或关闭效果达成指标。

**复测后的优先顺序**　继续处理进舱和天空所有权，然后解决轨道线替换、切档首次建件和回调外等待。最终同航线三次的最坏间隔中位数为 400 ms，低于同机修前一次的 1217 ms，平均帧率和超 20 ms 比例仍未改善。先验证目标平台的等待链，再扩充缓存。

## 1. 停顿来自哪一段

| 场景 | 修前证据 | 处理边界 |
|---|---|---|
| 直达进舱 | 未插桩 U00/U02 主线程 4K 注册 5350/5650 ms | 单次 SDK 调用已超过焦点超时时间。先移出主线程，再谈分帧 |
| 地球出现 | U00 的 skyProxy 内两次创建 1038/1949 ms。S11 焦点 ANR 帧体 5380 ms，取栈时在材质参数等待 | 后台准备整张图，主线程只接收有效句柄及绑定。仍需跟踪 SDK 内部等待 |
| 正常开场 | 第一轮候选 I06 用时 5824 ms，同一回调包括场景挂载、首次建窗、轨道和地球刷新 | 分开首次挂载和飞行更新，继续测揭幕时间与黑窗 |
| 跃迁 | S12 前一回调 4739.6 ms，含装载 3139.9 ms 和天空层 1410.2 ms。吸积环同步段约 2.8 s | 在落点预测成立时预取，准备完再绑定。天空网格按层流入 |
| 透镜动画 | A12、B12 中 starAnimation 分别达 592.85、672.37 ms。几何已后台计算，仍然在一个回调串行注册六张 384² 图 | 改为逐张后台创建，收齐再换 |
| 持续航行 | S12 超 20 ms 的水幕上传 282 次、构造 25 次。两者嵌套在 warpShear 内 | 先复用结构，压力帧沿用上一份完整网格。继续治理 SDK 上传 |
| 地表采样 | 128×59 岩质光栅分配偶发超过 64 KiB，JFR 指向逐采样迭代器 | 重用既有频带数据，以索引按原序求和 |

### 技术依据

- PICO Spatial SDK 6.2.8 的 [TextureResource.create](https://developer.picoxr.com/spatial-api/6.2.8/spatialpack/core/com.pico.spatial.core.ecs.resource/-texture-resource/-companion/create.html) 要求创建期间位图不变，建议高分辨率创建使用协程。[MeshResource.createWithMeshModel](https://developer.picoxr.com/spatial-api/6.2.8/spatialpack/core/com.pico.spatial.core.ecs.resource/-mesh-resource/-companion/create-with-mesh-model.html) 与 [replaceWithMeshModel](https://developer.picoxr.com/spatial-api/6.2.8/spatialpack/core/com.pico.spatial.core.ecs.resource/-mesh-resource/replace-with-mesh-model.html) 均警告阻塞 I/O。旧 [ADR-0029](../architecture/ADR-0029-starmap-mesh-build-offload.md) 的保守限制在新建独占网格上可缩小。修改仍在渲染的活网格有读写冲突风险，本轮只把独占资源的新建放到后台。
- [Filament gltfio](https://github.com/google/filament/blob/main/libs/gltfio/include/gltfio/ResourceLoader.h) 的异步准备与定期收取、[Unity 上传时间片](https://docs.unity3d.com/cn/6000.0/ScriptReference/QualitySettings-asyncUploadTimeSlice.html) 和 [UE 纹理流送指标](https://dev.epicgames.com/documentation/unreal-engine/texture-streaming-metrics-in-unreal-engine?lang=en-US) 都可用于设计应用层队列。预算只能限制发起的工作，不能抢占已经进入的单次 SDK 调用。
- [SIGGRAPH 2024 移动端连续渲染](https://advances.realtimerendering.com/s2024/content/Cao-NanoMesh/AdavanceRealtimeRendering_NanoMesh0810.pdf) 从粗几何开始，按可见性继续加载。可在现有球面代理、真实圆面、地表带之间应用这个顺序。[SIGGRAPH 2025 纹理流送](https://www.yiningkarlli.com/projects/gpuptex.html) 提供按需分页的思路。项目暂以整图、图集槽、天空层为单位，直接实现稀疏纹理需要底层 API 与页表支持。
- [异步时间扭曲](https://developers.meta.com/horizon/blog/asynchronous-timewarp-on-oculus-rift/) 会在显示前利用更新的头姿重投影。[Android Frame Pacing](https://developer.android.com/games/sdk/frame-pacing) 关注帧提交节奏和排队延迟。本项目通过 SpatialView 提交场景，应用层只复用当前可用的资源。仍按当前眼位更新姿态和 HUD。没有新增系统重投影、插帧、屏幕截图回放或自管交换链，也不把重复显示计入应用帧率。

## 2. 本轮实现

| 模块 | 当前策略 | 内存和失败路径 |
|---|---|---|
| [进舱](../../app/src/main/java/com/spacetraveler/content/UniverseStage.kt) | 两条入口共用一次 IO 任务，画质请求在空间线程抓取，完成后一次发布，取消时回收未交接的图。正常开场挂载帧后才开始第一次飞行回调 | 保留原画质及原失败兜底。仅一份首帧天空。未新建第二份全景占位 |
| [准备槽](../../app/src/main/java/com/spacetraveler/platform/PendingResource.kt) | 同键合并，换键作废排队任务。帧线程只取已完成结果。旧工作若晚到，通过回收回调关闭句柄 | 每槽只保留一个待领结果。无法中断的旧任务允许完成，清理与领取互斥 |
| [黑洞透镜](../../app/src/main/java/com/spacetraveler/blackhole/adapter/BlackHoleLensBakeJob.kt) | 像素烘焙结束后，借助[分批交接](../../app/src/main/java/com/spacetraveler/platform/StagedResourceBatch.kt)逐张后台注册。每帧最多领一件，六张有效才一次切换 | 保留原吸积环，继续用原光路、色调映射与交叉淡化。中途取消、创建失败和失效会释放部分成品 |
| [地球](../../app/src/main/java/com/spacetraveler/surface/adapter/DeferredSurfaceTexture.kt) | 首张银河图释放位图后预取 DEM 与反照率。后台串行解码、翻行和创建，全局句柄按帧错开接收，失效则重建 | 保留两张 2048×1024、原翻行与采样。材质已有绑定继续使用。首次无图时沿用原占位 |
| [星空](../../app/src/main/java/com/spacetraveler/porthole/SkyLayerPreload.kt) | 全量星点、晕圈、深空、轻量星点和程序化星点串行创建，每次最多接收一层。权重表生产锁与 LRU 访问锁分离，深空亮度及星系键参与过期判断 | 旧层按原规则拆除，不把上一星系的星野画到下一星系。未完成时保留正确的底图。失败沿用层级重试 |
| [到站](../../app/src/main/java/com/spacetraveler/porthole/ArrivalRingPreload.kt) | 数据就绪后以同一星体种子预制全尺寸过渡吸积环，完成后隐藏挂载，将实际等待与绑定记入下阶段估计。两个放行点均校验目标系统与消费状态 | 在途最多一张待领环，切目标、离开或销毁清理。15 s 上限防止永久等待。失败沿用星体降级。已有透镜按原种子校验。非跃迁直接摆位仍保留即时路径 |
| [红移水幕](../../app/src/main/java/com/spacetraveler/warp/WarpRedshiftCurtain.kt) | 每侧缓存一个半径的不可变位置及噪声空间项。相同环只查一次色表。飞行帧已用满 20 ms 时，稳定期常规刷新最多延后一次，期间仍更新朝向、相位。首建、补齐后片与淡变不增加等待 | 两片偏移量共 4400 个 Float，约 17.2 KiB，另存两组 440 个位置。半径变化整份替换。不会修改还在使用的旧数组 |
| [地形](../../app/src/main/java/com/spacetraveler/celestial/terrain/SurfaceTerrain.kt) | 遍历既有频带改用下标，保持浮点顺序和种子 | 不增加常驻数据，降低 GC 风险。见 [BUG-0011](../bugs/BUG-0011-surface-view-alloc.md) |

### 时间和空间预算

按 ARGB_8888 估算，4K 全景 32 MiB，8K 为 128 MiB。两张地球图的基础像素共 16 MiB，翻行时一张源图和一张目标图共约 16 MiB，串行可避免两次翻转同时驻留。512² 吸积环像素数组和位图各 1 MiB。六张 384² 透镜图每组约 3.38 MiB。像素数组与平台资源在交接时可同时存在，另有一张约 0.56 MiB 的临时位图。完整未压缩 mip 链约再加三分之一。这些是按尺寸计算的量级，不包含 SDK 暂存、驱动、对齐和其他进程，不能当实测峰值。保留原有 8K 选择和低内存降档顺序。

## 3. 后续实施顺序与门槛

下列是待验收工作。先以 50 FPS 的 20 ms 为项目门槛。如设备实际目标为 72 或 90 Hz，同时按 13.89 或 11.11 ms 统计，取更严格的一档。

### P0 继续拆分进舱

1. 在正常开场的 mount 里分别跟踪星图宿主、HUD 网格、控件、房间遮挡、地球材质、首个可交互回调。把无可见需求的星图网格预备移出挂载帧。一次只提交一组新实体，先安排基础舷窗、必需输入与姿态，随后是 HUD 和次要层。不能先隐藏真实加载等待再宣布成功。
2. 给每类创建、首次绑定、材质变更单独记录排队、工作、主线程提交、过期及释放耗时。用最近 64 次 P95 估算开销，剩余时间不足则延后可选项。初始每帧可选提交预算取 2 ms 或帧预算 15% 中较小值，预留输入与合成时间。不能拆分的长调用必须重构为独占后台资源，首次仍超 100 ms 的调用单独立项。
3. 复查主线程卡在 setParameter 时 SDK 线程的等待链。先缓存不变参数，保留身份、材质代次和失效判据，将每帧回读校验改成调试开关前先补等价性测试。独立复测 [浏览器进程启动](../bugs/BUG-0400-browser-process-start-anr.md)，继续保证页面加载前扩展已就绪。

### P0 用航程覆盖准备时间

- 继续使用 [LegPacingPlanner](../../app/src/main/java/com/spacetraveler/warp/LegPacing.kt) 和 [ArrivalBodyPreload](../../app/src/main/java/com/spacetraveler/universe/ArrivalBodyPreload.kt) 的状态。保持 30–120 s 表演与 5–10 s 抵达范围，沿用既有装载、捕获、超时和玩家接管语义。
- 团到星系提前请求天图与权重表，星系到行星系请求主星、天空和大尺度轨道，行星系到抵达请求精细表面、透镜帧和近景代理。面向同一目标按依赖图最长路径估计，不相加并行任务。建议提前量取排队 P95、准备 P95、提交 P95 加安全余量之和，冷样本使用原估计。抵达时间余量小于提前量时开始预取，装载不足由现有规划器在允许速度带内平滑吸收。每次重规划记录原因，不通过伪造进度、改坐标或抬高物理速度上限掩盖等待。
- 巡航以接触时间和视角阈值预测下一档，结合锁定目标、相对速度与注视方向。手动油门不受资源队列接管。玩家转向或取消时保留当前正确几何、撤销无关预取。优先保留当前可见层和下一目标的最低完整表示，再按重建时间与占用淘汰，先清无引用的远景候选。
- 统一以目标地址、种子、档位、材质版本、视图代次为键。调度只保留最新请求。全局限制重型任务和在途字节，初始只允许新增一份即将替换的可见层。资源池出现 NO_MEMORY 或系统回收压力时暂停猜测性预取，逐级回收后再试。附着中的对象不能进入淘汰队列。

### P0 防止旧天空失效，复用同一星系的资源

- 修前与候选在进入疾驰后回落均触发了 [BUG-0084](../bugs/BUG-0084-sky-texture-closed-then-resupplied.md) 的保护分支。对母星系底图从注入、临时解绑、再绑定到释放打同一个资源编号。先验证由场景持有、解绑不释放、换档成功后再归还的方案，核实平台池压力及热切换。未核实有效性之前不把失效引用交给材质。
- A/B/C 各两次为同一星系准备程序化星点，中途疾驰隐藏星点，退出再请求。C 第一次准备完成时该档已退出，旧资源正确作废，最终一次挂载成功。可把「短暂隐藏」和「目的星系已改变」分开，在同一星系短暂隐藏期间额外保留一份已准备的网格或 CPU 数据。计入池预算，键包括半径、权重场和亮度，切走、内存压力或离开场景立即丢弃。
- D12 的 550 ms 峰值之一在 [advanceWarpShear](../../app/src/main/java/com/spacetraveler/tablet/PortholeEditorHost.kt#L23851) 内占 517 ms。进星区跃迁时先走 [深空亮度替换](../../app/src/main/java/com/spacetraveler/porthole/PortholeSpace.kt#L3654) 重做 2068 个对象，再启动船尾星系后掠，当帧又隐藏深空。热切换仍会修改活网格，新建天空层的优化没有覆盖这条路径。下次将光照、材质首次创建、后掠启动分开打点，预建星系盘，并把同一帧的亮度请求合并到最终可见状态。若深空层最终隐藏，仅保存所需亮度，重新展示前再更新并检查颜色，避免渲染出错档的首帧。

### P0 按组交接轨道线，定位回调外等待

- D/E/F 的 195 个超 100 ms 间隔中，62 个的轨道上传超过 50 ms，其中 53 个的 [replaceWithMeshModel](../../app/src/main/java/com/spacetraveler/porthole/PortholeSpace.kt#L8024) 超过 50 ms。现有 [刷新控制](../../app/src/main/java/com/spacetraveler/tablet/PortholeEditorHost.kt#L21968) 限制了触发次数并对初建排队，仍需限制已存在的各组同帧替换。先缓存分组拓扑、固定的离散轨道点及宽度数据，对位置变化只算必要的投影。每组仅保留最新姿态，锁定线宽变更排在普通移动前。每帧在共享预算内至多提交一组，忙帧沿用当前几何。切星系立刻隐藏不匹配的旧组，不能借复用让旧星系的线留在新天空里。
- 若单组替换仍超预算，参照水幕的独占资源方案进行小样验证。先对一个高频组保留一份候选，验证释放、切换时序及锁定样式，逐步扩大。以三趟同航线轨道上传超过 50 ms 的次数、P99、VmHWM 和星系切换错线数为回归依据。
- 另有 111 个超 100 ms 间隔的回调外时间超过 50 ms，与前项可重合。同步采集主线程可运行延迟、渲染服务工作队列、Binder、缺页和 GPU 完成时刻。若 CPU 可运行却未获时间，应减少并发烘焙并降后台优先级。若在等平台资源，应减少同帧注册并保留已完成资源。若合成端持续过载，再评估材质、带宽和眼缓冲开销。

### P1 降低持续上传与剩余 CPU 开销

- 水幕先做真正的前后台两套独占网格实验。后台只填非展示槽，完成后空间线程按代次切换。在新网格可用前继续按本帧朝向绘制旧网格。确认 SDK 对资源引用与释放的完成语义后才能回写旧槽。若无法保证，采用不可变新资源或保留当前路径。颜色完全相同的帧可跳过上传。上限是前后片各两套，禁止无限排队。
- 若真机上传仍超过预算，评估把相位、色表、明暗移到材质端，只更新少量参数。先验证顶点色、极区、赤道接缝、方向、交替和淡变，按 [BUG-0343 相关记录](../perf/2026-12-10-planet-surface-shader-gpu-feasibility.md) 限制图编译内存。无证据前不扩大 ShaderGraph 规模。
- 单独验证静态天图离线预生成 mip 与 GPU 原生格式。[Android 纹理建议](https://developer.android.com/games/optimize/textures) 与 [Khronos BasisU 示例](https://github.khronos.org/Vulkan-Site/samples/latest/samples/performance/texture_compression_basisu/README.html) 可作参考。先证明 bundle 到设备的采样格式和池内占用，确认无需解回大位图，随后验证暗部色带、星点能量与几何对齐。DEM、法线和标定数据保持精度。未经验证不启用有损压缩。

## 4. 设备复测与发布条件

1. 使用同型号、同系统与刷新率、同档位、相近起始温度的头显，分别部署可诊断的 arm64 perf 对照版和候选版。按 [测试说明](../testing/streaming-1217/report.md) 的控制条件跑正常开场与直达各 10 次。若 perf 未开放调试入口，正常按钮测试与授权诊断构建分表。保留系统 ANR / crash、焦点、最长连续主线程占用、可交互时间、首次展示和热重入。
2. 以地球轨道、转头、星图、起降和 PGC 1014 为基线。每版本每场景交错各 3 次，长航至少 20 分钟，跟踪热降频、应用 PSS、运行时池与 GPU 帧时间。区分应用回调、提交、合成与真实显示帧，不能用重复帧抬高 Low。按 [Android ANR 诊断](https://developer.android.com/topic/performance/anrs/diagnose-and-fix-anrs) 和 [PICO Spatial Profiler](https://developer.picoxr.com/zh/document/spatial-toolkit/pico-spatial-profiler/) 对齐事件。
3. 验收要求为系统 ANR 与崩溃均为零，主线程无同步大图创建，冷启动不出现黑窗、错贴图或丢失输入。目标航线 3/3 到站、跳过 0，取消和重选时没有过期资源回贴。按场景报告平均、1% Low、0.1% Low、P95、P99、最坏、超 20/50/100 ms 比例。持续低于目标或跟踪中仍有秒级阻塞时保留未达标项，分路回退并继续定位。
