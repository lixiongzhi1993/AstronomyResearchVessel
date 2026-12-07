# 交接 2026-12-02（天文望远镜：v4 资产定稿 + 握屏手动调节口径）

- 本轮性质：**文档同步 + 资产缺陷修复**。**没有 Kotlin 代码改动、没有进模拟器、没有新增真机数据。**
- 交接目的：让**没有当前对话上下文**的接续会话，凭本文 + 开发方案，直接开始实施望远镜功能。
- 唯一规格来源：
  - 施工图：[`docs/plans/2026-11-30-telescope-development-plan.md`](../plans/2026-11-30-telescope-development-plan.md)
    （资产 §2 / 拼装 §2.6 / 光学与放大 §5.1–§5.8 / **握屏调节 §5.9** / 数据流 §6 / 接线树 §8 / 测试 §9）
  - 资产事实：[`app/src/main/assets/telescope/SOURCE.md`](../../app/src/main/assets/telescope/SOURCE.md)、
    [`app/src/main/assets/ASSETS.md`](../../app/src/main/assets/ASSETS.md) §天文望远镜
  - 本轮设计变更：[`docs/changes/2026-12-02-telescope-screen-grip-interaction.md`](../changes/2026-12-02-telescope-screen-grip-interaction.md)
  - 资产缺陷：[`docs/bugs/BUG-0242-rigged-screen-rest-pose-missing.md`](../bugs/BUG-0242-rigged-screen-rest-pose-missing.md)

---

## 1. 变更内容（本轮真正改过的东西）

| # | 路径 | 改了什么 | 为什么 |
| --- | --- | --- | --- |
| 1 | `tools/asset/build_telescope.py` | `rigged_scene()` 给 `Screen` 网格节点写静止旋转 `R0 = screen_orientation()`；docstring 与报告文案改成"45° 在 `Arm` 网格、`R0` 在 `Screen` 节点，两个球关节仍是单位阵" | 整机 GLB 之前只写了平移，屏面朝墙，与拆件路线差 **154.2°**（[BUG-0242](../bugs/BUG-0242-rigged-screen-rest-pose-missing.md)） |
| 2 | `app/src/main/assets/telescope/telescope_*_v4.glb`（六份） | 重新导出并覆盖；只有整机变了（610,948 B，sha256 前 16 位 `6a83d2e42bbeec40`），五份拆件字节未变 | 同上 |
| 3 | `tools/asset/verify_telescope_assets.py` | 新增"屏幕静止法线"判据（容差 1e-2），作为 BUG-0242 的回归锁 | 只核面数不核姿态，才会让这个缺陷活到接线前 |
| 4 | `docs/plans/2026-11-30-telescope-development-plan.md` | 资产全部换成 v4（六份 / 四个关节 / 新尺寸 / 新哈希）；新增 **§2.6 拼装与摆放**、**§5.9 屏幕/连杆手动调节**；§0.2 / §1.1 / §6 / §8 / §9 / §11–§14 同步 | 用户要求"更新设计文档 + 使用说明 + 拼装方法" |
| 5 | `docs/changes/2026-12-02-telescope-screen-grip-interaction.md` | 新增修改报告：握屏调节、连杆挂 `Base`、限位 20°/30°、松手不回位、整机缺陷 | 设计变更必须留痕 |
| 6 | `docs/bugs/BUG-0242-*.md` + `docs/bugs/README.md` | 新增缺陷记录与两处索引行 | 缺陷知识库纪律 |
| 7 | `app/src/main/assets/ASSETS.md` / `telescope/SOURCE.md` | 大小 / 哈希 / 朝向 / 额外旋转 修正；新增拼装表与四条禁止项；拆件代码补 `qW · R0` | 资产事实必须可追溯 |
| 8 | `docs/glossary.md` §6.3 | 新增：屏幕握持 / 连杆视向 / 连杆约束球面 / 腕关节角 / 屏幕静止姿态 `R0`；望远镜口径改成 v4 拓扑 | 名词口径唯一权威 |
| 9 | `docs/requirements/index.md` / `docs/plans/README.md` | 望远镜状态与方案摘要同步到 v4 + 握屏交互 | 索引必须反映现状 |

