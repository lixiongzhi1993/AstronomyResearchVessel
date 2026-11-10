# ADR-0014：3D 资产格式与骨骼动画管线

- 状态：已接受（格式与骨骼政策；**代码未变**，无模型文件接入）
- 日期：2026-11-04
- 关联：变更报告 [`changes/2026-11-04-3d-asset-format-and-skeleton-policy.md`](../changes/2026-11-04-3d-asset-format-and-skeleton-policy.md)、
  [`model-generation/SKILL.md`](../../.cursor/skills/model-generation/SKILL.md)、
  [`asset-sourcing.mdc`](../../.cursor/rules/asset-sourcing.mdc)、
  [ADR-0002](ADR-0002-universe-generation.md)（程序化宇宙，资产只做舱内装饰）

## 1. 背景

### 1.1 现状：产物里一个模型文件都没有

| 事实 | 证据 |
| --- | --- |
| 所有几何都是程序化 `MeshResource` | KB `pico-emulator/05-observed-limits.md` C8（零 `.bundle` 依赖，`模拟器已验证`） |
| `editor-asset/` 模块不存在，`settings.gradle.kts` 只有 `:app` | 本机 `Test-Path editor-asset` = False |
| `app/src/main/assets/` 只有 `.bin`（星表）/`.jpg`/`.md` | 目录清点 |
| 唯一产生 GLB 的地方是 Tripo 生成暂存区 `tools/tripo3d/out/`，**未进产物** | 技能与 manifest 契约 |
| 校验器默认拒绝带皮肤（skin）的 GLB | `tools/tripo3d/validate_glb.py` `allow_skin=False` |

也就是说：**"项目使用 3D 模型文件"目前是能力，不是现状**。本 ADR 定的是"将来接模型时按什么规则接"。

### 1.2 平台只认五种格式

官方《骨骼动画》原文：

> PICO Spatial SDK only supports importing resources in **usdc, usda, usdz, gltf, and glb** formats.

`obj / fbx / stl / ply / spz` **不能**直接进引擎；Spatial Editor 的 USD Converter 可以把
`.glb .gltf .obj .stl .ply .spz` 转成 USD，`fbx` 连转换器都不列（要先在 DCC 里另存）。

### 1.3 骨骼在平台上有硬上限

官方《骨骼动画》"限制与要求"：

| 项 | 限制 |
| --- | --- |
| 骨骼总数 | 设备 **≤1024**；Spatial Editor **≤512**；**超过 512 动画无法播放** |
| 每顶点权重 | 系统自动取权重最高的 **4** 根骨骼并归一化（第 5 根起被丢弃） |
| 关键帧率 | 建议 24/30/60 fps，默认 24 |

性能侧建议（KB `pico-spatial-runtime/03-performance-budget.md` §1.1–1.2，官方性能文档口径）：
单模型骨骼 **≤72**、整场景**蒙皮网格 ≤15 个**、计数器 `Skeletal Animation Count` 可读。

两个数字不矛盾：**1024/512 是"能不能播"，72 是"该不该"**。本项目的玩法不需要高骨数角色，
所以预算按 72 立，硬上限只用来判"这个资产是否根本不可用"。

## 2. 决策

### 2.1 格式

| 资产类型 | 用 | 不用的理由 |
| --- | --- | --- |
| 舱内静态装饰件（座椅、控制台外壳、管束、标本） | **GLB**（保持 glTF，不转 USD） | 单位天然是米、单文件、可 `noCompress` mmap 加载；不经过编辑器就没有"编辑器材质覆盖 DCC 材质"的歧义 |
| 需要在 Spatial Editor 里摆位 / 调材质 / 做 Timelines | **USD**（`.usdc` 二进制 + 贴图目录，或 `.usdz` 单文件含贴图） | 编辑器只吃 USD；`usdz` 便于单文件分发 |
| 一个角色带**多套**骨骼动画、运行时切换 | **glTF** | glTF 的 `animations` 是独立数组，可按 index 运行时切 |
| 单个动画的高精度资产 | USD 也可 | 本项目无影视级精度需求 |

**USD 的关键限制（决定"多动画别走 USD"）**：USD 每套骨骼只能绑定**一个**
`rel skel:animationSource`。多动画只能靠"时间轴分段 + AnimationViews"或"运行时切 layer/文件"，
后者要应用自己写动画管理逻辑。

**明确不做**：把现有 GLB 批量转 USD 再编 `.bundle`。转换会重算材质与层级，
等于为了统一格式多一道可能出错的手工工序，而 GLB 本来就能加载。

### 2.2 加载路径（二选一，当前选 A）

