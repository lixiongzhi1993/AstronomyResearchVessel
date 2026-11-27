# 修改报告：场景物体类别 / 分布探针（`scene objects` + `scene objects log`）

- 日期：2026-11-27
- 触发：开发人员要求新增两条探针（原话整理见 [`requirements/notes-2026-11-27.md`](../requirements/notes-2026-11-27.md) 末尾一节）
- 影响面：代码（新增 `debug/probe/scene/` 包、`debug/command/` 的两个文件、`tablet/PortholeEditorHost.kt`、`content/SurfaceStage.kt`）；文档（本报告 + [`design/scene-object-probe.md`](../design/scene-object-probe.md) + 索引）

---

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 新增能力 | 只有按模块散开的读数（`sky follow` / `starmap` / `hologram` / `render tiers`…），**没有任何"场景里现在有哪些物体"的全景读数** | 新增 `scene objects`：把当前 `SpatialViewContent` 的实体树按**组件**分类数一遍，给每类的数量 / 可见数 / 最近距离 / 方位扇 / 仰角跨度 / Top 名字，并列出**一个都没有**的类别 | 用户需求 1 |
| 2 | 新增能力 | 无 | 新增 `scene objects log [on\|off\|<秒>\|status]`：按类别周期打印**只含已实例化类别**的一行读数（默认 2 s，夹在 1–60 s） | 用户需求 2（明确要求"依赖 1、只打已实例化的"） |
| 3 | 分类口径 | 无 | 一类一行、**不重复计数**：按 `PORTAL > PARTICLE > GAUSSIAN > VIDEO > LIGHT > AUDIO > PHYSICS > ANIMATION > PANEL > MODEL > NODE > OTHER` 取第一个命中，于是各类计数之和 = 实体总数 | 自查：同一块地形同时挂网格 + 碰撞 + 刚体，三行各记一次会让人误判场景规模 |
| 4 | 遍历边界 | 无 | 深度 ≤ 16、实体 ≤ 4096，超限记日志并截断；只读（不改组件、不建删实体），任何一步异常只跳过该实体 | 解耦规则 §三（探针不许打断帧） |
| 5 | 两个容器 | 无 | 舱内 Stage（`PortholeEditorHost`）与地表 Stage（`SurfaceStage`）各自实现一份，读数只覆盖**当前容器** | 两者是不同的 `SpatialViewContent`，互不可见 |
| 6 | 单位与坐标 | 无 | 方位 0° = Stage **−Z**（正前）、+90° = **+X**（右手），与项目其它读数同一约定；仰角、距离都相对**眼位**，单位米 / 度 | 与 `glossary.md` 的坐标系约定一致 |

**不变式（可断言）**：

> 任一时刻，`snapshot.buckets` 各类 `count` 之和恒等于 `snapshot.totalCount`；
> 且 `buckets` 里出现的类别与 `logLine` 打印的类别**完全一致**（空类别一行都不打）。

这两条都由 `SceneObjectInventoryTest` 锁住。

---

## 2. 每条变更的展开

### 2.1 为什么按组件分类，而不是按实体名字

项目里给实体起的名字（`LandingHologram` / `SkyDome` / `CloudPuffs` …）是**给人读的**，
没有唯一性与命名约定：同一种东西可能在两处用不同名字，也可能有人忘了 `setName`。

组件则一定存在 —— 平台要画一个东西就必须挂对应组件，所以**组件集合是"它到底是什么"的
唯一事实来源**；名字只在分类之后作为细目展示（`topNames`）。

实现上分类用的是**组件简单类名的字符串集合**（`javaClass.simpleName`），不是 `Class` 引用：
这样 `SceneObjectInventory.classify` 不 import `com.pico.spatial.*`，单测可以直接传
`setOf("PortalComponent")`。

### 2.2 为什么一类一行（优先级），而不是多标签

一个实体可能同时挂 `ModelComponent` + `CollisionComponent` + `RigidBodyComponent`。
若允许多标签，"物理"会与"网格模型"重复计数，读数看起来比真实场景多一倍；
而这条探针的首要用途恰恰是**判断"东西到底有没有"**（例如 `粒子 n=0` ⇒ 云团粒子不存在）。

所以定成**一侧一个类别**：按优先级取第一个命中。代价是"既是网格又是物理体的地形"
只出现在"网格模型"里 —— 这条取舍写进设计文档，避免以后被当成漏洞"修"掉。

