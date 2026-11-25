# 登陆 → 出舱 → 地表：方案卡点审查

- 日期：2026-11-24
- 触发：负责人提问——「天空背景一直跟玩家视角、地表世界从设计之初就是独立几何逻辑，
  按理出舱不该影响背景天空球的判定。那么玩家实施登陆天体的卡点到底在哪？」
- 范围：`porthole/`（宇宙装配）、`surface/`（地表与地形）、`egress/`（出舱领域层）、
  `content/UniverseStage.kt` / `content/SurfaceStage.kt`（Stage 宿主）、`tablet/PortholeEditorHost.kt`（组合根）
- 性质：**只审查、不改代码**。结论不构成设计变更；需要拍板的项在 §6。

---

## 0. 一句话结论

两个前提都成立，但成立的是**不同的层**：

- 「天空跟玩家」成立在**锚点数学**（球心跟眼），不成立在**出画通道**——天空是
  `PortalWorldComponent` 世界里的内容，只从舷窗窗面合成；
- 「地表几何独立」成立在**领域层**（纯 Kotlin、零 SDK），不成立在**装配层**——
  地形的观察点被写死成「窗心」，出画被写死成 Portal。

所以卡点不是「天空判定坏了」，而是 **一整套内容只长在「有窗 + Portal + 窗心视点」这一种形态上**；
再加一条同量级的结构问题：**承载这些状态的对象随 Stage 一起销毁**（`PortholeEditorHost` 是
`UniverseStage` 里的 `remember`，关 Stage 就 `dispose`），而存档里没有 `docked` / 落点 / 出舱阶段。

这两条（世界装配、状态所有者）是必须先解的硬结构；其余是欠账（入口、形象、移动、打包、预算）。

---

## 1. 两个前提的核实

### 1.1 天空「跟玩家」：在位置层成立，在合成层不成立

现存的天空有**两套**，都不是「背景层」：

| 套 | 谁 | 跟眼证据 | 内容 | 可见条件 |
| --- | --- | --- | --- | --- |
| 房间尺度星空穹顶 | `content/UniverseStage.kt` 的 `SceneHolder` | `followEye()`（:786-795，量化后写实体位置） | **银河带贴图**球 + 星点云；半径 `DEFAULT_SKY_RADIUS_M` = 6 m（:846-848） | 沉浸度 > 0 才挂实体（`sync()` :799-825） |
| 窗外的宇宙天球 | `porthole/PortholeSpace.kt` | `followEye()`（:2211-2242）；建窗时球心直接放到当前眼位（:1617-1621） | 星点 / 晕圈 / 深空三层 + 各天体层 | 有窗且 Portal 开着 |

关键结构（`PortholeSpace.kt`）：

- 世界根是 `Entity` + `PortalWorldComponent`（`buildSharedUniverseWorld`，:1728-1742），
  **由第一扇窗惰性创建**（`createUniverseWorld`，:1596-1630 里的 `sharedWorld ?: build…`）；
- 天球根 `skyAnchor` 是这个世界的子实体（:1742-1743），所有「天」都挂在它下面；
- 无世界时所有入口直接返回（如 :5212 / :5349 / :5415 / :5502 的 `val state = sharedWorld ?: return false`）。

> 所以「出舱影响的是背景天空球的**判定**」这个说法不准确：判定（球心、朝向）本来就不依赖窗。
> 真正断的是**合成**：`StageStyle.Full` 没有平台天空盒（ADR-0004 C7），本轮 V1 实测背景上 1/3
> 亮度恒 `0.0`（KB C82）；而窗外的天空只存在于 Portal 世界里 —— 没有窗就没有 Portal，也就没有画面。
> 房间那层 6 m 贴图球不能顶替：它贴的是银河带，与「当前站在哪颗行星的白天」无关。

### 1.2 地表「独立几何」：在领域层成立，在装配层不成立

