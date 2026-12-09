# 交接 2026-12-07（性能方案：E1 填充率归因）

> 同一天已有 `handoff-2026-12-07-multimedia-browser-and-perf.md`（浏览器 + 首轮性能实测）。
> 本轮是**独立的一轮**（只写方案、不实施），按 `docs/handover/README.md` 的约定另起一份。

- 触发：用户「本轮会话不实施，先编写详细方案，并引用调研资料和分析结果。注意资料要编写尽可能详细，
  避免新会话无相关上下文导致对方案和调研结果理解不到位」，随后要求「整理项目，交接会话」
- 前置决策：用户在选项中选择 `fill_diag`（先做 E1 降分辨率诊断）
- 档位：本轮**没有任何性能测量**。所有数字都是引用上一轮实测；所有预期值 `未验证`

---

## 1. 变更内容

| 文件 | 改动 | 为什么 |
| --- | --- | --- |
| `docs/perf/2026-12-07-fill-rate-diagnostic-plan.md` | **新建**（约 480 行） | E1 的完整实施方案：平台能做/不能做、四类像素杠杆、两个 fill 现场、判据、20+ 臂实验矩阵、脚本设计、陷阱、验收 |
| `docs/perf/README.md` | 索引加一行 | 新报告要能被"不知道文件名"的人找到 |
| `docs/perf/2026-12-07-optimization-avenues-research.md` | §4 第 2 步加一句指针 | 让"实验顺序 → 方案"连得上，不用重新推 |
| `docs/requirements/notes-2026-12-07.md` | 追加一节「同日第二轮：性能优化方案，未实施」 | 「整理项目」的产出：需求 / 决定 / Agent 改进三条目，全部指向方案文档 |

**没有改任何代码**，因此没有「维护索引」任务（判据：只改 `docs/**/*.md` 且不含 `docs/index/` ⇒ 不必记账）。

---

## 2. 开发总结

### 已验证（`模拟器已验证`，仅限"环境与通道"）

| 项 | 结论 | 怎么验的 |
| --- | --- | --- |
| debug 包能冷启动 | 进程存活，`RES: 资源监视器已启动（窗口=1000 ms）` 出现 | `am force-stop` + `am start` + `logcat -s SpaceTraveler` |
| 调试通道**不是**启动即用 | 应用启动后约 25–35 s 才有 3D Stage 与调试服务；过早发 `perf degrade status` 会 `Connection refused` / 连接被意外关闭 | 上一轮与本轮各踩一次；已写进方案 §5.0 |
| 焦点窗口 | `mCurrentFocus=com.spacetraveler/.platform.LaunchActivity`（另一个 Stage 是 `com.pxr.scenarioprovider` 的 Unity 房间） | `dumpsys window` |

### 未验证（本轮的方案内容全部属于这一类）

| 项 | 状态 |
| --- | --- |
| 近地是否 fill-bound | `未验证` —— 这正是方案要回答的问题 |
| `ΔGPU ≥ 8 pp` 这个阈值是否合适 | `未验证` —— 噪声底要先量（方案 §5.1） |
| 主舱圆面 vs T3 穹顶谁更贵 | `未验证` |
| 模拟器 Lite 着色器与真机全量版的片元差异有多大 | `未验证`（模拟器上无法切全量版，KB C73） |
| `fill-ab.ps1` / `perf fill` 是否存在 | 都**还没写**（方案 §6） |

### 引用到的既有实测（不是本轮测的，转述自上游报告）

- 近地稳态：帧体 18–27 ms、整机 CPU 22–26%、帧间隔 31–41 ms、宿主 GPU 36.8–72.5%
- 进带转场：240 ms/帧，`systemCruise 205 → cruiseSurfaceBand 190 → t2Raster 114`，CPU 2.84 核
- 配对消融（浏览器场景）：全开 25.1/9.6 ms/39.9 fps → 关 telescope+sky+terrain 17.9/4.8 ms/55.8 fps
- 噪声：同机位帧体 ±1.9 ms；跨进程差 7 ms

---

## 3. 未完成工作

按方案 §7 的四步，全部未开始：