| 路径 | 做法 | 代价 | 何时选 |
| --- | --- | --- | --- |
| **A（现在用）** | 模型放 `app/src/main/assets/`，运行时 `Entity.load(...)` | 没有编辑器可视化摆位；`.bundle` 的 mmap 优势拿不到 | 资产数量少、摆放全在代码里算 |
| B（将来） | 新建 `editor-asset/src/main/res3d/`，构建期由 **Spatial Tools** 插件编成 `.bundle`，`Entity.load("asset://X.bundle")` | 要加模块 + 插件；`.bundle` 在本地 `assets/` 看不到（构建期生成） | 需要在编辑器里摆场景 / 调材质 / 用 Timelines |

选 A 的理由：当前 `app/build.gradle.kts` 没有 Spatial Tools 插件、`settings.gradle.kts` 没有资源模块，
**引入 B 等于同时改构建链**；而 A 不改任何构建配置，且与项目"能 JVM 单测、能模拟器跑"的解耦要求一致。
切到 B 的判据：出现"同一资产要在编辑器里反复摆位"或"Timelines 编辑"的需求。

`.glb` 进 `assets/` 时应按 KB 建议加 `noCompress`（走 mmap），与 `.bundle` / `.ktx` / `.usdz` 同处理。

### 2.3 骨骼政策：默认不许，例外要立预算

| 状态 | 规则 |
| --- | --- |
| **默认** | 资产**不带骨骼、不带动画**（静态部件） |
| 允许例外 | **只有"有机形变"才允许**：生物、角色、软管束、柔性线缆 |
| 允许例外（2026-11-07 追加） | **随模型一起交付的飞船起落架收放**：资产只有一个网格、且动画要跟模型一起分发，运行时拆实体写 tween 反而会把几何切碎。预算仍是 4 骨 / 硬权重 / 两段片段，见 [`changes/2026-11-07-landing-gear-skeleton-animation.md`](../changes/2026-11-07-landing-gear-skeleton-animation.md) |
| 例外前置 | ① 先证明"程序化 / tween / orbit 做不出来"；② 预算按 §2.4；③ `validate_glb.py --allow-skin` 显式放行并留下理由 |
| 不允许的用途 | 用骨骼做"机械转动"（门、旋钮、机械臂的刚性关节）→ 用 `TransformComponent` + tween/orbit。**起落架例外见上一行，不推广到其它机械件** |

为什么机械件不准用骨骼：刚性关节用骨骼只是把矩阵层级搬进蒙皮管线，多付权重与采样成本，
而且**无法 JVM 单测**；`TransformComponent` 是纯参数，可单测、可调、可复用。

> 起落架例外的代价是明确的：`gear_retract` / `gear_deploy` 只能在引擎里整体播放，
> 不能逐条腿改参数；单条腿要独立控制时，回到 `TransformComponent`。

### 2.4 预算（进入项目前逐条卡）

| 项 | 上限 | 口径 |
| --- | --- | --- |
| 单模型骨骼 | **72** | 性能建议（官方性能文档）；超过要写理由 |
| 硬上限（不可越） | 1024 设备 / **512 编辑器** | 超过 512 动画无法播放 |
| 每顶点权重 | **4** | 系统取 top4 归一化，多的直接丢 |
| 整场景蒙皮网格 | **15** | 同上 |
| 三角面 | 部件 ≤8 000 / 道具 ≤3 000 | 项目既有预算（`model-generation` 技能） |
| 材质 / 贴图 | 1 个材质 / ≤1024 | 同上 |

> 这些是**设计上限，不是实测值**。真机拿到 Space Pro 后要量。

### 2.5 单位、轴向、轴心

| 项 | 规则 |
| --- | --- |
| 单位 | 米（glTF 与 USD 都以米为单位，尺度天然对齐） |
| 原点 | Stage 坐标原点是玩家脚下、Y 向上、−Z 为正前方（项目约定） |
| 轴心 | 静态部件**底部中心**（能按真实地面/台面落位） |
| 缩放 | 按 `tools/tripo3d/manifest.json` 的 `spatial.scale` 与 `pivot_bottom_offset_m`，**不要在代码里另写一套** |
| 朝向 | **不要**在 Tripo 侧设 `export_orientation`（官方警告：后续有后处理任务时可能静默产出错朝向）；朝向差异在导入侧处理 |
| 节点缩放 | 保持 1.0（非 1.0 节点缩放会破坏实例化与合批，`validate_glb.py` 已拦） |

### 2.6 制作与导入规范（不做就会撕裂 / 认错骨）