| 层 | 现状 | 证据 |
| --- | --- | --- |
| 领域（纯逻辑） | 真正独立，零 SDK | `SurfaceFrame` / `TerrainHeightField` / `TerrainChunkKey` / `SurfaceContact` / `SurfaceDrawDistance` / `TerrainLodPolicy`；`TerrainChunkDetailFrame` 甚至写明「不需要任何带锚点、不需要 rebase」（:25） |
| 适配 / 装配 | **视点写死窗心** | `TerrainSurfaceRig.update(viewpointWorldM=…)`（:279-299）+ `placeTerrainRoot`（:603-628）：`position = 窗心 + (−anchorDirection) × 眼离地高度`；注释原文「按眼睛摆会把整片地形摆进房间」 |
| 调用方 | 传入的就是窗心 | `PortholeEditorHost` :13403-13405：`space.nearestWindowCenterM() ?: currentEyePositionM()` |
| T2 形态 | 更直接：一张**填满窗面**的四边形 | `SurfaceViewAdapter`（单位 1×1 网格 + 每帧换贴图，按窗口缩放） |

`PortholeSpace.nearestWindowCenterM()`（:2300-2314）从 `skyRigs` 里取最近窗心；没有窗时返回 `null`，
调用方退回眼位 —— 这是「无窗也不会崩」的兜底，不是「无窗也能正确摆地表」的设计。

### 1.3 出舱真正改变的四件事

| 维度 | 舱内（Mixed） | 地表（Full） | 现状 |
| --- | --- | --- | --- |
| 出画通道 | Portal 世界，窗面裁切 | 无 Portal，整个视野 | **不存在** |
| 观察点 | 窗心（+ 眼高偏移） | 玩家脚下 + 眼高 | 写死窗心 |
| 天空 | 6 m 贴图球 + 窗外天球 | 整球大气穹顶 + 星三层 | 只有窗内版本 |
| 状态所有者 | `PortholeEditorHost`（Stage 内 `remember`） | 需跨 Stage 存活 / 恢复 | 随 Stage 销毁 |

---

## 2. 卡点清单（按「必须先解」排序）

### S1 世界装配只有 Portal 一种形态（硬结构）

- **证据**：§1.1 的世界根 / 天球根 / 全部图层都挂在 `PortalWorldComponent` 世界里；
  气巨云、行星环、地形、日珥同理（`rig.skyAnchor.addChild` / `rig.world.addChild` 遍布 `PortholeSpace`）。
- **后果**：`SurfaceStage`（本轮 V1）只能证明「Full 能画盒体」，不能复用任何现有宇宙内容；
  想在 Full 里看见地表，必须新建一套非 Portal 装配。
- **修法方向**：把「内容」与「出画通道」拆成两个构件——
  `UniverseContent`（世界根 + 天球根 + 地形根，纯 Stage 坐标）与 `PortalAperture`（窗面 → 该内容的 Portal 组件）。
  舱内 = content + aperture；地表 = content（无 aperture）。验收判据：**删掉 aperture，地表仍能编译并出画**。

### S2 观察点被写死成「窗心」（硬结构，改动集中）

- **证据**：§1.2 的 `placeTerrainRoot` 与 `PortholeEditorHost` 的 `nearestWindowCenterM() ?: 眼位`。
- **后果**：出舱后「窗心」不存在；即使退回眼位，LOD / 雾 / 锚点系里所有「以窗心为参照」的隐含假设
  都要重审（`SurfaceFrame.anchorPositionM`、`TerrainLodPolicy.plan` 的 `subPointDirection`、
  `viewDistanceM` 的雾饱和点）。
- **修法方向**：把观察点提成显式参数（枚举：`WindowCenter` / `PlayerFoot`），Portal 只作为可选裁剪；
  不要在各处加 `if (surface)`。

### S3「世界平移」与「每帧重写绝对位置」冲突（硬结构，中等工作量）

- **证据**：`EgressPlacement.worldShift` 已是纯函数（:242），但
  - `terrainRoot` 的位置**每帧**由 `placeTerrainRoot` 以绝对 Stage 坐标重写（:622）；
  - `skyAnchor` 的位置**每帧**由 `followEye` 重写（:2224）；
  - `SharedUniverseWorld.originM` 目前固定 `Vec3.ZERO`（`SkyRig.kt:294`），没有运行时重定原点。
- **后果**：平移写在世界根上 → 子实体仍按绝对坐标摆，等于**双重位移**；
  平移写在子实体上 → 下一帧被覆盖（画面「世界弹回去」）。
