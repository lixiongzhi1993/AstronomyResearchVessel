# docs/perf：性能报告与开关表

口径统一：`模拟器已验证` / `真机已验证` / `未验证` 三档（见 `shared-knowledge-base`）。
**模拟器数字不能当真机性能预算**；GPU 只能取宿主计数器（KB C48），且是"模拟器整机"口径。

| 文件 | 内容 |
| --- | --- |
| [`2026-12-07-frame-budget-and-ablation.md`](2026-12-07-frame-budget-and-ablation.md) | 五个场景（舱内 / 浏览器窗口 / 网页视频 / 行星近旁 / 沉浸播放）的帧间隔、帧体、逐组件切片、CPU / GPU / 多核读数；35 段执行顺序与串行依据；逐模块消融与其噪声陷阱；缺口清单 |
| [`2026-12-07-scheduler-ab-measurement.md`](2026-12-07-scheduler-ab-measurement.md) | 调度器 `perf degrade on/off` 四组 A/B（近地 / 远带 / 进带转场）：收益 −1.0 ± 1.5 ms、为什么接近 0、进带 240 ms/帧的归因；剩余六个可调度方向与排期 |
| [`2026-12-07-optimization-avenues-research.md`](2026-12-07-optimization-avenues-research.md) | 外部资料与开源实现对照后的优化途径目录（A 度量 / B 可见性 / C 切片 / D 数据流 / E 片元带宽 / F 2D 附件 / G 模拟解耦）：每条的依据、预期、风险、验收；「不做」清单；实验顺序 |
| [`2026-12-07-fill-rate-diagnostic-plan.md`](2026-12-07-fill-rate-diagnostic-plan.md) | **E1 实施方案（未实施）**：平台没有渲染分辨率/FOV/离屏 RT 的事实、四类真实像素杠杆、主舱圆面与 T3 穹顶两个 fill 现场、判据（ΔGPU ≥ 8 pp + Δ间隔 ≥ 1.5 ms + CPU 不动）、20+ 臂实验矩阵与命令、`fill-ab.ps1` 设计、十个陷阱、验收清单 |
| [`2026-12-08-record-build-cost.md`](2026-12-08-record-build-cost.md) | 天体唱片「生成」耗时拆解：40 MB 音轨整条 62.9 s，其中 62.1 s（98.8%）是 `BodyBake` 逐纹素烘焙（786 k 纹素 ≈ 118 µs/px）；与全息球 256×128 读数交叉验证；设计预算 1–2 s 差 30–60 倍；五条候选改法与建议顺序；临时缓解（生成闸 + 分段日志） |
| [`2026-12-10-planet-surface-shader-gpu-feasibility.md`](2026-12-10-planet-surface-shader-gpu-feasibility.md) | `PlanetSurface` 能否 GPU 化的可行性与路线：编译 78 ms / 40.6 s / OOM 三档对照、每像素 288 次哈希的 ALU 账（~8 万指令/px）、为什么"提前跑"只摊编译不摊 ALU、PICO 官方与 OpenSpace/CDLOD/噪声体纹理的对照、A–E 五条路线与「编译阶梯」闸门 |
| [`2026-12-10-real-device-frame-probe-plan.md`](2026-12-10-real-device-frame-probe-plan.md) | 真机逐模块帧探针：八个用例（舱内 / 跃迁 / 接近 / 地表 / 唱片机 / BGM / 浏览器 / 3D 视频）的每帧联动、画面、数据与探针落点；`ProbeMeter` 帧外任务 / 独立帧循环；`PERF-LIVE` 每 5 s 自报；采集命令与判读口径；GPU / 平台进程的明确边界 |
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