**没做的**：任何 `.kt` 文件、任何 `docs/index/` 内容（本轮无代码结构变化）。

---

## 2. 开发总结（已验证 / 未验证分开写）

| 结论 | 证据 | 档位 |
| --- | --- | --- |
| 六份 v4 GLB 可解析、面数 916 / 432 / 1776 / 252 / 242 / 3618、整机四个关节齐全 | `python tools/asset/verify_telescope_assets.py` → `PASS` | `未验证`（离线几何，非引擎） |
| 整机屏面法线 `(−0.191, 0.391, 0.900)`，与拆件路线夹角 **0.0°**（修复前 154.2°） | 同一脚本「屏幕静止法线」一项，误差 0.0006；另有 trimesh 父链累乘对比 | `未验证`（离线几何） |
| 连杆穿模判据：压住显示区 0 顶点、埋进屏体 0.0 mm（含腕关节 ±30° 两端 26 个姿态） | `build_telescope.py` 的 `screen_clip_report` | `未验证`（离线几何） |
| 俯仰区间 −50°…+70°、连杆锥角上界 35°、腕角上界 55°、组合行程最坏埋点 2（阈值 ≤4） | `--check-pitch` / `--check-joints` 的输出（2026-12-02 上一轮跑的，本轮未重跑扫描） | `未验证`（离线几何） |
| 引擎内加载、关节写变换是否出画、材质观感 | **没做过**（望远镜零接线） | `未验证` |
| 握屏反解、限位夹紧、输入来源 | **没有代码** | `未验证` |

---

## 3. 未完成工作（按顺序，含前置）

### 3.1 先读、先拍板（不要跳过）

| # | 事项 | 前置 / 说明 |
| --- | --- | --- |
| 1 | 读施工图 §2 / §2.6 / §5.9 / §8 / §13 | 至少要能背出四个关节名与轴心、`R0` 在哪一层、握屏三行公式 |
| 2 | §11 未决参数：**15（0.5° 死区）** 必须在 S1 前定；**2/3/4/11/16/17** 在 S3 前定 | 建议默认值都写在表里（θ=±25°、窗半径不破 0.60、新增第 7 扇、读眼高 + 手动微调、限位 20°/30°、松手不回弹） |
| 3 | 抓取输入来源：模拟器**不给手柄位姿**（KB `03-input-modes.md`），真机才有 | 按 `modular-decoupling.mdc` §四，把"输入来源"与"反解"拆开；模拟器留调试注入 |

### 3.2 实施清单（一步都还没开始）

| 阶段 | 内容 | 前置 |
| --- | --- | --- |
| S1 | `telescope/` 纯函数包：`TelescopeObservation` / `TelescopePointing` / `TelescopeMountScale` / `TelescopeApertureGeometry` / `TelescopeReach` / `TelescopeSystemMarkers` + **`TelescopeScreenGrab`**（§5.9）与 7 个 JVM 测试 | §11-15 |
| S0 | 探针：P0 `SceneCaptureComponent` 能否指定视角 / 视场；P1 曲面 Portal；P2 目镜像面网格帧成本；P6 分级管线；握持输入能否拿到 | 可与 S1 并行 |
| S2 | `universe/ProceduralRecipe.kt`（版本 1）+ `systemsOf(galaxy, count)` 追加式扩容 + 测试 | 无 |
| S3 | `TelescopeMountRig` 接六份 GLB（四个关节）、`TelescopeScreenRig` 接握屏、球冠舷窗、装配组合 `s` 原子重算 | P1 + §11-2/3/4/11/16/17 |
| S4 | 目镜像面载体（`TelescopeImageRig` + 第二个 `RenderTierPump`，封顶 `PROXY`） | P2 / P6 |
| S5 | `ProceduralStarFill` + `TelescopeSkySampler`（虚拟相机前移求值） | S2、P4、§11-10/13 |
| S6 | `TelescopeLock` + `FlightSession.lockTarget` + 星图高亮 | S4、P4 |
| S7 | 已观测清单 | **明确不做** |

**建议的第一个动作**：写 `telescope/TelescopeScreenGrab.kt` 纯函数 + 单测（不需要 SDK、不需要模拟器），
因为它同时验证"资产拓扑对不对"和"限位口径对不对"：