- **修法方向**：让「世界根平移」成为显式所有权——根持平移量，所有 `place*` 改为**相对根**坐标
  （`SurfaceFrame` 的块偏移本来就是相对锚点，方向是对的）；或让地表装配直接以玩家脚下为原点，
  不再有「窗心」这个概念。

### S4 状态所有者被 Stage 生命周期切开（硬结构，工程量最大）— ✅ **已修（2026-11-24）**

> **结论**：走「存档扩展」那条路，且**只加一个 `docked`**（没有加落点经纬 / 出舱阶段 ——
> 系内船位本身已经唯一确定落点方向，再存一份是同一事实的第二份副本）。
> 恢复分两步：读档时只切 `surfaceMode = LANDING` + 置标志，等首帧评估喂上脚下天体之后
> 才把接近阶段推到 `DOCKED`（否则第一帧推进会判"地形不可用"并撤回恢复）。
> 实测 `board` 后 `landing status` = `模式=LANDING 阶段=DOCKED 离地=5.000m`、恢复耗时 286 ms；
> 冷启同一路径 462 ms。详见 [修改报告](../changes/2026-11-24-docked-state-restore.md)。

- **证据**：
  - `PortholeEditorHost(context)` 在 `UniverseStage` 里 `remember`（`UniverseStage.kt:199`），
    宿主销毁时 `onDispose { … editor.dispose() }`（:228-237），`dispose()` 会释放地形池、
    场景、世界、流星探针等（`PortholeEditorHost.kt:5880-5912`）；
  - 飞行存档 `FlightSave` 只有地址 / 位置 / 朝向前向（:44-50），**没有** `docked`、落点、出舱阶段；
  - `closeStage()` 在本项目**生产代码 0 处调用**（只有文档与注释），平台行为未验。
- **后果**：出舱 = 关 Stage = 销毁 host；回舱 = 重建 host，`surfaceApproach` 从 `IDLE` 起
  → 船不再 `DOCKED`，玩家得重新降落一次。这直接违背「回舱后仍在原地」。
- **修法方向**（两条路，需拍板）：
  1. **存档扩展**（推荐）：`FlightSave` 升版，加 `docked` / 落点经纬 / 出舱阶段；
     回舱重建时按存档恢复 DOCKED，而不是重新接近。
  2. **进程级会话持有者**：把「地表会话状态」提成纯数据单例/宿主外持有（不含实体句柄），
     Stage 重建时喂回去。实体与资源仍然只能活在 Stage 内，这条不解决资源重建耗时。

### S5 出舱入口整条链未接线（欠账，非结构）

- **证据**：
  - `EgressStateMachine.request` 生产调用 **0 处**（只有 `EgressPhaseTest`）；
  - 调试解析器没有 `egress` 动词（`debug/command/DebugCommandParser.kt` 的 `when (verb)` 里没有；
    `debug/` 全目录 grep `egress` **0 命中**）——`EgressGate` 的 KDoc 说「调试口令 `egress` 调同一个接口」
    目前是**未来时**，不是现状；
  - `EgressPortalRig`（舱内传送门圆盘）不存在；`EgressScenePolicy` 只有单测；
  - `SurfaceShipRig` 无任何实例化（`load` 未被调用），起落架 `LandingGear_Deploy` 未上机（V2 未做）。
- **后果**：出舱链路的「入口」与「素材」都是空的；这不是难点，是排期。

### S6「玩家脚下在哪」未验证（必须先实测，且在关键路径上）

- **证据**：KB C51——模拟器假房间地板 `y ≈ 0.39 m`、站立眼高 `y ≈ 2.84 m`，**Stage 原点 ≠ 地面**；
  而 `EgressPlacement` 的世界平移**只有水平分量**（:13 原文「纯水平，垂直由地形接触面决定」）。
- **后果**：垂直分量只能来自「玩家地板高度」。如果 `Full` 下拿不到平面 / 网格（或拿到的不是同一跟踪原点），
  光柱落点、地形接触面、形象站立高度全部错位，且**没有任何日志能指出错在哪一层**。
- **为什么算卡点**：它同时决定 S3 的平移是否够用（水平）与 `ShipLandingPose` 的垂直基准。
- **验证方法**：见 §3 的 E1。档位：`未验证`。