| 步 | 内容 | 前置条件 | 产物 |
| --- | --- | --- | --- |
| 1 | 写 `tools/debug/fill-ab.ps1`（restore + reset + 宿主 GPU 采样 + CSV + 聚合） | 模拟器能起、`emulator-5554` 在线 | CSV 前 3 行基线 + 噪声底 |
| 2 | 主舱：层数臂（§5.2）+ 距离扫描（§5.3）+ CPU 空转臂（§5.4） | 步 1 通过（interval 极差 ≤ 2 ms、GPU 极差 ≤ 6 pp） | 主舱 fill 结论 |
| 3 | T3：`egress` 进地表 Stage，层数臂（§5.6）+ 覆盖臂（§5.7） | 步 1；注意 **T3 里 `res` 被拒**，只能读 `T3-FRAME` 日志 | T3 fill 结论 |
| 4 | 写报告 `docs/perf/2026-12-08-fill-rate-diagnostic.md`（或同日续号）+ 索引 + 排期裁决 | 步 2、3 有结论 | 报告 + "E 系继续/降级"的裁决 |

可选 P1（不影响 E1 结论）：`perf fill` 像素账（纯函数 + 只在命令里算一次，零帧内开销）。

若裁决为 H2（present-bound）：直接把排期切到 F1/F2（2D / 附件瘦身）+ 真机 A1（Perfetto），
E2/E3 降级为低优先；若判 H1：按 E2 → E3 → E4（真机）顺序推进。

---

## 4. 注意事项

| # | 事项 | 为什么 |
| --- | --- | --- |
| 1 | **不要再去找"渲染分辨率"开关** | 平台没有渲染目标 / FOV / `CameraComponent` / 离屏 RT（`universe-visuals.md` §1.1）。经典半分辨率对照做不到，方案 §2.1 已写死 |
| 2 | **`perf module <key> off` 只停 CPU，不撤画面** | 想减片元必须配 `sky air/cloud`、`surface world`、`hud hide`，并截图证明。否则"关了没变"是假结论 |
| 3 | **`porthole delete` 会在 1 s 内落盘** | `PortholeEditorHost.persistPortholesIfDue` + 注册表监听。覆盖实验改用"飞远离行星"的距离扫描；万不得已删窗要 `porthole undo` + `porthole save` + `porthole list` 复核 |
| 4 | 每臂必须 `perf degrade reset` + `res reset`，且**全程 `perf degrade off`** | 压力计是 EMA + 0.4 s 停留，旧臂会污染新臂 6–24 帧；调度器抽帧会让各臂 CPU 工作量不等 |
| 5 | 只在**同一进程**内做 A/B | 同机位两次启动差 7 ms，远超 A/B 差值 |
| 6 | 模拟器 = 60 Hz + debug 包 + **Lite 着色器** + 宿主整机 GPU 口径 | 所有数字只能当"下界 / 相对值"，不能当真机预算（`shared-knowledge-base.mdc`） |
| 7 | T3 里 `res` 被调试通道拒绝 | 只能读 `T3-FRAME`（`logcat -s SpaceTraveler`）；别发 `res` 然后以为"没数据" |
| 8 | `cloud gpu` 的默认状态未确认 | 先读一次状态并记进 CSV `notes`，否则会把体积云代价记到穹顶头上 |
| 9 | 本轮装过 debug 包并冷启动过一次模拟器 | 设备上留的是**上一轮的构建产物**（没有本轮的代码改动），不影响后续 |
| 10 | `build_index.py --check` 会警告 `flight/TierTargetKind.kt`「没有抽到任何声明」 | 该文件只有**顶层扩展属性**，解析器不抽这类声明；`--check` 仍退出 0。属既有解析缺口，不是本轮引入，别当成本轮改坏了 |

---

## 5. 相关路径

- 方案：[`../perf/2026-12-07-fill-rate-diagnostic-plan.md`](../perf/2026-12-07-fill-rate-diagnostic-plan.md)
- 上游三份：[帧预算](../perf/2026-12-07-frame-budget-and-ablation.md) ·
  [调度器 A/B](../perf/2026-12-07-scheduler-ab-measurement.md) ·
  [优化途径调研](../perf/2026-12-07-optimization-avenues-research.md)
- 开关表：[`../perf/module-switches.md`](../perf/module-switches.md)
- 设计：[`../design/frame-scheduling.md`](../design/frame-scheduling.md)
- 需求条目：[`../requirements/notes-2026-12-07.md`](../requirements/notes-2026-12-07.md)