| 要求 | 后果 / 依据 |
| --- | --- |
| **单一闭合网格** | 多个独立 mesh 会导致权重分配不一致 → 动画时**撕裂**（官方动画设计） |
| 骨名唯一，左右加 `L/R` 前缀 | 引擎按名字识别骨架，重名会认错 |
| 删除无权重的末端骨 | 纯负担 |
| IK 控制骨取消 `Deform` | 否则控制骨也参与蒙皮 |
| 权重过渡：主骨 70–100% / 过渡 30–70% / 次骨 0–30% | 关节不塌陷 |
| **机械例外件用硬权重**（每顶点 1.0 只归一根骨） | 起落架这类刚性件做权重过渡会在腿根拉出斜面；硬权重同时保证不撕裂 |
| UV / 法线 | 法线朝外，无游离顶点与重叠面；四边形占比 ≥95%（官方建模指南） |
| 材质 | 单材质；DCC 里用 PBR，贴图 ≤1024 |
| 导入后检查 `CullingMode` | 部分 USD 导入后自动变 `NONE`（KB 04 §7.4）→ 封闭不透明物体改 `BACK` |

### 2.7 运行时调用约定

```kotlin
val character = Entity.load("asset://pico_robot_animated.glb")   // 放 Dispatchers.IO
entity.addChild(character)

val skinned = character.findSkinnedMeshEntity().toList()
val resources = skinned.firstOrNull()?.getAnimationResources()

skinned.forEach { it.playAnimation(resources[0]) }   // 返回 AnimationPlaybackController
```

| 约定 | 原因 |
| --- | --- |
| 多子 mesh **共用一套骨骼**时用 `findSkeletonRootEntity()` | `findSkinnedMeshEntity` 是旧代码兼容路径（KB 04 §7.5） |
| `playAnimation()` 后**不要** `use {}` 包 `AnimationResource` | 资源要一直开着才能连续播 |
| 播放控制走 `AnimationPlaybackController`（play/pause/stop/loop） | 不要反复 `playAnimation` 当"重播" |
| 资源**长期持有**才 `close()`；正常播完不手动关 | 官方示例在 `onCleared()` 统一关 |
| 加载必须在后台线程 | `Entity.load` 同步阻塞，主线程会掉帧 |

## 3. 与现行实现的边界

| 项 | 现状 |
| --- | --- |
| 程序化几何 | 保持不动（KB C8），本 ADR **不**要求改成模型 |
| Tripo 生成 | 仍然只产**静态** GLB；`validate_glb.py` 默认 `allow_skin=False` 不变 |
| 骨骼例外落地 | **未实施**：没有 `--allow-skin` 的调用点、没有蒙皮预算检查、没有动画资源生命周期代码 |
| 构建链 | **未实施**：无 `editor-asset`、无 Spatial Tools 插件 |
| 与 ADR-0002 的关系 | ADR-0002 定"行星/星空/星系程序化"；本 ADR 只管**舱内资产**，不碰宇宙生成 |

## 4. 后果

- **正**：格式与加载路径各只有一个默认答案，不会出现"同时维护 GLB 与 USD 两份"；
  骨骼例外有预算与前置条件，避免"为了一扇会转的门引入蒙皮管线"。
- **负**：路径 A 没有编辑器可视化摆位，复杂舱内布局要靠代码算；将来切 B 要改构建链。
- **后续**：真机拿到后按 §2.4 实测面数/骨骼预算；若接入 Timelines 或需要编辑器摆位，
  按 §2.2 切到 B，并把本 ADR 的"当前选 A"改掉。

## 5. 未验证（不要当结论引用）

| # | 未验证项 | 为什么重要 |
| --- | --- | --- |
| 1 | GLB 从 `assets/` 直接 `Entity.load` 的加载耗时与内存峰值 | 决定路径 A 能不能撑住"一间房 20 个部件" |
| 2 | `.usdz` 在 Android / 模拟器侧的实际可用性 | 官方列在支持格式里，但本项目一次都没试过 |
| 3 | 512 骨骼超限时"不播放"的具体表现（是否有日志 / 是否整实体不渲染） | 决定校验器要不要在导入前就拒绝 |
| 4 | 蒙皮网格 15 个 / 骨骼 72 的**真机**代价 | 官方数字是设计上限，不能当验收指标 |
| 5 | 导入后 `CullingMode` 自动变 `NONE` 是否也发生在 GLB（KB 只记了 USD） | 影响"是否要在导入后统一强制 `BACK`" |

## 6. 不要做

- ❌ 为了"统一格式"把 GLB 批量转 USD（转换重算材质与层级）
- ❌ 用骨骼做机械刚性关节（门、旋钮、机械臂）→ 用 `TransformComponent` + tween/orbit
- ❌ 在代码里另写一套缩放/轴心（必须读 manifest 的 `spatial` 字段）
- ❌ 设置 Tripo 的 `export_orientation`
- ❌ 拿官方 1024/512 骨骼上限当预算（预算是 72；上限只判"能不能播"）
- ❌ 在模拟器上给骨骼/蒙皮定性能结论（模拟器帧率与真机不可比，KB C31）