### S7 地表内容「能站」但「能走」未做（欠账）

- 移动：无相机控制权 ⇒ 一切位移都是「移动世界」；Holoport 的 `SETTLE`（松杆一次平移）
  与 S3 是同一处冲突；身体走受真实房间 2–4 m 限制。
- 形象：无 avatar 代码（全项目仅 `EgressScenePolicy` 的一个 `avatar: Boolean` 字段）；
  51 骨 / 6 段动作 / 手势降级都只在设计里（`design/avatar-and-locomotion.md`）。
- **结论**：不影响「站上地表」，影响「像玩家在走」。

### S8 地表着色器的发布形态（打包风险）

- **证据**：地形片元路径 `TERRAIN_CHUNK_SHADER_PATH` 默认非空（`PortholeEditorHost.kt:18086`），
  而 `editor-asset` 是按 debug 依赖引入的；release 包没有 bundle。
- **后果**：发布包地形退回顶点色、T2 GPU 窗面退回占位/CPU 路径 —— 调试包与参赛包**不是同一个画面**。
- **修法方向**：要么 bundle 进 release，要么把降级路径当作产品外观验收（需要截图判据，不是「应该能跑」）。

### S9 360° 地表 + 整机同屏的预算未量（未知）

- 现有量级：地形 4 环 × 3×3 = 36 槽（`TerrainLodPolicy.RING_COUNT = 4`）、穹顶整球 6.2k 顶点（ADD）、
  星点约万级、飞船 9 296 顶点 / 3×2048² 贴图。
- 舱内一直是**窗内窄视场**，地表是**整视野**；模拟器 CPU 已知会打满（KB C70），
  真机预算一次都没量过。**未验证**，不得用模拟器数字填预算。

### S10 Full 下的交互通道（未知，影响「回舱」怎么触发）

- V1 观察：`Full` 下 2D 默认窗口（`HomePage`）没有出现在画面里（KB C82「本轮 2D 面板未出现在画面里」，
  `--hide-panels` 前后均值不变）。若成立，回舱触发不能依赖 2D 平板，必须由场景内 HUD / 手柄提供。
- 档位：`未验证`（只是本轮一张截图的观察，未做 A/B）。

### 不是卡点的两项（先排除，避免误判）

| 项 | 为什么不是 |
| --- | --- |
| 地形边缘「世界尽头」 | 雾的饱和点已改成**真实覆盖半径**（最外环 1.5 块 = 1948 m），边缘自然溶进天空色（`TerrainSurfaceRig.kt:349-360`、:782-791） |
| 地面视距不够 | 眼高 1.7 m 时地球地平距 ≈ 4.65 km，×1.2 = 5.59 km < 40 km 上限 ⇒ `canUseTerrainBand` 成立 |

---

## 3. 必须先实测的三件事（都有现成载体）

| # | 验什么 | 怎么验 | 判据 | 影响 |
| --- | --- | --- | --- | --- |
| E1 | `Full` 下能否拿到真实平面 / 网格；Stage 原点是否仍是同一跟踪原点 | 用现成的 `SurfaceStage` 探针加两条日志：`sense` 的 floor/plane 列表、`HmdPoseSource` 眼位与 `y` | 能读到地板平面且 `y` 与 Mixed 一致（≈0.39） | 决定 S3 的垂直分量与 S6 |
| E2 | `closeStage()` → `openStage()` 往返 | `HomePage` 加一个只调 `closeStage()` 的调试分支；Mixed → Full → Mixed 各截一张 | 黑屏时长 ≤ 0.8 s 遮罩；往返后 Mixed 内容完整；`closeStage` 后能立即 `openStage` | 决定 S4 的遮罩预算与「先建后切」是否必要 |
| E3 | `starship_v1_rigged` 的 `LandingGear_Deploy` 在 Stage 内能播 | `SurfaceShipRig.load` 首次接进 `SurfaceStage` | 2.0 s 后起落架姿态与 `landing_pose.json` 一致（截图量） | 决定 ON_SURFACE 的飞船素材是否可用 |

顺序建议：**E1 → E2 → E3**。E1 不通过，S3 的垂直基准无从谈起；E2 不通过，整个「换 Stage」方案要重选；
E3 只影响素材，不阻塞结构。