### 2.3 为什么日志只打已实例化的类别

用户口径：*"仅实例化后的物体打印 log，依赖上述 1，存在于当前场景时才会生效"*。

实现上不是"加一个过滤开关"，而是**结构上就只遍历 `buckets`**（`buckets` 本身只含非空类别）：
空类别在 `snapshot()` 里就被 `mapNotNull` 掉了。于是"没有粒子 ⇒ 日志没有粒子那一项"
是数据结构的直接结果，不依赖任何人记得加 `if`。

### 2.4 为什么要有上限

星图点云 / 星尘 / 地形块这类实体可能成百上千。探针是取证工具，
不该因为一次读数把帧时间吃掉：深度 16 与本项目最深的实体树（星图桌：根 → 屏 / 圈 / 点云 → 装饰）
相比有大量余量；4096 上限远高于实测总量（本轮舱内 **43 根 / 79 实体**）。

### 2.5 为什么两个容器各写一份

舱内 Stage 与地表 Stage（出舱后）是两个独立的 `SpatialViewContent`：
地表 Stage 的容器里没有 `PortholeFace_*`，舱内容器里没有地形块。
共用一份读数会让"我在地表但读数还在说舷窗"这种误判出现，所以两个宿主各自实现
（`PortholeEditorHost.sceneObjectsLine` / `SurfaceStage.sceneObjectsLine`），
**领域层只写一份**（`SceneObjectInventory`）。

---

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`design/scene-object-probe.md`](../design/scene-object-probe.md) | **新增**：现行设计（指令表 / 分类表 / 聚合口径 / 日志口径 / 边界 / 不做的） |
| [`requirements/index.md`](../requirements/index.md) | 新增一行指向本报告与设计文档 |
| [`requirements/notes-2026-11-27.md`](../requirements/notes-2026-11-27.md) | 文末追加一节：两条需求的原文整理、状态、Agent 改进 |
| [`changes/README.md`](README.md) | 2026-11-27 新增一行指向本报告 |
| [`index/files.md`](../index/files.md) | 4 个新文件的语义探针（人写） |

---

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `.\gradlew.bat :app:testDebugUnitTest` | 新增 2 个测试类（分类优先级 / 方位扇 / 仰角 / 缺变换 / Top 名字 / 只列已实例化 / 指令解析与夹取）全绿；全量 0 失败 | JVM 已验证 |
| `scene objects`（模拟器，舱内地球 100 m） | `根=43 合计=79 类=5`；`传送门 2/2 灯光 2/2 物理 2/2 网格模型 64/44 空节点 9/9`；`未出现: 粒子 / 高斯泼溅 / 视频 / 音频 / 动画 / 面板挂点 / 其它组件` | 模拟器已验证 |
| `scene objects log on 2`（模拟器） | 周期行 `SCENE-LOG · 根=43 合计=79 · 传送门 2/2 \| 灯光 2/2 \| 物理 2/2 \| 网格模型 64/44 \| 空节点 9/9`，无不存在的类别 | 模拟器已验证 |
| `scene objects log status` / `off` | `状态=开 间隔=2.0s · 5 类已实例化` → `状态=关`；状态查询与关闭不残留后台刷屏 | 模拟器已验证 |
| 真机 | 未做 | `未验证` |

---

## 5. 没覆盖的 / 未决问题

**这次没做**：

- 不做**树形打印**（父子层级）与按名字过滤：用户要的是"类别 + 分布"，
  树形留给需要时再加一个 `scene objects tree`。
- 不做**帧内预算接入**：探针是手动触发的低频读数，不进 `res` / 帧预算统计。
- 不统计**子世界**：舷窗 Portal 里的世界（`PortholeSpace.universeWorldRoot`）挂在本容器上所以会被数到，
  但地表 Stage 那样的独立世界要用地表宿主的读数 —— 两个宿主的读数**不合并**。

**未决**：

- `OTHER`（"其它组件"）一旦长期非零，说明平台新增了组件类型而探针没认 ——
  要不要在 `SceneObjectKind` 之外再打一行"未识别组件类名"，等第一次真的出现再说。
- 方位扇目前固定 8 个 45° 扇；若以后要判断"左右两簇"这类细节，需要改成可配置但**不改变默认读数**。
