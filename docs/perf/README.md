# docs/perf：性能报告与开关表

口径统一：`模拟器已验证` / `真机已验证` / `未验证` 三档（见 `shared-knowledge-base`）。
**模拟器数字不能当真机性能预算**；GPU 只能取宿主计数器（KB C48），且是"模拟器整机"口径。

| 文件 | 内容 |
| --- | --- |
| [v1.0.2 重启后复验](../testing/release-102-stability-1226/report.md) | [预定门槛](../testing/release-102-stability-1226/acceptance.md) · [交互对照](../testing/release-102-stability-1226/compare.html) · [逐项证据](../testing/release-102-stability-1226/cases.csv) |
| [v1.0.2 正式候选回归](../testing/release-102-1225/report.md) | 同机升级、双窗回调分布、火星与 PGC 1014 换图、功能验收及暂缓发布原因 |
| [疾驰水幕双缓冲与缓存压力](../testing/curtain-1225/report.md) | 前后片交接、过期恢复、帧末等待、太阳系和程序星系回归 |
| [资源预备与程序天空复访](../testing/adaptive-1224/report.md) | Debug 交替航线、星点权重与天图备份、帧末跟踪、低帧与定姿画面对照 |
| [综合性能审查与优化方案](2026-12-24-performance-audit.md) | 16 趟航线、1,601 个帧末切片、程序天空无损缓存实验与实施顺序 · [航次对照](../testing/performance-audit-1224/compare.html) |
| [项目性能优化指南](optimization-guide.md) | 持续更新的实测优化、低帧定位、飞行限速与缓存策略、画面验收和回退条件 |
| [非阻塞渲染复测](../testing/nonblocking-1224/report.md) | 两条航线、沉浸式星图、异步几何、网格寿命、跨星系天空与帧末等待 |
| [非阻塞渲染策略审查](../testing/resource-cache-1224/nonblocking.md) | 核对旧资源复用、交接失败和帧内同步操作，复算后台生成期间的帧间隔 |
| [程序图集与限速复测](../testing/resource-cache-1224/report.md) | 太阳系和外星系对照、热度表、异步落盘和画质边界 |
| [`2026-12-07-frame-budget-and-ablation.md`](2026-12-07-frame-budget-and-ablation.md) | 五个场景（舱内 / 浏览器窗口 / 网页视频 / 行星近旁 / 沉浸播放）的帧间隔、帧体、逐组件切片、CPU / GPU / 多核读数；35 段执行顺序与串行依据；逐模块消融与其噪声陷阱；缺口清单 |
| [`2026-12-07-scheduler-ab-measurement.md`](2026-12-07-scheduler-ab-measurement.md) | 调度器 `perf degrade on/off` 四组 A/B（近地 / 远带 / 进带转场）：收益 −1.0 ± 1.5 ms、为什么接近 0、进带 240 ms/帧的归因；剩余六个可调度方向与排期 |
| [`2026-12-07-optimization-avenues-research.md`](2026-12-07-optimization-avenues-research.md) | 外部资料与开源实现对照后的优化途径目录（A 度量 / B 可见性 / C 切片 / D 数据流 / E 片元带宽 / F 2D 附件 / G 模拟解耦）：每条的依据、预期、风险、验收；「不做」清单；实验顺序 |
| [`2026-12-07-fill-rate-diagnostic-plan.md`](2026-12-07-fill-rate-diagnostic-plan.md) | **E1 实施方案（未实施）**：平台没有渲染分辨率/FOV/离屏 RT 的事实、四类真实像素杠杆、主舱圆面与 T3 穹顶两个 fill 现场、判据（ΔGPU ≥ 8 pp + Δ间隔 ≥ 1.5 ms + CPU 不动）、20+ 臂实验矩阵与命令、`fill-ab.ps1` 设计、十个陷阱、验收清单 |
| [`2026-12-08-record-build-cost.md`](2026-12-08-record-build-cost.md) | 天体唱片「生成」耗时拆解：40 MB 音轨整条 62.9 s，其中 62.1 s（98.8%）是 `BodyBake` 逐纹素烘焙（786 k 纹素 ≈ 118 µs/px）；与全息球 256×128 读数交叉验证；设计预算 1–2 s 差 30–60 倍；五条候选改法与建议顺序；临时缓解（生成闸 + 分段日志） |
| [`2026-12-10-planet-surface-shader-gpu-feasibility.md`](2026-12-10-planet-surface-shader-gpu-feasibility.md) | `PlanetSurface` 能否 GPU 化的可行性与路线：编译 78 ms / 40.6 s / OOM 三档对照、每像素 288 次哈希的 ALU 账（~8 万指令/px）、为什么"提前跑"只摊编译不摊 ALU、PICO 官方与 OpenSpace/CDLOD/噪声体纹理的对照、A–E 五条路线与「编译阶梯」闸门 |
| [`2026-12-10-real-device-frame-probe-plan.md`](2026-12-10-real-device-frame-probe-plan.md) | 真机逐模块帧探针：八个用例（舱内 / 跃迁 / 接近 / 地表 / 唱片机 / BGM / 浏览器 / 3D 视频）的每帧联动、画面、数据与探针落点；`ProbeMeter` 帧外任务 / 独立帧循环；`PERF-LIVE` 每 5 s 自报；采集命令与判读口径；GPU / 平台进程的明确边界。**§7 是第二轮全场景收口读数**（八用例全部采到；含切片嵌套、`media status` 过期探针、BUG-0344 冷启动必崩三条更正） |
| [`2026-12-10-emulator-complex-route-frame-drops.md`](2026-12-10-emulator-complex-route-frame-drops.md) | 三航点复杂航线（火星→地球→谷神星）的帧率低谷采集：分段 fps 表（巡航 32 / 超巡接近 5.9–8.3 / 地表 9–13 / 装配单帧 5101.9 ms）、`perf report` 模块归因（`systemCruise` 12.9 / `starDust*` 13.7 / `sky` 11.2）、逐项与设计对照（T3 装配 = A 类缺陷 BUG-0349；`systemCruise` 与星尘节流 = B 类缺口）、导航球与锁定目标的自洽性核对（残差 0、夹角单调收敛） |
| [`2026-12-10-warp-tunnel-model-feasibility.md`](2026-12-10-warp-tunnel-model-feasibility.md) | 跃迁涡管模型 `docs/跃迁特效.glb` 的可行性：流向采样（轴 = 局部 `+X`、宽口 `+X` / 窄喉 `−X`、6 层差速自转 34.70°/s×{1..6}、**无轴向流动动画**）、性能（66.33 MB / 236 万绘制面 / 24 draw call / 5.8 层透明叠加 / 原材质 alpha 0.0047 近似不可见）、减面拐点（5,000/份 → 3 万唯一面、误差 p95 13.8 mm）、四个候选资产与三档落地方案 |
| [`2026-12-10-warp-curtain-rebuild-optimization.md`](2026-12-10-warp-curtain-rebuild-optimization.md) | 红移水幕「每帧重建 170 ms」的定性与优化：A 类（节流被单次耗时反杀）/ B 类（设计缺单次预算）判定；色相只是 `D` 的一维函数 ⇒ 1 维色表（77 节点 ≤ 1 级、一次构建 ≈ 15 ms）；预算闸、拆前后两片、淡出改材质乘子、顶点阶段（`β`/相位成参数 ⇒ 稳态零重建）的对照；`replaceWithMeshModel` 只能主线程 ⇒ 不支持"搬后台"这条捷径；**2026-12-10 真机复测=build 2.458 ms 达标、upload 8.4–10.1 ms 超 8 ms 条文** |
| [`2026-12-11-real-device-near-body-frame-budget.md`](2026-12-11-real-device-near-body-frame-budget.md) | **真机近天体带（登陆）帧预算复查**：15–200 km 稳定 **13–16 fps**，唯一大头是 `t2Raster`（39.9–45.4 ms/帧，占帧体 70%）；图像已在半分辨率（64 px 宽）、日志逐行 `推 1 片/帧` ⇒ **单片约 40 ms / 512 纹素 ≈ 78 µs/纹素**，一扇整图 ≈ 0.32 s、三扇一轮 ≈ 0.9 s、队列恒为"在途 2 扇 / 延后 2 扇" ⇒ `t2Raster` 每帧必付一片，25 ms 帧预算闸在这个粒度上等于不存在；窗口朝向转开立刻 61 fps（成本只与"窗外有没有地表"有关）；`surface gpu product on/off` 无差异（GPU 路径被 BUG-0343 策略闸挡死）；贴地带 T3 接管后 22.2 ms / 45 fps 不是瓶颈；四条候选改法与各自预期 |
| [`2026-12-11-real-device-seamless-landing-frame-budget.md`](2026-12-11-real-device-seamless-landing-frame-budget.md) | **删掉 CPU 光栅后的复查（同机）**：近天体带帧体 **64.3 → 13.6 ms（−79%）**、**14.3 → 44.8 fps（×3.1）**；三档高度（200 / 15 / 1.5 km）fps 全是 44.7–44.8、间隔 p95 全是 22.2 ms ⇒ 帧体稳定过 11.1 ms 预算、每帧掉一次 vsync，**45 fps 是 90 Hz 的一半而不是性能余量**；要上 90 fps 需再降 2.5–4.1 ms；`surface world terrain off` 不省帧（18.6 ms）⇒ **S 壳不是瓶颈**；剩余 13.6 ms 的分块未拆，下一轮判据是帧体 ≤ 11.1 ms |
| [`2026-12-10-real-device-warp-frame-budget.md`](2026-12-10-real-device-warp-frame-budget.md) | **真机跃迁帧预算一手账单**：受控三档表（`JUMP_STELLAR/GALACTIC/SUPERCLUSTER` 均 41–43 fps，星尘 `bake` 4.7–5.6 ms 占帧体 30–34 %）；**星尘三件套是嵌套切片，只能取最外层 `bake`，相加会重复计算**（本文早期版本误加得 12.9 ms / 81 %，已更正）；**帧体的真正变量是「窗是否在烘星尘」**：窗不在视野 11.7–12.0 ms / 46–48 fps、`bake` 0.7 ms，窗进视野 17.7 ms / 36.8 fps、`bake` 4.8 ms；**常驻大头是 `advanceSession 2.6 + furnitureGrab 1.7 + updateHud 1.2 = 5.56 ms（37 %）**，每帧必付；640 顶点 × 真机 12–15 ms/1000 顶点 = 7.9–9.3 ms；遮罩 build 2.458 ✅ / upload 8.4–10.1 ❌；换档帧 `warpShear` 106–191 ms × 5 次、船尾后掠件建模 650–673 ms；**无热降频**（满频 1.90/1.50 GHz、峰值 59.8 °C）；四条不成立的读数（冷启动 / 冲过目标 / 挖孔 / 动头） |
| [`module-switches.md`](module-switches.md) | `perf module` 开关表、耦合捆绑理由（地形+水体、飞行链）、不可关的归集行、消融纪律 |

复现手段（都在 app 内，不需要宿主侧 profiler）：

```text
perf on | off | reset
perf report [raw [条数]]     模块汇总 / 逐切片 / 帧外任务与独立帧循环
perf order                   帧内 35 段顺序 + 依据 + 实测耗时
perf modules                 开关状态
perf module <key> <on|off>   消融
perf degrade [on|off|status] 自适应调度：四档压力 / 每任务间隔 / 关掉它做对照
perf degrade reset           只清压力统计与放行时间戳（换机位、A/B 换臂；不动开关）
perf children                本进程 vs 兄弟进程（Gecko / :media / :gpu）
res                          帧间隔 / 内存 / 热线程 / 宿主不可见的 GPU
```

`perf on` 之后每 5 s 还会自动打一行 `PERF-LIVE:`（主舞台帧 / 前几个模块 / 帧外任务），
真机戴着头显时不必再发指令；逐模块明细仍用 `perf report`。