---

## 4. 建议的目标结构（一句话版）

```
UniverseContent（无 Portal）
  ├─ worldRoot        ← 只在这里持有「世界平移量 Δ」（S3）
  ├─ skyAnchor        ← 每帧跟「观察点」（舱内=窗心/地表=脚下+眼高）
  └─ terrainRoot      ← 每帧摆位改成相对 worldRoot
PortalAperture（可选，舱内才挂）
  └─ 窗口实体 + PortalComponent → UniverseContent.worldRoot
```

- 组合根只做一次选择：`content + aperture`（Mixed）或 `content`（Full）。
- 验收判据沿用解耦规则：**删掉 `PortalAperture`，地表仍能编译、仍能出画**；
  地表模块不允许 import `porthole/` 的装配类。

这同时回答「为什么不能直接复用 `PortholeSpace`」：它不是「宇宙内容」，是「窗内宇宙」，
名字与职责都是按窗长的（`createUniverseWorld(windowId, …)`、`skyRigs`、`nearestWindowCenterM`）。

---

## 5. 与现行计划的关系

`docs/plans/2026-11-22-gap-closure-plan.md` 的 `P4-D6d` 现在是**一件事**：
「Stage 切换 + 地表装配 + 世界平移」。按本审查，它同时触及三个独立风险面（坐标系 / 生命周期 / 出画通道），
建议拆成两步，否则出问题时无法定位是哪一层：

| 拆项 | 内容 | 验收 |
| --- | --- | --- |
| `D6d-1` | `UniverseContent` / `PortalAperture` 拆分；`Full` 下用「玩家脚下 + 眼高」装配地形与天空 | 截图：地平线在地面以下、天空在头顶，**没有窗**也成立 |
| `D6d-2` | 世界平移 + 状态恢复（存档升版）+ 0.8 s 遮罩 | 出舱日志给出 Δ；回舱后仍 `DOCKED`（不需要重新降落） |

> **2026-11-24 实施状态（实测回填）**：`D6d-1` ✅ 已接线并上机（`StageStyle.Full` + 无 Portal 世界 + 地形 / 天球 / 云 / 飞船 / 光柱）；
> `D6d-2` **状态恢复 ✅（2026-11-24 收口）**：存档升 `v3` 加 `docked`，回舱 / 冷启后 `landing status` =
> `模式=LANDING 阶段=DOCKED 地板=5.000m 离地=5.000m`，回舱后**不必重新降落**即可再出舱、也能直接 `landing takeoff`
> （[报告](../changes/2026-11-24-docked-state-restore.md)）；世界摆放 ✅（地形锚在脚下、飞船 XZ 反解，日志 `出舱落点外移=0.00m`）；
> 遮罩 ✅（加载期加法光壳 + 就绪后 0.8 s 淡出），但实测就绪耗时 **8.46 s / 6.94 s**，超出 §4 的 3 s 预算且没有超时取消分支
> —— 回舱后约 10 s 内窗口地形未接管时 `egress` 仍会被拒，归入 `D6d-5`。

`D6e`（移动）必须等 `D6d-2`，因为 Holoport 的 `SETTLE` 就是一次世界平移；
`D6f`（形象）可与 `D6d-1` 并行，但接线要按 `D6e` 的根节点。

---

## 6. 未决问题（需负责人拍板 / 需实测）

1. ~~**S4 走哪条路**：存档扩展（推荐）还是进程级会话持有者？~~ **已结案（2026-11-24）**：
   走存档扩展，且只加 `docked` 一位；实测回舱 / 冷启都恢复到 `DOCKED`。
   见 [修改报告](../changes/2026-11-24-docked-state-restore.md)。
2. **E2 的结论决定过渡方案**：如果 `closeStage()` 的重建 > 3 s，是拉长黑幕，还是改「先建后切」？
3. **E1 的结论决定垂直基准**：拿不到地板就用常量兜底吗？兜底值取多少（C51 是 0.39 m，真机未知）？
4. **S8 的发布形态**：bundle 是否进 release？这决定参赛包的地表观感。
5. **S10**：`Full` 下 2D 窗口是否仍合成？回舱入口放 HUD 还是手柄？