```
输入：handPose(h, Qh)、grabOffset(o, Qs0)、球心 A、静止方向 u0、限位 20°/30°
输出：qA、qW、是否触到限位
判据：① |W−A| 恒 0.2904 m（随机 1000 组 qA/qW）；
     ② 超锥角时 qA 的旋转角恰为 20°，且 u 在锥面上；
     ③ 超腕角时 qW 的旋转角恰为 30°，方向保持；
     ④ 不写位置（接口里没有 position 输出）。
```

### 3.3 记账

新增 `.kt` ⇒ 任务表加 `维护索引：…`，本轮最后一步跑 `python tools/index/build_index.py --check`（退出码 0）。

---

## 4. 注意事项（踩过的坑 / 容易改错）

1. **`R0` 的层级**：整机里屏幕静止姿态挂在 **`Screen` 网格节点**；拆件路线必须自己写
   `screenEntity.setLocalRotation(qW · R0)`。漏了就是"屏朝墙 154°"。
2. **`u0` 不是 `(cos45°, 0, sin45°)`**：腕球比梁轴高 14 mm，实测 `u0 = (0.7063, 0.0482, 0.7063)`。
   用资产算，别用习惯值（差 2.76°，会让锥角判据偏移）。
3. **绝不写腕球心的位置**：`ScreenWristJoint` 的局部平移是资产常量，位置由位置拓扑决定；
   写位置会与资产的 0.4 mm 差异打架，还会破坏"长度不变"。
4. **先夹连杆、后夹腕部**：位置优先级高于姿态；腕部用四元数旋转角夹（`|w|` 处理双重覆盖），
   不要用欧拉角分解。
5. **两个球关节的静止旋转是单位阵**：写 `Quat.fromAxisAngle(axis, θ)` 就是"绕球心转 θ"，
   不要再乘初始偏置（唯一的偏置 `R0` 在 `Screen` 节点上，由资产带）。
6. **连杆挂 `Base`，不挂 `YawJoint`**：挂方位轴会在 yaw 15°–345° 撞控制盒，并把球从承窝里拔出。
7. **限位只在代码里**：资产不放挡块；改 20°/30° 之前必须重跑 `--check-joints`（组合行程最坏埋点 ≤4）。
8. **两条路线不要同时加载**：整机（推荐）与五份拆件二选一；`scale` 只写在装配根一层。
9. **构建脚本别并发跑**：`--check-pitch` / `--check-joints` / `--render` 同时跑会抢文件
   （2026-12-02 踩过一次：300 s 超时、管道为空）。
10. **文档表格里的竖线**：`|θ−φ|` 这类算式会打乱 Markdown 表格列数，正文一律写 `abs(θ−φ)`。
11. **模拟器没有手柄位姿**：握屏的真机行为无法在模拟器验；模拟器只验"注入位姿 → 关节动 → 不穿模"。
12. **2.84 m 不是设计前提**：实机眼高 ≈1.6 m；2.84 是模拟器视点平移后的读数（KB C34 / C51）。

---

## 5. 不要做

- ❌ 自动对准 / 自动回位 / 屏幕跟随方位轴 —— 用户 2026-12-02 明确"都是玩家手动的"。
- ❌ 把限位做进网格（加挡块、改几何）—— 用户要求程序判断。
- ❌ 给腕球心写位置、或用 `delay()` 制造跟手。
- ❌ 在领域层 `import com.pico.spatial.*`，或在渲染循环里散落 `if (gpu)`。
- ❌ 把五份拆件各自缩放，或同时加载整机与拆件。
- ❌ 直连 `ProceduralUniverse.galaxiesOf` / `systemsOf` 绕过"开启虚拟天体"开关。
- ❌ 用调试摆位的结果当"功能已实现"。
- ❌ 顺手开始 S0 以外的下一项开发（先把 §11-15 拍板）。

---

## 6. 索引与本机环境

- 索引：本轮无 `.kt` 改动，`docs/index/` 无需重生成；收尾仍跑一次
  `python tools/index/build_index.py --check`（结论见下）。
- 本机环境：`README.md` 第 6 节与 `docs/handover/portable-dev-environment.md` **无变化**；本轮没起模拟器。

> 校验结论：`python tools/index/build_index.py --check` 退出码 **0**。
